package dev.vlads.uphone.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.apps.HomeShare;
import dev.vlads.uphone.apps.PopShare;
import dev.vlads.uphone.net.Locations;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.video.LiveTexture;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The phone stuck on a wall, for filming. It is a client-side thing like {@link Devices}: no entity, only a place (the
 * block, its side, the spot on it) that is drawn with the world. Its display shows what the owner does on it: the owner
 * uses the phone as ever (the touch mode on the HUD) and every frame of that is cut from the screen and sent to the
 * players with the mod nearby ({@link PopShare}), who draw it on the wall too.
 *
 * <p>Only the owner can touch it, and that is not a check that could be got round: a viewer's copy is only a place and
 * a picture, and nothing a viewer does goes anywhere. The owner touches it by looking at it from within
 * {@link #USE_RANGE} blocks and pressing the cursor key; the phone is then out ({@link #using}) but not in the hand,
 * so the others see it on the wall alone. A viewer's mount is forgotten after {@link #STALE_MS} without word, when its
 * owner goes offline, or when the wall behind it is gone. The owner's own is forgotten on leaving the world or the
 * dimension: the phone is then back in the pocket.
 */
public final class Popsocket {
    /** How tall the phone is on the wall, in blocks; the width follows from the make. */
    private static final float HEIGHT = 0.75f;
    /** Looking at it from this far, the owner can take hold of it; walking this far from it lets it go again. */
    /** Used and taken off from about a block away (the ray from the eye to the glass); let go beyond {@link #LET_GO}. REACH is how far a spot is chosen. */
    public static final double USE_RANGE = 1.5, LET_GO = 2.5, REACH = 5.0;
    public static final long STALE_MS = 45_000;
    /** Held: the crosshair may stray this far from the glass (as a share of it, and in blocks from it) before it is let go. */
    private static final double HOLD_GROW = 1.35, HOLD_RANGE = 2.0;
    private static final int GRACE_TICKS = 12;
    private static boolean pressed, wasDown;
    private static int lost;
    private static final int MAX_SEEN = 16;
    private static final Identifier SCREEN = UPhone.id("textures/item/screen.png");
    private static final java.util.concurrent.atomic.AtomicInteger TEXTURES = new java.util.concurrent.atomic.AtomicInteger();

    /** A phone on a wall, the owner's or a viewer's copy of another's. */
    public static final class Mount {
        public final String owner, server, dim;
        public final BlockPos block;
        public final Direction face;
        /** The middle of the phone on the wall, on the plane of the face. */
        public final double x, y, z;
        public int make, color;
        public PhoneStyle style = PhoneStyle.PLAIN;
        public long heardAt;
        public final LiveTexture screen = new LiveTexture(UPhone.id("popsocket_" + TEXTURES.getAndIncrement()));

        public Mount(String owner, String server, String dim, BlockPos block, Direction face, double x, double y, double z) {
            this.owner = owner;
            this.server = server;
            this.dim = dim;
            this.block = block;
            this.face = face;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        PhoneModel model() {
            PhoneModel m = PhoneModel.values()[Math.floorMod(make, PhoneModel.values().length)];
            return m == PhoneModel.DUO ? PhoneModel.UPHONE : m; // the Duo's two screens are not for the wall
        }

        float scale() {
            return HEIGHT / model().bodyH();
        }

        Vec3 center() {
            return new Vec3(x, y, z);
        }
    }

    private static Mount own;
    private static boolean using;
    private static boolean placing;
    /** Set while the owner's own code takes the phone out to use it: any other taking out is refused. */
    private static boolean entering;
    private static final Map<String, Mount> SEEN = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Mount> eldest) {
            if (size() <= MAX_SEEN) return false;
            eldest.getValue().screen.clear();
            return true;
        }
    };

    private Popsocket() {
    }

    // ---- state ----

    public static boolean has() {
        return own != null;
    }

    public static Mount own() {
        return own;
    }

    /** The owner is using it now: the phone is out, but the others see it on the wall, not in a hand. */
    public static boolean using() {
        return own != null && using;
    }

    /** Taking the phone out of the pocket is refused while it is on the wall, unless the owner is going to use it. */
    public static boolean blocksTakeOut() {
        return own != null && !entering;
    }

    public static Mount seen(String nick) {
        return SEEN.get(nick.toLowerCase(Locale.ROOT));
    }

    /** Every phone of others that is known, for tests. */
    public static int seenCount() {
        return SEEN.size();
    }

    private static void say(String key, Object... args) {
        Minecraft.getInstance().gui.hud.setOverlayMessage(Component.translatable(key, args), false);
    }

    private static String dim(Minecraft mc) {
        return mc.level.dimension().identifier().getPath();
    }

    // ---- who may touch ----

    /**
     * Whether that player may touch the mount: only its owner, and only a mount of this player's own, never a copy of
     * another's. Nothing a viewer does reaches the owner's phone; this is the one door, and it is shut for them.
     */
    public static boolean canTouch(Mount m, String who) {
        return m != null && m == own && m.owner.equalsIgnoreCase(who);
    }

    // ---- putting it up and taking it down ----

    /** A place on a wall that the crosshair is on: the block, its side and the spot. */
    private record Spot(BlockPos block, Direction face, double x, double y, double z) {
    }

    /** The player is choosing where to stick it: a white phone follows the crosshair. */
    public static boolean placing() {
        return placing;
    }

    /** The mount key: start choosing a place, stick it where the white phone is, or take it down into the pocket. */
    public static void toggle() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        if (own != null) {
            remove(false);
        } else if (placing) {
            confirm(mc);
        } else if (dev.vlads.uphone.net.Banned.on()) {
            dev.vlads.uphone.net.Banned.tell();
        } else {
            placing = true;
            say("uphone.popsocket.placing");
        }
    }

    public static void cancelPlacing() {
        placing = false;
    }

    /** The left click while choosing sticks it, and is not a blow at the wall. True: the click is used up. */
    public static boolean attackClick() {
        Minecraft mc = Minecraft.getInstance();
        if (using) return fingerDown(); // the finger, not a blow at the wall
        if (!placing || mc.player == null || mc.level == null) return false;
        confirm(mc);
        return true;
    }

    /** Where the crosshair is on a wall that can hold a phone, or null; with {@code tell}, says why not. */
    private static Spot target(Minecraft mc, boolean tell) {
        HitResult hit = mc.player.pick(REACH, 1f, false);
        if (!(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) {
            if (tell) say("uphone.popsocket.aim");
            return null;
        }
        Direction face = block.getDirection();
        BlockPos pos = block.getBlockPos();
        if (face.getAxis() == Direction.Axis.Y || !mc.level.getBlockState(pos).isFaceSturdy(mc.level, pos, face)) {
            if (tell) say("uphone.popsocket.wall");
            return null;
        }
        Vec3 at = block.getLocation();
        double step = 1 / 16.0; // the spot is snapped to the sixteenths of a block
        return new Spot(pos.immutable(), face, face.getAxis() == Direction.Axis.X ? at.x : Math.round(at.x / step) * step,
                Math.round(at.y / step) * step, face.getAxis() == Direction.Axis.Z ? at.z : Math.round(at.z / step) * step);
    }

    private static void confirm(Minecraft mc) {
        Spot spot = target(mc, true);
        if (spot == null) return; // still choosing
        placing = false;
        PhoneModel make = Phone.INSTANCE.model();
        if (Phone.INSTANCE.isOut()) Phone.INSTANCE.putAway();
        Devices.undock(); // the phone is in one place at a time
        Mount m = new Mount(mc.player.getGameProfile().name(), Locations.server(mc), dim(mc), spot.block(), spot.face(),
                spot.x(), spot.y(), spot.z());
        m.make = make.ordinal();
        m.color = Math.floorMod(PhoneConfig.get().color, PhoneModel.COLORS.length);
        m.style = PhoneStyle.own();
        m.heardAt = System.currentTimeMillis();
        own = m;
        using = false;
        Phone.sound(SoundEvents.COPPER_PLACE, 1f, 1.2f);
        PopShare.changed();
    }

    /**
     * The phone comes off the wall. {@code intoHand}: the owner takes it out to use it in the hand; else it goes to the
     * pocket. The friends nearby are told.
     */
    public static void remove(boolean intoHand) {
        if (own == null) return;
        Phone phone = Phone.INSTANCE;
        boolean wasUsing = using;
        Mount gone = own;
        own = null;
        using = false;
        PopShare.removed(gone);
        gone.screen.clear();
        Phone.sound(SoundEvents.COPPER_BREAK, 1f, 1.2f);
        if (intoHand) {
            if (!wasUsing || !phone.isOut()) phone.takeOut();
        } else if (phone.isOut()) {
            phone.putAway();
        }
    }

    /** The owner reaches for it with the cursor key: used if it is looked at, let go if it is being used. */
    public static void touchKey() {
        Minecraft mc = Minecraft.getInstance();
        if (own == null || mc.player == null) return;
        if (!using && !aimedAt(own, USE_RANGE)) {
            say("uphone.popsocket.look");
            return;
        }
        startUsing(mc);
        if (using) Phone.INSTANCE.touch(true); // the overlay with a free cursor and the keyboard, for writing
    }

    /** The phone is taken in hand at the wall: only its owner, and only looking at it. */
    private static void startUsing(Minecraft mc) {
        if (using || own == null || !canTouch(own, mc.player.getGameProfile().name())) return;
        if (dev.vlads.uphone.net.Banned.on()) return;
        entering = true;
        try {
            using = true;
            lost = 0;
            pressed = wasDown = false;
            Phone.INSTANCE.takeOut();
            Phone.INSTANCE.wallTouch(true);
        } finally {
            entering = false;
        }
        if (!Phone.INSTANCE.isOut()) using = false; // refused
    }

    /** Called before the game's own keys are read: while the phone is touched, the left button is the finger, not a blow. */
    public static void startTick(Minecraft mc) {
        if (using && mc.player != null) mc.options.keyAttack.setDown(false);
    }

    /** The left click is used up while the phone is touched. */
    private static boolean fingerDown() {
        return using;
    }

    /** The middle of the phone and its height on the screen, in GUI units, for the phone drawn over it; null if unseen. */
    static float[] hudRect(int gw, int gh) {
        if (own == null) return null;
        Vec3 n = own.face.getUnitVec3(), c = own.center().add(n.scale(0.03));
        double half = HEIGHT / 2.0;
        float[] top = dev.vlads.uphone.video.Masks.toGui(c.add(0, half, 0), gw, gh), bottom = dev.vlads.uphone.video.Masks.toGui(c.add(0, -half, 0), gw, gh);
        if (top == null || bottom == null) return null;
        return new float[]{(top[0] + bottom[0]) / 2, (top[1] + bottom[1]) / 2, Math.abs(bottom[1] - top[1])};
    }

    /** Every tick at the wall: takes hold when looked at from close, lets go when not, and turns the crosshair into a finger. */
    private static void wall(Minecraft mc) {
        Phone p = Phone.INSTANCE;
        boolean free = mc.gui.screen() == null; // looking about: the crosshair is the cursor
        boolean over = aimedAt(own, using ? HOLD_RANGE : USE_RANGE, using ? HOLD_GROW : 1.0);
        if (!using) {
            if (free && over) startUsing(mc);
            return;
        }
        if (!free) return; // the overlay is up
        lost = over || pressed ? 0 : lost + 1;
        if (lost > GRACE_TICKS) {
            stopUsing();
            return;
        }
        if (p.typing()) { // a box wants the keyboard: the overlay, with the phone where it is
            p.touch(true);
            return;
        }
        if (!p.touching() && p.isOut() && over) p.wallTouch(true); // back from the overlay
        double gx = mc.getWindow().getGuiScaledWidth() / 2.0, gy = mc.getWindow().getGuiScaledHeight() / 2.0;
        p.setMouse(gx, gy);
        boolean down = mc.mouseHandler.isLeftPressed();
        if (down && !wasDown && p.onPhone(gx, gy)) {
            pressed = true;
            p.mouseDown(p.lx(gx), p.ly(gy));
            Selectable box = Selectable.ACTIVE[0]; // after the app has had the click: it may have given a box the keyboard
            if (box != null) box.press(gx, gy, false);
        } else if (down && pressed) {
            p.mouseDrag(p.lx(gx), p.ly(gy));
        }
        if (!down && pressed) {
            pressed = false;
            p.mouseDrag(p.lx(gx), p.ly(gy));
            p.mouseUp();
        }
        wasDown = down;
    }

    /** The open key while it is on the wall: taken off into the hand if looked at or in use, else a word. */
    public static void openKey() {
        Minecraft mc = Minecraft.getInstance();
        if (own == null || mc.player == null) return;
        if (using || aimedAt(own, USE_RANGE)) {
            remove(true);
        } else {
            say("uphone.popsocket.hint");
        }
    }

    private static void stopUsing() {
        using = false;
        if (pressed) {
            pressed = false;
            Phone.INSTANCE.mouseUp();
        }
        wasDown = false;
        if (Phone.INSTANCE.isOut()) Phone.INSTANCE.putAway();
    }

    // ---- looking at it ----

    /**
     * Whether the player's crosshair is on the glass of that mount, within {@code reach} blocks, with nothing solid in
     * the way. The ray is cut to the plane of the phone, whose sides are the body's.
     */
    public static boolean aimedAt(Mount m, double reach) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return false;
        return aimedAt(m, mc.player.getEyePosition(), mc.player.getLookAngle(), reach);
    }

    static boolean aimedAt(Mount m, Vec3 eye, Vec3 look, double reach) {
        return aimedAt(m, eye, look, reach, 1.0);
    }

    /** @param grow how much larger than the glass the target is taken to be, as a factor */
    static boolean aimedAt(Mount m, double reach, double grow) {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null && aimedAt(m, mc.player.getEyePosition(), mc.player.getLookAngle(), reach, grow);
    }

    static boolean aimedAt(Mount m, Vec3 eye, Vec3 look, double reach, double grow) {
        Vec3 n = m.face.getUnitVec3();
        double facing = n.dot(look);
        if (facing >= -1e-4) return false; // looking along or away from the wall
        double t = n.dot(m.center().subtract(eye)) / facing;
        if (t < 0 || t > reach) return false;
        Vec3 p = eye.add(look.scale(t));
        double theta = Math.toRadians(-m.face.toYRot());
        Vec3 right = new Vec3(Math.cos(theta), 0, -Math.sin(theta));
        Vec3 d = p.subtract(m.center());
        PhoneModel model = m.model();
        float s = m.scale();
        if (Math.abs(d.dot(right)) > model.bodyW() * s / 2 * grow || Math.abs(d.y) > model.bodyH() * s / 2 * grow) return false;
        Minecraft mc = Minecraft.getInstance();
        Vec3 short_ = eye.add(look.scale(Math.max(0, t - 0.05)));
        return mc.level.clip(new ClipContext(eye, short_, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player))
                .getType() == HitResult.Type.MISS;
    }

    // ---- what others have told of theirs ----

    /** A viewer's copy of another player's mount, from {@link PopShare}; one for each player. */
    public static Mount remember(Mount m) {
        String key = m.owner.toLowerCase(Locale.ROOT);
        Mount old = SEEN.get(key);
        if (old != null) {
            // Moved or changed: a new one, but the picture of the display is kept while it is the same phone.
            if (old.block.equals(m.block) && old.face == m.face && old.x == m.x && old.y == m.y && old.z == m.z) {
                old.make = m.make;
                old.color = m.color;
                old.style = m.style;
                old.heardAt = m.heardAt;
                return old;
            }
            old.screen.clear();
        }
        SEEN.put(key, m);
        return m;
    }

    public static void forget(String nick) {
        Mount old = SEEN.remove(nick.toLowerCase(Locale.ROOT));
        if (old != null) old.screen.clear();
    }

    // ---- every tick ----

    public static void tick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            if (own != null) {
                own.screen.clear();
                own = null;
            }
            using = false;
            placing = false;
            clearSeen();
            PopShare.reset();
            return;
        }
        long now = System.currentTimeMillis();
        PhoneConfig cfg = PhoneConfig.get();
        String server = Locations.server(mc), dim = dim(mc);
        if (placing && (mc.gui.screen() != null || own != null)) placing = false; // a menu opened: no longer choosing
        if (own != null) {
            if (!own.server.equals(server) || !own.dim.equals(dim)) { // another world or dimension: it did not come along
                remove(false);
            } else if (mc.level.getGameTime() % 20 == 0 && !stands(mc, own)) {
                say("uphone.popsocket.fell");
                remove(false);
            } else if (using && (!Phone.INSTANCE.isOut() || mc.player.getEyePosition().distanceTo(own.center()) > LET_GO)) {
                stopUsing(); // put away or walked off: back on the wall
            } else if (!placing) {
                wall(mc);
            }
        }
        if (mc.level.getGameTime() % 20 == 0) {
            List<String> gone = new ArrayList<>();
            for (Mount m : SEEN.values()) {
                boolean away = !m.server.equals(server) || !m.dim.equals(dim);
                if (away || now - m.heardAt > STALE_MS || !Messenger.online(m.owner) || Messenger.blocked(m.owner)
                        || cfg.muted.contains(m.owner.toLowerCase(Locale.ROOT)) || !stands(mc, m)) {
                    gone.add(m.owner);
                }
            }
            gone.forEach(Popsocket::forget);
        }
    }

    private static void clearSeen() {
        for (Mount m : SEEN.values()) m.screen.clear();
        SEEN.clear();
    }

    /** The wall behind it is still there; a chunk that is not loaded is taken to be. */
    private static boolean stands(Minecraft mc, Mount m) {
        if (!mc.level.hasChunkAt(m.block)) return true;
        return mc.level.getBlockState(m.block).isFaceSturdy(mc.level, m.block, m.face);
    }

    // ---- drawing ----

    public static void collect(LevelRenderContext ctx) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || own == null && SEEN.isEmpty() && !placing) return;
        String server = Locations.server(mc), dim = dim(mc);
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        PoseStack pose = ctx.poseStack();
        SubmitNodeCollector out = ctx.submitNodeCollector();
        if (placing && own == null) ghost(mc, pose, out, eye);
        // Touched, the phone is drawn over it on the screen, and not in the world: the camera must not see itself in it.
        if (own != null && !using && own.server.equals(server) && own.dim.equals(dim)) draw(mc, pose, out, eye, own, true);
        for (Mount m : SEEN.values()) {
            if (m.server.equals(server) && m.dim.equals(dim)) draw(mc, pose, out, eye, m, false);
        }
    }

    private static void draw(Minecraft mc, PoseStack pose, SubmitNodeCollector out, Vec3 eye, Mount m, boolean mine) {
        if (eye.distanceToSqr(m.x, m.y, m.z) > 64 * 64) return;
        PhoneModel model = m.model();
        // The light of the air in front of the wall: the wall's own block is dark.
        int light = LightCoordsUtil.getLightCoords(mc.level, m.block.relative(m.face));
        PhoneMesh.Picture picture = picture(m, model, mine, (float) model.screenW() / Phone.H);
        submitAt(pose, out, eye, model, m.make, m.color, picture, m.style, light, m.face, m.x, m.y, m.z);
    }

    /** The white phone shown where the crosshair is, before it is stuck: the player moves it about to choose the place. */
    private static void ghost(Minecraft mc, PoseStack pose, SubmitNodeCollector out, Vec3 eye) {
        Spot spot = target(mc, false);
        if (spot == null) return;
        Phone phone = Phone.INSTANCE;
        PhoneModel model = phone.model() == PhoneModel.DUO ? PhoneModel.UPHONE : phone.model();
        submitAt(pose, out, eye, model, model.ordinal(), -1, PhoneMesh.Picture.whole(PhoneMesh.WHITE), PhoneStyle.PLAIN, LightCoordsUtil.FULL_BRIGHT, spot.face(),
                spot.x(), spot.y(), spot.z());
    }

    /** @param color an index of the make's colours, or -1 for all white (the skeleton shown while choosing) */
    private static void submitAt(PoseStack pose, SubmitNodeCollector out, Vec3 eye, PhoneModel model, int make, int color,
                                 PhoneMesh.Picture picture, PhoneStyle style, int light, Direction face, double x, double y, double z) {
        float s = HEIGHT / model.bodyH();
        pose.pushPose();
        pose.translate(x - eye.x, y - eye.y, z - eye.z);
        pose.rotateDegrees(Axis.YP, -face.toYRot()); // the glass faces out of the wall
        pose.translate(0, 0, (PhoneMesh.THICK / 2 + 3.7f) * s); // the back rests on the wall
        pose.scale(s, s, s);
        PhoneMesh.submit(pose, out, model, color < 0 ? 0xFFFFFFFF : PhoneModel.COLORS[Math.floorMod(color, PhoneModel.COLORS.length)],
                picture, style, -1, 0, 0, null, light);
        pose.popPose();
    }

    /** What the display shows: the picture of it, else the owner's home screen, else the plain one. */
    private static PhoneMesh.Picture picture(Mount m, PhoneModel model, boolean mine, float aspect) {
        if (m.screen.ready()) return PhoneMesh.Picture.cover(m.screen.id, m.screen.width(), m.screen.height(), aspect);
        Identifier home = HomeShare.screen(m.owner, model.screenW());
        return home != null ? PhoneMesh.Picture.whole(home) : PhoneMesh.Picture.cover(SCREEN, 100, 217, aspect);
    }
}
