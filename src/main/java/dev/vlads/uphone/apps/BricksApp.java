package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

/** Bricks: the paddle follows the finger, the ball must not fall past it. */
public class BricksApp extends GameApp {
    private static final int COLS = 8, ROWS = 6, LIVES = 3;
    private static final float BW = 23, BH = 11, GAP = 1.5f, LEFT = (Phone.W - COLS * (BW + GAP) + GAP) / 2f, TOP = 90;
    private static final float PAD_W = 40, PAD_Y = Phone.H - 48, R = 3.5f, CEILING = 80;
    private static final int[] COLORS = {0xFFFF453A, 0xFFFF9F0A, 0xFFFFD60A, 0xFF30D158, 0xFF64D2FF, 0xFFBF5AF2};

    private final boolean[] brick = new boolean[COLS * ROWS];
    private float pad = Phone.W / 2f, x, y, vx, vy;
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
        if (vy > 0 && y + R <= PAD_Y && ny + R >= PAD_Y && Math.abs(nx - pad) <= PAD_W / 2 + R) {
            float speed = (float) Math.hypot(vx, vy);
            float off = Math.max(-1, Math.min(1, (nx - pad) / (PAD_W / 2)));
            vx = speed * off * 0.82f;
            vy = -(float) Math.sqrt(speed * speed - vx * vx);
            ny = PAD_Y - R;
            phone.click();
        }
        for (int i = 0; i < brick.length; i++) {
            if (!brick[i]) continue;
            float bx = LEFT + i % COLS * (BW + GAP), by = TOP + i / COLS * (BH + GAP);
            if (nx + R < bx || nx - R > bx + BW || ny + R < by || ny - R > by + BH) continue;
            brick[i] = false;
            left--;
            score += 10;
            // Back the way it came: off a side if it was beside the brick, else off top or bottom.
            if (x + R <= bx || x - R >= bx + BW) vx = -vx;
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
        float dt = step();
        if (playing()) pad = (float) Math.max(PAD_W / 2, Math.min(Phone.W - PAD_W / 2, mx));
        if (!flying) {
            x = pad;
            y = PAD_Y - R;
        } else if (!over) {
            // Twice per frame, so a fast ball does not jump through a brick.
            move(dt / 2);
            if (flying) move(dt / 2);
        }
        header(g, tr("uphone.game.score", score), tr("uphone.game.best", Math.max(best(), score)));
        for (int i = 0; i < brick.length; i++) {
            if (brick[i]) Draw.roundRect(g, LEFT + i % COLS * (BW + GAP), TOP + i / COLS * (BH + GAP), BW, BH, 2.5f, COLORS[i / COLS]);
        }
        Draw.roundRect(g, pad - PAD_W / 2, PAD_Y, PAD_W, 7, 3.5f, 0xFFE8E8F0);
        if (!over) Draw.circle(g, x, y, R, 0xFFFFFFFF);
        for (int i = 0; i < lives; i++) Draw.circle(g, 16 + i * 11, Phone.H - 22, 3.5f, 0xFFFF453A);
        if (!flying && !over) Draw.centered(g, tr("uphone.game.tap"), Phone.W / 2f, 250, 0xFF8E8EA0);
        if (over) over(g, mx, my, tr("uphone.game.over"), String.valueOf(score), record);
    }
}
