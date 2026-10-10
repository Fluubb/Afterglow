package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class DimensionFoldersTest {
    @Test
    void withoutAFileTheOptiFineDefaultsApply() {
        for (String text : new String[] {null, "", "# nothing\n"}) {
            DimensionFolders d = DimensionFolders.parse(text);
            assertEquals(Optional.of("world0"), d.folderFor("minecraft:overworld"));
            assertEquals(Optional.of("world-1"), d.folderFor("minecraft:the_nether"));
            assertEquals(Optional.of("world1"), d.folderFor("minecraft:the_end"));
            assertEquals(Optional.empty(), d.folderFor("mymod:moon"));
        }
    }

    @Test
    void explicitMappingsAndTheWildcard() {
        DimensionFolders d = DimensionFolders.parse(
            "# comment\r\ndimension.world0 = *\r\ndimension.world-1=minecraft:the_nether mymod:hell\ndimension.world1 =minecraft:the_end\n");
        assertEquals(Optional.of("world-1"), d.folderFor("minecraft:the_nether"));
        assertEquals(Optional.of("world-1"), d.folderFor("mymod:hell"));
        assertEquals(Optional.of("world1"), d.folderFor("minecraft:the_end"));
        assertEquals(Optional.of("world0"), d.folderFor("minecraft:overworld"));
        assertEquals(Optional.of("world0"), d.folderFor("mymod:moon"), "the wildcard catches the rest");
    }

    @Test
    void aFileWithoutAWildcardLeavesOtherDimensionsUnmapped() {
        DimensionFolders d = DimensionFolders.parse("dimension.custom=mymod:moon\n");
        assertEquals(Optional.of("custom"), d.folderFor("mymod:moon"));
        assertEquals(Optional.empty(), d.folderFor("minecraft:overworld"));
    }
}
