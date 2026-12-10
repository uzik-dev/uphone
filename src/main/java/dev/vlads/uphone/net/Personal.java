package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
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

/**
 * A case of one player's own: they send the seller a picture, the seller approves it at a price or turns it down.
 * The approved picture goes to its owner only; nobody else is shown the case. Game thread.
 */
public final class Personal {
    /** A picture waiting for the seller; {@code had} is whether that player already has an approved one. */
    public record Ask(String nick, long v, boolean had) {
    }

    private static final int W = 192, H = 396;
    private static boolean waiting, declined;
    /** Version of the own approved picture, 0 while there is none. */
    private static long version;
    private static Avatars.Picture mine;
    private static long mineVersion, askedAt;
    private static final List<Ask> ASKS = new ArrayList<>();
    /** Waiting pictures the seller is looking at, by nick and version; a null value is on its way. */
    private static final Map<String, Avatars.Picture> PREVIEWS = new HashMap<>();
    private static final Map<String, Long> PREVIEW_ASKED = new HashMap<>();

    private Personal() {
    }

    static void init() {
        Messenger.HANDLERS.put("personal_data", Personal::data);
    }

    public static boolean waiting() {
        return waiting;
    }

    public static boolean declined() {
        return declined;
    }

    public static boolean approved() {
        return version > 0;
    }

    public static List<Ask> asks() {
        return List.copyOf(ASKS);
    }

    /** The own approved picture, or null while there is none or it is on its way. */
    public static Avatars.Picture picture() {
        if (version > 0 && mineVersion != version && System.currentTimeMillis() - askedAt > 15_000 && get(Messenger.me(), false)) {
            askedAt = System.currentTimeMillis();
        }
        return mine;
    }

    /** A waiting picture, for the seller to look at. */
    public static Avatars.Picture preview(Ask ask) {
        String key = key(ask.nick(), ask.v());
        Avatars.Picture picture = PREVIEWS.get(key);
        if (picture == null && System.currentTimeMillis() - PREVIEW_ASKED.getOrDefault(key, 0L) > 15_000 && get(ask.nick(), true)) {
            PREVIEW_ASKED.put(key, System.currentTimeMillis());
        }
        return picture;
    }

    /** Sends the middle of a picture to the seller. */
    public static void offer(Path photo) {
        Avatars.shrink(photo, W, H, jpeg -> {
            JsonObject o = Relay.json("personal");
            o.addProperty("data", Base64.getEncoder().encodeToString(jpeg));
            if (Relay.send(o)) notify(I18n.get("uphone.personal.sent"));
            else notify(I18n.get("uphone.settings.offline"));
        });
    }

    public static void withdraw() {
        JsonObject o = Relay.json("personal");
        o.addProperty("data", "");
        Relay.send(o);
    }

    /** The seller's answer to the picture they saw. */
    public static boolean answer(Ask ask, boolean ok, int price) {
        JsonObject o = Relay.json("personal_answer");
        o.addProperty("nick", ask.nick());
        o.addProperty("v", ask.v());
        o.addProperty("ok", ok);
        o.addProperty("price", price);
        if (!Relay.send(o)) return false;
        ASKS.remove(ask);
        return true;
    }

    private static boolean get(String nick, boolean waitingOne) {
        JsonObject o = Relay.json("personal_get");
        o.addProperty("nick", nick);
        o.addProperty("ask", waitingOne);
        return Relay.send(o);
    }

    /** The state as the relay says it in "welcome" and "shop"; an older relay says nothing. */
    static void read(JsonObject m) {
        if (m.has("personal")) {
            JsonObject p = m.getAsJsonObject("personal");
            boolean wasWaiting = waiting;
            long had = version;
            waiting = p.get("waiting").getAsBoolean();
            declined = p.get("declined").getAsBoolean();
            version = p.get("v").getAsLong();
            if (wasWaiting && !waiting) {
                if (version != had) notify(I18n.get("uphone.personal.approved"));
                else if (declined) notify(I18n.get("uphone.personal.refused"));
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
        int before = ASKS.size();
        ASKS.clear();
        if (m.has("asks")) {
            for (JsonElement e : m.getAsJsonArray("asks")) {
                JsonObject o = e.getAsJsonObject();
                ASKS.add(new Ask(o.get("nick").getAsString(), o.get("v").getAsLong(), o.get("had").getAsBoolean()));
            }
        }
        if (ASKS.size() > before) notify(I18n.get("uphone.personal.new_ask", ASKS.getLast().nick()));
        // Pictures of requests that are answered or replaced.
        PREVIEWS.entrySet().removeIf(e -> {
            if (ASKS.stream().anyMatch(a -> key(a.nick(), a.v()).equals(e.getKey()))) return false;
            Avatars.release(e.getValue());
            return true;
        });
    }

    private static void data(JsonObject m) {
        if (!m.has("data")) return;
        long v = m.get("v").getAsLong();
        byte[] data = Base64.getDecoder().decode(m.get("data").getAsString());
        if (m.get("ask").getAsBoolean()) {
            String key = key(m.get("nick").getAsString(), v);
            Avatars.texture(data, "ask", H, () -> !PREVIEWS.containsKey(key), picture -> PREVIEWS.put(key, picture));
        } else {
            Avatars.texture(data, "personal", H, () -> version == v && mineVersion != v, picture -> {
                Avatars.release(mine);
                mine = picture;
                mineVersion = v;
            });
        }
    }

    private static void notify(String text) {
        Banner.notify(Apps.SETTINGS, I18n.get("uphone.personal.title"), text);
    }

    private static String key(String nick, long v) {
        return nick.toLowerCase(Locale.ROOT) + " " + v;
    }
}
