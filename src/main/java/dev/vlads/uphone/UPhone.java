package dev.vlads.uphone;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.net.Messenger;
import dev.vlads.uphone.net.Relay;
import dev.vlads.uphone.ui.Banner;
import dev.vlads.uphone.ui.Phone;
import dev.vlads.uphone.ui.PhoneItemRenderer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.renderer.special.SpecialModelRenderers;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class UPhone implements ClientModInitializer {
    public static final String MOD_ID = "uphone";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);
    public static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(id("phone"));
    /** Takes the phone out of the pocket and puts it back. */
    private static int lookTicks;
    public static KeyMapping openKey;
    /** Frees the mouse as a cursor on the phone (and gives the camera back). */
    public static KeyMapping touchKey;
    /** Sticks the phone on the wall that is looked at, or takes it down again. */
    public static KeyMapping mountKey;
    public static KeyMapping lockKey;
    /** Opens and shuts the Duo. */
    public static KeyMapping foldKey;
    /** Puts the headphones on and takes them off. */
    public static KeyMapping budsKey;
    /** Takes the watch out to look at and puts it away. */
    public static KeyMapping watchKey;
    /** Held to be heard: in a call with push-to-talk on, and on one's own radio. */
    public static KeyMapping talkKey;
    /** The volume buttons on the side of the phone. */
    public static KeyMapping louderKey, quieterKey;

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }

    @Override
    public void onInitializeClient() {
        dev.vlads.uphone.net.Updater.init(); // an update staged last time is armed again
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("plasmovoice")) {
            try {
                dev.vlads.uphone.net.PlasmoTap.init(); // the voices of others in a video, as with Simple Voice Chat
            } catch (Throwable e) {
                LOG.warn("Plasmo Voice was found but could not be used", e);
            }
        }
        openKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.open", InputConstants.KEY_Y, CATEGORY));
        touchKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.touch", InputConstants.KEY_LALT, CATEGORY));
        mountKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.mount", InputConstants.KEY_G, CATEGORY));
        lockKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.lock", InputConstants.KEY_J, CATEGORY));
        foldKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.fold", InputConstants.KEY_K, CATEGORY));
        budsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.buds", InputConstants.KEY_H, CATEGORY));
        watchKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.watch", InputConstants.KEY_U, CATEGORY));
        talkKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.talk", InputConstants.KEY_B, CATEGORY));
        louderKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.louder", InputConstants.KEY_EQUALS, CATEGORY));
        quieterKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.uphone.quieter", InputConstants.KEY_MINUS, CATEGORY));
        SpecialModelRenderers.ID_MAPPER.put(id("phone"), PhoneItemRenderer.Unbaked.MAP_CODEC);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("phone"), Phone::hud); // chat stays readable
        HudElementRegistry.addLast(id("phone_touch"), Phone::hudTouch);
        // While the screen is shown in a call, the game's chat would be in the picture wherever it crosses the phone.
        HudElementRegistry.replaceElement(VanillaHudElements.CHAT, chat -> (g, delta) -> {
            if (!dev.vlads.uphone.net.CallMedia.showingScreen()) chat.extractRenderState(g, delta);
        });
        HudElementRegistry.addLast(id("banner"), Banner::hud);
        HudElementRegistry.addLast(id("flight"), dev.vlads.uphone.apps.FlightAssist::hud);
        HudElementRegistry.addLast(id("waypoint"), dev.vlads.uphone.ui.Waypoint::hud);
        net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof net.minecraft.client.renderer.entity.player.AvatarRenderer<?> avatar) {
                helper.register(new dev.vlads.uphone.ui.PhoneEarLayer(avatar));
                helper.register(new dev.vlads.uphone.ui.BudsLayer(avatar));
            }
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, id("watch"), dev.vlads.uphone.ui.Watch::hud);
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(
                mc -> {
                    dev.vlads.uphone.ui.Battery.flush(); // the charge is not written down every tick
                    dev.vlads.uphone.net.SvcCall.stop();
                });
        Messenger.onIncoming = Banner::incoming;
        Messenger.onMention = Banner::mentioned;
        dev.vlads.uphone.net.GameLink.init();
        dev.vlads.uphone.net.Calls.init();
        dev.vlads.uphone.net.Avatars.init();
        dev.vlads.uphone.net.Shop.init();
        dev.vlads.uphone.net.Numbers.init();
        dev.vlads.uphone.net.Broadcast.init();
        dev.vlads.uphone.net.Loud.init();
        dev.vlads.uphone.net.Attachments.init();
        dev.vlads.uphone.net.Locations.init();
        dev.vlads.uphone.net.Stashes.init();
        dev.vlads.uphone.net.SkinShop.init();
        dev.vlads.uphone.ui.SkinTryOn.init();
        dev.vlads.uphone.net.Dark.init();
        dev.vlads.uphone.net.Radio.init();
        dev.vlads.uphone.apps.Stock.init();
        dev.vlads.uphone.apps.VillagersApp.init();
        dev.vlads.uphone.apps.HomeShare.init();
        dev.vlads.uphone.apps.DeviceShare.init();
        dev.vlads.uphone.apps.PopShare.init();
        HudElementRegistry.addLast(id("popsocket"), dev.vlads.uphone.ui.PopFilm::hud);
        net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback.EVENT.register(
                (mc, player, clicks) -> dev.vlads.uphone.ui.Popsocket.attackClick()); // the click that sticks it is no blow
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(dev.vlads.uphone.ui.Popsocket::collect);
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.COLLECT_SUBMITS.register(dev.vlads.uphone.ui.Devices::collect);
        dev.vlads.uphone.apps.ChatSync.init();
        dev.vlads.uphone.apps.ColorOffers.init();
        dev.vlads.uphone.apps.CallExtras.init();
        dev.vlads.uphone.apps.NimApp.init();
        dev.vlads.uphone.apps.BracketApp.init();
        dev.vlads.uphone.net.Versions.init();

        for (var c : FabricLoader.getInstance().getEntrypointContainers("uphone", UPhoneApi.Entrypoint.class)) {
            try {
                c.getEntrypoint().registerApps(UPhoneApi.INSTANCE);
            } catch (Throwable t) {
                LOG.error("{} could not add its apps to the phone", c.getProvider().getMetadata().getId(), t);
            }
        }
        Apps.all(); // fixes the order once every addon is in
        dev.vlads.uphone.apps.Home.keepDataApps();

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            dev.vlads.uphone.net.Link.tick(mc);
            Relay.tick(mc);
            dev.vlads.uphone.net.Broadcast.tick(mc);
            dev.vlads.uphone.net.Loud.tick(mc);
            dev.vlads.uphone.ui.Talk.tick(mc);
            dev.vlads.uphone.net.Calls.tick(mc);
            dev.vlads.uphone.net.Radio.tick(mc);
            dev.vlads.uphone.net.Locations.tick(mc);
            dev.vlads.uphone.net.Versions.tick();
            dev.vlads.uphone.apps.HomeShare.tick();
            Phone phone = Phone.INSTANCE;
            phone.tick();
            dev.vlads.uphone.ui.Cracks.tick(mc);
            dev.vlads.uphone.ui.Devices.tick(mc);
            dev.vlads.uphone.apps.DeviceShare.tick(mc);
            dev.vlads.uphone.ui.Popsocket.tick(mc);
            dev.vlads.uphone.apps.PopShare.tick(mc);
            dev.vlads.uphone.ui.Wet.tick(mc);
            dev.vlads.uphone.ui.Scenery.tick(mc);
            dev.vlads.uphone.ui.CharmLink.tick(mc);
            dev.vlads.uphone.ui.Torch.tick(mc);
            // On the wall it is not in the hand, even while the owner uses it there.
            // Gathering the look costs a little and others need not see a change within one tick: five times a second.
            if (++lookTicks % 4 == 0) {
                Messenger.setPhoneOut(phone.isOut() && !dev.vlads.uphone.ui.Popsocket.has(), phone.looks() / 10, phone.looks() % 10, dev.vlads.uphone.ui.Selfie.local(),
                        phone.atEar(), dev.vlads.uphone.ui.PhoneStyle.own(), dev.vlads.uphone.ui.Buds.worn().ordinal(),
                        phone.folded());
            }
            Apps.tickAll();
            dev.vlads.uphone.ui.Quiet.tick(mc);
            dev.vlads.uphone.ui.BreakWarning.tick(mc);
            dev.vlads.uphone.ui.Waypoint.tick(mc);
            Banner.tick(mc);
            dev.vlads.uphone.audio.Ringtones.tick();
            while (openKey.consumeClick()) {
                if (dev.vlads.uphone.apps.CameraApp.recording()) {
                    dev.vlads.uphone.apps.CameraApp.stopRecording();
                    continue;
                }
                if (mc.gui.screen() == null && mc.player != null) {
                    if (dev.vlads.uphone.ui.Popsocket.placing()) { // choosing a place: given up
                        dev.vlads.uphone.ui.Popsocket.cancelPlacing();
                    } else if (dev.vlads.uphone.ui.Popsocket.has()) { // on the wall: taken off it, if looked at
                        dev.vlads.uphone.ui.Popsocket.openKey();
                    } else if (dev.vlads.uphone.ui.Devices.docked()) { // taken off the stand, and into the hand
                        dev.vlads.uphone.ui.Devices.undock();
                        phone.takeOut();
                    } else {
                        phone.toggle();
                    }
                }
            }
            while (mountKey.consumeClick()) {
                if (mc.gui.screen() == null && mc.player != null) dev.vlads.uphone.ui.Popsocket.toggle();
            }
            while (budsKey.consumeClick()) {
                if (mc.gui.screen() == null && mc.player != null) {
                    dev.vlads.uphone.ui.Buds.wear(!dev.vlads.uphone.PhoneConfig.get().headphones);
                }
            }
            while (watchKey.consumeClick()) {
                if (mc.gui.screen() == null && mc.player != null) dev.vlads.uphone.ui.Watch.toggle();
            }
            while (foldKey.consumeClick()) {
                if (mc.gui.screen() == null && mc.player != null) phone.toggleFold();
            }
            while (louderKey.consumeClick()) {
                if (mc.gui.screen() == null && mc.player != null) phone.volume(10);
            }
            while (quieterKey.consumeClick()) {
                if (mc.gui.screen() == null && mc.player != null) phone.volume(-10);
            }
            while (lockKey.consumeClick()) {
                if (mc.gui.screen() == null && mc.player != null) phone.toggleLock();
            }
            while (touchKey.consumeClick()) {
                if (mc.gui.screen() != null || mc.player == null) continue;
                if (dev.vlads.uphone.ui.Popsocket.has()) { // on the wall: only its owner, looking at it, takes hold
                    dev.vlads.uphone.ui.Popsocket.touchKey();
                    continue;
                }
                if (dev.vlads.uphone.ui.Devices.docked()) dev.vlads.uphone.ui.Devices.undock();
                if (!phone.isOut()) phone.takeOut();
                phone.touch(true);
            }
        });
    }

    /** Writes a file of the player's whole or not at all: a crash half way leaves the old one. */
    public static void write(java.nio.file.Path file, String text) throws java.io.IOException {
        java.nio.file.Files.createDirectories(file.getParent());
        java.nio.file.Path next = file.resolveSibling(file.getFileName() + ".tmp");
        java.nio.file.Files.writeString(next, text);
        try {
            java.nio.file.Files.move(next, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            java.nio.file.Files.move(next, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Copies aside a file that could not be read, before the next save writes over it. */
    public static void keepBroken(java.nio.file.Path file) {
        try {
            java.nio.file.Files.copy(file, file.resolveSibling(file.getFileName() + ".broken-" + System.currentTimeMillis()));
        } catch (java.io.IOException e) {
            LOG.warn("Could not keep a copy of {}", file, e);
        }
    }
}
