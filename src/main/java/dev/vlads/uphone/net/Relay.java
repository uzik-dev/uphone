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
 * The WebSocket to the UPhone relay. Connects once the player is in a world, logs in with the nick and the
 * phone's own secret token, and reconnects with a growing pause when the line drops. Every frame received is
 * handed to {@link Messenger} on the game thread.
 */
public final class Relay {
    public enum Status {OFF, CONNECTING, ONLINE, NO_SERVER, NICK_TAKEN}

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static volatile WebSocket socket;
    /** Call frames waiting to go out; on a slow line new ones are dropped instead of piling up. */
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
    /** The JDK socket refuses a send while another is pending, so frames go one after another. */
    private static CompletableFuture<?> sending = CompletableFuture.completedFuture(null);

    private Relay() {
    }

    public static Status status() {
        return status;
    }

    /** Called every client tick. */
    public static void tick(Minecraft mc) {
        if (mc.player == null) return; // the phone is used in a world; stay connected after leaving it
        if (Link.down()) { // flight mode, or no Wi-Fi and no mobile signal: off the network until there is one; the relay keeps the mail
            if (socket != null) {
                reconnect();
                Messenger.onDisconnected();
                CallMedia.micMuted = CallMedia.speakerMuted = CallMedia.cameraOff = false;
            }
            status = Status.OFF;
            return;
        }
        String url = PhoneConfig.get().server;
        if (url == null || url.isBlank() || !keepsSecret(url)) {
            status = Status.NO_SERVER;
            return;
        }
        long now = System.currentTimeMillis();
        if (socket == null && status != Status.CONNECTING && status != Status.NICK_TAKEN && now >= retryAt) connect(url, mc);
        if (status == Status.ONLINE && now - lastPing > 30_000) {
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

    /** Whom this phone wants to hear about, and the Minecraft server it is on (the relay tells that to the seller only). */
    private static void addView(JsonObject to, Minecraft mc) {
        com.google.gson.JsonArray follow = new com.google.gson.JsonArray();
        Messenger.follow().forEach(follow::add);
        to.add("follow", follow);
        to.addProperty("deaf", !dev.vlads.uphone.PhoneConfig.get().hearOthers); // then others' music is not sent here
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
                    hello.addProperty("v", 1);
                    hello.addProperty("digits", Numbers.DIGITS); // the relay takes money for long numbers only to a phone that reads them
                    hello.addProperty("phones", true); // reads payments for phone models too
                    hello.addProperty("wear", true); // and for headphones, stickers and the later charms
                    hello.addProperty("requests", true); // shows the seller which orders came without money
                    hello.addProperty("plain", true); // shows posts without a photo
                    hello.addProperty("dark", true); // shows a chat whose sender goes by another name
                    addView(hello, mc);
                    viewSent = ""; // chats are not here yet: what they add goes in the first "view"
                    viewAt = System.currentTimeMillis() - VIEW_EVERY_MS + 2000;
                    send(hello);
                }));
    }

    private static void dropped() {
        socket = null;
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

    /** Milliseconds to the relay and back, as last measured; -1 while not known. */
    public static int pingMs() {
        return status == Status.ONLINE ? pingMs : -1;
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

    private static boolean plain, gifts, loops;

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

    static void onExtras(boolean hasPlain, boolean hasGifts, boolean hasLoops) {
        plain = hasPlain;
        gifts = hasGifts;
        loops = hasLoops;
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
        status = Status.OFF;
        failures = 0;
        retryAt = 0;
    }

    public static synchronized boolean send(JsonObject obj) {
        WebSocket ws = socket;
        if (ws == null) return false;
        String text = obj.toString();
        sending = sending.handle((a, b) -> null).thenCompose(a -> ws.sendText(text, true));
        return true;
    }

    /** A binary frame of a call (voice or a picture), from any thread. */
    static synchronized void sendMedia(byte[] data) {
        WebSocket ws = socket;
        if (ws == null || mediaQueued.get() > 12) return;
        mediaQueued.incrementAndGet();
        sending = sending.handle((a, b) -> null).thenCompose(a -> ws.sendBinary(java.nio.ByteBuffer.wrap(data), true))
                .whenComplete((a, b) -> mediaQueued.decrementAndGet());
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
