package dev.vlads.uphone.ui;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Personal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

import static dev.vlads.uphone.ui.Phone.COL;
import static dev.vlads.uphone.ui.Phone.H;

/**
 * The phone as a solid object, built from the same measurements as the flat one: rounded body with bevelled
 * edges, glass, buttons, the make's own camera on the back, and the owner's case and charm. Coordinates are phone
 * units centred on the body, x to the right as seen from the front, y up, the screen facing +z.
 */
public final class PhoneMesh {
    public static final float THICK = 24;
    /** How far a case reaches out past the body. */
    static final float CASE = 6;
    private static final float HALF = THICK / 2, BEVEL = 3.5f, BACK = -HALF - 3.5f;
    private static final int SEGMENTS = 6;
    static final Identifier WHITE = UPhone.id("textures/gui/white.png");
    private static final int LENS = 0xFF101218, GLINT = 0xFF3A5890;
    /** How far in the side buttons are, by {@code Fx}'s numbers; set round the drawing of one's own phone. */
    static float[] pressing = new float[3];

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
     * @param leanX how far the charm's depth is slid sideways for each unit of it, so that a solid thing seen off
     *              to one side is not drawn stretched; leanY the same up and down
     * @param chain the charm's points, see {@link Dangle}; null for one hanging still
     */
    public static void submit(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, Picture picture,
                              PhoneStyle style, float side, float leanX, float leanY, float[] chain, int light) {
        submit(pose, out, model, color, picture, style, side, leanX, leanY, chain, light, 0);
    }

    /** @param widen how much wider than the make's own body: the unfolded Duo is one body with both screens */
    static void submit(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, Picture picture,
                       PhoneStyle style, float side, float leanX, float leanY, float[] chain, int light, int widen) {
        submit(pose, out, model, color, picture, style, side, leanX, leanY, chain, light, widen, null);
    }

    /** @param lid the picture on the open Duo's outer screen, for those who see it from behind; else null */
    static void submit(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, Picture picture,
                       PhoneStyle style, float side, float leanX, float leanY, float[] chain, int light, int widen,
                       Picture lid) {
        PhoneStyle.Case cover = style.cover();
        float grow = grow(style);
        int button = cover == PhoneStyle.Case.NONE || cover.seeThrough() ? Draw.mix(color, 0xFF000000, 0.15f)
                : Draw.mix(cover.color, 0xFF000000, 0.12f); // a case has its own button covers
        float[] press = pressing; // the geometry is built later, so it is read now
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE),
                (at, vc) -> body(new Brush(at, vc, light), model, color, grow, button, widen, press));
        if (picture != null) { // none: the screen is off, the dark glass shows
            out.submitCustomGeometry(pose, RenderTypes.text(picture.texture()),
                    (at, vc) -> display(at, vc, model, picture, model.screenW() + widen, 0, HALF + 0.6f, 1));
        }
        if (lid != null) outerScreen(pose, out, model, lid, cover != PhoneStyle.Case.NONE, widen, light);
        if (cover != PhoneStyle.Case.NONE) {
            Identifier art = style.texture();
            // The picture is unfolded over the back and down the sides, so nothing on them is stretched. A case with
            // holes keeps to its solid rim there instead.
            float side2 = cover.cutout ? 0 : 2 * (HALF + 2 - BACK);
            float mapW = model.bodyW() + widen + 2 * CASE + side2, mapH = model.bodyH() + 2 * CASE + side2;
            out.submitCustomGeometry(pose, cover.seeThrough() ? RenderTypes.entityTranslucent(art)
                            : RenderTypes.entityCutout(art),
                    (at, vc) -> cover(new Brush(at, vc, light, mapW, mapH, !cover.cutout), model, widen));
        }
        if (model == PhoneModel.CRAFT && cover == PhoneStyle.Case.NONE) pixelBack(pose, out, model, color, light);
        stickers(pose, out, model, style, widen, light, cover == PhoneStyle.Case.NONE ? -HALF - 0.5f : -HALF - 4, false);
        if (style.charm() != PhoneStyle.Charm.NONE) {
            // From a ring where the owner put it.
            Dangle.Hang hang = Dangle.hang(model, style, true);
            hung(pose, out, style, side, side * ((model.bodyW() + widen) / 2f + grow + 3 - hang.inset()),
                    model.bodyH() / 2f - hang.y(), leanX, leanY,
                    chain != null ? chain : Dangle.rest(hang, model.bodyH(), side), light);
        }
    }

    /** Broken glass as others see it: on the screen, and on the back where no case hides it. */
    static void cracks(PoseStack pose, SubmitNodeCollector out, PhoneModel model, PhoneStyle style, int level, int widen,
                       int light) {
        float w = model.bodyW() + widen - 24, h = model.bodyH() - 24;
        boolean bare = style.cover() == PhoneStyle.Case.NONE;
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE), (at, vc) -> {
            Brush b = new Brush(at, vc, light);
            for (int i = 0; i < Math.min(level, Cracks.LINES.size()); i++) {
                for (float[] l : Cracks.LINES.get(i)) {
                    for (float z : bare ? new float[]{HALF + 1.2f, -HALF - 1.2f} : new float[]{HALF + 1.2f}) {
                        b.bar((l[0] - 0.5f) * w, (0.5f - l[1]) * h, (l[2] - 0.5f) * w, (0.5f - l[3]) * h, 1.6f, 0.2f,
                                0xFFE8F4FF, z);
                    }
                }
            }
        });
    }

    /** The charm, hanging from its ring at (x, y) with its chain through these points. */
    private static void hung(PoseStack pose, SubmitNodeCollector out, PhoneStyle style, float side, float x, float y,
                             float leanX, float leanY, float[] chain, int light) {
        boolean beating = style.beats();
        boolean eyes = style.lit();
        float beat = beating ? Dangle.beat() : 0;
        int lit = style.glows() ? LightCoordsUtil.FULL_BRIGHT : beating ? Dangle.beatLight(light, beat) : light;
        float size = 1 + 0.18f * beat;
        int tint = beating ? Draw.mix(0xFFB8B8B8, 0xFFFFFFFF, beat) : -1;
        pose.pushPose();
        pose.translate(x, y, 0);
        pose.mulPose(new Matrix4f().m20(leanX).m21(leanY));
        float[] points = chain.clone(); // the geometry is built later, and the chain moves on
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE),
                (at, vc) -> chain(new Brush(at, vc, lit), side, points));
        pose.translate(points[2 * Dangle.LINKS], -points[2 * Dangle.LINKS + 1], 0); // here y is up
        pose.rotate(new Quaternionf().rotationZ(Dangle.lean(points)));
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE),
                (at, vc) -> charm(new Brush(at, vc, lit), style.charm(), eyes, size, tint));
        if (style.charm() == PhoneStyle.Charm.CUSTOM) picture(pose, out, style.owner(), lit);
        pose.popPose();
    }

    /**
     * The shut clamshell, as others see it: the lid lies over the lower half, so the phone is half as tall and twice as
     * thick, with the little screen and the lenses outside. It stays low in the hand, where the lower half was.
     */
    static void folded(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, PhoneStyle style, float side,
                       int light) {
        float hw = model.bodyW() / 2f, half = model.bodyH() / 4f, z = THICK;
        boolean cased = style.cover() != PhoneStyle.Case.NONE;
        float outside = cased ? z + 3.5f : z;
        int dark = Draw.mix(color, 0xFF000000, 0.35f);
        pose.pushPose();
        pose.translate(0, -half, 0);
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE), (at, vc) -> {
            Brush b = new Brush(at, vc, light);
            float[] round = rounded(-hw, -half, hw, half, model.frameR);
            b.band(round, -z, round, z, color, 0);
            b.face(round, z, color, 1);
            b.face(round, -z, color, -1);
            float[] seam = rounded(-hw - 0.3f, -half - 0.3f, hw + 0.3f, half + 0.3f, model.frameR + 0.3f);
            b.band(seam, -1.2f, seam, 1.2f, dark, 0); // where the two halves meet
            b.box(-hw * 0.8f, half - 1, -z + 2, hw * 0.8f, half + 4, z - 2, dark); // the hinge
        });
        if (cased) {
            Identifier art = style.texture();
            float mapW = model.bodyW() + 2 * CASE, mapH = model.bodyH() + 2 * CASE;
            out.submitCustomGeometry(pose, style.cover().seeThrough() ? RenderTypes.entityTranslucent(art)
                    : RenderTypes.entityCutout(art), (at, vc) -> {
                Brush b = new Brush(at, vc, light, mapW, mapH, false);
                float[] shell = rounded(-hw - CASE, -half - CASE, hw + CASE, half + CASE, model.frameR + CASE);
                for (int flip : new int[]{1, -1}) { // each half has its own shell
                    b.band(shell, flip * 2, shell, flip * outside, -1, 0);
                    b.face(shell, flip * outside, -1, flip);
                }
            });
        }
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(WHITE), (at, vc) -> {
            Brush b = new Brush(at, vc, light);
            b.face(rounded(-hw + 14, -half + 14, hw - 14, half - 14, 16), -outside - 0.6f, LENS, -1);
            lens(b, hw - 40, half - 40, 17, -outside - 0.6f, color);
            lens(b, hw - 40, half - 82, 17, -outside - 0.6f, color);
        });
        stickers(pose, out, model, style, 0, light, -outside - 1, true); // just off the little screen
        if (style.charm() != PhoneStyle.Charm.NONE) {
            Dangle.Hang hang = Dangle.hang(model, style, true);
            hung(pose, out, style, side, side * (hw + grow(style) + 3 - hang.inset()), (model.bodyH() / 2f - hang.y()) / 2,
                    0, 0, Dangle.rest(hang, model.bodyH() / 2f, side), light);
        }
        pose.popPose();
    }

    /**
     * The stickers, flat on the back or on the case, and again on top of the raised camera block where they reach it;
     * the lenses are cut out of their pictures (see {@link StickerCut}) and stand through.
     */
    private static void stickers(PoseStack pose, SubmitNodeCollector out, PhoneModel model, PhoneStyle style, int widen,
                                 int light, float z, boolean shut) {
        float bw = model.bodyW(), bh = model.bodyH(), hw = (bw + widen) / 2f;
        boolean cased = style.cover() != PhoneStyle.Case.NONE;
        // The Pixel's lens window stands above its bar; a case's raised edge above the other plates.
        float top = model == PhoneModel.SLATE ? -HALF - 8.5f : cased ? -HALF - 6.5f : -HALF - 5.5f;
        for (int sticker : style.stickers()) {
            // Seen from behind, the left of the back is at +x.
            if (shut && Stickers.y(sticker) < 0.5f) continue; // those on the lid have turned away with it
            float cx = hw - Stickers.x(sticker) * bw, cy = bh / 2f - Stickers.y(sticker) * bh + (shut ? bh / 4f : 0);
            float half = bw * Stickers.width(sticker) / 2;
            // Half the top edge as seen from behind, turned; seen from the front both its axes point the other way.
            float cos = (float) Math.cos(Stickers.angle(sticker)) * half, sin = (float) Math.sin(Stickers.angle(sticker)) * half;
            float ax = -cos, ay = -sin, dx = sin, dy = -cos; // right and down along the picture
            for (StickerCut.Layer layer : shut ? new StickerCut.Layer[]{StickerCut.Layer.SHUT}
                    : new StickerCut.Layer[]{StickerCut.Layer.BACK, StickerCut.Layer.CAMERA}) {
                Identifier picture = StickerCut.texture(model, sticker, style.owner(), cased, layer);
                if (picture == null) continue;
                float depth = layer == StickerCut.Layer.CAMERA ? top : z;
                out.submitCustomGeometry(pose, RenderTypes.entityCutout(picture), (at, vc) -> {
                    Brush b = new Brush(at, vc, light);
                    b.vertex(cx - ax - dx, cy - ay - dy, depth, 0, 0, -1, -1, 0, 0);
                    b.vertex(cx + ax - dx, cy + ay - dy, depth, 0, 0, -1, -1, 1, 0);
                    b.vertex(cx + ax + dx, cy + ay + dy, depth, 0, 0, -1, -1, 1, 1);
                    b.vertex(cx - ax + dx, cy - ay + dy, depth, 0, 0, -1, -1, 0, 1);
                });
            }
        }
    }

    /** The Craft's bare back wears its pixels, just off the body and under the camera and any sticker. */
    private static void pixelBack(PoseStack pose, SubmitNodeCollector out, PhoneModel model, int color, int light) {
        float hw = model.bodyW() / 2f - 1, hh = model.bodyH() / 2f - 1, z = -HALF - 0.15f;
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(model.pixels(color)), (at, vc) -> {
            Brush b = new Brush(at, vc, light);
            b.vertex(hw, hh, z, 0, 0, -1, -1, 0, 0);
            b.vertex(-hw, hh, z, 0, 0, -1, -1, 1, 0);
            b.vertex(-hw, -hh, z, 0, 0, -1, -1, 1, 1);
            b.vertex(hw, -hh, z, 0, 0, -1, -1, 0, 1);
        });
    }

    /** Where a picture charm's plate is, under the point the chain ends at; half its width and half its thickness. */
    private static final float PLATE = 34, PLATE_DEEP = 3;

    /** The picture of a custom charm, on both faces of its plate. */
    private static void picture(PoseStack pose, SubmitNodeCollector out, String owner, int light) {
        var picture = Personal.CHARM.picture(owner);
        if (picture == null) return;
        float x = 0, y = -5 - PLATE, r = PLATE - 4; // the plate of charm(), from where it hangs
        out.submitCustomGeometry(pose, RenderTypes.entityCutout(picture.tex()), (at, vc) -> {
            Brush b = new Brush(at, vc, light);
            for (int flip : new int[]{1, -1}) {
                float z = flip * (PLATE_DEEP + 0.4f);
                b.vertex(x - flip * r, y + r, z, 0, 0, flip, -1, 0, 0);
                b.vertex(x + flip * r, y + r, z, 0, 0, flip, -1, 1, 0);
                b.vertex(x + flip * r, y - r, z, 0, 0, flip, -1, 1, 1);
                b.vertex(x - flip * r, y - r, z, 0, 0, flip, -1, 0, 1);
            }
        });
    }

    static float grow(PhoneStyle style) {
        return style.cover() == PhoneStyle.Case.NONE ? 0 : CASE;
    }

    /** The shell round the sides and back with rounded edges, its lip just over the edge of the glass. */
    private static void cover(Brush b, PhoneModel m, int widen) {
        float hw = (m.bodyW() + widen) / 2f, hh = m.bodyH() / 2f, back = BACK, front = HALF + 2;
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

    /** A split ring on a loop and a chain of links along the points to where the charm hangs. */
    private static void chain(Brush b, float side, float[] points) {
        int metal = 0xFFB4B8C4, dark = 0xFF70747F;
        b.box(-4, -4, -3.5f, 4, 4, 3.5f, dark);
        ring(b, side * 6, -3, 8, 1.6f, metal);
        float length = 0;
        for (int i = 0; i < Dangle.LINKS; i++) {
            length += (float) Math.hypot(points[2 * i + 2] - points[2 * i], points[2 * i + 3] - points[2 * i + 1]);
        }
        // Links in turn open, facing the front, and edge on.
        int links = Math.max(2, Math.round(length / 10));
        float step = length / links;
        for (int i = 0; i < links; i++) {
            float[] l = along(points, step * (i + 0.5f));
            float cx = l[0], cy = -l[1], dx = l[2], dy = -l[3], half = step * 0.7f;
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
    }

    /** The point and direction that far along the chain: x, y, dx, dy, as the points have them. */
    static float[] along(float[] points, float distance) {
        for (int i = 0; ; i++) {
            float x = points[2 * i], y = points[2 * i + 1], dx = points[2 * i + 2] - x, dy = points[2 * i + 3] - y;
            float length = (float) Math.max(0.001, Math.hypot(dx, dy));
            if (distance <= length || i == Dangle.LINKS - 1) {
                float t = distance / length;
                return new float[]{x + dx * t, y + dy * t, dx / length, dy / length};
            }
            distance -= length;
        }
    }

    /** A jump ring and the charm itself, hanging straight down from (0, 0). */
    private static void charm(Brush b, PhoneStyle.Charm charm, boolean eyes, float size, int tint) {
        ring(b, 0, -1, 5.5f, 1.4f, 0xFFB4B8C4);
        if (charm == PhoneStyle.Charm.CUSTOM) { // a clear plate; its picture is drawn over it
            float y = -5 - PLATE;
            float[] plate = rounded(-PLATE, y - PLATE, PLATE, y + PLATE, 12);
            b.band(plate, -PLATE_DEEP, plate, PLATE_DEEP, 0xFFDDE6F4, 0);
            b.face(plate, PLATE_DEEP, 0xFFEFF4FF, 1);
            b.face(plate, -PLATE_DEEP, 0xFFEFF4FF, -1);
            return;
        }
        ByteBuffer data = load("charms/" + charm.file(eyes));
        float scale = 0.0115f * size;
        mesh(b.vc, b.at, b.light, OverlayTexture.NO_OVERLAY, data, 0, -5, scale, scale, scale, tint);
    }

    /** Models' triangles, read when first needed; tools/make_charms.py writes them. */
    private static final Map<String, ByteBuffer> MESHES = new HashMap<>();

    static ByteBuffer load(String name) {
        return MESHES.computeIfAbsent(name, key -> {
            var resource = Minecraft.getInstance().getResourceManager().getResource(UPhone.id(key + ".bin"));
            if (resource.isPresent()) {
                try (InputStream in = resource.get().open()) {
                    return ByteBuffer.wrap(in.readAllBytes());
                } catch (IOException e) {
                    UPhone.LOG.warn("Could not read the model {}", key, e);
                }
            }
            return ByteBuffer.wrap(new byte[4]); // no triangles
        });
    }

    /**
     * A model with its origin at (x, y, 0). After the number of corners each has twelve bytes: its place in
     * hundredths of a unit (three shorts), its normal and its colour (three bytes each); three corners to a triangle.
     * A unit of the model is 100 times sx, sy, sz here; a negative one turns it over.
     */
    static void mesh(VertexConsumer vc, PoseStack.Pose at, int light, int overlay, ByteBuffer data, float x, float y,
                     float sx, float sy, float sz) {
        mesh(vc, at, light, overlay, data, x, y, sx, sy, sz, -1);
    }

    /** The same with every colour multiplied by {@code tint}. */
    private static void mesh(VertexConsumer vc, PoseStack.Pose at, int light, int overlay, ByteBuffer data, float x, float y,
                             float sx, float sy, float sz, int tint) {
        int corners = data.getInt(0);
        float nx = Math.signum(sx), ny = Math.signum(sy), nz = Math.signum(sz);
        for (int first = 0; first < corners; first += 3) {
            for (int k = 0; k < 4; k++) { // a triangle goes in as a quad with its last corner twice
                int i = 4 + (first + Math.min(k, 2)) * 12;
                int color = 0xFF000000 | (data.get(i + 9) & 255) << 16 | (data.get(i + 10) & 255) << 8
                        | data.get(i + 11) & 255;
                vc.addVertex(at, x + data.getShort(i) * sx, y + data.getShort(i + 2) * sy, data.getShort(i + 4) * sz)
                        .setColor(tint == -1 ? color : ARGB.multiply(color, tint)).setUv(0.5f, 0.5f).setOverlay(overlay).setLight(light)
                        .setNormal(at, nx * data.get(i + 6) / 127f, ny * data.get(i + 7) / 127f, nz * data.get(i + 8) / 127f);
            }
        }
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

    private static void body(Brush b, PhoneModel m, int color, float grow, int button, int widen, float[] press) {
        float hw = (m.bodyW() + widen) / 2f, hh = m.bodyH() / 2f;
        float[] outer = rounded(-hw, -hh, hw, hh, m.frameR);
        float[] inner = rounded(-hw + BEVEL, -hh + BEVEL, hw - BEVEL, hh - BEVEL, Math.max(1, m.frameR - BEVEL));
        int rim = Draw.mix(color, 0xFFFFFFFF, 0.2f);
        b.band(outer, -HALF + BEVEL, outer, HALF - BEVEL, rim, 0);
        b.band(outer, HALF - BEVEL, inner, HALF, rim, 0.8f);
        b.band(outer, -HALF + BEVEL, inner, -HALF, color, -0.8f);
        b.face(inner, HALF, Phone.GLASS, 1);
        b.face(inner, -HALF, color, -1);
        buttons(b, m, hw + grow, hh, button, grow, widen, press); // through the case, if there is one
        camera(b, m, color, hw, hh);

        // On the glass, over the picture.
        float top = hh - m.top, front = HALF + 1.2f;
        switch (m.cutout) {
            case ISLAND -> b.face(rounded(-32, top - 25, 32, top - 9, 8), front, 0xFF000000, 1);
            case PUNCH -> b.face(rounded(-6, top - 23, 6, top - 11, 6), front, 0xFF000000, 1);
            case CORNER -> { // on the cover screen only, none inside
                float right = hw - m.side;
                if (widen == 0) b.face(rounded(right - 23, top - 32, right - 11, top - 8, 6), front, 0xFF000000, 1);
            }
            case NONE -> {
            }
        }
        if (m == PhoneModel.CRAFT) {
            b.face(rounded(-16, hh - 9.5f, 16, hh - 6.5f, 0), front, 0xFF2A2A2E, 1);
            b.face(rounded(22, hh - 10.5f, 27, hh - 5.5f, 0), front, 0xFF1E2A3A, 1);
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

    private static void buttons(Brush b, PhoneModel m, float hw, float hh, int color, float grow, int widen, float[] press) {
        float h = 2 * hh;
        // volume on the left, power on the right
        boolean split = m == PhoneModel.UPHONE || m == PhoneModel.RETRO || m == PhoneModel.UPHONE18;
        int dark = Draw.mix(color, 0xFF000000, 0.25f);
        if (m == PhoneModel.DUO && widen == 0) b.box(-hw - 4, -hh + 16, -HALF, -hw, hh - 16, HALF, dark); // the hinge
        if (m == PhoneModel.FLIP) {
            b.box(-hw - 2.5f, -11, -HALF, -hw, 11, HALF, dark);
            b.box(hw, -11, -HALF, hw + 2.5f, 11, HALF, dark);
        }
        float power = 3 - 2.4f * press[Fx.POWER], up = 3 - 2.4f * press[Fx.VOLUME_UP], down = 3 - 2.4f * press[Fx.VOLUME_DOWN];
        if (split) {
            b.box(-hw - 3, hh - h * 0.19f, -5, -hw, hh - h * 0.14f, 5, color);
            b.box(-hw - up, hh - h * 0.31f, -5, -hw, hh - h * 0.23f, 5, color);
            b.box(-hw - down, hh - h * 0.41f, -5, -hw, hh - h * 0.33f, 5, color);
            b.box(hw, hh - h * 0.38f, -5, hw + power, hh - h * 0.25f, 5, color);
        } else { // one long volume button, whose ends are up and down, and the power button under it
            b.box(hw, hh - h * 0.21f, -5, hw + up, hh - h * 0.15f, 5, color);
            b.box(hw, hh - h * 0.27f, -5, hw + down, hh - h * 0.21f, 5, color);
            b.box(hw, hh - h * 0.37f, -5, hw + power, hh - h * 0.30f, 5, color);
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
            case CRAFT -> { // a square block of a camera
                b.slab(rounded(hw - 108, hh - 108, hw - 12, hh - 12, 4), -HALF, -HALF - 5, Draw.mix(color, 0xFF000000, 0.3f));
                blockLens(b, hw - 36, hh - 36, -HALF - 5, color);
                blockLens(b, hw - 36, hh - 84, -HALF - 5, color);
                b.slab(rounded(hw - 86, hh - 42, hw - 74, hh - 30, 0), -HALF - 5, -HALF - 6, 0xFFF5EBC0);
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

    private static void blockLens(Brush b, float x, float y, float z, int color) {
        b.slab(rounded(x - 16, y - 16, x + 16, y + 16, 4), z, z - 5, Draw.mix(color, 0xFFFFFFFF, 0.25f));
        b.slab(rounded(x - 12, y - 12, x + 12, y + 12, 0), z - 5, z - 5.6f, LENS);
        b.slab(rounded(x - 8, y - 8, x + 8, y + 8, 0), z - 5.6f, z - 5.8f, 0xFF18233F);
        b.slab(rounded(x + 4, y + 4, x + 8, y + 8, 0), z - 5.8f, z - 6.2f, GLINT);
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
    private record Brush(PoseStack.Pose at, VertexConsumer vc, int light, float mapW, float mapH, boolean unfold) {
        Brush(PoseStack.Pose at, VertexConsumer vc, int light) {
            this(at, vc, light, 0, 0, false);
        }

        private void vertex(float x, float y, float z, float nx, float ny, float nz, int color) {
            if (mapW <= 0) {
                vertex(x, y, z, nx, ny, nz, color, 0.5f, 0.5f);
                return;
            }
            float ux = x, uy = y;
            float across = (float) Math.hypot(nx, ny);
            if (unfold && across > 0.01f) { // a side: its height above the back counts as distance outwards
                ux += nx / across * (z - BACK);
                uy += ny / across * (z - BACK);
            }
            vertex(x, y, z, nx, ny, nz, color, 0.5f - ux / mapW, 0.5f - uy / mapH);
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

        /** A bar as above, but lying at depth z. */
        void bar(float x0, float y0, float x1, float y1, float w, float d, int color, float z) {
            float length = (float) Math.max(0.001, Math.hypot(x1 - x0, y1 - y0));
            float nx = -(y1 - y0) / length * w, ny = (x1 - x0) / length * w;
            float[] o = {x0 - nx, y0 - ny, 0, 0, x1 - nx, y1 - ny, 0, 0, x1 + nx, y1 + ny, 0, 0, x0 + nx, y0 + ny, 0, 0};
            face(o, z, color, Math.signum(z));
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
