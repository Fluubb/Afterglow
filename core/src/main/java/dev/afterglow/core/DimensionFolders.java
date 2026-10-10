package dev.afterglow.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Which folder under shaders/ holds the programs for a dimension, from the pack's dimension.properties. */
public final class DimensionFolders {
    private final Map<String, String> byDimension;
    private final String wildcard;

    private DimensionFolders(Map<String, String> byDimension, String wildcard) {
        this.byDimension = byDimension;
        this.wildcard = wildcard;
    }

    /** text is the file's content, or null or empty when the pack has no dimension.properties. */
    public static DimensionFolders parse(String text) {
        Map<String, String> byDimension = new HashMap<>();
        String wildcard = null;
        boolean any = false;
        if (text != null) {
            for (String raw : text.replace("\r\n", "\n").split("\n", -1)) {
                String line = raw.strip();
                int eq = line.indexOf('=');
                if (!line.startsWith("dimension.") || eq < 0) {
                    continue;
                }
                String folder = line.substring("dimension.".length(), eq).strip();
                if (folder.isEmpty()) {
                    continue;
                }
                any = true;
                for (String id : line.substring(eq + 1).strip().split("\\s+")) {
                    if (id.equals("*")) {
                        wildcard = folder;
                    } else if (!id.isEmpty()) {
                        byDimension.putIfAbsent(id, folder);
                    }
                }
            }
        }
        if (!any) {
            byDimension.put("minecraft:overworld", "world0");
            byDimension.put("minecraft:the_nether", "world-1");
            byDimension.put("minecraft:the_end", "world1");
        }
        return new DimensionFolders(byDimension, wildcard);
    }

    public Optional<String> folderFor(String dimensionId) {
        String folder = byDimension.get(dimensionId);
        return Optional.ofNullable(folder != null ? folder : wildcard);
    }
}
