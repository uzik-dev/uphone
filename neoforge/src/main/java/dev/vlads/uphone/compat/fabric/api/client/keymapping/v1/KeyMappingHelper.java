package dev.vlads.uphone.compat.fabric.api.client.keymapping.v1;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;

import java.util.ArrayList;
import java.util.List;

public final class KeyMappingHelper {
    public static final List<KeyMapping> ALL = new ArrayList<>();

    public static KeyMapping registerKeyMapping(KeyMapping key) {
        ALL.add(key);
        return key;
    }

    public static InputConstants.Key getBoundKeyOf(KeyMapping key) {
        return key.getKey();
    }
}
