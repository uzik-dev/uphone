package dev.vlads.uphone.apps;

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
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** What to put into the brewing stand, and in what order: every potion, with the shortest way to it from water. */
public class PotionsApp extends App {
    private static final float SEARCH_Y = Phone.STATUS + 40, LIST_Y = SEARCH_Y + 34, ROW = 46, OPEN = 30;

    private record Potion(String id, String name, String tag, ItemStack icon, List<ItemStack> steps) {
    }

    private final TextField search = new TextField(30);
    private List<Potion> potions = List.of();
    private String open = "";
    private float scroll, scrollMax;

    public PotionsApp() {
        super("potions");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        scroll = 0;
        open = "";
        search.set("");
        potions = read();
    }

    /** Breadth first from the water bottle, so that the first way found to a potion is the shortest. */
    private static List<Potion> read() {
        Map<String, List<String[]>> from = new LinkedHashMap<>();
        var table = PotionsApp.class.getResourceAsStream("/assets/uphone/brewing.txt");
        if (table == null) return List.of();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(table, StandardCharsets.UTF_8))) {
            for (String line : in.lines().toList()) {
                String[] p = line.split(" ");
                if (!line.startsWith("#") && p.length == 3) from.computeIfAbsent(p[0], k -> new ArrayList<>()).add(p);
            }
        } catch (IOException e) {
            UPhone.LOG.warn("Could not read the brewing table", e);
        }
        Map<String, List<String>> ways = new LinkedHashMap<>();
        ways.put("water", List.of());
        List<String> queue = new ArrayList<>(List.of("water"));
        for (int i = 0; i < queue.size(); i++) {
            for (String[] p : from.getOrDefault(queue.get(i), List.of())) {
                if (ways.containsKey(p[2])) continue;
                List<String> way = new ArrayList<>(ways.get(p[0]));
                way.add(p[1]);
                ways.put(p[2], way);
                queue.add(p[2]);
            }
        }
        List<Potion> out = new ArrayList<>();
        ways.forEach((id, way) -> {
            // Water and the two that do nothing are not worth a row.
            if (id.equals("water") || id.equals("mundane") || id.equals("thick") || id.equals("awkward")) return;
            var potion = BuiltInRegistries.POTION.get(Identifier.withDefaultNamespace(id));
            if (potion.isEmpty()) return;
            PotionContents contents = new PotionContents(Optional.of(potion.get()), Optional.empty(), List.of(), Optional.empty());
            ItemStack icon = new ItemStack(Items.POTION);
            icon.set(DataComponents.POTION_CONTENTS, contents);
            String name = contents.getName("item.minecraft.potion.effect.").getString();
            // "Long" goes beside the steps: after the name it would not fit.
            String tag = id.startsWith("long_") ? tr("uphone.potions.long") : "";
            if (id.startsWith("strong_")) name += " " + tr("uphone.potions.strong");
            List<ItemStack> steps = way.stream()
                    .map(s -> new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(s)))).toList();
            out.add(new Potion(id, name, tag, icon, steps));
        });
        out.sort(Comparator.comparing(Potion::name).thenComparing(Potion::tag));
        return out;
    }

    private List<Potion> list() {
        String wanted = search.value().strip().toLowerCase(Locale.ROOT);
        return potions.stream()
                .filter(p -> (p.name + " " + p.tag).toLowerCase(Locale.ROOT).contains(wanted) || p.id.contains(wanted)).toList();
    }

    private float height(Potion p) {
        return p.id.equals(open) ? ROW + OPEN + p.steps.size() * 11 - 24 : ROW;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        search.placeholder = tr("uphone.potions.search");
        Draw.roundRect(g, 12, SEARCH_Y, w - 24, 24, 9, Ui.CELL);
        search.render(g, 22, SEARCH_Y + 8, w - 44, Ui.LABEL, 0xFFB0B0B5);
        float bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        float y = LIST_Y - scroll, total = 0;
        for (Potion p : list()) {
            float h = height(p);
            if (y + h > LIST_Y && y < bottom) {
                Draw.roundRect(g, 12, y, w - 24, h - 3, 9, Ui.CELL);
                Pocket.item(g, p.icon, 17, y + 4, 1);
                Draw.text(g, Draw.fit(p.name, w - 58), 38, y + 8, Ui.LABEL);
                float x = 20;
                for (int i = 0; i < p.steps.size(); i++) {
                    if (i > 0) Draw.text(g, "›", x - 8, y + 28, Ui.SECONDARY);
                    Pocket.item(g, p.steps.get(i), x, y + 23, 1);
                    x += 28;
                }
                Draw.right(g, p.tag, w - 20, y + 28, Ui.BLUE);
                if (p.id.equals(open)) {
                    for (int i = 0; i < p.steps.size(); i++) {
                        Draw.text(g, Draw.fit((i + 1) + ". " + p.steps.get(i).getHoverName().getString(), w - 40), 20,
                                y + 44 + i * 11, Ui.SECONDARY);
                    }
                }
            }
            y += h;
            total += h;
        }
        String foot = tr("uphone.potions.foot");
        Pocket.wrap(g, foot, w / 2f, y + 6, w - 32, Ui.SECONDARY, true);
        total += 40;
        g.disableScissor();
        scrollMax = Math.max(0, total - (bottom - LIST_Y));
        scroll = Math.max(0, Math.min(scroll, scrollMax));
    }

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, this::touch);
    }

    private boolean touch(double mx, double my) {
        search.focus(Draw.inside(mx, my, 12, SEARCH_Y, Phone.W - 24, 24));
        if (search.focused()) return true;
        if (my < LIST_Y || my >= Phone.H - 14) return false;
        float y = LIST_Y - scroll;
        for (Potion p : list()) {
            float h = height(p);
            if (my >= y && my < y + h) {
                open = p.id.equals(open) ? "" : p.id;
                phone.click();
                return true;
            }
            y += h;
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 22));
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
