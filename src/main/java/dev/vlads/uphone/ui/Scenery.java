package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.AABB;

/**
 * What the place does to the screen, client only and nothing saved: sand and dust in a desert, frost and fog in the
 * snow (ice crystals growing in from the edges, see {@link Frost}), drops in the rain, mud in a swamp, a leaf in a
 * jungle, petals in a cherry grove, spores on mushroom fields, overheating in the Nether (the screen dims, the battery
 * goes faster), interference near an enderman in the End and a pulse in the Deep Dark in time with a warden's heart.
 * One switch in the settings turns all of it off. Each effect has a level that rises while the player is in the place
 * and fades after, and only the shapes of the levels that are up are drawn, a few dozen at most, at fixed spots.
 */
public final class Scenery {
    private static final int SAND = 0, FROST = 1, RAIN = 2, MUD = 3, LEAF = 4, PETAL = 5, SPORE = 6, HEAT = 7, ENDER = 8, PULSE = 9;
    private static final int DW = 10, DH = 22;
    private static final float[] level = new float[10], target = new float[10];
    /** Sand on the glass: shaken off by turning the camera. */
    private static float sand;
    /** Dust: how much has settled, and for each cell how much of it has been wiped. */
    private static float dust;
    private static final float[] wiped = new float[DW * DH];
    private static float lastYaw, lastPitch;
    private static int ticks;
    private static Warden warden;
    private static float beat;
    private static double cursorX = -1, cursorY = -1;

    private Scenery() {
    }

    public static boolean enabled() {
        return PhoneConfig.get().screenEffects;
    }

    /** How much faster the battery goes: twice in an overheated phone. */
    public static float drain() {
        return enabled() && level[HEAT] > 0.5f ? 2 : 1;
    }

    /** Where the cursor is on the display, in the display's units; the dust is wiped under it. */
    public static void cursor(double mx, double my) {
        cursorX = mx;
        cursorY = my;
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        var p = mc.player;
        var world = mc.level;
        if (p == null || world == null || !enabled()) {
            java.util.Arrays.fill(target, 0);
            sand = dust = 0;
            warden = null;
        } else {
            // Turning the camera shakes sand off.
            float yaw = p.getYRot(), pitch = p.getXRot();
            float turned = Math.abs(Mth(yaw - lastYaw)) + Math.abs(pitch - lastPitch);
            lastYaw = yaw;
            lastPitch = pitch;
            if (++ticks % 10 == 0) look(mc);
            boolean desert = target[SAND] > 0;
            sand = Math.max(0, Math.min(1, sand + (desert ? 1 / 600f : -1 / 200f) - turned * 0.006f));
            dust = Math.max(0, Math.min(1, dust + (desert ? 1 / 900f : -1 / 300f)));
            for (int i = 0; i < wiped.length; i++) wiped[i] = Math.max(0, wiped[i] - 1 / 2400f);
            if (warden != null && !warden.isRemoved()) beat = Math.min(1, warden.getHeartAnimation(0) * 1.2f);
            else if (target[PULSE] > 0) beat = (float) Math.pow(Math.max(0, Math.sin(System.currentTimeMillis() / 1000.0 * Math.PI * 2 * 0.9)), 8);
            else beat = 0;
        }
        for (int i = 0; i < level.length; i++) level[i] += (target[i] - level[i]) * 0.04f;
    }

    private static float Mth(float degrees) {
        return net.minecraft.util.Mth.wrapDegrees(degrees);
    }

    /** Which place the player is in; not every tick. */
    private static void look(Minecraft mc) {
        var p = mc.player;
        var world = mc.level;
        java.util.Arrays.fill(target, 0);
        BlockPos pos = p.blockPosition();
        String dim = world.dimension().identifier().getPath();
        Holder<Biome> b = world.getBiome(pos);
        if (b.is(Biomes.DESERT)) target[SAND] = 1;
        if (b.is(Biomes.SNOWY_PLAINS) || b.is(Biomes.ICE_SPIKES) || b.is(Biomes.SNOWY_TAIGA) || b.is(Biomes.GROVE)
                || b.is(Biomes.SNOWY_SLOPES) || b.is(Biomes.FROZEN_PEAKS) || b.is(Biomes.JAGGED_PEAKS) || b.is(Biomes.FROZEN_RIVER)
                || b.is(Biomes.SNOWY_BEACH) || b.is(Biomes.FROZEN_OCEAN) || b.is(Biomes.DEEP_FROZEN_OCEAN)) target[FROST] = 1;
        if (b.is(Biomes.SWAMP) || b.is(Biomes.MANGROVE_SWAMP)) target[MUD] = 1;
        if (b.is(BiomeTags.IS_JUNGLE)) target[LEAF] = 1;
        if (b.is(Biomes.CHERRY_GROVE)) target[PETAL] = 1;
        if (b.is(Biomes.MUSHROOM_FIELDS)) target[SPORE] = 1;
        if (world.isRainingAt(BlockPos.containing(p.getEyePosition()))) target[RAIN] = 1;
        if (dim.equals("the_nether")) target[HEAT] = 1;
        if (dim.equals("the_end")) {
            AABB box = p.getBoundingBox().inflate(16);
            double best = 17;
            for (Enderman e : world.getEntitiesOfClass(Enderman.class, box)) best = Math.min(best, e.distanceTo(p));
            target[ENDER] = (float) Math.max(0, 1 - best / 16);
        }
        warden = null;
        boolean deep = b.is(Biomes.DEEP_DARK);
        for (Warden w : world.getEntitiesOfClass(Warden.class, p.getBoundingBox().inflate(24))) {
            if (warden == null || w.distanceTo(p) < warden.distanceTo(p)) warden = w;
        }
        if (warden != null || deep || p.hasEffect(MobEffects.DARKNESS)) target[PULSE] = 1;
    }

    private static boolean any() {
        if (!enabled()) return false;
        for (float l : level) if (l > 0.03f) return true;
        return sand > 0.02f || dust > 0.02f;
    }

    private static int fade(int argb, float by) {
        int a = Math.round((argb >>> 24) * Math.max(0, Math.min(1, by)));
        return a << 24 | argb & 0xFFFFFF;
    }

    private static float u(int i, int kind) {
        int n = i * 73856093 ^ kind * 19349663;
        n ^= n >>> 13;
        n *= 0x5bd1e995;
        n ^= n >>> 15;
        return (n & 0xFFFF) / 65536f;
    }

    /** Over the display at (x, y), w by h: call where the display is lit, after the display itself. */
    static void draw(GuiGraphicsExtractor g, float x, float y, float w, float h) {
        if (!any()) return;
        long now = System.currentTimeMillis();
        float t = now / 1000f;
        boolean slow = Fx.slow();
        if (sand > 0.02f) {
            Draw.rect(g, x + 1, y + 1, w - 2, h - 2, fade(0x28D8B060, sand));
            int grains = slow ? 14 : 36;
            for (int i = 0; i < grains; i++) {
                float gy = y + h * (0.35f + 0.65f * (float) Math.sqrt(u(i, 2)));
                Draw.rect(g, x + 2 + u(i, 1) * (w - 4), gy, 1.5f, 1.5f, fade(0xFFD8B060, sand * (0.5f + u(i, 3) * 0.5f)));
            }
            Draw.rect(g, x + 1, y + h * (1 - 0.12f * sand) - 1, w - 2, h * 0.12f * sand, fade(0xA0D8B060, sand));
        }
        if (dust > 0.02f) {
            float cw = w / DW, ch = h / DH;
            if (Phone.INSTANCE.touching() && cursorX > -1) {
                int cx = (int) Math.floor((cursorX - x) / cw), cy = (int) Math.floor((cursorY - y) / ch);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        int gx = cx + dx, gy = cy + dy;
                        if (gx >= 0 && gx < DW && gy >= 0 && gy < DH) wiped[gy * DW + gx] = 1;
                    }
                }
            }
            for (int i = 0; i < wiped.length; i++) {
                float a = dust * (1 - wiped[i]) * (0.35f + 0.65f * u(i, 4));
                if (a > 0.04f) Draw.rect(g, x + i % DW * cw, y + i / DW * ch, cw + 0.3f, ch + 0.3f, fade(0x80C8B48C, a));
            }
        }
        float frost = level[FROST];
        if (frost > 0.03f) Frost.draw(g, x, y, w, h, Phone.INSTANCE.model().screenR, frost);
        float rain = level[RAIN];
        if (rain > 0.03f) {
            int n = slow ? 6 : 12;
            for (int i = 0; i < n; i++) {
                float speed = 0.05f + u(i, 2) * 0.09f, fall = (t * speed + u(i, 3)) % 1;
                float dx = x + 4 + u(i, 1) * (w - 8), dy = y + fall * h, len = 6 + u(i, 4) * 14;
                Draw.rect(g, dx, dy - len, 1, len, fade(0x60BFE4FF, rain));
                Draw.circle(g, dx + 0.5f, dy, 1.8f, fade(0xA0BFE4FF, rain));
            }
        }
        float mud = level[MUD];
        if (mud > 0.03f) {
            int n = Math.round(7 * mud);
            for (int i = 0; i < n; i++) {
                float r = 3 + u(i, 3) * 6, cy = y + 10 + u(i, 2) * (h - 20) + (t * 0.4f * (1 + u(i, 5))) % 6;
                Draw.circle(g, x + 8 + u(i, 1) * (w - 16), cy, r, fade(0xCC5B3A1E, mud));
                Draw.circle(g, x + 8 + u(i, 1) * (w - 16) + r * 0.6f, cy + r * 0.8f, r * 0.45f, fade(0xAA5B3A1E, mud));
            }
        }
        float leaf = level[LEAF];
        if (leaf > 0.03f) {
            float lx = x + w * 0.72f + (float) Math.sin(t * 0.7) * 1.2f, ly = y + h * 0.3f;
            int green = fade(0xFF3F9E3A, leaf), vein = fade(0xFF2A6E27, leaf);
            Draw.rect(g, lx - 6, ly - 2, 14, 5, green);
            Draw.rect(g, lx - 3, ly - 5, 9, 11, green);
            Draw.rect(g, lx - 8, ly, 18, 1, vein);
        }
        float petal = level[PETAL];
        if (petal > 0.03f) {
            int n = slow ? 8 : 16;
            for (int i = 0; i < n; i++) {
                float fall = (t * (0.04f + u(i, 2) * 0.05f) + u(i, 3)) % 1;
                float px = x + u(i, 1) * w + (float) Math.sin(t * 1.3 + i) * 8, py = y + fall * h;
                Draw.rect(g, px, py, 2 + Math.abs((float) Math.cos(t * 2 + i)) * 2, 2, fade(0xE8FFB7C5, petal));
            }
        }
        float spore = level[SPORE];
        if (spore > 0.03f) {
            int n = slow ? 8 : 16;
            for (int i = 0; i < n; i++) {
                float rise = 1 - (t * (0.03f + u(i, 2) * 0.04f) + u(i, 3)) % 1;
                float sx = x + u(i, 1) * w + (float) Math.sin(t + i * 2) * 5, sy = y + rise * h;
                Draw.circle(g, sx, sy, 3, fade(0x28B070D8, spore));
                Draw.circle(g, sx, sy, 1.2f, fade(0xB0D8A0F0, spore));
            }
        }
        float heat = level[HEAT];
        if (heat > 0.03f) {
            Draw.rect(g, x, y, w, h, fade(0x70200800, heat)); // the screen dims
            float e = 8 * heat;
            int red = fade(0x50FF4020, heat);
            Draw.rect(g, x, y, w, e, red);
            Draw.rect(g, x, y + h - e, w, e, red);
            Draw.rect(g, x, y, e, h, red);
            Draw.rect(g, x + w - e, y, e, h, red);
            if (heat > 0.5f && (now / 600) % 3 != 2) {
                String s = Draw.fit(net.minecraft.client.resources.language.I18n.get("uphone.scenery.hot"), w - 24);
                float bw = Draw.font().width(s) + 14;
                Draw.roundRect(g, x + (w - bw) / 2, y + h * 0.4f, bw, 20, 8, 0xE0902010);
                Draw.centered(g, s, x + w / 2, y + h * 0.4f + 6, 0xFFFFFFFF);
            }
        }
        float ender = level[ENDER];
        if (ender > 0.03f) {
            java.util.Random r = new java.util.Random(now / 90);
            int bars = 2 + Math.round(ender * 7);
            for (int i = 0; i < bars; i++) {
                float bh = 1 + r.nextFloat() * 5, by = y + r.nextFloat() * (h - bh), bx = x + r.nextFloat() * w * 0.4f;
                Draw.rect(g, bx, by, Math.min(w - (bx - x), w * (0.3f + r.nextFloat() * 0.6f)), bh,
                        fade(r.nextBoolean() ? 0x80B050FF : 0x70101018, 0.4f + ender * 0.6f));
            }
        }
        float pulse = level[PULSE];
        if (pulse > 0.03f && beat > 0.02f) {
            float a = pulse * beat, e = 14 + 18 * beat;
            for (int s = 0; s < 3; s++) { // a vignette in steps
                float d = e * (1 - s / 3f);
                int c = fade(0x302AC8D0, a * 0.8f);
                Draw.rect(g, x, y, w, d, c);
                Draw.rect(g, x, y + h - d, w, d, c);
                Draw.rect(g, x, y, d, h, c);
                Draw.rect(g, x + w - d, y, d, h, c);
            }
        }
    }
}
