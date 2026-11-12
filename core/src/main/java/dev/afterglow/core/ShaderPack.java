package dev.afterglow.core;

import java.util.List;
import java.util.Map;

/**
 * A pack as read for one dimension: live code only, with the player's option overrides applied.
 * deferredPrograms run after opaque geometry; programs are the composites and final, run at the end of the level.
 * textures are the pack's own noise and stage textures from shaders.properties.
 * shadowProgram is the pack's shadow program, or null.
 * geometryStates are the blend and alphaTest lines of shaders.properties.
 * settings are the clouds, sun and moon lines of shaders.properties.
 * customUniforms are its uniform and variable lines.
 * entityIds are the IDs of entity.properties.
 * macros are the standard macros the sources were evaluated with; the compiler hands them to the game too.
 * computePrograms are the shadowcomp programs, in run order; empty unless custom images are available.
 * images are the pack's image.NAME lines; empty unless the standard macros have IRIS_FEATURE_CUSTOM_IMAGES.
 * beginPrograms are the begin programs, run at the start of every frame whether or not there is a shadow pass, in
 * run order; empty unless custom images are available.
 * passComputePrograms are the compute programs run just before a deferred or composite pass, keyed by that pass's
 * name (deferred1_a and deferred1_b under deferred1), each list in letter order; empty unless custom images are
 * available. Only passes whose fragment program is loaded have an entry. A prepare pass's list may begin with the
 * unlettered program (prepare1 before prepare1_a).
 * preparePrograms run at the start of the frame, before the sky; beginFragmentPrograms run just before them.
 * shadowcompFragmentPrograms are the full-screen programs run on the shadow map after the shadow pass; empty when
 * the pack has no shadow program.
 * setupPrograms are compute programs run once after the pack is loaded; empty unless custom images are available.
 */
public record ShaderPack(String name, List<ProgramSource> deferredPrograms, List<ProgramSource> programs,
                         List<ProgramSource> gbufferPrograms, String blockProperties, PackOptions options,
                         Map<String, String> acceptedOverrides, Map<String, String> macros, List<String> warnings,
                         String folder, PackTextures textures, ProgramSource shadowProgram,
                         GeometryStates geometryStates, PackSettings settings, CustomUniforms customUniforms,
                         EntityIds entityIds, List<ComputeSource> computePrograms,
                         ImageDirectives images, NativePasses nativePasses, List<ComputeSource> beginPrograms,
                         Map<String, List<ComputeSource>> passComputePrograms,
                         List<ProgramSource> preparePrograms, List<ProgramSource> beginFragmentPrograms,
                         List<ProgramSource> shadowcompFragmentPrograms, List<ComputeSource> setupPrograms) {
    /** vertex is null when a composite or final program has no .vsh. Gbuffer programs always have both. */
    public record ProgramSource(String name, ResolvedSource vertex, ResolvedSource fragment) {}

    /** A compute program's one source. */
    public record ComputeSource(String name, ResolvedSource source) {}
}
