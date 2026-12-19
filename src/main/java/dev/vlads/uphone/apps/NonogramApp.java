package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

import java.util.Random;

/**
 * A Japanese crossword in three sizes. The pictures are made by {@link NonogramRules}, never taken from anywhere. The
 * big one is panned with the arrows and can be zoomed out to see all of it.
 */
public final class NonogramApp extends GameApp {
    private static final int[][] SIZES = {{10, 10}, {15, 15}, {25, 30}};
    private static final String[] LEVELS = {"uphone.nonogram.small", "uphone.nonogram.medium", "uphone.nonogram.big"};
    private static final float TOP = 78, NUM = 1f, STEP = 9;
    private static final int BG = 0xFF1B1F27;

    private boolean[][] picture;
    private int[][] rowClue, colClue;
    private byte[][] mark;
    private int level = -1, w, h, panR, panC;
    private boolean cross, zoomOut, done, record, painting;
    private byte paint;
    private float seconds;

    NonogramApp() {
        super("nonogram");
    }

    @Override
    public int background() {
        return BG;
    }

    private void start(int lvl) {
        Random random = new Random();
        w = SIZES[lvl][0];
        h = SIZES[lvl][1];
        picture = NonogramRules.picture(w, h, random, 2000);
        if (picture == null) return;
        rowClue = NonogramRules.rowClues(picture);
        colClue = NonogramRules.colClues(picture);
        mark = new byte[h][w];
        level = lvl;
        panR = panC = 0;
        zoomOut = cross = done = record = false;
        seconds = 0;
    }

    private int maxLen(int[][] clues) {
        int m = 1;
        for (int[] c : clues) m = Math.max(m, c.length);
        return m;
    }

    private float rowClueW() {
        float widest = 8;
        for (int[] clue : rowClue) {
            float sum = 3;
            for (int n : clue) sum += Draw.font().width(String.valueOf(n)) + 3;
            widest = Math.max(widest, sum);
        }
        return widest;
    }

    private float colClueH() {
        return maxLen(colClue) * STEP + 4;
    }

    private float viewW() {
        return Phone.W - 8 - rowClueW();
    }

    private float viewH() {
        return Phone.H - 96 - TOP - colClueH();
    }

    private float cell() {
        float fit = Math.min(viewW() / w, viewH() / h);
        if (level < 2) return Math.min(18, fit);
        return zoomOut ? fit : 14;
    }

    private float gx() {
        return 4 + rowClueW();
    }

    private float gy() {
        return TOP + colClueH();
    }

    private int cols() {
        return Math.min(w, (int) (viewW() / cell()));
    }

    private int rows() {
        return Math.min(h, (int) (viewH() / cell()));
    }

    private void clamp() {
        panC = Math.max(0, Math.min(w - cols(), panC));
        panR = Math.max(0, Math.min(h - rows(), panR));
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int width = Phone.W;
        Draw.rect(g, 0, 0, width, Phone.H, BG);
        Draw.centered(g, title(), width / 2f, 40, 2, 0xFFFFFFFF);
        if (level < 0) {
            Draw.centered(g, tr("uphone.sudoku.pick"), width / 2f, 90, 0xFFB0B6C2);
            for (int i = 0; i < 3; i++) {
                float y = 120 + i * 48;
                float[] row = {20, y, width - 40, 36};
                GameLook.button(g, row, "", GameLook.Kind.INK, i == 0, Draw.inside(mx, my, row[0], row[1], row[2], row[3]));
                int best = PhoneConfig.get().best.getOrDefault("nonogram" + i, 0);
                Draw.centered(g, tr(LEVELS[i]) + " " + SIZES[i][0] + "×" + SIZES[i][1], width / 2f, best > 0 ? y + 9 : y + 14, 0xFF22252E);
                if (best > 0) Draw.centered(g, time(best), width / 2f, y + 22, 0xFF8A5A00);
            }
            return;
        }
        if (!done) seconds += step();
        else step();
        clamp();
        Draw.text(g, tr(LEVELS[level]) + " · " + time((int) seconds), 14, 62, 0xFFFFFFFF);
        float c = cell(), x0 = gx(), y0 = gy();
        int cr = cols(), rr = rows();
        Draw.rect(g, x0, y0, cr * c, rr * c, 0xFF232A37);
        Draw.clip(g, 0, TOP - 4, width, y0 + rr * c + 2);
        for (int r = 0; r < rr; r++) {
            for (int k = 0; k < cr; k++) {
                int rr0 = panR + r, cc0 = panC + k;
                float x = x0 + k * c, y = y0 + r * c;
                if (mark[rr0][cc0] == 1) Draw.rect(g, x + 0.5f, y + 0.5f, c - 1, c - 1, 0xFF6FB6FF);
                else if (mark[rr0][cc0] == 2) Draw.centered(g, "x", x + c / 2, y + c / 2 - 4, 0xFF7A8396);
                if (done && mark[rr0][cc0] != 1 && picture[rr0][cc0]) Draw.rect(g, x + 0.5f, y + 0.5f, c - 1, c - 1, 0xFF6FB6FF);
            }
        }
        for (int k = 0; k <= cr; k++) {
            boolean heavy = (panC + k) % 5 == 0;
            Draw.rect(g, x0 + k * c - 0.25f, y0, heavy ? 0.7f : 0.35f, rr * c, heavy ? 0xFF8A93A6 : 0xFF3A4252);
        }
        for (int r = 0; r <= rr; r++) {
            boolean heavy = (panR + r) % 5 == 0;
            Draw.rect(g, x0, y0 + r * c - 0.25f, cr * c, heavy ? 0.7f : 0.35f, heavy ? 0xFF8A93A6 : 0xFF3A4252);
        }
        for (int r = 0; r < rr; r++) {
            int[] clue = rowClue[panR + r];
            float x = x0 - 3;
            for (int i = clue.length - 1; i >= 0; i--) {
                String s = String.valueOf(clue[i]);
                x -= Draw.font().width(s) + 3;
                Draw.text(g, s, x, y0 + r * c + c / 2 - 4, solvedRow(panR + r) ? 0xFF6A7488 : 0xFFFFFFFF);
            }
        }
        for (int k = 0; k < cr; k++) {
            int[] clue = colClue[panC + k];
            float y = y0 - 2;
            for (int i = clue.length - 1; i >= 0; i--) {
                String s = String.valueOf(clue[i]);
                y -= STEP;
                Draw.text(g, s, x0 + k * c + (c - Draw.font().width(s)) / 2, y, solvedCol(panC + k) ? 0xFF6A7488 : 0xFFFFFFFF);
            }
        }
        g.disableScissor();
        controls(g, width);
        if (done) over(g, mx, my, tr("uphone.sudoku.solved"), time((int) seconds), record, true, bestLine());
    }

    private boolean solvedRow(int r) {
        boolean[] line = new boolean[w];
        for (int c = 0; c < w; c++) line[c] = mark[r][c] == 1;
        return java.util.Arrays.equals(NonogramRules.runs(line), rowClue[r]);
    }

    private boolean solvedCol(int c) {
        boolean[] line = new boolean[h];
        for (int r = 0; r < h; r++) line[r] = mark[r][c] == 1;
        return java.util.Arrays.equals(NonogramRules.runs(line), colClue[c]);
    }

    private float controlsY() {
        return Phone.H - 84;
    }

    private void controls(GuiGraphicsExtractor g, int width) {
        float y = controlsY();
        Draw.roundRect(g, 10, y, 60, 22, 11, cross ? 0xFF2A303C : 0xFF3D5A8A);
        Draw.centered(g, tr("uphone.nonogram.fill"), 40, y + 7, 0xFFFFFFFF);
        Draw.roundRect(g, 74, y, 60, 22, 11, cross ? 0xFF3D5A8A : 0xFF2A303C);
        Draw.centered(g, tr("uphone.nonogram.cross"), 104, y + 7, 0xFFFFFFFF);
        Draw.roundRect(g, 138, y, width - 148, 22, 11, 0xFF2A303C);
        Draw.centered(g, tr("uphone.sudoku.menu"), 138 + (width - 148) / 2f, y + 7, 0xFFFFFFFF);
        if (level == 2) {
            Draw.roundRect(g, 10, y + 28, 60, 22, 11, 0xFF2A303C);
            Draw.centered(g, tr(zoomOut ? "uphone.nonogram.zoomin" : "uphone.nonogram.zoomout"), 40, y + 35, 0xFFFFFFFF);
            if (!zoomOut) {
                String[] arrows = {"<", "^", "v", ">"};
                for (int i = 0; i < 4; i++) {
                    Draw.roundRect(g, 78 + i * 28, y + 28, 24, 22, 11, 0xFF2A303C);
                    Draw.centered(g, arrows[i], 90 + i * 28, y + 35, 0xFFFFFFFF);
                }
            }
        }
    }

    private static String time(int s) {
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    private boolean solved() {
        for (int r = 0; r < h; r++) for (int c = 0; c < w; c++) if ((mark[r][c] == 1) != picture[r][c]) return false;
        return true;
    }

    /** The best time as the card shows it, or null before there is one. */
    private String bestLine() {
        int best = PhoneConfig.get().best.getOrDefault("nonogram" + level, 0);
        return best > 0 ? tr("uphone.game.best", time(best)) : null;
    }

    private void finish() {
        if (done || !solved()) return;
        done = true;
        int s = Math.max(1, (int) seconds);
        String key = "nonogram" + level;
        int best = PhoneConfig.get().best.getOrDefault(key, 0);
        record = best == 0 || s < best;
        if (record) {
            PhoneConfig.get().best.put(key, s);
            PhoneConfig.get().save();
        }
        phone.click();
    }

    /** The cell under a point, or null. */
    private int[] at(double mx, double my) {
        float c = cell();
        int k = (int) Math.floor((mx - gx()) / c), r = (int) Math.floor((my - gy()) / c);
        if (k < 0 || r < 0 || k >= cols() || r >= rows()) return null;
        return new int[]{panR + r, panC + k};
    }

    @Override
    public boolean click(double mx, double my) {
        painting = false;
        if (level >= 0 && !done) {
            int[] cell = at(mx, my);
            if (cell != null) {
                byte want = (byte) (cross ? 2 : 1);
                paint = mark[cell[0]][cell[1]] == want ? 0 : want;
                mark[cell[0]][cell[1]] = paint;
                painting = true;
                finish();
            }
        }
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (!painting || done) return;
        int[] cell = at(mx, my);
        if (cell == null) return;
        byte now = mark[cell[0]][cell[1]];
        // painting never overwrites the other kind of mark
        if (now == 0 || now == (cross ? 2 : 1) || paint == 0) mark[cell[0]][cell[1]] = paint;
        finish();
    }

    @Override
    public void release(double mx, double my) {
        if (!painting) buttons(mx, my);
        painting = false;
    }

    private void buttons(double mx, double my) {
        int width = Phone.W;
        if (level < 0) {
            for (int i = 0; i < 3; i++) {
                if (Draw.inside(mx, my, 20, 120 + i * 48, width - 40, 36)) {
                    start(i);
                    phone.click();
                }
            }
            return;
        }
        if (done) {
            if (onAgain(mx, my)) {
                level = -1;
                phone.click();
            }
            return;
        }
        float y = controlsY();
        if (Draw.inside(mx, my, 10, y, 60, 22)) cross = false;
        else if (Draw.inside(mx, my, 74, y, 60, 22)) cross = true;
        else if (Draw.inside(mx, my, 138, y, width - 148, 22)) level = -1;
        else if (level == 2 && Draw.inside(mx, my, 10, y + 28, 60, 22)) zoomOut = !zoomOut;
        else if (level == 2 && !zoomOut && my >= y + 28 && my < y + 50 && mx >= 78 && mx < 190) {
            int i = (int) ((mx - 78) / 28);
            panC += i == 0 ? -3 : i == 3 ? 3 : 0;
            panR += i == 1 ? -3 : i == 2 ? 3 : 0;
        } else return;
        phone.click();
    }

    @Override
    void turn(int dx, int dy) {
        if (level == 2 && !zoomOut) {
            panC += dx * 3;
            panR += dy * 3;
        }
    }

    @Override
    public boolean key(KeyEvent event) {
        if (event.key() == InputConstants.KEY_X) {
            cross = !cross;
            return true;
        }
        return super.key(event);
    }

    @Override
    public boolean back() {
        if (level < 0) return false;
        level = -1;
        return true;
    }
}
