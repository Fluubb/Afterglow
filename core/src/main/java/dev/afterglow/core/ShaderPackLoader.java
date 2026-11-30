package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class ShaderPackLoader {
    private ShaderPackLoader() {}

    /** A compute program attached to a prepare, deferred or composite pass, at the shaders root or in a dimension folder. */
    private static final java.util.regex.Pattern PASS_COMPUTE =
        java.util.regex.Pattern.compile("shaders/([^/]+/)?((?:deferred|composite)(?:[1-9][0-9]?)?)_[a-z]\\.csh"
            + "|shaders/([^/]+/)?(prepare(?:[1-9][0-9]?)?)(?:_[a-z])?\\.csh");

    public static ShaderPack load(String name, PackFiles files) throws PackException, IOException {
        return load(name, files, LoadContext.DEFAULT);
    }

    public static ShaderPack load(String name, PackFiles files, LoadContext context) throws PackException, IOException {
        List<String> warnings = new ArrayList<>();

        // 1. Options: discovered from the untouched sources, then applied to every file read after this.
        files.setTransform(null);
        String shadersProperties = files.read("shaders/shaders.properties").orElse(null);
        java.util.Set<String> sourcePaths = PackSources.paths(files);
        PackOptions options = PackOptions.read(files);
        PackOptions.Checked checked = options.check(context.optionOverrides());
        warnings.addAll(checked.rejected());
        Map<String, String> accepted = checked.accepted();
        files.setTransform((path, text) -> sourcePaths.contains(path) ? options.apply(text, accepted) : text);

        // 2. The folder for this dimension.
        String folder = DimensionFolders.parse(files.read("shaders/dimension.properties").orElse(null))
            .folderFor(context.dimension()).orElse("");

        // 2b. shaders.properties with its conditionals evaluated: program switches now, textures later.
        String processedProperties = "";
        if (shadersProperties != null) {
            MacroTable macros = new MacroTable(context.macros());
            options.macroValues(accepted).forEach(macros::define);
            Preprocessor.Result result = Preprocessor.process(shadersProperties, macros, "shaders/shaders.properties");
            warnings.addAll(result.warnings());
            processedProperties = result.text();
        }
        Set<String> defined = new HashSet<>(context.macros().keySet());
        defined.addAll(options.macroValues(accepted).keySet());
        ProgramSwitches switches = ProgramSwitches.parse(processedProperties, defined);
        warnings.addAll(switches.warnings());
        GeometryStates geometryStates = GeometryStates.parse(processedProperties);
        warnings.addAll(geometryStates.warnings());
        PackSettings settings = PackSettings.parse(processedProperties);
        warnings.addAll(settings.warnings());
        Map<String, String> allMacros = new LinkedHashMap<>(context.macros());
        allMacros.putAll(options.macroValues(accepted));
        Map<String, String> sources = new LinkedHashMap<>();
        for (String path : sourcePaths) {
            sources.put(path, files.read(path).orElse(""));
        }
        OptionKinds kinds = OptionKinds.parse(shadersProperties, options.options()).withoutMacroReaders(sources);
        warnings.addAll(kinds.warnings());
        CustomUniforms customUniforms = CustomUniforms.parse(processedProperties, allMacros, kinds.mood());
        NativePasses nativePasses = NativePasses.parse(processedProperties, allMacros, context.dimension());
        warnings.addAll(customUniforms.warnings());
        IrisFeatures features = IrisFeatures.parse(processedProperties);
        List<String> missing = features.missing(context.macros().keySet());
        if (!missing.isEmpty()) {
            throw new PackException("the pack requires Iris features Afterglow does not have here: "
                + String.join(", ", missing), "shaders/shaders.properties", 0);
        }
        boolean customImages = context.macros().containsKey(IrisFeatures.CUSTOM_IMAGES);
        ImageDirectives images = ImageDirectives.NONE;
        if (customImages) {
            images = ImageDirectives.parse(processedProperties, allMacros);
        } else {
            String why = " is ignored: the pack's own images are off here (they need the Vulkan renderer, "
                + "a graphics card that can write them from shaders, and room for them)";
            try {
                ImageDirectives ignored = ImageDirectives.parse(processedProperties, allMacros);
                for (ImageDirectives.Image image : ignored.images()) {
                    warnings.add("image." + image.name() + why);
                }
                for (ImageDirectives.Buffer buffer : ignored.buffers()) {
                    warnings.add(ImageDirectives.BUFFER_PREFIX + buffer.index() + why.replace("own images", "own images and buffers"));
                }
            } catch (PackException e) {
                // Only a warning is at stake: a line Afterglow cannot read is not used here anyway.
                warnings.add(e.getMessage() + "; the pack's images are ignored here");
            }
        }
        nativePasses = nativePasses.checkedAgainst(images).withoutPasses(context.refusedPasses());
        warnings.addAll(nativePasses.warnings());

        // The programs see AFTERGLOW_PASS_<NAME> for each pass that is kept, and AFTERGLOW_TAAU when the pack asks
        // for TAAU. Their conditionals are evaluated as they are read, so the macros must be known here, not only
        // when the programs are compiled.
        Map<String, String> programMacros = new LinkedHashMap<>(context.macros());
        if (nativePasses.taau()) {
            programMacros.put("AFTERGLOW_TAAU", "");
        }
        for (NativePasses.PassRequest request : nativePasses.passes()) {
            programMacros.put(PassCatalog.macro(request.name()), "");
        }
        LoadContext programContext = new LoadContext(context.dimension(), context.optionOverrides(), programMacros,
            context.refusedPasses());

        // 3. Programs, each from the dimension folder when it has that file. Every program file that will be
        // wanted is read first, side by side: expanding its includes and evaluating its conditionals is most of
        // the work of reading a pack. What follows then takes them in order.
        List<String> wanted = new ArrayList<>();
        List<String> names = new ArrayList<>(stageNames("deferred", false));
        names.addAll(stageNames("composite", true));
        names.addAll(stageNames("begin", false));
        names.addAll(stageNames("prepare", false));
        names.addAll(stageNames("shadowcomp", false));
        names.addAll(ProgramSelector.GBUFFER_NAMES);
        names.add("shadow");
        for (String program : names) {
            Optional<String> fragmentPath = locate(files, folder, program + ".fsh");
            Optional<String> vertexPath = locate(files, folder, program + ".vsh");
            if (fragmentPath.isEmpty() || switches.isDisabled(folderOf(fragmentPath.get(), folder), program)) {
                continue;
            }
            wanted.add(fragmentPath.get());
            vertexPath.ifPresent(wanted::add);
        }
        Map<String, Read> prefetched = new java.util.concurrent.ConcurrentHashMap<>();
        wanted.parallelStream().forEach(path -> prefetched.put(path, readNow(files, path, programContext)));

        boolean[] usedFolder = {false};
        List<ShaderPack.ProgramSource> deferred =
            readStage(prefetched, files, folder, stageNames("deferred", false), programContext, warnings, usedFolder, switches);
        List<ShaderPack.ProgramSource> programs =
            readStage(prefetched, files, folder, stageNames("composite", true), programContext, warnings, usedFolder, switches);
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
            if (switches.isDisabled(folderOf(fragmentPath.get(), folder), program)) {
                continue;
            }
            usedFolder[0] |= !folder.isEmpty() && fragmentPath.get().startsWith("shaders/" + folder + "/");
            gbuffers.add(new ShaderPack.ProgramSource(program, read(prefetched, files, vertexPath.get(), programContext, warnings),
                read(prefetched, files, fragmentPath.get(), programContext, warnings)));
        }
        if (deferred.isEmpty() && programs.isEmpty() && gbuffers.isEmpty()) {
            throw new PackException("pack has no deferred, composite, final or gbuffers programs Afterglow can run", null, 0);
        }
        // A shadow program alone draws nothing on screen, so it comes after that check.
        ShaderPack.ProgramSource shadow = null;
        Optional<String> shadowVertex = locate(files, folder, "shadow.vsh");
        Optional<String> shadowFragment = locate(files, folder, "shadow.fsh");
        if (shadowVertex.isPresent() != shadowFragment.isPresent()) {
            throw new PackException("the shadow program needs both stages; missing shaders/shadow"
                + (shadowVertex.isEmpty() ? ".vsh" : ".fsh"), null, 0);
        }
        if (shadowFragment.isPresent() && !switches.isDisabled(folderOf(shadowFragment.get(), folder), "shadow")) {
            usedFolder[0] |= !folder.isEmpty() && shadowFragment.get().startsWith("shaders/" + folder + "/");
            shadow = new ShaderPack.ProgramSource("shadow", read(prefetched, files, shadowVertex.get(), programContext, warnings),
                read(prefetched, files, shadowFragment.get(), programContext, warnings));
        }

        // 3a. The full-screen programs at the start of the frame, and those run on the shadow map. They are read
        // after the check above: alone they put nothing on the screen.
        // A pack loaded before any of these were read: one that cannot be read is left out with its kind.
        List<ShaderPack.ProgramSource> beginFragment = readStageOrNone(prefetched, files, folder, "begin",
            "the begin fragment programs", programContext, warnings, usedFolder, switches);
        List<ShaderPack.ProgramSource> prepare = readStageOrNone(prefetched, files, folder, "prepare",
            "the prepare programs", programContext, warnings, usedFolder, switches);
        List<ShaderPack.ProgramSource> shadowcompFragment = List.of();
        if (shadow != null) {
            shadowcompFragment = readStageOrNone(prefetched, files, folder, "shadowcomp",
                "the shadowcomp fragment programs", programContext, warnings, usedFolder, switches);
        } else {
            for (String program : stageNames("shadowcomp", false)) {
                Optional<String> path = locate(files, folder, program + ".fsh");
                if (path.isPresent() && !switches.isDisabled(folderOf(path.get(), folder), program)) {
                    warnings.add(program + ".fsh is not run: the pack has no shadow program for it to work on");
                }
            }
        }

        // 3b. Compute programs after the shadow pass, and at the start of every frame. They run only where the
        // pack's images can be bound.
        List<ShaderPack.ComputeSource> compute = new ArrayList<>();
        List<ShaderPack.ComputeSource> begin = new ArrayList<>();
        for (String program : stageNames("shadowcomp", false)) {
            readCompute(prefetched, files, folder, program, customImages, switches, programContext, warnings, usedFolder, compute);
        }
        for (String program : stageNames("begin", false)) {
            readCompute(prefetched, files, folder, program, customImages, switches, programContext, warnings, usedFolder, begin);
        }
        List<ShaderPack.ComputeSource> setup = new ArrayList<>();
        for (String program : stageNames("setup", false)) {
            readCompute(prefetched, files, folder, program, customImages, switches, programContext, warnings, usedFolder, setup);
        }
        // 3c. Compute programs run just before a deferred or composite pass, as Iris names them: deferred1_a.csh to
        // deferred1_z.csh before deferred1. Only the passes that have such a file are looked at. A prepare pass may
        // also have the unlettered form, prepare1.csh, which runs first.
        Set<String> loadedPasses = new HashSet<>();
        prepare.forEach(p -> loadedPasses.add(p.name()));
        deferred.forEach(p -> loadedPasses.add(p.name()));
        programs.forEach(p -> loadedPasses.add(p.name()));
        Set<String> withCompute = new HashSet<>();
        for (String path : sources.keySet()) {
            java.util.regex.Matcher m = PASS_COMPUTE.matcher(path);
            if (!m.matches()) {
                continue;
            }
            boolean isPrepare = m.group(2) == null;
            String inFolder = isPrepare ? m.group(3) : m.group(1);
            if (inFolder == null || inFolder.equals(folder + "/")) {
                withCompute.add(isPrepare ? m.group(4) : m.group(2));
            }
        }
        Map<String, List<ShaderPack.ComputeSource>> passCompute = new LinkedHashMap<>();
        List<String> passNames = new ArrayList<>(stageNames("prepare", false));
        passNames.addAll(stageNames("deferred", false));
        passNames.addAll(stageNames("composite", false));
        for (String pass : passNames) {
            if (!withCompute.contains(pass)) {
                continue;
            }
            List<ShaderPack.ComputeSource> attached = new ArrayList<>();
            if (pass.startsWith("prepare")) {
                readCompute(prefetched, files, folder, pass, customImages, switches, programContext, warnings, usedFolder, attached);
            }
            for (char letter = 'a'; letter <= 'z'; letter++) {
                readCompute(prefetched, files, folder, pass + "_" + letter, customImages, switches, programContext, warnings,
                    usedFolder, attached);
            }
            if (attached.isEmpty()) {
                continue;
            }
            if (!loadedPasses.contains(pass)) {
                for (ShaderPack.ComputeSource program : attached) {
                    warnings.add(program.name() + " is not run: the pack has no " + pass + " program for it to run before");
                }
                continue;
            }
            passCompute.put(pass, List.copyOf(attached));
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

        // 4b. entity.properties, likewise.
        EntityIds entityIds = EntityIds.NONE;
        String entityProperties = files.read("shaders/entity.properties").orElse("");
        if (!entityProperties.isEmpty()) {
            MacroTable macros = new MacroTable(context.macros());
            options.macroValues(accepted).forEach(macros::define);
            Preprocessor.Result result = Preprocessor.process(entityProperties, macros, "shaders/entity.properties");
            warnings.addAll(result.warnings());
            entityIds = EntityIds.parse(result.text());
            warnings.addAll(entityIds.warnings());
        }

        // 5. The pack's textures, from the evaluated shaders.properties.
        PackTextures textures = PackTextures.NONE;
        if (shadersProperties != null) {
            textures = PackTextures.parse(processedProperties, files);
            warnings.addAll(textures.warnings());
        }
        if (customImages) {
            images = images.withRawTextures(textures.raw());
            List<String> texts = new ArrayList<>();
            for (List<ShaderPack.ProgramSource> list : List.of(deferred, programs, gbuffers, beginFragment, prepare, shadowcompFragment)) {
                for (ShaderPack.ProgramSource program : list) {
                    if (program.vertex() != null) {
                        texts.add(program.vertex().text());
                    }
                    if (program.fragment() != null) {
                        texts.add(program.fragment().text());
                    }
                }
            }
            if (shadow != null && shadow.vertex() != null && shadow.fragment() != null) {
                texts.add(shadow.vertex().text());
                texts.add(shadow.fragment().text());
            }
            for (List<ShaderPack.ComputeSource> list : List.of(compute, begin, setup)) {
                list.forEach(c -> texts.add(c.source().text()));
            }
            passCompute.values().forEach(list -> list.forEach(c -> texts.add(c.source().text())));
            images = images.withPlaceholders(texts, warnings);
        } else {
            for (PackTextures.RawTexture raw : textures.raw()) {
                warnings.add(raw.path() + " (a raw 3D texture) is ignored: it is one of the pack's own images, which are off here");
            }
        }

        files.setTransform(null);
        return new ShaderPack(name, List.copyOf(deferred), List.copyOf(programs), List.copyOf(gbuffers), blockProperties,
            options, Map.copyOf(accepted), Map.copyOf(context.macros()), List.copyOf(warnings),
            usedFolder[0] ? folder : "", textures, shadow, geometryStates, settings, customUniforms, entityIds,
            List.copyOf(compute), images, nativePasses, List.copyOf(begin), java.util.Collections.unmodifiableMap(passCompute),
            List.copyOf(prepare), List.copyOf(beginFragment), List.copyOf(shadowcompFragment), List.copyOf(setup));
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

    /** A compute program, added to into when the pack has it and it can run here; a warning when the images cannot. */
    private static void readCompute(Map<String, Read> prefetched, PackFiles files, String folder, String program,
                                    boolean customImages, ProgramSwitches switches, LoadContext context,
                                    List<String> warnings, boolean[] usedFolder, List<ShaderPack.ComputeSource> into)
            throws PackException, IOException {
        Optional<String> path = locate(files, folder, program + ".csh");
        if (path.isEmpty() || switches.isDisabled(folderOf(path.get(), folder), program)) {
            return;
        }
        if (!customImages) {
            warnings.add(program + " is not run: the pack's own images and compute programs are off here (they need "
                + "the Vulkan renderer, a graphics card that can write images from shaders, and room for them)");
            return;
        }
        usedFolder[0] |= !folder.isEmpty() && path.get().startsWith("shaders/" + folder + "/");
        into.add(new ShaderPack.ComputeSource(program, read(prefetched, files, path.get(), context, warnings)));
    }

    /** readStage for a kind of program a pack may lose without failing: a warning and no programs when one cannot be read. */
    private static List<ShaderPack.ProgramSource> readStageOrNone(Map<String, Read> prefetched, PackFiles files, String folder,
                                                                  String base, String what, LoadContext context,
                                                                  List<String> warnings, boolean[] usedFolder,
                                                                  ProgramSwitches switches) throws IOException {
        List<String> stageWarnings = new ArrayList<>();
        try {
            List<ShaderPack.ProgramSource> programs =
                readStage(prefetched, files, folder, stageNames(base, false), context, stageWarnings, usedFolder, switches);
            warnings.addAll(stageWarnings);
            return programs;
        } catch (PackException e) {
            warnings.add(what + " are not run: " + e.getMessage());
            return List.of();
        }
    }

    /** The programs of one full-screen stage that the pack has: the fragment stage is required, the vertex stage not. */
    private static List<ShaderPack.ProgramSource> readStage(Map<String, Read> prefetched, PackFiles files, String folder,
                                                            List<String> names,
                                                            LoadContext context, List<String> warnings,
                                                            boolean[] usedFolder, ProgramSwitches switches)
            throws PackException, IOException {
        List<ShaderPack.ProgramSource> programs = new ArrayList<>();
        for (String program : names) {
            Optional<String> fragmentPath = locate(files, folder, program + ".fsh");
            if (fragmentPath.isEmpty()) {
                continue;
            }
            if (switches.isDisabled(folderOf(fragmentPath.get(), folder), program)) {
                continue;
            }
            Optional<String> vertexPath = locate(files, folder, program + ".vsh");
            usedFolder[0] |= !folder.isEmpty() && fragmentPath.get().startsWith("shaders/" + folder + "/");
            programs.add(new ShaderPack.ProgramSource(program,
                vertexPath.isPresent() ? read(prefetched, files, vertexPath.get(), context, warnings) : null,
                read(prefetched, files, fragmentPath.get(), context, warnings)));
        }
        return programs;
    }

    /** The dimension folder a located file is in, or empty when it is at the shaders root. */
    private static String folderOf(String path, String folder) {
        return !folder.isEmpty() && path.startsWith("shaders/" + folder + "/") ? folder : "";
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

    /** One program file read: its source and what reading it warned of, or why it could not be read. */
    private record Read(ResolvedSource source, List<String> warnings, PackException failure, IOException io) {}

    /** A program file, from those read ahead when it is among them: its warnings and its failure are reported here. */
    private static ResolvedSource read(Map<String, Read> prefetched, PackFiles files, String path, LoadContext context,
                                       List<String> warnings) throws PackException, IOException {
        Read read = prefetched.get(path);
        if (read == null) {
            read = readNow(files, path, context);
        }
        if (read.failure() != null) {
            throw read.failure();
        }
        if (read.io() != null) {
            throw read.io();
        }
        warnings.addAll(read.warnings());
        return read.source();
    }

    /** Includes expanded, then dead conditional branches blanked. Line origins are unchanged by the second step. */
    private static Read readNow(PackFiles files, String path, LoadContext context) {
        try {
            ResolvedSource resolved = IncludeResolver.resolve(files, path);
            Preprocessor.Result result = Preprocessor.process(resolved.text(), new MacroTable(context.macros()), path);
            return new Read(new ResolvedSource(result.text(), resolved.origins()), result.warnings(), null, null);
        } catch (PackException e) {
            return new Read(null, List.of(), e, null);
        } catch (IOException e) {
            return new Read(null, List.of(), null, e);
        }
    }
}
