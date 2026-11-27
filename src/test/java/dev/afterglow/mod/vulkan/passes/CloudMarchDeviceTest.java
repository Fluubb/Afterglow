package dev.afterglow.mod.vulkan.passes;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.afterglow.core.CloudFrame;
import dev.afterglow.core.PackException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The native cloudmarch pass (src/main/passes/cloudmarch) against the built-in pack's deferred1_a.csh and
 * deferred1_b.csh that it replaced (src/passfixtures/cloudmarch), run on the same Vulkan device over the same input,
 * frame after frame. Skipped without a Vulkan device, unless -PrequireVulkan.
 */
class CloudMarchDeviceTest {
    static VulkanHarness vulkan;
    static final Path PASSES = Path.of(System.getProperty("afterglow.passes", "build/passes"));
    static final PassAssets ASSETS = path -> {
        Path file = PASSES.resolve(path);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    };
    static final String[] HISTORY = {"cloud_hist0_img", "cloud_histd0_img", "cloud_hist1_img", "cloud_histd1_img"};

    @BeforeAll
    static void open() {
        vulkan = VulkanHarness.open();
        if (Boolean.getBoolean("afterglow.requireVulkan")) {
            assertNotNull(vulkan, "-PrequireVulkan is set but this machine has no Vulkan device with push descriptors");
        }
        assumeTrue(vulkan != null, "this machine has no Vulkan device with push descriptors");
    }

    @AfterAll
    static void close() {
        if (vulkan != null) {
            vulkan.close();
            vulkan = null;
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

    @Test
    void theReferenceRunsCleanly() throws Exception {
        CloudCases.Case noon = CloudCases.find("half-medium-noon");
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, noon)) {
            run.frames(2, CloudCases.Path.STILL);
            float[] raw = run.rgba("cloud_raw_img");
            float[] rawd = run.red("cloud_rawd_img");
            boolean cloud = false;
            boolean clear = false;
            for (int i = 0; i < rawd.length; i++) {
                cloud |= raw[i * 4 + 3] > 0.05f;
                clear |= rawd[i] == 1e6f && raw[i * 4 + 3] == 0f;
            }
            assertTrue(cloud, "some texel shows cloud");
            assertTrue(clear, "some texel of sky shows none");
            int[] near = run.nearBlockTexel();
            assertEquals(-1f, rawd[near[1] * run.lowWidth() + near[0]], "the near land covers its block");
        }
    }

    /**
     * The native pass run beside a reference run, into images of its own, reading the same inputs (depth, noise
     * texture, noise volume, ground maps). With march, the host runs CloudMarchPass before deferred1, as the mod does;
     * without, only the history entry runs, on the march the reference wrote this frame. The history pair a frame
     * writes is hist{frame & 1}, last frame's the other, as deferred1_b chooses.
     */
    static final class Port implements AutoCloseable {
        final CloudCases.Run run;
        final boolean march;
        final SpirvPasses host;
        final PassPipeline history;
        final PassBuffer frameBlock;
        final Map<String, PassImage> images = new java.util.LinkedHashMap<>();
        /** The pass's images by pack name, as PassOutputs gives them: its own, and the run's inputs. */
        final Map<String, PassImage> outputs = new java.util.LinkedHashMap<>();

        Port(CloudCases.Run run, boolean march) throws Exception {
            this(run, march, constants(run.c), Set.of());
        }

        static Map<String, Integer> constants(CloudCases.Case c) {
            return Map.of("RESOLUTION", c.resolution(), "QUALITY", c.quality(), "DISTANCE", 4000);
        }

        Port(CloudCases.Run run, boolean march, Map<String, Integer> constants, Set<String> leaveOut) throws Exception {
            this.run = run;
            this.march = march;
            PassDevice device = vulkan.passDevice(Set.of());
            List<String> own = new java.util.ArrayList<>(List.of(HISTORY));
            if (march) {
                own.add("cloud_raw_img");
                own.add("cloud_rawd_img");
            }
            for (String name : own) {
                images.put(name, blank(run.images.get(name), "port " + name));
            }
            for (String name : List.of("cloud_noise_img", "cloud_smooth_img", "cloud_held_img")) {
                outputs.put(name, run.images.get(name));
            }
            outputs.putAll(images);
            leaveOut.forEach(outputs::remove);
            PassOutputs passOutputs = new PassOutputs() {
                @Override
                public long image(String name) {
                    PassImage i = outputs.get(name);
                    return i == null ? 0 : i.image();
                }

                @Override
                public long view(String name) {
                    PassImage i = outputs.get(name);
                    return i == null ? 0 : i.view();
                }

                @Override
                public int[] size(String name) {
                    PassImage i = outputs.get(name);
                    return i == null ? null : new int[] {i.width(), i.height()};
                }
            };
            List<dev.afterglow.core.NativePasses.PassRequest> requests = march ? List.of(request(constants)) : List.of();
            host = SpirvPasses.create(device, ASSETS, requests, passOutputs, CloudMarchPass::new);
            history = march ? null : host.pipeline("cloudmarch", "history", constants);
            frameBlock = march ? null : new PassBuffer(device, "cloud frame", CloudFrame.SIZE, false, true);
        }

        static dev.afterglow.core.NativePasses.PassRequest request(Map<String, Integer> constants) {
            return new dev.afterglow.core.NativePasses.PassRequest("cloudmarch", "cloud_raw_img", constants,
                Map.of("rawd", "cloud_rawd_img", "hist0", "cloud_hist0_img", "hist1", "cloud_hist1_img",
                    "histd0", "cloud_histd0_img", "histd1", "cloud_histd1_img", "noise", "cloud_noise_img",
                    "smooth", "cloud_smooth_img", "held", "cloud_held_img"), "deferred1");
        }

        /** A zeroed image like another (format and size). */
        static PassImage blank(PassImage like, String name) throws PackException {
            int format = name.contains("histd") || name.contains("rawd") ? org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT
                : org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16A16_SFLOAT;
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, name, format,
                like.width(), like.height()));
            return made[0];
        }

        /** Replaces every image of the pass's own with a fresh, zeroed one, as the mod does on a resize or reload. */
        void remakeImages() throws PackException {
            for (Map.Entry<String, PassImage> e : images.entrySet()) {
                PassImage fresh = blank(e.getValue(), "port " + e.getKey());
                e.getValue().close();
                e.setValue(fresh);
                if (outputs.containsKey(e.getKey())) {
                    outputs.put(e.getKey(), fresh);
                }
            }
        }

        PassImage raw(String name) {
            return march ? images.get(name) : run.images.get(name);
        }

        NativePass.Context context(VkCommandBuffer commands) {
            long nearest = vulkan.sampler(org.lwjgl.vulkan.VK10.VK_FILTER_NEAREST,
                org.lwjgl.vulkan.VK10.VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            NativePass.PassTextures textures = name -> switch (name) {
                case "depthtex0" -> new Descriptor.Sampled(run.depth.view(), nearest);
                case "noisetex" -> new Descriptor.Sampled(run.noise.view(), vulkan.repeatSampler());
                default -> null;
            };
            NativePass.Values values = new NativePass.Values(run.state.cameraPosition().x(),
                run.state.cameraPosition().z(), run.state.frameTime(), Map.of(), run.state, run.custom,
                run.pack.customUniforms().slots());
            return new NativePass.Context(commands, null, 0, CloudCases.WIDTH, CloudCases.HEIGHT, values, textures);
        }

        /** Runs the pass for the frame the reference has just run. */
        void frame(int frame) throws PackException {
            if (march) {
                vulkan.run(commands -> host.dispatchBefore("deferred1", context(commands), NativePass.Timer.NONE));
                return;
            }
            CloudFrame.write(frameBlock.mapped(), run.state, CloudCases.WIDTH, CloudCases.HEIGHT, run.custom,
                run.pack.customUniforms().slots());
            frameBlock.flush();
            boolean even = (frame & 1) == 0;
            String out = even ? "0" : "1";
            String in = even ? "1" : "0";
            long linear = host.linearSampler();
            PassImage raw = raw("cloud_raw_img");
            PassImage rawd = raw("cloud_rawd_img");
            vulkan.run(commands -> {
                history.bind(commands, frameBlock.buffer(), Map.of(
                    "depth", new Descriptor.Sampled(run.depth.view(), linear),
                    "raw", new Descriptor.Storage(raw.view()),
                    "rawd", new Descriptor.Storage(rawd.view()),
                    "histOut", new Descriptor.Storage(images.get("cloud_hist" + out + "_img").view()),
                    "histdOut", new Descriptor.Storage(images.get("cloud_histd" + out + "_img").view()),
                    "histIn", new Descriptor.Sampled(images.get("cloud_hist" + in + "_img").view(), linear),
                    "histdIn", new Descriptor.Sampled(images.get("cloud_histd" + in + "_img").view(), linear)));
                history.dispatch(commands, raw.width(), raw.height());
                SpirvPasses.barrier(commands);
            });
        }

        @Override
        public void close() {
            if (history != null) {
                history.close();
            }
            if (frameBlock != null) {
                frameBlock.close();
            }
            host.close();
            images.values().forEach(PassImage::close);
        }
    }

    /**
     * Fails unless the native image is the GLSL's to the bit but for what DriverTolerance allows (a driver's
     * rounding: at most three texels, each within 0.1 %); the message names the first texel at fault.
     */
    static void assertSameBits(String what, ByteBuffer expected, ByteBuffer actual, int texelBytes, int width) {
        String problem = DriverTolerance.problem(expected, actual, texelBytes);
        if (problem != null) {
            fail(what + ": " + problem + " (width " + width + ")");
        }
    }

    /** Compares the pair the history wrote at frame on both sides. */
    static void compareHistory(String what, CloudCases.Run run, Port port, int frame) throws PackException {
        String pair = (frame & 1) == 0 ? "0" : "1";
        int width = run.lowWidth();
        assertSameBits(what + " hist" + pair + " frame " + frame, run.bytes("cloud_hist" + pair + "_img", 8),
            vulkan.download(port.images.get("cloud_hist" + pair + "_img"), 8), 8, width);
        assertSameBits(what + " histd" + pair + " frame " + frame, run.bytes("cloud_histd" + pair + "_img", 4),
            vulkan.download(port.images.get("cloud_histd" + pair + "_img"), 4), 4, width);
    }

    @Test
    void historyGivesTheSameBitsAsTheGlsl() throws Exception {
        for (int resolution = 1; resolution <= 3; resolution++) {
            CloudCases.Case c = new CloudCases.Case("history-" + resolution, resolution, 2, 0f, 0f, 6000);
            try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); Port port = new Port(run, false)) {
                CloudCases.Run.AfterFrame check = frame -> {
                    port.frame(frame);
                    compareHistory(c.name(), run, port, frame);
                };
                run.frames(4, CloudCases.Path.STILL, check);
                run.frames(3, CloudCases.Path.MOVING, check);
                run.frames(1, CloudCases.Path.JUMP, check);
            }
        }
    }

    @Test
    void aNanHistoryResetsLikeTheGlsl() throws Exception {
        CloudCases.Case c = new CloudCases.Case("history-nan", 2, 2, 0f, 0f, 6000);
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); Port port = new Port(run, false)) {
            CloudCases.Run.AfterFrame check = frame -> {
                port.frame(frame);
                compareHistory(c.name(), run, port, frame);
                if (frame == 1) {
                    // Last frame's history for frame 2 is pair 1: one texel of it NaN on both sides.
                    poisonTexel(run.images.get("cloud_hist1_img"));
                    poisonTexel(port.images.get("cloud_hist1_img"));
                }
            };
            run.frames(4, CloudCases.Path.MOVING, check);
        }
    }

    /** Writes NaN into texel (3, 3) of an rgba16f image. */
    static void poisonTexel(PassImage image) throws PackException {
        ByteBuffer bytes = vulkan.download(image, 8);
        int at = (3 * image.width() + 3) * 8;
        for (int c = 0; c < 4; c++) {
            bytes.putShort(at + c * 2, Float.floatToFloat16(Float.NaN));
        }
        vulkan.upload(image, bytes);
    }

    /** Compares this frame's march (raw images) on both sides. */
    static void compareMarch(String what, CloudCases.Run run, Port port, int frame) throws PackException {
        int width = run.lowWidth();
        assertSameBits(what + " raw frame " + frame, run.bytes("cloud_raw_img", 8),
            vulkan.download(port.images.get("cloud_raw_img"), 8), 8, width);
        assertSameBits(what + " rawd frame " + frame, run.bytes("cloud_rawd_img", 4),
            vulkan.download(port.images.get("cloud_rawd_img"), 4), 4, width);
    }

    /** A case run on both sides: four frames still, three moving, then a jump; march and history compared each frame. */
    static void sameBits(CloudCases.Case c) throws Exception {
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); Port port = new Port(run, true)) {
            CloudCases.Run.AfterFrame check = frame -> {
                port.frame(frame);
                compareMarch(c.name(), run, port, frame);
                compareHistory(c.name(), run, port, frame);
            };
            run.frames(4, CloudCases.Path.STILL, check);
            run.frames(3, CloudCases.Path.MOVING, check);
            run.frames(1, CloudCases.Path.JUMP, check);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.MethodSource("cases")
    void marchGivesTheSameBitsAsTheGlsl(String name) throws Exception {
        sameBits(CloudCases.find(name));
    }

    static java.util.stream.Stream<String> cases() {
        return CloudCases.all().stream().map(CloudCases.Case::name);
    }

    static final Path FIXTURES = Path.of(System.getProperty("afterglow.passfixtures", "build/passfixtures"));
    /** The wisps fixture (src/passfixtures/wisps.slang): today's cumulusDensity, and (massive) the one before wisps. */
    static final PassAssets DENSITY = path -> {
        if (path.equals("index.json")) {
            return "{\"wisps.density\": [\"\", \"massive\"]}".getBytes();
        }
        Path file = FIXTURES.resolve(path);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    };
    static final int GRID_WIDTH = 128;
    static final int GRID_HEIGHT = 64;

    /**
     * cumulusDensity at the fixture's grid of points, for a case's frame with Wisps set to wisps: built is "" (today's)
     * or "massive" (from before the wisps); the reads grains grains plus blocks blocks apart. A float a point.
     */
    static float[] densities(CloudCases.Run run, PassImage out, String built, float wisps, float grains, float blocks,
                             float detail) throws Exception {
        return densities(run, out, built, wisps, grains, blocks, detail, 0f, false);
    }

    /**
     * As above, with the wind of later seconds on (the field as it will be then), or, with upwind, the field as it is
     * now read as far along cumulusUpwind() as that wind carries it.
     */
    static float[] densities(CloudCases.Run run, PassImage out, String built, float wisps, float grains, float blocks,
                             float detail, float later, boolean upwind) throws Exception {
        return densities(run, out, built, wisps, grains, blocks, detail, later, upwind, 1f, false);
    }

    /**
     * As above, with the grid's points zoom times as far apart across the sky (1: the usual grid), and with light the
     * density the light's reads toward the sun see (cumulusLightDensity, the base build only).
     */
    static float[] densities(CloudCases.Run run, PassImage out, String built, float wisps, float grains, float blocks,
                             float detail, float later, boolean upwind, float zoom, boolean light) throws Exception {
        try (SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), DENSITY, List.of(), null, null);
             PassPipeline pipeline = host.pipeline("wisps", "density", Map.of("QUALITY", run.c.quality()), built);
             PassBuffer block = new PassBuffer(vulkan.passDevice(Set.of()), "cloud frame", CloudFrame.SIZE, false,
                 true)) {
            assertEquals(built, pipeline.variant());
            float[] custom = run.pack.customUniforms().evaluate(run.state);
            custom[run.pack.customUniforms().slots().get("agWisps") * 4] = wisps;
            CloudFrame.write(block.mapped(), run.state, CloudCases.WIDTH, CloudCases.HEIGHT, custom,
                run.pack.customUniforms().slots());
            block.flush();
            long linear = host.linearSampler();
            ByteBuffer push = ByteBuffer.allocateDirect(28).order(ByteOrder.nativeOrder()).putFloat(grains).putFloat(blocks)
                .putFloat(detail).putFloat(later).putFloat(upwind ? 1f : 0f).putFloat(zoom).putFloat(light ? 1f : 0f).flip();
            vulkan.run(commands -> {
                pipeline.bind(commands, block.buffer(), Map.of(
                    "densities", new Descriptor.Storage(out.view()),
                    "noise2d", new Descriptor.Sampled(run.noise.view(), vulkan.repeatSampler()),
                    "noise3d", new Descriptor.Sampled(run.images.get("cloud_noise_img").view(), linear),
                    "ground", new Descriptor.Sampled(run.images.get("cloud_smooth_img").view(), linear)));
                pipeline.push(commands, push);
                pipeline.dispatch(commands, GRID_WIDTH, GRID_HEIGHT);
                SpirvPasses.barrier(commands);
            });
        }
        ByteBuffer bytes = vulkan.download(out, 4);
        float[] values = new float[GRID_WIDTH * GRID_HEIGHT];
        bytes.asFloatBuffer().get(values);
        return values;
    }

    /** The largest difference between neighbours along a row of the grid. */
    static float steepest(float[] densities) {
        float most = 0f;
        for (int y = 0; y < GRID_HEIGHT; y++) {
            for (int x = 1; x < GRID_WIDTH; x++) {
                most = Math.max(most, Math.abs(densities[y * GRID_WIDTH + x] - densities[y * GRID_WIDTH + x - 1]));
            }
        }
        return most;
    }

    /** Fails at the first point where the two differ in any bit. */
    static void assertSameDensities(String what, float[] expected, float[] actual) {
        for (int i = 0; i < expected.length; i++) {
            if (Float.floatToRawIntBits(expected[i]) != Float.floatToRawIntBits(actual[i])) {
                fail(what + ": point " + i + " (" + i % GRID_WIDTH + ", " + i / GRID_WIDTH + ") is " + actual[i]
                    + ", not " + expected[i]);
            }
        }
    }

    /**
     * Wisps fade out as the reads spread (fibreFade): at reads a grain apart or more, Wisps 2 gives exactly Wisps 0's
     * densities, so a far horizon cannot sparkle with them; at 0.4 grains apart they still show. And Wisps 0 changes
     * nothing: close by (reads a block apart) its densities are those of the Cumulus from before the wisps
     * (src/passfixtures/cumulus-massive.slang), as are reads without detail and the light's reads toward the sun
     * (cumulusLightDensity, with detail or without) at any Wisps. Close by at Wisps 1 and 2 they do change: edges fray
     * across their whole width, lone wisps appear where there was no cloud, and the density stays continuous.
     */
    @Test
    void wispsFadeWithStepSize() throws Exception {
        CloudCases.Case c = new CloudCases.Case("wisps-density", 2, 4, 1f, 0f, 6000);
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, GRID_WIDTH, GRID_HEIGHT));
            try (PassImage out = made[0]) {
                for (float grains : new float[] {1f, 3f}) {
                    assertSameDensities("reads " + grains + " grains apart, Wisps 2 against 0",
                        densities(run, out, "", 0f, grains, 0f, 1f), densities(run, out, "", 2f, grains, 0f, 1f));
                }
                float[] massive = densities(run, out, "massive", 0f, 0f, 1f, 1f);
                float[] none = densities(run, out, "", 0f, 0f, 1f, 1f);
                assertSameDensities("Wisps 0 against the Cumulus before wisps", massive, none);
                assertSameDensities("reads without detail at Wisps 2 against the Cumulus before wisps",
                    densities(run, out, "massive", 0f, 0f, 1f, 0f), densities(run, out, "", 2f, 0f, 1f, 0f));
                float[] strong = densities(run, out, "", 2f, 0f, 1f, 1f);
                int frayed = 0;
                int lone = 0;
                int cloud = 0;
                for (int i = 0; i < none.length; i++) {
                    cloud += none[i] > 0f ? 1 : 0;
                    frayed += none[i] > 0f && strong[i] != none[i] ? 1 : 0;
                    lone += none[i] == 0f && strong[i] > 0f ? 1 : 0;
                }
                assertTrue(cloud > 0, "the grid meets some cloud");
                assertTrue(frayed > 0, "Wisps 2 frays some edges (" + cloud + " points of cloud)");
                assertTrue(lone > 0, "Wisps 2 puts lone wisps in some clear air");
                // At the default Wisps 1 they show: the fray moves a tenth of the edge points (neither clear nor deep
                // cloud at Wisps 0) by more than 0.02, and some lone wisps survive the clear air.
                float[] one = densities(run, out, "", 1f, 0f, 1f, 1f);
                int edge = 0;
                int moved = 0;
                int inner = 0;
                int innerMoved = 0;
                int loneAtOne = 0;
                for (int i = 0; i < none.length; i++) {
                    if (none[i] > 0.05f && none[i] < 0.95f) {
                        edge++;
                        moved += Math.abs(one[i] - none[i]) > 0.02f ? 1 : 0;
                    }
                    if (none[i] > 0.6f && none[i] < 0.95f) {
                        inner++;
                        innerMoved += Math.abs(one[i] - none[i]) > 0.02f ? 1 : 0;
                    }
                    loneAtOne += none[i] == 0f && one[i] > 0.01f ? 1 : 0;
                }
                assertTrue(edge > 20, "the grid meets cloud edges (" + edge + " points)");
                assertTrue(moved >= 0.1 * edge, "Wisps 1 moves " + moved + " of " + edge + " edge points by more than 0.02");
                assertTrue(loneAtOne > 0, "Wisps 1 leaves some wisps in clear air");
                // The fray moves the edge itself (the billows' level the outline is drawn at), so its whole width
                // frays, the denser side too, and the change runs on smoothly into the cloud: not only where the
                // density is under some value, with a step in it there.
                assertTrue(inner > 20, "the grid meets the denser side of edges (" + inner + " points)");
                assertTrue(innerMoved >= 0.1 * inner, "Wisps 1 moves " + innerMoved + " of " + inner
                    + " points of density 0.6 to 0.95 by more than 0.02");
                // The fibres are coarse enough to last until the reads are half a grain apart (they are gone by a
                // whole grain, above): at reads 0.4 grains apart Wisps 1 still changes the cloud.
                float[] apart0 = densities(run, out, "", 0f, 0.4f, 0f, 1f);
                float[] apart1 = densities(run, out, "", 1f, 0.4f, 0f, 1f);
                int apartMoved = 0;
                for (int i = 0; i < apart0.length; i++) {
                    apartMoved += apart1[i] != apart0[i] ? 1 : 0;
                }
                assertTrue(apartMoved > 0, "Wisps 1 changes the cloud at reads 0.4 grains apart");
                // The light's reads toward the sun carry no wisps, with detail or without: the Cumulus from before.
                for (float detail : new float[] {1f, 0f}) {
                    assertSameDensities("the light's reads (detail " + detail + ") at Wisps 2 against the Cumulus before wisps",
                        densities(run, out, "massive", 0f, 0f, 1f, detail),
                        densities(run, out, "", 2f, 0f, 1f, detail, 0f, false, 1f, true));
                }
                // The density stays continuous: on rows of points under half a block apart, no neighbours at Wisps 1
                // or 2 are further apart than the steepest neighbours at Wisps 0, plus 0.1. (The edges are sharp close
                // by, so at 2 blocks apart Wisps 0's own neighbours already differ by 0.7 and the fibres' slope adds
                // 0.1 to that: a step shows only on a grid fine enough that the slopes do not.)
                float zoom = 0.015625f;
                float[] fine = densities(run, out, "", 0f, 0f, 1f, 1f, 0f, false, zoom, false);
                float steepest = steepest(fine);
                for (float w : new float[] {1f, 2f}) {
                    float jump = steepest(densities(run, out, "", w, 0f, 1f, 1f, 0f, false, zoom, false));
                    assertTrue(jump <= steepest + 0.1f, "Wisps " + w + ": neighbours " + jump + " apart, Wisps 0's at most "
                        + steepest);
                }
                // cumulusUpwind() (where the fray's downwind weight reads) points the way the clouds come from: what
                // lies that way now is what a point shows 50 s later (the shapes only drift with the wind meanwhile).
                float[] later = densities(run, out, "", 0f, 0f, 1f, 0f, 50f, false);
                float[] upwind = densities(run, out, "", 0f, 0f, 1f, 0f, 50f, true);
                int seen = 0;
                int agree = 0;
                for (int i = 0; i < later.length; i++) {
                    if (later[i] > 0f || upwind[i] > 0f) {
                        seen++;
                        agree += Math.abs(later[i] - upwind[i]) < 0.02f ? 1 : 0;
                    }
                }
                assertTrue(seen > 100, "the grid meets cloud (" + seen + " points)");
                assertTrue(agree > 0.95 * seen, "the field upwind now is the field here later: " + agree + " of " + seen
                    + " points agree");
            }
        }
    }

    @Test
    void historyRestartsWhenImagesAreRemade() throws Exception {
        CloudCases.Case c = CloudCases.find("half-medium-noon");
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); Port port = new Port(run, true)) {
            CloudCases.Run.AfterFrame check = frame -> {
                port.frame(frame);
                compareMarch(c.name(), run, port, frame);
                compareHistory(c.name(), run, port, frame);
            };
            run.frames(4, CloudCases.Path.MOVING, check);
            // As on a resize: the reference's march and history images and the pass's own are made again, empty.
            for (String name : List.of("cloud_raw_img", "cloud_rawd_img", "cloud_hist0_img", "cloud_hist1_img",
                    "cloud_histd0_img", "cloud_histd1_img")) {
                PassImage old = run.images.get(name);
                run.images.put(name, Port.blank(old, name));
                old.close();
            }
            port.remakeImages();
            run.frames(2, CloudCases.Path.MOVING, check);
        }
    }

    @Test
    void aMissingImageTurnsThePassOff() throws Exception {
        CloudCases.Case c = CloudCases.find("half-medium-noon");
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); Port port = new Port(run, true)) {
            run.frames(2, CloudCases.Path.STILL, frame -> port.frame(frame));
            assertTrue(port.host.failures().isEmpty(), port.host.failures().toString());
            // The pack's image goes (as when it can no longer be made): the next frame turns the pass off.
            port.outputs.remove("cloud_histd1_img");
            run.frames(1, CloudCases.Path.STILL, frame -> port.frame(frame));
            assertEquals(List.of(), port.host.running());
            assertEquals(1, port.host.failures().size(), port.host.failures().toString());
            String failure = port.host.failures().get(0);
            assertTrue(failure.startsWith("cloudmarch is off") && failure.contains("cloud_histd1_img"), failure);
            for (String name : List.of("cloud_raw_img", "cloud_hist0_img", "cloud_hist1_img")) {
                float[] texels = vulkan.read(port.images.get(name));
                for (float t : texels) {
                    assertEquals(0f, t, name + " is cleared");
                }
            }
        }
    }

    @Test
    void aPresetChangeMakesNoShaderModule() throws Exception {
        CloudCases.Case c = CloudCases.find("half-medium-noon");
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            try (Port first = new Port(run, true, Map.of("RESOLUTION", 2, "QUALITY", 2, "DISTANCE", 4000), Set.of())) {
                assertEquals(List.of("cloudmarch"), first.host.running());
            }
            int made = SpirvPasses.modulesMade();
            try (Port second = new Port(run, true, Map.of("RESOLUTION", 1, "QUALITY", 4, "DISTANCE", 8000), Set.of())) {
                assertEquals(List.of("cloudmarch"), second.host.running());
            }
            assertEquals(made, SpirvPasses.modulesMade(), "a preset change makes pipelines, no shader modules");
        }
    }

    @Test
    void aFailedCloudMarchIsReported() throws Exception {
        NativePass failing = new NativePass() {
            @Override
            public String name() {
                return "cloudmarch";
            }

            @Override
            public String before() {
                return "deferred1";
            }

            @Override
            public void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) {}

            @Override
            public void record(Context context) throws PackException {
                throw new PackException("the pack's image cloud_raw_img is not there", null, 0);
            }

            @Override
            public void neutral(VkCommandBuffer commands) {}

            @Override
            public void close() {}
        };
        try (SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), ASSETS,
                List.of(Port.request(Map.of("RESOLUTION", 2, "QUALITY", 2, "DISTANCE", 4000))), null,
                (request, h, outputs) -> failing)) {
            assertEquals(List.of("cloudmarch"), host.running());
            vulkan.run(commands -> host.dispatchBefore("composite", new NativePass.Context(commands, null, 0, 1, 1),
                NativePass.Timer.NONE));
            assertEquals(List.of("cloudmarch"), host.running(), "not run before another program");
            vulkan.run(commands -> host.dispatchBefore("deferred1", new NativePass.Context(commands, null, 0, 1, 1),
                NativePass.Timer.NONE));
            assertEquals(List.of(), host.running());
            assertEquals(List.of("cloudmarch is off: the pack's image cloud_raw_img is not there"), host.takeNewFailures());
            assertEquals(List.of(), host.takeNewFailures(), "told once");
        }
    }
}
