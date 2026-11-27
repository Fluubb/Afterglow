package dev.afterglow.mod;

import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

/** Afterglow's lines on the F3 screen: see PackManager.debugLines. */
public final class AfterglowDebugEntry implements DebugScreenEntry {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("afterglow", "afterglow");

    @Override
    public void display(DebugScreenDisplayer displayer, Level level, LevelChunk clientChunk, LevelChunk serverChunk) {
        if (AfterglowMod.packs() != null) {
            for (String line : AfterglowMod.packs().debugLines()) {
                displayer.addLine(line);
            }
        }
    }
}
