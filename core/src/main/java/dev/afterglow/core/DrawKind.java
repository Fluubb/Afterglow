package dev.afterglow.core;

/**
 * The kinds of draw a pack's gbuffer program can serve. Solid and cutout differ only by a shader define.
 * Translucent terrain is drawn in the second stage of the main pass, after the deferred programs.
 */
public enum DrawKind {
    TERRAIN,
    ENTITY,
    TRANSLUCENT_TERRAIN;

    /** True for the kinds drawn with the terrain vertex format. */
    public boolean isTerrain() {
        return this != ENTITY;
    }

    public boolean translucent() {
        return this == TRANSLUCENT_TERRAIN;
    }
}
