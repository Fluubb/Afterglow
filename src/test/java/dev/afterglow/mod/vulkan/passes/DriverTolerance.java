package dev.afterglow.mod.vulkan.passes;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * How CloudMarchDeviceTest compares the native pass's images with the pack's GLSL. The two are the same maths
 * compiled by two compilers (slangc, glslang) into differently shaped SPIR-V, which a driver compiles again: on Mesa
 * 25.2.8's llvmpipe every texel came out the same to the bit, on Mesa 26.0.8's one distance in one texel of one case
 * differed by 0.002 % (2026-11-24; a step of the march rounded differently, and the port was not wrong). So a few
 * texels may differ, by a little:
 *   - at most MAX_TEXELS texels of an image, each channel within 0.1 % of the GLSL's (or 1e-6 near zero);
 *   - never a marker: in the distance images 1e6 (no cloud) and -1 (covered) are not distances, and NaN or an
 *     infinity is not a value to be near.
 * A mistake in the port shows in far more texels: every mutation tried in the port (Bayer order, a cumulus constant,
 * the light reads, the history weight, the history tile) changed 94 texels or more of an image.
 * The history spreads one march texel over its neighbours: on 2026-12-01 (Mesa from Ubuntu 24.04, full-medium-noon
 * after the weather table was retuned) the raw march stayed within three texels while the history had five, each a
 * single step of a half float in red apart, all in one patch; so up to six may differ.
 */
final class DriverTolerance {
    private DriverTolerance() {}

    static final int MAX_TEXELS = 6;
    static final double RELATIVE = 1e-3;
    static final double ABSOLUTE = 1e-6;

    /**
     * Null when actual is as near expected as the rule allows; otherwise why not, naming the first texel at fault.
     * texelBytes is 4 (r32f, one distance) or 8 (rgba16f, four half floats).
     */
    static String problem(ByteBuffer expected, ByteBuffer actual, int texelBytes) {
        if (expected.remaining() != actual.remaining()) {
            return "the images' sizes differ: " + expected.remaining() + " and " + actual.remaining() + " bytes";
        }
        ByteBuffer e = expected.duplicate().order(ByteOrder.nativeOrder());
        ByteBuffer a = actual.duplicate().order(ByteOrder.nativeOrder());
        int differing = 0;
        int first = -1;
        for (int t = 0; t * texelBytes < e.remaining(); t++) {
            int at = t * texelBytes;
            boolean same = true;
            for (int b = 0; b < texelBytes; b++) {
                same &= e.get(at + b) == a.get(at + b);
            }
            if (same) {
                continue;
            }
            differing++;
            if (first < 0) {
                first = t;
            }
            int channels = texelBytes / (texelBytes == 4 ? 4 : 2);
            for (int c = 0; c < channels; c++) {
                float x = texelBytes == 4 ? e.getFloat(at) : Float.float16ToFloat(e.getShort(at + c * 2));
                float y = texelBytes == 4 ? a.getFloat(at) : Float.float16ToFloat(a.getShort(at + c * 2));
                if (!near(x, y, texelBytes == 4)) {
                    return "texel " + t + " channel " + c + " is off by more than 0.1 %: GLSL " + x + ", native " + y;
                }
            }
        }
        if (differing > MAX_TEXELS) {
            return differing + " texels differ (at most " + MAX_TEXELS + " may), the first is texel " + first;
        }
        return null;
    }

    private static boolean near(float x, float y, boolean distance) {
        if (Float.floatToRawIntBits(x) == Float.floatToRawIntBits(y)) {
            return true;
        }
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            return false;
        }
        if (distance && (marker(x) || marker(y))) {
            return false;
        }
        double gap = Math.abs((double) x - y);
        return gap <= ABSOLUTE || gap <= RELATIVE * Math.max(Math.abs(x), Math.abs(y));
    }

    private static boolean marker(float d) {
        return d == 1e6f || d == -1f;
    }
}
