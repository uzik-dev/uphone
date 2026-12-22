package dev.vlads.uphone.compat.mc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.social.EntityPortraitWidget;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.LivingEntity;

/** A living figure looking at a given point: 26.4 only offers it looking at the real mouse. */
public final class Portrait {
    private Portrait() {
    }

    public static void follow(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int size, float offsetY, float mx, float my, LivingEntity entity) {
        EntityRenderState state = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity).createRenderState(entity, 1.0F);
        state.shadowPieces.clear();
        state.outlineColor = 0;
        float xAngle = (float) Math.atan(((x0 + x1) / 2.0F - mx) / 40.0F);
        float yAngle = (float) Math.atan(((y0 + y1) / 2.0F - my) / 40.0F);
        EntityPortraitWidget.renderEntityInInventoryFollowsAngle(g, x0, y0, x1, y1, size, offsetY, xAngle, yAngle, state);
    }
}
