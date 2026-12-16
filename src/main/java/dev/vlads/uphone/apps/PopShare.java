package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.ui.Dangle;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.PhoneStyle;
import dev.vlads.uphone.ui.Popsocket;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shows the phone on the wall ({@link Popsocket}) to the players with the mod near it, as {@code x-pop} frames through
 * {@link Peer}: no change to the relay. Two kinds go out. The place and the look of the phone, when it changes and every
 * few seconds so that a newcomer and the 45 second timeout both hear it; and the picture of its display, cut from the
 * screen as a small JPEG in pieces, only when it has changed, no oftener than every couple of seconds, and to at most
 * {@link #MAX_VIEWERS} players. A player who came near later is sent the last picture once. Frames go out one a few
 * ticks, so a picture is never a burst on the relay's count. With the screen sharing off in Settings, or the darknet on,
 * no picture goes, and in the darknet nothing at all.
 *
 * <p>Nothing received is trusted: kinds, numbers and places are checked, a picture is only a JPEG that is small enough, at
 * most one phone is kept for each player, and the number of players is capped. Nothing a viewer does is sent anywhere
 * (see {@link Popsocket#canTouch}).
 */
public final class PopShare {
    private static final String KIND = "pop";
    public static final int MAX_VIEWERS = 6, PIECE = 3600, MAX_PIECES = 4, SHOT_HEIGHT = 260, LOCAL_HEIGHT = 640;
    /** The bytes of a picture that fit its pieces: a piece of base64 carries three quarters of its length. */
    private static final int MAX_JPEG = PIECE / 4 * 3 * MAX_PIECES;
    private static final double NEAR = 48;
    private static final long SHOT_EVERY_NS = 450_000_000L, PICTURE_EVERY_MS = 2000, PICTURE_KEEP_MS = 25_000, PUT_EVERY_MS = 10_000,
            RX_EVERY_MS = 500;
    private static final Pattern BASE64 = Pattern.compile("[A-Za-z0-9+/=]{1," + PIECE + "}");

    private record Out(List<String> to, JsonObject frame) {
    }

    private static final Deque<Out> QUEUE = new ArrayDeque<>();
    private static final Set<String> SENT_TO = new HashSet<>();
    private static final Object LOCK = new Object();
    private static boolean dirty;
    private static volatile boolean busy;
    private static long putAt, pictureAt, shotAt;
    private static int ticks, seq;
    /** The newest picture of the display and whether it is not yet sent; read from the thread that packs it. */
    private static byte[] jpeg;
    private static int jpegHash;
    private static boolean fresh;
    /** Whether a picture would go anywhere just now, so that the capture does not pack one for nobody. */
    private static volatile boolean wanted;

    /** What a viewer has of a player's picture so far. */
    private static final class Rx {
        int seq = -1, shown = -1, total, got;
        String[] parts = new String[0];
        long decodedAt;
    }

    private static final Map<String, Rx> RX = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Rx> eldest) {
            return size() > 16;
        }
    };

    private PopShare() {
    }

    public static void init() {
        Peer.on(KIND, PopShare::heard);
    }

    /** The phone went up on the wall or was changed: the viewers are told soon. */
    public static void changed() {
        dirty = true;
        pictureAt = 0;
    }

    /** The phone came off the wall: those who were told of it are told it is gone. */
    public static void removed(Popsocket.Mount gone) {
        if (!SENT_TO.isEmpty()) {
            JsonObject o = new JsonObject();
            o.addProperty("a", "del");
            Peer.sendAll(new ArrayList<>(SENT_TO), KIND, o);
        }
        SENT_TO.clear();
        QUEUE.clear();
        synchronized (LOCK) {
            jpeg = null;
            fresh = false;
        }
        dirty = false;
    }

    /** Left the world: nothing of the last phone's frames or picture is to go out for the next one. Sends nothing. */
    public static void reset() {
        SENT_TO.clear();
        QUEUE.clear();
        RX.clear();
        synchronized (LOCK) {
            jpeg = null;
            jpegHash = 0;
            fresh = false;
        }
        dirty = false;
        wanted = false;
    }

    // ---- sending ----

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        ticks++;
        if (PhoneConfig.get().darknet && (!QUEUE.isEmpty() || !SENT_TO.isEmpty())) { // in the darknet nothing goes out at all
            QUEUE.clear();
            SENT_TO.clear();
        }
        if (ticks % 4 == 0 && !QUEUE.isEmpty()) {
            Out next = QUEUE.poll();
            Peer.sendAll(next.to(), KIND, next.frame());
        }
        Popsocket.Mount m = Popsocket.own();
        PhoneConfig cfg = PhoneConfig.get();
        if (m == null || mc.player == null || mc.level == null || ticks % 10 != 0) {
            if (m == null) wanted = false;
            return;
        }
        List<String> near = cfg.darknet ? List.of() : viewers(mc, m);
        wanted = cfg.shareScreen && !cfg.darknet && !near.isEmpty();
        if (!wanted) { // an old picture is not kept for when sharing comes back
            synchronized (LOCK) {
                jpeg = null;
                jpegHash = 0;
                fresh = false;
            }
        }
        List<String> gone = new ArrayList<>(SENT_TO);
        gone.removeIf(n -> near.stream().anyMatch(n::equalsIgnoreCase));
        if (!gone.isEmpty()) { // gone away or out of the darknet's way: told to forget (a missed one times out)
            JsonObject o = new JsonObject();
            o.addProperty("a", "del");
            Peer.sendAll(gone, KIND, o);
            SENT_TO.removeAll(gone);
        }
        if (near.isEmpty()) {
            dirty = false;
            return;
        }
        long now = System.currentTimeMillis();
        List<String> fresher = new ArrayList<>(near);
        fresher.removeIf(n -> SENT_TO.stream().anyMatch(n::equalsIgnoreCase));
        if (QUEUE.size() > 12) QUEUE.clear(); // a slow relay: what is old is not worth sending
        if (dirty || !fresher.isEmpty() || now - putAt >= PUT_EVERY_MS) {
            QUEUE.add(new Out(near, put(m)));
            putAt = now;
            dirty = false;
        }
        SENT_TO.addAll(near);
        if (!cfg.shareScreen) return;
        byte[] current;
        boolean again;
        synchronized (LOCK) {
            current = jpeg;
            again = fresh && now - pictureAt >= PICTURE_EVERY_MS || current != null && now - pictureAt >= PICTURE_KEEP_MS;
            if (again) fresh = false;
        }
        if (current == null) return;
        if (again) {
            pictureAt = now;
            pieces(near, current);
        } else if (!fresher.isEmpty()) {
            pieces(fresher, current); // the newcomers get the last one, once
        }
    }

    private static void pieces(List<String> to, byte[] data) {
        String all = Base64.getEncoder().encodeToString(data);
        int n = (all.length() + PIECE - 1) / PIECE;
        if (n > MAX_PIECES) return;
        int id = ++seq;
        for (int p = 0; p < n; p++) {
            JsonObject o = new JsonObject();
            o.addProperty("a", "img");
            o.addProperty("i", id);
            o.addProperty("n", n);
            o.addProperty("p", p);
            o.addProperty("d", all.substring(p * PIECE, Math.min(all.length(), (p + 1) * PIECE)));
            QUEUE.add(new Out(to, o));
        }
    }

    /** The players with the mod near the phone, not blocked, who could see it. */
    private static List<String> viewers(Minecraft mc, Popsocket.Mount m) {
        List<String> list = new ArrayList<>();
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p == mc.player || p.distanceToSqr(m.x, m.y, m.z) > NEAR * NEAR) continue;
            String nick = p.getGameProfile().name();
            if (!Messenger.online(nick) || Messenger.blocked(nick)) continue;
            list.add(nick);
            if (list.size() >= MAX_VIEWERS) break;
        }
        return list;
    }

    private static JsonObject put(Popsocket.Mount m) {
        JsonObject o = new JsonObject();
        o.addProperty("a", "put");
        o.addProperty("s", m.server);
        o.addProperty("d", m.dim);
        o.addProperty("x", m.x);
        o.addProperty("y", m.y);
        o.addProperty("z", m.z);
        o.addProperty("bx", m.block.getX());
        o.addProperty("by", m.block.getY());
        o.addProperty("bz", m.block.getZ());
        o.addProperty("f", m.face.getName());
        o.addProperty("m", m.make);
        o.addProperty("c", m.color);
        o.addProperty("st", m.style.code());
        o.addProperty("sp", m.style.spot().ordinal());
        JsonArray stickers = new JsonArray();
        m.style.stickers().stream().limit(8).forEach(stickers::add);
        o.add("sk", stickers);
        return o;
    }

    // ---- the picture of the display ----

    /**
     * Called when the whole frame is drawn, phone and all, like a shared screen in a call: while the owner uses the phone
     * on the wall, its display is cut from the screen a couple of times a second. The owner's copy of the wall phone
     * gets the whole of it; the others a small JPEG, only if it differs from the last.
     */
    public static void frameDrawn() {
        if (busy || !Popsocket.using()) return;
        long now = System.nanoTime();
        if (now - shotAt < SHOT_EVERY_NS) return;
        float[] area = Phone.INSTANCE.screenArea();
        if (area == null) return;
        Popsocket.Mount m = Popsocket.own();
        shotAt = now;
        busy = true;
        boolean send = wanted;
        Frames.grab(false, img -> Frames.WORKER.execute(() -> {
            NativeImage big = null;
            try (img) {
                big = Frames.cutRect(img, area[0], area[1], area[2], area[3], LOCAL_HEIGHT);
                if (send) pack(big);
                NativeImage shown = big;
                big = null;
                Minecraft.getInstance().execute(() -> { // the game thread owns the phone and its texture
                    if (Popsocket.own() == m) m.screen.offer(shown);
                    else shown.close();
                });
            } catch (RuntimeException e) {
                UPhone.LOG.debug("Could not cut the phone on the wall", e);
            } finally {
                if (big != null) big.close();
                busy = false;
            }
        }));
    }

    private static void pack(NativeImage big) {
        try (NativeImage small = Frames.cutRect(big, 0, 0, 1, 1, SHOT_HEIGHT)) {
            byte[] data = Frames.jpeg(small, 0.6f);
            for (float quality = 0.5f; data.length > MAX_JPEG && quality > 0.15f; quality -= 0.1f) data = Frames.jpeg(small, quality);
            if (data.length > MAX_JPEG) return;
            int hash = Arrays.hashCode(data);
            synchronized (LOCK) {
                if (hash == jpegHash && jpeg != null) return; // the same picture: nothing new to send
                jpeg = data;
                jpegHash = hash;
                fresh = true;
            }
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.debug("Could not pack the phone on the wall", e);
        }
    }

    // ---- hearing ----

    /** Nothing in it is to be trusted. The sender's nick is the relay's. */
    public static void heard(String from, JsonObject data) {
        Minecraft mc = Minecraft.getInstance();
        PhoneConfig cfg = PhoneConfig.get();
        if (mc.player == null || mc.level == null || cfg.muted.contains(from.toLowerCase(Locale.ROOT)) || cfg.darknet) return;
        if (from.equalsIgnoreCase(mc.player.getGameProfile().name())) return;
        String a = data.has("a") && data.get("a").isJsonPrimitive() ? data.get("a").getAsString() : "";
        try {
            switch (a) {
                case "put" -> hearPut(from, data);
                case "del" -> {
                    Popsocket.forget(from);
                    RX.remove(from.toLowerCase(Locale.ROOT));
                }
                case "img" -> hearPiece(from, data);
                default -> {
                }
            }
        } catch (RuntimeException e) {
            UPhone.LOG.debug("Bad pop frame", e); // one bad frame is left out
        }
    }

    private static void hearPut(String from, JsonObject d) {
        if (Popsocket.seen(from) == null) RX.remove(from.toLowerCase(Locale.ROOT)); // a new phone: its pictures start again
        String server = d.get("s").getAsString(), dim = d.get("d").getAsString();
        if (server.length() > 100 || dim.length() > 64) return;
        Direction face = Direction.byName(d.get("f").getAsString());
        if (face == null || face.getAxis() == Direction.Axis.Y) return;
        double x = d.get("x").getAsDouble(), y = d.get("y").getAsDouble(), z = d.get("z").getAsDouble();
        int bx = d.get("bx").getAsInt(), by = d.get("by").getAsInt(), bz = d.get("bz").getAsInt();
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || Math.abs(x) > 3e7 || Math.abs(z) > 3e7
                || y < -2048 || y > 4096 || Math.abs(bx) > 3e7 || Math.abs(bz) > 3e7 || by < -2048 || by > 4096) return;
        // The spot has to lie on that side of that block: nothing floats off in the air.
        double plane = switch (face) {
            case EAST -> bx + 1;
            case WEST -> bx;
            case SOUTH -> bz + 1;
            default -> bz;
        };
        boolean onX = face.getAxis() == Direction.Axis.X;
        if (Math.abs((onX ? x : z) - plane) > 0.01 || x < bx - 0.01 || x > bx + 1.01 || z < bz - 0.01 || z > bz + 1.01
                || y < by - 0.01 || y > by + 1.01) return;
        Popsocket.Mount m = new Popsocket.Mount(from, server, dim, new BlockPos(bx, by, bz), face, x, y, z);
        m.make = Math.max(0, Math.min(PhoneModel.values().length - 1, d.get("m").getAsInt()));
        m.color = Math.max(0, Math.min(PhoneModel.COLORS.length - 1, d.get("c").getAsInt()));
        List<Integer> stickers = new ArrayList<>();
        if (d.has("sk") && d.get("sk").isJsonArray()) {
            for (var e : d.getAsJsonArray("sk")) {
                if (stickers.size() >= 8) break;
                stickers.add(e.getAsInt());
            }
        }
        int spot = d.has("sp") ? d.get("sp").getAsInt() : 0;
        m.style = PhoneStyle.of(d.get("st").getAsInt(), from).with(stickers).at(Dangle.Spot.of(Math.max(0, spot)));
        m.heardAt = System.currentTimeMillis();
        Popsocket.remember(m);
    }

    private static void hearPiece(String from, JsonObject d) {
        if (Popsocket.seen(from) == null) return; // a picture of a phone that is not known
        int id = d.get("i").getAsInt(), n = d.get("n").getAsInt(), p = d.get("p").getAsInt();
        String piece = d.get("d").getAsString();
        if (n < 1 || n > MAX_PIECES || p < 0 || p >= n || !BASE64.matcher(piece).matches()) return;
        Rx rx = RX.computeIfAbsent(from.toLowerCase(Locale.ROOT), k -> new Rx());
        if (id == rx.shown) return; // it is on the wall already
        if (id != rx.seq || n != rx.total) { // a newer picture starts: what came of an older one is left
            rx.seq = id;
            rx.total = n;
            rx.parts = new String[n];
            rx.got = 0;
        }
        if (rx.parts[p] == null) rx.got++;
        rx.parts[p] = piece;
        if (rx.got < n) return;
        long now = System.currentTimeMillis();
        if (now - rx.decodedAt < RX_EVERY_MS) return;
        rx.decodedAt = now;
        rx.shown = id;
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(String.join("", rx.parts));
        } catch (IllegalArgumentException e) {
            return;
        }
        if (bytes.length > MAX_JPEG) return;
        Popsocket.Mount m = Popsocket.seen(from);
        Frames.WORKER.execute(() -> {
            try {
                NativeImage img = Frames.decodeRemote(bytes, 300); // only a small JPEG
                Minecraft.getInstance().execute(() -> { // the map of phones is the game thread's
                    if (Popsocket.seen(from) == m) m.screen.offer(img);
                    else img.close();
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Bad picture of a phone on the wall", e);
            }
        });
    }
}
