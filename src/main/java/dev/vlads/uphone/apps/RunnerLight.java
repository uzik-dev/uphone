package dev.vlads.uphone.apps;

import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * The light of the run, worked out after everything is drawn: {@link RunnerScene} leaves for every pixel its plain
 * colour, depth, the face it belongs to, the relief and roughness of its texel and what it is made of; here each pixel
 * gets the sun through that relief, soft shadows, occlusion, scattering, rim light, water, fog, bloom and the ACES
 * filmic curve. All numbers are linear light until the very end.
 */
final class RunnerLight {
    /** What a pixel is made of. */
    static final byte SKY = 0, SOLID = 1, LEAF = 2, FIGURE = 3, GLOW = 4, WATER = 5, ICE = 6, SNOW = 7, PRELIT = 8;
    /** Towards the sun. */
    static final float SUN_X = -0.5f, SUN_Y = 0.743f, SUN_Z = -0.446f;
    private static final float EXPOSURE = 0.62f;

    /** sRGB byte to linear light; a picture's byte to the light that comes out of the curve looking like it. */
    private static final float[] LIN = new float[256], SHOWN = new float[256];
    /** Linear light to the byte on screen: exposure, ACES filmic, gamma. */
    private static final byte[] OUT = new byte[4096];
    private static final float OUT_SCALE = 4095f / 8f;
    private static final float[] NOISE = new float[256 * 256];

    static {
        for (int i = 0; i < 256; i++) {
            LIN[i] = (float) Math.pow(i / 255.0, 2.2);
            float want = Math.min(0.82f, LIN[i]), low = 0, high = 16;
            for (int k = 0; k < 30; k++) {
                float mid = (low + high) / 2;
                if (aces(mid) < want) low = mid;
                else high = mid;
            }
            SHOWN[i] = low / EXPOSURE;
        }
        for (int i = 0; i < OUT.length; i++) {
            OUT[i] = (byte) Math.round(255 * Math.pow(Math.min(1, aces(i / OUT_SCALE * EXPOSURE)), 1 / 2.2));
        }
        // Value noise: random points every 8 cells, smoothly joined, in three octaves; it repeats every 256.
        java.util.Random random = new java.util.Random(5);
        for (int step = 32, amp = 4; step >= 8; step /= 2, amp /= 2) {
            int n = 256 / step;
            float[] points = new float[n * n];
            for (int i = 0; i < points.length; i++) points[i] = random.nextFloat();
            for (int y = 0; y < 256; y++) {
                for (int x = 0; x < 256; x++) {
                    int x0 = x / step, y0 = y / step, x1 = (x0 + 1) % n, y1 = (y0 + 1) % n;
                    float tx = smooth((x % step) / (float) step), ty = smooth((y % step) / (float) step);
                    float a = points[y0 * n + x0] + (points[y0 * n + x1] - points[y0 * n + x0]) * tx;
                    float b = points[y1 * n + x0] + (points[y1 * n + x1] - points[y1 * n + x0]) * tx;
                    NOISE[y * 256 + x] += (a + (b - a) * ty) * amp / 7f;
                }
            }
        }
    }

    private static float aces(float x) {
        return x * (2.51f * x + 0.03f) / (x * (2.43f * x + 0.59f) + 0.14f);
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    /** Smooth noise of 0..1; one unit is 8 cells of the tile, so features are about a unit wide. */
    static float noise(float x, float y) {
        float fx = x * 8, fy = y * 8;
        int ix = (int) Math.floor(fx), iy = (int) Math.floor(fy);
        float tx = fx - ix, ty = fy - iy;
        int a = (iy & 255) << 8, b = (iy + 1 & 255) << 8, l = ix & 255, r = ix + 1 & 255;
        float top = NOISE[a | l] + (NOISE[a | r] - NOISE[a | l]) * tx;
        float low = NOISE[b | l] + (NOISE[b | r] - NOISE[b | l]) * tx;
        return top + (low - top) * ty;
    }

    // ---- what the scene fills in ----

    private int w, h;
    byte[] kind, rough;
    short[] face, bump;
    /** Where the sun is kept off the ground, and by how high a thing; the feet of the things that stand. */
    float[] shadow, tall, contact;
    /** The world mirrored in the water: its colours, 0 where only the sky is, and their depth. */
    int[] mirror;
    float[] mirrorDepth;
    private float[] frames = new float[9 * 1024];
    private int faces;

    private float[] hdr, bloom, bloomNear, spare;
    private double[] sumShadow, sumTall, sumContact;

    void resize(int width, int height) {
        w = width;
        h = height;
        int n = w * h;
        kind = new byte[n];
        rough = new byte[n];
        face = new short[n];
        bump = new short[n];
        shadow = new float[n];
        tall = new float[n];
        contact = new float[n];
        mirror = new int[n];
        mirrorDepth = new float[n];
        hdr = new float[n * 3];
        int small = (w / 4 + 1) * (h / 4 + 1) * 3;
        bloom = new float[small];
        bloomNear = new float[small];
        spare = new float[small];
        int sum = (w + 1) * (h + 1);
        sumShadow = new double[sum];
        sumTall = new double[sum];
        sumContact = new double[sum];
    }

    void clear() {
        Arrays.fill(kind, SKY);
        Arrays.fill(shadow, 0);
        Arrays.fill(tall, 0);
        Arrays.fill(contact, 0);
        faces = 0;
        frame(0, 1, 0, 1, 0, 0, 0, 0, 1); // 0: the floor
    }

    /** A face's outward normal and the ways its picture runs, all of length one; the number to mark its pixels with. */
    int frame(float nx, float ny, float nz, float tx, float ty, float tz, float bx, float by, float bz) {
        if (faces >= 32000) return 0;
        if ((faces + 1) * 9 > frames.length) frames = Arrays.copyOf(frames, frames.length * 2);
        int i = faces * 9;
        frames[i] = nx;
        frames[i + 1] = ny;
        frames[i + 2] = nz;
        frames[i + 3] = tx;
        frames[i + 4] = ty;
        frames[i + 5] = tz;
        frames[i + 6] = bx;
        frames[i + 7] = by;
        frames[i + 8] = bz;
        return faces++;
    }

    // ---- the pass ----

    /** The camera, the stretch and the moment of one frame. */
    static final class View {
        float camX, camY, camZ, f, cx, horizon, sunX, sunY, distance, clock;
        /** Linear light of the sun and of the sky, and of the haze at the horizon. */
        float[] sun, sky;
        int fog;
        float fogFrom, fogTo, density;
        boolean shafts, ice;
    }

    void resolve(int[] pixels, float[] depth, float[] vignette, View v) {
        sum(shadow, sumShadow);
        sum(tall, sumTall);
        sum(contact, sumContact);
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) shade(pixels, depth, v, x, y);
        });
        glare(v);
        IntStream.range(0, h).parallel().forEach(y -> develop(pixels, vignette, y));
    }

    private void sum(float[] in, double[] out) {
        for (int y = 0; y < h; y++) {
            double row = 0;
            for (int x = 0; x < w; x++) {
                row += in[y * w + x];
                out[(y + 1) * (w + 1) + x + 1] = out[y * (w + 1) + x + 1] + row;
            }
        }
    }

    private float average(double[] sum, int x, int y, int r) {
        int x0 = Math.max(0, x - r), x1 = Math.min(w, x + r + 1), y0 = Math.max(0, y - r), y1 = Math.min(h, y + r + 1);
        double s = sum[y1 * (w + 1) + x1] - sum[y0 * (w + 1) + x1] - sum[y1 * (w + 1) + x0] + sum[y0 * (w + 1) + x0];
        return (float) (s / ((x1 - x0) * (y1 - y0)));
    }

    private void shade(int[] pixels, float[] depth, View v, int x, int y) {
        int at = y * w + x, color = pixels[at];
        byte what = kind[at];
        int r8 = color >> 16 & 255, g8 = color >> 8 & 255, b8 = color & 255;
        float iz = depth[at];
        if (what == SKY || iz <= 0) {
            put(at, SHOWN[r8], SHOWN[g8], SHOWN[b8]);
            return;
        }
        float z = 1 / iz;
        float wx = v.camX + (x + 0.5f - v.cx) * z / v.f, wy = v.camY + (v.horizon - y - 0.5f) * z / v.f, wz = v.camZ + z;
        float along = v.distance + wz;
        float vx = v.camX - wx, vy = v.camY - wy, vz = -z;
        float length = (float) Math.sqrt(vx * vx + vy * vy + vz * vz);
        vx /= length;
        vy /= length;
        vz /= length;
        float r = LIN[r8], g = LIN[g8], b = LIN[b8];

        if (what == GLOW) {
            r *= 2.6f;
            g *= 2.6f;
            b *= 2.6f;
        } else if (what == WATER || what == ICE) {
            float speed = v.ice ? 0 : v.clock, amp = v.ice ? 0.06f : 0.34f;
            float px = wx * 0.9f + speed * 0.35f, pz = along * 0.9f + speed * 0.2f;
            float qx = wx * 2.1f - speed * 0.5f, qz = along * 2.1f + speed * 0.45f;
            float here = noise(px, pz) + 0.5f * noise(qx, qz);
            float dx = noise(px + 0.15f, pz) + 0.5f * noise(qx + 0.15f, qz) - here;
            float dz = noise(px, pz + 0.15f) + 0.5f * noise(qx, qz + 0.15f) - here;
            float nx = -dx * amp * 4, nz = -dz * amp * 4, k = 1 / (float) Math.sqrt(nx * nx + 1 + nz * nz);
            nx *= k;
            nz *= k;
            float ny = k;
            // The mirrored world, shaken by the ripples; where it holds nothing, the sky as far above the horizon.
            int sx = clamp(x + (int) (nx * v.f * 0.12f), 0, w - 1), sy = clamp(y + (int) (nz * v.f * 0.12f), 0, h - 1);
            int seen = mirror[sy * w + sx];
            if (seen == 0) seen = pixels[clamp((int) (2 * v.horizon) - sy, 0, (int) v.horizon) * w + sx];
            float cos = Math.max(0, nx * vx + ny * vy + nz * vz), grazing = 1 - cos;
            float fresnel = 0.16f + 0.84f * grazing * grazing * grazing;
            // Sun through the ripples draws a net of light on the bed.
            float one = noise(wx * 1.6f + speed * 0.4f, along * 1.6f), two = noise(wx * 1.6f - speed * 0.3f + 7, along * 1.6f + 3);
            float net = 1 - Math.min(1, Math.abs(one - two) * 6);
            net = net * net * net * (v.ice ? 0.15f : 0.5f);
            float dr = v.ice ? 0.22f : 0.012f, dg = v.ice ? 0.40f : 0.11f, db = v.ice ? 0.58f : 0.2f;
            r = dr * (v.sky[0] + v.sun[0] * 0.6f) + net * 0.25f * v.sun[0];
            g = dg * (v.sky[1] + v.sun[1] * 0.6f) + net * 0.45f * v.sun[1];
            b = db * (v.sky[2] + v.sun[2] * 0.6f) + net * 0.45f * v.sun[2];
            r += (SHOWN[seen >> 16 & 255] - r) * fresnel;
            g += (SHOWN[seen >> 8 & 255] - g) * fresnel;
            b += (SHOWN[seen & 255] - b) * fresnel;
            // Glints: the sun of the picture stands ahead, so its path on the water runs towards the runner.
            float off = (x - v.sunX) / w + nx * 1.6f;
            float spark = Math.max(0, noise(wx * 5 + speed, along * 5 - speed) - 0.68f) * 5 * Math.max(0, 1 - off * off * 7);
            r += spark * v.sun[0] * 3;
            g += spark * v.sun[1] * 3;
            b += spark * v.sun[2] * 3;
        } else if (what == PRELIT || what == LEAF) {
            // Ray traced ahead of time: only scattering through the leaves and the rim against the sky are added.
            r = SHOWN[r8];
            g = SHOWN[g8];
            b = SHOWN[b8];
            if (what == LEAF) {
                float through = 0.10f + 0.5f * Math.max(0, 1 - Math.abs(x - v.sunX) / (w * 0.7f));
                float edge = edge(depth, x, y, iz, 2);
                r += LIN[r8] * v.sun[0] * through * (0.5f + edge * 1.6f);
                g += LIN[g8] * v.sun[1] * through * (0.8f + edge * 1.8f);
                b += LIN[b8] * v.sun[2] * through * 0.2f;
            }
        } else {
            int i = (face[at] & 0xFFFF) * 9;
            float nx = frames[i], ny = frames[i + 1], nz = frames[i + 2];
            boolean floor = face[at] == 0, upright = Math.abs(ny) < 0.5f;
            // The normal map: the relief of the texel tips the face's normal.
            float tu = (byte) (bump[at] >> 8) / 127f, tv = (byte) bump[at] / 127f;
            float px = nx + frames[i + 3] * tu + frames[i + 6] * tv;
            float py = ny + frames[i + 4] * tu + frames[i + 7] * tv;
            float pz = nz + frames[i + 5] * tu + frames[i + 8] * tv;
            float k = 1 / (float) Math.sqrt(px * px + py * py + pz * pz);
            px *= k;
            py *= k;
            pz *= k;
            float gloss = (rough[at] & 255) / 255f;
            float lit = Math.max(0, px * SUN_X + py * SUN_Y + pz * SUN_Z);
            float open = 1, sunlit = 1;
            if (floor) {
                // Noise breaks up the repeating tiles, and leaves damp patches that shine.
                float patch = noise(wx * 0.45f, along * 0.45f), grain = noise(wx * 3.1f, along * 3.1f);
                float tone = 0.62f + 0.55f * patch + 0.2f * grain;
                r *= tone;
                g *= tone * (1.04f - 0.08f * grain);
                b *= tone;
                float wet = clamp((noise(wx * 0.3f + 40, along * 0.22f) - 0.62f) * 7, 0, 1);
                gloss *= 1 - 0.75f * wet;
                r *= 1 - 0.25f * wet;
                g *= 1 - 0.25f * wet;
                b *= 1 - 0.2f * wet;
                // Soft directional shadows: the higher the thing that casts, the wider the half shadow.
                int wide = Math.max(2, (int) (v.f * iz * 1.2f));
                float near = average(sumShadow, x, y, wide);
                if (near > 0.001f) {
                    float high = average(sumTall, x, y, wide) / near;
                    int blur = clamp((int) (v.f * iz * (0.03f + 0.11f * high)), 1, 16);
                    sunlit = 1 - average(sumShadow, x, y, blur);
                }
                open -= 0.6f * average(sumContact, x, y, clamp((int) (v.f * iz * 0.28f), 1, 14));
            } else if (upright) {
                open = 0.62f + 0.38f * clamp(wy / 1.1f, 0, 1); // the foot of a wall sees less of the sky
            }
            open *= occlusion(depth, x, y, iz);
            // Light of the sky from above, of the ground from below.
            float up = 0.78f + 0.22f * py;
            float ar = v.sky[0] * up * open, ag = v.sky[1] * up * open, ab = v.sky[2] * up * open;
            float direct = lit * sunlit * (0.5f + 0.5f * open);
            float lr = ar + v.sun[0] * direct, lg = ag + v.sun[1] * direct, lb = ab + v.sun[2] * direct;
            // Subsurface scattering: light seeps round the edge of skin and snow and comes out tinted.
            if (what == FIGURE || what == SNOW) {
                float wrap = Math.max(0, (px * SUN_X + py * SUN_Y + pz * SUN_Z + 0.6f) / 1.6f - lit) + 0.06f;
                if (what == FIGURE) {
                    lr += v.sun[0] * wrap * 0.9f;
                    lg += v.sun[1] * wrap * 0.35f;
                    lb += v.sun[2] * wrap * 0.2f;
                } else {
                    float seep = wrap + (1 - sunlit) * 0.12f;
                    lr += v.sun[0] * seep * 0.25f;
                    lg += v.sun[1] * seep * 0.55f;
                    lb += v.sun[2] * seep * 0.9f;
                }
            }
            r *= lr;
            g *= lg;
            b *= lb;
            // Specular by the roughness map: smooth texels keep a small bright spot, rough ones a faint wide one.
            float hx = SUN_X + vx, hy = SUN_Y + vy, hz = SUN_Z + vz, hk = 1 / (float) Math.sqrt(hx * hx + hy * hy + hz * hz);
            float nh = Math.max(0, (px * hx + py * hy + pz * hz) * hk);
            float power = 2 / Math.max(0.02f, gloss * gloss * gloss) + 1;
            float spec = (float) Math.exp((nh - 1) * power) * (1 - gloss) * (1 - gloss) * Math.min(3, power * 0.06f) * sunlit;
            r += v.sun[0] * spec;
            g += v.sun[1] * spec;
            b += v.sun[2] * spec;
            // Fresnel: at a grazing angle every face picks up the sky.
            float grazing = 1 - Math.max(0, px * vx + py * vy + pz * vz);
            float g5 = grazing * grazing * grazing * grazing * grazing * (1 - gloss * 0.6f) * (what == FIGURE ? 0.04f : 0.25f) * open;
            float fr = LIN[v.fog >> 16 & 255], fg = LIN[v.fog >> 8 & 255], fb = LIN[v.fog & 255];
            r += fr * g5;
            g += fg * g5;
            b += fb * g5;
            // Rim light along the outline of the figures, strongest on the side of the sun.
            if (what == FIGURE) {
                float rim = edge(depth, x, y, iz, Math.max(1, w / 130));
                r += rim * (v.sun[0] * 0.35f + fr * 0.18f);
                g += rim * (v.sun[1] * 0.35f + fg * 0.18f);
                b += rim * (v.sun[2] * 0.35f + fb * 0.18f);
            }
        }

        // Volumetric fog: thick near the ground, drifting in clumps, brighter towards the sun.
        float clump = 0.35f + 1.3f * noise(wx * 0.12f + v.clock * 0.25f, along * 0.07f);
        float low = 0.25f + 0.75f / (1 + Math.max(0, wy) * Math.max(0, wy) * 0.5f);
        float amount = Math.max(0, length - 14) * v.density * clump * low;
        amount = amount / (1 + amount);
        float far = clamp((wz - v.fogFrom) / (v.fogTo - v.fogFrom), 0, 1);
        amount = Math.max(amount, far);
        if (amount > 0) {
            float dx = (x - v.sunX) / w, dy = (y - v.sunY) / w;
            float toward = v.shafts ? Math.max(0, 1 - (dx * dx + dy * dy) * 2.2f) * (1 - far) : 0;
            r += (SHOWN[v.fog >> 16 & 255] * (1 + toward * 0.22f) - r) * amount;
            g += (SHOWN[v.fog >> 8 & 255] * (1 + toward * 0.16f) - g) * amount;
            b += (SHOWN[v.fog & 255] * (1 + toward * 0.06f) - b) * amount;
        }
        put(at, r, g, b);
    }

    private void put(int at, float r, float g, float b) {
        hdr[at * 3] = r;
        hdr[at * 3 + 1] = g;
        hdr[at * 3 + 2] = b;
    }

    /** Ambient occlusion from depth: 1/z is straight along a flat face, so where it sags there is a corner. */
    private float occlusion(float[] depth, int x, int y, float iz) {
        float open = 1;
        for (int d = 2; d <= 6; d += 4) {
            if (x >= d && x < w - d) open -= corner((depth[y * w + x - d] + depth[y * w + x + d]) * 0.5f, iz);
            if (y >= d && y < h - d) open -= corner((depth[(y - d) * w + x] + depth[(y + d) * w + x]) * 0.5f, iz);
        }
        return Math.max(0.45f, open);
    }

    private static float corner(float around, float iz) {
        float sag = (around - iz) / iz;
        // A very deep sag is another thing in front, not a corner: it counts for less.
        return sag <= 0.004f ? 0 : sag < 0.08f ? Math.min(0.16f, (sag - 0.004f) * 5) : 0.06f;
    }

    /** 0..1: how much of the surroundings, a few pixels aside and above, lie well behind this pixel. */
    private float edge(float[] depth, int x, int y, float iz, int d) {
        float limit = iz * 0.9f, out = 0;
        if (x >= d && depth[y * w + x - d] < limit) out += 0.6f;
        if (x < w - d && depth[y * w + x + d] < limit) out += 0.3f;
        if (y >= d && depth[(y - d) * w + x] < limit) out += 0.5f;
        return Math.min(1, out);
    }

    /** Bloom of all that is brighter than white, in two widths, and shafts of light from the sun. */
    private void glare(View v) {
        int bw = w / 4 + 1, bh = h / 4 + 1;
        Arrays.fill(bloomNear, 0);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int at = y * w + x, i = at * 3;
                float peak = Math.max(hdr[i], Math.max(hdr[i + 1], hdr[i + 2]));
                float cut = kind[at] == GLOW ? 0.55f : kind[at] == SKY || kind[at] == PRELIT || kind[at] == LEAF ? 3.0f : 1.7f;
                if (peak <= cut) continue;
                float k = Math.min(3, peak - cut) / peak / 16f;
                int to = (y / 4 * bw + x / 4) * 3;
                bloomNear[to] += hdr[i] * k;
                bloomNear[to + 1] += hdr[i + 1] * k;
                bloomNear[to + 2] += hdr[i + 2] * k;
            }
        }
        blur(bloomNear, spare, bw, bh, 1);
        System.arraycopy(bloomNear, 0, bloom, 0, bloom.length);
        blur(bloom, spare, bw, bh, 4);
        for (int i = 0; i < bloom.length; i++) bloom[i] = bloomNear[i] * 0.55f + bloom[i] * 0.8f;
        if (!v.shafts) return;
        float sx = v.sunX / 4, sy = v.sunY / 4;
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) {
                float light = 0;
                for (int s = 1; s <= 16; s++) {
                    float t = s / 17f;
                    int px = clamp((int) ((x + (sx - x) * t) * 4) + 2, 0, w - 1), py = clamp((int) ((y + (sy - y) * t) * 4) + 2, 0, h - 1);
                    if (kind[py * w + px] != SKY) continue;
                    float dx = (px - v.sunX) / w, dy = (py - v.sunY) / w;
                    light += Math.max(0, 1 - (dx * dx + dy * dy) * 22);
                }
                float dx = (x - sx) * 4 / w, dy = (y - sy) * 4 / w;
                light *= 0.016f * Math.max(0, 1 - (dx * dx + dy * dy) * 0.55f);
                int to = (y * bw + x) * 3;
                bloom[to] += light * v.sun[0];
                bloom[to + 1] += light * v.sun[1];
                bloom[to + 2] += light * v.sun[2] * 0.7f;
            }
        }
    }

    private static void blur(float[] in, float[] spare, int bw, int bh, int r) {
        for (int pass = 0; pass < 2; pass++) {
            for (int y = 0; y < bh; y++) line(in, spare, y * bw * 3, 3, bw, r);
            for (int x = 0; x < bw; x++) line(spare, in, x * 3, bw * 3, bh, r);
        }
    }

    private static void line(float[] in, float[] out, int from, int step, int length, int r) {
        for (int c = 0; c < 3; c++) {
            float sum = 0;
            for (int k = -r; k <= r; k++) sum += in[from + c + clamp(k, 0, length - 1) * step];
            for (int i = 0; i < length; i++) {
                out[from + c + i * step] = sum / (2 * r + 1);
                sum += in[from + c + Math.min(length - 1, i + r + 1) * step] - in[from + c + Math.max(0, i - r) * step];
            }
        }
    }

    /** Adds the glare and turns the light into the picture: exposure, ACES filmic curve, gamma, darker corners. */
    private void develop(int[] pixels, float[] vignette, int y) {
        int bw = w / 4 + 1, bh = h / 4 + 1;
        float gy = Math.max(0, (y - 1.5f) / 4f);
        int y0 = (int) gy;
        float ty = gy - y0;
        for (int x = 0; x < w; x++) {
            float gx = Math.max(0, (x - 1.5f) / 4f);
            int x0 = (int) gx;
            float tx = gx - x0;
            int a = (y0 * bw + x0) * 3, right = x0 + 1 < bw ? 3 : 0, down = y0 + 1 < bh ? bw * 3 : 0;
            int at = y * w + x, color = 0xFF000000;
            float shade = vignette[at];
            for (int c = 0; c < 3; c++) {
                int i = a + c;
                float light = (bloom[i] * (1 - tx) + bloom[i + right] * tx) * (1 - ty)
                        + (bloom[i + down] * (1 - tx) + bloom[i + down + right] * tx) * ty;
                float value = (hdr[at * 3 + c] + light) * shade;
                color |= (OUT[Math.min(4095, (int) (value * OUT_SCALE))] & 255) << (16 - c * 8);
            }
            pixels[at] = color;
        }
    }

    private static int clamp(int v, int low, int high) {
        return v < low ? low : Math.min(v, high);
    }

    private static float clamp(float v, float low, float high) {
        return v < low ? low : Math.min(v, high);
    }
}
