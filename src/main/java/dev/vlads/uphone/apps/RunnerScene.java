package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.NativeImage;
import dev.vlads.uphone.UPhone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * The picture of the run: a small 3D renderer of its own, drawn into a texture of the phone's screen. The game's blocks,
 * items and the player's skin are its pictures, with the far landscapes and trees ray traced ahead of time in Blender
 * ({@code tools/blender/runner_art.py}). The camera looks straight ahead from behind and above the runner, x to the
 * right, y up, z away.
 * <p>
 * With shaders on, the picture is drawn plain first, each pixel noting its face, relief, roughness and material, and
 * {@link RunnerLight} lights it afterwards; the water gets a second drawing of the world, mirrored.
 */
final class RunnerScene {
    /** A picture as numbers, with the relief and roughness of each texel once they have been asked for. */
    private static final class Tex {
        final int w, h;
        final int[] px;
        short[] bump;
        byte[] rough;
        /** What faces of this picture are made of; 0 for whatever is being drawn. */
        byte kind;
        float gloss = 0.78f;

        Tex(int w, int h, int[] px) {
            this.w = w;
            this.h = h;
            this.px = px;
        }

        /** The normal and roughness maps: bright texels stand higher, and dark hollows are rougher. */
        void relief() {
            if (bump != null) return;
            bump = new short[px.length];
            rough = new byte[px.length];
            float[] high = new float[px.length];
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                high[i] = ((c >> 16 & 255) * 0.3f + (c >> 8 & 255) * 0.59f + (c & 255) * 0.11f) / 255f;
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    float du = high[y * w + (x + w - 1) % w] - high[y * w + (x + 1) % w];
                    float dv = high[(y + h - 1) % h * w + x] - high[(y + 1) % h * w + x];
                    int u = Math.max(-127, Math.min(127, (int) (du * 130))), v = Math.max(-127, Math.min(127, (int) (dv * 130)));
                    bump[i] = (short) (u << 8 | v & 255);
                    rough[i] = (byte) (255 * Math.max(0.08f, Math.min(1, gloss + (0.5f - high[i]) * 0.5f)));
                }
            }
        }
    }

    /** Per stretch: the sky above and at the horizon, the light of the sun and of the sky, the far landscape. */
    private record Land(int top, int low, float[] sun, float[] sky, String back) {
    }

    private static final int VILLAGE = 0, STATION = 1, MINE = 2, DESERT = 3, SNOW = 4;
    private static final Land[] LANDS = {
            new Land(0xFF4E97F5, 0xFFC4E6FF, new float[]{0.56f, 0.48f, 0.34f}, new float[]{0.66f, 0.72f, 0.84f}, "village"),
            new Land(0xFF43347E, 0xFFFF9E70, new float[]{0.70f, 0.40f, 0.22f}, new float[]{0.56f, 0.52f, 0.76f}, "station"),
            new Land(0xFF0C0A10, 0xFF2A2028, new float[]{0.34f, 0.28f, 0.22f}, new float[]{0.62f, 0.58f, 0.70f}, "mine"),
            new Land(0xFF4FA6E8, 0xFFFFE2B0, new float[]{0.52f, 0.42f, 0.26f}, new float[]{0.66f, 0.65f, 0.70f}, "desert"),
            new Land(0xFF6E9FD8, 0xFFD9ECFF, new float[]{0.34f, 0.30f, 0.24f}, new float[]{0.66f, 0.73f, 0.86f}, "snow"),
    };
    private static final float SUN_X = RunnerLight.SUN_X, SUN_Y = RunnerLight.SUN_Y, SUN_Z = RunnerLight.SUN_Z;
    private static final Identifier ID = UPhone.id("runner_scene");
    private static final float NEAR = 0.3f, LANE = 1.5f;
    private final Map<String, Tex> loaded = new HashMap<>();
    private DynamicTexture texture;
    private int w, h;
    private int[] pixels;
    private float[] depth, vignette;
    private final RunnerLight light = new RunnerLight();
    private float camX, camY, camZ, f, cx, horizon;
    private int fog;
    private float fogFrom, fogTo;
    /** Theme of the stretch: an index into {@link #LANDS}. */
    private int theme;
    /** How the next faces are drawn: with light and shadow, only as shadows, giving light, or lit ahead of time. */
    private boolean shaders, shadowPass, mirrorPass, emissive, prelit, flipped;
    /** What is being drawn, one of {@link RunnerLight}'s materials, and the number of its face. */
    private byte material = RunnerLight.SOLID;
    private int frame;
    private Identifier skinId;
    private long drawn;
    private int screenWidth;
    private Tex skin;

    Identifier id() {
        return ID;
    }

    int width() {
        return w;
    }

    int height() {
        return h;
    }

    // ---- pictures ----

    private Tex read(Identifier id) {
        try (InputStream in = Minecraft.getInstance().getResourceManager().getResource(id).orElseThrow().open();
             NativeImage img = NativeImage.read(in)) {
            // An animated block picture is a tall strip: its first picture is taken.
            boolean strip = id.getPath().startsWith("textures/block/");
            return copy(img, strip ? Math.min(img.getHeight(), Math.max(img.getWidth(), 32)) : img.getHeight());
        } catch (Exception e) {
            UPhone.LOG.debug("No picture {}", id, e);
            return null;
        }
    }

    private static Tex copy(NativeImage img, int height) {
        int[] px = new int[img.getWidth() * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < img.getWidth(); x++) px[y * img.getWidth() + x] = img.getPixel(x, y);
        }
        return new Tex(img.getWidth(), height, px);
    }

    /** A block or item picture of the game, multiplied by {@code tint} (the game keeps grass and leaves grey). */
    private Tex tex(String path, int tint) {
        return loaded.computeIfAbsent(path + tint, k -> {
            Tex t = read(Identifier.withDefaultNamespace("textures/" + path + ".png"));
            if (t == null) return new Tex(1, 1, new int[]{tint == -1 ? 0xFF808080 : tint});
            if (t.h > t.w && path.startsWith("block/")) t = new Tex(t.w, t.w, Arrays.copyOf(t.px, t.w * t.w));
            if (tint != -1) {
                for (int i = 0; i < t.px.length; i++) t.px[i] = multiply(t.px[i], tint);
            }
            surface(t, path);
            return t;
        });
    }

    /** How glossy a picture of the game is, and what it is made of. */
    private static void surface(Tex t, String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.startsWith("snow")) t.kind = RunnerLight.SNOW;
        if (name.contains("ice")) t.gloss = 0.18f;
        else if (name.contains("iron") || name.contains("rail")) t.gloss = 0.3f;
        else if (name.contains("concrete") || name.contains("glass")) t.gloss = 0.36f;
        else if (name.contains("smooth") || name.contains("polished") || name.contains("ore")) t.gloss = 0.5f;
        else if (name.contains("planks") || name.contains("log") || name.contains("brick")) t.gloss = 0.66f;
        else if (name.contains("grass") || name.contains("sand") || name.contains("hay")) t.gloss = 0.9f;
    }

    private Tex block(String name) {
        return tex("block/" + name, -1);
    }

    /** One of the mod's own pictures of the run. */
    private Tex art(String name) {
        return loaded.computeIfAbsent("art:" + name, k -> {
            Tex t = read(UPhone.id("textures/runner/" + name + ".png"));
            return t != null ? t : new Tex(1, 1, new int[]{0});
        });
    }

    private static Tex flat(int color) {
        return new Tex(1, 1, new int[]{color});
    }

    private static int multiply(int a, int b) {
        int r = (a >> 16 & 255) * (b >> 16 & 255) / 255, g = (a >> 8 & 255) * (b >> 8 & 255) / 255, bl = (a & 255) * (b & 255) / 255;
        return a & 0xFF000000 | r << 16 | g << 8 | bl;
    }

    /** The player's skin, from the game's own copy of it: downloaded ones are kept in memory, the built-in are files. */
    private Tex skin(Identifier id) {
        if (!id.equals(skinId)) {
            skinId = id;
            var t = Minecraft.getInstance().getTextureManager().getTexture(id);
            skin = null;
            if (t instanceof DynamicTexture d && d.getPixels() != null) skin = copy(d.getPixels(), d.getPixels().getHeight());
            if (skin == null) skin = read(id);
            if (skin == null) skin = read(Identifier.withDefaultNamespace("textures/entity/player/wide/steve.png"));
            if (skin == null) skin = flat(0xFF2F8F9F);
        }
        return skin;
    }

    // ---- a frame ----

    /** Draws the run as it is now into the texture; {@code width} by {@code height} is the screen it will fill. */
    void draw(RunnerCourse run, float clock, Identifier skinPicture, boolean slim, int width, int height,
              boolean withShaders) {
        // At most 60 pictures a second, whatever the game's frame rate is.
        long now = System.nanoTime();
        if (texture != null && now - drawn < 15_000_000 && width == screenWidth && withShaders == shaders) return;
        drawn = now;
        screenWidth = width;
        shaders = withShaders;
        int wide = Math.min(280, width * 6 / 5);
        resize(wide, wide * height / width);
        theme = (int) (run.distance / 220) % LANDS.length;
        Land land = LANDS[theme];
        fog = land.low;
        fogFrom = theme == MINE ? 14 : 30;
        fogTo = theme == MINE ? 48 : 68;
        float shake = run.shake > 0 ? (float) Math.sin(clock * 60) * run.shake * 0.25f : 0;
        camX = run.x * LANE * 0.65f + shake;
        camY = 3.5f + run.y * 0.7f;
        camZ = -4.4f;
        f = Math.min(w, h * 0.55f);
        cx = w / 2f;
        horizon = h * 0.33f;
        light.clear();
        sky(land, clock);
        // The far landscape on the horizon; it slides a little as the runner changes track.
        Tex back = art("back_" + land.back);
        float across = w * 1.5f, tall = across * back.h / back.w;
        picture(back, (w - across) / 2 - camX * w * 0.03f, horizon + 2 - tall, across, tall, -1);
        boolean water = ground(run.distance);
        if (shaders) {
            shadowPass = true;
            things(run, clock, false);
            shadowPass = false;
            if (water) mirrored(run, clock);
        }
        scenery(run.distance, clock);
        for (RunnerCourse.Thing t : run.things) if (t.z < RunnerCourse.FAR + 4) thing(t, clock);
        material = RunnerLight.FIGURE;
        if (run.chase > 0) creeper(run.x * LANE + (run.x > 0.3f ? -1.05f : 1.05f), -1.2f + run.chase * 0.03f, clock);
        material = RunnerLight.SOLID;
        boolean blink = run.safe > 0 && run.elytra <= 0 && (int) (clock * 12) % 2 == 0;
        shadow(run.x * LANE, run.floor);
        if (run.board > 0 && run.elytra <= 0) { // in flight it is put away
            hoverboard(run.x * LANE, run.y, (run.lane * LANE - run.x * LANE) * 0.3f,
                    run.grounded() ? 0 : Math.max(-0.3f, Math.min(0.3f, -run.rise * 0.035f)), clock);
        }
        material = RunnerLight.FIGURE;
        if (!blink) runner(run, skin(skinPicture), slim, clock);
        material = RunnerLight.SOLID;
        if (shaders) light.resolve(pixels, depth, vignette, view(land, run.distance, clock));
        upload();
    }

    private void things(RunnerCourse run, float clock, boolean loose) {
        scenery(run.distance, clock);
        for (RunnerCourse.Thing t : run.things) {
            if (t.z < RunnerCourse.FAR + 4 && (loose || t.kind < RunnerCourse.EMERALD)) thing(t, clock);
        }
    }

    /** The planar reflection: the world once more, upside down under the water. */
    private void mirrored(RunnerCourse run, float clock) {
        mirrorPass = true;
        things(run, clock, true);
        mirrorPass = false;
    }

    private RunnerLight.View view(Land land, float distance, float clock) {
        RunnerLight.View v = new RunnerLight.View();
        v.camX = camX;
        v.camY = camY;
        v.camZ = camZ;
        v.f = f;
        v.cx = cx;
        v.horizon = horizon;
        v.sunX = w * 0.22f;
        v.sunY = horizon * (theme == STATION ? 0.62f : 0.34f);
        v.distance = distance;
        v.clock = clock;
        float[] sun = new float[3], sky = new float[3];
        for (int i = 0; i < 3; i++) {
            sun[i] = land.sun[i] * (theme == MINE ? 1.2f : 1.65f);
            sky[i] = (float) Math.pow(land.sky[i], 2.2) * (theme == MINE ? 1.25f : 0.92f);
        }
        v.sun = sun;
        v.sky = sky;
        v.fog = fog;
        v.fogFrom = fogFrom;
        v.fogTo = fogTo;
        v.density = theme == MINE ? 0.014f : theme == STATION ? 0.007f : theme == DESERT ? 0.002f : 0.004f;
        v.shafts = theme != MINE;
        v.ice = theme == SNOW;
        return v;
    }

    private void resize(int width, int height) {
        if (texture != null && width == w && height == h) return;
        w = width;
        h = height;
        pixels = new int[w * h];
        depth = new float[w * h];
        vignette = new float[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float dx = (x - w / 2f) / w, dy = (y - h / 2f) / h;
                vignette[y * w + x] = 1.06f - 0.6f * (dx * dx + dy * dy);
            }
        }
        light.resize(w, h);
        texture = new DynamicTexture(() -> "UPhone runner", w, h, false);
        Minecraft.getInstance().getTextureManager().register(ID, texture); // closes the one it replaces
    }

    private void upload() {
        NativeImage img = texture.getPixels();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) img.setPixel(x, y, pixels[y * w + x]);
        }
        texture.upload();
    }

    void close() {
        if (texture != null) Minecraft.getInstance().getTextureManager().release(ID);
        texture = null;
        loaded.clear();
        skinId = null;
    }

    // ---- sky and ground ----

    private void sky(Land land, float clock) {
        Arrays.fill(depth, 0);
        float sunX = w * 0.22f, sunY = horizon * (theme == STATION ? 0.62f : 0.34f);
        for (int y = 0; y < h; y++) {
            int c = y < horizon ? mix(land.top, land.low, y / horizon) : land.low;
            Arrays.fill(pixels, y * w, (y + 1) * w, c);
            if (!shaders || theme == MINE || y >= horizon) continue;
            for (int x = 0; x < w; x++) { // the glow of the sun
                float dx = x - sunX, dy = y - sunY, near = 1 - (dx * dx + dy * dy) / (w * w * 0.09f);
                if (near > 0) pixels[y * w + x] = mix(c, 0xFFFFF2C8, near * near * 0.8f);
            }
        }
        if (theme == MINE) return;
        int size = w / 10, left = (int) sunX - size / 2, top = (int) sunY - size / 2;
        fill(pixels, left, top, size, size, theme == STATION ? 0xFFFFD080 : 0xFFFFF7C0);
        for (int i = 0; i < 3; i++) {
            Tex cloud = art(i % 2 == 0 ? "cloud1" : "cloud2");
            float wide = w * (0.34f + 0.12f * EndScreen.unit(i, 23));
            float at = (EndScreen.unit(i, 21) * (w + wide) + clock * (3 + i)) % (w + wide) - wide;
            picture(cloud, at, horizon * (0.06f + 0.3f * EndScreen.unit(i, 22)), wide, wide * cloud.h / cloud.w,
                    theme == STATION ? 0xFFFFC8D8 : -1);
        }
    }

    /** A picture laid flat on the screen, soft edges and all. */
    private void picture(Tex t, float x, float y, float wide, float tall, int tint) {
        for (int j = Math.max(0, (int) y); j < Math.min(h, (int) (y + tall)); j++) {
            int v = Math.max(0, Math.min(t.h - 1, (int) ((j - y) / tall * t.h)));
            for (int i = Math.max(0, (int) x); i < Math.min(w, (int) (x + wide)); i++) {
                int c = t.px[v * t.w + Math.max(0, Math.min(t.w - 1, (int) ((i - x) / wide * t.w)))];
                int alpha = c >>> 24;
                if (alpha < 8) continue;
                if (tint != -1) c = multiply(c, tint);
                pixels[j * w + i] = mix(pixels[j * w + i], c, alpha / 255f);
            }
        }
    }

    private void fill(int[] into, int x, int y, int fw, int fh, int color) {
        for (int j = Math.max(0, y); j < Math.min(h, y + fh); j++) {
            for (int i = Math.max(0, x); i < Math.min(w, x + fw); i++) into[j * w + i] = color;
        }
    }

    /**
     * The floor, a screen row at a time: each row is one distance. Rails lie on gravel, the sides are by the theme.
     * True when some of it is water.
     */
    private boolean ground(float distance) {
        Tex gravel = block(theme == DESERT ? "sand" : "gravel"), rail = block("rail");
        Tex side = switch (theme) {
            case VILLAGE -> tex("block/grass_block_top", 0xFF91BD59);
            case STATION -> block("stone_bricks");
            case MINE -> block("deepslate");
            case DESERT -> block("sand");
            default -> block("snow");
        };
        Tex edge = block(switch (theme) {
            case VILLAGE -> "dirt_path_top";
            case STATION -> "polished_andesite";
            case MINE -> "cobblestone";
            case DESERT -> "sandstone_top";
            default -> "packed_ice";
        });
        gravel.relief();
        rail.relief();
        side.relief();
        edge.relief();
        boolean water = false;
        for (int row = (int) horizon + 1; row < h; row++) {
            float z = camY * f / (row - horizon);
            if (z + camZ > RunnerCourse.FAR + 12) continue;
            float along = distance + z + camZ, step = z / f, haze = haze(z);
            float wx = camX - cx * step;
            int v = Math.floorMod((int) Math.floor(along * 16), 16);
            // Now and then the line runs along a lake, frozen in the snow, that mirrors all that stands by it.
            boolean lake = wet() && lake(along, shaders);
            for (int col = 0; col < w; col++, wx += step) {
                float from = Math.abs(wx - Math.round(wx / LANE) * LANE);
                boolean track = Math.abs(wx) < LANE * 1.5f;
                boolean bank = Math.abs(wx) < LANE * 1.5f + 0.7f;
                int at = row * w + col;
                depth[at] = 1 / z;
                light.face[at] = 0;
                light.mirror[at] = 0;
                light.mirrorDepth[at] = 0;
                if (lake && !bank) {
                    water = true;
                    light.kind[at] = theme == SNOW ? RunnerLight.ICE : RunnerLight.WATER;
                    int mirrored = (int) Math.max(0, Math.min(horizon, 2 * horizon - row + Math.sin(along * 3) * 1.5));
                    int plain = mix(0xFF2F6FB8, pixels[mirrored * w + col], 0.15f);
                    if (((col / 3 + (int) (along * 5)) * 31 + row) % 41 == 0) plain = mix(plain, 0xFFFFFFFF, 0.55f);
                    pixels[at] = shaders ? 0xFF2F6FB8 : mix(plain, fog, haze);
                    continue;
                }
                Tex t = track ? gravel : bank ? edge : side;
                int u = Math.floorMod((int) Math.floor((track ? wx - Math.round(wx / LANE) * LANE + 0.5f : wx) * 16), t.w);
                int texel = v % t.h * t.w + u;
                int c = t.px[texel];
                light.kind[at] = t.kind != 0 ? t.kind : RunnerLight.SOLID;
                if (track && from < 0.5f) {
                    int on = v * rail.h / 16 * rail.w + (int) ((wx - Math.round(wx / LANE) * LANE + 0.5f) * (rail.w - 1));
                    if (rail.px[on] >>> 24 > 127) {
                        c = rail.px[on];
                        t = rail;
                        texel = on;
                    }
                }
                light.bump[at] = t.bump[texel];
                light.rough[at] = t.rough[texel];
                pixels[at] = shaders ? c : mix(c, fog, haze);
            }
        }
        return water;
    }

    private boolean wet() {
        // Lakes of the desert and the snow come with the graphics; without them the run looks as it always did.
        return theme == VILLAGE || shaders && (theme == DESERT || theme == SNOW);
    }

    /** Whether the lake is beside the line this far along it. */
    private static boolean lake(float along, boolean graphics) {
        return Math.floorMod((int) Math.floor(along / 48), 3) == (graphics ? 1 : 2);
    }

    /** Whether there is open water beside the line this far along the run, for the sound of it. */
    static boolean water(float along, boolean graphics) {
        int theme = (int) (along / 220) % LANDS.length;
        return (theme == VILLAGE || graphics && theme == DESERT) && lake(along, graphics);
    }

    private float haze(float z) {
        return Math.max(0, Math.min(1, (z + camZ - fogFrom) / (fogTo - fogFrom)));
    }

    private static int mix(int a, int b, float t) {
        int k = (int) (t * 256);
        int rb = (a & 0xFF00FF) * (256 - k) + (b & 0xFF00FF) * k >>> 8 & 0xFF00FF;
        int g = (a & 0x00FF00) * (256 - k) + (b & 0x00FF00) * k >>> 8 & 0x00FF00;
        return 0xFF000000 | rb | g;
    }

    // ---- light ----

    /**
     * The ground a box keeps from the sun: a point of it at height t falls 0.67 t to the right and 0.6 t further.
     * The feet of a box that stands on the ground are noted too, for the occlusion around them.
     */
    private void cast(float x0, float y0, float z0, float x1, float y1, float z1) {
        float sx = -SUN_X / SUN_Y, sz = -SUN_Z / SUN_Y;
        if (y0 < 0.4f) mark(light.contact, x0, z0, x1, z1);
        float near = z0 + sz * y0 - camZ, far = z1 + sz * y1 - camZ;
        if (far < NEAR) return;
        int from = (int) Math.max(horizon + 1, horizon + camY * f / far);
        int to = near > NEAR ? (int) Math.min(h - 1, horizon + camY * f / near) : h - 1;
        for (int row = from; row <= to; row++) {
            float z = camY * f / (row - horizon), wz = z + camZ;
            float low = Math.max(y0, (wz - z1) / sz), high = Math.min(y1, (wz - z0) / sz);
            if (low > high) continue;
            int a = Math.max(0, (int) (cx + (x0 + sx * low - camX) * f / z));
            int b = Math.min(w, (int) (cx + (x1 + sx * high - camX) * f / z));
            for (int i = row * w + a; i < row * w + b; i++) {
                if (light.shadow[i] == 0 || light.tall[i] > y1) light.tall[i] = y1;
                light.shadow[i] = 1;
            }
        }
    }

    /** Marks a rectangle of the ground. */
    private void mark(float[] into, float x0, float z0, float x1, float z1) {
        float near = z0 - camZ, far = z1 - camZ;
        if (far < NEAR) return;
        int from = (int) Math.max(horizon + 1, horizon + camY * f / far);
        int to = near > NEAR ? (int) Math.min(h - 1, horizon + camY * f / near) : h - 1;
        for (int row = from; row <= to; row++) {
            float z = camY * f / (row - horizon);
            int a = Math.max(0, (int) (cx + (x0 - camX) * f / z)), b = Math.min(w, (int) (cx + (x1 - camX) * f / z));
            if (a < b) Arrays.fill(into, row * w + a, row * w + b, 1);
        }
    }

    // ---- shapes ----

    /** A corner on its way to the screen: seen from the camera, with its place in the picture. */
    private float[] eye(float[] p, float u, float v) {
        return new float[]{p[0] - camX, p[1] - camY, p[2] - camZ, u, v};
    }

    /**
     * A four-cornered face: {@code o} is where the picture's place u, v lies, {@code a} goes along its width to u + du,
     * {@code b} down it to v + dv. Places past the picture's edge start over. See-through pixels are left out.
     */
    private void face(float[] o, float[] a, float[] b, Tex t, float u, float v, float du, float dv, float light) {
        if (shadowPass) return;
        float lr = light, lg = light, lb = light;
        if (shaders && !mirrorPass) {
            // Outward, for a picture laid right and down as seen from the front.
            float nx = a[1] * b[2] - a[2] * b[1], ny = a[2] * b[0] - a[0] * b[2], nz = a[0] * b[1] - a[1] * b[0];
            float n = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            float al = (float) Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
            float bl = (float) Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]);
            if (flipped) n = -n;
            frame = this.light.frame(nx / n, ny / n, nz / n, a[0] / al, a[1] / al, a[2] / al, b[0] / bl, b[1] / bl, b[2] / bl);
            lr = lg = lb = prelit ? light : 1;
            t.relief();
        }
        if (mirrorPass) {
            o = at(o[0], -o[1], o[2]);
            a = at(a[0], -a[1], a[2]);
            b = at(b[0], -b[1], b[2]);
        }
        float[] p0 = eye(o, u, v), p1 = eye(add(o, a), u + du, v);
        float[] p2 = eye(add(add(o, a), b), u + du, v + dv), p3 = eye(add(o, b), u, v + dv);
        float[][] in = {p0, p1, p2, p3};
        float[][] out = new float[8][];
        int n = 0;
        for (int i = 0; i < 4; i++) { // cut off what is behind the camera
            float[] here = in[i], next = in[(i + 1) % 4];
            if (here[2] >= NEAR) out[n++] = here;
            if (here[2] >= NEAR != next[2] >= NEAR) {
                float k = (NEAR - here[2]) / (next[2] - here[2]);
                float[] cut = new float[5];
                for (int j = 0; j < 5; j++) cut[j] = here[j] + (next[j] - here[j]) * k;
                out[n++] = cut;
            }
        }
        if (n < 3) return;
        float[][] s = new float[n][];
        for (int i = 0; i < n; i++) {
            float[] p = out[i];
            float iz = 1 / p[2];
            s[i] = new float[]{cx + p[0] * f * iz, horizon - p[1] * f * iz, iz, p[3] * iz, p[4] * iz};
        }
        for (int i = 1; i + 1 < n; i++) triangle(s[0], s[i], s[i + 1], t, lr, lg, lb);
    }

    private void triangle(float[] a, float[] b, float[] c, Tex t, float lr, float lg, float lb) {
        float area = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
        if (Math.abs(area) < 0.01f) return;
        int x0 = Math.max(0, (int) Math.min(a[0], Math.min(b[0], c[0])));
        int x1 = Math.min(w - 1, (int) Math.ceil(Math.max(a[0], Math.max(b[0], c[0]))));
        int y0 = Math.max(0, (int) Math.min(a[1], Math.min(b[1], c[1])));
        int y1 = Math.min(h - 1, (int) Math.ceil(Math.max(a[1], Math.max(b[1], c[1]))));
        float inv = 1 / area;
        for (int y = y0; y <= y1; y++) {
            float py = y + 0.5f;
            for (int x = x0; x <= x1; x++) {
                float px = x + 0.5f;
                float wa = ((b[0] - px) * (c[1] - py) - (b[1] - py) * (c[0] - px)) * inv;
                float wb = ((c[0] - px) * (a[1] - py) - (c[1] - py) * (a[0] - px)) * inv;
                float wc = 1 - wa - wb;
                if (wa < -0.0005f || wb < -0.0005f || wc < -0.0005f) continue;
                float iz = wa * a[2] + wb * b[2] + wc * c[2];
                int at = y * w + x;
                if (iz <= (mirrorPass ? light.mirrorDepth[at] : depth[at])) continue;
                // The mirrored world is seen only in the water, which lies flat over the ground's depth.
                if (mirrorPass && light.kind[at] != RunnerLight.WATER && light.kind[at] != RunnerLight.ICE) continue;
                float z = 1 / iz;
                int u = (int) ((wa * a[3] + wb * b[3] + wc * c[3]) * z), v = (int) ((wa * a[4] + wb * b[4] + wc * c[4]) * z);
                u %= t.w;
                v %= t.h;
                int texel = (v < 0 ? v + t.h : v) * t.w + (u < 0 ? u + t.w : u);
                int color = t.px[texel];
                if (color >>> 24 < 128) continue;
                int r = Math.min(255, (int) ((color >> 16 & 255) * lr));
                int g = Math.min(255, (int) ((color >> 8 & 255) * lg));
                int bl = Math.min(255, (int) ((color & 255) * lb));
                color = 0xFF000000 | r << 16 | g << 8 | bl;
                float haze = haze(z);
                if (mirrorPass) {
                    light.mirror[at] = haze > 0 ? mix(color, fog, haze) : color;
                    light.mirrorDepth[at] = iz;
                    continue;
                }
                pixels[at] = !shaders && haze > 0 ? mix(color, fog, haze) : color;
                depth[at] = iz;
                if (shaders) {
                    light.kind[at] = emissive ? RunnerLight.GLOW
                            : prelit || material != RunnerLight.SOLID || t.kind == 0 ? material : t.kind;
                    light.face[at] = (short) frame;
                    light.bump[at] = t.bump[texel];
                    light.rough[at] = t.rough[texel];
                }
            }
        }
    }

    private static float[] add(float[] a, float[] b) {
        return new float[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static float[] at(float x, float y, float z) {
        return new float[]{x, y, z};
    }

    /** A block-like box with the picture repeating every block; only the sides the camera can see. */
    private void box(float x0, float y0, float z0, float x1, float y1, float z1, Tex top, Tex side) {
        if (shadowPass) {
            if (z0 < RunnerCourse.FAR && !emissive) cast(x0, y0, z0, x1, y1, z1);
            return;
        }
        if (z1 - camZ < NEAR || z0 > RunnerCourse.FAR + 12) return;
        float wide = x1 - x0, tall = y1 - y0, deep = z1 - z0;
        face(at(x0, y1, z0), at(wide, 0, 0), at(0, -tall, 0), side, 0, 0, wide * side.w, tall * side.h, 0.86f);
        if (camX < x0) face(at(x0, y1, z1), at(0, 0, -deep), at(0, -tall, 0), side, 0, 0, deep * side.w, tall * side.h, 0.66f);
        if (camX > x1) face(at(x1, y1, z0), at(0, 0, deep), at(0, -tall, 0), side, 0, 0, deep * side.w, tall * side.h, 0.66f);
        if (camY > y1 && !mirrorPass) face(at(x0, y1, z1), at(wide, 0, 0), at(0, 0, -deep), top, 0, 0, wide * top.w, deep * top.h, 1.06f);
    }

    private void box(float x0, float y0, float z0, float x1, float y1, float z1, Tex all) {
        box(x0, y0, z0, x1, y1, z1, all, all);
    }

    /** A box that gives its own light. */
    private void lamp(float x0, float y0, float z0, float x1, float y1, float z1, Tex all) {
        emissive = true;
        box(x0, y0, z0, x1, y1, z1, all, all);
        emissive = false;
    }

    /** A flat thing that always faces the camera. */
    private void sprite(float x, float y, float z, float size, Tex t, float light) {
        face(at(x - size / 2, y + size / 2, z), at(size, 0, 0), at(0, -size, 0), t, 0, 0, t.w, t.h, light);
    }

    /** A ray-traced thing standing on the ground, {@code tall} blocks high, with a round shadow. */
    private void stand(String name, float x, float z, float tall) {
        Tex t = art(name);
        float wide = tall * t.w / t.h;
        if (shadowPass) {
            if (z >= RunnerCourse.FAR) return;
            cast(x - wide * 0.14f, 0, z - wide * 0.14f, x + wide * 0.14f, tall * 0.5f, z + wide * 0.14f);
            cast(x - wide * 0.28f, tall * 0.45f, z - wide * 0.28f, x + wide * 0.28f, tall * 0.7f, z + wide * 0.28f);
            return;
        }
        if (z - camZ < NEAR || z > RunnerCourse.FAR + 8) return;
        prelit = true;
        byte was = material;
        material = name.equals("rock") || name.equals("deadbush") ? RunnerLight.PRELIT : RunnerLight.LEAF;
        face(at(x - wide / 2, tall, z), at(wide, 0, 0), at(0, -tall, 0), t, 0, 0, t.w, t.h, theme == MINE ? 0.85f : 1);
        material = was;
        prelit = false;
    }

    // ---- what stands along the way ----

    private void scenery(float distance, float clock) {
        float step = theme == MINE ? 4 : 7;
        int first = (int) Math.floor(distance / step) - 1;
        for (int i = first + (int) (RunnerCourse.FAR / step) + 2; i >= first; i--) {
            float z = i * step - distance;
            for (int s = -1; s <= 1; s += 2) {
                float pick = EndScreen.unit(i, s + 5), other = EndScreen.unit(i, s + 9);
                if (wet() && lake(i * step, shaders)) { // only reeds, rocks and lamps by the water
                    if (pick > 0.7f) lampPost(s, z);
                    else if (pick > (shaders ? 0.35f : 0.45f)) stand(theme == DESERT ? "deadbush" : "bush", s * 3.4f, z + 2, 0.9f);
                    else if (shaders && other > 0.6f) stand("rock", s * (6 + other * 3), z + 3, 2);
                    continue;
                }
                switch (theme) {
                    case VILLAGE -> village(s, z, pick, i, other);
                    case STATION -> station(s, z, pick);
                    case MINE -> mine(s, z, pick, clock);
                    case DESERT -> desert(s, z, pick, other);
                    default -> snow(s, z, pick, other);
                }
            }
            if (theme == MINE && i % 3 == 0) arch(z, "oak_log", "oak_log_top", "oak_planks");
            else if (theme == VILLAGE && i % 9 == 0) arch(z, "spruce_log", "spruce_log_top", "dark_oak_planks");
            else if (theme == DESERT && i % 7 == 0) arch(z, "cut_sandstone", "sandstone_top", "chiseled_sandstone");
            else if (theme == STATION && i % 2 == 0) { // wires on their masts
                Tex iron = block("iron_block");
                box(-2.95f, 0, z, -2.8f, 5.2f, z + 0.15f, iron);
                box(2.8f, 0, z, 2.95f, 5.2f, z + 0.15f, iron);
                box(-2.95f, 5.2f, z, 2.95f, 5.34f, z + 0.15f, iron);
            }
        }
    }

    /** A gateway over the tracks, high enough for one who flies under it. */
    private void arch(float z, String post, String cap, String beam) {
        box(-3.1f, 0, z, -2.7f, 5, z + 0.4f, block(cap), block(post));
        box(2.7f, 0, z, 3.1f, 5, z + 0.4f, block(cap), block(post));
        box(-3.1f, 5, z, 3.1f, 5.45f, z + 0.4f, block(beam));
    }

    /** A box mirrored to the side {@code s}: from {@code near} to {@code far} away from the middle. */
    private void beside(int s, float near, float far, float y0, float z0, float y1, float z1, Tex top, Tex side) {
        box(s < 0 ? -far : near, y0, z0, s < 0 ? -near : far, y1, z1, top, side);
    }

    private void glowing(int s, float near, float far, float y0, float z0, float y1, float z1, Tex all) {
        emissive = true;
        beside(s, near, far, y0, z0, y1, z1, all, all);
        emissive = false;
    }

    private void village(int s, float z, float pick, int i, float other) {
        if (pick < 0.4f) { // a house
            float tall = 2.4f + (i & 1) * 0.8f;
            Tex wall = block(pick < 0.13f ? "bricks" : pick < 0.27f ? "oak_planks" : "cobblestone");
            beside(s, 4.2f, 7, 0, z, tall, z + 4.5f, wall, wall);
            beside(s, 3.95f, 7.2f, tall, z - 0.25f, tall + 0.5f, z + 4.75f, block("dark_oak_planks"), block("dark_oak_planks"));
            beside(s, 4.5f, 6.6f, tall + 0.5f, z + 0.3f, tall + 1, z + 4.2f, block("spruce_planks"), block("spruce_planks"));
            for (float a : new float[]{0.7f, 2.9f}) {
                if (other < 0.5f) glowing(s, 4.15f, 4.2f, 1.1f, z + a, 2, z + a + 0.9f, flat(0xFFFFD873));
                else beside(s, 4.15f, 4.2f, 1.1f, z + a, 2, z + a + 0.9f, block("glass"), block("glass"));
            }
            beside(s, 4.16f, 4.21f, 0, z + 1.9f, 1.7f, z + 2.6f, block("spruce_planks"), block("spruce_planks"));
        } else if (pick < 0.82f) { // trees
            stand(pick < 0.56f ? "oak" : pick < 0.7f ? "birch" : "spruce", s * (4.3f + other), z + 1.5f, 4.6f + other * 1.6f);
            if (other > 0.4f) stand(other > 0.7f ? "spruce" : "oak", s * (6.4f + other), z + 4.5f, 5);
            if (other < 0.6f) stand("bush", s * 3.4f, z + 3.5f, 0.9f);
        } else {
            lampPost(s, z);
            stand("bush", s * 4.4f, z + 0.8f, 1.2f);
            stand("rock", s * 5.2f, z + 4, 1.4f);
        }
    }

    private void lampPost(int s, float z) {
        beside(s, 3.3f, 3.45f, 0, z + 2, 2.2f, z + 2.15f, block("oak_planks"), block("oak_planks"));
        glowing(s, 3.22f, 3.53f, 2.2f, z + 1.92f, 2.55f, z + 2.23f, block("glowstone"));
    }

    private void station(int s, float z, float pick) {
        float tall = 3 + (int) (pick * 4);
        Tex wall = block(pick < 0.5f ? "bricks" : "stone_bricks");
        beside(s, 4.6f, 8, 0, z, tall, z + 6.6f, block("smooth_stone"), wall);
        for (float y = 1.2f; y + 0.9f < tall; y += 1.6f) {
            for (float a = 0.7f; a < 6; a += 1.9f) {
                if (EndScreen.unit((int) (y * 10 + a), (int) (tall * 7)) < 0.4f) {
                    glowing(s, 4.56f, 4.6f, y, z + a, y + 0.9f, z + a + 1, flat(0xFFFFE08A));
                } else {
                    beside(s, 4.56f, 4.6f, y, z + a, y + 0.9f, z + a + 1, block("glass"), flat(0xFF26304A));
                }
            }
        }
        beside(s, 2.95f, 4.2f, 0, z, 0.35f, z + 7, block("smooth_stone"), block("polished_andesite")); // the platform
        if (pick > 0.6f) {
            beside(s, 3.5f, 3.65f, 0.35f, z + 3, 2.6f, z + 3.15f, block("iron_block"), block("iron_block"));
            glowing(s, 3.1f, 4.1f, 2.6f, z + 2.4f, 2.8f, z + 3.7f, block("sea_lantern"));
        } else if (pick < 0.2f) {
            stand("bush", s * 3.6f, z + 4, 1);
        }
    }

    private void mine(int s, float z, float pick, float clock) {
        Tex wall = block(pick < 0.12f ? "deepslate_emerald_ore" : pick < 0.24f ? "deepslate_diamond_ore"
                : pick < 0.36f ? "deepslate_gold_ore" : "deepslate");
        float out = 3.4f + pick * 0.8f;
        beside(s, out, out + 2, 0, z, 5.4f, z + 4.05f, wall, wall);
        if (pick > 0.7f) {
            beside(s, out - 0.14f, out, 2, z + 2, 2.5f, z + 2.14f, block("oak_planks"), block("oak_planks"));
            float flick = 0.04f * (float) Math.sin(clock * 12 + z);
            glowing(s, out - 0.2f, out, 2.5f, z + 1.95f, 2.72f + flick, z + 2.19f, flat(0xFFFFB545));
        } else if (pick > 0.45f) {
            emissive = shaders && !shadowPass;
            stand("crystal", s * (out - 0.25f), z + 1.5f, 1.4f + pick);
            emissive = false;
        }
    }

    private void desert(int s, float z, float pick, float other) {
        if (pick < 0.25f) { // a ruin of sandstone
            Tex stone = block("cut_sandstone"), top = block("sandstone_top");
            beside(s, 4.4f, 6.8f, 0, z, 1.4f + other * 2, z + 1.2f, top, stone);
            beside(s, 4.4f, 5.2f, 0, z + 3.2f, 2.6f + other * 2, z + 4, top, block("chiseled_sandstone"));
        } else if (pick < 0.6f) {
            stand("cactus", s * (3.6f + other * 2), z + 2, 2.6f + other * 1.6f);
            if (other > 0.5f) stand("deadbush", s * (5.5f + other), z + 4.5f, 1.4f);
        } else if (pick < 0.85f) {
            stand("deadbush", s * (3.5f + other), z + 3, 1.2f);
            beside(s, 5.5f, 8.5f, 0, z, 0.5f + other, z + 4, block("sand"), block("sandstone"));
        } else {
            stand("rock", s * (4.2f + other), z + 2, 2.2f);
        }
    }

    private void snow(int s, float z, float pick, float other) {
        if (pick < 0.6f) {
            stand("snowpine", s * (4 + other), z + 1.5f, 4.2f + other * 2);
            if (other > 0.35f) stand("snowpine", s * (6.2f + other), z + 4.5f, 5.5f);
        } else if (pick < 0.8f) { // a log cabin under snow
            Tex logs = block("spruce_log"), white = block("snow");
            beside(s, 4.4f, 7, 0, z, 2.3f, z + 4.4f, block("spruce_log_top"), logs);
            beside(s, 4.15f, 7.2f, 2.3f, z - 0.25f, 2.85f, z + 4.65f, white, white);
            beside(s, 4.7f, 6.6f, 2.85f, z + 0.3f, 3.35f, z + 4.1f, white, white);
            glowing(s, 4.35f, 4.4f, 1, z + 0.8f, 1.8f, z + 1.7f, flat(0xFFFFC85A));
        } else {
            stand("rock", s * (3.8f + other), z + 2, 1.6f);
            if (pick > 0.9f) lampPost(s, z + 2);
        }
    }

    // ---- what is on the tracks ----

    private void thing(RunnerCourse.Thing t, float clock) {
        float x = t.x * LANE, z = t.z;
        switch (t.kind) {
            case RunnerCourse.TRAIN -> train(t);
            case RunnerCourse.FENCE -> {
                Tex wood = block("oak_planks");
                for (float p : new float[]{-0.62f, -0.08f, 0.46f}) box(x + p, 0, z, x + p + 0.16f, 1, z + 0.16f, wood);
                box(x - 0.62f, 0.72f, z - 0.03f, x + 0.62f, 0.9f, z + 0.14f, block("stripped_oak_log"));
                box(x - 0.62f, 0.34f, z - 0.03f, x + 0.62f, 0.52f, z + 0.14f, block("stripped_oak_log"));
            }
            case RunnerCourse.HAY -> box(x - 0.6f, 0, z, x + 0.6f, 0.92f, z + 0.9f, block("hay_block_top"), block("hay_block_side"));
            case RunnerCourse.GATE -> {
                Tex post = block("spruce_log"), end = block("spruce_log_top");
                box(x - 0.72f, 0, z, x - 0.54f, 2.4f, z + 0.18f, end, post);
                box(x + 0.54f, 0, z, x + 0.72f, 2.4f, z + 0.18f, end, post);
                box(x - 0.54f, 1.25f, z, x + 0.54f, 2.3f, z + 0.14f, block("oak_planks"));
                for (int i = 0; i < 4; i++) { // a warning stripe along the lower edge: duck
                    float from = x - 0.54f + i * 0.27f;
                    box(from, 1.25f, z - 0.02f, from + 0.135f, 1.45f, z, block("yellow_concrete"));
                    box(from + 0.135f, 1.25f, z - 0.02f, from + 0.27f, 1.45f, z, block("black_concrete"));
                }
            }
            case RunnerCourse.EMERALD -> {
                // Turning, as a dropped item does.
                float turn = Math.abs((float) Math.cos(clock * 3 + z * 0.4f));
                Tex gem = tex("item/emerald", -1);
                float half = 0.29f * Math.max(0.2f, turn);
                emissive = true;
                face(at(x - half, t.y + 0.29f, z), at(half * 2, 0, 0), at(0, -0.58f, 0), gem, 0, 0, gem.w, gem.h, 1.15f);
                emissive = false;
            }
            default -> {
                float bob = (float) Math.sin(clock * 4) * 0.12f;
                Tex item = switch (t.kind) {
                    case RunnerCourse.ELYTRA -> tex("item/elytra", -1);
                    case RunnerCourse.BOOTS -> tex("item/golden_boots", -1);
                    case RunnerCourse.DOUBLE -> tex("item/experience_bottle", -1);
                    default -> tex("item/compass_00", -1);
                };
                emissive = true;
                sprite(x, t.y + bob, z + 0.02f, 0.95f, flat(0xFFFFF4B0), 1);
                sprite(x, t.y + bob, z, 0.82f, item, 1.1f);
                emissive = false;
            }
        }
    }

    private void train(RunnerCourse.Thing t) {
        String[] paint = {"red_concrete", "blue_concrete", "orange_concrete", "green_concrete"};
        Tex body = block(paint[t.look]), roof = block("smooth_stone"), dark = block("black_concrete");
        float x = t.x * LANE, top = RunnerCourse.TRAIN_TOP;
        for (float from = t.z; from < t.z + t.length - 0.5f; from += 5) {
            float to = Math.min(t.z + t.length, from + 4.7f);
            if (to - camZ < NEAR || from > RunnerCourse.FAR + 6) continue;
            box(x - 0.66f, 0.34f, from, x + 0.66f, top - 0.12f, to, body);
            box(x - 0.7f, top - 0.12f, from - 0.03f, x + 0.7f, top, to + 0.03f, roof, block("iron_block"));
            for (float a = 0.4f; a + 0.8f < to - from; a += 1.45f) { // windows along both sides
                box(x - 0.68f, 1.15f, from + a, x - 0.66f, 1.75f, from + a + 0.9f, block("light_blue_concrete"));
                box(x + 0.66f, 1.15f, from + a, x + 0.68f, 1.75f, from + a + 0.9f, block("light_blue_concrete"));
            }
            for (float a = 0.35f; a < to - from - 0.5f; a += Math.max(0.6f, to - from - 1.35f)) { // wheels
                box(x - 0.6f, 0, from + a, x + 0.6f, 0.34f, from + a + 0.65f, dark);
            }
        }
        // The front: two windows, two lamps and a buffer.
        box(x - 0.52f, 1.18f, t.z - 0.03f, x - 0.06f, 1.82f, t.z, block("light_blue_concrete"));
        box(x + 0.06f, 1.18f, t.z - 0.03f, x + 0.52f, 1.82f, t.z, block("light_blue_concrete"));
        Tex light = t.own > 0 ? flat(0xFFFFFFC8) : block("glowstone");
        lamp(x - 0.52f, 0.6f, t.z - 0.04f, x - 0.34f, 0.8f, t.z, light);
        lamp(x + 0.34f, 0.6f, t.z - 0.04f, x + 0.52f, 0.8f, t.z, light);
        box(x - 0.66f, 0.34f, t.z - 0.06f, x + 0.66f, 0.5f, t.z, block("iron_block"));
        if (t.ramp) {
            int steps = 8;
            for (int i = 0; i < steps; i++) {
                float z0 = t.z - RunnerCourse.RAMP + i * RunnerCourse.RAMP / steps;
                box(x - 0.66f, 0, z0, x + 0.66f, top * (i + 1) / steps, z0 + RunnerCourse.RAMP / steps, block("oak_planks"));
            }
        }
    }

    // ---- the figures ----

    /**
     * Where a point of a figure's own space ends up. Each turn is done first, about its own point, and then everything
     * it hangs from, so a knee follows its hip and the hip follows the body.
     */
    private interface Pose {
        float[] place(float x, float y, float z);

        static Pose stand(float ox, float oy, float oz) {
            return (x, y, z) -> new float[]{ox + x, oy + y, oz + z};
        }

        /** About the sideways axis through {@code py, pz}: a positive turn tips what is above it forward. */
        default Pose spin(float py, float pz, float turn) {
            float c = (float) Math.cos(turn), s = (float) Math.sin(turn);
            return (x, y, z) -> place(x, py + (y - py) * c - (z - pz) * s, pz + (y - py) * s + (z - pz) * c);
        }

        default Pose joint(float height, float turn) {
            return spin(height, 0, turn);
        }

        /** About the axis along the line through {@code px, py}: an arm lifting out to the side, a lean into a turn. */
        default Pose spread(float px, float py, float turn) {
            float c = (float) Math.cos(turn), s = (float) Math.sin(turn);
            return (x, y, z) -> place(px + (x - px) * c - (y - py) * s, py + (x - px) * s + (y - py) * c, z);
        }

        /** About the upright axis through the middle. */
        default Pose yaw(float turn) {
            float c = (float) Math.cos(turn), s = (float) Math.sin(turn);
            return (x, y, z) -> place(x * c + z * s, y, z * c - x * s);
        }
    }

    /**
     * One box of a figure seen from behind: {@code x, y, z} its low corner and {@code bw, bh, bd} its size in skin
     * pixels of {@code unit} blocks, {@code u, v} where its net starts in a picture drawn 64 pixels wide.
     */
    private void limb(Tex t, Pose pose, float unit, float x, float y, float z, float bw, float bh, float bd, float u, float v,
                      float puff) {
        limb(t, pose, unit, x, y, z, bw, bh, bd, u, v, puff, 0);
    }

    /** {@code drop}: this box is a lower part of its limb, so its sides start that many pixels down the picture. */
    private void limb(Tex t, Pose pose, float unit, float x, float y, float z, float bw, float bh, float bd, float u, float v,
                      float puff, float drop) {
        float x0 = (x - puff) * unit, x1 = (x + bw + puff) * unit, y0 = (y - puff) * unit, y1 = (y + bh + puff) * unit;
        float z0 = (z - puff) * unit, z1 = (z + bd + puff) * unit, k = t.w / 64f;
        // Behind, the two sides, the top, the front and the sole, each as the skin's layout has it.
        side(t, pose.place(x0, y1, z0), pose.place(x1, y1, z0), pose.place(x0, y0, z0), k, u + 2 * bd + bw, v + bd + drop, bw, bh, 1);
        side(t, pose.place(x1, y1, z0), pose.place(x1, y1, z1), pose.place(x1, y0, z0), k, u, v + bd + drop, bd, bh, 0.72f);
        side(t, pose.place(x0, y1, z1), pose.place(x0, y1, z0), pose.place(x0, y0, z1), k, u + bd + bw, v + bd + drop, bd, bh, 0.72f);
        flipped = true; // the top's picture is laid so that its normal would point down
        side(t, pose.place(x1, y1, z1), pose.place(x0, y1, z1), pose.place(x1, y1, z0), k, u + bd, v, bw, bd, 1.12f);
        flipped = false;
        side(t, pose.place(x1, y1, z1), pose.place(x0, y1, z1), pose.place(x1, y0, z1), k, u + bd, v + bd + drop, bw, bh, 0.9f);
        // Seen when a leg or a hand trails back in flight or turns over in a roll: without it the box is hollow.
        side(t, pose.place(x0, y0, z0), pose.place(x1, y0, z0), pose.place(x0, y0, z1), k, u + bd + bw, v, bw, bd, 0.6f);
    }

    private void side(Tex t, float[] o, float[] along, float[] down, float k, float u, float v, float du, float dv, float light) {
        float[] a = {along[0] - o[0], along[1] - o[1], along[2] - o[2]};
        float[] b = {down[0] - o[0], down[1] - o[1], down[2] - o[2]};
        face(o, a, b, t, u * k, v * k, du * k - 0.01f, dv * k - 0.01f, light);
    }

    /** A box set any way up: its top, its back, its sides and its front. */
    private void slab(Pose pose, float x0, float y0, float z0, float x1, float y1, float z1, Tex top, Tex edge) {
        float[] a = pose.place(x0, y1, z0), b = pose.place(x1, y1, z0), c = pose.place(x0, y1, z1), d = pose.place(x1, y1, z1);
        float[] e = pose.place(x0, y0, z0), f = pose.place(x1, y0, z0), g = pose.place(x0, y0, z1), h = pose.place(x1, y0, z1);
        float wide = (x1 - x0) * top.w, deep = (z1 - z0) * top.h;
        side(edge, a, b, e, 1, 0, 0, (x1 - x0) * edge.w, (y1 - y0) * edge.h, 0.86f);
        side(edge, b, d, f, 1, 0, 0, (z1 - z0) * edge.w, (y1 - y0) * edge.h, 0.7f);
        side(edge, c, a, g, 1, 0, 0, (z1 - z0) * edge.w, (y1 - y0) * edge.h, 0.7f);
        side(edge, d, c, h, 1, 0, 0, (x1 - x0) * edge.w, (y1 - y0) * edge.h, 0.9f);
        flipped = true;
        side(top, d, c, b, 1, 0, 0, wide, deep, 1.1f);
        flipped = false;
    }

    private void glow(Pose pose, float x0, float y0, float z0, float x1, float y1, float z1, int color) {
        emissive = true;
        Tex t = flat(color);
        slab(pose, x0, y0, z0, x1, y1, z1, t, t);
        emissive = false;
    }

    /** The deck in pieces from tail to nose: where each starts and ends, half its width, and how far it kicks up. */
    private static final float[][] DECK = {{-0.8f, -0.66f, 0.2f, 0.09f}, {-0.66f, -0.5f, 0.31f, 0.03f},
            {-0.5f, 0.5f, 0.37f, 0}, {0.5f, 0.68f, 0.31f, 0.02f}, {0.68f, 0.82f, 0.22f, 0.07f}, {0.82f, 0.93f, 0.12f, 0.13f}};

    /**
     * The hoverboard: a shaped deck with a racing stripe, grip pads and lit rails, two thrusters under it and a trail
     * behind. It leans into a change of line and lifts its nose in a jump.
     */
    private void hoverboard(float x, float y, float bank, float pitch, float clock) {
        float lift = y + 0.1f + 0.025f * (float) Math.sin(clock * 9);
        Pose p = Pose.stand(x, lift, 0).spread(0, 0, bank).spin(0, 0, pitch);
        Tex edge = block("black_concrete"), top = block("orange_concrete"), grip = block("gray_concrete");
        for (float[] d : DECK) {
            slab(p, -d[2], d[3], d[0], d[2], d[3] + 0.07f, d[1], top, edge);
            glow(p, -0.035f, d[3] + 0.07f, d[0] + 0.02f, 0.035f, d[3] + 0.078f, d[1] - 0.02f, 0xFF46E0FF);
        }
        for (float at = -0.34f; at < 0.4f; at += 0.5f) slab(p, -0.28f, 0.07f, at, 0.28f, 0.085f, at + 0.18f, grip, grip);
        for (int s = -1; s <= 1; s += 2) {
            glow(p, s * 0.37f - 0.02f, 0.015f, -0.46f, s * 0.37f + 0.02f, 0.055f, 0.46f, 0xFF46E0FF);
        }
        for (int i = -1; i <= 1; i += 2) { // the thrusters and their flames
            float z = i * 0.42f, flick = 0.03f * (float) Math.sin(clock * 31 + i * 2);
            slab(p, -0.2f, -0.06f, z - 0.13f, 0.2f, 0, z + 0.13f, edge, edge);
            glow(p, -0.22f, -0.085f, z - 0.15f, 0.22f, -0.06f, z + 0.15f, 0xFFFF4FD8);
            glow(p, -0.11f, -0.14f - flick, z - 0.07f, 0.11f, -0.085f, z + 0.07f, 0xFFBFF4FF);
        }
        for (int i = 0; i < 6; i++) {
            float k = (clock * 2.6f + i / 6f) % 1, size = 0.06f * (1 - k), side = i % 2 == 0 ? -0.24f : 0.24f;
            glow(p, side - size, -size, -0.82f - k * 1.3f - size * 3, side + size, size, -0.82f - k * 1.3f,
                    i % 4 < 2 ? 0xFF46E0FF : 0xFFFF4FD8);
        }
    }

    private static float ease(float k) {
        k = Math.max(0, Math.min(1, k));
        return k * k * (3 - 2 * k);
    }

    private void runner(RunnerCourse run, Tex s, boolean slim, float clock) {
        boolean fly = run.elytra > 0, riding = run.board > 0 && !fly, air = !run.grounded() && !fly;
        float unit = 1.8f / 32, x = run.x * LANE, y = run.y + (riding ? 0.18f : 0);
        float stride = run.distance * 2.1f, bank = (run.lane * LANE - run.x * LANE) * 0.3f;
        // How far into a roll (0 to 1 over its whole length), and how tightly the body is curled for it.
        // The turn is made once; a swipe during it only keeps the body down longer.
        float phase = run.rolling() ? Math.min(1, run.tumble / RunnerCourse.ROLL) : 0;
        float curl = run.rolling() ? ease(Math.min(phase / 0.2f, run.roll / RunnerCourse.ROLL / 0.22f)) : 0;
        float flight = fly ? ease(Math.min((RunnerCourse.LASTS[RunnerCourse.ELYTRA] - run.elytra) / 0.4f, run.elytra / 0.4f)) : 0;

        float legs = air ? 0.5f : (float) Math.sin(stride) * 0.95f;
        float hip = 0, knee = 0, open = 0, bend = 0, nod = 0, twist = 0;
        float reach = 0, out = 0; // the arms: forward or back, and away from the body
        Pose root;
        if (riding) { // side on, knees soft, arms out for balance; a roll is a low crouch over the deck
            float low = Math.max(curl, air ? 0.45f : 0);
            hip = -0.5f - low * 1.1f;
            knee = 0.95f + low * 1.35f;
            open = 0.2f;
            bend = 0.3f + low * 0.55f;
            nod = -bend * 0.7f;
            twist = 1.15f;
            legs = 0;
            out = 1.15f - low * 0.5f;
            reach = -0.15f - low * 0.6f;
            float sink = (12 - 6 * (float) (Math.cos(hip) + Math.cos(hip + knee))) * unit;
            root = Pose.stand(x, y - sink, 0).spread(0, sink, bank).yaw(twist);
        } else if (fly) { // flat out, head first, the feet trailing
            legs = (float) Math.sin(clock * 7) * 0.12f * flight;
            knee = 0.25f * flight;
            nod = -0.85f * flight;
            reach = 0.25f * flight;
            out = 0.3f * flight;
            float bob = (float) Math.sin(clock * 3) * 0.06f, sway = (float) Math.sin(clock * 1.7f) * 0.05f;
            root = Pose.stand(x, y + bob, 0).spread(0, 16 * unit, bank * 1.4f + sway).spin(16 * unit, 0, 1.2f * flight);
        } else if (run.rolling()) { // tucked into a ball, one turn over
            unit *= 1 - 0.18f * curl;
            legs *= 1 - curl;
            hip = -1.7f * curl;
            knee = 2.3f * curl;
            bend = 1.0f * curl;
            nod = 0.55f * curl;
            reach = -1.3f * curl;
            out = 0.1f * curl;
            float turn = (float) (Math.PI * 2) * ease(phase);
            root = Pose.stand(x, y - 5.5f * unit * curl, -6 * unit * curl).spin(15 * unit, 6 * unit * curl, turn);
        } else {
            float bob = air ? 0 : Math.abs((float) Math.cos(stride)) * 0.06f;
            root = Pose.stand(x, y + bob, 0).spin(14 * unit, 0, -0.08f);
        }

        Pose torso = root.joint(12 * unit, bend);
        // On the board the body stands side on, and the head still looks where it is going.
        Pose head = torso.yaw(-twist * 0.8f).joint(24 * unit, nod);
        int arm = slim && s.h >= 64 ? 3 : 4;
        boolean modern = s.h * 64 / s.w >= 64;
        for (int layer = 0; layer < 2; layer++) {
            float puff = layer == 0 ? 0 : 0.35f;
            if (layer == 1 && !modern) break;
            // Legs swing from the hips, arms from the shoulders, against each other.
            for (int side = -1; side <= 1; side += 2) {
                // Seen from behind, the player's left is the viewer's left. An old 64 by 32 skin has one leg and one arm.
                float u = side < 0 && modern && layer == 0 ? 16 : 0;
                float v = side < 0 ? modern ? 48 : 16 : layer == 0 ? 16 : 32;
                float lx = side < 0 ? -4 : 0;
                Pose thigh = root.spread(side * 2 * unit, 12 * unit, side * open).joint(12 * unit, hip + side * legs);
                Pose shin = thigh.joint(6 * unit, knee);
                limb(s, thigh, unit, lx, 6, -2, 4, 6, 4, u, v, puff);
                limb(s, shin, unit, lx, 0, -2, 4, 6, 4, u, v, puff, 6);
                float swing = riding || fly || run.rolling() ? reach : air ? -2.2f : -side * legs * 0.9f;
                float au = side < 0 && modern ? layer == 0 ? 32 : 48 : 40;
                float av = side < 0 ? modern ? 48 : 16 : layer == 0 ? 16 : 32;
                Pose shoulder = torso.spread(side * 4 * unit, 22 * unit, side * out).joint(22 * unit, swing);
                limb(s, shoulder, unit, side < 0 ? -4 - arm : 4, 12, -2, arm, 12, 4, au, av, puff);
            }
            limb(s, torso, unit, -4, 12, -2, 8, 12, 4, 16, layer == 0 ? 16 : 32, puff);
            limb(s, head, unit, -4, 24, -4, 8, 8, 8, layer == 0 ? 0 : 32, 0, puff == 0 ? 0 : 0.5f);
        }
        if (fly) {
            wings(torso, unit, flight, clock);
            sparks(torso, unit, clock);
        }
    }

    /**
     * The elytra spread from the shoulders: on each side four narrowing panels, fanned out further the farther they are,
     * dark and light by turns under a pale leading bone. The back shows between them.
     */
    private void wings(Pose body, float unit, float open, float clock) {
        float beat = (float) Math.sin(clock * 6);
        Tex dark = flat(0xFF4F4870), pale = flat(0xFF645C86), bone = flat(0xFFB8B0D6);
        for (int s = -1; s <= 1; s += 2) {
            for (int i = 0; i < 4; i++) {
                float wide = 2.6f * open + 0.4f, length = 13 - i * 2.2f, fan = (1.2f + i * 1.5f) * open;
                float x0 = s * (2.2f + i * wide), x1 = s * (2.2f + (i + 1) * wide);
                float lift = (0.5f + 0.25f * beat) * open;
                float z0 = -2.6f - i * lift, z1 = z0 - lift;
                float y0 = 23.5f - i * 0.9f;
                float[] o = body.place(x0 * unit, y0 * unit, z0 * unit);
                float[] tip = body.place(x1 * unit, (y0 - 0.9f) * unit, z1 * unit);
                float[] low = body.place((x0 + s * fan) * unit, (y0 - length) * unit, z0 * unit);
                // Both wings face the camera: the left one is laid the other way round.
                side(i % 2 == 0 ? dark : pale, o, s > 0 ? tip : low, s > 0 ? low : tip, 1, 0, 0, 1, 1, 1);
                float[] on = body.place(x0 * unit, y0 * unit, (z0 - 0.15f) * unit);
                float[] out = body.place(x1 * unit, (y0 - 0.9f) * unit, (z1 - 0.15f) * unit);
                float[] rim = body.place(x0 * unit, (y0 - 1.1f) * unit, (z0 - 0.15f) * unit);
                side(bone, on, s > 0 ? out : rim, s > 0 ? rim : out, 1, 0, 0, 1, 1, 1);
            }
        }
    }

    /** The rocket's sparks, left behind the feet. */
    private void sparks(Pose body, float unit, float clock) {
        float[] feet = body.place(0, 0, 0);
        emissive = true;
        for (int i = 0; i < 8; i++) {
            float k = (clock * 2.2f + i / 8f) % 1, size = 0.07f * (1 - k);
            float dx = (EndScreen.unit(i, 7) - 0.5f) * k * 0.9f, dy = (EndScreen.unit(i, 8) - 0.5f) * k * 0.5f;
            sprite(feet[0] + dx, feet[1] + dy, feet[2] - 0.1f - k * 1.8f, size,
                    flat(k < 0.25f ? 0xFFFFE9A0 : k < 0.6f ? 0xFFFF9A30 : 0xFFD9457A), 1);
        }
        emissive = false;
    }

    private void creeper(float x, float z, float clock) {
        Tex t = tex("entity/creeper/creeper", -1);
        float unit = 1.5f / 26, step = (float) Math.sin(clock * 16) * 1.5f;
        Pose pose = Pose.stand(x, 0, z);
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                limb(t, pose, unit, sx < 0 ? -4 : 0, Math.max(0, sx * sz * step), sz < 0 ? -6 : 2, 4, 6, 4, 0, 16, 0);
            }
        }
        limb(t, pose, unit, -4, 6, -2, 8, 12, 4, 16, 16, 0);
        limb(t, pose, unit, -4, 18, -4, 8, 8, 8, 0, 0, 0);
    }

    private void shadow(float x, float floor) {
        if (shaders && floor < 0.01f) mark(light.contact, x - 0.3f, -0.25f, x + 0.3f, 0.3f);
        float[] o = {x - 0.4f, floor + 0.01f, 0.35f};
        for (int row = (int) horizon + 1; row < h; row++) {
            float z = (camY - o[1]) * f / (row - horizon), wz = z + camZ;
            if (Math.abs(wz) > 0.35f) continue;
            float k = 1 - wz * wz / 0.13f;
            float half = 0.42f * (float) Math.sqrt(Math.max(0, k));
            int from = Math.max(0, (int) (cx + (x - half - camX) * f / z)), to = Math.min(w, (int) (cx + (x + half - camX) * f / z));
            for (int col = from; col < to; col++) pixels[row * w + col] = mix(pixels[row * w + col], 0xFF000000, 0.4f);
        }
    }
}
