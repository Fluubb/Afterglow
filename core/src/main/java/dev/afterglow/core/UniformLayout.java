package dev.afterglow.core;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import org.joml.Matrix4fc;
import org.joml.Vector2ic;
import org.joml.Vector3fc;

public final class UniformLayout {
    public static final String BLOCK_NAME = "AfterglowUniforms";
    public static final String MEMBER_PREFIX = "afterglow_u_";

    private enum Type {
        FLOAT("float", 4, 4), INT("int", 4, 4), VEC2("vec2", 8, 8), IVEC2("ivec2", 8, 8), IVEC3("ivec3", 12, 16), VEC3("vec3", 12, 16),
        VEC4("vec4", 16, 16), MAT4("mat4", 64, 16);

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
    private final Set<String> globals = new HashSet<>();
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
        // Slice 11: what the game knows about the player and the place they are in.
        // Read through a global of the pack's own, not a macro: packs redefine some of these names themselves.
        addGlobal("blindness", Type.FLOAT, state -> state.game().blindness());
        addGlobal("nightVision", Type.FLOAT, state -> state.game().nightVision());
        addGlobal("darknessFactor", Type.FLOAT, state -> state.game().darknessFactor());
        addGlobal("moonPhase", Type.INT, state -> state.game().moonPhase());
        addGlobal("biome", Type.INT, state -> state.game().biome());
        addGlobal("temperature", Type.FLOAT, state -> state.game().temperature());
        addGlobal("biome_precipitation", Type.INT, state -> state.game().precipitation());
        // Slice 28: the camera as a whole block and the fraction of one, as Iris gives them; packs that keep a volume
        // of voxels around the camera place it with these.
        add("cameraPositionInt", Type.IVEC3, state -> wholeBlock(state.cameraPosition()));
        add("previousCameraPositionInt", Type.IVEC3, state -> wholeBlock(state.previousCameraPosition()));
        add("cameraPositionFract", Type.VEC3, state -> fraction(state.cameraPosition()));
        add("previousCameraPositionFract", Type.VEC3, state -> fraction(state.previousCameraPosition()));
        // Slice 29: the block atlas's size, for packs that find a block's texture in it themselves.
        add("atlasSize", Type.IVEC2, state -> new org.joml.Vector2i(state.game().atlasWidth(), state.game().atlasHeight()));
        // TAAU (S2.4): this frame's offset in render pixels. It fills the gap before the custom pool.
        add("afterglowJitter", Type.VEC2, FrameState::afterglowJitter);
        // The light of what the player holds in each hand, as Iris gives it.
        addGlobal("heldBlockLightValue", Type.INT, state -> state.game().heldLight());
        addGlobal("heldBlockLightValue2", Type.INT, state -> state.game().heldLight2());
        addGlobal("thunderStrength", Type.FLOAT, state -> state.game().thunderStrength());
        // The game's clock in smooth seconds, for clouds and anything else that moves with the world's time.
        add("afterglowWorldSeconds", Type.FLOAT, state -> (float) state.afterglowWorldSeconds());
        // Which block the player holds in each hand, as the pack's block id: the built-in pack colours held light by it.
        addGlobal("afterglowHeldBlockId", Type.INT, state -> state.game().heldBlockId());
        addGlobal("afterglowHeldBlockId2", Type.INT, state -> state.game().heldBlockId2());
        // The pack's custom uniforms, one vec4 each: written by writeCustom, not from the frame state.
        for (int slot = 0; slot < CustomUniforms.SLOTS; slot++) {
            add(CustomUniforms.MEMBER + slot, Type.VEC4, state -> null);
        }
    }

    private static org.joml.Vector3i wholeBlock(Vector3fc position) {
        return new org.joml.Vector3i((int) Math.floor(position.x()), (int) Math.floor(position.y()), (int) Math.floor(position.z()));
    }

    private static Vector3fc fraction(Vector3fc position) {
        return new org.joml.Vector3f(position.x() - (float) Math.floor(position.x()), position.y() - (float) Math.floor(position.y()),
            position.z() - (float) Math.floor(position.z()));
    }

    private void addGlobal(String name, Type type, Function<FrameState, Object> value) {
        add(name, type, value);
        globals.add(name);
    }

    /**
     * True for a member a program reads through a global variable of its own set from the block, where the others
     * are read through a macro: a pack may then define a macro of the same name after its declaration.
     */
    public boolean readAsGlobal(String name) {
        return globals.contains(name);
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

    /** The GLSL type the block holds a member as. */
    public String glslType(String name) {
        return byName.get(name).type().glsl;
    }

    /**
     * Reads one number of a member from a frame state: the member itself when it is a float or an int, the
     * named component (x, y, z or r, g, b) of a vector, or one element of a matrix (column.row). Null when there
     * is no such number.
     */
    public ToDoubleFunction<FrameState> reader(String name, String component) {
        Field field = byName.get(name);
        if (field == null) {
            return null;
        }
        int index = component.length() != 1 ? -1
            : "xyz".indexOf(component) >= 0 ? "xyz".indexOf(component) : "rgb".indexOf(component);
        switch (field.type()) {
            case FLOAT, INT:
                return component.isEmpty() ? state -> ((Number) field.value().apply(state)).doubleValue() : null;
            case IVEC2:
                return index < 0 || index > 1 ? null : state -> {
                    Vector2ic v = (Vector2ic) field.value().apply(state);
                    return index == 0 ? v.x() : v.y();
                };
            case VEC3:
                return index < 0 ? null : state -> ((Vector3fc) field.value().apply(state)).get(index);
            case MAT4:
                // gbufferModelView.2.0: column 2, row 0, as OptiFine and Iris number a matrix's elements.
                if (!component.matches("[0-3]\\.[0-3]")) {
                    return null;
                }
                int column = component.charAt(0) - '0';
                int row = component.charAt(2) - '0';
                return state -> ((Matrix4fc) field.value().apply(state)).get(column, row);
            default:
                return null;
        }
    }

    /** Writes the pool of custom uniforms: four floats for each slot, as CustomUniforms.evaluate returns them. */
    public void writeCustom(float[] pool, ByteBuffer buffer) {
        int offset = offsetOf(CustomUniforms.MEMBER + 0);
        for (int i = 0; i < pool.length; i++) {
            buffer.putFloat(offset + i * 4, pool[i]);
        }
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

    /** Overwrites viewWidth, viewHeight and aspectRatio in a block write() filled: for a program drawn at another size. */
    public void writeViewSize(ByteBuffer buffer, float width, float height) {
        buffer.putFloat(offsetOf("viewWidth"), width);
        buffer.putFloat(offsetOf("viewHeight"), height);
        buffer.putFloat(offsetOf("aspectRatio"), width / height);
    }

    /** Writes with absolute puts starting at offset 0. The buffer's position is not changed. */
    public void write(FrameState state, ByteBuffer buffer) {
        for (Field f : fields) {
            Object value = f.value().apply(state);
            if (value == null) {
                continue;
            }
            switch (f.type()) {
                case FLOAT -> buffer.putFloat(f.offset(), ((Number) value).floatValue());
                case INT -> buffer.putInt(f.offset(), ((Number) value).intValue());
                case IVEC2 -> {
                    Vector2ic v = (Vector2ic) value;
                    buffer.putInt(f.offset(), v.x());
                    buffer.putInt(f.offset() + 4, v.y());
                }
                case VEC2 -> {
                    org.joml.Vector2fc v = (org.joml.Vector2fc) value;
                    buffer.putFloat(f.offset(), v.x());
                    buffer.putFloat(f.offset() + 4, v.y());
                }
                case IVEC3 -> {
                    org.joml.Vector3ic v = (org.joml.Vector3ic) value;
                    buffer.putInt(f.offset(), v.x());
                    buffer.putInt(f.offset() + 4, v.y());
                    buffer.putInt(f.offset() + 8, v.z());
                }
                case VEC3 -> {
                    Vector3fc v = (Vector3fc) value;
                    buffer.putFloat(f.offset(), v.x());
                    buffer.putFloat(f.offset() + 4, v.y());
                    buffer.putFloat(f.offset() + 8, v.z());
                }
                case VEC4 -> throw new IllegalStateException(f.name() + " is not written from the frame state");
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
