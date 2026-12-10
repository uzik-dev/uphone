package dev.vlads.uphone.ui;

import dev.vlads.uphone.UPhone;
import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;

/** Whether an Iris shaderpack is on. Asked by reflection: Iris is not needed to build or to run the mod. */
final class Shaders {
    private static Object iris;
    private static Method inUse;

    static {
        if (FabricLoader.getInstance().isModLoaded("iris")) {
            try {
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                iris = api.getMethod("getInstance").invoke(null);
                inUse = api.getMethod("isShaderPackInUse");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                UPhone.LOG.warn("Could not ask Iris about its shaderpack", e);
            }
        }
    }

    private Shaders() {
    }

    static boolean inUse() {
        if (inUse == null) return false;
        try {
            return (Boolean) inUse.invoke(iris);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            UPhone.LOG.warn("Could not ask Iris about its shaderpack", e);
            inUse = null; // said once
            return false;
        }
    }
}
