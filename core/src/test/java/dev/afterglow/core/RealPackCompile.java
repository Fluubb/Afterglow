package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Loads and compiles a real pack with custom images, as the mod would on Vulkan:
 * AFTERGLOW_REAL_PACK=run/shaderpacks/X.zip [AFTERGLOW_REAL_OPTIONS="A=1,B=2"] ./gradlew :core:test --tests '*RealPackCompile*' --rerun
 */
class RealPackCompile {
    @Test
    void compiles() throws Exception {
        String path = System.getenv("AFTERGLOW_REAL_PACK");
        Assumptions.assumeTrue(path != null && !path.isBlank(), "set AFTERGLOW_REAL_PACK");
        Map<String, String> options = new LinkedHashMap<>();
        for (String pair : System.getenv().getOrDefault("AFTERGLOW_REAL_OPTIONS", "").split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                options.put(pair.substring(0, eq).strip(), pair.substring(eq + 1).strip());
            }
        }
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", "260300");
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_OS_WINDOWS", "");
        macros.put("MC_GL_VENDOR_NVIDIA", "");
        macros.putAll(RenderStage.macros());
        macros.putAll(IrisFeatures.macros(!"false".equals(System.getenv("AFTERGLOW_REAL_IMAGES"))));
        Path pack = Path.of(path).isAbsolute() ? Path.of(path) : Path.of("..").resolve(path);
        try (PackFiles files = PackFiles.open(pack); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load("real", files, new LoadContext("minecraft:overworld", options, macros));
            PackCompiler.CompiledPack c = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            System.out.println("images: " + c.images().images().stream().map(ImageDirectives.Image::name).toList());
            System.out.println("compute: " + c.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
            c.warnings().forEach(w -> System.out.println("warning: " + w));
            assertNull(c.gbufferError(), c.gbufferError());
            assertNull(c.shadowError(), c.shadowError());
            assertNull(c.computeError(), c.computeError());
        }
    }
}
