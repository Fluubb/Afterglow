package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.DrawKind;
import dev.afterglow.core.PassStage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

/**
 * Sodium's terrain pipelines, told from the game's by their names. Nothing here touches a class of Sodium's, so
 * it is safe to load without Sodium.
 */
public final class SodiumPipelines {
    public static final boolean INSTALLED = FabricLoader.getInstance().isModLoaded("sodium");

    /** Set by the hook that gives Sodium Afterglow's vertex type: without it a pack's program cannot read a vertex. */
    public static volatile boolean vertexTypeApplied;

    private SodiumPipelines() {}

    /** The kind one of Sodium's pipelines draws in a stage, or null for any other pipeline. */
    static DrawKind kindOf(RenderPipeline pipeline, PassStage stage) {
        if (!INSTALLED || !vertexTypeApplied) {
            return null;
        }
        Identifier location = pipeline.getLocation();
        if (location == null || !location.getNamespace().equals("sodium")) {
            return null;
        }
        DrawKind kind = switch (location.getPath()) {
            case "pipeline/solid_terrain", "pipeline/cutout_terrain" -> DrawKind.TERRAIN;
            case "pipeline/translucent_terrain" -> DrawKind.TRANSLUCENT_TERRAIN;
            default -> null;
        };
        // Its pipelines for order-independent transparency have several colour targets and keep its own shader.
        return kind != null && kind.stage() == stage && pipeline.getColorTargetStates().size() == 1 ? kind : null;
    }

    /** True for any of Sodium's three terrain pipelines, once its vertex carries what a pack reads. */
    static boolean terrain(RenderPipeline pipeline) {
        return kindOf(pipeline, PassStage.OPAQUE) != null || kindOf(pipeline, PassStage.TRANSLUCENT) != null;
    }

    /** What draws Sodium's terrain into the shadow map, or null when the game's own terrain is the one to draw. */
    static TerrainShadows shadows() {
        return INSTALLED && vertexTypeApplied ? dev.afterglow.mod.sodium.SodiumShadows.INSTANCE : null;
    }

    /** True for Sodium's pipeline for cutout terrain. */
    static boolean cutout(RenderPipeline pipeline) {
        Identifier location = pipeline.getLocation();
        return INSTALLED && location != null && location.getNamespace().equals("sodium")
            && location.getPath().equals("pipeline/cutout_terrain");
    }
}
