package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.audio.Levels;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.CameraApp;
import dev.vlads.uphone.apps.FolderApp;
import dev.vlads.uphone.apps.Home;
import dev.vlads.uphone.apps.HomeWidget;
import dev.vlads.uphone.apps.MessagesApp;
import dev.vlads.uphone.apps.PhotosApp;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Link;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix3x2fStack;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The phone in the player's hand. It lives on the HUD, so the player keeps running, jumping and looking around
 * while it is out. To tap it, the player switches to touch mode ({@link PhoneInputScreen}): the mouse becomes a
 * cursor and the movement keys still work.
 * <p>
 * The display is drawn in its own units ({@link #COL} by {@link #H}) at a whole or half number of real pixels per
 * unit, so the Minecraft font stays crisp.
 */
public final class Phone {
    public static final int COL = 200, H = 434, STATUS = 28;
    /**
     * How wide the app on screen is laid out: {@link #COL} on an ordinary phone, the whole screen on the Duo (300
     * on its cover, 600 open). Apps read it every frame and every tap; it is never to be kept in a constant.
     */
    public static int W = COL;
    public static final int GLASS = 0xFF0A0A0C;
    public static final int ICON = 40, GRID_TOP = 44, ROW = 61, DOCK_Y = H - 72, DOCK_H = 58, COLS = Home.COLS;
    private static final long HOLD_MS = 550;
    /** Room the dock takes when it stands along an edge of the open Duo. */
    private static final int DOCK_W = 56;

    public static final Phone INSTANCE = new Phone();
    /** Raised less than this (of the way to touching), the phone in first person is the solid 3D one. */
    static final float SOLID_UNTIL = 0.5f;

    /** 0 = in the pocket, 1 = in the hand. */
    private final Anim out = new Anim(0.32f, 0);
    /** 0 = held low, 1 = raised for touching. */
    private final Anim touch = new Anim(0.26f, 0);
    /** 0 = in the hand, 1 = at the ear for a voice call. */
    private final Anim ear = new Anim(0.3f, 0);
    private final Anim lock = new Anim(0.38f, 1);
    /** 0 = the screen is lit, 1 = out. */
    private final Anim off = new Anim(0.42f, 0, true);
    /** The power button put the screen out; it stays so until a button or a finger wakes it. */
    private boolean asleep;
    private boolean wasDead;
    /** A folding model: 0 = shut, 1 = open. */
    private final Anim fold = new Anim(0.9f, 1, true);
    /** The Duo is folded shut and used through the screen on its cover. */
    private boolean closed;
    /** The small screen on the lid of a shut clamshell. */
    private final FlipCover cover = new FlipCover(this);
    /** Where the button that opens or shuts the Duo is, in GUI units; null when it is not shown. */
    private float[] foldButton;
    /** The open Duo's screen is being laid out or drawn, as one wide screen. */
    private boolean spread;
    private final Anim appAnim = new Anim(0.42f, 0, true);
    /** 0 = upright, 1 = on its side, for a full screen video. */
    private final Anim turn = new Anim(0.3f, 0, true);
    private App app;
    private float[] appFrom = {COL / 2f - 20, H / 2f - 20, ICON, ICON};
    private long takenOutAt;
    private int page; // home screen page; -1 is the widgets, left of the first one
    private final Anim pageSlide = new Anim(0.32f, 1); // the slide between two pages
    private float turnFrom;
    private int turnTo = Integer.MIN_VALUE;
    private final HomeEdit edit = new HomeEdit(this);
    private final Shade shade = new Shade(this);
    /** The press began on the status bar: moved down, it brings the shade. */
    private boolean pulling;
    /** Where the pull of the shade began: the right half of the status bar brings the control centre. */
    private double pullX;
    /** The press is on the home screen itself: held, it starts arranging. */
    private boolean homePress;
    /** What the island or the chip showed last frame, and where. */
    private App islandApp;
    private float[] islandRect;

    // App switcher: the recently used apps as cards, opened by dragging up from the bottom edge and holding.
    private final Anim sw = new Anim(0.3f, 0);
    /** When the switcher was last drawn. */
    private long swDrawn;
    private final List<App> recents = new java.util.ArrayList<>();
    private float swScroll, swTarget, swStart;
    private int swCard = -1;
    private long dragStartMs;
    /** When the finger last moved on the glass: an up-swipe that rests a moment before it lets go opens the switcher. */
    private long dragMovedMs;
    /** The lock screen's button under the finger: 1 the torch, 2 the camera, 0 neither. */
    private int lockHold;
    private static final float CARD_SCALE = 0.6f;
    /** An up-swipe that rests this long before it lets go, or lasts this long, opens the switcher. */
    private static final long SWITCHER_REST_MS = 160, SWITCHER_SLOW_MS = 600;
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
    /** A finger is on the notification card: a tap opens it, a swipe to a side or up sends it away. */
    private boolean bannerHold;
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
        return held() && !Fx.slow() && (!Shaders.inUse() || PhoneConfig.get().shaderPhone) && !(model == PhoneModel.FLIP && fold.value() < 0.999f)
                && !(model == PhoneModel.DUO && fold.value() > 0.001f && fold.value() < 0.999f);
    }

    /** How far the app area (as wide as {@link #COL}) is in from each side of a screen. */
    int inset() {
        return (model.screenW() - COL) / 2;
    }

    /** Held low in first person, where the game draws hands. */
    private boolean held() {
        Minecraft mc = Minecraft.getInstance();
        // In bed and as a spectator the game draws no hands, so the flat phone stays.
        // Rowing, too, the game keeps the hands to itself.
        boolean hands = mc.player == null || !mc.player.isSleeping() && !mc.player.isSpectator() && !mc.player.isHandsBusy();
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

    /** The app in front asks for the whole display: the phone lies on its side, raised or only held. */
    private boolean sideways() {
        App a = app();
        return a != null && model != PhoneModel.DUO && a.landscape() && isOut() && !atEar() && !locked() && !switching() && appAnim.done()
                && !dev.vlads.uphone.net.Calls.ringing();
    }

    /** The top left corner of the turned display, in the upright body's units. */
    private float[] turnedCorner() {
        float cx = model.bodyW() / 2f, cy = model.bodyH() / 2f;
        float dx = model.side + COL / 2f - cx, dy = model.top + H / 2f - cy;
        return new float[]{cx + dy - H / 2f, cy - dx - COL / 2f};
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
        if (mc.player == null || isOut() || Popsocket.blocksTakeOut()) return; // on the wall it is taken off or touched there
        if (dev.vlads.uphone.net.Banned.on()) {
            dev.vlads.uphone.net.Banned.tell();
            return;
        }
        out.go(1);
        takenOutAt = System.currentTimeMillis();
        // Locked only after lying in the pocket for the time chosen in Settings.
        if (takenOutAt - pocketedAt >= PhoneConfig.get().autoLock * 1000L) lock.set(1);
        if (lock.target() < 0.5f) resumeUsage(); // behind a lock screen it starts counting at the unlock
        asleep = false;
        off.set(1);
        off.go(0); // the screen comes on from a dot
        cover.reset();
        fold.set(0); // a folding one opens as it comes out; a locked clamshell stays shut
        if (!shut() && !(model == PhoneModel.DUO && closed)) fold.go(1);
        sound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.0f, 0.5f);
    }

    public void putAway() {
        if (!isOut()) return;
        touch(false);
        edit.stop();
        shade.reset();
        out.go(0);
        fold.go(0);
        sw.set(0);
        pocketedAt = System.currentTimeMillis();
        if (app != null) app.hidden();
        dev.vlads.uphone.apps.Usage.closed(); // in the pocket it is not being used
        Messenger.viewing = null;
        sound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 0.85f, 0.4f);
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
        dropPointer();
        cover.cancel();
        if (app != null) app.unfocus();
    }

    /** The press will never be let go of (the screen closed or changed under it): nothing stays held. */
    private void dropPointer() {
        dragging = pulling = homePress = false;
        if (bannerHold) Banner.slide(0, 0);
        bannerHold = false;
        pressedIcon = null;
        swCard = dragCard = -1;
        edit.cancel();
        shade.cancel();
    }

    /** An app is being removed from the phone: it is no longer in front or among the recent ones. */
    public void forget(App gone) {
        recents.remove(gone);
        if (app == gone) {
            app.hidden();
            app = null;
            appAnim.set(0);
        }
    }

    public void openApp(App next, float[] from) {
        next = Apps.host(next); // a part of a combined app opens the combined one, at that part
        if (!dev.vlads.uphone.apps.Home.has(next)) { // a notification of an app that is not installed: its store page
            ((dev.vlads.uphone.apps.StoreApp) Apps.STORE).show(next);
            next = Apps.STORE;
        }
        if (app != null && app != next) {
            app.hidden();
            if (app.overlay()) appAnim.set(0); // the app grows out of its icon in the folder
        }
        app = next;
        if (!next.overlay()) dev.vlads.uphone.apps.Usage.opened((next instanceof dev.vlads.uphone.apps.TabsApp tabs ? tabs.current() : next).id);
        edit.stop();
        shade.open(false);
        if (!next.overlay()) { // a folder is not one of the recent apps
            recents.remove(next);
            recents.add(0, next);
        }
        sw.go(0);
        appFrom = from != null ? from : new float[]{COL / 2f - ICON / 2f, H / 2f - ICON / 2f, ICON, ICON};
        sizeApps(next, wide());
        App opening = next;
        guard(opening, "open", () -> opening.open(this));
        appAnim.go(1);
        click();
    }

    // ---- an app that fails ----

    /** The app that threw and what it was doing, until the next tick takes it off the screen. */
    private App crash;

    /** Runs what an app does; an error in it takes that app off the screen, not the game down. */
    private void guard(App a, String what, Runnable run) {
        try {
            run.run();
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            failed(a, what, e);
        }
    }

    private <T> T guard(App a, String what, java.util.function.Supplier<T> run, T otherwise) {
        try {
            return run.get();
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            failed(a, what, e);
            return otherwise;
        }
    }

    private void failed(App a, String what, Throwable e) {
        if (crash != null) return; // one report is enough while it is still on screen
        crash = a;
        dev.vlads.uphone.apps.Report.failure(a == null ? "?" : a.id, what, e);
        dev.vlads.uphone.UPhone.LOG.error("App {} failed in {}", a == null ? "?" : a.id, what, e);
    }

    /** The app that failed is closed and told to forget what it had; the phone itself goes on. */
    private void leaveCrashed() {
        App a = crash;
        crash = null;
        if (a == null) return;
        try {
            a.hidden();
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            dev.vlads.uphone.UPhone.LOG.error("App {} failed to close", a.id, e);
        }
        if (app == a) {
            app = null;
            appAnim.set(0);
            sw.go(0);
        }
        recents.remove(a);
        try {
            Banner.notify(Apps.SETTINGS, a.title(), net.minecraft.client.resources.language.I18n.get("uphone.crash.app"));
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            dev.vlads.uphone.UPhone.LOG.error("App {} failed to report", a.id, e);
        }
    }

    public void goHome() {
        if (app != null && app.back()) return;
        toHome();
    }

    private void toHome() {
        sw.go(0);
        edit.stop();
        shade.open(false);
        if (app != null) app.hidden();
        dev.vlads.uphone.apps.Usage.closed();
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
        return COL * CARD_SCALE + 12;
    }

    /** The rectangle of card i in display units, with the switcher fully open. */
    private float[] cardRect(int i, float scroll) {
        float cw = COL * CARD_SCALE, ch = H * CARD_SCALE;
        float cx = COL / 2f - (i - scroll) * cardSpacing();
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
            Draw.rect(g, screenX() - chromeX(), 0, screenSpan(), H, Draw.withAlpha(0x000000, 0.55f * v));
            return;
        }
        // The cards settle at the same speed at any frame rate.
        long now = System.nanoTime();
        float passed = Math.min(0.1f, (now - swDrawn) / 1e9f);
        swDrawn = now;
        if (Math.abs(swScroll - swTarget) > 0.001f && swCard < 0 && !dragging) {
            swScroll += (swTarget - swScroll) * (1 - (float) Math.pow(0.75, passed * 60));
        }
        Draw.rect(g, screenX() - chromeX(), 0, screenSpan(), H, Draw.withAlpha(0x000000, 0.55f * v));
        float cs = Anim.lerp(1, CARD_SCALE, v);
        float cw = COL * cs, ch = H * cs, space = (COL * CARD_SCALE + 12) * v;
        for (int i = 0; i < recents.size(); i++) {
            App ap = recents.get(i);
            float cx = COL / 2f - (i - swScroll) * space;
            if (cx + cw / 2 < screenX() - chromeX() || cx - cw / 2 > screenX() - chromeX() + screenSpan()) continue;
            float lift = i == dragCard ? Math.max(0, (float) (dragStartY - dragY)) : 0;
            float x = cx - cw / 2, y = H * Anim.lerp(0.5f, 0.47f, v) - ch / 2 - lift;
            Draw.night = nightly(ap);
            Draw.roundRect(g, x, y, cw, ch, 14 * cs, Draw.paper(ap.background()));
            Draw.night = false;
            float s = 40 * (0.6f + 0.4f * cs);
            if (!ap.drawIcon(g, x + (cw - s) / 2, y + (ch - s) / 2, s, 0xFFFFFFFF)) {
                Draw.image(g, ap.icon(), x + (cw - s) / 2, y + (ch - s) / 2, s, s, ap.iconSize(), ap.iconSize());
            }
            if (v > 0.6f) Draw.centered(g, Draw.fit(ap.title(), cw), cx, y - 12, Draw.withAlpha(0xFFFFFF, (v - 0.6f) / 0.4f));
        }
        if (recents.isEmpty()) Draw.centered(g, "—", COL / 2f, H / 2f, 0xFFFFFFFF);
    }

    public void unlock() {
        wake();
        if (lock.target() < 0.5f) return;
        lock.go(0);
        resumeUsage();
        sound(SoundEvents.UI_BUTTON_CLICK.value(), 1.3f, 0.15f);
    }

    /** The app left open is being used again, so its screen time goes on. */
    private void resumeUsage() {
        if (app != null && appAnim.target() > 0.5f && !app.overlay()) {
            dev.vlads.uphone.apps.Usage.resumed((app instanceof dev.vlads.uphone.apps.TabsApp tabs ? tabs.current() : app).id);
        }
    }

    /** Opens the Duo into one wide screen, or shuts it to the screen on its cover. */
    public void toggleFold() {
        if (!isOut() || model != PhoneModel.DUO) return;
        closed = !closed;
        dropPointer();
        fold.go(closed ? 0 : 1);
        sound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.1f, 0.5f);
    }

    boolean onFoldButton(double gx, double gy) {
        float[] b = foldButton;
        return b != null && isOut() && Draw.inside(gx, gy, b[0], b[1], b[2], b[3]);
    }

    /** The Duo shut with its key, or a clamshell shut by locking it: others see it folded too. */
    public boolean folded() {
        return model == PhoneModel.DUO && closed || model == PhoneModel.FLIP && locked();
    }

    /** A clamshell that is locked is folded shut. */
    boolean shut() {
        return model == PhoneModel.FLIP && locked();
    }

    /** The Duo is fully open: one screen twice as wide. */
    boolean wide() {
        return model == PhoneModel.DUO && fold.value() >= 0.999f && ear.value() < 0.05f;
    }

    /** A volume button on the side. */
    public void volume(int by) {
        if (!isOut()) return;
        PhoneConfig cfg = PhoneConfig.get();
        cfg.phoneVolume = Math.max(0, Math.min(100, cfg.phoneVolume + by));
        cfg.save();
        Fx.press(by > 0 ? Fx.VOLUME_UP : Fx.VOLUME_DOWN);
        Fx.showVolume();
        click();
    }

    /** The lock key and the side button: darkens the screen (a clamshell folds), or wakes it. */
    public void toggleLock() {
        if (!isOut()) return;
        Fx.press(Fx.POWER);
        if (Boot.off()) { // the button of a phone that is off switches it on
            Boot.powerOn();
            return;
        }
        if (asleep) {
            wake();
            return;
        }
        if (shut()) { // a clamshell opens
            unlock();
            return;
        }
        if (app != null) {
            app.unfocus();
            Selfie.release(app); // the front camera does not stay on a dark screen
        }
        sw.set(0);
        shade.reset();
        if (model == PhoneModel.FLIP) lock.go(1); // it folds, and its cover screen stays lit
        else asleep = true;
        cover.reset();
        click();
    }

    public boolean locked() {
        return asleep || lock.target() > 0.5f;
    }

    /** Whether the app in front is drawn in the phone's dark theme: one that is light by itself, with the theme on. */
    private static boolean nightly(App a) {
        return PhoneConfig.get().darkTheme && a != null && !a.dark();
    }

    /** The app is on screen. */
    public boolean shows(App a) {
        App now = app();
        return a == now || now instanceof dev.vlads.uphone.apps.TabsApp t && t.current() == a;
    }

    /** Sets {@link #W} for an app (a folder keeps to one column) on the Duo's cover or its open screen. */
    private void sizeApps(App a, boolean open) {
        spread = open && model == PhoneModel.DUO;
        W = a != null && a.overlay() || model != PhoneModel.DUO ? COL : spread ? 2 * model.screenW() : model.screenW();
    }

    /** Left edge of the screen, in the units of the phone's one column. */
    private float screenX() {
        return -inset() - (spread ? model.screenW() : 0);
    }

    private float screenSpan() {
        return spread ? 2 * model.screenW() : model.screenW();
    }

    /** Where the app's own x = 0 is. */
    private float appX() {
        return app != null && app.overlay() ? 0 : screenX();
    }

    /** Where the switcher, banners and the call card stand: in the middle of the screen. */
    private float chromeX() {
        return spread ? -inset() - COL / 2f : 0;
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
        PhoneModel before = model;
        model = PhoneModel.values()[Math.floorMod(PhoneConfig.get().model, PhoneModel.values().length)];
        if (dev.vlads.uphone.net.Shop.locked(model.item())) model = PhoneModel.UPHONE; // not paid for
        if (model != before && isOut()) {
            fold.set(0);
            fold.go(model == PhoneModel.DUO && closed ? 0 : 1);
        }
        Fx.tick(mc, isOut());
        boolean heavy = !locked() && app() != null && (app() instanceof CameraApp || Apps.game(app()))
                || CameraApp.recording() || Calls.state == Calls.State.ACTIVE;
        Battery.tick(mc, isOut(), isOut() && !dark() && !atEar(), heavy);
        if (Battery.dead()) powerOff();
        if (Battery.dead() != wasDead) { // it goes out to a dot, and comes back from one
            wasDead = !wasDead;
            off.set(wasDead ? 0 : 1);
            off.go(wasDead ? 1 : 0);
            if (!wasDead) Boot.start(); // charged enough: it starts again, with the logo
        }
        Boot.tick();
        if (powerHeldAt != 0 && System.currentTimeMillis() - powerHeldAt >= Boot.HOLD_MS) {
            powerHeldAt = 0;
            Boot.powerOff();
        }
        if (asleep && (Calls.ringing() || !isOut())) wake();
        if (!Battery.dead()) off.go(dark() ? 1 : 0);
        // Out of sight behind the dark screen, the lock screen takes the place of what was there.
        if (asleep && off.done()) lock.set(1);
        if (Calls.ringing() && mc.level != null && mc.level.getGameTime() % 24 == 0) Fx.buzz();
        if (app != null && appAnim.target() == 0 && appAnim.done()) app = null;
        sizeApps(app, wide());
        if (crash != null) leaveCrashed();
        if (app != null && isOut()) {
            App ticking = app;
            guard(ticking, "tick", ticking::tick);
        }
        // A long press on a button of the lock screen.
        if (dragging && lockHold > 0 && locked() && System.currentTimeMillis() - dragStartMs >= HOLD_MS
                && Math.hypot(dragX - dragStartX, dragY - dragStartY) < 8) {
            dragging = false;
            click();
            if (lockHold == 1) {
                Torch.toggle();
            } else {
                unlock();
                openApp(Apps.CAMERA, null);
            }
            lockHold = 0;
        }
        // A long press on the home screen: arranging it.
        if (dragging && homePress && !edit.on && !shut() && !locked() && app() == null && !switching() && !dragFromBottom
                && shownPage() >= 0 && System.currentTimeMillis() - dragStartMs >= HOLD_MS
                && Math.hypot(dragX - dragStartX, dragY - dragStartY) < 6) {
            edit.start(dragX, dragY);
            pressedIcon = null;
            click();
        }
        if (edit.on && (locked() || !isOut() || shut() || app() != null)) edit.stop();
        edit.tick();
        if (locked()) shade.reset();
        cover.tick();
        if (model == PhoneModel.FLIP && isOut()) fold.go(locked() ? 0 : 1); // a clamshell is shut while locked
        if (touching() && !(mc.gui.screen() instanceof PhoneInputScreen)) touchEnded();
        ear.go(isOut() && !touching() && !shut() && dev.vlads.uphone.net.Calls.inVoice() ? 1 : 0);
    }

    /** The battery ran out: whatever ran stops, and a call is dropped, as there is no screen to hang it up with. */
    void powerOff() {
        dev.vlads.uphone.apps.Usage.closed(); // a switched off phone counts no screen time
        if (app != null) {
            app.hidden();
            app = null;
            appAnim.set(0);
            Messenger.viewing = null;
        }
        sw.set(0);
        dropPointer();
        CameraApp.stopRecording();
        Calls.end(); // an incoming one too: it could not be seen or answered
    }

    /** The screen is out: put out with the power button, or under water, or the phone is switched off. */
    public boolean dark() {
        return asleep || Fx.underWater() || Boot.off() && !Boot.shutting();
    }

    /** The phone has been switched on: its lock screen is what comes first. */
    void bootedUp() {
        asleep = false;
        lock.set(1);
        off.set(0);
    }

    /** When the power button went down, or 0; held long enough it switches the phone off. */
    private long powerHeldAt;

    /** Lights a screen the power button put out: the lock screen is there. */
    public void wake() {
        if (!asleep) return;
        asleep = false;
        lock.set(1);
        click();
    }

    /** At the ear for a voice call: the display is off and the phone is turned in towards the head. */
    public boolean atEar() {
        return ear.target() > 0.5f;
    }

    /** How far the phone has turned on its side, 0 to 1. */
    float turnAmount() {
        return turn.value();
    }

    public float earAmount() {
        return ear.value();
    }

    public void click() {
        sound(SoundEvents.UI_BUTTON_CLICK.value(), 1.2f, 0.25f);
    }

    /** A ringtone or a notification: as loud as chosen in Settings. */
    public static void alert(net.minecraft.sounds.SoundEvent event, float pitch, float volume) {
        float v = volume * PhoneConfig.get().ringVolume / 100f;
        if (v > 0 && !PhoneConfig.get().dnd && !Quiet.holdsSound()) sound(event, pitch, v);
    }

    public static void sound(net.minecraft.sounds.SoundEvent event, float pitch, float volume) {
        if (PhoneConfig.get().sounds && !PhoneConfig.get().silent) {
            Minecraft.getInstance().getSoundManager().play(Levels.tone(event, pitch, volume));
        }
    }

    /** An alarm rings through silent mode, as on a phone; only the ringer's volume turns it down. */
    public static void alarm(net.minecraft.sounds.SoundEvent event, float pitch) {
        float v = PhoneConfig.get().ringVolume / 100f;
        if (v > 0) Minecraft.getInstance().getSoundManager().play(Levels.tone(event, pitch, v));
    }

    public PhoneModel model() {
        return model;
    }

    // ---- layout ----

    /** Window pixels per display unit of the phone on its side: half the window wide at most, a phone in the hand. */
    public float sidewaysPixels(float windowW, float windowH) {
        return Math.min(windowW * 0.5f / model.bodyH(), windowH * 0.55f / model.bodyW());
    }

    /** How big the shut Duo is next to the other phones. */
    static final float DUO_SHUT = 0.8f;

    /** Works out where the phone is this frame, in GUI units. */
    private void layout(int gw, int gh) {
        Minecraft mc = Minecraft.getInstance();
        int scale = mc.getWindow().getGuiScale();
        float realH = gh * scale;
        float bodyH = model.bodyH();
        float t = touch.value();
        float size = PhoneConfig.get().uiScale / 100f, most = realH * 0.97f / bodyH; // never taller than the window
        // The crisp half step is chosen at 100%; the size setting then scales it, so every step of it shows.
        float raw = realH * 0.48f / bodyH, crisp = pixelsFor(raw);
        // Held, the phone keeps its size on every window; the half step is used only when it is close to it.
        float held = sized(Math.min(most, Math.abs(crisp - raw) > raw * 0.08f ? raw : crisp), size, most);
        float raised = sized(Math.min(most, pixelsFor(realH * 0.80f / bodyH)), size, most);
        float turned = turn.value();
        float wide = pixelsFor(sidewaysPixels(gw * scale, realH));
        // On its side and only held it is a little bigger than held upright: it is there to be watched.
        float pixels = Anim.lerp(Anim.lerp(held, raised, t), Anim.lerp(Math.min(wide, held * 1.4f), wide, t), turned);
        // The shut Duo is short and wide, so it is drawn smaller; it grows to full size as it opens.
        // Never below a pixel a unit because of that, where the size was not already under it.
        if (model == PhoneModel.DUO) {
            float small = pixels * Anim.lerp(DUO_SHUT, 1, fold.value() * (1 - ear.value()));
            pixels = Math.max(small, Math.min(1, pixels));
        }
        unit = pixels / scale;
        Draw.k = pixels;
        // The half of the Duo that opens out to the left of the shut phone.
        float extra = model == PhoneModel.DUO ? model.screenW() * unit * fold.value() * (1 - ear.value()) : 0;
        float w = model.bodyW() * unit + extra, h = bodyH * unit;

        // In the off hand: the left side, so the sword stays in view on the right. Mirrored for left-handed players.
        boolean rightHand = phoneInRightHand();
        float heldX = gw * 0.09f, raisedX = gw * 0.16f;
        if (rightHand) {
            heldX = gw - w - heldX;
            raisedX = gw - w - raisedX;
        }
        float heldY = gh - h - gh * 0.13f, raisedY = (gh - h) / 2f;
        // The open Duo is raised to the middle, as if held with both hands.
        if (model == PhoneModel.DUO) raisedX = Anim.lerp(raisedX, (gw - w) / 2, fold.value());
        ox = Anim.lerp(heldX, raisedX, t);
        float y = Anim.lerp(heldY, raisedY, t);

        // Walking sway while held low, like a hand moving with the steps.
        LocalPlayer p = mc.player;
        float swayX = 0, swayY = 0;
        if (p != null && t < 1) {
            float speed = (float) Math.min(1, p.getDeltaMovement().horizontalDistance() * 6);
            float phase = p.moveDist * (float) Math.PI;
            float sway = (float) Math.abs(Math.cos(phase)) * 5 * speed * (1 - t);
            swayX = (float) Math.sin(phase) * 3 * speed * (1 - t);
            swayY = sway;
        }
        // On its side the phone stays in the same hand: low on that side, its long edge towards the middle.
        float sideX = gw * 0.12f + bodyH * unit / 2;
        if (rightHand) sideX = gw - sideX;
        ox = Anim.lerp(ox, sideX - w / 2, turned);
        y = Anim.lerp(y, gh - gh * 0.14f - model.bodyW() * unit / 2 - h / 2, turned);
        ox += swayX;
        y += swayY;
        // Riding, it is held in both hands in the lap, nearer the middle; in a boat it rocks with the water.
        if (p != null && p.isPassenger()) {
            float ride = (1 - t) * (1 - turned);
            ox = Anim.lerp(ox, (gw - w) / 2 + (rightHand ? gw : -gw) * 0.2f, ride);
            y += gh * 0.05f * ride;
            if (p.getVehicle() instanceof net.minecraft.world.entity.vehicle.boat.AbstractBoat) {
                y += (float) Math.sin(System.currentTimeMillis() / 420.0) * 3 * ride;
            }
        }
        if (Fx.underWater()) y += (float) Math.sin(System.currentTimeMillis() / 700.0) * 4 + gh * 0.03f * (1 - t);
        ox += Fx.shake();
        float e = ear.value();
        float earX = (rightHand ? gw * 0.7f : gw * 0.3f) - w / 2, earY = gh * 0.36f - h / 2;
        ox = Anim.lerp(ox, earX, e);
        y = Anim.lerp(y, earY, e);
        ox += extra; // ox is where the shut phone's body is
        oy = Anim.lerp(gh + 8, Math.max(2, y), out.value());
    }

    /**
     * Where on screen (GUI units) the fist holding the phone is: behind the lower part of the phone. Null when no
     * arm should be drawn. The arm itself is drawn with the world, by {@link PhoneArm}, so the phone covers it.
     */
    public float[] grip() {
        float[] r = rect();
        if (r == null || Fx.slow() || Popsocket.using()) return null; // touching the wall: no hand in the picture
        boolean right = phoneInRightHand();
        // On its side it is held by the bottom edge, near the end on the hand's side.
        float turned = turn.value();
        float x = Anim.lerp(r[0] + r[2] * (right ? 0.6f : 0.4f), r[0] + r[2] / 2 + r[3] * (right ? 0.3f : -0.3f), turned);
        float y = Anim.lerp(r[1] + r[3] * 0.92f, r[1] + r[3] / 2 + r[2] * 0.42f, turned);
        // The hand holds the outer half.
        if (model == PhoneModel.DUO && !right) x -= model.screenW() * unit * fold.value() * (1 - ear.value());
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

    /**
     * The display as shares of the window: x, y, width, height; what a shared screen is cut from. Null when it is not
     * in plain sight: put away, turned, shut, or with something else of the game's over it (a chat, a menu, F3).
     */
    public float[] screenArea() {
        Minecraft mc = Minecraft.getInstance();
        var screen = mc.gui.screen();
        if (rect() == null || screen != null && !(screen instanceof PhoneInputScreen) || mc.debugEntries.isOverlayVisible()
                || sideways() || shut() || atEar() || out.value() < 0.999f) return null;
        float gw = mc.getWindow().getGuiScaledWidth(), gh = mc.getWindow().getGuiScaledHeight();
        // The open Duo's two halves are one screen, the second to the left of where the shut phone is.
        float x = ox + (model.side - (wide() ? model.screenW() : 0)) * unit + (model == PhoneModel.DUO && !wide() ? inset() * unit : 0);
        float w = (wide() ? 2 * model.screenW() : COL) * unit;
        return new float[]{x / gw, (oy + model.top * unit) / gh, w / gw, H * unit / gh};
    }

    /** The phone is held in the off hand, which is the right one for a left-handed player. */
    static boolean phoneInRightHand() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && p.getMainArm() == HumanoidArm.LEFT;
    }

    /** Whole or half pixels per unit for a crisp font; never under one. */
    /** {@code base} at the chosen size: above 100% the room left up to {@code most} is shared, so 150% fills it. */
    private static float sized(float base, float size, float most) {
        if (size <= 1) return base * size;
        return base + (Math.min(most, base * 1.5f) - base) * Math.min(1, (size - 1) * 2);
    }

    private static float pixelsFor(float raw) {
        return Math.max(1, (float) Math.floor(raw * 2) / 2f);
    }

    /** GUI coordinates to display units. */
    double lx(double mx) {
        return (mx - ox) / unit - (sideways() ? turnedCorner()[0] : model.side + inset());
    }

    double ly(double my) {
        return (my - oy) / unit - (sideways() ? turnedCorner()[1] : model.top);
    }

    boolean onPhone(double gx, double gy) {
        double x = (gx - ox) / unit, y = (gy - oy) / unit;
        if (sideways()) {
            return Math.abs(x - model.bodyW() / 2f) <= model.bodyH() / 2f && Math.abs(y - model.bodyH() / 2f) <= model.bodyW() / 2f;
        }
        if (shut()) return cover.contains(x, y - model.bodyH() / 2f);
        float from = wide() ? -model.screenW() : 0;
        float button = y > model.bodyH() * 0.25f && y < model.bodyH() * 0.4f ? 6 : 0; // the side button sticks out
        return x >= from && x < model.bodyW() + button && y >= 0 && y < model.bodyH();
    }

    // ---- the charm under the cursor ----

    /** The cursor relative to the charm's ring, in body units; null when there is no charm. */
    private double[] fromRing(double gx, double gy, Dangle.Hang hang) {
        if (unit <= 0 || PhoneStyle.own().charm() == PhoneStyle.Charm.NONE) return null;
        double x = (gx - ox) / unit, y = (gy - oy) / unit;
        double cx = model.bodyW() / 2.0, cy = model.bodyH() / 2.0, roll = turn.value() * Mth.HALF_PI;
        double dx = x - cx, dy = y - cy, cos = Math.cos(roll), sin = Math.sin(roll);
        x = cx + dx * cos - dy * sin; // turned back with the phone
        y = cy + dx * sin + dy * cos;
        double ringX = phoneInRightHand() ? model.bodyW() + hang.off() - hang.inset()
                : (wide() ? -model.screenW() : 0) - hang.off() + hang.inset();
        return new double[]{x - ringX, y - hang.y()};
    }

    /** Takes hold of the charm if the cursor is on it. */
    boolean grabCharm(double gx, double gy) {
        Dangle.Hang hang = Dangle.hang(model, PhoneStyle.own(), body3d);
        double[] at = fromRing(gx, gy, hang);
        if (at == null) return false;
        float side = phoneInRightHand() ? 1 : -1;
        float[] middle = Dangle.middle(PhoneStyle.own().charm() == PhoneStyle.Charm.NONE ? Dangle.rest(hang, model.bodyH(), side)
                : Dangle.swing(hang, model.bodyH(), side, turn.value() * Mth.HALF_PI));
        if (Math.hypot(at[0] - middle[0], at[1] - middle[1]) > hang.radius() + 8) return false;
        dragCharm(gx, gy);
        return true;
    }

    void dragCharm(double gx, double gy) {
        Dangle.Hang hang = Dangle.hang(model, PhoneStyle.own(), body3d);
        double[] at = fromRing(gx, gy, hang);
        if (at != null) Dangle.grab(hang, phoneInRightHand() ? 1 : -1, at[0], at[1]);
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
        dev.vlads.uphone.apps.Ui.restyle();
        turn.go(sideways() ? 1 : 0);
        layout(g.guiWidth(), g.guiHeight());
        body3d = solid(); // then PhoneArm draws the body and the charm with the world
        if (behindSpyglass()) {
            Draw.k = k0;
            return;
        }
        sizeApps(app, wide());
        double mx = touching() ? mouseX : -1, my = touching() ? mouseY : -1;

        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(ox, oy);
        pose.scale(unit, unit);
        boolean landscape = turn.value() > 0.98f && sideways();
        float[] lean = Fx.leaning();
        if (!body3d && (lean[0] != 0 || lean[1] != 0)) { // the pressed side gives way: the far one stays put
            float px = model.bodyW() * (0.5f - 0.5f * Math.signum(lean[0])), py = model.bodyH() * (0.5f - 0.5f * Math.signum(lean[1]));
            pose.translate(px, py);
            pose.scale(1 - 0.022f * Math.abs(lean[0]), 1 - 0.014f * Math.abs(lean[1]));
            pose.translate(-px, -py);
        }
        pose.pushMatrix();
        pose.translate(model.bodyW() / 2f, model.bodyH() / 2f);
        pose.rotate((float) (-Math.PI / 2) * turn.value());
        pose.translate(-model.bodyW() / 2f, -model.bodyH() / 2f);

        int color = PhoneModel.COLORS[Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length)];
        PhoneStyle style = PhoneStyle.own();
        float open = turn.value() > 0.01f ? 1 : fold.value();
        if (model == PhoneModel.FLIP && open < 0.999f) {
            drawClam(g, mx, my, color, style, open);
        } else if (model == PhoneModel.DUO && open > 0.001f && open < 0.999f) {
            drawUnfolding(g, color, style, open);
        } else if (wide() && turn.value() <= 0.01f) {
            drawOpen(g, mx, my, color, style);
        } else {
            drawPhone(g, mx, my, color, style);
        }
        pose.popMatrix();

        if (landscape) {
            float[] corner = turnedCorner();
            pose.translate(corner[0], corner[1]);
            Draw.clipOut(g, 0, 0, H, COL);
            try {
                if (crash == null) app().renderLandscape(g, mx, my, H, COL);
            } catch (RuntimeException | LinkageError | StackOverflowError e) {
                Draw.night = false;
                failed(app(), "render", e);
            }
            g.disableScissor();
            float[] turnedBody = {model.bodyW() / 2f - model.bodyH() / 2f - corner[0], model.bodyH() / 2f - model.bodyW() / 2f - corner[1],
                    model.bodyH(), model.bodyW(), model.frameR - 2.2f};
            Draw.cornerMask(g, 0, 0, H, COL, model.screenR, GLASS, turnedBody);
        }
        pose.popMatrix();
        sizeApps(app, wide()); // the unfolding animation lays out both ways
        drawFoldButton(g);
        if (atEar()) drawCallPill(g);
        Draw.k = k0;
    }

    /** While the dark screen is at the ear: who the call is with and for how long. */
    private void drawCallPill(GuiGraphicsExtractor g) {
        long s = Math.max(0, (System.currentTimeMillis() - Calls.since) / 1000);
        String text = Calls.peer + "  " + s / 60 + ":" + String.format("%02d", s % 60);
        Draw.k = Minecraft.getInstance().getWindow().getGuiScale();
        float w = Draw.font().width(text) + 24, x = (g.guiWidth() - w) / 2f, y = g.guiHeight() - 74;
        Draw.roundRect(g, x, y, w, 16, 8, 0xB0000000);
        Draw.circle(g, x + 9, y + 8, 3, 0xFF34C759);
        Draw.text(g, text, x + 16, y + 4, 0xFFFFFFFF);
    }

    /** Under the raised Duo: a button that opens or shuts it. */
    private void drawFoldButton(GuiGraphicsExtractor g) {
        foldButton = null;
        if (model != PhoneModel.DUO || !touching()) return;
        String text = I18n.get(closed ? "uphone.duo.unfold" : "uphone.duo.fold",
                UPhone.foldKey.getTranslatedKeyMessage().getString());
        float extra = model.screenW() * unit * fold.value() * (1 - ear.value());
        float w = Draw.font().width(text) + 16, h = 16;
        float x = ox - extra + (model.bodyW() * unit + extra - w) / 2;
        float y = Math.min(g.guiHeight() - h - 2, oy + model.bodyH() * unit + 4);
        Draw.k = Minecraft.getInstance().getWindow().getGuiScale();
        Draw.roundRect(g, x, y, w, h, 8, 0xB0000000);
        Draw.centered(g, text, x + w / 2, y + 4, 0xFFFFFFFF);
        foldButton = new float[]{x, y, w, h};
    }

    /** The body (unless the world draws it) and what the screen shows, at the body's top left corner. */
    private void drawPhone(GuiGraphicsExtractor g, double mx, double my, int color, PhoneStyle style) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        if (!body3d) {
            model.drawBody(g, color, style);
            model.drawCharm(g, style, phoneInRightHand(), turn.value() * Mth.HALF_PI, true);
        }
        int in = inset();
        pose.translate(model.side + in, model.top);
        Draw.snap(g);
        boolean lit = true;
        if (turn.value() > 0.01f) {
            // Scissor boxes cannot turn with the phone, so the display is plain black while it turns.
            Draw.rect(g, 0, 0, COL, H, 0xFF000000);
        } else if (!atEar() && ear.value() < 0.05f) { // not before it has turned back from the ear
            Draw.clipOut(g, -in, 0, COL + in, H);
            pose.pushMatrix();
            Wet.shake(pose);
            Scenery.cursor(mx, my);
            drawDisplay(g, mx, my);
            pose.popMatrix();
            g.disableScissor();
        } else {
            lit = false; // at the ear the screen is off: the dark glass of the body is all there is
        }
        // What lies on the glass goes on before the corners are masked, so that none of it reaches onto the frame.
        if (turn.value() <= 0.01f && lit) Wet.draw(g, -in, 0, model.screenW(), H);
        if (turn.value() <= 0.01f && lit) Scenery.draw(g, -in, 0, model.screenW(), H);
        if (lit) maskCorners(g, -in, 0, model.screenW(), H, -model.side - in, -model.top, model.bodyW(), color, style);
        if (turn.value() <= 0.01f) Cracks.draw(g, -in, 0, model.screenW(), H);
        pose.popMatrix();
    }

    /**
     * Rounds the corners of the display at (x, y). Its square corners reach a little past the glass onto the frame,
     * so that part is painted like the frame and only what lies on the glass is black. Under a case nothing is
     * painted on the case's lip. {@code bx, by, bw} is the body.
     */
    private void maskCorners(GuiGraphicsExtractor g, float x, float y, float w, float h, float bx, float by, float bw,
                             int color, PhoneStyle style) {
        float bh = model.bodyH(), lip = body3d && style.cover() != PhoneStyle.Case.NONE ? 1.5f : 0.4f;
        float[] frame = {bx + lip, by + lip, bw - 2 * lip, bh - 2 * lip, model.frameR - lip};
        float edge = body3d ? 3.5f : 2.2f; // how far in from the body's edge the glass starts
        float[] glass = {bx + edge, by + edge, bw - 2 * edge, bh - 2 * edge, model.frameR - edge};
        Draw.cornerMask(g, x, y, w, h, model.screenR, Draw.mix(color, 0xFFFFFFFF, body3d ? 0.1f : 0), frame);
        Draw.cornerMask(g, x, y, w, h, model.screenR, GLASS, glass);
    }

    /** The clamshell opening: the lower half lies still and the lid swings up from over it. */
    private void drawClam(GuiGraphicsExtractor g, double mx, double my, int color, PhoneStyle style, float f) {
        int bw = model.bodyW(), bh = model.bodyH();
        int mid = bh / 2;
        float up = (float) -Math.cos(Math.PI * f); // -1: folded over the lower half, 1: upright
        float hidden = up < 0 ? Math.max(0, -up * mid - model.frameR) : 0;
        if (up > -0.999f) {
            Draw.clip(g, -8, mid + hidden, bw + 8, bh + 8);
            drawPhone(g, mx, my, color, style);
            g.disableScissor();
        }
        if (Math.abs(up) < 0.03f) return;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, mid);
        pose.scale(1, Math.abs(up));
        if (up < 0) {
            model.drawLid(g, color, mid);
            boolean still = f <= 0.001f; // nothing lights up under the mouse while the lid moves
            cover.draw(g, still ? mx : -1, still ? my : -1);
            model.drawLidLenses(g, color);
        } else {
            pose.translate(0, -mid);
            Draw.clip(g, -8, -8, bw + 8, mid);
            drawPhone(g, mx, my, color, style);
            g.disableScissor();
        }
        pose.popMatrix();
    }

    /** The Duo opening like a book: the cover swings left from over one half and shows the other. */
    private void drawUnfolding(GuiGraphicsExtractor g, int color, PhoneStyle style, float f) {
        int bw = model.bodyW(), bh = model.bodyH(), hinge = model.side;
        float w = (float) -Math.cos(Math.PI * f); // -1: shut, 1: laid open
        sizeApps(app, true);
        Draw.clip(g, hinge, -8, bw + 8, bh + 8);
        drawOpen(g, -1, -1, color, style);
        g.disableScissor();
        if (Math.abs(w) < 0.03f) return;
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(hinge, 0);
        pose.scale(Math.abs(w), 1);
        pose.translate(-hinge, 0);
        if (w < 0) {
            sizeApps(app, false);
            drawPhone(g, -1, -1, color, style);
        } else {
            Draw.clip(g, -model.screenW() - 8, -8, hinge, bh + 8);
            drawOpen(g, -1, -1, color, style);
            g.disableScissor();
        }
        pose.popMatrix();
    }

    /** The open Duo: one screen across the whole body, which an app fills from edge to edge. */
    private void drawOpen(GuiGraphicsExtractor g, double mx, double my, int color, PhoneStyle style) {
        Matrix3x2fStack pose = g.pose();
        int in = inset(), sw = model.screenW();
        float x = screenX(), span = screenSpan(), seam = -in;
        pose.pushMatrix();
        if (!body3d) {
            model.drawOpen(g, color, style);
            pose.pushMatrix();
            if (!phoneInRightHand()) pose.translate(-sw, 0); // the charm hangs from the outer edge
            model.drawCharm(g, style, phoneInRightHand(), turn.value() * Mth.HALF_PI, true);
            pose.popMatrix();
        }
        pose.translate(model.side + in, model.top);
        Draw.snap(g);
        Draw.clipOut(g, x, 0, x + span, H);
        if (Battery.dead()) {
            Battery.drawEmpty(g, x, 0, span, H);
        } else if (Boot.covers() || Boot.shutting()) {
            Boot.draw(g, x, span, H, mx, my);
        } else {
            float l = lock.value(), a = appAnim.value();
            boolean full = app != null && !app.overlay() && a >= 1 && sw() <= 0.01f; // an app covers everything
            if (l < 1) {
                if (!full) wallpaper(g, false, x, 0, span, H);
                drawContent(g, mx, my, 1, true);
                if (l == 0) barRoom(g, x, span, 11);
                // The crease of the fold.
                Draw.rect(g, seam - 6, 0, 12, H, 0x0C000000);
                Draw.rect(g, seam - 2, 0, 4, H, 0x12000000);
            }
            if (l > 0) drawLock(g, l, x, span);

            boolean inApp = l <= 0.5f && app != null && !app.overlay() && a >= 0.5f;
            boolean white = !inApp || app.dark() || nightly(app);
            int ink = white ? 0xFFFFFFFF : 0xFF111111;
            drawOpenStatus(g, ink, inApp);
            drawIsland(g, x);
            shade.draw(g, x, span, chromeX());
            pose.pushMatrix();
            pose.translate(chromeX(), 0);
            drawNotices(g);
            pose.popMatrix();
            homeBar(g, seam, shade.shown() ? 0xFFFFFFFF : ink);
            overlays(g, x, span);
        }
        g.disableScissor();
        Wet.draw(g, x, 0, span, H);
        Scenery.draw(g, x, 0, span, H);
        maskCorners(g, x, 0, span, H, x - model.side, -model.top, model.bodyW() + sw, color, style);
        Cracks.draw(g, x, 0, span, H);
        pose.popMatrix();
    }

    /** How far the app switcher is open. */
    private float sw() {
        return sw.value();
    }

    private static void homeBar(GuiGraphicsExtractor g, float cx, int color) {
        Draw.roundRect(g, cx - 32, H - 8, 64, 3, 1.5f, color);
    }

    /**
     * The home or lock wallpaper over a box. A wide screen (the Duo) is not filled by zooming into a tall picture:
     * an own photo is cut to the screen's shape, and a built-in one is laid twice, the second time mirrored.
     */
    private static void wallpaper(GuiGraphicsExtractor g, boolean lock, float x, float y, float w, float h) {
        float want = w / h;
        Identifier own = want > 0.5f ? Wallpapers.wide(lock, want) : null;
        if (own != null) {
            int tw = Wallpapers.wideWidth(want);
            Draw.region(g, own, x, y, w, h, 0, 0, tw, Wallpapers.H, tw, Wallpapers.H, 0xFFFFFFFF);
        } else if (want > 1) {
            piece(g, Wallpapers.current(lock), x, y, w / 2, h);
            Matrix3x2fStack pose = g.pose();
            pose.pushMatrix();
            pose.translate(x + w, y);
            pose.scale(-1, 1);
            piece(g, Wallpapers.current(lock), 0, 0, w / 2, h);
            pose.popMatrix();
        } else {
            piece(g, Wallpapers.current(lock), x, y, w, h);
        }
    }

    /** The picture's middle, cut to the box's shape. */
    private static void piece(GuiGraphicsExtractor g, Identifier tex, float x, float y, float w, float h) {
        float want = w / h;
        int tw = Wallpapers.W, th = Wallpapers.H, rw = tw, rh = Math.round(tw / want);
        if (rh > th) {
            rh = th;
            rw = Math.min(tw, Math.round(th * want));
        }
        Draw.region(g, tex, x, y, w, h, (tw - rw) / 2, (th - rh) / 2, rw, rh, tw, th, 0xFFFFFFFF);
    }

    /** The big picture card that fills the left half while nothing is open. */
    private float[] widgetRect() {
        int in = inset();
        return new float[]{-in - model.screenW() + 18, 40, model.screenW() - 36, H - 152};
    }

    /** The clock and the battery under the picture card. */
    private Widgets.Card[] smallWidgets() {
        float[] r = widgetRect();
        float y = r[1] + r[3] + 8, half = (r[2] - 8) / 2;
        return new Widgets.Card[]{new Widgets.Card(Apps.CLOCK, new float[]{r[0], y, half, 66}),
                new Widgets.Card(Apps.SETTINGS, new float[]{r[0] + half + 8, y, half, 66})};
    }

    private void drawWidgets(GuiGraphicsExtractor g, double mx, double my) {
        float[] r = widgetRect();
        boolean hover = lock.value() == 0 && Draw.inside(mx, my, r[0], r[1], r[2], r[3]);
        Draw.roundRect(g, r[0], r[1], r[2], r[3], 20, 0x66101018);
        boolean picture = ((PhotosApp) Apps.PHOTOS).widget(g, r[0], r[1], r[2], r[3], 20);
        String date = today("d MMMM");
        if (!picture) { // no photos yet: the app's own picture stands there
            Draw.image(g, Apps.PHOTOS.icon(), r[0] + r[2] / 2 - 32, r[1] + r[3] / 2 - 48, 64, 64, 96, 96);
            Draw.centered(g, Draw.fit(I18n.get("uphone.msg.no_photos"), r[2] - 24), r[0] + r[2] / 2, r[1] + r[3] / 2 + 28, 0xCCFFFFFF);
        } else {
            Draw.roundRect(g, r[0] + 8, r[1] + r[3] - 42, r[2] - 16, 34, 12, 0x88000000);
        }
        Draw.text(g, Draw.fit(I18n.get("uphone.duo.today"), r[2] - 36), r[0] + 18, r[1] + r[3] - 36, 0xFFFFFFFF);
        Draw.text(g, date, r[0] + 18, r[1] + r[3] - 22, 0xCCFFFFFF);
        if (hover) Draw.roundRect(g, r[0], r[1], r[2], r[3], 20, 0x18FFFFFF);
        Widgets.draw(g, mx, my, smallWidgets(), lock.value() == 0);
    }

    /** The home screen and what is open over it. */
    private void drawContent(GuiGraphicsExtractor g, double mx, double my, int dock, boolean widgets) {
        float a = appAnim.value();
        float l = lock.value();
        boolean over = app != null && app.overlay();
        // Under a folder the home screen stays as it is.
        if (l < 1 && (a < 1 || over)) {
            if (widgets) drawWidgets(g, over ? -1 : mx, over ? -1 : my);
            drawHome(g, over ? -1 : mx, over ? -1 : my, over ? 0 : a, dock);
            if (edit.on && a == 0 && l == 0) edit.draw(g);
        }
        if (a > 0 && app != null) {
            if (app instanceof FolderApp folder) drawFolder(g, folder, Wallpapers.current(false), mx, my, a, dock);
            else drawApp(g, mx, my, a);
        }
        if (sw.value() > 0.01f) {
            g.pose().pushMatrix();
            g.pose().translate(chromeX(), 0);
            drawSwitcher(g);
            g.pose().popMatrix();
        }
    }

    /** A message banner and the call overlay, over everything. */
    private void drawNotices(GuiGraphicsExtractor g) {
        boolean bannerHidden = app() instanceof MessagesApp && Messenger.viewing != null && Messenger.viewing.equals(Banner.chatId());
        Draw.night = PhoneConfig.get().darkTheme;
        if (!bannerHidden) Banner.draw(g, 8, 32, COL - 16);
        Draw.night = false;
        dev.vlads.uphone.apps.CallOverlay.draw(g, this);
    }

    /** A screen as wide as the phone's body: an ordinary phone or the Duo's cover. */
    private void drawDisplay(GuiGraphicsExtractor g, double mx, double my) {
        float a = appAnim.value();
        float l = lock.value();
        int in = inset();
        if (Battery.dead()) { // nothing but that
            Battery.drawEmpty(g, -in, 0, model.screenW(), H);
            if (!off.done()) Fx.screenOff(g, -in, model.screenW(), H, off.value());
            return;
        }
        if (Boot.covers() || Boot.shutting()) { // switched off, starting, or the first launch
            Boot.draw(g, -in, model.screenW(), H, mx, my);
            return;
        }
        // Nothing is drawn under a fully open app, so nothing can show through it.
        if (a < 1 || app == null || app.overlay() || l > 0 || sw.value() > 0.01f) {
            wallpaper(g, false, -in, 0, model.screenW(), H);
        }
        drawContent(g, mx, my, 0, false);
        if (l == 0) barRoom(g, -in, model.screenW(), model.android() ? 19 : 11);
        if (l > 0) drawLock(g, l, -in, model.screenW());

        boolean white = l > 0.5f || a < 0.5f || app == null || app.dark() || nightly(app);
        drawStatusBar(g, white);
        drawIsland(g, -in);
        shade.draw(g, -in, model.screenW(), 0);
        white |= shade.shown();
        drawNotices(g);
        int bar = white ? 0xFFFFFFFF : 0xFF111111;
        // Android's buttons stay over the wallpaper, and light, till the app's window is down to them.
        if (model.android()) drawNav(g, a < 0.9f ? 0xFFFFFFFF : bar);
        else homeBar(g, COL / 2f, bar);
        overlays(g, -in, model.screenW());
    }

    private void barRoom(GuiGraphicsExtractor g, float x, float w, float h) {
        if (app == null || app.overlay() || app.dark() || app.edgeToEdge() || appAnim.value() < 1 || sw.value() > 0.01f) return;
        // The theme turns the colour once here; drawing it in night mode again would flip a strip this thin back to white.
        Draw.night = nightly(app);
        int paper = Draw.paper(guard(app, "background", () -> app.background(), 0xFFFFFFFF));
        Draw.night = false;
        Draw.rect(g, x, H - h, w, h, paper);
    }

    /** Android's three buttons: back, home, recent apps. */
    private static void drawNav(GuiGraphicsExtractor g, int color) {
        float y = H - 11;
        for (int i = 0; i < 8; i++) Draw.rect(g, COL * 0.25f - 4 + i, y - (i + 1) / 2f, 1, i + 1, color);
        Draw.circle(g, COL / 2f, y, 4.5f, color);
        Draw.roundRect(g, COL * 0.75f - 4, y - 4, 8, 8, 1.5f, color);
    }

    private void navTap(double x) {
        if (x > COL * 0.625) {
            openSwitcher();
            return;
        }
        if (x < COL * 0.375) {
            if (app() != null) goHome();
        } else if (app() != null) {
            toHome();
        } else {
            page = 0;
        }
        click();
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

    /** The middle of the status bar, and how wide its signal and battery marks are. */
    private static final float STATUS_Y = 17, SIGNAL_W = 15, BATTERY_W = 24;
    /** The dot that says the darknet is on. */
    private static final int DARKNET = 0xFFB078FF;

    private void drawStatusBar(GuiGraphicsExtractor g, boolean white) {
        int color = white ? 0xFFFFFFFF : 0xFF000000;
        if (model.android()) {
            Draw.text(g, clock(), 14, STATUS_Y - 4, color);
            if (PhoneConfig.get().silent || PhoneConfig.get().dnd) bellOff(g, 18 + Draw.font().width(clock()), STATUS_Y - 0.5f, color);
            model.drawCutout(g);
            if (PhoneConfig.get().airplane) plane(g, COL - 32, STATUS_Y, color);
            else if (Link.source() == Link.Source.WIFI) wifi(g, COL - 31.5f, STATUS_Y + 4, color);
            else for (int i = 0; i < 9; i++) {
                Draw.rect(g, COL - 36 + i, STATUS_Y + 4 - i, 1, i + 1, Link.source() == Link.Source.NONE ? Draw.fade(color, 0.3f) : color); // signal
            }
            Battery.upright(g, COL - 23, STATUS_Y - 6, color);
            if (PhoneConfig.get().darknet) Draw.circle(g, COL - 42, STATUS_Y, 2.5f, DARKNET);
            return;
        }
        int in = inset();
        // A camera in the corner pushes the signal and the battery in.
        float right = COL + in - (model.cutout == PhoneModel.Cutout.CORNER ? 20 : 0);
        // The time in the middle of the room left of the island, signal and battery in the middle of the room right of it.
        float ear = (model.screenW() / 2f - 32) / 2f;
        float time = -in + ear - Draw.font().width(clock()) / 2f, group = right - ear - (SIGNAL_W + 6 + BATTERY_W) / 2f;
        if (PhoneConfig.get().darknet) Draw.circle(g, group - 6, STATUS_Y, 2.5f, DARKNET);
        Draw.text(g, clock(), time, STATUS_Y - 4, color);
        if (PhoneConfig.get().silent || PhoneConfig.get().dnd) bellOff(g, time + Draw.font().width(clock()) + 4, STATUS_Y - 0.5f, color);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(-in, 0);
        model.drawCutout(g);
        pose.popMatrix();
        signal(g, group, STATUS_Y + 4.5f, color);
        Battery.icon(g, group + SIGNAL_W + 6, STATUS_Y - 5, color);
    }

    private static void plane(GuiGraphicsExtractor g, float cx, float cy, int color) {
        Draw.roundRect(g, cx - 1, cy - 5, 2, 10, 1, color);
        for (int i = 0; i < 3; i++) {
            Draw.rect(g, cx - 1.5f - i * 1.5f, cy - 1 + i * 0.7f, 1.5f, 2, color);
            Draw.rect(g, cx + i * 1.5f, cy - 1 + i * 0.7f, 1.5f, 2, color);
        }
        Draw.rect(g, cx - 2.5f, cy + 3.5f, 5, 1.2f, color);
    }

    private static void signal(GuiGraphicsExtractor g, float x, float bottom, int color) {
        if (PhoneConfig.get().airplane) {
            plane(g, x + 8, bottom - 4.5f, color);
            return;
        }
        if (Link.source() == Link.Source.WIFI) {
            wifi(g, x + SIGNAL_W / 2f, bottom, color);
            return;
        }
        int bars = Link.source() == Link.Source.NONE ? Draw.fade(color, 0.3f) : color;
        for (int i = 0; i < 4; i++) {
            float bh = 3 + i * 2;
            Draw.roundRect(g, x + i * 4, bottom - bh, 3, bh, 0.8f, bars);
        }
    }

    /** Wi-Fi in the status bar: a fan of three short bars widening upwards, and a dot, round {@code cx}. */
    private static void wifi(GuiGraphicsExtractor g, float cx, float bottom, int color) {
        Draw.circle(g, cx, bottom - 1, 1.1f, color);
        for (int i = 0; i < 3; i++) {
            float w = 4 + i * 4;
            Draw.roundRect(g, cx - w / 2, bottom - 4 - i * 2.4f, w, 1.4f, 0.7f, color);
        }
    }

    /** The open Duo has no camera in the way: the time stands in the top right corner, the rest under it. */
    private void drawOpenStatus(GuiGraphicsExtractor g, int color, boolean row) {
        if (row) {
            float right = COL + inset();
            Draw.right(g, clock(), right - 60, 9, color);
            if (PhoneConfig.get().silent || PhoneConfig.get().dnd) bellOff(g, right - 74 - Draw.font().width(clock()), 12.5f, color);
            signal(g, right - 54, 17.5f, color);
            Battery.icon(g, right - 33, 8, color);
            return;
        }
        float cx = COL + inset() - 35;
        Draw.centered(g, clock(), cx, 15, color);
        if (PhoneConfig.get().silent || PhoneConfig.get().dnd) bellOff(g, cx - Draw.font().width(clock()) / 2f - 14, 18.5f, color);
        signal(g, cx - 14, 36, color);
        Battery.icon(g, cx + 3, 26.5f, color);
    }

    /** A struck-through bell: silent mode. */
    static void bellOff(GuiGraphicsExtractor g, float x, float cy, int color) {
        Draw.roundRect(g, x + 1, cy - 4, 6, 7, 3, color);
        Draw.rect(g, x, cy + 2, 8, 1.2f, color);
        Draw.circle(g, x + 4, cy + 4.5f, 1.2f, color);
        for (int i = 0; i < 9; i++) Draw.rect(g, x + i, cy - 5 + i, 1.3f, 1.3f, 0xFFFF3B30);
    }

    /** @param x left edge of the screen it covers, w that screen's width: the open Duo's is the whole of both halves */
    private void drawLock(GuiGraphicsExtractor g, float l, float x, float w) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, -(1 - l) * H);
        wallpaper(g, true, x, 0, w, H);
        Draw.rect(g, x, 0, w, H, 0x22000000);
        if (model.android()) {
            drawAndroidLock(g);
            pose.popMatrix();
            return;
        }

        // Padlock that opens when the face is recognised.
        boolean opening = !locked();
        float lx = x + w / 2;
        Draw.roundRect(g, lx - 7, 40, 14, 11, 3, 0xFFFFFFFF);
        Draw.roundRect(g, lx - 5, opening ? 30 : 33, 10, 10, 5, 0xFFFFFFFF);
        Draw.roundRect(g, lx - 3, opening ? 32 : 35, 6, 8, 3, 0xFF3A3A60);
        Draw.rect(g, lx - 3, 40, 6, 3, 0xFFFFFFFF);

        Draw.centered(g, today("EEEE, d MMMM"), lx, 62, 0xEEFFFFFF);
        Draw.centered(g, clock(), lx, 76, 5, 0xFFFFFFFF);

        int unread = Messenger.unreadTotal();
        if (unread > 0) {
            float cy = 190;
            float card = lx - COL / 2f + 12;
            Draw.roundRect(g, card, cy, COL - 24, 46, 14, 0x55FFFFFF);
            Draw.image(g, Apps.MESSAGES.icon(), card + 10, cy + 9, 28, 28, 96, 96);
            Draw.text(g, Apps.MESSAGES.title(), card + 46, cy + 11, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(I18n.get("uphone.lock.unread", unread), COL - 82), card + 46, cy + 25, 0xDDFFFFFF);
        }
        drawLockButtons(g, x, w);
        Draw.centered(g, Draw.fit(I18n.get("uphone.lock.tap"), COL - 16), lx, H - 26, 0xCCFFFFFF);
        pose.popMatrix();
    }

    /** Where the torch and camera buttons of the lock screen are: x, y of each. */
    private float[][] lockButtons(float x, float w) {
        // In the two corners, or one over the other on the open Duo's wide screen.
        boolean broad = w > model.screenW();
        float y = model.android() ? H - 76 : H - 52, camX = x + w - (model.android() ? 34 : 40);
        float torchX = broad ? camX : x + (model.android() ? 34 : 40);
        return new float[][]{{torchX, broad ? y - 44 : y}, {camX, y}};
    }

    /** Held, not tapped: the torch turns on or off, the camera opens. */
    private void drawLockButtons(GuiGraphicsExtractor g, float x, float w) {
        float[][] b = lockButtons(x, w);
        long held = System.currentTimeMillis() - dragStartMs;
        for (int i = 0; i < 2; i++) {
            float cx = b[i][0], cy = b[i][1];
            boolean lit = i == 0 && Torch.on();
            float grown = dragging && lockHold == i + 1 ? 4 * Math.min(1, held / (float) HOLD_MS) : 0;
            Draw.circle(g, cx, cy, 18 + grown, lit ? 0xFFFFFFFF : 0x66000000);
            int ink = lit ? 0xFF1C1C1E : 0xFFFFFFFF;
            if (i == 0) {
                Draw.roundRect(g, cx - 5, cy - 10, 10, 5, 1.5f, ink);
                Draw.roundRect(g, cx - 3, cy - 6, 6, 16, 2, ink);
                Draw.circle(g, cx, cy + 1, 1.5f, lit ? 0xFFFFFFFF : 0xFF333333);
            } else {
                Draw.roundRect(g, cx - 4, cy - 8, 8, 5, 2, ink);
                Draw.roundRect(g, cx - 9, cy - 5, 18, 12, 3, ink);
                Draw.circle(g, cx, cy + 1, 3.5f, lit ? 0xFFFFFFFF : 0xFF333333);
                Draw.circle(g, cx, cy + 1, 2, ink);
            }
        }
    }

    /** A big clock in two lines and a fingerprint to touch. */
    private void drawAndroidLock(GuiGraphicsExtractor g) {
        LocalDateTime now = LocalDateTime.now();
        Draw.centered(g, today("EEE, d MMMM"), COL / 2f, 40, 0xEEFFFFFF);
        Draw.centered(g, String.format("%02d", now.getHour()), COL / 2f, 60, 7, 0xFFFFFFFF);
        Draw.centered(g, String.format("%02d", now.getMinute()), COL / 2f, 122, 7, 0xFFFFFFFF);

        int unread = Messenger.unreadTotal();
        if (unread > 0) {
            float cy = 200;
            Draw.roundRect(g, 12, cy, COL - 24, 46, 22, 0x66000000);
            PhoneModel.picture(g, Apps.MESSAGES.icon(), 22, cy + 9, 28, 28, 14, 0, 0, 1, 1);
            Draw.text(g, Apps.MESSAGES.title(), 58, cy + 11, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(I18n.get("uphone.lock.unread", unread), COL - 82), 58, cy + 25, 0xDDFFFFFF);
        }
        float x = COL / 2f, y = H - 76;
        Draw.circle(g, x, y, 18, 0x77000000);
        for (int r = 11; r > 2; r -= 4) {
            Draw.circle(g, x, y, r, 0xFFFFFFFF);
            Draw.circle(g, x, y, r - 1.5f, 0xFF3A3A60);
        }
        drawLockButtons(g, -inset(), model.screenW());
        Draw.centered(g, Draw.fit(I18n.get("uphone.lock.tap"), COL - 16), COL / 2f, H - 40, 0xCCFFFFFF);
        drawNav(g, 0xFFFFFFFF);
    }

    /** Android cuts every app's picture to a circle. */
    private void icon(GuiGraphicsExtractor g, App ap, float x, float y, int tint) {
        if (!model.android()) {
            Draw.image(g, ap.icon(), x, y, ICON, ICON, ap.iconSize(), ap.iconSize(), tint);
            return;
        }
        PhoneModel.picture(g, ap.icon(), x, y, ICON, ICON, ICON / 2f, 0, 0, 1, 1);
        if (tint != 0xFFFFFFFF) Draw.circle(g, x + ICON / 2f, y + ICON / 2f, ICON / 2f, 0x30000000);
    }

    private int pages() {
        return Home.pages();
    }

    /** The home page in view. */
    int shownPage() {
        return Math.max(firstPage(), Math.min(page, edit.on ? pages() : pages() - 1));
    }

    /** Which side the dock of the home screen stands on: 0 along the bottom. */
    int dockSide() {
        return wide() ? 1 : 0;
    }

    /** Arranging the home screen begins, as after a long press on it. */
    public void startEditing() {
        edit.start(-100, -100);
    }

    public void stopEditing() {
        edit.stop();
    }

    public void openShade() {
        shade.open(true, false);
    }

    public void closeShade() {
        shade.open(false);
    }

    /** The island or the chip, when something goes on behind the app in front. */
    private void drawIsland(GuiGraphicsExtractor g, float left) {
        Island.Now now = locked() ? null : Island.now(app());
        islandApp = now == null ? null : now.app();
        islandRect = now == null ? null : Island.draw(g, now, model, left);
    }

    /** Over everything on the screen: the low battery, the volume, brightness, water and the screen going out. */
    private void overlays(GuiGraphicsExtractor g, float x, float w) {
        Battery.lowMark(g, x, w, H);
        Fx.volume(g, x);
        dim(g, x, w);
        Fx.screenOff(g, x, w, H, off.value());
        Fx.drops(g, x, w, H);
    }

    /** Screen brightness, as the shade sets it. */
    private static void dim(GuiGraphicsExtractor g, float x, float w) {
        int brightness = PhoneConfig.get().brightness;
        if (brightness < 100) Draw.rect(g, x, 0, w, H, Draw.withAlpha(0x000000, (100 - brightness) * 0.0085f));
    }

    /** The widgets page stands left of the first one, except on the open Duo, which has its widgets beside it. */
    private int firstPage() {
        return wide() ? 0 : -1;
    }

    /** Turns the home screen by so many pages, as far as there are any. */
    public void turnPage(int by) {
        int last = edit.on ? pages() : pages() - 1; // while arranging there is an empty page after the last one
        page = Math.max(firstPage(), Math.min(last, Math.max(firstPage(), page) + by));
    }

    /** Where the home screen is while it turns to {@code target}: a page number between two pages, easing to it. */
    private float pagePos(int target) {
        if (turnTo == Integer.MIN_VALUE) turnTo = target;
        if (target != turnTo) {
            turnFrom = Anim.lerp(turnFrom, turnTo, pageSlide.value());
            turnTo = target;
            pageSlide.set(0);
            pageSlide.go(1);
        }
        return Anim.lerp(turnFrom, turnTo, pageSlide.value());
    }

    /** @param dock 0: along the bottom; 1 or -1: down the right or left edge, as on the open Duo */
    private void drawHome(GuiGraphicsExtractor g, double mx, double my, float a, int dock) {
        Matrix3x2fStack pose = g.pose();
        // While it swells around an opening app, its dock must not slide down over Android's three buttons.
        boolean cut = a > 0 && dock == 0 && model.android();
        if (cut) Draw.clip(g, -inset(), 0, -inset() + model.screenW(), H - 19);
        pose.pushMatrix();
        float s = Anim.lerp(1, 0.92f, lock.value()) * Anim.lerp(1, 1.18f, a);
        // The home screen swells away from the icon that is opening, like the app is coming out of it.
        float px = a > 0 ? Anim.lerp(COL / 2f, appFrom[0] + appFrom[2] / 2, 0.8f) : COL / 2f;
        float py = a > 0 ? Anim.lerp(H / 2f, appFrom[1] + appFrom[3] / 2, 0.8f) : H / 2f;
        pose.translate(px, py);
        pose.scale(s, s);
        pose.translate(-px, -py);
        float k = Draw.k;
        Draw.k = k * s;
        boolean live = lock.value() == 0 && a == 0;

        page = Math.min(page, edit.on ? pages() : pages() - 1);
        int lowest = dock == 0 ? -1 : 0, shown = Math.max(lowest, page);
        List<App> grid = Apps.grid();
        List<int[]> cells = Home.cells();
        // Turning a page slides the two pages in view past each other; at rest only the one page is drawn.
        float pos = pagePos(shown);
        boolean sliding = Math.abs(pos - shown) > 0.002f;
        int top = edit.on ? pages() : pages() - 1;
        for (int p = sliding ? (int) Math.floor(pos) : shown; p <= (sliding ? (int) Math.floor(pos) + 1 : shown); p++) {
            if (p < lowest || p > top) continue;
            float dx = sliding ? (p - pos) * model.screenW() : 0;
            if (p < 0) {
                Widgets.drawPage(g, mx, my, -inset(), model.screenW(), live && !sliding, dx);
                continue;
            }
            if (sliding) Draw.clip(g, -inset(), 0, -inset() + model.screenW(), H);
            pose.pushMatrix();
            pose.translate(dx, 0);
            for (int i = 0; i < grid.size(); i++) {
                if (cells.get(i)[0] != p || edit.holds(i)) continue;
                float[] r = placeRect(cells.get(i), dock);
                App ap = grid.get(i);
                boolean hover = live && !sliding && !edit.on && Draw.inside(mx, my, r[0], r[1], r[2], r[3]);
                if (edit.on) { // they sway while they can be moved
                    double t = System.currentTimeMillis() / 90.0 + i * 1.9;
                    r = new float[]{r[0] + (float) Math.sin(t) * 0.7f, r[1] + (float) Math.cos(t) * 0.7f, r[2], r[3]};
                }
                drawPlace(g, ap, r, hover, dock);
                if (edit.on) edit.badge(g, ap, r);
            }
            pose.popMatrix();
            if (sliding) g.disableScissor();
        }
        int count = pages() - lowest;
        if (count > 1) {
            for (int p = lowest; p < pages(); p++) {
                float dx = COL / 2f - dock * DOCK_W / 2f + (p - lowest - (count - 1) / 2f) * 9;
                int color = p == shown ? 0xFFFFFFFF : 0x77FFFFFF;
                if (p < 0) Draw.roundRect(g, dx - 2.5f, DOCK_Y - 10.5f, 5, 5, 1.2f, color); // the widgets' mark
                else Draw.circle(g, dx, DOCK_Y - 8, 2.5f, color);
            }
        }

        List<App> docked = Apps.dock();
        if (dock != 0) {
            float[] first = dockRect(0, dock), last = dockRect(docked.size() - 1, dock);
            Draw.roundRect(g, first[0] - 6, first[1] - 8, ICON + 12, last[1] + ICON - first[1] + 16, 20, 0x40FFFFFF);
        } else if (!model.android()) {
            Draw.roundRect(g, 5 - inset(), DOCK_Y, model.screenW() - 10, DOCK_H, 25, 0x59FFFFFF);
        }
        for (int i = 0; i < docked.size(); i++) {
            float[] r = dockRect(i, dock);
            boolean hover = live && Draw.inside(mx, my, r[0], r[1], r[2], r[3]);
            icon(g, docked.get(i), r[0], r[1], hover ? 0xFFDDDDDD : 0xFFFFFFFF);
            badge(g, docked.get(i), r);
        }
        if (edit.on) edit.drawHeld(g);
        Draw.k = k;
        pose.popMatrix();
        if (cut) g.disableScissor();
    }

    /** One place of the home screen: a widget, or an icon with its badge and name. */
    void drawPlace(GuiGraphicsExtractor g, App ap, float[] r, boolean hover, int dock) {
        if (ap instanceof HomeWidget widget) {
            Widgets.draw(g, -1, -1, new Widgets.Card[]{new Widgets.Card(widget.app(), r)}, false);
            if (hover) Draw.roundRect(g, r[0], r[1], r[2], r[3], 14, 0x18FFFFFF);
            return;
        }
        int tint = hover ? 0xFFDDDDDD : 0xFFFFFFFF;
        if (!ap.drawIcon(g, r[0], r[1], ICON, tint)) icon(g, ap, r[0], r[1], tint);
        badge(g, ap, r);
        // A name a little too wide for its cell is drawn a little smaller, not cut.
        String label = ap.label();
        float wide = cellWidth(dock) - 1, size = Math.max(0.8f, Draw.shrink(label, 1, wide));
        Draw.centered(g, Draw.fit(label, wide / size), r[0] + ICON / 2f, r[1] + ICON + 4, size, 0xFFFFFFFF);
    }

    /** A folder: a pane of glass that grows out of its icon over the home screen. */
    private void drawFolder(GuiGraphicsExtractor g, FolderApp folder, Identifier wall, double mx, double my, float a, int dock) {
        float[] p = folder.pane();
        Draw.rect(g, -inset(), 0, model.screenW(), H, Draw.withAlpha(0x000000, 0.55f * a));
        float x = Anim.lerp(appFrom[0], p[0], a), y = Anim.lerp(appFrom[1], p[1], a);
        float w = Anim.lerp(appFrom[2], p[2], a), h = Anim.lerp(appFrom[3], p[3], a);
        float radius = Anim.lerp(appFrom[2] * 0.24f, p[4], a);
        for (int i = 3; i >= 1; i--) { // its soft shadow
            Draw.roundRect(g, x - i * 1.5f, y - i * 1.5f + 4, w + i * 3, h + i * 3, radius + i * 1.5f, 0x12000000);
        }
        Identifier glass = glass(folder, wall, p, dock);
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
    private Identifier glass(FolderApp folder, Identifier wall, float[] p, int dock) {
        List<Glass.Piece> pieces = new java.util.ArrayList<>();
        List<App> grid = Apps.grid();
        StringBuilder key = new StringBuilder().append(wall).append(' ').append(folder.id).append(' ').append(p[3]).append(model.android());
        List<int[]> cells = Home.cells();
        for (int i = 0; i < grid.size(); i++) {
            if (cells.get(i)[0] == shownPage()) piece(pieces, key, grid.get(i), placeRect(cells.get(i), dock));
        }
        List<App> docked = Apps.dock();
        for (int i = 0; i < docked.size(); i++) piece(pieces, key, docked.get(i), dockRect(i, dock));
        key.append(' ').append(dock).append(' ').append(model.screenW());
        return Glass.pane(key.toString(), wall, pieces, p[0], p[1], p[2], p[3], p[4]);
    }

    private static void piece(List<Glass.Piece> pieces, StringBuilder key, App ap, float[] r) {
        key.append(' ').append(ap.id);
        if (ap instanceof HomeWidget) { // squares of glass where the card lies
            key.append(' ').append(r[0]).append(',').append(r[1]).append(',').append(r[2]);
            for (float x = r[0]; x < r[0] + r[2]; x += r[3]) pieces.add(new Glass.Piece(null, Math.min(x, r[0] + r[2] - r[3]), r[1], r[3]));
        } else if (ap instanceof FolderApp f) {
            for (App inside : f.apps()) key.append(' ').append(inside.id);
            pieces.add(new Glass.Piece(null, r[0], r[1], ICON));
            float cell = ICON * (INSTANCE.model.android() ? 0.23f : 0.27f), gap = ICON * 0.045f, edge = (ICON - 3 * cell - 2 * gap) / 2;
            for (int i = 0; i < Math.min(9, f.apps().size()); i++) {
                pieces.add(new Glass.Piece(f.apps().get(i).icon(), r[0] + edge + i % 3 * (cell + gap), r[1] + edge + i / 3 * (cell + gap), cell));
            }
        } else {
            pieces.add(new Glass.Piece(ap.icon(), r[0], r[1], ICON));
        }
    }

    private void drawApp(GuiGraphicsExtractor g, double mx, double my, float a) {
        float left = appX();
        float x = Anim.lerp(appFrom[0], left, a), y = Anim.lerp(appFrom[1], 0, a);
        float w = Anim.lerp(appFrom[2], W, a), h = Anim.lerp(appFrom[3], H, a);
        Draw.night = nightly(app);
        int paper = Draw.paper(app.background());
        // A fully open app gets its background as a texture: the corners are masked by the display anyway.
        if (a >= 1) Draw.image(g, WHITE, left, 0, W, H, 4, 4, paper);
        else Draw.roundRect(g, x, y, w, h, Anim.lerp(10, model.screenR, a), paper);
        if (a < 0.35f) {
            float side = Math.min(w, h);
            int fading = Draw.withAlpha(0xFFFFFF, 1 - a / 0.35f);
            if (!guard(app, "icon", () -> app.drawIcon(g, x + (w - side) / 2, y + (h - side) / 2, side, fading), false)) {
                Draw.image(g, app.icon(), x + (w - side) / 2, y + (h - side) / 2, side, side, app.iconSize(), app.iconSize(), fading);
            }
            Draw.night = false;
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        float s = w / W;
        pose.translate(x, y);
        pose.scale(s, h / H);
        float k = Draw.k;
        Draw.k = k * s;
        Draw.clip(g, 0, 0, W, H);
        try {
            if (crash == null) app.render(g, a >= 1 ? mx - left : -1, a >= 1 ? my : -1);
        } catch (RuntimeException | LinkageError | StackOverflowError e) {
            failed(app, "render", e);
        } finally {
            Draw.night = false;
            g.disableScissor();
            Draw.k = k;
            pose.popMatrix();
        }
    }

    private static void badge(GuiGraphicsExtractor g, App ap, float[] r) {
        int n = ap.badge();
        if (n > 0) MessagesApp.badge(g, r[0] + ICON + 5, r[1] + 3, n);
    }

    private float cellWidth(int dock) {
        return (model.screenW() - (dock == 0 ? 0 : DOCK_W)) / (float) COLS;
    }

    /** Where a place of the home screen is drawn: {page, column, row, columns} into x, y, width, height. */
    float[] placeRect(int[] cell, int dock) {
        float width = cellWidth(dock), left = -inset() + (dock < 0 ? DOCK_W : 0);
        float x = left + cell[1] * width, y = GRID_TOP + cell[2] * ROW;
        return cell[3] == 1 ? new float[]{x + (width - ICON) / 2f, y, ICON, ICON}
                : new float[]{x + 4, y - 3, cell[3] * width - 8, 60};
    }

    /** Where something dropped at a point of the display lands on the home screen: page, column, row. */
    public int[] homeSquare(double mx, double my) {
        int[] square = squareAt(mx, my, 1, dockSide());
        return new int[]{Math.max(0, shownPage()), square[0], square[1]};
    }

    /** The square of the home page under a point of the display: column and row, for something {@code span} wide. */
    int[] squareAt(double mx, double my, int span, int dock) {
        float width = cellWidth(dock), left = -inset() + (dock < 0 ? DOCK_W : 0);
        int column = (int) Math.round((mx - left) / width - span / 2.0), row = (int) Math.floor((my - GRID_TOP + 10) / ROW);
        return new int[]{Math.max(0, Math.min(COLS - span, column)), Math.max(0, Math.min(Home.ROWS - 1, row))};
    }

    private float[] dockRect(int i, int dock) {
        int in = inset();
        if (dock != 0) { // one under another, by the outer edge
            float step = ICON + 12, top = (H - Apps.dock().size() * step + 12) / 2;
            return new float[]{dock > 0 ? COL + in - ICON - 12 : -in + 12, top + i * step, ICON, ICON};
        }
        float gap = (model.screenW() - 10 - 4 * ICON) / 5f;
        return new float[]{5 - in + gap + i * (ICON + gap), DOCK_Y + (DOCK_H - ICON) / 2f, ICON, ICON};
    }

    // ---- input, in display units (from PhoneInputScreen) ----

    /** The right button on the display: the open app may take it (a small menu on a list). True when it did. */
    boolean mouseSecondary(double mx, double my) {
        sizeApps(app, wide());
        if (Battery.dead() || Fx.underWater() || Boot.covers() || shut() || locked() || switching() || shade.open() || sideways()
                || !appAnim.done()) return false;
        App open = app();
        return open != null && !open.overlay() && guard(open, "click", () -> open.secondary(mx - appX(), my), false);
    }

    void mouseDown(double mx, double my) {
        sizeApps(app, wide());
        pulling = homePress = false;
        if (Battery.dead()) {
            if (Battery.tapFlat(mx, my)) dropPointer();
            return;
        }
        if (Fx.underWater()) return;
        if (shut()) {
            cover.press(mx, my);
            return;
        }
        // The power button on the right side of the body: a press locks, held it switches the phone off.
        if (!sideways() && mx > COL + inset() + model.side - 4 && my > model.bodyH() * 0.25f - model.top && my < model.bodyH() * 0.4f - model.top) {
            dropPointer();
            if (Boot.off()) {
                Boot.powerOn();
                return;
            }
            powerHeldAt = System.currentTimeMillis();
            toggleLock();
            return;
        }
        if (Boot.covers()) { // nothing answers but the button, and the first launch
            if (Hello.active() && !Boot.off()) Hello.click(mx, my);
            return;
        }
        if (asleep) { // the first touch only lights the screen
            wake();
            return;
        }
        if (!sideways()) { // a wet screen: the card's button, and then the cloth
            if (Wet.tap(mx, my)) {
                click();
                return;
            }
            if (Wet.wiping()) {
                Wet.wipeFrom(mx, my);
                return;
            }
        }
        dragging = true;
        dragStartX = dragX = mx;
        dragStartY = dragY = my;
        dragFromBottom = my > H - 22;
        dragStartMs = dragMovedMs = System.currentTimeMillis();
        pressedIcon = null;
        if (sideways()) { // the whole display is the app's
            dragFromBottom = false;
            App sideApp = app();
            guard(sideApp, "click", () -> sideApp.click(mx, my));
            return;
        }
        if (dev.vlads.uphone.apps.CallOverlay.click(this, mx - chromeX(), my)) {
            dragging = false;
            return;
        }
        if (shade.open()) {
            if (!dragFromBottom) shade.press(mx - chromeX(), my);
            return;
        }
        if (my < STATUS && !locked() && !switching()) {
            pulling = true;
            pullX = mx - chromeX();
            return;
        }
        if (switching()) {
            swStart = swScroll;
            swCard = cardAt(mx - chromeX(), my);
            dragCard = swCard;
            return;
        }
        double nx = mx - chromeX(); // across the banner
        boolean onBanner = nx >= -model.side && nx <= COL + model.side && my >= 32 && my < 72;
        App sender = Banner.app();
        if (onBanner && (Banner.chatId() != null || sender != null && sender != app())) {
            bannerHold = true; // decided on release: a tap opens it, a swipe sends it away
            return;
        }
        lockHold = 0;
        if (locked() && !shut()) {
            float[][] b = lockButtons(screenX(), screenSpan());
            for (int i = 0; i < b.length; i++) if (Math.hypot(mx - b[i][0], my - b[i][1]) < 20) lockHold = i + 1;
        }
        if (locked() || dragFromBottom || !appAnim.done()) return; // decided on release
        App open = app();
        if (open != null) {
            guard(open, "click", () -> open.click(mx - appX(), my));
            return;
        }
        homePress = true;
        if (edit.on) {
            edit.press(mx, my);
            return;
        }
        int dock = wide() ? 1 : 0;
        if (wide()) { // the widgets stand on the left half
            float[] r = widgetRect();
            if (Draw.inside(mx, my, r[0], r[1], r[2], r[3])) {
                pressedIcon = Apps.PHOTOS;
                pressedRect = r;
                return;
            }
        }
        int shown = Math.max(firstPage(), page);
        Widgets.Card card = wide() ? Widgets.at(mx, my, smallWidgets())
                : shown < 0 ? Widgets.at(mx, my, -inset(), model.screenW()) : null;
        if (card != null) {
            pressedIcon = card.app();
            pressedRect = card.r();
            return;
        }
        List<App> grid = Apps.grid();
        List<int[]> cells = Home.cells();
        for (int i = 0; i < grid.size(); i++) {
            if (cells.get(i)[0] != shown) continue;
            float[] r = placeRect(cells.get(i), dock);
            boolean icon = cells.get(i)[3] == 1;
            if (Draw.inside(mx, my, r[0], r[1], r[2], r[3] + (icon ? 14 : 0))) {
                pressedIcon = grid.get(i) instanceof HomeWidget widget ? widget.app() : grid.get(i);
                pressedRect = r;
                return;
            }
        }
        List<App> docked = Apps.dock();
        for (int i = 0; i < docked.size(); i++) {
            float[] r = dockRect(i, dock);
            if (Draw.inside(mx, my, r[0], r[1], r[2], r[3])) {
                pressedIcon = docked.get(i);
                pressedRect = r;
                return;
            }
        }
    }

    /** A tap on the notification card: the chat or the app it came from opens. */
    private void openBanner() {
        String id = Banner.chatId();
        App sender = Banner.app();
        if (id != null) {
            Banner.dismiss();
            Messenger.openRequest = id;
            if (locked()) lock.set(0);
            openApp(Apps.MESSAGES, new float[]{8 + chromeX(), 32, COL - 16, 40});
        } else if (sender != null && sender != app()) {
            Banner.dismiss();
            if (locked()) lock.set(0);
            openApp(sender, new float[]{8 + chromeX(), 32, COL - 16, 40});
        }
    }

    void mouseDrag(double mx, double my) {
        cover.drag(mx, my);
        if (Wet.wiping() && !dragging) { // a finger over a wet screen wipes it, and the app does not feel it
            Wet.wipeTo(mx, my);
            return;
        }
        if (dragging) {
            sizeApps(app, wide());
            if (Math.hypot(mx - dragX, my - dragY) > 1.5) dragMovedMs = System.currentTimeMillis();
            dragX = mx;
            dragY = my;
            if (bannerHold) {
                Banner.slide((float) (mx - dragStartX), (float) (my - dragStartY));
                return;
            }
            if (edit.on) edit.drag(mx, my);
            if (shade.open()) { // the app under it is not dragged along
                shade.drag(mx - chromeX(), my);
                return;
            }
            if (pulling) {
                if (my - dragStartY > 18) {
                    shade.open(true, pullX > COL / 2.0);
                    pulling = false;
                    dragging = false;
                }
                return;
            }
            App open = app();
            if (open != null && !switching() && !locked() && !dragFromBottom) guard(open, "drag", () -> open.drag(mx - appX(), my));
            if (switching() && !dragFromBottom && Math.abs(mx - dragStartX) > Math.abs(my - dragStartY) && Math.abs(mx - dragStartX) > 6) {
                dragCard = -1;
                swScroll = swTarget = Math.max(-0.3f, Math.min(recents.size() - 0.7f, swStart + (float) (mx - dragStartX) / cardSpacing()));
            }
        }
    }

    void mouseUp() {
        powerHeldAt = 0;
        if (cover.release() || !dragging) return;
        dragging = false;
        sizeApps(app, wide());
        double up = dragStartY - dragY, side = dragX - dragStartX;
        if (bannerHold) {
            bannerHold = false;
            Banner.slide(0, 0);
            if (Banner.swiped(side, -up)) Banner.dismiss();
            else if (Math.hypot(side, up) < 8) openBanner();
            return;
        }
        if (pulling) { // a tap on the island or the chip opens what it shows
            pulling = false;
            if (islandRect != null && Math.hypot(side, up) < 6
                    && Draw.inside(dragX, dragY, islandRect[0] - 2, 0, islandRect[2] + 4, STATUS)) {
                openApp(islandApp, islandRect);
            }
            return;
        }
        if (shade.open()) {
            if (dragFromBottom && (up > 20 || Math.abs(up) < 4)) shade.open(false);
            else if (!dragFromBottom) shade.release(dragX - chromeX(), dragY);
            return;
        }
        if (switching()) {
            switcherUp(up, side);
            return;
        }
        App open = app();
        // A long swipe down on the home screen opens the search too.
        if (open == null && homePress && !edit.on && !shut() && !locked() && !dragFromBottom && up < -70 && Math.abs(side) < 40
                && dragStartY > STATUS + 8 && isOut() && !Boot.covers() && !Battery.dead()) {
            homePress = false;
            pressedIcon = null;
            openApp(Apps.SEARCH, null);
            return;
        }
        if (open != null && !locked() && !dragFromBottom) guard(open, "release", () -> open.release(dragX - appX(), dragY));
        long now = System.currentTimeMillis(), held = now - dragStartMs;
        // An up-swipe from the bottom edge: a quick one goes home (or opens the search on the home screen), one that
        // rests a moment before it lets go, or is slow, opens the switcher.
        boolean hold = now - dragMovedMs > SWITCHER_REST_MS || held > SWITCHER_SLOW_MS;
        if (edit.on && !locked() && open == null) {
            if (dragFromBottom && (up > 20 || Math.abs(up) < 4)) edit.stop(); // home
            else if (!dragFromBottom) edit.release(dragX, dragY);
            return;
        }
        if (locked()) {
            boolean onButton = lockHold > 0; // a short tap on the torch or the camera does nothing
            lockHold = 0;
            if (up > 30 || Math.abs(up) < 4 && !onButton) unlock();
        } else if (model.android() && dragFromBottom && Math.abs(up) < 4 && Math.abs(side) < 6) {
            navTap(dragX);
        } else if (open == null && dragFromBottom && up > 40 && !hold && !shut() && isOut() && !Boot.covers() && !Battery.dead()) {
            openApp(Apps.SEARCH, null);
        } else if (dragFromBottom && up > 80 && up < 340 && hold) {
            openSwitcher();
        } else if (dragFromBottom && (up > 20 || Math.abs(up) < 4) && app() != null) {
            toHome();
        } else if (app() == null && pressedIcon != null && Math.hypot(side, up) < 6) {
            openApp(pressedIcon, pressedRect);
        } else if (app() == null && Math.abs(side) > 40 && Math.abs(side) > Math.abs(up)) {
            turnPage(side < 0 ? 1 : -1);
        }
    }

    private int dragCard = -1;

    private void switcherUp(double up, double side) {
        int card = swCard, drag = dragCard;
        swCard = dragCard = -1;
        if (dragFromBottom && (up > 20 || model.android())) { // any of the buttons leaves it
            sw.go(0);
        } else if (Math.abs(up) < 6 && Math.abs(side) < 6) {
            if (card >= 0 && card < recents.size()) {
                float[] r = cardRect(card, swScroll);
                App target = recents.get(card);
                sw.go(0);
                openApp(target, new float[]{r[0] + chromeX(), r[1], r[2], r[3]});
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
        sizeApps(app, wide());
        if (Battery.dead() || dark() || Boot.covers()) return;
        if (switching()) {
            swTarget = Math.max(0, Math.min(recents.size() - 1, Math.round(swTarget) - (int) Math.signum(amount)));
            return;
        }
        if (shut()) cover.scroll(amount);
        if (locked()) return;
        if (shade.open()) {
            shade.scroll(amount);
            return;
        }
        if (my < STATUS && amount < 0 && !sideways()) { // on its side the shade would lie unseen under the app
            dropPointer();
            shade.open(true, mx - chromeX() > COL / 2.0); // left half: notifications, right: control centre
            return;
        }
        App open = app();
        if (open != null) guard(open, "scroll", () -> open.scroll(mx - appX(), my, amount), false);
        else if (wide() || page >= 0 || firstPage() >= 0 || !Widgets.scroll(amount, model.screenW())) {
            turnPage(-(int) Math.signum(amount));
        }
    }

    /** True when the phone used the key (a focused text field, for example). */
    boolean key(KeyEvent event) {
        sizeApps(app, wide());
        if (Battery.dead() || Fx.underWater() || Boot.covers()) return false;
        if (locked()) {
            if (event.key() != InputConstants.KEY_RETURN && event.key() != InputConstants.KEY_UP) return false;
            unlock();
            return true;
        }
        App open = app();
        return open != null && guard(open, "key", () -> open.key(event), false);
    }

    boolean chr(CharacterEvent event) {
        sizeApps(app, wide());
        App open = app();
        return !locked() && open != null && guard(open, "key", () -> open.chr(event), false);
    }

    /** True while an app wants every key (typing). */
    boolean typing() {
        App open = app();
        return !locked() && open != null && open.typing();
    }

    // ---- helpers ----

    public static String clock() {
        // Asked several times a frame, and it changes once a minute.
        long minute = System.currentTimeMillis() / 60_000;
        boolean h24 = PhoneConfig.get().clock24h;
        if (minute != clockMinute || h24 != clock24h) {
            clockMinute = minute;
            clock24h = h24;
            clockText = timeFormat().format(LocalDateTime.now());
        }
        return clockText;
    }

    private static long clockMinute = -1;
    private static boolean clock24h;
    private static String clockText;
    private static final DateTimeFormatter TIME_24 = DateTimeFormatter.ofPattern("H:mm"), TIME_12 = DateTimeFormatter.ofPattern("h:mm");

    /** Hours and minutes as the clock in Settings has them. */
    public static DateTimeFormatter timeFormat() {
        return PhoneConfig.get().clock24h ? TIME_24 : TIME_12;
    }

    /** Today's date in that pattern and the game's language, with a capital first letter; made once a minute. */
    static String today(String pattern) {
        long minute = System.currentTimeMillis() / 60_000;
        String language = Minecraft.getInstance().getLanguageManager().getSelected();
        if (minute != todayMinute || !language.equals(todayLanguage)) {
            TODAY.clear();
            todayMinute = minute;
            todayLanguage = language;
        }
        String date = TODAY.get(pattern);
        if (date == null) {
            date = DateTimeFormatter.ofPattern(pattern, locale()).format(LocalDateTime.now());
            date = Character.toUpperCase(date.charAt(0)) + date.substring(1);
            TODAY.put(pattern, date);
        }
        return date;
    }

    private static final Map<String, String> TODAY = new HashMap<>();
    private static long todayMinute = -1;
    private static String todayLanguage;

    public static Locale locale() {
        String code = Minecraft.getInstance().getLanguageManager().getSelected();
        return Locale.forLanguageTag(code.replace('_', '-'));
    }
}
