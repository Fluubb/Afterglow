package dev.afterglow.core;

import dev.afterglow.core.GlslLexer.Kind;
import dev.afterglow.core.GlslLexer.Token;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GlslRewriter {
    public enum Stage { VERTEX, FRAGMENT }

    public record Result(String source, List<String> samplers, List<String> unknownUniforms, boolean usesUniformBlock) {}

    private static final Pattern VERSION = Pattern.compile("^#\\s*version\\s+(\\d+)");
    private static final Pattern EXTENSION = Pattern.compile("^#\\s*extension\\b");
    private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");
    private static final Pattern FRAG_DATA = Pattern.compile("\\bgl_FragData\\s*\\[\\s*(\\d+)\\s*\\]");
    private static final Pattern OPAQUE_TYPE = Pattern.compile("^[iu]?(sampler|image)\\w*$");
    private static final Pattern VALUE_TYPE = Pattern.compile("^(float|int|uint|bool|[biu]?vec[234]|mat[234](x[234])?)$");
    private static final Set<String> PRECISION = Set.of("lowp", "mediump", "highp");

    private static final Map<String, String> COMMON = Map.ofEntries(
        Map.entry("texture2D", "texture"), Map.entry("texture3D", "texture"), Map.entry("textureCube", "texture"),
        Map.entry("texture2DLod", "textureLod"), Map.entry("texture2DProj", "textureProj"),
        Map.entry("texture2DGrad", "textureGrad"), Map.entry("texture2DGradARB", "textureGrad"),
        Map.entry("shadow2D", "afterglow_shadow2D"), Map.entry("gl_FragColor", "afterglow_out0"));
    private static final Map<String, String> FRAGMENT_ONLY = Map.of("varying", "in");
    private static final Map<String, String> VERTEX_ONLY = Map.ofEntries(
        Map.entry("varying", "out"), Map.entry("attribute", "in"),
        Map.entry("gl_Vertex", "afterglow_Vertex"), Map.entry("gl_MultiTexCoord0", "afterglow_MultiTexCoord0"),
        Map.entry("gl_Color", "afterglow_Color"), Map.entry("ftransform", "afterglow_ftransform"),
        Map.entry("gl_ModelViewProjectionMatrix", "afterglow_MVP"), Map.entry("gl_ProjectionMatrix", "afterglow_MVP"),
        Map.entry("gl_ModelViewMatrix", "afterglow_Identity"), Map.entry("gl_TextureMatrix", "afterglow_TextureMatrix"));

    private static final String VERTEX_PRELUDE = """
        #define afterglow_UV vec2((gl_VertexID << 1) & 2, gl_VertexID & 2)
        #define afterglow_Vertex vec4(afterglow_UV, 0.0, 1.0)
        #define afterglow_MultiTexCoord0 vec4(afterglow_UV, 0.0, 1.0)
        #define afterglow_Color vec4(1.0)
        #define afterglow_Identity mat4(1.0)
        #define afterglow_MVP mat4(2.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0)
        #define afterglow_ftransform() (afterglow_MVP * afterglow_Vertex)
        const mat4 afterglow_TextureMatrix[2] = mat4[2](mat4(1.0), mat4(1.0));
        """;
    private static final String SHADOW_HELPER =
        "vec4 afterglow_shadow2D(sampler2DShadow s, vec3 c) { return vec4(texture(s, c)); }\n";

    public static final String DEFAULT_VERTEX = "#version 330\n" + VERTEX_PRELUDE + """
        out vec2 texcoord;
        void main() {
            gl_Position = afterglow_ftransform();
            texcoord = afterglow_UV;
        }
        """;

    private GlslRewriter() {}

    public static Result rewrite(String source, Stage stage, int drawBufferCount) throws PackException {
        List<Token> tokens = new ArrayList<>(GlslLexer.lex(source));
        Map<String, String> renames = new HashMap<>(COMMON);
        renames.putAll(stage == Stage.VERTEX ? VERTEX_ONLY : FRAGMENT_ONLY);
        Set<Integer> outputs = new TreeSet<>();

        // 1. #version and #extension leave the body; everything else is renamed in place.
        int version = 330;
        List<String> extensions = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.DIRECTIVE) {
                Matcher v = VERSION.matcher(t.text());
                if (v.find()) {
                    version = Math.max(version, Integer.parseInt(v.group(1)));
                    tokens.set(i, blank(t.text()));
                } else if (EXTENSION.matcher(t.text()).find()) {
                    extensions.add(t.text().replace("\\\n", " "));
                    tokens.set(i, blank(t.text()));
                } else {
                    tokens.set(i, new Token(Kind.DIRECTIVE, renameDirective(t.text(), renames, stage, outputs)));
                }
            } else if (t.kind() == Kind.IDENT) {
                if (stage == Stage.FRAGMENT && t.text().equals("gl_FragData")) {
                    i = replaceFragData(tokens, i, outputs);
                } else if (renames.containsKey(t.text())) {
                    if (t.text().equals("gl_FragColor")) {
                        outputs.add(0);
                    }
                    tokens.set(i, new Token(Kind.IDENT, renames.get(t.text())));
                }
            }
        }

        // 2. Count identifier uses, including inside directives.
        Map<String, Integer> uses = new HashMap<>();
        for (Token t : tokens) {
            if (t.kind() == Kind.IDENT) {
                uses.merge(t.text(), 1, Integer::sum);
            } else if (t.kind() == Kind.DIRECTIVE) {
                Matcher w = WORD.matcher(t.text());
                while (w.find()) {
                    uses.merge(w.group(), 1, Integer::sum);
                }
            }
        }

        // 3. Loose uniforms at global scope.
        Set<String> samplers = new LinkedHashSet<>();
        Set<String> blockMembers = new LinkedHashSet<>();
        List<String> unknown = new ArrayList<>();
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.PUNCT && t.text().equals("{")) {
                depth++;
            } else if (t.kind() == Kind.PUNCT && t.text().equals("}")) {
                depth--;
            } else if (depth == 0 && t.kind() == Kind.IDENT && t.text().equals("uniform")) {
                int end = i + 1;
                while (end < tokens.size() && !isPunct(tokens.get(end), ";") && !isPunct(tokens.get(end), "{")) {
                    end++;
                }
                if (end < tokens.size() && isPunct(tokens.get(end), ";")) {
                    rewriteUniform(tokens, i, end, uses, samplers, blockMembers, unknown);
                }
            }
        }
        boolean usesBlock = false;
        for (String member : blockMembers) {
            usesBlock |= uses.getOrDefault(member, 0) >= 2;
        }

        // 4. Header.
        StringBuilder header = new StringBuilder("#version ").append(version).append('\n');
        for (String extension : extensions) {
            header.append(extension).append('\n');
        }
        if (usesBlock) {
            header.append(UniformLayout.STANDARD.glslBlock());
            for (String member : blockMembers) {
                header.append("#define ").append(member).append(' ')
                    .append(UniformLayout.MEMBER_PREFIX).append(member).append('\n');
            }
        }
        if (stage == Stage.VERTEX) {
            header.append(VERTEX_PRELUDE);
        } else {
            for (int output : outputs) {
                if (output < drawBufferCount) {
                    header.append("layout(location = ").append(output).append(") out vec4 afterglow_out")
                        .append(output).append(";\n");
                } else {
                    header.append("vec4 afterglow_out").append(output).append(";\n");
                }
            }
        }
        if (uses.containsKey("afterglow_shadow2D")) {
            header.append(SHADOW_HELPER);
        }
        header.append("#line 1\n");
        return new Result(header + GlslLexer.join(tokens), List.copyOf(samplers), List.copyOf(unknown), usesBlock);
    }

    private static boolean isPunct(Token t, String text) {
        return t.kind() == Kind.PUNCT && t.text().equals(text);
    }

    /** Keeps the line count of removed text. */
    private static Token blank(String removed) {
        return new Token(Kind.SPACE, "\n".repeat((int) removed.chars().filter(c -> c == '\n').count()));
    }

    private static String renameDirective(String text, Map<String, String> renames, Stage stage, Set<Integer> outputs) {
        if (stage == Stage.FRAGMENT) {
            Matcher m = FRAG_DATA.matcher(text);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                outputs.add(Integer.parseInt(m.group(1)));
                m.appendReplacement(sb, "afterglow_out" + m.group(1));
            }
            text = m.appendTail(sb).toString();
        }
        Matcher w = WORD.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (w.find()) {
            String replacement = renames.get(w.group());
            if (replacement != null && w.group().equals("gl_FragColor")) {
                outputs.add(0);
            }
            w.appendReplacement(sb, replacement == null ? w.group() : replacement);
        }
        return w.appendTail(sb).toString();
    }

    /** Replaces gl_FragData [ N ] starting at index i; returns the index of the replacement token. */
    private static int replaceFragData(List<Token> tokens, int i, Set<Integer> outputs) throws PackException {
        List<Integer> significant = new ArrayList<>();
        for (int j = i + 1; j < tokens.size() && significant.size() < 3; j++) {
            Kind k = tokens.get(j).kind();
            if (k != Kind.SPACE && k != Kind.COMMENT) {
                significant.add(j);
            }
        }
        boolean constantIndex = significant.size() == 3
            && isPunct(tokens.get(significant.get(0)), "[")
            && tokens.get(significant.get(1)).kind() == Kind.NUMBER
            && tokens.get(significant.get(1)).text().chars().allMatch(Character::isDigit)
            && isPunct(tokens.get(significant.get(2)), "]");
        if (!constantIndex) {
            throw new PackException("gl_FragData must be indexed with a number literal", null, 0);
        }
        int index = Integer.parseInt(tokens.get(significant.get(1)).text());
        outputs.add(index);
        int last = significant.get(2);
        StringBuilder removed = new StringBuilder();
        for (int j = i; j <= last; j++) {
            removed.append(tokens.get(j).text());
        }
        tokens.subList(i, last + 1).clear();
        tokens.add(i, new Token(Kind.IDENT, "afterglow_out" + index));
        Token padding = blank(removed.toString());
        if (!padding.text().isEmpty()) {
            tokens.add(i + 1, padding);
        }
        return i;
    }

    /** Rewrites the declaration tokens[start..end], where start is `uniform` and end is `;`. */
    private static void rewriteUniform(List<Token> tokens, int start, int end, Map<String, Integer> uses,
                                       Set<String> samplers, Set<String> blockMembers, List<String> unknown) {
        // Split the declaration into type and declarators, ignoring space and comments.
        String type = null;
        List<String> names = new ArrayList<>();
        List<String> suffixes = new ArrayList<>();
        int brackets = 0;
        boolean inInitialiser = false;
        boolean expectName = false;
        for (int j = start + 1; j < end; j++) {
            Token t = tokens.get(j);
            if (t.kind() == Kind.SPACE || t.kind() == Kind.COMMENT) {
                continue;
            }
            if (isPunct(t, "(") || isPunct(t, "[")) {
                brackets++;
            } else if (isPunct(t, ")") || isPunct(t, "]")) {
                brackets--;
            }
            if (type == null) {
                if (t.kind() == Kind.IDENT && !PRECISION.contains(t.text())) {
                    type = t.text();
                    expectName = true;
                }
            } else if (isPunct(t, ",") && brackets == 0) {
                inInitialiser = false;
                expectName = true;
                continue;
            } else if (isPunct(t, "=") && brackets == 0) {
                inInitialiser = true;
            } else if (expectName && t.kind() == Kind.IDENT) {
                names.add(t.text());
                suffixes.add("");
                expectName = false;
                continue;
            }
            if (type != null && !expectName && !inInitialiser && !names.isEmpty() && !isPunct(t, "=")
                && (brackets > 0 || isPunct(t, "]"))) {
                int lastIndex = suffixes.size() - 1;
                suffixes.set(lastIndex, suffixes.get(lastIndex) + t.text());
            }
        }
        if (type == null || names.isEmpty()) {
            return;
        }

        StringBuilder original = new StringBuilder();
        for (int j = start; j <= end; j++) {
            original.append(tokens.get(j).text());
        }
        String replacement;
        if (OPAQUE_TYPE.matcher(type).matches()) {
            boolean anyUsed = names.stream().anyMatch(name -> uses.getOrDefault(name, 0) >= 2);
            if (anyUsed) {
                samplers.addAll(names);
                return;
            }
            replacement = "";
        } else {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < names.size(); k++) {
                String name = names.get(k);
                String suffix = suffixes.get(k);
                if (suffix.isEmpty() && UniformLayout.STANDARD.has(name)) {
                    blockMembers.add(name);
                    continue;
                }
                unknown.add(name);
                sb.append(type).append(' ').append(name).append(suffix);
                if (suffix.isEmpty() && VALUE_TYPE.matcher(type).matches()) {
                    sb.append(" = ").append(type).append("(0)");
                }
                sb.append("; ");
            }
            replacement = sb.toString().stripTrailing();
        }
        tokens.subList(start, end + 1).clear();
        tokens.add(start, new Token(Kind.SPACE, replacement + blank(original.toString()).text()));
    }
}
