package dev.vlads.uphone.apps;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.PlayerModelType;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Rail Run: along three tracks through a village, a station and a mine, seen from behind the runner, who wears the
 * player's own skin. Swipe past the trains or run over them, jump the fences and hay, roll under the gates; two
 * stumbles in a row and the creeper behind catches up. Emeralds buy the way on after a crash, and hoverboards: one is
 * stepped onto with the button, H or space, and takes one crash for the runner.
 */
public class RunnerApp extends GameApp {
    private static final int REVIVE = 20, BOARD_PRICE = 30;
    private static final float MENU_Y = 250, BUTTON_H = 32, BOARD_X = 8, BOARD_W = 58;

    private enum Screen { MENU, RUN, CRASH, TABLE }

    private RunnerCourse run = new RunnerCourse(new Random());
    private final RunnerScene scene = new RunnerScene();
    private Screen screen = Screen.MENU;
    private int revives, banked;
    private float clock;
    /** Seconds till the water beside the line is heard again, and whether it is beside the runner now. */
    private float lap;
    private boolean atWater;
    private boolean record;
    private final EndScreen party = new EndScreen();
    /** The table as the relay last sent it: "name" and result. */
    private List<String[]> table = List.of();

    public RunnerApp() {
        super("runner");
    }

    @Override
    public int background() {
        return 0xFF0B0907;
    }

    @Override
    public void open(Phone phone) {
        super.open(phone);
        Messenger.HANDLERS.put("scores", this::read);
        if (screen == Screen.TABLE) screen = Screen.MENU;
    }

    @Override
    public void lineChanged() {
        table = List.of();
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
        run = new RunnerCourse(new Random());
        revives = banked = 0;
        record = false;
        screen = Screen.RUN;
    }

    // ---- the run ----

    private void advance(float dt) {
        clock += dt;
        int what = run.advance(dt);
        PhoneConfig.get().runnerEmeralds += run.emeralds - banked;
        banked = run.emeralds;
        if ((what & RunnerCourse.PICKED) != 0) Phone.sound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.6f, 0.25f);
        if ((what & RunnerCourse.POWER) != 0) Phone.sound(SoundEvents.PLAYER_LEVELUP, 1.8f, 0.3f);
        if ((what & RunnerCourse.STUMBLED) != 0) Phone.sound(SoundEvents.CREEPER_PRIMED, 1.2f, 0.5f);
        if ((what & RunnerCourse.BROKE) != 0) Phone.sound(SoundEvents.SHIELD_BREAK.value(), 1.2f, 0.6f);
        if ((what & RunnerCourse.CRASHED) != 0) crash();
        water(dt);
    }

    /**
     * How the lake sounds: a splash as the runner comes to it, then lapping at uneven pitches while it lasts, quieter
     * from up in the air.
     */
    private void water(float dt) {
        boolean near = RunnerScene.water(run.distance, PhoneConfig.get().runnerShaders);
        float loud = 1 / (1 + run.y * 0.5f);
        if (near && !atWater) Phone.sound(SoundEvents.PLAYER_SPLASH, 1.3f, 0.2f * loud);
        atWater = near;
        lap -= dt;
        if (!near || lap > 0) return;
        float chance = EndScreen.unit((int) (run.distance * 3), 41);
        lap = 0.45f + 0.5f * chance;
        Phone.sound(chance < 0.6f ? SoundEvents.BOAT_PADDLE_WATER : SoundEvents.GENERIC_SWIM, 0.8f + 0.5f * chance,
                0.22f * loud);
    }

    private void crash() {
        screen = Screen.CRASH;
        record = record(run.score(), false) || record;
        PhoneConfig.get().save();
        ask(run.score());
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
        run.revive();
        screen = Screen.RUN;
        Phone.sound(SoundEvents.PLAYER_LEVELUP, 1.4f, 0.4f);
    }

    // ---- the hoverboard ----

    private void ride() {
        PhoneConfig cfg = PhoneConfig.get();
        if (screen != Screen.RUN || cfg.runnerBoards <= 0 || !run.ride()) return;
        cfg.runnerBoards--;
        cfg.save();
        Phone.sound(SoundEvents.ARMOR_EQUIP_ELYTRA.value(), 1.3f, 0.6f);
    }

    private void buyBoard() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.runnerEmeralds < BOARD_PRICE) return;
        cfg.runnerEmeralds -= BOARD_PRICE;
        cfg.runnerBoards++;
        cfg.save();
    }

    private static float boardY() {
        return Phone.H - 46;
    }

    // ---- controls ----

    @Override
    public boolean key(KeyEvent event) {
        if (event.key() != InputConstants.KEY_H && event.key() != InputConstants.KEY_SPACE) return super.key(event);
        ride();
        return true;
    }

    @Override
    void turn(int dx, int dy) {
        if (screen != Screen.RUN) return;
        if (dx != 0) run.side(dx);
        else if (dy < 0) {
            if (run.jump()) Phone.sound(SoundEvents.ARMOR_EQUIP_LEATHER.value(), 1.4f, 0.4f);
        } else if (dy > 0) run.duck();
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
            } else if (Draw.inside(mx, my, bx, MENU_Y + 80, bw, BUTTON_H)) {
                buyBoard();
            } else if (Draw.inside(mx, my, bx, MENU_Y + 120, bw, BUTTON_H)) {
                PhoneConfig.get().runnerShaders ^= true;
                PhoneConfig.get().save();
            } else return;
        } else if (screen == Screen.CRASH) {
            if (Draw.inside(mx, my, bx, MENU_Y, bw, BUTTON_H)) start();
            else if (Draw.inside(mx, my, bx, MENU_Y + 40, bw, BUTTON_H)) revive();
            else return;
        } else if (screen == Screen.TABLE) {
            if (my > Phone.H - 70) screen = Screen.MENU;
            else return;
        } else if (Draw.inside(mx, my, BOARD_X, boardY(), BOARD_W, 30)) {
            ride();
            return;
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

    @Override
    public void render(GuiGraphicsExtractor g, double mx, double my) {
        float dt = step();
        if (screen == Screen.RUN) advance(dt);
        else if (screen == Screen.MENU) clock += dt;
        int w = Phone.W;
        float cx = w / 2f;
        var player = Minecraft.getInstance().player;
        if (player != null) {
            var look = player.getSkin();
            scene.draw(run, clock, look.body().texturePath(), look.model() == PlayerModelType.SLIM, w, Phone.H,
                    PhoneConfig.get().runnerShaders);
            Draw.region(g, scene.id(), 0, 0, w, Phone.H, 0, 0, scene.width(), scene.height(), scene.width(), scene.height(),
                    0xFFFFFFFF);
        }
        switch (screen) {
            case RUN -> hud(g, w, cx);
            case MENU -> {
                Draw.rect(g, 0, 0, w, Phone.H, 0x99000000);
                Draw.centered(g, Draw.fit(title(), w / 2f - 6), cx, 84, 2, 0xFFFFFFFF);
                Draw.centered(g, tr("uphone.runner.best", best()), cx, 118, 0xFFFFD23F);
                Draw.centered(g, "◆ " + PhoneConfig.get().runnerEmeralds + "   " + tr("uphone.runner.boards",
                        PhoneConfig.get().runnerBoards), cx, 134, 0xFF3DDC84);
                Pocket.wrap(g, tr("uphone.runner.hint"), cx, 158, w - 30, 0xFFB8B8C0, true);
                Pocket.button(g, mx, my, againX(), MENU_Y, againW(), BUTTON_H, tr("uphone.runner.run"), 0xFF3DDC84, 0xFF0B2A18);
                Pocket.button(g, mx, my, againX(), MENU_Y + 40, againW(), BUTTON_H, tr("uphone.runner.table"), 0xFF3A3450, 0xFFFFFFFF);
                PhoneConfig cfg = PhoneConfig.get();
                boolean can = cfg.runnerEmeralds >= BOARD_PRICE;
                Pocket.button(g, mx, my, againX(), MENU_Y + 80, againW(), BUTTON_H,
                        tr("uphone.runner.board_buy", BOARD_PRICE), can ? 0xFF1E88E5 : 0xFF3A3450,
                        can ? 0xFFFFFFFF : 0xFF8E8AA0);
                Pocket.button(g, mx, my, againX(), MENU_Y + 120, againW(), BUTTON_H,
                        tr(cfg.runnerShaders ? "uphone.runner.shaders_on" : "uphone.runner.shaders_off"), 0xFF3A3450, 0xFFFFFFFF);
            }
            case CRASH -> {
                if (record) EndScreen.confetti(g, party.age(), 56);
                Draw.rect(g, 0, 0, w, Phone.H, 0xC0101018);
                Draw.centered(g, tr("uphone.runner.crash"), cx, 150, 2, 0xFFFFFFFF);
                Draw.centered(g, String.valueOf(run.score()), cx, 182, 3, 0xFFFFD23F);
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

    /** The points and emeralds over the run, what is switched on and how long it lasts, and the warning of the chase. */
    private void hud(GuiGraphicsExtractor g, int w, float cx) {
        Draw.roundRect(g, 8, 32, 84, 24, 8, 0x80000000);
        Draw.text(g, String.valueOf(run.score()), 16, 36, 2, 0xFFFFFFFF);
        String gems = "◆ " + PhoneConfig.get().runnerEmeralds;
        float wide = Draw.font().width(gems) + 14;
        Draw.roundRect(g, w - wide - 8, 36, wide, 16, 6, 0x80000000);
        Draw.right(g, gems, w - 15, 40, 0xFF3DDC84);
        float[] left = {run.magnet, run.elytra, run.boots, run.twice};
        String[] names = {"magnet", "elytra", "boots", "double"};
        float y = 62;
        for (int i = 0; i < left.length; i++) {
            if (left[i] <= 0) continue;
            String name = tr("uphone.runner." + names[i]);
            Draw.roundRect(g, 8, y, 84, 17, 6, 0x80000000);
            Draw.text(g, Draw.fit(name, 76), 12, y + 3, 0xFFFFFFFF);
            Draw.rect(g, 12, y + 13, 76 * left[i] / RunnerCourse.LASTS[RunnerCourse.MAGNET + i], 2, 0xFFFFD23F);
            y += 20;
        }
        int boards = PhoneConfig.get().runnerBoards;
        if (run.board > 0 || boards > 0) {
            Draw.roundRect(g, BOARD_X, boardY(), BOARD_W, 30, 10, run.board > 0 ? 0xE01E88E5 : 0x90000000);
            // The board itself, small: the orange deck, its lit stripe and the two thrusters.
            Draw.roundRect(g, BOARD_X + 7, boardY() + 11, 28, 7, 3.5f, 0xFFF0701E);
            Draw.rect(g, BOARD_X + 11, boardY() + 14, 20, 1, 0xFF46E0FF);
            Draw.roundRect(g, BOARD_X + 11, boardY() + 19, 6, 3, 1.5f, 0xFFFF4FD8);
            Draw.roundRect(g, BOARD_X + 25, boardY() + 19, 6, 3, 1.5f, 0xFFFF4FD8);
            Draw.text(g, String.valueOf(boards), BOARD_X + 40, boardY() + 11, 0xFFFFFFFF);
            if (run.board > 0) Draw.rect(g, BOARD_X + 8, boardY() + 25, 42 * run.board / RunnerCourse.BOARD, 2, 0xFFFFD23F);
        }
        if (run.chase > 0) Draw.centered(g, tr("uphone.runner.chase"), cx, Phone.H - 40, 0xFFFF6B5E);
        if (!playing()) Draw.centered(g, tr("uphone.runner.paused"), cx, 90, 0xFFFFFFFF);
    }

    @Override
    public void removed() {
        super.removed();
        scene.close();
    }
}
