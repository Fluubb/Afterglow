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
            return Map.of("RESOLUTION", c.resolution(), "QUALITY", c.quality(), "DISTANCE", c.distance(),
                "HORIZON", c.horizon() ? 1 : 0);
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
            for (String name : List.of("cloud_noise_img", "cloud_smooth_img", "cloud_held_img", "cloud_cluster_now_img")) {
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
                    "smooth", "cloud_smooth_img", "held", "cloud_held_img", "clusters", "cloud_cluster_now_img"),
                "deferred1");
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
            return new NativePass.Context(commands, null, 0, run.view.width(), run.view.height(), values, textures);
        }

        /** Runs the pass for the frame the reference has just run. */
        void frame(int frame) throws PackException {
            if (march) {
                vulkan.run(commands -> host.dispatchBefore("deferred1", context(commands), NativePass.Timer.NONE));
                return;
            }
            CloudFrame.write(frameBlock.mapped(), run.state, run.view.width(), run.view.height(), run.custom,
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
     * rounding: at most six texels, each within 0.1 %); the message names the first texel at fault.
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
    /** The wisps fixture (src/passfixtures/wisps.slang): the native march's cumulusDensity at a grid of points. */
    static final PassAssets DENSITY = path -> {
        if (path.equals("index.json")) {
            return "{\"wisps.density\": [\"\"]}".getBytes();
        }
        Path file = FIXTURES.resolve(path);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    };
    static final int GRID_WIDTH = 128;
    static final int GRID_HEIGHT = 64;

    /**
     * cumulusDensity at the fixture's grid for a case's frame with Wisps set to wisps, the reads billows billows plus
     * blocks blocks apart.
     */
    static float[] densities(CloudCases.Run run, PassImage out, float wisps, float billows, float blocks, float detail)
            throws Exception {
        return densities(run, out, wisps, billows, blocks, detail, 0f, false, 1f, false);
    }

    /**
     * As above, with the wind of later seconds on (the field as it will be then), or, with upwind, the field as it is
     * now read as far upwind as that wind carries it; with the grid's points zoom times as far apart across the sky (1:
     * the usual grid); and with light, the density the light's reads toward the sun see (cumulusLightDensity).
     */
    static float[] densities(CloudCases.Run run, PassImage out, float wisps, float billows, float blocks, float detail,
                             float later, boolean upwind, float zoom, boolean light) throws Exception {
        return densities(run, out, wisps, billows, blocks, detail, later, upwind ? 1f : 0f, zoom, light);
    }

    /** As above, with upwind 2: the field as it is now read that far back against Wind Direction's heading. */
    static float[] densities(CloudCases.Run run, PassImage out, float wisps, float billows, float blocks, float detail,
                             float later, float upwind, float zoom, boolean light) throws Exception {
        try (SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), DENSITY, List.of(), null, null);
             PassPipeline pipeline = host.pipeline("wisps", "density", Map.of("QUALITY", run.c.quality()), "");
             PassBuffer block = new PassBuffer(vulkan.passDevice(Set.of()), "cloud frame", CloudFrame.SIZE, false,
                 true)) {
            float[] custom = run.pack.customUniforms().evaluate(run.state);
            custom[run.pack.customUniforms().slots().get("agWisps") * 4] = wisps;
            // One shape size everywhere (Size Variety 0): the fades are pinned in billows of the usual size.
            custom[run.pack.customUniforms().slots().get("agWisps") * 4 + 2] = 0f;
            CloudFrame.write(block.mapped(), run.state, run.view.width(), run.view.height(), custom,
                run.pack.customUniforms().slots());
            block.flush();
            long linear = host.linearSampler();
            ByteBuffer push = ByteBuffer.allocateDirect(28).order(ByteOrder.nativeOrder()).putFloat(billows)
                .putFloat(blocks).putFloat(detail).putFloat(later).putFloat(upwind).putFloat(zoom)
                .putFloat(light ? 1f : 0f).flip();
            vulkan.run(commands -> {
                pipeline.bind(commands, block.buffer(), Map.of(
                    "densities", new Descriptor.Storage(out.view()),
                    "noise2d", new Descriptor.Sampled(run.noise.view(), vulkan.repeatSampler()),
                    "noise3d", new Descriptor.Sampled(run.images.get("cloud_noise_img").view(), linear),
                    "ground", new Descriptor.Sampled(run.images.get("cloud_smooth_img").view(), linear),
                    "held", new Descriptor.Sampled(run.images.get("cloud_held_img").view(), linear),
                    "clusters", new Descriptor.Sampled(run.images.get("cloud_cluster_now_img").view(), linear)));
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
     * Wisps fade out as the reads spread (fibreFade): at reads a billow apart or more, Wisps 2 gives exactly Wisps 0's
     * densities, so a far horizon cannot sparkle with them; at 0.4 billows apart they still show. Reads without detail
     * and the light's reads toward the sun (cumulusLightDensity, with detail or without) carry no wisps at any Wisps.
     * Close by at Wisps 1 and 2 they change the cloud: edges fray across their whole width, lone wisps appear where
     * there was no cloud, and the density stays continuous. (That Wisps 0 is the Cumulus from before the wisps, bit
     * for bit, was checked once against a copy of the earlier cumulus.slang when they were ported; not kept.)
     */
    @Test
    void wispsFadeWithStepSize() throws Exception {
        CloudCases.Case c = new CloudCases.Case("wisps-density", 2, 4, 1f, 0f, 6000);
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, GRID_WIDTH, GRID_HEIGHT));
            try (PassImage out = made[0]) {
                for (float billows : new float[] {1f, 3f}) {
                    assertSameDensities("reads " + billows + " billows apart, Wisps 2 against 0",
                        densities(run, out, 0f, billows, 0f, 1f), densities(run, out, 2f, billows, 0f, 1f));
                }
                float[] none = densities(run, out, 0f, 0f, 1f, 1f);
                assertSameDensities("reads without detail, Wisps 2 against 0",
                    densities(run, out, 0f, 0f, 1f, 0f), densities(run, out, 2f, 0f, 1f, 0f));
                for (float detail : new float[] {1f, 0f}) {
                    assertSameDensities("the light's reads (detail " + detail + ") at Wisps 2 against the march's at 0",
                        densities(run, out, 0f, 0f, 1f, detail),
                        densities(run, out, 2f, 0f, 1f, detail, 0f, false, 1f, true));
                }
                float[] strong = densities(run, out, 2f, 0f, 1f, 1f);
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
                float[] one = densities(run, out, 1f, 0f, 1f, 1f);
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
                // frays, the denser side too: not only where the density is under some value, with a step in it there.
                assertTrue(inner > 20, "the grid meets the denser side of edges (" + inner + " points)");
                assertTrue(innerMoved >= 0.1 * inner, "Wisps 1 moves " + innerMoved + " of " + inner
                    + " points of density 0.6 to 0.95 by more than 0.02");
                // The fibres last until the reads are half a billow apart (they are gone by a whole one, above).
                float[] apart0 = densities(run, out, 0f, 0.4f, 0f, 1f);
                float[] apart1 = densities(run, out, 1f, 0.4f, 0f, 1f);
                int apartMoved = 0;
                for (int i = 0; i < apart0.length; i++) {
                    apartMoved += apart1[i] != apart0[i] ? 1 : 0;
                }
                assertTrue(apartMoved > 0, "Wisps 1 changes the cloud at reads 0.4 billows apart");
                // The density stays continuous: on rows of points under half a block apart, no neighbours at Wisps 1
                // or 2 are further apart than the steepest neighbours at Wisps 0, plus 0.1.
                float zoom = 0.015625f;
                float steepest = steepest(densities(run, out, 0f, 0f, 1f, 1f, 0f, false, zoom, false));
                for (float w : new float[] {1f, 2f}) {
                    float jump = steepest(densities(run, out, w, 0f, 1f, 1f, 0f, false, zoom, false));
                    assertTrue(jump <= steepest + 0.1f, "Wisps " + w + ": neighbours " + jump + " apart, Wisps 0's at most "
                        + steepest);
                }
                // The upwind read (where the fray's downwind weight and the wear's trailing side look) points the way
                // the clouds come from: what lies that way now is what a point shows 50 s later (the shapes only drift
                // with the wind meanwhile).
                float[] later = densities(run, out, 0f, 0f, 1f, 0f, 50f, false, 1f, false);
                float[] upwind = densities(run, out, 0f, 0f, 1f, 0f, 50f, true, 1f, false);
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
                // And the clouds travel toward Wind Direction's heading, as the option's label says and as the water's
                // waves and the mist's patches do: what lies back against the heading now is here later.
                float[] behind = densities(run, out, 0f, 0f, 1f, 0f, 50f, 2f, 1f, false);
                int seenBehind = 0;
                int agreeBehind = 0;
                for (int i = 0; i < later.length; i++) {
                    if (later[i] > 0f || behind[i] > 0f) {
                        seenBehind++;
                        agreeBehind += Math.abs(later[i] - behind[i]) < 0.02f ? 1 : 0;
                    }
                }
                assertTrue(agreeBehind > 0.95 * seenBehind, "the clouds travel toward Wind Direction's heading: "
                    + agreeBehind + " of " + seenBehind + " points agree");
            }
        }
    }

    /** The anvils fixture (src/passfixtures/anvils.slang): the native march's Cumulus at a grid about a giant. */
    static final PassAssets ANVIL_DENSITY = path -> {
        if (path.equals("index.json")) {
            return "{\"anvils.density\": [\"\"]}".getBytes();
        }
        Path file = FIXTURES.resolve(path);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    };

    /**
     * The anvils fixture's grid about the giant three cells ahead of the camera (as in ClusterField.GIANTS: along the wind
     * from 1.5 cells upwind of it to 2.5 downwind, a cell either side), at height times the tropopause, with Anvils
     * set to anvils: the march's density there, or with only the anvil alone (cumulusAnvil).
     */
    static float[] anvilDensities(CloudCases.Run run, PassImage out, float anvils, float height, boolean only)
            throws Exception {
        return anvilDensities(run, out, anvils, height, only ? 1f : 0f);
    }

    /** As above, with what 2: how much of a giant the cluster map puts at each point (where the giant stands). */
    static float[] anvilDensities(CloudCases.Run run, PassImage out, float anvils, float height, float what)
            throws Exception {
        return anvilDensities(run, out, Map.of("agCloudMix2", new float[] {Float.NaN, Float.NaN, anvils, Float.NaN}),
            height, what);
    }

    /**
     * As above, with custom uniforms laid over the run's: for each name, the components that are not NaN (Anvils is
     * agCloudMix2.z, Giant Form agGiantForm.x, the day's coverage agAirMix.y).
     */
    static float[] anvilDensities(CloudCases.Run run, PassImage out, Map<String, float[]> set, float height,
                                  float what) throws Exception {
        try (SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), ANVIL_DENSITY, List.of(), null, null);
             PassPipeline pipeline = host.pipeline("anvils", "density", Map.of("QUALITY", run.c.quality()), "");
             PassBuffer block = new PassBuffer(vulkan.passDevice(Set.of()), "cloud frame", CloudFrame.SIZE, false,
                 true)) {
            float[] custom = run.pack.customUniforms().evaluate(run.state);
            for (Map.Entry<String, float[]> e : set.entrySet()) {
                int slot = run.pack.customUniforms().slots().get(e.getKey()) * 4;
                for (int i = 0; i < e.getValue().length; i++) {
                    if (!Float.isNaN(e.getValue()[i])) {
                        custom[slot + i] = e.getValue()[i];
                    }
                }
            }
            // The image the clouds read holds the giants' shares as this Giant Form lends them (shadowcomp4).
            run.lend(custom);
            CloudFrame.write(block.mapped(), run.state, run.view.width(), run.view.height(), custom,
                run.pack.customUniforms().slots());
            block.flush();
            long linear = host.linearSampler();
            ByteBuffer push = ByteBuffer.allocateDirect(20).order(ByteOrder.nativeOrder()).putFloat(3f).putFloat(0f)
                .putFloat(height).putFloat(20f).putFloat(what).flip();
            vulkan.run(commands -> {
                pipeline.bind(commands, block.buffer(), Map.of(
                    "densities", new Descriptor.Storage(out.view()),
                    "noise2d", new Descriptor.Sampled(run.noise.view(), vulkan.repeatSampler()),
                    "noise3d", new Descriptor.Sampled(run.images.get("cloud_noise_img").view(), linear),
                    "ground", new Descriptor.Sampled(run.images.get("cloud_smooth_img").view(), linear),
                    "held", new Descriptor.Sampled(run.images.get("cloud_held_img").view(), linear),
                    "clusters", new Descriptor.Sampled(run.images.get("cloud_cluster_now_img").view(), linear)));
                pipeline.push(commands, push);
                pipeline.dispatch(commands, out.width(), out.height());
                SpirvPasses.barrier(commands);
            });
        }
        ByteBuffer bytes = vulkan.download(out, 4);
        float[] values = new float[out.width() * out.height()];
        bytes.asFloatBuffer().get(values);
        return values;
    }

    /** Where along the wind the grid's points lie on average, weighted by values, in cluster cells from the giant's. */
    static float alongCentre(float[] values) {
        double sum = 0;
        double weighted = 0;
        for (int i = 0; i < values.length; i++) {
            // The grid's x runs along the wind from 1.5 cells upwind of the giant's cell to 2.5 downwind.
            sum += values[i];
            weighted += values[i] * (-1.5 + 4.0 * (i % GRID_WIDTH + 0.5) / GRID_WIDTH);
        }
        return (float) (weighted / sum);
    }

    /**
     * Anvils: a slab at 0.97 of the tropopause spreads downwind of a giant that reaches it (one giant alone in the sky,
     * ClusterField.LONE_GIANT), at most half as dense as the body, and nothing over the capped heads; out of its slab
     * Anvils changes nothing but the cap; at Anvils 0 there is none. (That GLSL and Slang agree on it is left to the
     * march cases, anvils-high and anvils-thunder.)
     */
    @Test
    void anvilsSpreadDownwindOfTallGiants() throws Exception {
        CloudCases.Case c = new CloudCases.Case("anvils-density", 2, 3, 0f, 0f, 9000, 12000, true,
            CloudCases.ClusterField.LONE_GIANT, CloudCases.START.y, 1f, 0f, Map.of());
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, GRID_WIDTH, GRID_HEIGHT));
            try (PassImage out = made[0]) {
                float[] anvil = anvilDensities(run, out, 1f, 0.97f, true);
                float[] on = anvilDensities(run, out, 1f, 0.97f, false);
                float[] off = anvilDensities(run, out, 0f, 0.97f, false);
                int seen = 0;
                int more = 0;
                for (int i = 0; i < anvil.length; i++) {
                    assertTrue(anvil[i] >= 0f && anvil[i] <= 0.5f, "the anvil is at most half dense: " + anvil[i]);
                    assertTrue(on[i] >= anvil[i] - 1e-6f, "the density holds the anvil: " + on[i] + " < " + anvil[i]);
                    seen += anvil[i] > 0.05f ? 1 : 0;
                    more += on[i] > off[i] + 0.05f ? 1 : 0;
                }
                assertTrue(seen > 200, "an anvil about the giant (" + seen + " points over 0.05)");
                assertTrue(more > 200, "Anvils 1 adds cloud where Anvils 0 had less (" + more + " points)");
                // It lies downwind of the giant: its middle well past the middle of the giant in the cluster map.
                float body = alongCentre(anvilDensities(run, out, 1f, 0.97f, 2f));
                float spread = alongCentre(anvil);
                assertTrue(spread > body + 0.25f, "the anvil's middle (" + spread + " cells) lies downwind of the giant's ("
                    + body + ")");
                for (float v : anvilDensities(run, out, 0f, 0.97f, true)) {
                    assertEquals(0f, v, "no anvil at Anvils 0");
                }
                for (float height : new float[] {0.85f, 1.1f, 1.2f}) {
                    for (float v : anvilDensities(run, out, 1f, height, true)) {
                        assertEquals(0f, v, "no anvil outside its slab, at " + height + " of the tropopause");
                    }
                }
                for (float v : anvilDensities(run, out, 2f, 1.1f, false)) {
                    assertEquals(0f, v, "nothing over the capped heads, at 1.1 of the tropopause");
                }
                // Out of the slab Anvils 2 is Anvils 1: only the cap (the same at any Anvils above 0) changes the body.
                assertSameDensities("Anvils 2 against 1 at 0.3 of the tropopause",
                    anvilDensities(run, out, 1f, 0.3f, false), anvilDensities(run, out, 2f, 0.3f, false));
            }
        }
    }

    /**
     * The anvil's shape, as a real one (report B2, C4): its outline fades (no rim where it starts, which drew box-shaped
     * lumps with sheer sides), its top is a flat lid at the tropopause, and its underside is the ragged side, rising
     * toward its thin edges (WMO: the upper part "nearly always flattened", mamma and virga beneath; an opaque anvil
     * near the storm with a transparent edge downwind).
     */
    @Test
    void anvilsFadeAtTheirEdgesAndLieFlatOnTop() throws Exception {
        CloudCases.Case c = new CloudCases.Case("anvils-shape", 2, 3, 0f, 0f, 9000, 12000, true,
            CloudCases.ClusterField.LONE_GIANT, CloudCases.START.y, 1f, 0f, Map.of());
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, GRID_WIDTH, GRID_HEIGHT));
            try (PassImage out = made[0]) {
                float[] amount = anvilDensities(run, out, 1f, 0.95f, 4f);
                float most = 0f;
                float jump = 0f;
                for (int y = 0; y < GRID_HEIGHT; y++) {
                    for (int x = 0; x < GRID_WIDTH; x++) {
                        float v = amount[y * GRID_WIDTH + x];
                        most = Math.max(most, v);
                        if (x + 1 < GRID_WIDTH) {
                            jump = Math.max(jump, Math.abs(v - amount[y * GRID_WIDTH + x + 1]));
                        }
                        if (y + 1 < GRID_HEIGHT) {
                            jump = Math.max(jump, Math.abs(v - amount[(y + 1) * GRID_WIDTH + x]));
                        }
                    }
                }
                assertTrue(most > 0.5f, "an anvil about the giant (" + most + ")");
                // Points 1/32 of a cell (40 blocks) apart: a fade over a few hundred blocks, as the cluster map's giant
                // fades (up to 0.14 a point here), not a rim (0.6 in one point before 2026-12-03).
                assertTrue(jump < 0.3f, "the anvil fades at its edges (largest step " + jump + ")");

                int heights = 41;
                float[][] slices = new float[heights][];
                for (int k = 0; k < heights; k++) {
                    slices[k] = anvilDensities(run, out, 1f, 0.84f + 0.005f * k, true);
                }
                double topSum = 0, topSq = 0, lowSum = 0, lowSq = 0;
                int columns = 0;
                for (int i = 0; i < GRID_WIDTH * GRID_HEIGHT; i++) {
                    int top = -1;
                    int low = -1;
                    float peak = 0f;
                    for (int k = 0; k < heights; k++) {
                        peak = Math.max(peak, slices[k][i]);
                        if (slices[k][i] > 0.02f) {
                            top = k;
                            low = low < 0 ? k : low;
                        }
                    }
                    if (peak > 0.1f) {
                        float t = 0.84f + 0.005f * top;
                        float l = 0.84f + 0.005f * low;
                        topSum += t;
                        topSq += t * t;
                        lowSum += l;
                        lowSq += l * l;
                        columns++;
                    }
                }
                assertTrue(columns > 200, "the anvil stands in the grid (" + columns + " columns)");
                double topMean = topSum / columns;
                double topSpread = Math.sqrt(Math.max(0, topSq / columns - topMean * topMean));
                double lowMean = lowSum / columns;
                double lowSpread = Math.sqrt(Math.max(0, lowSq / columns - lowMean * lowMean));
                String seen = String.format(" (top %.4f +- %.4f, underside %.4f +- %.4f of the tropopause)", topMean,
                    topSpread, lowMean, lowSpread);
                assertTrue(topMean > 0.975 && topMean < 1.01, "the top lies at the tropopause" + seen);
                assertTrue(topSpread < 0.006, "the top is flat" + seen);
                assertTrue(lowSpread > 2.5 * topSpread && lowSpread > 0.01, "the underside is the ragged side" + seen);
            }
        }
    }

    /**
     * Shelves: a giant carries its own shelf across its footprint (moved downwind), or none. Each cell's choice comes
     * from a hash of where it is, or with Giant Form on (as here) of the giant's size (cumulusShelfSeed), so the lone
     * giant is moved across eight cells of the world in turn, a different size in each; in none may a shelf lie only
     * along the edge toward a neighbouring cell (which drew straight lines in perspective, report B1), and some of them
     * carry one.
     */
    @Test
    void shelvesCoverTheirGiants() throws Exception {
        CloudCases.Case c = new CloudCases.Case("shelves", 2, 3, 0f, 0f, 9000, 12000, true,
            CloudCases.ClusterField.LONE_GIANT, CloudCases.START.y, 1f, 0f, Map.of("ANVILS", "0.0"));
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, GRID_WIDTH, GRID_HEIGHT));
            try (PassImage out = made[0]) {
                float cell = 1280f * run.pack.customUniforms().evaluate(run.state)[
                    run.pack.customUniforms().slots().get("agCumulus") * 4];
                int carrying = 0;
                StringBuilder seen = new StringBuilder();
                for (int k = 0; k < 8; k++) {
                    run.camera.set(CloudCases.START.x + k * cell, CloudCases.START.y, CloudCases.START.z + (k % 3) * cell);
                    run.state = CloudCases.frame(c, run.view, 0, run.camera, run.camera);
                    run.clusters(CloudCases.ClusterField.loneGiant(12f + 2f * k));
                    float[] giant = anvilDensities(run, out, 0f, 0.5f, 2f);
                    float[] shelf = anvilDensities(run, out, 0f, 0.5f, 3f);
                    int under = 0;
                    int covered = 0;
                    int anywhere = 0;
                    for (int i = 0; i < giant.length; i++) {
                        anywhere += shelf[i] > 0.05f ? 1 : 0;
                        if (giant[i] > 0.6f) {
                            under++;
                            covered += shelf[i] > 0.05f ? 1 : 0;
                        }
                    }
                    seen.append(String.format(" [%d: %d of %d, %d in all]", k, covered, under, anywhere));
                    assertTrue(under > 50, "the giant stands in the grid" + seen);
                    assertTrue(anywhere == 0 || covered >= under / 2,
                        "a shelf covers its giant or is not there, never a strip along a cell's edge:" + seen);
                    carrying += anywhere > 0 ? 1 : 0;
                }
                assertTrue(carrying > 0, "some giants carry shelves:" + seen);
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

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"cloud_histd1_img", "cloud_cluster_now_img"})
    void aMissingImageTurnsThePassOff(String missing) throws Exception {
        CloudCases.Case c = CloudCases.find("half-medium-noon");
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); Port port = new Port(run, true)) {
            run.frames(2, CloudCases.Path.STILL, frame -> port.frame(frame));
            assertTrue(port.host.failures().isEmpty(), port.host.failures().toString());
            // The pack's image goes (as when it can no longer be made): the next frame turns the pass off.
            port.outputs.remove(missing);
            run.frames(1, CloudCases.Path.STILL, frame -> port.frame(frame));
            assertEquals(List.of(), port.host.running());
            assertEquals(1, port.host.failures().size(), port.host.failures().toString());
            String failure = port.host.failures().get(0);
            assertTrue(failure.startsWith("cloudmarch is off") && failure.contains(missing), failure);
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
    void aHorizonChangeMakesNoShaderModule() throws Exception {
        dev.afterglow.core.PassManifest manifest = dev.afterglow.core.PassManifest.parse(
            new String(ASSETS.read("cloudmarch/march.json"), java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(manifest.constants().stream().anyMatch(k -> k.name().equals("HORIZON")),
            "the far surface is a specialisation constant of the march: " + manifest.constants());
        CloudCases.Case c = CloudCases.find("half-medium-noon");
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            try (Port on = new Port(run, true, Port.constants(c), Set.of())) {
                assertEquals(List.of("cloudmarch"), on.host.running());
            }
            int made = SpirvPasses.modulesMade();
            Map<String, Integer> off = new java.util.HashMap<>(Port.constants(c));
            off.put("HORIZON", 0);
            try (Port second = new Port(run, true, off, Set.of())) {
                assertEquals(List.of("cloudmarch"), second.host.running());
            }
            assertEquals(made, SpirvPasses.modulesMade(), "Far Horizon off makes a pipeline, no shader module");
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

    @Test
    void packLookShowsTheSkyBehindTheClouds() throws Exception {
        // The pack-look picture's plumbing: the sky really drawn (a blue noon sky, not the black of unset uniforms),
        // the clouds laid over it, the exposure pass's meter read, the finish in display range.
        CloudCases.Case c = new CloudCases.Case("look", 3, 3, 0f, 0f, 6000, 12000, true,
            CloudCases.ClusterField.MIXED, 66f, 1f, 0f, Map.of());
        CloudCases.View view = CloudCases.View.sky(96, 54, 20f, 70f);
        try (CloudCases.Run run = CloudCases.Run.look(vulkan, c, view, Map.of("FOG_DENSITY", "0.0"))) {
            run.frames(4, CloudCases.Path.STILL);
            PackLook.Look look = PackLook.render(run);
            int clear = 0;
            int cloudy = 0;
            for (int y = 0; y < view.height(); y++) {
                for (int x = 0; x < view.width(); x++) {
                    int i = (y * view.width() + x) * 4;
                    for (int k = 0; k < 4; k++) {
                        assertTrue(Float.isFinite(look.linear()[i + k]) && look.linear()[i + k] >= 0f,
                            "linear " + x + "," + y + " is " + look.linear()[i + k]);
                        assertTrue(look.shown()[i + k] >= 0f && look.shown()[i + k] <= 1f,
                            "shown " + x + "," + y + " is " + look.shown()[i + k]);
                    }
                    float alpha = look.linear()[i + 3];
                    if (alpha == 0f && CloudCases.viewDirection(view, x, y).y > 0.05f) {
                        clear++;
                        // About 0.39 in blue on llvmpipe; the high cloud and stars alone, without the sky, give 0.09.
                        assertTrue(look.linear()[i + 2] > look.linear()[i] && look.linear()[i + 2] > 0.15f,
                            "a blue noon sky at " + x + "," + y + ": " + look.linear()[i + 2]);
                    } else if (alpha > 0.5f) {
                        cloudy++;
                    }
                }
            }
            assertTrue(clear > 0, "some clear sky");
            assertTrue(cloudy > 0, "some cloud");
            assertTrue(look.exposure() > 0f, "metered " + look.exposure());
        }
    }

    /**
     * The pack-look picture of a run made with CloudCases.Run.look, after its frames: the clouds over the pack's own sky
     * (deferred2_a, as gbuffers_skybasic and deferred2 draw them), metered by Afterglow's exposure pass with the frame
     * block the game would write (PassFrame.write; one metering, which is the settled exposure: the pass takes it whole
     * on its first frame), then finished by the pack's lib/finish.glsl (deferred2_b). Left out: the composites between
     * deferred2 and final, and bloom. linear is the picture before exposure (cover in alpha), shown the display values.
     */
    static final class PackLook {
        record Look(float[] linear, float exposure, float adapted, float[] shown) {}

        static Look render(CloudCases.Run run) throws Exception {
            int w = run.view.width();
            int h = run.view.height();
            run.writeUniforms();
            vulkan.run(commands -> run.compose.dispatch(commands, run.uniforms, run.textures(), run.images, run.linear,
                w, h));
            float[] linear = run.rgba("cloud_look_img");
            float[] metered = meter(run, linear, w, h);
            ByteBuffer texel = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
            texel.putShort(0, Float.floatToFloat16(metered[0])).putShort(2, Float.floatToFloat16(metered[1]));
            vulkan.upload(run.images.get("cloud_look_exposure_img"), texel);
            vulkan.run(commands -> run.finish.dispatch(commands, run.uniforms, run.textures(), run.images, run.linear,
                w, h));
            return new Look(linear, metered[0], metered[1], run.rgba("cloud_look_img"));
        }

        /** {exposure, adapted log2 brightness}: the exposure pass run once over the picture, as before final. */
        static float[] meter(CloudCases.Run run, float[] linear, int w, int h) throws Exception {
            NativePassesDeviceTest.Outputs outputs = new NativePassesDeviceTest.Outputs();
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "exposure_img",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16A16_SFLOAT, 1, 1));
            outputs.images.put("exposure_img", made[0]);
            PassImage picture = vulkan.image("picture", w, h, linear);
            PassBuffer frame = new PassBuffer(vulkan.passDevice(Set.of()), "frame", dev.afterglow.core.PassFrame.SIZE,
                false, true);
            dev.afterglow.core.PassFrame.write(frame.mapped(), run.state, w, h, run.custom,
                run.pack.customUniforms().slots());
            frame.flush();
            try (SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), NativePassesDeviceTest.ASSETS,
                    List.of(new dev.afterglow.core.NativePasses.PassRequest("exposure", "exposure_img",
                        Map.of("DIMENSION", 0))), outputs,
                    (request, hst, o) -> new ExposurePass(request, hst, o, line -> { }))) {
                assertEquals(List.of(), host.failures());
                vulkan.run(commands -> host.dispatchAll(new NativePass.Context(commands,
                    new Descriptor.Sampled(picture.view(), host.linearSampler()), frame.buffer(), w, h),
                    NativePass.Timer.NONE));
                assertEquals(List.of(), host.failures());
                float[] texel = vulkan.read(made[0]);
                return new float[] {texel[0], texel[1]};
            } finally {
                picture.close();
                frame.close();
                made[0].close();
            }
        }
    }

    /**
     * Not a check: pictures of the clouds to look at, from the GLSL reference and the native pass side by side, for
     * finding what a picture in the game shows without the game (whose cluster births change with the frame time).
     * Runs only with AFTERGLOW_CLOUD_VIEWS set to a folder; writes NAME-glsl.png and NAME-native.png there. Each view
     * is a frame of sky only, the camera looking along +x, over the case's synthetic cluster field (which moves with
     * the camera: GIANTS has giants about 3 and 5 cells, some 3,800 and 6,400 blocks, ahead). The picture is the
     * history after the frames, laid over a plain sky colour and eased into 8 bits; NAME-native-raw.png is the native
     * pass's last march alone. NAME-pack.png is the GLSL history as a player would see it: over the pack's own sky
     * (sky colour, sun disc, stars, high cloud, the far surface), metered by the exposure pass and finished by the
     * pack's final curve (PackLook; no bloom, no composites). AFTERGLOW_CLOUD_VIEWS_ONLY=NAME,NAME draws only those
     * views.
     */
    @Test
    void rendersViews() throws Exception {
        String folder = System.getenv("AFTERGLOW_CLOUD_VIEWS");
        assumeTrue(folder != null && !folder.isEmpty(), "set AFTERGLOW_CLOUD_VIEWS to a folder to render the views");
        Path out = Path.of(folder);
        Files.createDirectories(out);
        String only = System.getenv("AFTERGLOW_CLOUD_VIEWS_ONLY");
        for (CloudView v : CloudView.all()) {
            if (only != null && !only.isEmpty() && !java.util.Arrays.asList(only.split(",")).contains(v.name())) {
                continue;
            }
            CloudCases.Case c = new CloudCases.Case(v.name(), 3, v.quality(), 0f, v.thunder(), v.worldTime(), 12000,
                true, v.field(), v.cameraY(), 1f, v.rain(), Map.of());
            CloudCases.View view = CloudCases.View.sky(v.width(), v.height(), v.pitch(), v.fov());
            // AFTERGLOW_CLOUD_VIEWS_OPTIONS="NAME=value,..." is laid over every view's options (to try a change on
            // all of them without editing the list).
            Map<String, String> options = new java.util.LinkedHashMap<>(v.options());
            String extra = System.getenv("AFTERGLOW_CLOUD_VIEWS_OPTIONS");
            if (extra != null && !extra.isBlank()) {
                for (String pair : extra.split(",")) {
                    String[] kv = pair.split("=", 2);
                    options.put(kv[0].trim(), kv[1].trim());
                }
            }
            try (CloudCases.Run run = CloudCases.Run.look(vulkan, c, view, options);
                 Port port = new Port(run, true)) {
                int[] last = new int[1];
                run.frames(v.frames(), CloudCases.Path.STILL, frame -> {
                    port.frame(frame);
                    last[0] = frame;
                });
                String pair = (last[0] & 1) == 0 ? "0" : "1";
                writeView(out.resolve(v.name() + "-glsl.png"),
                    vulkan.read(run.images.get("cloud_hist" + pair + "_img")), view);
                writeView(out.resolve(v.name() + "-native.png"),
                    vulkan.read(port.images.get("cloud_hist" + pair + "_img")), view);
                // And the last frame's march alone, before the history builds on it.
                writeView(out.resolve(v.name() + "-native-raw.png"), vulkan.read(port.images.get("cloud_raw_img")),
                    view);
                PackLook.Look look = PackLook.render(run);
                writeShown(out.resolve(v.name() + "-pack.png"), look.shown(), view);
                System.out.printf("view %s: exposure %.3f, adapted %.2f%n", v.name(), look.exposure(), look.adapted());
            }
        }
    }

    /**
     * A view rendersViews draws: frame size, pitch (degrees up), field of view (degrees tall), camera height, quality,
     * time, field, options, frames.
     */
    record CloudView(String name, int width, int height, float pitch, float fov, float cameraY, int quality,
                     int worldTime, CloudCases.ClusterField field, Map<String, String> options, int frames,
                     float rain, float thunder) {
        /** Without rain or thunder. */
        CloudView(String name, int width, int height, float pitch, float fov, float cameraY, int quality,
                  int worldTime, CloudCases.ClusterField field, Map<String, String> options, int frames) {
            this(name, width, height, pitch, fov, cameraY, quality, worldTime, field, options, frames, 0f, 0f);
        }

        static List<CloudView> all() {
            Map<String, String> giants = Map.of("NEAR_CLOUDS", "0.0", "FAR_CLOUDS", "2.0");
            Map<String, String> giantsClear = Map.of("NEAR_CLOUDS", "0.0", "FAR_CLOUDS", "2.0", "FOG_DENSITY", "0.0");
            CloudCases.ClusterField far = CloudCases.ClusterField.GIANTS;
            CloudCases.ClusterField near = CloudCases.ClusterField.GIANT_NEAR;
            List<CloudView> views = new java.util.ArrayList<>();
            // Each weather type locked at the default Weather Variety (Mild), and Variety off: a low look at 15:00
            // (Building's towers grown), the haze left on, over the clusters the pack's own keeper seeds by the type's
            // rules. The plain sky behind shows none of the type's sky colour.
            String[] types = {"off", "clear", "fair", "high-fluff", "hazy", "building", "grey-sheet", "overcast",
                "unsettled"};
            for (int k = 0; k < types.length; k++) {
                Map<String, String> o = k == 0 ? Map.of("WEATHER_VARIETY", "0") : Map.of("WEATHER_LOCK", String.valueOf(k));
                views.add(new CloudView("weather-" + k + "-" + types[k], 640, 360, 8f, 70f, 66f, 3, 9000,
                    CloudCases.ClusterField.KEEPER, o, 8));
            }
            views.addAll(List.of(
                new CloudView("giants-ground", 640, 360, 2f, 70f, 66f, 3, 9000, far, giants, 8),
                new CloudView("giants-ground-fog0", 640, 360, 2f, 70f, 66f, 3, 9000, far, giantsClear, 8),
                new CloudView("giants-y400", 640, 360, -2f, 70f, 400f, 3, 9000, far, giants, 8),
                new CloudView("giants-y400-fog0", 640, 360, -2f, 70f, 400f, 3, 9000, far, giantsClear, 8),
                // The giant two cells ahead, its lower part (from the base up past the lowest eighth) close up.
                new CloudView("giant-near-base", 640, 360, 6f, 20f, 66f, 3, 9000, near, giants, 8),
                new CloudView("giant-near-base-fog0", 640, 360, 6f, 20f, 66f, 3, 9000, near, giantsClear, 8),
                // The giant three cells ahead from the ground, looking up at its head (Giant Form's head, above 0.75
                // of the tropopause) and the anvil.
                new CloudView("giant-head-fog0", 640, 360, 42f, 60f, 66f, 3, 9000, far, giantsClear, 8),
                // The giant three cells ahead from above the near towers' tops, level with its lower part.
                new CloudView("giant-side-fog0", 640, 360, -1f, 20f, 450f, 3, 9000, far, giantsClear, 8),
                // The same giants with Giant Merge off: their cluttered edges left as the small shapes draw them.
                new CloudView("giant-near-base-fog0-merge0", 640, 360, 6f, 20f, 66f, 3, 9000, near,
                    Map.of("NEAR_CLOUDS", "0.0", "FAR_CLOUDS", "2.0", "FOG_DENSITY", "0.0", "GIANT_MERGE", "0.0"), 8),
                new CloudView("giant-side-fog0-merge0", 640, 360, -1f, 20f, 450f, 3, 9000, far,
                    Map.of("NEAR_CLOUDS", "0.0", "FAR_CLOUDS", "2.0", "FOG_DENSITY", "0.0", "GIANT_MERGE", "0.0"), 8),
                new CloudView("giants-ground-fog0-merge0", 640, 360, 2f, 70f, 66f, 3, 9000, far,
                    Map.of("NEAR_CLOUDS", "0.0", "FAR_CLOUDS", "2.0", "FOG_DENSITY", "0.0", "GIANT_MERGE", "0.0"), 8),
                new CloudView("puffs-ground", 640, 360, 25f, 70f, 66f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0"), 8),
                new CloudView("puffs-above", 640, 360, -20f, 70f, 420f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0"), 8),
                new CloudView("puffs-ground-variety0", 640, 360, 25f, 70f, 66f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "SIZE_VARIETY", "0.0"), 8),
                new CloudView("puffs-above-variety0", 640, 360, -20f, 70f, 420f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "SIZE_VARIETY", "0.0"), 8),
                new CloudView("puffs-ground-variety2", 640, 360, 25f, 70f, 66f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "SIZE_VARIETY", "2.0"), 8),
                new CloudView("puffs-above-variety2", 640, 360, -20f, 70f, 420f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "SIZE_VARIETY", "2.0"), 8),
                new CloudView("puffs-ground-puff0", 640, 360, 25f, 70f, 66f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "CLOUD_PUFFINESS", "0.0"), 8),
                new CloudView("puffs-above-puff0", 640, 360, -20f, 70f, 420f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "CLOUD_PUFFINESS", "0.0"), 8),
                new CloudView("puffs-ground-puff2", 640, 360, 25f, 70f, 66f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "CLOUD_PUFFINESS", "2.0"), 8),
                new CloudView("puffs-above-puff2", 640, 360, -20f, 70f, 420f, 3, 6000, CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0", "CLOUD_PUFFINESS", "2.0"), 8)));
            // What the report on real clouds asked to see (its A2): rain, thunder, every Cloud Quality, the fair day
            // at dawn, at sunset and overhead. The keeper's views at another time see the clusters it seeds then.
            CloudCases.ClusterField keeper = CloudCases.ClusterField.KEEPER;
            Map<String, String> fair = Map.of("WEATHER_LOCK", "2");
            views.addAll(List.of(
                new CloudView("rain-fair", 640, 360, 8f, 70f, 66f, 3, 9000, keeper, fair, 8, 1f, 0f),
                new CloudView("thunder-giants", 640, 360, 2f, 70f, 66f, 3, 9000, far, giants, 8, 1f, 1f),
                new CloudView("fair-dawn", 640, 360, 8f, 70f, 66f, 3, 23500, keeper, fair, 8),
                new CloudView("fair-sunset", 640, 360, 8f, 70f, 66f, 3, 12500, keeper, fair, 8),
                new CloudView("fair-noon-up", 640, 360, 60f, 70f, 66f, 3, 6000, keeper, fair, 8)));
            for (int quality = 1; quality <= 4; quality++) {
                views.add(new CloudView("quality-" + quality, 640, 360, 25f, 70f, 66f, quality, 6000,
                    CloudCases.ClusterField.MIXED, Map.of("FOG_DENSITY", "0.0"), 8));
            }
            return views;
        }
    }

    /** Writes display values (0 to 1, already through the display's power) as 8 bits. */
    static void writeShown(Path file, float[] rgba, CloudCases.View view) throws java.io.IOException {
        int w = view.width();
        int h = view.height();
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(w, h,
            java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = (y * w + x) * 4;
                int rgb = 0;
                for (int k = 0; k < 3; k++) {
                    rgb = rgb << 8 | Math.round(Math.min(Math.max(rgba[i + k], 0f), 1f) * 255f);
                }
                image.setRGB(x, h - 1 - y, rgb);
            }
        }
        javax.imageio.ImageIO.write(image, "png", file.toFile());
    }

    /** Writes an rgba history image (premultiplied colour, cover in alpha) over a plain sky, eased into 8 bits. */
    static void writeView(Path file, float[] rgba, CloudCases.View view) throws java.io.IOException {
        int w = view.width();
        int h = view.height();
        float[] sky = {0.18f, 0.26f, 0.42f};
        java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(w, h,
            java.awt.image.BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int i = (y * w + x) * 4;
                int rgb = 0;
                for (int k = 0; k < 3; k++) {
                    float v = rgba[i + k] + sky[k] * (1f - Math.min(Math.max(rgba[i + 3], 0f), 1f));
                    float mapped = 1f - (float) Math.exp(-Math.max(v, 0f) * 1.5f);
                    rgb = rgb << 8 | Math.round(Math.min(mapped, 1f) * 255f);
                }
                // Texel row 0 is the bottom: the pack works out a texel's direction with y up.
                image.setRGB(x, h - 1 - y, rgb);
            }
        }
        javax.imageio.ImageIO.write(image, "png", file.toFile());
    }

    /** The lone giant's custom uniforms for the Giant Form tests: no anvil, Giant Form form, the day's coverage cover. */
    static Map<String, float[]> giantForm(float form, float cover) {
        return giantForm(form, cover, 0f);
    }

    /** As above, with Anvils (which also caps the giant's head at the tropopause). */
    static Map<String, float[]> giantForm(float form, float cover, float anvils) {
        float n = Float.NaN;
        return Map.of("agCloudMix2", new float[] {n, n, anvils, n}, "agGiantForm", new float[] {form},
            "agAirMix", new float[] {n, cover, n, n});
    }

    /** How many of the points the cluster map gives the giant are cloud (density over 0.05) in a slice. */
    static float fill(float[] slice, float[] footprint) {
        int cloud = 0;
        int foot = 0;
        for (int i = 0; i < slice.length; i++) {
            foot += footprint[i] > 0.01f ? 1 : 0;
            cloud += slice[i] > 0.05f ? 1 : 0;
        }
        return cloud / (float) foot;
    }

    /**
     * Giant Form (report C3, docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md): a giant is a storm
     * tower whose stem stays broad up to the tropopause, where today it is a cone gone by 0.6 of it. The share of the
     * giant's footprint that is cloud, by height as a share of the tropopause, at the design's targets: 40-50 % at the
     * base, 30-40 % half way up (42 since the wear on a giant's flanks was calmed: the scraps it tore off were part
     * of the tuning), 15-30 % at 0.9 (Anvils 0, so the body alone), none above the head Anvils caps. And the giant keeps
     * its bulk on a thin day (coverage 0.36): within 5 points of an ordinary day's at every height. (Today: 34 %, 4.4 %,
     * 0 at coverage 1, and 2 % at the base at 0.36.) The footprint is the cluster map's at the same Giant Form, with
     * the shares the giant lends its neighbours (stage 3, shadowcomp4), on the wide grid that holds all of it; until
     * stage 3 it was Giant Form 0's, a cell wide, on the narrow grid.
     */
    @Test
    void giantsFillTheirTowerToTheTropopause() throws Exception {
        CloudCases.Case c = new CloudCases.Case("giant-form", 2, 3, 0f, 0f, 9000, 12000, true,
            CloudCases.ClusterField.LONE_GIANT, CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, WIDE_GRID, WIDE_GRID));
            try (PassImage out = made[0]) {
                float[] footprint = anvilDensities(run, out, giantForm(1f, 1f), 0.3f, WIDE + 2f);
                float[] heights = {0.05f, 0.5f, 0.9f};
                float[][] range = {{0.40f, 0.50f}, {0.30f, 0.42f}, {0.15f, 0.30f}};
                StringBuilder seen = new StringBuilder();
                float[] full = new float[heights.length];
                float[] thin = new float[heights.length];
                for (int k = 0; k < heights.length; k++) {
                    full[k] = fill(anvilDensities(run, out, giantForm(1f, 1f), heights[k], WIDE), footprint);
                    thin[k] = fill(anvilDensities(run, out, giantForm(1f, 0.36f), heights[k], WIDE), footprint);
                    seen.append(String.format(" %.2f: %.3f (thin day %.3f);", heights[k], full[k], thin[k]));
                }
                for (int k = 0; k < heights.length; k++) {
                    assertTrue(full[k] >= range[k][0] && full[k] <= range[k][1], "the giant's fill at " + heights[k]
                        + " of the tropopause is " + full[k] + ", not " + range[k][0] + "-" + range[k][1] + ":" + seen);
                    assertTrue(Math.abs(thin[k] - full[k]) <= 0.05f, "on a thin day the giant keeps its bulk at "
                        + heights[k] + ":" + seen);
                }
                assertEquals(0f, fill(anvilDensities(run, out, giantForm(1f, 1f, 1f), 1.1f, WIDE), footprint),
                    "nothing over the capped head, at 1.1 of the tropopause");
            }
        }
    }

    /** The wide grid at 10 blocks a texel (Cumulus Size 1): 128 texels a cell, the giant's middle at the middle. */
    static final int WIDE_FINE = 640;
    /**
     * How far round a giant's middle the slice tests measure its skin, in cells: 0.9 until stage 3 (a giant a cell
     * wide), 1.3 since its neighbours' lent shares widened it about 1.4 times.
     */
    static final float GIANT_REACH = 1.3f;

    /** giantStemsAreBroad's limit: the stem at least this share of the tropopause wide (1 : 1.5). */
    static final float STEM_WIDTH = 1f / 1.5f;

    /** The anvils fixture's wide grid (any mode plus WIDE): 2.5 cells either side of the giant's middle each way. */
    static final float WIDE = 20f;
    /** The wide grid's texels each way (5 cells: 25 blocks a texel at Cumulus Size 1). */
    static final int WIDE_GRID = 256;

    /** The tropopause's height above the cloud base, in blocks, as cumulusTropopause gives it (no thunder). */
    static float tropopause(CloudCases.Run run) {
        float[] cu = run.pack.customUniforms().evaluate(run.state);
        Map<String, Integer> slots = run.pack.customUniforms().slots();
        float size = cu[slots.get("agCloudMix") * 4 + 1] > 0f
            ? Math.clamp(1f + 29f * cu[slots.get("agCloudMix2") * 4 + 1], 1f, 30f) : 1.5f;
        return 0.6f * Math.max(40f * cu[slots.get("agClouds") * 4 + 3], 150f * cu[slots.get("agCumulus") * 4 + 2] * size);
    }

    /**
     * Giant Form, stage 3: a giant's stem is broad, at least two thirds as wide as the giant is tall (the design's goal 5,
     * 1 : 1.5; a real storm cell's stem is about as wide as the cloud is deep, Stull, Practical Meteorology ch. 14).
     * shadowcomp4 lends each of the giant's eight neighbours a share of it, so its stem, as the diameter of a disc of
     * the area its slice holds (density over 0.05, wide grid), is at least STEM_WIDTH of the tropopause at its base and
     * half way up. (Before: 1,332 and 472 blocks against a tropopause of about 2,700: one cell, blended.) At Giant Form 0
     * nothing is lent: the stem is as before, under half of it.
     */
    @Test
    void giantStemsAreBroad() throws Exception {
        CloudCases.Case c = new CloudCases.Case("giant-width", 2, 3, 0f, 0f, 9000, 12000, true,
            CloudCases.ClusterField.LONE_GIANT, CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, WIDE_GRID, WIDE_GRID));
            try (PassImage out = made[0]) {
                float cell = 1280f * run.pack.customUniforms().evaluate(run.state)[
                    run.pack.customUniforms().slots().get("agCumulus") * 4];
                float texel = 5f * cell / WIDE_GRID;
                float tropopause = tropopause(run);
                StringBuilder seen = new StringBuilder(String.format(" (tropopause %.0f blocks;", tropopause));
                float[][] stems = new float[2][2];
                float[] heights = {0.05f, 0.5f};
                for (int f = 0; f < 2; f++) {
                    for (int k = 0; k < heights.length; k++) {
                        float[] slice = anvilDensities(run, out, giantForm(f, 1f, 0f), heights[k], WIDE);
                        int area = 0;
                        for (float v : slice) {
                            area += v > 0.05f ? 1 : 0;
                        }
                        stems[f][k] = (float) (2.0 * Math.sqrt(area / Math.PI)) * texel;
                        seen.append(String.format(" Giant Form %d at %.2f: %.0f;", f, heights[k], stems[f][k]));
                    }
                }
                seen.append(")");
                System.out.println("giantStemsAreBroad:" + seen);
                for (int k = 0; k < heights.length; k++) {
                    assertTrue(stems[1][k] >= STEM_WIDTH * tropopause, "the giant's stem at " + heights[k]
                        + " of the tropopause is broad" + seen);
                    assertTrue(stems[0][k] < 0.5f * tropopause, "at Giant Form 0 the stem is as before" + seen);
                }
            }
        }
    }

    /**
     * How ragged a slice's cloud is (density over 0.05, on a grid width wide): the length of its outline (edges between
     * cloud and clear points) against the outline of one disc of the same area. A lone round cloud is about 1.3 (the
     * grid's steps); foam, many small scraps and a ragged edge, is several times that.
     */
    static float roughness(float[] slice, int width) {
        int height = slice.length / width;
        int area = 0;
        int edges = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean in = slice[y * width + x] > 0.05f;
                area += in ? 1 : 0;
                if (x + 1 < width && in != slice[y * width + x + 1] > 0.05f) {
                    edges++;
                }
                if (y + 1 < height && in != slice[(y + 1) * width + x] > 0.05f) {
                    edges++;
                }
            }
        }
        return area == 0 ? 0f : edges / (float) (2.0 * Math.sqrt(Math.PI * area));
    }

    /**
     * Giant Form calms a giant's small bumps (amplitude falling with size: H 0.82 for its large shapes, 0.65 below its
     * columns), so its slices are a tower's, not foam: at 0.2 and 0.4 of the tropopause, on a grid 10 blocks apart,
     * its outline is under 0.6 of Giant Form 0's against the area it holds (roughness).
     */
    @Test
    void giantsAreTowersNotFoam() throws Exception {
        CloudCases.Case c = new CloudCases.Case("giant-foam", 2, 3, 0f, 0f, 9000, 12000, true,
            CloudCases.ClusterField.LONE_GIANT, CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            int width = 4 * GRID_WIDTH;
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, width, 4 * GRID_HEIGHT));
            try (PassImage out = made[0]) {
                for (float height : new float[] {0.2f, 0.4f}) {
                    float before = roughness(anvilDensities(run, out, giantForm(0f, 1f), height, 0f), width);
                    float now = roughness(anvilDensities(run, out, giantForm(1f, 1f), height, 0f), width);
                    assertTrue(now > 0f && now < 0.6f * before, "the giant's outline at " + height
                        + " of the tropopause: " + now + " against " + before + " at Giant Form 0");
                }
            }
        }
    }

    /** The mask (density over 0.05) eroded (grow false) or dilated (grow true) by a disc radius r texels wide. */
    static boolean[] morph(boolean[] mask, int width, int r, boolean grow) {
        int height = mask.length / width;
        boolean[] out = new boolean[mask.length];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean v = !grow;
                for (int dy = -r; dy <= r && v != grow; dy++) {
                    for (int dx = -r; dx <= r; dx++) {
                        if (dx * dx + dy * dy > r * r) {
                            continue;
                        }
                        int xx = x + dx;
                        int yy = y + dy;
                        // Outside the grid is clear sky.
                        boolean m = xx >= 0 && yy >= 0 && xx < width && yy < height && mask[yy * width + xx];
                        if (m == grow) {
                            v = grow;
                            break;
                        }
                    }
                }
                out[y * width + x] = v;
            }
        }
        return out;
    }

    /**
     * How deep the shapes smaller than a disc r texels wide carve a slice's outline (density over 0.05, on a grid width
     * wide): the points the slice's cloud gains or loses when every bump narrower than the disc is opened away and
     * every notch narrower than it closed, against the length of the outline (edges between cloud and clear points),
     * so in texels; counted within radius texels of cx, cy only. An outline drawn by large shapes alone is near 0; one carved into bumps and notches that size is
     * deep.
     */
    static float smallRelief(float[] slice, int width, int r, int cx, int cy, float radius) {
        boolean[] mask = new boolean[slice.length];
        for (int i = 0; i < slice.length; i++) {
            mask[i] = slice[i] > 0.05f;
        }
        boolean[] smooth = morph(morph(mask, width, r, false), width, r, true);
        smooth = morph(morph(smooth, width, r, true), width, r, false);
        int height = mask.length / width;
        int changed = 0;
        int edges = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) > radius * radius) {
                    continue;
                }
                int i = y * width + x;
                changed += mask[i] != smooth[i] ? 1 : 0;
                if (x + 1 < width && mask[i] != mask[i + 1]) {
                    edges++;
                }
                if (y + 1 < height && mask[i] != mask[i + width]) {
                    edges++;
                }
            }
        }
        return edges == 0 ? 0f : changed / (float) edges;
    }

    /**
     * A giant's skin is a storm tower's, not puffs (Giant Form, report C3, "The dapples" in
     * docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md). Seen close in rendersViews
     * (giant-side-fog0) the wall was dappled with 30-60-block recesses: where a giant faces puffs or clear sky its blended
     * tower amount falls across the outer part of its disc, and the giant share it scaled let the puffs' 80-block
     * billows and a tower's shapes set its outline there. Level slices at 0.2 and 0.5 of the tropopause, 10 blocks a
     * texel, of the lone giant and of the GIANTS field's, within GIANT_REACH cells of the giant's middle (the puffs and towers
     * beyond keep their billows): the shapes narrower than 100 blocks (a disc of radius 5) carve the outline at most
     * RELIEF texels deep on average.
     */
    @Test
    void giantSkinsAreNotPuffs() throws Exception {
        StringBuilder seen = new StringBuilder();
        float most = 0f;
        CloudCases.ClusterField[] fields = {CloudCases.ClusterField.LONE_GIANT, CloudCases.ClusterField.GIANTS};
        for (CloudCases.ClusterField field : fields) {
            CloudCases.Case c = new CloudCases.Case("giant-skin", 2, 3, 0f, 0f, 9000, 12000, true, field,
                CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
            try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
                PassImage[] made = new PassImage[1];
                int width = WIDE_FINE;
                vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                    org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, width, width));
                try (PassImage out = made[0]) {
                    for (float height : new float[] {0.2f, 0.5f}) {
                        // The fixture's wide grid: 2.5 cells either side of the giant's middle; 128 texels a cell.
                        float relief = smallRelief(anvilDensities(run, out, giantForm(1f, 1f), height, WIDE), width, 5,
                            WIDE_FINE / 2, WIDE_FINE / 2, GIANT_REACH * 128f);
                        seen.append(String.format(" %s at %.1f: %.3f;", field, height, relief));
                        most = Math.max(most, relief);
                    }
                }
            }
        }
        System.out.println("giantSkinsAreNotPuffs:" + seen);
        assertTrue(most <= RELIEF, "the giant's outline is carved by small shapes:" + seen);
    }

    /**
     * A giant's head is soft above the freezing height (Giant Form stage 2, calvus: "a whitish mass without sharp
     * outlines", WMO; docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md, "Stage 2: the head"). Level
     * slices of the lone giant and the GIANTS field's, 10 blocks a texel, within GIANT_REACH cells of the giant's middle: how
     * soft the edge is (the points neither clear nor solid, density 0.05 to 0.95, against the outline's length) at
     * 0.9 of the tropopause, against the same giant's at 0.5, below the freezing height. Before the head, the edge
     * grew firmer toward the top (the towers' rule): 0.89 and 1.07 times the stem's.
     */
    @Test
    void giantHeadsAreSoftAboveTheFreezingHeight() throws Exception {
        StringBuilder seen = new StringBuilder();
        boolean soft = true;
        CloudCases.ClusterField[] fields = {CloudCases.ClusterField.LONE_GIANT, CloudCases.ClusterField.GIANTS};
        for (CloudCases.ClusterField field : fields) {
            CloudCases.Case c = new CloudCases.Case("giant-head", 2, 3, 0f, 0f, 9000, 12000, true, field,
                CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
            try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
                PassImage[] made = new PassImage[1];
                int width = WIDE_FINE;
                vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                    org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, width, width));
                try (PassImage out = made[0]) {
                    float below = softness(anvilDensities(run, out, giantForm(1f, 1f), 0.5f, WIDE), width, WIDE_FINE / 2, WIDE_FINE / 2,
                        GIANT_REACH * 128f);
                    float head = softness(anvilDensities(run, out, giantForm(1f, 1f), 0.9f, WIDE), width, WIDE_FINE / 2, WIDE_FINE / 2,
                        GIANT_REACH * 128f);
                    seen.append(String.format(" %s: %.2f at 0.5, %.2f at 0.9;", field, below, head));
                    soft &= head >= HEAD_SOFTER * below;
                }
            }
        }
        System.out.println("giantHeadsAreSoftAboveTheFreezingHeight:" + seen);
        assertTrue(soft, "the giant's head is no softer than its stem:" + seen);
    }

    /** giantHeadsAreSoftAboveTheFreezingHeight's limit: the head's edge at least this many times as soft as the stem's. */
    static final float HEAD_SOFTER = 1.5f;

    /**
     * How soft a slice's edge is within radius of (cx, cy): the points neither clear nor solid (density 0.05 to 0.95)
     * against the outline's length (neighbour pairs either side of density 0.5).
     */
    static float softness(float[] slice, int width, int cx, int cy, float radius) {
        int height = slice.length / width;
        int between = 0;
        int edges = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) > radius * radius) {
                    continue;
                }
                int i = y * width + x;
                between += slice[i] > 0.05f && slice[i] < 0.95f ? 1 : 0;
                if (x + 1 < width && (slice[i] > 0.5f) != (slice[i + 1] > 0.5f)) {
                    edges++;
                }
                if (y + 1 < height && (slice[i] > 0.5f) != (slice[i + width] > 0.5f)) {
                    edges++;
                }
            }
        }
        return edges == 0 ? 0f : between / (float) edges;
    }

    /**
     * A giant's flanks are crisp (Giant Form, calming the wear: "well-defined and strongly shaded projections and
     * domes", WMO, Cumulus congestus; docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md, "Calming the
     * wear"). The wear tears every edge into scraps of half and a quarter of a billow (40 and 20 blocks); on a giant it
     * was 0.35 of a puff's at every height. Level slices as giantSkinsAreNotPuffs's, at 0.2 and 0.5 of the tropopause:
     * the small shapes carve the outline at most FLANK_RELIEF_LONE (the lone giant) or FLANK_RELIEF (the GIANTS field's)
     * texels deep. The base keeps its wear, but a level slice cannot tell: there the outline is the base filling in
     * (calming the base too moved its relief from 0.551 to 0.513 only).
     */
    @Test
    void giantFlanksAreCrisp() throws Exception {
        StringBuilder seen = new StringBuilder();
        boolean ok = true;
        CloudCases.ClusterField[] fields = {CloudCases.ClusterField.LONE_GIANT, CloudCases.ClusterField.GIANTS};
        for (CloudCases.ClusterField field : fields) {
            CloudCases.Case c = new CloudCases.Case("giant-wear", 2, 3, 0f, 0f, 9000, 12000, true, field,
                CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
            try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
                PassImage[] made = new PassImage[1];
                int width = WIDE_FINE;
                vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                    org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, width, width));
                try (PassImage out = made[0]) {
                    float flanks = 0f;
                    for (float height : new float[] {0.2f, 0.5f}) {
                        flanks = Math.max(flanks, smallRelief(anvilDensities(run, out, giantForm(1f, 1f), height, WIDE),
                            width, 5, WIDE_FINE / 2, WIDE_FINE / 2, GIANT_REACH * 128f));
                    }
                    seen.append(String.format(" %s: %.3f;", field, flanks));
                    ok &= flanks <= (field == CloudCases.ClusterField.LONE_GIANT ? FLANK_RELIEF_LONE : FLANK_RELIEF);
                }
            }
        }
        System.out.println("giantFlanksAreCrisp:" + seen);
        assertTrue(ok, "the giant's flanks are torn:" + seen);
    }

    /**
     * giantFlanksAreCrisp's limits: the flanks' relief on the lone giant and on the GIANTS field's (whose giant has
     * towers round part of it), each below what it was (0.532, 0.350; since, 0.423, 0.266). Most of what is left is not
     * the wear: without any, about 0.35 on the lone giant.
     */
    static final float FLANK_RELIEF_LONE = 0.45f;
    static final float FLANK_RELIEF = 0.3f;

    /**
     * giantSkinsAreNotPuffs's limit: 0.75-0.79 on the lone giant before (the GIANTS field's giant, with towers round
     * part of it, 0.38-0.50), 0.44-0.53 since; most of what is left is the wear (none: 0.35).
     */
    static final float RELIEF = 0.65f;


    /**
     * Which shapes draw a giant (Giant Form: cumulusGiantShapes, fixture mode 7) change smoothly through the cloud: no
     * step over 0.1 between grid points 10 blocks apart where there is cloud at some height (density over 0.05 at 21
     * heights from 0.01 to 1.01 of the tropopause), round the lone giant and the GIANTS field's. A step is a seam
     * standing the cloud's whole height, the giant's large smooth shapes on one side and a tower's or a puff's billows on
     * the other (seen in rendersViews, giant-side-fog0, as straight walls and a crease). Read off the giant's size, the
     * share jumped from 0 to 1 through the towers and puffs beside the giant, low down (2,600 such steps in GIANTS): the
     * size beside a giant falls back to the blended read (about 20) where the cells round it hold no towers, and to 1
     * where the blended towers fall to 0.01. And the giant's own cloud is drawn as a giant's (share over 0.9 somewhere).
     */
    @Test
    void giantShapesChangeSmoothlyThroughTheCloud() throws Exception {
        StringBuilder seen = new StringBuilder();
        int steps = 0;
        for (CloudCases.ClusterField field : new CloudCases.ClusterField[] {CloudCases.ClusterField.LONE_GIANT,
                CloudCases.ClusterField.GIANTS}) {
            CloudCases.Case c = new CloudCases.Case("giant-shapes", 2, 3, 0f, 0f, 9000, 12000, true, field,
                CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
            try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
                PassImage[] made = new PassImage[1];
                int width = 4 * GRID_WIDTH;
                int height = 4 * GRID_HEIGHT;
                vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                    org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, width, height));
                try (PassImage out = made[0]) {
                    boolean[] cloud = new boolean[width * height];
                    for (int k = 0; k <= 20; k++) {
                        float[] d = anvilDensities(run, out, giantForm(1f, 1f), 0.01f + 0.05f * k, 0f);
                        for (int i = 0; i < d.length; i++) {
                            cloud[i] |= d[i] > 0.05f;
                        }
                    }
                    float[] share = anvilDensities(run, out, giantForm(1f, 1f), 0.2f, 7f);
                    int here = 0;
                    float high = 0f;
                    float most = 0f;
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            int i = y * width + x;
                            high = Math.max(high, share[i]);
                            int[] next = {x + 1 < width ? i + 1 : -1, y + 1 < height ? i + width : -1};
                            for (int n : next) {
                                if (n >= 0 && (cloud[i] || cloud[n])) {
                                    float step = Math.abs(share[n] - share[i]);
                                    most = Math.max(most, step);
                                    here += step > 0.1f ? 1 : 0;
                                }
                            }
                        }
                    }
                    assertTrue(high > 0.9f, "the giant's own cloud is drawn as a giant's, in " + field + ": " + high);
                    seen.append(String.format(" %s: %d steps, the largest %.3f;", field, here, most));
                    steps += here;
                }
            }
        }
        System.out.println("giantShapesChangeSmoothlyThroughTheCloud:" + seen);
        assertEquals(0, steps, "the share of a giant's shapes jumps inside the cloud:" + seen);
    }


    /**
     * The highest height (as a share of the tropopause, in steps of 0.05 up to 1.2) with cloud (density over 0.05) over
     * each grid point, Giant Form form, coverage 1, Anvils 0.
     */
    static float[] silhouette(CloudCases.Run run, PassImage out, float form) throws Exception {
        float[] top = new float[GRID_WIDTH * GRID_HEIGHT];
        for (int k = 1; k <= 24; k++) {
            float[] d = anvilDensities(run, out, giantForm(form, 1f), 0.05f * k, 0f);
            for (int i = 0; i < d.length; i++) {
                if (d[i] > 0.05f) {
                    top[i] = 0.05f * k;
                }
            }
        }
        return top;
    }

    /**
     * How much of a giant's skirt stands to its full height, along and across the wind: of the lines (grid columns
     * within a cell of the giant's middle, and grid rows) whose highest cloud reaches 0.2 of the tropopause, the share
     * whose highest cloud reaches 0.9. A tower is near 1; a tent, whose top slopes down over a whole cell, much less.
     */
    static float[] standing(float[] top) {
        float[] along = new float[GRID_WIDTH];
        float[] across = new float[GRID_HEIGHT];
        for (int y = 0; y < GRID_HEIGHT; y++) {
            // Columns 16-80 lie within a cell of the giant's middle (column 48), clear of the field's next giant.
            for (int x = 16; x < 80; x++) {
                along[x] = Math.max(along[x], top[y * GRID_WIDTH + x]);
                across[y] = Math.max(across[y], top[y * GRID_WIDTH + x]);
            }
        }
        float[] share = new float[2];
        float[][] lines = {along, across};
        for (int k = 0; k < 2; k++) {
            int low = 0;
            int high = 0;
            for (float v : lines[k]) {
                low += v >= 0.2f - 1e-4f ? 1 : 0;
                high += v >= 0.9f - 1e-4f ? 1 : 0;
            }
            share[k] = high / (float) low;
        }
        return share;
    }

    /**
     * A giant among ordinary towers stands as a tower too (Giant Form, report C3), not as a tent: its cell's reading
     * must not blend down into the towers' over a whole cell, which made the top (proportional to the size) slope in a
     * straight line from the giant's middle to the next cell's, the sides of a triangle (seen in rendersViews,
     * giants-y400-fog0). In the GIANTS field (towers round the giant), at least 0.6 of the lines that reach 0.2 of the
     * tropopause reach 0.9 of it, along the wind and across, as the lone giant's do. At Giant Form 0 the old dome
     * stops every giant by about 0.6 of it, so this is Giant Form's alone.
     */
    @Test
    void giantsStandAsTowersAmongTowers() throws Exception {
        StringBuilder seen = new StringBuilder();
        float[][] shares = new float[2][];
        CloudCases.ClusterField[] fields = {CloudCases.ClusterField.LONE_GIANT, CloudCases.ClusterField.GIANTS};
        for (int f = 0; f < 2; f++) {
            CloudCases.Case c = new CloudCases.Case("giant-tower", 2, 3, 0f, 0f, 9000, 12000, true, fields[f],
                CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
            try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
                PassImage[] made = new PassImage[1];
                vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                    org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, GRID_WIDTH, GRID_HEIGHT));
                try (PassImage out = made[0]) {
                    shares[f] = standing(silhouette(run, out, 1f));
                    seen.append(String.format(" %s: along %.2f, across %.2f;", fields[f], shares[f][0], shares[f][1]));
                }
            }
        }
        for (int f = 0; f < 2; f++) {
            assertTrue(shares[f][0] >= 0.6f && shares[f][1] >= 0.6f, "the giant's skirt stands to 0.9 of the"
                + " tropopause:" + seen);
        }
    }

    /**
     * How combed a vertical slice through a giant's head is: on the fixture's finer grid (mode 10, 5 blocks a step),
     * for each column the mean over the slice's rows of how far its density stands from its two neighbours' average.
     * Grain from the body's shapes changes sign from row to row and averages out; a comb, a column whose whole height
     * stands apart, does not. The largest over the columns.
     */
    static float comb(CloudCases.Run run, PassImage out, Map<String, float[]> set) throws Exception {
        int rows = 40;
        double[] sum = new double[GRID_WIDTH];
        for (int k = 0; k < rows; k++) {
            float[] d = anvilDensities(run, out, set, 0.75f + 0.25f * k / rows, 10f);
            for (int x = 1; x + 1 < GRID_WIDTH; x++) {
                int i = GRID_HEIGHT / 2 * GRID_WIDTH + x;
                sum[x] += d[i] - 0.5 * (d[i - 1] + d[i + 1]);
            }
        }
        double most = 0;
        for (double v : sum) {
            most = Math.max(most, Math.abs(v / rows));
        }
        return (float) most;
    }

    /**
     * A giant's head is not combed into vertical teeth (Giant Form, report C3; seen in rendersViews, weather-5-building,
     * giants-y400-fog0). The top's noise (cumulusTopVary, the noise texture's green channel at 1,500 blocks a tile) has
     * texel-sized octaves, about 6 blocks; it scales the top by up to 15 %, which on a giant's 3,000 blocks moved the
     * head by tens of blocks from one 6-block column to the next. In the GIANTS field at Giant Form 1 with Anvils,
     * through the head (0.75 to 1 of the tropopause): no column stands more than 0.04 from its neighbours on average
     * (0.071 before, 0.024 since).
     */
    @Test
    void giantHeadsAreNotCombed() throws Exception {
        CloudCases.Case c = new CloudCases.Case("giant-comb", 2, 3, 0f, 0f, 9000, 12000, true,
            CloudCases.ClusterField.GIANTS, CloudCases.START.y, 1f, 0f, Map.of("WEATHER_VARIETY", "0"));
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c)) {
            PassImage[] made = new PassImage[1];
            vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "densities",
                org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT, GRID_WIDTH, GRID_HEIGHT));
            try (PassImage out = made[0]) {
                float now = comb(run, out, giantForm(1f, 1f, 1f));
                assertTrue(now <= 0.04f, "a column of the giant's head stands " + now + " from its neighbours");
            }
        }
    }
}
