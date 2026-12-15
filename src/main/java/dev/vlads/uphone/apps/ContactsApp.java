package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Numbers;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The players the owner saved: add one, give them a name of your own, write or call from their card, remove. The list
 * starts with the own phone number, which leads to the cool numbers for sale. On the open Duo the list stays on the
 * left and the other pages open beside it.
 */
public class ContactsApp extends App {
    private static final int H = Phone.H;
    private static final float LIST_Y = 124, ROW = 34, ADD_Y = 150, DELETE_Y = 354;
    private static final int LIST_W = 240, PANE_X = LIST_W + 1; // the two columns of the open Duo
    private static final float MINE_Y = 62, MINE_H = 40;
    private static final float COOL_Y = 90, COOL_ROW = 27, REFUND_Y = 348, REFUND_ROW = 22, PAY_Y = 300, COOL_END = 342;
    private float coolScroll;
    private static final int REFUNDS_SHOWN = 3;
    private static final int RED = 0xFFFF3B30, GREEN = 0xFF29B34A;
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{1,16}");

    private enum Page {LIST, ADD, CARD, NUMBERS, MARKET, BUY, GIFT, GIFT_BUY}

    private static final float SELL_Y = 82, SELLERS_Y = 130;

    /** A nick, or a phone number: room for the longest one with its dashes. */
    private final TextField nick = new TextField(20);
    /** The number the relay was last asked about, and when the field last changed. */
    private String asked = "", typed = "";
    private long typedAt;
    private final TextField name = new TextField(24);
    private Page page = Page.LIST;
    private PhoneConfig.Contact selected;
    private boolean renaming;
    private long askedAt;
    private float scroll, addScroll, marketScroll, giftScroll;
    /** The item chosen as a gift for the contact on the card. */
    private String giving = "";
    /** The players' numbers as last drawn: a click means the row that was seen. */
    private List<Numbers.Listing> offers = List.of();
    /** The cool number whose price is on screen, as a shop item ("n8888888"). */
    private String buying = "";
    /** When the price page opened, and when "send again" was first tapped. */
    private long buyAt, againAt;
    /** A card another app asked for. */
    private static PhoneConfig.Contact wanted;
    /** The money owed as last drawn: a click means the row that was seen. */
    private List<Numbers.Refund> owed = List.of();

    public ContactsApp() {
        super("contacts");
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        show(Page.LIST);
        scroll = 0;
        if (wanted != null) {
            selected = wanted;
            wanted = null;
            show(Page.CARD);
        }
    }

    /** Opens this app on that contact. */
    static void openCard(Phone phone, PhoneConfig.Contact contact) {
        wanted = contact;
        phone.openApp(Apps.CONTACTS, null);
    }

    private void show(Page to) {
        unfocus();
        page = to;
        renaming = false;
        askedAt = 0;
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public void unfocus() {
        nick.focus(false);
        name.focus(false);
    }

    @Override
    public boolean typing() {
        return nick.focused() || name.focused();
    }

    private static List<PhoneConfig.Contact> contacts() {
        List<PhoneConfig.Contact> out = new ArrayList<>(PhoneConfig.get().contacts);
        out.sort(Comparator.comparing(c -> c.shown().toLowerCase()));
        return out;
    }

    private static boolean onServer(String who) {
        return Avatar.info(who) != null || Messenger.online(who);
    }

    /** Players on this server who are not saved yet, narrowed down by what is typed in the nick field. */
    private List<String> others() {
        ClientPacketListener net = Minecraft.getInstance().getConnection();
        if (net == null) return List.of();
        String typed = nick.value().toLowerCase();
        List<String> out = new ArrayList<>();
        for (PlayerInfo p : net.getListedOnlinePlayers()) {
            String n = p.getProfile().name();
            if (!n.equalsIgnoreCase(Messenger.me()) && PhoneConfig.get().contact(n) == null
                    && NICK.matcher(n).matches() && n.toLowerCase().contains(typed)) out.add(n);
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private boolean canAdd(String who) {
        return NICK.matcher(who).matches() && !who.equalsIgnoreCase(Messenger.me()) && PhoneConfig.get().contact(who) == null;
    }

    /** The digits of what is typed when it is a phone number and not a nick; else empty. */
    private String typedNumber() {
        String s = nick.value().strip();
        if (!s.matches("\\+?[0-9 ()-]+")) return "";
        String digits = s.replaceAll("[^0-9]", "");
        return digits.length() >= 4 ? digits : "";
    }

    /** Who "add" would add: the nick typed, or the owner of the number typed; empty while that is not known. */
    private String typedWho() {
        String number = typedNumber();
        if (number.isEmpty()) return nick.value();
        String owner = number.equals(asked) ? Numbers.owner(number) : null;
        return owner == null ? "" : owner;
    }

    private void add(String who) {
        if (!canAdd(who)) return;
        PhoneConfig.Contact c = new PhoneConfig.Contact();
        c.nick = who;
        c.name = name.value().strip();
        PhoneConfig.get().contacts.add(c);
        PhoneConfig.get().save();
        selected = c;
        show(Page.CARD);
    }

    private void rename() {
        selected.name = name.value().strip();
        PhoneConfig.get().save();
        unfocus();
        renaming = false;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (!Ui.broad()) {
            renderPage(g, mx, my);
            return;
        }
        Ui.column(g, 0, LIST_W, () -> renderList(g, mx, my));
        Ui.column(g, PANE_X, Phone.W - PANE_X, () -> {
            if (page == Page.LIST) renderNothing(g);
            else renderPage(g, mx - PANE_X, my);
        });
        Draw.rect(g, LIST_W, 0, PANE_X - LIST_W, H, Ui.SEPARATOR);
    }

    private void renderNothing(GuiGraphicsExtractor g) {
        Draw.circle(g, Phone.W / 2f, 188, 13, Ui.TINT);
        Draw.roundRect(g, Phone.W / 2f - 23, 204, 46, 22, 11, Ui.TINT);
        Draw.centered(g, title(), Phone.W / 2f, 236, Ui.SECONDARY);
    }

    private void renderPage(GuiGraphicsExtractor g, double mx, double my) {
        switch (page) {
            case LIST -> {
                renderList(g, mx, my);
                if (Style.android()) Style.fab(g, Style.fabX(), Style.fabY());
            }
            case ADD -> renderAdd(g, mx, my);
            case CARD -> renderCard(g);
            case GIFT -> renderGift(g);
            case GIFT_BUY -> renderGiftBuy(g);
            case NUMBERS -> renderNumbers(g, mx, my);
            case MARKET -> renderMarket(g, mx, my);
            case BUY -> renderBuy(g);
        }
    }

    private static boolean online() {
        return Relay.status() == Relay.Status.ONLINE;
    }

    private static String ownNumber() {
        return Numbers.mine().isEmpty() ? "—" : Numbers.format(Numbers.mine());
    }

    private void renderMine(GuiGraphicsExtractor g, double mx, double my) {
        boolean current = page == Page.NUMBERS || page == Page.MARKET || page == Page.BUY;
        int bg = current || Draw.inside(mx, my, 12, MINE_Y, Phone.W - 24, MINE_H) ? Ui.TINT : Ui.GROUP_BG;
        Draw.roundRect(g, 12, MINE_Y, Phone.W - 24, MINE_H, 10, bg);
        Draw.text(g, tr("uphone.number.mine"), 22, MINE_Y + 7, Ui.SECONDARY);
        Draw.text(g, ownNumber(), 22, MINE_Y + 20, 1.5f, Ui.LABEL);
        Ui.chevron(g, Phone.W - 26, MINE_Y + 16);
    }

    /** The nine cool numbers, and under them the money that has to go back. */
    private void renderNumbers(GuiGraphicsExtractor g, double mx, double my) {
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.right(g, tr("uphone.market.title") + " >", Phone.W - 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.number.cool"), Phone.W / 2f, Phone.STATUS + 24, Ui.LABEL);
        Draw.centered(g, Draw.fit(tr("uphone.number.mine") + ": " + ownNumber(), Phone.W - 16), Phone.W / 2f, COOL_Y - 22, Ui.SECONDARY);
        List<Numbers.Cool> cool = Numbers.cool();
        if (!online() || cool.isEmpty()) {
            Draw.centered(g, tr("uphone.settings.offline"), Phone.W / 2f, 200, 0xFFFF9500);
            return;
        }
        coolScroll = Math.max(0, Math.min(coolScroll, cool.size() * COOL_ROW - (COOL_END - COOL_Y)));
        Draw.clip(g, 0, (int) COOL_Y, Phone.W, (int) COOL_END);
        for (int i = 0; i < cool.size(); i++) {
            float y = COOL_Y + i * COOL_ROW - coolScroll;
            if (y < COOL_Y - COOL_ROW || y > COOL_END) continue;
            String number = cool.get(i).number();
            Numbers.State state = Numbers.state(number);
            if (Draw.inside(mx, my, 0, y, Phone.W, COOL_ROW)) Draw.rect(g, 0, y, Phone.W, COOL_ROW, Ui.TINT);
            String shown = Numbers.format(number);
            Draw.text(g, shown, 16, y + 7, Draw.shrink(shown, 1.5f, Phone.W - 100), state == Numbers.State.TAKEN ? Ui.SECONDARY : Ui.LABEL);
            Draw.right(g, stateName(state), Phone.W - 24, y + 10, stateColor(state));
            Ui.chevron(g, Phone.W - 16, y + 10);
            Draw.rect(g, 16, y + COOL_ROW - 0.5f, Phone.W - 16, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
        owed = Numbers.refunds();
        for (int i = 0; i < Math.min(REFUNDS_SHOWN, owed.size()); i++) {
            float y = REFUND_Y + i * REFUND_ROW;
            Numbers.Refund r = owed.get(i);
            String number = Numbers.format(r.item().substring(1));
            if (!r.nick().equalsIgnoreCase(Messenger.me())) { // who to pay back; the cross once it is done
                Draw.text(g, Draw.fit(tr("uphone.number.refund_seller", r.nick(), number), Phone.W - 44), 12, y + 6, RED);
                Draw.circle(g, Phone.W - 18, y + 10, 8, Ui.TINT);
                Draw.centered(g, "×", Phone.W - 17.5f, y + 6, Ui.LABEL);
            } else {
                String owed = r.payee().isEmpty() ? tr("uphone.number.refund_you", number) : tr("uphone.market.owed", number, r.payee());
                Draw.centered(g, Draw.fit(owed, Phone.W - 16), Phone.W / 2f, y + 6, RED);
            }
        }
    }

    private String stateName(Numbers.State state) {
        return tr(switch (state) {
            case FREE -> "uphone.number.free";
            case TAKEN -> "uphone.number.taken";
            case RESERVED -> "uphone.number.reserved";
            case MINE -> "uphone.number.yours";
        });
    }

    private static int stateColor(Numbers.State state) {
        return switch (state) {
            case FREE, MINE -> GREEN;
            case TAKEN -> RED;
            case RESERVED -> 0xFFFF9500;
        };
    }

    /** The own number up for sale or not, and under it what other players on this server sell. */
    private void renderMarket(GuiGraphicsExtractor g, double mx, double my) {
        Draw.text(g, "< " + tr("uphone.number.cool"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.market.title"), Phone.W / 2f, Phone.STATUS + 24, Ui.LABEL);
        Draw.centered(g, Draw.fit(tr("uphone.number.mine") + ": " + ownNumber(), Phone.W - 16), Phone.W / 2f, SELL_Y - 14, Ui.SECONDARY);
        offers = List.of();
        if (!online() || !Numbers.marketAvailable()) {
            Draw.centered(g, tr("uphone.settings.offline"), Phone.W / 2f, 200, 0xFFFF9500);
            return;
        }
        boolean selling = Numbers.selling();
        Draw.roundRect(g, 20, SELL_Y, Phone.W - 40, 28, 10, selling ? RED : Ui.BLUE);
        String label = selling ? tr("uphone.market.stop") : tr("uphone.market.sell", Numbers.MARKET_PRICE);
        Draw.centered(g, Draw.fit(label, Phone.W - 44), Phone.W / 2f, SELL_Y + 10, 0xFFFFFFFF);
        offers = Numbers.market().stream().filter(l -> !l.nick().equalsIgnoreCase(Messenger.me()) && Shop.here(l.nick())).toList();
        if (offers.isEmpty()) {
            Draw.centered(g, tr("uphone.market.empty"), Phone.W / 2f, 200, Ui.SECONDARY);
            return;
        }
        marketScroll = Math.max(0, Math.min(marketScroll, offers.size() * ROW - (H - 14 - SELLERS_Y)));
        Draw.clip(g, 0, (int) SELLERS_Y, Phone.W, H - 14);
        for (int i = 0; i < offers.size(); i++) {
            float y = SELLERS_Y + i * ROW - marketScroll;
            if (y < SELLERS_Y - ROW || y > H) continue;
            Numbers.Listing l = offers.get(i);
            int bg = Draw.inside(mx, my, 0, y, Phone.W, ROW) && my >= SELLERS_Y ? Ui.TINT : 0xFFFFFFFF;
            if (bg != 0xFFFFFFFF) Draw.rect(g, 0, y, Phone.W, ROW, bg);
            Avatar.player(g, l.nick(), 16, y + 5, 24, bg);
            String shown = Numbers.format(l.number());
            Draw.text(g, shown, 50, y + 6, Draw.shrink(shown, 1.5f, Phone.W - 76), Ui.LABEL);
            Draw.text(g, Draw.fit(l.nick(), Phone.W - 100), 50, y + 22, Ui.SECONDARY);
            if (l.reserved()) Draw.right(g, tr("uphone.number.reserved"), Phone.W - 24, y + 13, 0xFFFF9500);
            else Ui.chevron(g, Phone.W - 22, y + 13);
            Draw.rect(g, 50, y + ROW - 0.5f, Phone.W - 50, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private boolean clickMarket(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            show(Page.NUMBERS);
        } else if (!online() || !Numbers.marketAvailable()) {
            return false;
        } else if (Draw.inside(mx, my, 20, SELL_Y, Phone.W - 40, 28)) {
            if (System.currentTimeMillis() - buyAt < 600) return false; // a double click must not undo itself
            if (!Numbers.sell(!Numbers.selling())) return false;
            buyAt = System.currentTimeMillis();
        } else {
            int i = (int) ((my - SELLERS_Y + marketScroll) / ROW);
            if (my < SELLERS_Y || i < 0 || i >= offers.size()) return false;
            open("m" + offers.get(i).number());
        }
        phone.click();
        return true;
    }

    /** The price page of a number: "n" for a cool one, "m" for a player's. */
    private void open(String item) {
        buying = item;
        buyAt = System.currentTimeMillis();
        againAt = 0;
        show(Page.BUY);
    }

    /** The price of one number, the command and the button; the same steps as for a case in Settings. */
    private void renderBuy(GuiGraphicsExtractor g) {
        String number = buying.substring(1);
        boolean players = buying.startsWith("m"), take = !players && Shop.seller(); // the cool ones are the seller's own
        Numbers.Listing listing = players ? Numbers.listing(number) : null;
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr(players ? "uphone.market.number" : "uphone.number.cool"), Phone.W / 2f, Phone.STATUS + 22, Ui.LABEL);
        String shown = Numbers.format(number);
        Draw.centered(g, shown, Phone.W / 2f, 110, Draw.shrink(shown, 3, Phone.W - 16), Ui.LABEL);
        if (listing != null) Draw.centered(g, Draw.fit(tr("uphone.market.by", listing.nick()), Phone.W - 12), Phone.W / 2f, 146, Ui.SECONDARY);
        if (!Shop.locked(buying)) {
            Draw.centered(g, tr("uphone.number.yours_long"), Phone.W / 2f, 244, GREEN);
            return;
        }
        Draw.centered(g, tr("uphone.shop.price", Shop.price(buying)), Phone.W / 2f, 240, 2, Ui.LABEL);
        if (!Shop.onShopServer() || !online()) {
            Draw.centered(g, Draw.fit(tr(online() ? "uphone.shop.only_neft" : "uphone.settings.offline"), Phone.W - 16), Phone.W / 2f, PAY_Y + 10, 0xFFFF9500);
            return;
        }
        String no = unavailable(); // no command to copy for a number that cannot be had
        if (no != null) {
            Draw.centered(g, Draw.fit(no, Phone.W - 12), Phone.W / 2f, PAY_Y + 10, 0xFFFF9500);
            return;
        }
        // A player has one number: a cool one they have now goes back on sale.
        if (Numbers.cool().stream().anyMatch(c -> c.number().equals(Numbers.mine()))) {
            Draw.centered(g, Draw.fit(tr("uphone.number.releases", ownNumber()), Phone.W - 12), Phone.W / 2f, 180, RED);
        }
        boolean sent = Shop.ordered(buying), sure = System.currentTimeMillis() - againAt < 3000;
        if (!take) {
            Draw.centered(g, tr("uphone.shop.will_send"), Phone.W / 2f, 266, Ui.SECONDARY);
            Draw.centered(g, Draw.fit("/" + Shop.command(buying), Phone.W - 12), Phone.W / 2f, 279, Ui.LABEL);
        }
        Draw.roundRect(g, 20, PAY_Y, Phone.W - 40, 30, 12, sent ? sure ? RED : 0xFF8E8E93 : Ui.BLUE);
        String button = take ? "uphone.number.take" : sent ? sure ? "uphone.shop.again_sure" : "uphone.shop.again" : "uphone.shop.pay";
        Draw.centered(g, Draw.fit(tr(button), Phone.W - 44), Phone.W / 2f, PAY_Y + 11, 0xFFFFFFFF);
        if (sent) {
            Draw.centered(g, Draw.fit(tr("uphone.number.wait"), Phone.W - 12), Phone.W / 2f, PAY_Y + 40, Ui.SECONDARY);
            Draw.centered(g, Draw.fit(tr(players ? "uphone.market.wait2" : "uphone.number.wait2"), Phone.W - 12), Phone.W / 2f, PAY_Y + 52, Ui.SECONDARY);
        }
    }

    /** Why the number on the price page cannot be bought now, or null when it can. */
    private String unavailable() {
        String number = buying.substring(1);
        if (!buying.startsWith("m")) {
            Numbers.State state = Numbers.state(number);
            return state == Numbers.State.FREE ? null : stateName(state);
        }
        Numbers.Listing l = Numbers.listing(number);
        if (l == null) return tr("uphone.market.off");
        if (l.reserved()) return tr("uphone.number.reserved");
        return Shop.here(l.nick()) ? null : tr("uphone.market.away");
    }

    private boolean clickNumbers(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            marketScroll = 0;
            show(mx > Phone.W / 2f ? Page.MARKET : Page.LIST);
            phone.click();
            return true;
        }
        if (!online()) return false;
        List<Numbers.Cool> cool = Numbers.cool();
        int row = (int) ((my - COOL_Y + coolScroll) / COOL_ROW);
        if (my >= COOL_Y && my < COOL_END && row >= 0 && row < cool.size()) {
            open("n" + cool.get(row).number());
        } else if (mx > Phone.W - 30 && my >= REFUND_Y) {
            int i = (int) ((my - REFUND_Y) / REFUND_ROW);
            if (i >= Math.min(REFUNDS_SHOWN, owed.size()) || owed.get(i).nick().equalsIgnoreCase(Messenger.me())) return false;
            Shop.answer(new Shop.Order(owed.get(i).nick(), owed.get(i).item()), false);
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickBuy(double mx, double my) {
        if (my < 62) {
            if (mx >= 70) return false;
            show(buying.startsWith("m") ? Page.MARKET : Page.NUMBERS);
        } else if (Draw.inside(mx, my, 20, PAY_Y, Phone.W - 40, 30)) {
            long now = System.currentTimeMillis();
            if (now - buyAt < 600) return false; // the second click of the one that opened this page
            if (unavailable() != null) return false;
            if (now - againAt < 600) return false; // a double click does not confirm what it has just asked
            if (Shop.ordered(buying) && (buying.startsWith("m") || !Shop.seller()) && now - againAt >= 3000) {
                againAt = now; // money may have gone out once already: ask before sending it again
            } else if (Shop.pay(buying)) {
                againAt = 0;
            } else {
                return false;
            }
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my) {
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (!Style.android()) {
            Draw.circle(g, Phone.W - 22, Phone.STATUS + 12, 10, Ui.GROUP_BG);
            Draw.rect(g, Phone.W - 27, Phone.STATUS + 11, 10, 2, Ui.BLUE);
            Draw.rect(g, Phone.W - 23, Phone.STATUS + 7, 2, 10, Ui.BLUE);
        }
        List<PhoneConfig.Contact> list = contacts();
        renderMine(g, mx, my);
        Draw.text(g, tr("uphone.contacts.count", list.size()), 16, LIST_Y - 12, Ui.SECONDARY);
        Draw.clip(g, 0, (int) LIST_Y, Phone.W, H - 14);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > H) continue;
            PhoneConfig.Contact c = list.get(i);
            boolean current = page == Page.CARD && c == selected;
            int bg = current || Draw.inside(mx, my, 0, y, Phone.W, ROW) && my >= LIST_Y ? Ui.TINT : 0xFFFFFFFF;
            if (bg != 0xFFFFFFFF) Draw.rect(g, 0, y, Phone.W, ROW, bg);
            Avatar.player(g, c.nick, 16, y + 5, 24, bg);
            Draw.text(g, Draw.fit(c.shown(), Phone.W - 80), 50, y + 13, Ui.LABEL);
            if (onServer(c.nick)) Draw.circle(g, Phone.W - 34, y + ROW / 2f, 3, GREEN);
            Ui.chevron(g, Phone.W - 22, y + 13);
            Draw.rect(g, 50, y + ROW - 0.5f, Phone.W - 50, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
        if (list.isEmpty()) Draw.centered(g, tr("uphone.contacts.empty"), Phone.W / 2f, 220, Ui.SECONDARY);
    }

    private static void field(GuiGraphicsExtractor g, TextField field, float y) {
        Draw.roundRect(g, 14, y, Phone.W - 28, 24, 9, Ui.GROUP_BG);
        field.render(g, 24, y + 8, Phone.W - 48, Ui.LABEL, 0xFF9A9AA0);
    }

    private void renderAdd(GuiGraphicsExtractor g, double mx, double my) {
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.text(g, tr("uphone.contacts.new"), 16, Phone.STATUS + 26, 2, Ui.LABEL);
        nick.placeholder = tr("uphone.contacts.nick");
        name.placeholder = tr("uphone.contacts.name");
        field(g, nick, 78);
        field(g, name, 108);
        String number = typedNumber();
        if (!number.equals(typed)) {
            typed = number;
            typedAt = System.currentTimeMillis();
        }
        // Asked once the typing pauses, not for every digit.
        if (!number.isEmpty() && !number.equals(asked) && System.currentTimeMillis() - typedAt > 600 && Numbers.lookup(number)) asked = number;
        String found = typedWho();
        boolean can = canAdd(found);
        Draw.roundRect(g, 14, 138, Phone.W - 28, 24, 9, can ? Ui.BLUE : 0xFFC7C7CC);
        String label = tr("uphone.contacts.add");
        Draw.centered(g, Draw.fit(number.isEmpty() || found.isEmpty() ? label : label + " " + found, Phone.W - 36),
                Phone.W / 2f, 146, 0xFFFFFFFF);
        if (!number.isEmpty() && found.isEmpty()) {
            boolean nobody = number.equals(asked) && Numbers.owner(number) != null;
            Draw.centered(g, Draw.fit(tr(!online() ? "uphone.settings.offline" : nobody ? "uphone.contacts.nobody"
                    : "uphone.contacts.looking"), Phone.W - 16), Phone.W / 2f, 169, Ui.SECONDARY);
        }
        List<String> others = others();
        if (others.isEmpty()) return;
        Draw.text(g, tr("uphone.contacts.here"), 16, ADD_Y + 20, Ui.SECONDARY);
        float top = ADD_Y + 32;
        Draw.clip(g, 0, (int) top, Phone.W, H - 14);
        for (int i = 0; i < others.size(); i++) {
            float y = top + i * ROW - addScroll;
            if (y < top - ROW || y > H) continue;
            String who = others.get(i);
            int bg = Draw.inside(mx, my, 0, y, Phone.W, ROW) && my >= top ? Ui.TINT : 0xFFFFFFFF;
            if (bg != 0xFFFFFFFF) Draw.rect(g, 0, y, Phone.W, ROW, bg);
            Avatar.player(g, who, 16, y + 5, 24, bg);
            Draw.text(g, Draw.fit(who, Phone.W - 80), 50, y + 13, Ui.LABEL);
            Draw.circle(g, Phone.W - 24, y + ROW / 2f, 8, Ui.GROUP_BG);
            Draw.rect(g, Phone.W - 28, y + ROW / 2f - 1, 8, 2, Ui.BLUE);
            Draw.rect(g, Phone.W - 25, y + ROW / 2f - 4, 2, 8, Ui.BLUE);
            Draw.rect(g, 50, y + ROW - 0.5f, Phone.W - 50, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private void renderCard(GuiGraphicsExtractor g) {
        String who = selected.nick;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.right(g, tr(renaming ? "uphone.contacts.done" : "uphone.contacts.edit"), Phone.W - 12, Phone.STATUS + 8, Ui.BLUE);
        Avatar.player(g, who, Phone.W / 2f - 36, 66, 72, 0xFFFFFFFF);
        if (renaming) {
            name.placeholder = who;
            field(g, name, 148);
        } else {
            Draw.centered(g, Draw.fit(selected.shown(), (Phone.W - 20) / 2f), Phone.W / 2f, 148, 2, Ui.LABEL);
        }
        // Under the name: the nick when the name differs, and the number when it is known.
        String number = Numbers.format(Numbers.of(who));
        String under = renaming || selected.shown().equals(who) ? number : number.isEmpty() ? who : who + " · " + number;
        if (!under.isEmpty()) Draw.centered(g, Draw.fit(under, Phone.W - 12), Phone.W / 2f, renaming ? 176 : 172, Ui.SECONDARY);
        if (Relay.gifts() && !who.equalsIgnoreCase(Messenger.me())) {
            Draw.roundRect(g, Phone.W - 70, 100, 56, 22, 11, Ui.BLUE);
            Draw.centered(g, Draw.fit(tr("uphone.contacts.gift"), 50), Phone.W - 42, 107, 0xFFFFFFFF);
        }
        String[] actions = {"message", "call", "video"};
        for (int i = 0; i < 3; i++) {
            float x = 18 + i * ((Phone.W - 36) / 3f) + 2, bw = (Phone.W - 36) / 3f - 4;
            Draw.roundRect(g, x, 190, bw, 46, 10, Ui.GROUP_BG);
            Draw.centered(g, tr("uphone.contacts." + actions[i]), x + bw / 2, 209, can(i, who) ? Ui.BLUE : Ui.SECONDARY);
        }
        // Said once under the buttons: it does not fit inside two narrow ones side by side.
        if (!Messenger.online(who)) {
            Draw.centered(g, tr(Messenger.hidFromMe(who) ? "uphone.msg.long_ago" : "uphone.contacts.nophone"), Phone.W / 2f, 238, Ui.SECONDARY);
        }
        Draw.roundRect(g, 18, 248, Phone.W - 36, 96, 10, Ui.GROUP_BG);
        Draw.rect(g, 28, 280, Phone.W - 46, 0.5f, Ui.SEPARATOR);
        Draw.rect(g, 28, 312, Phone.W - 46, 0.5f, Ui.SEPARATOR);
        Draw.text(g, tr("uphone.msg.mute"), 28, 260, Ui.LABEL);
        Ui.toggle(g, Phone.W - 62, 254, Messenger.muted(who));
        Draw.text(g, tr("uphone.contacts.hush"), 28, 292, Ui.LABEL);
        Ui.toggle(g, Phone.W - 62, 286, Messenger.hushed(who));
        Draw.text(g, tr("uphone.msg.block"), 28, 324, RED);
        Ui.toggle(g, Phone.W - 62, 318, Messenger.blocked(who));
        Draw.roundRect(g, 18, DELETE_Y, Phone.W - 36, 28, 10, Ui.GROUP_BG);
        boolean sure = System.currentTimeMillis() - askedAt < 3000;
        Draw.centered(g, tr(sure ? "uphone.contacts.delete_sure" : "uphone.contacts.delete"), Phone.W / 2f, DELETE_Y + 10, RED);
        g.textWithWordWrap(Draw.font(), Component.literal(tr("uphone.contacts.later")), 20, (int) DELETE_Y + 40, Phone.W - 40, Ui.SECONDARY);
    }

    private void renderGift(GuiGraphicsExtractor g) {
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(tr("uphone.shop.gift_for", selected.shown()), Phone.W - 90), Phone.W / 2f, Phone.STATUS + 22, Ui.LABEL);
        List<String> items = Shop.giftable();
        Draw.clip(g, 0, 62, Phone.W, H - 14);
        for (int i = 0; i < items.size(); i++) {
            float y = 62 + i * 22 - giftScroll;
            if (y < 40 || y > H) continue;
            Draw.text(g, Draw.fit(SettingsApp.itemName(items.get(i)), Phone.W - 70), 14, y + 7, Ui.LABEL);
            Draw.right(g, String.valueOf(Shop.price(items.get(i))), Phone.W - 12, y + 7, Ui.SECONDARY);
        }
        g.disableScissor();
    }

    private void renderGiftBuy(GuiGraphicsExtractor g) {
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(tr("uphone.shop.gift_for", selected.shown()), Phone.W - 90), Phone.W / 2f, Phone.STATUS + 22, Ui.LABEL);
        Draw.centered(g, Draw.fit(SettingsApp.itemName(giving), Phone.W - 16), Phone.W / 2f, 110, 1, Ui.LABEL);
        Draw.centered(g, tr("uphone.shop.price", Shop.price(giving)), Phone.W / 2f, 200, 2, Ui.LABEL);
        if (!Shop.onShopServer() || !online()) {
            Draw.centered(g, Draw.fit(tr(online() ? "uphone.shop.only_neft" : "uphone.settings.offline"), Phone.W - 16), Phone.W / 2f, PAY_Y + 10, 0xFFFF9500);
            return;
        }
        Draw.centered(g, tr("uphone.shop.will_send"), Phone.W / 2f, 266, Ui.SECONDARY);
        Draw.centered(g, Draw.fit("/" + Shop.command(giving), Phone.W - 12), Phone.W / 2f, 279, Ui.LABEL);
        boolean sent = Shop.ordered(giving), sure = System.currentTimeMillis() - againAt < 3000;
        Draw.roundRect(g, 20, PAY_Y, Phone.W - 40, 30, 12, sent ? sure ? RED : 0xFF8E8E93 : Ui.BLUE);
        Draw.centered(g, Draw.fit(tr(sent ? sure ? "uphone.shop.again_sure" : "uphone.shop.again" : "uphone.shop.pay"), Phone.W - 44),
                Phone.W / 2f, PAY_Y + 11, 0xFFFFFFFF);
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (!Ui.broad()) return clickPage(page, mx, my);
        if (mx < LIST_W) Ui.column(LIST_W, () -> clickPage(Page.LIST, mx, my));
        else if (page != Page.LIST) Ui.column(Phone.W - PANE_X, () -> clickPage(page, mx - PANE_X, my));
        return true;
    }

    private boolean clickPage(Page which, double mx, double my) {
        switch (which) {
            case LIST -> {
                if (Style.android() ? Style.onFab(mx, my) : Math.hypot(mx - (Phone.W - 22), my - (Phone.STATUS + 12)) < 13) {
                    nick.set("");
                    name.set("");
                    addScroll = 0;
                    show(Page.ADD);
                    nick.focus(true);
                    phone.click();
                    return true;
                }
                if (Draw.inside(mx, my, 12, MINE_Y, Phone.W - 24, MINE_H)) {
                    Numbers.refresh();
                    show(Page.NUMBERS);
                    phone.click();
                    return true;
                }
                if (my < LIST_Y) return false;
                List<PhoneConfig.Contact> list = contacts();
                int i = (int) ((my - LIST_Y + scroll) / ROW);
                if (i < 0 || i >= list.size()) return false;
                selected = list.get(i);
                show(Page.CARD);
                phone.click();
                return true;
            }
            case ADD -> {
                if (my < Phone.STATUS + 24) {
                    show(Page.LIST);
                } else if (my >= 78 && my < 102) {
                    name.focus(false);
                    nick.focus(true);
                } else if (my >= 108 && my < 132) {
                    nick.focus(false);
                    name.focus(true);
                } else if (my >= 138 && my < 162) {
                    add(typedWho());
                } else if (my >= ADD_Y + 32) {
                    List<String> others = others();
                    int i = (int) ((my - ADD_Y - 32 + addScroll) / ROW);
                    if (i < 0 || i >= others.size()) return false;
                    add(others.get(i));
                } else {
                    return false;
                }
                phone.click();
                return true;
            }
            case NUMBERS -> {
                return clickNumbers(mx, my);
            }
            case MARKET -> {
                return clickMarket(mx, my);
            }
            case BUY -> {
                return clickBuy(mx, my);
            }
            case GIFT -> {
                if (my < Phone.STATUS + 24) {
                    show(Page.CARD);
                } else {
                    List<String> items = Shop.giftable();
                    int i = (int) ((my - 62 + giftScroll) / 22);
                    if (my < 62 || i < 0 || i >= items.size()) return false;
                    giving = items.get(i);
                    buyAt = System.currentTimeMillis();
                    againAt = 0;
                    show(Page.GIFT_BUY);
                }
                phone.click();
                return true;
            }
            case GIFT_BUY -> {
                long now = System.currentTimeMillis();
                if (my < 62) {
                    show(Page.GIFT);
                } else if (Draw.inside(mx, my, 20, PAY_Y, Phone.W - 40, 30)) {
                    if (now - buyAt < 600 || now - againAt < 600 || !Shop.onShopServer()) return false;
                    if (Shop.ordered(giving) && now - againAt >= 3000) againAt = now; // money may have gone once already
                    else if (Shop.pay(giving, selected.nick)) againAt = 0;
                    else return false;
                } else {
                    return false;
                }
                phone.click();
                return true;
            }
            default -> {
                String who = selected.nick;
                if (my < Phone.STATUS + 24) {
                    if (mx > Phone.W - 70) {
                        if (renaming) {
                            rename();
                        } else {
                            renaming = true;
                            name.set(selected.name == null ? "" : selected.name);
                            name.focus(true);
                        }
                    } else {
                        show(Page.LIST);
                    }
                } else if (Relay.gifts() && !who.equalsIgnoreCase(Messenger.me()) && Draw.inside(mx, my, Phone.W - 70, 100, 56, 22)) {
                    giftScroll = 0;
                    show(Page.GIFT);
                } else if (renaming && my >= 148 && my < 172) {
                    name.focus(true);
                } else if (my >= 190 && my <= 236) {
                    int i = (int) ((mx - 18) / ((Phone.W - 36) / 3f));
                    if (i < 0 || i > 2 || !can(i, who)) return false;
                    if (i == 0) {
                        Messenger.openDm(who);
                        phone.openApp(Apps.MESSAGES, null);
                    } else {
                        Calls.start(who, i == 2);
                        phone.openApp(i == 2 ? Apps.VIDEO : Apps.PHONE, null);
                    }
                } else if (my >= 248 && my < 280) {
                    Messenger.mute(who, !Messenger.muted(who));
                } else if (my >= 280 && my < 312) {
                    Messenger.hush(who, !Messenger.hushed(who));
                } else if (my >= 312 && my < 344) {
                    Messenger.block(who, !Messenger.blocked(who));
                } else if (my >= DELETE_Y && my < DELETE_Y + 28) {
                    if (System.currentTimeMillis() - askedAt < 3000) {
                        PhoneConfig.get().contacts.remove(selected);
                        PhoneConfig.get().save();
                        show(Page.LIST);
                    } else {
                        askedAt = System.currentTimeMillis();
                    }
                } else {
                    return false;
                }
                phone.click();
                return true;
            }
        }
    }

    /** Writing works for anyone while the relay is up; calls need them online with the phone. */
    private static boolean can(int action, String name) {
        if (name.equalsIgnoreCase(Messenger.me()) || Relay.status() != Relay.Status.ONLINE) return false;
        return action == 0 || (Messenger.online(name) && !Calls.busy() && !Messenger.blocked(name));
    }

    @Override
    public boolean back() {
        if (page == Page.LIST) return false;
        show(page == Page.BUY ? Page.NUMBERS : page == Page.GIFT ? Page.CARD : page == Page.GIFT_BUY ? Page.GIFT : Page.LIST);
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        Page at = !Ui.broad() ? page : mx < LIST_W ? Page.LIST : page == Page.LIST ? null : page;
        if (at == Page.LIST) {
            float max = Math.max(0, contacts().size() * ROW - (H - 14 - LIST_Y));
            scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        } else if (at == Page.ADD) {
            float max = Math.max(0, others().size() * ROW - (H - 14 - ADD_Y - 32));
            addScroll = Math.max(0, Math.min(max, addScroll - (float) amount * 20));
        } else if (at == Page.MARKET) {
            marketScroll -= (float) amount * 20; // kept in range where it is drawn
        } else if (at == Page.GIFT) {
            float max = Math.max(0, Shop.giftable().size() * 22 - (H - 14 - 62));
            giftScroll = Math.max(0, Math.min(max, giftScroll - (float) amount * 20));
        } else if (at == Page.NUMBERS) {
            coolScroll -= (float) amount * 20; // likewise
        }
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            if (page == Page.ADD) add(typedWho());
            else if (renaming) rename();
            return true;
        }
        return nick.focused() ? nick.key(event) : name.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return nick.focused() ? nick.chr(event) : name.chr(event);
    }
}
