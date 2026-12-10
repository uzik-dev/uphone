package dev.vlads.uphone.audio;

/**
 * IMA ADPCM: four bits a sample, so speech at 16 kHz takes 8 KB a second, with no library. A block carries its own
 * starting point (predictor and step), so every block decodes on its own.
 */
public final class Adpcm {
    private static final int[] STEPS = {7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50,
            55, 60, 66, 73, 80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449,
            494, 544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749,
            3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899,
            15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767};
    private static final int[] INDEX = {-1, -1, -1, -1, 2, 4, 6, 8};
    private static final int HEADER = 4;

    private Adpcm() {
    }

    /** {@code length} samples (even) as a block. {@code step} is kept between calls so the sound stays clean. */
    public static byte[] encode(short[] pcm, int length, int[] step) {
        int n = length & ~1;
        byte[] out = new byte[HEADER + n / 2];
        int predictor = n > 0 ? pcm[0] : 0, index = Math.max(0, Math.min(88, step[0]));
        out[0] = (byte) predictor;
        out[1] = (byte) (predictor >> 8);
        out[2] = (byte) index;
        for (int i = 0; i < n; i++) {
            int size = STEPS[index], diff = pcm[i] - predictor, code = 0;
            if (diff < 0) {
                code = 8;
                diff = -diff;
            }
            int delta = size >> 3;
            if (diff >= size) {
                code |= 4;
                diff -= size;
                delta += size;
            }
            if (diff >= size >> 1) {
                code |= 2;
                diff -= size >> 1;
                delta += size >> 1;
            }
            if (diff >= size >> 2) {
                code |= 1;
                delta += size >> 2;
            }
            predictor = clamp((code & 8) != 0 ? predictor - delta : predictor + delta);
            index = Math.max(0, Math.min(88, index + INDEX[code & 7]));
            out[HEADER + i / 2] |= (byte) ((i & 1) == 0 ? code : code << 4);
        }
        step[0] = index;
        return out;
    }

    /** The samples of a block that starts at {@code offset} and runs to the end of the array. */
    public static short[] decode(byte[] data, int offset) {
        int bytes = data.length - offset - HEADER;
        if (bytes <= 0) return new short[0];
        short[] out = new short[bytes * 2];
        int predictor = (short) ((data[offset] & 255) | data[offset + 1] << 8);
        int index = Math.max(0, Math.min(88, data[offset + 2] & 255));
        for (int i = 0; i < out.length; i++) {
            int b = data[offset + HEADER + i / 2];
            int code = (i & 1) == 0 ? b & 15 : b >> 4 & 15;
            int size = STEPS[index], delta = size >> 3;
            if ((code & 4) != 0) delta += size;
            if ((code & 2) != 0) delta += size >> 1;
            if ((code & 1) != 0) delta += size >> 2;
            predictor = clamp((code & 8) != 0 ? predictor - delta : predictor + delta);
            index = Math.max(0, Math.min(88, index + INDEX[code & 7]));
            out[i] = (short) predictor;
        }
        return out;
    }

    private static int clamp(int v) {
        return Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, v));
    }
}
