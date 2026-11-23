package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.core.PackException;
import dev.afterglow.core.PassManifest;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.Map;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkPushConstantRange;
import org.lwjgl.vulkan.VkSpecializationInfo;
import org.lwjgl.vulkan.VkSpecializationMapEntry;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

/**
 * One entry point of a native pass as a compute pipeline: everything it binds is pushed into set 0 by the names in
 * its manifest, its constants were fixed when it was made.
 */
public final class PassPipeline implements AutoCloseable {
    private final PassDevice device;
    private final String label;
    private final String variant;
    private final PassManifest manifest;
    private final long pipeline;
    private final long setLayout;
    private final long pipelineLayout;

    /** constants is one value for each of the manifest's constants, in its order (PassVariants.constantValues). */
    PassPipeline(PassDevice device, String label, String variant, PassManifest manifest, long module,
                 long pipelineCache, int[] constants) throws PackException {
        this.device = device;
        this.label = label;
        this.variant = variant;
        this.manifest = manifest;
        long madeSetLayout = 0;
        long madePipelineLayout = 0;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(manifest.bindings().size(), stack);
            for (int i = 0; i < manifest.bindings().size(); i++) {
                PassManifest.Binding b = manifest.bindings().get(i);
                bindings.get(i).binding(b.binding()).descriptorType(type(b.kind())).descriptorCount(1)
                    .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            }
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device.vk(), VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                .flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(bindings),
                null, out), "descriptor set layout");
            madeSetLayout = out.get(0);
            VkPipelineLayoutCreateInfo layoutInfo = VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                .pSetLayouts(stack.longs(madeSetLayout));
            if (manifest.pushConstantSize() > 0) {
                layoutInfo.pPushConstantRanges(VkPushConstantRange.calloc(1, stack).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT)
                    .offset(0).size(manifest.pushConstantSize()));
            }
            check(vkCreatePipelineLayout(device.vk(), layoutInfo, null, out), "pipeline layout");
            madePipelineLayout = out.get(0);

            VkPipelineShaderStageCreateInfo stage = VkPipelineShaderStageCreateInfo.calloc(stack).sType$Default()
                .stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8(manifest.entry()));
            if (constants.length > 0) {
                VkSpecializationMapEntry.Buffer entries = VkSpecializationMapEntry.calloc(constants.length, stack);
                ByteBuffer data = stack.malloc(constants.length * 4);
                for (int i = 0; i < constants.length; i++) {
                    entries.get(i).constantID(manifest.constants().get(i).id()).offset(i * 4).size(4);
                    data.putInt(i * 4, constants[i]);
                }
                stage.pSpecializationInfo(VkSpecializationInfo.calloc(stack).pMapEntries(entries).pData(data));
            }
            VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(madePipelineLayout).stage(stage);
            check(vkCreateComputePipelines(device.vk(), pipelineCache, info, null, out), "pipeline");
            pipeline = out.get(0);
            setLayout = madeSetLayout;
            pipelineLayout = madePipelineLayout;
            madeSetLayout = 0;
            madePipelineLayout = 0;
        } finally {
            // Only set when making it failed part way.
            if (madePipelineLayout != 0) {
                vkDestroyPipelineLayout(device.vk(), madePipelineLayout, null);
            }
            if (madeSetLayout != 0) {
                vkDestroyDescriptorSetLayout(device.vk(), madeSetLayout, null);
            }
        }
    }

    private static int type(PassManifest.Kind kind) {
        return switch (kind) {
            case UNIFORM_BUFFER -> VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
            case SAMPLED_TEXTURE -> VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
            case STORAGE_IMAGE -> VK_DESCRIPTOR_TYPE_STORAGE_IMAGE;
            case STORAGE_BUFFER -> VK_DESCRIPTOR_TYPE_STORAGE_BUFFER;
        };
    }

    /** The build of the entry point the device runs: "" for the base one. */
    public String variant() {
        return variant;
    }

    public PassManifest manifest() {
        return manifest;
    }

    /**
     * Binds the pipeline and pushes everything it binds. The frame block comes from frameBuffer where the entry point
     * has it; every other binding from byName, which must have each of the manifest's names in the right kind.
     */
    public void bind(VkCommandBuffer commands, long frameBuffer, Map<String, Descriptor> byName) throws PackException {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(manifest.bindings().size(), stack);
            for (int i = 0; i < manifest.bindings().size(); i++) {
                PassManifest.Binding b = manifest.bindings().get(i);
                VkWriteDescriptorSet write = writes.get(i).sType$Default().dstBinding(b.binding()).descriptorCount(1)
                    .descriptorType(type(b.kind()));
                Descriptor given = b.binding() == 0 ? new Descriptor.Buffer(frameBuffer, VK_WHOLE_SIZE)
                    : byName.get(b.name());
                switch (b.kind()) {
                    case UNIFORM_BUFFER, STORAGE_BUFFER -> {
                        if (!(given instanceof Descriptor.Buffer buffer) || buffer.buffer() == 0) {
                            throw wrong(b, "a buffer");
                        }
                        write.pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(buffer.buffer()).offset(0)
                            .range(buffer.size()));
                    }
                    case SAMPLED_TEXTURE -> {
                        if (!(given instanceof Descriptor.Sampled sampled) || sampled.imageView() == 0) {
                            throw wrong(b, "a texture with its sampler");
                        }
                        write.pImageInfo(VkDescriptorImageInfo.calloc(1, stack).sampler(sampled.sampler())
                            .imageView(sampled.imageView()).imageLayout(VK_IMAGE_LAYOUT_GENERAL));
                    }
                    case STORAGE_IMAGE -> {
                        if (!(given instanceof Descriptor.Storage storage) || storage.imageView() == 0) {
                            throw wrong(b, "an image to write");
                        }
                        write.pImageInfo(VkDescriptorImageInfo.calloc(1, stack).imageView(storage.imageView())
                            .imageLayout(VK_IMAGE_LAYOUT_GENERAL));
                    }
                }
            }
            vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
            if (writes.capacity() > 0) {
                KHRPushDescriptor.vkCmdPushDescriptorSetKHR(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0,
                    writes);
            }
        }
    }

    private PackException wrong(PassManifest.Binding b, String needed) {
        return new PackException(label + " binds " + b.name() + " at binding " + b.binding() + " as " + needed
            + ", and was given none", null, 0);
    }

    /** Sets the push constants: data's remaining bytes, which must be as many as the manifest says. */
    public void push(VkCommandBuffer commands, ByteBuffer data) throws PackException {
        if (data.remaining() != manifest.pushConstantSize()) {
            throw new PackException(label + " takes " + manifest.pushConstantSize() + " bytes of push constants, not "
                + data.remaining(), null, 0);
        }
        vkCmdPushConstants(commands, pipelineLayout, VK_SHADER_STAGE_COMPUTE_BIT, 0, data);
    }

    /** Runs the entry point over width x height threads, in whole groups: the entry point skips what is outside. */
    public void dispatch(VkCommandBuffer commands, int width, int height) {
        int[] group = manifest.workgroupSize();
        vkCmdDispatch(commands, Math.max(1, (width + group[0] - 1) / group[0]),
            Math.max(1, (height + group[1] - 1) / group[1]), 1);
    }

    @Override
    public void close() {
        device.destroyLater().accept(() -> {
            vkDestroyPipeline(device.vk(), pipeline, null);
            vkDestroyPipelineLayout(device.vk(), pipelineLayout, null);
            vkDestroyDescriptorSetLayout(device.vk(), setLayout, null);
        });
    }

    private void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException(label + "'s " + what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }
}
