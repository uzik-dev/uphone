package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * Ideas for the phone: a player writes what app or feature they want, it goes to the author of UPhone through the
 * relay, and the author's answer comes back here.
 */
public class IdeasApp extends App {
    private static final float FIELD_Y = 108, LIST_Y = 166, PAD = 9, LINE = 11;
    private final TextField field = new TextField(500);
    private final List<Idea> ideas = new ArrayList<>();
    private String note;
    private long noteAt;
    private float scroll;
    /** The idea whose cross was tapped once: a second tap within three seconds deletes it. */
    private long asked;
    private long askedAt;

    record Idea(long id, String text, String status, String reply) {
    }

    public IdeasApp() {
        super("ideas");
        Messenger.HANDLERS.put("ideas", m -> {
            ideas.clear();
            for (JsonElement e : m.getAsJsonArray("ideas")) ideas.add(read(e.getAsJsonObject()));
        });
        Messenger.HANDLERS.put("idea_ok", m -> {
            ideas.addFirst(read(m.getAsJsonObject("idea")));
            say(tr("uphone.ideas.sent"));
        });
        Messenger.HANDLERS.put("idea_update", m -> {
            Idea idea = read(m.getAsJsonObject("idea"));
            ideas.replaceAll(i -> i.id == idea.id ? idea : i);
            Banner.notify(this, title(), tr("uphone.ideas.answered"));
        });
        Messenger.HANDLERS.put("error", m -> {
            String code = str(m, "code");
            if (code.startsWith("idea")) say(tr("uphone.ideas.error." + code));
        });
    }

    private static Idea read(JsonObject o) {
        return new Idea(o.get("id").getAsLong(), str(o, "text"), str(o, "status"), str(o, "reply"));
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private void say(String text) {
        note = text;
        noteAt = System.currentTimeMillis();
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        field.placeholder = tr("uphone.ideas.placeholder");
        Relay.send(Relay.json("my_ideas"));
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void hidden() {
        unfocus();
        scroll = 0;
    }

    @Override
    public void unfocus() {
        field.focus(false);
    }

    @Override
    public boolean typing() {
        return field.focused();
    }

    private static List<FormattedCharSequence> wrap(String s) {
        return Draw.font().split(FormattedText.of(s), Phone.W - 24 - 2 * (int) PAD);
    }

    private float cardH(Idea i) {
        float h = 2 * PAD + 12 + wrap(i.text).size() * LINE;
        if (!i.reply.isEmpty()) h += 6 + wrap(i.reply).size() * LINE;
        return h;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        int y0 = Phone.STATUS + 40;
        for (FormattedCharSequence line : wrap(tr("uphone.ideas.about"))) {
            g.text(Draw.font(), line, 16, y0, Ui.SECONDARY, false);
            y0 += 10;
        }
        Draw.roundRect(g, 12, FIELD_Y, w - 24, 26, 13, 0xFFFFFFFF);
        field.render(g, 22, FIELD_Y + 9, w - 64, Ui.LABEL, 0xFFB0B0B5);
        boolean online = Relay.status() == Relay.Status.ONLINE;
        boolean canSend = online && field.value().strip().length() >= 5;
        Draw.roundRect(g, w - 40, FIELD_Y + 6, 24, 14, 7, canSend ? Ui.BLUE : 0xFFC7C7CC);
        Draw.centered(g, tr("uphone.ideas.send"), w - 28, FIELD_Y + 9, 0xFFFFFFFF);
        String status = !online ? tr("uphone.ideas.offline")
                : note != null && System.currentTimeMillis() - noteAt < 4000 ? note : null;
        if (status != null) Draw.text(g, Draw.fit(status, w - 32), 16, FIELD_Y + 32, online ? 0xFF34C759 : 0xFFFF9500);

        Draw.text(g, tr("uphone.ideas.mine").toUpperCase(Phone.locale()), 24, LIST_Y - 12, Ui.SECONDARY);
        if (ideas.isEmpty()) {
            Draw.centered(g, tr("uphone.ideas.none"), w / 2f, LIST_Y + 30, Ui.SECONDARY);
            return;
        }
        g.enableScissor(0, (int) LIST_Y, w, Phone.H - 12);
        float y = LIST_Y - scroll;
        for (Idea i : ideas) {
            float h = cardH(i);
            if (y + h > LIST_Y && y < Phone.H) {
                Draw.roundRect(g, 12, y, w - 24, h, 10, 0xFFFFFFFF);
                int color = switch (i.status) {
                    case "accepted" -> 0xFF0A84FF;
                    case "done" -> 0xFF34C759;
                    case "declined" -> 0xFFFF3B30;
                    default -> 0xFF8A8A8E;
                };
                Draw.circle(g, 12 + PAD + 3, y + PAD + 3.5f, 3, color);
                Draw.text(g, tr("uphone.ideas.status." + (i.status.isEmpty() ? "new" : i.status)), 12 + PAD + 10, y + PAD, color);
                if (sure(i)) Draw.right(g, tr("uphone.ideas.delete_sure"), w - 12 - PAD, y + PAD, 0xFFFF3B30);
                else Draw.right(g, "✕", w - 12 - PAD, y + PAD, 0xFF8A8A8E);
                float ly = y + PAD + 12;
                for (FormattedCharSequence line : wrap(i.text)) {
                    g.text(Draw.font(), line, 12 + (int) PAD, Math.round(ly), Ui.LABEL, false);
                    ly += LINE;
                }
                if (!i.reply.isEmpty()) {
                    ly += 6;
                    Draw.rect(g, 12 + PAD, ly - 4, 2, wrap(i.reply).size() * LINE, color);
                    for (FormattedCharSequence line : wrap(i.reply)) {
                        g.text(Draw.font(), line, 12 + (int) PAD + 6, Math.round(ly), 0xFF3C3C43, false);
                        ly += LINE;
                    }
                }
            }
            y += h + 8;
        }
        g.disableScissor();
    }

    private boolean sure(Idea i) {
        return asked == i.id && System.currentTimeMillis() - askedAt < 3000;
    }

    private void delete(Idea i) {
        JsonObject o = Relay.json("idea_delete");
        o.addProperty("id", i.id);
        Relay.send(o); // the card goes when the server answers with the list without it
    }

    private void send() {
        String text = field.value().strip();
        if (text.length() < 5 || Relay.status() != Relay.Status.ONLINE) return;
        JsonObject o = Relay.json("idea");
        o.addProperty("text", text);
        if (Relay.send(o)) {
            field.set("");
            say(tr("uphone.ideas.sending"));
            phone.click();
        }
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        if (Draw.inside(mx, my, w - 44, FIELD_Y, 32, 26)) {
            send();
            return true;
        }
        if (my >= LIST_Y) {
            float y = LIST_Y - scroll;
            for (Idea i : ideas) {
                float room = sure(i) ? 64 : 24;
                if (Draw.inside(mx, my, w - 12 - room, y, room, PAD + 14)) {
                    if (sure(i)) {
                        delete(i);
                    } else {
                        asked = i.id;
                        askedAt = System.currentTimeMillis();
                    }
                    phone.click();
                    return true;
                }
                y += cardH(i) + 8;
            }
        }
        field.focus(Draw.inside(mx, my, 12, FIELD_Y, w - 24, 26));
        return field.focused();
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        float total = 0;
        for (Idea i : ideas) total += cardH(i) + 8;
        scroll = Math.max(0, Math.min(Math.max(0, total - (Phone.H - 12 - LIST_Y)), scroll - (float) amount * 24));
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (field.focused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            send();
            return true;
        }
        return field.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return field.chr(event);
    }
}
