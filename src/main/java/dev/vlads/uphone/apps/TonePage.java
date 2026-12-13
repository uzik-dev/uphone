package dev.vlads.uphone.apps;

import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Ringtones;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Settings → ringtones: the tone of calls and the tone of messages, chosen apart. The built-in tunes, then the
 * player's own files; a tap chooses and plays.
 */
public final class TonePage {
    private static final float TAB_Y = 62, TAB_H = 20, LIST_Y = 90, ROW = 28, LIST_END = Phone.H - 84, BUTTON_Y = Phone.H - 46;
    /** Which of the two tones is being chosen. */
    private static boolean calls = true;
    private static float scroll;
    /** The own files as last scanned, by name. */
    private static volatile List<String> files = List.of();

    private TonePage() {
    }

    static void open() {
        calls = true;
        scroll = 0;
        rescan();
    }

    /** Reads the folder, making it if need be; not on the game thread. */
    private static void rescan() {
        Util.ioPool().execute(() -> {
            try {
                Files.createDirectories(Library.ringtones());
            } catch (IOException e) {
                UPhone.LOG.warn("Could not make {}", Library.ringtones(), e);
            }
            files = Library.ringtoneFiles().stream().map(f -> f.getFileName().toString())
                    .filter(name -> Ringtones.own(Ringtones.FILE + name) != null).toList();
        });
    }

    /** What can be chosen, as the settings keep it. */
    private static List<String> choices() {
        List<String> out = new ArrayList<>(List.of(calls ? Ringtones.CALLS : Ringtones.MESSAGES));
        for (String name : files) out.add(Ringtones.FILE + name);
        return out;
    }

    private static float maxScroll(int rows) {
        return Math.max(0, rows * ROW - (LIST_END - LIST_Y));
    }

    static void render(GuiGraphicsExtractor g) {
        PhoneConfig cfg = PhoneConfig.get();
        int w = Phone.W;
        Draw.text(g, I18n.get("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, I18n.get("uphone.settings.tones"), w / 2f, Phone.STATUS + 22, Ui.LABEL);
        Draw.roundRect(g, 12, TAB_Y, w - 24, TAB_H, 8, Ui.TINT);
        Draw.roundRect(g, calls ? 14 : w / 2f, TAB_Y + 2, w / 2f - 14, TAB_H - 4, 6, Ui.CELL);
        Draw.centered(g, I18n.get("uphone.tones.calls"), 12 + (w - 24) / 4f, TAB_Y + 6, Ui.LABEL);
        Draw.centered(g, I18n.get("uphone.tones.messages"), w - 12 - (w - 24) / 4f, TAB_Y + 6, Ui.LABEL);

        List<String> list = choices();
        String chosen = calls ? cfg.callTone : cfg.messageTone;
        if (!list.contains(chosen)) chosen = list.getFirst(); // nothing chosen yet, or the file is gone
        scroll = Math.min(scroll, maxScroll(list.size()));
        Draw.clip(g, 0, (int) LIST_Y, w, (int) LIST_END);
        Ui.group(g, LIST_Y - scroll, list.size(), ROW);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll + 10;
            String choice = list.get(i);
            String label = choice.startsWith(Ringtones.FILE) ? choice.substring(Ringtones.FILE.length())
                    : I18n.get("uphone.tones." + choice);
            Draw.text(g, Draw.fit(label, w - 66), 24, y, Ui.LABEL);
            if (choice.equals(chosen)) Draw.right(g, "✓", w - 24, y, Ui.BLUE);
        }
        g.disableScissor();

        // Where the own files go.
        String path = FabricLoader.getInstance().getGameDir().relativize(Library.ringtones()).toString().replace('\\', '/');
        Draw.centered(g, path, w / 2f, LIST_END + 8, Draw.shrink(path, 1, w - 16), Ui.SECONDARY);
        boolean quiet = cfg.silent || !cfg.sounds;
        String hint = I18n.get(quiet ? "uphone.tones.silent" : "uphone.tones.formats");
        Draw.centered(g, hint, w / 2f, LIST_END + 22, Draw.shrink(hint, 1, w - 16), quiet ? 0xFFFF9500 : Ui.SECONDARY);
        button(g, 12, "uphone.tones.open");
        button(g, w / 2f + 3, "uphone.tones.rescan");
    }

    private static void button(GuiGraphicsExtractor g, float x, String key) {
        float w = Phone.W / 2f - 15;
        Draw.roundRect(g, x, BUTTON_Y, w, 24, Ui.RADIUS, Ui.CELL);
        Draw.centered(g, Draw.fit(I18n.get(key), w - 8), x + w / 2, BUTTON_Y + 8, Ui.BLUE);
    }

    /** False when the back label was tapped: the page closes. */
    static boolean click(Phone phone, double mx, double my) {
        int w = Phone.W;
        if (my < TAB_Y) {
            if (mx >= 70) return true;
            Ringtones.stopPreview();
            phone.click();
            return false;
        }
        if (my < TAB_Y + TAB_H) {
            calls = mx < w / 2f;
            scroll = 0;
            Ringtones.stopPreview();
        } else if (my >= BUTTON_Y && my < BUTTON_Y + 24) {
            if (mx < w / 2f) Library.openFolder(Library.ringtones());
            else rescan();
        } else if (my >= LIST_Y && my < LIST_END) {
            List<String> list = choices();
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (i < 0 || i >= list.size()) return true;
            PhoneConfig cfg = PhoneConfig.get();
            if (calls) cfg.callTone = list.get(i);
            else cfg.messageTone = list.get(i);
            cfg.save();
            Ringtones.preview(calls, list.get(i));
            return true; // the tone is the answer, no click over it
        } else {
            return true;
        }
        phone.click();
        return true;
    }

    static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll(choices().size()), scroll - (float) amount * 24));
    }
}
