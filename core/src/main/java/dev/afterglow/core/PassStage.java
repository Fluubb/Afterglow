package dev.afterglow.core;

/** The passes of the game's frame a pack's gbuffer programs draw in, in frame order. Each has its own attachments. */
public enum PassStage {
    SKY,
    OPAQUE,
    TRANSLUCENT,
    HAND;

    /** True for the stages drawn after opaque geometry: their programs may read the depth captured before them. */
    public boolean afterOpaque() {
        return this == TRANSLUCENT || this == HAND;
    }
}
