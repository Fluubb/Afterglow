package dev.afterglow.core;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Constant names match com.mojang.blaze3d.GpuFormat. Three-channel formats widen to four channels. */
public enum BufferFormat {
    RGBA8_UNORM("RGBA8", "RGB8"),
    RGBA16_UNORM("RGBA16", "RGB16"),
    RGBA16_FLOAT("RGBA16F", "RGB16F"),
    RGBA32_FLOAT("RGBA32F", "RGB32F"),
    RGBA8_SNORM("RGBA8_SNORM", "RGB8_SNORM"),
    RGBA16_SNORM("RGBA16_SNORM", "RGB16_SNORM"),
    R8_UNORM("R8"),
    RG8_UNORM("RG8"),
    R16_UNORM("R16"),
    RG16_UNORM("RG16"),
    R16_FLOAT("R16F"),
    RG16_FLOAT("RG16F"),
    R32_FLOAT("R32F"),
    RG32_FLOAT("RG32F"),
    RG11B10_FLOAT("R11F_G11F_B10F"),
    RGB10A2_UNORM("RGB10_A2");

    private final List<String> legacyNames;

    BufferFormat(String... legacyNames) {
        this.legacyNames = List.of(legacyNames);
    }

    public static Optional<BufferFormat> byLegacyName(String name) {
        return Arrays.stream(values()).filter(f -> f.legacyNames.contains(name)).findFirst();
    }
}
