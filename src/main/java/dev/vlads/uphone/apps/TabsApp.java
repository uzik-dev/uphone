package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Style;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * Small apps that belong together, as one icon: a row of tabs takes the place of the large title on the first page of
 * whichever is open (the apps draw their title through {@link Ui#largeTitle}, which is where {@link Style} puts the
 * tabs). The apps themselves do not know; everything is passed on to the one in front. The apps are not on any list of
 * their own: this one is, under the id of the first, so a phone that had the first installed has this.
 */
public final class TabsApp extends App {
    private final List<App> parts;
    private int current;
    /** Where the tabs were drawn last frame (x, y, width, height), or null when the open page has none. */
    private float[] box;

    TabsApp(App first, App... others) {
        super(first.id);
        parts = new java.util.ArrayList<>();
        parts.add(first);
        parts.addAll(List.of(others));
    }

    List<App> parts() {
        return parts;
    }

    boolean has(App app) {
        return parts.contains(app);
    }

    public App current() {
        return parts.get(current);
    }

    /** Brings that part to the front (before or while the app is open). */
    void select(App part) {
        int i = parts.indexOf(part);
        if (i < 0 || i == current) return;
        boolean live = phone != null && phone.app() == this; // otherwise it is opened with this app, once
        if (live) current().hidden();
        current = i;
        box = null;
        if (live) current().open(phone);
    }

    @Override
    public String title() {
        return I18n.get("app.uphone." + id);
    }

    @Override
    public Identifier icon() {
        return parts.getFirst().icon();
    }

    @Override
    public boolean drawIcon(GuiGraphicsExtractor g, float x, float y, float size, int tint) {
        return parts.getFirst().drawIcon(g, x, y, size, tint);
    }

    @Override
    public int iconSize() {
        return parts.getFirst().iconSize();
    }

    @Override
    public boolean dark() {
        return current().dark();
    }

    @Override
    public int background() {
        return current().background();
    }

    @Override
    public boolean edgeToEdge() {
        return current().edgeToEdge();
    }

    @Override
    public boolean overlay() {
        return current().overlay();
    }

    @Override
    public boolean landscape() {
        return current().landscape();
    }

    @Override
    public void renderLandscape(GuiGraphicsExtractor g, double mx, double my, int w, int h) {
        current().renderLandscape(g, mx, my, w, h);
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        current().open(phone);
    }

    @Override
    public void tick() {
        current().tick();
    }

    @Override
    public void backgroundTick() {
        for (App part : parts) part.backgroundTick();
    }

    @Override
    public void hidden() {
        current().hidden();
    }

    @Override
    public void unfocus() {
        current().unfocus();
    }

    @Override
    public void removed() {
        for (App part : parts) part.removed();
    }

    @Override
    public void lineChanged() {
        for (App part : parts) part.lineChanged();
    }

    @Override
    public boolean typing() {
        return current().typing();
    }

    @Override
    public int badge() {
        int n = 0;
        for (App part : parts) n += part.badge();
        return n;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        String[] names = new String[parts.size()];
        for (int i = 0; i < names.length; i++) names[i] = I18n.get("uphone.tab." + parts.get(i).id);
        Style.tabNames = names;
        Style.tabSelected = current;
        Style.tabBox = null;
        try {
            current().render(g, mx, my);
        } finally {
            box = Style.tabBox;
            Style.tabNames = null;
            Style.tabBox = null;
        }
    }

    @Override
    public boolean click(double mx, double my) {
        if (box != null && Draw.inside(mx, my, box[0], box[1], box[2], box[3])) {
            int i = Math.max(0, Math.min(parts.size() - 1, (int) ((mx - box[0]) / (box[2] / parts.size()))));
            if (i != current) {
                select(parts.get(i));
                phone.click();
            }
            return true;
        }
        return current().click(mx, my);
    }

    @Override
    public boolean secondary(double mx, double my) {
        return current().secondary(mx, my);
    }

    @Override
    public void drag(double mx, double my) {
        current().drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        current().release(mx, my);
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        return current().scroll(mx, my, amount);
    }

    @Override
    public boolean key(KeyEvent event) {
        return current().key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return current().chr(event);
    }

    @Override
    public boolean back() {
        return current().back();
    }
}
