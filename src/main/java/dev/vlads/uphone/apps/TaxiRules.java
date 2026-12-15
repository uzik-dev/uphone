package dev.vlads.uphone.apps;

/**
 * The taxi's brake on spam: two calls within five seconds make the call button rest for ten. Kept apart from the
 * screen so that it can be tried with a made-up clock.
 */
public final class TaxiRules {
    /** Two calls closer than this make the rest. */
    public static final long WINDOW_MS = 5_000;
    /** How long the call button rests. */
    public static final long REST_MS = 10_000;

    private long last = Long.MIN_VALUE / 2, restUntil = Long.MIN_VALUE / 2;

    /** Whether a call may go out at {@code now}; a call that does is noted, and the second one in a hurry starts the rest. */
    public boolean call(long now) {
        if (now < restUntil) return false;
        if (now - last < WINDOW_MS) {
            restUntil = now + REST_MS;
            last = Long.MIN_VALUE / 2; // the next count starts after the rest
        } else {
            last = now;
        }
        return true;
    }

    /** Whole seconds of rest left at {@code now}, rounded up; 0 when calls are open. */
    public int left(long now) {
        return now >= restUntil ? 0 : (int) ((restUntil - now + 999) / 1000);
    }
}
