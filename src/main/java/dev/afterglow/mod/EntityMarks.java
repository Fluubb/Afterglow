package dev.afterglow.mod;

import dev.afterglow.core.EntityIds;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Marks the vertices of entities and block entities with a code packs read as entityId and blockEntityId (see
 * EntityIds), and remembers which of the game's draws are a block entity's.
 *
 * The game does not draw an entity when it meets it: each renderer submits models to a collector, the
 * submissions are sorted by render type, and one draw may hold many entities. So the code is put into the
 * spare bits of the light value a submission carries, while its renderer runs, and reaches every vertex with it;
 * and a draw is a block entity's when the submission that started it was. Everything here is the render thread's.
 */
public final class EntityMarks {
    /** In a packed light value: the high byte of each of its two 16-bit halves. */
    private static final int CODE_BITS = 0xFF00FF00;
    /** The block entity flag, bit 15 of the code, where it lands in a packed light value. */
    private static final int BLOCK_ENTITY_BIT = 0x80000000;

    private static EntityIds ids;
    private static final Map<EntityType<?>, Integer> entityBits = new IdentityHashMap<>();

    /** The marks of the renderers now running, innermost last: a spawner's renderer runs an entity's inside its own. */
    private static final int[] stack = new int[16];
    private static int depth;
    /** What is put into the light value of a submission made now; 0 leaves it alone. */
    private static int current;

    /** True while the vertices of a block entity's submission are being built. */
    public static boolean building;
    /** True while a block entity's draw is being issued. */
    public static boolean drawing;
    private static final Set<PreparedRenderType> blockEntityDraws = Collections.newSetFromMap(new IdentityHashMap<>());

    private EntityMarks() {}

    /** Called before the level is drawn. table is the running pack's, or null when no pack is drawing geometry. */
    static void beginFrame(EntityIds table) {
        if (table != ids) {
            ids = table;
            entityBits.clear();
        }
        depth = 0;
        current = 0;
        building = false;
        drawing = false;
        blockEntityDraws.clear();
    }

    private static boolean active() {
        return ids != null && TerrainData.lightmapMaskApplied;
    }

    private static int bitsOf(int code) {
        return ((code & 0xFF) << 8) | (((code >> 8) & 0xFF) << 24);
    }

    private static void push(int bits) {
        if (depth < stack.length) {
            stack[depth] = current;
        }
        depth++;
        current = bits;
    }

    public static void pushBlockEntity(BlockState state) {
        // The block's ID from block.properties, in the fifteen bits beside the flag.
        push(active() ? BLOCK_ENTITY_BIT | (state == null ? 0 : BlockIds.bitsFor(state) & ~BLOCK_ENTITY_BIT) : 0);
    }

    public static void pushEntity(EntityType<?> type) {
        if (!active() || type == null) {
            push(0);
            return;
        }
        Integer bits = entityBits.get(type);
        if (bits == null) {
            Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            bits = bitsOf(ids.codeFor(key.getNamespace(), key.getPath()));
            entityBits.put(type, bits);
        }
        push(bits);
    }

    public static void pop() {
        if (depth > 0) {
            depth--;
            current = depth < stack.length ? stack[depth] : 0;
        }
    }

    /** The light value of a submission, with the mark of the renderer that is making it. */
    public static int mark(int light) {
        return current == 0 ? light : (light & ~CODE_BITS) | current;
    }

    /** True for the light value of a block entity's submission. */
    public static boolean isBlockEntity(int light) {
        return (light & BLOCK_ENTITY_BIT) != 0 && active();
    }

    /** Called for each draw a group starts, while the submission that starts it is being built. */
    public static PreparedRenderType started(PreparedRenderType draw) {
        if (building) {
            blockEntityDraws.add(draw);
        }
        return draw;
    }

    public static boolean isBlockEntityDraw(PreparedRenderType draw) {
        return !blockEntityDraws.isEmpty() && blockEntityDraws.contains(draw);
    }
}
