package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.PhoneConfig.Placed;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Battery;
import dev.vlads.uphone.ui.Devices;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Shows the player's charger, stand and Wi-Fi router to the friends picked in Maps for sharing the place (the same
 * list), as {@code x-dev} frames through {@link Peer}: no change to the relay. They see the things in their world and
 * catch Wi-Fi from the router. Nobody else is told where the router stands. A friend who is not shared with any more,
 * or whose things are picked up, gets an empty frame, and so forgets them.
 */
public final class DeviceShare {
    private static final long CHECK_MS = 3000, RESEND_MS = 12_000, RESEND_DOCKED_MS = 5000;
    private static boolean dirty = true;
    private static long checkedAt, sentAt;
    private static String sentKey = "";
    /** The friends have been shown something, so an empty frame is owed when it is all picked up. */
    private static boolean shown;
    private static final Set<String> SENT_TO = new HashSet<>();

    private DeviceShare() {
    }

    public static void init() {
        Peer.on("dev", DeviceShare::heard);
    }

    /** Something was put down, picked up, plugged in or unplugged: tell the friends soon. */
    public static void changed() {
        dirty = true;
    }

    /** Another line: nobody there has been shown anything yet. */
    static void forget() {
        SENT_TO.clear();
        sentKey = "";
        shown = false;
        dirty = true;
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (now - checkedAt < (dirty ? 500 : CHECK_MS) || !Relay.tables()) return;
        checkedAt = now;
        PhoneConfig cfg = PhoneConfig.get();
        List<String> online = new ArrayList<>();
        for (String nick : cfg.shareWith) {
            if (online.size() < 12 && Messenger.online(nick)) online.add(nick);
        }
        // Those no longer shared with, or gone, are told to forget.
        List<String> forget = new ArrayList<>();
        for (String nick : SENT_TO) {
            if (online.stream().noneMatch(nick::equalsIgnoreCase)) forget.add(nick);
        }
        if (!forget.isEmpty()) {
            Peer.sendAll(forget, "dev", frame(List.of(), 0, false, false));
            SENT_TO.removeAll(forget);
        }
        List<Placed> own = mc.player == null || mc.level == null || cfg.darknet ? List.of() : Devices.ownHere(mc);
        if (online.isEmpty()) return;
        boolean docked = cfg.docked && own.stream().anyMatch(d -> d.kind.equals(Devices.STAND));
        boolean plugged = Devices.plugged();
        JsonObject o = frame(own, Math.round(Battery.level()), docked, plugged);
        o.remove("pct");
        String key = o + String.join(",", online);
        long again = docked ? RESEND_DOCKED_MS : RESEND_MS;
        if (!dirty && key.equals(sentKey) && now - sentAt < again) return;
        if (own.isEmpty() && !shown) { // nothing to show, nothing shown
            dirty = false;
            sentKey = key;
            return;
        }
        Peer.sendAll(online, "dev", frame(own, Math.round(Battery.level()), docked, plugged));
        SENT_TO.addAll(online);
        shown = !own.isEmpty();
        sentKey = key;
        sentAt = now;
        dirty = false;
    }

    private static JsonObject frame(List<Placed> devs, int percent, boolean docked, boolean plugged) {
        JsonObject o = new JsonObject();
        JsonArray list = new JsonArray();
        for (Placed d : devs) {
            JsonObject e = new JsonObject();
            e.addProperty("k", d.kind);
            e.addProperty("m", d.model);
            e.addProperty("x", Math.round(d.x * 100) / 100.0);
            e.addProperty("y", Math.round(d.y * 100) / 100.0);
            e.addProperty("z", Math.round(d.z * 100) / 100.0);
            e.addProperty("r", Math.round(d.yaw));
            e.addProperty("s", d.server);
            e.addProperty("d", d.dim);
            list.add(e);
        }
        o.add("devs", list);
        o.addProperty("pct", percent);
        o.addProperty("docked", docked);
        o.addProperty("plugged", plugged);
        return o;
    }

    /** Nothing in it is to be trusted: kinds, looks and places are checked, and there are at most three things. */
    private static void heard(String from, JsonObject data) {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.muted.contains(from.toLowerCase(Locale.ROOT))) return;
        List<Placed> devs = new ArrayList<>();
        if (data.has("devs") && data.get("devs").isJsonArray()) {
            for (var item : data.getAsJsonArray("devs")) {
                if (devs.size() >= 3 || !item.isJsonObject()) break;
                JsonObject e = item.getAsJsonObject();
                try {
                    String kind = e.get("k").getAsString();
                    if (!kind.equals(Devices.CHARGER) && !kind.equals(Devices.STAND) && !kind.equals(Devices.ROUTER)) continue;
                    Placed d = new Placed();
                    d.kind = kind;
                    d.model = Math.max(0, Math.min(2, e.get("m").getAsInt()));
                    d.x = e.get("x").getAsDouble();
                    d.y = e.get("y").getAsDouble();
                    d.z = e.get("z").getAsDouble();
                    d.yaw = e.get("r").getAsFloat();
                    d.server = e.get("s").getAsString();
                    d.dim = e.get("d").getAsString();
                    if (d.server.length() > 100 || d.dim.length() > 64 || !finite(d.x, d.y, d.z, d.yaw)
                            || Math.abs(d.x) > 3e7 || Math.abs(d.z) > 3e7 || Math.abs(d.y) > 4096) continue;
                    if (devs.stream().anyMatch(o -> o.kind.equals(kind))) continue;
                    devs.add(d);
                } catch (RuntimeException ex) {
                    // one bad entry is left out
                }
            }
        }
        int percent = data.has("pct") ? Math.max(0, Math.min(100, data.get("pct").getAsInt())) : 0;
        Devices.heard(from, devs, percent, data.has("docked") && data.get("docked").getAsBoolean(),
                data.has("plugged") && data.get("plugged").getAsBoolean());
    }

    private static boolean finite(double... values) {
        for (double v : values) if (!Double.isFinite(v)) return false;
        return true;
    }
}
