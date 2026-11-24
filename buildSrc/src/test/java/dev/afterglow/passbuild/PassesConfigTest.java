package dev.afterglow.passbuild;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class PassesConfigTest {
    @Test
    void parsesVariants() {
        assertEquals(List.of(new PassesConfig.Entry("exposure", "histogram", "exposure/histogram.slang", List.of("subgroup"))),
            PassesConfig.parse("# a comment\n\nexposure.histogram = exposure/histogram.slang subgroup\n", "passes.properties"));
    }

    @Test
    void namesTheBuildsOfAnEntry() {
        PassesConfig.Entry entry = new PassesConfig.Entry("exposure", "histogram", "exposure/histogram.slang", List.of("subgroup"));
        assertEquals("histogram", entry.fileName(""));
        assertEquals("histogram.subgroup", entry.fileName("subgroup"));
        assertEquals("AG_SUBGROUP", PassesConfig.Entry.macro("subgroup"));
        assertTrue(entry.slang());
    }

    @Test
    void aBadLineNamesItsNumber() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
            () -> PassesConfig.parse("bloom.downsample = bloom/bloom.slang\nbloom = x.slang\n", "passes.properties"));
        assertTrue(e.getMessage().contains("line 2"), e.getMessage());
        assertThrows(IllegalStateException.class,
            () -> PassesConfig.parse("a.b = x.slang\na.b = y.slang\n", "passes.properties"));
        assertThrows(IllegalStateException.class, () -> PassesConfig.parse("a.b = x.hlsl\n", "passes.properties"));
    }

    @Test
    void anEntryMarkedExactKeepsItsFloatMathAsWritten() {
        PassesConfig.Entry exact = PassesConfig.parse("cloudmarch.march = cloudmarch/cloudmarch.slang exact\n"
            + "exposure.histogram = exposure/histogram.slang subgroup\n", "passes.properties").get(0);
        assertTrue(exact.exact());
        assertEquals(List.of(), exact.variants(), "exact is not a variant");
        assertFalse(new PassesConfig.Entry("exposure", "histogram", "exposure/histogram.slang", List.of("subgroup")).exact());
    }
}
