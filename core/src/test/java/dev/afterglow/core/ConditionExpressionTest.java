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
        assertEquals(0L, eval("EMPTY", m), "a macro with no value, alone, is false (Bloop's #if TAA_USE_YCOCG)");
        assertEquals(0L, eval("EMPTY > 1", m), "broken only by a macro with no value: false");
        assertEquals(0L, eval("!EMPTY", m), "Bloop's #if !TAA_FAST");
        assertNull(eval("MAYBE && !EMPTY", m), "an unknown macro reached first still leaves it unknown");
        assertNull(eval("SELF", m), "recursive macro");
        assertNull(eval("WORDS", m));
        assertNull(eval("MAYBE > 1", m));
        assertNull(eval("defined MAYBE", m));
        assertNull(eval("FUNC(1) > 0", m), "macro call");
        assertNull(eval("1 / 0"));
        assertNull(eval("1 +"));
        assertNull(eval(""));
        assertNull(eval("(1"));
    }

    @Test
    void floatsCountByTheirWholePart() {
        MacroTable m = new MacroTable(Map.of("FLOATY", "1.5", "ZERO", "0.0", "HALF", ".5f"));
        assertEquals(1L, eval("1.0"));
        assertEquals(1L, eval("FLOATY", m));
        assertFalseExpr("FLOATY > 1", m);
        assertFalseExpr("ZERO != 0", m);
        assertEquals(0L, eval("HALF", m));
        assertNull(eval("1.0.0"));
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

    @Test
    void macroValuesAreSplicedAsTokensNotAsValues() {
        MacroTable m = new MacroTable(Map.of("N", "2 + 1", "P", "(2 + 1)", "NEG", "-1", "EMPTY", ""));
        // C replaces N by its text: 2 + 1 * 2 is 4, not 6.
        assertTrueExpr("N * 2 == 4", m);
        assertTrueExpr("P * 2 == 6", m);
        assertEquals(5L, eval("N + N - 1", m));
        assertEquals(-2L, eval("2 * NEG", m));
        assertEquals(1L, eval("EMPTY + 1", m), "an empty macro leaves a unary plus");
        assertEquals(0L, eval("0 && N", m));
    }

    @Test
    void runawayExpansionIsUnevaluableNotSlow() {
        MacroTable m = new MacroTable();
        m.define("A0", "1");
        for (int i = 1; i <= 30; i++) {
            m.define("A" + i, "A" + (i - 1) + " + A" + (i - 1));
        }
        // Preemptive: without the expansion limit this takes 2^30 evaluations, and must not hang the suite.
        assertNull(assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), () -> eval("A30", m)));
    }
}
