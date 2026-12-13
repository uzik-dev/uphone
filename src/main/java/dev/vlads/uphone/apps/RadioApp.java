package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Radio;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Talk;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

import java.util.List;

/** Go on air with one's own music and voice, or listen to somebody who has. */
public class RadioApp extends App {
    private static final float CARD_Y = Phone.STATUS + 40, CARD_H = 112, LIST_Y = CARD_Y + CARD_H + 28, ROW = 34;

    private final TextField name = new TextField(30);
    private long askedAt;
    private float scroll, scrollMax;
    private List<Radio.Station> shown = List.of();

    public RadioApp() {
        super("radio");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        askedAt = 0;
        scroll = 0;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (!Relay.more()) {
            Draw.centered(g, Draw.fit(tr(Relay.status() == Relay.Status.ONLINE ? "uphone.feed.old_server" : "uphone.feed.offline"), w - 16), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        if (System.currentTimeMillis() - askedAt > 5000) {
            askedAt = System.currentTimeMillis();
            Radio.list();
        }
        boolean on = Radio.hosting();
        Draw.roundRect(g, 12, CARD_Y, w - 24, CARD_H, Ui.RADIUS, Ui.CELL);
        name.placeholder = tr("uphone.radio.name");
        Draw.roundRect(g, 20, CARD_Y + 8, w - 40, 22, 8, Ui.TINT);
        name.render(g, 28, CARD_Y + 15, w - 56, Ui.LABEL, 0xFF9A9AA0);
        Draw.roundRect(g, 20, CARD_Y + 36, w - 40, 26, 13, on ? 0xFFFF3B30 : Ui.BLUE);
        Draw.centered(g, tr(on ? "uphone.radio.stop" : "uphone.radio.go"), w / 2f, CARD_Y + 45, 0xFFFFFFFF);
        String first = on ? tr("uphone.radio.listeners", Radio.listeners()) : tr("uphone.radio.hint_music");
        boolean inCall = Calls.state == Calls.State.ACTIVE;
        boolean speaking = on && !inCall && !Radio.micFailed() && Talk.held();
        String second = !on ? tr("uphone.radio.hint_voice", Talk.keyName())
                : inCall ? tr("uphone.radio.in_call")
                : Radio.micFailed() ? tr("uphone.call.no_mic")
                : speaking ? tr("uphone.call.talking") : tr("uphone.call.hold", Talk.keyName());
        Draw.centered(g, Draw.fit(first, w - 40), w / 2f, CARD_Y + 74, on ? Ui.LABEL : Ui.SECONDARY);
        Draw.centered(g, Draw.fit(second, w - 40), w / 2f, CARD_Y + 92, speaking ? 0xFF34C759 : Ui.SECONDARY);

        Draw.text(g, tr("uphone.radio.on_air"), 16, LIST_Y - 14, Ui.SECONDARY);
        shown = Radio.stations().stream().filter(s -> !Messenger.blocked(s.nick())).toList();
        String tuned = Radio.tuned();
        float bottom = Phone.H - 14;
        if (shown.isEmpty() && tuned.isEmpty()) Draw.centered(g, tr("uphone.radio.none"), w / 2f, LIST_Y + 30, Ui.SECONDARY);
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < shown.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Radio.Station s = shown.get(i);
            boolean mine = s.nick().equalsIgnoreCase(tuned);
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
            Draw.text(g, Draw.fit(s.name(), w - 70), 20, y + 5, Ui.LABEL);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(s.nick()) + " · " + s.listeners(), w - 70), 20, y + 17, Ui.SECONDARY);
            Draw.circle(g, w - 28, y + (ROW - 4) / 2f, 10, mine ? 0xFFFF3B30 : Ui.BLUE);
            Draw.centered(g, mine ? "■" : "▶", w - 27.5f, y + (ROW - 4) / 2f - 4, 0xFFFFFFFF);
        }
        g.disableScissor();
        scrollMax = Math.max(0, shown.size() * ROW - (bottom - LIST_Y));
        scroll = Math.min(scroll, scrollMax);
    }

    @Override
    public boolean click(double mx, double my) {
        if (!Relay.more()) return false;
        int w = Phone.W;
        name.focus(Draw.inside(mx, my, 20, CARD_Y + 8, w - 40, 22));
        if (Draw.inside(mx, my, 20, CARD_Y + 36, w - 40, 26)) {
            if (Radio.hosting()) Radio.stopHosting();
            else Radio.host(name.value().strip());
        } else if (my >= LIST_Y && my < Phone.H - 14) {
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (i < 0 || i >= shown.size()) return false;
            Radio.Station s = shown.get(i);
            if (s.nick().equalsIgnoreCase(Radio.tuned())) Radio.leave();
            else Radio.join(s.nick());
        } else if (!name.focused()) {
            return false;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 20));
        return true;
    }

    @Override
    public void unfocus() {
        name.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return name.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!name.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) name.focus(false);
        else name.key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return name.chr(event);
    }
}
