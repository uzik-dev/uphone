package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.util.List;

/**
 * A folder on the home screen: its icon shows the apps inside, and opened it lays them out on glass over the screen,
 * nine to a page (three by three); a swipe turns the page. A tap on an app opens it. Holding an app lifts it: let go
 * over another app of the folder and they trade places, drag it out of the pane and it lands on the home screen
 * where it is dropped. A tap on the name changes it, and the button under the pane takes the whole folder apart.
 */
public class FolderApp extends App {
    private static final int COLS = 3, ROWS = 3, PER_PAGE = COLS * ROWS, ICON = 40, ROW_H = 62;
    private static final float PANEL_X = 12, PANEL_Y = 108, PANEL_W = Phone.COL - 24, CELL_W = PANEL_W / COLS;
    private static final long HOLD_MS = 450, EDGE_MS = 600;
    private static final float DOTS_H = 16;

    final PhoneConfig.Slot slot;
    private final TextField name = new TextField(18);
    private boolean renaming;
    private App pressed;
    private long pressedAt;
    private double fromX, fromY, lastX, lastY;
    /** The page shown, and where the pages are while they slide (a page number between two pages). */
    private int page;
    private float slide;
    private long slideAt;
    /** A swipe on the pane has begun: the pages follow the finger. */
    private boolean swiping;
    private double swipeFrom;
    /** The app that was held and is lifted off its place, and since when it waits at an edge of the pane. */
    private App lifted;
    private long edgeSince;

    FolderApp(PhoneConfig.Slot slot) {
        super("folder");
        this.slot = slot;
    }

    public List<App> apps() {
        return slot.apps.stream().map(Apps::byId).filter(a -> a != null && Home.has(a)).toList();
    }

    @Override
    public String title() {
        if (slot.name.equals(Home.GAMES)) return tr("app.uphone.games");
        return slot.name.isEmpty() ? tr("uphone.folder") : slot.name;
    }

    /** What waits in the apps inside, shown on the folder. */
    @Override
    public int badge() {
        int n = 0;
        for (App a : apps()) n += a.badge();
        return n;
    }

    @Override
    public boolean overlay() {
        return true;
    }

    /** Where its pane of glass lies: x, y, width, height, corner radius. */
    public float[] pane() {
        return new float[]{PANEL_X, PANEL_Y, PANEL_W, panelHeight(), 28};
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF2B3442;
    }

    /** The folder's icon: a pane of glass with the first nine apps in small. */
    @Override
    public boolean drawIcon(GuiGraphicsExtractor g, float x, float y, float size, int tint) {
        boolean round = Phone.INSTANCE.model().android();
        Draw.roundRect(g, x, y, size, size, size * (round ? 0.5f : 0.24f), 0x66FFFFFF);
        float cell = size * (round ? 0.23f : 0.27f), gap = size * 0.045f, edge = (size - 3 * cell - 2 * gap) / 2;
        List<App> apps = apps();
        for (int i = 0; i < Math.min(9, apps.size()); i++) {
            App a = apps.get(i);
            Draw.image(g, a.icon(), x + edge + i % 3 * (cell + gap), y + edge + i / 3 * (cell + gap), cell, cell,
                    a.iconSize(), a.iconSize(), tint);
        }
        return true;
    }

    private int pages() {
        return Math.max(1, (apps().size() + PER_PAGE - 1) / PER_PAGE);
    }

    /** A folder with more than one page always shows three rows, so that the pane does not change size as it turns. */
    private float panelHeight() {
        int n = apps().size();
        int rows = pages() > 1 ? ROWS : Math.max(1, (n + COLS - 1) / COLS);
        return rows * ROW_H + 14 + (pages() > 1 ? DOTS_H : 0);
    }

    /** The apps of a page. */
    private List<App> onPage(int p) {
        List<App> all = apps();
        int from = Math.min(all.size(), p * PER_PAGE);
        return all.subList(from, Math.min(all.size(), from + PER_PAGE));
    }

    /** The button that takes the folder apart: x, y, w, h. */
    private float[] disband() {
        float y = Math.min(PANEL_Y + panelHeight() + 8, Phone.H - 34);
        return new float[]{Phone.W / 2f - 55, y, 110, 18};
    }

    /** Where the {@code i}-th app of a page stands, {@code off} to the right of its page's place. */
    private float[] cell(int i, float off) {
        return new float[]{PANEL_X + off + i % COLS * CELL_W + (CELL_W - ICON) / 2, PANEL_Y + 14 + i / COLS * ROW_H};
    }

    private boolean inPane(double mx, double my) {
        return Draw.inside(mx, my, PANEL_X, PANEL_Y, PANEL_W, panelHeight());
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        // The phone has drawn the home screen and the glass; only what lies on them is drawn here.
        page = Math.max(0, Math.min(pages() - 1, page));
        float shown = shownPage();
        if (renaming) {
            Draw.roundRect(g, 30, PANEL_Y - 36, Phone.W - 60, 24, 12, 0x99000000);
            name.placeholder = title();
            name.render(g, 40, PANEL_Y - 28, Phone.W - 80, 0xFFFFFFFF, 0x99FFFFFF);
        } else {
            Draw.centered(g, Draw.fit(title(), (Phone.W - 20) / 2f), Phone.W / 2f, PANEL_Y - 30, 2, 0xFFFFFFFF);
        }
        float[] d = disband();
        if (lifted != null) { // what to do with the app in the hand
            Draw.centered(g, Draw.fit(tr("uphone.folder.drop"), Phone.W - 24), Phone.W / 2f, d[1] + 5, 0xFFFFFFFF);
        } else {
            Draw.roundRect(g, d[0], d[1], d[2], d[3], 9, Draw.inside(mx, my, d[0], d[1], d[2], d[3]) ? 0x99000000 : 0x66000000);
            Draw.centered(g, Draw.fit(tr("uphone.folder.disband"), d[2] - 8), Phone.W / 2f, d[1] + 5, 0xFFFFFFFF);
        }
        for (int p = Math.max(0, (int) Math.floor(shown)); p <= Math.min(pages() - 1, (int) Math.ceil(shown)); p++) {
            float near = 1 - Math.abs(p - shown); // a page that slides away fades, so nothing is left outside the pane
            if (near <= 0.02f) continue;
            List<App> list = onPage(p);
            for (int i = 0; i < list.size(); i++) {
                App a = list.get(i);
                if (a == lifted) continue;
                float[] c = cell(i, (p - shown) * PANEL_W);
                boolean hover = near > 0.99f && Draw.inside(mx, my, c[0], c[1], ICON, ICON);
                Draw.image(g, a.icon(), c[0], c[1], ICON, ICON, a.iconSize(), a.iconSize(),
                        Draw.withAlpha(hover || a == pressed ? 0xDDDDDD : 0xFFFFFF, near));
                String label = Draw.fit(a.label(), CELL_W - 2);
                Draw.centered(g, label, c[0] + ICON / 2f + 0.6f, c[1] + ICON + 4.6f, Draw.withAlpha(0x000000, 0.4f * near));
                Draw.centered(g, label, c[0] + ICON / 2f, c[1] + ICON + 4, Draw.withAlpha(0xFFFFFF, near));
                if (a.badge() > 0 && near > 0.5f) MessagesApp.badge(g, c[0] + ICON + 5, c[1] + 3, a.badge());
            }
        }
        if (pages() > 1) {
            float y = PANEL_Y + panelHeight() - 9, x = Phone.W / 2f - (pages() - 1) * 4.5f;
            for (int p = 0; p < pages(); p++) Draw.circle(g, x + p * 9, y, 2.2f, p == page ? 0xFFFFFFFF : 0x66FFFFFF);
        }
        if (lifted != null) { // the app in the hand, a little bigger, under the finger
            float size = ICON * 1.15f;
            Draw.image(g, lifted.icon(), (float) lastX - size / 2, (float) lastY - size / 2, size, size, lifted.iconSize(),
                    lifted.iconSize(), 0xF0FFFFFF);
        }
    }

    /** The page position to draw at: it eases to the page, or follows a finger. */
    private float shownPage() {
        long now = System.nanoTime();
        float dt = Math.min(0.1f, (now - slideAt) / 1e9f);
        slideAt = now;
        if (!swiping) {
            slide += (page - slide) * Math.min(1, dt * 14);
            if (Math.abs(page - slide) < 0.004f) slide = page;
        }
        return slide;
    }

    @Override
    public void tick() {
        long now = System.currentTimeMillis();
        if (pressed != null && now - pressedAt >= HOLD_MS) { // held: the app comes off its place
            lifted = pressed;
            pressed = null;
            edgeSince = 0;
            phone.click();
        }
        if (lifted != null) { // held at the side of the pane: the pages turn
            boolean left = lastX < PANEL_X + 12, right = lastX > PANEL_X + PANEL_W - 12;
            if (!left && !right) {
                edgeSince = 0;
            } else if (edgeSince == 0) {
                edgeSince = now;
            } else if (now - edgeSince >= EDGE_MS) {
                int to = Math.max(0, Math.min(pages() - 1, page + (right ? 1 : -1)));
                if (to != page) page = to;
                edgeSince = now;
            }
        }
    }

    @Override
    public boolean click(double mx, double my) {
        pressed = null;
        lifted = null;
        swiping = false;
        lastX = fromX = mx;
        lastY = fromY = my;
        if (renaming) {
            rename();
            return true;
        }
        if (Draw.inside(mx, my, 30, PANEL_Y - 38, Phone.W - 60, 28)) {
            renaming = true;
            name.set(slot.name.equals(Home.GAMES) ? "" : slot.name);
            name.focus(true);
            return true;
        }
        List<App> list = onPage(page);
        for (int i = 0; i < list.size(); i++) {
            float[] c = cell(i, 0);
            if (Draw.inside(mx, my, c[0], c[1], ICON, ICON + 14)) {
                pressed = list.get(i);
                pressedAt = System.currentTimeMillis();
                swipeFrom = mx;
                return true;
            }
        }
        float[] d = disband();
        if (Draw.inside(mx, my, d[0], d[1], d[2], d[3])) {
            phone.click();
            Home.disband(this);
            phone.goHome();
            return true;
        }
        // A tap beside the folder closes it.
        if (!inPane(mx, my)) {
            phone.goHome();
        } else if (pages() > 1) { // a finger on the pane may turn the page
            swipeFrom = mx;
            swiping = false;
            pressedAt = System.currentTimeMillis();
        }
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        lastX = mx;
        lastY = my;
        if (lifted != null) return;
        if (pressed != null && Math.hypot(mx - fromX, my - fromY) > 8) pressed = null; // a swipe, not a hold
        if (pressed == null && pages() > 1 && inPane(fromX, fromY) && Math.abs(mx - fromX) > 6
                && Math.abs(mx - fromX) > Math.abs(my - fromY)) {
            swiping = true;
            slide = Math.max(-0.25f, Math.min(pages() - 0.75f, page - (float) (mx - swipeFrom) / PANEL_W));
        }
    }

    @Override
    public void release(double mx, double my) {
        App held = lifted;
        lifted = null;
        if (held != null) {
            drop(held, mx, my);
            return;
        }
        if (swiping) {
            swiping = false;
            double dx = mx - swipeFrom;
            if (Math.abs(dx) > 22) page = Math.max(0, Math.min(pages() - 1, page + (dx < 0 ? 1 : -1)));
            pressed = null;
            return;
        }
        App tapped = pressed;
        pressed = null;
        if (tapped == null) return;
        int i = onPage(page).indexOf(tapped);
        float[] c = cell(Math.max(0, i), 0);
        phone.openApp(tapped, new float[]{c[0], c[1], ICON, ICON});
    }

    /** A lifted app is let go: over the folder it trades places with the app there, outside it goes to the home screen. */
    private void drop(App app, double mx, double my) {
        if (!inPane(mx, my)) {
            int[] square = phone.homeSquare(mx, my);
            Home.takeOutTo(this, app, square[0], square[1], square[2]);
            phone.click();
            phone.goHome();
            return;
        }
        List<App> list = onPage(page);
        for (int i = 0; i < list.size(); i++) {
            float[] c = cell(i, 0);
            if (list.get(i) != app && Draw.inside(mx, my, c[0] - 6, c[1] - 4, ICON + 12, ICON + 18)) {
                Home.moveInFolder(slot, app.id, list.get(i).id);
                phone.click();
                return;
            }
        }
    }

    private void rename() {
        String typed = name.value().strip();
        // An untouched games folder keeps its name in whatever language the game is.
        if (!typed.isEmpty() || !slot.name.equals(Home.GAMES)) slot.name = typed;
        renaming = false;
        name.focus(false);
        PhoneConfig.get().save();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!renaming) return false;
        if (event.key() == InputConstants.KEY_RETURN) rename();
        else name.key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return renaming && name.chr(event);
    }

    @Override
    public boolean typing() {
        return renaming;
    }

    @Override
    public void unfocus() {
        if (renaming) rename();
        pressed = null;
        lifted = null;
        swiping = false;
    }

    @Override
    public void hidden() {
        unfocus();
        page = 0;
        slide = 0;
    }
}
