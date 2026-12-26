package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

class ServerTest {
    @TempDir
    Path folder;

    private long time = 1_700_000_000_000L;
    private UPhoneServer server;
    private final List<String> warnings = new CopyOnWriteArrayList<>();

    /** A phone on the other end: what it sends goes in as packets, what comes back is put together again. */
    private final class Phone {
        final String name;
        final UUID id;
        final List<JsonObject> got = new CopyOnWriteArrayList<>();
        final List<byte[]> binary = new CopyOnWriteArrayList<>();
        private final Frames.Reassembler in = new Frames.Reassembler();

        Phone(String name) {
            this(name, account(name));
        }

        Phone(String name, UUID id) {
            this.name = name;
            this.id = id;
            phones.put(id, this);
        }

        Phone hello() {
            send("{\"t\":\"hello\",\"v\":1,\"nick\":\"Somebody\",\"plain\":true}");
            return this;
        }

        void send(String json) {
            raw(false, json.getBytes(StandardCharsets.UTF_8));
        }

        void send(JsonObject o) {
            send(o.toString());
        }

        void raw(boolean isBinary, byte[] data) {
            time += 1;
            for (byte[] packet : Frames.split(isBinary, data)) server.receive(id, name, packet);
            server.flush();
        }

        JsonObject last(String type) {
            for (int i = got.size() - 1; i >= 0; i--) if (got.get(i).get("t").getAsString().equals(type)) return got.get(i);
            return null;
        }

        String error() {
            JsonObject e = last("error");
            return e == null ? null : e.get("code").getAsString();
        }

        void clear() {
            got.clear();
            binary.clear();
        }
    }

    /** An account's UUID: the same for the same name here, and of version 4 as Mojang's are. */
    private static UUID account(String name) {
        UUID id = UUID.nameUUIDFromBytes(name.toLowerCase(java.util.Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        return new UUID(id.getMostSignificantBits() & ~0xF000L | 0x4000L, id.getLeastSignificantBits());
    }

    /** The UUID a server in offline mode makes: another one for another case of the letters. */
    private static UUID made(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }

    private final Map<UUID, Phone> phones = new HashMap<>();

    private void start(String properties) throws IOException {
        start(properties, false);
    }

    private void start(String properties, boolean offline) throws IOException {
        if (properties != null) Files.writeString(folder.resolve(Config.FILE), properties);
        server = new UPhoneServer(folder, new Platform() {
            @Override
            public void send(UUID player, List<byte[]> packets) {
                Phone p = phones.get(player);
                if (p == null) return;
                for (byte[] packet : packets) {
                    Frames.Frame f = p.in.add(packet);
                    if (f == null) continue;
                    if (f.binary()) p.binary.add(f.data());
                    else p.got.add(JsonParser.parseString(new String(f.data(), StandardCharsets.UTF_8)).getAsJsonObject());
                }
            }

            @Override
            public void info(String message) {
            }

            @Override
            public void warn(String message) {
                warnings.add(message);
            }
        }, offline, () -> time);
    }

    @AfterEach
    void stop() {
        if (server != null) server.close();
    }

    private static JsonObject frame(String type, Object... fields) {
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        for (int i = 0; i < fields.length; i += 2) {
            String k = (String) fields[i];
            switch (fields[i + 1]) {
                case String s -> o.addProperty(k, s);
                case Number n -> o.addProperty(k, n);
                case Boolean b -> o.addProperty(k, b);
                case List<?> l -> {
                    JsonArray a = new JsonArray();
                    l.forEach(x -> a.add((String) x));
                    o.add(k, a);
                }
                default -> throw new IllegalArgumentException(k);
            }
        }
        return o;
    }

    private static String dm(Phone a, Phone b) {
        a.send(frame("open_dm", "nick", b.name));
        return a.last("chat").getAsJsonObject("chat").get("id").getAsString();
    }

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, 1, 2, 3};

    private static String b64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }

    // ---- reassembly ----

    @Test
    void chunksGoTogetherAndRulesAreKept() {
        byte[] data = new byte[100_000];
        for (int i = 0; i < data.length; i++) data[i] = (byte) i;
        List<byte[]> packets = Frames.split(true, data);
        assertEquals(4, packets.size());
        Frames.Reassembler r = new Frames.Reassembler();
        Frames.Frame whole = null;
        for (byte[] p : packets) whole = r.add(p);
        assertArrayEquals(data, whole.data());
        assertTrue(whole.binary());

        // over the cap: dropped, and nothing more is taken
        Frames.Reassembler over = new Frames.Reassembler();
        for (byte[] p : Frames.split(false, new byte[Frames.MAX_IN + 1])) assertNull(over.add(p));
        assertTrue(over.broken());
        assertNull(over.add(Frames.split(false, new byte[1]).getFirst()));

        // the kind changes in the middle
        Frames.Reassembler mixed = new Frames.Reassembler();
        assertNull(mixed.add(new byte[]{Frames.MORE, 1}));
        assertNull(mixed.add(new byte[]{Frames.BINARY, 2}));
        assertTrue(mixed.broken());

        assertNull(new Frames.Reassembler().add(new byte[0]));
        assertNull(new Frames.Reassembler().add(new byte[Frames.CHUNK + 2]));
    }

    // ---- identity and chats ----

    @Test
    void theNameIsTheAccountsAndChatsAreTheMembers() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello(), c = new Phone("Clara").hello();
        JsonObject welcome = a.last("welcome");
        assertEquals("Anna", welcome.get("nick").getAsString());
        assertEquals("game", welcome.get("server").getAsString());
        for (String no : List.of("shop", "market", "loops", "gifts", "dark", "services")) assertFalse(welcome.has(no), no);
        assertTrue(welcome.getAsJsonObject("numbers").get("mine").getAsString().matches("\\d{8}"));

        String chat = dm(a, b);
        a.send(frame("send", "chat", chat, "text", "hi", "nonce", "n1", "from", "Clara"));
        assertEquals("Anna", b.last("msg").get("from").getAsString());
        assertEquals("n1", a.last("msg").get("nonce").getAsString());
        assertFalse(b.last("msg").has("nonce"));

        c.clear();
        c.send(frame("history", "chat", chat));
        assertEquals("no_chat", c.error());
        c.send(frame("send", "chat", chat, "text", "let me in"));
        c.send(frame("upload", "chat", chat, "kind", "photo", "data", b64(JPEG)));
        assertEquals("no_chat", c.error());
        assertNull(c.last("msg"));

        a.send(frame("upload", "chat", chat, "kind", "photo", "data", b64(JPEG), "nonce", "n2"));
        String media = b.last("msg").getAsJsonObject("media").get("id").getAsString();
        b.send(frame("media", "id", media));
        assertEquals(b64(JPEG), b.last("media").get("data").getAsString());
        c.send(frame("media", "id", media));
        assertFalse(c.last("media").has("data"));

        // under another name is not offered, and never goes under the real one instead
        b.clear();
        a.send(frame("send", "chat", chat, "text", "secret", "as", "Mask"));
        assertNull(b.last("msg"));

        b.send(frame("history", "chat", chat));
        assertEquals(2, b.last("history").getAsJsonArray("msgs").size());
    }

    @Test
    void groups() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello(), c = new Phone("Clara").hello();
        a.send(frame("create_group", "name", "Base", "members", List.of("Boris")));
        String id = a.last("chat").getAsJsonObject("chat").get("id").getAsString();
        c.send(frame("add_member", "chat", id, "nick", "Clara"));
        assertEquals("no_chat", c.error());
        c.send(frame("rename", "chat", id, "name", "Mine"));
        c.send(frame("group_avatar", "nick", id, "data", b64(JPEG)));
        assertEquals("no_chat", c.error());
        b.send(frame("add_member", "chat", id, "nick", "Clara"));
        assertEquals(3, c.last("chat").getAsJsonObject("chat").getAsJsonArray("members").size());
        c.send(frame("leave", "chat", id));
        assertEquals(id, c.last("left").get("chat").getAsString());
        c.send(frame("history", "chat", id));
        assertEquals("no_chat", c.error());
    }

    @Test
    void limits() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello();
        for (int i = 0; i < Chats.GROUPS_PER_HOUR; i++) {
            time += 11_000;
            a.send(frame("create_group", "name", "g" + i));
        }
        time += 11_000;
        a.clear();
        a.send(frame("create_group", "name", "one more"));
        assertEquals("slow_down", a.error());

        time += 11_000;
        String chat = dm(a, b);
        a.send(frame("upload", "chat", chat, "kind", "voice", "data", b64(new byte[Chats.MAX_MEDIA + 1])));
        assertEquals("bad_media", a.error());
        a.send(frame("send", "chat", chat, "text", "x".repeat(9000)));
        assertEquals("bad_frame", a.error());

        time += 11_000;
        a.clear();
        for (int i = 0; i <= Hub.RATE_PER_10S; i++) a.send(frame("chats"));
        assertEquals("slow_down", a.error());
    }

    @Test
    void nothingAPhoneSendsStopsTheServer() throws IOException {
        start(null);
        Phone a = new Phone("Anna");
        a.send(frame("chats"));
        assertEquals("not_logged_in", a.error());
        a.hello();
        for (String bad : new String[]{"", "{", "[]", "null", "{\"t\":5}", "{\"t\":null}", "{'t':'chats'}",
                "{\"t\":\"history\",\"chat\":{}}", "{\"t\":\"loc\",\"to\":5,\"x\":1e999999999}",
                "{\"t\":\"read\",\"chat\":[1],\"id\":1e400}", "{\"t\":\"phone\",\"st\":[{},1e99,\"x\"],\"m\":99999999999999999999}",
                "{\"t\":\"send\",\"chat\":\"x\",\"text\":" + "[".repeat(5000) + "]".repeat(5000) + "}",
                "[".repeat(100_000), "{\"t\":\"table\",\"to\":[1,null],\"data\":7}", "{\"t\":\"model_put\",\"data\":[]}",
                "{\"t\":\"blocks\",\"nicks\":\"Anna\"}", "{\"t\":\"upload\",\"data\":\"***\"}",
                "{\"t\":\"feed_post\",\"data\":5}", "{\"t\":\"scores\",\"game\":{}}", "{\"t\":\"paid\"}"}) {
            time += 11_000;
            a.send(bad);
        }
        a.raw(true, new byte[0]);
        a.raw(true, new byte[]{4, 1, 2});
        time += 11_000;
        a.clear();
        a.send(frame("casino_get"));
        assertEquals("unknown_type", a.error());
        a.send(frame("chats"));
        assertNotNull(a.last("chats"));
        assertEquals(List.of(), warnings);
    }

    // ---- calls ----

    @Test
    void soundGoesOnlyToTheOneWhoAccepted() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello(), c = new Phone("Clara").hello();
        byte[] voice = {1, 10, 20};
        a.send(frame("call", "to", "Boris", "op", "invite"));
        a.raw(true, voice);
        assertEquals(0, b.binary.size());
        c.send(frame("call", "to", "Anna", "op", "accept")); // not the one who was rung
        c.raw(true, voice);
        assertEquals(0, a.binary.size());
        b.send(frame("call", "to", "Anna", "op", "accept"));
        a.raw(true, voice);
        assertArrayEquals(voice, b.binary.getFirst());
        assertEquals(0, c.binary.size());
        a.raw(true, new byte[]{6, 9, 9}); // the word about other voice chats passes too
        assertEquals(2, b.binary.size());
        a.send(frame("call", "to", "Boris", "op", "end"));
        a.raw(true, voice);
        assertEquals(2, b.binary.size());

        // a group call: members only
        a.send(frame("create_group", "name", "G", "members", List.of("Boris")));
        String id = a.last("chat").getAsJsonObject("chat").get("id").getAsString();
        c.send(frame("group_call", "chat", id, "op", "join"));
        assertEquals("no_chat", c.error());
        a.send(frame("group_call", "chat", id, "op", "join"));
        assertEquals("ring", b.last("group_call").get("op").getAsString());
        b.send(frame("group_call", "chat", id, "op", "join"));
        b.clear();
        c.clear();
        a.raw(true, voice);
        assertArrayEquals(new byte[]{3, 4, 'A', 'n', 'n', 'a', 1, 10, 20}, b.binary.getFirst());
        assertEquals(0, c.binary.size());
    }

    @Test
    void aBlockedOneSeesAPhoneSwitchedOff() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello();
        a.send(frame("blocks", "nicks", List.of("boris")));
        b.send(frame("call", "to", "Anna", "op", "invite"));
        assertEquals("unavailable", b.last("call").get("op").getAsString());
        b.send(frame("game", "to", "Anna", "op", "invite", "id", "g1"));
        assertEquals("unavailable", b.last("game").get("op").getAsString());
        b.send(frame("table", "to", List.of("Anna"), "app", "list", "id", "x", "data", "d"));
        assertTrue(b.last("table").get("off").getAsBoolean());
    }

    // ---- 3D models ----

    private static byte[] png(int w, int h) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R',
                0, 0, (byte) (w >> 8), (byte) w, 0, 0, (byte) (h >> 8), (byte) h});
        return out.toByteArray();
    }

    private static String model(int w, int pngW, String cube) {
        return "{\"v\":1,\"textures\":[{\"w\":" + w + ",\"h\":16,\"png\":\"" + b64(png(pngW, 16)) + "\"}],\"cubes\":[" + cube + "]}";
    }

    private static final String CUBE = "{\"from\":[0,0,0],\"to\":[8,8,8],\"rot\":[[0,0,0,1,45]],\"faces\":{\"n\":[0,0,0,8,8,90]}}";

    @Test
    void modelsAreChecked() {
        assertNotNull(Models.clean(model(16, 16, CUBE).getBytes(StandardCharsets.UTF_8)));
        for (String bad : new String[]{
                model(16, 32, CUBE), // the picture is not the size it says
                model(16, 16, ""),
                model(300, 300, CUBE),
                model(16, 16, CUBE.replace("[8,8,8]", "[8,8,513]")),
                model(16, 16, CUBE.replace("8,8,90", "8,17,90")),
                model(16, 16, CUBE.replace("8,8,90", "8,8,45")),
                model(16, 16, CUBE.replace("\"n\":[0,", "\"n\":[1,")),
                model(16, 16, CUBE.replace("1,45", "3,45")),
                model(16, 16, CUBE.replace("\"from\"", "\"x\":1,\"from\"")),
                model(16, 16, (CUBE + ",").repeat(256) + CUBE),
                model(16, 16, CUBE).replace("\"v\":1", "\"v\":2"),
                "[".repeat(10_000)}) {
            assertNull(Models.clean(bad.getBytes(StandardCharsets.UTF_8)), bad.length() > 300 ? bad.substring(0, 300) : bad);
        }
        assertNull(Models.clean(new byte[Models.MAX_MODEL + 1]));
    }

    @Test
    void onlyTheArtistAndTheOwnerUpload() throws IOException {
        start("owner=Olga\nartist=" + account("Anna") + "\n");
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello(), o = new Phone("Olga").hello();
        String data = b64(model(16, 16, CUBE).getBytes(StandardCharsets.UTF_8));
        b.send(frame("model_put", "name", "M", "data", data));
        assertEquals("not_artist", b.last("model_error").get("code").getAsString());
        b.send(frame("skin_state", "orders", "open"));
        assertEquals("not_artist", b.last("skins_error").get("code").getAsString());
        b.send(frame("skin_code", "work", "demo_elf"));
        assertEquals("not_artist", b.last("skins_error").get("code").getAsString());

        a.send(frame("model_put", "name", "M", "data", data));
        String id = a.last("models").get("added").getAsString();
        assertTrue(a.last("models").get("can").getAsBoolean());
        b.send(frame("model_get", "id", id));
        assertTrue(b.last("model").has("data"));
        b.send(frame("model_get", "id", "../state.json"));
        assertEquals("gone", b.last("model_error").get("code").getAsString());
        b.send(frame("model_delete", "id", id));
        assertEquals("not_artist", b.last("model_error").get("code").getAsString());
        o.send(frame("model_delete", "id", id));
        assertEquals(0, o.last("models").getAsJsonArray("items").size());

        a.send(frame("skin_code", "work", "demo_elf"));
        String code = a.last("skin_code").get("code").getAsString();
        b.send(frame("skin_review", "work", "demo_elf", "code", code, "text", "lovely"));
        assertEquals("demo_elf", b.last("skins").get("reviewed").getAsString());
    }

    @Test
    void ideasGoToTheOwnerAndPostsAreOnesOwn() throws IOException {
        start("owner=Olga\n");
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello(), o = new Phone("Olga").hello();
        a.send(frame("idea", "text", "more hats please"));
        assertEquals("Anna", o.last("idea_new").getAsJsonObject("idea").get("nick").getAsString());
        assertNull(b.last("idea_new"));
        b.send(frame("my_ideas"));
        assertEquals(0, b.last("ideas").getAsJsonArray("ideas").size());
        b.send(frame("idea_reply", "id", 1, "status", "done", "reply", "no"));
        assertEquals("not_seller", b.error());

        a.send(frame("feed_post", "text", "hello", "nonce", "p"));
        long id = a.last("feed_posted").getAsJsonObject("post").get("id").getAsLong();
        b.send(frame("feed_delete", "id", id));
        assertEquals("not_yours", b.last("feed_error").get("code").getAsString());
        b.send(frame("feed_comment", "id", id, "text", "hi"));
        assertEquals(1, b.last("feed_comments").getAsJsonArray("list").size());
        o.send(frame("feed_delete", "id", id));
        assertNotNull(a.last("feed_gone"));
    }

    // ---- what is kept ----

    @Test
    void keptOverARestartAndNotHandedToAnotherAccount() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello();
        String number = a.last("welcome").getAsJsonObject("numbers").get("mine").getAsString();
        String chat = dm(a, b);
        a.send(frame("send", "chat", chat, "text", "kept"));
        server.close();
        assertTrue(Files.exists(folder.resolve("state.json")));

        start(null);
        a.clear();
        a.hello();
        JsonObject welcome = a.last("welcome");
        assertEquals(number, welcome.getAsJsonObject("numbers").get("mine").getAsString());
        assertEquals("kept", welcome.getAsJsonArray("chats").get(0).getAsJsonObject().getAsJsonObject("last").get("text").getAsString());

        server.quit(a.id);
        Phone other = new Phone("Anna", UUID.randomUUID()).hello();
        assertEquals(0, other.last("welcome").getAsJsonArray("chats").size());
        assertNotEquals(number, other.last("welcome").getAsJsonObject("numbers").get("mine").getAsString());
    }

    private static final String OFFLINE = Config.OFFLINE_ALLOW + "=true\n";

    @Test
    void anotherCaseOfANameTakesNothingInOfflineMode() throws IOException {
        start(OFFLINE, true);
        Phone a = new Phone("Anna", made("Anna")).hello(), b = new Phone("Boris", made("Boris")).hello();
        String number = a.last("welcome").getAsJsonObject("numbers").get("mine").getAsString();
        String chat = dm(a, b);
        a.send(frame("send", "chat", chat, "text", "kept"));

        // while she is on, and after she has gone
        for (int i = 0; i < 2; i++) {
            Phone thief = new Phone("ANNA", made("ANNA")).hello();
            assertNull(thief.last("welcome"));
            assertEquals("nick_taken", thief.error());
            thief.send(frame("history", "chat", chat));
            assertNull(thief.last("history"));
            if (i == 0) {
                a.clear();
                a.send(frame("history", "chat", chat)); // her phone was not switched off by it
                assertNotNull(a.last("history"));
            }
            server.quit(thief.id);
            server.quit(a.id);
        }
        a.clear();
        a.hello();
        assertEquals(number, a.last("welcome").getAsJsonObject("numbers").get("mine").getAsString());
        assertEquals(1, a.last("welcome").getAsJsonArray("chats").size());
        assertEquals(1, warnings.stream().filter(w -> w.contains("ANNA")).count());

        // the same name under a UUID made some other way is refused as well: nothing is wiped
        server.quit(a.id);
        Phone other = new Phone("Anna", UUID.randomUUID()).hello();
        assertNull(other.last("welcome"));
        a.clear();
        a.hello();
        assertEquals(1, a.last("welcome").getAsJsonArray("chats").size());
    }

    @Test
    void aPlayerWithNoAccountIsRefusedInOnlineMode() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello(), b = new Phone("Boris").hello();
        dm(a, b);
        server.quit(a.id);
        Phone let = new Phone("Anna", made("Anna")).hello(); // let in by an authorisation mod
        assertNull(let.last("welcome"));
        a.clear();
        a.hello();
        assertEquals(1, a.last("welcome").getAsJsonArray("chats").size());
    }

    @Test
    void aPhoneThatHasNotSaidHelloIsAnsweredOnlySoOften() throws IOException {
        start(null);
        Phone a = new Phone("Anna");
        for (int i = 0; i < 100; i++) a.send(frame("ping"));
        assertEquals(Hub.KNOCKS_PER_10S, a.got.size());
        a.hello();
        assertNull(a.last("welcome"));
        time += 11_000;
        a.hello();
        assertNotNull(a.last("welcome"));
    }

    private long blobs() throws IOException {
        try (var files = Files.list(folder.resolve("blobs"))) {
            return files.count();
        }
    }

    @Test
    void blobsAreSweptOnlyByAStateThatWasRead() throws IOException {
        start(null);
        Phone a = new Phone("Anna").hello();
        a.send(frame("avatar", "data", b64(JPEG)));
        server.close();
        Path stray = folder.resolve("blobs").resolve("0".repeat(32)), state = folder.resolve("state.json");
        Files.write(stray, JPEG);
        start(null);
        assertEquals(1, blobs()); // the stray one went, the picture stayed
        server.close();

        byte[] good = Files.readAllBytes(state);
        Files.writeString(state, "{broken");
        Files.write(stray, JPEG);
        start(null);
        assertEquals(2, blobs());
        new Phone("Boris").hello();
        server.close();
        start(null); // a new state is read now, but the broken one still lies beside
        assertEquals(2, blobs());
        server.close();

        Files.delete(state); // moved away to be mended
        try (var files = Files.list(folder)) {
            for (Path f : files.filter(f -> f.getFileName().toString().startsWith("state.broken-")).toList()) Files.delete(f);
        }
        start(null);
        assertEquals(2, blobs());
        server.close();

        Files.write(state, good);
        start(null);
        assertEquals(1, blobs());
        a.clear();
        a.hello();
        a.send(frame("avatar_get", "nick", "Anna"));
        assertEquals(b64(JPEG), a.last("avatar_data").get("data").getAsString());
    }

    @Test
    void aBrokenFileIsSetAside() throws IOException {
        Files.writeString(folder.resolve("state.json"), "{broken");
        start(null);
        new Phone("Anna").hello();
        try (var files = Files.list(folder)) {
            assertTrue(files.anyMatch(f -> f.getFileName().toString().startsWith("state.broken-")));
        }
    }

    @Test
    void offInOfflineModeUnlessAllowed() throws IOException {
        List<String> said = new ArrayList<>();
        Platform platform = new Platform() {
            @Override
            public void send(UUID player, List<byte[]> packets) {
            }

            @Override
            public void info(String message) {
            }

            @Override
            public void warn(String message) {
                said.add(message);
            }
        };
        assertNull(UPhoneServer.open(folder, platform, true));
        assertEquals(1, said.size());
        assertTrue(said.getFirst().contains("OFF"));
        assertTrue(said.getFirst().contains(Config.OFFLINE_ALLOW));
        assertTrue(Files.readString(folder.resolve(Config.FILE)).contains(Config.OFFLINE_ALLOW + "=false"));

        UPhoneServer.open(folder, platform, false).close();
        assertEquals(1, said.size());

        Files.writeString(folder.resolve(Config.FILE), "owner=Olga\n" + OFFLINE);
        UPhoneServer.open(folder, platform, true).close();
        assertEquals(3, said.size()); // the mode itself, and the owner anyone can be
    }
}
