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

import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * A board game of two taking turns: against the phone, both sides on one phone, or against another player.
 * <p>
 * A game for two goes through the relay as "game" frames, as {@link BattleApp} does it; the id of the game starts with
 * the app's prefix, which keeps the games apart. A move is a "shot": its number in the game (modulo 100, which is all the
 * relay carries), the cell, and the rest of it as "ship". It is repeated until a "result" or a "state" with that number
 * comes back. Both phones keep the whole board and check every move that arrives. The game lives here, so it goes on
 * while the app or the phone is put away.
 */
abstract class DuelApp<B extends DuelBoard> extends GameApp {
    private static final float LIST_Y = 76, ROW = 38, BUTTON_Y = 394, INFO_Y = 381;
    /** How often a phone in a game speaks, and how long the other one may be quiet: online, and gone offline. */
    private static final long BEAT_MS = 5000, SILENCE_MS = 25_000, OFFLINE_MS = 10_000;
    /** How long an invitation waits, how long one lives without being repeated, and a rematch after a game. */
    private static final long ASK_MS = 30_000, CARD_MS = 15_000, REMATCH_MS = 180_000;
    private static final long NOTICE_MS = 5000, SURE_MS = 3000;
    private static final int THINK_TICKS = 12;
    private static final int BG = 0xFF14202B, HOVER = 0xFF233546, SOFT = 0xFF9FB6D1, GOLD = 0xFFFFD23F;
    private static final int GREEN = 0xFF7DE08A, ORANGE = 0xFFFFB04A;

    private enum State {MENU, SOLO, LOBBY, INVITING, PLAY, OVER}

    private final String prefix;
    private final Random random = new Random();
    private State state = State.MENU;

    // The games on this phone alone: against it, and both sides by hand. Null until first played.
    private B solo;
    private int wait;
    private boolean record;

    // The game against a player; {@code opponent} is null when there is none.
    private String opponent, gameId = "";
    private B duel;
    private int round, moves;
    private boolean inviter, again, theirAgain, resigned;
    /** The other side has left: nothing more is sent to it. */
    private boolean gone;
    private JsonObject unacked; // our last move, until they have it
    private int[] theirLast; // their last move, to know it when it comes again
    private long askedAt, heardAt, sentAt, endedAt, sureAt;
    private boolean duelRecord, duelBroken;
    private int duelResult; // the side that won, or DRAW
    private String endLine = "";

    // An invitation waiting for a reply; {@code caller} is null when there is none.
    private String caller, callerId = "", declinedId = "";
    private long calledAt;

    private String notice = "";
    private long noticeAt;
    private float scroll;

    DuelApp(String id, String prefix) {
        super(id);
        this.prefix = prefix;
        // Every game hears every "game" frame and takes its own by the prefix.
        Messenger.HANDLERS.merge("game", this::handle, Consumer::andThen);
    }

    // ---- what a game brings ----

    abstract B newBoard();

    /** A tap by the side to move: the whole move once it is chosen, else null. {@code flip} turns the board round. */
    abstract int[] pick(B board, boolean flip, double mx, double my);

    abstract void drawBoard(GuiGraphicsExtractor g, B board, boolean flip, double mx, double my, boolean canMove);

    /** Drops a half-chosen move: the board on screen is no longer the one it was chosen on. */
    void forget() {
    }

    /** Closes whatever stands open over the board; true when something did. */
    boolean cancel() {
        return false;
    }

    // ---- the game ----

    @Override
    public int badge() {
        return caller != null || state == State.PLAY && duel.turn() == side() && !visible()
                || state == State.OVER && theirAgain && !again ? 1 : 0;
    }

    private boolean visible() {
        Phone p = Phone.INSTANCE;
        return p.isOut() && !p.locked() && p.app() == this;
    }

    /** Our side in the game for two: the one who invited begins, and they take turns at that from game to game. */
    private int side() {
        return inviter == (round % 2 == 0) ? 0 : 1;
    }

    private void tock() {
        if (visible()) Phone.sound(SoundEvents.WOOD_PLACE, 1.3f, 0.5f);
    }

    private static void fanfare(boolean victory) {
        Phone.sound(victory ? SoundEvents.PLAYER_LEVELUP : SoundEvents.NOTE_BLOCK_BASS.value(), victory ? 1.2f : 0.7f, 0.6f);
    }

    private void localMove(B board, int[] move) {
        if (!board.play(move)) return;
        tock();
        sureAt = 0;
        wait = 0;
        int outcome = board.outcome();
        if (outcome < 0) return;
        if (state == State.SOLO && outcome == 0) record = record(best() + 1, false); // the record counts the wins
        fanfare(outcome == 0);
    }

    @Override
    public void backgroundTick() {
        super.backgroundTick();
        long now = System.currentTimeMillis();
        if (caller != null && (now - calledAt > CARD_MS || Messenger.blocked(caller))) caller = null;
        if (opponent != null && !gone) link(now);
        if (state != State.SOLO || caller != null || !playing() || solo.outcome() >= 0 || solo.turn() == 0) return;
        if (++wait < THINK_TICKS) return;
        localMove(solo, solo.think(random));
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
        if (unacked != null) {
            send(unacked);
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

    /** "accept" and "state" always carry "n": that is how they differ from those of an older UPhone's sea battle. */
    private JsonObject status() {
        JsonObject o = msg("state");
        o.addProperty("n", moves % 100);
        if (again) o.addProperty("again", true);
        return o;
    }

    private void send(JsonObject o) {
        sentAt = System.currentTimeMillis();
        Relay.send(o);
    }

    private void invite(String nick) {
        opponent = nick;
        gameId = prefix + UUID.randomUUID().toString().replace("-", ""); // the relay takes 40 characters
        inviter = true;
        gone = false;
        round = 0;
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
        JsonObject o = msg("accept");
        o.addProperty("n", 0);
        send(o);
    }

    private void decline() {
        declinedId = callerId;
        Relay.send(frame(caller, callerId, "decline"));
        caller = null;
    }

    /** A new board for two. */
    private void deal() {
        duel = newBoard();
        moves = 0;
        again = theirAgain = resigned = duelBroken = duelRecord = false;
        unacked = null;
        theirLast = null;
        sureAt = 0;
        endLine = "";
        state = State.PLAY;
        forget();
    }

    private void nextRound() {
        round++;
        deal();
        send(status());
        if (duel.turn() == side() && !visible()) alert("uphone.game.your_turn");
    }

    private void alert(String key) {
        if (Messenger.muted(opponent)) return;
        Banner.notify(this, title(), tr(key));
        Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.6f);
    }

    /** The game is over with a winner or a draw. Our last move, if unanswered, goes on being repeated. */
    private void finish(int result, String line) {
        state = State.OVER;
        duelResult = result;
        endLine = line;
        endedAt = System.currentTimeMillis();
        boolean victory = result == side();
        duelRecord = victory && record(best() + 1, false);
        forget();
        fanfare(victory);
        if (!visible()) alert(result == DuelBoard.DRAW ? "uphone.duel.draw" : victory ? "uphone.game.won" : "uphone.duel.lost");
    }

    /** The game cannot go on: nobody wins it. */
    private void interrupted(String line) {
        if (!visible()) alert("uphone.battle.broken");
        state = State.OVER;
        gone = true;
        duelBroken = true;
        endLine = line;
        unacked = null;
        forget();
    }

    private void leaveDuel() {
        if (opponent != null && !gone) {
            // What may still be lost goes first: after "leave" it is not repeated.
            if (unacked != null) send(unacked);
            if (resigned) send(msg("resign"));
            send(msg("leave"));
        }
        opponent = null;
        state = State.MENU;
        forget();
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
        boolean known = from.equalsIgnoreCase(caller) && now - calledAt < CARD_MS; // one chime, however often asked
        caller = from;
        callerId = id;
        calledAt = now;
        if (known || Messenger.muted(from)) return;
        Banner.notify(this, title(), tr("uphone.battle.invites", PhoneConfig.nameOf(from)));
        Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.6f);
    }

    /** A "game" frame from the relay, whether the app is on screen or not. */
    private void handle(JsonObject m) {
        String from = str(m, "from"), id = str(m, "id"), op = str(m, "op");
        if (from.isEmpty() || !id.startsWith(prefix) || Messenger.blocked(from)) return;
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
                case "decline", "leave" -> refused("uphone.battle.declined");
                case "busy" -> refused("uphone.battle.busy");
                case "accept", "state" -> { // "state" when the acceptance itself was lost
                    if (num(m, "n") < 0) { // an older UPhone took it for a sea battle
                        send(msg("leave"));
                        refused("uphone.duel.old_phone");
                        return;
                    }
                    deal();
                    if (!visible()) alert("uphone.game.your_turn");
                }
                default -> {
                }
            }
            if (state != State.PLAY) return;
        }
        int r = num(m, "r");
        // The rematch has begun on their side and the "state" that said so was lost.
        if (state == State.OVER && again && r == round + 1) nextRound();
        switch (op) {
            case "leave" -> {
                if (state == State.OVER) gone = true;
                else interrupted("uphone.battle.they_left");
            }
            case "state" -> {
                if (r == round) onState(m);
            }
            case "shot" -> {
                if (r == round) onMove(m);
            }
            case "result" -> {
                if (r == round && num(m, "n") == moves % 100) unacked = null;
            }
            case "resign" -> {
                if (r == round && state == State.PLAY) {
                    unacked = null;
                    finish(side(), "uphone.battle.they_resigned");
                }
            }
            default -> {
            }
        }
    }

    private void onState(JsonObject m) {
        if (num(m, "n") == moves % 100) unacked = null;
        if (state == State.OVER && flag(m, "again")) {
            boolean news = !theirAgain;
            theirAgain = true;
            if (again) nextRound();
            else if (news && !visible()) alert("uphone.battle.wants_rematch");
        }
    }

    private void onMove(JsonObject m) {
        int n = num(m, "n");
        int[] move = read(m);
        if (n == moves % 100 && theirLast != null && Arrays.equals(move, theirLast)) {
            send(received()); // the same move again: our answer was lost
            return;
        }
        if (state != State.PLAY || duel.turn() == side() || n != (moves + 1) % 100) return;
        if (!duel.play(move)) {
            send(msg("leave"));
            interrupted("uphone.duel.bad_move");
            return;
        }
        moves++;
        theirLast = move;
        unacked = null; // they have ours, or they could not have answered it
        send(received());
        tock();
        if (duel.outcome() >= 0) finish(duel.outcome(), duel.reason());
        else if (!visible()) alert("uphone.game.your_turn");
    }

    private JsonObject received() {
        JsonObject o = msg("result");
        o.addProperty("n", moves % 100);
        return o;
    }

    private void myMove(int[] move) {
        if (!duel.play(move)) return;
        moves++;
        theirLast = null;
        sureAt = 0;
        JsonObject o = msg("shot");
        o.addProperty("n", moves % 100);
        o.addProperty("cell", move[0]);
        if (move.length > 1) {
            JsonArray rest = new JsonArray();
            for (int i = 1; i < move.length; i++) rest.add(move[i]);
            o.add("ship", rest);
        }
        unacked = o;
        send(o);
        tock();
        if (duel.outcome() >= 0) finish(duel.outcome(), duel.reason());
    }

    /** The move a frame brings; whether it is one is for the board to say. */
    private static int[] read(JsonObject m) {
        JsonElement e = m.get("ship");
        JsonArray rest = e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
        int[] move = new int[1 + Math.min(4, rest.size())];
        move[0] = num(m, "cell");
        for (int i = 1; i < move.length; i++) {
            JsonElement x = rest.get(i - 1);
            move[i] = x.isJsonPrimitive() && x.getAsJsonPrimitive().isNumber() ? x.getAsInt() : -1;
        }
        return move;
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

    /** The i-th of {@code count} buttons in a row at the bottom. */
    private static float[] button(int i, int count) {
        float w = Math.min(110, (Phone.W - 8f * (count + 1)) / count);
        float x = Phone.W / 2f - (count * (w + 8) - 8) / 2;
        return new float[]{x + i * (w + 8), BUTTON_Y, w, 22};
    }

    /** A button in the middle of the screen. */
    private static float[] middle(float y) {
        return new float[]{Phone.W / 2f - 80, y, 160, 32};
    }

    private static boolean on(double mx, double my, float[] b) {
        return Draw.inside(mx, my, b[0], b[1], b[2], b[3]);
    }

    private static float listWidth() {
        return Math.min(Phone.W, 300);
    }

    // ---- touch ----

    /** The mouse moves with a piece (or a card) taken on the press. */
    void carryTo(double mx, double my) {
    }

    /** The mouse is let go: a piece carried is put down there. */
    void drop(double mx, double my) {
    }

    @Override
    public void drag(double mx, double my) {
        if (caller == null && (state == State.SOLO || state == State.PLAY)) carryTo(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        if (caller == null) drop(mx, my);
    }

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
            case SOLO -> clickLocal(solo, mx, my);
            case LOBBY -> clickLobby(mx, my);
            case INVITING -> {
                if (on(mx, my, middle(250))) {
                    send(msg("leave"));
                    opponent = null;
                    state = State.LOBBY;
                    phone.click();
                }
            }
            case PLAY -> clickPlay(mx, my);
            case OVER -> clickOver(mx, my);
        }
        return true;
    }

    private void clickMenu(double mx, double my) {
        forget();
        sureAt = 0;
        if (on(mx, my, middle(150))) {
            if (solo == null || solo.outcome() >= 0) {
                solo = newBoard();
                record = false;
            }
            wait = 0;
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

    private void clickLocal(B board, double mx, double my) {
        if (on(mx, my, button(0, 2))) {
            state = State.MENU;
            forget();
            phone.click();
            return;
        }
        if (on(mx, my, button(1, 2))) {
            long now = System.currentTimeMillis();
            if (board.outcome() < 0 && now - sureAt >= SURE_MS) { // asked twice while a game is on
                sureAt = now;
            } else {
                solo = newBoard();
                record = false;
                wait = 0;
                sureAt = 0;
                forget();
            }
            phone.click();
            return;
        }
        if (board.outcome() >= 0 || state == State.SOLO && board.turn() != 0) return;
        int[] move = pick(board, false, mx, my);
        if (move != null) localMove(board, move);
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

    private void clickPlay(double mx, double my) {
        if (on(mx, my, button(0, 1))) {
            long now = System.currentTimeMillis();
            if (now - sureAt < SURE_MS) { // asked twice, so that a stray tap gives nothing up
                unacked = null;
                resigned = true;
                send(msg("resign"));
                finish(1 - side(), "uphone.battle.you_resigned");
            } else {
                sureAt = now;
            }
            phone.click();
            return;
        }
        if (duel.turn() != side()) return;
        int[] move = pick(duel, side() == 1, mx, my);
        if (move != null) myMove(move);
    }

    private void clickOver(double mx, double my) {
        if (!gone && !again && on(mx, my, button(0, 2))) {
            again = true;
            if (theirAgain) nextRound();
            else send(status());
        } else if (on(mx, my, gone ? button(0, 1) : button(1, 2))) {
            leaveDuel();
        } else {
            return;
        }
        phone.click();
    }

    @Override
    public boolean back() {
        if (caller != null) return false;
        if (cancel()) return true;
        if (state == State.SOLO || state == State.LOBBY) {
            state = State.MENU;
            forget();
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
        if (state != State.LOBBY) return false;
        float max = Math.max(0, people().size() * ROW - (Phone.H - 14 - LIST_Y));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        return true;
    }

    // ---- drawing ----

    @Override
    public int background() {
        return BG;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        boolean card = caller != null;
        double x = card ? -1 : mx, y = card ? -1 : my; // nothing under the invitation lights up
        switch (state) {
            case MENU -> renderMenu(g, x, y);
            case SOLO -> renderLocal(g, solo, x, y);
            case LOBBY -> renderLobby(g, x, y);
            case INVITING -> renderInviting(g, x, y);
            case PLAY -> renderPlay(g, x, y);
            case OVER -> renderOver(g, x, y);
        }
        if (card) renderCard(g, mx, my);
    }

    /** The look of this game's buttons. */
    abstract GameLook.Kind look();

    private void blue(GuiGraphicsExtractor g, double mx, double my, float[] b, String label) {
        GameLook.button(g, b, label, look(), false, on(mx, my, b));
    }

    private void green(GuiGraphicsExtractor g, double mx, double my, float[] b, String label) {
        GameLook.button(g, b, label, look(), true, on(mx, my, b));
    }

    private static void draw(GuiGraphicsExtractor g, float[] b, int fill, String label, int ink) {
        Draw.roundRect(g, b[0], b[1], b[2], b[3], b[3] / 2, fill);
        Draw.centered(g, Draw.fit(label, b[2] - 4), b[0] + b[2] / 2, b[1] + b[3] / 2 - 4, ink);
    }

    private void heading(GuiGraphicsExtractor g) {
        String title = title();
        Draw.centered(g, title, Phone.W / 2f, 40, Draw.shrink(title, 2, Phone.W - 12), 0xFFFFFFFF);
    }

    private static void line(GuiGraphicsExtractor g, String text, float y, int color) {
        Draw.centered(g, Draw.fit(text, Phone.W - 8), Phone.W / 2f, y, color);
    }

    /** A small picture of the game above the menu buttons, between the title and the first button. */
    void menuArt(GuiGraphicsExtractor g, float cx, float top) {
    }

    private void renderMenu(GuiGraphicsExtractor g, double mx, double my) {
        heading(g);
        menuArt(g, Phone.W / 2f, 62);
        green(g, mx, my, middle(150), tr("uphone.battle.solo"));
        blue(g, mx, my, middle(192), tr("uphone.battle.player"));
        if (best() > 0) line(g, tr("uphone.game.wins", best()), 244, GOLD);
    }

    /** The lang key of a text of this game: "uphone.chess.turn0". */
    private String langKey(String name) {
        return "uphone." + id + "." + name;
    }

    /** Whose move, and the check on it. */
    private static String turnLine(DuelBoard board, String whose) {
        String warning = board.warning();
        return warning.isEmpty() ? whose : tr(warning) + " " + whose;
    }

    private void renderLocal(GuiGraphicsExtractor g, B board, double mx, double my) {
        boolean alone = state == State.SOLO;
        int outcome = board.outcome(), turn = board.turn();
        boolean canMove = outcome < 0 && (!alone || turn == 0);
        heading(g);
        if (outcome < 0) {
            String whose = tr(!alone ? langKey("turn" + turn) : turn == 0 ? "uphone.game.your_turn" : "uphone.duel.phone_turn");
            line(g, turnLine(board, whose), 60, canMove ? GREEN : ORANGE);
        } else {
            String result = outcome == DuelBoard.DRAW ? "uphone.duel.draw"
                    : !alone ? langKey("won" + outcome) : outcome == 0 ? "uphone.game.won" : "uphone.duel.lost";
            line(g, tr(result), 60, GOLD);
        }
        drawBoard(g, board, false, mx, my, canMove);
        if (outcome >= 0 && alone && record) line(g, tr("uphone.game.record"), INFO_Y, GREEN);
        else if (outcome >= 0 && !board.reason().isEmpty()) line(g, tr(board.reason()), INFO_Y, SOFT);
        blue(g, mx, my, button(0, 2), tr("uphone.duel.menu"));
        boolean sure = outcome < 0 && System.currentTimeMillis() - sureAt < SURE_MS;
        String label = tr(outcome >= 0 ? "uphone.game.again" : sure ? "uphone.battle.sure" : "uphone.duel.restart");
        if (outcome >= 0) green(g, mx, my, button(1, 2), label);
        else blue(g, mx, my, button(1, 2), label);
    }

    private void renderPlay(GuiGraphicsExtractor g, double mx, double my) {
        boolean mine = duel.turn() == side();
        heading(g);
        line(g, turnLine(duel, tr(mine ? "uphone.game.your_turn" : "uphone.battle.their_turn")), 60, mine ? GREEN : ORANGE);
        drawBoard(g, duel, side() == 1, mx, my, mine);
        line(g, tr("uphone.battle.vs", PhoneConfig.nameOf(opponent)) + " · " + tr(langKey("side" + side())), INFO_Y, SOFT);
        float[] b = button(0, 1);
        draw(g, b, on(mx, my, b) ? 0xFF9C2A30 : 0xFF7A1F24,
                tr(System.currentTimeMillis() - sureAt < SURE_MS ? "uphone.battle.sure" : "uphone.battle.resign"), 0xFFFFFFFF);
    }

    private void renderOver(GuiGraphicsExtractor g, double mx, double my) {
        heading(g);
        String result = duelBroken ? "uphone.battle.broken" : duelResult == DuelBoard.DRAW ? "uphone.duel.draw"
                : duelResult == side() ? "uphone.game.won" : "uphone.duel.lost";
        String why = endLine.isEmpty() ? "" : tr(endLine);
        line(g, why.isEmpty() ? tr(result) : tr(result) + " · " + why, 60, GOLD);
        drawBoard(g, duel, side() == 1, -1, -1, false);
        if (!gone && theirAgain && !again) line(g, tr("uphone.battle.wants_rematch"), INFO_Y, GOLD);
        else if (duelRecord) line(g, tr("uphone.game.record"), INFO_Y, GREEN);
        else line(g, tr("uphone.battle.vs", PhoneConfig.nameOf(opponent)), INFO_Y, SOFT);
        if (gone) {
            blue(g, mx, my, button(0, 1), tr("uphone.battle.leave"));
            return;
        }
        if (again) draw(g, button(0, 2), 0xFF3A4658, tr("uphone.battle.waiting"), SOFT);
        else green(g, mx, my, button(0, 2), tr("uphone.battle.rematch"));
        blue(g, mx, my, button(1, 2), tr("uphone.battle.leave"));
    }

    private void renderLobby(GuiGraphicsExtractor g, double mx, double my) {
        float w = listWidth(), x = (Phone.W - w) / 2f, cx = Phone.W / 2f;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, 0xFF6CB4FF);
        boolean fresh = System.currentTimeMillis() - noticeAt < NOTICE_MS && !notice.isEmpty();
        line(g, fresh ? notice : tr("uphone.battle.pick"), LIST_Y - 14, fresh ? ORANGE : SOFT);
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
            int bg = Draw.inside(mx, my, x, y, w, ROW) && my >= LIST_Y ? HOVER : BG;
            if (bg != BG) Draw.rect(g, x, y, w, ROW, bg);
            Avatar.player(g, nick, x + 14, y + 5, 28, bg);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), w - 62 - Draw.font().width(ask)), x + 50, y + 15, 0xFFFFFFFF);
            Draw.right(g, ask, x + w - 10, y + 15, GREEN);
            Draw.rect(g, x + 50, y + ROW - 0.5f, w - 50, 0.5f, 0x33FFFFFF);
        }
        g.disableScissor();
    }

    private void renderInviting(GuiGraphicsExtractor g, double mx, double my) {
        float cx = Phone.W / 2f;
        heading(g);
        Avatar.player(g, opponent, cx - 36, 100, 72, BG);
        line(g, PhoneConfig.nameOf(opponent), 184, 0xFFFFFFFF);
        line(g, tr("uphone.battle.asking"), 200, SOFT);
        blue(g, mx, my, middle(250), tr("uphone.battle.cancel"));
    }

    private void renderCard(GuiGraphicsExtractor g, double mx, double my) {
        float cx = Phone.W / 2f;
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xF0101018);
        heading(g);
        Avatar.player(g, caller, cx - 36, 100, 72, 0xFF101018);
        line(g, tr("uphone.battle.invites", PhoneConfig.nameOf(caller)), 190, 0xFFFFFFFF);
        green(g, mx, my, middle(250), tr("uphone.battle.accept"));
        blue(g, mx, my, middle(292), tr("uphone.battle.decline"));
    }
}
