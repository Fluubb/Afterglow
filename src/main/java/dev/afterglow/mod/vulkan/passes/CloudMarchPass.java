package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.vkCmdUpdateBuffer;

import dev.afterglow.core.CloudFrame;
import dev.afterglow.core.NativePasses.PassRequest;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PassCatalog;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * The built-in pack's Cumulus clouds at low resolution (src/main/passes/cloudmarch; it replaced the pack's
 * deferred1_a and deferred1_b), just before the pack program the request names: march one pixel of each block of the
 * screen into the raw images, then build the history. Every image is the pack's, fetched by name each frame (they are
 * made again on a resize): the raw pair is written each frame, the history pair hist{frameCounter & 1} written from
 * the other pair, which holds last frame's. The frame block is the pass's own (CloudFrame), updated in the command
 * buffer each frame, so frames in flight never see another frame's values.
 */
public final class CloudMarchPass implements NativePass {
    private final PassOutputs outputs;
    private final String before;
    private final Map<String, String> images;
    private final PassPipeline march;
    private final PassPipeline history;
    private final PassBuffer frameBlock;
    private final long sampler;

    public CloudMarchPass(PassRequest request, SpirvPasses host, PassOutputs outputs) throws PackException {
        this.outputs = outputs;
        this.before = request.before();
        this.images = new java.util.HashMap<>(request.inputs());
        images.put("output", request.outputImage());
        this.sampler = host.linearSampler();
        PassPipeline madeMarch = host.pipeline(PassCatalog.CLOUD_MARCH, "march", request.constants());
        PassPipeline madeHistory = null;
        try {
            madeHistory = host.pipeline(PassCatalog.CLOUD_MARCH, "history", request.constants());
            frameBlock = new PassBuffer(host.device(), "cloud march frame", CloudFrame.SIZE, false, true);
        } catch (PackException | RuntimeException e) {
            madeMarch.close();
            if (madeHistory != null) {
                madeHistory.close();
            }
            throw e;
        }
        march = madeMarch;
        history = madeHistory;
    }

    @Override
    public String name() {
        return PassCatalog.CLOUD_MARCH;
    }

    @Override
    public String before() {
        return before;
    }

    @Override
    public void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) {
        // Nothing of its own follows the render's size: the images are the pack's.
    }

    private String image(String key) {
        return images.get(key);
    }

    /** The view of the pack's image under key, checked to be there and of size (width, height). */
    private long view(String key, int width, int height) throws PackException {
        String name = image(key);
        long made = outputs.view(name);
        int[] size = outputs.size(name);
        if (made == 0 || size == null) {
            throw new PackException("the pack's image " + name + " is not there", null, 0);
        }
        if (size[0] != width || size[1] != height) {
            throw new PackException("the pack's image " + name + " is " + size[0] + "x" + size[1] + ", not " + width
                + "x" + height, null, 0);
        }
        return made;
    }

    @Override
    public void record(Context context) throws PackException {
        String raw = image("output");
        int[] size = outputs.size(raw);
        if (outputs.view(raw) == 0 || size == null) {
            throw new PackException("the pack's image " + raw + " is not there", null, 0);
        }
        int width = size[0];
        int height = size[1];
        long rawView = view("output", width, height);
        long rawdView = view("rawd", width, height);
        Map<String, Long> hist = Map.of("hist0", view("hist0", width, height), "hist1", view("hist1", width, height),
            "histd0", view("histd0", width, height), "histd1", view("histd1", width, height));
        long noise = view("noise", 129, 129);
        long smooth = view("smooth", PassCatalog.CLOUD_GROUND_SIZE, PassCatalog.CLOUD_GROUND_SIZE);
        long held = view("held", PassCatalog.CLOUD_GROUND_SIZE, PassCatalog.CLOUD_GROUND_SIZE);
        long clusters = view("clusters", PassCatalog.CLOUD_CLUSTER_SIZE, PassCatalog.CLOUD_CLUSTER_SIZE);
        Descriptor.Sampled depth = context.textures().sampled("depthtex0");
        Descriptor.Sampled noiseTexture = context.textures().sampled("noisetex");
        if (depth == null || noiseTexture == null) {
            throw new PackException("the game gives no " + (depth == null ? "depthtex0" : "noisetex"), null, 0);
        }
        Values values = context.values();
        if (values.state() == null) {
            throw new PackException("the frame's state is not there", null, 0);
        }
        VkCommandBuffer commands = context.commands();
        // The block is updated in the command buffer: after every earlier read of it (the frame before may still be
        // reading it), and before this frame's.
        SpirvPasses.barrier(commands);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer block = stack.calloc(CloudFrame.SIZE).order(ByteOrder.nativeOrder());
            CloudFrame.write(block, values.state(), context.renderWidth(), context.renderHeight(), values.custom(),
                values.slots());
            vkCmdUpdateBuffer(commands, frameBlock.buffer(), 0, block);
        }
        SpirvPasses.barrier(commands);

        march.bind(commands, frameBlock.buffer(), Map.of(
            "depth", depth,
            "noise2d", noiseTexture,
            "noise3d", new Descriptor.Sampled(noise, sampler),
            "ground", new Descriptor.Sampled(smooth, sampler),
            "held", new Descriptor.Sampled(held, sampler),
            "clusters", new Descriptor.Sampled(clusters, sampler),
            "raw", new Descriptor.Storage(rawView),
            "rawd", new Descriptor.Storage(rawdView)));
        march.dispatch(commands, width, height);
        SpirvPasses.barrier(commands);

        boolean even = (values.state().frameCounter() & 1) == 0;
        String out = even ? "0" : "1";
        String in = even ? "1" : "0";
        history.bind(commands, frameBlock.buffer(), Map.of(
            "depth", depth,
            "raw", new Descriptor.Storage(rawView),
            "rawd", new Descriptor.Storage(rawdView),
            "histOut", new Descriptor.Storage(hist.get("hist" + out)),
            "histdOut", new Descriptor.Storage(hist.get("histd" + out)),
            "histIn", new Descriptor.Sampled(hist.get("hist" + in), sampler),
            "histdIn", new Descriptor.Sampled(hist.get("histd" + in), sampler)));
        history.dispatch(commands, width, height);
        SpirvPasses.barrier(commands);
    }

    @Override
    public void neutral(VkCommandBuffer commands) {
        // No cloud: the pack reads a history of zeros as none.
        for (String key : List.of("output", "rawd", "hist0", "hist1", "histd0", "histd1")) {
            SpirvPasses.clear(commands, outputs.image(image(key)));
        }
    }

    @Override
    public void close() {
        march.close();
        history.close();
        frameBlock.close();
    }
}
