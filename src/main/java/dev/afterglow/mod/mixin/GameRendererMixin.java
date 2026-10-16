package dev.afterglow.mod.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.injection.Redirect;
import dev.afterglow.mod.PackManager;
import dev.afterglow.mod.ViewBob;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    /**
     * A pack's translucent terrain program can only run in the main pass, which the game uses for translucent
     * terrain on its classic path. The player's setting is not changed. require = 0: if a game update moves the
     * method, water is drawn by the game.
     */
    @Inject(method = "useImprovedTransparency", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$classicForPackWater(CallbackInfoReturnable<Boolean> cir) {
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.forcesClassicTransparency()) {
            cir.setReturnValue(false);
        }
    }

    /**
     * The hand has a pass of its own after the level. require = 0: if a game update moves it, the game draws the
     * hand and no hand depth reaches the pack.
     */
    @Redirect(method = "renderItemInHand", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass afterglow$openHandPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                              Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        return GbufferPass.openHand(encoder, label, color, clear, depth, depthClear);
    }

    @Inject(method = "renderItemInHand", at = @At("RETURN"), require = 0)
    private void afterglow$handPassDone(CallbackInfo ci) {
        GbufferPass.close();
    }

    /**
     * The game multiplies view bobbing and the hurt tilt into the projection it draws the level with; this is that
     * matrix. require = 0: if a game update moves it, packs see an unbobbed view and what they rebuild from depth
     * slides against the world while walking.
     */
    @ModifyExpressionValue(method = "renderLevel", require = 0, at = @At(value = "INVOKE", ordinal = 0,
        target = "Lcom/mojang/blaze3d/vertex/PoseStack$Pose;pose()Lorg/joml/Matrix4f;"))
    private Matrix4f afterglow$viewBob(Matrix4f bob) {
        if (ViewBob.TEST_ROLL != 0f) {
            bob.rotateZ(ViewBob.TEST_ROLL);
        }
        ViewBob.set(bob);
        return bob;
    }

    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void afterglow$endOfLevel(CallbackInfo ci) {
        AfterglowMod.packs().endOfLevel();
        dev.afterglow.mod.RenderScale.end();
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void afterglow$noScaleOutsideTheLevel(CallbackInfo ci) {
        // A safety net: if a frame ended without the level's end (an exception, a reload), the GUI must not be drawn
        // into the scaled target.
        dev.afterglow.mod.RenderScale.end();
    }

    /** Draws the level at the pack's render scale: the game's main target is the scaled one until the level ends. */
    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void afterglow$scaleLevel(CallbackInfo ci) {
        PackManager packs = AfterglowMod.packs();
        double scale = packs == null ? 1.0 : packs.renderScale();
        dev.afterglow.mod.RenderScale.begin(((GameRenderer) (Object) this).mainRenderTarget(), scale);
        com.mojang.blaze3d.pipeline.RenderTarget drawn = dev.afterglow.mod.RenderScale.active()
            ? dev.afterglow.mod.RenderScale.target() : ((GameRenderer) (Object) this).mainRenderTarget();
        dev.afterglow.mod.TaauJitter.begin(packs != null && packs.taauActive(), drawn.width, drawn.height);
    }

    /**
     * The level's projection is built as the camera's projection times the bob, then given to the projection buffer.
     * TAAU's offset goes on right after the multiply, before Sodium's copy of the matrix and the game's own use, so
     * all terrain and everything else in the level move together. require = 0: a game update that moves it draws
     * the level unjittered, and TAAU then only smooths (no extra detail).
     */
    @ModifyExpressionValue(method = "renderLevel", require = 0, at = @At(value = "INVOKE", ordinal = 0,
        target = "Lorg/joml/Matrix4f;mul(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;"))
    private Matrix4f afterglow$jitter(Matrix4f projection) {
        return dev.afterglow.mod.TaauJitter.apply(projection);
    }

    @Inject(method = "mainRenderTarget", at = @At("HEAD"), cancellable = true)
    private void afterglow$scaledTarget(CallbackInfoReturnable<com.mojang.blaze3d.pipeline.RenderTarget> cir) {
        if (dev.afterglow.mod.RenderScale.active()) {
            cir.setReturnValue(dev.afterglow.mod.RenderScale.target());
        }
    }

    /** These read the field, not the getter. require = 0: a game update that changes them draws them full size. */
    @ModifyExpressionValue(method = {"render3dHud", "renderItemInHand", "integrate3DHudDepth"}, require = 0,
        at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/renderer/GameRenderer;mainRenderTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
    private com.mojang.blaze3d.pipeline.RenderTarget afterglow$scaledField(com.mojang.blaze3d.pipeline.RenderTarget target) {
        return dev.afterglow.mod.RenderScale.swap(target);
    }

    /**
     * With a vanilla post effect the hand's depth goes into the 3D HUD target, which is window-sized; while the level
     * is scaled it gets a scaled one, so the hand's depth lines up with the scaled level. require = 0 as above.
     */
    @ModifyExpressionValue(method = {"render3dHud", "integrate3DHudDepth"}, require = 0,
        at = @At(value = "FIELD", opcode = org.objectweb.asm.Opcodes.GETFIELD,
            target = "Lnet/minecraft/client/renderer/GameRenderer;hud3DTarget:Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
    private com.mojang.blaze3d.pipeline.RenderTarget afterglow$scaledHud(com.mojang.blaze3d.pipeline.RenderTarget target) {
        return dev.afterglow.mod.RenderScale.swapHud(target);
    }
}
