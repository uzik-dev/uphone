package dev.vlads.uphone.audio;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.sounds.SoundEvent;

import java.util.Random;

/**
 * The click of a key in the phone's text fields: one for a letter, a lower one for the space and the end of a line, and
 * another for taking a letter back. The sounds are the mod's own, made by tools/make_key_sounds.py (nothing of anybody
 * else's), and they go out as the phone's sounds ({@link Levels#tone}), so only the phone's volume, silent mode and the
 * switch in Settings (Sound) have a say.
 */
public final class KeySounds {
    private static final SoundEvent LETTER = event("key.letter"), DELETE = event("key.delete"), SPACE = event("key.space");
    private static final Random RANDOM = new Random();
    /** Two clicks nearer than this are one: a held key or a fast hand must not turn into a buzz. */
    private static final long GAP_NS = 22_000_000L;
    private static long last;

    private KeySounds() {
    }

    private static SoundEvent event(String name) {
        return SoundEvent.createVariableRangeEvent(UPhone.id(name));
    }

    /** A character was typed. */
    public static void typed(int codepoint) {
        play(Character.isWhitespace(codepoint) ? SPACE : LETTER);
    }

    /** A letter was taken back. */
    public static void deleted() {
        play(DELETE);
    }

    /** A line was ended. */
    public static void entered() {
        play(SPACE);
    }

    private static void play(SoundEvent sound) {
        if (!PhoneConfig.get().keySounds) return;
        long now = System.nanoTime();
        if (now - last < GAP_NS) return;
        last = now;
        // The pitch wanders a little, as two taps of a finger are never quite alike.
        Phone.sound(sound, 0.96f + RANDOM.nextFloat() * 0.08f, 0.9f);
    }
}
