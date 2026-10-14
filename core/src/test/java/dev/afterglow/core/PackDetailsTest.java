package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackDetailsTest {
    @TempDir
    Path dir;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};

    private Path zip(String name, String... entries) throws IOException {
        Path zip = dir.resolve(name);
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream zipOut = new ZipOutputStream(out)) {
            for (String entry : entries) {
                zipOut.putNextEntry(new ZipEntry(entry));
                zipOut.write(entry.endsWith(".png") ? PNG : new byte[] {'x'});
                zipOut.closeEntry();
            }
        }
        return zip;
    }

    @Test
    void aZipIsAsBigAsItsFileAndAFolderAsAllItsFiles() throws IOException {
        Path zip = zip("a.zip", "shaders/final.fsh");
        assertEquals(Files.size(zip), PackDetails.size(zip));
        Path folder = dir.resolve("b");
        Files.createDirectories(folder.resolve("shaders").resolve("lib"));
        Files.write(folder.resolve("shaders").resolve("final.fsh"), new byte[100]);
        Files.write(folder.resolve("shaders").resolve("lib").resolve("common.glsl"), new byte[23]);
        assertEquals(123, PackDetails.size(folder));
        assertEquals(-1, PackDetails.size(dir.resolve("missing.zip")));
    }

    @Test
    void sizesReadAsAPlayerWouldSayThem() {
        assertEquals("512 B", PackDetails.sizeLabel(512));
        assertEquals("12 KB", PackDetails.sizeLabel(12 * 1024));
        assertEquals("1.5 MB", PackDetails.sizeLabel(1536 * 1024));
        assertEquals("14 MB", PackDetails.sizeLabel(14L * 1024 * 1024 + 300));
        assertEquals("", PackDetails.sizeLabel(-1));
    }

    @Test
    void theThumbnailIsPackPngAtTheRootOrInShaders() throws IOException {
        assertArrayEquals(PNG, PackDetails.thumbnail(zip("root.zip", "pack.png", "shaders/final.fsh")));
        assertArrayEquals(PNG, PackDetails.thumbnail(zip("inner.zip", "shaders/pack.png")));
        assertNull(PackDetails.thumbnail(zip("none.zip", "shaders/final.fsh", "shaders/other.png")));
        Path folder = dir.resolve("folder");
        Files.createDirectories(folder.resolve("shaders"));
        assertNull(PackDetails.thumbnail(folder));
        Files.write(folder.resolve("shaders").resolve("pack.png"), PNG);
        assertArrayEquals(PNG, PackDetails.thumbnail(folder));
        assertNull(PackDetails.thumbnail(dir.resolve("missing.zip")));
    }

    @Test
    void aThumbnailTooLargeToBeOneIsLeftOut() throws IOException {
        Path folder = dir.resolve("big");
        Files.createDirectories(folder.resolve("shaders"));
        Files.write(folder.resolve("pack.png"), new byte[PackDetails.MAX_THUMBNAIL_BYTES + 1]);
        assertNull(PackDetails.thumbnail(folder));
    }

    @Test
    void eachNameKeepsItsOwnOpaqueColours() {
        int[] first = PackDetails.gradient("BSL_v10.1.8.zip");
        assertArrayEquals(first, PackDetails.gradient("BSL_v10.1.8.zip"));
        assertEquals(2, first.length);
        assertEquals(0xFF, first[0] >>> 24);
        assertEquals(0xFF, first[1] >>> 24);
        assertNotEquals(first[0], first[1]);
        assertFalse(java.util.Arrays.equals(first, PackDetails.gradient("ComplementaryReimagined_r5.9.3.zip")));
    }

    private Path zipWith(String name, String entry, String text) throws IOException {
        Path zip = dir.resolve(name);
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream zipOut = new ZipOutputStream(out)) {
            zipOut.putNextEntry(new ZipEntry("shaders/final.fsh"));
            zipOut.closeEntry();
            zipOut.putNextEntry(new ZipEntry(entry));
            zipOut.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zipOut.closeEntry();
        }
        return zip;
    }

    @Test
    void aPackCanGiveItsTitleVersionAndAuthor() throws IOException {
        Path zip = zipWith("a.zip", "pack.properties", "# shown by Afterglow\ntitle = Dusk Shaders\nversion=v2.1\nauthor=Somebody\n");
        assertEquals(new PackDetails.Info("Dusk Shaders", "v2.1", "Somebody"), PackDetails.info(zip));
    }

    @Test
    void theInfoMayBeInTheShadersFolderOrAFolderPack() throws IOException {
        Path zip = zipWith("a.zip", "shaders/pack.properties", "title=Dusk");
        assertEquals(new PackDetails.Info("Dusk", null, null), PackDetails.info(zip));
        Path folder = dir.resolve("b");
        Files.createDirectories(folder.resolve("shaders"));
        Files.writeString(folder.resolve("pack.properties"), "title=Ünïcode Dusk\nauthor=A, B\n", java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(new PackDetails.Info("Ünïcode Dusk", null, "A, B"), PackDetails.info(folder));
    }

    @Test
    void aPackWithoutInfoOrWithBlankInfoHasNone() throws IOException {
        assertEquals(PackDetails.Info.NONE, PackDetails.info(zip("a.zip", "shaders/final.fsh")));
        assertEquals(PackDetails.Info.NONE, PackDetails.info(zipWith("b.zip", "pack.properties", "title=   \nversion=\n")));
        assertEquals(PackDetails.Info.NONE, PackDetails.info(dir.resolve("missing.zip")));
    }

    @Test
    void longOrMultiLineValuesAreCut() throws IOException {
        Path zip = zipWith("a.zip", "pack.properties", "title=" + "x".repeat(200) + "\nauthor=A\\nB\n");
        PackDetails.Info info = PackDetails.info(zip);
        assertEquals(PackDetails.MAX_INFO_LENGTH, info.title().length());
        assertEquals("A B", info.author());
    }
}
