package dev.vlads.uphone.apps;

import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A menu that comes up from the bottom of the screen: a title, perhaps a row of faces, and a few rows to tap. */
final class Sheet {
    private static final float TOP = 24, FACES = 30, ROW = 27;

    private record Item(String label, int ink, boolean stays, Runnable run) {
    }

    private final Supplier<String> title;
    private final List<Item> items = new ArrayList<>();
    private String[] faces;
    private String chosen;
    private Consumer<String> onFace;

    Sheet(String title) {
        this(() -> title);
    }

    /** A title that changes while the sheet is up. */
    Sheet(Supplier<String> title) {
        this.title = title;
    }

    Sheet faces(String[] faces, String chosen, Consumer<String> onFace) {
        this.faces = faces;
        this.chosen = chosen;
        this.onFace = onFace;
        return this;
    }

    Sheet item(String label, Runnable run) {
        return item(label, Ui.LABEL, run);
    }

    Sheet item(String label, int ink, Runnable run) {
        items.add(new Item(label, ink, false, run));
        return this;
    }

    /** A row after which the sheet stays up. */
    Sheet step(String label, Runnable run) {
        items.add(new Item(label, Ui.BLUE, true, run));
        return this;
    }

    private static float width() {
        return Math.min(Phone.W - 16, 240);
    }

    private float height() {
        return TOP + (faces == null ? 0 : FACES) + (items.size() + 1) * ROW;
    }

    private static float x() {
        return (Phone.W - width()) / 2;
    }

    /** The lowest strip of the screen belongs to the phone itself, so the sheet ends above it. */
    private float y() {
        return Phone.H - 24 - height();
    }

    void draw(GuiGraphicsExtractor g, double mx, double my) {
        float w = width(), x = x(), y = y();
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0x80000000);
        Draw.roundRect(g, x, y, w, height(), 14, Ui.CELL);
        Draw.centered(g, Emoji.fit(title.get(), w - 16), x + w / 2, y + 9, Ui.SECONDARY);
        float at = y + TOP;
        if (faces != null) {
            float each = (w - 8) / faces.length;
            for (int i = 0; i < faces.length; i++) {
                float fx = x + 4 + i * each;
                boolean on = faces[i].equals(chosen);
                if (on || Draw.inside(mx, my, fx, at, each, FACES)) Draw.roundRect(g, fx + 1, at + 3, each - 2, FACES - 6, 8, Ui.TINT);
                Emoji.draw(g, faces[i], fx + (each - Emoji.width(faces[i])) / 2f, at + 11, 0xFFFFFFFF);
            }
            at += FACES;
        }
        for (Item i : items) {
            row(g, mx, my, x, at, w, i.label, i.ink);
            at += ROW;
        }
        row(g, mx, my, x, at, w, App.tr("uphone.msg.cancel"), Ui.BLUE);
    }

    private static void row(GuiGraphicsExtractor g, double mx, double my, float x, float y, float w, String label, int ink) {
        Draw.rect(g, x + 8, y, w - 16, 0.5f, Ui.SEPARATOR);
        if (Draw.inside(mx, my, x, y, w, ROW)) Draw.roundRect(g, x + 4, y + 2, w - 8, ROW - 4, 8, Ui.TINT);
        Draw.centered(g, Draw.fit(label, w - 16), x + w / 2, y + ROW / 2 - 4, ink);
    }

    /** A tap. False when the sheet is done with. */
    boolean click(double mx, double my) {
        float w = width(), x = x(), at = y() + TOP;
        if (!Draw.inside(mx, my, x, y(), w, height())) return false;
        if (faces != null) {
            if (my >= at && my < at + FACES) {
                int i = (int) ((mx - x - 4) / ((w - 8) / faces.length));
                if (i < 0 || i >= faces.length) return true;
                onFace.accept(faces[i]);
                return false;
            }
            at += FACES;
        }
        if (my < at) return true;
        int i = (int) ((my - at) / ROW);
        if (i >= items.size()) return false; // "cancel"
        Item item = items.get(i);
        item.run.run();
        return item.stays;
    }
}
