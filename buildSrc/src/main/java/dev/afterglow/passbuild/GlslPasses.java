package dev.afterglow.passbuild;

import static org.lwjgl.util.shaderc.Shaderc.*;

import java.nio.ByteBuffer;
import java.util.List;

/** Compiles a GLSL compute pass (.comp) to SPIR-V for Vulkan 1.2 with shaderc. */
public final class GlslPasses {
    private GlslPasses() {}

    /**
     * name is the file's, for messages. Each of defines is defined as 1. Debug info is kept: without it the optimiser
     * strips the names of bindings and constants, and the manifest is made of those names.
     */
    public static ByteBuffer compile(String source, String name, List<String> defines) {
        long compiler = shaderc_compiler_initialize();
        long options = shaderc_compile_options_initialize();
        long result = 0;
        try {
            shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_2);
            shaderc_compile_options_set_optimization_level(options, shaderc_optimization_level_performance);
            shaderc_compile_options_set_generate_debug_info(options);
            for (String define : defines) {
                shaderc_compile_options_add_macro_definition(options, define, "1");
            }
            result = shaderc_compile_into_spv(compiler, source, shaderc_glsl_compute_shader, name, "main", options);
            if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success) {
                throw new IllegalStateException(name + " does not compile:\n" + shaderc_result_get_error_message(result));
            }
            ByteBuffer bytes = shaderc_result_get_bytes(result);
            ByteBuffer copy = ByteBuffer.allocate(bytes.remaining());
            copy.put(bytes).flip();
            return copy;
        } finally {
            if (result != 0) {
                shaderc_result_release(result);
            }
            shaderc_compile_options_release(options);
            shaderc_compiler_release(compiler);
        }
    }
}
