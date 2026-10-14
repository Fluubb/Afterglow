package dev.afterglow.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/** The shader packs in a shaderpacks folder, by the names a player picks them by. */
public final class PackList {
    private PackList() {}

    /**
     * Every zip file and every folder with a shaders folder in it, in alphabetical order whatever the case.
     * Empty when the folder is missing or cannot be read.
     */
    public static List<String> find(Path shaderpacks) {
        List<String> names = new ArrayList<>();
        if (!Files.isDirectory(shaderpacks)) {
            return names;
        }
        try (Stream<Path> entries = Files.list(shaderpacks)) {
            entries.forEach(entry -> {
                if (isPack(entry)) {
                    names.add(entry.getFileName().toString());
                }
            });
        } catch (IOException | RuntimeException e) {
            return new ArrayList<>();
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** A zip file, or a folder with a shaders folder in it: what this list shows, and what can be added to it. */
    public static boolean isPack(Path path) {
        return Files.isDirectory(path) ? Files.isDirectory(path.resolve("shaders"))
            : Files.isRegularFile(path) && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip");
    }
}
