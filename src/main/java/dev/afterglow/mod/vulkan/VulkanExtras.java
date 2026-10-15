package dev.afterglow.mod.vulkan;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.init.VulkanFeature;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import dev.afterglow.mod.mixin.FrontendGpuDeviceAccessor;
import dev.afterglow.mod.mixin.VulkanCommandEncoderAccessor;
import dev.afterglow.mod.mixin.VulkanDeviceAccessor;
import java.util.Set;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * What Afterglow does on the game's Vulkan device below the game's own graphics API: the pack's images and
 * compute programs. Everything here is null or false on OpenGL.
 */
public final class VulkanExtras {
    /** Storage writes from vertex and fragment shaders, and the image formats beyond the basic ones (r16ui, r8ui). */
    public static final FeatureSet FEATURES = new FeatureSet("Afterglow pack images", Set.of(), Set.of(
        new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "vertexPipelineStoresAndAtomics"),
        new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "fragmentStoresAndAtomics"),
        new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "shaderStorageImageExtendedFormats")));

    private VulkanExtras() {}

    /** The game's Vulkan device, or null when it runs on OpenGL. */
    public static VulkanDevice device() {
        Object frontend = RenderSystem.getDevice();
        if (!(frontend instanceof FrontendGpuDeviceAccessor accessor)) {
            return null;
        }
        return accessor.afterglow$backend() instanceof VulkanDevice vulkan ? vulkan : null;
    }

    /** True when the device can hold a pack's images: Vulkan, with every feature of FEATURES enabled. */
    public static boolean supported() {
        VulkanDevice device = device();
        return device != null && ((VulkanDeviceAccessor) (Object) device).afterglow$enabledFeatures().contains(FEATURES);
    }

    private static VulkanCommandEncoder encoder() {
        return (VulkanCommandEncoder) ((FrontendCommandEncoder) RenderSystem.getDevice().createCommandEncoder()).backend();
    }

    /** The command buffer the game is recording this frame into. Not inside a render pass. */
    public static VkCommandBuffer commandBuffer() {
        return ((VulkanCommandEncoderAccessor) (Object) encoder()).afterglow$commandBuffer();
    }

    /** Runs destroy once the frames that may still use an object are finished. */
    public static void destroyLater(Runnable destroy) {
        encoder().queueForDestroy(destroy::run);
    }

    /** The barrier the game puts after every render pass: all earlier writes visible to all later commands. */
    public static void barrier(VkCommandBuffer commandBuffer) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VulkanCommandEncoder.memoryBarrier(commandBuffer, stack);
        }
    }
}
