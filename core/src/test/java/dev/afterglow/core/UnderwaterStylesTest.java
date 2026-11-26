package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The built-in pack's underwater styles: a style resolves to the agUnder* uniforms the shaders read. */
class UnderwaterStylesTest {

    /** The pack's custom uniforms as the loader would make them with these options, and which options are live. */
    static CustomUniforms uniforms(Map<String, String> options, List<String> live) throws Exception {
        PackOptions packOptions = BuiltinPackTest.options();
        Map<String, String> macros = new LinkedHashMap<>(BuiltinPackTest.macros());
        macros.putAll(packOptions.macroValues(options));
        MacroTable table = new MacroTable(macros);
        String properties = Preprocessor.process(BuiltinPackTest.properties(), table, "shaders.properties").text();
        return CustomUniforms.parse(properties, macros, live);
    }

    static FrameState state() {
        return CustomUniformsTest.frame(6000, 70f, 0.016f, GameValues.NONE);
    }

    static float[] read(CustomUniforms uniforms, float[] pool, String name) {
        Integer slot = uniforms.slots().get(name);
        assertNotNull(slot, name + " is a custom uniform");
        return Arrays.copyOfRange(pool, slot * 4, slot * 4 + 4);
    }

    static float[] under(String name, Map<String, String> options) throws Exception {
        CustomUniforms uniforms = uniforms(options, List.of());
        return read(uniforms, uniforms.evaluate(state()), name);
    }

    static float[] three(float[] v) {
        return Arrays.copyOf(v, 3);
    }

    @Test
    void glassAtDefaultsIsTodaysLook() throws Exception {
        assertArrayEquals(new float[] {1, 0, 0, 1}, under("agUnderLook", Map.of()));
        assertArrayEquals(new float[] {1, 1, 1, 1}, under("agUnderShafts", Map.of()));
        assertArrayEquals(new float[] {1, 1, 1, 1}, under("agUnderMedium", Map.of()));
        assertArrayEquals(new float[] {1, 1, 0}, three(under("agUnderWindow", Map.of())));
        assertArrayEquals(new float[] {1, 1, 1}, three(under("agUnderTint", Map.of())));
    }

    @Test
    void matchSurfaceFollowsTheSurfaceStyle() throws Exception {
        CustomUniforms uniforms = uniforms(Map.of(), List.of("WATER_STYLE"));
        float[] vivid = uniforms.evaluate(state(), new double[] {2.0});
        assertEquals(2f, read(uniforms, vivid, "agUnderLook")[0]);
        assertEquals(1.25f, read(uniforms, vivid, "agUnderShafts")[0], 1e-6f);
        float[] pillow = uniforms.evaluate(state(), new double[] {0.0});
        assertEquals(0f, read(uniforms, pillow, "agUnderLook")[0]);
        assertEquals(1.6f, read(uniforms, pillow, "agUnderShafts")[0], 1e-6f);
    }

    @Test
    void anExplicitStyleIgnoresTheSurface() throws Exception {
        Map<String, String> options = Map.of("UNDERWATER_STYLE", "0", "WATER_STYLE", "2");
        assertEquals(0f, under("agUnderLook", options)[0]);
        assertEquals(1.5f, under("agUnderMedium", options)[3], 1e-6f);
    }

    @Test
    void slidersScaleTheStyle() throws Exception {
        assertEquals(2.5f, under("agUnderShafts", Map.of("UNDERWATER_STYLE", "2", "SHAFT_SIZE", "2.0"))[0], 1e-6f);
    }

    @Test
    void softnessOffsetsAreClamped() throws Exception {
        assertEquals(0f, under("agUnderLook", Map.of("UNDERWATER_STYLE", "1", "SHAFT_SOFTNESS", "-1.0"))[1]);
        assertEquals(1f, under("agUnderLook", Map.of("UNDERWATER_STYLE", "0", "SHAFT_SOFTNESS", "1.0"))[1]);
        assertEquals(1f, under("agUnderWindow", Map.of("UNDERWATER_STYLE", "0", "WINDOW_SOFTNESS", "1.0"))[2]);
    }

    @Test
    void moteShapeOverridesTheStyle() throws Exception {
        assertEquals(1f, under("agUnderLook", Map.of("UNDERWATER_STYLE", "1", "MOTE_SHAPE", "2"))[2]);
        assertEquals(0f, under("agUnderLook", Map.of("UNDERWATER_STYLE", "0", "MOTE_SHAPE", "1"))[2]);
    }

    @Test
    void everyUnderwaterStyleCompilesEverywhere() throws Exception {
        for (String style : List.of("3", "1", "2", "0")) {
            for (String dimension : List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")) {
                BuiltinPackTest.compile(dimension, Map.of("UNDERWATER_STYLE", style));
            }
        }
        BuiltinPackTest.compile(Map.of("SHADOWS", "false", "UNDERWATER_STYLE", "0"));
    }

    @Test
    void staysWithinTheUniformBudget() throws Exception {
        CustomUniforms uniforms = uniforms(Map.of(), List.of());
        assertTrue(uniforms.slots().containsKey("agUnderTint"), "the underwater uniforms are there");
        assertTrue(uniforms.slots().size() <= CustomUniforms.SLOTS, uniforms.slots().size() + " slots");
        assertEquals(List.of(), uniforms.warnings());
    }

    static String composite3Source(Map<String, String> options) throws Exception {
        return BuiltinPackTest.compile(options).programs().stream().filter(p -> p.name().equals("composite3"))
            .findFirst().orElseThrow().fragmentSource();
    }

    /** The body of a function in a source, from its signature to its closing brace at the start of a line. */
    static String function(String source, String signature) {
        int start = source.indexOf(signature);
        assertTrue(start >= 0, signature + " is in the source");
        return source.substring(start, source.indexOf("\n}\n", start) + 3);
    }

    @Test
    void shaftsReadTheirControls() throws Exception {
        String source = composite3Source(Map.of());
        for (String control : List.of("agUnderShafts.y", "agUnderShafts.z", "agUnderShafts.w", "agUnderLook.y")) {
            assertTrue(source.contains(control), "shafts read " + control);
        }
        assertTrue(source.contains("shaftEdge("), "shaft edges can be softened");
    }

    @Test
    void crispShaftsKeepTheExactStretch() throws Exception {
        String source = composite3Source(Map.of());
        assertTrue(function(source, "float shaftEdge(").contains("feather <= 0.0"), "a hard edge without feather");
        assertTrue(function(source, "float shaftsAlong(").contains("feather > 0.0 ? 8 : 4"),
            "four samples a stretch for crisp shafts, as before");
    }

    @Test
    void shaftSizeIsClampedToTheCell() throws Exception {
        assertTrue(composite3Source(Map.of()).contains("min(size * agUnderShafts.x, vec2(SHAFT_CELL))"));
    }

    @Test
    void motesReadTheirShapeAndSize() throws Exception {
        String motes = function(composite3Source(Map.of()), "vec3 underwaterMotes(");
        for (String control : List.of("agUnderMedium.w", "agUnderLook.z", "agUnderLook.w")) {
            assertTrue(motes.contains(control), "motes read " + control);
        }
    }

    @Test
    void theWaterReadsItsMedium() throws Exception {
        String source = composite3Source(Map.of());
        for (String control : List.of("agUnderMedium.x", "agUnderMedium.y", "agUnderMedium.z", "* agUnderTint")) {
            assertTrue(source.contains(control), "the water under the eye reads " + control);
        }
        String water = BuiltinPackTest.compile(Map.of()).gbufferPrograms().stream()
            .filter(p -> p.programName().equals("gbuffers_water")).findFirst().orElseThrow().fragmentSource();
        assertTrue(function(water, "vec3 underwaterColor(").contains("agUnderTint"),
            "the water's underside takes the same tint as the haze");
    }

    @Test
    void theWindowReadsItsControls() throws Exception {
        String window = function(composite3Source(Map.of()), "vec3 surfaceFromBelow(");
        for (String control : List.of("agUnderWindow.x", "agUnderWindow.y", "agUnderWindow.z")) {
            assertTrue(window.contains(control), "the window reads " + control);
        }
    }

    /** deferred stores the water's light divided by 2.5 in an 8-bit buffer: a glimmer weight above 1 would swing
     *  samples below 0 and past what fits. */
    @Test
    void theRayLightGlimmerWeightStaysAtMostOne() throws Exception {
        String deferred = BuiltinPackTest.compile(Map.of()).deferredPrograms().stream()
            .filter(p -> p.name().equals("deferred")).findFirst().orElseThrow().fragmentSource();
        assertTrue(function(deferred, "float waterLightAlongRay(").contains("min(agUnderShafts.w, 1.0)"));
    }

    @Test
    void whereAShaftEntersTheSurfaceTakesTheUnderwaterColour() throws Exception {
        String source = composite3Source(Map.of());
        int at = source.indexOf("shaftOnSurface(worldPos)");
        assertTrue(at >= 0);
        String statement = source.substring(source.lastIndexOf("color +=", at), source.indexOf(";", at));
        assertTrue(statement.contains("agUnderTint"), statement);
    }
}
