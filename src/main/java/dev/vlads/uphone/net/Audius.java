package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vlads.uphone.UPhone;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.DoubleConsumer;
import java.util.regex.Pattern;

/**
 * The catalog of Audius (open music by independent artists) as the music app of the phone reads it: a search, the
 * tracks that are popular now, and the MP3 stream of a track. It needs no account. Calls run off the game's thread and
 * land in a {@link Feed} that the screen only reads. The API allows 10 requests a second for the whole app, so a search
 * waits a second after the last one and the popular list is kept for a few minutes.
 */
public final class Audius {
    private static final String API = "https://api.audius.co/v1";
    private static final String APP = "UPhone";
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9]{1,24}");
    private static final int LIMIT = 30, MAX_BODY = 2 * 1024 * 1024;
    private static final long TRENDING_KEPT_MS = 5 * 60_000L, SEARCH_GAP_MS = 1000, STALLED_MS = 20_000, FIRST_ANSWER_MS = 20_000,
            MAX_DOWNLOAD = 64L << 20;
    /** Names Windows will not give to a file, with any ending. */
    private static final Pattern RESERVED = Pattern.compile("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])");
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build(); // NORMAL never goes from https to http

    /** One track of the catalog. {@code downloadable}: the artist allows it to be saved; a track is never saved otherwise. */
    public record Track(String id, String title, String artist, int seconds, boolean downloadable) {
        public Track(String id, String title, String artist, int seconds) {
            this(id, title, artist, seconds, false);
        }
    }

    /** What a screen shows of one request: empty and loading, then the tracks or the reason there are none. */
    public static final class Feed {
        public volatile List<Track> tracks = List.of();
        public volatile boolean loading = true;
        public volatile boolean failed;
        /** What was asked, "" for the popular list. */
        public final String query;
        volatile long at = System.currentTimeMillis();

        Feed(String query) {
            this.query = query;
        }
    }

    private static Feed trending;
    private static long lastSearch;

    private Audius() {
    }

    /** The popular tracks: the same list for five minutes, then asked for again. */
    public static synchronized Feed trending() {
        long now = System.currentTimeMillis();
        if (trending == null || now - trending.at > TRENDING_KEPT_MS && !trending.loading) {
            trending = fetch("", "/tracks/trending?limit=" + LIMIT + "&time=week");
        }
        return trending;
    }

    /** Looks for tracks; null when asked again too soon, or with nothing typed. */
    public static synchronized Feed search(String query) {
        String q = query == null ? "" : query.strip();
        if (q.isEmpty() || q.length() > 80) return null;
        long now = System.currentTimeMillis();
        if (now - lastSearch < SEARCH_GAP_MS) return null;
        lastSearch = now;
        return fetch(q, "/tracks/search?limit=" + LIMIT + "&query=" + URLEncoder.encode(q, StandardCharsets.UTF_8));
    }

    private static Feed fetch(String query, String path) {
        Feed feed = new Feed(query);
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + path + "&app_name=" + APP)).timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json").header("User-Agent", "UPhone").GET().build();
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream()).thenAccept(response -> {
            try (InputStream in = response.body()) {
                if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
                String body = new String(in.readNBytes(MAX_BODY), StandardCharsets.UTF_8);
                feed.tracks = parse(body);
            } catch (Exception e) {
                feed.failed = true;
                UPhone.LOG.warn("Audius request failed: {}", e.toString());
            } finally {
                feed.loading = false;
                feed.at = System.currentTimeMillis();
            }
        }).exceptionally(e -> {
            feed.failed = true;
            feed.loading = false;
            UPhone.LOG.warn("Audius request failed: {}", e.toString());
            return null;
        });
        return feed;
    }

    /** The tracks of an answer that can be played; anything odd in it is left out. */
    static List<Track> parse(String body) {
        List<Track> list = new ArrayList<>();
        JsonElement root = JsonParser.parseString(body);
        if (!root.isJsonObject() || !root.getAsJsonObject().has("data") || !root.getAsJsonObject().get("data").isJsonArray()) return list;
        JsonArray data = root.getAsJsonObject().getAsJsonArray("data");
        for (JsonElement e : data) {
            if (!e.isJsonObject()) continue;
            JsonObject o = e.getAsJsonObject();
            String id = text(o, "id");
            if (!ID.matcher(id).matches()) continue;
            if (!flag(o, "is_streamable", false) || flag(o, "is_stream_gated", false) || flag(o, "is_unlisted", false)) continue;
            if (o.has("access") && o.get("access").isJsonObject() && !flag(o.getAsJsonObject("access"), "stream", true)) continue;
            String title = clean(text(o, "title"), 80);
            if (title.isEmpty()) continue;
            String artist = o.has("user") && o.get("user").isJsonObject() ? clean(text(o.getAsJsonObject("user"), "name"), 40) : "";
            int seconds = o.has("duration") && o.get("duration").isJsonPrimitive() ? Math.max(0, o.get("duration").getAsInt()) : 0;
            boolean saveable = flag(o, "is_downloadable", false)
                    && (!o.has("access") || !o.get("access").isJsonObject() || flag(o.getAsJsonObject("access"), "download", true));
            list.add(new Track(id, title, artist, seconds, saveable));
        }
        return List.copyOf(list);
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static boolean flag(JsonObject o, String key, boolean otherwise) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsBoolean() : otherwise;
    }

    /** Text from the net: no control characters, no more than {@code max} long. */
    private static String clean(String s, int max) {
        String c = s.replaceAll("[\\p{Cntrl}\\u200B-\\u200F\\u202A-\\u202E]", " ").strip();
        return c.length() > max ? c.substring(0, max) : c;
    }

    // ---- the sound ----

    /** Streams that are being read, and when each last got data: one that stands still is cut. */
    private static final Set<Watched> OPEN = ConcurrentHashMap.newKeySet();
    private static Thread watchdog;

    private static final class Watched extends FilterInputStream {
        /** When the read that is going on began, 0 while none is: a player that is paused is not reading and is not stalled. */
        volatile long since;
        private volatile boolean closed;

        Watched(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            since = System.currentTimeMillis();
            try {
                return super.read();
            } finally {
                since = 0;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            since = System.currentTimeMillis();
            try {
                return super.read(b, off, len);
            } finally {
                since = 0;
            }
        }

        @Override
        public void close() throws IOException {
            closed = true;
            OPEN.remove(this);
            super.close();
        }
    }

    private static synchronized void watch(Watched in) {
        OPEN.add(in);
        if (watchdog != null) return;
        watchdog = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    return;
                }
                long now = System.currentTimeMillis();
                for (Watched w : OPEN) {
                    long began = w.since;
                    if (w.closed || began == 0 || now - began < STALLED_MS) continue;
                    try {
                        w.close(); // the reader gets an error and the track ends as one that could not be played
                    } catch (IOException ignored) {
                    }
                }
            }
        }, "UPhone stream watch");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    /** An opened MP3: its bytes, and how long it is in bytes (-1 when the server did not say). */
    private record Opened(InputStream in, long length) {
    }

    /**
     * Opens the MP3 of a track. Blocks until the first bytes come, so call it from a reading thread. Only https is
     * followed, and an answer that ends at an address of this computer or its network is refused.
     * <p>
     * No {@link HttpRequest#timeout} is set on purpose: in the JDK it also cuts the body that is still being read, so
     * every track stopped 20 seconds after it was asked for. The wait for the first answer is limited here instead,
     * and {@link Watched} cuts a stream that stands still.
     */
    private static Opened open(String id) throws IOException, InterruptedException {
        if (!ID.matcher(id).matches()) throw new IOException("Bad track id");
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + "/tracks/" + id + "/stream?app_name=" + APP))
                .header("User-Agent", "UPhone").GET().build();
        CompletableFuture<HttpResponse<InputStream>> call = HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
        HttpResponse<InputStream> response;
        try {
            response = call.get(FIRST_ANSWER_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            call.cancel(true);
            throw new IOException("The catalog did not answer", e);
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        } catch (InterruptedException e) {
            call.cancel(true);
            throw e;
        }
        InputStream body = response.body();
        try {
            URI end = response.uri();
            if (response.statusCode() != 200 || !"https".equalsIgnoreCase(end.getScheme()) || end.getHost() == null || local(end.getHost())) {
                throw new IOException("Stream refused: HTTP " + response.statusCode());
            }
        } catch (IOException | RuntimeException e) {
            body.close();
            throw e;
        }
        Watched watched = new Watched(body);
        watch(watched);
        return new Opened(watched, response.headers().firstValueAsLong("content-length").orElse(-1));
    }

    /** The MP3 of a track to play; see {@link #open}. */
    public static InputStream stream(String id) throws IOException, InterruptedException {
        return open(id).in();
    }

    /**
     * Saves the MP3 of a track as {@code target}. It is written under a temporary name and moved into place when whole,
     * so a cut download never shows up as a track. {@code progress} gets 0 to 1 as it goes. Blocks: call it off the
     * game's thread. Only for tracks whose artist allows downloads ({@link Track#downloadable()}).
     */
    public static void download(String id, Path target, DoubleConsumer progress) throws IOException, InterruptedException {
        Opened opened = open(id);
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try (InputStream in = opened.in()) {
            if (opened.length() > MAX_DOWNLOAD) throw new IOException("Track too big: " + opened.length());
            Files.createDirectories(target.getParent());
            long done = 0;
            try (OutputStream out = Files.newOutputStream(part)) {
                byte[] buffer = new byte[32 * 1024];
                for (int n; (n = in.read(buffer)) >= 0; ) {
                    done += n;
                    if (done > MAX_DOWNLOAD) throw new IOException("Track too big");
                    out.write(buffer, 0, n);
                    if (opened.length() > 0) progress.accept(Math.min(1.0, (double) done / opened.length()));
                }
            }
            if (opened.length() > 0 && done < opened.length()) throw new IOException("Cut short: " + done + " of " + opened.length());
            if (done == 0) throw new IOException("Empty track");
            Files.move(part, target);
            progress.accept(1);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    /** The name of the file a track is saved under: artist and title, nothing the file system would refuse. */
    public static String fileName(Track t) {
        String base = clean((t.artist().isEmpty() ? t.title() : t.artist() + " - " + t.title())
                .replaceAll("[\\\\/:*?\"<>|]", "_"), 100).replaceAll("\\s+", " ").replaceAll("^[.\\s]+|[.\\s]+$", "");
        if (base.isEmpty()) base = "audius-" + t.id();
        if (RESERVED.matcher(base.split("\\.", 2)[0]).matches()) base = "_" + base; // "nul.remix" is a device name too
        return base + ".mp3";
    }

    private static boolean local(String host) throws IOException {
        for (InetAddress a : InetAddress.getAllByName(host)) {
            if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress()) return true;
        }
        return false;
    }
}
