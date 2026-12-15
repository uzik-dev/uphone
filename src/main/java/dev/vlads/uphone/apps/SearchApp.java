package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Search: finds apps, saved contacts and notes by what is typed. It is not on the home screen itself; {@code Phone}
 * opens it on a quick swipe up from the bottom edge of the home screen (held a moment, that swipe opens the app
 * switcher instead) and on a long swipe down.
 */
public final class SearchApp extends App {
    private static final float TOP = 70, ROW = 34;
    private final TextField input = new TextField(40);
    /** What is listed: its text, what kind it is (0 app, 1 contact, 2 note) and the app it opens. */
    private record Hit(String text, int kind, App app) {
    }

    public SearchApp() {
        super("search");
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        input.set("");
        input.focus(true);
    }

    @Override
    public String title() {
        return I18n.get("uphone.search.title");
    }

    @Override
    public void unfocus() {
        input.focus(false);
    }

    @Override
    public boolean typing() {
        return input.focused();
    }

    private List<Hit> hits() {
        List<Hit> list = new ArrayList<>();
        String q = input.value().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return list;
        for (App a : Apps.all()) {
            if (a != this && Home.has(a) && a.title().toLowerCase(Locale.ROOT).contains(q)) list.add(new Hit(a.title(), 0, a));
        }
        for (PhoneConfig.Contact c : PhoneConfig.get().contacts) {
            if (c.shown().toLowerCase(Locale.ROOT).contains(q) || c.nick.toLowerCase(Locale.ROOT).contains(q)) {
                list.add(new Hit(c.shown(), 1, Apps.CONTACTS));
            }
        }
        if (Apps.NOTES instanceof NotesApp notes) {
            for (String t : notes.titles()) {
                if (t.toLowerCase(Locale.ROOT).contains(q)) list.add(new Hit(t, 2, Apps.NOTES));
            }
        }
        return list.size() > 9 ? list.subList(0, 9) : list;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.rect(g, 0, 0, w, Phone.H, Ui.GROUP_BG);
        Draw.roundRect(g, 12, Phone.STATUS + 10, w - 24, 26, 13, Ui.TINT);
        input.placeholder = I18n.get("uphone.search.hint"); // not in the constructor: the app is built before the language is loaded
        input.render(g, 24, Phone.STATUS + 16, w - 48, Ui.LABEL, Ui.SECONDARY);
        List<Hit> hits = hits();
        if (hits.isEmpty()) {
            if (!input.value().isBlank()) Draw.centered(g, I18n.get("uphone.search.none"), w / 2f, TOP + 20, Ui.SECONDARY);
            return;
        }
        Ui.group(g, TOP, hits.size(), ROW);
        for (int i = 0; i < hits.size(); i++) {
            Hit h = hits.get(i);
            float y = TOP + i * ROW;
            Draw.text(g, Draw.fit(h.text(), w - 100), 24, y + 12, Ui.LABEL);
            Draw.right(g, I18n.get("uphone.search.kind." + h.kind()), w - 24, y + 12, Ui.SECONDARY);
        }
    }

    @Override
    public boolean click(double mx, double my) {
        if (my < TOP) {
            input.focus(true);
            return true;
        }
        int i = (int) Math.floor((my - TOP) / ROW);
        List<Hit> hits = hits();
        if (i >= 0 && i < hits.size()) {
            input.focus(false);
            phone.openApp(hits.get(i).app(), null);
        }
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        return input.focused() && input.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return input.focused() && input.chr(event);
    }
}
