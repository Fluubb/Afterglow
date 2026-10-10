package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.afterglow.mod.AfterglowMod;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Inject(method = "render", at = @At("RETURN"))
    private void afterglow$afterLevel(GraphicsResourceAllocator allocator, boolean flag, CameraRenderState camera,
                                      GpuBufferSlice slice, Vector4f vector, boolean flag2, boolean flag3,
                                      CallbackInfo ci) {
        AfterglowMod.packs().afterLevel(camera);
    }
}
