package dev.vlads.uphone.apps;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix3x2fStack;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Cards that travel instead of jumping. A game asks every frame where a card (by a key of its own) should be; the card
 * that is new flies in from where the caller says, one after another (the deal, spinning a little and turning face up
 * on the way), and the one whose place has changed glides from where it was shown to the new place. Cards not asked
 * for in a frame are forgotten. Nothing is saved.
 */
final class Glide {
    private static final long MOVE_MS = 300, FLIP_MS = 240, STAGGER_MS = 55;
    private static final int MAX_STAGGER = 12;

    /** Where and how to draw one card now. The object is reused: take the numbers before asking for the next card. */
    static final class Pose {
        float x, y;
        /** 1 is flat to the viewer; less, the card is turning over, as seen from the side. */
        float scaleX = 1;
        /** The tilt in radians, only while it flies in. */
        float angle;
        /** False while its turn has not come yet. */
        boolean visible = true;
        /** The face is up: the back otherwise. */
        boolean face;
    }

    /** What to draw at a corner of a card. */
    interface Painter {
        void at(GuiGraphicsExtractor g, float x, float y);
    }

    private static final class Node {
        float x, y, fromX, fromY, toX, toY;
        long start, flipAt = -1;
        boolean face, seen;
        float spin;
    }

    private final Map<Integer, Node> nodes = new HashMap<>();
    private final Pose pose = new Pose();
    private int fresh;
    private long beganAt;

    /** Before the first card of a frame. */
    void begin() {
        long now = System.currentTimeMillis();
        if (now - beganAt > 800) nodes.clear(); // the table was away a while: the cards are dealt again
        beganAt = now;
        fresh = 0;
        for (Node n : nodes.values()) n.seen = false;
    }

    /** After the last card of a frame: the cards not asked for are forgotten. */
    void end() {
        for (Iterator<Node> it = nodes.values().iterator(); it.hasNext(); ) {
            if (!it.next().seen) it.remove();
        }
    }

    /** Forgets all cards: the next ones fly in again. */
    void clear() {
        nodes.clear();
    }

    /**
     * A card let go away from its place: from now on it glides from (x, y), where the hand left it, to wherever it belongs
     * (its old place, or the new one if the game has moved it).
     */
    void fling(int key, float x, float y) {
        Node n = nodes.get(key);
        if (n == null) return;
        n.x = n.fromX = x;
        n.y = n.fromY = y;
        n.start = System.currentTimeMillis();
        n.spin = 0;
    }

    /** Where the card is shown now, or null when it is not known (never asked for). */
    float[] shown(int key) {
        Node n = nodes.get(key);
        return n == null ? null : new float[]{n.x, n.y};
    }

    /**
     * The pose of a card that belongs at (x, y) and shows its face or its back.
     *
     * @param fromX     where a new card flies in from; NaN for a card that is simply there from now on
     * @param fromDown  a new card comes face down and turns over on the way (if it is to show its face)
     */
    Pose at(int key, float x, float y, float fromX, float fromY, boolean face, boolean fromDown) {
        long now = System.currentTimeMillis();
        Node n = nodes.get(key);
        if (n == null) {
            n = new Node();
            nodes.put(key, n);
            boolean instant = Float.isNaN(fromX); // no origin given: it is simply there
            n.x = n.fromX = instant ? x : fromX;
            n.y = n.fromY = instant ? y : fromY;
            n.toX = x;
            n.toY = y;
            n.start = instant ? now - MOVE_MS : now + Math.min(fresh++, MAX_STAGGER) * STAGGER_MS;
            n.spin = fresh % 2 == 0 ? 0.5f : -0.5f;
            n.face = face;
            if (instant) n.spin = 0;
            else if (face && fromDown) n.flipAt = n.start + MOVE_MS / 2;
            else if (!fromDown) n.spin = 0;
        } else {
            if (Math.abs(n.toX - x) > 0.5f || Math.abs(n.toY - y) > 0.5f) {
                n.fromX = n.x;
                n.fromY = n.y;
                n.toX = x;
                n.toY = y;
                n.start = now;
                n.spin = 0;
            }
            if (face && !n.face) n.flipAt = now; // turned over on the table
            if (!face) n.flipAt = -1;
            n.face = face;
        }
        n.seen = true;
        float t = Math.max(0, Math.min(1, (now - n.start) / (float) MOVE_MS)), e = 1 - (1 - t) * (1 - t) * (1 - t);
        n.x = n.fromX + (n.toX - n.fromX) * e;
        n.y = n.fromY + (n.toY - n.fromY) * e;
        pose.x = n.x;
        pose.y = n.y;
        pose.visible = now >= n.start;
        pose.angle = n.spin * (1 - e);
        pose.scaleX = 1;
        pose.face = face;
        if (face && n.flipAt >= 0 && now < n.flipAt + FLIP_MS) {
            float f = (now - n.flipAt) / (float) FLIP_MS;
            pose.face = f >= 0.5f;
            if (f < 0) pose.face = false;
            pose.scaleX = Math.max(0.04f, Math.abs((float) Math.cos(Math.max(0, f) * Math.PI)));
        }
        return pose;
    }

    /** Draws the card as the pose says, w by h; {@code front} and {@code back} paint at the corner they are given. */
    static void draw(GuiGraphicsExtractor g, Pose p, float w, float h, Painter front, Painter back) {
        if (!p.visible) return;
        Painter paint = p.face ? front : back;
        if (p.scaleX >= 0.999f && p.angle == 0) {
            paint.at(g, p.x, p.y);
            return;
        }
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        float cx = p.x + w / 2, cy = p.y + h / 2;
        pose.translate(cx, cy);
        if (p.angle != 0) pose.rotate(p.angle);
        pose.scale(p.scaleX, 1);
        pose.translate(-cx, -cy);
        paint.at(g, p.x, p.y);
        pose.popMatrix();
    }
}
