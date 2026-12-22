package dev.vlads.uphone.compat.loader.api;

import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

import java.io.IOException;
import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** What the mod asks Fabric about an installed mod, answered from NeoForge's list. */
public final class ModContainer {
    private static FileSystem gameJar;
    private final IModInfo info;

    ModContainer(IModInfo info) {
        this.info = info;
    }

    public ModMetadata getMetadata() {
        return new ModMetadata(info.getModId(), info.getVersion().toString());
    }

    /**
     * Always empty: the phone's own updater brings Fabric jars only, so here it finds no jar to replace and stays off.
     */
    public ModOrigin getOrigin() {
        return new ModOrigin(List.of());
    }

    /** A folder or file inside the mod; used for the game's own recipes and item tags. */
    public Optional<Path> findPath(String inside) {
        try {
            Path file = ModList.get().getModFileById(info.getModId()).getFile().getFilePath();
            Path found = Files.isDirectory(file) ? file.resolve(inside) : jar(file).getPath(inside);
            if (Files.exists(found)) return Optional.of(found);
        } catch (IOException | RuntimeException e) {
            dev.vlads.uphone.UPhone.LOG.warn("Could not look into {}", info.getModId(), e);
        }
        return Optional.empty();
    }

    private static synchronized FileSystem jar(Path file) throws IOException {
        if (gameJar == null) gameJar = FileSystems.newFileSystem(URI.create("jar:" + file.toUri()), Map.of());
        return gameJar;
    }
}
