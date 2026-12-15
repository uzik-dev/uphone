package dev.vlads.uphone.audio;

/**
 * Speeds speech up without raising its pitch (waveform-similarity overlap-add): short windows are taken from the sound
 * a little faster than they are laid down, each nudged to the place where it best continues the one before.
 */
public final class Stretch {
    private static final int WINDOW = 512, HOP = WINDOW / 2, SEARCH = 96;

    private Stretch() {
    }

    /** The sound {@code rate} times as fast (1.5 is half as long again in a given time); {@code rate} 1 gives it back as it is. */
    public static short[] faster(short[] in, float rate) {
        if (rate <= 1.001f || in.length < 2 * WINDOW) return in;
        int length = (int) (in.length / rate);
        float[] out = new float[length + WINDOW], weight = new float[length + WINDOW];
        float[] shape = new float[WINDOW];
        for (int i = 0; i < WINDOW; i++) shape[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / WINDOW));
        int previous = 0;
        for (int at = 0; at < length; at += HOP) {
            int start = Math.min(in.length - WINDOW, (int) (at * rate));
            if (at > 0) start = best(in, start, previous + HOP);
            for (int i = 0; i < WINDOW; i++) {
                out[at + i] += in[start + i] * shape[i];
                weight[at + i] += shape[i];
            }
            previous = start;
        }
        short[] result = new short[length];
        for (int i = 0; i < length; i++) {
            float v = weight[i] > 0.001f ? out[i] / weight[i] : 0;
            result[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
        }
        return result;
    }

    /** Near {@code nominal}, the start whose next half window runs most like the sound after the last one's half. */
    private static int best(short[] in, int nominal, int target) {
        int found = nominal;
        double top = -Double.MAX_VALUE;
        for (int d = -SEARCH; d <= SEARCH; d += 2) {
            int s = nominal + d;
            if (s < 0 || s + WINDOW > in.length || target + HOP > in.length) continue;
            double sum = 0;
            for (int i = 0; i < HOP; i += 2) sum += (double) in[s + i] * in[target + i];
            if (sum > top) {
                top = sum;
                found = s;
            }
        }
        return found;
    }
}
