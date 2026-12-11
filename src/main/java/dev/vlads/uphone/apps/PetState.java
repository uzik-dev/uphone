package dev.vlads.uphone.apps;

/**
 * The pet's life, apart from the screen. Needs run from 100 (content) to 0. They change with real time, also while
 * the game is closed, but an absence counts for a few hours only; a very long one makes the pet sick or gone.
 */
final class PetState {
    static final long HOUR = 3_600_000L;
    static final long HATCH_MS = 60_000, CHILD_MS = 12 * HOUR, ADULT_MS = 48 * HOUR;
    /** A gap this long means the phone was off. Only so much of it counts, and it empties no need. */
    static final long AWAY_MS = 600_000, AWAY_CAP_MS = 10 * HOUR;
    static final long SICK_AWAY_MS = 3 * 24 * HOUR, GONE_AWAY_MS = 14 * 24 * HOUR;
    /** Hours with a need at nothing until the pet falls ill, and until it leaves. */
    static final double SICK_AFTER = 6, GONE_AFTER = 30;
    private static final double AWAY_FLOOR = 10, LOW = 25;

    double food = 80, joy = 80, energy = 80, clean = 80, neglect;
    boolean asleep, sick, gone;
    long born, updated, told;
    int look;

    static PetState adopt(long now, int look) {
        PetState p = new PetState();
        p.born = p.updated = now;
        p.look = look;
        return p;
    }

    boolean alive() {
        return born > 0 && !gone;
    }

    /** 0 egg, 1 baby, 2 child, 3 grown. */
    int stage() {
        long age = updated - born;
        return age < HATCH_MS ? 0 : age < CHILD_MS ? 1 : age < ADULT_MS ? 2 : 3;
    }

    /** Lives through the time up to now. */
    void advance(long now) {
        long passed = now - updated;
        if (passed <= 0) { // the computer's clock was set back
            updated = now;
            born = Math.min(born, now);
            return;
        }
        updated = now;
        if (!alive()) return;
        if (passed >= GONE_AWAY_MS) {
            gone = true;
            return;
        }
        boolean away = passed > AWAY_MS;
        long left = away ? Math.min(passed, AWAY_CAP_MS) : passed;
        left = Math.max(0, Math.min(left, now - born - HATCH_MS)); // nothing happens inside the egg
        while (left > 0 && !gone) {
            long step = Math.min(left, 300_000);
            live(step / (double) HOUR, away);
            left -= step;
        }
        if (passed >= SICK_AWAY_MS) {
            sick = true;
            neglect = Math.max(neglect, SICK_AFTER);
        }
    }

    private void live(double hours, boolean away) {
        double slow = asleep ? 0.5 : 1;
        food = drop(food, 8 * hours * slow, away);
        joy = drop(joy, 6 * hours * slow, away);
        clean = drop(clean, 4 * hours * slow, away);
        if (asleep) {
            energy = Math.min(100, energy + 20 * hours);
            if (energy >= 100) asleep = false;
        } else {
            energy = drop(energy, 6 * hours, away);
            if (energy <= 0) asleep = true; // dozes off by itself
        }
        if (food <= 0 || joy <= 0 || clean <= 0) neglect += hours;
        else if (food > 30 && joy > 30 && clean > 30) neglect = Math.max(0, neglect - 2 * hours);
        if (neglect >= SICK_AFTER) sick = true;
        if (neglect >= GONE_AFTER) gone = true;
    }

    private static double drop(double value, double by, boolean away) {
        double next = Math.max(0, value - by);
        return away ? Math.max(next, Math.min(value, AWAY_FLOOR)) : next;
    }

    // Each action returns why it was not done ("egg", "sleeping", "full", "tired"), or null when it was.

    private String busy() {
        return stage() == 0 ? "egg" : asleep ? "sleeping" : null;
    }

    String feed() {
        if (busy() != null) return busy();
        if (food > 90) return "full";
        food = Math.min(100, food + 25);
        clean = Math.max(0, clean - 3);
        return null;
    }

    String play() {
        if (busy() != null) return busy();
        if (energy < 10) return "tired";
        joy = Math.min(100, joy + 20);
        energy = Math.max(0, energy - 8);
        food = Math.max(0, food - 4);
        return null;
    }

    String wash() {
        if (busy() != null) return busy();
        clean = 100;
        return null;
    }

    String sleep() {
        if (stage() == 0) return "egg";
        asleep = !asleep;
        return null;
    }

    void heal() {
        if (!sick) return;
        sick = false;
        neglect = 0;
        joy = Math.max(0, joy - 10); // medicine is bitter
    }

    /** What it is missing most: "sick", "hungry", "dirty", "bored", "sleepy", or null when all is well. */
    String need() {
        if (!alive() || stage() == 0) return null;
        if (sick) return "sick";
        if (food < LOW) return "hungry";
        if (asleep) return null; // let it sleep
        if (clean < LOW) return "dirty";
        if (joy < LOW) return "bored";
        return energy < LOW ? "sleepy" : null;
    }
}
