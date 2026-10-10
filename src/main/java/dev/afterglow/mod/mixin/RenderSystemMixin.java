package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.mod.GbufferPass;
import dev.afterglow.mod.PassRunner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RenderSystem.class)
abstract class RenderSystemMixin {
    /** Inside the gbuffer pass every pipeline is swapped for its variant. Outside it this is one null check. */
    @Inject(method = "getCompiledPipeline", at = @At("HEAD"), cancellable = true)
    private static void afterglow$variant(RenderPipeline pipeline, CallbackInfoReturnable<CompiledRenderPipeline> cir) {
        PassRunner runner = GbufferPass.active;
        if (runner == null) {
            return;
        }
        // get() never throws: a pipeline whose variant cannot be built keeps its original, the rest of the
        // pass keeps its variants, and the pack is turned off at the end of the frame.
        CompiledRenderPipeline variant = runner.variants().get(pipeline);
        if (variant != null) {
            cir.setReturnValue(variant);
        }
    }
}
