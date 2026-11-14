package dev.afterglow.passbuild;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The part of the pass build that needs shaderc and SPIRV-Cross. The build runs it in a JVM of its own: LWJGL's
 * natives, once loaded into the Gradle daemon, break when buildSrc is built again.
 *
 *   glsl <passes.properties> <source dir> <out dir>   compile every .comp entry into <out>/<pass>/<entry>[.<variant>].spv
 *   manifests <out dir> <spv dir>...                  gather the .spv files, a .json beside each, and index.json
 */
public final class PassTool {
    private PassTool() {}

    public static void main(String[] args) throws IOException {
        try {
            switch (args.length == 0 ? "" : args[0]) {
                case "glsl" -> glsl(new File(args[1]), Path.of(args[2]), Path.of(args[3]));
                case "manifests" -> {
                    List<Path> from = new ArrayList<>();
                    for (int i = 2; i < args.length; i++) {
                        from.add(Path.of(args[i]));
                    }
                    manifests(Path.of(args[1]), from);
                }
                default -> throw new IllegalStateException("usage: PassTool glsl|manifests ...");
            }
        } catch (IllegalStateException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }

    static void glsl(File config, Path sources, Path out) throws IOException {
        clear(out);
        for (PassesConfig.Entry entry : PassesConfig.parse(config)) {
            if (entry.slang()) {
                continue;
            }
            Path source = sources.resolve(entry.source());
            if (!Files.isRegularFile(source)) {
                throw new IllegalStateException(config.getName() + ": " + entry.pass() + "." + entry.entry()
                    + " names " + entry.source() + ", which is not under " + sources);
            }
            String text = Files.readString(source, StandardCharsets.UTF_8);
            List<String> builds = new ArrayList<>(List.of(""));
            builds.addAll(entry.variants());
            for (String variant : builds) {
                ByteBuffer spirv = GlslPasses.compile(text, entry.source(),
                    variant.isEmpty() ? List.of() : List.of(PassesConfig.Entry.macro(variant)));
                Path file = out.resolve(entry.pass()).resolve(entry.fileName(variant) + ".spv");
                Files.createDirectories(file.getParent());
                byte[] bytes = new byte[spirv.remaining()];
                spirv.get(bytes);
                Files.write(file, bytes);
            }
        }
    }

    static void manifests(Path out, List<Path> from) throws IOException {
        clear(out);
        Map<String, List<String>> index = new TreeMap<>();
        for (Path dir : from) {
            if (!Files.isDirectory(dir)) {
                continue;
            }
            List<Path> modules;
            try (Stream<Path> walk = Files.walk(dir)) {
                modules = walk.filter(p -> p.toString().endsWith(".spv")).sorted().toList();
            }
            for (Path module : modules) {
                Path relative = dir.relativize(module);
                if (relative.getNameCount() != 2) {
                    throw new IllegalStateException(module + " is not at <pass>/<entry>[.<variant>].spv");
                }
                String pass = relative.getName(0).toString();
                String file = relative.getName(1).toString();
                String name = file.substring(0, file.length() - ".spv".length());
                int dot = name.indexOf('.');
                String entry = dot < 0 ? name : name.substring(0, dot);
                String variant = dot < 0 ? "" : name.substring(dot + 1);
                Path target = out.resolve(pass).resolve(file);
                if (Files.exists(target)) {
                    throw new IllegalStateException(pass + "." + name + " is built twice, from two languages");
                }
                Files.createDirectories(target.getParent());
                byte[] bytes = Files.readAllBytes(module);
                Files.write(target, bytes);
                String label = pass + "." + entry + (variant.isEmpty() ? "" : " (" + variant + ")");
                Files.writeString(target.resolveSibling(name + ".json"),
                    SpirvManifest.write(ByteBuffer.wrap(bytes), label), StandardCharsets.UTF_8);
                index.computeIfAbsent(pass + "." + entry, k -> new ArrayList<>()).add(variant);
            }
        }
        JsonObject json = new JsonObject();
        index.forEach((key, variants) -> {
            variants.sort(Comparator.naturalOrder());
            if (!variants.contains("")) {
                throw new IllegalStateException(key + " has variants but no base build");
            }
            JsonArray array = new JsonArray();
            variants.forEach(array::add);
            json.add(key, array);
        });
        Files.writeString(out.resolve("index.json"), new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n",
            StandardCharsets.UTF_8);
    }

    private static void clear(Path dir) throws IOException {
        if (Files.isDirectory(dir)) {
            try (Stream<Path> walk = Files.walk(dir)) {
                for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                    if (!p.equals(dir)) {
                        Files.delete(p);
                    }
                }
            }
        }
        Files.createDirectories(dir);
    }
}
