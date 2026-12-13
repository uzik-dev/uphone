package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.mixin.ContainerScreenAccessor;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What was in the chests the player opened, as they were when last looked into. Only what one saw with one's own
 * eyes: nothing is read from a chest that was not opened. Kept on this computer.
 */
public final class Stock {
    private static final int KEEP = 600;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("stock.json");
    private static final Gson GSON = new Gson();

    static final class Place {
        String world = "", dim = "";
        int x, y, z;
        boolean ender;
        long at;
        /** How many of each item, by its id. */
        Map<String, Integer> items = new LinkedHashMap<>();
    }

    private static List<Place> places;
    /** The container just used, and when: a window that opens right after shows its contents. */
    private static Place target;
    private static long targetAt;
    private static Object screen;
    private static Place open;
    private static int ticks;

    /** The item whose chests and slots are lit, by id; null for none. */
    private static String wanted;
    private static String wantedWorld = "";
    private static long wantedUntil;
    private static final long LIT_MS = 180_000;
    private static final int MARK = 0xFFFFD60A, FILL = 0x50FFD60A, FAR = 160;

    private Stock() {
    }

    /** Lights every chest known to hold the item, and its slots in an open one, for a few minutes; null ends it. */
    static void light(String id) {
        wanted = id;
        wantedWorld = Deaths.world();
        wantedUntil = System.currentTimeMillis() + LIT_MS;
    }

    static boolean lit(String id) {
        return id.equals(lit());
    }

    private static String lit() {
        return wanted != null && System.currentTimeMillis() < wantedUntil && wantedWorld.equals(Deaths.world()) ? wanted : null;
    }

    private static void glow(Minecraft mc) {
        String id = lit();
        if (id == null || mc.level == null || mc.player == null) return;
        String dim = mc.level.dimension().identifier().getPath();
        try (var ignored = mc.collectPerTickGizmos()) {
            for (Place p : here()) {
                Integer count = p.items.get(id);
                if (count == null || !p.dim.equals(dim)) continue;
                BlockPos pos = new BlockPos(p.x, p.y, p.z);
                if (!pos.closerThan(mc.player.blockPosition(), FAR)) continue;
                AABB box = new AABB(pos);
                BlockState state = mc.level.getBlockState(pos);
                if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                    box = box.minmax(new AABB(ChestBlock.getConnectedBlockPos(pos, state)));
                }
                Gizmos.cuboid(box, GizmoStyle.strokeAndFill(MARK, 3, FILL)).setAlwaysOnTop();
                Gizmos.billboardTextOverBlock("×" + count, pos, 0, MARK, 0.45f).setAlwaysOnTop();
            }
        }
    }

    /** The slot holds it, itself or in the box or bundle that lies there. */
    private static boolean holds(ItemStack stack, String id) {
        if (stack.isEmpty()) return false;
        if (BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(id)) return true;
        return EnderApp.inside(stack).stream().anyMatch(s -> holds(s, id));
    }

    private static void mark(AbstractContainerScreen<?> screen, GuiGraphicsExtractor g) {
        String id = lit();
        if (id == null || !storage(screen.getMenu()) || Minecraft.getInstance().player == null) return;
        ContainerScreenAccessor at = (ContainerScreenAccessor) screen;
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container == Minecraft.getInstance().player.getInventory() || !holds(slot.getItem(), id)) continue;
            int x = at.uphone$left() + slot.x, y = at.uphone$top() + slot.y;
            g.fill(x, y, x + 16, y + 16, FILL);
            g.fill(x - 1, y - 1, x + 17, y, MARK);
            g.fill(x - 1, y + 16, x + 17, y + 17, MARK);
            g.fill(x - 1, y, x, y + 16, MARK);
            g.fill(x + 16, y, x + 17, y + 16, MARK);
        }
    }

    public static void init() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() && player == Minecraft.getInstance().player) used(hit.getBlockPos());
            return InteractionResult.PASS;
        });
        ScreenEvents.AFTER_INIT.register((mc, opened, width, height) -> {
            if (opened instanceof AbstractContainerScreen<?> container) {
                ScreenEvents.afterExtract(opened).register((s, g, mx, my, delta) -> mark(container, g));
            }
        });
    }

    private static void used(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        BlockState state = mc.level.getBlockState(pos);
        boolean ender = state.is(Blocks.ENDER_CHEST);
        if (!ender && !(mc.level.getBlockEntity(pos) instanceof Container)) return;
        // Both halves of a double chest are one place.
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
            BlockPos other = ChestBlock.getConnectedBlockPos(pos, state);
            if (other.compareTo(pos) < 0) pos = other;
        }
        Place p = new Place();
        p.world = Deaths.world();
        p.dim = mc.level.dimension().identifier().getPath();
        p.x = pos.getX();
        p.y = pos.getY();
        p.z = pos.getZ();
        p.ender = ender;
        target = p;
        targetAt = System.currentTimeMillis();
    }

    /** Every tick: notes what the open window of the container just used holds. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        glow(mc);
        if (mc.player == null || !(mc.gui.screen() instanceof AbstractContainerScreen<?> now)) {
            if (open != null) save();
            open = null;
            screen = null;
            return;
        }
        if (now != screen) {
            if (open != null) save();
            screen = now;
            open = null;
            // The inventory or a workbench opened in between is not the chest, which may still be on its way.
            if (storage(now.getMenu())) {
                open = target != null && System.currentTimeMillis() - targetAt < 3000 ? target : null;
                target = null;
            }
            ticks = 0;
        }
        // The contents come a moment after the window.
        if (open == null || ++ticks < 6 || ticks % 5 != 1) return;
        Map<String, Integer> items = new LinkedHashMap<>();
        for (Slot slot : now.getMenu().slots) {
            if (slot.container != mc.player.getInventory()) count(items, slot.getItem(), 0);
        }
        open.items = items;
        open.at = System.currentTimeMillis();
        List<Place> all = places();
        all.removeIf(p -> p != open && same(p, open));
        if (!all.contains(open)) all.addFirst(open);
        while (all.size() > KEEP) all.removeLast();
    }

    /** A window of something that keeps items: chests and barrels, shulker boxes, hoppers, dispensers. */
    private static boolean storage(AbstractContainerMenu menu) {
        return menu instanceof ChestMenu || menu instanceof ShulkerBoxMenu || menu instanceof HopperMenu
                || menu instanceof DispenserMenu;
    }

    /** A shulker box inside counts with what is in it. */
    private static void count(Map<String, Integer> items, ItemStack stack, int depth) {
        if (stack.isEmpty()) return;
        items.merge(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), stack.getCount(), Integer::sum);
        var inside = stack.get(DataComponents.CONTAINER);
        if (inside != null && depth == 0) inside.nonEmptyItemCopyStream().forEach(s -> count(items, s, 1));
    }

    private static boolean same(Place a, Place b) {
        return a.world.equals(b.world) && (a.ender ? b.ender
                : !b.ender && a.dim.equals(b.dim) && a.x == b.x && a.y == b.y && a.z == b.z);
    }

    private static List<Place> places() {
        if (places == null) {
            try {
                if (Files.exists(FILE)) places = GSON.fromJson(Files.readString(FILE), new TypeToken<ArrayList<Place>>() {
                }.getType());
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (places == null) places = new ArrayList<>();
            places.removeIf(p -> p == null || p.world == null || p.dim == null || p.items == null);
        }
        return places;
    }

    /** The places of the server or world the player is in, with something in them. */
    static List<Place> here() {
        String world = Deaths.world();
        return places().stream().filter(p -> p.world.equals(world) && !p.items.isEmpty()).toList();
    }

    static void forget(Place p) {
        places().remove(p);
        save();
    }

    private static void save() {
        try {
            UPhone.write(FILE, GSON.toJson(places()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }
}
