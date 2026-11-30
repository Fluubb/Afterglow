package dev.afterglow.mod;

import dev.afterglow.core.PackCompiler.GbufferProgram;
import net.minecraft.world.level.LightLayer;
import net.minecraft.client.renderer.fog.FogData;
import java.io.IOException;
import dev.afterglow.core.PackTextures;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.core.BufferFormat;
import dev.afterglow.core.DepthConvention;
import dev.afterglow.core.FrameClock;
import dev.afterglow.core.FrameInputs;
import dev.afterglow.core.FrameState;
import dev.afterglow.core.FrameStates;
import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import dev.afterglow.core.PackException;
import dev.afterglow.core.SamplerNames;
import dev.afterglow.core.UniformLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.lwjgl.system.MemoryStack;

public final class PassRunner implements AutoCloseable {
    private static final int TEXTURE_USAGE = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
        | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
    private static final Vector4f ZERO = new Vector4f(0f, 0f, 0f, 0f);
    private static final Optional<Vector4fc> CLEAR_ZERO = Optional.of(ZERO);
    private static final Supplier<String> PROGRAM_LABEL = () -> "afterglow program";

    static final String SCREEN_VERTEX = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        layout(location = 0) out vec2 texCoord;
        void main() {
            vec2 uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
            gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
            texCoord = uv;
        }
        """;
    static final String BLIT_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D InSampler;
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;
        void main() {
            fragColor = texture(InSampler, texCoord);
        }
        """;
    private static final String DEPTH_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D InSampler;
        layout(std140) uniform DepthConfig {
            float Scale;
            float Offset;
        };
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;
        void main() {
            fragColor = vec4(texture(InSampler, texCoord).r * Scale + Offset);
        }
        """;

    /** Hands our generated GLSL to the game's shader compiler. */
    private static final class Sources implements ShaderSource {
        private final Map<String, String> byKey = new HashMap<>();

        void put(Identifier id, String vertex, String fragment) {
            byKey.put(key(id, ShaderType.VERTEX), vertex);
            byKey.put(key(id, ShaderType.FRAGMENT), fragment);
        }

        private static String key(Identifier id, ShaderType type) {
            return type.getName() + "|" + id;
        }

        @Override
        public String getShader(Identifier id, ShaderType type) {
            return byKey.get(key(id, type));
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            // Pack includes are expanded before the game sees the source.
            return CachedIncludeSource.createError("Afterglow shaders have no includes: " + id);
        }

        @Override
        public void close() {}
    }

    private final GpuDevice device = RenderSystem.getDevice();
    /** The window's own target: the pack's final program writes it. Made inside a scaled level, it asks RenderScale. */
    private final RenderTarget windowTarget = RenderScale.active() ? RenderScale.window()
        : Minecraft.getInstance().gameRenderer.mainRenderTarget();

    /** The target the level is drawn into: the scaled one while RenderScale is active, else the window's. */
    private RenderTarget levelTarget() {
        return RenderScale.active() ? RenderScale.target() : windowTarget;
    }

    /** Whether something of the pack wrote the window's target this frame. */
    private boolean wroteWindow;
    private final CompiledPack pack;
    private final int generation;
    private final Sources sources = new Sources();
    private final List<CompiledRenderPipeline> compiledPipelines = new ArrayList<>();

    private final GpuFormat[] formats = new GpuFormat[SamplerNames.COLOR_BUFFERS];
    private final boolean[] used = new boolean[SamplerNames.COLOR_BUFFERS];
    private final GpuTexture[] front = new GpuTexture[SamplerNames.COLOR_BUFFERS];
    private final GpuTexture[] back = new GpuTexture[SamplerNames.COLOR_BUFFERS];
    private final GpuTextureView[] frontView = new GpuTextureView[SamplerNames.COLOR_BUFFERS];
    private final GpuTextureView[] backView = new GpuTextureView[SamplerNames.COLOR_BUFFERS];
    private GpuTexture depthCopy;
    private GpuTextureView depthCopyView;
    private GpuTexture depthPre;
    private GpuTextureView depthPreView;
    /** True from the deferred run to the end of the frame: depthPre then holds the scene without translucents. */
    private boolean depthPreValid;
    /** depthCopy and depthPre with the hand's depth merged in: what depthtex0 and depthtex1 read once the hand is drawn. */
    private GpuTexture depthWithHand;
    private GpuTextureView depthWithHandView;
    private GpuTexture depthPreWithHand;
    private GpuTextureView depthPreWithHandView;
    private boolean handDepthValid;
    private CompiledRenderPipeline handDepthPipeline;
    private GpuTextureView noiseView;
    /** Stage name -> colour buffer -> the pack texture that programs of that stage read instead of the buffer. */
    private final Map<String, Map<Integer, GpuTextureView>> stageTextures = new HashMap<>();
    private final List<AutoCloseable> packTextureResources = new ArrayList<>();
    private final List<CompiledRenderPipeline> deferredPipelines = new ArrayList<>();
    /** The pipelines of the pack's begin and prepare fragment programs, run at the start of the frame, in order. */
    private final List<CompiledRenderPipeline> beginFragmentPipelines = new ArrayList<>();
    private final List<CompiledRenderPipeline> preparePipelines = new ArrayList<>();
    /** The pipelines of the pack's fragment shadowcomp programs; empty without a shadow pass. */
    private final List<CompiledRenderPipeline> shadowcompPipelines = new ArrayList<>();
    private ShadowPass shadowPass;
    /** The pack's own images on Vulkan (image.NAME), or null. Made before any pipeline, which may declare them. */
    private dev.afterglow.mod.vulkan.PackImages images;
    /** The pack's shadowcomp programs on Vulkan, run after the shadow pass, or null. */
    private dev.afterglow.mod.vulkan.ComputePrograms compute;
    /** The pack's begin programs on Vulkan, run at the start of every frame, shadow pass or not; or null. */
    private dev.afterglow.mod.vulkan.ComputePrograms beginCompute;
    /** The pack's setup programs on Vulkan, run once after loading and again when its images are made again; or null. */
    private dev.afterglow.mod.vulkan.ComputePrograms setupCompute;
    private boolean setupPending;
    /** True when this frame's image clears, block volume and begin programs have run already, in beginFrame. */
    private boolean frameStartDone;
    /** The compute programs run just before a prepare, deferred or composite pass, by that pass's name; empty without images. */
    private final Map<String, dev.afterglow.mod.vulkan.ComputePrograms> passCompute = new HashMap<>();
    /** Fills the pack's block volume from the level, when it asks for one and its images run; or null. */
    private BlockVolumeFiller blockVolume;
    private String shadowFailure;
    /** The built-in compute passes the pack asked for (afterglow.pass.bloom, .exposure), run just before final; or null. */
    private dev.afterglow.mod.vulkan.passes.SpirvPasses nativePasses;
    /** The frame block the native passes read (PassFrame), written with the frame's uniforms; or null. */
    private GpuBuffer passFrame;
    private String nativePassFailure;
    private boolean nativePassFailureNew;
    /** TAAU's pass, when the pack asked for it and it could be made; null otherwise. */
    private TaauPass taau;
    private String taauFailure;
    private boolean taauFailureNew;
    /** True once TAAU has drawn this frame; final then reads its output. */
    private boolean taauResolved;
    /** The frame state before this frame's, for TAAU's reprojection. */
    private FrameState stateBefore;
    /** The uniform block for final while TAAU runs: viewWidth and viewHeight are the window's. */
    private GpuBuffer finalUniforms;
    private GpuTexture white;
    private GpuTextureView whiteView;
    /** What `normals` reads: a normal map of a flat surface, as a resource pack without normal maps gives. */
    private GpuTexture flatNormal;
    private GpuTextureView flatNormalView;
    private static final Vector4f FLAT_NORMAL = new Vector4f(0.5f, 0.5f, 1f, 1f);
    private static final Vector4f ONE = new Vector4f(1f, 1f, 1f, 1f);
    private GpuTexture black;
    private GpuTextureView blackView;
    private GpuBuffer depthConfig;
    private GpuBuffer uniforms;
    private GpuFormat mainFormat;
    private CompiledRenderPipeline blitToBuffer0;
    private CompiledRenderPipeline blitToMain;
    private CompiledRenderPipeline depthPipeline;
    private final List<CompiledRenderPipeline> programPipelines = new ArrayList<>();
    private int width;
    private int height;

    private long lastFrameNanos = System.nanoTime();
    private final FrameClock clock = new FrameClock();
    /** -Dafterglow.weatherLog=true: every 120 frames, log the built-in pack's day of weather and the air's memory. */
    private static final boolean WEATHER_LOG = Boolean.getBoolean("afterglow.weatherLog");
    private int frameCounter;
    private FrameState currentState;
    private FrameState previousState;
    private PipelineVariants variants;
    /** The variants of every stage the pack draws in; the opaque stage always has an entry. */
    private final Map<dev.afterglow.core.PassStage, PipelineVariants> stageVariants = new java.util.EnumMap<>(dev.afterglow.core.PassStage.class);
    private boolean buffersReady;
    private boolean buffer0IsMain;
    private final List<GpuTextureView> targetScratch = new ArrayList<>(8);

    /**
     * Mipmaps, for the buffers a program asks to read with them: a copy of the buffer with every smaller level,
     * made just before such a program runs and kept until the buffer is written again.
     */
    private final boolean[] mipmapped = new boolean[SamplerNames.COLOR_BUFFERS];
    private final GpuTexture[] mipChain = new GpuTexture[SamplerNames.COLOR_BUFFERS];
    private final GpuTextureView[] mipChainView = new GpuTextureView[SamplerNames.COLOR_BUFFERS];
    private final GpuTextureView[][] mipLevelViews = new GpuTextureView[SamplerNames.COLOR_BUFFERS][];
    private final boolean[] mipValid = new boolean[SamplerNames.COLOR_BUFFERS];
    private final CompiledRenderPipeline[] mipBlit = new CompiledRenderPipeline[SamplerNames.COLOR_BUFFERS];
    /** The buffers each program reads with mipmaps, by program. */
    private final Map<CompiledProgram, int[]> programMips = new java.util.IdentityHashMap<>();
    /** Those of the program being drawn. */
    private int[] currentMips = NO_MIPS;
    private static final int[] NO_MIPS = new int[0];

    private PassRunner(CompiledPack pack, int generation) {
        this.pack = pack;
        this.generation = generation;
    }

    /** The pack's live options, in CustomUniforms.liveNames order; null until set, then the loaded values are used. */
    private volatile double[] live;

    void setLive(double[] values) {
        live = values;
    }

    static PassRunner create(CompiledPack pack, int generation) throws PackException {
        PassRunner runner = new PassRunner(pack, generation);
        try {
            runner.init();
        } catch (PackException | RuntimeException e) {
            // Nothing half-built may outlive a failed load.
            runner.close();
            throw e;
        }
        for (CompiledProgram program : runner.allPostPrograms()) {
            for (String sampler : program.samplers()) {
                int slot = SamplerNames.resolve(sampler);
                if (runner.pack.textures().custom().containsKey(sampler)) {
                    continue;
                }
                if (slot == SamplerNames.UNSUPPORTED || (slot == SamplerNames.NOISE && runner.noiseView == null)) {
                    AfterglowMod.LOGGER.warn("Program {} samples {}, which Afterglow does not provide{}; it reads as black",
                        program.name(), sampler, slot == SamplerNames.NOISE ? " because the pack has no usable texture.noise" : " yet");
                }
            }
        }
        return runner;
    }

    private List<CompiledProgram> allPostPrograms() {
        List<CompiledProgram> all = new ArrayList<>(pack.deferredPrograms());
        all.addAll(pack.programs());
        all.addAll(pack.beginFragmentPrograms());
        all.addAll(pack.preparePrograms());
        return all;
    }

    dev.afterglow.core.PackSettings settings() {
        return pack.settings();
    }

    public boolean hasDeferred() {
        return !pack.deferredPrograms().isEmpty();
    }

    /** The game's OpenGL renderer tracks this many texture units and fails badly past them; Vulkan has no such limit. */
    private static final int OPENGL_TEXTURE_UNITS = 12;

    private void init() throws PackException {
        if (device.getDeviceInfo().backendName().toLowerCase(java.util.Locale.ROOT).contains("opengl")) {
            Optional<String> over = dev.afterglow.core.SamplerBudget.firstOver(pack, OPENGL_TEXTURE_UNITS);
            if (over.isPresent()) {
                throw new PackException(over.get() + "; use the Vulkan renderer, or switch off pack options until it fits "
                    + "(config/afterglow-options.txt lists them)", null, 0);
            }
        }
        mainFormat = windowTarget.getColorTexture().getFormat();

        used[0] = true;
        for (int i = 0; i < SamplerNames.COLOR_BUFFERS; i++) {
            BufferFormat declared = pack.formats().get(i);
            formats[i] = declared == null ? GpuFormat.RGBA8_UNORM : GpuFormat.valueOf(declared.name());
        }
        for (CompiledProgram program : allPostPrograms()) {
            for (int buffer : program.drawBuffers()) {
                used[buffer] = true;
            }
            for (String sampler : program.samplers()) {
                int buffer = SamplerNames.resolve(sampler);
                if (buffer >= 0) {
                    used[buffer] = true;
                }
            }
        }

        // The fragment shadowcomp programs write shadow colour targets, not these buffers; what they read must exist.
        for (CompiledProgram program : pack.shadowcompFragmentPrograms()) {
            for (String sampler : program.samplers()) {
                int buffer = SamplerNames.resolve(sampler);
                if (buffer >= 0) {
                    used[buffer] = true;
                }
            }
        }

        // A colour buffer a gbuffer program reads must exist even when nothing else touches it.
        for (GbufferProgram program : pack.gbufferPrograms()) {
            for (String sampler : program.samplers()) {
                int buffer = SamplerNames.resolve(sampler);
                if (buffer >= 0) {
                    used[buffer] = true;
                }
            }
        }
        black = device.createTexture("afterglow black", TEXTURE_USAGE, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        blackView = device.createTextureView(black);
        device.createCommandEncoder().clearColorTexture(black, ZERO);
        flatNormal = device.createTexture("afterglow flat normal", TEXTURE_USAGE, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        flatNormalView = device.createTextureView(flatNormal);
        device.createCommandEncoder().clearColorTexture(flatNormal, FLAT_NORMAL);
        white = device.createTexture("afterglow white", TEXTURE_USAGE, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        whiteView = device.createTextureView(white);
        device.createCommandEncoder().clearColorTexture(white, ONE);
        depthConfig = device.createBuffer(() -> "afterglow depth config",
            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16L);
        uniforms = device.createBuffer(() -> "afterglow uniforms",
            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) UniformLayout.STANDARD.size());
        if (pack.nativePasses().taau() && !NO_TAAU) {
            try {
                taau = new TaauPass(device, (name, fragment, samplers, blocks, target) ->
                    buildPipeline(name, SCREEN_VERTEX, fragment, samplers, blocks, target));
                finalUniforms = device.createBuffer(() -> "afterglow final uniforms",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) UniformLayout.STANDARD.size());
            } catch (PackException | RuntimeException e) {
                taauOff(e);
            }
        }

        if (!pack.images().images().isEmpty() || !pack.images().buffers().isEmpty()) {
            images = new dev.afterglow.mod.vulkan.PackImages(pack.images());
            images.activate();
            images.allocate(Math.max(1, levelTarget().width), Math.max(1, levelTarget().height));
        }

        blitToBuffer0 = buildPipeline("internal/blit_buffer", SCREEN_VERTEX, BLIT_FRAGMENT,
            List.of("InSampler"), List.of(), formats[0]);
        blitToMain = buildPipeline("internal/blit_main", SCREEN_VERTEX, BLIT_FRAGMENT,
            List.of("InSampler"), List.of(), mainFormat);
        depthPipeline = buildPipeline("internal/depth", SCREEN_VERTEX, DEPTH_FRAGMENT,
            List.of("InSampler"), List.of("DepthConfig"), GpuFormat.R32_FLOAT);
        handDepthPipeline = buildPipeline("internal/hand_depth", SCREEN_VERTEX, dev.afterglow.core.HandDepth.MERGE_FRAGMENT,
            List.of("WorldSampler", "HandSampler"), List.of("DepthConfig"), GpuFormat.R32_FLOAT);

        for (CompiledProgram program : pack.deferredPrograms()) {
            deferredPipelines.add(buildProgramPipeline(program));
            noteMipmaps(program);
        }
        for (CompiledProgram program : pack.programs()) {
            programPipelines.add(buildProgramPipeline(program));
            noteMipmaps(program);
        }
        for (CompiledProgram program : pack.beginFragmentPrograms()) {
            beginFragmentPipelines.add(buildProgramPipeline(program));
            noteMipmaps(program);
        }
        for (CompiledProgram program : pack.preparePrograms()) {
            preparePipelines.add(buildProgramPipeline(program));
            noteMipmaps(program);
        }
        Map<GpuFormat, CompiledRenderPipeline> blits = new HashMap<>();
        for (int buffer = 0; buffer < SamplerNames.COLOR_BUFFERS; buffer++) {
            if (mipmapped[buffer]) {
                GpuFormat format = formats[buffer];
                CompiledRenderPipeline blit = blits.get(format);
                if (blit == null) {
                    blit = buildPipeline("internal/mip_" + format.name().toLowerCase(java.util.Locale.ROOT), SCREEN_VERTEX,
                        BLIT_FRAGMENT, List.of("InSampler"), List.of(), format);
                    blits.put(format, blit);
                }
                mipBlit[buffer] = blit;
            }
        }
        uploadPackTextures();
        if (pack.shadowProgram() != null) {
            try {
                shadowPass = new ShadowPass(this, device, pack.shadowProgram(), pack.shadow(), generation);
            } catch (PackException | RuntimeException e) {
                // The pack still runs; what it reads from the shadow map is "fully lit".
                shadowFailure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        }
        if (shadowPass != null && !pack.shadowcompFragmentPrograms().isEmpty()) {
            try {
                shadowPass.enableComposites(device);
                for (CompiledProgram program : pack.shadowcompFragmentPrograms()) {
                    GpuFormat[] targets = new GpuFormat[program.drawBuffers().length];
                    for (int i = 0; i < targets.length; i++) {
                        targets[i] = shadowPass.colorFormat(program.drawBuffers()[i]);
                    }
                    List<String> blocks = program.usesUniformBlock() ? List.of(UniformLayout.BLOCK_NAME) : List.of();
                    shadowcompPipelines.add(buildPipeline("shadowcomp/" + program.name(), program.vertexSource(),
                        program.fragmentSource(), program.samplers(), blocks, targets));
                }
            } catch (PackException | RuntimeException e) {
                // The shadow pass still runs; its map is read as the shadow program left it.
                shadowcompPipelines.clear();
                AfterglowMod.LOGGER.warn("The pack's fragment shadowcomp programs are not run: {}",
                    e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            }
        }
        if (shadowPass != null && images != null && !pack.computePrograms().isEmpty()) {
            compute = dev.afterglow.mod.vulkan.ComputePrograms.create(pack.computePrograms(), images);
        }
        if (images != null && !pack.beginPrograms().isEmpty()) {
            beginCompute = dev.afterglow.mod.vulkan.ComputePrograms.create(pack.beginPrograms(), images);
        }
        if (images != null && !pack.setupPrograms().isEmpty()) {
            setupCompute = dev.afterglow.mod.vulkan.ComputePrograms.create(pack.setupPrograms(), images);
            setupPending = true;
        }
        if (images != null) {
            for (Map.Entry<String, List<dev.afterglow.core.PackCompiler.ComputeProgram>> pass
                    : pack.passComputePrograms().entrySet()) {
                passCompute.put(pass.getKey(), dev.afterglow.mod.vulkan.ComputePrograms.create(pass.getValue(), images));
            }
        }
        if (images != null && !pack.nativePasses().passes().isEmpty()) {
            createNativePasses();
        }
        if (images != null && pack.nativePasses().blockVolume().isPresent()) {
            dev.afterglow.core.NativePasses.BlockVolumeRequest request = pack.nativePasses().blockVolume().get();
            pack.images().images().stream().filter(i -> i.name().equals(request.cellsImage())).findFirst()
                .ifPresent(cells -> blockVolume = new BlockVolumeFiller(request, cells.size(0, 0)));
        }
        variants = new PipelineVariants(pack, generation, formats, dev.afterglow.core.PassStage.OPAQUE);
        stageVariants.put(dev.afterglow.core.PassStage.OPAQUE, variants);
        levelColor = hasGbuffers() && pack.formats().containsKey(0) && formats[0] != mainFormat;
        if (levelColor && NO_LEVEL_COLOR) {
            levelColor = false;
            AfterglowMod.LOGGER.warn("Pack asks for colortex0 as {}, but gbuffer programs draw into the game's {} target "
                + "(-Dafterglow.noLevelColor); values outside that format are lost until the first composite program", formats[0], mainFormat);
        } else if (levelColor) {
            AfterglowMod.LOGGER.info("The level is drawn in colortex0's format, {}, in place of the game's {} target", formats[0], mainFormat);
            variants.levelFormat(formats[0]);
        }
        if (hasGbuffers()) {
            for (int buffer : pack.gbufferTargets()) {
                used[buffer] = true;
            }
            variants.warm();
        }
        for (dev.afterglow.core.PassStage stage : List.of(dev.afterglow.core.PassStage.SKY,
                dev.afterglow.core.PassStage.TRANSLUCENT, dev.afterglow.core.PassStage.HAND)) {
            if (!hasStage(stage)) {
                continue;
            }
            for (int buffer : pack.targets(stage)) {
                used[buffer] = true;
            }
            PipelineVariants staged = new PipelineVariants(pack, generation, formats, stage);
            if (levelColor) {
                staged.levelFormat(formats[0]);
            }
            stageVariants.put(stage, staged);
            staged.warm();
        }
    }

    /** True when the pack has a program drawn in that stage. */
    public boolean hasStage(dev.afterglow.core.PassStage stage) {
        return pack.targets(stage).length > 0;
    }

    /** True when the pack has a program for translucent terrain, drawn in the second stage of the main pass. */
    public boolean hasTranslucentStage() {
        return hasStage(dev.afterglow.core.PassStage.TRANSLUCENT);
    }

    /** The variants for the stage that is open; a stage the pack has no program for keeps the game's pipelines. */
    public VariantSource variants(dev.afterglow.core.PassStage stage) {
        return stageVariants.get(stage);
    }

    private CompiledRenderPipeline buildProgramPipeline(CompiledProgram program) throws PackException {
        GpuFormat[] targets = new GpuFormat[program.drawBuffers().length];
        for (int i = 0; i < targets.length; i++) {
            targets[i] = program.isFinal() ? mainFormat : formats[program.drawBuffers()[i]];
        }
        List<String> blocks = program.usesUniformBlock() ? List.of(UniformLayout.BLOCK_NAME) : List.of();
        return buildPipeline("program/" + program.name(), program.vertexSource(), program.fragmentSource(),
            program.samplers(), blocks, targets);
    }

    /** Decodes and uploads the pack's own textures. One that cannot be decoded is a warning and reads as black. */
    private void uploadPackTextures() {
        PackTextures textures = pack.textures();
        if (textures.noise() != null) {
            noiseView = upload(textures.noise());
        }
        for (String stage : List.of("gbuffers", "deferred", "composite", "prepare", "begin")) {
            for (Map.Entry<Integer, PackTextures.Texture> entry : textures.forStage(stage).entrySet()) {
                GpuTextureView view = upload(entry.getValue());
                if (view != null) {
                    stageTextures.computeIfAbsent(stage, k -> new HashMap<>()).put(entry.getKey(), view);
                }
            }
        }
        for (PackTextures.CustomTexture custom : textures.custom().values()) {
            if (custom.png() != null) {
                GpuTextureView view = upload(custom.png());
                if (view != null) {
                    customViews.put(custom.name(), view);
                }
                continue;
            }
            Identifier location = Identifier.tryParse(custom.gameLocation());
            if (location == null) {
                AfterglowMod.LOGGER.warn("customTexture.{} names {}, which is not a texture location; it reads as black",
                    custom.name(), custom.gameLocation());
                continue;
            }
            // Loaded here, outside any render pass: a texture the game has not loaded yet is uploaded when first
            // asked for, which cannot happen once a pass is open. One the game does not have becomes its missing
            // texture.
            try {
                Minecraft.getInstance().getTextureManager().getTexture(location);
                customLocations.put(custom.name(), location);
            } catch (RuntimeException e) {
                AfterglowMod.LOGGER.warn("customTexture.{} names {}, which could not be loaded; it reads as black",
                    custom.name(), location, e);
            }
        }
    }

    /** The pack's custom textures made from its own files, by name. */
    private final Map<String, GpuTextureView> customViews = new HashMap<>();
    /** The game's textures the pack's custom textures name, loaded when the pack was; looked up again when bound. */
    private final Map<String, Identifier> customLocations = new HashMap<>();

    /**
     * What a sampler reads when its name is one of the pack's custom textures (customTexture.NAME): the pack's file,
     * or the game's texture at that location as it is now, such as the block atlas. Null when the name is not one.
     */
    private dev.afterglow.mod.vulkan.ComputePrograms.Texture customTexture(String sampler) {
        PackTextures.CustomTexture custom = pack.textures().custom().get(sampler);
        if (custom == null) {
            return null;
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        if (custom.png() != null) {
            GpuTextureView view = customViews.get(sampler);
            return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(view != null ? view : blackView,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
        }
        Identifier location = customLocations.get(sampler);
        if (location == null) {
            return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(blackView, nearest);
        }
        GpuTextureView view = Minecraft.getInstance().getTextureManager().getTexture(location).getTextureView();
        return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(view != null ? view : blackView, nearest);
    }

    private GpuTextureView upload(PackTextures.Texture source) {
        try (NativeImage image = NativeImage.read(source.png())) {
            GpuTexture texture = device.createTexture("afterglow " + source.path(),
                GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM,
                image.getWidth(), image.getHeight(), 1, 1);
            packTextureResources.add(texture);
            device.createCommandEncoder().writeToTexture(texture, image);
            GpuTextureView view = device.createTextureView(texture);
            packTextureResources.add(view);
            return view;
        } catch (IOException | RuntimeException e) {
            AfterglowMod.LOGGER.warn("Pack texture {} could not be read; it reads as black", source.path(), e);
            return null;
        }
    }

    /** True when the pack runs with its own images on Vulkan. */
    public boolean hasPackImages() {
        return images != null;
    }

    public boolean hasShadows() {
        return shadowPass != null;
    }

    /** True when renderShadows has anything to do: a shadow pass, or begin programs. */
    public boolean hasWorkBeforeMainPass() {
        return shadowPass != null || beginCompute != null || blockVolume != null;
    }

    /** Where the camera is this frame, in full precision: another renderer's terrain is placed from it. */
    private double cameraX;
    private double cameraY;
    private double cameraZ;

    /** Called as the game submits the frame's features: entities for the shadow pass are prepared then. */
    void prepareEntityShadows(net.minecraft.client.renderer.LevelRenderer level,
                              net.minecraft.client.renderer.state.level.LevelRenderState levelState) {
        if (shadowPass != null && currentState != null && !NO_SHADOW_PASS) {
            shadowPass.prepareEntities(level, levelState, currentState, pack.settings());
        }
    }

    /** Called just before the game opens its main pass. */
    void renderShadows(net.minecraft.client.renderer.LevelRenderer level, CommandEncoder encoder) {
        if (currentState != null && !frameStartDone) {
            frameStart();
        }
        if (shadowPass != null && currentState != null && !NO_SHADOW_PASS) {
            if (timer != null) {
                timer.begin("shadow");
            }
            shadowPass.render(level, encoder, currentState, cameraX, cameraY, cameraZ);
            if (timer != null) {
                timer.end("shadow");
            }
            if (compute != null) {
                if (timer != null) {
                    timer.begin("shadowcomp");
                }
                compute.dispatch(uniforms, this::computeTexture, width, height);
                if (timer != null) {
                    timer.end("shadowcomp");
                }
            }
            runShadowNativePasses();
            if (!shadowcompPipelines.isEmpty() && shadowPass.drawn()) {
                timeBegin("shadowcomp_f");
                runShadowComposites(encoder);
                timeEnd("shadowcomp_f");
            }
        }
    }

    /**
     * Once a frame, shadow pass or not: the images a pack clears, the block volume, then its begin compute programs.
     * Just before the main pass opens; for a pack with begin or prepare fragment programs, in beginFrame instead,
     * so that those programs come after it.
     */
    private void frameStart() {
        if (images != null) {
            images.clearForFrame();
        }
        if (blockVolume != null) {
            if (timer != null) {
                timer.begin("blockVolume");
            }
            blockVolume.fill(images, net.minecraft.client.Minecraft.getInstance().level, cameraX, cameraY, cameraZ);
            if (timer != null) {
                timer.end("blockVolume");
            }
        }
        if (beginCompute != null) {
            if (timer != null) {
                timer.begin("begin");
            }
            beginCompute.dispatch(uniforms, this::computeTexture, width, height);
            if (timer != null) {
                timer.end("begin");
            }
        }
    }

    /**
     * The pack's fragment shadowcomp programs: each draws over the whole shadow map into the spare copy of the
     * shadow colour targets it writes, reading the current ones, and the copies then change places.
     */
    private void runShadowComposites(CommandEncoder encoder) {
        List<CompiledProgram> programs = pack.shadowcompFragmentPrograms();
        for (int p = 0; p < programs.size(); p++) {
            CompiledProgram program = programs.get(p);
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(PROGRAM_LABEL);
            for (int target : program.drawBuffers()) {
                descriptor.withColorAttachment(shadowPass.backView(target));
            }
            try (RenderPass pass = encoder.createRenderPass(descriptor.build())) {
                pass.setPipeline(shadowcompPipelines.get(p));
                if (program.usesUniformBlock()) {
                    pass.setUniform(UniformLayout.BLOCK_NAME, uniforms);
                }
                bindSamplers(pass, program, Map.of(), false);
                pass.draw(3, 1, 0, 0);
            }
            for (int target : program.drawBuffers()) {
                shadowPass.flip(target);
            }
        }
    }

    /**
     * -Dafterglow.noShadowPass=true: the shadow map is never drawn and reads as fully lit. For comparing a pack
     * with and without its shadows, and for a machine the shadow pass is too slow on.
     */
    private static final boolean NO_SHADOW_PASS = Boolean.getBoolean("afterglow.noShadowPass");

    /**
     * -Dafterglow.noComposites=true: the composite and final programs are not run, so the screen shows the frame as
     * the gbuffer, deferred and translucent programs left it. For finding out which stage a wrong picture comes from.
     */
    private static final boolean NO_COMPOSITES = Boolean.getBoolean("afterglow.noComposites");
    /**
     * The built-in passes the pack asked for, on the game's Vulkan device. A pass that cannot be made is left off
     * and the pack screen says why; the pack runs on without it, reading its output image as empty.
     */
    private void createNativePasses() {
        com.mojang.renderpearl.backend.vulkan.VulkanDevice vulkan = dev.afterglow.mod.vulkan.VulkanExtras.device();
        if (vulkan == null) {
            return;
        }
        java.util.Set<String> caps = dev.afterglow.mod.vulkan.passes.DeviceCaps.read(vulkan.vkDevice().getPhysicalDevice());
        if (!nativeCapsLogged) {
            nativeCapsLogged = true;
            AfterglowMod.LOGGER.info("Native passes: the device has {}", caps.isEmpty() ? "no optional capabilities" : caps);
        }
        dev.afterglow.mod.vulkan.passes.PassDevice passDevice = new dev.afterglow.mod.vulkan.passes.PassDevice(
            vulkan.vkDevice(), vulkan.vma(), dev.afterglow.mod.vulkan.VulkanExtras::destroyLater, caps);
        dev.afterglow.mod.vulkan.PackImages packImages = images;
        dev.afterglow.mod.vulkan.passes.PassOutputs outputs = new dev.afterglow.mod.vulkan.passes.PassOutputs() {
            @Override
            public long image(String name) {
                return packImages.vkImage(name);
            }

            @Override
            public long view(String name) {
                return packImages.vkImageView(name);
            }

            @Override
            public int[] size(String name) {
                return packImages.size(name);
            }
        };
        try {
            int modulesBefore = dev.afterglow.mod.vulkan.passes.SpirvPasses.modulesMade();
            nativePasses = dev.afterglow.mod.vulkan.passes.SpirvPasses.create(passDevice, PassRunner::readPassAsset,
                pack.nativePasses().passes(), outputs, (request, host, out) -> switch (request.name()) {
                    case dev.afterglow.core.PassCatalog.BLOOM ->
                        new dev.afterglow.mod.vulkan.passes.BloomPass(request, host, out);
                    case dev.afterglow.core.PassCatalog.EXPOSURE ->
                        new dev.afterglow.mod.vulkan.passes.ExposurePass(request, host, out, AfterglowMod.LOGGER::info);
                    case dev.afterglow.core.PassCatalog.CLOUD_GROUND ->
                        new dev.afterglow.mod.vulkan.passes.CloudGroundPass(request, host, out);
                    case dev.afterglow.core.PassCatalog.CLOUD_MARCH ->
                        new dev.afterglow.mod.vulkan.passes.CloudMarchPass(request, host, out);
                    default -> throw new PackException("Afterglow has no pass called " + request.name(), null, 0);
                });
            passFrame = device.createBuffer(() -> "afterglow pass frame",
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) dev.afterglow.core.PassFrame.SIZE);
            nativePasses.allocate(dev.afterglow.mod.vulkan.VulkanExtras.commandBuffer(), Math.max(1, levelTarget().width),
                Math.max(1, levelTarget().height));
            // A pass asked for before a program the pack does not have would never run: it is off, and says why.
            java.util.Set<String> fullScreen = new java.util.HashSet<>();
            pack.deferredPrograms().forEach(program -> fullScreen.add(program.name()));
            pack.programs().forEach(program -> fullScreen.add(program.name()));
            for (String before : nativePasses.programsBefore()) {
                if (!fullScreen.contains(before)) {
                    nativePasses.offBefore(before, dev.afterglow.mod.vulkan.VulkanExtras.commandBuffer(),
                        "the pack has no program " + before);
                }
            }
            AfterglowMod.LOGGER.info("Native passes: made the pipelines of {} ({} shader modules made, {} since the game started)",
                nativePasses.running(), dev.afterglow.mod.vulkan.passes.SpirvPasses.modulesMade() - modulesBefore,
                dev.afterglow.mod.vulkan.passes.SpirvPasses.modulesMade());
            noteNativePassFailures();
            java.util.List<String> running = nativePasses.running();
            passesNotMade = pack.nativePasses().passes().stream().map(dev.afterglow.core.NativePasses.PassRequest::name)
                .filter(name -> !running.contains(name)).toList();
        } catch (PackException | RuntimeException e) {
            nativePassFailure = "The native passes are off: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            nativePassFailureNew = true;
            AfterglowMod.LOGGER.warn("{}", nativePassFailure, e);
            if (nativePasses != null) {
                nativePasses.close();
                nativePasses = null;
            }
            passesNotMade = pack.nativePasses().passes().stream().map(dev.afterglow.core.NativePasses.PassRequest::name)
                .toList();
        }
    }

    /**
     * The native passes the pack asked for that could not be made when it was loaded (the device, a missing program):
     * its programs were compiled with their macros defined, so PackManager loads it again with them refused.
     */
    private java.util.List<String> passesNotMade = java.util.List.of();

    java.util.List<String> passesNotMade() {
        return passesNotMade;
    }

    /** The native passes running (bloom, exposure, …), for the F3 screen. */
    java.util.List<String> passesRunning() {
        return nativePasses == null ? java.util.List.of() : nativePasses.running();
    }

    /** Why the native passes that are off are off, or null. */
    String nativePassFailure() {
        return nativePassFailure;
    }

    private static boolean nativeCapsLogged;

    /** A built pass file from the mod's own resources (assets/afterglow/passes), or null when it has none. */
    private static byte[] readPassAsset(String path) throws java.io.IOException {
        java.nio.file.Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("afterglow")
            .flatMap(mod -> mod.findPath("assets/afterglow/passes/" + path)).orElse(null);
        return file == null || !java.nio.file.Files.isRegularFile(file) ? null : java.nio.file.Files.readAllBytes(file);
    }

    private void noteNativePassFailures() {
        java.util.List<String> fresh = nativePasses == null ? java.util.List.of() : nativePasses.takeNewFailures();
        if (!fresh.isEmpty()) {
            nativePassFailure = String.join("; ", nativePasses.failures());
            nativePassFailureNew = true;
            fresh.forEach(failure -> AfterglowMod.LOGGER.warn("{}", failure));
        }
    }

    /** A native pass failure since this was last asked, for the chat line and the pack screen; null when none. */
    String takeNewNativePassFailure() {
        if (!nativePassFailureNew) {
            return null;
        }
        nativePassFailureNew = false;
        return nativePassFailure;
    }

    /** Made once: the GPU timer as the native passes take one. */
    private final dev.afterglow.mod.vulkan.passes.NativePass.Timer nativeTimer = new dev.afterglow.mod.vulkan.passes.NativePass.Timer() {
        @Override
        public void begin(String label) {
            timeBegin(label);
        }

        @Override
        public void end(String label) {
            timeEnd(label);
        }
    };

    /** The pack's custom uniforms as evaluated at this frame's start, for the native passes' frame block. */
    private float[] passFrameCustom = new float[0];

    /** Writes the frame block the native passes read, with the current render size. */
    private void writePassFrame(FrameState state) {
        if (nativePasses == null || passFrame == null) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer frame = stack.malloc(dev.afterglow.core.PassFrame.SIZE).order(ByteOrder.nativeOrder());
            dev.afterglow.core.PassFrame.write(frame, state, width, height, passFrameCustom, pack.customUniforms().slots());
            device.createCommandEncoder().writeToBuffer(passFrame.slice(), frame);
        }
    }

    /** The built-in passes, just before final: they read the finished picture and write the images final samples. */
    private void runNativePasses() {
        if (nativePasses == null || images == null || passFrame == null) {
            return;
        }
        if (timer != null && !levelTimed) {
            timer.end("level");
            levelTimed = true;
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        dev.afterglow.mod.vulkan.passes.Descriptor.Sampled colour = new dev.afterglow.mod.vulkan.passes.Descriptor.Sampled(
            ((com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView) colortex0()).vkImageView(),
            ((com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler) linear).vkSampler());
        nativePasses.dispatch(dev.afterglow.core.PassCatalog.Stage.FINAL,
            new dev.afterglow.mod.vulkan.passes.NativePass.Context(
            dev.afterglow.mod.vulkan.VulkanExtras.commandBuffer(), colour,
            ((com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer) passFrame).vkBuffer(), width, height,
            nativeValues()), nativeTimer);
        noteNativePassFailures();
    }

    /**
     * The built-in passes that run right after the shadow pass and the pack's shadowcomp compute programs (the
     * cloud ground). Only where the shadow pass runs, as shadowcomp programs; outside any render pass.
     */
    private void runShadowNativePasses() {
        if (nativePasses == null || images == null || passFrame == null || currentState == null
                || !nativePasses.hasStage(dev.afterglow.core.PassCatalog.Stage.SHADOW)) {
            return;
        }
        nativePasses.dispatch(dev.afterglow.core.PassCatalog.Stage.SHADOW,
            new dev.afterglow.mod.vulkan.passes.NativePass.Context(dev.afterglow.mod.vulkan.VulkanExtras.commandBuffer(),
                null, ((com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer) passFrame).vkBuffer(), width, height,
                nativeValues()), nativeTimer);
        noteNativePassFailures();
    }

    /**
     * The built-in passes that run just before this deferred or composite program (after its own compute programs):
     * they read what its compute programs would read (depthtex0, noisetex) through passComputeTexture. Outside any
     * render pass.
     */
    private void runNativeBefore(CompiledProgram program, Map<Integer, GpuTextureView> overrides, boolean deferred) {
        if (nativePasses == null || images == null || currentState == null
                || !nativePasses.programsBefore().contains(program.name())) {
            return;
        }
        if (timer != null && !levelTimed) {
            timer.end("level");
            levelTimed = true;
        }
        passComputeOverrides = overrides;
        passComputeDeferred = deferred;
        dev.afterglow.mod.vulkan.passes.NativePass.PassTextures textures = name -> {
            dev.afterglow.mod.vulkan.ComputePrograms.Texture texture = passComputeTexture(name);
            if (texture == null || texture.view() == null || texture.sampler() == null) {
                return null;
            }
            return new dev.afterglow.mod.vulkan.passes.Descriptor.Sampled(
                ((com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView) texture.view()).vkImageView(),
                ((com.mojang.renderpearl.backend.vulkan.VulkanGpuSampler) texture.sampler()).vkSampler());
        };
        dev.afterglow.mod.vulkan.passes.NativePass.Values base = nativeValues();
        dev.afterglow.mod.vulkan.passes.NativePass.Values values = new dev.afterglow.mod.vulkan.passes.NativePass.Values(
            base.cameraX(), base.cameraZ(), base.frameTime(), base.uniforms(), currentState, passFrameCustom,
            pack.customUniforms().slots());
        nativePasses.dispatchBefore(program.name(), new dev.afterglow.mod.vulkan.passes.NativePass.Context(
            dev.afterglow.mod.vulkan.VulkanExtras.commandBuffer(), null,
            passFrame == null ? 0 : ((com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer) passFrame).vkBuffer(),
            width, height, values, textures), nativeTimer);
        noteNativePassFailures();
    }

    /** This frame's values for the native passes: the camera as cameraPosition has it, frame time, custom uniforms. */
    private dev.afterglow.mod.vulkan.passes.NativePass.Values nativeValues() {
        if (currentState == null) {
            return dev.afterglow.mod.vulkan.passes.NativePass.Values.NONE;
        }
        Map<String, Float> uniforms = new HashMap<>();
        for (Map.Entry<String, Integer> slot : pack.customUniforms().slots().entrySet()) {
            int at = slot.getValue() * 4;
            if (at >= 0 && at < passFrameCustom.length) {
                uniforms.put(slot.getKey(), passFrameCustom[at]);
            }
        }
        return new dev.afterglow.mod.vulkan.passes.NativePass.Values(currentState.cameraPosition().x(),
            currentState.cameraPosition().z(), currentState.frameTime(), uniforms);
    }

    /** -Dafterglow.noTaau=true: a pack's TAAU request only scales the level, as before S2.4. */
    static final boolean NO_TAAU = Boolean.getBoolean("afterglow.noTaau");

    /** Whether this pack's TAAU runs: it asked, and it was not switched off. */
    boolean taauRunning() {
        return taau != null;
    }

    /** Copies a depth texture as it is into a colour texture a later pass can sample while the first is attached. */
    void copyShadowDepth(CommandEncoder encoder, GpuTextureView from, GpuTextureView to) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
            data.putFloat(0, 1f).putFloat(4, 0f).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        drawPass(encoder, "afterglow shadow depth", depthPipeline, List.of(to), pass -> {
            pass.setUniform("InSampler", from, nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });
    }

    /** What a shadow sampler reads: the map, or "nothing in the way" when there is no map to read. */
    private GpuTextureView shadowView(int slot) {
        if (shadowPass != null && shadowPass.drawn()) {
            return shadowPass.view(slot);
        }
        return slot == SamplerNames.SHADOW_DEPTH0 || slot == SamplerNames.SHADOW_DEPTH1 ? whiteView : blackView;
    }

    /** Why the pack's shadow pass could not be set up, or null. */
    /** TAAU is off until the pack is reloaded; the level goes back to full size (PackManager.renderScale). */
    private void taauOff(Exception e) {
        taauFailure = "TAAU is off: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        taauFailureNew = true;
        AfterglowMod.LOGGER.warn("{}", taauFailure, e);
        if (taau != null) {
            taau.close();
            taau = null;
        }
    }

    String taauFailure() {
        return taauFailure;
    }

    /** The failure once, the first time it is asked for after it happened; null otherwise. */
    String takeNewTaauFailure() {
        if (!taauFailureNew) {
            return null;
        }
        taauFailureNew = false;
        return taauFailure;
    }

    /** Runs TAAU once this frame, from the level as the composites left it. */
    private void resolveTaau(CommandEncoder encoder, boolean mipmapped) {
        if (taau == null || taauResolved) {
            return;
        }
        try {
            timeBegin("taau");
            ClientLevel level = Minecraft.getInstance().level;
            taau.resolve(encoder, colortex0(), depthCopyView, handDepthValid ? depthWithHandView : depthCopyView,
                currentState, stateBefore, level == null ? "" : level.dimension().toString(),
                windowTarget.width, windowTarget.height, (float) pack.nativePasses().sharpness(), mipmapped);
            timeEnd("taau");
            taauResolved = true;
        } catch (RuntimeException e) {
            timeEnd("taau");
            taauOff(e);
        }
    }

    String shadowFailure() {
        return shadowFailure;
    }

    public boolean hasGbuffers() {
        for (dev.afterglow.core.PassStage stage : dev.afterglow.core.PassStage.values()) {
            if (hasStage(stage)) {
                return true;
            }
        }
        return false;
    }

    public GpuBuffer uniformBuffer() {
        return uniforms;
    }

    public PipelineVariants variants() {
        return variants;
    }

    /**
     * Adds the extra buffers of one stage as attachments 1.. of its pass. Only the opaque stage's first opening
     * clears them, and not a buffer the sky stage or the begin and prepare programs have already written this frame.
     */
    void attachExtras(RenderPassDescriptor.Builder descriptor, GpuTextureView mainColor, dev.afterglow.core.PassStage stage,
                      boolean firstOpen) {
        if (mainColor.getWidth(0) != width || mainColor.getHeight(0) != height) {
            throw new IllegalStateException("the main pass target is " + mainColor.getWidth(0) + "x" + mainColor.getHeight(0)
                + " but the pack's buffers are " + width + "x" + height);
        }
        int[] targets = pack.targets(stage);
        copyBuffersReadWhileWritten(stage, firstOpen);
        for (int slot = 1; slot < targets.length; slot++) {
            boolean clear = clearsOnOpening(stage, firstOpen, targets[slot]);
            if (clear) {
                descriptor.withColorAttachment(frontView[targets[slot]], CLEAR_ZERO);
            } else {
                descriptor.withColorAttachment(frontView[targets[slot]]);
            }
        }
    }

    private boolean clearsOnOpening(dev.afterglow.core.PassStage stage, boolean firstOpen, int buffer) {
        return firstOpen && stage == dev.afterglow.core.PassStage.OPAQUE && !contains(pack.skyTargets(), buffer)
            && !contains(pack.prepareTargets(), buffer);
    }

    /**
     * A program may read a colour buffer its own stage writes (Sildur's gbuffers_water, colortex4): it reads the back
     * texture, here made a copy of the buffer as the stage's pass opens, or cleared when that opening clears the
     * buffer. Called before the pass is created, with no pass open. The back texture is free until the next
     * full-screen program writes it.
     */
    private void copyBuffersReadWhileWritten(dev.afterglow.core.PassStage stage, boolean firstOpen) {
        int[] buffers = pack.readsWhileWritten(stage);
        if (buffers.length == 0) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        for (int buffer : buffers) {
            if (front[buffer] == null || back[buffer] == null) {
                continue;
            }
            if (clearsOnOpening(stage, firstOpen, buffer)) {
                encoder.clearColorTexture(back[buffer], ZERO);
            } else {
                encoder.copyTextureToTexture(front[buffer], back[buffer], 0, 0, 0, 0, 0, width, height);
            }
        }
    }

    private static boolean contains(int[] sorted, int value) {
        return java.util.Arrays.binarySearch(sorted, value) >= 0;
    }

    /** Called before the level is drawn: the buffers must exist before the main pass opens. */
    /** GPU pass times, with -Dafterglow.frameTimes=true on Vulkan; null otherwise. */
    private final dev.afterglow.mod.vulkan.GpuTimer timer = dev.afterglow.mod.vulkan.GpuTimer.create();
    /** Whether this frame's "level" time (from the start of the frame to the first full-screen program) is closed. */
    private boolean levelTimed;

    /** Closes the "frame" mark: all of the level's GPU work, from the frame's start to its last pass. */
    void endFrameTiming() {
        if (timer != null) {
            timer.end("frame");
        }
    }

    void timeBegin(String label) {
        if (timer != null) {
            timer.begin(label);
        }
    }

    void timeEnd(String label) {
        if (timer != null) {
            timer.end(label);
        }
    }

    void beginFrame(CameraRenderState camera) {
        taauResolved = false;
        if (timer != null) {
            timer.frameStart();
            timer.begin("frame");
            timer.begin("level");
            levelTimed = false;
        }
        cameraX = camera.pos.x;
        cameraY = camera.pos.y;
        cameraZ = camera.pos.z;
        depthPreValid = false;
        handDepthValid = false;
        wroteWindow = false;
        buffersReady = ensureSize();
        if (!buffersReady) {
            currentState = null;
            return;
        }
        if (levelColor) {
            LevelColor.begin(levelTarget().getColorTexture(), levelTexture, levelTextureView);
            levelRedirected = true;
        }
        // The opaque stage clears its extra buffers when the main pass opens. A buffer the sky stage or the begin and
        // prepare programs write must be clear before that, and one only a later stage attaches is never cleared there (clearing it at the split
        // would wipe what a deferred program wrote): both are cleared here.
        timeBegin("clears");
        for (int buffer = 1; buffer < SamplerNames.COLOR_BUFFERS; buffer++) {
            boolean later = contains(pack.translucentTargets(), buffer) || contains(pack.handTargets(), buffer);
            if (front[buffer] != null
                    && (contains(pack.skyTargets(), buffer) || contains(pack.prepareTargets(), buffer)
                        || (later && !contains(pack.gbufferTargets(), buffer)))) {
                device.createCommandEncoder().clearColorTexture(front[buffer], ZERO);
            }
        }
        timeEnd("clears");
        FrameState state = FrameStates.compute(readInputs(camera, device.getDeviceInfo().isZZeroToOne()), previousState,
            TaauJitter.pixels());
        stateBefore = previousState;
        previousState = state;
        currentState = state;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(UniformLayout.STANDARD.size()).order(ByteOrder.nativeOrder());
            UniformLayout.STANDARD.write(state, data);
            double[] liveNow = live;
            float[] custom = liveNow == null ? pack.customUniforms().evaluate(state) : pack.customUniforms().evaluate(state, liveNow);
            if (WEATHER_LOG && state.frameCounter() % 120 == 0) {
                dev.afterglow.core.WeatherLog.line(pack.customUniforms(), custom, state).ifPresent(AfterglowMod.LOGGER::info);
            }
            UniformLayout.STANDARD.writeCustom(custom, data);
            device.createCommandEncoder().writeToBuffer(uniforms.slice(), data);
            if (taau != null) {
                UniformLayout.STANDARD.writeViewSize(data, windowTarget.width, windowTarget.height);
                device.createCommandEncoder().writeToBuffer(finalUniforms.slice(), data);
            }
            passFrameCustom = custom;
            writePassFrame(state);
        }
        frameStartDone = false;
        if (setupPending && setupCompute != null) {
            // Once the first frame's uniforms are there, and again whenever the images were made anew and are empty.
            setupPending = false;
            timeBegin("setup");
            setupCompute.dispatch(uniforms, this::computeTexture, width, height);
            timeEnd("setup");
        }
        if (!beginFragmentPipelines.isEmpty() || !preparePipelines.isEmpty()) {
            // Before the sky: what these programs write is there for every program that draws the level.
            frameStart();
            frameStartDone = true;
            // runStage ends the "level" timing at its first program; here the level has not begun.
            boolean timed = levelTimed;
            levelTimed = true;
            runStage(pack.beginFragmentPrograms(), beginFragmentPipelines, "begin", false);
            runStage(pack.preparePrograms(), preparePipelines, "prepare", false);
            levelTimed = timed;
        }
    }

    /** False when the window has no size this frame; the main pass is then left alone. */
    boolean buffersReady() {
        return buffersReady;
    }

    // ---- pipelines ----

    private CompiledRenderPipeline buildPipeline(String name, String vertex, String fragment, List<String> samplers,
                                                 List<String> uniformBlocks, GpuFormat... targets) throws PackException {
        Identifier id = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/" + name);
        sources.put(id, vertex, fragment);

        BindGroupLayout.Builder layout = BindGroupLayout.builder();
        for (String sampler : samplers) {
            layout.withUniform(sampler, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        for (String block : uniformBlocks) {
            layout.withUniform(block, UniformType.UNIFORM_BUFFER);
        }
        RenderPipeline.Builder builder = RenderPipeline.builder()
            .withLocation(id)
            .withVertexShader(id)
            .withFragmentShader(id)
            .withBindGroupLayout(layout.build())
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
        for (int i = 0; i < targets.length; i++) {
            builder.withColorTargetState(i, new ColorTargetState(Optional.empty(), targets[i], ColorTargetState.WRITE_ALL));
        }
        CompiledRenderPipeline compiled;
        try {
            compiled = device.compilePipeline(builder.build(), sources, Runnable::run).join().finishCompile();
        } catch (RuntimeException e) {
            Throwable root = e;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            throw new PackException("the game could not compile '" + name + "': " + root.getMessage(), null, 0);
        }
        if (compiled == null || compiled.isClosed()) {
            throw new PackException("the game could not compile '" + name + "'", null, 0);
        }
        compiledPipelines.add(compiled);
        return compiled;
    }

    // ---- textures ----

    /** Remembers which buffers a program reads with mipmaps; a buffer it does not sample needs none. */
    /** linear, or nearest for an integer colour buffer, which cannot be filtered. */
    private GpuSampler filterFor(int buffer, GpuSampler linear) {
        return buffer >= 0 && buffer < formats.length && PipelineVariants.integer(formats[buffer])
            ? RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST) : linear;
    }

    private void noteMipmaps(CompiledProgram program) {
        List<Integer> wanted = new ArrayList<>();
        for (int buffer : dev.afterglow.core.PassDirectives.mipmapped(program.fragmentSource())) {
            boolean sampled = false;
            for (String sampler : program.samplers()) {
                sampled |= SamplerNames.resolve(sampler, program.samplers()) == buffer;
            }
            if (sampled && used[buffer] && !PipelineVariants.integer(formats[buffer])) {
                wanted.add(buffer);
                mipmapped[buffer] = true;
            }
        }
        programMips.put(program, wanted.stream().mapToInt(Integer::intValue).toArray());
    }

    /** Fills a buffer's mip chain from what the buffer holds now: a copy, then each level from the one above it. */
    private void buildMipmaps(CommandEncoder encoder, int buffer) {
        timeBegin("mipmap");
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuTextureView[] levels = mipLevelViews[buffer];
        GpuTextureView from = buffer == 0 ? colortex0() : frontView[buffer];
        for (GpuTextureView level : levels) {
            GpuTextureView source = from;
            drawPass(encoder, "afterglow mipmap", mipBlit[buffer], List.of(level), pass -> pass.setUniform("InSampler", source, linear));
            from = level;
        }
        mipValid[buffer] = true;
        timeEnd("mipmap");
    }

    /** Returns false when there is nothing to draw to (for example a minimised window). */
    private boolean ensureSize() {
        int w = levelTarget().width;
        int h = levelTarget().height;
        if (w <= 0 || h <= 0) {
            return false;
        }
        if (w == width && h == height) {
            return true;
        }
        closeSizedTextures();
        width = w;
        height = h;
        previousState = null;
        if (images != null) {
            try {
                // Only images made anew are empty: ones that were kept still hold what setup wrote.
                if (images.allocate(w, h) && setupCompute != null) {
                    setupPending = true;
                }
            } catch (PackException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }
        if (nativePasses != null) {
            nativePasses.allocate(dev.afterglow.mod.vulkan.VulkanExtras.commandBuffer(), w, h);
            noteNativePassFailures();
            // A resize found after frame start (the level target changed later in the frame): the frame block
            // was written with the old size, so write it again before the passes read it.
            if (currentState != null) {
                writePassFrame(currentState);
            }
        }
        CommandEncoder encoder = device.createCommandEncoder();
        for (int i = 0; i < SamplerNames.COLOR_BUFFERS; i++) {
            if (!used[i]) {
                continue;
            }
            front[i] = device.createTexture("afterglow colortex" + i + " a", TEXTURE_USAGE, formats[i], w, h, 1, 1);
            back[i] = device.createTexture("afterglow colortex" + i + " b", TEXTURE_USAGE, formats[i], w, h, 1, 1);
            frontView[i] = device.createTextureView(front[i]);
            backView[i] = device.createTextureView(back[i]);
            encoder.clearColorTexture(front[i], ZERO);
            encoder.clearColorTexture(back[i], ZERO);
            if (mipmapped[i]) {
                boolean openGl = device.getDeviceInfo().backendName().toLowerCase(java.util.Locale.ROOT).contains("opengl");
                // The game's OpenGL renderer gives a level past the shorter side a size of zero, and a texture with
                // such a level cannot be drawn into at any level: there the chain stops where the shorter side is 1.
                int levels = 32 - Integer.numberOfLeadingZeros(openGl ? Math.min(w, h) : Math.max(w, h));
                mipChain[i] = device.createTexture("afterglow colortex" + i + " mipmaps", TEXTURE_USAGE, formats[i], w, h, 1, levels);
                mipChainView[i] = device.createTextureView(mipChain[i]);
                mipLevelViews[i] = new GpuTextureView[levels];
                for (int level = 0; level < levels; level++) {
                    mipLevelViews[i][level] = device.createTextureView(mipChain[i], level, 1);
                }
                mipValid[i] = false;
            }
        }
        if (levelColor) {
            levelTexture = device.createTexture("afterglow level colour", TEXTURE_USAGE, formats[0], w, h, 1, 1);
            levelTextureView = device.createTextureView(levelTexture);
        }
        depthCopy = device.createTexture("afterglow depth", TEXTURE_USAGE, GpuFormat.R32_FLOAT, w, h, 1, 1);
        depthCopyView = device.createTextureView(depthCopy);
        depthPre = device.createTexture("afterglow depth before translucents", TEXTURE_USAGE, GpuFormat.R32_FLOAT, w, h, 1, 1);
        depthPreView = device.createTextureView(depthPre);
        depthWithHand = device.createTexture("afterglow depth with hand", TEXTURE_USAGE, GpuFormat.R32_FLOAT, w, h, 1, 1);
        depthWithHandView = device.createTextureView(depthWithHand);
        depthPreWithHand = device.createTexture("afterglow depth before translucents with hand", TEXTURE_USAGE, GpuFormat.R32_FLOAT, w, h, 1, 1);
        depthPreWithHandView = device.createTextureView(depthPreWithHand);
        return true;
    }

    private void closeSizedTextures() {
        closeQuietly(levelTextureView);
        closeQuietly(levelTexture);
        levelTextureView = null;
        levelTexture = null;
        for (int i = 0; i < SamplerNames.COLOR_BUFFERS; i++) {
            closeQuietly(frontView[i]);
            closeQuietly(backView[i]);
            closeQuietly(front[i]);
            closeQuietly(back[i]);
            frontView[i] = null;
            backView[i] = null;
            front[i] = null;
            back[i] = null;
            if (mipLevelViews[i] != null) {
                for (GpuTextureView level : mipLevelViews[i]) {
                    closeQuietly(level);
                }
            }
            closeQuietly(mipChainView[i]);
            closeQuietly(mipChain[i]);
            mipLevelViews[i] = null;
            mipChainView[i] = null;
            mipChain[i] = null;
            mipValid[i] = false;
        }
        closeQuietly(depthCopyView);
        closeQuietly(depthCopy);
        depthCopyView = null;
        depthCopy = null;
        closeQuietly(depthPreView);
        closeQuietly(depthPre);
        depthPreView = null;
        depthPre = null;
        closeQuietly(depthWithHandView);
        closeQuietly(depthWithHand);
        depthWithHandView = null;
        depthWithHand = null;
        closeQuietly(depthPreWithHandView);
        closeQuietly(depthPreWithHand);
        depthPreWithHandView = null;
        depthPreWithHand = null;
        width = 0;
        height = 0;
    }

    private static void closeQuietly(AutoCloseable resource) {
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception e) {
                AfterglowMod.LOGGER.error("Error releasing a GPU resource", e);
            }
        }
    }

    // ---- drawing ----

    private void drawPass(CommandEncoder encoder, String label, CompiledRenderPipeline pipeline,
                          List<GpuTextureView> targets, Consumer<RenderPass> bind) {
        RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(() -> label);
        for (GpuTextureView target : targets) {
            descriptor.withColorAttachment(target);
        }
        try (RenderPass pass = encoder.createRenderPass(descriptor.build())) {
            pass.setPipeline(pipeline);
            bind.accept(pass);
            pass.draw(3, 1, 0, 0);
        }
    }

    /**
     * When the level was drawn scaled and nothing of the pack wrote the window's target (no final program, or the
     * composites did not run), stretches the level onto it with linear filtering.
     */
    void stretchToWindow() {
        if (!RenderScale.active() || wroteWindow) {
            return;
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        timeBegin("stretch");
        drawPass(device.createCommandEncoder(), "afterglow stretch", blitToMain, List.of(windowTarget.getColorTextureView()),
            pass -> pass.setUniform("InSampler", levelTarget().getColorTextureView(), linear));
        timeEnd("stretch");
        wroteWindow = true;
    }

    private void blit(CommandEncoder encoder, GpuTextureView from, CompiledRenderPipeline pipeline, GpuTextureView to) {
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        timeBegin("blit");
        drawPass(encoder, "afterglow blit", pipeline, List.of(to), pass -> pass.setUniform("InSampler", from, nearest));
        timeEnd("blit");
    }

    void captureDepth(CameraRenderState camera) {
        if (ensureSize()) {
            captureDepth(camera, depthCopyView);
        }
    }

    private void captureDepth(CameraRenderState camera, GpuTextureView into) {
        CommandEncoder encoder = device.createCommandEncoder();
        boolean zZeroToOne = device.getDeviceInfo().isZZeroToOne();
        DepthConvention convention = DepthConvention.detect(camera.projectionMatrix, zZeroToOne);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
            data.putFloat(0, convention.depthScale()).putFloat(4, convention.depthOffset()).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        timeBegin("depthCopy");
        drawPass(encoder, "afterglow depth", depthPipeline, List.of(into), pass -> {
            pass.setUniform("InSampler", levelTarget().getDepthTextureView(), nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });
        timeEnd("depthCopy");
    }

    /**
     * Called at the end of the level when the game drew a hand this frame. The game cleared that pass's depth
     * first, so every pixel the hand did not touch is at the far value.
     */
    void mergeHandDepth(CameraRenderState camera, GpuTextureView handDepth) {
        if (currentState == null || !ensureSize()) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        DepthConvention convention = DepthConvention.detect(camera.projectionMatrix, device.getDeviceInfo().isZZeroToOne());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
            data.putFloat(0, convention.depthScale()).putFloat(4, convention.depthOffset()).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        timeBegin("handMerge");
        mergeInto(encoder, depthCopyView, handDepth, depthWithHandView, nearest);
        mergeInto(encoder, depthPreValid ? depthPreView : depthCopyView, handDepth, depthPreWithHandView, nearest);
        timeEnd("handMerge");
        handDepthValid = true;
    }

    private void mergeInto(CommandEncoder encoder, GpuTextureView world, GpuTextureView hand, GpuTextureView into, GpuSampler nearest) {
        drawPass(encoder, "afterglow hand depth", handDepthPipeline, List.of(into), pass -> {
            pass.setUniform("WorldSampler", world, nearest);
            pass.setUniform("HandSampler", hand, nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });
    }

    private FrameInputs readInputs(CameraRenderState camera, boolean zZeroToOne) {
        ClientLevel level = Minecraft.getInstance().level;
        long now = System.nanoTime();
        int eyeInWater = camera.fogType == FogType.WATER ? 1
            : camera.fogType == FogType.LAVA ? 2
            : camera.fogType == FogType.POWDER_SNOW ? 3 : 0;
        FogData fog = camera.fogData;
        // The game fades with two fogs at once; the nearer of each pair is what a single linear fog would show.
        float fogStart = fog == null ? 0f : Math.min(fog.environmentalStart, fog.renderDistanceStart);
        float fogEnd = fog == null ? camera.depthFar : Math.min(fog.environmentalEnd, fog.renderDistanceEnd);
        Vector3f fogColor = fog == null || fog.color == null ? null : new Vector3f(fog.color.x, fog.color.y, fog.color.z);
        boolean lit = level != null && camera.blockPos != null;
        int blockLight = lit ? level.getBrightness(LightLayer.BLOCK, camera.blockPos) * 16 : 0;
        int skyLight = lit ? level.getBrightness(LightLayer.SKY, camera.blockPos) * 16 : 240;
        float brightness = Minecraft.getInstance().options.gamma().get().floatValue();
        FrameInputs inputs = new FrameInputs(
            width, height,
            new Matrix4f(camera.projectionMatrix), zZeroToOne,
            new Matrix4f(camera.viewRotationMatrix),
            new Vector3f((float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z),
            // far is the render distance in blocks, as OptiFine and Iris give it. The camera's depthFar is four
            // times that (or the cloud range): packs that scale their fog by far drew it a quarter as thick.
            Minecraft.getInstance().options.getEffectiveRenderDistance() * 16f,
            level == null ? 6000L : level.getOverworldClockTime(),
            level == null ? 0f : level.getRainLevel(1.0f),
            eyeInWater,
            frameCounter++,
            (now - lastFrameNanos) / 1.0e9f,
            clock.advance((now - lastFrameNanos) / 1.0e9, Minecraft.getInstance().isPaused()),
            fogStart, fogEnd, fogColor, blockLight, skyLight, brightness,
            // The vanilla overworld cloud level. The game keeps the real one in a render state this code cannot reach.
            192f, pack.shadow(), new Matrix4f(ViewBob.current()), GameReadings.read(camera));
        lastFrameNanos = now;
        return inputs;
    }

    /**
     * Buffer 0's current contents: the level as drawn (the game's main target, or the level colour texture) until a
     * program has written buffer 0 this frame.
     */
    private GpuTextureView colortex0() {
        return buffer0IsMain ? levelView() : frontView[0];
    }

    /** Where the level is drawn: the level colour texture when the pack's colortex0 format asks for one. */
    private GpuTextureView levelView() {
        return levelColor ? levelTextureView : levelTarget().getColorTextureView();
    }

    /**
     * True when the level is drawn into a texture of colortex0's format, not the game's main target (see LevelColor).
     * -Dafterglow.noLevelColor=true draws it into the main target as before.
     */
    private boolean levelColor;
    private static final boolean NO_LEVEL_COLOR = Boolean.getBoolean("afterglow.noLevelColor");
    private GpuTexture levelTexture;
    private GpuTextureView levelTextureView;
    /** True while this frame's level goes into the level colour texture: from beginFrame until the composites. */
    private boolean levelRedirected;
    private boolean stageWroteMain;

    private boolean reads(CompiledProgram program, int buffer) {
        for (String sampler : program.samplers()) {
            if (SamplerNames.resolve(sampler) == buffer) {
                return true;
            }
        }
        return false;
    }

    /** The composites and final, at the end of the level. */
    void run() {
        boolean redirected = endLevelColor();
        stageWroteMain = false;
        if (!NO_COMPOSITES) {
            runStage(pack.programs(), programPipelines, "composite", false);
            if (taau != null && !stageWroteMain) {
                // A pack without final: TAAU's output is what the window shows.
                CommandEncoder encoder = device.createCommandEncoder();
                resolveTaau(encoder, false);
                if (taauResolved) {
                    blit(encoder, taau.output(), blitToMain, windowTarget.getColorTextureView());
                    stageWroteMain = true;
                    wroteWindow = true;
                }
            }
        }
        if (redirected && !stageWroteMain) {
            // No final program wrote the game's target: it gets the level as the composites left it.
            blit(device.createCommandEncoder(), levelTextureView, blitToMain, levelTarget().getColorTextureView());
        }
        if (SHOW_SHADOW_MAP != null && shadowPass != null && shadowPass.drawn()) {
            blit(device.createCommandEncoder(), shadowPass.view(SamplerNames.resolve(SHOW_SHADOW_MAP)), blitToMain,
                windowTarget.getColorTextureView());
            wroteWindow = true;
        }
    }

    /**
     * -Dafterglow.showShadowMap=shadowtex0 (or shadowtex1, shadowcolor0, shadowcolor1): the whole screen shows that
     * shadow texture instead of the frame. For finding out why a pack's shadows look wrong.
     */
    private static final String SHOW_SHADOW_MAP = SamplerNames.isShadow(
        SamplerNames.resolve(System.getProperty("afterglow.showShadowMap", ""))) ? System.getProperty("afterglow.showShadowMap") : null;

    /**
     * The deferred programs. Normally called when opaque geometry is complete and translucent geometry not yet
     * drawn. late is true when that moment was missed and they run at the end of the level instead: the game has
     * by then cleared its depth buffer for the hand, so the depth captured for the composites is used throughout.
     */
    void runDeferred(CameraRenderState camera, boolean late) {
        if (currentState == null || pack.deferredPrograms().isEmpty() || !ensureSize()) {
            return;
        }
        if (!late) {
            captureDepthBeforeTranslucents(camera);
        }
        runStage(pack.deferredPrograms(), deferredPipelines, "deferred", true);
    }

    /** Called between the stages of the main pass: what depthtex1 reads from here to the end of the frame. */
    void captureDepthBeforeTranslucents(CameraRenderState camera) {
        if (currentState == null || !ensureSize()) {
            return;
        }
        captureDepth(camera, depthPreView);
        depthPreValid = true;
    }

    /**
     * Ends the level colour window: from here the game's target is its own again. True when this frame's level is in
     * the level colour texture, which the caller must then put on the game's target.
     */
    boolean endLevelColor() {
        boolean redirected = levelRedirected;
        levelRedirected = false;
        LevelColor.end();
        return redirected;
    }

    /** Puts the level on the game's target when the composites did not run this frame. */
    void finishLevelColor() {
        if (endLevelColor() && levelTextureView != null) {
            blit(device.createCommandEncoder(), levelTextureView, blitToMain, levelTarget().getColorTextureView());
        }
    }

    private void runStage(List<CompiledProgram> programs, List<CompiledRenderPipeline> pipelines, String stage,
                          boolean deferred) {
        if (currentState == null || programs.isEmpty() || !ensureSize()) {
            return;
        }
        Map<Integer, GpuTextureView> overrides = stageTextures.getOrDefault(stage, Map.of());
        CommandEncoder encoder = device.createCommandEncoder();
        buffer0IsMain = true;
        boolean wroteMain = false;
        // Geometry has been drawn into the buffers since any mipmaps were made.
        java.util.Arrays.fill(mipValid, false);
        for (int p = 0; p < programs.size(); p++) {
            CompiledProgram program = programs.get(p);
            targetScratch.clear();
            if (program.isFinal()) {
                // final writes the main target; it cannot also sample it. The level colour texture it can.
                if (buffer0IsMain && reads(program, 0) && !levelColor) {
                    blit(encoder, levelTarget().getColorTextureView(), blitToBuffer0, frontView[0]);
                    buffer0IsMain = false;
                }
                runNativePasses();
                resolveTaau(encoder, contains(programMips.getOrDefault(program, NO_MIPS), 0));
                targetScratch.add(windowTarget.getColorTextureView());
                wroteWindow = true;
                wroteMain = true;
                stageWroteMain = true;
            } else {
                for (int buffer : program.drawBuffers()) {
                    targetScratch.add(buffer == 0 && buffer0IsMain ? frontView[0] : backView[buffer]);
                }
            }
            dev.afterglow.mod.vulkan.ComputePrograms attached = passCompute.isEmpty() ? null : passCompute.get(program.name());
            if (attached != null) {
                // The pass's own compute programs first, reading what its fragment program would read. Each is
                // followed by a barrier, so what they write is visible to the next and to the pass.
                if (timer != null && !levelTimed) {
                    timer.end("level");
                    levelTimed = true;
                }
                passComputeOverrides = overrides;
                passComputeDeferred = deferred;
                attached.dispatch(uniforms, passComputeTextures, width, height, timer);
            }
            runNativeBefore(program, overrides, deferred);
            currentMips = programMips.getOrDefault(program, NO_MIPS);
            for (int buffer : currentMips) {
                if (!mipValid[buffer] && mipChain[buffer] != null && !overrides.containsKey(buffer)
                        && !(buffer == 0 && program.isFinal() && taauResolved)) {
                    buildMipmaps(encoder, buffer);
                }
            }
            if (timer != null) {
                if (!levelTimed) {
                    timer.end("level");
                    levelTimed = true;
                }
                timer.begin(program.name());
            }
            drawProgram(encoder, program, pipelines.get(p), targetScratch, overrides, deferred);
            if (timer != null) {
                timer.end(program.name());
            }
            currentMips = NO_MIPS;
            if (!program.isFinal()) {
                for (int buffer : program.drawBuffers()) {
                    mipValid[buffer] = false;
                    if (buffer == 0 && buffer0IsMain) {
                        buffer0IsMain = false;
                    } else {
                        flip(buffer);
                    }
                }
            }
        }
        // The game goes on drawing into its own target after the deferred stage, and shows it after the composites.
        // When the level has a colour texture of its own, that texture is where it goes on.
        if (!wroteMain && !buffer0IsMain) {
            if (levelColor) {
                blit(encoder, frontView[0], blitToBuffer0, levelTextureView);
            } else {
                blit(encoder, frontView[0], blitToMain, levelTarget().getColorTextureView());
            }
        }
    }

    /** One program pass, with no lambda and no per-frame allocation. */
    private void drawProgram(CommandEncoder encoder, CompiledProgram program, CompiledRenderPipeline pipeline,
                             List<GpuTextureView> targets, Map<Integer, GpuTextureView> overrides,
                             boolean deferred) {
        RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(PROGRAM_LABEL);
        for (int i = 0; i < targets.size(); i++) {
            descriptor.withColorAttachment(targets.get(i));
        }
        try (RenderPass pass = encoder.createRenderPass(descriptor.build())) {
            pass.setPipeline(pipeline);
            if (program.usesUniformBlock()) {
                pass.setUniform(UniformLayout.BLOCK_NAME, program.isFinal() && taauResolved ? finalUniforms : uniforms);
            }
            bindSamplers(pass, program, overrides, deferred);
            pass.draw(3, 1, 0, 0);
        }
    }

    private void bindSamplers(RenderPass pass, CompiledProgram program, Map<Integer, GpuTextureView> overrides,
                              boolean deferred) {
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuSampler repeat = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
        for (String sampler : program.samplers()) {
            dev.afterglow.mod.vulkan.ComputePrograms.Texture custom = customTexture(sampler);
            if (custom != null) {
                pass.setUniform(sampler, custom.view(), custom.sampler());
                continue;
            }
            int buffer = SamplerNames.resolve(sampler, program.samplers());
            if (buffer >= 0) {
                if (buffer == 0 && program.isFinal() && taauResolved) {
                    pass.setUniform(sampler, taau.output(), taau.outputMipmapped()
                        ? RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true) : linear);
                    continue;
                }
                GpuTextureView override = overrides.get(buffer);
                if (override != null) {
                    pass.setUniform(sampler, override, repeat);
                } else if (mipValid[buffer] && contains(currentMips, buffer)) {
                    pass.setUniform(sampler, mipChainView[buffer], RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true));
                } else {
                    pass.setUniform(sampler, buffer == 0 ? colortex0() : frontView[buffer], filterFor(buffer, linear));
                }
            } else if (buffer == SamplerNames.DEPTH || buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS
                    || buffer == SamplerNames.DEPTH_NO_HAND) {
                pass.setUniform(sampler, sceneDepth(buffer, deferred), nearest);
            } else if (buffer == SamplerNames.NOISE && noiseView != null) {
                pass.setUniform(sampler, noiseView, repeat);
            } else if (SamplerNames.isShadow(buffer)) {
                // Depth is compared texel by texel in the shader; colour is filtered.
                boolean isDepth = buffer == SamplerNames.SHADOW_DEPTH0 || buffer == SamplerNames.SHADOW_DEPTH1;
                pass.setUniform(sampler, shadowView(buffer), isDepth ? nearest : linear);
            } else {
                pass.setUniform(sampler, buffer == SamplerNames.NORMALS ? flatNormalView : blackView, nearest);
            }
        }
    }

    /**
     * What depthtex0, depthtex1 or depthtex2 (DEPTH, DEPTH_NO_TRANSLUCENTS, DEPTH_NO_HAND) reads in a deferred or
     * composite pass. depthtex0: in the deferred stage, the depth captured for it, as a late deferred stage has none
     * of its own; for the composites, with the hand once it has been drawn. depthtex1: before translucents, with the
     * hand for the composites. depthtex2: before translucents, without the hand.
     */
    private GpuTextureView sceneDepth(int buffer, boolean deferred) {
        if (buffer == SamplerNames.DEPTH) {
            return deferred ? (depthPreValid ? depthPreView : depthCopyView)
                : handDepthValid ? depthWithHandView : depthCopyView;
        }
        if (buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS && !deferred && handDepthValid) {
            return depthPreWithHandView;
        }
        return depthPreValid ? depthPreView : depthCopyView;
    }

    /** The pass that compute programs about to run are attached to: its stage's texture overrides, and its stage. */
    private Map<Integer, GpuTextureView> passComputeOverrides = Map.of();
    private boolean passComputeDeferred;
    /** Made once: passComputeTexture for the compute programs of a deferred or composite pass. */
    private final dev.afterglow.mod.vulkan.ComputePrograms.Textures passComputeTextures = this::passComputeTexture;

    /**
     * What a compute program attached to a deferred or composite pass reads under a sampler name: what that pass's
     * fragment program reads, without mipmaps. Anything else reads as black.
     */
    private dev.afterglow.mod.vulkan.ComputePrograms.Texture passComputeTexture(String sampler) {
        dev.afterglow.mod.vulkan.ComputePrograms.Texture custom = customTexture(sampler);
        if (custom != null) {
            return custom;
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuSampler repeat = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
        int buffer = SamplerNames.resolve(sampler);
        if (buffer >= 0) {
            GpuTextureView override = passComputeOverrides.get(buffer);
            if (override != null) {
                return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(override, repeat);
            }
            GpuTextureView view = buffer == 0 ? colortex0() : frontView[buffer];
            if (view != null) {
                return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(view, filterFor(buffer, linear));
            }
        } else if (buffer == SamplerNames.DEPTH || buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS
                || buffer == SamplerNames.DEPTH_NO_HAND) {
            return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(sceneDepth(buffer, passComputeDeferred), nearest);
        }
        return computeTexture(sampler);
    }

    /**
     * Binds what a gbuffer program samples besides the game's own textures. Called inside the game's main pass,
     * each time one of that program's pipelines is chosen. Core has already refused anything the pass writes.
     */
    /**
     * What a shadowcomp program reads under a sampler name, right after the shadow pass: the shadow map, the noise
     * texture, or a colour buffer as the last frame left it. Anything else reads as black.
     */
    private dev.afterglow.mod.vulkan.ComputePrograms.Texture computeTexture(String sampler) {
        dev.afterglow.mod.vulkan.ComputePrograms.Texture custom = customTexture(sampler);
        if (custom != null) {
            return custom;
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuSampler repeat = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
        int buffer = SamplerNames.resolve(sampler);
        if (buffer >= 0 && frontView[buffer] != null) {
            return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(frontView[buffer], filterFor(buffer, linear));
        }
        if (buffer == SamplerNames.NOISE && noiseView != null) {
            return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(noiseView, repeat);
        }
        if (SamplerNames.isShadow(buffer)) {
            boolean isDepth = buffer == SamplerNames.SHADOW_DEPTH0 || buffer == SamplerNames.SHADOW_DEPTH1;
            return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(shadowView(buffer), isDepth ? nearest : linear);
        }
        return new dev.afterglow.mod.vulkan.ComputePrograms.Texture(blackView, nearest);
    }

    public void bindGbufferSamplers(RenderPass pass, GbufferProgram program) {
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuSampler repeat = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
        Map<Integer, GpuTextureView> overrides = stageTextures.getOrDefault("gbuffers", Map.of());
        for (String sampler : program.samplers()) {
            if (sampler.equals("Sampler0") || sampler.equals("Sampler2")) {
                continue;
            }
            dev.afterglow.mod.vulkan.ComputePrograms.Texture custom = customTexture(sampler);
            if (custom != null) {
                pass.setUniform(sampler, custom.view(), custom.sampler());
                continue;
            }
            int buffer = SamplerNames.resolve(sampler, program.samplers());
            GpuTextureView override = buffer >= 0 ? overrides.get(buffer) : null;
            if (override != null) {
                pass.setUniform(sampler, override, repeat);
            } else if (buffer > 0 && contains(program.readsWhileWritten(), buffer) && backView[buffer] != null) {
                pass.setUniform(sampler, backView[buffer], filterFor(buffer, linear));
            } else if (buffer > 0 && frontView[buffer] != null) {
                pass.setUniform(sampler, frontView[buffer], filterFor(buffer, linear));
            } else if (buffer == SamplerNames.NOISE && noiseView != null) {
                pass.setUniform(sampler, noiseView, repeat);
            } else if ((buffer == SamplerNames.DEPTH || buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS
                    || buffer == SamplerNames.DEPTH_NO_HAND) && !program.kind().stage().afterOpaque()) {
                // The sky and opaque stages begin with nothing drawn: the far plane (1 in the legacy convention).
                pass.setUniform(sampler, whiteView, nearest);
            } else if (buffer == SamplerNames.DEPTH || buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS
                    || buffer == SamplerNames.DEPTH_NO_HAND) {
                // A stage after the opaque one reads the depth captured before it. The hand's pass of a pack with no
                // split reads the depth captured when the level ended.
                pass.setUniform(sampler, depthPreValid ? depthPreView : depthCopyView, nearest);
            } else if (SamplerNames.isShadow(buffer)) {
                // Depth is compared texel by texel in the shader; colour is filtered.
                boolean isDepth = buffer == SamplerNames.SHADOW_DEPTH0 || buffer == SamplerNames.SHADOW_DEPTH1;
                pass.setUniform(sampler, shadowView(buffer), isDepth ? nearest : linear);
            } else {
                pass.setUniform(sampler, buffer == SamplerNames.NORMALS ? flatNormalView : blackView, nearest);
            }
        }
    }

    private void flip(int buffer) {
        GpuTexture texture = front[buffer];
        front[buffer] = back[buffer];
        back[buffer] = texture;
        GpuTextureView view = frontView[buffer];
        frontView[buffer] = backView[buffer];
        backView[buffer] = view;
    }

    @Override
    public void close() {
        if (timer != null) {
            timer.close();
        }
        if (levelRedirected) {
            endLevelColor();
        }
        FormatVariants.clear();
        GbufferPass.forget(this);
        closeSizedTextures();
        if (shadowPass != null) {
            shadowPass.close();
            shadowPass = null;
        }
        if (compute != null) {
            compute.close();
            compute = null;
        }
        if (beginCompute != null) {
            beginCompute.close();
            beginCompute = null;
        }
        if (setupCompute != null) {
            setupCompute.close();
            setupCompute = null;
        }
        for (dev.afterglow.mod.vulkan.ComputePrograms programs : passCompute.values()) {
            programs.close();
        }
        passCompute.clear();
        if (blockVolume != null) {
            blockVolume.close();
            blockVolume = null;
        }
        if (nativePasses != null) {
            nativePasses.close();
            nativePasses = null;
        }
        closeQuietly(passFrame);
        passFrame = null;
        if (images != null) {
            images.close();
            images = null;
        }
        for (PipelineVariants staged : stageVariants.values()) {
            if (staged != variants) {
                staged.close();
            }
        }
        stageVariants.clear();
        if (variants != null) {
            variants.close();
        }
        compiledPipelines.forEach(PassRunner::closeQuietly);
        compiledPipelines.clear();
        programPipelines.clear();
        packTextureResources.forEach(PassRunner::closeQuietly);
        packTextureResources.clear();
        stageTextures.clear();
        noiseView = null;
        deferredPipelines.clear();
        beginFragmentPipelines.clear();
        preparePipelines.clear();
        shadowcompPipelines.clear();
        closeQuietly(flatNormalView);
        closeQuietly(flatNormal);
        closeQuietly(whiteView);
        closeQuietly(white);
        closeQuietly(blackView);
        closeQuietly(black);
        closeQuietly(depthConfig);
        closeQuietly(uniforms);
        if (taau != null) {
            taau.close();
            taau = null;
        }
        closeQuietly(finalUniforms);
    }
}
