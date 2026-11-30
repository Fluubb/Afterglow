package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Integer colour buffers (Noble, Rethinking Voxels, Shrimple): declared, written as uvec4 and read through usampler2D. */
class IntegerBuffersTest {
    static PackCompiler.CompiledPack compile(Path tmp) throws Exception {
        try (PackFiles files = PackFiles.open(tmp); ShadercValidator validator = new ShadercValidator()) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void integerFormatsAreColourBufferFormats() {
        assertEquals(BufferFormat.RGBA32_UINT, BufferFormat.byLegacyName("RGBA32UI").orElseThrow());
        assertEquals(BufferFormat.R32_UINT, BufferFormat.byLegacyName("R32UI").orElseThrow());
        assertEquals(BufferFormat.RGBA16_SINT, BufferFormat.byLegacyName("RGB16I").orElseThrow());
        assertTrue(BufferFormat.R32_UINT.integer());
        assertFalse(BufferFormat.RGBA16_FLOAT.integer());
    }

    @Test
    void aPackWritesAndReadsAnIntegerBuffer(@TempDir Path tmp) throws Exception {
        ShadowCompileTest.write(tmp, "shaders/composite.fsh", """
            /* RENDERTARGETS: 3 */
            /* const int colortex3Format = RGBA32UI; */
            layout(location = 0) out uvec4 data;
            void main() { data = uvec4(1u, 2u, 3u, 4u); }
            """);
        ShadowCompileTest.write(tmp, "shaders/final.fsh", """
            uniform usampler2D colortex3;
            uniform sampler2D colortex0;
            varying vec2 texcoord;
            void main() { gl_FragColor = texture2D(colortex0, texcoord) + vec4(texelFetch(colortex3, ivec2(0), 0)); }
            """);
        PackCompiler.CompiledPack pack = compile(tmp);
        assertEquals(BufferFormat.RGBA32_UINT, pack.formats().get(3));
        assertTrue(pack.programs().get(1).samplers().contains("colortex3"));
    }

    @Test
    void colourBufferZeroKeepsAColourFormat(@TempDir Path tmp) throws Exception {
        ShadowCompileTest.write(tmp, "shaders/final.fsh", """
            /* const int colortex0Format = R32UI; */
            uniform sampler2D colortex0;
            varying vec2 texcoord;
            void main() { gl_FragColor = texture2D(colortex0, texcoord); }
            """);
        PackCompiler.CompiledPack pack = compile(tmp);
        assertNull(pack.formats().get(0));
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("colortex0") && w.contains("integer")), pack.warnings().toString());
    }
}
