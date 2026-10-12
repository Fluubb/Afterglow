package dev.afterglow.mod.mixin;

import dev.afterglow.mod.EntityMarks;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While a model of a block entity is turned into vertices, the draws it starts are noted as block entity draws. */
@Mixin(ModelFeatureRenderer.class)
abstract class ModelFeatureRendererMixin {
    @Inject(method = "prepareModel", at = @At("HEAD"), require = 0)
    private void afterglow$building(ModelFeatureRenderer.Submit<?> submit, CallbackInfo ci) {
        EntityMarks.building = EntityMarks.isBlockEntity(submit.lightCoords());
    }

    @Inject(method = "prepareModel", at = @At("RETURN"), require = 0)
    private void afterglow$built(ModelFeatureRenderer.Submit<?> submit, CallbackInfo ci) {
        EntityMarks.building = false;
    }
}
