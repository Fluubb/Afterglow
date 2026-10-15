package dev.afterglow.mod;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import dev.afterglow.core.PackCompiler;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import dev.afterglow.core.PackException;
import dev.afterglow.core.UniformLayout;
import dev.afterglow.core.VertexLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** The terrain pipelines as the shadow pass needs them: the pack's shadow program, two colour targets, own depth test. */
final class ShadowVariants implements VariantSource, AutoCloseable {
    /** Nearer to the light wins, whatever depth convention the game's own passes use. */
    private static final DepthStencilState DEPTH = new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true);

    private final GbufferProgram program;
    private final GpuFormat[] formats;
    private final int generation;
    private final boolean zZeroToOne;
    private final Map<RenderPipeline, CompiledRenderPipeline> byOriginal = new IdentityHashMap<>();
    private final Set<CompiledRenderPipeline> quads = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Sodium's pipelines that could not be given the shadow program: they are asked for every frame. */
    private final Set<RenderPipeline> failed = Collections.newSetFromMap(new IdentityHashMap<>());
    private PipelineVariants.PackSource source;
    private ColorTargetState[] states;
    private Identifier sodium;
    private Identifier entity;
    /** Pipelines asked for in the shadow pass that it has nothing for: their draws are left out, and logged once. */
    private final Set<RenderPipeline> skipped = Collections.newSetFromMap(new IdentityHashMap<>());

    ShadowVariants(GbufferProgram program, GpuFormat color0, GpuFormat color1, int generation, boolean zZeroToOne) {
        this.program = program;
        this.formats = new GpuFormat[] {color0, color1};
        this.generation = generation;
        this.zZeroToOne = zZeroToOne;
    }

    /** Compiles every variant up front. A failure is the shadow pass's, not the pack's: the caller decides. */
    void warm() throws PackException {
        String defines = zZeroToOne ? "#define AFTERGLOW_Z_ZERO_TO_ONE\n" : "";
        source = new PipelineVariants.PackSource(PipelineVariants.vanillaSource());
        Identifier plain = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/shadow");
        source.put(plain, PackCompiler.withDefines(program.vertexSource(), defines), program.fragmentSource());
        Identifier fetch = null;
        if (program.quadFetchVertexSource() != null && TerrainData.quadFetchAvailable()) {
            fetch = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/shadow_quads");
            source.put(fetch, PackCompiler.withDefines(program.quadFetchVertexSource(), defines), program.fragmentSource());
        }
        states = new ColorTargetState[2];
        for (int slot = 0; slot < 2; slot++) {
            boolean written = false;
            for (int buffer : program.drawBuffers()) {
                written |= buffer == slot;
            }
            // Slot 0 always exists in the rewritten fragment stage; an unwritten slot keeps what it was cleared to.
            states[slot] = new ColorTargetState(
                written ? PipelineVariants.blendOf(PipelineVariants.blendFor(program, slot), Optional.empty()) : Optional.empty(),
                formats[slot], written ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE);
        }
        for (RenderPipeline original : List.of(RenderPipelines.SOLID_TERRAIN, RenderPipelines.SOLID_TERRAIN_MULTIDRAW,
                RenderPipelines.CUTOUT_TERRAIN, RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW,
                RenderPipelines.TRANSLUCENT_TERRAIN, RenderPipelines.TRANSLUCENT_TERRAIN_MULTIDRAW)) {
            // As for gbuffer programs: only the opaque multi-draw pipelines bind one whole vertex buffer per group.
            boolean useFetch = fetch != null
                && (original == RenderPipelines.SOLID_TERRAIN_MULTIDRAW || original == RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW);
            CompiledRenderPipeline compiled = null;
            if (useFetch) {
                try {
                    compiled = compile(original, fetch, states, true, source);
                    quads.add(compiled);
                } catch (PackException e) {
                    TerrainData.logOnce("Shadow pass: per-quad terrain values are off: " + e.getMessage());
                    fetch = null;
                }
            }
            if (compiled == null) {
                compiled = compile(original, plain, states, false, source);
            }
            byOriginal.put(original, compiled);
        }
    }

    private CompiledRenderPipeline compile(RenderPipeline original, Identifier id, ColorTargetState[] states, boolean withQuads,
                                           PipelineVariants.PackSource source) throws PackException {
        return compile(original, id, states, withQuads, source, RenderStages.terrain(original));
    }

    private CompiledRenderPipeline compile(RenderPipeline original, Identifier id, ColorTargetState[] states, boolean withQuads,
                                           PipelineVariants.PackSource source, dev.afterglow.core.RenderStage stage) throws PackException {
        Map<ShaderType, Identifier> shaders = new EnumMap<>(ShaderType.class);
        Identifier staged = source.staged(id, stage);
        shaders.put(ShaderType.VERTEX, staged);
        shaders.put(ShaderType.FRAGMENT, staged);
        List<BindGroupLayout> layouts = new ArrayList<>(original.getBindGroupLayouts());
        BindGroupLayout.Builder extra = BindGroupLayout.builder();
        if (program.usesUniformBlock()) {
            extra.withUniform(UniformLayout.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
        }
        if (withQuads) {
            extra.withUniform(VertexLayout.TEXEL_BUFFER, UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT);
        }
        List<String> extraSamplers = PipelineVariants.extraSamplers(program);
        for (String sampler : extraSamplers) {
            extra.withUniform(sampler, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        if (program.usesUniformBlock() || withQuads || !extraSamplers.isEmpty()) {
            layouts.add(extra.build());
        }
        // No face culling: a caster's back faces are what stop light from leaking under thin geometry.
        return PipelineVariants.compile(new PipelineVariants.Variant(original, shaders, layouts, states, DEPTH, false),
            source, "shadow for " + original.getLocation());
    }

    @Override
    public CompiledRenderPipeline get(RenderPipeline original) {
        CompiledRenderPipeline compiled = byOriginal.get(original);
        if (compiled == null && source != null && !failed.contains(original) && entityFormat(original)) {
            return entityVariant(original);
        }
        if (compiled == null && source != null && !failed.contains(original) && SodiumPipelines.terrain(original)) {
            // Sodium's pipelines are not known until it binds them. Its vertex carries the per-quad values itself.
            try {
                if (sodium == null) {
                    sodium = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/shadow_sodium");
                    String vertex = program.quadFetchVertexSource() != null ? program.quadFetchVertexSource() : program.vertexSource();
                    source.put(sodium, PackCompiler.withDefines(VertexLayout.forSodium(vertex), zZeroToOne ? "#define AFTERGLOW_Z_ZERO_TO_ONE\n" : ""),
                        VertexLayout.forSodium(program.fragmentSource()));
                }
                compiled = compile(original, sodium, states, false, source);
                byOriginal.put(original, compiled);
            } catch (PackException | RuntimeException e) {
                failed.add(original);
                AfterglowMod.packs().failDuringFrame("the shadow program could not be built for Sodium's terrain: " + e.getMessage(), e);
            }
        }
        return compiled;
    }

    /**
     * True for the game's pipelines that draw the entity vertex: entity, item and block entity models. Not the
     * round shadow under an entity, which would darken the ground beneath it, nor the enchantment glint.
     */
    private static boolean entityFormat(RenderPipeline pipeline) {
        if (pipeline.getVertexFormatBindings().isEmpty()
                || pipeline.getVertexFormatBinding(0) != com.mojang.blaze3d.vertex.DefaultVertexFormat.ENTITY) {
            return false;
        }
        String path = pipeline.getLocation().getPath();
        return !path.contains("entity_shadow") && !path.contains("glint");
    }

    /** The shadow program over the entity vertex, for an entity drawn into the shadow map; null when it cannot be. */
    private CompiledRenderPipeline entityVariant(RenderPipeline original) {
        try {
            if (entity == null) {
                entity = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/shadow_entity");
                source.put(entity, PackCompiler.withDefines(VertexLayout.forEntityShadow(program.vertexSource()),
                    zZeroToOne ? "#define AFTERGLOW_Z_ZERO_TO_ONE\n" : ""), VertexLayout.forEntityShadow(program.fragmentSource()));
            }
            CompiledRenderPipeline compiled = compile(original, entity, states, false, source,
                RenderStages.of(original, dev.afterglow.core.DrawKind.ENTITY));
            byOriginal.put(original, compiled);
            return compiled;
        } catch (PackException | RuntimeException e) {
            failed.add(original);
            AfterglowMod.LOGGER.warn("Shadow pass: {} casts no shadow; the shadow program could not be built for it: {}",
                original.getLocation(), e.getMessage());
            return null;
        }
    }

    /**
     * True when a draw with this pipeline is left out of the shadow pass: a pipeline the pass has no variant of
     * would draw with the game's own shader into the shadow map's targets.
     */
    boolean skips(RenderPipeline original) {
        if (get(original) != null) {
            return false;
        }
        if (skipped.add(original)) {
            AfterglowMod.LOGGER.info("Shadow pass: draws with {} are left out", original.getLocation());
        }
        return true;
    }

    @Override
    public boolean needsQuads(CompiledRenderPipeline pipeline) {
        return quads.contains(pipeline);
    }

    @Override
    public boolean runsPackProgram(CompiledRenderPipeline pipeline) {
        return byOriginal.containsValue(pipeline);
    }

    @Override
    public boolean needsUniforms(CompiledRenderPipeline pipeline) {
        return program.usesUniformBlock() && byOriginal.containsValue(pipeline);
    }

    @Override
    public GbufferProgram extraSamplerProgram(CompiledRenderPipeline pipeline) {
        return !PipelineVariants.extraSamplers(program).isEmpty() && byOriginal.containsValue(pipeline) ? program : null;
    }

    @Override
    public void close() {
        for (CompiledRenderPipeline compiled : byOriginal.values()) {
            if (!compiled.isClosed()) {
                compiled.close();
            }
        }
        byOriginal.clear();
        quads.clear();
    }
}
