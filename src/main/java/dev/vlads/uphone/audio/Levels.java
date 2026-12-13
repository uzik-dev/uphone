package dev.vlads.uphone.audio;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.resources.sounds.AbstractSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * How loud the phone is. It is a channel of its own, as a voice chat mod's is: none of the game's sliders turn it up or
 * down, only the phone's volume and the slider of the kind of sound.
 */
public final class Levels {
    private Levels() {
    }

    /** The phone as a whole, 0 to 1. */
    public static float phone() {
        return Math.max(0, Math.min(100, PhoneConfig.get().phoneVolume)) / 100f;
    }

    /** Voices: their slider goes up to 200%. */
    public static float voice(int slider) {
        return Math.max(0, Math.min(200, slider)) / 100f * phone();
    }

    /** One of the game's sounds as the phone's own: a click, a tone, a notification. */
    public static SoundInstance tone(SoundEvent event, float pitch, float volume) {
        return new Tone(event, pitch, volume * phone());
    }

    private static final class Tone extends AbstractSoundInstance implements PhoneSound {
        Tone(SoundEvent event, float pitch, float volume) {
            super(event, SoundSource.UI, SoundInstance.createUnseededRandom());
            this.pitch = pitch;
            this.volume = volume;
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
        }
    }
}
