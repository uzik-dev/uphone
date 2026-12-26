package dev.vlads.uphone.net;

import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.apps.Peer;
import dev.vlads.uphone.audio.Mic;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Talk;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The speakerphone of a call. With it on, the call comes out of the phone loud: what the other side says and what the
 * player says goes on to the players nearby who have the mod, as sound from where the player stands (through the same
 * channel as music, so the relay needs nothing new). And the other way: a player near a phone on speaker who holds the
 * talk key is heard in that call too. That is only ever by their own hand: nothing of anyone's microphone is taken
 * unless they hold the key, within {@link #REACH} blocks of a phone that has said it is on speaker, and a note on the
 * screen says whom they are speaking to.
 */
public final class Loud {
    /** How near a player has to stand to be heard by, or to speak into, a call on speaker. */
    public static final double REACH = 6;
    private static final long TELL_MS = 2000, FRESH_MS = 6000, TALK_FRESH_MS = 4000, HINT_EVERY_MS = 120_000;
    private static final int KEEP = 5, QUIET = 400, HANG = 6;

    private static volatile boolean on;

    // ---- the one on speaker: what goes out, and what comes in from those beside ----

    /** Frames of the other side, waiting to go out with the next ones of the microphone. */
    private static final ArrayDeque<short[]> REMOTE = new ArrayDeque<>(), BESIDE = new ArrayDeque<>();
    private static int hang;
    /** Players beside whose voice is taken into the call now: set on the game thread, read on the socket's. */
    private static volatile Set<String> allowed = Set.of();
    private static final Map<String, Long> TALKING = new HashMap<>();
    private static long toldAt;

    // ---- the one beside: whose speaker is near, and the own microphone while the key is held ----

    private static final Map<String, Long> LOUD_NEAR = new HashMap<>();
    private static final Map<String, Long> HINTED = new HashMap<>();
    private static Mic mic;
    private static volatile String talkTo;
    private static long talkToldAt;

    private Loud() {
    }

    public static void init() {
        Peer.on("loud", (from, o) -> {
            synchronized (LOUD_NEAR) {
                if (!o.has("on") || o.get("on").getAsInt() == 0) LOUD_NEAR.remove(from.toLowerCase(Locale.ROOT));
                else if (LOUD_NEAR.size() < 64) LOUD_NEAR.put(from.toLowerCase(Locale.ROOT), System.currentTimeMillis());
            }
        });
        Peer.on("loudtalk", (from, o) -> {
            String key = from.toLowerCase(Locale.ROOT);
            synchronized (TALKING) {
                if (!o.has("on") || o.get("on").getAsInt() == 0) TALKING.remove(key);
                else if (TALKING.size() < 16) TALKING.put(key, System.currentTimeMillis());
            }
        });
    }

    static void forget() {
        synchronized (LOUD_NEAR) {
            LOUD_NEAR.clear();
        }
        synchronized (TALKING) {
            TALKING.clear();
        }
        allowed = Set.of();
    }

    // ---- the switch ----

    public static boolean on() {
        return on;
    }

    public static void toggle() {
        on = !on;
    }

    /** The speakerphone can be used: a call is on, and the phone is not in headphones. */
    public static boolean available() {
        return CallMedia.live() && !PhoneConfig.get().headphones;
    }

    /** On, and in use. Any thread. */
    public static boolean active() {
        return on && available();
    }

    // ---- sound going out and coming in, on the microphone's thread and the socket's ----

    /** A frame of the other side of the call, as it is played. */
    static void remote(short[] frame) {
        if (!active()) return;
        synchronized (REMOTE) {
            REMOTE.add(frame);
            while (REMOTE.size() > KEEP) REMOTE.poll();
        }
    }

    /** A frame of a player beside, if they are heard in the call now. Socket thread. */
    static void beside(String nick, short[] frame) {
        if (!active() || !allowed.contains(nick)) return;
        synchronized (BESIDE) {
            BESIDE.add(frame);
            while (BESIDE.size() > KEEP) BESIDE.poll();
        }
    }

    /** What the players beside have said since the last frame, mixed into one; null for nothing. Microphone's thread. */
    static short[] besides() {
        return drain(BESIDE);
    }

    /**
     * Passes on to the players nearby the voice of the call: the own microphone's frame ({@code own}, null when it is
     * muted or closed) with what the other side said. Microphone's thread, once a frame.
     */
    static void share(short[] own) {
        if (!active()) {
            synchronized (REMOTE) {
                REMOTE.clear();
            }
            synchronized (BESIDE) {
                BESIDE.clear();
            }
            return;
        }
        short[] mixed = mix(own, drain(REMOTE));
        if (mixed == null) return;
        long sum = 0;
        for (short s : mixed) sum += (long) s * s;
        hang = Math.sqrt(sum / (double) mixed.length) > QUIET ? HANG : hang - 1;
        if (hang >= 0) Broadcast.voice(mixed);
    }

    private static short[] drain(ArrayDeque<short[]> queue) {
        short[] all = null;
        synchronized (queue) {
            for (short[] f; (f = queue.poll()) != null; ) all = mix(all, f);
        }
        return all;
    }

    /** Two frames added, as loud as both together would be and no louder than the sound card can take; null when both are. */
    static short[] mix(short[] a, short[] b) {
        if (a == null) return b;
        if (b == null) return a;
        short[] out = new short[Math.max(a.length, b.length)];
        for (int i = 0; i < out.length; i++) {
            int v = (i < a.length ? a[i] : 0) + (i < b.length ? b[i] : 0);
            out[i] = (short) Math.max(-32768, Math.min(32767, v));
        }
        return out;
    }

    // ---- every tick ----

    public static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (mc.player == null || mc.level == null) {
            stopTalking();
            allowed = Set.of();
            return;
        }
        if (!CallMedia.live()) on = false; // a call that ends takes the speaker with it
        speaker(mc, now);
        beside(mc, now);
    }

    /** The one on speaker: tells those near, and works out whose voice may be taken in. */
    private static void speaker(Minecraft mc, long now) {
        if (!active()) {
            allowed = Set.of();
            if (toldAt != 0) { // said once that it is over
                toldAt = 0;
                synchronized (TALKING) {
                    TALKING.clear();
                }
            }
            return;
        }
        List<String> near = new ArrayList<>();
        Set<String> ok = new HashSet<>();
        for (AbstractClientPlayer p : mc.level.players()) {
            if (p == mc.player || mc.player.distanceTo(p) > REACH) continue;
            String nick = p.getGameProfile().name();
            if (Messenger.blocked(nick)) continue;
            near.add(nick);
            String key = nick.toLowerCase(Locale.ROOT);
            Long at;
            synchronized (TALKING) {
                at = TALKING.get(key);
            }
            if (at != null && now - at < TALK_FRESH_MS) ok.add(key);
        }
        allowed = ok;
        if (now - toldAt >= TELL_MS && !near.isEmpty() && Relay.tables()) {
            toldAt = now;
            JsonObject o = new JsonObject();
            o.addProperty("on", 1);
            Peer.sendAll(near, "loud", o);
        }
    }

    /** The one beside: a speaker is near and the talk key is held, so the microphone is opened for that call. */
    private static void beside(Minecraft mc, long now) {
        String target = null;
        if (Talk.held() && !CallMedia.live() && Relay.tables()) {
            double best = REACH + 1;
            for (AbstractClientPlayer p : mc.level.players()) {
                String nick = p.getGameProfile().name(), key = nick.toLowerCase(Locale.ROOT);
                double d = mc.player.distanceTo(p);
                if (p == mc.player || d > REACH || d >= best || Messenger.blocked(nick) || !loudNear(key, now)) continue;
                best = d;
                target = nick;
            }
        }
        if (target == null) {
            stopTalking();
        } else {
            if (mic == null) mic = Mic.open(Broadcast::voice);
            if (mic == null) return;
            if (!target.equalsIgnoreCase(talkTo) || now - talkToldAt >= 1500) {
                talkToldAt = now;
                JsonObject o = new JsonObject();
                o.addProperty("on", 1);
                Peer.send(target, "loudtalk", o);
            }
            talkTo = target;
            mc.gui.hud.setOverlayMessage(Component.literal(I18n.get("uphone.loud.talking", target)), false);
        }
        hint(mc, now);
    }

    private static boolean loudNear(String key, long now) {
        synchronized (LOUD_NEAR) {
            Long at = LOUD_NEAR.get(key);
            return at != null && now - at < FRESH_MS;
        }
    }

    /** A note, now and then, that a phone beside is on speaker and can be spoken into. */
    private static void hint(Minecraft mc, long now) {
        if (talkTo != null || CallMedia.live()) return;
        for (AbstractClientPlayer p : mc.level.players()) {
            String nick = p.getGameProfile().name(), key = nick.toLowerCase(Locale.ROOT);
            if (p == mc.player || mc.player.distanceTo(p) > REACH || Messenger.blocked(nick) || !loudNear(key, now)) continue;
            if (now - HINTED.getOrDefault(key, 0L) < HINT_EVERY_MS) continue;
            HINTED.put(key, now);
            if (HINTED.size() > 64) HINTED.clear();
            Banner.notify(Apps.PHONE, I18n.get("uphone.loud.title"), I18n.get("uphone.loud.hint", nick, Talk.keyName()));
            return;
        }
    }

    private static void stopTalking() {
        if (mic != null) mic.close();
        mic = null;
        String was = talkTo;
        talkTo = null;
        if (was != null && Relay.tables()) {
            JsonObject o = new JsonObject();
            o.addProperty("on", 0);
            Peer.send(was, "loudtalk", o);
        }
    }

    /** The nick whose call on speaker the own microphone is speaking into now, or null. */
    public static String talkTarget() {
        return talkTo;
    }
}
