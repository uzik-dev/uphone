package dev.vlads.uphone.audio;

import dev.vlads.uphone.UPhone;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.SourceDataLine;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;

/**
 * Plays 16-bit sound on its own thread. For a call, frames are queued as they arrive, with a short wait before the
 * first one so a late frame is not heard as a gap, and old ones are dropped when the line falls behind.
 */
public final class Speaker implements AutoCloseable {
    /** Game tests set this: nothing is played out loud. */
    public static volatile boolean silentForTests;

    private final LinkedBlockingDeque<short[]> queue = new LinkedBlockingDeque<>();
    private final int rate, channels, keep, cushion;
    private volatile boolean closed, finishing;
    private volatile float volume = 1;
    private volatile long played;
    /** A voice: a quiet one is brought up to a level that is easy to hear. */
    private volatile boolean level;
    private float boost = 1;
    private static final float TARGET = 24000, MAX_BOOST = 6, NOISE = 700;

    /** {@code keep}: most frames waiting before old ones are dropped. {@code cushion}: frames to wait for before playing. */
    public Speaker(int rate, int channels, int keep, int cushion) {
        this.rate = rate;
        this.channels = channels;
        this.keep = keep;
        this.cushion = cushion;
        Thread t = new Thread(this::run, "UPhone speaker");
        t.setDaemon(true);
        t.start();
    }

    /** A call: 16 kHz mono, at most a second of delay. */
    public static Speaker forCall() {
        return new Speaker(Mic.RATE, 1, 25, 3).levelled();
    }

    public Speaker levelled() {
        level = true;
        return this;
    }

    /** Down at once when it gets loud, up slowly, and not at all on background noise. */
    private float boost(short[] frame) {
        int peak = 0;
        for (short s : frame) peak = Math.max(peak, Math.abs(s));
        if (peak > NOISE) {
            float wanted = Math.max(1, Math.min(MAX_BOOST, TARGET / peak));
            boost = wanted < boost ? wanted : boost + (wanted - boost) * 0.15f;
        }
        return boost;
    }

    public void play(short[] frame) {
        if (closed || frame.length == 0) return;
        queue.add(frame);
        while (queue.size() > keep) queue.pollFirst();
    }

    /** No more frames are coming: play what is queued and stop. */
    public void finish() {
        finishing = true;
    }

    public boolean done() {
        return closed;
    }

    /** Frames waiting to be played. */
    public int waiting() {
        return queue.size();
    }

    /** Samples per channel handed to the sound card so far. */
    public long played() {
        return played;
    }

    public void volume(float v) {
        volume = Math.max(0, Math.min(2, v));
    }

    private void run() {
        SourceDataLine line = null;
        try {
            if (!silentForTests) {
                AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
                line = Devices.output(format, rate / 4 * 2 * channels); // 250 ms of buffer
                line.start();
            }
            boolean waiting = true;
            while (!closed) {
                if (waiting && queue.size() < cushion && !finishing) {
                    Thread.sleep(10);
                    continue;
                }
                short[] frame = queue.poll(100, TimeUnit.MILLISECONDS);
                if (frame == null) {
                    if (finishing) break;
                    waiting = true; // ran dry: build the cushion again
                    continue;
                }
                waiting = false;
                byte[] bytes = new byte[frame.length * 2];
                float v = volume * (level ? boost(frame) : 1);
                for (int i = 0; i < frame.length; i++) {
                    int s = Math.max(-32768, Math.min(32767, (int) (frame[i] * v)));
                    bytes[i * 2] = (byte) s;
                    bytes[i * 2 + 1] = (byte) (s >> 8);
                }
                if (line != null) line.write(bytes, 0, bytes.length);
                else Thread.sleep(frame.length / channels * 1000L / rate);
                played += frame.length / channels;
            }
            if (line != null && !closed) line.drain();
        } catch (InterruptedException ignored) {
        } catch (Exception e) {
            UPhone.LOG.warn("UPhone could not play sound", e);
        } finally {
            closed = true;
            if (line != null) line.close();
        }
    }

    @Override
    public void close() {
        closed = true;
        queue.clear();
    }
}
