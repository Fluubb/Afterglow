package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CustomUniformsLiveTest {
    static final String PROPERTIES = """
        uniform.float.agFog = FOG_DENSITY * 2.0
        uniform.vec3.agSun = vec3(SUN_R, 0.5, SUN_R)
        uniform.float.agFixed = OTHER
        """;
    static final Map<String, String> MACROS = Map.of("FOG_DENSITY", "1.0", "SUN_R", "1.0", "OTHER", "3.0");

    static FrameState state() {
        return CustomUniformsTest.frame(6000, 70f, 0.016f, GameValues.NONE);
    }

    @Test
    void liveOptionsAreReadAtEvaluateTime() {
        CustomUniforms uniforms = CustomUniforms.parse(PROPERTIES, MACROS, List.of("FOG_DENSITY", "SUN_R"));
        assertEquals(List.of("FOG_DENSITY", "SUN_R"), uniforms.liveNames());
        float[] pool = uniforms.evaluate(state(), new double[] {0.25, 2.0});
        int fog = uniforms.slots().get("agFog") * 4;
        int sun = uniforms.slots().get("agSun") * 4;
        int fixed = uniforms.slots().get("agFixed") * 4;
        assertEquals(0.5f, pool[fog]);
        assertEquals(2.0f, pool[sun]);
        assertEquals(0.5f, pool[sun + 1]);
        assertEquals(2.0f, pool[sun + 2]);
        assertEquals(3.0f, pool[fixed]);
    }

    @Test
    void oneArgumentEvaluateUsesTheMacroValues() {
        CustomUniforms uniforms = CustomUniforms.parse(PROPERTIES, MACROS, List.of("FOG_DENSITY", "SUN_R"));
        float[] pool = uniforms.evaluate(state());
        assertEquals(2.0f, pool[uniforms.slots().get("agFog") * 4]);
    }

    @Test
    void withoutLiveNamesNothingChanges() {
        CustomUniforms uniforms = CustomUniforms.parse(PROPERTIES, MACROS);
        assertEquals(List.of(), uniforms.liveNames());
        assertEquals(2.0f, uniforms.evaluate(state())[uniforms.slots().get("agFog") * 4]);
    }
}
