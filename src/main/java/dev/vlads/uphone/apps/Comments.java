package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.net.Shop;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ObjIntConsumer;

/**
 * The comments under one post of the feed or one loop: read, add, and delete one's own (or any under one's own thing).
 * Under a loop they are a sheet over the video, and another's comment can be complained about.
 */
final class Comments {
    private static final float LINE = 10, HEAD = 22;
    private static final int MAX = 140;

    private record Comment(long id, String from, String text) {
    }

    private record Cross(float y, long id, boolean remove) {
    }

    private final List<Comment> list = new ArrayList<>();
    private final List<Cross> crosses = new ArrayList<>();
    private final TextField field = new TextField(MAX);
    private long post;
    private boolean ownPost, loaded;
    private long askedAt;
    private float scroll, scrollMax;
    /** "feed" or "loop": the messages are named alike. */
    private final String kind;
    /** Where the sheet begins; the whole screen for the feed. */
    private final float top;
    private final boolean reports;
    /** Jump to the newest once the list comes. */
    private boolean toEnd;
    /** What was sent and has not been answered, to be put back if the relay refuses it. */
    private String sent;

    /** @param counted told the number of comments of a post whenever its list arrives */
    Comments(ObjIntConsumer<Long> counted) {
        this("feed", Phone.STATUS, false, counted);
    }

    Comments(String kind, float top, boolean reports, ObjIntConsumer<Long> counted) {
        this.kind = kind;
        this.top = top;
        this.reports = reports;
        Messenger.HANDLERS.put(kind + "_comments", m -> {
            long id = m.get("id").getAsLong();
            var all = m.getAsJsonArray("list");
            counted.accept(id, all.size());
            if (id != post) return;
            sent = null;
            int before = list.size();
            list.clear();
            for (JsonElement e : all) {
                JsonObject c = e.getAsJsonObject();
                list.add(new Comment(c.get("id").getAsLong(), c.get("from").getAsString(), c.get("text").getAsString()));
            }
            toEnd = !loaded || list.size() > before;
            loaded = true;
        });
    }

    void open(long id, boolean own) {
        post = id;
        ownPost = own;
        list.clear();
        loaded = false;
        scroll = 0;
        askedAt = 0;
        sent = null;
        field.set("");
    }

    long post() {
        return post;
    }

    /** A comment this player complained about goes at once. */
    void drop(long id) {
        list.removeIf(c -> c.id == id);
    }

    private void ask() {
        JsonObject o = Relay.json(kind + "_comments");
        o.addProperty("id", post);
        if (Relay.send(o)) askedAt = System.currentTimeMillis();
    }

    private static float fieldY() {
        return Phone.H - 44;
    }

    void render(GuiGraphicsExtractor g) {
        if (!loaded && System.currentTimeMillis() - askedAt > 5000) ask();
        int w = Phone.W;
        if (top > Phone.STATUS) Draw.roundRect(g, 0, top, w, Phone.H - top + 12, 12, Ui.GROUP_BG);
        Draw.text(g, "<", 12, top + 8, Ui.BLUE);
        Draw.centered(g, I18n.get("uphone.feed.comments"), w / 2f, top + 8, Ui.LABEL);
        float first = top + 34, bottom = fieldY() - 6, y = first - scroll;
        crosses.clear();
        if (list.isEmpty()) Draw.centered(g, I18n.get(loaded ? "uphone.feed.no_comments" : "uphone.feed.loading"), w / 2f, Math.max(180, first + 40), Ui.SECONDARY);
        Draw.clip(g, 0, (int) first, w, (int) bottom);
        for (Comment c : list) {
            if (Messenger.blocked(c.from)) continue;
            List<FormattedCharSequence> lines = Draw.font().split(Emoji.styled(c.text), w - 44);
            float h = HEAD + lines.size() * LINE + 6;
            if (y + h >= first && y <= bottom) {
                Draw.roundRect(g, 10, y, w - 20, h - 4, Ui.RADIUS, Ui.CELL);
                Avatar.player(g, c.from, 17, y + 4, 14, Ui.CELL);
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(c.from), w - 80), 36, y + 6, Ui.SECONDARY);
                boolean remove = ownPost || Shop.seller() || c.from.equalsIgnoreCase(Messenger.me());
                if (remove || reports) {
                    Draw.right(g, remove ? "✕" : "!", w - 18, y + 6, Ui.SECONDARY);
                    crosses.add(new Cross(y, c.id, remove));
                }
                float ly = y + HEAD - 2;
                for (FormattedCharSequence line : lines) {
                    g.text(Draw.font(), line, 36, Math.round(ly), Draw.ink(Ui.LABEL), false);
                    ly += LINE;
                }
            }
            y += h;
        }
        g.disableScissor();
        scrollMax = Math.max(0, y + scroll - bottom);
        if (toEnd) scroll = scrollMax;
        toEnd = false;
        scroll = Math.min(scroll, scrollMax);

        float fy = fieldY();
        field.placeholder = I18n.get("uphone.feed.comment");
        Draw.roundRect(g, 10, fy, w - 52, 24, 12, Ui.CELL);
        field.render(g, 20, fy + 8, w - 72, Ui.LABEL, 0xFFB0B0B5);
        Draw.circle(g, w - 24, fy + 12, 12, field.value().isBlank() ? 0xFFC7C7CC : Ui.BLUE);
        Draw.centered(g, "↑", w - 23.5f, fy + 8, 0xFFFFFFFF);
    }

    /** False for a tap on the back arrow's place. */
    boolean click(double mx, double my) {
        float fy = fieldY();
        field.focus(Draw.inside(mx, my, 10, fy, Phone.W - 52, 24));
        if (my < top + 34) return false;
        if (Draw.inside(mx, my, Phone.W - 36, fy, 26, 24)) {
            send();
        } else if (mx > Phone.W - 36 && my < fy) {
            for (Cross c : crosses) {
                if (my < c.y || my > c.y + HEAD) continue;
                JsonObject o = Relay.json(c.remove ? kind + "_comment_delete" : kind + "_report");
                o.addProperty(c.remove ? "id" : "comment", c.id);
                Relay.send(o);
                break;
            }
        }
        return true;
    }

    private void send() {
        String text = field.value().strip();
        if (text.isEmpty()) return;
        JsonObject o = Relay.json(kind + "_comment");
        o.addProperty("id", post);
        o.addProperty("text", text);
        if (!Relay.send(o)) return;
        sent = text;
        field.set("");
    }

    /** The relay has answered with an error: the words come back, unless new ones are being typed. */
    void restore() {
        if (sent != null && field.value().isEmpty()) field.set(sent);
        sent = null;
    }

    void scroll(double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 24));
    }

    void unfocus() {
        field.focus(false);
    }

    boolean typing() {
        return field.focused();
    }

    boolean key(KeyEvent event) {
        if (field.focused() && (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER)) {
            send();
            return true;
        }
        return field.key(event);
    }

    boolean chr(CharacterEvent event) {
        return field.chr(event);
    }
}
