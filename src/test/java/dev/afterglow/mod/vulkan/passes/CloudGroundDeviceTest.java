package dev.afterglow.mod.vulkan.passes;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.core.NativePasses.PassRequest;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PassCatalog;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkBufferImageCopy;

/**
 * The native cloudground pass (src/main/passes/cloudground) against the built-in pack's shadowcomp3 to shadowcomp7
 * that it replaced (their copy in src/passfixtures/groundref.comp), run on the same Vulkan device over the same
 * input, frame after frame: they must give the same bits. Skipped without a Vulkan device, unless -PrequireVulkan.
 */
class CloudGroundDeviceTest {
    static final int N = PassCatalog.CLOUD_GROUND_SIZE;
    static VulkanHarness vulkan;
    static final Path PASSES = Path.of(System.getProperty("afterglow.passes", "build/passes"));
    static final Path FIXTURES = Path.of(System.getProperty("afterglow.passfixtures", "build/passfixtures"));
    static final PassAssets ASSETS = path -> {
        Path file = PASSES.resolve(path);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    };
    /** The GLSL chain, as a pass the host can make pipelines of: groundref.main and its four variants. */
    static final PassAssets REFERENCE = path -> {
        if (path.equals("index.json")) {
            return "{\"groundref.main\": [\"\", \"widenx\", \"widenz\", \"softenx\", \"softenz\"]}".getBytes();
        }
        Path file = FIXTURES.resolve(path);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    };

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

    /** One frame's input: the camera, the frame time, Cloud Wrap, and what shadowcomp2 and composite_a scattered. */
    record Frame(float cameraX, float cameraZ, float frameTime, float wrap, int[] ground, int[] view) {}

    /** The images of one side, made the same on both. */
    static final class Images implements AutoCloseable {
        final PassImage ground = make("ground", VK_FORMAT_R32_UINT);
        final PassImage view = make("view", VK_FORMAT_R32_UINT);
        final PassImage held = make("held", VK_FORMAT_R32G32B32A32_SFLOAT);
        final PassImage smooth = make("smooth", VK_FORMAT_R32_SFLOAT);
        final PassImage wrapA = make("wrap_a", VK_FORMAT_R32_SFLOAT);
        final PassImage wrapB = make("wrap_b", VK_FORMAT_R32_SFLOAT);

        Images() throws PackException {}

        @Override
        public void close() {
            for (PassImage image : List.of(ground, view, held, smooth, wrapA, wrapB)) {
                image.close();
            }
        }
    }

    static PassImage make(String name, int format) throws PackException {
        PassImage[] image = new PassImage[1];
        vulkan.run(commands -> image[0] = new PassImage(vulkan.passDevice(Set.of()), commands, name, format, N, N));
        return image[0];
    }

    /** Writes words (4 bytes a word, row by row) into the whole image. */
    static void upload(PassImage image, int[] words) throws PackException {
        PassBuffer staging = new PassBuffer(vulkan.passDevice(Set.of()), "upload", words.length * 4L, true, false);
        staging.mapped().asIntBuffer().put(words);
        staging.flush();
        vulkan.run(commands -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                vkCmdCopyBufferToImage(commands, staging.buffer(), image.image(), VK_IMAGE_LAYOUT_GENERAL,
                    region(stack));
            }
            SpirvPasses.barrier(commands);
        });
        staging.close();
    }

    /** The image's words, words per texel each. */
    static int[] download(PassImage image, int wordsPerTexel) throws PackException {
        PassBuffer staging = new PassBuffer(vulkan.passDevice(Set.of()), "download", (long) N * N * wordsPerTexel * 4,
            true, false);
        vulkan.run(commands -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                vkCmdCopyImageToBuffer(commands, image.image(), VK_IMAGE_LAYOUT_GENERAL, staging.buffer(),
                    region(stack));
            }
        });
        staging.flush();
        int[] words = new int[N * N * wordsPerTexel];
        staging.mapped().asIntBuffer().get(words);
        staging.close();
        return words;
    }

    private static VkBufferImageCopy.Buffer region(MemoryStack stack) {
        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
        region.get(0).imageExtent().set(N, N, 1);
        return region;
    }

    /** The world column texel t holds with the camera at x (or z), as the shaders work it out. */
    static int column(float camera, int t) {
        int start = (int) Math.floor(camera / 4f) - N / 2;
        return start + ((t - start) & (N - 1));
    }

    /** A held map as a run of frames leaves it: most texels holding the column they hold now, some stale. */
    static int[] held(Random random, float cameraX, float cameraZ) {
        int[] words = new int[N * N * 4];
        for (int y = 0; y < N; y++) {
            for (int x = 0; x < N; x++) {
                int at = (y * N + x) * 4;
                boolean current = random.nextInt(3) != 0;
                float stampX = current ? column(cameraX, x) + 0.5f : random.nextInt(1000) - 500.5f;
                float stampZ = current ? column(cameraZ, y) + 0.5f : random.nextInt(1000) - 500.5f;
                words[at] = Float.floatToRawIntBits(random.nextInt(5) == 0 ? -200f : 40f + random.nextFloat() * 200f);
                words[at + 1] = Float.floatToRawIntBits(stampX);
                words[at + 2] = Float.floatToRawIntBits(stampZ);
            }
        }
        return words;
    }

    /** A scatter: tops (+64) in clusters, as mountains would leave them, and nothing elsewhere. */
    static int[] scatter(Random random, double share) {
        int[] words = new int[N * N];
        for (int i = 0; i < words.length; i++) {
            if (random.nextDouble() < share) {
                words[i] = 1 + random.nextInt(320);
            }
        }
        return words;
    }

    /** What the GLSL chain and the native pass leave after the same frames. */
    record Result(int[] held, int[] view, int[] smooth) {}

    static Result reference(int[] heldStart, List<Frame> frames) throws PackException {
        try (Images images = new Images()) {
            upload(images.held, heldStart);
            SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), REFERENCE, List.of(), new Outputs(),
                (request, h, o) -> { throw new PackException("none", null, 0); });
            Map<String, PassPipeline> steps = new HashMap<>();
            for (String variant : List.of("", "widenx", "widenz", "softenx", "softenz")) {
                PassPipeline made = host.pipeline("groundref", "main", Map.of(), variant);
                assertEquals(variant, made.variant());
                steps.put(variant, made);
            }
            for (Frame frame : frames) {
                upload(images.ground, frame.ground());
                upload(images.view, frame.view());
                vulkan.run(commands -> {
                    try (MemoryStack stack = MemoryStack.stackPush()) {
                        ByteBuffer push = CloudGroundPass.push(stack, values(frame));
                        PassPipeline hold = steps.get("");
                        hold.bind(commands, 0, Map.of("ground", storage(images.ground), "view", storage(images.view),
                            "held", storage(images.held)));
                        hold.push(commands, push);
                        hold.dispatch(commands, N, N);
                        SpirvPasses.barrier(commands);
                        PassImage[][] chain = {{images.held, images.wrapA}, {images.wrapA, images.wrapB},
                            {images.wrapB, images.wrapA}, {images.wrapA, images.smooth}};
                        String[] names = {"widenx", "widenz", "softenx", "softenz"};
                        for (int i = 0; i < names.length; i++) {
                            PassPipeline step = steps.get(names[i]);
                            step.bind(commands, 0, Map.of("src", storage(chain[i][0]), "dst", storage(chain[i][1])));
                            step.push(commands, push);
                            step.dispatch(commands, N, N);
                            SpirvPasses.barrier(commands);
                        }
                    }
                });
            }
            Result result = new Result(download(images.held, 4), download(images.view, 1), download(images.smooth, 1));
            steps.values().forEach(PassPipeline::close);
            host.close();
            return result;
        }
    }

    static Result nativePass(int[] heldStart, List<Frame> frames) throws PackException {
        try (Images images = new Images()) {
            upload(images.held, heldStart);
            Outputs outputs = new Outputs();
            outputs.images.putAll(Map.of("ground_img", images.ground, "view_img", images.view, "held_img", images.held,
                "smooth_img", images.smooth));
            PassRequest request = new PassRequest(PassCatalog.CLOUD_GROUND, "smooth_img", Map.of(),
                Map.of("ground", "ground_img", "held", "held_img", "view", "view_img"));
            SpirvPasses host = SpirvPasses.create(vulkan.passDevice(vulkan.capabilities), ASSETS, List.of(request),
                outputs, CloudGroundPass::new);
            assertEquals(List.of(), host.failures());
            assertTrue(host.hasStage(PassCatalog.Stage.SHADOW));
            assertFalse(host.hasStage(PassCatalog.Stage.FINAL));
            for (Frame frame : frames) {
                upload(images.ground, frame.ground());
                upload(images.view, frame.view());
                vulkan.run(commands -> host.dispatch(PassCatalog.Stage.SHADOW,
                    new NativePass.Context(commands, null, 0, 1, 1, values(frame)), NativePass.Timer.NONE));
                // The final stage has nothing of this pass.
                vulkan.run(commands -> host.dispatch(PassCatalog.Stage.FINAL,
                    new NativePass.Context(commands, null, 0, 1, 1, values(frame)), NativePass.Timer.NONE));
            }
            assertEquals(List.of(), host.failures());
            Result result = new Result(download(images.held, 4), download(images.view, 1), download(images.smooth, 1));
            host.close();
            return result;
        }
    }

    static NativePass.Values values(Frame frame) {
        return new NativePass.Values(frame.cameraX(), frame.cameraZ(), frame.frameTime(),
            Map.of(CloudGroundPass.WRAP, frame.wrap()));
    }

    static Descriptor.Storage storage(PassImage image) {
        return new Descriptor.Storage(image.view());
    }

    /** The pack's images by name, as the tests make them. */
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

    /** Three frames: a still camera, a small step, then a jump that hands many texels to other columns. */
    static List<Frame> frames(Random random, float wrap) {
        return List.of(
            new Frame(1234.7f, -567.3f, 0.016f, wrap, scatter(random, 0.3), scatter(random, 0.1)),
            new Frame(1243.8f, -563.9f, 0.05f, wrap, scatter(random, 0.3), scatter(random, 0.1)),
            new Frame(1543.2f, -1067.6f, 0.1f, wrap, scatter(random, 0.05), new int[N * N]));
    }

    @Test
    void theNativePassGivesTheSameBitsAsTheGlslChainItReplaced() throws PackException {
        for (float wrap : new float[] {0f, 0.5f, 1f, 1.5f, 2f}) {
            Random random = new Random(Float.floatToIntBits(wrap) * 31L + 7);
            int[] held = held(random, 1234.7f, -567.3f);
            List<Frame> frames = frames(random, wrap);
            Result glsl = reference(held, frames);
            Result slang = nativePass(held, frames);
            assertArrayEquals(glsl.held(), slang.held(), "held, Cloud Wrap " + wrap);
            assertArrayEquals(glsl.view(), slang.view(), "view, Cloud Wrap " + wrap);
            assertArrayEquals(glsl.smooth(), slang.smooth(), "smooth, Cloud Wrap " + wrap);
            assertArrayEquals(new int[N * N], slang.view(), "view is emptied for the next frame");
            // Not trivially equal: the ground was seen in places, and the softened map varies.
            long distinct = java.util.Arrays.stream(slang.smooth()).distinct().count();
            assertTrue(distinct > 100, "only " + distinct + " distinct values in smooth");
        }
    }

    @Test
    void anImageOfTheWrongSizeTurnsThePassOff() throws PackException {
        try (Images images = new Images()) {
            PassImage small = null;
            try {
                PassImage[] made = new PassImage[1];
                vulkan.run(commands -> made[0] = new PassImage(vulkan.passDevice(Set.of()), commands, "small",
                    VK_FORMAT_R32_SFLOAT, 64, 64));
                small = made[0];
                Outputs outputs = new Outputs();
                outputs.images.putAll(Map.of("ground_img", images.ground, "view_img", images.view,
                    "held_img", images.held, "smooth_img", small));
                PassRequest request = new PassRequest(PassCatalog.CLOUD_GROUND, "smooth_img", Map.of(),
                    Map.of("ground", "ground_img", "held", "held_img", "view", "view_img"));
                SpirvPasses host = SpirvPasses.create(vulkan.passDevice(Set.of()), ASSETS, List.of(request), outputs,
                    CloudGroundPass::new);
                Frame frame = new Frame(0f, 0f, 0.016f, 1f, new int[N * N], new int[N * N]);
                vulkan.run(commands -> host.dispatch(PassCatalog.Stage.SHADOW,
                    new NativePass.Context(commands, null, 0, 1, 1, values(frame)), NativePass.Timer.NONE));
                assertFalse(host.hasStage(PassCatalog.Stage.SHADOW));
                assertEquals(1, host.failures().size());
                assertTrue(host.failures().get(0).contains("64x64"), host.failures().get(0));
                host.close();
            } finally {
                if (small != null) {
                    small.close();
                }
            }
        }
    }
}
