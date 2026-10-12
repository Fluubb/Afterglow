package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.afterglow.mod.EntityMarks;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What an entity's renderer submits is marked with the pack's ID for that kind of entity.
 * require = 0: without these entityId is zero.
 */
@Mixin(EntityRenderDispatcher.class)
abstract class EntityRenderDispatcherMixin {
    @Inject(method = "submit", at = @At("HEAD"), require = 0)
    private void afterglow$mark(EntityRenderState state, CameraRenderState camera, double x, double y, double z, PoseStack pose,
                                SubmitNodeCollector collector, CallbackInfo ci) {
        EntityMarks.pushEntity(state.entityType);
    }

    @Inject(method = "submit", at = @At("RETURN"), require = 0)
    private void afterglow$unmark(EntityRenderState state, CameraRenderState camera, double x, double y, double z, PoseStack pose,
                                  SubmitNodeCollector collector, CallbackInfo ci) {
        EntityMarks.pop();
    }
}
