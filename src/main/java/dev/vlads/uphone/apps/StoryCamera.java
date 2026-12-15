package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.Selfie;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import dev.vlads.uphone.video.Masks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;

import java.util.List;
import java.util.function.Consumer;

/**
 * The stories' own camera, opened inside the feed by swiping it to the right: a row of masks, a shutter, and then
 * "to the story" or "again". The masks show at once on the live picture.
 */
public final class StoryCamera {
    private static final float ASPECT = 9 / 16f;
    private static final float VIEW_Y = Phone.STATUS + 2, VIEW_H = Phone.COL / ASPECT;
    private static final float MASK_Y = 362, SHUTTER_Y = 399, STEP = 32, BUTTON_Y = 388;
    private static final int LIVE_HEIGHT = 540;
    private static final LiveTexture LIVE = new LiveTexture(UPhone.id("story_camera"));
    private static StoryCamera open;
    /** The chosen mask stays for the next time. */
    private static int mask;

    private final App app;
    /** Given the finished photo, saved in the gallery. */
    private final Consumer<java.nio.file.Path> send;
    private Phone phone;
    private volatile NativeImage shot;
    private volatile boolean developing, livePending;
    private volatile int generation;
    private boolean wanted, pressed;
    private long liveAt, openedAt, flashAt;
    /** Where the row of masks stands, gliding to the chosen one. */
    private float slide;
    private double pressX, pressY;
    private int pressMask;

    StoryCamera(App app, Consumer<java.nio.file.Path> send) {
        this.app = app;
        this.send = send;
    }

    public static boolean showing() {
        return open != null;
    }

    boolean isOpen() {
        return open == this;
    }

    void open(Phone phone) {
        this.phone = phone;
        open = this;
        generation++;
        openedAt = System.currentTimeMillis();
        slide = mask;
        pressed = wanted = false;
        if (!Selfie.local()) Selfie.flip(this); // masks are for faces: it opens looking back
        phone.click();
    }

    void close() {
        if (open != this) return;
        open = null;
        discard();
        LIVE.clear();
        Selfie.release(this);
    }

    /** Forgets the photo taken, or the one being developed. */
    private void discard() {
        generation++;
        wanted = false;
        NativeImage old = shot;
        shot = null;
        if (old != null) old.close();
    }

    /** One step back: from the photo to the live picture, from there out. */
    void back() {
        if (shot != null) discard();
        else close();
    }

    /** Called by the game when the world is drawn and nothing else is yet. */
    public static void worldDrawn(CameraRenderState camera) {
        StoryCamera c = open;
        if (c == null || c.shot != null || c.developing || Minecraft.getInstance().level == null) return;
        if (!c.phone.isOut() || !c.phone.shows(c.app) || !c.phone.onScreen()) return;
        long now = System.nanoTime();
        if (!c.wanted && (c.livePending || now - c.liveAt < 45_000_000)) return;
        List<Masks.Sticker> stickers = Masks.snapshot(Masks.IDS.get(mask), camera);
        int gen = c.generation;
        if (c.wanted) {
            c.wanted = false;
            c.developing = true;
            Frames.grab(false, img -> Frames.WORKER.execute(() -> c.develop(img, stickers, gen)));
            return;
        }
        c.liveAt = now;
        c.livePending = true;
        Frames.grab(true, img -> Frames.WORKER.execute(() -> {
            try (img) {
                Masks.paint(img, stickers);
                if (!c.developing && c.shot == null && gen == c.generation) LIVE.offer(Frames.cut(img, ASPECT, 1, LIVE_HEIGHT));
            } finally {
                c.livePending = false;
            }
        }));
    }

    private void develop(NativeImage img, List<Masks.Sticker> stickers, int gen) {
        NativeImage cut, small;
        try (img) {
            Masks.paint(img, stickers);
            cut = Frames.cut(img, ASPECT, 1, 1920);
            small = Frames.cut(cut, ASPECT, 1, 720);
        }
        Minecraft.getInstance().execute(() -> {
            developing = false;
            if (gen != generation) {
                cut.close();
                small.close();
                return;
            }
            shot = cut;
            LIVE.offer(small);
            flashAt = System.currentTimeMillis();
            Phone.sound(SoundEvents.VAULT_CLOSE_SHUTTER, 1.3f, 0.6f);
        });
    }

    private void shoot() {
        if (developing || shot != null) return;
        wanted = true;
        Phone.sound(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.5f);
    }

    /** The photo goes into the gallery and from there into the story. */
    private void toStory() {
        NativeImage photo = shot;
        shot = null;
        close();
        if (photo == null) return;
        Gallery.save(photo, p -> {
            if (p != null) send.accept(p.file);
        });
    }

    // ---- drawing ----

    private static float left() {
        return (Phone.W - Phone.COL) / 2f;
    }

    void render(GuiGraphicsExtractor g, double mx, double my) {
        float x = left(), mid = Phone.W / 2f;
        Draw.rect(g, 0, 0, Phone.W, Phone.H, 0xFF000000);
        Draw.rect(g, x, VIEW_Y, Phone.COL, VIEW_H, 0xFF101012);
        if (LIVE.ready()) Draw.image(g, LIVE.id, x, VIEW_Y, Phone.COL, VIEW_H, LIVE.width(), LIVE.height());

        Draw.circle(g, x + 16, VIEW_Y + 14, 10, 0x99000000);
        Draw.centered(g, shot == null ? "✕" : "‹", x + 16, VIEW_Y + 10, 0xFFFFFFFF);
        if (shot == null) {
            renderTools(g, x, mid);
        } else {
            Draw.roundRect(g, x + 14, BUTTON_Y, 70, 22, 11, 0xFF2A2A2C);
            Draw.centered(g, I18n.get("uphone.story.again"), x + 49, BUTTON_Y + 7, 0xFFFFFFFF);
            Draw.roundRect(g, x + Phone.COL - 114, BUTTON_Y, 100, 22, 11, Ui.BLUE);
            Draw.centered(g, I18n.get("uphone.story.to_story"), x + Phone.COL - 64, BUTTON_Y + 7, 0xFFFFFFFF);
        }
        long age = System.currentTimeMillis() - flashAt;
        if (age < 300) Draw.rect(g, 0, 0, Phone.W, Phone.H, Draw.withAlpha(0xFFFFFF, 1 - age / 300f));
    }

    private void renderTools(GuiGraphicsExtractor g, float x, float mid) {
        // Looking around takes the cursor away: say how to get it, or how to turn.
        String key = UPhone.touchKey.getTranslatedKeyMessage().getString();
        String hint = !phone.touching() ? I18n.get("uphone.story.cursor", key)
                : System.currentTimeMillis() - openedAt < 6000 ? I18n.get("uphone.story.look") : null;
        if (hint != null) {
            String shown = Draw.fit(hint, Phone.COL - 16);
            float w = Draw.font().width(shown) + 12;
            Draw.roundRect(g, mid - w / 2, VIEW_Y + 28, w, 14, 7, 0x99000000);
            Draw.centered(g, shown, mid, VIEW_Y + 31, 0xFFFFFFFF);
        }
        // The camera switch: a little person, yellow while it looks back.
        float fx = x + Phone.COL - 16, fy = VIEW_Y + 14;
        boolean front = Selfie.local();
        Draw.circle(g, fx, fy, 10, front ? 0xFFFFD60A : 0x99000000);
        int ink = front ? 0xFF000000 : 0xFFFFFFFF;
        Draw.circle(g, fx, fy - 3, 3, ink);
        Draw.roundRect(g, fx - 5, fy + 1, 10, 5, 2.5f, ink);

        slide += (mask - slide) * 0.3f;
        for (int i = 0; i < Masks.IDS.size(); i++) {
            float cx = mid + (i - slide) * STEP;
            if (cx < x + 14 || cx > x + Phone.COL - 14) continue;
            if (i == mask) Draw.circle(g, cx, MASK_Y, 15.5f, 0xFFFFFFFF);
            Draw.circle(g, cx, MASK_Y, 14, i == mask ? 0xFF3A3A3C : 0xAA000000);
            if (i == 0) {
                Draw.centered(g, "∅", cx + 0.5f, MASK_Y - 4, 0xFFFFFFFF);
            } else {
                Draw.image(g, PhoneModel.smooth(UPhone.id("textures/mask/icon_" + Masks.IDS.get(i) + ".png")),
                        cx - 12, MASK_Y - 12, 24, 24, 64, 64);
            }
        }
        String name = I18n.get("uphone.mask." + (mask == 0 ? "none" : Masks.IDS.get(mask)));
        float w = Draw.font().width(name) + 12;
        Draw.roundRect(g, mid - w / 2, MASK_Y - 33, w, 13, 6.5f, 0x99000000);
        Draw.centered(g, name, mid, MASK_Y - 30.5f, 0xFFFFFFFF);

        Draw.circle(g, mid, SHUTTER_Y, 13, 0xFFB8B8BC);
        Draw.circle(g, mid, SHUTTER_Y, 11.5f, 0xFF000000);
        Draw.circle(g, mid, SHUTTER_Y, 10, developing || wanted ? Ui.SECONDARY : 0xFFFFFFFF);
    }

    // ---- touch ----

    private static boolean onRow(double y) {
        return Math.abs(y - MASK_Y) < 17;
    }

    void press(double mx, double my) {
        pressed = true;
        pressX = mx;
        pressY = my;
        pressMask = mask;
    }

    void drag(double mx, double my) {
        if (pressed && shot == null && onRow(pressY) && Math.abs(mx - pressX) > 6) {
            choose(pressMask - (int) Math.round((mx - pressX) / STEP));
        }
    }

    void release(double mx, double my) {
        if (!pressed) return;
        pressed = false;
        double dx = mx - pressX, dy = my - pressY;
        if (shot == null && onRow(pressY) && Math.abs(dx) > 6) return; // the row was dragged
        // Swiped back the way it came: the feed again.
        if (shot == null && dx < -50 && -dx > Math.abs(dy) * 1.5) {
            close();
            phone.click();
        } else if (Math.hypot(dx, dy) < 8) {
            tap(pressX, pressY);
        }
    }

    private void tap(double mx, double my) {
        float x = left(), mid = Phone.W / 2f;
        if (Math.hypot(mx - x - 16, my - VIEW_Y - 14) < 14) {
            back();
        } else if (shot != null) {
            if (Draw.inside(mx, my, x + 14, BUTTON_Y, 70, 22)) discard();
            else if (Draw.inside(mx, my, x + Phone.COL - 114, BUTTON_Y, 100, 22)) toStory();
            else return;
        } else if (Math.hypot(mx - (x + Phone.COL - 16), my - VIEW_Y - 14) < 14) {
            Selfie.flip(this);
        } else if (onRow(my)) {
            int i = mask + (int) Math.round((mx - mid) / STEP);
            if (i < 0 || i >= Masks.IDS.size()) return;
            mask = i;
        } else if (Math.hypot(mx - mid, my - SHUTTER_Y) < 17) {
            shoot();
            return;
        } else {
            return;
        }
        phone.click();
    }

    /** The wheel goes along the masks. */
    void wheel(double amount) {
        if (shot == null) choose(mask - (int) Math.signum(amount));
    }

    private void choose(int i) {
        int to = Math.max(0, Math.min(Masks.IDS.size() - 1, i));
        if (to == mask) return;
        mask = to;
        phone.click();
    }
}
