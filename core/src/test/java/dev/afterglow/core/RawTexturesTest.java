package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Raw 3D textures (Photon, Mellow, Hysteria, Kappa, Bloop): parsed, widened, made images bound by stage. */
class RawTexturesTest {
    static PackTextures parse(Path tmp, String properties) throws Exception {
        try (PackFiles files = PackFiles.open(tmp)) {
            return PackTextures.parse(properties, files);
        }
    }

    @Test
    void aTexture3dLineIsReadAndThreeChannelsWidenToFour(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/image"));
        Files.write(tmp.resolve("shaders/image/noise.dat"), new byte[2 * 2 * 2]);
        // Two texels of RGB half floats: 1.0 (0x3C00), 2.0 (0x4000), 0.5 (0x3800) each.
        byte[] lut = {0x00, 0x3C, 0x00, 0x40, 0x00, 0x38, 0x00, 0x3C, 0x00, 0x40, 0x00, 0x38};
        Files.write(tmp.resolve("shaders/image/lut.dat"), lut);
        PackTextures t = parse(tmp, """
            texture.deferred.depthtex0 = image/lut.dat TEXTURE_3D RGB16F 2 1 1 RGB HALF_FLOAT
            texture.deferred.colortex6.1 = image/noise.dat TEXTURE_3D R8 2 2 2 RED UNSIGNED_BYTE
            texture.composite.colortex0 = image/noise.dat TEXTURE_3D R8 2 2 2 RED UNSIGNED_BYTE
            """);
        assertEquals(List.of(), t.warnings());
        assertEquals(3, t.raw().size());
        PackTextures.RawTexture scattering = t.raw().get(0);
        assertEquals("deferred", scattering.stage());
        assertEquals("depthtex0", scattering.sampler());
        assertEquals(ImageFormat.RGBA16F, scattering.format());
        assertArrayEquals(new byte[] {0x00, 0x3C, 0x00, 0x40, 0x00, 0x38, 0x00, 0x3C,
            0x00, 0x3C, 0x00, 0x40, 0x00, 0x38, 0x00, 0x3C}, scattering.data());
        // Photon's colortex6.1 is read as colortex6.
        assertEquals("colortex6", t.raw().get(1).sampler());
        assertEquals(ImageFormat.R8, t.raw().get(1).format());
    }

    @Test
    void badLinesAreWarnedOfAndLeftOut(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.write(tmp.resolve("shaders/short.dat"), new byte[7]);
        PackTextures t = parse(tmp, """
            texture.deferred.colortex1 = short.dat TEXTURE_3D R8 2 2 2 RED UNSIGNED_BYTE
            texture.deferred.colortex2 = missing.dat TEXTURE_3D R8 2 2 2 RED UNSIGNED_BYTE
            texture.deferred.colortex3 = short.dat TEXTURE_3D RGBA8 2 2 2 RED UNSIGNED_BYTE
            texture.deferred.colortex4 = short.dat TEXTURE_3D R8 2 2
            texture.shadow.colortex5 = short.dat TEXTURE_3D R8 1 1 7 RED UNSIGNED_BYTE
            """);
        assertEquals(List.of(), t.raw());
        assertEquals(5, t.warnings().size(), t.warnings().toString());
    }

    @Test
    void rawTexturesBecomeImagesBoundOnlyInTheirStage() {
        byte[] noise = new byte[8];
        List<PackTextures.RawTexture> raw = List.of(
            new PackTextures.RawTexture("deferred", "depthtex0", "shaders/lut.dat", ImageFormat.RGBA16F, 2, 1, 1, new byte[16]),
            new PackTextures.RawTexture("deferred", "colortex6", "shaders/noise.dat", ImageFormat.R8, 2, 2, 2, noise),
            new PackTextures.RawTexture("composite", "colortex0", "shaders/noise.dat", ImageFormat.R8, 2, 2, 2, noise));
        ImageDirectives own = new ImageDirectives(List.of(new ImageDirectives.Image(0, "img", "img_sampler", ImageFormat.RGBA8,
            true, false, 2, 4, 4, 1, 1f, 1f)), List.of());
        ImageDirectives d = own.withRawTextures(raw);
        // The same file in the same format is one image.
        assertEquals(3, d.images().size());
        ImageDirectives.Image lut = d.images().get(1);
        assertFalse(lut.clear());
        assertEquals(3, lut.dimensions());
        assertEquals(java.util.Set.of(1, 2), d.uploads().keySet());
        assertSame(noise, d.uploads().get(2));
        Map<String, ImageDirectives.Binding> deferred = d.bindings("deferred");
        assertEquals(new ImageDirectives.Binding(3, false, "layout(set = 1, binding = 3)"), deferred.get("depthtex0"));
        assertEquals(new ImageDirectives.Binding(5, false, "layout(set = 1, binding = 5)"), deferred.get("colortex6"));
        assertNull(deferred.get("colortex0"));
        assertEquals(new ImageDirectives.Binding(5, false, "layout(set = 1, binding = 5)"), d.bindings("composite").get("colortex0"));
        assertNull(d.bindings("gbuffers").get("depthtex0"));
        assertNull(d.bindings().get("depthtex0"));
        assertSame(own, own.withRawTextures(List.of()));
    }

    @Test
    void aDeferredProgramSamplesItsRawTextureAndOthersTheirOwnBuffers(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/image"));
        Files.write(tmp.resolve("shaders/image/lut.dat"), new byte[2 * 2 * 2]);
        Files.writeString(tmp.resolve("shaders/shaders.properties"),
            "texture.deferred.depthtex0 = image/lut.dat TEXTURE_3D R8 2 2 2 RED UNSIGNED_BYTE\n");
        Files.writeString(tmp.resolve("shaders/deferred.fsh"), "uniform sampler3D depthtex0;\nuniform sampler2D colortex0;\n"
            + "varying vec2 texcoord;\n/* DRAWBUFFERS:0 */\n"
            + "void main() { gl_FragData[0] = texture2D(colortex0, texcoord) + texture(depthtex0, vec3(texcoord, 0.5)).r; }\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"), "uniform sampler2D colortex0;\nuniform sampler2D depthtex0;\n"
            + "varying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord) + texture2D(depthtex0, texcoord); }\n");
        PackCompiler.CompiledPack pack;
        try (PackFiles files = PackFiles.open(tmp); ShadercValidator validator = new ShadercValidator()) {
            pack = PackCompiler.compile(ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of(), Map.of(IrisFeatures.CUSTOM_IMAGES, ""))), validator,
                VanillaStandIns.INCLUDES);
        }
        String deferred = pack.deferredPrograms().get(0).fragmentSource();
        assertTrue(deferred.contains("layout(set = 1, binding = 1) uniform sampler3D depthtex0;"), deferred);
        assertTrue(pack.programs().get(0).samplers().contains("depthtex0"), "final reads the depth as before");
        assertEquals(1, pack.images().uploads().size());
    }
}
