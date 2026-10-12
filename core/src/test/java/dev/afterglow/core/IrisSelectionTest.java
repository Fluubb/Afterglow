package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IrisSelectionTest {
    @TempDir
    Path dir;

    private Path config(String text) throws IOException {
        return Files.writeString(dir.resolve("iris.properties"), text);
    }

    @Test
    void noFileIsNoSelection() {
        assertNull(IrisSelection.read(dir.resolve("iris.properties"), dir));
    }

    @Test
    void thePackAndTheSwitchAreRead() throws IOException {
        Path file = config("#This file stores configuration options for Iris\n#Mon Oct 12 13:17:01 BST 2026\n"
            + "enableShaders=true\nmaxShadowRenderDistance=32\nshaderPack=Some Pack v1.2.zip\n");
        assertEquals(new IrisSelection("Some Pack v1.2.zip", true, Map.of()), IrisSelection.read(file, dir));
    }

    @Test
    void shadersSwitchedOffKeepThePack() throws IOException {
        IrisSelection s = IrisSelection.read(config("enableShaders=false\nshaderPack=Pack.zip\n"), dir);
        assertEquals("Pack.zip", s.pack());
        assertFalse(s.enabled());
    }

    @Test
    void aMissingSwitchMeansOn() throws IOException {
        assertTrue(IrisSelection.read(config("shaderPack=Pack.zip\n"), dir).enabled());
    }

    @Test
    void noPackChosenIsAnEmptyName() throws IOException {
        assertEquals("", IrisSelection.read(config("enableShaders=true\nshaderPack=\n"), dir).pack());
        assertEquals("", IrisSelection.read(config("enableShaders=true\n"), dir).pack());
        // Names Iris uses for "none" and for its built-in pack: neither is a file.
        assertEquals("", IrisSelection.read(config("shaderPack=(off)\n"), dir).pack());
        assertEquals("", IrisSelection.read(config("shaderPack=(internal)\n"), dir).pack());
    }

    @Test
    void thePacksOptionFileIsRead() throws IOException {
        Files.writeString(dir.resolve("Pack.zip.txt"), "#Mon Oct 12 13:17:01 BST 2026\nSHADOW_QUALITY=-1\nWATER_REFLECT=false\n");
        Files.writeString(dir.resolve("Other.zip.txt"), "BLOOM=false\n");
        IrisSelection s = IrisSelection.read(config("shaderPack=Pack.zip\n"), dir);
        assertEquals(Map.of("SHADOW_QUALITY", "-1", "WATER_REFLECT", "false"), s.options());
    }

    @Test
    void aBrokenFileIsNoSelection() throws IOException {
        // A malformed escape is what java.util.Properties refuses.
        assertNull(IrisSelection.read(config("shaderPack=\\u12\n"), dir));
    }

    @Test
    void theStampChangesWhenEitherFileDoes() throws IOException {
        Path file = config("shaderPack=Pack.zip\n");
        long before = IrisSelection.stamp(file, dir, "Pack.zip");
        assertEquals(before, IrisSelection.stamp(file, dir, "Pack.zip"));
        Files.writeString(dir.resolve("Pack.zip.txt"), "A=1\n");
        long withOptions = IrisSelection.stamp(file, dir, "Pack.zip");
        assertNotEquals(before, withOptions);
        Files.setLastModifiedTime(file, java.nio.file.attribute.FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 5000));
        assertNotEquals(withOptions, IrisSelection.stamp(file, dir, "Pack.zip"));
    }

    @Test
    void aChoiceIsWrittenWhereIrisReadsItAndTheOtherLinesAreKept() throws IOException {
        Path file = config("enableShaders=false\nmaxShadowRenderDistance=32\nshaderPack=Old.zip\ncolorSpace=SRGB\n");
        IrisSelection.write(file, "New Pack.zip", true);
        assertEquals(new IrisSelection("New Pack.zip", true, Map.of()), IrisSelection.read(file, dir));
        String text = Files.readString(file);
        assertTrue(text.contains("maxShadowRenderDistance=32"), text);
        assertTrue(text.contains("colorSpace=SRGB"), text);
        IrisSelection.write(file, "", false);
        assertEquals(new IrisSelection("", false, Map.of()), IrisSelection.read(file, dir));
    }

    @Test
    void aChoiceMakesTheFileWhenThereIsNone() throws IOException {
        Path file = dir.resolve("config").resolve("iris.properties");
        IrisSelection.write(file, "Pack.zip", true);
        assertEquals(new IrisSelection("Pack.zip", true, Map.of()), IrisSelection.read(file, dir));
    }

    @Test
    void aFileThatCannotBeReadIsNotWrittenOver() throws IOException {
        Path file = config("shaderPack=\\u12\n");
        assertThrows(IOException.class, () -> IrisSelection.write(file, "Pack.zip", true));
        assertEquals("shaderPack=\\u12\n", Files.readString(file));
    }

    @Test
    void optionChangesAreWrittenWhereIrisReadsThem() throws IOException {
        Path file = config("shaderPack=Pack.zip\n");
        IrisSelection.writeOptions(dir, "Pack.zip", Map.of("SHADOW_QUALITY", "-1", "BLOOM", "false"));
        assertEquals(Map.of("SHADOW_QUALITY", "-1", "BLOOM", "false"), IrisSelection.read(file, dir).options());
        IrisSelection.writeOptions(dir, "Pack.zip", Map.of());
        assertFalse(Files.exists(dir.resolve("Pack.zip.txt")));
        assertEquals(Map.of(), IrisSelection.read(file, dir).options());
        // Nothing to remove is not an error.
        IrisSelection.writeOptions(dir, "Pack.zip", Map.of());
    }

    @Test
    void theBackendTheGameIsSetToStartOn() throws IOException {
        Path options = dir.resolve("options.txt");
        assertFalse(IrisSelection.prefersVulkan(options));
        Files.writeString(options, "version:4790\nfov:0.0\npreferredGraphicsBackend:\"vulkan\"\nlang:en_gb\n");
        assertTrue(IrisSelection.prefersVulkan(options));
        Files.writeString(options, "version:4790\npreferredGraphicsBackend:\"opengl\"\n");
        assertFalse(IrisSelection.prefersVulkan(options));
        Files.writeString(options, "version:4790\n");
        assertFalse(IrisSelection.prefersVulkan(options));
    }
}
