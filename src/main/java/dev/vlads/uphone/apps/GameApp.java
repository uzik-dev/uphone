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
    static final float AGAIN_Y = 250;
    /** How long a game stands still after the width of the screen changes. */
    private static final long RESIZE_HOLD_MS = 1200;
    private final EndScreen end = new EndScreen();
    private double fromX, fromY;
    private boolean swiping;
    private long last, resume;
    private int width;

    GameApp(String id) {
        super(id);
    }

    @Override
    public boolean dark() {
        return true;
    }

    /** The cursor is on the phone and the game is in front: time may run. */
    boolean playing() {
        if (phone == null || phone.app() != this) return false;
        // The Duo folding or unfolding: time waits, so that nothing is lost while the screen changes.
        if (Phone.W != width) {
            if (width != 0) resume = System.currentTimeMillis() + RESIZE_HOLD_MS;
            width = Phone.W;
        }
        return phone.touching() && !phone.locked() && !phone.switching()
                && !Calls.ringing() // a ringing call pauses it, as on a phone
                && System.currentTimeMillis() >= resume;
    }

    /** Games that move on frames only watch the width here too, as the Duo can change it between two of them. */
    @Override
    public void backgroundTick() {
        playing();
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

    /** The press became something else (a drag of a card, say): no tap will follow it. */
    void cancelSwipe() {
        swiping = false;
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

    /** The card over a finished game, with the button to start another; confetti on a new record. */
    void over(GuiGraphicsExtractor g, double mx, double my, String title, String result, boolean record) {
        over(g, mx, my, title, result, record, false);
    }

    /** The same; {@code win} lets the confetti fall for a won game too. The best result is a number. */
    void over(GuiGraphicsExtractor g, double mx, double my, String title, String result, boolean record, boolean win) {
        over(g, mx, my, title, result, record, win, best() > 0 ? tr("uphone.game.best", best()) : null);
    }

    /** The same with the best result as a line (a time, say), or null for none. */
    void over(GuiGraphicsExtractor g, double mx, double my, String title, String result, boolean record, boolean win,
              String bestLine) {
        end.draw(g, mx, my, title, result, bestLine, record, record || win);
    }

    boolean onAgain(double mx, double my) {
        return Draw.inside(mx, my, againX(), AGAIN_Y, againW(), 32);
    }

    /** The button to start another stays a button on a wide screen, in the middle. */
    static float againW() {
        return Math.min(Phone.W - 90, 210);
    }

    static float againX() {
        return (Phone.W - againW()) / 2;
    }
}
