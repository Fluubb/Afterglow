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

    /** File or folder name inside shaderpacks/. Empty means no pack. */
    public String pack = "";
    public boolean enabled = true;
    /** Key codes as used by InputConstants (SDL scancodes). 66 is F9, 67 is F10. */
    public int reloadKey = 66;
    public int toggleKey = 67;
    /** Shader pack option overrides, by option name. See config/afterglow-options.txt for the loaded pack's options. */
    public Map<String, String> options = new LinkedHashMap<>();
    /** Extra macros to define for pack sources, and standard macros to leave out. For experiments. */
    public Map<String, String> defines = new LinkedHashMap<>();
    public List<String> undefines = new ArrayList<>();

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
                    return config;
                }
            } catch (IOException | JsonParseException e) {
                AfterglowMod.LOGGER.error("Could not read {}; using defaults", file, e);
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
