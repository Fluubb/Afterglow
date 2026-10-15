package dev.afterglow.core;

/**
 * What packs are told about the player and the place they are in. blindness, nightVision and darknessFactor are
 * 0 to 1; moonPhase is 0 (full) to 7; biome is the number the BIOME_ macros give the biome at the camera;
 * temperature is that biome's; precipitation is 0 where nothing falls at the camera, 1 for rain, 2 for snow.
 * atlasWidth and atlasHeight are the block atlas's size (atlasSize), 0 before it is made.
 */
public record GameValues(float blindness, float nightVision, float darknessFactor,
                         int moonPhase, int biome, float temperature, int precipitation, int atlasWidth, int atlasHeight) {
    public static final GameValues NONE = new GameValues(0f, 0f, 0f, 0, 0, 0f, 0, 0, 0);
}
