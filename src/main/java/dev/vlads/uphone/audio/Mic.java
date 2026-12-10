package dev.vlads.uphone.audio;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.TargetDataLine;
import java.util.function.Consumer;

/**
 * The microphone chosen in Settings as {@link #RATE} Hz mono frames of {@link #FRAME} samples (40 ms). Open only
 * while a call is connected or a voice message is being recorded.
 */
public final class Mic implements AutoCloseable {
    public static final int RATE = 16000, FRAME = 640;
    /** Game tests set this: a steady tone instead of the real microphone. */
    public static volatile boolean testTone;

    private final Consumer<short[]> frames;
    private final TargetDataLine line; // null with the test tone
    private final int rate;
    private volatile boolean closed;

    private Mic(TargetDataLine line, int rate, Consumer<short[]> frames) {
        this.line = line;
        this.rate = rate;
        this.frames = frames;
        Thread t = new Thread(this::run, "UPhone microphone");
        t.setDaemon(true);
        t.start();
    }

    /** Starts listening, or returns null when there is no usable microphone. Frames arrive on another thread. */
    public static Mic open(Consumer<short[]> frames) {
        if (testTone) return new Mic(null, RATE, frames);
        for (int rate : new int[]{RATE, 48000, 44100}) {
            try {
                AudioFormat format = new AudioFormat(rate, 16, 1, true, false);
                TargetDataLine line = Devices.input(format, rate / 5 * 2); // 200 ms of buffer
                line.start();
                return new Mic(line, rate, frames);
            } catch (Exception e) { // no device, or it does not take this rate
                UPhone.LOG.debug("Microphone not available at {} Hz: {}", rate, e.toString());
            }
        }
        UPhone.LOG.info("UPhone found no microphone");
        return null;
    }

    private void run() {
        int samples = rate / 25; // 40 ms
        byte[] bytes = new byte[samples * 2];
        long next = System.nanoTime();
        int phase = 0;
        try {
            while (!closed) {
                short[] out = new short[FRAME];
                if (line == null) {
                    for (int i = 0; i < FRAME; i++) out[i] = (short) (Math.sin(phase++ * 2 * Math.PI * 440 / RATE) * 8000);
                    next += 40_000_000;
                    long wait = (next - System.nanoTime()) / 1_000_000;
                    if (wait > 0) Thread.sleep(wait);
                } else {
                    int got = 0;
                    while (got < bytes.length && !closed) got += line.read(bytes, got, bytes.length - got);
                    // Down to RATE by taking the value between the two nearest samples.
                    float gain = PhoneConfig.get().micGain / 100f;
                    for (int i = 0; i < FRAME; i++) {
                        float at = i * (float) samples / FRAME;
                        int a = (int) at, b = Math.min(samples - 1, a + 1);
                        float v = (sample(bytes, a) + (sample(bytes, b) - sample(bytes, a)) * (at - a)) * gain;
                        out[i] = (short) Math.max(-32768, Math.min(32767, v));
                    }
                }
                if (!closed) frames.accept(out);
            }
        } catch (InterruptedException ignored) {
        } catch (RuntimeException e) {
            UPhone.LOG.warn("The microphone stopped", e);
        } finally {
            if (line != null) line.close();
        }
    }

    private static short sample(byte[] bytes, int i) {
        return (short) ((bytes[i * 2] & 255) | bytes[i * 2 + 1] << 8);
    }

    @Override
    public void close() {
        closed = true;
        if (line != null) line.stop();
    }
}
