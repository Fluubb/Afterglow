package dev.afterglow.mod.mixin;

import dev.afterglow.mod.EntityMarks;
import net.minecraft.client.renderer.SubmitNodeCollection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * The light value of a model, a block model or an item, as it is submitted: the first int of each method. It
 * takes the mark of the renderer that is submitting it. require = 0: without one of these, that kind of
 * submission has no entityId.
 */
@Mixin(SubmitNodeCollection.class)
abstract class SubmitNodeCollectionMixin {
    @ModifyVariable(method = "submitModel", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private int afterglow$markModel(int light) {
        return EntityMarks.mark(light);
    }

    @ModifyVariable(method = "submitBlockModel", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private int afterglow$markBlockModel(int light) {
        return EntityMarks.mark(light);
    }

    @ModifyVariable(method = "submitItem", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private int afterglow$markItem(int light) {
        return EntityMarks.mark(light);
    }
}
