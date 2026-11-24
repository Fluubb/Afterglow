package dev.afterglow.mod.vulkan.passes;

import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.core.ImageDirectives;
import dev.afterglow.core.PackCompiler;
import dev.afterglow.core.PackException;
import dev.afterglow.core.TestPacks;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.stream.Stream;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkComputePipelineCreateInfo;
import org.lwjgl.vulkan.VkDescriptorBufferInfo;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkDescriptorPoolCreateInfo;
import org.lwjgl.vulkan.VkDescriptorPoolSize;
import org.lwjgl.vulkan.VkDescriptorSetAllocateInfo;
import org.lwjgl.vulkan.VkDescriptorSetLayoutBinding;
import org.lwjgl.vulkan.VkDescriptorSetLayoutCreateInfo;
import org.lwjgl.vulkan.VkDevice;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.lwjgl.vulkan.VkPipelineShaderStageCreateInfo;
import org.lwjgl.vulkan.VkShaderModuleCreateInfo;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

/**
 * A pack's compute program run on a test device exactly as the mod runs it (ComputePrograms, PackImages): the
 * rewritten source compiled by shaderc with the same options; set 0 pushed, the uniform block at binding 0 and the
 * game's textures the program samples at 1, 2 and so on; set 1 the pack's images, image k a storage image at 2k and
 * its sampler at 2k + 1. The reference the native passes are proven against.
 */
final class PackComputeReference {
    private PackComputeReference() {}

    /** The pack's cloud march GLSL kept for the tests, put back into a copy of the built-in pack. */
    static final Path FIXTURES = Path.of(System.getProperty("afterglow.cloudfixtures", "src/passfixtures/cloudmarch"));

    /**
     * The built-in pack with the fixture copies of deferred1_a.csh and deferred1_b.csh in its shaders folder,
     * loaded and compiled for the overworld with these options.
     */
    static PackCompiler.CompiledPack compileBuiltinWithFixtures(Map<String, String> options) throws Exception {
        Path copy = Files.createTempDirectory("afterglow-cloud-reference");
        try {
            Path root = TestPacks.builtinRoot();
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : (Iterable<Path>) files::iterator) {
                    Path to = copy.resolve(root.relativize(file).toString());
                    if (Files.isDirectory(file)) {
                        Files.createDirectories(to);
                    } else {
                        Files.copy(file, to);
                    }
                }
            }
            for (String name : new String[] {"deferred1_a.csh", "deferred1_b.csh"}) {
                Files.copy(FIXTURES.resolve(name), copy.resolve("shaders").resolve(name),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return TestPacks.compile(copy, "minecraft:overworld", options);
        } finally {
            try (Stream<Path> files = Files.walk(copy)) {
                files.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.delete(p);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            }
        }
    }

    /** One program built on the device. */
    static final class Program implements AutoCloseable {
        private final VulkanHarness vulkan;
        private final PackCompiler.ComputeProgram source;
        private final ImageDirectives images;
        private final long setLayout;
        private final long imageLayout;
        private final long pipelineLayout;
        private final long pipeline;
        private final long pool;

        private Program(VulkanHarness vulkan, PackCompiler.ComputeProgram source, ImageDirectives images)
                throws PackException {
            this.vulkan = vulkan;
            this.source = source;
            this.images = images;
            VkDevice device = vulkan.vk();
            ByteBuffer spirv = spirv(source);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                LongBuffer out = stack.mallocLong(1);
                VkDescriptorSetLayoutBinding.Buffer zero = VkDescriptorSetLayoutBinding.calloc(1 + source.samplers().size(), stack);
                zero.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1)
                    .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
                for (int i = 0; i < source.samplers().size(); i++) {
                    zero.get(i + 1).binding(i + 1).descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .descriptorCount(1).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
                }
                check(vkCreateDescriptorSetLayout(device, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                    .flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(zero), null, out),
                    "set 0");
                setLayout = out.get(0);

                int count = 0;
                for (ImageDirectives.Image image : images.images()) {
                    count += image.sampler() == null ? 1 : 2;
                }
                VkDescriptorSetLayoutBinding.Buffer one = VkDescriptorSetLayoutBinding.calloc(count, stack);
                for (ImageDirectives.Image image : images.images()) {
                    one.get().binding(2 * image.index()).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE)
                        .descriptorCount(1).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
                    if (image.sampler() != null) {
                        one.get().binding(2 * image.index() + 1).descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                            .descriptorCount(1).stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
                    }
                }
                one.flip();
                check(vkCreateDescriptorSetLayout(device, VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                    .pBindings(one), null, out), "set 1");
                imageLayout = out.get(0);
                VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(2, stack);
                sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(Math.max(1, count));
                sizes.get(1).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(Math.max(1, count));
                check(vkCreateDescriptorPool(device, VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
                    .flags(VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT).maxSets(1024).pPoolSizes(sizes), null, out), "pool");
                pool = out.get(0);

                check(vkCreatePipelineLayout(device, VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                    .pSetLayouts(stack.longs(setLayout, imageLayout)), null, out), "pipeline layout");
                pipelineLayout = out.get(0);
                check(vkCreateShaderModule(device, VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(spirv),
                    null, out), "module");
                long module = out.get(0);
                VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
                info.get(0).sType$Default().layout(pipelineLayout).stage(VkPipelineShaderStageCreateInfo.calloc(stack)
                    .sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main")));
                int made = vkCreateComputePipelines(device, VK_NULL_HANDLE, info, null, out);
                vkDestroyShaderModule(device, module, null);
                check(made, "pipeline");
                pipeline = out.get(0);
            } finally {
                MemoryUtil.memFree(spirv);
            }
        }

        String name() {
            return source.name();
        }

        /**
         * Records the program: its uniform block from uniforms (UniformLayout's block, already written), the game's
         * textures it samples by sampler name, and the pack's images by image name (a storage image and, where
         * the image has a sampler, the same image read through sampler). Images left out stay unwritten. The
         * groups are the mod's for a render of this size. Ends with the host's barrier.
         */
        void dispatch(VkCommandBuffer commands, PassBuffer uniforms, Map<String, Descriptor.Sampled> textures,
                      Map<String, PassImage> packImages, long sampler, int renderWidth, int renderHeight)
                throws PackException {
            VkDevice device = vulkan.vk();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                LongBuffer out = stack.mallocLong(1);
                check(vkAllocateDescriptorSets(device, VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
                    .descriptorPool(pool).pSetLayouts(stack.longs(imageLayout)), out), "set 1 of " + name());
                long set = out.get(0);
                int writesNeeded = 0;
                for (ImageDirectives.Image image : images.images()) {
                    if (packImages.containsKey(image.name())) {
                        writesNeeded += image.sampler() == null ? 1 : 2;
                    }
                }
                if (writesNeeded > 0) {
                    VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(writesNeeded, stack);
                    for (ImageDirectives.Image image : images.images()) {
                        PassImage made = packImages.get(image.name());
                        if (made == null) {
                            continue;
                        }
                        writes.get().sType$Default().dstSet(set).dstBinding(2 * image.index()).descriptorCount(1)
                            .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).pImageInfo(VkDescriptorImageInfo.calloc(1, stack)
                                .imageView(made.view()).imageLayout(VK_IMAGE_LAYOUT_GENERAL));
                        if (image.sampler() != null) {
                            writes.get().sType$Default().dstSet(set).dstBinding(2 * image.index() + 1).descriptorCount(1)
                                .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                                .pImageInfo(VkDescriptorImageInfo.calloc(1, stack).sampler(sampler)
                                    .imageView(made.view()).imageLayout(VK_IMAGE_LAYOUT_GENERAL));
                        }
                    }
                    writes.flip();
                    vkUpdateDescriptorSets(device, writes, null);
                }
                VkWriteDescriptorSet.Buffer zero = VkWriteDescriptorSet.calloc(1 + source.samplers().size(), stack);
                zero.get(0).sType$Default().dstBinding(0).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                    .pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(uniforms.buffer()).offset(0).range(VK_WHOLE_SIZE));
                for (int i = 0; i < source.samplers().size(); i++) {
                    Descriptor.Sampled texture = textures.get(source.samplers().get(i));
                    if (texture == null) {
                        throw new PackException(name() + " samples " + source.samplers().get(i) + ", which the test does not give", null, 0);
                    }
                    zero.get(i + 1).sType$Default().dstBinding(i + 1).descriptorCount(1)
                        .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .pImageInfo(VkDescriptorImageInfo.calloc(1, stack).sampler(texture.sampler())
                            .imageView(texture.imageView()).imageLayout(VK_IMAGE_LAYOUT_GENERAL));
                }
                vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipeline);
                KHRPushDescriptor.vkCmdPushDescriptorSetKHR(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, zero);
                vkCmdBindDescriptorSets(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 1, stack.longs(set), null);
                int[] groups = source.dispatch().groups(renderWidth, renderHeight);
                vkCmdDispatch(commands, groups[0], groups[1], groups[2]);
                // The set is used by the commands being recorded: freed with the program (the pool), not here.
            }
            SpirvPasses.barrier(commands);
        }

        @Override
        public void close() {
            VkDevice device = vulkan.vk();
            vkDeviceWaitIdle(device);
            vkDestroyPipeline(device, pipeline, null);
            vkDestroyPipelineLayout(device, pipelineLayout, null);
            vkDestroyDescriptorPool(device, pool, null);
            vkDestroyDescriptorSetLayout(device, imageLayout, null);
            vkDestroyDescriptorSetLayout(device, setLayout, null);
        }
    }

    /** The program built on the harness's device, with set 1 laid out for the pack's images. */
    static Program load(VulkanHarness vulkan, PackCompiler.ComputeProgram program, ImageDirectives images)
            throws PackException {
        return new Program(vulkan, program, images);
    }

    /** SPIR-V for the rewritten source, with the options ComputePrograms.spirv uses (Vulkan 1.2, no optimiser). */
    static ByteBuffer spirv(PackCompiler.ComputeProgram source) throws PackException {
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

    private static void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException(what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }
}
