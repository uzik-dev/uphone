package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Chats of two and groups, their messages, photos and voice messages. */
final class Chats {
    static final int MAX_TEXT = 1000, MAX_GROUP = 50, MAX_NAME = 32, GROUPS_PER_HOUR = 10, HISTORY_PAGE = 50;
    static final int MAX_MEDIA = 330_000, MEDIA_PER_DAY = 100;
    static final long MEDIA_KEEP_MS = 60L * 86_400_000, MEDIA_BYTES_PER_NICK = 30_000_000, MEDIA_BYTES_IN_ALL = 500_000_000;
    /** The relay has a database; here everything is one file, so it is bounded. */
    static final int MAX_CHATS = 5000, CHATS_PER_PLAYER = 300, MESSAGES_PER_CHAT = 500, MESSAGES_IN_ALL = 50_000;

    private final Hub hub;
    private int messages;

    Chats(Hub hub) {
        this.hub = hub;
    }

    private Map<String, State.Chat> all() {
        return hub.state.chats;
    }

    private State.Chat chat(JsonObject m, String field) {
        String id = Json.str(m, field);
        return id == null ? null : all().get(id);
    }

    /** The chat named, when this player is in it. */
    private State.Chat mine(Session s, JsonObject m, String field) {
        State.Chat c = chat(m, field);
        return c != null && c.members.containsKey(s.key) ? c : null;
    }

    private State.Chat group(Session s, JsonObject m, String field) {
        State.Chat c = mine(s, m, field);
        return c != null && c.kind.equals("group") ? c : null;
    }

    private int countOf(String key) {
        int n = 0;
        for (State.Chat c : all().values()) if (c.members.containsKey(key)) n++;
        return n;
    }

    /** The other side of every chat this player is in. */
    Set<String> partners(String key) {
        Set<String> out = new HashSet<>();
        for (State.Chat c : all().values()) if (c.members.containsKey(key)) out.addAll(c.members.keySet());
        return out;
    }

    // ---- what the phones get ----

    private static JsonObject message(State.Message msg) {
        JsonObject o = new JsonObject();
        o.addProperty("id", msg.id);
        o.addProperty("from", msg.from);
        o.addProperty("text", msg.text);
        o.addProperty("ts", msg.ts);
        if (msg.media != null) {
            JsonObject x = new JsonObject();
            x.addProperty("kind", msg.media.kind);
            x.addProperty("id", msg.media.id);
            x.addProperty("w", msg.media.w);
            x.addProperty("h", msg.media.h);
            x.addProperty("ms", msg.media.ms);
            o.add("media", x);
        }
        return o;
    }

    JsonObject info(State.Chat c, String forNick) {
        String me = Json.key(forNick);
        State.Member mine = c.members.get(me);
        JsonObject o = new JsonObject();
        o.addProperty("id", c.id);
        o.addProperty("kind", c.kind);
        o.addProperty("name", c.name);
        o.addProperty("owner", c.owner);
        o.add("members", Json.array(c.members.values().stream().map(x -> x.nick).toList()));
        o.addProperty("pic", c.pic == null ? 0 : c.pic.v);
        if (c.msgs.isEmpty()) o.add("last", com.google.gson.JsonNull.INSTANCE);
        else o.add("last", message(c.msgs.getLast()));
        long unread = mine == null ? 0 : c.msgs.stream().filter(x -> x.id > mine.read && !Json.key(x.from).equals(me)).count();
        o.addProperty("unread", unread);
        return o;
    }

    private static long lastTs(State.Chat c) {
        return c.msgs.isEmpty() ? 0 : c.msgs.getLast().ts;
    }

    JsonArray all(String nick) {
        String me = Json.key(nick);
        JsonArray out = new JsonArray();
        all().values().stream().filter(c -> c.members.containsKey(me))
                .sorted(Comparator.comparingLong(Chats::lastTs).reversed()).limit(CHATS_PER_PLAYER)
                .forEach(c -> out.add(info(c, nick)));
        return out;
    }

    private JsonObject chatFrame(State.Chat c, String forNick, boolean open) {
        JsonObject o = Json.obj("chat");
        o.add("chat", info(c, forNick));
        if (open) o.addProperty("open", true);
        return o;
    }

    void push(State.Chat c) {
        for (State.Member x : c.members.values()) {
            Session s = hub.session(x.nick);
            if (s != null) hub.send(s, chatFrame(c, x.nick, false));
        }
    }

    void list(Session s) {
        JsonObject o = Json.obj("chats");
        o.add("chats", all(s.nick));
        hub.send(s, o);
    }

    // ---- making and changing chats ----

    private State.Member join(State.Chat c, String nick) {
        State.User u = hub.user(nick);
        return c.members.computeIfAbsent(Json.key(nick), k -> {
            State.Member x = new State.Member();
            x.nick = u == null ? nick : u.nick;
            return x;
        });
    }

    private State.Chat make(String id, String kind, String name, String owner) {
        State.Chat c = new State.Chat();
        c.id = id;
        c.kind = kind;
        c.name = name;
        c.owner = owner;
        c.created = c.lastTs = hub.now();
        all().put(id, c);
        hub.dirty = true;
        return c;
    }

    void openDm(Session s, JsonObject m) {
        String nick = Json.str(m, "nick");
        if (!Json.isNick(nick)) {
            hub.send(s, Json.error("bad_nick"));
            return;
        }
        if (Json.key(nick).equals(s.key)) {
            hub.send(s, Json.error("self"));
            return;
        }
        String them = Json.key(nick);
        String id = "d:" + (s.key.compareTo(them) < 0 ? s.key + "|" + them : them + "|" + s.key);
        State.Chat c = all().get(id);
        if (c == null) {
            if (all().size() >= MAX_CHATS || countOf(s.key) >= CHATS_PER_PLAYER) {
                hub.send(s, Json.error("too_many"));
                return;
            }
            c = make(id, "dm", null, null);
            join(c, s.nick);
            join(c, nick);
        }
        hub.send(s, chatFrame(c, s.nick, true));
    }

    void createGroup(Session s, JsonObject m) {
        String name = Json.oneLine(Json.str(m, "name"), MAX_NAME);
        if (name.isEmpty()) {
            hub.send(s, Json.error("bad_name"));
            return;
        }
        if (all().size() >= MAX_CHATS || countOf(s.key) >= CHATS_PER_PLAYER) {
            hub.send(s, Json.error("too_many"));
            return;
        }
        // Whoever blocked the maker is left out.
        List<String> names = new ArrayList<>();
        Set<String> seen = new HashSet<>(Set.of(s.key));
        for (String x : Json.nicks(m, "members")) {
            if (!hub.hides(x, s.nick) && seen.add(Json.key(x))) names.add(x);
        }
        if (seen.size() > MAX_GROUP) {
            hub.send(s, Json.error("too_many"));
            return;
        }
        if (hub.over("group", s.key, GROUPS_PER_HOUR, 3_600_000)) {
            hub.send(s, Json.error("slow_down"));
            return;
        }
        State.Chat c = make("g:" + UUID.randomUUID(), "group", name, s.nick);
        join(c, s.nick);
        for (String x : names) join(c, x);
        push(c);
        hub.send(s, chatFrame(c, s.nick, true));
    }

    void addMember(Session s, JsonObject m) {
        State.Chat c = group(s, m, "chat");
        if (c == null) {
            hub.send(s, Json.error("no_chat"));
            return;
        }
        String nick = Json.str(m, "nick");
        if (!Json.isNick(nick)) {
            hub.send(s, Json.error("bad_nick"));
            return;
        }
        if (c.members.size() >= MAX_GROUP) {
            hub.send(s, Json.error("too_many"));
            return;
        }
        if (!hub.hides(nick, s.nick) && countOf(Json.key(nick)) < CHATS_PER_PLAYER) {
            join(c, nick);
            hub.dirty = true;
        }
        push(c);
        hub.live.pushRoom(c.id);
    }

    void leave(Session s, JsonObject m) {
        State.Chat c = group(s, m, "chat");
        if (c == null) {
            hub.send(s, Json.error("no_chat"));
            return;
        }
        if (c.id.equals(s.room)) hub.live.leaveRoom(s);
        c.members.remove(s.key);
        hub.dirty = true;
        JsonObject o = Json.obj("left");
        o.addProperty("chat", c.id);
        hub.send(s, o);
        if (c.members.isEmpty()) delete(c);
        else push(c);
    }

    private void delete(State.Chat c) {
        all().remove(c.id);
        if (c.pic != null) hub.store.delete(c.pic.blob);
        messages -= c.msgs.size();
        hub.state.media.entrySet().removeIf(e -> {
            if (!e.getValue().chat.equals(c.id)) return false;
            hub.store.delete(e.getKey());
            return true;
        });
        hub.dirty = true;
    }

    /** A name that now belongs to someone else: their chats of two go, and they leave the groups. */
    void forget(String key) {
        for (State.Chat c : List.copyOf(all().values())) {
            if (!c.members.containsKey(key)) continue;
            if (c.kind.equals("dm")) {
                delete(c);
                continue;
            }
            c.members.remove(key);
            if (c.members.isEmpty()) delete(c);
        }
        hub.dirty = true;
    }

    /** Once the state is read, so that the cap on all messages holds after a restart. */
    void count() {
        messages = all().values().stream().mapToInt(c -> c.msgs.size()).sum();
    }

    void rename(Session s, JsonObject m) {
        String name = Json.oneLine(Json.str(m, "name"), MAX_NAME);
        State.Chat c = group(s, m, "chat");
        if (name.isEmpty() || c == null) {
            hub.send(s, Json.error("no_chat"));
            return;
        }
        c.name = name;
        hub.dirty = true;
        push(c);
    }

    /** A group's picture: the frame's "nick" is the group's id. */
    void setPicture(Session s, JsonObject m) {
        State.Chat c = group(s, m, "nick");
        if (c == null) {
            hub.send(s, Json.error("no_chat"));
            return;
        }
        String data = Json.str(m, "data");
        State.Picture next = null;
        if (data != null && !data.isEmpty()) next = hub.storePicture(data, c.pic);
        if (data == null || !data.isEmpty() && next == null) {
            hub.send(s, Json.error("bad_media"));
            return;
        }
        if (c.pic != null) hub.store.delete(c.pic.blob);
        c.pic = next;
        hub.dirty = true;
        push(c);
    }

    void picture(Session s, JsonObject m) {
        State.Chat c = group(s, m, "nick");
        if (c == null) {
            hub.send(s, Json.error("no_chat"));
            return;
        }
        byte[] bytes = c.pic == null ? null : hub.store.get(c.pic.blob);
        JsonObject o = Json.obj("group_avatar_data");
        o.addProperty("nick", c.id);
        o.addProperty("v", bytes == null ? 0 : c.pic.v);
        if (bytes != null) o.addProperty("data", Json.base64(bytes));
        hub.send(s, o);
    }

    // ---- messages ----

    void text(Session s, JsonObject m) {
        String text = Json.message(Json.str(m, "text"), MAX_TEXT);
        if (text.isEmpty()) return;
        // Writing under another name is the darknet's, which is not here: never sent under the real one instead.
        if (m.has("as")) {
            hub.send(s, error("unknown_type", m));
            return;
        }
        State.Chat c = mine(s, m, "chat");
        if (c == null) {
            hub.send(s, error("no_chat", m));
            return;
        }
        post(s, c, text, null, m.get("nonce"));
    }

    private static JsonObject error(String code, JsonObject m) {
        JsonObject o = Json.error(code);
        String nonce = Json.str(m, "nonce");
        if (nonce != null) o.addProperty("nonce", Json.cut(nonce, 64));
        return o;
    }

    private void post(Session s, State.Chat c, String text, State.MediaRef media, JsonElement nonce) {
        State.Message msg = new State.Message();
        msg.id = hub.nextId();
        msg.from = s.nick;
        msg.text = text;
        msg.ts = hub.now();
        msg.media = media;
        c.msgs.add(msg);
        messages++;
        trim(c);
        c.lastTs = msg.ts;
        c.members.get(s.key).read = msg.id;
        JsonObject o = Json.obj("msg");
        o.addProperty("chat", c.id);
        for (var e : message(msg).entrySet()) o.add(e.getKey(), e.getValue());
        for (State.Member x : c.members.values()) {
            Session to = hub.session(x.nick);
            if (to == null) continue;
            JsonObject out = o;
            String given = nonce instanceof com.google.gson.JsonPrimitive p && p.isString() ? p.getAsString() : null;
            if (to == s && given != null) {
                out = o.deepCopy();
                out.addProperty("nonce", Json.cut(given, 64));
            }
            hub.send(to, out);
        }
    }

    private void trim(State.Chat c) {
        while (c.msgs.size() > MESSAGES_PER_CHAT) {
            c.msgs.removeFirst();
            messages--;
        }
        while (messages > MESSAGES_IN_ALL) {
            State.Chat longest = all().values().stream().max(Comparator.comparingInt(x -> x.msgs.size())).orElseThrow();
            longest.msgs.removeFirst();
            messages--;
        }
    }

    void history(Session s, JsonObject m) {
        State.Chat c = mine(s, m, "chat");
        if (c == null) {
            hub.send(s, Json.error("no_chat"));
            return;
        }
        Long asked = Json.whole(m, "before");
        long before = asked == null ? Long.MAX_VALUE : asked;
        List<State.Message> older = c.msgs.stream().filter(x -> x.id < before).toList();
        List<State.Message> page = older.subList(Math.max(0, older.size() - HISTORY_PAGE), older.size());
        JsonObject o = Json.obj("history");
        o.addProperty("chat", c.id);
        JsonArray msgs = new JsonArray();
        page.forEach(x -> msgs.add(message(x)));
        o.add("msgs", msgs);
        o.addProperty("more", page.size() == HISTORY_PAGE);
        hub.send(s, o);
    }

    void read(Session s, JsonObject m) {
        State.Chat c = mine(s, m, "chat");
        if (c == null || c.msgs.isEmpty()) return;
        long top = c.msgs.getLast().id;
        Long asked = Json.whole(m, "id");
        State.Member x = c.members.get(s.key);
        x.read = Math.max(x.read, asked == null ? top : Math.min(asked, top));
        hub.dirty = true;
    }

    // ---- photos and voice messages ----

    void upload(Session s, JsonObject m) {
        State.Chat c = mine(s, m, "chat");
        if (c == null) {
            hub.send(s, error("no_chat", m));
            return;
        }
        String kind = Json.str(m, "kind");
        byte[] bytes = Json.base64(Json.str(m, "data"));
        boolean photo = "photo".equals(kind);
        if (!photo && !"voice".equals(kind) || bytes == null || bytes.length == 0 || bytes.length > MAX_MEDIA
                || photo && !Json.jpeg(bytes)) {
            hub.send(s, error("bad_media", m));
            return;
        }
        if (hub.over("media", s.key, MEDIA_PER_DAY, 86_400_000)) {
            hub.send(s, error("media_limit", m));
            return;
        }
        String id = hub.store.put(bytes);
        if (id == null) {
            hub.send(s, error("server", m));
            return;
        }
        State.Media item = new State.Media();
        item.chat = c.id;
        item.sender = s.key;
        item.ts = hub.now();
        item.size = bytes.length;
        hub.state.media.put(id, item);
        trimMedia(s.key);
        State.MediaRef ref = new State.MediaRef();
        ref.kind = kind;
        ref.id = id;
        ref.w = Json.within(m, "w", 0, 4096, 0);
        ref.h = Json.within(m, "h", 0, 4096, 0);
        ref.ms = Json.within(m, "ms", 0, 60_000, 0);
        post(s, c, photo ? "[Фото]" : "[Голосовое сообщение]", ref, m.get("nonce"));
    }

    /** Old media goes, and the oldest when what a player or all of them hold is over the cap. */
    private void trimMedia(String sender) {
        long old = hub.now() - MEDIA_KEEP_MS, mine = 0, all = 0;
        // Kept in the order they came in, so the newest are counted first from the end.
        var entries = new ArrayList<>(hub.state.media.entrySet());
        for (int i = entries.size() - 1; i >= 0; i--) {
            State.Media x = entries.get(i).getValue();
            all += x.size;
            if (x.sender.equals(sender)) mine += x.size;
            if (x.ts < old || all > MEDIA_BYTES_IN_ALL || x.sender.equals(sender) && mine > MEDIA_BYTES_PER_NICK) {
                hub.state.media.remove(entries.get(i).getKey());
                hub.store.delete(entries.get(i).getKey());
            }
        }
    }

    /** The bytes of a photo or voice message, for members of its chat only. */
    void media(Session s, JsonObject m) {
        String id = Json.cut(Json.str(m, "id", ""), 64);
        State.Media item = hub.state.media.get(id);
        State.Chat c = item == null ? null : all().get(item.chat);
        byte[] bytes = c == null || !c.members.containsKey(s.key) ? null : hub.store.get(id);
        JsonObject o = Json.obj("media");
        o.addProperty("id", id);
        if (bytes != null) o.addProperty("data", Json.base64(bytes));
        hub.send(s, o);
    }
}
