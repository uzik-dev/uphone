package dev.vlads.uphone.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;

/**
 * The phone's torch. It is light for this player alone: an invisible light block that only this client knows of
 * stands where the player is, and follows. The server never hears of it, so others see nothing.
 */
public final class Torch {
    private static boolean on;
    private static int lit;
    private static BlockPos at;
    private static ClientLevel where;

    private Torch() {
    }

    public static boolean on() {
        return on;
    }

    static void toggle() {
        on = !on;
    }

    /** How bright it shines, as set in Settings. */
    private static int light() {
        return dev.vlads.uphone.PhoneConfig.get().torchLevel;
    }

    /** Every client tick: moves the light with the player, and takes it away when the phone is put away. */
    public static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || !Phone.INSTANCE.isOut() || Battery.dead()) on = false;
        boolean wall = PopFilm.torchOn() && mc.level != null; // the phone on the wall shines in front of it
        BlockPos want = null;
        if (wall) {
            BlockPos p = PopFilm.torchSpot();
            if (p.equals(at) && where == mc.level && mine(mc.level, p) || mc.level.getBlockState(p).isAir()) want = p;
        } else if (on) { // at the eyes; in the feet's square when something is there, and nowhere when both are taken
            BlockPos eyes = BlockPos.containing(mc.player.getEyePosition());
            for (BlockPos p : new BlockPos[]{eyes, mc.player.blockPosition()}) {
                if (p.equals(at) && where == mc.level && mine(mc.level, p) || mc.level.getBlockState(p).isAir()) {
                    want = p;
                    break;
                }
            }
        }
        if (at != null && (where != mc.level || !at.equals(want) || !mine(where, at) || lit != light())) {
            if (where == mc.level && mine(where, at)) where.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
            at = null;
        }
        if (want != null && at == null) {
            where = mc.level;
            at = want;
            lit = light();
            where.setBlock(at, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, lit), 3);
        }
    }

    private static boolean mine(ClientLevel level, BlockPos p) {
        var state = level.getBlockState(p);
        return state.is(Blocks.LIGHT) && state.getValue(LightBlock.LEVEL) == lit;
    }
}
