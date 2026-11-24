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
     * The native history entry run beside a reference run, on the march the reference wrote this frame, into history
     * images of its own: the pair this frame writes is hist{frame & 1}, last frame's the other, as deferred1_b chooses.
     */
    static final class PortHistory implements AutoCloseable {
        final CloudCases.Run run;
        final SpirvPasses host;
        final PassPipeline history;
        final PassBuffer frameBlock;
        final Map<String, PassImage> images = new java.util.LinkedHashMap<>();

        PortHistory(CloudCases.Run run) throws Exception {
            this.run = run;
            PassDevice device = vulkan.passDevice(Set.of());
            host = SpirvPasses.create(device, ASSETS, List.of(), null, (r, h, o) -> null);
            history = host.pipeline("cloudmarch", "history", Map.of("RESOLUTION", run.c.resolution()));
            frameBlock = new PassBuffer(device, "cloud frame", CloudFrame.SIZE, false, true);
            for (String name : HISTORY) {
                PassImage like = run.images.get(name);
                PassImage[] made = new PassImage[1];
                int format = name.contains("histd") ? org.lwjgl.vulkan.VK10.VK_FORMAT_R32_SFLOAT
                    : org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16A16_SFLOAT;
                vulkan.run(commands -> made[0] = new PassImage(device, commands, "port " + name, format, like.width(),
                    like.height()));
                images.put(name, made[0]);
            }
        }

        /** Runs the entry point for the frame the reference has just run. */
        void frame(int frame) throws PackException {
            CloudFrame.write(frameBlock.mapped(), run.state, CloudCases.WIDTH, CloudCases.HEIGHT, run.custom,
                run.pack.customUniforms().slots());
            frameBlock.flush();
            boolean even = (frame & 1) == 0;
            String out = even ? "0" : "1";
            String in = even ? "1" : "0";
            long linear = host.linearSampler();
            vulkan.run(commands -> {
                history.bind(commands, frameBlock.buffer(), Map.of(
                    "depth", new Descriptor.Sampled(run.depth.view(), linear),
                    "raw", new Descriptor.Storage(run.images.get("cloud_raw_img").view()),
                    "rawd", new Descriptor.Storage(run.images.get("cloud_rawd_img").view()),
                    "histOut", new Descriptor.Storage(images.get("cloud_hist" + out + "_img").view()),
                    "histdOut", new Descriptor.Storage(images.get("cloud_histd" + out + "_img").view()),
                    "histIn", new Descriptor.Sampled(images.get("cloud_hist" + in + "_img").view(), linear),
                    "histdIn", new Descriptor.Sampled(images.get("cloud_histd" + in + "_img").view(), linear)));
                PassImage raw = run.images.get("cloud_raw_img");
                history.dispatch(commands, raw.width(), raw.height());
                SpirvPasses.barrier(commands);
            });
        }

        @Override
        public void close() {
            history.close();
            frameBlock.close();
            images.values().forEach(PassImage::close);
            host.close();
        }
    }

    /** Fails with the first texel and the count where two images' bytes differ. */
    static void assertSameBits(String what, ByteBuffer expected, ByteBuffer actual, int texelBytes, int width) {
        assertEquals(expected.remaining(), actual.remaining(), what + ": sizes");
        int differing = 0;
        int first = -1;
        for (int i = 0; i < expected.remaining(); i += texelBytes) {
            for (int b = 0; b < texelBytes; b++) {
                if (expected.get(i + b) != actual.get(i + b)) {
                    differing++;
                    if (first < 0) {
                        first = i / texelBytes;
                    }
                    break;
                }
            }
        }
        if (differing > 0) {
            int t = first * texelBytes;
            fail(what + ": " + differing + " texels differ, the first at (" + first % width + ", " + first / width
                + "): GLSL " + describe(expected, t, texelBytes) + ", native " + describe(actual, t, texelBytes));
        }
    }

    private static String describe(ByteBuffer b, int at, int texelBytes) {
        ByteBuffer o = b.duplicate().order(ByteOrder.nativeOrder());
        if (texelBytes == 4) {
            return String.valueOf(o.getFloat(at));
        }
        StringBuilder sb = new StringBuilder("(");
        for (int c = 0; c < 4; c++) {
            sb.append(c == 0 ? "" : ", ").append(Float.float16ToFloat(o.getShort(at + c * 2)));
        }
        return sb.append(")").toString();
    }

    /** Compares the pair the history wrote at frame on both sides. */
    static void compareHistory(String what, CloudCases.Run run, PortHistory port, int frame) throws PackException {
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
            try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); PortHistory port = new PortHistory(run)) {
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
        try (CloudCases.Run run = CloudCases.Run.reference(vulkan, c); PortHistory port = new PortHistory(run)) {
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
}
