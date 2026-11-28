package dev.afterglow.mod.mixin;

import dev.afterglow.mod.Translations;
import java.util.List;
import java.util.Map;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Afterglow's interface text, from its own assets/afterglow/lang/ files. The game reads a mod's lang files only
 * through Fabric API's resource loader, which Afterglow does not need; so they are added here, under whatever
 * resource packs define (a resource pack can still change Afterglow's text). Optional: without it, keys show raw.
 */
@Mixin(ClientLanguage.class)
abstract class ClientLanguageMixin {
    @Unique
    private static List<String> afterglow$languages = List.of();

    @Inject(method = "loadFrom", at = @At("HEAD"), require = 0)
    private static void afterglow$languages(ResourceManager resources, List<String> languages, boolean rightToLeft,
            CallbackInfoReturnable<ClientLanguage> cir) {
        afterglow$languages = List.copyOf(languages);
    }

    @ModifyArg(method = "loadFrom", at = @At(value = "INVOKE", target = "Ljava/util/Map;copyOf(Ljava/util/Map;)Ljava/util/Map;"),
        require = 0)
    private static Map<String, String> afterglow$addOwn(Map<String, String> map) {
        Translations.addTo(map, afterglow$languages);
        return map;
    }
}
