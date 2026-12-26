package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.ui.Waypoint;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.joml.Matrix3x2fStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Saved places (a base, a portal, a village): the distance to each and an arrow that points to it. A tap opens a
 * place to rename or delete it. With Xaero's Minimap installed its waypoints are listed here too, and new places
 * are saved as waypoints, so both maps show them. The last places of death ({@link Deaths}) head the list.
 * On the open Duo the list stands on the left, and on the right the
 * chosen place or, with none chosen, where the places lie around the player.
 */
public class PlacesApp extends App {
    private static final class Place {
        String name;
        int x, y, z;
        String dim;
        /** Server address; null for places saved before this was recorded: shown everywhere. */
        String server;
        /** Also made a Xaero waypoint: kept as a spare copy, shown only when Xaero is not there. */
        boolean moved;
    }

    /** A row of the list: one of the phone's own places, a Xaero waypoint, or a place of death. */
    private record Row(String name, int x, int y, int z, boolean yKnown, String dim, Place own, Xaero.Mark mark,
                       PhoneConfig.Death death) {
    }

    record Pin(String name, int x, int z, boolean death) {
    }

    private static final int DEATH_INK = 0xFFD70015;

    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone-places.json");
    private static final float TOP = 112, ROW = 40;

    private final TextField name = new TextField(40);
    private List<Place> places;
    /** The place on its own page, or null for the list. */
    private Row open;
    private long askedAt;
    /** What the name field held when the page opened: only a change by the player renames. */
    private String before = "";
    private float scroll;

    public PlacesApp() {
        super("places");
    }

    @Override
    public int background() {
        return Ui.GROUP_BG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        close(false);
    }

    @Override
    public void hidden() {
        close(false);
    }

    @Override
    public void unfocus() {
        name.focus(false);
    }

    @Override
    public void backgroundTick() {
        Deaths.tick();
    }

    @Override
    public boolean typing() {
        return name.focused();
    }

    @Override
    public boolean back() {
        if (open == null) return false;
        close(true);
        return true;
    }

    private List<Place> places() {
        if (places == null) {
            places = new ArrayList<>();
            try {
                if (Files.exists(FILE)) {
                    List<Place> read = new Gson().fromJson(Files.readString(FILE), new TypeToken<List<Place>>() {
                    }.getType());
                    if (read != null) places.addAll(read);
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
        }
        return places;
    }

    private void save() {
        try {
            UPhone.write(FILE, new Gson().toJson(places()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }

    private static String server() {
        return Locations.server(Minecraft.getInstance());
    }

    private static String dimension() {
        var mc = Minecraft.getInstance();
        return mc.level == null ? "" : mc.level.dimension().identifier().getPath();
    }

    private List<Row> rows() {
        String server = server();
        boolean xaero = Xaero.ready();
        List<Row> out = new ArrayList<>();
        for (PhoneConfig.Death d : Deaths.here()) {
            out.add(new Row(tr("uphone.death.at", Deaths.when(d.at)), d.x, d.y, d.z, true, d.dim, null, null, d));
        }
        if (xaero) {
            String dim = Xaero.dimension(dimension());
            for (Xaero.Mark m : Xaero.marks()) out.add(new Row(m.name(), m.x(), m.y(), m.z(), m.yKnown(), dim, null, m, null));
        }
        for (Place p : places()) {
            if (xaero && p.moved || p.server != null && !p.server.equals(server)) continue;
            out.add(new Row(p.name, p.x, p.y, p.z, true, p.dim, p, null, null));
        }
        return out;
    }

    /** The places a chat can be sent or the arrow can lead to. */
    List<Waypoint.Target> targets() {
        return rows().stream().map(PlacesApp::target).toList();
    }

    private static Waypoint.Target target(Row r) {
        return Waypoint.target(r.name, r.dim, r.x, r.y, r.z, r.yKnown);
    }

    /** The places of the world the player is in, for the map. */
    List<Pin> pins() {
        return rows().stream().filter(r -> r.dim.equals(dimension()) && (r.mark == null || !r.mark.hidden()))
                .map(r -> new Pin(r.name, r.x, r.z, r.death != null)).toList();
    }

    /** Saves a place in the player's dimension, from this list or from the map, and returns the name given to it. */
    String add(int x, int y, int z) {
        String called = tr("uphone.places.name", rows().stream().filter(r -> r.death == null).count() + 1);
        // The minimap may be looking at another dimension: a waypoint added then would land there.
        if (Xaero.ready() && Xaero.dimension(dimension()).equals(dimension()) && Xaero.add(called, x, y, z)) return called;
        Place p = new Place();
        p.name = called;
        p.x = x;
        p.y = y;
        p.z = z;
        p.dim = dimension();
        p.server = server();
        places().add(p);
        save();
        return called;
    }

    /** The phone's own places that Xaero does not have yet and can take: same server, same dimension. */
    private List<Place> movable() {
        String server = server();
        // Every world of one's own has the same empty server name: their places cannot be told apart, so stay put.
        if (server.isEmpty() || !Xaero.ready()) return List.of();
        String dim = Xaero.dimension(dimension());
        return places().stream().filter(p -> !p.moved && server.equals(p.server) && p.dim.equals(dim)).toList();
    }

    private void show(Row r) {
        open = r;
        name.set(r.name);
        before = name.value(); // may be a cut copy of a longer waypoint name
        askedAt = 0;
    }

    /** Leaves the page of a place, taking the typed name when {@code keep}. */
    private void close(boolean keep) {
        unfocus();
        if (open != null && open.death == null && keep) {
            String typed = name.value().strip();
            if (!typed.isEmpty() && !name.value().equals(before)) {
                if (open.mark != null) {
                    Xaero.rename(open.mark, typed);
                } else {
                    open.own.name = typed;
                    save();
                }
            }
        }
        open = null;
    }

    private void delete() {
        if (open.death != null) {
            Deaths.remove(open.death);
        } else if (open.mark != null) {
            // The spare copy kept for the day Xaero is gone goes with it.
            if (Xaero.remove(open.mark)) {
                String server = server();
                places().removeIf(p -> p.moved && p.x == open.x && p.y == open.y && p.z == open.z
                        && p.dim.equals(open.dim) && server.equals(p.server));
            }
        } else {
            places().remove(open.own);
        }
        save();
        close(false);
    }

    private static String distance(Row r) {
        var player = Minecraft.getInstance().player;
        double y = r.yKnown ? r.y : player.getY();
        return tr("uphone.places.distance", Math.round(Math.sqrt(player.distanceToSqr(r.x + 0.5, y, r.z + 0.5))));
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (Ui.broad()) {
            int half = Phone.W / 2;
            Ui.column(g, 0, half, () -> renderList(g, mx, my));
            Ui.column(g, half, half, () -> {
                if (open != null) renderPlace(g, false);
                else around(g);
            });
            Draw.rect(g, half - 0.5f, Phone.STATUS, 0.5f, Phone.H - Phone.STATUS, Ui.SEPARATOR);
        } else if (open != null) {
            renderPlace(g, true);
        } else {
            renderList(g, mx, my);
        }
    }

    /** The places of this dimension around the player, north up; the farthest is at the rim. */
    private void around(GuiGraphicsExtractor g) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        List<Pin> here = pins();
        float cx = Phone.W / 2f, cy = 230, radius = 112;
        Draw.circle(g, cx, cy, radius + 22, Ui.CELL);
        Draw.circle(g, cx, cy, radius / 2 + 0.5f, Ui.SEPARATOR);
        Draw.circle(g, cx, cy, radius / 2 - 0.5f, Ui.CELL);
        Draw.centered(g, tr("uphone.compass.n"), cx, cy - radius - 17, Ui.SECONDARY);
        double far = 16;
        for (Pin r : here) far = Math.max(far, Math.hypot(r.x + 0.5 - player.getX(), r.z + 0.5 - player.getZ()));
        for (Pin r : here) {
            float x = cx + (float) ((r.x + 0.5 - player.getX()) / far) * radius;
            float y = cy + (float) ((r.z + 0.5 - player.getZ()) / far) * radius;
            if (r.death) deathMark(g, x, y);
            else Draw.circle(g, x, y, 4, Ui.BLUE);
            Draw.centered(g, Draw.fit(r.name, 70), x, y + 6, Ui.LABEL);
        }
        Draw.circle(g, cx, cy, 4, 0xFFFF3B30); // the player
    }

    /** A dark dot with a cross: where the player died, on this screen and on the map. */
    static void deathMark(GuiGraphicsExtractor g, float x, float y) {
        Draw.circle(g, x, y, 6, 0xFF1C1C1E);
        Draw.rect(g, x - 1, y - 4, 2, 8, 0xFFFFFFFF);
        Draw.rect(g, x - 3, y - 2, 6, 2, 0xFFFFFFFF);
    }

    private void renderList(GuiGraphicsExtractor g, double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        int w = Phone.W;
        Ui.largeTitle(g, title(), Ui.LABEL);
        boolean hover = Draw.inside(mx, my, 12, 70, w - 24, 28);
        Draw.roundRect(g, 12, 70, w - 24, 28, 11, hover ? Draw.mix(Ui.BLUE, 0xFF000000, 0.15f) : Ui.BLUE);
        Draw.centered(g, tr("uphone.places.here"), w / 2f, 80, 0xFFFFFFFF);
        List<Row> list = rows();
        if (list.isEmpty()) {
            Draw.centered(g, tr("uphone.places.empty"), w / 2f, 180, Ui.SECONDARY);
            return;
        }
        int bottom = bottom();
        Draw.clip(g, 0, (int) TOP - 8, w, bottom);
        Draw.roundRect(g, 12, TOP - scroll, w - 24, list.size() * ROW, Ui.RADIUS, Ui.CELL);
        Matrix3x2fStack pose = g.pose();
        for (int i = 0; i < list.size(); i++) {
            Row r = list.get(i);
            float y = TOP + i * ROW - scroll;
            if (y < TOP - ROW || y > bottom) continue;
            boolean here = r.dim.equals(dimension());
            if (r.equals(open)) Draw.roundRect(g, 12, y, w - 24, ROW, 11, 0xFFD7E9FF); // shown on the right
            else if (Draw.inside(mx, my, 12, y, w - 24, ROW) && my < bottom) Draw.roundRect(g, 12, y, w - 24, ROW, 11, Ui.TINT);
            Draw.text(g, Draw.fit(r.name, w - 100), 24, y + 8, r.death != null ? DEATH_INK : Ui.LABEL);
            String sub = here && mc.player != null ? distance(r) : r.dim.replace('_', ' ');
            if (r.mark != null) sub += " · Xaero";
            Draw.text(g, Draw.fit(sub, w - 90), 24, y + 22, Ui.SECONDARY);
            if (here && mc.player != null) {
                // The arrow turns with the player: straight up means straight ahead.
                double dx = r.x + 0.5 - mc.player.getX(), dz = r.z + 0.5 - mc.player.getZ();
                float target = (float) Math.toDegrees(Math.atan2(-dx, dz));
                float rel = target - mc.player.getYRot();
                pose.pushMatrix();
                pose.translate(w - 50, y + ROW / 2f);
                pose.rotate((float) Math.toRadians(rel));
                Draw.rect(g, -1, -4, 2, 12, Ui.BLUE);
                pose.translate(0, -5);
                pose.rotate((float) Math.toRadians(40));
                Draw.rect(g, -1, 0, 2, 6, Ui.BLUE);
                pose.rotate((float) Math.toRadians(-80));
                Draw.rect(g, -1, 0, 2, 6, Ui.BLUE);
                pose.popMatrix();
            }
            Ui.chevron(g, w - 26, y + ROW / 2f - 4);
            if (i > 0) Draw.rect(g, 24, y, w - 36, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
        int waiting = movable().size();
        if (waiting > 0) Draw.centered(g, tr("uphone.places.to_xaero", waiting), w / 2f, bottom + 8, Ui.BLUE);
    }

    /** Where the list ends: higher when there is something to move to Xaero. */
    private int bottom() {
        return movable().isEmpty() ? Phone.H - 14 : Phone.H - 36;
    }

    private void renderPlace(GuiGraphicsExtractor g, boolean back) {
        int w = Phone.W;
        if (back) Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.right(g, tr("uphone.places.done"), w - 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.roundRect(g, 14, 60, w - 28, 24, Ui.RADIUS, Ui.CELL);
        // A place of death keeps its own name: when it happened.
        if (open.death != null) Draw.text(g, Draw.fit(open.name, w - 48), 24, 68, DEATH_INK);
        else name.render(g, 24, 68, w - 48, Ui.LABEL, 0xFF9A9AA0);
        Draw.roundRect(g, 14, 96, w - 28, 44, Ui.RADIUS, Ui.CELL);
        Draw.text(g, "X " + open.x + "   Y " + (open.yKnown ? String.valueOf(open.y) : "~") + "   Z " + open.z, 24, 106, Ui.LABEL);
        boolean here = open.dim.equals(dimension()) && Minecraft.getInstance().player != null;
        Draw.text(g, here ? distance(open) : open.dim.replace('_', ' '), 24, 122, Ui.SECONDARY);
        Draw.roundRect(g, 14, 154, w - 28, 28, Ui.RADIUS, Ui.CELL);
        boolean sure = System.currentTimeMillis() - askedAt < 3000;
        Draw.centered(g, tr(sure ? "uphone.places.delete_sure" : "uphone.places.delete"), w / 2f, 164, 0xFFFF3B30);
        boolean leads = Waypoint.leadsTo(open.dim, open.x, open.z);
        Draw.roundRect(g, 14, 190, w - 28, 28, Ui.RADIUS, leads ? Ui.BLUE : Ui.CELL);
        Draw.centered(g, tr(leads ? "uphone.waypoint.off" : "uphone.waypoint.button"), w / 2f, 200, leads ? 0xFFFFFFFF : Ui.BLUE);
        if (open.mark != null) Draw.centered(g, tr("uphone.places.from_xaero"), w / 2f, 228, Ui.SECONDARY);
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (!Ui.broad()) return open != null ? clickPlace(mx, my) : clickList(mx, my);
        int half = Phone.W / 2;
        boolean[] hit = new boolean[1];
        Ui.column(half, () -> hit[0] = mx < half ? clickList(mx, my) : open != null && clickPlace(mx - half, my));
        return hit[0];
    }

    private boolean clickPlace(double mx, double my) {
        if (my < Phone.STATUS + 24) {
            close(true);
        } else if (my >= 60 && my < 84 && open.death == null) {
            name.focus(true);
        } else if (my >= 154 && my < 182) {
            if (System.currentTimeMillis() - askedAt < 3000) delete();
            else askedAt = System.currentTimeMillis();
        } else if (my >= 190 && my < 218) {
            if (Waypoint.leadsTo(open.dim, open.x, open.z)) Waypoint.clear();
            else Waypoint.set(target(open));
        } else {
            return false;
        }
        phone.click();
        return true;
    }

    private boolean clickList(double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        if (Draw.inside(mx, my, 12, 70, Phone.W - 24, 28) && mc.player != null) {
            add(mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ());
            phone.click();
            return true;
        }
        if (my >= bottom()) {
            List<Place> waiting = movable();
            if (waiting.isEmpty()) return false;
            for (Place p : waiting) if (Xaero.add(p.name, p.x, p.y, p.z)) p.moved = true;
            save();
            scroll = 0;
            phone.click();
            return true;
        }
        if (my < TOP) return false;
        List<Row> list = rows();
        int i = (int) ((my - TOP + scroll) / ROW);
        if (i < 0 || i >= list.size()) return false;
        Row r = list.get(i);
        if (!r.equals(open)) { // on the open Duo another place may be on the right
            close(true);
            show(r);
        }
        phone.click();
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        float max = Math.max(0, rows().size() * ROW - (bottom() - TOP));
        scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        return true;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!typing()) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            close(true);
            return true;
        }
        return name.key(event);
    }

    @Override
    public boolean chr(CharacterEvent event) {
        return name.chr(event);
    }
}
