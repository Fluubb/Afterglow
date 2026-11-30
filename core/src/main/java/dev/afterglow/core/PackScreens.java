package dev.afterglow.core;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How a pack lays its options out for a player, from shaders.properties: the main screen (screen=), the
 * sub-screens it links to (screen.NAME=), how many columns each has, which options are sliders, and the
 * profiles (profile.NAME=) that set several options at once.
 */
public final class PackScreens {
    public enum Kind { OPTION, LINK, EMPTY, PROFILE, REST }

    /** One cell of a page: an option or a linked page by name, an empty cell, the profile button, or "every other option". */
    public record Item(Kind kind, String name) {}

    public record Page(String name, int columns, List<Item> items) {}

    /** The name of the main page. */
    public static final String MAIN = "";
    public static final PackScreens NONE = new PackScreens(Map.of(), Set.of(), new LinkedHashMap<>());

    private static final int DEFAULT_COLUMNS = 2;

    private final Map<String, Page> pages;
    private final Set<String> sliders;
    /** Each profile's settings, by option name, in the order the pack lists its profiles. */
    private final LinkedHashMap<String, Map<String, String>> profiles;

    private PackScreens(Map<String, Page> pages, Set<String> sliders, LinkedHashMap<String, Map<String, String>> profiles) {
        this.pages = pages;
        this.sliders = sliders;
        this.profiles = profiles;
    }

    public static PackScreens parse(String properties) {
        if (properties == null) {
            return NONE;
        }
        Map<String, String> lists = new LinkedHashMap<>();
        Map<String, Integer> columns = new LinkedHashMap<>();
        Map<String, String> profileLines = new LinkedHashMap<>();
        Set<String> sliders = new HashSet<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            StringBuilder joined = new StringBuilder(lines[i].strip());
            while (joined.length() > 0 && joined.charAt(joined.length() - 1) == '\\' && i + 1 < lines.length) {
                joined.setLength(joined.length() - 1);
                joined.append(' ').append(lines[++i].strip());
            }
            String line = joined.toString();
            int eq = line.indexOf('=');
            if (eq <= 0 || line.startsWith("#")) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            String value = line.substring(eq + 1).strip();
            if (key.equals("screen")) {
                lists.putIfAbsent(MAIN, value);
            } else if (key.equals("screen.columns") || key.startsWith("screen.") && key.endsWith(".columns")) {
                String page = key.equals("screen.columns") ? MAIN : key.substring("screen.".length(), key.length() - ".columns".length());
                try {
                    columns.putIfAbsent(page, Math.max(1, Math.min(6, Integer.parseInt(value))));
                } catch (NumberFormatException e) {
                    // The default stays.
                }
            } else if (key.startsWith("screen.")) {
                lists.putIfAbsent(key.substring("screen.".length()), value);
            } else if (key.equals("sliders")) {
                for (String token : value.split("\\s+")) {
                    if (!token.isEmpty()) {
                        sliders.add(token);
                    }
                }
            } else if (key.startsWith("profile.")) {
                profileLines.putIfAbsent(key.substring("profile.".length()), value);
            }
        }
        Map<String, Page> pages = new LinkedHashMap<>();
        for (Map.Entry<String, String> list : lists.entrySet()) {
            List<Item> items = new ArrayList<>();
            for (String token : list.getValue().split("\\s+")) {
                if (token.isEmpty()) {
                    continue;
                }
                if (token.equals("<empty>")) {
                    items.add(new Item(Kind.EMPTY, ""));
                } else if (token.equals("<profile>")) {
                    items.add(new Item(Kind.PROFILE, ""));
                } else if (token.equals("*")) {
                    items.add(new Item(Kind.REST, ""));
                } else if (token.startsWith("[") && token.endsWith("]") && token.length() > 2) {
                    items.add(new Item(Kind.LINK, token.substring(1, token.length() - 1)));
                } else {
                    items.add(new Item(Kind.OPTION, token));
                }
            }
            pages.put(list.getKey(), new Page(list.getKey(), columns.getOrDefault(list.getKey(), DEFAULT_COLUMNS), List.copyOf(items)));
        }
        LinkedHashMap<String, Map<String, String>> profiles = new LinkedHashMap<>();
        for (String name : profileLines.keySet()) {
            Map<String, String> settings = new LinkedHashMap<>();
            resolve(name, profileLines, settings, new HashSet<>());
            profiles.put(name, settings);
        }
        return new PackScreens(pages, sliders, profiles);
    }

    /** A profile's settings in order, a later one replacing an earlier; another profile named in it is taken whole. */
    private static void resolve(String name, Map<String, String> lines, Map<String, String> into, Set<String> seen) {
        String line = lines.get(name);
        if (line == null || !seen.add(name)) {
            return;
        }
        for (String token : line.split("\\s+")) {
            if (token.isEmpty()) {
                continue;
            }
            if (token.startsWith("profile.")) {
                resolve(token.substring("profile.".length()), lines, into, seen);
            } else if (token.startsWith("program.") || token.startsWith("!program.")) {
                // Switching programs is not an option's business.
                continue;
            } else if (token.startsWith("!")) {
                into.put(token.substring(1), "false");
            } else {
                // OptiFine writes a value as NAME:value; NAME=value is also read.
                int eq = token.indexOf('=');
                if (eq <= 0) {
                    eq = token.indexOf(':');
                }
                if (eq > 0) {
                    into.put(token.substring(0, eq), token.substring(eq + 1));
                } else {
                    into.put(token, "true");
                }
            }
        }
    }

    /** True when the pack lays out a main screen. */
    public boolean hasPages() {
        return pages.containsKey(MAIN);
    }

    /** A page by name, or null. */
    public Page page(String name) {
        return pages.get(name);
    }

    public boolean slider(String option) {
        return sliders.contains(option);
    }

    public List<String> profileNames() {
        return List.copyOf(profiles.keySet());
    }

    /** What a profile sets, by option name. */
    public Map<String, String> profile(String name) {
        return profiles.getOrDefault(name, Map.of());
    }

    /**
     * The first profile every setting of which the values agree with, or null. A setting for something that is
     * not among the values (not an option this mod can change) is passed over.
     */
    public String profileOf(Map<String, String> values) {
        for (Map.Entry<String, Map<String, String>> profile : profiles.entrySet()) {
            boolean matches = false;
            boolean differs = false;
            for (Map.Entry<String, String> setting : profile.getValue().entrySet()) {
                String value = values.get(setting.getKey());
                if (value != null) {
                    matches = true;
                    differs |= !value.equals(setting.getValue());
                }
            }
            if (matches && !differs) {
                return profile.getKey();
            }
        }
        return null;
    }

    /** The options of a list that no page shows, in the list's order: what a page's "*" stands for. */
    public List<String> unplaced(Collection<String> options) {
        Set<String> placed = new HashSet<>();
        for (Page page : pages.values()) {
            for (Item item : page.items()) {
                if (item.kind() == Kind.OPTION) {
                    placed.add(item.name());
                }
            }
        }
        List<String> rest = new ArrayList<>();
        for (String option : options) {
            if (!placed.contains(option)) {
                rest.add(option);
            }
        }
        return rest;
    }
}
