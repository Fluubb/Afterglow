package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which of a pack's options are "mood": they cost nothing to change and reach the shaders as custom uniforms that
 * follow the option live, without a reload. Declared on comment lines of shaders.properties, which other loaders
 * ignore: {@code # afterglow.kind.NAME = mood}. Every other option is "performance".
 */
public final class OptionKinds {
    public static final OptionKinds NONE = new OptionKinds(List.of(), List.of());

    private static final Pattern LINE = Pattern.compile("^#\\s*afterglow\\.kind\\.(\\w+)\\s*=\\s*(\\S+)\\s*$");

    private final List<String> mood;
    private final Set<String> moodSet;
    private final List<String> warnings;

    private OptionKinds(List<String> mood, List<String> warnings) {
        this.mood = mood;
        this.moodSet = Set.copyOf(mood);
        this.warnings = warnings;
    }

    public static OptionKinds parse(String properties, List<PackOptions.Option> options) {
        if (properties == null) {
            return NONE;
        }
        Set<String> marked = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String name = m.group(1);
            String kind = m.group(2);
            String where = "shaders.properties:" + (i + 1) + ": afterglow.kind." + name;
            if (kind.equals("performance")) {
                continue;
            }
            if (!kind.equals("mood")) {
                warnings.add(where + " has the kind " + kind + ", which is neither mood nor performance; it is performance");
                continue;
            }
            PackOptions.Option option = options.stream().filter(o -> o.name().equals(name)).findFirst().orElse(null);
            if (option == null) {
                warnings.add(where + " names no option of the pack; ignored");
            } else if (!option.toggle() && !option.allowed().stream().allMatch(OptionKinds::numeric)) {
                warnings.add(where + " has values that are not numbers, so it cannot be live; it is performance");
            } else {
                marked.add(name);
            }
        }
        List<String> mood = options.stream().map(PackOptions.Option::name).filter(marked::contains).toList();
        return new OptionKinds(mood, List.copyOf(warnings));
    }

    private static boolean numeric(String value) {
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public List<String> mood() {
        return mood;
    }

    public boolean isMood(String name) {
        return moodSet.contains(name);
    }

    public List<String> warnings() {
        return warnings;
    }
}
