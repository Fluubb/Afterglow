package dev.afterglow.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The patches kept on disk: a folder for each pack, named after it, with a text file for each patch. Not in the
 * shaderpacks folder, so neither Iris nor Afterglow takes them for packs.
 */
public final class PatchStore {
    private static final String EXTENSION = ".txt";
    /** By name as a player reads it: "Patch 2" before "Patch 10", whatever the case. */
    private static final Comparator<Patch> ORDER = Comparator.comparing(patch -> naturalKey(patch.name()));

    private final Path root;

    public PatchStore(Path root) {
        this.root = root;
    }

    public Path folder(String pack) {
        return root.resolve(Patch.fileName(pack));
    }

    /** The pack's patches, in name order; none when there are none or they cannot be read. */
    public List<Patch> list(String pack) {
        List<Patch> patches = new ArrayList<>();
        for (Path file : files(pack)) {
            Patch patch = read(file);
            if (patch != null) {
                patches.add(new Patch(patch.name(), pack, patch.values()));
            }
        }
        patches.sort(ORDER);
        return patches;
    }

    /** The pack's patch by name, whatever its case, or null. */
    public Patch find(String pack, String name) {
        return list(pack).stream().filter(patch -> patch.name().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    /** Keeps the patch, in place of the pack's patch with the same name, whatever its case. */
    public void save(Patch patch) throws IOException {
        Path folder = folder(patch.pack());
        Files.createDirectories(folder);
        Path file = fileOf(patch.pack(), patch.name());
        if (file == null) {
            String base = Patch.fileName(patch.name());
            file = folder.resolve(base + EXTENSION);
            for (int number = 2; Files.exists(file); number++) {
                file = folder.resolve(base + " " + number + EXTENSION);
            }
        }
        Files.writeString(file, patch.text(), StandardCharsets.UTF_8);
    }

    /** False when the pack has no patch by that name. */
    public boolean delete(String pack, String name) throws IOException {
        Path file = fileOf(pack, name);
        return file != null && Files.deleteIfExists(file);
    }

    public void rename(String pack, String from, String to) throws IOException {
        Patch patch = find(pack, from);
        if (patch == null) {
            throw new IOException("No patch " + from + " for " + pack);
        }
        delete(pack, from);
        save(new Patch(to, pack, patch.values()));
    }

    private Path fileOf(String pack, String name) {
        for (Path file : files(pack)) {
            Patch patch = read(file);
            if (patch != null && patch.name().equalsIgnoreCase(name)) {
                return file;
            }
        }
        return null;
    }

    private List<Path> files(String pack) {
        Path folder = folder(pack);
        if (!Files.isDirectory(folder)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(EXTENSION))
                .filter(Files::isRegularFile).sorted().toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static Patch read(Path file) {
        try {
            return Files.size(file) > 1024 * 1024 ? null : Patch.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** The name with every run of digits padded, so numbers sort by their value. */
    private static String naturalKey(String name) {
        StringBuilder key = new StringBuilder();
        java.util.regex.Matcher digits = java.util.regex.Pattern.compile("\\d+").matcher(name.toLowerCase(Locale.ROOT));
        int last = 0;
        while (digits.find()) {
            key.append(name.toLowerCase(Locale.ROOT), last, digits.start());
            String number = digits.group().replaceFirst("^0+(?=.)", "");
            key.append("0".repeat(Math.max(0, 12 - number.length()))).append(number);
            last = digits.end();
        }
        return key.append(name.toLowerCase(Locale.ROOT).substring(last)).toString();
    }
}
