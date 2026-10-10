package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.afterglow.mod.TerrainData;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Terrain vertex buffers must be readable as texel buffers, and every section must start on a quad boundary,
 * so a vertex shader can find its quad's corners. Neither can be changed after the buffers exist.
 */
@Mixin(SectionRenderDispatcher.class)
abstract class TerrainBufferMixin {
    private static final String INIT =
        "Lcom/mojang/blaze3d/vertex/UberGpuBuffer;<init>(Ljava/lang/String;IIILcom/mojang/blaze3d/vertex/StagingBuffer;)V";

    @ModifyArg(method = "lambda$new$0", require = 0, at = @At(value = "INVOKE", target = INIT, ordinal = 0), index = 1)
    private int afterglow$texelUsage(int usage) {
        TerrainData.texelUsageApplied = true;
        return usage | GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER;
    }

    @ModifyArg(method = "lambda$new$0", require = 0, at = @At(value = "INVOKE", target = INIT, ordinal = 0), index = 3)
    private int afterglow$quadAlignment(int vertexSize) {
        TerrainData.alignmentApplied = true;
        return vertexSize * 4;
    }
}
