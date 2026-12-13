package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.craft.Materials;
import dev.vlads.uphone.craft.Progress;
import dev.vlads.uphone.craft.Recipes;
import dev.vlads.uphone.craft.Schematics;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Util;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3x2fStack;

import java.io.IOException;
import java.text.Collator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The craft book: every recipe, a calculator of the raw materials something takes, and the material lists of
 * Litematica schematics with what has been collected so far. The open Duo shows two of its screens side by side.
 */
public class CraftApp extends App {
    private static final int RECIPES = 0, CALC = 1, SCHEMES = 2;
    // What is on screen; each keeps its own scroll.
    private static final int V_RECIPES = 0, V_PICK = 1, V_ITEM = 2, V_CALC = 3, V_FILES = 4, V_PARTS = 5, NONE = -1;
    /** Nothing to tap lies under BOTTOM: that strip belongs to the home swipe. */
    private static final float TOP = 54, BOTTOM = Phone.H - 22, PANEL = 328, ROW = 22;
    private static final int FIELD_HINT = 0xFFC7C7CC, PRESSED = Ui.TINT, GREEN = 0xFF34C759, RED = 0xFFFF3B30;
    private static final int MAX_COUNT = 9_999_999;

    private record Hit(float x, float y, float w, float h, Runnable action) {
    }

    /** A line of a schematic's material list. */
    private record Part(Item item, String key, long need) {
    }

    private record Loaded(Schematics.Contents contents, String error) {
    }

    private final TextField search = new TextField(40), amount = new TextField(7), have = new TextField(7);
    /** What can be tapped, as drawn in the last frame; later ones lie on top. */
    private final List<Hit> hits = new ArrayList<>();
    private final float[] scroll = new float[6];
    private final float[] scrollMax = new float[6];
    /** Where the column being drawn stands on the open Duo, for its taps. */
    private float columnX;

    private int tab;
    private boolean picking;
    /** Recipe pages opened one from another, the shown one first. */
    private final Deque<Item> pages = new ArrayDeque<>();

    private final Map<Item, ItemStack> stacks = new HashMap<>();
    private final Map<Item, String> names = new HashMap<>();
    private String language = "";
    private CompletableFuture<Recipes> loading;
    /** Craftable items by name, and those matching {@link #foundFor}. */
    private List<Item> index, found;
    private String foundFor;
    private String hovered;

    private Item target;
    private Materials.Breakdown breakdown;

    private CompletableFuture<List<Schematics.Entry>> files;
    private Schematics.Entry plan;
    private CompletableFuture<Loaded> reading;
    private List<Part> parts;
    private Part selected;
    private boolean withInventory, hideDone, dirty;
    private final Map<Item, Long> inventory = new HashMap<>();

    public CraftApp() {
        super("craft");
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        search.placeholder = tr("uphone.craft.search");
        amount.placeholder = "0";
        have.placeholder = "0";
        Recipes.load();
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void tick() {
        if (withInventory && plan != null) countInventory();
        keep();
    }

    @Override
    public void hidden() {
        unfocus();
        picking = false;
        keep();
    }

    private void keep() {
        if (!dirty) return;
        dirty = false;
        Progress.save();
    }

    @Override
    public void unfocus() {
        search.focus(false);
        amount.focus(false);
        have.focus(false);
    }

    @Override
    public boolean typing() {
        return focused() != null;
    }

    private TextField focused() {
        return search.focused() ? search : amount.focused() ? amount : have.focused() ? have : null;
    }

    private void focus(TextField field) {
        unfocus();
        field.focus(true);
    }

    private int view() {
        if (picking) return V_PICK;
        if (!pages.isEmpty()) return V_ITEM;
        if (tab == RECIPES) return V_RECIPES;
        if (tab == CALC) return V_CALC;
        return plan == null ? V_FILES : V_PARTS;
    }

    /** The open Duo's left side: the tab's own list or calculator, or the materials a page was opened from. */
    private int leftView() {
        if (tab == RECIPES) return V_RECIPES;
        if (tab == CALC) return V_CALC;
        return plan != null && !pages.isEmpty() ? V_PARTS : V_FILES;
    }

    /** Its right side: what was opened from the left one; the calculator always has the items to pick beside it. */
    private int rightView() {
        if (picking) return V_PICK;
        if (!pages.isEmpty()) return V_ITEM;
        if (tab == CALC) return V_PICK;
        return tab == SCHEMES && plan != null ? V_PARTS : NONE;
    }

    @Override
    public boolean back() {
        unfocus();
        if (picking) {
            picking = false;
        } else if (!pages.isEmpty()) {
            pages.pop();
            scroll[V_ITEM] = 0;
        } else if (tab == SCHEMES && plan != null) {
            if (selected != null) {
                selected = null;
            } else {
                plan = null;
                parts = null;
                reading = null;
                files = null;
                keep();
            }
        } else {
            return false;
        }
        return true;
    }

    // ---- items ----

    private ItemStack stack(Item item) {
        return stacks.computeIfAbsent(item, i -> new ItemStack(i));
    }

    private String name(Item item) {
        return names.computeIfAbsent(item, i -> {
            String path = BuiltInRegistries.ITEM.getKey(i).getPath();
            // A bare stack of these reads as "Uncraftable ..."
            if (path.equals("tipped_arrow") || path.endsWith("potion")) return I18n.get(i.getDescriptionId());
            String name = stack(i).getHoverName().getString();
            // Every smithing template has the same name.
            if (path.endsWith("_armor_trim_smithing_template")) {
                return name + ": " + I18n.get("trim_pattern.minecraft." + path.replace("_armor_trim_smithing_template", ""));
            }
            if (path.equals("netherite_upgrade_smithing_template")) return name + ": " + I18n.get("upgrade.minecraft.netherite_upgrade");
            return name;
        });
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private void icon(GuiGraphicsExtractor g, Item item, float x, float y, float size) {
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(size / 16, size / 16);
        g.fakeItem(stack(item), 0, 0);
        pose.popMatrix();
    }

    /** "320 (5 st.)": the count, and in stacks when it is a stack or more. */
    private String count(long n, Item item) {
        int max = stack(item).getMaxStackSize();
        if (max <= 1 || n < max) return String.valueOf(n);
        return n + " (" + inStacks(n, max) + ")";
    }

    private static String inStacks(long n, int max) {
        long full = n / max, rest = n % max;
        return rest == 0 ? tr("uphone.craft.stacks", full) : tr("uphone.craft.stacks_rest", full, rest);
    }

    /** The recipes once read, or null while that goes on. */
    private Recipes recipes() {
        loading = Recipes.load();
        return loading.isDone() && !loading.isCompletedExceptionally() ? loading.join() : null;
    }

    private void waiting(GuiGraphicsExtractor g, float y) {
        Draw.centered(g, tr(loading.isCompletedExceptionally() ? "uphone.craft.recipes_failed" : "uphone.craft.loading"),
                Phone.W / 2f, y, Ui.SECONDARY);
    }

    private static String plain(String s) {
        return s.toLowerCase(Phone.locale()).replace('ё', 'е');
    }

    private List<Item> found(Recipes recipes) {
        if (index == null) {
            Collator collator = Collator.getInstance(Phone.locale());
            index = recipes.results().stream().sorted(Comparator.comparing((Item i) -> name(i), collator)).toList();
            foundFor = null;
        }
        String q = plain(search.value().strip());
        if (!q.equals(foundFor)) {
            foundFor = q;
            found = q.isEmpty() ? index : index.stream()
                    .filter(i -> plain(name(i)).contains(q) || id(i).contains(q))
                    .sorted(Comparator.comparing((Item i) -> !plain(name(i)).startsWith(q))) // stable: still by name within
                    .toList();
        }
        return found;
    }

    // ---- drawing ----

    private void hit(float x, float y, float w, float h, Runnable action) {
        hits.add(new Hit(columnX + x, y, w, h, action));
    }

    /** A hit inside a scrolled area: only the part in sight can be tapped. */
    private void hit(float x, float y, float w, float h, float top, float bottom, Runnable action) {
        float y0 = Math.max(y, top), y1 = Math.min(y + h, bottom);
        if (y1 > y0) hit(x, y0, w, y1 - y0, action);
    }

    private void button(GuiGraphicsExtractor g, String label, float x, float y, float w, float h, int fill, int color,
                        double mx, double my, Runnable action) {
        Draw.roundRect(g, x, y, w, h, 7, Draw.inside(mx, my, x, y, w, h) ? Draw.mix(fill, 0xFF000000, 0.1f) : fill);
        Draw.centered(g, Draw.fit(label, w - 4), x + w / 2, y + (h - 8) / 2, color);
        hit(x, y, w, h, action);
    }

    private void field(GuiGraphicsExtractor g, TextField field, float x, float y, float w) {
        Draw.roundRect(g, x, y, w, 18, 6, Ui.CELL);
        field.render(g, x + 6, y + 5, w - 10, Ui.LABEL, FIELD_HINT);
        hit(x, y, w, 18, () -> focus(field));
    }

    /** The scroll of a view, kept within its content. */
    private float scrolled(int view, float content, float room) {
        scrollMax[view] = Math.max(0, content - room);
        scroll[view] = Math.max(0, Math.min(scrollMax[view], scroll[view]));
        return scroll[view];
    }

    private void header(GuiGraphicsExtractor g, String title) {
        Draw.text(g, "< " + tr("uphone.craft.back"), 10, 36, Ui.BLUE);
        hit(4, 29, 64, 20, this::back);
        Draw.right(g, Draw.fit(title, Phone.W - 86), Phone.W - 10, 36, Ui.LABEL);
    }

    private void tabs(GuiGraphicsExtractor g) {
        String[] labels = {"uphone.craft.tab.recipes", "uphone.craft.tab.calc", "uphone.craft.tab.schemes"};
        float w = (Phone.W - 16) / 3f;
        Draw.roundRect(g, 8, 31, Phone.W - 16, 18, 7, PRESSED);
        for (int i = 0; i < labels.length; i++) {
            int to = i;
            float x = 8 + i * w;
            if (tab == i) Draw.roundRect(g, x + 1.5f, 32.5f, w - 3, 15, 6, Ui.CELL);
            Draw.centered(g, Draw.fit(tr(labels[i]), w - 4), x + w / 2, 36, Ui.LABEL);
            hit(x, 31, w, 18, () -> {
                tab = to;
                picking = false; // on the open Duo the tabs stay in sight beside an open page
                pages.clear();
                if (to == SCHEMES && plan == null) files = null; // look again for new files
            });
        }
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        String lang = Minecraft.getInstance().getLanguageManager().getSelected();
        if (!lang.equals(language)) {
            language = lang;
            names.clear();
            index = null;
            parts = null;
            selected = null;
        }
        hits.clear();
        hovered = null;
        Arrays.fill(scrollMax, 0);
        if (Ui.broad()) {
            int half = Phone.W / 2;
            column(g, leftView(), 0, half, mx, my);
            column(g, rightView(), half, half, mx, my);
            Draw.rect(g, half - 0.25f, Phone.STATUS, 0.5f, Phone.H - Phone.STATUS, Ui.SEPARATOR);
        } else {
            draw(g, view(), mx, my);
        }
        if (hovered != null) {
            float w = Math.min(Phone.W - 12, Draw.font().width(hovered) + 14);
            Draw.roundRect(g, (Phone.W - w) / 2, Phone.H - 34, w, 16, 8, 0xE6000000);
            Draw.centered(g, Draw.fit(hovered, w - 10), Phone.W / 2f, Phone.H - 30, 0xFFFFFFFF);
        }
    }

    private void column(GuiGraphicsExtractor g, int view, int x, int width, double mx, double my) {
        columnX = x;
        Ui.column(g, x, width, () -> draw(g, view, mx - x, my));
        columnX = 0;
    }

    private void draw(GuiGraphicsExtractor g, int view, double mx, double my) {
        switch (view) {
            case V_RECIPES -> {
                tabs(g);
                itemList(g, mx, my, V_RECIPES, item -> {
                    scroll[V_ITEM] = 0;
                    pages.clear();
                    pages.push(item);
                });
            }
            case V_PICK -> {
                if (picking) header(g, tr("uphone.craft.pick"));
                else Draw.centered(g, tr("uphone.craft.pick"), Phone.W / 2f, 36, Ui.SECONDARY);
                itemList(g, mx, my, V_PICK, item -> {
                    picking = false;
                    calculate(item, Math.max(1, number(amount)));
                });
            }
            case V_ITEM -> itemPage(g, mx, my);
            case V_CALC -> {
                tabs(g);
                calculator(g, mx, my);
            }
            case V_FILES -> {
                tabs(g);
                fileList(g, mx, my);
            }
            case NONE -> {
                if (tab == RECIPES) Draw.centered(g, tr("uphone.craft.pick"), Phone.W / 2f, 180, Ui.SECONDARY);
            }
            default -> partList(g, mx, my);
        }
    }

    /** The search box with the craftable items under it. */
    private void itemList(GuiGraphicsExtractor g, double mx, double my, int view, Consumer<Item> pick) {
        int w = Phone.W;
        Draw.roundRect(g, 8, TOP, w - 16, 20, 8, Ui.CELL);
        search.render(g, 14, TOP + 6, w - 42, Ui.LABEL, FIELD_HINT);
        hit(8, TOP, w - 16, 20, () -> focus(search));
        if (!search.value().isEmpty()) {
            Draw.text(g, "x", w - 20, TOP + 6, Ui.SECONDARY);
            hit(w - 28, TOP, 20, 20, () -> search.set(""));
        }
        Recipes recipes = recipes();
        if (recipes == null) {
            waiting(g, 180);
            return;
        }
        List<Item> list = found(recipes);
        float top = TOP + 26, room = BOTTOM - top;
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.craft.nothing"), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        float s = scrolled(view, list.size() * ROW, room);
        Draw.clip(g, 0, (int) top, w, (int) BOTTOM);
        Draw.roundRect(g, 8, top - s, w - 16, list.size() * ROW, Ui.RADIUS, Ui.CELL);
        for (int i = (int) (s / ROW); i < list.size() && top + i * ROW - s < BOTTOM; i++) {
            Item item = list.get(i);
            float y = top + i * ROW - s;
            boolean open = view == V_RECIPES && item == pages.peek(); // its page is beside the list on the open Duo
            if (open || my >= top && my < BOTTOM && Draw.inside(mx, my, 8, y, w - 16, ROW)) Draw.rect(g, 8, y, w - 16, ROW, PRESSED);
            icon(g, item, 13, y + 3, 16);
            Draw.text(g, Draw.fit(name(item), w - 46), 34, y + 7, Ui.LABEL);
            hit(8, y, w - 16, ROW, top, BOTTOM, () -> pick.accept(item));
        }
        g.disableScissor();
    }

    private void itemPage(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        header(g, "");
        Item item = pages.peek();
        icon(g, item, 10, 52, 32);
        Draw.text(g, Draw.fit(name(item), w - 56), 48, 53, Ui.LABEL);
        button(g, tr("uphone.craft.calculate"), 48, 66, 100, 16, Ui.BLUE, 0xFFFFFFFF, mx, my,
                () -> calculate(item, Math.max(1, number(amount))));
        Recipes recipes = recipes();
        if (recipes == null) {
            waiting(g, 180);
            return;
        }
        List<Recipes.Recipe> list = recipes.of(item);
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.craft.found_in_world"), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        float top = 88, content = 0;
        for (Recipes.Recipe r : list) content += cardHeight(r) + 6;
        float y = top - scrolled(V_ITEM, content, BOTTOM - top);
        Draw.clip(g, 0, (int) top, w, (int) BOTTOM);
        for (Recipes.Recipe r : list) {
            float h = cardHeight(r);
            if (y + h > top && y < BOTTOM) card(g, r, y, top, mx, my);
            y += h + 6;
        }
        g.disableScissor();
    }

    private static float cardHeight(Recipes.Recipe r) {
        return r.kind() == Recipes.Kind.CRAFTING ? 88 : 44;
    }

    private void card(GuiGraphicsExtractor g, Recipes.Recipe r, float y, float top, double mx, double my) {
        Draw.roundRect(g, 8, y, Phone.W - 16, cardHeight(r), Ui.RADIUS, Ui.CELL);
        String label = tr("uphone.craft.kind." + r.kind().name().toLowerCase(Locale.ROOT));
        boolean table = r.kind() == Recipes.Kind.CRAFTING;
        if (table && r.shapeless()) label += " · " + tr("uphone.craft.shapeless");
        Draw.text(g, Draw.fit(label, Phone.W - 32), 14, y + 5, Ui.SECONDARY);

        int cols = table ? 3 : r.width(), rows = table ? 3 : 1;
        boolean inView = my >= top && my < BOTTOM;
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                float sx = 14 + col * 22, sy = y + 17 + row * 22;
                Draw.roundRect(g, sx, sy, 20, 20, 4, PRESSED);
                int i = row * r.width() + col;
                if (col >= r.width() || i >= r.slots().size() || r.slots().get(i).isEmpty()) continue;
                List<Item> options = r.slots().get(i);
                // A tag: show what fits in turn.
                Item shown = options.get((int) (System.currentTimeMillis() / 1000 % options.size()));
                icon(g, shown, sx + 2, sy + 2, 16);
                if (inView && Draw.inside(mx, my, sx, sy, 20, 20)) hovered = name(shown);
                hit(sx, sy, 20, 20, top, BOTTOM, () -> {
                    if (shown == pages.peek()) return;
                    scroll[V_ITEM] = 0;
                    pages.push(shown);
                });
            }
        }
        float mid = y + 17 + rows * 22 / 2f - 1;
        Draw.rect(g, 90, mid - 1, 12, 2, Ui.SECONDARY);
        for (int i = 0; i < 4; i++) Draw.rect(g, 102 + i, mid - 4 + i, 1, 8 - i * 2, Ui.SECONDARY);
        Draw.roundRect(g, 114, mid - 13, 26, 26, 6, PRESSED);
        icon(g, r.result(), 117, mid - 10, 20);
        if (inView && Draw.inside(mx, my, 114, mid - 13, 26, 26)) hovered = name(r.result());
        if (r.count() > 1) Draw.text(g, "×" + r.count(), 145, mid - 4, Ui.LABEL);
    }

    // ---- calculator ----

    private static long number(TextField field) {
        // At most seven digits, so it always parses.
        return field.value().isEmpty() ? 0 : Long.parseLong(field.value());
    }

    private void setAmount(long n) {
        amount.set(String.valueOf(Math.min(MAX_COUNT, n)));
        breakdown = null;
    }

    private void calculate(Item item, long n) {
        unfocus();
        target = item;
        setAmount(n);
        tab = CALC;
        picking = false;
        pages.clear();
        scroll[V_CALC] = 0;
    }

    private void calculator(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Draw.roundRect(g, 8, TOP, w - 16, 24, 9, Draw.inside(mx, my, 8, TOP, w - 16, 24) ? PRESSED : Ui.CELL);
        if (target == null) {
            Draw.centered(g, tr("uphone.craft.pick"), w / 2f, TOP + 8, Ui.BLUE);
        } else {
            icon(g, target, 13, TOP + 4, 16);
            Draw.text(g, Draw.fit(name(target), w - 60), 34, TOP + 8, Ui.LABEL);
        }
        Ui.chevron(g, w - 18, TOP + 8);
        hit(8, TOP, w - 16, 24, () -> {
            search.set("");
            scroll[V_PICK] = 0;
            picking = true;
        });

        Draw.text(g, Draw.fit(tr("uphone.craft.how_many"), 60), 12, 87, Ui.LABEL);
        field(g, amount, 74, 82, 56);
        long n = number(amount);
        int max = target == null ? 64 : stack(target).getMaxStackSize();
        if (max > 1 && n >= max) Draw.text(g, Draw.fit(inStacks(n, max), w - 144), 136, 87, Ui.SECONDARY);

        String[] quick = {"1", "16", tr("uphone.craft.one_stack"), tr("uphone.craft.add_stack"), "×2"};
        long[] values = {1, 16, max, n + max, Math.max(1, n * 2)};
        for (int i = 0; i < quick.length; i++) {
            long value = values[i];
            button(g, quick[i], 8 + i * 37, 106, 35, 16, Ui.CELL, Ui.BLUE, mx, my, () -> setAmount(value));
        }

        if (target == null) return;
        Recipes recipes = recipes();
        if (recipes == null) {
            waiting(g, 180);
            return;
        }
        if (n == 0) return;
        if (breakdown == null) breakdown = Materials.of(recipes, target, n);
        if (breakdown.steps().isEmpty()) {
            Draw.centered(g, Draw.fit(tr("uphone.craft.is_raw"), w - 16), w / 2f, 180, Ui.SECONDARY);
            return;
        }

        float top = 128;
        List<Materials.Amount> raw = breakdown.raw();
        List<Materials.Step> steps = breakdown.steps();
        float content = 14 + raw.size() * 24 + 6 + 14 + steps.size() * 24 + 16;
        float y = top - scrolled(V_CALC, content, BOTTOM - top);
        Draw.clip(g, 0, (int) top, w, (int) BOTTOM);
        Draw.text(g, tr("uphone.craft.raw"), 14, y + 3, Ui.SECONDARY);
        y += 14;
        Draw.roundRect(g, 8, y, w - 16, raw.size() * 24, Ui.RADIUS, Ui.CELL);
        for (Materials.Amount a : raw) {
            if (y > top - 24 && y < BOTTOM) line(g, a.item(), name(a.item()), count(a.count(), a.item()), y, top, mx, my);
            y += 24;
        }
        y += 6;
        Draw.text(g, tr("uphone.craft.steps"), 14, y + 3, Ui.SECONDARY);
        y += 14;
        Draw.roundRect(g, 8, y, w - 16, steps.size() * 24, Ui.RADIUS, Ui.CELL);
        for (Materials.Step step : steps) {
            if (y > top - 24 && y < BOTTOM) {
                String how = tr("uphone.craft.kind." + step.kind().name().toLowerCase(Locale.ROOT))
                        + " · " + tr("uphone.craft.times", step.crafts());
                line(g, step.item(), name(step.item()) + " ×" + step.made(), how, y, top, mx, my);
            }
            y += 24;
        }
        Draw.text(g, Draw.fit(tr("uphone.craft.no_fuel"), w - 28), 14, y + 5, Ui.SECONDARY);
        g.disableScissor();
    }

    /** A two-line row of the calculator; tapping it opens the item's recipes. */
    private void line(GuiGraphicsExtractor g, Item item, String title, String under, float y, float top, double mx, double my) {
        if (my >= top && my < BOTTOM && Draw.inside(mx, my, 8, y, Phone.W - 16, 24)) Draw.rect(g, 8, y, Phone.W - 16, 24, PRESSED);
        icon(g, item, 13, y + 4, 16);
        Draw.text(g, Draw.fit(title, Phone.W - 46), 34, y + 3, Ui.LABEL);
        Draw.text(g, Draw.fit(under, Phone.W - 46), 34, y + 13, Ui.SECONDARY);
        hit(8, y, Phone.W - 16, 24, top, BOTTOM, () -> {
            scroll[V_ITEM] = 0;
            pages.push(item);
        });
    }

    // ---- schematics ----

    private void fileList(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        if (files == null) files = CompletableFuture.supplyAsync(Schematics::list, Util.ioPool());
        Draw.text(g, Draw.fit(tr("uphone.craft.folder"), 118), 12, TOP + 5, Ui.SECONDARY);
        button(g, tr("uphone.craft.refresh"), 134, TOP, 58, 18, Ui.CELL, Ui.BLUE, mx, my, () -> files = null);
        if (files == null || !files.isDone()) {
            Draw.centered(g, tr("uphone.craft.loading"), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        List<Schematics.Entry> list = files.isCompletedExceptionally() ? List.of() : files.join();
        if (list.isEmpty()) {
            Draw.centered(g, Draw.fit(tr("uphone.craft.no_files"), w - 12), w / 2f, 180, Ui.LABEL);
            Draw.centered(g, Draw.fit(tr("uphone.craft.put_files"), w - 12), w / 2f, 196, Ui.SECONDARY);
            return;
        }
        float top = TOP + 24;
        float s = scrolled(V_FILES, list.size() * 28, BOTTOM - top);
        Draw.clip(g, 0, (int) top, w, (int) BOTTOM);
        Draw.roundRect(g, 8, top - s, w - 16, list.size() * 28, Ui.RADIUS, Ui.CELL);
        for (int i = (int) (s / 28); i < list.size() && top + i * 28 - s < BOTTOM; i++) {
            Schematics.Entry e = list.get(i);
            float y = top + i * 28 - s;
            if (e.equals(plan) || my >= top && my < BOTTOM && Draw.inside(mx, my, 8, y, w - 16, 28)) {
                Draw.rect(g, 8, y, w - 16, 28, PRESSED);
            }
            int cut = e.name().lastIndexOf('/');
            String under = tr("uphone.craft.size", Math.max(1, e.size() / 1024));
            if (cut >= 0) under = e.name().substring(0, cut) + " · " + under;
            Draw.text(g, Draw.fit(title(e), w - 44), 14, y + 5, Ui.LABEL);
            Draw.text(g, Draw.fit(under, w - 44), 14, y + 16, Ui.SECONDARY);
            Ui.chevron(g, w - 18, y + 10);
            hit(8, y, w - 16, 28, top, BOTTOM, () -> openPlan(e));
        }
        g.disableScissor();
    }

    /** The file's own name, without folders and the extension. */
    private static String title(Schematics.Entry e) {
        String n = e.name().substring(e.name().lastIndexOf('/') + 1);
        return n.substring(0, n.length() - ".litematic".length());
    }

    private void openPlan(Schematics.Entry entry) {
        plan = entry;
        parts = null;
        selected = null;
        scroll[V_PARTS] = 0;
        if (withInventory) countInventory();
        reading = CompletableFuture.supplyAsync(() -> {
            try {
                return new Loaded(Schematics.read(entry.path()), null);
            } catch (Schematics.TooBig e) {
                UPhone.LOG.warn("Schematic {} is too big: {}", entry.path(), e.getMessage());
                return new Loaded(null, "uphone.craft.too_big");
            } catch (IOException | RuntimeException | OutOfMemoryError | StackOverflowError e) {
                UPhone.LOG.warn("Could not read the schematic {}", entry.path(), e);
                return new Loaded(null, "uphone.craft.broken");
            }
        }, Util.ioPool());
    }

    private void countInventory() {
        inventory.clear();
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) inventory.merge(s.getItem(), (long) s.getCount(), Long::sum);
        }
    }

    /** What the player has of it: what was typed in, or what is on them when that is counted and is more. */
    private long got(Progress.Plan progress, Part p) {
        long typed = progress.have(p.key());
        return withInventory ? Math.max(typed, inventory.getOrDefault(p.item(), 0L)) : typed;
    }

    private long left(Progress.Plan progress, Part p) {
        return progress.done(p.key()) ? 0 : Math.max(0, p.need() - got(progress, p));
    }

    private void setHave(Progress.Plan progress, Part p, long n) {
        n = Math.max(0, Math.min(MAX_COUNT, n));
        progress.have(p.key(), n);
        have.set(n == 0 ? "" : String.valueOf(n));
        dirty = true;
    }

    private static void checkbox(GuiGraphicsExtractor g, float cx, float cy, boolean ticked, boolean enough) {
        Draw.circle(g, cx, cy, 7, ticked || enough ? GREEN : 0xFFC7C7CC);
        if (ticked) {
            for (int i = 0; i < 3; i++) Draw.rect(g, cx - 4 + i, cy - 1 + i, 1.5f, 1.5f, 0xFFFFFFFF);
            for (int i = 0; i < 5; i++) Draw.rect(g, cx - 1 + i, cy + 1 - i, 1.5f, 1.5f, 0xFFFFFFFF);
        } else {
            Draw.circle(g, cx, cy, 5.5f, 0xFFFFFFFF);
        }
    }

    private void partList(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        header(g, title(plan));
        if (!reading.isDone()) {
            Draw.centered(g, tr("uphone.craft.reading"), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        Loaded loaded = reading.isCompletedExceptionally() ? new Loaded(null, "uphone.craft.broken") : reading.join();
        if (loaded.contents() == null) {
            Draw.centered(g, Draw.fit(tr(loaded.error()), w - 12), w / 2f, 180, RED);
            return;
        }
        if (parts == null) {
            parts = loaded.contents().items().entrySet().stream()
                    .map(e -> new Part(e.getKey(), id(e.getKey()), e.getValue()))
                    .sorted(Comparator.comparingLong((Part p) -> -p.need()).thenComparing(p -> name(p.item())))
                    .toList();
        }
        Progress.Plan progress = Progress.of(plan.name());
        List<Part> shown = new ArrayList<>();
        long total = 0, gathered = 0;
        int ready = 0;
        for (Part p : parts) {
            long left = left(progress, p);
            total += p.need();
            gathered += p.need() - left;
            if (left == 0) ready++;
            if (left > 0 || !hideDone) shown.add(p);
        }

        String summary = tr("uphone.craft.progress", ready, parts.size(), gathered, total);
        if (loaded.contents().unknown() > 0) summary += " · " + tr("uphone.craft.unknown", loaded.contents().unknown());
        Draw.text(g, Draw.fit(summary, w - 20), 10, 50, Ui.SECONDARY);
        Draw.roundRect(g, 10, 61, w - 20, 3, 1.5f, PRESSED);
        if (total > 0) Draw.roundRect(g, 10, 61, (w - 20) * (float) ((double) gathered / total), 3, 1.5f, GREEN);
        button(g, tr(withInventory ? "uphone.craft.inventory_on" : "uphone.craft.inventory_off"), 8, 68, 91, 16,
                withInventory ? Ui.BLUE : Ui.CELL, withInventory ? 0xFFFFFFFF : Ui.BLUE, mx, my, () -> {
                    withInventory = !withInventory;
                    if (withInventory) countInventory();
                });
        button(g, tr("uphone.craft.hide_done"), 101, 68, 91, 16, hideDone ? Ui.BLUE : Ui.CELL,
                hideDone ? 0xFFFFFFFF : Ui.BLUE, mx, my, () -> hideDone = !hideDone);

        float top = 88, bottom = selected == null ? BOTTOM : PANEL - 4;
        float s = scrolled(V_PARTS, shown.size() * 28, bottom - top);
        if (shown.isEmpty()) {
            Draw.centered(g, tr(parts.isEmpty() ? "uphone.craft.empty_schematic" : "uphone.craft.all_done"), w / 2f, 180, Ui.SECONDARY);
        } else {
            Draw.clip(g, 0, (int) top, w, (int) bottom);
            Draw.roundRect(g, 8, top - s, w - 16, shown.size() * 28, Ui.RADIUS, Ui.CELL);
            for (int i = (int) (s / 28); i < shown.size() && top + i * 28 - s < bottom; i++) {
                Part p = shown.get(i);
                float y = top + i * 28 - s;
                if (p.equals(selected) || my >= top && my < bottom && Draw.inside(mx, my, 8, y, w - 16, 28)) {
                    Draw.rect(g, 8, y, w - 16, 28, PRESSED);
                }
                long left = left(progress, p);
                checkbox(g, 18, y + 14, progress.done(p.key()), left == 0);
                icon(g, p.item(), 30, y + 6, 16);
                Draw.text(g, Draw.fit(name(p.item()), w - 62), 50, y + 5, Ui.LABEL);
                String under = left == 0 ? tr("uphone.craft.ready", p.need())
                        : tr("uphone.craft.of", got(progress, p), p.need(), left);
                Draw.text(g, Draw.fit(under, w - 62), 50, y + 16, left == 0 ? GREEN : Ui.SECONDARY);
                hit(8, y, 20, 28, top, bottom, () -> {
                    progress.toggle(p.key());
                    dirty = true;
                });
                hit(28, y, w - 36, 28, top, bottom, () -> {
                    selected = p;
                    long n = progress.have(p.key());
                    have.set(n == 0 ? "" : String.valueOf(n));
                });
            }
            g.disableScissor();
        }
        if (selected != null) panel(g, progress, selected, mx, my);
    }

    /** The chosen material: how much there is of it, with buttons to change that. */
    private void panel(GuiGraphicsExtractor g, Progress.Plan progress, Part p, double mx, double my) {
        int w = Phone.W;
        Draw.roundRect(g, 8, PANEL, w - 16, 82, Ui.RADIUS, Ui.CELL);
        icon(g, p.item(), 13, PANEL + 3, 16);
        Draw.text(g, Draw.fit(name(p.item()), w - 62), 34, PANEL + 7, Ui.LABEL);
        hit(8, PANEL, w - 40, 20, () -> {
            scroll[V_ITEM] = 0;
            pages.push(p.item());
        });
        Draw.text(g, "x", w - 20, PANEL + 7, Ui.SECONDARY);
        hit(w - 30, PANEL, 22, 20, () -> selected = null);

        long left = left(progress, p);
        String need = tr("uphone.craft.need_left", count(p.need(), p.item()), count(left, p.item()));
        if (withInventory) need = tr("uphone.craft.in_inventory", inventory.getOrDefault(p.item(), 0L)) + " · " + need;
        Draw.text(g, Draw.fit(need, w - 28), 14, PANEL + 22, Ui.SECONDARY);

        int step = stack(p.item()).getMaxStackSize();
        long typed = progress.have(p.key());
        Draw.text(g, Draw.fit(tr("uphone.craft.have"), 30), 14, PANEL + 39, Ui.LABEL);
        Draw.roundRect(g, 45, PANEL + 34, 50, 18, 6, Ui.GROUP_BG);
        have.render(g, 50, PANEL + 39, 42, Ui.LABEL, FIELD_HINT);
        hit(45, PANEL + 34, 50, 18, () -> focus(have));
        button(g, tr("uphone.craft.minus_stack"), 98, PANEL + 34, 31, 18, Ui.GROUP_BG, Ui.BLUE, mx, my,
                () -> setHave(progress, p, typed - step));
        button(g, tr("uphone.craft.add_stack_short"), 131, PANEL + 34, 31, 18, Ui.GROUP_BG, Ui.BLUE, mx, my,
                () -> setHave(progress, p, typed + step));
        button(g, "+1", 164, PANEL + 34, 24, 18, Ui.GROUP_BG, Ui.BLUE, mx, my, () -> setHave(progress, p, typed + 1));

        boolean done = progress.done(p.key());
        button(g, tr(done ? "uphone.craft.not_done" : "uphone.craft.done"), 14, PANEL + 58, 84, 18,
                done ? Ui.GROUP_BG : GREEN, done ? Ui.BLUE : 0xFFFFFFFF, mx, my, () -> {
                    progress.toggle(p.key());
                    dirty = true;
                });
        button(g, tr("uphone.craft.how"), 102, PANEL + 58, 84, 18, Ui.BLUE, 0xFFFFFFFF, mx, my,
                () -> calculate(p.item(), left > 0 ? left : p.need()));
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        unfocus();
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (Draw.inside(mx, my, h.x(), h.y(), h.w(), h.h())) {
                h.action().run();
                hits.clear(); // they belong to what was on screen before
                phone.click();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        int view = !Ui.broad() ? view() : mx < Phone.W / 2f ? leftView() : rightView();
        if (view != NONE) scroll[view] = Math.max(0, Math.min(scrollMax[view], scroll[view] - (float) amount * 24));
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        TextField field = focused();
        if (field == null) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            unfocus();
            return true;
        }
        String before = field.value();
        boolean used = field.key(event);
        if (!field.value().equals(before)) edited(field);
        return used;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        TextField field = focused();
        if (field == null) return false;
        String before = field.value();
        boolean used = field.chr(event);
        if (!field.value().equals(before)) edited(field);
        return used;
    }

    private void edited(TextField field) {
        if (field == search) {
            scroll[V_RECIPES] = scroll[V_PICK] = 0;
            return;
        }
        field.set(field.value().replaceAll("[^0-9]", "")); // the number fields, also after pasting
        if (field == amount) {
            breakdown = null;
        } else if (plan != null && selected != null) {
            Progress.of(plan.name()).have(selected.key(), number(have));
            dirty = true;
        }
    }
}
