package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import dev.afterglow.mod.LevelColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** While the level is drawn into the pack's colour format, the game's main colour target is swapped for it. */
@Mixin(FrontendCommandEncoder.class)
abstract class FrontendCommandEncoderMixin {
    @ModifyVariable(method = "createRenderPass(Lcom/mojang/renderpearl/api/commands/RenderPassDescriptor;)Lcom/mojang/renderpearl/api/commands/RenderPass;",
        at = @At("HEAD"), argsOnly = true)
    private RenderPassDescriptor afterglow$levelColor(RenderPassDescriptor descriptor) {
        return LevelColor.redirect(descriptor);
    }

    @ModifyVariable(method = "clearColorTexture", at = @At("HEAD"), argsOnly = true)
    private GpuTexture afterglow$clearLevelColor(GpuTexture texture) {
        return LevelColor.texture(texture);
    }

    @ModifyVariable(method = "clearColorAndDepthTextures(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private GpuTexture afterglow$clearLevelColorAndDepth(GpuTexture texture) {
        return LevelColor.texture(texture);
    }

    @ModifyVariable(method = "clearColorAndDepthTextures(Lcom/mojang/renderpearl/api/textures/GpuTexture;Lorg/joml/Vector4fc;Lcom/mojang/renderpearl/api/textures/GpuTexture;DIIIII)V",
        at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private GpuTexture afterglow$clearLevelColorAndDepthRegion(GpuTexture texture) {
        return LevelColor.texture(texture);
    }
}
