package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ShadowSamplerRewriteTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static GlslRewriter.Result fragment(String source) throws PackException {
        return GlslRewriter.rewrite(source, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS);
    }

    static void assertCompiles(String source) {
        assertEquals(java.util.Optional.empty(), validator.validate(source, Stage.FRAGMENT, "test"));
        // And with linear filtering switched on, as the compiler does for shadowHardwareFiltering.
        assertEquals(java.util.Optional.empty(),
            validator.validate(PackCompiler.withDefines(source, "#define AFTERGLOW_SHADOW_LINEAR\n"), Stage.FRAGMENT, "test"));
    }

    @Test
    void namesResolve() {
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("shadowtex0"));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("shadow"));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("watershadow"));
        assertEquals(SamplerNames.SHADOW_DEPTH1, SamplerNames.resolve("shadowtex1"));
        assertEquals(SamplerNames.SHADOW_COLOR0, SamplerNames.resolve("shadowcolor0"));
        assertEquals(SamplerNames.SHADOW_COLOR0, SamplerNames.resolve("shadowcolor"));
        assertEquals(SamplerNames.SHADOW_COLOR1, SamplerNames.resolve("shadowcolor1"));
        assertTrue(SamplerNames.isShadow(SamplerNames.SHADOW_COLOR1));
        assertFalse(SamplerNames.isShadow(SamplerNames.NOISE));
        assertFalse(SamplerNames.isShadow(3));
        // OptiFine: with watershadow present, shadow is the map without translucents.
        assertEquals(SamplerNames.SHADOW_DEPTH1, SamplerNames.resolve("shadow", List.of("watershadow", "shadow")));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("shadow", List.of("shadow")));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("watershadow", List.of("watershadow", "shadow")));
    }

    @Test
    void shadow2DOnAShadowSamplerCompiles() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2DShadow shadowtex1;
            varying vec2 texcoord;
            void main() {
                gl_FragColor = vec4(shadow2D(shadowtex1, vec3(texcoord, 0.5)).x);
            }
            """);
        assertEquals(List.of("shadowtex1"), r.samplers());
        assertFalse(r.source().contains("sampler2DShadow"), r.source());
        assertTrue(r.source().contains("afterglow_shadow2D(shadowtex1"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void modernTextureCallsCompareToo() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex0;
            in vec2 texcoord;
            void main() {
                float a = texture(shadowtex0, vec3(texcoord, 0.5));
                float b = textureLod(shadowtex0, vec3(texcoord, 0.5), 0.0);
                gl_FragColor = vec4(a + b);
            }
            """);
        assertTrue(r.source().contains("afterglow_shadowCompare(shadowtex0, vec3(texcoord, 0.5))"), r.source());
        assertTrue(r.source().contains("afterglow_shadowCompareLod(shadowtex0, vec3(texcoord, 0.5), 0.0)"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void aShadowSamplerPassedToAPackFunctionCompiles() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex1;
            in vec2 texcoord;
            float lit(sampler2DShadow map, vec3 p) {
                return texture(map, p);
            }
            void main() {
                gl_FragColor = vec4(lit(shadowtex1, vec3(texcoord, 0.5)));
            }
            """);
        assertFalse(r.source().contains("sampler2DShadow"), r.source());
        assertTrue(r.source().contains("afterglow_shadowCompare(map, p)"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void texelFetchAndTextureSizeAreLeftAlone() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex0;
            void main() {
                vec2 size = vec2(textureSize(shadowtex0, 0));
                gl_FragColor = vec4(texelFetch(shadowtex0, ivec2(size * 0.5), 0).x);
            }
            """);
        assertTrue(r.source().contains("textureSize(shadowtex0, 0)"), r.source());
        assertTrue(r.source().contains("texelFetch(shadowtex0,"), r.source());
        assertFalse(r.source().contains("afterglow_shadowCompare("), r.source());
        assertCompiles(r.source());
    }

    @Test
    void aPlainSamplerOnTheSameMapIsNotCompared() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2D shadowtex0;
            varying vec2 texcoord;
            void main() {
                gl_FragColor = texture2D(shadowtex0, texcoord);
            }
            """);
        assertTrue(r.source().contains("texture(shadowtex0, texcoord)"), r.source());
        assertFalse(r.source().contains("afterglow_shadow"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void macrosThatSampleTheMapAreRewritten() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex1;
            in vec2 texcoord;
            #define LIT(p) texture(shadowtex1, p)
            void main() {
                gl_FragColor = vec4(LIT(vec3(texcoord, 0.5)));
            }
            """);
        assertTrue(r.source().contains("#define LIT(p) afterglow_shadowCompare(shadowtex1, p)"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void lookupsOutsideTheMapAreClampedToItsEdge() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2DShadow shadowtex1;
            void main() {
                gl_FragColor = shadow2D(shadowtex1, vec3(7.0, -3.0, 0.5));
            }
            """);
        // texelFetch out of bounds is undefined: every tap goes through the clamping helper.
        String helper = r.source().substring(0, r.source().indexOf("#line 1"));
        assertTrue(helper.contains("clamp(p, ivec2(0), hi)"), helper);
        int fetches = helper.split("texelFetch\\(", -1).length - 1;
        assertEquals(1, fetches, "only the clamping tap may call texelFetch:\n" + helper);
    }

    @Test
    void aComparisonSamplerThatIsNotAShadowMapIsStillRefused() {
        PackException e = assertThrows(PackException.class, () -> fragment("""
            #version 130
            uniform sampler2DShadow mystery;
            void main() {
                gl_FragColor = shadow2D(mystery, vec3(0.5));
            }
            """));
        assertTrue(e.getMessage().contains("sampler2DShadow") && e.getMessage().contains("mystery"), e.getMessage());
    }

    @Test
    void anUnusedComparisonSamplerIsDroppedSilently() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2DShadow mystery;
            void main() {
                gl_FragColor = vec4(1.0);
            }
            """);
        assertTrue(r.samplers().isEmpty());
        assertFalse(r.source().contains("mystery"), r.source());
    }

    @Test
    void aParameterNameSharedWithAnOrdinarySamplerStillCompiles() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex1;
            uniform sampler2D colortex1;
            in vec2 texcoord;
            float lit(sampler2DShadow s, vec3 p) {
                return texture(s, p);
            }
            vec4 colour(sampler2D s, vec2 uv) {
                return texture(s, uv) + textureLod(s, uv, 0.0);
            }
            void main() {
                gl_FragColor = colour(colortex1, texcoord) * lit(shadowtex1, vec3(texcoord, 0.5));
            }
            """);
        assertCompiles(r.source());
    }

    @Test
    void aMacroThatNamesTheShadowMapIsComparedThroughToo() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex1;
            in vec2 texcoord;
            #define SHADOW_MAP shadowtex1
            void main() {
                gl_FragColor = vec4(texture(SHADOW_MAP, vec3(texcoord, 0.5)));
            }
            """);
        assertTrue(r.source().contains("afterglow_shadowCompare(SHADOW_MAP, vec3(texcoord, 0.5))"), r.source());
        assertCompiles(r.source());
    }
}
