package dev.afterglow.core;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * What the player chose in Iris: the pack, whether shaders are on, and the pack's option changes. Iris keeps the
 * first two in config/iris.properties and the options in shaderpacks/NAME.txt, all three as Java properties.
 */
public record IrisSelection(String pack, boolean enabled, Map<String, String> options) {
    /** The selection in Iris's files, or null when there is no config file or it cannot be read. */
    public static IrisSelection read(Path configFile, Path shaderpacks) {
        Properties config = load(configFile);
        if (config == null) {
            return null;
        }
        String pack = config.getProperty("shaderPack", "").strip();
        // "(off)" and "(internal)" are Iris's own names for no pack and its built-in one.
        if (pack.equals("(off)") || pack.equals("(internal)")) {
            pack = "";
        }
        boolean enabled = !config.getProperty("enableShaders", "true").strip().equalsIgnoreCase("false");
        Map<String, String> options = new LinkedHashMap<>();
        Properties changed = pack.isEmpty() ? null : load(optionFile(shaderpacks, pack));
        if (changed != null) {
            for (String name : changed.stringPropertyNames().stream().sorted().toList()) {
                options.put(name, changed.getProperty(name).strip());
            }
        }
        return new IrisSelection(pack, enabled, options);
    }

    /**
     * Writes a choice of pack and the shaders switch into Iris's config file, keeping every other line of it, so
     * that Iris and Afterglow go on agreeing. Makes the file when there is none.
     */
    public static void write(Path configFile, String pack, boolean enabled) throws IOException {
        Properties config = load(configFile);
        if (config == null) {
            if (Files.isRegularFile(configFile)) {
                throw new IOException(configFile.getFileName() + " cannot be read, so it is left as it is");
            }
            config = new Properties();
        }
        config.setProperty("shaderPack", pack);
        config.setProperty("enableShaders", Boolean.toString(enabled));
        Files.createDirectories(configFile.getParent());
        try (java.io.Writer writer = Files.newBufferedWriter(configFile, StandardCharsets.ISO_8859_1)) {
            config.store(writer, "This file stores configuration options for Iris, such as the currently active shaderpack");
        }
    }

    /**
     * Writes a pack's option changes where Iris keeps them: every option that differs from the pack's default,
     * and nothing else. With no changes the file is removed, as a pack never configured has none.
     */
    public static void writeOptions(Path shaderpacks, String pack, Map<String, String> changed) throws IOException {
        Path file = optionFile(shaderpacks, pack);
        if (changed.isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        Properties options = new Properties();
        changed.forEach(options::setProperty);
        try (java.io.Writer writer = Files.newBufferedWriter(file, StandardCharsets.ISO_8859_1)) {
            options.store(writer, null);
        }
    }

    /** A number that changes when either of the files a selection is read from does. */
    public static long stamp(Path configFile, Path shaderpacks, String pack) {
        return modified(configFile) * 31 + (pack.isEmpty() ? 0 : modified(optionFile(shaderpacks, pack)));
    }

    /**
     * Whether options.txt asks for Vulkan. Iris decides at start-up, from this line alone, whether to run at
     * all, so this is also whether Iris is standing aside.
     */
    public static boolean prefersVulkan(Path optionsFile) {
        List<String> lines;
        try {
            lines = Files.readAllLines(optionsFile, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            return false;
        }
        for (String line : lines) {
            if (line.startsWith("preferredGraphicsBackend:")) {
                return line.toLowerCase(Locale.ROOT).contains("vulkan");
            }
        }
        return false;
    }

    private static Path optionFile(Path shaderpacks, String pack) {
        return shaderpacks.resolve(pack + ".txt");
    }

    private static long modified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    private static Properties load(Path file) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.ISO_8859_1)) {
            Properties properties = new Properties();
            properties.load(reader);
            return properties;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
