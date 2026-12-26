package dev.vlads.uphone.compat.mc;

import com.mojang.blaze3d.platform.TextInputManager;

import java.util.HashSet;
import java.util.Set;

/**
 * Text input (the IME) has one switch on 26.2. It goes off only when the last of the phone's fields that asked for it
 * lets go, so that one field losing the focus does not switch it off under another.
 */
public final class TextInput {
    private static final Set<Object> OWNERS = new HashSet<>();

    private TextInput() {
    }

    public static void start(TextInputManager input, Object owner) {
        OWNERS.add(owner);
        input.startTextInput();
    }

    public static void stop(TextInputManager input, Object owner) {
        if (OWNERS.remove(owner) && OWNERS.isEmpty()) input.stopTextInput();
    }
}
