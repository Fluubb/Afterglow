package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What shaders.properties asks the game to stop drawing itself while the pack is on. */
public record PackSettings(boolean cloudsOff, boolean sunOff, boolean moonOff, List<String> warnings) {
    public static final PackSettings NONE = new PackSettings(false, false, false, List.of());

    private static final Pattern LINE = Pattern.compile("^(clouds|sun|moon)\\s*=\\s*(.*)$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static PackSettings parse(String properties) {
        boolean clouds = false;
        boolean sun = false;
        boolean moon = false;
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String where = "shaders.properties:" + (i + 1) + ": ";
            String name = m.group(1);
            String value = m.group(2).strip();
            if (name.equals("clouds")) {
                switch (value) {
                    case "off" -> clouds = true;
                    case "default" -> clouds = false;
                    case "fast", "fancy" -> warnings.add(where + "clouds=" + value + " is not supported; the game's cloud setting stays");
                    default -> warnings.add(where + "clouds '" + value + "' is not 'off', 'fast', 'fancy' or 'default'; ignored");
                }
            } else if (value.equals("true") || value.equals("false")) {
                if (name.equals("sun")) {
                    sun = value.equals("false");
                } else {
                    moon = value.equals("false");
                }
            } else {
                warnings.add(where + name + " '" + value + "' is not 'true' or 'false'; ignored");
            }
        }
        return new PackSettings(clouds, sun, moon, List.copyOf(warnings));
    }
}
