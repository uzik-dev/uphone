package dev.vlads.uphone.apps;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * "Bring me 64 stone": an order to a friend, who agrees and carries it over, both seeing an arrow and the metres
 * between them until the friend arrives. It is the Taxi's talk between phones ({@link Peer}, kind "courier") with
 * an item and a number added, so the relay needs no change. The game moves no items: handing them over is up to
 * the two players. What one is asked for is checked here, nothing is taken from the frame on trust.
 */
public class CourierApp extends App {
    private static final int CELLS = 16;
    private static final long ANSWER_MS = 60_000, SILENT_MS = 90_000;
    /** How near over the ground, and in height, counts as having met. */
    private static final int MET = 6, MET_UP = 4, MOST = 2304;
    private static final float SEARCH_Y = Phone.STATUS + 62, GRID_Y = Phone.STATUS + 88, CELL_H = 24, COUNT_Y = GRID_Y + 4 * CELL_H + 6, SWITCH_Y = COUNT_Y + 30,
            LIST_Y = SWITCH_Y + 34, ROW = 30, SWITCH_H = 24;

    /** The things to choose from, made when first needed: the game's items are not there when the apps are made. */
    private static final class Choices {
        static final Item[] LIST = {Items.STONE, Items.COBBLESTONE, Items.OAK_LOG, Items.COAL, Items.IRON_INGOT,
                Items.GOLD_INGOT, Items.DIAMOND, Items.REDSTONE, Items.BREAD, Items.COOKED_BEEF, Items.TORCH, Items.ARROW,
                Items.GLASS, Items.SAND, Items.ENDER_PEARL, Items.GOLDEN_APPLE};
    }

    private enum Stage {
        /** Nothing going on; I asked and wait; I was asked and decide; the carrying is on. */
        NONE, ASKING, OFFERED, CARRYING
    }

    private Stage stage = Stage.NONE;
    private String friend = "", note = "";
    /** This player is the one who carries. */
    private boolean carrying;
    /** What is asked for: the item's name in the game's list, and how many. */
    private String item = "";
    private int count = 64;
    /** What the player is about to ask for: any item of the game, found by name. */
    private Item picked = Items.STONE;
    private final TextField search = new TextField(40);
    /** Every item of the game by name, made when first needed (names need the language to be loaded). */
    private List<Item> index;
    private List<Item> shown = List.of();
    private String shownFor;
    private int want = 64;
    /** The other one's last word of where they are. */
    private int x, z;
    private Integer height;
    private String dim = "", server = "";
    private long heard;
    private int ticks;
    private float scroll, scrollMax;
    private final TaxiRules rules = new TaxiRules();

    public CourierApp() {
        super("courier");
        Peer.on("courier", this::hear);
    }

    @Override
    public int badge() {
        return stage == Stage.OFFERED ? 1 : 0;
    }

    // ---- the line ----

    private static JsonObject answer(String word) {
        JsonObject o = new JsonObject();
        o.addProperty("a", word);
        return o;
    }

    private boolean say(String word) {
        JsonObject o = answer(word);
        LocalPlayer me = Minecraft.getInstance().player;
        if (word.equals("order")) {
            o.addProperty("i", item);
            o.addProperty("n", count);
        }
        // Where one stands goes with an order and a ride only: not with "no", not with "over".
        if (me != null && (word.equals("order") || word.equals("yes") || word.equals("at"))) {
            o.addProperty("x", me.getBlockX());
            o.addProperty("y", me.getBlockY());
            o.addProperty("z", me.getBlockZ());
            o.addProperty("d", Pocket.dimension());
            o.addProperty("s", Locations.server(Minecraft.getInstance()));
        }
        return Peer.send(friend, "courier", o);
    }

    /** The item of that name, or null when there is no such thing. */
    private static Item itemOf(String name) {
        if (!name.matches("[a-z0-9_]{1,40}")) return null;
        Identifier id = Identifier.withDefaultNamespace(name);
        if (!BuiltInRegistries.ITEM.containsKey(id)) return null;
        Item found = BuiltInRegistries.ITEM.getValue(id);
        return found == Items.AIR ? null : found;
    }

    private static String nameOf(String name, int n) {
        Item found = itemOf(name);
        return n + " × " + (found == null ? name : new ItemStack(found).getHoverName().getString());
    }

    private void hear(String from, JsonObject o) {
        if (!Pocket.has(Pocket.friends(), from)) return;
        String word = o.get("a").getAsString();
        boolean with = from.equalsIgnoreCase(friend);
        if (word.equals("order")) {
            if (stage != Stage.NONE && !with) {
                Peer.send(from, "courier", answer("no")); // busy: the one who asked need not wait for an answer
                return;
            }
            Item found = itemOf(o.get("i").getAsString());
            int n = Math.max(1, Math.min(MOST, o.get("n").getAsInt()));
            if (found == null || stage == Stage.NONE && (!Home.has(this) || PhoneConfig.get().courierOff)) {
                // Not a courier, or no Courier on this phone: no notification, and the one who asked is told at once.
                Peer.send(from, "courier", answer("no"));
                return;
            }
            friend = from;
            stage = Stage.OFFERED;
            carrying = true;
            item = BuiltInRegistries.ITEM.getKey(found).getPath();
            count = n;
            place(o);
            if (!Messenger.muted(from)) {
                Banner.notify(this, title(), tr("uphone.courier.asks", PhoneConfig.nameOf(from), nameOf(item, count)));
                Phone.alert(SoundEvents.NOTE_BLOCK_BELL.value(), 0.7f, 0.8f);
            }
        } else if (!with || stage == Stage.NONE) {
            return;
        } else if (word.equals("yes") && stage == Stage.ASKING) {
            stage = Stage.CARRYING;
            place(o);
            Banner.notify(this, title(), tr("uphone.courier.coming", PhoneConfig.nameOf(from)));
        } else if (word.equals("at") && stage == Stage.CARRYING) {
            place(o);
        } else if (word.equals("no")) {
            end(stage == Stage.ASKING ? "uphone.courier.declined" : "uphone.courier.cancelled");
        } else if (word.equals("over") && stage == Stage.CARRYING) {
            end("uphone.courier.delivered");
        }
    }

    private void place(JsonObject o) {
        x = o.get("x").getAsInt();
        z = o.get("z").getAsInt();
        height = o.has("y") ? o.get("y").getAsInt() : null;
        dim = ListData.clean(o.get("d").getAsString(), 64);
        server = ListData.clean(o.get("s").getAsString(), 128);
        heard = System.currentTimeMillis();
    }

    /** Where one stands is not for whoever has that name on the other line. */
    @Override
    public void lineChanged() {
        end("uphone.courier.cancelled");
    }

    private void end(String why) {
        if (stage == Stage.NONE) return;
        stage = Stage.NONE;
        note = why;
        Banner.notify(this, title(), tr(why));
    }

    /** The other one is in the same world, so their numbers mean something here. */
    private boolean near() {
        String mine = Locations.server(Minecraft.getInstance());
        return dim.equals(Pocket.dimension()) && (Avatar.info(friend) != null || !mine.isEmpty() && mine.equals(server));
    }

    private int above() {
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null || height == null) return 0;
        int up = height - me.getBlockY();
        return Math.abs(up) > MET_UP ? up : 0;
    }

    /** How many of the item the player has with them. */
    private int have() {
        LocalPlayer me = Minecraft.getInstance().player;
        Item found = itemOf(item);
        if (me == null || found == null) return 0;
        int n = 0;
        var inventory = me.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (s.is(found)) n += s.getCount();
        }
        return n;
    }

    /** What the island shows while an errand is on: the metres to the friend, or dots while it is not agreed. Null when none. */
    public String live() {
        if (stage == Stage.NONE) return null;
        return stage == Stage.CARRYING && near() ? tr("uphone.island.metres", Pocket.far(x, z)) : "...";
    }

    @Override
    public void backgroundTick() {
        if (stage == Stage.NONE) return;
        long now = System.currentTimeMillis();
        if (Minecraft.getInstance().player == null) {
            stage = Stage.NONE;
            return;
        }
        if (now - heard > (stage == Stage.CARRYING ? SILENT_MS : ANSWER_MS)) {
            end("uphone.courier.silent");
            return;
        }
        if (stage != Stage.CARRYING || ++ticks % 60 != 0) return;
        say("at");
        if (carrying && near() && Pocket.far(x, z) <= MET && above() == 0) {
            say("over");
            end("uphone.courier.delivered");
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
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null) return;
        if (stage == Stage.NONE) {
            Pocket.wrap(g, tr(note.isEmpty() ? "uphone.courier.hint" : note), w / 2f, Phone.STATUS + 44, w - 32, Ui.SECONDARY, true);
            drawOrder(g, mx, my);
            return;
        }
        Draw.roundRect(g, 12, Phone.STATUS + 44, w - 24, 210, 14, Ui.CELL);
        Avatar.player(g, friend, w / 2f - 24, Phone.STATUS + 58, 48, Ui.CELL);
        Draw.centered(g, Draw.fit(PhoneConfig.nameOf(friend), w - 40), w / 2f, Phone.STATUS + 114, Ui.LABEL);
        Item found = itemOf(item);
        if (found != null) Pocket.item(g, new ItemStack(found), w / 2f - 8, Phone.STATUS + 126, 1);
        String what = nameOf(item, count);
        String where = stage != Stage.CARRYING ? "" : near() ? tr("uphone.places.distance", Pocket.far(x, z))
                : dim.equals(Pocket.dimension()) ? tr("uphone.taxi.elsewhere") : Pocket.dimensionName(dim);
        int up = near() && stage == Stage.CARRYING ? above() : 0;
        if (up != 0) where += " · " + tr(up > 0 ? "uphone.taxi.above" : "uphone.taxi.below", Math.abs(up));
        Draw.centered(g, Draw.fit(what, w - 40), w / 2f, Phone.STATUS + 148, Ui.LABEL);
        Draw.centered(g, Draw.fit(where, w - 40), w / 2f, Phone.STATUS + 160, Ui.SECONDARY);
        String status = stage == Stage.ASKING ? "uphone.courier.ringing" : stage == Stage.OFFERED ? "uphone.courier.asks_you"
                : carrying ? "uphone.courier.go" : "uphone.courier.on_way";
        float below = Pocket.wrap(g, tr(status), w / 2f, Phone.STATUS + 176, w - 40, Ui.LABEL, true);
        if (stage == Stage.CARRYING && carrying) { // what the carrier has with them
            int have = have();
            Draw.centered(g, Draw.fit(tr("uphone.courier.have", have, count), w - 40), w / 2f, below + 2,
                    have >= count ? 0xFF34C759 : 0xFFFF9500);
        }
        // An arrow toward the other one, once the carrying is on.
        if (stage == Stage.CARRYING && near()) {
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(w / 2f, Phone.STATUS + 222);
            pose.rotate((float) Math.toRadians(Math.toDegrees(Math.atan2(-(x + 0.5 - me.getX()), z + 0.5 - me.getZ())) - me.getYRot()));
            pose.scale(1.8f, 1.8f);
            for (int i = 0; i < 6; i++) Draw.rect(g, -1 - i, -9 + i * 1.5f, 2 + 2 * i, 1.5f, 0xFFB8732C);
            Draw.rect(g, -2, 0, 4, 8, 0xFFB8732C);
            pose.popMatrix();
        }
        float y = Phone.STATUS + 268;
        if (stage == Stage.OFFERED || stage == Stage.CARRYING) {
            float half = (w - 30) / 2f;
            Pocket.button(g, mx, my, 12, y, half, 30, tr(stage == Stage.OFFERED ? "uphone.courier.bring" : "uphone.courier.done"),
                    0xFF34C759, 0xFFFFFFFF);
            Pocket.button(g, mx, my, 18 + half, y, half, 30, tr(stage == Stage.OFFERED ? "uphone.courier.no" : "uphone.courier.cancel"),
                    0xFFFF3B30, 0xFFFFFFFF);
        } else {
            Pocket.button(g, mx, my, 12, y, w - 24, 30, tr("uphone.courier.cancel"), 0xFFFF3B30, 0xFFFFFFFF);
        }
    }

    /** The order being made: what, how many, and the friends it can go to. */
    private void drawOrder(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        float cell = (w - 24) / 4f;
        Draw.roundRect(g, 12, SEARCH_Y, w - 24, 20, 8, Ui.CELL);
        search.placeholder = tr("uphone.courier.search");
        search.render(g, 20, SEARCH_Y + 6, w - 56, Ui.LABEL, 0xFFC7C7CC);
        if (!search.value().isEmpty()) Draw.text(g, "x", w - 26, SEARCH_Y + 6, Ui.SECONDARY);
        Draw.roundRect(g, 12, GRID_Y, w - 24, 4 * CELL_H, 12, Ui.CELL);
        List<Item> cells = offer();
        if (cells.isEmpty()) Draw.centered(g, tr("uphone.courier.none"), w / 2f, GRID_Y + 2 * CELL_H - 4, Ui.SECONDARY);
        for (int i = 0; i < cells.size(); i++) {
            float cx = 12 + i % 4 * cell, cy = GRID_Y + i / 4 * CELL_H;
            if (cells.get(i) == picked) Draw.roundRect(g, cx + 2, cy + 1, cell - 4, CELL_H - 2, 8, 0xFFB9DBFF);
            Pocket.item(g, new ItemStack(cells.get(i)), cx + cell / 2 - 8, cy + 4, 1);
        }
        String name = new ItemStack(picked).getHoverName().getString();
        float bw = 30, gap = 3;
        Pocket.button(g, mx, my, 12, COUNT_Y, bw, 24, "−16", Ui.TINT, Ui.LABEL);
        Pocket.button(g, mx, my, 12 + bw + gap, COUNT_Y, bw, 24, "−1", Ui.TINT, Ui.LABEL);
        Draw.centered(g, Draw.fit(want + " × " + name, w - 4 * bw - 8 * gap - 24), w / 2f, COUNT_Y + 8, Ui.LABEL);
        Pocket.button(g, mx, my, w - 12 - 2 * bw - gap, COUNT_Y, bw, 24, "+1", Ui.TINT, Ui.LABEL);
        Pocket.button(g, mx, my, w - 12 - bw, COUNT_Y, bw, 24, "+16", Ui.TINT, Ui.LABEL);
        Draw.roundRect(g, 12, SWITCH_Y, w - 24, SWITCH_H, 9, Ui.CELL);
        Draw.text(g, Draw.fit(tr("uphone.courier.not_courier"), w - 90), 22, SWITCH_Y + 8, Ui.LABEL);
        Ui.toggle(g, w - 58, SWITCH_Y + 2, PhoneConfig.get().courierOff);
        List<String> friends = Pocket.friends();
        if (friends.isEmpty() || !Relay.tables()) {
            Pocket.wrap(g, tr(friends.isEmpty() ? "uphone.taxi.no_friends" : "uphone.settings.offline"), w / 2f, LIST_Y + 20, w - 40,
                    Ui.SECONDARY, true);
            return;
        }
        float bottom = Phone.H - 14;
        int rest = rules.left(System.currentTimeMillis());
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < friends.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            String nick = friends.get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 4, 9, Ui.CELL);
            Avatar.player(g, nick, 18, y + 2, 22, Ui.CELL);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), w - 124), 46, y + 9, Ui.LABEL);
            if (Messenger.online(nick)) {
                if (rest > 0) Pocket.button(g, -1, -1, w - 72, y + 3, 54, 20, tr("uphone.taxi.rest", rest), Ui.SECONDARY, 0xFFFFFFFF);
                else Pocket.button(g, mx, my, w - 72, y + 3, 54, 20, tr("uphone.courier.order"), Ui.BLUE, 0xFFFFFFFF);
            } else {
                Draw.right(g, tr("uphone.taxi.offline"), w - 20, y + 9, Ui.SECONDARY);
            }
        }
        g.disableScissor();
        scrollMax = Math.max(0, friends.size() * ROW - (bottom - LIST_Y));
        scroll = Math.max(0, Math.min(scroll, scrollMax));
    }

    // ---- the search over all items ----

    private static String plain(String s) {
        return s.toLowerCase(Phone.locale()).replace('ё', 'е');
    }

    private static String idOf(Item i) {
        return BuiltInRegistries.ITEM.getKey(i).getPath();
    }

    /** The cells on offer: the usual few, or the first matches among all items of the game. */
    private List<Item> offer() {
        String q = plain(search.value().strip());
        if (q.equals(shownFor)) return shown;
        shownFor = q;
        if (q.isEmpty()) {
            shown = List.of(Choices.LIST);
            return shown;
        }
        if (index == null) {
            Collator collator = Collator.getInstance(Phone.locale());
            List<Item> all = new ArrayList<>();
            for (Item i : BuiltInRegistries.ITEM) {
                if (i != Items.AIR && BuiltInRegistries.ITEM.getKey(i).getNamespace().equals("minecraft")) all.add(i);
            }
            all.sort(Comparator.comparing((Item i) -> new ItemStack(i).getHoverName().getString(), collator));
            index = all;
        }
        List<Item> out = new ArrayList<>();
        for (Item i : index) {
            if (plain(new ItemStack(i).getHoverName().getString()).contains(q) || idOf(i).contains(q)) out.add(i);
        }
        out.sort(Comparator.comparing((Item i) -> !plain(new ItemStack(i).getHoverName().getString()).startsWith(q)));
        shown = out.size() > CELLS ? List.copyOf(out.subList(0, CELLS)) : out;
        return shown;
    }

    @Override
    public void unfocus() {
        search.focus(false);
    }

    @Override
    public boolean typing() {
        return search.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!search.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            unfocus();
            return true;
        }
        return search.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return search.focused() && search.chr(event);
    }

    @Override
    public boolean click(double mx, double my) {
        return Pocket.tap(mx, my, this::touch);
    }

    private boolean touch(double mx, double my) {
        int w = Phone.W;
        if (stage == Stage.NONE) {
            if (my >= SEARCH_Y && my < SEARCH_Y + 20 && mx >= 12 && mx < w - 12) {
                if (!search.value().isEmpty() && mx >= w - 36) search.set("");
                else search.focus(true);
            } else if (my >= GRID_Y && my < GRID_Y + 4 * CELL_H) {
                search.focus(false);
                int i = (int) ((my - GRID_Y) / CELL_H) * 4 + (int) ((mx - 12) / ((w - 24) / 4f));
                List<Item> cells = offer();
                if (mx < 12 || mx >= w - 12 || i < 0 || i >= cells.size()) return false;
                picked = cells.get(i);
            } else if (my >= COUNT_Y && my < COUNT_Y + 24) {
                float bw = 30, gap = 3;
                int by = mx >= 12 && mx < 12 + bw ? -16 : mx >= 12 + bw + gap && mx < 12 + 2 * bw + gap ? -1
                        : mx >= w - 12 - 2 * bw - gap && mx < w - 12 - bw - gap ? 1 : mx >= w - 12 - bw && mx < w - 12 ? 16 : 0;
                if (by == 0) return false;
                want = Math.max(1, Math.min(MOST, want + by));
            } else if (my >= SWITCH_Y && my < SWITCH_Y + SWITCH_H) {
                PhoneConfig cfg = PhoneConfig.get();
                cfg.courierOff = !cfg.courierOff;
                cfg.save();
            } else {
                if (my < LIST_Y || my >= Phone.H - 14 || !Relay.tables()) return false;
                List<String> friends = Pocket.friends();
                int i = (int) ((my - LIST_Y + scroll) / ROW);
                if (i < 0 || i >= friends.size() || mx < w - 72 || !Messenger.online(friends.get(i))) return false;
                if (!rules.call(System.currentTimeMillis())) return false;
                friend = friends.get(i);
                item = idOf(picked);
                count = want;
                if (!say("order")) return false;
                stage = Stage.ASKING;
                carrying = false;
                note = "";
                dim = Pocket.dimension();
                x = z = 0;
                height = null;
                server = "";
                heard = System.currentTimeMillis();
            }
        } else {
            float y = Phone.STATUS + 268;
            if (my < y || my >= y + 30) return false;
            boolean left = mx < w / 2.0;
            if (stage == Stage.OFFERED && left) {
                if (!say("yes")) return false;
                stage = Stage.CARRYING;
                heard = System.currentTimeMillis();
            } else if (stage == Stage.CARRYING && left) {
                say("over");
                end("uphone.courier.delivered");
            } else {
                say("no");
                stage = Stage.NONE;
                note = "";
            }
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 22));
        return true;
    }
}
