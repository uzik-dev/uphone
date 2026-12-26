package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Attachments;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** The photos of the chats as textures, made when first shown. Game thread. */
final class ChatPictures {
    private static final int KEEP = 24, MAX_SIDE = 960;

    static final class Picture {
        Identifier tex;
        int w, h;
        boolean broken;
    }

    private static final Map<String, Picture> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static int counter;

    private ChatPictures() {
    }

    /** The picture for an attachment; its {@code tex} is null while it is on its way. */
    static Picture get(String id) {
        Picture p = CACHE.get(id);
        if (p != null) return p;
        byte[] data = Attachments.get(id);
        p = new Picture();
        if (data == null) {
            p.broken = Attachments.gone(id);
            return p;
        }
        CACHE.put(id, p);
        trim();
        Picture made = p;
        Frames.WORKER.execute(() -> {
            NativeImage img = null;
            try {
                img = Frames.decodeRemote(data, MAX_SIDE);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Bad photo in a chat", e);
            }
            NativeImage done = img;
            Minecraft.getInstance().execute(() -> {
                if (done == null) {
                    made.broken = true;
                    return;
                }
                if (!CACHE.containsValue(made)) { // dropped meanwhile
                    done.close();
                    return;
                }
                made.w = done.getWidth();
                made.h = done.getHeight();
                made.tex = UPhone.id("chat_photo/" + (counter++));
                Minecraft.getInstance().getTextureManager().register(made.tex, new DynamicTexture(() -> "UPhone chat photo", done) {
                    { // smoothed: a photo is shown far smaller than it is
                        sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
                    }
                });
            });
        });
        return p;
    }

    /** Another line: its attachments go by the same ids. */
    static void forget() {
        for (Picture p : CACHE.values()) {
            if (p.tex != null) Minecraft.getInstance().getTextureManager().release(p.tex);
        }
        CACHE.clear();
    }

    private static void trim() {
        var it = CACHE.values().iterator();
        while (CACHE.size() > KEEP && it.hasNext()) {
            Picture old = it.next();
            if (old.tex != null) Minecraft.getInstance().getTextureManager().release(old.tex);
            it.remove();
        }
    }
}
