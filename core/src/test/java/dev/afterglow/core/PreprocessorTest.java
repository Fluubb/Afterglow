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
    void aDifferingRedefinitionIsPrecededByUndef() {
        // Bloop defines TILT_ANGLE twice; Iris's preprocessor takes the second, the game's compiler would refuse it.
        MacroTable macros = new MacroTable(Map.of("MC_VERSION", "260300"));
        String text = "#define A 1\n#define A 1\nx\n#define A 2\n#define F(x) x\n#define F(y) y\n#define MC_VERSION 1\n";
        String r = Preprocessor.process(text, macros, "f.glsl").text();
        assertEquals("#define A 1\n#define A 1\nx\n#undef A\n#line 4\n#define A 2\n"
            + "#define F(x) x\n#undef F\n#line 6\n#define F(y) y\n#undef MC_VERSION\n#line 7\n#define MC_VERSION 1\n", r);
        assertEquals("2", macros.textOf("A"));
        assertEquals(text, Preprocessor.process(text, new MacroTable(), "shaders.properties").text(),
            "properties files keep their lines");
    }

    @Test
    void aConditionWithUnmatchedParenthesesIsFalse() {
        Preprocessor.Result r = Preprocessor.process("#if (in(biome, X)\nno\n#elif ((1)\nno\n#else\nyes\n#endif\n",
            new MacroTable(), "f.glsl");
        assertEquals("\n\n\n\n\nyes\n\n", r.text());
        assertEquals(2, r.warnings().size(), r.warnings().toString());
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
    void aBackslashEndingALineInsideABlockCommentIsBlanked() {
        // ASCII art in a published pack's comment. The game's compiler rejects line continuations at the GLSL
        // version packs declare, and inside a block comment the backslash means nothing.
        String src = "/*\n| art \\\n*/\ncode; // a line comment \\\n#define M 1 \\\n  + 1\n/* open \\\n*/ x \\\n";
        // The directive in the middle is put on one line, which is another test's business.
        assertEquals("/*\n| art  \n*/\ncode; // a line comment \\\n#define M 1    + 1\n\n/* open  \n*/ x \\\n", out(src));
    }

    @Test
    void aDirectiveAfterACommentOnItsLineIsStillADirective() {
        assertEquals("/* c */ #define X\n\nlive\n\n", out("/* c */ #define X\n#ifdef X\nlive\n#endif\n"));
        assertEquals("/*\nnote */ #define X\n\nlive\n\n", out("/*\nnote */ #define X\n#ifdef X\nlive\n#endif\n"));
        // The commented #ifdef must open its own conditional, or the #else would attach to A.
        assertEquals("\n\n\n\nnotb\n\n\n",
            run("#ifdef A\n/* c */ #ifdef B\nb\n#else\nnotb\n#endif\n#endif\n", new MacroTable(Map.of("A", ""))).text());
        // A comment that does not close on the line still hides what follows it.
        assertEquals("/* open\n#define Y */\n\n\n\n", out("/* open\n#define Y */\n#ifdef Y\nno\n#endif\n"));
    }

    @Test
    void backslashContinuationsAreJoinedForEvaluation() {
        String src = "#define A 1\n#if A == 1 && \\\n    A != 2\nyes\n#endif\n";
        assertEquals("#define A 1\n\n\nyes\n\n", out(src));
        String def = "#define LONG 1 + \\\n  2\n#if LONG == 3\nyes\n#endif\n";
        // The define itself is kept on one line, with an empty line where its second one was.
        assertEquals("#define LONG 1 +    2\n\n\nyes\n\n", out(def));
    }

    @Test
    void aMacroWrittenOverSeveralLinesIsPutOnOne() {
        // The game's compiler rejects line continuations at the GLSL versions packs declare.
        String src = "#define printString(s) {      \\\n    uint[] c = uint[] s;      \\\n    go(c);  \\\n}\nafter\n";
        String result = out(src);
        assertFalse(result.contains("\\"), result);
        assertEquals(src.split("\n", -1).length, result.split("\n", -1).length);
        assertTrue(result.startsWith("#define printString(s) {"), result);
        assertTrue(result.split("\n", -1)[0].contains("go(c);") && result.split("\n", -1)[0].strip().endsWith("}"), result);
        assertEquals("after", result.split("\n", -1)[4]);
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
