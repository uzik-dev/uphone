package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.util.Arrays;

/**
 * The map in 3D: the land as a slab of blocks seen from a corner, as a world is shown on a server's web map. Every column
 * stands as high as it is, with a lit top, two shaded sides, and earth and stone where the slab is cut. Drawn from the
 * same columns as the flat map ({@link Terrain}), far to near, two texels to a display unit.
 */
final class IsoMap {
    static final Identifier TEXTURE = UPhone.id("map3d");
    /** Texels to a display unit. */
    static final int SS = 2;
    /** Height of one block on the picture, in shares of half a tile's width. */
    private static final float TALL = 1.1f;
    /** How far beyond the frame columns are still read, so that towers and valleys do not pop in. */
    private static final int REACH = 80, DEPTH = 5;
    private static final int SKY = 0xFF9DABB7, DIRT = 0x8A6444, STONE = 0x77787C, GRASS = 0x6E9C3C;

    private final Terrain terrain;
    private DynamicTexture texture;
    private int tw, th;
    private int[] pixels;
    /** Which column is seen at each texel, for taps. */
    private long[] under;
    private long builtAt;
    private net.minecraft.world.level.Level level;
    /** What the picture was drawn for: its middle, the height that lies on it, half a tile in texels, the turn. */
    double centerX, centerZ, baseY;
    int half = 6, turn;

    IsoMap(Terrain terrain) {
        this.terrain = terrain;
    }

    int width() {
        return tw;
    }

    int height() {
        return th;
    }

    boolean ready() {
        return texture != null;
    }

    /** World offset to the view's own axes: u goes down to the right, v down to the left. */
    static double u(double dx, double dz, int turn) {
        return switch (turn) {
            case 1 -> -dz;
            case 2 -> -dx;
            case 3 -> dz;
            default -> dx;
        };
    }

    static double v(double dx, double dz, int turn) {
        return switch (turn) {
            case 1 -> dx;
            case 2 -> -dz;
            case 3 -> -dx;
            default -> dz;
        };
    }

    /** Where a point stands, in display units from the middle of the view whose middle is (cx, cz, base). */
    static float[] project(double x, double y, double z, double cx, double cz, double base, int half, int turn) {
        double u = u(x - cx, z - cz, turn), v = v(x - cx, z - cz, turn);
        return new float[]{(float) ((u - v) * half / SS), (float) (((u + v) * half / 2 - (y - base) * half * TALL) / SS)};
    }

    /** A move of the finger, in display units, as a move over the ground. */
    static double[] ground(double mx, double my, int half, int turn) {
        double a = mx * SS / half, b = my * SS * 2 / half;
        double u = (a + b) / 2, v = (b - a) / 2;
        // Turning back is turning the other way.
        int back = (4 - turn) & 3;
        return new double[]{u(u, v, back), v(u, v, back)};
    }

    /** The column drawn at (px, py) display units from the middle of the picture, or null for the sky. */
    int[] pick(double px, double py) {
        if (under == null) return null;
        int x = (int) (tw / 2 + px * SS), y = (int) (th / 2 + py * SS);
        if (x < 0 || y < 0 || x >= tw || y >= th || under[y * tw + x] == Long.MIN_VALUE) return null;
        long key = under[y * tw + x];
        return new int[]{(int) (key >> 32), (int) key};
    }

    /** Redraws when the view moved, turned or zoomed, and a few seconds after the last time. */
    void update(double x, double z, int half, int turn, int wide, int tall) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        long now = System.currentTimeMillis();
        boolean stale = texture == null || level != mc.level || half != this.half || turn != this.turn
                || wide * SS != tw || tall * SS != th;
        double moved = Math.hypot(x - centerX, z - centerZ) * half / SS;
        if (!stale && now - builtAt < (moved > 16 ? 200 : 3000)) return;
        builtAt = now;
        level = mc.level;
        if (texture == null || wide * SS != tw || tall * SS != th) {
            tw = wide * SS;
            th = tall * SS;
            texture = new DynamicTexture(() -> "UPhone map 3D", tw, th, false);
            mc.getTextureManager().register(TEXTURE, texture);
            pixels = new int[tw * th];
            under = new long[tw * th];
        }
        this.half = half;
        this.turn = turn;
        centerX = Math.floor(x);
        centerZ = Math.floor(z);
        draw(mc);
        NativeImage img = texture.getPixels();
        for (int j = 0; j < th; j++) for (int i = 0; i < tw; i++) img.setPixel(i, j, pixels[j * tw + i]);
        texture.upload();
    }

    private void draw(Minecraft mc) {
        int side = tw / (2 * half) + 3, up = th / half + REACH / 2, down = th / half + REACH;
        int rows = up + down + 1, cols = side * 2 + 1;
        Long[] cells = new Long[rows * cols];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean roofed = mc.level.dimensionType().hasCeiling();
        int playerY = mc.player.getBlockY(), back = (4 - turn) & 3, lowest = Integer.MAX_VALUE;
        Long middle = terrain.column(pos, (int) centerX, (int) centerZ, roofed, playerY);
        baseY = middle != null ? Terrain.height(middle) + 1 : playerY;
        for (int r = 0; r < rows; r++) {
            int s = r - up; // u + v: how near the viewer
            for (int c = 0; c < cols; c++) {
                int d = c - side; // u - v: how far to the right
                if ((s + d & 1) != 0) continue;
                int u = (s + d) / 2, v = (s - d) / 2;
                // The block that covers the tile (u, v) .. (u + 1, v + 1) once the view is turned back.
                int x = (int) centerX + (int) Math.floor(u(u + 0.5, v + 0.5, back));
                int z = (int) centerZ + (int) Math.floor(v(u + 0.5, v + 0.5, back));
                Long column = terrain.column(pos, x, z, roofed, playerY);
                if (column == null) continue;
                cells[r * cols + c] = column;
                lowest = Math.min(lowest, top(column));
            }
        }
        Arrays.fill(pixels, SKY);
        Arrays.fill(under, Long.MIN_VALUE);
        if (lowest == Integer.MAX_VALUE) return;
        int floor = lowest - DEPTH;
        for (int r = 0; r < rows; r++) {
            int s = r - up;
            for (int c = 0; c < cols; c++) {
                Long column = cells[r * cols + c];
                if (column == null) continue;
                int d = c - side, u = (s + d) / 2, v = (s - d) / 2;
                int x = (int) centerX + (int) Math.floor(u(u + 0.5, v + 0.5, back));
                int z = (int) centerZ + (int) Math.floor(v(u + 0.5, v + 0.5, back));
                int top = top(column);
                float x0 = tw / 2f + d * half, y0 = th / 2f + s * half / 2f - (float) (top + 1 - baseY) * half * TALL;
                if (x0 + half <= 0 || x0 - half >= tw || y0 >= th) continue;
                Long left = cell(cells, rows, cols, r + 1, c - 1), right = cell(cells, rows, cols, r + 1, c + 1);
                block(column, x, z, x0, y0, left == null ? floor : top(left), right == null ? floor : top(right),
                        shadow(cells, rows, cols, r, c, top));
            }
        }
    }

    private static Long cell(Long[] cells, int rows, int cols, int r, int c) {
        return r < 0 || c < 0 || r >= rows || c >= cols ? null : cells[r * cols + c];
    }

    /** The sun stands to the left: a column is in shade when something that way rises above its line to the sun. */
    private static boolean shadow(Long[] cells, int rows, int cols, int r, int c, int top) {
        for (int k = 1; k <= 5; k++) {
            Long other = cell(cells, rows, cols, r - k, c - k); // k blocks against u
            if (other != null && top(other) > top + k) return true;
        }
        return false;
    }

    private static int top(long column) {
        return Terrain.height(column) + Terrain.rise(column);
    }

    /** One column: the top face, and the two near faces down to the columns in front. */
    private void block(long column, int x, int z, float x0, float y0, int leftTop, int rightTop, boolean shaded) {
        int top = top(column), kind = Terrain.kind(column), ground = Terrain.height(column);
        int color = shade(Terrain.color(column));
        int hash = x * 734287 ^ z * 912271;
        hash ^= hash >>> 13;
        int grain = kind == Terrain.WATER ? 98 + (hash >>> 3 & 3) : 93 + (hash >>> 3 & 7) * 2;
        int roof = lit(color, grain * (shaded ? 68 : 108) / 100);
        boolean built = kind == Terrain.BUILDING;
        int wall = built ? shade(Terrain.wall(column)) : color;
        long key = (long) x << 32 | z & 0xFFFFFFFFL;
        for (int dx = -half; dx < half; dx++) {
            int px = (int) Math.floor(x0 + dx);
            if (px < 0 || px >= tw) continue;
            float in = Math.abs(dx + 0.5f);
            int from = Math.round(y0 + in / 2), to = Math.round(y0 + half - in / 2);
            int below = dx < 0 ? leftTop : rightTop, lit = dx < 0 ? 82 : 60;
            // The top face, with a darker rim where the ground drops away, so that steps and roofs read.
            span(px, from, to, roof, key);
            if (below < top && to > from && half >= 4) span(px, to - 1, to, lit(roof, 84), key);
            for (int y = top; y > below; y--) {
                int face;
                if (built && y > ground) { // walls: floors of windows show how tall a house is
                    boolean window = half >= 4 && top - ground > 3 && (y - ground) % 3 == 2 && Math.abs(dx + half / 2 + (dx >= 0 ? -half : 0)) < half / 4 + 1;
                    face = window ? 0x2F4560 : wall;
                } else if (y == top) face = color;
                else if (kind == Terrain.TREE) face = lit(color, (hash + y * 31 >>> 2 & 3) == 0 ? 70 : 90) & 0xFFFFFF; // leaves all the way
                else if (kind == Terrain.WATER && y > top - 4) face = lit(color, 80) & 0xFFFFFF;
                // Cut earth: soil under grass, the same stuff under snow, sand and the rest, stone further down.
                else if (y > ground - 4) face = color == GRASS ? DIRT : lit(color, 88) & 0xFFFFFF;
                else face = (hash + y * 31 >>> 2 & 7) == 0 ? 0x57585C : STONE;
                int a = Math.round(to + (top - y) * half * TALL), b = Math.round(to + (top - y + 1) * half * TALL);
                if (a >= th) break;
                span(px, a, b, lit(face, (y & 1) == 0 ? lit : lit * 94 / 100), key);
            }
        }
    }

    private void span(int x, int from, int to, int argb, long key) {
        for (int y = Math.max(0, from); y < Math.min(th, to); y++) {
            pixels[y * tw + x] = argb;
            under[y * tw + x] = key;
        }
    }

    /** The game's map colours are loud: toned to what the land looks like. */
    private static int shade(int color) {
        return switch (color) {
            case 0x7FB238 -> GRASS;
            case 0x007C00 -> 0x3C7328;
            case 0x4040FF -> 0x35589F;
            case 0xF7E9A3 -> 0xE4D69E;
            case 0xA0A0FF -> 0xA5CBF5;
            case 0x707070 -> 0x86888B;
            case 0x976D4D -> 0x8F6A48;
            default -> color;
        };
    }

    private static int lit(int rgb, int percent) {
        return 0xFF000000 | Math.min(255, (rgb >> 16 & 255) * percent / 100) << 16
                | Math.min(255, (rgb >> 8 & 255) * percent / 100) << 8 | Math.min(255, (rgb & 255) * percent / 100);
    }
}
