package dev.vlads.uphone.apps;

/** A note left at a spot, and whether coming near it should show it again. */
final class Reminder {
    static final int MAX_TEXT = 100, MAX_COORD = 30_000_000;

    String text = "", world = "", dim = "";
    int x, y, z, radius = 10;
    /** Typed in without a height: only the place on the map counts. */
    boolean noY;
    boolean on = true;
    /** Ready to be shown; off after showing, until the player has gone well away. */
    boolean armed;

    boolean here(String world, String dim) {
        return this.world.equals(world) && this.dim.equals(dim);
    }

    double distance(double px, double py, double pz) {
        double dx = px - (x + 0.5), dy = noY ? 0 : py - y, dz = pz - (z + 0.5);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** How far away counts as "well away". */
    double far() {
        return radius + Math.max(16, radius);
    }

    /**
     * Looks at how far the player is, in the same world and dimension. True when the note is due; the caller sets
     * {@link #armed} off once it has shown it. Away past {@link #far} it is armed again.
     */
    boolean due(double distance) {
        if (distance > far()) armed = true;
        return on && armed && distance <= radius;
    }
}
