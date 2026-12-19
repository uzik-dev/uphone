package dev.vlads.uphone.apps;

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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A card game for two to four: against the phone, or with friends at a {@link CardTable}, where the one who asks them
 * deals and judges. Everything common to the games is here: the menu, asking, waiting, the others round the top of the
 * table and the hand at the bottom. The table goes on while the app or the phone is put away.
 */
abstract class CardApp extends GameApp implements CardTable.Game {
    private static final float LIST_Y = 76, ROW = 38, BOTTOM_Y = 394;
    private static final float HAND_TOP = 332, HAND_BOTTOM = 420;
    private final EndScreen party = new EndScreen();
    static final float CARD_W = 36, CARD_H = 52;
    private static final int HOVER = 0x22FFFFFF;
    static final int SOFT = 0xFFB4C2D8, GOLD = 0xFFFFD23F, GREEN = 0xFF7DE08A, ORANGE = 0xFFFFB04A, WHITE = 0xFFFFFFFF;
    private static final long SURE_MS = 3000;

    final CardTable table;
    private final String name;
    private boolean picking;
    private final Set<String> picked = new LinkedHashSet<>();
    private int bots = 1;
    private float scroll;
    private long sureAt;

    private int[] seen;
    private boolean wasTurn, counted, record;

    CardApp(String id) {
        super(id);
        name = id; // the relay knows the tables by the same names
        table = new CardTable(new CardTable.Wire() {
            @Override
            public String me() {
                return Messenger.me();
            }

            @Override
            public void send(String to, String tableId, String data) {
                Relay.table(List.of(to), name, tableId, data);
            }

            @Override
            public boolean online(String nick) {
                return Messenger.online(nick);
            }

            @Override
            public boolean blocked(String nick) {
                return Messenger.blocked(nick);
            }

            @Override
            public long now() {
                return System.currentTimeMillis();
            }
        }, this, new Random(), this::invitedBy);
        // Every table game hears every "table" frame and takes its own by the app.
        Messenger.HANDLERS.merge("table", this::frame, Consumer::andThen);
    }

    // ---- what a game brings; the pictures are drawn in a column Phone.W wide ----

    /** Closes whatever stands open over the table; true when something did. */
    boolean cancel() {
        return false;
    }

    abstract boolean myTurn(int[] view);

    /** The game, or the whole match, is over and this player won it. */
    abstract boolean won(int[] view);

    /** The game, or the whole match, is over. */
    abstract boolean finished(int[] view);

    abstract void drawGame(GuiGraphicsExtractor g, int[] view, double mx, double my);

    abstract void clickGame(int[] view, double mx, double my);

    // ---- a card of the hand is taken with the mouse, carried and let go over the table ----

    /** The cards of my hand in this view, or null when there is no hand to take from. */
    int[] cards(int[] view) {
        return null;
    }

    /** 1 for each card of the hand that may be played now. */
    int[] playables(int[] view) {
        return null;
    }

    /** A hand may be taken from now (not while a colour is asked, say, or when the game is over). */
    boolean canGrab(int[] view) {
        return true;
    }

    /** Draws card {@code i} of the hand with its corner at (x, y). */
    void paintHand(GuiGraphicsExtractor g, int[] view, int i, float x, float y) {
    }

    /** The card was let go over the table at (mx, my): play it as a tap on it would. */
    void dropped(int[] view, int i, double mx, double my) {
        clickGame(view, pressX, pressY);
    }

    /** A game calls this when it sends a move: a card let go over the table counts as played only then. */
    void sent() {
        sentCount++;
    }

    private static final long BACK_MS = 170, PLAYED_MS = 260;
    private int grabbed = -1, sentCount;
    private boolean carrying, played;
    private double carryX, carryY, pressX, pressY;
    private long backAt;
    private float backX, backY;

    /** The card is in the hand of the mouse (or on its way back), so the hand does not draw it. */
    boolean inHand(int i) {
        return i == grabbed && (carrying || backAt != 0);
    }

    private int grabAt(int[] view, double mx, double my) {
        int[] hand = cards(view), play = playables(view);
        if (hand == null || play == null || !canGrab(view)) return -1;
        int i = onHand(hand(hand.length), play, mx, my);
        return i >= 0 && play[i] == 1 ? i : -1;
    }

    @Override
    public void drag(double mx, double my) {
        carryX = mx - (Phone.W - columnWidth()) / 2f;
        carryY = my;
        if (grabbed >= 0 && !carrying && backAt == 0 && Math.hypot(carryX - pressX, carryY - pressY) >= 5) carrying = true;
    }

    @Override
    public void release(double mx, double my) {
        if (grabbed < 0 || backAt != 0) return;
        double x = mx - (Phone.W - columnWidth()) / 2f;
        int[] v = table.view();
        if (v == null || cards(v) == null || grabbed >= cards(v).length) {
            grabbed = -1;
            carrying = false;
            return;
        }
        Ui.column(columnWidth(), () -> finish(v, x, my));
    }

    private void finish(int[] v, double mx, double my) {
        boolean taken = carrying;
        carrying = false;
        if (!taken) { // a tap, not a carry: it plays as before
            grabbed = -1;
            clickGame(v, pressX, pressY);
            watch();
            return;
        }
        float[][] at = hand(cards(v).length);
        int before = sentCount;
        if (my < at[grabbed][1] - 14) { // over the table, not back in the hand
            dropped(v, grabbed, mx, my);
            watch();
        }
        played = sentCount != before;
        backAt = System.currentTimeMillis();
        backX = (float) mx - CARD_W / 2;
        backY = (float) my - CARD_H / 2 - 8;
        carryX = mx;
        carryY = my;
    }

    @Override
    public void unfocus() {
        super.unfocus();
        grabbed = -1;
        carrying = false;
        backAt = 0;
    }

    /** The card in the hand of the mouse, over everything, with a shadow; on its way back it glides to its place. */
    private void drawCarried(GuiGraphicsExtractor g, int[] v) {
        if (grabbed < 0) return;
        int[] hand = cards(v);
        if (hand == null || grabbed >= hand.length) {
            grabbed = -1;
            carrying = false;
            backAt = 0;
            return;
        }
        float x, y;
        if (carrying) {
            x = (float) carryX - CARD_W / 2;
            y = (float) carryY - CARD_H / 2 - 8;
        } else if (backAt != 0) {
            long age = System.currentTimeMillis() - backAt;
            if (age >= (played ? PLAYED_MS : BACK_MS)) {
                grabbed = -1;
                backAt = 0;
                return;
            }
            if (played) return; // it has gone to the table: only the hand keeps its place for a moment
            float t = age / (float) BACK_MS, e = 1 - (1 - t) * (1 - t) * (1 - t);
            float[] home = hand(hand.length)[grabbed];
            x = backX + (home[0] - backX) * e;
            y = backY + (home[1] - backY) * e;
        } else {
            return;
        }
        Draw.roundRect(g, x + 1.5f, y + 3, CARD_W, CARD_H, 5, 0x55000000);
        paintHand(g, v, grabbed, x, y);
    }

    // ---- the line ----

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    private void frame(JsonObject m) {
        if (!name.equals(str(m, "app"))) return;
        if (m.has("off")) table.off(str(m, "from"), str(m, "id"));
        else table.receive(str(m, "from"), str(m, "id"), str(m, "data"));
    }

    private void invitedBy(String nick) {
        if (Messenger.muted(nick)) return;
        Banner.notify(this, title(), tr("uphone.battle.invites", PhoneConfig.nameOf(nick)));
        Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.6f);
    }

    private boolean visible() {
        Phone p = Phone.INSTANCE;
        return p.isOut() && !p.locked() && p.app() == this;
    }

    @Override
    public int badge() {
        int[] v = table.view();
        return table.caller() != null || v != null && !table.alone() && myTurn(v) && !visible() ? 1 : 0;
    }

    @Override
    public void backgroundTick() {
        super.backgroundTick();
        table.tick(!table.alone() || playing());
        watch();
    }

    /** What changed on the table: a sound, a notification, a win to count. */
    private void watch() {
        int[] v = table.view();
        if (v == null) {
            seen = null;
            wasTurn = counted = false;
            return;
        }
        if (v == seen) return;
        boolean moved = seen == null || v[0] != seen[0];
        seen = v;
        if (!moved) return;
        sureAt = 0;
        if (visible()) Phone.sound(SoundEvents.WOOD_PLACE, 1.3f, 0.5f);
        boolean turn = myTurn(v);
        if (turn && !wasTurn && !table.alone() && !visible()
                && (table.hosting() || !Messenger.muted(table.hostNick()))) {
            Banner.notify(this, title(), tr("uphone.game.your_turn"));
            Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.6f);
        }
        wasTurn = turn;
        if (!finished(v)) {
            counted = record = false;
        } else if (!counted) {
            counted = true;
            boolean victory = won(v);
            record = victory && record(best() + 1, false); // the record counts the wins
            if (visible()) {
                Phone.sound(victory ? SoundEvents.PLAYER_LEVELUP : SoundEvents.NOTE_BLOCK_BASS.value(),
                        victory ? 1.2f : 0.7f, 0.6f);
            }
        }
    }

    // ---- helpers for the games ----

    /** What the screen calls the one in that seat. */
    String seatName(int seat) {
        String nick = table.nick(seat);
        if (nick == null) return tr("uphone.cards.bot", seat);
        return nick.isEmpty() ? tr("uphone.cards.you") : PhoneConfig.nameOf(nick); // no name before the relay
    }

    /** The i-th of {@code count} buttons in a row. */
    static float[] button(int i, int count, float y) {
        float w = Math.min(120, (Phone.W - 8f * (count + 1)) / count);
        float x = Phone.W / 2f - (count * (w + 8) - 8) / 2;
        return new float[]{x + i * (w + 8), y, w, 22};
    }

    private static float[] middle(float y) {
        return new float[]{Phone.W / 2f - 80, y, 160, 28};
    }

    static boolean on(double mx, double my, float[] b) {
        return Draw.inside(mx, my, b[0], b[1], b[2], b[3]);
    }

    static void pill(GuiGraphicsExtractor g, float[] b, int fill, String label, int ink) {
        Draw.roundRect(g, b[0], b[1], b[2], b[3], b[3] / 2, fill);
        Draw.centered(g, Draw.fit(label, b[2] - 4), b[0] + b[2] / 2, b[1] + b[3] / 2 - 4, ink);
    }

    /** Felt and gold for the fool, bold cards for UNO. */
    private GameLook.Kind look() {
        return id.equals("uno") ? GameLook.Kind.UNO : GameLook.Kind.FELT;
    }

    void blue(GuiGraphicsExtractor g, double mx, double my, float[] b, String label) {
        GameLook.button(g, b, label, look(), false, on(mx, my, b));
    }

    void green(GuiGraphicsExtractor g, double mx, double my, float[] b, String label) {
        GameLook.button(g, b, label, look(), true, on(mx, my, b));
    }

    static void grey(GuiGraphicsExtractor g, float[] b, String label) {
        pill(g, b, 0x30FFFFFF, label, 0x90FFFFFF);
    }

    static void line(GuiGraphicsExtractor g, String text, float y, int color) {
        Draw.centered(g, Draw.fit(text, Phone.W - 8), Phone.W / 2f, y, color);
    }

    /** Where each of {@code n} cards of the hand lies, as {x, y}: in up to three rows, each card over the last. */
    static float[][] hand(int n) {
        float width = Phone.W - 12;
        int most = Math.max(2, (int) ((width - CARD_W) / 15) + 1);
        int rows = Math.max(1, Math.min(3, (n + most - 1) / most)), per = Math.max(1, (n + rows - 1) / rows);
        float step = per > 1 ? Math.min(CARD_W + 3, (width - CARD_W) / (per - 1)) : 0;
        float down = rows > 1 ? Math.min(30, (HAND_BOTTOM - HAND_TOP - CARD_H) / (rows - 1)) : 0;
        float[][] at = new float[n][];
        for (int i = 0; i < n; i++) {
            int row = i / per, inRow = Math.min(per, n - row * per);
            float x = (Phone.W - CARD_W - step * (inRow - 1)) / 2f + step * (i % per);
            at[i] = new float[]{x, (rows > 1 ? HAND_TOP : HAND_TOP + 14) + row * down};
        }
        return at;
    }

    /** The topmost card of the hand under the cursor, or -1; {@code raised} ones stand a little higher. */
    static int onHand(float[][] at, int[] raised, double mx, double my) {
        for (int i = at.length - 1; i >= 0; i--) {
            float lift = raised[i] == 1 ? 5 : 0;
            if (Draw.inside(mx, my, at[i][0], at[i][1] - lift, CARD_W, CARD_H + lift)) return i;
        }
        return -1;
    }

    /** One of the others: a face or a phone, a name, how many cards, and a word about them. */
    void opponent(GuiGraphicsExtractor g, int seat, float cx, float width, int cards, boolean active, String note,
                  boolean uuno, int bg) {
        if (active) Draw.circle(g, cx, 61, 14.5f, GOLD);
        String nick = table.nick(seat);
        if (nick == null || table.bot(seat)) {
            Draw.circle(g, cx, 61, 12.5f, 0xFF3A4658);
            Draw.roundRect(g, cx - 5, 52.5f, 10, 17, 2.5f, WHITE);
            Draw.roundRect(g, cx - 3.8f, 54.5f, 7.6f, 12, 1, 0xFF3A4658);
        } else {
            Avatar.player(g, nick, cx - 12, 49, 24, active ? GOLD : bg);
        }
        Draw.centered(g, Draw.fit(seatName(seat), width - 4), cx, 78, WHITE);
        String count = "×" + cards;
        float x = cx - (11 + Draw.font().width(count)) / 2f;
        if (uuno) CardArt.uunoBack(g, x, 89, 8, 11);
        else CardArt.playingBack(g, x, 89, 8, 11);
        Draw.text(g, count, x + 11, 91, SOFT);
        if (!note.isEmpty()) Draw.centered(g, Draw.fit(note, width - 2), cx, 103, active ? GOLD : SOFT);
    }

    /** Over a finished game: a panel with the result and, for the dealer, the button to go on. */
    void result(GuiGraphicsExtractor g, double mx, double my, String title, List<String> lines, String go) {
        result(g, mx, my, title, lines, go, false);
    }

    /** The same; confetti falls over a win. */
    void result(GuiGraphicsExtractor g, double mx, double my, String title, List<String> lines, String go, boolean win) {
        if (win) EndScreen.confetti(g, party.age(), 48);
        float h = 78 + lines.size() * 14;
        float y = Math.max(116, 210 - h / 2);
        Draw.roundRect(g, 10, y, Phone.W - 20, h, 12, 0xF4101420);
        Draw.centered(g, title, Phone.W / 2f, y + 12, Draw.shrink(title, 2, Phone.W - 32), GOLD);
        for (int i = 0; i < lines.size(); i++) line(g, lines.get(i), y + 36 + i * 14, WHITE);
        float[] b = middle(y + h - 36);
        if (table.hosting()) green(g, mx, my, b, go);
        else grey(g, b, tr("uphone.cards.wait_host"));
        if (record) line(g, tr("uphone.game.record"), y + h + 4, GREEN);
    }

    /** True when the tap was on the panel's button. */
    boolean onResult(int lines, double mx, double my) {
        float h = 78 + lines * 14;
        return table.hosting() && on(mx, my, middle(Math.max(116, 210 - h / 2) + h - 36));
    }

    // ---- touch: on a wide screen everything stands in a column in the middle ----

    private static int columnWidth() {
        return Math.min(Phone.W, 300);
    }

    @Override
    public boolean click(double mx, double my) {
        int w = columnWidth();
        float x = (Phone.W - w) / 2f;
        Ui.column(w, () -> press(mx - x, my));
        return true;
    }

    private void press(double mx, double my) {
        if (table.caller() != null) {
            if (on(mx, my, middle(250))) {
                table.accept();
                picking = false;
            } else if (on(mx, my, middle(286))) {
                table.decline();
            } else {
                return;
            }
            phone.click();
            return;
        }
        grabbed = -1;
        carrying = false;
        backAt = 0;
        switch (table.state()) {
            case IDLE -> {
                if (picking) pressPicking(mx, my);
                else pressMenu(mx, my);
            }
            case GATHER -> {
                if (on(mx, my, middle(300)) && table.ready()) table.start();
                else if (on(mx, my, middle(336))) table.leave();
                else return;
                phone.click();
            }
            case WAIT, ENDED -> {
                if (!on(mx, my, middle(300))) return;
                table.leave();
                phone.click();
            }
            case PLAY -> pressPlay(mx, my);
        }
    }

    private void pressMenu(double mx, double my) {
        for (int i = 1; i <= 3; i++) {
            if (!on(mx, my, chip(i))) continue;
            bots = i;
            phone.click();
            return;
        }
        if (on(mx, my, middle(150))) {
            table.solo(bots);
        } else if (on(mx, my, middle(240))) {
            picking = true;
            picked.clear();
            scroll = 0;
        } else {
            return;
        }
        phone.click();
    }

    private static float[] chip(int i) {
        return new float[]{Phone.W / 2f - 56 + (i - 1) * 40, 200, 32, 22};
    }

    private void pressPicking(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            picking = false;
            phone.click();
            return;
        }
        if (on(mx, my, middle(BOTTOM_Y - 6))) {
            if (picked.isEmpty() || !Relay.tables()) return;
            table.gather(new ArrayList<>(picked));
            picking = false;
            phone.click();
            return;
        }
        if (!Relay.tables() || my < LIST_Y || my >= BOTTOM_Y - 14) return;
        List<String> list = people();
        int i = (int) Math.floor((my - LIST_Y + scroll) / ROW);
        if (i < 0 || i >= list.size()) return;
        String nick = list.get(i);
        if (!picked.remove(nick) && picked.size() < CardRules.MAX_SEATS - 1) picked.add(nick);
        phone.click();
    }

    private void pressPlay(double mx, double my) {
        int[] v = table.view();
        if (v == null) return;
        if (Draw.inside(mx, my, 0, Phone.STATUS, 64, 20)) {
            long now = System.currentTimeMillis();
            if (finished(v) || now - sureAt < SURE_MS) { // asked twice while the game is on
                table.leave();
                sureAt = 0;
            } else {
                sureAt = now;
            }
            phone.click();
            return;
        }
        int i = grabAt(v, mx, my);
        if (i >= 0) { // taken: played when let go (a tap plays it as it did), carried when moved
            grabbed = i;
            pressX = carryX = mx;
            pressY = carryY = my;
            return;
        }
        clickGame(v, mx, my);
        watch();
    }

    @Override
    public boolean back() {
        if (table.caller() != null) return false;
        if (cancel()) return true;
        switch (table.state()) {
            case IDLE -> {
                if (!picking) return false;
                picking = false;
            }
            case GATHER, ENDED -> table.leave();
            default -> {
                return false; // a game goes on while the phone does other things
            }
        }
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (table.state() != CardTable.State.IDLE || !picking) return false;
        float max = Math.max(0, people().size() * ROW - (BOTTOM_Y - 14 - LIST_Y));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        return true;
    }

    private static List<String> people() {
        return Messenger.onlineNames().stream().filter(n -> !n.equalsIgnoreCase(Messenger.me()) && !Messenger.blocked(n)).toList();
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = columnWidth();
        float x = (Phone.W - w) / 2f;
        Ui.column(g, x, w, () -> draw(g, mx - x, my));
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        boolean card = table.caller() != null;
        double x = card ? -1 : mx, y = card ? -1 : my; // nothing under the invitation lights up
        switch (table.state()) {
            case IDLE -> {
                if (picking) drawPicking(g, x, y);
                else drawMenu(g, x, y);
            }
            case GATHER -> drawGather(g, x, y);
            case WAIT -> drawWait(g, x, y);
            case ENDED -> {
                heading(g);
                line(g, tr(table.ended()), 200, ORANGE);
                blue(g, x, y, middle(300), tr("uphone.cards.ok"));
            }
            case PLAY -> {
                drawPlay(g, x, y);
                int[] view = table.view();
                if (view != null) drawCarried(g, view);
            }
        }
        if (card) drawInvitation(g, mx, my);
    }

    private void heading(GuiGraphicsExtractor g) {
        String title = title();
        Draw.centered(g, title, Phone.W / 2f, 40, Draw.shrink(title, 2, Phone.W - 12), WHITE);
    }

    /** Three cards fanned out on the menu. */
    abstract void drawFan(GuiGraphicsExtractor g, float cx, float y);

    private void drawMenu(GuiGraphicsExtractor g, double mx, double my) {
        heading(g);
        drawFan(g, Phone.W / 2f, 76);
        green(g, mx, my, middle(150), tr("uphone.battle.solo"));
        line(g, tr("uphone.cards.bots"), 187, SOFT);
        for (int i = 1; i <= 3; i++) {
            float[] b = chip(i);
            pill(g, b, i == bots ? GOLD : on(mx, my, b) ? 0x50FFFFFF : 0x28FFFFFF, Integer.toString(i),
                    i == bots ? 0xFF201800 : WHITE);
        }
        blue(g, mx, my, middle(240), tr("uphone.cards.friends"));
        if (best() > 0) line(g, tr("uphone.game.wins", best()), 290, GOLD);
    }

    private void drawPicking(GuiGraphicsExtractor g, double mx, double my) {
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, 0xFF6CB4FF);
        line(g, tr("uphone.cards.pick"), LIST_Y - 14, SOFT);
        String trouble = Relay.status() != Relay.Status.ONLINE ? "uphone.settings.offline"
                : !Relay.tables() ? "uphone.battle.old_server" : null;
        List<String> list = trouble == null ? people() : List.of();
        picked.retainAll(list);
        if (trouble != null || list.isEmpty()) {
            String text = tr(trouble != null ? trouble : "uphone.call.empty");
            Draw.centered(g, text, Phone.W / 2f, 200, Draw.shrink(text, 1, Phone.W - 12), SOFT);
        }
        scroll = Math.min(scroll, Math.max(0, list.size() * ROW - (BOTTOM_Y - 14 - LIST_Y)));
        Draw.clip(g, 0, (int) LIST_Y, Phone.W, (int) BOTTOM_Y - 14);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            String nick = list.get(i);
            if (Draw.inside(mx, my, 0, y, Phone.W, ROW) && my >= LIST_Y && my < BOTTOM_Y - 14) {
                Draw.rect(g, 0, y, Phone.W, ROW, HOVER);
            }
            person(g, nick, y);
            boolean chosen = picked.contains(nick);
            Draw.circle(g, Phone.W - 22, y + ROW / 2, 9, chosen ? 0xFF3DDC84 : 0x40FFFFFF);
            if (chosen) Draw.centered(g, "✔", Phone.W - 22, y + ROW / 2 - 4, 0xFF0B2A18);
        }
        g.disableScissor();
        float[] b = middle(BOTTOM_Y - 6);
        if (picked.isEmpty()) grey(g, b, tr("uphone.battle.invite"));
        else green(g, mx, my, b, tr("uphone.cards.invite", picked.size()));
    }

    private void person(GuiGraphicsExtractor g, String nick, float y) {
        Avatar.player(g, nick, 14, y + 5, 28, background());
        Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), Phone.W - 130), 50, y + 15, WHITE);
    }

    private void drawGather(GuiGraphicsExtractor g, double mx, double my) {
        heading(g);
        List<CardTable.Seat> seats = table.seats();
        for (int i = 1; i < seats.size(); i++) {
            CardTable.Seat s = seats.get(i);
            float y = LIST_Y + 20 + (i - 1) * ROW;
            person(g, s.nick, y);
            int color = s.answer == CardTable.Answer.JOINED ? GREEN : s.answer == CardTable.Answer.ASKED ? SOFT : ORANGE;
            Draw.right(g, tr("uphone.cards." + s.answer.name().toLowerCase(java.util.Locale.ROOT)), Phone.W - 12, y + 15, color);
        }
        float[] b = middle(300);
        if (table.ready()) green(g, mx, my, b, tr("uphone.cards.start"));
        else grey(g, b, tr("uphone.cards.start"));
        blue(g, mx, my, middle(336), tr("uphone.battle.cancel"));
    }

    private void drawWait(GuiGraphicsExtractor g, double mx, double my) {
        heading(g);
        Avatar.player(g, table.hostNick(), Phone.W / 2f - 28, 96, 56, background());
        line(g, tr("uphone.cards.waiting", PhoneConfig.nameOf(table.hostNick())), 166, WHITE);
        float y = 196;
        for (int i = 0; table.nick(i) != null && i < CardRules.MAX_SEATS; i++, y += 14) {
            line(g, PhoneConfig.nameOf(table.nick(i)), y, SOFT);
        }
        blue(g, mx, my, middle(300), tr("uphone.battle.leave"));
    }

    private void drawPlay(GuiGraphicsExtractor g, double mx, double my) {
        int[] v = table.view();
        if (v == null) return;
        CardArt.felt(g, background());
        boolean sure = System.currentTimeMillis() - sureAt < SURE_MS;
        Draw.text(g, sure ? tr("uphone.battle.sure") : "< " + tr("uphone.battle.leave"), 8, Phone.STATUS + 6,
                sure ? ORANGE : 0xFF8CC4FF);
        Draw.right(g, title(), Phone.W - 8, Phone.STATUS + 6, SOFT);
        drawGame(g, v, mx, my);
    }

    private void drawInvitation(GuiGraphicsExtractor g, double mx, double my) {
        float cx = Phone.W / 2f;
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xF8101018);
        heading(g);
        Avatar.player(g, table.caller(), cx - 36, 100, 72, 0xFF101018);
        line(g, tr("uphone.battle.invites", PhoneConfig.nameOf(table.caller())), 190, WHITE);
        green(g, mx, my, middle(250), tr("uphone.battle.accept"));
        blue(g, mx, my, middle(286), tr("uphone.battle.decline"));
    }
}
