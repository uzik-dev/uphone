package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Messenger.Chat;
import dev.vlads.uphone.net.Messenger.Msg;
import dev.vlads.uphone.net.Relay;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the relay knows nothing of yet: reactions, changing and deleting one's own messages, "typing…" and the rules
 * of a group, all told from phone to phone ({@link Peer}), and the messages waiting for a line or for a time of the
 * game. The relay keeps a message as it was first sent, so a phone of an older version goes on showing that. A word
 * for a phone that is away waits in the outbox of this one. Game thread.
 */
public final class ChatSync {
    static final String[] REACTIONS = {"👍", "❤", "😂", "😱", "😢", "🔥"};
    private static final long TYPING_SHOWN = 5000, TYPING_EVERY = 3000, DAY = 24_000;

    private record Typing(long at, long lastId) {
    }

    /** Who writes where, by chat id and then nick. */
    private static final Map<String, Map<String, Typing>> TYPING = new HashMap<>();
    private static long saidTypingAt;
    private static String saidTypingIn = "";
    private static long askedChatAt;
    private static int ticks;

    private ChatSync() {
    }

    public static void init() {
        Peer.on("msg-react", ChatSync::heardReaction);
        Peer.on("msg-edit", ChatSync::heardEdit);
        Peer.on("msg-del", ChatSync::heardDelete);
        Peer.on("typing", ChatSync::heardTyping);
        Peer.on("rules", ChatSync::heardRules);
        Polls.init();
    }

    /** The phone went over to another line: who was writing is not known there. */
    public static void forget() {
        TYPING.clear();
        saidTypingIn = "";
        saidTypingAt = askedChatAt = 0;
    }

    // ---- what a message looks like now ----

    static String key(Chat c, Msg m) {
        return c.id + "#" + m.id;
    }

    private static String authored(Chat c, Msg m) {
        return key(c, m) + "#" + m.from.toLowerCase(Locale.ROOT);
    }

    static boolean deleted(Chat c, Msg m) {
        return m.id > 0 && ChatStore.get().deleted.contains(authored(c, m));
    }

    static boolean edited(Chat c, Msg m) {
        return m.id > 0 && ChatStore.get().edits.containsKey(authored(c, m)) && !deleted(c, m);
    }

    static String text(Chat c, Msg m) {
        if (m.id <= 0) return m.text;
        if (deleted(c, m)) return "";
        return ChatStore.get().edits.getOrDefault(authored(c, m), m.text);
    }

    static Map<String, String> reactions(Chat c, Msg m) {
        if (m.id <= 0) return Map.of();
        Map<String, String> r = ChatStore.get().reactions.get(key(c, m));
        return r == null ? Map.of() : r;
    }

    // ---- groups ----

    static boolean owner(Chat c) {
        return c.group() && c.owner.equalsIgnoreCase(Pocket.me());
    }

    static ChatStore.Rules rules(Chat c) {
        ChatStore.Rules r = ChatStore.get().rules.get(c.id);
        return r == null ? new ChatStore.Rules() : r;
    }

    static boolean mayWrite(Chat c) {
        return !c.anon() && (!c.group() || owner(c) || !rules(c).write);
    }

    static boolean mayAdd(Chat c) {
        return c.group() && (owner(c) || !rules(c).add);
    }

    static void setRules(Chat c, boolean write, boolean add) {
        if (!owner(c)) return;
        ChatStore.Rules r = new ChatStore.Rules();
        r.write = write;
        r.add = add;
        ChatStore.get().rules.put(c.id, r);
        ChatStore.save();
        tellRules(c, others(c));
    }

    /** The maker's phone says the rules again, to those who may have missed them. */
    static void tellRules(Chat c, List<String> to) {
        if (!owner(c) || !ChatStore.get().rules.containsKey(c.id)) return;
        ChatStore.Rules r = rules(c);
        JsonObject o = about(c);
        o.addProperty("write", r.write);
        o.addProperty("add", r.add);
        tell(to, "rules", o);
    }

    // ---- what this player does ----

    /** Puts the reaction on a message, or takes it off when it is there already. */
    static void react(Chat c, Msg m, String face) {
        if (m.id <= 0) return;
        String me = Pocket.me().toLowerCase(Locale.ROOT);
        String now = face.equals(reactions(c, m).get(me)) ? "" : face;
        putReaction(key(c, m), me, now);
        JsonObject o = about(c);
        o.addProperty("id", m.id);
        o.addProperty("e", now);
        tell(others(c), "msg-react", o);
    }

    static void edit(Chat c, Msg m, String text) {
        if (m.id <= 0 || text.isBlank()) return;
        ChatStore.get().edits.put(authored(c, m), text);
        ChatStore.save();
        JsonObject o = about(c);
        o.addProperty("id", m.id);
        o.addProperty("text", text);
        tell(others(c), "msg-edit", o);
    }

    static void delete(Chat c, Msg m) {
        if (m.id <= 0) return;
        ChatStore.get().deleted.add(authored(c, m));
        ChatStore.get().edits.remove(authored(c, m));
        ChatStore.save();
        JsonObject o = about(c);
        o.addProperty("id", m.id);
        tell(others(c), "msg-del", o);
    }

    /** Called while the player writes: the others are told now and then, never kept for later. */
    static void typing(Chat c) {
        long now = System.currentTimeMillis();
        if (c.id.equals(saidTypingIn) && now - saidTypingAt < TYPING_EVERY) return;
        saidTypingIn = c.id;
        saidTypingAt = now;
        Peer.sendAll(others(c).stream().filter(Messenger::online).toList(), "typing", about(c));
    }

    /** Who is writing in that chat right now. */
    static List<String> typists(Chat c) {
        Map<String, Typing> here = TYPING.get(c.id);
        if (here == null) return List.of();
        long now = System.currentTimeMillis();
        List<String> out = new ArrayList<>();
        here.forEach((nick, t) -> {
            // A message of theirs since the last word ends it.
            boolean sent = c.last != null && c.last.id != t.lastId && c.last.from.equalsIgnoreCase(nick);
            if (now - t.at < TYPING_SHOWN && !sent) out.add(nick);
        });
        return out;
    }

    /** Puts a message by for later: until there is a line, or until {@code when} on this world's clock. */
    static void later(String chat, String nick, String text, long when) {
        ChatStore.Waiting w = new ChatStore.Waiting();
        w.chat = chat;
        w.nick = nick;
        w.text = text;
        w.when = when;
        w.server = when == 0 ? "" : Deaths.world();
        ChatStore.get().queue.add(w);
        ChatStore.save();
    }

    /** A word sent for the player, to someone there may be no chat with yet. */
    public static void autoReply(String nick, String text) {
        Chat c = Pocket.dm(nick);
        if (c != null && Messenger.send(c, text)) return;
        later("", nick, text, 0);
        ticks = 9; // at once
    }

    // ---- every tick ----

    static void tick() {
        if (++ticks % 10 != 0 || Relay.status() != Relay.Status.ONLINE) return;
        ChatStore.Data d = ChatStore.get();
        boolean changed = false;
        for (Iterator<ChatStore.Waiting> it = d.queue.iterator(); it.hasNext(); ) {
            ChatStore.Waiting w = it.next();
            if (!due(w)) continue;
            Chat c = chatOf(w);
            if (c == null || Messenger.blocked(c) || !mayWrite(c)) continue;
            if (Messenger.send(c, w.text)) {
                it.remove();
                changed = true;
            }
            break; // one a turn: the relay takes only so many
        }
        int sent = 0;
        for (Iterator<ChatStore.Frame> it = d.outbox.iterator(); it.hasNext() && sent < 4; ) {
            ChatStore.Frame f = it.next();
            if (!Relay.tables() || !Messenger.online(f.to)) continue;
            try {
                Peer.send(f.to, f.kind, JsonParser.parseString(f.data).getAsJsonObject());
            } catch (RuntimeException e) {
                dev.vlads.uphone.UPhone.LOG.warn("Bad word kept for {}", f.to, e);
            }
            it.remove();
            sent++;
            changed = true;
        }
        if (changed) ChatStore.save();
    }

    private static boolean due(ChatStore.Waiting w) {
        if (w.when == 0) return true;
        var level = Minecraft.getInstance().level;
        if (level == null || !w.server.equals(Deaths.world())) return false;
        long clock = level.getOverworldClockTime();
        // The clock was set back by days: it goes at the next such time, not after all of them.
        if (w.when - clock > 2 * DAY) w.when = clock - Math.floorMod(clock, DAY) + Math.floorMod(w.when, DAY);
        return clock >= w.when;
    }

    private static Chat chatOf(ChatStore.Waiting w) {
        if (!w.chat.isEmpty()) return Messenger.chat(w.chat);
        Chat c = Pocket.dm(w.nick);
        if (c != null) {
            w.chat = c.id;
        } else if (System.currentTimeMillis() - askedChatAt > 10_000) {
            askedChatAt = System.currentTimeMillis();
            Messenger.openDmQuietly(w.nick);
        }
        return c;
    }

    // ---- between phones ----

    static List<String> others(Chat c) {
        String me = Pocket.me();
        return c.members.stream().filter(n -> !n.equalsIgnoreCase(me)).toList();
    }

    static JsonObject about(Chat c) {
        JsonObject o = new JsonObject();
        o.addProperty("chat", c.id);
        return o;
    }

    /** Says it to those who are there; for those who are not it waits here. */
    static void tell(List<String> to, String kind, JsonObject o) {
        List<String> there = new ArrayList<>();
        ChatStore.Data d = ChatStore.get();
        String data = o.toString();
        boolean kept = false;
        for (String nick : to) {
            if (Relay.tables() && Messenger.online(nick)) {
                there.add(nick);
                continue;
            }
            ChatStore.Frame f = new ChatStore.Frame();
            f.to = nick;
            f.kind = kind;
            f.data = data;
            f.at = System.currentTimeMillis();
            d.outbox.add(f);
            kept = true;
        }
        Peer.sendAll(there, kind, o);
        if (kept) ChatStore.save();
    }

    /** The chat a word is about, when its sender is in it; null otherwise. */
    static Chat chat(String from, JsonObject o) {
        Chat c = Messenger.chat(o.get("chat").getAsString());
        return c != null && Pocket.has(c.members, from) ? c : null;
    }

    private static void putReaction(String key, String nick, String face) {
        var all = ChatStore.get().reactions;
        var here = all.computeIfAbsent(key, k -> new LinkedHashMap<>());
        if (face.isEmpty()) here.remove(nick);
        else if (here.size() < 50 || here.containsKey(nick)) here.put(nick, face);
        if (here.isEmpty()) all.remove(key);
        ChatStore.save();
    }

    private static void heardReaction(String from, JsonObject o) {
        Chat c = chat(from, o);
        String face = o.get("e").getAsString();
        if (c == null || !face.isEmpty() && !Arrays.asList(REACTIONS).contains(face)) return;
        putReaction(c.id + "#" + o.get("id").getAsLong(), from.toLowerCase(Locale.ROOT), face);
    }

    private static void heardEdit(String from, JsonObject o) {
        Chat c = chat(from, o);
        if (c == null) return;
        String text = o.get("text").getAsString().replaceAll("\\p{Cntrl}", "").strip();
        if (text.isEmpty() || text.length() > 1000) return;
        ChatStore.get().edits.put(c.id + "#" + o.get("id").getAsLong() + "#" + from.toLowerCase(Locale.ROOT), text);
        ChatStore.save();
    }

    private static void heardDelete(String from, JsonObject o) {
        Chat c = chat(from, o);
        if (c == null) return;
        String key = c.id + "#" + o.get("id").getAsLong() + "#" + from.toLowerCase(Locale.ROOT);
        ChatStore.get().deleted.add(key);
        ChatStore.get().edits.remove(key);
        ChatStore.save();
    }

    private static void heardTyping(String from, JsonObject o) {
        Chat c = chat(from, o);
        if (c == null) return;
        TYPING.computeIfAbsent(c.id, k -> new HashMap<>())
                .put(from, new Typing(System.currentTimeMillis(), c.last == null ? 0 : c.last.id));
    }

    private static void heardRules(String from, JsonObject o) {
        Chat c = chat(from, o);
        if (c == null || !c.group() || !from.equalsIgnoreCase(c.owner)) return;
        ChatStore.Rules r = new ChatStore.Rules();
        r.write = o.get("write").getAsBoolean();
        r.add = o.get("add").getAsBoolean();
        ChatStore.get().rules.put(c.id, r);
        ChatStore.save();
    }
}
