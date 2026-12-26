package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.video.Avi;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;

/**
 * A short recording of the screen for a bug report: the whole game, or the phone's display alone, with everything that
 * is drawn over the world. Ten seconds at the most, without sound; it lands in the gallery like any video.
 */
public final class BugRecorder {
    static final int FPS = 8, SECONDS = 10;
    private static Take take;
    private static boolean saving;

    private BugRecorder() {
    }

    static boolean recording() {
        return take != null;
    }

    static boolean busy() {
        return take != null || saving;
    }

    static int left() {
        return take == null ? 0 : (int) Math.ceil(SECONDS - (System.nanoTime() - take.start) / 1e9);
    }

    static void start(boolean phoneOnly, Consumer<Gallery.Photo> done) {
        if (busy()) return;
        take = new Take(phoneOnly, done);
    }

    /** Called when the whole frame is drawn, phone and all. */
    public static void frameDrawn() {
        Take t = take;
        if (t == null) return;
        long now = System.nanoTime();
        if (Minecraft.getInstance().level == null || now - t.start >= SECONDS * 1_000_000_000L) {
            stop();
            return;
        }
        long slot = (now - t.start) * FPS / 1_000_000_000L;
        if (slot < t.next || t.waiting > 3) return;
        float[] area = null;
        if (t.phoneOnly) {
            area = Phone.INSTANCE.screenArea();
            if (area == null) return; // put away: the last picture stays
        }
        t.next = slot + 1;
        t.waiting++;
        float[] cut = area;
        Frames.grab(!t.phoneOnly, img -> Frames.WORKER.execute(() -> t.add(img, cut, slot)));
    }

    static void stop() {
        Take t = take;
        if (t == null) return;
        take = null;
        saving = true;
        Frames.WORKER.execute(() -> {
            NativeImage poster = t.finish();
            Minecraft.getInstance().execute(() -> {
                if (poster == null) {
                    saving = false;
                    try {
                        Files.deleteIfExists(t.part);
                    } catch (IOException e) {
                        UPhone.LOG.warn("Could not remove {}", t.part, e);
                    }
                    t.done.accept(null);
                    return;
                }
                Gallery.save(poster, png -> {
                    try {
                        Files.move(t.part, Gallery.aviOf(png), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        UPhone.LOG.warn("Could not name the recording {}", t.part, e);
                    }
                }, photo -> {
                    saving = false;
                    try {
                        Files.deleteIfExists(t.part); // still there if the picture or the move failed
                    } catch (IOException e) {
                        UPhone.LOG.warn("Could not remove {}", t.part, e);
                    }
                    t.done.accept(photo);
                });
            });
        });
    }

    private static final class Take {
        final long start = System.nanoTime();
        final boolean phoneOnly;
        final Consumer<Gallery.Photo> done;
        final Path part = Gallery.folder().resolve("uphone_bug_" + System.currentTimeMillis() + ".avi.part");
        long next;
        volatile int waiting;
        // Worker thread only.
        private Avi.Writer writer;
        private NativeImage poster;
        private byte[] previous;
        private int width, height;
        private boolean over;

        Take(boolean phoneOnly, Consumer<Gallery.Photo> done) {
            this.phoneOnly = phoneOnly;
            this.done = done;
        }

        void add(NativeImage img, float[] area, long slot) {
            try (img) {
                if (over) return;
                NativeImage frame = area != null ? Frames.cutRect(img, area[0], area[1], area[2], area[3], 480)
                        : Frames.cut(img, img.getWidth() / (float) img.getHeight(), 1, 360);
                if (writer == null) {
                    width = frame.getWidth();
                    height = frame.getHeight();
                    writer = new Avi.Writer(part, width, height, FPS);
                } else if (frame.getWidth() != width || frame.getHeight() != height) { // the window or phone changed size
                    NativeImage fit = new NativeImage(width, height, false);
                    frame.resizeSubRectTo(0, 0, frame.getWidth(), frame.getHeight(), fit);
                    frame.close();
                    frame = fit;
                }
                try (NativeImage whole = frame) {
                    byte[] jpeg = Frames.jpeg(whole, 0.85f);
                    while (previous != null && writer.frames() < slot) writer.frame(previous); // real time
                    writer.frame(jpeg);
                    previous = jpeg;
                    if (poster == null) poster = Frames.cutTo(whole, width / (float) height, 1, width, height);
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not record a frame of the screen", e);
            } finally {
                waiting--;
            }
        }

        NativeImage finish() {
            over = true;
            try {
                if (writer != null) writer.close();
            } catch (IOException e) {
                UPhone.LOG.warn("Could not finish the recording {}", part, e);
            }
            return poster;
        }
    }
}
