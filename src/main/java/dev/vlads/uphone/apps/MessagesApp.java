package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Voice;
import dev.vlads.uphone.net.Attachments;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Messenger.Chat;
import dev.vlads.uphone.net.Messenger.Media;
import dev.vlads.uphone.net.Messenger.Msg;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Chats and groups with other UPhone players, through the relay: text with emoji, photos and voice messages.
 * A chat can be muted or blocked from its info page (tap its name). On the open Duo the list stays on the left and
 * the other pages (all but the photo) open beside it.
 */
public class MessagesApp extends App {
    private enum Page {LIST, CHAT, NEW, INFO, PICK, PHOTO}

    private static final int H = Phone.H;
    private static final float LIST_Y = 80, ROW = 48;
    private static final int LIST_W = 240, PANE_X = LIST_W + 1; // the two columns of the open Duo
    private static final float HEAD_H = 84, INPUT_H = 46;
    private static final float PHOTO_W = 124, PHOTO_H = 150, VOICE_W = 124, EMOJI_CELL = 22;
    private static final float EMOJI_H = (Emoji.ALL.length + 8) / 9 * EMOJI_CELL + 6;
    private static final float FACE = 18; // the sender's head next to their messages
    private static final float PICK_Y = 62;

    private Page page = Page.LIST;
    private Chat chat;
    private float listScroll, chatScroll, newScroll;
    private final TextField input = new TextField(1000);
    /** The chat the typed words are meant for. */
    private String draftFor;
    private final TextField to = new TextField(16);
    private final TextField groupName = new TextField(32);
    private final Set<String> picked = new LinkedHashSet<>();
    private boolean emojiOpen;
    private float pickScroll;
    private Media viewed; // the photo of the PHOTO page
    private final Zoom zoom = new Zoom();
    /** Photos and voice messages on screen, as drawn last, to be tapped. */
    private final List<Hit> hits = new ArrayList<>();

    private record Hit(float x, float y, float w, float h, Media media) {
    }

    public MessagesApp() {
        super("messages");
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        input.placeholder = tr("uphone.msg.placeholder");
        to.placeholder = tr("uphone.msg.to_hint");
        groupName.placeholder = tr("uphone.msg.group_name");
    }

    @Override
    public int background() {
        return 0xFFFFFFFF;
    }

    @Override
    public void hidden() {
        unfocus();
        Voice.cancel();
        Voice.stop();
        Messenger.viewing = null;
    }

    @Override
    public void unfocus() {
        input.focus(false);
        to.focus(false);
        groupName.focus(false);
        // Esc, another screen, the phone put away or another chat opened: the microphone stops, nothing is sent.
        Voice.cancel();
    }

    @Override
    public boolean typing() {
        return input.focused() || to.focused() || groupName.focused();
    }

    @Override
    public int badge() {
        return Messenger.unreadTotal();
    }

    @Override
    public void tick() {
        if (Messenger.openRequest != null) {
            Chat c = Messenger.chat(Messenger.openRequest);
            Messenger.openRequest = null;
            if (c != null) showChat(c);
        }
        boolean visible = phone != null && phone.onScreen() && !phone.locked() && phone.shows(this);
        Messenger.viewing = visible && page == Page.CHAT && chat != null ? chat.id : null;
        if (Messenger.viewing != null) Messenger.markRead(chat);
        if (Voice.recording() && Voice.recordedMs() >= Voice.MAX_MS) Voice.hold(); // full: waits for the send button
    }

    private void showChat(Chat c) {
        unfocus();
        chat = c;
        if (!c.id.equals(draftFor)) input.set("");
        draftFor = c.id;
        page = Page.CHAT;
        chatScroll = 0;
        emojiOpen = false;
        if (!c.historyLoaded) Messenger.loadHistory(c);
        Messenger.markRead(c);
        input.focus(true);
    }

    @Override
    public boolean back() {
        if (page == Page.LIST) return false;
        unfocus();
        if (page == Page.INFO || page == Page.PICK || page == Page.PHOTO) {
            page = Page.CHAT;
            return true;
        }
        if (emojiOpen) {
            emojiOpen = false;
            return true;
        }
        Voice.cancel();
        Voice.stop();
        page = Page.LIST;
        chat = null;
        return true;
    }

    @Override
    public boolean dark() {
        return page == Page.PHOTO;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (!split()) {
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

    /** Two columns side by side; the photo takes the whole screen. */
    private boolean split() {
        return Ui.broad() && page != Page.PHOTO;
    }

    private void renderNothing(GuiGraphicsExtractor g) {
        Draw.roundRect(g, Phone.W / 2f - 24, 180, 48, 36, 17, 0xFFE5E5EA);
        Draw.roundRect(g, Phone.W / 2f - 21, 204, 14, 14, 4, 0xFFE5E5EA);
        Draw.centered(g, title(), Phone.W / 2f, 228, Ui.SECONDARY);
    }

    private void renderPage(GuiGraphicsExtractor g, double mx, double my) {
        switch (page) {
            case LIST -> renderList(g, mx, my);
            case CHAT -> renderChat(g, mx, my);
            case NEW -> renderNew(g, mx, my);
            case INFO -> renderInfo(g);
            case PICK -> renderPick(g);
            case PHOTO -> renderPhoto(g);
        }
    }

    private String statusText() {
        return switch (Relay.status()) {
            case ONLINE -> null;
            case CONNECTING, OFF -> tr("uphone.msg.status.connecting");
            case NO_SERVER -> tr("uphone.msg.status.no_server");
            case NICK_TAKEN -> tr("uphone.msg.status.nick_taken");
        };
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my) {
        Ui.largeTitle(g, title(), Ui.LABEL);
        boolean hoverNew = Math.hypot(mx - (Phone.W - 26), my - (Phone.STATUS + 22)) < 12;
        Draw.circle(g, Phone.W - 26, Phone.STATUS + 22, 11, hoverNew ? Draw.mix(Ui.BLUE, 0xFFFFFFFF, 0.2f) : Ui.BLUE);
        Draw.centered(g, "+", Phone.W - 25.5f, Phone.STATUS + 15.5f, 1.5f, 0xFFFFFFFF);
        String status = statusText();
        if (status != null) Draw.text(g, Draw.fit(status, Phone.W - 32), 16, LIST_Y - 14, 0xFFFF9500);

        List<Chat> chats = Messenger.chats();
        if (chats.isEmpty()) {
            Draw.centered(g, tr("uphone.msg.empty"), Phone.W / 2f, 180, Ui.SECONDARY);
            Draw.centered(g, tr("uphone.msg.empty2"), Phone.W / 2f, 194, Ui.SECONDARY);
            return;
        }
        g.enableScissor(0, (int) LIST_Y, Phone.W, H - 12);
        for (int i = 0; i < chats.size(); i++) {
            float y = LIST_Y + i * ROW - listScroll;
            if (y < LIST_Y - ROW || y > H) continue;
            Chat c = chats.get(i);
            boolean hover = my >= LIST_Y && Draw.inside(mx, my, 0, y, Phone.W, ROW);
            boolean current = page != Page.LIST && chat != null && c.id.equals(chat.id); // seen beside its chat
            int bg = current ? 0xFFE5E5EA : hover ? 0xFFF0F0F2 : 0xFFFFFFFF;
            if (current || hover) Draw.rect(g, 0, y, Phone.W, ROW, bg);
            boolean blocked = Messenger.blocked(c);
            if (c.unread > 0 && !blocked) Draw.circle(g, 7, y + ROW / 2, 3, Ui.BLUE);
            if (c.group()) Avatar.group(g, 14, y + 7, 34);
            else Avatar.player(g, c.title(), 14, y + 7, 34, bg);
            String time = c.last == null ? "" : shortTime(c.last.ts);
            Draw.right(g, time, Phone.W - 12, y + 9, Ui.SECONDARY);
            String name = Draw.fit(c.shown(), Phone.W - 64 - Draw.font().width(time) - 18);
            Draw.text(g, name, 56, y + 9, Ui.LABEL);
            if (Messenger.muted(c)) mutedMark(g, 60 + Draw.font().width(name), y + 12);
            boolean hidden = blocked || c.last != null && Messenger.blocked(c.last.from); // a blocked member of a group
            String preview = hidden ? tr("uphone.msg.blocked_preview") : c.last == null ? tr("uphone.msg.no_messages")
                    : (c.group() && !c.last.from.equalsIgnoreCase(Messenger.me()) ? PhoneConfig.nameOf(c.last.from) + ": " : "") + summary(c.last);
            float pw = Phone.W - 70 - (c.unread > 0 ? 20 : 0);
            Emoji.draw(g, Emoji.fit(preview, pw), 56, y + 24, Ui.SECONDARY);
            if (c.unread > 0 && !blocked) badge(g, Phone.W - 14, y + 28, c.unread);
            Draw.rect(g, 56, y + ROW - 0.5f, Phone.W - 56, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    public static void badge(GuiGraphicsExtractor g, float rightX, float cy, int count) {
        String s = count > 99 ? "99+" : String.valueOf(count);
        float w = Math.max(14, Draw.font().width(s) + 8);
        Draw.roundRect(g, rightX - w, cy - 7, w, 14, 7, 0xFFFF3B30);
        Draw.centered(g, s, rightX - w / 2 + 0.5f, cy - 3.5f, 0xFFFFFFFF);
    }

    /** A message in one line: its text, or what kind of attachment it is. */
    private static String summary(Msg m) {
        return m.media == null ? m.text : tr("uphone.msg." + m.media.kind());
    }

    /** A small struck-through bell next to a muted name. */
    private static void mutedMark(GuiGraphicsExtractor g, float x, float y) {
        Draw.roundRect(g, x + 1, y - 2, 5, 6, 2.5f, Ui.SECONDARY);
        Draw.rect(g, x, y + 3, 7, 1, Ui.SECONDARY);
        for (int i = 0; i < 8; i++) Draw.rect(g, x + i - 0.5f, y - 3 + i, 1.2f, 1.2f, Ui.SECONDARY);
    }

    // A message laid out for drawing.
    private record Row(Msg msg, List<FormattedCharSequence> lines, float width, float bubble, float height, boolean mine,
                       boolean showName, String separator, boolean tail) {
    }

    private List<Row> layoutChat() {
        List<Row> rows = new ArrayList<>();
        List<Msg> msgs = new ArrayList<>(chat.msgs);
        // Wider screens get wider bubbles and somewhat larger photos.
        int textW = Phone.W - 68 - 14;
        float photoScale = Math.min(1.4f, Phone.W / 200f);
        boolean blocked = Messenger.blocked(chat);
        msgs.removeIf(m -> !m.from.equalsIgnoreCase(Messenger.me()) && (blocked || Messenger.blocked(m.from)));
        for (int i = 0; i < msgs.size(); i++) {
            Msg m = msgs.get(i);
            Msg prev = i > 0 ? msgs.get(i - 1) : null;
            Msg next = i + 1 < msgs.size() ? msgs.get(i + 1) : null;
            boolean mine = m.from.equalsIgnoreCase(Messenger.me());
            List<FormattedCharSequence> lines = List.of();
            float w, bubble;
            if (m.media == null) {
                lines = Draw.font().split(Emoji.styled(m.text), textW);
                w = 0;
                for (FormattedCharSequence l : lines) w = Math.max(w, Draw.font().width(l));
                w += 14;
                bubble = lines.size() * 10 + 8;
            } else if (m.media.kind().equals("voice")) {
                w = VOICE_W;
                bubble = 28;
            } else {
                float pw = m.media.w() > 0 ? m.media.w() : 100, ph = m.media.h() > 0 ? m.media.h() : 100;
                float k = Math.min(PHOTO_W / pw, PHOTO_H / ph) * photoScale;
                w = Math.max(40, pw * k);
                bubble = Math.max(40, ph * k);
            }
            String sep = prev == null || m.ts - prev.ts > 10 * 60_000 ? dayTime(m.ts) : null;
            boolean sameAsPrev = prev != null && prev.from.equalsIgnoreCase(m.from) && sep == null;
            boolean showName = chat.group() && !mine && !sameAsPrev;
            boolean tail = next == null || !next.from.equalsIgnoreCase(m.from) || next.ts - m.ts > 10 * 60_000;
            float total = bubble + (sameAsPrev ? 2 : 7) + (showName ? 11 : 0) + (sep != null ? 18 : 0);
            rows.add(new Row(m, lines, w, bubble, total, mine, showName, sep, tail));
        }
        return rows;
    }

    /** Where the messages end: above the input bar and, when open, the emoji. */
    private float chatBottom() {
        return H - INPUT_H - (emojiOpen ? EMOJI_H : 0);
    }

    private void renderChat(GuiGraphicsExtractor g, double mx, double my) {
        if (chat != null && Messenger.chat(chat.id) != null) chat = Messenger.chat(chat.id);
        if (chat == null) {
            page = Page.LIST;
            return;
        }
        if (!chat.historyLoaded) Messenger.loadHistory(chat);
        float top = HEAD_H, bottom = chatBottom();
        List<Row> rows = layoutChat();
        float total = 0;
        for (Row r : rows) total += r.height;
        float viewport = bottom - top - 8;
        chatScroll = Math.max(0, Math.min(chatScroll, Math.max(0, total - viewport)));
        if (total - chatScroll <= viewport + 30 && chat.historyLoaded && chat.moreHistory) Messenger.loadHistory(chat);

        hits.clear();
        g.enableScissor(0, (int) top, Phone.W, (int) bottom);
        // A few messages start under the header; a long chat shows its end and scrolls back from there.
        float y = Math.min(top + 8, bottom - 6 - total + chatScroll);
        for (Row r : rows) {
            if (y > bottom || y + r.height < top) {
                y += r.height;
                continue;
            }
            float bh = r.bubble;
            float cy = y + r.height - bh;
            if (r.separator != null) Draw.centered(g, r.separator, Phone.W / 2f, y + 6, Ui.SECONDARY);
            float bx = r.mine ? Phone.W - 10 - r.width : 13 + FACE;
            if (r.showName) Draw.text(g, PhoneConfig.nameOf(r.msg.from), bx + 9, cy - 11, Ui.SECONDARY);
            // Their head stands at the last message of a run, by its tail.
            if (!r.mine && r.tail) Avatar.player(g, r.msg.from, 6, cy + bh - FACE, FACE, 0xFFFFFFFF);
            int bg = r.mine ? (r.msg.pending ? 0xFF7DBBFF : Ui.BLUE) : 0xFFE9E9EB;
            int fg = r.mine ? 0xFFFFFFFF : Ui.LABEL;
            Media media = r.msg.media;
            if (media != null && media.kind().equals("photo")) {
                photoBubble(g, media, bx, cy, r.width, bh);
                hits.add(new Hit(bx, Math.max(top, cy), r.width, Math.min(bottom, cy + bh) - Math.max(top, cy), media));
            } else {
                Draw.roundRect(g, bx, cy, r.width, bh, Math.min(9, bh / 2), bg);
                if (r.tail) {
                    // A small tail at the bottom corner, as in phone messengers.
                    if (r.mine) Draw.roundRect(g, bx + r.width - 6, cy + bh - 7, 9, 7, 3.5f, bg);
                    else Draw.roundRect(g, bx - 3, cy + bh - 7, 9, 7, 3.5f, bg);
                }
                if (media != null) {
                    voiceBubble(g, media, bx, cy, r.width, r.mine);
                    hits.add(new Hit(bx, Math.max(top, cy), r.width, Math.min(bottom, cy + bh) - Math.max(top, cy), media));
                } else {
                    float ly = cy + 5;
                    for (FormattedCharSequence line : r.lines) {
                        g.text(Draw.font(), line, Math.round(bx + 7), Math.round(ly), fg, false);
                        ly += 10;
                    }
                }
            }
            y += r.height;
        }
        if (chat.loadingHistory) Draw.centered(g, tr("uphone.msg.loading"), Phone.W / 2f, top + 6, Ui.SECONDARY);
        g.disableScissor();

        // Header.
        Draw.rect(g, 0, 0, Phone.W, HEAD_H, 0xF5F7F7F9);
        Draw.rect(g, 0, HEAD_H - 0.5f, Phone.W, 0.5f, Ui.SEPARATOR);
        int otherUnread = Messenger.unreadTotal() - (Messenger.blocked(chat) ? 0 : chat.unread);
        Draw.text(g, "<" + (otherUnread > 0 ? " " + otherUnread : ""), 12, Phone.STATUS + 16, Ui.BLUE);
        if (chat.group()) Avatar.group(g, Phone.W / 2f - 13, Phone.STATUS + 4, 26);
        else Avatar.player(g, chat.title(), Phone.W / 2f - 13, Phone.STATUS + 4, 26, 0xFFF7F7F9);
        int calling = chat.group() ? Calls.inRoom(chat.id).size() : 0;
        boolean here = !chat.group() && Messenger.online(chat.title());
        String sub = calling > 0 ? tr("uphone.call.ongoing", calling)
                : chat.group() ? tr("uphone.msg.members", chat.members.size())
                : Messenger.hidFromMe(chat.title()) ? tr("uphone.msg.long_ago")
                : here ? tr("uphone.msg.online") : null;
        if (chat.group() && !Messenger.blocked(chat)) { // the group call: green, brighter while one goes on
            Draw.circle(g, Phone.W - 22, Phone.STATUS + 18, 11, calling > 0 ? 0xFF34C759 : 0xFFE5E5EA);
            int ink = calling > 0 ? 0xFFFFFFFF : 0xFF29B34A;
            Draw.roundRect(g, Phone.W - 28, Phone.STATUS + 18, 12, 4, 2, ink);
            Draw.roundRect(g, Phone.W - 28, Phone.STATUS + 14, 4, 6, 2, ink);
            Draw.roundRect(g, Phone.W - 20, Phone.STATUS + 14, 4, 6, 2, ink);
        }
        Draw.centered(g, Draw.fit(chat.shown(), Phone.W - 60), Phone.W / 2f, Phone.STATUS + 33, Ui.LABEL);
        if (Messenger.muted(chat)) mutedMark(g, Phone.W / 2f + 18, Phone.STATUS + 10);
        if (sub != null) Draw.centered(g, sub, Phone.W / 2f, Phone.STATUS + 44, here || calling > 0 ? 0xFF34C759 : Ui.SECONDARY);

        // Input bar.
        Draw.rect(g, 0, bottom, Phone.W, H - bottom, 0xFFF7F7F9);
        Draw.rect(g, 0, bottom, Phone.W, 0.5f, Ui.SEPARATOR);
        if (emojiOpen) {
            float cw = emojiCellW();
            for (int i = 0; i < Emoji.ALL.length; i++) {
                float ex = 1 + i % 9 * cw, ey = bottom + 3 + i / 9 * EMOJI_CELL;
                if (Draw.inside(mx, my, ex, ey, cw, EMOJI_CELL)) Draw.roundRect(g, ex, ey, cw, EMOJI_CELL, 5, 0xFFE0E0E5);
                Emoji.draw(g, Emoji.ALL[i], ex + (cw - Emoji.width(Emoji.ALL[i])) / 2f + 0.5f, ey + 7, 0xFFFFFFFF);
            }
        }
        drawInputBar(g, H - INPUT_H);
    }

    /** Nine emoji to a row, spread over the width. */
    private static float emojiCellW() {
        return (Phone.W - 2) / 9f;
    }

    private void drawInputBar(GuiGraphicsExtractor g, float barY) {
        float fy = barY + 7, fh = 22;
        if (Messenger.blocked(chat)) {
            Draw.centered(g, Draw.fit(tr("uphone.msg.blocked"), Phone.W - 12), Phone.W / 2f, barY + 6, Ui.SECONDARY);
            Draw.centered(g, tr("uphone.msg.unblock"), Phone.W / 2f, barY + 20, Ui.BLUE);
            return;
        }
        if (Voice.recording()) {
            Draw.circle(g, 18, fy + 11, 11, 0xFFD1D1D6);
            Draw.centered(g, "✕", 18.5f, fy + 7, Ui.LABEL);
            if (System.currentTimeMillis() / 500 % 2 == 0) Draw.circle(g, 44, fy + 11, 3.5f, 0xFFFF3B30);
            int ms = Voice.recordedMs();
            Draw.text(g, clockTime(ms) + "  " + tr("uphone.msg.recording"), 54, fy + 7, Ui.LABEL);
            Draw.circle(g, Phone.W - 18, fy + 11, 11, Ui.BLUE);
            Draw.centered(g, "↑", Phone.W - 17.5f, fy + 7, 0xFFFFFFFF);
            return;
        }
        // photo
        Draw.roundRect(g, 6, fy + 4, 18, 14, 3, Ui.BLUE);
        Draw.roundRect(g, 7.5f, fy + 5.5f, 15, 11, 2, 0xFFF7F7F9);
        Draw.circle(g, 11, fy + 9, 1.8f, Ui.BLUE);
        for (int i = 0; i < 6; i++) Draw.rect(g, 15.5f - i, fy + 10 + i, 1 + 2 * i, 1.1f, Ui.BLUE);
        // the field, with the emoji button at its end
        float fx = 28, fw = Phone.W - 62;
        Draw.roundRect(g, fx, fy, fw, fh, 11, 0xFFD1D1D6);
        Draw.roundRect(g, fx + 0.5f, fy + 0.5f, fw - 1, fh - 1, 10.5f, 0xFFFFFFFF);
        input.render(g, fx + 9, fy + 7, fw - 32, Ui.LABEL, 0xFFB0B0B5);
        Emoji.draw(g, "😀", fx + fw - 17, fy + 7, 0xFFFFFFFF);
        // send, or a voice message when there is nothing typed
        boolean online = Relay.status() == Relay.Status.ONLINE;
        boolean typed = !input.value().isBlank();
        Draw.circle(g, Phone.W - 18, fy + 11, 11, online ? Ui.BLUE : 0xFFD1D1D6);
        if (typed) Draw.centered(g, "↑", Phone.W - 17.5f, fy + 7, 0xFFFFFFFF);
        else {
            float cx = Phone.W - 18, cy = fy + 11;
            Draw.roundRect(g, cx - 2.5f, cy - 7, 5, 9, 2.5f, 0xFFFFFFFF);
            Draw.rect(g, cx - 5, cy - 1, 1.2f, 3, 0xFFFFFFFF);
            Draw.rect(g, cx + 3.8f, cy - 1, 1.2f, 3, 0xFFFFFFFF);
            Draw.rect(g, cx - 5, cy + 2, 10, 1.2f, 0xFFFFFFFF);
            Draw.rect(g, cx - 0.7f, cy + 3, 1.4f, 3.5f, 0xFFFFFFFF);
        }
    }

    private void photoBubble(GuiGraphicsExtractor g, Media media, float x, float y, float w, float h) {
        Draw.roundRect(g, x, y, w, h, 9, 0xFFE9E9EB);
        ChatPictures.Picture p = ChatPictures.get(media.id());
        if (p.tex == null) {
            Draw.centered(g, p.broken ? "✕" : "…", x + w / 2, y + h / 2 - 4, Ui.SECONDARY);
            return;
        }
        Draw.image(g, p.tex, x, y, w, h, p.w, p.h);
        Draw.cornerMask(g, x, y, w, h, 9, 0xFFFFFFFF);
    }

    private void voiceBubble(GuiGraphicsExtractor g, Media media, float x, float y, float w, boolean mine) {
        Attachments.get(media.id()); // fetched as soon as it is seen, so a tap plays at once
        int ink = mine ? 0xFFFFFFFF : Ui.BLUE;
        float cx = x + 15, cy = y + 14;
        Draw.circle(g, cx, cy, 9, ink);
        int mark = mine ? Ui.BLUE : 0xFFFFFFFF;
        boolean playing = Voice.playing(media.id());
        if (playing) {
            Draw.rect(g, cx - 3, cy - 4, 2.2f, 8, mark);
            Draw.rect(g, cx + 1, cy - 4, 2.2f, 8, mark);
        } else {
            for (int i = 0; i < 6; i++) Draw.rect(g, cx - 2.5f + i, cy - 5 + i * 0.8f, 1.2f, 10 - i * 1.6f, mark);
        }
        float done = playing ? Voice.progress() : 0;
        int seed = media.id().hashCode();
        for (int i = 0; i < 20; i++) {
            seed = seed * 31 + 17;
            float bh = 3 + Math.floorMod(seed >> 5, 11);
            Draw.rect(g, x + 29 + i * 3, cy - bh / 2, 1.8f, bh, i / 20f < done ? ink : Draw.withAlpha(ink, 0.45f));
        }
        Draw.text(g, clockTime(playing ? (int) (done * media.ms()) : media.ms()), x + w - 31, cy - 4, mine ? 0xFFFFFFFF : Ui.LABEL);
    }

    private static String clockTime(int ms) {
        return ms / 60_000 + ":" + String.format(java.util.Locale.ROOT, "%02d", ms / 1000 % 60);
    }

    // ---- chat info, photo picker, photo view ----

    private void renderInfo(GuiGraphicsExtractor g) {
        Draw.rect(g, 0, 0, Phone.W, H, Ui.GROUP_BG);
        Draw.text(g, "<", 12, Phone.STATUS + 8, Ui.BLUE);
        if (chat.group()) Avatar.group(g, Phone.W / 2f - 32, 52, 64);
        else Avatar.player(g, chat.title(), Phone.W / 2f - 32, 52, 64, Ui.GROUP_BG);
        Draw.centered(g, Draw.fit(chat.shown(), (Phone.W - 20) / 1.5f), Phone.W / 2f, 124, 1.5f, Ui.LABEL);
        Ui.group(g, 148, 2, 32);
        Draw.text(g, tr("uphone.msg.mute"), 24, 160, Ui.LABEL);
        Ui.toggle(g, Phone.W - 58, 154, Messenger.muted(chat));
        Draw.text(g, tr("uphone.msg.block"), 24, 192, 0xFFFF3B30);
        Ui.toggle(g, Phone.W - 58, 186, Messenger.blocked(chat));
        if (!chat.group()) return;
        Draw.text(g, tr("uphone.msg.members", chat.members.size()).toUpperCase(Phone.locale()), 24, 224, Ui.SECONDARY);
        int shown = Math.min(chat.members.size(), 6);
        Ui.group(g, 236, shown, 22);
        for (int i = 0; i < shown; i++) Draw.text(g, Draw.fit(PhoneConfig.nameOf(chat.members.get(i)), Phone.W - 60), 24, 243 + i * 22, Ui.LABEL);
        float ly = 236 + shown * 22 + 10;
        Ui.group(g, ly, 1, 30);
        Draw.centered(g, tr("uphone.msg.leave"), Phone.W / 2f, ly + 11, 0xFFFF3B30);
    }

    private void clickInfo(double mx, double my) {
        if (my < Phone.STATUS + 24) back();
        else if (my >= 148 && my < 180) Messenger.mute(chat.group() ? chat.id : chat.title(), !Messenger.muted(chat));
        else if (my >= 180 && my < 212) Messenger.block(chat.group() ? chat.id : chat.title(), !Messenger.blocked(chat));
        else if (chat.group()) {
            float ly = 236 + Math.min(chat.members.size(), 6) * 22 + 10;
            if (my < ly || my >= ly + 30) return;
            Messenger.leave(chat.id);
            page = Page.LIST;
            chat = null;
        } else return;
        phone.click();
    }

    private static List<Gallery.Photo> pickable() {
        return Gallery.photos().stream().filter(p -> !p.video && !p.gif).toList();
    }

    private void renderPick(GuiGraphicsExtractor g) {
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.msg.pick"), Phone.W / 2f, Phone.STATUS + 22, Ui.LABEL);
        List<Gallery.Photo> list = pickable();
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.msg.no_photos"), Phone.W / 2f, 180, Ui.SECONDARY);
            return;
        }
        int cols = pickCols();
        float cw = pickW(), ch = pickH();
        pickScroll = Math.max(0, Math.min(pickScroll, pickMax(list.size()))); // the width may have changed
        g.enableScissor(0, (int) PICK_Y, Phone.W, H - 12);
        for (int i = 0; i < list.size(); i++) {
            float x = 4 + i % cols * (cw + 4), y = PICK_Y + i / cols * (ch + 4) - pickScroll;
            if (y < PICK_Y - ch || y > H) continue;
            Gallery.Photo p = list.get(i);
            Gallery.want(p);
            Draw.rect(g, x, y, cw, ch, 0xFFE5E5EA);
            if (p.tex == null) continue;
            // cover the cell, cutting what sticks out
            float k = Math.max(cw / p.w, ch / p.h);
            g.enableScissor(Math.round(x), Math.round(y), Math.round(x + cw), Math.round(y + ch));
            Draw.image(g, p.tex, x + (cw - p.w * k) / 2, y + (ch - p.h * k) / 2, p.w * k, p.h * k, p.w, p.h);
            g.disableScissor();
        }
        g.disableScissor();
    }

    // The picker's grid: three across on a narrow screen, more where there is room.
    private static int pickCols() {
        return Math.max(3, Phone.W / 65);
    }

    private static float pickW() {
        return (Phone.W - 4f) / pickCols() - 4;
    }

    private static float pickH() {
        return pickW() * 30 / 23;
    }

    private static float pickMax(int count) {
        return Math.max(0, (count + pickCols() - 1) / pickCols() * (pickH() + 4) - (H - 12 - PICK_Y));
    }

    private void clickPick(double mx, double my) {
        if (my < PICK_Y) {
            if (mx < 70 || my < Phone.STATUS + 20) back();
            phone.click();
            return;
        }
        List<Gallery.Photo> list = pickable();
        int cols = pickCols();
        int col = (int) ((mx - 4) / (pickW() + 4)), row = (int) ((my - PICK_Y + pickScroll) / (pickH() + 4));
        int i = row * cols + col;
        if (col < 0 || col >= cols || i < 0 || i >= list.size()) return;
        sendPhoto(chat, list.get(i).file);
        page = Page.CHAT;
        chatScroll = 0;
        phone.click();
    }

    /** Shrinks the picture to a size the relay takes and sends it. */
    private static void sendPhoto(Chat to, Path file) {
        Frames.WORKER.execute(() -> {
            try (NativeImage img = Frames.decode(Files.readAllBytes(file), 960)) {
                float quality = 0.85f;
                byte[] jpeg = Frames.jpeg(img, quality);
                while (jpeg.length > 250_000 && quality > 0.3f) jpeg = Frames.jpeg(img, quality -= 0.15f);
                byte[] data = jpeg;
                int w = img.getWidth(), h = img.getHeight();
                Minecraft.getInstance().execute(() -> Messenger.sendMedia(to, "photo", data, w, h, 0));
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not send the photo {}", file, e);
            }
        });
    }

    private void renderPhoto(GuiGraphicsExtractor g) {
        Draw.rect(g, 0, 0, Phone.W, H, 0xFF000000);
        ChatPictures.Picture p = viewed == null ? null : ChatPictures.get(viewed.id());
        if (p != null && p.tex != null) {
            zoom.draw(g, p.tex, p.w, p.h, 0, Phone.STATUS + 24, Phone.W, H - 2 * (Phone.STATUS + 24));
        }
        Draw.text(g, "<", 12, Phone.STATUS + 8, 0xFFFFFFFF);
        Draw.roundRect(g, Phone.W / 2f - 45, H - 42, 90, 22, 11, 0x44FFFFFF);
        Draw.centered(g, tr("uphone.msg.save"), Phone.W / 2f, H - 35, 0xFFFFFFFF);
    }

    private void clickPhoto(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            back();
        } else if (viewed != null && Draw.inside(mx, my, Phone.W / 2f - 45, H - 42, 90, 22)) {
            byte[] data = Attachments.get(viewed.id());
            if (data == null) return;
            Frames.WORKER.execute(() -> {
                try {
                    NativeImage img = Frames.decodeRemote(data, 4096);
                    Minecraft.getInstance().execute(() -> Gallery.save(img, saved -> {
                        if (saved != null) Banner.notify(Apps.PHOTOS, tr("app.uphone.photos"), tr("uphone.msg.saved"));
                    }));
                } catch (IOException | RuntimeException e) {
                    UPhone.LOG.warn("Could not save the photo", e);
                }
            });
        } else {
            zoom.press(mx, my);
            return;
        }
        phone.click();
    }

    @Override
    public void drag(double mx, double my) {
        if (page == Page.PHOTO) zoom.drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        if (page == Page.PHOTO) zoom.release(mx, my);
    }

    private void sendVoice() {
        int ms = Voice.recordedMs();
        byte[] data = Voice.finish();
        if (data == null || chat == null || ms < 300) return; // a slip of the finger
        if (Messenger.sendMedia(chat, "voice", data, 0, 0, ms)) chatScroll = 0;
    }

    private void renderNew(GuiGraphicsExtractor g, double mx, double my) {
        float hy = Phone.STATUS + 12;
        Draw.text(g, tr("uphone.msg.cancel"), 12, hy, Ui.BLUE);
        Draw.centered(g, tr("uphone.msg.new"), Phone.W / 2f, hy, Ui.LABEL);
        boolean ready = !picked.isEmpty() && Relay.status() == Relay.Status.ONLINE;
        Draw.right(g, tr(picked.size() > 1 ? "uphone.msg.create" : "uphone.msg.write"), Phone.W - 12, hy, ready ? Ui.BLUE : 0xFFC4C4C7);

        float y = Phone.STATUS + 30;
        Draw.rect(g, 0, y, Phone.W, 0.5f, Ui.SEPARATOR);
        Draw.text(g, tr("uphone.msg.to"), 12, y + 9, Ui.SECONDARY);
        float tx = 14 + Draw.font().width(tr("uphone.msg.to"));
        String chosen = String.join(", ", picked);
        if (!chosen.isEmpty()) chosen += ", ";
        String fittedChosen = Draw.fit(chosen, Phone.W - tx - 70);
        Draw.text(g, fittedChosen, tx, y + 9, Ui.BLUE);
        to.render(g, tx + Draw.font().width(fittedChosen), y + 9, Phone.W - tx - Draw.font().width(fittedChosen) - 12, Ui.LABEL, 0xFFB0B0B5);
        y += 26;
        Draw.rect(g, 0, y, Phone.W, 0.5f, Ui.SEPARATOR);
        if (picked.size() > 1) {
            Draw.text(g, tr("uphone.msg.name"), 12, y + 9, Ui.SECONDARY);
            groupName.render(g, 14 + Draw.font().width(tr("uphone.msg.name")), y + 9, Phone.W - 40 - Draw.font().width(tr("uphone.msg.name")), Ui.LABEL, 0xFFB0B0B5);
            y += 26;
            Draw.rect(g, 0, y, Phone.W, 0.5f, Ui.SEPARATOR);
        }
        Draw.text(g, tr("uphone.msg.on_server").toUpperCase(Phone.locale()), 14, y + 10, Ui.SECONDARY);
        float listTop = y + 24;
        List<String> people = suggestions();
        g.enableScissor(0, (int) listTop, Phone.W, H - 12);
        for (int i = 0; i < people.size(); i++) {
            float ry = listTop + i * 36 - newScroll;
            String nick = people.get(i);
            boolean hover = my >= listTop && Draw.inside(mx, my, 0, ry, Phone.W, 36);
            int bg = hover ? 0xFFF0F0F2 : 0xFFFFFFFF;
            if (hover) Draw.rect(g, 0, ry, Phone.W, 36, bg);
            Avatar.player(g, nick, 14, ry + 5, 26, bg);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), Phone.W - 100), 50, ry + 9, Ui.LABEL);
            if (Messenger.online(nick)) Draw.text(g, "UPhone", 50, ry + 20, 0xFF34C759);
            boolean on = picked.contains(nick);
            Draw.circle(g, Phone.W - 22, ry + 18, 9, on ? Ui.BLUE : 0xFFC7C7CC);
            if (!on) Draw.circle(g, Phone.W - 22, ry + 18, 7.5f, bg);
            else Draw.centered(g, "✔", Phone.W - 21.5f, ry + 14, 0xFFFFFFFF);
            Draw.rect(g, 50, ry + 35.5f, Phone.W - 50, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
        if (people.isEmpty()) Draw.centered(g, tr("uphone.msg.nobody"), Phone.W / 2f, listTop + 20, Ui.SECONDARY);
    }

    private float newListTop() {
        return Phone.STATUS + 30 + 26 + (picked.size() > 1 ? 26 : 0) + 24;
    }

    /** Players on this server and people we already talk to, without ourselves. */
    private List<String> suggestions() {
        Set<String> out = new LinkedHashSet<>(picked);
        ClientPacketListener net = Minecraft.getInstance().getConnection();
        String me = Minecraft.getInstance().getUser().getName();
        if (net != null) {
            List<PlayerInfo> list = new ArrayList<>(net.getListedOnlinePlayers());
            list.sort((a, b) -> Boolean.compare(Messenger.online(b.getProfile().name()), Messenger.online(a.getProfile().name())));
            for (PlayerInfo p : list) out.add(p.getProfile().name());
        }
        for (Chat c : Messenger.chats()) if (!c.group()) out.add(c.title());
        out.removeIf(n -> n.equalsIgnoreCase(me));
        String filter = to.value().toLowerCase();
        List<String> res = new ArrayList<>();
        for (String n : out) if (filter.isEmpty() || n.toLowerCase().contains(filter)
                || PhoneConfig.nameOf(n).toLowerCase().contains(filter) || picked.contains(n)) res.add(n);
        return res;
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (!split()) return clickPage(mx, my);
        if (mx < LIST_W) Ui.column(LIST_W, () -> clickList(mx, my));
        else if (page != Page.LIST) Ui.column(Phone.W - PANE_X, () -> clickPage(mx - PANE_X, my));
        return true;
    }

    private boolean clickList(double mx, double my) {
        if (Math.hypot(mx - (Phone.W - 26), my - (Phone.STATUS + 22)) < 13) {
            unfocus(); // beside an open chat: its keyboard and microphone are let go
            Voice.stop();
            emojiOpen = false;
            chat = null;
            page = Page.NEW;
            picked.clear();
            to.set("");
            groupName.set("");
            newScroll = 0;
            to.focus(true);
            phone.click();
            return true;
        }
        if (my < LIST_Y) return false;
        List<Chat> chats = Messenger.chats();
        int i = (int) ((my - LIST_Y + listScroll) / ROW);
        if (i < 0 || i >= chats.size()) return false;
        if (chat != null && !chat.id.equals(chats.get(i).id)) Voice.stop();
        showChat(chats.get(i));
        phone.click();
        return true;
    }

    private boolean clickPage(double mx, double my) {
        switch (page) {
            case LIST -> {
                return clickList(mx, my);
            }
            case CHAT -> clickChat(mx, my);
            case INFO -> clickInfo(mx, my);
            case PICK -> clickPick(mx, my);
            case PHOTO -> clickPhoto(mx, my);
            case NEW -> {
                float hy = Phone.STATUS + 6;
                if (my < hy + 18) {
                    if (mx < 60) back();
                    else if (mx > Phone.W - 70) create();
                    phone.click();
                    return true;
                }
                float y = Phone.STATUS + 30;
                if (my < y + 26) {
                    groupName.focus(false);
                    to.focus(true);
                    return true;
                }
                if (picked.size() > 1 && my < y + 52) {
                    to.focus(false);
                    groupName.focus(true);
                    return true;
                }
                float listTop = newListTop();
                List<String> people = suggestions();
                int i = (int) ((my - listTop + newScroll) / 36);
                if (my >= listTop && i >= 0 && i < people.size()) {
                    String n = people.get(i);
                    if (!picked.remove(n)) picked.add(n);
                    to.set("");
                    phone.click();
                }
                return true;
            }
        }
        return page != Page.LIST;
    }

    private void clickChat(double mx, double my) {
        if (my < HEAD_H) {
            if (mx < 50) back();
            else if (mx > Phone.W - 38 && chat.group() && !Messenger.blocked(chat)) {
                unfocus();
                Calls.startGroup(chat);
                if (Calls.busy()) phone.openApp(Apps.PHONE, null);
            } else {
                unfocus();
                Voice.cancel();
                page = Page.INFO;
            }
            phone.click();
            return;
        }
        float barY = H - INPUT_H;
        if (my >= barY) {
            if (Messenger.blocked(chat)) {
                Messenger.block(chat.group() ? chat.id : chat.title(), false);
                phone.click();
            } else if (Voice.recording()) {
                if (mx < 34) Voice.cancel();
                else if (mx > Phone.W - 34) sendVoice();
                phone.click();
            } else if (mx < 28) {
                unfocus();
                emojiOpen = false;
                pickScroll = 0;
                Gallery.refresh();
                page = Page.PICK;
                phone.click();
            } else if (mx > Phone.W - 31) {
                if (!input.value().isBlank()) sendInput();
                else if (Relay.status() == Relay.Status.ONLINE) {
                    emojiOpen = false;
                    if (!Voice.record()) Banner.notify(Apps.MESSAGES, title(), tr("uphone.msg.no_mic"));
                    phone.click();
                }
            } else if (mx > Phone.W - 54) {
                emojiOpen = !emojiOpen;
                input.focus(true);
                phone.click();
            } else {
                input.focus(true);
            }
            return;
        }
        if (emojiOpen && my >= chatBottom()) {
            int i = (int) ((my - chatBottom() - 3) / EMOJI_CELL) * 9 + (int) ((mx - 1) / emojiCellW());
            if (i >= 0 && i < Emoji.ALL.length) {
                input.insert(Emoji.ALL[i]);
                input.focus(true);
                phone.click();
            }
            return;
        }
        for (Hit h : hits) {
            if (!Draw.inside(mx, my, h.x, h.y, h.w, h.h)) continue;
            if (h.media.kind().equals("photo")) {
                unfocus();
                viewed = h.media;
                zoom.reset();
                page = Page.PHOTO;
            } else if (Voice.playing(h.media.id())) {
                Voice.stop();
            } else {
                byte[] data = Attachments.get(h.media.id());
                if (data != null) Voice.play(h.media.id(), data);
            }
            phone.click();
            return;
        }
        input.focus(false);
    }

    private void sendInput() {
        String text = input.value().strip();
        if (text.isEmpty() || chat == null) return;
        if (Messenger.send(chat, text)) {
            input.set("");
            chatScroll = 0;
            phone.click();
        }
    }

    private void create() {
        if (picked.isEmpty() || Relay.status() != Relay.Status.ONLINE) return;
        unfocus();
        if (picked.size() == 1) Messenger.openDm(picked.iterator().next());
        else {
            String name = groupName.value().isBlank() ? String.join(", ", picked) : groupName.value().strip();
            Messenger.createGroup(name.length() > 32 ? name.substring(0, 32) : name, new ArrayList<>(picked));
        }
        page = Page.LIST; // the relay answers with the chat and we open it then
    }

    @Override
    public boolean key(KeyEvent event) {
        boolean enter = event.key() == InputConstants.KEY_RETURN;
        if (page == Page.CHAT && input.focused()) {
            if (enter) {
                sendInput();
                return true;
            }
            return input.key(event);
        }
        if (page == Page.NEW) {
            if (to.focused()) {
                if (enter) {
                    String n = to.value().strip();
                    if (n.matches("[A-Za-z0-9_]{1,16}")) picked.add(n);
                    else if (n.isEmpty()) create();
                    to.set("");
                    return true;
                }
                if (event.key() == InputConstants.KEY_BACKSPACE && to.value().isEmpty() && !picked.isEmpty()) {
                    String lastPicked = null;
                    for (String p : picked) lastPicked = p;
                    picked.remove(lastPicked);
                    return true;
                }
                return to.key(event);
            }
            if (groupName.focused()) {
                if (enter) {
                    create();
                    return true;
                }
                return groupName.key(event);
            }
        }
        return false;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        if (page == Page.CHAT) return input.chr(event);
        if (page == Page.NEW) {
            if (to.focused()) return to.chr(event);
            return groupName.chr(event);
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (!split()) scrollPage(page, mx, my, amount);
        else if (mx < LIST_W) scrollPage(Page.LIST, mx, my, amount);
        else if (page != Page.LIST) Ui.column(Phone.W - PANE_X, () -> scrollPage(page, mx - PANE_X, my, amount));
        return true;
    }

    private void scrollPage(Page which, double mx, double my, double amount) {
        switch (which) {
            case PHOTO -> zoom.wheel(mx, my, amount);
            case LIST -> {
                float max = Math.max(0, Messenger.chats().size() * ROW - (H - 12 - LIST_Y));
                listScroll = Math.max(0, Math.min(max, listScroll - (float) amount * 24));
            }
            case CHAT -> chatScroll = Math.max(0, chatScroll + (float) amount * 24);
            case PICK -> pickScroll = Math.max(0, Math.min(pickMax(pickable().size()), pickScroll - (float) amount * 24));
            case INFO -> {
            }
            case NEW -> {
                float max = Math.max(0, suggestions().size() * 36 - (H - 12 - newListTop()));
                newScroll = Math.max(0, Math.min(max, newScroll - (float) amount * 24));
            }
        }
    }

    // ---- time ----

    private static String shortTime(long ts) {
        ZonedDateTime t = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault());
        LocalDate today = LocalDate.now();
        if (t.toLocalDate().equals(today)) return clockFormat().format(t);
        if (t.toLocalDate().equals(today.minusDays(1))) return tr("uphone.msg.yesterday");
        return DateTimeFormatter.ofPattern("d.MM").format(t);
    }

    private static String dayTime(long ts) {
        ZonedDateTime t = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault());
        LocalDate today = LocalDate.now();
        String time = clockFormat().format(t);
        if (t.toLocalDate().equals(today)) return tr("uphone.msg.today") + " " + time;
        if (t.toLocalDate().equals(today.minusDays(1))) return tr("uphone.msg.yesterday") + " " + time;
        return DateTimeFormatter.ofPattern("d MMM", Phone.locale()).format(t) + " " + time;
    }

    private static DateTimeFormatter clockFormat() {
        return DateTimeFormatter.ofPattern(dev.vlads.uphone.PhoneConfig.get().clock24h ? "H:mm" : "h:mm");
    }

    // For tests.
    public String pageName() {
        return page.name();
    }

    public Chat currentChat() {
        return chat;
    }

    public void type(String text) {
        input.set(text);
    }

    public void sendTyped() {
        sendInput();
    }

    public void sendPhotoFile(Path file) {
        if (chat != null) sendPhoto(chat, file);
    }

    public void toggleVoice() {
        if (Voice.recording()) sendVoice();
        else Voice.record();
    }
}
