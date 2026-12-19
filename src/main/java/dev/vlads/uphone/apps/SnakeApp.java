package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayDeque;
import java.util.Random;

/** The snake: swipe or use the arrows, eat the apples, do not run into yourself or the wall. */
public class SnakeApp extends GameApp {
    private static final int NARROW = 16, BROAD = 40, ROWS = 22;
    private static final float BY = 80;

    private final Random random = new Random();
    /** Cells as y * cols + x, the head first. */
    private final ArrayDeque<Integer> body = new ArrayDeque<>();
    /** Turns asked for and not yet taken, two at most, so that a quick corner is not lost. */
    private final ArrayDeque<int[]> turns = new ArrayDeque<>();
    private int[] heading;
    /** The cells before the last step, the head first, and when it was taken: the snake glides between the two. */
    private int[] before;
    private long stepAt;
    private int stepMs = 200;
    private int cols, apple, wait;
    private boolean started, over, record;

    public SnakeApp() {
        super("snake");
        restart();
    }

    private void restart() {
        body.clear();
        turns.clear();
        cols = fieldCols();
        for (int i = 0; i < 3; i++) body.add(ROWS / 2 * cols + 5 - i);
        heading = new int[]{1, 0};
        started = over = record = false;
        before = null;
        placeApple();
    }

    private int score() {
        return body.size() - 3;
    }

    private void placeApple() {
        do apple = random.nextInt(cols * ROWS);
        while (body.contains(apple) && body.size() < cols * ROWS);
    }

    private static int fieldCols() {
        return Ui.broad() ? BROAD : NARROW;
    }

    /**
     * A game not started yet takes the width of the screen. A running one only grows: folding the Duo shows the
     * same field smaller, so the snake never finds a wall where there was none.
     */
    private void fit() {
        int want = fieldCols();
        if (!started) {
            if (cols != want) restart();
        } else if (!over && want > cols) {
            for (int n = body.size(); n > 0; n--) body.addLast(wider(body.pollFirst(), want));
            apple = wider(apple, want);
            cols = want;
            before = null;
        }
    }

    private int wider(int cell, int to) {
        return cell / cols * to + cell % cols;
    }

    private float cell() {
        return Math.min(Ui.broad() ? 14 : 11, (Phone.W - 24f) / cols);
    }

    @Override
    void turn(int dx, int dy) {
        if (over) return;
        started = true;
        int[] last = turns.isEmpty() ? heading : turns.peekLast();
        // Neither straight on nor straight back into the neck.
        if (turns.size() < 2 && dx * last[0] + dy * last[1] == 0) turns.add(new int[]{dx, dy});
    }

    @Override
    void tap(double mx, double my) {
        if (!over) started = true;
        else if (onAgain(mx, my)) {
            restart();
            phone.click();
        }
    }

    @Override
    public void backgroundTick() {
        if (phone != null && phone.app() == this) fit();
        if (!playing() || !started || over) return;
        int ticks = Math.max(2, 4 - score() / 8);
        if (++wait < ticks) return; // faster as it grows
        wait = 0;
        if (!turns.isEmpty()) heading = turns.poll();
        int head = body.peekFirst(), x = head % cols + heading[0], y = head / cols + heading[1];
        int next = y * cols + x;
        boolean eats = next == apple;
        int[] was = body.stream().mapToInt(Integer::intValue).toArray();
        Integer tail = eats ? null : body.pollLast(); // the tail moves out of the way first
        if (x < 0 || x >= cols || y < 0 || y >= ROWS || body.contains(next)) {
            if (tail != null) body.addLast(tail); // crashed: it stays as it was
            before = null;
            end();
            return;
        }
        body.addFirst(next);
        before = was;
        stepAt = System.currentTimeMillis();
        stepMs = ticks * 50;
        if (eats) {
            Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.4f, 0.4f);
            placeApple();
        }
    }

    private void end() {
        over = true;
        record = record(score(), false);
        Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.8f);
    }

    @Override
    public int background() {
        return 0xFF0F1A12;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        header(g, tr("uphone.game.score", score()), tr("uphone.game.best", Math.max(best(), score())));
        float size = cell(), bx = (Phone.W - cols * size) / 2f;
        Draw.roundRect(g, bx - 3, BY - 3, cols * size + 6, ROWS * size + 6, 5, 0xFF2C5236);
        // Grass in a chequer, as the board of the classic game.
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < cols; c++) {
                Draw.rect(g, bx + c * size, BY + r * size, size, size, (r + c) % 2 == 0 ? 0xFF1B3A24 : 0xFF21442B);
            }
        }
        long now = System.currentTimeMillis();
        // The apple, with a leaf, breathing a little.
        float ax = bx + apple % cols * size + size / 2, ay = BY + apple / cols * size + size / 2;
        float pulse = 1 + 0.07f * (float) Math.sin(now / 160.0);
        Draw.circle(g, ax + 0.5f, ay + 1.4f, (size / 2 - 1) * pulse, 0x55000000);
        Draw.circle(g, ax, ay + 0.5f, (size / 2 - 1) * pulse, 0xFFFF453A);
        Draw.circle(g, ax - size * 0.15f, ay - size * 0.12f, size * 0.12f, 0x88FFFFFF);
        Draw.rect(g, ax, ay - size * 0.62f, Math.max(1, size * 0.12f), size * 0.25f, 0xFF7A4A24);
        Draw.rect(g, ax + 0.5f, ay - size * 0.62f, size * 0.3f, size * 0.14f, 0xFF4FC15A);

        // Between two steps every part slides from where it was to where it is.
        float p = before == null || stepMs <= 0 ? 1 : Math.min(1, (now - stepAt) / (float) stepMs);
        int n = body.size();
        int[] cells = body.stream().mapToInt(Integer::intValue).toArray();
        float hx = 0, hy = 0;
        for (int k = n - 1; k >= 0; k--) { // the tail first, so that the head is on top
            int cell = cells[k], from = before == null ? cell : before[Math.min(k, before.length - 1)];
            float x = bx + (from % cols + (cell % cols - from % cols) * p) * size;
            float y = BY + (from / cols + (cell / cols - from / cols) * p) * size;
            float taper = k > n - 4 && n > 5 ? 0.08f * (3 - (n - 1 - k)) : 0; // the last few are a little thinner
            float inset = 0.5f + size * taper;
            int color = k == 0 ? 0xFF9BF27B : k % 2 == 0 ? 0xFF4FC15A : 0xFF46B552;
            float body = size - 2 * inset, rad = Math.min(3, size * 0.3f);
            Draw.roundRect(g, x + inset, y + inset + 0.8f, body, body, rad, Draw.mix(color, 0xFF000000, 0.35f)); // shade below
            Draw.roundRect(g, x + inset, y + inset, body, body - 0.8f, rad, color);
            if (k > 0) Draw.rect(g, x + inset + body * 0.28f, y + inset + body * 0.14f, body * 0.44f, Math.max(1, body * 0.16f), Draw.withAlpha(0xFFFFFF, 0.28f)); // sheen
            if (k == 0) {
                hx = x;
                hy = y;
            }
        }
        face(g, hx, hy, size, now);
        if (!started) Draw.centered(g, tr("uphone.game.swipe"), Phone.W / 2f, BY + ROWS * size + 14, 0xFF8FB89A);
        if (over) over(g, mx, my, tr("uphone.game.over"), String.valueOf(score()), record);
    }

    /** Eyes that look where it goes and a tongue that flicks out now and then, on the head at (x, y). */
    private void face(GuiGraphicsExtractor g, float x, float y, float size, long now) {
        float fx = heading[0], fy = heading[1], sx = -fy, sy = fx; // forward and sideways
        float cx = x + size / 2, cy = y + size / 2;
        // The tongue is out for a short moment every couple of seconds; it does not go through a wall it has hit.
        long phase = now % 2200;
        if (phase < 420 && !over) {
            float len = size * 0.75f * (float) Math.sin(phase / 420.0 * Math.PI);
            float tx = cx + fx * (size * 0.5f), ty = cy + fy * (size * 0.5f), w = Math.max(0.8f, size * 0.09f);
            // The stem, then two points at the end.
            Draw.rect(g, Math.min(tx, tx + fx * len) - (fx == 0 ? w / 2 : 0), Math.min(ty, ty + fy * len) - (fy == 0 ? w / 2 : 0),
                    fx == 0 ? w : len, fy == 0 ? w : len, 0xFFFF3B4E);
            float ex = tx + fx * len, ey = ty + fy * len, tip = Math.max(1.2f, size * 0.2f);
            Draw.rect(g, ex + sx * tip * 0.5f - w / 2, ey + sy * tip * 0.5f - w / 2, w, w, 0xFFFF3B4E);
            Draw.rect(g, ex - sx * tip * 0.5f - w / 2, ey - sy * tip * 0.5f - w / 2, w, w, 0xFFFF3B4E);
        }
        float white = Math.max(1.3f, size * 0.2f), pupil = Math.max(0.7f, size * 0.1f);
        for (int side = -1; side <= 1; side += 2) {
            float ex = cx + fx * size * 0.12f + sx * side * size * 0.24f, ey = cy + fy * size * 0.12f + sy * side * size * 0.24f;
            Draw.circle(g, ex, ey, white, 0xFFFFFFFF);
            Draw.circle(g, ex + fx * white * 0.45f, ey + fy * white * 0.45f, pupil, 0xFF10161C);
        }
    }
}
