package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The mod's own update from the author's GitHub releases ({@link UpdateRules#REPO}), and only when the player presses the
 * button on the Software Update screen: nothing is asked of the network before that. A release counts only when it is
 * newer than this jar, has a jar made for this version of the game and a signature, and the signature is a good Ed25519
 * signature by the key built into this mod ({@code assets/uphone/update_key.txt}); the jar is then looked into once more
 * and must be this mod, the promised version, newer, and for this game. A verified jar waits in {@code config/uphone-update}
 * and is put in the place of this one after the game has ended ({@link UpdateSwap}). The old jar stays as it is until then.
 * While the key file holds no key, the whole thing is off. Nothing here runs on the game thread.
 */
public final class Updater {
    /** Where an update stands; the screen reads it. */
    public enum State {
        IDLE, CHECKING, UP_TO_DATE, AVAILABLE, DOWNLOADING, STAGED, FAILED
    }

    /** A release that can be taken. */
    public record Release(String version, String jarUrl, String sigUrl, long size, String notes) {
    }

    private static final String API = "https://api.github.com/repos/" + UpdateRules.REPO + "/releases?per_page=15";
    private static final long JSON_MAX = 4L << 20;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "UPhone update");
        t.setDaemon(true);
        return t;
    });

    private static volatile State state = State.IDLE;
    /** Why it failed, one of: nokey, nojar, net, none, sig, notmod, version, old, game, size, disk. Empty otherwise. */
    private static volatile String code = "";
    private static volatile Release release;
    private static volatile float progress;
    private static final byte[][] KEY = new byte[1][];
    private static boolean keyRead;

    private Updater() {
    }

    // ---- what the screen asks ----

    public static State state() {
        return state;
    }

    public static String code() {
        return code;
    }

    public static Release release() {
        return release;
    }

    public static float progress() {
        return progress;
    }

    public static String current() {
        return FabricLoader.getInstance().getModContainer(UPhone.MOD_ID).map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    public static String game() {
        return FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
    }

    /** The public key built into this mod, or null while the key file is empty (the author has not filled it in yet). */
    public static synchronized byte[] key() {
        if (!keyRead) {
            keyRead = true;
            try (InputStream in = Updater.class.getResourceAsStream("/assets/uphone/update_key.txt")) {
                KEY[0] = in == null ? null : UpdateRules.key(new String(in.readNBytes(4096), StandardCharsets.UTF_8));
            } catch (IOException | RuntimeException e) {
                KEY[0] = null;
            }
        }
        return KEY[0];
    }

    /** The one file this mod runs from, when that is a jar that can be replaced: not in a development setup. */
    public static Path jar() {
        try {
            ModContainer me = FabricLoader.getInstance().getModContainer(UPhone.MOD_ID).orElse(null);
            if (me == null) return null;
            var roots = me.getOrigin().getPaths();
            if (roots.size() != 1) return null;
            Path p = roots.getFirst();
            return Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".jar") ? p : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Why the update cannot be used at all here, or empty when it can: "nokey" or "nojar". */
    public static String unavailable() {
        return key() == null ? "nokey" : jar() == null ? "nojar" : "";
    }

    /** At the start of the game: an update that was staged and not yet put in is armed again. */
    public static void init() {
        UpdateSwap.rearm(current());
        if (UpdateSwap.read() != null) state = State.STAGED;
    }

    /** What waits for the end of the game, or null. */
    public static UpdateSwap.Pending staged() {
        return UpdateSwap.read();
    }

    // ---- actions ----

    private static void fail(String why) {
        code = why;
        state = State.FAILED;
    }

    private static String agent() {
        return "uzik-dev/uphone/" + current(); // no contact details: the project's own name is enough
    }

    /** Asks GitHub which releases there are; the button "Check". */
    public static void check() {
        if (state == State.CHECKING || state == State.DOWNLOADING || state == State.STAGED) return; // a staged update is taken back with cancel()
        String off = unavailable();
        if (!off.isEmpty()) {
            fail(off);
            return;
        }
        state = State.CHECKING;
        code = "";
        release = null;
        WORK.execute(() -> {
            try {
                Release found = newest(releases());
                release = found;
                state = found == null ? State.UP_TO_DATE : State.AVAILABLE;
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Update check failed", e);
                fail("net");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static JsonArray releases() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(API)).timeout(Duration.ofSeconds(20)).header("User-Agent", agent())
                .header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2022-11-28").GET().build();
        HttpResponse<InputStream> r = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = r.body()) {
            if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
            byte[] data = in.readNBytes((int) JSON_MAX + 1);
            if (data.length > JSON_MAX) throw new IOException("too big");
            return JsonParser.parseString(new String(data, StandardCharsets.UTF_8)).getAsJsonArray();
        }
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    /** The highest release that is newer than this jar and has a jar made for this game and a signature beside it. */
    static Release newest(JsonArray all) {
        String game = game(), now = current();
        List<Release> found = new ArrayList<>();
        for (JsonElement e : all) {
            if (!e.isJsonObject()) continue;
            JsonObject r = e.getAsJsonObject();
            if (r.has("draft") && r.get("draft").getAsBoolean() || r.has("prerelease") && r.get("prerelease").getAsBoolean()) continue;
            if (!r.has("assets") || !r.get("assets").isJsonArray()) continue;
            for (JsonElement a : r.getAsJsonArray("assets")) {
                if (!a.isJsonObject()) continue;
                JsonObject jar = a.getAsJsonObject();
                String name = str(jar, "name"), version = UpdateRules.assetVersion(name, game);
                if (version == null || !UpdateRules.newer(version, now) || !UpdateRules.assetUrl(str(jar, "browser_download_url"))) continue;
                for (JsonElement b : r.getAsJsonArray("assets")) {
                    if (!b.isJsonObject() || !str(b.getAsJsonObject(), "name").equals(name + ".sig")) continue;
                    String sig = str(b.getAsJsonObject(), "browser_download_url");
                    if (!UpdateRules.assetUrl(sig)) continue;
                    String notes = str(r, "body").strip();
                    found.add(new Release(version, str(jar, "browser_download_url"), sig, jar.has("size") ? jar.get("size").getAsLong() : 0,
                            notes.length() > 400 ? notes.substring(0, 400) : notes));
                }
            }
        }
        return found.stream().max(Comparator.comparing((Release r) -> UpdateRules.version(r.version()), UpdateRules::compare)).orElse(null);
    }

    /** Takes the release found: downloads, verifies, stages. The button "Download". */
    public static void install() {
        Release r = release;
        if (state != State.AVAILABLE || r == null) return;
        String off = unavailable();
        if (!off.isEmpty()) {
            fail(off);
            return;
        }
        if (r.size() > UpdateRules.JAR_MAX) {
            fail("size");
            return;
        }
        state = State.DOWNLOADING;
        code = "";
        progress = 0;
        WORK.execute(() -> {
            Path temp = null;
            try {
                temp = Files.createTempDirectory("uphone-update");
                byte[] signature = download(r.sigUrl(), UpdateRules.SIGNATURE + 1, null);
                byte[] jar = download(r.jarUrl(), UpdateRules.JAR_MAX, p -> progress = p);
                if (!UpdateRules.verify(key(), signature, jar)) {
                    fail("sig");
                    return;
                }
                String verdict = UpdateRules.judge(UpdateRules.meta(jar), r.version(), current(), game());
                if (!verdict.equals("ok")) {
                    fail(verdict);
                    return;
                }
                // Looked at, signed, and the right one: put aside under the temp folder first, then next to the config.
                Path file = temp.resolve("uphone-" + r.version() + ".jar");
                Files.write(file, jar);
                Path old = jar();
                if (old == null) {
                    fail("nojar");
                    return;
                }
                Files.createDirectories(UpdateSwap.folder());
                Path staged = UpdateSwap.folder().resolve(file.getFileName());
                Files.move(file, staged, StandardCopyOption.REPLACE_EXISTING);
                UpdateSwap.Pending p = new UpdateSwap.Pending();
                p.old = old.toAbsolutePath().toString();
                p.staged = staged.toAbsolutePath().toString();
                p.dest = old.toAbsolutePath().resolveSibling("uphone-" + r.version() + ".jar").toString();
                p.version = r.version();
                p.sha256 = UpdateSwap.sha256(jar);
                UpdateSwap.write(p);
                UpdateSwap.arm();
                state = State.STAGED;
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Update failed", e);
                fail(e instanceof TooBig ? "size" : e instanceof IOException && e.getMessage() != null && e.getMessage().startsWith("HTTP") ? "net" : "disk");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                if (temp != null) deleteTree(temp);
            }
        });
    }

    /** Takes back an update waiting for the end of the game. */
    public static void cancel() {
        UpdateSwap.clear();
        state = State.IDLE;
        code = "";
        release = null;
    }

    private static final class TooBig extends IOException {
        TooBig() {
            super("too big");
        }
    }

    private static byte[] download(String url, long max, java.util.function.Consumer<Float> progress) throws IOException, InterruptedException {
        URI uri = URI.create(url);
        for (int hop = 0; hop < 5; hop++) {
            if (hop == 0 ? !UpdateRules.assetUrl(url) : !UpdateRules.hopAllowed(uri)) throw new IOException("HTTP refused place");
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5)).header("User-Agent", agent()).GET().build();
            HttpResponse<InputStream> r = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
            int status = r.statusCode();
            if (status >= 300 && status < 400) {
                try (InputStream ignored = r.body()) {
                    String to = r.headers().firstValue("Location").orElseThrow(() -> new IOException("HTTP redirect without place"));
                    uri = uri.resolve(to);
                }
                continue;
            }
            try (InputStream in = r.body()) {
                if (status != 200) throw new IOException("HTTP " + status);
                long total = r.headers().firstValueAsLong("Content-Length").orElse(-1);
                if (total > max) throw new TooBig();
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream((int) Math.max(1024, Math.min(total, max)));
                byte[] buffer = new byte[64 * 1024];
                for (int n; (n = in.read(buffer)) >= 0; ) {
                    out.write(buffer, 0, n);
                    if (out.size() > max) throw new TooBig();
                    if (progress != null && total > 0) progress.accept(out.size() / (float) total);
                }
                return out.toByteArray();
            }
        }
        throw new IOException("HTTP too many redirects");
    }

    private static void deleteTree(Path root) {
        try (var walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException | RuntimeException ignored) {
        }
    }
}
