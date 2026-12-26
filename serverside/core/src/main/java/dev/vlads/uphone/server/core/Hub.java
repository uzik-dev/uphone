package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * The relay's part inside a game server: who is connected, and every frame's way to the code for it. Frames and replies
 * are those of server/src/index.js. Not thread safe: one thread calls it (see {@link UPhoneServer}).
 *
 * <p>A connection is only ever the player the game server authenticated. No name a frame carries says who sent it.
 */
final class Hub {
    static final int PROTOCOL = 1;
    static final int MAX_FRAME = 8_000, MAX_UPLOAD_FRAME = 500_000, MAX_PICTURE_FRAME = 60_000, MAX_CALL_FRAME = 65_536;
    static final int RATE_PER_10S = 30, SIDE_PER_10S = 60, MUSIC_PER_10S = 20, GAME_PER_10S = 60, TABLE_PER_10S = 150,
            FEED_PER_10S = 60;
    /** Before a frame is even read: all of one player's frames together. */
    static final int ALL_PER_10S = 600;
    static final long ALL_BYTES_PER_10S = 20_000_000;
    private static final int MAX_BLOCKS = 200, MAX_FOLLOW = 300, MAX_AVATAR = 40_000, MAX_AVATAR_VERSIONS = 2000;
    private static final int MAX_USERS = 20_000, DIGITS = 8;
    /** Frames of a player who has not said hello, or was refused: a phone needs one, and tries again ever more rarely. */
    static final int KNOCKS_PER_10S = 10;

    final Config config;
    final Platform platform;
    final Store store;
    final State state;
    private final LongSupplier clock;
    private final SecureRandom random = new SecureRandom();
    private final Map<UUID, Session> byUuid = new LinkedHashMap<>();
    private final Map<String, Session> byKey = new LinkedHashMap<>();
    /** Players without a session: when their ten seconds began and the frames since. Gone when they leave. */
    private final Map<UUID, long[]> knocks = new HashMap<>();
    /** Names (lower case) whose refusal is already in the log. */
    private final Set<String> refused = new HashSet<>();
    /** The server checks no accounts: a name proves nothing, and neither does the UUID made from it. */
    private final boolean offline;
    boolean dirty;

    final Chats chats = new Chats(this);
    final Live live = new Live(this);
    final Social social = new Social(this);
    final Skins skins = new Skins(this);
    final Models models = new Models(this);

    Hub(Config config, Platform platform, Store store, boolean offline, LongSupplier clock) {
        this.config = config;
        this.offline = offline;
        this.platform = platform;
        this.store = store;
        this.clock = clock;
        this.state = store.load();
        store.sweep(state); // does nothing unless the state was read
        chats.count();
    }

    long now() {
        return clock.getAsLong();
    }

    long nextId() {
        dirty = true;
        return state.nextId++;
    }

    void save() {
        if (!dirty) return;
        long old = now() - 86_400_000; // the longest anything is counted over
        state.log.values().forEach(times -> times.removeIf(t -> t <= old));
        state.log.values().removeIf(List::isEmpty);
        if (store.save(state)) dirty = false;
    }

    // ---- who is here ----

    Session session(String nick) {
        return nick == null ? null : byKey.get(Json.key(nick));
    }

    Iterable<Session> sessions() {
        return byKey.values();
    }

    State.User user(String nick) {
        return state.users.get(Json.key(nick));
    }

    boolean isOwner(Session s) {
        return config.owner(s.nick, s.uuid);
    }

    boolean isArtist(Session s) {
        return config.artist(s.nick, s.uuid);
    }

    /** Whether {@code owner} has blocked {@code nick}. */
    boolean hides(String owner, String nick) {
        State.User u = user(owner);
        return u != null && u.blocks.contains(Json.key(nick));
    }

    boolean apart(String a, String b) {
        return hides(a, b) || hides(b, a);
    }

    void send(Session s, JsonObject o) {
        if (s == null) return;
        byte[] data = o.toString().getBytes(StandardCharsets.UTF_8);
        if (data.length > Frames.MAX_OUT) {
            platform.warn("A frame too long for " + s.nick + " was dropped: " + Json.str(o, "t", "?"));
            return;
        }
        platform.send(s.uuid, Frames.split(false, data));
    }

    void sendBinary(Session s, byte[] data) {
        if (s != null && data.length <= Frames.MAX_OUT) platform.send(s.uuid, Frames.split(true, data));
    }

    void sendTo(String nick, JsonObject o) {
        send(session(nick), o);
    }

    /** Counts one more of this kind for this player within the window; true, and not counted, when it holds the most. */
    boolean over(String kind, String nickKey, int max, long window) {
        long now = now();
        List<Long> times = state.log.computeIfAbsent(kind + ":" + nickKey, k -> new ArrayList<>());
        times.removeIf(t -> t <= now - window);
        if (times.size() >= max) return true;
        times.add(now);
        dirty = true;
        return false;
    }

    // ---- frames ----

    void handle(UUID uuid, String name, Frames.Frame frame) {
        Session s = byUuid.get(uuid);
        if (frame.binary()) {
            if (s != null) live.binary(s, frame.data());
            return;
        }
        byte[] data = frame.data();
        if (s == null && knocking(uuid)) return;
        // Before hello there is only hello to say, and it is short: nothing bigger is even read.
        if (s == null && data.length > MAX_FRAME * 4) return;
        if (s != null && s.limited("all", now(), ALL_PER_10S, data.length, ALL_BYTES_PER_10S)) return;
        String text = new String(data, StandardCharsets.UTF_8);
        if (text.length() > MAX_UPLOAD_FRAME) {
            reply(uuid, Json.error("bad_frame"));
            return;
        }
        JsonObject m = Json.parse(text);
        if (m == null) {
            reply(uuid, Json.error("bad_json"));
            return;
        }
        String type = Json.str(m, "t");
        if (type == null || text.length() > maxFrame(type)) {
            reply(uuid, Json.error("bad_frame"));
            return;
        }
        if (type.equals("hello")) {
            hello(uuid, name, m);
            return;
        }
        if (s == null) {
            reply(uuid, Json.error("not_logged_in"));
            return;
        }
        if (limited(s, type, m)) return;
        dispatch(s, type, m);
    }

    /** Counts one more frame of a player with no session; true when there are too many: not read, not answered. */
    private boolean knocking(UUID uuid) {
        long now = now();
        long[] k = knocks.computeIfAbsent(uuid, u -> new long[]{now, 0});
        if (now - k[0] > 10_000) {
            k[0] = now;
            k[1] = 0;
        }
        return ++k[1] > KNOCKS_PER_10S;
    }

    private void reply(UUID uuid, JsonObject o) {
        platform.send(uuid, Frames.split(false, o.toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static int maxFrame(String type) {
        return switch (type) {
            case "upload", "feed_post", "feed_part", "story_post", "model_put" -> MAX_UPLOAD_FRAME;
            case "avatar", "case", "group_avatar" -> MAX_PICTURE_FRAME;
            default -> MAX_FRAME;
        };
    }

    /** The relay's separate counts, so that scrolling or a game holds up no message. */
    private boolean limited(Session s, String type, JsonObject m) {
        long now = now();
        String id = Json.str(m, "id", "");
        boolean feedPhoto = type.equals("media") && id.startsWith("f-");
        if (feedPhoto || type.startsWith("feed") || type.startsWith("story")) {
            if (!s.limited("feed", now, FEED_PER_10S)) return false;
            if (!feedPhoto) send(s, Json.of("feed_error", "slow_down"));
            return true;
        }
        return switch (type) {
            case "music_to", "radio_on", "radio_off", "radio_list", "radio_join", "radio_leave" ->
                    s.limited("music", now, MUSIC_PER_10S);
            case "game" -> s.limited("game", now, GAME_PER_10S);
            case "table" -> s.limited("table", now, TABLE_PER_10S);
            case "avatar_get", "case_get", "group_avatar_get", "group_call" -> s.limited("side", now, SIDE_PER_10S);
            default -> {
                if (!s.limited("rate", now, RATE_PER_10S)) yield false;
                send(s, Json.error("slow_down"));
                yield true;
            }
        };
    }

    private void dispatch(Session s, String type, JsonObject m) {
        switch (type) {
            case "ping" -> send(s, Json.obj("pong"));
            case "view" -> view(s, m);
            case "phone" -> phone(s, m);
            case "blocks" -> blocks(s, m);
            case "avatar" -> setPicture(s, m, false);
            case "case" -> setPicture(s, m, true);
            case "avatar_get" -> picture(s, m, false);
            case "case_get" -> picture(s, m, true);
            case "numbers" -> send(s, numbersFrame(s));
            case "number_of" -> numberOf(s, m);
            case "dial" -> dial(s, m);
            case "chats" -> chats.list(s);
            case "open_dm" -> chats.openDm(s, m);
            case "create_group" -> chats.createGroup(s, m);
            case "add_member" -> chats.addMember(s, m);
            case "leave" -> chats.leave(s, m);
            case "rename" -> chats.rename(s, m);
            case "group_avatar" -> chats.setPicture(s, m);
            case "group_avatar_get" -> chats.picture(s, m);
            case "send" -> chats.text(s, m);
            case "upload" -> chats.upload(s, m);
            case "media" -> {
                if (Json.str(m, "id", "").startsWith("f-")) social.media(s, m);
                else chats.media(s, m);
            }
            case "history" -> chats.history(s, m);
            case "read" -> chats.read(s, m);
            case "call" -> live.call(s, m);
            case "group_call" -> live.groupCall(s, m);
            case "game" -> live.game(s, m);
            case "table" -> live.table(s, m);
            case "loc" -> live.location(s, m);
            case "music_to" -> live.music(s, m);
            case "radio_on" -> live.radioOn(s, m);
            case "radio_off" -> live.radioOff(s);
            case "radio_list" -> live.radioList(s);
            case "radio_join" -> live.radioJoin(s, m);
            case "radio_leave" -> live.radioLeave(s);
            case "feed" -> social.feed(s, m);
            case "feed_post" -> social.post(s, m);
            case "feed_like" -> social.like(s, m);
            case "feed_delete" -> social.deletePost(s, m);
            case "feed_comments" -> social.comments(s, m);
            case "feed_comment" -> social.comment(s, m);
            case "feed_comment_delete" -> social.deleteComment(s, m);
            case "feed_part" -> social.part(s, m);
            case "story_list" -> send(s, social.stories(s));
            case "story_post" -> social.postStory(s, m);
            case "story_del" -> social.deleteStory(s, m);
            case "story_see" -> social.seeStory(s, m);
            case "idea" -> social.idea(s, m);
            case "my_ideas" -> send(s, social.ideas(s));
            case "idea_reply" -> social.replyIdea(s, m);
            case "idea_delete" -> social.deleteIdea(s, m);
            case "scores" -> social.scores(s, m);
            case "health" -> social.health(s, m);
            case "skins_get", "skin_like", "skin_code", "skin_review", "skin_review_delete", "skin_state" ->
                    skins.handle(s, type, m);
            case "models_list" -> models.list(s);
            case "model_put" -> models.put(s, m);
            case "model_get" -> models.get(s, m);
            case "model_delete" -> models.delete(s, m);
            default -> send(s, Json.error("unknown_type"));
        }
    }

    // ---- logging in and out ----

    private void hello(UUID uuid, String name, JsonObject m) {
        if (!Json.isNick(name)) { // a name the phone's lists cannot hold, e.g. with a dot in front
            reply(uuid, Json.error("bad_nick"));
            return;
        }
        String id = uuid.toString();
        State.User u = user(name);
        // A UUID made from the name (version 3) is no account's: an authorisation mod can let such a player in on a
        // server in online mode too.
        boolean account = !offline && uuid.version() != 3;
        if (!account && !config.offlineAllowed()) {
            refuse(uuid, name, "joined without a Minecraft account; see " + Config.OFFLINE_ALLOW + " in " + Config.FILE);
            return;
        }
        // Without accounts another UUID is only another spelling of the name ("Nick" and "NICK"), or a server that has
        // changed how it makes them. That proves nothing, so nothing is handed over, and nothing is lost either.
        if (!account && u != null && !u.uuid.equals(id)) {
            refuse(uuid, name, "the phone of this name belongs to " + u.nick + " (" + u.uuid + ")");
            return;
        }
        Session s = byUuid.get(uuid);
        if (s != null && s.limited("hello", now(), 5)) return;
        if (s == null) {
            Session old = byKey.get(Json.key(name));
            if (old != null) quit(old.uuid);
        } else {
            live.drop(s);
        }
        // The name now belongs to another account (renamed, or taken over): the old one's mail is not handed to it.
        if (u != null && !u.uuid.equals(id)) {
            forget(Json.key(name));
            u = null;
        }
        boolean fresh = u == null;
        if (fresh) {
            if (state.users.size() >= MAX_USERS) {
                reply(uuid, Json.error("server"));
                return;
            }
            u = new State.User();
            u.uuid = id;
            state.users.put(Json.key(name), u);
        }
        if (!name.equals(u.nick)) {
            u.nick = name;
            dirty = true;
        }
        if (u.number == null) {
            u.number = freeNumber();
            dirty = true;
        }
        if (s == null) {
            knocks.remove(uuid);
            s = new Session(uuid, name);
            byUuid.put(uuid, s);
            byKey.put(s.key, s);
        }
        s.plain = Json.is(m, "plain");
        s.deaf = Json.is(m, "deaf");
        s.follow = follow(m);
        s.lastOnline = s.lastPhones = null;

        JsonObject w = Json.obj("welcome");
        w.addProperty("protocol", PROTOCOL);
        w.addProperty("server", "game");
        // Only what is here: the phone reads the presence of each of these as "supported".
        w.addProperty("games", true);
        w.addProperty("table", true);
        w.addProperty("feed", true);
        w.addProperty("plain", true);
        w.addProperty("more", true);
        w.addProperty("nick", s.nick);
        w.add("chats", chats.all(s.nick));
        JsonObject online = onlineFrame(s);
        w.add("online", online.get("nicks"));
        w.add("hidden", online.get("hidden"));
        w.add("rooms", live.rooms(s));
        w.add("avatars", versions(s, false));
        w.add("cases", versions(s, true));
        w.add("phones", phonesFor(s, phoneList()));
        JsonObject numbers = numbersFrame(s);
        numbers.remove("t");
        w.add("numbers", numbers);
        send(s, w);
        if (isOwner(s)) social.waitingIdeas(s);
        broadcastOnline();
        pushPhones();
    }

    private void refuse(UUID uuid, String name, String why) {
        if (refused.size() < 1000 && refused.add(Json.key(name))) platform.warn("No phone for " + name + ": " + why);
        reply(uuid, Json.error("nick_taken"));
    }

    /** The player left the server: their phone's state is dropped. */
    void quit(UUID uuid) {
        knocks.remove(uuid);
        Session s = byUuid.get(uuid);
        if (s == null) return;
        live.drop(s);
        byUuid.remove(uuid);
        byKey.remove(s.key);
        live.gone(s);
        broadcastOnline();
        pushPhones();
    }

    private void forget(String key) {
        state.users.remove(key);
        for (State.User u : state.users.values()) u.blocks.remove(key);
        chats.forget(key);
        social.forget(key);
        state.log.keySet().removeIf(k -> k.endsWith(":" + key));
        dirty = true;
    }

    // ---- who sees whom ----

    private Set<String> follow(JsonObject m) {
        if (!(m.get("follow") instanceof JsonArray)) return null;
        Set<String> out = new java.util.HashSet<>();
        for (String n : Json.nicks(m, "follow")) {
            if (out.size() >= MAX_FOLLOW) break;
            out.add(Json.key(n));
        }
        return out;
    }

    private Set<String> followOf(Session s) {
        return s.follow != null ? s.follow : chats.partners(s.key);
    }

    /** The owner sees everyone, others those they follow and those who follow them. */
    private Predicate<String> sees(Session me) {
        if (isOwner(me)) return other -> true;
        Set<String> mine = followOf(me);
        return other -> {
            String them = Json.key(other);
            if (them.equals(me.key) || mine.contains(them)) return true;
            Session s = byKey.get(them);
            return s != null && followOf(s).contains(me.key);
        };
    }

    /** Those of these names that have not blocked this player. */
    List<String> onlineFor(String nick, List<String> all) {
        return all.stream().filter(n -> !hides(n, nick)).toList();
    }

    private JsonObject onlineFrame(Session s) {
        Predicate<String> sees = sees(s);
        List<String> nicks = byKey.values().stream().map(o -> o.nick).filter(sees).toList();
        JsonObject o = Json.obj("online");
        o.add("nicks", Json.array(onlineFor(s.nick, nicks)));
        o.add("hidden", Json.array(state.users.values().stream()
                .filter(u -> u.blocks.contains(s.key)).map(u -> u.nick).toList()));
        return o;
    }

    void broadcastOnline() {
        for (Session s : byKey.values()) {
            JsonObject o = onlineFrame(s);
            String text = o.toString();
            if (text.equals(s.lastOnline)) continue;
            s.lastOnline = text;
            send(s, o);
        }
    }

    private void view(Session s, JsonObject m) {
        s.follow = follow(m);
        s.deaf = Json.is(m, "deaf");
        pushPhones();
        broadcastOnline();
    }

    // ---- the phone in the hand ----

    private void phone(Session s, JsonObject m) {
        int make = Json.within(m, "m", 0, 7, 0), color = Json.within(m, "c", 0, 5, 0);
        // Nothing is sold here, so what is worn cannot be checked, but for what only the owner wears and what needs a
        // picture approved on the relay.
        boolean owner = isOwner(s);
        int part = Json.within(m, "k", 0, 99, 0);
        if (part == 23 || !owner && (part == 24 || part == 25)) part = 0;
        int charm = Json.within(m, "h", 0, 99, 0);
        if (charm == 22) charm = 0;
        s.phoneOut = Json.is(m, "on");
        s.look = make * 10 + color + (Json.is(m, "s") ? 100 : 0);
        s.style = part * 100 + charm;
        s.charm = charm;
        s.buds = Json.within(m, "b", 0, 99, 0);
        s.spot = Json.within(m, "a", 0, 1099, 0);
        String pair = Json.str(m, "pr", "");
        s.pair = Json.isNick(pair) ? Json.key(pair) : "";
        s.ear = Json.is(m, "e");
        s.shut = Json.is(m, "f");
        s.cracked = Json.within(m, "x", 1, 4, 0);
        List<Integer> stickers = new ArrayList<>();
        if (m.get("st") instanceof JsonArray a) {
            for (int i = 0; i < Math.min(3, a.size()); i++) {
                Long v = Json.whole(a.get(i));
                if (v == null || v < 10000 || v >= 16L * 100_000_000 || v % 100_000_000 >= 72_000_000) continue;
                long item = v / 10000 % 100;
                if (item > 0 && item != 99) stickers.add(v.intValue());
            }
        }
        s.stickers = stickers;
        pushPhones();
    }

    private record PhoneList(List<String> nicks, JsonObject looks, JsonObject styles, List<String> ears,
                             List<String> shuts, JsonObject kits) {
    }

    private PhoneList phoneList() {
        PhoneList out = new PhoneList(new ArrayList<>(), new JsonObject(), new JsonObject(), new ArrayList<>(),
                new ArrayList<>(), new JsonObject());
        for (Session a : byKey.values()) {
            if (a.buds > 0 || a.charm > 0 || !a.stickers.isEmpty() || a.cracked > 0) {
                JsonObject kit = new JsonObject();
                kit.addProperty("b", a.buds);
                kit.addProperty("h", a.charm);
                JsonArray stickers = new JsonArray();
                a.stickers.forEach(stickers::add);
                kit.add("s", stickers);
                kit.addProperty("a", a.spot);
                kit.addProperty("x", a.cracked);
                // A partner is told only when both named each other.
                Session partner = a.pair.isEmpty() ? null : byKey.get(a.pair);
                if (partner != null && partner.pair.equals(a.key)) kit.addProperty("p", a.pair);
                out.kits.add(a.key, kit);
            }
            if (a.phoneOut) {
                out.nicks.add(a.nick);
                out.looks.addProperty(a.key, a.look);
                out.styles.addProperty(a.key, a.style);
                if (a.ear) out.ears.add(a.key);
                if (a.shut) out.shuts.add(a.key);
            }
        }
        return out;
    }

    /** The part of the phone list about the players this one sees. */
    private JsonObject phonesFor(Session s, PhoneList all) {
        Predicate<String> sees = sees(s);
        JsonObject o = new JsonObject();
        o.add("nicks", Json.array(all.nicks.stream().filter(sees).toList()));
        o.add("looks", pick(all.looks, sees));
        o.add("styles", pick(all.styles, sees));
        o.add("ears", Json.array(all.ears.stream().filter(sees).toList()));
        o.add("shuts", Json.array(all.shuts.stream().filter(sees).toList()));
        o.add("kits", pick(all.kits, sees));
        return o;
    }

    private static JsonObject pick(JsonObject from, Predicate<String> sees) {
        JsonObject o = new JsonObject();
        for (var e : from.entrySet()) if (sees.test(e.getKey())) o.add(e.getKey(), e.getValue());
        return o;
    }

    void pushPhones() {
        PhoneList all = phoneList();
        for (Session s : byKey.values()) {
            JsonObject o = Json.obj("phones");
            for (var e : phonesFor(s, all).entrySet()) o.add(e.getKey(), e.getValue());
            String text = o.toString();
            if (text.equals(s.lastPhones)) continue;
            s.lastPhones = text;
            send(s, o);
        }
    }

    // ---- blocking and pictures ----

    private void blocks(Session s, JsonObject m) {
        Set<String> next = new java.util.LinkedHashSet<>();
        for (String n : Json.nicks(m, "nicks")) {
            if (next.size() >= MAX_BLOCKS) break;
            if (!Json.key(n).equals(s.key)) next.add(Json.key(n));
        }
        State.User u = user(s.nick);
        if (next.equals(u.blocks)) return;
        Set<String> old = u.blocks;
        u.blocks = next;
        dirty = true;
        for (String them : next) if (!old.contains(them)) live.cut(s, them);
        s.lastOnline = null; // the one who asked is always answered
        broadcastOnline();
    }

    private void setPicture(Session s, JsonObject m, boolean cover) {
        String data = Json.str(m, "data");
        if (data == null) {
            send(s, Json.error("bad_media"));
            return;
        }
        State.User u = user(s.nick);
        State.Picture old = cover ? u.cover : u.avatar, next = null;
        if (!data.isEmpty()) {
            next = storePicture(data, old);
            if (next == null) {
                send(s, Json.error("bad_media"));
                return;
            }
        }
        if (old != null) store.delete(old.blob);
        if (cover) u.cover = next;
        else u.avatar = next;
        dirty = true;
        JsonObject o = Json.obj(cover ? "cases" : "avatars");
        o.addProperty("nick", s.nick);
        o.addProperty("v", next == null ? 0 : next.v);
        for (Session to : byKey.values()) if (!hides(s.nick, to.nick)) send(to, o);
    }

    /** A small JPEG as a picture's next version, or null when it is not one. */
    State.Picture storePicture(String data, State.Picture old) {
        byte[] bytes = Json.base64(data);
        if (bytes == null || bytes.length > MAX_AVATAR || !Json.jpeg(bytes)) return null;
        State.Picture p = new State.Picture();
        p.blob = store.put(bytes);
        if (p.blob == null) return null;
        p.v = Math.max(now(), old == null ? 0 : old.v + 1);
        return p;
    }

    private void picture(Session s, JsonObject m, boolean cover) {
        String nick = Json.str(m, "nick");
        if (!Json.isNick(nick)) {
            send(s, Json.error("bad_nick"));
            return;
        }
        State.User u = hides(nick, s.nick) ? null : user(nick);
        State.Picture p = u == null ? null : cover ? u.cover : u.avatar;
        byte[] bytes = p == null ? null : store.get(p.blob);
        JsonObject o = Json.obj(cover ? "case_data" : "avatar_data");
        o.addProperty("nick", nick);
        o.addProperty("v", bytes == null ? 0 : p.v);
        if (bytes != null) o.addProperty("data", Json.base64(bytes));
        send(s, o);
    }

    private JsonObject versions(Session s, boolean cover) {
        JsonObject o = new JsonObject();
        for (State.User u : state.users.values()) {
            State.Picture p = cover ? u.cover : u.avatar;
            if (p != null && !hides(u.nick, s.nick)) o.addProperty(u.nick, p.v);
            if (o.size() >= MAX_AVATAR_VERSIONS) break;
        }
        return o;
    }

    // ---- numbers ----

    private String freeNumber() {
        Set<String> taken = new java.util.HashSet<>();
        for (State.User u : state.users.values()) taken.add(u.number);
        while (true) {
            String num = String.format(java.util.Locale.ROOT, "%08d", random.nextInt(100_000_000));
            if (!num.chars().allMatch(c -> c == num.charAt(0)) && !taken.contains(num)) return num;
        }
    }

    /**
     * The phone takes numbers to be known only when the list of special ones is there, so the nine are listed, all as
     * taken: nothing is sold here.
     */
    private JsonObject numbersFrame(Session s) {
        JsonObject o = Json.obj("numbers");
        o.addProperty("mine", user(s.nick).number);
        JsonArray cool = new JsonArray();
        for (int d = 1; d <= 9; d++) {
            JsonObject c = new JsonObject();
            c.addProperty("num", String.valueOf(d).repeat(DIGITS));
            c.addProperty("state", "taken");
            cool.add(c);
        }
        o.add("cool", cool);
        o.add("refunds", new JsonArray());
        return o;
    }

    private void numberOf(Session s, JsonObject m) {
        String nick = Json.str(m, "nick");
        if (!Json.isNick(nick)) {
            send(s, Json.error("bad_nick"));
            return;
        }
        State.User u = user(nick);
        JsonObject o = Json.obj("number_of");
        o.addProperty("nick", nick);
        o.addProperty("number", u == null || u.number == null ? "" : u.number);
        send(s, o);
    }

    private void dial(Session s, JsonObject m) {
        String number = Json.str(m, "number");
        if (number == null || !number.matches("\\d{1,15}")) {
            send(s, Json.error("bad_number"));
            return;
        }
        String owner = "";
        Iterator<State.User> it = state.users.values().iterator();
        while (it.hasNext()) {
            State.User u = it.next();
            if (number.equals(u.number)) owner = u.nick;
        }
        JsonObject o = Json.obj("dial");
        o.addProperty("number", number);
        o.addProperty("nick", owner);
        send(s, o);
    }
}
