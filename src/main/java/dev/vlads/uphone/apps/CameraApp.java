package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.ui.Selfie;
import dev.vlads.uphone.video.Avi;
import dev.vlads.uphone.video.Clip;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.Masks;
import dev.vlads.uphone.video.LiveTexture;
import dev.vlads.uphone.video.Soundtrack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.sounds.SoundEvents;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.List;
import java.util.function.Consumer;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The camera. It takes its pictures from the world as the game has just drawn it, so the phone, the hand and the
 * HUD are never in them, and the viewfinder stays live while the phone is held low. Photos are PNG files and
 * videos are AVI files in the game's screenshots folder, with the sounds of the world and, unless switched off, the
 * player's microphone.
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
    /** The mask of the video camera in Tik-Tak: an index into {@link Masks#IDS}, kept for the next time. */
    private static int loopMask;
    private static final float MASK_STEP = 29;
    private float maskSlide;
    private double maskPress = Double.NaN;
    private int maskFrom;
    private boolean maskDragged;
    private long maskNamed;

    /** Seconds before the shutter fires, pictures in one go, and seconds between those of a time-lapse. */
    private static final int[] TIMERS = {0, 3, 10}, BURSTS = {1, 5, 10}, EVERY = {2, 5, 10, 30};
    private static int timer, burst, every = 1;
    private boolean lapseMode;
    private Timelapse lapse;
    /** When the countdown ends, 0 while there is none; the seconds it last beeped at. */
    private long countUntil, beeped;
    private int burstLeft;

    private Gallery.Photo last;
    private boolean saving, videoMode, photoWanted;
    private Recording recording;
    private long flashAt;
    /** Set while the camera films a loop: given the video's poster file once saved; the video lies beside it, at most {@link Clip#LOOP_SECONDS} seconds long. */
    private Consumer<Path> loopDone;
    /** The app the camera is drawn in: itself, or Loops while it films a video of its own. */
    private App host = this;
    private boolean loopSaved, savedVideo, savedLapse;
    private int savedShape;

    public CameraApp() {
        super("camera");
        instance = this;
    }

    /**
     * The next time the camera opens it films a loop for the Loops app: video mode, a tall picture, ten seconds at
     * the most; the saved video's poster file goes to {@code done}. Whatever is not used is forgotten when the camera closes.
     */
    public void forLoop(Consumer<Path> done) {
        if (!loopSaved) { // the player's own settings come back when the loop is done
            loopSaved = true;
            savedShape = shape;
            savedVideo = videoMode;
            savedLapse = lapseMode;
        }
        loopDone = done;
        shape = 1;
    }

    /** Opens the camera as a page of another app, to film a loop there; that app passes on drawing and taps. */
    void embed(Phone phone, App in, Consumer<Path> done) {
        forLoop(done);
        open(phone);
        host = in;
        if (loopMask != 0 && !Selfie.local()) flip(); // the mask of last time is for a face too
    }

    /** Seconds since the video began, or less than 0 when none is being filmed. */
    float filmed() {
        return recording == null ? -1 : (System.nanoTime() - recording.start) / 1e9f;
    }

    /** A film page of another app is still waiting: for the shutter, or for the video to be written down. */
    boolean busy() {
        return loopDone != null || saving;
    }

    /** The loop session is over: the camera is as the player left it. */
    private void endLoop() {
        loopDone = null;
        if (!loopSaved) return;
        loopSaved = false;
        shape = savedShape;
        videoMode = savedVideo;
        lapseMode = savedLapse;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        host = this;
        if (loopDone != null) {
            videoMode = true;
            lapseMode = false;
        }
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

    private static float micX() {
        return Ui.broad() ? shutterX() : Phone.W - 18;
    }

    private static float micY() {
        return Ui.broad() ? Phone.H - 71 : TOP_Y + 7;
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
        return c.recording != null || c.lapse != null || c.photoWanted || p.isOut() && !p.locked() && p.app() == c.host && p.onScreen();
    }

    public static boolean recording() {
        return instance != null && instance.recording != null;
    }

    /** The phone on the wall starts a video of what the game's camera sees now; false if it is busy. */
    public static boolean wallRecord() {
        CameraApp c = instance;
        if (c == null || c.recording != null || c.saving || c.loopDone != null) return false;
        c.record();
        return c.recording != null;
    }

    /** The phone on the wall takes a photo of what the game's camera sees now; false if it is busy. */
    public static boolean wallPhoto() {
        CameraApp c = instance;
        if (c == null || c.recording != null || c.saving || c.photoWanted) return false;
        c.burstLeft = 0;
        c.shoot();
        return c.photoWanted;
    }

    /** A photo is asked for and not yet taken. */
    public static boolean photoPending() {
        return instance != null && instance.photoWanted;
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
        endLoop(); // a recording that was stopped has taken its target already
        photoWanted = false;
        countUntil = 0;
        burstLeft = 0;
        Selfie.release(this);
    }

    /** Called by the game when the world is drawn and nothing else is yet. */
    public static void worldDrawn(CameraRenderState camera) {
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
        if (c.lapse != null) c.lapse.capture(now);
        if (c.recording != null) {
            // Its frames feed the viewfinder too; the mask is placed only for those that are kept.
            if (c.recording.due(now)) c.recording.capture(now, c.stickers(camera));
            return;
        }
        Phone p = Phone.INSTANCE;
        if (!p.isOut() || !p.shows(c.host) || !p.onScreen() || livePending || now - liveAt < 45_000_000) return;
        liveAt = now;
        livePending = true;
        float aspect = aspect(), z = crop();
        int f = filter;
        List<Masks.Sticker> stickers = c.stickers(camera);
        Frames.grab(true, img -> Frames.WORKER.execute(() -> {
            try (img) {
                Masks.paint(img, stickers);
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
            Phone.sound(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.5f);
            Phone.sound(SoundEvents.VAULT_CLOSE_SHUTTER, 1.3f, 0.6f);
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
        final Soundtrack sound = Soundtrack.start(PhoneConfig.get().videoMic);
        private final AtomicInteger waiting = new AtomicInteger();
        private long nextSlot;
        private volatile boolean stopped;
        // Worker thread only.
        private Avi.Writer writer;
        private NativeImage poster;
        private byte[] previous;
        private int width, height;

        /** Whether a frame of the video is wanted now and the worker has room for it. */
        boolean due(long now) {
            return (now - start) * FPS / 1_000_000_000L >= nextSlot && waiting.get() <= 3;
        }

        void capture(long now, List<Masks.Sticker> stickers) {
            long slot = (now - start) * FPS / 1_000_000_000L;
            nextSlot = slot + 1;
            waiting.incrementAndGet();
            float z = crop();
            int f = filter;
            Frames.grab(true, img -> Frames.WORKER.execute(() -> add(img, slot, z, f, stickers)));
        }

        private void add(NativeImage img, long slot, float z, int f, List<Masks.Sticker> stickers) {
            try (img) {
                if (stopped) return;
                Masks.paint(img, stickers);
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
                if (writer != null) {
                    try {
                        writer.sound(sound.mix((int) ((long) writer.frames() * Soundtrack.RATE / FPS)));
                    } catch (RuntimeException e) { // a video without sound is better than none
                        UPhone.LOG.warn("Could not mix the sound of {}", part, e);
                    }
                    writer.close();
                }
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
            if (loopDone != null) time += " / 0:" + Clip.LOOP_SECONDS;
            float pillW = loopDone != null ? 84 : 56;
            Draw.roundRect(g, mid - pillW / 2, TOP_Y, pillW, 14, 7, 0xCC000000);
            if (System.currentTimeMillis() % 1000 < 600) Draw.circle(g, mid - pillW / 2 + 10, TOP_Y + 7, 3.5f, 0xFFFF3B30);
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
            if (loopDone != null) {
                String note = Draw.fit(tr("uphone.camera.loop_hint", Clip.LOOP_SECONDS), w - 20);
                float nw = Draw.font().width(note) + 14;
                Draw.roundRect(g, mid - nw / 2, TOP_Y + 18, nw, 14, 7, 0xFFFFD60A);
                Draw.centered(g, note, mid, TOP_Y + 21, 0xFF000000);
            }
        }

        if (videoMode) microphone(g);

        // The timer, and beside it the burst or the time-lapse's pace.
        if (recording == null) {
            pill(g, extraX(0), extraY(0), TIMERS[timer] == 0 ? "⌚" : TIMERS[timer] + "s", TIMERS[timer] != 0);
            if (lapseMode) pill(g, extraX(1), extraY(1), EVERY[every] + "s", true);
            else if (!videoMode) pill(g, extraX(1), extraY(1), "×" + BURSTS[burst], burst != 0);
        }
        if (lapse != null) {
            Draw.roundRect(g, mid - 34, TOP_Y + 18, 68, 14, 7, 0xCC000000);
            Draw.centered(g, "● " + lapse.frames + "/" + Timelapse.MOST, mid, TOP_Y + 21, 0xFFFF453A);
        }
        if (countUntil != 0) {
            long left = Math.max(1, (countUntil - System.nanoTime()) / 1_000_000_000L + 1);
            Draw.centered(g, String.valueOf(left), mid, Phone.H / 2f - 30, 5, 0xFFFFFFFF);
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
        int inner = videoMode || lapseMode ? 0xFFFF3B30 : 0xFFFFFFFF;
        if (recording != null || lapse != null && lapseMode) Draw.roundRect(g, cx - 10, cy - 10, 20, 20, 5, inner);
        else Draw.circle(g, cx, cy, 21, saving ? Ui.SECONDARY : hover ? Draw.mix(inner, 0xFF888888, 0.15f) : inner);

        // Mode row: the last picture, the mode switch, the selfie switch.
        float tx = thumbX(), ty = thumbY();
        boolean masks = loopDone != null;
        if (masks) {
            if (recording == null) maskRow(g);
        } else {
        Draw.roundRect(g, tx - 0.5f, ty - 0.5f, 31, 31, 8, 0xFF3A3A3C);
        if (last != null && last.tex != null) {
            float s = Math.min(last.w, last.h);
            Draw.region(g, last.tex, tx, ty, 30, 30, (int) ((last.w - s) / 2), (int) ((last.h - s) / 2), (int) s, (int) s, last.w, last.h, 0xFFFFFFFF);
            Draw.cornerMask(g, tx, ty, 30, 30, 7, 0xFF000000);
        }
        String[] modes = {tr("uphone.camera.video"), tr("uphone.camera.photo"), tr("uphone.camera.lapse")};
        int on = videoMode ? 0 : lapseMode ? 2 : 1;
        if (broad) { // one over the other in the rail
            Draw.roundRect(g, cx - 32, RAIL_MODE_Y, 64, 66, 14, 0xFF1C1C1E);
            Draw.roundRect(g, cx - 30, RAIL_MODE_Y + 2 + on * 21, 60, 20, 10, 0xFF3A3A3C);
        } else {
            Draw.roundRect(g, 44, MODE_Y - 14, 112, 28, 14, 0xFF1C1C1E);
            Draw.roundRect(g, 46 + on * 36, MODE_Y - 12, 36, 24, 12, 0xFF3A3A3C);
        }
        for (int i = 0; i < 3; i++) {
            String name = Draw.fit(modes[i].toUpperCase(Phone.locale()), broad ? 58 : 36);
            int ink2 = i == on ? 0xFFFFD60A : 0xFFBBBBBF;
            if (broad) Draw.centered(g, name, cx, RAIL_MODE_Y + 8 + i * 21, ink2);
            else Draw.centered(g, name, 64 + i * 36, MODE_Y - 4, ink2);
        }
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

    /** The masks of the game's thread for this frame: none outside Tik-Tak's camera. */
    private List<Masks.Sticker> stickers(CameraRenderState camera) {
        return loopDone == null ? List.of() : Masks.snapshot(Masks.IDS.get(loopMask), camera);
    }

    private static float maskMid() {
        return Ui.broad() ? (Phone.W - RAIL) / 2f : (Phone.W - 36) / 2f;
    }

    private static float maskY() {
        return Ui.broad() ? Phone.H - 26 : MODE_Y - 5; // clear of Android's buttons
    }

    private static boolean onMasks(double mx, double my) {
        return Math.abs(my - maskY()) < 15 && Math.abs(mx - maskMid()) < (Phone.W - (Ui.broad() ? RAIL : 36)) / 2f - 4;
    }

    private void maskRow(GuiGraphicsExtractor g) {
        float mid = maskMid(), y = maskY(), reach = (Phone.W - (Ui.broad() ? RAIL : 36)) / 2f - 14;
        maskSlide += (loopMask - maskSlide) * 0.3f;
        for (int i = 0; i < Masks.IDS.size(); i++) {
            float cx = mid + (i - maskSlide) * MASK_STEP;
            if (Math.abs(cx - mid) > reach) continue;
            if (i == loopMask) Draw.circle(g, cx, y, 14, 0xFFFFFFFF);
            Draw.circle(g, cx, y, 12.5f, i == loopMask ? 0xFF3A3A3C : 0xAA1C1C1E);
            if (i == 0) Draw.centered(g, "∅", cx + 0.5f, y - 4, 0xFFFFFFFF);
            else Draw.image(g, PhoneModel.smooth(UPhone.id("textures/mask/icon_" + Masks.IDS.get(i) + ".png")),
                    cx - 11, y - 11, 22, 22, 64, 64);
        }
        if (System.currentTimeMillis() - maskNamed < 1500) {
            String name = tr("uphone.mask." + (loopMask == 0 ? "none" : Masks.IDS.get(loopMask)));
            float w = Draw.font().width(name) + 12;
            Draw.roundRect(g, mid - w / 2, TOP_Y + 36, w, 14, 7, 0x99000000);
            Draw.centered(g, name, mid, TOP_Y + 39, 0xFFFFFFFF);
        }
    }

    private void chooseMask(int i) {
        int to = Math.max(0, Math.min(Masks.IDS.size() - 1, i));
        if (to == loopMask) return;
        loopMask = to;
        maskNamed = System.currentTimeMillis();
        if (to != 0 && !Selfie.local()) flip(); // a mask is for a face: the camera looks back
        phone.click();
    }

    @Override
    public void drag(double mx, double my) {
        if (Double.isNaN(maskPress) || Math.abs(mx - maskPress) <= 6 && !maskDragged) return;
        maskDragged = true;
        chooseMask(maskFrom - (int) Math.round((mx - maskPress) / MASK_STEP));
    }

    @Override
    public void release(double mx, double my) {
        if (Double.isNaN(maskPress)) return;
        if (!maskDragged) chooseMask(loopMask + (int) Math.round((maskPress - maskMid()) / MASK_STEP));
        maskPress = Double.NaN;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (loopDone == null || recording != null) return false;
        chooseMask(loopMask - (int) Math.signum(amount));
        return true;
    }

    private static void pill(GuiGraphicsExtractor g, float x, float y, String label, boolean on) {
        Draw.roundRect(g, x, y, 24, 14, 7, on ? 0xFFFFD60A : 0x99000000);
        Draw.centered(g, label, x + 12, y + 3, on ? 0xFF000000 : 0xFFFFFFFF);
    }

    /** The timer (0) and the burst or pace (1): at the ends of the top row, or at the left of the wide screen. */
    private static float extraX(int i) {
        return Ui.broad() || i == 0 ? 6 : Phone.W - 30;
    }

    private static float extraY(int i) {
        return Ui.broad() ? TOP_Y + i * 20 : TOP_Y;
    }

    /** Whether the voice goes into the video: yellow when it does, struck through when not. */
    private static void microphone(GuiGraphicsExtractor g) {
        boolean on = PhoneConfig.get().videoMic;
        float x = micX(), y = micY();
        int ink = on ? 0xFF000000 : 0xFFFFFFFF;
        Draw.circle(g, x, y, 9, on ? 0xFFFFD60A : 0x99000000);
        Draw.roundRect(g, x - 2, y - 6, 4, 8, 2, ink);
        Draw.rect(g, x - 4, y - 1, 1, 4, ink);
        Draw.rect(g, x + 3, y - 1, 1, 4, ink);
        Draw.rect(g, x - 4, y + 3, 8, 1, ink);
        Draw.rect(g, x - 0.5f, y + 4, 1, 2, ink);
        if (!on) for (float i = -6; i <= 6; i += 0.5f) Draw.rect(g, x + i - 0.75f, y + i - 0.75f, 1.5f, 1.5f, 0xFFFF3B30);
    }

    @Override
    public boolean click(double mx, double my) {
        maskPress = Double.NaN;
        if (loopDone != null && recording == null && onMasks(mx, my)) {
            maskPress = mx;
            maskFrom = loopMask;
            maskDragged = false;
            return true;
        }
        if (recording == null && Draw.inside(mx, my, extraX(0), extraY(0), 24, 14)) {
            timer = (timer + 1) % TIMERS.length;
            phone.click();
            return true;
        }
        if (recording == null && !videoMode && Draw.inside(mx, my, extraX(1), extraY(1), 24, 14)) {
            if (lapseMode) every = (every + 1) % EVERY.length;
            else burst = (burst + 1) % BURSTS.length;
            phone.click();
            return true;
        }
        if (videoMode && recording == null && Math.hypot(mx - micX(), my - micY()) < 11) {
            PhoneConfig cfg = PhoneConfig.get();
            cfg.videoMic = !cfg.videoMic;
            cfg.save();
            phone.click();
            return true;
        }
        for (int i = 0; i < ZOOMS.length; i++) {
            if (Draw.inside(mx, my, zoomX(i) - 13, zoomY(i) - 3, 26, 24)) {
                zoom = ZOOMS[i];
                phone.click();
                return true;
            }
        }
        if (recording == null && loopDone == null && Draw.inside(mx, my, shapeX(), TOP_Y, 56, 14)) {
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
            if (countUntil != 0) countUntil = 0; // a second tap calls it off
            else if (recording != null) stop();
            else if (lapseMode && lapse != null) finishLapse();
            else if (TIMERS[timer] > 0) {
                countUntil = System.nanoTime() + TIMERS[timer] * 1_000_000_000L;
                beeped = 0;
                phone.click();
            } else fire();
            return true;
        }
        boolean broad = Ui.broad();
        if (recording == null && loopDone == null && (broad ? Draw.inside(mx, my, shutterX() - 32, RAIL_MODE_Y, 64, 66)
                : Draw.inside(mx, my, 44, MODE_Y - 14, 112, 28))) {
            int mode = Math.max(0, Math.min(2, broad ? (int) ((my - RAIL_MODE_Y - 2) / 21) : (int) ((mx - 46) / 36)));
            videoMode = mode == 0;
            lapseMode = mode == 2;
            countUntil = 0;
            phone.click();
            return true;
        }
        if (recording == null && loopDone == null && last != null && Draw.inside(mx, my, thumbX(), thumbY(), 30, 30)) {
            ((PhotosApp) Apps.PHOTOS).show(last);
            // The phone's own units start elsewhere than the wide screen's: there it grows from the middle.
            phone.openApp(Apps.PHOTOS, broad ? null : new float[]{10, MODE_Y - 15, 30, 30});
            return true;
        }
        return false;
    }

    private void record() {
        if (recording != null || saving) return;
        if (host != this && loopDone == null) return; // the embedded camera only films the loop it was opened for
        recording = new Recording();
        if (phone != null) phone.touch(false); // the cursor goes away, so the player can look around while filming
        Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 1f, 0.4f);
    }

    private void stop() {
        Recording r = recording;
        if (r == null) return;
        recording = null;
        Consumer<Path> target = loopDone;
        endLoop();
        if (target != null) Selfie.release(this); // a mask may have turned the view round
        r.sound.stop();
        saving = true;
        flashAt = System.currentTimeMillis();
        Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 0.6f, 0.4f);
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
                    if (p != null && target != null) target.accept(p.file);
                });
            });
        });
    }

    /** The shutter, once any countdown is over. */
    private void fire() {
        if (videoMode) {
            record();
        } else if (lapseMode) {
            if (lapse == null) lapse = new Timelapse(aspect(), crop(), EVERY[every]);
            Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 1f, 0.4f);
        } else {
            burstLeft = BURSTS[burst] - 1;
            shoot();
        }
    }

    private void finishLapse() {
        Timelapse done = lapse;
        if (done == null) return;
        lapse = null;
        Phone.sound(SoundEvents.NOTE_BLOCK_BELL.value(), 0.6f, 0.4f);
        Frames.WORKER.execute(() -> {
            NativeImage first = done.finish();
            Minecraft.getInstance().execute(() -> {
                if (first == null) return;
                Gallery.save(first, png -> {
                    try {
                        Files.move(done.part, Gallery.gifOf(png), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        UPhone.LOG.warn("Could not name the time-lapse {}", done.part, e);
                    }
                }, p -> {
                    if (p != null) last = p;
                    dev.vlads.uphone.ui.Banner.notify(Apps.CAMERA, title(), tr("uphone.camera.lapse_saved", done.frames));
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
        if (lapse != null && (lapse.frames >= Timelapse.MOST || Minecraft.getInstance().level == null)) finishLapse();
        if (countUntil != 0) {
            long left = countUntil - System.nanoTime();
            if (left <= 0) {
                countUntil = 0;
                fire();
            } else if (left / 1_000_000_000L + 1 != beeped) {
                beeped = left / 1_000_000_000L + 1;
                Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 1.6f, 0.4f);
            }
        }
        if (burstLeft > 0 && !saving && !photoWanted) {
            burstLeft--;
            shoot();
        }
        if (recording == null) return;
        recording.sound.tick();
        if ((System.nanoTime() - recording.start) / 1_000_000_000L >= (loopDone != null ? Clip.LOOP_SECONDS : MAX_SECONDS)) stop();
    }
}
