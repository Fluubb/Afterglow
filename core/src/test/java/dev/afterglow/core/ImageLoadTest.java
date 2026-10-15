package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ImageLoadTest {
    static void write(Path root, String path, String text) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static Path pack(Path root) throws Exception {
        write(root, "shaders/final.fsh", "uniform sampler2D colortex0;\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(0.5)); }\n");
        write(root, "shaders/shaders.properties", """
            iris.features.optional = CUSTOM_IMAGES
            #ifdef IRIS_FEATURE_CUSTOM_IMAGES
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            #endif
            image.always = none rgba rgba8 unsigned_byte false false 4 4
            """);
        return root;
    }

    static ShaderPack load(Path root, Map<String, String> macros) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return ShaderPackLoader.load("p", files, new LoadContext("minecraft:overworld", Map.of(), macros));
        }
    }

    @Test
    void imagesAreReadWhenTheFeatureIsThere(@TempDir Path tmp) throws Exception {
        ShaderPack p = load(pack(tmp), Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertEquals(2, p.images().images().size());
        assertEquals("voxel_img", p.images().images().get(0).name());
    }

    @Test
    void withoutTheFeatureImagesAreIgnoredWithAWarning(@TempDir Path tmp) throws Exception {
        ShaderPack p = load(pack(tmp), Map.of());
        assertTrue(p.images().images().isEmpty());
        assertTrue(p.warnings().stream().anyMatch(w -> w.contains("image.always") && w.contains("Vulkan")), p.warnings().toString());
    }

    @Test
    void withoutTheFeatureBuffersAreIgnoredWithAWarning(@TempDir Path tmp) throws Exception {
        pack(tmp);
        write(tmp, "shaders/shaders.properties", "bufferObject.0 = 64\n");
        ShaderPack p = load(tmp, Map.of());
        assertTrue(p.images().buffers().isEmpty());
        assertTrue(p.warnings().stream().anyMatch(w -> w.contains("bufferObject.0") && w.contains("ignored")), p.warnings().toString());
    }

    @Test
    void aMissingRequiredFeatureFailsTheLoad(@TempDir Path tmp) throws Exception {
        pack(tmp);
        write(tmp, "shaders/shaders.properties", "iris.features.required = SSBO\n");
        PackException e = assertThrows(PackException.class, () -> load(tmp, Map.of()));
        assertTrue(e.getMessage().contains("SSBO"), e.getMessage());
    }
}
