package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OptionKindsTest {
    static final List<PackOptions.Option> OPTIONS = List.of(
        new PackOptions.Option("FOG_DENSITY", false, "1.0", List.of("0.0", "1.0", "2.0"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("SHADOWS", true, "true", List.of("true", "false"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("STYLE", false, "a", List.of("a", "b"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("SUN_R", false, "1.0", List.of("0.5", "1.0"), "shaders/lib/settings.glsl"));

    @Test
    void readsMoodLinesInOptionOrder() {
        OptionKinds kinds = OptionKinds.parse("""
            # afterglow.kind.SUN_R = mood
            #afterglow.kind.FOG_DENSITY=mood
            # afterglow.kind.SHADOWS = performance
            """, OPTIONS);
        assertEquals(List.of("FOG_DENSITY", "SUN_R"), kinds.mood());
        assertTrue(kinds.isMood("SUN_R"));
        assertFalse(kinds.isMood("SHADOWS"));
        assertEquals(List.of(), kinds.warnings());
    }

    @Test
    void toggleMayBeMood() {
        OptionKinds kinds = OptionKinds.parse("# afterglow.kind.SHADOWS = mood", OPTIONS);
        assertEquals(List.of("SHADOWS"), kinds.mood());
    }

    @Test
    void unknownOptionAndWordValuesStayPerformanceWithAWarning() {
        OptionKinds kinds = OptionKinds.parse("""
            # afterglow.kind.MISSING = mood
            # afterglow.kind.STYLE = mood
            # afterglow.kind.FOG_DENSITY = loud
            """, OPTIONS);
        assertEquals(List.of(), kinds.mood());
        assertEquals(3, kinds.warnings().size(), kinds.warnings().toString());
        assertTrue(kinds.warnings().get(0).contains("MISSING"));
        assertTrue(kinds.warnings().get(1).contains("STYLE"));
        assertTrue(kinds.warnings().get(2).contains("loud"));
    }

    @Test
    void aMoodOptionReadAsAMacroIsNotLive() {
        OptionKinds kinds = OptionKinds.parse("""
            # afterglow.kind.FOG_DENSITY = mood
            # afterglow.kind.SUN_R = mood
            """, OPTIONS);
        OptionKinds checked = kinds.withoutMacroReaders(java.util.Map.of(
            "shaders/lib/settings.glsl", "#define FOG_DENSITY 1.0 // [0.0 1.0 2.0]\n#define SUN_R 1.0 // [0.5 1.0]\n",
            "shaders/lib/fog.glsl", "#define FOG_K (FOG_DENSITY * 0.1)\nfloat f = FOG_K;\n"));
        assertEquals(List.of("SUN_R"), checked.mood());
        assertEquals(1, checked.warnings().size(), checked.warnings().toString());
        assertTrue(checked.warnings().get(0).contains("FOG_DENSITY"));
        assertTrue(checked.warnings().get(0).contains("shaders/lib/fog.glsl:1"));
    }

    @Test
    void noPropertiesNoKinds() {
        assertEquals(List.of(), OptionKinds.parse(null, OPTIONS).mood());
    }

    @Test
    void unknownValueOfMoodOptionFallsBackToDefault() {
        PackOptions options = PackOptions.discover(
            Map.of("shaders/lib/settings.glsl", "#define FOG_DENSITY 1.0 // [0.0 1.0 2.0]\n"), null);
        PackOptions.Checked checked = options.check(Map.of("FOG_DENSITY", "7.5"));
        assertFalse(checked.accepted().containsKey("FOG_DENSITY"));
        assertEquals(1, checked.rejected().size());
    }
}
