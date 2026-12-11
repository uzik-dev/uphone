package dev.vlads.uphone.apps;

import java.util.Random;

/**
 * The rules of a game of two taking turns, as {@link DuelApp} plays it. A move is a cell of 0..99 followed by up to four
 * more numbers of the same range: what a "game" frame of the relay can carry.
 */
interface DuelBoard {
    int DRAW = 2;

    /** Whose move it is: 0 the side that began the game, 1 the other. */
    int turn();

    /** -1 while the game goes on, then the winner (0 or 1) or {@link #DRAW}. */
    int outcome();

    /** Makes a move of the side to move; false, with nothing changed, when it is against the rules. */
    boolean play(int[] move);

    /** The move the built-in opponent makes for the side to move; only while the game goes on. */
    int[] think(Random random);

    /** The lang key of what the side to move must know ("check"), or empty. */
    default String warning() {
        return "";
    }

    /** The lang key of how the game came to its end, or empty. */
    default String reason() {
        return "";
    }
}
