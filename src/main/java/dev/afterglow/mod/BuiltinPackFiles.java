package dev.afterglow.mod;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Where the built-in pack's files are: a folder inside the mod's jar, or in the sources when run from the IDE. */
final class BuiltinPackFiles {
    private static final String FOLDER = "assets/afterglow/builtin/afterglow-default";

    private BuiltinPackFiles() {}

    /** The pack's root folder, or null when the mod was built without it. */
    static Path root() {
        return FabricLoader.getInstance().getModContainer("afterglow")
            .flatMap(mod -> mod.findPath(FOLDER))
            .filter(Files::isDirectory)
            .orElse(null);
    }
}
