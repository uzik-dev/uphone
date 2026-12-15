package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;

/**
 * A one-line text box drawn in phone units, with a caret and a selection: the mouse, Shift with the arrows, Ctrl+A,
 * Ctrl+C, Ctrl+X and Ctrl+V work as they usually do. While focused it asks the game for text input (26.3 runs on SDL,
 * which only sends typed characters then).
 */
public final class TextField implements Selectable {
    private final int maxLength;
    private String value = "";
    /** Where typing goes, and the other end of the selection: the same when nothing is selected. */
    private int caret, anchor;
    /** The first letter in view, for text wider than the box. */
    private int first;
    private boolean focused;
    /** All selected and not drawn since: a press still under way is the one that asked for it, and leaves it. */
    private boolean justSelected;
    public String placeholder = "";
    /** As last drawn: from the window's units into the box's own. */
    private final Matrix3x2f back = new Matrix3x2f();
    private float x, y, w;

    public TextField(int maxLength) {
        this.maxLength = maxLength;
    }

    public String value() {
        return value;
    }

    public void set(String v) {
        String fit = v.length() > maxLength ? v.substring(0, maxLength) : v;
        if (fit.equals(value)) return;
        value = fit;
        caret = anchor = value.length();
        first = 0;
    }

    public boolean focused() {
        return focused;
    }

    public void selectAll() {
        anchor = 0;
        caret = value.length();
        justSelected = true;
    }

    public void focus(boolean on) {
        if (focused == on) return;
        focused = on;
        var input = Minecraft.getInstance().textInputManager();
        if (on) {
            ACTIVE[0] = this;
            caret = anchor = value.length();
            input.startTextInput(this);
        } else {
            if (ACTIVE[0] == this) ACTIVE[0] = null;
            anchor = caret;
            input.stopTextInput(this);
        }
    }

    public void render(GuiGraphicsExtractor g, float x, float y, float w, int textColor, int placeholderColor) {
        this.x = x;
        this.y = y;
        this.w = w;
        justSelected = false;
        back.set(g.pose()).invert();
        if (!focused) caret = anchor = value.length(); // not typed in: the end of the text is in view
        // Keep the caret in view.
        first = Math.min(first, caret);
        while (first < caret && Emoji.width(value.substring(first, caret)) > w - 4) first = value.offsetByCodePoints(first, 1);
        while (first > 0 && Emoji.width(value.substring(value.offsetByCodePoints(first, -1))) <= w - 4) {
            first = value.offsetByCodePoints(first, -1);
        }
        String shown = value.substring(first);
        while (!shown.isEmpty() && Emoji.width(shown) > w - 2) shown = shown.substring(0, shown.offsetByCodePoints(shown.length(), -1));
        if (focused && anchor != caret) {
            float from = Math.min(w, Emoji.width(value.substring(first, Math.max(first, Math.min(anchor, caret)))));
            float to = Math.min(w, Emoji.width(value.substring(first, Math.max(first, Math.max(anchor, caret)))));
            Draw.rect(g, x + from, y - 1.5f, to - from, 11, 0x660A84FF);
        }
        if (value.isEmpty() && !placeholder.isEmpty()) Draw.text(g, Draw.fit(placeholder, w), x, y, placeholderColor);
        else Emoji.draw(g, shown, x, y, textColor);
        if (focused && anchor == caret && (System.currentTimeMillis() / 500) % 2 == 0) {
            float cx = x + Emoji.width(value.substring(first, caret)) + 0.5f;
            Draw.rect(g, cx, y - 1, 1, 10, 0xFF0A84FF);
        }
    }

    /** The position nearest to {@code px} from the box's left. */
    private int at(float px) {
        int i = first;
        while (i < value.length()) {
            int next = value.offsetByCodePoints(i, 1);
            float mid = (Emoji.width(value.substring(first, i)) + Emoji.width(value.substring(first, next))) / 2f;
            if (mid > px) break;
            i = next;
        }
        return i;
    }

    private Vector2f local(double gx, double gy) {
        return back.transformPosition(new Vector2f((float) gx, (float) gy));
    }

    @Override
    public boolean press(double gx, double gy, boolean twice) {
        Vector2f p = local(gx, gy);
        if (!focused || justSelected || !Draw.inside(p.x, p.y, x - 8, y - 7, w + 16, 22)) return false;
        if (twice) {
            anchor = 0;
            caret = value.length();
        } else {
            caret = anchor = at(p.x - x);
        }
        return true;
    }

    @Override
    public void dragTo(double gx, double gy) {
        float px = local(gx, gy).x - x;
        if (px < 0 && first > 0) first = value.offsetByCodePoints(first, -1); // dragging past an end scrolls
        caret = px > w && caret < value.length() ? value.offsetByCodePoints(caret, 1) : at(px);
    }

    private String selected() {
        return value.substring(Math.min(anchor, caret), Math.max(anchor, caret));
    }

    /** Puts {@code s} in place of the selection, as much of it as there is room for. */
    private void replace(String s) {
        int from = Math.min(anchor, caret), to = Math.max(anchor, caret);
        int room = maxLength - (value.length() - (to - from));
        if (s.length() > room) {
            int end = Math.max(0, room);
            if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--; // never half of a letter
            s = s.substring(0, end);
        }
        value = value.substring(0, from) + s + value.substring(to);
        caret = anchor = from + s.length();
        first = Math.min(first, value.length());
    }

    /** Puts it at the caret, if it fits whole. */
    public void insert(String s) {
        if (value.length() - selected().length() + s.length() <= maxLength) replace(s);
    }

    public boolean chr(CharacterEvent event) {
        if (!focused || !event.isAllowedChatCharacter()) return false;
        insert(event.codepointAsString());
        dev.vlads.uphone.audio.KeySounds.typed(event.codepoint());
        return true;
    }

    /** Where Ctrl+Backspace cuts from: the start of the word before the caret. */
    private int wordStart() {
        int from = caret;
        while (from > 0 && value.charAt(from - 1) == ' ') from--;
        while (from > 0 && value.charAt(from - 1) != ' ') from--;
        return from;
    }

    private void move(int to, boolean selecting) {
        caret = to;
        if (!selecting) anchor = to;
    }

    /** Returns true when the key was used. Enter is left to the caller. */
    public boolean key(KeyEvent event) {
        if (!focused) return false;
        boolean ctrl = event.hasControlDown(), shift = event.hasShiftDown();
        int key = event.key();
        var keyboard = Minecraft.getInstance().keyboardHandler;
        if (key == InputConstants.KEY_BACKSPACE) {
            if (anchor == caret && caret > 0) anchor = ctrl ? wordStart() : value.offsetByCodePoints(caret, -1);
            if (anchor != caret) dev.vlads.uphone.audio.KeySounds.deleted();
            replace("");
        } else if (key == InputConstants.KEY_DELETE) {
            if (anchor == caret && caret < value.length()) anchor = value.offsetByCodePoints(caret, 1);
            replace("");
        } else if (key == InputConstants.KEY_LEFT) {
            if (!shift && anchor != caret) move(Math.min(anchor, caret), false);
            else if (caret > 0) move(value.offsetByCodePoints(caret, -1), shift);
        } else if (key == InputConstants.KEY_RIGHT) {
            if (!shift && anchor != caret) move(Math.max(anchor, caret), false);
            else if (caret < value.length()) move(value.offsetByCodePoints(caret, 1), shift);
        } else if (key == InputConstants.KEY_HOME) {
            move(0, shift);
        } else if (key == InputConstants.KEY_END) {
            move(value.length(), shift);
        } else if (ctrl && key == InputConstants.KEY_A) {
            anchor = 0;
            caret = value.length();
        } else if (ctrl && (key == InputConstants.KEY_C || key == InputConstants.KEY_X)) {
            if (anchor != caret) keyboard.setClipboard(selected());
            if (key == InputConstants.KEY_X) replace("");
        } else if (ctrl && key == InputConstants.KEY_V) {
            replace(keyboard.getClipboard().replaceAll("[\\r\\n\\t]+", " "));
        } else {
            // Swallow plain typing keys so they do not reach the phone (for example the key that puts it away).
            return key != InputConstants.KEY_ESCAPE && key != InputConstants.KEY_RETURN;
        }
        return true;
    }
}
