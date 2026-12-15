package dev.vlads.uphone.audio;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Voice messages: one being recorded and one being played, at most. A message is one ADPCM block of 16 kHz sound,
 * so half a minute is about 240 KB. Game thread.
 */
public final class Voice {
    public static final int MAX_MS = 30_000;
    private static final int MAX_FRAMES = MAX_MS / 40;

    private static Mic mic;
    /** A message is being made: the microphone is open, or the half minute is full and it waits to be sent. */
    private static boolean making;
    private static final List<short[]> recorded = new ArrayList<>();

    private static Speaker speaker;
    private static String playing = "";
    private static int total;
    /** The message being played as it was decoded, so that a change of speed goes on from where it was. */
    private static short[] current = new short[0];
    /** How far into the message the playing began, 0 to 1. */
    private static float offset;

    private Voice() {
    }

    // ---- recording ----

    /** Starts recording; false when there is no microphone. */
    public static boolean record() {
        cancel();
        stop();
        synchronized (recorded) {
            recorded.clear();
        }
        mic = Mic.open(frame -> {
            synchronized (recorded) {
                if (recorded.size() < MAX_FRAMES) recorded.add(frame);
            }
        });
        making = mic != null;
        return making;
    }

    public static boolean recording() {
        return making;
    }

    /** Closes the microphone and keeps what was recorded until it is sent or thrown away. */
    public static void hold() {
        if (mic != null) mic.close();
        mic = null;
    }

    /** How much sound has been recorded. */
    public static int recordedMs() {
        synchronized (recorded) {
            return recorded.size() * 40;
        }
    }

    /** The message as it is sent, or null when nothing was heard. Ends the recording. */
    public static byte[] finish() {
        if (!making) return null;
        hold();
        making = false;
        synchronized (recorded) {
            if (recorded.isEmpty()) return null;
            short[] all = new short[recorded.size() * Mic.FRAME];
            for (int i = 0; i < recorded.size(); i++) System.arraycopy(recorded.get(i), 0, all, i * Mic.FRAME, Mic.FRAME);
            recorded.clear();
            return Adpcm.encode(all, all.length, new int[]{0});
        }
    }

    public static void cancel() {
        hold();
        making = false;
        synchronized (recorded) {
            recorded.clear();
        }
    }

    // ---- playing ----

    public static void play(String id, byte[] data) {
        stop();
        short[] pcm = Adpcm.decode(data, 0);
        if (pcm.length == 0) return;
        start(id, pcm, 0);
    }

    /** Plays the message from {@code from} (0 to 1 through it) at the chosen speed. */
    private static void start(String id, short[] pcm, float from) {
        current = pcm;
        short[] heard = Stretch.faster(Arrays.copyOfRange(pcm, Math.min(pcm.length, (int) (pcm.length * from)), pcm.length), speed() / 100f);
        if (heard.length == 0) return;
        speaker = new Speaker(Mic.RATE, 1, Integer.MAX_VALUE, 1).levelled();
        speaker.volume(Levels.voice(dev.vlads.uphone.PhoneConfig.get().callVolume));
        for (int i = 0; i < heard.length; i += Mic.FRAME) speaker.play(Arrays.copyOfRange(heard, i, Math.min(heard.length, i + Mic.FRAME)));
        speaker.finish();
        playing = id;
        total = heard.length;
        offset = from;
    }

    /** The speed of playing in percent: 100, 150 or 200. */
    public static int speed() {
        int v = dev.vlads.uphone.PhoneConfig.get().voiceSpeed;
        return v == 150 || v == 200 ? v : 100;
    }

    /** Next speed round: 1x, 1.5x, 2x. A message being played goes on from where it is. */
    public static void cycleSpeed() {
        var cfg = dev.vlads.uphone.PhoneConfig.get();
        cfg.voiceSpeed = speed() == 100 ? 150 : speed() == 150 ? 200 : 100;
        cfg.save();
        if (speaker != null && !speaker.done()) {
            String id = playing;
            float at = Math.min(0.99f, progress());
            stop();
            start(id, current, at);
        }
    }

    public static boolean playing(String id) {
        return speaker != null && !speaker.done() && playing.equals(id);
    }

    /** 0..1 through the message being played. */
    public static float progress() {
        return speaker == null || total == 0 ? 0 : Math.min(1, offset + (1 - offset) * speaker.played() / (float) total);
    }

    public static void stop() {
        if (speaker != null) speaker.close();
        speaker = null;
        playing = "";
    }
}
