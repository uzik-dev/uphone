package dev.vlads.uphone.apps;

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
 * relay, and the author's answer comes back here. The author's own phone shows everyone's ideas: a tap on one takes
 * the answer and the verdict. On the open Duo the writing is on the left, the ideas on the right.
 */
public class IdeasApp extends App {
    private static final float FIELD_Y = 108, LIST_Y = 166, PAD = 9, LINE = 11;
    /** Where the list starts on the right half of the open Duo. */
    private static final float BROAD_LIST_Y = 72;
    private final TextField field = new TextField(500);
    private final List<Idea> ideas = new ArrayList<>();
    private String note;
    private long noteAt;
    private float scroll;
    /** The idea whose cross was tapped once: a second tap within three seconds deletes it. */
    private long asked;
    private long askedAt;
    /** The relay says this phone is the author's: the list is everyone's. */
    private boolean author;
    /** The idea the author is answering, or 0. */
    private long chosen;
    private static final String[] VERDICTS = {"accepted", "done", "declined"};

    /** {@code nick}: who wrote it, told to the author only. */
    record Idea(long id, String text, String status, String reply, String nick) {
    }

    public IdeasApp() {
        super("ideas");
        Messenger.HANDLERS.put("ideas", m -> {
            ideas.clear();
            author = m.has("all");
            for (JsonElement e : m.getAsJsonArray("ideas")) ideas.add(read(e.getAsJsonObject()));
            if (answered() == null) choose(null);
        });
        Messenger.HANDLERS.put("idea_new", m -> {
            Idea idea = read(m.getAsJsonObject("idea"));
            author = true;
            ideas.addFirst(idea);
            Banner.notify(this, tr("uphone.ideas.from", idea.nick), idea.text);
        });
        Messenger.HANDLERS.put("ideas_waiting", m ->
                Banner.notify(this, title(), tr("uphone.ideas.waiting", m.get("n").getAsInt())));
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
        return new Idea(o.get("id").getAsLong(), str(o, "text"), str(o, "status"), str(o, "reply"), str(o, "nick"));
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
        choose(null);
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
        if (Ui.broad()) {
            int half = Phone.W / 2;
            Ui.column(g, 0, half, () -> compose(g));
            Ui.column(g, half, half, () -> list(g, BROAD_LIST_Y));
        } else {
            compose(g);
            list(g, LIST_Y);
        }
    }

    /** The title, what this page is for and the field to write in. */
    private void compose(GuiGraphicsExtractor g) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        int y0 = Phone.STATUS + 40;
        for (FormattedCharSequence line : wrap(tr("uphone.ideas.about"))) {
            g.text(Draw.font(), line, 16, y0, Draw.ink(Ui.SECONDARY), false);
            y0 += 10;
        }
        Draw.roundRect(g, 12, FIELD_Y, w - 24, 26, 13, 0xFFFFFFFF);
        field.render(g, 22, FIELD_Y + 9, w - 64, Ui.LABEL, 0xFFB0B0B5);
        if (answered() != null) { // the verdict sends the answer
            for (int n = 0; n < VERDICTS.length; n++) {
                float x = verdictX(n), width = verdictW();
                Draw.roundRect(g, x, FIELD_Y + 30, width, 16, 8, color(VERDICTS[n]));
                Draw.centered(g, Draw.fit(tr("uphone.ideas.verdict." + VERDICTS[n]), width - 4), x + width / 2, FIELD_Y + 34, 0xFFFFFFFF);
            }
            return;
        }
        boolean online = Relay.status() == Relay.Status.ONLINE;
        boolean canSend = online && field.value().strip().length() >= 5;
        Draw.roundRect(g, w - 40, FIELD_Y + 6, 24, 14, 7, canSend ? Ui.BLUE : 0xFFC7C7CC);
        Draw.centered(g, tr("uphone.ideas.send"), w - 28, FIELD_Y + 9, 0xFFFFFFFF);
        String status = !online ? tr("uphone.ideas.offline")
                : note != null && System.currentTimeMillis() - noteAt < 4000 ? note : null;
        if (status != null) Draw.text(g, Draw.fit(status, w - 32), 16, FIELD_Y + 32, online ? 0xFF34C759 : 0xFFFF9500);
    }

    /** The player's ideas from {@code top} down. */
    private void list(GuiGraphicsExtractor g, float top) {
        int w = Phone.W;
        Draw.text(g, tr(author ? "uphone.ideas.all" : "uphone.ideas.mine").toUpperCase(Phone.locale()), 24, top - 12, Ui.SECONDARY);
        if (ideas.isEmpty()) {
            Draw.centered(g, tr("uphone.ideas.none"), w / 2f, top + 30, Ui.SECONDARY);
            return;
        }
        scrollList(0, top); // after unfolding there is more room than the old scroll allows for
        Draw.clip(g, 0, (int) top, w, Phone.H - 12);
        float y = top - scroll;
        for (Idea i : ideas) {
            float h = cardH(i);
            if (y + h > top && y < Phone.H) {
                Draw.roundRect(g, 12, y, w - 24, h, 10, i.id == chosen ? 0xFFD7E9FF : 0xFFFFFFFF);
                int color = color(i.status);
                Draw.circle(g, 12 + PAD + 3, y + PAD + 3.5f, 3, color);
                String head = tr("uphone.ideas.status." + (i.status.isEmpty() ? "new" : i.status));
                if (author) head = i.nick + " · " + head;
                Draw.text(g, Draw.fit(head, w - 2 * PAD - 46), 12 + PAD + 10, y + PAD, color);
                if (!own(i)) { // the author answers other players' ideas, and does not remove them
                } else if (sure(i)) Draw.right(g, tr("uphone.ideas.delete_sure"), w - 12 - PAD, y + PAD, 0xFFFF3B30);
                else Draw.right(g, "✕", w - 12 - PAD, y + PAD, Ui.SECONDARY);
                float ly = y + PAD + 12;
                for (FormattedCharSequence line : wrap(i.text)) {
                    g.text(Draw.font(), line, 12 + (int) PAD, Math.round(ly), Draw.ink(Ui.LABEL), false);
                    ly += LINE;
                }
                if (!i.reply.isEmpty()) {
                    ly += 6;
                    Draw.rect(g, 12 + PAD, ly - 4, 2, wrap(i.reply).size() * LINE, color);
                    for (FormattedCharSequence line : wrap(i.reply)) {
                        g.text(Draw.font(), line, 12 + (int) PAD + 6, Math.round(ly), Draw.ink(0xFF3C3C43), false);
                        ly += LINE;
                    }
                }
            }
            y += h + 8;
        }
        g.disableScissor();
    }

    private static int color(String status) {
        return switch (status) {
            case "accepted" -> Ui.BLUE;
            case "done" -> 0xFF34C759;
            case "declined" -> 0xFFFF3B30;
            default -> Ui.SECONDARY;
        };
    }

    private boolean own(Idea i) {
        return !author || i.nick.equalsIgnoreCase(Messenger.me());
    }

    /** The idea being answered, or null. */
    private Idea answered() {
        for (Idea i : ideas) if (i.id == chosen) return i;
        return null;
    }

    /** Takes up an idea to answer, with the answer it has; null lets go of it. */
    @Override
    public void lineChanged() {
        ideas.clear();
        author = false;
        choose(null); // an answer begun for an idea must not go to another of the same number
        asked = 0;
    }

    private void choose(Idea i) {
        if (i == null && chosen == 0) return;
        chosen = i == null ? 0 : i.id;
        field.set(i == null ? "" : i.reply);
        field.placeholder = i == null ? tr("uphone.ideas.placeholder") : tr("uphone.ideas.reply_to", i.nick);
    }

    private static float verdictW() {
        return (Phone.W - 24 - 2 * 4) / 3f;
    }

    private static float verdictX(int n) {
        return 12 + n * (verdictW() + 4);
    }

    private void answer(String verdict) {
        JsonObject o = Relay.json("idea_reply");
        o.addProperty("id", chosen);
        o.addProperty("status", verdict);
        o.addProperty("reply", field.value().strip());
        if (Relay.send(o)) { // the list comes back with the verdict on it
            choose(null);
            unfocus();
            phone.click();
        }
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
        if (answered() != null) return; // the verdict buttons send an answer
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
        if (!Ui.broad()) return clickCard(mx, my, LIST_Y) || clickField(mx, my);
        int half = Phone.W / 2;
        boolean[] hit = new boolean[1];
        Ui.column(half, () -> hit[0] = mx < half ? clickField(mx, my)
                : clickCard(mx - half, my, BROAD_LIST_Y) || clickField(-1, -1)); // a tap beside the cards drops the keyboard
        return hit[0];
    }

    /** The send button and the field; a tap anywhere else leaves the field. */
    private boolean clickField(double mx, double my) {
        int w = Phone.W;
        if (answered() != null) {
            for (int n = 0; n < VERDICTS.length; n++) {
                if (Draw.inside(mx, my, verdictX(n), FIELD_Y + 30, verdictW(), 16)) {
                    answer(VERDICTS[n]);
                    return true;
                }
            }
        } else if (Draw.inside(mx, my, w - 44, FIELD_Y, 32, 26)) {
            send();
            return true;
        }
        field.focus(Draw.inside(mx, my, 12, FIELD_Y, w - 24, 26));
        return field.focused();
    }

    /** The cross of a card in the list from {@code top}. */
    private boolean clickCard(double mx, double my, float top) {
        int w = Phone.W;
        if (my < top) return false;
        float y = top - scroll;
        for (Idea i : ideas) {
            float room = sure(i) ? 64 : 24;
            if (own(i) && Draw.inside(mx, my, w - 12 - room, y, room, PAD + 14)) {
                if (sure(i)) {
                    delete(i);
                } else {
                    asked = i.id;
                    askedAt = System.currentTimeMillis();
                }
                phone.click();
                return true;
            }
            if (author && !own(i) && Draw.inside(mx, my, 12, y, w - 24, cardH(i))) {
                choose(i.id == chosen ? null : i);
                field.focus(chosen != 0);
                phone.click();
                return true;
            }
            y += cardH(i) + 8;
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (!Ui.broad()) scrollList(amount, LIST_Y);
        else if (mx >= Phone.W / 2f) Ui.column(Phone.W / 2, () -> scrollList(amount, BROAD_LIST_Y));
        return true;
    }

    private void scrollList(double amount, float top) {
        float total = 0;
        for (Idea i : ideas) total += cardH(i) + 8;
        scroll = Math.max(0, Math.min(Math.max(0, total - (Phone.H - 12 - top)), scroll - (float) amount * 24));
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
