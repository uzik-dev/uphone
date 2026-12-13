package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The ender chest as it was when last opened, slot by slot, with what is inside the shulker boxes in it. A server's
 * own ender chest pages are told by the title of their window. Kept on this computer.
 */
public class EnderApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("ender.json");
    private static final Gson GSON = new Gson();
    /** The whole title: the name, then at most a page number and a note in brackets ("Ender chest upgrades" is a shop). */
    private static final Pattern NAMED = Pattern.compile("(?:ender[ _-]?chest|[эе]нд[еэё]р[ _-]?(?:сундук|чест))"
            + "(?:\\s*[-–—:|]?\\s*(?:(?:page|стр\\.?|страница)\\s*)?[#№]?\\s*\\d+(?:\\s*/\\s*\\d+)?)?"
            + "(?:\\s*(?:\\([^()]*\\)|\\[[^\\[\\]]*\\]))?", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final float TABS_Y = Phone.STATUS + 38, ROW = 26;
    private static final int KEEP = 60;
    /** How long a chest must stay empty before it takes the place of one with things in it, in ticks. */
    private static final int EMPTIED = 60;

    /** One ender chest window: the vanilla one has an empty title. */
    static final class Page {
        /** Whose chest: the account's id. */
        String account = "", world = "", title = "";
        long at;
        int size;
        Map<Integer, JsonElement> slots = new LinkedHashMap<>();
    }

    /** A row of the list: a slot of the chest, or (slot -1) an item inside the box of the row above. */
    private record Line(ItemStack stack, int slot, int count, boolean box, boolean open) {
    }

    private static List<Page> pages;
    private AbstractContainerScreen<?> watched;
    private LocalPlayer watcher;
    private ClientLevel watchedIn;
    /** Ticks the window has been watched; since which of them it has been empty, or -1. */
    private int ticks, emptySince;

    private boolean totals;
    private int page;
    private final Set<Integer> open = new HashSet<>();
    private List<Page> here = List.of();
    private final List<Map<Integer, ItemStack>> stacks = new ArrayList<>();
    private List<Line> lines = List.of();
    private float scroll, scrollMax, listY = TABS_Y + 44;

    public EnderApp() {
        super("ender");
    }

    // ---- what the open window holds ----

    @Override
    public void backgroundTick() {
        Minecraft mc = Minecraft.getInstance();
        AbstractContainerScreen<?> now = mc.player != null && mc.gui.screen() instanceof AbstractContainerScreen<?> s
                && ender(s) ? s : null;
        if (now != watched) {
            // Once more on closing: the last move may be newer than the last look.
            if (watched != null && ticks > 6) keep(watched);
            watched = now;
            watcher = mc.player;
            watchedIn = mc.level;
            ticks = 0;
            emptySince = -1;
        }
        // The contents come a moment after the window.
        if (watched != null && ++ticks > 6 && ticks % 5 == 0) keep(watched);
    }

    private static boolean ender(AbstractContainerScreen<?> screen) {
        if (!(screen.getMenu() instanceof ChestMenu)) return false;
        return vanilla(screen) || NAMED.matcher(screen.getTitle().getString().replaceAll("§.", "").strip()).matches();
    }

    private static boolean vanilla(AbstractContainerScreen<?> screen) {
        return screen.getTitle().getContents() instanceof TranslatableContents t && t.getKey().equals("container.enderchest");
    }

    private static String account() {
        return Minecraft.getInstance().getUser().getProfileId().toString();
    }

    private void keep(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        // Not after a move to another world or server: the window belongs to the one left behind.
        if (mc.level == null || mc.player == null || mc.level != watchedIn || mc.player != watcher) return;
        DynamicOps<JsonElement> ops = mc.level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        Page p = new Page();
        p.account = account();
        p.world = Deaths.world();
        p.title = vanilla(screen) ? "" : screen.getTitle().getString().strip();
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container instanceof Inventory) continue;
            int i = p.size++;
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            ItemStack.CODEC.encodeStart(ops, stack).result().ifPresent(json -> p.slots.put(i, json));
        }
        // The window opens empty; the server's first word about its contents moves the state id off zero.
        if (p.slots.isEmpty() && screen.getMenu().getStateId() == 0) return;
        if (!p.slots.isEmpty()) emptySince = -1;
        else if (emptySince < 0) emptySince = ticks;
        List<Page> all = pages();
        Page old = all.stream().filter(o -> o.account.equals(p.account) && o.world.equals(p.world) && o.title.equals(p.title))
                .findFirst().orElse(null);
        // A slow server menu looks empty for a while: a page with things in it gives way only to one that stays so.
        if (old != null && p.slots.isEmpty() && !old.slots.isEmpty() && ticks - emptySince < EMPTIED) return;
        p.at = System.currentTimeMillis();
        if (old != null && old.size == p.size && old.slots.equals(p.slots)) {
            old.at = p.at;
            return;
        }
        if (old != null) all.remove(old);
        all.addFirst(p);
        while (all.size() > KEEP) all.removeLast();
        save();
    }

    private static List<Page> pages() {
        if (pages == null) {
            try {
                if (Files.exists(FILE)) pages = GSON.fromJson(Files.readString(FILE), new TypeToken<ArrayList<Page>>() {
                }.getType());
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (pages == null) pages = new ArrayList<>();
            pages.removeIf(p -> p == null || p.account == null || p.world == null || p.title == null || p.slots == null);
        }
        return pages;
    }

    private static void save() {
        try {
            UPhone.write(FILE, GSON.toJson(pages()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    // ---- the screen ----

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        totals = false;
        page = 0;
        scroll = 0;
        open.clear();
        collect();
    }

    /** Reads this account's pages of this world, the server's own ones in the order of their titles. */
    private void collect() {
        String account = account(), world = Deaths.world();
        here = pages().stream().filter(p -> p.account.equals(account) && p.world.equals(world))
                .sorted(Comparator.comparing((Page p) -> p.title)).toList();
        stacks.clear();
        var level = Minecraft.getInstance().level;
        if (level != null) {
            DynamicOps<JsonElement> ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            for (Page p : here) {
                Map<Integer, ItemStack> map = new LinkedHashMap<>();
                p.slots.keySet().stream().sorted().forEach(i ->
                        ItemStack.CODEC.parse(ops, p.slots.get(i)).result().ifPresent(s -> map.put(i, s)));
                stacks.add(map);
            }
        }
        page = Math.max(0, Math.min(page, stacks.size() - 1));
        lines = build();
    }

    /** What a shulker box or a bundle holds. */
    static List<ItemStack> inside(ItemStack stack) {
        var box = stack.get(DataComponents.CONTAINER);
        if (box != null) return box.nonEmptyItemCopyStream().toList();
        var bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        return bundle == null ? List.of() : bundle.itemCopies().toList();
    }

    private List<Line> build() {
        List<Line> out = new ArrayList<>();
        if (totals) {
            // Everything in every page and every box, the same things added up.
            Map<String, Line> sum = new LinkedHashMap<>();
            for (var map : stacks) {
                for (ItemStack s : map.values()) {
                    add(sum, s);
                    inside(s).forEach(in -> add(sum, in));
                }
            }
            out.addAll(sum.values());
            out.sort(Comparator.comparingInt((Line l) -> -l.count));
        } else if (!stacks.isEmpty()) {
            stacks.get(page).forEach((i, s) -> {
                List<ItemStack> in = inside(s);
                boolean shown = !in.isEmpty() && open.contains(i);
                out.add(new Line(s, i, s.getCount(), !in.isEmpty(), shown));
                if (shown) for (ItemStack c : in) out.add(new Line(c, -1, c.getCount(), false, false));
            });
        }
        return out;
    }

    private static void add(Map<String, Line> sum, ItemStack s) {
        String key = s.getItem() + "\n" + s.getHoverName().getString();
        sum.merge(key, new Line(s, -1, s.getCount(), false, false),
                (a, b) -> new Line(a.stack, -1, a.count + b.count, false, false));
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (stacks.isEmpty()) {
            Pocket.wrap(g, tr("uphone.ender.empty"), w / 2f, 170, w - 48, Ui.SECONDARY, true);
            return;
        }
        float half = (w - 30) / 2f;
        Pocket.button(g, mx, my, 12, TABS_Y, half, 20, tr("uphone.ender.slots"), totals ? Ui.CELL : Ui.BLUE, totals ? Ui.LABEL : 0xFFFFFFFF);
        Pocket.button(g, mx, my, 18 + half, TABS_Y, half, 20, tr("uphone.ender.totals"), totals ? Ui.BLUE : Ui.CELL, totals ? 0xFFFFFFFF : Ui.LABEL);
        float y = TABS_Y + 26;
        Page p = here.get(page);
        if (!totals && here.size() > 1) {
            String name = p.title.isEmpty() ? title() : p.title;
            Draw.text(g, "<", 16, y, Ui.BLUE);
            Draw.centered(g, Draw.fit(name + "  " + (page + 1) + "/" + here.size(), w - 56), w / 2f, y, Ui.LABEL);
            Draw.right(g, ">", w - 16, y, Ui.BLUE);
            y += 16;
        }
        int items = lines.stream().mapToInt(Line::count).sum();
        String info = totals ? tr("uphone.ender.count", items)
                : tr("uphone.ender.used", stacks.get(page).size(), p.size) + " · " + Deaths.when(p.at);
        Draw.centered(g, Draw.fit(info, w - 20), w / 2f, y, Ui.SECONDARY);
        listY = y + 14;
        float bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) listY, w, (int) bottom);
        for (int i = 0; i < lines.size(); i++) {
            float at = listY + i * ROW - scroll;
            if (at < listY - ROW || at > bottom) continue;
            Line line = lines.get(i);
            boolean child = !totals && line.slot < 0;
            float x = child ? 30 : 12;
            Draw.roundRect(g, x, at, w - 12 - x, ROW - 3, 8, child ? Ui.TINT : Ui.CELL);
            g.pose().pushMatrix();
            g.pose().translate(x + 5, at + 3.5f);
            g.fakeItem(line.stack, 0, 0);
            g.pose().popMatrix();
            float right = w - 20 - (line.box ? 14 : 0);
            String count = "×" + line.count;
            Draw.text(g, Draw.fit(line.stack.getHoverName().getString(), right - x - 30 - Draw.font().width(count)),
                    x + 26, at + 7.5f, Ui.LABEL);
            Draw.right(g, count, right, at + 7.5f, Ui.BLUE);
            if (line.box) Draw.right(g, line.open ? "▲" : "▼", w - 20, at + 7.5f, Ui.BLUE);
        }
        g.disableScissor();
        scrollMax = Math.max(0, lines.size() * ROW - (bottom - listY));
        scroll = Math.max(0, Math.min(scroll, scrollMax));
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        if (stacks.isEmpty()) return false;
        if (my >= TABS_Y && my < TABS_Y + 20) {
            totals = mx >= w / 2.0;
            scroll = 0;
        } else if (!totals && here.size() > 1 && my >= TABS_Y + 22 && my < TABS_Y + 38) {
            if (mx > 40 && mx < w - 40) return false;
            page = Math.floorMod(page + (mx <= 40 ? -1 : 1), here.size());
            open.clear();
            scroll = 0;
        } else if (my >= listY && my < Phone.H - 14) {
            int i = (int) ((my - listY + scroll) / ROW);
            if (i < 0 || i >= lines.size() || !lines.get(i).box) return false;
            int slot = lines.get(i).slot;
            if (!open.remove(slot)) open.add(slot);
        } else {
            return false;
        }
        lines = build();
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 20));
        return true;
    }
}
