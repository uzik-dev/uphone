package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Voice;
import dev.vlads.uphone.net.Attachments;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Avatars;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Messenger.Chat;
import dev.vlads.uphone.net.Messenger.Media;
import dev.vlads.uphone.net.Messenger.Msg;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Emoji;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.ui.Waypoint;
import dev.vlads.uphone.video.Frames;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.network.chat.ClickEvent;
import java.net.URI;
import java.net.URISyntaxException;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chats and groups with other UPhone players, through the relay: text with emoji, photos and voice messages.
 * A chat can be muted or blocked from its info page (tap its name). Holding a chat in the list pins or archives it;
 * holding a message reacts to it, changes or deletes it ({@link ChatSync}); holding the send button sends the words
 * later. On the open Duo the list stays on the left and the other pages (all but the photo) open beside it.
 */
public class MessagesApp extends App {
    private enum Page {LIST, CHAT, NEW, INFO, PICK, PHOTO, SEARCH, ADD}

    private static final int H = Phone.H;
    private static final float LIST_Y = 80, ROW = 48;
    private static final int LIST_W = 240, PANE_X = LIST_W + 1; // the two columns of the open Duo
    private static final float HEAD_H = 84, INPUT_H = 46;
    private static final float PHOTO_W = 124, PHOTO_H = 150, VOICE_W = 148, EMOJI_CELL = 22;
    /** The quote of a reply above its words, a poll's option row, and how wide a poll is. */
    private static final float QUOTE_H = 12, OPT_H = 17, POLL_W = 150;
    private static final float EMOJI_H = (Emoji.ALL.length + 8) / 9 * EMOJI_CELL + 6;
    private static final float FACE = 18; // the sender's head next to their messages
    private static final float PICK_Y = 62;
    /** Under the title: what the list shows and in which order; the chats start below. */
    private static final float CHIPS_Y = LIST_Y, LIST_TOP = LIST_Y + 22;
    private static final int HOLD_TICKS = 9;
    private static final float CARD_W = 140, CARD_H = 58, RESULT = 30;
    private static final Pattern MENTION_END = Pattern.compile("(?:^|\\s)@([A-Za-z0-9_]{0,16})$");
    private static final Pattern MENTION = Pattern.compile("@([A-Za-z0-9_]{1,16})");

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
    /** The picker was opened for the group's picture, not to send one; the group's name is being typed anew. */
    private boolean pickingGroup, renamingGroup;
    private Media viewed; // the photo of the PHOTO page
    private final Zoom zoom = new Zoom();
    /** The messages on screen, as drawn last, to be tapped or held. */
    private final List<Hit> hits = new ArrayList<>();
    /** A press under way: a tap if let go, something else if held. */
    private Runnable onTap, onHold;
    private double pressX, pressY;
    private int heldFor;
    /** The menu over the page, or null. */
    private Sheet sheet;
    private boolean archiveView;
    /** The message being rewritten in the input field, or null. */
    private Msg editing;
    /** What stands in front of the words being changed (the quote of a reply), put back when they are saved. */
    private String editHead = "";
    /** The message the next one answers, or null. */
    private Msg replying;
    private String typedBefore = "";
    private final TextField search = new TextField(40);
    private float searchScroll, infoScroll, infoHeight, addScroll;
    private int searchPages;
    private long searchedAt;
    /** The message to bring into view, and the one lit up for a moment after. */
    private long jumpTo, lit, litAt;
    private boolean pointTab;
    /** The time of the game's day chosen for a message sent later, in minutes. */
    private int sendAt;

    /** {@code top} is where the bubble starts, also when it is cut off by the header. */
    private record Hit(float x, float y, float w, float h, float top, Row row) {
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
        search.placeholder = tr("uphone.msg.search_hint");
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
        sheet = null;
        onTap = onHold = null;
    }

    /** The open chat is one of the old line, and what was typed for it stays off the new one. */
    @Override
    public void lineChanged() {
        hidden();
        page = Page.LIST;
        chat = null;
        viewed = null;
        editing = replying = null;
        draftFor = null;
        editHead = typedBefore = "";
        input.set("");
        picked.clear();
        hits.clear();
        emojiOpen = pickingGroup = archiveView = false;
        jumpTo = lit = 0;
    }

    @Override
    public void unfocus() {
        input.focus(false);
        to.focus(false);
        groupName.focus(false);
        search.focus(false);
        renamingGroup = false;
        // Esc, another screen, the phone put away or another chat opened: the microphone stops, nothing is sent.
        Voice.cancel();
    }

    @Override
    public boolean typing() {
        return input.focused() || to.focused() || groupName.focused() || search.focused();
    }

    @Override
    public int badge() {
        return Messenger.unreadTotal();
    }

    @Override
    public void backgroundTick() {
        ChatSync.tick();
    }

    @Override
    public void tick() {
        if (Messenger.openRequest != null) {
            Chat c = Messenger.chat(Messenger.openRequest);
            Messenger.openRequest = null;
            if (c != null) showChat(c);
        }
        boolean visible = phone != null && phone.onScreen() && !phone.locked() && phone.shows(this);
        if (onHold != null && ++heldFor >= HOLD_TICKS) {
            Runnable hold = onHold;
            onTap = onHold = null;
            if (visible) {
                hold.run();
                phone.click();
            }
        }
        if (page == Page.CHAT && chat != null && !input.value().equals(typedBefore)) {
            typedBefore = input.value();
            if (editing == null && !typedBefore.isBlank() && input.focused()) ChatSync.typing(chat);
        }
        // A search goes back through the chat, a page at a time and not without end.
        if (page == Page.SEARCH && chat != null && !search.value().isBlank() && chat.historyLoaded && chat.moreHistory
                && !chat.loadingHistory && searchPages < 30 && System.currentTimeMillis() - searchedAt > 700) {
            searchedAt = System.currentTimeMillis();
            searchPages++;
            Messenger.loadHistory(chat);
        }
        Messenger.viewing = visible && page == Page.CHAT && chat != null ? chat.id : null;
        if (Messenger.viewing != null) Messenger.markRead(chat);
        if (Voice.recording() && Voice.recordedMs() >= Voice.MAX_MS) Voice.hold(); // full: waits for the send button
    }

    private void showChat(Chat c) {
        unfocus();
        pickingGroup = false;
        chat = c;
        if (!c.id.equals(draftFor) || editing != null) input.set("");
        editing = null;
        editHead = "";
        replying = null;
        sheet = null;
        jumpTo = 0;
        typedBefore = input.value();
        draftFor = c.id;
        // The maker of a group says its rules again to those who are here: they may have joined since.
        ChatSync.tellRules(c, c.members.stream().filter(n -> !n.equalsIgnoreCase(Messenger.me()) && Messenger.online(n)).toList());
        page = Page.CHAT;
        chatScroll = 0;
        emojiOpen = false;
        if (!c.historyLoaded) Messenger.loadHistory(c);
        Messenger.markRead(c);
        input.focus(true);
    }

    @Override
    public boolean back() {
        if (sheet != null) {
            sheet = null;
            return true;
        }
        if (page == Page.LIST) {
            if (!archiveView) return false;
            archiveView = false;
            listScroll = 0;
            return true;
        }
        unfocus();
        if (page == Page.ADD) {
            page = Page.INFO;
            return true;
        }
        if (page == Page.PICK && pickingGroup) {
            pickingGroup = false;
            page = Page.INFO;
            return true;
        }
        if (page == Page.INFO || page == Page.PICK || page == Page.PHOTO || page == Page.SEARCH) {
            page = Page.CHAT;
            return true;
        }
        if (editing != null) {
            stopEdit();
            return true;
        }
        if (replying != null) {
            replying = null;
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
        } else {
            Ui.column(g, 0, LIST_W, () -> renderList(g, mx, my));
            Ui.column(g, PANE_X, Phone.W - PANE_X, () -> {
                if (page == Page.LIST) renderNothing(g);
                else renderPage(g, mx - PANE_X, my);
            });
            Draw.rect(g, LIST_W, 0, PANE_X - LIST_W, H, Ui.SEPARATOR);
        }
        if (sheet != null) sheet.draw(g, mx, my);
    }

    /** Two columns side by side; the photo takes the whole screen. */
    private boolean split() {
        return Ui.broad() && page != Page.PHOTO;
    }

    private void renderNothing(GuiGraphicsExtractor g) {
        Draw.roundRect(g, Phone.W / 2f - 24, 180, 48, 36, 17, Ui.TINT);
        Draw.roundRect(g, Phone.W / 2f - 21, 204, 14, 14, 4, Ui.TINT);
        Draw.centered(g, title(), Phone.W / 2f, 228, Ui.SECONDARY);
    }

    private void renderPage(GuiGraphicsExtractor g, double mx, double my) {
        switch (page) {
            case LIST -> {
                renderList(g, mx, my);
                if (Style.android()) Style.fab(g, Style.fabX(), Style.fabY());
            }
            case CHAT -> renderChat(g, mx, my);
            case NEW -> renderNew(g, mx, my);
            case INFO -> renderInfo(g);
            case PICK -> renderPick(g);
            case PHOTO -> renderPhoto(g);
            case SEARCH -> renderSearch(g, mx, my);
            case ADD -> renderAdd(g, mx, my);
        }
    }

    private String statusText() {
        if (PhoneConfig.get().airplane) return tr("uphone.msg.status.airplane");
        if (dev.vlads.uphone.net.Link.down()) return tr("uphone.msg.status.no_signal");
        return switch (Relay.status()) {
            case ONLINE -> null;
            case CONNECTING, OFF -> tr("uphone.msg.status.connecting");
            case NO_SERVER -> tr("uphone.msg.status.no_server");
            case NICK_TAKEN -> tr("uphone.msg.status.nick_taken");
        };
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my) {
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (!Style.android()) {
            boolean hoverNew = Math.hypot(mx - (Phone.W - 26), my - (Phone.STATUS + 22)) < 12;
            Draw.circle(g, Phone.W - 26, Phone.STATUS + 22, 11, hoverNew ? Draw.mix(Ui.BLUE, 0xFFFFFFFF, 0.2f) : Ui.BLUE);
            Draw.centered(g, "+", Phone.W - 25.5f, Phone.STATUS + 15.5f, 1.5f, 0xFFFFFFFF);
        }
        String status = statusText();
        if (status != null) Draw.text(g, Draw.fit(status, Phone.W - 32), 16, LIST_Y - 14, 0xFFFF9500);
        else if (!Relay.server().isEmpty()) {
            Draw.text(g, Draw.fit(net.minecraft.client.resources.language.I18n.get("uphone.msg.status.server", Relay.server()), Phone.W - 32), 16, LIST_Y - 14, Ui.SECONDARY);
        }
        ChatStore.Data d = ChatStore.get();
        if (!archiveView) {
            chip(g, 12, 38, tr("uphone.msg.all"), !d.unreadOnly);
            chip(g, 54, 86, tr("uphone.msg.unread_only"), d.unreadOnly);
        }
        chip(g, Phone.W - 56, 44, tr("uphone.msg.sort." + Math.floorMod(d.sort, 3)), false);

        List<Chat> chats = listed();
        int extra = headerRow() ? 1 : 0;
        if (chats.isEmpty() && extra == 0) {
            if (d.unreadOnly && !Messenger.chats().isEmpty()) {
                Draw.centered(g, tr("uphone.msg.no_unread"), Phone.W / 2f, 180, Ui.SECONDARY);
                return;
            }
            Draw.centered(g, tr("uphone.msg.empty"), Phone.W / 2f, 180, Ui.SECONDARY);
            Draw.centered(g, tr("uphone.msg.empty2"), Phone.W / 2f, 194, Ui.SECONDARY);
            return;
        }
        Draw.clip(g, 0, (int) LIST_TOP, Phone.W, H - 12);
        if (extra == 1) {
            float y = LIST_TOP - listScroll;
            if (my >= LIST_TOP && Draw.inside(mx, my, 0, y, Phone.W, ROW)) Draw.rect(g, 0, y, Phone.W, ROW, Ui.TINT);
            List<Chat> away = Messenger.chats().stream().filter(c -> d.archived.contains(c.id)).toList();
            Draw.text(g, archiveView ? "< " + tr("uphone.msg.all_chats") : tr("uphone.msg.archive", away.size()), 56, y + 20, Ui.BLUE);
            int unread = 0;
            for (Chat c : away) if (!Messenger.blocked(c)) unread += c.unread;
            if (!archiveView && unread > 0) badge(g, Phone.W - 14, y + 24, unread);
            Draw.rect(g, 56, y + ROW - 0.5f, Phone.W - 56, 0.5f, Ui.SEPARATOR);
        }
        for (int i = 0; i < chats.size(); i++) {
            float y = LIST_TOP + (i + extra) * ROW - listScroll;
            if (y < LIST_TOP - ROW || y > H) continue;
            Chat c = chats.get(i);
            boolean hover = my >= LIST_TOP && Draw.inside(mx, my, 0, y, Phone.W, ROW);
            boolean current = page != Page.LIST && chat != null && c.id.equals(chat.id); // seen beside its chat
            int bg = current ? Ui.TINT : hover ? 0xFFF0F0F2 : 0xFFFFFFFF;
            if (current || hover) Draw.rect(g, 0, y, Phone.W, ROW, bg);
            boolean blocked = Messenger.blocked(c);
            if (c.unread > 0 && !blocked) Draw.circle(g, 7, y + ROW / 2, 3, Ui.BLUE);
            if (c.group()) Avatar.group(g, c.id, 14, y + 7, 34, 0xFFFFFFFF);
            else Avatar.player(g, c.title(), 14, y + 7, 34, bg);
            String time = c.last == null ? "" : shortTime(c.last.ts);
            Draw.right(g, time, Phone.W - 12, y + 9, Ui.SECONDARY);
            boolean pinned = d.pinned.contains(c.id);
            String name = Draw.fit(c.shown(), Phone.W - 64 - Draw.font().width(time) - (pinned ? 30 : 18));
            Draw.text(g, name, 56, y + 9, Ui.LABEL);
            float after = 60 + Draw.font().width(name);
            if (Messenger.muted(c)) {
                mutedMark(g, after, y + 12);
                after += 11;
            }
            if (pinned) pinMark(g, after, y + 9);
            boolean hidden = blocked || c.last != null && Messenger.blocked(c.last.from); // a blocked member of a group
            String preview = hidden ? tr("uphone.msg.blocked_preview") : c.last == null ? tr("uphone.msg.no_messages")
                    : (c.group() && !c.last.from.equalsIgnoreCase(Messenger.me()) ? PhoneConfig.nameOf(c.last.from) + ": " : "") + summary(c, c.last);
            boolean writing = !blocked && !ChatSync.typists(c).isEmpty();
            boolean named = c.unread > 0 && !blocked && c.group() && c.last != null && Messenger.mentions(ChatText.body(c.last.text), Messenger.me());
            float pw = Phone.W - 70 - (c.unread > 0 ? 20 : 0) - (named ? 16 : 0);
            Emoji.draw(g, Emoji.fit(writing ? tr("uphone.msg.typing") : preview, pw), 56, y + 24, writing ? Ui.BLUE : Ui.SECONDARY);
            if (c.unread > 0 && !blocked) badge(g, Phone.W - 14, y + 28, c.unread);
            if (named) {
                Draw.circle(g, Phone.W - 42, y + 28, 7, 0xFFFF9500);
                Draw.centered(g, "@", Phone.W - 41.5f, y + 24, 0xFFFFFFFF);
            }
            Draw.rect(g, 56, y + ROW - 0.5f, Phone.W - 56, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private static void chip(GuiGraphicsExtractor g, float x, float w, String label, boolean on) {
        Draw.roundRect(g, x, CHIPS_Y, w, 16, 8, on ? Ui.BLUE : Ui.TINT);
        Draw.centered(g, Draw.fit(label, w - 4), x + w / 2, CHIPS_Y + 4, on ? 0xFFFFFFFF : Ui.LABEL);
    }

    private static void pinMark(GuiGraphicsExtractor g, float x, float y) {
        Draw.circle(g, x + 3.5f, y + 2.5f, 3, Ui.SECONDARY);
        Draw.rect(g, x + 3, y + 5, 1, 4, Ui.SECONDARY);
    }

    /** The chats of the list as it is filtered and ordered, pinned ones first. */
    private List<Chat> listed() {
        ChatStore.Data d = ChatStore.get();
        List<Chat> list = Messenger.chats(); // newest first
        list.removeIf(c -> d.archived.contains(c.id) != archiveView
                || !archiveView && d.unreadOnly && (c.unread == 0 || Messenger.blocked(c)));
        if (d.sort == 1) list.sort(Comparator.comparing((Chat c) -> c.unread == 0 || Messenger.blocked(c)));
        else if (d.sort == 2) list.sort(Comparator.comparing(Chat::shown, String.CASE_INSENSITIVE_ORDER));
        list.sort(Comparator.comparing((Chat c) -> !d.pinned.contains(c.id)));
        return list;
    }

    /** The row over the chats: the way into the archive, or out of it. */
    private boolean headerRow() {
        return archiveView || Messenger.chats().stream().anyMatch(c -> ChatStore.get().archived.contains(c.id));
    }

    private static void toggleIn(Set<String> set, String id) {
        if (!set.remove(id)) set.add(id);
        ChatStore.save();
    }

    private void chatMenu(Chat c) {
        ChatStore.Data d = ChatStore.get();
        boolean pinned = d.pinned.contains(c.id), archived = d.archived.contains(c.id), muted = Messenger.muted(c);
        Sheet s = new Sheet(c.shown())
                .item(tr(pinned ? "uphone.msg.unpin" : "uphone.msg.pin"), () -> toggleIn(d.pinned, c.id))
                .item(tr(archived ? "uphone.msg.unarchive" : "uphone.msg.archive_it"), () -> toggleIn(d.archived, c.id))
                .item(tr(muted ? "uphone.msg.unmute" : "uphone.msg.mute"),
                        () -> Messenger.mute(c.about(), !muted));
        if (c.unread > 0) s.item(tr("uphone.msg.mark_read"), () -> Messenger.markRead(c));
        sheet = s;
    }

    private void sortSheet() {
        ChatStore.Data d = ChatStore.get();
        Sheet s = new Sheet(tr("uphone.msg.sort_title"));
        for (int i = 0; i < 3; i++) {
            int order = i;
            s.item(tr("uphone.msg.sort_by." + i), d.sort == i ? Ui.BLUE : Ui.LABEL, () -> {
                d.sort = order;
                ChatStore.save();
                listScroll = 0;
            });
        }
        sheet = s;
    }

    public static void badge(GuiGraphicsExtractor g, float rightX, float cy, int count) {
        String s = count > 99 ? "99+" : String.valueOf(count);
        float w = Math.max(14, Draw.font().width(s) + 8);
        Draw.roundRect(g, rightX - w, cy - 7, w, 14, 7, 0xFFFF3B30);
        Draw.centered(g, s, rightX - w / 2 + 0.5f, cy - 3.5f, 0xFFFFFFFF);
    }

    /** A message in one line: its text, or what kind of attachment it is. */
    private static String summary(Chat c, Msg m) {
        if (ChatSync.deleted(c, m)) return tr("uphone.msg.deleted");
        if (m.media != null) return tr("uphone.msg." + m.media.kind());
        String text = ChatText.preview(ChatSync.text(c, m));
        return Waypoint.parse(text) != null ? tr("uphone.msg.point") : text;
    }

    /** A small struck-through bell next to a muted name. */
    private static void mutedMark(GuiGraphicsExtractor g, float x, float y) {
        Draw.roundRect(g, x + 1, y - 2, 5, 6, 2.5f, Ui.SECONDARY);
        Draw.rect(g, x, y + 3, 7, 1, Ui.SECONDARY);
        for (int i = 0; i < 8; i++) Draw.rect(g, x + i - 0.5f, y - 3 + i, 1.2f, 1.2f, Ui.SECONDARY);
    }

    /** A message laid out for drawing; {@code waiting} instead of {@code msg} for one that has not gone yet. */
    private record Row(Msg msg, ChatStore.Waiting waiting, List<FormattedCharSequence> lines, float width, float bubble,
                       float height, boolean mine, boolean showName, String separator, boolean tail, String reactions,
                       String note, boolean deleted, boolean named, Waypoint.Target point, ChatText.Quote quote,
                       ChatText.Poll poll) {
        Media media() {
            return msg == null || deleted ? null : msg.media;
        }

        /** The strip under the bubble: reactions and "edited". */
        float under() {
            return reactions != null || note != null ? 12 : 0;
        }
    }

    private static float textScale() {
        return PhoneConfig.get().textScale / 100f;
    }

    private static final Pattern LINK = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>\"«»]+");

    /** A found link without the punctuation that belongs to the sentence around it. */
    private static String bare(String link) {
        int end = link.length();
        while (end > 0) {
            char c = link.charAt(end - 1);
            boolean bracket = c == ')' && link.indexOf('(') < 0 || c == ']' && link.indexOf('[') < 0;
            if (!bracket && ".,;:!?'".indexOf(c) < 0) break;
            end--;
        }
        return link.substring(0, end);
    }

    /** A web address the game will offer to open, or null. */
    private static URI address(String link) {
        try {
            URI uri = new URI(link.regionMatches(true, 0, "www.", 0, 4) ? "https://" + link : link);
            return uri.getHost() == null && uri.getAuthority() == null ? null : uri;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** The words of a message with its links underlined, to be tapped. */
    private Component styled(String text) {
        Matcher m = LINK.matcher(text);
        MutableComponent out = Component.empty();
        int from = 0;
        while (m.find()) {
            String link = bare(m.group());
            URI uri = address(link);
            if (uri == null) continue;
            out.append(named(text.substring(from, m.start())));
            out.append(Component.literal(link).setStyle(net.minecraft.network.chat.Style.EMPTY
                    .withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(uri))));
            from = m.start() + link.length();
        }
        if (from == 0) return named(text);
        return out.append(named(text.substring(from)));
    }

    /** The address under a tap on a bubble's words, or null. */
    private static URI linkAt(Hit h, double mx, double my) {
        float s = textScale();
        int line = (int) Math.floor((my - h.top - 5) / (10 * s));
        if (line < 0 || line >= h.row.lines.size()) return null;
        float at = (float) ((mx - h.x - 7) / s);
        float[] x = {0};
        URI[] found = {null};
        h.row.lines.get(line).accept((i, style, cp) -> {
            float w = Draw.font().getSplitter().stringWidth(FormattedCharSequence.codepoint(cp, style));
            if (at >= x[0] && at < x[0] + w && style.getClickEvent() instanceof ClickEvent.OpenUrl open) {
                found[0] = open.uri();
                return false;
            }
            x[0] += w;
            return x[0] <= at;
        });
        return found[0];
    }

    /** The words of a message with the emoji pictures, and in a group the @names of its members in bold. */
    private Component named(String text) {
        if (!chat.group() || text.indexOf('@') < 0) return Emoji.styled(text);
        MutableComponent out = Component.empty();
        Matcher m = MENTION.matcher(text);
        int from = 0;
        while (m.find()) {
            if (!Pocket.has(chat.members, m.group(1))) continue;
            out.append(Emoji.styled(text.substring(from, m.start())));
            out.append(Component.literal(m.group()).withStyle(ChatFormatting.BOLD));
            from = m.end();
        }
        out.append(Emoji.styled(text.substring(from)));
        return out;
    }

    private static float widest(List<FormattedCharSequence> lines) {
        float w = 0;
        for (FormattedCharSequence l : lines) w = Math.max(w, Draw.font().width(l));
        return w;
    }

    private static String reactionLine(Map<String, String> reactions) {
        if (reactions.isEmpty()) return null;
        StringBuilder out = new StringBuilder();
        for (String face : ChatSync.REACTIONS) {
            long n = reactions.values().stream().filter(face::equals).count();
            if (n == 0) continue;
            if (!out.isEmpty()) out.append(' ');
            out.append(face);
            if (n > 1) out.append(n);
        }
        return out.isEmpty() ? null : out.toString();
    }

    /** Words broken into lines, or the place they name instead. Splitting text is the dear part of laying a chat out. */
    private record Laid(List<FormattedCharSequence> lines, float widest, Waypoint.Target point) {
    }

    /** What the lines depend on. */
    private record Said(String text, int width, boolean deleted, List<String> members) {
    }

    private final Map<Said, Laid> laid = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Said, Laid> eldest) {
            return size() > 600;
        }
    };

    private Laid laid(String text, int textW, boolean deleted) {
        // Members matter for the bold @names; a copy, so that the key does not change under the map.
        Said said = new Said(text, textW, deleted, chat.group() ? List.copyOf(chat.members) : List.of());
        Laid done = laid.get(said);
        if (done != null) return done;
        Waypoint.Target point = deleted ? null : Waypoint.parse(text);
        List<FormattedCharSequence> lines = point != null ? List.of()
                : Draw.font().split(deleted ? Component.literal(text).withStyle(ChatFormatting.ITALIC) : styled(text), textW);
        done = new Laid(lines, widest(lines), point);
        laid.put(said, done);
        return done;
    }

    private List<Row> layoutChat() {
        List<Row> rows = new ArrayList<>();
        List<Msg> msgs = new ArrayList<>(chat.msgs);
        // Wider screens get wider bubbles and somewhat larger photos.
        float s = textScale();
        int textW = Math.max(40, Math.round((Phone.W - 68 - 14) / s));
        float photoScale = Math.min(1.4f, Phone.W / 200f);
        boolean blocked = Messenger.blocked(chat);
        msgs.removeIf(m -> !m.from.equalsIgnoreCase(Messenger.me()) && (blocked || Messenger.blocked(m.from)));
        int lastOwn = -1;
        if (Messenger.presence() && !chat.anon() && !Messenger.blocked(chat)) {
            for (int i = msgs.size() - 1; i >= 0 && lastOwn < 0; i--) {
                if (msgs.get(i).from.equalsIgnoreCase(Messenger.me()) && !msgs.get(i).pending) lastOwn = i;
            }
        }
        for (int i = 0; i < msgs.size(); i++) {
            Msg m = msgs.get(i);
            Msg prev = i > 0 ? msgs.get(i - 1) : null;
            Msg next = i + 1 < msgs.size() ? msgs.get(i + 1) : null;
            boolean mine = m.from.equalsIgnoreCase(Messenger.me());
            boolean deleted = ChatSync.deleted(chat, m);
            Media media = deleted ? null : m.media;
            String text = deleted ? tr("uphone.msg.deleted") : ChatSync.text(chat, m);
            ChatText.Quote quote = deleted || media != null ? null : ChatText.quote(text);
            if (quote != null) text = quote.body();
            ChatText.Poll poll = deleted || media != null || quote != null ? null : ChatText.poll(text);
            // A poll is narrower than the bubbles of words, so its question is laid out to its own width.
            int pollTextW = Math.max(40, Math.round((Math.min(POLL_W, Phone.W - 68) - 14) / s));
            Laid said = media == null ? laid(poll != null ? poll.question() : text, poll != null ? pollTextW : textW, deleted) : null;
            Waypoint.Target point = said != null && poll == null ? said.point() : null;
            List<FormattedCharSequence> lines = said != null ? said.lines() : List.of();
            float w, bubble;
            if (point != null) {
                w = CARD_W;
                bubble = CARD_H;
            } else if (poll != null) {
                w = Math.min(POLL_W, Phone.W - 68);
                bubble = lines.size() * 10 * s + 8 + poll.options().size() * OPT_H + 2;
            } else if (media == null) {
                w = said.widest() * s + 14;
                bubble = lines.size() * 10 * s + 8;
                if (quote != null) {
                    w = Math.max(w, Math.min(Draw.font().width(quoteLine(quote)) + 20, textW * s + 14));
                    bubble += QUOTE_H;
                }
            } else if (media.kind().equals("voice")) {
                w = VOICE_W;
                bubble = 28;
            } else {
                float pw = media.w() > 0 ? media.w() : 100, ph = media.h() > 0 ? media.h() : 100;
                float k = Math.min(PHOTO_W / pw, PHOTO_H / ph) * photoScale;
                w = Math.max(40, pw * k);
                bubble = Math.max(40, ph * k);
            }
            String sep = prev == null || m.ts - prev.ts > 10 * 60_000 ? dayTime(m.ts) : null;
            boolean sameAsPrev = prev != null && prev.from.equalsIgnoreCase(m.from) && sep == null;
            boolean showName = chat.group() && !mine && !sameAsPrev;
            boolean tail = next == null || !next.from.equalsIgnoreCase(m.from) || next.ts - m.ts > 10 * 60_000;
            String reactions = deleted ? null : reactionLine(ChatSync.reactions(chat, m));
            String note = ChatSync.edited(chat, m) ? tr("uphone.msg.edited") : null;
            if (i == lastOwn) {
                String mark = readMark(m.id);
                note = note == null ? mark : note + " · " + mark;
            }
            boolean named = !mine && chat.group() && media == null && !deleted && Messenger.mentions(text, Messenger.me());
            float total = bubble + (sameAsPrev ? 2 : 7) + (showName ? 11 : 0) + (sep != null ? 18 : 0)
                    + (reactions != null || note != null ? 12 : 0);
            rows.add(new Row(m, null, lines, w, bubble, total, mine, showName, sep, tail, reactions, note, deleted, named, point, quote, poll));
        }
        for (ChatStore.Waiting q : ChatStore.waiting(chat.id)) {
            Laid said = laid(ChatText.body(q.text), textW, false);
            Waypoint.Target point = said.point();
            List<FormattedCharSequence> lines = said.lines();
            float w = point != null ? CARD_W : said.widest() * s + 14;
            float bubble = point != null ? CARD_H : lines.size() * 10 * s + 8;
            String note = q.when == 0 ? tr("uphone.msg.queued") : tr("uphone.msg.scheduled", hm(minutes(q.when)));
            rows.add(new Row(null, q, lines, w, bubble, bubble + 19, true, false, null, true, null, note, false, false, point, null, null));
        }
        return rows;
    }

    /** Under one's own last message: whether it has been read, in a group by how many. */
    private String readMark(long id) {
        long read = chat.members.stream().filter(n -> !n.equalsIgnoreCase(Messenger.me()) && chat.readBy(n) >= id).count();
        if (read == 0) return tr("uphone.msg.delivered");
        return chat.group() ? tr("uphone.msg.read_by", read) : tr("uphone.msg.read");
    }

    /** The strip over the input bar: the message being changed, or names to mention. */
    private float stripH() {
        return editing != null || replying != null || !mentionChoices().isEmpty() ? 20 : 0;
    }

    /** Where the messages end: above the input bar and, when open, the emoji. */
    private float chatBottom() {
        return H - INPUT_H - (emojiOpen ? EMOJI_H : 0) - stripH();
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
        if (jumpTo != 0) { // a search result: that message comes near the top
            float before = 0;
            for (Row r : rows) {
                if (r.msg != null && r.msg.id == jumpTo) {
                    chatScroll = top + 30 - before - bottom + 6 + total;
                    lit = jumpTo;
                    litAt = System.currentTimeMillis();
                    jumpTo = 0;
                    break;
                }
                before += r.height;
            }
        }
        chatScroll = Math.max(0, Math.min(chatScroll, Math.max(0, total - viewport)));
        if (total - chatScroll <= viewport + 30 && chat.historyLoaded && chat.moreHistory) Messenger.loadHistory(chat);

        hits.clear();
        float s = textScale();
        Draw.clip(g, 0, (int) top, Phone.W, (int) bottom);
        // A few messages start under the header; a long chat shows its end and scrolls back from there.
        float y = Math.min(top + 8, bottom - 6 - total + chatScroll);
        for (Row r : rows) {
            if (y > bottom || y + r.height < top) {
                y += r.height;
                continue;
            }
            float bh = r.bubble;
            float cy = y + r.height - r.under() - bh;
            if (r.separator != null) Draw.centered(g, r.separator, Phone.W / 2f, y + 6, Ui.SECONDARY);
            float bx = r.mine ? Phone.W - 10 - r.width : 13 + FACE;
            if (r.showName) Draw.text(g, PhoneConfig.nameOf(r.msg.from), bx + 9, cy - 11, Ui.SECONDARY);
            // Their head stands at the last message of a run, by its tail.
            if (!r.mine && r.tail) Avatar.player(g, r.msg.from, 6, cy + bh - FACE, FACE, 0xFFFFFFFF);
            int bg = r.mine ? (r.msg == null ? 0xFF9CC9FF : r.msg.pending ? 0xFF7DBBFF : Ui.BLUE) : 0xFFE9E9EB;
            int fg = r.mine ? 0xFFFFFFFF : Ui.LABEL;
            if (r.deleted) {
                bg = Ui.TINT;
                fg = Ui.SECONDARY;
            }
            if (r.msg != null && r.msg.id == lit && System.currentTimeMillis() - litAt < 2000) {
                Draw.roundRect(g, bx - 3, cy - 3, r.width + 6, bh + 6, 11, 0x88FFD60A);
            } else if (r.named) {
                Draw.roundRect(g, bx - 1.5f, cy - 1.5f, r.width + 3, bh + 3, 10, 0xFFFF9500);
            }
            Media media = r.media();
            if (media != null && media.kind().equals("photo")) {
                photoBubble(g, media, bx, cy, r.width, bh);
            } else if (r.point != null) {
                pointCard(g, r.point, bx, cy);
            } else {
                Draw.roundRect(g, bx, cy, r.width, bh, Math.min(9, bh / 2), bg);
                if (r.tail) {
                    // A small tail at the bottom corner, as in phone messengers.
                    if (r.mine) Draw.roundRect(g, bx + r.width - 6, cy + bh - 7, 9, 7, 3.5f, bg);
                    else Draw.roundRect(g, bx - 3, cy + bh - 7, 9, 7, 3.5f, bg);
                }
                if (media != null) {
                    voiceBubble(g, media, bx, cy, r.width, r.mine);
                } else {
                    float ly = cy + 5;
                    if (r.quote != null) {
                        Draw.rect(g, bx + 7, ly, 1.6f, QUOTE_H - 2, r.mine ? 0xFFFFFFFF : Ui.BLUE);
                        Draw.text(g, Draw.fit(quoteLine(r.quote), r.width - 22), bx + 12, ly + 0.5f, r.mine ? 0xCCFFFFFF : Ui.SECONDARY);
                        ly += QUOTE_H;
                    }
                    for (FormattedCharSequence line : r.lines) {
                        g.pose().pushMatrix();
                        g.pose().translate(Math.round(bx + 7), Math.round(ly));
                        g.pose().scale(s, s);
                        g.text(Draw.font(), line, 0, 0, Draw.ink(fg), false);
                        g.pose().popMatrix();
                        ly += 10 * s;
                    }
                    if (r.poll != null) pollOptions(g, r, bx, ly + 3, fg);
                }
            }
            if (r.under() > 0) {
                float ly = cy + bh + 2;
                float beside = r.mine ? bx + r.width : bx;
                if (r.reactions != null) {
                    float rw = Emoji.width(r.reactions) + 10, rx = r.mine ? bx + r.width - rw : bx;
                    Draw.roundRect(g, rx, ly - 2, rw, 12, 6, Ui.TINT);
                    Emoji.draw(g, r.reactions, rx + 5, ly, Ui.LABEL);
                    beside = r.mine ? rx - 3 : rx + rw + 3;
                }
                if (r.note != null) {
                    if (r.mine) Draw.right(g, r.note, beside, ly, Ui.SECONDARY);
                    else Draw.text(g, r.note, beside, ly, Ui.SECONDARY);
                }
            }
            float shown = Math.max(top, cy), tall = Math.min(bottom, cy + bh) - shown;
            if (tall > 0) hits.add(new Hit(bx, shown, r.width, tall, cy, r));
            y += r.height;
        }
        if (chat.loadingHistory) Draw.centered(g, tr("uphone.msg.loading"), Phone.W / 2f, top + 6, Ui.SECONDARY);
        g.disableScissor();

        // Header.
        Draw.rect(g, 0, 0, Phone.W, HEAD_H, 0xF5F7F7F9);
        Draw.rect(g, 0, HEAD_H - 0.5f, Phone.W, 0.5f, Ui.SEPARATOR);
        int otherUnread = Messenger.unreadTotal() - (Messenger.blocked(chat) ? 0 : chat.unread);
        Draw.text(g, "<" + (otherUnread > 0 ? " " + otherUnread : ""), 12, Phone.STATUS + 16, Ui.BLUE);
        if (chat.group()) Avatar.group(g, chat.id, Phone.W / 2f - 13, Phone.STATUS + 4, 26, 0xFFF7F7F9);
        else Avatar.player(g, chat.title(), Phone.W / 2f - 13, Phone.STATUS + 4, 26, 0xFFF7F7F9);
        int calling = chat.group() ? Calls.inRoom(chat.id).size() : 0;
        boolean here = !chat.group() && Messenger.online(chat.title());
        String away = null;
        if (!here && chat.direct() && !Messenger.blocked(chat)) {
            Messenger.Seen seen = Messenger.lastSeen(chat.title());
            if (seen != null && seen.recent()) away = tr("uphone.msg.recently");
            else if (seen != null && seen.at() > 0) away = tr("uphone.msg.last_seen", dayTime(seen.at()));
        }
        String sub = calling > 0 ? tr("uphone.call.ongoing", calling)
                : chat.group() ? tr("uphone.msg.members", chat.members.size())
                : Messenger.hidFromMe(chat.title()) ? tr("uphone.msg.long_ago")
                : here ? tr("uphone.msg.online") : away;
        List<String> writing = Messenger.blocked(chat) ? List.of() : ChatSync.typists(chat);
        if (!writing.isEmpty()) {
            sub = chat.group() ? tr("uphone.msg.typing_name", PhoneConfig.nameOf(writing.getFirst())) : tr("uphone.msg.typing");
        }
        if (chat.group() && !Messenger.blocked(chat)) { // the group call: green, brighter while one goes on
            Draw.circle(g, Phone.W - 22, Phone.STATUS + 18, 11, calling > 0 ? 0xFF34C759 : Ui.TINT);
            int ink = calling > 0 ? 0xFFFFFFFF : 0xFF29B34A;
            Draw.roundRect(g, Phone.W - 28, Phone.STATUS + 18, 12, 4, 2, ink);
            Draw.roundRect(g, Phone.W - 28, Phone.STATUS + 14, 4, 6, 2, ink);
            Draw.roundRect(g, Phone.W - 20, Phone.STATUS + 14, 4, 6, 2, ink);
        }
        magnifier(g, searchX(), Phone.STATUS + 18);
        Draw.centered(g, Draw.fit(chat.shown(), Phone.W - 60), Phone.W / 2f, Phone.STATUS + 33, Ui.LABEL);
        if (Messenger.muted(chat)) mutedMark(g, Phone.W / 2f + 18, Phone.STATUS + 10);
        if (sub != null) {
            Draw.centered(g, Draw.fit(sub, Phone.W - 20), Phone.W / 2f, Phone.STATUS + 44,
                    !writing.isEmpty() ? Ui.BLUE : here || calling > 0 ? 0xFF34C759 : Ui.SECONDARY);
        }

        // Input bar, with the strip and the emoji over it.
        Draw.rect(g, 0, bottom, Phone.W, H - bottom, 0xFFF7F7F9);
        Draw.rect(g, 0, bottom, Phone.W, 0.5f, Ui.SEPARATOR);
        if (stripH() > 0) drawStrip(g, bottom);
        if (emojiOpen) {
            float cw = emojiCellW(), grid = H - INPUT_H - EMOJI_H;
            for (int i = 0; i < Emoji.ALL.length; i++) {
                float ex = 1 + i % 9 * cw, ey = grid + 3 + i / 9 * EMOJI_CELL;
                if (Draw.inside(mx, my, ex, ey, cw, EMOJI_CELL)) Draw.roundRect(g, ex, ey, cw, EMOJI_CELL, 5, 0xFFE0E0E5);
                Emoji.draw(g, Emoji.ALL[i], ex + (cw - Emoji.width(Emoji.ALL[i])) / 2f + 0.5f, ey + 7, 0xFFFFFFFF);
            }
        }
        drawInputBar(g, H - INPUT_H);
    }

    /** Where the search button stands: at the edge, or beside the group's call button. */
    private float searchX() {
        return chat.group() ? Phone.W - 46 : Phone.W - 22;
    }

    private static void magnifier(GuiGraphicsExtractor g, float x, float y) {
        Draw.circle(g, x - 1.5f, y - 1.5f, 5.5f, Ui.BLUE);
        Draw.circle(g, x - 1.5f, y - 1.5f, 3.8f, 0xFFF7F7F9);
        for (int i = 0; i < 4; i++) Draw.rect(g, x + 2 + i, y + 2 + i, 1.8f, 1.8f, Ui.BLUE);
    }

    private static void pointCard(GuiGraphicsExtractor g, Waypoint.Target p, float x, float y) {
        Draw.roundRect(g, x, y, CARD_W, CARD_H, 10, Ui.TINT);
        Draw.circle(g, x + 14, y + 13, 7, 0xFFFF3B30);
        Draw.circle(g, x + 14, y + 13, 2.5f, 0xFFFFFFFF);
        Draw.text(g, Draw.fit(p.name.isEmpty() ? tr("uphone.msg.point") : p.name, CARD_W - 32), x + 26, y + 6, Ui.LABEL);
        String where = p.x + " " + (p.height ? String.valueOf(p.y) : "~") + " " + p.z + " · " + Pocket.dimensionName(p.dim);
        Draw.text(g, Draw.fit(where, CARD_W - 12), x + 6, y + 24, Ui.SECONDARY);
        boolean leads = Waypoint.leadsTo(p.dim, p.x, p.z);
        Draw.roundRect(g, x + 6, y + CARD_H - 20, CARD_W - 12, 15, 7, leads ? 0xFF34C759 : 0xFF0A84FF);
        Draw.centered(g, Draw.fit(tr(leads ? "uphone.waypoint.on" : "uphone.waypoint.route"), CARD_W - 16),
                x + CARD_W / 2, y + CARD_H - 16.5f, 0xFFFFFFFF);
    }

    /** Members whose name starts with what was typed after the last @. */
    private List<String> mentionChoices() {
        if (chat == null || !chat.group() || editing != null || replying != null || !input.focused()) return List.of();
        Matcher m = MENTION_END.matcher(input.value());
        if (!m.find()) return List.of();
        String part = m.group(1).toLowerCase(Locale.ROOT);
        return chat.members.stream().filter(n -> !n.equalsIgnoreCase(Messenger.me()))
                .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(part) || PhoneConfig.nameOf(n).toLowerCase(Locale.ROOT).startsWith(part))
                .limit(4).toList();
    }

    private void drawStrip(GuiGraphicsExtractor g, float y) {
        if (editing != null) {
            Draw.text(g, Draw.fit(tr("uphone.msg.editing"), Phone.W - 40), 12, y + 6, Ui.BLUE);
            Draw.right(g, "✕", Phone.W - 14, y + 6, Ui.SECONDARY);
            return;
        }
        if (replying != null) {
            Draw.rect(g, 12, y + 4, 1.6f, 12, Ui.BLUE);
            Draw.text(g, Draw.fit(tr("uphone.msg.replying", PhoneConfig.nameOf(replying.from), ChatText.snippet(quoted(chat, replying))), Phone.W - 52), 18, y + 6, Ui.BLUE);
            Draw.right(g, "✕", Phone.W - 14, y + 6, Ui.SECONDARY);
            return;
        }
        float x = 8;
        for (String n : mentionChoices()) {
            String label = "@" + n;
            float w = Draw.font().width(label) + 12;
            if (x > 8 && x + w > Phone.W - 4) break;
            Draw.roundRect(g, x, y + 3, w, 15, 7, Ui.TINT);
            Draw.text(g, label, x + 6, y + 6.5f, Ui.BLUE);
            x += w + 4;
        }
    }

    private void clickStrip(double mx) {
        if (editing != null) {
            if (mx > Phone.W - 34) stopEdit();
            return;
        }
        if (replying != null) {
            if (mx > Phone.W - 34) replying = null;
            return;
        }
        float x = 8;
        for (String n : mentionChoices()) {
            float w = Draw.font().width("@" + n) + 12;
            if (x > 8 && x + w > Phone.W - 4) break;
            if (mx >= x && mx < x + w) {
                Matcher m = MENTION_END.matcher(input.value());
                if (m.find()) input.set(input.value().substring(0, m.start(1) - 1) + "@" + n + " ");
                input.focus(true);
                return;
            }
            x += w + 4;
        }
    }

    private void startEdit(Msg m, String raw) {
        editing = m;
        replying = null;
        emojiOpen = false;
        editHead = ChatText.head(raw);
        String text = ChatText.body(raw);
        input.set(text);
        typedBefore = input.value();
        input.focus(true);
    }

    private void stopEdit() {
        editing = null;
        editHead = "";
        input.set("");
        typedBefore = "";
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
        if (!ChatSync.mayWrite(chat)) {
            Draw.centered(g, Draw.fit(tr(chat.anon() ? "uphone.msg.no_reply" : "uphone.msg.admin_writes"), Phone.W - 12),
                    Phone.W / 2f, barY + 12, Ui.SECONDARY);
            return;
        }
        // Said in the box itself, so that nothing goes out under a borrowed name unnoticed.
        input.placeholder = !dev.vlads.uphone.net.Dark.mask().isEmpty() && chat.direct()
                ? tr("uphone.dark.as", dev.vlads.uphone.net.Dark.mask()) : tr("uphone.msg.placeholder");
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
        // Without a signal or while the relay cannot be reached typed words are put by, so the button works then too.
        boolean sends = online || typed && putBy();
        Draw.circle(g, Phone.W - 18, fy + 11, 11, sends ? Ui.BLUE : 0xFFD1D1D6);
        if (typed) Draw.centered(g, editing != null ? "✔" : "↑", Phone.W - 17.5f, fy + 7, 0xFFFFFFFF);
        else {
            float cx = Phone.W - 18, cy = fy + 11;
            Draw.roundRect(g, cx - 2.5f, cy - 7, 5, 9, 2.5f, 0xFFFFFFFF);
            Draw.rect(g, cx - 5, cy - 1, 1.2f, 3, 0xFFFFFFFF);
            Draw.rect(g, cx + 3.8f, cy - 1, 1.2f, 3, 0xFFFFFFFF);
            Draw.rect(g, cx - 5, cy + 2, 10, 1.2f, 0xFFFFFFFF);
            Draw.rect(g, cx - 0.7f, cy + 3, 1.4f, 3.5f, 0xFFFFFFFF);
        }
    }

    /** The line a reply shows over its words: whom it answers, and the start of what was said. */
    private static String quoteLine(ChatText.Quote q) {
        return PhoneConfig.nameOf(q.nick()) + ": " + q.snippet();
    }

    /** What a message is called in a quote: its words, a poll's question, or the kind of attachment. */
    private static String quoted(Chat c, Msg m) {
        if (m.media != null) return tr("uphone.msg." + m.media.kind());
        String text = ChatSync.text(c, m);
        ChatText.Poll poll = ChatText.poll(text);
        return poll != null ? poll.question() : ChatText.body(text);
    }

    /** The options of a poll with how many chose each, from {@code y}; the own choice is ticked. */
    private void pollOptions(GuiGraphicsExtractor g, Row r, float bx, float y, int fg) {
        if (r.msg == null) return;
        Map<String, Integer> votes = Polls.votes(chat, r.msg);
        Integer mine = votes.get(Messenger.me().toLowerCase(Locale.ROOT));
        float w = r.width - 14;
        for (int i = 0; i < r.poll.options().size(); i++) {
            float oy = y + i * OPT_H;
            int n = Polls.count(votes, i);
            Draw.roundRect(g, bx + 7, oy, w, OPT_H - 3, 5, r.mine ? 0x33FFFFFF : 0x14000000);
            if (n > 0) Draw.roundRect(g, bx + 7, oy, Math.max(8, w * n / votes.size()), OPT_H - 3, 5, r.mine ? 0x66FFFFFF : 0x550A84FF);
            Draw.text(g, Draw.fit((mine != null && mine == i ? "\u2714 " : "") + r.poll.options().get(i), w - 24), bx + 11, oy + 3.5f, fg);
            if (n > 0) Draw.right(g, String.valueOf(n), bx + 7 + w - 4, oy + 3.5f, fg);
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
        Draw.cornerMask(g, x, y, w, h, 9, Draw.paper(0xFFFFFFFF));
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
        Draw.text(g, clockTime(playing ? (int) (done * media.ms()) : media.ms()), x + w - 56, cy - 4, mine ? 0xFFFFFFFF : Ui.LABEL);
        // The speed it plays at: a tap on the pill changes it.
        Draw.roundRect(g, x + w - 28, cy - 6, 24, 12, 6, mine ? 0x44FFFFFF : 0x22000000);
        Draw.centered(g, speedLabel(), x + w - 16, cy - 3.5f, mine ? 0xFFFFFFFF : Ui.LABEL);
    }

    private static String speedLabel() {
        return switch (Voice.speed()) {
            case 150 -> "1.5\u00D7";
            case 200 -> "2\u00D7";
            default -> "1\u00D7";
        };
    }

    private static String clockTime(int ms) {
        return ms / 60_000 + ":" + String.format(java.util.Locale.ROOT, "%02d", ms / 1000 % 60);
    }

    // ---- chat info, photo picker, photo view ----

    private void renderInfo(GuiGraphicsExtractor g) {
        Draw.rect(g, 0, 0, Phone.W, H, Ui.GROUP_BG);
        Draw.text(g, "<", 12, Phone.STATUS + 8, Ui.BLUE);
        infoScroll = Math.max(0, Math.min(infoScroll, infoHeight - (H - 16)));
        float o = -infoScroll;
        Draw.clip(g, 0, Phone.STATUS + 20, Phone.W, H - 12);
        if (chat.group()) Avatar.group(g, chat.id, Phone.W / 2f - 32, 52 + o, 64, Ui.GROUP_BG);
        else Avatar.player(g, chat.title(), Phone.W / 2f - 32, 52 + o, 64, Ui.GROUP_BG);
        if (renamingGroup) {
            groupName.render(g, 20, 126 + o, Phone.W - 40, Ui.LABEL, 0xFFB0B0B5);
        } else {
            // A tap on a group's picture or name changes it: the pencils say so.
            String shown = Draw.fit(chat.shown(), (Phone.W - (chat.group() ? 44 : 20)) / 1.5f);
            Draw.centered(g, chat.group() ? shown + " ✎" : shown, Phone.W / 2f, 124 + o, 1.5f, Ui.LABEL);
            if (chat.group()) Draw.text(g, "✎", Phone.W / 2f + 28, 106 + o, Ui.BLUE);
        }
        Ui.group(g, 148 + o, 2, 32);
        Draw.text(g, tr("uphone.msg.mute"), 24, 160 + o, Ui.LABEL);
        Ui.toggle(g, Phone.W - 58, 154 + o, Messenger.muted(chat));
        Draw.text(g, tr("uphone.msg.block"), 24, 192 + o, 0xFFFF3B30);
        Ui.toggle(g, Phone.W - 58, 186 + o, Messenger.blocked(chat));
        float y = 224 + o;
        if (chat.group()) {
            Draw.text(g, tr("uphone.msg.members", chat.members.size()).toUpperCase(Phone.locale()), 24, y, Ui.SECONDARY);
            y += 12;
            int n = chat.members.size();
            Ui.group(g, y, n, 22);
            for (int i = 0; i < n; i++) {
                String nick = chat.members.get(i);
                boolean maker = nick.equalsIgnoreCase(chat.owner);
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), Phone.W - (maker ? 110 : 60)), 24, y + 7 + i * 22, Ui.LABEL);
                if (maker) Draw.right(g, tr("uphone.msg.maker"), Phone.W - 22, y + 7 + i * 22, Ui.SECONDARY);
            }
            y += n * 22 + 10;
            if (ChatSync.mayAdd(chat)) {
                Ui.group(g, y, 1, 30);
                Draw.centered(g, tr("uphone.msg.add_member"), Phone.W / 2f, y + 11, Ui.BLUE);
                y += 40;
            }
            ChatStore.Rules rules = ChatSync.rules(chat);
            if (ChatSync.owner(chat)) {
                Ui.group(g, y, 2, 32);
                Draw.text(g, Draw.fit(tr("uphone.msg.rule_write"), Phone.W - 88), 24, y + 12, Ui.LABEL);
                Ui.toggle(g, Phone.W - 58, y + 6, rules.write);
                Draw.text(g, Draw.fit(tr("uphone.msg.rule_add"), Phone.W - 88), 24, y + 44, Ui.LABEL);
                Ui.toggle(g, Phone.W - 58, y + 38, rules.add);
                y += 74;
            } else if (rules.write || rules.add) {
                Draw.centered(g, Draw.fit(tr("uphone.msg.rules_set"), Phone.W - 16), Phone.W / 2f, y + 2, Ui.SECONDARY);
                y += 16;
            }
            Ui.group(g, y, 1, 30);
            Draw.centered(g, tr("uphone.msg.leave"), Phone.W / 2f, y + 11, 0xFFFF3B30);
            y += 40;
        } else {
            Ui.group(g, y, 1, 30);
            Draw.centered(g, Draw.fit(tr("uphone.color.share"), Phone.W - 32), Phone.W / 2f, y + 11, Ui.BLUE);
            y += 40;
            Integer offer = ColorOffers.from(chat.title());
            if (offer != null) {
                Ui.group(g, y, 1, 30);
                Draw.circle(g, 30, y + 15, 7, PhoneModel.COLORS[offer]);
                Draw.text(g, Draw.fit(tr("uphone.color." + PhoneModel.COLOR_KEYS[offer]), Phone.W - 120), 42, y + 11, Ui.LABEL);
                Draw.right(g, tr("uphone.color.apply"), Phone.W - 22, y + 11, Ui.BLUE);
                y += 40;
            }
        }
        infoHeight = y + infoScroll;
        g.disableScissor();
    }

    private void groupPictureMenu() {
        Chat group = chat;
        Sheet menu = new Sheet(tr("uphone.msg.group_photo")).item(tr("uphone.msg.group_photo_pick"), () -> {
            pickingGroup = true;
            pointTab = false;
            pickScroll = 0;
            Gallery.refresh();
            page = Page.PICK;
        });
        if (Avatars.GROUP.has(group.id)) {
            menu.item(tr("uphone.msg.group_photo_remove"), 0xFFFF3B30, () -> Avatars.GROUP.setGroup(group.id, null));
        }
        sheet = menu;
    }

    private void clickInfo(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            back();
            phone.click();
            return;
        }
        double at = my + infoScroll; // as the page lies, scrolled or not
        String about = chat.about();
        if (renamingGroup && !(at >= 120 && at < 144)) unfocus(); // a tap elsewhere drops the new name
        if (chat.group() && at >= 52 && at < 118 && Math.abs(mx - Phone.W / 2f) < 34) {
            groupPictureMenu();
        } else if (chat.group() && at >= 120 && at < 144) {
            if (!renamingGroup) {
                renamingGroup = true;
                groupName.set(chat.name == null ? "" : chat.name);
                groupName.focus(true);
            }
        } else if (at >= 148 && at < 180) {
            Messenger.mute(about, !Messenger.muted(chat));
        } else if (at >= 180 && at < 212) {
            Messenger.block(about, !Messenger.blocked(chat));
        } else if (chat.group()) {
            float y = 236 + chat.members.size() * 22 + 10;
            if (ChatSync.mayAdd(chat)) {
                if (at >= y && at < y + 30) {
                    page = Page.ADD;
                    picked.clear();
                    to.set("");
                    addScroll = 0;
                    to.focus(true);
                    phone.click();
                    return;
                }
                y += 40;
            }
            ChatStore.Rules rules = ChatSync.rules(chat);
            if (ChatSync.owner(chat)) {
                if (at >= y && at < y + 64) {
                    boolean first = at < y + 32;
                    ChatSync.setRules(chat, first != rules.write, first == rules.add);
                    phone.click();
                    return;
                }
                y += 74;
            } else if (rules.write || rules.add) {
                y += 16;
            }
            if (at < y || at >= y + 30) return;
            Messenger.leave(chat.id);
            page = Page.LIST;
            chat = null;
        } else if (at >= 224 && at < 254) {
            ColorOffers.send(chat.title());
        } else if (at >= 264 && at < 294 && ColorOffers.from(chat.title()) != null) {
            ColorOffers.apply(chat.title());
        } else {
            return;
        }
        phone.click();
    }

    // ---- adding to a group ----

    private List<String> addable() {
        if (chat == null) return List.of();
        List<String> people = suggestions();
        people.removeIf(n -> Pocket.has(chat.members, n) || !Pocket.nick(n));
        return people;
    }

    private void renderAdd(GuiGraphicsExtractor g, double mx, double my) {
        float hy = Phone.STATUS + 12;
        Draw.text(g, "<", 12, hy, Ui.BLUE);
        Draw.centered(g, tr("uphone.msg.add_member"), Phone.W / 2f, hy, Ui.LABEL);
        float y = Phone.STATUS + 30;
        Draw.rect(g, 0, y, Phone.W, 0.5f, Ui.SEPARATOR);
        to.render(g, 12, y + 9, Phone.W - 24, Ui.LABEL, 0xFFB0B0B5);
        float top = y + 26;
        Draw.rect(g, 0, top, Phone.W, 0.5f, Ui.SEPARATOR);
        List<String> people = addable();
        Draw.clip(g, 0, (int) top + 1, Phone.W, H - 12);
        for (int i = 0; i < people.size(); i++) {
            float ry = top + i * 36 - addScroll;
            String nick = people.get(i);
            boolean hover = my >= top && Draw.inside(mx, my, 0, ry, Phone.W, 36);
            if (hover) Draw.rect(g, 0, ry, Phone.W, 36, Ui.TINT);
            Avatar.player(g, nick, 14, ry + 5, 26, hover ? Ui.TINT : 0xFFFFFFFF);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), Phone.W - 70), 50, ry + 14, Ui.LABEL);
            Draw.rect(g, 50, ry + 35.5f, Phone.W - 50, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
        if (people.isEmpty()) Draw.centered(g, tr("uphone.msg.nobody"), Phone.W / 2f, top + 20, Ui.SECONDARY);
    }

    private void clickAdd(double mx, double my) {
        float top = Phone.STATUS + 56;
        if (my < Phone.STATUS + 30) {
            back();
        } else if (my < top) {
            to.focus(true);
        } else {
            List<String> people = addable();
            int i = (int) ((my - top + addScroll) / 36);
            if (i < 0 || i >= people.size() || !Messenger.addMember(chat.id, people.get(i))) return;
            ChatSync.tellRules(chat, List.of(people.get(i)));
            unfocus();
            page = Page.INFO;
        }
        phone.click();
    }

    // ---- search ----

    private void openSearch() {
        unfocus();
        Voice.cancel();
        emojiOpen = false;
        search.set("");
        searchScroll = 0;
        searchPages = 0;
        page = Page.SEARCH;
        search.focus(true);
    }

    /** The messages of the chat that hold the words searched for, newest first. */
    private List<Msg> found() {
        String words = search.value().strip().toLowerCase(Locale.ROOT);
        if (words.isEmpty() || chat == null) return List.of();
        List<Msg> out = new ArrayList<>();
        boolean blocked = Messenger.blocked(chat);
        for (int i = chat.msgs.size() - 1; i >= 0 && out.size() < 100; i--) {
            Msg m = chat.msgs.get(i);
            if (m.id <= 0 || m.media != null || ChatSync.deleted(chat, m)) continue;
            if (!m.from.equalsIgnoreCase(Messenger.me()) && (blocked || Messenger.blocked(m.from))) continue;
            if (ChatSync.text(chat, m).toLowerCase(Locale.ROOT).contains(words)) out.add(m);
        }
        return out;
    }

    private void renderSearch(GuiGraphicsExtractor g, double mx, double my) {
        Draw.text(g, "<", 12, Phone.STATUS + 12, Ui.BLUE);
        Draw.roundRect(g, 26, Phone.STATUS + 5, Phone.W - 34, 22, 11, Ui.TINT);
        search.render(g, 36, Phone.STATUS + 12, Phone.W - 54, Ui.LABEL, 0xFF9A9AA0);
        float top = Phone.STATUS + 34;
        List<Msg> list = found();
        if (list.isEmpty()) {
            if (!search.value().isBlank()) {
                String why = chat.loadingHistory || chat.moreHistory && searchPages < 30 ? "uphone.msg.searching" : "uphone.msg.not_found";
                Draw.centered(g, tr(why), Phone.W / 2f, top + 20, Ui.SECONDARY);
            }
            return;
        }
        searchScroll = Math.max(0, Math.min(searchScroll, list.size() * RESULT - (H - 12 - top)));
        Draw.clip(g, 0, (int) top, Phone.W, H - 12);
        for (int i = 0; i < list.size(); i++) {
            float y = top + i * RESULT - searchScroll;
            if (y < top - RESULT || y > H) continue;
            Msg m = list.get(i);
            if (my >= top && Draw.inside(mx, my, 0, y, Phone.W, RESULT)) Draw.rect(g, 0, y, Phone.W, RESULT, Ui.TINT);
            String time = shortTime(m.ts);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(m.from), Phone.W - 36 - Draw.font().width(time)), 12, y + 5, Ui.LABEL);
            Draw.right(g, time, Phone.W - 12, y + 5, Ui.SECONDARY);
            Emoji.draw(g, Emoji.fit(ChatSync.text(chat, m), Phone.W - 24), 12, y + 17, Ui.SECONDARY);
            Draw.rect(g, 12, y + RESULT - 0.5f, Phone.W - 12, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private void clickSearch(double mx, double my) {
        float top = Phone.STATUS + 34;
        if (my < top) {
            if (mx < 26) back();
            else search.focus(true);
        } else {
            List<Msg> list = found();
            int i = (int) ((my - top + searchScroll) / RESULT);
            if (i < 0 || i >= list.size()) return;
            unfocus();
            jumpTo = list.get(i).id;
            page = Page.CHAT;
        }
        phone.click();
    }

    // ---- the photo picker ----

    private static List<Gallery.Photo> pickable() {
        return Gallery.photos().stream().filter(p -> !p.video && !p.gif).toList();
    }

    private void renderPick(GuiGraphicsExtractor g) {
        Draw.text(g, tr("uphone.msg.cancel"), 12, Phone.STATUS + 8, Ui.BLUE);
        String[] tabs = {tr("uphone.msg.tab_photo"), tr("uphone.msg.tab_point")};
        for (int i = 0; i < 2 && !pickingGroup; i++) {
            float x = Phone.W / 2f - 62 + i * 64;
            boolean on = pointTab == (i == 1);
            Draw.roundRect(g, x, Phone.STATUS + 18, 60, 14, 7, on ? Ui.BLUE : Ui.TINT);
            Draw.centered(g, tabs[i], x + 30, Phone.STATUS + 21, on ? 0xFFFFFFFF : Ui.LABEL);
        }
        if (pointTab) {
            renderPoints(g);
            return;
        }
        List<Gallery.Photo> list = pickable();
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.msg.no_photos"), Phone.W / 2f, 180, Ui.SECONDARY);
            return;
        }
        int cols = pickCols();
        float cw = pickW(), ch = pickH();
        pickScroll = Math.max(0, Math.min(pickScroll, pickMax(list.size()))); // the width may have changed
        Draw.clip(g, 0, (int) PICK_Y, Phone.W, H - 12);
        for (int i = 0; i < list.size(); i++) {
            float x = 4 + i % cols * (cw + 4), y = PICK_Y + i / cols * (ch + 4) - pickScroll;
            if (y < PICK_Y - ch || y > H) continue;
            Gallery.Photo p = list.get(i);
            Gallery.want(p);
            Draw.rect(g, x, y, cw, ch, Ui.TINT);
            if (p.tex == null) continue;
            // cover the cell, cutting what sticks out
            float k = Math.max(cw / p.w, ch / p.h);
            Draw.clip(g, Math.round(x), Math.round(y), Math.round(x + cw), Math.round(y + ch));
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

    /** Where the player stands, then the saved places of this world. */
    private static List<Waypoint.Target> points() {
        List<Waypoint.Target> out = new ArrayList<>();
        var player = Minecraft.getInstance().player;
        if (player != null) {
            out.add(Waypoint.target(tr("uphone.msg.here"), Pocket.dimension(), player.getBlockX(), player.getBlockY(),
                    player.getBlockZ(), true));
        }
        out.addAll(((PlacesApp) Apps.PLACES).targets());
        return out;
    }

    private void renderPoints(GuiGraphicsExtractor g) {
        List<Waypoint.Target> list = points();
        pickScroll = Math.max(0, Math.min(pickScroll, list.size() * RESULT - (H - 12 - PICK_Y)));
        Draw.clip(g, 0, (int) PICK_Y, Phone.W, H - 12);
        for (int i = 0; i < list.size(); i++) {
            float y = PICK_Y + i * RESULT - pickScroll;
            if (y < PICK_Y - RESULT || y > H) continue;
            Waypoint.Target p = list.get(i);
            Draw.circle(g, 18, y + RESULT / 2, 5, 0xFFFF3B30);
            Draw.text(g, Draw.fit(p.name, Phone.W - 44), 32, y + 5, Ui.LABEL);
            Draw.text(g, p.x + " " + (p.height ? String.valueOf(p.y) : "~") + " " + p.z, 32, y + 17, Ui.SECONDARY);
            Draw.rect(g, 32, y + RESULT - 0.5f, Phone.W - 32, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    private void clickPoint(double my) {
        List<Waypoint.Target> list = points();
        int i = (int) ((my - PICK_Y + pickScroll) / RESULT);
        if (i < 0 || i >= list.size()) return;
        String text = Waypoint.message(list.get(i));
        if (putBy()) ChatSync.later(chat.id, "", text, 0);
        else if (!dev.vlads.uphone.net.Dark.write(chat, text)) return;
        page = Page.CHAT;
        chatScroll = 0;
        phone.click();
    }

    private void clickPick(double mx, double my) {
        if (!pickingGroup && my >= Phone.STATUS + 18 && my < Phone.STATUS + 34 && mx >= Phone.W / 2f - 62 && mx < Phone.W / 2f + 62) {
            pointTab = mx >= Phone.W / 2f;
            pickScroll = 0;
            phone.click();
            return;
        }
        if (pointTab && my >= PICK_Y) {
            clickPoint(my);
            return;
        }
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
        if (pickingGroup) {
            Avatars.GROUP.setGroup(chat.id, list.get(i).file);
            pickingGroup = false;
            page = Page.INFO;
        } else {
            sendPhoto(chat, list.get(i).file);
            page = Page.CHAT;
            chatScroll = 0;
        }
        phone.click();
    }

    /** Shrinks the picture to a size the relay takes and sends it. */
    static void sendPhoto(Chat to, Path file) {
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
        if (onHold != null && Math.hypot(mx - pressX, my - pressY) > 6) onTap = onHold = null;
        if (page == Page.PHOTO) zoom.drag(mx, my);
    }

    @Override
    public void release(double mx, double my) {
        Runnable tap = onTap;
        onTap = onHold = null;
        if (tap != null && sheet == null) tap.run();
        else if (page == Page.PHOTO) zoom.release(mx, my);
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
        Draw.clip(g, 0, (int) listTop, Phone.W, H - 12);
        for (int i = 0; i < people.size(); i++) {
            float ry = listTop + i * 36 - newScroll;
            String nick = people.get(i);
            boolean hover = my >= listTop && Draw.inside(mx, my, 0, ry, Phone.W, 36);
            int bg = hover ? 0xFFF0F0F2 : 0xFFFFFFFF;
            if (hover) Draw.rect(g, 0, ry, Phone.W, 36, bg);
            Avatar.player(g, nick, 14, ry + 5, 26, bg);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), Phone.W - 100), 50, ry + 9, Ui.LABEL);
            if (Messenger.listed(nick)) Draw.text(g, "UPhone", 50, ry + 20, 0xFF34C759);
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
            list.sort((a, b) -> Boolean.compare(Messenger.listed(b.getProfile().name()), Messenger.listed(a.getProfile().name())));
            for (PlayerInfo p : list) out.add(p.getProfile().name());
        }
        for (Chat c : Messenger.chats()) if (c.direct()) out.add(c.title());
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
        pressX = mx;
        pressY = my;
        onTap = onHold = null;
        if (sheet != null) {
            Sheet up = sheet;
            if (!up.click(mx, my) && sheet == up) sheet = null; // unless a row put another in its place
            phone.click();
            return true;
        }
        if (!split()) return clickPage(mx, my);
        if (mx < LIST_W) Ui.column(LIST_W, () -> clickList(mx, my));
        else if (page != Page.LIST) Ui.column(Phone.W - PANE_X, () -> clickPage(mx - PANE_X, my));
        return true;
    }

    private boolean clickList(double mx, double my) {
        if (Style.android() ? Style.onFab(mx, my) : Math.hypot(mx - (Phone.W - 26), my - (Phone.STATUS + 22)) < 13) {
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
        ChatStore.Data d = ChatStore.get();
        if (my >= CHIPS_Y - 2 && my < CHIPS_Y + 18) {
            if (mx >= Phone.W - 56) {
                sortSheet();
            } else if (!archiveView && mx < 142) {
                d.unreadOnly = mx >= 52;
                ChatStore.save();
                listScroll = 0;
            } else {
                return false;
            }
            phone.click();
            return true;
        }
        if (my < LIST_TOP) return false;
        List<Chat> chats = listed();
        int i = (int) ((my - LIST_TOP + listScroll) / ROW);
        if (headerRow()) {
            if (i == 0) {
                archiveView = !archiveView;
                listScroll = 0;
                phone.click();
                return true;
            }
            i--;
        }
        if (i < 0 || i >= chats.size()) return false;
        Chat tapped = chats.get(i);
        onTap = () -> {
            if (chat != null && !chat.id.equals(tapped.id)) Voice.stop();
            showChat(tapped);
            phone.click();
        };
        onHold = () -> chatMenu(tapped);
        heldFor = 0;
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
            case SEARCH -> clickSearch(mx, my);
            case ADD -> clickAdd(mx, my);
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
            if (mx < 50) {
                back();
            } else if (mx > Phone.W - 34 && chat.group() && !Messenger.blocked(chat)) {
                unfocus();
                Calls.startGroup(chat);
                if (Calls.busy()) phone.openApp(Apps.PHONE, null);
            } else if (Math.abs(mx - searchX()) < 12) {
                openSearch();
            } else {
                unfocus();
                Voice.cancel();
                infoScroll = 0;
                page = Page.INFO;
            }
            phone.click();
            return;
        }
        float barY = H - INPUT_H;
        if (my >= barY) {
            if (Messenger.blocked(chat)) {
                Messenger.block(chat.about(), false);
                phone.click();
            } else if (!ChatSync.mayWrite(chat)) {
                return;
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
                if (!input.value().isBlank()) {
                    if (editing != null) {
                        sendInput();
                    } else { // let go to send, held to choose when
                        onTap = this::sendInput;
                        onHold = chat != null && chat.group() ? this::sendMenu : this::scheduleSheet;
                        heldFor = 0;
                    }
                } else if (editing == null && Relay.status() == Relay.Status.ONLINE) {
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
        float strip = stripH();
        if (strip > 0 && my >= chatBottom() && my < chatBottom() + strip) {
            clickStrip(mx);
            phone.click();
            return;
        }
        if (emojiOpen && my >= H - INPUT_H - EMOJI_H) {
            int i = (int) ((my - (H - INPUT_H - EMOJI_H) - 3) / EMOJI_CELL) * 9 + (int) ((mx - 1) / emojiCellW());
            if (i >= 0 && i < Emoji.ALL.length) {
                input.insert(Emoji.ALL[i]);
                input.focus(true);
                phone.click();
            }
            return;
        }
        for (Hit h : hits) {
            if (my >= chatBottom() || !Draw.inside(mx, my, h.x, h.y, h.w, h.h)) continue;
            onTap = () -> tapBubble(h, mx, my);
            onHold = () -> bubbleMenu(h.row);
            heldFor = 0;
            return;
        }
        input.focus(false);
    }

    /** Takes the chat to the message that a reply quotes, when it is still among those loaded. */
    private void showQuoted(ChatText.Quote q) {
        for (int i = chat.msgs.size() - 1; i >= 0; i--) {
            Msg m = chat.msgs.get(i);
            if (m.id <= 0 || !m.from.equalsIgnoreCase(q.nick()) || ChatSync.deleted(chat, m)) continue;
            if (ChatText.snippet(quoted(chat, m)).equals(q.snippet())) {
                jumpTo = m.id;
                return;
            }
        }
    }

    private void tapBubble(Hit h, double mx, double my) {
        Media media = h.row.media();
        Waypoint.Target point = h.row.point;
        float inside = (float) my - h.top;
        if (media != null && media.kind().equals("voice") && mx >= h.x + h.w - 30) {
            Voice.cycleSpeed();
            phone.click();
            return;
        }
        if (h.row.quote != null && inside < 5 + QUOTE_H) {
            showQuoted(h.row.quote);
            phone.click();
            return;
        }
        if (h.row.poll != null && h.row.msg != null) {
            float first = 8 + h.row.lines.size() * 10 * textScale();
            int option = (int) Math.floor((inside - first) / OPT_H);
            if (inside >= first && option >= 0 && option < h.row.poll.options().size()) {
                Polls.vote(chat, h.row.msg, h.row.poll, Messenger.me(), option);
                phone.click();
            }
            return;
        }
        long loop = h.row.msg == null || h.row.deleted || media != null || !Relay.loops3() ? -1 : ChatText.loop(ChatSync.text(chat, h.row.msg));
        if (loop >= 0) { // a video of Tik-Tak sent into the chat
            unfocus();
            ((LoopsApp) Apps.LOOPS).showLoop(loop);
            phone.click();
            phone.openApp(Apps.LOOPS, null);
            return;
        }
        URI link = media == null && point == null ? linkAt(h, mx, my) : null;
        if (link != null) {
            unfocus();
            // Another player wrote it: the game's own question, with its warning about strangers' links.
            ConfirmLinkScreen.confirmLinkNow(Minecraft.getInstance().gui.screen(), link, false);
        } else if (media != null && media.kind().equals("photo")) {
            unfocus();
            viewed = media;
            zoom.reset();
            page = Page.PHOTO;
        } else if (media != null) {
            if (Voice.playing(media.id())) {
                Voice.stop();
            } else {
                byte[] data = Attachments.get(media.id());
                if (data != null) Voice.play(media.id(), data);
            }
        } else if (point != null && my >= h.top + CARD_H - 22) {
            if (Waypoint.leadsTo(point.dim, point.x, point.z)) Waypoint.clear();
            else Waypoint.set(point);
        } else {
            input.focus(false);
            return;
        }
        phone.click();
    }

    /** What can be done with a held message. */
    private void bubbleMenu(Row r) {
        Chat c = chat;
        if (c == null) return;
        ChatStore.Waiting waiting = r.waiting;
        if (waiting != null) {
            sheet = new Sheet(r.note)
                    .item(tr("uphone.msg.send_now"), () -> {
                        waiting.when = 0;
                        ChatStore.save();
                    })
                    .item(tr("uphone.msg.cancel_send"), 0xFFFF3B30, () -> {
                        ChatStore.get().queue.remove(waiting);
                        ChatStore.save();
                    });
            return;
        }
        Msg m = r.msg;
        if (m.id <= 0 || r.deleted) return;
        boolean mine = m.from.equalsIgnoreCase(Messenger.me());
        String text = ChatSync.text(c, m);
        Sheet s = new Sheet(summary(c, m)).faces(ChatSync.REACTIONS,
                ChatSync.reactions(c, m).get(Pocket.me().toLowerCase(Locale.ROOT)), face -> ChatSync.react(c, m, face));
        if (ChatSync.mayWrite(c) && !Messenger.blocked(c)) {
            s.item(tr("uphone.msg.reply"), () -> {
                replying = m;
                editing = null;
                editHead = "";
                emojiOpen = false;
                input.focus(true);
            });
        }
        if (m.media == null) s.item(tr("uphone.msg.copy"), () -> Minecraft.getInstance().keyboardHandler.setClipboard(ChatText.body(text)));
        if (mine && m.media == null && r.point == null && r.poll == null && ChatSync.mayWrite(c)) s.item(tr("uphone.msg.edit"), () -> startEdit(m, text));
        if (mine) {
            s.item(tr("uphone.msg.delete"), 0xFFFF3B30, () -> sheet = new Sheet(tr("uphone.msg.delete_sure"))
                    .item(tr("uphone.msg.delete"), 0xFFFF3B30, () -> ChatSync.delete(c, m)));
        }
        sheet = s;
    }

    /** The words cannot go now but will: no signal, or the relay is being reached for. They wait and go out by themselves. */
    private static boolean putBy() {
        Relay.Status status = Relay.status();
        return dev.vlads.uphone.net.Link.down() || status == Relay.Status.OFF || status == Relay.Status.CONNECTING;
    }

    private void sendInput() {
        String text = input.value().strip();
        if (text.isEmpty() || chat == null || !ChatSync.mayWrite(chat) || Messenger.blocked(chat)) return;
        if (editing != null) {
            String full = editHead + text;
            if (full.length() > ChatText.MAX_TEXT) full = full.substring(0, ChatText.MAX_TEXT);
            if (!full.equals(ChatSync.text(chat, editing))) ChatSync.edit(chat, editing, full);
            stopEdit();
            if (phone != null) phone.click();
            return;
        }
        String out = outgoing(text);
        if (putBy()) {
            // Put by, it would go out later under one's own name.
            if (!dev.vlads.uphone.net.Dark.mask().isEmpty() && chat.direct()) return;
            ChatSync.later(chat.id, "", out, 0);
            input.set("");
            chatScroll = 0;
        } else if (dev.vlads.uphone.net.Dark.write(chat, out)) {
            input.set("");
            chatScroll = 0;
        } else {
            return;
        }
        replying = null;
        if (phone != null) phone.click();
    }

    /** What goes out for the typed words: with the quote of the message that is being answered in front. */
    private String outgoing(String text) {
        return replying == null ? text : ChatText.reply(replying.from, quoted(chat, replying), text);
    }

    /** Holding the send button: sending later, or, in a group, a poll made of "question; option; option". */
    private void sendMenu() {
        Chat c = chat;
        String typed = input.value().strip();
        if (c == null || typed.isEmpty()) return;
        String poll = c.group() && replying == null ? ChatText.compose(typed) : null;
        Sheet s = new Sheet(c.group() ? tr("uphone.poll.hint") : tr("uphone.msg.send_title"))
                .item(tr("uphone.msg.send_later"), this::scheduleSheet);
        if (poll != null) {
            s.item(tr("uphone.poll.send"), Ui.BLUE, () -> {
                if (dev.vlads.uphone.net.Dark.write(c, poll)) {
                    input.set("");
                    chatScroll = 0;
                }
            });
        }
        sheet = s;
    }

    // ---- sending later ----

    /** The time of the game's day, in minutes: its clock starts at six in the morning. */
    private static int minutes(long clock) {
        return (int) (Math.floorMod(clock + 6000, 24_000L) * 60 / 1000);
    }

    private static String hm(int minutes) {
        return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60);
    }

    /** The next moment on the world's clock that shows that time. */
    private static long clockAt(long now, int minutes) {
        long at = now - Math.floorMod(now, 24_000L) + Math.floorMod(minutes * 1000L / 60 - 6000, 24_000L);
        return at <= now ? at + 24_000 : at;
    }

    private void scheduleSheet() {
        var level = Minecraft.getInstance().level;
        String typed = input.value().strip();
        Chat c = chat;
        if (level == null || c == null || typed.isEmpty()) return;
        String text = outgoing(typed);
        sendAt = (minutes(level.getOverworldClockTime()) / 10 * 10 + 10) % 1440;
        sheet = new Sheet(() -> {
            long now = level.getOverworldClockTime();
            long wait = Math.max(1, Math.round((clockAt(now, sendAt) - now) / 20.0 / 60));
            return tr("uphone.msg.schedule_title", hm(sendAt), wait);
        })
                .step(tr("uphone.msg.hour_more"), () -> sendAt = (sendAt + 60) % 1440)
                .step(tr("uphone.msg.minutes_more"), () -> sendAt = (sendAt + 10) % 1440)
                .step(tr("uphone.msg.minutes_less"), () -> sendAt = (sendAt + 1430) % 1440)
                // Morning, noon, evening, midnight, round again.
                .step(tr("uphone.msg.presets"), () -> sendAt = sendAt < 360 ? 360 : sendAt < 720 ? 720 : sendAt < 1080 ? 1080 : 0)
                .item(tr("uphone.msg.schedule_send"), Ui.BLUE, () -> {
                    ChatSync.later(c.id, "", text, clockAt(level.getOverworldClockTime(), sendAt));
                    replying = null;
                    input.set("");
                    chatScroll = 0;
                });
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
        if (page == Page.INFO && renamingGroup) {
            if (!enter) return groupName.key(event);
            String name = groupName.value().strip();
            if (!name.isEmpty() && chat != null) Messenger.rename(chat.id, name);
            unfocus();
            return true;
        }
        if (page == Page.SEARCH && search.focused()) {
            searchPages = 0;
            searchScroll = 0;
            return !enter && search.key(event);
        }
        if (page == Page.ADD && to.focused()) return !enter && to.key(event);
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
        if (page == Page.SEARCH) {
            searchPages = 0;
            searchScroll = 0;
            return search.chr(event);
        }
        if (page == Page.ADD) return to.chr(event);
        if (page == Page.INFO && renamingGroup) return groupName.chr(event);
        if (page == Page.NEW) {
            if (to.focused()) return to.chr(event);
            return groupName.chr(event);
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        onTap = onHold = null;
        if (sheet != null) return true;
        if (!split()) scrollPage(page, mx, my, amount);
        else if (mx < LIST_W) scrollPage(Page.LIST, mx, my, amount);
        else if (page != Page.LIST) Ui.column(Phone.W - PANE_X, () -> scrollPage(page, mx - PANE_X, my, amount));
        return true;
    }

    private void scrollPage(Page which, double mx, double my, double amount) {
        switch (which) {
            case PHOTO -> zoom.wheel(mx, my, amount);
            case LIST -> {
                float max = Math.max(0, (listed().size() + (headerRow() ? 1 : 0)) * ROW - (H - 12 - LIST_TOP));
                listScroll = Math.max(0, Math.min(max, listScroll - (float) amount * 24));
            }
            case CHAT -> chatScroll = Math.max(0, chatScroll + (float) amount * 24);
            case PICK -> {
                float max = pointTab ? Math.max(0, points().size() * RESULT - (H - 12 - PICK_Y)) : pickMax(pickable().size());
                pickScroll = Math.max(0, Math.min(max, pickScroll - (float) amount * 24));
            }
            case INFO -> infoScroll = Math.max(0, infoScroll - (float) amount * 24); // the page keeps it within bounds
            case SEARCH -> searchScroll = Math.max(0, searchScroll - (float) amount * 24);
            case ADD -> addScroll = Math.max(0, Math.min(Math.max(0, addable().size() * 36 - (H - 12 - Phone.STATUS - 56)),
                    addScroll - (float) amount * 24));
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
        return Phone.timeFormat();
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
