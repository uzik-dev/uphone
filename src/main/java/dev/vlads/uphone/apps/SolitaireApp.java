package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Patience of the "kosynka" kind, one card a turn. A tap picks a card up, a second tap on a column or a pile puts it
 * down; a second tap on the same card sends it home. The best result counts the games won.
 */
public final class SolitaireApp extends GameApp {
    private static final float GAP = 2, TOP = Phone.STATUS + 30, TABLE = TOP + 48, DOWN = 4, UP = 12;
    private static final int STOCK = 0, WASTE = 1, HOME = 2, COLUMN = 6, PILES = 13;

    private final List<List<Integer>> piles = new ArrayList<>();
    /** Face-down cards at the bottom of each column. */
    private final int[] hidden = new int[7];
    private int from = -1, at; // the pile and the place in it of what is picked up
    private boolean won;
    private final Glide glide = new Glide();
    private final EndScreen party = new EndScreen();
    private int wasteSeen;
    /** A card under the finger: its pile and place in it, and where in the card it was taken. */
    private int[] grab;
    private double grabX, grabY, cursorX, cursorY, pressX, pressY;
    private boolean dragging;

    SolitaireApp() {
        super("solitaire");
        for (int i = 0; i < PILES; i++) piles.add(new ArrayList<>());
        deal();
    }

    private void deal() {
        List<Integer> deck = new ArrayList<>();
        for (int c = 0; c < 52; c++) deck.add(c);
        Collections.shuffle(deck);
        piles.forEach(List::clear);
        for (int col = 0; col < 7; col++) {
            hidden[col] = col;
            for (int i = 0; i <= col; i++) piles.get(COLUMN + col).add(deck.removeLast());
        }
        piles.get(STOCK).addAll(deck);
        from = -1;
        won = false;
        glide.clear(); // the cards fly out of the stock again
        wasteSeen = 0;
    }

    private static int suit(int card) {
        return card / 13;
    }

    private static int rank(int card) {
        return card % 13 + 1;
    }

    private static boolean red(int card) {
        return suit(card) >= CardArt.DIAMOND;
    }

    private static float cardW() {
        return (Math.min(Phone.W, 300) - 8 - 6 * GAP) / 7f;
    }

    private static float colX(int col) {
        return (Phone.W - 7 * cardW() - 6 * GAP) / 2 + col * (cardW() + GAP);
    }

    private static float cardH() {
        return cardW() * 1.45f;
    }

    /** The step down a column, squeezed when it would run off the screen. */
    private float step(int col, int i) {
        List<Integer> pile = piles.get(COLUMN + col);
        float length = hidden[col] * DOWN + Math.max(0, pile.size() - hidden[col] - 1) * UP;
        float squeeze = Math.min(1, (Phone.H - 56 - TABLE - cardH()) / Math.max(1, length));
        return (i < hidden[col] ? DOWN : UP) * squeeze;
    }

    private float cardY(int col, int i) {
        float y = TABLE;
        for (int k = 0; k < i; k++) y += step(col, k);
        return y;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xFF14603A);
        CardArt.felt(g, 0xFF14603A, TOP - 8, Phone.H - TOP - 44);
        Draw.text(g, title(), 10, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.right(g, tr("uphone.solitaire.won", best()), Phone.W - 10, Phone.STATUS + 8, 0xFFB7E4C7);
        float w = cardW(), h = cardH();
        // Every card goes to its place at its own pace: the deal flies out of the stock and turns over, a card that
        // is moved glides, a card that comes up from below turns.
        glide.begin();

        slot(g, colX(0), TOP);
        if (!piles.get(STOCK).isEmpty()) CardArt.playingBack(g, colX(0), TOP, w, h);
        else Draw.centered(g, "↻", colX(0) + w / 2, TOP + h / 2 - 4, 0xFFFFFFFF);
        slot(g, colX(1), TOP);
        List<Integer> waste = piles.get(WASTE);
        if (!waste.isEmpty()) {
            boolean turned = waste.size() > wasteSeen; // a card has just come out of the stock
            glideCard(g, waste.getLast(), colX(1), TOP, true, turned ? colX(0) : Float.NaN, TOP, from == WASTE);
        }
        wasteSeen = waste.size();
        for (int i = 0; i < 4; i++) {
            float x = colX(3 + i);
            slot(g, x, TOP);
            List<Integer> home = piles.get(HOME + i);
            if (home.isEmpty()) CardArt.shape(g, i, x + w / 2, TOP + h / 2, w * 0.5f, 0x55FFFFFF);
            else glideCard(g, home.getLast(), x, TOP, true, Float.NaN, TOP, from == HOME + i);
        }
        for (int col = 0; col < 7; col++) {
            List<Integer> pile = piles.get(COLUMN + col);
            if (pile.isEmpty()) slot(g, colX(col), TABLE);
            float y = TABLE;
            for (int i = 0; i < pile.size(); i++) {
                glideCard(g, pile.get(i), colX(col), y, i >= hidden[col], colX(0), TOP, from == COLUMN + col && i >= at);
                y += step(col, i);
            }
        }
        glide.end();
        if (dragging) drawCarried(g);
        float bx = Phone.W / 2f - 50;
        Draw.roundRect(g, bx, Phone.H - 48, 100, 22, 11, 0x66000000);
        Draw.centered(g, tr("uphone.solitaire.again"), Phone.W / 2f, Phone.H - 41, 0xFFFFFFFF);
        if (won) {
            EndScreen.confetti(g, party.age(), 56);
            Draw.roundRect(g, 20, 200, Phone.W - 40, 40, 12, 0xEE000000);
            Draw.centered(g, tr("uphone.solitaire.done"), Phone.W / 2f, 216, 0xFFFFD60A);
        }
    }

    /** One card at (x, y) by its own pace; {@code fromX} is NaN for a card that is just there. */
    private void glideCard(GuiGraphicsExtractor g, int card, float x, float y, boolean face, float fromX, float fromY, boolean picked) {
        Glide.Pose p = glide.at(card, x, y, fromX, fromY, face, true);
        if (dragging && picked) return; // it is in the hand: drawn over everything else
        Glide.draw(g, p, cardW(), cardH(), (gg, cx, cy) -> card(gg, card, cx, cy, picked),
                (gg, cx, cy) -> CardArt.playingBack(gg, cx, cy, cardW(), cardH()));
    }

    private static void slot(GuiGraphicsExtractor g, float x, float y) {
        Draw.roundRect(g, x, y, cardW(), cardH(), 3, 0x33000000);
    }

    private static void card(GuiGraphicsExtractor g, int card, float x, float y, boolean picked) {
        float w = cardW(), h = cardH();
        int ink = red(card) ? 0xFFD0252F : 0xFF1B1B22, r = rank(card);
        Draw.roundRect(g, x - 0.5f, y - 0.5f, w + 1, h + 1, 3.5f, picked ? 0xFFFFD60A : 0x66000000);
        Draw.roundRect(g, x + 0.5f, y + 0.5f, w - 1, h - 1, 3, picked ? 0xFFFFF3B0 : 0xFFF8F6F0);
        String label = r == 1 ? tr("uphone.durak.rank8") : r > 10 ? tr("uphone.durak.rank" + (r - 6)) : Integer.toString(r);
        Draw.text(g, label, x + 2, y + 2, 0.9f, ink);
        CardArt.shape(g, suit(card), x + w - 6, y + 6, 7, ink);
        CardArt.shape(g, suit(card), x + w / 2, y + h * 0.66f, w * 0.55f, ink);
    }

    /** The column whose width the x falls in, or -1. */
    private int columnAt(double mx) {
        float w = cardW();
        int col = -1;
        for (int i = 0; i < 7; i++) if (mx >= colX(i) - 1 && mx < colX(i) + w + 1) col = i;
        return col;
    }

    /** The card a press at (mx, my) takes: its pile and place in it, or null. */
    private int[] cardAt(double mx, double my) {
        int col = columnAt(mx);
        if (col < 0) return null;
        float h = cardH();
        if (my >= TOP && my < TOP + h) {
            if (col == 1 && !piles.get(WASTE).isEmpty()) return new int[]{WASTE, piles.get(WASTE).size() - 1};
            if (col >= 3 && !piles.get(HOME + col - 3).isEmpty()) return new int[]{HOME + col - 3, piles.get(HOME + col - 3).size() - 1};
            return null;
        }
        if (my < TABLE) return null;
        List<Integer> pile = piles.get(COLUMN + col);
        int hit = -1;
        for (int i = hidden[col]; i < pile.size(); i++) {
            float y = cardY(col, i);
            if (my >= y && my < (i == pile.size() - 1 ? y + h : cardY(col, i + 1))) hit = i;
        }
        return hit < 0 ? null : new int[]{COLUMN + col, hit};
    }

    /** Where a card let go at (mx, my) would be put: a column or a home pile, or -1. */
    private int pileAt(double mx, double my) {
        float centre = (float) mx;
        int col = -1;
        float best = cardW() * 0.75f + 4;
        for (int i = 0; i < 7; i++) {
            float d = Math.abs(centre - (colX(i) + cardW() / 2));
            if (d < best) {
                best = d;
                col = i;
            }
        }
        if (col < 0) return -1;
        if (my < TABLE - 6) return col >= 3 ? HOME + col - 3 : -1;
        return COLUMN + col;
    }

    @Override
    public boolean click(double mx, double my) {
        grab = cardAt(mx, my);
        dragging = false;
        if (grab != null) {
            // Where in the card the finger is, so that it does not jump to the corner.
            int pile = grab[0], index = grab[1];
            float cx, cy;
            if (pile >= COLUMN) {
                cx = colX(pile - COLUMN);
                cy = cardY(pile - COLUMN, index);
            } else {
                cx = colX(pile == WASTE ? 1 : 3 + pile - HOME);
                cy = TOP;
            }
            grabX = mx - cx;
            grabY = my - cy;
        }
        cursorX = pressX = mx;
        cursorY = pressY = my;
        return super.click(mx, my);
    }

    @Override
    public void drag(double mx, double my) {
        cursorX = mx;
        cursorY = my;
        if (grab != null && !dragging && Math.hypot(mx - pressX, my - pressY) >= 5) {
            dragging = true;
            from = grab[0];
            at = grab[1];
            phone.click();
        }
        if (!dragging) super.drag(mx, my);
        else cancelSwipe();
    }

    @Override
    public void release(double mx, double my) {
        if (!dragging) {
            grab = null;
            super.release(mx, my);
            return;
        }
        dragging = false;
        cursorX = mx;
        cursorY = my;
        // The cards let go glide on from where the hand left them.
        List<Integer> source = piles.get(grab[0]);
        for (int i = grab[1]; i < source.size(); i++) {
            glide.fling(source.get(i), (float) (mx - grabX), (float) (my - grabY) + (i - grab[1]) * UP);
        }
        int target = pileAt(mx, my);
        if (target < 0 || target == from || !move(target)) from = -1;
        grab = null;
        cancelSwipe();
    }

    @Override
    public void unfocus() {
        super.unfocus();
        dragging = false;
        grab = null;
    }

    /** The carried cards over the table, with a shadow, a little larger than on it. */
    private void drawCarried(GuiGraphicsExtractor g) {
        List<Integer> source = piles.get(grab[0]);
        for (int i = grab[1]; i < source.size(); i++) {
            float x = (float) (cursorX - grabX), y = (float) (cursorY - grabY) + (i - grab[1]) * UP;
            Draw.roundRect(g, x + 1.5f, y + 3, cardW(), cardH(), 3.5f, 0x55000000);
            card(g, source.get(i), x, y - 1, false);
        }
    }

    @Override
    void tap(double mx, double my) {
        if (Draw.inside(mx, my, Phone.W / 2f - 50, Phone.H - 48, 100, 22) || won) {
            deal();
            phone.click();
            return;
        }
        float w = cardW(), h = cardH();
        int col = -1;
        for (int i = 0; i < 7; i++) if (mx >= colX(i) - 1 && mx < colX(i) + w + 1) col = i;
        if (col < 0) {
            from = -1;
            return;
        }
        if (my >= TOP && my < TOP + h) {
            if (col == 0) turnOver();
            else if (col == 1) pick(WASTE, piles.get(WASTE).size() - 1);
            else if (col >= 3) {
                int home = HOME + col - 3;
                if (from < 0 || from == home || !move(home)) pick(home, piles.get(home).size() - 1);
            }
        } else if (my >= TABLE) {
            int target = COLUMN + col;
            List<Integer> pile = piles.get(target);
            int hit = -1;
            for (int i = hidden[col]; i < pile.size(); i++) {
                float y = cardY(col, i);
                if (my >= y && my < (i == pile.size() - 1 ? y + h : cardY(col, i + 1))) hit = i;
            }
            if (from >= 0 && from != target && move(target)) return;
            if (hit >= 0) pick(target, hit);
            else from = -1;
        }
    }

    private void turnOver() {
        from = -1;
        List<Integer> stock = piles.get(STOCK), waste = piles.get(WASTE);
        if (stock.isEmpty()) {
            while (!waste.isEmpty()) stock.add(waste.removeLast());
        } else {
            waste.add(stock.removeLast());
        }
        Phone.sound(SoundEvents.BOOK_PAGE_TURN, 1.4f, 0.5f);
    }

    private void pick(int pile, int index) {
        if (from == pile && at == index) {
            sendHome();
            return;
        }
        from = index < 0 ? -1 : pile;
        at = index;
        if (from >= 0) phone.click();
    }

    private void sendHome() {
        for (int i = 0; i < 4; i++) if (move(HOME + i)) return;
        from = -1;
    }

    /** Puts what is picked up on that pile, if the rules allow. */
    private boolean move(int to) {
        if (from < 0 || from == to) return false;
        List<Integer> source = piles.get(from), target = piles.get(to);
        if (at < 0 || at >= source.size()) return false;
        int card = source.get(at);
        if (to >= COLUMN) {
            boolean fits = target.isEmpty() ? rank(card) == 13
                    : rank(card) == rank(target.getLast()) - 1 && red(card) != red(target.getLast());
            if (!fits) return false;
        } else if (to >= HOME) {
            boolean fits = at == source.size() - 1 && suit(card) == to - HOME && rank(card) == target.size() + 1;
            if (!fits) return false;
        } else {
            return false;
        }
        List<Integer> moved = source.subList(at, source.size());
        target.addAll(moved);
        moved.clear();
        if (from >= COLUMN) {
            int c = from - COLUMN;
            if (hidden[c] > 0 && hidden[c] >= source.size()) hidden[c] = source.size() - 1; // the card under turns up
        }
        from = -1;
        Phone.sound(SoundEvents.BOOK_PAGE_TURN, 1.8f, 0.5f);
        if (piles.get(HOME).size() + piles.get(HOME + 1).size() + piles.get(HOME + 2).size() + piles.get(HOME + 3).size() == 52) {
            won = true;
            record(best() + 1, false);
            Phone.sound(SoundEvents.PLAYER_LEVELUP, 1, 0.5f);
        }
        return true;
    }
}
