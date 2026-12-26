package dev.vlads.uphone.net;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * UDrop: a photo handed to a player standing nearby. It travels as an ordinary photo of their direct chat, marked
 * so that their phone can say it came from close by; an older phone shows a plain photo. Only on a tap of the
 * player's. Game thread.
 */
public final class Drop {
    /** How close a player has to stand to be offered. */
    private static final double REACH = 16;
    /** Written where a photo's length goes, which means nothing for a picture; the relay hands it on as it is. */
    private static final int MARK = 1;
    /** How long the relay has to open the chat. */
    private static final long WAIT_MS = 10_000;

    private record Waiting(String nick, byte[] jpeg, int w, int h, long at, Consumer<Boolean> done) {
    }

    private static final List<Waiting> WAITING = new ArrayList<>();

    private Drop() {
    }

    /** Another line: a photo waiting for its chat is not sent over it. */
    static void forget() {
        List<Waiting> dropped = List.copyOf(WAITING);
        WAITING.clear();
        dropped.forEach(w -> w.done.accept(false));
    }

    /** The players in sight and in reach whose phones are on the relay, by name. */
    public static List<String> nearby() {
        Minecraft mc = Minecraft.getInstance();
        List<String> out = new ArrayList<>();
        if (mc.player == null || mc.level == null || Relay.status() != Relay.Status.ONLINE) return out;
        for (Player p : mc.level.players()) {
            // Who cannot be seen is not given away by the list.
            if (p == mc.player || p.isSpectator() || p.isInvisibleTo(mc.player) || p.distanceTo(mc.player) > REACH) continue;
            String nick = p.getGameProfile().name();
            if (Messenger.online(nick) && !Messenger.blocked(nick) && !Messenger.hidFromMe(nick)
                    && !nick.equalsIgnoreCase(Messenger.me())) out.add(nick);
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** The newest message of the chat is a photo handed over by someone who really is close by. */
    public static boolean arrived(Messenger.Chat chat) {
        Minecraft mc = Minecraft.getInstance();
        if (chat.group() || chat.last == null || chat.last.media == null || mc.player == null || mc.level == null) return false;
        Messenger.Media media = chat.last.media;
        if (!media.kind().equals("photo") || media.ms() != MARK) return false;
        for (Player p : mc.level.players()) {
            // Twice the reach: both may have walked on since the tap.
            if (p.getGameProfile().name().equalsIgnoreCase(chat.last.from)) return p.distanceTo(mc.player) <= REACH * 2;
        }
        return false;
    }

    /** Shrinks the picture to a size the relay takes and sends it; {@code done} hears whether it left. */
    public static void send(String nick, Path file, Consumer<Boolean> done) {
        String line = Relay.scope();
        Frames.WORKER.execute(() -> {
            try (NativeImage img = Frames.decode(Files.readAllBytes(file), 960)) {
                float quality = 0.85f;
                byte[] jpeg = Frames.jpeg(img, quality);
                while (jpeg.length > 250_000 && quality > 0.3f) jpeg = Frames.jpeg(img, quality -= 0.15f);
                Waiting w = new Waiting(nick, jpeg, img.getWidth(), img.getHeight(), System.currentTimeMillis(), done);
                Minecraft.getInstance().execute(() -> {
                    if (line.equals(Relay.scope())) start(w);
                    else done.accept(false);
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not send the photo {}", file, e);
                Minecraft.getInstance().execute(() -> done.accept(false));
            }
        });
    }

    private static Messenger.Chat chatWith(String nick) {
        for (Messenger.Chat c : Messenger.chats()) if (c.direct() && c.title().equalsIgnoreCase(nick)) return c;
        return null;
    }

    private static void start(Waiting w) {
        Messenger.Chat chat = chatWith(w.nick);
        if (chat != null) {
            deliver(chat, w);
            return;
        }
        Messenger.openDmQuietly(w.nick); // the first message between the two: the chat comes first
        WAITING.add(w);
    }

    private static void deliver(Messenger.Chat chat, Waiting w) {
        w.done.accept(Messenger.sendMedia(chat, "photo", w.jpeg, w.w, w.h, MARK));
    }

    /** Every tick: sends what was waiting for its chat. */
    public static void tick() {
        if (WAITING.isEmpty()) return;
        for (Waiting w : List.copyOf(WAITING)) {
            Messenger.Chat chat = chatWith(w.nick);
            if (chat != null) {
                WAITING.remove(w);
                deliver(chat, w);
            } else if (System.currentTimeMillis() - w.at > WAIT_MS) {
                WAITING.remove(w);
                w.done.accept(false);
            }
        }
    }
}
