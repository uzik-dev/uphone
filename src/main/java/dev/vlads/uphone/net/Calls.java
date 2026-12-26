package dev.vlads.uphone.net;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.audio.Ringtones;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Battery;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.Quiet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.sounds.SoundEvents;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One call at a time. The relay passes the invite / accept / decline / end signals along and, once a call is
 * connected, the voice and the pictures ({@link CallMedia}); each phone keeps the call's state itself. A group
 * call is a room named after the group chat: members join and leave it, and it carries voice only.
 */
public final class Calls {
    public enum State { IDLE, OUTGOING, INCOMING, ACTIVE }

    private static final long RING_MS = 35_000, JOIN_MS = 8_000;

    public static State state = State.IDLE;
    /** The other player, or in a group call the group's name. */
    public static String peer = "";
    /** The group chat of a group call; empty in a call between two. */
    public static String room = "";
    /** Who is in the group call of each chat right now, as the relay tells it. */
    private static final Map<String, List<String>> ROOMS = new HashMap<>();
    public static boolean video;
    /** The caller's name is borrowed: nobody of that name need be online for the call to go on. */
    private static boolean unlisted;
    public static long since;
    /** What happened to the last call ("Bob declined"); shown on the call list for a few seconds. */
    public static String notice = "";
    public static long noticeAt;

    /** Game tests set this: no relay is running there, and the call must not drop for that. */
    public static boolean testing;
    private static long lastRing;
    /** What shows an incoming call that came during a fight and has not been shown yet; null otherwise. */
    private static Runnable unannounced;

    private Calls() {
    }

    public static void init() {
        Messenger.HANDLERS.put("call", Calls::handle);
        Messenger.HANDLERS.put("group_call", Calls::handleGroup);
    }

    /** True while a video call is connected. */
    public static boolean inVideo() {
        return state == State.ACTIVE && video;
    }

    /** True while a voice call is connected. */
    public static boolean inVoice() {
        return state == State.ACTIVE && !video;
    }

    public static boolean busy() {
        return state != State.IDLE;
    }

    /** In a connected call between two: the player turns the camera on (a voice call becomes a video call). */
    public static void enableVideo() {
        if (state != State.ACTIVE || video || !room.isEmpty()) return;
        video = true;
        CallMedia.cameraOff = false;
    }

    /**
     * The other side sent a picture in a voice call: the call turns into a video one here too, with the own camera off
     * until the player turns it on (nothing of this player's game is sent by itself).
     */
    static void peerStartedVideo() {
        if (state != State.ACTIVE || video || !room.isEmpty()) return;
        video = true;
        CallMedia.cameraOff = true;
    }

    /** An incoming call that shows and sounds: not one that waits for a fight to end. */
    public static boolean ringing() {
        return state == State.INCOMING && !Quiet.fighting();
    }

    /** Shows an incoming call, at once or when the fight is over. */
    private static void announce(Runnable show) {
        if (Quiet.fighting()) {
            unannounced = show;
        } else {
            unannounced = null;
            show.run();
        }
    }

    public static void start(String nick, boolean withVideo) {
        if (busy() || !(Relay.status() == Relay.Status.ONLINE) || Messenger.blocked(nick)) return;
        room = "";
        peer = nick;
        video = withVideo;
        unlisted = false;
        state = State.OUTGOING;
        since = System.currentTimeMillis();
        signal("invite");
    }

    /** Starts the group's call, or joins the one going on. */
    public static void startGroup(Messenger.Chat chat) {
        if (busy() || Relay.status() != Relay.Status.ONLINE || Messenger.blocked(chat)) return;
        room = chat.id;
        peer = chat.title();
        video = false;
        state = State.ACTIVE;
        since = System.currentTimeMillis();
        groupSignal("join");
    }

    /** Everyone in that chat's call, this player included; empty when there is none. */
    public static List<String> inRoom(String chat) {
        return ROOMS.getOrDefault(chat, List.of());
    }

    /** Ends a call here without a word: the line it was on is gone. */
    static void reset() {
        if (busy()) finish(I18n.get("uphone.call.lost"));
        unannounced = null;
    }

    static void forgetRooms() {
        ROOMS.clear();
    }

    static void forgetRoom(String chat) {
        ROOMS.remove(chat);
    }

    static void readRooms(JsonObject rooms) {
        ROOMS.clear();
        if (rooms == null) return; // an older relay
        for (var e : rooms.entrySet()) ROOMS.put(e.getKey(), names(e.getValue().getAsJsonArray()));
    }

    private static List<String> names(JsonArray arr) {
        List<String> out = new ArrayList<>();
        for (var e : arr) out.add(e.getAsString());
        return out;
    }

    private static void groupSignal(String op) {
        JsonObject o = Relay.json("group_call");
        o.addProperty("chat", room);
        o.addProperty("op", op);
        Relay.send(o);
    }

    private static void handleGroup(JsonObject m) {
        String chat = m.get("chat").getAsString();
        switch (m.get("op").getAsString()) {
            case "state" -> {
                List<String> nicks = names(m.getAsJsonArray("nicks"));
                if (nicks.isEmpty()) ROOMS.remove(chat);
                else ROOMS.put(chat, nicks);
                if (state == State.ACTIVE && chat.equals(room)) CallMedia.members(nicks);
                if (nicks.isEmpty() && state == State.INCOMING && chat.equals(room)) finish(I18n.get("uphone.call.missed", peer));
            }
            case "ring" -> {
                String from = m.get("from").getAsString();
                // A muted group does not pull the phone out: its chat shows the call, to join when wanted. Nor does a
                // flat one, which could not show the card.
                if (busy() || Minecraft.getInstance().player == null || Battery.dead() || Messenger.muted(chat)
                        || Messenger.blocked(chat) || Messenger.blocked(from)) return;
                Messenger.Chat c = Messenger.chat(chat);
                room = chat;
                peer = c == null ? from : c.title();
                video = false;
                state = State.INCOMING;
                since = System.currentTimeMillis();
                announce(() -> {
                    Phone.INSTANCE.takeOut(); // the call drops down as a card over whatever is on screen
                    Banner.notify(Apps.PHONE, peer, I18n.get("uphone.call.group_from", PhoneConfig.nameOf(from)));
                });
            }
            case "full" -> {
                if (chat.equals(room)) finish(I18n.get("uphone.call.full"));
            }
            default -> {
            }
        }
    }

    public static void accept() {
        if (state != State.INCOMING) return;
        unannounced = null;
        if (room.isEmpty()) signal("accept");
        else groupSignal("join");
        state = State.ACTIVE;
        since = System.currentTimeMillis();
    }

    /**
     * The player turns an incoming call down: a call between two is answered with a message that says they are in
     * the game, unless that is switched off.
     */
    public static void decline() {
        if (state != State.INCOMING) return;
        // An answer to a borrowed name would go to whoever really has it.
        if (room.isEmpty() && !unlisted && PhoneConfig.get().autoReply) {
            dev.vlads.uphone.apps.ChatSync.autoReply(peer, I18n.get("uphone.call.auto_reply"));
        }
        end();
    }

    /** Decline an incoming call, cancel an outgoing one or hang up. */
    public static void end() {
        if (!busy()) return;
        if (room.isEmpty()) signal(state == State.INCOMING ? "decline" : "end");
        else if (state == State.ACTIVE) groupSignal("leave"); // declining a group call tells nobody
        finish(null);
    }

    private static void signal(String op) {
        JsonObject o = Relay.json("call");
        o.addProperty("to", peer);
        o.addProperty("op", op);
        o.addProperty("video", video);
        if (op.equals("invite")) Dark.sign(o);
        Relay.send(o);
    }

    private static void finish(String why) {
        // An incoming call that gave up while it was held back is a missed one, and says so after the fight.
        if (why != null && state == State.INCOMING && (unannounced != null || Quiet.fighting())) {
            why = I18n.get("uphone.call.missed", peer);
            if (!Messenger.muted(room.isEmpty() ? peer : room)) Banner.missedCall(peer);
        } else if (why != null && state == State.INCOMING && room.isEmpty() && !Messenger.muted(peer)) {
            why = I18n.get("uphone.call.missed", peer);
            Banner.missed(peer, video);
        }
        unannounced = null;
        if (why != null) {
            notice = why;
            noticeAt = System.currentTimeMillis();
        }
        state = State.IDLE;
        room = "";
        CallMedia.micMuted = CallMedia.speakerMuted = CallMedia.cameraOff = false;
    }

    static void handle(JsonObject m) {
        String from = m.get("from").getAsString(), op = m.get("op").getAsString();
        boolean vid = m.has("video") && m.get("video").getAsBoolean();
        switch (op) {
            case "invite" -> {
                unlisted = m.has("unlisted");
                if (state == State.OUTGOING && from.equalsIgnoreCase(peer)) {
                    signal("accept");
                    state = State.ACTIVE;
                    since = System.currentTimeMillis();
                    return;
                }
                if (busy() || Minecraft.getInstance().player == null || Battery.dead() || Messenger.blocked(from)) {
                    // Talking to someone else: the caller is turned away, and this phone notes who it was.
                    if (busy() && Minecraft.getInstance().player != null && !from.equalsIgnoreCase(peer)
                            && !Messenger.blocked(from) && !Messenger.muted(from)) Banner.missed(from, vid);
                    JsonObject o = Relay.json("call");
                    o.addProperty("to", from);
                    o.addProperty("op", "decline");
                    Relay.send(o);
                    return;
                }
                room = "";
                peer = from;
                video = vid;
                state = State.INCOMING;
                since = System.currentTimeMillis();
                announce(() -> {
                    Phone.INSTANCE.takeOut();
                    if (!Messenger.muted(from)) Banner.notify(Apps.PHONE, from, I18n.get(vid ? "uphone.call.incoming_video" : "uphone.call.incoming"));
                });
            }
            case "accept" -> {
                if (state == State.OUTGOING && from.equalsIgnoreCase(peer)) {
                    state = State.ACTIVE;
                    since = System.currentTimeMillis();
                }
            }
            case "decline" -> {
                if (busy() && room.isEmpty() && from.equalsIgnoreCase(peer)) finish(I18n.get("uphone.call.declined", peer));
            }
            case "end" -> {
                if (busy() && room.isEmpty() && from.equalsIgnoreCase(peer)) finish(I18n.get("uphone.call.ended", peer));
            }
            case "unavailable" -> {
                if (state == State.OUTGOING && from.equalsIgnoreCase(peer)) finish(I18n.get("uphone.call.unavailable", peer));
            }
            default -> {
            }
        }
    }

    public static void tick(Minecraft mc) {
        CallMedia.tick(mc);
        // Decided from the state every tick, so that it stops however the ringing ended.
        Ringtones.ring(!testing && mc.player != null && ringing() && !Messenger.muted(room.isEmpty() ? peer : room));
        if (!busy()) return;
        if (mc.player == null) { // left the world: the microphone must not stay open behind the menu
            // A call still held back by a fight was never seen: it is a missed one.
            if (unannounced != null && !Messenger.muted(room.isEmpty() ? peer : room)) Banner.missedCall(peer);
            end();
            return;
        }
        long now = System.currentTimeMillis();
        if (testing) return;
        if (!(Relay.status() == Relay.Status.ONLINE)) {
            finish(I18n.get("uphone.call.lost"));
            return;
        }
        if ((state == State.OUTGOING || state == State.INCOMING) && now - since > RING_MS) {
            if (state == State.OUTGOING) signal("end");
            finish(I18n.get(state == State.INCOMING ? "uphone.call.missed" : "uphone.call.noanswer", peer));
            return;
        }
        // The relay never took us into the group call (no such chat, or it dropped the request).
        if (state == State.ACTIVE && !room.isEmpty() && now - since > JOIN_MS
                && inRoom(room).stream().noneMatch(Messenger.me()::equalsIgnoreCase)) {
            finish(I18n.get("uphone.call.lost"));
            return;
        }
        if (state == State.ACTIVE && room.isEmpty() && !unlisted && !Messenger.online(peer)) {
            finish(I18n.get("uphone.call.ended", peer));
            return;
        }
        if (unannounced != null && !Quiet.fighting()) announce(unannounced);
        if (state == State.OUTGOING && now - lastRing > 2800) {
            lastRing = now;
            Phone.sound(SoundEvents.NOTE_BLOCK_FLUTE.value(), 1.2f, 0.4f);
        }
    }
}
