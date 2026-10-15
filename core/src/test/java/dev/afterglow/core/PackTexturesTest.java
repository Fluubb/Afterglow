package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackTexturesTest {
    /** The eight signature bytes of a PNG file followed by anything: core checks the signature, it does not decode. */
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    static void pack(Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/tex"));
        Files.write(tmp.resolve("shaders/tex/noise.png"), PNG);
        Files.write(tmp.resolve("shaders/tex/clouds.png"), PNG);
        Files.writeString(tmp.resolve("shaders/tex/not.png"), "this is text");
        Files.write(tmp.resolve("outside.png"), PNG);
        Files.writeString(tmp.resolve("shaders/final.fsh"), "void main() {}\n");
    }

    @Test
    void noiseAndStageTexturesAreRead(@TempDir Path tmp) throws Exception {
        pack(tmp);
        String properties = "# Custom Textures\n"
            + "    texture.noise=tex/noise.png\n"
            + "texture.deferred.colortex3 = /tex/clouds.png\n"
            + "texture.composite.gaux4=tex/clouds.png\n"
            + "texture.gbuffers.gaux4=tex/clouds.png\n";
        try (PackFiles files = PackFiles.open(tmp)) {
            PackTextures t = PackTextures.parse(properties, files);
            assertTrue(t.warnings().isEmpty(), t.warnings().toString());
            assertEquals("shaders/tex/noise.png", t.noise().path());
            assertArrayEquals(PNG, t.noise().png());
            assertEquals(Set.of(3), t.forStage("deferred").keySet());
            assertEquals("shaders/tex/clouds.png", t.forStage("deferred").get(3).path());
            assertEquals(Set.of(7), t.forStage("composite").keySet(), "gaux4 is colour buffer 7");
            assertEquals(Set.of(7), t.forStage("gbuffers").keySet());
            assertTrue(t.forStage("shadow").isEmpty());
        }
    }

    @Test
    void whatCannotBeUsedIsReportedWithItsLineAndIgnored(@TempDir Path tmp) throws Exception {
        pack(tmp);
        String properties = "texture.shadow.gaux4=tex/clouds.png\n"
            + "customTexture.foo=tex/clouds.png TEXTURE_2D RGBA 4 4\n"
            + "texture.deferred.colortex1=tex/missing.png\n"
            + "texture.deferred.colortex2=tex/not.png\n"
            + "texture.deferred.colortex5=../outside.png\n"
            + "texture.deferred.shadowtex0=tex/clouds.png\n"
            + "texture.composite.colortex6=tex/clouds.png TEXTURE_2D RGBA 4 4 RGBA UNSIGNED_BYTE\n"
            + "texture.noise=tex/not.png\n";
        try (PackFiles files = PackFiles.open(tmp)) {
            PackTextures t = PackTextures.parse(properties, files);
            assertNull(t.noise());
            assertTrue(t.forStage("deferred").isEmpty());
            assertTrue(t.forStage("composite").isEmpty());
            assertEquals(8, t.warnings().size(), t.warnings().toString());
            assertTrue(t.warnings().get(0).startsWith("shaders.properties:1:") && t.warnings().get(0).contains("shadow"));
            assertTrue(t.warnings().get(1).contains("customTexture"));
            assertTrue(t.warnings().get(2).startsWith("shaders.properties:3:") && t.warnings().get(2).contains("not found"));
            assertTrue(t.warnings().get(3).contains("not a PNG"));
            assertTrue(t.warnings().get(4).contains("leaves"));
            assertTrue(t.warnings().get(5).contains("shadowtex0"));
            assertTrue(t.warnings().get(6).contains("raw"));
            assertTrue(t.warnings().get(7).startsWith("shaders.properties:8:"));
        }
    }

    @Test
    void customTexturesFromThePackAndFromTheGame(@TempDir Path tmp) throws Exception {
        pack(tmp);
        try (PackFiles files = PackFiles.open(tmp)) {
            PackTextures t = PackTextures.parse("customTexture.textureAtlas = minecraft:textures/atlas/blocks.png\n"
                + "customTexture.cloudWaterTex = tex/clouds.png\n"
                + "customTexture.raw = tex/raw.bin TEXTURE_2D RGBA8 4 4 RGBA UNSIGNED_BYTE\n", files);
            assertEquals("minecraft:textures/atlas/blocks.png", t.custom().get("textureAtlas").gameLocation());
            assertNull(t.custom().get("textureAtlas").png());
            assertEquals("shaders/tex/clouds.png", t.custom().get("cloudWaterTex").png().path());
            assertFalse(t.custom().containsKey("raw"));
            assertEquals(1, t.warnings().size(), t.warnings().toString());
            assertTrue(t.warnings().get(0).contains("customTexture.raw"), t.warnings().toString());
        }
    }

    @Test
    void theLoaderEvaluatesConditionalsInShadersProperties(@TempDir Path tmp) throws Exception {
        pack(tmp);
        Files.writeString(tmp.resolve("shaders/shaders.properties"),
            "#ifdef NOPE\ntexture.noise=tex/noise.png\n#endif\n#ifndef NOPE\ntexture.deferred.colortex3=tex/clouds.png\n#endif\n",
            StandardCharsets.UTF_8);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertNull(pack.textures().noise(), "the line is in a dead branch");
            assertEquals(Set.of(3), pack.textures().forStage("deferred").keySet());
            assertSame(pack.textures(), PackCompiler.compile(pack, (source, stage, name) -> java.util.Optional.empty()).textures());
        }
    }

    @Test
    void aPathTheFileSystemCannotEvenNameIsAWarningNotAFailure(@TempDir Path tmp) throws Exception {
        pack(tmp);
        // OptiFine's resource-pack form, and characters Windows forbids in file names.
        String properties = "texture.composite.colortex1=minecraft:textures/block/dirt.png\n"
            + "texture.noise=tex/a?.png\n"
            + "texture.deferred.colortex3=tex/clouds.png\n";
        try (PackFiles files = PackFiles.open(tmp)) {
            PackTextures t = PackTextures.parse(properties, files);
            assertNull(t.noise());
            assertTrue(t.forStage("composite").isEmpty());
            assertEquals(Set.of(3), t.forStage("deferred").keySet(), "the usable line is still used");
            assertEquals(2, t.warnings().size(), t.warnings().toString());
            assertTrue(t.warnings().get(0).contains("not found") && t.warnings().get(1).contains("not found"));
            assertTrue(files.read("shaders/a?.glsl").isEmpty(), "the text read has the same rule");
        }
    }

    @Test
    void aPackWithoutShadersPropertiesHasNoTextures(@TempDir Path tmp) throws Exception {
        pack(tmp);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertNull(pack.textures().noise());
            assertTrue(pack.textures().forStage("composite").isEmpty());
            assertTrue(files.readBytes("shaders/nope.png").isEmpty());
            assertTrue(files.readBytes("../outside").isEmpty());
        }
    }
}
