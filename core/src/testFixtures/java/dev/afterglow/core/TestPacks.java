package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiling a pack in tests as the mod compiles it on Vulkan, shared by core's tests and the mod's (the native pass
 * device tests run the built-in pack's own GLSL as their reference).
 */
public final class TestPacks {
    private TestPacks() {}

    /** The vanilla include files gbuffer programs pull in, as minimal copies. */
    public static final Map<String, String> INCLUDES = VanillaStandIns.INCLUDES;

    /** The built-in pack's folder, from the afterglow.builtin system property the test tasks set. */
    public static Path builtinRoot() {
        return Path.of(System.getProperty("afterglow.builtin"));
    }

    /** The macros the mod gives the built-in pack on Vulkan, with stand-in numbers for the biomes it names. */
    public static Map<String, String> builtinMacros() {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", "260300");
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_OS_WINDOWS", "");
        macros.put("MC_GL_VENDOR_NVIDIA", "");
        macros.putAll(RenderStage.macros());
        macros.putAll(IrisFeatures.macros(true));
        // The mod numbers every biome the game declares; these stand in for the ones the pack names.
        String[] biomes = {"SWAMP", "MANGROVE_SWAMP", "RIVER", "FROZEN_RIVER", "BEACH", "SNOWY_BEACH", "WARM_OCEAN",
            "LUKEWARM_OCEAN", "DEEP_LUKEWARM_OCEAN", "DEEP_OCEAN", "COLD_OCEAN", "DEEP_COLD_OCEAN", "FROZEN_OCEAN",
            "DEEP_FROZEN_OCEAN", "LUSH_CAVES", "JUNGLE", "BAMBOO_JUNGLE", "SPARSE_JUNGLE", "DARK_FOREST", "PALE_GARDEN", "OCEAN",
            "STONY_SHORE", "JAGGED_PEAKS", "FROZEN_PEAKS", "STONY_PEAKS", "SNOWY_SLOPES", "GROVE", "MEADOW", "CHERRY_GROVE",
            "WINDSWEPT_HILLS", "WINDSWEPT_GRAVELLY_HILLS", "WINDSWEPT_FOREST", "TAIGA", "SNOWY_TAIGA", "OLD_GROWTH_PINE_TAIGA",
            "OLD_GROWTH_SPRUCE_TAIGA", "DESERT", "BADLANDS", "ERODED_BADLANDS", "WOODED_BADLANDS", "SAVANNA",
            "SAVANNA_PLATEAU", "WINDSWEPT_SAVANNA"};
        for (int i = 0; i < biomes.length; i++) {
            macros.put("BIOME_" + biomes[i], String.valueOf(i + 1));
        }
        return macros;
    }

    /**
     * The pack at packRoot loaded for dimension with these options and the built-in pack's macros, and compiled with
     * shaderc validation. It must load without warnings and with every kind of program compiled.
     */
    public static PackCompiler.CompiledPack compile(Path packRoot, String dimension, Map<String, String> options)
            throws Exception {
        try (PackFiles files = PackFiles.open(packRoot); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext(dimension, options, builtinMacros()));
            assertEquals(List.of(), loaded.warnings(), "warnings with " + options);
            PackCompiler.CompiledPack compiled = PackCompiler.compile(loaded, validator, INCLUDES);
            assertNull(compiled.gbufferError(), compiled.gbufferError());
            assertNull(compiled.shadowError(), compiled.shadowError());
            assertNull(compiled.computeError(), compiled.computeError());
            assertNull(compiled.beginError(), compiled.beginError());
            assertNull(compiled.passComputeError(), compiled.passComputeError());
            return compiled;
        }
    }
}
