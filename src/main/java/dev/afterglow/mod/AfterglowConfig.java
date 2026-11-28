package dev.afterglow.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AfterglowConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** File or folder name inside shaderpacks/, or afterglow:default for the built-in pack. Empty means no pack. */
    public String pack = dev.afterglow.core.BuiltinPack.NAME;
    /** With Iris installed: the built-in pack was chosen here, and Iris's own choice is left for OpenGL. */
    public boolean builtinOverIris = false;
    public boolean enabled = true;
    /**
     * The keys' defaults, as SDL scancodes (65 = F8, 66 = F9, 67 = F10). The keys themselves are set in
     * Options > Controls (saved in options.txt); these only say what "Reset" there goes back to. Not used with Iris
     * installed: the keys are then Iris's.
     */
    public int reloadKey = 66;
    public int toggleKey = 67;
    public int menuKey = 65;
    /** Shader pack option overrides, by option name. See config/afterglow-options.txt for the loaded pack's options. */
    public Map<String, String> options = new LinkedHashMap<>();
    /** The built-in pack's option overrides, kept apart so its presets never reach another pack. */
    public Map<String, String> builtinOptions = new LinkedHashMap<>();
    /** Extra macros to define for pack sources, and standard macros to leave out. For experiments. */
    public Map<String, String> defines = new LinkedHashMap<>();
    public List<String> undefines = new ArrayList<>();
    /** The one-time hints (where the shader pack screen is; Vulkan runs more than OpenGL) have been shown. */
    public boolean welcomeShown = false;
    public boolean openGlHintShown = false;
    /** The patch last applied, by its name, and the pack it is for; empty for none. */
    public String patch = "";
    public String patchPack = "";

    /** The config in the file, defaults (written out) when there is no file, or null when the file cannot be read. */
    public static AfterglowConfig load(Path file) {
        if (Files.isRegularFile(file)) {
            try {
                AfterglowConfig config = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), AfterglowConfig.class);
                if (config != null) {
                    if (config.pack == null) {
                        config.pack = "";
                    }
                    if (config.options == null) {
                        config.options = new LinkedHashMap<>();
                    }
                    if (config.defines == null) {
                        config.defines = new LinkedHashMap<>();
                    }
                    if (config.undefines == null) {
                        config.undefines = new ArrayList<>();
                    }
                    if (config.patch == null || config.patchPack == null) {
                        config.patch = "";
                        config.patchPack = "";
                    }
                    return config;
                }
            } catch (IOException | JsonParseException e) {
                // Never write defaults over a file the player was editing: a missing comma must not erase it.
                AfterglowMod.LOGGER.error("Could not read {}; it is left as it is", file, e);
                return null;
            }
        }
        AfterglowConfig config = new AfterglowConfig();
        config.save(file);
        return config;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            AfterglowMod.LOGGER.error("Could not write {}", file, e);
        }
    }
}
