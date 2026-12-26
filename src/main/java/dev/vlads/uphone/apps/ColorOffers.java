package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.PhoneModel;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Handing the colour of one's phone to a friend: they are offered it on the chat's page and take it, or not. Both
 * phones have to be online. An offer is kept until the game is closed.
 */
public final class ColorOffers {
    private static final Map<String, Integer> OFFERS = new HashMap<>();

    private ColorOffers() {
    }

    public static void init() {
        Peer.on("color", (from, o) -> {
            int color = o.get("c").getAsInt();
            if (color < 0 || color >= PhoneModel.COLORS.length) return;
            OFFERS.put(from.toLowerCase(Locale.ROOT), color);
            Banner.notify(Apps.MESSAGES, PhoneConfig.nameOf(from),
                    App.tr("uphone.color.offer", App.tr("uphone.color." + PhoneModel.COLOR_KEYS[color])));
        });
    }

    static void forget() {
        OFFERS.clear();
    }

    static Integer from(String nick) {
        return OFFERS.get(nick.toLowerCase(Locale.ROOT));
    }

    static void send(String nick) {
        JsonObject o = new JsonObject();
        o.addProperty("c", PhoneConfig.get().color);
        boolean sent = Messenger.online(nick) && Peer.send(nick, "color", o);
        Banner.notify(Apps.MESSAGES, PhoneConfig.nameOf(nick), App.tr(sent ? "uphone.color.sent" : "uphone.color.offline"));
    }

    static void apply(String nick) {
        Integer color = OFFERS.remove(nick.toLowerCase(Locale.ROOT));
        if (color == null) return;
        PhoneConfig.get().color = color;
        PhoneConfig.get().save();
    }
}
