package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.DrawKind;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Which pack program kind serves which pipeline. Vanilla's entries are registered here; an adapter for
 * another renderer registers its own pipelines with {@link #register}.
 */
public final class VanillaMapping {
    private static final Map<RenderPipeline, DrawKind> KINDS = new IdentityHashMap<>();

    static {
        register(RenderPipelines.SOLID_TERRAIN, DrawKind.TERRAIN);
        register(RenderPipelines.SOLID_TERRAIN_MULTIDRAW, DrawKind.TERRAIN);
        register(RenderPipelines.CUTOUT_TERRAIN, DrawKind.TERRAIN);
        register(RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW, DrawKind.TERRAIN);
        register(RenderPipelines.TRANSLUCENT_TERRAIN, DrawKind.TRANSLUCENT_TERRAIN);
        register(RenderPipelines.TRANSLUCENT_TERRAIN_MULTIDRAW, DrawKind.TRANSLUCENT_TERRAIN);
        register(RenderPipelines.ENTITY_SOLID, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_SOLID_Z_OFFSET_FORWARD, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT_CULL, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT_Z_OFFSET, DrawKind.ENTITY);
    }

    private VanillaMapping() {}

    public static void register(RenderPipeline pipeline, DrawKind kind) {
        KINDS.put(pipeline, kind);
    }

    public static DrawKind kindOf(RenderPipeline pipeline) {
        return KINDS.get(pipeline);
    }
}
