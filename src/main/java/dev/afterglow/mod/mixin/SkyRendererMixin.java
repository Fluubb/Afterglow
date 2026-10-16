package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GameReadings;
import dev.afterglow.core.RenderStage;
import dev.afterglow.mod.GbufferPass;
import dev.afterglow.mod.RenderStages;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.injection.Redirect;
import dev.afterglow.mod.PackManager;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SkyRenderer.class)
abstract class SkyRendererMixin {
    /** The sky has a pass of its own before the main one. require = 0: if a game update moves it, the game draws the sky. */
    @Redirect(method = "render", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass afterglow$openSkyPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                             Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        return GbufferPass.openSky(encoder, label, color, clear, depth, depthClear);
    }

    /** The moon's phase is worked out for the sky; packs are told it too. require = 0: without it they see a full moon. */
    @Inject(method = "extractRenderState", at = @At("RETURN"), require = 0)
    private void afterglow$moonPhase(ClientLevel level, float partialTick, Camera camera, SkyRenderState state, CallbackInfo ci) {
        GameReadings.moonPhase = state.moonPhase == null ? 0 : state.moonPhase.index();
    }

    @Inject(method = "render", at = @At("RETURN"), require = 0)
    private void afterglow$skyPassDone(CallbackInfo ci) {
        GbufferPass.close();
        RenderStages.skyPart = null;
    }

    /** Packs are told which part of the sky a draw is. require = 0: without these, the pipeline says what it can. */
    @Inject(method = "renderSkyDisc", at = @At("HEAD"), require = 0)
    private void afterglow$skyDisc(CallbackInfo ci) {
        RenderStages.skyPart = RenderStage.SKY;
    }

    @Inject(method = "renderDarkDisc", at = @At("HEAD"), require = 0)
    private void afterglow$darkDisc(CallbackInfo ci) {
        RenderStages.skyPart = RenderStage.VOID;
    }

    @Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), require = 0)
    private void afterglow$sunrise(CallbackInfo ci) {
        RenderStages.skyPart = RenderStage.SUNSET;
    }

    @Inject(method = "renderStars", at = @At("HEAD"), require = 0)
    private void afterglow$stars(CallbackInfo ci) {
        RenderStages.skyPart = RenderStage.STARS;
    }

    @Inject(method = "renderEndFlash", at = @At("HEAD"), require = 0)
    private void afterglow$endFlash(CallbackInfo ci) {
        RenderStages.skyPart = RenderStage.CUSTOM_SKY;
    }

    /** A pack with sun=false draws its own sun, or none. require = 0: if a game update moves the method, the game's sun stays. */
    @Inject(method = "renderSun", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$packHidesSun(CallbackInfo ci) {
        RenderStages.skyPart = RenderStage.SUN;
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.hidesSun()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderMoon", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$packHidesMoon(CallbackInfo ci) {
        RenderStages.skyPart = RenderStage.MOON;
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.hidesMoon()) {
            ci.cancel();
        }
    }

    /**
     * The sky renderer keeps the main target it was made with, which may be the scaled one when it was made inside a
     * scaled level (after a resource reload). It always draws into the game's current target instead, which the
     * getter swaps while the level is scaled. require = 0: a game update that changes this draws the sky full size.
     */
    @com.llamalad7.mixinextras.injector.ModifyExpressionValue(method = "render", require = 0,
        at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/renderer/SkyRenderer;renderTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
    private com.mojang.blaze3d.pipeline.RenderTarget afterglow$scaledSkyTarget(com.mojang.blaze3d.pipeline.RenderTarget target) {
        return net.minecraft.client.Minecraft.getInstance().gameRenderer.mainRenderTarget();
    }
}
