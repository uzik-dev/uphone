package dev.vlads.uphone.apps;

/**
 * What the flight assistant advises: which way to look and when to fire. Worked out from the game's own elytra and
 * firework maths and flown in simulation. Plain numbers only, so it can be checked on its own.
 *
 * <p>Angles are the game's: positive looks down. Speed is along the ground, in blocks a tick.
 */
public final class FlightRules {
    public static final int ECONOMY = 0, MEDIUM = 1, FAST = 2;
    /** Blocks of air under the wings each way of flying needs; economy swoops far down. */
    private static final int[] ROOM = {80, 25, 15};

    public record Advice(float pitch, boolean fire, boolean climbing) {
    }

    private final int mode;
    /** The height the flight is held at. */
    private double base = Double.NaN;
    private boolean climbing, up;

    public FlightRules(int mode) {
        this.mode = mode;
    }

    /** @param room blocks between the wearer and the ground ahead */
    public Advice advise(double speed, double y, double room, boolean boosting) {
        if (Double.isNaN(base)) {
            base = y;
            climbing = room < ROOM[mode];
        }
        if (climbing) {
            base = y;
            if (room < ROOM[mode] + 5) return new Advice(-40, !boosting && speed < 1.2, true);
            climbing = up = false;
        }
        double high = y - base;
        if (mode == ECONOMY) {
            // A wave: dive for speed, turn it back into height; a rocket only when height has run out.
            if (!up && (speed > 1.8 || room < 20)) up = true;
            else if (up && speed < 0.3 && room >= 20) up = false;
            boolean fire = !boosting && speed < 0.6 && (high < -40 || room < 40);
            return new Advice(up || boosting ? -35 : 25, fire, false);
        }
        if (mode == FAST) {
            return new Advice((float) (-2 + clamp(high / 3, -8, 8)), !boosting && speed < 1.5, false);
        }
        if (boosting) return new Advice(high < 20 ? -15 : 0, false, false);
        return new Advice((float) (-1 + clamp(high / 3, -6, 8)), speed < 1.3 && high < 16, false);
    }

    private static double clamp(double v, double low, double top) {
        return Math.max(low, Math.min(top, v));
    }
}
