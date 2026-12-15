package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Dark;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.ui.Waypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.FormattedText;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The darknet: Sulana, contracts, places for sale, the sniffer, a borrowed name and the anonymous chat. */
public class DarkApp extends App {
    private enum Page { HOME, WALLET, JOBS, JOB_NEW, LOTS, LOT_NEW, SNIFFER, MASK, ONION, DISPUTES, GRANT }

    private record Hit(float x, float y, float w, float h, Runnable run) {
    }

    private record Btn(String label, int fill, Runnable run) {
    }

    private static final int PURPLE = 0xFF7440C8, GREEN = 0xFF2E8B57, RED = 0xFFB03A48, GREY = 0xFF3A3450;
    private static final int PANEL = 0xFF1C1828, DIM = 0xFF8E8AA0, WHITE = 0xFFFFFFFF;
    private static final float TOP = Phone.STATUS + 44; // clear of the large title
    private static final String[] JOB_KINDS = {"kill", "sabotage", "steal"}, LOT_KINDS = {"base", "dungeon", "resource"};

    private final TextField amount = new TextField(7), target = new TextField(16), note = new TextField(120),
            words = new TextField(200), name = new TextField(16);
    private final List<TextField> fields = List.of(amount, target, note, words, name);
    /** What can be pressed, as last drawn. */
    private final List<Hit> hits = new ArrayList<>();
    private Page page = Page.HOME;
    private float scroll, y, bottom;
    private int kind;
    private long askedAt, paidAt;

    public DarkApp() {
        super("dark");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF0C0A12;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        go(Page.HOME);
        askedAt = 0;
    }

    private void go(Page next) {
        if (page == Page.ONION && next != Page.ONION) Dark.leave();
        page = next;
        scroll = 0;
        kind = 0;
        unfocus();
        for (TextField f : List.of(amount, target, note, words)) f.set("");
    }


    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        hits.clear();
        int w = Phone.W;
        Ui.largeTitle(g, page == Page.HOME ? title() : tr("uphone.dark.page." + page.name().toLowerCase(java.util.Locale.ROOT)), WHITE);
        if (page != Page.HOME) {
            Draw.circle(g, w - 24, Phone.STATUS + 18, 11, GREY);
            Draw.centered(g, "<", w - 24, Phone.STATUS + 14, WHITE);
            hits.add(new Hit(w - 36, Phone.STATUS + 6, 24, 24, this::back));
        }
        if (Relay.status() != Relay.Status.ONLINE || !Dark.supported()) {
            Pocket.wrap(g, tr(Relay.status() == Relay.Status.ONLINE ? "uphone.dark.old_relay" : "uphone.dark.offline"),
                    w / 2f, 140, w - 30, DIM, true);
            return;
        }
        if (Dark.stale() && System.currentTimeMillis() - askedAt > 1000 || System.currentTimeMillis() - askedAt > 15_000) {
            askedAt = System.currentTimeMillis();
            Dark.ask("state");
        }
        if (page == Page.ONION) {
            room(g, mx, my);
            return;
        }
        JsonObject s = Dark.state();
        if (s == null) {
            Draw.centered(g, "…", w / 2f, 140, DIM);
            return;
        }
        float end = Phone.H - 14;
        scroll = Math.max(0, Math.min(scroll, bottom - end));
        y = TOP - scroll;
        Draw.clip(g, 0, (int) TOP, w, (int) end);
        if (!s.get("agreed").getAsBoolean()) warning(g, mx, my);
        else switch (page) {
            case HOME -> home(g, mx, my, s);
            case WALLET -> wallet(g, mx, my, s);
            case JOBS -> jobs(g, mx, my, s);
            case JOB_NEW -> newJob(g, mx, my);
            case LOTS -> lots(g, mx, my, s);
            case LOT_NEW -> newLot(g, mx, my);
            case SNIFFER -> sniffer(g, mx, my, s);
            case MASK -> mask(g, mx, my);
            case DISPUTES -> disputes(g, mx, my, s);
            case GRANT -> grant(g, mx, my);
            default -> {
            }
        }
        g.disableScissor();
        bottom = y + scroll;
    }

    private void text(GuiGraphicsExtractor g, String words, int color) {
        y = Pocket.wrap(g, words, 14, y, Phone.W - 28, color, false) + 6;
    }

    /** Only what is in view can be pressed. */
    private void hit(float x, float top, float w, float h, Runnable run) {
        if (top + h / 2 > TOP && top + h / 2 < Phone.H - 14) hits.add(new Hit(x, top, w, h, run));
    }

    private void press(GuiGraphicsExtractor g, double mx, double my, float x, float top, float w, Btn b) {
        Pocket.button(g, mx, my, x, top, w, 22, b.label(), b.fill(), WHITE);
        hit(x, top, w, 22, b.run());
    }

    private void row(GuiGraphicsExtractor g, double mx, double my, Btn... buttons) {
        float w = (Phone.W - 24 - 6 * (buttons.length - 1)) / (float) buttons.length;
        for (int i = 0; i < buttons.length; i++) press(g, mx, my, 12 + i * (w + 6), y, w, buttons[i]);
        y += 28;
    }

    private void input(GuiGraphicsExtractor g, TextField field, String placeholder) {
        int w = Phone.W;
        field.placeholder = tr(placeholder);
        Draw.roundRect(g, 12, y, w - 24, 24, 9, PANEL);
        field.render(g, 22, y + 8, w - 44, WHITE, DIM);
        hit(12, y, w - 24, 24, () -> field.focus(true));
        y += 30;
    }

    private void chips(GuiGraphicsExtractor g, double mx, double my, String prefix, String[] keys, IntConsumer pick) {
        Btn[] buttons = new Btn[keys.length];
        for (int i = 0; i < keys.length; i++) {
            int at = i;
            buttons[i] = new Btn(tr(prefix + keys[i]), i == kind ? PURPLE : GREY, () -> pick.accept(at));
        }
        row(g, mx, my, buttons);
    }

    /** A block of lines with its buttons under them. The first line is the heading. */
    private void card(GuiGraphicsExtractor g, double mx, double my, List<String> lines, List<Btn> buttons) {
        int w = Phone.W;
        int rows = 0;
        for (String line : lines) rows += Draw.font().split(FormattedText.of(line), w - 44).size();
        float h = 12 + rows * 10 + (buttons.isEmpty() ? 0 : 28);
        Draw.roundRect(g, 12, y, w - 24, h, 10, PANEL);
        float line = y + 7;
        for (int i = 0; i < lines.size(); i++) line = Pocket.wrap(g, lines.get(i), 22, line, w - 44, i == 0 ? WHITE : DIM, false);
        if (!buttons.isEmpty()) {
            float each = (w - 36 - 6 * (buttons.size() - 1)) / (float) buttons.size();
            for (int i = 0; i < buttons.size(); i++) press(g, mx, my, 18 + i * (each + 6), y + h - 28, each, buttons.get(i));
        }
        y += h + 6;
    }

    private void warning(GuiGraphicsExtractor g, double mx, double my) {
        text(g, tr("uphone.dark.warning"), WHITE);
        row(g, mx, my, new Btn(tr("uphone.dark.agree"), PURPLE, () -> Dark.ask("agree")));
    }

    private void home(GuiGraphicsExtractor g, double mx, double my, JsonObject s) {
        int w = Phone.W;
        Draw.roundRect(g, 12, y, w - 24, 62, 12, PANEL);
        Draw.centered(g, s.get("sul").getAsInt() + " SUL", w / 2f, y + 10, WHITE);
        int trace = s.get("trace").getAsInt();
        Draw.centered(g, Draw.fit(tr("uphone.dark.trace", trace), w - 40), w / 2f, y + 28, DIM);
        Draw.roundRect(g, 24, y + 44, w - 48, 8, 4, GREY);
        if (trace > 0) Draw.roundRect(g, 24, y + 44, Math.max(8, (w - 48) * trace / 100f), 8, 4, trace >= 75 ? RED : PURPLE);
        y += 70;
        long vpn = s.get("vpn").getAsLong();
        int burners = s.get("burners").getAsInt();
        boolean armed = s.get("armed").getAsBoolean();
        text(g, vpn > 0 ? tr("uphone.dark.vpn_on", vpn / 3_600_000 + 1) : tr("uphone.dark.vpn_off"), vpn > 0 ? WHITE : DIM);
        row(g, mx, my, new Btn(tr("uphone.dark.vpn_buy"), GREY, () -> Dark.ask("vpn")));
        text(g, tr(armed ? "uphone.dark.burner_in" : "uphone.dark.burners", burners), armed ? WHITE : DIM);
        row(g, mx, my, new Btn(tr("uphone.dark.burner_buy"), GREY, () -> Dark.ask("burner")),
                new Btn(tr(armed ? "uphone.dark.burner_out" : "uphone.dark.burner_arm"), armed ? PURPLE : GREY, () -> {
                    JsonObject o = Dark.frame("arm");
                    o.addProperty("on", !armed);
                    Dark.send(o);
                }));
        y += 4;
        for (Page p : new Page[]{Page.JOBS, Page.LOTS, Page.SNIFFER, Page.MASK, Page.ONION, Page.WALLET}) {
            row(g, mx, my, new Btn(tr("uphone.dark.page." + p.name().toLowerCase(java.util.Locale.ROOT)), PURPLE, () -> go(p)));
        }
        if (s.has("grant")) row(g, mx, my, new Btn(tr("uphone.dark.page.grant"), GREEN, () -> go(Page.GRANT)));
        if (s.has("disputes")) {
            int open = s.getAsJsonArray("disputes").size() + s.getAsJsonArray("cashouts").size();
            row(g, mx, my, new Btn(tr("uphone.dark.page.disputes") + (open > 0 ? " · " + open : ""), RED, () -> go(Page.DISPUTES)));
        }
    }

    // ---- money ----

    private int typed() {
        try {
            return Math.max(0, Integer.parseInt(amount.value().strip()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Money is sent in the game, where the seller's phone sees it and tells the relay. */
    private void buy() {
        int sum = typed();
        var net = Minecraft.getInstance().getConnection();
        // A double press must not pay twice.
        if (sum < 1 || sum > 1_000_000 || net == null || !Shop.onShopServer() || System.currentTimeMillis() - paidAt < 15_000) return;
        paidAt = System.currentTimeMillis();
        net.sendCommand("pay " + Shop.SELLER + " " + sum + " uphone " + Dark.TOPUP);
        amount.set("");
    }

    private void wallet(GuiGraphicsExtractor g, double mx, double my, JsonObject s) {
        text(g, s.get("sul").getAsInt() + " SUL", WHITE);
        // Money is not offered while the seller's phone could not read it; a relay that does not say has no such doubt.
        boolean reads = !s.has("topup") || s.get("topup").getAsBoolean();
        boolean here = Shop.onShopServer() && !Shop.seller() && reads;
        text(g, tr(here ? "uphone.dark.wallet" : reads ? "uphone.dark.wallet_away" : "uphone.dark.wallet_wait"), DIM);
        input(g, amount, "uphone.dark.sum");
        if (here) row(g, mx, my, new Btn(tr("uphone.dark.buy_sul"), PURPLE, this::buy));
        row(g, mx, my, new Btn(tr("uphone.dark.cashout"), GREY, () -> {
            if (typed() == 0) return;
            JsonObject o = Dark.frame("cashout");
            o.addProperty("amount", typed());
            if (Dark.send(o)) amount.set("");
        }));
        if (Shop.seller()) return; // the seller's own list is with the disputes
        for (JsonElement e : s.getAsJsonArray("cashouts")) {
            card(g, mx, my, List.of(tr("uphone.dark.cashout_wait", e.getAsJsonObject().get("amount").getAsInt())), List.of());
        }
    }

    // ---- contracts ----

    private void act(String op, int id, Consumer<JsonObject> more) {
        JsonObject o = Dark.frame(op);
        o.addProperty("id", id);
        more.accept(o);
        Dark.send(o);
    }

    private Btn close(String op, int id, String how, String label, int fill) {
        return new Btn(tr(label), fill, () -> act(op, id, o -> o.addProperty("how", how)));
    }

    private void jobs(GuiGraphicsExtractor g, double mx, double my, JsonObject s) {
        row(g, mx, my, new Btn(tr("uphone.dark.page.job_new"), PURPLE, () -> go(Page.JOB_NEW)));
        if (s.getAsJsonArray("jobs").isEmpty()) text(g, tr("uphone.dark.no_jobs"), DIM);
        for (JsonElement e : s.getAsJsonArray("jobs")) {
            JsonObject j = e.getAsJsonObject();
            int id = j.get("id").getAsInt(), state = j.get("state").getAsInt();
            boolean mine = j.get("mine").getAsBoolean(), working = j.get("working").getAsBoolean();
            List<String> lines = new ArrayList<>();
            lines.add(j.get("reward").getAsInt() + " SUL · " + tr("uphone.dark.job." + j.get("kind").getAsString()));
            lines.add(j.get("target").getAsString());
            if (!j.get("note").getAsString().isEmpty()) lines.add(j.get("note").getAsString());
            if (mine || working) lines.add(tr((mine ? "uphone.dark.mine." : "uphone.dark.working.") + state));
            if (elsewhere(j)) lines.add(tr("uphone.dark.server", j.get("server").getAsString()));
            List<Btn> buttons = new ArrayList<>();
            if (!mine && state == 0) {
                buttons.add(new Btn(tr("uphone.dark.take"), PURPLE, () -> act("job_take", id, o -> {
                })));
            }
            if (working && state == 1) {
                buttons.add(new Btn(tr("uphone.dark.done"), GREEN, () -> act("job_report", id, o -> o.addProperty("done", true))));
                buttons.add(new Btn(tr("uphone.dark.give_up"), GREY, () -> act("job_report", id, o -> o.addProperty("done", false))));
            }
            if (mine && state == 0) buttons.add(close("job_close", id, "cancel", "uphone.dark.cancel", GREY));
            if (mine && (state == 1 || state == 2)) buttons.add(close("job_close", id, "pay", "uphone.dark.pay", GREEN));
            if (mine && state == 2) buttons.add(close("job_close", id, "dispute", "uphone.dark.dispute", RED));
            card(g, mx, my, lines, buttons);
        }
    }

    private void newJob(GuiGraphicsExtractor g, double mx, double my) {
        chips(g, mx, my, "uphone.dark.job.", JOB_KINDS, i -> kind = i);
        String job = JOB_KINDS[kind];
        if (job.equals("sabotage")) text(g, tr("uphone.dark.here"), DIM);
        else input(g, target, "uphone.dark.target");
        input(g, note, job.equals("steal") ? "uphone.dark.item" : "uphone.dark.note");
        input(g, amount, "uphone.dark.reward");
        text(g, tr("uphone.dark.escrow"), DIM);
        row(g, mx, my, new Btn(tr("uphone.dark.post"), PURPLE, () -> {
            JsonObject o = Dark.frame("job_post");
            o.addProperty("kind", job);
            o.addProperty("target", target.value().strip());
            if (job.equals("sabotage") && Dark.at() != null) o.add("spot", Dark.at());
            o.addProperty("note", note.value().strip());
            o.addProperty("reward", typed());
            if (typed() > 0 && Dark.send(o)) go(Page.JOBS);
        }));
    }

    // ---- places for sale ----

    private void lots(GuiGraphicsExtractor g, double mx, double my, JsonObject s) {
        row(g, mx, my, new Btn(tr("uphone.dark.page.lot_new"), PURPLE, () -> go(Page.LOT_NEW)));
        if (s.getAsJsonArray("lots").isEmpty()) text(g, tr("uphone.dark.no_lots"), DIM);
        for (JsonElement e : s.getAsJsonArray("lots")) {
            JsonObject l = e.getAsJsonObject();
            int id = l.get("id").getAsInt(), state = l.get("state").getAsInt(), price = l.get("price").getAsInt();
            boolean mine = l.get("mine").getAsBoolean(), bought = l.get("bought").getAsBoolean();
            List<String> lines = new ArrayList<>();
            lines.add(price + " SUL · " + tr("uphone.dark.lot." + l.get("kind").getAsString()));
            lines.add(l.get("note").getAsString());
            lines.add(tr("uphone.dark.deposit", l.get("deposit").getAsInt()));
            if (mine || bought) lines.add(tr("uphone.dark.lot_state." + state));
            List<Btn> buttons = new ArrayList<>();
            if (l.has("x")) {
                lines.add(place(l));
                // An arrow to it would lead to the same spot of the wrong world.
                if (elsewhere(l)) lines.add(tr("uphone.dark.server", l.get("server").getAsString()));
                else buttons.add(mark(l, l.get("note").getAsString()));
            }
            if (!mine && state == 0) {
                buttons.add(new Btn(tr("uphone.dark.buy"), PURPLE, () -> act("lot_buy", id, o -> o.addProperty("price", price))));
            }
            if (mine && state == 0) buttons.add(close("lot_close", id, "cancel", "uphone.dark.cancel", GREY));
            if (bought && state == 1) {
                buttons.add(close("lot_close", id, "pay", "uphone.dark.all_good", GREEN));
                buttons.add(close("lot_close", id, "dispute", "uphone.dark.scam", RED));
            }
            card(g, mx, my, lines, buttons);
        }
    }

    /** A deal of the player's own made on another server. */
    private static boolean elsewhere(JsonObject deal) {
        return deal.has("server") && !deal.get("server").getAsString().equals(Locations.server(Minecraft.getInstance()));
    }

    private static String place(JsonObject l) {
        return l.get("x").getAsInt() + " " + l.get("y").getAsInt() + " " + l.get("z").getAsInt()
                + (l.has("dim") ? " · " + Pocket.dimensionName(l.get("dim").getAsString()) : "");
    }

    /** Sets the arrow on the screen to a place. */
    private Btn mark(JsonObject l, String label) {
        String dim = l.has("dim") ? l.get("dim").getAsString() : Pocket.dimension();
        int x = l.get("x").getAsInt(), height = l.get("y").getAsInt(), z = l.get("z").getAsInt();
        boolean leading = Waypoint.leadsTo(dim, x, z);
        return new Btn(tr(leading ? "uphone.dark.marked" : "uphone.dark.mark"), leading ? GREEN : GREY,
                () -> Waypoint.set(Waypoint.target(label, dim, x, height, z, true)));
    }

    private void newLot(GuiGraphicsExtractor g, double mx, double my) {
        chips(g, mx, my, "uphone.dark.lot.", LOT_KINDS, i -> kind = i);
        text(g, tr("uphone.dark.lot_here"), DIM);
        text(g, tr("uphone.dark.lot_rule"), 0xFFFFB454);
        input(g, note, "uphone.dark.teaser");
        input(g, amount, "uphone.dark.price");
        text(g, tr("uphone.dark.deposit", (typed() + 4) / 5), DIM);
        row(g, mx, my, new Btn(tr("uphone.dark.post"), PURPLE, () -> {
            JsonObject o = Dark.frame("lot_post");
            o.addProperty("kind", LOT_KINDS[kind]);
            o.addProperty("note", note.value().strip());
            o.addProperty("price", typed());
            if (typed() > 0 && !note.value().isBlank() && Dark.send(o)) go(Page.LOTS);
        }));
    }

    // ---- the sniffer, the borrowed name, the referee ----

    private void sniffer(GuiGraphicsExtractor g, double mx, double my, JsonObject s) {
        text(g, tr("uphone.dark.sniffer"), DIM);
        long wait = (Math.max(0, s.get("scanIn").getAsLong() - Dark.age()) + 999) / 1000;
        row(g, mx, my, new Btn(wait > 0 ? tr("uphone.dark.scan_wait", wait) : tr("uphone.dark.scan"), wait > 0 ? GREY : PURPLE,
                () -> Dark.ask("scan")));
        JsonObject scan = Dark.scan();
        if (scan == null) return;
        text(g, tr("uphone.dark.scanned", scan.getAsJsonArray("found").size()), WHITE);
        for (JsonElement e : scan.getAsJsonArray("found")) {
            JsonObject p = e.getAsJsonObject();
            double px = p.get("x").getAsInt(), pz = p.get("z").getAsInt();
            card(g, mx, my, List.of(place(p), Pocket.far(px, pz) + " m " + Pocket.arrow(px, pz)),
                    List.of(mark(p, tr("app.uphone.stash"))));
        }
    }

    private void mask(GuiGraphicsExtractor g, double mx, double my) {
        boolean on = !Dark.mask().isEmpty();
        text(g, tr("uphone.dark.mask"), DIM);
        text(g, on ? tr("uphone.dark.as", Dark.mask()) : tr("uphone.dark.mask_off"), on ? WHITE : DIM);
        input(g, name, "uphone.dark.mask_name");
        row(g, mx, my, new Btn(tr("uphone.dark.mask_on"), PURPLE, () -> {
            if (Pocket.nick(name.value().strip())) Dark.mask(name.value().strip());
            unfocus();
        }), new Btn(tr("uphone.dark.mask_stop"), GREY, () -> Dark.mask("")));
    }

    /** The author's and the cashier's: Sulana given to a player. */
    private void grant(GuiGraphicsExtractor g, double mx, double my) {
        text(g, tr("uphone.dark.grant"), DIM);
        input(g, target, "uphone.dark.target");
        input(g, amount, "uphone.dark.grant_sum");
        row(g, mx, my, new Btn(tr("uphone.dark.grant_go"), GREEN, () -> {
            String who = target.value().strip();
            if (typed() < 1 || !Pocket.nick(who)) return;
            JsonObject o = Dark.frame("grant");
            o.addProperty("to", who);
            o.addProperty("sum", typed());
            if (Dark.send(o)) {
                target.set("");
                amount.set("");
            }
            unfocus();
        }));
    }

    private void disputes(GuiGraphicsExtractor g, double mx, double my, JsonObject s) {
        if (!s.has("disputes")) return;
        for (JsonElement e : s.getAsJsonArray("cashouts")) {
            JsonObject c = e.getAsJsonObject();
            card(g, mx, my, List.of(tr("uphone.dark.cashout_of", c.get("nick").getAsString(), c.get("amount").getAsInt())),
                    verdict("cashout", c.get("id").getAsInt(), "uphone.dark.paid_out", "uphone.dark.refuse"));
        }
        for (JsonElement e : s.getAsJsonArray("disputes")) {
            JsonObject d = e.getAsJsonObject();
            boolean job = d.get("of").getAsString().equals("job");
            List<String> lines = new ArrayList<>();
            lines.add(job ? d.get("reward").getAsInt() + " SUL · " + tr("uphone.dark.job." + d.get("kind").getAsString())
                    : d.get("price").getAsInt() + " SUL · " + tr("uphone.dark.lot." + d.get("kind").getAsString()));
            lines.add(job ? d.get("client").getAsString() + " → " + d.get("worker").getAsString()
                    : d.get("seller").getAsString() + " → " + d.get("buyer").getAsString());
            if (job) lines.add(d.get("target").getAsString());
            else lines.add(place(d));
            lines.add(d.get("note").getAsString() + " · " + d.get("server").getAsString());
            card(g, mx, my, lines, verdict(job ? "job" : "lot", d.get("id").getAsInt(), "uphone.dark.for_worker", "uphone.dark.for_payer"));
        }
    }

    private List<Btn> verdict(String of, int id, String yes, String no) {
        Consumer<Boolean> say = pay -> act("verdict", id, o -> {
            o.addProperty("of", of);
            o.addProperty("pay", pay);
        });
        return List.of(new Btn(tr(yes), GREEN, () -> say.accept(true)), new Btn(tr(no), RED, () -> say.accept(false)));
    }

    // ---- the anonymous chat ----

    private void room(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Dark.join();
        Draw.centered(g, Draw.fit(tr("uphone.dark.you", Dark.alias()), w - 16), w / 2f, TOP, DIM);
        float barY = Phone.H - 42, floor = barY - 6;
        Draw.clip(g, 0, (int) TOP + 14, w, (int) floor);
        List<JsonObject> msgs = Dark.onion();
        // From the last message up; the wheel moves back through them.
        scroll = Math.max(0, scroll);
        float line = floor + scroll;
        for (int i = msgs.size() - 1; i >= 0 && line > TOP; i--) {
            JsonObject m = msgs.get(i);
            boolean leak = m.has("leak");
            String said = leak ? leaked(m.getAsJsonObject("leak")) : m.get("text").getAsString();
            String from = leak ? tr("uphone.dark.leak") : m.get("from").getAsString();
            line -= 18 + 10 * Draw.font().split(FormattedText.of(said), w - 44).size();
            if (line > Phone.H) continue;
            Draw.text(g, from, 14, line + 2, leak ? 0xFFFF6B6B : from.equals(Dark.alias()) ? 0xFFB078FF : DIM);
            Pocket.wrap(g, said, 14, line + 13, w - 28, WHITE, false);
        }
        g.disableScissor();
        words.placeholder = tr("uphone.dark.say");
        Draw.roundRect(g, 12, barY, w - 52, 24, 11, PANEL);
        words.render(g, 22, barY + 8, w - 72, WHITE, DIM);
        hits.add(new Hit(12, barY, w - 52, 24, () -> words.focus(true)));
        Draw.circle(g, w - 24, barY + 12, 11, PURPLE);
        Draw.centered(g, "↑", w - 23.5f, barY + 8, WHITE);
        hits.add(new Hit(w - 36, barY, 24, 24, this::say));
    }

    private static String leaked(JsonObject l) {
        return I18n.get("uphone.dark.leaked", l.get("nick").getAsString(), l.get("x").getAsInt(), l.get("z").getAsInt(),
                Pocket.dimensionName(l.get("dim").getAsString()), l.get("server").getAsString());
    }

    private void say() {
        String text = words.value().strip();
        if (text.isEmpty()) return;
        JsonObject o = Dark.frame("onion_say");
        o.addProperty("text", text);
        if (Dark.send(o)) words.set("");
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        unfocus();
        return Pocket.tap(mx, my, (x, top) -> {
            for (Hit h : hits) {
                if (!Draw.inside(x, top, h.x(), h.y(), h.w(), h.h())) continue;
                h.run().run();
                phone.click();
                return true;
            }
            return false;
        });
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        // The chat is read from its end up, everything else from the top down.
        scroll += (float) amount * (page == Page.ONION ? 20 : -20);
        return true;
    }

    @Override
    public boolean back() {
        if (page == Page.HOME) return false;
        go(page == Page.JOB_NEW ? Page.JOBS : page == Page.LOT_NEW ? Page.LOTS : Page.HOME);
        return true;
    }

    @Override
    public void unfocus() {
        for (TextField f : fields) f.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
        Dark.leave();
    }

    private TextField focused() {
        for (TextField f : fields) if (f.focused()) return f;
        return null;
    }

    @Override
    public boolean typing() {
        return focused() != null;
    }

    @Override
    public boolean key(KeyEvent event) {
        TextField f = focused();
        if (f == null) return false;
        if (event.key() == InputConstants.KEY_RETURN && f == words) say();
        else f.key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        TextField f = focused();
        return f != null && f.chr(event);
    }
}
