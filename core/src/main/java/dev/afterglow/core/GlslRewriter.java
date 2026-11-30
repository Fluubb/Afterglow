package dev.afterglow.core;

import dev.afterglow.core.GlslLexer.Kind;
import dev.afterglow.core.GlslLexer.Token;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GlslRewriter {
    public enum Stage { VERTEX, FRAGMENT, COMPUTE }

    /** Locations of the values passed from the vertex stage to the fragment stage; next is the first free slot. */
    public record Varyings(Map<String, Integer> locations, int next) {
        public static final Varyings NONE = new Varyings(Map.of(), 0);
    }

    /** usesQuadFetch: the vertex stage reads its quad's corners from the terrain vertex buffer. */
    public record Result(String source, List<String> samplers, List<String> unknownUniforms, boolean usesUniformBlock,
                         Varyings varyings, boolean usesQuadFetch) {}

    private static final Pattern VERSION = Pattern.compile("^#\\s*version\\s+(\\d+)");
    private static final Pattern EXTENSION = Pattern.compile("^#\\s*extension\\b");
    private static final Pattern DIRECTIVE_COMMENT = Pattern.compile("//[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern PACK_DEFINE = Pattern.compile("^#\\s*define\\s+(\\w+)");
    private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");
    private static final Pattern FRAG_DATA = Pattern.compile("\\bgl_FragData\\s*\\[\\s*(\\d+)\\s*\\]");
    private static final Pattern OPAQUE_TYPE = Pattern.compile("^[iu]?(sampler|image)\\w*$");
    private static final Pattern VALUE_TYPE = Pattern.compile("^(float|int|uint|bool|[biu]?vec[234]|mat[234](x[234])?)$");
    private static final Set<String> PRECISION = Set.of("lowp", "mediump", "highp");
    private static final Set<String> MEMORY_QUALIFIERS = Set.of("readonly", "writeonly", "restrict", "coherent", "volatile");
    private static final Set<String> SCALAR = Set.of("float", "int", "uint", "bool");
    private static final Set<String> INTERPOLATION = Set.of("flat", "smooth", "noperspective", "centroid", "invariant");
    private static final Pattern ARRAY_SIZE = Pattern.compile("^\\[(\\d+)\\]$");
    /** The game compiles every shader as Vulkan GLSL, where stage inputs and outputs need explicit locations. */
    private static final String SEPARATE_OBJECTS = "#extension GL_ARB_separate_shader_objects : require";

    /** gl_FogFragCoord: a value the vertex stage hands to the fragment stage, which Vulkan GLSL has no built-in for. */
    private static final String FOG_COORD = "afterglow_FogFragCoord";
    /** gl_FrontColor written by the vertex stage, read as gl_Color by the fragment stage (RedHat's shadow program). */
    private static final String FRONT_COLOR = "afterglow_FrontColor";

    /**
     * Built-in functions newer than the GLSL many packs are written in. A pack that defines one of these itself
     * means its own wherever it calls the name; compiled as the newer GLSL the game needs, its definition would
     * collide with the built-in, so the pack's is given a name of its own.
     */
    private static final Set<String> NEWER_BUILTINS = Set.of(
        "round", "roundEven", "trunc", "modf", "isnan", "isinf", "sinh", "cosh", "tanh", "asinh", "acosh", "atanh",
        "inverse", "transpose", "determinant", "outerProduct", "fma", "frexp", "ldexp", "bitCount", "findLSB",
        "findMSB", "bitfieldExtract", "bitfieldInsert", "bitfieldReverse", "floatBitsToInt", "floatBitsToUint",
        "intBitsToFloat", "uintBitsToFloat", "packUnorm2x16", "unpackUnorm2x16", "packSnorm2x16", "unpackSnorm2x16",
        "packUnorm4x8", "unpackUnorm4x8", "packSnorm4x8", "unpackSnorm4x8", "packHalf2x16", "unpackHalf2x16");
    private static final String PACK_FUNCTION = "afterglow_pack_";
    private static final Set<String> VANILLA_INPUTS = Set.of("Position", "Color", "UV0", "UV1", "UV2", "Normal");

    private static final Map<String, String> COMMON = Map.ofEntries(
        Map.entry("texture2D", "texture"), Map.entry("texture3D", "texture"), Map.entry("textureCube", "texture"),
        Map.entry("texture2DLod", "textureLod"), Map.entry("texture2DProj", "textureProj"),
        Map.entry("texture2DGrad", "textureGrad"), Map.entry("texture2DGradARB", "textureGrad"),
        Map.entry("shadow2D", "afterglow_shadow2D"), Map.entry("shadow2DLod", "afterglow_shadow2D"),
        Map.entry("texelFetch2D", "texelFetch"), Map.entry("texelFetch3D", "texelFetch"),
        Map.entry("texture3DLod", "textureLod"), Map.entry("textureCubeLod", "textureLod"),
        Map.entry("texture2DProjLod", "textureProjLod"), Map.entry("texture2DLodOffset", "textureLodOffset"),
        Map.entry("texture2DOffset", "textureOffset"),
        // A keyword of Vulkan GLSL, and a name packs give a sampler parameter.
        Map.entry("sampler", "afterglow_sampler"),
        Map.entry("gl_FogFragCoord", FOG_COORD),
        Map.entry("gl_FragColor", "afterglow_out0"),
        Map.entry("gl_Fog", "afterglow_Fog"));
    /** Legacy names for vanilla's block atlas and lightmap samplers, used by gbuffer programs. */
    private static final Map<String, String> GBUFFER_SAMPLERS = Map.of(
        "texture", "Sampler0", "gtexture", "Sampler0", "tex", "Sampler0", "lightmap", "Sampler2",
        // Colour buffer 0 cannot be read while geometry is drawn into it: under these names a geometry program
        // gets texture unit 0, the texture being drawn, from OptiFine and from Iris.
        "gcolor", "Sampler0", "colortex0", "Sampler0");
    private static final Map<String, String> FRAGMENT_ONLY = Map.of("varying", "in", "gl_Color", FRONT_COLOR,
        // Packs keep functions that use the fixed-function matrices in libraries every stage includes (Bloop).
        "gl_ModelViewProjectionMatrix", "afterglow_MVP", "gl_ProjectionMatrix", "afterglow_Projection",
        "gl_ModelViewMatrix", "afterglow_ModelView", "gl_NormalMatrix", "afterglow_NormalMatrix");
    /**
     * The fixed-function matrices in a fragment stage: those of the full-screen quad in a full-screen program (as its
     * vertex stage has them), the level's or the shadow pass's in a geometry program, from the uniform block.
     */
    private static final String FULLSCREEN_FRAGMENT_MATRICES = """
        #define afterglow_ModelView mat4(1.0)
        #define afterglow_MVP mat4(2.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0)
        #define afterglow_Projection afterglow_MVP
        #define afterglow_NormalMatrix mat3(1.0)
        """;

    private static String geometryFragmentMatrices(boolean shadow) {
        String view = UniformLayout.MEMBER_PREFIX + (shadow ? "shadowModelView" : "gbufferModelView");
        String projection = UniformLayout.MEMBER_PREFIX + (shadow ? "shadowProjection" : "gbufferProjection");
        return "#define afterglow_ModelView " + view + "\n#define afterglow_Projection " + projection
            + "\n#define afterglow_MVP (" + projection + " * " + view + ")\n#define afterglow_NormalMatrix mat3("
            + view + ")\n";
    }
    private static final Map<String, String> VERTEX_ONLY = Map.ofEntries(
        Map.entry("varying", "out"), Map.entry("attribute", "in"), Map.entry("gl_FrontColor", FRONT_COLOR),
        Map.entry("gl_VertexID", "gl_VertexIndex"), Map.entry("gl_InstanceID", "gl_InstanceIndex"),
        Map.entry("gl_Vertex", "afterglow_Vertex"), Map.entry("gl_MultiTexCoord0", "afterglow_MultiTexCoord0"),
        Map.entry("gl_Color", "afterglow_Color"), Map.entry("ftransform", "afterglow_ftransform"),
        Map.entry("gl_ModelViewProjectionMatrix", "afterglow_MVP"), Map.entry("gl_ProjectionMatrix", "afterglow_Projection"),
        Map.entry("gl_ModelViewMatrix", "afterglow_ModelView"), Map.entry("gl_NormalMatrix", "afterglow_NormalMatrix"),
        Map.entry("gl_Normal", "afterglow_Normal"), Map.entry("gl_MultiTexCoord1", "afterglow_MultiTexCoord1"),
        Map.entry("gl_MultiTexCoord2", "afterglow_MultiTexCoord2"),
        Map.entry("gl_TextureMatrix", "afterglow_TextureMatrix"));

    /**
     * gl_MultiTexCoord2 is the overlay coordinate of entity vertices (u: how white the entity flashes, 0 to 15; v: 3
     * while it is hurt, 10 otherwise), as the game's entity shaders read it from UV1. Anything else has no overlay.
     */
    private static final String NO_OVERLAY = """
        #ifndef afterglow_MultiTexCoord2
        #define afterglow_MultiTexCoord2 vec4(0.0, 10.0, 0.0, 1.0)
        #endif
        """;

    /** gl_Fog as packs use it, rebuilt from the uniform block wherever it is named. */
    private static final String FOG_PRELUDE =
        "struct afterglow_FogParameters { vec4 color; float density; float start; float end; float scale; };\n"
        + "#define afterglow_Fog afterglow_FogParameters(vec4(" + UniformLayout.MEMBER_PREFIX + "fogColor, 1.0), "
        + UniformLayout.MEMBER_PREFIX + "fogDensity, " + UniformLayout.MEMBER_PREFIX + "fogStart, "
        + UniformLayout.MEMBER_PREFIX + "fogEnd, " + UniformLayout.MEMBER_PREFIX + "fogScale)\n";

    private static final String VERTEX_PRELUDE = """
        #define afterglow_UV vec2((gl_VertexIndex << 1) & 2, gl_VertexIndex & 2)
        #define afterglow_Vertex vec4(afterglow_UV, 0.0, 1.0)
        #define afterglow_MultiTexCoord0 vec4(afterglow_UV, 0.0, 1.0)
        #define afterglow_Color vec4(1.0)
        #define afterglow_ModelView mat4(1.0)
        #define afterglow_Projection afterglow_MVP
        #define afterglow_NormalMatrix mat3(1.0)
        #define afterglow_Normal vec3(0.0, 0.0, 1.0)
        #define afterglow_MultiTexCoord1 vec4(1.0)
        #define afterglow_MVP mat4(2.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0)
        #define afterglow_ftransform() (afterglow_MVP * afterglow_Vertex)
        const mat4 afterglow_TextureMatrix[2] = mat4[2](mat4(1.0), mat4(1.0));
        """;
    /**
     * The game's samplers cannot compare depths, so a comparison sampler is an ordinary one and the comparison
     * is done here: 1 where the reference is not behind the stored depth. With AFTERGLOW_SHADOW_LINEAR the four
     * nearest results are blended, as a comparison sampler with linear filtering does.
     */
    private static final String SHADOW_HELPER = """
        float afterglow_shadowTap(sampler2D s, ivec2 p, ivec2 hi, float ref) {
            return step(ref, texelFetch(s, clamp(p, ivec2(0), hi), 0).r);
        }
        float afterglow_shadowCompare(sampler2D s, vec3 c) {
            ivec2 size = textureSize(s, 0);
            ivec2 hi = size - ivec2(1);
        #ifdef AFTERGLOW_SHADOW_LINEAR
            vec2 t = c.xy * vec2(size) - 0.5;
            ivec2 b = ivec2(floor(t));
            vec2 f = t - floor(t);
            float top = mix(afterglow_shadowTap(s, b, hi, c.z), afterglow_shadowTap(s, b + ivec2(1, 0), hi, c.z), f.x);
            float bottom = mix(afterglow_shadowTap(s, b + ivec2(0, 1), hi, c.z), afterglow_shadowTap(s, b + ivec2(1, 1), hi, c.z), f.x);
            return mix(top, bottom, f.y);
        #else
            return afterglow_shadowTap(s, ivec2(floor(c.xy * vec2(size))), hi, c.z);
        #endif
        }
        float afterglow_shadowCompareLod(sampler2D s, vec3 c, float lod) { return afterglow_shadowCompare(s, c); }
        vec4 afterglow_shadow2D(sampler2D s, vec3 c) { return vec4(afterglow_shadowCompare(s, c)); }
        vec4 afterglow_shadow2D(sampler2D s, vec3 c, float lod) { return vec4(afterglow_shadowCompare(s, c)); }
        vec4 afterglow_shadowCompare(sampler2D s, vec2 c) { return texture(s, c); }
        vec4 afterglow_shadowCompareLod(sampler2D s, vec2 c, float lod) { return textureLod(s, c, lod); }
        #if __VERSION__ >= 400
        vec4 afterglow_shadowGather(sampler2D s, vec2 c, float ref) { return step(vec4(ref), textureGather(s, c, 0)); }
        vec4 afterglow_shadowGather(sampler2D s, vec2 c, int component) {
            return component == 0 ? textureGather(s, c, 0) : component == 1 ? textureGather(s, c, 1)
                : component == 2 ? textureGather(s, c, 2) : textureGather(s, c, 3);
        }
        vec4 afterglow_shadowGather(sampler2D s, vec2 c) { return textureGather(s, c); }
        #endif
        """;
    /**
     * Calls are matched by the name of their first argument, and a pack may use the same parameter name for a
     * comparison sampler in one function and an ordinary one in another: the vec2 forms above keep those working.
     * The forms with a bias exist in the fragment stage only.
     */
    private static final String SHADOW_HELPER_FRAGMENT = """
        float afterglow_shadowCompare(sampler2D s, vec3 c, float bias) { return afterglow_shadowCompare(s, c); }
        vec4 afterglow_shadowCompare(sampler2D s, vec2 c, float bias) { return texture(s, c, bias); }
        """;
    private static final Map<String, String> COMPARING_CALLS =
        Map.of("texture", "afterglow_shadowCompare", "textureLod", "afterglow_shadowCompareLod",
            "textureGather", "afterglow_shadowGather");
    private static final Pattern SAMPLER_ALIAS = Pattern.compile("^#\\s*define\\s+(\\w+)\\s+(\\w+)\\s*$");

    public static final String DEFAULT_VERTEX = "#version 330\n" + SEPARATE_OBJECTS + "\n" + VERTEX_PRELUDE + """
        layout(location = 0) out vec2 texcoord;
        void main() {
            gl_Position = afterglow_ftransform();
            texcoord = afterglow_UV;
        }
        """;

    /** What DEFAULT_VERTEX passes to the fragment stage. */
    public static final Varyings DEFAULT_VARYINGS = new Varyings(Map.of("texcoord", 0), 1);

    private GlslRewriter() {}

    public static Result rewrite(String source, Stage stage, int drawBufferCount) throws PackException {
        return rewrite(source, stage, drawBufferCount, Varyings.NONE);
    }

    /** upstream holds the locations the vertex stage chose; a fragment stage must reuse them by name. */
    public static Result rewrite(String source, Stage stage, int drawBufferCount, Varyings upstream)
            throws PackException {
        return rewrite(source, stage, drawBufferCount, upstream, Map.of());
    }

    /** As above for a pack with custom uniforms: customSlots is each one's slot in the block's pool, by name. */
    public static Result rewrite(String source, Stage stage, int drawBufferCount, Varyings upstream,
                                 Map<String, Integer> customSlots) throws PackException {
        return rewrite(source, stage, drawBufferCount, upstream, customSlots, Map.of());
    }

    /** As above for a pack with images: their declarations go to set 1 (see ImageDirectives). */
    public static Result rewrite(String source, Stage stage, int drawBufferCount, Varyings upstream,
                                 Map<String, Integer> customSlots, Map<String, ImageDirectives.Binding> images)
            throws PackException {
        int[] locations = new int[drawBufferCount];
        for (int i = 0; i < drawBufferCount; i++) {
            locations[i] = i;
        }
        return rewrite(source, stage, null, locations, upstream, customSlots, images);
    }

    /** A compute program: its uniforms read from the uniform block (set 0, binding 0), its images from set 1. */
    public static Result rewriteCompute(String source, Map<String, Integer> customSlots,
                                        Map<String, ImageDirectives.Binding> images) throws PackException {
        return rewrite(source, Stage.COMPUTE, null, new int[0], Varyings.NONE, customSlots, images);
    }

    /** Rewrites a gbuffer program stage against vanilla's vertex data for one kind of draw. */
    public static Result rewriteGbuffer(String source, Stage stage, VertexLayout layout, int[] outputLocations,
                                        Varyings upstream) throws PackException {
        return rewrite(source, stage, layout, outputLocations, upstream, Map.of(), Map.of());
    }

    /** As above for a pack with custom uniforms: customSlots is each one's slot in the block's pool, by name. */
    public static Result rewriteGbuffer(String source, Stage stage, VertexLayout layout, int[] outputLocations,
                                        Varyings upstream, Map<String, Integer> customSlots) throws PackException {
        return rewrite(source, stage, layout, outputLocations, upstream, customSlots, Map.of());
    }

    /** As above for a pack with images: their declarations go to set 1 (see ImageDirectives). */
    public static Result rewriteGbuffer(String source, Stage stage, VertexLayout layout, int[] outputLocations,
                                        Varyings upstream, Map<String, Integer> customSlots,
                                        Map<String, ImageDirectives.Binding> images) throws PackException {
        return rewrite(source, stage, layout, outputLocations, upstream, customSlots, images);
    }

    /**
     * Wraps the value of every plain assignment to gl_Position.z in a conversion from the legacy clip convention
     * to the game's. A comparison or a compound assignment is left alone, and so is a value computed from
     * gl_Position itself (it is in the game's convention already) or one that does not end at a semicolon of its
     * own statement. Returns whether there was one.
     */
    private static boolean convertClipZ(List<Token> tokens) {
        boolean any = false;
        for (int i = 0; i < tokens.size(); i++) {
            if (!(tokens.get(i).kind() == Kind.IDENT && tokens.get(i).text().equals("gl_Position"))) {
                continue;
            }
            int dot = nextCode(tokens, i);
            int member = dot < 0 ? -1 : nextCode(tokens, dot);
            int assign = member < 0 ? -1 : nextCode(tokens, member);
            if (assign < 0 || !isPunct(tokens.get(dot), ".") || !tokens.get(member).text().equals("z")
                    || !isPunct(tokens.get(assign), "=") || assign + 1 >= tokens.size() || isPunct(tokens.get(assign + 1), "=")) {
                continue;
            }
            int value = nextCode(tokens, assign);
            int end = value;
            int depth = 0;
            boolean plain = value >= 0;
            while (plain && end < tokens.size() && !(depth == 0 && isPunct(tokens.get(end), ";"))) {
                Token t = tokens.get(end);
                if (isPunct(t, "(")) {
                    depth++;
                } else if (isPunct(t, ")")) {
                    depth--;
                }
                // Inside a for header or a parenthesised expression, a list of expressions, or a read of the position.
                plain = depth >= 0 && !(depth == 0 && isPunct(t, ",")) && !t.text().equals("gl_Position")
                    && t.kind() != Kind.DIRECTIVE;
                end++;
            }
            if (!plain || end >= tokens.size()) {
                continue;
            }
            tokens.addAll(end, List.of(new Token(Kind.PUNCT, ","), new Token(Kind.SPACE, " "), new Token(Kind.IDENT, "gl_Position"),
                new Token(Kind.PUNCT, "."), new Token(Kind.IDENT, "w"), new Token(Kind.PUNCT, ")")));
            tokens.addAll(value, List.of(new Token(Kind.IDENT, "afterglow_legacyClipZ"), new Token(Kind.PUNCT, "(")));
            any = true;
        }
        return any;
    }

    private static final Pattern BUFFER_BINDING = Pattern.compile("\\bbinding\\s*=\\s*(\\d+)");
    private static final Pattern BUFFER_PACKING = Pattern.compile("\\b(std430|std140)\\b");

    /**
     * Moves each storage buffer block (`layout(std430, binding = N) ... buffer NAME {` at global scope) into set 1,
     * where the pack's bufferObject.N is bound. A block with no layout, no binding, or no bufferObject of its binding
     * would have nothing behind it: the program is refused by the block's name. Returns whether any was placed.
     */
    private static boolean placeStorageBuffers(List<Token> tokens, Map<String, ImageDirectives.Binding> images)
            throws PackException {
        boolean placed = false;
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                depth++;
                continue;
            }
            if (isPunct(t, "}")) {
                depth--;
                continue;
            }
            if (depth != 0 || t.kind() != Kind.IDENT || !t.text().equals("buffer")) {
                continue;
            }
            int nameAt = nextCode(tokens, i);
            int brace = nameAt < 0 ? -1 : nextCode(tokens, nameAt);
            if (brace < 0 || tokens.get(nameAt).kind() != Kind.IDENT || !isPunct(tokens.get(brace), "{")) {
                continue;
            }
            String name = tokens.get(nameAt).text();
            // Back over the qualifiers (readonly, or a macro standing for them) to the layout's closing parenthesis.
            int close = previousCode(tokens, i);
            while (close >= 0 && tokens.get(close).kind() == Kind.IDENT) {
                close = previousCode(tokens, close);
            }
            int open = -1;
            if (close >= 0 && isPunct(tokens.get(close), ")")) {
                for (int j = close - 1; j >= 0; j--) {
                    if (isPunct(tokens.get(j), "(")) {
                        open = j;
                        break;
                    }
                }
            }
            int layoutAt = open < 0 ? -1 : previousCode(tokens, open);
            if (layoutAt < 0 || !tokens.get(layoutAt).text().equals("layout")) {
                throw new PackException("storage buffer " + name + " has no layout(binding = N); Afterglow cannot bind it", null, 0);
            }
            StringBuilder inside = new StringBuilder();
            for (int j = open + 1; j < close; j++) {
                inside.append(tokens.get(j).text());
            }
            Matcher binding = BUFFER_BINDING.matcher(inside);
            if (!binding.find()) {
                throw new PackException("storage buffer " + name + " has no binding; Afterglow cannot bind it", null, 0);
            }
            String key = ImageDirectives.BUFFER_PREFIX + binding.group(1);
            ImageDirectives.Binding target = images.get(key);
            if (target == null) {
                throw new PackException("storage buffer " + name + " (binding " + binding.group(1) + ") has no " + key
                    + " in shaders.properties", null, 0);
            }
            Matcher packing = BUFFER_PACKING.matcher(inside);
            String layout = "layout(" + (packing.find() ? packing.group(1) : "std430") + ", set = " + ImageDirectives.SET
                + ", binding = " + target.binding() + ")";
            StringBuilder removed = new StringBuilder();
            for (int j = layoutAt; j <= close; j++) {
                removed.append(tokens.get(j).text());
            }
            tokens.subList(layoutAt, close + 1).clear();
            tokens.add(layoutAt, new Token(Kind.SPACE, layout + blank(removed.toString()).text()));
            // On past this block's `buffer`, which moved back by the tokens the layout took.
            i -= close - layoutAt;
            placed = true;
        }
        return placed;
    }

    /** The index of the previous token that is not white space or a comment, or -1. */
    private static int previousCode(List<Token> tokens, int from) {
        for (int i = from - 1; i >= 0; i--) {
            if (tokens.get(i).kind() != Kind.SPACE && tokens.get(i).kind() != Kind.COMMENT) {
                return i;
            }
        }
        return -1;
    }

    /** The index of the next token that is not white space or a comment, or -1. */
    private static int nextCode(List<Token> tokens, int from) {
        for (int i = from + 1; i < tokens.size(); i++) {
            if (tokens.get(i).kind() != Kind.SPACE && tokens.get(i).kind() != Kind.COMMENT) {
                return i;
            }
        }
        return -1;
    }

    private static final Pattern QUALIFIER_MACRO =
        Pattern.compile("^\\s*#\\s*define\\s+(\\w+)\\s+(in|out|varying|attribute)\\s*(//.*)?$");
    private static final Pattern UNDEF = Pattern.compile("^\\s*#\\s*undef\\s+(\\w+)");

    /**
     * A macro that stands for a storage qualifier (`#define in_out in` in one stage, `out` in the other) is written
     * out where it is used, so that the varyings it declares get their locations like any others.
     */
    static void expandQualifierMacros(List<Token> tokens) {
        Map<String, String> qualifiers = new HashMap<>();
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.DIRECTIVE) {
                Matcher define = QUALIFIER_MACRO.matcher(t.text().strip());
                if (define.find()) {
                    qualifiers.put(define.group(1), define.group(2));
                    tokens.set(i, blank(t.text()));
                    continue;
                }
                Matcher undef = UNDEF.matcher(t.text().strip());
                if (undef.find()) {
                    qualifiers.remove(undef.group(1));
                }
            } else if (t.kind() == Kind.IDENT && !qualifiers.isEmpty()) {
                String qualifier = qualifiers.get(t.text());
                if (qualifier != null) {
                    tokens.set(i, new Token(Kind.IDENT, qualifier));
                }
            }
        }
    }

    /**
     * In a full-screen program, a pack variable named texture (`uniform sampler2D texture;`, a parameter
     * `sampler2D texture`) gets a name of its own: texture2D calls become texture() calls, which the variable would
     * hide. Geometry programs read it as the texture being drawn instead (GBUFFER_SAMPLERS). Iris binds nothing
     * under that name in these programs, so it reads as any unknown sampler does.
     */
    static void renameTextureVariable(List<Token> tokens) {
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.IDENT && t.text().equals("texture") && !nextIsPunct(tokens, i, "(")) {
                tokens.set(i, new Token(Kind.IDENT, PACK_TEXTURE));
            }
        }
    }

    static final String PACK_TEXTURE = "afterglow_pack_texture";

    private static final Pattern DEFINE_BODY = Pattern.compile("^\\s*#\\s*define\\s+\\w+(\\([^)]*\\))?");

    /** The body of a #define with each declared legacy sampler name replaced; the macro's own name is left alone. */
    private static String aliasInDefineBody(String directive, Map<String, String> aliases) {
        if (aliases.isEmpty()) {
            return directive;
        }
        Matcher head = DEFINE_BODY.matcher(directive);
        if (!head.find()) {
            return directive;
        }
        String body = directive.substring(head.end());
        for (Map.Entry<String, String> alias : aliases.entrySet()) {
            // `texture` is also the sampling function: only a use that is not a call is the sampler.
            String pattern = alias.getKey().equals("texture") ? "\\btexture\\b(?!\\s*\\()" : "\\b" + Pattern.quote(alias.getKey()) + "\\b";
            body = body.replaceAll(pattern, Matcher.quoteReplacement(alias.getValue()));
        }
        return directive.substring(0, head.end()) + body;
    }

    /** Marks a location this rewriter put on an interface block. */
    private static final String BLOCK_MARK = "/* afterglow block */ ";

    private static final Pattern NAME_MACRO = Pattern.compile("^\\s*#\\s*define\\s+(\\w+)\\s+([A-Za-z_]\\w*)\\s*(//.*)?$");

    /**
     * A uniform sampler or image declared under a macro that names another identifier (Shrimple: `#define TEX_CLOUDS
     * texClouds`, `uniform sampler3D TEX_CLOUDS;`) is declared under that identifier, which is what binding goes by.
     * Uses keep the macro, which the compiler expands to the same name.
     */
    static void resolveSamplerNameMacros(List<Token> tokens) {
        Map<String, String> names = new HashMap<>();
        int braces = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.DIRECTIVE) {
                Matcher define = NAME_MACRO.matcher(t.text().strip());
                if (define.find()) {
                    names.put(define.group(1), define.group(2));
                }
                Matcher undef = UNDEF.matcher(t.text().strip());
                if (undef.find()) {
                    names.remove(undef.group(1));
                }
                continue;
            }
            if (isPunct(t, "{")) {
                braces++;
            } else if (isPunct(t, "}")) {
                braces--;
            }
            if (names.isEmpty() || braces != 0 || t.kind() != Kind.IDENT || !t.text().equals("uniform")) {
                continue;
            }
            boolean opaque = false;
            for (int j = i + 1; j < tokens.size() && !isPunct(tokens.get(j), ";"); j++) {
                Token d = tokens.get(j);
                if (d.kind() != Kind.IDENT) {
                    continue;
                }
                if (!opaque) {
                    opaque = d.text().contains("sampler") || d.text().contains("image");
                    if (!opaque && !PRECISION.contains(d.text()) && !d.text().equals("restrict") && !d.text().equals("coherent")
                            && !d.text().equals("readonly") && !d.text().equals("writeonly") && !d.text().equals("volatile")) {
                        break;
                    }
                    continue;
                }
                String name = d.text();
                for (int hops = 0; hops < 8 && names.containsKey(name); hops++) {
                    name = names.get(name);
                }
                if (!name.equals(d.text())) {
                    tokens.set(j, new Token(Kind.IDENT, name));
                }
            }
        }
    }

    private static Result rewrite(String source, Stage stage, VertexLayout layout, int[] outputLocations,
                                  Varyings upstream, Map<String, Integer> customSlots,
                                  Map<String, ImageDirectives.Binding> images) throws PackException {
        List<Token> tokens = new ArrayList<>(GlslLexer.lex(source));
        expandQualifierMacros(tokens);
        resolveSamplerNameMacros(tokens);
        if (layout == null) {
            renameTextureVariable(tokens);
        }
        boolean storageBuffers = placeStorageBuffers(tokens, images);
        Set<String> comparisonUniforms = new LinkedHashSet<>();
        Set<String> splitOverloads = splitComparisonOverloads(tokens);
        Set<String> comparisonSamplers = lowerComparisonSamplers(tokens, comparisonUniforms);
        renameComparisonCalls(tokens, splitOverloads, comparisonSamplers);
        Map<String, String> renames = new HashMap<>(COMMON);
        renames.putAll(stage == Stage.VERTEX ? VERTEX_ONLY : stage == Stage.FRAGMENT ? FRAGMENT_ONLY : Map.of());
        for (String name : packDefinedBuiltins(tokens)) {
            renames.put(name, PACK_FUNCTION + name);
        }
        if (layout != null) {
            // The game's vertex shaders name their inputs these; a pack's own variable of the same name moves aside.
            // In both stages, so that a value passed between them keeps one name.
            for (String name : VANILLA_INPUTS) {
                renames.put(name, "afterglow_pack_" + name);
            }
        }
        // The names the pack makes macros of: a uniform among them is read through a global, not a macro of ours.
        Set<String> packMacros = new LinkedHashSet<>();
        for (Token t : tokens) {
            if (t.kind() == Kind.DIRECTIVE) {
                Matcher define = PACK_DEFINE.matcher(t.text());
                if (define.find()) {
                    packMacros.add(define.group(1));
                }
            }
        }
        if (layout != null && stage == Stage.FRAGMENT) {
            // Geometry is drawn into the game's depth buffer, whose convention may not be the one packs expect.
            renames.put("gl_FragCoord", "afterglow_FragCoord");
        }
        Set<Integer> outputs = new TreeSet<>();
        int atlasCalls = 0;
        Map<String, String> aliases = null;
        // A geometry program that assigns gl_Position.z a value of its own means it in the legacy convention.
        boolean convertsClipZ = stage == Stage.VERTEX && layout != null && !layout.ownDepth() && convertClipZ(tokens);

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
                    String text = renameDirective(t.text(), renames, stage, outputs, comparisonSamplers);
                    if (layout != null && DEFINE_BODY.matcher(text).find()) {
                        // A macro naming a legacy sampler (I Like Vanilla: #define MAIN_TEXTURE tex) reads what the name does.
                        if (aliases == null) {
                            aliases = declaredSamplerAliases(tokens);
                        }
                        text = aliasInDefineBody(text, aliases);
                    }
                    tokens.set(i, new Token(Kind.DIRECTIVE, text));
                }
            } else if (t.kind() == Kind.IDENT) {
                if (COMPARING_CALLS.containsKey(t.text()) && comparisonSamplers.contains(firstArgumentName(tokens, i))) {
                    tokens.set(i, new Token(Kind.IDENT, COMPARING_CALLS.get(t.text())));
                    continue;
                }
                if (layout != null) {
                    if (aliases == null) {
                        aliases = declaredSamplerAliases(tokens);
                    }
                    if (stage == Stage.FRAGMENT && layout.atlasNearest()
                            && (t.text().equals("texture2D") || t.text().equals("texture"))) {
                        int comma = atlasCallComma(tokens, i, aliases);
                        if (comma >= 0) {
                            StringBuilder removed = new StringBuilder();
                            for (int j = i; j <= comma; j++) {
                                removed.append(tokens.get(j).text());
                            }
                            tokens.subList(i, comma + 1).clear();
                            tokens.add(i, new Token(Kind.IDENT, "afterglow_sampleAtlas"));
                            tokens.add(i + 1, new Token(Kind.PUNCT, "("));
                            Token padding = blank(removed.toString());
                            if (!padding.text().isEmpty()) {
                                tokens.add(i + 2, padding);
                            }
                            atlasCalls++;
                            i++;
                            continue;
                        }
                    }
                    String alias = aliases.get(t.text());
                    // `texture` is also the modern sampling function: only rename it when it is not being called.
                    if (alias != null && !(t.text().equals("texture") && nextIsPunct(tokens, i, "("))) {
                        tokens.set(i, new Token(Kind.IDENT, alias));
                        continue;
                    }
                    boolean wrapsMain = stage == Stage.FRAGMENT || layout.kind().isTerrain() || layout.kind().entityFormat();
                    if (wrapsMain && t.text().equals("main") && nextIsPunct(tokens, i, "(")) {
                        tokens.set(i, new Token(Kind.IDENT, "afterglow_main"));
                        continue;
                    }
                }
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

        if (aliases != null && !aliases.isEmpty()) {
            dropRepeatedSamplers(tokens);
        }
        List<String[]> packInputs = new ArrayList<>();
        if (stage == Stage.VERTEX) {
            declareAttributes(tokens, layout, packInputs);
        }
        // The outputs a fragment stage declares itself, by their place in the program's draw buffers: {type, name}.
        Map<Integer, String[]> ownOutputs = stage == Stage.FRAGMENT ? placeFragmentOutputs(tokens, outputLocations) : Map.of();
        Varyings varyings = stage == Stage.COMPUTE ? Varyings.NONE
            : locateVaryings(tokens, stage == Stage.VERTEX ? "out" : "in", upstream);
        // A location on an interface block needs this below GLSL 440.
        if (tokens.stream().anyMatch(t -> t.kind() == Kind.SPACE && t.text().contains(BLOCK_MARK))
                && extensions.stream().noneMatch(e -> e.contains("GL_ARB_enhanced_layouts"))) {
            extensions.add("#extension GL_ARB_enhanced_layouts : enable");
        }
        boolean fogCoord = false;
        for (Token t : tokens) {
            fogCoord |= (t.kind() == Kind.IDENT && t.text().equals(FOG_COORD))
                || (t.kind() == Kind.DIRECTIVE && t.text().contains(FOG_COORD));
        }
        int fogLocation = -1;
        if (fogCoord && stage == Stage.VERTEX) {
            fogLocation = varyings.next();
            Map<String, Integer> withFog = new LinkedHashMap<>(varyings.locations());
            withFog.put(FOG_COORD, fogLocation);
            varyings = new Varyings(Map.copyOf(withFog), fogLocation + 1);
        } else if (fogCoord && upstream.locations().containsKey(FOG_COORD)) {
            fogLocation = upstream.locations().get(FOG_COORD);
        }
        boolean frontColor = false;
        for (Token t : tokens) {
            frontColor |= (t.kind() == Kind.IDENT && t.text().equals(FRONT_COLOR))
                || (t.kind() == Kind.DIRECTIVE && t.text().contains(FRONT_COLOR));
        }
        int frontColorLocation = -1;
        if (frontColor && stage == Stage.VERTEX) {
            frontColorLocation = varyings.next();
            Map<String, Integer> withColor = new LinkedHashMap<>(varyings.locations());
            withColor.put(FRONT_COLOR, frontColorLocation);
            varyings = new Varyings(Map.copyOf(withColor), frontColorLocation + 1);
        } else if (frontColor && upstream.locations().containsKey(FRONT_COLOR)) {
            frontColorLocation = upstream.locations().get(FRONT_COLOR);
        }
        // An entity-format vertex carries a code for entityId and blockEntityId: the vertex stage always hands it
        // on, after the pack's own varyings, and either stage reads the two uniforms from it.
        boolean carriesCode = layout != null && layout.kind().entityFormat() && !layout.ownDepth();
        String codeSource = null;
        int codeLocation = -1;
        if (carriesCode && stage == Stage.VERTEX) {
            codeLocation = varyings.next();
            Map<String, Integer> withCode = new LinkedHashMap<>(varyings.locations());
            withCode.put(VertexLayout.CODE_VARYING, codeLocation);
            varyings = new Varyings(Map.copyOf(withCode), codeLocation + 1);
            codeSource = "afterglow_code()";
        } else if (carriesCode && upstream.locations().containsKey(VertexLayout.CODE_VARYING)) {
            codeLocation = upstream.locations().get(VertexLayout.CODE_VARYING);
            codeSource = VertexLayout.CODE_VARYING;
        }
        boolean[] readsCode = {false};

        // 2. Count identifier uses, including inside directives.
        Map<String, Integer> uses = new HashMap<>();
        for (Token t : tokens) {
            if (t.kind() == Kind.IDENT) {
                uses.merge(t.text(), 1, Integer::sum);
            } else if (t.kind() == Kind.DIRECTIVE) {
                // Not the words of a comment after it: packs list an option's values there, sampler names among them.
                Matcher w = WORD.matcher(DIRECTIVE_COMMENT.matcher(t.text()).replaceAll(" "));
                while (w.find()) {
                    uses.merge(w.group(), 1, Integer::sum);
                }
            }
        }

        boolean usesNormal = uses.containsKey("afterglow_Normal");
        boolean fetch = layout != null && stage == Stage.VERTEX && layout.quadFetch()
            && (usesNormal || packInputs.stream().anyMatch(p -> !p[1].equals("mc_Entity")));
        if (atlasCalls > 0) {
            // The helper defined after the pack's code reads the atlas sampler, so its declaration must survive.
            uses.merge("Sampler0", 1, Integer::sum);
        }

        // 3. Loose uniforms at global scope.
        Set<String> samplers = new LinkedHashSet<>();
        Set<String> blockMembers = new LinkedHashSet<>();
        // The uniforms the stage reads through a global of its own, with the expression that reads each from the block.
        Map<String, String> customMembers = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        boolean[] packImages = {false};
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
                    rewriteUniform(tokens, i, end, uses, samplers, blockMembers, unknown, comparisonUniforms, customSlots, customMembers,
                        codeSource, readsCode, images, packImages, stage == Stage.COMPUTE, packMacros);
                }
            }
        }
        if (packImages[0] || storageBuffers) {
            // Image types, storage buffers and qualifiers in any order are core from 4.30 on.
            version = Math.max(version, 430);
        }
        if (stage == Stage.COMPUTE) {
            version = Math.max(version, 430);
        }
        boolean usesBlock = false;
        for (String member : blockMembers) {
            usesBlock |= uses.getOrDefault(member, 0) >= 2;
        }
        // A uniform read through a global reads the block where it is declared, used or not.
        usesBlock |= !customMembers.isEmpty();
        boolean usesFragCoord = uses.containsKey("afterglow_FragCoord");
        usesBlock |= usesFragCoord && !layout.ownDepth();
        usesBlock |= convertsClipZ;
        usesBlock |= layout != null && stage == Stage.VERTEX && layout.viewBob()
            && (uses.containsKey("afterglow_ModelView") || uses.containsKey("afterglow_Projection")
                || uses.containsKey("afterglow_NormalMatrix"));
        boolean fragmentMatrices = stage == Stage.FRAGMENT && (uses.containsKey("afterglow_ModelView")
            || uses.containsKey("afterglow_Projection") || uses.containsKey("afterglow_MVP")
            || uses.containsKey("afterglow_NormalMatrix"));
        usesBlock |= fragmentMatrices && layout != null;
        boolean usesFog = uses.containsKey("afterglow_Fog");
        usesBlock |= usesFog;

        // 4. Header.
        StringBuilder header = new StringBuilder("#version ").append(version).append('\n');
        if (stage != Stage.COMPUTE) {
            header.append(SEPARATE_OBJECTS).append('\n');
        }
        for (String extension : extensions) {
            if (!extension.contains("GL_ARB_separate_shader_objects") && !extension.contains("GL_ARB_shader_image_load_store")
                    && !extension.contains("GL_ARB_shader_storage_buffer_object")) {
                header.append(extension).append('\n');
            }
        }
        if (usesBlock) {
            header.append(stage == Stage.COMPUTE
                ? UniformLayout.STANDARD.glslBlock().replace("layout(std140)", "layout(std140, set = 0, binding = 0)")
                : UniformLayout.STANDARD.glslBlock());
            for (String member : blockMembers) {
                header.append("#define ").append(member).append(' ')
                    .append(UniformLayout.MEMBER_PREFIX).append(member).append('\n');
            }
        }
        if (usesFog) {
            header.append(FOG_PRELUDE);
        }
        if (fogCoord && stage != Stage.COMPUTE && fogLocation >= 0) {
            header.append("layout(location = ").append(fogLocation).append(stage == Stage.VERTEX ? ") out" : ") in")
                .append(" float ").append(FOG_COORD).append(";\n");
        } else if (fogCoord) {
            // Nothing upstream writes it.
            header.append("float ").append(FOG_COORD).append(" = 0.0;\n");
        }
        if (frontColor && stage != Stage.COMPUTE && frontColorLocation >= 0) {
            header.append("layout(location = ").append(frontColorLocation).append(stage == Stage.VERTEX ? ") out" : ") in")
                .append(" vec4 ").append(FRONT_COLOR).append(";\n");
        } else if (frontColor) {
            // Nothing upstream writes it: white, which leaves what it multiplies alone.
            header.append("vec4 ").append(FRONT_COLOR).append(" = vec4(1.0);\n");
        }
        if (stage == Stage.VERTEX) {
            header.append(layout == null ? VERTEX_PRELUDE : layout.vertexPrelude());
            header.append(NO_OVERLAY);
            if (fetch) {
                header.append(layout.quadFetchPrelude());
            }
            for (String[] input : packInputs) {
                header.append(input[0]).append(' ').append(input[1]).append(";\n");
            }
            if (carriesCode) {
                header.append("layout(location = ").append(codeLocation).append(") flat out int ")
                    .append(VertexLayout.CODE_VARYING).append(";\n");
            }
            if (readsCode[0]) {
                header.append(VertexLayout.ID_DECODE);
            }
            if (convertsClipZ) {
                header.append("float afterglow_legacyClipZ(float z, float w) { return (z - w * ")
                    .append(UniformLayout.MEMBER_PREFIX).append("afterglowClipOffset) / ")
                    .append(UniformLayout.MEMBER_PREFIX).append("afterglowClipScale; }\n");
            }
        } else if (stage == Stage.FRAGMENT) {
            if (fragmentMatrices) {
                header.append(layout == null ? FULLSCREEN_FRAGMENT_MATRICES : geometryFragmentMatrices(layout.ownDepth()));
            }
            if (readsCode[0]) {
                header.append("layout(location = ").append(codeLocation).append(") flat in int ")
                    .append(VertexLayout.CODE_VARYING).append(";\n").append(VertexLayout.ID_DECODE);
            }
            if (layout != null) {
                if (!ownOutputs.containsKey(0)) {
                    outputs.add(0);
                }
                header.append(layout.fragmentPrelude());
                // An expression, not a variable filled in by main: packs initialise globals from gl_FragCoord,
                // and global initialisers run before main.
                if (usesFragCoord && layout.ownDepth()) {
                    header.append("#define afterglow_FragCoord gl_FragCoord\n");
                } else if (usesFragCoord) {
                    header.append("#define afterglow_FragCoord vec4(gl_FragCoord.xy, ")
                        .append("gl_FragCoord.z * ").append(UniformLayout.MEMBER_PREFIX).append("afterglowDepthScale + ")
                        .append(UniformLayout.MEMBER_PREFIX).append("afterglowDepthOffset, gl_FragCoord.w)\n");
                }
            }
            for (int output : outputs) {
                if (output < outputLocations.length) {
                    header.append("layout(location = ").append(outputLocations[output]).append(") out vec4 afterglow_out")
                        .append(output).append(";\n");
                } else {
                    header.append("vec4 afterglow_out").append(output).append(";\n");
                }
            }
        }
        if (uses.containsKey("afterglow_shadow2D") || uses.containsKey("afterglow_shadowCompare")
                || uses.containsKey("afterglow_shadowCompareLod") || uses.containsKey("afterglow_shadowGather")) {
            header.append(SHADOW_HELPER);
            if (stage == Stage.FRAGMENT) {
                header.append(SHADOW_HELPER_FRAGMENT);
            }
        }
        header.append("#line 1\n");
        String body = GlslLexer.join(tokens);
        if (layout != null && stage == Stage.FRAGMENT) {
            String ownFirst = "";
            if (ownOutputs.containsKey(0)) {
                // The alpha test after the pack's main reads the first output, whatever the pack calls it.
                String[] first = ownOutputs.get(0);
                ownFirst = switch (first[0]) {
                    case "vec4" -> "\n#define afterglow_out0 " + first[1];
                    case "vec3" -> "\n#define afterglow_out0 vec4(" + first[1] + ", 1.0)";
                    default -> "\n#define AFTERGLOW_NO_ALPHA_TEST";
                };
            }
            body = body + ownFirst + (atlasCalls > 0 ? layout.atlasEpilogue() : "") + layout.fragmentEpilogue();
        } else if (layout != null && layout.kind().isTerrain()) {
            StringBuilder wrapper = new StringBuilder("\nvoid main() {\n");
            if (fetch && usesNormal) {
                wrapper.append("    afterglow_NormalValue = afterglow_quadNormal();\n");
            }
            for (String[] input : packInputs) {
                wrapper.append("    ").append(input[1]).append(" = ").append(input[0]).append('(')
                    .append(SUPPLIED.get(input[1])).append(");\n");
            }
            wrapper.append("    afterglow_main();\n").append(layout.vertexEpilogue()).append("}\n");
            body = body + wrapper;
        } else if (layout != null && layout.kind().entityFormat()) {
            body = body + "\nvoid main() {\n    afterglow_main();\n" + (carriesCode ? "    " + VertexLayout.CODE_VARYING
                + " = afterglow_code();\n" : "") + layout.vertexEpilogue() + "}\n";
        }
        if (RenderStage.readBy(body)) {
            header.append("#ifndef ").append(RenderStage.CONSTANT).append("\n#define ").append(RenderStage.CONSTANT)
                .append(' ').append(RenderStage.NONE.ordinal()).append("\n#endif\n");
        }
        return new Result(header + body, List.copyOf(samplers), List.copyOf(unknown), usesBlock, varyings, fetch);
    }

    /**
     * Two of a pack's names for one texture (tex and gcolor, say) have become two declarations of one sampler:
     * every `uniform sampler2D NAME;` after the first of a name is taken out. Otherwise the second would be an
     * error, and would make a sampler nothing reads look read.
     */
    private static void dropRepeatedSamplers(List<Token> tokens) {
        Set<String> seen = new LinkedHashSet<>();
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                depth++;
            } else if (isPunct(t, "}")) {
                depth--;
            }
            if (depth != 0 || t.kind() != Kind.IDENT || !t.text().equals("uniform")) {
                continue;
            }
            List<String> words = new ArrayList<>();
            int end = i + 1;
            boolean plain = true;
            for (; end < tokens.size() && !isPunct(tokens.get(end), ";"); end++) {
                Token d = tokens.get(end);
                if (d.kind() == Kind.SPACE || d.kind() == Kind.COMMENT) {
                    continue;
                }
                plain &= d.kind() == Kind.IDENT;
                if (!PRECISION.contains(d.text())) {
                    words.add(d.text());
                }
            }
            if (!plain || end >= tokens.size() || words.size() != 2 || !words.get(0).equals("sampler2D")) {
                continue;
            }
            if (seen.add(words.get(1))) {
                continue;
            }
            StringBuilder original = new StringBuilder();
            for (int j = i; j <= end; j++) {
                original.append(tokens.get(j).text());
            }
            tokens.subList(i, end + 1).clear();
            tokens.add(i, blank(original.toString()));
        }
    }

    /** The newer built-in functions this source defines itself: `type name (` at global scope. */
    private static Set<String> packDefinedBuiltins(List<Token> tokens) {
        Set<String> found = new LinkedHashSet<>();
        int braces = 0;
        int parens = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                braces++;
            } else if (isPunct(t, "}")) {
                braces--;
            } else if (isPunct(t, "(")) {
                parens++;
            } else if (isPunct(t, ")")) {
                parens--;
            }
            if (braces != 0 || parens != 0 || t.kind() != Kind.IDENT || !NEWER_BUILTINS.contains(t.text())
                    || !nextIsPunct(tokens, i, "(")) {
                continue;
            }
            int before = previousCode(tokens, i);
            if (before >= 0 && tokens.get(before).kind() == Kind.IDENT
                    && (VALUE_TYPE.matcher(tokens.get(before).text()).matches() || tokens.get(before).text().equals("void"))) {
                found.add(t.text());
            }
        }
        return found;
    }

    private static final Pattern OUTPUT_LOCATION = Pattern.compile("\\blocation\\s*=\\s*(\\d+)");

    /**
     * A fragment stage's own outputs (`layout(location = N) out vec4 name;`, or `out vec4 name;`) are numbered by
     * their place in the program's draw buffers. Each is moved to the attachment that draw buffer has in the pass,
     * or becomes an ordinary global when the program has no such draw buffer. An output without a location takes
     * the lowest one free, in the order they are declared. Returns {type, name} by draw buffer place.
     */
    private static Map<Integer, String[]> placeFragmentOutputs(List<Token> tokens, int[] outputLocations) {
        record Declared(int start, int end, int place, String qualifiers, String type, String name, String suffix) {}
        List<Declared> declared = new ArrayList<>();
        int braces = 0;
        int parens = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                braces++;
            } else if (isPunct(t, "}")) {
                braces--;
            } else if (isPunct(t, "(")) {
                parens++;
            } else if (isPunct(t, ")")) {
                parens--;
            }
            if (braces != 0 || parens != 0 || t.kind() != Kind.IDENT || !t.text().equals("out")) {
                continue;
            }
            // Back over qualifiers and a layout(...) to the start of the statement.
            int start = i;
            int place = -1;
            StringBuilder qualifiers = new StringBuilder();
            boolean atStatementStart = true;
            for (int j = previousCode(tokens, i); j >= 0; j = previousCode(tokens, j)) {
                Token p = tokens.get(j);
                if (p.kind() == Kind.IDENT && INTERPOLATION.contains(p.text())) {
                    qualifiers.insert(0, p.text() + " ");
                    start = j;
                    continue;
                }
                if (isPunct(p, ")")) {
                    int open = j - 1;
                    while (open >= 0 && !isPunct(tokens.get(open), "(") && !isPunct(tokens.get(open), ";")) {
                        open--;
                    }
                    int layoutAt = open < 0 ? -1 : previousCode(tokens, open);
                    if (layoutAt >= 0 && tokens.get(layoutAt).text().equals("layout")) {
                        StringBuilder inside = new StringBuilder();
                        for (int k = open + 1; k < j; k++) {
                            inside.append(tokens.get(k).text());
                        }
                        Matcher location = OUTPUT_LOCATION.matcher(inside);
                        if (location.find()) {
                            place = Integer.parseInt(location.group(1));
                        }
                        start = layoutAt;
                        j = layoutAt;
                        continue;
                    }
                }
                atStatementStart = p.kind() == Kind.DIRECTIVE || isPunct(p, ";") || isPunct(p, "}");
                break;
            }
            if (!atStatementStart) {
                continue;
            }
            // [precision] type name[suffix] ;
            String type = null;
            String precision = "";
            String name = null;
            StringBuilder suffix = new StringBuilder();
            int end = i + 1;
            boolean simple = true;
            for (; end < tokens.size() && simple && !isPunct(tokens.get(end), ";"); end++) {
                Token d = tokens.get(end);
                if (d.kind() == Kind.SPACE || d.kind() == Kind.COMMENT) {
                    continue;
                }
                if (type == null) {
                    simple = d.kind() == Kind.IDENT;
                    if (PRECISION.contains(d.text())) {
                        precision = d.text() + " ";
                    } else {
                        type = d.text();
                    }
                } else if (name == null) {
                    simple = d.kind() == Kind.IDENT;
                    name = d.text();
                } else if (isPunct(d, "[") || isPunct(d, "]") || d.kind() == Kind.NUMBER) {
                    suffix.append(d.text());
                } else {
                    simple = false;
                }
            }
            if (!simple || name == null || end >= tokens.size()) {
                continue;
            }
            declared.add(new Declared(start, end, place, qualifiers.toString(), precision + type, name, suffix.toString()));
            i = end;
        }
        Set<Integer> taken = new TreeSet<>();
        for (Declared d : declared) {
            if (d.place() >= 0) {
                taken.add(d.place());
            }
        }
        Map<Integer, String[]> byPlace = new LinkedHashMap<>();
        int free = 0;
        // Last first, so that the earlier ones' token positions stay good.
        int[] places = new int[declared.size()];
        for (int k = 0; k < declared.size(); k++) {
            int place = declared.get(k).place();
            if (place < 0) {
                while (taken.contains(free)) {
                    free++;
                }
                place = free;
                taken.add(place);
            }
            places[k] = place;
        }
        for (int k = declared.size() - 1; k >= 0; k--) {
            Declared d = declared.get(k);
            int place = places[k];
            StringBuilder original = new StringBuilder();
            for (int j = d.start(); j <= d.end(); j++) {
                original.append(tokens.get(j).text());
            }
            String replacement = (place < outputLocations.length
                ? "layout(location = " + outputLocations[place] + ") " + d.qualifiers() + "out " : "")
                + d.type() + ' ' + d.name() + d.suffix() + ';';
            tokens.subList(d.start(), d.end() + 1).clear();
            tokens.add(d.start(), new Token(Kind.SPACE, replacement + blank(original.toString()).text()));
            String bare = d.type().substring(d.type().lastIndexOf(' ') + 1);
            byPlace.put(place, new String[] {d.suffix().isEmpty() ? bare : bare + "[]", d.name()});
        }
        return byPlace;
    }

    /**
     * Gives every global `in` (fragment) or `out` (vertex) declaration an explicit location, one declaration per
     * name. Declarations that already have a layout qualifier, and interface blocks, are left alone.
     */
    private static Varyings locateVaryings(List<Token> tokens, String keyword, Varyings upstream) {
        Map<String, Integer> structs = structSlots(tokens);
        Map<String, Integer> locations = new LinkedHashMap<>(upstream.locations());
        int next = upstream.next();
        int braces = 0;
        int parens = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                braces++;
            } else if (isPunct(t, "}")) {
                braces--;
            } else if (isPunct(t, "(")) {
                parens++;
            } else if (isPunct(t, ")")) {
                parens--;
            }
            if (braces != 0 || parens != 0 || t.kind() != Kind.IDENT || !t.text().equals(keyword)) {
                continue;
            }
            // Walk back over interpolation qualifiers to the start of the statement.
            int start = i;
            StringBuilder qualifiers = new StringBuilder();
            boolean atStatementStart = true;
            for (int j = i - 1; j >= 0; j--) {
                Token p = tokens.get(j);
                if (p.kind() == Kind.SPACE || p.kind() == Kind.COMMENT) {
                    continue;
                }
                if (p.kind() == Kind.IDENT && INTERPOLATION.contains(p.text())) {
                    qualifiers.insert(0, p.text() + " ");
                    start = j;
                    continue;
                }
                atStatementStart = p.kind() == Kind.DIRECTIVE || isPunct(p, ";") || isPunct(p, "}");
                break;
            }
            if (!atStatementStart) {
                continue;
            }
            int end = i + 1;
            while (end < tokens.size() && !isPunct(tokens.get(end), ";") && !isPunct(tokens.get(end), "{")) {
                end++;
            }
            if (end < tokens.size() && isPunct(tokens.get(end), "{")) {
                // An interface block (Shrimple: `in VertexData { ... } vIn;`): one location for the block, matched
                // between stages by its name, its members taking the ones after it.
                String block = null;
                boolean plain = true;
                for (int j = i + 1; j < end; j++) {
                    Token d = tokens.get(j);
                    if (d.kind() == Kind.SPACE || d.kind() == Kind.COMMENT) {
                        continue;
                    }
                    plain &= d.kind() == Kind.IDENT && block == null;
                    block = d.text();
                }
                int close = end + 1;
                int depth = 1;
                List<String> words = new ArrayList<>();
                int members = 0;
                for (; close < tokens.size() && depth > 0; close++) {
                    Token d = tokens.get(close);
                    depth += isPunct(d, "{") ? 1 : isPunct(d, "}") ? -1 : 0;
                    if (depth == 0) {
                        break;
                    }
                    if (isPunct(d, ";")) {
                        members += memberSlots(words, structs);
                        words.clear();
                    } else if (d.kind() == Kind.IDENT || d.kind() == Kind.PUNCT || d.kind() == Kind.NUMBER) {
                        words.add(d.text());
                    }
                }
                if (plain && block != null && members > 0) {
                    String key = "block " + block;
                    Integer location = locations.get(key);
                    if (location == null) {
                        location = next;
                        next += members;
                        locations.put(key, location);
                    }
                    tokens.add(start, new Token(Kind.SPACE, "layout(location = " + location + ") " + BLOCK_MARK));
                    i = close + 1;
                }
                continue;
            }
            if (end >= tokens.size() || !isPunct(tokens.get(end), ";")) {
                continue;
            }

            // [precision] type name[suffix] {, name[suffix]}
            StringBuilder type = new StringBuilder();
            String baseType = null;
            List<String> names = new ArrayList<>();
            List<String> suffixes = new ArrayList<>();
            boolean expectName = false;
            int brackets = 0;
            boolean simple = true;
            // An array size written on the type (Noble: `flat in vec3[9] coefficients;`) goes to each name.
            StringBuilder typeSuffix = new StringBuilder();
            int typeBrackets = 0;
            for (int j = i + 1; j < end && simple; j++) {
                Token d = tokens.get(j);
                if (d.kind() == Kind.SPACE || d.kind() == Kind.COMMENT) {
                    continue;
                }
                if (baseType == null) {
                    simple = d.kind() == Kind.IDENT;
                    type.append(type.length() == 0 ? "" : " ").append(d.text());
                    if (!PRECISION.contains(d.text())) {
                        baseType = d.text();
                        expectName = true;
                    }
                } else if (expectName && names.isEmpty() && (isPunct(d, "[") || typeBrackets > 0)) {
                    typeBrackets += isPunct(d, "[") ? 1 : isPunct(d, "]") ? -1 : 0;
                    typeSuffix.append(d.text());
                } else if (expectName) {
                    simple = d.kind() == Kind.IDENT;
                    names.add(d.text());
                    suffixes.add(typeSuffix.toString());
                    expectName = false;
                } else if (brackets == 0 && isPunct(d, ",")) {
                    expectName = true;
                } else if (isPunct(d, "[") || brackets > 0) {
                    brackets += isPunct(d, "[") ? 1 : isPunct(d, "]") ? -1 : 0;
                    int last = suffixes.size() - 1;
                    suffixes.set(last, suffixes.get(last) + d.text());
                } else {
                    simple = false;
                }
            }
            if (!simple || expectName || names.isEmpty()) {
                continue;
            }

            StringBuilder original = new StringBuilder();
            for (int j = start; j <= end; j++) {
                original.append(tokens.get(j).text());
            }
            StringBuilder replacement = new StringBuilder();
            for (int k = 0; k < names.size(); k++) {
                Integer location = locations.get(names.get(k));
                if (location == null) {
                    location = next;
                    next += slots(baseType, suffixes.get(k), structs);
                    locations.put(names.get(k), location);
                }
                replacement.append(k == 0 ? "" : " ").append("layout(location = ").append(location).append(") ")
                    .append(qualifiers).append(keyword).append(' ').append(type).append(' ')
                    .append(names.get(k)).append(suffixes.get(k)).append(';');
            }
            tokens.subList(start, end + 1).clear();
            tokens.add(start, new Token(Kind.SPACE, replacement + blank(original.toString()).text()));
            i = start;
        }
        return new Varyings(Map.copyOf(locations), next);
    }

    /**
     * How many locations each struct the source defines occupies as a varying: the sum of its members' (Photon passes
     * `flat in CloudsParameters clouds_params;` between stages). A member of a type not known here counts as one.
     */
    static Map<String, Integer> structSlots(List<Token> tokens) {
        Map<String, Integer> structs = new HashMap<>();
        List<String> words = new ArrayList<>();
        for (Token t : tokens) {
            if (t.kind() == Kind.IDENT || t.kind() == Kind.PUNCT || t.kind() == Kind.NUMBER) {
                words.add(t.text());
            }
        }
        for (int i = 0; i + 2 < words.size(); i++) {
            if (!words.get(i).equals("struct") || !words.get(i + 2).equals("{")) {
                continue;
            }
            String name = words.get(i + 1);
            int total = 0;
            List<String> member = new ArrayList<>();
            int j = i + 3;
            for (; j < words.size() && !words.get(j).equals("}"); j++) {
                if (!words.get(j).equals(";")) {
                    member.add(words.get(j));
                    continue;
                }
                total += memberSlots(member, structs);
                member.clear();
            }
            structs.put(name, Math.max(1, total));
            i = j;
        }
        return structs;
    }

    /** `[precision] type name[N], name2;` as words, without the semicolon. */
    private static int memberSlots(List<String> words, Map<String, Integer> structs) {
        String type = null;
        int total = 0;
        for (int k = 0; k < words.size(); k++) {
            String w = words.get(k);
            if (type == null) {
                if (!PRECISION.contains(w) && !w.equals("flat") && !w.equals("smooth") && !w.equals("noperspective")) {
                    type = w;
                }
                continue;
            }
            if (w.equals(",") || w.equals("[") || w.equals("]") || w.matches("\\d+")) {
                continue;
            }
            String suffix = k + 2 < words.size() && words.get(k + 1).equals("[")
                ? "[" + words.get(k + 2) + "]" : "";
            total += slots(type, suffix, structs);
        }
        return total;
    }

    /** How many locations a declaration of this type occupies. */
    private static int slots(String type, String arraySuffix, Map<String, Integer> structs) {
        Matcher arraySize = ARRAY_SIZE.matcher(arraySuffix);
        int count = arraySize.matches() ? Math.max(1, Integer.parseInt(arraySize.group(1))) : 1;
        Integer struct = structs.get(type);
        if (struct != null) {
            return struct * count;
        }
        int columns = type.startsWith("mat") && type.length() >= 4 ? type.charAt(3) - '0' : 1;
        Matcher size = ARRAY_SIZE.matcher(arraySuffix);
        return columns * (size.matches() ? Math.max(1, Integer.parseInt(size.group(1))) : 1);
    }

    /**
     * The legacy sampler names this source really declares as `uniform sampler2D`. Names like `tex` and
     * `lightmap` are also common local variable names, so nothing is renamed unless it is declared as a sampler.
     */
    private static Map<String, String> declaredSamplerAliases(List<Token> tokens) {
        Map<String, String> declared = new HashMap<>();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).kind() != Kind.IDENT || !tokens.get(i).text().equals("uniform")) {
                continue;
            }
            boolean sampler = false;
            for (int j = i + 1; j < tokens.size() && !isPunct(tokens.get(j), ";"); j++) {
                Token d = tokens.get(j);
                if (d.kind() != Kind.IDENT || PRECISION.contains(d.text())) {
                    continue;
                }
                if (!sampler) {
                    if (!d.text().equals("sampler2D")) {
                        break;
                    }
                    sampler = true;
                } else if (GBUFFER_SAMPLERS.containsKey(d.text())) {
                    declared.put(d.text(), GBUFFER_SAMPLERS.get(d.text()));
                }
            }
        }
        return declared;
    }

    /**
     * If tokens[i] starts a lookup of the block atlas, `texture2D ( <atlas sampler> ,`, returns the index of that
     * comma; otherwise -1.
     */
    private static int atlasCallComma(List<Token> tokens, int i, Map<String, String> aliases) {
        int[] found = new int[3];
        int count = 0;
        for (int j = i + 1; j < tokens.size() && count < 3; j++) {
            Kind k = tokens.get(j).kind();
            if (k != Kind.SPACE && k != Kind.COMMENT) {
                found[count++] = j;
            }
        }
        if (count < 3 || !isPunct(tokens.get(found[0]), "(") || !isPunct(tokens.get(found[2]), ",")) {
            return -1;
        }
        Token sampler = tokens.get(found[1]);
        boolean atlas = sampler.kind() == Kind.IDENT
            && (sampler.text().equals("Sampler0") || "Sampler0".equals(aliases.get(sampler.text())));
        return atlas ? found[2] : -1;
    }

    /** True when the next token that is not space or a comment is the given punctuation. */
    private static boolean nextIsPunct(List<Token> tokens, int index, String text) {
        for (int j = index + 1; j < tokens.size(); j++) {
            Kind k = tokens.get(j).kind();
            if (k != Kind.SPACE && k != Kind.COMMENT) {
                return isPunct(tokens.get(j), text);
            }
        }
        return false;
    }

    private static final Pattern ATTRIBUTE =
        Pattern.compile("(?m)^([ \\t]*)(?:in|attribute)\\s+((?:lowp|mediump|highp)\\s+)?(\\w+)\\s+([^;{}()]+);");

    /** mc_Entity, at_tangent, mc_midTexCoord, at_midBlock: supplied by the mod for terrain. Value: the vec4 expression. */
    private static final Map<String, String> SUPPLIED = Map.of(
        "mc_Entity", "afterglow_entity()", "at_tangent", "afterglow_quadTangent()", "mc_midTexCoord", "afterglow_quadMidUv()",
        "at_midBlock", "afterglow_quadMidBlock()");

    /**
     * The pack's own vertex inputs have no vertex data behind them. Each becomes a global of the declared type.
     * For terrain, mc_Entity is assigned in the generated main; at_tangent and mc_midTexCoord are too when the
     * layout fetches quads, and otherwise get constants. Everything else reads as zero.
     * packInputs receives {type, name} for each input the generated main must assign. layout is null for a
     * full-screen program, which has no per-vertex data of the pack's (RedHat declares mc_Entity in composite1): its
     * inputs read as zero too, except Iris's core-profile names (vaPosition, ...), which stay an error.
     */
    private static void declareAttributes(List<Token> tokens, VertexLayout layout, List<String[]> packInputs) {
        boolean terrain = layout != null && layout.kind().isTerrain();
        int braces = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                braces++;
            } else if (isPunct(t, "}")) {
                braces--;
            }
            if (braces != 0 || t.kind() != Kind.IDENT || !t.text().equals("in")) {
                continue;
            }
            int end = i + 1;
            while (end < tokens.size() && !isPunct(tokens.get(end), ";") && !isPunct(tokens.get(end), "{")
                    && !isPunct(tokens.get(end), "(") && !isPunct(tokens.get(end), ")")) {
                end++;
            }
            if (end >= tokens.size() || !isPunct(tokens.get(end), ";")) {
                continue;
            }
            StringBuilder original = new StringBuilder();
            for (int j = i; j <= end; j++) {
                original.append(tokens.get(j).text());
            }
            Matcher m = ATTRIBUTE.matcher(original.toString().replaceAll("/\\*.*?\\*/|//[^\\n]*", " "));
            if (!m.find()) {
                continue;
            }
            String type = m.group(3);
            if (layout == null && java.util.Arrays.stream(m.group(4).split(",")).anyMatch(n -> n.trim().startsWith("va"))) {
                continue;
            }
            StringBuilder replacement = new StringBuilder();
            for (String rawName : m.group(4).split(",")) {
                String name = rawName.trim();
                boolean assigned = terrain && SUPPLIED.containsKey(name)
                    && (name.equals("mc_Entity") || layout.quadFetch());
                if (assigned) {
                    // Declared once in the header instead of here: the pack may declare it inside an #ifdef
                    // that is not taken, or in both branches of one.
                    if (packInputs.stream().noneMatch(p -> p[1].equals(name))) {
                        packInputs.add(new String[] {type, name});
                    }
                } else if (terrain && name.equals("at_tangent") && type.equals("vec4")) {
                    replacement.append(type).append(' ').append(name).append(" = ").append(type)
                        .append("(1.0, 0.0, 0.0, 1.0); ");
                } else {
                    replacement.append(type).append(' ').append(name).append(" = ").append(type).append("(0); ");
                }
            }
            tokens.subList(i, end + 1).clear();
            tokens.add(i, new Token(Kind.SPACE, replacement.toString().stripTrailing() + blank(original.toString()).text()));
        }
    }

    /**
     * Turns every sampler2DShadow into sampler2D and returns the names declared with it. uniformNames receives
     * the ones declared as uniforms: those must be shadow maps, which rewriteUniform checks when they are used.
     */
    private static Set<String> lowerComparisonSamplers(List<Token> tokens, Set<String> uniformNames) {
        Set<String> names = new LinkedHashSet<>();
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() != Kind.IDENT || !t.text().equals("sampler2DShadow")) {
                continue;
            }
            tokens.set(i, new Token(Kind.IDENT, "sampler2D"));
            boolean uniform = false;
            for (int j = i - 1; j >= 0; j--) {
                Token p = tokens.get(j);
                if (p.kind() == Kind.SPACE || p.kind() == Kind.COMMENT || (p.kind() == Kind.IDENT && PRECISION.contains(p.text()))) {
                    continue;
                }
                uniform = p.kind() == Kind.IDENT && p.text().equals("uniform");
                break;
            }
            // A uniform declaration may list several names; a parameter or local has one.
            for (int j = i + 1; j < tokens.size(); j++) {
                Token d = tokens.get(j);
                if (d.kind() == Kind.SPACE || d.kind() == Kind.COMMENT) {
                    continue;
                }
                if (d.kind() == Kind.IDENT) {
                    names.add(d.text());
                    if (uniform) {
                        uniformNames.add(d.text());
                    }
                    if (!uniform) {
                        break;
                    }
                } else if (!(uniform && isPunct(d, ","))) {
                    break;
                }
            }
        }
        // A macro that only names a comparison sampler stands for it wherever it is sampled.
        for (Token t : tokens) {
            if (t.kind() == Kind.DIRECTIVE) {
                Matcher alias = SAMPLER_ALIAS.matcher(t.text().strip());
                if (alias.matches() && names.contains(alias.group(2))) {
                    names.add(alias.group(1));
                }
            }
        }
        return names;
    }

    /** The first argument of the call whose name is tokens[i], when it is a single identifier; otherwise null. */
    /**
     * The names of functions defined twice, once with a sampler2DShadow first parameter and once with a sampler2D
     * one (BSL Classic's texture2DShadow): once comparison samplers are ordinary samplers the two would be one
     * function defined twice. The comparison one is renamed here; calls whose first argument is a comparison
     * sampler are sent to it by renameComparisonCalls.
     */
    private static Set<String> splitComparisonOverloads(List<Token> tokens) {
        Map<String, List<Integer>> comparing = new HashMap<>();
        Set<String> plain = new HashSet<>();
        int braces = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                braces++;
            } else if (isPunct(t, "}")) {
                braces--;
            }
            if (braces != 0 || t.kind() != Kind.IDENT || !nextIsPunct(tokens, i, "(")) {
                continue;
            }
            String firstType = null;
            for (int j = i + 1; j < tokens.size(); j++) {
                Token p = tokens.get(j);
                if (p.kind() == Kind.IDENT && !PRECISION.contains(p.text()) && !p.text().equals("in")
                        && !p.text().equals("const")) {
                    firstType = p.text();
                    break;
                }
                if (isPunct(p, ")") || isPunct(p, ",")) {
                    break;
                }
            }
            if ("sampler2DShadow".equals(firstType)) {
                comparing.computeIfAbsent(t.text(), k -> new ArrayList<>()).add(i);
            } else if ("sampler2D".equals(firstType)) {
                plain.add(t.text());
            }
        }
        Set<String> split = new LinkedHashSet<>();
        for (Map.Entry<String, List<Integer>> entry : comparing.entrySet()) {
            if (plain.contains(entry.getKey())) {
                split.add(entry.getKey());
                for (int i : entry.getValue()) {
                    tokens.set(i, new Token(Kind.IDENT, entry.getKey() + COMPARISON_OVERLOAD));
                }
            }
        }
        return split;
    }

    private static final String COMPARISON_OVERLOAD = "_afterglowCompare";

    /** Calls of a split function (see splitComparisonOverloads) whose first argument is a comparison sampler. */
    private static void renameComparisonCalls(List<Token> tokens, Set<String> split, Set<String> comparisonSamplers) {
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.IDENT && split.contains(t.text()) && comparisonSamplers.contains(firstArgumentName(tokens, i))) {
                tokens.set(i, new Token(Kind.IDENT, t.text() + COMPARISON_OVERLOAD));
            }
        }
    }

    private static String firstArgumentName(List<Token> tokens, int i) {
        int[] found = new int[2];
        int count = 0;
        for (int j = i + 1; j < tokens.size() && count < 2; j++) {
            Kind k = tokens.get(j).kind();
            if (k != Kind.SPACE && k != Kind.COMMENT) {
                found[count++] = j;
            }
        }
        if (count < 2 || !isPunct(tokens.get(found[0]), "(") || tokens.get(found[1]).kind() != Kind.IDENT) {
            return null;
        }
        return tokens.get(found[1]).text();
    }

    private static boolean isPunct(Token t, String text) {
        return t.kind() == Kind.PUNCT && t.text().equals(text);
    }

    /** Keeps the line count of removed text. */
    private static Token blank(String removed) {
        return new Token(Kind.SPACE, "\n".repeat((int) removed.chars().filter(c -> c == '\n').count()));
    }

    private static String renameDirective(String text, Map<String, String> renames, Stage stage, Set<Integer> outputs,
                                          Set<String> comparisonSamplers) {
        for (String sampler : comparisonSamplers) {
            for (Map.Entry<String, String> call : COMPARING_CALLS.entrySet()) {
                text = text.replaceAll("\\b" + call.getKey() + "(\\s*\\(\\s*)" + Pattern.quote(sampler) + "\\b",
                    call.getValue() + "$1" + Matcher.quoteReplacement(sampler));
            }
        }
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
                                       Set<String> samplers, Set<String> blockMembers, List<String> unknown,
                                       Set<String> comparisonUniforms, Map<String, Integer> customSlots,
                                       Map<String, String> customMembers, String codeSource, boolean[] readsCode,
                                       Map<String, ImageDirectives.Binding> images, boolean[] packImages,
                                       boolean compute, Set<String> packMacros)
            throws PackException {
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
                // Memory qualifiers (Shrimple: `uniform readonly uimage2D imgLocalBlockMask;`) come before the type; the
                // image's own declaration replaces them.
                if (t.kind() == Kind.IDENT && !PRECISION.contains(t.text()) && !MEMORY_QUALIFIERS.contains(t.text())) {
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
            if (names.stream().anyMatch(images::containsKey)) {
                // The pack's own images and their samplers: in set 1, which the mod binds itself.
                StringBuilder sb = new StringBuilder();
                for (String name : names) {
                    ImageDirectives.Binding binding = images.get(name);
                    if (binding == null) {
                        throw new PackException("sampler type " + type + " is not supported yet (" + name + ")", null, 0);
                    }
                    if (uses.getOrDefault(name, 0) >= 2) {
                        sb.append(binding.layout()).append(" uniform ").append(type).append(' ').append(name).append("; ");
                        packImages[0] = true;
                    }
                }
                tokens.subList(start, end + 1).clear();
                tokens.add(start, new Token(Kind.SPACE, sb.toString().stripTrailing() + blank(original.toString()).text()));
                return;
            }
            boolean anyUsed = names.stream().anyMatch(name -> uses.getOrDefault(name, 0) >= 2);
            if (anyUsed) {
                // Every texture Afterglow can bind is 2D; binding one to another sampler type is undefined. An integer
                // colour buffer is read through usampler2D or isampler2D (Noble, Rethinking Voxels, Shrimple).
                boolean integerBuffers = (type.equals("usampler2D") || type.equals("isampler2D"))
                    // A name Afterglow does not know may be a macro for one (Shrimple: BUFFER_DEFERRED_DATA).
                    && names.stream().allMatch(name -> SamplerNames.resolve(name) >= 0
                        || SamplerNames.resolve(name) == SamplerNames.UNSUPPORTED);
                if (!type.equals("sampler2D") && !integerBuffers) {
                    throw new PackException("sampler type " + type + " is not supported yet (" + String.join(", ", names)
                        + ")", null, 0);
                }
                for (String name : names) {
                    int slot = SamplerNames.resolve(name);
                    if (comparisonUniforms.contains(name) && slot != SamplerNames.SHADOW_DEPTH0 && slot != SamplerNames.SHADOW_DEPTH1) {
                        throw new PackException("sampler type sampler2DShadow is not supported yet (" + name
                            + "): only the shadow map can be compared against", null, 0);
                    }
                }
                if (compute) {
                    // A compute program is bound by the mod, not the game: binding 0 is the uniform block, the
                    // samplers follow in the order they are declared.
                    StringBuilder sb = new StringBuilder();
                    for (String name : names) {
                        if (uses.getOrDefault(name, 0) >= 2 && !samplers.contains(name)) {
                            samplers.add(name);
                            sb.append("layout(set = 0, binding = ").append(samplers.size()).append(") uniform ").append(type)
                                .append(' ').append(name).append("; ");
                        }
                    }
                    tokens.subList(start, end + 1).clear();
                    tokens.add(start, new Token(Kind.SPACE, sb.toString().stripTrailing() + blank(original.toString()).text()));
                    return;
                }
                if (names.size() == 1 && samplers.contains(names.get(0))) {
                    // Two of the pack's names for one texture (tex and gcolor, say) are one declaration here.
                    replacement = "";
                } else {
                    samplers.addAll(names);
                    return;
                }
            } else {
                replacement = "";
            }
        } else {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < names.size(); k++) {
                String name = names.get(k);
                String suffix = suffixes.get(k);
                // A pack may declare a number as another kind than the block holds it as (an int it indexes an
                // array with, say): it reads a global of the declared type, converted.
                boolean converted = suffix.isEmpty() && UniformLayout.STANDARD.has(name) && SCALAR.contains(type)
                    && SCALAR.contains(UniformLayout.STANDARD.glslType(name)) && !type.equals(UniformLayout.STANDARD.glslType(name));
                if (suffix.isEmpty() && UniformLayout.STANDARD.has(name)
                        && (converted || packMacros.contains(name) || UniformLayout.STANDARD.readAsGlobal(name))) {
                    String read = type + "(" + UniformLayout.MEMBER_PREFIX + name + ")";
                    customMembers.put(name, read);
                    sb.append(type).append(' ').append(name).append(" = ").append(read).append("; ");
                    continue;
                }
                if (suffix.isEmpty() && UniformLayout.STANDARD.has(name)) {
                    blockMembers.add(name);
                    continue;
                }
                String swizzle = switch (type) {
                    case "float", "int", "bool" -> ".x";
                    case "vec2" -> ".xy";
                    case "vec3" -> ".xyz";
                    case "vec4" -> "";
                    default -> null;
                };
                if (suffix.isEmpty() && swizzle != null && customSlots.containsKey(name)) {
                    // A global of the declared type, set from the slot: a macro would also replace a local
                    // variable of the same name, which packs do have.
                    String read = type + "(" + UniformLayout.MEMBER_PREFIX + CustomUniforms.MEMBER
                        + customSlots.get(name) + swizzle + ")";
                    customMembers.put(name, read);
                    sb.append(type).append(' ').append(name).append(" = ").append(read).append("; ");
                    continue;
                }
                if (suffix.isEmpty() && type.equals("int") && codeSource != null
                        && (name.equals("entityId") || name.equals("blockEntityId"))) {
                    // Per vertex, not per draw: the game batches entities, so a draw has many.
                    sb.append("int ").append(name).append(" = afterglow_").append(name).append("Of(").append(codeSource).append("); ");
                    readsCode[0] = true;
                    continue;
                }
                if (suffix.isEmpty() && type.equals("int") && name.equals("renderStage")) {
                    // One value for as long as a pipeline is bound: compiled in (see RenderStage).
                    sb.append("const int renderStage = ").append(RenderStage.CONSTANT).append("; ");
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
