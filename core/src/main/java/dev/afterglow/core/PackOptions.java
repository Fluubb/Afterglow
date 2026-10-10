package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A pack's user-facing options: the defines it lets a player change, and the player's overrides for them. */
public final class PackOptions {
    public record Option(String name, boolean toggle, String defaultValue, List<String> allowed, String file) {}

    public record Checked(Map<String, String> accepted, List<String> rejected) {}

    public static final PackOptions NONE = new PackOptions(new LinkedHashMap<>());

    /** `#define NAME value // ... [a b c]`: groups are prefix, name, gap, value, rest (with the list). */
    private static final Pattern VALUE =
        Pattern.compile("^([ \\t]*#define[ \\t]+)(\\w+)([ \\t]+)(\\S+)([ \\t]*//.*\\[([^\\]]*)\\].*)$");
    /** `#define NAME` or `//#define NAME`, optionally with a trailing comment. */
    private static final Pattern TOGGLE =
        Pattern.compile("^([ \\t]*)(//[ \\t]*)?(#define[ \\t]+)(\\w+)([ \\t]*(//.*)?)$");
    private static final List<String> BOOLEANS = List.of("true", "false");

    private final Map<String, Option> byName;

    private PackOptions(Map<String, Option> byName) {
        this.byName = byName;
    }

    public static PackOptions discover(Map<String, String> sourcesByPath, String shadersProperties) {
        Set<String> onScreens = shadersProperties == null ? null : screenNames(shadersProperties);
        Map<String, Option> found = new LinkedHashMap<>();
        for (Map.Entry<String, String> source : sourcesByPath.entrySet()) {
            for (String line : source.getValue().split("\n", -1)) {
                Matcher value = VALUE.matcher(line);
                if (value.matches()) {
                    List<String> allowed = List.of(value.group(6).strip().split("\\s+"));
                    found.putIfAbsent(value.group(2),
                        new Option(value.group(2), false, value.group(4), allowed, source.getKey()));
                    continue;
                }
                Matcher toggle = TOGGLE.matcher(line);
                if (toggle.matches() && (onScreens == null || onScreens.contains(toggle.group(4)))) {
                    found.putIfAbsent(toggle.group(4), new Option(toggle.group(4), true,
                        toggle.group(2) == null ? "true" : "false", BOOLEANS, source.getKey()));
                }
            }
        }
        return new PackOptions(found);
    }

    /** Every name listed in a screen, screen.NAME or sliders key of shaders.properties. */
    private static Set<String> screenNames(String properties) {
        Set<String> names = new HashSet<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            StringBuilder joined = new StringBuilder(lines[i].strip());
            while (joined.length() > 0 && joined.charAt(joined.length() - 1) == '\\' && i + 1 < lines.length) {
                joined.setLength(joined.length() - 1);
                joined.append(' ').append(lines[++i].strip());
            }
            String line = joined.toString();
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            if (key.equals("screen") || key.startsWith("screen.") || key.equals("sliders")) {
                if (key.endsWith(".columns")) {
                    continue;
                }
                for (String token : line.substring(eq + 1).strip().split("\\s+")) {
                    if (!token.isEmpty() && Character.isLetter(token.charAt(0))) {
                        names.add(token);
                    }
                }
            }
        }
        return names;
    }

    public List<Option> options() {
        return List.copyOf(byName.values());
    }

    public Checked check(Map<String, String> overrides) {
        Map<String, String> accepted = new LinkedHashMap<>();
        List<String> rejected = new ArrayList<>();
        for (Map.Entry<String, String> override : overrides.entrySet()) {
            Option option = byName.get(override.getKey());
            if (option == null) {
                rejected.add("option " + override.getKey() + " is not an option of this pack");
            } else if (!option.allowed().contains(override.getValue())) {
                rejected.add("option " + option.name() + " cannot be '" + override.getValue() + "' (allowed: "
                    + (option.toggle() ? "true or false" : String.join(" ", option.allowed())) + ")");
            } else {
                accepted.put(option.name(), override.getValue());
            }
        }
        return new Checked(accepted, List.copyOf(rejected));
    }

    /** Rewrites the define lines of overridden options in one file's text. Nothing else changes. */
    public String apply(String fileText, Map<String, String> accepted) {
        if (accepted.isEmpty()) {
            return fileText;
        }
        String[] lines = fileText.split("\n", -1);
        boolean changed = false;
        for (int i = 0; i < lines.length; i++) {
            Matcher value = VALUE.matcher(lines[i]);
            if (value.matches()) {
                String override = accepted.get(value.group(2));
                Option option = byName.get(value.group(2));
                if (override != null && option != null && !option.toggle() && !override.equals(value.group(4))) {
                    lines[i] = value.group(1) + value.group(2) + value.group(3) + override + value.group(5);
                    changed = true;
                }
                continue;
            }
            Matcher toggle = TOGGLE.matcher(lines[i]);
            if (toggle.matches()) {
                String override = accepted.get(toggle.group(4));
                Option option = byName.get(toggle.group(4));
                if (override != null && option != null && option.toggle()) {
                    boolean on = toggle.group(2) == null;
                    boolean wanted = override.equals("true");
                    if (on != wanted) {
                        lines[i] = toggle.group(1) + (wanted ? "" : "//") + toggle.group(3) + toggle.group(4) + toggle.group(5);
                        changed = true;
                    }
                }
            }
        }
        return changed ? String.join("\n", lines) : fileText;
    }

    /** The options as macros, for evaluating conditionals outside the shader sources (block.properties). */
    public Map<String, String> macroValues(Map<String, String> accepted) {
        Map<String, String> macros = new LinkedHashMap<>();
        for (Option option : byName.values()) {
            String current = accepted.getOrDefault(option.name(), option.defaultValue());
            if (!option.toggle()) {
                macros.put(option.name(), current);
            } else if (current.equals("true")) {
                macros.put(option.name(), "");
            }
        }
        return macros;
    }

    public String report(Map<String, String> accepted) {
        StringBuilder sb = new StringBuilder("# Options of the loaded shader pack. Override them under \"options\" in afterglow.json.\n");
        for (Option option : byName.values()) {
            sb.append(option.name()).append(" = ").append(accepted.getOrDefault(option.name(), option.defaultValue()))
                .append("   (default ").append(option.defaultValue()).append("; allowed: ")
                .append(String.join(" ", option.allowed())).append(")\n");
        }
        return sb.toString();
    }
}
