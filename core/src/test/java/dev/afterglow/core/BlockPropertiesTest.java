package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class BlockPropertiesTest {
    static int id(BlockProperties p, String name) {
        return p.idFor("minecraft", name, Map.of());
    }

    @Test
    void plainNamesUseTheMinecraftNamespace() {
        BlockProperties p = BlockProperties.parse("block.10001=grass fern\nblock.10002 = minecraft:oak_leaves\n");
        assertEquals(10001, id(p, "grass"));
        assertEquals(10001, id(p, "fern"));
        assertEquals(10002, id(p, "oak_leaves"));
        assertEquals(0, id(p, "stone"));
        assertFalse(p.isEmpty());
    }

    @Test
    void otherNamespacesAreKeptApart() {
        BlockProperties p = BlockProperties.parse("block.7=mymod:lamp\n");
        assertEquals(7, p.idFor("mymod", "lamp", Map.of()));
        assertEquals(0, p.idFor("minecraft", "lamp", Map.of()));
    }

    @Test
    void stateConditionsMustAllHold() {
        BlockProperties p = BlockProperties.parse(
            "block.20=tall_grass:half=upper\nblock.21=minecraft:tall_grass:half=lower\nblock.22=mymod:door:half=upper:open=true\n");
        assertEquals(20, p.idFor("minecraft", "tall_grass", Map.of("half", "upper")));
        assertEquals(21, p.idFor("minecraft", "tall_grass", Map.of("half", "lower")));
        assertEquals(0, p.idFor("minecraft", "tall_grass", Map.of()));
        assertEquals(22, p.idFor("mymod", "door", Map.of("half", "upper", "open", "true", "facing", "north")));
        assertEquals(0, p.idFor("mymod", "door", Map.of("half", "upper", "open", "false")));
    }

    @Test
    void firstMatchingEntryInFileOrderWins() {
        BlockProperties p = BlockProperties.parse("block.5=tall_grass:half=upper\nblock.6=tall_grass\nblock.7=tall_grass stone\n");
        assertEquals(5, p.idFor("minecraft", "tall_grass", Map.of("half", "upper")));
        assertEquals(6, p.idFor("minecraft", "tall_grass", Map.of("half", "lower")));
        assertEquals(7, id(p, "stone"));
    }

    @Test
    void continuationLinesCommentsAndBlankLines() {
        BlockProperties p = BlockProperties.parse(
            "# waving plants\n\nblock.31=grass \\\n   fern \\\n   dandelion\n   ! another comment\nblock.32=stone\n");
        assertEquals(31, id(p, "dandelion"));
        assertEquals(31, id(p, "fern"));
        assertEquals(32, id(p, "stone"));
        assertTrue(p.warnings().isEmpty(), p.warnings().toString());
    }

    @Test
    void windowsLineEndingsTabsAndTrailingSpaces() {
        BlockProperties p = BlockProperties.parse("block.40\t=\tgrass\tfern  \r\nblock.41=stone \\  \r\n  dirt\r\n");
        assertEquals(40, id(p, "fern"));
        assertEquals(41, id(p, "dirt"));
        assertTrue(p.warnings().isEmpty(), p.warnings().toString());
    }

    @Test
    void preprocessorLinesThatReachTheParserAreReported() {
        // The loader evaluates conditionals before parsing; anything left over is a warning, not silence.
        BlockProperties p = BlockProperties.parse("#ifdef WAVING\nblock.50=grass\n#endif\n");
        assertEquals(50, id(p, "grass"));
        assertEquals(2, p.warnings().size(), p.warnings().toString());
    }

    @Test
    void badLinesBecomeWarningsWithLineNumbers() {
        BlockProperties p = BlockProperties.parse("block.abc=grass\nblock.70000=stone\nnonsense\nblock.8=dirt\nblock.9=oak_log:axis=\n");
        assertEquals(8, id(p, "dirt"));
        assertEquals(0, id(p, "grass"));
        assertEquals(0, id(p, "stone"));
        assertEquals(4, p.warnings().size(), p.warnings().toString());
        assertTrue(p.warnings().get(0).startsWith("block.properties:1:"));
        assertTrue(p.warnings().get(1).contains("70000"));
        assertTrue(p.warnings().get(3).startsWith("block.properties:5:"));
    }

    @Test
    void otherPropertyKeysAreIgnoredSilently() {
        BlockProperties p = BlockProperties.parse("layer.translucent=glass\nblock.3=stone\n");
        assertEquals(3, id(p, "stone"));
        assertTrue(p.warnings().isEmpty());
    }

    @Test
    void emptyInputIsEmpty() {
        assertTrue(BlockProperties.parse("").isEmpty());
        assertTrue(BlockProperties.parse("# nothing\n").isEmpty());
        assertTrue(BlockProperties.EMPTY.isEmpty());
        assertEquals(0, id(BlockProperties.EMPTY, "stone"));
    }
}
