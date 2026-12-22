package dev.vlads.uphone.compat.loader.api;

public interface EntrypointContainer<T> {
    T getEntrypoint();

    ModContainer getProvider();
}
