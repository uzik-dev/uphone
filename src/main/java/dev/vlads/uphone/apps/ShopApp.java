package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Avatars;
import dev.vlads.uphone.net.Cashier;
import dev.vlads.uphone.net.Numbers;
import dev.vlads.uphone.net.Personal;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneStyle;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The seller's own page, opened from Settings: prices of cases, taking them out of the shop, numbers to sell,
 * players' pictures for a case of their own, and waiting purchases. The relay takes changes from the seller only.
 * On the open Duo the lists have two columns, and the form for a number stands beside the numbers.
 *
 * <p>The cashier for ore ({@link Cashier}) opens it too, and finds there nothing but their own orders.
 */
public class ShopApp extends App {
    private enum Tab {CASES, NUMBERS, PERSONAL, ORDERS}

    private static final float TAB_Y = 62, LIST_Y = 88, END = Phone.H - 26, CASHIER_ROW = 28;
    private static final float CASE_ROW = 38, NUMBER_ROW = 28, ASK_ROW = 100, ORDER_ROW = 52, FORM_H = 130;
    private static final int RED = 0xFFFF3B30, GREEN = 0xFF34C759, GREY = Ui.TINT;
    /** What a new request's price starts at: a charm from a picture is the dearest thing sold. */
    private static final int PERSONAL_PRICE = 500, CHARM_PRICE = 1000, STICKER_PRICE = 200;

    /** A waiting picture: for a case, a charm or a sticker. */
    private record Request(Personal of, Personal.Ask ask) {
        String key() {
            return (of == Personal.CHARM ? "h " : of == Personal.STICKER ? "s " : "c ") + ask.nick();
        }

        int usual() {
            return of == Personal.CHARM ? CHARM_PRICE : of == Personal.STICKER ? STICKER_PRICE : PERSONAL_PRICE;
        }
    }

    private static List<Request> requests() {
        List<Request> all = new ArrayList<>();
        for (Personal p : List.of(Personal.CASE, Personal.CHARM, Personal.STICKER)) p.asks().forEach(a -> all.add(new Request(p, a)));
        return all;
    }

    private final CashierPage cashier = new CashierPage();
    private final AnnouncePage announce = new AnnouncePage();
    /** The seller is on the page that sends a word to every phone. */
    private boolean announcing;
    /** The seller is on the page of the cashier for ore, under the orders. */
    private boolean posting;
    private Tab tab = Tab.CASES;
    private float scroll;
    /** The price being typed: a case "c7" or a request's nick; empty while none. */
    private String editing = "";
    private final TextField price = new TextField(7), number = new TextField(Numbers.MAX_DIGITS), numberPrice = new TextField(7),
            giveTo = new TextField(16);
    /** Prices typed for requests, by nick. */
    private final Map<String, Integer> asked = new HashMap<>();
    /** The thing whose removal was tapped once: a second tap within three seconds does it. */
    private String armed = "";
    private long armedAt;
    /** Lists as last drawn: a click means the row that was seen. */
    private List<PhoneStyle.Case> cases = List.of();
    private List<Numbers.Cool> numbers = List.of();
    private List<Request> asks = List.of();
    private List<Shop.Order> orders = List.of();

    public ShopApp() {
        super("shop");
    }

    @Override
    public Identifier icon() {
        return Apps.SETTINGS.icon();
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void hidden() {
        unfocus();
        scroll = 0;
        armed = "";
        posting = false;
        cashier.left();
        announce.left();
        announcing = false;
    }

    @Override
    public void unfocus() {
        editing = "";
        price.focus(false);
        number.focus(false);
        numberPrice.focus(false);
        giveTo.focus(false);
        cashier.unfocus();
    }

    @Override
    public boolean typing() {
        return price.focused() || number.focused() || numberPrice.focused() || giveTo.focused() || cashier.typing() || announcing && announce.typing();
    }

    /** The page on screen is the cashier's one, of either side. */
    private boolean cashierPage() {
        return Shop.seller() ? posting : Cashier.here();
    }

    /** Where the single column of the cashier's page starts: the middle of the open Duo. */
    private static float cashierLeft() {
        return (Phone.W - columnWidth()) / 2f;
    }

    private static boolean online() {
        return Relay.status() == Relay.Status.ONLINE;
    }

    private boolean armed(String what) {
        return what.equals(armed) && System.currentTimeMillis() - armedAt < 3000;
    }

    private float listTop() {
        if (tab == Tab.ORDERS && Cashier.post() != null) return LIST_Y + CASHIER_ROW;
        return tab == Tab.NUMBERS && !Ui.broad() ? LIST_Y + FORM_H : LIST_Y;
    }

    private int columns() {
        return Ui.broad() && tab != Tab.NUMBERS ? 2 : 1;
    }

    /** The width of one column of the list, and of the number form. */
    private static int columnWidth() {
        return Ui.broad() ? Phone.W / 2 : Phone.W;
    }

    /** Where the first column of the list starts: the numbers of the open Duo are on its right half. */
    private float listLeft() {
        return tab == Tab.NUMBERS && Ui.broad() ? Phone.W / 2f : 0;
    }

    private float contentHeight() {
        int columns = columns();
        return switch (tab) {
            case CASES -> (cases.size() + columns - 1) / columns * CASE_ROW;
            case NUMBERS -> numbers.size() * NUMBER_ROW;
            case PERSONAL -> (asks.size() + columns - 1) / columns * ASK_ROW;
            case ORDERS -> (orders.size() + columns - 1) / columns * ORDER_ROW;
        };
    }

    private interface Cell {
        void draw(int i, float y);
    }

    /** The rows in sight, each drawn in its column as if that were the whole screen. */
    private void each(GuiGraphicsExtractor g, float top, int count, float height, Cell cell) {
        int columns = columns(), width = columnWidth();
        float left = listLeft();
        for (int i = 0; i < count; i++) {
            float y = top + i / columns * height - scroll;
            if (y < top - height || y > END) continue;
            int n = i;
            Ui.column(g, left + i % columns * width, width, () -> cell.draw(n, y));
        }
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int W = Phone.W;
        Draw.text(g, "< " + (posting || announcing ? tr("uphone.admin.title") : Apps.SETTINGS.title()), 12, Phone.STATUS + 8, Ui.BLUE);
        if (Shop.seller() && !posting && !announcing) Draw.right(g, tr("uphone.announce.open"), W - 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr(posting ? "uphone.cashier.post" : Shop.seller() ? "uphone.admin.title" : "uphone.cashier.title"),
                W / 2f, Phone.STATUS + 22, Ui.LABEL);
        if (!online() || !Shop.seller() && !Cashier.here()) {
            String why = tr(online() ? "uphone.cashier.away" : "uphone.settings.offline");
            Draw.centered(g, Draw.fit(why, W - 12), W / 2f, 200, 0xFFFF9500);
            return;
        }
        if (announcing && Shop.seller()) {
            Ui.column(g, cashierLeft(), columnWidth(), () -> announce.render(g));
            return;
        }
        if (cashierPage()) {
            Ui.column(g, cashierLeft(), columnWidth(), () -> cashier.render(g, mx - cashierLeft(), my));
            return;
        }
        Draw.roundRect(g, 6, TAB_Y, W - 12, 20, 8, GREY);
        float width = (W - 16) / 4f;
        for (Tab t : Tab.values()) {
            float x = 8 + t.ordinal() * width;
            if (t == tab) Draw.roundRect(g, x, TAB_Y + 2, width, 16, 6, Ui.CELL);
            Draw.centered(g, Draw.fit(tr("uphone.admin.tab." + t.name().toLowerCase(java.util.Locale.ROOT)), width - 2),
                    x + width / 2, TAB_Y + 6, Ui.LABEL);
            int waiting = t == Tab.PERSONAL ? requests().size() : t == Tab.ORDERS ? Shop.orders().size() : 0;
            if (waiting > 0) Draw.circle(g, x + width - 3, TAB_Y + 3, 3, RED);
        }
        cases = new ArrayList<>(List.of(PhoneStyle.Case.values())).stream()
                .filter(c -> c != PhoneStyle.Case.NONE && c != PhoneStyle.Case.PERSONAL).toList();
        numbers = Numbers.cool();
        asks = requests();
        orders = Shop.orders();
        if (tab == Tab.ORDERS && Cashier.post() != null) {
            Draw.roundRect(g, 8, LIST_Y, W - 16, CASHIER_ROW - 4, Ui.RADIUS, Ui.CELL);
            String who = Cashier.post().nick();
            String label = who.isEmpty() ? tr("uphone.cashier.post") : tr("uphone.cashier.post_of", who);
            Draw.text(g, Draw.fit(label, W - 40), 16, LIST_Y + 8, Ui.BLUE);
            Draw.right(g, ">", W - 16, LIST_Y + 8, Ui.SECONDARY);
        }
        float top = listTop();
        scroll = Math.max(0, Math.min(scroll, contentHeight() - (END - top)));
        if (tab == Tab.NUMBERS) Ui.column(g, 0, columnWidth(), () -> form(g));
        Draw.clip(g, 0, (int) top, W, (int) END);
        switch (tab) {
            case CASES -> drawCases(g, top);
            case NUMBERS -> drawNumbers(g, top);
            case PERSONAL -> drawAsks(g, top);
            case ORDERS -> drawOrders(g, top);
        }
        g.disableScissor();
        String hint = typing() ? "uphone.admin.hint_enter" : tab == Tab.CASES ? "uphone.admin.hint_cases" : "";
        if (!hint.isEmpty()) Draw.centered(g, Draw.fit(tr(hint), W - 12), W / 2f, END + 5, Ui.SECONDARY);
    }

    private void priceBox(GuiGraphicsExtractor g, float x, float y, float w, String key, int value) {
        boolean on = editing.equals(key);
        Draw.roundRect(g, x, y, w, 18, 7, on ? 0xFFD7E9FF : Ui.GROUP_BG);
        if (on) price.render(g, x + 6, y + 5, w - 8, Ui.LABEL, Ui.SECONDARY);
        else Draw.centered(g, String.valueOf(value), x + w / 2, y + 5, Ui.BLUE);
    }

    private void drawCases(GuiGraphicsExtractor g, float top) {
        each(g, top, cases.size(), CASE_ROW, (i, y) -> {
            int W = Phone.W;
            PhoneStyle.Case c = cases.get(i);
            String item = "c" + c.ordinal();
            boolean gone = Shop.gone(item);
            Draw.roundRect(g, 6, y + 1, W - 12, CASE_ROW - 3, Ui.RADIUS, Ui.CELL);
            SettingsApp.caseSwatch(g, c, 12, y + 2);
            Draw.text(g, Draw.fit(tr("uphone.case." + c.name().toLowerCase(java.util.Locale.ROOT)), 82), 40, y + (gone ? 8 : 14),
                    gone ? Ui.SECONDARY : Ui.LABEL);
            if (gone) Draw.text(g, tr("uphone.admin.removed"), 40, y + 21, RED);
            priceBox(g, 126, y + 9, 40, item, Shop.price(item));
            Draw.circle(g, W - 18, y + CASE_ROW / 2, 9, gone ? GREEN : armed(item) ? RED : GREY);
            Draw.centered(g, gone ? "+" : "×", W - 17.5f, y + CASE_ROW / 2 - 4, gone || armed(item) ? 0xFFFFFFFF : Ui.LABEL);
        });
    }

    private void form(GuiGraphicsExtractor g) {
        int W = Phone.W;
        number.placeholder = tr("uphone.admin.number_hint");
        numberPrice.placeholder = tr("uphone.admin.price_hint");
        Draw.roundRect(g, 8, LIST_Y, W - 16, 20, 8, Ui.CELL);
        number.render(g, 16, LIST_Y + 6, W - 32, Ui.LABEL, Ui.SECONDARY);
        Draw.roundRect(g, 8, LIST_Y + 24, W - 16, 20, 8, Ui.CELL);
        numberPrice.render(g, 16, LIST_Y + 30, W - 32, Ui.LABEL, Ui.SECONDARY);
        Draw.roundRect(g, 8, LIST_Y + 48, W - 16, 22, 9, !number.value().isEmpty() && !numberPrice.value().isEmpty()
                ? Ui.BLUE : 0xFFC7C7CC);
        Draw.centered(g, tr("uphone.admin.create"), W / 2f, LIST_Y + 55, 0xFFFFFFFF);
        // Giving the number typed above to a player, for nothing.
        giveTo.placeholder = tr("uphone.admin.give_hint");
        Draw.roundRect(g, 8, LIST_Y + 76, W - 16, 20, 8, Ui.CELL);
        giveTo.render(g, 16, LIST_Y + 82, W - 32, Ui.LABEL, Ui.SECONDARY);
        Draw.roundRect(g, 8, LIST_Y + 100, W - 16, 22, 9, !number.value().isEmpty() && !giveTo.value().isBlank()
                ? GREEN : 0xFFC7C7CC);
        Draw.centered(g, tr("uphone.admin.give"), W / 2f, LIST_Y + 107, 0xFFFFFFFF);
    }

    private void drawNumbers(GuiGraphicsExtractor g, float top) {
        each(g, top, numbers.size(), NUMBER_ROW, (i, y) -> {
            int W = Phone.W;
            String num = numbers.get(i).number();
            Numbers.State state = Numbers.state(num);
            Draw.roundRect(g, 6, y + 1, W - 12, NUMBER_ROW - 3, 8, Ui.CELL);
            String shown = Numbers.format(num), cost = String.valueOf(Shop.price("n" + num));
            Draw.text(g, shown, 14, y + 10, Draw.shrink(shown, 1, 106 - Draw.font().width(cost)),
                    state == Numbers.State.TAKEN ? Ui.SECONDARY : Ui.LABEL);
            Draw.right(g, cost, 126, y + 10, Ui.BLUE);
            if (state == Numbers.State.TAKEN) Draw.text(g, tr("uphone.number.taken"), 132, y + 10, RED);
            else if (state == Numbers.State.MINE) Draw.text(g, tr("uphone.number.yours"), 132, y + 10, GREEN);
            if (!Shop.extra(num)) return; // the nine built in stay
            Draw.circle(g, W - 18, y + NUMBER_ROW / 2, 8, armed(num) ? RED : GREY);
            Draw.centered(g, "×", W - 17.5f, y + NUMBER_ROW / 2 - 4, armed(num) ? 0xFFFFFFFF : Ui.LABEL);
        });
    }

    private void drawAsks(GuiGraphicsExtractor g, float top) {
        if (asks.isEmpty()) Draw.centered(g, tr("uphone.admin.no_asks"), Phone.W / 2f, 180, Ui.SECONDARY);
        each(g, top, asks.size(), ASK_ROW, (i, y) -> {
            int W = Phone.W;
            Request r = asks.get(i);
            Personal.Ask a = r.ask();
            boolean charm = r.of() == Personal.CHARM, sticker = r.of() == Personal.STICKER;
            Draw.roundRect(g, 6, y + 1, W - 12, ASK_ROW - 5, Ui.RADIUS, Ui.CELL);
            Avatars.Picture picture = r.of().preview(a);
            Draw.roundRect(g, 12, y + 6, 40, 83, 8, GREY);
            if (picture != null) Draw.image(g, picture.tex(), 12, y + (charm || sticker ? 28 : 6), 40, charm || sticker ? 40 : 83, picture.w(), picture.h());
            Draw.text(g, Draw.fit(a.nick(), W - 76), 60, y + 10, Ui.LABEL);
            String what = tr(charm ? "uphone.settings.charm" : sticker ? "uphone.sticker" : "uphone.settings.case");
            Draw.text(g, Draw.fit(a.had() ? what + " · " + tr("uphone.admin.replaces") : what, W - 70), 60, y + 24, Ui.SECONDARY);
            Draw.text(g, tr("uphone.admin.price"), 60, y + 43, Ui.SECONDARY);
            priceBox(g, 126, y + 38, 56, r.key(), asked.getOrDefault(r.key(), r.usual()));
            Draw.roundRect(g, 60, y + 66, 84, 22, 9, GREEN);
            Draw.centered(g, Draw.fit(tr("uphone.admin.approve"), 80), 102, y + 73, 0xFFFFFFFF);
            Draw.roundRect(g, 150, y + 66, 32, 22, 9, armed("ask " + r.key()) ? RED : GREY);
            Draw.centered(g, "×", 166.5f, y + 73, armed("ask " + r.key()) ? 0xFFFFFFFF : Ui.LABEL);
        });
    }

    private void drawOrders(GuiGraphicsExtractor g, float top) {
        if (orders.isEmpty()) Draw.centered(g, tr("uphone.shop.no_orders"), Phone.W / 2f, 180, Ui.SECONDARY);
        each(g, top, orders.size(), ORDER_ROW, (i, y) -> {
            int W = Phone.W;
            Shop.Order o = orders.get(i);
            Draw.roundRect(g, 8, y, W - 16, ORDER_ROW - 4, Ui.RADIUS, Ui.CELL);
            // What the player was asked to pay; a personal case has a price of its own for each.
            boolean own = o.item().equals(Shop.PERSONAL) || o.item().equals(Shop.CUSTOM_CHARM) || o.item().equals(Shop.CUSTOM_STICKER);
            int cost = o.price() > 0 ? o.price() : own ? 0 : Shop.price(o.item());
            Draw.text(g, Draw.fit(o.nick(), W - 100), 16, y + 8, Ui.LABEL);
            Draw.text(g, Draw.fit(o.item().equals(Shop.PERSONAL) ? tr("uphone.personal.title") : SettingsApp.itemName(o.item()), W - 100),
                    16, y + 21, Ui.SECONDARY);
            // Money to wait for, or none: and somebody "elsewhere" who is on this very server could have paid.
            boolean here = o.away() && Shop.onShopServer() && Shop.here(o.nick());
            String sum = o.ores() > 0 ? tr("uphone.shop.ore_order", o.ores())
                    : here ? tr("uphone.shop.away_here") : o.away() ? tr("uphone.shop.away")
                    : cost > 0 ? tr("uphone.shop.price", cost) : "";
            Draw.text(g, Draw.fit(sum, W - 32), 16, y + 34, here ? RED : o.away() ? 0xFF2563EB : Ui.SECONDARY);
            Draw.roundRect(g, W - 80, y + 8, 46, 20, 8, GREEN);
            Draw.centered(g, tr("uphone.shop.give"), W - 57, y + 14, 0xFFFFFFFF);
            Draw.circle(g, W - 21, y + 18, 10, GREY);
            Draw.centered(g, "×", W - 20.5f, y + 14, Ui.LABEL);
        });
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (my < TAB_Y - 2) {
            if (Shop.seller() && !posting && !announcing && mx >= Phone.W - 70 && my >= Phone.STATUS) {
                unfocus();
                announcing = true;
                phone.click();
                return true;
            }
            if (mx >= 70) return false;
            if (!back()) phone.openApp(Apps.SETTINGS, null);
            return true;
        }
        if (!online()) return false;
        if (announcing && Shop.seller()) {
            if (!announce.click(mx - cashierLeft(), my)) return false;
            phone.click();
            return true;
        }
        if (cashierPage()) {
            if (!cashier.click(mx - cashierLeft(), my)) return false;
            phone.click();
            return true;
        }
        if (!Shop.seller()) return false;
        if (tab == Tab.ORDERS && Cashier.post() != null && my >= LIST_Y && my < LIST_Y + CASHIER_ROW - 2) {
            unfocus();
            posting = true;
            armed = "";
        } else if (my < TAB_Y + 22) {
            int t = (int) ((mx - 8) / ((Phone.W - 16) / 4f));
            if (t < 0 || t >= Tab.values().length) return false;
            unfocus();
            tab = Tab.values()[t];
            scroll = 0;
            armed = "";
        } else if (tab == Tab.NUMBERS && my < LIST_Y + FORM_H && (!Ui.broad() || mx < columnWidth())) {
            if (!clickForm(my)) return false;
        } else {
            float top = listTop();
            if (my < top || my >= END) return false;
            if (!clickList(mx - listLeft(), my - top + scroll)) {
                unfocus();
                return false;
            }
        }
        phone.click();
        return true;
    }

    /** A tap on the list, handed to the row as if its column were the only one. */
    private boolean clickList(double x, double at) {
        int columns = columns(), width = columnWidth();
        if (x < 0 || x >= columns * width) return false;
        float height = switch (tab) {
            case CASES -> CASE_ROW;
            case NUMBERS -> NUMBER_ROW;
            case PERSONAL -> ASK_ROW;
            case ORDERS -> ORDER_ROW;
        };
        int column = (int) (x / width);
        double in = x - column * width, down = ((int) (at / height) * columns + column) * height + at % height;
        boolean[] done = new boolean[1];
        Ui.column(width, () -> done[0] = switch (tab) {
            case CASES -> clickCase(in, down);
            case NUMBERS -> clickNumber(in, down);
            case PERSONAL -> clickAsk(in, down);
            case ORDERS -> clickOrder(in, down);
        });
        return done[0];
    }

    private void edit(String key, int value) {
        unfocus();
        editing = key;
        price.set(String.valueOf(value));
        price.focus(true);
    }

    private boolean clickCase(double mx, double at) {
        int i = (int) (at / CASE_ROW);
        if (i < 0 || i >= cases.size()) return false;
        String item = "c" + cases.get(i).ordinal();
        if (mx >= Phone.W - 30) {
            if (Shop.gone(item)) return Shop.hide(item, false);
            if (!armed(item)) {
                arm(item);
                return true;
            }
            armed = "";
            return Shop.hide(item, true);
        }
        if (mx < 122) return false;
        if (editing.equals(item)) commit();
        else edit(item, Shop.price(item));
        return true;
    }

    private boolean clickForm(double my) {
        if (my < LIST_Y + 22) {
            unfocus();
            number.focus(true);
        } else if (my < LIST_Y + 46) {
            unfocus();
            numberPrice.focus(true);
        } else if (my < LIST_Y + 74) {
            return create();
        } else if (my < LIST_Y + 98) {
            unfocus();
            giveTo.focus(true);
        } else {
            return give();
        }
        return true;
    }

    /** The number typed in the first field goes to the player named under it. */
    private boolean give() {
        String num = number.value(), to = giveTo.value().trim();
        if (num.isEmpty() || to.isEmpty() || !Shop.giveNumber(to, num)) return false;
        number.set("");
        giveTo.set("");
        unfocus();
        return true;
    }

    private boolean create() {
        String num = number.value();
        int cost = digits(numberPrice.value());
        if (num.isEmpty() || cost < 1 || !Shop.addNumber(num, cost)) return false;
        number.set("");
        numberPrice.set("");
        unfocus();
        return true;
    }

    private boolean clickNumber(double mx, double at) {
        int i = (int) (at / NUMBER_ROW);
        if (i < 0 || i >= numbers.size() || mx < Phone.W - 30) return false;
        String num = numbers.get(i).number();
        if (!Shop.extra(num)) return false;
        if (!armed(num)) {
            arm(num);
            return true;
        }
        armed = "";
        return Shop.removeNumber(num);
    }

    private boolean clickAsk(double mx, double at) {
        int i = (int) (at / ASK_ROW);
        if (i < 0 || i >= asks.size()) return false;
        Request r = asks.get(i);
        Personal.Ask a = r.ask();
        double y = at - i * ASK_ROW;
        int cost = asked.getOrDefault(r.key(), r.usual());
        if (y >= 38 && y < 56 && mx >= 126) {
            if (editing.equals(r.key())) commit();
            else edit(r.key(), cost);
            return true;
        }
        if (y < 66 || y >= 88) return false;
        if (mx >= 60 && mx < 144) {
            // Only a picture that was seen is approved.
            if (r.of().preview(a) == null) return false;
            if (editing.equals(r.key())) commit();
            return r.of().answer(a, true, asked.getOrDefault(r.key(), r.usual()));
        }
        if (mx < 150) return false;
        if (!armed("ask " + r.key())) {
            arm("ask " + r.key());
            return true;
        }
        armed = "";
        return r.of().answer(a, false, 0);
    }

    private boolean clickOrder(double mx, double at) {
        int i = (int) (at / ORDER_ROW);
        if (i < 0 || i >= orders.size() || mx < Phone.W - 80) return false;
        Shop.answer(orders.get(i), mx < Phone.W - 32);
        return true;
    }

    private void arm(String what) {
        unfocus();
        armed = what;
        armedAt = System.currentTimeMillis();
    }

    private static int digits(String s) {
        String d = s.replaceAll("[^0-9]", "");
        return d.isEmpty() ? -1 : Integer.parseInt(d.substring(0, Math.min(7, d.length())));
    }

    /** The typed price goes where it belongs. */
    private void commit() {
        int value = Math.min(1_000_000, digits(price.value()));
        if (value >= 0) {
            if (editing.startsWith("c") && editing.length() <= 3 && tab == Tab.CASES) Shop.setPrice(editing, value);
            else asked.put(editing, value);
        }
        unfocus();
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (cashierPage()) {
            cashier.scroll(amount);
            return true;
        }
        scroll -= (float) amount * 24; // kept in range where it is drawn
        return true;
    }

    @Override
    public boolean back() {
        if (announcing) {
            announcing = false;
            announce.left();
            return true;
        }
        if (!posting) return false;
        posting = false;
        cashier.left();
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (cashier.typing()) return cashier.key(event);
        if (announcing && announce.typing()) return announce.key(event);
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            if (price.focused()) {
                commit();
            } else if (number.focused()) {
                number.focus(false);
                numberPrice.focus(true);
            } else if (giveTo.focused()) {
                give();
            } else {
                create();
            }
            return true;
        }
        return focused().key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (cashier.typing()) return cashier.chr(event);
        if (announcing && announce.typing()) return announce.chr(event);
        if (!typing()) return false;
        String c = event.codepointAsString();
        if (c.length() != 1) return true;
        char ch = c.charAt(0);
        // A nick takes letters, digits and the underscore; everything else here, digits only.
        boolean fine = giveTo.focused() ? ch < 128 && (Character.isLetterOrDigit(ch) || ch == '_') : ch >= '0' && ch <= '9';
        return !fine || focused().chr(event);
    }

    private TextField focused() {
        return price.focused() ? price : number.focused() ? number : giveTo.focused() ? giveTo : numberPrice;
    }
}
