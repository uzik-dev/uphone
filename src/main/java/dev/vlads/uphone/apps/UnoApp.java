package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** UNO, our parody of a well known game, for two to four: the rules are in {@link UnoRules}, the table in {@link CardApp}. */
public class UnoApp extends CardApp {
    private static final float PILE_Y = 126, PILE_W = 40, PILE_H = 58, ANSWER_Y = 276, CALL_Y = 303;
    private static final float PICK_Y = 160, PICK = 56;
    private static final int BG = 0xFF181A38;

    private final Glide glide = new Glide(), pile = new Glide();
    /** The card on top of the pile as last drawn, and the hand size then: a new one flew in from the hand or from another seat. */
    private int lastTop = -1, lastHand, topKey;
    private int[] data;
    private UnoRules.View shown;
    /** A wild card waiting for its colour; -1 for none. */
    private int wild = -1;

    public UnoApp() {
        super("uno");
    }

    private UnoRules.View read(int[] view) {
        if (view != data) {
            data = view;
            shown = UnoRules.View.read(view);
        }
        return shown;
    }

    @Override
    public CardRules deal(int seats, Random random) {
        return new UnoRules(seats, random);
    }

    @Override
    public boolean readable(int[] view) {
        return UnoRules.View.read(view) != null;
    }

    @Override
    public boolean over(int[] view) {
        return read(view).over();
    }

    @Override
    boolean myTurn(int[] view) {
        UnoRules.View v = read(view);
        return !v.over() && v.turn == v.me;
    }

    @Override
    boolean finished(int[] view) {
        return read(view).matchOver;
    }

    @Override
    boolean won(int[] view) {
        UnoRules.View v = read(view);
        return v.matchOver && v.winner == v.me;
    }

    @Override
    boolean cancel() {
        if (wild < 0) return false;
        wild = -1;
        return true;
    }

    @Override
    public int background() {
        return BG;
    }

    @Override
    void drawFan(GuiGraphicsExtractor g, float cx, float y) {
        CardArt.uuno(g, 5, cx - 46, y + 8, 36, 52, false);
        CardArt.uuno(g, 104, cx - 18, y, 36, 52, false);
        CardArt.uuno(g, 3 * 25 + 19, cx + 10, y + 8, 36, 52, false);
    }

    /** The wild card chosen from the hand, if it can still be played. */
    private int wild(UnoRules.View v) {
        for (int i = 0; i < v.hand.length; i++) if (v.hand[i] == wild && v.playable[i] == 1) return wild;
        return wild = -1;
    }

    /** A colour is to be named: for the first card, or for a wild one on its way. */
    private boolean naming(UnoRules.View v) {
        return !v.over() && (v.phase == UnoRules.NAME && v.turn == v.me || wild(v) >= 0);
    }

    private static float[] swatch(int i) {
        return new float[]{Phone.W / 2f - PICK - 3 + (i % 2) * (PICK + 6), PICK_Y + (i / 2) * (PICK + 6), PICK, PICK};
    }

    private static float drawPileX() {
        return Phone.W / 2f - PILE_W - 14;
    }

    // ---- touch ----

    @Override
    void clickGame(int[] view, double mx, double my) {
        UnoRules.View v = read(view);
        if (v.over()) {
            if (onResult(resultLines(v).size(), mx, my)) {
                table.again();
                phone.click();
            }
            return;
        }
        boolean mine = v.turn == v.me;
        if (naming(v)) {
            for (int i = 0; i < 4; i++) {
                if (!on(mx, my, swatch(i))) continue;
                if (v.phase == UnoRules.NAME) send(UnoRules.COLOUR, i);
                else send(UnoRules.PLAY, wild, i);
                return;
            }
            if (wild >= 0 && on(mx, my, button(0, 1, CALL_Y - 12))) {
                wild = -1;
                phone.click();
            }
            return;
        }
        if (mine && v.phase == UnoRules.DRAWN && on(mx, my, button(0, 1, ANSWER_Y))) {
            send(UnoRules.KEEP);
            return;
        }
        if (mine && v.phase == UnoRules.ANSWER) {
            if (on(mx, my, button(0, 2, ANSWER_Y))) send(UnoRules.ACCEPT);
            else if (on(mx, my, button(1, 2, ANSWER_Y))) send(UnoRules.CHALLENGE);
            if (my < CALL_Y) return;
        }
        if (v.canCall && on(mx, my, button(0, 2, CALL_Y))) {
            send(UnoRules.CALL);
            return;
        }
        if (v.exposed >= 0 && v.exposed != v.me && on(mx, my, button(1, 2, CALL_Y))) {
            send(UnoRules.CATCH, v.exposed);
            return;
        }
        if (mine && v.phase == UnoRules.TURN && Draw.inside(mx, my, drawPileX(), PILE_Y, PILE_W, PILE_H + 14)) {
            send(UnoRules.DRAW);
            return;
        }
        int i = onHand(hand(v.hand.length), v.playable, mx, my);
        if (i < 0 || v.playable[i] != 1) return;
        if (v.hand[i] >= 100) {
            wild = v.hand[i];
            phone.click();
        } else {
            send(UnoRules.PLAY, v.hand[i], 0);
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
        UnoRules.View v = read(view);
        return !v.over() && !naming(v);
    }

    @Override
    void paintHand(GuiGraphicsExtractor g, int[] view, int i, float x, float y) {
        CardArt.uuno(g, read(view).hand[i], x, y, CARD_W, CARD_H, false);
    }

    private void send(int... move) {
        sent();
        wild = -1;
        table.move(move);
        phone.click();
    }

    // ---- drawing ----

    private static String colourName(int colour) {
        return tr("uphone.uno.colour" + colour);
    }

    private static String cardName(int card) {
        int colour = UnoRules.colour(card), value = UnoRules.value(card);
        String face = value <= 9 ? Integer.toString(value) : value == UnoRules.SKIP ? tr("uphone.uno.skip")
                : value == UnoRules.REVERSE ? tr("uphone.uno.reverse") : value == UnoRules.TWO ? "+2"
                : value == UnoRules.WILD ? tr("uphone.uno.wild") : "+4";
        return colour < 0 ? face : colourName(colour) + " " + face;
    }

    /** What happened last. */
    private String news(UnoRules.View v) {
        String who = seatName(v.eventSeat);
        return switch (v.event) {
            case UnoRules.PLAYED -> tr("uphone.uno.played", who, cardName(v.eventArg));
            case UnoRules.DREW -> tr("uphone.uno.drew", who);
            case UnoRules.KEPT -> tr("uphone.uno.kept", who);
            case UnoRules.CAUGHT -> tr("uphone.uno.caught", who);
            case UnoRules.BLUFF -> tr("uphone.uno.bluff", who);
            case UnoRules.HONEST -> tr("uphone.uno.honest", seatName(v.eventArg % v.seats));
            case UnoRules.TOOK -> tr("uphone.uno.took", who);
            case UnoRules.CALLED -> tr("uphone.uno.called", who);
            case UnoRules.NAMED -> tr("uphone.uno.named", who, colourName(v.eventArg % 4));
            default -> "";
        };
    }

    private String status(UnoRules.View v) {
        if (v.turn != v.me) return tr("uphone.uno.turn_of", seatName(v.turn));
        return tr(switch (v.phase) {
            case UnoRules.DRAWN -> "uphone.uno.drawn";
            case UnoRules.ANSWER -> "uphone.uno.answer";
            case UnoRules.NAME -> "uphone.uno.name_colour";
            default -> "uphone.game.your_turn";
        });
    }

    private List<String> resultLines(UnoRules.View v) {
        List<String> lines = new ArrayList<>();
        if (v.winner < 0) return lines;
        lines.add(tr("uphone.uno.points", seatName(v.winner), v.points));
        for (int s = 0; s < v.seats; s++) lines.add((s == v.me ? tr("uphone.cards.you") : seatName(s)) + ": " + v.scores[s]);
        return lines;
    }

    @Override
    void drawGame(GuiGraphicsExtractor g, int[] view, double mx, double my) {
        UnoRules.View v = read(view);
        float slot = (float) Phone.W / (v.seats - 1);
        for (int k = 1; k < v.seats; k++) {
            int seat = (v.me + k) % v.seats;
            String note = v.exposed == seat ? tr("uphone.uno.silent")
                    : v.counts[seat] == 1 && !v.over() ? "UNO!" : tr("uphone.uno.score", v.scores[seat]);
            opponent(g, seat, slot * (k - 0.5f), slot, v.counts[seat], !v.over() && v.turn == seat, note, true, BG);
        }
        line(g, tr("uphone.uno.round", v.round, v.scores[v.me]), 114, SOFT);

        boolean mine = !v.over() && v.turn == v.me;
        float left = drawPileX(), right = Phone.W / 2f + 14;
        if (mine && v.phase == UnoRules.TURN) {
            Draw.roundRect(g, left - 3, PILE_Y - 3, PILE_W + 6, PILE_H + 6, 8, Draw.inside(mx, my, left, PILE_Y, PILE_W, PILE_H) ? WHITE : GOLD);
        }
        CardArt.uunoBack(g, left, PILE_Y, PILE_W, PILE_H);
        Draw.centered(g, mine && v.phase == UnoRules.TURN ? tr("uphone.uno.draw") : Integer.toString(v.pile),
                left + PILE_W / 2, PILE_Y + PILE_H + 5, SOFT);
        // The new top card flies in: from my hand when I played it, from the top of the screen when another did.
        boolean mineFlew = v.hand.length < lastHand;
        if (v.top != lastTop) {
            topKey++;
            lastTop = v.top;
        }
        lastHand = v.hand.length;
        pile.begin();
        Glide.Pose top = pile.at(topKey, right, PILE_Y, Phone.W / 2f - PILE_W / 2, mineFlew ? 320 : 60, true, !mineFlew);
        final int topCard = v.top;
        Glide.draw(g, top, PILE_W, PILE_H, (gg, x, y) -> CardArt.uuno(gg, topCard, x, y, PILE_W, PILE_H, false),
                (gg, x, y) -> CardArt.uunoBack(gg, x, y, PILE_W, PILE_H));
        pile.end();
        if (v.colour >= 0) {
            String named = colourName(v.colour);
            float x = right + PILE_W / 2 - (Draw.font().width(named) + 11) / 2f;
            Draw.circle(g, x + 4, PILE_Y + PILE_H + 9, 4, CardArt.COLOURS[v.colour]);
            Draw.text(g, named, x + 11, PILE_Y + PILE_H + 5, WHITE);
        }
        // The way the turn goes, as the others sit along the top.
        if (v.seats > 2) Draw.centered(g, v.dir > 0 ? ">>>" : "<<<", Phone.W / 2f, PILE_Y + PILE_H / 2 - 4, SOFT);

        line(g, news(v), 212, SOFT);
        if (v.shown.length > 0) {
            float step = Math.min(22, (Phone.W - 32f) / v.shown.length);
            float x = Phone.W / 2f - (step * (v.shown.length - 1) + 20) / 2;
            for (int i = 0; i < v.shown.length; i++) CardArt.uuno(g, v.shown[i], x + i * step, 224, 20, 30, false);
        }

        if (!v.over()) {
            line(g, status(v), 262, mine ? GREEN : ORANGE);
            if (mine && v.phase == UnoRules.DRAWN) blue(g, mx, my, button(0, 1, ANSWER_Y), tr("uphone.uno.keep"));
            if (mine && v.phase == UnoRules.ANSWER) {
                blue(g, mx, my, button(0, 2, ANSWER_Y), tr("uphone.uno.take_four"));
                float[] b = button(1, 2, ANSWER_Y);
                pill(g, b, on(mx, my, b) ? 0xFF9C2A30 : 0xFF7A1F24, tr("uphone.uno.challenge"), WHITE);
            }
            float[] call = button(0, 2, CALL_Y);
            if (v.canCall) pill(g, call, on(mx, my, call) ? 0xFFFFDF6B : GOLD, "UNO!", 0xFF201800);
            else grey(g, call, "UNO!");
            float[] snatch = button(1, 2, CALL_Y);
            if (v.exposed >= 0 && v.exposed != v.me) {
                pill(g, snatch, on(mx, my, snatch) ? 0xFFFF6C72 : 0xFFD63A3F, tr("uphone.uno.catch"), WHITE);
            } else {
                grey(g, snatch, tr("uphone.uno.catch"));
            }
        }

        float[][] at = hand(v.hand.length);
        int chosen = wild(v);
        // Cards come from the pile and turn over on the way; the ones played slide to the pile.
        glide.begin();
        int[] seen = new int[256];
        for (int i = 0; i < v.hand.length; i++) {
            int kind = v.hand[i] & 0xFF; // two of a kind are told apart by their order
            Glide.Pose p = glide.at(1000 + kind * 8 + Math.min(7, seen[kind]++), at[i][0], at[i][1], drawPileX(), PILE_Y, true, true);
            p.y -= v.playable[i] == 1 ? 5 : 0;
            if (v.hand[i] == chosen && p.visible) Draw.roundRect(g, p.x - 2.5f, p.y - 2.5f, CARD_W + 5, CARD_H + 5, 7, GOLD);
            if (inHand(i)) continue; // in the hand of the mouse
            final int shownCard = v.hand[i];
            final boolean dim = mine && v.playable[i] != 1;
            Glide.draw(g, p, CARD_W, CARD_H, (gg, x, y) -> CardArt.uuno(gg, shownCard, x, y, CARD_W, CARD_H, dim),
                    (gg, x, y) -> CardArt.uunoBack(gg, x, y, CARD_W, CARD_H));
        }
        glide.end();

        if (naming(v)) {
            Draw.rect(g, 0, 108, Phone.W, 222, 0xF0101020);
            line(g, tr("uphone.uno.name_colour"), 138, WHITE);
            for (int i = 0; i < 4; i++) {
                float[] b = swatch(i);
                Draw.roundRect(g, b[0], b[1], b[2], b[3], 12, on(mx, my, b) ? Draw.mix(CardArt.COLOURS[i], WHITE, 0.25f) : CardArt.COLOURS[i]);
                Draw.centered(g, Draw.fit(colourName(i), b[2] - 4), b[0] + b[2] / 2, b[1] + b[3] / 2 - 4, WHITE);
            }
            if (wild >= 0) blue(g, mx, my, button(0, 1, CALL_Y - 12), tr("uphone.battle.cancel"));
        }

        if (v.over()) {
            String title = v.matchOver ? v.winner == v.me ? tr("uphone.game.won") : tr("uphone.uno.match_lost")
                    : tr(v.winner == v.me ? "uphone.uno.round_won" : "uphone.uno.round_over");
            result(g, mx, my, title, resultLines(v), tr(v.matchOver ? "uphone.game.again" : "uphone.uno.next_round"), v.winner == v.me);
        }
    }
}
