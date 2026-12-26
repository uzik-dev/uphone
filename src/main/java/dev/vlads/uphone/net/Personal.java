package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;
import net.minecraft.client.resources.language.I18n;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A case ({@link #CASE}), a charm ({@link #CHARM}) or a sticker ({@link #STICKER}) of one player's own: they send the
 * seller a picture, the seller approves it at a price or turns it down. The approved case goes to its owner only; an
 * approved charm or sticker that was paid for is in plain sight, so others fetch its picture too. Game thread.
 */
public final class Personal {
    /** A picture waiting for the seller; {@code had} is whether that player already has an approved one. */
    public record Ask(String nick, long v, boolean had) {
    }

    public static final Personal CASE = new Personal("case", "uphone.personal.", 192, 396);
    public static final Personal CHARM = new Personal("charm", "uphone.charm_custom.", 128, 128);

    public static final Personal STICKER = new Personal("sticker", "uphone.sticker_custom.", 96, 96);

    private final String kind, words;
    private final int width, height;
    private boolean waiting, declined;
    /** The relay in use keeps these requests; an older one would take a charm's picture for a case's. */
    private boolean kept;
    /** Version of the own approved picture, 0 while there is none. */
    private long version;
    private Avatars.Picture mine;
    private long mineVersion, askedAt;
    private final List<Ask> asks = new ArrayList<>();
    /** Waiting pictures the seller is looking at, by nick and version; a null value is on its way. */
    private final Map<String, Avatars.Picture> previews = new HashMap<>();
    private final Map<String, Long> previewAsked = new HashMap<>();
    /** Other players' charm pictures by lower-case nick, and when each was last asked for. */
    private final Map<String, Avatars.Picture> others = new HashMap<>();
    private final Map<String, Long> otherVersion = new HashMap<>(), otherAsked = new HashMap<>();

    private Personal(String kind, String words, int width, int height) {
        this.kind = kind;
        this.words = words;
        this.width = width;
        this.height = height;
    }

    private static Personal of(JsonObject m) {
        String kind = m.has("kind") ? m.get("kind").getAsString() : "";
        return kind.equals("charm") ? CHARM : kind.equals("sticker") ? STICKER : CASE;
    }

    static void init() {
        Messenger.HANDLERS.put("personal_data", m -> of(m).data(m));
    }

    void forget() {
        waiting = declined = kept = false;
        version = mineVersion = askedAt = 0;
        Avatars.release(mine);
        mine = null;
        asks.clear();
        previews.values().forEach(Avatars::release);
        previews.clear();
        previewAsked.clear();
        others.values().forEach(Avatars::release);
        others.clear();
        otherVersion.clear();
        otherAsked.clear();
    }

    public boolean waiting() {
        return waiting;
    }

    /** How the texts of this request begin. */
    public String words() {
        return words;
    }

    public boolean kept() {
        return kept;
    }

    public boolean declined() {
        return declined;
    }

    public boolean approved() {
        return version > 0;
    }

    public List<Ask> asks() {
        return List.copyOf(asks);
    }

    /** The own approved picture, or null while there is none or it is on its way. */
    public Avatars.Picture picture() {
        if (version > 0 && mineVersion != version && System.currentTimeMillis() - askedAt > 15_000 && get(Messenger.me(), false)) {
            askedAt = System.currentTimeMillis();
        }
        return mine;
    }

    /** Another player's picture, or null while it is not here; asked again now and then, in case it is a new one. */
    public Avatars.Picture picture(String nick) {
        if (nick.isEmpty() || nick.equalsIgnoreCase(Messenger.me())) return picture();
        String key = nick.toLowerCase(Locale.ROOT);
        long wait = others.containsKey(key) ? 300_000 : 30_000;
        if (System.currentTimeMillis() - otherAsked.getOrDefault(key, 0L) > wait && get(nick, false)) {
            otherAsked.put(key, System.currentTimeMillis());
        }
        return others.get(key);
    }

    /** A waiting picture, for the seller to look at. */
    public Avatars.Picture preview(Ask ask) {
        String key = key(ask.nick(), ask.v());
        Avatars.Picture picture = previews.get(key);
        if (picture == null && System.currentTimeMillis() - previewAsked.getOrDefault(key, 0L) > 15_000 && get(ask.nick(), true)) {
            previewAsked.put(key, System.currentTimeMillis());
        }
        return picture;
    }

    /** Sends the middle of a picture to the seller. */
    public void offer(Path photo) {
        if (!kept) {
            notify(I18n.get("uphone.shop.not_yet"));
            return;
        }
        Avatars.shrink(photo, width, height, this == STICKER, jpeg -> {
            JsonObject o = Relay.json("personal");
            o.addProperty("kind", kind);
            o.addProperty("data", Base64.getEncoder().encodeToString(jpeg));
            if (Relay.send(o)) notify(I18n.get(words + "sent"));
            else notify(I18n.get("uphone.settings.offline"));
        });
    }

    public void withdraw() {
        if (!kept) return;
        JsonObject o = Relay.json("personal");
        o.addProperty("kind", kind);
        o.addProperty("data", "");
        Relay.send(o);
    }

    /** The seller's answer to the picture they saw. */
    public boolean answer(Ask ask, boolean ok, int price) {
        JsonObject o = Relay.json("personal_answer");
        o.addProperty("kind", kind);
        o.addProperty("nick", ask.nick());
        o.addProperty("v", ask.v());
        o.addProperty("ok", ok);
        o.addProperty("price", price);
        if (!Relay.send(o)) return false;
        asks.remove(ask);
        return true;
    }

    private boolean get(String nick, boolean waitingOne) {
        JsonObject o = Relay.json("personal_get");
        o.addProperty("kind", kind);
        o.addProperty("nick", nick);
        o.addProperty("ask", waitingOne);
        return Relay.send(o);
    }

    /** The state as the relay says it in "welcome" and "shop"; an older relay says nothing. */
    static void read(JsonObject m) {
        CASE.read(m, "personal", "asks");
        CHARM.read(m, "personalCharm", "charmAsks");
        STICKER.read(m, "personalSticker", "stickerAsks");
    }

    private void read(JsonObject m, String own, String waitingList) {
        kept = m.has(own);
        if (kept) {
            JsonObject p = m.getAsJsonObject(own);
            boolean wasWaiting = waiting;
            long had = version;
            waiting = p.get("waiting").getAsBoolean();
            declined = p.get("declined").getAsBoolean();
            version = p.get("v").getAsLong();
            if (wasWaiting && !waiting) {
                if (version != had) notify(I18n.get(words + "approved"));
                else if (declined) notify(I18n.get(words + "refused"));
            }
            if (version != mineVersion) { // the old picture is not this one
                askedAt = 0;
                if (version == 0) {
                    Avatars.release(mine);
                    mine = null;
                    mineVersion = 0;
                }
            }
        }
        int before = asks.size();
        asks.clear();
        if (m.has(waitingList)) {
            for (JsonElement e : m.getAsJsonArray(waitingList)) {
                JsonObject o = e.getAsJsonObject();
                asks.add(new Ask(o.get("nick").getAsString(), o.get("v").getAsLong(), o.get("had").getAsBoolean()));
            }
        }
        if (asks.size() > before) notify(I18n.get(words + "new_ask", asks.getLast().nick()));
        // Pictures of requests that are answered or replaced.
        previews.entrySet().removeIf(e -> {
            if (asks.stream().anyMatch(a -> key(a.nick(), a.v()).equals(e.getKey()))) return false;
            Avatars.release(e.getValue());
            return true;
        });
    }

    private void data(JsonObject m) {
        if (!m.has("data")) return;
        long v = m.get("v").getAsLong();
        byte[] data = Base64.getDecoder().decode(m.get("data").getAsString());
        String nick = m.get("nick").getAsString();
        if (m.get("ask").getAsBoolean()) {
            String key = key(nick, v);
            texture(data, "ask", () -> !previews.containsKey(key), picture -> previews.put(key, picture));
        } else if (nick.equalsIgnoreCase(Messenger.me())) {
            texture(data, "personal", () -> version == v && mineVersion != v, picture -> {
                Avatars.release(mine);
                mine = picture;
                mineVersion = v;
            });
        } else {
            String key = nick.toLowerCase(Locale.ROOT);
            if (otherVersion.getOrDefault(key, 0L) == v) return;
            otherVersion.put(key, v);
            texture(data, "personal", () -> otherVersion.getOrDefault(key, 0L) == v,
                    picture -> Avatars.release(others.put(key, picture)));
        }
    }

    /** A sticker is cut out as it is made into a texture, so that everyone sees the same shape. */
    private void texture(byte[] data, String name, BooleanSupplier wanted, Consumer<Avatars.Picture> done) {
        Avatars.texture(data, name, height, this == STICKER ? Personal::dieCut : null, wanted, done);
    }

    /** Rounds the corners of a square picture and gives it the white edge the other stickers have. */
    private static void dieCut(NativeImage img) {
        int w = img.getWidth(), h = img.getHeight();
        float radius = w * 0.24f, edge = w * 0.055f;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float qx = Math.abs(x + 0.5f - w / 2f) - (w / 2f - radius), qy = Math.abs(y + 0.5f - h / 2f) - (h / 2f - radius);
                // How far outside the rounded square: negative inside.
                float out = (float) Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - radius;
                if (out > 0) img.setPixel(x, y, 0x00FFFFFF);
                else if (out > -edge) img.setPixel(x, y, 0xFFFAFAFA);
            }
        }
    }

    private void notify(String text) {
        Banner.notify(Apps.SETTINGS, I18n.get(words + "title"), text);
    }

    private static String key(String nick, long v) {
        return nick.toLowerCase(Locale.ROOT) + " " + v;
    }
}
