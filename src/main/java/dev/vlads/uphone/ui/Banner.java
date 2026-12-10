package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.net.CallMedia;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;

/**
 * A notification that drops from the top: over the game when the phone is away, inside the phone's display when
 * it is out. Shows who wrote and the start of the message.
 */
public final class Banner {
    private static final long SHOW_MS = 4500;
    private static String title, text, chatId;
    private static net.minecraft.resources.Identifier icon;
    private static dev.vlads.uphone.apps.App from;
    private static long shownAt;
    public static int shown; // for tests

    private Banner() {
    }

    public static void incoming(Messenger.Chat chat) {
        if (!PhoneConfig.get().notifications || chat.last == null) return;
        title = chat.group() ? chat.title() + " · " + PhoneConfig.nameOf(chat.last.from) : chat.shown();
        text = chat.last.media == null ? chat.last.text : I18n.get("uphone.msg." + chat.last.media.kind());
        chatId = chat.id;
        from = null;
        icon = Apps.MESSAGES.icon();
        shownAt = System.currentTimeMillis();
        shown++;
        Phone.alert(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.6f, 0.6f);
    }

    /** A notification from any app (a timer, an alarm, a reply to an idea). Tapping it opens the app. */
    public static void notify(dev.vlads.uphone.apps.App app, String title, String text) {
        if (!PhoneConfig.get().notifications) return;
        Banner.title = title;
        Banner.text = text;
        chatId = null;
        from = app;
        icon = app.icon();
        shownAt = System.currentTimeMillis();
        shown++;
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
        float y = top - (h + top + 4) * (1 - d);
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
