package dev.vlads.uphone.net;

import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;

/**
 * A word from the author to every phone. Only the seller sends one; the relay hands it to the phones that are online, and
 * to a phone that was off the next time it comes, the last one only. Game thread.
 */
public final class Announce {
    /** How many phones the last word reached, or -1 while no answer came. */
    private static int reached = -1;

    private Announce() {
    }

    static void init() {
        Messenger.HANDLERS.put("announce", Announce::heard);
        Messenger.HANDLERS.put("announce_ok", m -> reached = m.get("n").getAsInt());
    }

    private static void heard(JsonObject m) {
        long ts = m.has("ts") ? m.get("ts").getAsLong() : 0;
        PhoneConfig cfg = PhoneConfig.get();
        if (ts <= cfg.announceSeen) return; // a word is shown once, however often the relay sends it
        cfg.announceSeen = ts;
        cfg.save();
        String from = m.has("from") ? m.get("from").getAsString() : Shop.SELLER;
        Banner.notify(Apps.MESSAGES, from, m.get("text").getAsString());
    }

    /** Sends the word to every phone. */
    public static boolean send(String text) {
        JsonObject o = Relay.json("announce");
        o.addProperty("text", text);
        reached = -1;
        return Relay.send(o);
    }

    public static int reached() {
        return reached;
    }

    public static void forget() {
        reached = -1;
    }
}
