package dev.afterglow.core;

import java.util.List;

public record ShaderPack(String name, List<ProgramSource> programs) {
    /** vertex is null when the pack has no .vsh for this program. */
    public record ProgramSource(String name, ResolvedSource vertex, ResolvedSource fragment) {}
}
