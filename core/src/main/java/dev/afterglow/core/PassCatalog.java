package dev.afterglow.core;

import java.util.Locale;
import java.util.Set;

/**
 * The native passes Afterglow has, which a pack asks for with afterglow.pass.<name>=true (see NativePasses): what
 * each is called, the macro its programs see when it is on, and the image of the pack's it writes its result into.
 */
public final class PassCatalog {
    private PassCatalog() {}

    /** Bloom of colortex0, into a pack image the size of the render or a fraction of it. */
    public static final String BLOOM = "bloom";
    /** Auto-exposure metered from colortex0, kept from frame to frame in a pack image of one texel. */
    public static final String EXPOSURE = "exposure";

    private static final Set<String> NAMES = Set.of(BLOOM, EXPOSURE);

    public static Set<String> names() {
        return NAMES;
    }

    /** The macro every program of the pack is given while the pass is on. */
    public static String macro(String name) {
        return "AFTERGLOW_PASS_" + name.toUpperCase(Locale.ROOT);
    }

    /**
     * What is wrong with image as the output of the pass, or null when it will do. Every output is a 2D rgba16f
     * image: bloom's follows the screen's size, exposure's is one texel that is never cleared, because it is also
     * the pass's memory of the last frame.
     */
    public static String outputProblem(String name, ImageDirectives.Image image) {
        boolean base = image.dimensions() == 2 && image.format() == ImageFormat.RGBA16F;
        return switch (name) {
            case BLOOM -> base && image.relative() ? null
                : "must be a 2D rgba16f image sized by the screen (relative)";
            case EXPOSURE -> base && !image.relative() && image.width() == 1 && image.height() == 1 && !image.clear()
                ? null : "must be a 2D rgba16f image of 1 1 that is not cleared";
            default -> "is asked for by a pass Afterglow does not have";
        };
    }
}
