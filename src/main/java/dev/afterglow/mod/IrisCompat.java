package dev.afterglow.mod;

import dev.afterglow.core.IrisSelection;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Living beside Iris: which of the two mods runs shader packs in this session. */
public final class IrisCompat {
    private IrisCompat() {}

    public static final boolean INSTALLED = FabricLoader.getInstance().isModLoaded("iris");

    /**
     * True when Iris is installed and has not stood aside. Iris decides once, at start-up, from the graphics
     * backend options.txt asks for: with Vulkan it leaves out its own renderer and runs nothing. Its decision
     * is read from Iris itself, so the two mods cannot disagree; the file is the fallback if Iris moves it.
     */
    public static boolean irisRunsPacks(Path gameDir) {
        if (!INSTALLED) {
            return false;
        }
        try {
            return !Class.forName("net.irisshaders.iris.mixin.IrisMixinPlugin").getField("usingVulkan").getBoolean(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            AfterglowMod.LOGGER.warn("Could not ask Iris whether it stood aside for Vulkan ({}); reading options.txt instead", e.toString());
            return !IrisSelection.prefersVulkan(gameDir.resolve("options.txt"));
        }
    }
}
