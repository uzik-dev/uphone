package dev.vlads.uphone.craft;

import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtAccounterException;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Litematica's schematic files, read without Litematica: which items a builder has to collect for one. Both methods
 * read the disk, so call them off the game thread.
 */
public final class Schematics {
    private static final long MAX_FILE = 32L << 20, MAX_NBT = 256L << 20, MAX_VOLUME = 128_000_000L;
    private static final int MAX_FILES = 500, DEPTH = 8, MAX_PALETTE = 1 << 20;

    /** {@code name} is the path inside the schematics folder, with forward slashes. */
    public record Entry(Path path, String name, long size) {
    }

    /** {@code unknown} counts blocks this game has no item for. */
    public record Contents(Map<Item, Long> items, long unknown) {
    }

    /** A file over the limits, as opposed to a broken one. */
    public static final class TooBig extends IOException {
        TooBig(String what) {
            super(what);
        }
    }

    private Schematics() {
    }

    public static Path folder() {
        return FabricLoader.getInstance().getGameDir().resolve("schematics");
    }

    /** Every .litematic in the folder and its subfolders, by name. */
    public static List<Entry> list() {
        List<Entry> found = new ArrayList<>();
        Path root = folder();
        if (!Files.isDirectory(root)) return found;
        try {
            Files.walkFileTree(root, java.util.EnumSet.noneOf(java.nio.file.FileVisitOption.class), DEPTH, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".litematic")) {
                        found.add(new Entry(file, root.relativize(file).toString().replace('\\', '/'), attrs.size()));
                    }
                    return found.size() < MAX_FILES ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException e) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            UPhone.LOG.warn("Could not list {}", root, e);
        }
        found.sort(Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        return found;
    }

    public static Contents read(Path file) throws IOException {
        if (Files.size(file) > MAX_FILE) throw new TooBig("The file is " + Files.size(file) + " bytes");
        // The quota stops a small file that unpacks to gigabytes.
        CompoundTag regions;
        try {
            regions = NbtIo.readCompressed(file, NbtAccounter.create(MAX_NBT)).getCompoundOrEmpty("Regions");
        } catch (NbtAccounterException e) {
            throw new TooBig(e.getMessage());
        }
        if (regions.keySet().isEmpty()) throw new IOException("No regions in " + file);
        Map<Item, Long> items = new HashMap<>();
        long unknown = 0, total = 0;
        for (String name : regions.keySet()) {
            CompoundTag region = regions.getCompoundOrEmpty(name);
            CompoundTag size = region.getCompoundOrEmpty("Size");
            long volume = 1;
            for (String axis : new String[]{"x", "y", "z"}) {
                long side = Math.abs((long) size.getIntOr(axis, 0)); // negative: the region grows the other way
                if (side > MAX_VOLUME) throw new TooBig("A side of " + side);
                volume *= side; // cannot overflow: both factors are within the limit
                if (volume > MAX_VOLUME) throw new TooBig("A volume over " + MAX_VOLUME);
            }
            total += volume;
            if (total > MAX_VOLUME) throw new TooBig("A volume over " + MAX_VOLUME);
            ListTag palette = region.getListOrEmpty("BlockStatePalette");
            if (volume == 0 || palette.isEmpty()) continue;
            if (palette.size() > MAX_PALETTE) throw new TooBig("A palette of " + palette.size());
            long[] data = region.getLongArray("BlockStates").orElseThrow(() -> new IOException("No blocks in " + file));
            long[] counts = count(data, volume, palette.size());
            for (int i = 0; i < counts.length; i++) {
                if (counts[i] == 0) continue;
                CompoundTag state = palette.getCompoundOrEmpty(i);
                if (!add(items, state.getStringOr("Name", ""), state.getCompoundOrEmpty("Properties"), counts[i])) {
                    unknown += counts[i];
                }
            }
        }
        return new Contents(items, unknown);
    }

    /** How often each palette entry occurs. Entries are packed with no padding, so one may sit across two longs. */
    private static long[] count(long[] data, long volume, int paletteSize) throws IOException {
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        if (data.length * 64L < volume * bits) throw new IOException("The block data is cut short");
        long mask = (1L << bits) - 1;
        long[] counts = new long[paletteSize];
        for (long i = 0; i < volume; i++) {
            long start = i * bits;
            int at = (int) (start >>> 6), off = (int) (start & 63);
            long v = data[at] >>> off;
            if (off + bits > 64) v |= data[at + 1] << (64 - off);
            int id = (int) (v & mask);
            if (id < paletteSize) counts[id]++;
        }
        return counts;
    }

    /** Adds what placing {@code n} blocks of this state takes. False when this game has no item for it. */
    private static boolean add(Map<Item, Long> items, String blockName, CompoundTag props, long n) {
        Identifier id = Identifier.tryParse(blockName);
        if (id == null) return false;
        String path = id.getNamespace().equals("minecraft") ? id.getPath() : "";
        // Names of older versions of the game.
        if (!BuiltInRegistries.BLOCK.containsKey(id)) {
            String renamed = switch (path) {
                case "grass" -> "short_grass";
                case "chain" -> "iron_chain";
                case "grass_path" -> "dirt_path";
                default -> null;
            };
            if (renamed == null) return false;
            id = Identifier.withDefaultNamespace(renamed);
            path = renamed;
        }

        // The other half of a door, a tall plant or a bed comes with the first.
        if (props.getStringOr("half", "").equals("upper") || props.getStringOr("part", "").equals("head")) return true;

        switch (path) {
            case "air", "cave_air", "void_air", "structure_void", "fire", "soul_fire", "nether_portal", "end_portal",
                 "end_gateway", "moving_piston", "piston_head", "frosted_ice" -> {
                return true;
            }
            case "water", "lava" -> { // only a source takes a bucket, flowing liquid comes by itself
                if (props.getStringOr("level", "0").equals("0")) {
                    put(items, path.equals("water") ? "water_bucket" : "lava_bucket", n);
                }
                return true;
            }
            case "bubble_column" -> {
                return put(items, "water_bucket", n);
            }
            case "water_cauldron", "lava_cauldron", "powder_snow_cauldron" -> {
                put(items, "cauldron", n);
                return put(items, path.replace("_cauldron", "_bucket"), n);
            }
            default -> {
            }
        }
        if (path.endsWith("candle_cake")) {
            put(items, "cake", n);
            return put(items, path.substring(0, path.length() - "_cake".length()), n);
        }
        if (path.startsWith("potted_")) {
            put(items, "flower_pot", n);
            String plant = path.substring("potted_".length());
            return put(items, plant.endsWith("azalea_bush") ? plant.substring(0, plant.length() - "_bush".length()) : plant, n);
        }

        String other = switch (path) {
            case "farmland", "dirt_path" -> "dirt";
            case "redstone_wire" -> "redstone";
            case "tripwire" -> "string";
            case "wheat" -> "wheat_seeds";
            case "carrots" -> "carrot";
            case "potatoes" -> "potato";
            case "beetroots" -> "beetroot_seeds";
            case "melon_stem", "attached_melon_stem" -> "melon_seeds";
            case "pumpkin_stem", "attached_pumpkin_stem" -> "pumpkin_seeds";
            case "torchflower_crop" -> "torchflower_seeds";
            case "pitcher_crop" -> "pitcher_pod";
            case "cocoa" -> "cocoa_beans";
            case "sweet_berry_bush" -> "sweet_berries";
            case "cave_vines", "cave_vines_plant" -> "glow_berries";
            case "kelp_plant" -> "kelp";
            case "weeping_vines_plant" -> "weeping_vines";
            case "twisting_vines_plant" -> "twisting_vines";
            case "big_dripleaf_stem" -> "big_dripleaf";
            case "bamboo_sapling" -> "bamboo";
            case "tall_seagrass" -> "seagrass";
            case "powder_snow" -> "powder_snow_bucket";
            default -> null;
        };
        if (other != null) return put(items, other, n);

        Block block = BuiltInRegistries.BLOCK.getValue(id);
        Item item = block.asItem();
        if (item == Items.AIR) return put(items, path.replace("wall_", ""), n);
        items.merge(item, n * perBlock(id.getPath(), props), Long::sum);
        return true;
    }

    private static boolean put(Map<Item, Long> items, String path, long n) {
        Identifier id = Identifier.tryBuild("minecraft", path);
        if (id == null || !BuiltInRegistries.ITEM.containsKey(id)) return false;
        items.merge(BuiltInRegistries.ITEM.getValue(id), n, Long::sum);
        return true;
    }

    /** How many items one block of this state holds. */
    private static int perBlock(String path, CompoundTag props) {
        if (props.getStringOr("type", "").equals("double") && path.endsWith("_slab")) return 2;
        String counted = switch (path) {
            case "sea_pickle" -> "pickles";
            case "turtle_egg" -> "eggs";
            case "snow" -> "layers";
            case "pink_petals", "wildflowers" -> "flower_amount";
            case "leaf_litter" -> "segment_amount";
            default -> path.endsWith("candle") ? "candles" : null;
        };
        if (counted != null) {
            try {
                return Math.max(1, Math.min(8, Integer.parseInt(props.getStringOr(counted, "1"))));
            } catch (NumberFormatException e) {
                return 1;
            }
        }
        if (path.equals("vine") || path.equals("glow_lichen") || path.equals("sculk_vein") || path.equals("resin_clump")) {
            int faces = 0;
            for (String side : new String[]{"north", "south", "east", "west", "up", "down"}) {
                if (props.getStringOr(side, "false").equals("true")) faces++;
            }
            return Math.max(1, faces);
        }
        return 1;
    }
}
