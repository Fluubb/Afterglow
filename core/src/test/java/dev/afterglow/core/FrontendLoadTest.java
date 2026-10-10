package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FrontendLoadTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-frontend-test");

    static ShaderPack load(String dimension, Map<String, String> overrides) throws Exception {
        try (PackFiles files = PackFiles.open(PACK)) {
            return ShaderPackLoader.load("p", files, new LoadContext(dimension, overrides, Map.of("MC_VERSION", "260300")));
        }
    }

    static String finalText(ShaderPack pack) {
        return pack.programs().get(0).fragment().text();
    }

    @Test
    void theDimensionFolderDecidesWhichEntryFileIsUsed() throws Exception {
        ShaderPack overworld = load("minecraft:overworld", Map.of());
        assertEquals("world0", overworld.folder());
        assertTrue(finalText(overworld).contains("vec3(0.2, 1.0, 0.2)"));
        assertFalse(finalText(overworld).contains("vec3(1.0, 0.2, 0.2)"));
        ShaderPack nether = load("minecraft:the_nether", Map.of());
        assertEquals("world-1", nether.folder());
        assertTrue(finalText(nether).contains("vec3(1.0, 0.2, 0.2)"), "relative include from the folder resolved");
        ShaderPack end = load("minecraft:the_end", Map.of());
        assertEquals("", end.folder());
        assertTrue(finalText(end).contains("vec3(0.2, 0.2, 1.0)"));
    }

    @Test
    void deadBranchesAreGoneAndLineOriginsStillPointAtThePackFiles() throws Exception {
        ShaderPack pack = load("minecraft:overworld", Map.of());
        String text = finalText(pack);
        assertFalse(text.contains("shadowtex1"));
        assertFalse(text.contains("notDeclaredAnywhere"));
        assertFalse(text.contains("#ifdef"));
        ResolvedSource source = pack.programs().get(0).fragment();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].contains("gl_FragColor")) {
                assertEquals(new ResolvedSource.LineOrigin("shaders/program/final.glsl", 27), source.originOf(i + 1));
            }
        }
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void thePackCompilesAndItsDeadShadowSamplerDoesNotCount() throws Exception {
        CompiledPack compiled = PackCompiler.compile(load("minecraft:overworld", Map.of()), validator, Map.of());
        assertEquals(List.of("colortex0"), compiled.programs().get(0).samplers());
        assertTrue(compiled.programs().get(0).fragmentSource().contains("#define MC_VERSION 260300\n"));
    }

    @Test
    void optionsAreDiscoveredAndOverridesReachTheSource() throws Exception {
        ShaderPack defaults = load("minecraft:overworld", Map.of());
        assertEquals(2, defaults.options().options().size());
        assertTrue(finalText(defaults).contains("#define TINT_STRENGTH 2 //[0 1 2 3]"));
        assertFalse(finalText(defaults).contains("color = 1.0 - color;"));
        ShaderPack changed = load("minecraft:overworld", Map.of("TINT_STRENGTH", "0", "INVERT", "true", "BOGUS", "1"));
        assertTrue(finalText(changed).contains("#define TINT_STRENGTH 0 //[0 1 2 3]"));
        assertTrue(finalText(changed).contains("color = 1.0 - color;"));
        assertEquals(Map.of("TINT_STRENGTH", "0", "INVERT", "true"), changed.acceptedOverrides());
        assertEquals(1, changed.warnings().stream().filter(w -> w.contains("BOGUS")).count());
    }

    @Test
    void blockPropertiesConditionalsFollowTheOptions() throws Exception {
        assertEquals(List.of("block.202=stone", "block.203=dirt"),
            load("minecraft:overworld", Map.of()).blockProperties().lines().filter(l -> !l.isBlank()).toList());
        assertEquals(List.of("block.201=stone"),
            load("minecraft:overworld", Map.of("INVERT", "true", "TINT_STRENGTH", "1")).blockProperties().lines()
                .filter(l -> !l.isBlank()).toList());
    }

    @Test
    void packFilesCanListItsShaderFiles() throws Exception {
        try (PackFiles files = PackFiles.open(PACK)) {
            List<String> listed = files.listFiles();
            assertTrue(listed.contains("shaders/world-1/final.fsh"));
            assertTrue(listed.contains("shaders/lib/settings.glsl"));
            assertEquals(listed.stream().sorted().toList(), listed);
        }
    }

    @Test
    void earlierPacksLoadUnchangedThroughTheOldEntryPoint(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals("", pack.folder());
            assertTrue(pack.options().options().isEmpty());
            // Exactly what include expansion alone gives: the front-end changes nothing in a plain pack.
            assertEquals(IncludeResolver.resolve(files, "shaders/final.fsh").text(), pack.programs().get(0).fragment().text());
            assertTrue(pack.programs().get(0).fragment().text().startsWith("void main() {}\n"));
        }
    }

    @Test
    void aProgramOnlyInTheFolderIsFoundAndAGbufferStageMayComeFromEitherPlace(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/world0"));
        Files.writeString(tmp.resolve("shaders/world0/composite.fsh"), "void main() {}\n");
        Files.writeString(tmp.resolve("shaders/world0/gbuffers_basic.vsh"), "void main() {}\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_basic.fsh"), "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("composite"), pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
            assertEquals(1, pack.gbufferPrograms().size());
        }
    }
}
