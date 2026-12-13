package dev.vlads.uphone.apps;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Who the player marked on which photo, and where on it (0..1). Kept in config/uphone/tags.json. */
final class PhotoTags {
    record Tag(String nick, float x, float y) {
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Map<String, List<Tag>> all;

    private PhotoTags() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("tags.json");
    }

    private static Map<String, List<Tag>> all() {
        if (all != null) return all;
        all = new HashMap<>();
        Path file = file();
        if (Files.exists(file)) {
            try {
                Map<String, List<Tag>> read = GSON.fromJson(Files.readString(file), new TypeToken<Map<String, List<Tag>>>() {
                }.getType());
                if (read != null) {
                    read.forEach((photo, tags) -> {
                        if (tags != null) all.put(photo, new ArrayList<>(tags.stream().filter(t -> t != null && t.nick() != null).toList()));
                    });
                }
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", file, e);
                UPhone.keepBroken(file);
            }
        }
        return all;
    }

    static List<Tag> of(Path photo) {
        return all().getOrDefault(photo.getFileName().toString(), List.of());
    }

    static void add(Path photo, Tag tag) {
        List<Tag> tags = all().computeIfAbsent(photo.getFileName().toString(), k -> new ArrayList<>());
        tags.removeIf(t -> t.nick().equals(tag.nick()));
        tags.add(tag);
        save();
    }

    static void remove(Path photo, Tag tag) {
        List<Tag> tags = all().get(photo.getFileName().toString());
        if (tags == null || !tags.remove(tag)) return;
        if (tags.isEmpty()) all.remove(photo.getFileName().toString());
        save();
    }

    static void forget(Path photo) {
        if (all().remove(photo.getFileName().toString()) != null) save();
    }

    private static void save() {
        try {
            UPhone.write(file(), GSON.toJson(all));
        } catch (IOException | RuntimeException e) {
            UPhone.LOG.warn("Could not save {}", file(), e);
        }
    }
}
