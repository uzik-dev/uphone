package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Relay;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * What this phone keeps about chats beside what the relay keeps: pins and the archive, reactions, changed and
 * deleted messages, the rules of groups and what waits to go out. Saved to config/uphone/chat.json; for a game server
 * that carries the phone itself ({@link Relay#scope}), apart, so that nothing kept or waiting for one reaches another.
 */
final class ChatStore {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("chat.json");
    private static final int MARKS = 800, QUEUE = 50, OUTBOX = 200;
    private static final long OUTBOX_MS = 7 * 86_400_000L;

    /** Who may do what in a group, as its maker set it: true is "only the maker". */
    static final class Rules {
        boolean write, add;
    }

    /** A message not gone yet: for want of a line, or until a time of the game. */
    static final class Waiting {
        /** The chat's id; empty when only the player is known and the chat has yet to be opened. */
        String chat = "", nick = "", text = "";
        /** The world whose clock it waits for, and the moment on that clock; 0: as soon as there is a line. */
        String server = "";
        long when;
    }

    /** A word for another phone that was not there to hear it. */
    static final class Frame {
        String to, kind, data;
        long at;
    }

    static final class Data {
        LinkedHashSet<String> pinned = new LinkedHashSet<>();
        LinkedHashSet<String> archived = new LinkedHashSet<>();
        /** Keys are chat#message#author, so nobody can change another's words. */
        LinkedHashMap<String, String> edits = new LinkedHashMap<>();
        LinkedHashSet<String> deleted = new LinkedHashSet<>();
        /** chat#message, then who (lower case) and with what. */
        LinkedHashMap<String, LinkedHashMap<String, String>> reactions = new LinkedHashMap<>();
        /** chat#message of a poll, then who (lower case) and the option they chose. */
        LinkedHashMap<String, LinkedHashMap<String, Integer>> polls = new LinkedHashMap<>();
        LinkedHashMap<String, Rules> rules = new LinkedHashMap<>();
        ArrayList<Waiting> queue = new ArrayList<>();
        ArrayList<Frame> outbox = new ArrayList<>();
        /** 0 newest first, 1 unread on top, 2 by name. */
        int sort;
        boolean unreadOnly;
    }

    private static Data data;
    /** Whose {@link #data} is. */
    private static String scope = "";

    private static Path file() {
        return scope.isEmpty() ? FILE : FILE.resolveSibling("chat-" + scope + ".json");
    }

    private ChatStore() {
    }

    static Data get() {
        String now = Relay.scope();
        if (data != null && now.equals(scope)) return data;
        scope = now;
        Path file = file();
        Data d = null;
        try {
            if (Files.exists(file)) d = new Gson().fromJson(Files.readString(file), Data.class);
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read {}", file, e);
            UPhone.keepBroken(file);
        }
        if (d == null) d = new Data();
        if (d.pinned == null) d.pinned = new LinkedHashSet<>();
        if (d.archived == null) d.archived = new LinkedHashSet<>();
        if (d.edits == null) d.edits = new LinkedHashMap<>();
        if (d.deleted == null) d.deleted = new LinkedHashSet<>();
        if (d.reactions == null) d.reactions = new LinkedHashMap<>();
        if (d.polls == null) d.polls = new LinkedHashMap<>();
        if (d.rules == null) d.rules = new LinkedHashMap<>();
        if (d.queue == null) d.queue = new ArrayList<>();
        if (d.outbox == null) d.outbox = new ArrayList<>();
        d.edits.values().removeIf(Objects::isNull);
        d.reactions.values().removeIf(Objects::isNull);
        d.rules.values().removeIf(Objects::isNull);
        d.polls.values().removeIf(Objects::isNull);
        d.queue.removeIf(w -> w == null || w.chat == null || w.nick == null || w.text == null || w.server == null);
        d.outbox.removeIf(f -> f == null || f.to == null || f.kind == null || f.data == null);
        data = d;
        return d;
    }

    /** The oldest marks and words go first: the file never grows without end. */
    private static void trim(Data d) {
        long now = System.currentTimeMillis();
        d.outbox.removeIf(f -> now - f.at > OUTBOX_MS);
        while (d.outbox.size() > OUTBOX) d.outbox.removeFirst();
        while (d.queue.size() > QUEUE) d.queue.removeFirst();
        cut(d.edits.keySet().iterator(), d.edits.size());
        cut(d.deleted.iterator(), d.deleted.size());
        cut(d.reactions.keySet().iterator(), d.reactions.size());
        cut(d.polls.keySet().iterator(), d.polls.size());
    }

    private static void cut(Iterator<String> oldest, int size) {
        for (int over = size - MARKS; over > 0 && oldest.hasNext(); over--) {
            oldest.next();
            oldest.remove();
        }
    }

    static void save() {
        Data d = get();
        trim(d);
        try {
            UPhone.write(file(), new Gson().toJson(d));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", file(), e);
        }
    }

    /** The waiting messages of one chat, oldest first. */
    static List<Waiting> waiting(String chat) {
        return get().queue.stream().filter(w -> w.chat.equals(chat)).toList();
    }
}
