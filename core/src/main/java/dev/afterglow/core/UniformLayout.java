package dev.afterglow.core;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.joml.Matrix4fc;
import org.joml.Vector2ic;
import org.joml.Vector3fc;

public final class UniformLayout {
    public static final String BLOCK_NAME = "AfterglowUniforms";
    public static final String MEMBER_PREFIX = "afterglow_u_";

    private enum Type {
        FLOAT("float", 4, 4), INT("int", 4, 4), IVEC2("ivec2", 8, 8), VEC3("vec3", 12, 16), MAT4("mat4", 64, 16);

        final String glsl;
        final int size;
        final int align;

        Type(String glsl, int size, int align) {
            this.glsl = glsl;
            this.size = size;
            this.align = align;
        }
    }

    private record Field(String name, Type type, int offset, Function<FrameState, Object> value) {}

    public static final UniformLayout STANDARD = new UniformLayout();

    private final List<Field> fields = new ArrayList<>();
    /** Reused by write(); the layout is only written from the render thread. */
    private final float[] scratch = new float[16];

    float[] scratch() {
        return scratch;
    }
    private final Map<String, Field> byName = new LinkedHashMap<>();
    private int cursor;

    private UniformLayout() {
        add("viewWidth", Type.FLOAT, FrameState::viewWidth);
        add("viewHeight", Type.FLOAT, FrameState::viewHeight);
        add("aspectRatio", Type.FLOAT, FrameState::aspectRatio);
        add("near", Type.FLOAT, FrameState::near);
        add("far", Type.FLOAT, FrameState::far);
        add("frameCounter", Type.INT, FrameState::frameCounter);
        add("frameTime", Type.FLOAT, FrameState::frameTime);
        add("frameTimeCounter", Type.FLOAT, FrameState::frameTimeCounter);
        add("worldTime", Type.INT, FrameState::worldTime);
        add("worldDay", Type.INT, FrameState::worldDay);
        add("rainStrength", Type.FLOAT, FrameState::rainStrength);
        add("wetness", Type.FLOAT, FrameState::wetness);
        add("isEyeInWater", Type.INT, FrameState::isEyeInWater);
        add("eyeAltitude", Type.FLOAT, FrameState::eyeAltitude);
        add("sunAngle", Type.FLOAT, FrameState::sunAngle);
        add("cameraPosition", Type.VEC3, FrameState::cameraPosition);
        add("previousCameraPosition", Type.VEC3, FrameState::previousCameraPosition);
        add("sunPosition", Type.VEC3, FrameState::sunPosition);
        add("moonPosition", Type.VEC3, FrameState::moonPosition);
        add("shadowLightPosition", Type.VEC3, FrameState::shadowLightPosition);
        add("upPosition", Type.VEC3, FrameState::upPosition);
        add("fogColor", Type.VEC3, FrameState::fogColor);
        add("skyColor", Type.VEC3, FrameState::skyColor);
        add("gbufferModelView", Type.MAT4, FrameState::gbufferModelView);
        add("gbufferModelViewInverse", Type.MAT4, FrameState::gbufferModelViewInverse);
        add("gbufferPreviousModelView", Type.MAT4, FrameState::gbufferPreviousModelView);
        add("gbufferProjection", Type.MAT4, FrameState::gbufferProjection);
        add("gbufferProjectionInverse", Type.MAT4, FrameState::gbufferProjectionInverse);
        add("gbufferPreviousProjection", Type.MAT4, FrameState::gbufferPreviousProjection);
        // Slice 5. Appended, so no earlier member moves.
        add("fogStart", Type.FLOAT, FrameState::fogStart);
        add("fogEnd", Type.FLOAT, FrameState::fogEnd);
        // The fixed-function default: the game has no exponential fog density to report.
        add("fogDensity", Type.FLOAT, state -> 1f);
        add("fogScale", Type.FLOAT, FrameState::fogScale);
        add("screenBrightness", Type.FLOAT, FrameState::screenBrightness);
        add("cloudHeight", Type.FLOAT, FrameState::cloudHeight);
        add("rainFactor", Type.FLOAT, FrameState::rainFactor);
        add("eyeBrightnessM", Type.FLOAT, FrameState::eyeBrightnessM);
        add("eyeBrightnessM2", Type.FLOAT, FrameState::eyeBrightnessM2);
        add("isEyeInCave", Type.FLOAT, FrameState::isEyeInCave);
        add("frameTimeSmooth", Type.FLOAT, FrameState::frameTimeSmooth);
        add("framemod2", Type.FLOAT, state -> (float) (state.frameCounter() % 2));
        add("framemod4", Type.FLOAT, state -> (float) (state.frameCounter() % 4));
        add("framemod8", Type.FLOAT, state -> (float) (state.frameCounter() % 8));
        add("framemod600", Type.FLOAT, state -> (float) (state.frameCounter() % 600));
        add("eyeBrightness", Type.IVEC2, FrameState::eyeBrightness);
        add("eyeBrightnessSmooth", Type.IVEC2, FrameState::eyeBrightnessSmooth);
        // Slice 7. Appended, so no earlier member moves.
        add("shadowModelView", Type.MAT4, FrameState::shadowModelView);
        add("shadowModelViewInverse", Type.MAT4, FrameState::shadowModelViewInverse);
        add("shadowProjection", Type.MAT4, FrameState::shadowProjection);
        add("shadowProjectionInverse", Type.MAT4, FrameState::shadowProjectionInverse);
        // Not pack uniforms: what the rewriter converts gl_FragCoord.z with in geometry programs.
        add("afterglowDepthScale", Type.FLOAT, FrameState::afterglowDepthScale);
        add("afterglowDepthOffset", Type.FLOAT, FrameState::afterglowDepthOffset);
        // What the rewriter converts a clip z the pack assigns itself with. Appended, in the block's padding.
        add("afterglowClipScale", Type.FLOAT, FrameState::afterglowClipScale);
        add("afterglowClipOffset", Type.FLOAT, FrameState::afterglowClipOffset);
        // What moves the view bobbing from the game's projection into gl_ModelViewMatrix in geometry programs.
        add("afterglowViewBob", Type.MAT4, FrameState::afterglowViewBob);
        add("afterglowViewBobInverse", Type.MAT4, FrameState::afterglowViewBobInverse);
    }

    private void add(String name, Type type, Function<FrameState, Object> value) {
        int offset = (cursor + type.align - 1) / type.align * type.align;
        Field field = new Field(name, type, offset, value);
        fields.add(field);
        byName.put(name, field);
        cursor = offset + type.size;
    }

    public int size() {
        return (cursor + 15) / 16 * 16;
    }

    public boolean has(String name) {
        return byName.containsKey(name);
    }

    public int offsetOf(String name) {
        return byName.get(name).offset();
    }

    public String glslBlock() {
        StringBuilder sb = new StringBuilder("layout(std140) uniform " + BLOCK_NAME + " {\n");
        for (Field f : fields) {
            sb.append("    ").append(f.type().glsl).append(' ').append(MEMBER_PREFIX).append(f.name()).append(";\n");
        }
        return sb.append("};\n").toString();
    }

    /** Writes with absolute puts starting at offset 0. The buffer's position is not changed. */
    public void write(FrameState state, ByteBuffer buffer) {
        for (Field f : fields) {
            Object value = f.value().apply(state);
            switch (f.type()) {
                case FLOAT -> buffer.putFloat(f.offset(), ((Number) value).floatValue());
                case INT -> buffer.putInt(f.offset(), ((Number) value).intValue());
                case IVEC2 -> {
                    Vector2ic v = (Vector2ic) value;
                    buffer.putInt(f.offset(), v.x());
                    buffer.putInt(f.offset() + 4, v.y());
                }
                case VEC3 -> {
                    Vector3fc v = (Vector3fc) value;
                    buffer.putFloat(f.offset(), v.x());
                    buffer.putFloat(f.offset() + 4, v.y());
                    buffer.putFloat(f.offset() + 8, v.z());
                }
                case MAT4 -> {
                    // Element by element: JOML's ByteBuffer path writes through Unsafe and crashes on heap buffers.
                    float[] m = ((Matrix4fc) value).get(scratch);
                    for (int i = 0; i < 16; i++) {
                        buffer.putFloat(f.offset() + i * 4, m[i]);
                    }
                }
            }
        }
    }
}
