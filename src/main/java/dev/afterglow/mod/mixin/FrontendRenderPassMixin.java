package dev.afterglow.mod.mixin;

import dev.afterglow.core.PackCompiler.GbufferProgram;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import dev.afterglow.core.UniformLayout;
import dev.afterglow.core.VertexLayout;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import dev.afterglow.mod.PassRunner;
import dev.afterglow.mod.ShadowPass;
import dev.afterglow.mod.VariantSource;
import dev.afterglow.mod.TerrainData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FrontendRenderPass.class)
abstract class FrontendRenderPassMixin {
    /** True while the pass's current pipeline is a terrain variant that reads its quad's corners. */
    @Unique
    private boolean afterglow$needsQuads;
    /** True while the pass's current pipeline runs one of the pack's programs. */
    @Unique
    private boolean afterglow$packProgram;
    /** The block atlas as the game last bound it in this pass, with the game's own sampler; null before. */
    @Unique
    private com.mojang.renderpearl.api.textures.GpuTextureView afterglow$atlasView;
    @Unique
    private com.mojang.renderpearl.api.textures.GpuSampler afterglow$atlasSampler;
    /** True while the atlas is bound with the pack's nearest sampler, false while with the game's. */
    @Unique
    private boolean afterglow$atlasNearest;
    /** True while the atlas is bound again from here, so the game's own sampler is not forgotten. */
    @Unique
    private boolean afterglow$rebinding;

    /** Vanilla binds its own uniforms after choosing a pipeline; it knows nothing of the pack's block. */
    @Inject(method = "setPipeline", at = @At("TAIL"))
    private void afterglow$bindPackUniforms(CompiledRenderPipeline pipeline, CallbackInfo ci) {
        ShadowPass shadow = ShadowPass.active;
        PassRunner runner = shadow != null ? shadow.runner() : GbufferPass.active;
        VariantSource source = shadow != null ? shadow.variants() : GbufferPass.variants();
        afterglow$needsQuads = source != null && source.needsQuads(pipeline);
        afterglow$packProgram = source != null && source.runsPackProgram(pipeline);
        // The game binds the atlas once and then sets each terrain layer's pipeline, so the sampler is chosen
        // again here: the pack's for its programs, the game's own for its pipelines.
        if (afterglow$atlasView != null && afterglow$atlasNearest != afterglow$packProgram) {
            afterglow$rebinding = true;
            try {
                ((RenderPass) (Object) this).setUniform("Sampler0", afterglow$atlasView, afterglow$atlasSampler);
            } finally {
                afterglow$rebinding = false;
            }
        }
        if (source != null && source.needsUniforms(pipeline)) {
            try {
                ((RenderPass) (Object) this).setUniform(UniformLayout.BLOCK_NAME, runner.uniformBuffer());
            } catch (RuntimeException e) {
                AfterglowMod.packs().failDuringFrame("the pack's uniforms could not be bound: " + e.getMessage(), e);
            }
        }
        GbufferProgram textured = source == null ? null : source.extraSamplerProgram(pipeline);
        if (textured != null) {
            try {
                runner.bindGbufferSamplers((RenderPass) (Object) this, textured);
            } catch (RuntimeException e) {
                AfterglowMod.packs().failDuringFrame("the pack's textures could not be bound: " + e.getMessage(), e);
            }
        }
    }

    /** The game's main colour bound as a texture while the level is drawn elsewhere: the level colour texture is. */
    @ModifyVariable(method = "setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V",
        at = @At("HEAD"), argsOnly = true)
    private com.mojang.renderpearl.api.textures.GpuTextureView afterglow$levelColorTexture(
            com.mojang.renderpearl.api.textures.GpuTextureView view) {
        return dev.afterglow.mod.LevelColor.view(view);
    }

    /**
     * The block atlas as packs expect it: nearest texels with mipmaps blended, as the game had it before it moved
     * to linear filtering and picking texels in its own shader. A pack that samples the atlas itself (Complementary's
     * anisotropic filtering) would otherwise smooth every texture.
     */
    @ModifyVariable(method = "setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuSampler;)V",
        at = @At("HEAD"), argsOnly = true)
    private com.mojang.renderpearl.api.textures.GpuSampler afterglow$nearestAtlas(com.mojang.renderpearl.api.textures.GpuSampler sampler,
            String name, com.mojang.renderpearl.api.textures.GpuTextureView view) {
        if (!name.equals("Sampler0") || sampler == null) {
            return sampler;
        }
        if (!afterglow$rebinding) {
            afterglow$atlasView = view;
            afterglow$atlasSampler = sampler;
        }
        afterglow$atlasNearest = afterglow$packProgram;
        if (!afterglow$packProgram) {
            return sampler;
        }
        return com.mojang.blaze3d.systems.RenderSystem.getSamplerCache().getSampler(sampler.getAddressModeU(),
            sampler.getAddressModeV(), com.mojang.renderpearl.api.textures.FilterMode.NEAREST,
            com.mojang.renderpearl.api.textures.FilterMode.NEAREST, true);
    }

    /** The terrain vertex buffer is bound a second time, as the texel buffer the quad fetch reads. */
    @Inject(method = "setVertexBuffer", at = @At("TAIL"), require = 0)
    private void afterglow$bindQuads(int slot, GpuBufferSlice slice, CallbackInfo ci) {
        if (!TerrainData.vertexBufferHookSeen) {
            TerrainData.vertexBufferHookSeen = true;
        }
        if (afterglow$needsQuads && slot == 0) {
            try {
                if (slice.offset() != 0) {
                    throw new IllegalStateException("terrain vertex slice starts at byte " + slice.offset());
                }
                ((RenderPass) (Object) this).setUniform(VertexLayout.TEXEL_BUFFER, slice.buffer());
            } catch (RuntimeException e) {
                // The pack keeps running: its terrain programs are rebuilt without the quad fetch next frame.
                afterglow$needsQuads = false;
                TerrainData.disableQuadFetch("the terrain vertex buffer could not be read by the shader: " + e.getMessage());
            }
        }
    }
}
