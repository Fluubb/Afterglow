package dev.afterglow.core;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Constant names match com.mojang.blaze3d.GpuFormat. Three-channel formats widen to four channels, and a format
 * with fewer bits than the game has a format for takes the next one up that holds everything it could.
 */
public enum BufferFormat {
    RGBA8_UNORM("RGBA8", "RGB8", "R3_G3_B2", "RGB4", "RGB5", "RGB565", "RGBA2", "RGBA4", "RGB5_A1"),
    RGBA16_UNORM("RGBA16", "RGB16", "RGB12", "RGBA12", "RGB10"),
    RGBA16_FLOAT("RGBA16F", "RGB16F"),
    RGBA32_FLOAT("RGBA32F", "RGB32F"),
    RGBA8_SNORM("RGBA8_SNORM", "RGB8_SNORM", "R8_SNORM", "RG8_SNORM"),
    RGBA16_SNORM("RGBA16_SNORM", "RGB16_SNORM", "R16_SNORM", "RG16_SNORM"),
    R8_UNORM("R8"),
    RG8_UNORM("RG8"),
    R16_UNORM("R16"),
    RG16_UNORM("RG16"),
    R16_FLOAT("R16F"),
    RG16_FLOAT("RG16F"),
    R32_FLOAT("R32F"),
    RG32_FLOAT("RG32F"),
    RG11B10_FLOAT("R11F_G11F_B10F", "RGB9_E5"),
    RGB10A2_UNORM("RGB10_A2"),
    // Integer buffers (Noble, Rethinking Voxels, Shrimple): sampled nearest, never blended, no mipmaps.
    R8_UINT("R8UI"), RG8_UINT("RG8UI"), RGBA8_UINT("RGBA8UI", "RGB8UI"),
    R8_SINT("R8I"), RG8_SINT("RG8I"), RGBA8_SINT("RGBA8I", "RGB8I"),
    R16_UINT("R16UI"), RG16_UINT("RG16UI"), RGBA16_UINT("RGBA16UI", "RGB16UI"),
    R16_SINT("R16I"), RG16_SINT("RG16I"), RGBA16_SINT("RGBA16I", "RGB16I"),
    R32_UINT("R32UI"), RG32_UINT("RG32UI"), RGBA32_UINT("RGBA32UI", "RGB32UI"),
    R32_SINT("R32I"), RG32_SINT("RG32I"), RGBA32_SINT("RGBA32I", "RGB32I"),
    RGB10A2_UINT("RGB10_A2UI");

    private final List<String> legacyNames;

    BufferFormat(String... legacyNames) {
        this.legacyNames = List.of(legacyNames);
    }

    /** True for the integer formats: read through usampler2D or isampler2D, nearest only, never blended. */
    public boolean integer() {
        return name().endsWith("_UINT") || name().endsWith("_SINT");
    }

    public static Optional<BufferFormat> byLegacyName(String name) {
        return Arrays.stream(values()).filter(f -> f.legacyNames.contains(name)).findFirst();
    }
}
