package dev.afterglow.core;

import static org.lwjgl.util.shaderc.Shaderc.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Optional;

/** Compiles GLSL with shaderc only to obtain error text. The game does its own compile afterwards. */
public final class ShadercValidator implements PackCompiler.Validator, AutoCloseable {
    private final long compiler = shaderc_compiler_initialize();
    private final long options = shaderc_compile_options_initialize();

    public ShadercValidator() {
        shaderc_compile_options_set_target_env(options, shaderc_target_env_opengl, shaderc_env_version_opengl_4_5);
        shaderc_compile_options_set_auto_bind_uniforms(options, true);
        shaderc_compile_options_set_auto_map_locations(options, true);
    }

    @Override
    public Optional<String> validate(String source, Stage stage, String name) {
        int kind = stage == Stage.VERTEX ? shaderc_glsl_vertex_shader : shaderc_glsl_fragment_shader;
        long result = shaderc_compile_into_spv(compiler, source, kind, name, "main", options);
        try {
            if (shaderc_result_get_compilation_status(result) == shaderc_compilation_status_success) {
                return Optional.empty();
            }
            String message = shaderc_result_get_error_message(result);
            return Optional.of(message == null ? "shader failed to compile" : message);
        } finally {
            shaderc_result_release(result);
        }
    }

    @Override
    public void close() {
        shaderc_compile_options_release(options);
        shaderc_compiler_release(compiler);
    }
}
