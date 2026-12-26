package dev.vlads.uphone.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.PhoneConfig.Placed;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.net.Messenger;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Things the player puts down in the world from Settings: a charger with a cable, a wireless stand and a Wi-Fi router.
 * They are models of tools/make_devices.py, drawn in the world on the client alone; friends the player shares them
 * with are sent them (see {@code apps.DeviceShare}) and see them too. Also the power bank in the pocket, and what
 * all of them give the battery.
 *
 * <p>The cable stretches from the charger to the phone while the player is within {@link #WIRE_RANGE} blocks and nothing
 * solid is between them (a ray is cast every few ticks), and comes out with a click beyond it or behind a wall. The phone
 * takes charge from one place at a time: when it is laid on the stand the cable comes out. A router is picked up and put down again to move it: one goes where the
 * player stands, and is taken from within {@link #REACH} blocks.
 */
public final class Devices {
    public static final String CHARGER = "charger", STAND = "stand", ROUTER = "router";
    public static final String[] KINDS = {CHARGER, STAND, ROUTER};
    /** The three looks every kind has, as the files of the models call them. */
    public static final String[] LOOKS = {"home", "tower", "cube"};
    /** Plugged in within this many blocks, unplugged beyond the second; the gap keeps the click from chattering. */
    public static final double WIRE_RANGE = 4, WIRE_BACK = 3.5, REACH = 5;
    /** Percent a tick: full in a minute by cable (a tower is quicker, a cube slower), a minute and a half on the stand. */
    private static final float CABLE = 100f / (60 * 20), STAND_RATE = 100f / (90 * 20), BANK_RATE = 100f / (70 * 20);
    private static final float[] CABLE_SPEED = {1, 1.4f, 0.8f};
    /** What a power bank holds, in percent of a phone's charge, and how fast a cable fills it. */
    public static final float[] BANK_SIZE = {150, 250, 100};
    private static final float BANK_FILL = 100f / (150 * 20);
    private static final float UNIT = 1f / 16000;
    private static final long STALE_MS = 45_000, ROUTER_KEEP_MS = 3L * 24 * 3600 * 1000;
    /** Ticks between two looks for a wall, and how many looks in a row must find one before a cable or the stand lets go. */
    private static final int SIGHT_EVERY = 5, SIGHT_LOST = 2;

    /** What a friend's phone shows of its things: their charger and stand, and whether it is lying on the stand. */
    public record Remote(List<Placed> devs, int percent, boolean docked, boolean plugged, long at) {
    }

    private static final Map<String, Remote> FRIENDS = new HashMap<>();
    private static boolean plugged;
    private static boolean feeding;
    /** The last looks for a wall, and how many in a row found one: so one grazing ray does not click the cable out. */
    private static boolean standSeen = true;
    private static int cableBlocked, standBlocked;
    private static Anchors anchors;

    private Devices() {
    }

    // ---- where things are ----

    static String server(Minecraft mc) {
        return Locations.server(mc);
    }

    static String dim(Minecraft mc) {
        return mc.level.dimension().identifier().getPath();
    }

    /** What the player has put down of that kind in this world and dimension, or null. */
    public static Placed own(Minecraft mc, String kind) {
        if (mc.level == null) return null;
        String server = server(mc), dim = dim(mc);
        for (Placed d : PhoneConfig.get().placed) {
            if (d.kind.equals(kind) && d.server.equals(server) && d.dim.equals(dim)) return d;
        }
        return null;
    }

    /** The player's own things here, for sharing. */
    public static List<Placed> ownHere(Minecraft mc) {
        List<Placed> list = new ArrayList<>();
        for (String kind : KINDS) {
            Placed d = own(mc, kind);
            if (d != null) list.add(d);
        }
        return list;
    }

    private static double distance(Minecraft mc, Placed d) {
        return mc.player.position().distanceTo(new Vec3(d.x, d.y, d.z));
    }

    /** Blocks to the nearest router that reaches this player: their own or a friend's. Large when there is none. */
    public static double routerDistance(Minecraft mc) {
        if (mc.level == null || mc.player == null) return Double.MAX_VALUE;
        PhoneConfig cfg = PhoneConfig.get();
        String server = server(mc), dim = dim(mc);
        double best = Double.MAX_VALUE;
        for (List<Placed> list : List.of(cfg.placed, cfg.friendRouters)) {
            for (Placed d : list) {
                if (ROUTER.equals(d.kind) && d.server.equals(server) && d.dim.equals(dim)) best = Math.min(best, distance(mc, d));
            }
        }
        return best;
    }

    // ---- putting down and picking up ----

    private static void say(String key, Object... args) {
        Minecraft.getInstance().gui.hud.setOverlayMessage(Component.translatable(key, args), false);
    }

    /** Puts a thing down a block ahead of the player, on the floor there. False, with a word, when it cannot be. */
    public static boolean place(String kind) {
        return place(kind, false);
    }

    /** @param move a dead phone's charger is carried to where the player is, however far it stood */
    public static boolean place(String kind, boolean move) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        Placed there = own(mc, kind);
        if (there != null && !move) {
            say("uphone.devices.already");
            return false;
        }
        if (there != null) PhoneConfig.get().placed.remove(there);
        double yaw = Math.toRadians(mc.player.getYRot());
        double x = mc.player.getX() - Math.sin(yaw) * 1.1, z = mc.player.getZ() + Math.cos(yaw) * 1.1;
        double y = floor(mc, x, mc.player.getY(), z);
        if (Double.isNaN(y)) {
            say("uphone.devices.no_room");
            return false;
        }
        Placed d = new Placed();
        d.kind = kind;
        d.model = PhoneConfig.get().pick[index(kind)];
        d.server = server(mc);
        d.dim = dim(mc);
        d.x = x;
        d.y = y;
        d.z = z;
        d.yaw = 180 - mc.player.getYRot(); // its front looks at the player
        PhoneConfig.get().placed.add(d);
        PhoneConfig.get().save();
        Phone.sound(SoundEvents.COPPER_PLACE, 1f, 0.8f);
        dev.vlads.uphone.apps.DeviceShare.changed();
        return true;
    }

    /** The top of the floor under (x, from, z): up a block if it is inside one, down at most three. NaN for none. */
    private static double floor(Minecraft mc, double x, double from, double z) {
        BlockPos at = BlockPos.containing(x, from + 0.5, z);
        for (int up = 0; up < 2; up++) { // inside a block: climb out of it
            if (mc.level.getBlockState(at).getCollisionShape(mc.level, at).isEmpty()) break;
            at = at.above();
        }
        for (int i = 0; i < 4; i++, at = at.below()) {
            var state = mc.level.getBlockState(at);
            var shape = state.getCollisionShape(mc.level, at);
            if (!shape.isEmpty()) return at.getY() + shape.max(Direction.Axis.Y);
        }
        return Double.NaN;
    }

    private static int index(String kind) {
        return switch (kind) {
            case CHARGER -> 0;
            case STAND -> 1;
            case ROUTER -> 2;
            default -> 3;
        };
    }

    /** Takes a thing up again; only from nearby, as one has to walk there. */
    public static boolean pickUp(String kind) {
        Minecraft mc = Minecraft.getInstance();
        Placed d = mc.player == null ? null : own(mc, kind);
        if (d == null) return false;
        if (distance(mc, d) > REACH) {
            say("uphone.devices.too_far", (int) Math.ceil(distance(mc, d)));
            return false;
        }
        if (kind.equals(STAND)) PhoneConfig.get().docked = false;
        PhoneConfig.get().placed.remove(d);
        PhoneConfig.get().save();
        Phone.sound(SoundEvents.COPPER_BREAK, 1f, 0.8f);
        dev.vlads.uphone.apps.DeviceShare.changed();
        return true;
    }

    /** Which look is chosen for the next one of this kind (the fourth number is the power bank). */
    public static int look(String kind) {
        return PhoneConfig.get().pick[index(kind)];
    }

    public static void nextLook(String kind) {
        int[] pick = PhoneConfig.get().pick;
        pick[index(kind)] = (pick[index(kind)] + 1) % LOOKS.length;
        PhoneConfig.get().save();
    }

    public static Identifier picture(String kind, int look) {
        return UPhone.id("textures/device/" + kind + "_" + LOOKS[Math.floorMod(look, LOOKS.length)] + "_small.png");
    }

    // ---- the power bank ----

    public static boolean hasBank() {
        return PhoneConfig.get().bank >= 0;
    }

    /** The bank is taken from, or put back in, the drawer: what it holds goes with it. */
    public static void toggleBank() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.bank >= 0) {
            cfg.bank = -1;
            cfg.bankCharge = 0;
        } else {
            cfg.bank = cfg.pick[3];
            cfg.bankCharge = 0; // a new one comes empty and is filled at a charger
        }
        cfg.save();
    }

    public static void nextBank() {
        int[] pick = PhoneConfig.get().pick;
        pick[3] = (pick[3] + 1) % LOOKS.length;
        PhoneConfig.get().save();
    }

    /** Percent of the bank that is full, 0..100. */
    public static int bankPercent() {
        PhoneConfig cfg = PhoneConfig.get();
        return cfg.bank < 0 ? 0 : Math.round(100 * cfg.bankCharge / BANK_SIZE[cfg.bank]);
    }

    // ---- the stand ----

    public static boolean docked() {
        return PhoneConfig.get().docked;
    }

    /** Whether the stand is near enough, and in plain sight, to put the phone on. */
    public static boolean standNear() {
        Minecraft mc = Minecraft.getInstance();
        Placed d = mc.player == null ? null : own(mc, STAND);
        return d != null && distance(mc, d) <= WIRE_RANGE && standSeen;
    }

    /**
     * Whether nothing solid lies between the player and a thing put down: a ray from just above the thing (it stands on
     * the top of the floor) to the player's chest, along the shapes that stop a player.
     */
    private static boolean seen(Minecraft mc, Placed d) {
        Vec3 from = new Vec3(d.x, d.y + 0.2, d.z);
        Vec3 to = mc.player.position().add(0, mc.player.getBbHeight() * 0.55, 0);
        return mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player))
                .getType() == HitResult.Type.MISS;
    }

    /** The phone is laid on the stand: it is put away, and charges there. The stand wins: a cable comes out. */
    public static void dock() {
        Minecraft mc = Minecraft.getInstance();
        Placed stand = mc.player == null ? null : own(mc, STAND);
        if (stand == null || distance(mc, stand) > WIRE_RANGE || !(standSeen = seen(mc, stand)) || Popsocket.has()) return;
        PhoneConfig cfg = PhoneConfig.get();
        unplug(true);
        cfg.docked = true;
        standBlocked = 0;
        cfg.save();
        Phone.INSTANCE.putAway();
        Phone.sound(SoundEvents.AMETHYST_BLOCK_CHIME, 1.6f, 0.7f);
        dev.vlads.uphone.apps.DeviceShare.changed();
    }

    /** The phone is taken off the stand again. */
    public static void undock() {
        PhoneConfig cfg = PhoneConfig.get();
        if (!cfg.docked) return;
        cfg.docked = false;
        cfg.save();
        dev.vlads.uphone.apps.DeviceShare.changed();
    }

    /** The cable comes out, with a click when {@code click}. The friends are told. */
    private static void unplug(boolean click) {
        if (!plugged) return;
        plugged = false;
        cableBlocked = 0;
        if (click) Phone.sound(SoundEvents.LEVER_CLICK, 0.8f, 0.6f);
        dev.vlads.uphone.apps.DeviceShare.changed();
    }

    // ---- what they give the battery ----

    /** A cable is in, or the phone lies on a stand, or a power bank is feeding it. */
    public static boolean powered() {
        return plugged || PhoneConfig.get().docked || feeding;
    }

    /** By cable. */
    public static boolean plugged() {
        return plugged;
    }

    /** On the cable or the stand, the quick ways. */
    public static boolean fast() {
        return plugged || PhoneConfig.get().docked;
    }

    /**
     * The percent the phone gains this tick, and what the bank gives or takes meanwhile. Called once a tick by the
     * battery with the charge it has now.
     */
    public static float gain(float charge) {
        PhoneConfig cfg = PhoneConfig.get();
        float gain = 0;
        feeding = false;
        if (plugged && !cfg.docked) { // one place charges it at a time
            Placed d = own(Minecraft.getInstance(), CHARGER);
            if (d != null) {
                gain += CABLE * CABLE_SPEED[Math.floorMod(d.model, 3)];
                if (cfg.bank >= 0) cfg.bankCharge = Math.min(BANK_SIZE[cfg.bank], cfg.bankCharge + BANK_FILL); // only a charger fills it
            }
        }
        if (cfg.docked) gain += STAND_RATE;
        if (!plugged && !cfg.docked && cfg.bank >= 0 && cfg.bankCharge > 0 && charge < 100) {
            float give = Math.min(BANK_RATE, cfg.bankCharge);
            cfg.bankCharge -= give;
            gain += give;
            feeding = true;
        }
        return gain;
    }

    // ---- every tick ----

    public static void tick(Minecraft mc) {
        PhoneConfig cfg = PhoneConfig.get();
        if (mc.player == null || mc.level == null) {
            plugged = false;
            feeding = false;
            cableBlocked = standBlocked = 0;
            return;
        }
        long now = System.currentTimeMillis();
        FRIENDS.values().removeIf(r -> now - r.at > STALE_MS);
        if (mc.level.getGameTime() % 200 == 0 && cfg.friendRouters.removeIf(d -> now - d.at > ROUTER_KEEP_MS)) cfg.save();
        Placed charger = own(mc, CHARGER), stand = own(mc, STAND);
        boolean look = mc.level.getGameTime() % SIGHT_EVERY == 0;
        if (look) standSeen = stand == null || distance(mc, stand) > WIRE_RANGE || seen(mc, stand);
        // The stand first: it wins over the cable, so the two never fight over the phone.
        if (cfg.docked) {
            standBlocked = look && !standSeen ? standBlocked + 1 : look ? 0 : standBlocked;
            if (stand == null || distance(mc, stand) > WIRE_RANGE || standBlocked >= SIGHT_LOST) {
                cfg.docked = false;
                cfg.save();
                Phone.sound(SoundEvents.LEVER_CLICK, 0.8f, 0.6f);
                dev.vlads.uphone.apps.DeviceShare.changed();
            } else {
                unplug(true);
                if (Phone.INSTANCE.isOut()) Phone.INSTANCE.putAway();
            }
        } else {
            standBlocked = 0;
        }
        if (charger == null || cfg.docked) {
            unplug(false);
        } else {
            double d = distance(mc, charger);
            if (plugged) {
                if (d > WIRE_RANGE) {
                    unplug(true);
                } else if (look) {
                    cableBlocked = seen(mc, charger) ? 0 : cableBlocked + 1;
                    if (cableBlocked >= SIGHT_LOST) unplug(true); // a wall came between: the cable is not through it
                }
            } else if (look && d <= WIRE_BACK && seen(mc, charger)) {
                plugged = true;
                cableBlocked = 0;
                Phone.sound(SoundEvents.LEVER_CLICK, 1.5f, 0.6f);
                dev.vlads.uphone.apps.DeviceShare.changed();
            }
        }
    }

    /** Routers of others that are kept: names cost a server nothing, and each is written to the settings. */
    private static final int MAX_FRIEND_ROUTERS = 64;

    /** A friend's frame: their charger and stand and the router in it. */
    public static void heard(String nick, List<Placed> devs, int percent, boolean docked, boolean plugged) {
        long now = System.currentTimeMillis();
        PhoneConfig cfg = PhoneConfig.get();
        List<Placed> routers = new ArrayList<>();
        List<Placed> others = new ArrayList<>();
        for (Placed d : devs) {
            d.owner = nick;
            d.at = now;
            (d.kind.equals(ROUTER) ? routers : others).add(d);
        }
        String key = nick.toLowerCase(Locale.ROOT);
        if (others.isEmpty()) FRIENDS.remove(key);
        else FRIENDS.put(key, new Remote(others, percent, docked, plugged, now));
        // A game server that carries the phone speaks of its own world only: routers kept for others stay.
        String here = dev.vlads.uphone.net.Relay.game() ? server(Minecraft.getInstance()) : null;
        if (here != null) routers.removeIf(d -> !d.server.equals(here));
        boolean had = cfg.friendRouters.removeIf(d -> d.owner.equalsIgnoreCase(nick) && (here == null || d.server.equals(here)));
        cfg.friendRouters.addAll(routers);
        while (cfg.friendRouters.size() > MAX_FRIEND_ROUTERS) cfg.friendRouters.removeFirst(); // the one heard of longest ago
        if (had || !routers.isEmpty()) cfg.save();
    }

    /** A friend stopped sharing: what they showed goes. */
    public static void forget(String nick) {
        FRIENDS.remove(nick.toLowerCase(Locale.ROOT));
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.friendRouters.removeIf(d -> d.owner.equalsIgnoreCase(nick))) cfg.save();
    }

    // ---- drawing in the world ----

    /** The meshes' extra points: where the cable leaves a charger, and the stand's phone. */
    private record Anchors(Map<String, float[]> wire, Map<String, float[]> phone, Map<String, Float> tilt) {
    }

    private static Anchors anchors() {
        if (anchors != null) return anchors;
        Map<String, float[]> wire = new HashMap<>(), phone = new HashMap<>();
        Map<String, Float> tilt = new HashMap<>();
        try {
            var resource = Minecraft.getInstance().getResourceManager().getResource(UPhone.id("devices/anchors.json"));
            if (resource.isPresent()) {
                try (InputStream in = resource.get().open()) {
                    JsonObject all = JsonParser.parseString(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                            .getAsJsonObject().getAsJsonObject("devices");
                    for (var e : all.entrySet()) {
                        JsonObject o = e.getValue().getAsJsonObject();
                        if (o.has("wire")) wire.put(e.getKey(), point(o.getAsJsonArray("wire")));
                        if (o.has("phone")) phone.put(e.getKey(), point(o.getAsJsonArray("phone")));
                        if (o.has("tilt")) tilt.put(e.getKey(), o.get("tilt").getAsFloat());
                    }
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not read the anchors of the devices", e);
        }
        return anchors = new Anchors(wire, phone, tilt);
    }

    private static float[] point(com.google.gson.JsonArray a) {
        return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
    }

    private static String file(Placed d) {
        return d.kind + "_" + LOOKS[Math.floorMod(d.model, 3)];
    }

    /** Every client frame: submits what stands in the world. */
    public static void collect(LevelRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        PhoneConfig cfg = PhoneConfig.get();
        String server = server(mc), dim = dim(mc);
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        PoseStack pose = ctx.poseStack();
        SubmitNodeCollector out = ctx.submitNodeCollector();
        String me = mc.player.getGameProfile().name();
        for (Placed d : cfg.placed) {
            if (d.server.equals(server) && d.dim.equals(dim)) {
                draw(mc, pose, out, eye, d, me, cfg.docked && d.kind.equals(STAND), Math.round(Battery.level()),
                        plugged && d.kind.equals(CHARGER));
            }
        }
        for (Placed d : cfg.friendRouters) {
            if (d.server.equals(server) && d.dim.equals(dim)) draw(mc, pose, out, eye, d, d.owner, false, 0, false);
        }
        for (Map.Entry<String, Remote> e : FRIENDS.entrySet()) {
            for (Placed d : e.getValue().devs()) {
                if (!d.server.equals(server) || !d.dim.equals(dim)) continue;
                draw(mc, pose, out, eye, d, d.owner, e.getValue().docked() && d.kind.equals(STAND), e.getValue().percent(),
                        e.getValue().plugged() && d.kind.equals(CHARGER));
            }
        }
    }

    private static void draw(Minecraft mc, PoseStack pose, SubmitNodeCollector out, Vec3 eye, Placed d, String owner,
                             boolean lying, int percent, boolean cable) {
        if (eye.distanceToSqr(d.x, d.y, d.z) > 80 * 80) return;
        int light = LightCoordsUtil.getLightCoords(mc.level, BlockPos.containing(d.x, d.y + 0.1, d.z));
        String name = file(d);
        pose.pushPose();
        pose.translate(d.x - eye.x, d.y - eye.y, d.z - eye.z);
        pose.rotateDegrees(Axis.YP, d.yaw);
        var body = PhoneMesh.load("devices/" + name);
        var lamps = PhoneMesh.load("devices/" + name + "_lights");
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(PhoneMesh.WHITE), (at, vc) ->
                PhoneMesh.mesh(vc, at, light, OverlayTexture.NO_OVERLAY, body, 0, 0, UNIT, UNIT, UNIT));
        boolean lit = d.kind.equals(ROUTER) || d.kind.equals(STAND) && lying || d.kind.equals(CHARGER) && cable;
        if (lit) {
            out.submitCustomGeometry(pose, RenderTypes.entityCutout(PhoneMesh.WHITE), (at, vc) ->
                    PhoneMesh.mesh(vc, at, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, lamps, 0, 0, UNIT, UNIT, UNIT));
        }
        if (lying) lyingPhone(pose, out, d, owner, percent, light);
        pose.popPose();
        if (cable) wire(mc, pose, out, eye, d, owner, light);
    }

    /** The phone on the stand, its screen showing the charge. */
    private static void lyingPhone(PoseStack pose, SubmitNodeCollector out, Placed d, String owner, int percent, int light) {
        Minecraft mc = Minecraft.getInstance();
        float[] at = anchors().phone().get(file(d));
        if (at == null) return;
        boolean mine = owner.equalsIgnoreCase(mc.player.getGameProfile().name());
        PhoneModel make = PhoneModel.UPHONE;
        int color = 0;
        PhoneStyle style = PhoneStyle.PLAIN;
        if (mine) {
            make = PhoneModel.values()[Math.floorMod(PhoneConfig.get().model, PhoneModel.values().length)];
            color = Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length);
            style = PhoneStyle.own();
        } else {
            int look = Messenger.phoneLook(owner);
            if (look >= 0) {
                make = PhoneModel.values()[Math.floorMod(look / 10, PhoneModel.values().length)];
                color = Math.floorMod(look % 10, PhoneModel.COLORS.length);
            }
        }
        float tilt = anchors().tilt().getOrDefault(file(d), 0f);
        pose.pushPose();
        pose.translate(at[0] / 160, at[1] / 160, at[2] / 160);
        pose.rotateDegrees(Axis.XP, -(90 - tilt));
        float s = 0.9f * 11f / 16 / make.bodyH();
        pose.scale(s, s, s);
        pose.translate(0, make.bodyH() / 2f, PhoneMesh.THICK / 2);
        PhoneMesh.submit(pose, out, make, PhoneModel.COLORS[color], null, style, -1, 0, 0, null, light);
        float w = make.screenW();
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(PhoneMesh.WHITE),
                (pa, vc) -> percentOnScreen(vc, pa, percent, w, PhoneMesh.THICK / 2 + 1f));
        pose.popPose();
    }

    private static final String[] GLYPHS = {"111101101101111", "010110010010111", "111001111100111", "111001111001111",
            "101101111001001", "111100111001111", "111100111101111", "111001010010010", "111101111101111", "111101111001111"};
    private static final String PERCENT = "101001010100101";

    /** The charge as big pixels on the dark glass, and a bar under it. */
    private static void percentOnScreen(VertexConsumer vc, com.mojang.blaze3d.vertex.PoseStack.Pose at, int percent,
                                        float width, float z) {
        String text = Math.max(0, Math.min(100, percent)) + "%";
        float cell = Math.min(16, (width - 30) / (text.length() * 4 - 1));
        float x0 = -(text.length() * 4 - 1) * cell / 2, y0 = cell * 2.5f;
        for (int c = 0; c < text.length(); c++) {
            String g = text.charAt(c) == '%' ? PERCENT : GLYPHS[text.charAt(c) - '0'];
            for (int i = 0; i < 15; i++) {
                if (g.charAt(i) != '1') continue;
                float x = x0 + (c * 4 + i % 3) * cell, y = y0 - (i / 3) * cell;
                quad(vc, at, x, y - cell, x + cell, y, z, 0xFF34C759);
            }
        }
        float bar = width * 0.6f, fill = bar * Math.max(0, Math.min(100, percent)) / 100;
        quad(vc, at, -bar / 2, -cell * 2.2f, bar / 2, -cell * 2.2f + 8, z, 0xFF2A2F36);
        if (fill > 0) quad(vc, at, -bar / 2, -cell * 2.2f, -bar / 2 + fill, -cell * 2.2f + 8, z + 0.1f, 0xFF34C759);
    }

    private static void quad(VertexConsumer vc, com.mojang.blaze3d.vertex.PoseStack.Pose at, float x0, float y0, float x1,
                             float y1, float z, int color) {
        float[][] c = {{x0, y0}, {x1, y0}, {x1, y1}, {x0, y1}};
        for (float[] p : c) {
            vc.addVertex(at, p[0], p[1], z).setColor(color).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightCoordsUtil.FULL_BRIGHT).setNormal(at, 0, 0, 1);
        }
    }

    // ---- the cable ----

    /** Where the phone's bottom end is for this player, in the world: in the left hand, or at the hip when put away. */
    private static Vec3 plugAt(Player p, boolean out) {
        double yaw = Math.toRadians(p.yBodyRot);
        Vec3 front = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw)), left = new Vec3(Math.cos(yaw), 0, Math.sin(yaw));
        return out ? p.position().add(left.scale(0.32)).add(front.scale(0.34)).add(0, 0.95, 0)
                : p.position().add(left.scale(0.3)).add(front.scale(0.05)).add(0, 0.75, 0);
    }

    private static void wire(Minecraft mc, PoseStack pose, SubmitNodeCollector out, Vec3 eye, Placed d, String owner, int light) {
        Player holder = null;
        for (Player p : mc.level.players()) {
            if (p.getGameProfile().name().equalsIgnoreCase(owner)) holder = p;
        }
        if (holder == null) return;
        boolean mine = holder == mc.player;
        Vec3 end = plugAt(holder, mine ? Phone.INSTANCE.isOut() : true).subtract(0, 0.1125, 0); // the wire meets the plug's tail
        float[] a = anchors().wire().get(file(d));
        if (a == null) return;
        Vector3f start = new Vector3f(a[0] / 160, a[1] / 160, a[2] / 160).rotateY((float) Math.toRadians(d.yaw));
        Vec3 from = new Vec3(d.x + start.x, d.y + start.y, d.z + start.z);
        double length = from.distanceTo(end);
        int steps = 14;
        Vector3f[] line = new Vector3f[steps + 1];
        for (int i = 0; i <= steps; i++) {
            float t = (float) i / steps;
            double sag = Math.min(0.5, length * 0.12) * 4 * t * (1 - t);
            line[i] = new Vector3f((float) (from.x + (end.x - from.x) * t - eye.x),
                    (float) (from.y + (end.y - from.y) * t - sag - eye.y), (float) (from.z + (end.z - from.z) * t - eye.z));
        }
        pose.pushPose();
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(PhoneMesh.WHITE), (at, vc) -> {
            for (int i = 1; i < line.length; i++) tube(vc, at, light, line[i - 1], line[i]);
        });
        // The plug, upright where the phone is.
        Vec3 plug = end.add(0, 0.1125, 0);
        pose.translate(plug.x - eye.x, plug.y - eye.y, plug.z - eye.z);
        pose.rotateDegrees(Axis.YP, 180 - holder.yBodyRot);
        String plugFile = "devices/plug_" + LOOKS[Math.floorMod(d.model, 3)];
        var body = PhoneMesh.load(plugFile);
        var lamps = PhoneMesh.load(plugFile + "_lights");
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(PhoneMesh.WHITE), (at, vc) -> {
            PhoneMesh.mesh(vc, at, light, OverlayTexture.NO_OVERLAY, body, 0, 0, UNIT, UNIT, UNIT);
            PhoneMesh.mesh(vc, at, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, lamps, 0, 0, UNIT, UNIT, UNIT);
        });
        pose.popPose();
    }

    private static final float WIRE_R = 0.011f;
    private static final int TEAL = 0xFF14B8A2;

    /** A thin square rod from a to b (camera-relative points). */
    private static void tube(VertexConsumer vc, com.mojang.blaze3d.vertex.PoseStack.Pose at, int light, Vector3f a, Vector3f b) {
        Vector3f along = new Vector3f(b).sub(a);
        if (along.lengthSquared() < 1e-8f) return;
        along.normalize();
        Vector3f side = new Vector3f(along).cross(Math.abs(along.y) < 0.9f ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0)).normalize();
        Vector3f other = new Vector3f(along).cross(side);
        Vector3f[] around = {side, other, new Vector3f(side).negate(), new Vector3f(other).negate()};
        for (int i = 0; i < 4; i++) {
            Vector3f u = around[i], v = around[(i + 1) % 4], n = new Vector3f(u).add(v).normalize();
            corner(vc, at, light, a, u, n);
            corner(vc, at, light, b, u, n);
            corner(vc, at, light, b, v, n);
            corner(vc, at, light, a, v, n);
        }
    }

    private static void corner(VertexConsumer vc, com.mojang.blaze3d.vertex.PoseStack.Pose at, int light, Vector3f p, Vector3f off, Vector3f n) {
        vc.addVertex(at, p.x + off.x * WIRE_R, p.y + off.y * WIRE_R, p.z + off.z * WIRE_R).setColor(TEAL).setUv(0.5f, 0.5f)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(at, n.x, n.y, n.z);
    }
}
