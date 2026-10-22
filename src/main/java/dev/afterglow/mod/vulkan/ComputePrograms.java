package dev.afterglow.mod.vulkan;

import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.VK10.*;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import dev.afterglow.core.ComputeDispatch;
import dev.afterglow.core.PackCompiler.ComputeProgram;
import dev.afterglow.core.PackException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

/**
 * A pack's compute programs on the game's Vulkan device: built here, since the game's API has no compute, and
 * recorded into the game's command buffer between its passes. Set 0 is pushed: the uniform block at binding 0 and
 * the game's textures the program samples after it. Set 1 is the pack's images.
 */
public final class ComputePrograms implements AutoCloseable {
    /** The texture and sampler a compute program reads under one of its sampler names. */
    public record Texture(GpuTextureView view, GpuSampler sampler) {}

    /** Gives the texture behind a sampler name at the moment the programs run. */
    public interface Textures {
        Texture texture(String sampler);
    }

    private record Program(String name, long pipeline, long setLayout, long pipelineLayout, ComputeDispatch dispatch,
                           List<String> samplers) {}

    private final VulkanDevice device;
    private final PackImages images;
    private final List<Program> programs = new ArrayList<>();

    private ComputePrograms(VulkanDevice device, PackImages images) {
        this.device = device;
        this.images = images;
    }

    public static ComputePrograms create(List<ComputeProgram> sources, PackImages images) throws PackException {
        VulkanDevice device = VulkanExtras.device();
        if (device == null || images == null) {
            throw new PackException("compute programs need the Vulkan renderer and the pack's images", null, 0);
        }
        ComputePrograms result = new ComputePrograms(device, images);
        try {
            for (ComputeProgram source : sources) {
                result.programs.add(result.build(source));
            }
        } catch (PackException | RuntimeException e) {
            result.close();
            throw e;
        }
        return result;
    }

    private Program build(ComputeProgram source) throws PackException {
        long setLayout = 0;
        long pipelineLayout = 0;
        long module = 0;
        ByteBuffer spirv = spirv(source);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(1 + source.samplers().size(), stack);
            bindings.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1)
                .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            for (int i = 0; i < source.samplers().size(); i++) {
                bindings.get(i + 1).binding(i + 1).descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(1)
                    .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            }
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device.vkDevice(), VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                .flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(bindings), null, out),
                source.name() + "'s descriptor set layout");
            setLayout = out.get(0);
            check(vkCreatePipelineLayout(device.vkDevice(), VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                .pSetLayouts(stack.longs(setLayout, images.setLayout())), null, out), source.name() + "'s pipeline layout");
            pipelineLayout = out.get(0);
            check(vkCreateShaderModule(device.vkDevice(), VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(spirv),
                null, out), source.name() + "'s shader module");
            module = out.get(0);
            VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(pipelineLayout).stage(VkPipelineShaderStageCreateInfo.calloc(stack)
                .sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main")));
            check(vkCreateComputePipelines(device.vkDevice(), VK_NULL_HANDLE, info, null, out), source.name() + "'s pipeline");
            Program program = new Program(source.name(), out.get(0), setLayout, pipelineLayout, source.dispatch(), source.samplers());
            setLayout = 0;
            pipelineLayout = 0;
            return program;
        } finally {
            MemoryUtil.memFree(spirv);
            if (module != 0) {
                vkDestroyShaderModule(device.vkDevice(), module, null);
            }
            // Only set when building failed part way.
            if (pipelineLayout != 0) {
                vkDestroyPipelineLayout(device.vkDevice(), pipelineLayout, null);
            }
            if (setLayout != 0) {
                vkDestroyDescriptorSetLayout(device.vkDevice(), setLayout, null);
            }
        }
    }

    /** SPIR-V for the rewritten source, compiled as the game compiles its own shaders (Vulkan 1.2). */
    private static ByteBuffer spirv(ComputeProgram source) throws PackException {
        long compiler = shaderc_compiler_initialize();
        long options = shaderc_compile_options_initialize();
        ByteBuffer text = MemoryUtil.memUTF8(source.source(), false);
        ByteBuffer file = MemoryUtil.memUTF8(source.name());
        ByteBuffer entry = MemoryUtil.memUTF8("main");
        long result = 0;
        try {
            shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_2);
            shaderc_compile_options_set_auto_bind_uniforms(options, true);
            result = shaderc_compile_into_spv(compiler, text, shaderc_glsl_compute_shader, file, entry, options);
            if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success) {
                throw new PackException(source.name() + ": " + shaderc_result_get_error_message(result), null, 0);
            }
            ByteBuffer bytes = shaderc_result_get_bytes(result);
            ByteBuffer copy = MemoryUtil.memAlloc(bytes.remaining());
            MemoryUtil.memCopy(bytes, copy);
            return copy;
        } finally {
            if (result != 0) {
                shaderc_result_release(result);
            }
            shaderc_compile_options_release(options);
            shaderc_compiler_release(compiler);
            MemoryUtil.memFree(text);
            MemoryUtil.memFree(file);
            MemoryUtil.memFree(entry);
        }
    }

    /** Runs every program once, in order, each followed by the game's barrier. Outside any render pass. */
    public void dispatch(GpuBuffer uniforms, Textures textures, int screenWidth, int screenHeight) {
        dispatch(uniforms, textures, screenWidth, screenHeight, null);
    }

    /**
     * The same, with each program timed under its own name when timer is not null. The barrier after each program
     * makes what it wrote visible to the next program and to the passes that follow.
     */
    public void dispatch(GpuBuffer uniforms, Textures textures, int screenWidth, int screenHeight, GpuTimer timer) {
        if (programs.isEmpty() || images.set() == 0) {
            return;
        }
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        long uniformBuffer = ((VulkanGpuBuffer) uniforms).vkBuffer();
        for (Program program : programs) {
            if (timer != null) {
                timer.begin(program.name());
            }
            try (MemoryStack stack = MemoryStack.stackPush()) {
                VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(1 + program.samplers().size(), stack);
                writes.get(0).sType$Default().dstBinding(0).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                    .pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(uniformBuffer).offset(0).range(VK_WHOLE_SIZE));
                for (int i = 0; i < program.samplers().size(); i++) {
                    Texture texture = textures.texture(program.samplers().get(i));
                    writes.get(i + 1).sType$Default().dstBinding(i + 1).descriptorCount(1)
                        .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .pImageInfo(VkDescriptorImageInfo.calloc(1, stack)
                            .sampler(((VulkanGpuSampler) texture.sampler()).vkSampler())
                            .imageView(((VulkanGpuTextureView) texture.view()).vkImageView())
                            .imageLayout(VK_IMAGE_LAYOUT_GENERAL));
                }
                vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, program.pipeline());
                KHRPushDescriptor.vkCmdPushDescriptorSetKHR(commands, VK_PIPELINE_BIND_POINT_COMPUTE, program.pipelineLayout(), 0, writes);
                vkCmdBindDescriptorSets(commands, VK_PIPELINE_BIND_POINT_COMPUTE, program.pipelineLayout(), 1,
                    stack.longs(images.set()), null);
                int[] groups = program.dispatch().groups(screenWidth, screenHeight);
                vkCmdDispatch(commands, groups[0], groups[1], groups[2]);
            }
            VulkanExtras.barrier(commands);
            if (timer != null) {
                timer.end(program.name());
            }
        }
    }

    @Override
    public void close() {
        VkDevice vk = device.vkDevice();
        List<Program> old = new ArrayList<>(programs);
        programs.clear();
        VulkanExtras.destroyLater(() -> {
            for (Program program : old) {
                vkDestroyPipeline(vk, program.pipeline(), null);
                vkDestroyPipelineLayout(vk, program.pipelineLayout(), null);
                vkDestroyDescriptorSetLayout(vk, program.setLayout(), null);
            }
        });
    }

    private static void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException(what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }
}
