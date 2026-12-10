package dev.vlads.uphone.craft;

import com.google.gson.Gson;
import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** What has been collected for each schematic, kept in config/uphone/craft.json. Items are named by their ids. */
public final class Progress {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("uphone").resolve("craft.json");

    public static final class Plan {
        private Map<String, Long> have = new HashMap<>();
        private Set<String> done = new HashSet<>();

        public long have(String item) {
            Long n = have.get(item);
            return n == null ? 0 : n;
        }

        public void have(String item, long n) {
            if (n > 0) have.put(item, n);
            else have.remove(item);
        }

        public boolean done(String item) {
            return done.contains(item);
        }

        public void toggle(String item) {
            if (!done.remove(item)) done.add(item);
        }
    }

    private static final class Data {
        Map<String, Plan> schematics = new HashMap<>();
    }

    private static Data data;

    private Progress() {
    }

    private static Data data() {
        if (data == null) {
            try {
                if (Files.exists(FILE)) data = new Gson().fromJson(Files.readString(FILE), Data.class);
            } catch (IOException | RuntimeException e) {
                UPhone.LOG.warn("Could not read {}", FILE, e);
                UPhone.keepBroken(FILE);
            }
            if (data == null) data = new Data();
            if (data.schematics == null) data.schematics = new HashMap<>();
        }
        return data;
    }

    /** The progress of one schematic, by its name inside the schematics folder. */
    public static Plan of(String schematic) {
        Plan p = data().schematics.computeIfAbsent(schematic, k -> new Plan());
        if (p.have == null) p.have = new HashMap<>();
        if (p.done == null) p.done = new HashSet<>();
        p.have.values().removeIf(v -> v == null);
        return p;
    }

    public static void save() {
        try {
            UPhone.write(FILE, new Gson().toJson(data()));
        } catch (IOException e) {
            UPhone.LOG.warn("Could not save {}", FILE, e);
        }
    }
}
