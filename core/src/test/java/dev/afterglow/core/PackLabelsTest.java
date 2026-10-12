package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackLabelsTest {
    @Test
    void optionsValuesAndCommentsAreRead() {
        PackLabels labels = PackLabels.parse("# a comment\r\noption.SHADOW_QUALITY=Shadow Quality\n"
            + "value.SHADOW_QUALITY.-1 = Off\nvalue.SHADOW_QUALITY.2=§eHigh§r\n"
            + "option.SHADOW_QUALITY.comment=How sharp shadows are.\nscreen.LIGHTING=Lighting\nnonsense\n");
        assertEquals("Shadow Quality", labels.option("SHADOW_QUALITY"));
        assertEquals("Off", labels.value("SHADOW_QUALITY", "-1"));
        assertEquals("High", labels.value("SHADOW_QUALITY", "2"));
        assertEquals("How sharp shadows are.", labels.comment("SHADOW_QUALITY"));
    }

    @Test
    void whatHasNoLineKeepsItsOwnName() {
        PackLabels labels = PackLabels.parse("option.A=Alpha\nvalue.A.1=\n");
        assertEquals("B", labels.option("B"));
        assertEquals("1", labels.value("A", "1"));
        assertEquals("3", labels.value("A", "3"));
        assertEquals("", labels.comment("A"));
        assertEquals("X", PackLabels.NONE.option("X"));
    }

    @Test
    void theFileIsFoundWhateverItsCase(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("shaders").resolve("lang"));
        Files.writeString(dir.resolve("shaders").resolve("lang").resolve("en_US.lang"), "option.BLOOM=Bloom\n");
        try (PackFiles files = PackFiles.open(dir)) {
            assertEquals("Bloom", PackLabels.read(files).option("BLOOM"));
        }
        Path bare = Files.createDirectories(dir.resolve("bare").resolve("shaders")).getParent();
        try (PackFiles files = PackFiles.open(bare)) {
            assertEquals("BLOOM", PackLabels.read(files).option("BLOOM"));
        }
    }
}
