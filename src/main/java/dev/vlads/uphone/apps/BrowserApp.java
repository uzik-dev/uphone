package dev.vlads.uphone.apps;

import dev.vlads.uphone.audio.Levels;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneInputScreen;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

/**
 * A web site as an app (YouTube): the page under the status bar and a small bar with back, reload, keyboard
 * and the site's first page. The browser is the optional library mod Rinku; every call into it is in
 * {@link RinkuPage}, which is only touched when that mod is installed.
 * <p>
 * The mouse is a finger on the page: tap, drag to scroll, swipe. A video that goes full screen turns the phone on
 * its side, and it stays so when the phone is lowered, so it can be watched while playing. While the keyboard is on,
 * keys go to the page and the player stands still. It comes on by itself when a text field of the page takes the
 * focus.
 */
public class BrowserApp extends App {
    static final boolean RINKU = FabricLoader.getInstance().isModLoaded("rinku");
    private static final float BAR_Y = Phone.H - 50;
    /** The phone keeps the strip under this for its home gesture. */
    private static final float BAR_END = Phone.H - 22;
    private static final int BUTTONS = 4, BAR = 0xFF141416, ICON_COLOR = Ui.TINT;
    /** Ticks off screen after which the browser is closed. */
    private static final int CLOSE_AFTER = 20 * 60;

    private final String home;
    private boolean fullscreen, scrolling;
    private long pagedAt;
    RinkuPage page;
    String lastUrl;
    boolean broken;
    private int away;
    // The keyboard.
    boolean keyboard;
    private boolean fieldFocused, afterTap;
    /** The page's focus is in a password field. */
    boolean password;
    private int askIn, tapWait;
    // The finger on the page, in display units.
    private boolean pressed;
    private double pressX, pressY, fingerX, fingerY;

    public BrowserApp(String id, String home) {
        super(id);
        this.home = home;
    }

    /** Where the page's picture starts and ends on the upright phone; the rest is the app's own bars. */
    float viewTop() {
        return Phone.STATUS;
    }

    float viewBottom() {
        return BAR_Y;
    }

    private float viewHeight() {
        return viewBottom() - viewTop();
    }

    /** What to open when there is no page yet; null while there is nothing to open. */
    String start() {
        return lastUrl != null ? lastUrl : home;
    }

    /** True while something of the app's own has the keyboard, so the page must not take it. */
    boolean ownField() {
        return false;
    }

    @Override
    public boolean landscape() {
        return fullscreen && page != null;
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF000000;
    }

    @Override
    public boolean typing() {
        return keyboard && page != null;
    }

    @Override
    public void hidden() {
        unfocus();
        leaveFullscreen();
    }

    @Override
    public void unfocus() {
        pressed = false;
        setKeyboard(false);
    }

    private void leaveFullscreen() {
        if (!fullscreen) return;
        fullscreen = false;
        if (page != null) safely(() -> page.exitFullscreen());
    }

    /** Runs for the open app too: it also has to notice that it is no longer seen. */
    @Override
    public void backgroundTick() {
        if (!RINKU || broken) return;
        try {
            tickPage();
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    private void tickPage() {
        // Flight mode takes the pages off the network too.
        if (Minecraft.getInstance().player == null || dev.vlads.uphone.net.Link.down()) {
            close();
            return;
        }
        boolean seen = seen();
        if (page == null) {
            String url = start();
            if (url == null || !seen || !RinkuPage.ready()) return;
            int w = pageWidth();
            page = new RinkuPage(url, home, w, pageHeight(w), cssWidth());
        }
        if (seen) {
            away = 0;
        } else if (++away >= CLOSE_AFTER) {
            close();
            return;
        }
        page.show(seen);
        if (seen) {
            int w = pageWidth();
            page.resize(w, pageHeight(w), cssWidth());
            page.volume = volume();
            keyboardTick();
        }
        page.tick();
    }

    /** Out, unlocked, on this app, with no other screen over the phone. */
    private boolean seen() {
        if (phone == null || !phone.isOut() || !phone.shows(this) || phone.locked()) return false;
        Screen screen = Minecraft.getInstance().gui.screen();
        return screen == null || screen instanceof PhoneInputScreen || screen instanceof ChatScreen;
    }

    /** Full screen is shown on its side. The open Duo's screen is wide as it is: the page stays as it lies. */
    boolean turned() {
        return fullscreen && !Ui.broad();
    }

    /** About as many pixels as the raised phone's display has on this window. */
    private int pageWidth() {
        var window = Minecraft.getInstance().getWindow();
        float bodyH = phone.model().bodyH();
        int most = Ui.broad() ? 1600 : 800;
        if (!turned()) return Math.max(240, Math.min(most, Math.round(Phone.W * window.getHeight() * 0.8f / bodyH)));
        float perUnit = phone.sidewaysPixels(window.getWidth(), window.getHeight());
        return Math.max(480, Math.min(1280, Math.round(Phone.H * perUnit)));
    }

    private int pageHeight(int width) {
        return Math.round(turned() ? width * Phone.W / (float) Phone.H : width * viewHeight() / Phone.W);
    }

    /** The width in CSS pixels the site is told it has: a phone's, upright or on its side, or the open Duo's. */
    private float cssWidth() {
        return fullscreen || Ui.broad() ? 844 : 390;
    }

    private static float volume() {
        float own = Math.max(0, Math.min(100, PhoneConfig.get().webVolume)) / 100f;
        return own * Levels.phone();
    }

    private void keyboardTick() {
        boolean touching = phone.touching();
        if (!touching) { // only held: the video plays on, but there is no finger and no keyboard
            unfocus();
            tapWait = 0;
            afterTap = false;
        }
        if (Calls.ringing()) leaveFullscreen(); // the phone stands up for the call
        if (tapWait > 0) { // the page needs a moment to move the focus after a tap
            if (--tapWait == 0) {
                page.askFocus(true);
                afterTap = true;
            }
            return;
        }
        RinkuPage.State state = page.answer();
        if (state != null) {
            fullscreen = state.fullscreen();
            boolean field = state.textFocus();
            // Only a change or a tap decides, so that a keyboard closed by hand stays closed.
            if (touching && !ownField() && (afterTap || field != fieldFocused)) setKeyboard(field);
            fieldFocused = field;
            password = state.password();
            afterTap = false;
        }
        if (--askIn <= 0) {
            page.askFocus(false);
            askIn = 5;
        }
    }

    void setKeyboard(boolean on) {
        if (keyboard == on) return;
        keyboard = on;
        var input = Minecraft.getInstance().textInputManager();
        if (on) input.startTextInput(this);
        else input.stopTextInput(this);
    }

    void close() {
        if (page == null) return;
        unfocus();
        fieldFocused = afterTap = password = false;
        tapWait = 0;
        String url = page.url();
        if (url != null) lastUrl = url;
        page.close();
        page = null;
        away = 0;
        fullscreen = false;
    }

    private void fail(Throwable e) {
        UPhone.LOG.error("The browser of {} failed", id, e);
        broken = true;
        pressed = false;
        fullscreen = false;
        password = false;
        setKeyboard(false);
        RinkuPage old = page;
        page = null;
        if (old == null) return;
        try {
            old.close();
        } catch (RuntimeException | LinkageError again) {
            UPhone.LOG.warn("Could not close the browser of {}", id, again);
        }
    }

    /** A call into the browser from drawing or input: an incompatible Rinku must not take the game down. */
    void safely(Runnable call) {
        try {
            call.run();
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    // ---- drawing ----

    private Identifier picture() {
        try {
            return page == null ? null : page.texture();
        } catch (RuntimeException | LinkageError e) {
            fail(e);
            return null;
        }
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Identifier picture = picture();
        if (picture != null) {
            int w = pageWidth(), h = pageHeight(w);
            if (turned()) { // full screen, but the phone is not turned: keep the picture's shape
                float tall = Phone.W * Phone.W / (float) Phone.H;
                Draw.rect(g, 0, viewTop(), Phone.W, viewHeight(), 0xFF000000);
                Draw.image(g, picture, 0, viewTop() + (viewHeight() - tall) / 2, Phone.W, tall, w, h);
            } else {
                Draw.image(g, picture, 0, viewTop(), Phone.W, viewHeight(), w, h);
            }
        } else {
            safely(() -> drawState(g));
        }
        drawBar(g, mx, my);
    }

    @Override
    public void renderLandscape(GuiGraphicsExtractor g, double mx, double my, int w, int h) {
        Identifier picture = picture();
        if (picture != null) {
            int pw = pageWidth();
            Draw.image(g, picture, 0, 0, w, h, pw, pageHeight(pw));
        }
        if (!phone.touching()) return; // nothing to press it with, so nothing lies over the video
        Draw.circle(g, 17, 17, 11, 0x99000000);
        Draw.centered(g, "✕", 17, 13, 0xFFFFFFFF);
    }

    /** The colour of the messages shown while there is no page. */
    int ink() {
        return 0xFFFFFFFF;
    }

    String needRinku() {
        return "uphone.browser.need_rinku";
    }

    /** What is shown while there is no page. */
    void drawState(GuiGraphicsExtractor g) {
        if (dev.vlads.uphone.net.Link.down()) {
            message(g, tr(PhoneConfig.get().airplane ? "uphone.browser.airplane" : "uphone.status.no_signal"), 180, ink());
        } else if (!RINKU) {
            message(g, tr(needRinku()), 180, ink());
        } else if (broken || RinkuPage.failed()) {
            message(g, tr("uphone.browser.failed"), 180, ink());
        } else if (RinkuPage.ready()) {
            message(g, tr("uphone.browser.loading"), 190, Ui.SECONDARY);
        } else if (RinkuPage.downloading()) {
            float done = RinkuPage.progress();
            float y = message(g, tr("uphone.browser.downloading", Math.round(done * 100)), 160, ink()) + 8;
            Draw.roundRect(g, 24, y, Phone.W - 48, 5, 2.5f, 0xFF3A3A3C);
            Draw.roundRect(g, 24, y, (Phone.W - 48) * done, 5, 2.5f, Ui.BLUE);
            message(g, RinkuPage.task(), y + 16, Ui.SECONDARY);
        } else {
            message(g, tr("uphone.browser.starting"), 190, Ui.SECONDARY);
        }
    }

    /** Wrapped and centred text. Returns the y under it. */
    static float message(GuiGraphicsExtractor g, String text, float y, int color) {
        for (FormattedCharSequence line : Draw.font().split(FormattedText.of(text), Phone.W - 32)) {
            g.text(Draw.font(), line, (Phone.W - Draw.font().width(line)) / 2, Math.round(y), Draw.ink(color), false);
            y += 11;
        }
        return y;
    }

    void drawBar(GuiGraphicsExtractor g, double mx, double my) {
        Draw.rect(g, 0, BAR_Y, Phone.W, Phone.H - BAR_Y, BAR);
        for (int i = 0; i < BUTTONS; i++) {
            float x = i * Phone.W / (float) BUTTONS, cx = x + Phone.W / (BUTTONS * 2f), cy = (BAR_Y + BAR_END) / 2;
            boolean hover = page != null && Draw.inside(mx, my, x, BAR_Y, Phone.W / (float) BUTTONS, BAR_END - BAR_Y);
            if (hover) Draw.roundRect(g, cx - 17, cy - 11, 34, 22, 8, 0x22FFFFFF);
            int color = page == null ? 0xFF55555A : i == 2 && keyboard ? Ui.BLUE : ICON_COLOR;
            switch (i) {
                case 0 -> backIcon(g, cx, cy, color);
                case 1 -> reloadIcon(g, cx, cy, color, BAR);
                case 2 -> keyboardIcon(g, cx, cy, color, BAR);
                default -> homeIcon(g, cx, cy, color, BAR);
            }
        }
    }

    static void backIcon(GuiGraphicsExtractor g, float cx, float cy, int color) {
        for (int i = 0; i <= 6; i++) {
            Draw.rect(g, cx - 4 + i, cy - i - 0.8f, 1.8f, 1.8f, color);
            Draw.rect(g, cx - 4 + i, cy + i - 0.8f, 1.8f, 1.8f, color);
        }
    }

    static void reloadIcon(GuiGraphicsExtractor g, float cx, float cy, int color, int behind) {
        Draw.circle(g, cx, cy, 7, color);
        Draw.circle(g, cx, cy, 5.3f, behind);
        Draw.rect(g, cx + 2, cy - 7.5f, 6, 6, behind);
        for (int i = 0; i < 4; i++) Draw.rect(g, cx + 2 + i, cy - 6.5f + i, 1.2f, 7 - i * 2, color); // the arrow head
    }

    static void keyboardIcon(GuiGraphicsExtractor g, float cx, float cy, int color, int behind) {
        Draw.roundRect(g, cx - 10, cy - 7, 20, 14, 3, color);
        for (int i = 0; i < 5; i++) {
            Draw.rect(g, cx - 8 + i * 3.5f, cy - 4.5f, 2, 2, behind);
            Draw.rect(g, cx - 8 + i * 3.5f, cy - 1, 2, 2, behind);
        }
        Draw.rect(g, cx - 5, cy + 3, 10, 2, behind);
    }

    static void homeIcon(GuiGraphicsExtractor g, float cx, float cy, int color, int behind) {
        for (int i = 0; i < 8; i++) Draw.rect(g, cx - i - 1, cy - 8 + i, 2 * i + 2, 1.2f, color);
        Draw.rect(g, cx - 5.5f, cy, 11, 7, color);
        Draw.rect(g, cx - 2, cy + 2, 4, 5, behind);
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (page == null) return false;
        if (turned()) {
            if (mx < 32 && my < 32) {
                leaveFullscreen();
                return true;
            }
        } else if (my < viewTop()) {
            return false;
        } else if (my >= viewBottom()) {
            if (my < BAR_END) safely(() -> button((int) (mx * BUTTONS / Phone.W)));
            return true;
        }
        pressed = true;
        scrolling = false;
        pressX = fingerX = mx;
        pressY = fingerY = my;
        return true;
    }

    private void button(int i) {
        switch (i) {
            case 0 -> page.back();
            case 1 -> page.reload();
            case 2 -> setKeyboard(!keyboard);
            case 3 -> page.home();
            default -> {
                return;
            }
        }
        phone.click();
    }

    @Override
    public void drag(double mx, double my) {
        if (!pressed || page == null) return;
        if (!scrolling && Math.hypot(mx - pressX, my - pressY) < 6) return;
        scrolling = true;
        float down = pageY(fingerY) - pageY(my);
        fingerX = mx;
        fingerY = my;
        if (down != 0) safely(() -> page.scroll(pageX(pressX), pageY(pressY), down, 0));
    }

    @Override
    public void release(double mx, double my) {
        if (!pressed || page == null) return;
        pressed = false;
        if (!scrolling) {
            safely(() -> page.tap(pageX(mx), pageY(my)));
            tapWait = 4;
            return;
        }
        // A swipe long enough turns one whole page where pages snap.
        int pages = pressY - my > 25 ? 1 : my - pressY > 25 ? -1 : 0;
        if (pages != 0) safely(() -> page.scroll(pageX(pressX), pageY(pressY), 0, pages));
    }

    private int pageX(double mx) {
        int width = pageWidth(), across = turned() ? Phone.H : Phone.W;
        return (int) (Math.max(0, Math.min(across - 1, mx)) * width / across);
    }

    private int pageY(double my) {
        int height = pageHeight(pageWidth());
        double top = turned() ? 0 : viewTop(), tall = turned() ? Phone.W : viewHeight();
        return (int) (Math.max(0, Math.min(tall - 1, my - top)) * height / tall);
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (page == null || amount == 0 || !turned() && (my < viewTop() || my >= viewBottom())) return false;
        long now = System.currentTimeMillis();
        int pages = now - pagedAt < 500 ? 0 : amount < 0 ? 1 : -1;
        if (pages != 0) pagedAt = now;
        safely(() -> page.scroll(pageX(mx), pageY(my), (float) -amount * 60, pages));
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        safely(() -> page.key(event));
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (!typing() || !event.isAllowedChatCharacter()) return false;
        safely(() -> page.type(event.codepoint()));
        return true;
    }

    @Override
    public boolean back() {
        try {
            return page != null && page.back();
        } catch (RuntimeException | LinkageError e) {
            fail(e);
            return false;
        }
    }
}
