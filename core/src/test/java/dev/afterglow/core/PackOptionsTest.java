package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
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
    void theDeclaredValueIsAllowedWhenTheListLeavesItOut() {
        // Complementary: 0 (off) is only the default, and its low profiles set COLORED_LIGHTING=0.
        PackOptions o = PackOptions.discover(Map.of("shaders/lib/common.glsl",
            "#define COLORED_LIGHTING 0 //[128 192 256]\nconst int shadowMapResolution = 3000; //[1024 2048]\n"), null);
        assertEquals(List.of("0", "128", "192", "256"), option(o, "COLORED_LIGHTING").allowed());
        assertEquals(List.of("3000", "1024", "2048"), option(o, "shadowMapResolution").allowed());
        assertEquals(Map.of("COLORED_LIGHTING", "0"), o.check(Map.of("COLORED_LIGHTING", "0")).accepted());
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

    static final String CONSTS = "const int shadowMapResolution = 2048; //[512 1024 2048 4096]\n"
        + "const float shadowDistance          = 128.0; // Distance [64.0 128.0 256.0]\n"
        + "const float sunPathRotation = 0.0;\n"
        + "  const bool shadowHardwareFiltering = true; // on a screen\n"
        + "const bool generateShadowMipmap = false;\n";

    static PackOptions discoverConsts(String properties) {
        return PackOptions.discover(Map.of("shaders/lib/common.glsl", CONSTS), properties);
    }

    @Test
    void constsWithAValueListAndConstBoolsOnAScreenAreOptions() {
        PackOptions o = discoverConsts("screen=shadowMapResolution shadowDistance shadowHardwareFiltering\n");
        assertEquals("2048", option(o, "shadowMapResolution").defaultValue());
        assertEquals(List.of("512", "1024", "2048", "4096"), option(o, "shadowMapResolution").allowed());
        assertEquals("128.0", option(o, "shadowDistance").defaultValue());
        assertFalse(option(o, "shadowDistance").toggle());
        assertNull(option(o, "sunPathRotation"), "a const with no value list is not an option");
        assertTrue(option(o, "shadowHardwareFiltering").toggle());
        assertEquals("true", option(o, "shadowHardwareFiltering").defaultValue());
        assertNull(option(o, "generateShadowMipmap"), "not named on any screen");
        assertTrue(o.macroValues(Map.of()).isEmpty(), "consts are not macros");
    }

    @Test
    void applyingAConstOverrideRewritesItsValueOnly() throws PackException {
        PackOptions o = discoverConsts("screen=shadowHardwareFiltering\n");
        String changed = o.apply(CONSTS, Map.of("shadowDistance", "256.0", "shadowMapResolution", "4096",
            "shadowHardwareFiltering", "false"));
        String[] after = changed.split("\n", -1);
        assertEquals("const int shadowMapResolution = 4096; //[512 1024 2048 4096]", after[0]);
        assertEquals("const float shadowDistance          = 256.0; // Distance [64.0 128.0 256.0]", after[1]);
        assertEquals("const float sunPathRotation = 0.0;", after[2]);
        assertEquals("  const bool shadowHardwareFiltering = false; // on a screen", after[3]);
        assertEquals("const bool generateShadowMipmap = false;", after[4]);
        assertEquals(256f, ShadowSettings.parse(List.of(changed), new java.util.ArrayList<>()).distance());
    }

    @Test
    void optionsAreReadFromAPackWithoutLoadingIt(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        java.nio.file.Path shaders = java.nio.file.Files.createDirectories(dir.resolve("pack/shaders/lib"));
        java.nio.file.Files.writeString(shaders.resolve("settings.glsl"), SETTINGS);
        java.nio.file.Files.writeString(shaders.resolve("common.glsl"), CONSTS);
        java.nio.file.Files.writeString(shaders.getParent().resolve("shaders.properties"), PROPERTIES);
        try (PackFiles files = PackFiles.open(dir.resolve("pack"))) {
            PackOptions o = PackOptions.read(files);
            assertEquals("2", option(o, "SHADOW_QUALITY").defaultValue());
            assertNull(option(o, "INTERNAL_HELPER"), "shaders.properties was read: not on a screen");
            assertEquals("128.0", option(o, "shadowDistance").defaultValue());
        }
    }

    @Test
    void theReportListsEveryOptionWithItsCurrentValue() {
        PackOptions o = discover(PROPERTIES);
        String report = o.report(Map.of("SHADOW_QUALITY", "-1"));
        assertTrue(report.contains("SHADOW_QUALITY = -1   (default 2; allowed: -1 0 1 2 3 4 5)"), report);
        assertTrue(report.contains("BLOOM = true   (default true; allowed: true false)"), report);
        assertTrue(PackOptions.NONE.options().isEmpty());
    }

    @Test
    void optionsAreFoundAndSetInIncludedFilesOfAnyName(@TempDir Path tmp) throws Exception {
        // Sildur's keeps its options in `shaders.settings`, which only an #include marks as source.
        Files.createDirectories(tmp.resolve("shaders/lib"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), "#include \"/shaders.settings\"\nvoid main() { gl_FragData[0] = vec4(GLOW); }\n");
        Files.writeString(tmp.resolve("shaders/final.vsh"), "void main() { gl_Position = ftransform(); }\n");
        Files.writeString(tmp.resolve("shaders/shaders.settings"), "#define GLOW 1 //[0 1 2]\n#include \"lib/more.inc\"\n");
        Files.writeString(tmp.resolve("shaders/lib/more.inc"), "#define DEEP 3 //[3 4]\n");
        Files.writeString(tmp.resolve("shaders/notes.txt"), "#define STRAY 1 //[0 1]\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            assertEquals(java.util.Set.of("shaders/final.fsh", "shaders/final.vsh", "shaders/shaders.settings", "shaders/lib/more.inc"),
                PackSources.paths(files));
            PackOptions options = PackOptions.read(files);
            assertEquals("shaders/shaders.settings", option(options, "GLOW").file());
            assertNotNull(option(options, "DEEP"), "an include of an include");
            assertNull(option(options, "STRAY"), "a file nothing includes is not source");
        }
    }
}
