package dev.vlads.uphone.audio;

import dev.vlads.uphone.PhoneConfig;

/**
 * Three bands for the player's own music: a low shelf at 250 Hz, a bell at 1 kHz and a high shelf at 4 kHz, each a
 * second-order filter (after R. Bristow-Johnson's cookbook). The gains are read from the settings as the music plays.
 */
final class Equalizer {
    private static final double[] HZ = {250, 1000, 4000};

    private final double[][] k = new double[3][5]; // b0 b1 b2 a1 a2
    private final double[][][] state = new double[3][2][2]; // band, channel, two delays
    private final int[] set = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};

    /** Changes the interleaved samples in place. */
    void apply(short[] samples, int channels, int rate) {
        PhoneConfig cfg = PhoneConfig.get();
        int[] db = {cfg.eqLow, cfg.eqMid, cfg.eqHigh};
        if (db[0] == 0 && db[1] == 0 && db[2] == 0) return;
        for (int b = 0; b < 3; b++) {
            if (db[b] == set[b]) continue;
            set[b] = db[b];
            design(b, db[b], Math.min(HZ[b], rate * 0.4), rate);
        }
        for (int i = 0; i < samples.length; i++) {
            int c = i % channels;
            double v = samples[i] * 0.8; // headroom for what is raised
            for (int b = 0; b < 3; b++) {
                double[] q = k[b], z = state[b][c];
                double out = q[0] * v + z[0];
                z[0] = q[1] * v - q[3] * out + z[1];
                z[1] = q[2] * v - q[4] * out;
                v = out;
            }
            samples[i] = (short) Math.max(-32768, Math.min(32767, Math.round(v)));
        }
    }

    private void design(int band, int db, double hz, int rate) {
        double a = Math.pow(10, db / 40.0), w = 2 * Math.PI * hz / rate, cos = Math.cos(w);
        double alpha = Math.sin(w) / 2 * (band == 1 ? 1 / 0.8 : Math.sqrt(2));
        double b0, b1, b2, a0, a1, a2;
        if (band == 1) {
            b0 = 1 + alpha * a;
            b1 = -2 * cos;
            b2 = 1 - alpha * a;
            a0 = 1 + alpha / a;
            a1 = -2 * cos;
            a2 = 1 - alpha / a;
        } else {
            double s = band == 0 ? 1 : -1, r = 2 * Math.sqrt(a) * alpha;
            b0 = a * (a + 1 - s * (a - 1) * cos + r);
            b1 = 2 * s * a * (a - 1 - s * (a + 1) * cos);
            b2 = a * (a + 1 - s * (a - 1) * cos - r);
            a0 = a + 1 + s * (a - 1) * cos + r;
            a1 = -2 * s * (a - 1 + s * (a + 1) * cos);
            a2 = a + 1 + s * (a - 1) * cos - r;
        }
        k[band][0] = b0 / a0;
        k[band][1] = b1 / a0;
        k[band][2] = b2 / a0;
        k[band][3] = a1 / a0;
        k[band][4] = a2 / a0;
    }
}
