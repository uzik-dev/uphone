package dev.vlads.uphone.server.core;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The frames on the {@code uphone:link} channel. A packet is one byte of flags (bit 0: binary, else JSON text; bit 1:
 * more chunks follow) and at most {@link #CHUNK} bytes of the frame.
 */
public final class Frames {
    public static final String CHANNEL = "uphone:link";
    public static final int BINARY = 1, MORE = 2, CHUNK = 30_000;
    /** The longest frame taken from a player, and sent to one. */
    public static final int MAX_IN = 600_000, MAX_OUT = 2_000_000;

    /** A whole frame. */
    public record Frame(boolean binary, byte[] data) {
    }

    private Frames() {
    }

    public static List<byte[]> split(boolean binary, byte[] data) {
        List<byte[]> packets = new ArrayList<>();
        int at = 0;
        do {
            int n = Math.min(CHUNK, data.length - at);
            byte[] packet = new byte[n + 1];
            packet[0] = (byte) ((binary ? BINARY : 0) | (at + n < data.length ? MORE : 0));
            System.arraycopy(data, at, packet, 1, n);
            packets.add(packet);
            at += n;
        } while (at < data.length);
        return packets;
    }

    /**
     * Puts one player's chunks together. After a chunk that breaks the rules nothing more is taken: what follows it can
     * no longer be told apart from the start of a frame.
     */
    public static final class Reassembler {
        private ByteArrayOutputStream pending;
        private boolean binary, broken;

        /** The frame this packet completes, or null. */
        public synchronized Frame add(byte[] packet) {
            if (broken || packet == null) return null;
            if (packet.length < 1 || packet.length > CHUNK + 1 || (packet[0] & ~(BINARY | MORE)) != 0) return breakOff();
            boolean isBinary = (packet[0] & BINARY) != 0, more = (packet[0] & MORE) != 0;
            if (pending != null && isBinary != binary) return breakOff();
            int have = pending == null ? 0 : pending.size();
            if (have + packet.length - 1 > MAX_IN) return breakOff();
            if (pending == null) {
                if (!more) {
                    byte[] data = new byte[packet.length - 1];
                    System.arraycopy(packet, 1, data, 0, data.length);
                    return new Frame(isBinary, data);
                }
                pending = new ByteArrayOutputStream();
                binary = isBinary;
            }
            pending.write(packet, 1, packet.length - 1);
            if (more) return null;
            Frame frame = new Frame(binary, pending.toByteArray());
            pending = null;
            return frame;
        }

        public synchronized boolean broken() {
            return broken;
        }

        private Frame breakOff() {
            broken = true;
            pending = null;
            return null;
        }
    }
}
