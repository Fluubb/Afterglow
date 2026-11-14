package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.VK_FORMAT_R16G16B16A16_SFLOAT;

import dev.afterglow.core.BloomLevels;
import dev.afterglow.core.NativePasses.PassRequest;
import dev.afterglow.core.PackException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * Bloom (src/main/passes/bloom/bloom.slang): the picture is blurred down a chain of ever smaller images, summed back
 * up, and the result written into the pack's output image. The chain is one image a level, since a level is half the
 * one before rounded up (BloomLevels), which the mips of a single image are not.
 */
public final class BloomPass implements NativePass {
    private final SpirvPasses host;
    private final PassOutputs outputs;
    private final String output;
    private final int levels;
    private final PassPipeline downsample;
    private final PassPipeline upsample;
    private final List<PassImage> chain = new ArrayList<>();
    private int width;
    private int height;

    public BloomPass(PassRequest request, SpirvPasses host, PassOutputs outputs) throws PackException {
        this.host = host;
        this.outputs = outputs;
        this.output = request.outputImage();
        this.levels = request.constants().getOrDefault("LEVELS", 6);
        this.downsample = host.pipeline("bloom", "downsample", request.constants());
        try {
            this.upsample = host.pipeline("bloom", "upsample", request.constants());
        } catch (PackException | RuntimeException e) {
            downsample.close();
            throw e;
        }
    }

    @Override
    public String name() {
        return "bloom";
    }

    @Override
    public void allocate(VkCommandBuffer commands, int renderWidth, int renderHeight) throws PackException {
        if (!chain.isEmpty() && renderWidth == width && renderHeight == height) {
            return;
        }
        closeChain();
        width = renderWidth;
        height = renderHeight;
        int[][] sizes = BloomLevels.sizes(renderWidth, renderHeight, levels);
        for (int level = 0; level < levels; level++) {
            chain.add(new PassImage(host.device(), commands, "bloom level " + level, VK_FORMAT_R16G16B16A16_SFLOAT,
                sizes[level][0], sizes[level][1]));
        }
    }

    @Override
    public void record(Context context) throws PackException {
        long outputView = outputs.view(output);
        int[] outputSize = outputs.size(output);
        if (outputView == 0 || outputSize == null) {
            throw new PackException("the pack's image " + output + " is not there to write", null, 0);
        }
        if (chain.isEmpty() || context.renderWidth() != width || context.renderHeight() != height) {
            allocate(context.commands(), context.renderWidth(), context.renderHeight());
            SpirvPasses.barrier(context.commands());
        }
        VkCommandBuffer commands = context.commands();
        long sampler = host.linearSampler();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer push = stack.malloc(20);
            // Down: level 0 from the picture, each next level from the one before.
            for (int level = 0; level < levels; level++) {
                PassImage target = chain.get(level);
                Descriptor.Sampled source = level == 0 ? context.colour()
                    : new Descriptor.Sampled(chain.get(level - 1).view(), sampler);
                int sourceWidth = level == 0 ? context.renderWidth() : chain.get(level - 1).width();
                int sourceHeight = level == 0 ? context.renderHeight() : chain.get(level - 1).height();
                run(downsample, context, push, source, sourceWidth, sourceHeight, target.view(), target.width(),
                    target.height(), level);
            }
            // Up: from the smallest level, each level takes in the blurred one below it.
            for (int level = levels - 2; level >= 0; level--) {
                PassImage source = chain.get(level + 1);
                PassImage target = chain.get(level);
                run(upsample, context, push, new Descriptor.Sampled(source.view(), sampler), source.width(),
                    source.height(), target.view(), target.width(), target.height(), level);
            }
            PassImage top = chain.get(0);
            run(upsample, context, push, new Descriptor.Sampled(top.view(), sampler), top.width(), top.height(),
                outputView, outputSize[0], outputSize[1], -1);
        }
    }

    private void run(PassPipeline pipeline, Context context, ByteBuffer push, Descriptor.Sampled source,
                     int sourceWidth, int sourceHeight, long target, int targetWidth, int targetHeight, int level)
            throws PackException {
        VkCommandBuffer commands = context.commands();
        pipeline.bind(commands, context.frameBuffer(), Map.of("source", source, "target", new Descriptor.Storage(target)));
        push.putInt(0, sourceWidth).putInt(4, sourceHeight).putInt(8, targetWidth).putInt(12, targetHeight)
            .putInt(16, level);
        pipeline.push(commands, push);
        pipeline.dispatch(commands, targetWidth, targetHeight);
        SpirvPasses.barrier(commands);
    }

    @Override
    public void neutral(VkCommandBuffer commands) {
        SpirvPasses.clear(commands, outputs.image(output));
    }

    private void closeChain() {
        chain.forEach(PassImage::close);
        chain.clear();
    }

    @Override
    public void close() {
        closeChain();
        downsample.close();
        upsample.close();
    }
}
