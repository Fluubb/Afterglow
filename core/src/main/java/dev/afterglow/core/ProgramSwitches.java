package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The program.<name>.enabled lines of shaders.properties. A value is true, false, or an expression of option
 * names with !, &&, || and parentheses, as OptiFine reads it: a name is true when that option is defined.
 */
public record ProgramSwitches(Set<String> disabled, List<String> warnings) {
    public static final ProgramSwitches NONE = new ProgramSwitches(Set.of(), List.of());

    private static final Pattern LINE = Pattern.compile("^program\\.([\\w/+-]+)\\.enabled\\s*=\\s*(.*)$");
    private static final Pattern TOKEN = Pattern.compile("\\s*(&&|\\|\\||[!()]|\\w+)");

    /**
     * properties is the text of shaders.properties after its conditionals have been evaluated; defined is every
     * macro defined for the pack, its switched-on options among them.
     */
    public static ProgramSwitches parse(String properties, Set<String> defined) {
        Set<String> disabled = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String value = m.group(2).strip();
            Boolean enabled = new Expression(value, defined).evaluate();
            if (enabled == null) {
                warnings.add("shaders.properties:" + (i + 1) + ": program." + m.group(1) + ".enabled = " + value
                    + " is not an expression of option names Afterglow can read; the program stays enabled");
            } else if (enabled) {
                disabled.remove(m.group(1));
            } else {
                disabled.add(m.group(1));
            }
        }
        return new ProgramSwitches(Set.copyOf(disabled), List.copyOf(warnings));
    }

    /** folder is the dimension folder the program file was found in, or empty for the shaders root. */
    public boolean isDisabled(String folder, String program) {
        return disabled.contains(folder.isEmpty() ? program : folder + "/" + program);
    }

    /** or := and ('||' and)*; and := not ('&&' not)*; not := '!' not | '(' or ')' | name. */
    private static final class Expression {
        private final List<String> tokens = new ArrayList<>();
        private final Set<String> defined;
        private boolean malformed;
        private int pos;

        Expression(String text, Set<String> defined) {
            this.defined = defined;
            Matcher m = TOKEN.matcher(text);
            int end = 0;
            while (m.lookingAt()) {
                tokens.add(m.group(1));
                end = m.end();
                m.region(end, text.length());
            }
            malformed = !text.substring(end).isBlank() || tokens.isEmpty();
        }

        /** Null when the text is not such an expression. */
        Boolean evaluate() {
            if (malformed) {
                return null;
            }
            boolean value = or();
            return malformed || pos != tokens.size() ? null : value;
        }

        private boolean or() {
            boolean value = and();
            while (take("||")) {
                value |= and();
            }
            return value;
        }

        private boolean and() {
            boolean value = not();
            while (take("&&")) {
                value &= not();
            }
            return value;
        }

        private boolean not() {
            if (take("!")) {
                return !not();
            }
            if (take("(")) {
                boolean value = or();
                malformed |= !take(")");
                return value;
            }
            if (pos >= tokens.size() || !Character.isLetterOrDigit(tokens.get(pos).charAt(0)) && tokens.get(pos).charAt(0) != '_') {
                malformed = true;
                return false;
            }
            String name = tokens.get(pos++);
            return name.equals("true") || !name.equals("false") && defined.contains(name);
        }

        private boolean take(String token) {
            if (pos < tokens.size() && tokens.get(pos).equals(token)) {
                pos++;
                return true;
            }
            return false;
        }
    }
}
