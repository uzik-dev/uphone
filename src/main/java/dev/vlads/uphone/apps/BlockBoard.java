package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The rules of the block puzzle: an 8×8 board, three pieces at a time, full rows and columns clear, a piece never
 * turns. No game classes here, so it saves with Gson and can be checked with plain Java.
 */
final class BlockBoard {
    static final int N = 8, COLORS = 6, CLEAN_BONUS = 300;
    private static final String[] FAMILIES = {"1", "11", "111", "1111", "11111", "11/11", "111/111/111", "111/111",
            "11/10", "111/100", "111/001", "111/010", "110/011", "011/110", "10/01", "100/010/001"};
    /** How often each family is dealt: single cells and diagonals are rare. */
    private static final int[] WEIGHTS = {1, 4, 5, 4, 2, 5, 2, 4, 5, 3, 3, 3, 3, 3, 1, 1};
    /** Every turn of every family; each piece is a list of {row, column}. */
    static final List<List<int[][]>> SHAPES = shapes();

    final int[][] cells = new int[N][N]; // 0 empty, else a colour 1..COLORS
    /** Family and turn of the three pieces on offer; family -1 once the piece is placed. */
    final int[][] tray = {{-1, 0, 0}, {-1, 0, 0}, {-1, 0, 0}};
    int score, best, combo, misses;

    /** What one placement did. */
    record Move(int points, List<int[]> cleared, int lines, boolean clean) {
    }

    private static List<List<int[][]>> shapes() {
        List<List<int[][]>> all = new ArrayList<>();
        for (String family : FAMILIES) {
            List<String> turns = new ArrayList<>();
            String s = family;
            for (int i = 0; i < 4; i++) {
                if (!turns.contains(s)) turns.add(s);
                s = rotate(s);
            }
            List<int[][]> out = new ArrayList<>();
            for (String t : turns) {
                List<int[]> list = new ArrayList<>();
                String[] rows = t.split("/");
                for (int r = 0; r < rows.length; r++)
                    for (int c = 0; c < rows[r].length(); c++) if (rows[r].charAt(c) == '1') list.add(new int[]{r, c});
                out.add(list.toArray(new int[0][]));
            }
            all.add(out);
        }
        return all;
    }

    private static String rotate(String s) {
        String[] rows = s.split("/");
        StringBuilder out = new StringBuilder();
        for (int c = 0; c < rows[0].length(); c++) {
            if (c > 0) out.append('/');
            for (int r = rows.length - 1; r >= 0; r--) out.append(rows[r].charAt(c));
        }
        return out.toString();
    }

    /** The cells of the piece in this tray slot, or null once it has been placed. */
    int[][] piece(int slot) {
        return tray[slot][0] < 0 ? null : SHAPES.get(tray[slot][0]).get(tray[slot][1]);
    }

    static int rows(int[][] piece) {
        int n = 0;
        for (int[] p : piece) n = Math.max(n, p[0] + 1);
        return n;
    }

    static int cols(int[][] piece) {
        int n = 0;
        for (int[] p : piece) n = Math.max(n, p[1] + 1);
        return n;
    }

    boolean fits(int[][] piece, int row, int col) {
        for (int[] p : piece) {
            int r = row + p[0], c = col + p[1];
            if (r < 0 || c < 0 || r >= N || c >= N || cells[r][c] != 0) return false;
        }
        return true;
    }

    boolean fitsAnywhere(int[][] piece) {
        for (int r = 0; r < N; r++) for (int c = 0; c < N; c++) if (fits(piece, r, c)) return true;
        return false;
    }

    /** No piece left on offer fits anywhere. */
    boolean over() {
        boolean any = false;
        for (int i = 0; i < 3; i++) {
            int[][] p = piece(i);
            if (p == null) continue;
            if (fitsAnywhere(p)) return false;
            any = true;
        }
        return any;
    }

    boolean empty() {
        return piece(0) == null && piece(1) == null && piece(2) == null;
    }

    /** Three new pieces; at least one of them fits whenever the board allows it. */
    void deal(Random random) {
        int total = 0;
        for (int w : WEIGHTS) total += w;
        for (int attempt = 0; attempt < 40; attempt++) {
            boolean ok = false;
            for (int i = 0; i < 3; i++) {
                int pick = random.nextInt(total), f = 0;
                while (pick >= WEIGHTS[f]) pick -= WEIGHTS[f++];
                tray[i] = new int[]{f, random.nextInt(SHAPES.get(f).size()), 1 + random.nextInt(COLORS)};
                ok |= fitsAnywhere(piece(i));
            }
            if (ok) return;
        }
    }

    /** Puts the piece of a slot at row, col and clears what is full. Returns null when it does not fit. */
    Move place(int slot, int row, int col) {
        int[][] piece = piece(slot);
        if (piece == null || !fits(piece, row, col)) return null;
        for (int[] p : piece) cells[row + p[0]][col + p[1]] = tray[slot][2];
        tray[slot] = new int[]{-1, 0, 0};

        List<Integer> fullRows = new ArrayList<>(), fullCols = new ArrayList<>();
        for (int i = 0; i < N; i++) {
            boolean r = true, c = true;
            for (int j = 0; j < N; j++) {
                r &= cells[i][j] != 0;
                c &= cells[j][i] != 0;
            }
            if (r) fullRows.add(i);
            if (c) fullCols.add(i);
        }
        List<int[]> cleared = new ArrayList<>(); // {row, col, colour}
        for (int r = 0; r < N; r++)
            for (int c = 0; c < N; c++)
                if (fullRows.contains(r) || fullCols.contains(c)) cleared.add(new int[]{r, c, cells[r][c]});
        for (int[] c : cleared) cells[c[0]][c[1]] = 0;

        int lines = fullRows.size() + fullCols.size();
        int points = piece.length;
        boolean clean = false;
        if (lines > 0) {
            combo++;
            misses = 0;
            points += 10 * lines * (lines + 1) / 2 * combo;
            clean = true;
            for (int[] r : cells) for (int v : r) clean &= v == 0;
            if (clean) points += CLEAN_BONUS;
        } else if (++misses >= 3) {
            combo = 0; // a combo survives two placements without a line
        }
        score += points;
        best = Math.max(best, score);
        return new Move(points, cleared, lines, clean);
    }

    /** True when a saved game read from disk can be played. */
    boolean valid() {
        if (cells.length != N || tray.length != 3) return false;
        for (int[] row : cells) {
            if (row == null || row.length != N) return false;
            for (int v : row) if (v < 0 || v > COLORS) return false;
        }
        for (int[] t : tray) {
            if (t == null || t.length != 3 || t[0] >= SHAPES.size()) return false;
            if (t[0] >= 0 && (t[1] < 0 || t[1] >= SHAPES.get(t[0]).size() || t[2] < 1 || t[2] > COLORS)) return false;
        }
        return true;
    }
}
