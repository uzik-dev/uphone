package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/** A folder on the home screen: its icon shows the apps inside, and opened it lays them out on glass over the screen. */
public class FolderApp extends App {
    private static final int COLS = 3, ICON = 40;
    private static final float PANEL_X = 12, PANEL_Y = 108, PANEL_W = Phone.COL - 24, CELL_W = PANEL_W / COLS;

    private final List<App> apps;
    private final int row; // rows stand closer in a full folder, so that it still ends above the home bar

    public FolderApp(String id, List<App> apps) {
        super(id);
        this.apps = List.copyOf(apps);
        row = this.apps.size() > 4 * COLS ? 56 : 62;
    }

    public List<App> apps() {
        return apps;
    }

    /** What waits in the apps inside, shown on the folder. */
    @Override
    public int badge() {
        int n = 0;
        for (App a : apps) n += a.badge();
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
        for (int i = 0; i < Math.min(9, apps.size()); i++) {
            App a = apps.get(i);
            Draw.image(g, a.icon(), x + edge + i % 3 * (cell + gap), y + edge + i / 3 * (cell + gap), cell, cell,
                    a.iconSize(), a.iconSize(), tint);
        }
        return true;
    }

    private float panelHeight() {
        return (apps.size() + COLS - 1) / COLS * row + 14;
    }

    private float[] cell(int i) {
        return new float[]{PANEL_X + i % COLS * CELL_W + (CELL_W - ICON) / 2, PANEL_Y + 14 + i / COLS * row};
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        // The phone has drawn the home screen and the glass; only what lies on them is drawn here.
        Draw.centered(g, title(), Phone.W / 2f, PANEL_Y - 30, 2, 0xFFFFFFFF);
        for (int i = 0; i < apps.size(); i++) {
            App a = apps.get(i);
            float[] c = cell(i);
            boolean hover = Draw.inside(mx, my, c[0], c[1], ICON, ICON);
            Draw.image(g, a.icon(), c[0], c[1], ICON, ICON, a.iconSize(), a.iconSize(), hover ? 0xFFDDDDDD : 0xFFFFFFFF);
            String name = Draw.fit(a.title(), CELL_W - 2);
            Draw.centered(g, name, c[0] + ICON / 2f + 0.6f, c[1] + ICON + 4.6f, 0x66000000); // readable on light glass
            Draw.centered(g, name, c[0] + ICON / 2f, c[1] + ICON + 4, 0xFFFFFFFF);
            if (a.badge() > 0) MessagesApp.badge(g, c[0] + ICON + 5, c[1] + 3, a.badge());
        }
    }

    @Override
    public boolean click(double mx, double my) {
        for (int i = 0; i < apps.size(); i++) {
            float[] c = cell(i);
            if (Draw.inside(mx, my, c[0], c[1], ICON, ICON + 14)) {
                phone.openApp(apps.get(i), new float[]{c[0], c[1], ICON, ICON});
                return true;
            }
        }
        // A tap beside the folder closes it.
        if (!Draw.inside(mx, my, PANEL_X, PANEL_Y, PANEL_W, panelHeight())) phone.goHome();
        return true;
    }
}
