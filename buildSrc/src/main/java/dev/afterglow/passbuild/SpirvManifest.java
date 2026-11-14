package dev.afterglow.passbuild;

import static org.lwjgl.util.spvc.Spv.*;
import static org.lwjgl.util.spvc.Spvc.*;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.spvc.SpvcEntryPoint;
import org.lwjgl.util.spvc.SpvcReflectedResource;
import org.lwjgl.util.spvc.SpvcSpecializationConstant;

/**
 * Afterglow's manifest of a native pass, read from its SPIR-V with SPIRV-Cross, so it is the same whichever language
 * the pass was written in. The format is the one core's PassManifest parses.
 */
public final class SpirvManifest {
    private SpirvManifest() {}

    /** The capabilities a device may lack. Every other capability a module declares is one Vulkan 1.2 always has. */
    private static final Map<Integer, String> OPTIONAL_CAPABILITIES = Map.of(
        61, "GroupNonUniform", 62, "GroupNonUniformVote", 63, "GroupNonUniformArithmetic",
        64, "GroupNonUniformBallot", 65, "GroupNonUniformShuffle", 9, "Float16", 22, "Int16",
        4433, "StorageBuffer16BitAccess", 4472, "RayQueryKHR");

    private record Bound(int binding, String name, String kind) {}

    /**
     * The manifest of a compute module, as JSON. label names the pass in errors. "entry" in the manifest is the entry
     * point's name in the module itself, the name a pipeline must be created with.
     */
    public static String write(ByteBuffer spirv, String label) {
        if (spirv.remaining() < 20 || spirv.remaining() % 4 != 0) {
            throw new IllegalStateException(label + ": not a SPIR-V module (" + spirv.remaining() + " bytes)");
        }
        IntBuffer words = MemoryUtil.memAllocInt(spirv.remaining() / 4);
        long context = 0;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            words.put(spirv.duplicate().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()).flip();
            PointerBuffer out = stack.mallocPointer(1);
            PointerBuffer count = stack.mallocPointer(1);
            check(spvc_context_create(out), 0, label);
            context = out.get(0);
            check(spvc_context_parse_spirv(context, words, words.remaining(), out), context, label);
            check(spvc_context_create_compiler(context, SPVC_BACKEND_NONE, out.get(0),
                SPVC_CAPTURE_MODE_TAKE_OWNERSHIP, out), context, label);
            long compiler = out.get(0);

            JsonObject json = new JsonObject();
            check(spvc_compiler_get_entry_points(compiler, out, count), context, label);
            if (count.get(0) != 1) {
                throw new IllegalStateException(label + ": a pass module must have one entry point, this has "
                    + count.get(0));
            }
            json.addProperty("entry", SpvcEntryPoint.create(out.get(0)).nameString());
            JsonArray workgroup = new JsonArray();
            for (int i = 0; i < 3; i++) {
                workgroup.add(spvc_compiler_get_execution_mode_argument_by_index(compiler, SpvExecutionModeLocalSize, i));
            }
            json.add("workgroup", workgroup);

            check(spvc_compiler_create_shader_resources(compiler, out), context, label);
            long resources = out.get(0);
            List<Bound> bound = new ArrayList<>();
            SpvcReflectedResource frameBlock = null;
            for (SpvcReflectedResource r : list(resources, SPVC_RESOURCE_TYPE_UNIFORM_BUFFER, stack)) {
                Bound b = bound(compiler, r, "uniform_buffer", label);
                bound.add(b);
                if (b.binding() == 0) {
                    frameBlock = r;
                }
            }
            for (SpvcReflectedResource r : list(resources, SPVC_RESOURCE_TYPE_SAMPLED_IMAGE, stack)) {
                Bound b = bound(compiler, r, "sampled_texture", label);
                if (spvc_type_get_image_dimension(spvc_compiler_get_type_handle(compiler, r.type_id())) == SpvDimBuffer) {
                    throw unsupported(label, b, "a texel buffer");
                }
                bound.add(b);
            }
            for (SpvcReflectedResource r : list(resources, SPVC_RESOURCE_TYPE_STORAGE_IMAGE, stack)) {
                Bound b = bound(compiler, r, "storage_image", label);
                if (spvc_type_get_image_dimension(spvc_compiler_get_type_handle(compiler, r.type_id())) == SpvDimBuffer) {
                    throw unsupported(label, b, "a texel buffer");
                }
                bound.add(b);
            }
            for (SpvcReflectedResource r : list(resources, SPVC_RESOURCE_TYPE_STORAGE_BUFFER, stack)) {
                bound.add(bound(compiler, r, "storage_buffer", label));
            }
            Map<Integer, String> others = new TreeMap<>(Map.of(
                SPVC_RESOURCE_TYPE_SEPARATE_IMAGE, "a texture without its sampler",
                SPVC_RESOURCE_TYPE_SEPARATE_SAMPLERS, "a sampler without its texture",
                SPVC_RESOURCE_TYPE_SUBPASS_INPUT, "a subpass input",
                SPVC_RESOURCE_TYPE_ACCELERATION_STRUCTURE, "an acceleration structure"));
            for (Map.Entry<Integer, String> other : others.entrySet()) {
                for (SpvcReflectedResource r : list(resources, other.getKey(), stack)) {
                    throw unsupported(label, bound(compiler, r, "", label), other.getValue());
                }
            }
            bound.sort(Comparator.comparingInt(Bound::binding));
            JsonArray bindings = new JsonArray();
            for (int i = 0; i < bound.size(); i++) {
                Bound b = bound.get(i);
                if (i > 0 && bound.get(i - 1).binding() == b.binding()) {
                    throw new IllegalStateException(label + ": binding " + b.binding() + " is used twice, by "
                        + bound.get(i - 1).name() + " and " + b.name());
                }
                JsonObject o = new JsonObject();
                o.addProperty("binding", b.binding());
                o.addProperty("name", b.binding() == 0 ? "frame" : b.name());
                o.addProperty("kind", b.kind());
                bindings.add(o);
            }
            json.add("bindings", bindings);

            check(spvc_compiler_get_specialization_constants(compiler, out, count), context, label);
            JsonArray constants = new JsonArray();
            if (count.get(0) > 0) {
                List<JsonObject> read = new ArrayList<>();
                for (SpvcSpecializationConstant c : SpvcSpecializationConstant.create(out.get(0), (int) count.get(0))) {
                    String name = spvc_compiler_get_name(compiler, c.id());
                    if (name == null || name.isEmpty()) {
                        throw new IllegalStateException(label + ": constant " + c.constant_id() + " has no name");
                    }
                    JsonObject o = new JsonObject();
                    o.addProperty("id", c.constant_id());
                    o.addProperty("name", name);
                    o.addProperty("default", spvc_constant_get_scalar_i32(
                        spvc_compiler_get_constant_handle(compiler, c.id()), 0, 0));
                    read.add(o);
                }
                read.sort(Comparator.comparingInt(o -> o.get("id").getAsInt()));
                read.forEach(constants::add);
            }
            json.add("constants", constants);

            long pushSize = 0;
            for (SpvcReflectedResource r : list(resources, SPVC_RESOURCE_TYPE_PUSH_CONSTANT, stack)) {
                check(spvc_compiler_get_declared_struct_size(compiler,
                    spvc_compiler_get_type_handle(compiler, r.base_type_id()), count), context, label);
                pushSize = count.get(0);
            }
            json.addProperty("pushConstantSize", pushSize);

            check(spvc_compiler_get_declared_capabilities(compiler, out, count), context, label);
            List<String> capabilities = new ArrayList<>();
            if (count.get(0) > 0) {
                IntBuffer declared = MemoryUtil.memIntBuffer(out.get(0), (int) count.get(0));
                for (int i = 0; i < declared.remaining(); i++) {
                    String name = OPTIONAL_CAPABILITIES.get(declared.get(i));
                    if (name != null && !capabilities.contains(name)) {
                        capabilities.add(name);
                    }
                }
            }
            capabilities.sort(Comparator.naturalOrder());
            JsonArray caps = new JsonArray();
            capabilities.forEach(caps::add);
            json.add("capabilities", caps);

            JsonArray frame = new JsonArray();
            if (frameBlock != null) {
                long type = spvc_compiler_get_type_handle(compiler, frameBlock.base_type_id());
                IntBuffer offset = stack.mallocInt(1);
                for (int i = 0; i < spvc_type_get_num_member_types(type); i++) {
                    check(spvc_compiler_type_struct_member_offset(compiler, type, i, offset), context, label);
                    check(spvc_compiler_get_declared_struct_member_size(compiler, type, i, count), context, label);
                    JsonObject o = new JsonObject();
                    o.addProperty("name", spvc_compiler_get_member_name(compiler, frameBlock.base_type_id(), i));
                    o.addProperty("offset", offset.get(0));
                    o.addProperty("size", count.get(0));
                    frame.add(o);
                }
            }
            json.add("frame", frame);
            return new GsonBuilder().setPrettyPrinting().create().toJson(json) + "\n";
        } finally {
            if (context != 0) {
                spvc_context_destroy(context);
            }
            MemoryUtil.memFree(words);
        }
    }

    private static List<SpvcReflectedResource> list(long resources, int type, MemoryStack stack) {
        PointerBuffer list = stack.mallocPointer(1);
        PointerBuffer count = stack.mallocPointer(1);
        if (spvc_resources_get_resource_list_for_type(resources, type, list, count) != 0 || count.get(0) == 0) {
            return List.of();
        }
        List<SpvcReflectedResource> found = new ArrayList<>();
        SpvcReflectedResource.create(list.get(0), (int) count.get(0)).forEach(found::add);
        return found;
    }

    private static Bound bound(long compiler, SpvcReflectedResource r, String kind, String label) {
        int binding = spvc_compiler_get_decoration(compiler, r.id(), SpvDecorationBinding);
        String name = spvc_compiler_get_name(compiler, r.id());
        if (name == null || name.isEmpty()) {
            name = r.nameString();
        }
        int set = spvc_compiler_get_decoration(compiler, r.id(), SpvDecorationDescriptorSet);
        if (set != 0) {
            throw new IllegalStateException(label + ": binding " + binding + " (" + name + ") is in set " + set
                + "; a pass binds everything in set 0");
        }
        return new Bound(binding, name, kind);
    }

    private static IllegalStateException unsupported(String label, Bound b, String what) {
        return new IllegalStateException(label + ": binding " + b.binding() + " (" + b.name() + ") is " + what
            + ", which a native pass cannot bind");
    }

    private static void check(int result, long context, String label) {
        if (result != 0) {
            String why = context == 0 ? null : spvc_context_get_last_error_string(context);
            throw new IllegalStateException(label + ": SPIRV-Cross could not read the module"
                + (why == null || why.isEmpty() ? " (error " + result + ")" : ": " + why));
        }
    }
}
