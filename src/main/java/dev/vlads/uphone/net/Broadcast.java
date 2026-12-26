package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.Heard;
import dev.vlads.uphone.apps.MusicApp;
import dev.vlads.uphone.audio.Adpcm;
import dev.vlads.uphone.audio.Levels;
import dev.vlads.uphone.audio.PhoneSound;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.audio.Speaker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Music from phones, heard by players nearby. While the own phone plays from its speaker, the relay is told who is within 24 blocks: a
 * game disc is only named, for their games to play it, and an own file goes out as sound. What others play comes from
 * where they stand and gets quieter with distance.
 */
public final class Broadcast {
    /** What the own phone plays when it is not a disc, which goes by its place in the list. */
    public static final int NOTHING = -2, FILE = -1;
    private static final byte OWN_SOUND = 4;
    private static final float FULL = 4, REACH = 24;
    private static final int MAX_SOURCES = 16, MAX_PLAYING = 4;
    private static final long TELL_EVERY_MS = 2000, IDLE_MS = 3000, SONG_EVERY_MS = 20_000;
    /** The same listeners and the same sound are said again this seldom: the relay passes on only what changed. */
    private static final long AGAIN_MS = 10_000;

    /** What one other player is playing: a disc through the game, or sound through a speaker. */
    private static final class Source {
        final String nick; // lower case
        int disc = FILE;
        DiscSound sound;
        Speaker speaker;
        long heardAt = System.currentTimeMillis();
        /** Switched off here: no speaker is opened for it. */
        boolean silent;
        /** When a note last rose over the player. */
        long noteAt;

        Source(String nick) {
            this.nick = nick;
        }
    }

    /** By lower-case nick. Guarded by itself: sound frames arrive on the socket's thread. */
    private static final Map<String, Source> SOURCES = new HashMap<>();
    /** The world the sources belong to. Guarded by {@link #SOURCES}. */
    private static ClientLevel world;

    private static volatile int playing = NOTHING;
    /** Somebody nearby is being sent the own file. */
    private static volatile boolean listened;
    /** The relay passes music on; one that is older says nothing of numbers either, and is sent no lists. */
    private static boolean relayPlays;
    /** The relay has a list of listeners from us, as of {@code toldAt} and for {@code toldDisc}. */
    private static boolean told;
    private static int toldDisc;
    private static long toldAt;
    private static java.util.Set<String> toldNear = java.util.Set.of();
    /** Who was last sent the title of the own file, what was sent and when: the title goes once, and again from time to time. */
    private static String songTo = "", songTitle = "";
    private static long songAt;
    private static final int[] step = {0};

    private Broadcast() {
    }

    public static void init() {
        Messenger.HANDLERS.put("music", Broadcast::handle);
        Heard.init();
    }

    /** Logged in. */
    static void welcome(JsonObject m) {
        relayPlays = m.has("numbers");
        told = listened = false;
    }

    /** What the own phone plays now: a disc's index, {@link #FILE} or {@link #NOTHING}. */
    public static void playing(int what) {
        playing = what;
    }

    static int now() {
        return playing;
    }

    /** A block of the own file as it is being played, 16 kHz mono. From the music thread. */
    public static void audio(short[] block) {
        Radio.music(block);
        if (Loud.active() || Loud.talkTarget() != null) return; // the voice of a call goes out in its place
        send(block, SoundBatch.together(OWN_SOUND));
    }

    /** A block of the voice of a call on speaker, or of a player speaking into one, 16 kHz mono. From a microphone thread. */
    public static void voice(short[] block) {
        send(block, 3); // a voice: held back less than music
    }

    private static void send(short[] block, int together) {
        if (!listened) return;
        byte[] out;
        synchronized (step) {
            byte[] sound = Adpcm.encode(block, block.length, step);
            out = new byte[sound.length + 1];
            System.arraycopy(sound, 0, out, 1, sound.length);
        }
        out[0] = OWN_SOUND;
        Relay.sendMedia(out, together);
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        boolean online = Relay.status() == Relay.Status.ONLINE;
        tell(mc, online);
        hear(mc, online);
    }

    // ---- the own music ----

    private static void tell(Minecraft mc, boolean online) {
        if (!online || !relayPlays) { // after reconnecting it is all said again
            told = listened = false;
            return;
        }
        String speakingInto = Loud.talkTarget(); // the own voice goes to a call on speaker beside, to nobody else
        boolean loud = Loud.active(); // the call comes out loud
        int what = speakingInto != null || loud ? FILE : PhoneConfig.get().headphones ? NOTHING : playing; // in headphones nobody else hears
        List<String> near = new ArrayList<>();
        if (speakingInto != null) {
            near.add(speakingInto);
        } else if (what != NOTHING && mc.level != null && mc.player != null) {
            for (AbstractClientPlayer p : mc.level.players()) {
                if (p == mc.player || mc.player.distanceTo(p) > REACH) continue;
                String nick = p.getGameProfile().name();
                if (!Messenger.blocked(nick)) near.add(nick);
            }
        }
        if (near.isEmpty()) {
            listened = false;
            if (told) send(near, NOTHING); // stopped, or everyone has gone: once
            told = false;
            songTo = songTitle = "";
            return;
        }
        long now = System.currentTimeMillis();
        if (speakingInto == null && !loud) sing(near, now);
        if (!told || what != toldDisc || now - toldAt >= AGAIN_MS
                || now - toldAt >= TELL_EVERY_MS && !toldNear.equals(java.util.Set.copyOf(near))) {
            send(near, what);
            toldNear = java.util.Set.copyOf(near);
            told = true;
            toldDisc = what;
            toldAt = now;
        }
        listened = what == FILE;
    }

    /** Names what plays to the players near, by a word between the phones: the relay only knows a disc's number. */
    private static void sing(List<String> near, long now) {
        String title = Apps.MUSIC instanceof MusicApp music ? music.nowPlaying() : null;
        if (title == null) return;
        String to = near.stream().sorted().collect(java.util.stream.Collectors.joining(","));
        if (to.equals(songTo) && title.equals(songTitle) && now - songAt < SONG_EVERY_MS) return;
        songTo = to;
        songTitle = title;
        songAt = now;
        Heard.tell(near, title);
    }

    private static void send(List<String> nicks, int what) {
        JsonObject o = Relay.json("music_to");
        JsonArray arr = new JsonArray();
        nicks.forEach(arr::add);
        o.add("nicks", arr);
        if (what >= 0) o.addProperty("disc", what);
        Relay.send(o);
    }

    // ---- others' music ----

    /** What a player is playing, or that they stopped. Game thread. */
    private static void handle(JsonObject m) {
        if (!m.has("from")) return;
        String nick = m.get("from").getAsString().toLowerCase(Locale.ROOT);
        Minecraft mc = Minecraft.getInstance();
        synchronized (SOURCES) {
            if (m.has("stop") && m.get("stop").getAsBoolean()) {
                Source gone = SOURCES.remove(nick);
                if (gone != null) close(mc, gone);
                return;
            }
            if (mc.level == null) return;
            int disc = m.has("disc") ? Math.max(FILE, m.get("disc").getAsInt()) : FILE;
            Source s = source(nick);
            if (s == null) return;
            s.heardAt = System.currentTimeMillis();
            if (s.disc != disc) {
                close(mc, s);
                s.disc = disc;
            }
            // Once: the same disc named again goes on playing, and one that has ended stays ended.
            if (disc < 0 || s.sound != null || discs(mc) >= MAX_PLAYING) return;
            SoundEvent event = MusicApp.disc(disc);
            if (event == null) return;
            DiscSound sound = new DiscSound(event, s);
            sound.tick();
            mc.getSoundManager().play(sound);
            if (mc.getSoundManager().isActive(sound)) s.sound = sound;
        }
    }

    /** A block of someone's own file: 5, the length of the nick, the nick, the sound. On the socket's thread. */
    static void receive(byte[] data) {
        if (data.length < 2) return;
        int length = data[1] & 255, at = 2 + length; // where the sound starts
        if (length == 0 || data.length <= at + 4 || data.length - at > 4096) return;
        String nick = new String(data, 2, length, StandardCharsets.US_ASCII).toLowerCase(Locale.ROOT);
        try {
            short[] block = Adpcm.decode(data, at);
            Loud.beside(nick, block); // a player beside a call on speaker, who is holding their key: heard in the call too
            synchronized (SOURCES) {
                if (world == null) return;
                Source s = source(nick);
                if (s == null || s.disc >= 0) return;
                s.heardAt = System.currentTimeMillis();
                if (s.silent) return;
                if (s.speaker == null) {
                    if (speakers() >= MAX_PLAYING) return;
                    s.speaker = new Speaker(Mic.RATE, 1, 25, 5);
                    s.speaker.volume(0); // the next tick sets it
                }
                s.speaker.play(block);
            }
        } catch (RuntimeException e) {
            UPhone.LOG.debug("Bad music frame", e);
        }
    }

    /** Sets how loud each source is from here and drops those that have gone quiet. */
    private static void hear(Minecraft mc, boolean online) {
        synchronized (SOURCES) {
            ClientLevel here = online ? mc.level : null;
            if (here != world) {
                SOURCES.values().forEach(s -> close(mc, s));
                SOURCES.clear();
                world = here;
            }
            long now = System.currentTimeMillis();
            float phone = Levels.phone();
            for (var all = SOURCES.values().iterator(); all.hasNext(); ) {
                Source s = all.next();
                s.silent = silent(s.nick);
                boolean idle = now - s.heardAt > IDLE_MS;
                if (s.speaker != null) {
                    if (idle || s.silent) {
                        s.speaker.close();
                        s.speaker = null;
                    } else {
                        float gain = gain(mc, s.nick);
                        s.speaker.volume(gain * phone);
                        if (gain > 0 && now - s.noteAt > 450) notes(mc, s, now);
                    }
                }
                if (idle && (s.sound == null || !mc.getSoundManager().isActive(s.sound))) {
                    close(mc, s);
                    all.remove();
                }
            }
        }
    }

    /** Who plays near you: their nick, and the disc if it is a game disc, {@link #FILE} if it is their own file. */
    public record Near(String nick, int disc) {
    }

    /** The nearest player whose speaker is heard right now, or null. */
    public static Near nearest() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return null;
        Near best = null;
        float far = Float.MAX_VALUE;
        long now = System.currentTimeMillis();
        synchronized (SOURCES) {
            for (Source s : SOURCES.values()) {
                if (s.silent || now - s.heardAt > IDLE_MS) continue;
                AbstractClientPlayer p = find(mc, s.nick);
                if (p == null) continue;
                float d = mc.player.distanceTo(p);
                if (d < far && gain(mc, s.nick) > 0) {
                    far = d;
                    best = new Near(p.getGameProfile().name(), s.disc);
                }
            }
        }
        return best;
    }

    /** A note rises over a player whose speaker plays music you can hear, so that you can tell who it is. */
    private static void notes(Minecraft mc, Source s, long now) {
        AbstractClientPlayer p = find(mc, s.nick);
        if (p == null || mc.level == null) return;
        s.noteAt = now;
        double colour = mc.level.getRandom().nextInt(24) / 24.0;
        mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.NOTE, p.getX(), p.getY() + p.getBbHeight() + 0.5, p.getZ(),
                colour, 0, 0);
    }

    private static Source source(String nick) {
        Source s = SOURCES.get(nick);
        if (s == null && SOURCES.size() < MAX_SOURCES) SOURCES.put(nick, s = new Source(nick));
        return s;
    }

    private static int speakers() {
        int n = 0;
        for (Source s : SOURCES.values()) if (s.speaker != null) n++;
        return n;
    }

    private static int discs(Minecraft mc) {
        int n = 0;
        for (Source s : SOURCES.values()) if (s.sound != null && mc.getSoundManager().isActive(s.sound)) n++;
        return n;
    }

    private static void close(Minecraft mc, Source s) {
        if (s.sound != null) mc.getSoundManager().stop(s.sound);
        s.sound = null;
        if (s.speaker != null) s.speaker.close();
        s.speaker = null;
    }

    private static boolean silent(String nick) {
        return !PhoneConfig.get().hearOthers || Messenger.blocked(nick) || Messenger.muted(nick) || Messenger.hushed(nick);
    }

    /** That player in the world around, or null. */
    private static AbstractClientPlayer find(Minecraft mc, String nick) {
        if (mc.level == null) return null;
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p.getGameProfile().name().equalsIgnoreCase(nick)) return p;
        }
        return null;
    }

    /** How loud that player's music is from here, 0 to 1: nothing when they are not in sight or are switched off. */
    private static float gain(Minecraft mc, String nick) {
        AbstractClientPlayer p = find(mc, nick);
        if (p == null || mc.player == null || silent(nick)) return 0;
        float near = Math.max(0, Math.min(1, (REACH - mc.player.distanceTo(p)) / (REACH - FULL)));
        return near * Math.max(0, Math.min(100, PhoneConfig.get().othersVolume)) / 100f;
    }

    /** A game disc coming from another player's phone: it follows them, and the fading is done here. */
    private static final class DiscSound extends AbstractTickableSoundInstance implements PhoneSound {
        private final Source from;

        DiscSound(SoundEvent event, Source from) {
            super(event, SoundSource.RECORDS, SoundInstance.createUnseededRandom());
            this.from = from;
            attenuation = SoundInstance.Attenuation.NONE;
        }

        /** Out of earshot at first, it must still run, to be heard on coming closer. */
        @Override
        public boolean canStartSilent() {
            return true;
        }

        @Override
        public void tick() {
            Minecraft mc = Minecraft.getInstance();
            Entity at = find(mc, from.nick);
            if (at == null) at = mc.player;
            if (at != null) {
                x = at.getX();
                y = at.getY();
                z = at.getZ();
            }
            volume = gain(mc, from.nick) * Levels.phone();
        }
    }
}
