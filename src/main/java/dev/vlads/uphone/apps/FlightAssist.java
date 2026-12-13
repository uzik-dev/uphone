package dev.vlads.uphone.apps;

import dev.vlads.uphone.mixin.FireworkRocketAccessor;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The elytra app's help in flight, shown on the screen with the phone away: the angle to hold and when to fire. */
public final class FlightAssist {
    private static FlightRules rules;
    private static int mode;
    private static FlightRules.Advice advice;
    private static boolean wall, roofed, rocketInHand, rocketsLeft;
    private static long toldAt, tickedAt;

    private FlightAssist() {
    }

    /** What is advised now, or null on the ground and with the help off. */
    public static FlightRules.Advice advice() {
        return System.currentTimeMillis() - tickedAt < 500 ? advice : null;
    }

    /** Once a client tick. */
    static void tick(boolean on, int chosen) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!on || player == null || mc.level == null || !player.isFallFlying() || player.isSpectator()) {
            rules = null;
            advice = null;
            return;
        }
        roofed = mc.level.dimensionType().hasCeiling();
        // Under a roof there is no room for the wave.
        int now = roofed && chosen == FlightRules.ECONOMY ? FlightRules.MEDIUM : chosen;
        if (rules == null || mode != now) {
            rules = new FlightRules(now);
            mode = now;
        }
        Vec3 motion = player.getDeltaMovement();
        double speed = motion.horizontalDistance();
        boolean boosting = !mc.level.getEntitiesOfClass(FireworkRocketEntity.class, player.getBoundingBox().inflate(5),
                r -> ((FireworkRocketAccessor) r).uphone$attached() == player).isEmpty();
        boolean fired = advice != null && advice.fire();
        advice = rules.advise(speed, player.getY(), room(player, motion), boosting);
        // Coming down on purpose: no rockets are asked for.
        if (player.getXRot() > 50 && advice.pitch() < 20) advice = new FlightRules.Advice(advice.pitch(), false, advice.climbing());

        Vec3 eye = player.getEyePosition();
        wall = speed > 0.3 && mc.level.clip(new ClipContext(eye, eye.add(motion.scale(25)), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS;
        if (wall) advice = new FlightRules.Advice(-45, advice.fire(), advice.climbing());

        rocketInHand = player.getMainHandItem().is(Items.FIREWORK_ROCKET) || player.getOffhandItem().is(Items.FIREWORK_ROCKET);
        rocketsLeft = player.getInventory().contains(s -> s.is(Items.FIREWORK_ROCKET));
        long time = System.currentTimeMillis();
        tickedAt = time;
        if (advice.fire() && rocketsLeft && (!fired || time - toldAt > 1500)) {
            toldAt = time;
            Phone.sound(SoundEvents.NOTE_BLOCK_PLING.value(), 2f, 0.6f);
        }
    }

    /** Blocks down to the highest ground under the wearer and a little way ahead. */
    private static double room(LocalPlayer player, Vec3 motion) {
        if (roofed) return 1000; // the highest block is the roof
        Vec3 ahead = new Vec3(motion.x, 0, motion.z).normalize();
        double room = 1000;
        for (int far = 0; far <= 60; far += 20) {
            int x = (int) Math.floor(player.getX() + ahead.x * far), z = (int) Math.floor(player.getZ() + ahead.z * far);
            room = Math.min(room, player.getY() - player.level().getHeight(Heightmap.Types.MOTION_BLOCKING, x, z));
        }
        return room;
    }

    public static void hud(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        FlightRules.Advice a = advice();
        if (a == null || mc.player == null || mc.gui.hud.isHidden()) return;
        float cx = g.guiWidth() / 2f, cy = g.guiHeight() / 2f;
        float look = mc.player.getXRot(), off = a.pitch() - look;
        boolean held = Math.abs(off) <= 6;

        // A scale beside the crosshair: the middle is where one looks, the green mark where to look.
        float x = cx + 22;
        Draw.rect(g, x, cy - 30, 1, 60, 0x66FFFFFF);
        Draw.rect(g, x - 2, cy - 0.5f, 5, 1, 0xFFFFFFFF);
        float mark = cy + Math.max(-30, Math.min(30, off * 0.8f));
        Draw.roundRect(g, x - 3, mark - 2.5f, 7, 5, 2, held ? 0xFF34C759 : 0xFFFFD60A);

        String say = I18n.get(held ? "uphone.elytra.hud.hold" : off < 0 ? "uphone.elytra.hud.up" : "uphone.elytra.hud.down",
                angle(a.pitch()));
        pill(g, say, cx, cy + 36, held ? 0xFF7CF09A : 0xFFFFE266);
        String under = wall ? I18n.get("uphone.elytra.hud.wall")
                : !rocketsLeft ? I18n.get("uphone.elytra.hud.no_rockets")
                : a.climbing() ? I18n.get("uphone.elytra.hud.climb")
                : I18n.get("uphone.elytra.mode." + mode);
        pill(g, under, cx, cy + 49, wall || !rocketsLeft ? 0xFFFF8A80 : 0xFFCCCCD2);

        if (a.fire() && rocketsLeft) {
            String fire = I18n.get(rocketInHand ? "uphone.elytra.hud.fire" : "uphone.elytra.hud.take",
                    mc.options.keyUse.getTranslatedKeyMessage().getString());
            float w = Draw.font().width(fire) + 16;
            boolean lit = System.currentTimeMillis() % 500 < 300;
            Draw.roundRect(g, cx - w / 2, cy - 44, w, 16, 8, lit ? 0xF2FF6A00 : 0xCCB84A00);
            Draw.centered(g, fire, cx, cy - 40, 0xFFFFFFFF);
        }
    }

    private static void pill(GuiGraphicsExtractor g, String text, float cx, float y, int color) {
        float w = Draw.font().width(text) + 10;
        Draw.roundRect(g, cx - w / 2, y, w, 12, 6, 0x88000000);
        Draw.centered(g, text, cx, y + 2, color);
    }

    private static String angle(float pitch) {
        int a = Math.round(pitch);
        if (a == 0) return I18n.get("uphone.elytra.hud.level");
        return I18n.get(a < 0 ? "uphone.elytra.hud.above" : "uphone.elytra.hud.below", Math.abs(a));
    }
}
