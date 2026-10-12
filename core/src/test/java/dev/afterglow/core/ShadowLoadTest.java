package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShadowLoadTest {
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";
    static final String FRAGMENT = "void main() { gl_FragData[0] = vec4(1.0); }\n";

    static void write(Path root, String path, String text) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static ShaderPack load(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return ShaderPackLoader.load("p", files);
        }
    }

    static Path packWithShadow(Path root) throws Exception {
        write(root, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(root, "shaders/shadow.vsh", VERTEX);
        write(root, "shaders/shadow.fsh", FRAGMENT);
        return root;
    }

    @Test
    void aPackWithoutAShadowProgramHasNone(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        assertNull(load(tmp).shadowProgram());
    }

    @Test
    void theShadowProgramIsLoadedWithBothStages(@TempDir Path tmp) throws Exception {
        ShaderPack pack = load(packWithShadow(tmp));
        assertEquals("shadow", pack.shadowProgram().name());
        assertTrue(pack.shadowProgram().vertex().text().contains("ftransform"));
        assertTrue(pack.shadowProgram().fragment().text().contains("gl_FragData"));
    }

    @Test
    void theDimensionFolderWins(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/dimension.properties", "dimension.world0=minecraft:overworld\n");
        write(tmp, "shaders/world0/shadow.vsh", VERTEX);
        write(tmp, "shaders/world0/shadow.fsh", "void main() { gl_FragData[0] = vec4(0.25); }\n");
        ShaderPack pack = load(tmp);
        assertTrue(pack.shadowProgram().fragment().text().contains("0.25"));
        assertEquals("world0", pack.folder());
    }

    @Test
    void aShadowProgramWithOneStageIsAPackError(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shadow.fsh", FRAGMENT);
        PackException e = assertThrows(PackException.class, () -> load(tmp));
        assertTrue(e.getMessage().contains("shadow.vsh"), e.getMessage());
    }

    @Test
    void enabledFalseSwitchesAProgramOff(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/composite.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shaders.properties", "program.shadow.enabled=false\nprogram.composite.enabled = false\n");
        ShaderPack pack = load(tmp);
        assertNull(pack.shadowProgram());
        assertEquals(java.util.List.of("final"), pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
    }

    @Test
    void theFolderPrefixedFormSwitchesOffTheProgramOfThatFolderOnly(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/dimension.properties", "dimension.world0=minecraft:overworld\ndimension.world-1=minecraft:the_nether\n");
        write(tmp, "shaders/world0/shadow.vsh", VERTEX);
        write(tmp, "shaders/world0/shadow.fsh", FRAGMENT);
        write(tmp, "shaders/shaders.properties", "program.world0/shadow.enabled=false\n");
        assertNull(load(tmp).shadowProgram());

        // The same pack for a dimension with another folder keeps its root shadow program.
        write(tmp, "shaders/world-1/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack nether = ShaderPackLoader.load("p", files, new LoadContext("minecraft:the_nether", Map.of(), Map.of()));
            assertNotNull(nether.shadowProgram());
        }
    }

    @Test
    void theSwitchFollowsTheOptionsThroughConditionals(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/lib/settings.glsl", "#define SHADOW_QUALITY 2 //[-1 0 1 2]\n");
        write(tmp, "shaders/final.fsh", "#include \"/lib/settings.glsl\"\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shaders.properties", "#if SHADOW_QUALITY == -1\nprogram.shadow.enabled=false\n#endif\n");
        assertNotNull(load(tmp).shadowProgram());
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack off = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of("SHADOW_QUALITY", "-1"), Map.of()));
            assertNull(off.shadowProgram());
        }
    }

    @Test
    void anExpressionOfOptionsSwitchesTheProgram(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/lib/settings.glsl", "#define SHADOWS\n//#define POTATO\n");
        write(tmp, "shaders/final.fsh", "#include \"/lib/settings.glsl\"\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shaders.properties", "screen=SHADOWS POTATO\nprogram.shadow.enabled=SHADOWS && !POTATO\n");
        ShaderPack pack = load(tmp);
        assertNotNull(pack.shadowProgram());
        assertTrue(pack.warnings().stream().noneMatch(w -> w.contains("program.shadow.enabled")), pack.warnings().toString());
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack potato = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of("POTATO", "true"), Map.of()));
            assertNull(potato.shadowProgram());
        }
    }

    @Test
    void anExpressionThatCannotBeReadLeavesTheProgramEnabledAndWarns(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/shaders.properties", "program.shadow.enabled=SHADOWS > 1\n");
        ShaderPack pack = load(tmp);
        assertNotNull(pack.shadowProgram());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("program.shadow.enabled") && w.contains("SHADOWS > 1")),
            pack.warnings().toString());
    }

    @Test
    void aPackWhoseOnlyProgramIsSwitchedOffHasNothingToRun(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shaders.properties", "program.final.enabled=false\n");
        assertThrows(PackException.class, () -> load(tmp));
    }
}
