package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PatchStoreTest {
    @TempDir
    Path dir;

    private List<String> names(PatchStore store, String pack) {
        return store.list(pack).stream().map(Patch::name).toList();
    }

    @Test
    void savedPatchesAreListedUnderTheirPackInNameOrder() throws IOException {
        PatchStore store = new PatchStore(dir);
        store.save(new Patch("Patch 10", "Dusk.zip", Map.of("A", "1")));
        store.save(new Patch("Patch 2", "Dusk.zip", Map.of("A", "2")));
        store.save(new Patch("night", "Dusk.zip", Map.of()));
        store.save(new Patch("Other", "Dawn.zip", Map.of()));
        assertEquals(List.of("night", "Patch 2", "Patch 10"), names(store, "Dusk.zip"));
        assertEquals(List.of("Other"), names(store, "Dawn.zip"));
        assertEquals(List.of(), names(store, "None.zip"));
        assertEquals(Map.of("A", "2"), store.find("Dusk.zip", "patch 2").values());
        assertTrue(Files.isRegularFile(dir.resolve("Dusk.zip").resolve("Patch 2.txt")));
    }

    @Test
    void savingUnderATakenNameReplacesThatPatch() throws IOException {
        PatchStore store = new PatchStore(dir);
        store.save(new Patch("Night", "Dusk.zip", Map.of("A", "1")));
        store.save(new Patch("NIGHT", "Dusk.zip", Map.of("A", "2")));
        assertEquals(List.of("NIGHT"), names(store, "Dusk.zip"));
        assertEquals(Map.of("A", "2"), store.find("Dusk.zip", "night").values());
    }

    @Test
    void namesThatShareAFileNameKeepTheirOwnFiles() throws IOException {
        PatchStore store = new PatchStore(dir);
        store.save(new Patch("a:b", "Dusk.zip", Map.of()));
        store.save(new Patch("a?b", "Dusk.zip", Map.of()));
        assertEquals(List.of("a:b", "a?b"), names(store, "Dusk.zip"));
    }

    @Test
    void patchesAreRenamedAndDeleted() throws IOException {
        PatchStore store = new PatchStore(dir);
        store.save(new Patch("Night", "Dusk.zip", Map.of("A", "1")));
        store.rename("Dusk.zip", "Night", "Midnight");
        assertEquals(List.of("Midnight"), names(store, "Dusk.zip"));
        assertEquals(Map.of("A", "1"), store.find("Dusk.zip", "Midnight").values());
        assertTrue(store.delete("Dusk.zip", "Midnight"));
        assertFalse(store.delete("Dusk.zip", "Midnight"));
        assertEquals(List.of(), names(store, "Dusk.zip"));
    }

    @Test
    void filesThatAreNotPatchesAreLeftOut() throws IOException {
        Path folder = dir.resolve("Dusk.zip");
        Files.createDirectories(folder);
        Files.writeString(folder.resolve("notes.txt"), "hello");
        Files.writeString(folder.resolve("old.txt"), Patch.HEADER + "\n# name: Old\n# pack: Elsewhere.zip\nA=1\n");
        List<Patch> patches = new PatchStore(dir).list("Dusk.zip");
        // A patch is the pack's whose folder it is in, whatever it says.
        assertEquals(List.of(new Patch("Old", "Dusk.zip", Map.of("A", "1"))), patches);
    }
}
