package dev.afterglow.mod.mixin;

import dev.afterglow.mod.EntityMarks;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Each draw a group of submissions starts is shown to EntityMarks.
 * require = 0: without it block entities are drawn by the entity program.
 */
@Mixin(targets = "net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer$Group")
abstract class RenderTypeGroupMixin {
    @Redirect(method = "getOrAddDraw", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/rendertype/RenderType;prepare()Lnet/minecraft/client/renderer/rendertype/PreparedRenderType;"))
    private PreparedRenderType afterglow$started(RenderType type) {
        return EntityMarks.started(type.prepare());
    }
}
