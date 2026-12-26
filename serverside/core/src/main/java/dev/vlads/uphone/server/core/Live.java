package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** What is passed from phone to phone and kept nowhere: calls, games, tables, positions, music, radios. */
final class Live {
    private static final int MAX_ROOM = 8, TABLE_SEATS = 3, MAX_TABLE = 6_000, MAX_SHARE = 50, MAX_LISTENERS = 20;
    private static final int CALL_FRAMES_PER_10S = 600, MAX_MUSIC_FRAME = 1025, MUSIC_FRAMES_PER_10S = 400;
    private static final long CALL_BYTES_PER_10S = 5_000_000;
    private static final int RADIO_LISTENERS = 30, RADIO_FRAMES_PER_10S = 800;
    private static final List<String> GAME_OPS = List.of("invite", "accept", "decline", "busy", "leave", "resign", "state", "shot", "result");
    private static final List<String> TABLE_APPS = List.of("durak", "uno", "list");
    private static final Pattern GAME_ID = Pattern.compile("[A-Za-z0-9-]{1,40}");

    private final Hub hub;

    Live(Hub hub) {
        this.hub = hub;
    }

    // ---- calls ----

    void call(Session s, JsonObject m) {
        String to = Json.str(m, "to"), op = Json.str(m, "op");
        if (!Json.isNick(to) || Json.key(to).equals(s.key) || op == null
                || !List.of("invite", "accept", "decline", "end").contains(op)) {
            hub.send(s, Json.error("bad_call"));
            return;
        }
        boolean invite = op.equals("invite");
        Session there = hub.session(to);
        // To someone they blocked, a phone looks switched off. A call under another name is the darknet's, not here.
        if (there == null || invite && (hub.hides(to, s.nick) || m.has("as"))) {
            if (invite) {
                JsonObject o = Json.obj("call");
                o.addProperty("from", to);
                o.addProperty("op", "unavailable");
                hub.send(s, o);
            }
            return;
        }
        if (invite || op.equals("accept")) leaveRoom(s);
        if (invite) {
            s.ringing = there.key;
            s.peer = null;
        } else if (op.equals("accept")) {
            if (s.key.equals(there.ringing)) {
                there.ringing = null;
                there.peer = s.key;
                s.ringing = null;
                s.peer = there.key;
            }
        } else {
            hangUp(s, there.key);
            hangUp(there, s.key);
        }
        JsonObject o = Json.obj("call");
        o.addProperty("from", s.nick);
        o.addProperty("op", op);
        o.addProperty("video", Json.is(m, "video"));
        hub.send(there, o);
    }

    private static void hangUp(Session s, String them) {
        if (them.equals(s.ringing)) s.ringing = null;
        if (them.equals(s.peer)) s.peer = null;
    }

    // ---- group calls ----

    private List<String> roomNicks(String chat) {
        List<String> out = new ArrayList<>();
        for (Session s : hub.sessions()) if (chat.equals(s.room)) out.add(s.nick);
        return out;
    }

    /** The group calls going on in this player's chats. */
    JsonObject rooms(Session me) {
        JsonObject o = new JsonObject();
        for (State.Chat c : hub.state.chats.values()) {
            if (!c.members.containsKey(me.key) || !c.kind.equals("group")) continue;
            List<String> inside = hub.onlineFor(me.nick, roomNicks(c.id));
            if (!inside.isEmpty()) o.add(c.id, Json.array(inside));
        }
        return o;
    }

    /** Tells the group who is in its call. */
    void pushRoom(String chat) {
        State.Chat c = hub.state.chats.get(chat);
        if (c == null) return;
        List<String> inside = roomNicks(chat);
        for (State.Member x : c.members.values()) {
            Session s = hub.session(x.nick);
            if (s == null) continue;
            JsonObject o = Json.obj("group_call");
            o.addProperty("op", "state");
            o.addProperty("chat", chat);
            o.add("nicks", Json.array(hub.onlineFor(s.nick, inside)));
            hub.send(s, o);
        }
    }

    void leaveRoom(Session s) {
        String room = s.room;
        if (room == null) return;
        s.room = null;
        pushRoom(room);
    }

    void groupCall(Session s, JsonObject m) {
        String chat = Json.str(m, "chat", ""), op = Json.str(m, "op", "");
        if (op.equals("leave")) {
            if (chat.equals(s.room)) leaveRoom(s);
            return;
        }
        if (!op.equals("join")) {
            hub.send(s, Json.error("bad_call"));
            return;
        }
        State.Chat c = hub.state.chats.get(chat);
        if (c == null || !c.kind.equals("group") || !c.members.containsKey(s.key)) {
            hub.send(s, Json.error("no_chat"));
            return;
        }
        List<String> inside = roomNicks(chat);
        if (inside.size() >= MAX_ROOM && !chat.equals(s.room)) {
            JsonObject o = Json.obj("group_call");
            o.addProperty("op", "full");
            o.addProperty("chat", chat);
            hub.send(s, o);
            return;
        }
        leaveRoom(s);
        s.room = chat;
        s.ringing = s.peer = null;
        pushRoom(chat);
        if (!inside.isEmpty()) return;
        // The first one in rings the others.
        JsonObject ring = Json.obj("group_call");
        ring.addProperty("op", "ring");
        ring.addProperty("chat", chat);
        ring.addProperty("from", s.nick);
        for (State.Member x : c.members.values()) {
            if (Json.key(x.nick).equals(s.key) || hub.apart(x.nick, s.nick)) continue;
            hub.sendTo(x.nick, ring);
        }
    }

    // ---- voice and pictures ----

    void binary(Session s, byte[] data) {
        if (data.length == 0) return;
        if (data[0] == 4) musicFrame(s, data);
        // 6 is also the word two calling phones say about the other voice chats, so it is a radio's only on air.
        else if ((data[0] == 6 || data[0] == 7) && s.onAir()) radioFrame(s, data);
        else callFrame(s, data);
    }

    private void callFrame(Session s, byte[] data) {
        if (s.peer == null && s.room == null || data.length > Hub.MAX_CALL_FRAME) return;
        if (s.limited("call", hub.now(), CALL_FRAMES_PER_10S, data.length, CALL_BYTES_PER_10S)) return;
        if (s.room != null) {
            roomFrame(s, data);
            return;
        }
        Session to = hub.session(s.peer);
        if (to != null && s.key.equals(to.peer)) hub.sendBinary(to, data);
    }

    /** A frame with the sender's name put in front: kind, length of the name, name, the rest from {@code from}. */
    private static byte[] named(int kind, String nick, byte[] data, int from) {
        byte[] name = nick.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[2 + name.length + data.length - from];
        out[0] = (byte) kind;
        out[1] = (byte) name.length;
        System.arraycopy(name, 0, out, 2, name.length);
        System.arraycopy(data, from, out, 2 + name.length, data.length - from);
        return out;
    }

    /** Voice of a group call; the whole frame, its first byte too, follows the name. */
    private void roomFrame(Session s, byte[] data) {
        if (data[0] != 1) return; // voice only
        State.Chat c = hub.state.chats.get(s.room);
        if (c == null || !c.members.containsKey(s.key)) return;
        byte[] out = named(3, s.nick, data, 0);
        for (Session to : hub.sessions()) {
            if (to == s || !s.room.equals(to.room) || hub.hides(s.nick, to.nick)) continue;
            hub.sendBinary(to, out);
        }
    }

    // ---- games for two and tables ----

    void game(Session s, JsonObject m) {
        String to = Json.str(m, "to"), op = Json.str(m, "op"), id = Json.str(m, "id", "");
        if (!Json.isNick(to) || Json.key(to).equals(s.key) || !GAME_ID.matcher(id).matches() || op == null || !GAME_OPS.contains(op)) {
            hub.send(s, Json.error("bad_game"));
            return;
        }
        Session there = hub.session(to);
        JsonObject o = Json.obj("game");
        o.addProperty("id", id);
        if (there == null || hub.hides(to, s.nick)) {
            o.addProperty("from", to);
            o.addProperty("op", "unavailable");
            hub.send(s, o);
            return;
        }
        o.addProperty("from", s.nick);
        o.addProperty("op", op);
        copy(m, o, "r", 10_000); // which game in a row
        copy(m, o, "n", 100); // which shot
        copy(m, o, "cell", 99);
        copy(m, o, "res", 2); // miss, hit, sunk
        if (m.get("ship") instanceof JsonArray ship && ship.size() <= 4) {
            JsonArray cells = new JsonArray();
            for (var e : ship) {
                Long v = Json.whole(e);
                if (v != null && v >= 0 && v <= 99) cells.add(v);
            }
            if (cells.size() == ship.size()) o.add("ship", cells);
        }
        if (Json.is(m, "ready")) o.addProperty("ready", true);
        if (Json.is(m, "again")) o.addProperty("again", true);
        hub.send(there, o);
    }

    private static void copy(JsonObject from, JsonObject to, String key, int max) {
        Long v = Json.whole(from, key);
        if (v != null && v >= 0 && v <= max) to.addProperty(key, v);
    }

    void table(Session s, JsonObject m) {
        Map<String, String> named = new LinkedHashMap<>();
        for (String x : Json.nicks(m, "to")) {
            if (!Json.key(x).equals(s.key)) named.put(Json.key(x), x);
            if (named.size() == TABLE_SEATS) break;
        }
        String id = Json.str(m, "id", ""), app = Json.str(m, "app"), data = Json.str(m, "data");
        if (named.isEmpty() || !GAME_ID.matcher(id).matches() || app == null || !TABLE_APPS.contains(app)
                || data == null || data.length() > MAX_TABLE) {
            hub.send(s, Json.error("bad_table"));
            return;
        }
        for (String name : named.values()) {
            Session there = hub.session(name);
            JsonObject o = Json.obj("table");
            o.addProperty("app", app);
            o.addProperty("id", id);
            if (there == null || hub.hides(name, s.nick)) {
                o.addProperty("from", name);
                o.addProperty("off", true);
                hub.send(s, o);
            } else {
                o.addProperty("from", s.nick);
                o.addProperty("data", data);
                hub.send(there, o);
            }
        }
    }

    // ---- positions ----

    void location(Session s, JsonObject m) {
        Map<String, String> to = new LinkedHashMap<>();
        for (String x : Json.nicks(m, "to")) {
            if (to.size() >= MAX_SHARE) break;
            if (!Json.key(x).equals(s.key)) to.put(Json.key(x), x);
        }
        JsonObject o = Json.obj("loc");
        o.addProperty("from", s.nick);
        if (Json.is(m, "off")) {
            o.addProperty("off", true);
        } else {
            Long x = Json.whole(m, "x"), y = Json.whole(m, "y"), z = Json.whole(m, "z"), yaw = Json.whole(m, "yaw");
            if (x == null || y == null || z == null || yaw == null || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000
                    || Math.abs(y) > 4096 || Math.abs(yaw) > 100_000) {
                hub.send(s, Json.error("bad_loc"));
                return;
            }
            o.addProperty("x", x);
            o.addProperty("y", y);
            o.addProperty("z", z);
            o.addProperty("yaw", yaw);
            o.addProperty("dim", Json.cut(Json.str(m, "dim", ""), 64));
            o.addProperty("server", Json.cut(Json.str(m, "server", ""), 128));
        }
        for (String name : to.values()) if (!hub.hides(s.nick, name)) hub.sendTo(name, o);
    }

    // ---- music for those nearby ----

    private static JsonObject music(String from) {
        JsonObject o = Json.obj("music");
        o.addProperty("from", from);
        return o;
    }

    void music(Session s, JsonObject m) {
        int disc = Json.within(m, "disc", 0, 31, -1);
        List<String> next = new ArrayList<>();
        for (String x : Json.nicks(m, "nicks")) {
            String n = Json.key(x);
            if (next.size() >= MAX_LISTENERS) break;
            if (!n.equals(s.key) && !next.contains(n) && hub.session(n) != null && !hub.apart(s.nick, n)) next.add(n);
        }
        boolean changed = s.musicDisc != disc;
        for (String n : next) {
            if (!changed && s.musicTo.contains(n)) continue;
            JsonObject o = music(s.nick);
            o.addProperty("disc", disc);
            hub.sendTo(n, o);
        }
        for (String n : s.musicTo) if (!next.contains(n)) stopped(s, n);
        s.musicTo = next;
        s.musicDisc = disc;
    }

    private void stopped(Session s, String listener) {
        JsonObject o = music(s.nick);
        o.addProperty("stop", true);
        hub.sendTo(listener, o);
    }

    private void musicFrame(Session s, byte[] data) {
        if (s.musicTo.isEmpty() || data.length < 2 || data.length > MAX_MUSIC_FRAME) return;
        if (s.limited("musicFrame", hub.now(), MUSIC_FRAMES_PER_10S)) return;
        byte[] out = named(5, s.nick, data, 1);
        for (String n : s.musicTo) {
            Session to = hub.session(n);
            if (to != null && !to.deaf && !hub.apart(s.nick, n)) hub.sendBinary(to, out);
        }
    }

    // ---- radios ----

    private static JsonObject stationInfo(Session s) {
        JsonObject o = Json.obj("radio");
        o.addProperty("from", s.nick);
        o.addProperty("name", s.radioName);
        o.addProperty("disc", s.radioDisc);
        o.addProperty("listeners", s.listeners.size());
        return o;
    }

    private static JsonObject radioGone(String from) {
        JsonObject o = Json.obj("radio");
        o.addProperty("from", from);
        o.addProperty("off", true);
        return o;
    }

    void radioOn(Session s, JsonObject m) {
        String name = Json.oneLine(Json.str(m, "name"), 30);
        if (name.isEmpty()) name = s.nick;
        int disc = Json.within(m, "disc", 0, 99, -1);
        boolean changed = s.onAir() && (s.radioDisc != disc || !s.radioName.equals(name));
        s.radioName = name;
        s.radioDisc = disc;
        JsonObject info = stationInfo(s), mine = info.deepCopy();
        mine.addProperty("t", "radio_me");
        hub.send(s, mine);
        if (changed) for (String n : s.listeners) hub.sendTo(n, info);
    }

    void radioOff(Session s) {
        if (!s.onAir()) return;
        s.radioName = null;
        for (String n : s.listeners) hub.sendTo(n, radioGone(s.nick));
        s.listeners.clear();
    }

    void radioList(Session s) {
        JsonArray list = new JsonArray();
        for (Session x : hub.sessions()) {
            if (!x.onAir() || x == s || hub.apart(s.nick, x.nick) || list.size() >= 50) continue;
            JsonObject o = new JsonObject();
            o.addProperty("nick", x.nick);
            o.addProperty("name", x.radioName);
            o.addProperty("listeners", x.listeners.size());
            list.add(o);
        }
        JsonObject o = Json.obj("radios");
        o.add("list", list);
        hub.send(s, o);
    }

    void radioJoin(Session s, JsonObject m) {
        String host = Json.str(m, "nick", "");
        radioLeave(s);
        Session x = Json.isNick(host) && !hub.apart(s.nick, host) ? hub.session(host) : null;
        if (x == null || !x.onAir() || !x.listeners.contains(s.key) && x.listeners.size() >= RADIO_LISTENERS) {
            JsonObject o = radioGone(Json.cut(host, 16));
            o.addProperty("full", x != null && x.onAir());
            hub.send(s, o);
            return;
        }
        x.listeners.add(s.key);
        s.tuned = x.key;
        hub.send(s, stationInfo(x));
    }

    void radioLeave(Session s) {
        if (s.tuned == null) return;
        Session host = hub.session(s.tuned);
        s.tuned = null;
        if (host != null) host.listeners.remove(s.key);
    }

    private void radioFrame(Session s, byte[] data) {
        if (data.length < 2 || data.length > MAX_MUSIC_FRAME) return;
        if (s.limited("radio", hub.now(), RADIO_FRAMES_PER_10S)) return;
        byte[] out = named(data[0], s.nick, data, 1);
        for (String n : s.listeners) {
            Session to = hub.session(n);
            if (to != null && !hub.apart(s.nick, n)) hub.sendBinary(to, out);
        }
    }

    // ---- ends ----

    /** This connection starts anew or goes: it stays in no call, plays for nobody and listens to nobody. */
    void drop(Session s) {
        leaveRoom(s);
        for (String n : s.musicTo) stopped(s, n);
        s.musicTo = List.of();
        s.musicDisc = -1;
        radioOff(s);
        radioLeave(s);
        s.ringing = s.peer = null;
    }

    /** That player's session is over: the others forget them. */
    void gone(Session s) {
        for (Session x : hub.sessions()) {
            hangUp(x, s.key);
            x.listeners.remove(s.key);
            if (x.musicTo.contains(s.key)) x.musicTo = x.musicTo.stream().filter(n -> !n.equals(s.key)).toList();
        }
    }

    /** One of the two has blocked the other: nothing goes on between them. */
    void cut(Session s, String them) {
        hangUp(s, them);
        Session other = hub.session(them);
        if (other == null) return;
        hangUp(other, s.key);
        cutRadio(s, other);
        cutRadio(other, s);
    }

    private void cutRadio(Session host, Session listener) {
        if (!host.listeners.remove(listener.key)) return;
        listener.tuned = null;
        hub.send(listener, radioGone(host.nick));
    }
}
