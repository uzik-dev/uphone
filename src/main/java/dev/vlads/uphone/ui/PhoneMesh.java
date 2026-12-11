package dev.vlads.uphone.ui;

import static dev.vlads.uphone.ui.Phone.H;
import static dev.vlads.uphone.ui.Phone.COL;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Quaternionf;

/**
 * The phone as a solid object, built from the same measurements as the flat one: rounded body with bevelled
 * edges, glass, buttons, the make's own camera on the back, and the owner's case and charm. Coordinates are phone
 * units centred on the body, x to the right as seen from the front, y up, the screen facing +z.
 */
public final class PhoneMesh {
    public static final float THICK = 24;
    /** How far a case reaches out past the body. */
    static final float CASE = 6;
    private static final float HALF = THICK / 2, BEVEL = 3.5f;
    private static final int SEGMENTS = 6;
    private static final Identifier WHITE = UPhone.id("textures/gui/white.png");
    private static final int LENS = 0xFF101218, GLINT = 0xFF3A5890;

    /** The picture on the display: a texture and the part of it shown. */
    public record Picture(Identifier texture, float u0, float v0, float u1, float v1) {
        public static Picture whole(Identifier texture) {
            return new Picture(texture, 0, 0, 1, 1);
        }

        /** The middle of a w by h texture, cut to the display's shape. */
        public static Picture cover(Identifier texture, int w, int h) {
            return cover(texture, w, h, (float) COL / H);
        }

        /** The middle of a w by h texture, cut to a display want times as wide as it is tall. */
        public static Picture cover(Identifier texture, int w, int h, float want) {
            float have = (float) w / h;
            float du = have > want ? want / have : 1, dv = have > want ? 1 : have / want;
            return new Picture(texture, (1 - du) / 2, (1 - dv) / 2, (1 + du) / 2, (1 + dv) / 2);
        }
    }

    private PhoneMesh() {
    }

    /**
     * @param side  -1 or 1: the edge, left or right as seen from the front, where the charm hangs
     * @param turn  how far the charm is turned about its string, so that its face is to the eye
     * @param swing how far the charm has swung from hanging straight down, in radians
     */
    public static void submit(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, Picture picture,
                              PhoneStyle style, float side, float turn, float swing, int light) {
        submit(pose, out, model, color, picture, style, side, turn, swing, light, 0);
    }

    /** @param widen how much wider than the make's own body: the unfolded Duo is one body with both screens */
    static void submit(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, Picture picture,
                       PhoneStyle style, float side, float turn, float swing, int light, int widen) {
        submit(pose, out, model, color, picture, style, side, turn, swing, light, widen, null);
    }

    /** @param lid the picture on the open Duo's outer screen, for those who see it from behind; else null */
    static void submit(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, Picture picture,
                       PhoneStyle style, float side, float turn, float swing, int light, int widen, Picture lid) {
        PhoneStyle.Case cover = style.cover();
        float grow = grow(style);
        int button = cover == PhoneStyle.Case.NONE || cover.seeThrough() ? Draw.mix(color, 0xFF000000, 0.15f)
                : Draw.mix(cover.color, 0xFF000000, 0.12f); // a case has its own button covers
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE),
                (at, vc) -> body(new Brush(at, vc, light), model, color, grow, button, widen));
        out.submitCustomGeometry(pose, RenderTypes.text(picture.texture()),
                (at, vc) -> display(at, vc, model, picture, model.screenW() + widen, 0, HALF + 0.6f, 1));
        if (lid != null) outerScreen(pose, out, model, lid, cover != PhoneStyle.Case.NONE, widen, light);
        if (cover != PhoneStyle.Case.NONE) {
            Identifier art = style.texture();
            float mapW = model.bodyW() + widen + 2 * CASE, mapH = model.bodyH() + 2 * CASE;
            out.submitCustomGeometry(pose, cover.seeThrough() ? RenderTypes.entityTranslucent(art)
                            : RenderTypes.entityCutout(art),
                    (at, vc) -> cover(new Brush(at, vc, light, mapW, mapH), model, widen));
        }
        if (style.charm() != PhoneStyle.Charm.NONE) {
            // From a ring on the side near the top, so that the hand does not hide it.
            pose.pushPose();
            pose.translate(side * ((model.bodyW() + widen) / 2f + grow + 3), model.bodyH() / 2f - 40, 0);
            pose.rotate(new Quaternionf().rotationY(turn).rotateZ(swing));
            out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE),
                    (at, vc) -> charm(new Brush(at, vc, light), style.charm(), side));
            pose.popPose();
        }
    }

    static float grow(PhoneStyle style) {
        return style.cover() == PhoneStyle.Case.NONE ? 0 : CASE;
    }

    /** The shell round the sides and back with rounded edges, its lip just over the edge of the glass. */
    private static void cover(Brush b, PhoneModel m, int widen) {
        float hw = (m.bodyW() + widen) / 2f, hh = m.bodyH() / 2f, back = -HALF - 3.5f, front = HALF + 2;
        float[] outer = inset(m, hw, hh, 0), rear = inset(m, hw, hh, 2.5f), brim = inset(m, hw, hh, 1.2f);
        float[] lip = rounded(-hw + 1.5f, -hh + 1.5f, hw - 1.5f, hh - 1.5f, Math.max(1, m.frameR - 1.5f));
        b.face(rear, back, -1, -1);
        b.band(rear, back, outer, back + 2.5f, -1, -0.7f);
        b.band(outer, back + 2.5f, outer, front - 1.2f, -1, 0);
        b.band(outer, front - 1.2f, brim, front, -1, 0.7f);
        b.band(brim, front, lip, front, -1, 1);
        b.band(lip, front, lip, HALF, -1, 0);
        // The raised edge that keeps the camera off the table.
        float[] a = m.cameraArea(); // seen from behind: its left is at +x here
        float x0 = hw - a[2], x1 = hw - a[0], y0 = hh - a[3], y1 = hh - a[1], r = a[4], up = back - 2.5f;
        float[] round = rounded(x0 - 1, y0 - 1, x1 + 1, y1 + 1, r + 1);
        float[] hole = rounded(x0 + 1.5f, y0 + 1.5f, x1 - 1.5f, y1 - 1.5f, Math.max(1, r - 1.5f));
        b.band(round, back, round, up, -1, 0);
        b.band(round, up, hole, up, -1, -1);
        b.band(hole, up, hole, back, -1, 0);
    }

    /** The case's outline, so far in from its widest. */
    private static float[] inset(PhoneModel m, float hw, float hh, float by) {
        float out = CASE - by;
        return rounded(-hw - out, -hh - out, hw + out, hh + out, m.frameR + out);
    }

    /** A split ring on a loop, a chain of links going outwards and down, a jump ring and the charm itself. */
    private static void charm(Brush b, PhoneStyle.Charm charm, float side) {
        int metal = 0xFFB4B8C4, dark = 0xFF70747F;
        float px = side * 62, top = -66, size = 7;
        b.box(-4, -4, -3.5f, 4, 4, 3.5f, dark);
        ring(b, side * 6, -3, 8, 1.6f, metal);
        // Links in turn open, facing the front, and edge on.
        float x0 = side * 9.5f, y0 = -10, x1 = px, y1 = top - 1;
        float length = (float) Math.hypot(x1 - x0, y1 - y0), dx = (x1 - x0) / length, dy = (y1 - y0) / length;
        int links = Math.max(2, Math.round(length / 10));
        float step = length / links;
        for (int i = 0; i < links; i++) {
            float cx = x0 + dx * step * (i + 0.5f), cy = y0 + dy * step * (i + 0.5f), half = step * 0.7f;
            if (i % 2 == 0) {
                float lastX = cx + dx * half, lastY = cy + dy * half;
                for (int j = 1; j <= 8; j++) {
                    double a = Math.PI * 2 * j / 8;
                    float along = (float) Math.cos(a) * half, across = (float) Math.sin(a) * 4;
                    float x = cx + dx * along - dy * across, y = cy + dy * along + dx * across;
                    b.bar(lastX, lastY, x, y, 1.2f, 1.2f, metal);
                    lastX = x;
                    lastY = y;
                }
            } else {
                b.bar(cx - dx * half, cy - dy * half, cx + dx * half, cy + dy * half, 1.2f, 3.5f, dark);
            }
        }
        ring(b, px, top - 4, 5.5f, 1.4f, metal);
        if (charm.rows.length == 0) return;
        int columns = charm.rows[0].length();
        float left = px - columns * size / 2, up = top - 8 + charm.hangRow() * size;
        for (int row = 0; row < charm.rows.length; row++) {
            float y = up - (row + 1) * size;
            for (int col = 0, end; col < columns; col = end) { // a run of one colour and depth is one box
                int color = charm.colorAt(col, row);
                float deep = depth(charm, col, row);
                for (end = col + 1; end < columns && charm.colorAt(end, row) == color && depth(charm, end, row) == deep; end++) ;
                if (color != 0) b.box(left + col * size, y, -deep, left + end * size, y + size, deep, color);
            }
        }
    }

    /** Thinner at the edge of the picture than inside, so the charm looks rounded. */
    private static float depth(PhoneStyle.Charm charm, int col, int row) {
        boolean edge = col == 0 || row == 0 || col == charm.rows[0].length() - 1 || row == charm.rows.length - 1
                || charm.colorAt(col - 1, row) == 0 || charm.colorAt(col + 1, row) == 0
                || charm.colorAt(col, row - 1) == 0 || charm.colorAt(col, row + 1) == 0;
        return edge ? 3.5f : 6;
    }

    private static void ring(Brush b, float cx, float cy, float r, float thick, int color) {
        float lastX = cx + r, lastY = cy;
        for (int i = 1; i <= 14; i++) {
            double a = Math.PI * 2 * i / 14;
            float x = cx + (float) Math.cos(a) * r, y = cy + (float) Math.sin(a) * r;
            b.bar(lastX, lastY, x, y, thick, thick, color);
            lastX = x;
            lastY = y;
        }
    }

    private static void body(Brush b, PhoneModel m, int color, float grow, int button, int widen) {
        float hw = (m.bodyW() + widen) / 2f, hh = m.bodyH() / 2f;
        float[] outer = rounded(-hw, -hh, hw, hh, m.frameR);
        float[] inner = rounded(-hw + BEVEL, -hh + BEVEL, hw - BEVEL, hh - BEVEL, Math.max(1, m.frameR - BEVEL));
        int rim = Draw.mix(color, 0xFFFFFFFF, 0.2f);
        b.band(outer, -HALF + BEVEL, outer, HALF - BEVEL, rim, 0);
        b.band(outer, HALF - BEVEL, inner, HALF, rim, 0.8f);
        b.band(outer, -HALF + BEVEL, inner, -HALF, color, -0.8f);
        b.face(inner, HALF, Phone.GLASS, 1);
        b.face(inner, -HALF, color, -1);
        buttons(b, m, hw + grow, hh, button, grow, widen); // through the case, if there is one
        camera(b, m, color, hw, hh);

        // On the glass, over the picture.
        float top = hh - m.top, front = HALF + 1.2f;
        switch (m.cutout) {
            case ISLAND -> b.face(rounded(-32, top - 23, 32, top - 7, 8), front, 0xFF000000, 1);
            case PUNCH -> b.face(rounded(-6, top - 21, 6, top - 9, 6), front, 0xFF000000, 1);
            case CORNER -> { // on the cover screen only, none inside
                float right = hw - m.side;
                if (widen == 0) b.face(rounded(right - 23, top - 32, right - 11, top - 8, 6), front, 0xFF000000, 1);
            }
            case NONE -> {
            }
        }
        if (m == PhoneModel.RETRO) {
            float ear = hh - m.top / 2f;
            b.face(rounded(-18, ear - 2.5f, 18, ear + 2.5f, 2.5f), front, 0xFF2A2A2E, 1);
            b.face(disc(-30, ear, 3), front, 0xFF1E2A3A, 1);
            float cy = -hh + m.bottom / 2f;
            b.face(rounded(-15, cy - 15, 15, cy + 15, 15), HALF + 0.6f, rim, 1);
            b.face(rounded(-13, cy - 13, 13, cy + 13, 13), front, Phone.GLASS, 1);
        }
    }

    /** The open Duo's other screen, on the half of the back that has no cameras; over the case, if there is one. */
    private static void outerScreen(PoseStack pose, SubmitNodeCollector out, PhoneModel m, Picture p, boolean cased,
                                    int widen, int light) {
        float hw = (m.bodyW() + widen) / 2f, hh = m.bodyH() / 2f, middle = -hw / 2;
        float z = cased ? -HALF - 3.9f : -HALF - 0.4f;
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE), (at, vc) -> {
            Brush b = new Brush(at, vc, light);
            b.face(rounded(-hw + 3, -hh + 3, -3, hh - 3, Math.max(1, m.frameR - 3)), z, Phone.GLASS, -1);
            float pill = middle - m.screenW() / 2f + 17, top = hh - m.top;
            b.face(rounded(pill - 6, top - 32, pill + 6, top - 8, 6), z - 1.2f, 0xFF000000, -1);
            if (!cased) b.face(rounded(-1.5f, -hh, 1.5f, hh, 1), -HALF - 0.4f, 0xFF3A3A3F, -1); // the fold
        });
        // As far off the glass, and the camera off the picture, as on the front; any nearer and they flicker.
        out.submitCustomGeometry(pose, RenderTypes.text(p.texture()),
                (at, vc) -> display(at, vc, m, p, m.screenW(), middle, z - 0.6f, -1));
    }

    /** A screen {@code sw} wide around {@code cx}; {@code flip} is -1 for one that faces back. */
    private static void display(PoseStack.Pose at, VertexConsumer vc, PhoneModel m, Picture p, int sw, float cx, float z,
                                int flip) {
        float x0 = -sw / 2f, y1 = m.bodyH() / 2f - m.top;
        float[] o = rounded(x0, y1 - H, x0 + sw, y1, m.screenR);
        int n = o.length / 4;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            float[][] corners = {{x0 + sw / 2f, y1 - H / 2f}, {o[i * 4], o[i * 4 + 1]}, {o[j * 4], o[j * 4 + 1]}, {o[j * 4], o[j * 4 + 1]}};
            for (float[] c : corners) {
                float u = p.u0() + (c[0] - x0) / sw * (p.u1() - p.u0()), v = p.v0() + (y1 - c[1]) / H * (p.v1() - p.v0());
                vc.addVertex(at, cx + flip * c[0], c[1], z).setColor(-1).setUv(u, v).setLight(LightCoordsUtil.FULL_BRIGHT);
            }
        }
    }

    private static void buttons(Brush b, PhoneModel m, float hw, float hh, int color, float grow, int widen) {
        float h = 2 * hh;
        // volume on the left, power on the right
        boolean split = m == PhoneModel.UPHONE || m == PhoneModel.RETRO || m == PhoneModel.UPHONE18;
        int dark = Draw.mix(color, 0xFF000000, 0.25f);
        if (m == PhoneModel.DUO && widen == 0) b.box(-hw - 4, -hh + 16, -HALF, -hw, hh - 16, HALF, dark); // the hinge
        if (m == PhoneModel.FLIP) {
            b.box(-hw - 2.5f, -11, -HALF, -hw, 11, HALF, dark);
            b.box(hw, -11, -HALF, hw + 2.5f, 11, HALF, dark);
        }
        if (split) {
            b.box(-hw - 3, hh - h * 0.19f, -5, -hw, hh - h * 0.14f, 5, color);
            b.box(-hw - 3, hh - h * 0.31f, -5, -hw, hh - h * 0.23f, 5, color);
            b.box(-hw - 3, hh - h * 0.41f, -5, -hw, hh - h * 0.33f, 5, color);
            b.box(hw, hh - h * 0.38f, -5, hw + 3, hh - h * 0.25f, 5, color);
        } else {
            b.box(hw, hh - h * 0.27f, -5, hw + 3, hh - h * 0.15f, 5, color);
            b.box(hw, hh - h * 0.37f, -5, hw + 3, hh - h * 0.30f, 5, color);
        }
        // charging port
        float low = -hh - grow;
        b.box(-14, low - 0.4f, -4, 14, low, 4, 0xFF111114);
        for (int i = 0; i < 5; i++) { // speaker and microphone holes
            b.box(24 + i * 7, low - 0.4f, -2, 27 + i * 7, low, 2, 0xFF111114);
            b.box(-27 - i * 7, low - 0.4f, -2, -24 - i * 7, low, 2, 0xFF111114);
        }
    }

    /** The back of the phone, seen from behind: its top left corner is at +x here. */
    private static void camera(Brush b, PhoneModel m, int color, float hw, float hh) {
        switch (m) {
            case UPHONE -> { // a rounded square plate with three lenses in a triangle
                b.slab(rounded(hw - 106, hh - 106, hw - 10, hh - 10, 26), -HALF, -HALF - 5, Draw.mix(color, 0xFF000000, 0.08f));
                lens(b, hw - 34, hh - 35, 20, -HALF - 5, color);
                lens(b, hw - 34, hh - 81, 20, -HALF - 5, color);
                lens(b, hw - 79, hh - 58, 20, -HALF - 5, color);
                b.slab(disc(hw - 82, hh - 25, 6), -HALF - 5, -HALF - 6, 0xFFF5EBC0);
            }
            case NOVA -> { // three separate lenses in a column
                lens(b, hw - 36, hh - 36, 19, -HALF, color);
                lens(b, hw - 36, hh - 82, 19, -HALF, color);
                lens(b, hw - 36, hh - 128, 19, -HALF, color);
                b.slab(disc(hw - 72, hh - 36, 6), -HALF, -HALF - 4.5f, 0xFFF5EBC0);
            }
            case SLATE -> { // a camera bar right across the back
                b.slab(rounded(-hw + 1, hh - 108, hw - 1, hh - 52, 16), -HALF, -HALF - 7, Draw.mix(color, 0xFF000000, 0.28f));
                b.slab(rounded(-26, hh - 99, hw - 18, hh - 61, 19), -HALF - 7, -HALF - 8, LENS);
                lens(b, hw - 40, hh - 80, 14, -HALF - 8, color);
                lens(b, hw - 82, hh - 80, 14, -HALF - 8, color);
                b.slab(disc(-50, hh - 80, 6), -HALF - 7, -HALF - 8, 0xFFF5EBC0);
            }
            case RETRO -> {
                lens(b, hw - 36, hh - 36, 18, -HALF, color);
                b.slab(disc(hw - 70, hh - 36, 6), -HALF, -HALF - 4.5f, 0xFFF5EBC0);
            }
            case UPHONE18 -> { // a plateau right across, three lenses at one end
                b.slab(rounded(-hw + 8, hh - 98, hw - 8, hh - 8, 26), -HALF, -HALF - 5, Draw.mix(color, 0xFF000000, 0.12f));
                lens(b, hw - 34, hh - 33, 19, -HALF - 5, color);
                lens(b, hw - 34, hh - 74, 19, -HALF - 5, color);
                lens(b, hw - 74, hh - 53, 19, -HALF - 5, color);
                b.slab(disc(-hw + 30, hh - 30, 6), -HALF - 5, -HALF - 6, 0xFFF5EBC0);
            }
            case DUO -> {
                b.slab(rounded(hw - 164, hh - 80, hw - 14, hh - 16, 32), -HALF, -HALF - 5, Draw.mix(color, 0xFF000000, 0.12f));
                lens(b, hw - 48, hh - 48, 23, -HALF - 5, color);
                lens(b, hw - 104, hh - 48, 23, -HALF - 5, color);
                b.slab(disc(hw - 145, hh - 48, 6), -HALF - 5, -HALF - 6, 0xFFF5EBC0);
            }
            case FLIP -> { // the small screen of the lid, and the seam it folds along
                b.face(rounded(-hw + 14, 12, hw - 14, hh - 14, 16), -HALF - 0.6f, LENS, -1);
                lens(b, hw - 44, hh - 44, 17, -HALF - 0.6f, color);
                lens(b, hw - 44, hh - 86, 17, -HALF - 0.6f, color);
                b.face(rounded(-hw, -1.5f, hw, 1.5f, 1), -HALF - 0.4f, Draw.mix(color, 0xFF000000, 0.35f), -1);
            }
        }
    }

    private static void lens(Brush b, float x, float y, float r, float z, int color) {
        b.slab(disc(x, y, r), z, z - 5, Draw.mix(color, 0xFFFFFFFF, 0.25f));
        b.slab(disc(x, y, r - 4), z - 5, z - 5.6f, LENS);
        b.slab(disc(x, y, r * 0.45f), z - 5.6f, z - 5.8f, 0xFF18233F);
        b.slab(disc(x + r * 0.2f, y + r * 0.2f, r * 0.22f), z - 5.8f, z - 6.2f, GLINT);
    }

    private static float[] disc(float x, float y, float r) {
        return rounded(x - r, y - r, x + r, y + r, r);
    }

    /** The outline of a rounded rectangle, counter-clockwise: x, y and the outward direction of every point. */
    static float[] rounded(float x0, float y0, float x1, float y1, float r) {
        r = Math.min(r, Math.min(x1 - x0, y1 - y0) / 2);
        float[] out = new float[4 * (SEGMENTS + 1) * 4];
        float[][] centres = {{x1 - r, y1 - r}, {x0 + r, y1 - r}, {x0 + r, y0 + r}, {x1 - r, y0 + r}};
        int at = 0;
        for (int c = 0; c < 4; c++) {
            for (int s = 0; s <= SEGMENTS; s++) {
                double a = Math.PI / 2 * (c + (double) s / SEGMENTS);
                float nx = (float) Math.cos(a), ny = (float) Math.sin(a);
                out[at++] = centres[c][0] + nx * r;
                out[at++] = centres[c][1] + ny * r;
                out[at++] = nx;
                out[at++] = ny;
            }
        }
        return out;
    }

    /** Writes lit faces: plain colour, or a pattern laid over the phone as seen from behind (mapW by mapH units). */
    private record Brush(PoseStack.Pose at, VertexConsumer vc, int light, float mapW, float mapH) {
        Brush(PoseStack.Pose at, VertexConsumer vc, int light) {
            this(at, vc, light, 0, 0);
        }

        private void vertex(float x, float y, float z, float nx, float ny, float nz, int color) {
            if (mapW > 0) vertex(x, y, z, nx, ny, nz, color, 0.5f - x / mapW, 0.5f - y / mapH);
            else vertex(x, y, z, nx, ny, nz, color, 0.5f, 0.5f);
        }

        private void vertex(float x, float y, float z, float nx, float ny, float nz, int color, float u, float v) {
            vc.addVertex(at, x, y, z).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(light).setNormal(at, nx, ny, nz);
        }

        /** The wall between two outlines with the same number of points; tilt leans its normals to the front or back. */
        void band(float[] a, float za, float[] b, float zb, int color, float tilt) {
            int n = a.length / 4;
            float flat = (float) Math.sqrt(1 - tilt * tilt);
            for (int i = 0; i < n; i++) {
                int p = i * 4, q = (i + 1) % n * 4;
                vertex(a[p], a[p + 1], za, a[p + 2] * flat, a[p + 3] * flat, tilt, color);
                vertex(a[q], a[q + 1], za, a[q + 2] * flat, a[q + 3] * flat, tilt, color);
                vertex(b[q], b[q + 1], zb, a[q + 2] * flat, a[q + 3] * flat, tilt, color);
                vertex(b[p], b[p + 1], zb, a[p + 2] * flat, a[p + 3] * flat, tilt, color);
            }
        }

        /** The flat inside of an outline, facing +z (nz = 1) or -z. */
        void face(float[] o, float z, int color, float nz) {
            int n = o.length / 4;
            float cx = 0, cy = 0;
            for (int i = 0; i < n; i++) {
                cx += o[i * 4] / n;
                cy += o[i * 4 + 1] / n;
            }
            for (int i = 0; i < n; i++) {
                int p = i * 4, q = (i + 1) % n * 4;
                vertex(cx, cy, z, 0, 0, nz, color);
                vertex(o[p], o[p + 1], z, 0, 0, nz, color);
                vertex(o[q], o[q + 1], z, 0, 0, nz, color);
                vertex(o[q], o[q + 1], z, 0, 0, nz, color);
            }
        }

        /** A straight piece of wire from one point to another, w units to each side and d to the front and back. */
        void bar(float x0, float y0, float x1, float y1, float w, float d, int color) {
            float length = (float) Math.max(0.001, Math.hypot(x1 - x0, y1 - y0));
            float dx = (x1 - x0) / length, dy = (y1 - y0) / length, over = w * 0.6f; // past the ends, to meet the next
            float ax = x0 - dx * over, ay = y0 - dy * over, bx = x1 + dx * over, by = y1 + dy * over;
            float[] o = {ax + dy * w, ay - dx * w, dy, -dx, bx + dy * w, by - dx * w, dy, -dx,
                    bx - dy * w, by + dx * w, -dy, dx, ax - dy * w, ay + dx * w, -dy, dx};
            band(o, -d, o, d, color, 0);
            face(o, d, color, 1);
            face(o, -d, color, -1);
        }

        /** A raised part on the back: its walls from zBase out to zTop, and its top. */
        void slab(float[] o, float zBase, float zTop, int color) {
            band(o, zBase, o, zTop, color, 0);
            face(o, zTop, color, -1);
        }

        void box(float x0, float y0, float z0, float x1, float y1, float z1, int color) {
            float[][] f = {
                    {x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1},
                    {x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1},
                    {x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0},
                    {x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0},
                    {x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, 1, 0},
                    {x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, -1, 0}};
            for (float[] q : f) {
                for (int i = 0; i < 4; i++) {
                    vertex(q[i * 3], q[i * 3 + 1], q[i * 3 + 2], q[12], q[13], q[14], color, 0.5f, 0.5f);
                }
            }
        }
    }
}
