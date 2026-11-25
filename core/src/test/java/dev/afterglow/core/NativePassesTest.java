package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NativePassesTest {
    @Test
    void nothingAskedIsNone() {
        assertEquals(NativePasses.NONE, NativePasses.parse("sun=true\n", Map.of()));
    }

    @Test
    void readsTaauScaleAndSharpness() {
        NativePasses p = NativePasses.parse("""
            afterglow.pass.taau=true
            afterglow.pass.taau.scale=0.67
            afterglow.pass.taau.sharpness=0.5
            """, Map.of());
        assertTrue(p.taau());
        assertEquals(0.67, p.scale());
        assertEquals(0.5, p.sharpness());
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void scaleMayNameAnOptionMacro() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=RENDER_SCALE\n",
            Map.of("RENDER_SCALE", "0.5"));
        assertEquals(0.5, p.scale());
    }

    @Test
    void scaleWithoutTaauIsIgnored() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau.scale=0.5\n", Map.of()).scale());
    }

    @Test
    void unknownScaleIsAWarningAndFullSize() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=0.3\n", Map.of());
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void macroThatIsNotANumberIsAWarning() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=STYLE\n",
            Map.of("STYLE", "fancy"));
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void sharpnessIsClamped() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.sharpness=3\n", Map.of()).sharpness());
    }

    @Test
    void readsABlockVolumeRequest() {
        NativePasses p = NativePasses.parse("afterglow.blockVolume = blocks_img sections_img\n", Map.of());
        assertEquals(java.util.Optional.of(new NativePasses.BlockVolumeRequest("blocks_img", "sections_img")),
            p.blockVolume());
        assertFalse(p.taau(), "a block volume alone asks for no TAAU");
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void aBlockVolumeNeedsTwoNames() {
        NativePasses p = NativePasses.parse("afterglow.blockVolume = blocks_img\n", Map.of());
        assertTrue(p.blockVolume().isEmpty());
        assertEquals(1, p.warnings().size());
        assertTrue(p.warnings().get(0).contains("afterglow.blockVolume"), p.warnings().get(0));
    }

    private static final String SECTIONS =
        "image.sections_img = sections_sampler red_integer r32ui unsigned_int false false 8 4 8\n";

    private static NativePasses checked(String images) throws PackException {
        return NativePasses.parse("afterglow.blockVolume = blocks_img sections_img\n", Map.of())
            .checkedAgainst(ImageDirectives.parse(images));
    }

    private static String blocks(String format, boolean clear, String sizes) {
        return "image.blocks_img = blocks_sampler red_integer " + format + " unsigned_short " + clear + " false "
            + sizes + "\n";
    }

    @Test
    void aBlockVolumeMustMatchItsImages() throws PackException {
        NativePasses good = checked(blocks("r16ui", false, "128 64 128") + SECTIONS);
        assertTrue(good.blockVolume().isPresent());
        assertEquals(List.of(), good.warnings());

        NativePasses odd = checked(blocks("r16ui", false, "120 64 128") + SECTIONS);
        assertTrue(odd.blockVolume().isEmpty());
        assertTrue(odd.warnings().stream().anyMatch(w -> w.contains("multiple of 16")), odd.warnings().toString());

        NativePasses wrongSections = checked(blocks("r16ui", false, "128 64 128")
            + "image.sections_img = sections_sampler red_integer r32ui unsigned_int false false 8 8 8\n");
        assertTrue(wrongSections.blockVolume().isEmpty());
        assertEquals(1, wrongSections.warnings().size());

        NativePasses wrongFormat = checked(blocks("r8ui", false, "128 64 128") + SECTIONS);
        assertTrue(wrongFormat.blockVolume().isEmpty());
        assertEquals(1, wrongFormat.warnings().size());

        NativePasses cleared = checked(blocks("r16ui", true, "128 64 128") + SECTIONS);
        assertTrue(cleared.blockVolume().isEmpty(), "a volume cleared every frame would lose what was filled");

        NativePasses missing = checked(SECTIONS);
        assertTrue(missing.blockVolume().isEmpty());
        assertEquals(1, missing.warnings().size());
    }

    @Test
    void aBlockVolumeWithoutThePacksImagesIsDroppedQuietly() {
        NativePasses p = NativePasses.parse("afterglow.blockVolume = blocks_img sections_img\n", Map.of())
            .checkedAgainst(ImageDirectives.NONE);
        assertTrue(p.blockVolume().isEmpty());
        assertEquals(List.of(), p.warnings(), "the images are warned about on their own");
    }

    private static final String BLOOM = "afterglow.pass.bloom=BLOOM\nafterglow.pass.bloom.levels=BLOOM_LEVELS\n"
        + "afterglow.pass.bloom.output=bloom_img\n";
    private static final String BLOOM_IMAGE =
        "image.bloom_img = bloom_sampler rgba rgba16f half_float false true 0.5 0.5\n";
    private static final String EXPOSURE = "afterglow.pass.exposure=true\nafterglow.pass.exposure.output=exposure_img\n";

    @Test
    void bloomRequestReadsLevelsThroughMacros() {
        NativePasses p = NativePasses.parse(BLOOM, Map.of("BLOOM", "true", "BLOOM_LEVELS", "5"));
        assertEquals(List.of(new NativePasses.PassRequest("bloom", "bloom_img", Map.of("LEVELS", 5))), p.passes());
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void aToggleOptionSwitchesAPass() {
        // A toggle option that is on is a macro with no value; one that is off is no macro at all.
        assertEquals(1, NativePasses.parse(BLOOM, Map.of("BLOOM", "", "BLOOM_LEVELS", "4")).passes().size());
        NativePasses off = NativePasses.parse(BLOOM, Map.of("BLOOM_LEVELS", "4"));
        assertEquals(List.of(), off.passes());
        assertEquals(List.of(), off.warnings(), "a pass that is off is not checked");
    }

    @Test
    void bloomLevelsDefaultToSix() {
        NativePasses p = NativePasses.parse("afterglow.pass.bloom=true\nafterglow.pass.bloom.output=bloom_img\n", Map.of());
        assertEquals(Map.of("LEVELS", 6), p.passes().get(0).constants());
    }

    @Test
    void bloomLevelsOutOfRangeWarnsAndUsesSix() {
        NativePasses p = NativePasses.parse("afterglow.pass.bloom=true\nafterglow.pass.bloom.levels=7\n"
            + "afterglow.pass.bloom.output=bloom_img\n", Map.of());
        assertEquals(Map.of("LEVELS", 6), p.passes().get(0).constants());
        assertEquals(1, p.warnings().size());
        assertTrue(p.warnings().get(0).contains("afterglow.pass.bloom.levels"), p.warnings().get(0));
        assertTrue(p.warnings().get(0).contains("4 5 6"), p.warnings().get(0));
    }

    @Test
    void exposureDimensionFollowsMacros() {
        assertEquals(1, NativePasses.parse(EXPOSURE, Map.of("NETHER", "")).passes().get(0).constants().get("DIMENSION"));
        assertEquals(2, NativePasses.parse(EXPOSURE, Map.of("END", "")).passes().get(0).constants().get("DIMENSION"));
        assertEquals(0, NativePasses.parse(EXPOSURE, Map.of()).passes().get(0).constants().get("DIMENSION"));
    }

    @Test
    void exposureDimensionFollowsTheDimensionLoaded() {
        assertEquals(1, NativePasses.parse(EXPOSURE, Map.of(), "minecraft:the_nether").passes().get(0)
            .constants().get("DIMENSION"));
        assertEquals(2, NativePasses.parse(EXPOSURE, Map.of(), "minecraft:the_end").passes().get(0)
            .constants().get("DIMENSION"));
        assertEquals(0, NativePasses.parse(EXPOSURE, Map.of(), "minecraft:overworld").passes().get(0)
            .constants().get("DIMENSION"));
    }

    @Test
    void missingOutputDropsThePass() {
        NativePasses p = NativePasses.parse("afterglow.pass.bloom=true\n", Map.of());
        assertEquals(List.of(), p.passes());
        assertEquals(1, p.warnings().size());
        assertTrue(p.warnings().get(0).endsWith("; the pass is off"), p.warnings().get(0));
    }

    @Test
    void unknownPassWarns() {
        NativePasses p = NativePasses.parse("afterglow.pass.froxels=true\nafterglow.pass.froxels.size=4\n", Map.of());
        assertEquals(List.of(), p.passes());
        assertEquals(1, p.warnings().size(), "one warning for the pass, not one for each of its lines");
        assertTrue(p.warnings().get(0).contains("froxels"), p.warnings().get(0));
    }

    @Test
    void unknownKeyWarns() {
        NativePasses p = NativePasses.parse(EXPOSURE + "afterglow.pass.exposure.levels=4\n", Map.of());
        assertEquals(1, p.passes().size());
        assertEquals(1, p.warnings().size());
        assertTrue(p.warnings().get(0).contains("afterglow.pass.exposure.levels"), p.warnings().get(0));
    }

    @Test
    void outputMustMatchItsShape() throws PackException {
        String exposureImage = "image.exposure_img = exposure_sampler rgba rgba16f half_float false false 1 1\n";
        NativePasses good = NativePasses.parse(BLOOM + EXPOSURE, Map.of("BLOOM", "", "BLOOM_LEVELS", "6"))
            .checkedAgainst(ImageDirectives.parse(BLOOM_IMAGE + exposureImage));
        assertEquals(2, good.passes().size());
        assertEquals(List.of(), good.warnings());

        NativePasses relative = NativePasses.parse(EXPOSURE, Map.of()).checkedAgainst(ImageDirectives.parse(
            "image.exposure_img = exposure_sampler rgba rgba16f half_float false true 1 1\n"));
        assertEquals(List.of(), relative.passes());
        assertEquals(1, relative.warnings().size());
        assertTrue(relative.warnings().get(0).contains("image.exposure_img"), relative.warnings().get(0));
        assertTrue(relative.warnings().get(0).endsWith("; the pass is off"), relative.warnings().get(0));

        NativePasses big = NativePasses.parse(EXPOSURE, Map.of()).checkedAgainst(ImageDirectives.parse(
            "image.exposure_img = exposure_sampler rgba rgba16f half_float false false 2 2\n"));
        assertEquals(List.of(), big.passes());

        NativePasses rgba8 = NativePasses.parse(BLOOM, Map.of("BLOOM", "", "BLOOM_LEVELS", "6")).checkedAgainst(
            ImageDirectives.parse("image.bloom_img = bloom_sampler rgba rgba8 unsigned_byte false true 0.5 0.5\n"));
        assertEquals(List.of(), rgba8.passes());
        assertEquals(1, rgba8.warnings().size());

        NativePasses missing = NativePasses.parse(EXPOSURE, Map.of()).checkedAgainst(ImageDirectives.parse(BLOOM_IMAGE));
        assertEquals(List.of(), missing.passes());
        assertTrue(missing.warnings().get(0).contains("image.exposure_img"), missing.warnings().get(0));
    }

    @Test
    void passesWithoutThePacksImagesAreDroppedQuietly() {
        NativePasses p = NativePasses.parse(EXPOSURE, Map.of()).checkedAgainst(ImageDirectives.NONE);
        assertEquals(List.of(), p.passes());
        assertEquals(List.of(), p.warnings(), "the images are warned about on their own");
    }

    @Test
    void taauStillParses() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=0.5\n" + BLOOM,
            Map.of("BLOOM", "", "BLOOM_LEVELS", "4"));
        assertTrue(p.taau());
        assertEquals(0.5, p.scale());
        assertEquals(List.of(new NativePasses.PassRequest("bloom", "bloom_img", Map.of("LEVELS", 4))), p.passes());
        assertEquals(List.of(), p.warnings());
    }

    static final String CLOUD_GROUND = "afterglow.pass.cloudground=true\n"
        + "afterglow.pass.cloudground.output=cloud_smooth_img\n"
        + "afterglow.pass.cloudground.ground=cloud_ground_img\n"
        + "afterglow.pass.cloudground.held=cloud_held_img\n"
        + "afterglow.pass.cloudground.view=cloud_view_img\n";
    static final String CLOUD_GROUND_IMAGES =
        "image.cloud_ground_img = cloud_ground_sampler red_integer r32ui unsigned_int true false 128 128\n"
        + "image.cloud_held_img = cloud_held_sampler rgba rgba32f float false false 128 128\n"
        + "image.cloud_view_img = cloud_view_sampler red_integer r32ui unsigned_int false false 128 128\n"
        + "image.cloud_smooth_img = cloud_smooth_sampler red r32f float false false 128 128\n";

    @Test
    void cloudGroundReadsItsImages() throws PackException {
        NativePasses p = NativePasses.parse(CLOUD_GROUND, Map.of())
            .checkedAgainst(ImageDirectives.parse(CLOUD_GROUND_IMAGES));
        assertEquals(List.of(new NativePasses.PassRequest("cloudground", "cloud_smooth_img", Map.of(),
            Map.of("ground", "cloud_ground_img", "held", "cloud_held_img", "view", "cloud_view_img"))), p.passes());
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void cloudGroundRunsAfterTheShadowPassAndTheOthersBeforeFinal() {
        assertEquals(PassCatalog.Stage.SHADOW, PassCatalog.stage("cloudground"));
        assertEquals(PassCatalog.Stage.FINAL, PassCatalog.stage("bloom"));
        assertEquals(PassCatalog.Stage.FINAL, PassCatalog.stage("exposure"));
    }

    @Test
    void cloudGroundWithoutAnInputIsOff() {
        NativePasses p = NativePasses.parse(CLOUD_GROUND.replace("afterglow.pass.cloudground.view=cloud_view_img\n", ""),
            Map.of());
        assertEquals(List.of(), p.passes());
        assertEquals(1, p.warnings().size());
        assertTrue(p.warnings().get(0).contains("afterglow.pass.cloudground.view"), p.warnings().get(0));
    }

    @Test
    void cloudGroundImagesMustHaveTheirShapes() throws PackException {
        String[][] wrong = {
            {"cloud_smooth_sampler red r32f float false false 128 128", "cloud_smooth_sampler red r32f float false false 64 64"},
            {"cloud_held_sampler rgba rgba32f float false false", "cloud_held_sampler rgba rgba32f float true false"},
            {"cloud_view_sampler red_integer r32ui unsigned_int false", "cloud_view_sampler red_integer r32ui unsigned_int true"},
            {"cloud_ground_sampler red_integer r32ui unsigned_int", "cloud_ground_sampler red r32f float"},
        };
        for (String[] w : wrong) {
            NativePasses p = NativePasses.parse(CLOUD_GROUND, Map.of())
                .checkedAgainst(ImageDirectives.parse(CLOUD_GROUND_IMAGES.replace(w[0], w[1])));
            assertEquals(List.of(), p.passes(), w[1]);
            assertEquals(1, p.warnings().size(), w[1] + ": " + p.warnings());
        }
        NativePasses missing = NativePasses.parse(CLOUD_GROUND, Map.of()).checkedAgainst(ImageDirectives.parse(
            CLOUD_GROUND_IMAGES.replace("image.cloud_held_img", "image.other_img")));
        assertEquals(List.of(), missing.passes());
        assertTrue(missing.warnings().get(0).contains("image.cloud_held_img"), missing.warnings().get(0));
    }

    @Test
    void cloudGroundHasNoDimensionConstant() {
        assertEquals(Map.of(), NativePasses.parse(CLOUD_GROUND, Map.of(), "minecraft:the_nether").passes().get(0)
            .constants());
    }

    static final String CLOUD_MARCH = """
        afterglow.pass.cloudmarch=true
        afterglow.pass.cloudmarch.before=deferred1
        afterglow.pass.cloudmarch.output=cloud_raw_img
        afterglow.pass.cloudmarch.rawd=cloud_rawd_img
        afterglow.pass.cloudmarch.hist0=cloud_hist0_img
        afterglow.pass.cloudmarch.hist1=cloud_hist1_img
        afterglow.pass.cloudmarch.histd0=cloud_histd0_img
        afterglow.pass.cloudmarch.histd1=cloud_histd1_img
        afterglow.pass.cloudmarch.noise=cloud_noise_img
        afterglow.pass.cloudmarch.smooth=cloud_smooth_img
        afterglow.pass.cloudmarch.held=cloud_held_img
        afterglow.pass.cloudmarch.clusters=cloud_cluster_now_img
        afterglow.pass.cloudmarch.resolution=CLOUD_RESOLUTION
        afterglow.pass.cloudmarch.quality=CLOUD_QUALITY
        afterglow.pass.cloudmarch.distance=CUMULUS_DISTANCE
        afterglow.pass.cloudmarch.horizon=FAR_HORIZON
        """;
    static final Map<String, String> CLOUD_MARCH_INPUTS = Map.of("rawd", "cloud_rawd_img", "hist0", "cloud_hist0_img",
        "hist1", "cloud_hist1_img", "histd0", "cloud_histd0_img", "histd1", "cloud_histd1_img",
        "noise", "cloud_noise_img", "smooth", "cloud_smooth_img", "held", "cloud_held_img",
        "clusters", "cloud_cluster_now_img");

    /** The built-in pack's cloud images at a scale (0.25, 0.5 or 1.0 of the screen). */
    static String cloudMarchImages(String scale) {
        String s = scale + " " + scale;
        return "image.cloud_raw_img = cloud_raw_sampler rgba rgba16f half_float false true " + s + "\n"
            + "image.cloud_rawd_img = cloud_rawd_sampler red r32f float false true " + s + "\n"
            + "image.cloud_hist0_img = cloud_hist0_sampler rgba rgba16f half_float false true " + s + "\n"
            + "image.cloud_hist1_img = cloud_hist1_sampler rgba rgba16f half_float false true " + s + "\n"
            + "image.cloud_histd0_img = cloud_histd0_sampler red r32f float false true " + s + "\n"
            + "image.cloud_histd1_img = cloud_histd1_sampler red r32f float false true " + s + "\n"
            + "image.cloud_noise_img = cloud_noise_sampler rgba rgba8 unsigned_byte false false 129 129 129\n"
            + "image.cloud_smooth_img = cloud_smooth_sampler red r32f float false false 128 128\n"
            + "image.cloud_held_img = cloud_held_sampler rgba rgba32f float false false 128 128\n"
            + "image.cloud_cluster_now_img = cloud_cluster_now_sampler rgba rgba16f half_float false false 64 64\n";
    }

    static final Map<String, String> CLOUD_MACROS = Map.of("CLOUD_RESOLUTION", "1", "CLOUD_QUALITY", "3",
        "CUMULUS_DISTANCE", "6000", "FAR_HORIZON", "");

    @Test
    void cloudMarchIsParsedWithItsInputsConstantsAndProgram() throws PackException {
        NativePasses p = NativePasses.parse(CLOUD_MARCH, CLOUD_MACROS)
            .checkedAgainst(ImageDirectives.parse(cloudMarchImages("0.25")));
        assertEquals(List.of(new NativePasses.PassRequest("cloudmarch", "cloud_raw_img",
            Map.of("RESOLUTION", 1, "QUALITY", 3, "DISTANCE", 6000, "HORIZON", 1), CLOUD_MARCH_INPUTS, "deferred1")),
            p.passes());
        assertEquals(List.of(), p.warnings());
        assertEquals(PassCatalog.Stage.BEFORE_PROGRAM, PassCatalog.stage("cloudmarch"));
    }

    @Test
    void cloudMarchConstantsDefaultWhenOutOfRange() {
        NativePasses p = NativePasses.parse(CLOUD_MARCH, Map.of("CLOUD_RESOLUTION", "5", "CLOUD_QUALITY", "7",
            "CUMULUS_DISTANCE", "5000"));
        assertEquals(Map.of("RESOLUTION", 2, "QUALITY", 2, "DISTANCE", 12000, "HORIZON", 0), p.passes().get(0).constants());
        assertEquals(3, p.warnings().size(), p.warnings().toString());
        assertTrue(p.warnings().get(1).contains("cloudmarch.quality CLOUD_QUALITY is not one of 1 2 3 4; it is 2"), p.warnings().toString());
    }

    @Test
    void cloudMarchReadsTheClusters() {
        NativePasses p = NativePasses.parse(CLOUD_MARCH.replace("afterglow.pass.cloudmarch.clusters=cloud_cluster_now_img\n",
            ""), CLOUD_MACROS);
        assertEquals(List.of(), p.passes());
        assertEquals(List.of("afterglow.pass.cloudmarch.clusters is missing: it names an image the pass reads; "
            + "the pass is off"), p.warnings());
    }

    @Test
    void cloudMarchClustersMustBeTheKeepersShape() throws PackException {
        NativePasses p = NativePasses.parse(CLOUD_MARCH, CLOUD_MACROS).checkedAgainst(ImageDirectives.parse(
            cloudMarchImages("0.25").replace("half_float false false 64 64", "half_float false false 32 32")));
        assertEquals(List.of(), p.passes());
        assertTrue(p.warnings().stream().anyMatch(w -> w.contains("clusters") && w.contains("must be a 2D rgba16f image of 64 64")),
            p.warnings().toString());
    }

    @Test
    void cloudMarchHorizonFollowsItsOption() {
        java.util.function.Function<Map<String, String>, Integer> horizon = macros ->
            NativePasses.parse(CLOUD_MARCH, macros).passes().get(0).constants().get("HORIZON");
        assertEquals(1, horizon.apply(CLOUD_MACROS), "Far Horizon on");
        Map<String, String> off = new java.util.HashMap<>(CLOUD_MACROS);
        off.remove("FAR_HORIZON");
        assertEquals(0, horizon.apply(off), "Far Horizon off");
        assertEquals(1, NativePasses.parse(CLOUD_MARCH.replace("horizon=FAR_HORIZON", "horizon=true"), off).passes()
            .get(0).constants().get("HORIZON"), "true");
        assertEquals(0, NativePasses.parse(CLOUD_MARCH.replace("afterglow.pass.cloudmarch.horizon=FAR_HORIZON\n", ""),
            CLOUD_MACROS).passes().get(0).constants().get("HORIZON"), "no line: no far surface");
    }

    @Test
    void cloudMarchWithoutBeforeIsOff() {
        NativePasses p = NativePasses.parse(CLOUD_MARCH.replace("afterglow.pass.cloudmarch.before=deferred1\n", ""),
            CLOUD_MACROS);
        assertEquals(List.of(), p.passes());
        assertEquals(List.of("afterglow.pass.cloudmarch.before is missing: it names the program the pass runs before; "
            + "the pass is off"), p.warnings());
    }

    @Test
    void cloudMarchIsDroppedOutsideTheOverworld() {
        for (String dimension : List.of("minecraft:the_nether", "minecraft:the_end")) {
            NativePasses p = NativePasses.parse(CLOUD_MARCH, CLOUD_MACROS, dimension);
            assertEquals(List.of(), p.passes(), dimension);
            assertEquals(List.of(), p.warnings(), dimension);
        }
        Map<String, String> nether = new java.util.HashMap<>(CLOUD_MACROS);
        nether.put("NETHER", "");
        assertEquals(List.of(), NativePasses.parse(CLOUD_MARCH, nether).passes());
    }

    @Test
    void cloudMarchImagesMustHaveTheirShapes() throws PackException {
        String good = cloudMarchImages("0.25");
        String[][] wrong = {
            {"cloud_raw_sampler rgba rgba16f", "cloud_raw_sampler rgba rgba8"},
            {"cloud_hist1_sampler rgba rgba16f half_float false true 0.25 0.25", "cloud_hist1_sampler rgba rgba16f half_float true true 0.25 0.25"},
            {"cloud_histd0_sampler red r32f float false true 0.25 0.25", "cloud_histd0_sampler red r32f float false true 0.5 0.5"},
            {"cloud_rawd_sampler red r32f float false true", "cloud_rawd_sampler rgba rgba16f half_float false true"},
            {"cloud_noise_sampler rgba rgba8 unsigned_byte false false 129 129 129", "cloud_noise_sampler rgba rgba8 unsigned_byte false false 128 128 128"},
            {"cloud_noise_sampler rgba rgba8 unsigned_byte false", "cloud_noise_sampler rgba rgba8 unsigned_byte true"},
            {"cloud_smooth_sampler red r32f float false false 128 128", "cloud_smooth_sampler red r32f float false false 64 64"},
            {"cloud_held_sampler rgba rgba32f float false", "cloud_held_sampler rgba rgba32f float true"},
            {"cloud_held_sampler rgba rgba32f", "cloud_held_sampler rgba rgba16f"},
            {"cloud_raw_sampler rgba rgba16f half_float false true 0.25 0.25", "cloud_raw_sampler rgba rgba16f half_float false false 64 64"},
        };
        for (String[] w : wrong) {
            assertTrue(good.contains(w[0]), w[0]);
            NativePasses p = NativePasses.parse(CLOUD_MARCH, CLOUD_MACROS)
                .checkedAgainst(ImageDirectives.parse(good.replace(w[0], w[1])));
            assertEquals(List.of(), p.passes(), w[1]);
            assertEquals(1, p.warnings().size(), w[1] + ": " + p.warnings());
        }
        // Half-scale images under Cloud Resolution 1 (a quarter): refused.
        NativePasses half = NativePasses.parse(CLOUD_MARCH, CLOUD_MACROS)
            .checkedAgainst(ImageDirectives.parse(cloudMarchImages("0.5")));
        assertEquals(List.of(), half.passes());
        assertTrue(half.warnings().get(0).contains("0.25"), half.warnings().toString());
    }
}
