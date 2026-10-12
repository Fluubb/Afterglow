package dev.afterglow.mod.sodium.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.afterglow.mod.sodium.SodiumVertex;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A fluid's vertices carry the fluid's ID, also where it shares its block with a plant or a waterlogged block,
 * as they do in OptiFine and Iris.
 */
@Mixin(value = DefaultFluidRenderer.class, remap = false)
abstract class DefaultFluidRendererMixin {
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void afterglow$fluid(CallbackInfo ci, @Local(argsOnly = true) FluidState fluid) {
        SodiumVertex.block(fluid.createLegacyBlock());
    }
}
