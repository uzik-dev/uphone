package dev.vlads.uphone;

import com.mojang.blaze3d.Blaze3D;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/** The player's own files on the phone: wallpapers and music, in config/uphone/. */
public final class Library {
    public static final Set<String> PICTURES = Set.of("png", "jpg", "jpeg", "bmp", "gif");
    public static final Set<String> TRACKS = Set.of("mp3", "ogg", "wav");

    private Library() {
    }

    public static Path wallpapers() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("wallpapers");
    }

    /** Pictures the player wants to offer as stickers of their own. */
    public static Path stickers() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("stickers");
    }

    public static List<Path> stickerFiles() {
        return files(stickers(), PICTURES);
    }

    public static Path music() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("music");
    }

    public static Path ringtones() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("ringtones");
    }

    public static List<Path> ringtoneFiles() {
        return files(ringtones(), TRACKS);
    }

    public static List<Path> wallpaperFiles() {
        return files(wallpapers(), PICTURES);
    }

    public static List<Path> musicFiles() {
        return files(music(), TRACKS);
    }

    public static String ending(Path file) {
        String n = file.getFileName().toString();
        return n.substring(n.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    }

    private static List<Path> files(Path dir, Set<String> endings) {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(f -> Files.isRegularFile(f) && endings.contains(ending(f))).sorted().limit(100).toList();
        } catch (IOException e) {
            UPhone.LOG.warn("Could not list {}", dir, e);
            return List.of();
        }
    }

    /** Copies a file into a folder of the library under a free name. Returns the copy. */
    public static Path add(Path source, Path dir) throws IOException {
        Files.createDirectories(dir);
        String name = source.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String base = dot < 0 ? name : name.substring(0, dot), end = dot < 0 ? "" : name.substring(dot);
        Path target = dir.resolve(name);
        for (int i = 2; Files.exists(target); i++) target = dir.resolve(base + "_" + i + end);
        return Files.copy(source, target);
    }

    /** Takes a file out of the library: it moves to the "deleted" folder beside it, in case it was a mistake. */
    public static void delete(Path file) throws IOException {
        add(file, file.resolveSibling("deleted"));
        Files.delete(file);
    }

    /**
     * Files dropped onto the phone: pictures become wallpapers (the last one is put up), music goes to the player.
     * Returns how many were taken.
     */
    public static int importFiles(List<Path> files) {
        int taken = 0;
        for (Path f : files) {
            try {
                if (!Files.isRegularFile(f) || Files.size(f) > 64L << 20) continue;
                if (PICTURES.contains(ending(f))) {
                    PhoneConfig cfg = PhoneConfig.get();
                    cfg.setOwnWallpaper(PhoneConfig.editingLock, add(f, wallpapers()).getFileName().toString());
                    cfg.save();
                    intoGallery(f);
                    taken++;
                } else if (TRACKS.contains(ending(f))) {
                    add(f, music());
                    taken++;
                }
            } catch (IOException e) {
                UPhone.LOG.warn("Could not import {}", f, e);
            }
        }
        return taken;
    }

    /** A picture the player brought is also kept among the photos, as a PNG, under a name no screenshot has. */
    private static void intoGallery(Path source) {
        try {
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(source.toFile());
            if (image == null) return;
            Path folder = net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
            Files.createDirectories(folder);
            String base = "uphone_import_" + System.currentTimeMillis();
            Path target = folder.resolve(base + ".png");
            for (int i = 2; Files.exists(target); i++) target = folder.resolve(base + "_" + i + ".png");
            javax.imageio.ImageIO.write(image, "png", target.toFile());
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not copy {} to the photos", source, e);
        }
    }

    public static void openFolder(Path dir) {
        try {
            Files.createDirectories(dir);
            Blaze3D.openPath(dir);
        } catch (IOException e) {
            UPhone.LOG.warn("Could not open {}", dir, e);
        }
    }
}
