package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which of a pack's files are shader source: the program files and .glsl files, and every file one of those
 * includes, whatever it is called. Packs keep their options in files of other names (Sildur's `shaders.settings`),
 * and an option is only found, and only set, in a file that counts as source.
 */
public final class PackSources {
    private static final Pattern INCLUDE = Pattern.compile("(?m)^\\s*#\\s*include\\s+\"([^\"]+)\"");

    private PackSources() {}

    public static boolean byName(String path) {
        return path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh") || path.endsWith(".csh")
            || path.endsWith(".gsh");
    }

    /** Reads the files as they are when this is called: call it before a transform is set. */
    public static Set<String> paths(PackFiles files) throws IOException {
        Set<String> found = new LinkedHashSet<>();
        Deque<String> pending = new ArrayDeque<>();
        for (String path : files.listFiles()) {
            if (byName(path) && found.add(path)) {
                pending.add(path);
            }
        }
        while (!pending.isEmpty()) {
            String path = pending.poll();
            String text = files.read(path).orElse(null);
            if (text == null) {
                continue;
            }
            Matcher m = INCLUDE.matcher(text);
            while (m.find()) {
                String target;
                try {
                    target = IncludeResolver.target(path, m.group(1), 0);
                } catch (PackException e) {
                    // Reading the program that includes it reports this.
                    continue;
                }
                if (found.add(target)) {
                    pending.add(target);
                }
            }
        }
        return found;
    }
}
