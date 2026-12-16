package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * Dust and mud on the glass, painted per pixel into one texture: cloudy haze that settles thickest at the edges and in the
 * corners, a grain of specks and fibres, the oily rings of fingertips; and splashes of mud with a dark body, a lighter wet
 * rim, a gleam on the wet side and drips. A cloth wipes a clean streak, and the dust it pushes aside stays as a faint ridge
 * along the edges of the streak. The fixed parts (noise, blots, fingertips) are made once; the picture is repainted only
 * when the amounts or the wiped places change.
 */
final class Dirt {
    private static final int W = 192, H = 408;
    /** The sizes below were drawn for a texture 128 wide. */
    private static final float S = W / 128f;
    private static final float[] HAZE = new float[W * H], GRAIN = new float[W * H], MUD = new float[W * H], MUD_LIGHT = new float[W * H],
            PRINTS = new float[W * H], FIBRES = new float[W * H];
    private static DynamicTexture texture;
    private static Identifier id;
    private static NativeImage image;
    private static int paintedDust = -1, paintedMud = -1, paintedWipe = -1;
    private static long paintedAt;
    private static boolean ready;

    private Dirt() {
    }

    // ---- the fixed parts ----

    private static float hash(int x, int y, int seed) {
        int n = x * 73856093 ^ y * 19349663 ^ seed * 83492791;
        n ^= n >>> 13;
        n *= 0x5bd1e995;
        n ^= n >>> 15;
        return (n & 0xFFFFFF) / 16777216f;
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    private static float value(float x, float y, int seed) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = smooth(x - ix), fy = smooth(y - iy);
        float a = hash(ix, iy, seed), b = hash(ix + 1, iy, seed), c = hash(ix, iy + 1, seed), d = hash(ix + 1, iy + 1, seed);
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
    }

    private static float fbm(float x, float y, int seed) {
        float sum = 0, amp = 0.5f, norm = 0;
        for (int o = 0; o < 4; o++) {
            sum += amp * value(x, y, seed + o);
            norm += amp;
            x *= 2.03f;
            y *= 2.03f;
            amp *= 0.5f;
        }
        return sum / norm;
    }

    private static void make() {
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                HAZE[i] = fbm(x / (22f * S), y / (22f * S), 11);
                GRAIN[i] = hash(x, y, 5);
            }
        }
        // Fibres: short curved hairs.
        for (int k = 0; k < 26; k++) {
            float px = hash(k, 1, 21) * W, py = hash(k, 2, 21) * H, ang = hash(k, 3, 21) * 6.28f, len = (4 + hash(k, 4, 21) * 9) * S, bend = (hash(k, 5, 21) - 0.5f) * 0.5f;
            for (int s = 0; s < len * 2; s++) {
                int ix = Math.round(px), iy = Math.round(py);
                if (ix >= 0 && ix < W && iy >= 0 && iy < H) FIBRES[iy * W + ix] = Math.max(FIBRES[iy * W + ix], 0.6f + 0.4f * hash(k, s, 22));
                px += Math.cos(ang) * 0.5f;
                py += Math.sin(ang) * 0.5f;
                ang += bend * 0.2f;
            }
        }
        // Fingertips: a few oval prints made of fine ridges.
        for (int k = 0; k < 5; k++) {
            float cx = (0.18f + 0.64f * hash(k, 1, 31)) * W, cy = (0.2f + 0.62f * hash(k, 2, 31)) * H, tilt = (hash(k, 3, 31) - 0.5f) * 1.2f;
            float rx = (9 + hash(k, 4, 31) * 5) * S, ry = rx * 1.35f;
            for (int y = Math.max(0, (int) (cy - ry * 1.4f)); y < Math.min(H, cy + ry * 1.4f); y++) {
                for (int x = Math.max(0, (int) (cx - rx * 1.4f)); x < Math.min(W, cx + rx * 1.4f); x++) {
                    float dx = x - cx, dy = y - cy;
                    float rxr = dx * (float) Math.cos(tilt) + dy * (float) Math.sin(tilt), ryr = -dx * (float) Math.sin(tilt) + dy * (float) Math.cos(tilt);
                    float d = (float) Math.hypot(rxr / rx, ryr / ry);
                    if (d > 1.1f) continue;
                    float edge = 1 - smooth(Math.max(0, Math.min(1, (d - 0.55f) / 0.55f)));
                    float ridges = 0.5f + 0.5f * (float) Math.sin(d * 24 + fbm(x / (6f * S), y / (6f * S), 41) * 5);
                    PRINTS[y * W + x] = Math.max(PRINTS[y * W + x], edge * (0.35f + 0.65f * ridges) * (0.5f + 0.5f * hash(k, 9, 31)));
                }
            }
        }
        // Mud: splashes, each a soft blot with drops round it, and a drip running down from the big ones.
        float[] field = new float[W * H];
        for (int k = 0; k < 7; k++) {
            float bx = (0.12f + 0.76f * hash(k, 1, 51)) * W, by = (0.1f + 0.78f * hash(k, 2, 51)) * H, r = (5 + hash(k, 3, 51) * 9) * S;
            blob(field, bx, by, r, 1f);
            int drops = 5 + (int) (hash(k, 4, 51) * 6);
            for (int d = 0; d < drops; d++) {
                float a = hash(k * 16 + d, 5, 51) * 6.28f, dist = r * (1.3f + 2.3f * hash(k * 16 + d, 6, 51));
                blob(field, bx + (float) Math.cos(a) * dist, by + (float) Math.sin(a) * dist * 0.8f, (0.9f + hash(k * 16 + d, 7, 51) * 2.2f) * S, 1f);
            }
            if (r > 9 * S) { // a drip
                float len = (10 + hash(k, 8, 51) * 28) * S;
                for (float t = 0; t < len; t += 0.8f) blob(field, bx + (hash(k, 9, 51) - 0.5f) * r * 0.8f + (float) Math.sin(t * 0.15f) * 0.7f, by + r * 0.6f + t, (1.3f * (1 - t / len * 0.6f) + 0.5f) * S, 0.55f);
            }
        }
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float rough = (fbm(x / (5f * S), y / (5f * S), 61) - 0.5f) * 0.4f;
                MUD[y * W + x] = field[y * W + x] + rough * Math.min(1, field[y * W + x] * 1.2f);
            }
        }
        for (int y = 1; y < H - 1; y++) {
            for (int x = 1; x < W - 1; x++) {
                // the gleam: the side of a blot turned to the light (up and to the left)
                float gx = MUD[y * W + x + 1] - MUD[y * W + x - 1], gy = MUD[(y + 1) * W + x] - MUD[(y - 1) * W + x];
                MUD_LIGHT[y * W + x] = Math.max(-1, Math.min(1, (gx + gy) * 1.4f * S));
            }
        }
    }

    private static void blob(float[] field, float cx, float cy, float r, float strength) {
        int x0 = Math.max(0, (int) (cx - r * 2.2f)), x1 = Math.min(W - 1, (int) (cx + r * 2.2f));
        int y0 = Math.max(0, (int) (cy - r * 2.2f)), y1 = Math.min(H - 1, (int) (cy + r * 2.2f));
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                float d2 = ((x - cx) * (x - cx) + (y - cy) * (y - cy)) / (r * r);
                float v = strength * 1.25f / (1 + d2 * d2 * 1.6f) * (d2 < 5 ? 1 : 0);
                if (v > field[y * W + x]) field[y * W + x] = v;
                else field[y * W + x] += v * 0.15f;
            }
        }
    }

    // ---- painting ----

    private static float clamp(float v) {
        return v < 0 ? 0 : Math.min(1, v);
    }

    private static float step(float a, float b, float v) {
        return smooth(clamp((v - a) / (b - a)));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** How clean the glass is at a texture pixel, from the wipe grid (bilinear, so the streak has smooth edges). */
    private static float cleaned(float[] wiped, int gw, int gh, float nx, float ny) {
        float fx = nx * gw - 0.5f, fy = ny * gh - 0.5f;
        int x0 = (int) Math.floor(fx), y0 = (int) Math.floor(fy);
        float tx = fx - x0, ty = fy - y0;
        float a = at(wiped, gw, gh, x0, y0), b = at(wiped, gw, gh, x0 + 1, y0), c = at(wiped, gw, gh, x0, y0 + 1), d = at(wiped, gw, gh, x0 + 1, y0 + 1);
        return (a + (b - a) * tx) + ((c + (d - c) * tx) - (a + (b - a) * tx)) * ty;
    }

    private static float at(float[] g, int gw, int gh, int x, int y) {
        return g[Math.max(0, Math.min(gh - 1, y)) * gw + Math.max(0, Math.min(gw - 1, x))];
    }

    private static int rgba(int r, int g, int b, float a) {
        return Math.round(clamp(a) * 255) << 24 | Math.max(0, Math.min(255, r)) << 16 | Math.max(0, Math.min(255, g)) << 8 | Math.max(0, Math.min(255, b));
    }

    private static void paint(float dust, float mud, float[] wiped, int gw, int gh, int wipeKey) {
        if (!ready) {
            make();
            image = new NativeImage(W, H, false);
            texture = new DynamicTexture(() -> "UPhone dirt", image) {
                { // smooth when stretched over the glass
                    sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
                }
            };
            id = UPhone.id("dirt");
            Minecraft.getInstance().getTextureManager().register(id, texture);
            ready = true;
        }
        float wetness = clamp(mud * 1.25f);
        for (int y = 0; y < H; y++) {
            float ny = (y + 0.5f) / H;
            for (int x = 0; x < W; x++) {
                float nx = (x + 0.5f) / W;
                int i = y * W + x;
                float clean = clamp(cleaned(wiped, gw, gh, nx, ny) * 1.25f);
                // how much of the cloth's edge is here: dust is pushed to the sides of a streak and piles up there
                float ridge = 0;
                if (dust > 0.02f) {
                    float e = 1f / gw * 0.9f, f = 1f / gh * 0.9f;
                    float gx = cleaned(wiped, gw, gh, nx + e, ny) - cleaned(wiped, gw, gh, nx - e, ny);
                    float gy = cleaned(wiped, gw, gh, nx, ny + f) - cleaned(wiped, gw, gh, nx, ny - f);
                    ridge = clamp((float) Math.sqrt(gx * gx + gy * gy) * 1.6f) * (1 - clean * 0.3f);
                }
                float r = 0, g = 0, b = 0, a = 0; // straight colour, accumulated alpha
                if (dust > 0.02f) {
                    float edge = Math.min(Math.min(nx, 1 - nx) * W, Math.min(ny, 1 - ny) * H * 0.5f);
                    float settle = 0.6f + 0.6f * (float) Math.exp(-edge / (7f * S));
                    float cloud = 0.35f + 1.3f * HAZE[i];
                    float film = dust * settle * cloud * (1 - clean) * 0.5f;
                    film += ridge * dust * 0.3f;
                    // greasy prints show as a sheen where the dust was pressed flat
                    float print = PRINTS[i] * dust * (1 - clean);
                    float grain = GRAIN[i];
                    float speck = grain > 0.978f ? (grain - 0.978f) / 0.022f : 0;
                    float fibre = FIBRES[i] * dust * (1 - clean);
                    a = film + print * 0.26f + speck * dust * (1 - clean) * 0.65f + fibre * 0.6f;
                    float warm = 0.5f + 0.5f * HAZE[i];
                    r = lerp(200, 222, warm);
                    g = lerp(192, 212, warm);
                    b = lerp(176, 196, warm);
                    if (print > 0.05f) { // pressed flat: a little darker where it was, with a gleam on the ridges
                        r = lerp(r, 232, print * 0.5f);
                        g = lerp(g, 236, print * 0.5f);
                        b = lerp(b, 244, print * 0.5f);
                    }
                    if (speck > 0 || fibre > 0.2f) {
                        float s = Math.max(speck, fibre);
                        float dark = hash(x, y, 71) < 0.5f ? 0 : 1;
                        r = lerp(r, dark > 0 ? 96 : 255, s);
                        g = lerp(g, dark > 0 ? 86 : 250, s);
                        b = lerp(b, dark > 0 ? 70 : 238, s);
                    }
                }
                if (mud > 0.02f) {
                    // the mud film: a faint brown-green veil over everything that has not been wiped
                    float veil = mud * (1 - clean) * (0.04f + 0.06f * HAZE[i]);
                    float s = (MUD[i] * (0.42f + 0.58f * mud)) * (1 - clean * 1.1f);
                    float body = step(0.86f, 0.95f, s);
                    float rim = step(0.6f, 0.86f, s) * (1 - body);
                    float gleam = Math.max(0, MUD_LIGHT[i]) * body * wetness;
                    float shadow = Math.max(0, -MUD_LIGHT[i]) * body;
                    float dr = lerp(112, 66, wetness), dg = lerp(88, 45, wetness), db = lerp(60, 26, wetness);
                    dr = dr * (1 - shadow * 0.35f) + 255 * gleam * 0.55f;
                    dg = dg * (1 - shadow * 0.35f) + 255 * gleam * 0.55f;
                    db = db * (1 - shadow * 0.35f) + 255 * gleam * 0.5f;
                    float ma = Math.max(body * (0.9f - 0.1f * (1 - wetness)), Math.max(rim * 0.45f, veil));
                    float mr = body > 0.01f ? dr : rim > 0.01f ? 118 : 96;
                    float mg = body > 0.01f ? dg : rim > 0.01f ? 96 : 92;
                    float mb = body > 0.01f ? db : rim > 0.01f ? 62 : 60;
                    // lay it over the dust
                    float outA = ma + a * (1 - ma);
                    if (outA > 0) {
                        r = (mr * ma + r * a * (1 - ma)) / outA;
                        g = (mg * ma + g * a * (1 - ma)) / outA;
                        b = (mb * ma + b * a * (1 - ma)) / outA;
                    }
                    a = outA;
                }
                image.setPixel(x, y, rgba(Math.round(r), Math.round(g), Math.round(b), a));
            }
        }
        texture.upload();
        paintedWipe = wipeKey;
    }

    /** Draws the dirt over the glass at (x, y), w by h. */
    static void draw(GuiGraphicsExtractor g, float x, float y, float w, float h, float dust, float mud, float[] wiped, int gw, int gh, int wipeKey) {
        int d = Math.round(dust * 40), m = Math.round(mud * 40);
        long now = System.currentTimeMillis();
        boolean levels = d != paintedDust || m != paintedMud;
        // A wipe repaints at most about twenty times a second: the picture follows the finger closely enough.
        if (!ready || levels || wipeKey != paintedWipe && now - paintedAt > 50) {
            paintedDust = d;
            paintedMud = m;
            paintedAt = now;
            paint(dust, mud, wiped, gw, gh, wipeKey);
        }
        Draw.image(g, id, x, y, w, h, W, H);
    }
}
