package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** The well: falling figures of four squares; a full row disappears. Buttons below, arrows or swipes. */
public class StackApp extends GameApp {
    private static final int COLS = 10, ROWS = 18;
    // The seven figures, each as four x,y pairs inside a box of the size next to it.
    private static final int[][] SHAPES = {
            {0, 1, 1, 1, 2, 1, 3, 1}, {1, 0, 2, 0, 1, 1, 2, 1}, {1, 0, 0, 1, 1, 1, 2, 1}, {0, 0, 0, 1, 1, 1, 2, 1},
            {2, 0, 0, 1, 1, 1, 2, 1}, {1, 0, 2, 0, 0, 1, 1, 1}, {0, 0, 1, 0, 1, 1, 2, 1}};
    private static final int[] SIZES = {4, 4, 3, 3, 3, 3, 3};
    private static final int[] COLORS = {0xFF64D2FF, 0xFFFFD60A, 0xFFBF5AF2, Ui.BLUE, 0xFFFF9F0A, 0xFF30D158, 0xFFFF453A};
    private static final int[] POINTS = {0, 100, 300, 500, 800};
    private static final long BURST_MS = 520, SHAKE_MS = 300;

    private final Random random = new Random();
    private final int[] well = new int[COLS * ROWS]; // 0 is empty, else the figure's number + 1
    private int[] piece;
    private int kind, next, px, py, wait, score, lines;
    private boolean started, over, record;
    /** The cells of rows that just went, as column, row, colour: they burst into chips. */
    private final List<int[]> burst = new ArrayList<>();
    private long burstAt, shakeAt, frameAt;
    private float shakePower;
    /** Where the falling figure is drawn: it glides to its place instead of jumping from cell to cell. */
    private float drawX, drawY;

    public StackApp() {
        super("stack");
        restart();
    }

    private void restart() {
        java.util.Arrays.fill(well, 0);
        score = lines = wait = 0;
        started = over = record = false;
        burst.clear();
        burstAt = shakeAt = 0;
        next = random.nextInt(SHAPES.length);
        spawn();
    }

    private void spawn() {
        kind = next;
        next = random.nextInt(SHAPES.length);
        piece = SHAPES[kind].clone();
        px = (COLS - SIZES[kind]) / 2;
        py = 0;
        drawX = px;
        drawY = py;
        if (!fits(piece, px, py)) {
            over = true;
            record = record(score, false);
            Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.8f);
        }
    }

    private boolean fits(int[] p, int x, int y) {
        for (int i = 0; i < 8; i += 2) {
            int cx = x + p[i], cy = y + p[i + 1];
            if (cx < 0 || cx >= COLS || cy >= ROWS || cy >= 0 && well[cy * COLS + cx] != 0) return false;
        }
        return true;
    }

    private void side(int dx) {
        if (fits(piece, px + dx, py)) px += dx;
    }

    private void rotate() {
        if (kind == 1) return; // the square would only wander about its box
        int[] turned = new int[8];
        for (int i = 0; i < 8; i += 2) {
            turned[i] = SIZES[kind] - 1 - piece[i + 1];
            turned[i + 1] = piece[i];
        }
        // Against a wall it steps aside to make room.
        for (int shift : new int[]{0, -1, 1, -2, 2}) {
            if (!fits(turned, px + shift, py)) continue;
            piece = turned;
            px += shift;
            return;
        }
    }

    private void drop() {
        while (fits(piece, px, py + 1)) {
            py++;
            score++;
        }
        land(true);
    }

    private void fall() {
        if (fits(piece, px, py + 1)) py++;
        else land();
    }

    private void land() {
        land(false);
    }

    /** {@code hard}: it was dropped from a height, and the well jolts. */
    private void land(boolean hard) {
        for (int i = 0; i < 8; i += 2) {
            int y = py + piece[i + 1];
            if (y >= 0) well[y * COLS + px + piece[i]] = kind + 1;
        }
        int cleared = 0;
        burst.clear();
        for (int y = ROWS - 1; y >= 0; y--) {
            boolean full = true;
            for (int x = 0; x < COLS; x++) full &= well[y * COLS + x] != 0;
            if (!full) continue;
            // The row as it was drawn (the rows above it have already moved down by the ones cleared before).
            for (int x = 0; x < COLS; x++) burst.add(new int[]{x, y - cleared, well[y * COLS + x]});
            // Everything above moves down one, and the same row is looked at again.
            System.arraycopy(well, 0, well, COLS, y * COLS);
            java.util.Arrays.fill(well, 0, COLS, 0);
            cleared++;
            y++;
        }
        lines += cleared;
        score += POINTS[cleared];
        if (cleared > 0) {
            burstAt = shakeAt = System.currentTimeMillis();
            shakePower = Math.min(1, 0.35f + 0.2f * cleared);
        } else if (hard) {
            shakeAt = System.currentTimeMillis();
            shakePower = 0.3f;
        }
        Phone.sound(cleared > 0 ? SoundEvents.EXPERIENCE_ORB_PICKUP : SoundEvents.WOOD_PLACE, 1, 0.4f);
        wait = 0;
        spawn();
    }

    @Override
    public void backgroundTick() {
        if (!playing() || !started || over) return;
        if (++wait < Math.max(3, 14 - lines / 5)) return; // faster as rows go
        wait = 0;
        fall();
    }

    @Override
    void turn(int dx, int dy) {
        if (over) return;
        started = true;
        if (dx != 0) side(dx);
        else if (dy < 0) rotate();
        else drop();
    }

    @Override
    public boolean key(KeyEvent event) {
        // The down arrow steps; the whole drop is the button or a swipe.
        if (event.key() == InputConstants.KEY_DOWN && !over) {
            started = true;
            fall();
            return true;
        }
        return super.key(event);
    }

    // The well is the same everywhere; the open Duo draws it bigger, with the buttons at its sides.
    private static float cell() {
        return Ui.broad() ? 19.5f : 14;
    }

    private static float wellX() {
        return (Phone.W - COLS * cell()) / 2f;
    }

    private static float wellY() {
        return Ui.broad() ? 66 : 78;
    }

    /** Button i (left, rotate, down, right) as x, y, width, height. */
    private static float[] button(int i) {
        if (!Ui.broad()) return new float[]{(Phone.W - 184) / 2f + i * 47, wellY() + ROWS * cell() + 12, 43, 34};
        // Moving under the left thumb, turning and dropping under the right one.
        float x = i == 0 ? 33 : i == 3 ? 105 : i == 1 ? Phone.W - 169 : Phone.W - 97;
        return new float[]{x, 300, 64, 56};
    }

    @Override
    public boolean click(double mx, double my) {
        if (over) {
            if (onAgain(mx, my)) {
                restart();
                phone.click();
            }
            return true;
        }
        for (int i = 0; i < 4; i++) {
            float[] b = button(i);
            if (!Draw.inside(mx, my, b[0], b[1], b[2], b[3])) continue;
            // Buttons answer to the press itself.
            switch (i) {
                case 0 -> turn(-1, 0);
                case 1 -> turn(0, -1);
                case 2 -> turn(0, 1);
                default -> turn(1, 0);
            }
            phone.click();
            return true;
        }
        return super.click(mx, my);
    }

    @Override
    void tap(double mx, double my) {
        if (!over && my >= wellY() && my < wellY() + ROWS * cell()) turn(0, -1);
    }

    @Override
    public int background() {
        return 0xFF10121A;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        header(g, tr("uphone.game.score", score), tr("uphone.game.best", Math.max(best(), score)));
        float size = cell(), bx = wellX(), by = wellY();
        long now = System.currentTimeMillis();
        float dt = Math.min(0.05f, (now - frameAt) / 1000f);
        frameAt = now;
        // The figure glides toward its cell (quickly), and the well twitches when a row goes or a figure is dropped.
        float glide = 1 - (float) Math.exp(-dt * 26);
        drawX += (px - drawX) * glide;
        drawY += (py - drawY) * glide;
        var pose = g.pose();
        pose.pushMatrix();
        long shaking = now - shakeAt;
        if (shaking < SHAKE_MS) {
            float amp = shakePower * 3.5f * (1 - shaking / (float) SHAKE_MS);
            int slot = (int) (shaking / 40);
            pose.translate((EndScreen.unit(slot, 5) - 0.5f) * 2 * amp, (EndScreen.unit(slot, 6) - 0.5f) * 2 * amp);
        }
        Draw.roundRect(g, bx - 3, by - 3, COLS * size + 6, ROWS * size + 6, 4, 0xFF3A4260);
        Draw.rect(g, bx, by, COLS * size, ROWS * size, 0xFF141722);
        // Darker towards the bottom, and a faint grid so the cells can be counted by eye.
        for (int r = 0; r < ROWS; r++) {
            Draw.rect(g, bx, by + r * size, COLS * size, size, Draw.withAlpha(0x000000, 0.22f * r / ROWS));
        }
        for (int c = 1; c < COLS; c++) Draw.rect(g, bx + c * size - 0.25f, by, 0.5f, ROWS * size, 0x26FFFFFF);
        for (int r = 1; r < ROWS; r++) Draw.rect(g, bx, by + r * size - 0.25f, COLS * size, 0.5f, 0x26FFFFFF);
        for (int i = 0; i < well.length; i++) {
            if (well[i] != 0) square(g, bx + i % COLS * size, by + i / COLS * size, COLORS[well[i] - 1]);
        }
        if (!over) {
            // Where it would land, as a faint shadow.
            int ghost = py;
            while (fits(piece, px, ghost + 1)) ghost++;
            if (ghost > py) {
                for (int i = 0; i < 8; i += 2) {
                    float gx = bx + (px + piece[i]) * size + 0.5f, gy = by + (ghost + piece[i + 1]) * size + 0.5f;
                    int edge = Draw.withAlpha(COLORS[kind], 0.7f);
                    Draw.roundRect(g, gx, gy, size - 1, size - 1, 2.5f, Draw.withAlpha(COLORS[kind], 0.14f));
                    Draw.rect(g, gx, gy, size - 1, 1, edge);
                    Draw.rect(g, gx, gy + size - 2, size - 1, 1, edge);
                    Draw.rect(g, gx, gy, 1, size - 1, edge);
                    Draw.rect(g, gx + size - 2, gy, 1, size - 1, edge);
                }
            }
            for (int i = 0; i < 8; i += 2) square(g, bx + (drawX + piece[i]) * size, by + (drawY + piece[i + 1]) * size, COLORS[kind]);
        }
        long age = now - burstAt;
        if (age < BURST_MS) {
            float t = age / (float) BURST_MS;
            for (int[] c : burst) {
                float x = bx + (c[0] + 0.5f) * size, y = by + (c[1] + 0.5f) * size;
                // The row flashes white and dissolves into chips that fly up and fall.
                if (t < 0.25f) Draw.rect(g, x - size / 2, y - size / 2, size, size, Draw.withAlpha(0xFFFFFF, 1 - t * 4));
                for (int k = 0; k < 3; k++) {
                    int seed = c[0] * 31 + c[1] * 7 + k;
                    float vx = (EndScreen.unit(seed, 1) - 0.5f) * 60, vy = -30 - EndScreen.unit(seed, 2) * 55, sec = age / 1000f;
                    float bit = 1.5f + EndScreen.unit(seed, 3) * 2.2f;
                    Draw.rect(g, x + vx * sec - bit / 2, y + vy * sec + 150 * sec * sec - bit / 2, bit, bit, Draw.withAlpha(COLORS[c[2] - 1], 1 - t));
                }
            }
        }
        pose.popMatrix();
        // The one that comes next, small, in the corner (bigger, beside the well, on the open Duo).
        float step = Ui.broad() ? 12 : 5, nx = Ui.broad() ? bx + COLS * size + 24 : 5, ny = Ui.broad() ? 110 : by + 4;
        Draw.roundRect(g, nx - 4, ny - 4, 4 * step + 6, 3 * step + 6, 5, 0xFF1E2333);
        for (int i = 0; i < 8; i += 2) {
            minisquare(g, nx + SHAPES[next][i] * step, ny + SHAPES[next][i + 1] * step, step, COLORS[next]);
        }
        for (int i = 0; i < 4; i++) {
            float[] b = button(i);
            float cx = b[0] + b[2] / 2, cy = b[1] + b[3] / 2;
            int fill = Draw.inside(mx, my, b[0], b[1], b[2], b[3]) ? 0xFF4A5270 : 0xFF2B3044;
            Draw.roundRect(g, b[0], b[1], b[2], b[3], 10, fill);
            for (int k = 0; k < 6; k++) {
                // Triangles: left, a turn arrow stands for rotate, down, right.
                if (i == 0) Draw.rect(g, cx - 4 + k * 1.4f, cy - k, 1.5f, 2 * k + 1, 0xFFFFFFFF);
                if (i == 3) Draw.rect(g, cx + 3 - k * 1.4f, cy - k, 1.5f, 2 * k + 1, 0xFFFFFFFF);
                if (i == 2) Draw.rect(g, cx - k, cy + 4 - k * 1.4f, 2 * k + 1, 1.5f, 0xFFFFFFFF);
            }
            if (i == 1) {
                Draw.circle(g, cx, cy, 8, 0xFFFFFFFF);
                Draw.circle(g, cx, cy, 5.5f, fill);
                Draw.rect(g, cx, cy - 9, 9, 9, fill);
                for (int k = 0; k < 4; k++) Draw.rect(g, cx + 3.5f + k, cy - 2 + k * 0.9f, 7 - 2 * k, 1, 0xFFFFFFFF);
            }
        }
        if (!started) Draw.centered(g, tr("uphone.game.tap"), Phone.W / 2f, by + 90, 0xFF8E94AA);
        if (over) over(g, mx, my, tr("uphone.game.over"), String.valueOf(score), record);
    }

    private static void square(GuiGraphicsExtractor g, float x, float y, int color) {
        minisquare(g, x, y, cell(), color);
    }

    /** A block with a bevel: light on the top and left, dark on the bottom and right, a spark in the corner. */
    private static void minisquare(GuiGraphicsExtractor g, float x, float y, float size, int color) {
        float e = Math.max(1f, size * 0.14f);
        Draw.roundRect(g, x + 0.25f, y + 0.25f, size - 0.5f, size - 0.5f, 2.5f, Draw.mix(color, 0xFF000000, 0.45f));
        Draw.rect(g, x + e, y + e, size - 2 * e, size - 2 * e, color);
        Draw.rect(g, x + 0.75f, y + 0.75f, size - 1.5f, e, Draw.mix(color, 0xFFFFFFFF, 0.55f));
        Draw.rect(g, x + 0.75f, y + 0.75f, e, size - 1.5f, Draw.mix(color, 0xFFFFFFFF, 0.3f));
        Draw.rect(g, x + e + size * 0.12f, y + e + size * 0.12f, size * 0.2f, size * 0.2f, Draw.withAlpha(0xFFFFFF, 0.55f));
    }
}
