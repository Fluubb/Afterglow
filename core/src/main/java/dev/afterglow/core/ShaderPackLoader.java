package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class ShaderPackLoader {
    private ShaderPackLoader() {}

    public static ShaderPack load(String name, PackFiles files) throws PackException, IOException {
        return load(name, files, LoadContext.DEFAULT);
    }

    public static ShaderPack load(String name, PackFiles files, LoadContext context) throws PackException, IOException {
        List<String> warnings = new ArrayList<>();

        // 1. Options: discovered from the untouched sources, then applied to every file read after this.
        files.setTransform(null);
        Map<String, String> sources = new LinkedHashMap<>();
        for (String path : files.listFiles()) {
            if (path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh")) {
                sources.put(path, files.read(path).orElse(""));
            }
        }
        String shadersProperties = files.read("shaders/shaders.properties").orElse(null);
        PackOptions options = PackOptions.discover(sources, shadersProperties);
        PackOptions.Checked checked = options.check(context.optionOverrides());
        warnings.addAll(checked.rejected());
        Map<String, String> accepted = checked.accepted();
        files.setTransform((path, text) ->
            path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh") ? options.apply(text, accepted) : text);

        // 2. The folder for this dimension.
        String folder = DimensionFolders.parse(files.read("shaders/dimension.properties").orElse(null))
            .folderFor(context.dimension()).orElse("");

        // 3. Programs, each from the dimension folder when it has that file.
        boolean[] usedFolder = {false};
        List<ShaderPack.ProgramSource> deferred =
            readStage(files, folder, stageNames("deferred", false), context, warnings, usedFolder);
        List<ShaderPack.ProgramSource> programs =
            readStage(files, folder, stageNames("composite", true), context, warnings, usedFolder);
        List<ShaderPack.ProgramSource> gbuffers = new ArrayList<>();
        for (String program : ProgramSelector.GBUFFER_NAMES) {
            Optional<String> vertexPath = locate(files, folder, program + ".vsh");
            Optional<String> fragmentPath = locate(files, folder, program + ".fsh");
            if (vertexPath.isEmpty() && fragmentPath.isEmpty()) {
                continue;
            }
            if (vertexPath.isEmpty() || fragmentPath.isEmpty()) {
                throw new PackException("gbuffer programs need both stages; missing shaders/" + program
                    + (vertexPath.isEmpty() ? ".vsh" : ".fsh"), null, 0);
            }
            usedFolder[0] |= !folder.isEmpty() && fragmentPath.get().startsWith("shaders/" + folder + "/");
            gbuffers.add(new ShaderPack.ProgramSource(program, read(files, vertexPath.get(), context, warnings),
                read(files, fragmentPath.get(), context, warnings)));
        }
        if (deferred.isEmpty() && programs.isEmpty() && gbuffers.isEmpty()) {
            throw new PackException("pack has no deferred, composite, final or gbuffers programs Afterglow can run", null, 0);
        }

        // 4. block.properties, with the options as its macros.
        String blockProperties = files.read("shaders/block.properties").orElse("");
        if (!blockProperties.isEmpty()) {
            MacroTable macros = new MacroTable(context.macros());
            options.macroValues(accepted).forEach(macros::define);
            Preprocessor.Result result = Preprocessor.process(blockProperties, macros, "shaders/block.properties");
            blockProperties = result.text();
            warnings.addAll(result.warnings());
        }

        // 5. The pack's textures, from shaders.properties with its conditionals evaluated the same way.
        PackTextures textures = PackTextures.NONE;
        if (shadersProperties != null) {
            MacroTable macros = new MacroTable(context.macros());
            options.macroValues(accepted).forEach(macros::define);
            Preprocessor.Result result = Preprocessor.process(shadersProperties, macros, "shaders/shaders.properties");
            warnings.addAll(result.warnings());
            textures = PackTextures.parse(result.text(), files);
            warnings.addAll(textures.warnings());
        }

        files.setTransform(null);
        return new ShaderPack(name, List.copyOf(deferred), List.copyOf(programs), List.copyOf(gbuffers), blockProperties,
            options, Map.copyOf(accepted), Map.copyOf(context.macros()), List.copyOf(warnings),
            usedFolder[0] ? folder : "", textures);
    }

    /** base, base1 ... base99, and then final for the composite stage. */
    private static List<String> stageNames(String base, boolean withFinal) {
        List<String> names = new ArrayList<>();
        names.add(base);
        for (int i = 1; i <= 99; i++) {
            names.add(base + i);
        }
        if (withFinal) {
            names.add("final");
        }
        return names;
    }

    /** The programs of one full-screen stage that the pack has: the fragment stage is required, the vertex stage not. */
    private static List<ShaderPack.ProgramSource> readStage(PackFiles files, String folder, List<String> names,
                                                            LoadContext context, List<String> warnings,
                                                            boolean[] usedFolder) throws PackException, IOException {
        List<ShaderPack.ProgramSource> programs = new ArrayList<>();
        for (String program : names) {
            Optional<String> fragmentPath = locate(files, folder, program + ".fsh");
            if (fragmentPath.isEmpty()) {
                continue;
            }
            Optional<String> vertexPath = locate(files, folder, program + ".vsh");
            usedFolder[0] |= !folder.isEmpty() && fragmentPath.get().startsWith("shaders/" + folder + "/");
            programs.add(new ShaderPack.ProgramSource(program,
                vertexPath.isPresent() ? read(files, vertexPath.get(), context, warnings) : null,
                read(files, fragmentPath.get(), context, warnings)));
        }
        return programs;
    }

    /** shaders/<folder>/<file> when it exists, else shaders/<file>, else nothing. */
    private static Optional<String> locate(PackFiles files, String folder, String file) throws IOException {
        if (!folder.isEmpty()) {
            String inFolder = "shaders/" + folder + "/" + file;
            if (files.read(inFolder).isPresent()) {
                return Optional.of(inFolder);
            }
        }
        String atRoot = "shaders/" + file;
        return files.read(atRoot).isPresent() ? Optional.of(atRoot) : Optional.empty();
    }

    /** Includes expanded, then dead conditional branches blanked. Line origins are unchanged by the second step. */
    private static ResolvedSource read(PackFiles files, String path, LoadContext context, List<String> warnings)
            throws PackException, IOException {
        ResolvedSource resolved = IncludeResolver.resolve(files, path);
        Preprocessor.Result result = Preprocessor.process(resolved.text(), new MacroTable(context.macros()), path);
        warnings.addAll(result.warnings());
        return new ResolvedSource(result.text(), resolved.origins());
    }
}
