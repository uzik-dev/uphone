package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.audio.Ringtones;
import dev.vlads.uphone.net.CallMedia;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Drop;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A notification that drops from the top: over the game when the phone is away, inside the phone's display when
 * it is out. Shows who wrote and the start of the message.
 */
public final class Banner {
    private static final long SHOW_MS = 4500;
    private static String title, text, chatId;
    private static net.minecraft.resources.Identifier icon;
    private static App from;
    private static long shownAt;
    public static int shown; // for tests
    /** How far a finger has pulled the card, in the card's units: sideways, and up (never down). */
    private static float slideX, slideY;
    /** A drag this long to a side, or this far up, sends the card away. */
    private static final float SWIPE_SIDE = 30, SWIPE_UP = 20;

    private Banner() {
    }

    /**
     * A notification that came, as the shade lists it: of an app, or of a chat (no app). {@code callBack} is whom a
     * missed call was from, so that the shade can ring them back; null otherwise.
     */
    record Note(App app, String chat, String title, String text, java.time.LocalDateTime at, String callBack,
                boolean video) {
    }

    private static final List<Note> history = new ArrayList<>();
    private static final int REMEMBERED = 12;

    /** The newest first. */
    static List<Note> history() {
        return history;
    }

    static void clearHistory() {
        history.clear();
    }

    private static void remember(App app, String chat, String head, String body) {
        remember(new Note(app, chat, head, body, java.time.LocalDateTime.now(), null, false));
    }

    private static void remember(Note note) {
        history.addFirst(note);
        if (history.size() > REMEMBERED) history.removeLast();
    }

    private static void rememberMissed(String who, boolean video) {
        remember(new Note(Apps.PHONE, null, PhoneConfig.nameOf(who), I18n.get("uphone.call.missed", PhoneConfig.nameOf(who)),
                java.time.LocalDateTime.now(), who, video));
    }

    /** A call that rang and was not answered: it stays in the shade with a button to ring back. */
    public static void missed(String who, boolean video) {
        if (!PhoneConfig.get().notifications) return;
        rememberMissed(who, video);
        if (!PhoneConfig.get().dnd) show(Apps.PHONE, null, PhoneConfig.nameOf(who), I18n.get("uphone.call.missed", PhoneConfig.nameOf(who)));
    }

    /** A notification of an app held back during a fight: the latest one and how many there were. */
    private record Held(String title, String text, int count) {
    }

    /** One card to show after a fight, standing for {@code count} notifications. */
    private record Card(int count, App app, Runnable show) {
    }

    /** What came during a fight: messages by chat, apps' notifications by app, calls that gave up. */
    private static final Map<String, Integer> heldMessages = new LinkedHashMap<>();
    private static final Map<App, Held> heldNotes = new LinkedHashMap<>();
    private static final List<String> missedCalls = new ArrayList<>();
    /** Cards waiting for the one before them to leave. */
    private static final Deque<Runnable> queue = new ArrayDeque<>();
    private static final int MOST_CARDS = 3;

    public static void incoming(Messenger.Chat chat) {
        if (!PhoneConfig.get().notifications || chat.last == null) return;
        remember(null, chat.id, head(chat), body(chat));
        if (PhoneConfig.get().dnd) return;
        if (Quiet.fighting()) {
            heldMessages.merge(chat.id, 1, Integer::sum);
            return;
        }
        showMessage(chat);
        Ringtones.message();
    }

    /** A message that names this player: its own sound, also from a muted group. */
    public static void mentioned(Messenger.Chat chat) {
        if (!PhoneConfig.get().notifications || chat.last == null) return;
        String head = I18n.get("uphone.msg.mention_head", head(chat));
        remember(null, chat.id, head, body(chat));
        if (PhoneConfig.get().dnd) return;
        if (Quiet.fighting()) {
            heldMessages.merge(chat.id, 1, Integer::sum);
            return;
        }
        show(null, chat.id, head, body(chat));
        Ringtones.mention();
    }

    /** A notification from any app (a timer, an alarm, a reply to an idea). Tapping it opens the app. */
    public static void notify(App app, String title, String text) {
        if (!PhoneConfig.get().notifications) return;
        remember(app, null, title, text);
        if (PhoneConfig.get().dnd && app != Apps.CLOCK) return;
        // An alarm or a timer is what the player asked to be told on time: it comes through, as on a phone.
        if (app != Apps.CLOCK && Quiet.fighting()) {
            // Each reminder is a note of the player's own, so their texts are kept; of other apps the latest says it.
            heldNotes.merge(app, new Held(title, text, 1), (old, now) ->
                    new Held(now.title, app == Apps.REMIND ? old.text + " · " + now.text : now.text, old.count + 1));
            return;
        }
        show(app, null, title, text);
    }

    /** A warning that cannot wait for the fight to be over. */
    static void urgent(App app, String title, String text) {
        if (!PhoneConfig.get().notifications) return;
        remember(app, null, title, text);
        if (!PhoneConfig.get().dnd) show(app, null, title, text);
    }

    /** A call that came during a fight and gave up before it was over. */
    public static void missedCall(String who) {
        rememberMissed(who, false);
        missedCalls.add(who);
    }

    /** Every client tick: once the fight is over, what was held back comes down, a few cards one after another. */
    public static void tick(Minecraft mc) {
        if (mc.player == null || Quiet.fighting()) return;
        release();
        if (!queue.isEmpty() && !active()) queue.poll().run();
    }

    private static void release() {
        boolean sound = Quiet.takeMissedSound();
        if (heldMessages.isEmpty() && heldNotes.isEmpty() && missedCalls.isEmpty()) return;
        List<Card> cards = new ArrayList<>();
        Card messages = messageCard();
        if (messages != null) cards.add(messages);
        if (!missedCalls.isEmpty()) {
            String who = PhoneConfig.nameOf(missedCalls.getLast());
            int n = missedCalls.size();
            String head = n == 1 ? who : Apps.PHONE.title();
            String body = n == 1 ? I18n.get("uphone.call.missed", who) : I18n.get("uphone.quiet.missed_calls", n);
            cards.add(new Card(n, Apps.PHONE, () -> show(Apps.PHONE, null, head, body)));
        }
        heldNotes.forEach((app, held) -> cards.add(new Card(held.count, app, () -> {
            if (held.count == 1 || app == Apps.REMIND) show(app, null, held.title, held.text);
            else show(app, null, app.title(), I18n.get("uphone.quiet.notifications", held.count));
        })));
        heldMessages.clear();
        heldNotes.clear();
        missedCalls.clear();
        if (!PhoneConfig.get().notifications) return; // switched off meanwhile
        if (cards.size() > MOST_CARDS) {
            List<Card> rest = cards.subList(MOST_CARDS - 1, cards.size());
            int n = rest.stream().mapToInt(Card::count).sum();
            App app = rest.getFirst().app;
            rest.clear();
            cards.add(new Card(n, app, () -> show(app, null, "UPhone", I18n.get("uphone.quiet.more", n))));
        }
        for (Card c : cards) queue.add(c.show);
        if (messages != null) Ringtones.message();
        else if (sound) Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.63f, 0.6f);
    }

    /** The held messages as one card; null when they have all been read, muted or blocked meanwhile. */
    private static Card messageCard() {
        List<Messenger.Chat> chats = new ArrayList<>();
        int n = 0;
        for (var e : heldMessages.entrySet()) {
            Messenger.Chat c = Messenger.chat(e.getKey());
            if (c == null || c.last == null || c.unread <= 0 || Messenger.muted(c) || Messenger.blocked(c)) continue;
            chats.add(c);
            n += Math.min(e.getValue(), c.unread);
        }
        if (chats.isEmpty()) return null;
        int total = n;
        Messenger.Chat first = chats.getFirst();
        return new Card(total, Apps.MESSAGES, () -> {
            if (total == 1) showMessage(first);
            else if (chats.size() == 1) show(null, first.id, first.shown(), I18n.get("uphone.quiet.messages", total));
            else show(Apps.MESSAGES, null, Apps.MESSAGES.title(), I18n.get("uphone.quiet.messages", total));
        });
    }

    private static String head(Messenger.Chat chat) {
        return chat.group() ? chat.title() + " · " + PhoneConfig.nameOf(chat.last.from) : chat.shown();
    }

    private static String body(Messenger.Chat chat) {
        if (chat.last.media == null) {
            String said = dev.vlads.uphone.apps.ChatText.preview(chat.last.text);
            return Waypoint.parse(said) != null ? I18n.get("uphone.msg.point") : said;
        }
        return Drop.arrived(chat)
                ? I18n.get("uphone.drop.banner", PhoneConfig.nameOf(chat.last.from))
                : I18n.get("uphone.msg." + chat.last.media.kind());
    }

    private static void showMessage(Messenger.Chat chat) {
        show(null, chat.id, head(chat), body(chat));
    }

    /** Puts a card up: a chat's (no app) or an app's (no chat). */
    private static void show(App app, String chat, String head, String body) {
        title = head;
        text = body;
        chatId = chat;
        from = app;
        icon = (app == null ? Apps.MESSAGES : app).icon();
        shownAt = System.currentTimeMillis();
        slideX = slideY = 0;
        shown++;
        Fx.buzz();
    }

    public static String chatId() {
        return active() ? chatId : null;
    }

    /** The app whose notification is showing, or null. */
    public static dev.vlads.uphone.apps.App app() {
        return active() ? from : null;
    }

    public static boolean active() {
        return title != null && System.currentTimeMillis() - shownAt < SHOW_MS;
    }

    public static void dismiss() {
        title = null;
        slideX = slideY = 0;
    }

    /** The card follows a finger that holds it; down is not a way to send it off, so it stays. */
    static void slide(float dx, float dy) {
        slideX = dx;
        slideY = Math.min(0, dy);
    }

    /** Whether a drag of {@code dx} sideways and {@code dy} (up is negative) throws the card away to the left, right or up. */
    static boolean swiped(double dx, double dy) {
        return Math.abs(dx) >= SWIPE_SIDE && Math.abs(dx) > Math.abs(dy) || -dy >= SWIPE_UP && -dy > Math.abs(dx);
    }

    /** 0..1: how far it has dropped in, easing in and back out. */
    private static float drop() {
        long age = System.currentTimeMillis() - shownAt;
        float in = Anim.easeOutCubic(Math.min(1, age / 300f));
        float out = Anim.easeOutCubic(Math.min(1, Math.max(0, (SHOW_MS - age) / 300f)));
        return Math.min(in, out);
    }

    /** Draws the card at (x, top) in the current units, width w. Returns its height. */
    public static float draw(GuiGraphicsExtractor g, float x, float top, float w) {
        if (!active()) return 0;
        float h = 40, d = drop();
        float y = top - (h + top + 4) * (1 - d) + slideY;
        x += slideX;
        Draw.roundRect(g, x, y, w, h, 13, 0xF0F2F2F7);
        Draw.image(g, icon, x + 8, y + 8, 24, 24, 96, 96);
        Draw.text(g, Draw.fit(title, w - 80), x + 40, y + 9, 0xFF000000);
        Draw.right(g, I18n.get("uphone.msg.now"), x + w - 10, y + 9, 0xFF8A8A8E);
        Emoji.draw(g, Emoji.fit(text, w - 52), x + 40, y + 23, 0xFF3C3C43);
        return h;
    }

    /**
     * While a call goes on with the phone out of sight, a small pill at the top says so: the microphone is live
     * and, in a video call, the picture too.
     */
    private static void callPill(GuiGraphicsExtractor g) {
        long s = (System.currentTimeMillis() - Calls.since) / 1000;
        String label = PhoneConfig.nameOf(Calls.peer) + "  " + String.format(java.util.Locale.ROOT, "%d:%02d", s / 60, s % 60)
                + (CallMedia.micMuted ? "  " + I18n.get("uphone.call.mic_off") : "");
        float w = Draw.font().width(label) + 24, x = (g.guiWidth() - w) / 2f;
        Draw.roundRect(g, x, 4, w, 14, 7, 0xB0000000);
        Draw.circle(g, x + 8, 11, 3, CallMedia.micMuted ? 0xFFFF9F0A : 0xFF34C759);
        Draw.text(g, label, x + 16, 7, 0xFFFFFFFF);
    }

    /** The HUD element: only while no screen is open and the phone is not on screen (it draws its own copy). */
    public static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() != null || Phone.INSTANCE.onScreen()) return;
        if (Calls.state == Calls.State.ACTIVE && !active()) {
            float k0 = Draw.k;
            Draw.k = mc.getWindow().getGuiScale();
            callPill(g);
            Draw.k = k0;
        }
        if (!active()) return;
        float k = Draw.k;
        Draw.k = mc.getWindow().getGuiScale();
        float w = Math.min(170, g.guiWidth() - 20);
        draw(g, (g.guiWidth() - w) / 2f, 6, w);
        Draw.k = k;
    }
}
