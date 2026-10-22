package dev.afterglow.core;

/**
 * What packs are told about the player and the place they are in. blindness, nightVision and darknessFactor are
 * 0 to 1; moonPhase is 0 (full) to 7; biome is the number the BIOME_ macros give the biome at the camera;
 * temperature is that biome's; precipitation is 0 where nothing falls at the camera, 1 for rain, 2 for snow.
 * atlasWidth and atlasHeight are the block atlas's size (atlasSize), 0 before it is made. heldLight and
 * heldLight2 are the light levels (0 to 15) of the blocks in the player's main and off hand, 0 for anything else.
 * heldBlockId and heldBlockId2 are the pack's block.properties ids (less 10000) of those blocks, 0 for none: the
 * built-in pack colours a held light by them. thunderStrength is how far a thunderstorm has set in, 0 to 1.
 */
public record GameValues(float blindness, float nightVision, float darknessFactor,
                         int moonPhase, int biome, float temperature, int precipitation, int atlasWidth, int atlasHeight,
                         int heldLight, int heldLight2, int heldBlockId, int heldBlockId2,
                         float thunderStrength) {
    public static final GameValues NONE = new GameValues(0f, 0f, 0f, 0, 0, 0f, 0, 0, 0);

    /** Without anything held. */
    public GameValues(float blindness, float nightVision, float darknessFactor,
                      int moonPhase, int biome, float temperature, int precipitation, int atlasWidth, int atlasHeight) {
        this(blindness, nightVision, darknessFactor, moonPhase, biome, temperature, precipitation, atlasWidth, atlasHeight, 0, 0, 0, 0, 0f);
    }

    /** With the light of what is held, but not which block it is. */
    public GameValues(float blindness, float nightVision, float darknessFactor, int moonPhase, int biome,
                      float temperature, int precipitation, int atlasWidth, int atlasHeight, int heldLight, int heldLight2) {
        this(blindness, nightVision, darknessFactor, moonPhase, biome, temperature, precipitation, atlasWidth, atlasHeight,
            heldLight, heldLight2, 0, 0, 0f);
    }

    /** With the light of what is held and thunder, but not which block is held. */
    public GameValues(float blindness, float nightVision, float darknessFactor, int moonPhase, int biome,
                      float temperature, int precipitation, int atlasWidth, int atlasHeight, int heldLight, int heldLight2,
                      float thunderStrength) {
        this(blindness, nightVision, darknessFactor, moonPhase, biome, temperature, precipitation, atlasWidth, atlasHeight,
            heldLight, heldLight2, 0, 0, thunderStrength);
    }

    /** With which blocks are held, but no thunder. */
    public GameValues(float blindness, float nightVision, float darknessFactor, int moonPhase, int biome,
                      float temperature, int precipitation, int atlasWidth, int atlasHeight, int heldLight, int heldLight2,
                      int heldBlockId, int heldBlockId2) {
        this(blindness, nightVision, darknessFactor, moonPhase, biome, temperature, precipitation, atlasWidth, atlasHeight,
            heldLight, heldLight2, heldBlockId, heldBlockId2, 0f);
    }
}
