package dev.vlads.uphone.ui;

import dev.vlads.uphone.PhoneConfig;
import dev.vlads.uphone.UPhone;
import dev.vlads.uphone.net.Shop;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Locale;

/**
 * Headphones: put on, they are on the head for everyone who runs the mod to see, and the phone's music is for their
 * wearer alone; taken off, it plays from the speaker for those near. The wired pair is
 * every player's; the wireless ones are bought. Models and pictures are made by tools/make_charms.py. Their places in this
 * list are what is saved and sold, so new ones go at the end.
 */
public enum Buds {
    NONE, WIRED, UPODS_PRO2, UPODS_MAX, BUDS3, GOOZLE_BUDS, UPODS;

    /** The name of its files. */
    public String file() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** What the shop sells it as. */
    public String item() {
        return "e" + ordinal();
    }

    public Identifier picture(boolean small) {
        return UPhone.id("textures/buds/" + file() + (small ? "_small" : "") + ".png");
    }

    public static Buds of(int number) {
        return number > 0 && number < values().length ? values()[number] : NONE;
    }

    /** The pair this player has chosen; one that is not theirs gives way to the free one. */
    public static Buds own() {
        Buds chosen = of(PhoneConfig.get().buds);
        return chosen != NONE && Shop.wearable(chosen.item()) ? chosen : WIRED;
    }

    /** What is on the own head now. */
    public static Buds worn() {
        return PhoneConfig.get().headphones ? own() : NONE;
    }

    /** Puts the chosen pair on or takes it off, and says what that does to the music. */
    public static void wear(boolean on) {
        PhoneConfig cfg = PhoneConfig.get();
        if (on && own() != WIRED && !cfg.bluetooth) { // wireless ones need Bluetooth
            Minecraft.getInstance().gui.hud.setOverlayMessage(Component.translatable("uphone.buds.no_bluetooth"), false);
            return;
        }
        cfg.headphones = on;
        cfg.save();
        Minecraft.getInstance().gui.hud.setOverlayMessage(Component.translatable(on ? "uphone.buds.on_hint" : "uphone.buds.off_hint"), false);
    }

    /** Bluetooth was switched off: wireless headphones go off the head, the wired pair stays. */
    public static void bluetoothOff() {
        PhoneConfig cfg = PhoneConfig.get();
        if (cfg.headphones && own() != WIRED) {
            cfg.headphones = false;
            cfg.save();
            Minecraft.getInstance().gui.hud.setOverlayMessage(Component.translatable("uphone.buds.off_hint"), false);
        }
    }
}
