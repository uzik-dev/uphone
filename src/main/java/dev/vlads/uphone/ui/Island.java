package dev.vlads.uphone.ui;

import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.ClockApp;
import dev.vlads.uphone.apps.Home;
import dev.vlads.uphone.apps.MusicApp;
import dev.vlads.uphone.net.Calls;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Locale;

/**
 * What goes on while its app is not in front: a call, a timer or music. A UPhone shows it in the island around the
 * camera, the others in a chip by the clock. A tap on it opens the app.
 */
final class Island {
    /** What is shown: the app it belongs to, the text (null: bars that dance to music) and the colour. */
    record Now(App app, String text, int color) {
    }

    private Island() {
    }

    private static String time(long ms) {
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
                : String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    /** The most pressing of what goes on behind {@code front}, or null. */
    static Now now(App front) {
        if (Calls.state == Calls.State.ACTIVE && front != Apps.PHONE && front != Apps.VIDEO) {
            App app = Calls.video ? Apps.VIDEO : Apps.PHONE;
            return new Now(app, time(System.currentTimeMillis() - Calls.since), 0xFF34C759);
        }
        if (front != Apps.CLOCK) {
            long left = ((ClockApp) Apps.CLOCK).timerLeft();
            if (left > 0) return new Now(Apps.CLOCK, time(left + 999), 0xFFFF9F0A);
        }
        if (front != Apps.MUSIC && Home.has(Apps.MUSIC) && ((MusicApp) Apps.MUSIC).nowPlaying() != null) {
            return new Now(Apps.MUSIC, null, 0xFFFF375F);
        }
        return null;
    }

    /** Draws it over the status bar and returns where it is: x, y, width, height. */
    static float[] draw(GuiGraphicsExtractor g, Now now, PhoneModel model, float left) {
        boolean island = model.cutout == PhoneModel.Cutout.ISLAND;
        float text = now.text() == null ? 16 : Draw.font().width(now.text());
        float x, y = 9, w, h = 16;
        if (island) { // the same island, only a little wider
            w = Math.max(68, text + 30);
            x = left + model.screenW() / 2f - w / 2;
            Draw.roundRect(g, x, y, w, h, 8, 0xFF000000);
        } else { // a chip after the clock
            w = text + 22;
            x = left + (model.android() ? 16 : 24) + Draw.font().width(Phone.clock()) + 8;
            Draw.roundRect(g, x, y, w, h, 8, Draw.mix(now.color(), 0xFF000000, 0.65f));
        }
        Draw.image(g, now.app().icon(), x + 4, y + 3, 10, 10, now.app().iconSize(), now.app().iconSize());
        if (now.text() != null) {
            Draw.right(g, now.text(), x + w - 6, y + 4, now.color());
        } else {
            for (int i = 0; i < 4; i++) {
                float bar = 3 + 7 * (float) Math.abs(Math.sin(System.currentTimeMillis() / 170.0 + i * 1.7));
                Draw.rect(g, x + w - 20 + i * 4, y + 8 - bar / 2, 2, bar, now.color());
            }
        }
        return new float[]{x, y, w, h};
    }
}
