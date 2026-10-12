package dev.afterglow.mod.sodium.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import dev.afterglow.mod.sodium.SodiumVertex;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The vertices Sodium writes for a block's model carry that block's ID. */
@Mixin(value = BlockRenderer.class, remap = false)
abstract class BlockRendererMixin {
    @Inject(method = "renderModel", at = @At("HEAD"), require = 0)
    private void afterglow$block(CallbackInfo ci, @Local(argsOnly = true) BlockState state) {
        SodiumVertex.block(state);
    }
}
