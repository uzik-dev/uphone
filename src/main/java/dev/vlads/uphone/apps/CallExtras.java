package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import dev.vlads.uphone.net.CallMedia;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Beside the voice and the pictures of a call: how long a word takes to the other phone and back, and the painted
 * background one of the two has put up. Both are told from phone to phone ({@link Peer}); a phone of an older version
 * says nothing back, and then the time to the relay is shown instead.
 */
public final class CallExtras {
    private static final long EVERY_MS = 3000, STALE_MS = 9000;
    private static long askedAt, answeredAt;
    private static int ping;
    private static boolean toldBackground;

    private CallExtras() {
    }

    public static void init() {
        Peer.on("call-ping", (from, o) -> {
            if (!inCallWith(from)) return;
            JsonObject back = new JsonObject();
            back.addProperty("t", "peer");
            back.addProperty("at", o.get("at").getAsLong());
            Peer.send(from, "call-pong", back);
        });
        Peer.on("call-pong", (from, o) -> {
            long took = System.currentTimeMillis() - o.get("at").getAsLong();
            if (!inCallWith(from) || took < 0 || took > 60_000) return;
            ping = (int) took;
            answeredAt = System.currentTimeMillis();
        });
        Peer.on("call-bg", (from, o) -> {
            int which = o.get("b").getAsInt();
            if (inCallWith(from) && which >= 0 && which <= Backdrop.COUNT) CallMedia.peerBackground = which;
        });
    }

    private static boolean inCallWith(String nick) {
        return Calls.state == Calls.State.ACTIVE && Calls.room.isEmpty() && nick.equalsIgnoreCase(Calls.peer);
    }

    static void tick() {
        if (Calls.state != Calls.State.ACTIVE) {
            answeredAt = 0;
            askedAt = 0;
            toldBackground = false;
            CallMedia.background = 0;
            CallMedia.peerBackground = 0;
            return;
        }
        long now = System.currentTimeMillis();
        if (now - askedAt < EVERY_MS) return;
        askedAt = now;
        Relay.ping();
        if (!Calls.room.isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("at", now);
        Peer.send(Calls.peer, "call-ping", o);
        if (CallMedia.background > 0 || toldBackground) sayBackground(); // again, in case it was missed
    }

    static void sayBackground() {
        if (!Calls.room.isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("b", CallMedia.background);
        Peer.send(Calls.peer, "call-bg", o);
        toldBackground = CallMedia.background > 0;
    }

    /** Three bars and the milliseconds, with its left edge at x. */
    static void signal(GuiGraphicsExtractor g, float x, float y) {
        boolean direct = System.currentTimeMillis() - answeredAt < STALE_MS;
        int ms = direct ? ping : Relay.pingMs();
        int bars = ms < 0 ? 0 : ms < 150 ? 3 : ms < 400 ? 2 : 1;
        int color = bars == 3 ? 0xFF34C759 : bars == 2 ? 0xFFFFD60A : 0xFFFF453A;
        for (int i = 0; i < 3; i++) Draw.rect(g, x + i * 4, y + 5 - i * 2.5f, 2.5f, 3 + i * 2.5f, i < bars ? color : 0x55FFFFFF);
        String said = ms < 0 ? "…" : direct ? App.tr("uphone.call.ping", ms) : App.tr("uphone.call.ping_server", ms);
        Draw.text(g, said, x + 15, y, 0xFFDDE3F5);
    }
}
