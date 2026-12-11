package dev.vlads.uphone.ui;

/**
 * Where a bent arm and the phone are when a player talks with the phone at the ear: the elbow down and a little
 * forward, the forearm up to the head, the phone standing along the cheek with its foot towards the mouth. The game's
 * arm is one straight box longer than the way from the shoulder to the ear, so it is drawn here as two.
 *
 * <p>In the player model's units: y runs down, the face looks to -z, the player's left is +x.
 * {@code side} is +1 for the left arm and -1 for the right one. Plain numbers only, so it can be checked on its own.
 */
public record EarPose(float[] shoulder, float[] elbow, float[] hand, float[] phone, float[] up, float[] out) {
    /** The phone's height: a little less than the head's. */
    public static final float PHONE = 7.5f;
    /** How far the top of the phone leans back from straight up. */
    private static final float LEAN = 0.42f;

    /**
     * @param arm   the pivot of the arm: x, y, z
     * @param head  the pivot of the head
     * @param yaw   the head's turn, radians
     * @param pitch the head's nod, radians
     */
    public static EarPose of(int side, float[] arm, float[] head, float yaw, float pitch) {
        float[] shoulder = {arm[0] + side, arm[1], arm[2]};
        // The elbow hangs by the chest and follows half of the head's turn.
        float[] bend = turn(new float[]{side * 1.8f, 3.8f, -3.2f}, yaw / 2, 0);
        float[] elbow = {shoulder[0] + bend[0], shoulder[1] + bend[1], shoulder[2] + bend[2]};
        // The rest sits on the head, wherever it looks. The fist is outside the phone's back and covers its lower half.
        float[] hand = at(head, new float[]{side * 6.9f, -1.8f, -1f}, yaw, pitch);
        float[] phone = at(head, new float[]{side * 4.5f, -2.5f, -0.8f}, yaw, pitch);
        float[] up = turn(new float[]{0, -(float) Math.cos(LEAN), (float) Math.sin(LEAN)}, yaw, pitch);
        float[] out = turn(new float[]{side, 0, 0}, yaw, pitch); // from the ear to the back of the phone
        return new EarPose(shoulder, elbow, hand, phone, up, out);
    }

    private static float[] at(float[] pivot, float[] v, float yaw, float pitch) {
        float[] t = turn(v, yaw, pitch);
        return new float[]{pivot[0] + t[0], pivot[1] + t[1], pivot[2] + t[2]};
    }

    /** A model part's own order of turning: about x, then about y. */
    private static float[] turn(float[] v, float yaw, float pitch) {
        float cp = (float) Math.cos(pitch), sp = (float) Math.sin(pitch), cy = (float) Math.cos(yaw), sy = (float) Math.sin(yaw);
        float y = v[1] * cp - v[2] * sp, z = v[1] * sp + v[2] * cp;
        return new float[]{v[0] * cy + z * sy, y, -v[0] * sy + z * cy};
    }

    /**
     * The axes of a limb running from {@code a} to {@code b}, in the arm's own order: x across, y along it, z towards
     * its back, as for an arm hanging down. Then its length.
     */
    public static float[][] limb(float[] a, float[] b) {
        float[] y = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        float length = (float) Math.sqrt(y[0] * y[0] + y[1] * y[1] + y[2] * y[2]);
        for (int i = 0; i < 3; i++) y[i] /= length;
        float[] z = {-y[2] * y[0], -y[2] * y[1], 1 - y[2] * y[2]};
        float n = (float) Math.sqrt(z[0] * z[0] + z[1] * z[1] + z[2] * z[2]);
        for (int i = 0; i < 3; i++) z[i] /= n;
        float[] x = {y[1] * z[2] - y[2] * z[1], y[2] * z[0] - y[0] * z[2], y[0] * z[1] - y[1] * z[0]};
        return new float[][]{x, y, z, {length}};
    }
}
