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
        RenderPass pass;
        try {
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color, clear);
            runner.attachExtras(descriptor, color);
            pass = encoder.createRenderPass(descriptor.withDepthAttachment(depth, depthClear).build());
        } catch (RuntimeException e) {
            // Vanilla must still get its pass: open the ordinary one and turn the pack off after this frame.
            packs.failDuringFrame("the main pass could not be opened with the pack's buffers: " + e.getMessage(), e);
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        active = runner;
        return pass;
    }

    /** Called when the main pass has closed, and again at the end of the frame as a safety net. */
    public static void close() {
        active = null;
    }

    /** A runner that is being released can never be the active one afterwards. */
    static void forget(PassRunner runner) {
        if (active == runner) {
            active = null;
        }
    }
}
