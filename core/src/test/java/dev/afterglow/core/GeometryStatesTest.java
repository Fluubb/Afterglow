package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GeometryStates.AlphaTest;
import dev.afterglow.core.GeometryStates.Blend;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeometryStatesTest {
    static final Blend ALPHA = new Blend(false, "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "ONE", "ONE_MINUS_SRC_ALPHA");

    @Test
    void nothingDeclaredMeansNothingChanges() {
        GeometryStates s = GeometryStates.parse("texture.noise=tex/noise.png\nclouds=off\n");
        assertEquals(Optional.empty(), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_water"));
        assertTrue(s.warnings().isEmpty());
        assertEquals(Optional.empty(), GeometryStates.NONE.blendFor("gbuffers_water", 3));
    }

    @Test
    void aProgramBlendAppliesToEveryBufferUnlessOneIsNamed() {
        GeometryStates s = GeometryStates.parse("""
            blend.gbuffers_water=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ONE_MINUS_SRC_ALPHA
            blend.gbuffers_water.colortex4 = off
            blend.gbuffers_textured.colortex4=off
            """);
        assertEquals(Optional.of(ALPHA), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.of(ALPHA), s.blendFor("gbuffers_water", 3));
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 4));
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_textured", 4));
        assertEquals(Optional.empty(), s.blendFor("gbuffers_textured", 0));
        assertTrue(s.warnings().isEmpty(), s.warnings().toString());
    }

    @Test
    void aBufferMayBeNamedByItsLegacyName() {
        GeometryStates s = GeometryStates.parse("blend.gbuffers_water.gaux1=off\nblend.shadow.shadowcolor1=ONE ZERO ONE ZERO\n");
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 4));
        // The shadow program's buffers are the shadow colour targets.
        assertEquals(Optional.of(new Blend(false, "ONE", "ZERO", "ONE", "ZERO")), s.blendFor("shadow", 1));
    }

    @Test
    void aProgramOffSwitchesBlendingOffEverywhere() {
        GeometryStates s = GeometryStates.parse("blend.gbuffers_water=off\n");
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 6));
    }

    @Test
    void badLinesWarnAndAreIgnored() {
        GeometryStates s = GeometryStates.parse("""
            blend.gbuffers_water=SRC_ALPHA SHINY ONE ZERO
            blend.gbuffers_water.depthtex0=off
            blend.gbuffers_terrain=ONE ZERO
            alphaTest.gbuffers_water=LESS 0.5
            alphaTest.gbuffers_terrain=GREATER lots
            """);
        assertEquals(Optional.empty(), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.empty(), s.blendFor("gbuffers_terrain", 0));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_water"));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_terrain"));
        assertEquals(5, s.warnings().size(), s.warnings().toString());
        assertTrue(s.warnings().get(0).contains("shaders.properties:1") && s.warnings().get(0).contains("SHINY"), s.warnings().get(0));
        assertTrue(s.warnings().get(3).contains("LESS"), s.warnings().get(3));
    }

    @Test
    void alphaTestReadsGreaterAndOff() {
        GeometryStates s = GeometryStates.parse("alphaTest.gbuffers_water=GREATER 0.0001\nalphaTest.gbuffers_terrain = off\n");
        assertEquals(Optional.of(new AlphaTest(false, 0.0001f)), s.alphaTestFor("gbuffers_water"));
        assertEquals(Optional.of(AlphaTest.OFF), s.alphaTestFor("gbuffers_terrain"));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_entities"));
    }

    @Test
    void theLoaderReadsThemAfterTheConditionals(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/lib"));
        Files.writeString(tmp.resolve("shaders/lib/settings.glsl"), "#define WATER_STYLE 1 //[1 2]\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"),
            "#include \"/lib/settings.glsl\"\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        Files.writeString(tmp.resolve("shaders/shaders.properties"), """
            #if WATER_STYLE == 2
            blend.gbuffers_water=off
            #else
            blend.gbuffers_water=ONE ZERO ONE ZERO
            #endif
            alphaTest.gbuffers_water=GREATER 0.5
            """);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(Optional.of(new Blend(false, "ONE", "ZERO", "ONE", "ZERO")), pack.geometryStates().blendFor("gbuffers_water", 0));
            assertEquals(Optional.of(new AlphaTest(false, 0.5f)), pack.geometryStates().alphaTestFor("gbuffers_water"));
        }
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack other = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of("WATER_STYLE", "2"), Map.of()));
            assertEquals(Optional.of(Blend.OFF), other.geometryStates().blendFor("gbuffers_water", 0));
        }
    }
}
