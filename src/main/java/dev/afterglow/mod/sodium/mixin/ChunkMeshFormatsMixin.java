package dev.afterglow.mod.sodium.mixin;

import dev.afterglow.mod.sodium.SodiumVertex;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkMeshFormats;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sodium asks here which vertex its terrain is meshed and drawn with. */
@Mixin(value = ChunkMeshFormats.class, remap = false)
abstract class ChunkMeshFormatsMixin {
    @Inject(method = "getCurrent", at = @At("RETURN"), cancellable = true, require = 0)
    private static void afterglow$extend(CallbackInfoReturnable<ChunkVertexType> cir) {
        cir.setReturnValue(SodiumVertex.wrap(cir.getReturnValue()));
    }
}
