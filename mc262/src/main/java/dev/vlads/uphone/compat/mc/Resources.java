package dev.vlads.uphone.compat.mc;

import net.minecraft.server.packs.resources.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** {@code Resource.readAllAsString}, which 26.2 has not. */
public final class Resources {
    private Resources() {
    }

    public static String readAllAsString(Resource resource) throws IOException {
        try (InputStream in = resource.open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
