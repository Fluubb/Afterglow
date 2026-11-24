package dev.afterglow.passbuild;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * src/main/passes/passes.properties: which entry points the build compiles, and from which file. A line is
 * {@code <pass>.<entry> = <source path under src/main/passes> [exact] [variant ...]}; a variant v is also built
 * with AG_<V>=1 defined. exact: the entry is compiled with its float maths as written (slangc -O0), not -O2, whose
 * rewrites (a division by a constant made a multiplication by its reciprocal, products of constants reassociated)
 * change results; for a pass proven to the bit against GLSL, which glslang compiles as written.
 */
public final class PassesConfig {
    private PassesConfig() {}

    /** One entry point. The base build is always made; variants are the extra builds beside it. */
    public record Entry(String pass, String entry, String source, List<String> variants, boolean exact) {
        public Entry(String pass, String entry, String source, List<String> variants) {
            this(pass, entry, source, variants, false);
        }

        /** The macro a variant is built with. */
        public static String macro(String variant) {
            return "AG_" + variant.toUpperCase(java.util.Locale.ROOT);
        }

        /** The file name of a build, without its extension: the entry, then the variant when there is one. */
        public String fileName(String variant) {
            return variant.isEmpty() ? entry : entry + "." + variant;
        }

        public boolean slang() {
            return source.endsWith(".slang");
        }
    }

    public static List<Entry> parse(File file) throws IOException {
        return parse(Files.readString(file.toPath(), StandardCharsets.UTF_8), file.getName());
    }

    public static List<Entry> parse(String text, String fileName) {
        List<Entry> entries = new ArrayList<>();
        int number = 0;
        for (String raw : text.replace("\r\n", "\n").split("\n")) {
            number++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            String key = eq < 0 ? "" : line.substring(0, eq).strip();
            String[] words = eq < 0 ? new String[0] : line.substring(eq + 1).strip().split("\\s+");
            int dot = key.indexOf('.');
            if (dot <= 0 || dot == key.length() - 1 || key.indexOf('.', dot + 1) >= 0 || words.length == 0
                    || words[0].isEmpty()) {
                throw new IllegalStateException(fileName + " line " + number + ": expected <pass>.<entry> = <source> "
                    + "[variant ...], found: " + line);
            }
            if (!words[0].endsWith(".slang") && !words[0].endsWith(".comp")) {
                throw new IllegalStateException(fileName + " line " + number + ": " + words[0]
                    + " is neither a .slang nor a .comp file");
            }
            List<String> rest = List.of(words).subList(1, words.length);
            Entry entry = new Entry(key.substring(0, dot), key.substring(dot + 1), words[0],
                rest.stream().filter(w -> !w.equals("exact")).toList(), rest.contains("exact"));
            for (Entry other : entries) {
                if (other.pass().equals(entry.pass()) && other.entry().equals(entry.entry())) {
                    throw new IllegalStateException(fileName + " line " + number + ": " + key + " is listed twice");
                }
            }
            entries.add(entry);
        }
        return entries;
    }
}
