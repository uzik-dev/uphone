package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.util.ArrayList;
import java.util.List;

/**
 * The darknet as the relay has it: Sulana, contracts, places for sale, the sniffer, the anonymous chat and the name
 * calls and texts go under. The relay holds every balance; the phone only shows it and asks.
 */
public final class Dark {
    /** Item of a payment that buys Sulana: "/pay uzik 500 uphone u1". */
    public static final String TOPUP = "u1";
    private static final int ONION_KEEP = 60;
    /** The last "dark" and "dark_scan" frames, or null. */
    private static JsonObject state, scan;
    private static long stateAt, joinedAt;
    private static final List<JsonObject> ONION = new ArrayList<>();
    private static String alias = "";
    private static boolean supported, stale = true;
    /** The name this phone calls and texts under; empty for one's own. Not kept over a restart. */
    private static String mask = "";

    private Dark() {
    }

    public static void init() {
        Messenger.HANDLERS.put("dark", m -> {
            state = m;
            stateAt = System.currentTimeMillis();
            stale = false;
        });
        Messenger.HANDLERS.put("dark_scan", m -> scan = m);
        Messenger.HANDLERS.put("dark_news", m -> {
            stale = true;
            notice("uphone.dark.news." + m.get("kind").getAsString());
        });
        Messenger.HANDLERS.put("dark_alert", m -> notice("uphone.dark.alert"));
        Messenger.HANDLERS.put("dark_error", m -> {
            if (m.has("nonce")) Messenger.drop(m.get("nonce").getAsString());
            notice("uphone.dark.err." + m.get("code").getAsString());
        });
        Messenger.HANDLERS.put("dark_masked", m -> {
            if (m.has("nonce")) Messenger.drop(m.get("nonce").getAsString());
            stale = true;
            Banner.notify(Apps.DARK, I18n.get("app.uphone.dark"), I18n.get("uphone.dark.sent_as", m.get("as").getAsString()));
        });
        Messenger.HANDLERS.put("onion_room", m -> {
            alias = m.get("you").getAsString();
            ONION.clear();
            for (JsonElement e : m.getAsJsonArray("msgs")) ONION.add(e.getAsJsonObject());
        });
        Messenger.HANDLERS.put("onion", m -> {
            ONION.add(m.getAsJsonObject("msg"));
            if (ONION.size() > ONION_KEEP) ONION.removeFirst();
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) deathOf(message);
        });
    }

    private static void notice(String key) {
        if (!PhoneConfig.get().darknet) return;
        Banner.notify(Apps.DARK, I18n.get("app.uphone.dark"), I18n.get(key));
    }

    /** The game says someone died: if a kill contract of this player's names them, say so. It proves nothing. */
    private static void deathOf(Component message) {
        if (state == null || !(message.getContents() instanceof TranslatableContents said) || !said.getKey().startsWith("death.")
                || said.getArgs().length == 0) return;
        String who = said.getArgs()[0] instanceof Component c ? c.getString() : String.valueOf(said.getArgs()[0]);
        for (JsonElement e : state.getAsJsonArray("jobs")) {
            JsonObject job = e.getAsJsonObject();
            // One of this player's own on another server: a namesake who dies here is not the one.
            if (job.has("server") && !job.get("server").getAsString().equals(Locations.server(Minecraft.getInstance()))) continue;
            if ("kill".equals(job.get("kind").getAsString()) && job.get("target").getAsString().equalsIgnoreCase(who)
                    && (job.get("mine").getAsBoolean() || job.get("working").getAsBoolean())) {
                notice("uphone.dark.target_died");
                return;
            }
        }
    }

    static void forget() {
        welcome(new JsonObject());
        joinedAt = 0;
        mask = "";
    }

    static void welcome(JsonObject m) {
        supported = m.has("dark");
        state = scan = null;
        alias = "";
        ONION.clear();
        stale = true;
    }

    /** The relay is new enough to have a darknet. */
    public static boolean supported() {
        return supported;
    }

    public static JsonObject state() {
        return state;
    }

    public static JsonObject scan() {
        return scan;
    }

    /** How long ago the state came, for what counts down in it. */
    public static long age() {
        return System.currentTimeMillis() - stateAt;
    }

    /** Keeps the phone in the anonymous chat: asks again while there is no name, as after a lost line. */
    public static void join() {
        if (!alias.isEmpty() || System.currentTimeMillis() - joinedAt < 3000) return;
        joinedAt = System.currentTimeMillis();
        ask("onion_join");
    }

    /** Leaves it: the next visit is under another name. */
    public static void leave() {
        if (alias.isEmpty() && joinedAt == 0) return;
        ask("onion_leave");
        alias = "";
        joinedAt = 0;
        ONION.clear();
    }

    public static List<JsonObject> onion() {
        return ONION;
    }

    public static String alias() {
        return alias;
    }

    /** Something changed since the state was last read. */
    public static boolean stale() {
        return stale;
    }

    public static String mask() {
        return mask;
    }

    public static void mask(String name) {
        mask = name;
    }

    /** Where the player stands, as they report it; null outside a world. */
    public static JsonObject at() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        JsonObject at = new JsonObject();
        at.addProperty("server", Locations.server(mc));
        at.addProperty("dim", mc.level.dimension().identifier().getPath());
        at.addProperty("x", mc.player.getBlockX());
        at.addProperty("y", mc.player.getBlockY());
        at.addProperty("z", mc.player.getBlockZ());
        return at;
    }

    /** A "dark" frame of that kind, to fill and {@link #send}. */
    public static JsonObject frame(String op) {
        JsonObject o = Relay.json("dark");
        o.addProperty("op", op);
        o.addProperty("server", Locations.server(Minecraft.getInstance()));
        JsonObject at = at();
        if (at != null) o.add("at", at);
        return o;
    }

    public static boolean send(JsonObject frame) {
        return Relay.status() == Relay.Status.ONLINE && Relay.send(frame);
    }

    public static boolean ask(String op) {
        return send(frame(op));
    }

    /** Words typed into a chat: under the worn name in a chat between two, as usual otherwise. */
    public static boolean write(Messenger.Chat chat, String text) {
        return mask.isEmpty() || !chat.direct() ? Messenger.send(chat, text) : Messenger.sendMasked(chat, text, mask, at());
    }

    /** Puts the worn name on a call's invitation. */
    static void sign(JsonObject call) {
        if (mask.isEmpty()) return;
        call.addProperty("as", mask);
        JsonObject at = at();
        if (at != null) call.add("at", at);
    }
}
