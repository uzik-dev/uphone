package dev.vlads.uphone.server.core;

import com.google.gson.Gson;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The files under the data folder: state.json and a blobs folder. Every file is written beside and then moved over,
 * so a server that dies leaves the old one. File names are made here, never from anything a phone sent.
 */
final class Store {
    private static final Gson GSON = new Gson();
    private static final Pattern BLOB = Pattern.compile("[0-9a-f]{32}");
    private final Path folder, blobs, file;
    private final Platform platform;
    /** The state on hand is the one the blobs were written for. */
    private boolean read;

    Store(Path folder, Platform platform) {
        this.folder = folder;
        this.blobs = folder.resolve("blobs");
        this.file = folder.resolve("state.json");
        this.platform = platform;
    }

    State load() {
        try {
            Files.createDirectories(blobs);
            if (!Files.exists(file)) return new State();
            State state = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), State.class);
            if (state != null) {
                read = true;
                return state;
            }
        } catch (IOException | RuntimeException e) {
            platform.warn("Could not read " + file + ": " + e);
        }
        // Not written over: the server's owner may still mend it.
        try {
            if (Files.exists(file)) Files.move(file, folder.resolve("state.broken-" + System.currentTimeMillis() + ".json"));
        } catch (IOException e) {
            throw new IllegalStateException("The unreadable " + file + " could not be set aside", e);
        }
        return new State();
    }

    private boolean broken() {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "state.broken-*")) {
            return files.iterator().hasNext();
        } catch (IOException | java.nio.file.DirectoryIteratorException e) {
            return true;
        }
    }

    boolean save(State state) {
        try {
            write(file, GSON.toJson(state).getBytes(StandardCharsets.UTF_8));
            return true;
        } catch (IOException e) {
            platform.warn("Could not save " + file + ": " + e);
            return false;
        }
    }

    private void write(Path to, byte[] data) throws IOException {
        Files.createDirectories(to.getParent());
        Path temp = to.resolveSibling(to.getFileName() + ".tmp");
        Files.write(temp, data);
        try {
            Files.move(temp, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** The name of the new blob, or null when it could not be written. */
    String put(byte[] data) {
        String name = UUID.randomUUID().toString().replace("-", "");
        try {
            write(blobs.resolve(name), data);
            return name;
        } catch (IOException e) {
            platform.warn("Could not save a file: " + e);
            return null;
        }
    }

    byte[] get(String name) {
        if (name == null || !BLOB.matcher(name).matches()) return null;
        try {
            Path at = blobs.resolve(name);
            return Files.exists(at) ? Files.readAllBytes(at) : null;
        } catch (IOException e) {
            platform.warn("Could not read a file: " + e);
            return null;
        }
    }

    void delete(String name) {
        if (name == null || !BLOB.matcher(name).matches()) return;
        try {
            Files.deleteIfExists(blobs.resolve(name));
        } catch (IOException e) {
            platform.warn("Could not delete a file: " + e);
        }
    }

    /**
     * Deletes blobs nothing names any more: left by a server that died between writing one and saving the state. Not when
     * the state was not read or a broken one still lies beside: its blobs would go, and mending it would bring back
     * nothing.
     */
    void sweep(State state) {
        if (!read || broken()) return;
        Set<String> used = new HashSet<>(state.media.keySet());
        for (State.User u : state.users.values()) {
            if (u.avatar != null) used.add(u.avatar.blob);
            if (u.cover != null) used.add(u.cover.blob);
        }
        for (State.Chat c : state.chats.values()) if (c.pic != null) used.add(c.pic.blob);
        for (State.Post p : state.feed) {
            used.add(p.photo);
            used.addAll(p.video);
        }
        for (State.Story s : state.stories) used.add(s.blob);
        used.addAll(state.models.keySet());
        try (DirectoryStream<Path> files = Files.newDirectoryStream(blobs)) {
            for (Path p : files) if (!used.contains(p.getFileName().toString())) Files.deleteIfExists(p);
        } catch (IOException e) {
            platform.warn("Could not tidy the files: " + e);
        }
    }
}
