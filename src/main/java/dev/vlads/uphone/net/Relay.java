package dev.vlads.uphone.net;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * The phone's line. Normally the WebSocket to the UPhone relay: it connects once the player is in a world, logs in with
 * the nick and the phone's own secret token, and reconnects with a growing pause when the line drops. On a game server
 * that has UPhone's own channel ({@link GameLink}) the same frames go over the game connection instead, without the
 * token and only as far as {@link GameGuard} lets them; a relay address of the player's own comes before both. The
 * rest of the mod does not know which it is. Every frame received is handed to {@link Messenger} on the game thread.
 */
public final class Relay {
    public enum Status {OFF, CONNECTING, ONLINE, NO_SERVER, NICK_TAKEN}

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static volatile WebSocket socket;
    /** Blocks of sound and pictures waiting to go out; on a slow line new ones are dropped instead of piling up. */
    private static final java.util.concurrent.atomic.AtomicInteger mediaQueued = new java.util.concurrent.atomic.AtomicInteger();
    private static Status status = Status.OFF;
    private static long retryAt;
    private static int failures;
    private static long lastPing;
    /** What the relay was last told about whom to show this phone, and when that was last looked at. */
    private static String viewSent = "";
    private static long viewAt;
    private static final long VIEW_EVERY_MS = 10_000;
    private static volatile long pingAt;
    private static volatile int pingMs = -1;
    private static boolean games;
    private static boolean feed;
    /** The relay takes several blocks of sound in one message; said at login, forgotten with the line. */
    private static volatile boolean batched;
    private static final SoundBatch sound = new SoundBatch();
    /** The JDK socket refuses a send while another is pending, so frames go one after another. */
    private static CompletableFuture<?> sending = CompletableFuture.completedFuture(null);

    // ---- the game connection ----

    /** How long after joining the server has to register the channel before the relay is dialled. */
    private static final long CHANNEL_WAIT_MS = 3000;
    /** Calls' sound and pictures share the game's own line: no more than this a second. */
    private static final int GAME_MEDIA_PER_SECOND = 400_000;
    private static volatile boolean game;
    /** Grows with every change of transport: a connect still on its way is not wanted after one. */
    private static int epoch;
    /** The connection the player is on, when it was first seen, and the one the game transport belongs to. */
    private static Object seen, bound;
    private static long seenAt, helloAt, mediaSecond;
    private static int mediaBytes;
    private static String scope = "", serverName = "";
    private static final GameFrames.Assembler incoming = new GameFrames.Assembler(GameFrames.MAX_IN);

    private Relay() {
    }

    public static Status status() {
        return status;
    }

    /** The server the phone is on over the game connection, as the player knows it; empty on the relay. */
    public static String server() {
        return game ? serverName : "";
    }

    /** True while the phone talks to the game server and not to the relay. */
    public static boolean game() {
        return game;
    }

    /** Names what is kept apart for that game server; empty for the relay. */
    public static String scope() {
        return scope;
    }

    /** Called every client tick. */
    public static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        var connection = mc.getConnection();
        if (connection != seen) { // joined, left, or a proxy moved the player to another server
            seen = connection;
            seenAt = now;
        }
        String url = PhoneConfig.get().server;
        boolean own = !PhoneConfig.DEFAULT_SERVER.equals(url); // the player's own relay comes before the game server's
        boolean channel = !own && mc.player != null && connection != null && GameLink.available();
        if (game && (connection != bound || own || mc.player != null && !channel)) switchTo(false, mc);
        if (mc.player == null) return; // the phone is used in a world; stay connected to the relay after leaving it
        if (channel && !game) switchTo(true, mc);
        if (Link.down()) { // flight mode, or no Wi-Fi and no mobile signal: off the network until there is one; the relay keeps the mail
            if (game ? status != Status.OFF : socket != null) {
                if (game) { // there is no line to drop, so what would end with it is said
                    Calls.end();
                    Radio.stopHosting();
                    Radio.leave();
                }
                reconnect();
                Messenger.onDisconnected();
                CallMedia.micMuted = CallMedia.speakerMuted = CallMedia.cameraOff = false;
            }
            status = Status.OFF;
            return;
        }
        if (game) {
            // Said again, ever more rarely, while the server does not answer.
            if ((status == Status.OFF || status == Status.CONNECTING) && now >= retryAt) hello(mc);
        } else {
            if (url == null || url.isBlank() || !keepsSecret(url)) {
                status = Status.NO_SERVER;
                return;
            }
            // Just joined: the server may yet register its channel, and then the relay is not wanted at all.
            boolean waiting = !own && connection != null && now - seenAt < CHANNEL_WAIT_MS;
            if (socket == null && !waiting && status != Status.CONNECTING && status != Status.NICK_TAKEN && now >= retryAt) connect(url, mc);
        }
        flushSound(now);
        if (!game && status == Status.ONLINE && now - lastPing > 30_000) {
            lastPing = now;
            WebSocket ws = socket;
            // A protocol ping keeps the line open; the relay answers it without waking up, so it costs nothing.
            if (ws != null) ws.sendPing(java.nio.ByteBuffer.allocate(0));
        }
        if (status == Status.ONLINE && now - viewAt > VIEW_EVERY_MS) {
            viewAt = now;
            JsonObject view = json("view");
            addView(view, mc);
            String text = view.toString();
            if (!text.equals(viewSent) && send(view)) viewSent = text; // nothing is sent while nothing changes
        }
    }

    /** From one transport to the other, or to another server: nothing the phone knew over the old line stays. */
    private static void switchTo(boolean toGame, Minecraft mc) {
        reconnect();
        synchronized (Relay.class) {
            epoch++;
            game = toGame;
            bound = toGame ? mc.getConnection() : null;
            incoming.reset();
        }
        games = feed = more = market = services = plain = gifts = loops = loops2 = loops3 = table = bugs = false;
        pingAt = 0;
        pingMs = -1;
        viewSent = "";
        serverName = "";
        scope = "";
        if (toGame) {
            var data = mc.getCurrentServer();
            var local = mc.getSingleplayerServer();
            String where = local != null ? local.getWorldData().getLevelName() : data != null ? data.ip : "?";
            serverName = where;
            scope = scopeOf((local != null ? "local:" : "") + where);
        }
        Messenger.reset();
    }

    /** A file name for that server: readable, and never a path. */
    static String scopeOf(String server) {
        String s = server.toLowerCase(java.util.Locale.ROOT);
        String readable = s.replaceAll("[^a-z0-9-]", "_");
        if (readable.length() > 40) readable = readable.substring(0, 40);
        return readable + "-" + Integer.toHexString(s.hashCode());
    }

    private static void hello(Minecraft mc) {
        status = Status.CONNECTING;
        long now = System.currentTimeMillis();
        failures++;
        retryAt = now + Math.min(60_000, 5_000L << Math.min(4, failures - 1));
        JsonObject hello = json("hello"); // no token, no account id, no nick: the server knows who is connected
        addPhone(hello);
        addView(hello, mc);
        viewSent = "";
        viewAt = now - VIEW_EVERY_MS + 2000;
        synchronized (Relay.class) {
            incoming.reset();
        }
        send(hello);
    }

    /** What this phone can read and show. */
    private static void addPhone(JsonObject hello) {
        hello.addProperty("v", 1);
        hello.addProperty("digits", Numbers.DIGITS); // the relay takes money for long numbers only to a phone that reads them
        hello.addProperty("phones", true); // reads payments for phone models too
        hello.addProperty("wear", true); // and for headphones, stickers and the later charms
        hello.addProperty("requests", true); // shows the seller which orders came without money
        hello.addProperty("plain", true); // shows posts without a photo
        hello.addProperty("dark", true); // shows a chat whose sender goes by another name
    }

    /** Whom this phone wants to hear about, and the Minecraft server it is on (the relay tells that to the seller only). */
    private static void addView(JsonObject to, Minecraft mc) {
        com.google.gson.JsonArray follow = new com.google.gson.JsonArray();
        // A game server is not told who the contacts are: it has its own players to report on.
        Messenger.follow(!game).forEach(follow::add);
        to.add("follow", follow);
        to.addProperty("deaf", !dev.vlads.uphone.PhoneConfig.get().hearOthers); // then others' music is not sent here
        if (game) return;
        var server = mc.getCurrentServer();
        to.addProperty("where", server != null ? server.ip : mc.hasSingleplayerServer() ? "singleplayer" : "");
    }

    /**
     * The phone's key goes in the first frame, so the line must be encrypted: a plain {@code ws://} is taken only for a
     * relay on this very computer.
     */
    private static boolean keepsSecret(String url) {
        try {
            URI to = URI.create(url);
            if ("wss".equalsIgnoreCase(to.getScheme())) return true;
            String host = to.getHost();
            return "ws".equalsIgnoreCase(to.getScheme()) && host != null
                    && (host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("[::1]"));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static void connect(String url, Minecraft mc) {
        status = Status.CONNECTING;
        int made = epoch;
        String nick = mc.getUser().getName();
        CompletableFuture<WebSocket> connecting;
        try {
            connecting = HTTP.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .buildAsync(URI.create(url), new Listener());
        } catch (RuntimeException e) {
            connecting = CompletableFuture.failedFuture(e);
        }
        connecting.whenComplete((ws, err) -> mc.execute(() -> {
                    if (made != epoch) { // the phone has gone over to another line meanwhile
                        if (ws != null) ws.abort();
                        return;
                    }
                    if (err != null) {
                        UPhone.LOG.info("UPhone relay not reachable: {}", err.toString());
                        dropped();
                        return;
                    }
                    socket = ws;
                    JsonObject hello = json("hello");
                    hello.addProperty("nick", nick);
                    hello.addProperty("uuid", mc.getUser().getProfileId().toString()); // the account, for a ban that follows it
                    hello.addProperty("token", PhoneConfig.get().token());
                    hello.addProperty("news", true); // tell in the welcome what happened to one's videos
                    addPhone(hello);
                    addView(hello, mc);
                    viewSent = ""; // chats are not here yet: what they add goes in the first "view"
                    viewAt = System.currentTimeMillis() - VIEW_EVERY_MS + 2000;
                    send(hello);
                }));
    }

    private static void dropped() {
        socket = null;
        forgetSound();
        if (status == Status.NICK_TAKEN) return;
        status = Status.OFF;
        failures++;
        long pause = Math.min(60_000, 2_000L << Math.min(5, failures - 1));
        retryAt = System.currentTimeMillis() + pause;
        Messenger.onDisconnected();
    }

    /** Times the way to the relay and back; the answer shows in {@link #pingMs}. */
    public static synchronized void ping() {
        WebSocket ws = socket;
        if (ws == null) {
            pingMs = -1;
            return;
        }
        pingAt = System.nanoTime();
        ws.sendPing(java.nio.ByteBuffer.allocate(0));
    }

    /** Milliseconds to the relay and back, as last measured; over the game connection the game's own figure; -1 while not known. */
    public static int pingMs() {
        if (status != Status.ONLINE) return -1;
        if (!game) return pingMs;
        Minecraft mc = Minecraft.getInstance();
        var net = mc.getConnection();
        var info = net == null || mc.player == null ? null : net.getPlayerInfo(mc.player.getUUID());
        return info == null ? -1 : info.getLatency();
    }

    /** The relay passes moves of games between two players; one not yet updated does not. */
    public static boolean games() {
        return status == Status.ONLINE && games;
    }

    /** The relay keeps the photo feed; one not yet updated does not. */
    public static boolean feed() {
        return status == Status.ONLINE && feed;
    }

    static void onFeed(boolean has) {
        feed = has;
    }

    private static boolean more;

    /** The relay keeps comments, videos, stories, radios, debts and health; one not yet updated does not. */
    public static boolean more() {
        return status == Status.ONLINE && more;
    }

    static void onMore(boolean has) {
        more = has;
    }

    private static boolean market;

    /** The relay keeps the marketplace; one not yet updated does not. */
    public static boolean market() {
        return status == Status.ONLINE && market;
    }

    static void onMarket(boolean has) {
        market = has;
    }

    private static boolean services;

    /** The marketplace takes services too; a relay not yet updated would list one as a thing. */
    public static boolean services() {
        return status == Status.ONLINE && services;
    }

    static void onServices(boolean has) {
        services = has;
    }

    private static boolean plain, gifts, loops, loops2, loops3;

    /** The relay keeps posts without a photo. */
    public static boolean plain() {
        return status == Status.ONLINE && plain;
    }

    /** The relay takes an item bought for another player. */
    public static boolean gifts() {
        return status == Status.ONLINE && gifts;
    }

    /** The relay keeps loops (short videos). */
    public static boolean loops() {
        return status == Status.ONLINE && loops;
    }

    /** The relay keeps comments, profiles, followers and views of loops. */
    public static boolean loops2() {
        return loops() && loops2;
    }

    /** The relay knows hashtags, music and duets of videos, and gives one video by its number. */
    public static boolean loops3() {
        return loops() && loops3;
    }

    static void onExtras(boolean hasPlain, boolean hasGifts, boolean hasLoops, boolean hasLoops2, boolean hasLoops3, boolean hasBatch) {
        plain = hasPlain;
        gifts = hasGifts;
        loops = hasLoops;
        loops2 = hasLoops2;
        loops3 = hasLoops3;
        batched = hasBatch;
    }

    private static boolean bugs;

    /** The relay takes bug reports; one not yet updated does not, and a game server's own never does. */
    public static boolean bugs() {
        return status == Status.ONLINE && bugs && !game;
    }

    static void onBugs(boolean has) {
        bugs = has;
    }

    private static boolean table;

    /** The relay has tables for card games and shared lists; one not yet updated does not. */
    public static boolean tables() {
        return status == Status.ONLINE && table;
    }

    static void onTable(boolean has) {
        table = has;
    }

    /**
     * Tells up to three others at a table something; {@code app} is "durak", "uno" or "list". The answer, and what
     * they tell, comes to {@code Messenger.HANDLERS} as "table" with from, app, id and data, or off when one is gone.
     */
    public static boolean table(java.util.Collection<String> to, String app, String id, String data) {
        JsonObject o = json("table");
        com.google.gson.JsonArray names = new com.google.gson.JsonArray();
        to.forEach(names::add);
        o.add("to", names);
        o.addProperty("app", app);
        o.addProperty("id", id);
        o.addProperty("data", data);
        return send(o);
    }

    /** The relay accepted us. */
    static void onWelcome(boolean passesGames) {
        games = passesGames;
        status = Status.ONLINE;
        failures = 0;
        lastPing = System.currentTimeMillis();
    }

    static void onNickTaken() {
        status = Status.NICK_TAKEN;
    }

    /** Try again now, e.g. after the server address changed. */
    public static void reconnect() {
        WebSocket ws = socket;
        socket = null;
        if (ws != null) ws.abort();
        forgetSound();
        status = Status.OFF;
        failures = 0;
        retryAt = 0;
    }

    public static synchronized boolean send(JsonObject obj) {
        if (game) {
            if (status == Status.OFF) return false;
            JsonObject frame = GameGuard.outgoing(obj);
            return frame != null && sendGame(frame.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8), false);
        }
        WebSocket ws = socket;
        if (ws == null) return false;
        String text = obj.toString();
        sending = sending.handle((a, b) -> null).thenCompose(a -> ws.sendText(text, true));
        return true;
    }

    /** A binary frame of a call or of music (sound or a picture), from any thread. */
    static synchronized void sendMedia(byte[] data) {
        sendMedia(data, SoundBatch.together(data[0]));
    }

    /** As {@link #sendMedia(byte[])}, but waiting for at most {@code together} blocks: a voice is not held like music. */
    static synchronized void sendMedia(byte[] data, int together) {
        if (game) {
            if (status != Status.ONLINE) return;
            long second = System.currentTimeMillis() / 1000;
            if (second != mediaSecond) {
                mediaSecond = second;
                mediaBytes = 0;
            }
            if (mediaBytes + data.length > GAME_MEDIA_PER_SECOND) return; // dropped, as on a slow line
            mediaBytes += data.length;
            sendGame(data, true);
            return;
        }
        if (!batched || together <= 1) {
            binary(data, 1);
            return;
        }
        SoundBatch.Out out = sound.add(data, together, System.currentTimeMillis());
        if (out != null) binary(out.data(), out.blocks());
    }

    private static synchronized void flushSound(long now) {
        for (SoundBatch.Out out : sound.due(now)) binary(out.data(), out.blocks());
    }

    private static synchronized void forgetSound() {
        batched = false;
        sound.clear();
    }

    private static void binary(byte[] data, int blocks) {
        WebSocket ws = socket;
        if (ws == null || mediaQueued.get() > 24) return; // about a second of sound behind
        mediaQueued.addAndGet(blocks);
        sending = sending.handle((a, b) -> null).thenCompose(a -> ws.sendBinary(java.nio.ByteBuffer.wrap(data), true))
                .whenComplete((a, b) -> mediaQueued.addAndGet(-blocks));
    }

    /** All the chunks of a frame at once: callers hold the class's lock, so none come between. */
    private static boolean sendGame(byte[] data, boolean binary) {
        var parts = GameFrames.split(data, binary, GameFrames.MAX_OUT);
        if (parts == null || Minecraft.getInstance().getConnection() != bound) return false;
        try {
            parts.forEach(GameLink::send);
            return true;
        } catch (RuntimeException e) { // the connection went while a sound thread was sending
            UPhone.LOG.debug("Could not send to the game server", e);
            return false;
        }
    }

    /** A payload of the game server's channel. Game thread. */
    static void fromGame(byte[] payload) {
        GameFrames.Frame frame;
        synchronized (Relay.class) {
            // Nothing is taken before "hello", off the network, or from a connection the phone is no longer bound to.
            if (!game || status == Status.OFF || Minecraft.getInstance().getConnection() != bound) return;
            frame = incoming.add(payload);
        }
        if (frame == null) return;
        try {
            if (frame.binary()) {
                if (frame.data().length <= 128 * 1024) CallMedia.receive(frame.data());
                return;
            }
            JsonObject m = GameGuard.incoming(JsonParser.parseString(
                    new String(frame.data(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject());
            if (m != null) Messenger.handle(m);
        } catch (RuntimeException | StackOverflowError e) {
            UPhone.LOG.warn("Bad frame from the game server", e);
        }
    }

    public static JsonObject json(String type) {
        JsonObject o = new JsonObject();
        o.addProperty("t", type);
        return o;
    }

    private static final class Listener implements WebSocket.Listener {
        private final StringBuilder buffer = new StringBuilder();
        private final java.io.ByteArrayOutputStream binary = new java.io.ByteArrayOutputStream();

        @Override
        public CompletionStage<?> onBinary(WebSocket ws, java.nio.ByteBuffer data, boolean last) {
            byte[] part = new byte[data.remaining()];
            data.get(part);
            if (binary.size() + part.length <= 128 * 1024) binary.writeBytes(part);
            if (last) {
                byte[] whole = binary.toByteArray();
                binary.reset();
                if (ws == socket) CallMedia.receive(whole);
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPong(WebSocket ws, java.nio.ByteBuffer message) {
            long asked = pingAt;
            if (asked != 0) {
                pingMs = (int) ((System.nanoTime() - asked) / 1_000_000);
                pingAt = 0;
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String text = buffer.toString();
                buffer.setLength(0);
                Minecraft.getInstance().execute(() -> {
                    if (ws != socket) return;
                    try {
                        Messenger.handle(JsonParser.parseString(text).getAsJsonObject());
                    } catch (RuntimeException e) {
                        UPhone.LOG.warn("Bad frame from the UPhone relay", e);
                    }
                });
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int code, String reason) {
            UPhone.LOG.info("The UPhone relay closed the line: {} {}", code, reason);
            Minecraft.getInstance().execute(() -> {
                if (ws != socket) return;
                if (code == 4001) onNickTaken();
                dropped();
            });
            return null;
        }

        @Override
        public void onError(WebSocket ws, Throwable error) {
            UPhone.LOG.info("The UPhone relay line failed: {}", String.valueOf(error));
            Minecraft.getInstance().execute(() -> {
                if (ws == socket) dropped();
            });
        }
    }
}
