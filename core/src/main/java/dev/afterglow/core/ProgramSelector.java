package dev.afterglow.core;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class ProgramSelector {
    /** Every gbuffer program name this slice can load. */
    public static final List<String> GBUFFER_NAMES = List.of(
        "gbuffers_terrain", "gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic", "gbuffers_water");

    private static final List<String> SHARED = List.of("gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");

    private ProgramSelector() {}

    /** The pack program that draws this kind, or empty when vanilla's shaders should be used. */
    public static Optional<String> select(DrawKind kind, Set<String> available) {
        String specific = switch (kind) {
            case TERRAIN -> "gbuffers_terrain";
            case ENTITY -> "gbuffers_entities";
            case TRANSLUCENT_TERRAIN -> "gbuffers_water";
        };
        if (available.contains(specific)) {
            return Optional.of(specific);
        }
        return SHARED.stream().filter(available::contains).findFirst();
    }
}
