package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.net.Wallet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * A phone that falls with its owner cracks by the height of the fall: from 4 blocks a small crack, from 20 a web, from
 * 60 strong cracks with coloured stripes, from 150 broken like a photo (black spots, stripes, a flickering bottom). A
 * case takes one level off. A fall that kills counts too, and the cracks stay until the screen is repaired. It is
 * repaired free but slowly, or at once for money paid to the seller.
 */
public final class Cracks {
    public static final int PRICE = 15, MAX = 4;
    /** The relay passes on cracks up to this level to the others; above it they see this one. */
    private static final int SHARED = 3;
    private static final long FREE_MS = 180_000;
    /** The height of the fall (blocks) where each level starts. */
    private static final double[] FROM = {4, 20, 60, 150};

    /** The lines of each level as shares of the screen: x0, y0, x1, y1. A level shows those of the ones before too. */
    public static final List<List<float[]>> LINES = lines();

    /** The highest point of the fall under way; NaN on the ground. */
    private static double peak = Double.NaN, fallen;
    /** Ticks left to see whether the landing hurt. */
    private static int landed;

    private Cracks() {
    }

    private static List<List<float[]>> lines() {
        Random random = new Random(11); // the same cracks for everyone
        float[][] blows = {{0.78f, 0.16f}, {0.4f, 0.5f}, {0.6f, 0.4f}, {0.3f, 0.62f}};
        int[] rays = {4, 9, 11, 14};
        List<List<float[]>> levels = new ArrayList<>();
        for (int level = 0; level < MAX; level++) {
            List<float[]> lines = new ArrayList<>();
            float[][] ring = new float[rays[level]][]; // where the last step of each ray ended
            float[][] before = new float[rays[level]][];
            for (int ray = 0; ray < rays[level]; ray++) {
                double angle = Math.PI * 2 * ray / rays[level] + random.nextDouble() * 0.6;
                float x = blows[level][0], y = blows[level][1];
                for (int step = 0; step < (level == 0 ? 2 : 3); step++) {
                    float length = 0.06f + random.nextFloat() * (0.07f + 0.04f * level);
                    double bend = angle + (random.nextDouble() - 0.5) * 0.9;
                    float nx = clamp(x + (float) Math.cos(bend) * length), ny = clamp(y + (float) Math.sin(bend) * length * 0.55f);
                    lines.add(new float[]{x, y, nx, ny});
                    if (step == 0) before[ray] = new float[]{nx, ny};
                    x = nx;
                    y = ny;
                }
                ring[ray] = new float[]{x, y};
            }
            if (level >= 1) { // a web: the rays are tied together across, near the middle and at their ends
                for (int ray = 0; ray < rays[level]; ray++) {
                    int next = (ray + 1) % rays[level];
                    lines.add(new float[]{before[ray][0], before[ray][1], before[next][0], before[next][1]});
                    if (level >= 2) lines.add(new float[]{ring[ray][0], ring[ray][1], ring[next][0], ring[next][1]});
                }
            }
            levels.add(lines);
        }
        return levels;
    }

    /** The level a fall of this many blocks makes, 0 for none; a case takes one off. */
    public static int levelFor(double fall, boolean cased) {
        int level = 0;
        for (int i = 0; i < FROM.length; i++) if (fall >= FROM[i]) level = i + 1;
        return cased ? Math.max(0, level - 1) : level;
    }

    /** The level others are told: the relay takes up to 3. */
    public static int shared() {
        return Math.min(level(), SHARED);
    }

    private static float clamp(float v) {
        return Math.max(0.01f, Math.min(0.99f, v));
    }

    public static int level() {
        return Math.max(0, Math.min(MAX, PhoneConfig.get().cracked));
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        var p = mc.player;
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.cracked > 0) repair();
        if (p == null || !cfg.cracks || p.getAbilities().flying || p.isFallFlying() || p.isInWater() || p.isPassenger() || p.isSpectator()
                || p.onClimbable() || p.getAbilities().invulnerable) {
            peak = Double.NaN;
            landed = 0;
            return;
        }
        if (!p.onGround()) {
            peak = Double.isNaN(peak) ? p.getY() : Math.max(peak, p.getY());
        } else if (!Double.isNaN(peak)) {
            fallen = peak - p.getY();
            peak = Double.NaN;
            landed = 12;
        }
        // The hurt comes from the server a moment after the landing; a fall that kills counts as well.
        boolean died = p.isDeadOrDying();
        if (landed > 0 && landed-- > 0 && (p.hurtTime > 0 || died)) {
            landed = 0;
            int made = levelFor(fallen, PhoneStyle.own().cover() != PhoneStyle.Case.NONE);
            if (made > cfg.cracked && (Phone.INSTANCE.isOut() || died)) {
                cfg.cracked = Math.min(MAX, made);
                cfg.repairAt = 0;
                cfg.save();
                p.playSound(SoundEvents.GLASS_BREAK, 0.6f, 1.6f);
            }
        }
    }

    // ---- repair ----

    /** Seconds until the free repair is done, 0 when none is under way. */
    public static long repairing() {
        long at = PhoneConfig.get().repairAt;
        return at == 0 ? 0 : Math.max(1, (at - System.currentTimeMillis()) / 1000);
    }

    public static void startFree() {
        PhoneConfig cfg = PhoneConfig.get();
        cfg.repairAt = System.currentTimeMillis() + FREE_MS;
        cfg.save();
    }

    /** The command to send for a repair at once; the screen is whole when it is sent. */
    public static String payCommand() {
        PhoneConfig cfg = PhoneConfig.get();
        cfg.paidRepairSince = System.currentTimeMillis();
        cfg.save();
        return "pay " + Shop.SELLER + " " + PRICE + " uphone repair";
    }

    private static void repair() {
        PhoneConfig cfg = PhoneConfig.get();
        boolean done = cfg.repairAt != 0 && System.currentTimeMillis() >= cfg.repairAt || Shop.seller() && cfg.repairAt != 0;
        if (!done && cfg.paidRepairSince != 0) {
            done = Wallet.history().stream().anyMatch(e -> e.sent && e.at >= cfg.paidRepairSince
                    && e.nick.equalsIgnoreCase(Shop.SELLER) && e.cents >= PRICE * 100L);
        }
        if (!done) return;
        cfg.cracked = 0;
        cfg.repairAt = 0;
        cfg.paidRepairSince = 0;
        cfg.save();
    }

    // ---- drawing on the screen ----

    public static void draw(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        int shown = level();
        if (shown >= 4) broken(g, x, y, w, h);
        else if (shown >= 3) stripes(g, x, y, w, h, 3);
        for (int level = 0; level < shown; level++) {
            for (float[] l : LINES.get(level)) {
                float x0 = x + l[0] * w, y0 = y + l[1] * h, dx = (l[2] - l[0]) * w, dy = (l[3] - l[1]) * h;
                float length = (float) Math.hypot(dx, dy);
                g.pose().pushMatrix();
                g.pose().translate(x0, y0);
                g.pose().rotate((float) Math.atan2(dy, dx));
                Draw.rect(g, 0, -0.6f, length, 0.6f, 0x99000000);
                Draw.rect(g, 0, 0, length, 0.6f, 0xCCFFFFFF);
                g.pose().popMatrix();
            }
        }
    }

    /** Thin coloured lines across the glass where the screen below is damaged: {@code count} of them. */
    private static void stripes(GuiGraphicsExtractor g, float x, float y, float w, float h, int count) {
        int[] colors = {0xAAFF2A6D, 0xAA27E8A7, 0xAA3A6BFF, 0xAAFFD60A, 0xAAB84CFF};
        float[] at = {0.17f, 0.34f, 0.37f, 0.64f, 0.81f, 0.9f};
        for (int i = 0; i < count * 2; i++) {
            float sx = x + at[i % at.length] * w, from = y + (i % 3) * 0.12f * h;
            Draw.rect(g, sx, from, i % 2 == 0 ? 1.2f : 0.8f, h * (0.35f + 0.2f * (i % 3)), colors[i % colors.length]);
        }
    }

    /** Broken like a photo of a dropped phone: black spots, stripes, and a bottom that flickers. */
    private static void broken(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        stripes(g, x, y, w, h, 5);
        float[][] spots = {{0.2f, 0.25f, 0.13f}, {0.7f, 0.55f, 0.17f}, {0.45f, 0.8f, 0.1f}, {0.86f, 0.15f, 0.08f}};
        for (float[] s : spots) {
            float cx = x + s[0] * w, cy = y + s[1] * h, r = s[2] * w;
            Draw.circle(g, cx, cy, r, 0xEE000000);
            Draw.circle(g, cx + r * 0.5f, cy - r * 0.3f, r * 0.6f, 0xEE000000); // not round: ink spread
            Draw.circle(g, cx - r * 0.4f, cy + r * 0.5f, r * 0.5f, 0xEE000000);
        }
        // Bands of colour over the middle, the way a dead panel shows.
        Draw.rect(g, x, y + 0.42f * h, w, 3, 0x66FF2A6D);
        Draw.rect(g, x, y + 0.45f * h, w, 1.5f, 0x6627E8A7);
        // The bottom flickers: a new pattern of dark rows about ten times a second.
        Random random = new Random(System.currentTimeMillis() / 90);
        float top = y + h * 0.82f;
        for (float row = top; row < y + h - 1; row += 2) {
            if (random.nextInt(3) == 0) continue;
            Draw.rect(g, x, row, w, 1.5f, random.nextBoolean() ? 0xDD000000 : 0x88B84CFF);
        }
    }
}
