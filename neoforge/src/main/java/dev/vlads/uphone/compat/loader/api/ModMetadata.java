package dev.vlads.uphone.compat.loader.api;

public record ModMetadata(String id, String version) {
    public String getId() {
        return id;
    }

    public Version getVersion() {
        return () -> version;
    }
}
