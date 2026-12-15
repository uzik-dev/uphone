package dev.vlads.uphone.apps;

import dev.vlads.uphone.net.Updater;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Settings, Software Update (opened from Settings, and goes back to it by the back label and the Android back key): the version, a button to look for a newer one on the author's GitHub, and a button to take
 * it. Nothing goes to the network until a button is pressed. See {@link Updater} for what an update has to be.
 */
public class UpdateApp extends App {
    private static final float INFO_Y = Phone.STATUS + 44, BUTTON_Y = Phone.STATUS + 190, BACK_H = 34, BACK_W = 110;

    public UpdateApp() {
        super("update");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        // As in the other pages of Settings: the way back on the left, the title in the middle.
        Draw.text(g, "< " + Apps.SETTINGS.title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(title(), w - 16), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        Draw.roundRect(g, 12, INFO_Y, w - 24, 130, 14, Ui.CELL);
        Draw.text(g, tr("uphone.update.version", Updater.current()), 22, INFO_Y + 10, Ui.LABEL);
        Draw.text(g, tr("uphone.update.game", Updater.game()), 22, INFO_Y + 22, Ui.SECONDARY);
        String off = Updater.unavailable();
        Updater.State state = Updater.state();
        String text;
        int ink = Ui.SECONDARY;
        if (!off.isEmpty()) {
            text = tr("uphone.update.off." + off);
            ink = 0xFFFF9500;
        } else {
            var r = Updater.release();
            text = switch (state) {
                case IDLE -> tr("uphone.update.idle");
                case CHECKING -> tr("uphone.update.checking");
                case UP_TO_DATE -> tr("uphone.update.latest");
                case AVAILABLE -> tr("uphone.update.available", r == null ? "?" : r.version(), r == null ? 0 : r.size() / 1024 / 1024);
                case DOWNLOADING -> tr("uphone.update.downloading", Math.round(Updater.progress() * 100));
                case STAGED -> tr("uphone.update.staged");
                case FAILED -> tr("uphone.update.failed." + Updater.code());
            };
            if (state == Updater.State.FAILED) ink = 0xFFD70015;
            else if (state == Updater.State.STAGED) ink = 0xFF34C759;
        }
        Pocket.wrap(g, text, 22, INFO_Y + 38, w - 44, ink, false);
        var r = Updater.release();
        if (off.isEmpty() && r != null && !r.notes().isEmpty() && state == Updater.State.AVAILABLE) {
            Pocket.wrap(g, Draw.fit(r.notes().replaceAll("\\s+", " "), (w - 44) * 2), 22, INFO_Y + 80, w - 44, Ui.SECONDARY, false);
        }
        boolean canCheck = off.isEmpty() && !busy(state);
        Pocket.button(g, canCheck ? mx : -1, my, 12, BUTTON_Y, w - 24, 30, tr("uphone.update.check"), canCheck ? Ui.BLUE : Ui.TINT,
                canCheck ? 0xFFFFFFFF : Ui.SECONDARY);
        if (state == Updater.State.AVAILABLE && off.isEmpty()) {
            Pocket.button(g, mx, my, 12, BUTTON_Y + 38, w - 24, 30, tr("uphone.update.install"), 0xFF34C759, 0xFFFFFFFF);
        } else if (state == Updater.State.STAGED) {
            Pocket.button(g, mx, my, 12, BUTTON_Y + 38, w - 24, 30, tr("uphone.update.cancel"), Ui.TINT, 0xFFFF3B30);
        }
        float under = Pocket.wrap(g, tr("uphone.update.source"), w / 2f, BUTTON_Y + 84, w - 40, Ui.SECONDARY, true);
        Pocket.wrap(g, tr("uphone.update.recover"), w / 2f, under + 4, w - 40, Ui.SECONDARY, true);
    }

    /** No check (and no install) while one is running, or while an update waits for the end of the game: only Cancel is left. */
    private static boolean busy(Updater.State state) {
        return state == Updater.State.CHECKING || state == Updater.State.DOWNLOADING || state == Updater.State.STAGED;
    }

    /** Back is the Settings page this was opened from, not the home screen. */
    @Override
    public boolean back() {
        phone.openApp(Apps.SETTINGS, null);
        return true;
    }

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, (x, y) -> {
            if (y < Phone.STATUS + BACK_H) { // the label on the left goes back to Settings
                if (x >= BACK_W) return false;
                back(); // opening Settings clicks by itself
                return true;
            }
            if (x < 12 || x >= Phone.W - 12) return false;
            Updater.State state = Updater.state();
            if (y >= BUTTON_Y && y < BUTTON_Y + 30) {
                if (busy(state)) return false;
                Updater.check();
            } else if (y >= BUTTON_Y + 38 && y < BUTTON_Y + 68) {
                if (state == Updater.State.AVAILABLE) Updater.install();
                else if (state == Updater.State.STAGED) Updater.cancel();
                else return false;
            } else {
                return false;
            }
            phone.click();
            return true;
        });
    }
}
