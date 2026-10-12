package dev.afterglow.core;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class ProgramSelector {
    /** Every gbuffer program name this slice can load. */
    public static final List<String> GBUFFER_NAMES = List.of(
        "gbuffers_terrain", "gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic", "gbuffers_water",
        "gbuffers_skybasic", "gbuffers_skytextured", "gbuffers_hand",
        "gbuffers_particles", "gbuffers_particles_translucent", "gbuffers_weather", "gbuffers_entities_translucent",
        "gbuffers_block");

    private static final List<String> SHARED = List.of("gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");

    private ProgramSelector() {}

    /** The program written for this kind and nothing else; the shared programs are what a pack falls back on. */
    public static String specific(DrawKind kind) {
        return switch (kind) {
            case TERRAIN -> "gbuffers_terrain";
            case ENTITY -> "gbuffers_entities";
            case TRANSLUCENT_TERRAIN -> "gbuffers_water";
            case SKY_BASIC, SKY_SUNRISE -> "gbuffers_skybasic";
            case SKY_TEXTURED -> "gbuffers_skytextured";
            case HAND -> "gbuffers_hand";
            case PARTICLE -> "gbuffers_particles";
            case TRANSLUCENT_PARTICLE -> "gbuffers_particles_translucent";
            case WEATHER -> "gbuffers_weather";
            case TRANSLUCENT_ENTITY -> "gbuffers_entities_translucent";
            case BLOCK_ENTITY -> "gbuffers_block";
        };
    }

    /** The pack program that draws this kind, or empty when vanilla's shaders should be used. */
    public static Optional<String> select(DrawKind kind, Set<String> available) {
        String specific = specific(kind);
        if (available.contains(specific)) {
            return Optional.of(specific);
        }
        // The sky is unlit: its fallbacks skip the lit program, and an untextured draw can only use the basic one.
        // A translucent form falls back on its opaque form's program before the shared ones.
        List<String> fallbacks = switch (kind) {
            case SKY_BASIC, SKY_SUNRISE -> List.of("gbuffers_basic");
            case SKY_TEXTURED -> List.of("gbuffers_textured", "gbuffers_basic");
            case TRANSLUCENT_PARTICLE -> List.of("gbuffers_particles", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");
            case TRANSLUCENT_ENTITY -> List.of("gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");
            // Without a program of their own, block entities are the entity kind's: there is nothing to fall back on.
            case BLOCK_ENTITY -> List.of();
            default -> SHARED;
        };
        return fallbacks.stream().filter(available::contains).findFirst();
    }
}
