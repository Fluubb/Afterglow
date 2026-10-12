package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.afterglow.mod.EntityMarks;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * What a block entity's renderer submits is marked as a block entity's, with its block's ID.
 * require = 0: without these they are entities to a pack, as before.
 */
@Mixin(BlockEntityRenderDispatcher.class)
abstract class BlockEntityRenderDispatcherMixin {
    @Inject(method = "submit", at = @At("HEAD"), require = 0)
    private void afterglow$mark(BlockEntityRenderState state, PoseStack pose, SubmitNodeCollector collector,
                                CameraRenderState camera, CallbackInfo ci) {
        EntityMarks.pushBlockEntity(((BlockEntityRenderStateAccessor) state).afterglow$blockState());
    }

    @Inject(method = "submit", at = @At("RETURN"), require = 0)
    private void afterglow$unmark(BlockEntityRenderState state, PoseStack pose, SubmitNodeCollector collector,
                                  CameraRenderState camera, CallbackInfo ci) {
        EntityMarks.pop();
    }
}
