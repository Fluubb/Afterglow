package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.mod.EntityMarks;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While a block entity draw is issued, the pipeline it asks for is replaced by the block entity program's variant. */
@Mixin(PreparedRenderType.class)
abstract class PreparedRenderTypeMixin {
    @Inject(method = "draw", at = @At("HEAD"), require = 0)
    private void afterglow$drawing(StagedVertexBuffer.ExecuteInfo info, RenderPass pass, RenderPipeline pipeline, CallbackInfo ci) {
        EntityMarks.drawing = EntityMarks.isBlockEntityDraw((PreparedRenderType) (Object) this);
    }

    @Inject(method = "draw", at = @At("RETURN"), require = 0)
    private void afterglow$drawn(StagedVertexBuffer.ExecuteInfo info, RenderPass pass, RenderPipeline pipeline, CallbackInfo ci) {
        EntityMarks.drawing = false;
    }
}
