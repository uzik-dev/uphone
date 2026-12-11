package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;

/**
 * Do not disturb in a fight: while the player is hitting something living or being hit, and for a while after,
 * notification sounds, banners and call ringing are held back. The one check for all of them is {@link #fighting}.
 */
public final class Quiet {
    private static final long AFTER_MS = 8_000;
    private static long until;
    private static boolean missedSound;

    private Quiet() {
    }

    /** True while the phone has to keep quiet. Never with the switch in Settings off. */
    public static boolean fighting() {
        return PhoneConfig.get().combatQuiet && System.currentTimeMillis() < until;
    }

    /** True if a notification sound must not play now; that one was due is remembered. */
    static boolean holdsSound() {
        if (!fighting()) return false;
        missedSound = true;
        return true;
    }

    /** Whether a sound was held back since the last time this was asked. */
    static boolean takeMissedSound() {
        boolean was = missedSound;
        missedSound = false;
        return was;
    }

    /** The game says something was hurt: a blow of the player's, or one the player got from someone living. */
    public static void damaged(LivingEntity hurt, DamageSource source) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || hurt.level() != mc.level) return; // the world's own server has its copy of this
        Entity by = source.getEntity();
        if (by == mc.player && !(hurt instanceof ArmorStand) || hurt == mc.player && by instanceof LivingEntity) {
            until = System.currentTimeMillis() + AFTER_MS;
        }
    }

    /** Every client tick: out of the world there is no fight. */
    public static void tick(Minecraft mc) {
        if (mc.player == null) until = 0;
    }
}
