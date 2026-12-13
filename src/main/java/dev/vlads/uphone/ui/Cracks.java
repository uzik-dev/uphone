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
 * A phone that falls with its owner cracks: from a few blocks when bare, only from high up in a case. It is repaired
 * free but slowly, or at once for money paid to the seller.
 */
public final class Cracks {
    public static final int PRICE = 15, MAX = 3;
    private static final long FREE_MS = 180_000;
    private static final double BARE_FALL = 4, CASED_FALL = 12;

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
        float[][] blows = {{0.78f, 0.16f}, {0.22f, 0.72f}, {0.55f, 0.45f}};
        List<List<float[]>> levels = new ArrayList<>();
        for (int level = 0; level < MAX; level++) {
            List<float[]> lines = new ArrayList<>();
            int rays = 5 + level * 2;
            for (int ray = 0; ray < rays; ray++) {
                double angle = Math.PI * 2 * ray / rays + random.nextDouble() * 0.6;
                float x = blows[level][0], y = blows[level][1];
                for (int step = 0; step < 3; step++) {
                    float length = 0.07f + random.nextFloat() * (0.08f + 0.04f * level);
                    double bend = angle + (random.nextDouble() - 0.5) * 0.9;
                    float nx = clamp(x + (float) Math.cos(bend) * length), ny = clamp(y + (float) Math.sin(bend) * length * 0.55f);
                    lines.add(new float[]{x, y, nx, ny});
                    x = nx;
                    y = ny;
                }
            }
            levels.add(lines);
        }
        return levels;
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
        // The hurt comes from the server a moment after the landing.
        if (landed > 0 && landed-- > 0 && p.hurtTime > 0) {
            landed = 0;
            double needed = PhoneStyle.own().cover() == PhoneStyle.Case.NONE ? BARE_FALL : CASED_FALL;
            if (fallen > needed && Phone.INSTANCE.isOut() && cfg.cracked < MAX) {
                cfg.cracked++;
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
        for (int level = 0; level < level(); level++) {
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
}
