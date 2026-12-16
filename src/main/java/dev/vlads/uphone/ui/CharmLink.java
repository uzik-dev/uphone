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
    /** A purr lasts a little longer than this: the next starts under the end of the last, so it runs on. */
    private static final long PURR_MS = 1900;
    private static long purrAt;

    private CharmLink() {
    }

    public static void tick(Minecraft mc) {
        Player me = mc.player;
        if (me == null || mc.level == null) return;
        PhoneStyle own = PhoneStyle.own();
        PhoneStyle.Charm charm = own.charm();
        if (charm != PhoneStyle.Charm.CAT_LEFT && charm != PhoneStyle.Charm.CAT_RIGHT) return;
        Player mate = own.mate();
        double far = mate == null ? Double.POSITIVE_INFINITY : mate.distanceTo(me);
        if (far > PhoneStyle.PURR_RANGE) {
            purrAt = 0; // a fresh start when the pair meet again
        } else if (System.currentTimeMillis() >= purrAt) {
            purrAt = System.currentTimeMillis() + PURR_MS;
            // Muffled and low, as if from a pocket; a little louder the closer the two are.
            Phone.sound(PURR, 0.97f + RANDOM.nextFloat() * 0.06f, 0.1f + 0.25f * (float) (1 - far / PhoneStyle.PURR_RANGE));
        }
    }
}
