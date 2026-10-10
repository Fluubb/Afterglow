package dev.afterglow.core;

import java.util.List;

public record ResolvedSource(String text, List<LineOrigin> origins) {
    public record LineOrigin(String file, int line) {}

    public LineOrigin originOf(int outputLine) {
        if (origins.isEmpty()) {
            return new LineOrigin(null, 0);
        }
        int index = Math.max(0, Math.min(origins.size() - 1, outputLine - 1));
        return origins.get(index);
    }
}
