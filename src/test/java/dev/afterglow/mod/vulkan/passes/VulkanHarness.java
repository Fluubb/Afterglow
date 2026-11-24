package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.EXTDebugUtils.*;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK12.VK_API_VERSION_1_2;

import dev.afterglow.core.PackException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.lwjgl.util.vma.VmaVulkanFunctions;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VkApplicationInfo;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkCommandBufferAllocateInfo;
import org.lwjgl.vulkan.VkCommandBufferBeginInfo;
import org.lwjgl.vulkan.VkCommandPoolCreateInfo;
import org.lwjgl.vulkan.VkDebugUtilsMessengerCallbackDataEXT;
import org.lwjgl.vulkan.VkDebugUtilsMessengerCallbackEXT;
import org.lwjgl.vulkan.VkDebugUtilsMessengerCreateInfoEXT;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkDeviceCreateInfo;
import org.lwjgl.vulkan.VkDeviceQueueCreateInfo;
import org.lwjgl.vulkan.VkExtensionProperties;
import org.lwjgl.vulkan.VkInstance;
import org.lwjgl.vulkan.VkInstanceCreateInfo;
import org.lwjgl.vulkan.VkLayerProperties;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkQueue;
import org.lwjgl.vulkan.VkQueueFamilyProperties;
import org.lwjgl.vulkan.VkSubmitInfo;

/**
 * A bare Vulkan device for running the native passes in tests: the first device the machine has, with push
 * descriptors as the game's has, and the validation layer when it is installed. Every validation error is kept.
 */
final class VulkanHarness implements AutoCloseable {
    private static final String VALIDATION = "VK_LAYER_KHRONOS_validation";

    private VkInstance instance;
    private VkDevice device;
    private VkQueue queue;
    private long vma;
    private long pool;
    private long messenger;
    private VkDebugUtilsMessengerCallbackEXT callback;
    private final List<Runnable> destroyLater = new ArrayList<>();
    final List<String> validationErrors = new ArrayList<>();
    boolean validating;
    Set<String> capabilities = Set.of();

    /** The harness, or null when the machine has no Vulkan device that can run the passes. */
    static VulkanHarness open() {
        VulkanHarness harness = new VulkanHarness();
        try {
            if (harness.start()) {
                return harness;
            }
        } catch (UnsatisfiedLinkError | RuntimeException e) {
            System.err.println("No Vulkan for the native pass tests: " + e);
        }
        harness.close();
        return null;
    }

    private boolean start() {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer count = stack.mallocInt(1);
            vkEnumerateInstanceLayerProperties(count, null);
            VkLayerProperties.Buffer layers = VkLayerProperties.malloc(count.get(0), stack);
            vkEnumerateInstanceLayerProperties(count, layers);
            for (VkLayerProperties layer : layers) {
                validating |= layer.layerNameString().equals(VALIDATION);
            }
            VkInstanceCreateInfo instanceInfo = VkInstanceCreateInfo.calloc(stack).sType$Default()
                .pApplicationInfo(VkApplicationInfo.calloc(stack).sType$Default().apiVersion(VK_API_VERSION_1_2));
            if (validating) {
                instanceInfo.ppEnabledLayerNames(stack.pointers(stack.UTF8(VALIDATION)))
                    .ppEnabledExtensionNames(stack.pointers(stack.UTF8(VK_EXT_DEBUG_UTILS_EXTENSION_NAME)));
            }
            PointerBuffer out = stack.mallocPointer(1);
            if (vkCreateInstance(instanceInfo, null, out) != VK_SUCCESS) {
                return false;
            }
            instance = new VkInstance(out.get(0), instanceInfo);
            if (validating) {
                callback = VkDebugUtilsMessengerCallbackEXT.create((severity, types, data, user) -> {
                    validationErrors.add(VkDebugUtilsMessengerCallbackDataEXT.create(data).pMessageString());
                    return VK_FALSE;
                });
                LongBuffer handle = stack.mallocLong(1);
                vkCreateDebugUtilsMessengerEXT(instance, VkDebugUtilsMessengerCreateInfoEXT.calloc(stack).sType$Default()
                    .messageSeverity(VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT)
                    .messageType(VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_GENERAL_BIT_EXT)
                    .pfnUserCallback(callback), null, handle);
                messenger = handle.get(0);
            }

            vkEnumeratePhysicalDevices(instance, count, null);
            if (count.get(0) == 0) {
                return false;
            }
            PointerBuffer devices = stack.mallocPointer(count.get(0));
            vkEnumeratePhysicalDevices(instance, count, devices);
            VkPhysicalDevice physical = new VkPhysicalDevice(devices.get(0), instance);
            vkEnumerateDeviceExtensionProperties(physical, (ByteBuffer) null, count, null);
            VkExtensionProperties.Buffer extensions = VkExtensionProperties.malloc(count.get(0), stack);
            vkEnumerateDeviceExtensionProperties(physical, (ByteBuffer) null, count, extensions);
            boolean pushDescriptors = false;
            for (VkExtensionProperties extension : extensions) {
                pushDescriptors |= extension.extensionNameString().equals(KHRPushDescriptor.VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME);
            }
            if (!pushDescriptors) {
                return false;
            }
            vkGetPhysicalDeviceQueueFamilyProperties(physical, count, null);
            VkQueueFamilyProperties.Buffer families = VkQueueFamilyProperties.malloc(count.get(0), stack);
            vkGetPhysicalDeviceQueueFamilyProperties(physical, count, families);
            int family = -1;
            for (int i = 0; i < families.capacity(); i++) {
                if ((families.get(i).queueFlags() & VK_QUEUE_COMPUTE_BIT) != 0) {
                    family = i;
                    break;
                }
            }
            if (family < 0) {
                return false;
            }
            VkDeviceQueueCreateInfo.Buffer queues = VkDeviceQueueCreateInfo.calloc(1, stack);
            queues.get(0).sType$Default().queueFamilyIndex(family).pQueuePriorities(stack.floats(1f));
            VkDeviceCreateInfo deviceInfo = VkDeviceCreateInfo.calloc(stack).sType$Default().pQueueCreateInfos(queues)
                .ppEnabledExtensionNames(stack.pointers(stack.UTF8(KHRPushDescriptor.VK_KHR_PUSH_DESCRIPTOR_EXTENSION_NAME)));
            if (vkCreateDevice(physical, deviceInfo, null, out) != VK_SUCCESS) {
                return false;
            }
            device = new VkDevice(out.get(0), physical, deviceInfo);
            vkGetDeviceQueue(device, family, 0, out);
            queue = new VkQueue(out.get(0), device);
            capabilities = DeviceCaps.read(physical);

            VmaAllocatorCreateInfo allocator = VmaAllocatorCreateInfo.calloc(stack).physicalDevice(physical)
                .device(device).instance(instance).vulkanApiVersion(VK_API_VERSION_1_2)
                .pVulkanFunctions(VmaVulkanFunctions.calloc(stack).set(instance, device));
            if (Vma.vmaCreateAllocator(allocator, out) != VK_SUCCESS) {
                return false;
            }
            vma = out.get(0);
            LongBuffer handle = stack.mallocLong(1);
            vkCreateCommandPool(device, VkCommandPoolCreateInfo.calloc(stack).sType$Default().queueFamilyIndex(family)
                .flags(VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT), null, handle);
            pool = handle.get(0);
            return true;
        }
    }

    /** The device as the passes take it, with these optional capabilities (the device's own: capabilities). */
    PassDevice passDevice(Set<String> caps) {
        return new PassDevice(device, vma, destroyLater::add, caps);
    }

    interface Recording {
        void record(VkCommandBuffer commands) throws PackException;
    }

    /** Records into a fresh command buffer, runs it and waits for it to finish. */
    void run(Recording recording) throws PackException {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer out = stack.mallocPointer(1);
            vkAllocateCommandBuffers(device, VkCommandBufferAllocateInfo.calloc(stack).sType$Default().commandPool(pool)
                .level(VK_COMMAND_BUFFER_LEVEL_PRIMARY).commandBufferCount(1), out);
            VkCommandBuffer commands = new VkCommandBuffer(out.get(0), device);
            vkBeginCommandBuffer(commands, VkCommandBufferBeginInfo.calloc(stack).sType$Default()
                .flags(VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT));
            try {
                recording.record(commands);
            } finally {
                vkEndCommandBuffer(commands);
            }
            vkQueueSubmit(queue, VkSubmitInfo.calloc(stack).sType$Default().pCommandBuffers(out), VK_NULL_HANDLE);
            vkQueueWaitIdle(queue);
            vkFreeCommandBuffers(device, pool, out);
        }
    }

    /** An rgba16f image of this size holding these texels, four floats each, row by row. */
    PassImage image(String name, int width, int height, float[] rgba) throws PackException {
        PassBuffer staging = new PassBuffer(passDevice(Set.of()), name + " upload", (long) width * height * 8, true, false);
        ByteBuffer data = staging.mapped();
        for (int i = 0; i < width * height * 4; i++) {
            data.putShort(i * 2, Float.floatToFloat16(rgba[i]));
        }
        staging.flush();
        PassImage[] image = new PassImage[1];
        run(commands -> {
            image[0] = new PassImage(passDevice(Set.of()), commands, name, VK_FORMAT_R16G16B16A16_SFLOAT, width, height);
            SpirvPasses.barrier(commands);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                vkCmdCopyBufferToImage(commands, staging.buffer(), image[0].image(), VK_IMAGE_LAYOUT_GENERAL,
                    region(stack, width, height));
            }
            SpirvPasses.barrier(commands);
        });
        staging.close();
        return image[0];
    }

    /** The texels of an rgba16f image, four floats each, row by row. */
    float[] read(PassImage image) throws PackException {
        int width = image.width();
        int height = image.height();
        PassBuffer staging = new PassBuffer(passDevice(Set.of()), "download", (long) width * height * 8, true, false);
        run(commands -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                vkCmdCopyImageToBuffer(commands, image.image(), VK_IMAGE_LAYOUT_GENERAL, staging.buffer(),
                    region(stack, width, height));
            }
        });
        staging.flush();
        ByteBuffer data = staging.mapped();
        float[] rgba = new float[width * height * 4];
        for (int i = 0; i < rgba.length; i++) {
            rgba[i] = Float.float16ToFloat(data.getShort(i * 2));
        }
        staging.close();
        return rgba;
    }

    /** The 32-bit words of a storage buffer a pass owns. */
    int[] read(PassBuffer buffer) throws PackException {
        PassBuffer staging = new PassBuffer(passDevice(Set.of()), "download", buffer.size(), true, false);
        run(commands -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                vkCmdCopyBuffer(commands, buffer.buffer(), staging.buffer(),
                    org.lwjgl.vulkan.VkBufferCopy.calloc(1, stack).size(buffer.size()));
            }
        });
        staging.flush();
        int[] words = new int[(int) (buffer.size() / 4)];
        staging.mapped().asIntBuffer().get(words);
        staging.close();
        return words;
    }

    /** Writes bytes (texels row by row, then slice by slice, in the image's format) into the whole image. */
    void upload(PassImage image, ByteBuffer bytes) throws PackException {
        PassBuffer staging = new PassBuffer(passDevice(Set.of()), "upload", bytes.remaining(), true, false);
        staging.mapped().put(bytes.duplicate());
        staging.flush();
        run(commands -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkBufferImageCopy.Buffer region = region(stack, image.width(), image.height());
                region.get(0).imageExtent().depth(image.depth());
                vkCmdCopyBufferToImage(commands, staging.buffer(), image.image(), VK_IMAGE_LAYOUT_GENERAL, region);
            }
            SpirvPasses.barrier(commands);
        });
        staging.close();
    }

    /** The whole image's bytes, texelBytes a texel, row by row then slice by slice. */
    ByteBuffer download(PassImage image, int texelBytes) throws PackException {
        long size = (long) image.width() * image.height() * image.depth() * texelBytes;
        PassBuffer staging = new PassBuffer(passDevice(Set.of()), "download", size, true, false);
        run(commands -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkBufferImageCopy.Buffer region = region(stack, image.width(), image.height());
                region.get(0).imageExtent().depth(image.depth());
                vkCmdCopyImageToBuffer(commands, image.image(), VK_IMAGE_LAYOUT_GENERAL, staging.buffer(), region);
            }
        });
        staging.flush();
        ByteBuffer copy = ByteBuffer.allocate((int) size).order(java.nio.ByteOrder.nativeOrder());
        copy.put(staging.mapped().duplicate().limit((int) size));
        copy.flip();
        staging.close();
        return copy;
    }

    private final java.util.Map<Long, Long> samplers = new java.util.HashMap<>();

    /** A sampler with this filter and address mode for every axis, made once. */
    long sampler(int filter, int address) {
        return samplers.computeIfAbsent((long) filter << 32 | address, k -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                LongBuffer out = stack.mallocLong(1);
                vkCreateSampler(device, org.lwjgl.vulkan.VkSamplerCreateInfo.calloc(stack).sType$Default()
                    .magFilter(filter).minFilter(filter).mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
                    .addressModeU(address).addressModeV(address).addressModeW(address).maxLod(0f), null, out);
                long made = out.get(0);
                destroyLater.add(() -> vkDestroySampler(device, made, null));
                return made;
            }
        });
    }

    /** A linear sampler that repeats, as the game samples a pack's noise texture. */
    long repeatSampler() {
        return sampler(VK_FILTER_LINEAR, VK_SAMPLER_ADDRESS_MODE_REPEAT);
    }

    /** The device, for tests that make their own pipelines (the pack's GLSL references). */
    VkDevice vk() {
        return device;
    }

    private static VkBufferImageCopy.Buffer region(MemoryStack stack, int width, int height) {
        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
        region.get(0).imageExtent().set(width, height, 1);
        return region;
    }

    @Override
    public void close() {
        if (device != null) {
            vkDeviceWaitIdle(device);
            destroyLater.forEach(Runnable::run);
            destroyLater.clear();
            SpirvPasses.forget(passDevice(Set.of()));
            if (pool != 0) {
                vkDestroyCommandPool(device, pool, null);
            }
            if (vma != 0) {
                Vma.vmaDestroyAllocator(vma);
            }
            vkDestroyDevice(device, null);
        }
        if (instance != null) {
            if (messenger != 0) {
                vkDestroyDebugUtilsMessengerEXT(instance, messenger, null);
            }
            vkDestroyInstance(instance, null);
        }
        if (callback != null) {
            callback.free();
        }
    }
}
