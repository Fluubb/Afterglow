package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.DrawKind;
import dev.afterglow.core.PassStage;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Which pack program kind serves which pipeline, in which stage of the frame. Vanilla's entries are registered
 * here; an adapter for another renderer registers its own pipelines with {@link #register}.
 */
public final class VanillaMapping {
    private static final Map<PassStage, Map<RenderPipeline, DrawKind>> KINDS = new EnumMap<>(PassStage.class);

    static {
        for (PassStage stage : PassStage.values()) {
            KINDS.put(stage, new IdentityHashMap<>());
        }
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
        // The End's sky has a vertex colour as well as a texture coordinate, which no sky layout has: the game draws it.
        register(RenderPipelines.SKY, DrawKind.SKY_BASIC);
        register(RenderPipelines.STARS, DrawKind.SKY_BASIC);
        register(RenderPipelines.SUNRISE_SUNSET, DrawKind.SKY_SUNRISE);
        register(RenderPipelines.CELESTIAL, DrawKind.SKY_TEXTURED);
        // In the hand's pass the arm and what it holds are the pack's hand program's, whatever the pipeline,
        // as long as the vertices are the entity format that program is compiled for.
        for (RenderPipeline pipeline : List.of(RenderPipelines.ENTITY_SOLID, RenderPipelines.ENTITY_CUTOUT,
                RenderPipelines.ENTITY_CUTOUT_CULL, RenderPipelines.ENTITY_TRANSLUCENT, RenderPipelines.ENTITY_TRANSLUCENT_CULL,
                RenderPipelines.ITEM_CUTOUT, RenderPipelines.ITEM_TRANSLUCENT)) {
            if (pipeline.getVertexFormatBindings().equals(RenderPipelines.ENTITY_SOLID.getVertexFormatBindings())) {
                register(pipeline, DrawKind.HAND);
            }
        }
    }

    private VanillaMapping() {}

    /** Registers a pipeline for the stage its kind is drawn in. */
    public static void register(RenderPipeline pipeline, DrawKind kind) {
        KINDS.get(kind.stage()).put(pipeline, kind);
    }

    /** The kind a pipeline draws in one stage, or null when the game's own shader stays. */
    public static DrawKind kindOf(RenderPipeline pipeline, PassStage stage) {
        return KINDS.get(stage).get(pipeline);
    }
}
