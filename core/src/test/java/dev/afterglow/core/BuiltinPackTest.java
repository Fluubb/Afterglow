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
            "DEEP_FROZEN_OCEAN", "LUSH_CAVES", "JUNGLE", "BAMBOO_JUNGLE", "SPARSE_JUNGLE", "DARK_FOREST", "PALE_GARDEN"};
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
    void theCloudsHaveAPageOfTheirOwn() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        java.util.List<PackScreens.Item> page = screens.page("CLOUD_SETTINGS").items();
        for (String option : java.util.List.of("CLOUDS", "CLOUD_COVERAGE", "CLOUD_ALTITUDE", "CLOUD_SPEED", "WIND_DIRECTION",
            "CLOUD_QUALITY", "CLOUD_THICKNESS")) {
            assertTrue(page.contains(new PackScreens.Item(PackScreens.Kind.OPTION, option)), option + " is on the Clouds page");
        }
        assertTrue(page.contains(new PackScreens.Item(PackScreens.Kind.LINK, "CLOUD_COLOR")), "the colour page is reached from it");
        assertTrue(page.contains(new PackScreens.Item(PackScreens.Kind.LINK, "CUMULUS_SETTINGS")), "the Cumulus page is reached from it");
        java.util.List<PackScreens.Item> cumulus = screens.page("CUMULUS_SETTINGS").items();
        for (String option : java.util.List.of("CUMULUS_SIZE", "TOWER_AMOUNT", "TOWER_HEIGHT", "CLOUD_TURBULENCE", "CLOUD_WRAP",
            "CUMULUS_DISTANCE")) {
            assertTrue(cumulus.contains(new PackScreens.Item(PackScreens.Kind.OPTION, option)), option + " is on the Cumulus page");
        }
        java.util.List<PackScreens.Item> atmosphere = screens.page("ATMOSPHERE").items();
        assertTrue(atmosphere.contains(new PackScreens.Item(PackScreens.Kind.LINK, "CLOUD_SETTINGS")), "reached from Atmosphere");
        assertFalse(atmosphere.contains(new PackScreens.Item(PackScreens.Kind.OPTION, "CLOUDS")), "no longer on Atmosphere itself");
    }

    @Test
    void shipsItsCloudNoise() throws Exception {
        PackCompiler.CompiledPack compiled = compile(Map.of());
        assertNotNull(compiled.textures().noise(), "texture.noise");
        assertEquals("shaders/textures/cloud_noise.png", compiled.textures().noise().path());
        var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(compiled.textures().noise().png()));
        assertEquals(256, image.getWidth());
        assertEquals(256, image.getHeight());
        assertTrue(image.getColorModel().hasAlpha(), "four channels");
    }

    static String deferred1Source(Map<String, String> options) throws Exception {
        return compile(options).deferredPrograms().stream().filter(p -> p.name().equals("deferred1")).findFirst()
            .orElseThrow().fragmentSource();
    }

    @Test
    void theCloudsSitOnACurvedShellAndKeepTheirCallers() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of());
        String deferred1 = pack.deferredPrograms().stream().filter(p -> p.name().equals("deferred1")).findFirst()
            .orElseThrow().fragmentSource();
        assertTrue(deferred1.contains("shellHits("), "clouds are found on the shell, not a plane");
        assertTrue(deferred1.contains("isnan(cloudHeight)"), "a missing cloud height falls back");
        assertTrue(deferred1.contains("noisetex"), "the noise comes from the texture");
        assertFalse(deferred1.contains("cloudHash("), "no hashed noise any more");
        String water = pack.gbufferPrograms().stream().filter(p -> p.programName().equals("gbuffers_water")).findFirst()
            .orElseThrow().fragmentSource();
        assertTrue(water.contains("cloudsInReflection("), "water still reflects the clouds");
    }

    @Test
    void cloudsAreDrawnOverTerrainAsWellAsSky() throws Exception {
        String withClouds = deferred1Source(Map.of());
        assertTrue(withClouds.contains("cloudsTo(normalize(viewPos), length(viewPos))"), "land farther than the clouds is covered");
        assertTrue(withClouds.contains("cloudsTo(dir)"), "and the sky");
        assertFalse(deferred1Source(Map.of("CLOUDS", "1")).contains("cloudsTo("), "the game's clouds need none");
    }

    @Test
    void cloudsCoverWaterAndGlassFartherThanThem() throws Exception {
        assertTrue(compositeSource(Map.of()).contains("cloudsTo(normalize(translucentPos), length(translucentPos))"),
            "seen from above, the cloud sheet covers the water and glass under it");
        assertFalse(compositeSource(Map.of("CLOUDS", "1")).contains("cloudsTo("), "not with the game's clouds");
    }

    @Test
    void farCloudsAreShadedWithoutTheirFineDetail() throws Exception {
        String deferred1 = deferred1Source(Map.of("CLOUDS", "2"));
        assertTrue(deferred1.contains("softCover(at + toLight, footprint)"), "the light read fades detail as the cover does");
        assertFalse(deferred1.contains("softCover(at + toLight, 0.0)"), "no full detail at every distance");
    }

    @Test
    void theCloudsMoveWithTheSmoothWorldClock() throws Exception {
        String deferred1 = deferred1Source(Map.of());
        assertTrue(deferred1.contains("afterglowWorldSeconds"), "smooth seconds, not whole ticks");
        assertFalse(deferred1.contains("float(worldTime) / 20.0"), "no 20 Hz steps");
    }

    @Test
    void cumulusTopsKeepTheSunLongestAndThunderFlashes() throws Exception {
        String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
        assertTrue(cumulus.contains("cloudSunLightAt("), "light by height in the cloud");
        assertTrue(cumulus.contains("cloudLightning("), "lightning inside the clouds");
        assertTrue(cumulus.contains("thunderStrength"));
        assertFalse(deferred1Source(Map.of()).contains("vec3 cloudLightning("), "Blocky has none");
    }

    @Test
    void cumulusBakesItsNoiseOnceWhereImagesAllowIt() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        assertTrue(pack.computePrograms().stream().anyMatch(p -> p.name().equals("shadowcomp1")), "the bake");
        assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_noise_img") && !i.clear()),
            "kept, not cleared");
        assertTrue(deferred1Source(Map.of("CLOUDS", "4")).contains("cloud_noise_sampler"));
        assertEquals(java.util.List.of("shadowcomp"),
            compile(Map.of()).computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList(),
            "Blocky bakes nothing");
    }

    @Test
    void cumulusPartsRoundTheGroundWhereTheShadowMapReaches() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        assertEquals(java.util.List.of("shadowcomp", "shadowcomp1", "shadowcomp2"),
            pack.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
        assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_ground_img") && i.clear()),
            "found again every frame");
        assertTrue(deferred1Source(Map.of("CLOUDS", "4")).contains("cloudWrap("));
        assertFalse(deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("cloudWrap("), "no map, no wrap");
    }

    @Test
    void cumulusWrapReadsOnlyColumnsTheGroundMapHolds() throws Exception {
        // The map repeats every 256 blocks: a read further than 128 - r out, plus its taps r round it, would find a
        // column on the far side of the camera and cut a gap where no ground is.
        assertTrue(deferred1Source(Map.of("CLOUDS", "4")).contains("CLOUD_GROUND_HALF - r - 2.0"), "reach shrinks with the taps");
    }

    @Test
    void onlyCumulusSeesTheSunHigherUpItsClouds() throws Exception {
        // Blocky's sunset light was approved as it was: the sun by height is Cumulus's alone.
        String blocky = deferred1Source(Map.of());
        assertTrue(blocky.contains("vec3 sun = cloudSunLight() * (1.0 - 0.7 * rainStrength);"), "Blocky keeps the sun at its base");
        assertFalse(blocky.contains("vec3 sun = cloudSunLightAt("), "and not by height");
        assertTrue(deferred1Source(Map.of("CLOUDS", "4")).contains("vec3 sun = cloudSunLightAt("), "Cumulus sees it by height");
    }

    @Test
    void cumulusIsAStyleOfItsOwn() throws Exception {
        String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
        assertTrue(cumulus.contains("cumulusDensity("), "Cumulus shapes");
        assertTrue(cumulus.contains("marchClouds("), "marched like Blocky");
        assertTrue(cumulus.contains("CUMULUS_FAR"), "drawn as far as Cumulus Distance");
        assertTrue(deferred1Source(Map.of()).contains("blockyDensity("), "Blocky is still the default");
    }

    @Test
    void theCumulusControlsChangeLiveButItsDistanceReloads() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        for (String option : java.util.List.of("CUMULUS_SIZE", "TOWER_AMOUNT", "TOWER_HEIGHT", "CLOUD_TURBULENCE", "CLOUD_WRAP")) {
            assertTrue(kinds.isMood(option), option + " changes live");
        }
        assertFalse(kinds.isMood("CUMULUS_DISTANCE"), "the distance reloads the pack");
    }

    @Test
    void cumulusWorksWithoutTheShadowPass() throws Exception {
        String noShadows = deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false"));
        assertTrue(noShadows.contains("cumulusNoise2D("), "2D noise without the baked volume");
        assertFalse(noShadows.contains("cloud_noise_sampler"), "no image without the shadow pass");
    }

    @Test
    void waterReadsCumulusOnce() throws Exception {
        String water = compile(Map.of("CLOUDS", "4")).gbufferPrograms().stream()
            .filter(p -> p.programName().equals("gbuffers_water")).findFirst().orElseThrow().fragmentSource();
        assertTrue(water.contains("cumulusDensity("));
        assertFalse(water.contains("marchClouds("), "no march per water pixel");
    }

    @Test
    void everyCloudQualityCompilesForCumulus() throws Exception {
        for (String q : java.util.List.of("1", "2", "3", "4")) {
            compile(Map.of("CLOUDS", "4", "CLOUD_QUALITY", q));
        }
    }

    @Test
    void cumulusDetailGivesWayToWideSteps() throws Exception {
        // Reads spaced wider than a feature average it instead of hitting or missing it (no banding when turning).
        String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
        assertTrue(cumulus.contains("float cumulusDensity(vec3 worldPos, float detail, float stepSize)"), "takes the spacing");
        assertTrue(cumulus.contains("cumulusDensity(p, detail, stepSize)"), "the march passes it through CLOUD_DENSITY");
    }

    @Test
    void blockyCloudsAreTheDefaultAndAreMarched() throws Exception {
        String deferred1 = deferred1Source(Map.of());
        assertTrue(deferred1.contains("blockyDensity("), "Blocky by default");
        assertTrue(deferred1.contains("marchClouds("), "marched as a volume");
        assertFalse(deferred1Source(Map.of("CLOUDS", "2")).contains("marchClouds("), "Soft is read once, not marched");
    }

    @Test
    void theProfilesChooseTheirClouds() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        assertEquals("1", screens.profile("POTATO").get("CLOUDS"));
        assertEquals("2", screens.profile("LOW").get("CLOUDS"));
        assertEquals("3", screens.profile("MEDIUM").get("CLOUDS"));
        assertEquals("1", screens.profile("MEDIUM").get("CLOUD_QUALITY"));
        assertEquals("3", screens.profile("HIGH").get("CLOUDS"));
        assertEquals("2", screens.profile("HIGH").get("CLOUD_QUALITY"));
        assertEquals("3", screens.profile("ULTRA").get("CLOUDS"));
        assertEquals("3", screens.profile("ULTRA").get("CLOUD_QUALITY"));
    }

    @Test
    void theMarchHasACappedNumberOfSteps() throws Exception {
        // A ray that grazes the layer crosses thousands of blocks of it: the step count is capped, not set by the length.
        assertTrue(deferred1Source(Map.of("CLOUD_QUALITY", "4")).contains("min(2.0 * float(CLOUD_STEPS)"),
            "capped at twice the level's steps");
    }

    @Test
    void bothStylesShareTheCloudLight() throws Exception {
        for (String style : java.util.List.of("2", "3")) {
            String deferred1 = deferred1Source(Map.of("CLOUDS", style));
            assertTrue(deferred1.contains("cloudSunLight("), "sun light shared, style " + style);
            assertTrue(deferred1.contains("cloudAfterglow("), "afterglow shared, style " + style);
        }
        assertTrue(deferred1Source(Map.of()).contains("scatterPhase("), "Blocky scatters light by angle");
    }

    @Test
    void reflectionsShowCloudsWithoutMarchingThem() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of());
        String water = pack.gbufferPrograms().stream().filter(p -> p.programName().equals("gbuffers_water")).findFirst()
            .orElseThrow().fragmentSource();
        assertTrue(water.contains("cloudsInReflection("), "water reflects the clouds");
        assertFalse(water.contains("marchClouds("), "but does not march them per water pixel");
    }

    @Test
    void fromInsideTheLayerRaysLeaveThroughTheTopWhenTheyMissTheBottom() throws Exception {
        assertTrue(deferred1Source(Map.of()).contains("b.x >= 0.0 ? b.x : t.x"), "no clear band just below level");
    }

    @Test
    void theMarchStepsFinelyNearTheEye() throws Exception {
        // Steps grow with distance, so the cloud round the eye keeps its shape when flying inside the layer.
        assertTrue(deferred1Source(Map.of()).contains("marchDistance("), "steps spaced by distance");
    }

    @Test
    void theWearMovesWithTheClouds() throws Exception {
        assertTrue(deferred1Source(Map.of()).contains("(worldPos.xz + cloudWind()) / 96.0"), "wear drifts with its cells");
    }

    @Test
    void reflectedCloudsAreLitLikeTheirBasesAndGreyInRain() throws Exception {
        String water = compile(Map.of()).gbufferPrograms().stream().filter(p -> p.programName().equals("gbuffers_water"))
            .findFirst().orElseThrow().fragmentSource();
        assertTrue(water.contains("cloudBaseLight("), "the light of the bases the player sees, rain included");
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
        "FOG_COLOR", "SKY_COLOR", "WATER", "UNDERWATER", "WATER_COLOR", "CAMERA", "COLOR", "EXPOSURE", "TONE", "SPLIT_TONE", "WORLD",
        "CLOUD_SETTINGS", "CLOUD_COLOR");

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
                "ADAPT_SPEED", "EXPOSURE_BRIGHTEN", "EXPOSURE_DARKEN", "CLOUD_ALTITUDE", "CLOUD_SPEED",
                "WIND_DIRECTION", "CLOUD_R", "CLOUD_THICKNESS", "CUMULUS_SIZE", "TOWER_AMOUNT", "TOWER_HEIGHT",
                "CLOUD_TURBULENCE", "CLOUD_WRAP", "FOAM_STYLE", "WATER_CRESTS")) {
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

    @Test
    void nameCannotBeAFileName() {
        assertTrue(BuiltinPack.isBuiltin("afterglow:default"));
        assertFalse(BuiltinPack.isBuiltin("afterglow-default"));
        assertFalse(BuiltinPack.isBuiltin(""));
    }
}
