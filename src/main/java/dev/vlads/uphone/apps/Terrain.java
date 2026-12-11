package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Map;

/**
 * The map picture: the world seen from above in the colours of the game's own maps, one texel per block column
 * (or per 2, 4, 8 when zoomed out). Places once seen stay on it after their chunks unload.
 */
final class Terrain {
    /** Texels of the picture, enough for the open Duo; a narrower screen fills only the middle columns. */
    static final int TW = 312, TH = 232;
    static final Identifier TEXTURE = UPhone.id("map");
    private static final int UNKNOWN = 0xFFE4E1D8, UNKNOWN_2 = 0xFFDBD8CE, MAX_SEEN = 300_000;

    private final Map<Long, int[]> seen = new HashMap<>(); // column -> {colour, height}
    private DynamicTexture texture;
    private Level level;
    private long builtAt;
    /** World position of the middle of the picture, and blocks per texel. */
    int centerX, centerZ, step = 1;
    private int columns;

    /** Redraws when the view moved or the picture is a second old. {@code wide}: the columns that are in sight. */
    void update(double x, double z, int zoom, int wide) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        long now = System.currentTimeMillis();
        if (level != mc.level) {
            level = mc.level;
            seen.clear();
            builtAt = 0;
        }
        boolean moved = zoom != step || wide > columns || Math.abs(x - centerX) > 4 * zoom || Math.abs(z - centerZ) > 4 * zoom;
        if (now - builtAt < (moved ? 80 : columns > TW / 2 ? 3000 : 1000)) return;
        builtAt = now;
        step = zoom;
        columns = Math.min(wide, TW);
        centerX = (int) Math.floor(x);
        centerZ = (int) Math.floor(z);
        if (texture == null) {
            texture = new DynamicTexture(() -> "UPhone map", TW, TH, false);
            mc.getTextureManager().register(TEXTURE, texture);
        }
        if (seen.size() > MAX_SEEN) seen.clear();
        NativeImage img = texture.getPixels();
        boolean roofed = level.dimensionType().hasCeiling();
        int playerY = mc.player.getBlockY();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int first = (TW - columns) / 2;
        for (int i = 0; i < TW; i++) {
            if (i < first || i >= first + columns) {
                for (int j = 0; j < TH; j++) img.setPixel(i, j, UNKNOWN);
                continue;
            }
            int northHeight = Integer.MIN_VALUE;
            for (int j = 0; j < TH; j++) {
                int wx = centerX + (i - TW / 2) * step, wz = centerZ + (j - TH / 2) * step;
                int[] column = column(pos, wx, wz, roofed, playerY);
                if (column == null) {
                    img.setPixel(i, j, ((i - first) / 4 + j / 4) % 2 == 0 ? UNKNOWN : UNKNOWN_2);
                    northHeight = Integer.MIN_VALUE;
                    continue;
                }
                // Light from the north, as on the game's maps: slopes up are bright, slopes down are dark.
                int shade = northHeight == Integer.MIN_VALUE || column[1] == northHeight ? 232 : column[1] > northHeight ? 255 : 196;
                northHeight = column[1];
                img.setPixel(i, j, shaded(column[0], shade));
            }
        }
        texture.upload();
    }

    private int[] column(BlockPos.MutableBlockPos pos, int x, int z, boolean roofed, int playerY) {
        long key = (long) x << 32 | z & 0xFFFFFFFFL;
        if (!level.hasChunk(x >> 4, z >> 4)) return seen.get(key);
        int min = level.getMinY(), y;
        if (roofed) { // under a roof (the Nether) look down from just above the player
            y = playerY + 12;
            while (y > min && !level.getBlockState(pos.set(x, y, z)).isAir()) y--;
            while (y > min && level.getBlockState(pos.set(x, y, z)).isAir()) y--;
        } else {
            y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
        }
        int color = 0;
        for (; y >= min; y--) {
            pos.set(x, y, z);
            color = level.getBlockState(pos).getMapColor(level, pos).col;
            if (color != 0) break; // glass and flowers have no map colour: take what is under them
        }
        if (color == 0) return seen.get(key);
        int[] column = {color, y};
        seen.put(key, column);
        return column;
    }

    private static int shaded(int rgb, int shade) {
        int r = (rgb >> 16 & 255) * shade / 255, g = (rgb >> 8 & 255) * shade / 255, b = (rgb & 255) * shade / 255;
        return 0xFF000000 | r << 16 | g << 8 | b;
    }
}
