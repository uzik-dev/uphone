package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.Library;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** The built-in wallpapers and the player's own pictures. Every wallpaper texture is {@link #W} by {@link #H}. */
public final class Wallpapers {
    public static final int W = 300, H = 650;
    /** File name to texture; a null value means loading or unreadable. */
    private static final Map<String, Identifier> OWN = new HashMap<>();
    private static int counter;

    private Wallpapers() {
    }

    public static Identifier builtin(int i) {
        return UPhone.id("textures/gui/wallpapers/" + PhoneConfig.WALLPAPERS[i] + ".png");
    }

    /** The wallpaper of the lock screen or of the home screen. */
    public static Identifier current(boolean lock) {
        PhoneConfig cfg = PhoneConfig.get();
        if (!cfg.ownWallpaper(lock).isEmpty()) {
            Identifier own = own(Library.wallpapers().resolve(cfg.ownWallpaper(lock)));
            if (own != null) return own;
        }
        return builtin(cfg.wallpaper(lock));
    }

    /** A removed picture: its texture goes, so a later file of the same name is read afresh. */
    public static void forget(String name) {
        Identifier id = OWN.remove(name);
        if (id != null) Minecraft.getInstance().getTextureManager().release(id);
    }

    /** The texture of the player's own picture, or null while it loads (or if it cannot be read). */
    public static Identifier own(Path file) {
        String name = file.getFileName().toString();
        if (OWN.containsKey(name)) return OWN.get(name);
        OWN.put(name, null);
        Util.ioPool().execute(() -> {
            try {
                if (!Files.isRegularFile(file) || Files.size(file) > 32L << 20) return;
                BufferedImage source = ImageIO.read(file.toFile());
                if (source == null) return;
                // Fill the display: scale up to cover it and keep the middle.
                float s = Math.max((float) W / source.getWidth(), (float) H / source.getHeight());
                int w = Math.round(source.getWidth() * s), h = Math.round(source.getHeight() * s);
                BufferedImage cover = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
                Graphics2D g = cover.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(source, (W - w) / 2, (H - h) / 2, w, h, null);
                g.dispose();
                NativeImage img = Frames.toNative(cover, H);
                Minecraft.getInstance().execute(() -> {
                    if (!OWN.containsKey(name)) { // removed while it was loading
                        img.close();
                        return;
                    }
                    Identifier id = UPhone.id("wallpaper/" + (counter++));
                    Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone wallpaper", img));
                    OWN.put(name, id);
                });
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read the wallpaper {}", file, e);
            }
        });
        return null;
    }
}
