package dev.vlads.uphone.apps;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.FlowerPotBlock;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The blocks of a schematic file counted as the items it takes to build it: Litematica's .litematic and the game's own
 * structure .nbt, both from the "schematics" folder.
 */
final class Schematic {
    /** Regions bigger than this together, or a file that unpacks to more than this many bytes, are not read. */
    private static final long MAX_VOLUME = 1L << 26, QUOTA = 128L << 20;

    record Count(Item item, int n) {
    }

    /** What to gather, the most first, and how many blocks this version of the game does not know. */
    record Materials(List<Count> items, long unknown) {
    }

    private final Map<Item, Long> found = new LinkedHashMap<>();
    private long unknown, scanned;

    private Schematic() {
    }

    /** The newest first. */
    static List<Path> files() {
        Path folder = FabricLoader.getInstance().getGameDir().resolve("schematics");
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> all = Files.walk(folder, 4)) {
            return all.filter(p -> {
                String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                return (name.endsWith(".litematic") || name.endsWith(".nbt")) && Files.isRegularFile(p);
            }).sorted(Comparator.comparingLong((Path p) -> -p.toFile().lastModified())).limit(200).toList();
        } catch (IOException | java.io.UncheckedIOException e) {
            return List.of();
        }
    }

    static Materials read(Path file) throws IOException {
        CompoundTag root = NbtIo.readCompressed(file, NbtAccounter.create(QUOTA));
        Schematic s = new Schematic();
        CompoundTag regions = root.getCompoundOrEmpty("Regions");
        if (regions.isEmpty()) s.structure(root);
        for (String name : regions.keySet()) s.region(regions.getCompoundOrEmpty(name));
        List<Count> items = new ArrayList<>();
        s.found.forEach((item, n) -> items.add(new Count(item, (int) Math.min(Integer.MAX_VALUE, n))));
        items.sort(Comparator.comparingInt((Count c) -> -c.n()));
        return new Materials(items, s.unknown);
    }

    /** Litematica: a palette and its indexes packed tightly into longs, spilling from one to the next. */
    private void region(CompoundTag region) throws IOException {
        List<CompoundTag> palette = region.getListOrEmpty("BlockStatePalette").compoundStream().toList();
        long[] data = region.getLongArray("BlockStates").orElse(new long[0]);
        CompoundTag size = region.getCompoundOrEmpty("Size"); // negative towards the other corner
        long volume = Math.abs((long) size.getIntOr("x", 0) * size.getIntOr("y", 0) * size.getIntOr("z", 0));
        if (palette.isEmpty()) return;
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(palette.size() - 1));
        if (volume < 0 || volume > MAX_VOLUME - scanned || volume * bits > data.length * 64L) throw new IOException("Bad region");
        scanned += volume;
        long[] per = new long[palette.size()];
        for (long i = 0; i < volume; i++) {
            long bit = i * bits;
            int at = (int) (bit >>> 6), off = (int) (bit & 63);
            long v = data[at] >>> off;
            if (off + bits > 64) v |= data[at + 1] << (64 - off);
            int state = (int) (v & ((1L << bits) - 1));
            if (state < per.length) per[state]++;
        }
        for (int i = 0; i < per.length; i++) add(palette.get(i), per[i]);
    }

    private void structure(CompoundTag root) {
        var palette = root.getListOrEmpty("palette");
        if (palette.isEmpty()) palette = root.getListOrEmpty("palettes").getListOrEmpty(0);
        List<CompoundTag> states = palette.compoundStream().toList();
        long[] per = new long[states.size()];
        root.getListOrEmpty("blocks").compoundStream().forEach(b -> {
            int state = b.getIntOr("state", -1);
            if (state >= 0 && state < per.length) per[state]++;
        });
        for (int i = 0; i < per.length; i++) add(states.get(i), per[i]);
    }

    private void add(CompoundTag state, long n) {
        if (n == 0) return;
        Identifier id = Identifier.tryParse(state.getStringOr("Name", ""));
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) {
            unknown += n;
            return;
        }
        Block block = BuiltInRegistries.BLOCK.getValue(id);
        CompoundTag props = state.getCompoundOrEmpty("Properties");
        // The second half of a door, a tall flower or a bed comes with the first.
        if (props.getStringOr("half", "").equals("upper") || props.getStringOr("part", "").equals("head")) return;
        if (block instanceof FlowerPotBlock pot && pot.getPotted() != Blocks.AIR) {
            found.merge(Items.FLOWER_POT, n, Long::sum);
            found.merge(pot.getPotted().asItem(), n, Long::sum);
            return;
        }
        if (block instanceof CandleCakeBlock) {
            found.merge(Items.CAKE, n, Long::sum);
            found.merge(BuiltInRegistries.ITEM.getValue(Identifier.parse(id.toString().replace("_cake", ""))), n, Long::sum);
            return;
        }
        Item item = block instanceof AbstractCauldronBlock ? Items.CAULDRON : block.asItem();
        if (item == Items.AIR) { // the stalk of a plant costs what its tip does
            String tip = id.toString().replaceFirst("_plant$|(?<=big_dripleaf)_stem$", "");
            item = BuiltInRegistries.BLOCK.getValue(Identifier.parse(tip)).asItem();
        }
        if (block == Blocks.WATER || block == Blocks.LAVA) {
            if (!props.getStringOr("level", "0").equals("0")) return; // flowing: not carried there
            item = block == Blocks.WATER ? Items.WATER_BUCKET : Items.LAVA_BUCKET;
        }
        if (item == Items.AIR) return;
        int each = props.getStringOr("type", "").equals("double") ? 2 : 1; // a double slab
        for (String key : new String[]{"candles", "pickles", "eggs", "layers", "flower_amount", "segment_amount"}) {
            String several = props.getStringOr(key, "");
            if (several.matches("[1-8]")) each = Integer.parseInt(several);
        }
        found.merge(item, n * each, Long::sum);
    }
}
