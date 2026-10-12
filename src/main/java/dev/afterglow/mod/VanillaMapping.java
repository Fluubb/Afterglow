package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.DrawKind;
import dev.afterglow.core.PassStage;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Which pack program kind serves which pipeline, in which stage of the frame. Vanilla's entries are registered
 * here; an adapter for another renderer registers its own pipelines with {@link #register}.
 */
public final class VanillaMapping {
    private static final Map<PassStage, Map<RenderPipeline, DrawKind>> KINDS = new EnumMap<>(PassStage.class);

    /**
     * Shader flags of entity pipelines that a pack's program has no counterpart for: the dissolve of a dying
     * dragon, emissive layers and eyes, the enchantment glint, and a scrolling texture (wind, energy swirls).
     * Declared before the static block that reads it.
     */
    private static final Set<String> SPECIAL_DEFINES = Set.of("DISSOLVE", "EMISSIVE", "GLINT", "APPLY_TEXTURE_MATRIX");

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
        // Opaque particles are drawn with solid features, translucent ones and the weather after translucent terrain.
        register(RenderPipelines.OPAQUE_PARTICLE, DrawKind.PARTICLE);
        register(RenderPipelines.TRANSLUCENT_PARTICLE, DrawKind.TRANSLUCENT_PARTICLE);
        register(RenderPipelines.WEATHER, DrawKind.WEATHER);
        // In the hand's pass the arm and what it holds are the pack's hand program's, whatever the pipeline; after
        // the deferred programs, what blends is the pack's translucent entity program's. Pipelines whose shader does
        // more than draw a lit texture keep the game's.
        List<String> hand = new ArrayList<>();
        List<String> translucent = new ArrayList<>();
        List<String> opaque = new ArrayList<>();
        for (RenderPipeline pipeline : allPipelines()) {
            if (plainEntity(pipeline)) {
                register(pipeline, DrawKind.HAND);
                hand.add(pipeline.getLocation().getPath());
                if (pipeline.getColorTargetStates().get(0).blendFunction().isPresent()) {
                    register(pipeline, DrawKind.TRANSLUCENT_ENTITY);
                    translucent.add(pipeline.getLocation().getPath());
                } else if (kindOf(pipeline, PassStage.OPAQUE) == null) {
                    // What does not blend is the pack's entity program's among the opaque things too: the item
                    // pipeline draws chests, beds and other block entities, dropped items and item frames.
                    register(pipeline, DrawKind.ENTITY);
                    opaque.add(pipeline.getLocation().getPath());
                }
            }
        }
        AfterglowMod.LOGGER.info("Entity pipelines the hand program draws: {}; the translucent entity program: {}; the entity program, besides the entity pipelines: {}", hand, translucent, opaque);
    }

    private static List<RenderPipeline> allPipelines() {
        List<RenderPipeline> all = new ArrayList<>();
        for (Field field : RenderPipelines.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == RenderPipeline.class) {
                try {
                    all.add((RenderPipeline) field.get(null));
                } catch (IllegalAccessException | RuntimeException e) {
                    // Not readable: the game draws it.
                }
            }
        }
        return all;
    }

    /** An entity-format pipeline that only draws a lit texture: the shaders of the solid entity or the item pipeline. */
    static boolean plainEntity(RenderPipeline pipeline) {
        if (!pipeline.getVertexFormatBindings().equals(RenderPipelines.ENTITY_SOLID.getVertexFormatBindings())
                || pipeline.getColorTargetStates().size() != 1) {
            return false;
        }
        boolean shaders = pipeline.getShaders().equals(RenderPipelines.ENTITY_SOLID.getShaders())
            || pipeline.getShaders().equals(RenderPipelines.ITEM_CUTOUT.getShaders());
        return shaders && pipeline.getShaderDefines().flags().stream().noneMatch(SPECIAL_DEFINES::contains);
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
