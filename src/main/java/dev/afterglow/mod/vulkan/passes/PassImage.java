package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.core.PackException;
import java.nio.LongBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.VkClearColorValue;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.lwjgl.vulkan.VkImageMemoryBarrier;
import org.lwjgl.vulkan.VkImageSubresourceRange;
import org.lwjgl.vulkan.VkImageViewCreateInfo;

/**
 * A 2D (or 3D) image a pass owns: written as a storage image, read through a sampler, cleared to zero when made, in the
 * general layout for its whole life.
 */
public final class PassImage implements AutoCloseable {
    private final PassDevice device;
    private final long image;
    private final long allocation;
    private final long view;
    private final int width;
    private final int height;
    private final int depth;

    public PassImage(PassDevice device, VkCommandBuffer commands, String name, int format, int width, int height)
            throws PackException {
        this(device, commands, name, format, width, height, 1);
    }

    /** A 3D image when depth is above 1. */
    public PassImage(PassDevice device, VkCommandBuffer commands, String name, int format, int width, int height,
                     int depth) throws PackException {
        this.device = device;
        this.width = width;
        this.height = height;
        this.depth = depth;
        boolean three = depth > 1;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageCreateInfo info = VkImageCreateInfo.calloc(stack).sType$Default()
                .imageType(three ? VK_IMAGE_TYPE_3D : VK_IMAGE_TYPE_2D).format(format).mipLevels(1).arrayLayers(1)
                .samples(VK_SAMPLE_COUNT_1_BIT).tiling(VK_IMAGE_TILING_OPTIMAL)
                .usage(VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT
                    | VK_IMAGE_USAGE_TRANSFER_SRC_BIT)
                .sharingMode(VK_SHARING_MODE_EXCLUSIVE).initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
            info.extent().set(width, height, depth);
            LongBuffer handle = stack.mallocLong(1);
            PointerBuffer allocated = stack.mallocPointer(1);
            int result = Vma.vmaCreateImage(device.vma(), info,
                VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE), handle, allocated,
                null);
            if (result != VK_SUCCESS) {
                throw new PackException("the pass image " + name + " (" + width + "x" + height
                    + (three ? "x" + depth : "") + ") could not be made: Vulkan error " + result, null, 0);
            }
            image = handle.get(0);
            allocation = allocated.get(0);
            VkImageSubresourceRange range = VkImageSubresourceRange.calloc(stack)
                .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
            int viewResult = vkCreateImageView(device.vk(), VkImageViewCreateInfo.calloc(stack).sType$Default()
                .image(image).viewType(three ? VK_IMAGE_VIEW_TYPE_3D : VK_IMAGE_VIEW_TYPE_2D).format(format).subresourceRange(range), null, handle);
            if (viewResult != VK_SUCCESS) {
                Vma.vmaDestroyImage(device.vma(), image, allocation);
                throw new PackException("a view of the pass image " + name + " could not be made: Vulkan error "
                    + viewResult, null, 0);
            }
            view = handle.get(0);
            VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack).sType$Default()
                .oldLayout(VK_IMAGE_LAYOUT_UNDEFINED).newLayout(VK_IMAGE_LAYOUT_GENERAL)
                .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
                .image(image).subresourceRange(range).dstAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
            vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, null,
                null, barrier);
            vkCmdClearColorImage(commands, image, VK_IMAGE_LAYOUT_GENERAL, VkClearColorValue.calloc(stack), range);
        }
    }

    public long image() {
        return image;
    }

    public long view() {
        return view;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** 1 for a 2D image. */
    public int depth() {
        return depth;
    }

    @Override
    public void close() {
        device.destroyLater().accept(() -> {
            vkDestroyImageView(device.vk(), view, null);
            Vma.vmaDestroyImage(device.vma(), image, allocation);
        });
    }
}
