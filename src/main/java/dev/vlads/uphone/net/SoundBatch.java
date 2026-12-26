package dev.vlads.uphone.net;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Blocks of sound put together into one message for the relay, which counts messages: 25 blocks a second from every
 * phone that talks or plays are by far most of what it is sent. The relay takes a batch apart and passes the blocks on
 * one by one, so who listens notices nothing but the short wait. Blocks of each kind are kept apart, the first byte
 * naming the kind. Nothing here touches Minecraft. Not thread-safe: {@link Relay} holds its lock.
 */
final class SoundBatch {
    static final byte BATCH = 8;
    /** One block is 40 ms of sound. */
    private static final long BLOCK_MS = 40, SLACK_MS = 60;

    /** A message to send and how many blocks are in it. */
    record Out(byte[] data, int blocks) {
    }

    private static final class Pending {
        final List<byte[]> blocks = new ArrayList<>();
        int want;
        long since;
    }

    private final Map<Byte, Pending> pending = new HashMap<>();

    /**
     * How many blocks of that kind go together: a voice in a call (1) waits for one more, music (4 near, 6 on the radio)
     * for seven, the voice on the radio (7) for two; a picture and anything else goes at once.
     */
    static int together(byte kind) {
        return switch (kind) {
            case 1 -> 2;
            case 4, 6 -> 8;
            case 7 -> 3;
            default -> 1;
        };
    }

    /** Takes a block; returns the message that is full now, or null while it waits. */
    Out add(byte[] block, int want, long now) {
        Pending p = pending.computeIfAbsent(block[0], k -> new Pending());
        if (p.blocks.isEmpty()) {
            p.since = now;
            p.want = want;
        }
        p.want = Math.min(p.want, want); // a voice among music does not wait as long as music
        p.blocks.add(block);
        return p.blocks.size() >= p.want ? take(p) : null;
    }

    /** What has waited long enough: whoever talked has stopped, and the last blocks must not stay behind. */
    List<Out> due(long now) {
        List<Out> out = new ArrayList<>(0);
        for (Pending p : pending.values()) {
            if (!p.blocks.isEmpty() && now - p.since >= p.want * BLOCK_MS + SLACK_MS) out.add(take(p));
        }
        return out;
    }

    void clear() {
        pending.clear();
    }

    /** 8, then each block with its length in two bytes; a lone block goes as it is. */
    private static Out take(Pending p) {
        int n = p.blocks.size();
        byte[] data;
        if (n == 1) {
            data = p.blocks.getFirst();
        } else {
            int size = 1;
            for (byte[] b : p.blocks) size += 2 + b.length;
            data = new byte[size];
            data[0] = BATCH;
            int at = 1;
            for (byte[] b : p.blocks) {
                data[at++] = (byte) (b.length >> 8);
                data[at++] = (byte) b.length;
                System.arraycopy(b, 0, data, at, b.length);
                at += b.length;
            }
        }
        p.blocks.clear();
        return new Out(data, n);
    }
}
