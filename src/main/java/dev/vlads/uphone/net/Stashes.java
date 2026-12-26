package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Banner;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/**
 * Stashes of the darknet: a place in this game server's world with a note, left for one player or for everyone who is
 * in the darknet too. Nobody is told who left it. The relay keeps them for a week.
 */
public final class Stashes {
    public record Stash(int id, String dim, int x, int y, int z, String note, boolean mine, boolean forMe) {
    }

    private static List<Stash> list = List.of();
    private static long askedAt, answeredAt;
    private static boolean full;

    private Stashes() {
    }

    public static void init() {
        Messenger.HANDLERS.put("stashes", Stashes::read);
        Messenger.HANDLERS.put("stash_new", m -> {
            if (!PhoneConfig.get().darknet) return;
            Banner.notify(Apps.STASH, I18n.get("app.uphone.stash"), I18n.get("uphone.stash.new"));
            refresh();
        });
    }

    static void forget() {
        list = List.of();
        askedAt = answeredAt = 0;
        full = false;
    }

    private static void read(JsonObject m) {
        List<Stash> got = new ArrayList<>();
        for (JsonElement e : m.getAsJsonArray("list")) {
            JsonObject s = e.getAsJsonObject();
            got.add(new Stash(s.get("id").getAsInt(), s.get("dim").getAsString(), s.get("x").getAsInt(),
                    s.get("y").getAsInt(), s.get("z").getAsInt(), s.get("note").getAsString(),
                    s.get("mine").getAsBoolean(), s.get("forMe").getAsBoolean()));
        }
        list = got;
        full = m.has("full") && m.get("full").getAsBoolean();
        answeredAt = System.currentTimeMillis();
    }

    /** The ones on this server, without those this player has put out of sight. */
    public static List<Stash> list() {
        return list.stream().filter(s -> !PhoneConfig.get().hiddenStashes.contains(s.id)).toList();
    }

    /** The last one left was not taken: this player has as many as one may. */
    public static boolean full() {
        return full;
    }

    /** Asked and not answered for a while: the relay is older than the mod, or out of reach. */
    public static boolean silent() {
        return answeredAt < askedAt && System.currentTimeMillis() - askedAt > 5000 || Relay.status() != Relay.Status.ONLINE;
    }

    private static JsonObject frame(String type) {
        JsonObject o = Relay.json(type);
        o.addProperty("server", Locations.server(Minecraft.getInstance()));
        return o;
    }

    private static boolean ask(JsonObject o) {
        if (Relay.status() != Relay.Status.ONLINE || !Relay.send(o)) return false;
        askedAt = System.currentTimeMillis();
        return true;
    }

    public static void refresh() {
        ask(frame("stash_list"));
    }

    /** Leaves one where the player stands; {@code to} empty: for everyone in the darknet. */
    public static boolean leave(String note, String to) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        JsonObject o = frame("stash_add");
        o.addProperty("dim", mc.level.dimension().identifier().getPath());
        o.addProperty("x", mc.player.getBlockX());
        o.addProperty("y", mc.player.getBlockY());
        o.addProperty("z", mc.player.getBlockZ());
        o.addProperty("note", note);
        o.addProperty("to", to);
        return ask(o);
    }

    /** One's own, or one left for this player, is removed for good; a public one only goes from this phone. */
    public static void take(Stash s) {
        if (s.mine || s.forMe) {
            JsonObject o = frame("stash_take");
            o.addProperty("id", s.id);
            ask(o);
        } else {
            PhoneConfig.get().hiddenStashes.add(s.id);
            PhoneConfig.get().save();
        }
    }
}
