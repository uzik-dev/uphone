package dev.vlads.uphone.video;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import net.minecraft.resources.Identifier;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plays a video the camera made, or a GIF clip of an older version. Frames are read and decoded on the worker thread.
 */
public final class VideoPlayer {
    private final LiveTexture picture = new LiveTexture(UPhone.id("video_play"));
    private final Source source;
    private final int fps;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final int frames;
    private Track track;
    private volatile boolean closed;
    private boolean playing;
    private long start;
    private int at, shown = -1;

    private interface Source {
        NativeImage frame(int i) throws IOException;

        void close() throws IOException;
    }

    public VideoPlayer(Path file) throws IOException {
        if (file.getFileName().toString().toLowerCase().endsWith(".gif")) {
            ImageInputStream in = ImageIO.createImageInputStream(file.toFile());
            ImageReader gif = ImageIO.getImageReadersByFormatName("gif").next();
            gif.setInput(in);
            frames = gif.getNumImages(true);
            fps = 10; // as they were recorded
            source = new Source() {
                public NativeImage frame(int i) throws IOException {
                    return Frames.toNative(gif.read(i), 720);
                }

                public void close() throws IOException {
                    gif.dispose();
                    in.close();
                }
            };
        } else {
            Avi.Reader avi = new Avi.Reader(file);
            frames = avi.frames();
            fps = avi.fps;
            short[] pcm = avi.sound();
            if (pcm != null) track = new Track(pcm);
            source = new Source() {
                public NativeImage frame(int i) throws IOException {
                    return Frames.decode(avi.frame(i), 720);
                }

                public void close() throws IOException {
                    avi.close();
                }
            };
        }
    }

    public boolean playing() {
        return playing;
    }

    /** Play from here, or pause. At the end it starts over. */
    public void toggle() {
        playing = !playing;
        if (playing) {
            if (at >= frames - 1) at = 0;
            start = System.nanoTime() - at * 1_000_000_000L / fps;
        } else if (track != null) {
            track.stop();
        }
    }

    public boolean sound() {
        return track != null;
    }

    /** 0..1 through the video. */
    public float progress() {
        return frames <= 1 ? 0 : at / (float) (frames - 1);
    }

    public int seconds() {
        return Math.round(frames / (float) fps);
    }

    /** The current frame's texture, or null until the first one is decoded. */
    public Identifier picture() {
        if (playing) {
            at = (int) ((System.nanoTime() - start) * fps / 1_000_000_000L);
            if (at >= frames - 1) {
                at = Math.max(0, frames - 1);
                playing = false;
                if (track != null) track.stop();
            } else if (track != null) {
                track.play((System.nanoTime() - start) / 1e9);
            }
        }
        if (at != shown && frames > 0 && busy.compareAndSet(false, true)) {
            int want = at;
            shown = want;
            Frames.WORKER.execute(() -> {
                try {
                    if (closed) return;
                    var frame = source.frame(want);
                    synchronized (picture) { // closing cannot slip in between and leave the frame behind
                        if (!closed) picture.offer(frame);
                        else if (frame != null) frame.close();
                    }
                } catch (IOException | RuntimeException e) {
                    UPhone.LOG.warn("Could not read a video frame", e);
                } finally {
                    busy.set(false);
                }
            });
        }
        return picture.ready() ? picture.id : null;
    }

    public int width() {
        return picture.width();
    }

    public int height() {
        return picture.height();
    }

    public void close() {
        closed = true;
        playing = false;
        if (track != null) track.stop();
        Frames.WORKER.execute(() -> {
            try {
                source.close();
            } catch (IOException ignored) {
            }
        });
        picture.clear();
    }
}
