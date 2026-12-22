package dev.vlads.uphone.compat.fabric.api.client.rendering.v1.level;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;

public record LevelRenderContext(SubmitNodeCollector submitNodeCollector, PoseStack poseStack) {
}
