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
        if (programs.isEmpty()) {
            throw new PackException("pack has no composite or final programs", null, 0);
        }
        return new ShaderPack(name, List.copyOf(programs));
    }
}
