package dev.vlads.uphone.apps;

import dev.vlads.uphone.net.Casino;
import dev.vlads.uphone.net.Numbers;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;

/**
 * The requests of players who say they paid and ask for it on their balance, for the seller and the cashier. A yes
 * needs two taps within three seconds, so that a slip of the finger does not put money on a balance; a no is one tap.
 */
final class TopupList {
    private record Hit(float x, float y, float w, float h, Numbers.Topup topup, boolean ok) {
    }

    private static final float ROW = 34;
    private static final int GREEN = 0xFF34C759, RED = 0xFFFF3B30;

    private final List<Hit> hits = new ArrayList<>();
    private int armed = -1;
    private long armedAt;

    /** Draws the requests from {@code y} on, at most as many as fit above {@code limit}; returns where it ended. */
    float render(GuiGraphicsExtractor g, float y, float limit, boolean both) {
        hits.clear();
        int w = Phone.W;
        List<Numbers.Topup> list = new ArrayList<>(Casino.withdrawals());
        list.addAll(Numbers.topups());
        if (!both) list = list.stream().filter(t -> t.place().equals("spm")).toList();
        if (list.isEmpty()) {
            Draw.centered(g, Draw.fit(App.tr("uphone.topup.none"), w - 24), w / 2f, y + 6, Ui.SECONDARY);
            return y + 24;
        }
        int shown = (int) Math.max(1, Math.floor((limit - y) / ROW));
        for (int i = 0; i < Math.min(shown, list.size()); i++) {
            Numbers.Topup t = list.get(i);
            Draw.roundRect(g, 8, y, w - 16, ROW - 4, 8, Ui.CELL);
            Draw.text(g, Draw.fit(t.nick(), w - 128), 16, y + 5, Ui.LABEL);
            Draw.text(g, Draw.fit(App.tr(t.out() ? "uphone.casino.wd.row" : "uphone.topup.row", t.amount(), App.tr("uphone.spin.cur." + t.place())), w - 128), 16, y + 17, t.out() ? 0xFFFF9500 : Ui.BLUE);
            boolean sure = armed == key(t) && System.currentTimeMillis() - armedAt < 3000;
            float yes = w - 86;
            Draw.roundRect(g, yes, y + 5, 48, 20, 8, sure ? RED : GREEN);
            Draw.centered(g, Draw.fit(App.tr(sure ? "uphone.topup.sure" : "uphone.topup.yes"), 44), yes + 24, y + 11, 0xFFFFFFFF);
            hits.add(new Hit(yes, y + 5, 48, 20, t, true));
            Draw.roundRect(g, w - 34, y + 5, 22, 20, 8, Ui.TINT);
            Draw.centered(g, "×", w - 23, y + 10, Ui.LABEL);
            hits.add(new Hit(w - 34, y + 5, 22, 20, t, false));
            y += ROW;
        }
        if (list.size() > shown) {
            Draw.centered(g, Draw.fit(App.tr("uphone.topup.more", list.size() - shown), w - 24), w / 2f, y + 2, Ui.SECONDARY);
            y += 14;
        }
        return y;
    }

    boolean click(double mx, double my) {
        for (Hit h : hits) {
            if (!Draw.inside(mx, my, h.x(), h.y(), h.w(), h.h())) continue;
            if (!h.ok()) {
                Numbers.answerTopup(h.topup(), false);
            } else if (armed == key(h.topup()) && System.currentTimeMillis() - armedAt < 3000) {
                armed = -1;
                Numbers.answerTopup(h.topup(), true);
            } else {
                armed = key(h.topup());
                armedAt = System.currentTimeMillis();
            }
            return true;
        }
        return false;
    }

    /** A top-up and a withdrawal can have the same number: the second kind is kept apart by its sign. */
    private static int key(Numbers.Topup t) {
        return t.out() ? -t.id() : t.id();
    }

    void left() {
        armed = -1;
    }
}
