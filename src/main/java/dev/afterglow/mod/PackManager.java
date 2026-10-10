package dev.afterglow.mod;

import com.mojang.blaze3d.platform.InputConstants;
import dev.afterglow.core.BlockProperties;
import dev.afterglow.core.PackCompiler;
import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PackFiles;
import dev.afterglow.core.ShaderPackLoader;
import dev.afterglow.core.ShadercValidator;
import java.io.IOException;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;

public final class PackManager {
    private final Path gameDir;
    private final Path configFile;
    private final AfterglowConfig config;

    private PassRunner runner;
    private int generation;
    private boolean reloadRequested = true;
    private boolean depthCaptured;
    private boolean reloadKeyWasDown;
    private boolean toggleKeyWasDown;
    private String pendingMessage;
    private BlockProperties activeTable = BlockProperties.EMPTY;
    private boolean loggedTerrainHooks;
    private final FrameTimer timer = new FrameTimer();
    private boolean redirectSeen;
    private boolean redirectWarned;
    private String frameFailure;
    private Throwable frameFailureCause;

    PackManager(Path gameDir) {
        this.gameDir = gameDir;
        this.configFile = gameDir.resolve("config").resolve("afterglow.json");
        this.config = AfterglowConfig.load(configFile);
    }

    /** Called when the player asks for a reload, or the game reloads its resources. */
    public void requestReload() {
        reloadRequested = true;
    }

    /** Called at the start of LevelRenderer.render, before anything of the level is drawn. */
    public void beforeLevel(CameraRenderState camera) {
        if (!loggedTerrainHooks) {
            loggedTerrainHooks = true;
            AfterglowMod.LOGGER.info("Terrain hooks: texel usage {}, quad alignment {}, lightmap mask {}; terrain vertex is {} bytes",
                TerrainData.texelUsageApplied, TerrainData.alignmentApplied, TerrainData.lightmapMaskApplied,
                com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK.getVertexSize());
        }
        // If the previous frame ended abnormally the flag may still be set; no pass is open here.
        GbufferPass.close();
        pollKeys();
        if (reloadRequested) {
            reload();
        }
        if (runner != null && config.enabled) {
            try {
                runner.beginFrame(camera);
            } catch (RuntimeException e) {
                fail("stopped while rendering", e);
            }
        }
    }

    /** The runner whose buffers the main pass should attach this frame, or null. */
    public PassRunner activeGbufferRunner() {
        return runner != null && config.enabled && runner.hasGbuffers() && runner.buffersReady() ? runner : null;
    }

    public void mainPassRedirected() {
        redirectSeen = true;
    }

    /** A failure noticed in the middle of vanilla's pass: recorded now, acted on at the end of the frame. */
    public void failDuringFrame(String reason, Throwable cause) {
        frameFailure = reason;
        frameFailureCause = cause;
    }

    /** Called right after the level is drawn, while the depth buffer still holds the world. */
    public void afterLevel(CameraRenderState camera) {
        if (frameFailure != null) {
            String reason = frameFailure;
            frameFailure = null;
            fail(reason, frameFailureCause);
        }
        if (runner != null && runner.hasGbuffers() && !redirectSeen && !redirectWarned) {
            redirectWarned = true;
            AfterglowMod.LOGGER.warn("The main pass hook did not run; gbuffer programs are skipped and the pack runs as post-processing only");
        }
        depthCaptured = false;
        if (runner != null && config.enabled) {
            try {
                runner.captureDepth(camera);
                depthCaptured = true;
            } catch (RuntimeException e) {
                fail("stopped while rendering", e);
            }
        }
    }

    /** Called at the end of GameRenderer.renderLevel, after the hand is drawn and before the HUD. */
    public void endOfLevel() {
        if (FrameTimer.ENABLED) {
            timer.frame(runner == null ? "" : config.pack, config.enabled);
        }
        if (runner != null && config.enabled && depthCaptured) {
            try {
                runner.run();
            } catch (RuntimeException e) {
                fail("stopped while rendering", e);
            }
        }
        depthCaptured = false;
        showPendingMessage();
    }

    private void pollKeys() {
        boolean reloadDown = InputConstants.isKeyDown(config.reloadKey);
        boolean toggleDown = InputConstants.isKeyDown(config.toggleKey);
        if (reloadDown && !reloadKeyWasDown) {
            AfterglowConfig fresh = AfterglowConfig.load(configFile);
            config.pack = fresh.pack;
            requestReload();
        }
        if (toggleDown && !toggleKeyWasDown) {
            config.enabled = !config.enabled;
            config.save(configFile);
            pendingMessage = config.enabled ? "enabled" : "disabled";
            // Block IDs live in the chunk meshes: they follow the pack on and off.
            if (config.enabled && runner != null) {
                BlockIds.install(activeTable);
            } else {
                BlockIds.clear();
            }
        }
        reloadKeyWasDown = reloadDown;
        toggleKeyWasDown = toggleDown;
    }

    private void reload() {
        reloadRequested = false;
        closeRunner();
        if (config.pack.isEmpty()) {
            activeTable = BlockProperties.EMPTY;
            BlockIds.clear();
            return;
        }
        try (PackFiles files = PackFiles.openNamed(gameDir.resolve("shaderpacks"), config.pack);
             ShadercValidator validator = new ShadercValidator()) {
            CompiledPack compiled = PackCompiler.compile(ShaderPackLoader.load(config.pack, files), validator,
                VanillaIncludes.load());
            runner = PassRunner.create(compiled, ++generation);
            activeTable = compiled.blockProperties();
            if (config.enabled) {
                BlockIds.install(activeTable);
            } else {
                BlockIds.clear();
            }
            for (String warning : compiled.warnings()) {
                AfterglowMod.LOGGER.warn("Pack {}: {}", config.pack, warning);
            }
            for (String warning : compiled.blockProperties().warnings()) {
                AfterglowMod.LOGGER.warn("Pack {}: {}", config.pack, warning);
            }
            if (compiled.blockProperties().skippedPreprocessorLines() > 0) {
                AfterglowMod.LOGGER.warn("Pack {}: {} preprocessor lines in block.properties were skipped; every block entry is used",
                    config.pack, compiled.blockProperties().skippedPreprocessorLines());
            }
            if (!compiled.unknownUniforms().isEmpty()) {
                AfterglowMod.LOGGER.warn("Pack {} reads uniforms Afterglow does not provide (they are zero): {}",
                    config.pack, compiled.unknownUniforms());
            }
            AfterglowMod.LOGGER.info("Loaded pack {} with {} programs", config.pack, compiled.programs().size());
            pendingMessage = "loaded " + config.pack;
            if (compiled.gbufferError() != null) {
                AfterglowMod.LOGGER.warn("Pack {} runs without its gbuffer programs: {}", config.pack, compiled.gbufferError());
                pendingMessage = "loaded " + config.pack + " without its gbuffer programs: " + compiled.gbufferError()
                    + " (see the log)";
            }
        } catch (PackException | IOException | RuntimeException | LinkageError e) {
            // LinkageError: the shader validator's native library could not be loaded.
            fail(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }

    private void fail(String reason, Throwable cause) {
        closeRunner();
        activeTable = BlockProperties.EMPTY;
        BlockIds.clear();
        AfterglowMod.LOGGER.error("Pack {} failed: {}", config.pack, reason, cause);
        pendingMessage = "pack " + config.pack + " failed: " + reason + " (see the log)";
    }

    private void closeRunner() {
        if (runner != null) {
            try {
                runner.close();
            } catch (RuntimeException e) {
                AfterglowMod.LOGGER.error("Error while releasing pack resources", e);
            }
            runner = null;
        }
    }

    private void showPendingMessage() {
        Minecraft mc = Minecraft.getInstance();
        if (pendingMessage != null && mc.player != null) {
            mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[Afterglow] " + pendingMessage));
            pendingMessage = null;
        }
    }
}
