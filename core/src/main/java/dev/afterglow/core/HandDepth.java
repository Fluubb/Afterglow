package dev.afterglow.core;

/**
 * Where the hand sits in the depth a pack reads. OptiFine and Iris draw the hand with its clip-space depth
 * scaled by 0.125, which puts it between 0.4375 and 0.5625 whatever is behind it; packs recognise the hand by
 * that range. Afterglow lets the game draw the hand into its own cleared depth and maps that depth afterwards.
 */
public final class HandDepth {
    public static final float NEAR = 0.4375f;
    public static final float RANGE = 0.125f;

    private HandDepth() {}

    /** legacyDepth is the hand pass's depth in the legacy convention: 0 at the near plane, 1 at the far plane. */
    public static float map(float legacyDepth) {
        return NEAR + legacyDepth * RANGE;
    }

    /**
     * A full-screen fragment stage: the world's depth (already in the legacy convention) where the hand pass left
     * its depth at the far value, the mapped hand depth elsewhere. Scale and Offset turn the hand pass's stored
     * depth into the legacy convention.
     */
    public static final String MERGE_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D WorldSampler;
        uniform sampler2D HandSampler;
        layout(std140) uniform DepthConfig {
            float Scale;
            float Offset;
        };
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;
        void main() {
            float hand = texture(HandSampler, texCoord).r * Scale + Offset;
            fragColor = hand < 1.0 ? vec4(%s + hand * %s) : texture(WorldSampler, texCoord);
        }
        """.formatted(NEAR, RANGE);
}
