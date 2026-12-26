package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * Settings → streamer mode → own words: a box to add one, and the list with a cross to remove each; or our starting
 * list, to read. The words are starred until "show" is tapped, since this page may be on a stream too.
 */
public final class CensorPage {
    private static final float FIELD_Y = 62, FIELD_H = 24, LIST_Y = 94, ROW = 26, LIST_END = Phone.H - 46;
    private static final int LIMIT = 200;
    private static final TextField field = new TextField(40);
    private static float scroll;
    private static boolean revealed;
    /** The starting list is on the page, not the player's own words: nothing to add or remove. */
    private static boolean builtin;

    private CensorPage() {
    }

    public static void open(boolean ours) {
        builtin = ours;
        scroll = 0;
        revealed = false;
        field.set("");
    }

    public static void close() {
        field.focus(false);
        revealed = false;
    }

    public static boolean typing() {
        return field.focused();
    }

    private static java.util.List<String> words() {
        if (!builtin) return PhoneConfig.get().censorWords;
        // A mark in front tells the matcher how to look for the word; it is not part of it.
        return java.util.Arrays.stream(CensorWords.BANNED).map(s -> "=*+".indexOf(s.charAt(0)) >= 0 ? s.substring(1) : s)
                .distinct().toList();
    }

    private static float listY() {
        return builtin ? FIELD_Y : LIST_Y;
    }

    private static float maxScroll() {
        return Math.max(0, words().size() * ROW - (LIST_END - listY()));
    }

    public static void render(GuiGraphicsExtractor g) {
        var words = words();
        float top = listY();
        int w = Phone.W;
        Draw.text(g, I18n.get("uphone.msg.cancel"), 12, Phone.STATUS + 8, Style.accent());
        String title = I18n.get(builtin ? "uphone.censor.builtin" : "uphone.censor.words");
        Draw.centered(g, title, w / 2f, Phone.STATUS + 22, Draw.shrink(title, 1, w - 12), Style.text());
        if (!builtin) {
            Style.card(g, 12, FIELD_Y, w - 62, FIELD_H);
            field.placeholder = I18n.get("uphone.censor.new");
            field.render(g, 22, FIELD_Y + 8, w - 82, Style.text(), Style.faint());
            Style.card(g, w - 44, FIELD_Y, 32, FIELD_H);
            Draw.centered(g, "+", w - 28, FIELD_Y + 8, Style.accent());
        }

        scroll = Math.max(0, Math.min(maxScroll(), scroll));
        if (words.isEmpty()) {
            String none = I18n.get("uphone.censor.empty");
            Draw.centered(g, none, w / 2f, top + 10, Draw.shrink(none, 1, w - 16), Style.faint());
        } else {
            Draw.clip(g, 0, (int) top, w, (int) LIST_END);
            Style.card(g, 12, top - scroll, w - 24, words.size() * ROW);
            // Shown words are shown as they are: the streamer mode would otherwise star them again.
            if (revealed) Censor.typing(true);
            for (int i = 0; i < words.size(); i++) {
                float y = top + i * ROW - scroll + 9;
                if (y < top - ROW || y > LIST_END) continue;
                String word = revealed ? words.get(i) : "*".repeat(words.get(i).codePointCount(0, words.get(i).length()));
                Draw.text(g, Draw.fit(word, w - 74), 24, y, Style.text());
                if (!builtin) Draw.centered(g, "✕", w - 28, y, 0xFFFF3B30);
            }
            if (revealed) Censor.typing(false);
            g.disableScissor();
        }
        Style.card(g, 12, LIST_END + 10, w - 24, 24);
        Draw.centered(g, Draw.fit(I18n.get(revealed ? "uphone.censor.hide" : "uphone.censor.show"), w - 32), w / 2f,
                LIST_END + 18, Style.accent());
    }

    private static void add() {
        String word = field.value().strip();
        PhoneConfig cfg = PhoneConfig.get();
        if (word.isEmpty()) return;
        if (cfg.censorWords.size() < LIMIT && cfg.censorWords.stream().noneMatch(word::equalsIgnoreCase)) {
            cfg.censorWords.addFirst(word);
            cfg.save();
            Censor.changed();
            scroll = 0;
        }
        field.set("");
    }

    /** False when the back label was tapped: the page closes. */
    public static boolean click(Phone phone, double mx, double my) {
        int w = Phone.W;
        boolean onField = !builtin && my >= FIELD_Y && my < FIELD_Y + FIELD_H && mx < w - 46;
        field.focus(onField);
        if (my < FIELD_Y - 4) {
            if (mx >= 70) return true;
            close();
            phone.click();
            return false;
        }
        if (!builtin && my >= FIELD_Y && my < FIELD_Y + FIELD_H && mx >= w - 46) {
            add();
        } else if (my >= LIST_END + 10 && my < LIST_END + 34) {
            revealed = !revealed;
        } else if (!builtin && my >= LIST_Y && my < LIST_END && mx >= w - 44) {
            PhoneConfig cfg = PhoneConfig.get();
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (i < 0 || i >= cfg.censorWords.size()) return true;
            cfg.censorWords.remove(i);
            cfg.save();
            Censor.changed();
        } else if (!onField) {
            return true;
        }
        phone.click();
        return true;
    }

    public static void scroll(double amount) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (float) amount * 24));
    }

    public static boolean chr(CharacterEvent event) {
        return field.chr(event);
    }

    /** True when the key was used by the box. */
    public static boolean key(KeyEvent event) {
        if (!field.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) add();
        else field.key(event);
        return event.key() != InputConstants.KEY_ESCAPE;
    }
}
