package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowDebugEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Afterglow's lines on the F3 screen, as an entry of its own (F3+F6 turns it on and off). Optional. */
@Mixin(DebugScreenEntries.class)
abstract class DebugScreenEntriesMixin {
    @Shadow
    private static Identifier register(Identifier id, DebugScreenEntry entry) {
        throw new AssertionError();
    }

    @Inject(method = "<clinit>", at = @At("RETURN"), require = 0)
    private static void afterglow$register(CallbackInfo ci) {
        register(AfterglowDebugEntry.ID, new AfterglowDebugEntry());
    }
}
