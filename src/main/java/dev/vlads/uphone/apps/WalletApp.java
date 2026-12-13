package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.net.Wallet;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * NeftGames money: the transfers the phone has seen ({@link Wallet}) with the sums of today and of all time, and a
 * form that opens the chat with the payment typed in. The app never sends money itself: the player presses Enter.
 * Pointing at a line of the history shows all that is known about that payment. On the open Duo the form stands
 * beside the history.
 */
public class WalletApp extends App {
    private static final float SEND_Y = 164, LIST_Y = 202, ROW = 34, OPEN_Y = 170;
    private static final int GREEN = 0xFF29B34A, RED = 0xFFFF3B30, ORANGE = 0xFFFF9500;
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,9}([.,][0-9]{1,2})?");

    private final TextField nick = new TextField(16);
    private final TextField amount = new TextField(12);
    /** The send form is open; on the open Duo it is always in sight. */
    private boolean sending;
    private float scroll;
    /** A command to put into the chat on the next tick, without the slash. */
    private String toChat;

    public WalletApp() {
        super("wallet");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        sending = false;
        scroll = 0;
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public void unfocus() {
        nick.focus(false);
        amount.focus(false);
    }

    @Override
    public boolean typing() {
        return nick.focused() || amount.focused();
    }

    @Override
    public boolean back() {
        if (!sending || Ui.broad()) return false;
        unfocus();
        sending = false;
        return true;
    }

    @Override
    public void backgroundTick() {
        if (toChat == null) return;
        // Only typed in: sending it is the player's own Enter.
        Minecraft.getInstance().gui.setScreen(new ChatScreen("/" + toChat, false));
        toChat = null;
    }

    /** The payment as typed into the form, or null while it is not complete. */
    private String command() {
        String to = nick.value().strip(), sum = amount.value();
        if (!NICK.matcher(to).matches() || !AMOUNT.matcher(sum).matches()
                || to.equalsIgnoreCase(Minecraft.getInstance().getUser().getName())) return null;
        sum = sum.replace(',', '.');
        return Double.parseDouble(sum) > 0 ? "pay " + to + " " + sum : null;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (Ui.broad()) {
            int half = Phone.W / 2;
            Ui.column(g, 0, half, () -> renderHistory(g, mx, my, true));
            Ui.column(g, half, half, () -> renderSend(g, mx - half, my, false));
            Draw.rect(g, half - 0.5f, Phone.STATUS, 0.5f, Phone.H - Phone.STATUS, Ui.SEPARATOR);
        } else if (sending) {
            renderSend(g, mx, my, true);
        } else {
            renderHistory(g, mx, my, false);
        }
    }

    /** Where the list starts: under the "send" button, which the open Duo does not need. */
    private static float listTop(boolean broad) {
        return broad ? SEND_Y : LIST_Y;
    }

    /** {@code broad}: this is a column of the open Duo, with the form beside it. */
    private void renderHistory(GuiGraphicsExtractor g, double mx, double my, boolean broad) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        Draw.roundRect(g, 12, 62, w - 24, 48, Ui.RADIUS, Ui.CELL);
        sums(g, 69, tr("uphone.wallet.today"), Wallet.today());
        Draw.rect(g, 22, 86, w - 34, 0.5f, Ui.SEPARATOR);
        sums(g, 93, tr("uphone.wallet.all"), Wallet.allTime());
        wrapped(g, tr("uphone.wallet.note"), 16, 117, w - 32, Ui.SECONDARY);
        if (!broad) button(g, SEND_Y, tr("uphone.wallet.send"), true, mx, my);
        float top = listTop(broad);
        List<Wallet.Entry> list = Wallet.history();
        if (list.isEmpty()) {
            wrapped(g, tr(Shop.onShopServer() ? "uphone.wallet.empty" : "uphone.wallet.only_neft"), 16, (int) top + 14, w - 32,
                    Ui.SECONDARY);
            return;
        }
        scroll = Math.min(scroll, Math.max(0, list.size() * ROW - (Phone.H - 14 - top)));
        Wallet.Entry pointed = null;
        float pointedY = 0;
        Draw.clip(g, 0, (int) top, w, Phone.H - 14);
        Draw.roundRect(g, 12, top - scroll, w - 24, list.size() * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < list.size(); i++) {
            float y = top + i * ROW - scroll;
            if (y < top - ROW || y > Phone.H) continue;
            Wallet.Entry e = list.get(i);
            if (my >= top && my < Phone.H - 14 && Draw.inside(mx, my, 12, y, w - 24, ROW)) {
                pointed = e;
                pointedY = y;
                Draw.rect(g, 12, y, w - 24, ROW, 0x14000000);
            }
            Avatar.player(g, e.nick, 18, y + 6, 22, Ui.CELL);
            String sum = (e.sent ? "−" : "+") + Wallet.format(e.cents);
            float sw = Draw.font().width(sum);
            Draw.right(g, sum, w - 18, y + 7, e.sent ? RED : GREEN);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(e.nick), w - 70 - sw), 46, y + 7, Ui.LABEL);
            String sub = when(e.at);
            if (e.sent) sub += " · /pay";
            if (!e.note.isEmpty()) sub += " · " + e.note;
            Draw.text(g, Draw.fit(sub, w - 64), 46, y + 19, Ui.SECONDARY);
            if (i > 0) Draw.rect(g, 46, y, w - 58, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
        if (pointed != null) details(g, pointed, pointedY);
    }

    private record Line(FormattedCharSequence text, int color, int gap) {
    }

    /** Everything about one payment, in a card under its line, or over it where there is no room below. */
    private static void details(GuiGraphicsExtractor g, Wallet.Entry e, float rowY) {
        int w = Phone.W, inner = w - 44;
        List<Line> lines = new ArrayList<>();
        line(lines, tr(e.sent ? "uphone.wallet.to" : "uphone.wallet.from"), inner, Ui.SECONDARY, 0);
        String shown = PhoneConfig.nameOf(e.nick);
        line(lines, shown, inner, Ui.LABEL, 0);
        if (!shown.equals(e.nick)) line(lines, e.nick, inner, Ui.SECONDARY, 0);
        line(lines, (e.sent ? "−" : "+") + Wallet.format(e.cents), inner, e.sent ? RED : GREEN, 4);
        line(lines, DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm:ss", Phone.locale())
                .format(Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault())), inner, Ui.LABEL, 4);
        if (!e.note.isEmpty()) {
            line(lines, tr("uphone.wallet.comment"), inner, Ui.SECONDARY, 4);
            line(lines, e.note, inner, Ui.LABEL, 0);
        }
        if (e.sent) line(lines, tr("uphone.wallet.unsure"), inner, ORANGE, 4);

        float h = 16;
        for (Line l : lines) h += 10 + l.gap;
        float y = rowY + ROW + 2;
        if (y + h > Phone.H - 14) y = Math.max(Phone.STATUS + 2, rowY - h - 2);
        g.nextStratum(); // over the list's pictures and words
        for (int i = 3; i >= 1; i--) Draw.roundRect(g, 12 - i, y - i + 2, w - 24 + i * 2, h + i * 2, 11 + i, 0x16000000);
        Draw.roundRect(g, 12, y, w - 24, h, Ui.RADIUS, Ui.CELL);
        float ty = y + 9;
        for (Line l : lines) {
            ty += l.gap;
            g.text(Draw.font(), l.text, 22, Math.round(ty), Draw.ink(l.color), false);
            ty += 10;
        }
    }

    private static void line(List<Line> lines, String text, int width, int color, int gap) {
        for (var part : Draw.font().split(FormattedText.of(text), width)) {
            lines.add(new Line(part, color, gap));
            gap = 0;
        }
    }

    /** One line of the card of sums: received in green, sent in red. */
    private static void sums(GuiGraphicsExtractor g, float y, String label, Wallet.Totals t) {
        int w = Phone.W;
        Draw.text(g, label, 22, y, Ui.LABEL);
        float room = w - 44 - Draw.font().width(label) - 6, half = (room - 6) / 2;
        String sent = Draw.fit("−" + Wallet.format(t.sent()), half);
        Draw.right(g, sent, w - 22, y, RED);
        Draw.right(g, Draw.fit("+" + Wallet.format(t.received()), half), w - 22 - half - 6, y, GREEN);
    }

    private void renderSend(GuiGraphicsExtractor g, double mx, double my, boolean back) {
        int w = Phone.W;
        if (back) Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.text(g, Draw.fit(tr("uphone.wallet.send"), (w - 32) / 2f), 16, Phone.STATUS + 26, 2, Ui.LABEL);
        nick.placeholder = tr("uphone.wallet.nick");
        amount.placeholder = tr("uphone.wallet.amount");
        field(g, nick, 86);
        field(g, amount, 118);
        boolean neft = Shop.onShopServer();
        String command = command();
        if (!neft) {
            Draw.centered(g, Draw.fit(tr("uphone.wallet.only_neft"), w - 16), w / 2f, 154, ORANGE);
        } else if (command != null) {
            Draw.centered(g, Draw.fit("/" + command, w - 16), w / 2f, 154, Ui.LABEL);
        }
        button(g, OPEN_Y, tr("uphone.wallet.open_chat"), neft && command != null, mx, my);
        wrapped(g, tr("uphone.wallet.hint"), 16, (int) OPEN_Y + 36, w - 32, Ui.SECONDARY);
    }

    private static void field(GuiGraphicsExtractor g, TextField field, float y) {
        Draw.roundRect(g, 14, y, Phone.W - 28, 24, Ui.RADIUS, Ui.CELL);
        field.render(g, 24, y + 8, Phone.W - 48, Ui.LABEL, 0xFF9A9AA0);
    }

    private static void button(GuiGraphicsExtractor g, float y, String label, boolean on, double mx, double my) {
        int w = Phone.W;
        boolean hover = on && Draw.inside(mx, my, 12, y, w - 24, 28);
        Draw.roundRect(g, 12, y, w - 24, 28, 11, !on ? 0xFFC7C7CC : hover ? Draw.mix(Ui.BLUE, 0xFF000000, 0.15f) : Ui.BLUE);
        Draw.centered(g, Draw.fit(label, w - 32), w / 2f, y + 10, 0xFFFFFFFF);
    }

    private static void wrapped(GuiGraphicsExtractor g, String text, int x, int y, int width, int color) {
        for (var line : Draw.font().split(FormattedText.of(text), width)) {
            g.text(Draw.font(), line, x, y, Draw.ink(color), false);
            y += 10;
        }
    }

    private static String when(long at) {
        return DateTimeFormatter.ofPattern("d MMM, HH:mm", Phone.locale())
                .format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (!Ui.broad()) return sending ? clickSend(mx, my, true) : clickHistory(mx, my, false);
        int half = Phone.W / 2;
        boolean[] hit = new boolean[1];
        Ui.column(half, () -> hit[0] = mx < half ? clickHistory(mx, my, true) : clickSend(mx - half, my, false));
        return hit[0];
    }

    private boolean clickHistory(double mx, double my, boolean broad) {
        if (!broad && Draw.inside(mx, my, 12, SEND_Y, Phone.W - 24, 28)) {
            sending = true;
            phone.click();
            return true;
        }
        float top = listTop(broad);
        if (my < top || my >= Phone.H - 14) return false;
        List<Wallet.Entry> list = Wallet.history();
        int i = (int) ((my - top + scroll) / ROW);
        if (i < 0 || i >= list.size()) return false;
        nick.set(list.get(i).nick); // pay the same player again
        sending = true;
        phone.click();
        return true;
    }

    private boolean clickSend(double mx, double my, boolean back) {
        nick.focus(my >= 86 && my < 110);
        amount.focus(my >= 118 && my < 142);
        if (back && my < Phone.STATUS + 24) {
            sending = false;
        } else if (Draw.inside(mx, my, 12, OPEN_Y, Phone.W - 24, 28)) {
            if (!Shop.onShopServer() || command() == null) return true;
            toChat = command();
        } else if (!typing()) {
            return false;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        boolean broad = Ui.broad();
        if (!broad && sending) return true;
        float max = Math.max(0, Wallet.history().size() * ROW - (Phone.H - 14 - listTop(broad)));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        return true;
    }

    /** Enter only moves on in the form: it must not run into the Enter that sends the command in the chat. */
    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER
                || event.key() == InputConstants.KEY_TAB) {
            boolean next = nick.focused();
            unfocus();
            if (next) amount.focus(true);
            return true;
        }
        if (amount.focused()) {
            boolean used = amount.key(event);
            keepDigits();
            return used;
        }
        return nick.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (!amount.focused()) return nick.chr(event);
        boolean used = amount.chr(event);
        keepDigits();
        return used;
    }

    private void keepDigits() {
        amount.set(amount.value().replaceAll("[^0-9.,]", ""));
    }
}
