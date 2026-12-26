package dev.vlads.uphone.server.core;

import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * What the plugin and the mod hand the game connection to. The calls here return at once: chunks are put together on
 * the caller's thread, and everything else, reading and writing files included, happens on one thread of its own, so
 * the game is never held up by a disk.
 */
public final class UPhoneServer implements AutoCloseable {
    /** What one player may have waiting; a frame over it is dropped. */
    private static final int MAX_WAITING = 64;
    private static final long MAX_WAITING_BYTES = 3_000_000;
    private static final long SAVE_EVERY_S = 10;

    private static final class Link {
        final Frames.Reassembler reassembler = new Frames.Reassembler();
        final AtomicInteger waiting = new AtomicInteger();
        final AtomicLong bytes = new AtomicLong();
    }

    private final Hub hub;
    private final Platform platform;
    private final ScheduledExecutorService thread;
    private final ConcurrentHashMap<UUID, Link> links = new ConcurrentHashMap<>();

    /**
     * The phone server, or null when it stays off: the game server checks no accounts, so whoever joins under a name
     * would read its messages, and its owner has not said in {@link Config#FILE} that players are checked elsewhere.
     * Then the channel must not be registered either: the phones go on through the relay.
     *
     * @param offline the server does not check accounts, so a name proves nothing by itself.
     */
    public static UPhoneServer open(Path folder, Platform platform, boolean offline) {
        Config config = Config.load(folder, platform);
        if (offline && !config.offlineAllowed()) {
            platform.warn("UPhone is OFF: this server is in offline mode, where anyone can join under another player's name"
                    + " and read their messages. Phones go on through the author's relay. If players are checked before they"
                    + " get here (a proxy with online-mode=true), set " + Config.OFFLINE_ALLOW + "=true in " + Config.FILE
                    + " and restart.");
            return null;
        }
        return new UPhoneServer(config, folder, platform, offline, System::currentTimeMillis);
    }

    UPhoneServer(Path folder, Platform platform, boolean offline, LongSupplier clock) {
        this(Config.load(folder, platform), folder, platform, offline, clock);
    }

    private UPhoneServer(Config config, Path folder, Platform platform, boolean offline, LongSupplier clock) {
        this.platform = platform;
        this.hub = new Hub(config, platform, new Store(folder, platform), offline, clock);
        if (offline) {
            platform.warn("This server is in offline mode and " + Config.OFFLINE_ALLOW + "=true: whoever joins under a player's"
                    + " name reads their messages, even before a login plugin has asked for the password.");
        }
        if (offline && config.namesAnyone()) {
            platform.warn("This server is in offline mode and an owner or artist is named in " + Config.FILE
                    + ": anyone can join under that name unless an authorisation plugin stops them.");
        }
        this.thread = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "UPhone");
            t.setDaemon(true);
            return t;
        });
        thread.scheduleWithFixedDelay(() -> safely(hub::save), SAVE_EVERY_S, SAVE_EVERY_S, TimeUnit.SECONDS);
    }

    /** One packet of the channel from a player the game server has let in, under the name it knows them by. */
    public void receive(UUID player, String name, byte[] packet) {
        Link link = links.computeIfAbsent(player, k -> new Link());
        Frames.Frame frame = link.reassembler.add(packet);
        if (frame == null) return;
        int size = frame.data().length;
        if (link.waiting.get() >= MAX_WAITING || link.bytes.get() + size > MAX_WAITING_BYTES) return;
        link.waiting.incrementAndGet();
        link.bytes.addAndGet(size);
        submit(() -> {
            link.waiting.decrementAndGet();
            link.bytes.addAndGet(-size);
            if (links.get(player) == link) hub.handle(player, name, frame); // not one of a player who has left
        });
    }

    /** The player left the game server. */
    public void quit(UUID player) {
        links.remove(player);
        submit(() -> hub.quit(player));
    }

    private void submit(Runnable task) {
        try {
            thread.execute(() -> safely(task));
        } catch (RejectedExecutionException e) {
            // closing: nothing more is taken
        }
    }

    /** Nothing a phone sends may stop the thread. */
    private void safely(Runnable task) {
        try {
            task.run();
        } catch (RuntimeException | StackOverflowError e) {
            java.io.StringWriter trace = new java.io.StringWriter();
            e.printStackTrace(new java.io.PrintWriter(trace));
            platform.warn("A UPhone frame failed: " + trace);
        }
    }

    /** Waits until what has come in is handled; for tests. */
    void flush() {
        try {
            thread.submit(() -> {
            }).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    Hub hub() {
        return hub;
    }

    /** Saves and stops. */
    @Override
    public void close() {
        submit(hub::save);
        ((ExecutorService) thread).shutdown();
        try {
            if (!thread.awaitTermination(20, TimeUnit.SECONDS)) platform.warn("UPhone did not finish saving in time");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
