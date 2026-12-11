package dev.vlads.uphone.net;

import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;

/**
 * A call between two players on the same Minecraft server goes through a group of Simple Voice Chat, made for that
 * call and left after it. One side makes the group and tells the other its password over the call itself, which the
 * relay hands to nobody else. A phone stops sending its own voice only while it sees just the two of them in the
 * group, and starts again if that ends: no Simple Voice Chat, groups switched off on the server, another server or a
 * voice-activated microphone muted in Simple Voice Chat all mean the call goes on as before. Someone already in a
 * group of their own is left there. Push-to-talk stays push-to-talk: the call screen names the key.
 */
public final class SvcCall {
    /** The kind of the call frame with the group: its id and password. An older phone ignores it. */
    static final byte OFFER = 6;
    private static final String NAME = "UPhone-";
    private static final long GIVE_UP_MS = 20_000, GONE_MS = 3_000, AGAIN_MS = 2_000;
    private static final boolean PRESENT = FabricLoader.getInstance().isModLoaded("voicechat");

    private record Offer(UUID group, String password) {
    }

    /** From the socket's thread; null until the other side has named its group. */
    private static volatile Offer offer;
    private static volatile boolean carries;
    private static boolean broken, done, in;
    private static String name, password;
    private static UUID group;
    /** {@code call}: the {@link Calls#since} of the call all this belongs to; 0 outside one. */
    private static long call, askedAt, sentAt, goneAt;
    /** Whether the call's microphone button has muted Simple Voice Chat. */
    private static boolean muted;
    /** The other player while the call's speaker button has silenced them, and how loud they were; else null. */
    private static UUID silenced;
    private static double volume;
    /** The last call's group, while its answer may still be on the way: not to be left sitting in it. */
    private static String left;
    private static long leftAt;

    private SvcCall() {
    }

    /** True while the own voice goes through Simple Voice Chat, and the phone's own microphone stays quiet. */
    public static boolean carries() {
        return carries;
    }

    /** The key to hold to be heard while Simple Voice Chat carries the call, or null when none is needed. */
    public static String talkKey() {
        return !carries || Svc.voiceActivated() ? null : Svc.talkKey();
    }

    /** The game is closing: Simple Voice Chat keeps its settings, so what the call changed is put back now. */
    public static void stop() {
        if (!PRESENT || broken || call == 0) return;
        try {
            leave();
        } catch (Throwable e) {
            UPhone.LOG.warn("Could not restore Simple Voice Chat", e);
        }
    }

    /** A call frame of kind {@link #OFFER}, on the socket's thread. */
    static void offered(byte[] data) {
        if (data.length < 18 || data.length > 17 + 24) return;
        ByteBuffer b = ByteBuffer.wrap(data, 1, 16);
        offer = new Offer(new UUID(b.getLong(), b.getLong()), new String(data, 17, data.length - 17, StandardCharsets.US_ASCII));
    }

    /** Every client tick. */
    static void tick(Minecraft mc) {
        if (!PRESENT || broken) return;
        try {
            boolean two = Calls.state == Calls.State.ACTIVE && Calls.room.isEmpty() && !Calls.testing;
            if (call != 0 && (!two || call != Calls.since || mc.getConnection() == null)) over();
            if (call == 0 && left != null) sweep();
            if (!two) {
                offer = null;
            } else if (mc.player != null && mc.getConnection() != null) {
                during(mc);
            }
        } catch (Throwable e) { // another version of Simple Voice Chat: the phone's own voice still works
            UPhone.LOG.warn("Calls cannot use this Simple Voice Chat", e);
            broken = true;
            carries = false;
        }
    }

    /** Leaves a group of the last call that the server answered about only after it had ended. */
    private static void sweep() {
        if (System.currentTimeMillis() - leftAt > GIVE_UP_MS) {
            left = null;
        } else if (Svc.ready() && Svc.mine() != null && left.equals(Svc.name(Svc.mine()))) {
            Svc.leave();
            left = null;
        }
    }

    private static void during(Minecraft mc) {
        long now = System.currentTimeMillis();
        call = Calls.since;
        if (done || !Svc.ready()) {
            carries = false;
            return;
        }
        UUID peer = null;
        for (var info : mc.getConnection().getOnlinePlayers()) {
            if (info.getProfile().name().equalsIgnoreCase(Calls.peer)) peer = info.getProfile().id();
        }
        UUID mine = Svc.mine(), theirs = peer == null ? null : Svc.of(peer);
        boolean maker = Messenger.me().compareToIgnoreCase(Calls.peer) < 0; // one of the two, the same on both phones

        if (group != null && group.equals(mine)) {
            in = true;
        } else if (in) {
            giveUp(); // the player left the group by hand, or the server dropped it
            return;
        } else if (maker) {
            make(peer, mine, theirs, now);
        } else {
            join(peer, mine, theirs, now);
        }

        if (in && !Svc.onlyTwo(group, peer)) { // somebody else was let into the group
            giveUp();
        } else if (in && group.equals(theirs) && Svc.usable(peer)) {
            goneAt = 0;
            carries = true;
            switches(peer);
        } else if (carries || goneAt != 0) { // the other one is gone from the group: the phone's own voice takes over
            carries = false;
            if (goneAt == 0) goneAt = now;
            else if (now - goneAt > GONE_MS) giveUp();
        } else if (askedAt != 0 && now - askedAt > GIVE_UP_MS) {
            giveUp();
        } else if (maker && in && now - sentAt > AGAIN_MS) {
            sentAt = now;
            send();
        }
    }

    private static void make(UUID peer, UUID mine, UUID theirs, long now) {
        if (name == null) {
            // Not if either is in a group already: that is where they want to be.
            if (peer == null || mine != null || theirs != null || Svc.silent() || !Svc.usable(peer)) return;
            byte[] bytes = new byte[10];
            new SecureRandom().nextBytes(bytes);
            name = NAME + HexFormat.of().formatHex(bytes, 0, 2);
            password = HexFormat.of().formatHex(bytes, 2, 10);
            askedAt = now;
            Svc.create(name, password);
        } else if (mine != null && name.equals(Svc.name(mine))) {
            group = mine;
            in = true;
        }
    }

    private static void join(UUID peer, UUID mine, UUID theirs, long now) {
        Offer o = offer;
        // Only the group the other player is seen in, so this is their server and their group.
        if (o == null || peer == null || mine != null || !o.group().equals(theirs) || now - sentAt < AGAIN_MS
                || Svc.silent() || !Svc.usable(peer)) return;
        String there = Svc.name(o.group());
        if (there == null || !there.startsWith(NAME) || !Svc.onlyTwo(o.group(), peer)) return;
        sentAt = now;
        if (askedAt == 0) askedAt = now;
        name = there;
        group = o.group();
        Svc.join(o.group(), o.password());
    }

    private static void send() {
        byte[] secret = password.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer b = ByteBuffer.allocate(17 + secret.length);
        b.put(OFFER).putLong(group.getMostSignificantBits()).putLong(group.getLeastSignificantBits()).put(secret);
        Relay.sendMedia(b.array());
    }

    /** The call's own mute buttons work on Simple Voice Chat while it carries the call. */
    private static void switches(UUID peer) {
        // Push-to-talk has no mute: not holding the key is the mute.
        if (CallMedia.micMuted) {
            if (!muted && Svc.voiceActivated() && !Svc.muted()) {
                Svc.setMuted(true);
                muted = true;
            }
        } else if (muted) {
            Svc.setMuted(false);
            muted = false;
        }
        if (CallMedia.speakerMuted != (silenced != null)) {
            if (CallMedia.speakerMuted) {
                silenced = peer;
                volume = Svc.volume(peer);
                Svc.setVolume(peer, 0);
            } else {
                restoreVolume();
            }
        }
    }

    private static void restoreVolume() {
        if (silenced != null) Svc.setVolume(silenced, volume);
        silenced = null;
    }

    /** Back to the phone's own voice for the rest of this call. */
    private static void giveUp() {
        done = true;
        leave();
    }

    private static void leave() {
        carries = false;
        if (muted) Svc.setMuted(false);
        muted = false;
        restoreVolume();
        // Only out of the group this call put the player in.
        if (group != null && Svc.ready() && group.equals(Svc.mine())) Svc.leave();
        group = null;
        in = false;
    }

    private static void over() {
        // The group was asked for, but its answer had not come yet.
        if (!done && group == null && name != null && Svc.ready() && Svc.mine() != null && name.equals(Svc.name(Svc.mine()))) {
            group = Svc.mine();
        }
        leave();
        left = name;
        leftAt = System.currentTimeMillis();
        done = false;
        name = password = null;
        offer = null;
        call = askedAt = sentAt = goneAt = 0;
    }

    /** Everything that names Simple Voice Chat's classes, loaded only when the mod is there. */
    private static final class Svc {
        static boolean ready() {
            var client = de.maxhenkel.voicechat.voice.client.ClientManager.getClient();
            return client != null && client.getConnection() != null && client.getConnection().isInitialized()
                    && client.getConnection().isConnected();
        }

        private static de.maxhenkel.voicechat.voice.client.ClientPlayerStateManager state() {
            return de.maxhenkel.voicechat.voice.client.ClientManager.getPlayerStateManager();
        }

        static UUID mine() {
            return state().getGroupID();
        }

        static UUID of(UUID player) {
            return state().getGroup(player);
        }

        /** Both of them can hear and be heard through Simple Voice Chat. */
        static boolean usable(UUID peer) {
            var s = state();
            // No state: the other player is not in this server's voice chat, even if the tab list names them.
            return !s.isDisabled() && !s.isDisconnected() && s.getState(peer) != null && !s.isPlayerDisabled(peer)
                    && !s.isPlayerDisconnected(peer);
        }

        static boolean onlyTwo(UUID group, UUID peer) {
            var s = state();
            for (var other : s.getPlayerStates(false)) {
                if (group.equals(other.getGroup()) && !other.getUuid().equals(peer) && !other.getUuid().equals(s.getOwnID())) {
                    return false;
                }
            }
            return true;
        }

        static String name(UUID group) {
            var g = de.maxhenkel.voicechat.voice.client.ClientManager.getGroupManager().getGroup(group);
            return g == null ? null : g.getName();
        }

        static boolean muted() {
            return state().isMuted();
        }

        static void setMuted(boolean on) {
            state().setMuted(on);
        }

        static boolean voiceActivated() {
            return de.maxhenkel.voicechat.VoicechatClient.CLIENT_CONFIG.microphoneActivationType.get()
                    == de.maxhenkel.voicechat.voice.client.MicrophoneActivationType.VOICE;
        }

        /** Not heard whatever they do. The mute switch means nothing to push-to-talk, and starts out on. */
        static boolean silent() {
            return voiceActivated() && muted();
        }

        static String talkKey() {
            return de.maxhenkel.voicechat.voice.client.KeyEvents.KEY_PTT.getTranslatedKeyMessage().getString();
        }

        static double volume(UUID player) {
            return de.maxhenkel.voicechat.VoicechatClient.PLAYER_VOLUME_CONFIG.getVolume(player);
        }

        static void setVolume(UUID player, double volume) {
            de.maxhenkel.voicechat.VoicechatClient.PLAYER_VOLUME_CONFIG.setVolume(player, volume);
        }

        static void create(String name, String password) {
            send(new de.maxhenkel.voicechat.net.CreateGroupPacket(name, password, de.maxhenkel.voicechat.api.Group.Type.NORMAL));
        }

        static void join(UUID group, String password) {
            send(new de.maxhenkel.voicechat.net.JoinGroupPacket(group, password));
        }

        static void leave() {
            send(new de.maxhenkel.voicechat.net.LeaveGroupPacket());
        }

        private static void send(de.maxhenkel.voicechat.net.Packet<?> packet) {
            de.maxhenkel.voicechat.net.ClientServerNetManager.sendToServer(packet);
        }
    }
}
