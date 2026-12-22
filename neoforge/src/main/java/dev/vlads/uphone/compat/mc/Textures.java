package dev.vlads.uphone.compat.mc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/** Hands the mod's painted pictures to the game's texture manager, and finds them again for their pixels. */
public final class Textures {
    private static final Map<Identifier, DynamicTexture> ALL = new HashMap<>();

    private Textures() {
    }

    public static DynamicTexture get(Identifier id) {
        return ALL.get(id);
    }

    /** As the old manager did: a picture of the same name is closed and this one takes its place. */
    public static void register(Identifier id, DynamicTexture picture) {
        var manager = Minecraft.getInstance().getTextureManager();
        manager.registerProvider(id, new Provider(picture));
        ALL.put(id, picture);
        manager.getTexture(id); // made at once, so that releasing it always closes the picture
    }

    private record Nothing() implements TextureProvider.IntermediaryResources {
        @Override
        public void close() {
        }
    }

    private record Provider(DynamicTexture picture) implements TextureProvider<Nothing, TextureResources> {
        @Override
        public Nothing prepareState(ResourceManager resources, Identifier id) {
            return new Nothing();
        }

        @Override
        public Nothing missingState() {
            return new Nothing();
        }

        @Override
        public TextureResources createTexture(Nothing state, Identifier id) {
            return picture.resources();
        }

        @Override
        public void dumpContents(Identifier id, Path directory, TextureResources texture) {
        }

        @Override
        public void releaseTexture(TextureResources texture) {
            ALL.values().removeIf(p -> p == picture);
            picture.close();
        }
    }
}
