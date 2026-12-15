package dev.vlads.uphone.net;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Mods and resource packs from Modrinth, fetched by the phone. Nothing is trusted that the rules in
 * {@link ModrinthRules} do not allow: files come only from the Modrinth file host, are saved under a name that cannot
 * leave the folder, and are kept only when their SHA-512 is the one the API gave. A mod waits in {@code mods} for the
 * next start of the game; a resource pack can be switched on at once. Nothing here runs on the game thread.
 */
public final class Modrinth {
    private static final String API = "https://api.modrinth.com/v2";
    private static final long MOD_MAX = 60L << 20, PACK_MAX = 150L << 20, JSON_MAX = 2L << 20, ICON_MAX = 300L << 10;
    private static final int MAX_FILES = 6, MAX_DEPTH = 2;
    /** Fabric API, which the game already has when it is loaded. */
    private static final String FABRIC_API = "P7dR8mSH";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private static final ExecutorService WORK = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "UPhone Modrinth");
        t.setDaemon(true);
        return t;
    });
    private static final Gson GSON = new Gson();
    private static final Object LOCK = new Object();

    private Modrinth() {
    }

    /** One project in a list. */
    public record Hit(String id, String slug, String title, String author, String description, long downloads,
                      String iconUrl, boolean mod) {
    }

    /** What was put in a folder by this phone. */
    public record Entry(String id, String title, boolean mod, String file) {
    }

    /** An install under way: the screen reads it, the worker writes it. */
    public static final class Job {
        public volatile float progress;
        public volatile String text = "";
        /** One of the codes {@code ok}, {@code busy}, {@code nofit}, {@code net}, {@code hash}, {@code exists}, {@code size}. */
        public volatile String code = "";
        public volatile boolean done, failed, cancelled, restart, notified;
        public volatile String packFile = "";
    }

    /** The version of the game, as Modrinth names it ("26.3"). */
    public static String game() {
        return FabricLoader.getInstance().getModContainer("minecraft").map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("");
    }

    private static String agent() {
        String version = FabricLoader.getInstance().getModContainer("uphone").map(c -> c.getMetadata().getVersion().getFriendlyString())
                .orElse("0");
        return "uzik-dev/uphone/" + version; // no contact details: the project's own name is enough
    }

    private static Path dir(boolean mod) {
        return FabricLoader.getInstance().getGameDir().resolve(mod ? "mods" : "resourcepacks");
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    // ---- reading the catalogue ----

    private static JsonElement get(String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", agent()).header("Accept", "application/json").GET().build();
        HttpResponse<InputStream> r = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = r.body()) {
            if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
            byte[] data = in.readNBytes((int) JSON_MAX + 1);
            if (data.length > JSON_MAX) throw new IOException("too big");
            return JsonParser.parseString(new String(data, StandardCharsets.UTF_8));
        }
    }

    /** What a list is narrowed and ordered by: all words of {@link ModrinthRules}, anything else is left out. */
    public record Filter(String category, String side, String resolution, int sort) {
        public static final Filter NONE = new Filter("", "any", "", 0);
    }

    /**
     * What fits this game: a mod for Fabric, in a category, on a side, or a pack of a resolution, in the order asked
     * (downloads first when that is the default and there is no search text). Runs on a worker; {@code ok} or
     * {@code fail} is called there.
     */
    public static void search(String query, boolean mod, Filter filter, Consumer<List<Hit>> ok, Consumer<String> fail) {
        WORK.execute(() -> {
            try {
                String facets = ModrinthRules.facets(game(), mod, filter.category(), filter.side(), filter.resolution());
                String q = query == null ? "" : query.strip();
                String path = "/search?limit=20&index=" + ModrinthRules.index(filter.sort(), !q.isEmpty()) + "&facets=" + enc(facets)
                        + (q.isEmpty() ? "" : "&query=" + enc(q.length() > 60 ? q.substring(0, 60) : q));
                JsonArray hits = get(path).getAsJsonObject().getAsJsonArray("hits");
                List<Hit> list = new ArrayList<>();
                for (JsonElement e : hits) {
                    JsonObject h = e.getAsJsonObject();
                    String id = ModrinthRules.str(h, "project_id");
                    if (!ModrinthRules.projectId(id)) continue;
                    String icon = ModrinthRules.str(h, "icon_url");
                    list.add(new Hit(id, nz(ModrinthRules.str(h, "slug")), nz(ModrinthRules.str(h, "title")),
                            nz(ModrinthRules.str(h, "author")), nz(ModrinthRules.str(h, "description")),
                            h.has("downloads") ? h.get("downloads").getAsLong() : 0, ModrinthRules.trustedUrl(icon) ? icon : "", mod));
                }
                ok.accept(list);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Modrinth search failed", e);
                fail.accept("net");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /** A small picture, or null: only from the file host and only so big. Blocks; call it from a worker. */
    public static byte[] picture(String url) {
        if (!ModrinthRules.trustedUrl(url)) return null;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                    .header("User-Agent", agent()).GET().build();
            HttpResponse<InputStream> r = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                if (r.statusCode() != 200) return null;
                byte[] data = in.readNBytes((int) ICON_MAX + 1);
                return data.length > ICON_MAX ? null : data;
            }
        } catch (IOException | RuntimeException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    // ---- what is installed ----

    private static Path book() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone-mods.json");
    }

    public static List<Entry> installed() {
        synchronized (LOCK) {
            try {
                if (!Files.exists(book())) return new ArrayList<>();
                List<Entry> list = GSON.fromJson(Files.readString(book()), new TypeToken<List<Entry>>() {
                }.getType());
                return list == null ? new ArrayList<>() : new ArrayList<>(list);
            } catch (IOException | RuntimeException e) {
                return new ArrayList<>();
            }
        }
    }

    private static void note(Entry entry) {
        synchronized (LOCK) {
            List<Entry> list = installed();
            list.removeIf(e -> e.id().equals(entry.id()));
            list.add(entry);
            try {
                Files.writeString(book(), GSON.toJson(list));
            } catch (IOException e) {
                UPhone.LOG.warn("Could not write the list of installed mods", e);
            }
        }
    }

    public static boolean has(String projectId) {
        return installed().stream().anyMatch(e -> e.id().equals(projectId));
    }

    // ---- installing ----

    /** Starts fetching a project; the returned job tells how it goes. A mod brings the mods it cannot work without. */
    public static Job install(Hit hit) {
        Job job = new Job();
        job.text = hit.title();
        WORK.execute(() -> {
            try {
                run(hit, job);
                if (!job.cancelled) job.code = "ok";
            } catch (Failure f) {
                job.code = f.code;
                job.failed = true;
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Install of {} failed", hit.id(), e);
                job.code = "net";
                job.failed = true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                job.code = "net";
                job.failed = true;
            } finally {
                job.done = true;
            }
        });
        return job;
    }

    private static final class Failure extends Exception {
        final String code;

        Failure(String code) {
            super(code);
            this.code = code;
        }
    }

    private record Want(String id, String title, int depth) {
    }

    private static void run(Hit hit, Job job) throws Failure, IOException, InterruptedException {
        List<Want> queue = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        queue.add(new Want(hit.id(), hit.title(), 0));
        seen.add(hit.id());
        int files = 0;
        for (int i = 0; i < queue.size() && !job.cancelled; i++) {
            Want want = queue.get(i);
            if (files >= MAX_FILES) throw new Failure("many");
            boolean mod = hit.mod();
            JsonArray versions = get("/project/" + want.id() + "/version?loaders=" + enc("[\"" + (mod ? ModrinthRules.MOD_LOADER
                    : ModrinthRules.PACK_LOADER) + "\"]") + "&game_versions=" + enc("[\"" + game() + "\"]")).getAsJsonArray();
            ModrinthRules.File file = ModrinthRules.pick(versions, game(), mod, mod ? MOD_MAX : PACK_MAX);
            if (file == null) throw new Failure("nofit");
            if (mod && want.depth() < MAX_DEPTH) {
                JsonObject version = ModrinthRules.versionOf(versions, file.versionId());
                for (String dep : version == null ? List.<String>of() : ModrinthRules.required(version)) {
                    if (seen.contains(dep) || dep.equals(FABRIC_API) && FabricLoader.getInstance().isModLoaded("fabric-api")) continue;
                    seen.add(dep);
                    JsonObject project = get("/project/" + dep).getAsJsonObject();
                    String slug = nz(ModrinthRules.str(project, "slug"));
                    if (has(dep) || FabricLoader.getInstance().isModLoaded(slug)) continue;
                    queue.add(new Want(dep, nz(ModrinthRules.str(project, "title")), want.depth() + 1));
                }
            }
            job.text = want.title();
            fetch(file, mod, job);
            files++;
            if (mod) job.restart = true;
            note(new Entry(want.id(), want.title(), mod, file.name()));
            if (!mod) job.packFile = file.name();
            job.progress = 0;
        }
        job.progress = 1;
    }

    /** Takes the file into a part file, checks it, and only then gives it its name. */
    private static void fetch(ModrinthRules.File file, boolean mod, Job job) throws Failure, IOException, InterruptedException {
        Path folder = dir(mod);
        Files.createDirectories(folder);
        Path target = folder.resolve(file.name()).normalize();
        if (!target.getParent().equals(folder.normalize())) throw new Failure("hash");
        if (Files.exists(target)) {
            if (sha512(target).equals(file.sha512())) return; // already here, and the right one
            throw new Failure("exists");
        }
        Path part = folder.resolve(file.name() + ".uphone-part");
        HttpRequest request = HttpRequest.newBuilder(URI.create(file.url())).timeout(Duration.ofMinutes(10))
                .header("User-Agent", agent()).GET().build();
        HttpResponse<InputStream> r = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = r.body()) {
            if (r.statusCode() != 200) throw new Failure("net");
            MessageDigest digest = digest();
            long got = 0;
            try (OutputStream out = Files.newOutputStream(part)) {
                byte[] buffer = new byte[64 << 10];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    got += n;
                    if (got > file.size() || job.cancelled) throw new Failure(job.cancelled ? "net" : "size");
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                    job.progress = Math.min(0.99f, got / (float) file.size());
                }
            }
            if (got != file.size() || !HexFormat.of().formatHex(digest.digest()).equals(file.sha512())) throw new Failure("hash");
            try {
                Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(part, target);
            }
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static MessageDigest digest() {
        try {
            return MessageDigest.getInstance("SHA-512");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha512(Path file) throws IOException {
        MessageDigest digest = digest();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[64 << 10];
            int n;
            while ((n = in.read(buffer)) > 0) digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
