package dev.afterglow.mod;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.core.FrameState;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import dev.afterglow.core.PackException;
import dev.afterglow.core.SamplerNames;
import dev.afterglow.core.ShadowSettings;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.joml.Vector4fc;

/**
 * Draws terrain from the light into the shadow map, once per frame, before the game's main pass opens.
 * shadowtex0 is the pass's depth with everything in it; shadowtex1 is a copy taken before translucent terrain.
 */
public final class ShadowPass implements AutoCloseable {
    /** The shadow pass whose render pass is open right now, or null. Pipelines bound meanwhile are its variants. */
    public static ShadowPass active;

    private static final int USAGE = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
        | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
    /** Light that passed through nothing keeps its colour. */
    private static final Optional<Vector4fc> CLEAR_WHITE = Optional.of(new Vector4f(1f, 1f, 1f, 1f));
    private static final Supplier<String> LABEL = () -> "afterglow shadow";

    private final PassRunner runner;
    private final ShadowSettings settings;
    private ShadowVariants variants;
    private final ProjectionMatrixBuffer projection = new ProjectionMatrixBuffer("afterglow shadow");
    private GpuTexture depth;
    private GpuTextureView depthView;
    private GpuTexture depthOpaque;
    private GpuTextureView depthOpaqueView;
    private final GpuTexture[] color = new GpuTexture[2];
    private final GpuTextureView[] colorView = new GpuTextureView[2];
    /** A spare copy of each shadow colour target, for the pack's fragment shadowcomp programs to write; else null. */
    private final GpuTexture[] colorBack = new GpuTexture[2];
    private final GpuTextureView[] colorBackView = new GpuTextureView[2];
    private final GpuFormat[] colorFormat = new GpuFormat[2];
    private final ObjectArrayList<RenderSection> casters = new ObjectArrayList<>();
    private final ObjectArrayList<RenderSection> saved = new ObjectArrayList<>();
    private final BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
    private final Matrix4f projectionScratch = new Matrix4f();
    /** True once the map has been drawn at least once: before that it holds nothing a pack may read. */
    private boolean drawn;
    private final EntityShadows entities = new EntityShadows();

    ShadowPass(PassRunner runner, GpuDevice device, GbufferProgram program, ShadowSettings settings, int generation)
            throws PackException {
        this.runner = runner;
        this.settings = settings;
        try {
            int size = settings.resolution();
            depth = device.createTexture("afterglow shadowtex0", USAGE, GpuFormat.D32_FLOAT, size, size, 1, 1);
            depthView = device.createTextureView(depth);
            depthOpaque = device.createTexture("afterglow shadowtex1", USAGE, GpuFormat.R32_FLOAT, size, size, 1, 1);
            depthOpaqueView = device.createTextureView(depthOpaque);
            GpuFormat[] formats = {GpuFormat.valueOf(settings.color0Format().name()), GpuFormat.valueOf(settings.color1Format().name())};
            for (int i = 0; i < 2; i++) {
                colorFormat[i] = formats[i];
                color[i] = device.createTexture("afterglow shadowcolor" + i, USAGE, formats[i], size, size, 1, 1);
                colorView[i] = device.createTextureView(color[i]);
            }
            variants = new ShadowVariants(program, formats[0], formats[1], generation, device.getDeviceInfo().isZZeroToOne());
            variants.warm();
        } catch (PackException | RuntimeException e) {
            // Nothing half-built may outlive a failed set-up: the pack keeps running without its shadow pass.
            close();
            throw e;
        }
    }

    public VariantSource variants() {
        return variants;
    }

    public PassRunner runner() {
        return runner;
    }

    /** True when a draw with this pipeline is left out of the shadow pass (see ShadowVariants.skips). */
    public boolean skips(com.mojang.renderpearl.api.pipeline.RenderPipeline pipeline) {
        return variants.skips(pipeline);
    }

    /** Prepares this frame's entities for the shadow pass, while the game still has their render states. */
    void prepareEntities(LevelRenderer level, net.minecraft.client.renderer.state.level.LevelRenderState levelState,
                         FrameState state, dev.afterglow.core.PackSettings settings) {
        entities.prepare(level, levelState, state.shadowModelView(), settings);
    }

    boolean drawn() {
        return drawn;
    }

    /** Makes the spare copies of the shadow colour targets. Called once, when the pack has fragment shadowcomp programs. */
    void enableComposites(GpuDevice device) {
        int size = settings.resolution();
        for (int i = 0; i < 2; i++) {
            if (colorBack[i] == null) {
                colorBack[i] = device.createTexture("afterglow shadowcolor" + i + " b", USAGE, colorFormat[i], size, size, 1, 1);
                colorBackView[i] = device.createTextureView(colorBack[i]);
            }
        }
    }

    GpuFormat colorFormat(int target) {
        return colorFormat[target];
    }

    /** The spare copy of a shadow colour target: what a fragment shadowcomp program draws into. */
    GpuTextureView backView(int target) {
        return colorBackView[target];
    }

    /** The spare copy becomes the shadow colour target every reader sees, and the old one the spare. */
    void flip(int target) {
        GpuTexture texture = color[target];
        color[target] = colorBack[target];
        colorBack[target] = texture;
        GpuTextureView view = colorView[target];
        colorView[target] = colorBackView[target];
        colorBackView[target] = view;
    }

    /** The texture behind a shadow sampler slot. */
    GpuTextureView view(int slot) {
        return switch (slot) {
            case SamplerNames.SHADOW_DEPTH0 -> depthView;
            case SamplerNames.SHADOW_DEPTH1 -> depthOpaqueView;
            case SamplerNames.SHADOW_COLOR0 -> colorView[0];
            default -> colorView[1];
        };
    }

    /**
     * Draws the map. The game's list of visible sections is lent our own for the length of one preparation call
     * and its projection replaced for the length of the pass; both are put back whatever happens.
     */

    void render(LevelRenderer level, CommandEncoder encoder, FrameState state, double cameraX, double cameraY, double cameraZ) {
        TerrainShadows other = SodiumPipelines.shadows();
        if (other != null) {
            renderOther(other, encoder, state, cameraX, cameraY, cameraZ);
            return;
        }
        collectCasters(level.viewArea());
        Matrix4f modelView = new Matrix4f(state.shadowModelView());
        ObjectArrayList<RenderSection> visible = level.visibleSections();
        saved.clear();
        saved.addAll(visible);
        ChunkSectionsToRender prepared;
        visible.clear();
        visible.addAll(casters);
        try {
            prepared = level.isChunkRenderingUsingMultiDrawIndirect()
                ? level.prepareChunkRendersIndirect(modelView, false) : level.prepareChunkRenders(modelView, false);
        } finally {
            visible.clear();
            visible.addAll(saved);
            saved.clear();
            casters.clear();
        }

        GpuTextureView atlas = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        RenderSystem.backupProjectionMatrix();
        active = this;
        try {
            // The pack's shadow program un-projects ftransform() with the shadow matrices: it must be given exactly those.
            RenderSystem.setProjectionMatrix(projection.getBuffer(projectionScratch.set(state.shadowProjection())),
                ProjectionType.ORTHOGRAPHIC);
            runner.timeBegin("shadowOpaque");
            try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(LABEL)
                    .withColorAttachment(colorView[0], CLEAR_WHITE).withColorAttachment(colorView[1], CLEAR_WHITE)
                    .withDepthAttachment(depthView, OptionalDouble.of(1.0)).build())) {
                RenderSystem.bindDefaultUniforms(pass);
                prepared.renderGroup(ChunkSectionLayerGroup.OPAQUE, pass, sampler, atlas, false);
                entities.draw(pass);
            }
            runner.timeEnd("shadowOpaque");
            runner.copyShadowDepth(encoder, depthView, depthOpaqueView);
            runner.timeBegin("shadowTranslucent");
            try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(LABEL)
                    .withColorAttachment(colorView[0]).withColorAttachment(colorView[1])
                    .withDepthAttachment(depthView, OptionalDouble.empty()).build())) {
                RenderSystem.bindDefaultUniforms(pass);
                prepared.renderGroup(ChunkSectionLayerGroup.TRANSLUCENT, pass, sampler, atlas, false);
            }
            runner.timeEnd("shadowTranslucent");
            drawn = true;
        } finally {
            active = null;
            RenderSystem.restoreProjectionMatrix();
            entities.finish();
        }
    }

    /** The same two passes, with another renderer's terrain in them. */
    private void renderOther(TerrainShadows other, CommandEncoder encoder, FrameState state, double cameraX, double cameraY, double cameraZ) {
        int reach = (int) Math.ceil(settings.renderDistance() / 16f) + 1;
        if (!other.begin(cameraX, cameraY, cameraZ, state.shadowModelView(), state.shadowProjection(), reach)) {
            return;
        }
        GpuTextureView atlas = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        // The other renderer brings its own matrices; the game's entities read the game's projection, which
        // cannot be written once a pass is open.
        RenderSystem.backupProjectionMatrix();
        active = this;
        try {
            RenderSystem.setProjectionMatrix(projection.getBuffer(projectionScratch.set(state.shadowProjection())),
                ProjectionType.ORTHOGRAPHIC);
            runner.timeBegin("shadowOpaque");
            try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(LABEL)
                    .withColorAttachment(colorView[0], CLEAR_WHITE).withColorAttachment(colorView[1], CLEAR_WHITE)
                    .withDepthAttachment(depthView, OptionalDouble.of(1.0)).build())) {
                other.draw(pass, false, sampler);
                entities.draw(pass);
            }
            runner.timeEnd("shadowOpaque");
            runner.copyShadowDepth(encoder, depthView, depthOpaqueView);
            runner.timeBegin("shadowTranslucent");
            try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(LABEL)
                    .withColorAttachment(colorView[0]).withColorAttachment(colorView[1])
                    .withDepthAttachment(depthView, OptionalDouble.empty()).build())) {
                other.draw(pass, true, sampler);
            }
            runner.timeEnd("shadowTranslucent");
            drawn = true;
        } finally {
            active = null;
            RenderSystem.restoreProjectionMatrix();
            other.end();
            entities.finish();
        }
    }

    /** Every section with something to draw within the pack's shadow distance of the camera, at any height. */
    private void collectCasters(ViewArea area) {
        casters.clear();
        SectionPos centre = area.getCameraSectionPos();
        int reach = (int) Math.ceil(settings.renderDistance() / 16f) + 1;
        dev.afterglow.core.SurfaceCull cull = SurfaceHeights.INSTANCE.cull(centre.x(), centre.z(), reach);
        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                for (int y = area.minSectionY(); y <= area.maxSectionY(); y++) {
                    scratch.set((centre.x() + x) << 4, y << 4, (centre.z() + z) << 4);
                    // Null outside the loaded area: a render distance shorter than the shadow distance is normal.
                    RenderSection section = area.getRenderSectionAt(scratch);
                    if (section != null && section.getSectionMesh().hasRenderableLayers()
                            && cull.keep(centre.x() + x, y, centre.z() + z)) {
                        casters.add(section);
                    }
                }
            }
        }
    }

    @Override
    public void close() {
        if (active == this) {
            active = null;
        }
        if (variants != null) {
            variants.close();
        }
        entities.close();
        for (AutoCloseable resource : new AutoCloseable[] {depthView, depth, depthOpaqueView, depthOpaque,
                colorView[0], color[0], colorView[1], color[1],
                colorBackView[0], colorBack[0], colorBackView[1], colorBack[1], projection}) {
            if (resource != null) {
                try {
                    resource.close();
                } catch (Exception e) {
                    AfterglowMod.LOGGER.error("Error releasing a shadow resource", e);
                }
            }
        }
    }
}
