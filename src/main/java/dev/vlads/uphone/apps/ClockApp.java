package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** A stopwatch with laps, a timer and alarms by the real clock; both ring even when the phone is in the pocket. */
public class ClockApp extends App {
    private static final int[] PRESETS = {1, 3, 5, 10, 15};
    private static final String[] TABS = {"stopwatch", "timer", "alarm"};
    private static final float[] TAB_X = {8, 80, 136, 192};
    private static final float TABS_Y = 40, BIG_Y = 120, BTN_Y = 220, BTN_R = 30;
    /** The upper arrows of the number wheels; the numbers and lower arrows follow below. */
    private static final float PICK_Y = 76;
    private static final float ADD_Y = 154, LIST_Y = 190, ROW = 34;
    private static final int MAX_ALARMS = 5;
    private static final long RING_MS = 30_000, SNOOZE_MS = 5 * 60_000;
    private int tab;

    // Stopwatch.
    private long swStart, swBefore;
    private boolean swRunning;
    private final List<Long> laps = new ArrayList<>();

    // Timer.
    private long tLength = 3 * 60_000, tEnd, tLeftWhenPaused = -1;
    private boolean tRunning;
    private int rings;
    private long nextRing;

    // Alarms: the time being chosen, and the one that is ringing or put off.
    private int pickHour = 7, pickMinute;
    private int ringMinute, snoozeMinute;
    private long ringUntil, nextBell, snoozeAt;

    public ClockApp() {
        super("clock");
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF000000;
    }

    private long swTime() {
        return swBefore + (swRunning ? System.currentTimeMillis() - swStart : 0);
    }

    private long tLeft() {
        if (tRunning) return Math.max(0, tEnd - System.currentTimeMillis());
        return tLeftWhenPaused >= 0 ? tLeftWhenPaused : tLength;
    }

    private boolean tIdle() {
        return !tRunning && tLeftWhenPaused < 0;
    }

    private boolean ringing() {
        return System.currentTimeMillis() < ringUntil;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (ringing()) {
            renderRinging(g, mx, my);
            return;
        }
        // Tabs.
        Draw.roundRect(g, TAB_X[0], TABS_Y, TAB_X[3] - TAB_X[0], 22, 8, 0xFF1C1C1E);
        Draw.roundRect(g, TAB_X[tab] + 2, TABS_Y + 2, TAB_X[tab + 1] - TAB_X[tab] - 4, 18, 7, 0xFF3A3A3C);
        for (int i = 0; i < TABS.length; i++)
            Draw.centered(g, tr("uphone.clock." + TABS[i]), (TAB_X[i] + TAB_X[i + 1]) / 2, TABS_Y + 7, 0xFFFFFFFF);
        if (tab == 0) renderStopwatch(g, mx, my);
        else if (tab == 1) renderTimer(g, mx, my);
        else renderAlarms(g);
    }

    private void renderStopwatch(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        long t = swTime();
        Draw.centered(g, String.format("%02d:%02d,%02d", t / 60_000, t / 1000 % 60, t / 10 % 100), w / 2f, BIG_Y, 3.5f, 0xFFFFFFFF);
        button(g, 50, swRunning ? tr("uphone.clock.lap") : tr("uphone.clock.reset"), 0xFF333336, 0xFFFFFFFF, mx, my);
        button(g, w - 50, swRunning ? tr("uphone.clock.stop") : tr("uphone.clock.start"),
                swRunning ? 0xFF3A1513 : 0xFF0E2A14, swRunning ? 0xFFFF453A : 0xFF30D158, mx, my);
        float y = BTN_Y + BTN_R + 24;
        for (int i = laps.size() - 1; i >= 0 && y < Phone.H - 20; i--) {
            long prev = i == 0 ? 0 : laps.get(i - 1), lap = laps.get(i) - prev;
            Draw.rect(g, 16, y - 6, w - 32, 0.5f, 0xFF333336);
            Draw.text(g, tr("uphone.clock.lap_n", i + 1), 18, y, 0xFFFFFFFF);
            Draw.right(g, String.format("%02d:%02d,%02d", lap / 60_000, lap / 1000 % 60, lap / 10 % 100), w - 18, y, 0xFFFFFFFF);
            y += 20;
        }
    }

    private void renderTimer(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        boolean idle = tIdle();
        if (idle) {
            // Any length, hours to seconds, and the usual ones under it.
            picker(g, timerParts(), new String[]{tr("uphone.clock.hour"), tr("uphone.clock.min"), tr("uphone.clock.sec")});
            for (int i = 0; i < PRESETS.length; i++) {
                float x = presetX(i);
                boolean on = tLength == PRESETS[i] * 60_000L;
                Draw.roundRect(g, x - 15, BTN_Y - 52, 30, 18, 9, on ? 0xFFFF9F0A : 0xFF2C2C2E);
                Draw.centered(g, PRESETS[i] + tr("uphone.clock.min"), x, BTN_Y - 47, on ? 0xFF000000 : 0xFFFFFFFF);
            }
        } else {
            long left = tLeft();
            long secs = (left + 999) / 1000;
            String text = secs >= 3600 ? String.format("%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60)
                    : String.format("%02d:%02d", secs / 60, secs % 60);
            // A ring that empties as time runs out.
            float cy = BIG_Y + 6, r = 58;
            Draw.circle(g, w / 2f, cy, r, 0xFF2C2C2E);
            float part = tLength <= 0 ? 0 : (float) left / tLength;
            int steps = 90;
            for (int i = 0; i < steps * part; i++) {
                double a = -Math.PI / 2 + i * 2 * Math.PI / steps;
                Draw.circle(g, w / 2f + (float) Math.cos(a) * (r - 3), cy + (float) Math.sin(a) * (r - 3), 3, 0xFFFF9F0A);
            }
            Draw.circle(g, w / 2f, cy, r - 7, 0xFF000000);
            Draw.centered(g, text, w / 2f, cy - 8, 2.5f, 0xFFFFFFFF);
        }
        button(g, 50, tr("uphone.clock.cancel"), 0xFF333336, idle ? 0xFF8A8A8E : 0xFFFFFFFF, mx, my);
        button(g, w - 50, tr(tRunning ? "uphone.clock.pause" : tLeftWhenPaused >= 0 ? "uphone.clock.resume" : "uphone.clock.start"),
                tRunning ? 0xFF3A2A0E : 0xFF0E2A14, tRunning ? 0xFFFF9F0A : 0xFF30D158, mx, my);
    }

    private void renderAlarms(GuiGraphicsExtractor g) {
        int w = Phone.W;
        List<PhoneConfig.Alarm> alarms = PhoneConfig.get().alarms;
        picker(g, new int[]{pickHour, pickMinute}, null);
        boolean full = alarms.size() >= MAX_ALARMS;
        Draw.roundRect(g, w / 2f - 50, ADD_Y, 100, 22, 11, full ? 0xFF2C2C2E : 0xFFFF9F0A);
        Draw.centered(g, tr("uphone.clock.add"), w / 2f, ADD_Y + 7, full ? 0xFF8A8A8E : 0xFF000000);
        if (alarms.isEmpty()) {
            Draw.centered(g, tr("uphone.clock.no_alarms"), w / 2f, LIST_Y + 14, 0xFF8A8A8E);
            Draw.centered(g, tr("uphone.clock.real_time"), w / 2f, LIST_Y + 28, 0xFF8A8A8E);
        }
        for (int i = 0; i < alarms.size() && i < MAX_ALARMS; i++) {
            PhoneConfig.Alarm a = alarms.get(i);
            float y = LIST_Y + i * ROW;
            Draw.rect(g, 12, y, w - 24, 0.5f, 0xFF333336);
            Draw.text(g, time(a.minute), 14, y + 9, 2, a.at > 0 ? 0xFFFFFFFF : 0xFF8A8A8E);
            Ui.toggle(g, w - 72, y + 7, a.at > 0);
            Draw.centered(g, "✕", w - 20, y + 13, 0xFFFF453A);
        }
    }

    private void renderRinging(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.centered(g, tr("uphone.clock.alarm"), w / 2f, 80, 0xFFFF9F0A);
        Draw.centered(g, time(ringMinute), w / 2f, BIG_Y - 10, 3.5f, 0xFFFFFFFF);
        button(g, 50, tr("uphone.clock.snooze"), 0xFF333336, 0xFFFFFFFF, mx, my);
        button(g, w - 50, tr("uphone.clock.stop"), 0xFF3A1513, 0xFFFF453A, mx, my);
    }

    /** Number wheels side by side: the arrows or the mouse wheel over one turn it. */
    private static void picker(GuiGraphicsExtractor g, int[] values, String[] units) {
        for (int i = 0; i < values.length; i++) {
            float x = columnX(i, values.length);
            Draw.centered(g, "▲", x, PICK_Y, 0xFFFF9F0A);
            Draw.roundRect(g, x - 24, PICK_Y + 14, 48, 34, 9, 0xFF1C1C1E);
            Draw.centered(g, String.format("%02d", values[i]), x, PICK_Y + 24, 2, 0xFFFFFFFF);
            Draw.centered(g, "▼", x, PICK_Y + 54, 0xFFFF9F0A);
            if (units != null) Draw.centered(g, units[i], x, PICK_Y + 68, 0xFF8A8A8E);
        }
    }

    private static float columnX(int i, int columns) {
        return Phone.W / 2f + (i - (columns - 1) / 2f) * 56;
    }

    /** The wheel under the point, or -1. */
    private static int column(double mx, double my, int columns) {
        for (int i = 0; i < columns; i++)
            if (Draw.inside(mx, my, columnX(i, columns) - 26, PICK_Y - 6, 52, 72)) return i;
        return -1;
    }

    private int[] timerParts() {
        long s = tLength / 1000;
        return new int[]{(int) (s / 3600), (int) (s / 60 % 60), (int) (s % 60)};
    }

    /** One step of the wheel under the point, if there is one; the wheels go round. */
    private boolean turn(double mx, double my, int step) {
        if (tab == 1 && tIdle()) {
            int i = column(mx, my, 3);
            if (i < 0) return false;
            int[] part = timerParts();
            part[i] = Math.floorMod(part[i] + step, i == 0 ? 24 : 60);
            tLength = (part[0] * 3600L + part[1] * 60L + part[2]) * 1000;
            return true;
        }
        if (tab != 2) return false;
        int i = column(mx, my, 2);
        if (i == 0) pickHour = Math.floorMod(pickHour + step, 24);
        else if (i == 1) pickMinute = Math.floorMod(pickMinute + step, 60);
        return i >= 0;
    }

    private static float presetX(int i) {
        return 30 + i * (Phone.W - 60) / (PRESETS.length - 1f);
    }

    private static String time(int minute) {
        return LocalTime.of(minute / 60, minute % 60)
                .format(DateTimeFormatter.ofPattern(PhoneConfig.get().clock24h ? "H:mm" : "h:mm a", Phone.locale()));
    }

    /** The next moment the real clock shows this time. */
    private static long next(int minute) {
        ZonedDateTime now = ZonedDateTime.now();
        ZonedDateTime at = now.with(LocalTime.of(minute / 60, minute % 60));
        return (at.isAfter(now) ? at : at.plusDays(1)).toInstant().toEpochMilli();
    }

    private static void button(GuiGraphicsExtractor g, float cx, String label, int bg, int fg, double mx, double my) {
        boolean hover = Math.hypot(mx - cx, my - BTN_Y) < BTN_R;
        Draw.circle(g, cx, BTN_Y, BTN_R, hover ? Draw.mix(bg, 0xFFFFFFFF, 0.1f) : bg);
        Draw.circle(g, cx, BTN_Y, BTN_R - 2, 0xFF000000);
        Draw.circle(g, cx, BTN_Y, BTN_R - 3.5f, hover ? Draw.mix(bg, 0xFFFFFFFF, 0.1f) : bg);
        Draw.centered(g, label, cx, BTN_Y - 4, fg);
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        boolean left = Math.hypot(mx - 50, my - BTN_Y) < BTN_R, right = Math.hypot(mx - (w - 50), my - BTN_Y) < BTN_R;
        if (ringing()) {
            if (!left && !right) return false;
            ringUntil = 0;
            if (left) { // stopping leaves another alarm's snooze alone
                snoozeAt = System.currentTimeMillis() + SNOOZE_MS;
                snoozeMinute = ringMinute;
            }
            Banner.dismiss();
            phone.click();
            return true;
        }
        if (Draw.inside(mx, my, TAB_X[0], TABS_Y, TAB_X[3] - TAB_X[0], 22)) {
            tab = mx < TAB_X[1] ? 0 : mx < TAB_X[2] ? 1 : 2;
            phone.click();
            return true;
        }
        if (tab == 0) {
            long now = System.currentTimeMillis();
            if (right) {
                if (swRunning) swBefore += now - swStart;
                else swStart = now;
                swRunning = !swRunning;
            } else if (left) {
                if (swRunning) laps.add(swTime());
                else {
                    swBefore = 0;
                    laps.clear();
                }
            } else return false;
            phone.click();
            return true;
        }
        // The arrows above and below the wheels.
        if ((my < PICK_Y + 14 || my >= PICK_Y + 48) && turn(mx, my, my < PICK_Y + 31 ? 1 : -1)) {
            phone.click();
            return true;
        }
        return tab == 1 ? clickTimer(mx, my, left, right) : clickAlarms(mx, my);
    }

    private boolean clickTimer(double mx, double my, boolean left, boolean right) {
        if (tIdle()) {
            for (int i = 0; i < PRESETS.length; i++) {
                if (Draw.inside(mx, my, presetX(i) - 15, BTN_Y - 52, 30, 18)) {
                    tLength = PRESETS[i] * 60_000L;
                    phone.click();
                    return true;
                }
            }
        }
        if (right) {
            if (tRunning) {
                tLeftWhenPaused = tLeft();
                tRunning = false;
            } else {
                if (tLeft() <= 0) return false; // nothing to count
                tEnd = System.currentTimeMillis() + tLeft();
                tLeftWhenPaused = -1;
                tRunning = true;
            }
        } else if (left && !tIdle()) {
            tRunning = false;
            tLeftWhenPaused = -1;
        } else return false;
        phone.click();
        return true;
    }

    private boolean clickAlarms(double mx, double my) {
        int w = Phone.W;
        PhoneConfig config = PhoneConfig.get();
        List<PhoneConfig.Alarm> alarms = config.alarms;
        if (Draw.inside(mx, my, w / 2f - 50, ADD_Y, 100, 22)) {
            if (alarms.size() >= MAX_ALARMS) return false;
            PhoneConfig.Alarm a = new PhoneConfig.Alarm();
            a.minute = pickHour * 60 + pickMinute;
            a.at = next(a.minute);
            alarms.add(a);
        } else {
            int row = (int) Math.floor((my - LIST_Y) / ROW);
            if (row < 0 || row >= alarms.size() || row >= MAX_ALARMS) return false;
            PhoneConfig.Alarm a = alarms.get(row);
            if (mx >= w - 32) alarms.remove(row);
            else if (mx >= w - 76) a.at = a.at > 0 ? 0 : next(a.minute);
            else return false;
        }
        config.save();
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        return !ringing() && amount != 0 && turn(mx, my, amount > 0 ? 1 : -1);
    }

    @Override
    public void backgroundTick() {
        long now = System.currentTimeMillis();
        if (tRunning && now >= tEnd) {
            tRunning = false;
            tLeftWhenPaused = -1;
            rings = 4;
            nextRing = now;
            Banner.notify(this, title(), tr("uphone.clock.done"));
        }
        if (rings > 0 && now >= nextRing) {
            rings--;
            nextRing = now + 700;
            Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 1.2f, 0.8f);
        }

        PhoneConfig config = PhoneConfig.get();
        boolean rang = false;
        for (PhoneConfig.Alarm a : config.alarms) {
            if (a.at <= 0 || now < a.at) continue;
            if (now - a.at <= SNOOZE_MS) ring(a.minute); // later than that the game was closed at the time
            a.at = 0;
            rang = true;
        }
        if (rang) config.save();
        if (snoozeAt > 0 && now >= snoozeAt) {
            snoozeAt = 0;
            ring(snoozeMinute);
        }
        if (now < ringUntil && now >= nextBell) {
            nextBell = now + 600;
            Phone.alarm(SoundEvents.NOTE_BLOCK_BELL.value(), 1.7f);
            if (!Banner.active()) Banner.notify(this, tr("uphone.clock.alarm"), time(ringMinute));
        }
    }

    private void ring(int minute) {
        ringMinute = minute;
        ringUntil = System.currentTimeMillis() + RING_MS;
        nextBell = 0;
        Banner.notify(this, tr("uphone.clock.alarm"), time(minute));
    }
}
