package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** When the built-in pack stands in for another, and when it runs at all. */
class BuiltinPackRulesTest {
    @Test
    void aChosenPackThatFailsFallsBackOnVulkan() {
        assertTrue(BuiltinPack.fallsBackFrom("BSL.zip", false, true));
    }

    @Test
    void theBuiltinPackFailingWhileStandingInIsTheLastResort() {
        assertFalse(BuiltinPack.fallsBackFrom("BSL.zip", true, true));
    }

    @Test
    void theBuiltinPackItselfAndOpenGlNeverFallBack() {
        assertFalse(BuiltinPack.fallsBackFrom(BuiltinPack.NAME, false, true));
        assertFalse(BuiltinPack.fallsBackFrom("BSL.zip", false, false));
    }

    @Test
    void theBuiltinChoiceRunsNothingOnOpenGl() {
        assertEquals("", BuiltinPack.runnable(BuiltinPack.NAME, false));
        assertEquals(BuiltinPack.NAME, BuiltinPack.runnable(BuiltinPack.NAME, true));
        assertEquals("BSL.zip", BuiltinPack.runnable("BSL.zip", false));
    }
}
