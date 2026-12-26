package dev.vlads.uphone.video;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.ui.Selfie;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Masks for the story camera. A mask is a few flat pictures hung around a player's head. The game knows where every
 * head is and where it looks, so the pictures are put straight onto the grabbed image with the same projection the
 * world was drawn with: {@link #snapshot} on the game's thread, {@link #paint} on any thread.
 */
public final class Masks {
    public static final List<String> IDS = List.of("", "cat", "dog", "crown", "glasses", "mustache", "clown", "hearts", "creeper",
            "bunny", "fox", "panda", "pig", "devil", "halo", "tophat", "santa", "flowers", "love", "headphones", "stars");
    private static final float FAR = 32;
    /** The projection the world was last drawn with, the view's bobbing included. */
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static final Map<String, Art> ART = new HashMap<>();

    private record Art(int w, int h, int[] argb) {
    }

    /**
     * A picture on a flat piece in head space, measured in skin pixels: x to the right of one looking at the face, y up
     * from the neck, z out of the face. {@code at} is its top left corner, {@code u} and {@code v} run along its top
     * and its left side. A one-sided piece is not seen from behind.
     */
    private record Part(String art, Vector3f at, Vector3f u, Vector3f v, boolean oneSided) {
    }

    /** A piece as it lands on the picture: its corner and two sides as x, y and w of the clip space. */
    public record Sticker(Art art, float[] at, float[] u, float[] v) {
    }

    private static final Map<String, List<Part>> PARTS = new HashMap<>();

    static {
        PARTS.put("cat", List.of(upright("cat_ears", -5, 5, 7, 12, 1), face("cat_face", -4, 4, -0.2f, 4.3f, 4.55f)));
        PARTS.put("dog", List.of(upright("dog_ears", -6.5f, 6.5f, 2.5f, 9.5f, 1), face("dog_face", -3, 3, -1.6f, 3.4f, 4.6f)));
        float c = 4.3f, top = 10.7f, down = -3.5f;
        PARTS.put("crown", List.of(
                part("crown", -c, top, c, 2 * c, 0, 0, down, false), part("crown", c, top, c, 0, 0, -2 * c, down, false),
                part("crown", c, top, -c, -2 * c, 0, 0, down, false), part("crown", -c, top, -c, 0, 0, 2 * c, down, false)));
        PARTS.put("glasses", List.of(face("glasses", -4.6f, 4.6f, 2.1f, 5f, 4.6f),
                part("temple", 4.55f, 4.75f, 4.5f, 0, 0, -4.5f, -0.6f, true),
                part("temple", -4.55f, 4.75f, 0, 0, 0, 4.5f, -0.6f, true)));
        PARTS.put("mustache", List.of(face("mustache", -3, 3, 0.7f, 2.7f, 4.55f)));
        PARTS.put("clown", List.of(face("clown", -4, 4, 1, 4, 4.65f)));
        float s = 4.4f, high = 8.6f, all = -8.8f;
        PARTS.put("creeper", List.of(
                part("creeper_front", -s, high, s, 2 * s, 0, 0, all, true), part("creeper_side", s, high, s, 0, 0, -2 * s, all, true),
                part("creeper_back", s, high, -s, -2 * s, 0, 0, all, true), part("creeper_side", -s, high, -s, 0, 0, 2 * s, all, true),
                new Part("creeper_top", new Vector3f(-s, high, -s), new Vector3f(2 * s, 0, 0), new Vector3f(0, 0, 2 * s), true)));
        PARTS.put("bunny", List.of(upright("bunny_ears", -4.5f, 4.5f, 7, 17, 0.5f), face("bunny_face", -3.5f, 3.5f, -0.4f, 3.6f, 4.55f)));
        PARTS.put("fox", List.of(upright("fox_ears", -5.5f, 5.5f, 7, 12.5f, 1), face("fox_face", -4, 4, -0.2f, 4.3f, 4.55f)));
        PARTS.put("panda", List.of(upright("panda_ears", -6, 6, 6.5f, 11.5f, 0), face("panda_face", -4, 4, 0, 6, 4.55f)));
        PARTS.put("pig", List.of(upright("pig_ears", -5.5f, 5.5f, 6.5f, 10.5f, 2), face("pig_snout", -2, 2, 0.6f, 3.2f, 4.65f)));
        PARTS.put("devil", List.of(upright("devil_horns", -5, 5, 7, 11.5f, 3)));
        PARTS.put("halo", List.of(flat("halo", 5.5f, 11)));
        List<Part> hat = new ArrayList<>(sides("hat_side", 3.2f, 13.4f, -5.2f));
        hat.add(flat("hat_brim", 6, 8.3f));
        hat.add(flat("hat_top", 3.2f, 13.4f));
        PARTS.put("tophat", hat);
        PARTS.put("santa", sides("santa_hat", 4.4f, 15, -8.2f));
        PARTS.put("flowers", sides("flowers", 4.5f, 9.8f, -2.8f));
        PARTS.put("love", List.of(face("love_glasses", -4.8f, 4.8f, 1.6f, 5.6f, 4.6f),
                part("love_temple", 4.55f, 4.75f, 4.5f, 0, 0, -4.5f, -0.6f, true),
                part("love_temple", -4.55f, 4.75f, 0, 0, 0, 4.5f, -0.6f, true)));
        PARTS.put("headphones", List.of(upright("phones_band", -5.4f, 5.4f, 4, 10.4f, 0),
                part("phones_cup", 4.9f, 6, 2.2f, 0, 0, -4.4f, -4.4f, true),
                part("phones_cup", -4.9f, 6, -2.2f, 0, 0, 4.4f, -4.4f, true)));
    }

    private Masks() {
    }

    private static Part part(String art, float x, float y, float z, float ux, float uy, float uz, float down, boolean oneSided) {
        return new Part(art, new Vector3f(x, y, z), new Vector3f(ux, uy, uz), new Vector3f(0, down, 0), oneSided);
    }

    /** Lies level around or over the head, seen from above and below. */
    private static Part flat(String art, float half, float y) {
        return new Part(art, new Vector3f(-half, y, -half), new Vector3f(2 * half, 0, 0), new Vector3f(0, 0, 2 * half), false);
    }

    /** The same picture on the four sides of a box about the head, from {@code top} down. */
    private static List<Part> sides(String art, float s, float top, float down) {
        return List.of(part(art, -s, top, s, 2 * s, 0, 0, down, true), part(art, s, top, s, 0, 0, -2 * s, down, true),
                part(art, s, top, -s, -2 * s, 0, 0, down, true), part(art, -s, top, -s, 0, 0, 2 * s, down, true));
    }

    /** Flat on the face: hidden when the head is seen from behind. */
    private static Part face(String art, float x0, float x1, float y0, float y1, float z) {
        return part(art, x0, y1, z, x1 - x0, 0, 0, y0 - y1, true);
    }

    /** Stands up and is seen from both sides. */
    private static Part upright(String art, float x0, float x1, float y0, float y1, float z) {
        return part(art, x0, y1, z, x1 - x0, 0, 0, y0 - y1, false);
    }

    /**
     * Where a point of the world is on the screen as the world was last drawn, in GUI units; null behind the camera.
     * Game thread.
     */
    public static float[] toGui(Vec3 world, float guiW, float guiH) {
        CameraRenderState camera = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState;
        Vector4f v = new Vector4f((float) (world.x - camera.pos.x), (float) (world.y - camera.pos.y), (float) (world.z - camera.pos.z), 1);
        new Matrix4f(PROJECTION).mul(camera.viewRotationMatrix).transform(v);
        if (v.w <= 0.001f) return null;
        return new float[]{(v.x / v.w * 0.5f + 0.5f) * guiW, (0.5f - v.y / v.w * 0.5f) * guiH};
    }

    public static void projection(Matrix4f m) {
        PROJECTION.set(m);
    }

    /** Game thread, right after the world is drawn: where the mask lands on every head in view, far ones first. */
    public static List<Sticker> snapshot(String mask, CameraRenderState camera) {
        Minecraft mc = Minecraft.getInstance();
        List<Sticker> out = new ArrayList<>();
        if (mask.isEmpty() || mc.level == null) return out;
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Matrix4f m = new Matrix4f(PROJECTION).mul(camera.viewRotationMatrix);
        Vec3 eye = camera.pos;
        record Head(AbstractClientPlayer player, Vec3 neck, double far) {
        }
        List<Head> heads = new ArrayList<>();
        for (AbstractClientPlayer p : mc.level.players()) {
            // Oneself is in the picture only when the camera looks back.
            if (p == mc.player && !Selfie.local() && mc.options.getCameraType().isFirstPerson()) continue;
            // An invisible player must not be given away; a lying one has the head somewhere else.
            if (p.isInvisible() || p.isSpectator() || p.isSleeping() || p.isFallFlying() || p.isVisuallySwimming()) continue;
            Vec3 neck = p.getPosition(pt).add(0, (p.isCrouching() ? 1.043 : 1.406) * p.getScale(), 0);
            double far = neck.distanceTo(eye);
            if (far > FAR) continue;
            Vec3 middle = neck.add(0, 0.23 * p.getScale(), 0);
            if (mc.level.clip(new ClipContext(eye, middle, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player))
                    .getType() != HitResult.Type.MISS) continue;
            heads.add(new Head(p, neck, far));
        }
        heads.sort(Comparator.comparingDouble(Head::far).reversed());
        for (Head h : heads) {
            float px = 0.9375f / 16 * h.player.getScale(); // one skin pixel in blocks
            Vector3f neck = new Vector3f((float) (h.neck.x - eye.x), (float) (h.neck.y - eye.y), (float) (h.neck.z - eye.z));
            if (mask.equals("hearts") || mask.equals("stars")) {
                orbit(out, mask.equals("hearts") ? "heart" : "star", m, camera, neck, px);
                continue;
            }
            float yaw = Mth.rotLerp(pt, h.player.yHeadRotO, h.player.yHeadRot) * Mth.DEG_TO_RAD;
            float pitch = h.player.getXRot(pt) * Mth.DEG_TO_RAD;
            float sy = Mth.sin(yaw), cy = Mth.cos(yaw), sp = Mth.sin(pitch), cp = Mth.cos(pitch);
            // Head space's three axes in the world.
            Vector3f x = new Vector3f(cy, 0, sy), y = new Vector3f(-sy * sp, cp, cy * sp), z = new Vector3f(-sy * cp, -sp, cy * cp);
            record Placed(float far, Sticker sticker) {
            }
            List<Placed> placed = new ArrayList<>();
            for (Part part : PARTS.get(mask)) {
                Vector3f at = turn(part.at, x, y, z).mul(px).add(neck);
                Vector3f u = turn(part.u, x, y, z).mul(px), v = turn(part.v, x, y, z).mul(px);
                if (part.oneSided && new Vector3f(v).cross(u).dot(at) >= 0) continue; // its back is to the camera
                Sticker s = sticker(m, art(part.art), at, u, v);
                if (s != null) placed.add(new Placed(new Vector3f(u).add(v).mul(0.5f).add(at).lengthSquared(), s));
            }
            placed.sort(Comparator.comparingDouble(Placed::far).reversed());
            placed.forEach(p -> out.add(p.sticker));
        }
        return out;
    }

    /** Five hearts or stars going round above the head, each turned to the camera. */
    private static void orbit(List<Sticker> out, String art, Matrix4f m, CameraRenderState camera, Vector3f neck, float px) {
        Matrix4f view = camera.viewRotationMatrix;
        Vector3f right = new Vector3f(view.m00(), view.m10(), view.m20()), up = new Vector3f(view.m01(), view.m11(), view.m21());
        double t = System.currentTimeMillis() / 900.0;
        for (int i = 0; i < 5; i++) {
            double a = t + i * Math.PI * 2 / 5;
            float size = 2.6f * px;
            Vector3f at = new Vector3f((float) Math.cos(a) * 6.5f, 10 + (float) Math.sin(a * 2) * 0.8f, (float) Math.sin(a) * 6.5f)
                    .mul(px).add(neck)
                    .add(new Vector3f(right).mul(-size / 2)).add(new Vector3f(up).mul(size / 2));
            Sticker s = sticker(m, art(art), at, new Vector3f(right).mul(size), new Vector3f(up).mul(-size));
            if (s != null) out.add(s);
        }
    }

    private static Vector3f turn(Vector3f h, Vector3f x, Vector3f y, Vector3f z) {
        return new Vector3f(x).mul(h.x).add(new Vector3f(y).mul(h.y)).add(new Vector3f(z).mul(h.z));
    }

    /** Null when any corner is behind the camera. */
    private static Sticker sticker(Matrix4f m, Art art, Vector3f at, Vector3f u, Vector3f v) {
        Vector4f o = m.transform(new Vector4f(at, 1)), a = m.transform(new Vector4f(u, 0)), b = m.transform(new Vector4f(v, 0));
        if (o.w < 0.05f || o.w + a.w < 0.05f || o.w + b.w < 0.05f || o.w + a.w + b.w < 0.05f) return null;
        return new Sticker(art, new float[]{o.x, o.y, o.w}, new float[]{a.x, a.y, a.w}, new float[]{b.x, b.y, b.w});
    }

    private static Art art(String name) {
        return ART.computeIfAbsent(name, n -> {
            try (InputStream in = Minecraft.getInstance().getResourceManager()
                    .getResourceOrThrow(UPhone.id("textures/mask/" + n + ".png")).open();
                 NativeImage img = NativeImage.read(in)) {
                return new Art(img.getWidth(), img.getHeight(), img.getPixels());
            } catch (IOException e) {
                UPhone.LOG.warn("Could not read the mask {}", n, e);
                return new Art(1, 1, new int[1]);
            }
        });
    }

    /** Draws the stickers onto a picture of the screen, whatever its size. */
    public static void paint(NativeImage img, List<Sticker> stickers) {
        for (Sticker s : stickers) paint(img, s);
    }

    private static void paint(NativeImage img, Sticker s) {
        int width = img.getWidth(), height = img.getHeight();
        // The columns of the map from (u, v, 1) to (x * w, y * w, w) of the picture.
        double[][] c = new double[3][];
        float[][] from = {s.u, s.v, s.at};
        for (int i = 0; i < 3; i++) {
            float[] p = from[i];
            c[i] = new double[]{(p[0] + p[2]) * width / 2.0, (p[2] - p[1]) * height / 2.0, p[2]};
        }
        double[][] inv = {cross(c[1], c[2]), cross(c[2], c[0]), cross(c[0], c[1])};
        double det = c[0][0] * inv[0][0] + c[0][1] * inv[0][1] + c[0][2] * inv[0][2];
        if (Math.abs(det) < 1e-9) return;
        for (double[] row : inv) for (int i = 0; i < 3; i++) row[i] /= det;
        double x0 = width, y0 = height, x1 = 0, y1 = 0;
        for (int corner = 0; corner < 4; corner++) {
            double u = corner & 1, v = corner >> 1;
            double w = c[0][2] * u + c[1][2] * v + c[2][2];
            double x = (c[0][0] * u + c[1][0] * v + c[2][0]) / w, y = (c[0][1] * u + c[1][1] * v + c[2][1]) / w;
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            x1 = Math.max(x1, x);
            y1 = Math.max(y1, y);
        }
        int left = (int) Math.max(0, Math.floor(x0)), right = (int) Math.min(width, Math.ceil(x1));
        int top = (int) Math.max(0, Math.floor(y0)), bottom = (int) Math.min(height, Math.ceil(y1));
        float[] sum = new float[4];
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++) {
                sum[0] = sum[1] = sum[2] = sum[3] = 0;
                // Four points of the pixel, so edges come out smooth.
                for (int k = 0; k < 4; k++) {
                    double px = x + 0.25 + 0.5 * (k & 1), py = y + 0.25 + 0.5 * (k >> 1);
                    double w = inv[2][0] * px + inv[2][1] * py + inv[2][2];
                    if (w <= 0) continue;
                    double u = (inv[0][0] * px + inv[0][1] * py + inv[0][2]) / w, v = (inv[1][0] * px + inv[1][1] * py + inv[1][2]) / w;
                    if (u >= 0 && u < 1 && v >= 0 && v < 1) sample(s.art, (float) u, (float) v, sum);
                }
                float a = sum[3] / 4;
                if (a <= 0.002f) continue;
                int under = img.getPixel(x, y);
                int r = Math.min(255, Math.round(sum[0] / 4 + (under >> 16 & 255) * (1 - a)));
                int g = Math.min(255, Math.round(sum[1] / 4 + (under >> 8 & 255) * (1 - a)));
                int b = Math.min(255, Math.round(sum[2] / 4 + (under & 255) * (1 - a)));
                img.setPixel(x, y, 0xFF000000 | r << 16 | g << 8 | b);
            }
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    /** Adds the art's colour at (u, v), weighted between its four nearest pixels and already times its alpha. */
    private static void sample(Art art, float u, float v, float[] sum) {
        float fx = u * art.w - 0.5f, fy = v * art.h - 0.5f;
        int x = (int) Math.floor(fx), y = (int) Math.floor(fy);
        float tx = fx - x, ty = fy - y;
        for (int k = 0; k < 4; k++) {
            int i = Math.max(0, Math.min(art.w - 1, x + (k & 1))), j = Math.max(0, Math.min(art.h - 1, y + (k >> 1)));
            float weight = ((k & 1) == 1 ? tx : 1 - tx) * ((k >> 1) == 1 ? ty : 1 - ty);
            int c = art.argb[j * art.w + i];
            float a = (c >>> 24) / 255f * weight;
            sum[0] += (c >> 16 & 255) * a;
            sum[1] += (c >> 8 & 255) * a;
            sum[2] += (c & 255) * a;
            sum[3] += a;
        }
    }
}
