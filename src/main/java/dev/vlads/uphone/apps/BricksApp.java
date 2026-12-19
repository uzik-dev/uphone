package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

/** Bricks: the paddle follows the finger, the ball must not fall past it. */
public class BricksApp extends GameApp {
    private static final int COLS = 8, ROWS = 6, LIVES = 3;
    private static final float BH = 11, GAP = 1.5f, TOP = 90;
    private static final float PAD_Y = Phone.H - 48, R = 3.5f, CEILING = 80;
    private static final int[] COLORS = {0xFFFF453A, 0xFFFF9F0A, 0xFFFFD60A, 0xFF30D158, 0xFF64D2FF, 0xFFBF5AF2};

    private final boolean[] brick = new boolean[COLS * ROWS];
    private float pad = Phone.COL / 2f, x, y, vx, vy;
    /** The width the ball and the paddle were last placed in. */
    private int field = Phone.COL;
    private int score, lives, wall, left;
    private boolean flying, over, record;

    public BricksApp() {
        super("bricks");
        restart();
    }

    private void restart() {
        score = 0;
        wall = 0;
        lives = LIVES;
        flying = over = record = false;
        build();
    }

    private void build() {
        for (int i = 0; i < brick.length; i++) brick[i] = true;
        left = brick.length;
        flying = false;
    }

    private void launch() {
        if (flying || over) return;
        flying = true;
        float speed = 150 + 18 * Math.min(wall, 6);
        vx = speed * 0.5f;
        vy = -speed * 0.866f;
    }

    // The open Duo has the same wall, stretched over its whole width, and a paddle to match.
    private static float brickW() {
        return Ui.broad() ? 70 : 23;
    }

    private static float wallX() {
        return (Phone.W - COLS * (brickW() + GAP) + GAP) / 2f;
    }

    private static float padW() {
        return Ui.broad() ? 56 : 40;
    }

    @Override
    public boolean click(double mx, double my) {
        if (!over) launch();
        else if (onAgain(mx, my)) {
            restart();
            phone.click();
        }
        return true;
    }

    private void move(float dt) {
        float nx = x + vx * dt, ny = y + vy * dt;
        if (nx < R && vx < 0 || nx > Phone.W - R && vx > 0) {
            vx = -vx;
            nx = x;
        }
        if (ny < CEILING + R && vy < 0) {
            vy = -vy;
            ny = y;
        }
        // The paddle sends the ball off steeper or flatter depending on where it lands.
        if (vy > 0 && y + R <= PAD_Y && ny + R >= PAD_Y && Math.abs(nx - pad) <= padW() / 2 + R) {
            float speed = (float) Math.hypot(vx, vy);
            float off = Math.max(-1, Math.min(1, (nx - pad) / (padW() / 2)));
            vx = speed * off * 0.82f;
            vy = -(float) Math.sqrt(speed * speed - vx * vx);
            ny = PAD_Y - R;
            phone.click();
        }
        float bw = brickW(), wallX = wallX();
        for (int i = 0; i < brick.length; i++) {
            if (!brick[i]) continue;
            float bx = wallX + i % COLS * (bw + GAP), by = TOP + i / COLS * (BH + GAP);
            if (nx + R < bx || nx - R > bx + bw || ny + R < by || ny - R > by + BH) continue;
            brick[i] = false;
            left--;
            score += 10;
            // Back the way it came: off a side if it was beside the brick, else off top or bottom.
            if (x + R <= bx || x - R >= bx + bw) vx = -vx;
            else vy = -vy;
            nx = x;
            ny = y;
            Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1 + (ROWS - i / COLS) * 0.1f, 0.3f);
            break;
        }
        x = nx;
        y = ny;
        if (left == 0) {
            wall++;
            build();
        } else if (y > Phone.H) {
            flying = false;
            if (--lives == 0) {
                over = true;
                record = record(score, false);
                Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.8f);
            }
        }
    }

    @Override
    public int background() {
        return 0xFF12121C;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        float dt = step(), padW = padW();
        if (field != Phone.W) { // the Duo folded or opened: everything keeps its place across the width
            float s = (float) Phone.W / field;
            pad *= s;
            x = Math.max(R, Math.min(Phone.W - R, x * s));
            field = Phone.W;
        }
        // No pointer (-1) while the phone is moving: the paddle stays where it is.
        if (playing() && mx != -1) pad = (float) Math.max(padW / 2, Math.min(Phone.W - padW / 2, mx));
        if (!flying) {
            x = pad;
            y = PAD_Y - R;
        } else if (!over) {
            // Twice per frame, so a fast ball does not jump through a brick.
            move(dt / 2);
            if (flying) move(dt / 2);
        }
        header(g, tr("uphone.game.score", score), tr("uphone.game.best", Math.max(best(), score)));
        float bw = brickW(), wallX = wallX();
        for (int i = 0; i < brick.length; i++) {
            if (!brick[i]) continue;
            float bx = wallX + i % COLS * (bw + GAP), by = TOP + i / COLS * (BH + GAP);
            int c = COLORS[i / COLS];
            Draw.roundRect(g, bx, by, bw, BH, 2.5f, Draw.mix(c, 0xFF000000, 0.4f)); // the edge underneath
            Draw.roundRect(g, bx, by, bw, BH - 1.2f, 2.5f, c);
            Draw.rect(g, bx + 1.5f, by + 0.8f, bw - 3, 1.4f, Draw.mix(c, 0xFFFFFFFF, 0.55f)); // light along the top
            Draw.rect(g, bx + bw * 0.12f, by + BH * 0.45f, bw * 0.18f, 1.1f, Draw.withAlpha(0xFFFFFF, 0.3f)); // glint
        }
        Draw.roundRect(g, pad - padW / 2, PAD_Y + 1.5f, padW, 7, 3.5f, 0xFF6F7390);
        Draw.roundRect(g, pad - padW / 2, PAD_Y, padW, 6, 3f, 0xFFE8E8F0);
        Draw.rect(g, pad - padW / 2 + 3, PAD_Y + 1, padW - 6, 1.2f, 0xFFFFFFFF);
        if (!over) {
            Draw.circle(g, x, y, R + 3, Draw.withAlpha(0xFFFFFF, 0.1f)); // a soft glow round the ball
            Draw.circle(g, x, y + 0.8f, R, 0x66000000);
            Draw.circle(g, x, y, R, 0xFFFFFFFF);
            Draw.circle(g, x - R * 0.3f, y - R * 0.3f, R * 0.35f, 0xFFB9D7FF);
        }
        for (int i = 0; i < lives; i++) Draw.circle(g, 16 + i * 11, Phone.H - 22, 3.5f, 0xFFFF453A);
        if (!flying && !over) Draw.centered(g, tr("uphone.game.tap"), Phone.W / 2f, 250, 0xFF8E8EA0);
        if (over) over(g, mx, my, tr("uphone.game.over"), String.valueOf(score), record);
    }
}
