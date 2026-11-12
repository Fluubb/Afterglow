package dev.afterglow.core;

import dev.afterglow.core.GlslRewriter.Stage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Not a test of Afterglow: a survey of a real pack. It reads every program of one dimension the way the mod does,
 * keeps going after each failure, and writes down everything that stops the pack, grouped by cause.
 *
 * Runs only when AFTERGLOW_SURVEY_PACK names a pack folder or zip:
 *   AFTERGLOW_SURVEY_PACK=run/shaderpacks/Pack.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun
 * Optional: AFTERGLOW_SURVEY_OPTIONS="NAME=value,OTHER=value", AFTERGLOW_SURVEY_DIMENSION, AFTERGLOW_SURVEY_OUT.
 */
class PackSurvey {
    private static final Pattern POST = Pattern.compile("(composite|deferred)\\d*|final");
    private static final Pattern ERROR_LINE = Pattern.compile("(?m)^[^\\n]*?:(\\d+): error: (.*)$");

    /** One cause, the programs it stops, and the first pack line it was seen at. */
    private static final class Cause {
        final TreeSet<String> programs = new TreeSet<>();
        String where = "";
    }

    private final Map<String, Cause> causes = new TreeMap<>();
    private final TreeSet<String> unknownUniforms = new TreeSet<>();
    private final TreeSet<String> samplers = new TreeSet<>();
    private final List<String> clean = new ArrayList<>();
    private final List<String> notLoaded = new ArrayList<>();
    private long readNanos;
    private long rewriteNanos;
    private long validateNanos;

    @Test
    void survey() throws Exception {
        String packPath = System.getenv("AFTERGLOW_SURVEY_PACK");
        Assumptions.assumeTrue(packPath != null && !packPath.isBlank(), "set AFTERGLOW_SURVEY_PACK to run the survey");
        String dimension = env("AFTERGLOW_SURVEY_DIMENSION", "minecraft:overworld");
        Map<String, String> overrides = new LinkedHashMap<>();
        for (String pair : env("AFTERGLOW_SURVEY_OPTIONS", "").split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                overrides.put(pair.substring(0, eq).strip(), pair.substring(eq + 1).strip());
            }
        }
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", "260300");
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_RENDER_QUALITY", "1.0");
        macros.put("MC_SHADOW_QUALITY", "1.0");
        macros.put("MC_OS_WINDOWS", "");
        macros.put("MC_GL_VENDOR_NVIDIA", "");
        macros.putAll(RenderStage.macros());
        String defines = PackCompiler.macroDefines(macros);

        StringBuilder report = new StringBuilder();
        List<String> warnings = new ArrayList<>();
        Path pack = Path.of(packPath);
        if (!pack.isAbsolute()) {
            // Gradle runs tests in core/; a relative path is meant from the repository root.
            pack = Path.of("..").resolve(pack);
        }
        try (PackFiles files = PackFiles.open(pack); ShadercValidator validator = new ShadercValidator()) {
            long start = System.nanoTime();
            Map<String, String> sources = new LinkedHashMap<>();
            for (String path : files.listFiles()) {
                if (path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh")) {
                    sources.put(path, files.read(path).orElse(""));
                }
            }
            PackOptions options = PackOptions.discover(sources, files.read("shaders/shaders.properties").orElse(null));
            PackOptions.Checked checked = options.check(overrides);
            files.setTransform((path, text) ->
                path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh")
                    ? options.apply(text, checked.accepted()) : text);
            String folder = DimensionFolders.parse(files.read("shaders/dimension.properties").orElse(null))
                .folderFor(dimension).orElse("");
            long optionNanos = System.nanoTime() - start;

            TreeSet<String> names = new TreeSet<>();
            String inFolder = "shaders/" + folder + "/";
            for (String path : files.listFiles()) {
                if (!path.endsWith(".fsh")) {
                    continue;
                }
                String parent = path.substring(0, path.lastIndexOf('/') + 1);
                if (parent.equals("shaders/") || (!folder.isEmpty() && parent.equals(inFolder))) {
                    names.add(path.substring(parent.length(), path.length() - 4));
                }
            }

            for (String name : names) {
                boolean post = POST.matcher(name).matches();
                boolean gbuffer = ProgramSelector.GBUFFER_NAMES.contains(name) || name.equals("shadow");
                if (!post && !gbuffer) {
                    notLoaded.add(name);
                    continue;
                }
                int before = totalFailures();
                ResolvedSource fragment = read(files, locate(files, folder, name + ".fsh"), macros, name, warnings);
                ResolvedSource vertex = read(files, locate(files, folder, name + ".vsh"), macros, name, warnings);
                if (fragment != null && post) {
                    post(name, vertex, fragment, defines, validator);
                } else if (fragment != null && vertex != null) {
                    gbuffer(name, vertex, fragment, options, checked, macros, validator);
                } else if (fragment != null) {
                    fail(name, "gbuffer program has no vertex stage", "");
                }
                if (totalFailures() == before) {
                    clean.add(name);
                }
            }

            report.append("Pack survey: ").append(pack.getFileName()).append(" for ").append(dimension)
                .append(" (folder '").append(folder).append("')\n");
            report.append("Options: ").append(options.options().size()).append(" discovered; overrides accepted ")
                .append(checked.accepted()).append("; rejected ").append(checked.rejected()).append("\n");
            report.append(String.format("Time: options %d ms, reading+includes+conditionals %d ms, rewriting %d ms, "
                    + "validating %d ms (validation is outside the load budget)%n", optionNanos / 1_000_000,
                readNanos / 1_000_000, rewriteNanos / 1_000_000, validateNanos / 1_000_000));
            report.append("\nPrograms with nothing stopping them (").append(clean.size()).append("): ").append(clean).append("\n");
            report.append("Programs Afterglow does not load at all (").append(notLoaded.size()).append("): ")
                .append(notLoaded).append("\n");
            report.append("\nCauses, by how many programs each stops:\n");
            causes.entrySet().stream()
                .sorted((a, b) -> b.getValue().programs.size() - a.getValue().programs.size())
                .forEach(e -> report.append(String.format("  [%2d] %s%n        first at %s%n        in %s%n",
                    e.getValue().programs.size(), e.getKey(), e.getValue().where, e.getValue().programs)));
            report.append("\nUniforms read by rewritten programs that Afterglow does not provide (")
                .append(unknownUniforms.size()).append("): ").append(unknownUniforms).append("\n");
            report.append("Samplers used by rewritten programs (").append(samplers.size()).append("): ").append(samplers).append("\n");
            report.append("\nPreprocessor warnings (").append(warnings.size()).append(")");
            warnings.stream().limit(40).forEach(w -> report.append("\n  ").append(w));
            report.append("\n");
        }
        Path out = Path.of(env("AFTERGLOW_SURVEY_OUT", "build/pack-survey.txt"));
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        Files.writeString(out, report.toString(), StandardCharsets.UTF_8);
        System.out.println(report);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    private int totalFailures() {
        return causes.values().stream().mapToInt(c -> c.programs.size()).sum();
    }

    private void fail(String program, String cause, String where) {
        Cause c = causes.computeIfAbsent(cause, k -> new Cause());
        if (c.programs.isEmpty()) {
            c.where = where;
        }
        c.programs.add(program);
    }

    private static String locate(PackFiles files, String folder, String file) throws Exception {
        if (!folder.isEmpty() && files.read("shaders/" + folder + "/" + file).isPresent()) {
            return "shaders/" + folder + "/" + file;
        }
        return files.read("shaders/" + file).isPresent() ? "shaders/" + file : null;
    }

    private ResolvedSource read(PackFiles files, String path, Map<String, String> macros, String program,
                                List<String> warnings) throws Exception {
        if (path == null) {
            return null;
        }
        long start = System.nanoTime();
        try {
            ResolvedSource resolved = IncludeResolver.resolve(files, path);
            Preprocessor.Result result = Preprocessor.process(resolved.text(), new MacroTable(macros), path);
            warnings.addAll(result.warnings());
            return new ResolvedSource(result.text(), resolved.origins());
        } catch (PackException e) {
            fail(program, "reading: " + e.getMessage(), path);
            return null;
        } finally {
            readNanos += System.nanoTime() - start;
        }
    }

    /** composite, deferred and final programs: rewritten stage by stage, every compiler error collected. */
    private void post(String name, ResolvedSource vertex, ResolvedSource fragment, String defines,
                      ShadercValidator validator) {
        int drawBuffers = 1;
        try {
            drawBuffers = name.equals("final") ? 1 : PassDirectives.parse(fragment.text()).drawBuffers().length;
        } catch (PackException e) {
            fail(name, "directives: " + e.getMessage(), name + ".fsh");
        }
        GlslRewriter.Result v = vertex == null ? null : rewrite(name, vertex, Stage.VERTEX, 0, GlslRewriter.Varyings.NONE);
        GlslRewriter.Result f = rewrite(name, fragment, Stage.FRAGMENT, drawBuffers,
            v == null ? GlslRewriter.DEFAULT_VARYINGS : v.varyings());
        if (v != null) {
            validate(name, v, vertex, Stage.VERTEX, defines, validator);
        }
        if (f != null) {
            validate(name, f, fragment, Stage.FRAGMENT, defines, validator);
        }
    }

    private GlslRewriter.Result rewrite(String name, ResolvedSource source, Stage stage, int drawBuffers,
                                        GlslRewriter.Varyings upstream) {
        long start = System.nanoTime();
        try {
            GlslRewriter.Result result = GlslRewriter.rewrite(source.text(), stage, drawBuffers, upstream);
            unknownUniforms.addAll(result.unknownUniforms());
            samplers.addAll(result.samplers());
            return result;
        } catch (PackException e) {
            fail(name, "rewriter (" + stage.name().toLowerCase() + "): " + e.getMessage(), name);
            return null;
        } catch (RuntimeException e) {
            fail(name, "rewriter crashed (" + stage.name().toLowerCase() + "): " + e, name);
            return null;
        } finally {
            rewriteNanos += System.nanoTime() - start;
        }
    }

    private void validate(String name, GlslRewriter.Result result, ResolvedSource original, Stage stage, String defines,
                          ShadercValidator validator) {
        long start = System.nanoTime();
        Optional<String> error = validator.validate(PackCompiler.withDefines(result.source(), defines), stage, name);
        validateNanos += System.nanoTime() - start;
        if (error.isEmpty()) {
            return;
        }
        Matcher m = ERROR_LINE.matcher(error.get());
        boolean any = false;
        while (m.find()) {
            any = true;
            ResolvedSource.LineOrigin origin = original.originOf(Integer.parseInt(m.group(1)));
            fail(name, "compiler: " + m.group(2).strip(), origin.file() + ":" + origin.line());
        }
        if (!any) {
            fail(name, "compiler: " + error.get().strip(), name);
        }
    }

    /** Gbuffer programs go through the real compiler one at a time, so each reports its first blocker. */
    private void gbuffer(String name, ResolvedSource vertex, ResolvedSource fragment, PackOptions options,
                         PackOptions.Checked checked, Map<String, String> macros, ShadercValidator validator) {
        ShaderPack.ProgramSource source = new ShaderPack.ProgramSource(name, vertex, fragment);
        boolean shadow = name.equals("shadow");
        // The shadow program is compiled beside a do-nothing final, so that only its own blockers are reported.
        ResolvedSource nothing = new ResolvedSource("void main() { gl_FragColor = vec4(0.0); }", List.of());
        ShaderPack single = new ShaderPack("survey", List.of(),
            shadow ? List.of(new ShaderPack.ProgramSource("final", null, nothing)) : List.of(),
            shadow ? List.of() : List.of(source), "", options, checked.accepted(), macros,
            List.of(), "", PackTextures.NONE, shadow ? source : null, GeometryStates.NONE, PackSettings.NONE, CustomUniforms.none(), EntityIds.NONE, List.of(), ImageDirectives.NONE, NativePasses.NONE, List.of(), Map.of(), List.of(), List.of(), List.of(), List.of());
        try {
            PackCompiler.CompiledPack compiled = PackCompiler.compile(single, validator, VanillaStandIns.INCLUDES);
            unknownUniforms.addAll(compiled.unknownUniforms());
            if (shadow) {
                if (compiled.shadowError() != null) {
                    fail(name, "shadow (first blocker only): " + compiled.shadowError().replaceFirst("^\\S+:\\d+: ", ""),
                        compiled.shadowError().split(" ")[0]);
                }
            } else if (compiled.gbufferPrograms().isEmpty()) {
                fail(name, "gbuffer: no draw kind selects this program", name);
            }
        } catch (PackException e) {
            fail(name, "gbuffer (first blocker only): " + e.getMessage().replaceFirst("^\\S+:\\d+: ", ""), e.getMessage().split(" ")[0]);
        } catch (RuntimeException e) {
            fail(name, "gbuffer crashed: " + e, name);
        }
    }
}
