package dev.afterglow.mod;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Afterglow's lang files (assets/afterglow/lang/CODE.json in the jar), read without the game's resource packs. */
public final class Translations {
    private Translations() {}

    private static final Gson GSON = new Gson();

    /**
     * Adds Afterglow's strings for the languages (fallback first, as the game lists them) to the game's table,
     * where it has none for that key.
     */
    public static void addTo(Map<String, String> table, List<String> languages) {
        Map<String, String> own = new LinkedHashMap<>();
        for (String language : languages) {
            own.putAll(read(language));
        }
        own.forEach(table::putIfAbsent);
    }

    private static Map<String, String> read(String language) {
        String path = "/assets/afterglow/lang/" + language.toLowerCase(java.util.Locale.ROOT) + ".json";
        try (InputStream in = Translations.class.getResourceAsStream(path)) {
            if (in == null) {
                return Map.of();
            }
            Map<String, String> read = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8),
                new TypeToken<Map<String, String>>() {}.getType());
            return read == null ? Map.of() : read;
        } catch (IOException | JsonParseException e) {
            AfterglowMod.LOGGER.warn("Could not read Afterglow's {}", path, e);
            return Map.of();
        }
    }
}
