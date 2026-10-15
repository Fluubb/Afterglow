package dev.afterglow.core;

import java.util.Locale;
import java.util.Optional;

/**
 * The formats a pack may give an image (`image.NAME = ... <internalFormat> ...`), named as OpenGL and Iris name
 * them. Three-component formats are missing on purpose: neither GLSL image formats nor Vulkan storage images have
 * them. glsl() is the format qualifier of an image declaration.
 */
public enum ImageFormat {
    R8(Kind.FLOAT, 1), R8_SNORM(Kind.FLOAT, 1), R8I(Kind.INT, 1), R8UI(Kind.UINT, 1),
    RG8(Kind.FLOAT, 2), RG8_SNORM(Kind.FLOAT, 2), RG8I(Kind.INT, 2), RG8UI(Kind.UINT, 2),
    RGBA8(Kind.FLOAT, 4), RGBA8_SNORM(Kind.FLOAT, 4), RGBA8I(Kind.INT, 4), RGBA8UI(Kind.UINT, 4),
    RGB10_A2(Kind.FLOAT, 4), RGB10_A2UI(Kind.UINT, 4),
    R16(Kind.FLOAT, 2), R16_SNORM(Kind.FLOAT, 2), R16I(Kind.INT, 2), R16UI(Kind.UINT, 2), R16F(Kind.FLOAT, 2),
    RG16(Kind.FLOAT, 4), RG16_SNORM(Kind.FLOAT, 4), RG16I(Kind.INT, 4), RG16UI(Kind.UINT, 4), RG16F(Kind.FLOAT, 4),
    RGBA16(Kind.FLOAT, 8), RGBA16_SNORM(Kind.FLOAT, 8), RGBA16I(Kind.INT, 8), RGBA16UI(Kind.UINT, 8), RGBA16F(Kind.FLOAT, 8),
    R32I(Kind.INT, 4), R32UI(Kind.UINT, 4), R32F(Kind.FLOAT, 4),
    RG32I(Kind.INT, 8), RG32UI(Kind.UINT, 8), RG32F(Kind.FLOAT, 8),
    RGBA32I(Kind.INT, 16), RGBA32UI(Kind.UINT, 16), RGBA32F(Kind.FLOAT, 16),
    R11F_G11F_B10F(Kind.FLOAT, 4);

    /** What a texel reads as in a shader: a float, signed or unsigned integer image or sampler. */
    public enum Kind { FLOAT, INT, UINT }

    private final Kind kind;
    private final int bytes;

    ImageFormat(Kind kind, int bytes) {
        this.kind = kind;
        this.bytes = bytes;
    }

    public Kind kind() {
        return kind;
    }

    /** Bytes in one texel. */
    public int bytes() {
        return bytes;
    }

    public String glsl() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The format a pack names, in any case; the bare `rgba` of older packs is RGBA8, as in OpenGL. */
    public static Optional<ImageFormat> byName(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (upper.equals("RGBA")) {
            return Optional.of(RGBA8);
        }
        for (ImageFormat format : values()) {
            if (format.name().equals(upper)) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }
}
