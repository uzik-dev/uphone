package dev.vlads.uphone.apps;

import dev.vlads.uphone.net.CallMedia;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Loud;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.SvcCall;
import dev.vlads.uphone.net.Numbers;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Style;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Selfie;
import dev.vlads.uphone.video.LiveTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;
import java.util.Locale;

/**
 * Phone: a list of the contacts with the phone online (each can be written to, called or called with the camera on), and the
 * call itself. A voice call can turn into a video one with the camera button.
 * The Phone list starts with the group chats, whose calls take everyone who joins. It also has a keypad: the relay
 * says whose number was typed, and that player is called as usual or saved in Contacts.
 * A video call shows what the other player's game shows, live, with your own picture in a small window. Until the
 * first picture arrives (or while their phone is in the pocket) their face is shown instead. On the open Duo the
 * two pictures take a half each, and the lists stand in two columns.
 */
public class CallApp extends App {
    private static final float LIST_Y = 76, ROW = 38;
    private static final int GREEN = 0xFF34C759, RED = 0xFFFF3B30, SOFT = 0xFFB5BDD6;
    /** How a face fills a video box: model scale per box width, and the shift of the model (blocks). */
    public static float frameScale = 1.7f, frameY = 0.63f;
    private static final float SELF_W = 58, SELF_H = 82, SELF_Y = 34;
    private static final float BUTTON_Y = Phone.H - 52, R = 20, VR = 17;
    /** A picture older than this is stale: the other side put the phone away. */
    private static final long PICTURE_MS = 4000;
    private static final float KEY_Y = 150, KEY_STEP = 52, KEY_GAP = 54, KEY_R = 22, DIAL_Y = 364, SAVE_Y = 398;
    private static final String[] KEYS = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "<"};

    private float scroll;
    private boolean swapped;
    /** When the background was last switched: its name shows for a moment. */
    private long backgroundAt;
    private RemotePlayer fake;
    private String fakeFor = "";
    /** The keypad is on screen, and what has been typed on it. */
    private boolean dialing;
    private String digits = "";
    /** The number the relay was last asked about, and when a key was last pressed. */
    private String asked = "";
    private long typedAt;
    private static final long PAUSE_MS = 600;

    public CallApp() {
        super("phone");
    }

    @Override
    public boolean dark() {
        return Calls.busy();
    }

    @Override
    public int background() {
        return Calls.busy() ? 0xFF14192B : 0xFFFFFFFF;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        scroll = 0;
        swapped = false;
        dialing = false;
        menuNick = null;
        digits = asked = "";
    }

    @Override
    public void hidden() {
        menuNick = null;
        Selfie.release(this);
    }

    @Override
    public void backgroundTick() {
        CallExtras.tick();
    }

    /** Saved contacts only, on the author's phone too: a call list does not show who else has the mod. */
    private List<String> people() {
        var cfg = PhoneConfig.get();
        return Messenger.onlineNames().stream()
                .filter(n -> cfg.contact(n) != null && !n.equalsIgnoreCase(Messenger.me()) && !Messenger.blocked(n)).toList();
    }

    /** The groups that can be called, by voice only. */
    private List<Messenger.Chat> groups() {
        return Messenger.chats().stream().filter(c -> c.group() && !Messenger.blocked(c)).toList();
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (Calls.busy()) renderCall(g, mx, my);
        else if (dialing) renderDial(g, mx, my);
        else renderList(g, mx, my);
    }

    /** Whose number is typed: null while unknown, empty when nobody has it. */
    private String dialled() {
        return digits.isEmpty() ? null : Numbers.owner(digits);
    }

    private static boolean isMe(String nick) {
        return nick.equalsIgnoreCase(Messenger.me());
    }

    private void renderDial(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.centered(g, tr("uphone.dial.title"), w / 2f, Phone.STATUS + 24, Ui.SECONDARY);
        // A number of the usual length is asked about at once, any other after a pause in typing.
        if (!digits.isEmpty() && !digits.equals(asked)
                && (digits.length() == Numbers.DIGITS || System.currentTimeMillis() - typedAt > PAUSE_MS) && Numbers.lookup(digits)) {
            asked = digits;
        }
        // 1234-5678, the places not typed yet as dots.
        String typed = Numbers.format(digits + "·".repeat(Math.max(0, Numbers.DIGITS - digits.length())));
        Draw.centered(g, typed, w / 2f, 70, Draw.shrink(typed, 3, w - 16), Ui.LABEL);
        String nick = dialled();
        String line = "";
        int color = Ui.SECONDARY;
        if (Relay.status() != Relay.Status.ONLINE || !Numbers.available()) {
            line = tr("uphone.settings.offline");
            color = 0xFFFF9500;
        } else if (nick != null || !digits.isEmpty() && digits.equals(asked)) {
            if (nick == null) line = tr("uphone.dial.searching");
            else if (nick.isEmpty()) line = tr("uphone.dial.nobody");
            else if (isMe(nick)) line = tr("uphone.dial.own");
            else {
                line = PhoneConfig.nameOf(nick);
                color = Ui.LABEL;
            }
        }
        Draw.centered(g, Draw.fit(line, w - 16), w / 2f, 106, color);
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i].isEmpty()) continue;
            float cx = keyX(i), cy = keyY(i);
            Draw.circle(g, cx, cy, KEY_R, hit(mx, my, cx, cy, KEY_R) ? 0xFFD1D1D6 : Ui.GROUP_BG);
            Draw.centered(g, KEYS[i], cx, cy - 8, 2, Ui.LABEL);
        }
        boolean known = nick != null && !nick.isEmpty() && !isMe(nick);
        Draw.circle(g, w / 2f, DIAL_Y, KEY_R, known ? GREEN : 0xFFC7C7CC);
        glyph(g, w / 2f, DIAL_Y, false, 1);
        if (known) {
            Draw.centered(g, tr(PhoneConfig.get().contact(nick) == null ? "uphone.dial.add" : "uphone.dial.open"), w / 2f, SAVE_Y, Ui.BLUE);
        }
    }

    private static float keyX(int i) {
        return Phone.W / 2f + (i % 3 - 1) * KEY_GAP;
    }

    private static float keyY(int i) {
        return KEY_Y + i / 3 * KEY_STEP;
    }

    private boolean clickDial(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            dialing = false;
            phone.click();
            return true;
        }
        for (int i = 0; i < KEYS.length; i++) {
            if (KEYS[i].isEmpty() || !hit(mx, my, keyX(i), keyY(i), KEY_R)) continue;
            if (KEYS[i].equals("<")) {
                if (!digits.isEmpty()) digits = digits.substring(0, digits.length() - 1);
            } else if (digits.length() < Numbers.MAX_DIGITS) {
                digits += KEYS[i];
            }
            typedAt = System.currentTimeMillis();
            phone.click();
            return true;
        }
        String nick = dialled();
        if (nick == null || nick.isEmpty() || isMe(nick)) {
            // No answer came (the line dropped): the green button asks again.
            if (digits.isEmpty() || nick != null || !hit(mx, my, Phone.W / 2f, DIAL_Y, KEY_R)) return false;
            if (Numbers.lookup(digits)) asked = digits;
        } else if (hit(mx, my, Phone.W / 2f, DIAL_Y, KEY_R)) {
            if (Relay.status() != Relay.Status.ONLINE || Messenger.blocked(nick)) return false;
            // An ordinary call: the list shows what became of it, "unavailable" included.
            dialing = false;
            Calls.start(nick, false);
        } else if (my >= SAVE_Y - 6 && my < SAVE_Y + 16) {
            PhoneConfig.Contact c = PhoneConfig.get().contact(nick);
            if (c == null) {
                c = new PhoneConfig.Contact();
                c.nick = nick;
                PhoneConfig.get().contacts.add(c);
                PhoneConfig.get().save();
            }
            ContactsApp.openCard(phone, c);
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (!Style.android()) { // the keypad: nine dots
            Draw.circle(g, w - 22, Phone.STATUS + 12, 10, Ui.GROUP_BG);
            for (int i = 0; i < 9; i++) Draw.circle(g, w - 26 + i % 3 * 4, Phone.STATUS + 8 + i / 3 * 4, 1.4f, Ui.BLUE);
        }
        List<String> list = people();
        List<Messenger.Chat> groups = groups();
        boolean fresh = System.currentTimeMillis() - Calls.noticeAt < 5000 && !Calls.notice.isEmpty();
        Draw.text(g, fresh ? Calls.notice : tr("uphone.call.online", list.size()), 16, LIST_Y - 12, fresh ? RED : Ui.SECONDARY);
        int cols = cols();
        float cw = w / (float) cols; // of one column
        scroll = Math.min(scroll, maxScroll()); // the list is shorter in two columns
        Draw.clip(g, 0, (int) LIST_Y, w, Phone.H - 14);
        for (int i = 0; i < groups.size() + list.size(); i++) {
            float x = i % cols * cw, y = LIST_Y + i / cols * ROW - scroll;
            if (y < LIST_Y - ROW || y > Phone.H) continue;
            int bg = Draw.inside(mx, my, x, y, cw, ROW) && my >= LIST_Y ? Ui.TINT : 0xFFFFFFFF;
            if (bg != 0xFFFFFFFF) Draw.rect(g, x, y, cw, ROW, bg);
            if (i < groups.size()) {
                Messenger.Chat c = groups.get(i);
                int in = Calls.inRoom(c.id).size();
                Avatar.group(g, c.id, x + 16, y + 5, 28, 0xFFFFFFFF);
                Draw.text(g, Draw.fit(c.shown(), cw - 100), x + 54, y + (in > 0 ? 9 : 15), Ui.LABEL);
                if (in > 0) Draw.text(g, tr("uphone.call.ongoing", in), x + 54, y + 21, GREEN);
            } else {
                String nick = list.get(i - groups.size());
                Avatar.player(g, nick, x + 16, y + 5, 28, bg);
                Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), cw - 132), x + 54, y + 15, Ui.LABEL);
                // The camera button: a call with the picture from the start.
                Draw.circle(g, x + cw - 20, y + ROW / 2f, 11, GREEN);
                glyph(g, x + cw - 20, y + ROW / 2f, true, 0.55f);
            }
            float vx = i < groups.size() ? x + cw - 28 : x + cw - 50, vr = i < groups.size() ? 12 : 11;
            Draw.circle(g, vx, y + ROW / 2f, vr, GREEN);
            glyph(g, vx, y + ROW / 2f, false, 0.55f);
            Draw.rect(g, x + 54, y + ROW - 0.5f, cw - 54, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
        renderMenu(g, mx, my);
        if (Style.android()) { // the keypad button floats over the list
            int ink = Style.fabBase(g, Style.fabX(), Style.fabY());
            for (int i = 0; i < 9; i++) Draw.circle(g, Style.fabX() - 6 + i % 3 * 6, Style.fabY() - 6 + i / 3 * 6, 2, ink);
        }
        if (list.isEmpty() && groups.isEmpty()) Draw.centered(g, tr("uphone.call.empty"), w / 2f, 200, Ui.SECONDARY);
    }

    /** Where the buttons of a connected voice call stand: mic, camera and speaker (a group call has no camera). */
    private static float activeX(int i, boolean group) {
        float[] at = group ? new float[]{0.3f, 0.7f} : new float[]{0.2f, 0.5f, 0.8f};
        return Phone.W * at[i];
    }

    // ---- the menu of a person on the list (right button) ----

    private String menuNick;
    private float menuX, menuY;
    private static final float MENU_W = 124, MENU_ROW = 24;

    private void renderMenu(GuiGraphicsExtractor g, double mx, double my) {
        if (menuNick == null) return;
        String[] items = {tr("uphone.call.menu.write"), tr("uphone.call.menu.call"), tr("uphone.call.menu.video")};
        Draw.roundRect(g, menuX - 1, menuY - 1, MENU_W + 2, items.length * MENU_ROW + 2, 10, 0x30000000);
        Draw.roundRect(g, menuX, menuY, MENU_W, items.length * MENU_ROW, 9, 0xFFFFFFFF);
        for (int i = 0; i < items.length; i++) {
            float y = menuY + i * MENU_ROW;
            if (Draw.inside(mx, my, menuX, y, MENU_W, MENU_ROW)) Draw.roundRect(g, menuX + 3, y + 1, MENU_W - 6, MENU_ROW - 2, 7, Ui.TINT);
            Draw.text(g, Draw.fit(items[i], MENU_W - 20), menuX + 10, y + 8, Ui.LABEL);
        }
    }

    private boolean clickMenu(double mx, double my) {
        String nick = menuNick;
        int i = Draw.inside(mx, my, menuX, menuY, MENU_W, 3 * MENU_ROW) ? (int) ((my - menuY) / MENU_ROW) : -1;
        menuNick = null;
        if (i < 0) return true; // a tap beside it only closes it
        if (i == 0) {
            Messenger.openDm(nick);
            phone.openApp(Apps.MESSAGES, null);
            return true;
        }
        Calls.start(nick, i == 2);
        phone.click();
        return true;
    }

    /** The right button on a person of the list opens a small menu: write, call, call with the camera. */
    @Override
    public boolean secondary(double mx, double my) {
        if (Calls.busy() || dialing || my < LIST_Y) return false;
        int cols = cols(), w = Phone.W;
        int col = Math.min(cols - 1, (int) (mx * cols / w)), row = (int) ((my - LIST_Y + scroll) / ROW);
        int k = row * cols + col - groups().size();
        List<String> list = people();
        if (row < 0 || k < 0 || k >= list.size()) return false;
        menuNick = list.get(k);
        float cw = w / (float) cols;
        menuX = col * cw + Math.max(4, cw - MENU_W - 8);
        menuY = Math.max(LIST_Y, Math.min(LIST_Y + row * ROW - scroll + ROW / 2f, Phone.H - 60 - 3 * MENU_ROW));
        phone.click();
        return true;
    }

    private static int cols() {
        return Ui.broad() ? 2 : 1;
    }

    private float maxScroll() {
        int rows = (groups().size() + people().size() + cols() - 1) / cols();
        return Math.max(0, rows * ROW - (Phone.H - 14 - LIST_Y));
    }

    private void renderCall(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W, h = Phone.H;
        Calls.State st = Calls.state;
        if (Calls.inVideo()) {
            renderVideo(g, mx, my);
            return;
        }
        boolean group = !Calls.room.isEmpty();
        // a soft two-tone backdrop (one tone behind the faces of a group call)
        Draw.rect(g, 0, 0, w, h, 0xFF1B2540);
        if (group) {
            people(g);
        } else {
            Draw.rect(g, 0, h * 0.55f, w, h * 0.45f, 0xFF141A2E);
            Avatar.player(g, Calls.peer, w / 2f - 40, 120, 80, 0xFF1B2540);
        }

        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(Calls.peer), (w - 24) / 2f), w / 2f, 44, 2, 0xFFFFFFFF);
        String status = switch (st) {
            case OUTGOING -> tr("uphone.call.calling") + ".".repeat(1 + (int) (System.currentTimeMillis() / 400 % 3));
            case INCOMING -> tr(group ? "uphone.call.group" : Calls.video ? "uphone.call.incoming_video" : "uphone.call.incoming");
            default -> time((System.currentTimeMillis() - Calls.since) / 1000);
        };
        Draw.centered(g, status, w / 2f, 68, SOFT);
        if (st == Calls.State.ACTIVE) CallExtras.signal(g, 10, Phone.STATUS + 3);
        String via = st == Calls.State.ACTIVE ? voiceChat() : null;
        if (via == null && st == Calls.State.ACTIVE && dev.vlads.uphone.PhoneConfig.get().pushToTalk) {
            via = dev.vlads.uphone.ui.Talk.held() ? tr("uphone.call.talking") : tr("uphone.call.hold", dev.vlads.uphone.ui.Talk.keyName());
        }
        if (via != null) Draw.centered(g, Draw.fit(via, w - 16), w / 2f, 82, SOFT);
        if (CallMedia.microphoneMissing()) Draw.centered(g, tr("uphone.call.no_mic"), w / 2f, group ? h - 160 : 232, 0xFFFFB340);

        if (st == Calls.State.INCOMING) {
            float cy = h - 100;
            button(g, w * 0.28f, cy, 24, RED, "end", mx, my);
            button(g, w * 0.72f, cy, 24, GREEN, Calls.video ? "video" : "voice", mx, my);
            Draw.centered(g, tr("uphone.call.decline"), w * 0.28f, cy + 32, SOFT);
            Draw.centered(g, tr("uphone.call.accept"), w * 0.72f, cy + 32, SOFT);
        } else if (st == Calls.State.ACTIVE) {
            float cy = h - 120;
            button(g, activeX(0, group), cy, 24, CallMedia.micMuted ? 0xFFFFFFFF : 0x44FFFFFF, "mic", mx, my);
            button(g, activeX(group ? 1 : 2, group), cy, 24, CallMedia.speakerMuted ? 0xFFFFFFFF : 0x44FFFFFF, "speaker", mx, my);
            Draw.centered(g, tr("uphone.call.mic"), activeX(0, group), cy + 30, SOFT);
            Draw.centered(g, tr("uphone.call.speaker"), activeX(group ? 1 : 2, group), cy + 30, SOFT);
            if (!group) { // a call between two can turn into a video one
                button(g, activeX(1, false), cy, 24, 0x44FFFFFF, "camera", mx, my);
                Draw.centered(g, tr("uphone.call.camera"), activeX(1, false), cy + 30, SOFT);
            }
            speakerphone(g, mx, my);
            button(g, w / 2f, BUTTON_Y, 24, RED, "end", mx, my);
        } else {
            button(g, w / 2f, h - 100, 24, RED, "end", mx, my);
            Draw.centered(g, tr("uphone.call.end"), w / 2f, h - 68, SOFT);
        }
    }

    private static final float LOUD_W = 118, LOUD_H = 20;

    private static float loudY() {
        return Phone.H - 186;
    }

    private static boolean overLoud(double mx, double my) {
        return Draw.inside(mx, my, (Phone.W - LOUD_W) / 2f, loudY(), LOUD_W, LOUD_H);
    }

    /** The speakerphone chip: the call comes out loud for the players nearby. Greyed out in headphones. */
    private static void speakerphone(GuiGraphicsExtractor g, double mx, double my) {
        boolean can = Loud.available(), on = Loud.on() && can;
        float x = (Phone.W - LOUD_W) / 2f;
        int fill = on ? 0xFF34C759 : can && overLoud(mx, my) ? 0x66FFFFFF : can ? 0x44FFFFFF : 0x22FFFFFF;
        Draw.roundRect(g, x, loudY(), LOUD_W, LOUD_H, LOUD_H / 2, fill);
        Draw.centered(g, Draw.fit(tr("uphone.call.loud"), LOUD_W - 10), Phone.W / 2f, loudY() + 6, can ? 0xFFFFFFFF : 0x77FFFFFF);
    }

    /**
     * The line saying the voice goes through Simple Voice Chat, with the key to hold if it needs one; else null. The
     * phone's own push-to-talk does not work there, and one who has it on is told so.
     */
    private static String voiceChat() {
        if (!SvcCall.carries()) return null;
        String key = SvcCall.talkKey();
        if (key != null) return tr("uphone.call.svc_ptt", key);
        return tr(PhoneConfig.get().pushToTalk ? "uphone.call.svc_open" : "uphone.call.svc");
    }

    /** Everyone in the group call, three in a row (six on the open Duo); a green name and dot mark who is talking. */
    private static void people(GuiGraphicsExtractor g) {
        List<String> in = Calls.inRoom(Calls.room);
        int row = Ui.broad() ? 6 : 3;
        float cell = (Phone.W - 16) / (float) row;
        for (int i = 0; i < in.size(); i++) {
            float cx = 8 + cell * (i % row) + cell / 2, y = 92 + i / row * 60;
            String nick = in.get(i);
            boolean talking = CallMedia.speaking(nick);
            Avatar.player(g, nick, cx - 18, y, 36, 0xFF1B2540);
            if (talking) Draw.circle(g, cx + 14, y + 32, 5, GREEN);
            String name = nick.equalsIgnoreCase(Messenger.me()) ? tr("uphone.call.you") : PhoneConfig.nameOf(nick);
            Draw.centered(g, Draw.fit(name, cell - 4), cx, y + 41, talking ? GREEN : SOFT);
        }
    }

    /** The picture from the other side is on its way and still fresh. */
    private static boolean peerPicture() {
        return System.currentTimeMillis() - CallMedia.peerPictureAt < PICTURE_MS && CallMedia.PEER.ready();
    }

    /** Your picture in a video call: x, y, w, h. A small window in the corner, or the right half of the open Duo. */
    private static float[] selfBox() {
        return Ui.broad() ? new float[]{Phone.W / 2f, 0, Phone.W / 2f, Phone.H}
                : new float[]{Phone.W - 8 - SELF_W, SELF_Y, SELF_W, SELF_H};
    }

    /** A connected video call: the other side's view fills the screen, yours is in the corner (or beside it). */
    private void renderVideo(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W, h = Phone.H;
        boolean broad = Ui.broad();
        float[] self = selfBox();
        float sx = self[0], sy = self[1], sw = self[2], sh = self[3];
        float main = broad ? sx : w; // how wide the other picture is
        Draw.rect(g, 0, 0, w, h, 0xFF26335A);
        if (swapped) own(g, 0, 0, main, h);
        else peer(g, 0, 0, main, h);
        // top shade for the labels
        Draw.rect(g, 0, 0, w, 62, 0x55000000);
        Draw.text(g, Draw.fit(PhoneConfig.nameOf(Calls.peer), sx - 20), 14, 36, 0xFFFFFFFF);
        String lasted = time((System.currentTimeMillis() - Calls.since) / 1000);
        Draw.text(g, lasted, 14, 48, 0xFFDDE3F5);
        CallExtras.signal(g, 22 + Draw.font().width(lasted), 48);
        String via = voiceChat();
        if (via != null) Draw.text(g, Draw.fit(via, sx - 20), 14, 66, 0xFFDDE3F5);
        if (CallMedia.microphoneMissing()) Draw.text(g, tr("uphone.call.no_mic"), 14, via == null ? 66 : 76, 0xFFFFB340);

        if (broad) {
            Draw.rect(g, sx, sy, sw, sh, 0xFF3A4A7A);
        } else {
            Draw.roundRect(g, sx - 1, sy - 1, sw + 2, sh + 2, 9, 0x88FFFFFF);
            Draw.roundRect(g, sx, sy, sw, sh, 8, 0xFF3A4A7A);
        }
        if (swapped) peer(g, sx, sy, sw, sh);
        else own(g, sx, sy, sw, sh);
        if (!broad) Draw.cornerMask(g, sx, sy, sw, sh, 8, 0xFF26335A);

        // The phone's own screen in place of the camera.
        boolean shown = CallMedia.sharing;
        Draw.roundRect(g, 12, SHARE_Y, SHARE_W, 16, 8, shown ? 0xFFFF453A : Draw.inside(mx, my, 12, SHARE_Y, SHARE_W, 16) ? 0xAA000000 : 0x77000000);
        Draw.centered(g, Draw.fit(tr(shown ? "uphone.call.share_stop" : "uphone.call.share"), SHARE_W - 8), 12 + SHARE_W / 2, SHARE_Y + 4, 0xFFFFFFFF);

        // microphone, speaker, camera off, flip, hang up
        Draw.roundRect(g, (w - bar()) / 2, BUTTON_Y - R - 6, bar(), R * 2 + 12, R + 6, 0x66000000);
        button(g, x(0), BUTTON_Y, VR, CallMedia.micMuted ? 0xFFFFFFFF : 0x44FFFFFF, "mic", mx, my);
        button(g, x(1), BUTTON_Y, VR, CallMedia.speakerMuted ? 0xFFFFFFFF : 0x44FFFFFF, "speaker", mx, my);
        button(g, x(2), BUTTON_Y, VR, CallMedia.cameraOff ? 0xFFFFFFFF : 0x44FFFFFF, "camera", mx, my);
        button(g, x(3), BUTTON_Y, VR, Selfie.local() ? 0xFFFFFFFF : 0x44FFFFFF, "flip", mx, my);
        button(g, x(4), BUTTON_Y, VR, RED, "end", mx, my);

        // The background switch: a little picture of what is up, or of the hills when the world shows.
        float bx = bgX(), by = bgY();
        Draw.circle(g, bx, by, 12, Draw.inside(mx, my, bx - 12, by - 12, 24, 24) ? 0xAA000000 : 0x77000000);
        Backdrop.draw(g, CallMedia.background == 0 ? 1 : CallMedia.background, bx - 6.5f, by - 6.5f, 13, 13);
        if (CallMedia.background == 0) slash(g, bx, by, 0.55f);
        if (System.currentTimeMillis() - backgroundAt < 2000) {
            Draw.centered(g, tr("uphone.call.bg." + CallMedia.background), Math.min(main / 2, w / 2f), BUTTON_Y - R - 20, 0xFFFFFFFF);
        }
    }

    private static final float SHARE_Y = 90, SHARE_W = 92;

    private static float bgX() {
        return Ui.broad() ? Phone.W / 2f - 18 : Phone.W - 8 - SELF_W / 2f;
    }

    private static float bgY() {
        return Ui.broad() ? 46 : SELF_Y + SELF_H + 17;
    }

    /** The strip of buttons of a video call: the whole width of a phone, the middle of the open Duo. */
    private static float bar() {
        return Ui.broad() ? 300 : Phone.W - 8;
    }

    private static float x(int i) {
        return (Phone.W - bar()) / 2 + bar() * (i + 0.5f) / 5f;
    }

    private void peer(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        if (CallMedia.peerBackground > 0 && !CallMedia.peerCameraOff) {
            Backdrop.draw(g, CallMedia.peerBackground, x, y, w, h);
            LivingEntity scene = peerEntity();
            if (scene != null) face(g, scene, x, y, w, h);
            else Avatar.player(g, Calls.peer, x + w * 0.3f, y + h * 0.4f, w * 0.4f, 0x00000000);
            return;
        }
        if (CallMedia.peerCameraOff) {
            Avatar.player(g, Calls.peer, x + w * 0.3f, y + h * 0.4f, w * 0.4f, 0xFF26335A);
            return;
        }
        if (peerPicture()) {
            fill(g, CallMedia.PEER, x, y, w, h);
            return;
        }
        LivingEntity e = peerEntity();
        if (e != null) face(g, e, x, y, w, h);
        else Avatar.player(g, Calls.peer, x + w * 0.3f, y + h * 0.4f, w * 0.4f, 0xFF26335A);
    }

    private void own(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        if (CallMedia.cameraOff) {
            Avatar.player(g, Messenger.me(), x + w * 0.3f, y + h * 0.4f, w * 0.4f, 0xFF26335A);
            return;
        }
        if (CallMedia.background > 0) {
            Backdrop.draw(g, CallMedia.background, x, y, w, h);
        } else if (CallMedia.OWN.ready()) {
            fill(g, CallMedia.OWN, x, y, w, h);
            return;
        }
        LivingEntity me = Minecraft.getInstance().player;
        if (me != null) face(g, me, x, y, w, h);
    }

    /** The picture covering the box, cut at the sides if its shape differs. */
    private static void fill(GuiGraphicsExtractor g, LiveTexture t, float x, float y, float w, float h) {
        float tw = t.width(), th = t.height();
        float s = Math.max(w / tw, h / th);
        Draw.clip(g, Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h));
        Draw.image(g, t.id, x + (w - tw * s) / 2, y + (h - th * s) / 2, tw * s, th * s, t.width(), t.height());
        g.disableScissor();
    }

    private void button(GuiGraphicsExtractor g, float cx, float cy, float r, int color, String kind, double mx, double my) {
        boolean hover = Draw.inside(mx, my, cx - r, cy - r, r * 2, r * 2);
        Draw.circle(g, cx, cy, r, hover ? Draw.mix(color, 0xFFFFFFFF, 0.2f) : color);
        int ink = color == 0xFFFFFFFF ? 0xFF14192B : 0xFFFFFFFF;
        float k = r / 24;
        switch (kind) {
            case "video", "voice" -> glyph(g, cx, cy, kind.equals("video"), 1);
            case "camera" -> {
                Draw.roundRect(g, cx - 9 * k, cy - 6 * k, 13 * k, 12 * k, 3 * k, ink);
                Draw.rect(g, cx + 5 * k, cy - 4 * k, 5 * k, 8 * k, ink);
                if (CallMedia.cameraOff) slash(g, cx, cy, k);
            }
            case "end" -> Draw.centered(g, "✕", cx, cy - 4 * k * 2, 2 * k, ink);
            case "mic" -> {
                Draw.roundRect(g, cx - 3.5f * k, cy - 10 * k, 7 * k, 13 * k, 3.5f * k, ink);
                Draw.rect(g, cx - 7 * k, cy - 1 * k, 1.6f * k, 5 * k, ink);
                Draw.rect(g, cx + 5.4f * k, cy - 1 * k, 1.6f * k, 5 * k, ink);
                Draw.rect(g, cx - 7 * k, cy + 4 * k, 14 * k, 1.8f * k, ink);
                Draw.rect(g, cx - 1 * k, cy + 5 * k, 2 * k, 5 * k, ink);
                if (CallMedia.micMuted) slash(g, cx, cy, k);
            }
            case "speaker" -> {
                Draw.rect(g, cx - 9 * k, cy - 3.5f * k, 5 * k, 7 * k, ink);
                for (int i = 0; i < 6; i++) Draw.rect(g, cx - 4 * k + i * k, cy - (4 + i) * k, 1.1f * k, (8 + 2 * i) * k, ink);
                if (CallMedia.speakerMuted) slash(g, cx, cy, k);
                else {
                    Draw.rect(g, cx + 5 * k, cy - 4 * k, 1.6f * k, 8 * k, ink);
                    Draw.rect(g, cx + 8.5f * k, cy - 7 * k, 1.6f * k, 14 * k, ink);
                }
            }
            case "flip" -> {
                Draw.roundRect(g, cx - 10 * k, cy - 6 * k, 20 * k, 14 * k, 3 * k, ink);
                Draw.rect(g, cx - 4 * k, cy - 9 * k, 8 * k, 4 * k, ink);
                Draw.circle(g, cx, cy + 1 * k, 5 * k, color == 0xFFFFFFFF ? 0xFFFFFFFF : 0xFF55607F);
                Draw.circle(g, cx, cy + 1 * k, 2.5f * k, ink);
            }
            default -> {
            }
        }
    }

    private static void slash(GuiGraphicsExtractor g, float cx, float cy, float k) {
        for (int i = 0; i < 20; i++) Draw.rect(g, cx + (i - 10) * k, cy + (i - 10) * k, 2.4f * k, 2.4f * k, RED);
    }

    /** A camera (video) or a handset (voice) in white, drawn with shapes so it needs no font glyphs. */
    private static void glyph(GuiGraphicsExtractor g, float cx, float cy, boolean video, float k) {
        if (video) {
            Draw.roundRect(g, cx - 9 * k, cy - 5 * k, 12 * k, 10 * k, 3 * k, 0xFFFFFFFF);
            Draw.rect(g, cx + 4 * k, cy - 3 * k, 5 * k, 6 * k, 0xFFFFFFFF);
        } else {
            Draw.roundRect(g, cx - 8 * k, cy - 2 * k, 16 * k, 6 * k, 3 * k, 0xFFFFFFFF);
            Draw.roundRect(g, cx - 8 * k, cy - 6 * k, 5 * k, 8 * k, 2 * k, 0xFFFFFFFF);
            Draw.roundRect(g, cx + 3 * k, cy - 6 * k, 5 * k, 8 * k, 2 * k, 0xFFFFFFFF);
        }
    }

    private static String time(long s) {
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    // ---- 3D people ----

    /** The other player: the real one if they stand near, else a copy made from their skin. */
    private LivingEntity peerEntity() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        for (var p : mc.level.players()) if (p.getGameProfile().name().equalsIgnoreCase(Calls.peer)) return p;
        PlayerInfo info = Avatar.info(Calls.peer);
        if (info == null) return null;
        if (fake == null || !fakeFor.equalsIgnoreCase(Calls.peer)) {
            fake = new RemotePlayer(mc.level, info.getProfile());
            fake.setId(-1); // never added to the level, and the game refuses to give out an id that was not set
            fakeFor = Calls.peer;
        }
        return fake;
    }

    /** The head and shoulders of a player, facing the viewer, the way a front camera sees them. */
    private void face(GuiGraphicsExtractor g, LivingEntity e, float x, float y, float w, float h) {
        // The box is in display units; the 3D draw wants GUI coordinates, so go through the current pose.
        var pose = g.pose();
        org.joml.Vector2f a = pose.transformPosition(x, y, new org.joml.Vector2f());
        org.joml.Vector2f b = pose.transformPosition(x + w, y + h, new org.joml.Vector2f());
        int x0 = Math.round(a.x), y0 = Math.round(a.y), x1 = Math.round(b.x), y1 = Math.round(b.y);
        Draw.clip(g, Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h)); // scissors go through the pose themselves
        int scale = Math.max(4, Math.round((x1 - x0) * frameScale));
        InventoryScreen.extractEntityInInventoryFollowsMouse(g, x0, y0, x1, y1, scale, frameY, (x0 + x1) / 2f, (y0 + y1) / 2f, e);
        g.disableScissor();
    }

    // ---- input ----

    private static boolean hit(double mx, double my, float cx, float cy, float r) {
        return Draw.inside(mx, my, cx - r, cy - r, r * 2, r * 2);
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W, h = Phone.H;
        if (Calls.inVideo()) {
            if (hit(mx, my, x(0), BUTTON_Y, VR)) CallMedia.micMuted = !CallMedia.micMuted;
            else if (hit(mx, my, x(1), BUTTON_Y, VR)) CallMedia.speakerMuted = !CallMedia.speakerMuted;
            else if (hit(mx, my, x(2), BUTTON_Y, VR)) CallMedia.cameraOff = !CallMedia.cameraOff;
            else if (hit(mx, my, x(3), BUTTON_Y, VR)) Selfie.flip(this);
            else if (hit(mx, my, x(4), BUTTON_Y, VR)) Calls.end();
            else if (Draw.inside(mx, my, 12, SHARE_Y, SHARE_W, 16)) {
                CallMedia.sharing = !CallMedia.sharing;
                CallMedia.OWN.clear();
                if (CallMedia.sharing && CallMedia.background != 0) { // a painted scene would be drawn instead
                    CallMedia.background = 0;
                    CallExtras.sayBackground();
                }
            } else if (hit(mx, my, bgX(), bgY(), 13)) {
                CallMedia.background = (CallMedia.background + 1) % (Backdrop.COUNT + 1);
                CallMedia.OWN.clear();
                backgroundAt = System.currentTimeMillis();
                CallExtras.sayBackground();
            } else {
                float[] self = selfBox();
                if (!Draw.inside(mx, my, self[0], self[1], self[2], self[3])) return true;
                swapped = !swapped;
            }
            phone.click();
            return true;
        }
        if (Calls.busy()) {
            if (Calls.state == Calls.State.INCOMING) {
                if (hit(mx, my, w * 0.28f, h - 100, 24)) Calls.decline();
                else if (hit(mx, my, w * 0.72f, h - 100, 24)) Calls.accept();
                else return true;
            } else if (Calls.state == Calls.State.ACTIVE) {
                boolean group = !Calls.room.isEmpty();
                if (hit(mx, my, activeX(0, group), h - 120, 24)) CallMedia.micMuted = !CallMedia.micMuted;
                else if (hit(mx, my, activeX(group ? 1 : 2, group), h - 120, 24)) CallMedia.speakerMuted = !CallMedia.speakerMuted;
                else if (!group && hit(mx, my, activeX(1, false), h - 120, 24)) Calls.enableVideo();
                else if (Loud.available() && overLoud(mx, my)) Loud.toggle();
                else if (hit(mx, my, w / 2f, BUTTON_Y, 24)) Calls.end();
                else return true;
            } else if (hit(mx, my, w / 2f, h - 100, 24)) Calls.end();
            else return true;
            phone.click();
            return true;
        }
        if (dialing) return clickDial(mx, my);
        if (menuNick != null) return clickMenu(mx, my);
        if ((Style.android() ? Style.onFab(mx, my) : Math.hypot(mx - (w - 22), my - (Phone.STATUS + 12)) < 13)) {
            dialing = true;
            digits = asked = "";
            phone.click();
            return true;
        }
        if (my < LIST_Y) return false;
        int cols = cols();
        int col = Math.min(cols - 1, (int) (mx * cols / w));
        int i = (int) ((my - LIST_Y + scroll) / ROW) * cols + col;
        List<Messenger.Chat> groups = groups();
        List<String> list = people();
        if (i < 0 || i >= groups.size() + list.size()) return false;
        if (i < groups.size()) Calls.startGroup(groups.get(i));
        else Calls.start(list.get(i - groups.size()), mx - col * (w / (float) cols) >= w / (float) cols - 32); // the camera button
        phone.click();
        return true;
    }

    @Override
    public boolean back() {
        if (menuNick != null) {
            menuNick = null;
            return true;
        }
        if (!dialing || Calls.busy()) return false;
        dialing = false;
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        menuNick = null;
        if (dialing && !Calls.busy()) return true;
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (float) amount * 20));
        return true;
    }
}
