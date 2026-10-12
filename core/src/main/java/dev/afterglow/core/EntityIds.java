package dev.afterglow.core;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The pack's entity IDs, from entity.properties. An entity's vertices carry a code in the spare bits of their
 * lightmap coordinate: 15 bits, where a pack's IDs may be larger, so the code is the ID's place among the
 * pack's IDs in rising order, counted from 1, and a table compiled into the programs turns it back. 0 is an
 * entity the pack does not list. Bit 15 marks a block entity, whose low bits are its block ID as it is.
 */
public final class EntityIds {
    /** Set in the code of a block entity's vertices. */
    public static final int BLOCK_ENTITY = 0x8000;
    /** The largest ID or place a code can carry. */
    public static final int MAX_CODE = 0x7FFF;

    public static final EntityIds NONE = new EntityIds(BlockProperties.EMPTY, new int[0]);

    private final BlockProperties table;
    private final int[] ids;

    private EntityIds(BlockProperties table, int[] ids) {
        this.table = table;
        this.ids = ids;
    }

    /** text is entity.properties after its conditionals have been evaluated. */
    public static EntityIds parse(String text) {
        BlockProperties table = BlockProperties.parse(text, "entity");
        TreeSet<Integer> sorted = new TreeSet<>(table.ids());
        int[] ids = sorted.stream().limit(MAX_CODE).mapToInt(Integer::intValue).toArray();
        return new EntityIds(table, ids);
    }

    /** The code for an entity type's vertices, or 0 when the pack does not list it. */
    public int codeFor(String namespace, String name) {
        int id = table.idFor(namespace, name, Map.of());
        int place = id == 0 ? -1 : java.util.Arrays.binarySearch(ids, id);
        return place < 0 ? 0 : place + 1;
    }

    /** The pack's ID for a code, as the programs work it out: for tests and messages. */
    public int idOf(int code) {
        return (code & BLOCK_ENTITY) == 0 && code >= 1 && code <= ids.length ? ids[code - 1] : 0;
    }

    public boolean isEmpty() {
        return ids.length == 0;
    }

    public List<String> warnings() {
        return table.warnings();
    }

    /** The defines that give the programs the table; nothing when the pack lists no entities. */
    public String defines() {
        if (ids.length == 0) {
            return "";
        }
        StringBuilder list = new StringBuilder();
        for (int id : ids) {
            list.append(list.length() == 0 ? "" : ", ").append(id);
        }
        return "#define AFTERGLOW_ENTITY_COUNT " + ids.length + "\n#define AFTERGLOW_ENTITY_IDS " + list + "\n";
    }
}
