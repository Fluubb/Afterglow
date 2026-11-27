package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowDebugEntry;
import java.util.Map;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Afterglow's F3 entry is shown in the overlay unless the player has set it otherwise (as Iris does its own). Optional. */
@Mixin(DebugScreenEntryList.class)
abstract class DebugScreenEntryListMixin {
    @Shadow
    @Final
    private Map<Identifier, DebugScreenEntryStatus> allStatuses;

    @Inject(method = "rebuildCurrentList", at = @At("HEAD"), require = 0)
    private void afterglow$defaultOn(CallbackInfo ci) {
        allStatuses.putIfAbsent(AfterglowDebugEntry.ID, DebugScreenEntryStatus.IN_OVERLAY);
    }
}
