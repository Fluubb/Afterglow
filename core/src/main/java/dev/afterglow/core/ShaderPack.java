package dev.afterglow.core;

import java.util.List;

public record ShaderPack(String name, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms,
                         String blockProperties) {
    /** vertex is null when a composite or final program has no .vsh. Gbuffer programs always have both. */
    public record ProgramSource(String name, ResolvedSource vertex, ResolvedSource fragment) {}
}
