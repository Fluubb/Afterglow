package dev.afterglow.core;

/**
 * The kinds of draw a pack's gbuffer program can serve. Solid and cutout differ only by a shader define.
 * Translucent terrain is drawn in the second stage of the main pass, after the deferred programs.
 * The sky is drawn before the main pass and the hand after the level, each in a pass of its own. A kind has one
 * vertex layout: the sunrise has a vertex colour, the sun and moon a texture coordinate, the sky disc and stars neither.
 * Particles, rain and snow are drawn in the main pass with the game's particle vertex format: opaque particles in
 * its first stage, the rest in its second. Translucent entities are drawn in the second stage with the entity format.
 * Block entities (chests, signs, beds) are drawn with the entity format and the entity pipelines among the opaque
 * things; a pack's program for them is used for the draws the mod knows to be a block entity's.
 */
public enum DrawKind {
    TERRAIN(PassStage.OPAQUE, "terrain"),
    ENTITY(PassStage.OPAQUE, "entities"),
    TRANSLUCENT_TERRAIN(PassStage.TRANSLUCENT, "translucent terrain"),
    SKY_BASIC(PassStage.SKY, "the sky and stars"),
    SKY_SUNRISE(PassStage.SKY, "the sunrise"),
    SKY_TEXTURED(PassStage.SKY, "the sun and moon"),
    HAND(PassStage.HAND, "the hand"),
    PARTICLE(PassStage.OPAQUE, "particles"),
    TRANSLUCENT_PARTICLE(PassStage.TRANSLUCENT, "translucent particles"),
    WEATHER(PassStage.TRANSLUCENT, "rain and snow"),
    TRANSLUCENT_ENTITY(PassStage.TRANSLUCENT, "translucent entities"),
    BLOCK_ENTITY(PassStage.OPAQUE, "block entities");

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

    /** True for the kinds drawn with the game's entity vertex format, whose vertices carry an entity or block entity code. */
    public boolean entityFormat() {
        return this == ENTITY || this == TRANSLUCENT_ENTITY || this == HAND || this == BLOCK_ENTITY;
    }

    /** True for the kinds drawn with the game's particle vertex format: no normal, and an alpha test of its own. */
    public boolean particleFormat() {
        return this == PARTICLE || this == TRANSLUCENT_PARTICLE || this == WEATHER;
    }

    /**
     * True for the kinds added after packs were first loadable: a program standing in for one of them that cannot
     * draw it is not used for it. Terrain, entities and translucent terrain keep the strict rule.
     */
    public boolean standInMayFail() {
        return this != TERRAIN && this != ENTITY && this != TRANSLUCENT_TERRAIN;
    }

    /**
     * True for the kinds whose own programs were not loaded at all before they existed here: such a program that
     * cannot be used is skipped like a stand-in, so that a pack that worked keeps the programs it had.
     */
    public boolean anyProgramMayFail() {
        return particleFormat() || this == TRANSLUCENT_ENTITY || this == BLOCK_ENTITY;
    }
}
