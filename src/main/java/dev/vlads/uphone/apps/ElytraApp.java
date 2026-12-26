package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.ui.Waypoint;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Will the rockets and the wings last to a place. How far one rocket carries is learned from the player's own flights;
 * until there is enough of them it is a careful guess. It can also help in flight, see {@link FlightAssist}.
 */
public class ElytraApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("elytra.json");
    private static final Gson GSON = new Gson();
    private static final Pattern NUMBERS = Pattern.compile("(-?\\d{1,8})[^-\\d]+(?:-?\\d{1,4}[^-\\d]+)??(-?\\d{1,8})\\s*$");
    /** Blocks a rocket of flight 1, 2 and 3 carries, before the player's own flights say otherwise. */
    private static final int[] GUESS = {150, 200, 270};
    /** Blocks a second on the way, rockets and glides together. */
    private static final double SPEED = 28;
    private static final float CARD_Y = Phone.STATUS + 40, ASSIST_Y = CARD_Y + 58, FIELD_Y = ASSIST_Y + 58,
            ANSWER_Y = FIELD_Y + 30, LIST_Y = ANSWER_Y + 70, ROW = 26;
    /** The flight ways as their buttons stand. */
    private static final int[] MODES = {FlightRules.ECONOMY, FlightRules.MEDIUM, FlightRules.FAST};

    /** Per flight 1 to 3: blocks flown on such rockets alone, and how many were fired. */
    private static final class Saved {
        double[] blocks = new double[3];
        int[] used = new int[3];
        boolean assist;
        int mode = FlightRules.MEDIUM;
    }

    private record Target(String name, int x, int z) {
    }

    private Saved saved;
    /** In the air now; and whether rockets left the inventory in some other way than firing, which spoils the flight. */
    private boolean flying, spoiled;
    private double lastX, lastZ, flown;
    private final int[] held = new int[3], fired = new int[3];

    private final TextField field = new TextField(24);
    private Target target;
    private float scroll, scrollMax;

    public ElytraApp() {
        super("elytra");
    }

    private Saved saved() {
        if (saved == null) {
            try {
                if (Files.exists(FILE)) saved = GSON.fromJson(Files.readString(FILE), Saved.class);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (saved == null || saved.blocks == null || saved.blocks.length != 3 || saved.used == null || saved.used.length != 3) {
                saved = new Saved();
            }
        }
        return saved;
    }

    /** Rockets in the inventory by flight duration, 1 to 3. */
    private static int[] rockets(LocalPlayer player) {
        int[] out = new int[3];
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            if (!s.is(Items.FIREWORK_ROCKET)) continue;
            var fireworks = s.get(DataComponents.FIREWORKS);
            int flight = fireworks == null ? 1 : Math.max(1, Math.min(3, fireworks.flightDuration()));
            out[flight - 1] += s.getCount();
        }
        return out;
    }

    /** Watches flights: how far, on how many rockets of which kind. */
    @Override
    public void backgroundTick() {
        FlightAssist.tick(saved().assist, saved().mode);
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            flying = false;
            return;
        }
        if (player.isFallFlying() && !player.getAbilities().instabuild) {
            int[] now = rockets(player);
            if (!flying) {
                flown = 0;
                spoiled = false;
                fired[0] = fired[1] = fired[2] = 0;
            } else {
                double step = Math.hypot(player.getX() - lastX, player.getZ() - lastZ);
                if (step < 10) flown += step; // more is a teleport
                for (int i = 0; i < 3; i++) {
                    int gone = held[i] - now[i];
                    if (gone <= 0) continue;
                    // Firing takes one at a time with no window open; else they were moved or thrown away.
                    if (gone > 1 || Minecraft.getInstance().gui.screen() != null) spoiled = true;
                    fired[i] += gone;
                }
            }
            if (saved().assist) spoiled = true;
            flying = true;
            lastX = player.getX();
            lastZ = player.getZ();
            System.arraycopy(now, 0, held, 0, 3);
        } else if (flying) {
            flying = false;
            learn();
        }
    }

    /** A flight on one kind of rocket says what that kind is worth; a short hop or a mix says nothing. */
    private void learn() {
        int kinds = 0, kind = 0;
        for (int i = 0; i < 3; i++) {
            if (fired[i] > 0) {
                kinds++;
                kind = i;
            }
        }
        if (spoiled || kinds != 1 || flown < 200) return;
        Saved s = saved();
        s.blocks[kind] += flown;
        s.used[kind] += fired[kind];
        save();
    }

    private void save() {
        try {
            UPhone.write(FILE, GSON.toJson(saved()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    private int perRocket(int kind) {
        Saved s = saved();
        if (s.used[kind] < 5) return GUESS[kind];
        return (int) Math.max(30, Math.min(2000, s.blocks[kind] / s.used[kind]));
    }

    /** Seconds of flight left in the wings worn or carried; -1 with none. */
    private static long wings(LocalPlayer player) {
        ItemStack wings = player.getItemBySlot(EquipmentSlot.CHEST);
        var inventory = player.getInventory();
        for (int i = 0; !wings.is(Items.ELYTRA) && i < inventory.getContainerSize(); i++) wings = inventory.getItem(i);
        if (!wings.is(Items.ELYTRA)) return -1;
        var unbreaking = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING);
        // A second of flight costs a point, Unbreaking lets so many more pass.
        return Math.max(0, wings.getMaxDamage() - wings.getDamageValue() - 1L) * (wings.getEnchantments().getLevel(unbreaking) + 1);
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
        target = null;
        field.set("");
    }

    private static List<Target> targets() {
        List<Target> out = new ArrayList<>();
        for (PlacesApp.Pin p : ((PlacesApp) Apps.PLACES).pins()) out.add(new Target(p.name(), p.x(), p.z()));
        return out;
    }

    private static String time(long seconds) {
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        long wings = wings(player);
        int[] rockets = rockets(player);
        Draw.roundRect(g, 12, CARD_Y, w - 24, 50, 11, Ui.CELL);
        Pocket.item(g, new ItemStack(Items.ELYTRA), 18, CARD_Y + 6, 1);
        Draw.text(g, Draw.fit(wings < 0 ? tr("uphone.elytra.none") : tr("uphone.elytra.wings", time(wings)), w - 62), 40, CARD_Y + 10, Ui.LABEL);
        Pocket.item(g, new ItemStack(Items.FIREWORK_ROCKET), 18, CARD_Y + 28, 1);
        Draw.text(g, Draw.fit(tr("uphone.elytra.rockets", rockets[0], rockets[1], rockets[2]), w - 62), 40, CARD_Y + 32, Ui.LABEL);

        Saved s = saved();
        Draw.roundRect(g, 12, ASSIST_Y, w - 24, 52, 11, Ui.CELL);
        Draw.text(g, Draw.fit(tr("uphone.elytra.assist"), w - 90), 20, ASSIST_Y + 9, Ui.LABEL);
        Ui.toggle(g, w - 58, ASSIST_Y + 3, s.assist);
        float each3 = (w - 40) / 3f;
        for (int i = 0; i < MODES.length; i++) {
            boolean chosen = s.mode == MODES[i];
            Draw.roundRect(g, 20 + i * each3 + 1, ASSIST_Y + 29, each3 - 2, 18, 9, chosen ? (s.assist ? Ui.BLUE : Ui.SECONDARY) : Ui.TINT);
            Draw.centered(g, Draw.fit(tr("uphone.elytra.mode." + MODES[i]), each3 - 6), 20 + (i + 0.5f) * each3, ASSIST_Y + 34,
                    chosen ? 0xFFFFFFFF : Ui.LABEL);
        }

        field.placeholder = tr("uphone.elytra.type");
        Draw.roundRect(g, 12, FIELD_Y, w - 24, 24, 9, Ui.CELL);
        field.render(g, 22, FIELD_Y + 8, w - 44, Ui.LABEL, 0xFFB0B0B5);
        Target to = chosen();

        if (to != null) {
            long far = Pocket.far(to.x, to.z), seconds = Math.round(far / SPEED);
            double range = 0;
            int main = 0, count = rockets[0] + rockets[1] + rockets[2];
            for (int i = 0; i < 3; i++) {
                range += (double) rockets[i] * perRocket(i);
                if (rockets[i] > rockets[main]) main = i;
            }
            double each = count == 0 ? GUESS[2] : range / count;
            long need = (long) Math.ceil(far / each);
            boolean enough = range >= far && wings >= seconds;
            Draw.roundRect(g, 12, ANSWER_Y, w - 24, 62, 11, Ui.CELL);
            boolean leads = Waypoint.leadsTo(dimension(), to.x, to.z);
            String pill = tr(leads ? "uphone.elytra.arrow_off" : "uphone.elytra.arrow");
            float pw = Draw.font().width(pill) + 10;
            Draw.roundRect(g, w - 18 - pw, ANSWER_Y + 4, pw, 13, 6, leads ? 0xFFFF3B30 : Ui.BLUE);
            Draw.text(g, pill, w - 13 - pw, ANSWER_Y + 7, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(to.name + " · " + far + " m " + Pocket.arrow(to.x, to.z), w - 46 - pw), 20, ANSWER_Y + 7, Ui.LABEL);
            Draw.text(g, Draw.fit(tr("uphone.elytra.need", need, main + 1), w - 40), 20, ANSWER_Y + 20, Ui.SECONDARY);
            Draw.text(g, Draw.fit(tr("uphone.elytra.time", time(seconds)), w - 40), 20, ANSWER_Y + 32, Ui.SECONDARY);
            String verdict = enough ? tr("uphone.elytra.yes") : wings < 0 ? tr("uphone.elytra.none")
                    : range < far ? tr("uphone.elytra.more", (long) Math.ceil((far - range) / each)) : tr("uphone.elytra.wear");
            Draw.text(g, Draw.fit(verdict, w - 40), 20, ANSWER_Y + 46, enough ? 0xFF248A3D : 0xFFFF3B30);
        } else {
            var shown = PhoneConfig.get().waypoint;
            if (shown == null) Pocket.wrap(g, tr("uphone.elytra.pick"), w / 2f, ANSWER_Y + 20, w - 40, Ui.SECONDARY, true);
            else { // an arrow left from before, or set elsewhere: it can be taken away here without flying there
                Draw.roundRect(g, 12, ANSWER_Y, w - 24, 62, 11, Ui.CELL);
                Draw.centered(g, Draw.fit(shown.name + " · " + shown.x + " " + shown.z, w - 40), w / 2f, ANSWER_Y + 14, Ui.LABEL);
                Draw.roundRect(g, 24, ANSWER_Y + 32, w - 48, 20, 8, 0xFFFF3B30);
                Draw.centered(g, tr("uphone.elytra.arrow_off"), w / 2f, ANSWER_Y + 38, 0xFFFFFFFF);
            }
        }

        List<Target> list = targets();
        float bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Target t = list.get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 3, 9, Ui.CELL);
            Draw.text(g, Draw.fit(t.name, w - 90), 20, y + 8, t.equals(target) ? Ui.BLUE : Ui.LABEL);
            Draw.right(g, Pocket.far(t.x, t.z) + " m", w - 20, y + 8, Ui.SECONDARY);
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
        field.focus(Draw.inside(mx, my, 12, FIELD_Y, Phone.W - 24, 24));
        if (field.focused()) return true;
        if (Draw.inside(mx, my, 12, ASSIST_Y, Phone.W - 24, 27)) {
            saved().assist = !saved().assist;
            save();
            phone.click();
            return true;
        }
        if (Draw.inside(mx, my, 20, ASSIST_Y + 29, Phone.W - 40, 18)) {
            saved().mode = MODES[Math.max(0, Math.min(2, (int) ((mx - 20) / ((Phone.W - 40) / 3f))))];
            save();
            phone.click();
            return true;
        }
        Target to = chosen();
        if (to == null && PhoneConfig.get().waypoint != null && Draw.inside(mx, my, 24, ANSWER_Y + 32, Phone.W - 48, 20)) {
            Waypoint.clear();
            phone.click();
            return true;
        }
        if (Draw.inside(mx, my, 12, ANSWER_Y, Phone.W - 24, 22)) {
            if (to == null) return false;
            if (Waypoint.leadsTo(dimension(), to.x, to.z)) Waypoint.clear();
            else lead(to);
            phone.click();
            return true;
        }
        if (my < LIST_Y || my >= Phone.H - 14) return false;
        List<Target> list = targets();
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        if (i < 0 || i >= list.size()) return false;
        target = list.get(i);
        field.set("");
        lead(target); // picked to fly to: the arrow leads there at once
        phone.click();
        return true;
    }

    /** The typed coordinates, or the place picked in the list; null when neither. */
    private Target chosen() {
        Matcher m = NUMBERS.matcher(field.value());
        return m.find() ? new Target(field.value().strip(), Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))) : target;
    }

    private static String dimension() {
        var level = Minecraft.getInstance().level;
        return level == null ? "" : level.dimension().identifier().getPath();
    }

    private static void lead(Target to) {
        Waypoint.set(Waypoint.target(to.name, dimension(), to.x, 0, to.z, false));
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        scroll = Math.max(0, Math.min(scrollMax, scroll - (float) amount * 22));
        return true;
    }

    @Override
    public void unfocus() {
        field.focus(false);
    }

    @Override
    public void hidden() {
        unfocus();
    }

    @Override
    public boolean typing() {
        return field.focused();
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!field.focused()) return false;
        if (event.key() == InputConstants.KEY_RETURN) field.focus(false);
        else field.key(event);
        return true;
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return field.chr(event);
    }
}
