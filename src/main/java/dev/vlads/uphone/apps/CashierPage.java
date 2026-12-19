package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Cashier;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The cashier's part of the shop page ({@link ShopApp}), in one column. The seller names a cashier for ore, copies the
 * key and sets the rate here; the cashier puts the key in, and then takes ore and hands things over.
 */
final class CashierPage {
    private record Hit(float x, float y, float w, float h, Runnable run) {
    }

    private static final float TOP = 64, END = Phone.H - 14;
    private static final int RED = 0xFFFF3B30, GREEN = 0xFF34C759, ORANGE = 0xFFFF9500;

    private final TopupList asked = new TopupList();
    private final TextField name = new TextField(16), rate = new TextField(7), cost = new TextField(7);
    /** The list of prices for ore is open; the item whose price is being typed. */
    private boolean pricing;
    private String editing = "";
    private final List<Hit> hits = new ArrayList<>();
    private float scroll, y, bottom;
    /** The thing whose removal was tapped once: a second tap within three seconds does it. */
    private String armed = "";
    private long armedAt;
    /** What was on the clipboard when the key was asked for was no key. */
    private boolean noKey;

    void render(GuiGraphicsExtractor g, double mx, double my) {
        hits.clear();
        scroll = Math.max(0, Math.min(scroll, bottom - END));
        y = TOP - scroll;
        Draw.clip(g, 0, (int) TOP, Phone.W, (int) END);
        if (pricing) prices(g, mx, my);
        else if (Shop.seller()) seller(g, mx, my);
        else if (Cashier.on()) orders(g, mx, my);
        else enter(g, mx, my);
        g.disableScissor();
        bottom = y + scroll;
    }

    private static String tr(String key, Object... args) {
        return App.tr(key, args);
    }

    private void text(GuiGraphicsExtractor g, String words, int color) {
        y = Pocket.wrap(g, words, Phone.W / 2f, y, Phone.W - 24, color, true) + 8;
    }

    /** Only what is in view can be pressed. */
    private void hit(float x, float top, float w, float h, Runnable run) {
        if (top + h / 2 > TOP && top + h / 2 < END) hits.add(new Hit(x, top, w, h, run));
    }

    private void button(GuiGraphicsExtractor g, double mx, double my, float x, float top, float w, String label, int fill, Runnable run) {
        Pocket.button(g, mx, my, x, top, w, 22, label, fill, fill == Ui.TINT ? Ui.LABEL : 0xFFFFFFFF);
        hit(x, top, w, 22, run);
    }

    private void wide(GuiGraphicsExtractor g, double mx, double my, String label, int fill, Runnable run) {
        button(g, mx, my, 12, y, Phone.W - 24, label, fill, run);
        y += 30;
    }

    /** Runs on the second tap; the first only asks. */
    private void twice(String what, Runnable run) {
        if (armed(what)) {
            armed = "";
            run.run();
        } else {
            armed = what;
            armedAt = System.currentTimeMillis();
        }
    }

    private boolean armed(String what) {
        return what.equals(armed) && System.currentTimeMillis() - armedAt < 3000;
    }

    private void field(GuiGraphicsExtractor g, TextField field, float x, float w) {
        Draw.roundRect(g, x, y, w, 22, 8, Ui.CELL);
        field.render(g, x + 8, y + 7, w - 16, Ui.LABEL, Ui.SECONDARY);
        hit(x, y, w, 22, () -> field.focus(true));
    }

    // ---- the seller ----

    private void seller(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Cashier.Post post = Cashier.post();
        if (post == null) return;
        text(g, tr("uphone.cashier.about"), Ui.SECONDARY);
        boolean named = !post.nick().isEmpty();
        float h = named ? 70 : 24;
        Draw.roundRect(g, 12, y, w - 24, h, Ui.RADIUS, Ui.CELL);
        Draw.centered(g, Draw.fit(named ? post.nick() : tr("uphone.cashier.none"), w - 40), w / 2f, y + 8,
                named ? Ui.LABEL : Ui.SECONDARY);
        if (named) {
            String state = tr(post.on() ? "uphone.cashier.active" : "uphone.cashier.waiting");
            Draw.centered(g, Draw.fit(state, w - 32), w / 2f, y + 21, post.on() ? GREEN : ORANGE);
            String sold = tr("uphone.cashier.sold", post.sold(), post.ores());
            Draw.centered(g, Draw.fit(sold, w - 32), w / 2f, y + 34, Ui.SECONDARY);
            button(g, mx, my, 40, y + 44, w - 80, tr(armed("revoke") ? "uphone.cashier.revoke_sure" : "uphone.cashier.revoke"),
                    armed("revoke") ? RED : Ui.TINT, () -> twice("revoke", Cashier::revoke));
        }
        y += h + 10;

        if (!Cashier.madeKey().isEmpty()) {
            text(g, tr("uphone.cashier.key_ready", Cashier.madeFor()), Ui.LABEL);
            wide(g, mx, my, tr("uphone.cashier.copy"), Ui.BLUE, () -> {
                Minecraft.getInstance().keyboardHandler.setClipboard(Cashier.madeKey());
                armed = "copied";
                armedAt = System.currentTimeMillis();
            });
            text(g, tr(armed("copied") ? "uphone.cashier.copied" : "uphone.cashier.key_warning"),
                    armed("copied") ? GREEN : ORANGE);
        } else {
            name.placeholder = tr("uphone.cashier.nick");
            field(g, name, 12, w - 24);
            y += 28;
            boolean ready = Pocket.nick(name.value().strip()) && !name.value().strip().equalsIgnoreCase(Shop.SELLER);
            wide(g, mx, my, tr("uphone.cashier.issue"), ready ? Ui.BLUE : 0xFFC7C7CC, () -> {
                if (!ready || !Cashier.name(name.value().strip())) return;
                name.set("");
                unfocus();
            });
        }

        // The rate: so much money of the price is one piece of ore.
        String one = tr("uphone.cashier.one_ore"), money = tr("uphone.cashier.money");
        float boxW = 44, total = Draw.font().width(one) + boxW + Draw.font().width(money) + 12;
        float x = (w - total) / 2f;
        Draw.text(g, one, x, y + 7, Ui.LABEL);
        x += Draw.font().width(one) + 6;
        if (rate.focused()) {
            field(g, rate, x, boxW);
        } else {
            rate.set(String.valueOf(post.rate()));
            Draw.roundRect(g, x, y, boxW, 22, 8, Ui.CELL);
            Draw.centered(g, rate.value(), x + boxW / 2, y + 7, Ui.BLUE);
            hit(x, y, boxW, 22, () -> {
                rate.focus(true);
                rate.selectAll();
            });
        }
        Draw.text(g, money, x + boxW + 6, y + 7, Ui.LABEL);
        y += 30;
        wide(g, mx, my, tr("uphone.cashier.prices"), Ui.TINT, this::openPrices);
    }

    // ---- the prices for ore ----

    private void openPrices() {
        pricing = true;
        scroll = 0;
        unfocus();
    }

    /** Every item that is sold, each with its price for ore: either of the two who run the cashier may change it. */
    private void prices(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        wide(g, mx, my, tr("uphone.cashier.back"), Ui.TINT, () -> {
            pricing = false;
            scroll = 0;
            unfocus();
        });
        text(g, tr("uphone.cashier.prices_about"), Ui.SECONDARY);
        for (String item : Shop.giftable()) {
            boolean own = Cashier.ownPrice(item), on = item.equals(editing);
            Draw.roundRect(g, 8, y, w - 16, 26, 8, Ui.CELL);
            Draw.text(g, Draw.fit(SettingsApp.itemName(item), w - 112), 16, y + 9, Ui.LABEL);
            float bx = w - 84;
            Draw.roundRect(g, bx, y + 4, 44, 18, 7, on ? 0xFFD7E9FF : Ui.GROUP_BG);
            if (on) cost.render(g, bx + 5, y + 9, 36, Ui.LABEL, Ui.SECONDARY);
            else Draw.centered(g, String.valueOf(Cashier.orePrice(item)), bx + 22, y + 9, own ? Ui.BLUE : Ui.SECONDARY);
            hit(bx, y + 4, 44, 18, () -> {
                editing = item;
                cost.set(String.valueOf(Cashier.orePrice(item)));
                cost.focus(true);
                cost.selectAll();
            });
            if (own) {
                Draw.circle(g, w - 26, y + 13, 8, Ui.TINT);
                Draw.centered(g, "×", w - 25.5f, y + 9, Ui.LABEL);
                hit(w - 36, y + 3, 20, 20, () -> Cashier.setPrice(item, null));
            }
            y += 30;
        }
    }

    private void savePrice(String item, String value) {
        if (item.isEmpty() || !value.matches("[0-9]{1,7}")) return;
        int money = Math.min(1_000_000, Integer.parseInt(value));
        if (money >= 1 && money != Cashier.orePrice(item)) Cashier.setPrice(item, money);
    }

    // ---- the cashier ----

    private void enter(GuiGraphicsExtractor g, double mx, double my) {
        text(g, tr("uphone.cashier.how", Shop.SELLER), Ui.LABEL);
        wide(g, mx, my, tr("uphone.cashier.paste"), Ui.BLUE,
                () -> noKey = !Cashier.enter(Minecraft.getInstance().keyboardHandler.getClipboard()));
        if (noKey) text(g, tr("uphone.cashier.no_key"), RED);
        else if (Cashier.rejected()) text(g, tr("uphone.cashier.wrong_key"), RED);
    }

    private void orders(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        text(g, tr("uphone.cashier.take"), Ui.SECONDARY);
        List<Cashier.Order> orders = Cashier.orders();
        if (orders.isEmpty()) text(g, tr("uphone.shop.no_orders"), Ui.SECONDARY);
        for (Cashier.Order o : orders) {
            String key = o.nick() + " " + o.item();
            Draw.roundRect(g, 8, y, w - 16, 70, Ui.RADIUS, Ui.CELL);
            Draw.text(g, Draw.fit(o.nick(), w - 32), 16, y + 8, Ui.LABEL);
            Draw.text(g, Draw.fit(o.item().equals(Shop.PERSONAL) ? tr("uphone.personal.title") : SettingsApp.itemName(o.item()), w - 32),
                    16, y + 20, Ui.SECONDARY);
            Draw.text(g, Draw.fit(tr("uphone.cashier.ores", o.ores()), w - 32), 16, y + 32, Ui.BLUE);
            button(g, mx, my, 16, y + 44, w - 72, tr("uphone.shop.give"), GREEN, () -> Cashier.answer(o, true));
            button(g, mx, my, w - 50, y + 44, 34, "×", armed(key) ? RED : Ui.TINT, () -> twice(key, () -> Cashier.answer(o, false)));
            y += 76;
        }
        text(g, tr("uphone.topup.about"), Ui.SECONDARY);
        y = asked.render(g, y, Float.MAX_VALUE, false) + 6;
        wide(g, mx, my, tr("uphone.cashier.prices"), Ui.TINT, this::openPrices);
        wide(g, mx, my, tr(armed("forget") ? "uphone.cashier.forget_sure" : "uphone.cashier.forget"), armed("forget") ? RED : Ui.TINT,
                () -> twice("forget", Cashier::forget));
    }

    // ---- input ----

    boolean click(double mx, double my) {
        boolean typed = rate.focused();
        String value = rate.value();
        String item = editing, money = cost.value();
        unfocus();
        if (typed) save(value);
        savePrice(item, money);
        for (Hit h : hits) {
            if (!Draw.inside(mx, my, h.x(), h.y(), h.w(), h.h())) continue;
            h.run().run();
            return true;
        }
        return Cashier.on() && !Shop.seller() && !pricing && my > TOP && my < END && asked.click(mx, my);
    }

    private void save(String value) {
        if (value.matches("[0-9]{1,7}")) Cashier.setRate(Math.max(1, Math.min(1_000_000, Integer.parseInt(value))));
    }

    void scroll(double amount) {
        scroll -= (float) amount * 24; // kept in range where it is drawn
    }

    void unfocus() {
        name.focus(false);
        rate.focus(false);
        cost.focus(false);
        editing = "";
    }

    /** The page is left: a key just made is gone for good. */
    void left() {
        unfocus();
        pricing = false;
        name.set("");
        scroll = 0;
        armed = "";
        noKey = false;
        asked.left();
        Cashier.dropKey();
    }

    boolean typing() {
        return name.focused() || rate.focused() || cost.focused();
    }

    boolean key(KeyEvent event) {
        if (!typing()) return false;
        boolean enter = event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER;
        if (enter && cost.focused()) {
            savePrice(editing, cost.value());
            unfocus();
        } else if (enter && rate.focused()) {
            save(rate.value());
            unfocus();
        } else if (enter) {
            unfocus();
        } else {
            (cost.focused() ? cost : rate.focused() ? rate : name).key(event);
        }
        return true;
    }

    boolean chr(CharacterEvent event) {
        if (!typing()) return false;
        if (name.focused()) return name.chr(event);
        String c = event.codepointAsString(); // digits only
        return c.length() != 1 || c.charAt(0) < '0' || c.charAt(0) > '9' || (cost.focused() ? cost : rate).chr(event);
    }
}
