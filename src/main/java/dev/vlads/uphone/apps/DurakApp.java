package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Durak with throwing in, for two to four: the rules are in {@link DurakRules}, the table in {@link CardApp}. */
public class DurakApp extends CardApp {
    private static final float TABLE_Y = 148, TABLE_ROW = 68, BUTTONS_Y = 305;
    private static final float TABLE_W = 34, TABLE_H = 50;
    private static final int BG = 0xFF0F3B2A;

    private final Glide glide = new Glide();
    private int[] data;
    private DurakRules.View shown;
    /** A card chosen to beat with, when it could beat more than one; -1 for none. */
    private int chosen = -1;

    public DurakApp() {
        super("durak");
    }

    private DurakRules.View read(int[] view) {
        if (view != data) {
            data = view;
            shown = DurakRules.View.read(view);
        }
        return shown;
    }

    @Override
    public CardRules deal(int seats, Random random) {
        return new DurakRules(seats, random);
    }

    @Override
    public boolean readable(int[] view) {
        return DurakRules.View.read(view) != null;
    }

    @Override
    public boolean over(int[] view) {
        return finished(view);
    }

    @Override
    boolean myTurn(int[] view) {
        return read(view).myTurn;
    }

    @Override
    boolean finished(int[] view) {
        return read(view).over();
    }

    @Override
    boolean won(int[] view) {
        DurakRules.View v = read(view);
        return v.over() && v.loser != DurakRules.DRAW && v.loser != v.me;
    }

    @Override
    boolean cancel() {
        if (chosen < 0) return false;
        chosen = -1;
        return true;
    }

    @Override
    public int background() {
        return BG;
    }

    @Override
    void drawFan(GuiGraphicsExtractor g, float cx, float y) {
        CardArt.playing(g, 8, cx - 46, y + 8, 36, 52, false);
        CardArt.playing(g, 3 * 9 + 7, cx - 18, y, 36, 52, false);
        CardArt.playing(g, 9 + 6, cx + 10, y + 8, 36, 52, false);
    }

    // ---- layout ----

    /** The i-th pair of the table: where its attacking card lies. */
    private static float[] place(int i) {
        float column = (Phone.W - 8) / 3f;
        return new float[]{4 + (i % 3) * column + (column - TABLE_W - 11) / 2, TABLE_Y + (i / 3) * TABLE_ROW};
    }

    /** The places the card could beat now. */
    private static List<Integer> targets(DurakRules.View v, int card) {
        List<Integer> places = new ArrayList<>();
        for (int i = 0; i < v.attack.length; i++) {
            if (v.defence[i] < 0 && DurakRules.beats(card, v.attack[i], v.trump)) places.add(i);
        }
        return places;
    }

    private static boolean defending(DurakRules.View v) {
        return v.me == v.defender && !v.taking;
    }

    /** The chosen card, if it can still be played that way. */
    private int chosen(DurakRules.View v) {
        for (int i = 0; i < v.hand.length; i++) {
            if (v.hand[i] == chosen && v.playable[i] == 1 && defending(v)) return chosen;
        }
        return chosen = -1;
    }

    // ---- touch ----

    @Override
    void clickGame(int[] view, double mx, double my) {
        DurakRules.View v = read(view);
        if (v.over()) {
            if (onResult(resultLines(v).size(), mx, my)) {
                table.again();
                phone.click();
            }
            return;
        }
        if (v.canTake && on(mx, my, button(0, 1, BUTTONS_Y))) {
            send(DurakRules.TAKE);
            return;
        }
        if (v.canPass && on(mx, my, button(0, 1, BUTTONS_Y))) {
            send(DurakRules.PASS);
            return;
        }
        int card = chosen(v);
        if (card >= 0) {
            for (int place : targets(v, card)) {
                float[] at = place(place);
                if (!Draw.inside(mx, my, at[0], at[1], TABLE_W + 11, TABLE_H + 14)) continue;
                send(DurakRules.BEAT, card, place);
                return;
            }
        }
        int i = onHand(hand(v.hand.length), v.playable, mx, my);
        if (i < 0 || v.playable[i] != 1) {
            chosen = -1;
            return;
        }
        if (!defending(v)) {
            send(DurakRules.ATTACK, v.hand[i]);
            return;
        }
        List<Integer> places = targets(v, v.hand[i]);
        if (places.size() == 1) {
            send(DurakRules.BEAT, v.hand[i], places.get(0));
        } else {
            chosen = chosen == v.hand[i] ? -1 : v.hand[i];
            phone.click();
        }
    }

    @Override
    int[] cards(int[] view) {
        return read(view).hand;
    }

    @Override
    int[] playables(int[] view) {
        return read(view).playable;
    }

    @Override
    boolean canGrab(int[] view) {
        return !read(view).over();
    }

    @Override
    void paintHand(GuiGraphicsExtractor g, int[] view, int i, float x, float y) {
        CardArt.playing(g, read(view).hand[i], x, y, CARD_W, CARD_H, false);
    }

    @Override
    void dropped(int[] view, int i, double mx, double my) {
        DurakRules.View v = read(view);
        // Beating one of several cards: let go over the one to beat.
        if (defending(v) && targets(v, v.hand[i]).size() > 1) {
            chosen = v.hand[i];
            clickGame(view, mx, my);
        } else {
            super.dropped(view, i, mx, my);
        }
    }

    private void send(int... move) {
        sent();
        chosen = -1;
        table.move(move);
        phone.click();
    }

    // ---- drawing ----

    private List<String> resultLines(DurakRules.View v) {
        List<String> lines = new ArrayList<>();
        if (v.loser >= 0 && v.loser != v.me) lines.add(tr("uphone.durak.fool_is", seatName(v.loser)));
        return lines;
    }

    private String status(DurakRules.View v) {
        int unbeaten = 0;
        for (int d : v.defence) if (d < 0) unbeaten++;
        boolean empty = v.attack.length == 0;
        if (v.me == v.defender) {
            if (v.taking) return tr("uphone.durak.you_take");
            if (empty) return tr("uphone.durak.on_you", seatName(v.attacker));
            if (unbeaten == 0) return tr("uphone.durak.wait_more");
            return tr(chosen(v) >= 0 ? "uphone.durak.what" : "uphone.durak.defend");
        }
        if (empty) return v.me == v.attacker ? tr("uphone.durak.lead") : tr("uphone.durak.leads", seatName(v.attacker));
        if (v.canPass) return tr(v.taking ? "uphone.durak.add" : "uphone.durak.add_or_done");
        return tr(v.taking ? "uphone.durak.takes" : "uphone.durak.beats", seatName(v.defender));
    }

    @Override
    void drawGame(GuiGraphicsExtractor g, int[] view, double mx, double my) {
        DurakRules.View v = read(view);
        int others = v.seats - 1;
        float slot = (float) Phone.W / others;
        for (int k = 1; k < v.seats; k++) {
            int seat = (v.me + k) % v.seats;
            boolean defends = seat == v.defender, leads = seat == v.attacker;
            String note = v.over() ? "" : defends ? tr(v.taking ? "uphone.durak.note_take" : "uphone.durak.note_defend")
                    : leads ? tr("uphone.durak.note_lead") : "";
            opponent(g, seat, slot * (k - 0.5f), slot, v.counts[seat], !v.over() && (v.attack.length == 0 ? leads : defends),
                    note, false, BG);
        }

        // The pile with the trump under it, and the trump's sign, which stays when the pile is gone.
        if (v.trumpCard >= 0) CardArt.playing(g, v.trumpCard, 8, 112, 22, 32, false);
        if (v.deck > 1) CardArt.playingBack(g, 20, 112, 22, 32);
        float after = v.deck > 1 ? 48 : v.deck == 1 ? 36 : 8;
        Draw.text(g, Integer.toString(v.deck), after, 118, WHITE);
        CardArt.shape(g, v.trump, after + 5, 136, 12, v.trump >= CardArt.DIAMOND ? 0xFFFF5C66 : WHITE);
        if (v.event != DurakRules.NONE && v.attack.length == 0 && !v.over()) {
            Draw.right(g, v.event == DurakRules.DONE ? tr("uphone.durak.done")
                    : v.eventSeat == v.me ? tr("uphone.durak.you_took") : tr("uphone.durak.took", seatName(v.eventSeat)),
                    Phone.W - 8, 122, SOFT);
        }

        int card = chosen(v);
        List<Integer> places = card < 0 ? List.of() : targets(v, card);
        // Cards travel: one played from a hand glides to the table, one the others played flies in from their side,
        // the ones dealt come from the pile and turn over on the way.
        glide.begin();
        float fromTop = Phone.W / 2f - TABLE_W / 2;
        for (int i = 0; i < v.attack.length; i++) {
            float[] at = place(i);
            if (places.contains(i)) Draw.roundRect(g, at[0] - 3, at[1] - 3, TABLE_W + 6, TABLE_H + 6, 7, GOLD);
            Glide.Pose p = glide.at(v.attack[i], at[0], at[1], fromTop, 70, true, true);
            final int shownCard = v.attack[i];
            Glide.draw(g, p, TABLE_W, TABLE_H, (gg, x, y) -> CardArt.playing(gg, shownCard, x, y, TABLE_W, TABLE_H, false),
                    (gg, x, y) -> CardArt.playingBack(gg, x, y, TABLE_W, TABLE_H));
            if (v.defence[i] >= 0) {
                Glide.Pose d = glide.at(v.defence[i], at[0] + 11, at[1] + 14, fromTop, 70, true, true);
                final int beat = v.defence[i];
                Glide.draw(g, d, TABLE_W, TABLE_H, (gg, x, y) -> CardArt.playing(gg, beat, x, y, TABLE_W, TABLE_H, false),
                        (gg, x, y) -> CardArt.playingBack(gg, x, y, TABLE_W, TABLE_H));
            }
        }

        if (!v.over()) {
            line(g, status(v), 292, v.myTurn ? GREEN : SOFT);
            if (v.canTake) {
                float[] b = button(0, 1, BUTTONS_Y);
                pill(g, b, on(mx, my, b) ? 0xFF9C2A30 : 0xFF7A1F24, tr("uphone.durak.take"), WHITE);
            } else if (v.canPass) {
                green(g, mx, my, button(0, 1, BUTTONS_Y), tr(v.taking ? "uphone.durak.enough" : "uphone.durak.pass"));
            }
        }

        float[][] at = hand(v.hand.length);
        boolean any = false;
        for (int p : v.playable) any |= p == 1;
        for (int i = 0; i < v.hand.length; i++) {
            Glide.Pose p = glide.at(v.hand[i], at[i][0], at[i][1], 20, 112, true, true);
            float lift = (v.playable[i] == 1 ? 5 : 0) + (v.hand[i] == card ? 6 : 0);
            p.y -= lift;
            if (v.hand[i] == card && p.visible) Draw.roundRect(g, p.x - 2.5f, p.y - 2.5f, CARD_W + 5, CARD_H + 5, 7, GOLD);
            if (inHand(i)) continue; // in the hand of the mouse
            final int shownCard = v.hand[i];
            final boolean dim = any && v.playable[i] != 1;
            Glide.draw(g, p, CARD_W, CARD_H, (gg, x, y) -> CardArt.playing(gg, shownCard, x, y, CARD_W, CARD_H, dim),
                    (gg, x, y) -> CardArt.playingBack(gg, x, y, CARD_W, CARD_H));
        }
        glide.end();

        if (v.over()) {
            String title = v.loser == DurakRules.DRAW ? tr("uphone.duel.draw")
                    : v.loser == v.me ? tr("uphone.durak.you_fool") : tr("uphone.game.won");
            result(g, mx, my, title, resultLines(v), tr("uphone.game.again"), v.loser != DurakRules.DRAW && v.loser != v.me);
        }
    }
}
