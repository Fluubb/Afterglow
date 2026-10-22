package dev.afterglow.mod.vulkan;

import static org.lwjgl.vulkan.VK10.*;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.afterglow.mod.BlockVolumeFiller;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkClearColorValue;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkImageSubresourceRange;

/**
 * Puts the sections BlockVolumeFiller wrote this frame into the pack's cells and sections images, on the frame's own
 * command buffer before the begin programs. The data goes in through vkCmdUpdateBuffer, which copies it into the
 * command buffer as it is recorded: no host memory a frame still in flight could be reading. Each section is one
 * 16x16x16 copy into the cells image and one texel into the sections image (its stamp).
 */
public final class BlockVolumeUpload implements AutoCloseable {
    /** One section's cells: 4096 r16ui texels. Within vkCmdUpdateBuffer's 65536-byte limit. */
    public static final int SECTION_BYTES = 4096 * 2;
    private static final int STAMPS_OFFSET = BlockVolumeFiller.MAX_SECTIONS * SECTION_BYTES;

    private final VulkanDevice device;
    private long buffer;
    private long allocation;

    public BlockVolumeUpload() {
        device = VulkanExtras.device();
    }

    /** cells holds count sections from byte 0; placed[i] is section i's texel in the sections image, stamps[i] its stamp. */
    public void record(ByteBuffer cells, int[][] placed, int[] stamps, int count, long cellsImage, long sectionsImage) {
        if (device == null || !ensureBuffer()) {
            return;
        }
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            // Last frame's copies out of the staging buffer are done before it is written again.
            VulkanExtras.barrier(commands);
            long address = MemoryUtil.memAddress(cells);
            for (int i = 0; i < count; i++) {
                nvkCmdUpdateBuffer(commands, buffer, (long) i * SECTION_BYTES, SECTION_BYTES, address + (long) i * SECTION_BYTES);
            }
            ByteBuffer stampBytes = stack.malloc(count * 4);
            for (int i = 0; i < count; i++) {
                stampBytes.putInt(i * 4, stamps[i]);
            }
            vkCmdUpdateBuffer(commands, buffer, STAMPS_OFFSET, stampBytes);
            VulkanExtras.barrier(commands);

            VkBufferImageCopy.Buffer cellCopies = VkBufferImageCopy.calloc(count, stack);
            VkBufferImageCopy.Buffer stampCopies = VkBufferImageCopy.calloc(count, stack);
            for (int i = 0; i < count; i++) {
                int[] t = placed[i];
                VkBufferImageCopy c = cellCopies.get(i).bufferOffset((long) i * SECTION_BYTES);
                c.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
                c.imageOffset().set(t[0] * 16, t[1] * 16, t[2] * 16);
                c.imageExtent().set(16, 16, 16);
                VkBufferImageCopy s = stampCopies.get(i).bufferOffset(STAMPS_OFFSET + i * 4L);
                s.imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
                s.imageOffset().set(t[0], t[1], t[2]);
                s.imageExtent().set(1, 1, 1);
            }
            vkCmdCopyBufferToImage(commands, buffer, cellsImage, VK_IMAGE_LAYOUT_GENERAL, cellCopies);
            vkCmdCopyBufferToImage(commands, buffer, sectionsImage, VK_IMAGE_LAYOUT_GENERAL, stampCopies);
            VulkanExtras.barrier(commands);
        }
    }

    /** Clears every stamp, so no section counts as written: for a new level, whose sections may share coordinates. */
    public void forget(long sectionsImage) {
        if (device == null) {
            return;
        }
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VulkanExtras.barrier(commands);
            vkCmdClearColorImage(commands, sectionsImage, VK_IMAGE_LAYOUT_GENERAL, VkClearColorValue.calloc(stack),
                VkImageSubresourceRange.calloc(stack).aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1));
            VulkanExtras.barrier(commands);
        }
    }

    private boolean ensureBuffer() {
        if (buffer != 0) {
            return true;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer handle = stack.mallocLong(1);
            PointerBuffer made = stack.mallocPointer(1);
            int result = Vma.vmaCreateBuffer(device.vma(), VkBufferCreateInfo.calloc(stack).sType$Default()
                    .size(STAMPS_OFFSET + BlockVolumeFiller.MAX_SECTIONS * 4L)
                    .usage(VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT)
                    .sharingMode(VK_SHARING_MODE_EXCLUSIVE),
                VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE), handle, made, null);
            if (result != VK_SUCCESS) {
                return false;
            }
            buffer = handle.get(0);
            allocation = made.get(0);
            return true;
        }
    }

    @Override
    public void close() {
        if (buffer != 0) {
            long b = buffer;
            long a = allocation;
            long vma = device.vma();
            VulkanExtras.destroyLater(() -> Vma.vmaDestroyBuffer(vma, b, a));
            buffer = 0;
        }
    }
}
