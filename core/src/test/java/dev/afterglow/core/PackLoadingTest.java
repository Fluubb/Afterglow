package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackLoadingTest {
    @TempDir Path tmp;

    private void write(Path root, String path, String text) throws IOException {
        Path p = root.resolve(path);
        Files.createDirectories(p.getParent());
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void loadsProgramsInOrderFromAFolder() throws Exception {
        write(tmp, "shaders/final.fsh", "void main() {}\n");
        write(tmp, "shaders/composite1.fsh", "void main() {}\n");
        write(tmp, "shaders/composite.fsh", "void main() {}\n");
        write(tmp, "shaders/composite.vsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("composite", "composite1", "final"),
                pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
            assertNotNull(pack.programs().get(0).vertex());
            assertNull(pack.programs().get(1).vertex());
        }
    }

    @Test
    void loadsAZipWithAWrapperFolder() throws Exception {
        Path zip = tmp.resolve("pack.zip");
        try (FileSystem fs = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("create", "true"))) {
            write(fs.getPath("/"), "MyPack-v1/shaders/final.fsh", "void main() {}\n");
        }
        try (PackFiles files = PackFiles.open(zip)) {
            assertEquals(1, ShaderPackLoader.load("p", files).programs().size());
        }
    }

    @Test
    void missingPackIsAnError() {
        assertThrows(PackException.class, () -> PackFiles.open(tmp.resolve("nope.zip")));
    }

    @Test
    void resolvesRelativeAndAbsoluteIncludesWithOrigins() throws Exception {
        write(tmp, "shaders/final.fsh", "line1\n#include \"lib/a.glsl\"\nline3\n");
        write(tmp, "shaders/lib/a.glsl", "a1\n#include \"/lib/b.glsl\"\na3\n");
        write(tmp, "shaders/lib/b.glsl", "b1");
        try (PackFiles files = PackFiles.open(tmp)) {
            ResolvedSource src = IncludeResolver.resolve(files, "shaders/final.fsh");
            assertTrue(src.text().startsWith("line1\na1\nb1\na3\n"));
            assertEquals(new ResolvedSource.LineOrigin("shaders/final.fsh", 1), src.originOf(1));
            assertEquals(new ResolvedSource.LineOrigin("shaders/lib/a.glsl", 1), src.originOf(2));
            assertEquals(new ResolvedSource.LineOrigin("shaders/lib/b.glsl", 1), src.originOf(3));
            assertEquals(new ResolvedSource.LineOrigin("shaders/lib/a.glsl", 3), src.originOf(4));
        }
    }

    @Test
    void includeCycleIsAnErrorNamingTheFile() throws Exception {
        write(tmp, "shaders/final.fsh", "#include \"a.glsl\"\n");
        write(tmp, "shaders/a.glsl", "\n#include \"a.glsl\"\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> IncludeResolver.resolve(files, "shaders/final.fsh"));
            assertEquals("shaders/a.glsl", e.file());
            assertEquals(2, e.line());
        }
    }

    @Test
    void missingIncludeIsAnErrorWithLine() throws Exception {
        write(tmp, "shaders/final.fsh", "x\n#include \"gone.glsl\"\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> IncludeResolver.resolve(files, "shaders/final.fsh"));
            assertEquals("shaders/final.fsh", e.file());
            assertEquals(2, e.line());
        }
    }

    @Test
    void includeCannotEscapeThePack() throws Exception {
        Path pack = tmp.resolve("pack");
        write(pack, "shaders/final.fsh", "#include \"../../secret.txt\"\n");
        write(tmp, "secret.txt", "secret");
        try (PackFiles files = PackFiles.open(pack)) {
            assertThrows(PackException.class, () -> IncludeResolver.resolve(files, "shaders/final.fsh"));
            assertTrue(files.read("../secret.txt").isEmpty());
        }
    }

    @Test
    void windowsLineEndingsAndBomAreNormalised() throws Exception {
        write(tmp, "shaders/final.fsh", "﻿a\r\n#include \"b.glsl\"\r\nc\r\n");
        write(tmp, "shaders/b.glsl", "b\r\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ResolvedSource src = IncludeResolver.resolve(files, "shaders/final.fsh");
            assertFalse(src.text().contains("\r"));
            assertTrue(src.text().startsWith("a\nb\n"));
            assertEquals(new ResolvedSource.LineOrigin("shaders/final.fsh", 3), src.originOf(4));
        }
    }

    @Test
    void opensAPackByNameInsideTheShaderpacksFolder() throws Exception {
        write(tmp, "shaderpacks/mine/shaders/final.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.openNamed(tmp.resolve("shaderpacks"), "mine")) {
            assertTrue(files.read("shaders/final.fsh").isPresent());
        }
    }

    @Test
    void packNameWithCharactersThePlatformRejectsIsAPackError() {
        // On Windows these characters make Path.resolve throw; that must not escape as a crash.
        for (String name : List.of("my|pack", "a<b>c", "what?", "star*", "nul\u0000byte")) {
            assertThrows(PackException.class, () -> PackFiles.openNamed(tmp.resolve("shaderpacks"), name), name);
        }
    }

    @Test
    void packNameCannotLeaveTheShaderpacksFolder() throws Exception {
        write(tmp, "outside/shaders/final.fsh", "void main() {}\n");
        PackException e = assertThrows(PackException.class,
            () -> PackFiles.openNamed(tmp.resolve("shaderpacks"), "../outside"));
        assertTrue(e.getMessage().contains("inside shaderpacks"), e.getMessage());
    }

    @Test
    void packWithNoProgramsIsAnError() throws Exception {
        write(tmp, "shaders/shadow.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> ShaderPackLoader.load("p", files));
            assertTrue(e.getMessage().contains("no deferred, composite, final or gbuffers"), e.getMessage());
        }
    }

    @Test
    void findsGbufferProgramsAlongsideCompositePrograms() throws Exception {
        write(tmp, "shaders/final.fsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_terrain.vsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_beaconbeam.vsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_beaconbeam.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("final"), pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
            assertEquals(List.of("gbuffers_terrain"),
                pack.gbufferPrograms().stream().map(ShaderPack.ProgramSource::name).toList());
            assertNotNull(pack.gbufferPrograms().get(0).vertex());
        }
    }

    @Test
    void aPackWithOnlyGbufferProgramsIsValid() throws Exception {
        write(tmp, "shaders/gbuffers_basic.vsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_basic.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertTrue(pack.programs().isEmpty());
            assertEquals(1, pack.gbufferPrograms().size());
        }
    }

    @Test
    void gbufferProgramMissingAStageIsAPackError() throws Exception {
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> ShaderPackLoader.load("p", files));
            assertTrue(e.getMessage().contains("gbuffers_terrain.vsh"), e.getMessage());
        }
        write(tmp, "shaders/gbuffers_terrain.vsh", "void main() {}\n");
        java.nio.file.Files.delete(tmp.resolve("shaders/gbuffers_terrain.fsh"));
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> ShaderPackLoader.load("p", files));
            assertTrue(e.getMessage().contains("gbuffers_terrain.fsh"), e.getMessage());
        }
    }
}
