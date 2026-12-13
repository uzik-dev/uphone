package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.Minecraft;

/** Push-to-talk: the key held, for calls and for speaking on one's own radio. */
public final class Talk {
    private static volatile boolean held;

    private Talk() {
    }

    /** Every client tick. With the phone being touched the game's key states stand still, so the key is read itself. */
    public static void tick(Minecraft mc) {
        boolean down = false;
        var screen = mc.gui.screen();
        if (mc.player != null && (screen == null || screen instanceof PhoneInputScreen && !Phone.INSTANCE.typing())) {
            InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(UPhone.talkKey);
            down = key.getType() == InputConstants.Type.KEYBOARD && key.getValue() > 0
                    ? InputConstants.isKeyDown(key.getValue()) : UPhone.talkKey.isDown();
        }
        held = down;
    }

    public static boolean held() {
        return held;
    }

    /** Whether the microphone is let through in a call now. Any thread. */
    public static boolean open() {
        return held || !PhoneConfig.get().pushToTalk;
    }

    public static String keyName() {
        return UPhone.talkKey.getTranslatedKeyMessage().getString();
    }
}
