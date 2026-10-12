package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The pack's block.properties: which numeric ID its shaders see for which block. */
public final class BlockProperties {
    /** IDs are stored in the 16 spare bits of the terrain lightmap coordinate. */
    public static final int MAX_ID = 65535;
    public static final BlockProperties EMPTY = new BlockProperties(Map.of(), List.of());

    private static final Pattern LEFTOVER_DIRECTIVE =
        Pattern.compile("^#\\s*(if|ifdef|ifndef|else|elif|endif|define|undef|include)\\b.*");
    private static final Pattern LINE = Pattern.compile("^([A-Za-z_.]+?)\\.([^.=\\s]+)\\s*=\\s*(.*)$");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_.-]+");

    /** One listed block: every condition must equal the block state's value for that property. */
    private record Entry(int id, Map<String, String> conditions) {}

    private final Map<String, List<Entry>> byBlock;
    private final List<String> warnings;

    private BlockProperties(Map<String, List<Entry>> byBlock, List<String> warnings) {
        this.byBlock = byBlock;
        this.warnings = warnings;
    }

    public static BlockProperties parse(String text) {
        return parse(text, "block");
    }

    /** kind is "block" for block.properties or "entity" for entity.properties, which has the same form. */
    static BlockProperties parse(String text, String kind) {
        Map<String, List<Entry>> byBlock = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int lineNumber = i + 1;
            StringBuilder joined = new StringBuilder(lines[i].strip());
            while (joined.length() > 0 && joined.charAt(joined.length() - 1) == '\\' && i + 1 < lines.length) {
                joined.setLength(joined.length() - 1);
                joined.append(' ').append(lines[++i].strip());
            }
            String line = joined.toString().replace('\t', ' ').strip();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("!") || (line.startsWith("#") && !LEFTOVER_DIRECTIVE.matcher(line).matches())) {
                continue;
            }
            if (line.startsWith("#")) {
                warnings.add(kind + ".properties:" + lineNumber + ": preprocessor line was not evaluated: " + line);
                continue;
            }
            Matcher m = LINE.matcher(line);
            if (!m.matches()) {
                warnings.add(kind + ".properties:" + lineNumber + ": not a key=value line");
                continue;
            }
            if (!m.group(1).equals(kind)) {
                continue;
            }
            int id;
            try {
                id = Integer.parseInt(m.group(2));
            } catch (NumberFormatException e) {
                warnings.add(kind + ".properties:" + lineNumber + ": " + kind + " id '" + m.group(2) + "' is not a number");
                continue;
            }
            if (id < 1 || id > MAX_ID) {
                warnings.add(kind + ".properties:" + lineNumber + ": " + kind + " id " + id + " is outside 1.." + MAX_ID
                    + " and is ignored");
                continue;
            }
            for (String token : m.group(3).strip().split("\\s+")) {
                if (!token.isEmpty() && !addEntry(byBlock, id, token)) {
                    warnings.add(kind + ".properties:" + lineNumber + ": cannot read " + kind + " entry '" + token + "'");
                }
            }
        }
        return new BlockProperties(byBlock, List.copyOf(warnings));
    }

    /** token is [namespace:]name[:property=value]... ; returns false when it is malformed. */
    private static boolean addEntry(Map<String, List<Entry>> byBlock, int id, String token) {
        String[] parts = token.split(":");
        int first = 0;
        String namespace = "minecraft";
        // A second part without '=' means the first part was a namespace.
        if (parts.length >= 2 && !parts[1].contains("=")) {
            namespace = parts[0];
            first = 1;
        }
        String name = parts[first];
        if (!NAME.matcher(namespace).matches() || !NAME.matcher(name).matches()) {
            return false;
        }
        Map<String, String> conditions = new HashMap<>();
        for (int i = first + 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0 || eq == parts[i].length() - 1) {
                return false;
            }
            conditions.put(parts[i].substring(0, eq), parts[i].substring(eq + 1));
        }
        byBlock.computeIfAbsent(namespace + ":" + name, k -> new ArrayList<>()).add(new Entry(id, Map.copyOf(conditions)));
        return true;
    }

    /** The pack's ID for a block state, or 0 when the pack does not list it. */
    public int idFor(String namespace, String name, Map<String, String> state) {
        List<Entry> entries = byBlock.get(namespace + ":" + name);
        if (entries == null) {
            return 0;
        }
        for (Entry entry : entries) {
            boolean matches = true;
            for (Map.Entry<String, String> condition : entry.conditions().entrySet()) {
                if (!condition.getValue().equals(state.get(condition.getKey()))) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return entry.id();
            }
        }
        return 0;
    }

    public boolean isEmpty() {
        return byBlock.isEmpty();
    }

    /** Every ID the file gives something. */
    public java.util.Set<Integer> ids() {
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (List<Entry> entries : byBlock.values()) {
            for (Entry entry : entries) {
                ids.add(entry.id());
            }
        }
        return ids;
    }

    public List<String> warnings() {
        return warnings;
    }
}
