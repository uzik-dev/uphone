package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.net.Locations.Friend;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.TextField;
import dev.vlads.uphone.ui.Waypoint;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A map like a city map app: the land drawn as streets, parks and houses ({@link Terrain}), you, your saved places and
 * the friends who chose to show you where they are. Places and friends are found by name; a tap picks any spot, and a
 * way to it is drawn over the land ({@link MapRoute}). A second page picks who sees you.
 */
public class MapsApp extends App {
    private static final int H = Phone.H;
    /** Display units per block, from close up to far out. */
    private static final float[] ZOOMS = {4, 2, 1, 0.5f};
    private static final float SEARCH_Y = Phone.STATUS + 4, CHIP_Y = Phone.STATUS + 30, LIST_Y = Phone.STATUS + 50,
            LIST_ROW = 26;
    private static final int LIST_SHOWN = 7;
    private static final float WALK = 4.3f; // blocks a second
    private static final float CARD_Y = H - 118, ROW = 30, PEOPLE_Y = 112;
    private static final int GREEN = 0xFF29B34A;

    private final Terrain terrain = new Terrain();
    /** The same steps in 3D: half a tile's width, in texels of {@link IsoMap}. */
    private static final int[] HALVES = {10, 7, 5, 3};
    private final IsoMap iso = new IsoMap(terrain);
    private int zoom = 1, turn;
    private double centerX, centerZ, dragX, dragY;
    private boolean following = true, sharePage, panning, dragged;
    private float scroll, peopleScroll, listScroll;

    /** A spot on the map: a saved place, a point tapped or typed, or a friend ({@code nick}), who moves. */
    private record Spot(String name, int x, int z, boolean saved, String nick) {
    }

    private final TextField search = new TextField(40);
    /** 0 nothing, 1 the list of places, 2 of friends; typing in the box looks through both. */
    private int listing;
    private Spot picked;
    private boolean routing;
    /** The way to the picked spot as {x, z} points, or null when none was found; where it was last looked for from. */
    private List<int[]> path;
    private int pathFromX, pathFromZ, pathToX, pathToZ;
    private long pathAt;

    public MapsApp() {
        super("maps");
    }

    @Override
    public boolean edgeToEdge() {
        return true;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        sharePage = false;
        following = true;
        picked = null;
        routing = false;
        path = null;
        listing = 0;
        search.set("");
        scroll = peopleScroll = listScroll = 0;
    }

    @Override
    public int background() {
        return sharePage ? Ui.GROUP_BG : solid() ? 0xFF9DABB7 : 0xFFE4E1D8;
    }

    @Override
    public boolean back() {
        if (sharePage) sharePage = false;
        else if (listOpen()) closeList();
        else if (picked != null) drop();
        else return false;
        return true;
    }

    @Override
    public void unfocus() {
        panning = false;
        search.focus(false);
    }

    @Override
    public boolean typing() {
        return search.focused();
    }

    @Override
    public boolean chr(CharacterEvent event) {
        boolean used = search.chr(event);
        if (used) listScroll = 0;
        return used;
    }

    @Override
    public boolean key(KeyEvent event) {
        if (!search.focused() || event.key() == InputConstants.KEY_ESCAPE) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            List<Spot> found = found();
            if (!found.isEmpty()) show(found.getFirst());
        } else {
            search.key(event);
            listScroll = 0;
        }
        return true;
    }

    private boolean listOpen() {
        return listing != 0 || search.focused() || !search.value().isBlank();
    }

    private void closeList() {
        listing = 0;
        search.set("");
        search.focus(false);
        listScroll = 0;
    }

    /** Lets go of the picked spot and the way to it. */
    private void drop() {
        if (routing && picked != null && picked.nick == null) Waypoint.clear();
        picked = null;
        routing = false;
        path = null;
        following = true;
    }

    /** Picks a spot found by search and brings it to the middle. */
    private void show(Spot s) {
        drop();
        picked = s;
        closeList();
        following = false;
        centerX = s.x + 0.5;
        centerZ = s.z + 0.5;
    }

    private static String dimension() {
        var level = Minecraft.getInstance().level;
        return level == null ? "" : level.dimension().identifier().getPath();
    }

    /** What the list under the search box shows: nearest first. */
    private List<Spot> found() {
        String q = search.value().strip().toLowerCase(Locale.ROOT);
        List<Spot> out = new ArrayList<>();
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null) return out;
        if (listing != 2 || !q.isEmpty()) {
            for (PlacesApp.Pin pin : ((PlacesApp) Apps.PLACES).pins()) {
                if (pin.name().toLowerCase(Locale.ROOT).contains(q)) out.add(new Spot(pin.name(), pin.x(), pin.z(), true, null));
            }
        }
        if (listing != 1 || !q.isEmpty()) {
            for (Friend f : Locations.friends()) {
                String name = PhoneConfig.nameOf(f.nick());
                if (here(f) && name.toLowerCase(Locale.ROOT).contains(q)) out.add(new Spot(name, f.x(), f.z(), true, f.nick()));
            }
        }
        out.sort((a, b) -> Double.compare(Math.hypot(a.x - me.getX(), a.z - me.getZ()), Math.hypot(b.x - me.getX(), b.z - me.getZ())));
        int[] typed = coordinates(q);
        if (typed != null) out.addFirst(new Spot(tr("uphone.maps.point"), typed[0], typed[1], false, null));
        return out;
    }

    /** "x z" or "x y z" typed into the box, or null. */
    private static int[] coordinates(String q) {
        String[] p = q.split("[ ,;]+");
        if (p.length < 2 || p.length > 3) return null;
        try {
            int x = Integer.parseInt(p[0]), z = Integer.parseInt(p[p.length - 1]);
            return Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000 ? null : new int[]{x, z};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The friend is in the same world as us, so their coordinates mean something on our map. */
    private static boolean here(Friend f) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !f.dim().equals(mc.level.dimension().identifier().getPath())) return false;
        String server = Locations.server(mc);
        return Avatar.info(f.nick()) != null || !server.isEmpty() && server.equals(f.server());
    }

    private Friend friend(String nick) {
        for (Friend f : Locations.friends()) if (f.nick().equalsIgnoreCase(nick)) return f;
        return null;
    }

    /** The card of friends spans a phone; on the open Duo it is a panel on the left, the map beside it. */
    private static float cardW() {
        return Ui.broad() ? 240 : Phone.W - 12;
    }

    private static boolean onCard(double mx, double my) {
        return my >= CARD_Y && (!Ui.broad() || mx < 6 + cardW());
    }

    private static boolean solid() {
        return PhoneConfig.get().mapTilt;
    }

    /** Where the middle of block (x, z) is on the screen, at its height in 3D. */
    private float[] spot(double x, double z) {
        if (!solid()) {
            return new float[]{Phone.W / 2f + (float) (x - centerX) * ZOOMS[zoom], H / 2f + (float) (z - centerZ) * ZOOMS[zoom]};
        }
        Long c = terrain.at((int) Math.floor(x), (int) Math.floor(z));
        double y = c == null ? iso.baseY : Terrain.height(c) + Terrain.rise(c) + 1;
        float[] p = IsoMap.project(x, y, z, centerX, centerZ, iso.baseY, HALVES[zoom], turn);
        p[0] += Phone.W / 2f;
        p[1] += H / 2f;
        return p;
    }

    // ---- drawing ----

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        if (sharePage) {
            renderShare(g, mx, my);
            return;
        }
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null) return;
        if (picked != null && picked.nick != null) {
            Friend f = friend(picked.nick);
            if (f == null || !here(f)) drop();
            else picked = new Spot(picked.name, f.x(), f.z(), true, f.nick());
        }
        if (following) {
            boolean friend = picked != null && picked.nick != null && !routing;
            centerX = friend ? picked.x + 0.5 : me.getX();
            centerZ = friend ? picked.z + 0.5 : me.getZ();
        }
        if (solid()) {
            iso.update(centerX, centerZ, HALVES[zoom], turn, (int) Phone.W + 48, H + 48); // a margin for panning
            if (iso.ready()) {
                float[] at = IsoMap.project(iso.centerX, iso.baseY, iso.centerZ, centerX, centerZ, iso.baseY, iso.half, iso.turn);
                float w = iso.width() / (float) IsoMap.SS, h = iso.height() / (float) IsoMap.SS;
                Draw.image(g, IsoMap.TEXTURE, Phone.W / 2f + at[0] - w / 2, H / 2f + at[1] - h / 2, w, h, iso.width(), iso.height());
            }
        } else {
            terrain.update(centerX, centerZ, ZOOMS[zoom], (int) Phone.W + 48);
            float k = ZOOMS[zoom] / terrain.scale;
            float[] at = spot(terrain.centerX, terrain.centerZ);
            Draw.image(g, Terrain.TEXTURE, at[0] - Terrain.TW / 2f * k, at[1] - Terrain.TH / 2f * k,
                    Terrain.TW * k, Terrain.TH * k, Terrain.TW, Terrain.TH);
        }
        if (routing) {
            follow(me);
            if (routing) drawWay(g, me);
        }

        boolean latest = true; // the newest death comes first among the pins
        for (PlacesApp.Pin pin : ((PlacesApp) Apps.PLACES).pins()) {
            float[] p = spot(pin.x() + 0.5, pin.z() + 0.5);
            float x = p[0], y = p[1];
            if (pin.death()) {
                if (latest) { // off the map it waits at the edge, as a friend does
                    x = edgeX(x);
                    y = edgeY(x, y);
                    latest = false;
                }
                PlacesApp.deathMark(g, x, y);
                label(g, pin.name(), x, y + 8);
                continue;
            }
            Draw.circle(g, x, y - 9, 6, 0xFFFF3B30);
            Draw.rect(g, x - 1, y - 5, 2, 5, 0xFFFF3B30);
            Draw.circle(g, x, y - 9, 2, 0xFFFFFFFF);
            label(g, pin.name(), x, y + 3);
        }

        // Where I am and where I look: up on the map is north.
        float[] mine = spot(me.getX(), me.getZ()), ahead;
        double yaw = Math.toRadians(me.getYRot()), lookX = -Math.sin(yaw), lookZ = Math.cos(yaw);
        if (solid()) ahead = IsoMap.project(lookX, 0, lookZ, 0, 0, 0, HALVES[zoom], turn);
        else ahead = new float[]{(float) lookX, (float) lookZ};
        float px = mine[0], py = mine[1];
        Draw.circle(g, px, py, 11, 0x330A84FF);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(px, py);
        pose.rotate((float) (Math.atan2(ahead[1], ahead[0]) + Math.PI / 2));
        for (int i = 0; i < 7; i++) Draw.rect(g, -1.7f - i * 0.5f, -13 + i * 1.5f, 3.4f + i, 2.5f, 0xFFFFFFFF); // an edge, for dark land
        for (int i = 0; i < 7; i++) Draw.rect(g, -0.7f - i * 0.5f, -12 + i * 1.5f, 1.4f + i, 1.5f, Ui.BLUE);
        pose.popMatrix();
        Draw.circle(g, px, py, 6, 0xFFFFFFFF);
        Draw.circle(g, px, py, 4.5f, Ui.BLUE);

        for (Friend f : Locations.friends()) {
            if (!here(f)) continue;
            // A friend off the map waits at its edge.
            float[] p = spot(f.x() + 0.5, f.z() + 0.5);
            float x = edgeX(p[0]);
            float y = edgeY(x, p[1]);
            boolean on = picked != null && f.nick().equalsIgnoreCase(picked.nick);
            Draw.circle(g, x, y, 13, on ? GREEN : 0xFFFFFFFF);
            Avatar.player(g, f.nick(), x - 11, y - 11, 22, on ? GREEN : 0xFFFFFFFF);
            label(g, PhoneConfig.nameOf(f.nick()), x, y + 15);
        }

        if (picked != null && picked.nick == null) {
            float[] p = spot(picked.x + 0.5, picked.z + 0.5);
            float x = p[0], y = p[1];
            Draw.circle(g, x, y - 14, 9, Ui.BLUE);
            Draw.rect(g, x - 1.5f, y - 7, 3, 7, Ui.BLUE);
            Draw.circle(g, x, y - 14, 3.5f, 0xFFFFFFFF);
        }

        // Header: the search box, then the chips and who sees me.
        Draw.rect(g, 0, 0, Phone.W, Phone.STATUS, 0xCCFFFFFF);
        float sw = bannerW();
        Draw.roundRect(g, 10, SEARCH_Y, sw, 22, 11, 0xFAFFFFFF);
        Draw.circle(g, 21, SEARCH_Y + 10, 4, Ui.SECONDARY);
        Draw.circle(g, 21, SEARCH_Y + 10, 2.5f, 0xFFFFFFFF);
        Draw.rect(g, 23.5f, SEARCH_Y + 13, 3, 2, Ui.SECONDARY);
        search.placeholder = tr("uphone.maps.search");
        search.render(g, 31, SEARCH_Y + 7, sw - 40, Ui.LABEL, Ui.SECONDARY);
        if (listOpen()) Draw.centered(g, "✕", sw - 2, SEARCH_Y + 7, Ui.SECONDARY);
        String[] chips = chips();
        float cx = 10;
        for (int i = 0; i < chips.length; i++) {
            boolean on = i >= 2 ? (i == 3) == solid() : listing == i + 1;
            float cw = chipW(chips[i]);
            Draw.roundRect(g, cx, CHIP_Y, cw, 16, 8, on ? Ui.BLUE : 0xF2FFFFFF);
            Draw.centered(g, chips[i], cx + cw / 2, CHIP_Y + 4, on ? 0xFFFFFFFF : Ui.LABEL);
            cx += cw + 4;
        }
        int count = PhoneConfig.get().shareWith.size();
        String seen = count == 0 ? tr("uphone.maps.hidden") : tr("uphone.maps.visible", count);
        float pw = Draw.font().width(seen) + 12;
        Draw.roundRect(g, Phone.W - 10 - pw, pillY(), pw, 16, 8, count == 0 ? 0xF2FFFFFF : GREEN);
        Draw.centered(g, seen, Phone.W - 10 - pw / 2, pillY() + 4, count == 0 ? Ui.BLUE : 0xFFFFFFFF);

        // Zoom, "where am I" and, in 3D, a quarter turn to see behind the houses.
        for (int i = 0; i < tools(); i++) {
            Draw.circle(g, Phone.W - 20, toolY(i), 11, 0xF2FFFFFF);
            if (i == 3) {
                Draw.centered(g, "90°", Phone.W - 19, toolY(i) - 4, Ui.BLUE);
            } else if (i < 2) {
                Draw.rect(g, Phone.W - 25, toolY(i) - 1, 10, 2, Ui.LABEL);
                if (i == 0) Draw.rect(g, Phone.W - 21, toolY(i) - 5, 2, 10, Ui.LABEL);
            } else {
                Draw.circle(g, Phone.W - 20, toolY(i), 6, Ui.BLUE);
                Draw.circle(g, Phone.W - 20, toolY(i), 4, 0xFFFFFFFF);
                Draw.circle(g, Phone.W - 20, toolY(i), 2, Ui.BLUE);
            }
        }

        if (picked != null) renderPicked(g, me);
        else renderCard(g, me, mx, my);
        if (listOpen()) renderList(g, me, mx, my);
    }

    private String[] chips() {
        return new String[]{tr("uphone.maps.places"), tr("uphone.maps.friends"), "2D", "3D"};
    }

    private static float chipW(String s) {
        return Draw.font().width(s) + 10;
    }

    /** The pill of who sees me stands after the chips, or under them when they leave no room. */
    private float pillY() {
        float used = 10;
        for (String c : chips()) used += chipW(c) + 4;
        int count = PhoneConfig.get().shareWith.size();
        float pw = Draw.font().width(count == 0 ? tr("uphone.maps.hidden") : tr("uphone.maps.visible", count)) + 12;
        return used + pw + 10 <= Phone.W ? CHIP_Y : CHIP_Y + 20;
    }

    private void renderList(GuiGraphicsExtractor g, LocalPlayer me, double mx, double my) {
        List<Spot> found = found();
        float w = bannerW(), h = Math.max(1, Math.min(found.size(), LIST_SHOWN)) * LIST_ROW;
        Draw.roundRect(g, 10, LIST_Y, w, h, 11, 0xFCFFFFFF);
        if (found.isEmpty()) {
            Draw.centered(g, Draw.fit(tr("uphone.maps.nothing"), w - 12), 10 + w / 2, LIST_Y + 9, Ui.SECONDARY);
            return;
        }
        listScroll = Math.max(0, Math.min(found.size() * LIST_ROW - h, listScroll));
        Draw.clip(g, 10, (int) LIST_Y, 10 + (int) w, (int) (LIST_Y + h));
        for (int i = 0; i < found.size(); i++) {
            float y = LIST_Y + i * LIST_ROW - listScroll;
            if (y < LIST_Y - LIST_ROW || y > LIST_Y + h) continue;
            Spot s = found.get(i);
            if (Draw.inside(mx, my, 10, y, w, LIST_ROW)) Draw.rect(g, 14, y, w - 8, LIST_ROW, 0xFFEFF0F3);
            if (s.nick != null) Avatar.player(g, s.nick, 16, y + 3, 20, 0xFFFFFFFF);
            else {
                Draw.circle(g, 26, y + 13, 8, s.saved ? 0xFFFF3B30 : Ui.BLUE);
                Draw.circle(g, 26, y + 13, 3, 0xFFFFFFFF);
            }
            String far = tr("uphone.places.distance", Math.round(Math.hypot(s.x + 0.5 - me.getX(), s.z + 0.5 - me.getZ())));
            float fw = Draw.font().width(far);
            Draw.text(g, Draw.fit(s.name, w - fw - 46), 42, y + 9, Ui.LABEL);
            Draw.right(g, far, w + 2, y + 9, Ui.SECONDARY);
        }
        g.disableScissor();
    }

    /** The card of the picked spot: what and how far, and the way there. */
    private void renderPicked(GuiGraphicsExtractor g, LocalPlayer me) {
        float cw = cardW(), y = CARD_Y;
        Draw.roundRect(g, 6, y, cw, H - y - 12, 14, 0xFAFFFFFF);
        Draw.text(g, Draw.fit(picked.name, cw - 44), 16, y + 10, Ui.LABEL);
        Draw.centered(g, "✕", cw - 8, y + 10, Ui.SECONDARY);
        double far = Math.hypot(picked.x + 0.5 - me.getX(), picked.z + 0.5 - me.getZ());
        if (routing && path != null) far = length(me);
        int seconds = (int) Math.round(far / WALK);
        String how = tr("uphone.places.distance", Math.round(far)) + " · "
                + (seconds < 90 ? tr("uphone.maps.sec", seconds) : tr("uphone.maps.min", Math.round(seconds / 60f)));
        Draw.text(g, Draw.fit(how, cw - 24), 16, y + 24, Ui.LABEL);
        String where = "X " + picked.x + "  Z " + picked.z + (routing && path == null ? " · " + tr("uphone.maps.straight") : "");
        Draw.text(g, Draw.fit(where, cw - 24), 16, y + 36, Ui.SECONDARY);
        float bw = picked.nick == null ? (cw - 26) / 2 : cw - 20, by = y + 54;
        Draw.roundRect(g, 16, by, bw, 26, 13, routing ? 0xFFE5E5EA : Ui.BLUE);
        Draw.centered(g, Draw.fit(tr(routing ? "uphone.maps.stop" : "uphone.maps.route"), bw - 8), 16 + bw / 2, by + 9,
                routing ? Ui.BLUE : 0xFFFFFFFF);
        if (picked.nick != null) return;
        Draw.roundRect(g, 22 + bw, by, bw, 26, 13, 0xFFE5E5EA);
        Draw.centered(g, Draw.fit(tr(picked.saved ? "uphone.maps.saved" : "uphone.maps.save"), bw - 8), 22 + bw * 1.5f, by + 9,
                picked.saved ? Ui.SECONDARY : Ui.BLUE);
    }

    /** Looks for the way again when either end has moved on, and ends it on arrival. */
    private void follow(LocalPlayer me) {
        int x = me.getBlockX(), z = me.getBlockZ();
        if (Math.hypot(picked.x - x, picked.z - z) < 4) {
            drop();
            routing = false;
            return;
        }
        // Looked for again only when I have left the way, or the one I go to has: the search is not free.
        boolean moved = Math.abs(picked.x - pathToX) + Math.abs(picked.z - pathToZ) > 10
                || (path == null ? Math.abs(x - pathFromX) + Math.abs(z - pathFromZ) > 24 : strayed(me) > 8);
        if (!moved || System.currentTimeMillis() - pathAt < 1000) return;
        look(me);
    }

    private void look(LocalPlayer me) {
        pathFromX = me.getBlockX();
        pathFromZ = me.getBlockZ();
        pathToX = picked.x;
        pathToZ = picked.z;
        pathAt = System.currentTimeMillis();
        path = MapRoute.find(terrain, pathFromX, pathFromZ, pathToX, pathToZ);
    }

    /** The points of the way from where I stand: the ones already walked past are left out. */
    private List<double[]> way(LocalPlayer me) {
        List<double[]> out = new ArrayList<>();
        out.add(new double[]{me.getX(), me.getZ()});
        if (path != null) {
            int nearest = 0;
            double best = Double.MAX_VALUE;
            for (int i = 0; i + 1 < path.size(); i++) {
                double d = off(me.getX(), me.getZ(), path.get(i), path.get(i + 1));
                if (d < best) {
                    best = d;
                    nearest = i;
                }
            }
            for (int i = nearest + 1; i < path.size() - 1; i++) out.add(new double[]{path.get(i)[0] + 0.5, path.get(i)[1] + 0.5});
        }
        out.add(new double[]{picked.x + 0.5, picked.z + 0.5});
        return out;
    }

    private double strayed(LocalPlayer me) {
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < path.size(); i++) best = Math.min(best, off(me.getX(), me.getZ(), path.get(i), path.get(i + 1)));
        return best;
    }

    /** How far (x, z) is from the stretch a–b. */
    private static double off(double x, double z, int[] a, int[] b) {
        double dx = b[0] - a[0], dz = b[1] - a[1], len = dx * dx + dz * dz;
        double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - a[0] - 0.5) * dx + (z - a[1] - 0.5) * dz) / len));
        return Math.hypot(x - a[0] - 0.5 - t * dx, z - a[1] - 0.5 - t * dz);
    }

    private double length(LocalPlayer me) {
        List<double[]> way = way(me);
        double sum = 0;
        for (int i = 1; i < way.size(); i++) sum += Math.hypot(way.get(i)[0] - way.get(i - 1)[0], way.get(i)[1] - way.get(i - 1)[1]);
        return sum;
    }

    /** A blue line with a white edge; dashes when no way on foot was found. */
    private void drawWay(GuiGraphicsExtractor g, LocalPlayer me) {
        List<double[]> way = way(me);
        Matrix3x2fStack pose = g.pose();
        if (solid()) { // over hills the line follows the ground
            List<double[]> fine = new ArrayList<>();
            for (int i = 1; i < way.size(); i++) {
                double[] a = way.get(i - 1), b = way.get(i);
                int n = (int) Math.max(1, Math.min(200, Math.hypot(b[0] - a[0], b[1] - a[1]) / 3));
                for (int j = 0; j < n; j++) fine.add(new double[]{a[0] + (b[0] - a[0]) * j / n, a[1] + (b[1] - a[1]) * j / n});
            }
            fine.add(way.getLast());
            way = fine;
        }
        List<float[]> points = new ArrayList<>();
        for (double[] p : way) points.add(spot(p[0], p[1]));
        for (int pass = 0; pass < 2; pass++) {
            float wide = pass == 0 ? 6 : 3.5f;
            int color = pass == 0 ? 0xFFFFFFFF : Ui.BLUE;
            for (int i = 1; i < way.size(); i++) {
                float x0 = points.get(i - 1)[0], y0 = points.get(i - 1)[1], x1 = points.get(i)[0], y1 = points.get(i)[1];
                if (Math.max(x0, x1) < -8 || Math.min(x0, x1) > Phone.W + 8 || Math.max(y0, y1) < -8 || Math.min(y0, y1) > H + 8)
                    continue;
                float len = (float) Math.hypot(x1 - x0, y1 - y0);
                pose.pushMatrix();
                pose.translate(x0, y0);
                pose.rotate((float) Math.atan2(y1 - y0, x1 - x0));
                if (path != null) Draw.rect(g, 0, -wide / 2, len, wide, color);
                else for (float d = 0; d < Math.min(len, 900); d += 10) Draw.rect(g, d, -wide / 2, Math.min(6, len - d), wide, color);
                pose.popMatrix();
                if (path != null) Draw.circle(g, x1, y1, wide / 2, color);
            }
        }
    }

    private static float edgeX(float x) {
        return Math.max(16, Math.min(Phone.W - 16, x));
    }

    /** Kept clear of the header and, where it lies under {@code x}, of the card. */
    private static float edgeY(float x, float y) {
        float lowest = Ui.broad() && x > cardW() + 22 ? H - 28 : CARD_Y - 16; // beside the card there is more room
        return Math.max(CHIP_Y + 34, Math.min(lowest, y));
    }

    private static int tools() {
        return solid() ? 4 : 3;
    }

    private static float toolY(int i) {
        return 150 + i * 28;
    }

    private static void label(GuiGraphicsExtractor g, String name, float x, float y) {
        String s = Draw.fit(name, 70);
        float w = Draw.font().width(s) + 6;
        Draw.roundRect(g, x - w / 2, y, w, 11, 4, 0xE6FFFFFF);
        Draw.centered(g, s, x, y + 2, Ui.LABEL);
    }

    /** The search box and its list are as wide as the screen, on the open Duo as the card under them. */
    private static float bannerW() {
        return Ui.broad() ? cardW() : Phone.W - 20;
    }

    private void renderCard(GuiGraphicsExtractor g, LocalPlayer me, double mx, double my) {
        float cw = cardW();
        Draw.roundRect(g, 6, CARD_Y, cw, H - CARD_Y - 12, 14, 0xFAFFFFFF);
        List<Friend> friends = Locations.friends();
        if (friends.isEmpty()) {
            String why = Relay.status() != Relay.Status.ONLINE ? tr("uphone.maps.offline") : tr("uphone.maps.nobody");
            int y = (int) CARD_Y + 26;
            for (var line : Draw.font().split(net.minecraft.network.chat.FormattedText.of(why), (int) cw - 28)) {
                g.text(Draw.font(), line, 20, y, Draw.ink(Ui.SECONDARY), false);
                y += 11;
            }
            return;
        }
        Draw.clip(g, 6, (int) CARD_Y + 6, 6 + (int) cw, H - 16);
        for (int i = 0; i < friends.size(); i++) {
            Friend f = friends.get(i);
            float y = CARD_Y + 8 + i * ROW - scroll;
            if (y < CARD_Y - ROW || y > H) continue;
            if (Draw.inside(mx, my, 6, y, cw, ROW)) Draw.rect(g, 10, y, cw - 8, ROW, 0xFFEFF0F3);
            Avatar.player(g, f.nick(), 16, y + 4, 22, 0xFFFFFFFF);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(f.nick()), cw - 58), 44, y + 6, Ui.LABEL);
            String where = here(f) ? tr("uphone.places.distance", Math.round(Math.hypot(f.x() + 0.5 - me.getX(), f.z() + 0.5 - me.getZ())))
                    : f.server().equals(Locations.server(Minecraft.getInstance())) && !f.server().isEmpty()
                    ? tr("uphone.maps.other_world") : f.server().isEmpty() ? tr("uphone.maps.own_world") : f.server();
            Draw.text(g, Draw.fit(where, cw - 58), 44, y + 17, Ui.SECONDARY);
        }
        g.disableScissor();
    }

    /** Who can be shown our place: everyone with the phone online, people we chat with, those already chosen. */
    private List<String> people() {
        Set<String> out = new LinkedHashSet<>();
        for (String n : PhoneConfig.get().shareWith) out.add(n);
        List<String> names = new ArrayList<>(Messenger.onlineNames());
        for (Messenger.Chat c : Messenger.chats()) if (c.direct()) names.add(c.title());
        for (String n : names)
            if (!n.equalsIgnoreCase(Messenger.me()) && out.stream().noneMatch(n::equalsIgnoreCase)) out.add(n);
        return new ArrayList<>(out);
    }

    private void renderShare(GuiGraphicsExtractor g, double mx, double my) {
        Draw.text(g, "< " + title(), 12, Phone.STATUS + 8, Ui.BLUE);
        Draw.text(g, tr("uphone.maps.who"), 16, Phone.STATUS + 26, 2, Ui.LABEL);
        int y0 = Phone.STATUS + 48;
        for (var line : Draw.font().split(net.minecraft.network.chat.FormattedText.of(tr("uphone.maps.privacy")), Phone.W - 32)) {
            g.text(Draw.font(), line, 16, y0, Draw.ink(Ui.SECONDARY), false);
            y0 += 10;
        }
        List<String> people = people();
        if (people.isEmpty()) {
            Draw.centered(g, tr("uphone.call.empty"), Phone.W / 2f, 200, Ui.SECONDARY);
            return;
        }
        Draw.clip(g, 0, (int) PEOPLE_Y, Phone.W, H - 12);
        Draw.roundRect(g, 12, PEOPLE_Y - peopleScroll, Phone.W - 24, people.size() * 36, Ui.RADIUS, Ui.CELL);
        for (int i = 0; i < people.size(); i++) {
            float y = PEOPLE_Y + i * 36 - peopleScroll;
            if (y < PEOPLE_Y - 36 || y > H) continue;
            String nick = people.get(i);
            Avatar.player(g, nick, 20, y + 5, 26, Ui.CELL);
            Draw.text(g, Draw.fit(PhoneConfig.nameOf(nick), Phone.W - 112), 54, y + 9, Ui.LABEL);
            Draw.text(g, tr(Messenger.online(nick) ? "uphone.msg.online" : "uphone.maps.away"), 54, y + 21,
                    Messenger.online(nick) ? GREEN : Ui.SECONDARY);
            Ui.toggle(g, Phone.W - 56, y + 8, Locations.sharedWith(nick));
            if (i > 0) Draw.rect(g, 54, y, Phone.W - 66, 0.5f, Ui.SEPARATOR);
        }
        g.disableScissor();
    }

    // ---- input ----

    @Override
    public boolean click(double mx, double my) {
        if (sharePage) {
            if (my < Phone.STATUS + 22) {
                sharePage = false;
                phone.click();
            } else if (my >= PEOPLE_Y) {
                List<String> people = people();
                int i = (int) ((my - PEOPLE_Y + peopleScroll) / 36);
                if (i < people.size()) {
                    Locations.toggle(people.get(i));
                    phone.click();
                }
            }
            return true;
        }
        float sw = bannerW();
        boolean onSearch = Draw.inside(mx, my, 10, SEARCH_Y, sw, 22);
        if (onSearch && listOpen() && mx > sw - 12) {
            closeList();
            phone.click();
            return true;
        }
        if (listOpen()) {
            List<Spot> found = found();
            float h = Math.max(1, Math.min(found.size(), LIST_SHOWN)) * LIST_ROW;
            if (Draw.inside(mx, my, 10, LIST_Y, sw, h)) {
                int i = (int) ((my - LIST_Y + listScroll) / LIST_ROW);
                if (i >= 0 && i < found.size()) {
                    show(found.get(i));
                    phone.click();
                }
                return true;
            }
        }
        if (onSearch) {
            search.focus(true);
            phone.click();
            return true;
        }
        search.focus(false);
        String[] chips = chips();
        float cx = 10;
        for (int i = 0; i < chips.length; i++) {
            float cw = chipW(chips[i]);
            if (Draw.inside(mx, my, cx, CHIP_Y, cw, 16)) {
                if (i >= 2) {
                    PhoneConfig.get().mapTilt = i == 3;
                    PhoneConfig.get().save();
                } else {
                    boolean was = listing == i + 1;
                    closeList();
                    listing = was ? 0 : i + 1;
                }
                phone.click();
                return true;
            }
            cx += cw + 4;
        }
        if (mx > Phone.W - 100 && my >= pillY() && my < pillY() + 16) {
            closeList();
            sharePage = true;
            phone.click();
            return true;
        }
        for (int i = 0; i < tools(); i++) {
            if (Math.hypot(mx - (Phone.W - 20), my - toolY(i)) < 13) {
                if (i == 0) zoom = Math.max(0, zoom - 1);
                else if (i == 1) zoom = Math.min(ZOOMS.length - 1, zoom + 1);
                else if (i == 2) following = true;
                else turn = (turn + 1) & 3;
                phone.click();
                return true;
            }
        }
        if (onCard(mx, my)) {
            if (picked != null) clickPicked(mx, my);
            else {
                List<Friend> friends = Locations.friends();
                int i = (int) ((my - CARD_Y - 8 + scroll) / ROW);
                if (my >= CARD_Y + 8 && i < friends.size()) {
                    Friend f = friends.get(i);
                    if (here(f)) {
                        picked = new Spot(PhoneConfig.nameOf(f.nick()), f.x(), f.z(), true, f.nick());
                        routing = false;
                        following = true;
                    }
                    phone.click();
                }
            }
            return true;
        }
        closeList();
        panning = true;
        dragged = false;
        dragX = mx;
        dragY = my;
        return true;
    }

    private void clickPicked(double mx, double my) {
        float cw = cardW(), by = CARD_Y + 54;
        float bw = picked.nick == null ? (cw - 26) / 2 : cw - 20;
        LocalPlayer me = Minecraft.getInstance().player;
        if (me == null) return;
        if (my < CARD_Y + 24 && mx > cw - 20) {
            drop();
        } else if (Draw.inside(mx, my, 16, by, bw, 26)) {
            if (routing) {
                if (picked.nick == null) Waypoint.clear();
                routing = false;
                path = null;
            } else {
                routing = true;
                following = true;
                look(me);
                // A place stays put, so the arrow over the game can lead to it; a friend moves on.
                if (picked.nick == null) {
                    Long c = terrain.at(picked.x, picked.z);
                    Waypoint.set(Waypoint.target(picked.name, dimension(), picked.x,
                            c == null ? me.getBlockY() : Terrain.height(c) + 1, picked.z, c != null));
                }
            }
        } else if (picked.nick == null && !picked.saved && Draw.inside(mx, my, 22 + bw, by, bw, 26)) {
            Long c = terrain.at(picked.x, picked.z);
            String name = ((PlacesApp) Apps.PLACES).add(picked.x, c == null ? me.getBlockY() : Terrain.height(c) + 1, picked.z);
            picked = new Spot(name, picked.x, picked.z, true, null);
        } else {
            return;
        }
        phone.click();
    }

    /** A tap on the land: the friend or the place under the finger, or else that very spot. */
    private void tap(double mx, double my) {
        for (Friend f : Locations.friends()) {
            if (!here(f)) continue;
            float[] p = spot(f.x() + 0.5, f.z() + 0.5);
            if (Math.hypot(mx - p[0], my - p[1]) > 14) continue;
            drop();
            following = false;
            picked = new Spot(PhoneConfig.nameOf(f.nick()), f.x(), f.z(), true, f.nick());
            phone.click();
            return;
        }
        Spot spot = null;
        for (PlacesApp.Pin pin : ((PlacesApp) Apps.PLACES).pins()) {
            float[] p = spot(pin.x() + 0.5, pin.z() + 0.5);
            if (Math.hypot(mx - p[0], my - (p[1] - 6)) <= 12)
                spot = new Spot(pin.name(), pin.x(), pin.z(), true, null);
        }
        if (spot == null && solid()) { // the block seen under the finger; the sky is not a place
            float[] at = IsoMap.project(iso.centerX, iso.baseY, iso.centerZ, centerX, centerZ, iso.baseY, iso.half, iso.turn);
            int[] hit = iso.pick(mx - Phone.W / 2f - at[0], my - H / 2f - at[1]);
            if (hit == null) return;
            spot = new Spot(tr("uphone.maps.point"), hit[0], hit[1], false, null);
        }
        if (spot == null) {
            spot = new Spot(tr("uphone.maps.point"), (int) Math.floor(centerX + (mx - Phone.W / 2f) / ZOOMS[zoom]),
                    (int) Math.floor(centerZ + (my - H / 2f) / ZOOMS[zoom]), false, null);
        }
        drop();
        following = false;
        picked = spot;
        phone.click();
    }

    @Override
    public void drag(double mx, double my) {
        if (!panning) return;
        if (!dragged && Math.hypot(mx - dragX, my - dragY) < 3) return; // a shaky tap is not a pan
        dragged = true;
        following = false;
        if (solid()) {
            double[] by = IsoMap.ground(mx - dragX, my - dragY, HALVES[zoom], turn);
            centerX -= by[0];
            centerZ -= by[1];
        } else {
            centerX -= (mx - dragX) / ZOOMS[zoom];
            centerZ -= (my - dragY) / ZOOMS[zoom];
        }
        dragX = mx;
        dragY = my;
    }

    @Override
    public void release(double mx, double my) {
        if (panning && !dragged) tap(mx, my);
        panning = false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (sharePage) {
            float max = Math.max(0, people().size() * 36 - (H - 12 - PEOPLE_Y));
            peopleScroll = Math.max(0, Math.min(max, peopleScroll - (float) amount * 20));
        } else if (listOpen()) {
            listScroll = Math.max(0, listScroll - (float) amount * 20);
        } else if (onCard(mx, my)) {
            float max = Math.max(0, Locations.friends().size() * ROW - (H - 24 - CARD_Y));
            scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        } else {
            zoom = Math.max(0, Math.min(ZOOMS.length - 1, zoom - (int) Math.signum(amount)));
        }
        return true;
    }
}
