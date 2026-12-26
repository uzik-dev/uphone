package dev.vlads.uphone.net;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.PhoneModel;
import dev.vlads.uphone.video.Frames;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The pictures players share: the one on their chats ({@link #CHAT}) and the one on their own-picture case
 * ({@link #CASE}). Each phone keeps its own in config/uphone/KIND.jpg and gives the relay a small copy; the others
 * fetch it when it is first shown. Game thread.
 */
public final class Avatars {
    /** A picture ready to draw. */
    public record Picture(Identifier tex, int w, int h) {
    }

    private static final class Entry {
        Picture picture;
        long version = -1, askedAt;
    }

    private static final int MAX_BYTES = 40_000;
    private static int counter;
    public static final Avatars CHAT = new Avatars("avatar", 128, 128);
    public static final Avatars CASE = new Avatars("case", 192, 396);
    /** Groups' pictures, by the chat's id in the place of a nick; their versions come with the chats. */
    public static final Avatars GROUP = new Avatars("group_avatar", 128, 128);

    /** Names the file and the frames: "avatar" has "avatar", "avatar_get", "avatar_data" and "avatars". */
    private final String kind;
    private final int outW, outH;
    /** Lower-case nick to the version of their picture, for everyone who has one. */
    private final Map<String, Long> versions = new HashMap<>();
    private final Map<String, Entry> cache = new HashMap<>();
    private Entry own;

    private Avatars(String kind, int outW, int outH) {
        this.kind = kind;
        this.outW = outW;
        this.outH = outH;
    }

    public static void init() {
        for (Avatars a : new Avatars[]{CHAT, CASE, GROUP}) {
            Messenger.HANDLERS.put(a.kind + "s", a::changed);
            Messenger.HANDLERS.put(a.kind + "_data", a::data);
        }
    }

    private Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve(kind + ".jpg");
    }

    /** The relay has not yet taken note of the last change. */
    private boolean unsent() {
        return this == CHAT ? PhoneConfig.get().avatarUnsent : PhoneConfig.get().caseUnsent;
    }

    private void unsent(boolean on) {
        if (this == CHAT) PhoneConfig.get().avatarUnsent = on;
        else PhoneConfig.get().caseUnsent = on;
        PhoneConfig.get().save();
    }

    /** Another line: whose pictures there are is asked anew. */
    static void forget() {
        for (Avatars a : new Avatars[]{CHAT, CASE, GROUP}) {
            a.versions.clear();
            a.cache.values().forEach(Avatars::drop);
            a.cache.clear();
        }
    }

    /** That player's own picture, or null: they have none, or it is on its way. */
    public Picture get(String nick) {
        String key = nick.toLowerCase(Locale.ROOT);
        if (nick.equalsIgnoreCase(Minecraft.getInstance().getUser().getName())) {
            if (Files.isRegularFile(file())) return ownPicture();
            if (unsent()) return null; // just removed, the relay still has the old one
        }
        Long version = versions.get(key);
        if (version == null) return null;
        Entry e = cache.computeIfAbsent(key, k -> new Entry());
        long now = System.currentTimeMillis();
        if (e.version != version && now - e.askedAt > 15_000) {
            JsonObject o = Relay.json(kind + "_get");
            o.addProperty("nick", nick);
            if (Relay.send(o)) e.askedAt = now;
        }
        return e.picture;
    }

    /** Any member may give the group a picture; null takes it off. The relay tells the members. */
    public void setGroup(String chatId, Path picture) {
        String line = Relay.scope();
        if (picture == null) sendGroup(chatId, new byte[0]);
        else shrink(picture, outW, outH, jpeg -> {
            if (line.equals(Relay.scope())) sendGroup(chatId, jpeg);
        });
    }

    private void sendGroup(String chatId, byte[] data) {
        JsonObject o = Relay.json(kind);
        o.addProperty("nick", chatId);
        o.addProperty("data", Base64.getEncoder().encodeToString(data));
        Relay.send(o);
    }

    /** The version of a group's picture as the chat names it; 0 for none. */
    void version(String chatId, long version) {
        String key = chatId.toLowerCase(Locale.ROOT);
        if (version > 0) {
            versions.put(key, version);
        } else if (versions.remove(key) != null) {
            drop(cache.remove(key));
        }
    }

    /** Whether a picture was given, fetched already or not. */
    public boolean has(String chatId) {
        return versions.containsKey(chatId.toLowerCase(Locale.ROOT));
    }

    private Picture ownPicture() {
        if (own == null) {
            own = new Entry();
            Entry mine = own;
            try {
                load(Files.readAllBytes(file()), mine, () -> own == mine);
            } catch (IOException e) {
                UPhone.LOG.warn("Could not read {}", file(), e);
            }
        }
        return own.picture;
    }

    /** The middle of a picture becomes the own one. */
    public void set(Path picture) {
        set(picture, 1, 0.5f, 0.5f);
    }

    /** The part of a picture the player chose: brought nearer {@code zoom} times, with its middle at cx, cy (0 to 1). */
    public void set(Path picture, float zoom, float cx, float cy) {
        shrink(picture, outW, outH, zoom, cx, cy, false, jpeg -> {
            try {
                Files.createDirectories(file().getParent());
                Files.write(file(), jpeg);
                replaced();
            } catch (IOException e) {
                UPhone.LOG.warn("Could not save {}", file(), e);
            }
        });
    }

    /** The middle of a picture as a JPEG small enough for the relay; {@code done} runs on the game thread. */
    static void shrink(Path picture, int outW, int outH, Consumer<byte[]> done) {
        shrink(picture, outW, outH, 1, 0.5f, 0.5f, false, done);
    }

    /** The same, with what is see-through in the picture made white: a JPEG has nothing to see through. */
    static void shrink(Path picture, int outW, int outH, boolean onWhite, Consumer<byte[]> done) {
        shrink(picture, outW, outH, 1, 0.5f, 0.5f, onWhite, done);
    }

    private static void shrink(Path picture, int outW, int outH, float zoom, float cx, float cy, boolean onWhite,
                               Consumer<byte[]> done) {
        Frames.WORKER.execute(() -> {
            try (NativeImage full = Frames.decode(Files.readAllBytes(picture), zoom > 1 ? 2048 : 1024);
                 NativeImage small = Frames.cutTo(full, outW / (float) outH, zoom, cx, cy, outW, outH)) {
                if (onWhite) whiten(small);
                byte[] jpeg = Frames.jpeg(small, 0.85f);
                for (float quality = 0.65f; jpeg.length > MAX_BYTES && quality > 0.2f; quality -= 0.15f) jpeg = Frames.jpeg(small, quality);
                byte[] fits = jpeg;
                if (fits.length <= MAX_BYTES) Minecraft.getInstance().execute(() -> done.accept(fits));
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not shrink {}", picture, e);
            }
        });
    }

    private static void whiten(NativeImage img) {
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int p = img.getPixel(x, y);
                img.setPixel(x, y, Draw.mix(0xFFFFFFFF, p | 0xFF000000, (p >>> 24) / 255f));
            }
        }
    }

    public void remove() {
        try {
            Files.deleteIfExists(file()); // a copy of a photo that stays in Photos
            replaced();
        } catch (IOException e) {
            UPhone.LOG.warn("Could not remove {}", file(), e);
        }
    }

    private void replaced() {
        drop(own);
        own = null;
        unsent(true);
        upload();
    }

    private void upload() {
        try {
            JsonObject o = Relay.json(kind);
            byte[] data = Files.isRegularFile(file()) ? Files.readAllBytes(file()) : new byte[0];
            if (data.length > MAX_BYTES) return;
            o.addProperty("data", Base64.getEncoder().encodeToString(data));
            Relay.send(o); // it stays unsent until the relay announces the new picture
        } catch (IOException e) {
            UPhone.LOG.warn("Could not read {}", file(), e);
        }
    }

    /** Logged in: who has a picture, and send our own if the relay does not have it. */
    void welcome(JsonObject m) {
        versions.clear();
        cache.values().forEach(e -> e.askedAt = 0);
        if (!m.has(kind + "s")) return; // an older relay
        for (var e : m.getAsJsonObject(kind + "s").entrySet()) {
            versions.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue().getAsLong());
        }
        String me = Messenger.me().toLowerCase(Locale.ROOT);
        if (unsent() || Files.isRegularFile(file()) && !versions.containsKey(me)) upload();
    }

    private void changed(JsonObject m) {
        String key = m.get("nick").getAsString().toLowerCase(Locale.ROOT);
        long version = m.get("v").getAsLong();
        // A game server having the picture does not mean the relay has it.
        if (key.equalsIgnoreCase(Messenger.me()) && unsent() && !Relay.game()) unsent(false);
        if (version > 0) {
            versions.put(key, version);
            return;
        }
        versions.remove(key);
        drop(cache.remove(key));
    }

    private void data(JsonObject m) {
        String key = m.get("nick").getAsString().toLowerCase(Locale.ROOT);
        Entry e = cache.get(key);
        if (e == null || !m.has("data")) return;
        e.version = m.get("v").getAsLong();
        versions.put(key, e.version);
        load(Base64.getDecoder().decode(m.get("data").getAsString()), e, () -> cache.get(key) == e);
    }

    /** Decodes off the game thread; the texture is made if the entry is still wanted by then. */
    private void load(byte[] data, Entry into, BooleanSupplier wanted) {
        texture(data, kind, Math.max(outW, outH), wanted, picture -> {
            drop(into);
            into.picture = picture;
        });
    }

    /** A JPEG from elsewhere as a texture, made on the game thread. */
    static void texture(byte[] data, String name, int maxSide, BooleanSupplier wanted, Consumer<Picture> done) {
        texture(data, name, maxSide, null, wanted, done);
    }

    /** The same, with something done to the picture before the game gets it. */
    static void texture(byte[] data, String name, int maxSide, Consumer<NativeImage> shape, BooleanSupplier wanted,
                        Consumer<Picture> done) {
        if (data.length > MAX_BYTES) return;
        Frames.WORKER.execute(() -> {
            try {
                NativeImage img = Frames.decodeRemote(data, maxSide);
                if (shape != null) shape.accept(img);
                Minecraft.getInstance().execute(() -> {
                    if (!wanted.getAsBoolean()) {
                        img.close();
                        return;
                    }
                    int w = img.getWidth(), h = img.getHeight();
                    Identifier id = UPhone.id(name + "/" + (counter++));
                    Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone " + name, img));
                    done.accept(new Picture(id, w, h));
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Bad {}", name, e);
            }
        });
    }

    /** Frees a picture's texture, and the case shapes cut from it. */
    static void release(Picture picture) {
        if (picture == null) return;
        PhoneModel.forget(picture.tex());
        Minecraft.getInstance().getTextureManager().release(picture.tex());
    }

    private static void drop(Entry e) {
        if (e == null) return;
        release(e.picture);
        e.picture = null;
    }
}
