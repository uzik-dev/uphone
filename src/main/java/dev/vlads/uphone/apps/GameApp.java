package dev.vlads.uphone.apps;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.net.Calls;
import dev.vlads.uphone.ui.Draw;
import dev.vlads.uphone.ui.Phone;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

/** A small game: its best result, swipes and arrow keys, and a pause whenever the player is not at the phone. */
abstract class GameApp extends App {
    private static final float AGAIN_Y = 250;
    private double fromX, fromY;
    private boolean swiping;
    private long last;

    GameApp(String id) {
        super(id);
    }

    @Override
    public boolean dark() {
        return true;
    }

    /** The cursor is on the phone and the game is in front: time may run. */
    boolean playing() {
        return phone != null && phone.app() == this && phone.touching() && !phone.locked() && !phone.switching()
                && Calls.state != Calls.State.INCOMING; // a ringing call pauses it, as on a phone
    }

    /** For games that move on every frame: seconds since the last one, 0 while the game is paused. */
    float step() {
        long now = System.nanoTime();
        float dt = last == 0 ? 0 : Math.min(0.05f, (now - last) / 1e9f);
        last = now;
        return playing() ? dt : 0;
    }

    int best() {
        return PhoneConfig.get().best.getOrDefault(id, 0);
    }

    /** Keeps the result if it beats the best one; {@code lower} for times. True when it did. */
    boolean record(int result, boolean lower) {
        int best = best();
        if (result <= 0 || best > 0 && (lower ? result >= best : result <= best)) return false;
        PhoneConfig.get().best.put(id, result);
        PhoneConfig.get().save();
        return true;
    }

    /** A swipe or an arrow key: one of dx, dy is -1 or 1. */
    void turn(int dx, int dy) {
    }

    /** A press that did not become a swipe. */
    void tap(double mx, double my) {
    }

    @Override
    public boolean click(double mx, double my) {
        fromX = mx;
        fromY = my;
        swiping = true;
        return true;
    }

    @Override
    public void drag(double mx, double my) {
        if (!swiping) return;
        double dx = mx - fromX, dy = my - fromY;
        if (Math.max(Math.abs(dx), Math.abs(dy)) < 14) return;
        swiping = false;
        if (Math.abs(dx) > Math.abs(dy)) turn((int) Math.signum(dx), 0);
        else turn(0, (int) Math.signum(dy));
    }

    /** The mouse-up will not come, or belongs to the click that opened the game. */
    @Override
    public void unfocus() {
        swiping = false;
    }

    @Override
    public void release(double mx, double my) {
        if (swiping) tap(mx, my);
        swiping = false;
    }

    @Override
    public boolean key(KeyEvent event) {
        switch (event.key()) {
            case InputConstants.KEY_UP -> turn(0, -1);
            case InputConstants.KEY_DOWN -> turn(0, 1);
            case InputConstants.KEY_LEFT -> turn(-1, 0);
            case InputConstants.KEY_RIGHT -> turn(1, 0);
            default -> {
                return false;
            }
        }
        return true;
    }

    /** The name at the top and, under it, the score and the best one. */
    void header(GuiGraphicsExtractor g, String score, String best) {
        Draw.centered(g, title(), Phone.W / 2f, 40, 2, 0xFFFFFFFF);
        Draw.text(g, score, 14, 64, 0xFFFFFFFF);
        Draw.right(g, best, Phone.W - 14, 64, 0xFFFFD23F);
    }

    /** The card over a finished game, with the button to start another. */
    void over(GuiGraphicsExtractor g, double mx, double my, String title, String result, boolean record) {
        int w = Phone.W;
        Draw.rect(g, 0, 0, w, Phone.H, 0xC0101018);
        Draw.centered(g, title, w / 2f, 150, 2, 0xFFFFFFFF);
        Draw.centered(g, result, w / 2f, 182, 3, 0xFFFFD23F);
        if (record) Draw.centered(g, tr("uphone.game.record"), w / 2f, 220, 0xFF3DDC84);
        Draw.roundRect(g, 45, AGAIN_Y, w - 90, 32, 16, onAgain(mx, my) ? 0xFF55E89A : 0xFF3DDC84);
        Draw.centered(g, tr("uphone.game.again"), w / 2f, AGAIN_Y + 12, 0xFF0B2A18);
    }

    boolean onAgain(double mx, double my) {
        return Draw.inside(mx, my, 45, AGAIN_Y, Phone.W - 90, 32);
    }
}
