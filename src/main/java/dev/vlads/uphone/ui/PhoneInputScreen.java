package dev.vlads.uphone.ui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.vlads.uphone.UPhone;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Touch mode: an invisible screen that frees the mouse as a cursor for the phone. It draws nothing (the phone is
 * on the HUD) and lets the movement keys through, so the player keeps walking, sprinting and jumping. The camera
 * stays still while the cursor is free.
 */
public class PhoneInputScreen extends Screen {
    private boolean pressedOnPhone, holdingCharm;
    /** The text box the button went down in, or null. */
    private Selectable selecting;
    private final long openedAt = System.currentTimeMillis();

    public PhoneInputScreen() {
        super(Component.translatable("screen.uphone.phone"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
        // No dimming and no blur: the world stays as it is.
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        Phone.INSTANCE.setMouse(mouseX, mouseY);
    }

    @Override
    public void tick() {
        syncMovement();
    }

    /** The movement keys follow the physical keys, unless the player is typing into the phone. */
    private void syncMovement() {
        Options o = minecraft.options;
        boolean typing = Phone.INSTANCE.typing();
        for (KeyMapping m : new KeyMapping[]{o.keyUp, o.keyDown, o.keyLeft, o.keyRight, o.keyJump, o.keySprint, o.keyShift}) {
            InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(m);
            boolean down = !typing && key.getType() == InputConstants.Type.KEYBOARD && InputConstants.isKeyDown(key.getValue());
            m.setDown(down);
        }
    }

    @Override
    protected void init() {
        syncMovement();
    }

    @Override
    public void removed() {
        Dangle.letGo();
        Phone.INSTANCE.touchEnded();
    }

    @Override
    public void onClose() {
        Phone.INSTANCE.touch(false);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        Phone p = Phone.INSTANCE;
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && p.onFoldButton(event.x(), event.y())) {
            p.toggleFold();
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && p.grabCharm(event.x(), event.y())) {
            holdingCharm = true;
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && p.onPhone(event.x(), event.y())) {
            pressedOnPhone = true;
            p.mouseDown(p.lx(event.x()), p.ly(event.y()));
            // After the app has had the click: it may just have given that box the keyboard.
            Selectable box = Selectable.ACTIVE[0];
            selecting = box != null && box.press(event.x(), event.y(), doubleClick) ? box : null;
            return true;
        }
        // The right button on the display is for the app (a menu on a person of the call list).
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT && p.onPhone(event.x(), event.y())
                && p.mouseSecondary(p.lx(event.x()), p.ly(event.y()))) {
            return true;
        }
        // A click beside the phone goes back to looking around.
        p.touch(false);
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (holdingCharm) Phone.INSTANCE.dragCharm(event.x(), event.y());
        if (selecting != null) selecting.dragTo(event.x(), event.y());
        if (pressedOnPhone) Phone.INSTANCE.mouseDrag(Phone.INSTANCE.lx(event.x()), Phone.INSTANCE.ly(event.y()));
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        holdingCharm = false;
        selecting = null;
        Dangle.letGo();
        if (pressedOnPhone) {
            pressedOnPhone = false;
            Phone.INSTANCE.mouseDrag(Phone.INSTANCE.lx(event.x()), Phone.INSTANCE.ly(event.y()));
            Phone.INSTANCE.mouseUp();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        Phone p = Phone.INSTANCE;
        p.scroll(p.lx(mx), p.ly(my), vertical);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        Phone p = Phone.INSTANCE;
        if (event.key() == InputConstants.KEY_ESCAPE) {
            p.touch(false);
            return true;
        }
        if (p.key(event)) return true;
        if (!p.typing()) {
            if (UPhone.openKey.matches(event)) {
                p.putAway();
                return true;
            }
            if (UPhone.foldKey.matches(event)) {
                p.toggleFold();
                return true;
            }
            if (UPhone.louderKey.matches(event) || UPhone.quieterKey.matches(event)) {
                p.volume(UPhone.louderKey.matches(event) ? 10 : -10);
                return true;
            }
            if (UPhone.lockKey.matches(event)) {
                p.toggleLock();
                return true;
            }
            // The cursor key again puts the phone away (Esc or a click beside it only lowers it).
            if (UPhone.touchKey.matches(event) && System.currentTimeMillis() - openedAt > 250) {
                p.putAway();
                return true;
            }
        }
        return true; // movement keys are read in tick()
    }

    /** Pictures dropped onto the window become wallpapers, ogg and wav files go to the music. */
    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
        int taken = dev.vlads.uphone.Library.importFiles(files);
        dev.vlads.uphone.ui.Banner.notify(dev.vlads.uphone.apps.Apps.SETTINGS, "UPhone", net.minecraft.client.resources.language.I18n.get(
                taken > 0 ? "uphone.library.added" : "uphone.library.nothing", taken));
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return Phone.INSTANCE.chr(event);
    }

    public static boolean active() {
        return Minecraft.getInstance().gui.screen() instanceof PhoneInputScreen;
    }
}
