package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.video.Frames;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Photos on disk (the game's screenshots folder) and their small copies on the GPU for the Photos app. */
final class Gallery {
    static final int THUMB = 320, MAX = 60;

    static final class Photo {
        final Path file;
        final long time;
        Identifier tex;
        int w, h;
        boolean loading, failed;

        /** A video: an AVI beside the picture. Clips made by older versions are GIF files. */
        final boolean video, gif;

        Photo(Path file, long time, boolean video, boolean gif) {
            this.file = file;
            this.time = time;
            this.video = video;
            this.gif = gif;
        }
    }

    private static final Map<Path, Photo> CACHE = new HashMap<>();
    private static List<Photo> photos = List.of();
    private static List<Photo> videos = List.of();
    private static int counter, scans;

    private Gallery() {
    }

    static Path folder() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
    }

    static List<Photo> photos() {
        return photos;
    }

    /** Pictures from outside the camera, such as those in the stickers folder. */
    static List<Photo> of(List<Path> files) {
        return files.stream().map(f -> CACHE.computeIfAbsent(f, k -> new Photo(k, 0, Files.exists(aviOf(k)), Files.exists(gifOf(k))))).toList();
    }

    /** Recorded videos and clips only, however many photos were taken since. */
    static List<Photo> videos() {
        return videos;
    }

    /**
     * Takes a photo or video out of the phone. The files go to screenshots/deleted, not away for good. Runs after
     * what the camera thread already has to do, so a player of this video has let go of the file.
     */
    static void delete(Photo p) {
        delete(List.of(p));
    }

    /** Several at once: the folder is read again only when all are gone. */
    static void delete(List<Photo> gone) {
        scans++; // a listing already on its way would bring them back
        Frames.WORKER.execute(() -> {
            Path bin = folder().resolve("deleted");
            for (Photo p : gone) {
                try {
                    Files.createDirectories(bin);
                    for (Path f : List.of(aviOf(p.file), gifOf(p.file), p.file)) {
                        if (Files.exists(f)) Files.move(f, bin.resolve(f.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException e) {
                    UPhone.LOG.warn("Could not delete {}", p.file, e);
                }
            }
            Minecraft.getInstance().execute(() -> {
                for (Photo p : gone) {
                    CACHE.remove(p.file);
                    if (p.tex != null) {
                        dev.vlads.uphone.ui.PhoneModel.forget(p.tex); // the rounded cuts made of it for the widget
                        Minecraft.getInstance().getTextureManager().release(p.tex);
                    }
                    p.tex = null;
                    p.failed = true;
                }
                refresh();
            });
        });
    }

    /**
     * Reads the folder again, newest first and at most {@link #MAX}: off the game's thread, as a folder of thousands of
     * screenshots takes many frames to list. The lists change when it is done; a later call overtakes an earlier one.
     */
    static void refresh() {
        Path dir = folder();
        int mine = ++scans;
        Util.ioPool().execute(() -> {
            List<Found> found = new ArrayList<>();
            if (Files.isDirectory(dir)) {
                try (Stream<Path> files = Files.list(dir)) {
                    files.filter(f -> f.getFileName().toString().toLowerCase().endsWith(".png")).forEach(f -> {
                        try {
                            long t = Files.getLastModifiedTime(f).toMillis();
                            found.add(new Found(f, t, Files.exists(aviOf(f)), Files.exists(gifOf(f))));
                        } catch (IOException ignored) {
                        }
                    });
                } catch (IOException e) {
                    UPhone.LOG.warn("Could not list {}", dir, e);
                }
            }
            found.sort(Comparator.comparingLong(Found::time).reversed());
            Minecraft.getInstance().execute(() -> {
                if (mine != scans) return;
                List<Photo> list = found.stream().map(f -> CACHE.computeIfAbsent(f.file, k -> new Photo(k, f.time, f.video, f.gif))).toList();
                photos = list.size() > MAX ? List.copyOf(list.subList(0, MAX)) : list;
                videos = list.stream().filter(p -> p.video || p.gif).limit(MAX).toList();
            });
        });
    }

    private record Found(Path file, long time, boolean video, boolean gif) {
    }

    /** Starts loading the small copy if it is not there yet. */
    static void want(Photo p) {
        if (p.tex != null || p.loading || p.failed) return;
        p.loading = true;
        Util.ioPool().execute(() -> {
            NativeImage small = null;
            // Photos are PNG; a picture the player brought for a sticker may be a JPEG or a GIF.
            try (NativeImage full = Frames.decode(Files.readAllBytes(p.file), 1024)) {
                small = shrink(full);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.debug("Could not read photo {}", p.file, e);
            }
            NativeImage done = small;
            Minecraft.getInstance().execute(() -> upload(p, done));
        });
    }

    /** A video is a poster PNG with an AVI of the same name beside it. */
    static Path aviOf(Path png) {
        return beside(png, ".avi");
    }

    static Path gifOf(Path png) {
        return beside(png, ".gif");
    }

    private static Path beside(Path png, String ending) {
        String n = png.getFileName().toString();
        return png.resolveSibling(n.substring(0, n.length() - 4) + ending);
    }

    static NativeImage shrink(NativeImage full) {
        float s = Math.min(1, (float) THUMB / Math.max(full.getWidth(), full.getHeight()));
        int w = Math.max(1, Math.round(full.getWidth() * s)), h = Math.max(1, Math.round(full.getHeight() * s));
        NativeImage small = new NativeImage(w, h, false);
        full.resizeSubRectTo(0, 0, full.getWidth(), full.getHeight(), small);
        return small;
    }

    private static void upload(Photo p, NativeImage img) {
        p.loading = false;
        if (img == null) {
            p.failed = true;
            return;
        }
        Identifier id = UPhone.id("photo/" + (counter++));
        p.w = img.getWidth();
        p.h = img.getHeight();
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "UPhone photo", img));
        p.tex = id;
    }

    /** Saves a new photo (taken by the Camera) and puts it first. Closes the image. */
    static void save(NativeImage img, java.util.function.Consumer<Photo> done) {
        save(img, null, done);
    }

    /** extra runs on the worker thread once the PNG is on disk (a clip writes its GIF there). */
    static void save(NativeImage img, java.util.function.Consumer<Path> extra, java.util.function.Consumer<Photo> done) {
        String name = "uphone_" + DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss").format(LocalDateTime.now());
        Path dir = folder();
        Util.ioPool().execute(() -> {
            Path file = dir.resolve(name + ".png");
            for (int i = 1; Files.exists(file); i++) file = dir.resolve(name + "_" + i + ".png");
            NativeImage small = null;
            try {
                Files.createDirectories(dir);
                img.writeToFile(file);
                small = shrink(img);
                if (extra != null) extra.accept(file);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not save photo {}", file, e);
            } finally {
                img.close();
            }
            Path saved = file;
            NativeImage thumb = small;
            Minecraft.getInstance().execute(() -> {
                if (thumb == null) {
                    done.accept(null);
                    return;
                }
                Photo p = new Photo(saved, System.currentTimeMillis(), Files.exists(aviOf(saved)), Files.exists(gifOf(saved)));
                CACHE.put(saved, p);
                upload(p, thumb);
                List<Photo> list = new ArrayList<>(photos);
                list.addFirst(p);
                photos = List.copyOf(list.size() > MAX ? list.subList(0, MAX) : list);
                if (p.video) videos = java.util.stream.Stream.concat(Stream.of(p), videos.stream()).limit(MAX).toList();
                done.accept(p);
                refresh(); // a scan started before the file was there must not take it off the list
            });
        });
    }
}
