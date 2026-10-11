package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The program.<name>.enabled lines of shaders.properties. Only the literals true and false are understood. */
public record ProgramSwitches(Set<String> disabled, List<String> warnings) {
    public static final ProgramSwitches NONE = new ProgramSwitches(Set.of(), List.of());

    private static final Pattern LINE = Pattern.compile("^program\\.([\\w/+-]+)\\.enabled\\s*=\\s*(.*)$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static ProgramSwitches parse(String properties) {
        Set<String> disabled = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String value = m.group(2).strip();
            if (value.equals("false")) {
                disabled.add(m.group(1));
            } else if (value.equals("true")) {
                disabled.remove(m.group(1));
            } else {
                warnings.add("shaders.properties:" + (i + 1) + ": program." + m.group(1) + ".enabled = " + value
                    + " is an expression Afterglow does not evaluate; the program stays enabled");
            }
        }
        return new ProgramSwitches(Set.copyOf(disabled), List.copyOf(warnings));
    }

    /** folder is the dimension folder the program file was found in, or empty for the shaders root. */
    public boolean isDisabled(String folder, String program) {
        return disabled.contains(folder.isEmpty() ? program : folder + "/" + program);
    }
}
