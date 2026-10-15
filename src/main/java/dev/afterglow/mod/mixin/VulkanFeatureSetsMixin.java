package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import dev.afterglow.mod.vulkan.VulkanExtras;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Asks the device for storage writes from vertex and fragment shaders, which a pack's images need; optional. */
@Mixin(VulkanFeatureSets.class)
abstract class VulkanFeatureSetsMixin {
    @Inject(method = "optionalFeatureSets", at = @At("RETURN"))
    private static void afterglow$packImages(CallbackInfoReturnable<Set<FeatureSet>> cir) {
        cir.getReturnValue().add(VulkanExtras.FEATURES);
    }
}
