package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.Blocks;

/**
 * The phone's battery: it runs down while the phone is out, fills slowly in the pocket and fast beside a block of
 * redstone. A flat phone shows nothing but that it is flat until it has a little charge again.
 */
public final class Battery {
    /** Percent a tick, 20 ticks a second: full to flat in 90 minutes of use; 60 with the camera or in a call. */
    private static final float DRAIN = 100f / (90 * 60 * 20), HEAVY = 1.5f;
    /** Flat to full: 30 minutes in the pocket, 2 minutes beside redstone. */
    private static final float POCKET = 100f / (30 * 60 * 20), REDSTONE = 100f / (2 * 60 * 20);
    /** How many blocks away a block of redstone still charges. */
    private static final int REACH = 3;
    private static final float LOW = 20, SWITCH_ON = 5;
    private static final int SAVE_EVERY = 60 * 20;
    private static final int GREEN = 0xFF34C759, RED = 0xFFFF3B30;

    private static boolean redstone, out, changed;
    private static int ticks;

    private Battery() {
    }

    /** Charge in percent, 0..100. */
    public static float level() {
        PhoneConfig cfg = PhoneConfig.get();
        return cfg.battery ? cfg.charge : 100;
    }

    /** As the screen says it: 0 only when there is nothing left. */
    public static int percent() {
        return (int) Math.ceil(level());
    }

    /** Ran out, and not yet charged enough to switch on again. */
    public static boolean dead() {
        PhoneConfig cfg = PhoneConfig.get();
        return cfg.battery && cfg.flat;
    }

    /** On redstone and not yet full; the slow recharge in the pocket is not shown as charging. */
    public static boolean charging() {
        return PhoneConfig.get().battery && redstone && level() < 100;
    }

    /** Called every client tick. */
    static void tick(Minecraft mc, boolean phoneOut, boolean heavy) {
        if (mc.player == null || mc.level == null) {
            redstone = false;
            flush();
            return;
        }
        boolean moved = out != phoneOut;
        out = phoneOut;
        PhoneConfig cfg = PhoneConfig.get();
        if (!cfg.battery || mc.isPaused()) return;
        if (++ticks % 10 == 0) redstone = nearRedstone(mc);

        float before = cfg.charge;
        // A flat phone in the hand is switched off: it uses nothing.
        float rate = redstone ? REDSTONE : !out ? POCKET : cfg.flat ? 0 : heavy ? -DRAIN * HEAVY : -DRAIN;
        cfg.charge = Math.max(0, Math.min(100, before + rate));
        changed |= cfg.charge != before;
        boolean flat = cfg.charge <= 0 || cfg.flat && cfg.charge < SWITCH_ON;
        boolean switched = flat != cfg.flat;
        cfg.flat = flat;
        if (before > LOW && cfg.charge <= LOW) warn();
        // Not every tick: when the phone comes out or goes away, runs out or comes back, and once a minute.
        if (moved || switched || ticks % SAVE_EVERY == 0) flush();
    }

    /** Writes the charge down if it has changed since the last time. */
    public static void flush() {
        if (!changed) return;
        changed = false;
        PhoneConfig.get().save();
    }

    private static void warn() {
        if (!PhoneConfig.get().notifications) return;
        Banner.notify(Apps.SETTINGS, I18n.get("uphone.battery.low_title", (int) LOW), I18n.get("uphone.battery.low"));
        Phone.alert(SoundEvents.NOTE_BLOCK_CHIME.value(), 0.8f, 0.5f);
    }

    private static boolean nearRedstone(Minecraft mc) {
        BlockPos at = mc.player.blockPosition();
        for (BlockPos p : BlockPos.betweenClosed(at.offset(-REACH, -REACH, -REACH), at.offset(REACH, REACH, REACH))) {
            if (mc.level.getBlockState(p).is(Blocks.REDSTONE_BLOCK)) return true;
        }
        return false;
    }

    // ---- drawing ----

    private static int ink(int color) {
        return charging() ? GREEN : level() <= LOW ? RED : color;
    }

    /** The battery lying on its side, 24 by 10. */
    static void icon(GuiGraphicsExtractor g, float x, float y, int color) {
        Draw.roundRect(g, x, y, 22, 10, 3, Draw.fade(color, 0.45f));
        float full = 19 * level() / 100;
        if (full > 0) Draw.roundRect(g, x + 1.5f, y + 1.5f, Math.max(1.5f, full), 7, 1.8f, ink(color));
        Draw.roundRect(g, x + 22.5f, y + 3, 1.5f, 4, 0.7f, Draw.fade(color, 0.45f));
    }

    /** The upright battery of an Android status bar, 7 by 11.5 from its cap down. */
    static void upright(GuiGraphicsExtractor g, float x, float y, int color) {
        Draw.rect(g, x + 2, y, 3, 1.5f, level() >= 95 ? ink(color) : Draw.fade(color, 0.45f));
        Draw.roundRect(g, x, y + 1.5f, 7, 10, 1.5f, Draw.fade(color, 0.45f));
        float full = 10 * level() / 100;
        if (full > 0) Draw.roundRect(g, x, y + 11.5f - Math.max(1.5f, full), 7, Math.max(1.5f, full), 1.5f, ink(color));
    }

    /** The whole screen of a flat phone: an empty battery and what to do about it. */
    static void drawEmpty(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        Draw.rect(g, x, y, w, h, 0xFF000000);
        float cx = x + w / 2, cy = y + h / 2;
        Draw.roundRect(g, cx - 28, cy - 46, 52, 26, 7, 0xFF8E8E93);
        Draw.roundRect(g, cx - 25.5f, cy - 43.5f, 47, 21, 5, 0xFF000000);
        Draw.roundRect(g, cx - 23, cy - 41, Math.max(4, 42 * level() / 100), 16, 3, redstone ? GREEN : RED);
        Draw.roundRect(g, cx + 25, cy - 39, 4, 12, 2, 0xFF8E8E93);
        float room = Math.min(w, Phone.COL) - 24, line = cy - 6;
        String title = I18n.get("uphone.battery.empty");
        Draw.centered(g, title, cx, line, Draw.shrink(title, 1, room), 0xFFFFFFFF);
        line += 16;
        for (FormattedCharSequence part : Draw.font().split(Component.literal(I18n.get("uphone.battery.empty_hint")), (int) room)) {
            g.text(Draw.font(), part, Math.round(cx - Draw.font().width(part) / 2f), Math.round(line), 0xFF8E8E93, false);
            line += 11;
        }
        if (redstone) Draw.centered(g, Draw.fit(I18n.get("uphone.battery.charging_percent", percent()), room), cx, line + 6, GREEN);
    }
}
