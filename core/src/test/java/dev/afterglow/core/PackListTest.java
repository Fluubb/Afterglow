package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackListTest {
    @TempDir
    Path dir;

    @Test
    void aMissingFolderHasNoPacks() {
        assertEquals(List.of(), PackList.find(dir.resolve("shaderpacks")));
    }

    @Test
    void zipsAndPackFoldersAreListedInOrderAndNothingElse() throws IOException {
        Files.writeString(dir.resolve("beta.zip"), "");
        Files.writeString(dir.resolve("Alpha.ZIP"), "");
        Files.writeString(dir.resolve("beta.zip.txt"), "A=1\n");
        Files.writeString(dir.resolve("notes.md"), "");
        Files.createDirectories(dir.resolve("cello").resolve("shaders"));
        Files.createDirectories(dir.resolve("not a pack").resolve("textures"));
        assertEquals(List.of("Alpha.ZIP", "beta.zip", "cello"), PackList.find(dir));
    }
}
