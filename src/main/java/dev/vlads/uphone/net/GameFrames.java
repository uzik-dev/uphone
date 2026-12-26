package dev.vlads.uphone.net;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * A frame cut into payloads of the {@code uphone:link} channel and put together again. Byte 0 of a payload is its
 * flags (bit0: a binary frame, else JSON text; bit1: more chunks of this frame follow), the rest is the chunk. The
 * chunks of one frame come one after another.
 */
final class GameFrames {
    static final int CHUNK = 30_000;
    /** The largest frame each way: to the server and from it. */
    static final int MAX_OUT = 600_000, MAX_IN = 2_000_000;
    static final int BINARY = 1, MORE = 2;

    private GameFrames() {
    }

    /** The payloads of a frame, in order; null when it is over {@code max}. */
    static List<byte[]> split(byte[] frame, boolean binary, int max) {
        if (frame.length > max) return null;
        List<byte[]> out = new ArrayList<>();
        int at = 0;
        do {
            int n = Math.min(CHUNK, frame.length - at);
            byte[] part = new byte[n + 1];
            part[0] = (byte) ((binary ? BINARY : 0) | (at + n < frame.length ? MORE : 0));
            System.arraycopy(frame, at, part, 1, n);
            out.add(part);
            at += n;
        } while (at < frame.length);
        return out;
    }

    /** A frame put together. */
    record Frame(byte[] data, boolean binary) {
    }

    /** Not for two threads at once. */
    static final class Assembler {
        private final ByteArrayOutputStream parts = new ByteArrayOutputStream();
        private final int max;
        private boolean open, binary, skipping;

        Assembler(int max) {
            this.max = max;
        }

        /**
         * The next payload: the frame it completes, or null. A frame that breaks a rule (over the cap, a chunk of
         * the other kind, unknown flags) is dropped whole, its remaining chunks with it.
         */
        Frame add(byte[] payload) {
            if (payload.length == 0) {
                reset();
                return null;
            }
            int flags = payload[0];
            boolean more = (flags & MORE) != 0, bin = (flags & BINARY) != 0;
            if (skipping) {
                if (!more) reset();
                return null;
            }
            if ((flags & ~(BINARY | MORE)) != 0 || payload.length > CHUNK + 1 || open && bin != binary
                    || parts.size() + payload.length - 1 > max) {
                reset();
                skipping = more;
                return null;
            }
            open = true;
            binary = bin;
            parts.write(payload, 1, payload.length - 1);
            if (more) return null;
            Frame frame = new Frame(parts.toByteArray(), binary);
            reset();
            return frame;
        }

        void reset() {
            parts.reset();
            open = skipping = false;
        }
    }
}
