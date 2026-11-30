package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates the integer expression of an #if or #elif the way a C preprocessor does. Returns null whenever
 * the value cannot be known: the caller must then leave the conditional alone.
 */
public final class ConditionExpression {
    /** A macro whose text names macros that name macros ... is given up on after this many replacements. */
    private static final int MAX_EXPANSIONS = 256;

    /** Thrown internally for "cannot evaluate"; never escapes evaluate(). */
    private static final class Unknown extends RuntimeException {
        Unknown() {
            super(null, null, false, false);
        }
    }

    private final List<String> tokens;
    private final MacroTable macros;
    private int pos;
    private int expansions;
    private boolean sawEmpty;
    private boolean sawUnknown;
    /** The parser of the evaluation running on this thread, for its catch block. */
    private static final ThreadLocal<ConditionExpression> parserState = new ThreadLocal<>();

    private ConditionExpression(List<String> tokens, MacroTable macros) {
        this.tokens = tokens;
        this.macros = macros;
    }

    public static Long evaluate(String expression, MacroTable macros) {
        try {
            ConditionExpression parser = new ConditionExpression(tokenize(expression), macros);
            parserState.set(parser);
            if (parser.tokens.isEmpty()) {
                throw new Unknown();
            }
            long value = parser.ternary(true);
            if (parser.pos != parser.tokens.size()) {
                throw new Unknown();
            }
            return value;
        } catch (Unknown e) {
            // An expression broken only by a macro with no text (`#if !TAA_FAST` with `#define TAA_FAST`, Bloop) is
            // false: the game's compiler refuses it, and Iris's preprocessor goes on without the block.
            return parserState.get() != null && parserState.get().sawEmpty && !parserState.get().sawUnknown ? 0L : null;
        } finally {
            parserState.remove();
        }
    }

    /** True when the expression's parentheses do not match (comments left out). */
    public static boolean unbalanced(String expression) {
        int depth = 0;
        for (char c : expression.replaceAll("/\\*.*?\\*/", " ").replaceAll("//.*", " ").toCharArray()) {
            depth += c == '(' ? 1 : c == ')' ? -1 : 0;
            if (depth < 0) {
                return true;
            }
        }
        return depth != 0;
    }

    private static List<String> tokenize(String s) {
        String text = s.replaceAll("/\\*.*?\\*/", " ").replaceAll("//.*", " ");
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (Character.isLetterOrDigit(c) || c == '_' || c == '.') {
                int j = i;
                while (j < text.length() && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '_'
                        || text.charAt(j) == '.')) {
                    j++;
                }
                out.add(text.substring(i, j));
                i = j;
            } else {
                String two = i + 1 < text.length() ? text.substring(i, i + 2) : "";
                if (two.equals("&&") || two.equals("||") || two.equals("==") || two.equals("!=") || two.equals("<=")
                        || two.equals(">=") || two.equals("<<") || two.equals(">>")) {
                    out.add(two);
                    i += 2;
                } else if ("()!~+-*/%<>&^|?:".indexOf(c) >= 0) {
                    out.add(String.valueOf(c));
                    i++;
                } else {
                    throw new Unknown();
                }
            }
        }
        return out;
    }

    private String peek() {
        return pos < tokens.size() ? tokens.get(pos) : "";
    }

    private boolean accept(String token) {
        if (peek().equals(token)) {
            pos++;
            return true;
        }
        return false;
    }

    // Each level takes `live`: when false the sub-expression is parsed but its value does not matter, so
    // unknown macros inside it are not an error.

    private long ternary(boolean live) {
        long condition = logicalOr(live);
        if (!accept("?")) {
            return condition;
        }
        long whenTrue = ternary(live && condition != 0);
        if (!accept(":")) {
            throw new Unknown();
        }
        long whenFalse = ternary(live && condition == 0);
        return condition != 0 ? whenTrue : whenFalse;
    }

    private long logicalOr(boolean live) {
        long left = logicalAnd(live);
        while (accept("||")) {
            long right = logicalAnd(live && left == 0);
            left = (left != 0 || right != 0) ? 1 : 0;
        }
        return left;
    }

    private long logicalAnd(boolean live) {
        long left = bitOr(live);
        while (accept("&&")) {
            long right = bitOr(live && left != 0);
            left = (left != 0 && right != 0) ? 1 : 0;
        }
        return left;
    }

    private long bitOr(boolean live) {
        long left = bitXor(live);
        while (peek().equals("|")) {
            pos++;
            left |= bitXor(live);
        }
        return left;
    }

    private long bitXor(boolean live) {
        long left = bitAnd(live);
        while (accept("^")) {
            left ^= bitAnd(live);
        }
        return left;
    }

    private long bitAnd(boolean live) {
        long left = equality(live);
        while (peek().equals("&")) {
            pos++;
            left &= equality(live);
        }
        return left;
    }

    private long equality(boolean live) {
        long left = relational(live);
        while (true) {
            if (accept("==")) {
                left = left == relational(live) ? 1 : 0;
            } else if (accept("!=")) {
                left = left != relational(live) ? 1 : 0;
            } else {
                return left;
            }
        }
    }

    private long relational(boolean live) {
        long left = shift(live);
        while (true) {
            if (accept("<=")) {
                left = left <= shift(live) ? 1 : 0;
            } else if (accept(">=")) {
                left = left >= shift(live) ? 1 : 0;
            } else if (accept("<")) {
                left = left < shift(live) ? 1 : 0;
            } else if (accept(">")) {
                left = left > shift(live) ? 1 : 0;
            } else {
                return left;
            }
        }
    }

    private long shift(boolean live) {
        long left = additive(live);
        while (true) {
            if (accept("<<")) {
                left <<= additive(live);
            } else if (accept(">>")) {
                left >>= additive(live);
            } else {
                return left;
            }
        }
    }

    private long additive(boolean live) {
        long left = multiplicative(live);
        while (true) {
            if (accept("+")) {
                left += multiplicative(live);
            } else if (accept("-")) {
                left -= multiplicative(live);
            } else {
                return left;
            }
        }
    }

    private long multiplicative(boolean live) {
        long left = unary(live);
        while (true) {
            if (accept("*")) {
                left *= unary(live);
            } else if (accept("/")) {
                left = left / divisor(live);
            } else if (accept("%")) {
                left = left % divisor(live);
            } else {
                return left;
            }
        }
    }

    /** A zero divisor makes the expression unevaluable, unless this side's value does not matter. */
    private long divisor(boolean live) {
        long right = unary(live);
        if (right == 0) {
            if (live) {
                throw new Unknown();
            }
            return 1;
        }
        return right;
    }

    private long unary(boolean live) {
        if (accept("!")) {
            return unary(live) == 0 ? 1 : 0;
        }
        if (accept("-")) {
            return -unary(live);
        }
        if (accept("+")) {
            return unary(live);
        }
        if (accept("~")) {
            return ~unary(live);
        }
        return primary(live);
    }

    private long primary(boolean live) {
        if (accept("(")) {
            long value = ternary(live);
            if (!accept(")")) {
                throw new Unknown();
            }
            return value;
        }
        String token = peek();
        if (token.isEmpty()) {
            throw new Unknown();
        }
        pos++;
        if (token.equals("defined")) {
            boolean parens = accept("(");
            String name = peek();
            if (name.isEmpty() || !isIdentifier(name)) {
                throw new Unknown();
            }
            pos++;
            if (parens && !accept(")")) {
                throw new Unknown();
            }
            if (macros.isUnknown(name)) {
                if (live) {
                    sawUnknown = true;
                    throw new Unknown();
                }
                return 0;
            }
            return macros.isDefined(name) ? 1 : 0;
        }
        if (Character.isDigit(token.charAt(0))
                || (token.charAt(0) == '.' && token.length() > 1 && Character.isDigit(token.charAt(1)))) {
            return number(token);
        }
        if (!isIdentifier(token)) {
            throw new Unknown();
        }
        if (peek().equals("(")) {
            // A macro that takes arguments: not evaluated here.
            sawUnknown = true;
            throw new Unknown();
        }
        if (macros.isUnknown(token)) {
            if (live) {
                sawUnknown = true;
                throw new Unknown();
            }
            return 0;
        }
        String text = macros.textOf(token);
        if (text == null) {
            return 0;
        }
        if (text.isBlank()) {
            // `#define TAA_USE_YCOCG` then `#if TAA_USE_YCOCG` (Bloop): an error in C; see evaluate.
            sawEmpty = true;
            if (tokens.size() == 1) {
                pos = tokens.size();
                return 0;
            }
        }
        if (!live) {
            return 0;
        }
        // As in C, the macro's text replaces its name in the token list, so "2 + 1" joins the precedence of
        // whatever surrounds it. Parsing resumes at unary level: the text may start with a sign.
        if (++expansions > MAX_EXPANSIONS) {
            throw new Unknown();
        }
        tokens.remove(pos - 1);
        tokens.addAll(pos - 1, tokenize(text));
        pos--;
        return unary(live);
    }

    private static boolean isIdentifier(String token) {
        if (!(Character.isLetter(token.charAt(0)) || token.charAt(0) == '_')) {
            return false;
        }
        return token.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_');
    }

    private static long number(String token) {
        if (token.matches("\\d+\\.\\d*[fF]?|\\d*\\.\\d+[fF]?|\\d+[fF]")) {
            // Not C, but how Iris's preprocessor (JCPP) reads a float: its whole part. A pack writes
            // `#if AMBIENT_CEL_AMOUNT != 0` with the macro 0.0 (I Like Vanilla); the compiler refuses floats in #if.
            return (long) Double.parseDouble(token.replaceAll("[fF]$", ""));
        }
        String digits = token;
        while (!digits.isEmpty() && "uUlL".indexOf(digits.charAt(digits.length() - 1)) >= 0) {
            digits = digits.substring(0, digits.length() - 1);
        }
        try {
            if (digits.startsWith("0x") || digits.startsWith("0X")) {
                return Long.parseLong(digits.substring(2), 16);
            }
            if (digits.length() > 1 && digits.startsWith("0")) {
                return Long.parseLong(digits.substring(1), 8);
            }
            return Long.parseLong(digits);
        } catch (NumberFormatException e) {
            throw new Unknown();
        }
    }
}
