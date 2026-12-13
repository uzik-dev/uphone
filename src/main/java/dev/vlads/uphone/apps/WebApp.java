package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.FormattedText;

/**
 * The browser: USurf on a UPhone (the address at the bottom), Goozle on the Android phones (the address at the top).
 * The page itself is {@link BrowserApp}'s; the start page and the bars are drawn here.
 * <p>
 * The browser behind it has web security off and one cache for everything, so nothing is stored here and the start
 * page warns against signing in.
 */
public class WebApp extends BrowserApp {
    /** A longer address is not put into the field: it would be cut there and then opened cut. */
    private static final int LONGEST = 500;
    private static final float TOOLBAR = 30, BOTTOM_BARS = 78, STRIP = 22;
    private static final int WHITE = 0xFFFFFFFF, IOS_BAR = 0xFFF9F9F9, OFF = 0xFFB6B6BC;
    private static final int[] MARK = {0xFF6750A4, 0xFF00668A, 0xFF386A20, 0xFF9C4234};
    private static final String[] SITES = {"search", "wiki", "craft", "map"};
    private static final String[] URLS = {"https://duckduckgo.com", "https://www.wikipedia.org", "https://minecraft.wiki",
            "https://www.openstreetmap.org"};

    private final TextField address = new TextField(LONGEST);

    public WebApp() {
        super("browser", null);
    }

    private static boolean android() {
        return Style.android();
    }

    @Override
    public String title() {
        return Phone.INSTANCE.model().android() ? "Goozle" : "USurf";
    }

    @Override
    public String label() {
        return title();
    }

    @Override
    public boolean dark() {
        return false;
    }

    @Override
    public int background() {
        return Phone.INSTANCE.model().android() ? WHITE : IOS_BAR;
    }

    @Override
    float viewTop() {
        return android() ? Phone.STATUS + TOOLBAR : Phone.STATUS;
    }

    @Override
    float viewBottom() {
        return Phone.H - (android() ? STRIP : BOTTOM_BARS);
    }

    /** Nothing open and nothing asked for: the app's own first page. */
    private boolean onStart() {
        return page == null && lastUrl == null;
    }

    /** Rinku is there and has not failed: there is something to open sites with. */
    private boolean usable() {
        return RINKU && !broken;
    }

    // ---- going places ----

    private void go(String url) {
        address.focus(false);
        if (url == null || !RINKU || broken) return;
        lastUrl = url; // without a page yet, it is opened as soon as the browser is ready
        if (page != null) safely(() -> page.load(url));
    }

    private void toStart() {
        address.focus(false);
        safely(this::close);
        lastUrl = null;
    }

    private String current() {
        String url = null;
        if (page != null) {
            try {
                url = page.url();
            } catch (RuntimeException | LinkageError e) {
                url = null; // the next tick finds out what is wrong
            }
        }
        return url != null ? url : lastUrl;
    }

    private void edit() {
        if (address.focused()) return; // a press inside the box is the box's own: it moves the caret
        String url = current();
        setKeyboard(false);
        address.set(url != null && url.length() <= LONGEST ? url : "");
        address.focus(true);
        address.selectAll();
    }

    @Override
    public void backgroundTick() {
        super.backgroundTick();
        if (page == null) return;
        safely(() -> {
            if (page.atBlank()) toStart(); // went back past the first site
        });
    }

    // ---- drawing ----

    @Override
    int ink() {
        return Style.text();
    }

    @Override
    String needRinku() {
        return "uphone.web.need_rinku";
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (!onStart()) {
            super.render(g, mx, my);
            if (password) warnStrip(g);
            return;
        }
        Draw.rect(g, 0, 0, Phone.W, usable() || android() ? viewBottom() : Phone.H, android() ? WHITE : Style.page());
        if (android()) Draw.rect(g, 0, viewBottom(), Phone.W, STRIP, WHITE);
        else if (usable()) drawBar(g, mx, my);
        if (android()) wordmark(g, 92);
        else Style.title(g, tr("uphone.web.favorites"), Style.text());
        if (!usable()) { // nothing to type into: only why
            message(g, tr(RINKU ? "uphone.browser.failed" : needRinku()), 170, Style.text());
            return;
        }
        if (android()) drawField(g);
        shortcuts(g);
        warning(g, android() ? 250 : 140);
    }

    private static void wordmark(GuiGraphicsExtractor g, float y) {
        String name = "Goozle";
        float x = (Phone.W - Draw.font().width(name) * 3) / 2f;
        for (int i = 0; i < name.length(); i++) {
            String letter = name.substring(i, i + 1);
            Draw.text(g, letter, x, y, 3, MARK[i % MARK.length]);
            x += Draw.font().width(letter) * 3;
        }
    }

    private static float shortcutY() {
        return android() ? 180 : 64;
    }

    private static float cell() {
        return Math.min(Phone.W, 240) / (float) SITES.length;
    }

    private static float cellX(int i) {
        return (Phone.W - cell() * SITES.length) / 2 + i * cell();
    }

    private void shortcuts(GuiGraphicsExtractor g) {
        float y = shortcutY();
        for (int i = 0; i < SITES.length; i++) {
            float cx = cellX(i) + cell() / 2;
            String name = tr("uphone.web.site." + SITES[i]);
            int color = MARK[i % MARK.length];
            if (android()) Draw.circle(g, cx, y + 16, 15, Draw.mix(color, WHITE, 0.82f));
            else Draw.roundRect(g, cx - 16, y, 32, 32, 8, color);
            Draw.centered(g, name.substring(0, name.offsetByCodePoints(0, 1)), cx, y + 12, android() ? color : WHITE);
            Draw.centered(g, Draw.fit(name, cell() - 2), cx, y + 38, Style.text());
        }
    }

    private static void warning(GuiGraphicsExtractor g, float y) {
        String text = tr("uphone.web.warning");
        int lines = Draw.font().split(FormattedText.of(text), Phone.W - 32).size();
        Style.card(g, 10, y, Phone.W - 20, 30 + lines * 11);
        Draw.centered(g, tr("uphone.web.warning.title"), Phone.W / 2f, y + 8, Style.danger());
        message(g, text, y + 22, Style.text());
    }

    /** Over the foot of the page while a password field of it is in use. */
    private static void warnStrip(GuiGraphicsExtractor g) {
        float y = Phone.H - (android() ? STRIP : BOTTOM_BARS) - 28;
        Draw.rect(g, 0, y, Phone.W, 28, Style.danger());
        message(g, tr("uphone.web.password"), y + 4, WHITE);
    }

    /** The address field's box: x, y, width, height. */
    private float[] field() {
        if (!android()) return new float[]{12, viewBottom() + 5, Phone.W - 24, 24};
        if (onStart()) return new float[]{14, 134, Phone.W - 28, 28};
        return new float[]{46, Phone.STATUS + 4, Phone.W - 74, 22};
    }

    private void drawField(GuiGraphicsExtractor g) {
        float[] f = field();
        float x = f[0], y = f[1], w = f[2], h = f[3], textY = y + (h - 8) / 2;
        Draw.roundRect(g, x, y, w, h, android() ? h / 2 : 9, android() ? Style.tint() : 0xFFE5E5EA);
        boolean reload = !onStart() && !address.focused();
        if (reload) reloadIcon(g, x + w - 12, y + h / 2, page == null ? OFF : Style.faint(),
                android() ? Style.tint() : 0xFFE5E5EA);
        if (address.focused()) {
            address.render(g, x + 10, textY, w - 20, Style.text(), Style.faint());
            return;
        }
        String url = current();
        if (url == null) {
            magnifier(g, x + 14, y + h / 2, Style.faint(), android() ? Style.tint() : 0xFFE5E5EA);
            Draw.text(g, Draw.fit(tr("uphone.web.search"), w - 32), x + 24, textY, Style.faint());
        } else {
            Draw.centered(g, Address.fitHost(Address.host(url), w - 44, Draw.font()::width), x + w / 2, textY, Style.text());
        }
    }

    private static void magnifier(GuiGraphicsExtractor g, float cx, float cy, int color, int behind) {
        Draw.circle(g, cx - 1, cy - 1, 4.5f, color);
        Draw.circle(g, cx - 1, cy - 1, 3, behind);
        for (int i = 0; i < 4; i++) Draw.rect(g, cx + 1.5f + i, cy + 1.5f + i, 1.6f, 1.6f, color);
    }

    @Override
    void drawBar(GuiGraphicsExtractor g, double mx, double my) {
        int back = !onStart() ? Style.accent() : OFF;
        int keys = page == null ? OFF : keyboard ? Style.accent() : Style.faint();
        if (android()) {
            float cy = Phone.STATUS + TOOLBAR / 2;
            Draw.rect(g, 0, 0, Phone.W, viewTop(), WHITE);
            Draw.rect(g, 0, viewTop() - 0.5f, Phone.W, 0.5f, Style.separator());
            Draw.rect(g, 0, viewBottom(), Phone.W, STRIP, WHITE);
            backIcon(g, 13, cy, back);
            homeIcon(g, 33, cy, Style.faint(), WHITE);
            keyboardIcon(g, Phone.W - 14, cy, keys, WHITE);
        } else {
            float top = viewBottom(), cy = top + 44, third = Phone.W / 3f;
            Draw.rect(g, 0, top, Phone.W, Phone.H - top, IOS_BAR);
            Draw.rect(g, 0, top, Phone.W, 0.5f, Style.separator());
            backIcon(g, third / 2, cy, back);
            keyboardIcon(g, third * 1.5f, cy, keys, IOS_BAR);
            homeIcon(g, third * 2.5f, cy, onStart() ? OFF : Style.accent(), IOS_BAR);
        }
        drawField(g);
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (turned() && page != null) return super.click(mx, my);
        boolean bars = android() ? my >= Phone.STATUS && my < viewTop() : my >= viewBottom();
        if (!RINKU || broken && onStart()) return bars;
        float[] f = field();
        if ((bars || onStart()) && Draw.inside(mx, my, f[0], f[1], f[2], f[3])) {
            if (!onStart() && !address.focused() && mx >= f[0] + f[2] - 24) {
                if (page != null) safely(() -> page.reload());
                phone.click();
            } else {
                edit();
            }
            return true;
        }
        address.focus(false);
        if (bars) {
            int button = android() ? mx < 23 ? 0 : mx < 46 ? 2 : mx >= Phone.W - 28 ? 1 : -1
                    : my >= viewBottom() + 32 && my < Phone.H - STRIP ? (int) (mx * 3 / Phone.W) : -1;
            if (button >= 0) press(button);
            return true;
        }
        if (onStart()) {
            for (int i = 0; i < SITES.length; i++) {
                if (Draw.inside(mx, my, cellX(i), shortcutY(), cell(), 48)) {
                    phone.click();
                    go(URLS[i]);
                    return true;
                }
            }
            return false;
        }
        return super.click(mx, my);
    }

    /** 0 = back, 1 = keyboard, 2 = the start page. */
    private void press(int button) {
        if (onStart()) return;
        if (button == 0) back();
        else if (button == 1) {
            if (page == null) return;
            setKeyboard(!keyboard);
        } else toStart();
        phone.click();
    }

    @Override
    public boolean typing() {
        return address.focused() || super.typing();
    }

    @Override
    boolean ownField() {
        return address.focused();
    }

    @Override
    public void unfocus() {
        address.focus(false);
        super.unfocus();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!address.focused()) return super.key(event);
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            go(Address.resolve(address.value()));
        } else {
            address.key(event);
        }
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return address.focused() ? address.chr(event) : super.chr(event);
    }

    @Override
    public boolean back() {
        if (address.focused()) {
            address.focus(false);
            return true;
        }
        if (super.back()) return true;
        if (onStart() || page != null) return false;
        toStart(); // still downloading, or it failed
        return true;
    }
}
