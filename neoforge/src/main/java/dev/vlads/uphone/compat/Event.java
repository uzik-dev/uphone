package dev.vlads.uphone.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** The listeners of one of Fabric's events, kept until {@code dev.vlads.uphone.neo} calls them. */
public final class Event<T> {
    public final List<T> listeners = new ArrayList<>();

    public void register(T listener) {
        listeners.add(listener);
    }

    public void each(Consumer<T> call) {
        listeners.forEach(call);
    }
}
