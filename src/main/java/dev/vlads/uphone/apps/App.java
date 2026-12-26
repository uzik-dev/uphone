package dev.vlads.uphone.apps;

import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;

/**
 * One app on the phone. It draws in screen units: (0, 0) is the top-left of the phone's display and the size is
 * {@link Phone#W} by {@link Phone#H}. The top {@link Phone#STATUS} units are under the status bar.
 */
public abstract class App {
    public final String id;
    protected Phone phone;

    protected App(String id) {
        this.id = id;
    }

    public String title() {
        return I18n.get("app.uphone." + id);
    }

    /** The name under the icon: a long one has a shorter form there. */
    public String label() {
        String key = "app.uphone." + id + ".short";
        return net.minecraft.locale.Language.getInstance().has(key) ? I18n.get(key) : title();
    }

    public Identifier icon() {
        if (Phone.INSTANCE.model().android()) {
            if (round == null) round = UPhone.id("textures/gui/icons/android/" + id + ".png");
            // an app another mod brought has only the one icon
            if (hasRound == null) hasRound = Minecraft.getInstance().getResourceManager().getResource(round).isPresent();
            if (hasRound) return round;
        }
        if (flat == null) flat = UPhone.id("textures/gui/icons/" + id + ".png");
        return flat;
    }

    /** The two icons' names, made once: every icon on screen asks every frame. */
    private Identifier flat, round;

    private Boolean hasRound;

    /** For an icon that is not one picture: draw it here and return true. */
    public boolean drawIcon(GuiGraphicsExtractor g, float x, float y, float size, int tint) {
        return false;
    }

    /** True when the app is dark, so the status bar and home bar are drawn white. */
    public boolean dark() {
        return false;
    }

    public int background() {
        return 0xFFFFFFFF;
    }

    /** True when the app draws right to the bottom edge, under the home bar. */
    public boolean edgeToEdge() {
        return false;
    }

    /** Opens over the home screen, which stays in sight around it, rather than in place of it. */
    public boolean overlay() {
        return false;
    }

    public void open(Phone phone) {
        this.phone = phone;
    }

    /** Every tick while the app is on screen. */
    public void tick() {
    }

    /** Every tick, open or not. */
    public void backgroundTick() {
    }

    /** The app left the screen: the phone went home or was put away. */
    public void hidden() {
    }

    /** The cursor left the phone: drop the keyboard focus so the player can walk again. */
    public void unfocus() {
    }

    /** The player removed the app from the phone: whatever it keeps running stops. */
    public void removed() {
    }

    /**
     * The phone went over to another line, the relay or a game server: what was heard over the old one, and what was
     * about to go out on it, is dropped.
     */
    public void lineChanged() {
    }

    /** True while a text field has the keyboard, so movement keys must not move the player. */
    public boolean typing() {
        return false;
    }

    /** Number on the red badge of the icon; 0 hides it. */
    public int badge() {
        return 0;
    }

    /** Side of the square icon texture in pixels. */
    public int iconSize() {
        return 96;
    }

    public abstract void render(GuiGraphicsExtractor g, double mx, double my);

    public boolean click(double mx, double my) {
        return false;
    }

    /** The right button was pressed on the display (touch mode). Returns true when the app used it, else the phone lets go. */
    public boolean secondary(double mx, double my) {
        return false;
    }

    /** The mouse moved with the button held, after a {@link #click}. */
    public void drag(double mx, double my) {
    }

    /** The button was let go after a {@link #click}. */
    public void release(double mx, double my) {
    }

    public boolean scroll(double mx, double my, double amount) {
        return false;
    }

    public boolean key(KeyEvent event) {
        return false;
    }

    public boolean chr(CharacterEvent event) {
        return false;
    }

    /** Back inside the app (a sub-page). Returns false when the app is at its first page. */
    public boolean back() {
        return false;
    }

    protected static String tr(String key, Object... args) {
        return I18n.get(key, args);
    }

    /** True while the app wants the phone on its side, with the whole display to itself. */
    public boolean landscape() {
        return false;
    }

    /** The display on its side, {@code w} the longer way. Taps and drags arrive in the same coordinates. */
    public void renderLandscape(GuiGraphicsExtractor g, double mx, double my, int w, int h) {
    }
}
