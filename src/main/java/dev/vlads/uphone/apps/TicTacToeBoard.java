package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Noughts and crosses: cells 0..8 along the rows, crosses are side 0. A move is {cell}. */
final class TicTacToeBoard implements DuelBoard {
    private static final int[][] LINES = {{0, 1, 2}, {3, 4, 5}, {6, 7, 8}, {0, 3, 6}, {1, 4, 7}, {2, 5, 8}, {0, 4, 8}, {2, 4, 6}};

    private final int[] cells = new int[9]; // 0 empty, 1 a cross, 2 a nought
    private int moves, outcome = -1;
    private int[] line;
    private int last = -1;

    int mark(int cell) {
        return cells[cell];
    }

    /** The three in a row that won, or null. */
    int[] line() {
        return line;
    }

    int last() {
        return last;
    }

    @Override
    public int turn() {
        return moves % 2;
    }

    @Override
    public int outcome() {
        return outcome;
    }

    @Override
    public boolean play(int[] move) {
        if (outcome >= 0 || move.length != 1 || move[0] < 0 || move[0] >= 9 || cells[move[0]] != 0) return false;
        int side = turn();
        last = move[0];
        cells[last] = side + 1;
        moves++;
        for (int[] l : LINES) {
            if (cells[l[0]] == side + 1 && cells[l[1]] == side + 1 && cells[l[2]] == side + 1) {
                line = l;
                outcome = side;
            }
        }
        if (outcome < 0 && moves == 9) outcome = DRAW;
        return true;
    }

    /** Wins when it can and mostly stops the other from winning; now and then it plays anywhere, to be beaten. */
    @Override
    public int[] think(Random random) {
        int mine = turn() + 1;
        int cell = finishing(mine);
        if (cell < 0 && random.nextInt(5) > 0) cell = finishing(3 - mine);
        if (cell < 0 && random.nextInt(4) > 0) {
            if (cells[4] == 0) cell = 4;
            else cell = any(random, 0, 2, 6, 8);
        }
        if (cell < 0) cell = any(random, 0, 1, 2, 3, 4, 5, 6, 7, 8);
        return new int[]{cell};
    }

    /** The empty cell that would make three of that mark, or -1. */
    private int finishing(int mark) {
        for (int[] l : LINES) {
            int have = 0, free = -1;
            for (int c : l) {
                if (cells[c] == mark) have++;
                else if (cells[c] == 0) free = c;
            }
            if (have == 2 && free >= 0) return free;
        }
        return -1;
    }

    private int any(Random random, int... from) {
        List<Integer> free = new ArrayList<>();
        for (int c : from) if (cells[c] == 0) free.add(c);
        return free.isEmpty() ? -1 : free.get(random.nextInt(free.size()));
    }
}
