package dev.afterglow.mod.sodium;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import dev.afterglow.mod.TerrainShadows;
import dev.afterglow.mod.sodium.mixin.SodiumWorldRendererAccessor;
import dev.afterglow.mod.sodium.mixin.UniformBufferManagerAccessor;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Iterator;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.gui.SodiumOptions;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Sodium's terrain drawn from the light. Sodium keeps one list of sections, the ones the camera can see, and one
 * set of draw commands per region made from it. The shadow map needs every section near the camera, seen or not,
 * with all of its faces: so the commands are made again from a list of our own for the length of the shadow pass,
 * and then once more from Sodium's list, as the frame found them.
 */
public final class SodiumShadows implements TerrainShadows {
    public static final SodiumShadows INSTANCE = new SodiumShadows();

    private final ObjectArrayList<ChunkRenderList> lists = new ObjectArrayList<>();
    private final ChunkRenderListIterable iterable = this::iterator;
    private SodiumWorldRenderer renderer;
    private ChunkRenderer chunks;
    private UniformBufferManager uniforms;
    private GpuBufferSlice shadowUniforms;
    private ChunkRenderMatrices matrices;
    private CameraTransform camera;
    private double cameraX;
    private double cameraY;
    private double cameraZ;
    private int frame;
    /**
     * Sodium's own setting. With it on, translucent sections are kept with an index buffer of their own (sorted for
     * the camera, which the shadow map does not mind) and drawn only through it: the shared quad indices draw none.
     */
    private boolean sorting;

    private SodiumShadows() {}

    private Iterator<ChunkRenderList> iterator(boolean reverse) {
        // The order only matters for what blends, and the shadow map does not blend.
        return lists.iterator();
    }

    @Override
    public boolean begin(double x, double y, double z, Matrix4fc modelView, Matrix4fc projection, int reachInSections) {
        renderer = SodiumWorldRenderer.instanceNullable();
        RenderSectionManager sections = renderer == null ? null : ((SodiumWorldRendererAccessor) renderer).afterglow$sections();
        uniforms = renderer == null ? null : ((SodiumWorldRendererAccessor) renderer).afterglow$uniforms();
        if (sections == null || uniforms == null) {
            return false;
        }
        chunks = sections.getChunkRenderer();
        sorting = ((SodiumWorldRendererAccessor) renderer).afterglow$translucencySorting();
        cameraX = x;
        cameraY = y;
        cameraZ = z;
        camera = new CameraTransform(x, y, z);
        matrices = new ChunkRenderMatrices(new Matrix4f(projection), new Matrix4f(modelView));
        collect(sections, reachInSections);

        // Every face: one turned away from the camera can still be the one the light meets first.
        SodiumOptions.PerformanceSettings performance = SodiumClientMod.options().performance;
        boolean faceCulling = performance.useBlockFaceCulling;
        performance.useBlockFaceCulling = false;
        try {
            chunks.prepare(iterable, camera, sorting);
        } finally {
            performance.useBlockFaceCulling = faceCulling;
        }

        // The frame's own uniforms, written already or not, are left exactly as they were.
        UniformBufferManagerAccessor access = (UniformBufferManagerAccessor) uniforms;
        boolean updated = access.afterglow$updated();
        GpuBufferSlice data = access.afterglow$data();
        try {
            access.afterglow$setUpdated(false);
            uniforms.update(matrices, FogParameters.NONE);
            shadowUniforms = uniforms.getUniformBuffer();
        } finally {
            access.afterglow$setUpdated(updated);
            access.afterglow$setData(data);
        }
        return true;
    }

    /** Every built section with something to draw within reach of the camera, at any height, region by region. */
    private void collect(RenderSectionManager sections, int reach) {
        lists.clear();
        frame++;
        int centreX = (int) Math.floor(cameraX) >> 4;
        int centreZ = (int) Math.floor(cameraZ) >> 4;
        dev.afterglow.core.SurfaceCull cull = dev.afterglow.mod.SurfaceHeights.INSTANCE.cull(centreX, centreZ, reach);
        for (RenderRegion region : sections.regions.getLoadedRegions()) {
            int originX = region.getChunkX();
            int originZ = region.getChunkZ();
            if (region.getResources() == null || originX > centreX + reach || originX + RenderRegion.REGION_WIDTH <= centreX - reach
                    || originZ > centreZ + reach || originZ + RenderRegion.REGION_LENGTH <= centreZ - reach) {
                continue;
            }
            ChunkRenderList list = new ChunkRenderList(region);
            list.reset(frame);
            for (int index = 0; index < RenderRegion.REGION_SIZE; index++) {
                if ((region.getSectionFlags(index) & 1) == 0) {
                    continue;
                }
                int dx = originX + LocalSectionIndex.unpackX(index) - centreX;
                int dz = originZ + LocalSectionIndex.unpackZ(index) - centreZ;
                if (dx >= -reach && dx <= reach && dz >= -reach && dz <= reach
                        && cull.keep(dx + centreX, region.getChunkY() + LocalSectionIndex.unpackY(index), dz + centreZ)) {
                    list.add(index);
                }
            }
            if (list.getSectionsWithGeometryCount() > 0) {
                // The commands kept for this region were made for the camera's list.
                region.clearAllCachedBatches();
                lists.add(list);
            }
        }
    }

    @Override
    public void draw(RenderPass pass, boolean translucent, GpuSampler atlasSampler) {
        if (translucent) {
            draw(pass, DefaultTerrainRenderPasses.TRANSLUCENT, atlasSampler);
        } else {
            draw(pass, DefaultTerrainRenderPasses.SOLID, atlasSampler);
            draw(pass, DefaultTerrainRenderPasses.CUTOUT, atlasSampler);
        }
    }

    private void draw(RenderPass pass, TerrainRenderPass terrain, GpuSampler atlasSampler) {
        chunks.render(matrices, iterable, terrain, camera, FogParameters.NONE, sorting, pass, atlasSampler, shadowUniforms,
            uniforms.getSectionTimeInfo(), null);
    }

    @Override
    public void end() {
        for (ChunkRenderList list : lists) {
            list.getRegion().clearAllCachedBatches();
        }
        lists.clear();
        shadowUniforms = null;
        // The camera's commands again, for the main pass that follows.
        if (renderer != null) {
            renderer.prepareChunkRendering(matrices, cameraX, cameraY, cameraZ);
        }
    }
}
