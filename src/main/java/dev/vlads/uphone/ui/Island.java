package dev.vlads.uphone.ui;

import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.CalendarApp;
import dev.vlads.uphone.apps.ClockApp;
import dev.vlads.uphone.apps.CourierApp;
import dev.vlads.uphone.apps.DictaphoneApp;
import dev.vlads.uphone.apps.Home;
import dev.vlads.uphone.apps.MusicApp;
import dev.vlads.uphone.apps.TaxiApp;
import dev.vlads.uphone.net.Calls;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What goes on while its app is not in front, as live activities: a call, a timer, the stopwatch, a ride in a taxi,
 * a courier's errand, a recording of the dictaphone, an event of the calendar that is about to begin, or music. A UPhone
 * shows it in the island around the camera, the others in a chip by the clock. A call has it to itself; when several
 * things go on, they take turns every few seconds. A tap on it opens the app.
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

    /** How long each of several live activities stays in the island. */
    private static final long TURN_MS = 3000;

    /** That app is in front: on its own, or as the open tab of a combined one. */
    private static boolean in(App front, App part) {
        return front == part || front instanceof dev.vlads.uphone.apps.TabsApp t && t.current() == part;
    }

    /** Everything that goes on behind {@code front}, the most pressing first. */
    static List<Now> all(App front) {
        List<Now> list = new ArrayList<>();
        if (Calls.state == Calls.State.ACTIVE && front != Apps.PHONE) {
            App app = Apps.PHONE;
            list.add(new Now(app, time(System.currentTimeMillis() - Calls.since), 0xFF34C759));
            return list; // a call has the island to itself
        }
        if (front != Apps.DICTAPHONE) {
            int ms = ((DictaphoneApp) Apps.DICTAPHONE).recordingMs();
            if (ms >= 0) list.add(new Now(Apps.DICTAPHONE, time(ms), 0xFFFF3B30));
        }
        if (front != Apps.CLOCK) {
            ClockApp clock = (ClockApp) Apps.CLOCK;
            long left = clock.timerLeft();
            if (left > 0) list.add(new Now(Apps.CLOCK, time(left + 999), 0xFFFF9F0A));
            long watch = clock.stopwatchMs();
            if (watch >= 0) list.add(new Now(Apps.CLOCK, time(watch), 0xFF64D2FF));
        }
        if (!in(front, Apps.TAXI) && Home.has(Apps.TAXI)) {
            String live = ((TaxiApp) Apps.TAXI).live();
            if (live != null) list.add(new Now(Apps.TAXI, live, 0xFFFFD60A));
        }
        if (!in(front, Apps.COURIER) && Home.has(Apps.COURIER)) {
            String live = ((CourierApp) Apps.COURIER).live();
            if (live != null) list.add(new Now(Apps.COURIER, live, 0xFFD6965A));
        }
        if (!in(front, Apps.CALENDAR) && Home.has(Apps.CALENDAR)) {
            long soon = ((CalendarApp) Apps.CALENDAR).soonIn();
            if (soon > 0) list.add(new Now(Apps.CALENDAR, time(soon + 999), 0xFF0A84FF));
        }
        if (front != Apps.MUSIC && Home.has(Apps.MUSIC) && ((MusicApp) Apps.MUSIC).nowPlaying() != null
                && !((MusicApp) Apps.MUSIC).paused()) { // held music is not "going on": no chip for it
            list.add(new Now(Apps.MUSIC, null, 0xFFFF375F));
        }
        return list;
    }

    /** What the island shows now: the one that is its turn among all that go on, or null. */
    static Now now(App front) {
        List<Now> list = all(front);
        return list.isEmpty() ? null : list.get((int) (System.currentTimeMillis() / TURN_MS % list.size()));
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
