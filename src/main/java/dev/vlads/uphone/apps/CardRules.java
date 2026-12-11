package dev.vlads.uphone.apps;

import java.util.List;
import java.util.Random;

/**
 * The rules of a card game for two to four, as {@link CardTable} runs it. A move is a few numbers: what is done, then
 * what with. Only the dealer's phone has one of these, with every card in it; the others get {@link #view}.
 * Plain Java: nothing of Minecraft here.
 */
abstract class CardRules {
    static final int MAX_SEATS = 4;

    final int seats;
    /** Goes up with every move that was taken. */
    int version;

    CardRules(int seats) {
        if (seats < 2 || seats > MAX_SEATS) throw new IllegalArgumentException("seats " + seats);
        this.seats = seats;
    }

    /** Makes the move if the rules allow it to that seat now. */
    abstract boolean play(int seat, int[] move);

    /** The oldest {@link #version} such a move may have been chosen at and still mean what it did. */
    abstract int since(int[] move);

    /** The seat is the one the game waits for. */
    abstract boolean waitsFor(int seat);

    /** What a player of the phone's in that seat does now, or null for nothing. Never null while it is waited for. */
    abstract int[] think(int seat, Random random);

    /** The game, or its round, is over. */
    abstract boolean over();

    /** After {@link #over}: true when the whole of it is, not only a round. */
    boolean matchOver() {
        return over();
    }

    /** The next round of a game that has them. */
    void next() {
    }

    /** How long the phone's players think now, in milliseconds. */
    long pace() {
        return 900;
    }

    /** All that this seat may know, as numbers. */
    abstract int[] view(int seat);

    static void put(List<Integer> to, int... values) {
        for (int v : values) to.add(v);
    }

    static int[] array(List<Integer> list) {
        int[] a = new int[list.size()];
        for (int i = 0; i < a.length; i++) a[i] = list.get(i);
        return a;
    }

    /** Reads the numbers of a view; anything out of bounds makes it {@link #bad}. */
    static final class Reader {
        private final int[] data;
        private int at;
        boolean bad;

        Reader(int[] data) {
            this.data = data;
        }

        int next(int min, int max) {
            if (at >= data.length || data[at] < min || data[at] > max) {
                bad = true;
                at++;
                return min;
            }
            return data[at++];
        }

        int[] list(int count, int min, int max) {
            int[] a = new int[count];
            for (int i = 0; i < count; i++) a[i] = next(min, max);
            return a;
        }

        boolean done() {
            return !bad && at == data.length;
        }
    }
}
