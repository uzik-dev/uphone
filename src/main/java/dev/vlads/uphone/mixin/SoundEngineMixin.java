package dev.vlads.uphone.mixin;

import dev.vlads.uphone.audio.PhoneSound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The phone's sounds are not turned by the game's volume sliders. */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
    @Shadow
    private float calculateVolume(float volume, SoundSource source) {
        throw new AssertionError();
    }

    /** While it plays. */
    @Inject(method = "calculateVolume(Lnet/minecraft/client/resources/sounds/SoundInstance;)F", at = @At("HEAD"), cancellable = true)
    private void uphone$own(SoundInstance sound, CallbackInfoReturnable<Float> back) {
        if (sound instanceof PhoneSound) back.setReturnValue(Mth.clamp(sound.getVolume(), 0f, 1f));
    }

    /** As it starts. */
    @Redirect(method = "play", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/sounds/SoundEngine;calculateVolume(FLnet/minecraft/sounds/SoundSource;)F"))
    private float uphone$start(SoundEngine engine, float volume, SoundSource source, SoundInstance sound) {
        return sound instanceof PhoneSound ? Mth.clamp(volume, 0f, 1f) : calculateVolume(volume, source);
    }
}
