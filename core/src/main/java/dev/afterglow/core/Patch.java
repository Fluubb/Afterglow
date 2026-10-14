package dev.afterglow.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * A player's own named set of option values for a pack: what the pack's options are set to, kept to be applied
 * again. It is written as text: a header, its name and pack, then a line of NAME=value for each option it sets,
 * the way Iris keeps a pack's options, so a patch can be shared by copying it.
 */
public record Patch(String name, String pack, Map<String, String> values) {
    public static final String HEADER = "# Afterglow patch";
    public static final int MAX_NAME_LENGTH = 48;
    private static final String NAME = "# name:";
    private static final String PACK = "# pack:";
    private static final Set<String> RESERVED = Set.of("con", "prn", "aux", "nul", "com1", "com2", "com3", "com4", "com5",
        "com6", "com7", "com8", "com9", "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    public Patch {
        values = new LinkedHashMap<>(values);
    }

    /** The patch as text, its values in name order so the same patch always reads the same. */
    public String text() {
        StringBuilder text = new StringBuilder(HEADER).append('\n');
        text.append(NAME).append(' ').append(name).append('\n');
        text.append(PACK).append(' ').append(pack).append('\n');
        for (Map.Entry<String, String> value : new TreeMap<>(values).entrySet()) {
            text.append(value.getKey()).append('=').append(value.getValue()).append('\n');
        }
        return text.toString();
    }

    /** A patch from its text, or null when the text is not one. Lines it cannot read are left out. */
    public static Patch parse(String text) {
        if (text == null) {
            return null;
        }
        String[] lines = text.strip().split("\\R");
        if (!lines[0].strip().equals(HEADER)) {
            return null;
        }
        String name = "Patch";
        String pack = "";
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i].strip();
            if (line.startsWith(NAME)) {
                String cleaned = cleanName(line.substring(NAME.length()));
                name = cleaned.isEmpty() ? name : cleaned;
            } else if (line.startsWith(PACK)) {
                pack = line.substring(PACK.length()).strip();
            } else if (!line.startsWith("#")) {
                int equals = line.indexOf('=');
                if (equals > 0) {
                    String key = line.substring(0, equals).strip();
                    String value = line.substring(equals + 1).strip();
                    if (!key.isEmpty() && !value.isEmpty()) {
                        values.put(key, value);
                    }
                }
            }
        }
        return new Patch(name, pack, values);
    }

    /** A name as one line of plain text, no longer than MAX_NAME_LENGTH; empty when nothing is left. */
    public static String cleanName(String name) {
        String clean = name.replaceAll("§.?", "").replaceAll("\\p{Cntrl}+", " ").replaceAll(" {2,}", " ").strip();
        return clean.length() > MAX_NAME_LENGTH ? clean.substring(0, MAX_NAME_LENGTH).strip() : clean;
    }

    /** "Patch 0", or the first number after it that is not taken. */
    public static String nextName(Collection<String> taken) {
        Set<String> lower = lower(taken);
        int number = 0;
        while (lower.contains("patch " + number)) {
            number++;
        }
        return "Patch " + number;
    }

    /** The name, or the name with " (2)", " (3)" and so on when it is taken; names are taken whatever their case. */
    public static String unique(String name, Collection<String> taken) {
        Set<String> lower = lower(taken);
        if (!lower.contains(name.toLowerCase(Locale.ROOT))) {
            return name;
        }
        int number = 2;
        while (lower.contains((name + " (" + number + ")").toLowerCase(Locale.ROOT))) {
            number++;
        }
        return name + " (" + number + ")";
    }

    private static Set<String> lower(Collection<String> names) {
        return names.stream().map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
    }

    /** A file name for the patch that Windows, macOS and Linux all accept, without its extension. */
    public static String fileName(String name) {
        String safe = name.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").replaceAll("[. ]+$", "").strip();
        if (safe.isEmpty()) {
            return "_";
        }
        return RESERVED.contains(safe.toLowerCase(Locale.ROOT)) ? "_" + safe : safe;
    }

    /** An option a patch sets away from the pack's default. */
    public record Change(String option, String from, String to) {}

    /** What a patch changes in a pack, in the pack's order, and what it sets that the pack does not have or allow. */
    public record Comparison(List<Change> changes, List<String> missing) {}

    public static Comparison compare(Map<String, String> values, List<PackOptions.Option> options) {
        List<Change> changes = new ArrayList<>();
        Map<String, String> left = new LinkedHashMap<>(values);
        List<String> missing = new ArrayList<>();
        for (PackOptions.Option option : options) {
            String value = left.remove(option.name());
            if (value == null) {
                continue;
            }
            if (!option.allowed().contains(value)) {
                missing.add(option.name());
            } else if (!value.equals(option.defaultValue())) {
                changes.add(new Change(option.name(), option.defaultValue(), value));
            }
        }
        missing.addAll(left.keySet());
        return new Comparison(changes, missing);
    }

    /** The values a patch sets that the pack has, allows and does not already default to. */
    public static Map<String, String> settings(Map<String, String> values, List<PackOptions.Option> options) {
        Map<String, String> settings = new LinkedHashMap<>();
        for (Change change : compare(values, options).changes()) {
            settings.put(change.option(), change.to());
        }
        return settings;
    }
}
