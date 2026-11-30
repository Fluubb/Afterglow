package dev.afterglow.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes the branches of preprocessor conditionals that are not taken, so the rest of Afterglow sees only
 * the code a pack actually uses. Live lines are copied unchanged; dead lines and decided directives become
 * empty lines, so line numbers do not move. A conditional whose condition cannot be evaluated is copied
 * through whole, and macros changed inside it become unknown.
 */
public final class Preprocessor {
    public record Result(String text, List<String> warnings) {}

    private static final Pattern DIRECTIVE = Pattern.compile("^\\s*#\\s*(\\w+)\\s*(.*)$", Pattern.DOTALL);
    private static final Pattern DEFINE = Pattern.compile("^(\\w+)(\\()?(.*)$", Pattern.DOTALL);

    /** One open conditional whose condition was evaluated. */
    private static final class Frame {
        final boolean parentLive;
        boolean live;
        boolean anyTaken;

        Frame(boolean parentLive, boolean taken) {
            this.parentLive = parentLive;
            this.live = parentLive && taken;
            this.anyTaken = taken;
        }
    }

    private Preprocessor() {}

    public static Result process(String text, MacroTable macros, String label) {
        String[] lines = text.split("\n", -1);
        String[] out = new String[lines.length];
        List<String> warnings = new ArrayList<>();
        Deque<Frame> frames = new ArrayDeque<>();
        boolean inComment = false;
        boolean[] commentOpenAfter = new boolean[lines.length];
        int passDepth = 0;      // > 0 while copying an unevaluable conditional through
        // Each macro's definition as this text wrote it, to see a redefinition that differs.
        Map<String, String> definitions = new HashMap<>();
        boolean raw = false;    // true after an imbalance: copy everything

        for (int i = 0; i < lines.length; i++) {
            int first = i;
            boolean live = frames.isEmpty() || frames.peek().live;
            boolean startsInComment = inComment;
            // Join continuation lines of a directive for parsing; comment state is tracked on every physical line.
            // A comment before the # does not stop a line being a directive: "/* note */ #define X" defines X.
            String code = afterLeadingComments(lines[i], startsInComment);
            boolean isDirective = code != null && code.startsWith("#");
            StringBuilder joined = new StringBuilder(isDirective ? code : lines[i]);
            inComment = commentStateAfter(lines[i], inComment);
            commentOpenAfter[i] = inComment;
            while (isDirective && joined.length() > 0 && joined.charAt(joined.length() - 1) == '\\' && i + 1 < lines.length) {
                joined.setLength(joined.length() - 1);
                i++;
                joined.append(' ').append(lines[i]);
                inComment = commentStateAfter(lines[i], inComment);
                commentOpenAfter[i] = inComment;
            }
            int last = i;
            Matcher m = isDirective ? DIRECTIVE.matcher(joined) : null;
            String name = m != null && m.matches() ? m.group(1) : "";
            String rest = m != null && m.matches() ? stripComments(m.group(2)).strip() : "";

            boolean keep;
            String redefined = null;
            if (raw) {
                keep = true;
            } else if (passDepth > 0) {
                keep = true;
                switch (name) {
                    case "if", "ifdef", "ifndef" -> passDepth++;
                    case "endif" -> passDepth--;
                    case "define", "undef" -> markUnknown(macros, rest);
                    default -> { }
                }
            } else {
                switch (name) {
                    case "if", "ifdef", "ifndef" -> {
                        if (!live) {
                            frames.push(new Frame(false, false));
                            keep = false;
                        } else {
                            Long value = condition(name, rest, macros);
                            if (value == null && name.equals("if") && ConditionExpression.unbalanced(rest)) {
                                value = malformed(warnings, label, first, rest);
                            }
                            if (value == null) {
                                warnings.add(label + ":" + (first + 1) + ": condition not evaluated, block left as it is: " + rest);
                                passDepth = 1;
                                keep = true;
                            } else {
                                frames.push(new Frame(true, value != 0));
                                keep = false;
                            }
                        }
                    }
                    case "elif" -> {
                        if (frames.isEmpty()) {
                            raw = imbalance(warnings, label, first, "#elif without #if");
                            keep = true;
                        } else {
                            Frame f = frames.peek();
                            if (!f.parentLive || f.anyTaken) {
                                f.live = false;
                                keep = false;
                            } else {
                                Long value = ConditionExpression.evaluate(rest, macros);
                                if (value == null && ConditionExpression.unbalanced(rest)) {
                                    value = malformed(warnings, label, first, rest);
                                }
                                if (value == null) {
                                    // Every earlier branch was false, so the chain from here is an #if of its own.
                                    warnings.add(label + ":" + (first + 1) + ": condition not evaluated, block left as it is: " + rest);
                                    frames.pop();
                                    passDepth = 1;
                                    out[first] = "#if " + m.group(2).strip();
                                    for (int k = first + 1; k <= last; k++) {
                                        out[k] = "";
                                    }
                                    continue;
                                }
                                f.live = value != 0;
                                f.anyTaken = f.live;
                                keep = false;
                            }
                        }
                    }
                    case "else" -> {
                        if (frames.isEmpty()) {
                            raw = imbalance(warnings, label, first, "#else without #if");
                            keep = true;
                        } else {
                            Frame f = frames.peek();
                            f.live = f.parentLive && !f.anyTaken;
                            f.anyTaken = true;
                            keep = false;
                        }
                    }
                    case "endif" -> {
                        if (frames.isEmpty()) {
                            raw = imbalance(warnings, label, first, "#endif without #if");
                            keep = true;
                        } else {
                            frames.pop();
                            keep = false;
                        }
                    }
                    case "define" -> {
                        keep = live;
                        if (live) {
                            // Not in properties files, which are not compiled and keep their own line numbers.
                            redefined = label.endsWith(".properties") ? null : differingRedefinition(macros, definitions, rest);
                            define(macros, rest);
                        }
                    }
                    case "undef" -> {
                        keep = live;
                        if (live && !rest.isEmpty()) {
                            macros.undefine(rest.split("\\s+")[0]);
                        }
                    }
                    default -> keep = live;
                }
            }
            if (keep && isDirective && last > first && !startsInComment) {
                // A directive written over several lines is put on one, and the lines after it left empty: the
                // game's compiler rejects line continuations at the GLSL versions packs declare.
                StringBuilder whole = new StringBuilder();
                for (int k = first; k <= last; k++) {
                    String line = lines[k];
                    whole.append(k < last ? line.substring(0, line.length() - 1) + " " : line);
                    out[k] = "";
                }
                out[first] = withUndef(whole.toString(), redefined, first);
                continue;
            }
            for (int k = first; k <= last; k++) {
                // A backslash ending a line inside a block comment (ASCII art) means nothing, but the game's
                // compiler rejects line continuations at the GLSL versions packs declare.
                out[k] = !keep ? "" : commentOpenAfter[k] && lines[k].endsWith("\\")
                    ? lines[k].substring(0, lines[k].length() - 1) + " " : lines[k];
            }
            if (keep) {
                out[first] = withUndef(out[first], redefined, first);
            }
        }
        if (!frames.isEmpty() || passDepth > 0) {
            warnings.add(label + ":" + lines.length + ": a conditional is missing its #endif");
        }
        return new Result(String.join("\n", out), List.copyOf(warnings));
    }

    private static boolean imbalance(List<String> warnings, String label, int line, String what) {
        warnings.add(label + ":" + (line + 1) + ": " + what + "; the rest of the file is left as it is");
        return true;
    }

    /**
     * A condition whose parentheses do not match (Pastel: `#if (in(biome, BIOME_SOUL_SAND_VALLEY)`) is false: the
     * game's compiler refuses it, while Iris's preprocessor goes on without taking the block.
     */
    private static Long malformed(List<String> warnings, String label, int line, String rest) {
        warnings.add(label + ":" + (line + 1) + ": malformed condition taken as false: " + rest);
        return 0L;
    }

    private static Long condition(String directive, String rest, MacroTable macros) {
        if (directive.equals("if")) {
            return ConditionExpression.evaluate(rest, macros);
        }
        String name = rest.split("\\s+")[0];
        if (name.isEmpty() || macros.isUnknown(name)) {
            return null;
        }
        boolean defined = macros.isDefined(name);
        return (directive.equals("ifdef") ? defined : !defined) ? 1L : 0L;
    }

    /**
     * The name of a macro this #define gives a different definition from the one in force, or null. The game's
     * compiler refuses that; Iris's preprocessor (JCPP) warns and takes the new one, as packs expect (Bloop defines
     * TILT_ANGLE twice). A macro whose earlier text is not known here (one that takes arguments, defined before
     * this text) counts as the same.
     */
    private static String differingRedefinition(MacroTable macros, Map<String, String> definitions, String rest) {
        Matcher m = DEFINE.matcher(rest);
        if (!m.matches()) {
            return null;
        }
        String name = m.group(1);
        String definition = ((m.group(2) != null ? "(" : " ") + m.group(3)).replaceAll("\\s+", " ").strip();
        String before = definitions.put(name, definition);
        if (before == null && macros.isDefined(name) && !macros.isUnknown(name) && !"(".equals(macros.textOf(name))) {
            before = macros.textOf(name).replaceAll("\\s+", " ").strip();
        }
        return before != null && macros.isDefined(name) && !before.equals(definition) ? name : null;
    }

    /**
     * A redefinition is preceded by #undef on the same output line, and a #line keeps the lines after it where they
     * were (the programs are compiled at GLSL 330 or later, where #line N numbers the next line N).
     */
    private static String withUndef(String line, String redefined, int index) {
        return redefined == null ? line : "#undef " + redefined + "\n#line " + (index + 1) + "\n" + line;
    }

    private static void define(MacroTable macros, String rest) {
        Matcher m = DEFINE.matcher(rest);
        if (!m.matches()) {
            return;
        }
        if (m.group(2) != null) {
            // Takes arguments: it is defined, but it has no value a condition could use.
            macros.define(m.group(1), "(");
        } else {
            macros.define(m.group(1), m.group(3).strip());
        }
    }

    private static void markUnknown(MacroTable macros, String rest) {
        Matcher m = DEFINE.matcher(rest);
        if (m.matches()) {
            macros.markUnknown(m.group(1));
        }
    }

    private static String stripComments(String s) {
        return s.replaceAll("/\\*.*?\\*/", " ").replaceAll("//.*", " ");
    }

    /**
     * The line without its leading white space and block comments, or null when a block comment that is open at
     * the start of the line, or opened before any code on it, does not close on it.
     */
    private static String afterLeadingComments(String line, boolean inComment) {
        int i = 0;
        while (true) {
            if (inComment) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    return null;
                }
                i = end + 2;
                inComment = false;
            }
            while (i < line.length() && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
                i++;
            }
            if (!line.startsWith("/*", i)) {
                return line.substring(i);
            }
            inComment = true;
            i += 2;
        }
    }

    /** Whether a block comment is open after this line, given whether one was open before it. */
    private static boolean commentStateAfter(String line, boolean inComment) {
        int i = 0;
        while (i < line.length()) {
            if (inComment) {
                int end = line.indexOf("*/", i);
                if (end < 0) {
                    return true;
                }
                inComment = false;
                i = end + 2;
            } else {
                int block = line.indexOf("/*", i);
                int lineComment = line.indexOf("//", i);
                if (block < 0 || (lineComment >= 0 && lineComment < block)) {
                    return false;
                }
                inComment = true;
                i = block + 2;
            }
        }
        return inComment;
    }
}
