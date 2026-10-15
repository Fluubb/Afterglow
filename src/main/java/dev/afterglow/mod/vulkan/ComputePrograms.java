package dev.afterglow.mod.vulkan;

import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.VK10.*;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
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
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

/**
 * A pack's compute programs on the game's Vulkan device: built here, since the game's API has no compute, and
 * recorded into the game's command buffer between its passes. Set 0 is the uniform block (pushed), set 1 the
 * pack's images.
 */
public final class ComputePrograms implements AutoCloseable {
    private record Program(String name, long pipeline, ComputeDispatch dispatch) {}

    private final VulkanDevice device;
    private final PackImages images;
    private final long uniformLayout;
    private final long pipelineLayout;
    private final List<Program> programs = new ArrayList<>();

    private ComputePrograms(VulkanDevice device, PackImages images, long uniformLayout, long pipelineLayout) {
        this.device = device;
        this.images = images;
        this.uniformLayout = uniformLayout;
        this.pipelineLayout = pipelineLayout;
    }

    public static ComputePrograms create(List<ComputeProgram> sources, PackImages images) throws PackException {
        VulkanDevice device = VulkanExtras.device();
        if (device == null || images == null) {
            throw new PackException("compute programs need the Vulkan renderer and the pack's images", null, 0);
        }
        long uniformLayout;
        long pipelineLayout;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer binding = VkDescriptorSetLayoutBinding.calloc(1, stack);
            binding.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1)
                .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device.vkDevice(), VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                .flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(binding), null, out),
                "the compute uniform layout");
            uniformLayout = out.get(0);
            int result = vkCreatePipelineLayout(device.vkDevice(), VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                .pSetLayouts(stack.longs(uniformLayout, images.setLayout())), null, out);
            if (result != VK_SUCCESS) {
                vkDestroyDescriptorSetLayout(device.vkDevice(), uniformLayout, null);
                check(result, "the compute pipeline layout");
            }
            pipelineLayout = out.get(0);
        }
        ComputePrograms result = new ComputePrograms(device, images, uniformLayout, pipelineLayout);
        try {
            for (ComputeProgram source : sources) {
                result.programs.add(new Program(source.name(), result.build(source), source.dispatch()));
            }
        } catch (PackException | RuntimeException e) {
            result.close();
            throw e;
        }
        return result;
    }

    private long build(ComputeProgram source) throws PackException {
        ByteBuffer spirv = spirv(source);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateShaderModule(device.vkDevice(), VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(spirv),
                null, out), source.name() + "'s shader module");
            long module = out.get(0);
            VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(pipelineLayout).stage(VkPipelineShaderStageCreateInfo.calloc(stack)
                .sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main")));
            int result = vkCreateComputePipelines(device.vkDevice(), VK_NULL_HANDLE, info, null, out);
            vkDestroyShaderModule(device.vkDevice(), module, null);
            check(result, source.name() + "'s pipeline");
            return out.get(0);
        } finally {
            MemoryUtil.memFree(spirv);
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
    public void dispatch(GpuBuffer uniforms, int screenWidth, int screenHeight) {
        if (programs.isEmpty() || images.set() == 0) {
            return;
        }
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack);
            write.get(0).sType$Default().dstBinding(0).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                .pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(((VulkanGpuBuffer) uniforms).vkBuffer())
                    .offset(0).range(VK_WHOLE_SIZE));
            for (Program program : programs) {
                vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, program.pipeline());
                KHRPushDescriptor.vkCmdPushDescriptorSetKHR(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, write);
                vkCmdBindDescriptorSets(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 1,
                    stack.longs(images.set()), null);
                int[] groups = program.dispatch().groups(screenWidth, screenHeight);
                vkCmdDispatch(commands, groups[0], groups[1], groups[2]);
                VulkanExtras.barrier(commands);
            }
        }
    }

    @Override
    public void close() {
        VkDevice vk = device.vkDevice();
        List<Long> pipelines = programs.stream().map(Program::pipeline).toList();
        programs.clear();
        long layout = pipelineLayout;
        long uniform = uniformLayout;
        VulkanExtras.destroyLater(() -> {
            pipelines.forEach(p -> vkDestroyPipeline(vk, p, null));
            vkDestroyPipelineLayout(vk, layout, null);
            vkDestroyDescriptorSetLayout(vk, uniform, null);
        });
    }

    private static void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException(what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }
}
