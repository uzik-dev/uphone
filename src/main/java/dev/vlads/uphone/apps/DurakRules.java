package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Durak with throwing in, 36 cards. A card is suit * 9 + rank, ranks from six to ace. In a bout the attacker leads,
 * the others may add cards of the ranks on the table, and the defender beats each or takes them all.
 */
final class DurakRules extends CardRules {
    static final int ATTACK = 1, BEAT = 2, TAKE = 3, PASS = 4;
    static final int RANKS = 9, CARDS = 36, HAND = 6;
    /** How the last bout ended. */
    static final int NONE = 0, TOOK = 1, DONE = 2;
    /** {@link #loser} while the game goes on, and when nobody is left holding cards. */
    static final int PLAYING = -2, DRAW = -1;

    final List<List<Integer>> hands = new ArrayList<>();
    /** The cards not dealt; they are drawn from the end, and the first is the trump shown under the pile. */
    final List<Integer> deck = new ArrayList<>();
    final int trump;
    int discarded;
    /** The table: each attacking card and what beat it, or -1. */
    final int[] attack = new int[HAND], defence = new int[HAND];
    int pairs;
    int attacker, defender;
    /** How many cards may attack in this bout: six, and no more than the defender held when it began. */
    int limit;
    boolean taking;
    /** A bit for each seat that has said it adds nothing, since the last card was put down. */
    private int passed;
    int loser = PLAYING;
    private int event = NONE, eventSeat;
    private int boutSince, cardSince;

    DurakRules(int seats, Random random) {
        super(seats);
        for (int c = 0; c < CARDS; c++) deck.add(c);
        Collections.shuffle(deck, random);
        trump = suit(deck.get(0));
        for (int s = 0; s < seats; s++) hands.add(new ArrayList<>());
        for (int i = 0; i < HAND; i++) {
            for (int s = 0; s < seats; s++) hands.get(s).add(deck.remove(deck.size() - 1));
        }
        // The lowest trump begins; with none dealt, anyone.
        int first = random.nextInt(seats), low = RANKS;
        for (int s = 0; s < seats; s++) {
            for (int c : hands.get(s)) {
                if (suit(c) == trump && rank(c) < low) {
                    low = rank(c);
                    first = s;
                }
            }
        }
        bout(first);
    }

    static int rank(int card) {
        return card % RANKS;
    }

    static int suit(int card) {
        return card / RANKS;
    }

    static boolean beats(int card, int attack, int trump) {
        if (suit(card) == suit(attack)) return rank(card) > rank(attack);
        return suit(card) == trump;
    }

    private void bout(int first) {
        attacker = first;
        defender = after(first);
        limit = Math.min(HAND, hands.get(defender).size());
        pairs = 0;
        passed = 0;
        taking = false;
        boutSince = cardSince = version;
    }

    /** The next seat round the table that still holds cards. */
    private int after(int seat) {
        for (int i = 1; i <= seats; i++) {
            int s = (seat + i) % seats;
            if (!hands.get(s).isEmpty()) return s;
        }
        return seat;
    }

    private int unbeaten() {
        int n = 0;
        for (int i = 0; i < pairs; i++) if (defence[i] < 0) n++;
        return n;
    }

    private boolean onTable(int rank) {
        for (int i = 0; i < pairs; i++) {
            if (rank(attack[i]) == rank || defence[i] >= 0 && rank(defence[i]) == rank) return true;
        }
        return false;
    }

    boolean canAttack(int seat, int card) {
        if (over() || seat == defender || !hands.get(seat).contains(card)) return false;
        if (pairs == 0) return seat == attacker;
        return pairs < limit && onTable(rank(card));
    }

    /** The place on the table that card would beat, or -1. */
    private boolean canBeat(int seat, int card, int place) {
        return !over() && seat == defender && !taking && place >= 0 && place < pairs && defence[place] < 0
                && hands.get(seat).contains(card) && beats(card, attack[place], trump);
    }

    boolean canTake(int seat) {
        return !over() && seat == defender && !taking && unbeaten() > 0;
    }

    /** "Nothing more from me": asked of an attacker once the defender has answered or is taking. */
    boolean canPass(int seat) {
        return !over() && seat != defender && pairs > 0 && (taking || unbeaten() == 0)
                && !hands.get(seat).isEmpty() && (passed & 1 << seat) == 0;
    }

    private boolean canThrow(int seat) {
        if (seat == defender || pairs >= limit) return false;
        for (int c : hands.get(seat)) if (onTable(rank(c))) return true;
        return false;
    }

    @Override
    boolean play(int seat, int[] move) {
        if (over() || seat < 0 || seat >= seats || move == null || move.length == 0) return false;
        switch (move[0]) {
            case ATTACK -> {
                if (move.length != 2 || !canAttack(seat, move[1])) return false;
                version++;
                hands.get(seat).remove(Integer.valueOf(move[1]));
                attack[pairs] = move[1];
                defence[pairs] = -1;
                pairs++;
                passed = 0;
                cardSince = version;
            }
            case BEAT -> {
                if (move.length != 3 || !canBeat(seat, move[1], move[2])) return false;
                version++;
                hands.get(seat).remove(Integer.valueOf(move[1]));
                defence[move[2]] = move[1];
                passed = 0;
                cardSince = version;
            }
            case TAKE -> {
                if (move.length != 1 || !canTake(seat)) return false;
                version++;
                taking = true;
                passed = 0;
                cardSince = version;
            }
            case PASS -> {
                if (move.length != 1 || !canPass(seat)) return false;
                version++;
                passed |= 1 << seat;
            }
            default -> {
                return false;
            }
        }
        settle();
        return true;
    }

    /** Ends the bout once nothing more can come of it. */
    private void settle() {
        if (pairs == 0 || !taking && unbeaten() > 0) return;
        for (int s = 0; s < seats; s++) {
            if (canThrow(s) && (passed & 1 << s) == 0) return;
        }
        boolean took = taking;
        for (int i = 0; i < pairs; i++) {
            int[] both = {attack[i], defence[i]};
            for (int c : both) {
                if (c < 0) continue;
                if (took) hands.get(defender).add(c);
                else discarded++;
            }
        }
        pairs = 0;
        event = took ? TOOK : DONE;
        eventSeat = defender;
        // The attacker draws first, then the others round the table, the defender last.
        refill(attacker);
        for (int i = 1; i < seats; i++) {
            int s = (attacker + i) % seats;
            if (s != defender) refill(s);
        }
        refill(defender);
        int holding = 0, last = DRAW;
        for (int s = 0; s < seats; s++) {
            if (!hands.get(s).isEmpty()) {
                holding++;
                last = s;
            }
        }
        if (deck.isEmpty() && holding <= 1) {
            loser = last;
            taking = false;
            return;
        }
        // A defender who beat everything attacks next; one who took is passed over.
        bout(took || hands.get(defender).isEmpty() ? after(defender) : defender);
    }

    private void refill(int seat) {
        while (hands.get(seat).size() < HAND && !deck.isEmpty()) hands.get(seat).add(deck.remove(deck.size() - 1));
    }

    @Override
    int since(int[] move) {
        // A card is checked against the table as it is; "take" and "nothing more" only make sense having seen it.
        return move.length > 0 && (move[0] == ATTACK || move[0] == BEAT) ? boutSince : cardSince;
    }

    @Override
    boolean waitsFor(int seat) {
        if (over()) return false;
        if (seat == defender) return !taking && unbeaten() > 0;
        if (pairs == 0) return seat == attacker;
        return canPass(seat) && canThrow(seat);
    }

    @Override
    boolean over() {
        return loser != PLAYING;
    }

    /** How dear a card is to part with. */
    private int worth(int card) {
        return rank(card) + (suit(card) == trump ? RANKS : 0);
    }

    @Override
    int[] think(int seat, Random random) {
        if (!waitsFor(seat)) return null;
        List<Integer> hand = hands.get(seat);
        if (seat == defender) {
            // The strongest of the cards to be beaten is seen to first, each with the cheapest card that can.
            int place = -1;
            for (int i = 0; i < pairs; i++) {
                if (defence[i] < 0 && (place < 0 || worth(attack[i]) > worth(attack[place]))) place = i;
            }
            int best = -1;
            for (int c : hand) if (beats(c, attack[place], trump) && (best < 0 || worth(c) < worth(best))) best = c;
            // A high trump is not spent on a small card while there is still a pile to draw from.
            boolean dear = best >= 0 && deck.size() > 6 && pairs == 1 && suit(attack[place]) != trump
                    && worth(best) >= RANKS + 6;
            return best < 0 || dear ? new int[]{TAKE} : new int[]{BEAT, best, place};
        }
        int best = -1;
        for (int c : hand) {
            if (!canAttack(seat, c)) continue;
            if (pairs > 0 && suit(c) == trump && !deck.isEmpty()) continue; // trumps are not thrown in early
            if (best < 0 || worth(c) < worth(best) || worth(c) == worth(best) && random.nextBoolean()) best = c;
        }
        // Without a pile, now and then any card: two phones must not go round the same cards for ever.
        if (pairs == 0 && deck.isEmpty() && random.nextInt(5) == 0) best = hand.get(random.nextInt(hand.size()));
        return best < 0 ? new int[]{PASS} : new int[]{ATTACK, best};
    }

    // ---- what a seat sees ----

    @Override
    int[] view(int seat) {
        List<Integer> v = new ArrayList<>();
        int flags = (canTake(seat) ? 1 : 0) | (canPass(seat) ? 2 : 0) | (waitsFor(seat) ? 4 : 0);
        put(v, version, seats, seat, trump, deck.isEmpty() ? -1 : deck.get(0), deck.size(), attacker, defender,
                taking ? 1 : 0, loser, event, eventSeat, flags);
        for (List<Integer> h : hands) v.add(h.size());
        v.add(pairs);
        for (int i = 0; i < pairs; i++) put(v, attack[i], defence[i]);
        List<Integer> hand = new ArrayList<>(hands.get(seat));
        hand.sort((a, b) -> suit(a) == suit(b) ? rank(a) - rank(b)
                : suit(a) == trump ? 1 : suit(b) == trump ? -1 : suit(a) - suit(b));
        v.add(hand.size());
        v.addAll(hand);
        for (int c : hand) {
            boolean ok = canAttack(seat, c);
            for (int i = 0; i < pairs && !ok; i++) ok = canBeat(seat, c, i);
            v.add(ok ? 1 : 0);
        }
        return array(v);
    }

    /** The numbers of {@link #view} by name; null when they are no view of this game. */
    static final class View {
        int version, seats, me, trump, trumpCard, deck, attacker, defender, loser, event, eventSeat;
        boolean taking, canTake, canPass, myTurn;
        int[] counts, attack, defence, hand, playable;

        static View read(int[] data) {
            if (data == null) return null;
            Reader r = new Reader(data);
            View v = new View();
            v.version = r.next(0, Integer.MAX_VALUE);
            v.seats = r.next(2, MAX_SEATS);
            v.me = r.next(0, v.seats - 1);
            v.trump = r.next(0, 3);
            v.trumpCard = r.next(-1, CARDS - 1);
            v.deck = r.next(0, CARDS);
            v.attacker = r.next(0, v.seats - 1);
            v.defender = r.next(0, v.seats - 1);
            v.taking = r.next(0, 1) == 1;
            v.loser = r.next(PLAYING, v.seats - 1);
            v.event = r.next(NONE, DONE);
            v.eventSeat = r.next(0, v.seats - 1);
            int flags = r.next(0, 7);
            v.canTake = (flags & 1) != 0;
            v.canPass = (flags & 2) != 0;
            v.myTurn = (flags & 4) != 0;
            v.counts = r.list(v.seats, 0, CARDS);
            int pairs = r.next(0, HAND);
            v.attack = new int[pairs];
            v.defence = new int[pairs];
            for (int i = 0; i < pairs; i++) {
                v.attack[i] = r.next(0, CARDS - 1);
                v.defence[i] = r.next(-1, CARDS - 1);
            }
            int n = r.next(0, CARDS);
            v.hand = r.list(n, 0, CARDS - 1);
            v.playable = r.list(n, 0, 1);
            return r.done() ? v : null;
        }

        boolean over() {
            return loser != PLAYING;
        }
    }
}
