package dev.afterglow.mod.vulkan;

import static org.lwjgl.vulkan.VK10.*;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.afterglow.core.ImageDirectives;
import dev.afterglow.core.ImageFormat;
import dev.afterglow.core.PackException;
import dev.afterglow.mod.AfterglowMod;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import java.util.Map;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkBufferImageCopy;
import org.lwjgl.util.vma.VmaAllocationInfo;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.VkBufferCreateInfo;
import org.lwjgl.vulkan.VkClearColorValue;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkFormatProperties;
import org.lwjgl.vulkan.VkImageCreateInfo;
import org.lwjgl.vulkan.VkImageMemoryBarrier;
import org.lwjgl.vulkan.VkImageSubresourceRange;
import org.lwjgl.vulkan.VkImageViewCreateInfo;
import org.lwjgl.vulkan.VkPhysicalDevice;
import org.lwjgl.vulkan.VkPhysicalDeviceMemoryProperties;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

/**
 * A pack's own images (image.NAME in shaders.properties) and storage buffers (bufferObject.N) on the game's Vulkan
 * device, and the descriptor set 1 that holds them: for image i, a storage image at binding 2i and its sampler at
 * 2i + 1; for bufferObject.N, a storage buffer at 2 * images + N. Buffers are made once, zeroed, and kept until the
 * pack is released, whatever the screen size does. The layout is made once
 * per pack load, before any pipeline is built against it; the images and the set are made again when the screen
 * size changes, since relative images follow it. They stay in the general layout for their whole life.
 */
public final class PackImages implements AutoCloseable {
    /** The pack images of the pack running now, or null: the pipeline mixins read it. */
    private static volatile PackImages active;
    /** The pipelines whose shaders declare set 1, by name, as the game's pipeline builder found them. */
    private static final Set<String> USERS = ConcurrentHashMap.newKeySet();

    private final ImageDirectives directives;
    private final VulkanDevice device;
    private final long setLayout;
    private final long nearest;
    private final long linear;
    /** For the pack's raw 3D textures: noise, which packs read past its edges expecting it to wrap. */
    private final long linearRepeat;
    /** {image, allocation, view} per directive, in the directives' order. */
    private final List<long[]> images = new ArrayList<>();
    /** {buffer, allocation} per buffer directive, in the directives' order; empty until the first allocate. */
    private final List<long[]> buffers = new ArrayList<>();
    private long pool;
    private long set;
    private int width;
    private int height;

    public PackImages(ImageDirectives directives) throws PackException {
        this.directives = directives;
        this.device = VulkanExtras.device();
        if (device == null) {
            throw new PackException("the pack's images need the Vulkan renderer", null, 0);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int count = 0;
            for (ImageDirectives.Image image : directives.images()) {
                count += image.sampler() == null ? 1 : 2;
            }
            count += directives.buffers().size();
            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(count, stack);
            int stages = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT | VK_SHADER_STAGE_COMPUTE_BIT;
            for (ImageDirectives.Image image : directives.images()) {
                bindings.get().binding(2 * image.index()).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE)
                    .descriptorCount(1).stageFlags(stages);
                if (image.sampler() != null) {
                    bindings.get().binding(2 * image.index() + 1).descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .descriptorCount(1).stageFlags(stages);
                }
            }
            for (ImageDirectives.Buffer buffer : directives.buffers()) {
                bindings.get().binding(bufferBinding(buffer)).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                    .descriptorCount(1).stageFlags(stages);
            }
            bindings.flip();
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device.vkDevice(),
                VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(bindings), null, out),
                "its descriptor set layout");
            setLayout = out.get(0);
            nearest = sampler(stack, VK_FILTER_NEAREST, VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            linear = sampler(stack, VK_FILTER_LINEAR, VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
            linearRepeat = sampler(stack, VK_FILTER_LINEAR, VK_SAMPLER_ADDRESS_MODE_REPEAT);
        }
    }

    private long sampler(MemoryStack stack, int filter, int address) throws PackException {
        LongBuffer out = stack.mallocLong(1);
        check(vkCreateSampler(device.vkDevice(), VkSamplerCreateInfo.calloc(stack).sType$Default()
            .magFilter(filter).minFilter(filter).mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
            .addressModeU(address).addressModeV(address).addressModeW(address).maxLod(0f), null, out), "a sampler");
        return out.get(0);
    }

    private int bufferBinding(ImageDirectives.Buffer buffer) {
        return 2 * directives.images().size() + buffer.index();
    }

    /** Makes this pack's images current for the pipeline mixins. */
    public void activate() {
        active = this;
    }

    public long setLayout() {
        return setLayout;
    }

    public long set() {
        return set;
    }

    /**
     * Makes the images for a screen of this size, cleared, and the set that holds them. Images of an earlier size
     * are destroyed once the frames using them are done. Does nothing when no image follows the screen and they
     * exist already. Outside any render pass. Returns whether the images were made: false means they are the ones
     * there were, with what they held.
     */
    public boolean allocate(int screenWidth, int screenHeight) throws PackException {
        if (set != 0 && screenWidth == width && screenHeight == height) {
            return false;
        }
        boolean anyRelative = directives.images().stream().anyMatch(ImageDirectives.Image::relative)
            || directives.buffers().stream().anyMatch(ImageDirectives.Buffer::relative);
        if (set != 0 && !anyRelative) {
            width = screenWidth;
            height = screenHeight;
            return false;
        }
        checkFits(screenWidth, screenHeight);
        releaseImages();
        width = screenWidth;
        height = screenHeight;
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        long bytes = 0;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (ImageDirectives.Image image : directives.images()) {
                images.add(makeImage(stack, image, image.size(screenWidth, screenHeight), commands));
                bytes += image.bytes(screenWidth, screenHeight);
            }
            if (!directives.uploads().isEmpty()) {
                // The raw 3D textures are filled after their clears, each time the images are made.
                VulkanExtras.barrier(commands);
                for (Map.Entry<Integer, byte[]> upload : directives.uploads().entrySet()) {
                    upload(stack, directives.images().get(upload.getKey()), images.get(upload.getKey())[0], upload.getValue(),
                        commands);
                }
            }
            // Fixed-size buffers keep what they hold across a resize; relative ones are made anew for the new size.
            for (int b = 0; b < directives.buffers().size(); b++) {
                ImageDirectives.Buffer buffer = directives.buffers().get(b);
                if (b >= buffers.size()) {
                    buffers.add(makeBuffer(stack, buffer, screenWidth, screenHeight, commands));
                } else if (buffer.relative()) {
                    releaseBuffer(buffers.get(b));
                    buffers.set(b, makeBuffer(stack, buffer, screenWidth, screenHeight, commands));
                }
                bytes += buffer.bytes(screenWidth, screenHeight);
            }
            makeSet(stack);
        }
        VulkanExtras.barrier(commands);
        AfterglowMod.LOGGER.info("Made the pack's {} images and {} buffers for {}x{} ({} MiB)", images.size(), buffers.size(),
            screenWidth, screenHeight, bytes >> 20);
        return true;
    }

    private void checkFits(int screenWidth, int screenHeight) throws PackException {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDevice physical = device.vkDevice().getPhysicalDevice();
            VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(physical, properties);
            VkPhysicalDeviceMemoryProperties memory = VkPhysicalDeviceMemoryProperties.calloc(stack);
            vkGetPhysicalDeviceMemoryProperties(physical, memory);
            long largest = 0;
            for (int i = 0; i < memory.memoryHeapCount(); i++) {
                if ((memory.memoryHeaps(i).flags() & VK_MEMORY_HEAP_DEVICE_LOCAL_BIT) != 0) {
                    largest = Math.max(largest, memory.memoryHeaps(i).size());
                }
            }
            Optional<String> reason = directives.tooLarge(screenWidth, screenHeight,
                properties.limits().maxImageDimension2D(), properties.limits().maxImageDimension3D(),
                properties.limits().maxStorageBufferRange() & 0xFFFFFFFFL, largest / 4 * 3);
            if (reason.isPresent()) {
                throw new PackException(reason.get(), null, 0);
            }
            for (ImageDirectives.Image image : directives.images()) {
                VkFormatProperties format = VkFormatProperties.calloc(stack);
                vkGetPhysicalDeviceFormatProperties(physical, vkFormat(image.format()), format);
                int needed = VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT;
                if ((format.optimalTilingFeatures() & needed) != needed) {
                    throw new PackException("image " + image.name() + " is " + image.format().glsl()
                        + ", which this graphics card cannot store from shaders", null, 0);
                }
            }
        }
    }

    private long[] makeImage(MemoryStack stack, ImageDirectives.Image image, int[] size, VkCommandBuffer commands)
            throws PackException {
        boolean three = image.dimensions() == 3;
        VkImageCreateInfo info = VkImageCreateInfo.calloc(stack).sType$Default()
            .imageType(three ? VK_IMAGE_TYPE_3D : VK_IMAGE_TYPE_2D).format(vkFormat(image.format()))
            .mipLevels(1).arrayLayers(1).samples(VK_SAMPLE_COUNT_1_BIT).tiling(VK_IMAGE_TILING_OPTIMAL)
            .usage(VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT)
            .sharingMode(VK_SHARING_MODE_EXCLUSIVE).initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
        info.extent().set(size[0], size[1], size[2]);
        LongBuffer handle = stack.mallocLong(1);
        PointerBuffer allocation = stack.mallocPointer(1);
        int result = Vma.vmaCreateImage(device.vma(), info,
            VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE), handle, allocation, null);
        if (result != VK_SUCCESS) {
            throw new PackException("image " + image.name() + " (" + size[0] + "x" + size[1]
                + (three ? "x" + size[2] : "") + " " + image.format().glsl() + ") could not be made: Vulkan error " + result,
                null, 0);
        }
        long vkImage = handle.get(0);
        long vmaAllocation = allocation.get(0);
        VkImageSubresourceRange range = VkImageSubresourceRange.calloc(stack)
            .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
        VkImageViewCreateInfo viewInfo = VkImageViewCreateInfo.calloc(stack).sType$Default().image(vkImage)
            .viewType(three ? VK_IMAGE_VIEW_TYPE_3D : VK_IMAGE_VIEW_TYPE_2D).format(vkFormat(image.format()))
            .subresourceRange(range);
        LongBuffer view = stack.mallocLong(1);
        int viewResult = vkCreateImageView(device.vkDevice(), viewInfo, null, view);
        if (viewResult != VK_SUCCESS) {
            Vma.vmaDestroyImage(device.vma(), vkImage, vmaAllocation);
            check(viewResult, "a view of image " + image.name());
        }
        VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack).sType$Default()
            .oldLayout(VK_IMAGE_LAYOUT_UNDEFINED).newLayout(VK_IMAGE_LAYOUT_GENERAL)
            .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
            .image(vkImage).subresourceRange(range).dstAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
        vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, null, null, barrier);
        vkCmdClearColorImage(commands, vkImage, VK_IMAGE_LAYOUT_GENERAL, VkClearColorValue.calloc(stack), range);
        return new long[] {vkImage, vmaAllocation, view.get(0)};
    }

    /** A storage buffer, zeroed: packs count on a buffer starting at zero, as on Iris. */
    private long[] makeBuffer(MemoryStack stack, ImageDirectives.Buffer buffer, int screenWidth, int screenHeight,
                              VkCommandBuffer commands) throws PackException {
        LongBuffer handle = stack.mallocLong(1);
        PointerBuffer allocation = stack.mallocPointer(1);
        long size = buffer.bytes(screenWidth, screenHeight);
        int result = Vma.vmaCreateBuffer(device.vma(), VkBufferCreateInfo.calloc(stack).sType$Default().size(size)
                .usage(VK_BUFFER_USAGE_STORAGE_BUFFER_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT).sharingMode(VK_SHARING_MODE_EXCLUSIVE),
            VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE), handle, allocation, null);
        if (result != VK_SUCCESS) {
            throw new PackException(ImageDirectives.BUFFER_PREFIX + buffer.index() + " (" + (size >> 20)
                + " MiB) could not be made: Vulkan error " + result, null, 0);
        }
        vkCmdFillBuffer(commands, handle.get(0), 0, VK_WHOLE_SIZE, 0);
        return new long[] {handle.get(0), allocation.get(0)};
    }

    /**
     * Copies data into a 3D image in the general layout, through a host-visible staging buffer destroyed once the
     * frame is done.
     */
    private void upload(MemoryStack stack, ImageDirectives.Image image, long vkImage, byte[] data, VkCommandBuffer commands)
            throws PackException {
        LongBuffer handle = stack.mallocLong(1);
        PointerBuffer allocation = stack.mallocPointer(1);
        VmaAllocationInfo info = VmaAllocationInfo.calloc(stack);
        int result = Vma.vmaCreateBuffer(device.vma(), VkBufferCreateInfo.calloc(stack).sType$Default().size(data.length)
                .usage(VK_BUFFER_USAGE_TRANSFER_SRC_BIT).sharingMode(VK_SHARING_MODE_EXCLUSIVE),
            VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO)
                .flags(Vma.VMA_ALLOCATION_CREATE_HOST_ACCESS_SEQUENTIAL_WRITE_BIT | Vma.VMA_ALLOCATION_CREATE_MAPPED_BIT),
            handle, allocation, info);
        if (result != VK_SUCCESS) {
            throw new PackException("the texture of " + image.sampler() + " (" + (data.length >> 10)
                + " KiB) could not be uploaded: Vulkan error " + result, null, 0);
        }
        long staging = handle.get(0);
        long stagingAllocation = allocation.get(0);
        MemoryUtil.memByteBuffer(info.pMappedData(), data.length).put(data);
        Vma.vmaFlushAllocation(device.vma(), stagingAllocation, 0, VK_WHOLE_SIZE);
        VkBufferImageCopy.Buffer region = VkBufferImageCopy.calloc(1, stack);
        region.get(0).imageSubresource().aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).layerCount(1);
        region.get(0).imageExtent().set(image.width(), image.height(), image.depth());
        vkCmdCopyBufferToImage(commands, staging, vkImage, VK_IMAGE_LAYOUT_GENERAL, region);
        long vma = device.vma();
        VulkanExtras.destroyLater(() -> Vma.vmaDestroyBuffer(vma, staging, stagingAllocation));
    }

    /** Destroys a buffer once the frames that may still use it are done. */
    private void releaseBuffer(long[] buffer) {
        long vma = device.vma();
        VulkanExtras.destroyLater(() -> Vma.vmaDestroyBuffer(vma, buffer[0], buffer[1]));
    }

    private void makeSet(MemoryStack stack) throws PackException {
        int samplers = (int) directives.images().stream().filter(i -> i.sampler() != null).count();
        List<int[]> kinds = new ArrayList<>();
        if (!directives.images().isEmpty()) {
            kinds.add(new int[] {VK_DESCRIPTOR_TYPE_STORAGE_IMAGE, directives.images().size()});
        }
        if (samplers > 0) {
            kinds.add(new int[] {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, samplers});
        }
        if (!buffers.isEmpty()) {
            kinds.add(new int[] {VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, buffers.size()});
        }
        VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(kinds.size(), stack);
        for (int k = 0; k < kinds.size(); k++) {
            sizes.get(k).type(kinds.get(k)[0]).descriptorCount(kinds.get(k)[1]);
        }
        LongBuffer out = stack.mallocLong(1);
        check(vkCreateDescriptorPool(device.vkDevice(), VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
            .maxSets(1).pPoolSizes(sizes), null, out), "its descriptor pool");
        pool = out.get(0);
        check(vkAllocateDescriptorSets(device.vkDevice(), VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
            .descriptorPool(pool).pSetLayouts(stack.longs(setLayout)), out), "its descriptor set");
        set = out.get(0);
        VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(directives.images().size() + samplers + buffers.size(), stack);
        for (ImageDirectives.Image image : directives.images()) {
            long view = images.get(image.index())[2];
            writes.get().sType$Default().dstSet(set).dstBinding(2 * image.index()).descriptorCount(1)
                .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE)
                .pImageInfo(VkDescriptorImageInfo.calloc(1, stack).imageView(view).imageLayout(VK_IMAGE_LAYOUT_GENERAL));
            if (image.sampler() != null) {
                long sampler = directives.uploads().containsKey(image.index()) ? linearRepeat
                    : image.format().kind() == ImageFormat.Kind.FLOAT ? linear : nearest;
                writes.get().sType$Default().dstSet(set).dstBinding(2 * image.index() + 1).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .pImageInfo(VkDescriptorImageInfo.calloc(1, stack).sampler(sampler).imageView(view)
                        .imageLayout(VK_IMAGE_LAYOUT_GENERAL));
            }
        }
        for (int b = 0; b < buffers.size(); b++) {
            writes.get().sType$Default().dstSet(set).dstBinding(bufferBinding(directives.buffers().get(b))).descriptorCount(1)
                .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_BUFFER)
                .pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(buffers.get(b)[0]).offset(0).range(VK_WHOLE_SIZE));
        }
        vkUpdateDescriptorSets(device.vkDevice(), writes.flip(), null);
    }

    /** The Vulkan image the pack declared under this name, in the general layout; 0 when there is none yet. */
    public long vkImage(String name) {
        for (ImageDirectives.Image image : directives.images()) {
            if (image.name().equals(name) && image.index() < images.size()) {
                return images.get(image.index())[0];
            }
        }
        return 0;
    }

    /** A view of the whole image the pack declared under this name; 0 when there is none yet. */
    public long vkImageView(String name) {
        for (ImageDirectives.Image image : directives.images()) {
            if (image.name().equals(name) && image.index() < images.size()) {
                return images.get(image.index())[2];
            }
        }
        return 0;
    }

    /** Width and height now of the image the pack declared under this name; null when there is none yet. */
    public int[] size(String name) {
        for (ImageDirectives.Image image : directives.images()) {
            if (image.name().equals(name) && image.index() < images.size()) {
                int[] size = image.size(width, height);
                return new int[] {size[0], size[1]};
            }
        }
        return null;
    }

    /** Clears the images the pack asked to have cleared each frame. Outside any render pass. */
    public void clearForFrame() {
        if (set == 0 || directives.images().stream().noneMatch(ImageDirectives.Image::clear)) {
            return;
        }
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageSubresourceRange range = VkImageSubresourceRange.calloc(stack)
                .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
            VkClearColorValue zero = VkClearColorValue.calloc(stack);
            for (ImageDirectives.Image image : directives.images()) {
                if (image.clear()) {
                    vkCmdClearColorImage(commands, images.get(image.index())[0], VK_IMAGE_LAYOUT_GENERAL, zero, range);
                }
            }
        }
        VulkanExtras.barrier(commands);
    }

    private void releaseImages() {
        if (images.isEmpty() && pool == 0) {
            return;
        }
        long oldPool = pool;
        List<long[]> old = new ArrayList<>(images);
        images.clear();
        pool = 0;
        set = 0;
        long vma = device.vma();
        VkDevice vk = device.vkDevice();
        VulkanExtras.destroyLater(() -> {
            for (long[] image : old) {
                vkDestroyImageView(vk, image[2], null);
                Vma.vmaDestroyImage(vma, image[0], image[1]);
            }
            if (oldPool != 0) {
                vkDestroyDescriptorPool(vk, oldPool, null);
            }
        });
    }

    @Override
    public void close() {
        if (active == this) {
            active = null;
        }
        releaseImages();
        VkDevice vk = device.vkDevice();
        long layout = setLayout;
        long a = nearest;
        long b = linear;
        long c = linearRepeat;
        List<long[]> oldBuffers = new ArrayList<>(buffers);
        buffers.clear();
        long vma = device.vma();
        VulkanExtras.destroyLater(() -> {
            for (long[] buffer : oldBuffers) {
                Vma.vmaDestroyBuffer(vma, buffer[0], buffer[1]);
            }
            vkDestroyDescriptorSetLayout(vk, layout, null);
            vkDestroySampler(vk, a, null);
            vkDestroySampler(vk, b, null);
            vkDestroySampler(vk, c, null);
        });
    }

    private void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException("the pack's images: " + what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }

    /** Called by the game's pipeline builder for a pipeline whose shaders declare set 1. */
    public static void registerPipeline(String name) {
        USERS.add(name);
    }

    /** The set-1 layout to add to this pipeline's layout, or 0 when it has no set 1 or no pack images run. */
    public static long layoutFor(String pipelineName) {
        PackImages images = active;
        return images != null && USERS.contains(pipelineName) ? images.setLayout : 0L;
    }

    /** Binds the running pack's set at index 1, for a pipeline that declares it. */
    public static void bind(VkCommandBuffer commands, int bindPoint, long pipelineLayout) {
        PackImages images = active;
        if (images == null || images.set == 0) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            vkCmdBindDescriptorSets(commands, bindPoint, pipelineLayout, ImageDirectives.SET, stack.longs(images.set), null);
        }
    }

    static int vkFormat(ImageFormat format) {
        return switch (format) {
            case R8 -> VK_FORMAT_R8_UNORM;
            case R8_SNORM -> VK_FORMAT_R8_SNORM;
            case R8I -> VK_FORMAT_R8_SINT;
            case R8UI -> VK_FORMAT_R8_UINT;
            case RG8 -> VK_FORMAT_R8G8_UNORM;
            case RG8_SNORM -> VK_FORMAT_R8G8_SNORM;
            case RG8I -> VK_FORMAT_R8G8_SINT;
            case RG8UI -> VK_FORMAT_R8G8_UINT;
            case RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
            case RGBA8_SNORM -> VK_FORMAT_R8G8B8A8_SNORM;
            case RGBA8I -> VK_FORMAT_R8G8B8A8_SINT;
            case RGBA8UI -> VK_FORMAT_R8G8B8A8_UINT;
            case RGB10_A2 -> VK_FORMAT_A2B10G10R10_UNORM_PACK32;
            case RGB10_A2UI -> VK_FORMAT_A2B10G10R10_UINT_PACK32;
            case R16 -> VK_FORMAT_R16_UNORM;
            case R16_SNORM -> VK_FORMAT_R16_SNORM;
            case R16I -> VK_FORMAT_R16_SINT;
            case R16UI -> VK_FORMAT_R16_UINT;
            case R16F -> VK_FORMAT_R16_SFLOAT;
            case RG16 -> VK_FORMAT_R16G16_UNORM;
            case RG16_SNORM -> VK_FORMAT_R16G16_SNORM;
            case RG16I -> VK_FORMAT_R16G16_SINT;
            case RG16UI -> VK_FORMAT_R16G16_UINT;
            case RG16F -> VK_FORMAT_R16G16_SFLOAT;
            case RGBA16 -> VK_FORMAT_R16G16B16A16_UNORM;
            case RGBA16_SNORM -> VK_FORMAT_R16G16B16A16_SNORM;
            case RGBA16I -> VK_FORMAT_R16G16B16A16_SINT;
            case RGBA16UI -> VK_FORMAT_R16G16B16A16_UINT;
            case RGBA16F -> VK_FORMAT_R16G16B16A16_SFLOAT;
            case R32I -> VK_FORMAT_R32_SINT;
            case R32UI -> VK_FORMAT_R32_UINT;
            case R32F -> VK_FORMAT_R32_SFLOAT;
            case RG32I -> VK_FORMAT_R32G32_SINT;
            case RG32UI -> VK_FORMAT_R32G32_UINT;
            case RG32F -> VK_FORMAT_R32G32_SFLOAT;
            case RGBA32I -> VK_FORMAT_R32G32B32A32_SINT;
            case RGBA32UI -> VK_FORMAT_R32G32B32A32_UINT;
            case RGBA32F -> VK_FORMAT_R32G32B32A32_SFLOAT;
            case R11F_G11F_B10F -> VK_FORMAT_B10G11R11_UFLOAT_PACK32;
        };
    }
}
