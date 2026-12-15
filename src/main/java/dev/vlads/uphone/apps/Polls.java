package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import dev.vlads.uphone.net.Messenger.Chat;
import dev.vlads.uphone.net.Messenger.Msg;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The votes of the polls in groups ({@link ChatText.Poll}). A poll is a message like any other; a vote is a word from
 * phone to phone, kept as reactions are, and one vote to a player: voting again changes it.
 */
final class Polls {
    private static final int MOST_VOTES = 100;

    private Polls() {
    }

    static void init() {
        Peer.on("poll-vote", Polls::heard);
    }

    /** Who chose what, by lower-case nick. */
    static Map<String, Integer> votes(Chat c, Msg m) {
        if (m.id <= 0) return Map.of();
        Map<String, Integer> v = ChatStore.get().polls.get(ChatSync.key(c, m));
        return v == null ? Map.of() : v;
    }

    /** How many chose this option. */
    static int count(Map<String, Integer> votes, int option) {
        return (int) votes.values().stream().filter(v -> v == option).count();
    }

    /** The own vote on an option; the same option again takes it back. */
    static void vote(Chat c, Msg m, ChatText.Poll poll, String me, int option) {
        if (m.id <= 0 || option < 0 || option >= poll.options().size()) return;
        String nick = me.toLowerCase(Locale.ROOT);
        Integer was = votes(c, m).get(nick);
        int now = was != null && was == option ? -1 : option;
        put(ChatSync.key(c, m), nick, now);
        JsonObject o = ChatSync.about(c);
        o.addProperty("id", m.id);
        o.addProperty("o", now);
        ChatSync.tell(ChatSync.others(c), "poll-vote", o);
    }

    private static void put(String key, String nick, int option) {
        var all = ChatStore.get().polls;
        var here = all.computeIfAbsent(key, k -> new LinkedHashMap<>());
        if (option < 0) here.remove(nick);
        else if (here.size() < MOST_VOTES || here.containsKey(nick)) here.put(nick, option);
        if (here.isEmpty()) all.remove(key);
        ChatStore.save();
    }

    private static void heard(String from, JsonObject o) {
        Chat c = ChatSync.chat(from, o);
        if (c == null || !c.group()) return;
        long id = o.get("id").getAsLong();
        int option = o.get("o").getAsInt();
        if (option >= ChatText.MAX_OPTIONS || option < -1) return;
        // A poll not loaded here yet is taken on trust for the number of its options; a loaded one says how many there are.
        for (Msg m : c.msgs) {
            if (m.id != id) continue;
            ChatText.Poll poll = ChatText.poll(ChatSync.text(c, m));
            if (poll == null || option >= poll.options().size()) return;
            break;
        }
        put(c.id + "#" + id, from.toLowerCase(Locale.ROOT), option);
    }
}
