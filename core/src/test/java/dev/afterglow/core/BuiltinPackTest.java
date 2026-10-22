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
        // The mod numbers every biome the game declares; these stand in for the ones the pack names.
        String[] biomes = {"SWAMP", "MANGROVE_SWAMP", "RIVER", "FROZEN_RIVER", "BEACH", "SNOWY_BEACH", "WARM_OCEAN",
            "LUKEWARM_OCEAN", "DEEP_LUKEWARM_OCEAN", "DEEP_OCEAN", "COLD_OCEAN", "DEEP_COLD_OCEAN", "FROZEN_OCEAN",
            "DEEP_FROZEN_OCEAN", "LUSH_CAVES"};
        for (int i = 0; i < biomes.length; i++) {
            macros.put("BIOME_" + biomes[i], String.valueOf(i + 1));
        }
        return macros;
    }

    static PackCompiler.CompiledPack compile(Map<String, String> options) throws Exception {
        return compile("minecraft:overworld", options);
    }

    static PackCompiler.CompiledPack compile(String dimension, Map<String, String> options) throws Exception {
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext(dimension, options, macros()));
            assertEquals(java.util.List.of(), loaded.warnings(), "warnings with " + options);
            PackCompiler.CompiledPack compiled = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(compiled.gbufferError(), compiled.gbufferError());
            assertNull(compiled.shadowError(), compiled.shadowError());
            assertNull(compiled.computeError(), compiled.computeError());
            assertNull(compiled.beginError(), compiled.beginError());
            return compiled;
        }
    }

    @Test
    void loadsAndCompilesWithDefaults() throws Exception {
        compile(Map.of());
    }

    @Test
    void theNetherAndTheEndHaveTheirOwnLookAndNoShadows() throws Exception {
        for (String dimension : java.util.List.of("minecraft:the_nether", "minecraft:the_end")) {
            PackCompiler.CompiledPack compiled = compile(dimension, Map.of());
            assertNull(compiled.shadowProgram(), "shadow program in " + dimension);
            String deferred = compiled.deferredPrograms().stream().filter(p -> p.name().equals("deferred")).findFirst()
                .orElseThrow().fragmentSource();
            assertTrue(deferred.contains(dimension.endsWith("nether") ? "#define NETHER" : "#define END"), dimension);
        }
    }

    @Test
    void easesWorldValuesWhereItsImagesAndTheShadowMapAllowIt() throws Exception {
        PackCompiler.CompiledPack compiled = compile(Map.of());
        assertEquals(java.util.List.of("shadowcomp"),
            compiled.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
        assertTrue(compiled.images().images().stream().anyMatch(i -> i.name().equals("eased_img") && !i.clear()),
            "a window of eased values kept from frame to frame");
        assertTrue(compile(Map.of("SHADOWS", "false")).computePrograms().isEmpty(), "nothing to ease without shadows");

        // Without the pack's images the shafts work the floor out directly, and nothing is warned about.
        Map<String, String> macros = macros();
        IrisFeatures.macros(true).keySet().forEach(macros::remove);
        macros.putAll(IrisFeatures.macros(false));
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext("minecraft:overworld", Map.of(), macros));
            assertEquals(java.util.List.of(), loaded.warnings());
            PackCompiler.CompiledPack plain = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(plain.gbufferError(), plain.gbufferError());
            assertTrue(plain.computePrograms().isEmpty());
            assertTrue(plain.images().images().isEmpty());
        }
    }

    static boolean declaresWorldCopy(PackCompiler.CompiledPack compiled) {
        return compiled.images().images().stream().anyMatch(i -> i.name().equals("voxel_img"))
            || !compiled.images().buffers().isEmpty() || compiled.textures().custom().containsKey("blockAtlas");
    }

    @Test
    void worldReflectionsNeedImagesShadowsAndTheOverworld() throws Exception {
        PackCompiler.CompiledPack high = compile(Map.of());
        ImageDirectives.Image voxels = high.images().images().stream().filter(i -> i.name().equals("voxel_img"))
            .findFirst().orElseThrow();
        assertArrayEquals(new int[] {128, 64, 128}, voxels.size(1920, 1080));
        assertTrue(voxels.clear(), "the copy is rebuilt every frame");
        ImageDirectives.Image coarse = high.images().images().stream().filter(i -> i.name().equals("voxel_lod_img"))
            .findFirst().orElseThrow();
        assertArrayEquals(new int[] {32, 16, 32}, coarse.size(1920, 1080));
        assertTrue(coarse.clear());
        assertEquals(java.util.List.of(new ImageDirectives.Buffer(0, 50855936L)), high.images().buffers());
        assertTrue(high.textures().custom().containsKey("blockAtlas"), "the block atlas for the reflected faces");
        assertEquals(java.util.List.of(new ImageDirectives.Buffer(0, 28655616L)),
            compile(Map.of("WORLD_REFLECTION_RANGE", "96")).images().buffers());

        assertFalse(declaresWorldCopy(compile(Map.of("REFLECTIONS", "1"))), "Screen needs no copy");
        assertFalse(declaresWorldCopy(compile(Map.of("SHADOWS", "false"))), "the copy is built by the shadow pass");
        // shaders.properties is read once for every dimension (as Iris does), so the Nether keeps the declarations; its
        // programs never write or read them (no shadow pass there, and WORLD_REFLECTIONS is off).
        compile("minecraft:the_nether", Map.of());

        // Without the pack's images every value compiles, warns of nothing and declares nothing.
        Map<String, String> macros = macros();
        IrisFeatures.macros(true).keySet().forEach(macros::remove);
        macros.putAll(IrisFeatures.macros(false));
        for (String value : java.util.List.of("0", "1", "2", "3")) {
            try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
                ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                    new LoadContext("minecraft:overworld", Map.of("REFLECTIONS", value), macros));
                assertEquals(java.util.List.of(), loaded.warnings(), "warnings with REFLECTIONS=" + value);
                PackCompiler.CompiledPack plain = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
                assertNull(plain.gbufferError(), plain.gbufferError());
                assertNull(plain.shadowError(), plain.shadowError());
                assertFalse(declaresWorldCopy(plain), "REFLECTIONS=" + value + " without images");
            }
        }
    }

    static String compositeSource(Map<String, String> options) throws Exception {
        return compile(options).programs().stream().filter(p -> p.name().equals("composite")).findFirst().orElseThrow()
            .fragmentSource();
    }

    @Test
    void screenAndWorldReflectionsCompileTogether() throws Exception {
        assertTrue(compositeSource(Map.of()).contains("worldReflection("), "Screen + World traces the copy");
        assertTrue(compositeSource(Map.of("REFLECTIONS", "2")).contains("worldReflection("), "World traces the copy");
        assertFalse(compositeSource(Map.of("REFLECTIONS", "1")).contains("worldReflection("), "Screen does not");
    }

    @Test
    void theWorldCopyKeepsTheBlockSideUnderAnOverlay() throws Exception {
        // A grass block's side is drawn twice on the same face: the side, then a mostly see-through overlay. Only the
        // side goes into the copy, or the overlay could win and leave the hillside see-through in reflections.
        String shadow = compile(Map.of()).shadowProgram().vertexSource();
        // The pack's gtexture is the game's Sampler0 by the time the program is compiled.
        assertTrue(shadow.contains("textureLod(Sampler0, mc_midTexCoord.xy, 0.0).a"), "the copy skips see-through overlays");
    }

    @Test
    void worldHitsAreLitLikeTheBlockOnScreen() throws Exception {
        String composite = compositeSource(Map.of());
        assertTrue(composite.contains("lightLevels(face.light)"), "the stored lightmap read as the gbuffers read it");
        // Faces between two stored cells are never drawn, so their records are left from other frames: a ray only
        // meets a face coming from an open (or see-through) cell.
        assertTrue(composite.contains("cameFromOpen"), "no hits on faces between two stored cells");
    }

    @Test
    void theCloudsOptionChoosesWhoseCloudsAreDrawn() throws Exception {
        assertTrue(compile(Map.of()).settings().cloudsOff(), "Afterglow's clouds replace the game's");
        assertFalse(compile(Map.of("CLOUDS", "1")).settings().cloudsOff(), "the game's own clouds");
        assertTrue(compile(Map.of("CLOUDS", "0")).settings().cloudsOff(), "no clouds");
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
    void worksOutItsNoisyLightInAPassOfItsOwnOnlyWhenSomethingNeedsIt() throws Exception {
        java.util.List<String> high = compile(Map.of()).deferredPrograms().stream().map(p -> p.name()).toList();
        assertEquals(java.util.List.of("deferred", "deferred1"), high);
        java.util.List<String> potato = compile(PackScreens.parse(properties()).profile("POTATO")).deferredPrograms().stream()
            .map(p -> p.name()).toList();
        assertEquals(java.util.List.of("deferred1"), potato);
        java.util.List<String> nether = compile("minecraft:the_nether", Map.of()).deferredPrograms().stream()
            .map(p -> p.name()).toList();
        assertEquals(java.util.List.of("deferred", "deferred1"), nether);
    }

    @Test
    void theReflectionsOptionChoosesScreenWorldOrBoth() throws Exception {
        for (String value : java.util.List.of("0", "1", "2", "3")) {
            compile(Map.of("REFLECTIONS", value));
        }
        for (String steps : java.util.List.of("16", "40")) {
            compile(Map.of("SCREEN_REFLECTION_STEPS", steps));
        }
        for (String range : java.util.List.of("64", "96", "128", "192")) {
            compile(Map.of("WORLD_REFLECTION_RANGE", range));
        }
        PackScreens screens = PackScreens.parse(properties());
        assertEquals("3", screens.profile("HIGH").get("REFLECTIONS"));
        assertEquals("128", screens.profile("HIGH").get("WORLD_REFLECTION_RANGE"));
        assertEquals("3", screens.profile("ULTRA").get("REFLECTIONS"));
        assertEquals("192", screens.profile("ULTRA").get("WORLD_REFLECTION_RANGE"));
        assertEquals("1", screens.profile("MEDIUM").get("REFLECTIONS"));
        assertEquals("0", screens.profile("LOW").get("REFLECTIONS"));
        assertEquals("0", screens.profile("POTATO").get("REFLECTIONS"));
        // The old option mixed on and off with quality; its saved values must not be read as the new ones.
        try (PackFiles files = PackFiles.open(PACK)) {
            for (String path : files.listFiles()) {
                assertFalse(files.read(path).orElse("").contains("WATER_REFLECTIONS"), path + " still names WATER_REFLECTIONS");
            }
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

    static final java.util.List<String> PRESETS = java.util.List.of("POTATO", "LOW", "MEDIUM", "HIGH", "ULTRA");

    static String properties() throws Exception {
        return java.nio.file.Files.readString(PACK.resolve("shaders/shaders.properties"));
    }

    static PackOptions options() throws Exception {
        try (PackFiles files = PackFiles.open(PACK)) {
            return PackOptions.read(files);
        }
    }

    static final java.util.List<String> PAGES = java.util.List.of("LIGHTING", "SUN_COLOR", "SHADOWS", "ATMOSPHERE",
        "FOG_COLOR", "SKY_COLOR", "WATER", "UNDERWATER", "WATER_COLOR", "CAMERA", "COLOR", "EXPOSURE", "TONE", "SPLIT_TONE", "WORLD");

    @Test
    void hasFivePresetsAndAPageForEachPartOfThePicture() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        assertEquals(PRESETS, screens.profileNames());
        for (String page : PAGES) {
            assertNotNull(screens.page(page), page);
        }
        assertEquals(java.util.List.of(), screens.unplaced(options().options().stream().map(PackOptions.Option::name).toList()));
    }

    @Test
    void everyOptionAndPageHasANameAndADescription() throws Exception {
        PackLabels labels;
        try (PackFiles files = PackFiles.open(PACK)) {
            labels = PackLabels.read(files);
        }
        for (PackOptions.Option option : options().options()) {
            String name = option.name();
            assertNotEquals(name, labels.option(name), "a name for " + name);
            // A colour's red, green and blue sit on a page whose description covers them.
            if (!name.matches("[A-Z]+_[RGB]")) {
                assertFalse(labels.comment(name).isEmpty(), "a description of " + name);
            }
        }
        for (String page : PAGES) {
            assertNotEquals(page, labels.screen(page), "a title for " + page);
            assertFalse(labels.screenComment(page).isEmpty(), "a description of " + page);
        }
    }

    @Test
    void everyPresetCompiles() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        for (String preset : PRESETS) {
            compile(screens.profile(preset));
        }
    }

    @Test
    void everyQualityValueCompilesOnItsOwn() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        for (PackOptions.Option option : options().options()) {
            if (kinds.isMood(option.name())) {
                continue;
            }
            for (String value : option.allowed()) {
                if (!value.equals(option.defaultValue())) {
                    compile(Map.of(option.name(), value));
                }
            }
        }
    }

    @Test
    void theFinerControlsAreAllMood() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        for (String option : java.util.List.of("BLOCK_LIGHT_STRENGTH", "MIN_LIGHT", "AO_STRENGTH", "EMISSION_STRENGTH",
                "FOLIAGE_GLOW", "BIOME_MOOD", "LIGHT_SHAFT_STRENGTH", "CLOUD_COVERAGE", "RAIN_WETNESS", "REFLECTION_STRENGTH",
                "CAUSTICS_STRENGTH", "WAVE_HEIGHT", "WAVE_SPEED", "UNDERWATER_SHAFTS", "UNDERWATER_MOTES",
                "UNDERWATER_VISIBILITY", "BIOME_WATER", "PLANT_SWAY", "FOG_DENSITY", "SUN_STRENGTH", "WATER_R", "LOOK",
                "WHITE_BALANCE", "TINT", "CONTRAST", "VIBRANCE", "SHADOW_HUE", "HIGHLIGHT_TINT", "LOW_LIGHT", "METERING",
                "ADAPT_SPEED", "EXPOSURE_BRIGHTEN", "EXPOSURE_DARKEN")) {
            assertTrue(kinds.isMood(option), option + " changes live");
        }
        for (String option : java.util.List.of("SHADOWS", "shadowMapResolution", "sunPathRotation", "RENDER_SCALE", "BLOOM")) {
            assertFalse(kinds.isMood(option), option + " reloads the pack");
        }
        assertEquals(java.util.List.of(), kinds.warnings());
    }

    @Test
    void noShaderReadsAMoodMacro() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        assertFalse(kinds.mood().isEmpty(), "the pack has mood options");
        try (PackFiles files = PackFiles.open(PACK)) {
            for (String path : files.listFiles()) {
                if (!(path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh"))) {
                    continue;
                }
                String[] lines = files.read(path).orElse("").split("\n");
                for (int i = 0; i < lines.length; i++) {
                    String line = lines[i].strip();
                    for (String mood : kinds.mood()) {
                        if (line.startsWith("#define " + mood + " ")) {
                            continue;
                        }
                        assertFalse(java.util.regex.Pattern.compile("\\b" + mood + "\\b").matcher(line).find(),
                            path + ":" + (i + 1) + " reads the mood option " + mood + " as a macro; use its ag* uniform");
                    }
                }
            }
        }
    }

    @Test
    void highIsTheDefault() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        java.util.Map<String, String> defaults = new java.util.HashMap<>();
        options().options().forEach(o -> defaults.put(o.name(), o.defaultValue()));
        assertEquals("HIGH", screens.profileOf(defaults));
    }

    static java.util.List<String> programsWantingMips(Map<String, String> options) throws Exception {
        PackCompiler.CompiledPack compiled = compile(options);
        return java.util.stream.Stream.concat(compiled.deferredPrograms().stream(), compiled.programs().stream())
            .filter(p -> PassDirectives.mipmapped(p.fragmentSource()).length > 0)
            .map(PackCompiler.CompiledProgram::name).sorted().toList();
    }

    @Test
    void mipmapsOnlyWhereALevelIsRead() throws Exception {
        assertEquals(java.util.List.of("composite1", "composite3"), programsWantingMips(Map.of()));
        assertEquals(java.util.List.of("composite3"), programsWantingMips(Map.of("BLOOM", "false")));
        assertEquals(java.util.List.of(), programsWantingMips(Map.of("BLOOM", "false", "AUTO_EXPOSURE", "false")));
    }

    @Test
    void colortex0IsSmallWithoutBloomAndExposure() throws Exception {
        assertEquals(BufferFormat.RGBA16_FLOAT, compile(Map.of()).formats().get(0));
        assertEquals(BufferFormat.RG11B10_FLOAT,
            compile(Map.of("BLOOM", "false", "AUTO_EXPOSURE", "false")).formats().get(0));
    }

    @Test
    void asksForTheRenderScaleItsOptionSays() throws Exception {
        assertEquals(1.0, compile(Map.of()).nativePasses().scale());
        assertEquals(0.5, compile(Map.of("RENDER_SCALE", "0.5")).nativePasses().scale());
    }

    @Test
    void presetsAskForTheirRenderScale() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        assertEquals(0.5, compile(screens.profile("POTATO")).nativePasses().scale());
        assertEquals(0.67, compile(screens.profile("LOW")).nativePasses().scale());
        assertEquals(0.75, compile(screens.profile("MEDIUM")).nativePasses().scale());
        assertEquals(1.0, compile(screens.profile("HIGH")).nativePasses().scale());
        assertEquals(1.0, compile(screens.profile("ULTRA")).nativePasses().scale());
    }

    @Test
    void asksForTheSharpnessItsOptionSays() throws Exception {
        assertEquals(0.25, compile(Map.of()).nativePasses().sharpness());
        assertEquals(0.75, compile(Map.of("TAAU_SHARPNESS", "0.75")).nativePasses().sharpness());
        assertTrue(compile(Map.of()).programs().get(0).fragmentSource().contains("#define AFTERGLOW_TAAU"));
    }

    static ImageDirectives.Image image(PackCompiler.CompiledPack compiled, String name) {
        return compiled.images().images().stream().filter(i -> i.name().equals(name)).findFirst()
            .orElseThrow(() -> new AssertionError("no image " + name));
    }

    static final java.util.List<String> LIGHT_IMAGES =
        java.util.List.of("blocks_img", "sections_img", "light_a_img", "light_b_img");

    static boolean declaresLightVolume(PackCompiler.CompiledPack compiled) {
        return compiled.images().images().stream().anyMatch(i -> LIGHT_IMAGES.contains(i.name()))
            || compiled.nativePasses().blockVolume().isPresent();
    }

    @Test
    void colouredLightRunsInEveryDimensionAndWithoutShadows() throws Exception {
        java.util.List<PackCompiler.CompiledPack> packs = java.util.List.of(compile(Map.of()),
            compile("minecraft:the_nether", Map.of()), compile("minecraft:the_end", Map.of()),
            compile(Map.of("SHADOWS", "false")), compile(PackScreens.parse(properties()).profile("POTATO")));
        for (PackCompiler.CompiledPack compiled : packs) {
            assertEquals(java.util.List.of("begin"), compiled.beginPrograms().stream()
                .map(PackCompiler.ComputeProgram::name).toList());
            assertEquals(java.util.Optional.of(new NativePasses.BlockVolumeRequest("blocks_img", "sections_img")),
                compiled.nativePasses().blockVolume());
            assertArrayEquals(new int[] {128, 96, 128}, image(compiled, "blocks_img").size(1920, 1080));
            assertEquals(ImageFormat.R16UI, image(compiled, "blocks_img").format());
            assertArrayEquals(new int[] {8, 6, 8}, image(compiled, "sections_img").size(1920, 1080));
            assertEquals(ImageFormat.R32UI, image(compiled, "sections_img").format());
            for (String light : java.util.List.of("light_a_img", "light_b_img")) {
                assertArrayEquals(new int[] {128, 96, 128}, image(compiled, light).size(1920, 1080));
                assertEquals(ImageFormat.RGBA16F, image(compiled, light).format());
                assertFalse(image(compiled, light).clear(), "light is carried from frame to frame");
            }
        }
    }

    @Test
    void withoutImagesBlockLightIsAsToday() throws Exception {
        Map<String, String> macros = macros();
        IrisFeatures.macros(true).keySet().forEach(macros::remove);
        macros.putAll(IrisFeatures.macros(false));
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext("minecraft:overworld", Map.of(), macros));
            assertEquals(java.util.List.of(), loaded.warnings());
            PackCompiler.CompiledPack plain = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(plain.gbufferError(), plain.gbufferError());
            assertTrue(plain.beginPrograms().isEmpty());
            assertFalse(declaresLightVolume(plain));
        }
    }

    @Test
    void theColouredLightOptionTurnsItAllOff() throws Exception {
        PackCompiler.CompiledPack off = compile(Map.of("COLORED_LIGHT", "0"));
        assertTrue(off.beginPrograms().isEmpty());
        assertFalse(declaresLightVolume(off));
    }

    @Test
    void everyLightRangeCompiles() throws Exception {
        Map<String, int[]> sizes = Map.of("64", new int[] {64, 64, 64}, "96", new int[] {96, 64, 96},
            "128", new int[] {128, 96, 128}, "192", new int[] {192, 96, 192});
        for (Map.Entry<String, int[]> range : sizes.entrySet()) {
            PackCompiler.CompiledPack compiled = compile(Map.of("LIGHT_RANGE", range.getKey()));
            assertArrayEquals(range.getValue(), image(compiled, "blocks_img").size(1920, 1080), range.getKey());
            assertTrue(compiled.nativePasses().blockVolume().isPresent(), "the mod accepts range " + range.getKey());
        }
    }

    @Test
    void theShadeHookIsTodaysLightWithoutColouredLight() throws Exception {
        for (String dimension : java.util.List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")) {
            PackCompiler.CompiledPack on = compile(dimension, Map.of());
            String deferred1 = on.deferredPrograms().stream().filter(p -> p.name().equals("deferred1")).findFirst()
                .orElseThrow().fragmentSource();
            assertTrue(deferred1.contains("blocks_sampler"), "deferred1 reads the coloured light in " + dimension);
            for (String forward : java.util.List.of("gbuffers_textured", "gbuffers_water", "gbuffers_entities_translucent")) {
                assertTrue(on.gbufferPrograms().stream().filter(p -> p.programName().equals(forward))
                    .anyMatch(p -> p.fragmentSource().contains("blocks_sampler")), forward + " in " + dimension);
            }
        }
        PackCompiler.CompiledPack off = compile(Map.of("COLORED_LIGHT", "0"));
        for (PackCompiler.CompiledProgram p : off.deferredPrograms()) {
            assertFalse(p.fragmentSource().contains("blocks_sampler"), p.name());
        }
        for (PackCompiler.GbufferProgram p : off.gbufferPrograms()) {
            assertFalse(p.fragmentSource().contains("blocks_sampler"), p.programName());
        }
    }

    @Test
    void blockShadowsCompileAtEveryCount() throws Exception {
        for (String count : java.util.List.of("0", "2", "4", "8")) {
            PackCompiler.CompiledPack compiled = compile(Map.of("BLOCK_SHADOWS", count));
            java.util.List<String> begin = compiled.beginPrograms().stream().map(PackCompiler.ComputeProgram::name).toList();
            String deferred1 = compiled.deferredPrograms().stream().filter(p -> p.name().equals("deferred1")).findFirst()
                .orElseThrow().fragmentSource();
            if (count.equals("0")) {
                assertEquals(java.util.List.of("begin"), begin);
                assertFalse(deferred1.contains("traceBlockLight"), "no tracing without block shadows");
            } else {
                assertEquals(java.util.List.of("begin", "begin1"), begin, "the light list for " + count);
                assertArrayEquals(new int[] {16, 12, 16}, image(compiled, "light_list_img").size(1920, 1080));
                assertEquals(ImageFormat.RGBA32UI, image(compiled, "light_list_img").format());
                assertTrue(deferred1.contains("traceBlockLight"), "deferred1 traces " + count + " lights");
            }
        }
        compile("minecraft:the_nether", Map.of("BLOCK_SHADOWS", "4"));
        compile(Map.of("BLOCK_SHADOWS", "4", "LIGHT_RANGE", "64"));
    }

    @Test
    void blockShadowsNeedColouredLight() throws Exception {
        PackCompiler.CompiledPack off = compile(Map.of("BLOCK_SHADOWS", "4", "COLORED_LIGHT", "0"));
        assertTrue(off.beginPrograms().isEmpty());
        assertTrue(off.images().images().stream().noneMatch(i -> i.name().equals("light_list_img")));
    }

    static int id(BlockProperties table, String block, Map<String, String> state) {
        return table.idFor("minecraft", block, state) - 10000;
    }

    @Test
    void torchesAndSoulTorchesHaveDifferentIds() throws Exception {
        BlockProperties table = BlockProperties.parse(java.nio.file.Files.readString(PACK.resolve("shaders/block.properties")));
        int torch = id(table, "torch", Map.of());
        int soul = id(table, "soul_torch", Map.of());
        int redstone = id(table, "redstone_torch", Map.of("lit", "true"));
        java.util.Set<Integer> lights = new java.util.HashSet<>(java.util.List.of(torch, soul, redstone));
        assertEquals(3, lights.size(), "torch, soul torch and redstone torch each have their colour");
        for (int light : lights) {
            assertTrue(light >= 20 && light <= 39, "light id " + light);
        }
        assertEquals(torch, id(table, "wall_torch", Map.of()));
        assertEquals(soul, id(table, "soul_lantern", Map.of()));
        for (String still : java.util.List.of("lava", "glowstone", "sea_lantern", "ochre_froglight", "end_rod")) {
            int light = id(table, still, Map.of());
            assertTrue(light >= 20 && light <= 39, still + " is still a light: " + light);
        }
        int amethyst = id(table, "amethyst_cluster", Map.of());
        assertTrue(amethyst >= 40 && amethyst <= 49, "amethyst is a faint light: " + amethyst);
        int red = id(table, "red_stained_glass", Map.of());
        int blue = id(table, "blue_stained_glass", Map.of());
        assertNotEquals(red, blue);
        assertEquals(red, id(table, "red_stained_glass_pane", Map.of()));
        assertTrue(red >= 50 && red <= 69 && blue >= 50 && blue <= 69, "glass ids " + red + " " + blue);
        assertEquals(7, id(table, "ice", Map.of()));
    }

    @Test
    void nameCannotBeAFileName() {
        assertTrue(BuiltinPack.isBuiltin("afterglow:default"));
        assertFalse(BuiltinPack.isBuiltin("afterglow-default"));
        assertFalse(BuiltinPack.isBuiltin(""));
    }
}
