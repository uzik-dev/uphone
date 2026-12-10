package dev.vlads.uphone.video;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * A texture that shows a moving picture: any thread offers the next frame, the game thread uploads the newest one
 * when it draws.
 */
public final class LiveTexture {
    public final Identifier id;
    private DynamicTexture texture;
    private int width, height;
    private NativeImage next;

    public LiveTexture(Identifier id) {
        this.id = id;
    }

    /** Takes the image over; an older one that was not shown yet is dropped. */
    public synchronized void offer(NativeImage img) {
        if (next != null) next.close();
        next = img;
    }

    /** Game thread. Uploads what is waiting; false while there is no picture at all. */
    public boolean ready() {
        NativeImage img;
        synchronized (this) {
            img = next;
            next = null;
        }
        if (img != null) {
            if (texture == null || img.getWidth() != width || img.getHeight() != height) {
                width = img.getWidth();
                height = img.getHeight();
                texture = new DynamicTexture(() -> "UPhone live", width, height, false);
                Minecraft.getInstance().getTextureManager().register(id, texture); // closes the one it replaces
            }
            texture.getPixels().copyFrom(img);
            texture.upload();
            img.close();
        }
        return texture != null;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** Game thread. Forgets the picture. */
    public void clear() {
        synchronized (this) {
            if (next != null) next.close();
            next = null;
        }
        if (texture != null) Minecraft.getInstance().getTextureManager().release(id);
        texture = null;
        width = height = 0;
    }
}
