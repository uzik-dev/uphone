package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * A short word from one phone to another for the small games between friends. The relay passes on only the tables it
 * knows by name, so these travel as the shared list's, under an id of their own that the list leaves alone.
 */
public final class Peer {
    /** Below what the relay passes on in one frame; a changed message with its quotes fits. */
    private static final int MAX = 5000;

    private Peer() {
    }

    public static boolean send(String to, String kind, JsonObject o) {
        if (!Relay.tables() || Messenger.blocked(to)) return false;
        o.addProperty("t", "peer");
        return Relay.table(List.of(to), "list", "x-" + kind, o.toString());
    }

    /** The same word to several: the relay takes three names a frame. */
    public static void sendAll(List<String> to, String kind, JsonObject o) {
        if (!Relay.tables()) return;
        o.addProperty("t", "peer");
        String data = o.toString();
        List<String> open = to.stream().filter(n -> !Messenger.blocked(n)).toList();
        for (int i = 0; i < open.size(); i += 3) {
            Relay.table(open.subList(i, Math.min(open.size(), i + 3)), "list", "x-" + kind, data);
        }
    }

    /** {@code handler} gets the sender's nick and what was said. Nothing in it is to be trusted. */
    public static void on(String kind, BiConsumer<String, JsonObject> handler) {
        Messenger.HANDLERS.merge("table", m -> {
            try {
                if (!("x-" + kind).equals(m.get("id").getAsString()) || !"list".equals(m.get("app").getAsString())
                        || m.has("off")) return;
                String from = m.get("from").getAsString(), data = m.get("data").getAsString();
                if (!Pocket.nick(from) || Messenger.blocked(from) || data.length() > MAX) return;
                handler.accept(from, JsonParser.parseString(data).getAsJsonObject());
            } catch (RuntimeException | StackOverflowError e) {
                UPhone.LOG.warn("Bad {} frame", kind, e);
            }
        }, java.util.function.Consumer::andThen);
    }
}
