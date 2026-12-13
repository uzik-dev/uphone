package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Sharing where you are. Off until the player picks friends in the Maps app; then only those friends get the
 * position, passed through the relay and stored nowhere.
 */
public final class Locations {
    public record Friend(String nick, String server, String dim, int x, int y, int z, int yaw, long at) {
    }

    private static final long CHECK_MS = 3000, RESEND_MS = 12_000, STALE_MS = 30_000;
    private static final Map<String, Friend> FRIENDS = new LinkedHashMap<>();
    private static long checkedAt, sentAt;
    private static String sentKey = "";
    private static boolean sharing;

    private Locations() {
    }

    public static void init() {
        Messenger.HANDLERS.put("loc", Locations::handle);
    }

    static void handle(JsonObject m) {
        String nick = m.get("from").getAsString();
        if (Messenger.blocked(nick)) return;
        if (m.has("off") && m.get("off").getAsBoolean()) {
            FRIENDS.remove(nick.toLowerCase(Locale.ROOT));
            return;
        }
        put(new Friend(nick, m.get("server").getAsString(), m.get("dim").getAsString(), m.get("x").getAsInt(),
                m.get("y").getAsInt(), m.get("z").getAsInt(), m.get("yaw").getAsInt(), System.currentTimeMillis()));
    }

    /** Also used by the game test, where there is no relay. */
    public static void put(Friend friend) {
        FRIENDS.put(friend.nick.toLowerCase(Locale.ROOT), friend);
    }

    /** Friends who share their place with us right now. */
    public static List<Friend> friends() {
        long now = System.currentTimeMillis();
        FRIENDS.values().removeIf(f -> now - f.at > STALE_MS);
        return new ArrayList<>(FRIENDS.values());
    }

    static void clear() {
        FRIENDS.clear();
        sentKey = "";
        sharing = false;
    }

    public static boolean sharedWith(String nick) {
        return PhoneConfig.get().shareWith.stream().anyMatch(nick::equalsIgnoreCase);
    }

    /** Starts or stops showing a friend where we are. */
    public static void toggle(String nick) {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.shareWith.removeIf(nick::equalsIgnoreCase)) {
            JsonObject o = to(List.of(nick));
            o.addProperty("off", true);
            Relay.send(o);
        } else {
            cfg.shareWith.add(nick);
        }
        cfg.save();
        sentKey = ""; // tell the new friend at once
        checkedAt = 0;
    }

    public static String server(Minecraft mc) {
        ServerData data = mc.getCurrentServer();
        return data == null ? "" : data.ip.toLowerCase(Locale.ROOT);
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (now - checkedAt < CHECK_MS || Relay.status() != Relay.Status.ONLINE) return;
        checkedAt = now;
        List<String> online = PhoneConfig.get().shareWith.stream().filter(Messenger::online).limit(50).toList();
        if (mc.player == null || mc.level == null || PhoneConfig.get().darknet) {
            // Left the world, or gone into the darknet: the friends should not keep seeing the last place.
            if (sharing && !online.isEmpty()) {
                JsonObject o = to(online);
                o.addProperty("off", true);
                Relay.send(o);
            }
            sharing = false;
            sentKey = "";
            return;
        }
        if (online.isEmpty()) return;
        JsonObject o = to(online);
        o.addProperty("server", server(mc));
        o.addProperty("dim", mc.level.dimension().identifier().getPath());
        o.addProperty("x", mc.player.getBlockX());
        o.addProperty("y", mc.player.getBlockY());
        o.addProperty("z", mc.player.getBlockZ());
        o.addProperty("yaw", Math.floorMod(Math.round(mc.player.getYRot()), 360));
        String key = o.toString();
        if (key.equals(sentKey) && now - sentAt < RESEND_MS) return; // standing still costs almost nothing
        if (Relay.send(o)) {
            sentKey = key;
            sentAt = now;
            sharing = true;
        }
    }

    private static JsonObject to(List<String> nicks) {
        JsonObject o = Relay.json("loc");
        JsonArray arr = new JsonArray();
        nicks.forEach(arr::add);
        o.add("to", arr);
        return o;
    }
}
