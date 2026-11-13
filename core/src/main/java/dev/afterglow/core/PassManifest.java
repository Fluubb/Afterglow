package dev.afterglow.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * What one entry point of a native pass needs from its host, as the build read it from the SPIR-V. The format is
 * Afterglow's own, so a pass gives the same manifest whichever language it was written in.
 */
public record PassManifest(String entry, int[] workgroupSize, List<Binding> bindings, List<SpecConstant> constants,
        int pushConstantSize, List<String> capabilities, List<Member> frame) {

    /** The kinds of binding the host can fill. */
    public enum Kind { UNIFORM_BUFFER, SAMPLED_TEXTURE, STORAGE_IMAGE, STORAGE_BUFFER }

    public record Binding(int binding, String name, Kind kind) {}

    public record SpecConstant(int id, String name, int defaultValue) {}

    /** One member of the frame uniform block. */
    public record Member(String name, int offset, int size) {}

    public Optional<Binding> binding(String name) {
        return bindings.stream().filter(b -> b.name().equals(name)).findFirst();
    }

    public static PassManifest parse(String json) throws PackException {
        JsonObject root;
        try {
            JsonElement parsed = JsonParser.parseString(json);
            if (!parsed.isJsonObject()) {
                throw fail("the manifest is not a JSON object");
            }
            root = parsed.getAsJsonObject();
        } catch (RuntimeException e) {
            throw fail("the manifest is not valid JSON: " + e.getMessage());
        }
        try {
            if (!root.has("entry")) {
                throw fail("the manifest has no entry");
            }
            String entry = root.get("entry").getAsString();
            if (!root.has("workgroup")) {
                throw fail("the manifest of " + entry + " has no workgroup");
            }
            JsonArray group = root.getAsJsonArray("workgroup");
            if (group.size() != 3) {
                throw fail("the workgroup of " + entry + " must have three sizes");
            }
            int[] workgroup = new int[3];
            for (int i = 0; i < 3; i++) {
                workgroup[i] = group.get(i).getAsInt();
                if (workgroup[i] < 1) {
                    throw fail("the workgroup of " + entry + " has a size below 1");
                }
            }

            List<Binding> bindings = new ArrayList<>();
            Set<Integer> seen = new HashSet<>();
            for (JsonElement element : array(root, "bindings")) {
                JsonObject o = element.getAsJsonObject();
                int number = o.get("binding").getAsInt();
                String name = o.get("name").getAsString();
                String kindName = o.get("kind").getAsString();
                Kind kind;
                try {
                    kind = Kind.valueOf(kindName.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    throw fail("binding " + number + " (" + name + ") of " + entry + " has the kind " + kindName
                        + ", which the pass host cannot bind");
                }
                if (!seen.add(number)) {
                    throw fail("binding " + number + " of " + entry + " is used twice (" + name + ")");
                }
                if (number == 0 && kind != Kind.UNIFORM_BUFFER) {
                    throw fail("binding 0 of " + entry + " must be the frame uniform block, but " + name + " is a "
                        + kindName);
                }
                bindings.add(new Binding(number, name, kind));
            }

            List<SpecConstant> constants = new ArrayList<>();
            for (JsonElement element : array(root, "constants")) {
                JsonObject o = element.getAsJsonObject();
                constants.add(new SpecConstant(o.get("id").getAsInt(), o.get("name").getAsString(),
                    o.get("default").getAsInt()));
            }

            List<String> capabilities = new ArrayList<>();
            for (JsonElement element : array(root, "capabilities")) {
                capabilities.add(element.getAsString());
            }

            List<Member> frame = new ArrayList<>();
            for (JsonElement element : array(root, "frame")) {
                JsonObject o = element.getAsJsonObject();
                frame.add(new Member(o.get("name").getAsString(), o.get("offset").getAsInt(),
                    o.get("size").getAsInt()));
            }

            int pushConstantSize = root.has("pushConstantSize") ? root.get("pushConstantSize").getAsInt() : 0;
            return new PassManifest(entry, workgroup, List.copyOf(bindings), List.copyOf(constants),
                pushConstantSize, List.copyOf(capabilities), List.copyOf(frame));
        } catch (RuntimeException e) {
            // Gson reports a missing or wrongly typed field with an unchecked exception.
            throw fail("the manifest has a missing or wrongly typed field: " + e);
        }
    }

    private static JsonArray array(JsonObject root, String key) {
        return root.has(key) ? root.getAsJsonArray(key) : new JsonArray();
    }

    private static PackException fail(String message) {
        return new PackException("native pass: " + message, null, 0);
    }
}
