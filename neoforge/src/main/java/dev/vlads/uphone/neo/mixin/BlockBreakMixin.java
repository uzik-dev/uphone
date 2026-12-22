package dev.vlads.uphone.neo.mixin;

import dev.vlads.uphone.compat.fabric.api.event.client.player.ClientPlayerBlockBreakEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A block the player broke, which Fabric has an event for and NeoForge does not tell the client. */
@Mixin(MultiPlayerGameMode.class)
public class BlockBreakMixin {
    @Unique
    private BlockState uphone$broken;

    @Inject(method = "destroyBlock", at = @At("HEAD"))
    private void uphone$before(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        var level = Minecraft.getInstance().level;
        uphone$broken = level == null ? null : level.getBlockState(pos);
    }

    @Inject(method = "destroyBlock", at = @At("RETURN"))
    private void uphone$after(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Minecraft mc = Minecraft.getInstance();
        BlockState state = uphone$broken;
        if (!cir.getReturnValueZ() || state == null || mc.level == null || mc.player == null) return;
        ClientPlayerBlockBreakEvents.AFTER.each(l -> l.afterBlockBreak(mc.level, mc.player, pos, state));
    }
}
