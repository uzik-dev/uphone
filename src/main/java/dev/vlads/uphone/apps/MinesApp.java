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

    // The field is the same everywhere, so that times compare; the open Duo draws it bigger.
    private static float cell() {
        return Ui.broad() ? 29 : 20;
    }

    private static float boardX() {
        return (Phone.W - COLS * cell()) / 2f;
    }

    private static float boardY() {
        return Ui.broad() ? 64 : 80;
    }

    /** The flag switch as x, y, width, height: under the field, or beside it on the open Duo. */
    private static float[] button() {
        if (!Ui.broad()) return new float[]{30, boardY() + ROWS * cell() + 14, Phone.W - 60, 26};
        float side = boardX();
        return new float[]{Phone.W - side + (side - 140) / 2, 200, 140, 40};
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
        int x = (int) Math.floor((mx - boardX()) / cell()), y = (int) Math.floor((my - boardY()) / cell());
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
        float[] b = button();
        if (Draw.inside(mx, my, b[0], b[1], b[2], b[3])) {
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
        float size = cell(), bx = boardX(), by = boardY(), k = size / 20, digits = Ui.broad() ? 1.5f : 1;
        for (int i = 0; i < mine.length; i++) {
            float x = bx + i % COLS * size, y = by + i / COLS * size;
            boolean shown = open[i] || over && mine[i];
            int color = !shown ? 0xFF4A90E2 : mine[i] ? open[i] ? 0xFFE53935 : 0xFFB0524F : 0xFFD9DDE4;
            Draw.roundRect(g, x + 0.5f, y + 0.5f, size - 1, size - 1, 3, shown ? Draw.mix(color, 0xFF000000, 0.12f) : Draw.mix(color, 0xFF000000, 0.35f));
            if (!shown) {
                // A raised tile: light on the top and left, dark underneath.
                float e = Math.max(1.4f, size * 0.1f);
                Draw.roundRect(g, x + 0.5f, y + 0.5f, size - 1 - e * 0.6f, size - 1 - e * 0.6f, 3, Draw.mix(color, 0xFFFFFFFF, 0.28f));
                Draw.roundRect(g, x + 0.5f + e, y + 0.5f + e, size - 1 - e * 1.6f, size - 1 - e * 1.6f, 2, color);
            } else {
                Draw.roundRect(g, x + 1f, y + 1f, size - 1.8f, size - 1.8f, 2.5f, color); // sunk: the lit edge is on the other side
            }
            float cx = x + size / 2, cy = y + size / 2;
            if (shown && mine[i]) {
                Draw.circle(g, cx, cy, 5 * k, 0xFF1B1F27);
                Draw.rect(g, cx - 7 * k, cy - 0.6f * k, 14 * k, 1.2f * k, 0xFF1B1F27);
                Draw.rect(g, cx - 0.6f * k, cy - 7 * k, 1.2f * k, 14 * k, 0xFF1B1F27);
            } else if (shown) {
                int n = near(i);
                if (n > 0) Draw.centered(g, String.valueOf(n), cx + 0.5f, cy - 3.5f * digits, digits, INK[n - 1]);
            } else if (flag[i]) {
                Draw.rect(g, cx - 3 * k, cy - 6 * k, 1.4f * k, 12 * k, 0xFFFFFFFF);
                for (int j = 0; j < 4; j++) Draw.rect(g, cx - 2 * k, cy + (j - 6) * k, (8 - 2 * j) * k, 1.05f * k, 0xFFFF453A);
                for (int j = 1; j < 4; j++) Draw.rect(g, cx - 2 * k, cy + (j - 4) * k, (6 - 2 * j) * k, 1.05f * k, 0xFFFF453A);
            }
        }
        float[] b = button();
        Draw.roundRect(g, b[0], b[1], b[2], b[3], b[3] / 2, flagging ? 0xFFFF453A : 0xFF333A47);
        Draw.centered(g, tr(flagging ? "uphone.game.flag_on" : "uphone.game.flag_off"), b[0] + b[2] / 2, b[1] + b[3] / 2 - 4,
                0xFFFFFFFF);
        if (over) {
            over(g, mx, my, tr(won ? "uphone.game.won" : "uphone.game.boom"), seconds() + "s", record, won,
                    best() > 0 ? tr("uphone.game.best", best() + "s") : null);
        }
    }
}
