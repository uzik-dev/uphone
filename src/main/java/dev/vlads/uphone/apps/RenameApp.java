package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What an item turns into when renamed in an anvil: reads the loaded resource packs for the names that pick another
 * model (the game's own "select by custom name"), and shows each the way the game would draw it.
 */
public class RenameApp extends App {
    private static final float SEARCH_Y = Phone.STATUS + 40, LIST_Y = SEARCH_Y + 34, ROW = 30, CELL_H = 62;
    private static final int COLS = 2;
    private static final float BACK_BOTTOM = LIST_Y - 4;

    /** One model and the names that give it. */
    private record Variant(List<String> names, ItemStack preview) {
    }

    private record Entry(Item item, String name, List<Variant> variants, boolean held) {
    }

    private final TextField search = new TextField(50);
    private List<Entry> items = List.of();
    private Entry chosen;
    private Variant shown;
    private float scroll, scrollMax, itemScroll;
    private String copied;

    public RenameApp() {
        super("rename");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        chosen = null;
        shown = null;
        scroll = 0;
        search.set("");
        collect();
    }

    // ---- reading the packs ----

    private void collect() {
        Minecraft mc = Minecraft.getInstance();
        List<Entry> out = new ArrayList<>();
        mc.getResourceManager().listResources("items", id -> id.getPath().endsWith(".json")).forEach((file, resource) -> {
            String path = file.getPath().substring("items/".length(), file.getPath().length() - ".json".length());
            Identifier id = Identifier.fromNamespaceAndPath(file.getNamespace(), path);
            if (!BuiltInRegistries.ITEM.containsKey(id)) return;
            List<List<String>> cases = read(file, resource);
            if (cases.isEmpty()) return;
            Item item = BuiltInRegistries.ITEM.getValue(id);
            List<Variant> variants = new ArrayList<>();
            String own = new ItemStack(item).getHoverName().getString();
            for (List<String> all : cases) {
                // Only what an anvil can give: no character it drops ('§' among them), and not the item's own name.
                List<String> names = all.stream().filter(n -> StringUtil.filterText(n).equals(n) && !n.equals(own)).toList();
                if (names.isEmpty()) continue;
                ItemStack stack = new ItemStack(item);
                stack.set(DataComponents.CUSTOM_NAME, Component.literal(names.getFirst()));
                variants.add(new Variant(names, stack));
            }
            if (variants.isEmpty()) return;
            boolean held = mc.player != null && mc.player.getInventory().contains(s -> s.is(item));
            out.add(new Entry(item, own, variants, held));
        });
        out.sort(Comparator.comparing((Entry e) -> !e.held).thenComparing(e -> e.name));
        items = out;
    }

    /** The groups of names one item definition knows; a name stands in one group only. */
    private static List<List<String>> read(Identifier file, Resource resource) {
        try {
            String json = resource.readAllAsString();
            if (!json.contains("custom_name")) return List.of();
            Map<String, List<String>> found = new LinkedHashMap<>();
            walk(JsonParser.parseString(json), found);
            return found.values().stream().distinct().toList();
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read {}", file, e);
            return List.of();
        }
    }

    private static void walk(JsonElement at, Map<String, List<String>> found) {
        if (at.isJsonArray()) {
            at.getAsJsonArray().forEach(e -> walk(e, found));
            return;
        }
        if (!at.isJsonObject()) return;
        JsonObject o = at.getAsJsonObject();
        if (is(o, "type", "select") && is(o, "property", "component") && is(o, "component", "custom_name")
                && o.has("cases") && o.get("cases").isJsonArray()) {
            for (JsonElement c : o.getAsJsonArray("cases")) {
                if (!c.isJsonObject() || !c.getAsJsonObject().has("when")) continue;
                List<String> names = new ArrayList<>();
                JsonElement when = c.getAsJsonObject().get("when");
                if (when.isJsonArray()) when.getAsJsonArray().forEach(e -> name(e, names));
                else name(when, names);
                names.removeIf(found::containsKey);
                List<String> group = List.copyOf(names);
                group.forEach(n -> found.put(n, group));
            }
        }
        o.entrySet().forEach(e -> walk(e.getValue(), found));
    }

    private static boolean is(JsonObject o, String key, String value) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) return false;
        String s = o.get(key).getAsString();
        return s.equals(value) || s.equals("minecraft:" + value);
    }

    /** Only a plain name counts: an anvil cannot give a colour or a style. */
    private static void name(JsonElement e, List<String> out) {
        String s = null;
        if (e.isJsonPrimitive()) s = e.getAsString();
        else if (e.isJsonObject() && e.getAsJsonObject().size() == 1 && e.getAsJsonObject().has("text")) {
            s = e.getAsJsonObject().get("text").getAsString();
        }
        if (s != null && !s.isBlank() && s.length() <= 50 && !out.contains(s)) out.add(s);
    }

    // ---- the screen ----

    private String wanted() {
        return search.value().strip().toLowerCase(Locale.ROOT);
    }

    private List<Entry> list() {
        String wanted = wanted();
        return items.stream().filter(e -> e.name.toLowerCase(Locale.ROOT).contains(wanted)
                || BuiltInRegistries.ITEM.getKey(e.item).getPath().contains(wanted)).toList();
    }

    private List<Variant> variants() {
        String wanted = wanted();
        return chosen.variants.stream()
                .filter(v -> v.names.stream().anyMatch(n -> n.toLowerCase(Locale.ROOT).contains(wanted))).toList();
    }

    private static void icon(GuiGraphicsExtractor g, ItemStack stack, float x, float y, float scale) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.fakeItem(stack, 0, 0);
        g.pose().popMatrix();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        if (items.isEmpty()) {
            Pocket.wrap(g, tr("uphone.rename.empty"), w / 2f, 150, w - 40, Ui.SECONDARY, true);
            return;
        }
        float bottom = Phone.H - 14;
        if (shown != null) {
            Draw.text(g, "< " + chosen.name, 12, SEARCH_Y + 8, Ui.BLUE);
            Draw.roundRect(g, w / 2f - 48, LIST_Y, 96, 96, 14, Ui.CELL);
            icon(g, shown.preview, w / 2f - 40, LIST_Y + 8, 5);
            float y = Pocket.wrap(g, tr("uphone.rename.how"), w / 2f, LIST_Y + 108, w - 32, Ui.SECONDARY, true) + 4;
            for (String n : shown.names) {
                if (y > bottom - 44) break;
                y = Pocket.wrap(g, n, w / 2f, y, w - 32, Ui.LABEL, true) + 2;
            }
            boolean done = shown.names.getFirst().equals(copied);
            Pocket.button(g, mx, my, 24, bottom - 30, w - 48, 24, tr(done ? "uphone.rename.copied" : "uphone.rename.copy"),
                    Ui.BLUE, 0xFFFFFFFF);
            return;
        }
        search.placeholder = tr(chosen == null ? "uphone.rename.item" : "uphone.rename.name");
        Draw.roundRect(g, 12, SEARCH_Y, w - 24, 24, 9, Ui.CELL);
        float left = 22;
        if (chosen != null) {
            Draw.text(g, "<", 20, SEARCH_Y + 8, Ui.BLUE);
            left = 34;
        }
        search.render(g, left, SEARCH_Y + 8, w - left - 22, Ui.LABEL, 0xFFB0B0B5);
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        float height;
        if (chosen == null) {
            List<Entry> list = list();
            for (int i = 0; i < list.size(); i++) {
                float y = LIST_Y + i * ROW - scroll;
                if (y < LIST_Y - ROW || y > bottom) continue;
                Entry e = list.get(i);
                Draw.roundRect(g, 12, y, w - 24, ROW - 3, 9, Ui.CELL);
                icon(g, new ItemStack(e.item), 18, y + 5, 1);
                String n = String.valueOf(e.variants.size());
                Draw.text(g, Draw.fit(e.name, w - 90), 40, y + (e.held ? 4 : 9), Ui.LABEL);
                if (e.held) Draw.text(g, tr("uphone.rename.held"), 40, y + 15, Ui.SECONDARY);
                Draw.right(g, n, w - 20, y + 9, Ui.BLUE);
            }
            height = list.size() * ROW;
        } else {
            List<Variant> list = variants();
            float cell = (w - 20) / (float) COLS;
            for (int i = 0; i < list.size(); i++) {
                float x = 12 + i % COLS * cell, y = LIST_Y + i / COLS * CELL_H - scroll;
                if (y < LIST_Y - CELL_H || y > bottom) continue;
                Variant v = list.get(i);
                Draw.roundRect(g, x, y, cell - 4, CELL_H - 4, 9, Ui.CELL);
                icon(g, v.preview, x + cell / 2 - 18, y + 3, 2);
                var words = Draw.font().split(FormattedText.of(v.names.getFirst()), (int) cell - 12);
                for (int k = 0; k < Math.min(2, words.size()); k++) {
                    int at = Math.round(x + cell / 2 - 2 - Draw.font().width(words.get(k)) / 2f);
                    g.text(Draw.font(), words.get(k), at, Math.round(y + 37 + k * 10), Draw.ink(Ui.LABEL), false);
                }
            }
            height = (list.size() + COLS - 1) / COLS * CELL_H;
        }
        g.disableScissor();
        scrollMax = Math.max(0, height - (bottom - LIST_Y));
        scroll = Math.max(0, Math.min(scroll, scrollMax));
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        if (items.isEmpty()) return false;
        float bottom = Phone.H - 14;
        if (shown != null) {
            if (my < BACK_BOTTOM && my >= SEARCH_Y) {
                shown = null;
            } else if (Draw.inside(mx, my, 24, bottom - 30, w - 48, 24)) {
                copied = shown.names.getFirst();
                Minecraft.getInstance().keyboardHandler.setClipboard(copied);
            } else {
                return false;
            }
            phone.click();
            return true;
        }
        boolean inSearch = Draw.inside(mx, my, 12, SEARCH_Y, w - 24, 24);
        boolean toItems = inSearch && chosen != null && mx < 32;
        search.focus(inSearch && !toItems);
        if (toItems) {
            toItems();
        } else if (my >= LIST_Y && my < bottom) {
            if (chosen == null) {
                List<Entry> list = list();
                int i = (int) ((my - LIST_Y + scroll) / ROW);
                if (i < 0 || i >= list.size()) return false;
                chosen = list.get(i);
                itemScroll = scroll;
                scroll = 0;
                search.set("");
            } else {
                List<Variant> list = variants();
                float cell = (w - 20) / (float) COLS;
                int col = (int) ((mx - 12) / cell), i = (int) ((my - LIST_Y + scroll) / CELL_H) * COLS + col;
                if (col < 0 || col >= COLS || i < 0 || i >= list.size()) return false;
                shown = list.get(i);
                copied = null;
            }
        } else if (!inSearch) {
            return false;
        }
        phone.click();
        return true;
    }

    private void toItems() {
        chosen = null;
        search.set("");
        scroll = itemScroll;
    }

    @Override
    public boolean back() {
        if (shown != null) {
            shown = null;
        } else if (chosen != null) {
            toItems();
        } else {
            return false;
        }
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (shown == null) scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 26));
        return true;
    }

    @Override
    public void unfocus() {
        search.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return search.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!search.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) search.focus(false);
        else search.key(event);
        scroll = 0;
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        scroll = 0;
        return search.chr(event);
    }
}
