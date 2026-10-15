package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.PackCompiler.GbufferProgram;

/** The pipelines that replace the game's while one of the pack's geometry passes is open. */
public interface VariantSource {
    /** The replacement for a pipeline, or null to keep the original. Never throws. */
    CompiledRenderPipeline get(RenderPipeline original);

    boolean needsQuads(CompiledRenderPipeline pipeline);

    boolean needsUniforms(CompiledRenderPipeline pipeline);

    /** True for a pipeline that runs one of the pack's programs (not a plain copy of the game's). */
    boolean runsPackProgram(CompiledRenderPipeline pipeline);

    /** The program whose extra samplers must be bound when this pipeline is chosen, or null. */
    GbufferProgram extraSamplerProgram(CompiledRenderPipeline pipeline);
}
