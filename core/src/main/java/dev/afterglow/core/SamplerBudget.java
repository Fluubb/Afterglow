package dev.afterglow.core;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Checks a pack against a renderer that has a fixed number of texture units. */
public final class SamplerBudget {
    /** What the game binds for a geometry draw besides the pack's textures: block atlas, lightmap, terrain vertex buffer. */
    private static final int GAME_UNITS = 3;

    private SamplerBudget() {}

    /** The first program that samples more textures than the renderer has units, described for the player. */
    public static Optional<String> firstOver(CompiledPack pack, int units) {
        List<CompiledProgram> post = new ArrayList<>(pack.deferredPrograms());
        post.addAll(pack.programs());
        post.addAll(pack.beginFragmentPrograms());
        post.addAll(pack.preparePrograms());
        post.addAll(pack.shadowcompFragmentPrograms());
        for (CompiledProgram program : post) {
            if (program.samplers().size() > units) {
                return Optional.of(describe(program.name(), program.samplers().size(), units));
            }
        }
        List<GbufferProgram> geometry = new ArrayList<>(pack.gbufferPrograms());
        if (pack.shadowProgram() != null) {
            geometry.add(pack.shadowProgram());
        }
        for (GbufferProgram program : geometry) {
            long own = program.samplers().stream().filter(s -> !s.equals("Sampler0") && !s.equals("Sampler2")).count();
            if (own + GAME_UNITS > units) {
                return Optional.of(describe(program.programName(), (int) own + GAME_UNITS, units));
            }
        }
        return Optional.empty();
    }

    private static String describe(String program, int needed, int units) {
        return program + " samples " + needed + " textures, and this renderer has " + units + " texture units";
    }
}
