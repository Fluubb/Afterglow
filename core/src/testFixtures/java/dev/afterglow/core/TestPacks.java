package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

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

    /**
     * The pack's cloud march GLSL that the native cloudmarch pass replaced (src/passfixtures/cloudmarch, from the
     * afterglow.cloudfixtures system property the test tasks set), as files to put into a copy of the built-in pack:
     * shaders/deferred1_a.csh and shaders/deferred1_b.csh.
     */
    public static Map<String, String> cloudFixtureFiles() throws IOException {
        Path fixtures = Path.of(System.getProperty("afterglow.cloudfixtures"));
        Map<String, String> files = new LinkedHashMap<>();
        for (String name : List.of("deferred1_a.csh", "deferred1_b.csh")) {
            files.put("shaders/" + name, Files.readString(fixtures.resolve(name), StandardCharsets.UTF_8));
        }
        return files;
    }

    /**
     * The two programs of the cloud views' pack look (src/passfixtures/cloudlook): deferred2_a lays the clouds over the
     * pack's sky, deferred2_b finishes the picture as final does. With CLOUD_LOOK_IMAGES added to shaders.properties.
     */
    public static Map<String, String> cloudLookFiles() throws IOException {
        Path fixtures = Path.of(System.getProperty("afterglow.cloudfixtures")).resolveSibling("cloudlook");
        Map<String, String> files = new LinkedHashMap<>();
        for (String name : List.of("deferred2_a.csh", "deferred2_b.csh")) {
            files.put("shaders/" + name, Files.readString(fixtures.resolve(name), StandardCharsets.UTF_8));
        }
        return files;
    }

    /** The images the pack-look programs write: the picture (window-sized) and the metered exposure. */
    public static final String CLOUD_LOOK_IMAGES = """

        image.cloud_look_img = cloud_look_sampler rgba rgba16f half_float false true 1.0 1.0
        image.cloud_look_exposure_img = cloud_look_exposure_sampler rgba rgba16f half_float false false 1 1
        """;

    /**
     * A copy of the built-in pack with files put in (path under the pack's root to content) and its
     * shaders/shaders.properties passed through properties, compiled as compile does.
     */
    public static PackCompiler.CompiledPack compileBuiltinWith(Map<String, String> files,
                                                               UnaryOperator<String> properties, String dimension,
                                                               Map<String, String> options) throws Exception {
        Path copy = Files.createTempDirectory("afterglow-builtin-copy");
        try {
            Path root = builtinRoot();
            try (Stream<Path> walk = Files.walk(root)) {
                for (Path file : (Iterable<Path>) walk::iterator) {
                    Path to = copy.resolve(root.relativize(file).toString());
                    if (Files.isDirectory(file)) {
                        Files.createDirectories(to);
                    } else {
                        Files.copy(file, to);
                    }
                }
            }
            for (Map.Entry<String, String> file : files.entrySet()) {
                Files.writeString(copy.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
            }
            Path props = copy.resolve("shaders/shaders.properties");
            Files.writeString(props, properties.apply(Files.readString(props, StandardCharsets.UTF_8)),
                StandardCharsets.UTF_8);
            return compile(copy, dimension, options);
        } finally {
            try (Stream<Path> walk = Files.walk(copy)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.delete(p);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            }
        }
    }
}
