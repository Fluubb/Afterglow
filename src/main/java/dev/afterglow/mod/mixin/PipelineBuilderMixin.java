package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.SpvModule;
import dev.afterglow.core.ImageDirectives;
import dev.afterglow.mod.vulkan.PackImages;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The game's pipeline builder knows set 0 only. A pack's images are declared in set 1, which Afterglow binds
 * itself: those descriptors are left out of the builder's checks, and the pipeline is noted as one that needs set 1.
 */
@Mixin(targets = "com.mojang.renderpearl.frontend.shaders.PipelineBuilder")
abstract class PipelineBuilderMixin {
    @Redirect(method = "generateBackendCreateInfo", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/backend/api/SpvModule$Reflection;descriptors()Ljava/util/List;"))
    private List<SpvModule.Reflection.Descriptor> afterglow$leaveOutPackSet(SpvModule.Reflection reflection,
            RenderPipeline pipeline, ShaderSource shaderSource,
            ReferenceArrayList<BackendRenderPipeline.CreateInfo.Shader> shaders, Object2IntOpenHashMap<String> bindings) {
        List<SpvModule.Reflection.Descriptor> all = reflection.descriptors();
        if (all.stream().noneMatch(d -> d.descriptorSetIndex() == ImageDirectives.SET)) {
            return all;
        }
        PackImages.registerPipeline(pipeline.getLocation().toString());
        return all.stream().filter(d -> d.descriptorSetIndex() != ImageDirectives.SET).toList();
    }
}
