package dev.vlads.uphone.apps;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.net.Locations.Friend;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import org.joml.Matrix3x2fStack;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A map like a city map app: the land from above, you, your saved places and the friends who chose to show you
 * where they are. A second page picks who sees you.
 */
public class MapsApp extends App {
    private static final int H = Phone.H;
    private static final int[] ZOOMS = {1, 2, 4, 8};
    /** Display units per texel of the map picture. */
    private static final float TEXEL = 2;
    private static final float CARD_Y = H - 118, ROW = 30, PEOPLE_Y = 112;
    private static final int GREEN = 0xFF29B34A;

    private final Terrain terrain = new Terrain();
    private int zoom;
    private double centerX, centerZ, dragX, dragY;
    private boolean following = true, sharePage, panning;
    private String selected;
    private float scroll, peopleScroll;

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
        selected = null;
        scroll = peopleScroll = 0;
    }

    @Override
    public int background() {
        return sharePage ? Ui.GROUP_BG : 0xFFE4E1D8;
    }

    @Override
    public boolean back() {
        if (!sharePage) return false;
        sharePage = false;
        return true;
    }

    @Override
    public void unfocus() {
        panning = false;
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

    private float sx(double x) {
        return Phone.W / 2f + (float) ((x - centerX) / ZOOMS[zoom]) * TEXEL;
    }

    private float sy(double z) {
        return H / 2f + (float) ((z - centerZ) / ZOOMS[zoom]) * TEXEL;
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
        Friend target = selected == null ? null : friend(selected);
        if (target != null && !here(target)) target = null;
        if (following) {
            centerX = target != null ? target.x() + 0.5 : me.getX();
            centerZ = target != null ? target.z() + 0.5 : me.getZ();
        }
        terrain.update(centerX, centerZ, ZOOMS[zoom], (int) (Phone.W / TEXEL) + 12); // a margin for panning
        float w = Terrain.TW * TEXEL, h = Terrain.TH * TEXEL, k = (float) terrain.step / ZOOMS[zoom];
        Draw.image(g, Terrain.TEXTURE, sx(terrain.centerX) - Terrain.TW / 2 * TEXEL * k, sy(terrain.centerZ) - Terrain.TH / 2 * TEXEL * k,
                w * k, h * k, Terrain.TW, Terrain.TH);

        boolean latest = true; // the newest death comes first among the pins
        for (PlacesApp.Pin pin : ((PlacesApp) Apps.PLACES).pins()) {
            float x = sx(pin.x() + 0.5), y = sy(pin.z() + 0.5);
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
        float px = sx(me.getX()), py = sy(me.getZ());
        Draw.circle(g, px, py, 11, 0x330A84FF);
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(px, py);
        pose.rotate((float) Math.toRadians(me.getYRot() + 180));
        for (int i = 0; i < 7; i++) Draw.rect(g, -0.7f - i * 0.5f, -12 + i * 1.5f, 1.4f + i, 1.5f, Ui.BLUE);
        pose.popMatrix();
        Draw.circle(g, px, py, 6, 0xFFFFFFFF);
        Draw.circle(g, px, py, 4.5f, Ui.BLUE);

        for (Friend f : Locations.friends()) {
            if (!here(f)) continue;
            // A friend off the map waits at its edge.
            float x = edgeX(sx(f.x() + 0.5));
            float y = edgeY(x, sy(f.z() + 0.5));
            boolean on = f.nick().equalsIgnoreCase(selected);
            Draw.circle(g, x, y, 13, on ? GREEN : 0xFFFFFFFF);
            Avatar.player(g, f.nick(), x - 11, y - 11, 22, on ? GREEN : 0xFFFFFFFF);
            label(g, PhoneConfig.nameOf(f.nick()), x, y + 15);
        }

        // Header.
        Draw.rect(g, 0, 0, Phone.W, Phone.STATUS, 0xCCFFFFFF);
        if (target != null) route(g, me, target);
        else {
            Draw.roundRect(g, 10, Phone.STATUS + 6, 54, 18, 9, 0xF2FFFFFF);
            Draw.centered(g, title(), 37, Phone.STATUS + 11, Ui.LABEL);
        }
        int count = PhoneConfig.get().shareWith.size();
        String seen = count == 0 ? tr("uphone.maps.hidden") : tr("uphone.maps.visible", count);
        float pw = Draw.font().width(seen) + 16, py0 = Phone.STATUS + (target != null && !Ui.broad() ? 40 : 6);
        Draw.roundRect(g, Phone.W - 10 - pw, py0, pw, 18, 9, count == 0 ? 0xF2FFFFFF : GREEN);
        Draw.centered(g, seen, Phone.W - 10 - pw / 2, py0 + 5, count == 0 ? Ui.BLUE : 0xFFFFFFFF);

        // Zoom and "where am I".
        String[] tools = {"+", "−", "◎"};
        for (int i = 0; i < 3; i++) {
            Draw.circle(g, Phone.W - 20, toolY(i), 11, 0xF2FFFFFF);
            if (i < 2) {
                Draw.rect(g, Phone.W - 25, toolY(i) - 1, 10, 2, Ui.LABEL);
                if (i == 0) Draw.rect(g, Phone.W - 21, toolY(i) - 5, 2, 10, Ui.LABEL);
            } else {
                Draw.circle(g, Phone.W - 20, toolY(i), 6, Ui.BLUE);
                Draw.circle(g, Phone.W - 20, toolY(i), 4, 0xFFFFFFFF);
                Draw.circle(g, Phone.W - 20, toolY(i), 2, Ui.BLUE);
            }
        }

        renderCard(g, me, mx, my);
    }

    private static float edgeX(float x) {
        return Math.max(16, Math.min(Phone.W - 16, x));
    }

    /** Kept clear of the header and, where it lies under {@code x}, of the card. */
    private static float edgeY(float x, float y) {
        float lowest = Ui.broad() && x > cardW() + 22 ? H - 28 : CARD_Y - 16; // beside the card there is more room
        return Math.max(58, Math.min(lowest, y));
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

    /** The banner is as wide as the screen, on the open Duo as the card under it. */
    private static float bannerW() {
        return Ui.broad() ? cardW() : Phone.W - 20;
    }

    /** The banner of a chosen friend: an arrow that turns with you, and the distance. */
    private void route(GuiGraphicsExtractor g, LocalPlayer me, Friend f) {
        float w = bannerW();
        Draw.roundRect(g, 10, Phone.STATUS + 4, w, 32, 11, 0xF2FFFFFF);
        double dx = f.x() + 0.5 - me.getX(), dz = f.z() + 0.5 - me.getZ();
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.translate(28, Phone.STATUS + 20);
        pose.rotate((float) Math.toRadians(Math.toDegrees(Math.atan2(-dx, dz)) - me.getYRot()));
        for (int i = 0; i < 6; i++) Draw.rect(g, -1 - i, -9 + i * 1.5f, 2 + 2 * i, 1.5f, GREEN);
        Draw.rect(g, -2, 0, 4, 8, GREEN);
        pose.popMatrix();
        Draw.text(g, Draw.fit(PhoneConfig.nameOf(f.nick()), w - 70), 46, Phone.STATUS + 10, Ui.LABEL);
        String how = tr("uphone.places.distance", Math.round(Math.sqrt(dx * dx + dz * dz)));
        int dy = f.y() - me.getBlockY();
        if (Math.abs(dy) > 4) how += ", " + tr(dy > 0 ? "uphone.maps.above" : "uphone.maps.below", Math.abs(dy));
        Draw.text(g, Draw.fit(how, w - 60), 46, Phone.STATUS + 23, Ui.SECONDARY);
        Draw.centered(g, "x", w - 2, Phone.STATUS + 16, Ui.SECONDARY);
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
            if (Draw.inside(mx, my, 6, y, cw, ROW) || f.nick().equalsIgnoreCase(selected)) Draw.rect(g, 10, y, cw - 8, ROW, 0xFFEFF0F3);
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
        for (Messenger.Chat c : Messenger.chats()) if (!c.group()) names.add(c.title());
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
        boolean routing = selected != null && friend(selected) != null && here(friend(selected));
        if (routing && my >= Phone.STATUS + 4 && my < Phone.STATUS + 36 && (!Ui.broad() || mx < 10 + bannerW())) {
            if (mx > bannerW() - 16) {
                selected = null;
                following = true;
                phone.click();
            }
            return true;
        }
        float pillY = Phone.STATUS + (routing && !Ui.broad() ? 40 : 6);
        if (mx > Phone.W - 100 && my >= pillY && my < pillY + 18) {
            sharePage = true;
            phone.click();
            return true;
        }
        for (int i = 0; i < 3; i++) {
            if (Math.hypot(mx - (Phone.W - 20), my - toolY(i)) < 13) {
                if (i == 0) zoom = Math.max(0, zoom - 1);
                else if (i == 1) zoom = Math.min(ZOOMS.length - 1, zoom + 1);
                else {
                    selected = null;
                    following = true;
                }
                phone.click();
                return true;
            }
        }
        if (onCard(mx, my)) {
            List<Friend> friends = Locations.friends();
            int i = (int) ((my - CARD_Y - 8 + scroll) / ROW);
            if (my >= CARD_Y + 8 && i < friends.size()) {
                selected = friends.get(i).nick();
                following = true;
                phone.click();
            }
            return true;
        }
        panning = true;
        dragX = mx;
        dragY = my;
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (!panning) return;
        if (following && Math.hypot(mx - dragX, my - dragY) < 3) return; // a shaky tap is not a pan
        following = false;
        centerX -= (mx - dragX) / TEXEL * ZOOMS[zoom];
        centerZ -= (my - dragY) / TEXEL * ZOOMS[zoom];
        dragX = mx;
        dragY = my;
    }

    @Override
    public void release(double mx, double my) {
        panning = false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (sharePage) {
            float max = Math.max(0, people().size() * 36 - (H - 12 - PEOPLE_Y));
            peopleScroll = Math.max(0, Math.min(max, peopleScroll - (float) amount * 20));
        } else if (onCard(mx, my)) {
            float max = Math.max(0, Locations.friends().size() * ROW - (H - 24 - CARD_Y));
            scroll = Math.max(0, Math.min(max, scroll - (float) amount * 20));
        } else {
            zoom = Math.max(0, Math.min(ZOOMS.length - 1, zoom - (int) Math.signum(amount)));
        }
        return true;
    }
}
