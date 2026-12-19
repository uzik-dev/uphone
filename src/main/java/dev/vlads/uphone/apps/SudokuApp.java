package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

import java.util.Random;

/** Sudoku in three levels. Mistakes show at once in red; the best time of each level is kept. */
public final class SudokuApp extends GameApp {
    private static final int[] CLUES = {40, 32, 26};
    private static final String[] LEVELS = {"uphone.sudoku.easy", "uphone.sudoku.medium", "uphone.sudoku.hard"};
    private static final float TOP = 84;
    private static final int BG = 0xFF1B1F27, GIVEN = 0xFFFFFFFF, MINE = 0xFF6FB6FF, WRONG = 0xFFFF6B6B;

    private int[][] given, mine, solution;
    private int level = -1, selR = -1, selC = -1;
    private float seconds;
    private boolean done, record;

    SudokuApp() {
        super("sudoku");
    }

    @Override
    public int background() {
        return BG;
    }

    private void start(int lvl) {
        Random random = new Random();
        solution = SudokuRules.solved(random);
        given = SudokuRules.puzzle(solution, CLUES[lvl], random);
        mine = new int[9][9];
        level = lvl;
        selR = selC = -1;
        seconds = 0;
        done = record = false;
    }

    /** The best time as the card shows it, or null before there is one. */
    private String bestLine() {
        int best = PhoneConfig.get().best.getOrDefault(bestKey(), 0);
        return best > 0 ? tr("uphone.game.best", time(best)) : null;
    }

    private String bestKey() {
        return "sudoku" + level;
    }

    private float cell() {
        return Math.min(22, (Phone.W - 16) / 9);
    }

    private float left() {
        return (Phone.W - cell() * 9) / 2;
    }

    private float padTop() {
        return TOP + cell() * 9 + 12;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.rect(g, 0, 0, w, Phone.H, BG);
        Draw.centered(g, title(), w / 2f, 40, 2, 0xFFFFFFFF);
        if (level < 0) {
            Draw.centered(g, tr("uphone.sudoku.pick"), w / 2f, 90, 0xFFB0B6C2);
            for (int i = 0; i < 3; i++) {
                float y = 120 + i * 48;
                float[] row = {20, y, w - 40, 36};
                GameLook.button(g, row, "", GameLook.Kind.INK, i == 0, Draw.inside(mx, my, row[0], row[1], row[2], row[3]));
                int best = PhoneConfig.get().best.getOrDefault("sudoku" + i, 0);
                Draw.centered(g, tr(LEVELS[i]), w / 2f, best > 0 ? y + 9 : y + 14, 0xFF22252E);
                if (best > 0) Draw.centered(g, time(best), w / 2f, y + 22, 0xFF8A5A00);
            }
            return;
        }
        if (!done) seconds += step();
        else step();
        int best = PhoneConfig.get().best.getOrDefault(bestKey(), 0);
        Draw.text(g, tr(LEVELS[level]) + " · " + time((int) seconds), 14, 64, 0xFFFFFFFF);
        if (best > 0) Draw.right(g, time(best), w - 14, 64, 0xFFFFD23F);
        drawBoard(g);
        drawPad(g, w);
        if (done) over(g, mx, my, tr("uphone.sudoku.solved"), time((int) seconds), record, true, bestLine());
    }

    private void drawBoard(GuiGraphicsExtractor g) {
        float c = cell(), x0 = left();
        Draw.roundRect(g, x0 - 3, TOP - 3, c * 9 + 6, c * 9 + 6, 6, 0xFF2A303C);
        for (int r = 0; r < 9; r++) {
            for (int k = 0; k < 9; k++) {
                float x = x0 + k * c, y = TOP + r * c;
                boolean sel = r == selR && k == selC;
                boolean same = selR >= 0 && (r == selR || k == selC || r / 3 == selR / 3 && k / 3 == selC / 3);
                int shown = given[r][k] != 0 ? given[r][k] : mine[r][k];
                boolean sameDigit = shown != 0 && selR >= 0 && shown == (given[selR][selC] != 0 ? given[selR][selC] : mine[selR][selC]);
                int fill = sel ? 0xFF3D5A8A : sameDigit ? 0xFF33405A : same ? 0xFF262D3A : (r / 3 + k / 3) % 2 == 0 ? 0xFF1F2430 : 0xFF232A37;
                Draw.rect(g, x, y, c, c, fill);
                if (shown != 0) {
                    boolean bad = given[r][k] == 0 && shown != solution[r][k];
                    Draw.centered(g, String.valueOf(shown), x + c / 2, y + c / 2 - 4, given[r][k] != 0 ? GIVEN : bad ? WRONG : MINE);
                }
            }
        }
        for (int i = 0; i <= 9; i += 3) { // the heavier lines between boxes
            Draw.rect(g, x0 + i * c - 0.5f, TOP, 1, c * 9, 0xFF8A93A6);
            Draw.rect(g, x0, TOP + i * c - 0.5f, c * 9, 1, 0xFF8A93A6);
        }
    }

    private void drawPad(GuiGraphicsExtractor g, int w) {
        float c = cell(), x0 = left(), y = padTop();
        for (int d = 1; d <= 9; d++) {
            float x = x0 + (d - 1) * c;
            Draw.roundRect(g, x + 1, y, c - 2, 26, 6, 0xFF2A303C);
            Draw.centered(g, String.valueOf(d), x + c / 2, y + 9, 0xFFFFFFFF);
        }
        Draw.roundRect(g, x0, y + 32, c * 4 - 2, 22, 11, 0xFF2A303C);
        Draw.centered(g, tr("uphone.sudoku.erase"), x0 + c * 2 - 1, y + 39, 0xFFFFFFFF);
        Draw.roundRect(g, x0 + c * 4 + 2, y + 32, c * 5 - 2, 22, 11, 0xFF2A303C);
        Draw.centered(g, tr("uphone.sudoku.menu"), x0 + c * 6.5f, y + 39, 0xFFFFFFFF);
    }

    private static String time(int s) {
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    private void put(int digit) {
        if (level < 0 || done || selR < 0 || given[selR][selC] != 0) return;
        mine[selR][selC] = digit;
        if (digit != 0 && solved()) {
            done = true;
            int s = Math.max(1, (int) seconds);
            record = record(s, bestKey());
            phone.click();
        }
    }

    private boolean record(int s, String key) {
        int best = PhoneConfig.get().best.getOrDefault(key, 0);
        if (best > 0 && s >= best) return false;
        PhoneConfig.get().best.put(key, s);
        PhoneConfig.get().save();
        return true;
    }

    private boolean solved() {
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) {
                if ((given[r][c] != 0 ? given[r][c] : mine[r][c]) != solution[r][c]) return false;
            }
        }
        return true;
    }

    @Override
    void tap(double mx, double my) {
        int w = Phone.W;
        if (level < 0) {
            for (int i = 0; i < 3; i++) {
                if (Draw.inside(mx, my, 20, 120 + i * 48, w - 40, 36)) {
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
        float c = cell(), x0 = left(), y = padTop();
        if (mx >= x0 && mx < x0 + c * 9 && my >= TOP && my < TOP + c * 9) {
            selC = (int) ((mx - x0) / c);
            selR = (int) ((my - TOP) / c);
            phone.click();
        } else if (my >= y && my < y + 26 && mx >= x0 && mx < x0 + c * 9) {
            put(Math.min(9, 1 + (int) ((mx - x0) / c)));
        } else if (my >= y + 32 && my < y + 54) {
            if (mx < x0 + c * 4) put(0);
            else if (mx > x0 + c * 4 + 2) level = -1;
        }
    }

    @Override
    void turn(int dx, int dy) {
        if (level < 0 || done) return;
        if (selR < 0) {
            selR = selC = 4;
            return;
        }
        selC = Math.max(0, Math.min(8, selC + dx));
        selR = Math.max(0, Math.min(8, selR + dy));
    }

    @Override
    public boolean key(KeyEvent event) {
        int k = event.key();
        if (k >= InputConstants.KEY_1 && k <= InputConstants.KEY_9) {
            put(k - InputConstants.KEY_0);
            return true;
        }
        if (k == InputConstants.KEY_0 || k == InputConstants.KEY_BACKSPACE || k == InputConstants.KEY_DELETE) {
            put(0);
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
