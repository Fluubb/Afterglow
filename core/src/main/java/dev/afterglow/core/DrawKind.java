package dev.afterglow.core;

/** The kinds of draw a pack's gbuffer program can serve. Solid and cutout differ only by a shader define. */
public enum DrawKind {
    TERRAIN,
    ENTITY
}
