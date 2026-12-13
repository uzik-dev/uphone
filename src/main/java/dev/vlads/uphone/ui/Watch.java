package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.MessagesApp;
import dev.vlads.uphone.apps.WeatherApp;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * A smart watch on the wrist while the phone is put away: the real and the game's time, the phone's battery and
 * unread messages. It is out of the way until its key takes it out, and comes up by itself only while a call rings.
 * It stands in the bottom corner on the side of the main hand, opposite the phone's.
 */
public final class Watch {
    private static final float SIZE = 46;
    private static final int SCREEN = 0xFF0A0A0C, WHITE = 0xFFFFFFFF, GREEN = 0xFF1F9D45, BLUE = 0xFF0A6AD0;

    private static final float RISE_MS = 160;
    /** How far the wrist is raised, 0 to 1, and when that was last reckoned. */
    private static float raised;
    private static long seen;

    private Watch() {
    }

    /** The watch's key: out, or away again. A watch switched off in Settings is switched on by asking for it. */
    public static void toggle() {
        PhoneConfig cfg = PhoneConfig.get();
        cfg.watchOut = !cfg.watch || !cfg.watchOut;
        cfg.watch = true;
        cfg.save();
    }

    public static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        PhoneConfig cfg = PhoneConfig.get();
        long now = System.currentTimeMillis();
        float step = Math.min(RISE_MS, now - seen) / RISE_MS;
        seen = now;
        boolean wanted = cfg.watch && (cfg.watchOut || Calls.ringing());
        raised = Math.max(0, Math.min(1, raised + (wanted ? step : -step)));
        if (raised <= 0 || !cfg.watch || mc.player == null || mc.gui.screen() != null || mc.gui.hud.isHidden()
                || Phone.INSTANCE.isOut()) return;
        float k = Draw.k;
        Draw.k = mc.getWindow().getGuiScale();
        boolean left = Phone.phoneInRightHand();
        float x = left ? 12 : g.guiWidth() - SIZE - 14;
        float y = g.guiHeight() - SIZE - 10;
        // In a narrow window it moves up, clear of the hotbar and the slot beside it.
        float hotbar = 91 + 32;
        if (left ? x + SIZE + 4 > g.guiWidth() / 2f - hotbar : x - 4 < g.guiWidth() / 2f + hotbar) y -= 28;
        draw(g, x, y + (1 - raised) * (1 - raised) * (g.guiHeight() - y + 12)); // the arm comes up from below
        Draw.k = k;
    }

    private static void draw(GuiGraphicsExtractor g, float x, float y) {
        PhoneConfig cfg = PhoneConfig.get();
        int color = PhoneModel.COLORS[Math.floorMod(cfg.color, PhoneModel.COLORS.length)];
        int strap = Draw.mix(color, 0xFF000000, 0.35f);
        float cx = x + SIZE / 2;
        Draw.roundRect(g, cx - 13, y - 9, 26, 12, 4, strap);
        Draw.roundRect(g, cx - 13, y + SIZE - 3, 26, 22, 4, strap);
        Draw.roundRect(g, x + SIZE, y + 14, 4, 11, 1.5f, Draw.mix(color, 0xFFFFFFFF, 0.2f)); // the crown
        Draw.roundRect(g, x - 2, y - 2, SIZE + 4, SIZE + 4, 15, Draw.mix(color, 0xFFFFFFFF, 0.2f));
        boolean beat = System.currentTimeMillis() / 400 % 2 == 0;
        if (Calls.ringing()) {
            Draw.roundRect(g, x, y, SIZE, SIZE, 13, beat ? GREEN : SCREEN);
            Draw.roundRect(g, cx - 10, y + 13, 20, 7, 3.5f, WHITE);
            Draw.roundRect(g, cx - 10, y + 8, 6, 10, 2.5f, WHITE);
            Draw.roundRect(g, cx + 4, y + 8, 6, 10, 2.5f, WHITE);
            String who = Calls.room.isEmpty() ? PhoneConfig.nameOf(Calls.peer) : Calls.peer;
            Draw.centered(g, Draw.fit(who, SIZE - 6), cx, y + 28, WHITE);
            return;
        }
        String chat = Banner.chatId();
        if (chat != null) {
            Draw.roundRect(g, x, y, SIZE, SIZE, 13, beat ? BLUE : SCREEN);
            envelope(g, cx, y + 15);
            Messenger.Chat from = Messenger.chat(chat);
            if (from != null) Draw.centered(g, Draw.fit(from.shown(), SIZE - 6), cx, y + 28, WHITE);
            return;
        }
        Draw.roundRect(g, x, y, SIZE, SIZE, 13, SCREEN);
        Draw.centered(g, Phone.clock(), cx, y + 6, WHITE);
        // The game's time, in the colour of its sun or moon.
        Draw.centered(g, WeatherApp.gameClock(), cx, y + 18, WeatherApp.night() ? 0xFF9AB4FF : 0xFFFFD60A);
        int unread = Messenger.unreadTotal();
        Battery.icon(g, unread > 0 ? x + 6 : cx - 12, y + 31, WHITE);
        if (unread > 0) MessagesApp.badge(g, x + SIZE - 9, y + 36, unread);
    }

    private static void envelope(GuiGraphicsExtractor g, float cx, float cy) {
        Draw.roundRect(g, cx - 10, cy - 7, 20, 14, 2, WHITE);
        for (int i = 0; i < 9; i++) {
            Draw.rect(g, cx - 9 + i, cy - 6 + i * 0.7f, 1.2f, 1.2f, 0xFF5A6070);
            Draw.rect(g, cx + 8 - i, cy - 6 + i * 0.7f, 1.2f, 1.2f, 0xFF5A6070);
        }
    }
}
