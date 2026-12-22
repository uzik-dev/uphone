package dev.vlads.uphone.compat.loader.api;

import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** The part of Fabric's loader the mod uses, on NeoForge. */
public final class FabricLoader {
    private static final FabricLoader INSTANCE = new FabricLoader();

    public static FabricLoader getInstance() {
        return INSTANCE;
    }

    public Path getConfigDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    public Path getGameDir() {
        return FMLPaths.GAMEDIR.get();
    }

    public boolean isModLoaded(String id) {
        return ModList.get().isLoaded(id);
    }

    public Optional<ModContainer> getModContainer(String id) {
        return ModList.get().getMods().stream().filter(m -> m.getModId().equals(id)).findFirst().map(ModContainer::new);
    }

    public List<ModContainer> getAllMods() {
        return ModList.get().getMods().stream().map(ModContainer::new).toList();
    }

    /** Other mods add their apps through a Fabric entrypoint; there is none on NeoForge yet. */
    public <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
        return List.of();
    }
}
