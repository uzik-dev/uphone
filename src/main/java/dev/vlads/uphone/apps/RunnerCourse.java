package dev.vlads.uphone.apps;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The run of {@link RunnerApp} as numbers only: three tracks, what comes along them and where the runner is. Distances
 * are in blocks; the runner stays at z = 0 and the world comes towards them. Lanes are -1, 0, 1.
 */
final class RunnerCourse {
    static final float FAR = 60, TRAIN_TOP = 2.2f, RAMP = 4, AIR = 4.4f;
    static final float ROLL = 0.7f;
    private static final float GRAVITY = 24, JUMP = 8.5f, HIGH_JUMP = 11.8f, CHASE = 6;
    static final int TRAIN = 0, FENCE = 1, HAY = 2, GATE = 3, EMERALD = 4, MAGNET = 5, ELYTRA = 6, BOOTS = 7, DOUBLE = 8;
    static final float[] LASTS = {0, 0, 0, 0, 0, 10, 7, 10, 10};
    static final float BOARD = 15;

    /** What happened in a step, for the sounds: bits of {@link #advance}. */
    static final int PICKED = 1, POWER = 2, STUMBLED = 4, CRASHED = 8, BROKE = 16;

    static final class Thing {
        final int kind, lane, look;
        /** Where it begins, the nearest point; a train goes on for {@code length} behind that. */
        float z, x, y;
        float length, own;
        boolean ramp;

        Thing(int kind, int lane, float z, float y, int look) {
            this.kind = kind;
            this.lane = lane;
            this.z = z;
            this.x = lane;
            this.y = y;
            this.look = look;
        }
    }

    final List<Thing> things = new ArrayList<>();
    final Random random;
    int lane;
    /** How long the roll now under way has been going, for drawing it. */
    float tumble;
    float x, y, rise, roll, floor, speed, distance, safe, chase, shake;
    float magnet, elytra, boots, twice, board;
    double points;
    int emeralds;
    boolean dead;
    private float nextRow, nextPower, nextOncoming = 120;
    private int path;
    /** Where the last train of each track ends. */
    private final float[] end = new float[3];
    private int events;

    RunnerCourse(Random random) {
        this.random = random;
        speed = 11;
        nextRow = 18;
        nextPower = 90;
    }

    int score() {
        return (int) points + emeralds * 10;
    }

    boolean rolling() {
        return roll > 0;
    }

    boolean grounded() {
        return y <= floor + 0.01f && elytra <= 0;
    }

    // ---- what the player does ----

    /** To the next track; a train alongside throws the runner back and counts as a stumble. */
    void side(int dx) {
        int to = Math.max(-1, Math.min(1, lane + dx));
        if (to == lane) return;
        if (elytra <= 0 && solid(to) > y + 0.6f) {
            stumble();
            return;
        }
        lane = to;
    }

    boolean jump() {
        if (!grounded()) return false;
        rise = boots > 0 ? HIGH_JUMP : JUMP;
        y = floor + 0.02f;
        roll = 0;
        return true;
    }

    /** Steps onto a hoverboard; false while one is ridden, in flight or after a crash. */
    boolean ride() {
        if (dead || board > 0 || elytra > 0) return false;
        board = BOARD;
        return true;
    }

    void duck() {
        if (elytra > 0) return;
        if (roll <= 0) tumble = 0;
        roll = ROLL;
        if (!grounded()) rise = Math.min(rise, -14); // down at once from a jump
    }

    /** After a crash: the way ahead is cleared. */
    void revive() {
        things.removeIf(t -> t.kind < EMERALD && t.z < 22);
        dead = false;
        chase = roll = rise = 0;
        floor = y = 0;
        safe = 1.5f;
        end[0] = end[1] = end[2] = 0;
        for (Thing t : things) if (t.kind == TRAIN) end[t.lane + 1] = Math.max(end[t.lane + 1], t.z + t.length);
    }

    // ---- time ----

    int advance(float dt) {
        events = 0;
        if (dead || dt <= 0) return 0;
        float moved = speed * dt;
        speed = Math.min(24, speed + dt * 0.15f);
        distance += moved;
        points += moved * (twice > 0 ? 2 : 1);
        x += (lane - x) * Math.min(1, dt * 13);
        roll = Math.max(0, roll - dt);
        tumble += dt;
        safe = Math.max(0, safe - dt);
        chase = Math.max(0, chase - dt);
        shake = Math.max(0, shake - dt);
        magnet = Math.max(0, magnet - dt);
        boots = Math.max(0, boots - dt);
        twice = Math.max(0, twice - dt);
        board = Math.max(0, board - dt);
        boolean flew = elytra > 0;
        elytra = Math.max(0, elytra - dt);
        if (flew && elytra == 0) safe = 1.6f; // time to find the ground
        for (int i = 0; i < 3; i++) end[i] -= moved;
        nextRow -= moved;
        nextPower -= moved;
        nextOncoming -= moved;
        if (nextRow <= 0) row();
        move(dt, moved);
        stand(dt);
        meet(moved);
        return events;
    }

    private void move(float dt, float moved) {
        for (int i = things.size() - 1; i >= 0; i--) {
            Thing t = things.get(i);
            t.z -= moved + t.own * dt;
            if (magnet > 0 && t.kind == EMERALD && t.z < 8 && t.z > -1) {
                float pull = Math.min(1, dt * 9);
                t.x += (x - t.x) * pull;
                t.y += (y + 0.9f - t.y) * pull;
                t.z -= t.z * pull;
            }
            if (t.z + t.length < -5) things.remove(i);
        }
    }

    /** How high the top of what stands in a lane beside the runner is, 0 where the track is free. */
    private float solid(int l) {
        float top = 0;
        for (Thing t : things) {
            if (t.kind != TRAIN || t.lane != l) continue;
            if (t.z <= 0.4f && t.z + t.length >= -0.4f) top = Math.max(top, TRAIN_TOP);
            else if (t.ramp && t.z > 0.4f && t.z - RAMP <= 0) top = Math.max(top, TRAIN_TOP * (RAMP - t.z) / RAMP);
        }
        return top;
    }

    /** Falling, flying, standing on a train or running into its front. */
    private void stand(float dt) {
        if (elytra > 0) {
            y += (AIR - y) * Math.min(1, dt * 5);
            rise = 0;
            floor = 0;
            return;
        }
        int l = Math.round(x);
        float under = 0;
        for (Thing t : things) {
            if (t.kind != TRAIN || t.lane != l) continue;
            float top;
            if (t.z <= 0.35f && t.z + t.length >= -0.35f) top = TRAIN_TOP;
            else if (t.ramp && t.z > 0.35f && t.z - RAMP <= 0) top = TRAIN_TOP * (RAMP - t.z) / RAMP;
            else continue;
            if (y >= top - 0.8f) under = Math.max(under, top);
            else if (safe <= 0) {
                crash();
                break; // the list may have changed under the loop
            }
        }
        boolean was = y <= floor + 0.01f && rise <= 0;
        floor = under;
        rise -= GRAVITY * dt;
        y += rise * dt;
        if (y <= floor || was && rise <= 0 && y - floor < 0.6f) { // down a ramp without bouncing
            y = floor;
            rise = 0;
        }
    }

    private void meet(float moved) {
        int l = Math.round(x);
        for (int i = things.size() - 1; i >= 0; i--) {
            Thing t = things.get(i);
            if (t.kind == TRAIN || dead) continue;
            if (t.kind >= EMERALD) {
                if (t.z > 0.6f || t.z < -moved - 0.6f || Math.abs(t.x - x) > 0.55f || Math.abs(t.y - y - 0.9f) > 1.2f) continue;
                things.remove(i);
                take(t.kind);
                continue;
            }
            // A barrier, at the moment it goes past.
            if (t.lane != l || t.z > 0 || t.z + moved <= 0 || safe > 0 || elytra > 0) continue;
            if (t.kind == GATE) {
                if (roll > 0 || y >= 2.1f) continue;
                crash();
            } else if (y < 0.6f) {
                crash();
            } else if (y < 0.95f) {
                stumble();
            } else continue;
            break; // one barrier a step; a broken board takes some out of the list
        }
    }

    private void take(int kind) {
        if (kind == EMERALD) {
            emeralds++;
            events |= PICKED;
            return;
        }
        events |= POWER;
        switch (kind) {
            case MAGNET -> magnet = LASTS[MAGNET];
            case BOOTS -> boots = LASTS[BOOTS];
            case DOUBLE -> twice = LASTS[DOUBLE];
            default -> {
                elytra = LASTS[ELYTRA];
                roll = 0;
                for (int i = 0; i < 40; i++) {
                    int at = Math.round((float) Math.sin(i / 6.0));
                    things.add(new Thing(EMERALD, at, 14 + i * 1.8f, AIR + 0.9f, 0));
                }
            }
        }
    }

    private void stumble() {
        events |= STUMBLED;
        shake = 0.35f;
        if (chase > 0) crash();
        else chase = CHASE;
    }

    private void crash() {
        if (board > 0) { // the board takes the blow: it breaks, and the way ahead in this track is cleared
            board = 0;
            chase = 0;
            safe = 1.6f;
            events |= BROKE;
            things.removeIf(t -> t.kind < EMERALD && (t.lane == lane || t.lane == Math.round(x)) && t.z < 9 && t.z + t.length > -1);
            return;
        }
        dead = true;
        events |= CRASHED;
    }

    // ---- what comes ----

    /**
     * One row. {@code path} is a track that never gets a train, so there is always a way through; it moves only to a
     * track whose trains have ended well before this row.
     */
    private void row() {
        float z = FAR;
        int other = random.nextInt(3) - 1;
        if (random.nextFloat() < 0.35f && end[other + 1] < z - 10) path = other;
        float gap = Math.max(10, speed * 0.8f);
        boolean coins = false;
        // A train that comes towards the runner passes places that were laid out before it, so it is only sent over
        // tracks with no train ahead at all; when one is due, no standing trains are laid until that is so.
        boolean due = nextOncoming <= 0, clear = end[0] <= 0 && end[1] <= 0 && end[2] <= 0;
        if (due && clear) {
            int l = (path + 2 + random.nextInt(2)) % 3 - 1; // either of the two other tracks
            Thing t = new Thing(TRAIN, l, z, 0, random.nextInt(4));
            t.length = 5 * (1 + random.nextInt(2)) - 0.4f;
            t.own = 6;
            end[l + 1] = z + t.length;
            things.add(t);
            nextOncoming = 130 + random.nextInt(120);
        }
        for (int l = -1; l <= 1; l++) {
            if (end[l + 1] > z - 4) continue; // a train is still here
            float roll = random.nextFloat();
            if (l != path && !due && roll < 0.42f) {
                Thing t = new Thing(TRAIN, l, z, 0, random.nextInt(4));
                t.length = 5 * (1 + random.nextInt(3)) - 0.4f;
                t.ramp = random.nextFloat() < 0.4f;
                if (t.ramp) t.z += RAMP;
                end[l + 1] = t.z + t.length;
                things.add(t);
                if (t.ramp && random.nextFloat() < 0.8f) {
                    for (float a = 1; a < t.length; a += 1.8f) things.add(new Thing(EMERALD, l, t.z + a, TRAIN_TOP + 0.9f, 0));
                }
            } else if (roll < 0.75f) {
                int kind = FENCE + random.nextInt(3);
                things.add(new Thing(kind, l, z, 0, 0));
                if (l == path && kind != GATE && random.nextFloat() < 0.6f) { // an arc over it
                    for (int i = -2; i <= 2; i++) {
                        things.add(new Thing(EMERALD, l, z + i * 1.5f, 2.3f - 0.25f * i * i, 0));
                    }
                    coins = true;
                }
            }
        }
        if (nextPower <= 0 && elytra <= 0) {
            things.add(new Thing(MAGNET + random.nextInt(4), path, z + gap / 2, 1.1f, 0));
            nextPower = 110 + random.nextInt(90);
        } else if (!coins && random.nextFloat() < 0.75f) {
            for (int i = 0; i < 5; i++) things.add(new Thing(EMERALD, path, z + 2.5f + i * 1.5f, 0.8f, 0));
        }
        nextRow = gap;
    }
}
