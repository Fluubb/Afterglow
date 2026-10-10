package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IncludeResolver {
    private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s+\"([^\"]+)\"");
    private static final int MAX_DEPTH = 32;

    private IncludeResolver() {}

    public static ResolvedSource resolve(PackFiles files, String path) throws PackException, IOException {
        StringBuilder text = new StringBuilder();
        List<ResolvedSource.LineOrigin> origins = new ArrayList<>();
        append(files, path, null, 0, new ArrayDeque<>(), text, origins);
        return new ResolvedSource(text.toString(), List.copyOf(origins));
    }

    private static void append(PackFiles files, String path, String fromFile, int fromLine, Deque<String> stack,
                               StringBuilder text, List<ResolvedSource.LineOrigin> origins)
            throws PackException, IOException {
        if (stack.contains(path)) {
            throw new PackException("include cycle through " + path, fromFile, fromLine);
        }
        if (stack.size() >= MAX_DEPTH) {
            throw new PackException("includes nested too deeply", fromFile, fromLine);
        }
        Optional<String> source = files.read(path);
        if (source.isEmpty()) {
            throw new PackException("file not found: " + path, fromFile, fromLine);
        }
        stack.push(path);
        String[] lines = source.get().split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = INCLUDE.matcher(lines[i]);
            if (m.find()) {
                append(files, target(path, m.group(1), i + 1), path, i + 1, stack, text, origins);
            } else {
                text.append(lines[i]).append('\n');
                origins.add(new ResolvedSource.LineOrigin(path, i + 1));
            }
        }
        stack.pop();
    }

    private static String target(String includingFile, String include, int line) throws PackException {
        int slash = includingFile.lastIndexOf('/');
        String parent = slash < 0 ? "" : includingFile.substring(0, slash);
        String base = include.startsWith("/") ? "shaders" + include : parent + "/" + include;
        Deque<String> parts = new ArrayDeque<>();
        for (String part : base.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    throw new PackException("include leaves the pack: " + include, includingFile, line);
                }
                parts.removeLast();
            } else {
                parts.addLast(part);
            }
        }
        String joined = String.join("/", parts);
        if (!joined.startsWith("shaders/")) {
            throw new PackException("include leaves the shaders folder: " + include, includingFile, line);
        }
        return joined;
    }
}
