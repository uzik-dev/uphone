package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.util.Locale;

/**
 * A call over whatever else the phone shows: an incoming one drops down as a card with decline and accept, a
 * running one shrinks into a green island at the top. Tapping either opens the call's own screen.
 */
public final class CallOverlay {
    private static final float TOP = 29, HEIGHT = 50, BUTTON = 15;
    private static final float DECLINE_X = Phone.COL - 60, ACCEPT_X = Phone.COL - 25, BUTTON_Y = TOP + HEIGHT / 2;
    private static final float ISLAND_W = 72, ISLAND_Y = 7, ISLAND_H = 17;

    private CallOverlay() {
    }

    /** The call's own screen is in front, so nothing has to lie over it. */
    private static boolean onCallScreen(Phone phone) {
        return !phone.locked() && phone.app() instanceof CallApp;
    }

    public static void draw(GuiGraphicsExtractor g, Phone phone) {
        if (!Calls.busy() || onCallScreen(phone) || Calls.state == Calls.State.INCOMING && !Calls.ringing()) return;
        if (Calls.state != Calls.State.INCOMING) {
            long s = (System.currentTimeMillis() - Calls.since) / 1000;
            float x = (Phone.COL - ISLAND_W) / 2;
            Draw.roundRect(g, x, ISLAND_Y, ISLAND_W, ISLAND_H, ISLAND_H / 2, 0xFF000000);
            Draw.circle(g, x + 10, ISLAND_Y + ISLAND_H / 2, 3, 0xFF34C759);
            String text = Calls.state == Calls.State.OUTGOING
                    ? I18n.get("uphone.call.calling") + ".".repeat(1 + (int) (System.currentTimeMillis() / 400 % 3))
                    : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
            Draw.centered(g, text, x + ISLAND_W / 2 + 5, ISLAND_Y + 5, 0xFF34C759);
            return;
        }
        Draw.roundRect(g, 6, TOP, Phone.COL - 12, HEIGHT, 18, 0xF21C1C1E);
        boolean group = !Calls.room.isEmpty();
        if (group) Avatar.group(g, Calls.room, 13, TOP + 9, 32, 0xFF1C1C1E);
        else Avatar.player(g, Calls.peer, 13, TOP + 9, 32, 0xFF1C1C1E);
        float room = DECLINE_X - BUTTON - 54;
        Draw.text(g, Draw.fit(group ? Calls.peer : PhoneConfig.nameOf(Calls.peer), room), 51, TOP + 14, 0xFFFFFFFF);
        Draw.text(g, Draw.fit(I18n.get(group ? "uphone.call.group" : Calls.video ? "uphone.call.video_short" : "uphone.call.voice_short"), room),
                51, TOP + 29, 0xFF9A9AA0);
        Draw.circle(g, DECLINE_X, BUTTON_Y, BUTTON, 0xFFFF3B30);
        Draw.centered(g, "✕", DECLINE_X, BUTTON_Y - 4, 0xFFFFFFFF);
        Draw.circle(g, ACCEPT_X, BUTTON_Y, BUTTON, 0xFF34C759);
        Draw.roundRect(g, ACCEPT_X - 7, BUTTON_Y - 1, 14, 5, 2.5f, 0xFFFFFFFF);
        Draw.roundRect(g, ACCEPT_X - 7, BUTTON_Y - 5, 5, 7, 2, 0xFFFFFFFF);
        Draw.roundRect(g, ACCEPT_X + 2, BUTTON_Y - 5, 5, 7, 2, 0xFFFFFFFF);
    }

    /** A tap in display units; true when the overlay took it. */
    public static boolean click(Phone phone, double mx, double my) {
        if (!Calls.busy() || onCallScreen(phone) || Calls.state == Calls.State.INCOMING && !Calls.ringing()) return false;
        if (Calls.state != Calls.State.INCOMING) {
            if (!Draw.inside(mx, my, (Phone.COL - ISLAND_W) / 2, 0, ISLAND_W, ISLAND_Y + ISLAND_H + 4)) return false;
            open(phone);
            return true;
        }
        if (!Draw.inside(mx, my, 6, TOP, Phone.COL - 12, HEIGHT)) return false;
        if (Math.hypot(mx - DECLINE_X, my - BUTTON_Y) <= BUTTON + 2) {
            Calls.decline();
        } else if (Math.hypot(mx - ACCEPT_X, my - BUTTON_Y) <= BUTTON + 2) {
            Calls.accept();
            if (Calls.video) open(phone); // the picture needs the screen; a voice call leaves it as it is
        } else {
            open(phone);
        }
        phone.click();
        return true;
    }

    private static void open(Phone phone) {
        phone.unlock();
        phone.openApp(Calls.video ? Apps.VIDEO : Apps.PHONE, null);
    }
}
