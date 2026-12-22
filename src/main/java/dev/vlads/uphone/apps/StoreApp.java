package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where apps and games come from: UStore on a UPhone, Goozle Play on the others. A download takes a few seconds and
 * goes on with the store closed; in flight mode it waits.
 */
public class StoreApp extends App {
    private static final float HEAD = 62, SEARCH_H = 26, LIST_Y = HEAD + SEARCH_H + 10, ROW = 46, TABS_Y = Phone.H - 52;
    private static final float BUTTON_W = 56, BUTTON_H = 20, HERO_Y = 62, GET_Y = 148, ABOUT_Y = 200, REMOVE_Y = 340;
    private static final String[] TABS = {"uphone.store.apps", "uphone.store.games", "uphone.store.mine"};

    /** Downloads under way: how much of each is here, 0 to 1. */
    private final Map<App, Float> loading = new LinkedHashMap<>();
    private final TextField search = new TextField(24);
    private int tab;
    private float scroll, fromScroll;
    private double pressX, pressY;
    private boolean pressed, dragged;
    /** The app whose page is open, or null for the list. */
    private App page;

    StoreApp() {
        super("store");
    }

    @Override
    public String title() {
        return Phone.INSTANCE.model().android() ? "Goozle Play" : "UStore";
    }

    @Override
    public String label() {
        return Phone.INSTANCE.model().android() ? "Play" : "UStore";
    }

    @Override
    public int background() {
        return Style.page();
    }

    /** Opens on that app's page: where a tap on something of an app that is not installed leads. */
    public void show(App app) {
        page = app;
        search.focus(false);
    }

    private static int size(App app) {
        int h = Math.abs(app.id.hashCode());
        return Apps.game(app) ? 18 + h % 70 : 6 + h % 40;
    }

    private static String about(App app) {
        String key = "uphone.about." + app.id;
        return net.minecraft.locale.Language.getInstance().has(key) ? I18n.get(key) : I18n.get("uphone.about.other");
    }

    /** What the list shows: the tab's apps, narrowed by the search. */
    private List<App> listed() {
        String wanted = search.value().strip().toLowerCase(Phone.locale());
        List<App> list = new ArrayList<>();
        for (App a : Apps.all()) {
            if (a == this) continue;
            if (a == Apps.LOOPS && !Relay.loops() && !Home.has(a)) continue; // only where the relay keeps loops
            boolean here = tab == 2 ? Home.has(a) && !Home.basic(a)
                    : !Home.basic(a) && Apps.game(a) == (tab == 1);
            if (!wanted.isEmpty()) here = !Home.basic(a) && a.title().toLowerCase(Phone.locale()).contains(wanted);
            if (here) list.add(a);
        }
        return list;
    }

    @Override
    public void backgroundTick() {
        if (loading.isEmpty() || dev.vlads.uphone.net.Link.down()) return;
        App next = loading.keySet().iterator().next(); // one at a time, as they came
        float got = loading.get(next) + 1f / (20 + size(next) * 0.7f);
        if (got < 1) {
            loading.put(next, got);
            return;
        }
        loading.remove(next);
        Home.install(next);
        if (Phone.INSTANCE.app() != this || !Phone.INSTANCE.isOut()) {
            Banner.notify(this, next.title(), tr("uphone.store.installed"));
        }
    }

    private void get(App app) {
        if (app == Apps.LOOPS && !Relay.loops()) return;
        if (!Home.has(app)) loading.putIfAbsent(app, 0f);
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        if (page != null) {
            drawPage(g, page);
            return;
        }
        Style.header(g, title());
        Style.field(g, 12, HEAD, w - 24, SEARCH_H);
        search.placeholder = tr("uphone.store.search");
        search.render(g, 24, HEAD + 9, w - 48, Style.text(), Style.faint());

        List<App> list = listed();
        float max = Math.max(0, list.size() * ROW - (TABS_Y - LIST_Y - 6));
        scroll = Math.max(0, Math.min(max, scroll));
        Draw.clip(g, 0, LIST_Y, w, TABS_Y);
        if (!list.isEmpty()) Style.card(g, 8, LIST_Y - scroll, w - 16, list.size() * ROW);
        for (int i = 0; i < list.size(); i++) {
            App a = list.get(i);
            float y = LIST_Y + i * ROW - scroll;
            if (y > TABS_Y || y + ROW < LIST_Y) continue;
            appIcon(g, a, 16, y + 6, 34);
            float room = w - 58 - BUTTON_W - 18;
            Draw.text(g, Draw.fit(Draw.font().width(a.title()) <= room ? a.title() : a.label(), room), 58, y + 11, Style.text());
            String mb = tr("uphone.store.mb", size(a));
            String sub = tr(Apps.game(a) ? "uphone.store.game" : "uphone.store.app") + " · " + mb;
            // Where the kind and the size do not fit beside the button, the size alone says more than a cut-off word.
            Draw.text(g, Draw.font().width(sub) <= room ? sub : Draw.fit(mb, room), 58, y + 26, Style.faint());
            button(g, a, w - 16 - BUTTON_W, y + (ROW - BUTTON_H) / 2, BUTTON_W);
        }
        if (list.isEmpty()) {
            Draw.centered(g, tr(tab == 2 && search.value().isEmpty() ? "uphone.store.none" : "uphone.store.nothing"),
                    w / 2f, LIST_Y + 40, Style.faint());
        }
        g.disableScissor();
        String[] names = new String[TABS.length];
        for (int i = 0; i < TABS.length; i++) names[i] = tr(TABS[i]);
        Style.tabs(g, TABS_Y, names, tab);
    }

    private void drawPage(GuiGraphicsExtractor g, App a) {
        int w = Phone.W;
        Draw.text(g, "< " + tr("uphone.store.back"), 12, Phone.STATUS + 12, Style.accent());
        appIcon(g, a, 16, HERO_Y, 64);
        Draw.text(g, a.title(), 90, HERO_Y + 8, Draw.shrink(a.title(), 1.5f, w - 102), Style.text());
        Draw.text(g, Draw.fit("UZIK", w - 102), 90, HERO_Y + 28, Style.accent());
        String sub = tr(Apps.game(a) ? "uphone.store.game" : "uphone.store.app") + " · " + tr("uphone.store.mb", size(a));
        Draw.text(g, Draw.fit(sub, w - 102), 90, HERO_Y + 44, Style.faint());
        button(g, a, 16, GET_Y, w - 32);

        Draw.text(g, tr("uphone.store.about"), 16, ABOUT_Y - 18, Style.text());
        float y = ABOUT_Y;
        for (String line : lines(about(a), w - 32)) {
            Draw.text(g, line, 16, y, Style.faint());
            y += 12;
        }
        if (Home.has(a) && !Home.basic(a)) {
            Style.button(g, 16, REMOVE_Y, w - 32, 26, tr("uphone.store.remove"), Style.danger(), false);
            Draw.centered(g, Draw.fit(tr("uphone.store.keeps"), w - 24), w / 2f, REMOVE_Y + 34, Style.faint());
        }
    }

    /** Words into lines no wider than asked. */
    private static List<String> lines(String text, float width) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!line.isEmpty() && Draw.font().width(line + " " + word) > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) line.append(' ');
            line.append(word);
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }

    private static void appIcon(GuiGraphicsExtractor g, App a, float x, float y, float size) {
        if (!a.drawIcon(g, x, y, size, 0xFFFFFFFF)) Draw.image(g, a.icon(), x, y, size, size, a.iconSize(), a.iconSize());
    }

    /** "Get", how far the download is, or "Open". */
    private void button(GuiGraphicsExtractor g, App a, float x, float y, float w) {
        Float got = loading.get(a);
        if (got != null) {
            Draw.roundRect(g, x, y, w, BUTTON_H, BUTTON_H / 2, Style.tint());
            Draw.roundRect(g, x, y, Math.max(BUTTON_H, w * got), BUTTON_H, BUTTON_H / 2, Draw.withAlpha(Style.accent(), 0.45f));
            String text = dev.vlads.uphone.net.Link.down() ? tr("uphone.store.waiting") : Math.round(got * 100) + "%";
            Draw.centered(g, Draw.fit(text, w - 6), x + w / 2, y + 6, Style.text());
        } else if (Home.has(a)) {
            Style.button(g, x, y, w, BUTTON_H, tr("uphone.store.open"), Style.accent(), false);
        } else {
            Style.button(g, x, y, w, BUTTON_H, tr(Phone.INSTANCE.model().android() ? "uphone.store.install" : "uphone.store.get"),
                    Style.accent(), Phone.INSTANCE.model().android());
        }
    }

    private void press(App a) {
        if (loading.containsKey(a)) {
            loading.remove(a); // a second tap calls it off
        } else if (Home.has(a)) {
            phone.openApp(a, null);
        } else {
            get(a);
        }
        phone.click();
    }

    @Override
    public boolean click(double mx, double my) {
        pressed = true;
        dragged = false;
        pressX = mx;
        pressY = my;
        fromScroll = scroll;
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (!pressed || page != null) return;
        if (Math.abs(my - pressY) > 4) dragged = true;
        if (dragged) scroll = fromScroll - (float) (my - pressY);
    }

    @Override
    public void release(double mx, double my) {
        if (!pressed) return;
        pressed = false;
        if (!dragged) tap(mx, my);
    }

    private void tap(double mx, double my) {
        int w = Phone.W;
        if (page != null) {
            if (my < HERO_Y - 6) {
                page = null;
            } else if (Draw.inside(mx, my, 16, GET_Y, w - 32, BUTTON_H)) {
                press(page);
            } else if (Draw.inside(mx, my, 16, REMOVE_Y, w - 32, 26) && Home.has(page) && !Home.basic(page)) {
                Home.uninstall(page);
                phone.click();
            }
            return;
        }
        search.focus(Draw.inside(mx, my, 12, HEAD, w - 24, SEARCH_H));
        if (my >= TABS_Y) {
            int at = Math.max(0, Math.min(TABS.length - 1, (int) (mx * TABS.length / w)));
            if (at != tab) scroll = 0;
            tab = at;
            phone.click();
            return;
        }
        if (my < LIST_Y) return;
        List<App> list = listed();
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i < 0 || i >= list.size()) return;
        App a = list.get(i);
        if (mx >= w - 20 - BUTTON_W) press(a);
        else page = a;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (page == null) scroll -= (float) amount * 30;
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!search.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) search.focus(false);
        else search.key(event);
        scroll = 0;
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        scroll = 0;
        return search.focused() && search.chr(event);
    }

    @Override
    public boolean typing() {
        return search.focused();
    }

    @Override
    public void unfocus() {
        search.focus(false);
    }

    @Override
    public void hidden() {
        search.focus(false);
        pressed = false;
    }

    @Override
    public boolean back() {
        if (page == null) return false;
        page = null;
        return true;
    }
}
