package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayDeque;
import java.util.Random;

/** The snake: swipe or use the arrows, eat the apples, do not run into yourself or the wall. */
public class SnakeApp extends GameApp {
    private static final int COLS = 16, ROWS = 22;
    private static final float CELL = 11, BX = (Phone.W - COLS * CELL) / 2f, BY = 80;

    private final Random random = new Random();
    /** Cells as y * COLS + x, the head first. */
    private final ArrayDeque<Integer> body = new ArrayDeque<>();
    /** Turns asked for and not yet taken, two at most, so that a quick corner is not lost. */
    private final ArrayDeque<int[]> turns = new ArrayDeque<>();
    private int[] heading;
    private int apple, wait;
    private boolean started, over, record;

    public SnakeApp() {
        super("snake");
        restart();
    }

    private void restart() {
        body.clear();
        turns.clear();
        for (int i = 0; i < 3; i++) body.add(ROWS / 2 * COLS + 5 - i);
        heading = new int[]{1, 0};
        started = over = record = false;
        placeApple();
    }

    private int score() {
        return body.size() - 3;
    }

    private void placeApple() {
        do apple = random.nextInt(COLS * ROWS);
        while (body.contains(apple) && body.size() < COLS * ROWS);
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
        if (!playing() || !started || over) return;
        if (++wait < Math.max(2, 4 - score() / 8)) return; // faster as it grows
        wait = 0;
        if (!turns.isEmpty()) heading = turns.poll();
        int head = body.peekFirst(), x = head % COLS + heading[0], y = head / COLS + heading[1];
        int next = y * COLS + x;
        boolean eats = next == apple;
        Integer tail = eats ? null : body.pollLast(); // the tail moves out of the way first
        if (x < 0 || x >= COLS || y < 0 || y >= ROWS || body.contains(next)) {
            if (tail != null) body.addLast(tail); // crashed: it stays as it was
            end();
            return;
        }
        body.addFirst(next);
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
        Draw.roundRect(g, BX - 3, BY - 3, COLS * CELL + 6, ROWS * CELL + 6, 5, 0xFF1D3323);
        int i = 0;
        for (int cell : body) {
            float x = BX + cell % COLS * CELL, y = BY + cell / COLS * CELL;
            Draw.roundRect(g, x + 0.5f, y + 0.5f, CELL - 1, CELL - 1, 3, i++ == 0 ? 0xFF9BF27B : 0xFF4FC15A);
        }
        Draw.circle(g, BX + apple % COLS * CELL + CELL / 2, BY + apple / COLS * CELL + CELL / 2, CELL / 2 - 1, 0xFFFF453A);
        if (!started) Draw.centered(g, tr("uphone.game.swipe"), Phone.W / 2f, BY + ROWS * CELL + 14, 0xFF8FB89A);
        if (over) over(g, mx, my, tr("uphone.game.over"), String.valueOf(score()), record);
    }
}
