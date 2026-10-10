package dev.afterglow.mod;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackException;
import dev.afterglow.mod.mixin.PipelineCacheAccessor;
import dev.afterglow.mod.mixin.RenderSystemAccessor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.renderer.RenderPipelines;

/** Builds and serves the variant of each pipeline that is valid inside the gbuffer pass. */
public final class PipelineVariants implements AutoCloseable {
    /** A pipeline identical to another except for its colour targets (and, in Task 5, its shaders). */
    static final class Variant extends RenderPipeline {
        Variant(RenderPipeline o, java.util.Map<com.mojang.renderpearl.api.pipeline.ShaderType, net.minecraft.resources.Identifier> shaders,
                java.util.Collection<com.mojang.renderpearl.api.pipeline.BindGroupLayout> layouts, ColorTargetState[] targets) {
            super(o.getLocation(), shaders, o.getShaderDefines(), layouts, targets, o.getDepthStencilState(),
                o.getPolygonMode(), o.isCull(), o.getVertexFormatBindings().toArray(VertexFormat[]::new),
                o.getPrimitiveTopology(), o.pushConstantSize(), o.getSortKey());
        }
    }

    /** Marks "no variant: use the original pipeline" in the cache, so the decision is made once. */
    private static final Object NONE = new Object();

    private final CompiledPack pack;
    private final int generation;
    private final GpuFormat[] formats;
    private final Map<RenderPipeline, Object> cache = new IdentityHashMap<>();
    private final Set<CompiledRenderPipeline> needsUniforms = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean loggedLate;

    PipelineVariants(CompiledPack pack, int generation, GpuFormat[] formats) {
        this.pack = pack;
        this.generation = generation;
        this.formats = formats;
    }

    /** Compiles a variant of every vanilla pipeline up front, so no frame pays for it. */
    void warm() throws PackException {
        long start = System.nanoTime();
        for (Field field : RenderPipelines.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == RenderPipeline.class) {
                RenderPipeline pipeline;
                try {
                    pipeline = (RenderPipeline) field.get(null);
                } catch (IllegalAccessException e) {
                    continue;
                }
                build(pipeline);
            }
        }
        AfterglowMod.LOGGER.info("Compiled {} pipeline variants in {} ms", cache.size(), (System.nanoTime() - start) / 1_000_000);
    }

    /** Called for every pipeline bind inside the gbuffer pass. Returns null to keep the original. */
    public CompiledRenderPipeline get(RenderPipeline original) {
        Object hit = cache.get(original);
        if (hit == null) {
            // Not a vanilla pipeline: another mod's. Compile once, during this frame.
            if (!loggedLate) {
                loggedLate = true;
                AfterglowMod.LOGGER.info("Compiling a variant for non-vanilla pipeline {} on first use", original.getLocation());
            }
            try {
                build(original);
            } catch (PackException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
            hit = cache.get(original);
        }
        return hit == NONE ? null : (CompiledRenderPipeline) hit;
    }

    public boolean needsUniforms(CompiledRenderPipeline pipeline) {
        return needsUniforms.contains(pipeline);
    }

    private void build(RenderPipeline original) throws PackException {
        List<ColorTargetState> states = original.getColorTargetStates();
        int[] targets = pack.gbufferTargets();
        if (states.size() != 1 || targets.length <= 1) {
            // Depth-only and multi-target pipelines, and packs that only use the main target here, need no variant.
            cache.put(original, NONE);
            return;
        }
        ColorTargetState[] variantStates = new ColorTargetState[targets.length];
        variantStates[0] = states.get(0);
        for (int slot = 1; slot < targets.length; slot++) {
            variantStates[slot] = new ColorTargetState(Optional.empty(), formats[targets[slot]], ColorTargetState.WRITE_NONE);
        }
        Variant variant = new Variant(original, original.getShaders(), original.getBindGroupLayouts(), variantStates);
        cache.put(original, compile(variant, vanillaSource(), String.valueOf(original.getLocation())));
    }

    static ShaderSource vanillaSource() {
        PipelineCache current = RenderSystemAccessor.afterglow$current();
        PipelineCache cache = current != null ? current : RenderSystemAccessor.afterglow$fallback();
        return ((PipelineCacheAccessor) cache).afterglow$shaderSource();
    }

    static CompiledRenderPipeline compile(RenderPipeline pipeline, ShaderSource source, String name) throws PackException {
        CompiledRenderPipeline compiled;
        try {
            compiled = RenderSystem.getDevice().compilePipeline(pipeline, source, Runnable::run).join().finishCompile();
        } catch (RuntimeException e) {
            Throwable root = e;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            throw new PackException("the game could not compile a variant of '" + name + "': " + root.getMessage(), null, 0);
        }
        if (compiled == null || compiled.isClosed()) {
            throw new PackException("the game could not compile a variant of '" + name + "'", null, 0);
        }
        return compiled;
    }

    @Override
    public void close() {
        for (Object value : cache.values()) {
            if (value instanceof CompiledRenderPipeline compiled && !compiled.isClosed()) {
                compiled.close();
            }
        }
        cache.clear();
        needsUniforms.clear();
    }
}
