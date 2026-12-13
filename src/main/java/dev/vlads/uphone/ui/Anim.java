package dev.vlads.uphone.ui;

/** A value that runs from 0 to 1 (or back) over a fixed time, with an ease. */
public final class Anim {
    private final float seconds;
    private final boolean inOut;
    private long start = Long.MIN_VALUE;
    private float from, to;

    public Anim(float seconds, float initial) {
        this(seconds, initial, false);
    }

    /** inOut = a gentle start and end instead of a fast start: opening an app visibly grows from its icon. */
    public Anim(float seconds, float initial, boolean inOut) {
        this.seconds = seconds;
        this.inOut = inOut;
        this.from = initial;
        this.to = initial;
    }

    public void go(float target) {
        if (target == to) return;
        from = raw();
        to = target;
        start = System.nanoTime();
    }

    public void set(float value) {
        from = to = value;
        start = Long.MIN_VALUE;
    }

    /** Set while the game runs slowly: everything is where it is going at once. */
    static boolean instant;

    private float raw() {
        if (instant || start == Long.MIN_VALUE) return to;
        float t = Math.min(1, (System.nanoTime() - start) / 1e9f / seconds);
        return from + (to - from) * (inOut ? t * t * (3 - 2 * t) : easeOutCubic(t));
    }

    public float value() {
        return raw();
    }

    public boolean done() {
        return instant || start == Long.MIN_VALUE || (System.nanoTime() - start) / 1e9f >= seconds;
    }

    public float target() {
        return to;
    }

    public static float easeOutCubic(float t) {
        float u = 1 - t;
        return 1 - u * u * u;
    }

    public static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
