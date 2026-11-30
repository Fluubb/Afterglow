package dev.afterglow.mod;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.afterglow.core.DrawKind;
import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PassStage;
import dev.afterglow.core.RenderStage;
import dev.afterglow.core.UniformLayout;
import dev.afterglow.core.VertexLayout;
import dev.afterglow.mod.mixin.PipelineCacheAccessor;
import dev.afterglow.mod.mixin.RenderSystemAccessor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Builds and serves the variant of each pipeline that is valid inside one stage of the frame: the sky pass, the
 * opaque stage of the main pass, the translucent stage that follows the deferred programs, or the hand pass.
 * Each stage has its own attachments.
 */
public final class PipelineVariants implements VariantSource, AutoCloseable {
    /** A pipeline identical to another except for its colour targets (and, in Task 5, its shaders). */
    static final class Variant extends RenderPipeline {
        Variant(RenderPipeline o, java.util.Map<com.mojang.renderpearl.api.pipeline.ShaderType, net.minecraft.resources.Identifier> shaders,
                java.util.Collection<com.mojang.renderpearl.api.pipeline.BindGroupLayout> layouts, ColorTargetState[] targets) {
            super(o.getLocation(), shaders, o.getShaderDefines(), layouts, targets, o.getDepthStencilState(),
                o.getPolygonMode(), o.isCull(), o.getVertexFormatBindings().toArray(VertexFormat[]::new),
                o.getPrimitiveTopology(), o.pushConstantSize(), o.getSortKey());
        }

        /** As above, with its own depth test and culling: for a pass that does not share the game's depth buffer. */
        Variant(RenderPipeline o, java.util.Map<com.mojang.renderpearl.api.pipeline.ShaderType, net.minecraft.resources.Identifier> shaders,
                java.util.Collection<com.mojang.renderpearl.api.pipeline.BindGroupLayout> layouts, ColorTargetState[] targets,
                com.mojang.renderpearl.api.pipeline.DepthStencilState depth, boolean cull) {
            super(o.getLocation(), shaders, o.getShaderDefines(), layouts, targets, depth,
                o.getPolygonMode(), cull, o.getVertexFormatBindings().toArray(VertexFormat[]::new),
                o.getPrimitiveTopology(), o.pushConstantSize(), o.getSortKey());
        }
    }

    /** Pack sources for the mod's identifiers; vanilla's source for everything else, including #include files. */
    static final class PackSource implements ShaderSource {
        /** Read by the threads that compile in the background while the render thread adds to it. */
        private final Map<String, String> byKey = new java.util.concurrent.ConcurrentHashMap<>();
        private final ShaderSource vanilla;

        PackSource(ShaderSource vanilla) {
            this.vanilla = vanilla;
        }

        void put(Identifier id, String vertex, String fragment) {
            byKey.put(ShaderType.VERTEX.getName() + "|" + id, vertex);
            byKey.put(ShaderType.FRAGMENT.getName() + "|" + id, fragment);
        }

        /** A program's sources with a render stage compiled in; the same identifier when they do not read it. */
        Identifier staged(Identifier id, RenderStage stage) {
            String vertex = byKey.get(ShaderType.VERTEX.getName() + "|" + id);
            String fragment = byKey.get(ShaderType.FRAGMENT.getName() + "|" + id);
            if (vertex == null || fragment == null || !RenderStage.readBy(vertex) && !RenderStage.readBy(fragment)) {
                return id;
            }
            Identifier staged = Identifier.fromNamespaceAndPath(id.getNamespace(), id.getPath() + "_stage" + stage.ordinal());
            if (!byKey.containsKey(ShaderType.VERTEX.getName() + "|" + staged)) {
                put(staged, RenderStage.readBy(vertex) ? stage.defineIn(vertex) : vertex,
                    RenderStage.readBy(fragment) ? stage.defineIn(fragment) : fragment);
            }
            return staged;
        }

        @Override
        public String getShader(Identifier id, ShaderType type) {
            String own = byKey.get(type.getName() + "|" + id);
            return own != null ? own : vanilla.getShader(id, type);
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            return vanilla.getInclude(id);
        }

        @Override
        public void close() {}
    }

    /** -Dafterglow.logPipelines=true logs each pipeline a stage binds, once, with the program that draws it. */
    private static final boolean LOG_PIPELINES = Boolean.getBoolean("afterglow.logPipelines");
    private final Set<RenderPipeline> logged = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<RenderPipeline> loggedBlockEntity = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Marks "no variant: use the original pipeline" in the cache, so the decision is made once. */
    private static final Object NONE = new Object();

    private final CompiledPack pack;
    private final int generation;
    private final GpuFormat[] formats;
    private final PassStage stage;
    private final int[] targets;
    private final Map<RenderPipeline, Object> cache = new IdentityHashMap<>();
    /** The variants of the entity pipelines that the block entity program draws. */
    private final Map<RenderPipeline, Object> blockEntityCache = new IdentityHashMap<>();
    /** The sky variants of a program that reads the render stage, by the part of the sky being drawn. */
    private final Map<RenderStage, Map<RenderPipeline, Object>> skyCaches = new EnumMap<>(RenderStage.class);
    private final Set<GbufferProgram> stageReaders = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<CompiledRenderPipeline> needsUniforms = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Variants whose program samples more than the game's own textures, with that program. */
    private final Map<CompiledRenderPipeline, GbufferProgram> extraSamplerPrograms = new IdentityHashMap<>();
    /** Every variant that runs one of the pack's programs. */
    private final Set<CompiledRenderPipeline> packPrograms = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean loggedLate;
    private final Set<CompiledRenderPipeline> needsQuads = Collections.newSetFromMap(new IdentityHashMap<>());
    private Identifier quadFetchId;
    private final Map<DrawKind, GbufferProgram> programs = new EnumMap<>(DrawKind.class);
    private final Map<DrawKind, Identifier> programIds = new EnumMap<>(DrawKind.class);
    private final Map<DrawKind, Identifier> sodiumIds = new EnumMap<>(DrawKind.class);
    private PackSource packSource;

    /** The format of attachment 0 when the level is drawn into a colour texture of the pack's (see LevelColor), else null. */
    private GpuFormat levelFormat;

    /** Called before warm(): attachment 0 is the level colour texture in this format. */
    void levelFormat(GpuFormat format) {
        this.levelFormat = format;
    }

    PipelineVariants(CompiledPack pack, int generation, GpuFormat[] formats, PassStage stage) {
        this.pack = pack;
        this.generation = generation;
        this.formats = formats;
        this.stage = stage;
        this.targets = pack.targets(stage);
        for (GbufferProgram program : pack.gbufferPrograms()) {
            if (program.kind().stage() == stage) {
                programs.put(program.kind(), program);
                if (RenderStage.readBy(program.vertexSource()) || RenderStage.readBy(program.fragmentSource())) {
                    stageReaders.add(program);
                }
            }
        }
    }

    private String stageName() {
        // The opaque stage keeps the name its identifiers have always had.
        return stage == PassStage.OPAQUE ? "gbuffers" : stage.name().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Compiles variants up front, so no frame pays for them: of every vanilla pipeline for the two stages of the
     * main pass, and of the pipelines the pack draws for the sky and the hand, whose passes bind only a handful.
     */
    void warm() throws PackException {
        packSource = new PackSource(vanillaSource());
        for (GbufferProgram program : programs.values()) {
            Identifier id = Identifier.fromNamespaceAndPath("afterglow",
                "g" + generation + "/" + stageName() + "/" + program.programName() + "_" + program.kind().name().toLowerCase(java.util.Locale.ROOT));
            packSource.put(id, program.vertexSource(), program.fragmentSource());
            programIds.put(program.kind(), id);
            if (program.quadFetchVertexSource() != null && TerrainData.quadFetchAvailable()) {
                quadFetchId = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/" + stageName() + "/"
                    + program.programName() + "_terrain_quads");
                packSource.put(quadFetchId, program.quadFetchVertexSource(), program.fragmentSource());
            }
        }
        long start = System.nanoTime();
        List<RenderPipeline> all = new ArrayList<>();
        for (Field field : RenderPipelines.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == RenderPipeline.class) {
                try {
                    all.add((RenderPipeline) field.get(null));
                } catch (IllegalAccessException e) {
                    // Not readable: compiled on first use if the game ever binds it.
                }
            }
        }
        // Twice over: the first time only starts every compile, on the game's background threads, and the second
        // collects them, so the variants are compiled side by side and still taken in a fixed order.
        started = new HashMap<>();
        recording = true;
        try {
            warmPass(all);
        } catch (PackException | RuntimeException e) {
            // Whatever stopped it stops the second pass too, which reports it.
        } finally {
            recording = false;
        }
        try {
            warmPass(all);
        } finally {
            // A compile the second pass did not ask for after all: let it end, then free it.
            for (CompletableFuture<CompiledRenderPipeline.Pending> unused : started.values()) {
                try {
                    unused.join().finishCompile().close();
                } catch (RuntimeException e) {
                    // It failed, and nothing was waiting for it.
                }
            }
            started = null;
        }
        int count = cache.size() + blockEntityCache.size();
        for (Map<RenderPipeline, Object> part : skyCaches.values()) {
            count += part.size();
        }
        AfterglowMod.LOGGER.info("Compiled {} pipeline variants for the {} stage in {} ms", count,
            stage.name().toLowerCase(java.util.Locale.ROOT), (System.nanoTime() - start) / 1_000_000);
    }

    private void warmPass(List<RenderPipeline> all) throws PackException {
        for (RenderPipeline pipeline : all) {
            if (stage == PassStage.SKY || stage == PassStage.HAND) {
                DrawKind kind = VanillaMapping.kindOf(pipeline, stage);
                if (kind == null || programs.get(kind) == null) {
                    continue;
                }
            }
            if (stage == PassStage.SKY) {
                // Each part of the sky a pipeline draws has a variant of its own when the program reads the stage.
                List<RenderStage> parts = pipeline == RenderPipelines.CELESTIAL ? List.of(RenderStage.SUN, RenderStage.MOON)
                    : pipeline == RenderPipelines.SKY ? List.of(RenderStage.SKY, RenderStage.VOID)
                    : pipeline == RenderPipelines.STARS ? List.of(RenderStage.STARS) : List.of(RenderStage.SUNSET);
                try {
                    for (RenderStage part : parts) {
                        RenderStages.skyPart = part;
                        if (!cacheFor(pipeline).containsKey(pipeline)) {
                            build(pipeline);
                        }
                    }
                } finally {
                    RenderStages.skyPart = null;
                }
                continue;
            }
            build(pipeline);
        }
        if (programs.containsKey(DrawKind.BLOCK_ENTITY)) {
            // The entity pipelines once more, as the block entity program draws them.
            List<RenderPipeline> entityPipelines = new ArrayList<>();
            for (RenderPipeline pipeline : all) {
                if (VanillaMapping.kindOf(pipeline, stage) == DrawKind.ENTITY) {
                    entityPipelines.add(pipeline);
                }
            }
            try {
                EntityMarks.drawing = true;
                for (RenderPipeline pipeline : entityPipelines) {
                    build(pipeline);
                }
            } finally {
                EntityMarks.drawing = false;
            }
        }
    }

    /** Called for every pipeline bind inside the gbuffer pass. Returns null to keep the original. */
    @Override
    public CompiledRenderPipeline get(RenderPipeline original) {
        if (LOG_PIPELINES && (EntityMarks.drawing ? loggedBlockEntity : logged).add(original)) {
            DrawKind kind = kindOf(original);
            AfterglowMod.LOGGER.info("The {} stage binds {}: {}", stage.name().toLowerCase(java.util.Locale.ROOT),
                original.getLocation(), kind == null ? "the game's shader"
                    : programs.get(kind) == null ? kind + ", for which the pack has no program" : kind + " through " + programs.get(kind).programName());
        }
        Map<RenderPipeline, Object> cache = cacheFor(original);
        Object hit = cache.get(original);
        if (hit == null) {
            // Not a vanilla pipeline: another mod's. Or one the sky or hand pass binds that the pack does not draw.
            // Compile once, during this frame.
            if (!loggedLate && stage != PassStage.SKY && stage != PassStage.HAND) {
                loggedLate = true;
                AfterglowMod.LOGGER.info("Compiling a variant for non-vanilla pipeline {} on first use", original.getLocation());
            }
            try {
                build(original);
            } catch (PackException | RuntimeException e) {
                // Keep serving the variants that work: dropping out of gbuffer mode mid-pass would put every
                // later draw of this pass on a single-target pipeline. Only this pipeline falls back, once.
                cache.put(original, NONE);
                AfterglowMod.packs().failDuringFrame("a pipeline variant could not be built: " + e.getMessage(), e);
            }
            hit = cache.get(original);
        }
        return hit == NONE ? null : (CompiledRenderPipeline) hit;
    }

    /**
     * The kind a pipeline draws now: the game's entity pipelines draw block entities too, and a draw known to be
     * a block entity's is the block entity program's when the pack has one.
     */
    private DrawKind kindOf(RenderPipeline original) {
        DrawKind kind = VanillaMapping.kindOf(original, stage);
        if (kind == null) {
            kind = SodiumPipelines.kindOf(original, stage);
        }
        return kind == DrawKind.ENTITY && EntityMarks.drawing && programs.containsKey(DrawKind.BLOCK_ENTITY)
            ? DrawKind.BLOCK_ENTITY : kind;
    }

    /**
     * Where a pipeline's variant is kept: apart for a block entity's draw, and by the part of the sky for a sky
     * program that reads the render stage.
     */
    private Map<RenderPipeline, Object> cacheFor(RenderPipeline original) {
        if (stage == PassStage.OPAQUE && EntityMarks.drawing && kindOf(original) == DrawKind.BLOCK_ENTITY) {
            return blockEntityCache;
        }
        if (stage != PassStage.SKY) {
            return cache;
        }
        DrawKind kind = VanillaMapping.kindOf(original, stage);
        GbufferProgram program = kind == null ? null : programs.get(kind);
        if (program == null || !stageReaders.contains(program)) {
            return cache;
        }
        return skyCaches.computeIfAbsent(RenderStages.of(original, kind), part -> new IdentityHashMap<>());
    }

    @Override
    public boolean needsQuads(CompiledRenderPipeline pipeline) {
        return needsQuads.contains(pipeline);
    }

    /** The program whose extra samplers must be bound when this pipeline is chosen, or null. */
    @Override
    public GbufferProgram extraSamplerProgram(CompiledRenderPipeline pipeline) {
        return extraSamplerPrograms.get(pipeline);
    }

    /** What a gbuffer program samples besides the block atlas and the lightmap, which the game binds itself. */
    static List<String> extraSamplers(GbufferProgram program) {
        List<String> extras = new ArrayList<>();
        for (String sampler : program.samplers()) {
            if (!sampler.equals("Sampler0") && !sampler.equals("Sampler2")) {
                extras.add(sampler);
            }
        }
        return extras;
    }

    @Override
    public boolean needsUniforms(CompiledRenderPipeline pipeline) {
        return needsUniforms.contains(pipeline);
    }

    @Override
    public boolean runsPackProgram(CompiledRenderPipeline pipeline) {
        return packPrograms.contains(pipeline);
    }

    private void build(RenderPipeline original) throws PackException {
        Map<RenderPipeline, Object> cache = cacheFor(original);
        List<ColorTargetState> states = original.getColorTargetStates();
        DrawKind kind = kindOf(original);
        GbufferProgram program = kind == null ? null : programs.get(kind);
        if (states.size() != 1 || (targets.length <= 1 && program == null)) {
            cache.put(original, NONE);
            return;
        }
        ColorTargetState[] variantStates = new ColorTargetState[targets.length];
        for (int slot = 0; slot < targets.length; slot++) {
            boolean written = program == null ? slot == 0 : writes(program, targets[slot]);
            if (slot == 0) {
                // Attachment 0 is the game's main target, or the level colour texture in its place: keep vanilla's
                // blend state, in that attachment's format.
                ColorTargetState base = states.get(0);
                GpuFormat format = levelFormat != null ? levelFormat : base.format();
                variantStates[0] = !written ? new ColorTargetState(base.blendFunction(), format, ColorTargetState.WRITE_NONE)
                    : program == null ? new ColorTargetState(base.blendFunction(), format, base.writeMask())
                    : new ColorTargetState(blendOf(blendFor(program, 0), base.blendFunction()), format, base.writeMask());
            } else if (integer(formats[targets[slot]])) {
                // An integer buffer cannot be blended.
                variantStates[slot] = new ColorTargetState(Optional.empty(), formats[targets[slot]],
                    written ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE);
            } else if (written && stage == PassStage.TRANSLUCENT) {
                // A translucent program's extra buffers blend as the frame does unless the pack says otherwise.
                variantStates[slot] = new ColorTargetState(blendOf(blendFor(program, targets[slot]), states.get(0).blendFunction()),
                    formats[targets[slot]], ColorTargetState.WRITE_ALL);
            } else {
                Optional<BlendFunction> blend = written ? blendOf(blendFor(program, targets[slot]), Optional.empty()) : Optional.empty();
                variantStates[slot] = new ColorTargetState(blend, formats[targets[slot]],
                    written ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE);
            }
        }
        if (program == null) {
            Variant variant = new Variant(original, original.getShaders(), original.getBindGroupLayouts(), variantStates);
            CompiledRenderPipeline plain = compileVariant(variant, vanillaSource(), String.valueOf(original.getLocation()));
            if (!recording) {
                cache.put(original, plain);
            }
            return;
        }
        if (SodiumPipelines.kindOf(original, stage) != null) {
            CompiledRenderPipeline sodium = compileProgram(original, program, sodiumId(program), variantStates, false);
            if (recording) {
                return;
            }
            packPrograms.add(sodium);
            if (program.usesUniformBlock()) {
                needsUniforms.add(sodium);
            }
            if (!extraSamplers(program).isEmpty()) {
                extraSamplerPrograms.put(sodium, program);
            }
            cache.put(original, sodium);
            return;
        }
        // Only the multi-draw pipelines bind one whole vertex buffer per group; the others stay on the fallback.
        boolean quads = quadFetchId != null
            && (original == RenderPipelines.SOLID_TERRAIN_MULTIDRAW || original == RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW
                || original == RenderPipelines.TRANSLUCENT_TERRAIN_MULTIDRAW);
        CompiledRenderPipeline compiled = null;
        if (quads) {
            try {
                compiled = compileProgram(original, program, quadFetchId, variantStates, true);
                if (recording) {
                    return;
                }
                needsQuads.add(compiled);
            } catch (PackException e) {
                // The pack must still load: fall back to the slice 2 terrain program for every terrain pipeline.
                TerrainData.logOnce("Terrain normals, tangents and mid-texture coordinates are off: " + e.getMessage());
                quadFetchId = null;
            }
        }
        if (compiled == null) {
            compiled = compileProgram(original, program, programIds.get(kind), variantStates, false);
        }
        if (recording) {
            return;
        }
        packPrograms.add(compiled);
        if (program.usesUniformBlock()) {
            needsUniforms.add(compiled);
        }
        if (!extraSamplers(program).isEmpty()) {
            extraSamplerPrograms.put(compiled, program);
        }
        cache.put(original, compiled);
    }

    /**
     * The identifier of a terrain program's sources as they read Sodium's vertex, which carries the normal, the
     * tangent and the middle of the texture itself: made the first time one of Sodium's pipelines is bound.
     */
    private Identifier sodiumId(GbufferProgram program) {
        return sodiumIds.computeIfAbsent(program.kind(), kind -> {
            Identifier own = programIds.get(kind);
            Identifier id = Identifier.fromNamespaceAndPath(own.getNamespace(), own.getPath() + "_sodium");
            String vertex = program.quadFetchVertexSource() != null ? program.quadFetchVertexSource() : program.vertexSource();
            packSource.put(id, VertexLayout.forSodium(vertex), VertexLayout.forSodium(program.fragmentSource()));
            return id;
        });
    }

    private CompiledRenderPipeline compileProgram(RenderPipeline original, GbufferProgram program, Identifier id,
                                                  ColorTargetState[] states, boolean quads) throws PackException {
        Map<ShaderType, Identifier> shaders = new EnumMap<>(ShaderType.class);
        Identifier staged = packSource.staged(id, RenderStages.of(original, program.kind()));
        shaders.put(ShaderType.VERTEX, staged);
        shaders.put(ShaderType.FRAGMENT, staged);
        List<BindGroupLayout> layouts = new ArrayList<>(original.getBindGroupLayouts());
        BindGroupLayout.Builder extra = BindGroupLayout.builder();
        if (program.usesUniformBlock()) {
            extra.withUniform(UniformLayout.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
        }
        if (quads) {
            extra.withUniform(VertexLayout.TEXEL_BUFFER, UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT);
        }
        List<String> extraSamplers = extraSamplers(program);
        for (String sampler : extraSamplers) {
            extra.withUniform(sampler, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        if (program.usesUniformBlock() || quads || !extraSamplers.isEmpty()) {
            layouts.add(extra.build());
        }
        return compileVariant(new Variant(original, shaders, layouts, states), packSource,
            program.programName() + " for " + original.getLocation());
    }

    /** The pack's blend setting for one colour buffer a program writes, or KEEP_BLEND. */
    static dev.afterglow.core.GeometryStates.Blend blendFor(GbufferProgram program, int buffer) {
        int[] drawBuffers = program.drawBuffers();
        for (int i = 0; i < drawBuffers.length; i++) {
            if (drawBuffers[i] == buffer) {
                return program.blends().get(i);
            }
        }
        return dev.afterglow.core.PackCompiler.KEEP_BLEND;
    }

    /** The blend state for one written attachment: the pack's when it set one, else what the game's pipeline has. */
    /** True for an integer colour buffer format (Noble's RGBA32UI): never blended, sampled nearest. */
    static boolean integer(GpuFormat format) {
        return format != null && (format.name().endsWith("_UINT") || format.name().endsWith("_SINT"));
    }

    static Optional<BlendFunction> blendOf(dev.afterglow.core.GeometryStates.Blend setting, Optional<BlendFunction> vanilla) {
        if (setting == dev.afterglow.core.PackCompiler.KEEP_BLEND) {
            return vanilla;
        }
        if (setting.off()) {
            return Optional.empty();
        }
        return Optional.of(new BlendFunction(BlendFactor.valueOf(setting.srcColor()), BlendFactor.valueOf(setting.dstColor()),
            BlendFactor.valueOf(setting.srcAlpha()), BlendFactor.valueOf(setting.dstAlpha())));
    }

    private static boolean writes(GbufferProgram program, int buffer) {
        for (int written : program.drawBuffers()) {
            if (written == buffer) {
                return true;
            }
        }
        return false;
    }

    static ShaderSource vanillaSource() {
        PipelineCache current = RenderSystemAccessor.afterglow$current();
        PipelineCache cache = current != null ? current : RenderSystemAccessor.afterglow$fallback();
        return ((PipelineCacheAccessor) cache).afterglow$shaderSource();
    }

    /** While true, compiles are started and nothing is kept: see warm(). */
    private boolean recording;
    /** The compiles the recording pass started, by what was being compiled. */
    private Map<String, CompletableFuture<CompiledRenderPipeline.Pending>> started;

    /** As compile, taking a compile the recording pass started for the same variant when there is one. */
    private CompiledRenderPipeline compileVariant(RenderPipeline pipeline, ShaderSource source, String name) throws PackException {
        if (started == null) {
            return compile(pipeline, source, name);
        }
        String key = name + "|" + pipeline.getShaders() + "|" + pipeline.getBindGroupLayouts().size() + "|"
            + pipeline.getColorTargetStates().size();
        if (recording) {
            started.computeIfAbsent(key,
                k -> RenderSystem.getDevice().compilePipeline(pipeline, source, net.minecraft.util.Util.backgroundExecutor()));
            return null;
        }
        CompletableFuture<CompiledRenderPipeline.Pending> future = started.remove(key);
        return future == null ? compile(pipeline, source, name) : finish(future, name);
    }

    static CompiledRenderPipeline compile(RenderPipeline pipeline, ShaderSource source, String name) throws PackException {
        return finish(RenderSystem.getDevice().compilePipeline(pipeline, source, Runnable::run), name);
    }

    private static CompiledRenderPipeline finish(CompletableFuture<CompiledRenderPipeline.Pending> future, String name)
            throws PackException {
        CompiledRenderPipeline compiled;
        try {
            compiled = future.join().finishCompile();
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
        for (Map<RenderPipeline, Object> part : skyCaches.values()) {
            for (Object value : part.values()) {
                if (value instanceof CompiledRenderPipeline compiled && !compiled.isClosed()) {
                    compiled.close();
                }
            }
        }
        skyCaches.clear();
        for (Object value : blockEntityCache.values()) {
            if (value instanceof CompiledRenderPipeline compiled && !compiled.isClosed()) {
                compiled.close();
            }
        }
        blockEntityCache.clear();
        needsUniforms.clear();
        needsQuads.clear();
        packPrograms.clear();
    }
}
