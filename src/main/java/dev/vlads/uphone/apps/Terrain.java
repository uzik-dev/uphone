package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * The map picture, drawn as a city map is: flat soft colours for the land and the water, white roads, parks with tree
 * dots, and what players built standing up from the ground with a shadow. One texel is one display unit; a cell of a
 * few texels stands for one block column (or a square of them when zoomed out). Places once seen stay on it after
 * their chunks unload.
 */
final class Terrain {
    /** Texels of the picture, enough for the open Duo; a narrower screen fills only the middle columns. */
    static final int TW = 624, TH = 464;
    static final Identifier TEXTURE = UPhone.id("map");
    static final int LAND = 0, PARK = 1, TREE = 2, WATER = 3, LAVA = 4, SAND = 5, SNOW = 6, ROCK = 7, ROAD = 8,
            BUILDING = 9, FIELD = 10, NETHER = 11;
    /** What a player put there: a road where it lies flat on the ground, a building where it stands above it. */
    private static final int MADE = 12;
    private static final int MAX_SEEN = 300_000, GROUND_DEPTH = 30;
    private static final int UNKNOWN = 0xFFE4E1D8, UNKNOWN_2 = 0xFFDDDAD1;
    private static final int[] FILL = {0xFFE9EFD9, 0xFFCBE8BC, 0xFFC4E3B2, 0xFFA6CCF2, 0xFFFFB463, 0xFFF4EAC9,
            0xFFF8FBFF, 0xFFE2E0DA, 0xFFFFFFFF, 0xFFE9EFD9, 0xFFEFE6B8, 0xFFEFD6D0};
    private static final int CASING = 0xFFC4BEB2, SHORE = 0xFF86B4E6, TREE_DOT = 0xFF9BCB87;

    private final Map<Long, Long> seen = new HashMap<>();
    private final Map<Block, Integer> kinds = new IdentityHashMap<>();
    private DynamicTexture texture;
    private Level level;
    private long builtAt;
    private boolean builtTilt;
    private int builtWide;
    private int[] pixels;
    /** World position of the middle of the picture, and texels per block. */
    double centerX, centerZ;
    float scale = 2;

    /** A column as the map sees it: what is there, how high the ground is, and for a building how far it stands up. */
    static int kind(long column) {
        return (int) (column >> 24 & 15);
    }

    static int height(long column) {
        return (int) (column >> 28 & 4095) - 2048;
    }

    static int rise(long column) {
        return (int) (column >> 40 & 255);
    }

    private static long column(int kind, int height, int rise, int color) {
        return color & 0xFFFFFFL | (long) kind << 24 | (long) (height + 2048 & 4095) << 28 | (long) rise << 40;
    }

    /**
     * Redraws when the view moved or the picture is a second old. {@code scale}: texels per block; {@code wide}: the
     * columns of texels that are in sight; {@code tilt}: buildings stand up.
     */
    void update(double x, double z, float scale, int wide, boolean tilt) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        long now = System.currentTimeMillis();
        forget(mc.level);
        wide = Math.min(wide, TW);
        boolean changed = scale != this.scale || wide > builtWide || tilt != builtTilt
                || Math.abs(x - centerX) * scale > 14 || Math.abs(z - centerZ) * scale > 14;
        if (now - builtAt < (changed ? 150 : wide > TW / 2 ? 3000 : 1200)) return;
        builtAt = now;
        builtTilt = tilt;
        builtWide = wide;
        this.scale = scale;
        centerX = Math.floor(x);
        centerZ = Math.floor(z);
        if (texture == null) {
            texture = new DynamicTexture(() -> "UPhone map", TW, TH, false);
            mc.getTextureManager().register(TEXTURE, texture);
            pixels = new int[TW * TH];
        }
        draw(wide, tilt, mc.player.getBlockY());
        NativeImage img = texture.getPixels();
        for (int j = 0; j < TH; j++) for (int i = 0; i < TW; i++) img.setPixel(i, j, pixels[j * TW + i]);
        texture.upload();
    }

    private void forget(Level now) {
        if (level == now) return;
        level = now;
        seen.clear();
        builtAt = 0;
    }

    private void draw(int wide, boolean tilt, int playerY) {
        // A cell is at least two texels: further out one column stands for a square of blocks.
        int blocks = Math.max(1, Math.round(2 / scale));
        int size = Math.max(1, Math.round(scale * blocks));
        int cols = wide / size + 2, rows = TH / size + 2;
        int left = TW / 2 - cols / 2 * size, top = TH / 2 - rows / 2 * size;
        int fromX = (int) centerX - cols / 2 * blocks, fromZ = (int) centerZ - rows / 2 * blocks;
        long[] cells = new long[cols * rows];
        boolean[] known = new boolean[cols * rows];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        boolean roofed = level.dimensionType().hasCeiling();
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                Long c = read(pos, fromX + i * blocks, fromZ + j * blocks, roofed, playerY);
                if (c == null) continue;
                cells[j * cols + i] = c;
                known[j * cols + i] = true;
            }
        }
        for (int j = 0; j < TH; j++) {
            for (int i = 0; i < TW; i++) pixels[j * TW + i] = (i / 8 + j / 8) % 2 == 0 ? UNKNOWN : UNKNOWN_2;
        }

        // The ground.
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                int at = j * cols + i;
                if (!known[at]) continue;
                long c = cells[at];
                int kind = kind(c), x = left + i * size, y = top + j * size;
                int color = FILL[kind];
                // Hills show by their shade: a step up to the north is darker, a step down lighter.
                if (kind != WATER && kind != ROAD && kind != BUILDING && j > 0 && known[at - cols]) {
                    int step = Integer.signum(height(c) - height(cells[at - cols]));
                    if (step != 0) color = lit(color, step > 0 ? 106 : 93);
                }
                fill(x, y, size, size, color);
                if (size < 4) continue;
                if (kind == ROAD) { // a casing where the road ends
                    if (i > 0 && known[at - 1] && kind(cells[at - 1]) != ROAD) fill(x, y, 1, size, CASING);
                    if (i + 1 < cols && known[at + 1] && kind(cells[at + 1]) != ROAD) fill(x + size - 1, y, 1, size, CASING);
                    if (j > 0 && known[at - cols] && kind(cells[at - cols]) != ROAD) fill(x, y, size, 1, CASING);
                    if (j + 1 < rows && known[at + cols] && kind(cells[at + cols]) != ROAD) fill(x, y + size - 1, size, 1, CASING);
                } else if (kind == WATER) {
                    if (i > 0 && known[at - 1] && kind(cells[at - 1]) != WATER) fill(x, y, 1, size, SHORE);
                    if (j > 0 && known[at - cols] && kind(cells[at - cols]) != WATER) fill(x, y, size, 1, SHORE);
                }
            }
        }
        // Tree dots, a little off the grid.
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                if (!known[j * cols + i] || kind(cells[j * cols + i]) != TREE) continue;
                int hash = (fromX + i * blocks) * 734287 ^ (fromZ + j * blocks) * 912271;
                if ((hash >>> 4 & 3) != 0) continue;
                dot(left + i * size + (hash >>> 8 & 3) - 1, top + j * size + (hash >>> 12 & 3) - 1, Math.max(2, size * 3 / 4), TREE_DOT);
            }
        }
        // Shadows, then the buildings from north to south, so that the nearer one covers the one behind.
        int shadow = tilt ? Math.max(2, size) : 0;
        boolean[] shaded = shadow == 0 ? null : new boolean[TW * TH];
        for (int j = 0; shaded != null && j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                if (!known[j * cols + i] || kind(cells[j * cols + i]) != BUILDING) continue;
                int x = left + i * size + shadow, y = top + j * size + shadow;
                for (int v = Math.max(0, y); v < Math.min(TH, y + size); v++) {
                    for (int u = Math.max(0, x); u < Math.min(TW, x + size); u++) {
                        if (shaded[v * TW + u]) continue;
                        shaded[v * TW + u] = true;
                        pixels[v * TW + u] = lit(pixels[v * TW + u], 84);
                    }
                }
            }
        }
        for (int j = 0; j < rows; j++) {
            for (int i = 0; i < cols; i++) {
                int at = j * cols + i;
                if (!known[at] || kind(cells[at]) != BUILDING) continue;
                long c = cells[at];
                int x = left + i * size, y = top + j * size;
                int up = tilt ? up(c, size, blocks) : 0;
                int roof = mix((int) c & 0xFFFFFF, 0xF2EEE6, 55);
                if (up > 0) fill(x, y + size - up, size, up, lit(roof, 76));
                fill(x, y - up, size, size, roof);
                int edge = lit(roof, 86);
                if (!joins(cells, known, at - cols, j > 0, c, size, blocks, tilt)) fill(x, y - up, size, 1, edge);
                if (!joins(cells, known, at - 1, i > 0, c, size, blocks, tilt)) fill(x, y - up, 1, size, edge);
                if (!joins(cells, known, at + 1, i + 1 < cols, c, size, blocks, tilt)) fill(x + size - 1, y - up, 1, size, edge);
                if (!joins(cells, known, at + cols, j + 1 < rows, c, size, blocks, tilt)) fill(x, y - up + size - 1, size, 1, edge);
            }
        }
    }

    /** How many texels a building stands up. */
    private static int up(long c, int size, int blocks) {
        return Math.max(1, Math.min(10, rise(c)) * size / (blocks * 2));
    }

    private static boolean joins(long[] cells, boolean[] known, int at, boolean inside, long c, int size, int blocks, boolean tilt) {
        return inside && known[at] && kind(cells[at]) == BUILDING && (!tilt || up(cells[at], size, blocks) == up(c, size, blocks));
    }

    private void fill(int x, int y, int w, int h, int argb) {
        for (int j = Math.max(0, y); j < Math.min(TH, y + h); j++) {
            int from = Math.max(0, x), to = Math.min(TW, x + w);
            if (to > from) Arrays.fill(pixels, j * TW + from, j * TW + to, argb);
        }
    }

    private void dot(int cx, int cy, int r, int argb) {
        for (int y = -r; y <= r; y++) {
            int half = (int) Math.sqrt(r * r - y * y);
            fill(cx - half, cy + y, half * 2 + 1, 1, argb);
        }
    }

    private static int lit(int argb, int percent) {
        return mixed(Math.min(255, (argb >> 16 & 255) * percent / 100), Math.min(255, (argb >> 8 & 255) * percent / 100),
                Math.min(255, (argb & 255) * percent / 100));
    }

    private static int mix(int a, int b, int percentB) {
        int q = 100 - percentB;
        return mixed(((a >> 16 & 255) * q + (b >> 16 & 255) * percentB) / 100, ((a >> 8 & 255) * q + (b >> 8 & 255) * percentB) / 100,
                ((a & 255) * q + (b & 255) * percentB) / 100);
    }

    private static int mixed(int r, int g, int b) {
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** The column at (x, z): as it is now when its chunk is loaded, as last seen otherwise, null when never seen. */
    Long at(int x, int z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return null;
        forget(mc.level);
        return read(new BlockPos.MutableBlockPos(), x, z, level.dimensionType().hasCeiling(), mc.player.getBlockY());
    }

    private Long read(BlockPos.MutableBlockPos pos, int x, int z, boolean roofed, int playerY) {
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
        BlockState state = null;
        int color = 0;
        for (; y >= min; y--) {
            state = level.getBlockState(pos.set(x, y, z));
            color = state.getMapColor(level, pos).col;
            if (color != 0) break; // glass and flowers have no map colour: take what is under them
        }
        if (color == 0) return seen.get(key);
        int kind = kindOf(state), height = y, rise = 0;
        if (kind == MADE) {
            for (int v = y - 1; v >= Math.max(min, y - GROUND_DEPTH); v--) {
                BlockState below = level.getBlockState(pos.set(x, v, z));
                if (below.isAir()) continue;
                int under = kindOf(below);
                if (under != MADE && under != TREE) {
                    height = v;
                    break;
                }
            }
            // Nothing natural found under it: a tower over the void, or a roof over a very deep hall.
            if (height == y) height = y - 4;
            rise = Math.min(255, y - height);
            kind = rise <= 1 ? ROAD : BUILDING;
            if (kind == ROAD) rise = 0;
        }
        long column = column(kind, height, rise, color);
        if (seen.size() > MAX_SEEN) seen.clear();
        seen.put(key, column);
        return column;
    }

    private int kindOf(BlockState state) {
        int kind = kinds.computeIfAbsent(state.getBlock(), b -> named(BuiltInRegistries.BLOCK.getKey(b).getPath()));
        if (kind != MADE && kind != TREE && state.getFluidState().is(FluidTags.WATER)) return WATER;
        return kind;
    }

    /** What a block is on the map, told by its name. */
    private static int named(String n) {
        if (n.equals("lava")) return LAVA;
        if (n.equals("water")) return WATER;
        if (n.equals("dirt_path") || n.endsWith("rail")) return ROAD;
        if (n.endsWith("_ore") || n.equals("smooth_basalt")) return ROCK;
        if (has(n, "planks", "brick", "wool", "carpet", "concrete", "glazed", "stairs", "slab", "glass", "cobble", "smooth_", "quartz",
                "cut_", "polished_", "stripped_", "chiseled", "_fence", "_wall", "door", "lantern", "bookshelf", "crafting_table",
                "furnace", "chest", "bed", "barrel", "composter", "lectern", "copper") && !n.equals("bedrock")) return MADE;
        if (has(n, "leaves", "_log", "_wood", "mushroom_block", "wart_block", "_stem", "_hyphae", "bamboo", "cactus")) return TREE;
        if (has(n, "farmland", "wheat", "carrots", "potatoes", "beetroots", "hay_block", "pumpkin", "melon")) return FIELD;
        if (has(n, "grass", "moss", "fern", "vine", "lily", "azalea", "bush")) return PARK;
        if (has(n, "snow", "ice")) return SNOW;
        if (has(n, "netherrack", "nylium", "soul_", "basalt", "blackstone", "magma")) return NETHER;
        if (has(n, "sand", "terracotta")) return SAND;
        if (has(n, "stone", "deepslate", "andesite", "diorite", "granite", "tuff", "calcite", "gravel", "bedrock", "obsidian")) return ROCK;
        return LAND;
    }

    private static boolean has(String name, String... parts) {
        for (String p : parts) if (name.contains(p)) return true;
        return false;
    }
}
