package dev.vlads.uphone.ui;

import dev.vlads.uphone.apps.CameraApp;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * What the owner does with the phone on the wall, with no screen opened and nothing taken in hand: the crosshair is
 * on the phone, five buttons light up on its glass, and a press (the left button) works one of them. The shutter has a
 * delay, so that the owner can step away and into the picture. Then the phone itself films: for the length of a
 * recording the game's camera stands where the phone's lens is ({@code CameraMixin}) and the same capture as the
 * camera app's takes the frames of it, so what is saved is what the phone saw, with the owner as one more player in it.
 *
 * <p>This is apart from the phone in the hand ({@link Phone}), which is never out while a phone is on the wall.
 */
public final class PopFilm {
    /** Delays the timer button goes through, in seconds. */
    static final int[] TIMERS = {0, 3, 5, 10};
    /** A press is on the glass if the crosshair is on one of these. */
    public static final int REC = 0, MODE = 1, TIMER = 2, TORCH = 3, TAKE = 4, BUTTONS = 5;
    private static final double HOLD_GROW = 1.35, HOLD_RANGE = 2.0;

    private static int timer = 1;
    private static boolean video = true;
    /** Ticks left before the shutter; -1 when there is no countdown. */
    private static int countdown = -1;
    private static boolean filming, aimed, wasDown, torch;
    private static int held;
    /** F1 was already on when the filming began, so it is left on at the end. */
    private static boolean hidBefore, hiding;

    private PopFilm() {
    }

    // ---- state ----

    public static boolean filming() {
        return filming && Popsocket.own() != null;
    }

    public static boolean aimed() {
        return aimed;
    }

    public static int countdown() {
        return countdown;
    }

    public static boolean video() {
        return video;
    }

    public static int timerSeconds() {
        return TIMERS[timer];
    }

    public static boolean torchOn() {
        return torch && Popsocket.own() != null;
    }

    /** The block in front of the phone, where its torch shines. */
    public static BlockPos torchSpot() {
        Popsocket.Mount m = Popsocket.own();
        return m == null ? null : m.block.relative(m.face);
    }

    /** Where the camera stands while filming: the phone's lens. */
    public static Vec3 eye() {
        return Popsocket.lens(Popsocket.own());
    }

    /** Which way it looks: straight out from the wall. */
    public static float yaw() {
        return Popsocket.own().face.toYRot();
    }

    /** Everything stops: the phone came down, the world was left, or the owner took it off. */
    public static void reset() {
        if (filming) CameraApp.stopRecording(); // what is filmed so far is saved
        filming = false;
        showGui();
        countdown = -1;
        torch = false;
        aimed = false;
        wasDown = false;
        held = 0;
    }

    /** Ends a filming by hand. */
    public static void stop() {
        if (!filming) return;
        CameraApp.stopRecording();
        filming = false;
        showGui();
    }

    /** While the phone films, the player sees what it sees and nothing else: no hand, hotbar, crosshair or words. */
    private static void hideGui(Minecraft mc) {
        if (hiding) return;
        hiding = true;
        hidBefore = mc.gui.hud.isHidden();
        if (!hidBefore) mc.gui.hud.toggle();
    }

    private static void showGui() {
        if (!hiding) return;
        hiding = false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.hud.isHidden() != hidBefore) mc.gui.hud.toggle();
    }

    // ---- the buttons ----

    /** A press on one of the buttons. */
    public static void press(int button) {
        Minecraft mc = Minecraft.getInstance();
        if (Popsocket.own() == null || mc.player == null || filming) return;
        Phone.sound(SoundEvents.UI_BUTTON_CLICK.value(), 1f, 1.3f);
        switch (button) {
            case REC -> {
                if (countdown >= 0) { // a second press while it counts calls it off
                    countdown = -1;
                } else if (TIMERS[timer] == 0) {
                    fire(mc);
                } else {
                    countdown = TIMERS[timer] * 20;
                    beep(mc);
                }
            }
            case MODE -> video = !video;
            case TIMER -> timer = (timer + 1) % TIMERS.length;
            case TORCH -> torch = !torch;
            case TAKE -> Popsocket.remove(true);
            default -> {
            }
        }
    }

    private static void fire(Minecraft mc) {
        boolean started = video ? CameraApp.wallRecord() : CameraApp.wallPhoto();
        if (!started) {
            mc.gui.hud.setOverlayMessage(Component.translatable("uphone.popsocket.busy"), false);
            return;
        }
        filming = true;
        held = 0;
        hideGui(mc);
    }

    private static void beep(Minecraft mc) {
        Vec3 c = Popsocket.own().center();
        mc.level.playLocalSound(c.x, c.y, c.z, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.PLAYERS, 1f, 1.6f, false);
    }

    // ---- every tick ----

    public static void tick(Minecraft mc, boolean placing) {
        Popsocket.Mount m = Popsocket.own();
        if (m == null || mc.player == null || mc.level == null) {
            if (filming || countdown >= 0 || torch) reset();
            return;
        }
        if (dev.vlads.uphone.ui.Battery.dead()) torch = false;
        if (filming) {
            aimed = false;
            followFilming(mc);
            return;
        }
        boolean free = mc.gui.screen() == null && !placing;
        aimed = free && Popsocket.canTouch(m, mc.player.getGameProfile().name())
                && Popsocket.aimedAt(m, aimed ? HOLD_RANGE : Popsocket.USE_RANGE, aimed ? HOLD_GROW : 1.0);
        boolean down = mc.mouseHandler.isLeftPressed();
        if (aimed && down && !wasDown) {
            int b = buttonAt(mc);
            if (b >= 0) press(b);
        }
        wasDown = down;
        if (countdown > 0) {
            countdown--;
            if (countdown > 0 && countdown % 20 == 0) beep(mc);
            if (countdown % (countdown <= 20 ? 4 : 10) == 0) {
                Vec3 l = Popsocket.lens(m);
                mc.level.addParticle(new DustParticleOptions(0xFF2020, 0.7f), l.x, l.y, l.z, 0, 0, 0);
            }
        } else if (countdown == 0) {
            countdown = -1;
            fire(mc);
        }
    }

    /** While it films: until the recording ends by itself or by hand, or the photo has been taken. */
    private static void followFilming(Minecraft mc) {
        held++;
        boolean over = video ? !CameraApp.recording() && held > 2 : held > 40 || held > 3 && !CameraApp.photoPending();
        if (!over) {
            return;
        }
        filming = false;
        showGui();
    }

    // ---- the glass ----

    /** The five buttons, in GUI units: x, y, width, height of each; null if the phone is out of sight. */
    static float[][] layout(int gw, int gh) {
        float[] r = Popsocket.hudRect(gw, gh);
        Popsocket.Mount m = Popsocket.own();
        if (r == null || m == null) return null;
        float hh = r[2], w = hh * m.model().bodyW() / m.model().bodyH() * 0.84f, h = hh * 0.78f;
        float x = r[0] - w / 2, y = r[1] - h / 2 + hh * 0.03f, gap = hh * 0.012f, row = h / BUTTONS;
        float[][] out = new float[BUTTONS][];
        for (int i = 0; i < BUTTONS; i++) out[i] = new float[]{x, y + i * row + gap, w, row - gap * 2};
        return out;
    }

    /** The button under the crosshair, or -1. */
    static int buttonAt(Minecraft mc) {
        int gw = mc.getWindow().getGuiScaledWidth(), gh = mc.getWindow().getGuiScaledHeight();
        float[][] l = layout(gw, gh);
        if (l == null) return -1;
        for (int i = 0; i < l.length; i++) {
            if (Draw.inside(gw / 2.0, gh / 2.0, l[i][0], l[i][1], l[i][2], l[i][3])) return i;
        }
        return -1;
    }

    private static String label(int i) {
        return switch (i) {
            case REC -> countdown >= 0 ? I18n.get("uphone.popsocket.btn.cancel", (countdown + 19) / 20)
                    : I18n.get(video ? "uphone.popsocket.btn.rec" : "uphone.popsocket.btn.shoot");
            case MODE -> I18n.get(video ? "uphone.popsocket.btn.video" : "uphone.popsocket.btn.photo");
            case TIMER -> TIMERS[timer] == 0 ? I18n.get("uphone.popsocket.btn.timer_off")
                    : I18n.get("uphone.popsocket.btn.timer", TIMERS[timer]);
            case TORCH -> I18n.get(torch ? "uphone.popsocket.btn.torch_on" : "uphone.popsocket.btn.torch_off");
            default -> I18n.get("uphone.popsocket.btn.take");
        };
    }

    /** HUD element: the buttons over the glass of the phone looked at. */
    public static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!aimed || filming || mc.player == null) return;
        int gw = mc.getWindow().getGuiScaledWidth(), gh = mc.getWindow().getGuiScaledHeight();
        float[][] l = layout(gw, gh);
        if (l == null) return;
        int hover = buttonAt(mc);
        float oldK = Draw.k;
        boolean oldNight = Draw.night;
        Draw.k = (float) mc.getWindow().getGuiScale();
        Draw.night = false;
        try {
            float x0 = l[0][0], y0 = l[0][1], x1 = x0 + l[0][2], y1 = l[BUTTONS - 1][1] + l[BUTTONS - 1][3];
            float pad = Math.max(2, l[0][3] * 0.18f);
            Draw.roundRect(g, x0 - pad, y0 - pad, x1 - x0 + pad * 2, y1 - y0 + pad * 2, pad * 1.6f, 0xE0101014);
            for (int i = 0; i < BUTTONS; i++) {
                float[] b = l[i];
                boolean on = i == hover;
                int fill = i == REC ? (on ? 0xFFFF5A52 : 0xFFD6342C) : i == TAKE ? (on ? 0xFF59595F : 0xFF3A3A40)
                        : i == TORCH && torch ? (on ? 0xFFFFD84D : 0xFFE0B52E) : on ? 0xFF59595F : 0xFF2C2C31;
                Draw.roundRect(g, b[0], b[1], b[2], b[3], b[3] / 2.2f, fill);
                String s = label(i);
                float scale = Math.min(b[3] * 0.52f / 9f, (b[2] - 6) / Math.max(1, Draw.font().width(s)));
                int ink = i == TORCH && torch ? 0xFF1A1A1A : 0xFFFFFFFF;
                Draw.centered(g, s, b[0] + b[2] / 2, b[1] + (b[3] - 9 * scale) / 2, scale, ink);
            }
        } finally {
            Draw.k = oldK;
            Draw.night = oldNight;
        }
    }
}
