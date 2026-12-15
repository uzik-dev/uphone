package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Sudoku with nothing of the game in it: a full grid, and a puzzle cut from it that has exactly one answer. */
public final class SudokuRules {
    private SudokuRules() {
    }

    /** A solved grid; 0 never appears. */
    public static int[][] solved(Random random) {
        int[][] grid = new int[9][9];
        fill(grid, random);
        return grid;
    }

    private static boolean fill(int[][] g, Random random) {
        int best = -1, bestCount = 10;
        for (int i = 0; i < 81; i++) {
            if (g[i / 9][i % 9] != 0) continue;
            int count = Integer.bitCount(options(g, i / 9, i % 9));
            if (count < bestCount) {
                best = i;
                bestCount = count;
                if (count <= 1) break;
            }
        }
        if (best < 0) return true;
        int r = best / 9, c = best % 9;
        List<Integer> digits = new ArrayList<>();
        for (int d = 1; d <= 9; d++) if ((options(g, r, c) & 1 << d) != 0) digits.add(d);
        Collections.shuffle(digits, random);
        for (int d : digits) {
            g[r][c] = d;
            if (fill(g, random)) return true;
        }
        g[r][c] = 0;
        return false;
    }

    /** The digits that may stand in a cell, a bit each (bit d for digit d). */
    static int options(int[][] g, int r, int c) {
        int used = 0;
        for (int i = 0; i < 9; i++) {
            used |= 1 << g[r][i] | 1 << g[i][c];
            used |= 1 << g[r / 3 * 3 + i / 3][c / 3 * 3 + i % 3];
        }
        return ~used & 0x3FE;
    }

    /** How many answers a grid has, counted up to {@code limit}. */
    public static int solutions(int[][] g, int limit) {
        int best = -1, bestCount = 10;
        for (int i = 0; i < 81; i++) {
            if (g[i / 9][i % 9] != 0) continue;
            int count = Integer.bitCount(options(g, i / 9, i % 9));
            if (count < bestCount) {
                best = i;
                bestCount = count;
                if (count <= 1) break;
            }
        }
        if (best < 0) return 1;
        int r = best / 9, c = best % 9, found = 0, mask = options(g, r, c);
        for (int d = 1; d <= 9 && found < limit; d++) {
            if ((mask & 1 << d) == 0) continue;
            g[r][c] = d;
            found += solutions(g, limit - found);
        }
        g[r][c] = 0;
        return found;
    }

    /** A puzzle with this many given digits (at least 17) and one answer, cut from a solved grid. */
    public static int[][] puzzle(int[][] solved, int clues, Random random) {
        int[][] g = new int[9][];
        for (int i = 0; i < 9; i++) g[i] = solved[i].clone();
        List<Integer> cells = new ArrayList<>();
        for (int i = 0; i < 81; i++) cells.add(i);
        Collections.shuffle(cells, random);
        int left = 81;
        for (int cell : cells) {
            if (left <= clues) break;
            int r = cell / 9, c = cell % 9, was = g[r][c];
            g[r][c] = 0;
            if (solutions(g, 2) != 1) g[r][c] = was;
            else left--;
        }
        return g;
    }

    /** No digit repeats in a row, a column or a box (empty cells are ignored). */
    public static boolean consistent(int[][] g) {
        for (int u = 0; u < 9; u++) {
            int row = 0, col = 0, box = 0;
            for (int i = 0; i < 9; i++) {
                int[] cells = {g[u][i], g[i][u], g[u / 3 * 3 + i / 3][u % 3 * 3 + i % 3]};
                for (int k = 0; k < 3; k++) {
                    if (cells[k] == 0) continue;
                    int bit = 1 << cells[k];
                    int seen = k == 0 ? row : k == 1 ? col : box;
                    if ((seen & bit) != 0) return false;
                    if (k == 0) row |= bit; else if (k == 1) col |= bit; else box |= bit;
                }
            }
        }
        return true;
    }
}
