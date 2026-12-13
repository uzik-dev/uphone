package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** "Where are my diamonds": the items seen in opened chests, and which chest, how far and which way. */
public class StorageApp extends App {
    private static final float SEARCH_Y = Phone.STATUS + 40, LIST_Y = SEARCH_Y + 34, ROW = 30;

    private record Row(String id, String name, ItemStack icon, int count, int places) {
    }

    private final TextField search = new TextField(30);
    /** The item whose chests are shown; null for the list of items. */
    private String item;
    private float scroll, scrollMax;
    private List<Row> rows = List.of();
    private List<Stock.Place> where = List.of();

    public StorageApp() {
        super("storage");
    }

    @Override
    public void backgroundTick() {
        Stock.tick();
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        item = null;
        scroll = 0;
        search.set("");
        collect();
    }

    private static ItemStack stack(String id) {
        Identifier key = Identifier.tryParse(id);
        return key == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.getValue(key));
    }

    private void collect() {
        Map<String, int[]> found = new HashMap<>();
        for (Stock.Place p : Stock.here()) {
            p.items.forEach((id, n) -> {
                int[] sum = found.computeIfAbsent(id, k -> new int[2]);
                sum[0] += n;
                sum[1]++;
            });
        }
        List<Row> list = new ArrayList<>();
        found.forEach((id, sum) -> {
            ItemStack icon = stack(id);
            list.add(new Row(id, icon.isEmpty() ? id : icon.getHoverName().getString(), icon, sum[0], sum[1]));
        });
        list.sort(Comparator.comparingInt((Row r) -> -r.count));
        rows = list;
    }

    private static double distance(Stock.Place p) {
        var player = Minecraft.getInstance().player;
        var level = Minecraft.getInstance().level;
        if (p.ender || player == null || level == null || !level.dimension().identifier().getPath().equals(p.dim)) {
            return Double.MAX_VALUE;
        }
        return Math.sqrt(player.distanceToSqr(p.x + 0.5, p.y, p.z + 0.5));
    }

    /** An arrow by where the player looks: up is straight ahead. */
    private static String arrow(Stock.Place p) {
        var player = Minecraft.getInstance().player;
        double to = Math.toDegrees(Math.atan2(-(p.x + 0.5 - player.getX()), p.z + 0.5 - player.getZ()));
        int eighth = Math.floorMod((int) Math.round((to - player.getYRot()) / 45), 8);
        return new String[]{"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"}[eighth];
    }

    private static void icon(GuiGraphicsExtractor g, ItemStack stack, float x, float y) {
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.fakeItem(stack, 0, 0);
        g.pose().popMatrix();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        float bottom = Phone.H - 14;
        int shown;
        if (item == null) {
            search.placeholder = tr("uphone.storage.search");
            Draw.roundRect(g, 12, SEARCH_Y, w - 24, 24, 9, Ui.CELL);
            search.render(g, 22, SEARCH_Y + 8, w - 44, Ui.LABEL, 0xFFB0B0B5);
            String wanted = search.value().strip().toLowerCase(Locale.ROOT);
            List<Row> list = rows.stream().filter(r -> r.name.toLowerCase(Locale.ROOT).contains(wanted) || r.id.contains(wanted)).toList();
            shown = list.size();
            if (list.isEmpty()) {
                String key = rows.isEmpty() ? "uphone.storage.empty" : "uphone.storage.none";
                Draw.centered(g, Draw.fit(tr(key), w - 16), w / 2f, 180, Ui.SECONDARY);
            }
            Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
            for (int i = 0; i < list.size(); i++) {
                float y = LIST_Y + i * ROW - scroll;
                if (y < LIST_Y - ROW || y > bottom) continue;
                Row r = list.get(i);
                Draw.roundRect(g, 12, y, w - 24, ROW - 3, 9, Ui.CELL);
                icon(g, r.icon, 18, y + 5);
                Draw.text(g, Draw.fit(r.name, w - 110), 40, y + 9, Ui.LABEL);
                Draw.right(g, String.valueOf(r.count), w - 20, y + 9, Ui.BLUE);
            }
        } else {
            Draw.text(g, "< " + tr("uphone.storage.back"), 12, SEARCH_Y + 8, Ui.BLUE);
            ItemStack stack = stack(item);
            icon(g, stack, w - 34, SEARCH_Y + 4);
            boolean lit = Stock.lit(item);
            Draw.right(g, tr(lit ? "uphone.storage.lit" : "uphone.storage.light"), w - 40, SEARCH_Y + 8, lit ? 0xFFB8860B : Ui.BLUE);
            where = Stock.here().stream().filter(p -> p.items.containsKey(item)).sorted(Comparator.comparingDouble(StorageApp::distance)).toList();
            shown = where.size();
            Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
            for (int i = 0; i < where.size(); i++) {
                float y = LIST_Y + i * ROW - scroll;
                if (y < LIST_Y - ROW || y > bottom) continue;
                Stock.Place p = where.get(i);
                Draw.roundRect(g, 12, y, w - 24, ROW - 3, 9, Ui.CELL);
                double far = distance(p);
                String at = p.ender ? tr("uphone.storage.ender") : p.x + " " + p.y + " " + p.z;
                String how = p.ender ? "" : far == Double.MAX_VALUE ? p.dim : Math.round(far) + " m " + arrow(p);
                Draw.text(g, Draw.fit(at, w - 90), 20, y + 4, Ui.LABEL);
                Draw.text(g, Draw.fit(how + (how.isEmpty() ? "" : " · ") + Deaths.when(p.at), w - 90), 20, y + 16, Ui.SECONDARY);
                Draw.right(g, "×" + p.items.get(item), w - 38, y + 9, Ui.BLUE);
                Draw.right(g, "✕", w - 20, y + 9, Ui.SECONDARY);
            }
        }
        g.disableScissor();
        scrollMax = Math.max(0, shown * ROW - (bottom - LIST_Y));
        scroll = Math.max(0, Math.min(scroll, scrollMax));
    }

    @Override
    public boolean click(double mx, double my) {
        int w = Phone.W;
        search.focus(item == null && Draw.inside(mx, my, 12, SEARCH_Y, w - 24, 24));
        if (item != null && my >= SEARCH_Y && my < LIST_Y && mx < w / 2.0) {
            item = null;
            scroll = 0;
            collect();
        } else if (item != null && my >= SEARCH_Y && my < LIST_Y) {
            Stock.light(Stock.lit(item) ? null : item);
        } else if (my >= LIST_Y && my < Phone.H - 14) {
            int i = (int) ((my - LIST_Y + scroll) / ROW);
            if (item == null) {
                String wanted = search.value().strip().toLowerCase(Locale.ROOT);
                List<Row> list = rows.stream().filter(r -> r.name.toLowerCase(Locale.ROOT).contains(wanted) || r.id.contains(wanted)).toList();
                if (i < 0 || i >= list.size()) return false;
                item = list.get(i).id;
                scroll = 0;
                Stock.light(item);
            } else {
                if (i < 0 || i >= where.size() || mx < w - 34) return false;
                Stock.forget(where.get(i));
            }
        } else if (!search.focused()) {
            return false;
        }
        phone.click();
        return true;
    }

    @Override
    public boolean back() {
        if (item == null) return false;
        item = null;
        scroll = 0;
        collect();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 20));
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
