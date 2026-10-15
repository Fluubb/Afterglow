package dev.afterglow.core;

import static org.lwjgl.util.shaderc.Shaderc.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.nio.ByteBuffer;
import java.util.Optional;
import org.lwjgl.system.MemoryUtil;

/**
 * Compiles GLSL with shaderc only to obtain error text. The game does its own compile afterwards, so the options
 * here copy the game's (Minecraft 26.3: Vulkan 1.2 target, automatic uniform bindings, no automatic locations).
 */
public final class ShadercValidator implements PackCompiler.Validator, AutoCloseable {
    private final long compiler = shaderc_compiler_initialize();
    private final long options = shaderc_compile_options_initialize();

    public ShadercValidator() {
        shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_2);
        shaderc_compile_options_set_auto_bind_uniforms(options, true);
    }

    @Override
    public Optional<String> validate(String source, Stage stage, String name) {
        int kind = switch (stage) {
            case VERTEX -> shaderc_glsl_vertex_shader;
            case FRAGMENT -> shaderc_glsl_fragment_shader;
            case COMPUTE -> shaderc_glsl_compute_shader;
        };
        // Off the native stack: a published pack program is far larger than the stack LWJGL gives a thread.
        ByteBuffer text = MemoryUtil.memUTF8(source, false);
        ByteBuffer file = MemoryUtil.memUTF8(name);
        ByteBuffer entry = MemoryUtil.memUTF8("main");
        long result = 0;
        try {
            result = shaderc_compile_into_spv(compiler, text, kind, file, entry, options);
            if (shaderc_result_get_compilation_status(result) == shaderc_compilation_status_success) {
                return Optional.empty();
            }
            String message = shaderc_result_get_error_message(result);
            return Optional.of(message == null ? "shader failed to compile" : message);
        } finally {
            if (result != 0) {
                shaderc_result_release(result);
            }
            MemoryUtil.memFree(text);
            MemoryUtil.memFree(file);
            MemoryUtil.memFree(entry);
        }
    }

    /** shaderc's compile call may be made from several threads on one compiler; the options are only read. */
    @Override
    public boolean concurrent() {
        return true;
    }

    @Override
    public void close() {
        shaderc_compile_options_release(options);
        shaderc_compiler_release(compiler);
    }
}
