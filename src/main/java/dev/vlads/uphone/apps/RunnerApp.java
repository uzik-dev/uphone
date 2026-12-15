package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Mine Rush: down an old mine along three tracks, seen from behind the runner, who wears the player's own skin. Jump
 * the lava, roll under the beams, get out of the way of the carts, pick up emeralds; emeralds buy the way on after a
 * crash.
 */
public class RunnerApp extends GameApp {
    /** Distances are in blocks: 0 is where the runner is, {@code FAR} where things come into sight. */
    private static final float K = 6, FAR = 40, HORIZON = 132, BASE = Phone.H - 62, LANE = 50;
    private static final float JUMP = 210, GRAVITY = 700, ROLL_SECONDS = 0.6f;
    private static final int FOG = 0xFF0B0907;
    private static final int LAVA = 0, BEAM = 1, CART = 2, EMERALD = 3;
    private static final int REVIVE = 20;
    private static final float MENU_Y = 268, BUTTON_H = 32;

    private static final class Thing {
        final int kind, lane;
        float z;

        Thing(int kind, int lane, float z) {
            this.kind = kind;
            this.lane = lane;
            this.z = z;
        }
    }

    private enum Screen { MENU, RUN, CRASH, TABLE }

    private final Random random = new Random();
    private final List<Thing> things = new ArrayList<>();
    /** Made when first drawn: at start-up, when the apps are made, items cannot be yet. */
    private ItemStack emerald;
    private Screen screen = Screen.MENU;
    private int lane, emeralds, revives, score;
    private float x, height, rise, roll, speed, distance, nextRow, safe, clock;
    private boolean record;
    private final EndScreen party = new EndScreen();
    /** The table as the relay last sent it: "name" and result. */
    private List<String[]> table = List.of();

    public RunnerApp() {
        super("runner");
    }

    @Override
    public int background() {
        return FOG;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        Messenger.HANDLERS.put("scores", this::read);
        if (screen == Screen.TABLE) screen = Screen.MENU;
    }

    private void read(JsonObject m) {
        List<String[]> out = new ArrayList<>();
        for (JsonElement e : m.getAsJsonArray("list")) {
            JsonObject r = e.getAsJsonObject();
            out.add(new String[]{r.get("nick").getAsString(), String.valueOf(r.get("score").getAsInt())});
        }
        table = out;
    }

    /** Asks for the table, and puts a result on it when there is one. */
    private void ask(int result) {
        if (Relay.status() != Relay.Status.ONLINE) return;
        JsonObject o = Relay.json("scores");
        o.addProperty("game", id);
        if (result > 0) o.addProperty("score", result);
        Relay.send(o);
    }

    private void start() {
        things.clear();
        lane = 0;
        x = height = rise = roll = safe = distance = 0;
        speed = 12;
        nextRow = 14;
        emeralds = revives = score = 0;
        record = false;
        screen = Screen.RUN;
    }

    // ---- the run ----

    private void advance(float dt) {
        clock += dt;
        float moved = speed * dt;
        distance += moved;
        speed = Math.min(28, speed + dt * 0.18f);
        x += (lane - x) * Math.min(1, dt * 14);
        height += rise * dt;
        rise -= GRAVITY * dt;
        if (height <= 0) height = rise = 0;
        roll = Math.max(0, roll - dt);
        safe = Math.max(0, safe - dt);
        nextRow -= moved;
        if (nextRow <= 0) row();
        for (int i = things.size() - 1; i >= 0; i--) {
            Thing t = things.get(i);
            float before = t.z;
            t.z -= moved;
            if (t.z < -3) {
                things.remove(i);
                continue;
            }
            // Met on the way past the runner, however far one step goes.
            if (t.z > 0.5f || before < -0.5f || Math.abs(t.lane - x) > 0.55f) continue;
            if (t.kind == EMERALD) {
                things.remove(i);
                emeralds++;
                PhoneConfig.get().runnerEmeralds++;
                Phone.sound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.6f, 0.25f);
            } else if (safe <= 0 && (t.kind == CART || t.kind == LAVA && height < 14 || t.kind == BEAM && roll <= 0)) {
                crash();
                return;
            }
        }
        score = (int) distance + emeralds * 10;
    }

    /** One line of obstacles with emeralds behind it; at least one track can always be taken. */
    private void row() {
        int free = random.nextInt(3) - 1;
        for (int l = -1; l <= 1; l++) {
            if (random.nextFloat() > 0.55f) continue;
            int kind = random.nextInt(3);
            if (l == free && kind == CART) kind = random.nextInt(2); // that one can be jumped or rolled under
            things.add(new Thing(kind, l, FAR));
        }
        float gap = Math.max(11, speed * 0.85f);
        if (random.nextFloat() < 0.7f) {
            int l = random.nextInt(3) - 1;
            for (int i = 0; i < 4; i++) things.add(new Thing(EMERALD, l, FAR + 3 + i * 1.6f));
        }
        nextRow = gap;
    }

    private void crash() {
        screen = Screen.CRASH;
        record = record(score, false) || record;
        PhoneConfig.get().save();
        ask(score);
        Phone.sound(SoundEvents.PLAYER_HURT, 1, 0.6f);
    }

    private int price() {
        return REVIVE << Math.min(revives, 10);
    }

    private void revive() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.runnerEmeralds < price()) return;
        cfg.runnerEmeralds -= price();
        cfg.save();
        revives++;
        things.removeIf(t -> t.z < 16 && t.kind != EMERALD);
        safe = 1.5f;
        screen = Screen.RUN;
        Phone.sound(SoundEvents.PLAYER_LEVELUP, 1.4f, 0.4f);
    }

    // ---- controls ----

    @Override
    void turn(int dx, int dy) {
        if (screen != Screen.RUN) return;
        if (dx != 0) lane = Math.max(-1, Math.min(1, lane + dx));
        else if (dy < 0 && height == 0) {
            rise = JUMP;
            roll = 0;
        } else if (dy > 0) {
            roll = ROLL_SECONDS;
            rise = Math.min(rise, -JUMP); // down at once from a jump
        }
    }

    @Override
    void tap(double mx, double my) {
        int w = Phone.W;
        float bx = againX(), bw = againW();
        if (screen == Screen.MENU) {
            if (Draw.inside(mx, my, bx, MENU_Y, bw, BUTTON_H)) start();
            else if (Draw.inside(mx, my, bx, MENU_Y + 40, bw, BUTTON_H)) {
                screen = Screen.TABLE;
                ask(0);
            } else return;
        } else if (screen == Screen.CRASH) {
            if (Draw.inside(mx, my, bx, MENU_Y, bw, BUTTON_H)) start();
            else if (Draw.inside(mx, my, bx, MENU_Y + 40, bw, BUTTON_H)) revive();
            else return;
        } else if (screen == Screen.TABLE) {
            if (my > Phone.H - 70) screen = Screen.MENU;
            else return;
        } else {
            // A tap on a side of the screen moves that way, for those who would rather not swipe.
            turn(mx < w / 3f ? -1 : mx > w * 2 / 3f ? 1 : 0, mx >= w / 3f && mx <= w * 2 / 3f ? -1 : 0);
            return;
        }
        phone.click();
    }

    @Override
    public boolean back() {
        if (screen == Screen.TABLE || screen == Screen.CRASH) {
            screen = Screen.MENU;
            return true;
        }
        return false;
    }

    // ---- drawing ----

    private static float scale(float z) {
        return K / (z + K);
    }

    private static float yAt(float z) {
        return HORIZON + (BASE - HORIZON) * scale(z);
    }

    private static int fog(int color, float z) {
        return Draw.mix(color, FOG, Math.max(0, Math.min(1, z / FAR)));
    }

    /** A box standing on the ground at that distance: sizes are as they look beside the runner. */
    private static void box(GuiGraphicsExtractor g, float cx, float z, float dx, float up, float w, float h, int color) {
        float s = scale(z);
        Draw.rect(g, cx + (dx - w / 2) * s, yAt(z) - (up + h) * s, w * s, h * s, fog(color, z));
    }

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        float dt = step();
        if (screen == Screen.RUN) advance(dt);
        int w = Phone.W;
        float cx = w / 2f;
        mine(g, cx);
        things.sort(Comparator.comparingDouble((Thing t) -> -t.z));
        boolean drawn = false;
        for (Thing t : things) {
            if (!drawn && t.z < 0) {
                runner(g, cx);
                drawn = true;
            }
            if (t.z <= FAR && t.z > -2) thing(g, cx, t);
        }
        if (!drawn) runner(g, cx);
        switch (screen) {
            case RUN -> {
                Draw.text(g, score + " m", 14, 40, 2, 0xFFFFFFFF);
                Draw.right(g, "◆ " + PhoneConfig.get().runnerEmeralds, w - 14, 42, 0xFF3DDC84);
                if (!playing()) Draw.centered(g, tr("uphone.runner.paused"), cx, 90, 0xFFFFFFFF);
            }
            case MENU -> {
                Draw.rect(g, 0, 0, w, Phone.H, 0x99000000);
                Draw.centered(g, title(), cx, 120, 2, 0xFFFFFFFF);
                Draw.centered(g, tr("uphone.runner.best", best()), cx, 160, 0xFFFFD23F);
                Draw.centered(g, "◆ " + PhoneConfig.get().runnerEmeralds, cx, 176, 0xFF3DDC84);
                Pocket.wrap(g, tr("uphone.runner.hint"), cx, 204, w - 30, 0xFFB8B8C0, true);
                Pocket.button(g, mx, my, againX(), MENU_Y, againW(), BUTTON_H, tr("uphone.runner.run"), 0xFF3DDC84, 0xFF0B2A18);
                Pocket.button(g, mx, my, againX(), MENU_Y + 40, againW(), BUTTON_H, tr("uphone.runner.table"), 0xFF3A3450, 0xFFFFFFFF);
            }
            case CRASH -> {
                if (record) EndScreen.confetti(g, party.age(), 56);
                Draw.rect(g, 0, 0, w, Phone.H, 0xC0101018);
                Draw.centered(g, tr("uphone.runner.crash"), cx, 150, 2, 0xFFFFFFFF);
                Draw.centered(g, score + " m", cx, 182, 3, 0xFFFFD23F);
                if (record) Draw.centered(g, tr("uphone.game.record"), cx, 220, 0xFF3DDC84);
                Draw.centered(g, "◆ " + PhoneConfig.get().runnerEmeralds, cx, 238, 0xFF3DDC84);
                Pocket.button(g, mx, my, againX(), MENU_Y, againW(), BUTTON_H, tr("uphone.game.again"), 0xFF3DDC84, 0xFF0B2A18);
                boolean can = PhoneConfig.get().runnerEmeralds >= price();
                Pocket.button(g, mx, my, againX(), MENU_Y + 40, againW(), BUTTON_H, tr("uphone.runner.revive", price()),
                        can ? 0xFF7440C8 : 0xFF3A3450, can ? 0xFFFFFFFF : 0xFF8E8AA0);
            }
            case TABLE -> {
                Draw.rect(g, 0, 0, w, Phone.H, 0xE0101018);
                Draw.centered(g, tr("uphone.runner.table"), cx, 40, 2, 0xFFFFFFFF);
                if (table.isEmpty()) Draw.centered(g, tr("uphone.runner.empty"), cx, 110, 0xFF8E8AA0);
                for (int i = 0; i < Math.min(20, table.size()); i++) {
                    String[] r = table.get(i);
                    float y = 70 + i * 15;
                    int ink = r[0].equalsIgnoreCase(Pocket.me()) ? 0xFF3DDC84 : 0xFFFFFFFF;
                    Draw.text(g, Draw.fit(i + 1 + ". " + r[0], w - 70), 16, y, ink);
                    Draw.right(g, r[1], w - 16, y, ink);
                }
                Pocket.button(g, mx, my, againX(), Phone.H - 56, againW(), BUTTON_H, tr("uphone.runner.back"), 0xFF3A3450, 0xFFFFFFFF);
            }
        }
    }

    /** The light at the end of the tunnel: a day and a night in 700 m, 0 noon to 1 midnight. */
    private float night() {
        float p = (0.15f + distance / 700f) % 1;
        return Math.max(0, Math.min(1, 0.5f - (float) Math.sin(p * Math.PI * 2) * 0.9f));
    }

    /**
     * Above the horizon: the mouth of the mine far ahead, lit by the sky of the hour (with the sun or the moon and
     * stars in it), and three layers of rock hanging from the roof that slide sideways with the runner, the nearest
     * the most.
     */
    private void backdrop(GuiGraphicsExtractor g, float cx) {
        float night = night(), dusk = 1 - Math.abs(2 * night - 1);
        int sky = Draw.mix(Draw.mix(0xFF6EC6FF, 0xFF0E1430, night), 0xFFE8825A, dusk * 0.5f);
        float mouthW = 76, mouthTop = HORIZON - 58, sway = -x * 4;
        float left = cx - mouthW / 2 + sway;
        Draw.roundRect(g, left - 3, mouthTop - 3, mouthW + 6, HORIZON + 7 - mouthTop, 32, 0xFF1E1914); // the timber frame
        Draw.roundRect(g, left, mouthTop, mouthW, HORIZON + 4 - mouthTop, 30, sky);
        float p = (0.15f + distance / 700f) % 1, q = (p % 0.5f) / 0.5f;
        float bx = left + 12 + (mouthW - 24) * q, by = HORIZON - 12 - 30 * (float) Math.sin(q * Math.PI);
        if (night > 0.4f) {
            for (int i = 0; i < 9; i++) {
                Draw.rect(g, left + 8 + EndScreen.unit(i, 3) * (mouthW - 16), mouthTop + 8 + EndScreen.unit(i, 4) * 34, 1.2f, 1.2f,
                        Draw.withAlpha(0xFFFFFF, Math.min(1, (night - 0.4f) * 2.5f)));
            }
        }
        if (p < 0.5f) Draw.circle(g, bx, by, 5, 0xFFFFE066);
        else Draw.circle(g, bx, by, 4.5f, 0xFFEFF3FF);
        // The nearest rock shows the most; they hang from the top edge of the screen with teeth.
        for (int layer = 0; layer < 3; layer++) {
            float roof = 10 + layer * 12, shift = x * (6 + layer * 9) + (float) Math.sin(clock * 0.9 + layer) * 1.5f;
            int rock = Draw.mix(0xFF2A2420, FOG, 0.55f - layer * 0.2f);
            Draw.rect(g, 0, 0, Phone.W, roof, rock);
            for (int i = -1; i < Phone.W / 16 + 2; i++) {
                float tx = i * 16 - shift % 16 + (layer * 5);
                float tooth = 6 + EndScreen.unit(((int) Math.floor((i * 16 - shift) / 16) + layer * 50), 9) * (12 + layer * 3);
                Draw.rect(g, tx, roof, 14, tooth * 0.55f, rock);
                Draw.rect(g, tx + 3, roof + tooth * 0.55f, 8, tooth * 0.45f, rock);
            }
        }
    }

    /** The tunnel: ground in strips coming towards the runner, walls, the tracks and the timber supports. */
    private void mine(GuiGraphicsExtractor g, float cx) {
        int w = Phone.W;
        Draw.rect(g, 0, 0, w, Phone.H, FOG);
        backdrop(g, cx);
        for (float y = HORIZON + 4; y < Phone.H; y += 3) {
            float s = (y - HORIZON) / (BASE - HORIZON), z = K / s - K, along = z + distance;
            float half = 82 * s;
            boolean dark = ((int) Math.floor(along / 3) & 1) == 0;
            Draw.rect(g, 0, y, w, 3, fog(dark ? 0xFF2A2420 : 0xFF312A25, z)); // the walls
            Draw.rect(g, cx - half, y, half * 2, 3, fog(dark ? 0xFF55504C : 0xFF5E5853, z)); // the floor
            boolean sleeper = along / 1.6f - (float) Math.floor(along / 1.6f) < 0.35f;
            for (int l = -1; l <= 1; l++) {
                float middle = cx + l * LANE * s;
                if (sleeper) Draw.rect(g, middle - 17 * s, y, 34 * s, 3, fog(0xFF6B4A2B, z));
                float rail = Math.max(0.6f, 3 * s);
                Draw.rect(g, middle - 12 * s - rail / 2, y, rail, 3, fog(0xFFB9BDC4, z));
                Draw.rect(g, middle + 12 * s - rail / 2, y, rail, 3, fog(0xFFB9BDC4, z));
            }
        }
        // Supports every ten blocks, the far ones first.
        float first = 10 - distance % 10;
        for (float z = first + 30; z >= first - 10; z -= 10) {
            if (z < -1.5f) continue;
            box(g, cx, z, -90, 0, 12, 150, 0xFF5B3D22);
            box(g, cx, z, 90, 0, 12, 150, 0xFF5B3D22);
            box(g, cx, z, 0, 150, 200, 14, 0xFF6B4A2B);
            for (int side = -1; side <= 1; side += 2) { // a torch on each
                box(g, cx, z, side * 80, 86, 4, 16, 0xFF8A6A3A);
                float flicker = (float) Math.sin(clock * 11 + z + side) * 2;
                box(g, cx, z, side * 80, 102, 8, 9 + flicker, 0xFFFFA526);
                box(g, cx, z, side * 80, 103, 4, 5, 0xFFFFF0A0);
            }
        }
    }

    private void thing(GuiGraphicsExtractor g, float cx, Thing t) {
        float at = t.lane * LANE, z = t.z;
        switch (t.kind) {
            case LAVA -> {
                box(g, cx, z, at, -3, 46, 12, 0xFF3A0E05);
                box(g, cx, z, at, -1, 40, 8, 0xFFE8590C);
                box(g, cx, z, at + 8 * (float) Math.sin(clock * 3 + t.lane), 1, 12, 4, 0xFFFFC21E);
            }
            case BEAM -> {
                box(g, cx, z, at - 21, 0, 6, 74, 0xFF4E341D);
                box(g, cx, z, at + 21, 0, 6, 74, 0xFF4E341D);
                box(g, cx, z, at, 34, 48, 36, 0xFF8A5F33);
                box(g, cx, z, at, 34, 48, 5, 0xFFE0C040); // a warning stripe: duck
                box(g, cx, z, at, 51, 48, 3, 0xFF5B3D22);
            }
            case CART -> {
                box(g, cx, z, at - 14, 0, 10, 10, 0xFF1E1E22);
                box(g, cx, z, at + 14, 0, 10, 10, 0xFF1E1E22);
                box(g, cx, z, at, 8, 44, 40, 0xFF5A5F66);
                box(g, cx, z, at, 43, 48, 7, 0xFF9AA0A8);
                box(g, cx, z, at, 50, 36, 14, 0xFF6E6A66); // heaped with ore, too high to jump
                box(g, cx, z, at - 8, 56, 10, 10, 0xFF4FE0D8);
                box(g, cx, z, at + 9, 53, 8, 8, 0xFFFFB020);
            }
            default -> {
                float size = 26 * scale(z);
                float bob = (float) Math.sin(clock * 5 + z) * 2 * scale(z);
                if (emerald == null) emerald = new ItemStack(Items.EMERALD);
                Pocket.item(g, emerald, cx + at * scale(z) - size / 2, yAt(z) - size - 14 * scale(z) + bob, size / 16);
            }
        }
    }

    /** The player's own skin from behind; limbs swing as they run. */
    private void runner(GuiGraphicsExtractor g, float cx) {
        var player = Minecraft.getInstance().player;
        if (player == null || safe > 0 && (int) (clock * 12) % 2 == 0) return; // blinking just after a revive
        Identifier skin = player.getSkin().body().texturePath();
        float px = cx + x * LANE, ground = BASE - height, p = 2;
        Draw.rect(g, px - 14, BASE - 2, 28, 4, 0x66000000);
        if (roll > 0) { // tucked in and turning
            g.pose().pushMatrix();
            g.pose().translate(px, ground - 14);
            g.pose().rotate(roll * 14);
            part(g, skin, -14, -14, 28, 28, 32, 20, 8, 12);
            part(g, skin, -8, -8, 16, 16, 24, 8, 8, 8);
            g.pose().popMatrix();
            return;
        }
        float swing = height > 0 ? 3 : (float) Math.sin(clock * speed) * 3;
        // A leg that is off the ground is seen shorter.
        part(g, skin, px - 4 * p, ground - 12 * p, 4 * p, 12 * p - 2 * Math.max(0, swing), 12, 20, 4, 12);
        part(g, skin, px, ground - 12 * p, 4 * p, 12 * p - 2 * Math.max(0, -swing), 28, 52, 4, 12);
        part(g, skin, px - 4 * p, ground - 24 * p, 8 * p, 12 * p, 32, 20, 8, 12); // the back
        part(g, skin, px - 8 * p, ground - 24 * p - swing, 4 * p, 12 * p, 44, 52, 4, 12);
        part(g, skin, px + 4 * p, ground - 24 * p + swing, 4 * p, 12 * p, 52, 20, 4, 12);
        part(g, skin, px - 4 * p, ground - 32 * p, 8 * p, 8 * p, 24, 8, 8, 8); // the head
        part(g, skin, px - 4.5f * p, ground - 32.5f * p, 9 * p, 9 * p, 56, 8, 8, 8); // and the hat over it
    }

    private static void part(GuiGraphicsExtractor g, Identifier skin, float x, float y, float w, float h, int u, int v, int rw, int rh) {
        Draw.region(g, skin, x, y, w, h, u, v, rw, rh, 64, 64, 0xFFFFFFFF);
    }
}
