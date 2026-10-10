package dev.afterglow.mod;

import com.mojang.blaze3d.platform.InputConstants;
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

    PackManager(Path gameDir) {
        this.gameDir = gameDir;
        this.configFile = gameDir.resolve("config").resolve("afterglow.json");
        this.config = AfterglowConfig.load(configFile);
    }

    /** Called when the player asks for a reload. */
    public void requestReload() {
        reloadRequested = true;
    }

    /** Called right after the level is drawn, while the depth buffer still holds the world. */
    public void afterLevel(CameraRenderState camera) {
        pollKeys();
        if (reloadRequested) {
            reload();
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
        }
        reloadKeyWasDown = reloadDown;
        toggleKeyWasDown = toggleDown;
    }

    private void reload() {
        reloadRequested = false;
        closeRunner();
        if (config.pack.isEmpty()) {
            return;
        }
        Path packPath = gameDir.resolve("shaderpacks").resolve(config.pack).normalize();
        if (!packPath.startsWith(gameDir.resolve("shaderpacks").normalize())) {
            fail("pack name must be a file or folder inside shaderpacks", null);
            return;
        }
        try (PackFiles files = PackFiles.open(packPath); ShadercValidator validator = new ShadercValidator()) {
            CompiledPack compiled = PackCompiler.compile(ShaderPackLoader.load(config.pack, files), validator);
            runner = PassRunner.create(compiled, ++generation);
            if (!compiled.unknownUniforms().isEmpty()) {
                AfterglowMod.LOGGER.warn("Pack {} reads uniforms Afterglow does not provide (they are zero): {}",
                    config.pack, compiled.unknownUniforms());
            }
            AfterglowMod.LOGGER.info("Loaded pack {} with {} programs", config.pack, compiled.programs().size());
            pendingMessage = "loaded " + config.pack;
        } catch (PackException | IOException | RuntimeException e) {
            fail(e.getMessage(), e);
        }
    }

    private void fail(String reason, Exception cause) {
        closeRunner();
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
