package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import dev.afterglow.mod.vulkan.PackImages;
import dev.afterglow.mod.vulkan.PackSetUser;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Binds the pack's set 1 whenever a pipeline that declares it is set. */
@Mixin(VulkanRenderPass.class)
abstract class VulkanRenderPassMixin {
    @Shadow
    @Final
    private VkCommandBuffer commandBuffer;

    @Inject(method = "setPipeline", at = @At("TAIL"))
    private void afterglow$bindPackSet(BackendRenderPipeline pipeline, CallbackInfo ci) {
        if (pipeline instanceof PackSetUser user && user.afterglow$usesPackSet()) {
            PackImages.bind(commandBuffer, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, ((VulkanRenderPipeline) pipeline).pipelineLayout());
        }
    }
}
