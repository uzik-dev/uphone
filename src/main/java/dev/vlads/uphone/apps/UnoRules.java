package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * UUNO, by the official rules of the game it is a parody of, played to {@link #GOAL} points. 108 cards: 0..99 are the
 * four colours, 25 each (a zero, two of one to nine, two each of skip, reverse and draw two), 100..103 are wild and
 * 104..107 wild draw four.
 */
final class UnoRules extends CardRules {
    static final int PLAY = 1, DRAW = 2, KEEP = 3, CALL = 4, CATCH = 5, CHALLENGE = 6, ACCEPT = 7, COLOUR = 8;
    static final int CARDS = 108, HAND = 7, GOAL = 500;
    /** What a card shows, after the numbers 0..9. */
    static final int SKIP = 10, REVERSE = 11, TWO = 12, WILD = 13, FOUR = 14;
    /** The turn as usual; a drawn card to play or keep; a draw four to answer; a colour to name; the round over. */
    static final int TURN = 0, DRAWN = 1, ANSWER = 2, NAME = 3, ROUND_OVER = 4;
    static final int NONE = 0, PLAYED = 1, DREW = 2, KEPT = 3, CAUGHT = 4, BLUFF = 5, HONEST = 6, TOOK = 7, CALLED = 8,
            NAMED = 9;

    private final Random random;
    /** Drawn from the end. */
    final List<Integer> pile = new ArrayList<>();
    /** The card in play is the last. */
    final List<Integer> discard = new ArrayList<>();
    final List<List<Integer>> hands = new ArrayList<>();
    final int[] scores;
    int dealer, turn, dir = 1, phase;
    /** The colour to follow: of the card in play, or the one named with a wild; -1 before the first is named. */
    int colour;
    int round, winner = -1, points;
    /** The card just drawn, which may be played at once. */
    private int drawn = -1;
    /** Said "UUNO!" ahead of playing the next to last card. */
    private final boolean[] declared;
    /** Who has one card and did not say so, until the next player begins; or -1. */
    int exposed = -1;
    /** Who played the draw four being answered, and whether they had the colour. */
    private int offender;
    private boolean bluff;
    /** The hand a challenger was shown, and who that was. */
    private final List<Integer> shown = new ArrayList<>();
    private int shownTo = -1;
    private int event = NONE, eventSeat, eventArg;
    private int turnSince, exposedSince, roundSince;

    UnoRules(int seats, Random random) {
        super(seats);
        this.random = random;
        scores = new int[seats];
        declared = new boolean[seats];
        for (int s = 0; s < seats; s++) hands.add(new ArrayList<>());
        dealer = random.nextInt(seats);
        deal();
    }

    static int colour(int card) {
        return card < 100 ? card / 25 : -1;
    }

    static int value(int card) {
        if (card >= 100) return card < 104 ? WILD : FOUR;
        int i = card % 25;
        if (i == 0) return 0;
        if (i <= 18) return (i + 1) / 2;
        return i <= 20 ? SKIP : i <= 22 ? REVERSE : TWO;
    }

    static int points(int card) {
        int v = value(card);
        return v <= 9 ? v : v <= TWO ? 20 : 50;
    }

    private void deal() {
        round++;
        pile.clear();
        discard.clear();
        for (List<Integer> h : hands) h.clear();
        for (int c = 0; c < CARDS; c++) pile.add(c);
        Collections.shuffle(pile, random);
        for (int i = 0; i < HAND; i++) {
            for (List<Integer> h : hands) h.add(pile.remove(pile.size() - 1));
        }
        // A wild draw four cannot start the game: it goes back and another card is turned.
        while (value(pile.get(pile.size() - 1)) == FOUR) Collections.shuffle(pile, random);
        start(pile.remove(pile.size() - 1));
    }

    /** What the first card turned does. */
    void start(int first) {
        discard.add(first);
        colour = colour(first);
        dir = 1;
        phase = TURN;
        winner = -1;
        points = 0;
        drawn = -1;
        exposed = -1;
        shownTo = -1;
        shown.clear();
        event = NONE;
        eventSeat = dealer;
        for (int s = 0; s < seats; s++) declared[s] = false;
        turn = step(dealer, 1);
        switch (value(first)) {
            case WILD -> phase = NAME;
            case TWO -> {
                give(turn, 2);
                turn = step(turn, 1);
            }
            case SKIP -> turn = step(turn, 1);
            case REVERSE -> {
                dir = -1;
                turn = dealer;
            }
            default -> {
            }
        }
        turnSince = exposedSince = roundSince = version;
    }

    private int step(int seat, int places) {
        return Math.floorMod(seat + places * dir, seats);
    }

    /** Cards from the pile to a hand; the discards are shuffled into a new pile when it runs out. */
    private int give(int seat, int count) {
        int last = -1;
        for (int i = 0; i < count; i++) {
            if (pile.isEmpty() && discard.size() > 1) {
                int top = discard.remove(discard.size() - 1);
                pile.addAll(discard);
                discard.clear();
                discard.add(top);
                Collections.shuffle(pile, random);
            }
            if (pile.isEmpty()) break; // every card is in somebody's hand
            last = pile.remove(pile.size() - 1);
            hands.get(seat).add(last);
        }
        if (last >= 0) {
            declared[seat] = false;
            if (exposed == seat) exposed = -1;
        }
        return last;
    }

    int top() {
        return discard.get(discard.size() - 1);
    }

    boolean fits(int card) {
        if (card >= 100) return true;
        int top = top();
        return colour(card) == colour || top < 100 && value(card) == value(top);
    }

    private boolean canPlay(int seat, int card) {
        if (seat != turn || phase != TURN && phase != DRAWN || phase == DRAWN && card != drawn) return false;
        return hands.get(seat).contains(card) && fits(card);
    }

    boolean canCall(int seat) {
        if (over()) return false;
        if (exposed == seat) return true;
        return seat == turn && (phase == TURN || phase == DRAWN) && hands.get(seat).size() == 2 && !declared[seat];
    }

    @Override
    boolean play(int seat, int[] move) {
        if (over() || seat < 0 || seat >= seats || move == null || move.length == 0) return false;
        switch (move[0]) {
            case PLAY -> {
                if (move.length != 3 || !canPlay(seat, move[1])) return false;
                if (move[1] >= 100 && (move[2] < 0 || move[2] > 3)) return false;
                begin();
                put(seat, move[1], move[2]);
            }
            case DRAW -> {
                if (move.length != 1 || seat != turn || phase != TURN) return false;
                begin();
                int card = give(seat, 1);
                event = DREW;
                eventSeat = seat;
                eventArg = card < 0 ? 0 : 1;
                if (card >= 0 && fits(card)) {
                    phase = DRAWN;
                    drawn = card;
                } else {
                    pass(1);
                }
            }
            case KEEP -> {
                if (move.length != 1 || seat != turn || phase != DRAWN) return false;
                begin();
                event = KEPT;
                eventSeat = seat;
                pass(1);
            }
            case CALL -> {
                if (move.length != 1 || !canCall(seat)) return false;
                version++;
                if (exposed == seat) exposed = -1;
                else declared[seat] = true;
                event = CALLED;
                eventSeat = seat;
            }
            case CATCH -> {
                if (move.length != 2 || exposed < 0 || move[1] != exposed || seat == exposed) return false;
                version++;
                int who = exposed;
                give(who, 2);
                exposed = -1;
                event = CAUGHT;
                eventSeat = who;
                eventArg = seat;
            }
            case CHALLENGE -> {
                if (move.length != 1 || seat != turn || phase != ANSWER) return false;
                begin();
                shown.clear();
                shown.addAll(hands.get(offender));
                shownTo = seat;
                eventArg = seat;
                if (bluff) {
                    give(offender, 4);
                    event = BLUFF;
                    eventSeat = offender;
                    phase = TURN; // the challenger takes their turn, on the colour that was named
                } else {
                    give(seat, 6);
                    event = HONEST;
                    eventSeat = offender;
                    pass(1);
                }
            }
            case ACCEPT -> {
                if (move.length != 1 || seat != turn || phase != ANSWER) return false;
                begin();
                give(seat, 4);
                event = TOOK;
                eventSeat = seat;
                eventArg = 4;
                pass(1);
            }
            case COLOUR -> {
                if (move.length != 2 || seat != turn || phase != NAME || move[1] < 0 || move[1] > 3) return false;
                version++;
                colour = move[1];
                phase = TURN;
                turnSince = version;
                event = NAMED;
                eventSeat = seat;
                eventArg = colour;
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** The player whose turn it is begins it: too late now to catch the one before. */
    private void begin() {
        version++;
        turnSince = version;
        exposed = -1;
        if (shownTo == turn) shownTo = -1;
    }

    private void pass(int places) {
        turn = step(turn, places);
        phase = TURN;
        drawn = -1;
    }

    private void put(int seat, int card, int named) {
        boolean had = false; // a card of the colour in hand, which forbids a draw four
        for (int c : hands.get(seat)) if (colour(c) == colour) had = true;
        hands.get(seat).remove(Integer.valueOf(card));
        discard.add(card);
        colour = card >= 100 ? named : colour(card);
        event = PLAYED;
        eventSeat = seat;
        eventArg = card;
        int value = value(card);
        if (hands.get(seat).size() == 1 && !declared[seat]) {
            exposed = seat;
            exposedSince = version;
        }
        declared[seat] = false;
        if (hands.get(seat).isEmpty()) {
            // The last card still makes the next player draw, before the hands are counted.
            if (value == TWO || value == FOUR) give(step(seat, 1), value == TWO ? 2 : 4);
            win(seat);
            return;
        }
        switch (value) {
            case SKIP -> pass(2);
            case REVERSE -> {
                if (seats == 2) {
                    pass(2); // for two it is a skip
                } else {
                    dir = -dir;
                    pass(1);
                }
            }
            case TWO -> {
                give(step(seat, 1), 2);
                pass(2);
            }
            case FOUR -> {
                offender = seat;
                bluff = had;
                pass(1);
                phase = ANSWER;
            }
            default -> pass(1);
        }
    }

    private void win(int seat) {
        winner = seat;
        points = 0;
        for (List<Integer> h : hands) for (int c : h) points += points(c);
        scores[seat] += points;
        phase = ROUND_OVER;
        drawn = -1;
        exposed = -1;
        shownTo = -1;
    }

    @Override
    boolean over() {
        return phase == ROUND_OVER;
    }

    @Override
    boolean matchOver() {
        return over() && scores[winner] >= GOAL;
    }

    @Override
    void next() {
        if (!over() || matchOver()) return;
        version++;
        dealer = (dealer + 1) % seats;
        deal();
    }

    @Override
    int since(int[] move) {
        int what = move.length > 0 ? move[0] : 0;
        return what == CATCH ? exposedSince : what == CALL ? roundSince : turnSince;
    }

    @Override
    boolean waitsFor(int seat) {
        return !over() && seat == turn;
    }

    @Override
    long pace() {
        return exposed >= 0 ? 2200 : 1100; // time to say it, or to catch the one who did not
    }

    @Override
    int[] think(int seat, Random random) {
        if (over()) return null;
        if (exposed >= 0 && exposed != seat && random.nextInt(10) < 6) return new int[]{CATCH, exposed};
        if (exposed == seat && random.nextInt(10) < 3) return new int[]{CALL};
        if (seat != turn) return null;
        List<Integer> hand = hands.get(seat);
        if (phase == NAME) return new int[]{COLOUR, favourite(hand, -1, random)};
        if (phase == ANSWER) {
            // The more cards the other holds, the likelier one of them is of the colour.
            return new int[]{random.nextInt(40) < Math.min(14, hands.get(offender).size() * 2) ? CHALLENGE : ACCEPT};
        }
        boolean has = false;
        for (int c : hand) if (colour(c) == colour) has = true;
        int best = -1, bestScore = Integer.MIN_VALUE;
        for (int c : hand) {
            if (!canPlay(seat, c)) continue;
            int score = (c >= 100 ? 0 : 100 + points(c)) + random.nextInt(8);
            if (value(c) == FOUR && has) {
                if (random.nextInt(6) != 0) continue;
                score = 200; // now and then it bluffs
            }
            if (score > bestScore) {
                best = c;
                bestScore = score;
            }
        }
        if (best < 0) return new int[]{phase == DRAWN ? KEEP : DRAW};
        if (hand.size() == 2 && !declared[seat] && random.nextInt(10) < 8) return new int[]{CALL};
        return new int[]{PLAY, best, best >= 100 ? favourite(hand, best, random) : 0};
    }

    /** The colour most of the hand is, leaving out the card about to go. */
    private static int favourite(List<Integer> hand, int without, Random random) {
        int[] count = new int[4];
        for (int c : hand) if (c != without && c < 100) count[colour(c)]++;
        int best = random.nextInt(4);
        for (int i = 0; i < 4; i++) if (count[i] > count[best]) best = i;
        return best;
    }

    // ---- what a seat sees ----

    @Override
    int[] view(int seat) {
        List<Integer> v = new ArrayList<>();
        int flags = (canCall(seat) ? 1 : 0) | (matchOver() ? 2 : 0);
        put(v, version, seats, seat, round, dealer, turn, dir < 0 ? 0 : 1, phase, top(), colour, pile.size(),
                seat == turn && phase == DRAWN ? drawn : -1, exposed, winner, points, event, eventSeat, eventArg, flags);
        for (int s : scores) v.add(s);
        for (List<Integer> h : hands) v.add(h.size());
        List<Integer> hand = new ArrayList<>(hands.get(seat));
        Collections.sort(hand);
        v.add(hand.size());
        v.addAll(hand);
        for (int c : hand) v.add(canPlay(seat, c) ? 1 : 0);
        if (shownTo == seat) {
            v.add(shown.size());
            v.addAll(shown);
        } else {
            v.add(0);
        }
        return array(v);
    }

    /** The numbers of {@link #view} by name; null when they are no view of this game. */
    static final class View {
        int version, seats, me, round, dealer, turn, dir, phase, top, colour, pile, drawn, exposed, winner, points;
        int event, eventSeat, eventArg;
        boolean canCall, matchOver;
        int[] scores, counts, hand, playable, shown;

        static View read(int[] data) {
            if (data == null) return null;
            Reader r = new Reader(data);
            View v = new View();
            v.version = r.next(0, Integer.MAX_VALUE);
            v.seats = r.next(2, MAX_SEATS);
            v.me = r.next(0, v.seats - 1);
            v.round = r.next(1, Integer.MAX_VALUE);
            v.dealer = r.next(0, v.seats - 1);
            v.turn = r.next(0, v.seats - 1);
            v.dir = r.next(0, 1) == 0 ? -1 : 1;
            v.phase = r.next(TURN, ROUND_OVER);
            v.top = r.next(0, CARDS - 1);
            v.colour = r.next(-1, 3);
            v.pile = r.next(0, CARDS);
            v.drawn = r.next(-1, CARDS - 1);
            v.exposed = r.next(-1, v.seats - 1);
            v.winner = r.next(-1, v.seats - 1);
            v.points = r.next(0, 100_000);
            v.event = r.next(NONE, NAMED);
            v.eventSeat = r.next(0, v.seats - 1);
            v.eventArg = r.next(0, CARDS - 1);
            int flags = r.next(0, 3);
            v.canCall = (flags & 1) != 0;
            v.matchOver = (flags & 2) != 0;
            v.scores = r.list(v.seats, 0, 100_000);
            v.counts = r.list(v.seats, 0, CARDS);
            int n = r.next(0, CARDS);
            v.hand = r.list(n, 0, CARDS - 1);
            v.playable = r.list(n, 0, 1);
            v.shown = r.list(r.next(0, CARDS), 0, CARDS - 1);
            // a round that is over has a winner
            return r.done() && (v.phase != ROUND_OVER || v.winner >= 0) ? v : null;
        }

        boolean over() {
            return phase == ROUND_OVER;
        }
    }
}
