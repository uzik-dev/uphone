package dev.vlads.uphone.compat.mc;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

/** Whether a key is held: 26.2 asks the window. */
public final class Keys {
    private Keys() {
    }

    public static boolean isKeyDown(int key) {
        // An unbound mapping is -1, which GLFW takes as an error.
        return key > 0 && InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), key);
    }
}
