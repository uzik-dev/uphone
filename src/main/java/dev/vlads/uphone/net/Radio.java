package dev.vlads.uphone.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.apps.MusicApp;
import dev.vlads.uphone.audio.Adpcm;
import dev.vlads.uphone.audio.Levels;
import dev.vlads.uphone.audio.PhoneSound;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.audio.Speaker;
import dev.vlads.uphone.ui.Talk;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * One's own radio: whoever tunes in hears the host's music, wherever they are, and the host's voice while the talk key
 * is held. Or tuned in to somebody else's.
 */
public final class Radio {
    private static final byte MUSIC = 6, VOICE = 7;
    private static final long TELL_EVERY_MS = 4000, MIC_IDLE_MS = 20_000;

    public record Station(String nick, String name, int listeners) {
    }

    // ---- hosting ----

    private static boolean hosting;
    private static String title = "";
    private static int listeners, disc = -1;
    private static long toldAt;
    private static Mic mic;
    private static long talkedAt;
    private static boolean wasHeld, micFailed;
    private static final int[] musicStep = {0}, voiceStep = {0};

    // ---- listening ----

    /** Lower-case nick of the station tuned in to, empty for none. Read on the socket's thread. */
    private static volatile String tuned = "";
    private static String tunedName = "";
    private static int tunedDisc = -1;
    private static Speaker music, voice;
    private static final Object SPEAKERS = new Object();
    private static DiscSound sound;
    private static List<Station> stations = List.of();

    private Radio() {
    }

    public static void init() {
        Messenger.HANDLERS.put("radio_me", m -> listeners = m.get("listeners").getAsInt());
        Messenger.HANDLERS.put("radios", m -> {
            List<Station> read = new ArrayList<>();
            for (JsonElement e : m.getAsJsonArray("list")) {
                JsonObject s = e.getAsJsonObject();
                read.add(new Station(s.get("nick").getAsString(), s.get("name").getAsString(), s.get("listeners").getAsInt()));
            }
            stations = read;
        });
        Messenger.HANDLERS.put("radio", m -> {
            if (!m.get("from").getAsString().equalsIgnoreCase(tuned)) return;
            if (m.has("off")) {
                stopListening();
                return;
            }
            tunedName = m.get("name").getAsString();
            int now = m.get("disc").getAsInt();
            if (now != tunedDisc) stopDisc();
            tunedDisc = now;
        });
    }

    public static boolean hosting() {
        return hosting;
    }

    public static int listeners() {
        return listeners;
    }

    public static void host(String name) {
        leave();
        hosting = true;
        title = name;
        listeners = 0;
        toldAt = 0;
        wasHeld = micFailed = false;
    }

    public static void stopHosting() {
        if (!hosting) return;
        hosting = false;
        Relay.send(Relay.json("radio_off"));
        closeMic();
    }

    /** The microphone was asked for when the key was last pressed, and there is none. */
    public static boolean micFailed() {
        return micFailed;
    }

    public static String tuned() {
        return tuned;
    }

    public static String tunedName() {
        return tunedName;
    }

    public static List<Station> stations() {
        return stations;
    }

    public static void list() {
        Relay.send(Relay.json("radio_list"));
    }

    public static void join(String nick) {
        stopHosting();
        stopListening();
        tuned = nick.toLowerCase(java.util.Locale.ROOT);
        tunedName = nick;
        tunedDisc = -1;
        JsonObject o = Relay.json("radio_join");
        o.addProperty("nick", nick);
        Relay.send(o);
    }

    public static void leave() {
        if (tuned.isEmpty()) return;
        Relay.send(Relay.json("radio_leave"));
        stopListening();
    }

    /** Another line: nobody there tuned in to this phone, and its microphone is not for them. */
    static void forget() {
        stopHosting();
        leave();
        stations = List.of();
        listeners = 0;
    }

    private static void stopListening() {
        tuned = "";
        stopDisc();
        synchronized (SPEAKERS) {
            if (music != null) music.close();
            if (voice != null) voice.close();
            music = voice = null;
        }
    }

    private static void stopDisc() {
        if (sound != null) Minecraft.getInstance().getSoundManager().stop(sound);
        sound = null;
    }

    /** A block of the own file as it is being played. From the music thread. */
    static void music(short[] block) {
        if (hosting) send(MUSIC, block, musicStep);
    }

    private static void send(byte type, short[] block, int[] step) {
        byte[] data = Adpcm.encode(block, block.length, step);
        byte[] out = new byte[data.length + 1];
        out[0] = type;
        System.arraycopy(data, 0, out, 1, data.length);
        Relay.sendMedia(out);
    }

    private static void closeMic() {
        if (mic != null) mic.close();
        mic = null;
    }

    /** 6 or 7, the length of the nick, the nick, the sound. On the socket's thread. */
    static void receive(byte[] data) {
        if (data.length < 2) return;
        int length = data[1] & 255, at = 2 + length;
        if (length == 0 || data.length <= at + 4 || data.length - at > 4096) return;
        if (!new String(data, 2, length, StandardCharsets.US_ASCII).equalsIgnoreCase(tuned)) return;
        try {
            synchronized (SPEAKERS) {
                if (tuned.isEmpty()) return;
                boolean song = data[0] == MUSIC;
                Speaker s = song ? music : voice;
                if (s == null) {
                    s = new Speaker(Mic.RATE, 1, 25, 5);
                    if (!song) s.levelled();
                    s.volume(0); // the next tick sets it
                    if (song) music = s;
                    else voice = s;
                }
                s.play(Adpcm.decode(data, at));
            }
        } catch (RuntimeException e) {
            UPhone.LOG.debug("Bad radio frame", e);
        }
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        if (!Relay.more()) { // off the network: the radio ends here alone
            if (hosting) {
                hosting = false;
                closeMic();
            }
            if (!tuned.isEmpty()) stopListening();
            return;
        }
        if (mc.level == null) { // out of the world: the radio ends, and the relay is told
            stopHosting();
            leave();
            return;
        }
        if (hosting) host(mc);
        if (!tuned.isEmpty()) listen(mc);
    }

    private static void host(Minecraft mc) {
        int playing = Broadcast.now();
        int now = playing >= 0 ? playing : -1;
        if (now != disc || System.currentTimeMillis() - toldAt >= TELL_EVERY_MS) {
            disc = now;
            toldAt = System.currentTimeMillis();
            JsonObject o = Relay.json("radio_on");
            o.addProperty("name", title);
            o.addProperty("disc", disc);
            Relay.send(o);
        }
        microphone();
    }

    /**
     * Opened when the talk key is pressed and closed a while after it was last held, so that it does not stay open for
     * as long as one is on air. A call has it to itself. One that would not open is tried again at the next press.
     */
    private static void microphone() {
        long now = System.currentTimeMillis();
        boolean held = Talk.held() && Calls.state != Calls.State.ACTIVE;
        if (Calls.state == Calls.State.ACTIVE) {
            closeMic();
        } else if (held) {
            talkedAt = now;
            if (mic == null && !wasHeld) {
                mic = Mic.open(frame -> {
                    if (hosting && Talk.held()) send(VOICE, frame, voiceStep);
                });
                micFailed = mic == null;
            }
        } else if (mic != null && now - talkedAt > MIC_IDLE_MS) {
            closeMic();
        }
        wasHeld = held;
    }

    private static void listen(Minecraft mc) {
        float phone = Math.max(0, Math.min(100, PhoneConfig.get().musicVolume)) / 100f;
        synchronized (SPEAKERS) {
            if (music != null) music.volume(Levels.phone() * phone);
            if (voice != null) voice.volume(Levels.voice(PhoneConfig.get().callVolume));
        }
        if (tunedDisc < 0) return;
        if (sound == null) {
            SoundEvent event = MusicApp.disc(tunedDisc);
            if (event == null) return;
            sound = new DiscSound(event);
            mc.getSoundManager().play(sound);
        }
    }

    /** A game disc on the radio: heard by this player alone, like one's own. */
    private static final class DiscSound extends AbstractTickableSoundInstance implements PhoneSound {
        DiscSound(SoundEvent event) {
            super(event, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
            relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
            volume = level();
        }

        private static float level() {
            return Math.max(0, Math.min(100, PhoneConfig.get().musicVolume)) / 100f * Levels.phone();
        }

        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            volume = level();
        }
    }
}
