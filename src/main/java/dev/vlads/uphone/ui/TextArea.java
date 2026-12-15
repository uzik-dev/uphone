package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import org.joml.Matrix3x2f;
import org.joml.Vector2f;

import java.util.ArrayList;
import java.util.List;

/**
 * Text over several lines with a caret that goes where it is tapped, and a selection by the mouse, Shift with the
 * arrows or Ctrl+A: arrows, Home and End, Enter, Backspace, Delete, Ctrl+C, X and V. Phone units. Scrolls itself.
 */
public final class TextArea implements Selectable {
    private static final float LINE = 11;

    private final int maxLength;
    private String value = "";
    private int caret;
    /** The other end of the selection: the same as the caret when nothing is selected. */
    private int anchor;
    /** As last drawn: from the window's units into the box's own. */
    private final Matrix3x2f back = new Matrix3x2f();
    private boolean focused;
    private float x, y, w, h, scroll;
    private boolean follow;
    public String placeholder = "";
    /** How large the letters are, 1 being the phone's own size. */
    public float scale = 1;

    /** One drawn line: the part of the text from {@code from} to {@code to}, without the line break. */
    private record Line(int from, int to) {
    }

    private List<Line> lines;
    private float linesWidth;

    public TextArea(int maxLength) {
        this.maxLength = maxLength;
    }

    public String value() {
        return value;
    }

    public void set(String v) {
        value = v.length() > maxLength ? v.substring(0, maxLength) : v;
        caret = anchor = value.length();
        scroll = 0;
        lines = null;
    }

    public boolean focused() {
        return focused;
    }

    public void focus(boolean on) {
        if (focused == on) return;
        focused = on;
        var input = Minecraft.getInstance().textInputManager();
        if (on) {
            ACTIVE[0] = this;
            input.startTextInput(this);
        } else {
            if (ACTIVE[0] == this) ACTIVE[0] = null;
            anchor = caret;
            input.stopTextInput(this);
        }
    }

    private List<Line> lines() {
        if (lines != null && linesWidth == w) return lines;
        lines = new ArrayList<>();
        linesWidth = w;
        int start = 0;
        while (true) {
            int end = value.indexOf('\n', start);
            if (end < 0) end = value.length();
            wrap(start, end);
            if (end == value.length()) return lines;
            start = end + 1;
        }
    }

    private void wrap(int from, int to) {
        while (true) {
            int fit = from;
            while (fit < to) {
                int next = value.offsetByCodePoints(fit, 1);
                if (Emoji.width(value.substring(from, next)) > w) break;
                fit = next;
            }
            if (fit >= to || fit == from) {
                lines.add(new Line(from, to));
                return;
            }
            int space = value.lastIndexOf(' ', fit - 1);
            int cut = space > from ? space + 1 : fit;
            lines.add(new Line(from, cut));
            from = cut;
        }
    }

    private int lineOfCaret() {
        List<Line> all = lines();
        for (int i = all.size() - 1; i >= 0; i--) if (caret >= all.get(i).from) return i;
        return 0;
    }

    public void render(GuiGraphicsExtractor g, float x, float y, float w, float h, int ink, int placeholderInk) {
        this.x = x;
        this.y = y;
        // Larger letters: the box is laid out smaller and drawn scaled up from its corner.
        w /= scale;
        h /= scale;
        this.w = w;
        this.h = h;
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(scale, scale);
        g.pose().translate(-x, -y);
        back.set(g.pose()).invert();
        List<Line> all = lines();
        if (follow) {
            follow = false;
            float at = lineOfCaret() * LINE;
            scroll = Math.max(Math.min(scroll, at), at + LINE - h);
        }
        scroll = Math.max(0, Math.min(scroll, all.size() * LINE - h));
        Draw.clip(g, Math.round(x), Math.round(y - 2), Math.round(x + w + 2), Math.round(y + h));
        if (value.isEmpty() && !placeholder.isEmpty()) Draw.text(g, Draw.fit(placeholder, w), x, y, placeholderInk);
        for (int i = 0; i < all.size(); i++) {
            float ly = y + i * LINE - scroll;
            if (ly < y - LINE || ly > y + h) continue;
            Line line = all.get(i);
            int from = Math.max(line.from, Math.min(anchor, caret)), to = Math.min(line.to, Math.max(anchor, caret));
            if (focused && from < to) {
                float left = Emoji.width(value.substring(line.from, from));
                Draw.rect(g, x + left, ly - 1.5f, Emoji.width(value.substring(line.from, to)) - left, LINE, 0x66FFB800);
            }
            Emoji.draw(g, value.substring(line.from, line.to), x, ly, ink);
        }
        if (focused && anchor == caret && System.currentTimeMillis() / 500 % 2 == 0) {
            int i = lineOfCaret();
            Line line = all.get(i);
            float cx = x + Emoji.width(value.substring(line.from, Math.min(caret, line.to))) + 0.5f;
            Draw.rect(g, cx, y + i * LINE - scroll - 1, 1, 10, 0xFFFFB800);
        }
        g.disableScissor();
        g.pose().popMatrix();
    }

    /** Puts the caret at the tapped letter; false when the tap was outside. */
    public boolean click(double mx, double my) {
        mx = x + (mx - x) / scale;
        my = y + (my - y) / scale;
        if (!Draw.inside(mx, my, x - 4, y - 4, w + 8, h + 8)) return false;
        caret = anchor = under(mx, my);
        focus(true);
        return true;
    }

    /** The position in the text nearest to a point of the box. */
    private int under(double mx, double my) {
        List<Line> all = lines();
        int i = Math.max(0, Math.min(all.size() - 1, (int) ((my - y + scroll) / LINE)));
        return at(all.get(i), (float) (mx - x));
    }

    @Override
    public boolean press(double gx, double gy, boolean twice) {
        Vector2f p = back.transformPosition(new Vector2f((float) gx, (float) gy));
        if (!focused || !Draw.inside(p.x, p.y, x - 4, y - 4, w + 8, h + 8)) return false;
        if (twice) {
            anchor = 0;
            caret = value.length();
        } else {
            caret = anchor = under(p.x, p.y);
        }
        return true;
    }

    @Override
    public void dragTo(double gx, double gy) {
        Vector2f p = back.transformPosition(new Vector2f((float) gx, (float) gy));
        caret = under(p.x, p.y);
        follow = true;
    }

    /** Takes the selection out of the text; false when there was none. */
    private boolean cut() {
        if (anchor == caret) return false;
        int from = Math.min(anchor, caret);
        value = value.substring(0, from) + value.substring(Math.max(anchor, caret));
        caret = anchor = from;
        changed();
        return true;
    }

    /** The position in a line nearest to {@code px} from its left. */
    private int at(Line line, float px) {
        int i = line.from;
        while (i < line.to) {
            int next = value.offsetByCodePoints(i, 1);
            float mid = (Emoji.width(value.substring(line.from, i)) + Emoji.width(value.substring(line.from, next))) / 2f;
            if (mid > px) break;
            i = next;
        }
        return i;
    }

    public void scroll(double amount) {
        scroll -= (float) amount * LINE * 2;
    }

    /** Where Ctrl+Backspace cuts from: the start of the word before the caret, never past a line break. */
    private int wordStart() {
        int from = caret;
        if (value.charAt(from - 1) == '\n') return from - 1;
        while (from > 0 && value.charAt(from - 1) == ' ') from--;
        while (from > 0 && value.charAt(from - 1) != ' ' && value.charAt(from - 1) != '\n') from--;
        return from;
    }

    private void insert(String s) {
        cut();
        int room = maxLength - value.length();
        if (s.length() > room) {
            int end = Math.max(0, room);
            if (end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--; // never half of a letter
            s = s.substring(0, end);
        }
        value = value.substring(0, caret) + s + value.substring(caret);
        caret += s.length();
        anchor = caret;
        changed();
    }

    private void changed() {
        lines = null;
        follow = true;
    }

    public boolean chr(CharacterEvent event) {
        if (!focused || !event.isAllowedChatCharacter()) return false;
        insert(event.codepointAsString());
        dev.vlads.uphone.audio.KeySounds.typed(event.codepoint());
        return true;
    }

    public boolean key(KeyEvent event) {
        if (!focused) return false;
        boolean ctrl = event.hasControlDown(), shift = event.hasShiftDown();
        int key = event.key();
        var keyboard = Minecraft.getInstance().keyboardHandler;
        boolean moved = false;
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            insert("\n");
            dev.vlads.uphone.audio.KeySounds.entered();
        } else if (key == InputConstants.KEY_BACKSPACE) {
            if (!cut() && caret > 0) {
                anchor = ctrl ? wordStart() : value.offsetByCodePoints(caret, -1);
                cut();
                dev.vlads.uphone.audio.KeySounds.deleted();
            }
        } else if (key == InputConstants.KEY_DELETE) {
            if (!cut() && caret < value.length()) {
                anchor = value.offsetByCodePoints(caret, 1);
                cut();
            }
        } else if (key == InputConstants.KEY_LEFT) {
            if (caret > 0) caret = value.offsetByCodePoints(caret, -1);
            moved = true;
        } else if (key == InputConstants.KEY_RIGHT) {
            if (caret < value.length()) caret = value.offsetByCodePoints(caret, 1);
            moved = true;
        } else if (key == InputConstants.KEY_UP || key == InputConstants.KEY_DOWN) {
            List<Line> all = lines();
            int i = lineOfCaret(), to = i + (key == InputConstants.KEY_UP ? -1 : 1);
            if (to >= 0 && to < all.size()) {
                caret = at(all.get(to), Emoji.width(value.substring(all.get(i).from, Math.min(caret, all.get(i).to))));
            }
            moved = true;
        } else if (key == InputConstants.KEY_HOME) {
            caret = lines().get(lineOfCaret()).from;
            moved = true;
        } else if (key == InputConstants.KEY_END) {
            caret = lines().get(lineOfCaret()).to;
            moved = true;
        } else if (ctrl && key == InputConstants.KEY_A) {
            anchor = 0;
            caret = value.length();
        } else if (ctrl && (key == InputConstants.KEY_C || key == InputConstants.KEY_X)) {
            if (anchor != caret) keyboard.setClipboard(value.substring(Math.min(anchor, caret), Math.max(anchor, caret)));
            if (key == InputConstants.KEY_X) cut();
        } else if (ctrl && key == InputConstants.KEY_V) {
            insert(keyboard.getClipboard().replace("\r", "").replace('\t', ' '));
        } else {
            return key != InputConstants.KEY_ESCAPE; // plain typing keys must not reach the phone
        }
        if (moved) {
            follow = true;
            if (!shift) anchor = caret;
        }
        return true;
    }
}
