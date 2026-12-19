package dev.vlads.uphone.ui;

import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.player.Player;

import java.util.Random;

/**
 * What the two cat halves do together, once a tick for the player's own phone: they purr, quietly, while the other half is
 * within {@link PhoneStyle#PURR_RANGE} blocks (both phones purr, each from its own speaker, so the pair hear it together).
 * The eyes light up within {@link PhoneStyle#LIT_RANGE} ({@link PhoneStyle#lit()}, drawn with the charm).
 * Nothing is sent: it only looks at who is in the world.
 */
public final class CharmLink {
    private static final SoundEvent PURR = SoundEvent.createVariableRangeEvent(UPhone.id("charm.purr"));
    private static final Random RANDOM = new Random();
    /** A purr lasts a little longer than this (4 s with 0.6 s fades at both ends): the next starts under the end of the last, so it runs on. */
    private static final long PURR_MS = 3400;
    private static long purrAt;
    /** How strongly the other half pulls the own charm, 0 to 1, and to which side of the view it is: -1 left, 1 right. */
    private static float closeness, sideways;

    private CharmLink() {
    }

    /** How much the other half pulls the own charm, 0 for not at all up to 1 beside it. */
    public static float closeness() {
        return closeness;
    }

    /** Which way the other half lies as seen by the player: -1 to the left, 1 to the right. */
    public static float sideways() {
        return sideways;
    }

    public static void tick(Minecraft mc) {
        Player me = mc.player;
        if (me == null || mc.level == null) return;
        PhoneStyle own = PhoneStyle.own();
        PhoneStyle.Charm charm = own.charm();
        if (charm != PhoneStyle.Charm.CAT_LEFT && charm != PhoneStyle.Charm.CAT_RIGHT) {
            closeness = sideways = 0;
            return;
        }
        Player mate = own.mate();
        double far = mate == null ? Double.POSITIVE_INFINITY : mate.distanceTo(me);
        float wantClose = 0, wantSide = 0;
        if (far <= PhoneStyle.PURR_RANGE) {
            wantClose = (float) (1 - far / PhoneStyle.PURR_RANGE);
            // The mate's bearing from where the player looks: the right-hand vector of a player with yaw 0 (facing +z) is -x.
            double yaw = Math.toRadians(me.getYRot()), dx = mate.getX() - me.getX(), dz = mate.getZ() - me.getZ();
            double len = Math.max(0.001, Math.hypot(dx, dz));
            wantSide = (float) ((-Math.cos(yaw) * dx - Math.sin(yaw) * dz) / len);
        }
        // Eased, so the charm leans over and comes back rather than jumping.
        closeness += (wantClose - closeness) * 0.15f;
        sideways += (wantSide - sideways) * 0.2f;
        if (far > PhoneStyle.PURR_RANGE) {
            purrAt = 0; // a fresh start when the pair meet again
        } else if (System.currentTimeMillis() >= purrAt) {
            purrAt = System.currentTimeMillis() + PURR_MS;
            // Muffled and low, as if from a pocket; a little louder the closer the two are.
            Phone.sound(PURR, 0.97f + RANDOM.nextFloat() * 0.06f, 0.1f + 0.25f * (float) (1 - far / PhoneStyle.PURR_RANGE));
        }
    }
}
