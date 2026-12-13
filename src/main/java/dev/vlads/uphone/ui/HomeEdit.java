package dev.vlads.uphone.ui;

import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.FolderApp;
import dev.vlads.uphone.apps.Home;
import dev.vlads.uphone.apps.HomeWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.List;

/**
 * Arranging the home screen, after a long press on it: icons and widgets are dragged about, an app dropped onto
 * another makes a folder, the badge in the corner removes, and widgets are added from a list.
 */
final class HomeEdit {
    private static final long EDGE_MS = 500;
    private static final float ICON_HALF = Phone.ICON / 2f;
    private static final float TOP = 29, TOP_H = 15, PANEL_W = 190, ROW = 24, LIST_TOP = 70, ASK_Y = 170;

    private final Phone phone;
    boolean on;
    private int held = -1;
    private double grabX, grabY, atX, atY, fromX, fromY;
    private boolean moved;
    private long edgeSince;
    /** The app about to be removed, while the phone asks whether to. */
    private App asking;
    /** The list of widgets is open. */
    private boolean picking;

    HomeEdit(Phone phone) {
        this.phone = phone;
    }

    /** Arranging begins under the finger: what lay there is already held. */
    void start(double mx, double my) {
        stop();
        on = true;
        fromX = atX = mx;
        fromY = atY = my;
        moved = true; // letting go of this hold is not a tap
        int i = at(mx, my);
        if (i >= 0) grab(i, mx, my);
    }

    void stop() {
        on = false;
        held = -1;
        asking = null;
        picking = false;
    }

    /** The pointer is gone without letting go: what was held is back in its place, and arranging goes on. */
    void cancel() {
        held = -1;
        edgeSince = 0;
    }

    boolean holds(int place) {
        return place == held;
    }

    private static boolean removable(App a) {
        return a instanceof HomeWidget || !(a instanceof FolderApp) && a != Apps.SHOP && !Home.basic(a);
    }

    private float[] rect(int place) {
        return phone.placeRect(Home.cells().get(place), phone.dockSide());
    }

    /** The place of the shown page under a point, or -1. */
    private int at(double mx, double my) {
        List<int[]> cells = Home.cells();
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i)[0] != phone.shownPage()) continue;
            float[] r = rect(i);
            if (Draw.inside(mx, my, r[0], r[1], r[2], r[3] + (cells.get(i)[3] == 1 ? 14 : 0))) return i;
        }
        return -1;
    }

    /** The place whose remove badge is at a point, or -1. */
    private int badgeAt(double mx, double my) {
        List<int[]> cells = Home.cells();
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i)[0] != phone.shownPage() || !removable(Apps.grid().get(i))) continue;
            float[] r = rect(i);
            if (Math.hypot(mx - r[0] - 3, my - r[1] - 3) < 10) return i;
        }
        return -1;
    }

    private void grab(int place, double mx, double my) {
        float[] r = rect(place);
        held = place;
        grabX = mx - r[0];
        grabY = my - r[1];
        edgeSince = 0;
    }

    void press(double mx, double my) {
        fromX = atX = mx;
        fromY = atY = my;
        moved = false;
        held = -1;
        if (asking != null || picking || badgeAt(mx, my) >= 0) return; // decided on release
        int i = at(mx, my);
        if (i >= 0) grab(i, mx, my);
    }

    void drag(double mx, double my) {
        atX = mx;
        atY = my;
        if (Math.hypot(mx - fromX, my - fromY) > 5) moved = true;
    }

    /** Something held at the edge of the screen turns the page. */
    void tick() {
        if (held < 0 || !moved) return;
        int side = atX < -phone.inset() + 10 ? -1 : atX > Phone.COL + phone.inset() - 10 ? 1 : 0;
        long now = System.currentTimeMillis();
        if (side == 0) {
            edgeSince = 0;
        } else if (edgeSince == 0) {
            edgeSince = now;
        } else if (now - edgeSince >= EDGE_MS) {
            phone.turnPage(side);
            edgeSince = now;
        }
    }

    void release(double mx, double my) {
        int dropped = held;
        held = -1;
        if (asking != null) {
            answer(mx, my);
            return;
        }
        if (picking) {
            pick(mx, my);
            return;
        }
        double dx = mx - fromX, dy = my - fromY;
        if (!moved && Math.hypot(dx, dy) < 6) {
            tap(mx, my);
        } else if (dropped >= 0) {
            drop(dropped, mx, my);
        } else if (Math.abs(dx) > 40 && Math.abs(dx) > Math.abs(dy)) {
            phone.turnPage(dx < 0 ? 1 : -1);
        }
    }

    private void tap(double mx, double my) {
        float[] done = doneRect(), add = addRect();
        int badge = badgeAt(mx, my);
        if (Draw.inside(mx, my, done[0], done[1], done[2], done[3])) {
            stop();
        } else if (Draw.inside(mx, my, add[0], add[1], add[2], add[3])) {
            picking = true;
        } else if (badge >= 0) {
            App a = Apps.grid().get(badge);
            if (a instanceof HomeWidget widget) Home.removeWidget(widget);
            else asking = a;
        } else if (at(mx, my) < 0) {
            stop(); // a tap on nothing
        } else {
            return;
        }
        phone.click();
    }

    private void drop(int from, double mx, double my) {
        List<App> grid = Apps.grid();
        if (from >= grid.size()) return;
        int onto = at(mx, my);
        if (onto >= 0 && onto != from) { // in the middle of another icon: into a folder with it
            float[] r = rect(onto);
            App a = grid.get(from), b = grid.get(onto);
            boolean middle = Math.hypot(mx - r[0] - r[2] / 2, my - r[1] - r[3] / 2) < 15;
            if (middle && !(a instanceof FolderApp || a instanceof HomeWidget || b instanceof HomeWidget)
                    && Home.merge(from, onto)) {
                phone.click();
                return;
            }
        }
        // Anywhere else: the square under what is held, however empty the page is above it.
        float[] r = rect(from);
        int[] square = phone.squareAt(atX - grabX + r[2] / 2, atY - grabY + ICON_HALF, Home.cells().get(from)[3], phone.dockSide());
        Home.put(from, Math.max(0, phone.shownPage()), square[0], square[1]);
        phone.click();
    }

    private float[] doneRect() {
        // The open Duo has its clock in that corner.
        return new float[]{Phone.COL + phone.inset() - (phone.dockSide() == 0 ? 56 : 118), TOP, 50, TOP_H};
    }

    private float[] addRect() {
        return new float[]{6 - phone.inset(), TOP, 62, TOP_H};
    }

    /** The widgets that can still be put on the home screen. */
    private static List<App> offered() {
        return Widgets.ALL.stream().filter(a -> Home.has(a) && !Home.hasWidget(a.id)).toList();
    }

    private float[] panel() {
        float x = Phone.COL / 2f - PANEL_W / 2;
        return new float[]{x, LIST_TOP, PANEL_W, 30 + Math.max(1, offered().size()) * ROW + 6};
    }

    private float[] sizeButton(int row, boolean wide) {
        float right = Phone.COL / 2f + PANEL_W / 2 - 8;
        float y = LIST_TOP + 30 + row * ROW + 3;
        return wide ? new float[]{right - 50, y, 50, 18} : new float[]{right - 96, y, 42, 18};
    }

    private void pick(double mx, double my) {
        float[] p = panel();
        List<App> list = offered();
        for (int i = 0; i < list.size(); i++) {
            for (boolean wide : new boolean[]{false, true}) {
                float[] b = sizeButton(i, wide);
                if (!Draw.inside(mx, my, b[0], b[1], b[2], b[3])) continue;
                Home.addWidget(list.get(i).id, wide, phone.shownPage());
                picking = false;
                phone.click();
                return;
            }
        }
        if (!Draw.inside(mx, my, p[0], p[1], p[2], p[3])) picking = false;
    }

    private float[] answerButton(boolean remove) {
        float x = Phone.COL / 2f - PANEL_W / 2 + 8, w = (PANEL_W - 24) / 2;
        return new float[]{remove ? x + w + 8 : x, ASK_Y + 46, w, 20};
    }

    private void answer(double mx, double my) {
        float[] remove = answerButton(true);
        App app = asking;
        asking = null;
        if (Draw.inside(mx, my, remove[0], remove[1], remove[2], remove[3])) Home.uninstall(app);
        phone.click();
    }

    /** The minus in the corner of what can be removed. */
    void badge(GuiGraphicsExtractor g, App a, float[] r) {
        if (!removable(a)) return;
        Draw.circle(g, r[0] + 3, r[1] + 3, 7, 0xF2E9E9EE);
        Draw.rect(g, r[0] - 0.5f, r[1] + 2.25f, 7, 1.5f, 0xFF222222);
    }

    /** What is held, under the finger. */
    void drawHeld(GuiGraphicsExtractor g) {
        if (held < 0 || held >= Apps.grid().size()) return;
        float[] r = rect(held);
        phone.drawPlace(g, Apps.grid().get(held),
                new float[]{(float) (atX - grabX), (float) (atY - grabY), r[2], r[3]}, false, phone.dockSide());
    }

    /** The buttons over the home screen, and whatever they opened. */
    void draw(GuiGraphicsExtractor g) {
        pill(g, doneRect(), I18n.get("uphone.edit.done"));
        pill(g, addRect(), I18n.get("uphone.edit.widget"));
        if (picking) {
            float[] p = panel();
            Style.card(g, p[0], p[1], p[2], p[3]);
            Draw.text(g, I18n.get("uphone.edit.widgets"), p[0] + 10, p[1] + 10, Style.text());
            List<App> list = offered();
            if (list.isEmpty()) Draw.text(g, I18n.get("uphone.edit.none"), p[0] + 10, p[1] + 36, Style.faint());
            for (int i = 0; i < list.size(); i++) {
                App a = list.get(i);
                String name = a == Apps.SETTINGS ? I18n.get("uphone.battery.title") : a.title();
                Draw.text(g, Draw.fit(name, PANEL_W - 116), p[0] + 10, p[1] + 38 + i * ROW, Style.text());
                for (boolean wide : new boolean[]{false, true}) {
                    float[] b = sizeButton(i, wide);
                    Style.button(g, b[0], b[1], b[2], b[3],
                            I18n.get(wide ? "uphone.edit.wide" : "uphone.edit.small"), Style.accent(), false);
                }
            }
        }
        if (asking != null) {
            float x = Phone.COL / 2f - PANEL_W / 2;
            Draw.rect(g, -phone.inset(), 0, Phone.COL + 2 * phone.inset(), Phone.H, 0x66000000);
            Style.card(g, x, ASK_Y, PANEL_W, 76);
            Draw.centered(g, Draw.fit(I18n.get("uphone.edit.remove", asking.title()), PANEL_W - 16), Phone.COL / 2f,
                    ASK_Y + 12, Style.text());
            Draw.centered(g, Draw.fit(I18n.get("uphone.store.keeps"), PANEL_W - 16), Phone.COL / 2f, ASK_Y + 26,
                    Style.faint());
            float[] no = answerButton(false), yes = answerButton(true);
            Style.button(g, no[0], no[1], no[2], no[3], I18n.get("uphone.edit.cancel"), Style.accent(), false);
            Style.button(g, yes[0], yes[1], yes[2], yes[3], I18n.get("uphone.store.remove"), Style.danger(), true);
        }
    }

    private static void pill(GuiGraphicsExtractor g, float[] r, String label) {
        Draw.roundRect(g, r[0], r[1], r[2], r[3], r[3] / 2, 0xB3000000);
        Draw.centered(g, Draw.fit(label, r[2] - 6), r[0] + r[2] / 2, r[1] + 3.5f, 0xFFFFFFFF);
    }
}
