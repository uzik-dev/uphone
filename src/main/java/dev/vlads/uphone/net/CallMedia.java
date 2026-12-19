package dev.vlads.uphone.net;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.audio.Adpcm;
import dev.vlads.uphone.audio.Levels;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.audio.Speaker;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Selfie;
import dev.vlads.uphone.video.Frames;
import dev.vlads.uphone.video.LiveTexture;
import net.minecraft.client.Minecraft;

import java.io.IOException;

/**
 * What goes over a connected call: voice both ways, and in a video call the picture of what the caller's game shows.
 * The relay only passes these frames to the other end of the call and keeps nothing. The picture is sent only while
 * the phone is out: in the pocket the call is voice only. In a group call every voice has its own speaker, so the
 * sound card mixes them.
 */
public final class CallMedia {
    private static final byte AUDIO = 1, VIDEO = 2, GROUP = 3, MUSIC = 5;
    private static final int MAX_VOICES = 8;
    /** Group call: a speaker for each voice (lower-case nick) and when it was last heard. Guarded by itself. */
    private static final java.util.Map<String, Speaker> VOICES = new java.util.HashMap<>();
    private static final java.util.Map<String, Long> HEARD = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int VIDEO_HEIGHT = 400, MAX_VIDEO_BYTES = 48 * 1024;
    private static final long VIDEO_EVERY_NS = 125_000_000; // eight pictures a second
    private static final int QUIET = 220, HANGOVER = 12; // below this loudness, after half a second, nothing is sent

    public static final LiveTexture PEER = new LiveTexture(UPhone.id("call_peer"));
    public static final LiveTexture OWN = new LiveTexture(UPhone.id("call_own"));
    public static volatile boolean micMuted, speakerMuted;
    /** The own camera is switched off in this video call; the other side's, as it said. */
    public static volatile boolean cameraOff, peerCameraOff;
    private static long cameraOffSentAt;
    /** The painted background of a video call, 0 for the world itself: the own one, and what the other side said. */
    public static volatile int background, peerBackground;
    /** When the last picture from the other side arrived. */
    public static volatile long peerPictureAt;
    /** For tests: voice frames and pictures received. */
    public static volatile int audioReceived, videoReceived;

    private static volatile boolean active;
    private static Mic mic;
    private static volatile Speaker speaker;
    private static boolean noMic;
    private static int quiet;
    private static final int[] step = {0};
    private static long videoAt;
    private static volatile boolean videoBusy;
    /** In a video call the phone's own screen goes in place of the camera, five pictures a second. */
    public static volatile boolean sharing;
    private static final long SHARE_EVERY_NS = 200_000_000;
    private static final int SHARE_HEIGHT = 434;
    private static final java.util.concurrent.atomic.AtomicReference<byte[]> waiting = new java.util.concurrent.atomic.AtomicReference<>();

    private CallMedia() {
    }

    /** A call is connected: the microphone and the speaker are open. */
    public static boolean live() {
        return active;
    }

    public static boolean microphoneMissing() {
        return active && noMic;
    }

    /** In a group call: that player's voice has just been heard. */
    public static boolean speaking(String nick) {
        return System.currentTimeMillis() - HEARD.getOrDefault(nick.toLowerCase(java.util.Locale.ROOT), 0L) < 300;
    }

    /** Who is in the group call now: those who left give their speakers back, so newcomers can have one. */
    static void members(java.util.List<String> nicks) {
        java.util.Set<String> in = new java.util.HashSet<>();
        for (String n : nicks) in.add(n.toLowerCase(java.util.Locale.ROOT));
        synchronized (VOICES) {
            VOICES.entrySet().removeIf(e -> {
                if (in.contains(e.getKey())) return false;
                e.getValue().close();
                return true;
            });
        }
        HEARD.keySet().retainAll(in);
    }

    /** Every client tick: opens the microphone and speaker when the call connects and closes them when it ends. */
    public static void tick(Minecraft mc) {
        boolean now = Calls.state == Calls.State.ACTIVE && !Calls.testing;
        if (now && !active) start();
        else if (!now && active) stop();
        SvcCall.tick(mc);
        float volume = speakerMuted ? 0 : Levels.voice(PhoneConfig.get().callVolume);
        Speaker s = speaker;
        if (s != null) s.volume(volume);
        synchronized (VOICES) {
            VOICES.forEach((nick, voice) -> voice.volume(Messenger.blocked(nick) ? 0 : volume));
        }
    }

    private static void start() {
        sharing = false; // never on by itself in a new call
        peerCameraOff = false; // the own switches are cleared when a call ends, so a tap before this is kept
        peerPictureAt = 0;
        quiet = 0;
        speaker = Calls.room.isEmpty() ? Speaker.forCall() : null;
        mic = Mic.open(CallMedia::heard);
        noMic = mic == null;
        active = true;
    }

    private static void stop() {
        active = false;
        sharing = false;
        if (mic != null) mic.close();
        mic = null;
        if (speaker != null) speaker.close();
        speaker = null;
        synchronized (VOICES) {
            VOICES.values().forEach(Speaker::close);
            VOICES.clear();
        }
        HEARD.clear();
        PEER.clear();
        OWN.clear();
        Selfie.release(Apps.PHONE);
    }

    /** Microphone thread. */
    private static void heard(short[] frame) {
        if (!active) return;
        boolean carried = SvcCall.carries();
        boolean open = !micMuted && !carried && dev.vlads.uphone.ui.Talk.open();
        short[] own = open ? frame : null;
        // On speaker, the call goes on to the players nearby; and those beside who hold their key are heard in it.
        Loud.share(own);
        short[] out = carried ? null : Loud.mix(own, Loud.besides());
        if (out == null) return;
        long sum = 0;
        for (short s : out) sum += (long) s * s;
        quiet = Math.sqrt(sum / (double) out.length) < QUIET ? quiet + 1 : 0;
        if (quiet > HANGOVER) return;
        byte[] block = Adpcm.encode(out, out.length, step);
        byte[] sent = new byte[block.length + 1];
        sent[0] = AUDIO;
        System.arraycopy(block, 0, sent, 1, block.length);
        Relay.sendMedia(sent);
    }

    /** A frame from the relay, on the socket's thread. */
    static void receive(byte[] data) {
        if (data.length > 0 && data[0] == MUSIC) {
            Broadcast.receive(data); // a phone playing nearby, in a call or not
            return;
        }
        if (data.length > 0 && (data[0] == 6 || data[0] == 7)) {
            Radio.receive(data); // a station tuned in to, in a call or not
            return;
        }
        if (data.length > 0 && data[0] == SvcCall.OFFER) {
            SvcCall.offered(data);
            return;
        }
        if (!active || data.length < 2) return;
        if (data[0] == GROUP) {
            voice(data);
        } else if (data[0] == AUDIO) {
            audioReceived++;
            Speaker s = speaker;
            if (s != null && !speakerMuted && data.length <= 4096) {
                short[] pcm = Adpcm.decode(data, 1);
                s.play(pcm);
                Loud.remote(pcm);
            }
        } else if (data[0] == VIDEO && data.length == 2) {
            peerCameraOff = true; // their camera is off: not a picture, just the news
            waiting.set(null);
            peerPictureAt = 0;
        } else if (data[0] == VIDEO && data.length <= MAX_VIDEO_BYTES + 1) {
            peerCameraOff = false;
            if (!Calls.video && Calls.room.isEmpty()) Minecraft.getInstance().execute(Calls::peerStartedVideo); // a voice call turns into a video one
            // Only the newest picture waits: faster than they can be shown, they replace each other, not pile up.
            if (waiting.getAndSet(data) == null) Frames.WORKER.execute(CallMedia::showPeer);
        }
    }

    /** Group voice from the relay: 3, the length of the nick, the nick, then an ordinary voice frame. */
    private static void voice(byte[] data) {
        int at = 2 + (data[1] & 255); // where the frame starts
        if (data.length < at + 2 || data[at] != AUDIO || data.length - at > 4096) return;
        String nick = new String(data, 2, at - 2, java.nio.charset.StandardCharsets.US_ASCII).toLowerCase(java.util.Locale.ROOT);
        audioReceived++;
        HEARD.put(nick, System.currentTimeMillis());
        synchronized (VOICES) {
            if (!active) return;
            Speaker s = VOICES.get(nick);
            if (s == null) {
                if (VOICES.size() >= MAX_VOICES) return;
                VOICES.put(nick, s = Speaker.forCall());
                s.volume(0); // the next tick sets it, and keeps a blocked player silent
            }
            short[] pcm = Adpcm.decode(data, at + 1);
            s.play(pcm);
            if (!speakerMuted) Loud.remote(pcm);
        }
    }

    private static void showPeer() {
        byte[] data = waiting.getAndSet(null);
        if (data == null || !active) return;
        try {
            NativeImage img = Frames.decodeRemote(java.util.Arrays.copyOfRange(data, 1, data.length), VIDEO_HEIGHT);
            if (!active) {
                img.close();
                return;
            }
            PEER.offer(img);
            peerPictureAt = System.currentTimeMillis();
            videoReceived++;
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.debug("Bad call picture", e);
        }
    }

    /** The shared screen is in sight and being sent. */
    public static boolean showingScreen() {
        return sharing && active && Calls.video && Phone.INSTANCE.screenArea() != null;
    }

    /** Called when the whole frame is drawn, phone and all: a shared screen is cut from it. */
    public static void frameDrawn() {
        if (!sharing || !active || !Calls.video || videoBusy) return;
        long now = System.nanoTime();
        float[] area = Phone.INSTANCE.screenArea();
        if (area == null) { // nothing of it to show: say so, rather than leave the last picture standing there
            if (now - cameraOffSentAt > 1_000_000_000L) {
                cameraOffSentAt = now;
                Relay.sendMedia(new byte[]{VIDEO, 0});
            }
            return;
        }
        if (now - videoAt < SHARE_EVERY_NS) return;
        videoAt = now;
        videoBusy = true;
        Frames.grab(false, img -> Frames.WORKER.execute(() -> {
            try (img; NativeImage cut = Frames.cutRect(img, area[0], area[1], area[2], area[3], SHARE_HEIGHT)) {
                // Words have to stay readable: the best quality that still fits a frame.
                byte[] jpeg = Frames.jpeg(cut, 0.75f);
                for (float quality = 0.55f; jpeg.length > MAX_VIDEO_BYTES && quality > 0.2f; quality -= 0.15f) {
                    jpeg = Frames.jpeg(cut, quality);
                }
                if (jpeg.length <= MAX_VIDEO_BYTES && active && sharing) {
                    byte[] out = new byte[jpeg.length + 1];
                    out[0] = VIDEO;
                    System.arraycopy(jpeg, 0, out, 1, jpeg.length);
                    Relay.sendMedia(out);
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Could not send the screen", e);
            } finally {
                videoBusy = false;
            }
        }));
    }

    /** Called when the world is drawn: in a video call that is what the other side sees. */
    public static void worldDrawn() {
        // With a painted background up no pictures go: the other phone draws the scene and the player itself.
        if (!active || !Calls.video || sharing || videoBusy || background > 0 || !Phone.INSTANCE.isOut()) return;
        long now = System.nanoTime();
        if (cameraOff) {
            if (now - cameraOffSentAt > 1_000_000_000L) {
                cameraOffSentAt = now;
                Relay.sendMedia(new byte[]{VIDEO, 0});
                OWN.clear();
            }
            return;
        }
        if (now - videoAt < VIDEO_EVERY_NS) return;
        videoAt = now;
        videoBusy = true;
        Frames.grab(true, img -> Frames.WORKER.execute(() -> {
            try (img; NativeImage cut = Frames.cut(img, Phone.COL / (float) Phone.H, 1, VIDEO_HEIGHT)) {
                byte[] jpeg = Frames.jpeg(cut, 0.55f);
                if (jpeg.length <= MAX_VIDEO_BYTES && active && !cameraOff) {
                    byte[] out = new byte[jpeg.length + 1];
                    out[0] = VIDEO;
                    System.arraycopy(jpeg, 0, out, 1, jpeg.length);
                    Relay.sendMedia(out);
                    OWN.offer(Frames.cut(cut, Phone.COL / (float) Phone.H, 1, VIDEO_HEIGHT));
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Could not send a call picture", e);
            } finally {
                videoBusy = false;
            }
        }));
    }
}
