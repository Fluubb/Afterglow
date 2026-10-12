package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.DrawKind;
import dev.afterglow.core.RenderStage;
import net.minecraft.client.renderer.RenderPipelines;

/** Which render stage a pack's program is told it is drawing, for each of the game's draws. */
public final class RenderStages {
    /**
     * The part of the sky the game is drawing, set as it starts each one; null outside the sky pass, and when a
     * game update has moved those methods. The sun and the moon share a pipeline, so only this tells them apart.
     */
    public static RenderStage skyPart;

    private RenderStages() {}

    static RenderStage of(RenderPipeline pipeline, DrawKind kind) {
        return switch (kind) {
            case TERRAIN -> terrain(pipeline);
            case TRANSLUCENT_TERRAIN -> RenderStage.TERRAIN_TRANSLUCENT;
            case ENTITY, TRANSLUCENT_ENTITY -> RenderStage.ENTITIES;
            case BLOCK_ENTITY -> RenderStage.BLOCK_ENTITIES;
            case HAND -> RenderStage.HAND_SOLID;
            case PARTICLE, TRANSLUCENT_PARTICLE -> RenderStage.PARTICLES;
            case WEATHER -> RenderStage.RAIN_SNOW;
            case SKY_BASIC, SKY_SUNRISE, SKY_TEXTURED -> skyPart != null ? skyPart
                : pipeline == RenderPipelines.STARS ? RenderStage.STARS
                : pipeline == RenderPipelines.SUNRISE_SUNSET ? RenderStage.SUNSET
                : pipeline == RenderPipelines.CELESTIAL ? RenderStage.SUN : RenderStage.SKY;
        };
    }

    /** The stage of a terrain pipeline, in the main pass or the shadow pass. */
    static RenderStage terrain(RenderPipeline pipeline) {
        return pipeline == RenderPipelines.CUTOUT_TERRAIN || pipeline == RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW
                || SodiumPipelines.cutout(pipeline)
            ? RenderStage.TERRAIN_CUTOUT
            : pipeline == RenderPipelines.TRANSLUCENT_TERRAIN || pipeline == RenderPipelines.TRANSLUCENT_TERRAIN_MULTIDRAW
                ? RenderStage.TERRAIN_TRANSLUCENT : RenderStage.TERRAIN_SOLID;
    }
}
