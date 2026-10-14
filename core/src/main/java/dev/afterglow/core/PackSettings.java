package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Settings from shaders.properties that switch parts of the game's own drawing off: clouds, sun and moon, and
 * which entities cast shadows. shadowPlayer=true keeps the player's shadow when other entities have none.
 */
public record PackSettings(boolean cloudsOff, boolean sunOff, boolean moonOff, boolean entityShadowsOff,
                           boolean blockEntityShadowsOff, boolean playerShadow, List<String> warnings) {
    public static final PackSettings NONE = new PackSettings(false, false, false, false, false, false, List.of());

    private static final Pattern LINE =
        Pattern.compile("^(clouds|sun|moon|shadowEntities|shadowBlockEntities|shadowPlayer)\\s*=\\s*(.*)$");

    /** Whether an entity casts a shadow: every entity unless the pack says none, and then the player if it asks. */
    public boolean entityShadows(boolean player) {
        return !entityShadowsOff || (player && playerShadow);
    }

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static PackSettings parse(String properties) {
        boolean clouds = false;
        boolean sun = false;
        boolean moon = false;
        boolean entities = false;
        boolean blockEntities = false;
        boolean player = false;
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String where = "shaders.properties:" + (i + 1) + ": ";
            String name = m.group(1);
            String value = m.group(2).strip();
            if (name.equals("clouds")) {
                switch (value) {
                    case "off" -> clouds = true;
                    case "default" -> clouds = false;
                    case "fast", "fancy" -> warnings.add(where + "clouds=" + value + " is not supported; the game's cloud setting stays");
                    default -> warnings.add(where + "clouds '" + value + "' is not 'off', 'fast', 'fancy' or 'default'; ignored");
                }
            } else if (value.equals("true") || value.equals("false")) {
                boolean off = value.equals("false");
                switch (name) {
                    case "sun" -> sun = off;
                    case "moon" -> moon = off;
                    case "shadowEntities" -> entities = off;
                    case "shadowBlockEntities" -> blockEntities = off;
                    default -> player = !off;
                }
            } else {
                warnings.add(where + name + " '" + value + "' is not 'true' or 'false'; ignored");
            }
        }
        return new PackSettings(clouds, sun, moon, entities, blockEntities, player, List.copyOf(warnings));
    }
}
