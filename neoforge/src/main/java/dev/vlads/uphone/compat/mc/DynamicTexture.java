package dev.vlads.uphone.compat.mc;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.renderer.texture.TextureResources;

import java.util.function.Supplier;

/** The picture the mod paints itself: Minecraft 26.4 no longer has this class, the shared code still draws with it. */
public class DynamicTexture implements AutoCloseable {
    protected GpuSampler sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
    private final Supplier<String> label;
    private NativeImage pixels;
    private GpuTexture texture;
    private GpuTextureView view;

    public DynamicTexture(Supplier<String> label, NativeImage pixels) {
        this.label = label;
        this.pixels = pixels;
        create();
        upload();
    }

    public DynamicTexture(Supplier<String> label, int width, int height, boolean zero) {
        this.label = label;
        this.pixels = new NativeImage(width, height, zero);
        create();
    }

    private void create() {
        GpuDevice device = RenderSystem.getDevice();
        texture = device.createTexture(label, 5, GpuFormat.RGBA8_UNORM, pixels.getWidth(), pixels.getHeight(), 1, 1);
        view = device.createTextureView(texture);
    }

    public NativeImage getPixels() {
        return pixels;
    }

    public void upload() {
        if (pixels != null && texture != null) pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture);
    }

    /** Asked for after the constructor, so that a subclass has had its say about the sampler. */
    TextureResources resources() {
        return new TextureResources(texture, view, sampler);
    }

    @Override
    public void close() {
        if (texture != null) {
            view.close();
            texture.close();
            texture = null;
        }
        if (pixels != null) {
            pixels.close();
            pixels = null;
        }
    }
}
