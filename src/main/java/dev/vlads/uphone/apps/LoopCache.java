package dev.vlads.uphone.apps;

import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.video.Frames;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The parts of loops already fetched, kept on the disk so that a video watched again, or the next day, is not sent
 * again. The oldest go past {@link #LIMIT}. A file is named by the loop's number and the time it was posted, so that
 * another relay's loop of the same number is not taken for it. Only the videos themselves are kept here.
 */
final class LoopCache {
    static final long LIMIT = 60_000_000;
    private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("loops-cache");

    private LoopCache() {
    }

    private static Path file(long id, long ts, int part) {
        return DIR.resolve(id + "-" + ts + "." + part);
    }

    /** The first part for a small picture of the video, or null; this does not count as watching it. */
    static byte[] peek(long id, long ts) {
        try {
            return Files.readAllBytes(file(id, ts, 0));
        } catch (IOException e) {
            return null;
        }
    }

    /** The part, or null when it is not kept. */
    static byte[] get(long id, long ts, int part) {
        Path file = file(id, ts, part);
        if (!Files.isRegularFile(file)) return null;
        try {
            byte[] data = Files.readAllBytes(file);
            Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis())); // watched: stays longer
            return data.length > 0 ? data : null;
        } catch (IOException e) {
            return null;
        }
    }

    /** Writes the parts off the game's thread and drops the oldest past the limit. */
    static void put(long id, long ts, byte[][] parts) {
        Frames.WORKER.execute(() -> {
            try {
                Files.createDirectories(DIR);
                for (int i = 0; i < parts.length; i++) {
                    // Written beside and moved into place: the game's thread never reads half a part.
                    Path file = file(id, ts, i), half = DIR.resolve(file.getFileName() + ".tmp");
                    Files.write(half, parts[i]);
                    Files.move(half, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                }
                trim();
            } catch (IOException e) {
                UPhone.LOG.debug("Could not keep a loop", e);
            }
        });
    }

    /** A deleted loop is not kept either. */
    static void remove(long id) {
        Frames.WORKER.execute(() -> {
            try (Stream<Path> files = Files.list(DIR)) {
                for (Path f : files.filter(f -> f.getFileName().toString().startsWith(id + "-")).toList()) Files.deleteIfExists(f);
            } catch (IOException ignored) {
                // nothing kept yet
            }
        });
    }

    private static void trim() throws IOException {
        record Kept(List<Path> files, long size, long time) {
        }
        // A video goes whole: one part alone is of no use and would only be downloaded around.
        Map<String, Kept> videos = new HashMap<>();
        long total = 0;
        try (Stream<Path> files = Files.list(DIR)) {
            for (Path f : files.toList()) {
                String name = f.getFileName().toString();
                long size = Files.size(f);
                videos.merge(name.substring(0, Math.max(0, name.indexOf('.'))),
                        new Kept(new ArrayList<>(List.of(f)), size, Files.getLastModifiedTime(f).toMillis()), (a, b) -> {
                            a.files.addAll(b.files);
                            return new Kept(a.files, a.size + b.size, Math.max(a.time, b.time));
                        });
                total += size;
            }
        }
        for (Kept k : videos.values().stream().sorted(Comparator.comparingLong(Kept::time)).toList()) {
            if (total <= LIMIT) break;
            for (Path f : k.files) Files.deleteIfExists(f);
            total -= k.size;
        }
    }
}
