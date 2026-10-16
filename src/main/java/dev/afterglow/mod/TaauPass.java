package dev.afterglow.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.core.FrameState;
import dev.afterglow.core.PackException;
import dev.afterglow.core.TaauHistory;
import dev.afterglow.core.TaauShader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;

/**
 * TAAU's textures and draws: the resolve into one of two window-sized RGBA16F histories (reading the other), then the
 * sharpen into the output that final reads as colortex0, with mipmaps when final reads a level of colortex0.
 */
final class TaauPass implements AutoCloseable {
    interface Pipelines {
        CompiledRenderPipeline build(String name, String fragment, List<String> samplers, List<String> blocks,
                                     GpuFormat target) throws PackException;
    }

    private static final int USAGE = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
        | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
    private static final Vector4f ZERO = new Vector4f();

    private final GpuDevice device;
    private final CompiledRenderPipeline resolve;
    private final CompiledRenderPipeline sharpen;
    private final CompiledRenderPipeline mip;
    private final GpuBuffer config;
    private final GpuTexture[] history = new GpuTexture[2];
    private final GpuTextureView[] historyView = new GpuTextureView[2];
    private GpuTexture output;
    private GpuTextureView outputView;
    private GpuTextureView[] outputLevels;
    private int width;
    private int height;
    private boolean mipmapped;
    /** The history this frame writes; the other one holds last frame's. */
    private int written;
    private TaauHistory.Frame last;

    TaauPass(GpuDevice device, Pipelines pipelines) throws PackException {
        this.device = device;
        List<String> block = List.of(TaauShader.CONFIG_BLOCK);
        resolve = pipelines.build("internal/taau_resolve", TaauShader.RESOLVE_FRAGMENT,
            List.of("CurrentSampler", "DepthSampler", "HandDepthSampler", "HistorySampler"), block, GpuFormat.RGBA16_FLOAT);
        sharpen = pipelines.build("internal/taau_sharpen", TaauShader.SHARPEN_FRAGMENT,
            List.of("ResolvedSampler"), block, GpuFormat.RGBA16_FLOAT);
        mip = pipelines.build("internal/taau_mip", PassRunner.BLIT_FRAGMENT, List.of("InSampler"), List.of(), GpuFormat.RGBA16_FLOAT);
        config = device.createBuffer(() -> "afterglow taau config", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
            (long) TaauShader.CONFIG_SIZE);
    }

    private void ensure(int w, int h, boolean mips) {
        if (w == width && h == height && mips == mipmapped && output != null) {
            return;
        }
        closeTextures();
        width = w;
        height = h;
        mipmapped = mips;
        CommandEncoder encoder = device.createCommandEncoder();
        for (int i = 0; i < 2; i++) {
            history[i] = device.createTexture("afterglow taau history " + i, USAGE, GpuFormat.RGBA16_FLOAT, w, h, 1, 1);
            historyView[i] = device.createTextureView(history[i]);
            encoder.clearColorTexture(history[i], ZERO);
        }
        int levels = mips ? 32 - Integer.numberOfLeadingZeros(Math.max(w, h)) : 1;
        output = device.createTexture("afterglow taau output", USAGE, GpuFormat.RGBA16_FLOAT, w, h, 1, levels);
        outputView = device.createTextureView(output);
        outputLevels = new GpuTextureView[levels];
        for (int level = 0; level < levels; level++) {
            outputLevels[level] = device.createTextureView(output, level, 1);
        }
        last = null;
    }

    void resolve(CommandEncoder encoder, GpuTextureView current, GpuTextureView depth, GpuTextureView depthWithHand,
                 FrameState state, FrameState previous, String dimension, int outputWidth, int outputHeight,
                 float sharpness, boolean mips) {
        ensure(outputWidth, outputHeight, mips);
        TaauHistory.Frame now = new TaauHistory.Frame(state.frameCounter(), outputWidth, outputHeight,
            (int) state.viewWidth(), (int) state.viewHeight(), dimension,
            state.cameraPosition().x(), state.cameraPosition().y(), state.cameraPosition().z());
        boolean reset = previous == null || TaauHistory.resets(last, now);
        last = now;
        Matrix4f reprojection = previous == null ? new Matrix4f() : TaauShader.reprojection(state, previous);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(TaauShader.CONFIG_SIZE).order(ByteOrder.nativeOrder());
            TaauShader.writeConfig(data, reprojection, state, outputWidth, outputHeight,
                reset ? 0f : TaauHistory.WEIGHT, sharpness);
            encoder.writeToBuffer(config.slice(), data);
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuTextureView into = historyView[written];
        GpuTextureView from = historyView[1 - written];
        draw(encoder, "afterglow taau resolve", resolve, into, pass -> {
            pass.setUniform("CurrentSampler", current, linear);
            pass.setUniform("DepthSampler", depth, nearest);
            pass.setUniform("HandDepthSampler", depthWithHand, nearest);
            pass.setUniform("HistorySampler", from, linear);
            pass.setUniform(TaauShader.CONFIG_BLOCK, config);
        });
        draw(encoder, "afterglow taau sharpen", sharpen, outputLevels[0], pass -> {
            pass.setUniform("ResolvedSampler", into, nearest);
            pass.setUniform(TaauShader.CONFIG_BLOCK, config);
        });
        for (int level = 1; level < outputLevels.length; level++) {
            GpuTextureView source = outputLevels[level - 1];
            draw(encoder, "afterglow taau mipmap", mip, outputLevels[level], pass -> pass.setUniform("InSampler", source, linear));
        }
        written = 1 - written;
    }

    private static void draw(CommandEncoder encoder, String label, CompiledRenderPipeline pipeline, GpuTextureView target,
                             Consumer<RenderPass> bind) {
        try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(() -> label).withColorAttachment(target).build())) {
            pass.setPipeline(pipeline);
            bind.accept(pass);
            pass.draw(3, 1, 0, 0);
        }
    }

    /** What final reads as colortex0 this frame: all levels when it was made with mipmaps. */
    GpuTextureView output() {
        return outputView;
    }

    boolean outputMipmapped() {
        return mipmapped;
    }

    private void closeTextures() {
        for (int i = 0; i < 2; i++) {
            close(historyView[i]);
            close(history[i]);
            historyView[i] = null;
            history[i] = null;
        }
        if (outputLevels != null) {
            for (GpuTextureView level : outputLevels) {
                close(level);
            }
        }
        close(outputView);
        close(output);
        outputLevels = null;
        outputView = null;
        output = null;
        width = 0;
        height = 0;
    }

    private static void close(AutoCloseable resource) {
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception e) {
                AfterglowMod.LOGGER.error("Error releasing a GPU resource", e);
            }
        }
    }

    @Override
    public void close() {
        closeTextures();
        close(config);
    }
}
