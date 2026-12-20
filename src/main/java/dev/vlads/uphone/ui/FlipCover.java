package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.MessagesApp;
import dev.vlads.uphone.apps.MusicApp;
import dev.vlads.uphone.net.CallMedia;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fStack;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The small screen on the lid of the shut clamshell: the clock, recent chats with ready answers, calls, music and the
 * sound switches, one page each, swiped sideways. A swipe up opens the phone.
 * <p>
 * Everything is laid out in the lid's own units: (0, 0) is the top left corner of the folded phone. The two lenses
 * sit in the top right corner of the glass, so whatever stands higher than {@link #LENSES} keeps to the left of them.
 */
final class FlipCover {
    private enum Page {CLOCK, CHATS, CALLS, MUSIC, SOUND}

    /** The glass: from this far in on every side of the lid. */
    private static final float EDGE = 14;
    private static final float LEFT = 20, LENSES = 106, NARROW = 146, BROAD = 192;
    private static final float[] ROWS = {44, 72, 108, 136, 164};
    private static final float ROW_H = 26;
    private static final float BANNER_Y = 108, BANNER_H = 40;
    private static final float CHIP_Y = 152, CHIP_W = 84, CHIP_H = 18;
    private static final float CALL_Y = 148, ANSWER_R = 20, R = 17;
    private static final String[] REPLIES = {"yes", "no", "ok", "soon"};
    private static final int WHITE = 0xFFFFFFFF, SOFT = 0xFFB0B4C4, PANEL = 0xFF1C1E26, HOVER = 0xFF2C2F3A;
    private static final int GREEN = 0xFF34C759, RED = 0xFFFF3B30, BLUE = 0xFF0A84FF;

    private final Phone phone;
    private Page page = Page.CLOCK;
    /** The chat open on the chats page, or null for the list. */
    private String chatId;
    /** The chat the cover is showing as read right now, so that it can take that back. */
    private String reading;
    private boolean wasRinging;
    /** -1..1: how far the page still has to slide in, in widths of the screen. */
    private final Anim slide = new Anim(0.22f, 0);
    private boolean pressed;
    private double startX, startY, dragX, dragY;

    FlipCover(Phone phone) {
        this.phone = phone;
    }

    /** Folded or taken out anew: back to the clock, or to the call that is ringing. */
    void reset() {
        show(Calls.ringing() ? Page.CALLS : Page.CLOCK);
        pressed = false;
    }

    /** Every tick, after the app's own: a ringing call comes to the front, and a chat on screen counts as read. */
    void tick() {
        boolean ringing = Calls.ringing();
        if (ringing && !wasRinging) show(Page.CALLS);
        wasRinging = ringing;

        Messenger.Chat chat = chat();
        String now = chat != null && phone.shut() && phone.onScreen() && !Battery.dead() ? chat.id : null;
        if (chat != null && now != null && !chat.historyLoaded) Messenger.loadHistory(chat);
        if (now != null) {
            Messenger.viewing = now;
            Messenger.markRead(chat);
        } else if (reading != null && reading.equals(Messenger.viewing)) {
            Messenger.viewing = null;
        }
        reading = now;
    }

    private static boolean ringing() {
        return Calls.state == Calls.State.INCOMING;
    }

    private void show(Page next) {
        page = next;
        chatId = null;
        slide.set(0);
    }

    private void openChat(String id) {
        page = Page.CHATS;
        chatId = id;
        slide.set(1);
        slide.go(0);
    }

    private Messenger.Chat chat() {
        if (page != Page.CHATS || chatId == null) return null;
        Messenger.Chat c = Messenger.chat(chatId);
        if (c != null && Messenger.blocked(c)) {
            chatId = null;
            return null;
        }
        return c;
    }

    private static List<Messenger.Chat> chats() {
        return Messenger.chats().stream().filter(c -> !Messenger.blocked(c)).limit(ROWS.length).toList();
    }

    /** Who can be called right now: the latest chats first, then contacts, then anyone else online. */
    private static List<String> people() {
        Map<String, String> out = new LinkedHashMap<>();
        for (Messenger.Chat c : Messenger.chats()) if (c.direct()) add(out, c.title());
        for (PhoneConfig.Contact c : PhoneConfig.get().contacts) add(out, c.nick);
        for (String nick : Messenger.onlineNames()) add(out, nick);
        return out.values().stream().limit(ROWS.length).toList();
    }

    private static void add(Map<String, String> out, String nick) {
        if (Messenger.online(nick) && !Messenger.blocked(nick) && !nick.equalsIgnoreCase(Messenger.me())) {
            out.putIfAbsent(nick.toLowerCase(Locale.ROOT), nick);
        }
    }

    private float width() {
        return phone.model().bodyW();
    }

    private float height() {
        return phone.model().bodyH() / 2f;
    }

    /** From display units to the lid's. */
    private double lidX(double mx) {
        return mx + phone.model().side;
    }

    private double lidY(double my) {
        return my + phone.model().top - height();
    }

    /** The right edge of what stands at that height: the lenses take the top right corner. */
    private static float right(float y) {
        return y < LENSES ? NARROW : BROAD;
    }

    /** The folded phone and the side button sticking out of it, in the lid's units. */
    boolean contains(double x, double y) {
        return x >= 0 && x < width() + (onButtonHeight(y) ? 6 : 0) && y >= 0 && y < height();
    }

    private static boolean onButtonHeight(double y) {
        return y >= PhoneModel.LID_BUTTON_Y - 4 && y < PhoneModel.LID_BUTTON_Y + PhoneModel.LID_BUTTON_H + 4;
    }

    // ---- drawing ----

    /** What the glass shows. The mouse is in display units; negative when it is not to light anything up. */
    void draw(GuiGraphicsExtractor g, double mouseX, double mouseY) {
        double mx = lidX(mouseX), my = lidY(mouseY);
        float w = width(), h = height();
        Draw.clip(g, (int) EDGE, (int) EDGE, (int) (w - EDGE), (int) (h - EDGE));
        if (Battery.dead()) {
            Battery.drawEmpty(g, EDGE, EDGE, w - 2 * EDGE, h - 2 * EDGE);
            g.disableScissor();
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(slide.value() * (w - 2 * EDGE), 0);
        switch (page) {
            case CLOCK -> drawClock(g);
            case CHATS -> {
                Messenger.Chat chat = chat();
                if (chat == null) drawChats(g, mx, my);
                else drawChat(g, chat, mx, my);
            }
            case CALLS -> {
                if (Calls.busy()) drawCall(g);
                else drawPeople(g, mx, my);
            }
            case MUSIC -> drawMusic(g, mx, my);
            case SOUND -> drawSound(g);
        }
        pose.popMatrix();
        if (chatId == null || page != Page.CHATS) {
            Page[] pages = Page.values();
            for (int i = 0; i < pages.length; i++) {
                Draw.circle(g, w / 2 + (i - (pages.length - 1) / 2f) * 9, h - 23, 2.5f, pages[i] == page ? WHITE : 0x55FFFFFF);
            }
        }
        if (bannerShown()) {
            pose.pushMatrix();
            pose.translate(0, BANNER_Y - 4);
            Banner.draw(g, LEFT, 4, BROAD - LEFT);
            pose.popMatrix();
        }
        g.disableScissor();
    }

    /** Not over the chat it is about, nor over the buttons of a ringing call. */
    private boolean bannerShown() {
        if (!Banner.active() || page == Page.CALLS && ringing()) return false;
        String id = Banner.chatId();
        if (id != null) return page != Page.CHATS || !id.equals(chatId);
        App from = Banner.app();
        return page != Page.CALLS || from != Apps.PHONE;
    }

    private void drawClock(GuiGraphicsExtractor g) {
        if (PhoneConfig.get().silent) Phone.bellOff(g, LEFT + 6, 28, WHITE);
        Draw.right(g, Battery.percent() + "%", NARROW - 36, 24, SOFT);
        Battery.icon(g, NARROW - 32, 23, WHITE);
        Draw.centered(g, Phone.clock(), 84, 40, 4, WHITE);
        int unread = Messenger.unreadTotal();
        String first, below;
        if (Calls.busy()) {
            first = caller();
            below = callStatus();
        } else {
            first = DateTimeFormatter.ofPattern("EEE, d MMMM", Phone.locale()).format(LocalDateTime.now());
            below = unread > 0 ? I18n.get("uphone.lock.unread", unread) : "";
        }
        float room = NARROW - LEFT - 4;
        Draw.text(g, Draw.fit(first, room), 26, 92, 0xFFE0E0E8);
        Draw.text(g, Draw.fit(below, room), 26, 108, Calls.busy() ? GREEN : SOFT);
        String hint = I18n.get("uphone.lock.swipe");
        Draw.centered(g, hint, width() / 2, 178, Draw.shrink(hint, 1, width() - 2 * LEFT - 8), SOFT);
    }

    private static void title(GuiGraphicsExtractor g, String s) {
        Draw.text(g, Draw.fit(s, NARROW - LEFT - 4), LEFT + 4, 28, WHITE);
    }

    private void note(GuiGraphicsExtractor g, String s) {
        Draw.centered(g, s, width() / 2, 130, Draw.shrink(s, 1, width() - 2 * LEFT - 8), SOFT);
    }

    private static void row(GuiGraphicsExtractor g, float y, double mx, double my) {
        float w = right(y) - LEFT;
        Draw.roundRect(g, LEFT, y, w, ROW_H, 8, Draw.inside(mx, my, LEFT, y, w, ROW_H) ? HOVER : PANEL);
    }

    private void drawChats(GuiGraphicsExtractor g, double mx, double my) {
        title(g, Apps.MESSAGES.title());
        List<Messenger.Chat> list = chats();
        if (list.isEmpty()) note(g, I18n.get("uphone.msg.empty"));
        for (int i = 0; i < list.size(); i++) {
            Messenger.Chat c = list.get(i);
            float y = ROWS[i], end = right(y);
            row(g, y, mx, my);
            float room = end - LEFT - 12 - (c.unread > 0 ? 22 : 0);
            Draw.text(g, Draw.fit(c.shown(), room), LEFT + 6, y + 4, WHITE);
            Messenger.Msg last = c.last;
            if (last != null) {
                String preview = Messenger.blocked(last.from) ? I18n.get("uphone.msg.blocked_preview")
                        : (c.group() && !last.from.equalsIgnoreCase(Messenger.me()) ? PhoneConfig.nameOf(last.from) + ": " : "") + summary(last);
                Emoji.draw(g, Emoji.fit(preview, room), LEFT + 6, y + 15, SOFT);
            }
            if (c.unread > 0) MessagesApp.badge(g, end - 5, y + ROW_H / 2, c.unread);
        }
    }

    /** A message in one line: its text, or what kind of attachment it is. */
    private static String summary(Messenger.Msg m) {
        return m.media == null ? m.text : I18n.get("uphone.msg." + m.media.kind());
    }

    /** The last messages, newest at the bottom, and the ready answers under them. */
    private void drawChat(GuiGraphicsExtractor g, Messenger.Chat chat, double mx, double my) {
        title(g, "< " + chat.shown());
        List<Messenger.Msg> msgs = chat.msgs.isEmpty() && chat.last != null ? List.of(chat.last) : chat.msgs;
        if (msgs.isEmpty()) note(g, I18n.get(chat.historyLoaded ? "uphone.msg.no_messages" : "uphone.msg.loading"));
        float y = CHIP_Y - 4;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Messenger.Msg m = msgs.get(i);
            boolean mine = m.from.equalsIgnoreCase(Messenger.me());
            if (!mine && Messenger.blocked(m.from)) continue;
            // Narrow enough to stand beside the lenses; a long one is cut after about three lines.
            List<FormattedCharSequence> lines = Draw.font().split(Emoji.styled(Emoji.fit(summary(m), 300)), 112);
            if (lines.size() > 3) lines = lines.subList(0, 3);
            float w = 0;
            for (FormattedCharSequence line : lines) w = Math.max(w, Draw.font().width(line));
            w += 10;
            float h = lines.size() * 10 + 6;
            boolean named = chat.group() && !mine;
            y -= h;
            if (y - (named ? 10 : 0) < 40) break;
            float x = mine ? right(y) - w : LEFT;
            Draw.roundRect(g, x, y, w, h, 7, mine ? BLUE : HOVER);
            for (int l = 0; l < lines.size(); l++) {
                g.text(Draw.font(), lines.get(l), Math.round(x + 5), Math.round(y + 4 + l * 10), WHITE, false);
            }
            if (named) {
                y -= 10;
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(m.from), 112), LEFT + 3, y + 1, SOFT);
            }
            y -= 4;
        }
        boolean online = Relay.status() == Relay.Status.ONLINE;
        for (int i = 0; i < REPLIES.length; i++) {
            float cx = chipX(i), cy = chipY(i);
            boolean hover = online && Draw.inside(mx, my, cx, cy, CHIP_W, CHIP_H);
            Draw.roundRect(g, cx, cy, CHIP_W, CHIP_H, CHIP_H / 2, hover ? HOVER : PANEL);
            Draw.centered(g, Draw.fit(reply(i), CHIP_W - 8), cx + CHIP_W / 2, cy + 5, online ? 0xFF6CB4FF : 0xFF666A78);
        }
    }

    private static String reply(int i) {
        return I18n.get("uphone.cover.reply." + REPLIES[i]);
    }

    private static float chipX(int i) {
        return LEFT + i % 2 * (CHIP_W + 4);
    }

    private static float chipY(int i) {
        return CHIP_Y + i / 2 * (CHIP_H + 3);
    }

    private void drawPeople(GuiGraphicsExtractor g, double mx, double my) {
        title(g, Apps.PHONE.title());
        if (System.currentTimeMillis() - Calls.noticeAt < 5000 && !Calls.notice.isEmpty()) {
            Draw.text(g, Draw.fit(Calls.notice, NARROW - LEFT - 4), LEFT + 4, 36, RED);
        }
        List<String> list = people();
        if (list.isEmpty()) {
            note(g, I18n.get(Relay.status() == Relay.Status.ONLINE ? "uphone.call.empty" : "uphone.settings.offline"));
        }
        for (int i = 0; i < list.size(); i++) {
            float y = ROWS[i], end = right(y);
            row(g, y, mx, my);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(list.get(i)), end - LEFT - 34), LEFT + 6, y + 9, WHITE);
            Draw.circle(g, end - 13, y + ROW_H / 2, 9, GREEN);
            handset(g, end - 13, y + ROW_H / 2 + 1, 0.65f);
        }
    }

    private static String caller() {
        return Calls.room.isEmpty() ? PhoneConfig.nameOf(Calls.peer) : Calls.peer;
    }

    private static String callStatus() {
        return switch (Calls.state) {
            case OUTGOING -> I18n.get("uphone.call.calling") + ".".repeat(1 + (int) (System.currentTimeMillis() / 400 % 3));
            case INCOMING -> I18n.get(!Calls.room.isEmpty() ? "uphone.call.group"
                    : Calls.video ? "uphone.call.incoming_video" : "uphone.call.incoming");
            default -> {
                long s = (System.currentTimeMillis() - Calls.since) / 1000;
                yield String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
            }
        };
    }

    private void drawCall(GuiGraphicsExtractor g) {
        float room = NARROW - LEFT - 4;
        String name = caller(), status = callStatus();
        Draw.text(g, Draw.fit(name, room / Draw.shrink(name, 2, room)), LEFT + 4, 34, Draw.shrink(name, 2, room), WHITE);
        Draw.text(g, status, LEFT + 4, 58, Draw.shrink(status, 1, room), SOFT);
        if (Calls.state == Calls.State.ACTIVE && CallMedia.microphoneMissing()) {
            Draw.text(g, Draw.fit(I18n.get("uphone.call.no_mic"), room), LEFT + 4, 72, 0xFFFFB340);
        }
        float cx = width() / 2;
        if (ringing()) {
            Draw.circle(g, cx - 44, CALL_Y, ANSWER_R, RED);
            Draw.centered(g, "✕", cx - 44, CALL_Y - 8, 2, WHITE);
            Draw.circle(g, cx + 44, CALL_Y, ANSWER_R, GREEN);
            handset(g, cx + 44, CALL_Y + 2, 1.2f);
            label(g, "uphone.call.decline", cx - 44, 78);
            label(g, "uphone.call.accept", cx + 44, 78);
            return;
        }
        if (Calls.state == Calls.State.ACTIVE && !Calls.video) {
            toggle(g, cx - 52, CallMedia.micMuted, true);
            toggle(g, cx + 52, CallMedia.speakerMuted, false);
            label(g, "uphone.call.mic", cx - 52, 50);
            label(g, "uphone.call.speaker", cx + 52, 50);
        } else if (Calls.state == Calls.State.ACTIVE) { // the picture is only on the big screen
            String hint = I18n.get("uphone.lock.swipe");
            Draw.centered(g, hint, cx, 108, Draw.shrink(hint, 1, width() - 2 * LEFT - 8), SOFT);
        }
        Draw.circle(g, cx, CALL_Y, R, RED);
        Draw.centered(g, "✕", cx, CALL_Y - 6, 1.5f, WHITE);
        label(g, "uphone.call.end", cx, 50);
    }

    private static void label(GuiGraphicsExtractor g, String key, float cx, float room) {
        Draw.centered(g, Draw.fit(I18n.get(key), room), cx, CALL_Y + 24, SOFT);
    }

    /** The microphone or the speaker: lit white while it is off. */
    private static void toggle(GuiGraphicsExtractor g, float cx, boolean off, boolean mic) {
        Draw.circle(g, cx, CALL_Y, R, off ? WHITE : HOVER);
        int ink = off ? PANEL : WHITE;
        if (mic) {
            Draw.roundRect(g, cx - 2.5f, CALL_Y - 8, 5, 10, 2.5f, ink);
            Draw.rect(g, cx - 5, CALL_Y + 3, 10, 1.4f, ink);
            Draw.rect(g, cx - 0.7f, CALL_Y + 3, 1.4f, 5, ink);
        } else {
            Draw.rect(g, cx - 7, CALL_Y - 3, 4, 6, ink);
            for (int i = 0; i < 5; i++) Draw.rect(g, cx - 3 + i, CALL_Y - 3 - i, 1.1f, 6 + 2 * i, ink);
            Draw.rect(g, cx + 5, CALL_Y - 5, 1.4f, 10, ink);
        }
        if (off) for (int i = 0; i < 16; i++) Draw.rect(g, cx + i - 8, CALL_Y + i - 8, 1.8f, 1.8f, RED);
    }

    private static void handset(GuiGraphicsExtractor g, float cx, float cy, float k) {
        Draw.roundRect(g, cx - 8 * k, cy - 2 * k, 16 * k, 6 * k, 3 * k, WHITE);
        Draw.roundRect(g, cx - 8 * k, cy - 6 * k, 5 * k, 8 * k, 2 * k, WHITE);
        Draw.roundRect(g, cx + 3 * k, cy - 6 * k, 5 * k, 8 * k, 2 * k, WHITE);
    }

    private void drawMusic(GuiGraphicsExtractor g, double mx, double my) {
        title(g, Apps.MUSIC.title());
        String name = ((MusicApp) Apps.MUSIC).nowPlaying();
        Draw.centered(g, Draw.fit(name == null ? "—" : name, width() - 2 * LEFT - 8), width() / 2, 112, name == null ? SOFT : WHITE);
        for (int i = -1; i <= 1; i++) {
            float cx = width() / 2 + i * 52, r = i == 0 ? ANSWER_R : R;
            Draw.circle(g, cx, CALL_Y, r, Math.hypot(mx - cx, my - CALL_Y) <= r ? HOVER : PANEL);
            if (i == 0 && name != null && !((MusicApp) Apps.MUSIC).paused()) { // stop
                Draw.rect(g, cx - 5, CALL_Y - 5, 10, 10, WHITE);
            } else if (i == 0) { // play, or go on after a pause
                for (int k = 0; k < 10; k++) Draw.rect(g, cx - 4 + k, CALL_Y - 7 + k * 0.65f, 1.2f, 14 - k * 1.3f, WHITE);
            } else { // to the previous or the next: two small arrows
                for (int k = 0; k < 6; k++) {
                    float h = 10 - k * 1.7f;
                    Draw.rect(g, cx + i * (k - 6), CALL_Y - h / 2, 1.2f, h, WHITE);
                    Draw.rect(g, cx + i * k, CALL_Y - h / 2, 1.2f, h, WHITE);
                }
            }
        }
    }

    private void tapMusic(double x, double y) {
        MusicApp music = (MusicApp) Apps.MUSIC;
        double cx = width() / 2;
        if (Math.hypot(x - cx, y - CALL_Y) <= ANSWER_R + 3) music.playPause();
        else if (Math.hypot(x - (cx - 52), y - CALL_Y) <= R + 3) music.skip(-1);
        else if (Math.hypot(x - (cx + 52), y - CALL_Y) <= R + 3) music.skip(1);
        else return;
        phone.click();
    }

    private void drawSound(GuiGraphicsExtractor g) {
        title(g, I18n.get("uphone.settings.sound"));
        PhoneConfig cfg = PhoneConfig.get();
        soundRow(g, ROWS[2], "uphone.settings.silent", cfg.silent);
        soundRow(g, ROWS[3], "uphone.settings.sounds", cfg.sounds);
    }

    private static void soundRow(GuiGraphicsExtractor g, float y, String key, boolean on) {
        Draw.roundRect(g, LEFT, y, BROAD - LEFT, ROW_H, 8, PANEL);
        Draw.text(g, Draw.fit(I18n.get(key), BROAD - LEFT - 48), LEFT + 6, y + 9, WHITE);
        Draw.roundRect(g, BROAD - 38, y + 4, 32, 18, 9, on ? GREEN : 0xFF565A66);
        Draw.circle(g, on ? BROAD - 15 : BROAD - 29, y + 13, 7.5f, WHITE);
    }

    // ---- input, in display units (from Phone) ----

    void press(double mx, double my) {
        startX = dragX = lidX(mx);
        startY = dragY = lidY(my);
        pressed = false;
        if (startX >= width() - 8 && onButtonHeight(startY)) {
            phone.toggleLock();
            return;
        }
        pressed = true;
    }

    void drag(double mx, double my) {
        dragX = lidX(mx);
        dragY = lidY(my);
    }

    void cancel() {
        pressed = false;
    }

    /** True when the press was the cover's, so the phone has nothing more to do with it. */
    boolean release() {
        if (!pressed) return false;
        pressed = false;
        if (!phone.shut() || Battery.dead()) return true; // opened or run out meanwhile
        double up = startY - dragY, side = dragX - startX;
        if (up > 30 && up > Math.abs(side)) {
            phone.unlock();
        } else if (Math.abs(side) > 30 && Math.abs(side) > Math.abs(up)) {
            swipe(side < 0 ? 1 : -1);
        } else if (Math.abs(side) < 6 && Math.abs(up) < 6) {
            tap(startX, startY);
        }
        return true;
    }

    void scroll(double amount) {
        if (amount != 0 && chat() == null) swipe(amount > 0 ? -1 : 1);
    }

    /** 1: on to the next page, -1: back; in a chat, back leads to the list. */
    private void swipe(int by) {
        if (chat() != null) {
            if (by > 0) return;
            chatId = null;
        } else {
            int next = Math.max(0, Math.min(Page.values().length - 1, page.ordinal() + by));
            if (next == page.ordinal()) return;
            show(Page.values()[next]);
        }
        slide.set(by);
        slide.go(0);
        phone.click();
    }

    private void tap(double x, double y) {
        if (bannerShown() && Draw.inside(x, y, LEFT, BANNER_Y, BROAD - LEFT, BANNER_H)) {
            String id = Banner.chatId();
            App from = Banner.app();
            Banner.dismiss();
            if (id != null) openChat(id);
            else if (from == Apps.PHONE) show(Page.CALLS);
            phone.click();
            return;
        }
        switch (page) {
            case CLOCK -> {
                if (!Draw.inside(x, y, LEFT, 88, NARROW - LEFT, 32)) return;
                if (Calls.busy()) show(Page.CALLS);
                else if (Messenger.unreadTotal() > 0) show(Page.CHATS);
                else return;
                phone.click();
            }
            case CHATS -> {
                Messenger.Chat chat = chat();
                if (chat == null) tapChats(x, y);
                else tapChat(chat, x, y);
            }
            case CALLS -> {
                if (Calls.busy()) tapCall(x, y);
                else tapPeople(x, y);
            }
            case MUSIC -> tapMusic(x, y);
            case SOUND -> tapSound(x, y);
        }
    }

    /** The row under the tap, or -1. */
    private static int rowAt(double x, double y, int rows) {
        for (int i = 0; i < rows; i++) {
            if (Draw.inside(x, y, LEFT, ROWS[i], right(ROWS[i]) - LEFT, ROW_H)) return i;
        }
        return -1;
    }

    private void tapChats(double x, double y) {
        List<Messenger.Chat> list = chats();
        int i = rowAt(x, y, list.size());
        if (i < 0) return;
        openChat(list.get(i).id);
        phone.click();
    }

    private void tapChat(Messenger.Chat chat, double x, double y) {
        if (y < 40 && x < NARROW) {
            swipe(-1);
            return;
        }
        for (int i = 0; i < REPLIES.length; i++) {
            if (!Draw.inside(x, y, chipX(i), chipY(i), CHIP_W, CHIP_H)) continue;
            if (Messenger.send(chat, reply(i))) phone.click();
            return;
        }
    }

    private void tapPeople(double x, double y) {
        List<String> list = people();
        int i = rowAt(x, y, list.size());
        if (i < 0) return;
        Calls.start(list.get(i), false); // a voice call works with the phone shut
        phone.click();
    }

    private void tapCall(double x, double y) {
        double cx = width() / 2;
        if (ringing()) {
            if (Math.hypot(x - (cx - 44), y - CALL_Y) <= ANSWER_R + 3) {
                Calls.decline();
            } else if (Math.hypot(x - (cx + 44), y - CALL_Y) <= ANSWER_R + 3) {
                Calls.accept();
                if (Calls.video) { // the picture needs the big screen
                    phone.unlock();
                    phone.openApp(Apps.PHONE, null);
                }
            } else {
                return;
            }
        } else {
            boolean voice = Calls.state == Calls.State.ACTIVE && !Calls.video;
            if (Math.hypot(x - cx, y - CALL_Y) <= R + 3) Calls.end();
            else if (voice && Math.hypot(x - (cx - 52), y - CALL_Y) <= R + 3) CallMedia.micMuted = !CallMedia.micMuted;
            else if (voice && Math.hypot(x - (cx + 52), y - CALL_Y) <= R + 3) CallMedia.speakerMuted = !CallMedia.speakerMuted;
            else return;
        }
        phone.click();
    }

    private void tapSound(double x, double y) {
        PhoneConfig cfg = PhoneConfig.get();
        if (Draw.inside(x, y, LEFT, ROWS[2], BROAD - LEFT, ROW_H)) cfg.silent = !cfg.silent;
        else if (Draw.inside(x, y, LEFT, ROWS[3], BROAD - LEFT, ROW_H)) cfg.sounds = !cfg.sounds;
        else return;
        cfg.save();
        phone.click();
    }
}
