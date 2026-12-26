package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;

/** Who owes whom how much: written down for both, with a reminder. No money passes through the phone. */
public class DebtsApp extends App {
    private static final float ADD_Y = Phone.STATUS + 62, LIST_Y = ADD_Y + 34, ROW = 56;
    private static final int RED = 0xFFFF3B30, GREEN = 0xFF34C759;

    /** state: 0 waits for the debtor to agree, 1 open, 2 the debtor says it is paid. */
    private record Debt(long id, String nick, boolean owed, long amount, String note, int state) {
    }

    private record Button(float x, float y, float w, String label, Debt debt, String op) {
    }

    private List<Debt> list = new ArrayList<>();
    private final List<Button> buttons = new ArrayList<>();
    private final TextField nick = new TextField(16), amount = new TextField(9), note = new TextField(60);
    private boolean form, theyOwe = true;
    private float scroll, scrollMax;
    private String message;
    private long messageAt;
    /** The list was asked for since the line came up; told about one's debts once. */
    private boolean asked, reminded;

    public DebtsApp() {
        super("debts");
        Messenger.HANDLERS.put("debts", this::received);
        Messenger.HANDLERS.put("debt_error", m -> say(tr("uphone.debts.error." + m.get("code").getAsString())));
        Messenger.HANDLERS.put("debt_news", m -> {
            String from = PhoneConfig.nameOf(m.get("from").getAsString());
            Banner.notify(this, title(), I18n.get("uphone.debts.news." + m.get("kind").getAsString(), from, m.get("amount").getAsLong()));
        });
    }

    private void received(JsonObject m) {
        List<Debt> read = new ArrayList<>();
        for (JsonElement e : m.getAsJsonArray("list")) {
            JsonObject d = e.getAsJsonObject();
            read.add(new Debt(d.get("id").getAsLong(), d.get("nick").getAsString(), d.get("owed").getAsBoolean(),
                    d.get("amount").getAsLong(), d.get("note").getAsString(), d.get("state").getAsInt()));
        }
        list = read;
        if (reminded) return;
        reminded = true;
        long mine = list.stream().filter(d -> !d.owed && d.state == 1).mapToLong(d -> d.amount).sum();
        long wait = list.stream().filter(d -> !d.owed && d.state == 0).count() + list.stream().filter(d -> d.owed && d.state == 2).count();
        if (mine > 0) Banner.notify(this, title(), I18n.get("uphone.debts.you_owe", mine));
        else if (wait > 0) Banner.notify(this, title(), I18n.get("uphone.debts.waiting"));
    }

    /** Debts are kept by the relay only: a game server has none of them. */
    private static boolean kept() {
        return Relay.more() && !Relay.game();
    }

    @Override
    public void backgroundTick() {
        if (!kept()) {
            asked = false;
            return;
        }
        if (!asked) asked = Relay.send(Relay.json("debts"));
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        form = false;
        scroll = 0;
        asked = false;
    }

    private void say(String text) {
        message = text;
        messageAt = System.currentTimeMillis();
    }

    private void act(Debt d, String op) {
        if (op.equals("pay")) {
            // Only put into the chat: the player sends it, and then says it is paid.
            Minecraft.getInstance().gui.setScreen(new ChatScreen("/pay " + d.nick + " " + d.amount, false));
            return;
        }
        JsonObject o = Relay.json("debt_act");
        o.addProperty("id", d.id);
        o.addProperty("op", op);
        Relay.send(o);
        if (op.equals("remind")) say(tr("uphone.debts.reminded"));
    }

    private void add() {
        long sum;
        try {
            sum = Long.parseLong(amount.value().strip());
        } catch (NumberFormatException e) {
            say(tr("uphone.debts.error.amount"));
            return;
        }
        if (sum < 1 || nick.value().isBlank()) {
            say(tr(sum < 1 ? "uphone.debts.error.amount" : "uphone.debts.error.nobody"));
            return;
        }
        JsonObject o = Relay.json("debt_add");
        o.addProperty("nick", nick.value().strip());
        o.addProperty("amount", sum);
        o.addProperty("note", note.value().strip());
        o.addProperty("theyOwe", theyOwe);
        if (!Relay.send(o)) return;
        form = false;
        nick.set("");
        amount.set("");
        note.set("");
        unfocus();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        buttons.clear();
        if (!kept()) {
            Draw.centered(g, Draw.fit(tr(Relay.game() ? "uphone.debts.game_server" : Relay.status() == Relay.Status.ONLINE ? "uphone.feed.old_server" : "uphone.feed.offline"), w - 16), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        long in = list.stream().filter(d -> d.owed && d.state > 0).mapToLong(d -> d.amount).sum();
        long out = list.stream().filter(d -> !d.owed && d.state > 0).mapToLong(d -> d.amount).sum();
        Draw.text(g, tr("uphone.debts.in", in), 16, Phone.STATUS + 40, GREEN);
        Draw.right(g, tr("uphone.debts.out", out), w - 16, Phone.STATUS + 40, RED);
        Draw.roundRect(g, 12, ADD_Y, w - 24, 24, 9, Ui.BLUE);
        Draw.centered(g, tr(form ? "uphone.debts.cancel" : "uphone.debts.add"), w / 2f, ADD_Y + 8, 0xFFFFFFFF);
        if (form) {
            renderForm(g);
        } else {
            renderList(g);
        }
        if (message != null && System.currentTimeMillis() - messageAt < 4000) {
            String shown = Draw.fit(message, w - 40);
            float mw = Draw.font().width(shown) + 20;
            Draw.roundRect(g, (w - mw) / 2, Phone.H - 40, mw, 20, 10, 0xE6333336);
            Draw.centered(g, shown, w / 2f, Phone.H - 34, 0xFFFFFFFF);
        }
    }

    private void renderForm(GuiGraphicsExtractor g) {
        int w = Phone.W;
        float half = (w - 30) / 2f;
        for (int i = 0; i < 2; i++) {
            boolean on = theyOwe == (i == 0);
            float x = 12 + i * (half + 6);
            Draw.roundRect(g, x, LIST_Y, half, 22, 9, on ? Ui.BLUE : Ui.CELL);
            Draw.centered(g, Draw.fit(tr(i == 0 ? "uphone.debts.they" : "uphone.debts.i"), half - 6), x + half / 2, LIST_Y + 7,
                    on ? 0xFFFFFFFF : Ui.LABEL);
        }
        TextField[] fields = {nick, amount, note};
        String[] hints = {"uphone.debts.nick", "uphone.debts.amount", "uphone.debts.note"};
        for (int i = 0; i < 3; i++) {
            float y = LIST_Y + 30 + i * 30;
            fields[i].placeholder = tr(hints[i]);
            Draw.roundRect(g, 12, y, w - 24, 24, 9, Ui.CELL);
            fields[i].render(g, 22, y + 8, w - 44, Ui.LABEL, 0xFFB0B0B5);
        }
        Draw.roundRect(g, 12, LIST_Y + 122, w - 24, 26, 13, GREEN);
        Draw.centered(g, tr("uphone.debts.save"), w / 2f, LIST_Y + 131, 0xFFFFFFFF);
    }

    private void renderList(GuiGraphicsExtractor g) {
        int w = Phone.W;
        float bottom = Phone.H - 14;
        if (list.isEmpty()) Draw.centered(g, tr("uphone.debts.none"), w / 2f, 190, Ui.SECONDARY);
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Debt d = list.get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(d.nick), w - 100), 20, y + 6, Ui.LABEL);
            Draw.right(g, (d.owed ? "+" : "−") + d.amount, w - 20, y + 6, d.owed ? GREEN : RED);
            String state = d.state == 0 ? tr(d.owed ? "uphone.debts.state.wait" : "uphone.debts.state.asks")
                    : d.state == 2 ? tr(d.owed ? "uphone.debts.state.says" : "uphone.debts.state.said") : "";
            String line = state.isEmpty() ? d.note : state;
            Draw.text(g, Draw.fit(line, w - 44), 20, y + 19, Ui.SECONDARY);
            float by = y + 33;
            if (d.owed) {
                if (d.state == 2) {
                    button(g, 20, by, "uphone.debts.confirm", d, "close");
                    button(g, 100, by, "uphone.debts.deny", d, "deny");
                } else {
                    button(g, 20, by, d.state == 0 ? "uphone.debts.cancel" : "uphone.debts.close", d, "close");
                    if (d.state == 1) button(g, 100, by, "uphone.debts.remind", d, "remind");
                }
            } else if (d.state == 0) {
                button(g, 20, by, "uphone.debts.accept", d, "accept");
                button(g, 100, by, "uphone.debts.decline", d, "decline");
            } else if (d.state == 1) {
                button(g, 20, by, "uphone.debts.pay", d, "pay");
                button(g, 100, by, "uphone.debts.paid", d, "paid");
            }
        }
        g.disableScissor();
        scrollMax = Math.max(0, list.size() * ROW - (bottom - LIST_Y));
        scroll = Math.min(scroll, scrollMax);
    }

    private void button(GuiGraphicsExtractor g, float x, float y, String key, Debt d, String op) {
        Draw.roundRect(g, x, y, 74, 15, 7, Ui.TINT);
        Draw.centered(g, Draw.fit(tr(key), 70), x + 37, y + 4, Ui.BLUE);
        buttons.add(new Button(x, y, 74, key, d, op));
    }

    @Override
    public boolean click(double mx, double my) {
        if (!kept()) return false;
        int w = Phone.W;
        unfocus();
        if (Draw.inside(mx, my, 12, ADD_Y, w - 24, 24)) {
            form = !form;
        } else if (form) {
            float half = (w - 30) / 2f;
            TextField[] fields = {nick, amount, note};
            if (Draw.inside(mx, my, 12, LIST_Y, half, 22)) theyOwe = true;
            else if (Draw.inside(mx, my, 18 + half, LIST_Y, half, 22)) theyOwe = false;
            else if (Draw.inside(mx, my, 12, LIST_Y + 122, w - 24, 26)) add();
            else {
                for (int i = 0; i < 3; i++) if (Draw.inside(mx, my, 12, LIST_Y + 30 + i * 30, w - 24, 24)) fields[i].focus(true);
                return true;
            }
        } else {
            if (my < LIST_Y) return false;
            Button hit = buttons.stream().filter(b -> Draw.inside(mx, my, b.x, b.y, b.w, 15)).findFirst().orElse(null);
            if (hit == null) return false;
            act(hit.debt, hit.op);
        }
        phone.click();
        return true;
    }

    @Override
    public boolean back() {
        if (!form) return false;
        form = false;
        unfocus();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 20));
        return true;
    }

    @Override
    public void unfocus() {
        nick.focus(false);
        amount.focus(false);
        note.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return nick.focused() || amount.focused() || note.focused();
    }

    private TextField focused() {
        return nick.focused() ? nick : amount.focused() ? amount : note;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) add();
        else focused().key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return focused().chr(event);
    }
}
