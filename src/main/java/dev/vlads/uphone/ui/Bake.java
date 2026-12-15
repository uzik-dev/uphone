package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Pictures painted once in code and kept as textures: the frost on the glass and the bead of water. */
final class Bake {
    private static int counter;

    private Bake() {
    }

    /** Registers the pixels (ARGB, w by h) as a texture that is smoothed when it is stretched; hand it back to {@link #release}. */
    static Identifier texture(String name, int w, int h, int[] argb) {
        NativeImage img = new NativeImage(w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) img.setPixel(x, y, argb[y * w + x]);
        }
        Identifier id = UPhone.id("bake/" + name + "/" + counter++);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone " + name, img) {
            {
                this.sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            }
        });
        return id;
    }

    static void release(Identifier id) {
        Minecraft.getInstance().getTextureManager().release(id);
    }

    /** How much of a pixel at (x, y) is inside the rounded rectangle w by h with corner radius r, all in the same units; 1 inside, 0 outside, soft edge. */
    static float inside(float x, float y, float w, float h, float r, float scale) {
        return Math.max(0, Math.min(1, depth(x, y, w, h, r) * scale + 0.5f));
    }

    /** How far inside the rounded rectangle the point is (negative outside). */
    static float depth(float x, float y, float w, float h, float r) {
        float qx = Math.abs(x - w / 2) - (w / 2 - r), qy = Math.abs(y - h / 2) - (h / 2 - r);
        float outside = (float) Math.hypot(Math.max(qx, 0), Math.max(qy, 0)) + Math.min(Math.max(qx, qy), 0) - r;
        return -outside;
    }

    /** A steady number in 0..1 for a cell of a grid and a seed. */
    static float hash(int i, int j, int seed) {
        int n = i * 73856093 ^ j * 19349663 ^ seed * 83492791;
        n ^= n >>> 13;
        n *= 0x5bd1e995;
        n ^= n >>> 15;
        return (n & 0xFFFF) / 65536f;
    }

    /** Smooth value noise in 0..1 at (x, y), with cells of one unit. */
    static float noise(float x, float y, int seed) {
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        float fx = x - i, fy = y - j;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        float a = hash(i, j, seed), b = hash(i + 1, j, seed), c = hash(i, j + 1, seed), d = hash(i + 1, j + 1, seed);
        return (a + (b - a) * fx) + ((c + (d - c) * fx) - (a + (b - a) * fx)) * fy;
    }
}
