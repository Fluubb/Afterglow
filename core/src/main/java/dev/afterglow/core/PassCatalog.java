package dev.afterglow.core;

import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    /**
     * The ground under the built-in pack's Cumulus clouds, held from frame to frame and shaped, after the shadow pass:
     * reads the pack's ground and view images (r32ui), keeps held (rgba32f), writes the output (r32f), all 2D
     * 128 x 128 (src/main/passes/cloudground).
     */
    public static final String CLOUD_GROUND = "cloudground";
    /**
     * The built-in pack's Cumulus clouds marched at low resolution and built up over frames, just before the pack
     * program named by afterglow.pass.cloudmarch.before (src/main/passes/cloudmarch; it replaced deferred1_a and
     * deferred1_b). Writes the raw march (output, rawd) and the history pairs; reads the noise volume, the smooth
     * ground map and the held one (the mountain band lies over it).
     */
    public static final String CLOUD_MARCH = "cloudmarch";

    private static final Set<String> NAMES = Set.of(BLOOM, EXPOSURE, CLOUD_GROUND, CLOUD_MARCH);

    /** Where in the frame a pass runs. */
    public enum Stage {
        /** Right after the pack's shadowcomp compute programs; only where the shadow pass runs. */
        SHADOW,
        /** On the finished picture, just before final (and TAAU's pass). */
        FINAL,
        /**
         * Just before a deferred or composite program the pack names (afterglow.pass.<name>.before), after that
         * program's own compute programs.
         */
        BEFORE_PROGRAM
    }

    public static Stage stage(String name) {
        return switch (name) {
            case CLOUD_GROUND -> Stage.SHADOW;
            case CLOUD_MARCH -> Stage.BEFORE_PROGRAM;
            default -> Stage.FINAL;
        };
    }

    /** The pack images a pass reads besides its output, by the key that names each (afterglow.pass.<name>.<key>). */
    public static List<String> inputs(String name) {
        return switch (name) {
            case CLOUD_GROUND -> List.of("ground", "held", "view");
            case CLOUD_MARCH -> List.of("rawd", "hist0", "hist1", "histd0", "histd1", "noise", "smooth", "held",
                "clusters");
            default -> List.of();
        };
    }

    /** The share of the screen the cloud march's images hold each way, by its RESOLUTION constant (1, 2 or 3). */
    public static float cloudMarchScale(int resolution) {
        return resolution == 1 ? 0.25f : resolution == 3 ? 1.0f : 0.5f;
    }

    /** The size of the map the cloudground pass works on, each way. */
    public static final int CLOUD_GROUND_SIZE = 128;

    /** The size of the Cumulus cluster window the cloud march reads, each way (the pack's CLUSTER_SIZE). */
    public static final int CLOUD_CLUSTER_SIZE = 64;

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
        return outputProblem(name, image, Map.of());
    }

    /** As above, for a pass whose shapes depend on its constants (the cloud march's scale on RESOLUTION). */
    public static String outputProblem(String name, ImageDirectives.Image image, Map<String, Integer> constants) {
        if (name.equals(CLOUD_MARCH)) {
            return cloudMarchProblem("output", image, constants);
        }
        boolean base = image.dimensions() == 2 && image.format() == ImageFormat.RGBA16F;
        return switch (name) {
            case BLOOM -> base && image.relative() ? null
                : "must be a 2D rgba16f image sized by the screen (relative)";
            case EXPOSURE -> base && !image.relative() && image.width() == 1 && image.height() == 1 && !image.clear()
                ? null : "must be a 2D rgba16f image of 1 1 that is not cleared";
            case CLOUD_GROUND -> groundMap(image, ImageFormat.R32F) ? null
                : "must be a 2D r32f image of " + CLOUD_GROUND_SIZE + " " + CLOUD_GROUND_SIZE;
            default -> "is asked for by a pass Afterglow does not have";
        };
    }

    /** What is wrong with image as the input key of the pass, or null when it will do. */
    public static String inputProblem(String name, String key, ImageDirectives.Image image) {
        return inputProblem(name, key, image, Map.of());
    }

    /** As above, for a pass whose shapes depend on its constants. */
    public static String inputProblem(String name, String key, ImageDirectives.Image image,
                                      Map<String, Integer> constants) {
        if (name.equals(CLOUD_MARCH)) {
            return inputs(CLOUD_MARCH).contains(key) ? cloudMarchProblem(key, image, constants)
                : "is not read by that pass";
        }
        String size = CLOUD_GROUND_SIZE + " " + CLOUD_GROUND_SIZE;
        if (!name.equals(CLOUD_GROUND)) {
            return "is not read by that pass";
        }
        return switch (key) {
            case "ground" -> groundMap(image, ImageFormat.R32UI) ? null : "must be a 2D r32ui image of " + size;
            case "view" -> groundMap(image, ImageFormat.R32UI) && !image.clear() ? null
                : "must be a 2D r32ui image of " + size + " that is not cleared";
            case "held" -> groundMap(image, ImageFormat.RGBA32F) && !image.clear() ? null
                : "must be a 2D rgba32f image of " + size + " that is not cleared";
            default -> "is not read by that pass";
        };
    }

    /** What is wrong with image as the cloud march's image under key, or null. */
    private static String cloudMarchProblem(String key, ImageDirectives.Image image, Map<String, Integer> constants) {
        float scale = cloudMarchScale(constants.getOrDefault("RESOLUTION", 2));
        String screen = scale + " " + scale + " of the screen (relative)";
        boolean history = key.startsWith("hist");
        return switch (key) {
            case "output", "hist0", "hist1" -> relativeAt(image, ImageFormat.RGBA16F, scale) && !(history && image.clear())
                ? null : "must be a 2D rgba16f image of " + screen + (history ? " that is not cleared" : "");
            case "rawd", "histd0", "histd1" -> relativeAt(image, ImageFormat.R32F, scale) && !(history && image.clear())
                ? null : "must be a 2D r32f image of " + screen + (history ? " that is not cleared" : "");
            case "noise" -> image.dimensions() == 3 && image.format() == ImageFormat.RGBA8 && !image.relative()
                && image.width() == 129 && image.height() == 129 && image.depth() == 129 && !image.clear()
                ? null : "must be a 3D rgba8 image of 129 129 129 that is not cleared";
            case "smooth" -> groundMap(image, ImageFormat.R32F) ? null
                : "must be a 2D r32f image of " + CLOUD_GROUND_SIZE + " " + CLOUD_GROUND_SIZE;
            case "held" -> groundMap(image, ImageFormat.RGBA32F) && !image.clear() ? null
                : "must be a 2D rgba32f image of " + CLOUD_GROUND_SIZE + " " + CLOUD_GROUND_SIZE + " that is not cleared";
            // The Cumulus clusters as they are now, which the pack's keeper writes each frame (64 cells each way).
            case "clusters" -> image.dimensions() == 2 && image.format() == ImageFormat.RGBA16F && !image.relative()
                && image.width() == CLOUD_CLUSTER_SIZE && image.height() == CLOUD_CLUSTER_SIZE ? null
                : "must be a 2D rgba16f image of " + CLOUD_CLUSTER_SIZE + " " + CLOUD_CLUSTER_SIZE;
            default -> "is not read by that pass";
        };
    }

    private static boolean relativeAt(ImageDirectives.Image image, ImageFormat format, float scale) {
        return image.dimensions() == 2 && image.format() == format && image.relative()
            && image.scaleX() == scale && image.scaleY() == scale;
    }

    private static boolean groundMap(ImageDirectives.Image image, ImageFormat format) {
        return image.dimensions() == 2 && image.format() == format && !image.relative()
            && image.width() == CLOUD_GROUND_SIZE && image.height() == CLOUD_GROUND_SIZE;
    }
}
