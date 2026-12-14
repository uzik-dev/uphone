package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Market;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneItems;
import dev.vlads.uphone.ui.TextArea;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The marketplace: things for sale and auctions of all players, kept by the relay ({@link Market}), and reviews of the
 * sellers by those who bought from them. Nothing changes hands here: the two settle in their chat, and the "pay" button
 * only types the command into the game chat, as the wallet does. On a wide screen the app is a column in the middle.
 */
public class MarketApp extends App implements Market.Events {
    private enum Page {LIST, ITEM, NEW, SELLER}

    private static final float TOP = Phone.STATUS + 40, LIST_Y = TOP + 28, ROW = 46, VIEW = Phone.STATUS + 24, LINE = 10;
    private static final int WIDE = 340;
    private static final int GREEN = 0xFF29B34A, RED = 0xFFFF3B30, ORANGE = 0xFFFF9500, FAINT = 0xFFC7C7CC;

    /** Something to tap, in the column's own units, as drawn last. */
    private record Hit(float x, float y, float w, float h, Runnable act) {
    }

    private final List<Hit> hits = new ArrayList<>();
    private Page page = Page.LIST;
    private float listScroll, listMax, scroll, scrollMax;

    // the new listing
    private final TextField title = new TextField(Market.MAX_TITLE);
    private final TextArea about = new TextArea(Market.MAX_TEXT);
    private final TextField price = new TextField(9);
    private boolean service, auction, attach = true;
    private int hours = 1;
    private String nonce = "";
    /** When the listing was sent; 0 while none is on its way. */
    private long postingAt;

    // the listing's page
    private final TextField bid = new TextField(9);
    private final TextField buyer = new TextField(16);
    private final TextField words = new TextField(Market.MAX_REVIEW);
    private int stars;
    private long refreshedAt;

    /** What was tapped once: a second tap within three seconds deletes it. */
    private String asked = "";
    private long askedAt;
    private String note;
    private long noteAt;
    /** A command to put into the chat on the next tick, without the slash. */
    private String toChat;
    /** Deals heard of while the app was not looked at, for the badge. */
    private int unseen;
    private final Map<String, ItemStack> icons = new HashMap<>();

    public MarketApp() {
        super("market");
        Market.init(this);
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        words.placeholder = tr("uphone.market.review_hint");
        page = Page.LIST;
        asked = "";
        listScroll = 0;
        Market.reload(unseen > 0); // news of a deal: straight to one's own
        unseen = 0;
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public int badge() {
        return unseen;
    }

    @Override
    public void tick() {
        long now = System.currentTimeMillis();
        if (postingAt > 0 && (!Relay.market() || now - postingAt > 30_000)) {
            postingAt = 0;
            say(tr("uphone.market.error.failed"));
        }
        if (!Relay.market()) {
            Market.stale(); // read anew once the line is back
            return;
        }
        switch (page) {
            case LIST -> {
                if (!Market.loaded() && now - Market.askedAt() > 5_000) Market.load(0);
            }
            case ITEM -> {
                // An auction is looked at again now and then, and soon after its time is up.
                Market.Listing l = Market.open();
                if (l != null && l.auction() && !l.done() && now - refreshedAt > (now >= l.ends() ? 3_000 : 15_000)) {
                    refreshedAt = now;
                    Market.refresh();
                }
            }
            case SELLER -> {
                if (!Market.sellerLoaded() && now - Market.sellerAskedAt() > 5_000) Market.loadSeller(0);
            }
            case NEW -> {
            }
        }
    }

    @Override
    public void backgroundTick() {
        Market.tick();
        if (toChat == null) return;
        // Only typed in: sending it is the player's own Enter.
        Minecraft.getInstance().gui.setScreen(new ChatScreen("/" + toChat, false));
        toChat = null;
    }

    // ---- what the relay tells ----

    @Override
    public void posted(String sent) {
        if (!nonce.equals(sent)) return;
        postingAt = 0;
        title.set("");
        about.set("");
        price.set("");
        listScroll = 0;
        if (page == Page.NEW) {
            unfocus();
            page = Page.LIST;
        }
        say(tr("uphone.market.posted"));
    }

    @Override
    public void failed(String code, String sent) {
        if (!sent.isEmpty() && sent.equals(nonce)) postingAt = 0;
        say(tr("uphone.market.error." + code));
    }

    @Override
    public void news(List<Market.News> all) {
        List<Market.News> list = all.stream().filter(n -> n.nick().isEmpty() || !Messenger.blocked(n.nick())).toList();
        if (list.isEmpty()) return;
        Market.stale();
        Market.refresh();
        if (phone == null || !phone.onScreen() || !phone.shows(this)) unseen += list.size();
        Market.News n = list.getFirst();
        Banner.notify(this, title(), list.size() > 1 ? tr("uphone.market.news.many", list.size())
                : tr("uphone.market.news." + n.kind(), n.title(), n.sum(), PhoneConfig.nameOf(n.nick())));
    }

    // ---- pages ----

    private void say(String text) {
        note = text;
        noteAt = System.currentTimeMillis();
    }

    private void list(boolean own) {
        listScroll = 0;
        Market.reload(own);
    }

    private void compose() {
        page = Page.NEW;
        scroll = 0;
    }

    private void show(Market.Listing l) {
        Market.show(l);
        refreshedAt = System.currentTimeMillis();
        bid.set("");
        buyer.set("");
        words.set("");
        stars = 0;
        asked = "";
        scroll = 0;
        page = Page.ITEM;
    }

    private void seller(String nick) {
        Market.showSeller(nick);
        asked = "";
        scroll = 0;
        page = Page.SELLER;
    }

    @Override
    public boolean back() {
        if (page == Page.LIST) return false;
        unfocus();
        scroll = 0;
        page = page == Page.SELLER && Market.open() != null ? Page.ITEM : Page.LIST;
        return true;
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public void unfocus() {
        title.focus(false);
        about.focus(false);
        price.focus(false);
        bid.focus(false);
        buyer.focus(false);
        words.focus(false);
    }

    @Override
    public boolean typing() {
        return about.focused() || focused() != null;
    }

    private TextField focused() {
        for (TextField f : new TextField[]{title, price, bid, buyer, words}) if (f.focused()) return f;
        return null;
    }

    // ---- actions ----

    private boolean sure(String what) {
        return asked.equals(what) && System.currentTimeMillis() - askedAt < 3000;
    }

    private void confirm(String what, Runnable act) {
        if (sure(what)) {
            asked = "";
            act.run(); // it goes when the relay says it is gone
        } else {
            asked = what;
            askedAt = System.currentTimeMillis();
        }
    }

    private static ItemStack held() {
        var player = Minecraft.getInstance().player;
        if (player == null) return ItemStack.EMPTY;
        ItemStack s = player.getMainHandItem();
        if (s.isEmpty() || PhoneItems.isNamedPhone(s)) s = player.getOffhandItem();
        return PhoneItems.isNamedPhone(s) ? ItemStack.EMPTY : s;
    }

    private void post() {
        if (postingAt > 0 || !Relay.market()) return;
        String name = title.value().strip();
        int sum = number(price);
        if (name.isEmpty() || sum < 1 || sum > Market.MAX_SUM) {
            say(tr(name.isEmpty() ? "uphone.market.error.title" : "uphone.market.error.price"));
            return;
        }
        boolean offer = service && Relay.services();
        ItemStack item = attach && !offer ? held() : ItemStack.EMPTY;
        nonce = UUID.randomUUID().toString();
        if (Market.post(name, about.value().strip(), sum, auction && !offer ? hours : 0,
                item.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(item.getItem()).toString(), offer, nonce)) {
            postingAt = System.currentTimeMillis();
        }
    }

    private static int number(TextField f) {
        return f.value().isEmpty() ? 0 : Integer.parseInt(f.value()); // digits only, nine at most
    }

    private void placeBid(Market.Listing l) {
        int sum = number(bid);
        if (sum < l.minBid()) {
            say(tr("uphone.market.error.low"));
            return;
        }
        Market.bid(l.id(), sum);
        bid.set("");
    }

    private void markSold(Market.Listing l) {
        String nick = buyer.value().strip();
        if (nick.isEmpty()) say(tr("uphone.market.error.no_buyer"));
        else Market.sold(l.id(), nick);
    }

    private void sendReview(Market.Listing l) {
        if (stars == 0) say(tr("uphone.market.pick_stars"));
        else Market.review(l.id(), stars, words.value().strip());
    }

    private void write(String nick) {
        if (nick.isEmpty()) return;
        Messenger.openDm(nick);
        phone.openApp(Apps.MESSAGES, null);
    }

    // ---- drawing ----

    private static int columnW() {
        return Math.min(Phone.W, WIDE);
    }

    private static int columnX() {
        return (Phone.W - columnW()) / 2;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        hits.clear();
        Ui.column(g, columnX(), columnW(), () -> {
            switch (page) {
                case LIST -> renderList(g);
                case ITEM -> renderItem(g);
                case NEW -> renderNew(g);
                case SELLER -> renderSeller(g);
            }
        });
        if (note != null && System.currentTimeMillis() - noteAt < 4000) {
            String shown = Draw.fit(note, Phone.W - 40);
            float w = Draw.font().width(shown) + 20;
            Draw.roundRect(g, (Phone.W - w) / 2, Phone.H - 40, w, 20, 10, 0xE6333336);
            Draw.centered(g, shown, Phone.W / 2f, Phone.H - 34, 0xFFFFFFFF);
        }
    }

    private void hit(float x, float y, float w, float h, Runnable act) {
        hits.add(new Hit(x, y, w, h, act));
    }

    /** A tap target in a scrolled page: only the part in sight. */
    private void seen(float x, float y, float w, float h, float top, Runnable act) {
        float from = Math.max(y, top), to = Math.min(y + h, Phone.H - 10);
        if (to > from) hit(x, from, w, to - from, act);
    }

    private void renderList(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        boolean own = Market.mine();
        hit(0, Phone.STATUS, w - 40, TOP - Phone.STATUS, () -> list(own)); // a tap on the title reads anew
        if (Relay.market()) {
            Draw.circle(g, w - 24, Phone.STATUS + 21, 10, Ui.BLUE);
            Draw.rect(g, w - 29, Phone.STATUS + 20.25f, 10, 1.5f, 0xFFFFFFFF);
            Draw.rect(g, w - 24.75f, Phone.STATUS + 16, 1.5f, 10, 0xFFFFFFFF);
            hit(w - 40, Phone.STATUS, 40, TOP - Phone.STATUS, this::compose);
        }
        segments(g, TOP, own ? 1 : 0, i -> list(i == 1), tr("uphone.market.all"), tr("uphone.market.mine"));

        List<Market.Listing> list = Market.list();
        String status = Relay.status() != Relay.Status.ONLINE ? tr("uphone.market.offline")
                : !Relay.market() ? tr("uphone.market.old_server")
                : !list.isEmpty() ? null
                : Market.loaded() && !Market.more() ? tr(own ? "uphone.market.empty_mine" : "uphone.market.empty_all")
                : tr("uphone.market.loading");
        if (status != null) Draw.centered(g, Draw.fit(status, w - 20), w / 2f, 180, Ui.SECONDARY);
        if (!Relay.market()) return;

        float bottom = Phone.H - 10;
        listMax = Math.max(0, list.size() * ROW - (bottom - LIST_Y));
        listScroll = Math.min(listScroll, listMax);
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - listScroll;
            if (y + ROW < LIST_Y || y > bottom) continue;
            Market.Listing l = list.get(i);
            row(g, l, y);
            seen(10, y, w - 20, ROW - 4, LIST_Y, () -> show(l));
        }
        g.disableScissor();
        if (Market.loaded() && Market.more() && listScroll >= listMax - 150 && System.currentTimeMillis() - Market.askedAt() > 5_000) {
            Market.load(Market.last());
        }
    }

    private void row(GuiGraphicsExtractor g, Market.Listing l, float y) {
        int w = Phone.W;
        Draw.roundRect(g, 10, y, w - 20, ROW - 4, Ui.RADIUS, Ui.CELL);
        picture(g, l.item(), l.from(), 17, y + 7, 28);
        String sum = tr("uphone.market.sum", l.sum());
        Draw.right(g, sum, w - 18, y + 9, Ui.LABEL);
        Draw.text(g, Draw.fit(l.title(), w - 76 - Draw.font().width(sum)), 52, y + 9, Ui.LABEL);
        String state = !l.done() ? l.auction() ? tr("uphone.market.state.auction", shortLeft(l.ends()))
                : !l.offer().isEmpty() ? tr("uphone.market.state.offer") : l.service() ? tr("uphone.market.service") : ""
                : !l.sold() ? tr(l.auction() ? "uphone.market.state.ended" : "uphone.market.state.expired")
                : tr(l.bought() ? "uphone.market.state.yours" : "uphone.market.state.sold");
        Draw.right(g, state, w - 18, y + 25, l.done() ? l.bought() ? GREEN : Ui.SECONDARY : ORANGE);
        String who = PhoneConfig.nameOf(l.from()) + (l.reviews() > 0 ? " · ★ " + average(l.rating()) : "");
        Draw.text(g, Draw.fit(who, w - 76 - Draw.font().width(state)), 52, y + 25, Ui.SECONDARY);
    }

    private void header(GuiGraphicsExtractor g, String text) {
        Draw.text(g, "<", 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, Draw.fit(text, Phone.W - 80), Phone.W / 2f, Phone.STATUS + 8, Ui.LABEL);
        hit(0, Phone.STATUS, 40, VIEW - Phone.STATUS, this::back);
    }

    private void renderItem(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Market.Listing l = Market.open();
        header(g, tr(l != null && l.auction() ? "uphone.market.auction"
                : l != null && l.service() ? "uphone.market.service" : "uphone.market.listing"));
        if (l == null) {
            Draw.centered(g, tr(Market.gone() ? "uphone.market.gone" : "uphone.market.loading"), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        boolean own = l.mine();
        // An auction with bids is the moderator's alone to take down.
        if (own && !(l.auction() && !l.done() && l.bids() > 0) || Shop.seller()) {
            String what = "listing" + l.id();
            Draw.right(g, sure(what) ? tr("uphone.market.delete_sure") : "✕", w - 12, Phone.STATUS + 8, sure(what) ? RED : Ui.SECONDARY);
            hit(w - 70, Phone.STATUS, 70, VIEW - Phone.STATUS, () -> confirm(what, () -> Market.delete(l.id())));
        }

        Draw.clip(g, 0, (int) VIEW, w, Phone.H - 10);
        float y = VIEW + 4 - scroll;

        List<FormattedCharSequence> name = wrap(l.title(), w - 78);
        float card = Math.max(48, name.size() * LINE + 32);
        Draw.roundRect(g, 10, y, w - 20, card, Ui.RADIUS, Ui.CELL);
        picture(g, l.item(), l.from(), 18, y + 8, 32);
        lines(g, name, 58, y + 8, Ui.LABEL);
        Draw.text(g, tr("uphone.market.sum", l.sum()), 58, y + 11 + name.size() * LINE, 1.5f, Ui.LABEL);
        y += card + 6;

        if (l.auction()) {
            y = line(g, l.bids() > 0 ? tr("uphone.market.bids", l.bids()) : tr("uphone.market.no_bids"), y, Ui.SECONDARY);
            if (!l.done() && !l.bidder().isEmpty()) {
                boolean me = l.bidder().equalsIgnoreCase(Messenger.me());
                y = line(g, me ? tr("uphone.market.you_top") : tr("uphone.market.top", PhoneConfig.nameOf(l.bidder())), y,
                        me ? GREEN : Ui.SECONDARY);
            }
            if (!l.done()) y = line(g, tr("uphone.market.ends_in", left(l.ends())), y, ORANGE);
        }
        List<FormattedCharSequence> text = wrap(l.text(), w - 36);
        if (!text.isEmpty()) {
            Draw.roundRect(g, 10, y, w - 20, text.size() * LINE + 12, Ui.RADIUS, Ui.CELL);
            lines(g, text, 18, y + 7, Ui.LABEL);
            y += text.size() * LINE + 18;
        }

        Draw.roundRect(g, 10, y, w - 20, 30, Ui.RADIUS, Ui.CELL);
        Avatar.player(g, l.from(), 17, y + 5, 20, Ui.CELL);
        String score = l.reviews() > 0 ? "★ " + average(l.rating()) + " (" + l.reviews() + ")" : tr("uphone.market.no_reviews");
        Draw.right(g, score, w - 28, y + 11, l.reviews() > 0 ? ORANGE : Ui.SECONDARY);
        Draw.text(g, Draw.fit(PhoneConfig.nameOf(l.from()), w - 76 - Draw.font().width(score)), 43, y + 11, Ui.LABEL);
        Ui.chevron(g, w - 22, y + 11);
        seen(10, y, w - 20, 30, VIEW, () -> seller(l.from()));
        y += 36;

        if (l.done()) {
            y = line(g, !l.sold() ? tr(l.auction() ? "uphone.market.ended_none" : "uphone.market.expired")
                    : l.bought() ? tr(l.service() ? "uphone.market.you_ordered" : "uphone.market.you_got")
                    : l.buyer().isEmpty() ? tr("uphone.market.sold_hidden")
                    : tr("uphone.market.sold_to", PhoneConfig.nameOf(l.buyer())), y, l.bought() ? GREEN : Ui.SECONDARY);
        }
        if (own) {
            if (!l.done() && !l.auction()) {
                if (!l.offer().isEmpty()) {
                    y = line(g, tr("uphone.market.offer_wait", PhoneConfig.nameOf(l.offer())), y, ORANGE);
                }
                buyer.placeholder = tr(l.service() ? "uphone.market.client_hint" : "uphone.market.buyer_hint");
                y = field(g, buyer, y);
                y = button(g, tr(l.service() ? "uphone.market.mark_client" : "uphone.market.mark_sold"), y, Ui.BLUE, () -> markSold(l));
            }
            if (l.done() && !l.buyer().isEmpty()) {
                y = button(g, tr("uphone.market.write_buyer"), y, Ui.BLUE, () -> write(l.buyer()));
            }
        } else {
            if (l.service() && !l.done() && !l.offered()) y = line(g, tr("uphone.market.service_how"), y, Ui.SECONDARY);
            if (l.offered()) {
                y = line(g, tr(l.service() ? "uphone.market.offer_ask_service" : "uphone.market.offer_ask"), y, ORANGE);
                y = button(g, tr(l.service() ? "uphone.market.offer_yes_service" : "uphone.market.offer_yes"), y, GREEN,
                        () -> Market.answer(l.id(), true));
                y = button(g, tr("uphone.market.offer_no"), y, RED, () -> Market.answer(l.id(), false));
            }
            if (l.auction() && !l.done()) {
                bid.placeholder = tr("uphone.market.bid_hint", l.minBid());
                y = field(g, bid, y);
                y = button(g, tr("uphone.market.bid"), y, ORANGE, () -> placeBid(l));
            }
            if (l.bought()) {
                if (Shop.onShopServer()) {
                    y = button(g, tr("uphone.market.pay", l.sum()), y, GREEN, () -> toChat = "pay " + l.from() + " " + l.sum());
                    y = line(g, tr("uphone.market.pay_hint"), y, Ui.SECONDARY);
                } else {
                    y = line(g, tr("uphone.market.only_neft"), y, ORANGE);
                }
            }
            y = button(g, tr("uphone.market.write_seller"), y, Ui.BLUE, () -> write(l.from()));
        }

        Market.Review review = l.review();
        if (review != null) {
            y = review(g, review, y, () -> Market.deleteReview(l.id()));
        } else if (l.bought()) {
            y = line(g, tr("uphone.market.rate"), y, Ui.LABEL);
            for (int i = 0; i < 5; i++) {
                int n = i + 1;
                float x = 16 + i * 22;
                Draw.text(g, "★", x, y, 2, i < stars ? ORANGE : FAINT);
                seen(x - 3, y - 2, 22, 22, VIEW, () -> stars = n);
            }
            y += 24;
            y = field(g, words, y);
            y = button(g, tr("uphone.market.send_review"), y, Ui.BLUE, () -> sendReview(l));
        }
        g.disableScissor();
        scrollMax = Math.max(0, y + scroll - (Phone.H - 10));
        scroll = Math.min(scroll, scrollMax);
    }

    /** A review's card; the seller of the shop, who looks after the market, can delete it. */
    private float review(GuiGraphicsExtractor g, Market.Review r, float y, Runnable delete) {
        int w = Phone.W;
        List<FormattedCharSequence> text = wrap(r.text(), w - 36);
        float h = 28 + text.size() * LINE + (text.isEmpty() ? 0 : 3);
        Draw.roundRect(g, 10, y, w - 20, h, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < 5; i++) Draw.text(g, "★", 18 + i * 9, y + 5, i < r.stars() ? ORANGE : FAINT);
        String date = DateTimeFormatter.ofPattern("d MMM", Phone.locale())
                .format(Instant.ofEpochMilli(r.ts()).atZone(ZoneId.systemDefault()));
        Draw.right(g, date, w - 18, y + 5, Ui.SECONDARY);
        Draw.text(g, Draw.fit(PhoneConfig.nameOf(r.from()), w - 90), 18, y + 16, Ui.SECONDARY);
        lines(g, text, 18, y + 28, Ui.LABEL);
        if (Shop.seller()) {
            String what = "review" + r.id();
            Draw.right(g, sure(what) ? tr("uphone.market.delete_sure") : "✕", w - 18, y + 16, sure(what) ? RED : Ui.SECONDARY);
            seen(w - 80, y + 12, 70, 16, VIEW, () -> confirm(what, delete));
        }
        return y + h + 6;
    }

    private void renderNew(GuiGraphicsExtractor g) {
        int w = Phone.W;
        header(g, tr("uphone.market.new"));
        // Everything below the header, one under another: nothing may lie over the title.
        float y = VIEW + 2;
        boolean offer = service && Relay.services();
        if (Relay.services()) {
            segments(g, y, offer ? 1 : 0, i -> service = i == 1, tr("uphone.market.goods"), tr("uphone.market.service"));
            y += 26;
        }
        title.placeholder = tr(offer ? "uphone.market.service_title_hint" : "uphone.market.title_hint");
        about.placeholder = tr(offer ? "uphone.market.service_about_hint" : "uphone.market.about_hint");
        y = field(g, title, y);
        Draw.roundRect(g, 14, y, w - 28, 58, Ui.RADIUS, Ui.CELL);
        about.render(g, 24, y + 7, w - 48, 46, Ui.LABEL, 0xFF9A9AA0);
        y += 64;
        if (!offer) {
            segments(g, y, auction ? 1 : 0, i -> auction = i == 1, tr("uphone.market.sale"), tr("uphone.market.auction"));
            y += 26;
        }
        price.placeholder = tr(auction && !offer ? "uphone.market.start_hint" : "uphone.market.price_hint");
        y = field(g, price, y);
        if (auction && !offer) {
            segments(g, y, hours == 1 ? 0 : hours == 6 ? 1 : 2, i -> hours = i == 0 ? 1 : i == 1 ? 6 : 24,
                    tr("uphone.market.hours.1"), tr("uphone.market.hours.6"), tr("uphone.market.hours.24"));
            y += 26;
        }

        if (!offer) {
            ItemStack item = held();
            Draw.roundRect(g, 14, y, w - 28, 28, Ui.RADIUS, Ui.CELL);
            if (item.isEmpty()) {
                Draw.text(g, Draw.fit(tr("uphone.market.no_item"), w - 44), 22, y + 10, Ui.SECONDARY);
            } else {
                icon(g, item, 20, y + 6, 16);
                Draw.text(g, Draw.fit(item.getHoverName().getString(), w - 100), 42, y + 10, Ui.LABEL);
                Ui.toggle(g, w - 54, y + 4, attach);
                hit(14, y, w - 28, 28, () -> attach = !attach);
            }
            y += 34;
        }
        y = button(g, tr(postingAt > 0 ? "uphone.market.posting" : "uphone.market.post"), y,
                postingAt == 0 && Relay.market() ? Ui.BLUE : FAINT, this::post);
        lines(g, wrap(tr(offer ? "uphone.market.service_hint" : "uphone.market.hint"), w - 32), 16, y + 4, Ui.SECONDARY);
    }

    private void renderSeller(GuiGraphicsExtractor g) {
        int w = Phone.W;
        String nick = Market.seller();
        header(g, PhoneConfig.nameOf(nick));
        Draw.clip(g, 0, (int) VIEW, w, Phone.H - 10);
        float y = VIEW + 4 - scroll;
        Avatar.player(g, nick, w / 2f - 20, y, 40, Ui.GROUP_BG);
        y += 46;
        int count = Market.sellerReviews();
        if (count > 0) {
            Draw.centered(g, "★ " + average(Market.sellerRating()), w / 2f, y, 2, ORANGE);
            y += 22;
        }
        Draw.centered(g, !Market.sellerLoaded() ? tr("uphone.market.loading")
                : count > 0 ? tr("uphone.market.reviews", count) : tr("uphone.market.no_reviews"), w / 2f, y, Ui.SECONDARY);
        y += 16;
        if (!nick.equalsIgnoreCase(Messenger.me())) {
            y = button(g, tr("uphone.market.write_seller"), y, Ui.BLUE, () -> write(nick));
        }
        for (Market.Review r : Market.reviewList()) {
            if (Messenger.blocked(r.from())) continue;
            y = review(g, r, y, () -> Market.deleteReview(r.id()));
        }
        g.disableScissor();
        scrollMax = Math.max(0, y + scroll - (Phone.H - 10));
        scroll = Math.min(scroll, scrollMax);
        if (Market.sellerMore() && !Market.reviewList().isEmpty() && scroll >= scrollMax - 100
                && System.currentTimeMillis() - Market.sellerAskedAt() > 5_000) {
            Market.loadSeller(Market.reviewList().getLast().id());
        }
    }

    /** A row of choices, one of them picked. */
    private void segments(GuiGraphicsExtractor g, float y, int picked, java.util.function.IntConsumer pick, String... labels) {
        float each = (Phone.W - 28f) / labels.length;
        Draw.roundRect(g, 14, y, Phone.W - 28, 20, 6, 0xFFE3E3E8);
        Draw.roundRect(g, 16 + picked * each, y + 2, each - 4, 16, 5, Ui.CELL);
        for (int i = 0; i < labels.length; i++) {
            int n = i;
            Draw.centered(g, Draw.fit(labels[i], each - 6), 14 + (i + 0.5f) * each, y + 6, Ui.LABEL);
            hit(14 + i * each, y, each, 20, () -> pick.accept(n));
        }
    }

    private float field(GuiGraphicsExtractor g, TextField field, float y) {
        Draw.roundRect(g, 14, y, Phone.W - 28, 24, Ui.RADIUS, Ui.CELL);
        field.render(g, 24, y + 8, Phone.W - 48, Ui.LABEL, 0xFF9A9AA0);
        seen(14, y, Phone.W - 28, 24, VIEW, () -> field.focus(true));
        return y + 30;
    }

    private float button(GuiGraphicsExtractor g, String label, float y, int color, Runnable act) {
        Draw.roundRect(g, 14, y, Phone.W - 28, 26, 11, color);
        Draw.centered(g, Draw.fit(label, Phone.W - 40), Phone.W / 2f, y + 9, 0xFFFFFFFF);
        seen(14, y, Phone.W - 28, 26, VIEW, act);
        return y + 32;
    }

    private static float line(GuiGraphicsExtractor g, String text, float y, int color) {
        List<FormattedCharSequence> lines = wrap(text, Phone.W - 32);
        lines(g, lines, 16, y, color);
        return y + lines.size() * LINE + 4;
    }

    private static List<FormattedCharSequence> wrap(String text, float w) {
        return text.isEmpty() ? List.of() : Draw.font().split(Emoji.styled(text), (int) w);
    }

    private static void lines(GuiGraphicsExtractor g, List<FormattedCharSequence> lines, float x, float y, int color) {
        for (FormattedCharSequence line : lines) {
            g.text(Draw.font(), line, Math.round(x), Math.round(y), Draw.ink(color), false);
            y += LINE;
        }
    }

    private static String average(float rating) {
        return String.format(Phone.locale(), "%.1f", rating);
    }

    private static String left(long ends) {
        long s = Math.max(0, ends - System.currentTimeMillis()) / 1000;
        if (s >= 3600) return tr("uphone.market.left_h", s / 3600, s % 3600 / 60);
        return s >= 60 ? tr("uphone.market.left_m", s / 60) : tr("uphone.market.left_s", s);
    }

    /** For a row of the list: the biggest unit alone. */
    private static String shortLeft(long ends) {
        long s = Math.max(0, ends - System.currentTimeMillis()) / 1000;
        return s >= 3600 ? tr("uphone.market.left_hours", s / 3600) : left(ends);
    }

    /** The icon of the item the listing was posted with, else the seller's face. */
    private void picture(GuiGraphicsExtractor g, String item, String nick, float x, float y, float size) {
        ItemStack stack = icons.computeIfAbsent(item, id -> {
            Identifier key = Identifier.tryParse(id);
            return key != null && BuiltInRegistries.ITEM.containsKey(key)
                    ? new ItemStack(BuiltInRegistries.ITEM.getValue(key)) : ItemStack.EMPTY; // another mod's, say
        });
        if (stack.isEmpty()) {
            Avatar.player(g, nick, x, y, size, Ui.CELL);
        } else {
            Draw.roundRect(g, x, y, size, size, 6, Ui.GROUP_BG);
            icon(g, stack, x + 3, y + 3, size - 6);
        }
    }

    private static void icon(GuiGraphicsExtractor g, ItemStack stack, float x, float y, float size) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(size / 16, size / 16);
        g.fakeItem(stack, 0, 0);
        pose.popMatrix();
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        boolean was = typing();
        unfocus();
        double x = mx - columnX();
        if (page == Page.NEW) {
            boolean[] inAbout = new boolean[1];
            Ui.column(columnW(), () -> inAbout[0] = about.click(x, my));
            if (inAbout[0]) return true;
        }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!Draw.inside(x, my, h.x, h.y, h.w, h.h)) continue;
            h.act.run();
            phone.click();
            return true;
        }
        return was;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (page == Page.LIST) listScroll = Math.max(0, Math.min(listMax, listScroll - (float) amount * 24));
        else if (page == Page.NEW) about.scroll(amount);
        else scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 24));
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (about.focused()) return about.key(event);
        TextField f = focused();
        if (f == null) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            unfocus();
            Market.Listing l = Market.open();
            if (page != Page.ITEM || l == null) return true;
            if (f == bid) placeBid(l);
            else if (f == buyer) markSold(l);
            else if (f == words) sendReview(l);
            return true;
        }
        boolean used = f.key(event);
        keepDigits(f);
        return used;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (about.focused()) return about.chr(event);
        TextField f = focused();
        if (f == null) return false;
        boolean used = f.chr(event);
        keepDigits(f);
        return used;
    }

    /** The money fields take whole numbers only. */
    private void keepDigits(TextField f) {
        if (f == price || f == bid) f.set(f.value().replaceAll("[^0-9]", ""));
    }
}
