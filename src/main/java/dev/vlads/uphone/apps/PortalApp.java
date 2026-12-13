package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Coordinates between the overworld and the Nether, and the portals the player has walked through, each with the one it
 * came out of. A pair is noted by itself on the way through. Kept on this computer.
 */
public class PortalApp extends App {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("portals.json");
    private static final Gson GSON = new Gson();
    private static final Pattern NUMBERS = Pattern.compile("(-?\\d{1,8})[^-\\d]+(?:-?\\d{1,4}[^-\\d]+)??(-?\\d{1,8})\\s*$");
    private static final float FIELD_Y = Phone.STATUS + 100, LIST_Y = Phone.STATUS + 168, ROW = 34;
    private static final int KEEP = 100;

    /** A portal in the overworld and the one in the Nether it leads to. */
    static final class Pair {
        String world = "";
        int ox, oy, oz, nx, ny, nz;
    }

    private static List<Pair> pairs;
    private String lastWorld = "", lastDim = "";
    /** Where the player stood in a portal a tick ago; the portal just left, where that led, and the ticks since. */
    private BlockPos inPortal, left, arrived;
    private String leftDim = "";
    private int arriving;

    private final TextField field = new TextField(24);
    private float scroll, scrollMax;

    public PortalApp() {
        super("portal");
    }

    @Override
    public void backgroundTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) {
            inPortal = left = null;
            lastDim = "";
            return;
        }
        String world = Deaths.world(), dim = mc.level.dimension().identifier().getPath();
        BlockPos at = mc.player.blockPosition();
        if (!world.equals(lastWorld)) {
            inPortal = left = null;
        } else if (!dim.equals(lastDim)) {
            left = inPortal != null && other(lastDim, dim) ? inPortal : null;
            leftDim = lastDim;
            arriving = 0;
        } else if (left != null && ++arriving >= 20 && arriving % 10 == 0) {
            // A portal sets the player down in its other end; a command that took them out of one does not. On a slow
            // server the terrain comes late, so the spot is looked at again for some seconds.
            if (arriving == 20) arrived = at;
            boolean found = false;
            for (BlockPos p : BlockPos.withinBoxByManhattanDistance(arrived, 4, 2, 4)) { // nearest first
                if (!mc.level.getBlockState(p).is(Blocks.NETHER_PORTAL)) continue;
                record(world, leftDim, left, p.immutable());
                found = true;
                break;
            }
            if (found || arriving >= 200) left = null;
        }
        lastWorld = world;
        lastDim = dim;
        inPortal = mc.level.getBlockState(at).is(Blocks.NETHER_PORTAL) ? at : null;
    }

    private static boolean other(String a, String b) {
        return a.equals("overworld") && b.equals("the_nether") || a.equals("the_nether") && b.equals("overworld");
    }

    private static void record(String world, String fromDim, BlockPos from, BlockPos to) {
        BlockPos over = fromDim.equals("overworld") ? from : to, nether = fromDim.equals("overworld") ? to : from;
        Pair p = new Pair();
        p.world = world;
        p.ox = over.getX();
        p.oy = over.getY();
        p.oz = over.getZ();
        p.nx = nether.getX();
        p.ny = nether.getY();
        p.nz = nether.getZ();
        // The same two portals again, entered from another of their blocks.
        pairs().removeIf(o -> o.world.equals(world) && Math.abs(o.ox - p.ox) + Math.abs(o.oz - p.oz) <= 6
                && Math.abs(o.nx - p.nx) + Math.abs(o.nz - p.nz) <= 6);
        pairs().addFirst(p);
        while (pairs().size() > KEEP) pairs().removeLast();
        save();
    }

    private static List<Pair> pairs() {
        if (pairs == null) {
            try {
                if (Files.exists(FILE)) pairs = GSON.fromJson(Files.readString(FILE), new TypeToken<ArrayList<Pair>>() {
                }.getType());
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (pairs == null) pairs = new ArrayList<>();
            pairs.removeIf(p -> p == null || p.world == null);
        }
        return pairs;
    }

    private static void save() {
        try {
            UPhone.write(FILE, GSON.toJson(pairs()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    private static List<Pair> here() {
        String world = Deaths.world();
        return pairs().stream().filter(p -> p.world.equals(world)).toList();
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
        field.set("");
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        Pocket.page(g, mx, my, this::draw);
    }

    private void draw(GuiGraphicsExtractor g, double mx, double my) {
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        boolean nether = Pocket.dimension().equals("the_nether");
        int x = player.getBlockX(), z = player.getBlockZ();
        Draw.roundRect(g, 12, Phone.STATUS + 40, w - 24, 52, 11, Ui.CELL);
        Draw.text(g, tr("uphone.portal.you", x, z), 22, Phone.STATUS + 50, Ui.SECONDARY);
        String there = nether ? tr("uphone.portal.over", x * 8, z * 8)
                : tr("uphone.portal.nether", Math.floorDiv(x, 8), Math.floorDiv(z, 8));
        Draw.text(g, Draw.fit(there, w - 44), 22, Phone.STATUS + 68, 1.2f, Ui.BLUE);

        field.placeholder = tr("uphone.portal.type");
        Draw.roundRect(g, 12, FIELD_Y, w - 24, 24, 9, Ui.CELL);
        field.render(g, 22, FIELD_Y + 8, w - 44, Ui.LABEL, 0xFFB0B0B5);
        Matcher m = NUMBERS.matcher(field.value());
        if (m.find()) {
            long a = Long.parseLong(m.group(1)), b = Long.parseLong(m.group(2));
            Draw.text(g, Draw.fit(tr("uphone.portal.nether", Math.floorDiv(a, 8), Math.floorDiv(b, 8)), w - 32), 16, FIELD_Y + 30, Ui.LABEL);
            Draw.text(g, Draw.fit(tr("uphone.portal.over", a * 8, b * 8), w - 32), 16, FIELD_Y + 42, Ui.LABEL);
        }

        Draw.text(g, tr("uphone.portal.mine"), 16, LIST_Y - 12, Ui.SECONDARY);
        List<Pair> list = here();
        if (list.isEmpty()) Pocket.wrap(g, tr("uphone.portal.empty"), w / 2f, LIST_Y + 24, w - 40, Ui.SECONDARY, true);
        float bottom = Phone.H - 14;
        Draw.clip(g, 0, (int) LIST_Y, w, (int) bottom);
        for (int i = 0; i < list.size(); i++) {
            float y = LIST_Y + i * ROW - scroll;
            if (y < LIST_Y - ROW || y > bottom) continue;
            Pair p = list.get(i);
            Draw.roundRect(g, 12, y, w - 24, ROW - 3, 9, Ui.CELL);
            Draw.text(g, Draw.fit(tr("uphone.portal.row_over", p.ox, p.oy, p.oz), w - 80), 20, y + 6, Ui.LABEL);
            Draw.text(g, Draw.fit(tr("uphone.portal.row_nether", p.nx, p.ny, p.nz), w - 80), 20, y + 18, 0xFFC0392B);
            // The arrow goes to the end that is in the world the player stands in.
            if (nether || Pocket.dimension().equals("overworld")) {
                int tx = nether ? p.nx : p.ox, tz = nether ? p.nz : p.oz;
                Draw.right(g, Pocket.far(tx, tz) + " m " + Pocket.arrow(tx, tz), w - 18, y + 18, Ui.BLUE);
            }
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
        field.focus(Draw.inside(mx, my, 12, FIELD_Y, Phone.W - 24, 24));
        if (field.focused()) return true;
        if (my < LIST_Y || my >= Phone.H - 14) return false;
        List<Pair> list = here();
        int i = (int) ((my - LIST_Y + scroll) / ROW);
        float y = LIST_Y + i * ROW - scroll;
        if (i < 0 || i >= list.size() || mx < Phone.W - 30 || my >= y + 16) return false;
        pairs().remove(list.get(i));
        save();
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
