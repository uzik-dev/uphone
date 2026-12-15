package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Nonograms (Japanese crosswords) with nothing of the game in it. The pictures are made here, never copied: mirrored
 * blobs and bars that read as vases, hearts and towers. Only a picture whose numbers can be solved line by line, with no
 * guessing, is kept, so every puzzle has exactly one answer that can be found by thinking.
 */
public final class NonogramRules {
    private NonogramRules() {
    }

    /** The runs of filled cells in a line, as the numbers beside it; {@code [0]} for an empty one. */
    public static int[] runs(boolean[] line) {
        List<Integer> out = new ArrayList<>();
        int run = 0;
        for (boolean b : line) {
            if (b) run++;
            else if (run > 0) {
                out.add(run);
                run = 0;
            }
        }
        if (run > 0) out.add(run);
        if (out.isEmpty()) out.add(0);
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    public static int[][] rowClues(boolean[][] pic) {
        int[][] out = new int[pic.length][];
        for (int r = 0; r < pic.length; r++) out[r] = runs(pic[r]);
        return out;
    }

    public static int[][] colClues(boolean[][] pic) {
        int h = pic.length, w = pic[0].length;
        int[][] out = new int[w][];
        for (int c = 0; c < w; c++) {
            boolean[] col = new boolean[h];
            for (int r = 0; r < h; r++) col[r] = pic[r][c];
            out[c] = runs(col);
        }
        return out;
    }

    /** A picture of this size that line-solving can finish, or null if {@code tries} pictures did not. */
    public static boolean[][] picture(int w, int h, Random random, int tries) {
        for (int t = 0; t < tries; t++) {
            boolean[][] pic = draw(w, h, random);
            int filled = 0;
            for (boolean[] row : pic) for (boolean b : row) if (b) filled++;
            if (filled < w * h * 0.35 || filled > w * h * 0.8) continue;
            if (solvable(rowClues(pic), colClues(pic), w, h)) return pic;
        }
        return null;
    }

    /** Mirrored discs and bars: left half drawn, right half copied. */
    private static boolean[][] draw(int w, int h, Random random) {
        boolean[][] pic = new boolean[h][w];
        int shapes = 3 + random.nextInt(4);
        for (int s = 0; s < shapes; s++) {
            boolean disc = random.nextBoolean();
            double cx = random.nextDouble() * w / 2, cy = random.nextDouble() * h;
            double rx = 1.5 + random.nextDouble() * w / 4, ry = 1.5 + random.nextDouble() * h / 4;
            boolean erase = s > 1 && random.nextInt(4) == 0;
            for (int r = 0; r < h; r++) {
                for (int c = 0; c < (w + 1) / 2; c++) {
                    double dx = (c - cx) / rx, dy = (r - cy) / ry;
                    boolean in = disc ? dx * dx + dy * dy <= 1 : Math.abs(dx) <= 1 && Math.abs(dy) <= 1;
                    if (in) {
                        pic[r][c] = !erase;
                        pic[r][w - 1 - c] = !erase;
                    }
                }
            }
        }
        return pic;
    }

    // ---- the line solver: 0 unknown, 1 filled, 2 empty ----

    /** Whether the numbers alone, worked line by line, fill the whole grid. */
    public static boolean solvable(int[][] rows, int[][] cols, int w, int h) {
        int[][] g = new int[h][w];
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int r = 0; r < h; r++) {
                int[] line = g[r].clone();
                if (!line(rows[r], line)) return false;
                for (int c = 0; c < w; c++) if (line[c] != g[r][c]) {
                    g[r][c] = line[c];
                    changed = true;
                }
            }
            for (int c = 0; c < w; c++) {
                int[] line = new int[h];
                for (int r = 0; r < h; r++) line[r] = g[r][c];
                if (!line(cols[c], line)) return false;
                for (int r = 0; r < h; r++) if (line[r] != g[r][c]) {
                    g[r][c] = line[r];
                    changed = true;
                }
            }
        }
        for (int[] row : g) for (int v : row) if (v == 0) return false;
        return true;
    }

    /** Settles what every arrangement of the runs agrees on in one line; false when none fits. */
    static boolean line(int[] clue, int[] cells) {
        int n = cells.length;
        int[] runs = clue.length == 1 && clue[0] == 0 ? new int[0] : clue;
        int[] always1 = new int[n], always2 = new int[n];
        java.util.Arrays.fill(always1, 1);
        java.util.Arrays.fill(always2, 1);
        int[] placed = new int[n];
        boolean[] any = {false};
        place(runs, 0, 0, cells, placed, always1, always2, any);
        if (!any[0]) return false;
        for (int i = 0; i < n; i++) {
            if (cells[i] == 0) cells[i] = always1[i] == 1 ? 1 : always2[i] == 1 ? 2 : 0;
        }
        return true;
    }

    private static void place(int[] runs, int k, int from, int[] cells, int[] placed, int[] a1, int[] a2, boolean[] any) {
        int n = cells.length;
        if (k == runs.length) {
            for (int i = from; i < n; i++) if (cells[i] == 1) return;
            for (int i = 0; i < n; i++) {
                int v = i < from ? placed[i] : 2;
                if (v == 1) a2[i] = 0; else a1[i] = 0;
            }
            any[0] = true;
            return;
        }
        int rest = 0;
        for (int j = k + 1; j < runs.length; j++) rest += runs[j] + 1;
        for (int s = from; s + runs[k] + rest <= n; s++) {
            boolean ok = true;
            for (int i = from; i < s && ok; i++) if (cells[i] == 1) ok = false;
            if (!ok) break; // a filled cell was skipped over: later starts only skip more
            for (int i = s; i < s + runs[k] && ok; i++) if (cells[i] == 2) ok = false;
            if (ok && s + runs[k] < n && cells[s + runs[k]] == 1) ok = false;
            if (!ok) continue;
            for (int i = from; i < s; i++) placed[i] = 2;
            for (int i = s; i < s + runs[k]; i++) placed[i] = 1;
            int next = s + runs[k];
            if (next < n) placed[next] = 2;
            place(runs, k + 1, Math.min(n, next + 1), cells, placed, a1, a2, any);
        }
    }
}
