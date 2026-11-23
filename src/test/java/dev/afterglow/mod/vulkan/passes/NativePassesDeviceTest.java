package dev.afterglow.mod.vulkan.passes;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16A16_SFLOAT;

import dev.afterglow.core.NativePasses.PassRequest;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PassFrame;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The built passes, run for real: the SPIR-V the build made, through the host the mod uses, on whatever Vulkan
 * device this machine has (a software one will do). Skipped where there is none, unless the build was run with
 * -PrequireVulkan (CI), which then also requires the validation layer. With the validation layer installed, any
 * validation error fails the test that caused it.
 */
class NativePassesDeviceTest {
    static VulkanHarness vulkan;
    static final Path PASSES = Path.of(System.getProperty("afterglow.passes", "build/passes"));
    static final PassAssets ASSETS = path -> {
        Path file = PASSES.resolve(path);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    };

    @BeforeAll
    static void open() {
        vulkan = VulkanHarness.open();
        if (Boolean.getBoolean("afterglow.requireVulkan")) {
            assertNotNull(vulkan, "-PrequireVulkan is set but this machine has no Vulkan device with push descriptors");
            assertTrue(vulkan.validating, "-PrequireVulkan is set but the Vulkan validation layer is not installed");
        }
        assumeTrue(vulkan != null, "this machine has no Vulkan device with push descriptors");
        System.out.println("Native pass tests: validation layer " + (vulkan.validating ? "on" : "not installed")
            + ", device capabilities " + vulkan.capabilities);
    }

    @AfterAll
    static void close() {
        if (vulkan != null) {
            vulkan.close();
        }
    }

    @AfterEach
    void noValidationErrors() {
        if (vulkan != null) {
            List<String> errors = List.copyOf(vulkan.validationErrors);
            vulkan.validationErrors.clear();
            assertEquals(List.of(), errors);
        }
    }

    /** The pack's images a pass writes, as the tests make them. */
    static final class Outputs implements PassOutputs {
        final Map<String, PassImage> images = new HashMap<>();

        @Override
        public long image(String name) {
            return images.containsKey(name) ? images.get(name).image() : 0;
        }

        @Override
        public long view(String name) {
            return images.containsKey(name) ? images.get(name).view() : 0;
        }

        @Override
        public int[] size(String name) {
            return images.containsKey(name) ? new int[] {images.get(name).width(), images.get(name).height()} : null;
        }
    }

    static final SpirvPasses.Factory FACTORY = (request, host, outputs) -> switch (request.name()) {
        case "bloom" -> new BloomPass(request, host, outputs);
        case "exposure" -> new ExposurePass(request, host, outputs, line -> { });
        default -> throw new PackException("no pass " + request.name(), null, 0);
    };

    /** A picture of one colour, with some texels set apart: each of spots is {x, y, r, g, b}. */
    static float[] picture(int width, int height, float grey, float[]... spots) {
        float[] rgba = new float[width * height * 4];
        for (int i = 0; i < width * height; i++) {
            rgba[i * 4] = grey;
            rgba[i * 4 + 1] = grey;
            rgba[i * 4 + 2] = grey;
            rgba[i * 4 + 3] = 1f;
        }
        for (float[] spot : spots) {
            int at = ((int) spot[1] * width + (int) spot[0]) * 4;
            rgba[at] = spot[2];
            rgba[at + 1] = spot[3];
            rgba[at + 2] = spot[4];
        }
        return rgba;
    }

    /** The frame block: the render's size, the pack's exposure settings, and a frame time. */
    static PassBuffer frame(int width, int height, float[] exposureMix, float darken, float frameTime, float sunHeight,
                            float twilight) throws PackException {
        PassBuffer buffer = new PassBuffer(vulkan.passDevice(Set.of()), "frame", PassFrame.SIZE, false, true);
        ByteBuffer data = buffer.mapped();
        data.putFloat(0, width).putFloat(4, height).putFloat(8, 1f / width).putFloat(12, 1f / height);
        for (int i = 0; i < 4; i++) {
            data.putFloat(PassFrame.OFFSETS.get("exposureMix") + i * 4, exposureMix[i]);
        }
        data.putFloat(PassFrame.OFFSETS.get("frameTime"), frameTime);
        data.putFloat(PassFrame.OFFSETS.get("exposureDarken"), darken);
        data.putFloat(PassFrame.OFFSETS.get("sunHeight"), sunHeight);
        data.putFloat(PassFrame.OFFSETS.get("twilight"), twilight);
        buffer.flush();
        return buffer;
    }

    /** Runs the requests once over a picture and gives the host back, for looking at what it made. */
    static SpirvPasses runOnce(Set<String> caps, List<PassRequest> requests, Outputs outputs, PassImage picture,
                               PassBuffer frame, int frames) throws PackException {
        SpirvPasses host = SpirvPasses.create(vulkan.passDevice(caps), ASSETS, requests, outputs, FACTORY);
        assertEquals(List.of(), host.failures());
        for (int i = 0; i < frames; i++) {
            vulkan.run(commands -> {
                host.allocate(commands, picture.width(), picture.height());
                host.dispatchAll(new NativePass.Context(commands,
                    new Descriptor.Sampled(picture.view(), host.linearSampler()), frame.buffer(), picture.width(),
                    picture.height()), NativePass.Timer.NONE);
            });
        }
        assertEquals(List.of(), host.failures());
        return host;
    }

    static PassImage blank(String name, int width, int height) throws PackException {
        PassImage[] image = new PassImage[1];
        vulkan.run(commands -> image[0] = new PassImage(vulkan.passDevice(Set.of()), commands, name,
            VK_FORMAT_R16G16B16A16_SFLOAT, width, height));
        return image[0];
    }

    static float[] bloom(int width, int height, int levels, float[] rgba, int frames) throws PackException {
        Outputs outputs = new Outputs();
        outputs.images.put("bloom_img", blank("bloom_img", Math.max(1, (width + 1) / 2), Math.max(1, (height + 1) / 2)));
        PassImage picture = vulkan.image("picture", width, height, rgba);
        PassBuffer frame = frame(width, height, new float[] {1, 1, 2, 0}, 2f, 0.016f, 1f, 0f);
        SpirvPasses host = runOnce(vulkan.capabilities, List.of(new PassRequest("bloom", "bloom_img",
            Map.of("LEVELS", levels))), outputs, picture, frame, frames);
        float[] result = vulkan.read(outputs.images.get("bloom_img"));
        host.close();
        picture.close();
        frame.close();
        outputs.images.values().forEach(PassImage::close);
        return result;
    }

    static void assertAllFinite(float[] values) {
        for (int i = 0; i < values.length; i++) {
            assertTrue(Float.isFinite(values[i]), "value " + i + " is " + values[i]);
        }
    }

    static float red(float[] rgba, int width, int x, int y) {
        return rgba[(y * width + x) * 4];
    }

    @Test
    void bloomSpreadsABrightSpotAndNothingElse() throws PackException {
        float[] picture = picture(64, 36, 0.2f);
        for (int y = 16; y < 20; y++) {
            for (int x = 30; x < 34; x++) {
                int at = (y * 64 + x) * 4;
                picture[at] = picture[at + 1] = picture[at + 2] = 20f;
            }
        }
        float[] bloom = bloom(64, 36, 4, picture, 1);
        assertAllFinite(bloom);
        float centre = red(bloom, 32, 16, 9);
        assertTrue(centre > 0.05f, "the bright spot blooms: " + centre);
        assertTrue(red(bloom, 32, 12, 9) > 0f, "and spreads sideways");
        assertTrue(red(bloom, 32, 12, 9) < centre, "falling off away from it");
        assertEquals(red(bloom, 32, 12, 9), red(bloom, 32, 19, 9), centre * 0.15f, "alike on both sides");

        float[] dull = bloom(64, 36, 4, picture(64, 36, 0.2f), 1);
        for (float v : Arrays.copyOf(dull, dull.length)) {
            assertTrue(v == 0f || v == 1f, "a picture below the threshold blooms nothing: " + v);
        }
    }

    @Test
    void bloomIsReplacedEachFrameNotAddedTo() throws PackException {
        float[] picture = picture(64, 36, 0.2f, new float[] {32, 18, 30f, 30f, 30f});
        assertArrayEquals(bloom(64, 36, 5, picture, 1), bloom(64, 36, 5, picture, 3), 1e-4f);
    }

    @Test
    void bloomAtSizesThatDoNotDivide() throws PackException {
        for (int[] size : new int[][] {{853, 479}, {3, 1}, {1, 1}, {17, 255}}) {
            float[] picture = picture(size[0], size[1], 5f);
            float[] bloom = bloom(size[0], size[1], 6, picture, 1);
            assertAllFinite(bloom);
            int width = Math.max(1, (size[0] + 1) / 2);
            int height = Math.max(1, (size[1] + 1) / 2);
            // A picture that is bright all over blooms all over: the last column and row are written too.
            float middle = red(bloom, width, width / 2, height / 2);
            assertTrue(middle > 0.5f, size[0] + "x" + size[1] + " middle " + middle);
            assertEquals(middle, red(bloom, width, width - 1, height - 1), middle * 0.05f, size[0] + "x" + size[1] + " corner");
            assertEquals(middle, red(bloom, width, 0, 0), middle * 0.05f, size[0] + "x" + size[1] + " first texel");
        }
    }

    @Test
    void aBrokenPixelDoesNotSpreadThroughBloom() throws PackException {
        float[] bloom = bloom(64, 36, 6, picture(64, 36, 3f, new float[] {20, 10, Float.NaN, 1f, 1f},
            new float[] {40, 20, Float.POSITIVE_INFINITY, 1f, 1f}, new float[] {5, 30, -50f, -50f, -50f}), 1);
        assertAllFinite(bloom);
        for (int i = 0; i < bloom.length; i += 4) {
            assertTrue(bloom[i] >= 0f && bloom[i] < 10f, "texel " + i / 4 + " is " + bloom[i]);
        }
    }

    /** The exposure image after the pass ran over a picture: {exposure, adapted}; bins as the histogram left them. */
    record Metered(float exposure, float adapted, int[] bins, String variant) {}

    static Metered meter(Set<String> caps, int width, int height, float[] rgba, int dimension, float[] mix,
                         float sunHeight, float twilight, int frames) throws PackException {
        Outputs outputs = new Outputs();
        outputs.images.put("exposure_img", blank("exposure_img", 1, 1));
        PassImage picture = vulkan.image("picture", width, height, rgba);
        PassBuffer frame = frame(width, height, mix, 2f, 0.05f, sunHeight, twilight);
        Outputs kept = outputs;
        ExposurePass[] pass = new ExposurePass[1];
        SpirvPasses host = SpirvPasses.create(vulkan.passDevice(caps), ASSETS,
            List.of(new PassRequest("exposure", "exposure_img", Map.of("DIMENSION", dimension))), kept,
            (request, h, o) -> pass[0] = new ExposurePass(request, h, o, line -> { }));
        assertEquals(List.of(), host.failures());
        for (int i = 0; i < frames; i++) {
            vulkan.run(commands -> host.dispatchAll(new NativePass.Context(commands,
                new Descriptor.Sampled(picture.view(), host.linearSampler()), frame.buffer(), width, height),
                NativePass.Timer.NONE));
        }
        assertEquals(List.of(), host.failures());
        float[] texel = vulkan.read(outputs.images.get("exposure_img"));
        Metered metered = new Metered(texel[0], texel[1], vulkan.read(pass[0].bins()), pass[0].variant());
        host.close();
        picture.close();
        frame.close();
        outputs.images.values().forEach(PassImage::close);
        return metered;
    }

    static final float[] WHOLE = {1f, 1f, 2f, 0f};
    static final float LOG2_KEY = (float) (Math.log(0.09) / Math.log(2.0));

    static float log2(float x) {
        return (float) (Math.log(x) / Math.log(2.0));
    }

    @Test
    void theHistogramCountsEveryBlockOnce() throws PackException {
        // Luminance 2^(k + 0.25): well inside a bin, so the device's log2 cannot tip it into the next one.
        float dark = (float) Math.pow(2.0, -6.75);
        float bright = (float) Math.pow(2.0, -0.75);
        int width = 64;
        int height = 32;
        float[] picture = picture(width, height, dark);
        for (int y = 0; y < height; y++) {
            for (int x = width / 2; x < width; x++) {
                int at = (y * width + x) * 4;
                picture[at] = picture[at + 1] = picture[at + 2] = bright;
            }
        }
        Metered metered = meter(Set.of(), width, height, picture, 0, WHOLE, 1f, 0f, 1);
        int blocks = (width / 4) * (height / 4) / 2;
        int darkBin = (int) ((-6.75f + 14f) * 2f);
        int brightBin = (int) ((-0.75f + 14f) * 2f);
        for (int bin = 0; bin < 36; bin++) {
            int weight = metered.bins()[2 * bin];
            int sum = metered.bins()[2 * bin + 1];
            if (bin == darkBin) {
                assertEquals(blocks * 256, weight, "dark weight");
                assertEquals(blocks * (int) Math.round((-6.75 + 20.0) * 256.0), sum, blocks, "dark sum");
            } else if (bin == brightBin) {
                assertEquals(blocks * 256, weight, "bright weight");
                assertEquals(blocks * (int) Math.round((-0.75 + 20.0) * 256.0), sum, blocks, "bright sum");
            } else {
                assertEquals(0, weight, "bin " + bin);
                assertEquals(0, sum, "bin " + bin);
            }
        }
    }

    /** A picture with something in most bins and no pattern a subgroup could line up with. */
    static float[] noisy(int width, int height) {
        float[] picture = new float[width * height * 4];
        java.util.Random random = new java.util.Random(7);
        for (int i = 0; i < width * height; i++) {
            float value = (float) Math.pow(2.0, random.nextDouble() * 16.0 - 12.0);
            picture[i * 4] = value;
            picture[i * 4 + 1] = value * (0.5f + random.nextFloat());
            picture[i * 4 + 2] = value * random.nextFloat();
            picture[i * 4 + 3] = 1f;
        }
        return picture;
    }

    @Test
    void theSubgroupBuildCountsExactlyAsTheBaseBuild() throws PackException {
        assumeTrue(vulkan.capabilities.containsAll(List.of("GroupNonUniform", "GroupNonUniformArithmetic",
            "GroupNonUniformBallot")), "this device has no subgroup arithmetic: " + vulkan.capabilities);
        for (float metering : new float[] {0f, 1f, 2f}) {
            float[] mix = {1f, 1f, 2f, metering};
            float[] picture = noisy(853, 479);
            Metered base = meter(Set.of(), 853, 479, picture, 0, mix, 1f, 0f, 1);
            Metered subgroup = meter(vulkan.capabilities, 853, 479, picture, 0, mix, 1f, 0f, 1);
            assertEquals("", base.variant());
            assertEquals("subgroup", subgroup.variant());
            assertArrayEquals(base.bins(), subgroup.bins(), "metering " + metering);
            assertEquals(base.exposure(), subgroup.exposure(), "metering " + metering);
            long weight = 0;
            for (int bin = 0; bin < 36; bin++) {
                weight += base.bins()[2 * bin];
            }
            assertTrue(weight > 0, "something was counted with metering " + metering);
        }
    }

    /** The GLSL copy of the histogram (src/passfixtures/histogram.comp) counts exactly as the Slang one. */
    @Test
    void theGlslHistogramCountsExactlyAsTheSlangOne() throws PackException {
        Path fixtures = Path.of(System.getProperty("afterglow.passfixtures", "build/passfixtures"));
        PassAssets withGlsl = path -> switch (path) {
            case "index.json" -> new String(ASSETS.read(path), java.nio.charset.StandardCharsets.UTF_8)
                .replace("\"subgroup\"", "\"glsl\", \"subgroup\"").getBytes();
            case "exposure/histogram.glsl.spv" -> Files.readAllBytes(fixtures.resolve("histogram/main.spv"));
            case "exposure/histogram.glsl.json" -> Files.readAllBytes(fixtures.resolve("histogram/main.json"));
            default -> ASSETS.read(path);
        };
        for (float metering : new float[] {0f, 1f, 2f}) {
            float[] mix = {1f, 1f, 2f, metering};
            float[] picture = noisy(853, 479);
            picture[4 * 1000] = Float.NaN;
            Metered slang = meter(Set.of(), 853, 479, picture, 0, mix, 1f, 0f, 1);
            Outputs outputs = new Outputs();
            outputs.images.put("exposure_img", blank("exposure_img", 1, 1));
            PassImage image = vulkan.image("picture", 853, 479, picture);
            PassBuffer frame = frame(853, 479, mix, 2f, 0.05f, 1f, 0f);
            ExposurePass[] pass = new ExposurePass[1];
            SpirvPasses host = SpirvPasses.create(vulkan.passDevice(vulkan.capabilities), withGlsl,
                List.of(new PassRequest("exposure", "exposure_img", Map.of("DIMENSION", 0))), outputs,
                (request, h, o) -> pass[0] = new ExposurePass(request, h, o, line -> { }, "glsl"));
            assertEquals(List.of(), host.failures());
            assertEquals("glsl", pass[0].variant());
            vulkan.run(commands -> host.dispatchAll(new NativePass.Context(commands,
                new Descriptor.Sampled(image.view(), host.linearSampler()), frame.buffer(), 853, 479),
                NativePass.Timer.NONE));
            assertArrayEquals(slang.bins(), vulkan.read(pass[0].bins()), "metering " + metering);
            assertEquals(slang.exposure(), vulkan.read(outputs.images.get("exposure_img"))[0], "metering " + metering);
            host.close();
            image.close();
            frame.close();
            outputs.images.values().forEach(PassImage::close);
        }
    }

    @Test
    void exposureBringsAnEvenPictureToTheKey() throws PackException {
        // Half the key's brightness: one stop up, so an exposure of 2. No history on the first frame.
        Metered first = meter(vulkan.capabilities, 128, 72, picture(128, 72, 0.045f), 0, WHOLE, 1f, 0f, 1);
        assertEquals(2f, first.exposure(), 0.02f);
        assertEquals(log2(0.045f), first.adapted(), 0.02f);
        // With history it eases, and an unchanged picture keeps it where it is.
        Metered later = meter(vulkan.capabilities, 128, 72, picture(128, 72, 0.045f), 0, WHOLE, 1f, 0f, 4);
        assertEquals(2f, later.exposure(), 0.02f);
        assertEquals(log2(0.045f), later.adapted(), 0.02f);
    }

    @Test
    void exposureIsHeldWithinItsLimits() throws PackException {
        // Very dark: asks for far more than the two stops exposureMix.z allows.
        assertEquals(4f, meter(vulkan.capabilities, 64, 36, picture(64, 36, 0.0005f), 0, WHOLE, 1f, 0f, 1).exposure(), 0.04f);
        // Very bright: no more than exposureDarken (2 stops) down.
        assertEquals(0.25f, meter(vulkan.capabilities, 64, 36, picture(64, 36, 1.9f), 0, WHOLE, 1f, 0f, 1).exposure(), 0.01f);
    }

    @Test
    void theDimensionConstantReachesThePass() throws PackException {
        float[] dark = picture(64, 36, 0.0005f);
        float overworld = meter(vulkan.capabilities, 64, 36, dark, 0, WHOLE, 1f, 0f, 1).exposure();
        float nether = meter(vulkan.capabilities, 64, 36, dark, 1, WHOLE, 1f, 0f, 1).exposure();
        float end = meter(vulkan.capabilities, 64, 36, dark, 2, WHOLE, 1f, 0f, 1).exposure();
        assertEquals(4f, overworld, 0.04f);
        assertEquals((float) Math.pow(2.0, 2.6), nether, 0.06f, "the Nether may be lifted 0.6 of a stop more");
        assertEquals(nether, end, 1e-4f);
    }

    @Test
    void theGoldenHourLiftsTheOverworldOnly() throws PackException {
        float[] even = picture(64, 36, 0.09f);
        float noon = meter(vulkan.capabilities, 64, 36, even, 0, WHOLE, 1f, 1f, 1).exposure();
        float golden = meter(vulkan.capabilities, 64, 36, even, 0, WHOLE, 0.05f, 1f, 1).exposure();
        float netherGolden = meter(vulkan.capabilities, 64, 36, even, 1, WHOLE, 0.05f, 1f, 1).exposure();
        assertEquals(1f, noon, 0.01f);
        assertEquals((float) Math.pow(2.0, 0.4), golden, 0.02f);
        assertEquals(1f, netherGolden, 0.01f);
    }

    @Test
    void exposureEasesTowardANewPicture() throws PackException {
        // One frame at the dark picture's exposure, then judged again a frame later: between the two, not there yet.
        Outputs outputs = new Outputs();
        outputs.images.put("exposure_img", blank("exposure_img", 1, 1));
        PassImage dark = vulkan.image("dark", 64, 36, picture(64, 36, 0.0225f));
        PassImage bright = vulkan.image("bright", 64, 36, picture(64, 36, 0.36f));
        PassBuffer frame = frame(64, 36, WHOLE, 2f, 0.05f, 1f, 0f);
        SpirvPasses host = SpirvPasses.create(vulkan.passDevice(vulkan.capabilities), ASSETS,
            List.of(new PassRequest("exposure", "exposure_img", Map.of("DIMENSION", 0))), outputs, FACTORY);
        for (PassImage picture : new PassImage[] {dark, bright}) {
            vulkan.run(commands -> host.dispatchAll(new NativePass.Context(commands,
                new Descriptor.Sampled(picture.view(), host.linearSampler()), frame.buffer(), 64, 36),
                NativePass.Timer.NONE));
        }
        float exposure = vulkan.read(outputs.images.get("exposure_img"))[0];
        // From +2 stops toward -2: darkening at a rate of 2.5 a second for 0.05 s moves 1 - exp(-0.125) of the way.
        double expected = Math.pow(2.0, 2.0 + (-2.0 - 2.0) * (1.0 - Math.exp(-0.05 * 2.5)));
        assertEquals((float) expected, exposure, 0.05f);
        host.close();
        dark.close();
        bright.close();
        frame.close();
        outputs.images.values().forEach(PassImage::close);
    }

    @Test
    void aBrokenPixelDoesNotMoveTheExposure() throws PackException {
        float[] clean = picture(128, 72, 0.045f);
        float[] broken = picture(128, 72, 0.045f, new float[] {64, 36, Float.NaN, Float.NaN, Float.NaN},
            new float[] {10, 10, Float.POSITIVE_INFINITY, 1f, 1f}, new float[] {100, 60, Float.NaN, 0f, 0f});
        Metered expected = meter(vulkan.capabilities, 128, 72, clean, 0, WHOLE, 1f, 0f, 3);
        Metered metered = meter(vulkan.capabilities, 128, 72, broken, 0, WHOLE, 1f, 0f, 3);
        assertTrue(Float.isFinite(metered.exposure()) && Float.isFinite(metered.adapted()));
        assertEquals(log2(expected.exposure()), log2(metered.exposure()), 0.05f);
    }

    @Test
    void exposureAtSizesThatDoNotDivide() throws PackException {
        for (int[] size : new int[][] {{853, 479}, {3, 1}, {1, 1}, {5, 131}}) {
            Metered metered = meter(vulkan.capabilities, size[0], size[1], picture(size[0], size[1], 0.045f), 0, WHOLE,
                1f, 0f, 2);
            assertEquals(2f, metered.exposure(), 0.03f, size[0] + "x" + size[1]);
            long weight = 0;
            for (int bin = 0; bin < 36; bin++) {
                weight += metered.bins()[2 * bin];
            }
            long blocks = (long) ((size[0] + 3) / 4) * ((size[1] + 3) / 4);
            assertEquals(blocks * 256, weight, size[0] + "x" + size[1] + ": every block counted once, none outside");
        }
    }

    @Test
    void changingAPresetMakesPipelinesAgainButNoShaderModules() throws PackException {
        Outputs outputs = new Outputs();
        outputs.images.put("bloom_img", blank("bloom_img", 32, 18));
        outputs.images.put("exposure_img", blank("exposure_img", 1, 1));
        PassImage picture = vulkan.image("picture", 64, 36, picture(64, 36, 3f));
        PassBuffer frame = frame(64, 36, WHOLE, 2f, 0.016f, 1f, 0f);
        int before = -1;
        float[] atFour = null;
        for (int levels : new int[] {4, 6, 4, 6, 4}) {
            SpirvPasses host = runOnce(vulkan.capabilities, List.of(
                new PassRequest("bloom", "bloom_img", Map.of("LEVELS", levels)),
                new PassRequest("exposure", "exposure_img", Map.of("DIMENSION", 0))), outputs, picture, frame, 1);
            assertEquals(List.of("bloom", "exposure"), host.running());
            float[] bloom = vulkan.read(outputs.images.get("bloom_img"));
            if (levels == 4) {
                if (atFour != null) {
                    assertArrayEquals(atFour, bloom, 1e-5f, "4 levels again gives the same bloom");
                }
                atFour = bloom;
            }
            host.close();
            if (before >= 0) {
                assertEquals(before, SpirvPasses.modulesMade(), "no shader module is made after the first load");
            }
            before = SpirvPasses.modulesMade();
        }
        picture.close();
        frame.close();
        outputs.images.values().forEach(PassImage::close);
    }

    @Test
    void aPassWhoseOutputIsMissingIsTurnedOffAndTheOtherRuns() throws PackException {
        Outputs outputs = new Outputs();
        outputs.images.put("exposure_img", blank("exposure_img", 1, 1));
        PassImage picture = vulkan.image("picture", 64, 36, picture(64, 36, 0.045f));
        PassBuffer frame = frame(64, 36, WHOLE, 2f, 0.016f, 1f, 0f);
        SpirvPasses host = SpirvPasses.create(vulkan.passDevice(vulkan.capabilities), ASSETS, List.of(
            new PassRequest("bloom", "bloom_img", Map.of("LEVELS", 4)),
            new PassRequest("exposure", "exposure_img", Map.of("DIMENSION", 0))), outputs, FACTORY);
        vulkan.run(commands -> host.dispatchAll(new NativePass.Context(commands,
            new Descriptor.Sampled(picture.view(), host.linearSampler()), frame.buffer(), 64, 36), NativePass.Timer.NONE));
        assertEquals(List.of("exposure"), host.running());
        assertEquals(1, host.failures().size());
        assertTrue(host.failures().get(0).startsWith("bloom is off: "), host.failures().get(0));
        assertEquals(host.failures(), host.takeNewFailures());
        assertEquals(List.of(), host.takeNewFailures());
        assertEquals(2f, vulkan.read(outputs.images.get("exposure_img"))[0], 0.02f);
        host.close();
        picture.close();
        frame.close();
        outputs.images.values().forEach(PassImage::close);
    }

    @Test
    void aDeviceThatCanRunNoBuildOfAPassLeavesItOff() throws PackException {
        PassAssets needy = path -> {
            byte[] bytes = ASSETS.read(path);
            if (bytes != null && path.equals("exposure/histogram.json")) {
                return new String(bytes, java.nio.charset.StandardCharsets.UTF_8)
                    .replace("\"capabilities\": []", "\"capabilities\": [\"RayQueryKHR\"]").getBytes();
            }
            return bytes;
        };
        Outputs outputs = new Outputs();
        outputs.images.put("exposure_img", blank("exposure_img", 1, 1));
        SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), needy,
            List.of(new PassRequest("exposure", "exposure_img", Map.of("DIMENSION", 0))), outputs, FACTORY);
        assertEquals(List.of(), host.running());
        assertEquals(List.of("exposure is off: the device lacks GroupNonUniform, GroupNonUniformArithmetic, "
            + "GroupNonUniformBallot, RayQueryKHR"), host.failures());
        host.close();
        outputs.images.values().forEach(PassImage::close);
    }
}
