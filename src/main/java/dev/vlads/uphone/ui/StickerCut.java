package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stickers trimmed to the back they are on: nothing past the edge of the body and nothing over a lens or the flash.
 * A sticker that needs no trimming is drawn with its own picture; the others get a texture of their own, made once.
 */
final class StickerCut {
    /** The whole back; the raised camera block only (seen on the 3D phone); the lower half of a shut clamshell. */
    enum Layer {BACK, CAMERA, SHUT}

    private static final int SIDE = 160, KEPT = 64;
    private static final Map<String, Identifier> CUTS = new LinkedHashMap<>(16, 0.75f, true);
    private static final Map<Identifier, Source> SOURCES = new HashMap<>();
    private static int named;

    private record Source(int w, int h, int[] pixels) {
    }

    private StickerCut() {
    }

    /** What to draw for a sticker on that make; null while its picture is not here or none of it would show. */
    static Identifier texture(PhoneModel make, int sticker, String owner, boolean cased, Layer layer) {
        Identifier from = Stickers.texture(Stickers.picture(sticker), owner);
        if (from == null) return null;
        float size = make.bodyW() * Stickers.width(sticker), half = size / 2;
        float cx = Stickers.x(sticker) * make.bodyW(), cy = Stickers.y(sticker) * make.bodyH();
        float cos = (float) Math.cos(Stickers.angle(sticker)), sin = (float) Math.sin(Stickers.angle(sticker));
        float out = cased ? 3.5f : 0; // a case is wider than the body
        float[] body = {-out, -out, make.bodyW() + out, make.bodyH() + out, make.frameR + out};
        float[] block = layer == Layer.CAMERA ? cased ? make.cameraArea() : make.plate() : null;
        float reach = half * (Math.abs(cos) + Math.abs(sin)); // half the box round the turned square
        if (layer == Layer.CAMERA && (block == null || cx + reach < block[0] || cx - reach > block[2]
                || cy + reach < block[1] || cy - reach > block[3])) return null;
        if (layer == Layer.BACK && untouched(make, body, cx, cy, half, cos, sin)) return PhoneModel.smooth(from);

        String key = make.ordinal() + " " + layer + " " + cased + " " + sticker + " " + from;
        Identifier kept = CUTS.get(key);
        if (kept != null) return kept;
        Source source = source(from);
        if (source == null) return PhoneModel.smooth(from);

        NativeImage cut = new NativeImage(SIDE, SIDE, false);
        float ppu = SIDE / size; // texture pixels to a unit of the phone
        float[][] optics = make.optics();
        float[] glass = make.backGlass();
        for (int j = 0; j < SIDE; j++) {
            float v = (j + 0.5f) / SIDE;
            for (int i = 0; i < SIDE; i++) {
                float u = (i + 0.5f) / SIDE;
                int color = sample(source, u, v);
                if (color >>> 24 == 0) {
                    cut.setPixel(i, j, color);
                    continue;
                }
                float dx = (u - 0.5f) * size, dy = (v - 0.5f) * size;
                float x = cx + dx * cos - dy * sin, y = cy + dx * sin + dy * cos;
                float show = cover(distance(body, x, y), ppu);
                if (block != null) show *= cover(distance(block, x, y), ppu);
                if (layer == Layer.SHUT) show *= cover(make.bodyH() / 2f - y, ppu);
                if (glass != null) show *= cover(-distance(glass, x, y), ppu);
                for (float[] o : optics) show *= cover(o[2] - (float) Math.hypot(x - o[0], y - o[1]), ppu);
                cut.setPixel(i, j, Math.round((color >>> 24) * show) << 24 | color & 0xFFFFFF);
            }
        }
        Identifier id = UPhone.id("sticker_cut/" + (named++));
        PhoneModel.register(id, cut, FilterMode.LINEAR);
        CUTS.put(key, id);
        var eldest = CUTS.entrySet().iterator();
        while (CUTS.size() > KEPT) {
            Minecraft.getInstance().getTextureManager().release(eldest.next().getValue());
            eldest.remove();
        }
        return id;
    }

    /** Drops what was made of a picture that is going away. */
    static void forget(Identifier from) {
        SOURCES.remove(from);
        CUTS.entrySet().removeIf(e -> {
            if (!e.getKey().endsWith(" " + from)) return false;
            Minecraft.getInstance().getTextureManager().release(e.getValue());
            return true;
        });
    }

    /** Whether the whole square is on the body and clear of the camera. */
    private static boolean untouched(PhoneModel make, float[] body, float cx, float cy, float half, float cos, float sin) {
        for (int i = -1; i <= 1; i += 2) {
            for (int j = -1; j <= 1; j += 2) {
                if (distance(body, cx + (i * cos - j * sin) * half, cy + (i * sin + j * cos) * half) > 0) return false;
            }
        }
        for (float[] o : make.optics()) { // the lens in the sticker's own frame
            float dx = o[0] - cx, dy = o[1] - cy;
            float lx = Math.abs(dx * cos + dy * sin) - half, ly = Math.abs(dy * cos - dx * sin) - half;
            if (Math.hypot(Math.max(lx, 0), Math.max(ly, 0)) < o[2]) return false;
        }
        float[] glass = make.backGlass();
        float reach = half * (Math.abs(cos) + Math.abs(sin));
        return glass == null || cx + reach < glass[0] || cx - reach > glass[2] || cy + reach < glass[1] || cy - reach > glass[3];
    }

    /** How far a point is outside a rounded rectangle (x0, y0, x1, y1, radius); negative inside. */
    private static float distance(float[] r, float x, float y) {
        float radius = r[4];
        float qx = Math.abs(x - (r[0] + r[2]) / 2) - ((r[2] - r[0]) / 2 - radius);
        float qy = Math.abs(y - (r[1] + r[3]) / 2) - ((r[3] - r[1]) / 2 - radius);
        return (float) Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - radius;
    }

    /** How much of a pixel shows, from how far outside the edge its middle is. */
    private static float cover(float outside, float ppu) {
        return Math.max(0, Math.min(1, 0.5f - outside * ppu));
    }

    /** Between the four source pixels round (u, v), weighted by their alpha so that edges do not darken. */
    private static int sample(Source s, float u, float v) {
        float fx = u * s.w - 0.5f, fy = v * s.h - 0.5f;
        int x = (int) Math.floor(fx), y = (int) Math.floor(fy);
        float tx = fx - x, ty = fy - y, alpha = 0, red = 0, green = 0, blue = 0;
        for (int k = 0; k < 4; k++) {
            int i = Math.max(0, Math.min(s.w - 1, x + (k & 1))), j = Math.max(0, Math.min(s.h - 1, y + (k >> 1)));
            int p = s.pixels[j * s.w + i];
            float weight = ((k & 1) == 0 ? 1 - tx : tx) * (k < 2 ? 1 - ty : ty) * (p >>> 24);
            alpha += weight;
            red += weight * (p >>> 16 & 0xFF);
            green += weight * (p >>> 8 & 0xFF);
            blue += weight * (p & 0xFF);
        }
        if (alpha <= 0) return 0x00FFFFFF;
        return Draw.safe(Math.round(alpha) << 24 | Math.round(red / alpha) << 16 | Math.round(green / alpha) << 8
                | Math.round(blue / alpha));
    }

    private static Source source(Identifier from) {
        Source source = SOURCES.get(from);
        if (source != null) return source;
        var resource = Minecraft.getInstance().getResourceManager().getResource(from);
        if (resource.isPresent()) {
            try (InputStream in = resource.get().open(); NativeImage all = NativeImage.read(in)) {
                source = read(all);
            } catch (IOException e) {
                UPhone.LOG.warn("Could not read the sticker {}", from, e);
            }
        } else if (Minecraft.getInstance().getTextureManager().getTexture(from) instanceof DynamicTexture made
                && made.getPixels() != null) {
            source = read(made.getPixels());
        }
        if (source != null) SOURCES.put(from, source);
        return source;
    }

    private static Source read(NativeImage all) {
        int w = all.getWidth(), h = all.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) pixels[y * w + x] = all.getPixel(x, y);
        }
        return new Source(w, h, pixels);
    }
}
