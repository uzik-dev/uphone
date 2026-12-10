package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/**
 * A one-line text box drawn in phone units. Typing goes to the end; Backspace, Ctrl+V and Ctrl+Backspace work.
 * While focused it asks the game for text input (26.3 runs on SDL, which only sends typed characters then).
 */
public final class TextField {
    private final int maxLength;
    private String value = "";
    private boolean focused;
    public String placeholder = "";

    public TextField(int maxLength) {
        this.maxLength = maxLength;
    }

    public String value() {
        return value;
    }

    public void set(String v) {
        value = v.length() > maxLength ? v.substring(0, maxLength) : v;
    }

    public boolean focused() {
        return focused;
    }

    public void focus(boolean on) {
        if (focused == on) return;
        focused = on;
        var input = Minecraft.getInstance().textInputManager();
        if (on) input.startTextInput(this);
        else input.stopTextInput(this);
    }

    public void render(GuiGraphicsExtractor g, float x, float y, float w, int textColor, int placeholderColor) {
        String shown = value;
        // Keep the end of the text (where the caret is) in view.
        while (!shown.isEmpty() && Emoji.width(shown) > w - 4) shown = shown.substring(Character.charCount(shown.codePointAt(0)));
        if (value.isEmpty() && !placeholder.isEmpty()) Draw.text(g, Draw.fit(placeholder, w), x, y, placeholderColor);
        else Emoji.draw(g, shown, x, y, textColor);
        if (focused && (System.currentTimeMillis() / 500) % 2 == 0) {
            float cx = x + (value.isEmpty() ? 0 : Emoji.width(shown)) + 0.5f;
            Draw.rect(g, cx, y - 1, 1, 10, 0xFF0A84FF);
        }
    }

    /** Adds at the end, if it fits whole. */
    public void insert(String s) {
        if (value.length() + s.length() <= maxLength) value += s;
    }

    public boolean chr(CharacterEvent event) {
        if (!focused || !event.isAllowedChatCharacter()) return false;
        set(value + event.codepointAsString());
        return true;
    }

    /** Returns true when the key was used. Enter is left to the caller. */
    public boolean key(KeyEvent event) {
        if (!focused) return false;
        boolean ctrl = event.hasControlDown();
        if (event.key() == InputConstants.KEY_BACKSPACE) {
            if (ctrl) {
                String t = value.stripTrailing();
                int cut = t.lastIndexOf(' ');
                value = cut < 0 ? "" : t.substring(0, cut + 1);
            } else if (!value.isEmpty()) {
                value = value.substring(0, value.offsetByCodePoints(value.length(), -1));
            }
            return true;
        }
        if (ctrl && event.key() == InputConstants.KEY_V) {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll("[\\r\\n\\t]+", " ");
            set(value + clip);
            return true;
        }
        if (ctrl && event.key() == InputConstants.KEY_A) {
            return true;
        }
        // Swallow plain typing keys so they do not reach the phone (for example the key that puts it away).
        return event.key() != InputConstants.KEY_ESCAPE && event.key() != InputConstants.KEY_RETURN;
    }
}
