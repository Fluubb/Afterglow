package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import dev.afterglow.mod.TerrainData;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The high byte of each lightmap coordinate component carries the pack's block ID for terrain. Vanilla's lookup
 * is replaced with the same function plus a mask, so vanilla-shaded terrain is unaffected by those bits.
 */
@Mixin(GlslCompiler.class)
abstract class LightmapMaskMixin {
    private static final String INCLUDE = "minecraft:sample_lightmap.glsl";
    private static final String MASKED = """
        #ifndef MINECRAFT_SAMPLE_LIGHTMAP_GLSL
        #define MINECRAFT_SAMPLE_LIGHTMAP_GLSL
        vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {
            uv = uv & 255;
            return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
        }
        #endif
        """;

    @Inject(method = "processInclude", at = @At("RETURN"), cancellable = true, require = 0)
    private void afterglow$maskLightmap(ShaderSource source, String name,
                                        CallbackInfoReturnable<ShaderSource.CachedIncludeSource> cir) {
        if (INCLUDE.equals(name)) {
            TerrainData.lightmapMaskApplied = true;
            cir.setReturnValue(ShaderSource.CachedIncludeSource.create(
                Identifier.fromNamespaceAndPath("minecraft", "sample_lightmap.glsl"), MASKED));
        }
    }
}
