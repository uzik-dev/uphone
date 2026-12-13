package dev.vlads.uphone.video;

import dev.vlads.uphone.audio.Levels;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.audio.Speaker;

import java.util.Arrays;

/**
 * The sound of a video as it is watched. It is handed to the speaker only a little ahead of the picture, so it falls
 * silent by itself when the video is no longer drawn: the phone put away, another app, the game's menu.
 */
public final class Track {
    private static final int AHEAD = Mic.RATE / 4;

    private final short[] pcm; // Mic.RATE Hz mono
    private Speaker speaker;
    private int fed, last; // samples handed over, and where the picture was at the last call

    public Track(short[] pcm) {
        this.pcm = pcm;
    }

    /** Called as the picture is drawn, {@code seconds} into the video. */
    public void play(double seconds) {
        int now = (int) (seconds * Mic.RATE);
        // The first time, after a pause in drawing, and when the video starts over.
        boolean again = speaker == null || now < last || now > fed;
        last = now;
        if (now >= pcm.length) return; // the pictures may run a little longer than the sound
        if (again) {
            stop();
            speaker = new Speaker(Mic.RATE, 1, 50, 0);
            fed = Math.max(0, now);
        }
        speaker.volume(Levels.phone());
        while (fed < pcm.length && fed < now + AHEAD) {
            int to = Math.min(pcm.length, fed + Mic.FRAME);
            speaker.play(Arrays.copyOfRange(pcm, fed, to));
            fed = to;
        }
    }

    public void stop() {
        if (speaker != null) speaker.close();
        speaker = null;
    }
}
