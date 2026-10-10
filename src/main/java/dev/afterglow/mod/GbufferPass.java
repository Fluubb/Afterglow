package dev.afterglow.mod;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.joml.Vector4fc;

/** Opens vanilla's main pass with the pack's extra buffers attached, and tracks whether that pass is open. */
public final class GbufferPass {
    /** The runner whose buffers are attached to the currently open main pass, or null. */
    public static PassRunner active;

    private GbufferPass() {}

    public static RenderPass open(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                  Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        PackManager packs = AfterglowMod.packs();
        PassRunner runner = packs == null ? null : packs.activeGbufferRunner();
        if (runner == null) {
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color, clear);
        runner.attachExtras(descriptor);
        RenderPass pass = encoder.createRenderPass(descriptor.withDepthAttachment(depth, depthClear).build());
        active = runner;
        return pass;
    }

    /** Called when the main pass has closed, and again at the end of the frame as a safety net. */
    public static void close() {
        active = null;
    }
}
