package dev.afterglow.core;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PackCompiler {
    public interface Validator {
        /** Returns the compiler's error text, or empty when the source compiles. */
        Optional<String> validate(String source, Stage stage, String name);

        /** True when validate may be called from several threads at once: programs are then compiled side by side. */
        default boolean concurrent() {
            return false;
        }
    }

    public record CompiledProgram(String name, String vertexSource, String fragmentSource, int[] drawBuffers,
                                  List<String> samplers, boolean usesUniformBlock) {
        public boolean isFinal() {
            return name.equals("final");
        }
    }

    /**
     * One pack gbuffer program rewritten for one kind of draw. quadFetchVertexSource is the vertex stage that
     * computes per-quad values from the terrain vertex buffer; it is null when the program does not need it.
     * readsWhileWritten are the colour buffers it samples that its stage writes, rising: it reads a copy of each as
     * it was when the stage's pass opened (cleared, when that opening clears it).
     */
    public record GbufferProgram(DrawKind kind, String programName, String vertexSource, String fragmentSource,
                                 int[] drawBuffers, List<String> samplers, boolean usesUniformBlock,
                                 String quadFetchVertexSource, boolean readsBlockId,
                                 List<GeometryStates.Blend> blends, int[] readsWhileWritten) {}

    /**
     * A compute program, rewritten: its source has the standard macros, and runs with dispatch's group counts.
     * samplers are the game's textures it samples, bound at 1, 2 and so on of set 0 (0 is the uniform block).
     */
    public record ComputeProgram(String name, String source, ComputeDispatch dispatch, boolean usesUniformBlock,
                                 List<String> samplers) {}

    /** What the rewriter leaves where a program declares blockEntityId on entity-format vertices. */
    private static final String BLOCK_ENTITY_ID_READ = "blockEntityId = afterglow_blockEntityIdOf(";

    /** Not a blend setting: the program keeps the blend state of the game's pipeline. Compared by identity. */
    public static final GeometryStates.Blend KEEP_BLEND = new GeometryStates.Blend(false, "", "", "", "");

    /**
     * deferredPrograms run after opaque geometry, programs at the end of the level.
     * textures are passed through from the pack unchanged.
     * gbufferError is null unless the pack's gbuffer programs were skipped; it then says why.
     * shadowProgram is null when the pack has no shadow pass; its draw buffers name shadow colour targets.
     * shadowError is null unless the shadow program was skipped; it then says why.
     * gbufferTargets are the opaque stage's attachments and translucentTargets the translucent stage's
     * (empty when the pack has no translucent program). A GbufferProgram's blends has one entry per draw buffer.
     * skyTargets and handTargets are the attachments of the sky pass and the hand pass, empty when the pack has no
     * program for them.
     * settings, customUniforms and entityIds are passed through from the pack unchanged.
     * computePrograms run after the shadow pass, in order; computeError is null unless they were left out, and then
     * says why. images are the pack's images, passed through. beginPrograms run at the start of every frame, shadow
     * pass or not; beginError likewise. passComputePrograms run just before the deferred or composite pass they are
     * keyed by, in order; passComputeError likewise, and when it is set none of them run.
     * beginFragmentPrograms and then preparePrograms run at the start of the frame, before the sky; prepareTargets
     * are the colour buffers they write, rising. prepareError is null unless both were left out, and then says why.
     * setupPrograms run once after the pack is loaded; setupError likewise.
     * shadowcompFragmentPrograms run on the shadow map after the shadow pass: their draw buffers name shadow colour
     * targets. shadowcompFragmentError likewise.
     */
    public record CompiledPack(String name, List<CompiledProgram> deferredPrograms, List<CompiledProgram> programs,
                               Map<Integer, BufferFormat> formats, List<String> unknownUniforms,
                               List<GbufferProgram> gbufferPrograms, int[] gbufferTargets, String gbufferError,
                               BlockProperties blockProperties, List<String> warnings, PackTextures textures,
                               GbufferProgram shadowProgram, ShadowSettings shadow, String shadowError,
                               int[] translucentTargets, int[] skyTargets, int[] handTargets, PackSettings settings,
                               CustomUniforms customUniforms, EntityIds entityIds,
                               List<ComputeProgram> computePrograms, String computeError, ImageDirectives images,
                               NativePasses nativePasses, List<ComputeProgram> beginPrograms, String beginError,
                               Map<String, List<ComputeProgram>> passComputePrograms, String passComputeError,
                               List<CompiledProgram> preparePrograms, List<CompiledProgram> beginFragmentPrograms,
                               int[] prepareTargets, String prepareError,
                               List<ComputeProgram> setupPrograms, String setupError,
                               List<CompiledProgram> shadowcompFragmentPrograms, String shadowcompFragmentError) {
        /** The attachments of one stage: colour buffer numbers in rising order, buffer 0 first when there are any. */
        public int[] targets(PassStage stage) {
            return switch (stage) {
                case SKY -> skyTargets;
                case OPAQUE -> gbufferTargets;
                case TRANSLUCENT -> translucentTargets;
                case HAND -> handTargets;
            };
        }

        /** The colour buffers the stage's programs read while the stage writes them, rising: see GbufferProgram. */
        public int[] readsWhileWritten(PassStage stage) {
            return gbufferPrograms.stream().filter(p -> p.kind().stage() == stage)
                .flatMapToInt(p -> java.util.Arrays.stream(p.readsWhileWritten())).distinct().sorted().toArray();
        }
    }

    /** How many colour buffers one pass can have attached, on either renderer. */
    public static final int MAX_ATTACHMENTS = 8;

    private static final Pattern ERROR_LINE = Pattern.compile(":(\\d+): error: (.*)");

    private PackCompiler() {}

    public static CompiledPack compile(ShaderPack pack, Validator validator) throws PackException {
        return compile(pack, validator, Map.of());
    }

    public static CompiledPack compile(ShaderPack pack, Validator validator, Map<String, String> vanillaIncludes)
            throws PackException {
        Map<Integer, BufferFormat> formats = new HashMap<>();
        Set<String> unknown = new LinkedHashSet<>();
        List<String> warnings = new ArrayList<>(pack.warnings());
        ShadowSettings shadowSettings;
        try {
            shadowSettings = ShadowSettings.parse(shadowSources(pack), warnings);
        } catch (PackException e) {
            if (pack.shadowProgram() != null) {
                throw e;
            }
            // Nothing will be drawn with these settings: they must not stop a pack that has no shadow pass.
            warnings.add(e.getMessage() + "; ignored, because the pack has no shadow pass");
            shadowSettings = ShadowSettings.DEFAULT;
        }
        String macros = macroDefines(pack.macros()) + pack.entityIds().defines()
            + (shadowSettings.hardwareFiltering() ? "#define AFTERGLOW_SHADOW_LINEAR\n" : "")
            + (pack.nativePasses().taau() ? "#define AFTERGLOW_TAAU\n" : "")
            + pack.nativePasses().passes().stream()
                .map(request -> "#define " + PassCatalog.macro(request.name()) + "\n")
                .collect(java.util.stream.Collectors.joining());

        // The shadow program first: when it cannot be used, the other programs are warned that there is no
        // shadow pass. The pack still runs; a pack always has something else to draw with.
        GbufferProgram shadowProgram = null;
        String shadowError = null;
        if (pack.shadowProgram() != null) {
            try {
                shadowProgram = compileShadow(pack, validator, vanillaIncludes, macros, unknown, warnings);
            } catch (PackException e) {
                shadowError = e.getMessage();
            }
        }
        boolean shadowPass = shadowProgram != null;
        List<ComputeProgram> compute = List.of();
        String computeError = null;
        try {
            compute = compileCompute(pack, pack.computePrograms(), validator, macros, unknown);
        } catch (PackException e) {
            computeError = e.getMessage();
        }
        List<ComputeProgram> begin = List.of();
        String beginError = null;
        try {
            begin = compileCompute(pack, pack.beginPrograms(), validator, macros, unknown);
        } catch (PackException e) {
            beginError = e.getMessage();
        }
        Map<String, List<ComputeProgram>> passCompute = new java.util.LinkedHashMap<>();
        String passComputeError = null;
        try {
            for (Map.Entry<String, List<ShaderPack.ComputeSource>> pass : pack.passComputePrograms().entrySet()) {
                if (pass.getKey().startsWith("prepare")) {
                    // With the prepare programs below: they stand or fall with their own stage, not with these.
                    continue;
                }
                passCompute.put(pass.getKey(), compileCompute(pack, pass.getValue(), validator, macros, unknown));
            }
        } catch (PackException e) {
            passCompute.clear();
            passComputeError = e.getMessage();
        }

        List<CompiledProgram> deferred =
            compilePost(pack.deferredPrograms(), validator, macros, formats, unknown, shadowPass, warnings,
                pack.customUniforms().slots(), pack.images().bindings("deferred"));
        List<CompiledProgram> programs = compilePost(pack.programs(), validator, macros, formats, unknown, shadowPass, warnings,
            pack.customUniforms().slots(), pack.images().bindings("composite"));
        // The programs at the start of the frame stand or fall together, and take nothing else down with them.
        List<CompiledProgram> beginFragment = List.of();
        List<CompiledProgram> prepare = List.of();
        String prepareError = null;
        if (!pack.beginFragmentPrograms().isEmpty() || !pack.preparePrograms().isEmpty()) {
            Map<Integer, BufferFormat> stageFormats = new HashMap<>();
            Set<String> stageUnknown = new LinkedHashSet<>();
            List<String> stageWarnings = new ArrayList<>();
            try {
                beginFragment = compilePost(pack.beginFragmentPrograms(), validator, macros, stageFormats, stageUnknown,
                    shadowPass, stageWarnings, pack.customUniforms().slots(), pack.images().bindings("begin"));
                prepare = compilePost(pack.preparePrograms(), validator, macros, stageFormats, stageUnknown,
                    shadowPass, stageWarnings, pack.customUniforms().slots(), pack.images().bindings("prepare"));
                Map<String, List<ComputeProgram>> prepareCompute = new java.util.LinkedHashMap<>();
                for (Map.Entry<String, List<ShaderPack.ComputeSource>> pass : pack.passComputePrograms().entrySet()) {
                    if (pass.getKey().startsWith("prepare")) {
                        prepareCompute.put(pass.getKey(), compileCompute(pack, pass.getValue(), validator, macros, stageUnknown));
                    }
                }
                passCompute.putAll(prepareCompute);
                // A format a later stage also names is that stage's, as it was before these programs were read.
                stageFormats.forEach(formats::putIfAbsent);
                unknown.addAll(stageUnknown);
                warnings.addAll(stageWarnings);
            } catch (PackException e) {
                beginFragment = List.of();
                prepare = List.of();
                prepareError = e.getMessage();
            }
        }
        java.util.TreeSet<Integer> prepareWrites = new java.util.TreeSet<>();
        for (CompiledProgram program : beginFragment) {
            for (int buffer : program.drawBuffers()) {
                prepareWrites.add(buffer);
            }
        }
        for (CompiledProgram program : prepare) {
            for (int buffer : program.drawBuffers()) {
                prepareWrites.add(buffer);
            }
        }
        int[] prepareTargets = prepareWrites.stream().mapToInt(Integer::intValue).toArray();
        List<ComputeProgram> setup = List.of();
        String setupError = null;
        try {
            setup = compileCompute(pack, pack.setupPrograms(), validator, macros, unknown);
        } catch (PackException e) {
            setupError = e.getMessage();
        }
        List<CompiledProgram> shadowcompFragment = List.of();
        String shadowcompFragmentError = null;
        if (!pack.shadowcompFragmentPrograms().isEmpty()) {
            if (shadowProgram == null) {
                warnings.add("the shadowcomp fragment programs are not run: the shadow program could not be used");
            } else {
                try {
                    shadowcompFragment = compileShadowcompFragments(pack, validator, macros, unknown, warnings);
                } catch (PackException e) {
                    shadowcompFragmentError = e.getMessage();
                }
            }
        }
        // A pack whose gbuffer programs cannot be used still runs its composite and final programs. With
        // nothing else to run, the gbuffer error is the pack's error.
        Gbuffers gbuffers;
        String gbufferError = null;
        try {
            gbuffers = compileGbuffers(pack, validator, vanillaIncludes, macros, formats, unknown, warnings, shadowPass);
        } catch (PackException e) {
            if (programs.isEmpty() && deferred.isEmpty()) {
                throw e;
            }
            gbuffers = new Gbuffers(List.of(), emptyTargets(), false);
            gbufferError = e.getMessage();
        }
        boolean readsBlockId = gbuffers.readsBlockId() || (shadowProgram != null && shadowProgram.readsBlockId());
        BlockProperties blockProperties = readsBlockId && !pack.blockProperties().isEmpty()
            ? BlockProperties.parse(pack.blockProperties()) : BlockProperties.EMPTY;
        if (formats.get(0) != null && formats.get(0).integer()) {
            // The level is drawn into colour buffer 0, with the game's blending: it stays a colour format.
            warnings.add("colortex0 is declared " + formats.get(0) + "; an integer format is ignored for it");
            formats.remove(0);
        }
        return new CompiledPack(pack.name(), List.copyOf(deferred), List.copyOf(programs), Map.copyOf(formats),
            List.copyOf(unknown), gbuffers.programs(), gbuffers.targets().get(PassStage.OPAQUE), gbufferError, blockProperties,
            List.copyOf(warnings), pack.textures(), shadowProgram, shadowSettings, shadowError,
            gbuffers.targets().get(PassStage.TRANSLUCENT), gbuffers.targets().get(PassStage.SKY),
            gbuffers.targets().get(PassStage.HAND), pack.settings(), pack.customUniforms(), pack.entityIds(),
            compute, computeError, pack.images(), pack.nativePasses(), begin, beginError,
            java.util.Collections.unmodifiableMap(passCompute), passComputeError,
            List.copyOf(prepare), List.copyOf(beginFragment), prepareTargets, prepareError,
            setup, setupError, List.copyOf(shadowcompFragment), shadowcompFragmentError);
    }

    /**
     * The full-screen programs run on the shadow map. They are rewritten like any full-screen program, but their
     * draw buffers are shadow colour targets, and a colour buffer format they declare means nothing here.
     */
    private static List<CompiledProgram> compileShadowcompFragments(ShaderPack pack, Validator validator, String macros,
                                                                    Set<String> unknown, List<String> warnings)
            throws PackException {
        Set<String> stageUnknown = new LinkedHashSet<>();
        List<String> stageWarnings = new ArrayList<>();
        List<CompiledProgram> programs = compilePost(pack.shadowcompFragmentPrograms(), validator, macros, new HashMap<>(),
            stageUnknown, true, stageWarnings, pack.customUniforms().slots(), pack.images().bindings());
        for (CompiledProgram program : programs) {
            for (int buffer : program.drawBuffers()) {
                if (buffer > 1) {
                    throw new PackException(program.name() + " writes shadowcolor" + buffer
                        + "; Afterglow has shadowcolor0 and shadowcolor1", "shaders/" + program.name() + ".fsh", 0);
                }
            }
        }
        unknown.addAll(stageUnknown);
        warnings.addAll(stageWarnings);
        return programs;
    }

    /** Every program's text, the shadow program's first: its value for a shadow constant wins. */
    private static List<String> shadowSources(ShaderPack pack) {
        List<ShaderPack.ProgramSource> all = new ArrayList<>();
        if (pack.shadowProgram() != null) {
            all.add(pack.shadowProgram());
        }
        all.addAll(pack.gbufferPrograms());
        all.addAll(pack.deferredPrograms());
        all.addAll(pack.programs());
        all.addAll(pack.beginFragmentPrograms());
        all.addAll(pack.preparePrograms());
        all.addAll(pack.shadowcompFragmentPrograms());
        List<String> texts = new ArrayList<>();
        for (ShaderPack.ProgramSource program : all) {
            if (program.vertex() != null) {
                texts.add(program.vertex().text());
            }
            texts.add(program.fragment().text());
        }
        return texts;
    }

    private static void warnAboutShadowSamplers(String program, Set<String> samplers, boolean shadowPass, List<String> warnings) {
        if (shadowPass) {
            return;
        }
        for (String sampler : samplers) {
            if (SamplerNames.isShadow(SamplerNames.resolve(sampler))) {
                String warning = program + " samples " + sampler + ", but the pack has no shadow pass; it reads as fully lit";
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            }
        }
    }

    /** The shadow program: terrain drawn into the shadow map's two colour targets. */
    private static GbufferProgram compileShadow(ShaderPack pack, Validator validator,
                                                Map<String, String> vanillaIncludes, String macros, Set<String> unknown,
                                                List<String> warnings) throws PackException {
        ShaderPack.ProgramSource program = pack.shadowProgram();
        String vertexFile = "shaders/shadow.vsh";
        String fragmentFile = "shaders/shadow.fsh";
        PassDirectives directives;
        try {
            directives = PassDirectives.parse(program.fragment().text());
        } catch (PackException e) {
            throw new PackException(e.getMessage(), fragmentFile, 0);
        }
        int[] drawBuffers = directives.drawBuffers();
        for (int buffer : drawBuffers) {
            if (buffer > 1) {
                throw new PackException("the shadow program writes shadowcolor" + buffer
                    + "; Afterglow has shadowcolor0 and shadowcolor1", fragmentFile, 0);
            }
        }
        GlslRewriter.Result vertex;
        GlslRewriter.Result fragment;
        try {
            vertex = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX, VertexLayout.shadow(), new int[0],
                GlslRewriter.Varyings.NONE, pack.customUniforms().slots(), pack.images().bindings());
        } catch (PackException e) {
            throw new PackException(e.getMessage(), vertexFile, 0);
        }
        try {
            // Attachment n of the shadow pass is shadowcolor n.
            fragment = GlslRewriter.rewriteGbuffer(program.fragment().text(), Stage.FRAGMENT, VertexLayout.shadow(), drawBuffers,
                vertex.varyings(), pack.customUniforms().slots(), pack.images().bindings());
        } catch (PackException e) {
            throw new PackException(e.getMessage(), fragmentFile, 0);
        }
        String vertexSource = withDefines(vertex.source(), macros);
        String fragmentSource = withAlphaTest(withDefines(fragment.source(), macros), pack.geometryStates(), "shadow");
        List<GeometryStates.Blend> blends = blendsOf(pack.geometryStates(), "shadow", drawBuffers, warnings);
        Set<String> samplers = new LinkedHashSet<>(vertex.samplers());
        samplers.addAll(fragment.samplers());
        for (String sampler : samplers) {
            // A custom texture is bound under its name, whatever else the name would mean.
            if (sampler.equals("Sampler0") || sampler.equals("Sampler2") || pack.textures().custom().containsKey(sampler)) {
                continue;
            }
            int slot = SamplerNames.resolve(sampler);
            if (SamplerNames.isShadow(slot)) {
                throw new PackException("sampler " + sampler + " reads the shadow map, which the shadow pass is writing",
                    fragmentFile, 0);
            }
            if (slot == SamplerNames.UNSUPPORTED || slot == SamplerNames.DEPTH || slot == SamplerNames.DEPTH_NO_TRANSLUCENTS
                    || slot == SamplerNames.DEPTH_NO_HAND) {
                String warning = "shadow samples " + sampler + ", which Afterglow does not provide there; it reads as black";
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            }
        }
        List<String> forms = List.of("#define ALPHA_CUTOUT 0.5\n", "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.5\n",
            "#define MULTIDRAW_TERRAIN\n#define AFTERGLOW_Z_ZERO_TO_ONE\n");
        for (String defines : forms) {
            check(validator, IncludeExpander.expand(withDefines(fragmentSource, defines), vanillaIncludes),
                Stage.FRAGMENT, "shadow", program.fragment(), fragmentFile);
            check(validator, IncludeExpander.expand(withDefines(vertexSource, defines), vanillaIncludes),
                Stage.VERTEX, "shadow", program.vertex(), vertexFile);
        }
        String quadFetchVertex = null;
        GlslRewriter.Result fetch;
        try {
            fetch = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX, VertexLayout.shadowQuadFetch(),
                new int[0], GlslRewriter.Varyings.NONE, pack.customUniforms().slots(), pack.images().bindings());
        } catch (PackException e) {
            throw new PackException(e.getMessage(), vertexFile, 0);
        }
        if (fetch.usesQuadFetch()) {
            String fetchSource = withDefines(fetch.source(), macros);
            try {
                for (String defines : forms) {
                    check(validator, IncludeExpander.expand(withDefines(fetchSource, defines), vanillaIncludes),
                        Stage.VERTEX, "shadow", program.vertex(), vertexFile);
                }
                quadFetchVertex = fetchSource;
            } catch (PackException e) {
                warnings.add("shadow: per-quad normals, tangents and mid-texture coordinates are off: " + e.getMessage());
            }
        }
        unknown.addAll(vertex.unknownUniforms());
        unknown.addAll(fragment.unknownUniforms());
        return new GbufferProgram(DrawKind.TERRAIN, "shadow", vertexSource, fragmentSource, drawBuffers,
            List.copyOf(samplers), vertex.usesUniformBlock() || fragment.usesUniformBlock(), quadFetchVertex,
            vertex.source().contains("mc_Entity = "), blends, new int[0]);
    }

    /** The stage whose texture.STAGE.NAME lines a compute program sees: that of the pass it runs before, or none. */
    private static String textureStage(String program) {
        for (String stage : List.of("deferred", "composite", "prepare", "begin")) {
            if (program.startsWith(stage)) {
                return stage;
            }
        }
        return "";
    }

    /** One stage's compute programs, rewritten and validated in order; the first that fails leaves them all out. */
    private static List<ComputeProgram> compileCompute(ShaderPack pack, List<ShaderPack.ComputeSource> sources,
                                                       Validator validator, String macros,
                                                       Set<String> unknown) throws PackException {
        List<ComputeProgram> programs = new ArrayList<>();
        for (ShaderPack.ComputeSource program : sources) {
            String file = "shaders/" + program.name() + ".csh";
            GlslRewriter.Result result;
            ComputeDispatch dispatch;
            try {
                result = GlslRewriter.rewriteCompute(program.source().text(), pack.customUniforms().slots(),
                    pack.images().bindings(textureStage(program.name())));
                dispatch = ComputeDispatch.parse(program.source().text());
            } catch (PackException e) {
                throw new PackException(e.getMessage(), file, 0);
            }
            String source = withDefines(result.source(), macros);
            check(validator, source, Stage.COMPUTE, program.name(), program.source(), file);
            unknown.addAll(result.unknownUniforms());
            programs.add(new ComputeProgram(program.name(), source, dispatch, result.usesUniformBlock(), result.samplers()));
        }
        return List.copyOf(programs);
    }

    /** One blend setting per draw buffer of a geometry program; a line for a buffer it does not write is reported. */
    private static List<GeometryStates.Blend> blendsOf(GeometryStates states, String program, int[] drawBuffers,
                                                       List<String> warnings) {
        List<GeometryStates.Blend> blends = new ArrayList<>();
        for (int buffer : drawBuffers) {
            blends.add(states.blendFor(program, buffer).orElse(KEEP_BLEND));
        }
        for (int buffer : new TreeSet<>(states.bufferBlend().getOrDefault(program, Map.of()).keySet())) {
            if (java.util.Arrays.stream(drawBuffers).noneMatch(b -> b == buffer)) {
                String warning = "blend." + program + " names colour buffer " + buffer + ", which the program does not write; ignored";
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            }
        }
        return List.copyOf(blends);
    }

    /** The pack's alphaTest setting for a program, as the define its generated fragment main reads. */
    private static String withAlphaTest(String fragmentSource, GeometryStates states, String program) {
        Optional<GeometryStates.AlphaTest> alphaTest = states.alphaTestFor(program);
        if (alphaTest.isEmpty()) {
            return fragmentSource;
        }
        return withDefines(fragmentSource, alphaTest.get().off() ? "#define AFTERGLOW_NO_ALPHA_TEST\n"
            : "#define AFTERGLOW_ALPHA_TEST " + alphaTest.get().greaterThan() + "\n");
    }


    /** Full-screen programs of one stage, rewritten and validated in order. */
    private static List<CompiledProgram> compilePost(List<ShaderPack.ProgramSource> sources, Validator validator,
                                                     String macros, Map<Integer, BufferFormat> formats,
                                                     Set<String> unknown, boolean shadowPass, List<String> warnings,
                                                     Map<String, Integer> customSlots,
                                                     Map<String, ImageDirectives.Binding> images)
            throws PackException {
        List<PostResult> results = inOrder(validator.concurrent(), sources.size(), i -> {
            PostResult result = new PostResult();
            try {
                result.program = compilePostProgram(sources.get(i), validator, macros, result.formats, result.unknown,
                    shadowPass, result.warnings, customSlots, images);
            } catch (PackException e) {
                result.failure = e;
            }
            return result;
        });
        List<CompiledProgram> programs = new ArrayList<>();
        for (PostResult result : results) {
            formats.putAll(result.formats);
            warnings.addAll(result.warnings);
            if (result.failure != null) {
                throw result.failure;
            }
            unknown.addAll(result.unknown);
            programs.add(result.program);
        }
        return programs;
    }

    private static final class PostResult {
        CompiledProgram program;
        PackException failure;
        final Map<Integer, BufferFormat> formats = new HashMap<>();
        final List<String> warnings = new ArrayList<>();
        final Set<String> unknown = new LinkedHashSet<>();
    }

    /** One full-screen program, rewritten and validated. Touches nothing shared. */
    private static CompiledProgram compilePostProgram(ShaderPack.ProgramSource program, Validator validator, String macros,
                                                      Map<Integer, BufferFormat> formats, Set<String> unknown,
                                                      boolean shadowPass, List<String> warnings,
                                                      Map<String, Integer> customSlots,
                                                      Map<String, ImageDirectives.Binding> images) throws PackException {
        String fragmentFile = "shaders/" + program.name() + ".fsh";
        PassDirectives directives;
        try {
            directives = PassDirectives.parse(program.fragment().text());
        } catch (PackException e) {
            throw new PackException(e.getMessage(), fragmentFile, 0);
        }
        formats.putAll(directives.formats());
        int[] drawBuffers = program.name().equals("final") ? new int[] {0} : directives.drawBuffers();

        // The vertex stage is rewritten first: it decides the locations the fragment stage must read from.
        String vertexFile = "shaders/" + program.name() + ".vsh";
        GlslRewriter.Result vertex = program.vertex() == null ? null
            : rewrite(program.vertex(), Stage.VERTEX, 0, vertexFile, GlslRewriter.Varyings.NONE, customSlots, images);
        GlslRewriter.Result fragment = rewrite(program.fragment(), Stage.FRAGMENT, drawBuffers.length, fragmentFile,
            vertex == null ? GlslRewriter.DEFAULT_VARYINGS : vertex.varyings(), customSlots, images);
        String fragmentSource = withDefines(fragment.source(), macros);
        check(validator, fragmentSource, Stage.FRAGMENT, program.name(), program.fragment(), fragmentFile);

        String vertexSource = GlslRewriter.DEFAULT_VERTEX;
        Set<String> samplers = new LinkedHashSet<>(fragment.samplers());
        boolean usesBlock = fragment.usesUniformBlock();
        unknown.addAll(fragment.unknownUniforms());
        if (vertex != null) {
            vertexSource = withDefines(vertex.source(), macros);
            check(validator, vertexSource, Stage.VERTEX, program.name(), program.vertex(), vertexFile);
            samplers.addAll(vertex.samplers());
            usesBlock |= vertex.usesUniformBlock();
            unknown.addAll(vertex.unknownUniforms());
        }
        warnAboutShadowSamplers(program.name(), samplers, shadowPass, warnings);
        return new CompiledProgram(program.name(), vertexSource, fragmentSource, drawBuffers,
            List.copyOf(samplers), usesBlock);
    }

    private record Gbuffers(List<GbufferProgram> programs, Map<PassStage, int[]> targets, boolean readsBlockId) {}

    private static Map<PassStage, int[]> emptyTargets() {
        Map<PassStage, int[]> targets = new java.util.EnumMap<>(PassStage.class);
        for (PassStage stage : PassStage.values()) {
            targets.put(stage, new int[0]);
        }
        return targets;
    }

    /** One kind cannot be drawn by the program selected for it; the game draws that kind and the pack goes on. */
    private static final class KindUnusable extends Exception {
        final DrawKind kind;
        final String warning;

        KindUnusable(DrawKind kind, String warning) {
            this.kind = kind;
            this.warning = warning;
        }
    }

    /**
     * A program a pack wrote for one kind must work, or the pack's gbuffer programs are skipped. A program
     * standing in for a kind added later that cannot draw it, and any program for particles, weather or
     * translucent entities that cannot be used, is simply not used for it: that kind is left out
     * and the rest compiled again, since a stage's attachments depend on which kinds it has.
     */
    private static Gbuffers compileGbuffers(ShaderPack pack, Validator validator, Map<String, String> vanillaIncludes,
                                            String macros, Map<Integer, BufferFormat> formats, Set<String> unknown,
                                            List<String> warnings, boolean shadowPass)
            throws PackException {
        Set<DrawKind> leftToTheGame = java.util.EnumSet.noneOf(DrawKind.class);
        List<String> kindWarnings = new ArrayList<>();
        while (true) {
            Map<Integer, BufferFormat> attemptFormats = new HashMap<>(formats);
            Set<String> attemptUnknown = new LinkedHashSet<>(unknown);
            List<String> attemptWarnings = new ArrayList<>(warnings);
            try {
                Gbuffers gbuffers = compileGbufferKinds(pack, validator, vanillaIncludes, macros, attemptFormats,
                    attemptUnknown, attemptWarnings, shadowPass, leftToTheGame);
                formats.putAll(attemptFormats);
                unknown.addAll(attemptUnknown);
                warnings.clear();
                warnings.addAll(attemptWarnings);
                warnings.addAll(kindWarnings);
                return gbuffers;
            } catch (KindUnusable e) {
                leftToTheGame.add(e.kind);
                kindWarnings.add(e.warning);
            }
        }
    }

    /** True when the program selected for a kind may be left out: a stand-in for a later kind, or any program of the newest. */
    private static boolean mayBeLeftOut(DrawKind kind, String programName) {
        return (!programName.equals(ProgramSelector.specific(kind)) && kind.standInMayFail()) || kind.anyProgramMayFail();
    }

    private static boolean writes(PassDirectives directives, int buffer) {
        return java.util.Arrays.stream(directives.drawBuffers()).anyMatch(b -> b == buffer);
    }

    private static Gbuffers compileGbufferKinds(ShaderPack pack, Validator validator, Map<String, String> vanillaIncludes,
                                                String macros, Map<Integer, BufferFormat> formats, Set<String> unknown,
                                                List<String> warnings, boolean shadowPass, Set<DrawKind> leftToTheGame)
            throws PackException, KindUnusable {
        // Gbuffer programs: first decide the pass's attachments, then rewrite each program for each kind.
        Map<String, ShaderPack.ProgramSource> byName = new LinkedHashMap<>();
        pack.gbufferPrograms().forEach(p -> byName.put(p.name(), p));
        Map<DrawKind, ShaderPack.ProgramSource> selected = new LinkedHashMap<>();
        Map<String, PassDirectives> gbufferDirectives = new HashMap<>();
        Map<PassStage, TreeSet<Integer>> stageSets = new java.util.EnumMap<>(PassStage.class);
        for (PassStage stage : PassStage.values()) {
            stageSets.put(stage, new TreeSet<>());
        }
        for (DrawKind kind : DrawKind.values()) {
            Optional<String> name = leftToTheGame.contains(kind) ? Optional.empty() : ProgramSelector.select(kind, byName.keySet());
            if (name.isEmpty()) {
                continue;
            }
            ShaderPack.ProgramSource program = byName.get(name.get());
            selected.put(kind, program);
            String file = "shaders/" + program.name() + ".fsh";
            PassDirectives directives;
            try {
                directives = PassDirectives.parse(program.fragment().text());
            } catch (PackException e) {
                if (kind.anyProgramMayFail()) {
                    throw new KindUnusable(kind, program.name() + " is not used for " + kind.description() + ": " + e.getMessage());
                }
                throw new PackException(e.getMessage(), file, 0);
            }
            gbufferDirectives.put(program.name(), directives);
            formats.putAll(directives.formats());
            for (int buffer : directives.drawBuffers()) {
                stageSets.get(kind.stage()).add(buffer);
            }
        }
        // Buffer 0 is the game's own target: attached in every stage that has a program.
        Map<PassStage, int[]> stageTargets = emptyTargets();
        for (PassStage stage : PassStage.values()) {
            if (selected.keySet().stream().anyMatch(k -> k.stage() == stage)) {
                stageSets.get(stage).add(0);
            }
            stageTargets.put(stage, stageSets.get(stage).stream().mapToInt(Integer::intValue).toArray());
        }
        // A pack has sixteen colour buffers and a pass eight attachments. The last program of the stage that may
        // be left out is; when none may, the stage cannot be drawn.
        for (PassStage stage : PassStage.values()) {
            int count = stageTargets.get(stage).length;
            if (count <= MAX_ATTACHMENTS) {
                continue;
            }
            String message = "the " + stage.name().toLowerCase(java.util.Locale.ROOT) + " stage would write " + count
                + " colour buffers, and a pass can have " + MAX_ATTACHMENTS;
            List<DrawKind> kinds = selected.keySet().stream().filter(k -> k.stage() == stage).toList();
            for (int i = kinds.size() - 1; i >= 0; i--) {
                DrawKind kind = kinds.get(i);
                String name = selected.get(kind).name();
                if (!mayBeLeftOut(kind, name)) {
                    continue;
                }
                // Leaving a kind out only helps when its program brings a buffer no other program of the stage writes.
                boolean helps = false;
                for (int buffer : gbufferDirectives.get(name).drawBuffers()) {
                    helps |= buffer != 0 && kinds.stream().filter(k -> !selected.get(k).name().equals(name))
                        .noneMatch(k -> writes(gbufferDirectives.get(selected.get(k).name()), buffer));
                }
                if (helps) {
                    throw new KindUnusable(kind, name + " is not used for " + kind.description() + ": " + message);
                }
            }
            throw new PackException(message, null, 0);
        }

        // Each kind's program is rewritten and validated on its own, so they are done side by side; what they
        // found is taken in the kinds' order, as if they had been done one after another.
        List<Map.Entry<DrawKind, ShaderPack.ProgramSource>> entries = List.copyOf(selected.entrySet());
        List<KindResult> results = inOrder(validator.concurrent(), entries.size(), i -> {
            KindResult result = new KindResult();
            try {
                result.program = compileKind(entries.get(i).getKey(), entries.get(i).getValue(), pack, validator,
                    vanillaIncludes, macros, stageTargets, gbufferDirectives, selected, shadowPass, result.warnings,
                    result.unknown);
            } catch (PackException e) {
                result.failure = e;
            } catch (KindUnusable e) {
                result.unusable = e;
            }
            return result;
        });
        List<GbufferProgram> gbufferPrograms = new ArrayList<>();
        boolean anyReadsBlockId = false;
        for (KindResult result : results) {
            for (String warning : result.warnings) {
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            }
            if (result.unusable != null) {
                throw result.unusable;
            }
            if (result.failure != null) {
                throw result.failure;
            }
            unknown.addAll(result.unknown);
            gbufferPrograms.add(result.program);
            anyReadsBlockId |= result.program.readsBlockId();
        }
        return new Gbuffers(List.copyOf(gbufferPrograms), stageTargets, anyReadsBlockId);
    }

    /** What compiling one kind's program gave: the program, or why not, and what it has to say. */
    private static final class KindResult {
        GbufferProgram program;
        PackException failure;
        KindUnusable unusable;
        final List<String> warnings = new ArrayList<>();
        final Set<String> unknown = new LinkedHashSet<>();
    }

    /** task(0) to task(count - 1), in that order in the result; side by side when parallel. */
    private static <T> List<T> inOrder(boolean parallel, int count, java.util.function.IntFunction<T> task) {
        java.util.stream.IntStream range = java.util.stream.IntStream.range(0, count);
        return (parallel ? range.parallel() : range).mapToObj(task).toList();
    }

    /** One kind's program, rewritten for that kind's vertex data and stage and validated. Touches nothing shared. */
    private static GbufferProgram compileKind(DrawKind kind, ShaderPack.ProgramSource program, ShaderPack pack,
                                              Validator validator, Map<String, String> vanillaIncludes, String macros,
                                              Map<PassStage, int[]> stageTargets,
                                              Map<String, PassDirectives> gbufferDirectives,
                                              Map<DrawKind, ShaderPack.ProgramSource> selected, boolean shadowPass,
                                              List<String> warnings, Set<String> unknown)
            throws PackException, KindUnusable {
        try {
            VertexLayout layout = VertexLayout.of(kind);
            // Each stage has its own attachments: a program's slots and what it may sample follow its stage.
            int[] targets = stageTargets.get(kind.stage());
            int[] drawBuffers = gbufferDirectives.get(program.name()).drawBuffers();
            int[] slots = new int[drawBuffers.length];
            for (int i = 0; i < drawBuffers.length; i++) {
                slots[i] = java.util.Arrays.binarySearch(targets, drawBuffers[i]);
            }
            String vertexFile = "shaders/" + program.name() + ".vsh";
            String fragmentFile = "shaders/" + program.name() + ".fsh";
            GlslRewriter.Result vertex;
            GlslRewriter.Result fragment;
            try {
                vertex = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX, layout, new int[0],
                    GlslRewriter.Varyings.NONE, pack.customUniforms().slots(), pack.images().bindings("gbuffers"));
            } catch (PackException e) {
                throw new PackException(e.getMessage(), vertexFile, 0);
            }
            try {
                fragment = GlslRewriter.rewriteGbuffer(program.fragment().text(), Stage.FRAGMENT, layout, slots,
                    vertex.varyings(), pack.customUniforms().slots(), pack.images().bindings("gbuffers"));
            } catch (PackException e) {
                throw new PackException(e.getMessage(), fragmentFile, 0);
            }
            String vertexSource = withDefines(vertex.source(), macros);
            String fragmentSource = withAlphaTest(withDefines(fragment.source(), macros), pack.geometryStates(), program.name());
            // The game's particle shader drops nearly clear texels itself; the pipelines carry no cutout define.
            if (kind.particleFormat() && pack.geometryStates().alphaTestFor(program.name()).isEmpty()) {
                fragmentSource = withDefines(fragmentSource, "#define AFTERGLOW_ALPHA_TEST 0.1\n");
            }
            List<GeometryStates.Blend> blends = blendsOf(pack.geometryStates(), program.name(), drawBuffers, warnings);
            Set<String> samplers = new LinkedHashSet<>(vertex.samplers());
            samplers.addAll(fragment.samplers());
            java.util.TreeSet<Integer> readsWhileWritten = new java.util.TreeSet<>();
            for (String sampler : samplers) {
                if (sampler.equals("Sampler0") || sampler.equals("Sampler2") || pack.textures().custom().containsKey(sampler)) {
                    continue;
                }
                // Anything attached to the open pass cannot be read in it: its targets and its depth.
                int slot = SamplerNames.resolve(sampler);
                if (slot >= 0 && java.util.Arrays.binarySearch(targets, slot) >= 0) {
                    // A program that worked before a later kind put this buffer among the stage's attachments
                    // keeps working: the later kind is left out. Buffer 0 is attached in every stage anyway.
                    if (!mayBeLeftOut(kind, program.name()) && slot != 0) {
                        for (Map.Entry<DrawKind, ShaderPack.ProgramSource> other : selected.entrySet()) {
                            String otherName = other.getValue().name();
                            if (other.getKey().stage() == kind.stage() && mayBeLeftOut(other.getKey(), otherName)
                                    && writes(gbufferDirectives.get(otherName), slot)) {
                                throw new KindUnusable(other.getKey(), otherName + " is not used for "
                                    + other.getKey().description() + ": it writes colour buffer " + slot + ", which "
                                    + program.name() + " reads");
                            }
                        }
                    }
                    if (slot == 0) {
                        throw new PackException("sampler " + sampler + " reads colour buffer 0, which the gbuffer pass is writing",
                            fragmentFile, 0);
                    }
                    // On Iris the program samples the texture being drawn into. Here it reads a copy taken when the
                    // stage's pass opened: what earlier stages wrote, without what this stage has drawn so far.
                    readsWhileWritten.add(slot);
                    String warning = program.name() + " reads colour buffer " + slot + " (" + sampler + ") as it was when "
                        + kind.stage().name().toLowerCase(java.util.Locale.ROOT) + " drawing began, not as this stage draws it";
                    if (!warnings.contains(warning)) {
                        warnings.add(warning);
                    }
                    continue;
                }
                // The depth being drawn cannot be read (on Iris these sample it). A stage after the opaque one reads the
                // depth captured before it, as depthtex0 too (BSL's rain); the sky and opaque stages read the depth they
                // begin with, the far plane (Lite's, Mellow's and I Like Vanilla's terrain include libraries that read it).
                boolean captured = slot == SamplerNames.DEPTH_NO_TRANSLUCENTS || slot == SamplerNames.DEPTH_NO_HAND;
                if ((slot == SamplerNames.DEPTH || captured) && !kind.stage().afterOpaque()) {
                    String warning = program.name() + " reads " + sampler + " as the far plane: the depth being drawn cannot be read";
                    if (!warnings.contains(warning)) {
                        warnings.add(warning);
                    }
                } else if (slot == SamplerNames.DEPTH) {
                    String warning = program.name() + " reads " + sampler + " as the depth before translucents were drawn";
                    if (!warnings.contains(warning)) {
                        warnings.add(warning);
                    }
                }
                // Black is what `specular` reads from a resource pack without specular maps: nothing to warn of.
                if (slot == SamplerNames.UNSUPPORTED && !sampler.equals("specular")) {
                    String warning = program.name() + " samples " + sampler + ", which Afterglow does not provide; it reads as black";
                    if (!warnings.contains(warning)) {
                        warnings.add(warning);
                    }
                }
            }
            if (kind.isSky()) {
                // The sky's pipelines bind no lightmap, and only the sun and moon have a texture.
                String missing = samplers.contains("Sampler2") ? "the lightmap"
                    : kind != DrawKind.SKY_TEXTURED && samplers.contains("Sampler0") ? "a texture" : null;
                if (missing != null) {
                    throw new KindUnusable(kind, program.name() + " is not used for " + kind.description() + ": it samples "
                        + missing + ", which that part of the sky is drawn without");
                }
            }
            warnAboutShadowSamplers(program.name(), samplers, shadowPass, warnings);
            // Validate the forms vanilla compiles: terrain with and without multi-draw, both with a cutout.
            List<String> forms = kind.isTerrain()
                ? List.of("#define ALPHA_CUTOUT 0.5\n", "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.5\n")
                : List.of("#define ALPHA_CUTOUT 0.5\n");
            List<Check> checks = new ArrayList<>();
            for (String defines : forms) {
                checks.add(new Check(IncludeExpander.expand(withDefines(fragmentSource, defines), vanillaIncludes),
                    Stage.FRAGMENT, program.fragment(), fragmentFile));
                checks.add(new Check(IncludeExpander.expand(withDefines(vertexSource, defines), vanillaIncludes),
                    Stage.VERTEX, program.vertex(), vertexFile));
            }
            checkAll(validator, program.name(), checks);
            String quadFetchVertex = null;
            boolean readsBlockId = false;
            if (kind.isTerrain()) {
                // The generated main assigns mc_Entity exactly when the pack declares that attribute.
                readsBlockId = vertex.source().contains("mc_Entity = ");
                GlslRewriter.Result fetch;
                try {
                    fetch = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX,
                        VertexLayout.terrainQuadFetch(kind), new int[0], GlslRewriter.Varyings.NONE,
                        pack.customUniforms().slots(), pack.images().bindings("gbuffers"));
                } catch (PackException e) {
                    throw new PackException(e.getMessage(), vertexFile, 0);
                }
                if (fetch.usesQuadFetch()) {
                    String fetchSource = withDefines(fetch.source(), macros);
                    try {
                        List<Check> fetchChecks = new ArrayList<>();
                        for (String defines : forms) {
                            fetchChecks.add(new Check(IncludeExpander.expand(withDefines(fetchSource, defines), vanillaIncludes),
                                Stage.VERTEX, program.vertex(), vertexFile));
                        }
                        checkAll(validator, program.name(), fetchChecks);
                        quadFetchVertex = fetchSource;
                    } catch (PackException e) {
                        // The program still runs with the constant normal and tangent it had before this variant existed.
                        warnings.add(program.name() + ": per-quad normals, tangents and mid-texture coordinates are off: "
                            + e.getMessage());
                    }
                }
            }
            // A block entity's ID is its block's, from the same table.
            readsBlockId |= vertexSource.contains(BLOCK_ENTITY_ID_READ) || fragmentSource.contains(BLOCK_ENTITY_ID_READ);
            unknown.addAll(vertex.unknownUniforms());
            unknown.addAll(fragment.unknownUniforms());
            return new GbufferProgram(kind, program.name(), vertexSource, fragmentSource, drawBuffers,
                List.copyOf(samplers), vertex.usesUniformBlock() || fragment.usesUniformBlock(), quadFetchVertex,
                readsBlockId, blends, readsWhileWritten.stream().mapToInt(Integer::intValue).toArray());
        } catch (PackException e) {
            if (mayBeLeftOut(kind, program.name())) {
                throw new KindUnusable(kind, program.name() + " is not used for " + kind.description() + ": " + e.getMessage());
            }
            throw e;
        }
    }

    /** The pack's standard macros as #define lines, in a stable order. */
    static String macroDefines(Map<String, String> macros) {
        StringBuilder sb = new StringBuilder();
        macros.entrySet().stream().sorted(Map.Entry.comparingByKey())
            .forEach(e -> sb.append("#define ").append(e.getKey()).append(e.getValue().isEmpty() ? "" : " " + e.getValue()).append('\n'));
        return sb.toString();
    }

    /** Inserts #define lines after the #version line, the way the game applies a pipeline's shader defines. */
    public static String withDefines(String source, String defines) {
        int firstLineEnd = source.indexOf('\n') + 1;
        return source.substring(0, firstLineEnd) + defines + source.substring(firstLineEnd);
    }

    private static GlslRewriter.Result rewrite(ResolvedSource source, Stage stage, int drawBufferCount, String file,
                                               GlslRewriter.Varyings upstream, Map<String, Integer> customSlots,
                                               Map<String, ImageDirectives.Binding> images)
            throws PackException {
        try {
            return GlslRewriter.rewrite(source.text(), stage, drawBufferCount, upstream, customSlots, images);
        } catch (PackException e) {
            throw new PackException(e.getMessage(), file, 0);
        }
    }

    /** One source to validate, with where its lines came from. */
    private record Check(String rewritten, Stage stage, ResolvedSource original, String file) {}

    /** Validates several sources of one program, side by side when the validator allows; the first that fails is reported. */
    private static void checkAll(Validator validator, String name, List<Check> checks) throws PackException {
        List<PackException> failures = inOrder(validator.concurrent(), checks.size(), i -> {
            Check c = checks.get(i);
            try {
                check(validator, c.rewritten(), c.stage(), name, c.original(), c.file());
                return null;
            } catch (PackException e) {
                return e;
            }
        });
        for (PackException failure : failures) {
            if (failure != null) {
                throw failure;
            }
        }
    }

    private static void check(Validator validator, String rewritten, Stage stage, String name, ResolvedSource original,
                              String file) throws PackException {
        Optional<String> error = validator.validate(rewritten, stage, name);
        if (error.isEmpty()) {
            return;
        }
        Matcher m = ERROR_LINE.matcher(error.get());
        if (m.find()) {
            ResolvedSource.LineOrigin origin = original.originOf(Integer.parseInt(m.group(1)));
            throw new PackException(m.group(2).trim(), origin.file(), origin.line());
        }
        throw new PackException(error.get().trim(), file, 0);
    }
}
