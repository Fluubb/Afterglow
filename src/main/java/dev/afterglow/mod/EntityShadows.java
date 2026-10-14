package dev.afterglow.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.afterglow.core.PackSettings;
import dev.afterglow.mod.mixin.FeatureRenderDispatcherAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fStack;
import org.joml.Matrix4fc;

/**
 * Entities and block entities drawn into the shadow map. The game's entity drawing is used as it is: the frame's
 * entities are submitted a second time, into a store of Afterglow's own, and prepared by a second dispatcher
 * with its own vertex buffer, with the light's view in place of the camera's. The pass then draws their solid
 * phase, after the terrain. Only the entities the camera sees are there to draw: the game gathers no others.
 */
final class EntityShadows implements AutoCloseable {
    /** The round shadows under entities, name tags and text cast no shadow: they are not kept. */
    private final SubmitNodeStorage storage = new SubmitNodeStorage() {
        @Override
        public void submitShadow(PoseStack poseStack, float radius, java.util.List<EntityRenderState.ShadowPiece> pieces) {
        }

        @Override
        public void submitNameTag(PoseStack poseStack, net.minecraft.world.phys.Vec3 attachment, int offset,
                                  net.minecraft.network.chat.Component name, boolean seeThrough, int lightCoords,
                                  CameraRenderState camera) {
        }
    };
    private final StagedVertexBuffer vertices = new StagedVertexBuffer(() -> "afterglow shadow entities", 1 << 20);
    private final PoseStack pose = new PoseStack();
    private FeatureRenderDispatcher dispatcher;
    private FeatureRenderDispatcher.PreparedFrame frame;
    private boolean logged;
    /** -Dafterglow.noEntityShadows=true: only terrain is drawn into the shadow map, as before entities were. */
    private static final boolean OFF = Boolean.getBoolean("afterglow.noEntityShadows");

    /**
     * Called as the game submits the frame's features, while their render states are still there. Prepares the
     * draws now: the game prepares its own next, and the shadow pass draws ours before its main pass opens.
     */
    void prepare(LevelRenderer level, LevelRenderState state, Matrix4fc shadowModelView, PackSettings settings) {
        finish();
        if (dispatcher == null) {
            FeatureRenderDispatcherAccessor game =
                (FeatureRenderDispatcherAccessor) Minecraft.getInstance().gameRenderer.featureRenderDispatcher();
            dispatcher = new FeatureRenderDispatcher(Minecraft.getInstance().gameRenderer.renderBuffers(), game.afterglow$modelManager(),
                game.afterglow$atlasManager(), game.afterglow$font(), game.afterglow$gameRenderState());
            ((FeatureRenderDispatcherAccessor) dispatcher).afterglow$setStagedVertexBuffer(vertices);
        }
        if (OFF) {
            return;
        }
        CameraRenderState camera = state.cameraRenderState;
        Vec3 at = camera.pos;
        int entities = 0;
        int blockEntities = 0;
        for (EntityRenderState entity : state.entityRenderStates) {
            if (settings.entityShadows(entity instanceof AvatarRenderState)) {
                level.entityRenderDispatcher().submit(entity, camera, entity.x - at.x(), entity.y - at.y(), entity.z - at.z(),
                    pose, storage);
                entities++;
            }
        }
        // In first person the game gathers nothing of the player, who still casts a shadow, as on Iris.
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.getCameraEntity() == minecraft.player
                && minecraft.options.getCameraType().isFirstPerson() && !minecraft.player.isInvisible()
                && !minecraft.player.isSpectator() && settings.entityShadows(true)) {
            EntityRenderState own = level.entityRenderDispatcher().extractEntity(minecraft.player, camera.cameraEntityPartialTicks);
            level.entityRenderDispatcher().submit(own, camera, own.x - at.x(), own.y - at.y(), own.z - at.z(), pose, storage);
            entities++;
        }
        if (!settings.blockEntityShadowsOff()) {
            for (BlockEntityRenderState blockEntity : state.blockEntityRenderStates) {
                BlockPos pos = blockEntity.blockPos;
                pose.pushPose();
                pose.translate(pos.getX() - at.x(), pos.getY() - at.y(), pos.getZ() - at.z());
                level.blockEntityRenderDispatcher().submit(blockEntity, pose, storage, camera);
                pose.popPose();
                blockEntities++;
            }
        }
        if (entities + blockEntities == 0) {
            return;
        }
        if (!logged) {
            logged = true;
            AfterglowMod.LOGGER.info("Shadow pass: first entities drawn into it ({} entities, {} block entities)", entities, blockEntities);
        }
        // Draws capture the model-view matrix as they are prepared: the light's, relative to the camera, as for terrain.
        Matrix4fStack modelView = RenderSystem.getModelViewStack();
        modelView.pushMatrix();
        try {
            modelView.set(shadowModelView);
            frame = dispatcher.prepareFrame(storage);
        } finally {
            modelView.popMatrix();
        }
    }

    /**
     * Draws the prepared entities into the open shadow pass: the solid phase, then the translucent one, where the
     * game draws the player seen from behind. What is left in it that the shadow program cannot draw is left out.
     */
    void draw(RenderPass pass) {
        if (frame != null) {
            frame.executeSolid(pass);
            frame.executeTranslucent(pass);
        }
    }

    /** Ends the frame's use of the store and the vertex buffer, drawn or not. */
    void finish() {
        if (frame != null) {
            frame.close();
            frame = null;
            vertices.endFrame();
        }
    }

    @Override
    public void close() {
        finish();
        if (dispatcher != null) {
            dispatcher.close();
        }
        vertices.close();
    }
}
