package dev.afterglow.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What a geometry program is drawing, as the renderStage uniform tells it: the numbers are those of the
 * MC_RENDER_STAGE_ macros, in the order OptiFine and Iris define them. A draw has one stage for as long as its
 * pipeline is bound, so the value is compiled in: the rewriter turns the uniform into the constant
 * AFTERGLOW_RENDER_STAGE, which is NONE unless whoever compiles the source defines it after the #version line.
 */
public enum RenderStage {
    NONE, SKY, SUNSET, CUSTOM_SKY, SUN, MOON, STARS, VOID, TERRAIN_SOLID, TERRAIN_CUTOUT_MIPPED, TERRAIN_CUTOUT,
    ENTITIES, BLOCK_ENTITIES, DESTROY, OUTLINE, DEBUG, HAND_SOLID, TERRAIN_TRANSLUCENT, TRIPWIRE, PARTICLES, CLOUDS,
    RAIN_SNOW, WORLD_BORDER, HAND_TRANSLUCENT;

    public static final String CONSTANT = "AFTERGLOW_RENDER_STAGE";

    /** MC_RENDER_STAGE_NONE and the rest, for the macros a pack is read with. */
    public static Map<String, String> macros() {
        Map<String, String> macros = new LinkedHashMap<>();
        for (RenderStage stage : values()) {
            macros.put("MC_RENDER_STAGE_" + stage.name(), String.valueOf(stage.ordinal()));
        }
        return macros;
    }

    /** True when a rewritten source reads the stage. */
    public static boolean readBy(String source) {
        return source.contains(CONSTANT);
    }

    /** A rewritten source with this stage compiled in. */
    public String defineIn(String source) {
        int firstLine = source.indexOf('\n') + 1;
        return source.substring(0, firstLine) + "#define " + CONSTANT + " " + ordinal() + "\n" + source.substring(firstLine);
    }
}
