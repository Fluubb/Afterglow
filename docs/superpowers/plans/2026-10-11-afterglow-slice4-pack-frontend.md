# Afterglow Slice 4 (Pack Front-End) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Afterglow reads a shader pack the way the pack means to be read: preprocessor conditionals are evaluated so only live code counts, pack options have their defaults or the player's overrides from the config file, and programs come from the current dimension's folder.

**Architecture:** All new logic is game-independent and lives in `core`: a conditional-stripping preprocessor with an integer expression evaluator, option discovery and override rewriting, and dimension-folder mapping. `ShaderPackLoader` applies them in order (overrides while reading files, folder choice, include expansion, conditionals) so everything downstream sees live code only. The mod supplies the macro table, the dimension and the overrides, and reloads when the dimension changes.

**Tech Stack:** Java 25 bytecode built with JDK 26, Gradle 9.7.1, Fabric Loom 1.18-SNAPSHOT, Minecraft 26.3, Gson (shipped with the game), LWJGL shaderc 3.4.3, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-11-afterglow-slice4-pack-frontend-design.md`

## Global Constraints

- Minecraft 26.3, Fabric only. No Fabric API, no native code, no new libraries.
- `dev.afterglow.core` has no game imports; game code lives in `dev.afterglow.mod`.
- No rendering feature is added and the per-frame path is not changed.
- A conditional is stripped only when its condition was evaluated. A condition that cannot be evaluated passes its whole block through unchanged. Never strip on a guess.
- The preprocessor preserves line count exactly, and keeps comments of live code.
- A bad override, an unevaluable condition or an unbalanced conditional never fails a pack. A failing pack never crashes the game.
- Afterglow does not define `IS_IRIS`, `IRIS_VERSION` or any `IRIS_FEATURE_*` macro.
- The slice 1 to 3 test packs and their 137 tests behave exactly as before.
- Budget: Complementary Reimagined's overworld programs load through core (read, overrides, includes, conditionals, rewrite, validation) in under two seconds on the development machine. A miss is reported to the user, who decides.
- Build with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`. Core tests: `./gradlew :core:test`. Everything: `./gradlew :core:test build`.
- Write Java and Python helper files with the Write tool, not shell heredocs: this machine's Git Bash mangles backslashes and apostrophes in long heredocs.
- Commit after every task. End every commit message with the attribution lines used in this repository's existing commits.

## Review Focus

1. A condition whose value depends on a macro defined inside an unevaluable block must not be evaluated. Test in Task 2.
2. `#elif` after an unevaluable `#elif`, and an unevaluable `#elif` after false branches, must leave valid, equivalent GLSL. Test in Task 2.
3. A `#define` inside a block comment, and a `#if` continued over two lines with a backslash, must be handled. Test in Task 2.
4. An override must change only its option's line: same file length in lines, every other byte identical. Test in Task 3.
5. An `#include` from an entry file inside a dimension folder, using a path relative to that folder, must resolve. Test in Task 4.

## File Structure

```
core/src/main/java/dev/afterglow/core/
  MacroTable.java           defined macros and macros of unknown state
  ConditionExpression.java  integer #if expression evaluator
  Preprocessor.java         strips dead conditional branches, keeps line count
  PackOptions.java          option discovery, override validation and rewriting
  DimensionFolders.java     dimension.properties -> folder for a dimension id
  LoadContext.java          dimension, overrides and macros for one load
  PackFiles.java            (modify) list files; text transform on read
  ShaderPack.java           (modify) + options, macros, warnings, folder
  ShaderPackLoader.java     (modify) applies all of the above
  BlockProperties.java      (modify) no preprocessor-line counting
  PackCompiler.java         (modify) prepends the macros to compiled sources
core/src/test/java/dev/afterglow/core/
  ConditionExpressionTest.java, PreprocessorTest.java, PackOptionsTest.java,
  DimensionFoldersTest.java, FrontendLoadTest.java
testpacks/afterglow-frontend-test/shaders/   dimension folders, options, dead branches
src/main/java/dev/afterglow/mod/
  StandardMacros.java       macro table from game version, OS and GPU vendor
  AfterglowConfig.java      (modify) options, defines, undefines
  PackManager.java          (modify) load context, dimension reload, option report
```

---

### Task 1: Macro table and condition expressions

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/MacroTable.java`, `ConditionExpression.java`
- Test: `core/src/test/java/dev/afterglow/core/ConditionExpressionTest.java`

**Interfaces:**
- Produces:
  - `MacroTable()`, `MacroTable(Map<String, String> initial)`; `void define(String name, String text)`; `void undefine(String name)`; `void markUnknown(String name)`; `boolean isDefined(String name)`; `boolean isUnknown(String name)`; `String textOf(String name)` (null when not defined); `Map<String, String> defined()` (copy).
  - `ConditionExpression.evaluate(String expression, MacroTable macros)` returning `Long`, or `null` when the expression cannot be evaluated.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/ConditionExpressionTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class ConditionExpressionTest {
    static Long eval(String expr, MacroTable macros) {
        return ConditionExpression.evaluate(expr, macros);
    }

    static Long eval(String expr) {
        return eval(expr, new MacroTable());
    }

    static void assertTrueExpr(String expr, MacroTable macros) {
        Long v = eval(expr, macros);
        assertNotNull(v, expr);
        assertNotEquals(0L, v, expr);
    }

    static void assertFalseExpr(String expr, MacroTable macros) {
        assertEquals(0L, eval(expr, macros), expr);
    }

    @Test
    void literals() {
        assertEquals(42L, eval("42"));
        assertEquals(255L, eval("0xFF"));
        assertEquals(8L, eval("010"));
        assertEquals(7L, eval("7u"));
        assertEquals(0L, eval("0"));
    }

    @Test
    void arithmeticAndPrecedence() {
        assertEquals(14L, eval("2 + 3 * 4"));
        assertEquals(20L, eval("(2 + 3) * 4"));
        assertEquals(1L, eval("7 / 2 - 2"));
        assertEquals(1L, eval("7 % 3"));
        assertEquals(-3L, eval("-3"));
        assertEquals(8L, eval("1 << 3"));
        assertEquals(6L, eval("7 & 6"));
        assertEquals(5L, eval("4 | 1"));
        assertEquals(3L, eval("5 ^ 6"));
        assertEquals(-1L, eval("~0"));
    }

    @Test
    void comparisonsAndLogic() {
        assertEquals(1L, eval("3 > 2"));
        assertEquals(0L, eval("3 < 2"));
        assertEquals(1L, eval("2 >= 2 && 2 <= 2"));
        assertEquals(1L, eval("1 == 1 && 2 != 3"));
        assertEquals(1L, eval("0 || 1"));
        assertEquals(0L, eval("!1"));
        assertEquals(1L, eval("!0"));
        assertEquals(9L, eval("0 ? 5 : 9"));
        // && binds tighter than ||
        assertEquals(1L, eval("1 || 0 && 0"));
    }

    @Test
    void definedInBothSpellings() {
        MacroTable m = new MacroTable(Map.of("A", "", "B", "2"));
        assertTrueExpr("defined A", m);
        assertTrueExpr("defined(A)", m);
        assertTrueExpr("defined ( B )", m);
        assertFalseExpr("defined C", m);
        assertTrueExpr("defined A && !defined C", m);
    }

    @Test
    void macrosAreExpandedAndUndefinedNamesAreZero() {
        MacroTable m = new MacroTable(Map.of("QUALITY", "2", "DOUBLE", "QUALITY * 2", "NEG", "-1"));
        assertTrueExpr("QUALITY > -1", m);
        assertEquals(4L, eval("DOUBLE", m));
        assertTrueExpr("NEG == -1", m);
        assertEquals(0L, eval("NOT_A_MACRO", m));
        assertTrueExpr("NOT_A_MACRO == 0", m);
    }

    @Test
    void thePackStyleExpressions() {
        MacroTable m = new MacroTable(Map.of("SHADOW_QUALITY", "2", "OVERWORLD", "", "WATER_STYLE", "1", "RAIN_PUDDLES", "0"));
        assertTrueExpr("SHADOW_QUALITY > -1 && (defined OVERWORLD || defined END) && !defined NETHER", m);
        assertFalseExpr("WATER_STYLE >= 2 || RAIN_PUDDLES >= 1 && WATER_STYLE == 1 && !defined GBUFFERS_WATER", m);
    }

    @Test
    void commentsInsideTheExpressionAreIgnored() {
        assertEquals(1L, eval("1 /* yes */ && 1 // trailing"));
    }

    @Test
    void whatCannotBeEvaluated() {
        MacroTable m = new MacroTable(Map.of("EMPTY", "", "FLOATY", "1.5", "SELF", "SELF + 1", "WORDS", "vec3(1.0)"));
        m.markUnknown("MAYBE");
        assertNull(eval("EMPTY", m), "a macro with no value has no number");
        assertNull(eval("FLOATY > 1", m));
        assertNull(eval("SELF", m), "recursive macro");
        assertNull(eval("WORDS", m));
        assertNull(eval("MAYBE > 1", m));
        assertNull(eval("defined MAYBE", m));
        assertNull(eval("FUNC(1) > 0", m), "macro call");
        assertNull(eval("1 / 0"));
        assertNull(eval("1 +"));
        assertNull(eval(""));
        assertNull(eval("(1"));
        assertNull(eval("1.0"));
    }

    @Test
    void theUndecidedSideOfAShortCircuitDoesNotMatter() {
        MacroTable m = new MacroTable();
        m.markUnknown("MAYBE");
        assertEquals(0L, eval("0 && MAYBE", m));
        assertEquals(1L, eval("1 || defined MAYBE", m));
        assertNull(eval("1 && MAYBE", m));
        assertNull(eval("MAYBE && 0", m), "the left side must be known");
        assertEquals(5L, eval("1 ? 5 : MAYBE", m));
    }

    @Test
    void macroTableBasics() {
        MacroTable m = new MacroTable(Map.of("A", "1"));
        assertTrue(m.isDefined("A"));
        assertEquals("1", m.textOf("A"));
        m.undefine("A");
        assertFalse(m.isDefined("A"));
        assertNull(m.textOf("A"));
        m.markUnknown("B");
        assertTrue(m.isUnknown("B"));
        m.define("B", "3");
        assertFalse(m.isUnknown("B"), "a known definition settles it");
        m.markUnknown("C");
        m.undefine("C");
        assertFalse(m.isUnknown("C"), "a known undefine settles it");
        assertEquals(Map.of("B", "3"), m.defined());
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `MacroTable`, `ConditionExpression`.

- [ ] **Step 3: Implement**

`MacroTable.java`:

```java
package dev.afterglow.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The preprocessor's view of macros while it walks a file: what is defined, with its replacement text, and
 * which names are in an unknown state because they were defined or undefined inside a block that could not
 * be evaluated.
 */
public final class MacroTable {
    private final Map<String, String> defined = new HashMap<>();
    private final Set<String> unknown = new HashSet<>();

    public MacroTable() {}

    public MacroTable(Map<String, String> initial) {
        defined.putAll(initial);
    }

    public void define(String name, String text) {
        unknown.remove(name);
        defined.put(name, text);
    }

    public void undefine(String name) {
        unknown.remove(name);
        defined.remove(name);
    }

    public void markUnknown(String name) {
        defined.remove(name);
        unknown.add(name);
    }

    public boolean isDefined(String name) {
        return defined.containsKey(name);
    }

    public boolean isUnknown(String name) {
        return unknown.contains(name);
    }

    /** The replacement text, or null when the name is not defined. */
    public String textOf(String name) {
        return defined.get(name);
    }

    public Map<String, String> defined() {
        return new HashMap<>(defined);
    }
}
```

`ConditionExpression.java`:

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates the integer expression of an #if or #elif the way a C preprocessor does. Returns null whenever
 * the value cannot be known: the caller must then leave the conditional alone.
 */
public final class ConditionExpression {
    private static final int MAX_DEPTH = 32;

    /** Thrown internally for "cannot evaluate"; never escapes evaluate(). */
    private static final class Unknown extends RuntimeException {
        Unknown() {
            super(null, null, false, false);
        }
    }

    private final List<String> tokens;
    private final MacroTable macros;
    private final int depth;
    private int pos;

    private ConditionExpression(List<String> tokens, MacroTable macros, int depth) {
        this.tokens = tokens;
        this.macros = macros;
        this.depth = depth;
    }

    public static Long evaluate(String expression, MacroTable macros) {
        try {
            return evaluate(expression, macros, 0);
        } catch (Unknown e) {
            return null;
        }
    }

    private static long evaluate(String expression, MacroTable macros, int depth) {
        if (depth > MAX_DEPTH) {
            throw new Unknown();
        }
        ConditionExpression parser = new ConditionExpression(tokenize(expression), macros, depth);
        if (parser.tokens.isEmpty()) {
            throw new Unknown();
        }
        long value = parser.ternary(true);
        if (parser.pos != parser.tokens.size()) {
            throw new Unknown();
        }
        return value;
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
                    throw new Unknown();
                }
                return 0;
            }
            return macros.isDefined(name) ? 1 : 0;
        }
        if (Character.isDigit(token.charAt(0))) {
            return number(token);
        }
        if (!isIdentifier(token)) {
            throw new Unknown();
        }
        if (peek().equals("(")) {
            // A macro that takes arguments: not evaluated here.
            throw new Unknown();
        }
        if (macros.isUnknown(token)) {
            if (live) {
                throw new Unknown();
            }
            return 0;
        }
        String text = macros.textOf(token);
        if (text == null) {
            return 0;
        }
        if (!live) {
            return 0;
        }
        return evaluate(text, macros, depth + 1);
    }

    private static boolean isIdentifier(String token) {
        if (!(Character.isLetter(token.charAt(0)) || token.charAt(0) == '_')) {
            return false;
        }
        return token.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '_');
    }

    private static long number(String token) {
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
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (137 + 10 = 147).

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add the macro table and the #if expression evaluator"
```

---

### Task 2: The conditional-stripping preprocessor

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/Preprocessor.java`
- Test: `core/src/test/java/dev/afterglow/core/PreprocessorTest.java`

**Interfaces:**
- Consumes: `MacroTable`, `ConditionExpression.evaluate`.
- Produces: `Preprocessor.process(String text, MacroTable macros, String label)` returning `Preprocessor.Result(String text, List<String> warnings)`. `macros` is updated in place. The result has exactly as many lines as the input. Warnings are `label:line: message`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/PreprocessorTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class PreprocessorTest {
    static Preprocessor.Result run(String text, MacroTable macros) {
        Preprocessor.Result r = Preprocessor.process(text, macros, "f.glsl");
        assertEquals(text.split("\n", -1).length, r.text().split("\n", -1).length, "line count must be preserved");
        return r;
    }

    static String out(String text) {
        return run(text, new MacroTable()).text();
    }

    @Test
    void ifdefKeepsTheLiveBranchAndBlanksTheRest() {
        assertEquals("\nA\n\n\n\nC\n",
            run("#ifdef X\nA\n#else\nB\n#endif\nC\n", new MacroTable(Map.of("X", ""))).text());
        assertEquals("\n\n\nB\n\nC\n", out("#ifdef X\nA\n#else\nB\n#endif\nC\n"));
        assertEquals("\nA\n\n", out("#ifndef X\nA\n#endif\n"));
    }

    @Test
    void ifElifElseChainsTakeTheFirstTrueBranch() {
        String src = "#if Q == 1\none\n#elif Q == 2\ntwo\n#elif Q == 3\nthree\n#else\nother\n#endif\n";
        assertEquals("\none\n\n\n\n\n\n\n\n", run(src, new MacroTable(Map.of("Q", "1"))).text());
        assertEquals("\n\n\ntwo\n\n\n\n\n\n", run(src, new MacroTable(Map.of("Q", "2"))).text());
        assertEquals("\n\n\n\n\nthree\n\n\n\n", run(src, new MacroTable(Map.of("Q", "3"))).text());
        assertEquals("\n\n\n\n\n\n\nother\n\n", run(src, new MacroTable(Map.of("Q", "9"))).text());
    }

    @Test
    void nestingFollowsTheParentBranch() {
        String src = "#ifdef A\n#ifdef B\nab\n#else\na\n#endif\n#else\n#ifdef B\nb\n#endif\n#endif\n";
        assertEquals("\n\nab\n\n\n\n\n\n\n\n\n", run(src, new MacroTable(Map.of("A", "", "B", ""))).text());
        assertEquals("\n\n\n\na\n\n\n\n\n\n\n", run(src, new MacroTable(Map.of("A", ""))).text());
        assertEquals("\n\n\n\n\n\n\n\nb\n\n\n", run(src, new MacroTable(Map.of("B", ""))).text());
    }

    @Test
    void definesInLiveCodeCountAndInDeadCodeDoNot() {
        MacroTable m = new MacroTable();
        String r = run("#define A 2\n#ifdef NOPE\n#define B\n#endif\n#if A > 1\nyes\n#endif\n#ifdef B\nno\n#endif\n", m).text();
        assertEquals("#define A 2\n\n\n\n\nyes\n\n\n\n\n", r);
        assertTrue(m.isDefined("A"));
        assertFalse(m.isDefined("B"));
    }

    @Test
    void undefAndRedefinitionAreTracked() {
        String r = out("#define A 1\n#undef A\n#ifdef A\nno\n#endif\n#define A 5\n#if A == 5\nyes\n#endif\n");
        assertEquals("#define A 1\n#undef A\n\n\n\n#define A 5\n\nyes\n\n", r);
    }

    @Test
    void defineValuesIgnoreTrailingComments() {
        String r = out("#define QUALITY 2 //[0 1 2 3]\n#if QUALITY >= 2\nhigh\n#endif\n");
        assertEquals("#define QUALITY 2 //[0 1 2 3]\n\nhigh\n\n", r);
    }

    @Test
    void liveCommentsAndIndentationSurvive() {
        String src = "#ifdef A\n    /* DRAWBUFFERS:01 */\n  code(); // note\n#endif\n";
        assertEquals("\n    /* DRAWBUFFERS:01 */\n  code(); // note\n\n", run(src, new MacroTable(Map.of("A", ""))).text());
    }

    @Test
    void directivesInsideBlockCommentsAreNotDirectives() {
        String src = "/*\n#define HIDDEN\n#ifdef X\n*/\n#ifdef HIDDEN\nno\n#endif\nend\n";
        assertEquals("/*\n#define HIDDEN\n#ifdef X\n*/\n\n\n\nend\n", out(src));
    }

    @Test
    void backslashContinuationsAreJoinedForEvaluation() {
        String src = "#define A 1\n#if A == 1 && \\\n    A != 2\nyes\n#endif\n";
        assertEquals("#define A 1\n\n\nyes\n\n", out(src));
        String def = "#define LONG 1 + \\\n  2\n#if LONG == 3\nyes\n#endif\n";
        assertEquals("#define LONG 1 + \\\n  2\n\nyes\n\n", out(def));
    }

    @Test
    void anUnevaluableConditionPassesItsWholeBlockThrough() {
        String src = "before\n#if FUNC(1) > 0\nx\n#ifdef INNER\ny\n#endif\n#else\nz\n#endif\nafter\n";
        Preprocessor.Result r = run(src, new MacroTable());
        assertEquals(src, r.text());
        assertEquals(1, r.warnings().size());
        assertTrue(r.warnings().get(0).startsWith("f.glsl:2:"), r.warnings().get(0));
    }

    @Test
    void macrosTouchedInsideAPassedThroughBlockBecomeUnknown() {
        MacroTable m = new MacroTable(Map.of("KNOWN", "1"));
        String src = "#if FUNC(1)\n#define MAYBE 1\n#undef KNOWN\n#endif\n#ifdef MAYBE\na\n#endif\n#if KNOWN\nb\n#endif\n#ifdef OTHER\nc\n#endif\n";
        Preprocessor.Result r = run(src, m);
        // The two conditionals that depend on MAYBE and KNOWN pass through; the one on OTHER is still decided.
        assertEquals("#if FUNC(1)\n#define MAYBE 1\n#undef KNOWN\n#endif\n#ifdef MAYBE\na\n#endif\n#if KNOWN\nb\n#endif\n\n\n\n", r.text());
        assertTrue(m.isUnknown("MAYBE"));
        assertTrue(m.isUnknown("KNOWN"));
        assertEquals(3, r.warnings().size());
    }

    @Test
    void anUnevaluableElifAfterFalseBranchesBecomesAnIf() {
        String src = "#if 0\na\n#elif FUNC(1)\nb\n#else\nc\n#endif\nend\n";
        assertEquals("\n\n#if FUNC(1)\nb\n#else\nc\n#endif\nend\n", out(src));
    }

    @Test
    void anUnevaluableElifAfterATakenBranchIsSimplyDead() {
        String src = "#if 1\na\n#elif FUNC(1)\nb\n#else\nc\n#endif\nend\n";
        assertEquals("\na\n\n\n\n\n\nend\n", out(src));
    }

    @Test
    void conditionalsInsideADeadBranchAreNotEvaluated() {
        Preprocessor.Result r = run("#if 0\n#if FUNC(1)\nx\n#endif\n#endif\nend\n", new MacroTable());
        assertEquals("\n\n\n\n\nend\n", r.text());
        assertTrue(r.warnings().isEmpty());
    }

    @Test
    void functionLikeMacrosAreKeptButHaveNoValue() {
        MacroTable m = new MacroTable();
        String src = "#define SQ(x) ((x) * (x))\n#ifdef SQ\nyes\n#endif\n#if SQ(2) == 4\nmaybe\n#endif\n";
        Preprocessor.Result r = run(src, m);
        assertEquals("#define SQ(x) ((x) * (x))\n\nyes\n\n#if SQ(2) == 4\nmaybe\n#endif\n", r.text());
    }

    @Test
    void unbalancedConditionalsLeaveTheRestUntouched() {
        Preprocessor.Result stray = run("a\n#endif\n#ifdef X\nb\n#endif\n", new MacroTable());
        assertEquals("a\n#endif\n#ifdef X\nb\n#endif\n", stray.text());
        assertEquals(1, stray.warnings().size());
        Preprocessor.Result open = run("#ifdef X\na\n", new MacroTable());
        assertEquals(1, open.warnings().size());
        assertTrue(open.warnings().get(0).contains("#endif"), open.warnings().get(0));
    }

    @Test
    void otherDirectivesAndWindowsLeftoversPassThrough() {
        String src = "#version 130\n#extension GL_ARB_x : enable\n  #  ifdef A\nlive\n\t#endif\n#include \"x\"\n";
        assertEquals("#version 130\n#extension GL_ARB_x : enable\n\nlive\n\n#include \"x\"\n",
            run(src, new MacroTable(Map.of("A", ""))).text());
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `Preprocessor`.

- [ ] **Step 3: Implement**

`Preprocessor.java`:

```java
package dev.afterglow.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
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
        int passDepth = 0;      // > 0 while copying an unevaluable conditional through
        boolean raw = false;    // true after an imbalance: copy everything

        for (int i = 0; i < lines.length; i++) {
            int first = i;
            boolean live = frames.isEmpty() || frames.peek().live;
            boolean startsInComment = inComment;
            // Join continuation lines of a directive for parsing; comment state is tracked on every physical line.
            StringBuilder joined = new StringBuilder(lines[i]);
            inComment = commentStateAfter(lines[i], inComment);
            boolean isDirective = !startsInComment && lines[i].stripLeading().startsWith("#");
            while (isDirective && joined.length() > 0 && joined.charAt(joined.length() - 1) == '\\' && i + 1 < lines.length) {
                joined.setLength(joined.length() - 1);
                i++;
                joined.append(' ').append(lines[i]);
                inComment = commentStateAfter(lines[i], inComment);
            }
            int last = i;
            Matcher m = isDirective ? DIRECTIVE.matcher(joined) : null;
            String name = m != null && m.matches() ? m.group(1) : "";
            String rest = m != null && m.matches() ? stripComments(m.group(2)).strip() : "";

            boolean keep;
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
            for (int k = first; k <= last; k++) {
                out[k] = keep ? lines[k] : "";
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
```

Notes on the cases the tests pin:

- A macro that takes arguments is stored with the text `(`, which `ConditionExpression` cannot evaluate, so `#ifdef SQ` is decided and `#if SQ(2) == 4` passes through.
- In the `#elif` rewrite, `out[first]` holds `#if <condition>`; the frame is popped because the conditional is now owned by the pass-through counter, which the matching `#endif` brings back to zero.
- `#else` sets `anyTaken` so a second `#else` or a later `#elif` in a malformed chain cannot become live.
- A directive line that opens a block comment (`#define X /* ...`) updates the comment state like any other line.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (147 + 17 = 164).
If `macrosTouchedInsideAPassedThroughBlockBecomeUnknown` fails on the warning count, check that the `#ifdef MAYBE` and `#if KNOWN` conditions each produce exactly one warning and that the first block produced one.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add the conditional-stripping preprocessor"
```

---

### Task 3: Pack options

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PackOptions.java`
- Test: `core/src/test/java/dev/afterglow/core/PackOptionsTest.java`

**Interfaces:**
- Produces:
  - `PackOptions.discover(Map<String, String> sourcesByPath, String shadersProperties)`: `sourcesByPath` is in iteration order (use a `LinkedHashMap`); `shadersProperties` is the file's text or `null` when the pack has none.
  - `PackOptions.Option(String name, boolean toggle, String defaultValue, List<String> allowed, String file)`; toggles have `defaultValue` `"true"` or `"false"` and `allowed` `["true", "false"]`.
  - `List<Option> options()`; `PackOptions.NONE`.
  - `Checked check(Map<String, String> overrides)` returning `Checked(Map<String, String> accepted, List<String> rejected)`.
  - `String apply(String fileText, Map<String, String> accepted)`.
  - `Map<String, String> macroValues(Map<String, String> accepted)`: every value option by its current value, and each toggle that is on with the value `""`.
  - `String report(Map<String, String> accepted)`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/PackOptionsTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PackOptionsTest {
    static final String SETTINGS = "// settings\n"
        + "    #define SHADOW_QUALITY 2 //[-1 0 1 2 3 4 5]\n"
        + "#define WATER_STYLE 1 // Water [1 2 3]\n"
        + "#define BLOOM // toggle, on\n"
        + "//#define VIGNETTE\n"
        + "  // #define SHARPEN // toggle, off\n"
        + "#define INTERNAL_HELPER\n"
        + "#define PI 3.14159\n";
    static final String PROPERTIES = "screen=SHADOW_QUALITY [EFFECTS] <empty> WATER_STYLE\nscreen.EFFECTS=BLOOM VIGNETTE SHARPEN <profile>\nsliders=SHADOW_QUALITY\n";

    static PackOptions discover(String properties) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("shaders/lib/settings.glsl", SETTINGS);
        sources.put("shaders/lib/other.glsl", "#define SHADOW_QUALITY 5 //[1 5]\n#define LATE 1 //[0 1]\n");
        return PackOptions.discover(sources, properties);
    }

    static PackOptions.Option option(PackOptions options, String name) {
        return options.options().stream().filter(o -> o.name().equals(name)).findFirst().orElse(null);
    }

    @Test
    void valueOptionsNeedABracketedListAndTheFirstDefinitionWins() {
        PackOptions o = discover(PROPERTIES);
        PackOptions.Option shadow = option(o, "SHADOW_QUALITY");
        assertFalse(shadow.toggle());
        assertEquals("2", shadow.defaultValue());
        assertEquals(List.of("-1", "0", "1", "2", "3", "4", "5"), shadow.allowed());
        assertEquals("shaders/lib/settings.glsl", shadow.file());
        assertEquals(List.of("1", "2", "3"), option(o, "WATER_STYLE").allowed());
        assertNotNull(option(o, "LATE"));
        assertNull(option(o, "PI"), "a define with no value list is not an option");
    }

    @Test
    void togglesAreTheOnesTheOptionScreensName() {
        PackOptions o = discover(PROPERTIES);
        assertEquals("true", option(o, "BLOOM").defaultValue());
        assertTrue(option(o, "BLOOM").toggle());
        assertEquals("false", option(o, "VIGNETTE").defaultValue());
        assertEquals("false", option(o, "SHARPEN").defaultValue());
        assertNull(option(o, "INTERNAL_HELPER"), "not named on any screen");
        assertNull(option(o, "EFFECTS"));
    }

    @Test
    void withoutShadersPropertiesEveryBareDefineIsAToggle() {
        PackOptions o = discover(null);
        assertNotNull(option(o, "INTERNAL_HELPER"));
        assertNotNull(option(o, "BLOOM"));
        assertNull(option(o, "PI"));
    }

    @Test
    void overridesAreCheckedAgainstTheAllowedValues() {
        PackOptions o = discover(PROPERTIES);
        Map<String, String> overrides = new LinkedHashMap<>();
        overrides.put("SHADOW_QUALITY", "-1");
        overrides.put("WATER_STYLE", "9");
        overrides.put("BLOOM", "false");
        overrides.put("VIGNETTE", "yes");
        overrides.put("NOT_AN_OPTION", "1");
        PackOptions.Checked c = o.check(overrides);
        assertEquals(Map.of("SHADOW_QUALITY", "-1", "BLOOM", "false"), c.accepted());
        assertEquals(3, c.rejected().size());
        assertTrue(c.rejected().get(0).contains("WATER_STYLE") && c.rejected().get(0).contains("1 2 3"), c.rejected().get(0));
        assertTrue(c.rejected().get(1).contains("VIGNETTE") && c.rejected().get(1).contains("true or false"));
        assertTrue(c.rejected().get(2).contains("NOT_AN_OPTION"));
    }

    @Test
    void applyingAnOverrideChangesOnlyThatLine() {
        PackOptions o = discover(PROPERTIES);
        String changed = o.apply(SETTINGS, Map.of("SHADOW_QUALITY", "-1", "BLOOM", "false", "SHARPEN", "true"));
        String[] before = SETTINGS.split("\n", -1);
        String[] after = changed.split("\n", -1);
        assertEquals(before.length, after.length);
        assertEquals("    #define SHADOW_QUALITY -1 //[-1 0 1 2 3 4 5]", after[1]);
        assertEquals("//#define BLOOM // toggle, on", after[3]);
        assertEquals("  #define SHARPEN // toggle, off", after[5]);
        for (int i : new int[] {0, 2, 4, 6, 7, 8}) {
            assertEquals(before[i], after[i], "line " + i);
        }
    }

    @Test
    void applyingNothingReturnsTheSameText() {
        PackOptions o = discover(PROPERTIES);
        assertSame(SETTINGS, o.apply(SETTINGS, Map.of()));
        assertEquals(SETTINGS, o.apply(SETTINGS, Map.of("SHADOW_QUALITY", "2", "BLOOM", "true")));
    }

    @Test
    void macroValuesReflectDefaultsAndOverrides() {
        PackOptions o = discover(PROPERTIES);
        Map<String, String> defaults = o.macroValues(Map.of());
        assertEquals("2", defaults.get("SHADOW_QUALITY"));
        assertEquals("", defaults.get("BLOOM"));
        assertFalse(defaults.containsKey("VIGNETTE"));
        Map<String, String> changed = o.macroValues(Map.of("SHADOW_QUALITY", "-1", "BLOOM", "false", "VIGNETTE", "true"));
        assertEquals("-1", changed.get("SHADOW_QUALITY"));
        assertFalse(changed.containsKey("BLOOM"));
        assertEquals("", changed.get("VIGNETTE"));
    }

    @Test
    void theReportListsEveryOptionWithItsCurrentValue() {
        PackOptions o = discover(PROPERTIES);
        String report = o.report(Map.of("SHADOW_QUALITY", "-1"));
        assertTrue(report.contains("SHADOW_QUALITY = -1   (default 2; allowed: -1 0 1 2 3 4 5)"), report);
        assertTrue(report.contains("BLOOM = true   (default true; allowed: true false)"), report);
        assertTrue(PackOptions.NONE.options().isEmpty());
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `PackOptions`.

- [ ] **Step 3: Implement**

`PackOptions.java`:

```java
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
```

In `applyingAnOverrideChangesOnlyThatLine`, the off-toggle `  // #define SHARPEN // toggle, off` turned on becomes `  #define SHARPEN // toggle, off`: the leading indentation (group 1) is kept and the `// ` prefix (group 2) is dropped.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (164 + 8 = 172).

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add pack option discovery and overrides"
```

---

### Task 4: Dimension folders and the loader

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/DimensionFolders.java`, `LoadContext.java`
- Modify: `core/src/main/java/dev/afterglow/core/PackFiles.java`, `ShaderPack.java`, `ShaderPackLoader.java`, `BlockProperties.java`
- Modify: `core/src/test/java/dev/afterglow/core/BlockPropertiesTest.java`
- Create: `core/src/test/java/dev/afterglow/core/DimensionFoldersTest.java`, `FrontendLoadTest.java`
- Create: `testpacks/afterglow-frontend-test/shaders/` (files listed in Step 1)

**Interfaces:**
- Consumes: `Preprocessor.process`, `MacroTable`, `PackOptions`.
- Produces:
  - `DimensionFolders.parse(String text)` (`text` may be `null` or empty for "no file"); `Optional<String> folderFor(String dimensionId)`.
  - `LoadContext(String dimension, Map<String, String> optionOverrides, Map<String, String> macros)`; `LoadContext.DEFAULT` is the overworld with no overrides and no macros.
  - `PackFiles.listFiles()`: every file path under `shaders/`, `/`-separated, sorted. `PackFiles.setTransform(BiFunction<String, String, String> transform)`: applied to the text of every later `read`; `null` clears it.
  - `ShaderPack(String name, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms, String blockProperties, PackOptions options, Map<String, String> acceptedOverrides, Map<String, String> macros, List<String> warnings, String folder)`. `blockProperties` is already preprocessed. `folder` is `""` when no dimension folder applies.
  - `ShaderPackLoader.load(String name, PackFiles files, LoadContext context)`; the two-argument `load` calls it with `LoadContext.DEFAULT`.
  - `BlockProperties.skippedPreprocessorLines()` is removed: a preprocessor line reaching the parser is now a "not a key=value line" warning.

- [ ] **Step 1: Write the test pack**

`testpacks/afterglow-frontend-test/shaders/dimension.properties`:

```properties
dimension.world0=minecraft:overworld
dimension.world-1=minecraft:the_nether
```

`testpacks/afterglow-frontend-test/shaders/shaders.properties`:

```properties
screen=TINT_STRENGTH INVERT
```

`testpacks/afterglow-frontend-test/shaders/lib/settings.glsl`:

```glsl
#define TINT_STRENGTH 2 //[0 1 2 3]
//#define INVERT
```

`testpacks/afterglow-frontend-test/shaders/program/final.glsl`:

```glsl
#include "/lib/settings.glsl"
uniform sampler2D colortex0;
varying vec2 texcoord;

// Never live: SHADOWS_ON is defined nowhere. If this branch were read, the pack would be rejected
// for its shadow sampler, and if it were compiled it would fail on the undeclared name.
#if defined SHADOWS_ON && TINT_STRENGTH > 5
uniform sampler2DShadow shadowtex1;
#endif

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef OVERWORLD
    vec3 tint = vec3(0.2, 1.0, 0.2);
#elif defined NETHER
    vec3 tint = vec3(1.0, 0.2, 0.2);
#else
    vec3 tint = vec3(0.2, 0.2, 1.0);
#endif
#if defined SHADOWS_ON && TINT_STRENGTH > 5
    color *= shadow2D(shadowtex1, vec3(texcoord, 0.5)).r + notDeclaredAnywhere;
#endif
    color = mix(color, color * tint, float(TINT_STRENGTH) / 3.0);
#ifdef INVERT
    color = 1.0 - color;
#endif
    gl_FragColor = vec4(color, 1.0);
}
```

`testpacks/afterglow-frontend-test/shaders/world0/final.fsh`:

```glsl
#version 120
#define OVERWORLD
#include "/program/final.glsl"
```

`testpacks/afterglow-frontend-test/shaders/world-1/final.fsh`:

```glsl
#version 120
#define NETHER
#include "../program/final.glsl"
```

`testpacks/afterglow-frontend-test/shaders/final.fsh` (used for any other dimension):

```glsl
#version 120
#include "/program/final.glsl"
```

`testpacks/afterglow-frontend-test/shaders/block.properties`:

```properties
#ifdef INVERT
block.201=stone
#else
block.202=stone
#endif
#if TINT_STRENGTH >= 2
block.203=dirt
#endif
```

- [ ] **Step 2: Write the failing tests**

`core/src/test/java/dev/afterglow/core/DimensionFoldersTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class DimensionFoldersTest {
    @Test
    void withoutAFileTheOptiFineDefaultsApply() {
        for (String text : new String[] {null, "", "# nothing\n"}) {
            DimensionFolders d = DimensionFolders.parse(text);
            assertEquals(Optional.of("world0"), d.folderFor("minecraft:overworld"));
            assertEquals(Optional.of("world-1"), d.folderFor("minecraft:the_nether"));
            assertEquals(Optional.of("world1"), d.folderFor("minecraft:the_end"));
            assertEquals(Optional.empty(), d.folderFor("mymod:moon"));
        }
    }

    @Test
    void explicitMappingsAndTheWildcard() {
        DimensionFolders d = DimensionFolders.parse(
            "# comment\r\ndimension.world0 = *\r\ndimension.world-1=minecraft:the_nether mymod:hell\ndimension.world1 =minecraft:the_end\n");
        assertEquals(Optional.of("world-1"), d.folderFor("minecraft:the_nether"));
        assertEquals(Optional.of("world-1"), d.folderFor("mymod:hell"));
        assertEquals(Optional.of("world1"), d.folderFor("minecraft:the_end"));
        assertEquals(Optional.of("world0"), d.folderFor("minecraft:overworld"));
        assertEquals(Optional.of("world0"), d.folderFor("mymod:moon"), "the wildcard catches the rest");
    }

    @Test
    void aFileWithoutAWildcardLeavesOtherDimensionsUnmapped() {
        DimensionFolders d = DimensionFolders.parse("dimension.custom=mymod:moon\n");
        assertEquals(Optional.of("custom"), d.folderFor("mymod:moon"));
        assertEquals(Optional.empty(), d.folderFor("minecraft:overworld"));
    }
}
```

`core/src/test/java/dev/afterglow/core/FrontendLoadTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FrontendLoadTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-frontend-test");

    static ShaderPack load(String dimension, Map<String, String> overrides) throws Exception {
        try (PackFiles files = PackFiles.open(PACK)) {
            return ShaderPackLoader.load("p", files, new LoadContext(dimension, overrides, Map.of("MC_VERSION", "260300")));
        }
    }

    static String finalText(ShaderPack pack) {
        return pack.programs().get(0).fragment().text();
    }

    @Test
    void theDimensionFolderDecidesWhichEntryFileIsUsed() throws Exception {
        ShaderPack overworld = load("minecraft:overworld", Map.of());
        assertEquals("world0", overworld.folder());
        assertTrue(finalText(overworld).contains("vec3(0.2, 1.0, 0.2)"));
        assertFalse(finalText(overworld).contains("vec3(1.0, 0.2, 0.2)"));
        ShaderPack nether = load("minecraft:the_nether", Map.of());
        assertEquals("world-1", nether.folder());
        assertTrue(finalText(nether).contains("vec3(1.0, 0.2, 0.2)"), "relative include from the folder resolved");
        ShaderPack end = load("minecraft:the_end", Map.of());
        assertEquals("", end.folder());
        assertTrue(finalText(end).contains("vec3(0.2, 0.2, 1.0)"));
    }

    @Test
    void deadBranchesAreGoneAndLineOriginsStillPointAtThePackFiles() throws Exception {
        ShaderPack pack = load("minecraft:overworld", Map.of());
        String text = finalText(pack);
        assertFalse(text.contains("shadowtex1"));
        assertFalse(text.contains("notDeclaredAnywhere"));
        assertFalse(text.contains("#ifdef"));
        ResolvedSource source = pack.programs().get(0).fragment();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("gl_FragColor")) {
                assertEquals(new ResolvedSource.LineOrigin("shaders/program/final.glsl", 27), source.originOf(i + 1));
            }
        }
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void thePackCompilesAndItsDeadShadowSamplerDoesNotCount() throws Exception {
        CompiledPack compiled = PackCompiler.compile(load("minecraft:overworld", Map.of()), validator, Map.of());
        assertEquals(List.of("colortex0"), compiled.programs().get(0).samplers());
        assertTrue(compiled.programs().get(0).fragmentSource().contains("#define MC_VERSION 260300\n"));
    }

    @Test
    void optionsAreDiscoveredAndOverridesReachTheSource() throws Exception {
        ShaderPack defaults = load("minecraft:overworld", Map.of());
        assertEquals(2, defaults.options().options().size());
        assertTrue(finalText(defaults).contains("#define TINT_STRENGTH 2 //[0 1 2 3]"));
        assertFalse(finalText(defaults).contains("color = 1.0 - color;"));
        ShaderPack changed = load("minecraft:overworld", Map.of("TINT_STRENGTH", "0", "INVERT", "true", "BOGUS", "1"));
        assertTrue(finalText(changed).contains("#define TINT_STRENGTH 0 //[0 1 2 3]"));
        assertTrue(finalText(changed).contains("color = 1.0 - color;"));
        assertEquals(Map.of("TINT_STRENGTH", "0", "INVERT", "true"), changed.acceptedOverrides());
        assertEquals(1, changed.warnings().stream().filter(w -> w.contains("BOGUS")).count());
    }

    @Test
    void blockPropertiesConditionalsFollowTheOptions() throws Exception {
        assertEquals(List.of("block.202=stone", "block.203=dirt"),
            load("minecraft:overworld", Map.of()).blockProperties().lines().filter(l -> !l.isBlank()).toList());
        assertEquals(List.of("block.201=stone"),
            load("minecraft:overworld", Map.of("INVERT", "true", "TINT_STRENGTH", "1")).blockProperties().lines()
                .filter(l -> !l.isBlank()).toList());
    }

    @Test
    void packFilesCanListItsShaderFiles() throws Exception {
        try (PackFiles files = PackFiles.open(PACK)) {
            List<String> listed = files.listFiles();
            assertTrue(listed.contains("shaders/world-1/final.fsh"));
            assertTrue(listed.contains("shaders/lib/settings.glsl"));
            assertEquals(listed.stream().sorted().toList(), listed);
        }
    }

    @Test
    void earlierPacksLoadUnchangedThroughTheOldEntryPoint(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals("", pack.folder());
            assertTrue(pack.options().options().isEmpty());
            assertEquals("void main() {}\n", pack.programs().get(0).fragment().text());
        }
    }

    @Test
    void aProgramOnlyInTheFolderIsFoundAndAGbufferStageMayComeFromEitherPlace(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/world0"));
        Files.writeString(tmp.resolve("shaders/world0/composite.fsh"), "void main() {}\n");
        Files.writeString(tmp.resolve("shaders/world0/gbuffers_basic.vsh"), "void main() {}\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_basic.fsh"), "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("composite"), pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
            assertEquals(1, pack.gbufferPrograms().size());
        }
    }
}
```

In `BlockPropertiesTest.java`, replace `preprocessorLinesAreSkippedAndCounted` with:

```java
    @Test
    void preprocessorLinesThatReachTheParserAreReported() {
        // The loader evaluates conditionals before parsing; anything left over is a warning, not silence.
        BlockProperties p = BlockProperties.parse("#ifdef WAVING\nblock.50=grass\n#endif\n");
        assertEquals(50, id(p, "grass"));
        assertEquals(2, p.warnings().size(), p.warnings().toString());
    }
```

- [ ] **Step 3: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `DimensionFolders`, `LoadContext`, `listFiles`, `folder`, `options`.

- [ ] **Step 4: Implement**

`DimensionFolders.java`:

```java
package dev.afterglow.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Which folder under shaders/ holds the programs for a dimension, from the pack's dimension.properties. */
public final class DimensionFolders {
    private final Map<String, String> byDimension;
    private final String wildcard;

    private DimensionFolders(Map<String, String> byDimension, String wildcard) {
        this.byDimension = byDimension;
        this.wildcard = wildcard;
    }

    /** text is the file's content, or null or empty when the pack has no dimension.properties. */
    public static DimensionFolders parse(String text) {
        Map<String, String> byDimension = new HashMap<>();
        String wildcard = null;
        boolean any = false;
        if (text != null) {
            for (String raw : text.replace("\r\n", "\n").split("\n", -1)) {
                String line = raw.strip();
                int eq = line.indexOf('=');
                if (!line.startsWith("dimension.") || eq < 0) {
                    continue;
                }
                String folder = line.substring("dimension.".length(), eq).strip();
                if (folder.isEmpty()) {
                    continue;
                }
                any = true;
                for (String id : line.substring(eq + 1).strip().split("\\s+")) {
                    if (id.equals("*")) {
                        wildcard = folder;
                    } else if (!id.isEmpty()) {
                        byDimension.putIfAbsent(id, folder);
                    }
                }
            }
        }
        if (!any) {
            byDimension.put("minecraft:overworld", "world0");
            byDimension.put("minecraft:the_nether", "world-1");
            byDimension.put("minecraft:the_end", "world1");
        }
        return new DimensionFolders(byDimension, wildcard);
    }

    public Optional<String> folderFor(String dimensionId) {
        String folder = byDimension.get(dimensionId);
        return Optional.ofNullable(folder != null ? folder : wildcard);
    }
}
```

`LoadContext.java`:

```java
package dev.afterglow.core;

import java.util.Map;

/** What a pack load depends on besides the pack itself. */
public record LoadContext(String dimension, Map<String, String> optionOverrides, Map<String, String> macros) {
    public static final LoadContext DEFAULT = new LoadContext("minecraft:overworld", Map.of(), Map.of());
}
```

`PackFiles.java`: add the imports `java.util.function.BiFunction` and (if missing) `java.util.List`, `java.util.stream.Stream`, the field `private BiFunction<String, String, String> transform;`, and:

```java
    /** Every file under shaders/, as paths relative to the pack root with forward slashes, sorted. */
    public List<String> listFiles() throws IOException {
        Path shaders = root.resolve("shaders");
        if (!Files.isDirectory(shaders)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(shaders)) {
            return walk.filter(Files::isRegularFile)
                .map(p -> root.relativize(p).toString().replace('\\', '/'))
                .sorted()
                .toList();
        }
    }

    /** Applied to the text of every file read from now on (path, text) -> text; null removes it. */
    public void setTransform(BiFunction<String, String, String> transform) {
        this.transform = transform;
    }
```

and at the end of `read`, replace the final `return Optional.of(...)` so the normalised text passes through the transform:

```java
        String normalised = text.replace("\r\n", "\n").replace('\r', '\n');
        return Optional.of(transform == null ? normalised : transform.apply(path, normalised));
```

`ShaderPack.java`:

```java
package dev.afterglow.core;

import java.util.List;
import java.util.Map;

/**
 * A pack as read for one dimension: live code only, with the player's option overrides applied.
 * macros are the standard macros the sources were evaluated with; the compiler hands them to the game too.
 */
public record ShaderPack(String name, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms,
                         String blockProperties, PackOptions options, Map<String, String> acceptedOverrides,
                         Map<String, String> macros, List<String> warnings, String folder) {
    /** vertex is null when a composite or final program has no .vsh. Gbuffer programs always have both. */
    public record ProgramSource(String name, ResolvedSource vertex, ResolvedSource fragment) {}
}
```

Replace `ShaderPackLoader.java` with:

```java
package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ShaderPackLoader {
    private ShaderPackLoader() {}

    public static ShaderPack load(String name, PackFiles files) throws PackException, IOException {
        return load(name, files, LoadContext.DEFAULT);
    }

    public static ShaderPack load(String name, PackFiles files, LoadContext context) throws PackException, IOException {
        List<String> warnings = new ArrayList<>();

        // 1. Options: discovered from the untouched sources, then applied to every file read after this.
        files.setTransform(null);
        Map<String, String> sources = new LinkedHashMap<>();
        for (String path : files.listFiles()) {
            if (path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh")) {
                sources.put(path, files.read(path).orElse(""));
            }
        }
        PackOptions options = PackOptions.discover(sources, files.read("shaders/shaders.properties").orElse(null));
        PackOptions.Checked checked = options.check(context.optionOverrides());
        warnings.addAll(checked.rejected());
        Map<String, String> accepted = checked.accepted();
        files.setTransform((path, text) ->
            path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh") ? options.apply(text, accepted) : text);

        // 2. The folder for this dimension.
        String folder = DimensionFolders.parse(files.read("shaders/dimension.properties").orElse(null))
            .folderFor(context.dimension()).orElse("");

        // 3. Programs, each from the dimension folder when it has that file.
        List<String> names = new ArrayList<>();
        names.add("composite");
        for (int i = 1; i <= 99; i++) {
            names.add("composite" + i);
        }
        names.add("final");
        boolean usedFolder = false;

        List<ShaderPack.ProgramSource> programs = new ArrayList<>();
        for (String program : names) {
            Optional<String> fragmentPath = locate(files, folder, program + ".fsh");
            if (fragmentPath.isEmpty()) {
                continue;
            }
            Optional<String> vertexPath = locate(files, folder, program + ".vsh");
            usedFolder |= fragmentPath.get().startsWith("shaders/" + folder + "/") && !folder.isEmpty();
            programs.add(new ShaderPack.ProgramSource(program,
                vertexPath.isPresent() ? read(files, vertexPath.get(), context, warnings) : null,
                read(files, fragmentPath.get(), context, warnings)));
        }
        List<ShaderPack.ProgramSource> gbuffers = new ArrayList<>();
        for (String program : ProgramSelector.GBUFFER_NAMES) {
            Optional<String> vertexPath = locate(files, folder, program + ".vsh");
            Optional<String> fragmentPath = locate(files, folder, program + ".fsh");
            if (vertexPath.isEmpty() && fragmentPath.isEmpty()) {
                continue;
            }
            if (vertexPath.isEmpty() || fragmentPath.isEmpty()) {
                throw new PackException("gbuffer programs need both stages; missing shaders/" + program
                    + (vertexPath.isEmpty() ? ".vsh" : ".fsh"), null, 0);
            }
            usedFolder |= fragmentPath.get().startsWith("shaders/" + folder + "/") && !folder.isEmpty();
            gbuffers.add(new ShaderPack.ProgramSource(program, read(files, vertexPath.get(), context, warnings),
                read(files, fragmentPath.get(), context, warnings)));
        }
        if (programs.isEmpty() && gbuffers.isEmpty()) {
            throw new PackException("pack has no composite, final or gbuffers programs Afterglow can run", null, 0);
        }

        // 4. block.properties, with the options as its macros.
        String blockProperties = files.read("shaders/block.properties").orElse("");
        if (!blockProperties.isEmpty()) {
            MacroTable macros = new MacroTable(context.macros());
            options.macroValues(accepted).forEach(macros::define);
            Preprocessor.Result result = Preprocessor.process(blockProperties, macros, "shaders/block.properties");
            blockProperties = result.text();
            warnings.addAll(result.warnings());
        }

        files.setTransform(null);
        return new ShaderPack(name, List.copyOf(programs), List.copyOf(gbuffers), blockProperties, options,
            Map.copyOf(accepted), Map.copyOf(context.macros()), List.copyOf(warnings), usedFolder ? folder : "");
    }

    /** shaders/<folder>/<file> when it exists, else shaders/<file>, else nothing. */
    private static Optional<String> locate(PackFiles files, String folder, String file) throws IOException {
        if (!folder.isEmpty()) {
            String inFolder = "shaders/" + folder + "/" + file;
            if (files.read(inFolder).isPresent()) {
                return Optional.of(inFolder);
            }
        }
        String atRoot = "shaders/" + file;
        return files.read(atRoot).isPresent() ? Optional.of(atRoot) : Optional.empty();
    }

    /** Includes expanded, then dead conditional branches blanked. Line origins are unchanged by the second step. */
    private static ResolvedSource read(PackFiles files, String path, LoadContext context, List<String> warnings)
            throws PackException, IOException {
        ResolvedSource resolved = IncludeResolver.resolve(files, path);
        Preprocessor.Result result = Preprocessor.process(resolved.text(), new MacroTable(context.macros()), path);
        warnings.addAll(result.warnings());
        return new ResolvedSource(result.text(), resolved.origins());
    }
}
```

`folder` in the result is the folder name only when at least one program actually came from it; a pack with no such folder reports `""`, as the tests for the old entry point expect.

`IncludeResolver` already resolves a relative include against the including file's folder and rejects paths that leave `shaders/`; `shaders/world-1/final.fsh` including `../program/final.glsl` therefore resolves to `shaders/program/final.glsl`. Its own handling of `#include` lines is line-based and ignores conditionals: an include inside a dead branch is still expanded, and its text is then blanked by the preprocessor. A missing file included from a dead branch would be an error; if Complementary hits that in Task 7, make `IncludeResolver` leave a missing include in place when asked to (a flag set by the loader) and let the preprocessor blank it, adding a test first.

`BlockProperties.java`: remove the `PREPROCESSOR` pattern, the `skipped` counter, the `skippedPreprocessorLines` field, constructor parameter and accessor. A line starting with `#` followed by a preprocessor word is then handled by the existing comment check (`line.startsWith("#")`) and silently skipped, which would hide leftovers; change the comment check so only lines that are not preprocessor directives count as comments:

```java
            if (line.startsWith("!") || (line.startsWith("#") && !LEFTOVER_DIRECTIVE.matcher(line).matches())) {
                continue;
            }
            if (line.startsWith("#")) {
                warnings.add("block.properties:" + lineNumber + ": preprocessor line was not evaluated: " + line);
                continue;
            }
```

with `private static final Pattern LEFTOVER_DIRECTIVE = Pattern.compile("^#\\s*(if|ifdef|ifndef|else|elif|endif|define|undef|include)\\b.*");`. Update `EMPTY` and `parse` for the two-argument constructor.

`PackCompiler.java`:

- Every `new ShaderPack(...)` is in the loader, so nothing else constructs it.
- Hand the standard macros to the game's compiler. Add:

```java
    /** The pack's standard macros as #define lines, in a stable order. */
    static String macroDefines(Map<String, String> macros) {
        StringBuilder sb = new StringBuilder();
        macros.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .forEach(e -> sb.append("#define ").append(e.getKey()).append(e.getValue().isEmpty() ? "" : " " + e.getValue()).append('\n'));
        return sb.toString();
    }
```

  and apply `withDefines(source, macroDefines(pack.macros()))` to every rewritten source at the point it is produced: the composite and final fragment and vertex sources, each gbuffer program's vertex and fragment source, and the quad-fetch vertex source. Do it once, immediately after each `GlslRewriter` call, by wrapping the result's source in a local variable, so validation and the returned program use the same text. `DEFAULT_VERTEX` is the mod's own shader and gets no macros.
- `pack.blockProperties()` is now preprocessed text; `BlockProperties.parse` is unchanged in use. Add `pack.warnings()` to the compiled pack's `warnings` list (first, before the compiler's own).

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (172 + 3 + 8 = 183, with `BlockPropertiesTest` still at 10).
The slice 1 to 3 tests must pass without edits other than the one `BlockPropertiesTest` replacement. If a test that inspects a compiled source's first lines fails because of the prepended macro block, the macro block is empty for those tests (`LoadContext.DEFAULT` has no macros): check that `withDefines` is not inserting an empty line.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Read packs through options, dimension folders and the preprocessor"
```

---

### Task 5: Config, standard macros and reload on dimension change

**Files:**
- Create: `src/main/java/dev/afterglow/mod/StandardMacros.java`
- Modify: `src/main/java/dev/afterglow/mod/AfterglowConfig.java`, `PackManager.java`

**Interfaces:**
- Consumes: `LoadContext`, `ShaderPack.options()`, `ShaderPack.acceptedOverrides()`, `ShaderPack.warnings()`, `PackOptions.report`.
- Produces: `StandardMacros.build(AfterglowConfig config)` returning `Map<String, String>`; config fields `options`, `defines` (`Map<String, String>`) and `undefines` (`List<String>`).

- [ ] **Step 1: Confirm the game APIs**

```bash
JAR=~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar
"$JAVA_HOME/bin/javap" -cp "$JAR" net.minecraft.SharedConstants net.minecraft.WorldVersion net.minecraft.world.level.Level net.minecraft.resources.ResourceKey | grep -E 'getCurrentVersion|String name\(\)|String id\(\)|dimension\(\)|Identifier (identifier|location)\(\)'
```

Expected: `SharedConstants.getCurrentVersion()` returning a `WorldVersion` with a `name()` (or `id()`) giving `"26.3"`; `Level.dimension()` returning a `ResourceKey`; and the `ResourceKey` method that returns its `Identifier`. Use the names printed in the code below.

- [ ] **Step 2: Config**

In `AfterglowConfig.java` add the fields, and make `load` tolerate their absence in an older file:

```java
    /** Shader pack option overrides, by option name. See config/afterglow-options.txt for the loaded pack's options. */
    public Map<String, String> options = new LinkedHashMap<>();
    /** Extra macros to define for pack sources, and standard macros to leave out. For experiments. */
    public Map<String, String> defines = new LinkedHashMap<>();
    public List<String> undefines = new ArrayList<>();
```

and after `if (config.pack == null) { config.pack = ""; }`:

```java
                    if (config.options == null) {
                        config.options = new LinkedHashMap<>();
                    }
                    if (config.defines == null) {
                        config.defines = new LinkedHashMap<>();
                    }
                    if (config.undefines == null) {
                        config.undefines = new ArrayList<>();
                    }
```

with imports for `java.util.ArrayList`, `java.util.LinkedHashMap`, `java.util.List`, `java.util.Map`. In `PackManager.pollKeys`, where the reload key re-reads the config and copies `fresh.pack`, also copy `fresh.options`, `fresh.defines` and `fresh.undefines`.

- [ ] **Step 3: `StandardMacros`**

```java
package dev.afterglow.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.SharedConstants;

/** The macros a pack may test to learn about the game, the operating system and the graphics card. */
final class StandardMacros {
    private StandardMacros() {}

    static Map<String, String> build(AfterglowConfig config) {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", String.valueOf(versionNumber(SharedConstants.getCurrentVersion().name())));
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_RENDER_QUALITY", "1.0");
        macros.put("MC_SHADOW_QUALITY", "1.0");

        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        macros.put(os.contains("win") ? "MC_OS_WINDOWS" : os.contains("mac") ? "MC_OS_MAC"
            : os.contains("nux") || os.contains("nix") ? "MC_OS_LINUX" : "MC_OS_OTHER", "");

        String vendor = RenderSystem.getDevice().getDeviceInfo().vendorName().toLowerCase(Locale.ROOT);
        if (vendor.contains("nvidia")) {
            macros.put("MC_GL_VENDOR_NVIDIA", "");
        } else if (vendor.contains("amd") || vendor.contains("ati")) {
            macros.put("MC_GL_VENDOR_AMD", "");
            macros.put("MC_GL_VENDOR_ATI", "");
        } else if (vendor.contains("intel")) {
            macros.put("MC_GL_VENDOR_INTEL", "");
        } else {
            macros.put("MC_GL_VENDOR_OTHER", "");
        }

        config.undefines.forEach(macros::remove);
        macros.putAll(config.defines);
        return macros;
    }

    /** "26.3" -> 260300, "26.3.1" -> 260301, as OptiFine numbers versions; 0 if the name is not a version. */
    static int versionNumber(String name) {
        String[] parts = name.split("[^0-9]+");
        int[] n = new int[3];
        int count = 0;
        for (String part : parts) {
            if (!part.isEmpty() && count < 3) {
                try {
                    n[count++] = Integer.parseInt(part);
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return count == 0 ? 0 : n[0] * 10000 + n[1] * 100 + n[2];
    }
}
```

- [ ] **Step 4: `PackManager`**

- Add the fields `private String loadedDimension = "";` and `private String pendingWarning;`.
- A helper for the current dimension:

```java
    private static String currentDimension() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? "minecraft:overworld" : mc.level.dimension().identifier().toString();
    }
```

  (use the `ResourceKey` method name from Step 1.)
- In `beforeLevel`, before the `if (reloadRequested)` check: `if (!config.pack.isEmpty() && !currentDimension().equals(loadedDimension)) { reloadRequested = true; }`.
- In `reload()`, replace the load-and-compile line with a timed, context-aware load, and report on options:

```java
            String dimension = currentDimension();
            loadedDimension = dimension;
            long start = System.nanoTime();
            ShaderPack pack = ShaderPackLoader.load(config.pack, files,
                new LoadContext(dimension, config.options, StandardMacros.build(config)));
            CompiledPack compiled = PackCompiler.compile(pack, validator, VanillaIncludes.load());
            AfterglowMod.LOGGER.info("Read pack {} for {} (folder '{}') in {} ms", config.pack, dimension, pack.folder(),
                (System.nanoTime() - start) / 1_000_000);
            writeOptionReport(pack);
            List<String> rejected = pack.warnings().stream().filter(w -> w.startsWith("option ")).toList();
            if (!rejected.isEmpty()) {
                pendingWarning = rejected.size() == 1 ? rejected.get(0)
                    : rejected.size() + " option overrides were ignored; " + rejected.get(0) + " (see the log)";
            }
```

  Set `loadedDimension = currentDimension();` before the `try`, so a failing pack is not reloaded every frame for the same dimension. Remove the `skippedPreprocessorLines` warning block. Add imports for `dev.afterglow.core.LoadContext`, `dev.afterglow.core.ShaderPack`, `java.util.List`.
- The option report:

```java
    private void writeOptionReport(ShaderPack pack) {
        Path file = gameDir.resolve("config").resolve("afterglow-options.txt");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "# Pack: " + config.pack + "\n" + pack.options().report(pack.acceptedOverrides()),
                StandardCharsets.UTF_8);
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not write {}", file, e);
        }
    }
```

  with imports for `java.nio.charset.StandardCharsets` and `java.nio.file.Files`.
- In `showPendingMessage`, after the existing message is shown, show `pendingWarning` the same way when it is set, then clear it.

- [ ] **Step 5: Build**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 6: Verify in game on Vulkan**

```bash
cp -r testpacks/afterglow-frontend-test run/shaderpacks/
bash .superpowers/sdd/run.sh t5-front vulkan afterglow-frontend-test "Loaded pack|failed"
```

Read the capture. Expected: the world with a green tint; the log has `Read pack afterglow-frontend-test for minecraft:overworld (folder 'world0') in N ms` and no errors; `run/config/afterglow-options.txt` lists `TINT_STRENGTH = 2` and `INVERT = false`.

Then, each with a relaunch (the config is written by hand for these, since `run.sh` writes only `pack` and `enabled`):

1. `"options": {"TINT_STRENGTH": "0"}`: no tint. `"options": {"INVERT": "true"}`: inverted colours.
2. `"options": {"TINT_STRENGTH": "7", "NOPE": "1"}`: green tint as by default, chat shows that two overrides were ignored and names the first, the log names both.
3. `"defines": {"SHADOWS_ON": ""}, "options": {"TINT_STRENGTH": "3"}`: unchanged from plain `TINT_STRENGTH` 3, because the dead branch also needs `TINT_STRENGTH > 5`, which no allowed value satisfies.
4. Ask the user to go through a Nether portal and back, pressing F2 on each side. Expected: red tint in the Nether, the log shows a second `Read pack ... minecraft:the_nether (folder 'world-1')`, green again on return.

Run `afterglow-test`, `afterglow-gbuffers-test` and `afterglow-terrain-test` on Vulkan, and `afterglow-terrain-test` on OpenGL. Expected: each looks as it did at the end of slice 3.

- [ ] **Step 7: Commit**

```bash
git add -A
git commit -m "Pass options, macros and the dimension into pack loads"
```

---

### Task 6: Published pack trial, budget, README

**Files:**
- Modify: `README.md`

- [ ] **Step 1: Load Complementary Reimagined**

`run/shaderpacks/ComplementaryReimagined_r5.9.3.zip` is the user's download; it is never committed.

```bash
bash .superpowers/sdd/run.sh t6-compl vulkan "ComplementaryReimagined_r5.9.3.zip" "Loaded pack|failed" "" 30
```

Record: the `Read pack ... in N ms` line if the load got that far, the chat message, and every Afterglow warning and error in the log.

Budget: N under 2000. If the pack fails before that line is logged, time the failing load instead by adding the same timing to the failure path for this measurement and report that number. A miss is profiled (which stage: file reads, option discovery, include expansion, conditionals, rewriting, validation) and reported to the user, who decides.

- [ ] **Step 2: Judge the blocker**

For the message that stops the pack, find the line it refers to in the pack and confirm it is in live code: the entry file's defines and the option defaults must make every enclosing condition true. If the message comes from code that should be dead, that is a bug in this slice: reproduce it in a `PreprocessorTest` or `FrontendLoadTest` case and fix it before going on.

If the blocker is "file not found" for an include inside a dead branch, apply the `IncludeResolver` change described in Task 4.

- [ ] **Step 3: Try switching features off**

With the blocker identified, find the option that controls it in `run/config/afterglow-options.txt` (for shadows, `SHADOW_QUALITY`), override it to its off value in the config, and reload. Repeat for each new blocker up to five overrides, recording each step: the override, the new message. Stop when the next blocker has no controlling option, or when the pack loads.

If the pack loads, capture the window and describe honestly what renders and what does not.

- [ ] **Step 4: README**

In `README.md`:

- Replace the "Status" paragraph's first sentence with `Status: slice 4.` and add to that paragraph: `Preprocessor conditionals in pack sources and in block.properties are evaluated, pack options take their defaults or overrides from the config file, and programs are read from per-dimension folders.` Remove "`block.properties` preprocessor lines" from the list of unsupported things.
- Under "Use", add:

```markdown
A pack's options are listed in `config/afterglow-options.txt` after it loads. To change one, add it under
`"options"` in `config/afterglow.json`, for example `"options": {"SHADOW_QUALITY": "-1"}`, and press F9.
An option name or value the pack does not have is reported in chat and ignored.
```

- Rewrite the "Trying real packs" section's Complementary entry from the results of Steps 1 to 3: whether it loads, the load time, the first true blocker with the pack file and line, the overrides tried and what each changed, and the remaining list of what the pack needs. Remove the two items this slice delivered (per-dimension folders; preprocessor evaluation) from that list.

- [ ] **Step 5: Final build and commit**

Run: `./gradlew clean :core:test build`
Expected: `BUILD SUCCESSFUL`, 183 core tests passing (plus any added in Step 2).

```bash
git add -A
git commit -m "Record the slice 4 pack trial and update the README"
```
