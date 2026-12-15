package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Style;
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
import java.util.function.BooleanSupplier;

/**
 * A stopwatch with laps, a timer and alarms by the real clock; both ring even when the phone is in the pocket. On the
 * open Duo the controls stand on the left and the laps, the usual timer lengths or the alarms on the right.
 */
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
    /** On the open Duo: how far the left half is lowered, where the right one's list starts, and its timer rows. */
    private static final float DROP = 50, SIDE_Y = 80, PRESET_ROW = 40;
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
        return !Style.android();
    }

    @Override
    public int background() {
        return Style.android() ? Style.page() : 0xFF000000;
    }

    // The clock is black on a UPhone and light on Android: the colours of either.

    private static int ink() {
        return Style.android() ? Style.text() : 0xFFFFFFFF;
    }

    private static int box() {
        return Style.android() ? Style.tint() : 0xFF1C1C1E;
    }

    private static int line() {
        return Style.android() ? Style.separator() : 0xFF333336;
    }

    private static int hot() {
        return Style.android() ? Style.accent() : 0xFFFF9F0A;
    }

    private static int onHot() {
        return Style.android() ? 0xFFFFFFFF : 0xFF000000;
    }

    /** Android keeps its tabs at the bottom. */
    private static float bottomTabs() {
        return Phone.H - 52;
    }

    private long swTime() {
        return swBefore + (swRunning ? System.currentTimeMillis() - swStart : 0);
    }

    private long tLeft() {
        if (tRunning) return Math.max(0, tEnd - System.currentTimeMillis());
        return tLeftWhenPaused >= 0 ? tLeftWhenPaused : tLength;
    }

    /** What is left of the running timer in milliseconds, 0 when none runs. */
    public long timerLeft() {
        return tRunning ? tLeft() : 0;
    }

    /** The running stopwatch's time in milliseconds, or -1 when it is not running. */
    public long stopwatchMs() {
        return swRunning ? swBefore + System.currentTimeMillis() - swStart : -1;
    }

    private boolean tIdle() {
        return !tRunning && tLeftWhenPaused < 0;
    }

    private boolean ringing() {
        return System.currentTimeMillis() < ringUntil;
    }

    /** Where the tabs, laid out for one column, begin: in the middle of a wider screen. */
    private static float tabsLeft() {
        return (Phone.W - Phone.COL) / 2f;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        if (ringing()) {
            if (Ui.broad()) Ui.column(g, w / 4f, w / 2, () -> renderRinging(g, mx - w / 4, my));
            else renderRinging(g, mx, my);
            return;
        }
        // Tabs.
        float ox = tabsLeft();
        if (Style.android()) {
            Style.header(g, tr("uphone.clock." + TABS[tab]));
            String[] names = new String[TABS.length];
            for (int i = 0; i < TABS.length; i++) names[i] = tr("uphone.clock." + TABS[i]);
            Style.tabs(g, bottomTabs(), names, tab);
        } else {
            Draw.roundRect(g, ox + TAB_X[0], TABS_Y, TAB_X[3] - TAB_X[0], 22, 8, 0xFF1C1C1E);
            Draw.roundRect(g, ox + TAB_X[tab] + 2, TABS_Y + 2, TAB_X[tab + 1] - TAB_X[tab] - 4, 18, 7, 0xFF3A3A3C);
            for (int i = 0; i < TABS.length; i++)
                Draw.centered(g, tr("uphone.clock." + TABS[i]), ox + (TAB_X[i] + TAB_X[i + 1]) / 2, TABS_Y + 7, 0xFFFFFFFF);
        }
        if (!Ui.broad()) {
            renderTool(g, mx, my, false);
            return;
        }
        int half = w / 2;
        Ui.column(g, 0, half, () -> {
            g.pose().translate(0, DROP);
            renderTool(g, mx, my - DROP, true);
        });
        Ui.column(g, half, half, () -> renderSide(g));
        Draw.rect(g, half - 0.5f, SIDE_Y, 0.5f, Phone.H - SIDE_Y - 20, 0xFF333336);
    }

    /** The chosen tool; {@code split} leaves out what stands on the right half of the open Duo. */
    private void renderTool(GuiGraphicsExtractor g, double mx, double my, boolean split) {
        if (tab == 0) renderStopwatch(g, mx, my, split);
        else if (tab == 1) renderTimer(g, mx, my, split);
        else renderAlarms(g, split);
    }

    private void renderSide(GuiGraphicsExtractor g) {
        int w = Phone.W;
        if (tab == 0) {
            laps(g, SIDE_Y + 6);
        } else if (tab == 1) {
            // The usual lengths, large; dim while one is counting.
            boolean idle = tIdle();
            for (int i = 0; i < PRESETS.length; i++) {
                float y = SIDE_Y + i * PRESET_ROW;
                boolean on = idle && tLength == PRESETS[i] * 60_000L;
                Draw.roundRect(g, 40, y, w - 80, PRESET_ROW - 8, 10, on ? 0xFFFF9F0A : 0xFF1C1C1E);
                Draw.centered(g, PRESETS[i] + tr("uphone.clock.min"), w / 2f, y + 9, 1.5f,
                        on ? 0xFF000000 : idle ? 0xFFFFFFFF : Ui.SECONDARY);
            }
        } else {
            alarmList(g, SIDE_Y);
        }
    }

    private void renderStopwatch(GuiGraphicsExtractor g, double mx, double my, boolean split) {
        int w = Phone.W;
        long t = swTime();
        Draw.centered(g, String.format("%02d:%02d,%02d", t / 60_000, t / 1000 % 60, t / 10 % 100), w / 2f, BIG_Y, 3.5f, ink());
        button(g, 50, swRunning ? tr("uphone.clock.lap") : tr("uphone.clock.reset"), 0xFF333336, 0xFFFFFFFF, mx, my);
        button(g, w - 50, swRunning ? tr("uphone.clock.stop") : tr("uphone.clock.start"),
                swRunning ? 0xFF3A1513 : 0xFF0E2A14, swRunning ? 0xFFFF453A : 0xFF30D158, mx, my);
        if (!split) laps(g, BTN_Y + BTN_R + 24);
    }

    /** The laps, the newest first, from {@code y} down. */
    private void laps(GuiGraphicsExtractor g, float y) {
        int w = Phone.W;
        for (int i = laps.size() - 1; i >= 0 && y < Phone.H - (Style.android() ? 62 : 20); i--) {
            long prev = i == 0 ? 0 : laps.get(i - 1), lap = laps.get(i) - prev;
            Draw.rect(g, 16, y - 6, w - 32, 0.5f, line());
            Draw.text(g, tr("uphone.clock.lap_n", i + 1), 18, y, ink());
            Draw.right(g, String.format("%02d:%02d,%02d", lap / 60_000, lap / 1000 % 60, lap / 10 % 100), w - 18, y, ink());
            y += 20;
        }
    }

    private void renderTimer(GuiGraphicsExtractor g, double mx, double my, boolean split) {
        int w = Phone.W;
        boolean idle = tIdle();
        if (idle) {
            // Any length, hours to seconds, and the usual ones under it.
            picker(g, timerParts(), new String[]{tr("uphone.clock.hour"), tr("uphone.clock.min"), tr("uphone.clock.sec")});
            for (int i = 0; !split && i < PRESETS.length; i++) {
                float x = presetX(i);
                boolean on = tLength == PRESETS[i] * 60_000L;
                Draw.roundRect(g, x - 15, BTN_Y - 52, 30, 18, 9, on ? hot() : box());
                Draw.centered(g, PRESETS[i] + tr("uphone.clock.min"), x, BTN_Y - 47, on ? onHot() : ink());
            }
        } else {
            long left = tLeft();
            long secs = (left + 999) / 1000;
            String text = secs >= 3600 ? String.format("%d:%02d:%02d", secs / 3600, secs / 60 % 60, secs % 60)
                    : String.format("%02d:%02d", secs / 60, secs % 60);
            // A ring that empties as time runs out.
            float cy = BIG_Y + 6, r = 58;
            Draw.circle(g, w / 2f, cy, r, box());
            float part = tLength <= 0 ? 0 : (float) left / tLength;
            int steps = 90;
            for (int i = 0; i < steps * part; i++) {
                double a = -Math.PI / 2 + i * 2 * Math.PI / steps;
                Draw.circle(g, w / 2f + (float) Math.cos(a) * (r - 3), cy + (float) Math.sin(a) * (r - 3), 3, hot());
            }
            Draw.circle(g, w / 2f, cy, r - 7, background());
            Draw.centered(g, text, w / 2f, cy - 8, 2.5f, ink());
        }
        button(g, 50, tr("uphone.clock.cancel"), 0xFF333336, idle ? Ui.SECONDARY : 0xFFFFFFFF, mx, my);
        button(g, w - 50, tr(tRunning ? "uphone.clock.pause" : tLeftWhenPaused >= 0 ? "uphone.clock.resume" : "uphone.clock.start"),
                tRunning ? 0xFF3A2A0E : 0xFF0E2A14, tRunning ? 0xFFFF9F0A : 0xFF30D158, mx, my);
    }

    private void renderAlarms(GuiGraphicsExtractor g, boolean split) {
        int w = Phone.W;
        List<PhoneConfig.Alarm> alarms = PhoneConfig.get().alarms;
        picker(g, new int[]{pickHour, pickMinute}, null);
        boolean full = alarms.size() >= MAX_ALARMS;
        Draw.roundRect(g, w / 2f - 50, ADD_Y, 100, 22, 11, full ? box() : hot());
        Draw.centered(g, tr("uphone.clock.add"), w / 2f, ADD_Y + 7, full ? Ui.SECONDARY : onHot());
        if (!split) alarmList(g, LIST_Y);
    }

    private void alarmList(GuiGraphicsExtractor g, float top) {
        int w = Phone.W;
        List<PhoneConfig.Alarm> alarms = PhoneConfig.get().alarms;
        if (alarms.isEmpty()) {
            Draw.centered(g, tr("uphone.clock.no_alarms"), w / 2f, top + 14, Ui.SECONDARY);
            Draw.centered(g, tr("uphone.clock.real_time"), w / 2f, top + 28, Ui.SECONDARY);
        }
        for (int i = 0; i < alarms.size() && i < MAX_ALARMS; i++) {
            PhoneConfig.Alarm a = alarms.get(i);
            float y = top + i * ROW;
            Draw.rect(g, 12, y, w - 24, 0.5f, line());
            Draw.text(g, time(a.minute), 14, y + 9, 2, a.at > 0 ? ink() : Ui.SECONDARY);
            Ui.toggle(g, w - 72, y + 7, a.at > 0);
            Draw.centered(g, "✕", w - 20, y + 13, 0xFFFF453A);
        }
    }

    private void renderRinging(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.centered(g, tr("uphone.clock.alarm"), w / 2f, 80, hot());
        Draw.centered(g, time(ringMinute), w / 2f, BIG_Y - 10, 3.5f, ink());
        button(g, 50, tr("uphone.clock.snooze"), 0xFF333336, 0xFFFFFFFF, mx, my);
        button(g, w - 50, tr("uphone.clock.stop"), 0xFF3A1513, 0xFFFF453A, mx, my);
    }

    /** Number wheels side by side: the arrows or the mouse wheel over one turn it. */
    private static void picker(GuiGraphicsExtractor g, int[] values, String[] units) {
        for (int i = 0; i < values.length; i++) {
            float x = columnX(i, values.length);
            Draw.centered(g, "▲", x, PICK_Y, hot());
            Draw.roundRect(g, x - 24, PICK_Y + 14, 48, 34, 9, box());
            Draw.centered(g, String.format("%02d", values[i]), x, PICK_Y + 24, 2, ink());
            Draw.centered(g, "▼", x, PICK_Y + 54, hot());
            if (units != null) Draw.centered(g, units[i], x, PICK_Y + 68, Ui.SECONDARY);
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
        if (Style.android()) { // the colour of the ink says what the button does
            boolean stop = fg == 0xFFFF453A, go = fg == 0xFF30D158 || fg == 0xFFFF9F0A;
            int fill = stop ? Style.danger() : go ? Style.accent() : Style.tint();
            if (hover) fill = Draw.mix(fill, 0xFF000000, 0.08f);
            Draw.roundRect(g, cx - 34, BTN_Y - 17, 68, 34, Style.look() == Style.Look.GOOZLE ? 12 : 17, fill);
            Draw.centered(g, Draw.fit(label, 62), cx, BTN_Y - 4, stop || go ? 0xFFFFFFFF : fg == Ui.SECONDARY ? fg : Style.text());
            return;
        }
        Draw.circle(g, cx, BTN_Y, BTN_R, hover ? Draw.mix(bg, 0xFFFFFFFF, 0.1f) : bg);
        Draw.circle(g, cx, BTN_Y, BTN_R - 2, 0xFF000000);
        Draw.circle(g, cx, BTN_Y, BTN_R - 3.5f, hover ? Draw.mix(bg, 0xFFFFFFFF, 0.1f) : bg);
        Draw.centered(g, label, cx, BTN_Y - 4, fg);
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        if (ringing()) {
            return Ui.broad() ? inColumn(w / 2, () -> clickRinging(mx - w / 4, my)) : clickRinging(mx, my);
        }
        float ox = tabsLeft();
        boolean android = Style.android();
        if (android ? my >= bottomTabs() : Draw.inside(mx, my, ox + TAB_X[0], TABS_Y, TAB_X[3] - TAB_X[0], 22)) {
            tab = android ? Math.max(0, Math.min(2, (int) (mx * 3 / w))) : mx - ox < TAB_X[1] ? 0 : mx - ox < TAB_X[2] ? 1 : 2;
            phone.click();
            return true;
        }
        if (!Ui.broad()) return clickTool(mx, my, false);
        int half = w / 2;
        return inColumn(half, () -> mx < half ? clickTool(mx, my - DROP, true) : clickSide(mx - half, my));
    }

    private static boolean inColumn(int width, BooleanSupplier work) {
        boolean[] done = new boolean[1];
        Ui.column(width, () -> done[0] = work.getAsBoolean());
        return done[0];
    }

    private boolean clickRinging(double mx, double my) {
        boolean left = Math.hypot(mx - 50, my - BTN_Y) < BTN_R, right = Math.hypot(mx - (Phone.W - 50), my - BTN_Y) < BTN_R;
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

    private boolean clickTool(double mx, double my, boolean split) {
        boolean left = Math.hypot(mx - 50, my - BTN_Y) < BTN_R, right = Math.hypot(mx - (Phone.W - 50), my - BTN_Y) < BTN_R;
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
        return tab == 1 ? clickTimer(mx, my, left, right, split) : clickAlarms(mx, my, split);
    }

    /** The right half of the open Duo: the timer's usual lengths or the alarms. */
    private boolean clickSide(double mx, double my) {
        if (tab == 2) return clickRows(mx, my, SIDE_Y);
        if (tab != 1 || !tIdle() || mx < 40 || mx >= Phone.W - 40 || my < SIDE_Y) return false;
        int i = (int) ((my - SIDE_Y) / PRESET_ROW);
        if (i >= PRESETS.length || my >= SIDE_Y + i * PRESET_ROW + PRESET_ROW - 8) return false;
        tLength = PRESETS[i] * 60_000L;
        phone.click();
        return true;
    }

    private boolean clickTimer(double mx, double my, boolean left, boolean right, boolean split) {
        if (tIdle() && !split) {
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

    private boolean clickAlarms(double mx, double my, boolean split) {
        int w = Phone.W;
        PhoneConfig config = PhoneConfig.get();
        List<PhoneConfig.Alarm> alarms = config.alarms;
        if (!Draw.inside(mx, my, w / 2f - 50, ADD_Y, 100, 22)) return !split && clickRows(mx, my, LIST_Y);
        if (alarms.size() >= MAX_ALARMS) return false;
        PhoneConfig.Alarm a = new PhoneConfig.Alarm();
        a.minute = pickHour * 60 + pickMinute;
        a.at = next(a.minute);
        alarms.add(a);
        config.save();
        phone.click();
        return true;
    }

    private boolean clickRows(double mx, double my, float top) {
        int w = Phone.W;
        PhoneConfig config = PhoneConfig.get();
        List<PhoneConfig.Alarm> alarms = config.alarms;
        int row = (int) Math.floor((my - top) / ROW);
        if (row < 0 || row >= alarms.size() || row >= MAX_ALARMS) return false;
        PhoneConfig.Alarm a = alarms.get(row);
        if (mx >= w - 32) alarms.remove(row);
        else if (mx >= w - 76) a.at = a.at > 0 ? 0 : next(a.minute);
        else return false;
        config.save();
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (ringing() || amount == 0) return false;
        int step = amount > 0 ? 1 : -1;
        if (!Ui.broad()) return turn(mx, my, step);
        int half = Phone.W / 2;
        return mx < half && inColumn(half, () -> turn(mx, my - DROP, step));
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
            Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 0.6f, 0.8f);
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
            Phone.alarm(SoundEvents.NOTE_BLOCK_BELL.value(), 0.85f);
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
