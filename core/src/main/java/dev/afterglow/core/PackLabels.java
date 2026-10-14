package dev.afterglow.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The names a pack gives its options, their values, its option screens and its profiles, from
 * shaders/lang/en_US.lang: lines of the form option.NAME=Label, value.NAME.VALUE=Label, screen.NAME=Label and
 * profile.NAME=Label. A pack without the file, or an option without a line, keeps the
 * name of its define.
 */
public final class PackLabels {
    public static final PackLabels NONE = new PackLabels(Map.of());

    private final Map<String, String> lines;

    private PackLabels(Map<String, String> lines) {
        this.lines = lines;
    }

    /** The English labels of a pack; none when it has no such file or the file cannot be read. */
    public static PackLabels read(PackFiles files) {
        try {
            for (String path : files.listFiles()) {
                if (path.toLowerCase(Locale.ROOT).equals("shaders/lang/en_us.lang")) {
                    Optional<byte[]> bytes = files.readBytes(path);
                    if (bytes.isPresent()) {
                        return parse(new String(bytes.get(), StandardCharsets.UTF_8));
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            // A pack is usable without its labels.
        }
        return NONE;
    }

    public static PackLabels parse(String text) {
        Map<String, String> lines = new HashMap<>();
        for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
            String stripped = line.strip();
            int eq = stripped.indexOf('=');
            if (eq <= 0 || stripped.startsWith("#")) {
                continue;
            }
            String key = stripped.substring(0, eq).strip();
            if (key.startsWith("option.") || key.startsWith("value.") || key.startsWith("screen.") || key.startsWith("profile.")) {
                // Colour and style codes are a section sign and one character.
                String label = stripped.substring(eq + 1).strip().replaceAll("§.", "");
                if (!label.isEmpty()) {
                    lines.putIfAbsent(key, label);
                }
            }
        }
        return new PackLabels(lines);
    }

    /** The label of an option, or its name. */
    public String option(String name) {
        return lines.getOrDefault("option." + name, name);
    }

    /** The label of one value of an option, or the value itself. */
    public String value(String name, String value) {
        return lines.getOrDefault("value." + name + "." + value, value);
    }

    /** The label of one of the pack's option screens, or its name. */
    public String screen(String name) {
        return lines.getOrDefault("screen." + name, name);
    }

    /** The label of a profile, or its name. */
    public String profile(String name) {
        return lines.getOrDefault("profile." + name, name);
    }

    /** The pack's explanation of one of its option screens, or an empty string. */
    public String screenComment(String name) {
        return lines.getOrDefault("screen." + name + ".comment", "");
    }

    /** The pack's explanation of an option, or an empty string. */
    public String comment(String name) {
        return lines.getOrDefault("option." + name + ".comment", "");
    }
}
