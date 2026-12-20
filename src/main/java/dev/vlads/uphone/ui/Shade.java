package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.Heard;
import dev.vlads.uphone.apps.Home;
import dev.vlads.uphone.apps.MusicApp;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The panel pulled down from the status bar: silent, do not disturb and flight mode, brightness, the music that
 * plays and the notifications that came. Swiping it up, or a tap below, puts it away. The notifications side has the
 * date and a large clock, a "notification centre" heading with a cross that clears all, the cards stacked by app (a
 * count on the stack, a tap spreads it) and a torch and a camera button at the bottom.
 */
final class Shade {
    private static final float LEFT = 12, WIDTH = Phone.COL - 24;
    private static final float TOGGLE_Y = 72, ROW = 60, BAR_H = 18, MUSIC_H = 42, NOTE = 38;
    private static final float BAR_W = WIDTH;
    /** The tiles of the control centre in the order they stand, by id: 0 silent, 1 do not disturb, 2 flight, 3 headphones,
     *  4 Wi-Fi, 5 torch, 6 camera, 7 lock, 8 mobile network, 9 Bluetooth, 10 screenshot. */
    private static final int[] TILES = {2, 8, 4, 9, 3, 0, 1, 5, 6, 7, 10};
    /** The notification side: the heading, the line of what plays nearby, a card, a gap, the row that folds a spread stack. */
    private static final float HEAD_Y = 74, HEARD_H = 20, CARD = NOTE - 4, GAP = 6, LESS_H = 16;
    private static final int WHITE = 0xFFFFFFFF, DIM = 0xB3FFFFFF;

    private final Phone phone;
    private final Anim anim = new Anim(0.3f, 0);
    private double fromX, fromY;
    private float scroll, fromScroll;
    private boolean pressed, moved;
    /** The bar being dragged: 1 the brightness, 2 the volume, 0 none. */
    private int sliding;
    /** Which of the two: the control centre (pulled from the right) or the notifications (from the left). */
    private boolean control;
    /** The apps whose stack of notifications is spread out. */
    private final List<App> spread = new ArrayList<>();

    Shade(Phone phone) {
        this.phone = phone;
    }

    boolean open() {
        return anim.target() > 0.5f;
    }

    boolean shown() {
        return anim.value() > 0.01f;
    }

    void open(boolean yes) {
        anim.go(yes ? 1 : 0);
        if (yes) {
            scroll = 0;
            spread.clear();
        } else {
            pressed = false;
            sliding = 0;
        }
    }

    /** Opens the control centre or the notifications. */
    void open(boolean yes, boolean controlCentre) {
        if (yes) control = controlCentre;
        open(yes);
    }

    private float brightY() {
        return TOGGLE_Y + 3 * ROW + 8;
    }

    private float volumeY() {
        return brightY() + BAR_H + 12;
    }

    private float musicY() {
        return control ? volumeY() + BAR_H + 14 : HEAD_Y + 22;
    }

    void reset() {
        anim.set(0);
        pressed = false;
        sliding = 0;
    }

    /** The pointer is gone without letting go: a brightness being set is kept. */
    void cancel() {
        if (sliding != 0) PhoneConfig.get().save();
        pressed = false;
        sliding = 0;
    }

    private static boolean music() {
        return Home.has(Apps.MUSIC) && ((MusicApp) Apps.MUSIC).nowPlaying() != null;
    }

    /** Where the notifications start. */
    private static float callBackW() {
        return Draw.font().width(I18n.get("uphone.call.back")) + 12;
    }

    /** Where the cards of the notifications start: under the heading, the player and the line of music nearby. */
    private float listTop() {
        float top = HEAD_Y + 22;
        if (music()) top += MUSIC_H + 6;
        if (Heard.line() != null) top += HEARD_H + 6;
        return top;
    }

    /** Where they end: above the torch and the camera. */
    private static float listEnd() {
        return dockY() - 8;
    }

    private static float dockY() {
        return Phone.H - 56;
    }

    private static float toggleX(int i) {
        return LEFT + WIDTH / 8 + (i % 4) * WIDTH / 4;
    }

    private static float toggleY(int i) {
        return TOGGLE_Y + (i / 4) * ROW;
    }

    /** @param x left edge and w width of the screen it covers; its contents stand in a column at {@code column} */
    void draw(GuiGraphicsExtractor g, float x, float w, float column) {
        float a = anim.value();
        if (a <= 0.01f) return;
        Style.Look look = Style.look();
        int back = switch (look) {
            case UPHONE -> 0xE6171A24;
            case SAMSUZH -> 0xF2101418;
            case GOOZLE -> Draw.mix(Style.accent(), 0xF5101014, 0.85f);
        };
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, -(1 - a) * Phone.H);
        Draw.rect(g, x, 0, w, Phone.H, back);
        pose.translate(column, 0);

        String date = DateTimeFormatter.ofPattern("EEEE, d MMMM", Phone.locale()).format(LocalDateTime.now());
        date = Draw.fit(Character.toUpperCase(date.charAt(0)) + date.substring(1), WIDTH);
        if (control) {
            Draw.text(g, Phone.clock(), 16, 14, 2.5f, WHITE);
            Draw.text(g, date, 16, 40, DIM);
        } else { // the date, and the clock large under it
            Draw.centered(g, date, Phone.COL / 2f, 14, DIM);
            Draw.centered(g, Phone.clock(), Phone.COL / 2f, 28, 3.5f, WHITE);
        }

        PhoneConfig cfg = PhoneConfig.get();
        if (control) {
            // The tiles in the order they stand; each is one of the ids of TILES (what its symbol is drawn by).
            boolean[] states = {cfg.silent, cfg.dnd, cfg.airplane, cfg.headphones, cfg.wifi, Torch.on(), false, false, cfg.mobile,
                    cfg.bluetooth, false};
            String[] labels = {"uphone.shade.silent", "uphone.shade.dnd", "uphone.shade.airplane", "uphone.shade.buds",
                    "uphone.shade.wifi", "uphone.shade.torch", "uphone.shade.camera", "uphone.shade.lock",
                    "uphone.shade.mobile", "uphone.shade.bluetooth", "uphone.shade.shot"};
            for (int i = 0; i < TILES.length; i++) {
                int id = TILES[i];
                boolean lit = states[id];
                float cx = toggleX(i), ty = toggleY(i);
                int fill = !lit ? 0x33FFFFFF : switch (look) {
                    case UPHONE -> id == 3 || id == 4 || id == 9 ? 0xFF0A84FF : id == 8 ? 0xFF34C759 : id == 2 ? 0xFFFF9F0A
                            : id == 1 ? 0xFF5E5CE6 : id == 5 ? 0xFFFFFFFF : 0xFFFF3B30;
                    case SAMSUZH -> 0xFF0A72E8;
                    case GOOZLE -> Draw.mix(Style.accent(), 0xFFFFFFFF, 0.65f);
                };
                boolean dark = lit && (look == Style.Look.GOOZLE || id == 5);
                int ink = dark ? 0xFF1D1B20 : WHITE;
                if (look == Style.Look.GOOZLE) Draw.roundRect(g, cx - 20, ty, 40, 36, lit ? 10 : 18, fill);
                else Draw.circle(g, cx, ty + 18, 18, fill);
                symbol(g, id, cx, ty + 18, ink, Draw.mix(back | 0xFF000000, fill | 0xFF000000, (fill >>> 24) / 255f));
                String name = I18n.get(labels[id]); // four in a row: a long word is drawn smaller, not cut
                Draw.centered(g, name, cx, ty + 42, Draw.shrink(name, 1, WIDTH / 4 - 2), DIM);
            }
            bar(g, brightY(), (cfg.brightness - 30) / 70f, look, true);
            bar(g, volumeY(), cfg.phoneVolume / 100f, look, false);
        }

        if (music()) {
            String name = ((MusicApp) Apps.MUSIC).nowPlaying();
            float musicY = musicY();
            Draw.roundRect(g, LEFT, musicY, WIDTH, MUSIC_H, 14, 0x2BFFFFFF);
            Draw.image(g, Apps.MUSIC.icon(), LEFT + 8, musicY + 9, 24, 24, 96, 96);
            Draw.text(g, Draw.fit(name, WIDTH - 116), LEFT + 38, musicY + 17, WHITE);
            float my = musicY + MUSIC_H / 2;
            arrow(g, LEFT + WIDTH - 62, my, -1);
            if (((MusicApp) Apps.MUSIC).paused()) { // held: a play triangle, so that it does not look as if it still sounds
                for (int k = 0; k < 10; k++) Draw.rect(g, LEFT + WIDTH - 42 + k, my - 7 + k * 0.65f, 1.2f, 14 - k * 1.3f, WHITE);
            } else {
                Draw.rect(g, LEFT + WIDTH - 41, my - 5, 3, 10, WHITE);
                Draw.rect(g, LEFT + WIDTH - 35, my - 5, 3, 10, WHITE);
            }
            arrow(g, LEFT + WIDTH - 14, my, 1);
        }

        if (control) {
            Draw.roundRect(g, Phone.COL / 2f - 20, Phone.H - 16, 40, 3, 1.5f, 0x99FFFFFF);
            pose.popMatrix();
            return;
        }
        List<Banner.Note> notes = Banner.history();
        Draw.text(g, I18n.get("uphone.shade.notes"), LEFT + 4, HEAD_Y + 1, WHITE);
        if (!notes.isEmpty()) {
            Draw.circle(g, LEFT + WIDTH - 10, HEAD_Y + 5, 8, 0x40FFFFFF);
            Draw.centered(g, "\u2715", LEFT + WIDTH - 10, HEAD_Y + 1, WHITE);
        }
        float top = listTop();
        String heard = Heard.line();
        if (heard != null) {
            float hy = top - HEARD_H - 6;
            Draw.roundRect(g, LEFT, hy, WIDTH, HEARD_H, 10, 0x2BFFFFFF);
            Draw.text(g, Draw.fit("\u266A " + heard, WIDTH - 16), LEFT + 8, hy + 6, WHITE);
        }
        float end = listEnd();
        List<Slot> slots = slots();
        if (notes.isEmpty()) Draw.centered(g, I18n.get("uphone.shade.none"), Phone.COL / 2f, top + 14, DIM);
        scroll = Math.max(0, Math.min(Math.max(0, height(slots) - (end - top)), scroll));
        Draw.clip(g, 0, top, Phone.COL, end);
        List<List<Banner.Note>> groups = groups();
        for (Slot slot : slots) {
            float y = top + slot.y - scroll;
            if (y > end || y + slot.h < top) continue;
            List<Banner.Note> group = groups.get(slot.group);
            if (slot.kind == FOLD) {
                Draw.centered(g, I18n.get("uphone.shade.less"), Phone.COL / 2f, y + 3, DIM);
            } else if (slot.kind == STACK) {
                for (int layer = Math.min(group.size(), 3) - 1; layer >= 1; layer--) {
                    Draw.roundRect(g, LEFT + 5 * layer, y + CARD - 6, WIDTH - 10 * layer, 6 + 4 * layer, 8, 0x1FFFFFFF);
                }
                card(g, y, group.getFirst(), look, group.size());
            } else {
                card(g, y, group.get(slot.note), look, 1);
            }
        }
        g.disableScissor();
        // The torch and the camera, as on a lock screen.
        float cy = dockY() + 18;
        boolean lit = Torch.on();
        Draw.circle(g, LEFT + 22, cy, 18, lit ? 0xFFFFFFFF : 0x40FFFFFF);
        torchMark(g, LEFT + 22, cy, lit ? 0xFF1D1B20 : WHITE);
        Draw.circle(g, LEFT + WIDTH - 22, cy, 18, 0x40FFFFFF);
        symbol(g, 6, LEFT + WIDTH - 22, cy, WHITE, Draw.mix(back | 0xFF000000, 0xFFFFFFFF, 0.25f));
        Draw.roundRect(g, Phone.COL / 2f - 20, Phone.H - 16, 40, 3, 1.5f, 0x99FFFFFF);
        pose.popMatrix();
    }

    // ---- the cards ----

    private static final int STACK = 0, CARDS = 1, FOLD = 2;

    /** One place in the list: {@code y} from the top of the list, the group it is of and which card in it. */
    private record Slot(float y, float h, int group, int note, int kind) {
    }

    private static App key(Banner.Note n) {
        return n.app() == null ? Apps.MESSAGES : n.app();
    }

    /** The notifications by app, the app of the newest first, the newest first in each. */
    private static List<List<Banner.Note>> groups() {
        Map<App, List<Banner.Note>> by = new LinkedHashMap<>();
        for (Banner.Note n : Banner.history()) by.computeIfAbsent(key(n), k -> new ArrayList<>()).add(n);
        return new ArrayList<>(by.values());
    }

    /** A stack of an app, or its cards one by one once it is spread. */
    private List<Slot> slots() {
        List<Slot> slots = new ArrayList<>();
        List<List<Banner.Note>> groups = groups();
        float y = 0;
        for (int i = 0; i < groups.size(); i++) {
            List<Banner.Note> group = groups.get(i);
            if (group.size() > 1 && spread.contains(key(group.getFirst()))) {
                slots.add(new Slot(y, LESS_H, i, -1, FOLD));
                y += LESS_H;
                for (int n = 0; n < group.size(); n++) {
                    slots.add(new Slot(y, CARD, i, n, CARDS));
                    y += CARD + 4;
                }
                y += GAP - 4;
            } else {
                float h = CARD + 4 * (Math.min(group.size(), 3) - 1);
                slots.add(new Slot(y, h, i, 0, STACK));
                y += h + GAP;
            }
        }
        return slots;
    }

    private static float height(List<Slot> slots) {
        return slots.isEmpty() ? 0 : slots.getLast().y + slots.getLast().h + GAP;
    }

    /** A card; a stack of {@code count} shows how many, and no ring-back button. */
    private static void card(GuiGraphicsExtractor g, float y, Banner.Note n, Style.Look look, int count) {
        Draw.roundRect(g, LEFT, y, WIDTH, CARD, look == Style.Look.UPHONE ? 11 : 16, 0x2BFFFFFF);
        App app = key(n);
        Draw.image(g, app.icon(), LEFT + 8, y + 7, 20, 20, app.iconSize(), app.iconSize());
        String at = DateTimeFormatter.ofPattern(PhoneConfig.get().clock24h ? "H:mm" : "h:mm").format(n.at());
        Draw.right(g, at, LEFT + WIDTH - 8, y + 6, DIM);
        Draw.text(g, Draw.fit(n.title(), WIDTH - 78), LEFT + 34, y + 6, WHITE);
        float ring = n.callBack() == null || count > 1 ? 0 : callBackW();
        float pill = count > 1 ? 22 : 0;
        Emoji.draw(g, Emoji.fit(n.text(), WIDTH - 44 - ring - pill), LEFT + 34, y + 19, DIM);
        if (count > 1) {
            Draw.roundRect(g, LEFT + WIDTH - 24, y + 18, 16, 12, 6, 0x55FFFFFF);
            Draw.centered(g, String.valueOf(count), LEFT + WIDTH - 16, y + 20, WHITE);
        }
        if (ring > 0) {
            float bx = LEFT + WIDTH - 4 - ring;
            Draw.roundRect(g, bx, y + 17, ring, 14, 7, 0xFF34C759);
            Draw.centered(g, I18n.get("uphone.call.back"), bx + ring / 2, y + 20, WHITE);
        }
    }

    /** A bar of brightness (a sun at its start) or volume (a speaker), filled to {@code part}. */
    private static void bar(GuiGraphicsExtractor g, float y, float part, Style.Look look, boolean sun) {
        part = Math.max(0, Math.min(1, part));
        Draw.roundRect(g, LEFT, y, BAR_W, BAR_H, 9, 0x33FFFFFF);
        Draw.roundRect(g, LEFT, y, Math.max(BAR_H, BAR_W * part), BAR_H, 9, look == Style.Look.UPHONE ? 0xE6FFFFFF
                : Draw.mix(Style.accent(), 0xFFFFFFFF, 0.55f));
        float cx = LEFT + 9, cy = y + 9;
        if (sun) {
            Draw.circle(g, cx, cy, 3, 0xFF333340);
            for (int i = 0; i < 8; i++) {
                double t = i * Math.PI / 4;
                Draw.circle(g, cx + (float) Math.cos(t) * 5.5f, cy + (float) Math.sin(t) * 5.5f, 0.9f, 0xFF333340);
            }
        } else { // a speaker with waves
            Draw.rect(g, cx - 5, cy - 2, 3, 4, 0xFF333340);
            for (int i = 0; i < 4; i++) Draw.rect(g, cx - 2 + i, cy - 2 - i, 1, 4 + 2 * i, 0xFF333340);
            Draw.rect(g, cx + 4, cy - 2, 1, 4, 0xFF333340);
            Draw.rect(g, cx + 6, cy - 4, 1, 8, 0xFF333340);
        }
    }

    /** A pocket torch standing up: the wide head, then the handle. */
    private static void torchMark(GuiGraphicsExtractor g, float cx, float cy, int ink) {
        Draw.roundRect(g, cx - 4, cy - 6, 8, 3, 1, ink);
        Draw.rect(g, cx - 3, cy - 3, 6, 2, ink);
        Draw.roundRect(g, cx - 2.5f, cy - 1, 5, 8, 1.5f, ink);
    }

    /** A bell, a crescent or an aeroplane. {@code under} is the colour behind it. */
    private static void symbol(GuiGraphicsExtractor g, int which, float cx, float cy, int ink, int under) {
        if (which == 0) {
            Draw.roundRect(g, cx - 5, cy - 7, 10, 12, 5, ink);
            Draw.rect(g, cx - 7, cy + 3, 14, 2, ink);
            Draw.circle(g, cx, cy + 7, 1.8f, ink);
        } else if (which == 1) {
            Draw.circle(g, cx, cy, 7.5f, ink);
            Draw.circle(g, cx + 3.5f, cy - 3, 6, under);
        } else if (which == 3) { // headphones: a band and two cups
            Draw.circle(g, cx, cy, 8, ink);
            Draw.circle(g, cx, cy, 5.8f, under);
            Draw.rect(g, cx - 8, cy, 16, 9, under);
            Draw.roundRect(g, cx - 8, cy - 1, 4.5f, 8, 2, ink);
            Draw.roundRect(g, cx + 3.5f, cy - 1, 4.5f, 8, 2, ink);
        } else if (which == 4) { // Wi-Fi: three arcs and a dot
            Draw.circle(g, cx, cy + 5, 11, ink);
            Draw.circle(g, cx, cy + 5, 9.2f, under);
            Draw.circle(g, cx, cy + 5, 7.5f, ink);
            Draw.circle(g, cx, cy + 5, 5.7f, under);
            Draw.circle(g, cx, cy + 5, 4, ink);
            Draw.circle(g, cx, cy + 5, 2.2f, under);
            Draw.rect(g, cx - 12, cy + 5, 24, 8, under);
            Draw.rect(g, cx - 13, cy + 5.5f, 26, 1, under);
            Draw.circle(g, cx, cy + 5, 1.8f, ink);
        } else if (which == 10) { // a screenshot: a frame with its corners and a spot in the middle
            Draw.roundRect(g, cx - 7, cy - 9, 14, 18, 3, ink);
            Draw.roundRect(g, cx - 5.5f, cy - 7.5f, 11, 15, 2, under);
            Draw.roundRect(g, cx - 3, cy - 5, 6, 3, 1, ink);
            Draw.circle(g, cx, cy + 2.5f, 2.2f, ink);
        } else if (which == 8) { // the mobile network: four rising bars
            for (int i = 0; i < 4; i++) Draw.roundRect(g, cx - 8 + i * 4.5f, cy + 7 - (4 + i * 3), 3, 4 + i * 3, 1, ink);
        } else if (which == 9) { // Bluetooth: a stem and two crossing strokes
            Draw.rect(g, cx - 0.75f, cy - 8, 1.5f, 16, ink);
            line(g, cx, cy - 8, cx + 5, cy - 3.5f, ink);
            line(g, cx + 5, cy - 3.5f, cx - 5, cy + 3.5f, ink);
            line(g, cx, cy + 8, cx + 5, cy + 3.5f, ink);
            line(g, cx + 5, cy + 3.5f, cx - 5, cy - 3.5f, ink);
        } else if (which == 5) {
            torchMark(g, cx, cy, ink);
        } else if (which == 6) { // a camera
            Draw.roundRect(g, cx - 8, cy - 4, 16, 11, 3, ink);
            Draw.rect(g, cx - 4, cy - 7, 8, 3, ink);
            Draw.circle(g, cx, cy + 1.5f, 3.4f, under);
            Draw.circle(g, cx, cy + 1.5f, 1.6f, ink);
        } else if (which == 7) { // a padlock
            Draw.roundRect(g, cx - 6, cy - 1, 12, 9, 2, ink);
            Draw.circle(g, cx, cy - 2, 4.5f, ink);
            Draw.circle(g, cx, cy - 2, 2.6f, under);
            Draw.rect(g, cx - 5, cy - 1, 10, 3, ink);
        } else {
            Draw.roundRect(g, cx - 1.5f, cy - 8, 3, 16, 1.5f, ink);
            for (int i = 0; i < 4; i++) { // wings and tail, swept back
                Draw.rect(g, cx - 2 - i * 2, cy - 2 + i, 2, 3, ink);
                Draw.rect(g, cx + i * 2, cy - 2 + i, 2, 3, ink);
            }
            Draw.rect(g, cx - 4, cy + 6, 8, 1.6f, ink);
        }
    }

    /** A thin straight stroke made of small squares. */
    private static void line(GuiGraphicsExtractor g, float x0, float y0, float x1, float y1, int ink) {
        int steps = (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)) * 2);
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            Draw.rect(g, x0 + (x1 - x0) * t - 0.75f, y0 + (y1 - y0) * t - 0.75f, 1.5f, 1.5f, ink);
        }
    }

    /** A pair of triangles for "back" (-1) or "on" (1). */
    private static void arrow(GuiGraphicsExtractor g, float cx, float cy, int way) {
        for (int i = 0; i < 6; i++) {
            float x = way > 0 ? cx - 6 + i : cx + 5 - i;
            Draw.rect(g, x, cy - 5 + i * 0.8f, 1, 10 - i * 1.6f, WHITE);
        }
        Draw.rect(g, way > 0 ? cx + 1 : cx - 3, cy - 5, 2, 10, WHITE);
    }

    void press(double mx, double my) {
        pressed = true;
        moved = false;
        fromX = mx;
        fromY = my;
        fromScroll = scroll;
        sliding = !control ? 0 : Draw.inside(mx, my, LEFT, brightY() - 3, BAR_W, BAR_H + 6) ? 1
                : Draw.inside(mx, my, LEFT, volumeY() - 3, BAR_W, BAR_H + 6) ? 2 : 0;
        if (sliding != 0) slide(mx);
    }

    void drag(double mx, double my) {
        if (!pressed) return;
        if (Math.hypot(mx - fromX, my - fromY) > 5) moved = true;
        if (sliding != 0) slide(mx);
        else if (!control && moved && fromY >= listTop() && fromY < listEnd()) scroll = fromScroll - (float) (my - fromY);
    }

    private void slide(double mx) {
        double part = Math.max(0, Math.min(1, (mx - LEFT) / BAR_W));
        if (sliding == 1) PhoneConfig.get().brightness = (int) Math.max(30, Math.min(100, 30 + part * 70));
        else PhoneConfig.get().phoneVolume = (int) Math.round(part * 100);
    }

    void release(double mx, double my) {
        if (!pressed) return;
        pressed = false;
        if (sliding != 0) {
            sliding = 0;
            PhoneConfig.get().save();
            return;
        }
        // Flicked up from below the notifications, or anywhere with nothing to scroll: put away.
        boolean low = fromY >= listEnd() || fromY < listTop();
        if (my - fromY < -40 && (control || low || height(slots()) <= listEnd() - listTop())) {
            open(false);
        } else if (!moved) {
            tap(mx, my);
        }
    }

    private void tap(double mx, double my) {
        PhoneConfig cfg = PhoneConfig.get();
        for (int i = 0; control && i < TILES.length; i++) {
            if (!Draw.inside(mx, my, toggleX(i) - WIDTH / 8, toggleY(i), WIDTH / 4, 52)) continue;
            switch (TILES[i]) {
                case 0 -> cfg.silent = !cfg.silent;
                case 1 -> cfg.dnd = !cfg.dnd;
                case 2 -> {
                    cfg.airplane = !cfg.airplane;
                    if (cfg.airplane) Calls.end(); // nothing gets through
                }
                case 3 -> dev.vlads.uphone.ui.Buds.wear(!cfg.headphones);
                case 4 -> {
                    cfg.wifi = !cfg.wifi;
                    if (!cfg.wifi) Calls.end();
                }
                case 8 -> {
                    cfg.mobile = !cfg.mobile;
                    if (!cfg.mobile) Calls.end();
                }
                case 9 -> {
                    cfg.bluetooth = !cfg.bluetooth;
                    if (!cfg.bluetooth) dev.vlads.uphone.ui.Buds.bluetoothOff(); // wireless headphones go off
                }
                case 5 -> Torch.toggle();
                case 10 -> { // the shade goes away first, then the screen is taken and opened in the marker
                    open(false);
                    dev.vlads.uphone.apps.PhoneShot.request();
                    phone.click();
                    return;
                }
                case 6 -> {
                    leaveFor(Apps.CAMERA);
                    phone.click();
                    return;
                }
                default -> {
                    open(false);
                    phone.toggleLock();
                    return;
                }
            }
            cfg.save();
            phone.click();
            return;
        }
        if (music() && Draw.inside(mx, my, LEFT, musicY(), WIDTH, MUSIC_H)) {
            MusicApp player = (MusicApp) Apps.MUSIC;
            float x = (float) mx;
            if (x >= LEFT + WIDTH - 24) player.skip(1);
            else if (x >= LEFT + WIDTH - 50) player.playPause();
            else if (x >= LEFT + WIDTH - 76) player.skip(-1);
            else leaveFor(Apps.MUSIC);
            phone.click();
            return;
        }
        if (control) {
            if (my >= Phone.H - 30) open(false);
            return;
        }
        List<Banner.Note> notes = Banner.history();
        float cy = dockY() + 18;
        if (!notes.isEmpty() && Math.hypot(mx - (LEFT + WIDTH - 10), my - (HEAD_Y + 5)) <= 12) {
            Banner.clearHistory();
            spread.clear();
            phone.click();
            return;
        }
        if (Math.hypot(mx - (LEFT + 22), my - cy) <= 20) {
            Torch.toggle();
            phone.click();
            return;
        }
        if (Math.hypot(mx - (LEFT + WIDTH - 22), my - cy) <= 20) {
            leaveFor(Apps.CAMERA);
            phone.click();
            return;
        }
        float top = listTop();
        if (my >= top && my < listEnd()) {
            List<List<Banner.Note>> groups = groups();
            for (Slot slot : slots()) {
                float at = top + slot.y - scroll;
                if (my < at || my >= at + slot.h) continue;
                List<Banner.Note> group = groups.get(slot.group);
                App app = key(group.getFirst());
                if (slot.kind == FOLD) {
                    spread.remove(app);
                    phone.click();
                    return;
                }
                if (slot.kind == STACK && group.size() > 1) { // a stack spreads before a card in it is opened
                    spread.add(app);
                    phone.click();
                    return;
                }
                Banner.Note n = group.get(slot.note);
                if (n.callBack() != null && Draw.inside(mx, my, LEFT + WIDTH - 4 - callBackW(), at + 15, callBackW(), 19)) {
                    Calls.start(n.callBack(), n.video());
                    if (!Calls.busy()) return; // not online: the card stays to be tried again
                }
                if (n.chat() != null) Messenger.openRequest = n.chat();
                leaveFor(app);
                return;
            }
        } else if (my >= Phone.H - 30) {
            open(false);
        }
    }

    private void leaveFor(App app) {
        open(false);
        phone.openApp(app, null);
    }

    void scroll(double amount) {
        if (amount > 0 && scroll <= 0) open(false); // the wheel up, with the top in view: put away
        else scroll -= (float) amount * 30;
    }
}
