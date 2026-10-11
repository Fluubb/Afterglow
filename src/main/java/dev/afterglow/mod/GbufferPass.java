package dev.afterglow.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.core.PassStage;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.joml.Vector4fc;

/**
 * Opens the game's sky pass, main pass and hand pass with the pack's extra buffers attached, and tracks which of
 * them is open.
 */
public final class GbufferPass {
    /** The runner whose buffers are attached to the currently open pass, or null. */
    public static PassRunner active;

    /** How the current main pass was opened, kept so it can be reopened after the deferred stage. */
    private static CommandEncoder encoder;
    private static Supplier<String> label;
    private static GpuTextureView color;
    private static GpuTextureView depth;
    /** The pass that replaced vanilla's own after a split; vanilla still holds the one that was closed. */
    private static RenderPass replacement;
    /** The stage whose attachments the open pass has. */
    private static PassStage stage = PassStage.OPAQUE;
    /** True once the close redirect has run: without it a split would leave a pass open. */
    private static boolean closeHookSeen;
    /** True once each hook has run: a pack with a program for that pass warns when its hook never does. */
    public static boolean skyHookSeen;
    public static boolean handHookSeen;
    /** The depth texture of this frame's hand pass, or null when no hand has been drawn yet this frame. */
    private static GpuTextureView handDepth;

    private GbufferPass() {}

    public static RenderPass open(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                  Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        GbufferPass.encoder = encoder;
        GbufferPass.label = label;
        GbufferPass.color = color;
        GbufferPass.depth = depth;
        stage = PassStage.OPAQUE;
        PackManager packs = AfterglowMod.packs();
        PassRunner runner = packs == null ? null : packs.activeGbufferRunner();
        if (runner == null) {
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        RenderPass pass;
        try {
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color, clear);
            runner.attachExtras(descriptor, color, PassStage.OPAQUE, true);
            pass = encoder.createRenderPass(descriptor.withDepthAttachment(depth, depthClear).build());
        } catch (RuntimeException e) {
            // Vanilla must still get its pass: open the ordinary one and turn the pack off after this frame.
            packs.failDuringFrame("the main pass could not be opened with the pack's buffers: " + e.getMessage(), e);
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        active = runner;
        return pass;
    }

    /** Opens the game's sky pass, with the pack's sky buffers attached when it has sky programs. */
    public static RenderPass openSky(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                     Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        skyHookSeen = true;
        return openStage(PassStage.SKY, encoder, label, color, clear, depth, depthClear);
    }

    /** Opens the game's hand pass likewise, and remembers its depth texture for the composites. */
    public static RenderPass openHand(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                      Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        handHookSeen = true;
        handDepth = depth;
        return openStage(PassStage.HAND, encoder, label, color, clear, depth, depthClear);
    }

    /** The hand pass's depth texture, once per frame: null when the hand was not drawn. */
    public static GpuTextureView takeHandDepth() {
        GpuTextureView taken = handDepth;
        handDepth = null;
        return taken;
    }

    private static RenderPass openStage(PassStage opened, CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                        Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        PackManager packs = AfterglowMod.packs();
        PassRunner runner = packs == null ? null : packs.activeGbufferRunner();
        if (runner == null || !runner.hasStage(opened)) {
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        RenderPass pass;
        try {
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color, clear);
            runner.attachExtras(descriptor, color, opened, false);
            pass = encoder.createRenderPass(descriptor.withDepthAttachment(depth, depthClear).build());
        } catch (RuntimeException e) {
            // The game must still get its pass: open the ordinary one and turn the pack off after this frame.
            packs.failDuringFrame("the " + opened.name().toLowerCase(java.util.Locale.ROOT)
                + " pass could not be opened with the pack's buffers: " + e.getMessage(), e);
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        active = runner;
        stage = opened;
        return pass;
    }

    /**
     * Called between the game's opaque and translucent drawing with the open main pass. When the pack has deferred
     * programs or a translucent stage, the pass is closed, the deferred programs run, the depth so far is captured,
     * and a new pass is returned, nothing cleared, with the translucent stage's attachments if there is one.
     * Otherwise the same pass is returned.
     */
    public static RenderPass beforeTransparency(RenderPass pass) {
        PackManager packs = AfterglowMod.packs();
        if (PackManager.NO_PASS_SPLIT || !closeHookSeen || encoder == null || packs == null
                || !(packs.wantsDeferred() || packs.wantsTranslucentStage())) {
            return pass;
        }
        pass.close();
        packs.beforeTranslucents();
        RenderPass next;
        try {
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color);
            if (active != null) {
                stage = active.hasTranslucentStage() ? PassStage.TRANSLUCENT : PassStage.OPAQUE;
                active.attachExtras(descriptor, color, stage, false);
            }
            next = encoder.createRenderPass(descriptor.withDepthAttachment(depth, OptionalDouble.empty()).build());
        } catch (RuntimeException e) {
            // Vanilla must still get a pass for its translucent drawing.
            packs.failDuringFrame("the main pass could not be reopened after the deferred programs: " + e.getMessage(), e);
            active = null;
            stage = PassStage.OPAQUE;
            next = encoder.createRenderPass(label, color, Optional.empty(), depth, OptionalDouble.empty());
        }
        RenderSystem.bindDefaultUniforms(next);
        replacement = next;
        return next;
    }

    /** Stands in for vanilla's close of its main pass: closes whichever pass is really open. */
    public static void closeMain(RenderPass pass) {
        closeHookSeen = true;
        RenderPass open = replacement == null ? pass : replacement;
        replacement = null;
        encoder = null;
        label = null;
        color = null;
        depth = null;
        open.close();
    }

    /** Called when a pass of the pack's has closed, and again at the end of the frame as a safety net. */
    public static void close() {
        active = null;
        stage = PassStage.OPAQUE;
    }

    /** The variants for whichever stage is open, or null when the pack has no part in it. */
    public static VariantSource variants() {
        PassRunner runner = active;
        return runner == null ? null : runner.variants(stage);
    }

    /** A runner that is being released can never be the active one afterwards. */
    static void forget(PassRunner runner) {
        if (active == runner) {
            active = null;
        }
    }
}
