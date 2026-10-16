package dev.afterglow.core;

/** The pack that comes with Afterglow. Its name holds a colon, so no file or folder in shaderpacks/ can have it. */
public final class BuiltinPack {
    public static final String NAME = "afterglow:default";
    public static final String DISPLAY_NAME = "Afterglow Default";

    private BuiltinPack() {}

    public static boolean isBuiltin(String name) {
        return NAME.equals(name);
    }

    /**
     * Whether the built-in pack should run in place of failedPack: only on Vulkan, never for itself, and never when
     * it was already standing in (then it is the one that failed, and it is the last resort).
     */
    public static boolean fallsBackFrom(String failedPack, boolean runningFallback, boolean vulkan) {
        return vulkan && !runningFallback && !isBuiltin(failedPack);
    }

    /** The pack to run for a choice: the built-in pack runs on Vulkan only, so on OpenGL it is no pack. */
    public static String runnable(String chosen, boolean vulkan) {
        return isBuiltin(chosen) && !vulkan ? "" : chosen;
    }
}
