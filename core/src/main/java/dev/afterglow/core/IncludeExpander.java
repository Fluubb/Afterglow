package dev.afterglow.core;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inlines vanilla's `#include <minecraft:NAME>` lines. Used only to validate a rewritten program; the
 * game resolves these includes itself when it compiles the real pipeline.
 */
public final class IncludeExpander {
    private static final Pattern INCLUDE = Pattern.compile("(?m)^[ \\t]*#include\\s+<minecraft:([^>]+)>[ \\t]*$");

    private IncludeExpander() {}

    public static String expand(String source, Map<String, String> includes) {
        return expand(source, includes, new HashSet<>());
    }

    private static String expand(String source, Map<String, String> includes, Set<String> seen) {
        Matcher m = INCLUDE.matcher(source);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String text = includes.get(name);
            String replacement;
            if (text == null) {
                replacement = m.group();
            } else if (!seen.add(name)) {
                replacement = "";
            } else {
                replacement = expand(text, includes, seen).stripTrailing();
            }
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        return m.appendTail(out).toString();
    }
}
