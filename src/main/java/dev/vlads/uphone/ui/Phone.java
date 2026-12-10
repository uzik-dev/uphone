package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.FolderApp;
import dev.vlads.uphone.apps.MessagesApp;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix3x2fStack;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * The phone in the player's hand. It lives on the HUD, so the player keeps running, jumping and looking around
 * while it is out. To tap it, the player switches to touch mode ({@link PhoneInputScreen}): the mouse becomes a
 * cursor and the movement keys still work.
 * <p>
 * The display is drawn in its own units ({@link #W} by {@link #H}) at a whole or half number of real pixels per
 * unit, so the Minecraft font stays crisp.
 */
public final class Phone {
    public static final int W = 200, H = 434, STATUS = 28;
    public static final int GLASS = 0xFF0A0A0C;
    private static final int ICON = 40, GRID_TOP = 46, ROW = 64, DOCK_Y = H - 84, DOCK_H = 66, COLS = 4, ROWS = 5;

    public static final Phone INSTANCE = new Phone();
    /** Raised less than this (of the way to touching), the phone in first person is the solid 3D one. */
    static final float SOLID_UNTIL = 0.5f;

    /** 0 = in the pocket, 1 = in the hand. */
    private final Anim out = new Anim(0.32f, 0);
    /** 0 = held low, 1 = raised for touching. */
    private final Anim touch = new Anim(0.26f, 0);
    private final Anim lock = new Anim(0.38f, 1);
    private final Anim appAnim = new Anim(0.42f, 0, true);
    /** 0 = upright, 1 = on its side, for a full screen video. */
    private final Anim turn = new Anim(0.3f, 0, true);
    private App app;
    private float[] appFrom = {W / 2f - 20, H / 2f - 20, ICON, ICON};
    private long takenOutAt;
    private int page; // home screen page

    // App switcher: the recently used apps as cards, opened by dragging up from the bottom edge and holding.
    private final Anim sw = new Anim(0.3f, 0);
    private final List<App> recents = new java.util.ArrayList<>();
    private float swScroll, swTarget, swStart;
    private int swCard = -1;
    private long dragStartMs;
    private static final float CARD_SCALE = 0.6f;
    private static final Identifier WHITE = UPhone.id("textures/gui/white.png");

    // Layout of the last frame, in GUI units.
    private float ox, oy, unit;
    /** Whether that frame left the body to be drawn with the world, so that the HUD and the world agree. */
    private boolean body3d;
    private long pocketedAt;
    private PhoneModel model = PhoneModel.UPHONE;
    /** Mouse in display units; NaN when the phone is not in touch mode. */
    private double mouseX = Double.NaN, mouseY = Double.NaN;

    // Drag tracking for swipes.
    private boolean dragging, dragFromBottom;
    private double dragStartX, dragStartY, dragX, dragY;
    /** The home screen icon under the press and its place; it opens on release, unless that became a swipe. */
    private App pressedIcon;
    private float[] pressedRect;

    private Phone() {
    }

    // ---- state ----

    public boolean isOut() {
        return out.target() > 0.5f;
    }

    /** 0..1 how far out of the pocket, for the first-person off hand to go down meanwhile. */
    public float outAmount() {
        return out.value();
    }

    /** Make * 10 + colour, the look of this phone for its 3D model. */
    public int looks() {
        return model.ordinal() * 10 + Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length);
    }

    /**
     * True while the phone in the hand is a solid object drawn with the world, face on to the player, with only
     * the display drawn over it on the HUD. Not with a shaderpack: it draws the world's hands with a sway, blur and
     * smoothing of its own, and the body trails behind the display. The whole phone is then flat on the HUD.
     */
    public boolean solid() {
        return held() && !Shaders.inUse();
    }

    /** Held low in first person, where the game draws hands. */
    private boolean held() {
        Minecraft mc = Minecraft.getInstance();
        // In bed and as a spectator the game draws no hands, so the flat phone stays.
        boolean hands = mc.player == null || !mc.player.isSleeping() && !mc.player.isSpectator();
        return hands && mc.options.getCameraType().isFirstPerson() && !Selfie.local() && touch.value() < SOLID_UNTIL;
    }

    /** The held phone is not drawn while a spyglass is used: the game draws no hands then. */
    private boolean behindSpyglass() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && p.isScoping() && held();
    }

    /** What the HUD decided this frame; the world's hands are drawn after it. */
    boolean body3d() {
        return body3d;
    }

    /** The app in front asks for the whole display, and the phone is raised to be turned. */
    private boolean sideways() {
        App a = app();
        return a != null && a.landscape() && isOut() && touching() && !locked() && !switching() && appAnim.done()
                && dev.vlads.uphone.net.Calls.state != dev.vlads.uphone.net.Calls.State.INCOMING;
    }

    /** The top left corner of the turned display, in the upright body's units. */
    private float[] turnedCorner() {
        float cx = model.bodyW() / 2f, cy = model.bodyH() / 2f;
        float dx = model.side + W / 2f - cx, dy = model.top + H / 2f - cy;
        return new float[]{cx + dy - H / 2f, cy - dx - W / 2f};
    }

    public boolean touching() {
        return touch.target() > 0.5f;
    }

    public void toggle() {
        if (isOut()) putAway();
        else takeOut();
    }

    public void takeOut() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || isOut()) return;
        out.go(1);
        takenOutAt = System.currentTimeMillis();
        // Locked only after lying in the pocket for the time chosen in Settings.
        if (takenOutAt - pocketedAt >= PhoneConfig.get().autoLock * 1000L) lock.set(1);
        sound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.4f, 0.5f);
    }

    public void putAway() {
        if (!isOut()) return;
        touch(false);
        out.go(0);
        sw.set(0);
        pocketedAt = System.currentTimeMillis();
        if (app != null) app.hidden();
        Messenger.viewing = null;
        sound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.1f, 0.4f);
    }

    /** Touch mode on or off: a cursor for the phone while the player keeps moving. */
    public void touch(boolean on) {
        Minecraft mc = Minecraft.getInstance();
        if (on) {
            if (!isOut()) takeOut();
            touch.go(1);
            if (!(mc.gui.screen() instanceof PhoneInputScreen)) mc.gui.setScreen(new PhoneInputScreen());
        } else {
            touchEnded();
            if (mc.gui.screen() instanceof PhoneInputScreen) mc.gui.setScreen(null);
        }
    }

    /** The touch screen went away (Esc, another screen opened over it): back to looking around. */
    void touchEnded() {
        touch.go(0);
        mouseX = mouseY = Double.NaN;
        dragging = false;
        pressedIcon = null;
        if (app != null) app.unfocus();
    }

    public void openApp(App next, float[] from) {
        if (app != null && app != next) {
            app.hidden();
            if (app.overlay()) appAnim.set(0); // the app grows out of its icon in the folder
        }
        app = next;
        if (!next.overlay()) { // a folder is not one of the recent apps
            recents.remove(next);
            recents.add(0, next);
        }
        sw.go(0);
        appFrom = from != null ? from : new float[]{W / 2f - ICON / 2f, H / 2f - ICON / 2f, ICON, ICON};
        app.open(this);
        appAnim.go(1);
        click();
    }

    public void goHome() {
        if (app != null && app.back()) return;
        toHome();
    }

    private void toHome() {
        sw.go(0);
        if (app != null) app.hidden();
        appAnim.go(0);
    }

    public boolean switching() {
        return sw.target() > 0.5f;
    }

    /** Shows the recently used apps; the open app, if any, goes back to the home screen first. */
    public void openSwitcher() {
        if (locked() || recents.isEmpty() || switching()) return;
        if (app != null && appAnim.target() > 0.5f) toHome();
        swScroll = swTarget = 0;
        sw.go(1);
        click();
    }

    private float cardSpacing() {
        return W * CARD_SCALE + 12;
    }

    /** The rectangle of card i in display units, with the switcher fully open. */
    private float[] cardRect(int i, float scroll) {
        float cw = W * CARD_SCALE, ch = H * CARD_SCALE;
        float cx = W / 2f - (i - scroll) * cardSpacing();
        return new float[]{cx - cw / 2, H * 0.47f - ch / 2, cw, ch};
    }

    private int cardAt(double mx, double my) {
        for (int i = 0; i < recents.size(); i++) {
            float[] r = cardRect(i, swScroll);
            if (Draw.inside(mx, my, r[0], r[1], r[2], r[3])) return i;
        }
        return -1;
    }

    private void drawSwitcher(GuiGraphicsExtractor g) {
        float v = sw.value();
        if (app != null && appAnim.target() > 0.5f) { // an app is growing out of its card: just the dimming fades
            Draw.rect(g, 0, 0, W, H, Draw.withAlpha(0x000000, 0.55f * v));
            return;
        }
        if (Math.abs(swScroll - swTarget) > 0.001f && swCard < 0 && !dragging) swScroll += (swTarget - swScroll) * 0.25f;
        Draw.rect(g, 0, 0, W, H, Draw.withAlpha(0x000000, 0.55f * v));
        float cs = Anim.lerp(1, CARD_SCALE, v);
        float cw = W * cs, ch = H * cs, space = (W * CARD_SCALE + 12) * v;
        for (int i = 0; i < recents.size(); i++) {
            App ap = recents.get(i);
            float cx = W / 2f - (i - swScroll) * space;
            if (cx + cw / 2 < 0 || cx - cw / 2 > W) continue;
            float lift = i == dragCard ? Math.max(0, (float) (dragStartY - dragY)) : 0;
            float x = cx - cw / 2, y = H * Anim.lerp(0.5f, 0.47f, v) - ch / 2 - lift;
            Draw.roundRect(g, x, y, cw, ch, 14 * cs, ap.background());
            float s = 40 * (0.6f + 0.4f * cs);
            if (!ap.drawIcon(g, x + (cw - s) / 2, y + (ch - s) / 2, s, 0xFFFFFFFF)) {
                Draw.image(g, ap.icon(), x + (cw - s) / 2, y + (ch - s) / 2, s, s, ap.iconSize(), ap.iconSize());
            }
            if (v > 0.6f) Draw.centered(g, Draw.fit(ap.title(), cw), cx, y - 12, Draw.withAlpha(0xFFFFFF, (v - 0.6f) / 0.4f));
        }
        if (recents.isEmpty()) Draw.centered(g, "—", W / 2f, H / 2f, 0xFFFFFFFF);
    }

    public void unlock() {
        if (lock.target() < 0.5f) return;
        lock.go(0);
        sound(SoundEvents.UI_BUTTON_CLICK.value(), 2f, 0.15f);
    }

    public boolean locked() {
        return lock.target() > 0.5f;
    }

    public App app() {
        return appAnim.target() > 0.5f ? app : null;
    }

    /** Called every client tick. */
    public void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            if (isOut()) {
                putAway(); // also stops a selfie or a recording
                out.set(0);
            }
            pocketedAt = 0; // left the world: locked when next taken out
        }
        model = PhoneModel.values()[Math.floorMod(PhoneConfig.get().model, PhoneModel.values().length)];
        if (app != null && appAnim.target() == 0 && appAnim.done()) app = null;
        if (app != null && isOut()) app.tick();
        if (touching() && !(mc.gui.screen() instanceof PhoneInputScreen)) {
            touch.go(0);
            if (app != null) app.unfocus();
        }
    }

    public void click() {
        sound(SoundEvents.UI_BUTTON_CLICK.value(), 1.6f, 0.25f);
    }

    /** A ringtone or a notification: as loud as chosen in Settings. */
    public static void alert(net.minecraft.sounds.SoundEvent event, float pitch, float volume) {
        float v = volume * PhoneConfig.get().ringVolume / 100f;
        if (v > 0) sound(event, pitch, v);
    }

    public static void sound(net.minecraft.sounds.SoundEvent event, float pitch, float volume) {
        if (PhoneConfig.get().sounds && !PhoneConfig.get().silent) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, volume));
        }
    }

    /** An alarm rings through silent mode, as on a phone; only the ringer's volume turns it down. */
    public static void alarm(net.minecraft.sounds.SoundEvent event, float pitch) {
        float v = PhoneConfig.get().ringVolume / 100f;
        if (v > 0) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(event, pitch, v));
    }

    public PhoneModel model() {
        return model;
    }

    // ---- layout ----

    /** Window pixels per display unit of the phone on its side: half the window wide at most, a phone in the hand. */
    public float sidewaysPixels(float windowW, float windowH) {
        return Math.min(windowW * 0.5f / model.bodyH(), windowH * 0.55f / model.bodyW());
    }

    /** Works out where the phone is this frame, in GUI units. */
    private void layout(int gw, int gh) {
        Minecraft mc = Minecraft.getInstance();
        int scale = mc.getWindow().getGuiScale();
        float realH = gh * scale;
        float bodyH = model.bodyH();
        float t = touch.value();
        float raw = realH * 0.48f / bodyH, held = pixelsFor(raw), raised = pixelsFor(realH * 0.80f / bodyH);
        // Held, the phone keeps its size on every window; the crisp half step is used only when it is close to it.
        if (Math.abs(held - raw) > raw * 0.08f) held = raw;
        float turned = turn.value();
        float wide = pixelsFor(sidewaysPixels(gw * scale, realH));
        float pixels = Anim.lerp(Anim.lerp(held, raised, t), wide, turned);
        unit = pixels / scale;
        Draw.k = pixels;
        float w = model.bodyW() * unit, h = bodyH * unit;

        // In the off hand: the left side, so the sword stays in view on the right. Mirrored for left-handed players.
        boolean rightHand = phoneInRightHand();
        float heldX = gw * 0.09f, raisedX = gw * 0.16f;
        if (rightHand) {
            heldX = gw - w - heldX;
            raisedX = gw - w - raisedX;
        }
        float heldY = gh - h - gh * 0.13f, raisedY = (gh - h) / 2f;
        ox = Anim.lerp(heldX, raisedX, t);
        float y = Anim.lerp(heldY, raisedY, t);

        // Walking sway while held low, like a hand moving with the steps.
        LocalPlayer p = mc.player;
        if (p != null && t < 1) {
            float speed = (float) Math.min(1, p.getDeltaMovement().horizontalDistance() * 6);
            float phase = p.moveDist * (float) Math.PI;
            float sway = (float) Math.abs(Math.cos(phase)) * 5 * speed * (1 - t);
            ox += (float) Math.sin(phase) * 3 * speed * (1 - t);
            y += sway;
        }
        // On its side the phone stays in the same hand: low on that side, its long edge towards the middle.
        float sideX = gw * 0.12f + bodyH * unit / 2;
        if (rightHand) sideX = gw - sideX;
        ox = Anim.lerp(ox, sideX - w / 2, turned);
        y = Anim.lerp(y, gh - gh * 0.14f - model.bodyW() * unit / 2 - h / 2, turned);
        oy = Anim.lerp(gh + 8, y, out.value());
    }

    /**
     * Where on screen (GUI units) the fist holding the phone is: behind the lower part of the phone. Null when no
     * arm should be drawn. The arm itself is drawn with the world, by {@link PhoneArm}, so the phone covers it.
     */
    public float[] grip() {
        float[] r = rect();
        if (r == null) return null;
        boolean right = phoneInRightHand();
        // On its side it is held by the bottom edge, near the end on the hand's side.
        float turned = turn.value();
        float x = Anim.lerp(r[0] + r[2] * (right ? 0.6f : 0.4f), r[0] + r[2] / 2 + r[3] * (right ? 0.3f : -0.3f), turned);
        float y = Anim.lerp(r[1] + r[3] * 0.92f, r[1] + r[3] / 2 + r[2] * 0.42f, turned);
        return new float[]{x, y};
    }

    /** Where the phone's body is this frame, in GUI units: x, y, w, h. Null when it is not in sight. */
    float[] rect() {
        Minecraft mc = Minecraft.getInstance();
        if (out.value() <= 0.001f || mc.player == null || unit <= 0 || !mc.options.getCameraType().isFirstPerson()) return null;
        var screen = mc.gui.screen();
        if (screen != null && !(screen instanceof PhoneInputScreen) && !(screen instanceof ChatScreen)) return null;
        return new float[]{ox, oy, model.bodyW() * unit, model.bodyH() * unit};
    }

    /** The phone is held in the off hand, which is the right one for a left-handed player. */
    static boolean phoneInRightHand() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && p.getMainArm() == HumanoidArm.LEFT;
    }

    /** Whole or half pixels per unit for a crisp font; never under one. */
    private static float pixelsFor(float raw) {
        return Math.max(1, (float) Math.floor(raw * 2) / 2f);
    }

    /** GUI coordinates to display units. */
    double lx(double mx) {
        return (mx - ox) / unit - (sideways() ? turnedCorner()[0] : model.side);
    }

    double ly(double my) {
        return (my - oy) / unit - (sideways() ? turnedCorner()[1] : model.top);
    }

    boolean onPhone(double gx, double gy) {
        double x = (gx - ox) / unit, y = (gy - oy) / unit;
        if (sideways()) {
            return Math.abs(x - model.bodyW() / 2f) <= model.bodyH() / 2f && Math.abs(y - model.bodyH() / 2f) <= model.bodyW() / 2f;
        }
        return x >= 0 && x < model.bodyW() && y >= 0 && y < model.bodyH();
    }

    // ---- drawing ----

    /** HUD element under the chat: the phone held in the hand, so messages stay readable over it. */
    public static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (INSTANCE.touch.value() <= 0.01f) INSTANCE.render(g);
    }

    /** HUD element over the chat: the phone raised for touching, so chat lines do not cover what is tapped. */
    public static void hudTouch(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (INSTANCE.touch.value() > 0.01f) INSTANCE.render(g);
    }

    /**
     * Whether the flat phone is on screen. In third person it is seen in the character's hand instead, and the
     * screen shows only for a selfie or touching.
     */
    public boolean onScreen() {
        return isOut() && !behindSpyglass() && (Minecraft.getInstance().options.getCameraType().isFirstPerson()
                || Selfie.local() || touch.value() > 0.01f);
    }

    void setMouse(double gx, double gy) {
        mouseX = lx(gx);
        mouseY = ly(gy);
    }

    private void render(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (out.value() <= 0.001f || mc.player == null) return;
        var screen = mc.gui.screen();
        if (screen != null && !(screen instanceof PhoneInputScreen) && !(screen instanceof ChatScreen)) return;
        boolean first = mc.options.getCameraType().isFirstPerson();
        if (screen == null && first && touch.value() <= 0.01f && out.done()) {
            float k = Draw.k;
            drawTouchHint(g);
            Draw.k = k;
        }
        if (!first && !Selfie.local() && touch.value() <= 0.01f) return; // see onScreen()
        float k0 = Draw.k;
        turn.go(sideways() ? 1 : 0);
        layout(g.guiWidth(), g.guiHeight());
        body3d = solid(); // then PhoneArm draws the body and the charm with the world
        if (behindSpyglass()) {
            Draw.k = k0;
            return;
        }
        double mx = touching() ? mouseX : -1, my = touching() ? mouseY : -1;

        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(ox, oy);
        pose.scale(unit, unit);
        boolean landscape = turn.value() > 0.98f && sideways();
        pose.pushMatrix();
        pose.translate(model.bodyW() / 2f, model.bodyH() / 2f);
        pose.rotate((float) (-Math.PI / 2) * turn.value());
        pose.translate(-model.bodyW() / 2f, -model.bodyH() / 2f);

        int color = PhoneModel.COLORS[Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length)];
        PhoneStyle style = PhoneStyle.own();
        if (!body3d) {
            model.drawBody(g, color, style);
            model.drawCharm(g, style, phoneInRightHand());
        }

        pose.translate(model.side, model.top);
        if (turn.value() > 0.01f) {
            // Scissor boxes cannot turn with the phone, so the display is plain black while it turns.
            Draw.rect(g, 0, 0, W, H, 0xFF000000);
        } else {
            g.enableScissor(0, 0, W, H);
            drawDisplay(g, mx, my);
            g.disableScissor();
        }
        float[] body = {-model.side, -model.top, model.bodyW(), model.bodyH(), model.frameR - 2.2f};
        Draw.cornerMask(g, 0, 0, W, H, model.screenR, GLASS, body);
        pose.popMatrix();

        if (landscape) {
            float[] corner = turnedCorner();
            pose.translate(corner[0], corner[1]);
            g.enableScissor(0, 0, H, W);
            app().renderLandscape(g, mx, my, H, W);
            g.disableScissor();
            float[] turnedBody = {model.bodyW() / 2f - model.bodyH() / 2f - corner[0], model.bodyH() / 2f - model.bodyW() / 2f - corner[1],
                    model.bodyH(), model.bodyW(), model.frameR - 2.2f};
            Draw.cornerMask(g, 0, 0, H, W, model.screenR, GLASS, turnedBody);
        }
        pose.popMatrix();
        Draw.k = k0;
    }

    private void drawDisplay(GuiGraphicsExtractor g, double mx, double my) {
        Identifier wall = Wallpapers.current(false);
        float a = appAnim.value();
        float l = lock.value();
        boolean over = app != null && app.overlay();
        // Nothing is drawn under a fully open app, so nothing can show through it.
        if (a < 1 || app == null || over || l > 0 || sw.value() > 0.01f) Draw.image(g, wall, 0, 0, W, H, 300, 650);
        // Under a folder the home screen stays as it is.
        if (l < 1 && (a < 1 || over)) drawHome(g, over ? -1 : mx, over ? -1 : my, over ? 0 : a);
        if (a > 0 && app != null) {
            if (app instanceof FolderApp folder) drawFolder(g, folder, wall, mx, my, a);
            else drawApp(g, mx, my, a);
        }
        if (sw.value() > 0.01f) drawSwitcher(g);
        if (l > 0) drawLock(g, Wallpapers.current(true), l);

        boolean white = l > 0.5f || a < 0.5f || app == null || app.dark();
        drawStatusBar(g, white);
        boolean bannerHidden = app() instanceof MessagesApp && Messenger.viewing != null && Messenger.viewing.equals(Banner.chatId());
        if (!bannerHidden) Banner.draw(g, 8, 32, W - 16);
        dev.vlads.uphone.apps.CallOverlay.draw(g, this);
        Draw.roundRect(g, W / 2f - 32, H - 8, 64, 3, 1.5f, white ? 0xFFFFFFFF : 0xFF111111);
    }

    /** A small hint how to touch the phone, shown for a few seconds after it is taken out. */
    private void drawTouchHint(GuiGraphicsExtractor g) {
        long age = System.currentTimeMillis() - takenOutAt;
        if (age > 6000) return;
        float a = Math.min(1, Math.min(age / 400f, (6000 - age) / 600f));
        String text = I18n.get("uphone.hint.touch", UPhone.touchKey.getTranslatedKeyMessage().getString(),
                UPhone.openKey.getTranslatedKeyMessage().getString());
        float w = Draw.font().width(text) + 14;
        float cx = g.guiWidth() / 2f, y = g.guiHeight() - 74;
        Draw.k = Minecraft.getInstance().getWindow().getGuiScale();
        Draw.roundRect(g, cx - w / 2, y, w, 16, 8, Draw.withAlpha(0x000000, 0.55f * a));
        Draw.centered(g, text, cx, y + 4, Draw.withAlpha(0xFFFFFF, a));
    }

    private void drawStatusBar(GuiGraphicsExtractor g, boolean white) {
        int color = white ? 0xFFFFFFFF : 0xFF000000;
        Draw.text(g, clock(), 22, 11, color);
        if (PhoneConfig.get().silent) bellOff(g, 26 + Draw.font().width(clock()), 14.5f, color);
        model.drawCutout(g);
        float sx = W - 66;
        for (int i = 0; i < 4; i++) {
            float bh = 3 + i * 2;
            Draw.roundRect(g, sx + i * 4, 19.5f - bh, 3, bh, 0.8f, color);
        }
        float bx = W - 44;
        Draw.roundRect(g, bx, 10, 22, 10, 3, Draw.fade(color, 0.45f));
        Draw.roundRect(g, bx + 1.5f, 11.5f, 16, 7, 1.8f, color);
        Draw.roundRect(g, bx + 22.5f, 13, 1.5f, 4, 0.7f, Draw.fade(color, 0.45f));
    }

    /** A struck-through bell: silent mode. */
    private static void bellOff(GuiGraphicsExtractor g, float x, float cy, int color) {
        Draw.roundRect(g, x + 1, cy - 4, 6, 7, 3, color);
        Draw.rect(g, x, cy + 2, 8, 1.2f, color);
        Draw.circle(g, x + 4, cy + 4.5f, 1.2f, color);
        for (int i = 0; i < 9; i++) Draw.rect(g, x + i, cy - 5 + i, 1.3f, 1.3f, 0xFFFF3B30);
    }

    private void drawLock(GuiGraphicsExtractor g, Identifier wall, float l) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, -(1 - l) * H);
        Draw.image(g, wall, 0, 0, W, H, 300, 650);
        Draw.rect(g, 0, 0, W, H, 0x22000000);

        // Padlock that opens when the face is recognised.
        boolean opening = !locked();
        float lx = W / 2f;
        Draw.roundRect(g, lx - 7, 40, 14, 11, 3, 0xFFFFFFFF);
        Draw.roundRect(g, lx - 5, opening ? 30 : 33, 10, 10, 5, 0xFFFFFFFF);
        Draw.roundRect(g, lx - 3, opening ? 32 : 35, 6, 8, 3, 0xFF3A3A60);
        Draw.rect(g, lx - 3, 40, 6, 3, 0xFFFFFFFF);

        LocalDateTime now = LocalDateTime.now();
        String date = DateTimeFormatter.ofPattern("EEEE, d MMMM", locale()).format(now);
        date = Character.toUpperCase(date.charAt(0)) + date.substring(1);
        Draw.centered(g, date, W / 2f, 62, 0xEEFFFFFF);
        Draw.centered(g, clock(), W / 2f, 76, 5, 0xFFFFFFFF);

        int unread = Messenger.unreadTotal();
        if (unread > 0) {
            float cy = 190;
            Draw.roundRect(g, 12, cy, W - 24, 46, 14, 0x55FFFFFF);
            Draw.image(g, Apps.MESSAGES.icon(), 22, cy + 9, 28, 28, 96, 96);
            Draw.text(g, Apps.MESSAGES.title(), 58, cy + 11, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(I18n.get("uphone.lock.unread", unread), W - 82), 58, cy + 25, 0xDDFFFFFF);
        }
        Draw.circle(g, 40, H - 52, 18, 0x55000000);
        Draw.circle(g, W - 40, H - 52, 18, 0x55000000);
        Draw.roundRect(g, 37, H - 62, 6, 14, 2, 0xFFFFFFFF);
        Draw.roundRect(g, W - 49, H - 57, 18, 12, 3, 0xFFFFFFFF);
        Draw.circle(g, W - 40, H - 51, 3.5f, 0xFF333333);
        Draw.centered(g, Draw.fit(I18n.get("uphone.lock.tap"), W - 16), W / 2f, H - 26, 0xCCFFFFFF);
        pose.popMatrix();
    }

    private int pages() {
        return Math.max(1, (Apps.grid().size() + COLS * ROWS - 1) / (COLS * ROWS));
    }

    private void drawHome(GuiGraphicsExtractor g, double mx, double my, float a) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        float s = Anim.lerp(1, 0.92f, lock.value()) * Anim.lerp(1, 1.18f, a);
        // The home screen swells away from the icon that is opening, like the app is coming out of it.
        float px = a > 0 ? Anim.lerp(W / 2f, appFrom[0] + appFrom[2] / 2, 0.8f) : W / 2f;
        float py = a > 0 ? Anim.lerp(H / 2f, appFrom[1] + appFrom[3] / 2, 0.8f) : H / 2f;
        pose.translate(px, py);
        pose.scale(s, s);
        pose.translate(-px, -py);
        float k = Draw.k;
        Draw.k = k * s;
        boolean live = lock.value() == 0 && a == 0;

        page = Math.min(page, pages() - 1);
        List<App> grid = Apps.grid();
        int per = COLS * ROWS;
        for (int i = page * per; i < Math.min(grid.size(), (page + 1) * per); i++) {
            float[] r = gridRect(i - page * per);
            App ap = grid.get(i);
            boolean hover = live && Draw.inside(mx, my, r[0], r[1], r[2], r[3]);
            int tint = hover ? 0xFFDDDDDD : 0xFFFFFFFF;
            if (!ap.drawIcon(g, r[0], r[1], ICON, tint)) Draw.image(g, ap.icon(), r[0], r[1], ICON, ICON, ap.iconSize(), ap.iconSize(), tint);
            badge(g, ap, r);
            Draw.centered(g, Draw.fit(ap.title(), W / 4f - 4), r[0] + ICON / 2f, r[1] + ICON + 4, 0xFFFFFFFF);
        }
        if (pages() > 1) {
            for (int p = 0; p < pages(); p++) {
                float dx = W / 2f + (p - (pages() - 1) / 2f) * 9;
                Draw.circle(g, dx, DOCK_Y - 10, 2.5f, p == page ? 0xFFFFFFFF : 0x77FFFFFF);
            }
        }

        Draw.roundRect(g, 10, DOCK_Y, W - 20, DOCK_H, 26, 0x40FFFFFF);
        List<App> dock = Apps.dock();
        for (int i = 0; i < dock.size(); i++) {
            float[] r = dockRect(i);
            boolean hover = live && Draw.inside(mx, my, r[0], r[1], r[2], r[3]);
            Draw.image(g, dock.get(i).icon(), r[0], r[1], ICON, ICON, dock.get(i).iconSize(), dock.get(i).iconSize(), hover ? 0xFFDDDDDD : 0xFFFFFFFF);
            badge(g, dock.get(i), r);
        }
        Draw.k = k;
        pose.popMatrix();
    }

    /** A folder: a pane of glass that grows out of its icon over the home screen. */
    private void drawFolder(GuiGraphicsExtractor g, FolderApp folder, Identifier wall, double mx, double my, float a) {
        float[] p = folder.pane();
        Draw.rect(g, 0, 0, W, H, Draw.withAlpha(0x000000, 0.22f * a));
        float x = Anim.lerp(appFrom[0], p[0], a), y = Anim.lerp(appFrom[1], p[1], a);
        float w = Anim.lerp(appFrom[2], p[2], a), h = Anim.lerp(appFrom[3], p[3], a);
        float radius = Anim.lerp(appFrom[2] * 0.24f, p[4], a);
        for (int i = 3; i >= 1; i--) { // its soft shadow
            Draw.roundRect(g, x - i * 1.5f, y - i * 1.5f + 4, w + i * 3, h + i * 3, radius + i * 1.5f, 0x12000000);
        }
        Identifier glass = glass(folder, wall, p);
        Draw.image(g, glass, x, y, w, h, Math.round(p[2] * 2), Math.round(p[3] * 2));
        if (a < 0.4f) return;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(w / p[2], h / p[3]);
        pose.translate(-p[0], -p[1]);
        float k = Draw.k;
        Draw.k = k * w / p[2];
        folder.render(g, a >= 1 ? mx : -1, a >= 1 ? my : -1);
        Draw.k = k;
        pose.popMatrix();
    }

    /** The glass over this page of the home screen. */
    private Identifier glass(FolderApp folder, Identifier wall, float[] p) {
        List<Glass.Piece> pieces = new java.util.ArrayList<>();
        List<App> grid = Apps.grid();
        int per = COLS * ROWS;
        StringBuilder key = new StringBuilder().append(wall).append(' ').append(folder.id).append(' ').append(p[3]);
        for (int i = page * per; i < Math.min(grid.size(), (page + 1) * per); i++) {
            piece(pieces, key, grid.get(i), gridRect(i - page * per));
        }
        List<App> dock = Apps.dock();
        for (int i = 0; i < dock.size(); i++) piece(pieces, key, dock.get(i), dockRect(i));
        return Glass.pane(key.toString(), wall, pieces, p[0], p[1], p[2], p[3], p[4]);
    }

    private static void piece(List<Glass.Piece> pieces, StringBuilder key, App ap, float[] r) {
        key.append(' ').append(ap.id);
        if (ap instanceof FolderApp f) {
            pieces.add(new Glass.Piece(null, r[0], r[1], ICON));
            float cell = ICON * 0.27f, gap = ICON * 0.045f, edge = (ICON - 3 * cell - 2 * gap) / 2;
            for (int i = 0; i < Math.min(9, f.apps().size()); i++) {
                pieces.add(new Glass.Piece(f.apps().get(i).icon(), r[0] + edge + i % 3 * (cell + gap), r[1] + edge + i / 3 * (cell + gap), cell));
            }
        } else {
            pieces.add(new Glass.Piece(ap.icon(), r[0], r[1], ICON));
        }
    }

    private void drawApp(GuiGraphicsExtractor g, double mx, double my, float a) {
        float x = Anim.lerp(appFrom[0], 0, a), y = Anim.lerp(appFrom[1], 0, a);
        float w = Anim.lerp(appFrom[2], W, a), h = Anim.lerp(appFrom[3], H, a);
        // A fully open app gets its background as a texture: the corners are masked by the display anyway.
        if (a >= 1) Draw.image(g, WHITE, 0, 0, W, H, 4, 4, app.background());
        else Draw.roundRect(g, x, y, w, h, Anim.lerp(10, model.screenR, a), app.background());
        if (a < 0.35f) {
            float side = Math.min(w, h);
            int fading = Draw.withAlpha(0xFFFFFF, 1 - a / 0.35f);
            if (!app.drawIcon(g, x + (w - side) / 2, y + (h - side) / 2, side, fading)) {
                Draw.image(g, app.icon(), x + (w - side) / 2, y + (h - side) / 2, side, side, app.iconSize(), app.iconSize(), fading);
            }
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        float s = w / W;
        pose.translate(x, y);
        pose.scale(s, h / H);
        float k = Draw.k;
        Draw.k = k * s;
        g.enableScissor(0, 0, W, H);
        app.render(g, a >= 1 ? mx : -1, a >= 1 ? my : -1);
        g.disableScissor();
        Draw.k = k;
        pose.popMatrix();
    }

    private static void badge(GuiGraphicsExtractor g, App ap, float[] r) {
        int n = ap.badge();
        if (n > 0) MessagesApp.badge(g, r[0] + ICON + 5, r[1] + 3, n);
    }

    private static float[] gridRect(int i) {
        int col = i % COLS, row = i / COLS;
        float cell = W / (float) COLS;
        return new float[]{col * cell + (cell - ICON) / 2f, GRID_TOP + row * ROW, ICON, ICON};
    }

    private static float[] dockRect(int i) {
        float gap = (W - 20 - 4 * ICON) / 5f;
        return new float[]{10 + gap + i * (ICON + gap), DOCK_Y + (DOCK_H - ICON) / 2f, ICON, ICON};
    }

    // ---- input, in display units (from PhoneInputScreen) ----

    void mouseDown(double mx, double my) {
        dragging = true;
        dragStartX = dragX = mx;
        dragStartY = dragY = my;
        dragFromBottom = my > H - 22;
        dragStartMs = System.currentTimeMillis();
        pressedIcon = null;
        if (sideways()) { // the whole display is the app's
            dragFromBottom = false;
            app().click(mx, my);
            return;
        }
        if (dev.vlads.uphone.apps.CallOverlay.click(this, mx, my)) {
            dragging = false;
            return;
        }
        if (switching()) {
            swStart = swScroll;
            swCard = cardAt(mx, my);
            dragCard = swCard;
            return;
        }
        if (Banner.chatId() != null && my >= 32 && my < 72) {
            String id = Banner.chatId();
            Banner.dismiss();
            Messenger.openRequest = id;
            if (locked()) lock.set(0);
            openApp(Apps.MESSAGES, new float[]{8, 32, W - 16, 40});
            dragging = false;
            return;
        }
        App sender = Banner.app();
        if (sender != null && sender != app() && my >= 32 && my < 72) {
            Banner.dismiss();
            if (locked()) lock.set(0);
            openApp(sender, new float[]{8, 32, W - 16, 40});
            dragging = false;
            return;
        }
        if (locked() || dragFromBottom || !appAnim.done()) return; // decided on release
        App open = app();
        if (open != null) {
            open.click(mx, my);
            return;
        }
        List<App> grid = Apps.grid();
        int per = COLS * ROWS;
        for (int i = page * per; i < Math.min(grid.size(), (page + 1) * per); i++) {
            float[] r = gridRect(i - page * per);
            if (Draw.inside(mx, my, r[0], r[1], r[2], r[3] + 14)) {
                pressedIcon = grid.get(i);
                pressedRect = r;
                return;
            }
        }
        List<App> dock = Apps.dock();
        for (int i = 0; i < dock.size(); i++) {
            float[] r = dockRect(i);
            if (Draw.inside(mx, my, r[0], r[1], r[2], r[3])) {
                pressedIcon = dock.get(i);
                pressedRect = r;
                return;
            }
        }
    }

    void mouseDrag(double mx, double my) {
        if (dragging) {
            dragX = mx;
            dragY = my;
            App open = app();
            if (open != null && !switching() && !locked() && !dragFromBottom) open.drag(mx, my);
            if (switching() && !dragFromBottom && Math.abs(mx - dragStartX) > Math.abs(my - dragStartY) && Math.abs(mx - dragStartX) > 6) {
                dragCard = -1;
                swScroll = swTarget = Math.max(-0.3f, Math.min(recents.size() - 0.7f, swStart + (float) (mx - dragStartX) / cardSpacing()));
            }
        }
    }

    void mouseUp() {
        if (!dragging) return;
        dragging = false;
        double up = dragStartY - dragY, side = dragX - dragStartX;
        if (switching()) {
            switcherUp(up, side);
            return;
        }
        App open = app();
        if (open != null && !locked() && !dragFromBottom) open.release(dragX, dragY);
        long held = System.currentTimeMillis() - dragStartMs;
        if (locked()) {
            if (up > 30 || Math.abs(up) < 4) unlock();
        } else if (dragFromBottom && up > 80 && up < 340 && held > 280) {
            openSwitcher();
        } else if (dragFromBottom && (up > 20 || Math.abs(up) < 4) && app() != null) {
            toHome();
        } else if (app() == null && pressedIcon != null && Math.hypot(side, up) < 6) {
            openApp(pressedIcon, pressedRect);
        } else if (app() == null && Math.abs(side) > 40 && Math.abs(side) > Math.abs(up)) {
            page = Math.max(0, Math.min(pages() - 1, page + (side < 0 ? 1 : -1)));
        }
    }

    private int dragCard = -1;

    private void switcherUp(double up, double side) {
        int card = swCard, drag = dragCard;
        swCard = dragCard = -1;
        if (dragFromBottom && up > 20) {
            sw.go(0);
        } else if (Math.abs(up) < 6 && Math.abs(side) < 6) {
            if (card >= 0 && card < recents.size()) {
                float[] r = cardRect(card, swScroll);
                App target = recents.get(card);
                sw.go(0);
                openApp(target, r);
            } else {
                sw.go(0);
            }
        } else if (drag >= 0 && up > 50 && up > Math.abs(side)) {
            recents.remove(drag);
            swTarget = swScroll = Math.max(0, Math.min(recents.size() - 1, Math.round(swScroll)));
            if (recents.isEmpty()) sw.go(0);
            click();
        } else {
            swTarget = Math.max(0, Math.min(recents.size() - 1, Math.round(swScroll)));
        }
    }

    void scroll(double mx, double my, double amount) {
        if (switching()) {
            swTarget = Math.max(0, Math.min(recents.size() - 1, Math.round(swTarget) - (int) Math.signum(amount)));
            return;
        }
        if (locked()) return;
        App open = app();
        if (open != null) open.scroll(mx, my, amount);
        else if (pages() > 1) page = Math.max(0, Math.min(pages() - 1, page - (int) Math.signum(amount)));
    }

    /** True when the phone used the key (a focused text field, for example). */
    boolean key(KeyEvent event) {
        if (locked()) {
            if (event.key() != InputConstants.KEY_RETURN && event.key() != InputConstants.KEY_UP) return false;
            unlock();
            return true;
        }
        App open = app();
        return open != null && open.key(event);
    }

    boolean chr(CharacterEvent event) {
        App open = app();
        return !locked() && open != null && open.chr(event);
    }

    /** True while an app wants every key (typing). */
    boolean typing() {
        App open = app();
        return !locked() && open != null && open.typing();
    }

    // ---- helpers ----

    public static String clock() {
        String pattern = PhoneConfig.get().clock24h ? "H:mm" : "h:mm";
        return DateTimeFormatter.ofPattern(pattern).format(LocalDateTime.now());
    }

    public static Locale locale() {
        String code = Minecraft.getInstance().getLanguageManager().getSelected();
        return Locale.forLanguageTag(code.replace('_', '-'));
    }
}
