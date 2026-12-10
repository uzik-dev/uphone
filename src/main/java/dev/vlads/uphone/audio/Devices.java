package dev.vlads.uphone.audio;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Line;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;
import java.util.ArrayList;
import java.util.List;

/**
 * The computer's microphones and speakers, and the ones chosen in Settings. A chosen device that is gone or refuses
 * gives way to the system's own. The game's own sounds (discs, ringtone) are the game's to route, not ours.
 */
public final class Devices {
    private Devices() {
    }

    public static List<String> inputs() {
        return names(new Line.Info(TargetDataLine.class));
    }

    public static List<String> outputs() {
        return names(new Line.Info(SourceDataLine.class));
    }

    private static List<String> names(Line.Info kind) {
        List<String> out = new ArrayList<>();
        try {
            for (Mixer.Info info : AudioSystem.getMixerInfo()) {
                // Once each: the choice is kept by name, and a name twice would stop the cycling there.
                if (AudioSystem.getMixer(info).isLineSupported(kind) && !out.contains(info.getName())) out.add(info.getName());
            }
        } catch (RuntimeException e) {
            UPhone.LOG.warn("Could not list the sound devices", e);
        }
        return out;
    }

    private static Mixer mixer(String name) {
        if (name == null || name.isEmpty()) return null;
        for (Mixer.Info info : AudioSystem.getMixerInfo()) {
            if (info.getName().equals(name)) return AudioSystem.getMixer(info);
        }
        return null;
    }

    /** An opened microphone line. */
    static TargetDataLine input(AudioFormat format, int buffer) throws Exception {
        try {
            Mixer chosen = mixer(PhoneConfig.get().micDevice);
            if (chosen != null) {
                TargetDataLine line = (TargetDataLine) chosen.getLine(new DataLine.Info(TargetDataLine.class, format));
                line.open(format, buffer);
                return line;
            }
        } catch (Exception e) {
            UPhone.LOG.debug("The chosen microphone does not take {}: {}", format, e.toString());
        }
        TargetDataLine line = AudioSystem.getTargetDataLine(format);
        line.open(format, buffer);
        return line;
    }

    /** An opened speaker line. */
    static SourceDataLine output(AudioFormat format, int buffer) throws Exception {
        try {
            Mixer chosen = mixer(PhoneConfig.get().speakerDevice);
            if (chosen != null) {
                SourceDataLine line = (SourceDataLine) chosen.getLine(new DataLine.Info(SourceDataLine.class, format));
                line.open(format, buffer);
                return line;
            }
        } catch (Exception e) {
            UPhone.LOG.debug("The chosen speaker does not take {}: {}", format, e.toString());
        }
        SourceDataLine line = AudioSystem.getSourceDataLine(format);
        line.open(format, buffer);
        return line;
    }
}
