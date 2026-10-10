package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import dev.afterglow.core.UniformLayout;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import dev.afterglow.mod.PassRunner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FrontendRenderPass.class)
abstract class FrontendRenderPassMixin {
    /** Vanilla binds its own uniforms after choosing a pipeline; it knows nothing of the pack's block. */
    @Inject(method = "setPipeline", at = @At("TAIL"))
    private void afterglow$bindPackUniforms(CompiledRenderPipeline pipeline, CallbackInfo ci) {
        PassRunner runner = GbufferPass.active;
        if (runner != null && runner.variants().needsUniforms(pipeline)) {
            try {
                ((RenderPass) (Object) this).setUniform(UniformLayout.BLOCK_NAME, runner.uniformBuffer());
            } catch (RuntimeException e) {
                AfterglowMod.packs().failDuringFrame("the pack's uniforms could not be bound: " + e.getMessage(), e);
            }
        }
    }
}
