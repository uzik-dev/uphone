package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.trading.MerchantOffer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Who sells what: the trades of the villagers the player has traded with, as they were then, and the way to each.
 * Nothing is read from a villager whose trade window was not opened. Kept on this computer.
 */
public class VillagersApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("villagers.json");
    private static final Gson GSON = new Gson();
    private static final int KEEP = 300;
    private static final float SEARCH_Y = Phone.STATUS + 40, LIST_Y = SEARCH_Y + 34, ROW = 43;

    static final class Trade {
        JsonElement sell, buy, buy2;
        boolean out;
    }

    static final class Trader {
        String world = "", dim = "", id = "", name = "";
        int x, y, z;
        List<Trade> trades = new ArrayList<>();
    }

    /** One trade of one villager, ready to draw. */
    private record Row(Trader who, ItemStack sell, String label, String price, String search, boolean out) {
    }

    private static List<Trader> traders;
    /** The villager just used, and when: a trade window that opens right after is theirs. */
    private static AbstractVillager target;
    private static long targetAt;
    private Object screen;
    private AbstractVillager open;
    private int ticks;

    private final TextField search = new TextField(30);
    private List<Row> rows = List.of();
    private float scroll, scrollMax;

    public VillagersApp() {
        super("villagers");
    }

    public static void init() {
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() && player == Minecraft.getInstance().player && entity instanceof AbstractVillager v) {
                target = v;
                targetAt = System.currentTimeMillis();
            }
            return InteractionResult.PASS;
        });
    }

    // ---- what the trade window shows ----

    @Override
    public void backgroundTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !(mc.gui.screen() instanceof MerchantScreen now)) {
            screen = null;
            open = null;
            return;
        }
        if (now != screen) {
            screen = now;
            open = target != null && System.currentTimeMillis() - targetAt < 5000 ? target : null;
            target = null;
            ticks = 0;
        }
        // The offers come a moment after the window, and change as one trades.
        if (open != null && ++ticks % 10 == 5) keep(open, now.getMenu().getOffers());
    }

    private static void keep(AbstractVillager v, List<MerchantOffer> offers) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || offers.isEmpty()) return;
        DynamicOps<JsonElement> ops = mc.level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        Trader t = new Trader();
        t.world = Deaths.world();
        t.dim = mc.level.dimension().identifier().getPath();
        t.id = v.getUUID().toString();
        t.name = v.getName().getString();
        t.x = v.getBlockX();
        t.y = v.getBlockY();
        t.z = v.getBlockZ();
        for (MerchantOffer o : offers) {
            Trade trade = new Trade();
            trade.sell = encode(ops, o.getResult());
            trade.buy = encode(ops, o.getCostA());
            trade.buy2 = encode(ops, o.getCostB());
            trade.out = o.isOutOfStock();
            if (trade.sell != null && trade.buy != null) t.trades.add(trade);
        }
        List<Trader> all = traders();
        Trader old = all.stream().filter(o -> o.id.equals(t.id) && o.world.equals(t.world)).findFirst().orElse(null);
        if (old != null && GSON.toJson(old).equals(GSON.toJson(t))) return;
        if (old != null) all.remove(old);
        all.addFirst(t);
        while (all.size() > KEEP) all.removeLast();
        save();
    }

    private static JsonElement encode(DynamicOps<JsonElement> ops, ItemStack stack) {
        return stack.isEmpty() ? null : ItemStack.CODEC.encodeStart(ops, stack).result().orElse(null);
    }

    private static List<Trader> traders() {
        if (traders == null) {
            try {
                if (Files.exists(FILE)) traders = GSON.fromJson(Files.readString(FILE), new TypeToken<ArrayList<Trader>>() {
                }.getType());
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (traders == null) traders = new ArrayList<>();
            traders.removeIf(t -> t == null || t.world == null || t.dim == null || t.id == null || t.name == null || t.trades == null);
            traders.forEach(t -> t.trades.removeIf(trade -> trade == null));
        }
        return traders;
    }

    private static void save() {
        try {
            UPhone.write(FILE, GSON.toJson(traders()));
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
        scroll = 0;
        search.set("");
        collect();
    }

    private void collect() {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        DynamicOps<JsonElement> ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        String world = Deaths.world(), dim = level.dimension().identifier().getPath();
        List<Row> out = new ArrayList<>();
        for (Trader t : traders()) {
            if (!t.world.equals(world)) continue;
            for (Trade trade : t.trades) {
                ItemStack sell = decode(ops, trade.sell), buy = decode(ops, trade.buy), buy2 = decode(ops, trade.buy2);
                if (sell.isEmpty()) continue;
                String name = sell.getHoverName().getString(), magic = enchantments(sell);
                // An enchanted book is told by what is in it, not by being a book.
                String label = magic.isEmpty() ? name : magic;
                if (sell.getCount() > 1) label += " ×" + sell.getCount();
                String price = buy.getCount() + " × " + buy.getHoverName().getString()
                        + (buy2.isEmpty() ? "" : " + " + buy2.getHoverName().getString());
                String words = (name + " " + magic + " " + t.name).toLowerCase(Locale.ROOT);
                out.add(new Row(t, sell, label, price, words, trade.out));
            }
        }
        out.sort(Comparator.comparingDouble((Row r) -> r.who.dim.equals(dim) ? Pocket.far(r.who.x, r.who.z) : Double.MAX_VALUE));
        rows = out;
    }

    private static ItemStack decode(DynamicOps<JsonElement> ops, JsonElement json) {
        return json == null ? ItemStack.EMPTY : ItemStack.CODEC.parse(ops, json).result().orElse(ItemStack.EMPTY);
    }

    private static String enchantments(ItemStack stack) {
        var all = stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, stack.getEnchantments());
        return String.join(", ", all.entrySet().stream()
                .map(e -> Enchantment.getFullname(e.getKey(), e.getIntValue()).getString()).toList());
    }

    private List<Row> list() {
        String wanted = search.value().strip().toLowerCase(Locale.ROOT);
        return rows.stream().filter(r -> r.search.contains(wanted)).toList();
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        search.placeholder = tr("uphone.villagers.search");
        Draw.roundRect(g, 12, SEARCH_Y, w - 24, 24, 9, Ui.CELL);
        search.render(g, 22, SEARCH_Y + 8, w - 44, Ui.LABEL, 0xFFB0B0B5);
        float bottom = Phone.H - 14;
        List<Row> list = list();
        if (list.isEmpty()) {
            String key = rows.isEmpty() ? "uphone.villagers.empty" : "uphone.villagers.none";
            Pocket.wrap(g, tr(key), w / 2f, 170, w - 40, Ui.SECONDARY, true);
        }
        var level = Minecraft.getInstance().level;
        String dim = level == null ? "" : level.dimension().identifier().getPath();
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Row r = list.get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 3, 9, Ui.CELL);
            Pocket.item(g, r.sell, 17, y + 6, 1);
            Draw.text(g, Draw.fit(r.label, w - 62), 38, y + 5, r.out ? Ui.SECONDARY : Ui.LABEL);
            String where = r.who.dim.equals(dim) ? Pocket.far(r.who.x, r.who.z) + " m " + Pocket.arrow(r.who.x, r.who.z)
                    : Pocket.dimensionName(r.who.dim);
            Draw.text(g, Draw.fit(r.out ? tr("uphone.villagers.out") : r.price, w - 56), 38, y + 17, Ui.SECONDARY);
            float right = Draw.font().width(where);
            Draw.text(g, Draw.fit(r.who.name, w - 62 - right), 38, y + 28, Ui.SECONDARY);
            Draw.right(g, where, w - 18, y + 28, Ui.BLUE);
            Draw.right(g, "✕", w - 18, y + 5, Ui.SECONDARY);
        }
        g.disableScissor();
        scrollMax = Math.max(0, list.size() * ROW - (bottom - LIST_Y));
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
        List<Row> list = list();
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        float y = LIST_Y + i * ROW - scroll;
        if (i < 0 || i >= list.size() || mx < Phone.W - 30 || my >= y + 16) return false;
        traders().remove(list.get(i).who);
        save();
        collect();
        phone.click();
        return true;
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
