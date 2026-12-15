package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

/**
 * Switching the phone off and on, with the logo. Held for a moment, the power button switches it off (the logo shows
 * and goes out); pressed on a phone that is off, it switches on (the logo with a bar filling). The same logo shows when
 * a flat phone has been charged enough to start again. Switched off, the screen is black and nothing answers but the
 * button. The first-launch screen {@link Hello} takes the screen before any of it.
 */
public final class Boot {
    private static final long SHUT_MS = 1200, BOOT_MS = 2400;
    /** How long the power button is held to switch off. */
    public static final long HOLD_MS = 1300;
    private static long at;
    private static boolean shutting, booting;

    private Boot() {
    }

    /** Switched off with the button, or going off now. */
    public static boolean off() {
        return PhoneConfig.get().off;
    }

    /** The logo of going off is on screen: the screen is not yet dark. */
    static boolean shutting() {
        return shutting;
    }

    /** Whether something other than the phone's own screen is on the glass: off, going off or on, or saying hello. */
    public static boolean covers() {
        return off() || booting || Hello.active();
    }

    /** Called every client tick. */
    static void tick() {
        long now = System.currentTimeMillis();
        if (shutting && now - at >= SHUT_MS) shutting = false;
        if (booting && now - at >= BOOT_MS) booting = false;
    }

    /** Switches the phone off, with the logo. */
    public static void powerOff() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.off) return;
        cfg.off = true;
        cfg.save();
        shutting = true;
        booting = false;
        at = System.currentTimeMillis();
        Phone.INSTANCE.powerOff();
        Phone.sound(SoundEvents.AMETHYST_BLOCK_RESONATE, 0.6f, 0.7f);
    }

    /** Switches it on, or starts again after being flat. */
    public static void powerOn() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.off) {
            cfg.off = false;
            cfg.save();
        }
        start();
    }

    /** The boot logo, from the beginning. */
    public static void start() {
        booting = true;
        shutting = false;
        at = System.currentTimeMillis();
        Phone.INSTANCE.bootedUp();
        Phone.sound(SoundEvents.AMETHYST_BLOCK_CHIME, 0.9f, 0.8f);
    }

    /** What is on the glass instead of the phone's screen while {@link #covers()}. */
    static void draw(GuiGraphicsExtractor g, float x, float w, float h, double mx, double my) {
        if (Hello.active() && !off() && !booting) {
            Hello.draw(g, x, w, h);
            return;
        }
        Draw.rect(g, x, 0, w, h, 0xFF000000);
        long now = System.currentTimeMillis();
        if (booting) {
            float t = Math.min(1, (now - at) / (float) BOOT_MS);
            float alpha = Math.min(1, t * 6) * Math.min(1, (1 - t) * 8 + 0.0001f);
            logo(g, x + w / 2, h / 2 - 20, alpha, t);
            float bar = 70;
            Draw.roundRect(g, x + w / 2 - bar / 2, h / 2 + 52, bar, 3, 1.5f, Draw.withAlpha(0xFFFFFF, 0.2f * alpha));
            Draw.roundRect(g, x + w / 2 - bar / 2, h / 2 + 52, Math.max(3, bar * t), 3, 1.5f, Draw.withAlpha(0xFFFFFF, 0.9f * alpha));
        } else if (shutting) {
            float t = Math.min(1, (now - at) / (float) SHUT_MS);
            logo(g, x + w / 2, h / 2 - 20, Math.min(1, t * 5) * (1 - t), 1 - t);
        }
    }

    /** The mark: a rounded square with a U, breathing a little as it loads. */
    private static void logo(GuiGraphicsExtractor g, float cx, float cy, float alpha, float t) {
        float breathe = 1 + 0.04f * (float) Math.sin(t * 14);
        float s = 52 * breathe;
        int accent = Style.accent();
        Draw.roundRect(g, cx - s / 2, cy - s / 2, s, s, s * 0.28f, Draw.withAlpha(accent & 0xFFFFFF, alpha));
        float arm = s * 0.12f, span = s * 0.36f, base = cy + s * 0.2f;
        int white = Draw.withAlpha(0xFFFFFF, alpha);
        Draw.rect(g, cx - span / 2, cy - s * 0.22f, arm, base - (cy - s * 0.22f), white);
        Draw.rect(g, cx + span / 2 - arm, cy - s * 0.22f, arm, base - (cy - s * 0.22f), white);
        Draw.roundRect(g, cx - span / 2, base - arm * 1.4f, span, arm * 1.4f, arm * 0.7f, white);
        Draw.centered(g, "UPhone", cx, cy + s * 0.75f, 1.2f, Draw.withAlpha(0xFFFFFF, alpha * 0.85f));
    }
}
