package dev.vlads.uphone.net;

import com.google.gson.JsonObject;
import dev.vlads.uphone.apps.Peer;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;

/**
 * Which version of the mod the other players have, for the little phone beside their names in the player list. The
 * relay says who has the phone ({@link Messenger#online}) but not which version, and it is not asked to: phones tell
 * each other in a small {@link Peer} frame, {@code x-ver}. A phone is asked for its version only when the list is
 * looked at and only a few names a second; the question carries the asker's own version, so one frame each way
 * settles both. A phone from before this frame never answers, and after a few seconds of silence it counts as older.
 * Game thread only.
 */
public final class Versions {
    /** How the version of that player compares with ours. */
    public enum Kind {
        /** Not answered yet. */
        WAIT,
        SAME,
        OLDER,
        NEWER
    }

    private static final String KIND = "ver";
    private static final long ANSWER_MS = 8000, REPLY_EVERY_MS = 20_000;
    private static final int ASK_EVERY_TICKS = 20, MAX_KNOWN = 400;

    private static final class Known {
        String version;
        long askedAt;
    }

    private static final Map<String, Known> KNOWN = new HashMap<>();
    /** When each phone was last answered, so that a flood of questions costs the relay nothing. */
    private static final Map<String, Long> REPLIED = new HashMap<>();
    private static int ticks;

    private Versions() {
    }

    public static void init() {
        Peer.on(KIND, Versions::hear);
    }

    static void forget() {
        KNOWN.clear();
        REPLIED.clear();
    }

    /** This copy's version, as it goes into a frame. */
    private static String mine() {
        return Updater.current();
    }

    private static JsonObject frame(boolean ask) {
        JsonObject o = new JsonObject();
        o.addProperty("v", mine());
        if (ask) o.addProperty("a", 1);
        return o;
    }

    private static void hear(String from, JsonObject o) {
        if (!o.has("v") || !o.get("v").isJsonPrimitive()) return;
        String v = o.get("v").getAsString();
        if (v.length() > 24 || UpdateRules.version(v) == null) return;
        String key = from.toLowerCase();
        if (KNOWN.size() >= MAX_KNOWN && !KNOWN.containsKey(key)) return;
        KNOWN.computeIfAbsent(key, k -> new Known()).version = v;
        if (!o.has("a")) return;
        long now = System.currentTimeMillis();
        Long last = REPLIED.get(key);
        if (last != null && now - last < REPLY_EVERY_MS) return;
        REPLIED.put(key, now);
        if (REPLIED.size() > MAX_KNOWN) REPLIED.clear();
        Peer.send(from, KIND, frame(false));
    }

    /** Every client tick: asks the names the list has wanted, three a second. */
    public static void tick() {
        if (++ticks % ASK_EVERY_TICKS != 0 || KNOWN.isEmpty()) return;
        KNOWN.keySet().removeIf(nick -> !Messenger.online(nick));
        if (!Relay.tables()) return;
        java.util.List<String> ask = new java.util.ArrayList<>(3);
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Known> e : KNOWN.entrySet()) {
            if (e.getValue().askedAt != 0 || e.getValue().version != null) continue;
            e.getValue().askedAt = now;
            ask.add(e.getKey());
            if (ask.size() == 3) break;
        }
        if (!ask.isEmpty()) Peer.sendAll(ask, KIND, frame(true));
    }

    /** How that player's phone compares with this one, or null when they have none (as far as the relay knows). */
    public static Kind of(String nick) {
        if (nick == null || nick.isEmpty()) return null;
        // Only the author sees who has the mod in the player list; the others' phones still answer, so that it stays true.
        if (!Shop.seller()) return null;
        var me = Minecraft.getInstance().getUser().getName();
        if (nick.equalsIgnoreCase(me)) return Kind.SAME;
        if (!Messenger.online(nick) || Messenger.hidFromMe(nick) || Messenger.blocked(nick)) return null;
        Known k = KNOWN.get(nick.toLowerCase());
        if (k == null) {
            KNOWN.put(nick.toLowerCase(), new Known()); // asked at the next tick
            return Kind.WAIT;
        }
        if (k.version != null) return compare(k.version);
        // Phones that know the frame answer in a moment; one that stays silent is older than it.
        return k.askedAt != 0 && Relay.tables() && System.currentTimeMillis() - k.askedAt > ANSWER_MS ? Kind.OLDER : Kind.WAIT;
    }

    /** Older, the same or newer than this copy. */
    static Kind compare(String theirs) {
        int[] a = UpdateRules.version(theirs), b = UpdateRules.version(mine());
        if (a == null || b == null) return Kind.SAME; // a test build with no plain version: nothing to say
        int c = UpdateRules.compare(a, b);
        return c < 0 ? Kind.OLDER : c > 0 ? Kind.NEWER : Kind.SAME;
    }
}
