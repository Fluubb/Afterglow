package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The pack built into Afterglow: it must load and compile as the mod would on Vulkan. */
class BuiltinPackTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.builtin"));

    static Map<String, String> macros() {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", "260300");
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_OS_WINDOWS", "");
        macros.put("MC_GL_VENDOR_NVIDIA", "");
        macros.putAll(RenderStage.macros());
        macros.putAll(IrisFeatures.macros(true));
        return macros;
    }

    static PackCompiler.CompiledPack compile(Map<String, String> options) throws Exception {
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext("minecraft:overworld", options, macros()));
            assertEquals(java.util.List.of(), loaded.warnings(), "warnings with " + options);
            PackCompiler.CompiledPack compiled = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(compiled.gbufferError(), compiled.gbufferError());
            assertNull(compiled.shadowError(), compiled.shadowError());
            assertNull(compiled.computeError(), compiled.computeError());
            return compiled;
        }
    }

    @Test
    void loadsAndCompilesWithDefaults() throws Exception {
        compile(Map.of());
    }

    @Test
    void hasTheGbufferPrograms() throws Exception {
        compile(Map.of());
        for (String program : java.util.List.of("gbuffers_terrain", "gbuffers_entities", "gbuffers_basic")) {
            assertTrue(java.nio.file.Files.exists(PACK.resolve("shaders/" + program + ".fsh")), program);
        }
    }

    @Test
    void hasShadowsAndDeferredLighting() throws Exception {
        PackCompiler.CompiledPack compiled = compile(Map.of());
        assertNotNull(compiled.shadowProgram(), "shadow program");
        assertTrue(compiled.deferredPrograms().stream().anyMatch(p -> p.name().equals("deferred")), "deferred program");
        for (String name : java.util.List.of("agFogDensity", "agSunTint", "agWaterTint")) {
            assertTrue(compiled.customUniforms().slots().containsKey(name), name);
        }
    }

    @Test
    void hasItsOwnWater() throws Exception {
        PackCompiler.CompiledPack compiled = compile(Map.of());
        assertTrue(compiled.gbufferPrograms().stream().anyMatch(p -> p.programName().equals("gbuffers_water")),
            "gbuffers_water among " + compiled.gbufferPrograms().size() + " gbuffer programs");
    }

    @Test
    void hasCompositesBloomAndFinal() throws Exception {
        java.util.List<String> names = compile(Map.of()).programs().stream().map(PackCompiler.CompiledProgram::name).toList();
        assertTrue(names.containsAll(java.util.List.of("composite", "composite1", "composite2", "final")), names.toString());
        java.util.List<String> noBloom = compile(Map.of("BLOOM", "false")).programs().stream()
            .map(PackCompiler.CompiledProgram::name).toList();
        assertFalse(noBloom.contains("composite1"), noBloom.toString());
    }

    @Test
    void nameCannotBeAFileName() {
        assertTrue(BuiltinPack.isBuiltin("afterglow:default"));
        assertFalse(BuiltinPack.isBuiltin("afterglow-default"));
        assertFalse(BuiltinPack.isBuiltin(""));
    }
}
