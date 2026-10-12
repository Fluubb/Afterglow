package dev.afterglow.mod;

import dev.afterglow.core.BlockProperties;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The active pack's block IDs, resolved once per pack load into an array indexed by the game's block state
 * id, pre-shifted into the spare bits of the packed lightmap coordinate.
 */
public final class BlockIds {
    private static final int[] NONE = new int[0];
    /** Read by meshing threads; replaced as a whole, never modified in place. */
    private static volatile int[] bits = NONE;

    private BlockIds() {}

    /** The value to OR into a terrain vertex's packed light for this block state; 0 when no table is active. */
    public static int bitsFor(BlockState state) {
        int[] table = bits;
        if (table.length == 0) {
            return 0;
        }
        int id = Block.getId(state);
        return id >= 0 && id < table.length ? table[id] : 0;
    }

    /** The pack's ID for this block state, as a number; 0 when it has none or no table is active. */
    public static int idFor(BlockState state) {
        int packed = bitsFor(state);
        return ((packed >> 8) & 0xFF) | (((packed >> 24) & 0xFF) << 8);
    }

    public static boolean active() {
        return bits.length != 0;
    }

    static void install(BlockProperties table) {
        if (table.isEmpty() || !TerrainData.blockIdsAvailable()) {
            clear();
            return;
        }
        int size = Block.BLOCK_STATE_REGISTRY.size();
        int[] resolved = new int[size];
        Map<String, String> stateValues = new HashMap<>();
        for (int i = 0; i < size; i++) {
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(i);
            if (state == null) {
                continue;
            }
            Identifier key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            stateValues.clear();
            state.getValues().forEach(value -> stateValues.put(value.property().getName(), value.valueName()));
            int id = table.idFor(key.getNamespace(), key.getPath(), stateValues);
            // Low byte into the high byte of the first lightmap component, high byte into that of the second.
            resolved[i] = ((id & 0xFF) << 8) | (((id >> 8) & 0xFF) << 24);
        }
        replace(resolved);
    }

    static void clear() {
        replace(NONE);
    }

    private static void replace(int[] next) {
        boolean changed = !Arrays.equals(bits, next);
        bits = next;
        if (changed) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null) {
                mc.levelExtractor.allChanged();
            }
        }
    }
}
