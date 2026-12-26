package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Broadcast;
import net.minecraft.client.resources.language.I18n;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "What is playing?": the name of the music from the speaker of the nearest player. A game disc is named by the relay's
 * own frame (its place in the list), an own file only by this word between the phones: a title, sent to the players
 * near while the speaker plays, in a frame of the shared list ({@link Peer}), so the relay needs no change.
 */
public final class Heard {
    private static final long STALE_MS = 60_000;
    private static final int TITLE = 60;

    private record Song(String title, long at) {
    }

    /** By lower-case nick. */
    private static final Map<String, Song> SONGS = new ConcurrentHashMap<>();

    private Heard() {
    }

    public static void init() {
        Peer.on("song", Heard::hear);
    }

    private static void hear(String from, JsonObject o) {
        String title = o.has("n") ? ListData.clean(o.get("n").getAsString(), TITLE) : "";
        String key = from.toLowerCase(Locale.ROOT);
        if (title.isEmpty()) SONGS.remove(key);
        else if (SONGS.size() < 64 || SONGS.containsKey(key)) SONGS.put(key, new Song(title, System.currentTimeMillis()));
    }

    static void forget() {
        SONGS.clear();
    }

    /** Tells those near what the own speaker plays. */
    public static void tell(List<String> near, String title) {
        if (title == null || title.isEmpty() || near.isEmpty()) return;
        JsonObject o = new JsonObject();
        o.addProperty("n", ListData.clean(title, TITLE));
        Peer.sendAll(near, "song", o);
    }

    /** The line "who: what" for the nearest player whose speaker you hear, or null when there is none. */
    public static String line() {
        Broadcast.Near near = Broadcast.nearest();
        if (near == null) return null;
        String name = PhoneConfig.nameOf(near.nick());
        Song song = SONGS.get(near.nick().toLowerCase(Locale.ROOT));
        String title = song != null && System.currentTimeMillis() - song.at < STALE_MS ? song.title : MusicApp.discName(near.disc());
        return title == null ? I18n.get("uphone.heard.unknown", name) : I18n.get("uphone.heard.line", name, title);
    }
}
