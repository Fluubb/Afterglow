package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PatchTest {
    private static Map<String, String> values(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }

    @Test
    void aPatchIsWrittenAsTextAndReadBack() {
        Patch patch = new Patch("Night Mode", "Dusk.zip", values("SHADOW_QUALITY", "3", "BLOOM", "false"));
        String text = patch.text();
        assertTrue(text.startsWith(Patch.HEADER + "\n"));
        assertTrue(text.contains("\nBLOOM=false\n"));
        assertEquals(patch, Patch.parse(text));
    }

    @Test
    void textThatIsNotAPatchIsNotRead() {
        assertNull(Patch.parse("hello"));
        assertNull(Patch.parse(""));
        assertNull(Patch.parse(null));
        assertNull(Patch.parse("SHADOW_QUALITY=3"));
    }

    @Test
    void readingIsForgiving() {
        Patch patch = Patch.parse("  " + Patch.HEADER + "\r\n# a note\r\n\r\n  A = 1 \r\nnot a line\r\nB=\r\n=2\r\n");
        assertNotNull(patch);
        assertEquals("Patch", patch.name());
        assertEquals("", patch.pack());
        assertEquals(values("A", "1"), patch.values());
    }

    @Test
    void namesAreOneTidyLine() {
        assertEquals("A B", Patch.cleanName("  A\n\tB  "));
        assertEquals("Red", Patch.cleanName("§cRed"));
        assertEquals(Patch.MAX_NAME_LENGTH, Patch.cleanName("x".repeat(100)).length());
        assertEquals("", Patch.cleanName("   "));
    }

    @Test
    void theNextNameIsTheFirstFreeNumber() {
        assertEquals("Patch 0", Patch.nextName(List.of()));
        assertEquals("Patch 1", Patch.nextName(List.of("Patch 0", "Other")));
        assertEquals("Patch 1", Patch.nextName(List.of("patch 0", "Patch 2")));
    }

    @Test
    void aTakenNameGetsANumber() {
        assertEquals("Night", Patch.unique("Night", List.of("Day")));
        assertEquals("Night (2)", Patch.unique("Night", List.of("night")));
        assertEquals("Night (3)", Patch.unique("Night", List.of("Night", "Night (2)")));
    }

    @Test
    void fileNamesAreSafeOnEverySystem() {
        assertEquals("Night Mode", Patch.fileName("Night Mode"));
        assertEquals("a_b_c_d_e_f_g_h_i", Patch.fileName("a<b>c:d\"e/f\\g|h?i"));
        assertEquals("_CON", Patch.fileName("CON"));
        assertEquals("_com1", Patch.fileName("com1"));
        assertEquals("dots", Patch.fileName("dots..."));
        assertEquals("_", Patch.fileName("..."));
    }

    private static final List<PackOptions.Option> OPTIONS = List.of(
        new PackOptions.Option("SHADOW_QUALITY", false, "2", List.of("1", "2", "3"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("BLOOM", true, "true", List.of("true", "false"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("FOG", true, "true", List.of("true", "false"), "shaders/lib/settings.glsl"));

    @Test
    void aPatchIsComparedWithThePacksOptions() {
        Patch.Comparison comparison = Patch.compare(values("BLOOM", "false", "SHADOW_QUALITY", "3", "GONE", "1", "FOG", "true"),
            OPTIONS);
        // In the pack's order; a value at the default changes nothing.
        assertEquals(List.of(new Patch.Change("SHADOW_QUALITY", "2", "3"), new Patch.Change("BLOOM", "true", "false")),
            comparison.changes());
        assertEquals(List.of("GONE"), comparison.missing());
    }

    @Test
    void aValueThePackDoesNotAllowIsMissing() {
        Patch.Comparison comparison = Patch.compare(values("SHADOW_QUALITY", "9"), OPTIONS);
        assertEquals(List.of(), comparison.changes());
        assertEquals(List.of("SHADOW_QUALITY"), comparison.missing());
    }

    @Test
    void whatAPatchSetsIsItsChanges() {
        assertEquals(values("SHADOW_QUALITY", "3"), Patch.settings(values("SHADOW_QUALITY", "3", "FOG", "true", "X", "1"), OPTIONS));
    }
}
