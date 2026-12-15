package dev.vlads.uphone.video;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.audio.Adpcm;
import dev.vlads.uphone.audio.Mic;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A video small enough to post: up to ten seconds of JPEG pictures and their sound. Made from a recorded AVI, sent in
 * parts no bigger than a photo. "UPV1", the pictures a second, how many, then each as its length and bytes; after them
 * "SND1", a length and the sound as ADPCM, which a phone of an older version does not read.
 */
public final class Clip {
    public static final int PARTS = 4, PART = 250_000, FPS = 8, SECONDS = 10;
    /** The parts of a loop are as large as the relay takes (330 000 bytes), so that ten seconds fit in four. */
    public static final int LOOP_PART = 320_000;
    private static final int MAGIC = 0x55505631, SOUND = 0x534E4431;

    public final int fps;
    public final List<byte[]> frames;
    /** At {@code Mic.RATE}, one channel; null for a silent one. */
    public final short[] sound;

    private Clip(int fps, List<byte[]> frames, short[] sound) {
        this.fps = fps;
        this.frames = frames;
        this.sound = sound;
    }

    /** The parts to send, and the first picture as the post's photo. Slow: not on the game thread. */
    public record Packed(byte[][] parts, byte[] poster, int width, int height) {
    }

    /** Shrinks the start of a recording until it fits the parts. */
    public static Packed pack(Path avi) throws IOException {
        return pack(avi, 1, 1);
    }

    /** {@code quality} and {@code size} from 0 to 2: what is asked for is tried first, then less until it fits. */
    public static Packed pack(Path avi, int quality, int size) throws IOException {
        return pack(avi, quality, size, PART);
    }

    /** The same, in parts of at most {@code part} bytes; {@link #PARTS} of them are the most there can be. */
    public static Packed pack(Path avi, int quality, int size, int part) throws IOException {
        int widest = new int[]{160, 320, 480}[Math.max(0, Math.min(2, size))];
        float finest = 0.4f + 0.2f * Math.max(0, Math.min(2, quality));
        try (Avi.Reader video = new Avi.Reader(avi)) {
            int fps = Math.max(1, Math.min(FPS, video.fps));
            int count = Math.min(fps * SECONDS, (int) Math.ceil(video.frames() * (double) fps / video.fps));
            if (count < 1) throw new IOException("empty video");
            short[] pcm = video.sound();
            byte[] sound = pcm == null ? null
                    : Adpcm.encode(pcm, (int) Math.min(pcm.length, (long) count * Mic.RATE / fps), new int[1]);
            int room = PARTS * part - (sound == null ? 0 : sound.length + 8);
            for (int side = widest; side >= 160; side -= 80) {
                for (float q = finest; q > 0.25f; q -= 0.15f) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream(part);
                    DataOutputStream out = new DataOutputStream(bytes);
                    out.writeInt(MAGIC);
                    out.writeByte(fps);
                    out.writeShort(count);
                    byte[] poster = null;
                    int width = 0, height = 0;
                    for (int i = 0; i < count && bytes.size() <= room; i++) {
                        int from = Math.min(video.frames() - 1, (int) (i * (double) video.fps / fps));
                        try (NativeImage img = Frames.decode(video.frame(from), side)) {
                            byte[] jpeg = Frames.jpeg(img, q);
                            if (poster == null) {
                                poster = jpeg;
                                width = img.getWidth();
                                height = img.getHeight();
                            }
                            out.writeInt(jpeg.length);
                            out.write(jpeg);
                        }
                    }
                    if (bytes.size() > room) continue;
                    if (sound != null) {
                        out.writeInt(SOUND);
                        out.writeInt(sound.length);
                        out.write(sound);
                    }
                    return new Packed(split(bytes.toByteArray(), part), poster, width, height);
                }
            }
            throw new IOException("the video does not shrink enough");
        }
    }

    private static byte[][] split(byte[] whole, int part) {
        byte[][] parts = new byte[(whole.length + part - 1) / part][];
        for (int i = 0; i < parts.length; i++) {
            parts[i] = java.util.Arrays.copyOfRange(whole, i * part, Math.min(whole.length, (i + 1) * part));
        }
        return parts;
    }

    /** The parts as they came back from the relay, put together; what another player sent is checked. */
    public static Clip read(byte[][] parts) throws IOException {
        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        for (byte[] part : parts) whole.writeBytes(part);
        ByteBuffer in = ByteBuffer.wrap(whole.toByteArray());
        if (in.remaining() < 7 || in.getInt() != MAGIC) throw new IOException("not a clip");
        int fps = in.get() & 255, count = in.getShort() & 0xFFFF;
        if (fps < 1 || fps > 30 || count < 1 || count > 600) throw new IOException("not a clip");
        List<byte[]> frames = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (in.remaining() < 4) throw new IOException("cut short");
            int length = in.getInt();
            if (length < 1 || length > in.remaining()) throw new IOException("cut short");
            byte[] frame = new byte[length];
            in.get(frame);
            frames.add(frame);
        }
        short[] sound = null;
        if (in.remaining() >= 8 && in.getInt() == SOUND) {
            int length = in.getInt();
            if (length > 0 && length <= in.remaining() && length <= Mic.RATE * SECONDS) {
                byte[] block = new byte[length];
                in.get(block);
                sound = Adpcm.decode(block, 0);
            }
        }
        return new Clip(fps, frames, sound);
    }
}
