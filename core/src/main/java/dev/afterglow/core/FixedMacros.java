package dev.afterglow.core;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The standard macros that are the same on every machine: what OptiFine and Iris tell a pack about the renderer
 * that does not depend on the game's version, the operating system or the graphics card.
 */
public final class FixedMacros {
    private FixedMacros() {}

    public static Map<String, String> build() {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_RENDER_QUALITY", "1.0");
        macros.put("MC_SHADOW_QUALITY", "1.0");
        // What the hand's clip-space depth is scaled by; packs divide by it to get the hand's real depth back.
        macros.put("MC_HAND_DEPTH", String.valueOf(HandDepth.RANGE));
        // Normal and specular maps are on, as they are by default in OptiFine and Iris: `normals` reads as a flat
        // surface and `specular` as black, which is what a resource pack without those maps gives.
        macros.put("MC_NORMAL_MAP", "");
        macros.put("MC_SPECULAR_MAP", "");
        macros.putAll(RenderStage.macros());
        return macros;
    }
}
