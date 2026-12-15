package dev.vlads.uphone.audio;

import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * The tones of calls and messages: a few tunes of the game's note blocks, or the player's own file from
 * config/uphone/ringtones. A choice is a tune's name, "file:" and a file's name, or empty for the first tune. A file
 * that is gone, too big or cannot be played gives way to the first tune.
 */
public final class Ringtones {
    public static final String[] CALLS = {"bell", "marimba", "harp", "pulse"};
    public static final String[] MESSAGES = {"chime", "ding", "pop", "flute"};
    public static final String FILE = "file:";
    private static final long MAX_BYTES = 16L << 20;
    /** How long a message's tone and the previews of own files last, in milliseconds. */
    private static final long MESSAGE_MS = 3000, PREVIEW_MS = 6000;

    /** A note {@code at} that tick of its tune. */
    private record Note(int at, SoundEvent sound, float pitch, float volume) {
    }

    /** {@code length} in ticks, the pause before it comes round again included. */
    private record Tune(int length, Note... notes) {
    }

    private static Tune tune(String name) {
        SoundEvent bell = SoundEvents.NOTE_BLOCK_BELL.value(), wood = SoundEvents.NOTE_BLOCK_XYLOPHONE.value(),
                harp = SoundEvents.NOTE_BLOCK_HARP.value(), bit = SoundEvents.NOTE_BLOCK_BIT.value();
        // Kept low and soft, near the UI sounds of a phone: the bells and the xylophone sample sits an octave or two above
        // the harp, so they are played at the bottom of their range (pitch 0.5 is already 740 Hz).
        return switch (name) {
            case "marimba" -> new Tune(34, new Note(0, wood, 0.5f, 0.8f), new Note(3, wood, 0.63f, 0.8f),
                    new Note(6, wood, 0.75f, 0.8f), new Note(9, wood, 1, 0.8f), new Note(15, wood, 0.75f, 0.7f),
                    new Note(18, wood, 1, 0.7f));
            case "harp" -> new Tune(40, new Note(0, harp, 1.189f, 0.9f), new Note(5, harp, 1.498f, 0.9f),
                    new Note(10, harp, 1.782f, 0.9f), new Note(15, harp, 1.498f, 0.9f), new Note(20, harp, 1.189f, 0.7f));
            case "pulse" -> new Tune(28, new Note(0, bit, 1.05f, 0.4f), new Note(3, bit, 1.05f, 0.4f),
                    new Note(10, bit, 1.05f, 0.4f), new Note(13, bit, 1.05f, 0.4f));
            // Three soft bell notes going up (a major triad, F# A# C#), as a phone's tri-tone does.
            case "chime" -> new Tune(16, new Note(0, bell, 0.5f, 0.6f), new Note(3, bell, 0.63f, 0.6f),
                    new Note(6, bell, 0.75f, 0.6f));
            case "ding" -> new Tune(16, new Note(0, bell, 0.6f, 0.6f), new Note(4, bell, 0.8f, 0.6f));
            case "pop" -> new Tune(12, new Note(0, SoundEvents.NOTE_BLOCK_PLING.value(), 1, 0.4f),
                    new Note(3, SoundEvents.NOTE_BLOCK_PLING.value(), 1.5f, 0.4f));
            case "flute" -> new Tune(18, new Note(0, SoundEvents.NOTE_BLOCK_FLUTE.value(), 1, 0.6f),
                    new Note(4, SoundEvents.NOTE_BLOCK_FLUTE.value(), 1.335f, 0.6f));
            // One's own name in a group: three quick harp notes going up, a different instrument from the bell tones of messages.
            case "mention" -> new Tune(14, new Note(0, harp, 1.189f, 0.7f), new Note(3, harp, 1.498f, 0.7f),
                    new Note(6, harp, 2f, 0.8f));
            default -> new Tune(32, new Note(0, bell, 0.75f, 0.7f), new Note(0, bell, 0.95f, 0.5f)); // "bell"
        };
    }

    /** One tone being played. */
    private static final class Play {
        private final String[] tunes;
        private final String choice;
        private final boolean loop;
        private final long lasts;
        private FilePlayer file;
        private Tune tune;
        private long startedAt;
        private int tick;

        /** {@code lasts}: where an own file is cut off when it does not loop. */
        Play(String[] tunes, String choice, boolean loop, long lasts) {
            this.tunes = tunes;
            this.choice = choice;
            this.loop = loop;
            this.lasts = lasts;
            if (!open()) tune = tune(builtin());
        }

        private String builtin() {
            for (String name : tunes) if (name.equals(choice)) return name;
            return tunes[0];
        }

        private boolean open() {
            Path own = own(choice);
            if (own == null) return false;
            startedAt = System.currentTimeMillis();
            file = new FilePlayer(own, volume(), heard -> {
            });
            return true;
        }

        /** One client tick of it; false when it is over. */
        boolean tick() {
            if (file != null) {
                long age = System.currentTimeMillis() - startedAt;
                if (!file.failed() && (file.sounded() || age < 2500)) {
                    if (!loop) return age < lasts && !file.done();
                    file.volume(volume());
                    // Round again, but a very short file is not restarted twenty times a second.
                    if (!file.done() || age < 1000) return true;
                    file.close();
                    file = null;
                    if (open()) return true;
                } else {
                    file.close();
                    file = null;
                }
                tune = tune(tunes[0]);
                tick = 0;
            }
            if (!loop && tick >= tune.length) return false;
            for (Note n : tune.notes) {
                if (n.at != tick % tune.length) continue;
                float v = n.volume * PhoneConfig.get().ringVolume / 100f;
                if (v > 0) Phone.sound(n.sound, n.pitch, v);
            }
            tick++;
            return true;
        }

        void close() {
            if (file != null) file.close();
        }
    }

    /** The call's ringtone, and beside it a message's tone or the preview in Settings. */
    private static Play ring, once;
    private static boolean previewing;

    private Ringtones() {
    }

    /** As loud as a ringtone is to be: an own file does not go through the game's sounds, so it is worked out here. */
    private static float volume() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.silent || !cfg.sounds) return 0;
        return Levels.phone() * cfg.ringVolume / 100f;
    }

    /** The file a choice names, if it can be used: one directly in the ringtones folder and not too big. Else null. */
    public static Path own(String choice) {
        if (choice == null || !choice.startsWith(FILE)) return null;
        try {
            Path folder = Library.ringtones(), file = folder.resolve(choice.substring(FILE.length()));
            if (!folder.equals(file.getParent()) || !Library.TRACKS.contains(Library.ending(file))
                    || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) > MAX_BYTES) return null;
            return file;
        } catch (IOException | RuntimeException e) { // a name that is no path, a file just removed
            return null;
        }
    }

    /** Whether a call rings now; to be told every tick. */
    public static void ring(boolean on) {
        if (!on) {
            if (ring != null) ring.close();
            ring = null;
        } else if (ring == null) {
            stopOnce();
            ring = new Play(CALLS, PhoneConfig.get().callTone, true, 0);
        }
    }

    /** The tone of a message. */
    public static void message() {
        stopOnce();
        once = new Play(MESSAGES, PhoneConfig.get().messageTone, false, MESSAGE_MS);
    }

    /** The sound of being named with an @. */
    public static void mention() {
        stopOnce();
        once = new Play(new String[]{"mention"}, "mention", false, MESSAGE_MS);
    }

    /** Plays a choice once, to be heard before it is kept. */
    public static void preview(boolean call, String choice) {
        stopOnce();
        once = new Play(call ? CALLS : MESSAGES, choice, false, call ? PREVIEW_MS : MESSAGE_MS);
        previewing = true;
    }

    public static void stopPreview() {
        if (previewing) stopOnce();
    }

    private static void stopOnce() {
        if (once != null) once.close();
        once = null;
        previewing = false;
    }

    /** Every client tick. */
    public static void tick() {
        if (ring != null) ring.tick();
        if (once != null && !once.tick()) stopOnce();
    }
}
