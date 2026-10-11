package dev.afterglow.core;

/**
 * The kinds of draw a pack's gbuffer program can serve. Solid and cutout differ only by a shader define.
 * Translucent terrain is drawn in the second stage of the main pass, after the deferred programs.
 * The sky is drawn before the main pass and the hand after the level, each in a pass of its own. A kind has one
 * vertex layout: the sunrise has a vertex colour, the sun and moon a texture coordinate, the sky disc and stars neither.
 */
public enum DrawKind {
    TERRAIN(PassStage.OPAQUE, "terrain"),
    ENTITY(PassStage.OPAQUE, "entities"),
    TRANSLUCENT_TERRAIN(PassStage.TRANSLUCENT, "translucent terrain"),
    SKY_BASIC(PassStage.SKY, "the sky and stars"),
    SKY_SUNRISE(PassStage.SKY, "the sunrise"),
    SKY_TEXTURED(PassStage.SKY, "the sun and moon"),
    HAND(PassStage.HAND, "the hand");

    private final PassStage stage;
    private final String description;

    DrawKind(PassStage stage, String description) {
        this.stage = stage;
        this.description = description;
    }

    public PassStage stage() {
        return stage;
    }

    /** For messages: what this kind draws. */
    public String description() {
        return description;
    }

    /** True for the kinds drawn with the terrain vertex format. */
    public boolean isTerrain() {
        return this == TERRAIN || this == TRANSLUCENT_TERRAIN;
    }

    public boolean translucent() {
        return stage == PassStage.TRANSLUCENT;
    }

    public boolean isSky() {
        return stage == PassStage.SKY;
    }
}
