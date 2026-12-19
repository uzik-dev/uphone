package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Sea battle against the phone or against another player. The sea to shoot at is above (on the right of a wide
 * screen), yours is the small one below (on the left).
 * <p>
 * A game for two goes through the relay as "game" frames. Neither phone learns where the other's ships are: each shot
 * is answered with miss, hit or sunk. The game lives here, so it goes on while the app or the phone is put away.
 * Each phone says something every few seconds, which repeats whatever may have been lost and shows it is still there.
 */
public class BattleApp extends GameApp {
    private static final int N = 10;
    private static final int[] FLEET = {4, 3, 3, 2, 2, 2, 1, 1, 1, 1};
    private static final float LIST_Y = 76, ROW = 38;
    /** How often a phone in a game speaks, and how long the other one may be quiet: online, and gone offline. */
    private static final long BEAT_MS = 5000, SILENCE_MS = 25_000, OFFLINE_MS = 10_000;
    /** How long an invitation waits, how long one lives without being repeated, and a rematch after a game. */
    private static final long ASK_MS = 30_000, CARD_MS = 15_000, REMATCH_MS = 180_000;
    private static final long NOTICE_MS = 5000, SURE_MS = 3000;
    private static final int SEA = 0xFF0E2238, HOVER = 0xFF1B3553, SOFT = 0xFF9FB6D1, GOLD = 0xFFFFD23F;
    private static final int GREEN = 0xFF7DE08A, ORANGE = 0xFFFFB04A;

    private enum State {MENU, SOLO, LOBBY, INVITING, ARRANGE, PLAY, OVER}

    /** One side's sea: where the ships are and where the other has shot. */
    private static final class Sea {
        /** 0 water, else the ship's number + 1; in another player's sea only the decks hit are known, as 1. */
        final int[] ship = new int[N * N];
        final boolean[] shot = new boolean[N * N];
        final boolean[] down = new boolean[N * N]; // decks of ships gone down
        final int[] left = new int[FLEET.length]; // decks still afloat
        int lost; // ships gone down

        boolean sunk() {
            return lost == FLEET.length;
        }
    }

    private final Random random = new Random();
    private State state = State.MENU;

    // The game against the phone.
    private Sea mine, theirs;
    private boolean started, myTurn, over, won, record;
    private int wait;

    // The game against a player; {@code opponent} is null when there is none.
    private String opponent, gameId = "";
    private Sea ours, foe;
    private int round, myShots, theirShots, pending = -1;
    private boolean inviter, myMove, ready, theirReady, again, theirAgain, resigned;
    /** The other side has left: nothing more is sent to it. */
    private boolean gone;
    private JsonObject answer; // to their last shot, in case it did not arrive
    private long askedAt, heardAt, sentAt, endedAt, sureAt;
    private boolean duelWon, duelBroken, duelRecord;
    private String endLine = "";

    // An invitation waiting for a reply; {@code caller} is null when there is none.
    private String caller, callerId = "", declinedId = "";
    private long calledAt;

    private String notice = "";
    private long noticeAt;
    private float scroll;

    // Placing the ships by hand: the ship in hand (-1 none), how it lies, the solo sea being arranged.
    private int sel;
    private boolean vertical, editing;
    private Sea before;
    private long badAt;

    public BattleApp() {
        super("seabattle");
        restart();
        // Other games hear the same frames, so this one joins them rather than replacing them.
        Messenger.HANDLERS.merge("game", this::handle, java.util.function.Consumer::andThen);
    }

    @Override
    public int badge() {
        return caller != null || state == State.PLAY && myMove && !visible() || state == State.OVER && theirAgain && !again ? 1 : 0;
    }

    private void restart() {
        mine = fleet();
        theirs = fleet();
        started = over = won = record = editing = false;
        myTurn = true;
        wait = 0;
    }

    /** The ships at random, none touching another, not even by a corner. */
    private Sea fleet() {
        while (true) {
            Sea sea = new Sea();
            if (place(sea)) return sea;
        }
    }

    private boolean place(Sea sea) {
        for (int s = 0; s < FLEET.length; s++) {
            int length = FLEET[s];
            boolean placed = false;
            for (int attempt = 0; attempt < 200 && !placed; attempt++) {
                boolean down = random.nextBoolean();
                int x = random.nextInt(down ? N : N - length + 1), y = random.nextInt(down ? N - length + 1 : N);
                boolean free = true;
                for (int k = 0; k < length; k++) free &= clear(sea, x + (down ? 0 : k), y + (down ? k : 0));
                if (!free) continue;
                for (int k = 0; k < length; k++) sea.ship[(y + (down ? k : 0)) * N + x + (down ? 0 : k)] = s + 1;
                sea.left[s] = length;
                placed = true;
            }
            if (!placed) return false;
        }
        return true;
    }

    private static boolean clear(Sea sea, int x, int y) {
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int cx = x + dx, cy = y + dy;
                if (cx >= 0 && cx < N && cy >= 0 && cy < N && sea.ship[cy * N + cx] != 0) return false;
            }
        }
        return true;
    }

    // ---- placing the ships by hand ----

    private static boolean placed(Sea sea, int s) {
        return sea.left[s] > 0;
    }

    /** The first ship still to be put on the sea, or -1 when all stand. */
    private static int unplaced(Sea sea) {
        for (int s = 0; s < FLEET.length; s++) if (!placed(sea, s)) return s;
        return -1;
    }

    private static boolean fits(Sea sea, int s, int x, int y, boolean down) {
        int len = FLEET[s];
        if (x < 0 || y < 0 || x + (down ? 0 : len - 1) >= N || y + (down ? len - 1 : 0) >= N) return false;
        for (int k = 0; k < len; k++) if (!clear(sea, x + (down ? 0 : k), y + (down ? k : 0))) return false;
        return true;
    }

    private static void put(Sea sea, int s, int x, int y, boolean down) {
        for (int k = 0; k < FLEET[s]; k++) sea.ship[(y + (down ? k : 0)) * N + x + (down ? 0 : k)] = s + 1;
        sea.left[s] = FLEET[s];
    }

    private static void lift(Sea sea, int s) {
        for (int c = 0; c < N * N; c++) if (sea.ship[c] == s + 1) sea.ship[c] = 0;
        sea.left[s] = 0;
    }

    private static boolean upright(Sea sea, int s) {
        for (int c = 0; c < N * N; c++) if (sea.ship[c] == s + 1) return FLEET[s] > 1 && c + N < N * N && sea.ship[c + N] == s + 1;
        return false;
    }

    private static Sea copy(Sea sea) {
        Sea c = new Sea();
        System.arraycopy(sea.ship, 0, c.ship, 0, N * N);
        System.arraycopy(sea.left, 0, c.left, 0, FLEET.length);
        return c;
    }

    /** Where the ship in hand would stand for a tap on a cell: pulled in from the edge of the sea. */
    private int[] spot(int i) {
        int len = FLEET[sel], x = i % N, y = i / N;
        return vertical ? new int[]{x, Math.min(y, N - len)} : new int[]{Math.min(x, N - len), y};
    }

    /** A tap on the sea being arranged: a ship standing there is taken up, else the ship in hand is put down. */
    private void tapSea(Sea sea, int i) {
        int s = sea.ship[i] - 1;
        if (s >= 0) {
            vertical = upright(sea, s);
            lift(sea, s);
            sel = s;
            badAt = 0;
            return;
        }
        if (sel < 0) return;
        int[] p = spot(i);
        if (!fits(sea, sel, p[0], p[1], vertical)) {
            badAt = System.currentTimeMillis();
            return;
        }
        put(sea, sel, p[0], p[1], vertical);
        badAt = 0;
        sel = unplaced(sea);
    }

    /** Shoots a cell not shot before; true when a deck was there. A sunk ship has the water round it marked. */
    private boolean fire(Sea sea, int i) {
        sea.shot[i] = true;
        int s = sea.ship[i] - 1;
        if (s < 0) {
            boom(0);
            return false;
        }
        if (--sea.left[s] > 0) {
            boom(1);
            return true;
        }
        boom(2);
        List<Integer> cells = new ArrayList<>();
        for (int c = 0; c < N * N; c++) if (sea.ship[c] == s + 1) cells.add(c);
        sink(sea, cells);
        return true;
    }

    private static void sink(Sea sea, List<Integer> cells) {
        sea.lost++;
        for (int c : cells) {
            sea.down[c] = true;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int x = c % N + dx, y = c / N + dy;
                    if (x >= 0 && x < N && y >= 0 && y < N) sea.shot[y * N + x] = true;
                }
            }
        }
    }

    /** The sound of a miss (0), a hit (1) or a ship going down (2), while the game is on screen. */
    private void boom(int result) {
        if (!visible()) return;
        if (result == 0) Phone.sound(SoundEvents.GENERIC_SPLASH, 1.4f, 0.25f);
        else Phone.sound(SoundEvents.GENERIC_EXPLODE.value(), result == 1 ? 1.8f : 1.1f, result == 1 ? 0.2f : 0.35f);
    }

    private boolean visible() {
        Phone p = Phone.INSTANCE;
        return p.isOut() && !p.locked() && p.app() == this;
    }

    // ---- the phone's turn ----

    /** The phone's shot: finishes off a ship it has hit, along its line once the line is known. */
    private int aim() {
        List<Integer> hits = new ArrayList<>();
        for (int i = 0; i < N * N; i++) {
            if (mine.shot[i] && mine.ship[i] != 0 && !mine.down[i]) hits.add(i);
        }
        List<Integer> picks = new ArrayList<>();
        if (!hits.isEmpty()) {
            boolean across = hits.size() > 1 && hits.get(0) / N == hits.get(1) / N;
            boolean down = hits.size() > 1 && !across;
            for (int h : hits) {
                if (!down) {
                    if (h % N > 0) add(picks, h - 1);
                    if (h % N < N - 1) add(picks, h + 1);
                }
                if (!across) {
                    if (h >= N) add(picks, h - N);
                    if (h < N * N - N) add(picks, h + N);
                }
            }
        }
        if (picks.isEmpty()) for (int i = 0; i < N * N; i++) add(picks, i);
        return picks.get(random.nextInt(picks.size()));
    }

    private void add(List<Integer> picks, int i) {
        if (!mine.shot[i]) picks.add(i);
    }

    private void end(boolean victory) {
        over = true;
        won = victory;
        if (victory) record = record(best() + 1, false); // the record counts the wins
        fanfare(victory);
    }

    private static void fanfare(boolean victory) {
        Phone.sound(victory ? SoundEvents.PLAYER_LEVELUP : SoundEvents.NOTE_BLOCK_BASS.value(), victory ? 1.2f : 0.7f, 0.6f);
    }

    @Override
    public void backgroundTick() {
        super.backgroundTick();
        long now = System.currentTimeMillis();
        if (caller != null && (now - calledAt > CARD_MS || Messenger.blocked(caller))) caller = null;
        if (opponent != null && !gone) link(now);
        if (state != State.SOLO || caller != null || !playing() || over || myTurn) return;
        if (++wait < 14) return; // it takes aim
        wait = 0;
        boolean hit = fire(mine, aim());
        if (mine.sunk()) end(false);
        else if (!hit) myTurn = true;
    }

    // ---- the game for two ----

    /** Keeps the line to the other player: repeats what may be lost and ends what has gone quiet. */
    private void link(long now) {
        if (Messenger.blocked(opponent)) {
            send(msg("leave"));
            if (state == State.INVITING) refused("uphone.battle.declined");
            else if (state == State.OVER) gone = true;
            else interrupted("uphone.battle.they_left");
            return;
        }
        if (state == State.INVITING) {
            if (now - askedAt > ASK_MS) {
                send(msg("leave"));
                refused("uphone.battle.no_answer");
            } else if (now - sentAt >= BEAT_MS) {
                send(msg("invite"));
            }
            return;
        }
        boolean quiet = now - heardAt > (Messenger.online(opponent) ? SILENCE_MS : OFFLINE_MS);
        if (state == State.OVER) {
            if (quiet || now - endedAt > REMATCH_MS) {
                send(msg("leave"));
                gone = true;
                return;
            }
        } else if (quiet) {
            send(msg("leave"));
            interrupted("uphone.battle.lost_link");
            return;
        }
        if (now - sentAt < BEAT_MS) return;
        if (state == State.PLAY && pending >= 0) {
            send(shot());
            return;
        }
        if (state == State.OVER && resigned) send(msg("resign"));
        send(status());
    }

    private static JsonObject frame(String to, String id, String op) {
        JsonObject o = Relay.json("game");
        o.addProperty("to", to);
        o.addProperty("id", id);
        o.addProperty("op", op);
        return o;
    }

    private JsonObject msg(String op) {
        JsonObject o = frame(opponent, gameId, op);
        o.addProperty("r", round);
        return o;
    }

    private JsonObject status() {
        JsonObject o = msg("state");
        if (ready) o.addProperty("ready", true);
        if (again) o.addProperty("again", true);
        return o;
    }

    private JsonObject shot() {
        JsonObject o = msg("shot");
        o.addProperty("n", myShots);
        o.addProperty("cell", pending);
        return o;
    }

    private void send(JsonObject o) {
        sentAt = System.currentTimeMillis();
        Relay.send(o);
    }

    private void invite(String nick) {
        opponent = nick;
        gameId = UUID.randomUUID().toString();
        inviter = true;
        gone = false;
        state = State.INVITING;
        notice = "";
        askedAt = System.currentTimeMillis();
        send(msg("invite"));
    }

    /** The invitation came to nothing. */
    private void refused(String why) {
        opponent = null;
        state = State.LOBBY;
        notice = tr(why);
        noticeAt = System.currentTimeMillis();
    }

    private void accept() {
        if (opponent != null && !gone) send(msg("leave")); // the rematch still on offer
        opponent = caller;
        gameId = callerId;
        caller = null;
        inviter = false;
        gone = false;
        round = 0;
        deal();
        heardAt = System.currentTimeMillis();
        send(msg("accept"));
    }

    private void decline() {
        declinedId = callerId;
        Relay.send(frame(caller, callerId, "decline"));
        caller = null;
    }

    /** New fleets, both still to say they are ready. */
    private void deal() {
        if (editing) { // a game against the phone was being arranged: it is left as it was
            if (before != null) mine = before;
            before = null;
            editing = false;
        }
        ours = new Sea();
        sel = 0;
        vertical = false;
        badAt = 0;
        foe = new Sea();
        ready = theirReady = again = theirAgain = resigned = false;
        duelWon = duelBroken = duelRecord = false;
        myShots = theirShots = 0;
        pending = -1;
        answer = null;
        sureAt = 0;
        endLine = "";
        state = State.ARRANGE;
    }

    private void nextRound() {
        round++;
        deal();
        send(status());
        if (!visible()) alert("uphone.battle.arrange");
    }

    /** Both are ready: the one who invited shoots first, and they take turns at that from game to game. */
    private void start() {
        if (state != State.ARRANGE || !ready || !theirReady) return;
        state = State.PLAY;
        myMove = inviter == (round % 2 == 0);
        if (myMove && !visible()) alert("uphone.game.your_turn");
    }

    private void alert(String key) {
        if (Messenger.muted(opponent)) return;
        Banner.notify(this, title(), tr(key));
        Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.6f);
    }

    private void finish(boolean victory, String line) {
        state = State.OVER;
        duelWon = victory;
        endLine = line;
        endedAt = System.currentTimeMillis();
        pending = -1;
        duelRecord = victory && record(best() + 1, false);
        fanfare(victory);
        if (!visible()) alert(victory ? "uphone.game.won" : "uphone.game.lost");
    }

    /** The game cannot go on: nobody wins it. */
    private void interrupted(String line) {
        if (!visible()) alert("uphone.battle.broken");
        state = State.OVER;
        gone = true;
        duelBroken = true;
        endLine = line;
        pending = -1;
    }

    private void leaveDuel() {
        if (opponent != null && !gone) send(msg("leave"));
        opponent = null;
        state = State.MENU;
    }

    private void invited(String from, String id) {
        if (id.equals(declinedId)) { // the reply was lost
            Relay.send(frame(from, id, "decline"));
            return;
        }
        long now = System.currentTimeMillis();
        if (caller != null && id.equals(callerId)) {
            calledAt = now;
            return;
        }
        if (opponent != null && !gone && from.equalsIgnoreCase(opponent)) {
            if (id.equals(gameId)) return;
            if (state == State.INVITING) {
                // Both asked each other at once: the name that sorts first goes on asking, the other answers.
                if (Messenger.me().compareToIgnoreCase(from) < 0) return;
                opponent = null;
                state = State.LOBBY;
            } else if (state != State.OVER) {
                interrupted("uphone.battle.they_left"); // their phone has forgotten the old game
            }
        }
        boolean busy = opponent != null && !gone && state != State.OVER;
        if (busy || caller != null && !from.equalsIgnoreCase(caller)) {
            Relay.send(frame(from, id, "busy"));
            return;
        }
        boolean again = from.equalsIgnoreCase(caller) && now - calledAt < 15_000; // one chime, however often asked
        caller = from;
        callerId = id;
        calledAt = now;
        if (again || Messenger.muted(from)) return;
        Banner.notify(this, title(), tr("uphone.battle.invites", PhoneConfig.nameOf(from)));
        Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.6f);
    }

    /** A "game" frame from the relay, whether the app is on screen or not. */
    private void handle(JsonObject m) {
        String from = str(m, "from"), id = str(m, "id"), op = str(m, "op");
        if (from.isEmpty() || id.isEmpty() || Messenger.blocked(from)) return;
        if (id.startsWith("chess-") || id.startsWith("ttt-")) return; // another game's: not even answered
        if (op.equals("invite")) {
            invited(from, id);
            return;
        }
        if (caller != null && id.equals(callerId) && from.equalsIgnoreCase(caller)) {
            if (op.equals("leave")) caller = null;
            return;
        }
        if (opponent == null || gone || !id.equals(gameId) || !from.equalsIgnoreCase(opponent)) {
            // A game this phone no longer has (given up, or Minecraft was restarted): the other side is told.
            if (op.equals("accept") || op.equals("state") || op.equals("shot")) Relay.send(frame(from, id, "leave"));
            return;
        }
        if (op.equals("unavailable")) { // during a game the silence tells; a line may drop for a moment
            if (state == State.INVITING) refused("uphone.battle.unavailable");
            return;
        }
        heardAt = System.currentTimeMillis();
        if (state == State.INVITING) {
            switch (op) {
                case "decline" -> refused("uphone.battle.declined");
                case "leave" -> refused("uphone.battle.declined");
                case "busy" -> refused("uphone.battle.busy");
                case "accept", "state" -> { // "state" when the acceptance itself was lost
                    round = 0;
                    deal();
                    if (!visible()) alert("uphone.battle.arrange");
                }
                default -> {
                }
            }
            if (state != State.ARRANGE) return;
        }
        int r = num(m, "r");
        switch (op) {
            case "leave" -> {
                if (state == State.OVER) gone = true;
                else interrupted("uphone.battle.they_left");
            }
            case "state" -> onState(m, r);
            case "shot" -> {
                if (r == round) onShot(num(m, "n"), num(m, "cell"));
            }
            case "result" -> {
                if (r == round) onResult(m);
            }
            case "resign" -> {
                if (r == round && (state == State.ARRANGE || state == State.PLAY)) finish(true, "uphone.battle.they_resigned");
            }
            default -> {
            }
        }
    }

    private void onState(JsonObject m, int r) {
        if (state == State.OVER) {
            if (again && r == round + 1) {
                nextRound();
            } else if (r == round && flag(m, "again")) {
                boolean news = !theirAgain;
                theirAgain = true;
                if (again) nextRound();
                else if (news && !visible()) alert("uphone.battle.wants_rematch");
            }
        } else if (state == State.ARRANGE && r == round && flag(m, "ready")) {
            theirReady = true;
            start();
        }
    }

    private void onShot(int n, int cell) {
        if (state == State.ARRANGE && ready) { // they would not shoot before they were ready
            theirReady = true;
            start();
        }
        if ((state == State.PLAY || state == State.OVER) && n == theirShots && answer != null) {
            send(answer); // the same shot again: the answer was lost
            return;
        }
        if (state != State.PLAY || myMove || n != theirShots + 1 || cell < 0 || cell >= N * N || ours.shot[cell]) return;
        theirShots = n;
        boolean hit = fire(ours, cell);
        answer = msg("result");
        answer.addProperty("n", n);
        answer.addProperty("cell", cell);
        answer.addProperty("res", !hit ? 0 : ours.down[cell] ? 2 : 1);
        if (hit && ours.down[cell]) {
            JsonArray ship = new JsonArray();
            for (int c = 0; c < N * N; c++) if (ours.ship[c] == ours.ship[cell]) ship.add(c);
            answer.add("ship", ship);
        }
        send(answer);
        if (ours.sunk()) {
            finish(false, "");
        } else if (!hit) {
            myMove = true;
            if (!visible()) alert("uphone.game.your_turn");
        }
    }

    /** What our shot did. Only the answer to the shot waited for counts. */
    private void onResult(JsonObject m) {
        int cell = num(m, "cell"), res = num(m, "res");
        if (state != State.PLAY || pending < 0 || num(m, "n") != myShots || cell != pending || res < 0 || res > 2) return;
        List<Integer> ship = new ArrayList<>();
        JsonElement cells = m.get("ship");
        if (cells != null && cells.isJsonArray()) for (JsonElement c : cells.getAsJsonArray()) ship.add(c.getAsInt());
        if (res == 2 && !wholeShip(ship, cell)) {
            send(msg("leave"));
            interrupted("uphone.battle.lost_link");
            return;
        }
        pending = -1;
        foe.shot[cell] = true;
        if (res > 0) foe.ship[cell] = 1;
        if (res == 2) sink(foe, ship);
        boom(res);
        if (res == 0) myMove = false;
        else if (foe.sunk()) finish(true, "");
    }

    /** A sunk ship as the other phone tells it: a straight line with this shot in it, the rest of it hit before. */
    private boolean wholeShip(List<Integer> ship, int cell) {
        if (ship.isEmpty() || ship.size() > FLEET[0] || !ship.contains(cell)) return false;
        Collections.sort(ship);
        int first = ship.get(0), step = ship.size() > 1 ? ship.get(1) - first : 1;
        if (step != 1 && step != N) return false;
        for (int k = 0; k < ship.size(); k++) {
            int c = ship.get(k);
            if (c < 0 || c >= N * N || c != first + k * step || step == 1 && c / N != first / N) return false;
            if (c != cell && (foe.ship[c] == 0 || foe.down[c])) return false;
        }
        return true;
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    private static int num(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber() ? -1 : e.getAsInt();
    }

    private static boolean flag(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e != null && e.isJsonPrimitive() && e.getAsBoolean();
    }

    private List<String> people() {
        return Messenger.onlineNames().stream().filter(n -> !n.equalsIgnoreCase(Messenger.me()) && !Messenger.blocked(n)).toList();
    }

    // ---- layout: worked out from Phone.W every time, which changes with the screen ----

    private static float cell() {
        return Ui.broad() ? 26 : 17;
    }

    private static float foeX() {
        return Ui.broad() ? Phone.W / 2f + 15 : (Phone.W - N * cell()) / 2f;
    }

    private static float foeY() {
        return Ui.broad() ? 96 : 74;
    }

    private static float ownCell() {
        return Ui.broad() ? cell() : 9;
    }

    private static float ownX() {
        return Ui.broad() ? Phone.W / 2f - 15 - N * cell() : (Phone.W - Phone.COL) / 2f + 12;
    }

    private static float ownY() {
        return Ui.broad() ? foeY() : foeY() + N * cell() + 22;
    }

    /** The i-th of {@code count} game buttons: stacked beside the small sea, or in a row under the big ones. */
    private static float[] button(int i, int count) {
        return Ui.broad() ? new float[]{Phone.W / 2f - (count * 108 - 8) / 2f + i * 108, 374, 100, 24}
                : new float[]{ownX() + 102, ownY() + 20 + i * 28, 78, 24};
    }

    /** A button in the middle of the screen. */
    private static float[] middle(float y) {
        return new float[]{Phone.W / 2f - 80, y, 160, 32};
    }

    private static boolean on(double mx, double my, float[] b) {
        return Draw.inside(mx, my, b[0], b[1], b[2], b[3]);
    }

    /** The cell of the sea shot at under the cursor, or -1. */
    private static int cellAt(double mx, double my) {
        float c = cell(), x = foeX(), y = foeY();
        if (!Draw.inside(mx, my, x, y, N * c, N * c)) return -1;
        return Math.min(N - 1, (int) ((my - y) / c)) * N + Math.min(N - 1, (int) ((mx - x) / c));
    }

    // The sea being arranged is the one big sea; beside it (or under it) are the ships still to put and the buttons.

    private static float editX() {
        return Ui.broad() ? ownX() : (Phone.W - N * cell()) / 2f;
    }

    private static int editAt(double mx, double my) {
        float c = cell(), x = editX(), y = foeY();
        if (!Draw.inside(mx, my, x, y, N * c, N * c)) return -1;
        return Math.min(N - 1, (int) ((my - y) / c)) * N + Math.min(N - 1, (int) ((mx - x) / c));
    }

    private static float deck() {
        return Ui.broad() ? 18 : 12;
    }

    /** The ship's mark among those to put: laid out in rows, so that a tap can find it again. */
    private static float[] chip(int s) {
        float u = deck(), gap = 6;
        float x0 = Ui.broad() ? Phone.W / 2f + 15 : Phone.W / 2f - 92, room = Ui.broad() ? N * cell() : 184;
        float x = x0, y = Ui.broad() ? foeY() : foeY() + N * cell() + 10;
        for (int k = 0; k < s; k++) {
            float w = FLEET[k] * u;
            if (x + w > x0 + room) {
                x = x0;
                y += u + 10;
            }
            x += w + gap;
        }
        float w = FLEET[s] * u;
        if (x + w > x0 + room) {
            x = x0;
            y += u + 10;
        }
        return new float[]{x, y, w, u + 6};
    }

    /** The i-th button of the arranging screen. */
    private static float[] editButton(int i, int count) {
        if (Ui.broad()) return new float[]{Phone.W / 2f - (count * 96 - 6) / 2f + i * 96, 374, 90, 24};
        return new float[]{Phone.W / 2f - 92 + i % 2 * 96, foeY() + N * cell() + 56 + i / 2 * 28, 88, 24};
    }

    private static float listWidth() {
        return Math.min(Phone.W, 300);
    }

    // ---- touch ----

    @Override
    public boolean click(double mx, double my) {
        if (caller != null) {
            if (on(mx, my, middle(250))) accept();
            else if (on(mx, my, middle(292))) decline();
            else return true;
            phone.click();
            return true;
        }
        switch (state) {
            case MENU -> clickMenu(mx, my);
            case SOLO -> clickSolo(mx, my);
            case LOBBY -> clickLobby(mx, my);
            case INVITING -> {
                if (on(mx, my, middle(250))) {
                    send(msg("leave"));
                    opponent = null;
                    state = State.LOBBY;
                    phone.click();
                }
            }
            case ARRANGE -> clickArrange(mx, my);
            case PLAY -> clickPlay(mx, my);
            case OVER -> clickOver(mx, my);
        }
        return true;
    }

    private void clickMenu(double mx, double my) {
        if (on(mx, my, middle(150))) {
            state = State.SOLO;
        } else if (on(mx, my, middle(192))) {
            state = State.LOBBY;
            notice = "";
            scroll = 0;
        } else {
            return;
        }
        phone.click();
    }

    private void clickSolo(double mx, double my) {
        if (over) {
            if (onAgain(mx, my)) {
                restart();
                phone.click();
            }
            return;
        }
        if (editing) {
            clickEditor(mx, my, mine, false);
            return;
        }
        if (!started && on(mx, my, button(0, 2))) {
            before = copy(mine);
            mine = new Sea();
            sel = 0;
            vertical = false;
            editing = true;
            phone.click();
            return;
        }
        if (!started && on(mx, my, button(1, 2))) {
            mine = fleet();
            phone.click();
            return;
        }
        int i = cellAt(mx, my);
        if (!myTurn || i < 0 || theirs.shot[i]) return;
        started = true;
        boolean hit = fire(theirs, i);
        if (theirs.sunk()) end(true);
        else if (!hit) {
            myTurn = false;
            wait = 0;
        }
    }

    private void clickLobby(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            state = State.MENU;
            phone.click();
            return;
        }
        if (!Relay.games() || my < LIST_Y || my >= Phone.H - 14) return;
        float w = listWidth(), x = (Phone.W - w) / 2f;
        List<String> list = people();
        int i = (int) Math.floor((my - LIST_Y + scroll) / ROW);
        if (mx < x || mx >= x + w || i < 0 || i >= list.size()) return;
        invite(list.get(i));
        phone.click();
    }

    private void clickArrange(double mx, double my) {
        if (!ready) {
            clickEditor(mx, my, ours, true);
        } else if (on(mx, my, button(2, 3))) {
            leaveDuel();
            phone.click();
        }
    }

    /** The arranging screen: the sea, the ships in a row, and rotate, random, clear and ready (done, in the game against the phone). */
    private void clickEditor(double mx, double my, Sea sea, boolean duel) {
        int count = duel ? 5 : 4;
        boolean full = unplaced(sea) < 0;
        if (on(mx, my, editButton(0, count))) {
            vertical = !vertical;
        } else if (on(mx, my, editButton(1, count))) {
            Sea all = fleet();
            System.arraycopy(all.ship, 0, sea.ship, 0, N * N);
            System.arraycopy(all.left, 0, sea.left, 0, FLEET.length);
            sel = -1;
            badAt = 0;
        } else if (on(mx, my, editButton(2, count))) {
            Arrays.fill(sea.ship, 0);
            Arrays.fill(sea.left, 0);
            sel = 0;
            badAt = 0;
        } else if (on(mx, my, editButton(3, count))) {
            if (!full) {
                badAt = -System.currentTimeMillis(); // "not all stand yet", told apart from "no room" by the sign
                return;
            }
            if (duel) {
                ready = true;
                send(status());
                start();
            } else {
                editing = false;
                before = null;
            }
        } else if (duel && on(mx, my, editButton(4, count))) {
            leaveDuel();
        } else {
            int i = editAt(mx, my);
            if (i >= 0) {
                tapSea(sea, i);
            } else {
                for (int s = 0; s < FLEET.length; s++) {
                    if (!on(mx, my, chip(s))) continue;
                    if (placed(sea, s)) {
                        vertical = upright(sea, s);
                        lift(sea, s);
                    }
                    sel = s;
                    phone.click();
                    return;
                }
                return;
            }
        }
        phone.click();
    }

    private void clickPlay(double mx, double my) {
        if (on(mx, my, button(0, 1))) {
            long now = System.currentTimeMillis();
            if (now - sureAt < SURE_MS) { // asked twice, so that a stray tap gives nothing up
                send(msg("resign"));
                finish(false, "uphone.battle.you_resigned");
                resigned = true;
            } else {
                sureAt = now;
            }
            phone.click();
            return;
        }
        int i = cellAt(mx, my);
        if (!myMove || pending >= 0 || i < 0 || foe.shot[i]) return;
        pending = i;
        myShots++;
        send(shot());
    }

    private void clickOver(double mx, double my) {
        if (!gone && !again && on(mx, my, middle(250))) {
            again = true;
            if (theirAgain) nextRound();
            else send(status());
        } else if (on(mx, my, middle(292))) {
            leaveDuel();
        } else {
            return;
        }
        phone.click();
    }

    @Override
    public boolean back() {
        if (caller != null) return false;
        if (state == State.SOLO && editing) { // the sea is left as it was
            mine = before;
            before = null;
            editing = false;
            return true;
        }
        if (state == State.SOLO || state == State.LOBBY) {
            state = State.MENU;
            return true;
        }
        if (state == State.OVER) {
            leaveDuel();
            return true;
        }
        return false; // a game goes on while the phone does other things
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (caller == null && (editing || state == State.ARRANGE && !ready)) { // the wheel turns the ship in hand
            vertical = !vertical;
            return true;
        }
        if (state != State.LOBBY) return false;
        float max = Math.max(0, people().size() * ROW - (Phone.H - 14 - LIST_Y));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        return true;
    }

    // ---- drawing ----

    @Override
    public int background() {
        return SEA;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        boolean card = caller != null;
        double x = card ? -1 : mx, y = card ? -1 : my; // nothing under the invitation lights up
        switch (state) {
            case MENU -> renderMenu(g, x, y);
            case SOLO -> renderSolo(g, x, y);
            case LOBBY -> renderLobby(g, x, y);
            case INVITING -> renderInviting(g, x, y);
            case ARRANGE, PLAY -> renderDuel(g, x, y);
            case OVER -> {
                renderDuel(g, -1, -1);
                renderEnd(g, x, y);
            }
        }
        if (card) renderCard(g, mx, my);
    }

    private static void blue(GuiGraphicsExtractor g, double mx, double my, float[] b, String label) {
        GameLook.button(g, b, label, GameLook.Kind.STEEL, false, on(mx, my, b));
    }

    private static void green(GuiGraphicsExtractor g, double mx, double my, float[] b, String label) {
        GameLook.button(g, b, label, GameLook.Kind.STEEL, true, on(mx, my, b));
    }

    private static void draw(GuiGraphicsExtractor g, float[] b, int fill, String label, int ink) {
        Draw.roundRect(g, b[0], b[1], b[2], b[3], b[3] / 2, fill);
        Draw.centered(g, Draw.fit(label, b[2] - 4), b[0] + b[2] / 2, b[1] + b[3] / 2 - 4, ink);
    }

    private void renderMenu(GuiGraphicsExtractor g, double mx, double my) {
        float cx = Phone.W / 2f;
        Draw.centered(g, title(), cx, 40, 2, 0xFFFFFFFF);
        seaArt(g, cx, 62);
        green(g, mx, my, middle(150), tr("uphone.battle.solo"));
        blue(g, mx, my, middle(192), tr("uphone.battle.player"));
        if (Relay.status() == Relay.Status.ONLINE && Relay.games()) {
            Draw.centered(g, Draw.fit(tr("uphone.battle.online", people().size()), Phone.W - 12), cx, 234, SOFT);
        } else if (Relay.status() == Relay.Status.ONLINE) {
            Draw.centered(g, Draw.fit(tr("uphone.battle.old_server"), Phone.W - 12), cx, 234, ORANGE);
        }
        if (best() > 0) Draw.centered(g, tr("uphone.game.wins", best()), cx, 262, GOLD);
    }

    /** A patch of sea: a ship, a hit with a flame, a miss with a ring, as on the box of the game. */
    private static void seaArt(GuiGraphicsExtractor g, float cx, float top) {
        float c = 14;
        int cols = 9, rows = 5;
        float x0 = cx - cols * c / 2;
        Draw.roundRect(g, x0 - 3, top - 3, cols * c + 6, rows * c + 6, 5, 0xFF2A5278);
        for (int r = 0; r < rows; r++) {
            for (int k = 0; k < cols; k++) Draw.rect(g, x0 + k * c + 0.5f, top + r * c + 0.5f, c - 1, c - 1, (r + k) % 2 == 0 ? 0xFF153B5E : 0xFF18446A);
        }
        // A ship of three along the second row, a small one up and down on the right.
        for (int k = 1; k <= 3; k++) Draw.roundRect(g, x0 + k * c + 1, top + c + 2, c - 2, c - 4, 3, 0xFFB7C4D6);
        Draw.roundRect(g, x0 + 2 * c + 3, top + c + 5, c - 6, c - 10, 2, 0xFF6B7C93);
        for (int k = 0; k < 2; k++) Draw.roundRect(g, x0 + 7 * c + 2, top + (2 + k) * c + 1, c - 4, c - 2, 3, 0xFFB7C4D6);
        // The hit: a red cell with a flame. The misses: rings.
        Draw.roundRect(g, x0 + 7 * c + 1, top + 2 * c + 1, c - 2, c - 2, 3, 0xCCE5483E);
        Draw.circle(g, x0 + 7.5f * c, top + 2.5f * c + 1, 3.2f, 0xFFFFB02E);
        Draw.circle(g, x0 + 7.5f * c, top + 2.5f * c + 2, 1.8f, 0xFFFFF2B0);
        for (int[] m : new int[][]{{5, 3}, {2, 4}, {4, 0}}) {
            float mx = x0 + (m[0] + 0.5f) * c, my = top + (m[1] + 0.5f) * c;
            Draw.circle(g, mx, my, 3.6f, 0xFFDCE8F5);
            Draw.circle(g, mx, my, 2.2f, 0xFF153B5E);
        }
    }

    private void renderLobby(GuiGraphicsExtractor g, double mx, double my) {
        float w = listWidth(), x = (Phone.W - w) / 2f, cx = Phone.W / 2f;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, 0xFF6CB4FF);
        boolean fresh = System.currentTimeMillis() - noticeAt < NOTICE_MS && !notice.isEmpty();
        Draw.centered(g, Draw.fit(fresh ? notice : tr("uphone.battle.pick"), Phone.W - 16), cx, LIST_Y - 14, fresh ? ORANGE : SOFT);
        String trouble = Relay.status() != Relay.Status.ONLINE ? "uphone.settings.offline"
                : !Relay.games() ? "uphone.battle.old_server" : null;
        List<String> list = trouble == null ? people() : List.of();
        if (trouble != null || list.isEmpty()) {
            String text = tr(trouble != null ? trouble : "uphone.call.empty");
            Draw.centered(g, text, cx, 200, Draw.shrink(text, 1, Phone.W - 12), SOFT);
            return;
        }
        scroll = Math.min(scroll, Math.max(0, list.size() * ROW - (Phone.H - 14 - LIST_Y)));
        Draw.clip(g, 0, (int) LIST_Y, Phone.W, Phone.H - 14);
        String ask = tr("uphone.battle.invite");
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            String nick = list.get(i);
            int bg = Draw.inside(mx, my, x, y, w, ROW) && my >= LIST_Y ? HOVER : SEA;
            if (bg != SEA) Draw.rect(g, x, y, w, ROW, bg);
            Avatar.player(g, nick, x + 14, y + 5, 28, bg);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), w - 62 - Draw.font().width(ask)), x + 50, y + 15, 0xFFFFFFFF);
            Draw.right(g, ask, x + w - 10, y + 15, GREEN);
            Draw.rect(g, x + 50, y + ROW - 0.5f, w - 50, 0.5f, 0x33FFFFFF);
        }
        g.disableScissor();
    }

    private void renderInviting(GuiGraphicsExtractor g, double mx, double my) {
        float cx = Phone.W / 2f;
        Draw.centered(g, title(), cx, 40, 2, 0xFFFFFFFF);
        Avatar.player(g, opponent, cx - 36, 100, 72, SEA);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(opponent), Phone.W - 16), cx, 184, 0xFFFFFFFF);
        Draw.centered(g, tr("uphone.battle.asking"), cx, 200, SOFT);
        blue(g, mx, my, middle(250), tr("uphone.battle.cancel"));
    }

    private void renderCard(GuiGraphicsExtractor g, double mx, double my) {
        float cx = Phone.W / 2f;
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xF0101018);
        Draw.centered(g, title(), cx, 40, 2, 0xFFFFFFFF);
        Avatar.player(g, caller, cx - 36, 100, 72, 0xFF101018);
        String line = tr("uphone.battle.invites", PhoneConfig.nameOf(caller));
        Draw.centered(g, Draw.fit(line, Phone.W - 12), cx, 190, 0xFFFFFFFF);
        green(g, mx, my, middle(250), tr("uphone.battle.accept"));
        blue(g, mx, my, middle(292), tr("uphone.battle.decline"));
    }

    /** The title, whose move it is, and both seas; the cell under the cursor lights up when a shot may be made. */
    private void boards(GuiGraphicsExtractor g, double mx, double my, Sea target, Sea own, String line, int color, boolean aim) {
        Draw.centered(g, title(), Phone.W / 2f, 40, 2, 0xFFFFFFFF);
        Draw.centered(g, Draw.fit(line, Phone.W - 8), Phone.W / 2f, 60, color);
        float c = cell();
        grid(g, target, foeX(), foeY(), c, false);
        int i = aim ? cellAt(mx, my) : -1;
        if (i >= 0) Draw.rect(g, foeX() + i % N * c, foeY() + i / N * c, c, c, 0x33FFFFFF);
        grid(g, own, ownX(), ownY(), ownCell(), true);
    }

    /** Over the big seas of a wide screen: a line above each. */
    private void captions(GuiGraphicsExtractor g, String own, int ownColor, String target) {
        float half = N * cell() / 2;
        Draw.centered(g, Draw.fit(own, 2 * half), ownX() + half, foeY() - 14, ownColor);
        Draw.centered(g, Draw.fit(target, 2 * half), foeX() + half, foeY() - 14, 0xFFFFFFFF);
    }

    private void renderSolo(GuiGraphicsExtractor g, double mx, double my) {
        if (editing) {
            editor(g, mx, my, mine, false);
            return;
        }
        boards(g, mx, my, theirs, mine,
                tr(!started && !Ui.broad() ? "uphone.game.fire" : myTurn ? "uphone.game.your_turn" : "uphone.game.their_turn"),
                myTurn ? GREEN : ORANGE, myTurn && !over);
        String left = tr("uphone.game.ships_left", FLEET.length - theirs.lost);
        if (Ui.broad()) {
            captions(g, best() > 0 ? tr("uphone.game.wins", best()) : tr("uphone.battle.mine"), best() > 0 ? GOLD : SOFT, left);
        } else {
            float x = button(0, 1)[0];
            Draw.text(g, left, x, ownY() + 2, 0xFFFFFFFF);
            if (best() > 0) Draw.text(g, tr("uphone.game.wins", best()), x, ownY() + 82, GOLD);
        }
        if (!started) {
            blue(g, mx, my, button(0, 2), tr("uphone.battle.place"));
            blue(g, mx, my, button(1, 2), tr("uphone.game.shuffle"));
        }
        if (over) over(g, mx, my, tr(won ? "uphone.game.won" : "uphone.game.lost"), String.valueOf(best()), record, won, null);
    }

    private void renderDuel(GuiGraphicsExtractor g, double mx, double my) {
        boolean arrange = state == State.ARRANGE;
        if (arrange && !ready) {
            editor(g, mx, my, ours, true);
            return;
        }
        String line = arrange
                ? tr(ready ? "uphone.battle.waiting" : theirReady ? "uphone.battle.they_ready" : "uphone.battle.arrange")
                : tr(myMove ? "uphone.game.your_turn" : "uphone.battle.their_turn");
        boolean mineNow = arrange ? !ready : myMove;
        boolean aim = state == State.PLAY && myMove && pending < 0;
        boards(g, mx, my, foe, ours, line, mineNow ? GREEN : ORANGE, aim);
        if (pending >= 0) {
            float c = cell();
            Draw.rect(g, foeX() + pending % N * c, foeY() + pending / N * c, c, c, 0x66FFD23F);
        }
        String name = PhoneConfig.nameOf(opponent);
        String left = tr("uphone.game.ships_left", FLEET.length - foe.lost);
        if (Ui.broad()) {
            captions(g, tr("uphone.battle.mine"), SOFT, name + " · " + left);
        } else {
            Draw.centered(g, Draw.fit(tr("uphone.battle.vs", name), Phone.W - 8), Phone.W / 2f, ownY() - 15, SOFT);
            if (!arrange) Draw.text(g, left, button(0, 1)[0], ownY() + 2, 0xFFFFFFFF);
        }
        if (arrange) {
            blue(g, mx, my, button(2, 3), tr("uphone.battle.leave"));
        } else if (state == State.PLAY) {
            float[] b = button(0, 1);
            draw(g, b, on(mx, my, b) ? 0xFF9C2A30 : 0xFF7A1F24,
                    tr(System.currentTimeMillis() - sureAt < SURE_MS ? "uphone.battle.sure" : "uphone.battle.resign"), 0xFFFFFFFF);
        }
    }

    /** The sea to arrange, big; the ship in hand shows where it would stand, green where it may, red where it may not. */
    private void editor(GuiGraphicsExtractor g, double mx, double my, Sea sea, boolean duel) {
        long now = System.currentTimeMillis();
        boolean full = unplaced(sea) < 0;
        String line;
        int color = ORANGE;
        if (badAt > 0 && now - badAt < NOTICE_MS / 2) line = tr("uphone.battle.no_room");
        else if (badAt < 0 && now + badAt < NOTICE_MS / 2) line = tr("uphone.battle.not_all");
        else if (full) {
            line = tr(duel ? (theirReady ? "uphone.battle.they_ready" : "uphone.battle.all_set") : "uphone.battle.all_set");
            color = GREEN;
        } else {
            line = tr("uphone.battle.arrange_hint");
            color = SOFT;
        }
        Draw.centered(g, title(), Phone.W / 2f, 40, 2, 0xFFFFFFFF);
        Draw.centered(g, Draw.fit(line, Phone.W - 8), Phone.W / 2f, 60, color);
        float c = cell(), bx = editX(), by = foeY();
        grid(g, sea, bx, by, c, true);
        int i = editAt(mx, my);
        if (i >= 0 && sel >= 0 && sea.ship[i] == 0) {
            int[] p = spot(i);
            int ok = fits(sea, sel, p[0], p[1], vertical) ? 0x8855E89A : 0x88E05555;
            for (int k = 0; k < FLEET[sel]; k++) {
                Draw.rect(g, bx + (p[0] + (vertical ? 0 : k)) * c, by + (p[1] + (vertical ? k : 0)) * c, c, c, ok);
            }
        }
        float u = deck();
        for (int s = 0; s < FLEET.length; s++) {
            float[] b = chip(s);
            boolean hover = on(mx, my, b);
            int fill = s == sel ? GOLD : placed(sea, s) ? 0xFF3A4658 : hover ? 0xFFC9D4E3 : 0xFF9AA7B8;
            for (int k = 0; k < FLEET[s]; k++) Draw.rect(g, b[0] + k * u + 0.5f, b[1] + 3, u - 1, u - 1, fill);
        }
        int count = duel ? 5 : 4;
        blue(g, mx, my, editButton(0, count), tr(vertical ? "uphone.battle.vertical" : "uphone.battle.horizontal"));
        blue(g, mx, my, editButton(1, count), tr("uphone.game.shuffle"));
        blue(g, mx, my, editButton(2, count), tr("uphone.battle.clear"));
        float[] go = editButton(3, count);
        if (full) green(g, mx, my, go, tr(duel ? "uphone.battle.ready" : "uphone.battle.done"));
        else draw(g, go, 0xFF3A4658, tr(duel ? "uphone.battle.ready" : "uphone.battle.done"), SOFT);
        if (duel) blue(g, mx, my, editButton(4, count), tr("uphone.battle.leave"));
    }

    private void renderEnd(GuiGraphicsExtractor g, double mx, double my) {
        float cx = Phone.W / 2f;
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xE0101018);
        String title = tr(duelBroken ? "uphone.battle.broken" : duelWon ? "uphone.game.won" : "uphone.game.lost");
        Draw.centered(g, title, cx, 140, Draw.shrink(title, 2, Phone.W - 12), 0xFFFFFFFF);
        if (!endLine.isEmpty()) Draw.centered(g, Draw.fit(tr(endLine), Phone.W - 12), cx, 172, SOFT);
        Draw.centered(g, Draw.fit(tr("uphone.battle.vs", PhoneConfig.nameOf(opponent)), Phone.W - 12), cx, 188, SOFT);
        if (duelRecord) Draw.centered(g, tr("uphone.game.record"), cx, 208, 0xFF3DDC84);
        if (!gone && theirAgain && !again) Draw.centered(g, tr("uphone.battle.wants_rematch"), cx, 228, GOLD);
        if (!gone) {
            if (again) draw(g, middle(250), 0xFF3A4658, tr("uphone.battle.waiting"), SOFT);
            else green(g, mx, my, middle(250), tr("uphone.battle.rematch"));
        }
        blue(g, mx, my, middle(292), tr("uphone.battle.leave"));
    }

    private static void grid(GuiGraphicsExtractor g, Sea sea, float bx, float by, float cell, boolean own) {
        Draw.rect(g, bx - 1, by - 1, N * cell + 2, N * cell + 2, 0xFF4B7BB0);
        for (int i = 0; i < N * N; i++) {
            float x = bx + i % N * cell, y = by + i / N * cell, cx = x + cell / 2, cy = y + cell / 2;
            boolean ship = sea.ship[i] != 0, hit = sea.shot[i] && ship, sunk = sea.down[i];
            Draw.rect(g, x + 0.5f, y + 0.5f, cell - 1, cell - 1, sunk ? 0xFF7A1F24 : own && ship ? 0xFF9AA7B8 : 0xFF17395E);
            if (hit) {
                float r = cell * 0.3f;
                for (float k = -r; k <= r; k += 0.8f) {
                    Draw.rect(g, cx + k - 0.6f, cy + k - 0.6f, 1.3f, 1.3f, 0xFFFF6B5E);
                    Draw.rect(g, cx + k - 0.6f, cy - k - 0.6f, 1.3f, 1.3f, 0xFFFF6B5E);
                }
            } else if (sea.shot[i]) {
                Draw.circle(g, cx, cy, cell * 0.12f, 0xFFB7D6F5);
            }
        }
    }
}
