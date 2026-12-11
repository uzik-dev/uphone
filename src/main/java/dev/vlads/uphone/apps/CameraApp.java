package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Selfie;
import dev.vlads.uphone.video.Avi;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The camera. It takes its pictures from the world as the game has just drawn it, so the phone, the hand and the
 * HUD are never in them, and the viewfinder stays live while the phone is held low. Photos are PNG files and
 * videos are AVI files in the game's screenshots folder.
 */
public class CameraApp extends App {
    /** Picture shapes, width over height, as on a phone: 4:3, 16:9 (nearly the whole display) and square. */
    private static final float[] SHAPES = {3 / 4f, 9 / 16f, 1f};
    private static final String[] SHAPE_NAMES = {"4:3", "16:9", "1:1"};
    private static final float[] SHAPE_Y = {70, 39, 96};
    private static int shape = 1;
    // Layout like a phone camera: tools on top, zoom over the picture, shutter, then the mode row.
    private static final float TOP_Y = 38;
    private static final float SHUTTER_Y = Phone.H - 72;
    private static final float ZOOM_Y = SHUTTER_Y - 50;
    private static final float MODE_Y = Phone.H - 27;
    private static final int FILTERS = 5;
    private static final int FPS = 20, MAX_SECONDS = 60, VIDEO_HEIGHT = 720, LIVE_HEIGHT = 432;
    /** A video on its side is wider than tall: fewer lines keep its frames quick to compress. */
    private static final int WIDE_VIDEO_HEIGHT = 540;
    // The open Duo: the picture lies on its side and the controls stand in a rail by the right edge.
    private static final float RAIL = 80, RAIL_ZOOM_Y = 88, RAIL_SHUTTER_Y = Phone.H / 2f, RAIL_MODE_Y = 300;

    private static CameraApp instance;
    private static final LiveTexture LIVE = new LiveTexture(UPhone.id("camera_live"));

    /** The viewfinder's moving picture, for the phone held in the hand. */
    public static LiveTexture live() {
        return LIVE;
    }
    private static volatile boolean livePending;
    private static long liveAt;
    private static final float[] ZOOMS = {0.5f, 1, 2, 3};
    private static float zoom = 1;
    private static int filter;

    private Gallery.Photo last;
    private boolean saving, videoMode, photoWanted;
    private Recording recording;
    private long flashAt;

    public CameraApp() {
        super("camera");
        instance = this;
    }

    /** Width over height of the picture; on the open Duo the shapes lie on their side, like its screen. */
    private static float aspect() {
        return Ui.broad() ? 1 / SHAPES[shape] : SHAPES[shape];
    }

    // Where the controls stand, for drawing and for taps.

    private static float shutterX() {
        return Ui.broad() ? Phone.W - RAIL / 2 : Phone.W / 2f;
    }

    private static float shutterY() {
        return Ui.broad() ? RAIL_SHUTTER_Y : SHUTTER_Y;
    }

    private static float shapeX() {
        return Ui.broad() ? shutterX() - 28 : Phone.W / 2f - 62;
    }

    private static float filterX() {
        return Ui.broad() ? shutterX() - 28 : Phone.W / 2f + 6;
    }

    private static float filterY() {
        return Ui.broad() ? TOP_Y + 20 : TOP_Y;
    }

    private static float zoomX(int i) {
        return Ui.broad() ? shutterX() : Phone.W / 2f + (i - 1.5f) * 28;
    }

    private static float zoomY(int i) {
        return Ui.broad() ? RAIL_ZOOM_Y + i * 26 : ZOOM_Y;
    }

    private static float flipX() {
        return Ui.broad() ? shutterX() : Phone.W - 25;
    }

    private static float flipY() {
        return Ui.broad() ? RAIL_SHUTTER_Y + 56 : MODE_Y;
    }

    private static float thumbX() {
        return Ui.broad() ? shutterX() - 15 : 10;
    }

    private static float thumbY() {
        return Ui.broad() ? Phone.H - 56 : MODE_Y - 15;
    }

    /** How much the picture is cut down; 0.5x cuts nothing, it widens the view instead ({@link #wide}). */
    private static float crop() {
        return Math.max(1, zoom);
    }

    /** At 0.5x the camera needs more of the world than the game draws, so the game's view is widened meanwhile. */
    public static boolean wide() {
        CameraApp c = instance;
        if (c == null || zoom >= 1) return false;
        Phone p = Phone.INSTANCE;
        return c.recording != null || c.photoWanted || p.isOut() && !p.locked() && p.app() == c && p.onScreen();
    }

    public static boolean recording() {
        return instance != null && instance.recording != null;
    }

    /** Stops a recording from anywhere (the phone key). */
    public static void stopRecording() {
        if (instance != null) instance.stop();
    }

    private void flip() {
        Selfie.flip(this);
    }

    @Override
    public void hidden() {
        stop();
        photoWanted = false;
        Selfie.release(this);
    }

    /** Called by the game when the world is drawn and nothing else is yet. */
    public static void worldDrawn() {
        CameraApp c = instance;
        if (c == null || Minecraft.getInstance().level == null) return;
        if (c.photoWanted) {
            c.photoWanted = false;
            float aspect = aspect(), z = crop();
            int f = filter;
            Frames.grab(false, img -> Frames.WORKER.execute(() -> c.develop(img, aspect, z, f)));
            return;
        }
        long now = System.nanoTime();
        if (c.recording != null) {
            c.recording.capture(now); // its frames feed the viewfinder too
            return;
        }
        Phone p = Phone.INSTANCE;
        if (!p.isOut() || !p.shows(c) || !p.onScreen() || livePending || now - liveAt < 45_000_000) return;
        liveAt = now;
        livePending = true;
        float aspect = aspect(), z = crop();
        int f = filter;
        Frames.grab(true, img -> Frames.WORKER.execute(() -> {
            try (img) {
                NativeImage small = Frames.cut(img, aspect, z, LIVE_HEIGHT);
                tone(small, f);
                LIVE.offer(small);
            } finally {
                livePending = false;
            }
        }));
    }

    /** A photo: cut and filtered off the game's thread, then saved. */
    private void develop(NativeImage img, float aspect, float z, int f) {
        NativeImage cut;
        try (img) {
            cut = Frames.cut(img, aspect, z, 4096);
            tone(cut, f);
        }
        Minecraft.getInstance().execute(() -> {
            flashAt = System.currentTimeMillis();
            Phone.sound(SoundEvents.UI_BUTTON_CLICK.value(), 2f, 0.5f);
            Phone.sound(SoundEvents.VAULT_CLOSE_SHUTTER, 1.8f, 0.6f);
            Gallery.save(cut, p -> {
                saving = false;
                if (p != null) last = p;
            });
        });
    }

    private static void tone(NativeImage img, int f) {
        if (f == 0) return;
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getPixels();
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) img.setPixel(x, y, tone(px[y * w + x], f));
    }

    private static int tone(int argb, int f) {
        int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255;
        int y = (int) (0.3f * r + 0.59f * g + 0.11f * b);
        switch (f) {
            case 1 -> r = g = b = y;
            case 2 -> {
                r = Math.min(255, (int) (r * 1.1f + 10));
                b = (int) (b * 0.8f);
            }
            case 3 -> {
                b = Math.min(255, (int) (b * 1.15f + 8));
                r = (int) (r * 0.86f);
            }
            case 4 -> {
                r = clamp(y + (r - y) * 1.6f);
                g = clamp(y + (g - y) * 1.6f);
                b = clamp(y + (b - y) * 1.6f);
            }
            default -> {
            }
        }
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static int clamp(float v) {
        return Math.max(0, Math.min(255, (int) v));
    }

    /** One video being recorded. Frames are compressed and written on the worker thread. */
    private static final class Recording {
        final long start = System.nanoTime();
        final Path part = Gallery.folder().resolve("uphone_recording_" + System.currentTimeMillis() + ".avi.part");
        final float aspect = aspect();
        private final AtomicInteger waiting = new AtomicInteger();
        private long nextSlot;
        private volatile boolean stopped;
        // Worker thread only.
        private Avi.Writer writer;
        private NativeImage poster;
        private byte[] previous;
        private int width, height;

        void capture(long now) {
            long slot = (now - start) * FPS / 1_000_000_000L;
            if (slot < nextSlot || waiting.get() > 3) return;
            nextSlot = slot + 1;
            waiting.incrementAndGet();
            float z = crop();
            int f = filter;
            Frames.grab(true, img -> Frames.WORKER.execute(() -> add(img, slot, z, f)));
        }

        private void add(NativeImage img, long slot, float z, int f) {
            try (img) {
                if (stopped) return;
                NativeImage frame;
                if (writer == null) {
                    frame = Frames.cut(img, aspect, 1, aspect > 1 ? WIDE_VIDEO_HEIGHT : VIDEO_HEIGHT);
                    width = frame.getWidth();
                    height = frame.getHeight();
                    if (z != 1) {
                        frame.close();
                        frame = Frames.cutTo(img, aspect, z, width, height);
                    }
                    writer = new Avi.Writer(part, width, height, FPS);
                } else {
                    frame = Frames.cutTo(img, aspect, z, width, height);
                }
                try (NativeImage done = frame) {
                    tone(done, f);
                    byte[] jpeg = Frames.jpeg(done, 0.85f);
                    // A slow moment repeats the last picture, so the video keeps real time.
                    while (previous != null && writer.frames() < slot) writer.frame(previous);
                    writer.frame(jpeg);
                    previous = jpeg;
                    if (poster == null) poster = Frames.cutTo(done, aspect, 1, width, height);
                    LIVE.offer(Frames.cut(done, aspect, 1, LIVE_HEIGHT));
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not record a video frame", e);
            } finally {
                waiting.decrementAndGet();
            }
        }

        /** Worker thread, after every queued frame: closes the file and returns the first picture, or null. */
        NativeImage finish() {
            stopped = true;
            try {
                if (writer != null) writer.close();
            } catch (IOException e) {
                UPhone.LOG.warn("Could not finish the video {}", part, e);
            }
            return poster;
        }
    }

    @Override
    public boolean dark() {
        return true;
    }

    @Override
    public int background() {
        return 0xFF000000;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        boolean broad = Ui.broad();
        // Viewfinder: the live picture, in the chosen shape.
        float aspect = recording != null ? recording.aspect : aspect();
        float bw = w, bh = w / aspect, bx = 0, by = SHAPE_Y[shape];
        float mid = w / 2f; // of the picture
        if (broad) { // as large as fits beside the rail, across both halves
            float across = w - RAIL, down = Phone.H - Phone.STATUS - 14;
            bw = Math.min(across, down * aspect);
            bh = bw / aspect;
            bx = (across - bw) / 2;
            by = Phone.STATUS + (down - bh) / 2;
            mid = across / 2;
        }
        Draw.rect(g, bx, by, bw, bh, 0xFF101012);
        if (LIVE.ready()) Draw.image(g, LIVE.id, bx, by, bw, bh, LIVE.width(), LIVE.height());
        for (int i = 1; i < 3; i++) {
            Draw.rect(g, bx + bw * i / 3f, by, 0.5f, bh, 0x33FFFFFF);
            Draw.rect(g, bx, by + bh * i / 3f, bw, 0.5f, 0x33FFFFFF);
        }

        if (recording != null) {
            long s = (System.nanoTime() - recording.start) / 1_000_000_000L;
            String time = String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
            Draw.roundRect(g, mid - 28, TOP_Y, 56, 14, 7, 0xCC000000);
            if (System.currentTimeMillis() % 1000 < 600) Draw.circle(g, mid - 18, TOP_Y + 7, 3.5f, 0xFFFF3B30);
            Draw.centered(g, time, mid + 5, TOP_Y + 3, 0xFFFFFFFF);
            if (!phone.touching()) {
                String hint = tr("uphone.camera.stop_hint", UPhone.openKey.getTranslatedKeyMessage().getString());
                Draw.roundRect(g, mid - 60, TOP_Y + 18, 120, 14, 7, 0x99000000);
                Draw.centered(g, hint, mid, TOP_Y + 21, 0xFFFFFFFF);
            }
        } else {
            // Top tools: picture shape and filter.
            Draw.roundRect(g, shapeX(), TOP_Y, 56, 14, 7, 0x99000000);
            Draw.centered(g, SHAPE_NAMES[shape], shapeX() + 28, TOP_Y + 3, 0xFFFFFFFF);
            Draw.roundRect(g, filterX(), filterY(), 56, 14, 7, filter == 0 ? 0x99000000 : 0xFFFFD60A);
            Draw.centered(g, tr("uphone.camera.filter." + filter), filterX() + 28, filterY() + 3, filter == 0 ? 0xFFFFFFFF : 0xFF000000);
        }

        // Zoom, over the picture: the chosen one sits in a dark disc.
        for (int i = 0; i < ZOOMS.length; i++) {
            float cx = zoomX(i), cy = zoomY(i);
            boolean on = zoom == ZOOMS[i];
            if (on) Draw.circle(g, cx, cy + 9, 12, 0xAA2A2A2C);
            String name = ZOOMS[i] < 1 ? (on ? "0.5" : ".5") : (int) ZOOMS[i] + (on ? "x" : "");
            Draw.centered(g, name, cx, cy + 5, on ? 0xFFFFD60A : 0xFFFFFFFF);
        }

        // Shutter.
        float cx = shutterX(), cy = shutterY();
        boolean hover = Math.hypot(mx - cx, my - cy) < 26;
        Draw.circle(g, cx, cy, 26, 0xFFB8B8BC);
        Draw.circle(g, cx, cy, 24, 0xFF000000);
        int inner = videoMode ? 0xFFFF3B30 : 0xFFFFFFFF;
        if (recording != null) Draw.roundRect(g, cx - 10, cy - 10, 20, 20, 5, inner);
        else Draw.circle(g, cx, cy, 21, saving ? 0xFF8A8A8E : hover ? Draw.mix(inner, 0xFF888888, 0.15f) : inner);

        // Mode row: the last picture, the mode switch, the selfie switch.
        float tx = thumbX(), ty = thumbY();
        Draw.roundRect(g, tx - 0.5f, ty - 0.5f, 31, 31, 8, 0xFF3A3A3C);
        if (last != null && last.tex != null) {
            float s = Math.min(last.w, last.h);
            Draw.region(g, last.tex, tx, ty, 30, 30, (int) ((last.w - s) / 2), (int) ((last.h - s) / 2), (int) s, (int) s, last.w, last.h, 0xFFFFFFFF);
            Draw.cornerMask(g, tx, ty, 30, 30, 7, 0xFF000000);
        }
        String video = tr("uphone.camera.video").toUpperCase(Phone.locale());
        String photo = tr("uphone.camera.photo").toUpperCase(Phone.locale());
        int videoInk = videoMode ? 0xFFFFD60A : 0xFFBBBBBF, photoInk = videoMode ? 0xFFBBBBBF : 0xFFFFD60A;
        if (broad) { // one over the other in the rail
            Draw.roundRect(g, cx - 32, RAIL_MODE_Y, 64, 48, 14, 0xFF1C1C1E);
            Draw.roundRect(g, cx - 30, videoMode ? RAIL_MODE_Y + 2 : RAIL_MODE_Y + 24, 60, 22, 11, 0xFF3A3A3C);
            Draw.centered(g, video, cx, RAIL_MODE_Y + 9, videoInk);
            Draw.centered(g, photo, cx, RAIL_MODE_Y + 31, photoInk);
        } else {
            Draw.roundRect(g, 48, MODE_Y - 14, 104, 28, 14, 0xFF1C1C1E);
            Draw.roundRect(g, videoMode ? 50 : 100, MODE_Y - 12, 50, 24, 12, 0xFF3A3A3C);
            Draw.centered(g, video, 75, MODE_Y - 4, videoInk);
            Draw.centered(g, photo, 125, MODE_Y - 4, photoInk);
        }
        float sx = flipX(), sy = flipY();
        boolean front = Selfie.local();
        Draw.circle(g, sx, sy, 15, front ? 0xFFFFD60A : 0xFF2A2A2C);
        int ink = front ? 0xFF000000 : 0xFFFFFFFF;
        Draw.circle(g, sx, sy - 4, 4.2f, ink);
        Draw.roundRect(g, sx - 7.5f, sy + 2, 15, 7.5f, 3.7f, ink);

        long age = System.currentTimeMillis() - flashAt;
        if (age < 350) Draw.rect(g, 0, 0, w, Phone.H, Draw.withAlpha(0xFFFFFF, 1 - age / 350f));
    }

    @Override
    public boolean click(double mx, double my) {
        for (int i = 0; i < ZOOMS.length; i++) {
            if (Draw.inside(mx, my, zoomX(i) - 13, zoomY(i) - 3, 26, 24)) {
                zoom = ZOOMS[i];
                phone.click();
                return true;
            }
        }
        if (recording == null && Draw.inside(mx, my, shapeX(), TOP_Y, 56, 14)) {
            shape = (shape + 1) % SHAPES.length;
            phone.click();
            return true;
        }
        if (recording == null && Draw.inside(mx, my, filterX(), filterY(), 56, 14)) {
            filter = (filter + 1) % FILTERS;
            phone.click();
            return true;
        }
        if (Math.hypot(mx - flipX(), my - flipY()) < 17) {
            flip();
            phone.click();
            return true;
        }
        if (Math.hypot(mx - shutterX(), my - shutterY()) < 28) {
            if (recording != null) stop();
            else if (videoMode) record();
            else shoot();
            return true;
        }
        boolean broad = Ui.broad();
        if (recording == null && (broad ? Draw.inside(mx, my, shutterX() - 32, RAIL_MODE_Y, 64, 48)
                : Draw.inside(mx, my, 48, MODE_Y - 14, 104, 28))) {
            videoMode = broad ? my < RAIL_MODE_Y + 24 : mx < 100;
            phone.click();
            return true;
        }
        if (recording == null && last != null && Draw.inside(mx, my, thumbX(), thumbY(), 30, 30)) {
            ((PhotosApp) Apps.PHOTOS).show(last);
            // The phone's own units start elsewhere than the wide screen's: there it grows from the middle.
            phone.openApp(Apps.PHOTOS, broad ? null : new float[]{10, MODE_Y - 15, 30, 30});
            return true;
        }
        return false;
    }

    private void record() {
        if (recording != null || saving) return;
        recording = new Recording();
        phone.touch(false); // the cursor goes away, so the player can look around while filming
        Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 2f, 0.4f);
    }

    private void stop() {
        Recording r = recording;
        if (r == null) return;
        recording = null;
        saving = true;
        flashAt = System.currentTimeMillis();
        Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 1.2f, 0.4f);
        Frames.WORKER.execute(() -> {
            NativeImage first = r.finish();
            Minecraft.getInstance().execute(() -> {
                if (first == null) {
                    saving = false;
                    return;
                }
                Gallery.save(first, png -> {
                    try {
                        Files.move(r.part, Gallery.aviOf(png), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        UPhone.LOG.warn("Could not name the video {}", r.part, e);
                    }
                }, p -> {
                    saving = false;
                    if (p != null) last = p;
                });
            });
        });
    }

    private void shoot() {
        if (recording != null || saving) return;
        saving = true;
        photoWanted = true;
    }

    @Override
    public void backgroundTick() {
        if (recording != null && (System.nanoTime() - recording.start) / 1_000_000_000L >= MAX_SECONDS) stop();
    }
}
