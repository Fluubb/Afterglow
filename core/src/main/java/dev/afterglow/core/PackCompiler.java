package dev.afterglow.core;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PackCompiler {
    public interface Validator {
        /** Returns the compiler's error text, or empty when the source compiles. */
        Optional<String> validate(String source, Stage stage, String name);
    }

    public record CompiledProgram(String name, String vertexSource, String fragmentSource, int[] drawBuffers,
                                  List<String> samplers, boolean usesUniformBlock) {
        public boolean isFinal() {
            return name.equals("final");
        }
    }

    public record CompiledPack(String name, List<CompiledProgram> programs, Map<Integer, BufferFormat> formats,
                               List<String> unknownUniforms) {}

    private static final Pattern ERROR_LINE = Pattern.compile(":(\\d+): error: (.*)");

    private PackCompiler() {}

    public static CompiledPack compile(ShaderPack pack, Validator validator) throws PackException {
        List<CompiledProgram> programs = new ArrayList<>();
        Map<Integer, BufferFormat> formats = new HashMap<>();
        Set<String> unknown = new LinkedHashSet<>();

        for (ShaderPack.ProgramSource program : pack.programs()) {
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
                : rewrite(program.vertex(), Stage.VERTEX, 0, vertexFile, GlslRewriter.Varyings.NONE);
            GlslRewriter.Result fragment = rewrite(program.fragment(), Stage.FRAGMENT, drawBuffers.length, fragmentFile,
                vertex == null ? GlslRewriter.DEFAULT_VARYINGS : vertex.varyings());
            check(validator, fragment.source(), Stage.FRAGMENT, program.name(), program.fragment(), fragmentFile);

            String vertexSource = GlslRewriter.DEFAULT_VERTEX;
            Set<String> samplers = new LinkedHashSet<>(fragment.samplers());
            boolean usesBlock = fragment.usesUniformBlock();
            unknown.addAll(fragment.unknownUniforms());
            if (vertex != null) {
                check(validator, vertex.source(), Stage.VERTEX, program.name(), program.vertex(), vertexFile);
                vertexSource = vertex.source();
                samplers.addAll(vertex.samplers());
                usesBlock |= vertex.usesUniformBlock();
                unknown.addAll(vertex.unknownUniforms());
            }
            programs.add(new CompiledProgram(program.name(), vertexSource, fragment.source(), drawBuffers,
                List.copyOf(samplers), usesBlock));
        }
        return new CompiledPack(pack.name(), List.copyOf(programs), Map.copyOf(formats), List.copyOf(unknown));
    }

    private static GlslRewriter.Result rewrite(ResolvedSource source, Stage stage, int drawBufferCount, String file,
                                               GlslRewriter.Varyings upstream) throws PackException {
        try {
            return GlslRewriter.rewrite(source.text(), stage, drawBufferCount, upstream);
        } catch (PackException e) {
            throw new PackException(e.getMessage(), file, 0);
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
