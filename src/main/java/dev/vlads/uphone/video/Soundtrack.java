package dev.vlads.uphone.video;

import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.audio.Mic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.client.sounds.SoundEventListener;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The sound of a video being filmed: the player's microphone, and the sounds the game plays meanwhile as heard from
 * where the camera stands. The game's sounds are noted down as they start and mixed from their files at the end, so
 * the game's volume sliders do not change them. Menu clicks and background music are left out.
 */
public final class Soundtrack implements SoundEventListener {
    public static final int RATE = Mic.RATE;
    /** How often the loudness of a sound is noted: once a tick. */
    private static final int STEP = RATE / 20;
    private static final int MAX_VOICES = 600;
    private static final float GAME = 0.7f;

    private final long start = System.nanoTime();
    private final List<Voice> voices = new ArrayList<>(); // game thread until stop(), the worker after
    private final List<short[]> spoken = new ArrayList<>();
    private int spokenAt;
    private Mic mic;

    /** One sound of the game: where it starts, and how loud it was tick by tick. */
    private static final class Voice {
        SoundInstance sound;
        Identifier file;
        int at, end = Integer.MAX_VALUE;
        float pitch, range;
        boolean loop, done;
        float[] gains = new float[4];
        int count;

        /** The loudness up to the sample {@code now}. */
        void note(int now, float gain) {
            int upTo = Math.max(0, now - at) / STEP + 1;
            if (upTo > gains.length) gains = java.util.Arrays.copyOf(gains, Math.max(upTo, gains.length * 2));
            while (count < upTo) gains[count++] = gain;
        }
    }

    private record Decoded(float[] samples, int rate) {
    }

    private Soundtrack() {
    }

    /** Starts listening. On the game thread, as are {@link #tick} and {@link #stop}. */
    public static Soundtrack start(boolean microphone) {
        Soundtrack s = new Soundtrack();
        Minecraft.getInstance().getSoundManager().addListener(s);
        if (microphone) s.mic = Mic.open(s::heard);
        return s;
    }

    private int now() {
        return (int) ((System.nanoTime() - start) * RATE / 1_000_000_000L);
    }

    private void heard(short[] frame) { // the microphone's thread
        synchronized (spoken) {
            if (spoken.isEmpty()) spokenAt = Math.max(0, now() - frame.length);
            spoken.add(frame);
        }
    }

    @Override
    public void onPlaySound(SoundInstance sound, WeighedSoundEvents events, float range) {
        SoundSource source = sound.getSource();
        if (voices.size() >= MAX_VOICES || source == SoundSource.UI || source == SoundSource.MUSIC) return;
        Sound file = sound.getSound();
        if (file == null || file == SoundManager.EMPTY_SOUND) return;
        Voice v = new Voice();
        v.sound = sound;
        v.file = file.getPath();
        v.at = now();
        v.pitch = Mth.clamp(sound.getPitch(), 0.5f, 2f);
        v.range = range;
        v.loop = sound.isLooping();
        v.note(v.at, loudness(v));
        voices.add(v);
    }

    /** As the game would make it, with every slider full: quieter the farther from the camera. */
    private static float loudness(Voice v) {
        SoundInstance s = v.sound;
        float gain = Mth.clamp(s.getVolume(), 0f, 1f);
        if (s.getAttenuation() != SoundInstance.Attenuation.LINEAR || v.range <= 0) return gain;
        Vec3 ear = s.isRelative() ? Vec3.ZERO : Minecraft.getInstance().gameRenderer.mainCamera().position();
        double far = ear.distanceTo(new Vec3(s.getX(), s.getY(), s.getZ()));
        return gain * (float) Math.max(0, 1 - far / v.range);
    }

    /** Follows the sounds still playing: a loop ends when the game stops it. */
    public void tick() {
        SoundManager manager = Minecraft.getInstance().getSoundManager();
        int now = now();
        for (Voice v : voices) {
            if (v.done) continue;
            if (manager.isActive(v.sound)) {
                v.note(now, loudness(v));
            } else {
                v.done = true;
                if (v.loop) v.end = now;
            }
        }
    }

    public void stop() {
        Minecraft.getInstance().getSoundManager().removeListener(this);
        if (mic != null) mic.close();
        mic = null;
    }

    /** The whole track, {@code length} samples, or null when there was nothing to hear. Slow: not on the game thread. */
    public short[] mix(int length) {
        List<short[]> voice;
        synchronized (spoken) {
            voice = new ArrayList<>(spoken);
        }
        if (length <= 0 || voices.isEmpty() && voice.isEmpty()) return null;
        float[] sum = new float[length];
        speech(sum, voice);
        // How much of every file is needed, then each is read once.
        Map<Identifier, Float> seconds = new HashMap<>();
        for (Voice v : voices) {
            if (v.at >= length) continue;
            float needed = (Math.min(length, v.end) - v.at) * v.pitch / RATE + 0.1f;
            seconds.merge(v.file, needed, Math::max);
        }
        Map<Identifier, Decoded> files = new HashMap<>();
        seconds.forEach((file, needed) -> {
            Decoded d = decode(file, needed);
            if (d != null) files.put(file, d);
        });
        for (Voice v : voices) {
            Decoded d = files.get(v.file);
            if (d == null || v.at >= length || d.samples.length < 2) continue;
            double step = v.pitch * d.rate / (double) RATE, pos = 0;
            int width = Math.max(1, (int) step); // samples averaged into one: a rough guard against hiss
            for (int k = v.at, end = Math.min(length, v.end); k < end; k++, pos += step) {
                int i = (int) pos;
                if (i + width > d.samples.length) {
                    if (!v.loop) break;
                    pos %= Math.max(1, d.samples.length - width);
                    i = (int) pos;
                }
                float value = 0;
                for (int j = 0; j < width && i + j < d.samples.length; j++) value += d.samples[i + j];
                sum[k] += value / width * v.gains[Math.min((k - v.at) / STEP, v.count - 1)] * GAME * 32767;
            }
        }
        short[] out = new short[length];
        for (int i = 0; i < length; i++) out[i] = (short) Mth.clamp(sum[i], -32768f, 32767f);
        return out;
    }

    /** A quiet microphone is brought up, as a voice on a call is. */
    private void speech(float[] sum, List<short[]> voice) {
        int peak = 0;
        for (short[] frame : voice) for (short s : frame) peak = Math.max(peak, Math.abs(s));
        float boost = peak > 700 ? Mth.clamp(24000f / peak, 1f, 6f) : 1;
        int k = spokenAt;
        for (short[] frame : voice) {
            for (short s : frame) {
                if (k < sum.length) sum[k] += s * boost;
                k++;
            }
        }
    }

    /** The first {@code seconds} of a sound file as one channel. */
    private static Decoded decode(Identifier file, float seconds) {
        try (InputStream in = Minecraft.getInstance().getResourceManager().open(file);
             JOrbisAudioStream ogg = new JOrbisAudioStream(in)) {
            int channels = Math.max(1, ogg.getFormat().getChannels()), rate = (int) ogg.getFormat().getSampleRate();
            int limit = (int) (Math.min(seconds, 125) * rate) + 1;
            float[][] out = {new float[Math.min(limit, rate)]};
            int[] n = {0}, channel = {0};
            float[] sample = {0};
            boolean more = true;
            while (more && n[0] < limit) {
                more = ogg.readChunk(value -> {
                    sample[0] += value;
                    if (++channel[0] < channels) return;
                    if (n[0] < limit) {
                        if (n[0] == out[0].length) out[0] = java.util.Arrays.copyOf(out[0], Math.min(limit, n[0] * 2));
                        out[0][n[0]++] = sample[0] / channels;
                    }
                    channel[0] = 0;
                    sample[0] = 0;
                });
            }
            return new Decoded(java.util.Arrays.copyOf(out[0], n[0]), rate);
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.debug("Could not read the sound {}", file, e);
            return null;
        }
    }
}
