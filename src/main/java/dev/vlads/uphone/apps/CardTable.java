package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * A card table for two to four, the same for every game on it. The host's phone deals and judges: it alone holds the
 * whole game, sends each of the others what that seat may see and takes from them only what they want to do. Against
 * the phone it is a table of a host and players of the phone's own. Nothing of Minecraft here: the way to the others is
 * a {@link Wire}.
 * <p>
 * Frames are JSON with "k". The host says "invite", "wait" (gathering), "view" and "end"; the others say "yes", "no",
 * "busy", "ping", "move" and "bye". A view is numbered by the game at this table ("g") and the move in it (the first
 * number of "v"); a move says what game and view it was chosen on, and has its own number ("n") against repeats.
 */
final class CardTable {
    /** How the table talks to the other phones. */
    interface Wire {
        String me();

        void send(String to, String id, String data);

        boolean online(String nick);

        boolean blocked(String nick);

        long now();
    }

    /** What is played at the table. */
    interface Game {
        CardRules deal(int seats, Random random);

        /** The numbers are a view of this game. */
        boolean readable(int[] view);

        /** That view is of a game, or a round, that is over. */
        boolean over(int[] view);
    }

    enum State {IDLE, GATHER, WAIT, PLAY, ENDED}

    enum Answer {ASKED, JOINED, DECLINED, BUSY, OFFLINE, SILENT, LEFT}

    static final class Seat {
        /** Null for a player of the phone's from the start. */
        final String nick;
        Answer answer = Answer.ASKED;
        /** The phone plays this seat. */
        boolean bot;
        private long heard, sent, asked;
        private int seq;

        private Seat(String nick, boolean bot) {
            this.nick = nick;
            this.bot = bot;
        }
    }

    private static final long BEAT_MS = 5000, SILENCE_MS = 25_000, OFFLINE_MS = 10_000;
    private static final long ASK_MS = 30_000, CARD_MS = 15_000, IDLE_MS = 300_000;
    private static final int MAX_DATA = 6000, MAX_VIEW = 600;

    private final Wire wire;
    private final Game game;
    private final Random random;
    /** Told the name of who asks to play, once. */
    private final Consumer<String> invited;

    private State state = State.IDLE;
    private boolean host = true;
    private String id = "";
    /** Why the table is gone, as a lang key. */
    private String ended = "";

    // The host's side.
    private final List<Seat> seats = new ArrayList<>();
    private CardRules rules;
    private int deals;
    private long movedAt, overSince;
    /** The version the phone's players have been asked about. */
    private int asked = -1;
    private int[] ownView;
    private CardRules ownRules;

    // The side of one who was asked.
    private String hostNick = "";
    private int[] view;
    private String[] names = new String[0];
    private int botMask, theirDeal, seq;
    private long heard, sent;

    // An invitation waiting for a reply; {@code caller} is null when there is none.
    private String caller, callerId = "", declinedId = "";
    private long calledAt;

    /** When each sender (lower case) was last answered, so that nobody can spend this phone's budget of frames. */
    private final Map<String, Long> answered = new HashMap<>();

    CardTable(Wire wire, Game game, Random random, Consumer<String> invited) {
        this.wire = wire;
        this.game = game;
        this.random = random;
        this.invited = invited;
    }

    // ---- what the screen asks ----

    State state() {
        return state;
    }

    boolean hosting() {
        return host;
    }

    String ended() {
        return ended;
    }

    String caller() {
        return caller;
    }

    String hostNick() {
        return hostNick;
    }

    /** The chairs while gathering and, for the host, in the game. The first is the host. */
    List<Seat> seats() {
        return seats;
    }

    /** What this player may see of the game; null when none is on. */
    int[] view() {
        if (state != State.PLAY) return null;
        if (!host) return view;
        if (ownRules != rules || ownView == null || ownView[0] != rules.version) {
            ownRules = rules;
            ownView = rules.view(0);
        }
        return ownView;
    }

    /** Who sits there; null for a player of the phone's from the start. */
    String nick(int seat) {
        if (host) return seat >= 0 && seat < seats.size() ? seats.get(seat).nick : null;
        return seat >= 0 && seat < names.length && !names[seat].isEmpty() ? names[seat] : null;
    }

    boolean bot(int seat) {
        if (host) return seat >= 0 && seat < seats.size() && seats.get(seat).bot;
        return (botMask & 1 << seat) != 0;
    }

    /** Nobody but this phone's own players at the table. */
    boolean alone() {
        return host && people() == 0;
    }

    private int people() {
        int n = 0;
        for (int i = 1; i < seats.size(); i++) if (!seats.get(i).bot) n++;
        return n;
    }

    /** Someone has said yes, so the game may be started. */
    boolean ready() {
        return state == State.GATHER && seats.stream().skip(1).anyMatch(s -> s.answer == Answer.JOINED);
    }

    // ---- what the player does ----

    /** A game against the phone's own players. */
    void solo(int others) {
        leave();
        host = true;
        seats.add(new Seat(wire.me(), false));
        for (int i = 0; i < Math.max(1, Math.min(CardRules.MAX_SEATS - 1, others)); i++) seats.add(new Seat(null, true));
        begin();
    }

    /** Asks up to three to play. */
    void gather(List<String> friends) {
        if (friends.isEmpty()) return;
        leave();
        host = true;
        id = UUID.randomUUID().toString().replace("-", ""); // the relay takes 40 characters
        seats.add(new Seat(wire.me(), false));
        for (String nick : friends) {
            if (seats.size() >= CardRules.MAX_SEATS) break;
            if (seats.stream().anyMatch(s -> s.nick.equalsIgnoreCase(nick))) continue;
            Seat s = new Seat(nick, false);
            s.asked = wire.now();
            seats.add(s);
        }
        state = State.GATHER;
        for (int i = 1; i < seats.size(); i++) send(seats.get(i), msg("invite"));
    }

    /** The host starts with whoever has said yes. */
    void start() {
        if (!ready()) return;
        for (int i = seats.size() - 1; i > 0; i--) {
            Seat s = seats.get(i);
            if (s.answer == Answer.JOINED) continue;
            if (s.answer == Answer.ASKED) send(s, end("started"));
            seats.remove(i);
        }
        begin();
    }

    private void begin() {
        rules = game.deal(seats.size(), random);
        deals = 1;
        state = State.PLAY;
        overSince = 0;
        changed();
    }

    void accept() {
        if (caller == null) return;
        String from = caller, table = callerId;
        caller = null;
        leave();
        host = false;
        hostNick = from;
        id = table;
        state = State.WAIT;
        heard = wire.now();
        view = null;
        theirDeal = 0;
        seq = 0;
        names = new String[0];
        botMask = 0;
        toHost(msg("yes"));
    }

    void decline() {
        if (caller == null) return;
        declinedId = callerId;
        wire.send(caller, callerId, msg("no").toString());
        caller = null;
    }

    void move(int[] move) {
        if (state != State.PLAY) return;
        if (host) {
            if (rules.play(0, move)) changed();
            return;
        }
        JsonObject o = msg("move");
        o.addProperty("g", theirDeal);
        o.addProperty("n", ++seq);
        o.addProperty("v", view[0]);
        o.add("a", array(move));
        toHost(o);
    }

    /** After a game or a round is over, the host deals the next. */
    void again() {
        if (state != State.PLAY || !host || !rules.over()) return;
        if (rules.matchOver()) {
            rules = game.deal(seats.size(), random);
            deals++;
        } else {
            rules.next();
        }
        overSince = 0;
        changed();
    }

    /** Gets up from the table, telling those who sit at it. */
    void leave() {
        if (host) {
            if (state == State.GATHER || state == State.PLAY) tellAll("left");
        } else if (state == State.WAIT || state == State.PLAY) {
            toHost(msg("bye"));
        }
        state = State.IDLE;
        seats.clear();
        rules = ownRules = null;
        ownView = view = null;
        ended = "";
        id = "";
        hostNick = "";
    }

    private void tellAll(String why) {
        for (int i = 1; i < seats.size(); i++) {
            Seat s = seats.get(i);
            boolean there = state == State.GATHER ? s.answer == Answer.ASKED || s.answer == Answer.JOINED : !s.bot;
            if (there) send(s, end(why));
        }
    }

    private void gone(String why) {
        state = State.ENDED;
        ended = why;
        rules = ownRules = null;
        ownView = view = null;
    }

    // ---- frames out ----

    private static JsonObject msg(String kind) {
        JsonObject o = new JsonObject();
        o.addProperty("k", kind);
        return o;
    }

    private static JsonObject end(String why) {
        JsonObject o = msg("end");
        o.addProperty("w", why);
        return o;
    }

    private static JsonArray array(int[] values) {
        JsonArray a = new JsonArray();
        for (int v : values) a.add(v);
        return a;
    }

    private void send(Seat to, JsonObject o) {
        to.sent = wire.now();
        wire.send(to.nick, id, o.toString());
    }

    private void toHost(JsonObject o) {
        sent = wire.now();
        wire.send(hostNick, id, o.toString());
    }

    private JsonArray namesNow() {
        JsonArray a = new JsonArray();
        for (Seat s : seats) a.add(s.nick == null ? "" : s.nick);
        return a;
    }

    private void sendView(int seat) {
        JsonObject o = msg("view");
        o.addProperty("g", deals);
        o.add("p", namesNow());
        int bots = 0;
        for (int i = 0; i < seats.size(); i++) if (seats.get(i).bot) bots |= 1 << i;
        o.addProperty("b", bots);
        o.add("v", array(rules.view(seat)));
        send(seats.get(seat), o);
    }

    private void sendWait(Seat to) {
        JsonObject o = msg("wait");
        JsonArray a = new JsonArray();
        for (Seat s : seats) if (s == seats.get(0) || s.answer == Answer.JOINED) a.add(s.nick);
        o.add("p", a);
        send(to, o);
    }

    /** The game moved: everyone sees it, and the phone's players have a new thing to think about. */
    private void changed() {
        movedAt = wire.now();
        asked = -1;
        ownView = null;
        for (int i = 1; i < seats.size(); i++) if (!seats.get(i).bot) sendView(i);
    }

    /** Someone at the game is gone: the phone plays on for them while another person is still there. */
    private void drop(int seat) {
        seats.get(seat).bot = true;
        if (people() == 0 && !rules.over()) gone("uphone.cards.all_left");
        else changed();
    }

    // ---- time ----

    /** Every tick. {@code botsMayMove} is false while a game against the phone is not being looked at. */
    void tick(boolean botsMayMove) {
        long now = wire.now();
        if (caller != null && (now - calledAt > CARD_MS || wire.blocked(caller))) caller = null;
        if (state == State.IDLE || state == State.ENDED) return;
        if (!host) {
            if (wire.blocked(hostNick) || quiet(hostNick, heard, now)) {
                toHost(msg("bye"));
                gone("uphone.cards.lost_link");
            } else if (now - sent >= BEAT_MS) {
                toHost(msg("ping"));
            }
        } else if (state == State.GATHER) {
            gathering(now);
        } else {
            playing(now, botsMayMove);
        }
    }

    private boolean quiet(String nick, long since, long now) {
        return now - since > (wire.online(nick) ? SILENCE_MS : OFFLINE_MS);
    }

    private void gathering(long now) {
        for (int i = 1; i < seats.size(); i++) {
            Seat s = seats.get(i);
            if (s.answer != Answer.ASKED && s.answer != Answer.JOINED) continue;
            Answer gone = wire.blocked(s.nick) ? Answer.LEFT
                    : s.answer == Answer.ASKED ? now - s.asked > ASK_MS ? Answer.SILENT : null
                    : quiet(s.nick, s.heard, now) ? Answer.LEFT : null;
            if (gone != null) {
                s.answer = gone;
                send(s, end("left"));
            } else if (now - s.sent >= BEAT_MS) {
                if (s.answer == Answer.ASKED) send(s, msg("invite"));
                else sendWait(s);
            }
        }
    }

    private void playing(long now, boolean botsMayMove) {
        for (int i = 1; i < seats.size(); i++) {
            Seat s = seats.get(i);
            if (s.bot) continue;
            if (wire.blocked(s.nick) || quiet(s.nick, s.heard, now)) {
                send(s, end("lost"));
                drop(i);
                if (state != State.PLAY) return;
            } else if (now - s.sent >= BEAT_MS) {
                sendView(i);
            }
        }
        if (rules.over() && people() > 0) { // a table left standing is cleared in the end
            if (overSince == 0) overSince = now;
            if (now - overSince > IDLE_MS) {
                tellAll("closed");
                gone("uphone.cards.closed");
                return;
            }
        }
        if (!botsMayMove) {
            movedAt = now;
        } else if (rules.version != asked && now - movedAt >= rules.pace()) {
            asked = rules.version;
            phoneMoves();
        }
    }

    /** The first of the phone's players with something to do does it; those out of turn go first. */
    private void phoneMoves() {
        for (boolean waited : new boolean[]{false, true}) {
            for (int i = 0; i < seats.size(); i++) {
                if (!seats.get(i).bot || rules.waitsFor(i) != waited) continue;
                int[] move = rules.think(i, random);
                if (move != null && rules.play(i, move)) {
                    changed();
                    return;
                }
            }
        }
    }

    // ---- frames in ----

    /** The relay says that player is not there. */
    void off(String from, String table) {
        if (!host || state != State.GATHER || !table.equals(id)) return; // in a game the silence tells
        for (Seat s : seats) {
            if (s.answer == Answer.ASKED && from.equalsIgnoreCase(s.nick)) s.answer = Answer.OFFLINE;
        }
    }

    /** A frame from another phone: anything may be in it. */
    void receive(String from, String table, String data) {
        if (from.isEmpty() || table.isEmpty() || data.length() > MAX_DATA || wire.blocked(from)) return;
        JsonObject o;
        try {
            o = JsonParser.parseString(data).getAsJsonObject();
        } catch (RuntimeException e) {
            return;
        }
        String kind = str(o, "k");
        if (kind.equals("invite")) {
            invitation(from, table);
            return;
        }
        if (caller != null && table.equals(callerId) && from.equalsIgnoreCase(caller)) {
            if (kind.equals("end")) caller = null;
            return;
        }
        if (state != State.IDLE && state != State.ENDED && table.equals(id)) {
            if (host) fromPlayer(from, kind, o);
            else if (from.equalsIgnoreCase(hostNick)) fromHost(kind, o);
            return;
        }
        // A table this phone no longer has (given up, or Minecraft was restarted): the other side is told.
        switch (kind) {
            case "wait", "view" -> reply(from, table, msg("bye"));
            case "yes", "ping", "move" -> reply(from, table, end("left"));
            default -> {
            }
        }
    }

    /** Whether an answer to that sender is due: no more than one a second each. */
    private boolean mayAnswer(String from) {
        long now = wire.now();
        answered.values().removeIf(at -> Math.abs(now - at) >= 1000);
        return answered.putIfAbsent(from.toLowerCase(Locale.ROOT), now) == null;
    }

    /** What is said back to a frame there is nothing else to do with. */
    private void reply(String from, String table, JsonObject o) {
        if (mayAnswer(from)) wire.send(from, table, o.toString());
    }

    private void invitation(String from, String table) {
        if (table.equals(declinedId)) { // the reply was lost
            reply(from, table, msg("no"));
            return;
        }
        long now = wire.now();
        boolean sameHost = !host && (state == State.WAIT || state == State.PLAY) && from.equalsIgnoreCase(hostNick);
        if (sameHost && table.equals(id)) {
            heard = now; // our "yes" was lost: they are still there
            if (mayAnswer(from)) toHost(msg("yes"));
            return;
        }
        if (host && table.equals(id) && !id.isEmpty()) return;
        if (caller != null && table.equals(callerId) && from.equalsIgnoreCase(caller)) {
            calledAt = now;
            return;
        }
        // Busy with other people: a game against the phone, or one that is over, can be left for it.
        boolean busy = state == State.GATHER || state == State.WAIT && !sameHost
                || state == State.PLAY && !sameHost && (host ? people() > 0 && !rules.over() : !over(view));
        if (busy || caller != null && !from.equalsIgnoreCase(caller)) {
            reply(from, table, msg("busy"));
            return;
        }
        boolean known = caller != null && now - calledAt < CARD_MS; // one chime, however often asked
        caller = from;
        callerId = table;
        calledAt = now;
        if (!known) invited.accept(from);
    }

    private boolean over(int[] numbers) {
        return numbers != null && game.over(numbers);
    }

    private void fromPlayer(String from, String kind, JsonObject o) {
        int at = -1;
        for (int i = 1; i < seats.size(); i++) if (from.equalsIgnoreCase(seats.get(i).nick)) at = i;
        boolean there = at > 0 && (state == State.GATHER || !seats.get(at).bot);
        if (!there) {
            if (kind.equals("yes") || kind.equals("ping") || kind.equals("move")) {
                reply(from, id, end("left"));
            }
            return;
        }
        Seat s = seats.get(at);
        s.heard = wire.now();
        if (state == State.GATHER) {
            boolean open = s.answer == Answer.ASKED || s.answer == Answer.OFFLINE;
            switch (kind) {
                case "yes", "ping" -> { // "ping" when the "yes" itself was lost
                    if (open) {
                        s.answer = Answer.JOINED;
                        sendWait(s);
                    }
                }
                case "no" -> {
                    if (open) s.answer = Answer.DECLINED;
                }
                case "busy" -> {
                    if (open) s.answer = Answer.BUSY;
                }
                case "bye" -> s.answer = Answer.LEFT;
                default -> {
                }
            }
            return;
        }
        switch (kind) {
            case "bye" -> drop(at);
            case "yes" -> {
                if (wire.now() - s.sent >= 1000) sendView(at);
            }
            case "move" -> theirMove(at, s, o);
            default -> {
            }
        }
    }

    private void theirMove(int at, Seat s, JsonObject o) {
        int n = num(o, "n"), v = num(o, "v");
        if (num(o, "g") == deals) {
            if (n <= s.seq) return; // a repeat
            s.seq = n;
            int[] move = ints(o.get("a"), 3);
            if (move != null && move.length > 0 && v <= rules.version && v >= rules.since(move) && rules.play(at, move)) {
                changed();
                return;
            }
        }
        // Not taken: they are shown how things stand, but no faster than once a second.
        if (wire.now() - s.sent >= 1000) sendView(at);
    }

    private void fromHost(String kind, JsonObject o) {
        heard = wire.now();
        switch (kind) {
            case "wait" -> {
                String[] p = strings(o.get("p"));
                if (state == State.WAIT && p != null) names = p;
            }
            case "view" -> {
                int g = num(o, "g");
                int[] v = ints(o.get("v"), MAX_VIEW);
                String[] p = strings(o.get("p"));
                if (g < theirDeal || v == null || p == null || !game.readable(v) || v[1] != p.length) return;
                if (g == theirDeal && view != null && v[0] < view[0]) return; // an older one
                theirDeal = g;
                view = v;
                names = p;
                botMask = Math.max(0, num(o, "b"));
                state = State.PLAY;
            }
            case "end" -> gone(switch (str(o, "w")) {
                case "started" -> "uphone.cards.started_without";
                case "lost" -> "uphone.cards.lost_link";
                case "closed" -> "uphone.cards.closed";
                default -> "uphone.cards.host_left";
            });
            default -> {
            }
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    private static boolean number(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber();
    }

    /** A number that is not one, or is far too big, comes out as -1. */
    private static int whole(JsonElement e) {
        if (!number(e)) return -1;
        double d = e.getAsDouble(); // unlike getAsInt, never throws
        return Math.abs(d) <= 1e9 ? (int) d : -1;
    }

    private static int num(JsonObject o, String key) {
        return whole(o.get(key));
    }

    private static int[] ints(JsonElement e, int max) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() > max) return null;
        JsonArray a = e.getAsJsonArray();
        int[] values = new int[a.size()];
        for (int i = 0; i < values.length; i++) {
            if (!number(a.get(i))) return null;
            values[i] = whole(a.get(i));
        }
        return values;
    }

    /** Up to four names, each empty or a nick (as {@code Pocket.nick}; nothing of Minecraft here). */
    private static String[] strings(JsonElement e) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() > CardRules.MAX_SEATS) return null;
        JsonArray a = e.getAsJsonArray();
        String[] values = new String[a.size()];
        for (int i = 0; i < values.length; i++) {
            JsonElement x = a.get(i);
            if (!x.isJsonPrimitive() || !x.getAsString().matches("([A-Za-z0-9_]{1,16})?")) return null;
            values[i] = x.getAsString();
        }
        return values;
    }
}
