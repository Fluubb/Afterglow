package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.core.PackException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.util.vma.VmaAllocationInfo;
import org.lwjgl.vulkan.VkBufferCreateInfo;

/**
 * A buffer a pass owns: a storage buffer on the device, or (readable) one the processor can read back, for a probe.
 * A uniform buffer when uniform is set, for the frame block where the host owns it.
 */
public final class PassBuffer implements AutoCloseable {
    private final PassDevice device;
    private final long buffer;
    private final long allocation;
    private final long size;
    /** The buffer's memory, when it is readable; null otherwise. */
    private final ByteBuffer mapped;

    public PassBuffer(PassDevice device, String name, long size, boolean readable, boolean uniform) throws PackException {
        this.device = device;
        this.size = size;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer handle = stack.mallocLong(1);
            PointerBuffer allocated = stack.mallocPointer(1);
            VmaAllocationCreateInfo how = VmaAllocationCreateInfo.calloc(stack);
            if (readable || uniform) {
                how.usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_HOST)
                    .flags(Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_RANDOM_BIT | Vma.VMA_ALLOCATION_CREATE_MAPPED_BIT);
            } else {
                how.usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE);
            }
            VmaAllocationInfo where = VmaAllocationInfo.calloc(stack);
            int usage = (uniform ? VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT : VK_BUFFER_USAGE_STORAGE_BUFFER_BIT)
                | VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_TRANSFER_SRC_BIT;
            int result = Vma.vmaCreateBuffer(device.vma(), VkBufferCreateInfo.calloc(stack).sType$Default().size(size)
                .usage(usage).sharingMode(VK_SHARING_MODE_EXCLUSIVE), how, handle, allocated, where);
            if (result != VK_SUCCESS) {
                throw new PackException("the pass buffer " + name + " (" + size + " bytes) could not be made: Vulkan "
                    + "error " + result, null, 0);
            }
            buffer = handle.get(0);
            allocation = allocated.get(0);
            mapped = readable || uniform ? MemoryUtil.memByteBuffer(where.pMappedData(), (int) size) : null;
        }
    }

    public long buffer() {
        return buffer;
    }

    public long size() {
        return size;
    }

    /** The buffer's memory in the machine's byte order; null unless it was made readable or uniform. */
    public ByteBuffer mapped() {
        return mapped == null ? null : mapped.duplicate().order(java.nio.ByteOrder.nativeOrder());
    }

    /** Makes what the processor wrote reach the device, or what the device wrote reach the processor. */
    public void flush() {
        Vma.vmaFlushAllocation(device.vma(), allocation, 0, VK_WHOLE_SIZE);
        Vma.vmaInvalidateAllocation(device.vma(), allocation, 0, VK_WHOLE_SIZE);
    }

    @Override
    public void close() {
        device.destroyLater().accept(() -> Vma.vmaDestroyBuffer(device.vma(), buffer, allocation));
    }
}
