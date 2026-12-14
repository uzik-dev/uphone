package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.Home;
import dev.vlads.uphone.apps.MusicApp;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.net.Messenger;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * The panel pulled down from the status bar: silent, do not disturb and flight mode, brightness, the music that
 * plays and the notifications that came. Swiping it up, or a tap below, puts it away.
 */
final class Shade {
    private static final float LEFT = 12, WIDTH = Phone.COL - 24;
    private static final float TOGGLE_Y = 72, BRIGHT_Y = 130, BRIGHT_H = 18, MUSIC_Y = 156, MUSIC_H = 42, NOTE = 38;
    /** The brightness bar leaves room at its end for the torch button. */
    private static final float BRIGHT_W = WIDTH - 26, TORCH_X = LEFT + WIDTH - 9;
    private static final int WHITE = 0xFFFFFFFF, DIM = 0xB3FFFFFF;

    private final Phone phone;
    private final Anim anim = new Anim(0.3f, 0);
    private double fromX, fromY;
    private float scroll, fromScroll;
    private boolean pressed, moved, sliding;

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
        if (yes) scroll = 0;
        else pressed = sliding = false;
    }

    void reset() {
        anim.set(0);
        pressed = sliding = false;
    }

    /** The pointer is gone without letting go: a brightness being set is kept. */
    void cancel() {
        if (sliding) PhoneConfig.get().save();
        pressed = sliding = false;
    }

    private static boolean music() {
        return Home.has(Apps.MUSIC) && ((MusicApp) Apps.MUSIC).nowPlaying() != null;
    }

    /** Where the notifications start. */
    private static float callBackW() {
        return Draw.font().width(I18n.get("uphone.call.back")) + 12;
    }

    private static float notesY() {
        return (music() ? MUSIC_Y + MUSIC_H + 8 : MUSIC_Y) + 16;
    }

    private static float toggleX(int i) {
        return LEFT + WIDTH / 8 + i * WIDTH / 4;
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
        Draw.text(g, Phone.clock(), 16, 14, 2.5f, WHITE);
        Draw.text(g, Draw.fit(Character.toUpperCase(date.charAt(0)) + date.substring(1), WIDTH), 16, 40, DIM);

        PhoneConfig cfg = PhoneConfig.get();
        boolean[] on = {cfg.silent, cfg.dnd, cfg.airplane, cfg.headphones};
        String[] names = {"uphone.shade.silent", "uphone.shade.dnd", "uphone.shade.airplane", "uphone.shade.buds"};
        for (int i = 0; i < on.length; i++) {
            float cx = toggleX(i);
            int fill = !on[i] ? 0x33FFFFFF : switch (look) {
                case UPHONE -> i == 3 ? 0xFF0A84FF : i == 2 ? 0xFFFF9F0A : i == 1 ? 0xFF5E5CE6 : 0xFFFF3B30;
                case SAMSUZH -> 0xFF0A72E8;
                case GOOZLE -> Draw.mix(Style.accent(), 0xFFFFFFFF, 0.65f);
            };
            int ink = on[i] && look == Style.Look.GOOZLE ? 0xFF1D1B20 : WHITE;
            if (look == Style.Look.GOOZLE) Draw.roundRect(g, cx - 20, TOGGLE_Y, 40, 36, on[i] ? 10 : 18, fill);
            else Draw.circle(g, cx, TOGGLE_Y + 18, 18, fill);
            symbol(g, i, cx, TOGGLE_Y + 18, ink, Draw.mix(back | 0xFF000000, fill | 0xFF000000, (fill >>> 24) / 255f));
            String name = I18n.get(names[i]); // four in a row: a long word is drawn smaller, not cut
            Draw.centered(g, name, cx, TOGGLE_Y + 42, Draw.shrink(name, 1, WIDTH / 4 - 2), DIM);
        }

        // Brightness: a bar with a sun.
        float fill = BRIGHT_W * (cfg.brightness - 30) / 70f;
        boolean torch = Torch.on();
        Draw.circle(g, TORCH_X, BRIGHT_Y + 9, 10, torch ? 0xFFFFFFFF : 0x33FFFFFF);
        torchMark(g, TORCH_X, BRIGHT_Y + 9, torch ? 0xFF1C1C1E : WHITE);
        Draw.roundRect(g, LEFT, BRIGHT_Y, BRIGHT_W, BRIGHT_H, 9, 0x33FFFFFF);
        Draw.roundRect(g, LEFT, BRIGHT_Y, Math.max(BRIGHT_H, fill), BRIGHT_H, 9, look == Style.Look.UPHONE ? 0xE6FFFFFF
                : Draw.mix(Style.accent(), 0xFFFFFFFF, 0.55f));
        Draw.circle(g, LEFT + 9, BRIGHT_Y + 9, 3, 0xFF333340);
        for (int i = 0; i < 8; i++) {
            double t = i * Math.PI / 4;
            Draw.circle(g, LEFT + 9 + (float) Math.cos(t) * 5.5f, BRIGHT_Y + 9 + (float) Math.sin(t) * 5.5f, 0.9f, 0xFF333340);
        }

        if (music()) {
            String name = ((MusicApp) Apps.MUSIC).nowPlaying();
            Draw.roundRect(g, LEFT, MUSIC_Y, WIDTH, MUSIC_H, 14, 0x2BFFFFFF);
            Draw.image(g, Apps.MUSIC.icon(), LEFT + 8, MUSIC_Y + 9, 24, 24, 96, 96);
            Draw.text(g, Draw.fit(name, WIDTH - 116), LEFT + 38, MUSIC_Y + 17, WHITE);
            float my = MUSIC_Y + MUSIC_H / 2;
            arrow(g, LEFT + WIDTH - 62, my, -1);
            Draw.rect(g, LEFT + WIDTH - 41, my - 5, 3, 10, WHITE);
            Draw.rect(g, LEFT + WIDTH - 35, my - 5, 3, 10, WHITE);
            arrow(g, LEFT + WIDTH - 14, my, 1);
        }

        float top = notesY();
        List<Banner.Note> notes = Banner.history();
        Draw.text(g, I18n.get("uphone.shade.notes"), LEFT + 4, top - 14, DIM);
        if (!notes.isEmpty()) Draw.right(g, I18n.get("uphone.shade.clear"), LEFT + WIDTH - 4, top - 14, WHITE);
        else Draw.centered(g, I18n.get("uphone.shade.none"), Phone.COL / 2f, top + 14, DIM);
        scroll = Math.max(0, Math.min(Math.max(0, notes.size() * NOTE - (Phone.H - 24 - top)), scroll));
        Draw.clip(g, 0, top, Phone.COL, Phone.H - 20);
        for (int i = 0; i < notes.size(); i++) {
            Banner.Note n = notes.get(i);
            float y = top + i * NOTE - scroll;
            if (y > Phone.H || y + NOTE < top) continue;
            Draw.roundRect(g, LEFT, y, WIDTH, NOTE - 4, look == Style.Look.UPHONE ? 11 : 16, 0x2BFFFFFF);
            App app = n.app() == null ? Apps.MESSAGES : n.app();
            Draw.image(g, app.icon(), LEFT + 8, y + 7, 20, 20, app.iconSize(), app.iconSize());
            String at = DateTimeFormatter.ofPattern(cfg.clock24h ? "H:mm" : "h:mm").format(n.at());
            Draw.right(g, at, LEFT + WIDTH - 8, y + 6, DIM);
            Draw.text(g, Draw.fit(n.title(), WIDTH - 78), LEFT + 34, y + 6, WHITE);
            float ring = n.callBack() == null ? 0 : callBackW();
            Emoji.draw(g, Emoji.fit(n.text(), WIDTH - 44 - ring), LEFT + 34, y + 19, DIM);
            if (ring > 0) {
                float bx = LEFT + WIDTH - 4 - ring;
                Draw.roundRect(g, bx, y + 17, ring, 14, 7, 0xFF34C759);
                Draw.centered(g, I18n.get("uphone.call.back"), bx + ring / 2, y + 20, WHITE);
            }
        }
        g.disableScissor();
        Draw.roundRect(g, Phone.COL / 2f - 20, Phone.H - 16, 40, 3, 1.5f, 0x99FFFFFF);
        pose.popMatrix();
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
        } else {
            Draw.roundRect(g, cx - 1.5f, cy - 8, 3, 16, 1.5f, ink);
            for (int i = 0; i < 4; i++) { // wings and tail, swept back
                Draw.rect(g, cx - 2 - i * 2, cy - 2 + i, 2, 3, ink);
                Draw.rect(g, cx + i * 2, cy - 2 + i, 2, 3, ink);
            }
            Draw.rect(g, cx - 4, cy + 6, 8, 1.6f, ink);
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
        sliding = Draw.inside(mx, my, LEFT, BRIGHT_Y - 3, BRIGHT_W, BRIGHT_H + 6);
        if (sliding) slide(mx);
    }

    void drag(double mx, double my) {
        if (!pressed) return;
        if (Math.hypot(mx - fromX, my - fromY) > 5) moved = true;
        if (sliding) slide(mx);
        else if (moved && fromY >= notesY() && fromY < Phone.H - 40) scroll = fromScroll - (float) (my - fromY);
    }

    private void slide(double mx) {
        PhoneConfig.get().brightness = (int) Math.max(30, Math.min(100, 30 + (mx - LEFT) / BRIGHT_W * 70));
    }

    void release(double mx, double my) {
        if (!pressed) return;
        pressed = false;
        if (sliding) {
            sliding = false;
            PhoneConfig.get().save();
            return;
        }
        // Flicked up from below the notifications, or anywhere with nothing to scroll: put away.
        boolean low = fromY >= Phone.H - 40 || fromY < notesY();
        if (my - fromY < -40 && (low || Banner.history().size() * NOTE <= Phone.H - 24 - notesY())) {
            open(false);
        } else if (!moved) {
            tap(mx, my);
        }
    }

    private void tap(double mx, double my) {
        PhoneConfig cfg = PhoneConfig.get();
        for (int i = 0; i < 4; i++) {
            if (!Draw.inside(mx, my, toggleX(i) - WIDTH / 8, TOGGLE_Y, WIDTH / 4, 52)) continue;
            if (i == 3) dev.vlads.uphone.ui.Buds.wear(!cfg.headphones);
            else if (i == 0) cfg.silent = !cfg.silent;
            else if (i == 1) cfg.dnd = !cfg.dnd;
            else {
                cfg.airplane = !cfg.airplane;
                if (cfg.airplane) Calls.end(); // nothing gets through
            }
            cfg.save();
            phone.click();
            return;
        }
        if (Math.hypot(mx - TORCH_X, my - BRIGHT_Y - 9) < 12) {
            Torch.toggle();
            phone.click();
            return;
        }
        if (music() && Draw.inside(mx, my, LEFT, MUSIC_Y, WIDTH, MUSIC_H)) {
            MusicApp player = (MusicApp) Apps.MUSIC;
            float x = (float) mx;
            if (x >= LEFT + WIDTH - 24) player.skip(1);
            else if (x >= LEFT + WIDTH - 50) player.playPause();
            else if (x >= LEFT + WIDTH - 76) player.skip(-1);
            else leaveFor(Apps.MUSIC);
            phone.click();
            return;
        }
        float top = notesY();
        List<Banner.Note> notes = Banner.history();
        if (!notes.isEmpty() && Draw.inside(mx, my, LEFT + WIDTH - 60, top - 18, 60, 16)) {
            Banner.clearHistory();
            phone.click();
            return;
        }
        int i = (int) Math.floor((my - top + scroll) / NOTE);
        if (my >= top && my < Phone.H - 20 && i >= 0 && i < notes.size()) {
            Banner.Note n = notes.get(i);
            float at = top + i * NOTE - scroll;
            if (n.callBack() != null && Draw.inside(mx, my, LEFT + WIDTH - 4 - callBackW(), at + 15, callBackW(), 19)) {
                Calls.start(n.callBack(), n.video());
                if (!Calls.busy()) return; // not online: the card stays to be tried again
            }
            if (n.chat() != null) Messenger.openRequest = n.chat();
            leaveFor(n.app() == null ? Apps.MESSAGES : n.app());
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
