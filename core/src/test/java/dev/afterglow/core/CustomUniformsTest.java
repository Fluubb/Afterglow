package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Map;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class CustomUniformsTest {
    /** A frame at the given time of day, camera height and frame time, with the given game values. */
    static FrameState frame(long dayTime, float y, float frameTime, GameValues game) {
        Matrix4f projection = new Matrix4f().perspective(1.2f, 16f / 9f, 0.05f, 256f, true);
        return FrameStates.compute(new FrameInputs(1920, 1080, projection, true, new Matrix4f(), new Vector3f(1, y, 3), 256f,
            dayTime, 0f, 0, 10, frameTime, 5f, 0f, 100f, null, 0, 240, 0.5f, 192f, null, new Matrix4f(), game), null);
    }

    static float value(CustomUniforms uniforms, String name, FrameState state) {
        return uniforms.evaluate(state)[uniforms.slots().get(name) * 4];
    }

    @Test
    void arithmeticComparisonsAndFunctions() {
        CustomUniforms u = CustomUniforms.parse("""
            uniform.float.a=1 + 2 * 3 - 8 / 4
            uniform.float.b=(1 + 2) * -3
            uniform.float.c=if(2 > 1 && !(3 <= 2), 10.5, 20)
            uniform.float.d=clamp(5, 0.0, 1.0) + frac(2.75) + max(1, 7, 3) + abs(-2) + min(4, 9)
            uniform.float.e=if(false, 1, 1 == 2, 2, 1 != 2 || false, 3, 4)
            uniform.float.f=in(3, 1, 2, 3) + in(4, 1, 2, 3) * 10 + between(2, 1, 3) * 100
            uniform.float.g=sin(pi / 2) + pow(2, 3) + 7 % 4 + .5e1
            uniform.int.h=7.9
            uniform.bool.i=3 > 2
            """, Map.of());
        assertTrue(u.warnings().isEmpty(), u.warnings().toString());
        FrameState s = frame(6000, 70f, 0.016f, GameValues.NONE);
        assertEquals(5f, value(u, "a", s));
        assertEquals(-9f, value(u, "b", s));
        assertEquals(10.5f, value(u, "c", s));
        assertEquals(1f + 0.75f + 7f + 2f + 4f, value(u, "d", s));
        assertEquals(3f, value(u, "e", s));
        assertEquals(101f, value(u, "f", s));
        assertEquals(1f + 8f + 3f + 5f, value(u, "g", s), 1e-5f);
        assertEquals(7f, value(u, "h", s));
        assertEquals(1f, value(u, "i", s));
    }

    @Test
    void readsStandardUniformsVariablesEarlierUniformsAndMacros() {
        CustomUniforms u = CustomUniforms.parse("""
            variable.float.high=if(cameraPosition.y >= 113.0, 1, 0)
            uniform.float.isHigh=high
            uniform.float.twice=isHigh * 2 + frameCounter
            uniform.float.desert=if(in(biome, BIOME_DESERT, BIOME_BADLANDS), 1, 0)
            uniform.float.light=eyeBrightness.y / 240.0
            uniform.float.blind=blindness * 2.0
            uniform.float.quality=SHADOW_QUALITY + 1
            uniform.float.snowy=if(in(biome_precipitation, 2), 1, 0)
            """, Map.of("BIOME_DESERT", "5", "BIOME_BADLANDS", "9", "SHADOW_QUALITY", "2"));
        assertTrue(u.warnings().isEmpty(), u.warnings().toString());
        assertFalse(u.slots().containsKey("high"));
        GameValues game = new GameValues(0.25f, 0f, 0f, 0, 9, 0f, 2, 0, 0);
        FrameState up = frame(6000, 120f, 0.016f, game);
        assertEquals(1f, value(u, "isHigh", up));
        assertEquals(12f, value(u, "twice", up));
        assertEquals(1f, value(u, "desert", up));
        assertEquals(1f, value(u, "light", up));
        assertEquals(0.5f, value(u, "blind", up));
        assertEquals(3f, value(u, "quality", up));
        assertEquals(1f, value(u, "snowy", up));
        FrameState down = frame(6000, 60f, 0.016f, GameValues.NONE);
        assertEquals(0f, value(u, "isHigh", down));
        assertEquals(0f, value(u, "desert", down));
    }

    @Test
    void bslsTimeOfDay() {
        CustomUniforms u = CustomUniforms.parse("""
            variable.float.tAmin=frac(sunAngle - 0.033333333)
            variable.float.tAlin=if(tAmin < 0.433333333, tAmin * 1.15384615385, tAmin * 0.882352941176 + 0.117647058824)
            variable.float.hA=if(tAlin > 0.5, 1.0, 0.0)
            variable.float.tAfrc=frac(tAlin * 2.0)
            variable.float.tAfrs=tAfrc * tAfrc * (3.0 - 2.0 * tAfrc)
            variable.float.tAmix=if(hA < 0.5, 0.3, -0.1)
            uniform.float.timeAngle=(tAfrc * (1.0 - tAmix) + tAfrs * tAmix + hA) * 0.5
            uniform.float.shadowFade=clamp(1.0 - (abs(abs(sunAngle - 0.5) - 0.25) - 0.23) * 100.0, 0.0, 1.0)
            uniform.float.timeBrightness=max(sin(timeAngle * 6.28318530718), 0.0)
            """, Map.of());
        assertTrue(u.warnings().isEmpty(), u.warnings().toString());
        FrameState noon = frame(6000, 70f, 0.016f, GameValues.NONE);
        assertEquals(0.25f, value(u, "timeAngle", noon), 0.02f);
        assertEquals(1f, value(u, "timeBrightness", noon), 0.02f);
        assertEquals(1f, value(u, "shadowFade", noon));
        FrameState midnight = frame(18000, 70f, 0.016f, GameValues.NONE);
        assertEquals(0.75f, value(u, "timeAngle", midnight), 0.02f);
        assertEquals(0f, value(u, "timeBrightness", midnight));
    }

    @Test
    void smoothEasesTowardsItsValueAndStartsThere() {
        CustomUniforms u = CustomUniforms.parse("uniform.float.cold=smooth(1, if(cameraPosition.y > 100, 1, 0), 10, 10)\n", Map.of());
        assertEquals(0f, value(u, "cold", frame(6000, 70f, 1f, GameValues.NONE)));
        float first = value(u, "cold", frame(6000, 120f, 1f, GameValues.NONE));
        assertEquals(1f - (float) Math.exp(-0.1), first, 1e-4f);
        float second = value(u, "cold", frame(6000, 120f, 1f, GameValues.NONE));
        assertTrue(second > first && second < 1f);
    }

    @Test
    void vectorsContinuationLinesAndStandardNames() {
        CustomUniforms u = CustomUniforms.parse("""
            uniform.vec3.tint=vec3(0.5, cameraPosition.y, \\
                1 + 1)
            uniform.float.fromTint=tint.z * 2
            uniform.float.framemod8 = frameCounter % 8
            """, Map.of());
        assertTrue(u.warnings().isEmpty(), u.warnings().toString());
        // The standard block already has framemod8: it keeps that value and takes no slot.
        assertFalse(u.slots().containsKey("framemod8"));
        float[] pool = u.evaluate(frame(6000, 70f, 0.016f, GameValues.NONE));
        int tint = u.slots().get("tint") * 4;
        assertArrayEquals(new float[] {0.5f, 70f, 2f}, new float[] {pool[tint], pool[tint + 1], pool[tint + 2]});
        assertEquals(4f, pool[u.slots().get("fromTint") * 4]);
    }

    @Test
    void whatCannotBeReadIsLeftOutWithAWarning() {
        CustomUniforms u = CustomUniforms.parse("""
            uniform.float.a=heldItemId + 1
            uniform.float.b=a * 2
            uniform.float.c=wobble(3)
            uniform.float.d=(1 + 2
            uniform.float.e=1 $ 2
            uniform.vec3.f=1.0
            uniform.float.ok=1
            """, Map.of());
        assertEquals(Map.of("ok", 0), u.slots());
        assertEquals(6, u.warnings().size(), u.warnings().toString());
        assertTrue(u.warnings().get(0).contains("shaders.properties:1") && u.warnings().get(0).contains("heldItemId"), u.warnings().get(0));
        assertTrue(u.warnings().get(2).contains("wobble"), u.warnings().get(2));
    }

    @Test
    void theRewriterReadsACustomUniformFromThePool() throws Exception {
        String source = """
            #version 120
            uniform float timeAngle;
            uniform int count;
            uniform vec3 tint;
            uniform float notProvided;
            void main() {
                float timeAngle = timeAngle * 2.0;
                gl_FragColor = vec4(tint * timeAngle * float(count) + notProvided, 1.0);
            }
            """;
        GlslRewriter.Result r = GlslRewriter.rewrite(source, GlslRewriter.Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS,
            Map.of("timeAngle", 3, "count", 0, "tint", 5));
        assertTrue(r.usesUniformBlock());
        assertEquals(java.util.List.of("notProvided"), r.unknownUniforms());
        assertTrue(r.source().contains("float timeAngle = float(afterglow_u_afterglowCustom3.x);"), r.source());
        assertTrue(r.source().contains("int count = int(afterglow_u_afterglowCustom0.x);"), r.source());
        assertTrue(r.source().contains("vec3 tint = vec3(afterglow_u_afterglowCustom5.xyz);"), r.source());
        assertTrue(r.source().contains("vec4 afterglow_u_afterglowCustom63;"), r.source());
        // A local of the same name as a custom uniform, as BSL has, still compiles.
        try (ShadercValidator validator = new ShadercValidator()) {
            assertEquals(java.util.Optional.empty(), validator.validate(r.source(), GlslRewriter.Stage.FRAGMENT, "custom"));
        }
    }

    @Test
    void aGameValueIsReadThroughAGlobalSoThatThePackMayRedefineItsName() throws Exception {
        // Complementary Reimagined does this with nightVision.
        String source = """
            #version 120
            uniform float nightVision;
            float withSupport = nightVision > 2.0 ? 1.0 : nightVision;
            #define nightVision withSupport
            void main() { gl_FragColor = vec4(nightVision); }
            """;
        GlslRewriter.Result r = GlslRewriter.rewrite(source, GlslRewriter.Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS);
        assertTrue(r.usesUniformBlock());
        assertEquals(java.util.List.of(), r.unknownUniforms());
        assertTrue(r.source().contains("float nightVision = float(afterglow_u_nightVision);"), r.source());
        try (ShadercValidator validator = new ShadercValidator()) {
            assertEquals(java.util.Optional.empty(), validator.validate(r.source(), GlslRewriter.Stage.FRAGMENT, "night"));
        }
    }

    @Test
    void thePoolIsWrittenAfterTheStandardMembers() {
        UniformLayout layout = UniformLayout.STANDARD;
        ByteBuffer buffer = ByteBuffer.allocate(layout.size()).order(ByteOrder.nativeOrder());
        FrameState state = frame(6000, 70f, 0.016f, new GameValues(0.5f, 1f, 0f, 3, 7, 0f, 0, 0, 0));
        layout.write(state, buffer);
        float[] pool = new float[CustomUniforms.SLOTS * 4];
        pool[4 * 2 + 1] = 42f;
        layout.writeCustom(pool, buffer);
        assertEquals(42f, buffer.getFloat(layout.offsetOf("afterglowCustom2") + 4));
        assertEquals(0.5f, buffer.getFloat(layout.offsetOf("blindness")));
        assertEquals(3, buffer.getInt(layout.offsetOf("moonPhase")));
        assertEquals(7, buffer.getInt(layout.offsetOf("biome")));
        assertEquals(layout.offsetOf("afterglowCustom0") + CustomUniforms.SLOTS * 16, layout.size());
    }

    @Test
    void readsOneElementOfAMatrixByColumnAndRow() {
        // UniformLayoutTest.sample(): every matrix is a translation by (7, 8, 9), which is column 3.
        CustomUniforms u = CustomUniforms.parse("""
            uniform.float.x=gbufferModelViewInverse.3.0
            uniform.float.y=gbufferModelView.3.1 + gbufferModelView.3.2
            uniform.float.one=gbufferModelView.0.0
            uniform.float.none=gbufferModelView.0.3
            """, Map.of());
        assertTrue(u.warnings().isEmpty(), u.warnings().toString());
        FrameState s = UniformLayoutTest.sample();
        assertEquals(7f, value(u, "x", s));
        assertEquals(17f, value(u, "y", s));
        assertEquals(1f, value(u, "one", s));
        assertEquals(0f, value(u, "none", s));
    }

    @Test
    void aMatrixElementOutsideTheMatrixIsNotRead() {
        assertNull(UniformLayout.STANDARD.reader("gbufferModelView", "4.0"));
        assertNull(UniformLayout.STANDARD.reader("gbufferModelView", "x"));
        assertNotNull(UniformLayout.STANDARD.reader("gbufferModelView", "3.3"));
    }
}
