package dev.afterglow.mod;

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

    private static final String SCREEN_VERTEX = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        layout(location = 0) out vec2 texCoord;
        void main() {
            vec2 uv = vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2);
            gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
            texCoord = uv;
        }
        """;
    private static final String BLIT_FRAGMENT = """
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
    private final RenderTarget mainTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();
    private final CompiledPack pack;
    private final int generation;
    private final Sources sources = new Sources();
    private final List<CompiledRenderPipeline> compiledPipelines = new ArrayList<>();

    private final GpuFormat[] formats = new GpuFormat[8];
    private final boolean[] used = new boolean[8];
    private final GpuTexture[] front = new GpuTexture[8];
    private final GpuTexture[] back = new GpuTexture[8];
    private final GpuTextureView[] frontView = new GpuTextureView[8];
    private final GpuTextureView[] backView = new GpuTextureView[8];
    private GpuTexture depthCopy;
    private GpuTextureView depthCopyView;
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

    private final long startNanos = System.nanoTime();
    private long lastFrameNanos = startNanos;
    private int frameCounter;
    private FrameState currentState;
    private FrameState previousState;
    private PipelineVariants variants;
    private boolean buffersReady;
    private boolean buffer0IsMain;
    private final List<GpuTextureView> targetScratch = new ArrayList<>(8);

    private PassRunner(CompiledPack pack, int generation) {
        this.pack = pack;
        this.generation = generation;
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
        for (CompiledProgram program : pack.programs()) {
            for (String sampler : program.samplers()) {
                if (SamplerNames.resolve(sampler) == SamplerNames.UNSUPPORTED) {
                    AfterglowMod.LOGGER.warn("Program {} samples {}, which Afterglow does not provide yet; it reads as black",
                        program.name(), sampler);
                }
            }
        }
        return runner;
    }

    private void init() throws PackException {
        mainFormat = mainTarget.getColorTexture().getFormat();

        used[0] = true;
        for (int i = 0; i < 8; i++) {
            BufferFormat declared = pack.formats().get(i);
            formats[i] = declared == null ? GpuFormat.RGBA8_UNORM : GpuFormat.valueOf(declared.name());
        }
        for (CompiledProgram program : pack.programs()) {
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

        black = device.createTexture("afterglow black", TEXTURE_USAGE, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        blackView = device.createTextureView(black);
        device.createCommandEncoder().clearColorTexture(black, ZERO);
        depthConfig = device.createBuffer(() -> "afterglow depth config",
            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16L);
        uniforms = device.createBuffer(() -> "afterglow uniforms",
            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) UniformLayout.STANDARD.size());

        blitToBuffer0 = buildPipeline("internal/blit_buffer", SCREEN_VERTEX, BLIT_FRAGMENT,
            List.of("InSampler"), List.of(), formats[0]);
        blitToMain = buildPipeline("internal/blit_main", SCREEN_VERTEX, BLIT_FRAGMENT,
            List.of("InSampler"), List.of(), mainFormat);
        depthPipeline = buildPipeline("internal/depth", SCREEN_VERTEX, DEPTH_FRAGMENT,
            List.of("InSampler"), List.of("DepthConfig"), GpuFormat.R32_FLOAT);

        for (CompiledProgram program : pack.programs()) {
            GpuFormat[] targets = new GpuFormat[program.drawBuffers().length];
            for (int i = 0; i < targets.length; i++) {
                targets[i] = program.isFinal() ? mainFormat : formats[program.drawBuffers()[i]];
            }
            List<String> blocks = program.usesUniformBlock() ? List.of(UniformLayout.BLOCK_NAME) : List.of();
            programPipelines.add(buildPipeline("program/" + program.name(), program.vertexSource(),
                program.fragmentSource(), program.samplers(), blocks, targets));
        }
        variants = new PipelineVariants(pack, generation, formats);
        if (hasGbuffers() && pack.formats().containsKey(0) && formats[0] != mainFormat) {
            AfterglowMod.LOGGER.warn("Pack asks for colortex0 as {}, but gbuffer programs draw into the game's {} target; "
                + "values outside that format are lost until the first composite program", formats[0], mainFormat);
        }
        if (hasGbuffers()) {
            for (int buffer : pack.gbufferTargets()) {
                used[buffer] = true;
            }
            variants.warm();
        }
    }

    public boolean hasGbuffers() {
        return pack.gbufferTargets().length > 0;
    }

    public GpuBuffer uniformBuffer() {
        return uniforms;
    }

    public PipelineVariants variants() {
        return variants;
    }

    /** Adds the pack's extra buffers, cleared to zero, as attachments 1.. of the main pass. */
    void attachExtras(RenderPassDescriptor.Builder descriptor, GpuTextureView mainColor) {
        if (mainColor.getWidth(0) != width || mainColor.getHeight(0) != height) {
            throw new IllegalStateException("the main pass target is " + mainColor.getWidth(0) + "x" + mainColor.getHeight(0)
                + " but the pack's buffers are " + width + "x" + height);
        }
        int[] targets = pack.gbufferTargets();
        for (int slot = 1; slot < targets.length; slot++) {
            descriptor.withColorAttachment(frontView[targets[slot]], CLEAR_ZERO);
        }
    }

    /** Called before the level is drawn: the buffers must exist before the main pass opens. */
    void beginFrame(CameraRenderState camera) {
        buffersReady = ensureSize();
        if (!buffersReady) {
            currentState = null;
            return;
        }
        FrameState state = FrameStates.compute(readInputs(camera, device.getDeviceInfo().isZZeroToOne()), previousState);
        previousState = state;
        currentState = state;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(UniformLayout.STANDARD.size()).order(ByteOrder.nativeOrder());
            UniformLayout.STANDARD.write(state, data);
            device.createCommandEncoder().writeToBuffer(uniforms.slice(), data);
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

    /** Returns false when there is nothing to draw to (for example a minimised window). */
    private boolean ensureSize() {
        int w = mainTarget.width;
        int h = mainTarget.height;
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
        CommandEncoder encoder = device.createCommandEncoder();
        for (int i = 0; i < 8; i++) {
            if (!used[i]) {
                continue;
            }
            front[i] = device.createTexture("afterglow colortex" + i + " a", TEXTURE_USAGE, formats[i], w, h, 1, 1);
            back[i] = device.createTexture("afterglow colortex" + i + " b", TEXTURE_USAGE, formats[i], w, h, 1, 1);
            frontView[i] = device.createTextureView(front[i]);
            backView[i] = device.createTextureView(back[i]);
            encoder.clearColorTexture(front[i], ZERO);
            encoder.clearColorTexture(back[i], ZERO);
        }
        depthCopy = device.createTexture("afterglow depth", TEXTURE_USAGE, GpuFormat.R32_FLOAT, w, h, 1, 1);
        depthCopyView = device.createTextureView(depthCopy);
        return true;
    }

    private void closeSizedTextures() {
        for (int i = 0; i < 8; i++) {
            closeQuietly(frontView[i]);
            closeQuietly(backView[i]);
            closeQuietly(front[i]);
            closeQuietly(back[i]);
            frontView[i] = null;
            backView[i] = null;
            front[i] = null;
            back[i] = null;
        }
        closeQuietly(depthCopyView);
        closeQuietly(depthCopy);
        depthCopyView = null;
        depthCopy = null;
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

    private void blit(CommandEncoder encoder, GpuTextureView from, CompiledRenderPipeline pipeline, GpuTextureView to) {
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        drawPass(encoder, "afterglow blit", pipeline, List.of(to), pass -> pass.setUniform("InSampler", from, nearest));
    }

    void captureDepth(CameraRenderState camera) {
        if (!ensureSize()) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        boolean zZeroToOne = device.getDeviceInfo().isZZeroToOne();
        DepthConvention convention = DepthConvention.detect(camera.projectionMatrix, zZeroToOne);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
            data.putFloat(0, convention.depthScale()).putFloat(4, convention.depthOffset()).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        drawPass(encoder, "afterglow depth", depthPipeline, List.of(depthCopyView), pass -> {
            pass.setUniform("InSampler", mainTarget.getDepthTextureView(), nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });

    }

    private FrameInputs readInputs(CameraRenderState camera, boolean zZeroToOne) {
        ClientLevel level = Minecraft.getInstance().level;
        long now = System.nanoTime();
        int eyeInWater = camera.fogType == FogType.WATER ? 1
            : camera.fogType == FogType.LAVA ? 2
            : camera.fogType == FogType.POWDER_SNOW ? 3 : 0;
        FrameInputs inputs = new FrameInputs(
            width, height,
            new Matrix4f(camera.projectionMatrix), zZeroToOne,
            new Matrix4f(camera.viewRotationMatrix),
            new Vector3f((float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z),
            camera.depthFar,
            level == null ? 6000L : level.getOverworldClockTime(),
            level == null ? 0f : level.getRainLevel(1.0f),
            eyeInWater,
            frameCounter++,
            (now - lastFrameNanos) / 1.0e9f,
            (float) ((now - startNanos) / 1.0e9 % 3600.0),
            0f, camera.depthFar, null, 0, 240, 0.5f, 192f);
        lastFrameNanos = now;
        return inputs;
    }

    /** Buffer 0's current contents: the game's main target until a program has written buffer 0 this frame. */
    private GpuTextureView colortex0() {
        return buffer0IsMain ? mainTarget.getColorTextureView() : frontView[0];
    }

    private boolean reads(CompiledProgram program, int buffer) {
        for (String sampler : program.samplers()) {
            if (SamplerNames.resolve(sampler) == buffer) {
                return true;
            }
        }
        return false;
    }

    void run() {
        if (currentState == null || pack.programs().isEmpty() || !ensureSize()) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        buffer0IsMain = true;
        boolean wroteMain = false;
        for (int p = 0; p < pack.programs().size(); p++) {
            CompiledProgram program = pack.programs().get(p);
            targetScratch.clear();
            if (program.isFinal()) {
                // final writes the main target; it cannot also sample it.
                if (buffer0IsMain && reads(program, 0)) {
                    blit(encoder, mainTarget.getColorTextureView(), blitToBuffer0, frontView[0]);
                    buffer0IsMain = false;
                }
                targetScratch.add(mainTarget.getColorTextureView());
                wroteMain = true;
            } else {
                for (int buffer : program.drawBuffers()) {
                    targetScratch.add(buffer == 0 && buffer0IsMain ? frontView[0] : backView[buffer]);
                }
            }
            drawProgram(encoder, program, programPipelines.get(p), targetScratch);
            if (!program.isFinal()) {
                for (int buffer : program.drawBuffers()) {
                    if (buffer == 0 && buffer0IsMain) {
                        buffer0IsMain = false;
                    } else {
                        flip(buffer);
                    }
                }
            }
        }
        if (!wroteMain && !buffer0IsMain) {
            blit(encoder, frontView[0], blitToMain, mainTarget.getColorTextureView());
        }
    }

    /** One program pass, with no lambda and no per-frame allocation. */
    private void drawProgram(CommandEncoder encoder, CompiledProgram program, CompiledRenderPipeline pipeline,
                             List<GpuTextureView> targets) {
        RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(PROGRAM_LABEL);
        for (int i = 0; i < targets.size(); i++) {
            descriptor.withColorAttachment(targets.get(i));
        }
        try (RenderPass pass = encoder.createRenderPass(descriptor.build())) {
            pass.setPipeline(pipeline);
            if (program.usesUniformBlock()) {
                pass.setUniform(UniformLayout.BLOCK_NAME, uniforms);
            }
            bindSamplers(pass, program);
            pass.draw(3, 1, 0, 0);
        }
    }

    private void bindSamplers(RenderPass pass, CompiledProgram program) {
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        for (String sampler : program.samplers()) {
            int buffer = SamplerNames.resolve(sampler);
            if (buffer >= 0) {
                pass.setUniform(sampler, buffer == 0 ? colortex0() : frontView[buffer], linear);
            } else if (buffer == SamplerNames.DEPTH) {
                pass.setUniform(sampler, depthCopyView, nearest);
            } else {
                pass.setUniform(sampler, blackView, nearest);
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
        GbufferPass.forget(this);
        closeSizedTextures();
        if (variants != null) {
            variants.close();
        }
        compiledPipelines.forEach(PassRunner::closeQuietly);
        compiledPipelines.clear();
        programPipelines.clear();
        closeQuietly(blackView);
        closeQuietly(black);
        closeQuietly(depthConfig);
        closeQuietly(uniforms);
    }
}
