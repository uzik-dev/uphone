package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.Arrays;
import java.util.Random;

/** Minesweeper: a number says how many mines touch its cell. A flag by the button or by holding the cell. */
public class MinesApp extends GameApp {
    private static final int COLS = 9, ROWS = 12, MINES = 16;
    private static final float CELL = 20, BX = (Phone.W - COLS * CELL) / 2f, BY = 80, BUTTON_Y = BY + ROWS * CELL + 14;
    private static final long HOLD_MS = 400;
    private static final int[] INK = {0xFF2F7BFF, 0xFF2E9E4F, 0xFFE53935, 0xFF5E35B1, 0xFFB25000, 0xFF00897B, 0xFF222222, 0xFF777777};

    private final Random random = new Random();
    private final boolean[] mine = new boolean[COLS * ROWS], open = new boolean[COLS * ROWS], flag = new boolean[COLS * ROWS];
    private boolean flagging, laid, over, won, record;
    private int ticks;
    private long pressed;
    private int pressedCell = -1;

    public MinesApp() {
        super("mines");
    }

    private void restart() {
        Arrays.fill(mine, false);
        Arrays.fill(open, false);
        Arrays.fill(flag, false);
        laid = over = won = record = false;
        ticks = 0;
        pressedCell = -1;
    }

    private int seconds() {
        return ticks / 20;
    }

    @Override
    public void backgroundTick() {
        if (playing() && laid && !over) ticks++;
    }

    /** The mines go in after the first cell is chosen, so that it is never one of them, nor next to one. */
    private void lay(int first) {
        for (int n = 0; n < MINES; ) {
            int i = random.nextInt(mine.length);
            if (mine[i] || Math.abs(i % COLS - first % COLS) <= 1 && Math.abs(i / COLS - first / COLS) <= 1) continue;
            mine[i] = true;
            n++;
        }
        laid = true;
    }

    private int near(int i) {
        int n = 0;
        for (int y = Math.max(0, i / COLS - 1); y <= Math.min(ROWS - 1, i / COLS + 1); y++) {
            for (int x = Math.max(0, i % COLS - 1); x <= Math.min(COLS - 1, i % COLS + 1); x++) {
                if (mine[y * COLS + x]) n++;
            }
        }
        return n;
    }

    private void reveal(int i) {
        if (open[i] || flag[i]) return;
        if (!laid) lay(i);
        open[i] = true;
        if (mine[i]) {
            over = true;
            Phone.sound(SoundEvents.GENERIC_EXPLODE.value(), 1.4f, 0.4f);
            return;
        }
        if (near(i) == 0) {
            for (int y = Math.max(0, i / COLS - 1); y <= Math.min(ROWS - 1, i / COLS + 1); y++) {
                for (int x = Math.max(0, i % COLS - 1); x <= Math.min(COLS - 1, i % COLS + 1); x++) reveal(y * COLS + x);
            }
        }
    }

    private void checkWon() {
        if (over) return;
        for (int i = 0; i < mine.length; i++) if (!mine[i] && !open[i]) return;
        over = won = true;
        record = record(Math.max(1, seconds()), true);
        Phone.sound(SoundEvents.PLAYER_LEVELUP, 1.2f, 0.6f);
    }

    private int cellAt(double mx, double my) {
        int x = (int) Math.floor((mx - BX) / CELL), y = (int) Math.floor((my - BY) / CELL);
        return x < 0 || x >= COLS || y < 0 || y >= ROWS ? -1 : y * COLS + x;
    }

    @Override
    public boolean click(double mx, double my) {
        pressedCell = over ? -1 : cellAt(mx, my);
        pressed = System.currentTimeMillis();
        return super.click(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        super.release(mx, my);
        pressedCell = -1;
    }

    /** Touch mode ended with the cell still held: no release comes, and the hold must not flag it later. */
    @Override
    public void unfocus() {
        super.unfocus();
        pressedCell = -1;
    }

    @Override
    void tap(double mx, double my) {
        if (over) {
            if (onAgain(mx, my)) {
                restart();
                phone.click();
            }
            return;
        }
        if (Draw.inside(mx, my, 30, BUTTON_Y, Phone.W - 60, 26)) {
            flagging = !flagging;
            phone.click();
            return;
        }
        int i = cellAt(mx, my);
        if (i < 0 || i != pressedCell) return; // let go elsewhere, or already flagged by holding
        if (flagging) toggle(i);
        else if (!flag[i]) {
            phone.click();
            reveal(i);
            checkWon();
        }
    }

    private void toggle(int i) {
        if (open[i]) return;
        flag[i] = !flag[i];
        phone.click();
    }

    @Override
    public int background() {
        return 0xFF1B1F27;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (pressedCell >= 0 && System.currentTimeMillis() - pressed >= HOLD_MS && cellAt(mx, my) == pressedCell) {
            toggle(pressedCell);
            pressedCell = -1;
        }
        int flags = 0;
        for (boolean f : flag) if (f) flags++;
        header(g, tr("uphone.game.mines", MINES - flags) + "  " + seconds() + "s",
                best() > 0 ? tr("uphone.game.best", best() + "s") : "");
        for (int i = 0; i < mine.length; i++) {
            float x = BX + i % COLS * CELL, y = BY + i / COLS * CELL;
            boolean shown = open[i] || over && mine[i];
            int color = !shown ? 0xFF4A90E2 : mine[i] ? open[i] ? 0xFFE53935 : 0xFFB0524F : 0xFFD9DDE4;
            Draw.roundRect(g, x + 0.5f, y + 0.5f, CELL - 1, CELL - 1, 3, color);
            float cx = x + CELL / 2, cy = y + CELL / 2;
            if (shown && mine[i]) {
                Draw.circle(g, cx, cy, 5, 0xFF1B1F27);
                Draw.rect(g, cx - 7, cy - 0.6f, 14, 1.2f, 0xFF1B1F27);
                Draw.rect(g, cx - 0.6f, cy - 7, 1.2f, 14, 0xFF1B1F27);
            } else if (shown) {
                int n = near(i);
                if (n > 0) Draw.centered(g, String.valueOf(n), cx + 0.5f, cy - 3.5f, INK[n - 1]);
            } else if (flag[i]) {
                Draw.rect(g, cx - 3, cy - 6, 1.4f, 12, 0xFFFFFFFF);
                for (int k = 0; k < 4; k++) Draw.rect(g, cx - 2, cy - 6 + k, 8 - 2 * k, 1.05f, 0xFFFF453A);
                for (int k = 1; k < 4; k++) Draw.rect(g, cx - 2, cy - 3 + k - 1, 6 - 2 * k, 1.05f, 0xFFFF453A);
            }
        }
        Draw.roundRect(g, 30, BUTTON_Y, Phone.W - 60, 26, 13, flagging ? 0xFFFF453A : 0xFF333A47);
        Draw.centered(g, tr(flagging ? "uphone.game.flag_on" : "uphone.game.flag_off"), Phone.W / 2f, BUTTON_Y + 9, 0xFFFFFFFF);
        if (over) {
            over(g, mx, my, tr(won ? "uphone.game.won" : "uphone.game.boom"), seconds() + "s", record);
        }
    }
}
