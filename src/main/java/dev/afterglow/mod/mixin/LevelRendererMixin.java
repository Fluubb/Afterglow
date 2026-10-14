package dev.afterglow.mod.mixin;

import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void afterglow$beforeLevel(GraphicsResourceAllocator allocator, boolean flag, CameraRenderState camera,
                                       GpuBufferSlice slice, Vector4f vector, boolean flag2, boolean flag3,
                                       CallbackInfo ci) {
        AfterglowMod.packs().beforeLevel(camera);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void afterglow$afterLevel(GraphicsResourceAllocator allocator, boolean flag, CameraRenderState camera,
                                      GpuBufferSlice slice, Vector4f vector, boolean flag2, boolean flag3,
                                      CallbackInfo ci) {
        GbufferPass.close();
        AfterglowMod.packs().afterLevel(camera);
    }

    /** Entities for the shadow pass are submitted while the game still has their render states. */
    @Inject(method = "submitFeatures", at = @At("HEAD"), require = 0)
    private void afterglow$beforeFeatures(net.minecraft.client.renderer.state.level.LevelRenderState state,
                                          net.minecraft.client.renderer.SubmitNodeCollector collector, boolean outline,
                                          CallbackInfo ci) {
        AfterglowMod.packs().beforeFeatures((LevelRenderer) (Object) this, state);
    }

    /** The one place vanilla opens its main pass. require = 0: if a game update moves it, run as slice 1. */
    @Redirect(method = "lambda$addMainPass$0", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass afterglow$openMainPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                              Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        AfterglowMod.packs().beforeMainPass((LevelRenderer) (Object) this, encoder);
        AfterglowMod.packs().mainPassRedirected();
        return GbufferPass.open(encoder, label, color, clear, depth, depthClear);
    }

    @Inject(method = "executeClassicTransparency", at = @At("RETURN"), require = 0)
    private void afterglow$mainPassDone(CallbackInfo ci) {
        GbufferPass.close();
    }

    @Inject(method = "executeOit", at = @At("HEAD"), require = 0)
    private void afterglow$beforeOit(CallbackInfo ci) {
        GbufferPass.close();
        AfterglowMod.packs().runDeferred();
    }

    @Shadow
    private void executeClassicTransparency(ChunkSectionsToRender sections, FeatureRenderDispatcher.PreparedFrame frame,
                                            RenderPass pass) {
        throw new AssertionError();
    }

    /**
     * Classic transparency draws in the same pass as opaque geometry. The pack's deferred programs belong
     * between the two, so the pass is split here. require = 0: if a game update moves the call, the deferred
     * programs run before the composites instead.
     */
    @Redirect(method = "lambda$addMainPass$0", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;executeClassicTransparency(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
    private void afterglow$deferredBeforeTransparency(LevelRenderer self, ChunkSectionsToRender sections,
                                                      FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass) {
        this.executeClassicTransparency(sections, frame, GbufferPass.beforeTransparency(pass));
    }

    /** Vanilla closes the pass it opened; after a split that pass is already closed and another one is open. */
    @Redirect(method = "lambda$addMainPass$0", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/RenderPass;close()V"))
    private void afterglow$closeMainPass(RenderPass pass) {
        GbufferPass.closeMain(pass);
    }
}
