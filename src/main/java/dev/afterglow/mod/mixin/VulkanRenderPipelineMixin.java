package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import dev.afterglow.mod.vulkan.PackImages;
import dev.afterglow.mod.vulkan.PackSetUser;
import java.nio.LongBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A pipeline whose shaders declare the pack's images gets the pack's set-1 layout after the game's set 0. */
@Mixin(VulkanRenderPipeline.class)
abstract class VulkanRenderPipelineMixin implements PackSetUser {
    @Unique
    private boolean afterglow$packSet;

    @Override
    public boolean afterglow$usesPackSet() {
        return afterglow$packSet;
    }

    @Override
    public void afterglow$setUsesPackSet(boolean value) {
        afterglow$packSet = value;
    }

    @Redirect(method = "compile", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;pSetLayouts(Ljava/nio/LongBuffer;)Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;"))
    private static VkPipelineLayoutCreateInfo afterglow$addPackSet(VkPipelineLayoutCreateInfo info, LongBuffer layouts,
            VulkanDevice device, BackendRenderPipeline.CreateInfo createInfo) {
        long pack = PackImages.layoutFor(createInfo.name());
        return pack == 0L ? info.pSetLayouts(layouts) : info.pSetLayouts(MemoryStack.stackGet().longs(layouts.get(0), pack));
    }

    @Inject(method = "compile", at = @At("RETURN"))
    private static void afterglow$mark(VulkanDevice device, BackendRenderPipeline.CreateInfo createInfo,
                                       CallbackInfoReturnable<VulkanRenderPipeline> cir) {
        if (PackImages.layoutFor(createInfo.name()) != 0L) {
            ((PackSetUser) (Object) cir.getReturnValue()).afterglow$setUsesPackSet(true);
        }
    }
}
