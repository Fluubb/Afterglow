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
                String name = entry.getFileName().toString();
                boolean pack = Files.isDirectory(entry) ? Files.isDirectory(entry.resolve("shaders"))
                    : name.toLowerCase(Locale.ROOT).endsWith(".zip");
                if (pack) {
                    names.add(name);
                }
            });
        } catch (IOException | RuntimeException e) {
            return new ArrayList<>();
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }
}
