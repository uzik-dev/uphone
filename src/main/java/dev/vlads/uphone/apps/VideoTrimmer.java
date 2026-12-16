package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.video.Avi;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * A small editor for a video of the camera: a track of the whole video with two handles to cut off the start and the
 * end, and a button to cut out a piece from the middle (the start of the piece is marked, then the playhead is moved to
 * its end). What is saved is a new video; the first one stays as it was.
 */
final class VideoTrimmer {
    private static final float X0 = 12, X1 = Phone.W - 12, TRACK_Y = Phone.H - 128, TRACK_H = 34;
    private static final float ROW_Y = Phone.H - 84, SAVE_Y = Phone.H - 52, BUTTON_H = 24;
    private static final int MIN_KEPT = 4;
    private static final int NONE = 0, HEAD = 1, LEFT = 2, RIGHT = 3;

    private final Gallery.Photo source;
    private final Path file;
    private final int frames, fps, width, height;
    private final LiveTexture preview = new LiveTexture(UPhone.id("video_trim"));
    private final AtomicBoolean busy = new AtomicBoolean();
    private Avi.Reader reader; // the worker's only
    private volatile boolean closed;
    private int start, end, pos, shown = -1, drag = NONE, cutFrom = -1;
    private final List<int[]> cuts = new ArrayList<>(); // [from, to) inside start..end, apart and in order
    private volatile boolean saving;

    VideoTrimmer(Gallery.Photo source) throws IOException {
        this.source = source;
        this.file = Gallery.aviOf(source.file);
        try (Avi.Reader r = new Avi.Reader(file)) {
            frames = r.frames();
            fps = r.fps;
            width = r.width;
            height = r.height;
        }
        if (frames < MIN_KEPT + 1) throw new IOException("too short to trim");
        end = frames - 1;
    }

    // ---- what is kept ----

    int start() {
        return start;
    }

    int end() {
        return end;
    }

    /** The pieces that stay, as [from, to) frame numbers. */
    List<int[]> kept() {
        return kept(frames, start, end, cuts);
    }

    static List<int[]> kept(int frames, int start, int end, List<int[]> cuts) {
        List<int[]> out = new ArrayList<>();
        int at = Math.max(0, start), last = Math.min(frames - 1, end) + 1;
        for (int[] c : cuts.stream().sorted((a, b) -> Integer.compare(a[0], b[0])).toList()) {
            int from = Math.max(c[0], at), to = Math.min(c[1], last);
            if (to <= from) continue;
            if (from > at) out.add(new int[]{at, from});
            at = Math.max(at, to);
        }
        if (last > at) out.add(new int[]{at, last});
        return out;
    }

    int keptFrames() {
        int n = 0;
        for (int[] k : kept()) n += k[1] - k[0];
        return n;
    }

    /** Takes out [from, to): joined with any cut it touches. */
    void cut(int from, int to) {
        int lo = Math.max(start, Math.min(from, to)), hi = Math.min(end + 1, Math.max(from, to));
        if (hi - lo < 1) return;
        List<int[]> next = new ArrayList<>();
        for (int[] c : cuts) {
            if (c[1] < lo || c[0] > hi) next.add(c);
            else {
                lo = Math.min(lo, c[0]);
                hi = Math.max(hi, c[1]);
            }
        }
        next.add(new int[]{lo, hi});
        // Cutting everything leaves nothing: refused.
        List<int[]> old = new ArrayList<>(cuts);
        cuts.clear();
        cuts.addAll(next);
        if (keptFrames() < MIN_KEPT) {
            cuts.clear();
            cuts.addAll(old);
        }
    }

    void trim(int newStart, int newEnd) {
        start = Math.max(0, Math.min(newStart, newEnd - MIN_KEPT));
        end = Math.min(frames - 1, Math.max(newEnd, start + MIN_KEPT));
        pos = Math.max(start, Math.min(end, pos));
    }

    // ---- writing it ----

    /** Writes the kept pieces of {@code src} to {@code out}, with the same cut of the sound; the first picture is returned. */
    static NativeImage export(Path src, List<int[]> kept, Path out) throws IOException {
        NativeImage first = null;
        try (Avi.Reader r = new Avi.Reader(src); Avi.Writer w = new Avi.Writer(out, r.width, r.height, r.fps)) {
            short[] pcm = r.sound();
            for (int[] k : kept) {
                for (int i = k[0]; i < k[1] && i < r.frames(); i++) {
                    byte[] jpeg = r.frame(i);
                    w.frame(jpeg);
                    if (first == null) first = Frames.decode(jpeg, 720);
                }
            }
            if (pcm != null) {
                int total = 0;
                short[][] part = new short[kept.size()][];
                for (int i = 0; i < part.length; i++) {
                    int from = (int) Math.min(pcm.length, (long) kept.get(i)[0] * Mic.RATE / r.fps);
                    int to = (int) Math.min(pcm.length, (long) kept.get(i)[1] * Mic.RATE / r.fps);
                    part[i] = java.util.Arrays.copyOfRange(pcm, from, Math.max(from, to));
                    total += part[i].length;
                }
                short[] all = new short[total];
                int at = 0;
                for (short[] p : part) {
                    System.arraycopy(p, 0, all, at, p.length);
                    at += p.length;
                }
                if (total > 0) w.sound(all);
            }
        } catch (IOException | RuntimeException e) {
            if (first != null) first.close();
            throw e;
        }
        return first;
    }

    private void save(Consumer<Gallery.Photo> saved) {
        if (saving) return;
        saving = true;
        List<int[]> kept = kept();
        Path part = Gallery.folder().resolve("uphone_trim_" + System.currentTimeMillis() + ".avi.part");
        Frames.WORKER.execute(() -> {
            NativeImage first = null;
            try {
                first = export(file, kept, part);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not trim the video {}", file, e);
            }
            NativeImage poster = first;
            Minecraft.getInstance().execute(() -> {
                if (poster == null) {
                    saving = false;
                    return;
                }
                Gallery.save(poster, png -> {
                    try {
                        Files.move(part, Gallery.aviOf(png), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        UPhone.LOG.warn("Could not name the video {}", part, e);
                    }
                }, p -> {
                    saving = false;
                    if (p != null && !closed) saved.accept(p);
                });
            });
        });
    }

    // ---- drawing ----

    private float xOf(int frame) {
        return X0 + (X1 - X0) * frame / Math.max(1, frames - 1);
    }

    private int frameAt(double mx) {
        return (int) Math.max(0, Math.min(frames - 1, Math.round((mx - X0) / (X1 - X0) * (frames - 1))));
    }

    private static String time(int frames, int fps) {
        int s = Math.round(frames / (float) fps);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private void load() {
        if (pos == shown || !busy.compareAndSet(false, true)) return;
        int want = pos;
        shown = want;
        Frames.WORKER.execute(() -> {
            try {
                if (closed) return;
                if (reader == null) reader = new Avi.Reader(file);
                NativeImage img = Frames.decode(reader.frame(want), 720);
                synchronized (preview) {
                    if (!closed) preview.offer(img);
                    else img.close();
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read a video frame", e);
            } finally {
                busy.set(false);
            }
        });
    }

    void draw(GuiGraphicsExtractor g, double mx, double my) {
        load();
        float top = Phone.STATUS + 24, room = TRACK_Y - 26 - top;
        Identifier tex = preview.ready() ? preview.id : null;
        if (tex != null) {
            int iw = preview.width(), ih = preview.height();
            float w = Phone.W, h = w * ih / iw;
            if (h > room) {
                h = room;
                w = h * iw / ih;
            }
            Draw.image(g, tex, (Phone.W - w) / 2, top + (room - h) / 2, w, h, iw, ih);
        }
        Draw.text(g, time(pos, fps) + " / " + time(frames, fps), 12, TRACK_Y - 14, 0xFFFFFFFF);
        Draw.right(g, I18n.get("uphone.photos.trim_kept", time(keptFrames(), fps)), Phone.W - 12, TRACK_Y - 14, Ui.SECONDARY);
        // The track: all of it dim, the kept pieces bright, the cuts red.
        Draw.roundRect(g, X0, TRACK_Y, X1 - X0, TRACK_H, 6, 0xFF2C2C2E);
        for (int[] k : kept()) {
            Draw.roundRect(g, xOf(k[0]), TRACK_Y, Math.max(2, xOf(k[1]) - xOf(k[0])), TRACK_H, 4, 0xFF8E8E93);
        }
        for (int[] c : cuts) {
            Draw.rect(g, xOf(Math.max(c[0], start)), TRACK_Y, Math.max(1, xOf(Math.min(c[1], end + 1)) - xOf(Math.max(c[0], start))), TRACK_H, 0x99FF453A);
        }
        if (cutFrom >= 0) {
            Draw.rect(g, xOf(cutFrom) - 1, TRACK_Y - 4, 2, TRACK_H + 8, 0xFFFF453A);
        }
        for (int i = 0; i < 2; i++) { // the handles
            float x = i == 0 ? xOf(start) - 3 : xOf(end + 1 > frames - 1 ? frames - 1 : end) - 1;
            Draw.roundRect(g, x, TRACK_Y - 3, 4, TRACK_H + 6, 2, 0xFFFFD60A);
        }
        Draw.rect(g, xOf(pos) - 1, TRACK_Y - 6, 2, TRACK_H + 12, 0xFFFFFFFF);
        button(g, 0, I18n.get(cutFrom >= 0 ? "uphone.photos.trim_cut_to" : "uphone.photos.trim_cut"), 0xFFFFFFFF, mx, my, ROW_Y, 2);
        button(g, 1, I18n.get("uphone.photos.trim_undo"), 0xFFFFFFFF, mx, my, ROW_Y, 2);
        button(g, 0, I18n.get(saving ? "uphone.photos.saving" : "uphone.photos.trim_save"), 0xFF30D158, mx, my, SAVE_Y, 1);
    }

    private static void button(GuiGraphicsExtractor g, int i, String label, int ink, double mx, double my, float y, int per) {
        float w = per == 1 ? Phone.W - 16 : (Phone.W - 24) / 2f, x = 8 + i * (w + 8);
        Draw.roundRect(g, x, y, w, BUTTON_H, 12, Draw.inside(mx, my, x, y, w, BUTTON_H) ? 0xFF48484A : 0xFF2C2C2E);
        Draw.centered(g, Draw.fit(label, w - 8), x + w / 2, y + 8, ink);
    }

    // ---- touching ----

    void press(double mx, double my, Consumer<Gallery.Photo> saved) {
        if (my >= TRACK_Y - 10 && my <= TRACK_Y + TRACK_H + 10) {
            if (Math.abs(mx - xOf(start)) < 9 && Math.abs(mx - xOf(start)) <= Math.abs(mx - xOf(end))) drag = LEFT;
            else if (Math.abs(mx - xOf(end)) < 9) drag = RIGHT;
            else drag = HEAD;
            drag(mx, my);
        } else if (my >= ROW_Y && my < ROW_Y + BUTTON_H) {
            if (mx < Phone.W / 2f) {
                if (cutFrom < 0) cutFrom = pos;
                else {
                    cut(cutFrom, pos);
                    cutFrom = -1;
                }
            } else if (cutFrom >= 0) {
                cutFrom = -1;
            } else if (!cuts.isEmpty()) {
                cuts.removeLast();
            } else {
                start = 0;
                end = frames - 1;
            }
        } else if (my >= SAVE_Y && my < SAVE_Y + BUTTON_H) {
            save(saved);
        }
    }

    void drag(double mx, double my) {
        if (drag == NONE) return;
        int f = frameAt(mx);
        switch (drag) {
            case LEFT -> {
                trim(f, end);
                pos = start;
            }
            case RIGHT -> {
                trim(start, f);
                pos = end;
            }
            default -> pos = Math.max(start, Math.min(end, f));
        }
    }

    void release() {
        drag = NONE;
    }

    void close() {
        closed = true;
        Frames.WORKER.execute(() -> {
            try {
                if (reader != null) reader.close();
            } catch (IOException ignored) {
            }
        });
        synchronized (preview) {
            preview.clear();
        }
    }
}
