package dev.vlads.uphone.apps;

import dev.vlads.uphone.UPhone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;

import java.util.Arrays;
import java.util.Comparator;

/**
 * A Minecraft skin as a model that turns, cut from the 64 by 64 picture (the new layout, with the second layer for the
 * hair and clothes). Seen without perspective, every side of every box is a parallelogram, so each one is just its piece
 * of the picture drawn through a matrix. That keeps the model inside the phone's own transform and clipping, and lets as
 * many stand on one screen as wanted, which the game's own skin picture-in-picture does not.
 */
final class SkinFigure {
    /** A box of the body: its corner and size in skin pixels (feet at y = 0), where its net starts and its second layer's. */
    private record Part(float x, float y, float z, int w, int h, int d, int u, int v, int hatU, int hatV, float puff) {
    }

    private SkinFigure() {
    }

    static Identifier texture(String id) {
        return UPhone.id("textures/skins/" + id + ".png");
    }

    /**
     * Draws the skin with its middle at {@code cx}, {@code cy}; {@code s} screen units per skin pixel. {@code yaw} turns it
     * about its axis (0 is face on), {@code pitch} above 0 looks at it from a little above. Both in radians.
     */
    static void draw(GuiGraphicsExtractor g, Identifier skin, boolean slim, float yaw, float pitch, float cx, float cy, float s) {
        int arm = slim ? 3 : 4;
        Part[] parts = {
                new Part(-4, 24, -4, 8, 8, 8, 0, 0, 32, 0, 0.5f),
                new Part(-4, 12, -2, 8, 12, 4, 16, 16, 16, 32, 0.25f),
                new Part(-4 - arm, 12, -2, arm, 12, 4, 40, 16, 40, 32, 0.25f),
                new Part(4, 12, -2, arm, 12, 4, 32, 48, 48, 48, 0.25f),
                new Part(-4, 0, -2, 4, 12, 4, 0, 16, 0, 32, 0.25f),
                new Part(0, 0, -2, 4, 12, 4, 16, 48, 0, 48, 0.25f)};
        float[] view = {(float) Math.cos(yaw), (float) Math.sin(yaw), (float) Math.cos(pitch), (float) Math.sin(pitch)};
        // The far parts first, so the near ones cover them. Legs, body and head are stacked, so seen from above the lower
        // goes first whatever its depth (from below, the higher); only parts of one height are told apart by depth.
        float up = pitch < 0 ? -1 : 1;
        Arrays.sort(parts, Comparator.comparingDouble(
                p -> up * p.y * 1000 + turn(view, p.x + p.w / 2f, p.y + p.h / 2f - 16, p.z + p.d / 2f)[2]));
        for (Part p : parts) {
            box(g, skin, p, p.u, p.v, 0, view, cx, cy, s);
            box(g, skin, p, p.hatU, p.hatV, p.puff, view, cx, cy, s);
        }
    }

    /** A face of a model ready to draw: where it goes on the screen and how far off it is. */
    private record Flat(ModelData.Quad quad, float[] o, float[] a, float[] b, float depth) {
    }

    /** A model's picture coordinates may be fractions of a pixel: they are counted in 64ths. */
    private static final int FINE = 64;

    /**
     * Draws a 3D model with its middle at {@code cx}, {@code cy}, so sized that turned any way it stays within
     * {@code reach} of there. {@code textures} and {@code sizes} go by the numbers the faces name.
     */
    static void draw(GuiGraphicsExtractor g, ModelData.Mesh mesh, Identifier[] textures, java.util.List<ModelData.Texture> sizes,
                     float yaw, float pitch, float cx, float cy, float reach) {
        float[] view = {(float) Math.cos(yaw), (float) Math.sin(yaw), (float) Math.cos(pitch), (float) Math.sin(pitch)};
        float s = reach / mesh.radius();
        java.util.List<Flat> flats = new java.util.ArrayList<>();
        for (ModelData.Quad q : mesh.quads()) {
            float[] o = turn(view, q.o()[0], q.o()[1], q.o()[2]);
            float[] a = turn(view, q.a()[0], q.a()[1], q.a()[2]), b = turn(view, q.b()[0], q.b()[1], q.b()[2]);
            if ((a[1] * b[0] - a[0] * b[1]) * s * s <= 0.01f) continue; // turned away, or seen edge on
            flats.add(new Flat(q, o, a, b, o[2] + (a[2] + b[2]) / 2));
        }
        flats.sort(Comparator.comparingDouble(Flat::depth));
        Matrix3x2fStack pose = g.pose();
        for (Flat f : flats) {
            ModelData.Face face = f.quad.face();
            ModelData.Texture size = sizes.get(face.t());
            int tw = size.w() * FINE, th = size.h() * FINE;
            int u = Math.round(face.u1() * FINE), v = Math.round(face.v1() * FINE);
            int du = Math.round(face.u2() * FINE) - u, dv = Math.round(face.v2() * FINE) - v;
            // A face that takes a line of the picture still gets a colour.
            if (du == 0) du = u < tw ? 1 : -1;
            if (dv == 0) dv = v < th ? 1 : -1;
            int w = Math.abs(du), h = Math.abs(dv);
            pose.pushMatrix();
            pose.mul(new Matrix3x2f(f.a[0] * s / w, -f.a[1] * s / w, f.b[0] * s / h, -f.b[1] * s / h,
                    cx + f.o[0] * s, cy - f.o[1] * s));
            g.blit(RenderPipelines.GUI_TEXTURED, textures[face.t()], 0, 0, u, v, w, h, du, dv, tw, th, shade(f.a, f.b));
            pose.popMatrix();
        }
    }

    /** The light stands in front, above and to the left: the normal is the down edge crossed with the width edge. */
    private static int shade(float[] a, float[] b) {
        float nx = b[1] * a[2] - b[2] * a[1], ny = b[2] * a[0] - b[0] * a[2], nz = b[0] * a[1] - b[1] * a[0];
        float lit = (-0.25f * nx + 0.45f * ny + 0.86f * nz) / (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        return 0xFF000000 | Math.round(255 * Math.min(1, 0.64f + 0.4f * Math.max(0, lit))) * 0x010101;
    }

    /** The point turned by the yaw and then the pitch: x to the right, y up, z towards the viewer. */
    private static float[] turn(float[] view, float x, float y, float z) {
        float tx = x * view[0] + z * view[1], tz = -x * view[1] + z * view[0];
        return new float[]{tx, y * view[2] - tz * view[3], y * view[3] + tz * view[2]};
    }

    private static void box(GuiGraphicsExtractor g, Identifier skin, Part p, int u, int v, float puff, float[] view,
                            float cx, float cy, float s) {
        float x0 = p.x - puff, x1 = p.x + p.w + puff, y0 = p.y - puff - 16, y1 = p.y + p.h + puff - 16;
        float z0 = p.z - puff, z1 = p.z + p.d + puff, w = x1 - x0, h = y1 - y0, d = z1 - z0;
        // Each side: the corner its picture starts at, the edge along the picture's width and the edge down it.
        face(g, skin, view, x0, y1, z1, w, 0, 0, 0, -h, 0, u + p.d, v + p.d, p.w, p.h, cx, cy, s);
        face(g, skin, view, x1, y1, z0, -w, 0, 0, 0, -h, 0, u + 2 * p.d + p.w, v + p.d, p.w, p.h, cx, cy, s);
        face(g, skin, view, x0, y1, z0, 0, 0, d, 0, -h, 0, u, v + p.d, p.d, p.h, cx, cy, s);
        face(g, skin, view, x1, y1, z1, 0, 0, -d, 0, -h, 0, u + p.d + p.w, v + p.d, p.d, p.h, cx, cy, s);
        face(g, skin, view, x0, y1, z0, w, 0, 0, 0, 0, d, u + p.d, v, p.w, p.d, cx, cy, s);
        // The underside's picture runs the other way down, as in the game.
        face(g, skin, view, x0, y0, z1, w, 0, 0, 0, 0, -d, u + p.d + p.w, v + p.d, p.w, -p.d, cx, cy, s);
    }

    private static void face(GuiGraphicsExtractor g, Identifier skin, float[] view, float x, float y, float z,
                             float ax, float ay, float az, float bx, float by, float bz, int u, int v, int tw, int th,
                             float cx, float cy, float s) {
        float[] o = turn(view, x, y, z), a = turn(view, ax, ay, az), b = turn(view, bx, by, bz);
        int down = Math.abs(th); // below 0: the picture is read upwards from v
        float m00 = a[0] * s / tw, m01 = -a[1] * s / tw, m10 = b[0] * s / down, m11 = -b[1] * s / down;
        if (m00 * m11 - m01 * m10 <= 0.001f) return; // turned away, or seen edge on
        Matrix3x2fStack pose = g.pose();
        pose.pushMatrix();
        pose.mul(new Matrix3x2f(m00, m01, m10, m11, cx + o[0] * s, cy - o[1] * s));
        g.blit(RenderPipelines.GUI_TEXTURED, skin, 0, 0, u, v, tw, down, tw, th, 64, 64, shade(a, b));
        pose.popMatrix();
    }
}
