package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.core.NativePasses.PassRequest;
import dev.afterglow.core.PackException;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.function.Consumer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * Auto-exposure (src/main/passes/exposure): a histogram of the picture's brightness into a small buffer, then the
 * exposure from it, eased from the frame before, into the pack's one-texel output image. That image is also the
 * pass's memory, so it is never cleared while the pass runs.
 */
public final class ExposurePass implements NativePass {
    /** Two numbers a bin (histogram.slang): the weight in it, and the sum of brightness times weight. */
    public static final int BIN_WORDS = 72;
    /** Above this many render pixels a thread meters 8x8 pixels, not 4x4: the sums must stay below 2^32. */
    static final long LARGE_PICTURE = 10_000_000L;
    /** -Dafterglow.exposureProbe=true: every 120 frames, log the exposure the pass holds and the build it runs. */
    static final boolean PROBE = Boolean.getBoolean("afterglow.exposureProbe");
    /**
     * -Dafterglow.exposureGlsl=true: run the histogram's GLSL build, which only a jar built with -PwithGlslHistogram
     * has. For measuring one language against the other.
     */
    static final boolean GLSL = Boolean.getBoolean("afterglow.exposureGlsl");

    private final SpirvPasses host;
    private final PassOutputs outputs;
    private final String output;
    private final PassPipeline histogram;
    private final PassPipeline resolve;
    private final PassBuffer bins;
    private final PassBuffer probe;
    private final Consumer<String> log;
    private int frame;
    private boolean probeWritten;

    public ExposurePass(PassRequest request, SpirvPasses host, PassOutputs outputs, Consumer<String> log)
            throws PackException {
        this(request, host, outputs, log, GLSL ? "glsl" : null);
    }

    /** histogramBuild names the build of the histogram to run when there is one by that name; null for the best. */
    public ExposurePass(PassRequest request, SpirvPasses host, PassOutputs outputs, Consumer<String> log,
                        String histogramBuild) throws PackException {
        this.host = host;
        this.outputs = outputs;
        this.output = request.outputImage();
        this.log = log;
        PassPipeline madeHistogram = null;
        PassPipeline madeResolve = null;
        PassBuffer madeBins = null;
        try {
            madeHistogram = host.pipeline("exposure", "histogram", request.constants(), histogramBuild);
            madeResolve = host.pipeline("exposure", "resolve", request.constants());
            madeBins = new PassBuffer(host.device(), "exposure bins", BIN_WORDS * 4L, false, false);
            probe = PROBE ? new PassBuffer(host.device(), "exposure probe", 8, true, false) : null;
        } catch (PackException | RuntimeException e) {
            if (madeHistogram != null) {
                madeHistogram.close();
            }
            if (madeResolve != null) {
                madeResolve.close();
            }
            if (madeBins != null) {
                madeBins.close();
            }
            throw e;
        }
        histogram = madeHistogram;
        resolve = madeResolve;
        bins = madeBins;
    }

    @Override
    public String name() {
        return "exposure";
    }

    /** The build of the histogram the device runs: "" the base one, "subgroup" with subgroup operations. */
    public String variant() {
        return histogram.variant();
    }

    /** The histogram's buffer, as the last run left it: for tests. */
    public PassBuffer bins() {
        return bins;
    }

    @Override
    public void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) {
        // Nothing here follows the render's size.
    }

    /** How many pixels wide and high the block one thread meters is, for a render of this size. */
    static int block(int renderWidth, int renderHeight) {
        return (long) renderWidth * renderHeight > LARGE_PICTURE ? 8 : 4;
    }

    @Override
    public void record(Context context) throws PackException {
        long outputView = outputs.view(output);
        if (outputView == 0) {
            throw new PackException("the pack's image " + output + " is not there to write", null, 0);
        }
        VkCommandBuffer commands = context.commands();
        vkCmdFillBuffer(commands, bins.buffer(), 0, VK_WHOLE_SIZE, 0);
        SpirvPasses.barrier(commands);
        Descriptor.Buffer binsBuffer = new Descriptor.Buffer(bins.buffer(), bins.size());
        int block = block(context.renderWidth(), context.renderHeight());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            histogram.bind(commands, context.frameBuffer(), Map.of("source", context.colour(), "bins", binsBuffer));
            ByteBuffer push = stack.malloc(4);
            push.putInt(0, block);
            histogram.push(commands, push);
            histogram.dispatch(commands, (context.renderWidth() + block - 1) / block,
                (context.renderHeight() + block - 1) / block);
            SpirvPasses.barrier(commands);
            resolve.bind(commands, context.frameBuffer(),
                Map.of("bins", binsBuffer, "exposure", new Descriptor.Storage(outputView)));
            resolve.dispatch(commands, 1, 1);
            SpirvPasses.barrier(commands);
            if (probe != null) {
                probe(commands, stack);
            }
        }
    }

    /** Reads back what was copied 120 frames ago, logs it, and copies the texel again. */
    private void probe(VkCommandBuffer commands, MemoryStack stack) {
        if (frame++ % 120 != 0) {
            return;
        }
        if (probeWritten) {
            probe.flush();
            ByteBuffer data = probe.mapped();
            float exposure = halfToFloat(data.getShort(0));
            float adapted = halfToFloat(data.getShort(2));
            log.accept(String.format(java.util.Locale.ROOT, "exposure probe ev=%.4f adapted=%.4f variant=%s",
                exposure > 0f ? Math.log(exposure) / Math.log(2.0) : Float.NaN, adapted,
                variant().isEmpty() ? "base" : variant()));
        }
        long image = outputs.image(output);
        if (image == 0) {
            return;
        }
        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
        region.get(0).imageExtent().set(1, 1, 1);
        vkCmdCopyImageToBuffer(commands, image, VK_IMAGE_LAYOUT_GENERAL, probe.buffer(), region);
        SpirvPasses.barrier(commands);
        probeWritten = true;
    }

    static float halfToFloat(short half) {
        return Float.float16ToFloat(half);
    }

    @Override
    public void neutral(VkCommandBuffer commands) {
        // An exposure of 0 is what the pack reads as "none yet": it then uses an exposure of 1.
        SpirvPasses.clear(commands, outputs.image(output));
    }

    @Override
    public void close() {
        histogram.close();
        resolve.close();
        bins.close();
        if (probe != null) {
            probe.close();
        }
    }
}
