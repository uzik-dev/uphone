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
 * A folder on the home screen: its icon shows the apps inside, and opened it lays them out on glass over the screen.
 * A tap on an app opens it, holding it takes it out of the folder, a tap on the name changes it, and the button under
 * the pane takes the whole folder apart.
 */
public class FolderApp extends App {
    private static final int COLS = 3, ICON = 40;
    private static final float PANEL_X = 12, PANEL_Y = 108, PANEL_W = Phone.COL - 24, CELL_W = PANEL_W / COLS;
    private static final long HOLD_MS = 550;

    final PhoneConfig.Slot slot;
    private final TextField name = new TextField(18);
    private boolean renaming;
    private App pressed;
    private long pressedAt;
    private double fromX, fromY;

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

    /** Rows stand closer in a full folder, so that it still ends above the home bar. */
    private int row() {
        return slot.apps.size() > 4 * COLS ? 56 : 62;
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

    private float panelHeight() {
        return (slot.apps.size() + COLS - 1) / COLS * row() + 14;
    }

    /** The button that takes the folder apart: x, y, w, h. */
    private float[] disband() {
        float y = Math.min(PANEL_Y + panelHeight() + 8, Phone.H - 34);
        return new float[]{Phone.W / 2f - 55, y, 110, 18};
    }

    private float[] cell(int i) {
        return new float[]{PANEL_X + i % COLS * CELL_W + (CELL_W - ICON) / 2, PANEL_Y + 14 + i / COLS * row()};
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        // The phone has drawn the home screen and the glass; only what lies on them is drawn here.
        if (renaming) {
            Draw.roundRect(g, 30, PANEL_Y - 36, Phone.W - 60, 24, 12, 0x99000000);
            name.placeholder = title();
            name.render(g, 40, PANEL_Y - 28, Phone.W - 80, 0xFFFFFFFF, 0x99FFFFFF);
        } else {
            Draw.centered(g, Draw.fit(title(), (Phone.W - 20) / 2f), Phone.W / 2f, PANEL_Y - 30, 2, 0xFFFFFFFF);
        }
        float[] d = disband();
        Draw.roundRect(g, d[0], d[1], d[2], d[3], 9, Draw.inside(mx, my, d[0], d[1], d[2], d[3]) ? 0x99000000 : 0x66000000);
        Draw.centered(g, Draw.fit(tr("uphone.folder.disband"), d[2] - 8), Phone.W / 2f, d[1] + 5, 0xFFFFFFFF);
        List<App> apps = apps();
        for (int i = 0; i < apps.size(); i++) {
            App a = apps.get(i);
            float[] c = cell(i);
            boolean hover = Draw.inside(mx, my, c[0], c[1], ICON, ICON);
            Draw.image(g, a.icon(), c[0], c[1], ICON, ICON, a.iconSize(), a.iconSize(),
                    hover || a == pressed ? 0xFFDDDDDD : 0xFFFFFFFF);
            String label = Draw.fit(a.label(), CELL_W - 2);
            Draw.centered(g, label, c[0] + ICON / 2f + 0.6f, c[1] + ICON + 4.6f, 0x66000000); // readable on light glass
            Draw.centered(g, label, c[0] + ICON / 2f, c[1] + ICON + 4, 0xFFFFFFFF);
            if (a.badge() > 0) MessagesApp.badge(g, c[0] + ICON + 5, c[1] + 3, a.badge());
        }
    }

    @Override
    public void tick() {
        if (pressed != null && System.currentTimeMillis() - pressedAt >= HOLD_MS) {
            App taken = pressed;
            pressed = null;
            Home.takeOut(this, taken);
            phone.click();
            phone.goHome();
        }
    }

    @Override
    public boolean click(double mx, double my) {
        pressed = null;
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
        List<App> apps = apps();
        for (int i = 0; i < apps.size(); i++) {
            float[] c = cell(i);
            if (Draw.inside(mx, my, c[0], c[1], ICON, ICON + 14)) {
                pressed = apps.get(i);
                pressedAt = System.currentTimeMillis();
                fromX = mx;
                fromY = my;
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
        if (!Draw.inside(mx, my, PANEL_X, PANEL_Y, PANEL_W, panelHeight())) phone.goHome();
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (pressed != null && Math.hypot(mx - fromX, my - fromY) > 8) pressed = null;
    }

    @Override
    public void release(double mx, double my) {
        App tapped = pressed;
        pressed = null;
        if (tapped == null) return;
        int i = apps().indexOf(tapped);
        float[] c = cell(Math.max(0, i));
        phone.openApp(tapped, new float[]{c[0], c[1], ICON, ICON});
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
    }

    @Override
    public void hidden() {
        unfocus();
    }
}
