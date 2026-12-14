package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import net.minecraft.world.phys.Vec3;

/**
 * The phone's battery. It charges near a light: a torch, a lantern, a campfire, the brighter the faster. Much faster
 * pressed right against a block of redstone, with sparks winding up around the player. The sun does
 * not count, and neither does the phone's own torch. It runs down while the screen is on, faster in a game, with the
 * camera or in a call, and a little more while its owner runs. A flat phone shows nothing but that it is flat until it
 * has a little charge again.
 */
public final class Battery {
    /** Percent a tick, 20 ticks a second: full to flat in 90 minutes of screen; 60 with a game or the camera. */
    private static final float DRAIN = 100f / (90 * 60 * 20), HEAVY = 1.5f, RUNNING = DRAIN * 0.7f;
    /** Flat to full in 2 minutes at the brightest light, about 16 at the weakest that charges. */
    private static final float BRIGHTEST = 100f / (2 * 60 * 20);
    private static final int WEAKEST_LIGHT = 8;
    /** Flat to full in 40 seconds against a block of redstone. */
    private static final float CONTACT = 100f / (40 * 20);
    /** How near a block of redstone counts as touching it, in blocks. */
    private static final double TOUCH = 0.1;
    /** How long the screen shows the fast charging mark: then it would only be in the way, and the icon stays green. */
    private static final long MARK_MS = 3000;
    private static final float LOW = 20, SWITCH_ON = 5;
    private static final int SAVE_EVERY = 60 * 20;
    private static final int GREEN = 0xFF34C759, RED = 0xFFFF3B30;

    private static boolean out, changed;
    /** The light the phone is charging from, 0 for none. */
    private static int light;
    private static int ticks, torchless;
    /** The block of redstone the player is pressed against, or null. */
    private static BlockPos charger;
    private static long pluggedAt;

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

    /** By a light or against redstone, and not yet full. */
    public static boolean charging() {
        return PhoneConfig.get().battery && powered() && level() < 100;
    }

    private static boolean powered() {
        return light > 0 || charger != null;
    }

    /** Charging the fast way. */
    private static boolean fast() {
        return charger != null && charging();
    }

    /** Running low, and not being charged. */
    static boolean low() {
        return PhoneConfig.get().battery && level() <= LOW && !dead();
    }

    /** Percent a tick that so much block light gives. */
    static float chargeRate(int light) {
        return light < WEAKEST_LIGHT ? 0 : BRIGHTEST * (light - WEAKEST_LIGHT + 1) / (16 - WEAKEST_LIGHT);
    }

    /**
     * Called every client tick.
     *
     * @param screen whether the screen is lit
     * @param heavy  a game, the camera or a call
     */
    static void tick(Minecraft mc, boolean phoneOut, boolean screen, boolean heavy) {
        if (mc.player == null || mc.level == null) {
            light = 0;
            charger = null;
            flush();
            return;
        }
        boolean moved = out != phoneOut;
        out = phoneOut;
        PhoneConfig cfg = PhoneConfig.get();
        if (!cfg.battery || mc.isPaused()) return;
        // The phone's own torch stands where the player does; its light lingers a moment after it is switched off.
        torchless = Torch.on() ? 0 : torchless + 1;
        if (++ticks % 10 == 0) light = torchless < 20 ? 0 : lightAt(mc);
        if (ticks % 5 == 0) {
            BlockPos touched = touching(mc);
            if (touched != null && charger == null && cfg.charge < 100) {
                pluggedAt = System.currentTimeMillis();
                Phone.alert(SoundEvents.AMETHYST_BLOCK_CHIME, 1.6f, 1);
            }
            charger = touched;
        }
        if (moved && phoneOut) pluggedAt = System.currentTimeMillis(); // taken out while plugged in: shown once more

        float before = cfg.charge;
        float used = 0;
        if (!cfg.flat) {
            if (screen) used += heavy ? DRAIN * HEAVY : DRAIN;
            if (mc.player.isSprinting()) used += RUNNING;
        }
        cfg.charge = Math.max(0, Math.min(100, before + (charger != null ? CONTACT : chargeRate(light)) - used));
        if (charger != null && cfg.charge < 100) sparks(mc);
        if (charger != null && before < 100 && cfg.charge >= 100) Phone.alert(SoundEvents.NOTE_BLOCK_CHIME.value(), 2, 0.5f);
        changed |= cfg.charge != before;
        boolean flat = cfg.charge <= 0 || cfg.flat && cfg.charge < SWITCH_ON;
        boolean switched = flat != cfg.flat;
        cfg.flat = flat;
        if (before > LOW && cfg.charge <= LOW) warn();
        // Not every tick: when the phone comes out or goes away, runs out or comes back, and once a minute.
        if (moved || switched || ticks % SAVE_EVERY == 0) flush();
    }

    /** The block light where the player is: what torches and fires give, not the sky. */
    private static int lightAt(Minecraft mc) {
        int here = Math.max(mc.level.getBrightness(LightLayer.BLOCK, mc.player.blockPosition()),
                mc.level.getBrightness(LightLayer.BLOCK, BlockPos.containing(mc.player.getEyePosition())));
        return here >= WEAKEST_LIGHT ? here : 0;
    }

    /** A block of redstone the player's body touches, from any side or from above, or null. */
    private static BlockPos touching(Minecraft mc) {
        AABB body = mc.player.getBoundingBox().inflate(TOUCH);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ),
                BlockPos.containing(body.maxX, body.maxY, body.maxZ))) {
            if (mc.level.getBlockState(pos).is(Blocks.REDSTONE_BLOCK)) return pos.immutable();
        }
        return null;
    }

    /** Sparks jumping off the block and winding up around the player; only this player's game shows them. */
    private static void sparks(Minecraft mc) {
        var random = mc.player.getRandom();
        Vec3 feet = mc.player.position();
        double up = 0.1 + 1.3 * (ticks % 16) / 16.0;
        for (int i = 0; i < 2; i++) {
            double turn = ticks * 0.45 + Math.PI * i;
            double x = feet.x + Math.cos(turn) * 0.55, z = feet.z + Math.sin(turn) * 0.55;
            mc.level.addParticle(DustParticleOptions.REDSTONE, x, feet.y + up, z, 0, 0, 0);
            mc.level.addParticle(DustParticleOptions.REDSTONE, x, feet.y + up - 0.15, z, 0, 0, 0);
        }
        // Where the body and the block meet: the point of the block nearest to the knees.
        double x = Math.clamp(feet.x, charger.getX(), charger.getX() + 1.0), y = Math.clamp(feet.y + 0.5, charger.getY(), charger.getY() + 1.0),
                z = Math.clamp(feet.z, charger.getZ(), charger.getZ() + 1.0);
        mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK, x + (random.nextDouble() - 0.5) * 0.6, y + 0.05,
                z + (random.nextDouble() - 0.5) * 0.6, 0, 0, 0);
    }

    /** Against redstone a green mark fills up. Otherwise, below a fifth the screen reddens and a mark says so. */
    static void lowMark(GuiGraphicsExtractor g, float x, float w, float h) {
        if (fast() && System.currentTimeMillis() - pluggedAt < MARK_MS) {
            fastMark(g, x + w / 2);
            return;
        }
        if (!low()) return;
        Draw.rect(g, x, 0, w, h, 0x1CFF2010);
        float cx = x + w / 2, y = Phone.STATUS + 2;
        String text = percent() + "%";
        float wide = Draw.font().width(text) + 30;
        Draw.roundRect(g, cx - wide / 2, y, wide, 14, 7, charging() ? 0xE61E3A24 : 0xE65A1410);
        Draw.roundRect(g, cx - wide / 2 + 6, y + 3.5f, 13, 7, 2, 0x66FFFFFF);
        Draw.roundRect(g, cx - wide / 2 + 7, y + 4.5f, 3, 5, 1, charging() ? GREEN : RED);
        Draw.text(g, text, cx - wide / 2 + 23, y + 3, 0xFFFFFFFF);
    }

    private static void fastMark(GuiGraphicsExtractor g, float cx) {
        String text = I18n.get("uphone.battery.fast_percent", percent());
        float wide = Math.max(90, Draw.font().width(text) + 20), y = Phone.STATUS + 2;
        float pulse = (float) (Math.sin(System.currentTimeMillis() / 180.0) + 1) / 2;
        Draw.roundRect(g, cx - wide / 2, y, wide, 19, 8, 0xEE12301A);
        Draw.centered(g, text, cx, y + 3, Draw.mix(GREEN, 0xFFFFFFFF, pulse * 0.7f));
        Draw.roundRect(g, cx - wide / 2 + 8, y + 13.5f, wide - 16, 3, 1.5f, 0x44FFFFFF);
        Draw.roundRect(g, cx - wide / 2 + 8, y + 13.5f, Math.max(3, (wide - 16) * level() / 100), 3, 1.5f, GREEN);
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
        Draw.roundRect(g, cx - 23, cy - 41, Math.max(4, 42 * level() / 100), 16, 3, powered() ? GREEN : RED);
        Draw.roundRect(g, cx + 25, cy - 39, 4, 12, 2, 0xFF8E8E93);
        float room = Math.min(w, Phone.COL) - 24, line = cy - 6;
        String title = I18n.get("uphone.battery.empty");
        Draw.centered(g, title, cx, line, Draw.shrink(title, 1, room), 0xFFFFFFFF);
        line += 16;
        for (FormattedCharSequence part : Draw.font().split(Component.literal(I18n.get("uphone.battery.empty_hint")), (int) room)) {
            g.text(Draw.font(), part, Math.round(cx - Draw.font().width(part) / 2f), Math.round(line), 0xFF8E8E93, false);
            line += 11;
        }
        if (powered()) {
            String state = I18n.get(charger != null ? "uphone.battery.fast_percent" : "uphone.battery.charging_percent", percent());
            Draw.centered(g, Draw.fit(state, room), cx, line + 6, GREEN);
        }
    }
}
