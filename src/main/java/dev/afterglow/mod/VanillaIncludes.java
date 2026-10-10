package dev.afterglow.mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/** Reads vanilla's shader include files, so gbuffer programs can be validated before the game compiles them. */
final class VanillaIncludes {
    private static final String PREFIX = "shaders/include/";

    private VanillaIncludes() {}

    static Map<String, String> load() throws IOException {
        Map<String, String> includes = new HashMap<>();
        Map<Identifier, Resource> found = Minecraft.getInstance().getResourceManager()
            .listResources("shaders/include", id -> id.getNamespace().equals("minecraft") && id.getPath().endsWith(".glsl"));
        for (Map.Entry<Identifier, Resource> entry : found.entrySet()) {
            try (var in = entry.getValue().open()) {
                includes.put(entry.getKey().getPath().substring(PREFIX.length()),
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return includes;
    }
}
