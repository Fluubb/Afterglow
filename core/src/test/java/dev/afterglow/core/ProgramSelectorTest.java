package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProgramSelectorTest {
    @Test
    void picksTheSpecificProgramFirst() {
        Set<String> all = Set.copyOf(ProgramSelector.GBUFFER_NAMES);
        assertEquals(Optional.of("gbuffers_terrain"), ProgramSelector.select(DrawKind.TERRAIN, all));
        assertEquals(Optional.of("gbuffers_entities"), ProgramSelector.select(DrawKind.ENTITY, all));
    }

    @Test
    void fallsBackThroughTheTexturedChain() {
        assertEquals(Optional.of("gbuffers_textured_lit"),
            ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_textured_lit", "gbuffers_basic")));
        assertEquals(Optional.of("gbuffers_textured"),
            ProgramSelector.select(DrawKind.ENTITY, Set.of("gbuffers_textured", "gbuffers_basic")));
        assertEquals(Optional.of("gbuffers_basic"), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_basic")));
    }

    @Test
    void terrainNeverUsesTheEntityProgramAndTheReverse() {
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_entities")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.ENTITY, Set.of("gbuffers_terrain")));
    }

    @Test
    void nothingAvailableMeansVanilla() {
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.ENTITY, Set.of("composite", "final")));
    }
}
