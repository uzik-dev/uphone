package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Slingshot: pull the round cat back and let go, to knock the purple blobs out of their towers. Our own characters.
 * Towers stand on a grid of columns; what loses its support falls.
 */
public class SlingApp extends GameApp {
    private static final float C = 15, GROUND = 372, SLING_X = 34, SLING_Y = GROUND - 44;
    private static final float R = 7, PULL = 34, POWER = 11, GRAVITY = 300;
    private static final int CATS = 3, COLUMNS = 6;

    private static final int WOOD = 0, STONE = 1, GLASS = 2, BLOB = 3;
    private static final float[] HEALTH = {160, 300, 40, 20};

    // Each level as columns, bottom to top: w wood, s stone, g glass, b a blob, . nothing there.
    private static final String[][] LEVELS = {
            {"", "ww", "b", "ww", "", ""},
            {"", "wwb", "g", "wwb", "", ""},
            {"s", "sgb", "wb", "sgb", "s", ""},
            {"", "ssw", "gbw", "gbw", "ssw", ""},
            {"wb", "ss", "wgwb", "wgwb", "ss", "wb"},
            {"sb", "gggb", "sswb", "sswb", "gggb", "sb"}};

    private static final class Block {
        final int column, type;
        float y, speed, from, health;

        Block(int column, int type, float y) {
            this.column = column;
            this.type = type;
            this.y = from = y;
            health = HEALTH[type];
        }

        float x() {
            return towersX() + column * C;
        }
    }

    /** Where the towers stand: further from the sling on the open Duo. */
    private static float towersX() {
        return Ui.broad() ? 270 : 108;
    }

    private final List<Block> blocks = new ArrayList<>();
    private int level, cats, score;
    private float x, y, vx, vy, still;
    /** Where the towers stood in the last frame. */
    private float towers = 108;
    private boolean aiming, flying, over, won, record;
    /** The cat in the air has already hit something. */
    private boolean struck;

    public SlingApp() {
        super("sling");
        build(0);
    }

    private void build(int n) {
        level = n;
        blocks.clear();
        String[] columns = LEVELS[n % LEVELS.length];
        for (int c = 0; c < COLUMNS; c++) {
            for (int row = 0; row < columns[c].length(); row++) {
                int type = "wsgb".indexOf(columns[c].charAt(row));
                if (type >= 0) blocks.add(new Block(c, type, GROUND - (row + 1) * C));
            }
        }
        cats = CATS;
        won = over = record = aiming = false;
        reload();
    }

    private void reload() {
        flying = false;
        x = SLING_X;
        y = SLING_Y;
        vx = vy = still = 0;
    }

    private boolean blobsLeft() {
        for (Block b : blocks) if (b.type == BLOB) return true;
        return false;
    }

    @Override
    public boolean click(double mx, double my) {
        if (over) {
            if (onAgain(mx, my)) {
                if (won) build(level + 1);
                else {
                    score = 0;
                    build(0);
                }
                phone.click();
            }
        } else if (!flying && cats > 0 && Math.hypot(mx - SLING_X, my - SLING_Y) < 40) {
            aiming = true;
            drag(mx, my);
        }
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (!aiming) return;
        float dx = (float) mx - SLING_X, dy = (float) my - SLING_Y, d = (float) Math.hypot(dx, dy);
        if (d > PULL) {
            dx *= PULL / d;
            dy *= PULL / d;
        }
        x = SLING_X + dx;
        y = SLING_Y + dy;
    }

    @Override
    public void release(double mx, double my) {
        if (!aiming) return;
        aiming = false;
        if (Math.hypot(x - SLING_X, y - SLING_Y) < 6) { // let go without a pull: nothing is thrown
            reload();
            return;
        }
        vx = (SLING_X - x) * POWER;
        vy = (SLING_Y - y) * POWER;
        flying = true;
        struck = false;
        cats--;
        Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 1.5f, 0.6f);
    }

    @Override
    public void unfocus() {
        super.unfocus();
        if (aiming) {
            aiming = false;
            reload();
        }
    }

    private void hurt(Block b, float damage) {
        b.health -= damage;
        if (b.health > 0 || !blocks.remove(b)) return;
        score += b.type == BLOB ? 500 : 100;
        Phone.sound(b.type == GLASS ? SoundEvents.GLASS_BREAK : b.type == STONE ? SoundEvents.STONE_BREAK
                : b.type == BLOB ? SoundEvents.SLIME_BLOCK_BREAK : SoundEvents.WOOD_BREAK, 1.2f, 0.5f);
    }

    private void fly(float dt) {
        vy += GRAVITY * dt;
        x += vx * dt;
        y += vy * dt;
        for (Block b : new ArrayList<>(blocks)) {
            float nx = Math.max(b.x(), Math.min(b.x() + C, x)), ny = Math.max(b.y, Math.min(b.y + C, y));
            float dx = x - nx, dy = y - ny;
            if (dx * dx + dy * dy >= R * R) continue;
            struck = true;
            boolean side = Math.abs(dx) > Math.abs(dy);
            // Only a real knock hurts: a cat lying or sliding on a block does not wear it down.
            if (Math.abs(side ? vx : vy) > 40) hurt(b, (float) Math.hypot(vx, vy));
            if (blocks.contains(b)) { // it held: the cat bounces off the side it came to
                if (side) {
                    vx = -vx * 0.3f;
                    x = dx > 0 ? b.x() + C + R : b.x() - R;
                } else {
                    vy = -vy * 0.3f;
                    y = dy > 0 ? b.y + C + R : b.y - R;
                    if (dy < 0) vx *= 0.8f; // and slows on top, as on the ground
                }
            } else {
                vx *= 0.65f;
                vy *= 0.65f;
            }
        }
        if (y + R > GROUND) {
            y = GROUND - R;
            vy = -vy * 0.35f;
            vx *= 0.8f;
        }
        still = Math.hypot(vx, vy) < 25 ? still + dt : 0; // come to rest, on the ground or on a block
    }

    /** Everything without support falls; a long fall breaks a blob, and so does anything landing on one. */
    private void settle(float dt) {
        for (Iterator<Block> it = blocks.iterator(); it.hasNext(); ) {
            Block b = it.next();
            Block under = null;
            for (Block o : blocks) {
                if (o != b && o.column == b.column && o.y > b.y && (under == null || o.y < under.y)) under = o;
            }
            float floor = under == null ? GROUND : under.y;
            if (b.y + C < floor - 0.01f) {
                b.speed += GRAVITY * dt;
                b.y += b.speed * dt;
            }
            if (b.y + C < floor - 0.01f) continue;
            float fell = b.y - b.from;
            b.y = floor - C;
            b.speed = 0;
            b.from = b.y;
            if (b.type == BLOB && fell > C * 0.8f) {
                it.remove();
                score += 500;
                Phone.sound(SoundEvents.SLIME_BLOCK_BREAK, 1.2f, 0.5f);
            } else if (under != null && under.type == BLOB && fell > C * 0.4f) {
                under.health = 0; // taken away on its own turn through the list
            }
        }
        for (Block b : new ArrayList<>(blocks)) if (b.health <= 0) hurt(b, 0);
    }

    private boolean falling() {
        for (Block b : blocks) if (b.speed > 0) return true;
        return false;
    }

    @Override
    public int background() {
        return 0xFF8FD3F4;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        float dt = step();
        if (towers != towersX()) { // the Duo folded or opened: a cat still on its way comes back to be thrown again
            towers = towersX();
            if (flying) {
                if (!struck) cats++;
                reload();
            }
        }
        if (dt > 0 && !over) {
            if (flying) {
                fly(dt / 2);
                fly(dt / 2);
            }
            settle(dt);
            boolean spent = flying && (still > 0.5f || x > Phone.W + R || x < -R);
            if (spent) reload();
            if (!blobsLeft() && !falling()) {
                score += cats * 1000;
                over = won = true;
                record = record(score, false);
                Phone.sound(SoundEvents.PLAYER_LEVELUP, 1.2f, 0.6f);
            } else if (cats == 0 && !flying && !falling() && blobsLeft()) {
                over = true;
                record = record(score, false);
                Phone.sound(SoundEvents.NOTE_BLOCK_BASS.value(), 0.7f, 0.8f);
            }
        }

        // Hills, grass and earth.
        for (int hill = 0; hill < Phone.W; hill += 300) {
            Draw.circle(g, hill + 40, GROUND + 40, 80, 0xFF9BD37A);
            Draw.circle(g, hill + 170, GROUND + 60, 100, 0xFF86C86A);
        }
        Draw.rect(g, 0, GROUND, Phone.W, 7, 0xFF5FA843);
        Draw.rect(g, 0, GROUND + 7, Phone.W, Phone.H - GROUND - 7, 0xFF9A6B3F);

        header(g, tr("uphone.game.score", score), tr("uphone.game.level", level + 1));

        // The fork of the sling, and its band to the cat while it sits there.
        Draw.rect(g, SLING_X - 2, SLING_Y + 10, 4, GROUND - SLING_Y - 10, 0xFF6B4423);
        Draw.rect(g, SLING_X - 9, SLING_Y - 4, 3, 16, 0xFF6B4423);
        Draw.rect(g, SLING_X + 6, SLING_Y - 4, 3, 16, 0xFF6B4423);
        Draw.rect(g, SLING_X - 9, SLING_Y + 10, 18, 3, 0xFF6B4423);
        if (!flying && cats > 0) {
            band(g, SLING_X - 8, SLING_Y - 2, x, y);
            if (aiming) { // where it will go
                float px = x, py = y, sx = (SLING_X - x) * POWER, sy = (SLING_Y - y) * POWER;
                for (int i = 0; i < 12; i++) {
                    px += sx * 0.06f;
                    py += sy * 0.06f;
                    sy += GRAVITY * 0.06f;
                    Draw.circle(g, px, py, 1.5f, 0xBBFFFFFF);
                }
            }
            cat(g, x, y);
            band(g, SLING_X + 7, SLING_Y - 2, x, y);
        } else if (flying) {
            cat(g, x, y);
        }
        // Those waiting their turn.
        for (int i = 0; i < cats - (flying ? 0 : 1); i++) cat(g, 9 + i * 9, GROUND - R);

        for (Block b : blocks) block(g, b);
        if (aiming || flying || cats < CATS || over) {
            if (over) over(g, mx, my, tr(won ? "uphone.game.won" : "uphone.game.over"), String.valueOf(score), record, won);
        } else {
            Draw.centered(g, tr("uphone.game.pull"), Phone.W / 2f, 96, 0xFF1E4A66);
        }
    }

    private static void band(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1) {
        for (int i = 0; i <= 12; i++) {
            float t = i / 12f;
            Draw.circle(g, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, 1.4f, 0xFF4A2A12);
        }
    }

    /** A round orange cat: ears, eyes, a pink nose. */
    private static void cat(GuiGraphicsExtractor g, float x, float y) {
        for (int k = 0; k < 4; k++) {
            Draw.rect(g, x - R + k * 0.4f, y - R - 1 + k, 4.5f - k * 0.5f, 1.2f, 0xFFD9761C);
            Draw.rect(g, x + R - 4.5f + k * 0.1f, y - R - 1 + k, 4.5f - k * 0.5f, 1.2f, 0xFFD9761C);
        }
        Draw.circle(g, x, y, R, 0xFFF59A32);
        Draw.circle(g, x - 2.5f, y - 1.5f, 1.8f, 0xFFFFFFFF);
        Draw.circle(g, x + 2.5f, y - 1.5f, 1.8f, 0xFFFFFFFF);
        Draw.circle(g, x - 2.2f, y - 1.3f, 0.9f, 0xFF222222);
        Draw.circle(g, x + 2.8f, y - 1.3f, 0.9f, 0xFF222222);
        Draw.circle(g, x, y + 2, 1.2f, 0xFFE8718D);
        Draw.rect(g, x - 6, y + 2.5f, 3.5f, 0.7f, 0xFFFFE0BE);
        Draw.rect(g, x + 2.5f, y + 2.5f, 3.5f, 0.7f, 0xFFFFE0BE);
    }

    private static void block(GuiGraphicsExtractor g, Block b) {
        float x = b.x(), y = b.y;
        if (b.type == BLOB) {
            Draw.roundRect(g, x + 0.5f, y + 2, C - 1, C - 2, 6, 0xFF9B5DE5);
            Draw.circle(g, x + 5, y + 7, 2, 0xFFFFFFFF);
            Draw.circle(g, x + 10, y + 7, 2, 0xFFFFFFFF);
            Draw.circle(g, x + 5.3f, y + 7.3f, 1, 0xFF222222);
            Draw.circle(g, x + 9.7f, y + 7.3f, 1, 0xFF222222);
            Draw.rect(g, x + 5, y + 11, 5, 1, 0xFF4B2A7A);
            return;
        }
        boolean hurt = b.health < HEALTH[b.type];
        int edge = b.type == WOOD ? 0xFF8A5A2B : b.type == STONE ? 0xFF5F6470 : 0xFF7FC8E8;
        int body = b.type == WOOD ? 0xFFC68B4A : b.type == STONE ? 0xFF9298A6 : 0xCCCDEFFB;
        Draw.rect(g, x, y, C, C, edge);
        Draw.rect(g, x + 1, y + 1, C - 2, C - 2, body);
        if (b.type == WOOD) {
            Draw.rect(g, x + 2, y + 5, C - 4, 0.8f, edge);
            Draw.rect(g, x + 2, y + 10, C - 4, 0.8f, edge);
        } else if (b.type == STONE) {
            Draw.rect(g, x + 3, y + 4, 3, 2, edge);
            Draw.rect(g, x + 8, y + 9, 4, 2, edge);
        } else {
            for (int k = 0; k < 6; k++) Draw.rect(g, x + 3 + k, y + 10 - k, 1.2f, 1.2f, 0xFFFFFFFF);
        }
        if (hurt) for (int k = 0; k < 8; k++) Draw.rect(g, x + 4 + k + (k % 2) * 1.5f, y + 3 + k, 1, 1.6f, 0xFF3A2A20);
    }
}
