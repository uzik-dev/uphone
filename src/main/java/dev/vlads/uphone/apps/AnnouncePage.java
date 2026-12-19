package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Announce;
import dev.vlads.uphone.net.Casino;
import dev.vlads.uphone.net.Numbers;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/** The seller's page of {@link ShopApp}: a word that goes to every phone, and the prices and balances of spinning numbers. */
final class AnnouncePage {
    private static final int MAX = 300;
    private final TextField text = new TextField(MAX);
    private long sentAt;
    private boolean numbers, requests;
    private final TopupList asked = new TopupList();
    private static final String[] PLACES = {"neft", "spm"};
    private final TextField[] prices = {new TextField(7), new TextField(7)};
    private final TextField who = new TextField(16), amount = new TextField(9), cap = new TextField(6), rate = new TextField(6);
    private int place;
    private String note = "";
    private static final float TABS_Y = 60, BODY_Y = 94, WHO_Y = 204, AMOUNT_Y = 236, ACT_Y = 270, CAP_Y = 350;

    private void tabs(GuiGraphicsExtractor g) {
        int w = Phone.W;
        float third = (w - 24) / 3f;
        String[] keys = {"uphone.announce.tab", "uphone.spin.tab", "uphone.topup.tab"};
        for (int i = 0; i < 3; i++) {
            boolean on = i == (requests ? 2 : numbers ? 1 : 0);
            Draw.roundRect(g, 12 + i * third, TABS_Y, third, 24, 10, on ? Ui.BLUE : Ui.CELL);
            String label = App.tr(keys[i]);
            int open = Numbers.topups().size() + dev.vlads.uphone.net.Casino.withdrawals().size();
            if (i == 2 && open > 0) label += " " + open;
            Draw.centered(g, Draw.fit(label, third - 6), 12 + i * third + third / 2, TABS_Y + 8, on ? 0xFFFFFFFF : Ui.LABEL);
        }
    }

    private void field(GuiGraphicsExtractor g, TextField f, float x, float y, float w) {
        Draw.roundRect(g, x, y, w, 26, 13, Ui.CELL);
        f.render(g, x + 10, y + 9, w - 20, Ui.LABEL, Ui.SECONDARY);
    }

    private void renderNumbers(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Draw.text(g, App.tr("uphone.spin.prices"), 16, BODY_Y, Ui.SECONDARY);
        for (int i = 0; i < 2; i++) {
            float y = BODY_Y + 14 + i * 34;
            Draw.text(g, PLACES[i], 16, y + 9, Ui.LABEL);
            prices[i].placeholder = String.valueOf(Numbers.cost(PLACES[i]));
            field(g, prices[i], 56, y, 76);
            Draw.roundRect(g, 140, y, 48, 26, 13, Ui.BLUE);
            Draw.centered(g, "OK", 164, y + 9, 0xFFFFFFFF);
        }
        Draw.text(g, App.tr("uphone.spin.balances"), 16, WHO_Y - 14, Ui.SECONDARY);
        who.placeholder = App.tr("uphone.spin.nick");
        field(g, who, 12, WHO_Y, w - 24);
        amount.placeholder = App.tr("uphone.spin.amount");
        field(g, amount, 12, AMOUNT_Y, 90);
        Draw.roundRect(g, 110, AMOUNT_Y, w - 122, 26, 13, Ui.CELL);
        Draw.centered(g, PLACES[place], 110 + (w - 122) / 2f, AMOUNT_Y + 9, Ui.BLUE);
        float third = (w - 24 - 8) / 3f;
        String[] labels = {"uphone.spin.add", "uphone.spin.take", "uphone.spin.look"};
        int[] colors = {0xFF29B34A, 0xFFFF3B30, Ui.BLUE};
        for (int i = 0; i < 3; i++) {
            Draw.roundRect(g, 12 + i * (third + 4), ACT_Y, third, 26, 13, colors[i]);
            Draw.centered(g, Draw.fit(App.tr(labels[i]), (int) third - 6), 12 + i * (third + 4) + third / 2, ACT_Y + 9, 0xFFFFFFFF);
        }
        if (!Numbers.checked().isEmpty()) Draw.centered(g, Draw.fit(Numbers.checked(), w - 24), w / 2f, ACT_Y + 40, Ui.LABEL);
        if (!note.isEmpty()) Draw.centered(g, Draw.fit(App.tr(note), w - 24), w / 2f, ACT_Y + 56, 0xFFFF9500);
        // The casino's top bet on the server picked above; 0 shuts it there.
        Draw.text(g, Draw.fit(App.tr("uphone.casino.seller", Casino.top(Casino.UZHI), Casino.rate()), w - 24), 16, CAP_Y - 12, Ui.SECONDARY);
        cap.placeholder = App.tr("uphone.casino.topfield");
        field(g, cap, 12, CAP_Y, 64);
        Draw.roundRect(g, 80, CAP_Y, 24, 26, 13, Ui.BLUE);
        Draw.centered(g, "OK", 92, CAP_Y + 9, 0xFFFFFFFF);
        rate.placeholder = App.tr("uphone.casino.ratefield");
        field(g, rate, 112, CAP_Y, 52);
        Draw.roundRect(g, 168, CAP_Y, 24, 26, 13, Ui.BLUE);
        Draw.centered(g, "OK", 180, CAP_Y + 9, 0xFFFFFFFF);
    }

    private boolean clickNumbers(double mx, double my) {
        int w = Phone.W;
        note = "";
        for (int i = 0; i < 2; i++) {
            float y = BODY_Y + 14 + i * 34;
            prices[i].focus(Draw.inside(mx, my, 56, y, 76, 26));
            if (Draw.inside(mx, my, 140, y, 48, 26)) {
                long p = digits(prices[i].value());
                if (p < 0 || !Numbers.setSpinPrice(PLACES[i], p)) note = "uphone.spin.bad";
                else prices[i].set("");
                return true;
            }
        }
        cap.focus(Draw.inside(mx, my, 12, CAP_Y, 64, 26));
        rate.focus(Draw.inside(mx, my, 112, CAP_Y, 52, 26));
        if (Draw.inside(mx, my, 80, CAP_Y, 24, 26)) {
            long top = digits(cap.value());
            if (top < 0 || top > 100_000 || !Casino.setTop(top)) note = "uphone.spin.bad";
            else cap.set("");
            return true;
        }
        if (Draw.inside(mx, my, 168, CAP_Y, 24, 26)) {
            long r = digits(rate.value());
            if (r < 0 || r > 100_000 || !Casino.setRate(r)) note = "uphone.spin.bad";
            else rate.set("");
            return true;
        }
        who.focus(Draw.inside(mx, my, 12, WHO_Y, w - 24, 26));
        amount.focus(Draw.inside(mx, my, 12, AMOUNT_Y, 90, 26));
        if (Draw.inside(mx, my, 110, AMOUNT_Y, w - 122, 26)) {
            place = 1 - place;
            return true;
        }
        float third = (w - 24 - 8) / 3f;
        for (int i = 0; i < 3; i++) {
            if (!Draw.inside(mx, my, 12 + i * (third + 4), ACT_Y, third, 26)) continue;
            long sum = i == 2 ? 0 : digits(amount.value());
            String nick = who.value().strip();
            if (sum < 0 || !nick.matches("[A-Za-z0-9_]{1,16}") || (i != 2 && sum == 0)) note = "uphone.spin.bad";
            else Numbers.addBalance(PLACES[place], nick, i == 1 ? -sum : sum);
            return true;
        }
        return prices[0].focused() || prices[1].focused() || who.focused() || amount.focused() || cap.focused() || rate.focused();
    }

    /** A whole number of up to nine digits, or -1. */
    private static long digits(String text) {
        String t = text.strip();
        return t.matches("[0-9]{1,9}") ? Long.parseLong(t) : -1;
    }

    void render(GuiGraphicsExtractor g) {
        tabs(g);
        if (requests) {
            Draw.text(g, App.tr("uphone.topup.about"), 16, BODY_Y - 4, Ui.SECONDARY);
            asked.render(g, BODY_Y + 12, Phone.H - 20, true);
            return;
        }
        if (numbers) {
            renderNumbers(g);
            return;
        }
        int w = Phone.W;
        float y = BODY_Y;
        Pocket.wrap(g, App.tr("uphone.announce.about"), w / 2f, y, w - 24, Ui.SECONDARY, true);
        y += 40;
        Draw.roundRect(g, 12, y, w - 24, 26, 13, Ui.CELL);
        text.placeholder = App.tr("uphone.announce.hint");
        text.render(g, 22, y + 9, w - 44, Ui.LABEL, Ui.SECONDARY);
        Draw.right(g, text.value().length() + "/" + MAX, w - 16, y + 31, Ui.SECONDARY);
        y += 44;
        boolean ready = !text.value().isBlank();
        Draw.roundRect(g, 12, y, w - 24, 26, 13, ready ? Ui.BLUE : 0xFFC7C7CC);
        Draw.centered(g, App.tr("uphone.announce.send"), w / 2f, y + 9, 0xFFFFFFFF);
        y += 38;
        if (Announce.reached() >= 0 && System.currentTimeMillis() - sentAt < 20_000) {
            Draw.centered(g, Draw.fit(App.tr("uphone.announce.reached", Announce.reached()), w - 24), w / 2f, y, 0xFF34C759);
        }
    }

    boolean click(double mx, double my) {
        int w = Phone.W;
        if (Draw.inside(mx, my, 12, TABS_Y, w - 24, 24)) {
            int tab = (int) Math.min(2, (mx - 12) / ((w - 24) / 3f));
            numbers = tab == 1;
            requests = tab == 2;
            if (numbers) Casino.refresh();
            cap.focus(false);
            rate.focus(false);
            text.focus(false);
            for (TextField f : prices) f.focus(false);
            who.focus(false);
            amount.focus(false);
            asked.left();
            return true;
        }
        if (requests) return asked.click(mx, my);
        if (numbers) return clickNumbers(mx, my);
        float field = BODY_Y + 40;
        text.focus(Draw.inside(mx, my, 12, field, w - 24, 26));
        if (Draw.inside(mx, my, 12, field + 44, w - 24, 26)) {
            send();
            return true;
        }
        return text.focused();
    }

    private void send() {
        String value = text.value().strip();
        if (value.isEmpty() || !Announce.send(value)) return;
        sentAt = System.currentTimeMillis();
        text.set("");
        text.focus(false);
    }

    void left() {
        text.focus(false);
        for (TextField f : prices) f.focus(false);
        who.focus(false);
        amount.focus(false);
        cap.focus(false);
        rate.focus(false);
        asked.left();
        Announce.forget();
    }

    private TextField focused() {
        if (requests) return null;
        if (!numbers) return text;
        for (TextField f : prices) if (f.focused()) return f;
        return who.focused() ? who : amount.focused() ? amount : cap.focused() ? cap : rate.focused() ? rate : null;
    }

    boolean typing() {
        TextField f = focused();
        return f != null && f.focused();
    }

    boolean key(KeyEvent event) {
        TextField f = focused();
        if (f == null) return false;
        if (f == text && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            send();
            return true;
        }
        return f.key(event);
    }

    boolean chr(CharacterEvent event) {
        TextField f = focused();
        return f != null && f.chr(event);
    }
}
