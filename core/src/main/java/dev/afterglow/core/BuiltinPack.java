package dev.afterglow.core;

/** The pack that comes with Afterglow. Its name holds a colon, so no file or folder in shaderpacks/ can have it. */
public final class BuiltinPack {
    public static final String NAME = "afterglow:default";
    public static final String DISPLAY_NAME = "Afterglow Default";

    private BuiltinPack() {}

    public static boolean isBuiltin(String name) {
        return NAME.equals(name);
    }
}
