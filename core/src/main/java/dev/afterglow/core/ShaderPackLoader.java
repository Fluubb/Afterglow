package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class ShaderPackLoader {
    private ShaderPackLoader() {}

    public static ShaderPack load(String name, PackFiles files) throws PackException, IOException {
        List<String> names = new ArrayList<>();
        names.add("composite");
        for (int i = 1; i <= 99; i++) {
            names.add("composite" + i);
        }
        names.add("final");

        List<ShaderPack.ProgramSource> programs = new ArrayList<>();
        for (String program : names) {
            String fragmentPath = "shaders/" + program + ".fsh";
            if (files.read(fragmentPath).isEmpty()) {
                continue;
            }
            ResolvedSource fragment = IncludeResolver.resolve(files, fragmentPath);
            String vertexPath = "shaders/" + program + ".vsh";
            ResolvedSource vertex = files.read(vertexPath).isPresent() ? IncludeResolver.resolve(files, vertexPath) : null;
            programs.add(new ShaderPack.ProgramSource(program, vertex, fragment));
        }
        List<ShaderPack.ProgramSource> gbuffers = new ArrayList<>();
        for (String program : ProgramSelector.GBUFFER_NAMES) {
            String vertexPath = "shaders/" + program + ".vsh";
            String fragmentPath = "shaders/" + program + ".fsh";
            boolean hasVertex = files.read(vertexPath).isPresent();
            boolean hasFragment = files.read(fragmentPath).isPresent();
            if (!hasVertex && !hasFragment) {
                continue;
            }
            if (!hasVertex || !hasFragment) {
                throw new PackException("gbuffer programs need both stages; missing "
                    + (hasVertex ? fragmentPath : vertexPath), null, 0);
            }
            gbuffers.add(new ShaderPack.ProgramSource(program, IncludeResolver.resolve(files, vertexPath),
                IncludeResolver.resolve(files, fragmentPath)));
        }
        if (programs.isEmpty() && gbuffers.isEmpty()) {
            throw new PackException("pack has no composite, final or gbuffers programs Afterglow can run", null, 0);
        }
        return new ShaderPack(name, List.copyOf(programs), List.copyOf(gbuffers),
            files.read("shaders/block.properties").orElse(""));
    }
}
