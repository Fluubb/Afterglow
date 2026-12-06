package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The pack built into Afterglow: it must load and compile as the mod would on Vulkan. */
class BuiltinPackTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.builtin"));

    static Map<String, String> macros() {
        return TestPacks.builtinMacros();
    }

    static PackCompiler.CompiledPack compile(Map<String, String> options) throws Exception {
        return compile("minecraft:overworld", options);
    }

    static PackCompiler.CompiledPack compile(String dimension, Map<String, String> options) throws Exception {
        return TestPacks.compile(PACK, dimension, options);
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

    static String compositePassSource(String name, Map<String, String> options) throws Exception {
        return compile(options).programs().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow()
            .fragmentSource();
    }

    static String compositeSource(Map<String, String> options) throws Exception {
        return compositePassSource("composite", options);
    }

    @Test
    void theFinishIsSharedWithTheTests() throws Exception {
        // final's colour work lives in lib/finish.glsl, so CloudMarchDeviceTest's pack-look pictures run the same code.
        String fin = compositePassSource("final", Map.of());
        assertTrue(fin.contains("vec3 finishColor(vec3 color, float exposure, float adapted, vec2 texcoord)"));
        assertTrue(functionBody(fin, "void main(").contains("finishColor("), "final calls it");
        for (String f : java.util.List.of("vec3 soft(", "vec3 agx(", "vec3 neutral(", "vec3 splitTone(")) {
            assertEquals(1, fin.split(java.util.regex.Pattern.quote(f), -1).length - 1, f + " defined once");
        }
    }

    @Test
    void screenAndWorldReflectionsCompileTogether() throws Exception {
        assertTrue(compositePassSource("composite1", Map.of()).contains("worldReflection("), "Screen + World traces the copy");
        assertTrue(compositePassSource("composite1", Map.of("REFLECTIONS", "2")).contains("worldReflection("), "World traces the copy");
        assertFalse(compositePassSource("composite1", Map.of("REFLECTIONS", "1")).contains("worldReflection("), "Screen does not");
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
        String composite = compositePassSource("composite1", Map.of());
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
            "CUMULUS_DISTANCE", "CLOUD_RESOLUTION", "MOUNTAIN_CLOUDS", "NEAR_CLOUDS", "FAR_CLOUDS", "CLOUD_DAY_CYCLE",
            "CLEAR_SUN", "NEAR_DISTANCE", "GIANT_SIZE", "WISPS")) {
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

    /** A profile's settings from shaders.properties: NAME=value, NAME (true) and !NAME (false). */
    static Map<String, String> profileOptions(String profile) throws Exception {
        String key = "profile." + profile + "=";
        String line = java.nio.file.Files.readAllLines(PACK.resolve("shaders/shaders.properties")).stream()
            .filter(l -> l.startsWith(key)).findFirst().orElseThrow();
        Map<String, String> options = new java.util.HashMap<>();
        for (String word : line.substring(key.length()).trim().split("\\s+")) {
            int eq = word.indexOf('=');
            if (eq > 0) {
                options.put(word.substring(0, eq), word.substring(eq + 1));
            } else if (word.startsWith("!")) {
                options.put(word.substring(1), "false");
            } else {
                options.put(word, "true");
            }
        }
        return options;
    }

    static String deferred2Source(Map<String, String> options) throws Exception {
        return compile(options).deferredPrograms().stream().filter(p -> p.name().equals("deferred2")).findFirst()
            .orElseThrow().fragmentSource();
    }

    @Test
    void theCloudsSitOnACurvedShellAndKeepTheirCallers() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of());
        String deferred2 = pack.deferredPrograms().stream().filter(p -> p.name().equals("deferred2")).findFirst()
            .orElseThrow().fragmentSource();
        assertTrue(deferred2.contains("shellHits("), "clouds are found on the shell, not a plane");
        assertTrue(deferred2.contains("isnan(cloudHeight)"), "a missing cloud height falls back");
        assertTrue(deferred2.contains("noisetex"), "the noise comes from the texture");
        assertFalse(deferred2.contains("cloudHash("), "no hashed noise any more");
        String water = pack.gbufferPrograms().stream().filter(p -> p.programName().equals("gbuffers_water")).findFirst()
            .orElseThrow().fragmentSource();
        assertTrue(water.contains("cloudsInReflection("), "water still reflects the clouds");
    }

    @Test
    void cloudsAreDrawnOverTerrainAsWellAsSky() throws Exception {
        String withClouds = deferred2Source(Map.of());
        assertTrue(withClouds.contains("cloudsTo(viewDir, sceneDist)"), "land farther than the clouds is covered");
        assertTrue(withClouds.contains("cloudsTo(normalize(farView))"), "and the sky");
        assertTrue(compile(Map.of("CLOUDS", "1")).deferredPrograms().stream().noneMatch(p -> p.name().equals("deferred2")),
            "the game's clouds need none");
    }

    @Test
    void farLandFadesIntoTheSkyAndTheCloudsBehindIt() throws Exception {
        String blocky = deferred2Source(Map.of());
        assertTrue(blocky.contains("cloudsBehindLand(color, viewDir, worldDir * sceneDist, sceneDist)"),
            "land below the clouds takes the clouds behind it");
        assertTrue(blocky.contains("vec4 behind = cloudsTo(viewDir, 1e9)"), "marched past the land");
        assertTrue(deferred2Source(Map.of("CLOUDS", "2")).contains("cloudsBehindLand("), "Soft too");
        assertTrue(deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("cloudsBehindLand("),
            "Cumulus marched per pixel too");
        String fromHistory = deferred2Source(Map.of("CLOUDS", "4"));
        assertTrue(fromHistory.contains("vec4 behind = cloudsUpsampledBehind(texcoord, d)"),
            "Cumulus from the history: where its march went on past the land");
        assertFalse(fromHistory.contains("vec4 behind = cloudsTo("), "not marched again per pixel");
        String deferred1 = compile(Map.of()).deferredPrograms().stream().filter(p -> p.name().equals("deferred1"))
            .findFirst().orElseThrow().fragmentSource();
        assertTrue(deferred1.contains("mix(color, worldEdgeColor(viewPos / d, worldRay / d, open), worldEdgeFade(worldRay))"),
            "the edge of the world fades into the sky as drawn, not the haze's colour");
    }

    @Test
    void cloudsCoverWaterAndGlassFartherThanThem() throws Exception {
        assertTrue(compositePassSource("composite2", Map.of()).contains("cloudsTo(normalize(translucentPos), length(translucentPos))"),
            "seen from above, the cloud sheet covers the water and glass under it");
        assertTrue(compile(Map.of("CLOUDS", "1")).programs().stream().noneMatch(p -> p.name().equals("composite2")),
            "not with the game's clouds");
    }

    @Test
    void farCloudsAreShadedWithoutTheirFineDetail() throws Exception {
        String deferred2 = deferred2Source(Map.of("CLOUDS", "2"));
        assertTrue(deferred2.contains("softCover(at + toLight, footprint)"), "the light read fades detail as the cover does");
        assertFalse(deferred2.contains("softCover(at + toLight, 0.0)"), "no full detail at every distance");
    }

    @Test
    void theCloudsMoveWithTheSmoothWorldClock() throws Exception {
        String deferred2 = deferred2Source(Map.of());
        assertTrue(deferred2.contains("afterglowWorldSeconds"), "smooth seconds, not whole ticks");
        assertFalse(deferred2.contains("float(worldTime) / 20.0"), "no 20 Hz steps");
    }

    /**
     * The pack's GLSL march of Cumulus at low resolution: deferred1_a, which the native cloudmarch pass replaced, put
     * back from its fixture copy (src/passfixtures/cloudmarch). It reads the pack's lib/ as it always did, so these
     * checks still test the pack's cloud code, which the pass is proven against.
     */
    static String cumulusMarchSource(Map<String, String> options) throws Exception {
        Map<String, String> withCumulus = new java.util.HashMap<>(options);
        withCumulus.put("CLOUDS", "4");
        return TestPacks.compileBuiltinWith(TestPacks.cloudFixtureFiles(), p -> p, "minecraft:overworld", withCumulus)
            .passComputePrograms().get("deferred1").get(0).source();
    }

    @Test
    void theCumulusBaseRisesThroughTheDay() throws Exception {
        String cumulus = cumulusMarchSource(Map.of());
        assertTrue(functionBody(cumulus, "float cloudAltitude(").contains("agCloudBase"), "Cumulus reads the day's base");
        assertFalse(functionBody(deferred2Source(Map.of("CLOUDS", "3")), "float cloudAltitude(").contains("agCloudBase"),
            "Blocky keeps the game's layer");
        assertEquals(1, cumulus.split("CLOUD_BASE_RISE", -1).length - 1, "a mood option, never a macro in the code");
    }

    @Test
    void cumulusShadesTheGroundInTheSun() throws Exception {
        for (String dimension : java.util.List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")) {
            compile(dimension, Map.of("CLOUDS", "4"));                                   // compiles everywhere
        }
        compile(Map.of("CLOUDS", "4", "SHADOWS", "false"));                             // no clusters: the slow field
        assertTrue(deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("cloudShadowAt("),
            "without the shadow map too");
        String deferred = deferred1Source(Map.of("CLOUDS", "4"));
        String shade = functionBody(deferred, "float cloudShadowAt(");
        assertTrue(shade.contains("agCloudMix2.w"), "Cloud Shadows scales it");
        assertTrue(shade.contains("rainStrength"), "none under rain");
        assertTrue(functionBody(deferred, "vec3 shadowAt(").contains("cloudShadowAt("), "the sunlight carries it");
        assertEquals(1, deferred.split("CLOUD_SHADOWS", -1).length - 1, "a mood option, never a macro in the code");
        String water = compile(Map.of("CLOUDS", "4")).gbufferPrograms().stream()
            .filter(p -> p.programName().equals("gbuffers_water")).findFirst().orElseThrow().fragmentSource();
        assertTrue(functionBody(water, "vec3 shadowAt(").contains("cloudShadowAt("), "water shares it");
        assertTrue(functionBody(water, "float cloudShadowBillows(").contains("cloudShadowBillowsAt(")
            && functionBody(water, "float cloudShadowBillowsAt(").contains("cloud_noise_sampler"),
            "water reads the noise volume the clouds are drawn with, as the land beside it does");
        assertTrue(functionBody(deferred, "float cloudShadowBillows(").contains("cumulusBase("),
            "deferred reads it through cumulusBase");
        // Cloud Shadows 0 (and a low sun, rain, night) give exactly 1, before anything is divided by toSun.y.
        int off = shade.indexOf("if (fade <= 0.0) {\n        return 1.0;\n    }");
        assertTrue(off > 0 && off < shade.indexOf("/ toSun.y"), "faded out: exactly 1, before the division");
        assertFalse(deferred1Source(Map.of("CLOUDS", "3")).contains("cloudShadowAt("), "Cumulus only");
        assertFalse(compile("minecraft:the_nether", Map.of("CLOUDS", "4")).deferredPrograms().stream()
            .anyMatch(p -> p.fragmentSource().contains("cloudShadowAt(")), "the Overworld only");
    }

    /** The built-in pack as OpenGL gets it: no pack images or storage buffers. */
    static PackCompiler.CompiledPack compileWithoutImages(Map<String, String> options) throws Exception {
        Map<String, String> macros = macros();
        IrisFeatures.macros(true).keySet().forEach(macros::remove);
        macros.putAll(IrisFeatures.macros(false));
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext("minecraft:overworld", options, macros));
            assertEquals(java.util.List.of(), loaded.warnings());
            PackCompiler.CompiledPack plain = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(plain.gbufferError(), plain.gbufferError());
            return plain;
        }
    }

    @Test
    void cloudShadowsFitOpenGlsTextureUnits() throws Exception {
        // The game's OpenGL renderer has 12 texture units (PassRunner): the shade's noise reads must not push a
        // program past them, or the pack would not run there at all.
        for (Map<String, String> options : java.util.List.of(Map.of("CLOUDS", "4"),
                Map.of("CLOUDS", "4", "SHADOWS", "false"))) {
            PackCompiler.CompiledPack pack = compileWithoutImages(options);
            assertEquals(java.util.Optional.empty(), SamplerBudget.firstOver(pack, 12), options.toString());
        }
    }

    @Test
    void cumulusTopsKeepTheSunLongestAndThunderFlashes() throws Exception {
        String cumulus = cumulusMarchSource(Map.of());
        assertTrue(cumulus.contains("cloudSunLightAt("), "light by height in the cloud");
        assertTrue(cumulus.contains("cloudLightning("), "lightning inside the clouds");
        assertTrue(cumulus.contains("thunderStrength"));
        assertFalse(deferred2Source(Map.of()).contains("vec3 cloudLightning("), "Blocky has none");
    }

    @Test
    void cloudMixOptionsAreMoodUniforms() throws Exception {
        // Near Clouds, Far Clouds, Cloud Day Cycle and Clear Sun move live: they reach the shaders as a uniform.
        String cumulus = cumulusMarchSource(Map.of());
        assertTrue(cumulus.contains("agCloudMix"), "the four options as one uniform");
        assertTrue(cumulus.contains("agCloudMix2"), "how far near reaches and how big the far clouds grow");
        for (String macro : java.util.List.of("NEAR_CLOUDS", "FAR_CLOUDS", "CLOUD_DAY_CYCLE", "CLEAR_SUN", "NEAR_DISTANCE",
            "GIANT_SIZE", "CLOUD_SHADOWS", "ANVILS")) {
            // As a whole word: CUMULUS_ANVILS (whether the march has giants to cap) is another name.
            assertEquals(1, cumulus.split("(?<![A-Za-z0-9_])" + macro + "(?![A-Za-z0-9_])", -1).length - 1,
                macro + " is only defined, never used in the code");
        }
    }

    @Test
    void theTallestGiantsStopAtTheTropopause() throws Exception {
        for (String quality : java.util.List.of("3", "4")) {
            String cumulus = cumulusMarchSource(Map.of("CLOUD_QUALITY", quality));
            assertTrue(functionBody(cumulus, "float cumulusTropopause(").contains("cumulusLayerTop()"),
                "a share of the giants' layer");
            assertTrue(functionBody(cumulus, "float cumulusCappedTop(").contains(
                "return mix(top, min(top, 1.06 * cumulusTropopause()), giant * step(0.0001, agCloudMix2.z));"),
                "Anvils (agCloudMix2.z) caps a giant's top; at 0 the mix weight is exactly 0");
            String body = functionBody(cumulus, "float cumulusBody(");
            int cap = body.indexOf("top = cumulusCappedTop(top, giant);");
            assertTrue(cap > 0, "the body stops at the capped top");
            assertTrue(cap < body.indexOf("float h = "), "before the height in the cloud is read from it");
            assertTrue(functionBody(cumulus, "float cumulusHeightIn(").contains("cumulusCappedTop("),
                "the light by height in the cloud reads the same top the body is drawn to");
            assertEquals(1, cumulus.split("(?<![A-Za-z0-9_])ANVILS(?![A-Za-z0-9_])", -1).length - 1,
                "a mood option, never a macro in the code");
            // The anvil: nothing at Anvils 0 (before any read), laid over the body only where there is some, and the
            // march's leap through empty air stops at it.
            assertTrue(functionBody(cumulus, "float cumulusAnvilAmount(").contains(
                "vec3 field) {\n    if (agCloudMix2.z <= 0.0) {\n        return 0.0;\n    }"), "none at Anvils 0");
            assertTrue(functionBody(cumulus, "float cumulusCloud(").contains("if (anvil > 0.0) {"),
                "the body is left bit for bit where there is no anvil");
            assertTrue(functionBody(cumulus, "bool cumulusEmpty(").contains("cumulusAnvilAmount(worldPos, field) > 0.0"),
                "the march does not leap past an anvil");
        }
        for (String quality : java.util.List.of("1", "2")) {
            String low = cumulusMarchSource(Map.of("CLOUD_QUALITY", quality));
            assertFalse(low.contains("cumulusTropopause(") || low.contains("cumulusCappedTop(")
                    || low.contains("cumulusAnvil(") || low.contains("cumulusAnvilAmount("),
                "no giants at Cloud Quality " + quality);
            assertFalse(low.contains("CUMULUS_ANVILS"), "no giants at Cloud Quality " + quality);
        }
    }

    /**
     * Giant Form (report C3): a mood option read as agGiantForm, never a macro; each of its changes (the cover, the
     * giant's shapes' weights, its stem, its bumps, its size read as a disc, its top's noise) runs only where it is on, so at 0 the giants are drawn as before,
     * to the bit (checked once against the code before it on llvmpipe; a weight of 0 in a shared sum or a mix with the
     * old dome's terms changed the driver's fusing). The march's frame block carries it.
     */
    @Test
    void giantFormIsAStormTowerOnlyWhereItIsOn() throws Exception {
        for (String quality : java.util.List.of("3", "4")) {
            String cumulus = cumulusMarchSource(Map.of("CLOUD_QUALITY", quality));
            assertEquals(1, cumulus.split("(?<![A-Za-z0-9_])GIANT_FORM(?![A-Za-z0-9_])", -1).length - 1,
                "a mood option, never a macro in the code (its own #define only)");
            String cover = functionBody(cumulus, "float cumulusCover(");
            assertTrue(cover.contains("* agGiantForm;\n    if (form > 0.0) {\n")
                && cover.contains("float kept = (max(agAirMix.y, 1.0) - agAirMix.y) * 0.2 * form + GIANT_STEM_COVER * form;"
                + "\n        cover += kept;\n    }"), "the giant's cover only where Giant Form is on");
            String body = functionBody(cumulus, "float cumulusBody(");
            assertTrue(body.contains("if (agGiantForm > 0.0) {\n")
                && body.contains("float storm = 0.5 * mass + 0.29 * lobes + 0.16 * column + 0.05 * billows;\n"
                + "                shapes = mix(shapes, storm, agGiantForm);"), "the shapes weighted by size only where it is on");
            int stem = body.indexOf("if (form > 0.0) {\n");
            assertTrue(stem > body.indexOf("float threshold = 1.0 - cover + dome;") && body.contains(
                "float stem = form * h * (GIANT_STEM_RISE - 0.12 + h * (GIANT_STEM_TAPER * h - 0.5));\n"
                + "        threshold += stem;"), "the stem only where it is on, after the threshold, sharing nothing with the dome");
            assertTrue(body.contains("if (formShapes > 0.0) {\n        puff = "), "the bumps calmed only where it is on");
            // Which shapes draw a giant follows the giants' share of the cloud there, not its blended towers, only where
            // it is on: at 0 the shares are the towers and the giant's as before (report C3, "The dapples").
            assertTrue(body.contains("float skin = towers;\n    float giantShapes = giant;\n    float formShapes = form;\n"
                + "    if (agGiantForm > 0.0) {\n        float share = cumulusGiantShapes(worldPos, field, cluster) * agGiantForm;\n"
                + "        skin = max(towers, share);\n        giantShapes = max(giant, share);\n"
                + "        formShapes = max(form, share);\n    }"), "the giant's shapes by its size only where it is on");
            // That share is the giants' part of the four cells' cover, each up to its own top, from the read's weights
            // alone (read off the size, it jumped where the size falls back to the blended read: straight walls).
            String share = functionBody(cumulus, "float cumulusGiantShapes(");
            assertTrue(share.contains("giants += c * towers * smoothstep(1.5, 3.0, size);")
                && share.contains("(1.0 - smoothstep(0.8, 1.0, above / max(top, 1.0)))")
                && share.contains("return giants / max(cloud, 0.1);"), "the giants' share of the cover, up to each cell's top");
            // The head (stage 2): soft above the freezing height and fibrous where the anvil spreads, only where it is on.
            assertTrue(body.contains("    if (formShapes > 0.0) {\n"
                + "        head = formShapes * smoothstep(GIANT_HEAD_FROM, 0.95, (worldPos.y - cloudAltitude()) / cumulusTropopause());\n"
                + "        if (head > 0.0) {\n            spread = mix(spread, GIANT_HEAD_SPREAD * flank, head);"),
                "the head's soft edge only where Giant Form is on");
            assertTrue(body.contains("mix(1.0 + 0.6 * giant, 0.12, formShapes) * (1.0 - head);"), "the head's bumps fade");
            assertTrue(body.contains("    if (head > 0.0) {\n        merge = max(merge, formShapes * cumulusAnvilAmount(worldPos, field) * fibreFade);"),
                "the head is fibrous where its anvil spreads");
            assertTrue(body.contains("    if (formShapes > 0.0) {\n        wear *= mix(1.0, GIANT_WEAR / 0.35, formShapes * smoothstep(0.04, 0.1, h));"),
                "the flanks' wear calmed only where Giant Form is on, the base left ragged");
            assertTrue(body.contains("body = mix(body, shapes, giantShapes);") && body.contains("base = mix(billows, body, skin);")
                && body.contains("mix(mix(1.0, 0.3, h), 0.35, giantShapes)"), "the skin, the storm's shapes and the wear by it");
            // The giants' discs (the size, not blended into a neighbouring tower's), only where it is on; the anvils
            // read without them.
            String read = functionBody(cumulus, "vec4 clusterRead(");
            assertTrue(read.contains("if (discs && agGiantForm > 0.0 && now.r > 0.01 && now.b > 1.55 * now.r) {\n"
                + "        now.b = clusterGiantDiscs(uv, now);\n    } else {\n        now.b = now.r > 0.01 ? now.b / now.r : 1.0;"),
                "the discs only where Giant Form is on, and the size as before otherwise");
            assertTrue(functionBody(cumulus, "vec4 clusterAt(").contains("clusterRead(xz, field, true)"), "drawn with discs");
            // A giant's top without the top's noise, whose texel-sized octaves combed its head.
            String top = functionBody(cumulus, "float cumulusTopFrom(");
            assertTrue(top.contains("* agGiantForm;\n    if (form > 0.0) {\n")
                && top.contains("float calm = mix(clamp(vary, 0.0, 1.0), 0.5, form);\n        vary = calm;"),
                "the giant's top calmed only where Giant Form is on");
            assertTrue(functionBody(cumulus, "float cumulusAnvilAmount(").contains("clusterAtBlended("),
                "the anvils without them");
        }
        assertTrue(CloudFrame.OFFSETS.containsKey("agGiantForm"), "the march reads it");
    }

    /** The compute program that keeps the Cumulus clusters, or null where there is none. */
    static String clusterPassSource(Map<String, String> options) throws Exception {
        return compile(options).computePrograms().stream().filter(p -> p.name().equals("shadowcomp3")).findFirst()
            .map(PackCompiler.ComputeProgram::source).orElse(null);
    }

    @Test
    void theMorningComesLateAndTheEveningFlattens() throws Exception {
        String keeper = clusterPassSource(Map.of("CLOUDS", "4"));
        String arc = functionBody(keeper, "void clusterDayArc(");
        assertTrue(arc.contains("vec4[6]") && arc.contains("float[6]"), "dawn is a part of its own");
        assertTrue(arc.contains("vec4(0.1, 0.5, 0.5, 3.0)"), "no thermals at dawn");
        assertTrue(arc.contains("2000.0"), "the morning's clouds start two game hours after sunrise");
        assertTrue(functionBody(keeper, "void main(").contains("clusterEveningCollapse("), "applied to the living clusters");
        assertTrue(functionBody(keeper, "float clusterEveningCollapse(").contains("agEvening"), "eased in shaders.properties");
        String evening = properties().lines().filter(l -> l.startsWith("uniform.float.agEvening=")).findFirst().orElseThrow();
        assertTrue(evening.contains("smooth(") && evening.contains("wxDusk") && evening.contains("wxPreDawn"),
            "up by dusk, gone again before dawn, so 0 at the wrap; eased against jumps of the clock");
        assertTrue(properties().contains("variable.float.wxDusk=clamp((worldTime - 11000.0) / 2000.0")
            && properties().contains("variable.float.wxPreDawn=clamp((worldTime - 22000.0) / 1500.0"), evening);
    }

    @Test
    void cumulusKeepsItsClustersWhereImagesAllowIt() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        String pass = clusterPassSource(Map.of("CLOUDS", "4"));
        assertNotNull(pass, "the pass that keeps the clusters");
        for (String image : java.util.List.of("cloud_cluster_img", "cloud_cluster_kind_img", "cloud_cluster_now_img")) {
            assertTrue(pass.contains(image), image + " in the pass");
            assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals(image) && !i.clear()),
                image + " kept, not cleared");
        }
    }

    @Test
    void clustersAreOffWithoutShadowsAndInOtherStyles() throws Exception {
        assertNull(clusterPassSource(Map.of("CLOUDS", "4", "SHADOWS", "false")), "no shadow pass, no clusters");
        assertNull(clusterPassSource(Map.of("CLOUDS", "3")), "Blocky keeps none");
        for (String dimension : java.util.List.of("minecraft:the_nether", "minecraft:the_end")) {
            // The root programs are compiled there too (and never run, with no shadow pass): they must still compile.
            compile(dimension, Map.of("CLOUDS", "4"));
        }
    }

    @Test
    void cumulusDrawsItsClustersWhereItKeepsThem() throws Exception {
        String cumulus = cumulusMarchSource(Map.of());
        assertTrue(cumulus.contains("cloud_cluster_now_sampler"), "the clusters as they are now");
        assertTrue(cumulus.contains("clusterAt(worldPos.xz, field)"), "the density reads them");
    }

    @Test
    void cumulusKeepsTodaysSkyWithoutClusters() throws Exception {
        // Shadows off: no pass keeps the clusters, so nothing may read their image.
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4", "SHADOWS", "false"));
        assertTrue(pack.images().images().stream().noneMatch(i -> i.name().startsWith("cloud_cluster")), "no images");
        assertTrue(deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("marchClouds("), "still marched");
    }

    @Test
    void waterSeesTheSameClusters() throws Exception {
        String water = compile(Map.of("CLOUDS", "4")).gbufferPrograms().stream()
            .filter(p -> p.programName().equals("gbuffers_water")).findFirst().orElseThrow().fragmentSource();
        assertTrue(water.contains("clusterAt(worldPos.xz, field)"), "reflections show the clouds that are there");
    }

    @Test
    void clusterBirthsFollowTheOptionsAndTheDay() throws Exception {
        String pass = clusterPassSource(Map.of("CLOUDS", "4"));
        for (String part : java.util.List.of("agCloudMix", "agHumid", "worldTime", "clusterNearShare(", "clusterDayArc(")) {
            assertTrue(pass.contains(part), part);
        }
    }

    @Test
    void clustersKeepClearOfTheLowSunAndThePlayer() throws Exception {
        String pass = clusterPassSource(Map.of("CLOUDS", "4"));
        assertTrue(pass.contains("clusterTimeToNear("), "far clusters end before the wind brings them near");
        assertTrue(pass.contains("clusterInLowSun("), "none born in front of the low sun");
    }

    @Test
    void cumulusBakesItsNoiseOnceWhereImagesAllowIt() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        assertTrue(pack.computePrograms().stream().anyMatch(p -> p.name().equals("shadowcomp1")), "the bake");
        assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_noise_img") && !i.clear()),
            "kept, not cleared");
        assertTrue(cumulusMarchSource(Map.of()).contains("cloud_noise_sampler"));
        assertEquals(java.util.List.of("shadowcomp"),
            compile(Map.of()).computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList(),
            "Blocky bakes nothing");
    }

    @Test
    void cumulusPartsRoundTheGroundWhereTheShadowMapReaches() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        assertTrue(pack.computePrograms().stream().anyMatch(p -> p.name().equals("shadowcomp2")), "the scatter");
        assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_ground_img") && i.clear()),
            "found again every frame");
        assertTrue(cumulusMarchSource(Map.of()).contains("cloudWrap("));
        assertFalse(deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("cloudWrap("), "no map, no wrap");
    }

    @Test
    void theGroundMapIsHeldAndSmoothedByTheNativePass() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        assertEquals(java.util.List.of("shadowcomp", "shadowcomp1", "shadowcomp2", "shadowcomp3"),
            pack.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList(),
            "the old shadowcomp3 to 7 are the cloudground pass now; shadowcomp3 keeps the clusters");
        NativePasses.PassRequest ground = request(pack, "cloudground");
        assertNotNull(ground, pack.nativePasses().warnings().toString());
        assertEquals("cloud_smooth_img", ground.outputImage());
        assertEquals(Map.of("ground", "cloud_ground_img", "held", "cloud_held_img", "view", "cloud_view_img"),
            ground.inputs());
        assertEquals(java.util.List.of(), pack.nativePasses().warnings());
        assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_held_img") && !i.clear()),
            "held from frame to frame");
        assertTrue(pack.images().images().stream().noneMatch(i -> i.name().startsWith("cloud_wrap_")),
            "the widening and softening stay in the pass's shared memory");
        assertNull(request(compile(Map.of()), "cloudground"), "Blocky asks for no ground");
        assertNull(request(compile(Map.of("CLOUDS", "4", "SHADOWS", "false")), "cloudground"), "nor without shadows");
        assertTrue(cumulusMarchSource(Map.of()).contains("cloudGroundSmooth("));
        assertEquals(java.util.List.of("shadowcomp"),
            compile(Map.of()).computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList(),
            "Blocky has no ground map");
    }

    @Test
    void cumulusWrapReadsOnlyColumnsTheGroundMapHolds() throws Exception {
        // The map repeats every 512 blocks: a read further than 256 - r out would find ground the widening by r could
        // not see past the map's edge, or a column on the far side of the camera.
        assertTrue(cumulusMarchSource(Map.of()).contains("CLOUD_GROUND_HALF - r - 2.0"), "reach shrinks with the taps");
    }

    @Test
    void onlyCumulusSeesTheSunHigherUpItsClouds() throws Exception {
        // Blocky's sunset light was approved as it was: the sun by height is Cumulus's alone.
        String blocky = deferred2Source(Map.of());
        assertTrue(blocky.contains("vec3 sun = cloudSunLight() * (1.0 - 0.7 * rainStrength);"), "Blocky keeps the sun at its base");
        assertFalse(blocky.contains("vec3 sun = cloudSunLightAt("), "and not by height");
        assertTrue(cumulusMarchSource(Map.of()).contains("vec3 sun = cloudSunLightAt("), "Cumulus sees it by height");
    }

    @Test
    void cumulusIsAStyleOfItsOwn() throws Exception {
        String cumulus = cumulusMarchSource(Map.of());
        assertTrue(cumulus.contains("cumulusDensity("), "Cumulus shapes");
        assertTrue(cumulus.contains("marchClouds("), "marched like Blocky");
        assertTrue(cumulus.contains("CUMULUS_FAR"), "drawn as far as Cumulus Distance");
        assertTrue(deferred2Source(Map.of()).contains("blockyDensity("), "Blocky is still the default");
    }

    @Test
    void theCumulusControlsChangeLiveButItsDistanceReloads() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        for (String option : java.util.List.of("CUMULUS_SIZE", "TOWER_AMOUNT", "TOWER_HEIGHT", "CLOUD_TURBULENCE", "CLOUD_WRAP")) {
            assertTrue(kinds.isMood(option), option + " changes live");
        }
        assertFalse(kinds.isMood("CUMULUS_DISTANCE"), "the distance reloads the pack");
        assertFalse(kinds.isMood("CLOUD_RESOLUTION"), "so does the resolution they are marched at");
    }

    @Test
    void cumulusWorksWithoutTheShadowPass() throws Exception {
        String noShadows = deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false"));
        assertTrue(noShadows.contains("cumulusNoise2D("), "2D noise without the baked volume");
        assertFalse(noShadows.contains("cloud_noise_sampler"), "no image without the shadow pass");
    }

    @Test
    void theMarchDithersWithBlueNoiseAndBlendsSlicesSmoothly() throws Exception {
        String cumulus = deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false"));
        assertTrue(cumulus.contains("float cloudDither(ivec2 pixel)"));
        assertTrue(cumulus.contains("fz * fz * (3.0 - 2.0 * fz)"), "slices blend smoothly");
    }

    @Test
    void cumulusTopsFadeAndTheVolumeIsLarger() throws Exception {
        String cumulus = deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false"));
        assertTrue(cumulus.contains("1.0 - smoothstep(0.8, 1.0, h)"), "tops fade out");
        assertTrue(cumulus.contains("cumulusRegionRead("), "reads vary by region");
        ImageDirectives.Image volume = compile(Map.of("CLOUDS", "4")).images().images().stream()
            .filter(i -> i.name().equals("cloud_noise_img")).findFirst().orElseThrow();
        assertArrayEquals(new int[] {129, 129, 129}, volume.size(1920, 1080));
    }

    @Test
    void cumulusEdgesGrowBillowsAndSharpenNearby() throws Exception {
        String cumulus = cumulusMarchSource(Map.of());
        assertTrue(cumulus.contains("CUMULUS_BILLOW_OCTAVES"), "billows on billows");
        assertTrue(cumulus.contains("CLOUD_NEAR_CLEAR"), "no haze over near clouds");
        for (String q : java.util.List.of("1", "2", "3", "4")) {
            compile(Map.of("CLOUDS", "4", "CLOUD_QUALITY", q));
        }
    }

    @Test
    void everythingTheWindCarriesTravelsTowardWindDirection() throws Exception {
        // Wind Direction is "where the wind carries the clouds": the clouds' patterns are read back against the
        // heading (so they travel along it), and so are the water's waves and the mist's patches, in GLSL and in the
        // native march's copy. CloudMarchDeviceTest.wispsFadeWithStepSize pins the clouds' way on a device.
        String lang = java.nio.file.Files.readString(PACK.resolve("shaders/lang/en_us.lang"));
        assertTrue(lang.contains("option.WIND_DIRECTION.comment=Where the wind carries Afterglow's clouds"), "the label");
        Path passes = PACK.resolve("../../../../../passes/cloudmarch").normalize();
        assertTrue(java.nio.file.Files.readString(PACK.resolve("shaders/lib/clouds/common.glsl"))
            .contains("return -vec2(cos(a), sin(a)) * 2.1 * agClouds.y * cloudTime();"), "clouds");
        assertTrue(java.nio.file.Files.readString(passes.resolve("clouds.slang"))
            .contains("return -float2(cos(a), sin(a)) * 2.1 * frame.agClouds.y * cloudTime();"), "native clouds");
        assertTrue(java.nio.file.Files.readString(PACK.resolve("shaders/lib/clouds/clusters.glsl"))
            .contains("return vec2(cos(a), sin(a)) * 2.1 * agClouds.y;"), "clusters move with them");
        assertTrue(java.nio.file.Files.readString(passes.resolve("clusters.slang"))
            .contains("return float2(cos(a), sin(a)) * 2.1 * frame.agClouds.y;"), "native clusters");
        String water = java.nio.file.Files.readString(PACK.resolve("shaders/lib/water.glsl"));
        assertTrue(water.contains("return vec2(cos(a), sin(a));") && water.contains("waveLayer(p - w * 0.55 * t,"),
            "the widest waves");
        assertTrue(java.nio.file.Files.readString(PACK.resolve("shaders/lib/fog.glsl")).contains("(world - drift) / 48.0"),
            "the mist's patches");
    }

    @Test
    void wispsIsAMoodOptionReadAsAUniform() throws Exception {
        PackOptions.Option wisps = options().options().stream().filter(o -> o.name().equals("WISPS")).findFirst().orElseThrow();
        assertEquals(java.util.List.of("0.0", "0.5", "1.0", "1.5", "2.0"), wisps.allowed());
        assertEquals("1.0", wisps.defaultValue());
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        assertTrue(kinds.isMood("WISPS"));
        String lang = java.nio.file.Files.readString(PACK.resolve("shaders/lang/en_us.lang"));
        assertTrue(lang.contains("option.WISPS="), "has a name");
        assertTrue(lang.contains("option.WISPS.comment="), "has a comment");
        assertTrue(properties().contains("uniform.vec4.agWisps"), "read as a uniform");
    }

    @Test
    void cumulusHasWisps() throws Exception {
        // Edges frayed into wind-drawn fibres and lone wisps between the clouds: the GLSL and the native march's Slang
        // copy both, read from the live uniform only, and kept out of the light's reads toward the sun.
        Path passes = PACK.resolve("../../../../../passes/cloudmarch").normalize();
        for (Path f : new Path[] {PACK.resolve("shaders/lib/clouds/cumulus.glsl"), passes.resolve("cumulus.slang")}) {
            String cumulus = java.nio.file.Files.readString(f);
            assertTrue(cumulus.contains("cumulusFibre("), f + ": fibre");
            assertTrue(cumulus.contains("cumulusWindAxes("), f + ": wind axes");
            assertTrue(cumulus.contains("agWisps.x * detail"), f + ": reads Wisps live, where the reads have detail");
            assertTrue(cumulus.contains("float cumulusLightDensity("), f + ": the light's density");
            assertTrue(cumulus.contains("upwindBillows = cumulusBase(p / feature + upwind, region);"),
                f + ": the fray and the wear share one upwind read, as the device pins");
            assertTrue(cumulus.contains("* (1.0 - giant)"), f + ": no ragged fray under a giant's flat base");
        }
        assertTrue(java.nio.file.Files.readString(passes.resolve("march.slang"))
            .contains("tau += cumulusLightDensity("), "the native light's reads see no wisps");
        assertTrue(cumulusMarchSource(Map.of()).contains("cumulusLightDensity("), "nor the GLSL's");
        try (PackFiles files = PackFiles.open(PACK)) {
            for (String path : files.listFiles()) {
                if (path.endsWith("lib/settings.glsl")
                        || !(path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh") || path.endsWith(".csh"))) {
                    continue;
                }
                assertFalse(java.util.regex.Pattern.compile("\\bWISPS\\b").matcher(files.read(path).orElse("")).find(),
                    path + " reads WISPS as a macro");
            }
        }
        // The 2D-noise path (no shadow pass, so no baked volume and no native march) frays as well.
        String flat = deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false"));
        assertTrue(flat.contains("cumulusNoise2D("), "the 2D noise");
        assertTrue(flat.contains("cumulusFibre("), "wisps on the 2D-noise path");
        assertTrue(flat.contains("agWisps.x"), "Wisps read live there");
    }

    @Test
    void mountainCloudsComeWithCumulusAndChangeLive() throws Exception {
        String march = cumulusMarchSource(Map.of());
        assertTrue(march.contains("marchMountainClouds("), "the low-res march lays the band");
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        assertTrue(kinds.isMood("MOUNTAIN_CLOUDS"));
        assertFalse(deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("mountainDensity("),
            "no ground map, no mountain clouds");
    }

    @Test
    void theLandTheCameraSeesIsFoundAfterTheWater() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        assertEquals(java.util.List.of("composite_a"),
            pack.passComputePrograms().get("composite").stream().map(PackCompiler.ComputeProgram::name).toList(),
            "found before composite, once the water is drawn");
        assertFalse(cumulusMarchSource(Map.of()).contains("cloud_view_img"), "not by the march, before the water");
        assertNull(compile(Map.of("CLOUDS", "4", "SHADOWS", "false")).passComputePrograms().get("composite"),
            "no ground map, nothing to find");
    }

    @Test
    void waterDoesNotShowMountainClouds() throws Exception {
        String water = compile(Map.of("CLOUDS", "4")).gbufferPrograms().stream()
            .filter(p -> p.programName().equals("gbuffers_water")).findFirst().orElseThrow().fragmentSource();
        assertFalse(water.contains("mountainDensity("));
    }

    @Test
    void cumulusIsMarchedAtLowResolutionWhereImagesAllowIt() throws Exception {
        PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
        assertNotNull(request(pack, "cloudmarch"), "by the native cloudmarch pass");
        String deferred2 = deferred2Source(Map.of("CLOUDS", "4"));
        assertTrue(deferred2.contains("cloudsUpsampled("), "deferred2 lays the history over the scene");
        assertFalse(deferred2.contains("marchClouds("), "and no longer marches per pixel");
        assertTrue(pack.images().images().stream().filter(i -> i.name().startsWith("cloud_hist"))
            .allMatch(i -> !i.clear() && i.relative()), "history is kept and follows the screen");
        assertEquals(4, pack.images().images().stream().filter(i -> i.name().startsWith("cloud_hist")).count());
        assertFalse(compositePassSource("composite2", Map.of("CLOUDS", "4")).contains("marchClouds("),
            "water and glass read the history too");
    }

    @Test
    void blockyAndTheFallbackStillMarchPerPixel() throws Exception {
        assertTrue(deferred2Source(Map.of()).contains("marchClouds("), "Blocky");
        assertTrue(deferred2Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("marchClouds("), "no shadows");
        assertNull(compile(Map.of()).passComputePrograms().get("deferred1"), "Blocky has no cloud passes");
    }

    @Test
    void withoutImagesCumulusIsMarchedPerPixel() throws Exception {
        Map<String, String> macros = macros();
        IrisFeatures.macros(true).keySet().forEach(macros::remove);
        macros.putAll(IrisFeatures.macros(false));
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext("minecraft:overworld", Map.of("CLOUDS", "4"), macros));
            assertEquals(java.util.List.of(), loaded.warnings());
            PackCompiler.CompiledPack plain = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(plain.gbufferError(), plain.gbufferError());
            assertTrue(plain.passComputePrograms().isEmpty());
            assertTrue(plain.deferredPrograms().stream().filter(p -> p.name().equals("deferred2")).findFirst()
                .orElseThrow().fragmentSource().contains("marchClouds("));
            assertTrue(plain.deferredPrograms().stream().filter(p -> p.name().equals("deferred1")).findFirst()
                .orElseThrow().fragmentSource().contains("cloudShadowAt("), "the slow field shades the ground");
        }
    }

    @Test
    void everyCloudResolutionCompiles() throws Exception {
        for (String r : java.util.List.of("1", "2", "3")) {
            compile(Map.of("CLOUDS", "4", "CLOUD_RESOLUTION", r));
        }
    }

    @Test
    void theNetherAndTheEndMarchNoCumulus() throws Exception {
        for (String dimension : java.util.List.of("minecraft:the_nether", "minecraft:the_end")) {
            PackCompiler.CompiledPack pack = compile(dimension, Map.of("CLOUDS", "4"));
            assertNull(pack.passComputePrograms().get("deferred1"), dimension);
            assertNull(request(pack, "cloudmarch"), dimension);
        }
    }

    @Test
    void cumulusAsksForTheCloudMarchPass() throws Exception {
        for (String profile : java.util.List.of("", "POTATO", "LOW", "MEDIUM", "HIGH", "ULTRA")) {
            Map<String, String> options = new java.util.HashMap<>(Map.of("CLOUDS", "4"));
            if (!profile.isEmpty()) {
                options.putAll(profileOptions(profile));
                options.put("CLOUDS", "4");
            }
            PackCompiler.CompiledPack pack = compile(options);
            boolean shadows = !"false".equals(options.get("SHADOWS"));
            NativePasses.PassRequest march = request(pack, "cloudmarch");
            if (!shadows) {
                assertNull(march, profile + ": no shadows, no noise volume, no pass");
                continue;
            }
            assertNotNull(march, profile + ": " + pack.nativePasses().warnings());
            assertEquals("deferred1", march.before(), profile);
            assertEquals("cloud_raw_img", march.outputImage(), profile);
            assertEquals(Map.of("rawd", "cloud_rawd_img", "hist0", "cloud_hist0_img", "hist1", "cloud_hist1_img",
                "histd0", "cloud_histd0_img", "histd1", "cloud_histd1_img", "noise", "cloud_noise_img",
                "smooth", "cloud_smooth_img", "held", "cloud_held_img", "clusters", "cloud_cluster_now_img"), march.inputs(),
                profile);
            assertNull(pack.passComputePrograms().get("deferred1"), profile + ": deferred1_a and _b are gone");
            assertEquals(java.util.List.of(), pack.nativePasses().warnings(), profile);
            assertTrue(deferred2Source(options).contains("cloudsUpsampled("), profile + ": deferred2 reads the history");
        }
    }

    @Test
    void theHighStretchIsGone() throws Exception {
        // Giants need Cloud Quality 3 or more, which also makes the march adaptive, so a second stretch for the giants'
        // layer above the low one (only without the adaptive march) could never be compiled. The file is read as
        // written: a compiled source never holds an #if that cannot be taken.
        String clouds = java.nio.file.Files.readString(PACK.resolve("shaders/lib/clouds.glsl"));
        assertFalse(clouds.contains("cumulusLowTop(), cumulusLayerTop()"), "no span for the giants' layer alone");
        assertFalse(clouds.contains("highFirst"), "one stretch, then none");
    }

    @Test
    void cumulusDistanceReachesTheNativeMarch() throws Exception {
        assertEquals(12000, request(compile(Map.of("CLOUDS", "4")), "cloudmarch").constants().get("DISTANCE"),
            "the default distance");
        assertEquals(16000,
            request(compile(Map.of("CLOUDS", "4", "CUMULUS_DISTANCE", "16000")), "cloudmarch").constants().get("DISTANCE"));
    }

    @Test
    void theFarHorizonReachesTheNativeMarch() throws Exception {
        assertEquals(1, request(compile(Map.of("CLOUDS", "4")), "cloudmarch").constants().get("HORIZON"), "on by default");
        assertEquals(0, request(compile(Map.of("CLOUDS", "4", "FAR_HORIZON", "false")), "cloudmarch").constants()
            .get("HORIZON"), "Far Horizon off");
    }

    @Test
    void clustersAndHorizonFollowTheirConditions() throws Exception {
        PackCompiler.CompiledPack cumulus = compile(Map.of("CLOUDS", "4"));
        assertTrue(cumulus.computePrograms().stream().anyMatch(p -> p.name().equals("shadowcomp3")), "the keeper");
        for (String image : java.util.List.of("cloud_cluster_img", "cloud_cluster_kind_img", "cloud_cluster_now_img")) {
            assertTrue(cumulus.images().images().stream().anyMatch(i -> i.name().equals(image)), image);
        }
        assertNull(clusterPassSource(Map.of("CLOUDS", "4", "SHADOWS", "false")), "no shadows, no keeper");
        assertNull(clusterPassSource(Map.of("CLOUDS", "2")), "not for other styles");
        for (String dimension : java.util.List.of("minecraft:the_nether", "minecraft:the_end")) {
            // The root shadowcomp programs are compiled there too, but shadowcomp runs only after a shadow pass, and
            // these dimensions have no shadow program: the keeper never runs.
            assertNull(compile(dimension, Map.of("CLOUDS", "4")).shadowProgram(), dimension);
        }
        assertTrue(deferred2Source(Map.of("CLOUDS", "4")).contains("horizonCover("), "the far surface in the overworld");
        assertFalse(deferred2Source(Map.of("CLOUDS", "4", "FAR_HORIZON", "false")).contains("horizonCover("),
            "not with Far Horizon off");
        compile("minecraft:the_nether", Map.of("CLOUDS", "4")).deferredPrograms().forEach(p ->
            assertFalse(p.fragmentSource().contains("horizonCover("), "no far surface in the Nether: " + p.name()));
    }

    @Test
    void aPassTheDeviceCannotMakeIsRefusedAndCumulusFallsBackToTheFlatNoise() throws Exception {
        // The mod loads the pack again with a pass refused when the device could not make it: its macro is then not
        // defined, so the pack takes its own path without it.
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files, new LoadContext("minecraft:overworld",
                Map.of("CLOUDS", "4"), macros(), java.util.Set.of("cloudmarch")));
            assertEquals(java.util.List.of(), loaded.warnings());
            PackCompiler.CompiledPack pack = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(pack.gbufferError(), pack.gbufferError());
            assertNull(request(pack, "cloudmarch"));
            assertNotNull(request(pack, "cloudground"), "the other passes stay");
            String deferred2 = pack.deferredPrograms().stream().filter(p -> p.name().equals("deferred2")).findFirst()
                .orElseThrow().fragmentSource();
            assertTrue(deferred2.contains("marchClouds("), "marched per pixel");
            assertFalse(deferred2.contains("cloud_noise_sampler"), "from the 2D noise");
        }
    }

    @Test
    void cumulusWithoutThePassUsesTheFlatNoisePath() throws Exception {
        // The pack asking for no pass (as when its request is refused at load): Cumulus from the 2D noise, per pixel.
        PackCompiler.CompiledPack pack = TestPacks.compileBuiltinWith(Map.of(),
            p -> p.replace("afterglow.pass.cloudmarch=true", "afterglow.pass.cloudmarch=false"),
            "minecraft:overworld", Map.of("CLOUDS", "4"));
        assertNull(request(pack, "cloudmarch"));
        String deferred2 = pack.deferredPrograms().stream().filter(p -> p.name().equals("deferred2")).findFirst()
            .orElseThrow().fragmentSource();
        assertTrue(deferred2.contains("marchClouds("), "marched per pixel");
        assertTrue(deferred2.contains("cumulusDensity("), "Cumulus");
        assertFalse(deferred2.contains("cloud_noise_sampler"), "from the 2D noise");
        assertFalse(deferred2.contains("cloudsUpsampled("), "no history to read");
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
        String cumulus = deferred2Source(Map.of("CLOUDS", "4"));
        assertTrue(cumulus.contains("float cumulusDensity(vec3 worldPos, float detail, float stepSize)"), "takes the spacing");
        assertTrue(cumulus.contains("cumulusDensity(p, detail, stepSize)"), "the march passes it through CLOUD_DENSITY");
    }

    @Test
    void blockyCloudsAreTheDefaultAndAreMarched() throws Exception {
        String deferred2 = deferred2Source(Map.of());
        assertTrue(deferred2.contains("blockyDensity("), "Blocky by default");
        assertTrue(deferred2.contains("marchClouds("), "marched as a volume");
        assertFalse(deferred2Source(Map.of("CLOUDS", "2")).contains("marchClouds("), "Soft is read once, not marched");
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
    void presetsCarryTheMeasuredLightSettings() throws Exception {
        // Task 9's 1080p measurements: the largest Light Range within 10% of each preset's frame in a torch-lit cave,
        // and Block Shadows within 20% (spec, Results).
        PackScreens screens = PackScreens.parse(properties());
        Map<String, String> range = Map.of("POTATO", "64", "LOW", "96", "MEDIUM", "128", "HIGH", "192", "ULTRA", "192");
        for (String preset : PRESETS) {
            Map<String, String> profile = screens.profile(preset);
            assertEquals("1", profile.get("COLORED_LIGHT"), preset);
            assertEquals(range.get(preset), profile.get("LIGHT_RANGE"), preset);
            assertEquals("4", profile.get("BLOCK_SHADOWS"), preset);
        }
    }

    @Test
    void theMarchHasACappedNumberOfSteps() throws Exception {
        // A ray that grazes the layer crosses thousands of blocks of it: the step count is capped, not set by the length.
        assertTrue(deferred2Source(Map.of("CLOUD_QUALITY", "4")).contains("min(2.0 * float(CLOUD_STEPS)"),
            "capped at twice the level's steps");
    }

    @Test
    void bothStylesShareTheCloudLight() throws Exception {
        for (String style : java.util.List.of("2", "3")) {
            String deferred2 = deferred2Source(Map.of("CLOUDS", style));
            assertTrue(deferred2.contains("cloudSunLight("), "sun light shared, style " + style);
            assertTrue(deferred2.contains("cloudAfterglow("), "afterglow shared, style " + style);
        }
        assertTrue(deferred2Source(Map.of()).contains("scatterPhase("), "Blocky scatters light by angle");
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
        assertTrue(deferred2Source(Map.of()).contains("b.x >= 0.0 ? b.x : t.x"), "no clear band just below level");
    }

    /** The source of every program the pack compiles to. */
    static java.util.List<String> allSources(PackCompiler.CompiledPack pack) {
        java.util.List<String> sources = new java.util.ArrayList<>();
        for (java.util.List<PackCompiler.CompiledProgram> programs : java.util.List.of(pack.deferredPrograms(), pack.programs(),
            pack.preparePrograms(), pack.beginFragmentPrograms(), pack.shadowcompFragmentPrograms())) {
            programs.forEach(p -> { sources.add(p.vertexSource()); sources.add(p.fragmentSource()); });
        }
        pack.gbufferPrograms().forEach(p -> { sources.add(p.vertexSource()); sources.add(p.fragmentSource()); });
        if (pack.shadowProgram() != null) {
            sources.add(pack.shadowProgram().vertexSource());
            sources.add(pack.shadowProgram().fragmentSource());
        }
        java.util.List<PackCompiler.ComputeProgram> compute = new java.util.ArrayList<>(pack.computePrograms());
        compute.addAll(pack.beginPrograms());
        compute.addAll(pack.setupPrograms());
        pack.passComputePrograms().values().forEach(compute::addAll);
        compute.forEach(p -> sources.add(p.source()));
        sources.removeIf(java.util.Objects::isNull);
        return sources;
    }

    static String packFile(String file) throws Exception {
        return java.nio.file.Files.readString(PACK.resolve("shaders/" + file));
    }

    static String constant(String source, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("const float " + name + " = ([0-9.]+);").matcher(source);
        assertTrue(m.find(), name);
        return m.group(1);
    }

    @Test
    void theFarHorizonIsOnByDefaultAndCompilesOff() throws Exception {
        PackOptions.Option option = options().options().stream().filter(o -> o.name().equals("FAR_HORIZON")).findFirst()
            .orElseThrow(() -> new AssertionError("no Far Horizon option"));
        assertTrue(option.toggle(), "a switch");
        assertEquals("true", option.defaultValue(), "on by default");
        assertTrue(deferred2Source(Map.of()).contains("horizonColor("), "drawn on the sky, under the clouds");
        assertTrue(deferred1Source(Map.of()).contains("horizonColor("), "the land's edge fades to it");
        for (String source : allSources(compile(Map.of("FAR_HORIZON", "false")))) {
            assertFalse(source.contains("horizonColor"), "nothing of the far surface when it is off");
        }
    }

    @Test
    void theHorizonSharesTheCloudsPlanet() throws Exception {
        assertEquals(constant(packFile("lib/clouds/common.glsl"), "CLOUD_EARTH_RADIUS"),
            constant(packFile("lib/horizon.glsl"), "HORIZON_RADIUS"), "one curve for the clouds and the ground under them");
    }

    @Test
    void theNetherAndTheEndHaveNoHorizon() throws Exception {
        // The water's vertex program is one file for every dimension: it carries the overworld's fog functions, the
        // surface's among them, and calls none of them. No program that colours a pixel may hold the surface.
        for (String dimension : java.util.List.of("minecraft:the_nether", "minecraft:the_end")) {
            for (String source : allSources(compile(dimension, Map.of()))) {
                boolean vertex = source.contains("gl_Position") && !source.contains("gl_FragData");
                assertFalse(!vertex && source.contains("horizonColor"), dimension);
            }
        }
    }

    @Test
    void cumulusSinksBehindTheHorizonAndBlockyDoesNot() throws Exception {
        // From below the layer, Cumulus rays that go down but pass over the far surface's edge reach the layer.
        String call = "horizonHit(eyeY, dirY, min(";
        assertTrue(cumulusMarchSource(Map.of()).contains(call), "Cumulus runs down to the horizon");
        assertFalse(cumulusMarchSource(Map.of("FAR_HORIZON", "false")).contains(call), "not without the horizon");
        assertFalse(deferred2Source(Map.of("CLOUDS", "3")).contains(call), "Blocky is cut at the level line as before");
    }

    @Test
    void theLowAirIsDeeperOnlyWithTheHorizon() throws Exception {
        // With a horizon for the bases to end on, the air along level rays is thicker; without one it is as it was.
        String on = cumulusMarchSource(Map.of());
        String off = cumulusMarchSource(Map.of("FAR_HORIZON", "false"));
        assertTrue(on.contains("float low = 1.0 + 5.0 * exp(") && !on.contains("float low = 1.0 + 2.0 * exp("), "deeper low air");
        assertTrue(off.contains("float low = 1.0 + 2.0 * exp(") && !off.contains("float low = 1.0 + 5.0 * exp("), "today's low air");
        assertTrue(on.contains("air = horizonColor(viewDir, dir, air)"), "a base meets the surface in its colour");
        assertTrue(on.contains("d * 0.0003 * agFogDensity"), "the rate along climbing rays is not raised");
    }

    /** A function's whole text in a compiled source, from the start of its signature. */
    static String functionBody(String source, String signature) {
        int from = source.indexOf(signature);
        assertTrue(from >= 0, signature);
        return source.substring(from, source.indexOf("\n}\n", from));
    }

    @Test
    void shelvesComeOnlyWithGiants() throws Exception {
        String medium = cumulusMarchSource(Map.of("CLOUD_QUALITY", "2"));
        assertFalse(medium.contains("cumulusShelf(") || medium.contains("cumulusShelfAt("), "no giants at Medium");
        for (String quality : java.util.List.of("3", "4")) {
            String march = cumulusMarchSource(Map.of("CLOUD_QUALITY", quality));
            assertTrue(march.contains("float cumulusShelf("), "shelves at Cloud Quality " + quality);
            assertTrue(functionBody(march, "bool cumulusEmpty(").contains("cumulusShelfAt("),
                "the march does not leap through a shelf");
        }
    }

    @Test
    void shelvesReadNoMoreNoise() throws Exception {
        // A shelf is cut from the cluster map and the billows the cloud there has already read.
        String march = cumulusMarchSource(Map.of("CLOUD_QUALITY", "3"));
        for (String function : java.util.List.of("float cumulusShelf(", "float cumulusShelfAt(")) {
            String body = functionBody(march, function);
            for (String read : java.util.List.of("texture2D(", "texture(", "noisetex", "cumulusBase", "cumulusNoise", "cumulusField(")) {
                assertFalse(body.contains(read), function + " reads " + read);
            }
        }
    }

    @Test
    void deepShadeComesOnlyWithGiants() throws Exception {
        String medium = cumulusMarchSource(Map.of("CLOUD_QUALITY", "2"));
        assertFalse(medium.contains("cumulusMassToSun("), "no giants at Medium");
        assertTrue(medium.contains("cloudSkyLight() * mix(CLOUD_SKY_BELOW, 1.0, v)")
            && medium.contains("#define CLOUD_SKY_BELOW cumulusSkyBelow()"), "the sky light under the clouds");
        assertTrue(functionBody(medium, "float cumulusSkyBelow(").contains("mix(0.62, dark, cumulusBigHere())")
            && functionBody(medium, "float cumulusSkyBelow(").contains("float dark = 0.35;"),
            "lighter under small clouds, never darker than before");
        for (String quality : java.util.List.of("3", "4")) {
            String march = cumulusMarchSource(Map.of("CLOUD_QUALITY", quality));
            assertTrue(functionBody(march, "float cloudDepthToSun(")
                .contains("cumulusMassToSun(worldPos, toSun, last) * CLOUD_LIGHT_FAR_WEIGHT * 0.5"),
                "a bank shades the bank behind it at Cloud Quality " + quality);
            assertTrue(functionBody(march, "float cumulusSkyBelow(").contains("mix(0.35, 0.18, cumulusGiantHere)"),
                "a giant is darker below at Cloud Quality " + quality);
        }
        assertFalse(deferred2Source(Map.of("CLOUDS", "3")).contains("cumulusMassToSun("), "Blocky is lit as before");
    }

    @Test
    void deepShadeAddsNoDensityReads() throws Exception {
        // The cloud between a point and the sun beyond the reads' reach comes from the cluster map alone.
        String body = functionBody(cumulusMarchSource(Map.of("CLOUD_QUALITY", "3")), "float cumulusMassToSun(");
        for (String read : java.util.List.of("CLOUD_DENSITY", "cumulusDensity", "cumulusBody", "noisetex", "cumulusField(",
            "cumulusTop(")) {
            assertFalse(body.contains(read), "reads " + read);
        }
        assertTrue(body.contains("clusterAt("), "from the cluster map");
    }

    @Test
    void theMarchStepsFinelyNearTheEye() throws Exception {
        // Steps grow with distance, so the cloud round the eye keeps its shape when flying inside the layer.
        assertTrue(deferred2Source(Map.of()).contains("marchDistance("), "steps spaced by distance");
    }

    @Test
    void theBlockyCellsMoveWithTheWind() throws Exception {
        // The solid shapes have no wear of their own any more; the cells they are built of drift with the wind.
        assertTrue(deferred2Source(Map.of()).contains("(worldPos.xz + cloudWind()) / BLOCKY_CELL"), "cells drift with the wind");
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
        assertEquals(java.util.List.of("deferred", "deferred1", "deferred2"), high);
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
    void hasCompositesAndFinal() throws Exception {
        java.util.List<String> names = compile(Map.of()).programs().stream().map(PackCompiler.CompiledProgram::name).toList();
        assertTrue(names.containsAll(java.util.List.of("composite", "composite1", "composite2", "composite3",
            "composite4", "final")), names.toString());
    }

    /** Bloom and auto exposure are Afterglow's native passes now: the programs that did them are gone. */
    @Test
    void noBloomOrExposurePrograms() throws Exception {
        for (Map<String, String> options : java.util.List.of(Map.<String, String>of(),
                Map.of("BLOOM", "false", "AUTO_EXPOSURE", "false"))) {
            java.util.List<String> names = compile(options).programs().stream()
                .map(PackCompiler.CompiledProgram::name).toList();
            for (String gone : java.util.List.of("composite5", "composite6", "composite7")) {
                assertFalse(names.contains(gone), names.toString());
            }
        }
    }

    private static String finalSource(PackCompiler.CompiledPack compiled) {
        return compiled.programs().stream().filter(PackCompiler.CompiledProgram::isFinal).findFirst().orElseThrow()
            .fragmentSource();
    }

    private static NativePasses.PassRequest request(PackCompiler.CompiledPack compiled, String name) {
        return compiled.nativePasses().passes().stream().filter(r -> r.name().equals(name)).findFirst().orElse(null);
    }

    @Test
    void requestsBothPassesByDefault() throws Exception {
        PackCompiler.CompiledPack compiled = compile(Map.of());
        assertEquals(java.util.List.of("bloom", "exposure"),
            compiled.nativePasses().passes().stream().map(NativePasses.PassRequest::name).toList(),
            "cloudground only with Cumulus");
        assertEquals("bloom_img", request(compiled, "bloom").outputImage());
        assertEquals("exposure_img", request(compiled, "exposure").outputImage());
        assertEquals(6, request(compiled, "bloom").constants().get("LEVELS"));
        assertEquals(0, request(compiled, "exposure").constants().get("DIMENSION"));
        String source = finalSource(compiled);
        assertTrue(source.contains("#define AFTERGLOW_PASS_BLOOM"), "bloom's macro");
        assertTrue(source.contains("#define AFTERGLOW_PASS_EXPOSURE"), "exposure's macro");
        assertTrue(source.contains("bloom_sampler"), source);
        assertTrue(source.contains("exposure_sampler"), source);
    }

    @Test
    void bloomOffRemovesItsPassAndMacro() throws Exception {
        PackCompiler.CompiledPack compiled = compile(Map.of("BLOOM", "false"));
        assertNull(request(compiled, "bloom"));
        assertNotNull(request(compiled, "exposure"));
        assertFalse(finalSource(compiled).contains("AFTERGLOW_PASS_BLOOM\n"));
        assertFalse(finalSource(compiled).contains("#define AFTERGLOW_PASS_BLOOM"));
        assertTrue(compiled.images().images().stream().noneMatch(i -> i.name().equals("bloom_img")),
            "no image is kept for a pass that is off");
    }

    @Test
    void autoExposureOffRemovesItsPassAndMacro() throws Exception {
        PackCompiler.CompiledPack compiled = compile(Map.of("AUTO_EXPOSURE", "false"));
        assertNull(request(compiled, "exposure"));
        assertNotNull(request(compiled, "bloom"));
        assertFalse(finalSource(compiled).contains("#define AFTERGLOW_PASS_EXPOSURE"));
        assertTrue(compiled.images().images().stream().noneMatch(i -> i.name().equals("exposure_img")));
    }

    @Test
    void bloomLevelsReachTheConstant() throws Exception {
        for (int levels : new int[] {4, 5, 6}) {
            assertEquals(levels, request(compile(Map.of("BLOOM_LEVELS", String.valueOf(levels))), "bloom")
                .constants().get("LEVELS"));
        }
    }

    @Test
    void netherAndEndSetDimension() throws Exception {
        assertEquals(1, request(compile("minecraft:the_nether", Map.of()), "exposure").constants().get("DIMENSION"));
        assertEquals(2, request(compile("minecraft:the_end", Map.of()), "exposure").constants().get("DIMENSION"));
    }

    /** Where the pack's images cannot be had there are no passes: final is compiled without them and still loads. */
    @Test
    void withoutThePacksImagesThereAreNoPasses() throws Exception {
        Map<String, String> macros = new java.util.HashMap<>(macros());
        macros.remove(IrisFeatures.CUSTOM_IMAGES);
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext("minecraft:overworld", Map.of(), macros));
            assertEquals(java.util.List.of(), loaded.warnings());
            PackCompiler.CompiledPack compiled = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertEquals(java.util.List.of(), compiled.nativePasses().passes());
            assertFalse(finalSource(compiled).contains("#define AFTERGLOW_PASS_"));
        }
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
        "FOG_COLOR", "SKY_COLOR", "WATER", "UNDERWATER", "SHAFT_SETTINGS", "MOTE_SETTINGS", "SURFACE_WINDOW", "UNDERWATER_COLOR",
        "WATER_COLOR", "CAMERA", "COLOR", "EXPOSURE", "TONE", "SPLIT_TONE", "WORLD",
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
                "CLOUD_TURBULENCE", "CLOUD_WRAP", "MOUNTAIN_CLOUDS", "WISPS", "FOAM_STYLE", "FOAM_WIDTH", "WATER_CRESTS",
                "UNDERWATER_STYLE", "SHAFT_SIZE", "SHAFT_SOFTNESS", "SHAFT_REACH", "SHAFT_SPEED", "UNDERWATER_GLIMMER",
                "MOTE_SIZE", "MOTE_SHAPE", "MOTE_TRAILS", "UNDERWATER_ABSORPTION", "UNDERWATER_HAZE",
                "UNDERWATER_DEPTH_DARKENING", "WINDOW_CLARITY", "MIRROR_STRENGTH", "WINDOW_SOFTNESS", "UNDERWATER_R",
                "UNDERWATER_G", "UNDERWATER_B")) {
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
        // Bloom and auto exposure read mipmaps of colortex0 while they were programs; the native passes need none.
        assertEquals(java.util.List.of(), programsWantingMips(Map.of()));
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
        Map<String, String> plain = Map.of("LIGHT_RANGE", "128", "BLOCK_SHADOWS", "0");
        Map<String, String> potato = new java.util.HashMap<>(PackScreens.parse(properties()).profile("POTATO"));
        potato.putAll(plain);
        java.util.List<PackCompiler.CompiledPack> packs = java.util.List.of(compile(plain),
            compile("minecraft:the_nether", plain), compile("minecraft:the_end", plain),
            compile(Map.of("SHADOWS", "false", "LIGHT_RANGE", "128", "BLOCK_SHADOWS", "0")), compile(potato));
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
                assertEquals(ImageFormat.R11F_G11F_B10F, image(compiled, light).format(), "light needs no alpha: half the bytes");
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
    void thePackPlacesTheWindowAsTheModDoes() throws Exception {
        // BlockVolume.windowStart and blocklight.glsl's windowStart must agree, or every stamp check fails.
        String blocklight = java.nio.file.Files.readString(PACK.resolve("shaders/lib/blocklight.glsl"));
        assertTrue(blocklight.contains("return (((cameraBlock + 8) >> 4) - sections / 2) * 16;"), "windowStart");
        assertTrue(java.nio.file.Files.readString(Path.of("src/main/java/dev/afterglow/core/BlockVolume.java"))
            .contains("return ((cameraBlock + 8) >> 4) - sections / 2;"), "BlockVolume.windowStart");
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
        for (String count : java.util.List.of("0", "2", "4")) {
            PackCompiler.CompiledPack compiled = compile(Map.of("BLOCK_SHADOWS", count, "LIGHT_RANGE", "128"));
            java.util.List<String> begin = compiled.beginPrograms().stream().map(PackCompiler.ComputeProgram::name).toList();
            String deferred1 = compiled.deferredPrograms().stream().filter(p -> p.name().equals("deferred1")).findFirst()
                .orElseThrow().fragmentSource();
            if (count.equals("0")) {
                assertEquals(java.util.List.of("begin"), begin);
                assertFalse(deferred1.contains("traceBlockLight"), "no tracing without block shadows");
            } else {
                assertEquals(java.util.List.of("begin", "begin1", "begin2"), begin, "the light lists for " + count);
                for (String list : java.util.List.of("light_list_img", "light_near_img")) {
                    assertArrayEquals(new int[] {16, 12, 16}, image(compiled, list).size(1920, 1080));
                    assertEquals(ImageFormat.RGBA32UI, image(compiled, list).format());
                }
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
        assertTrue(off.images().images().stream().noneMatch(i -> i.name().startsWith("light_list") || i.name().equals("light_near_img")));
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
