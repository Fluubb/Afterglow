package dev.afterglow.mod;

import dev.afterglow.core.BlockProperties;
import dev.afterglow.core.IrisSelection;
import dev.afterglow.core.LoadContext;
import dev.afterglow.core.LoadLog;
import dev.afterglow.core.PackCompiler;
import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackException;
import dev.afterglow.core.PackFiles;
import dev.afterglow.core.ShaderPack;
import dev.afterglow.core.ShaderPackLoader;
import dev.afterglow.core.ShadercValidator;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;

public final class PackManager {
    private final Path gameDir;
    private final Path configFile;
    private final AfterglowConfig config;
    private final Path shaderpacks;
    private final Path irisFile;
    /** True for the whole session when Iris is installed and running: Afterglow then loads nothing. */
    private final boolean standingBy;
    /** What Iris's files say, or null when the choice is afterglow.json's. */
    private IrisSelection selection;
    /** The pack in use (a file or folder name in shaderpacks/, empty for none) and its option overrides. */
    private String packName = "";
    private final dev.afterglow.core.PatchStore patchStore;
    private java.util.Map<String, String> options = java.util.Map.of();
    private long irisStamp;
    private int framesSincePoll;

    private PassRunner runner;
    private int generation;
    private boolean reloadRequested = true;
    private boolean depthCaptured;
    /**
     * -Dafterglow.packScreen=open shows the shader pack screen a few seconds into the world, and
     * -Dafterglow.packScreen=pick:NAME makes the choice that screen would, without anyone at the keyboard.
     */
    private static final String SCREEN_TEST = System.getProperty("afterglow.packScreen", "");
    private int framesForScreenTest;
    /** The options of the pack that was read last, what they are set to, and the pack's names for them. */
    private dev.afterglow.core.PackOptions loadedPackOptions = dev.afterglow.core.PackOptions.NONE;
    private List<dev.afterglow.core.PackOptions.Option> loadedOptions = List.of();
    private java.util.Map<String, String> loadedValues = java.util.Map.of();
    private dev.afterglow.core.PackLabels loadedLabels = dev.afterglow.core.PackLabels.NONE;
    private dev.afterglow.core.PackScreens loadedScreens = dev.afterglow.core.PackScreens.NONE;
    private String optionsOf = "";
    private String pendingMessage;
    /** What went wrong when the pack named problemPack was last loaded, for the shader pack screen; null when nothing. */
    private String problem;
    private String problemPack = "";
    /**
     * The chosen pack's last load as the shader pack screen's load log shows it: a copy of what reached the game's
     * log about it. Begun anew on each reload; kept, with the failure, while Afterglow Default runs in its place.
     */
    private volatile LoadLog loadLog;
    private String pendingWarning;
    private static final String CONFIG_UNREADABLE =
        "config/afterglow.json could not be read and was left as it is; fix it and press the reload key (see the log)";
    /** True while the config file on disk is broken: nothing is written over it until it reads again. */
    private boolean configUnreadable;
    private String loadedDimension = "";
    private CameraRenderState frameCamera;
    private boolean deferredRan;
    /** Frames in a row in which neither transparency hook ran the deferred programs. */
    private int deferredMissedFrames;
    private BlockProperties activeTable = BlockProperties.EMPTY;
    /** The entity IDs of the pack that is loaded, or null. */
    private dev.afterglow.core.EntityIds activeEntityIds;
    private boolean loggedTerrainHooks;
    /**
     * -Dafterglow.noPassSplit=true: never run deferred programs between opaque and translucent geometry; they
     * run just before the composites instead. For a graphics card or game update the split does not suit.
     */
    static final boolean NO_PASS_SPLIT = Boolean.getBoolean("afterglow.noPassSplit");
    private final FrameTimer timer = new FrameTimer();
    private final AutoScreenshot autoScreenshot = new AutoScreenshot();
    private boolean redirectSeen;
    private boolean redirectWarned;
    private String frameFailure;
    /** Notices the game dying while a pack loads (see CrashGuard); a safe start runs without shaders. */
    private final dev.afterglow.core.CrashGuard crashGuard;
    /** Messages for chat, translated; shown once the player is in a world. */
    private final List<Component> pendingNotices = new java.util.ArrayList<>();
    private boolean hintsShown;
    /** Started with shaders off by CrashGuard: no pack is loaded at all until shaders are turned on again. */
    private boolean safeStart;
    /** When the pack in use started loading (System.nanoTime), for settling the crash guard. */
    private long loadStarted;
    private Throwable frameFailureCause;

    PackManager(Path gameDir) {
        this.gameDir = gameDir;
        this.configFile = gameDir.resolve("config").resolve("afterglow.json");
        AfterglowConfig loaded = AfterglowConfig.load(configFile);
        if (loaded == null) {
            configUnreadable = true;
            pendingMessage = CONFIG_UNREADABLE;
            loaded = new AfterglowConfig();
        }
        this.config = loaded;
        this.shaderpacks = gameDir.resolve("shaderpacks");
        this.irisFile = gameDir.resolve("config").resolve("iris.properties");
        this.patchStore = new dev.afterglow.core.PatchStore(gameDir.resolve("config").resolve("afterglow").resolve("patches"));
        this.standingBy = IrisCompat.irisRunsPacks(gameDir);
        Keys.register(config, standingBy);
        this.crashGuard = dev.afterglow.core.CrashGuard.open(gameDir.resolve("config").resolve("afterglow").resolve("crash-guard.txt"));
        if (crashGuard.tripped() && !standingBy) {
            // In memory only: the next start runs the pack again, and the on/off key or the screen turns it back on now.
            config.enabled = false;
            safeStart = true;
            AfterglowMod.LOGGER.warn("The game ended {} times in a row while loading shader pack {}: starting with shaders off",
                dev.afterglow.core.CrashGuard.LIMIT, crashGuard.pack());
            pendingNotices.add(Component.translatable("afterglow.safeStart",
                crashGuard.pack().isEmpty() ? Component.translatable("afterglow.safeStart.unknownPack") : Component.literal(crashGuard.pack())));
            try {
                crashGuard.reset();
            } catch (IOException e) {
                AfterglowMod.LOGGER.warn("Could not clear {}", "config/afterglow/crash-guard.txt", e);
            }
        }
        if (standingBy) {
            AfterglowMod.LOGGER.info("Iris is installed and running: it draws the shader pack, and Afterglow stands by. "
                + "With the game set to Vulkan, Afterglow runs the pack chosen in Iris.");
        }
        readSelection();
        if (IrisCompat.INSTALLED && !standingBy) {
            AfterglowMod.LOGGER.info(selection == null
                ? "Iris is installed but has no config/iris.properties yet: the pack comes from config/afterglow.json"
                : "Iris is installed and stood aside for Vulkan: running its pack choice ("
                    + (packName.isEmpty() ? "none" : packName) + (selection.enabled() ? ")" : ", shaders switched off)"));
        }
    }

    /** Whether a loaded pack draws: Afterglow's own switch, and Iris's when the choice is Iris's. */
    private boolean on() {
        return config.enabled && (selection == null || config.builtinOverIris || selection.enabled());
    }

    /**
     * Takes the pack and its options from Iris when Iris is installed and has a config file, else from
     * afterglow.json. Options in afterglow.json are laid over Iris's, for a setting only Afterglow needs.
     */
    private void readSelection() {
        selection = IrisCompat.INSTALLED ? IrisSelection.read(irisFile, shaderpacks) : null;
        if (selection == null || config.builtinOverIris) {
            packName = selection == null ? config.pack : dev.afterglow.core.BuiltinPack.NAME;
            options = dev.afterglow.core.BuiltinPack.isBuiltin(packName) ? config.builtinOptions : config.options;
        } else {
            packName = selection.pack();
            options = new java.util.LinkedHashMap<>(selection.options());
            options.putAll(config.options);
        }
        irisStamp = IrisSelection.stamp(irisFile, shaderpacks, selection == null ? "" : selection.pack());
    }

    /** Once a second or so: has the player changed the pack, its options or the switch in Iris? */
    private void pollIris() {
        if (!IrisCompat.INSTALLED || ++framesSincePoll < 60) {
            return;
        }
        framesSincePoll = 0;
        if (IrisSelection.stamp(irisFile, shaderpacks, selection == null ? "" : selection.pack()) == irisStamp) {
            return;
        }
        IrisSelection before = selection;
        boolean wasOn = on();
        readSelection();
        if (selection == null ? before == null : before != null && selection.pack().equals(before.pack())
                && selection.options().equals(before.options())) {
            // Only the switch can have changed. Block IDs live in the chunk meshes: they follow the pack on and off.
            if (on() != wasOn) {
                pendingMessage = on() ? "enabled" : "disabled";
                if (on() && runner != null) {
                    BlockIds.install(activeTable);
                } else {
                    BlockIds.clear();
                }
            }
            return;
        }
        requestReload();
    }

    /** Called when the player asks for a reload, or the game reloads its resources. */
    public void requestReload() {
        reloadRequested = true;
    }

    /** Called at the start of LevelRenderer.render, before anything of the level is drawn. */
    public void beforeLevel(CameraRenderState camera) {
        frameCamera = camera;
        deferredRan = false;
        if (!loggedTerrainHooks) {
            loggedTerrainHooks = true;
            AfterglowMod.LOGGER.info("Terrain hooks: texel usage {}, quad alignment {}, lightmap mask {}; terrain vertex is {} bytes",
                TerrainData.texelUsageApplied, TerrainData.alignmentApplied, TerrainData.lightmapMaskApplied,
                com.mojang.blaze3d.vertex.DefaultVertexFormat.BLOCK.getVertexSize());
        }
        // If the previous frame ended abnormally the flag may still be set; no pass is open here.
        GbufferPass.close();
        if (!standingBy) {
            pollKeys();
            pollIris();
        }
        if (!packName.isEmpty() && !currentDimension().equals(loadedDimension)) {
            reloadRequested = true;
        }
        if (safeStart && on()) {
            // Turned on again (key, screen or Iris's file): the pack loads now, as on any start.
            safeStart = false;
            reloadRequested = true;
        }
        if (reloadRequested) {
            reload();
        }
        if (runner != null && on()) {
            try {
                runner.beginFrame(camera);
            } catch (RuntimeException e) {
                failOrDropImages("stopped while rendering: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
            }
        }
        // Entities and block entities are marked for the pack only while it draws geometry.
        EntityMarks.beginFrame(runner != null && on() && runner.hasGbuffers() ? activeEntityIds : null);
    }

    /** The runner whose buffers the main pass should attach this frame, or null. */
    public PassRunner activeGbufferRunner() {
        return runner != null && on() && runner.hasGbuffers() && runner.buffersReady() ? runner : null;
    }

    private boolean shadowHookWarned;
    /** Frames drawn with the current pack on, for the sky and hand hook warnings. */
    private int framesWithPack;
    private boolean classicHookSeen;
    private boolean classicHookWarned;

    /** Called from the hook that opens the game's main pass, before that pass exists. Never throws. */
    public void beforeMainPass(net.minecraft.client.renderer.LevelRenderer level,
                               com.mojang.renderpearl.api.commands.CommandEncoder encoder) {
        if (runner == null || !on() || !runner.buffersReady() || !runner.hasWorkBeforeMainPass()) {
            return;
        }
        try {
            runner.renderShadows(level, encoder);
        } catch (RuntimeException e) {
            failDuringFrame("stopped while drawing its shadow pass", e);
        }
    }

    /** Called as the game starts submitting the frame's entities and other features. Never throws. */
    public void beforeFeatures(net.minecraft.client.renderer.LevelRenderer level,
                               net.minecraft.client.renderer.state.level.LevelRenderState levelState) {
        if (runner == null || !on() || !runner.buffersReady() || !runner.hasShadows()) {
            return;
        }
        try {
            runner.prepareEntityShadows(level, levelState);
        } catch (RuntimeException e) {
            failDuringFrame("stopped while preparing entities for its shadow pass", e);
        }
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
            failOrDropImages(reason, frameFailureCause);
        }
        if (runner != null && runner.hasGbuffers() && !redirectSeen && !redirectWarned) {
            redirectWarned = true;
            AfterglowMod.LOGGER.warn("The main pass hook did not run; gbuffer programs are skipped and the pack runs as post-processing only");
        }
        if (runner != null && on() && runner.hasTranslucentStage() && !classicHookSeen && !classicHookWarned) {
            classicHookWarned = true;
            AfterglowMod.LOGGER.warn("The transparency hook did not run; translucent terrain is drawn by the game and the pack's water program is not used");
        }
        if (runner != null && runner.hasShadows() && !redirectSeen && !shadowHookWarned) {
            shadowHookWarned = true;
            AfterglowMod.LOGGER.warn("The main pass hook did not run; the pack runs without its shadow pass and reads the shadow map as fully lit");
        }
        depthCaptured = false;
        if (runner != null && on()) {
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
        // Taken every frame, used or not: that is what keeps one frame's hand out of the next.
        com.mojang.renderpearl.api.textures.GpuTextureView handDepth = GbufferPass.takeHandDepth();
        if (FrameTimer.ENABLED) {
            timer.frame(runner == null ? "" : packName, on());
        }
        // The sky is not drawn in every dimension and the hand not in every view, so a hook that has not run yet
        // proves nothing at first. After this many frames with the pack on it is worth saying once.
        if (runner != null && on() && ++framesWithPack == 600) {
            if (runner.hasStage(dev.afterglow.core.PassStage.SKY) && !GbufferPass.skyHookSeen) {
                AfterglowMod.LOGGER.warn("The sky hook has not run in 600 frames; if a sky has been on screen, the game is drawing it and the pack's sky programs are not used");
            }
            if (runner.hasStage(dev.afterglow.core.PassStage.HAND) && !GbufferPass.handHookSeen) {
                AfterglowMod.LOGGER.warn("The hand hook has not run in 600 frames; if the hand has been on screen, the game is drawing it and the pack cannot tell it from the world");
            }
        }
        // Settled once the pack has drawn for a while: 300 frames, or on a slow device 10 frames and 30 seconds.
        if (runner == null || framesWithPack >= 300 || framesWithPack >= 10 && System.nanoTime() - loadStarted > 30_000_000_000L) {
            settleCrashGuard();
        }
        if (runner != null && on() && depthCaptured) {
            try {
                if (handDepth != null) {
                    runner.mergeHandDepth(frameCamera, handDepth);
                }
                if (wantsDeferred()) {
                    // Neither transparency hook ran this frame: late is better than never. The first frame of a
                    // session always lands here, because the close redirect has not been seen yet; only a run of
                    // such frames means the hook is really missing.
                    if (++deferredMissedFrames == 3) {
                        AfterglowMod.LOGGER.warn("The deferred hook did not run; deferred programs run just before the composites, "
                            + "so translucent geometry is drawn before them and depthtex1 is the whole scene's depth");
                    }
                    deferredRan = true;
                    runner.runDeferred(frameCamera, true);
                }
                runner.run();
                noteTaauFailure();
            } catch (RuntimeException e) {
                fail("stopped while rendering", e);
            }
        }
        if (runner != null) {
            // The level may have gone into the pack's colour texture without the composites running after it.
            runner.finishLevelColor();
            // A scaled level that no final program put on the window is stretched onto it.
            runner.stretchToWindow();
            runner.endFrameTiming();
        }
        depthCaptured = false;
        if (AutoScreenshot.ENABLED && runner != null && !screenshotOptionsApplied) {
            screenshotOptionsApplied = true;
            applyScreenshotOptions();
        }
        if (AutoScreenshot.ENABLED && autoScreenshot.frame(gameDir)) {
            // For the comparison picture only: off in memory, not written to the config file.
            config.enabled = false;
            BlockIds.clear();
        }
        showPendingMessage();
    }

    private void pollKeys() {
        if (Keys.reloadPressed()) {
            AfterglowConfig fresh = AfterglowConfig.load(configFile);
            configUnreadable = fresh == null;
            if (fresh == null) {
                // Keep running with what was loaded before; the file is the player's to fix.
                pendingMessage = CONFIG_UNREADABLE;
            } else {
                config.pack = fresh.pack;
                config.options = fresh.options;
                config.defines = fresh.defines;
                config.undefines = fresh.undefines;
                readSelection();
                requestReload();
            }
        }
        if (Keys.togglePressed()) {
            config.enabled = !config.enabled;
            if (!configUnreadable) {
                config.save(configFile);
            }
            pendingMessage = on() ? "enabled" : config.enabled ? "enabled, but shaders are switched off in Iris" : "disabled";
            // Block IDs live in the chunk meshes: they follow the pack on and off.
            if (on() && runner != null) {
                BlockIds.install(activeTable);
            } else {
                BlockIds.clear();
            }
        }
        boolean testOpens = !SCREEN_TEST.isEmpty() && ++framesForScreenTest == 300;
        Minecraft mc = Minecraft.getInstance();
        if ((Keys.menuPressed() || testOpens && SCREEN_TEST.equals("open")) && mc.gui.screen() == null) {
            mc.gui.setScreen(new PackScreen(null, this));
        }
        if (testOpens && SCREEN_TEST.startsWith("pick:")) {
            choose(SCREEN_TEST.substring(5), true);
        }
        // -Dafterglow.packScreen=patch:PACK|NAME applies a patch as the screen would, then opens the screen.
        if (testOpens && SCREEN_TEST.startsWith("patch:") && SCREEN_TEST.contains("|")) {
            String[] parts = SCREEN_TEST.substring(6).split("\\|", 2);
            AfterglowMod.LOGGER.info("Applying patch {} of {}: {}", parts[1], parts[0], applyPatch(parts[0], parts[1]) ? "done" : "failed");
            mc.gui.setScreen(new PackScreen(null, this));
        }
        if (testOpens && SCREEN_TEST.equals("options") && mc.gui.screen() == null && hasOptions()) {
            mc.gui.setScreen(optionsScreen(null));
        }
        if (testOpens && SCREEN_TEST.startsWith("page:") && mc.gui.screen() == null && hasOptions()
                && loadedScreens.page(SCREEN_TEST.substring(5)) != null) {
            mc.gui.setScreen(new PackPagesScreen(null, edits(), SCREEN_TEST.substring(5)));
        }
        if (testOpens && SCREEN_TEST.equals("profile") && hasOptions()) {
            OptionEdits edits = edits();
            edits.nextProfile();
            AfterglowMod.LOGGER.info("The next profile is {}", edits.profileText());
            edits.apply();
        }
        if (testOpens && SCREEN_TEST.startsWith("option:") && hasOptions()) {
            // NAME=VALUE: every other option stays as it is.
            java.util.Map<String, String> values = new java.util.LinkedHashMap<>();
            for (dev.afterglow.core.PackOptions.Option option : loadedOptions) {
                values.put(option.name(), optionValue(option));
            }
            String[] pair = SCREEN_TEST.substring(7).split("=", 2);
            values.put(pair[0], pair[1]);
            applyOptions(values);
        }
    }

    // ---- the shader pack screen ----

    /**
     * Opens the shader pack screen over a menu outside the level (the title screen, the pause menu) when the
     * menu key is what was pressed; in a world with no screen open, the key is polled each frame instead.
     */
    public boolean menuKeyPressed(net.minecraft.client.gui.screens.Screen over, net.minecraft.client.input.KeyEvent event) {
        // With Iris running packs (OpenGL) the key is Iris's alone.
        if (standingBy || !Keys.isMenuKey(event)) {
            return false;
        }
        Minecraft.getInstance().gui.setScreen(new PackScreen(over, this));
        return true;
    }

    /** True when Iris is installed and runs packs (OpenGL): its screens and keys are the ones in use. */
    public boolean irisRunsPacks() {
        return standingBy;
    }

    /** True when Iris is installed but stood aside for Vulkan: Afterglow's screens then stand in for Iris's. */
    public boolean replacesIris() {
        return IrisCompat.INSTALLED && !standingBy;
    }

    /** "Vulkan" or "OpenGL", and the graphics card: for bug reports and the F3 screen. */
    public String rendererName() {
        String api = dev.afterglow.mod.vulkan.VulkanExtras.device() != null ? "Vulkan" : "OpenGL";
        try {
            com.mojang.renderpearl.api.device.DeviceInfo info = com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo();
            return api + " (" + info.name() + ", driver " + info.driverInfo() + ")";
        } catch (RuntimeException | LinkageError e) {
            return api;
        }
    }

    /**
     * Lines for the F3 screen: the pack and whether it runs, the renderer, the render scale, the native passes, and
     * with -Dafterglow.frameTimes the last averages. Nothing while Iris runs packs (OpenGL): Iris shows its own.
     */
    public List<String> debugLines() {
        if (standingBy) {
            return List.of();
        }
        List<String> lines = new java.util.ArrayList<>();
        String pack = packName.isEmpty() ? "none" : dev.afterglow.core.BuiltinPack.isBuiltin(packName) ? "Afterglow Default" : packName;
        String state = !on() ? "off" : problem() != null ? (runner != null ? "fallback" : "not running") : runner != null ? "on" : "idle";
        lines.add("[Afterglow] " + pack + " (" + state + ")" + (safeStart ? ", safe start" : ""));
        lines.add("[Afterglow] " + (dev.afterglow.mod.vulkan.VulkanExtras.device() != null ? "Vulkan" : "OpenGL")
            + (dev.afterglow.mod.vulkan.VulkanExtras.supported() ? ", pack images available" : ""));
        if (runner != null && on()) {
            double scale = renderScale();
            if (scale < 1) {
                lines.add(String.format(java.util.Locale.ROOT, "[Afterglow] render scale %.2f%s", scale, taauActive() ? ", TAAU" : ""));
            }
            List<String> running = runner.passesRunning();
            if (!running.isEmpty()) {
                lines.add("[Afterglow] native passes: " + String.join(", ", running));
            }
            if (!runner.passesNotMade().isEmpty()) {
                lines.add("[Afterglow] passes off: " + String.join(", ", runner.passesNotMade()));
            }
        }
        if (FrameTimer.ENABLED) {
            String times = timer.lastReport();
            if (times != null) {
                lines.add("[Afterglow] " + times);
            }
        }
        return lines;
    }

    /** Whether the screen is the shader pack screen. */
    public boolean isPackScreen(net.minecraft.client.gui.screens.Screen screen) {
        return screen instanceof PackScreen;
    }

    /** The shader pack screen, for a button on another screen. */
    public net.minecraft.client.gui.screens.Screen packScreen(net.minecraft.client.gui.screens.Screen parent) {
        return new PackScreen(parent, this);
    }

    /** The packs in the shaderpacks folder. */
    List<String> availablePacks() {
        List<String> found = dev.afterglow.core.PackList.find(shaderpacks);
        if (dev.afterglow.mod.vulkan.VulkanExtras.device() == null) {
            return found;
        }
        List<String> all = new java.util.ArrayList<>(found.size() + 1);
        all.add(dev.afterglow.core.BuiltinPack.NAME);
        all.addAll(found);
        return all;
    }

    /** Opens a pack by the name it is chosen by: the built-in pack from the mod, any other from shaderpacks/. */
    private PackFiles openPack(String name) throws IOException, PackException {
        if (dev.afterglow.core.BuiltinPack.isBuiltin(name)) {
            if (breakBuiltin()) {
                throw new PackException("broken on purpose (-Dafterglow.breakBuiltin)", null, 0);
            }
            java.nio.file.Path root = BuiltinPackFiles.root();
            if (root == null) {
                throw new PackException("the built-in pack is missing from this copy of Afterglow", null, 0);
            }
            return PackFiles.open(root);
        }
        return PackFiles.openNamed(shaderpacks, name);
    }

    /** The shaderpacks folder in the game directory. */
    java.nio.file.Path shaderpacksFolder() {
        return shaderpacks;
    }

    /** The pack in use, by its name in the shaderpacks folder; empty for none. */
    String currentPack() {
        return packName;
    }

    boolean shadersOn() {
        return on();
    }

    /** True when the pack in use has options to show. They are read from its files if no world has loaded it. */
    boolean hasOptions() {
        readOptions();
        return !packName.isEmpty() && optionsOf.equals(packName) && !loadedOptions.isEmpty();
    }

    /** Reads the options of the pack in use without loading it, for the screens outside a world. */
    private void readOptions() {
        if (packName.isEmpty() || optionsOf.equals(packName)) {
            return;
        }
        try (PackFiles files = openPack(packName)) {
            setOptions(dev.afterglow.core.PackOptions.read(files), files);
        } catch (IOException | PackException | RuntimeException e) {
            AfterglowMod.LOGGER.warn("Could not read the options of {}", packName, e);
        }
    }

    private void setOptions(dev.afterglow.core.PackOptions packOptions, PackFiles files) throws IOException {
        loadedPackOptions = packOptions;
        loadedOptions = packOptions.options();
        loadedValues = packOptions.check(options).accepted();
        loadedLabels = dev.afterglow.core.PackLabels.read(files);
        loadedScreens = dev.afterglow.core.PackScreens.parse(files.read("shaders/shaders.properties").orElse(null));
        loadedKinds = dev.afterglow.core.OptionKinds.parse(files.read("shaders/shaders.properties").orElse(null), loadedOptions);
        loadedTracks = dev.afterglow.core.SliderTracks.parse(files.read("shaders/shaders.properties").orElse(null), loadedOptions);
        optionsOf = packName;
    }

    private dev.afterglow.core.OptionKinds loadedKinds = dev.afterglow.core.OptionKinds.NONE;
    private dev.afterglow.core.SliderTracks loadedTracks = dev.afterglow.core.SliderTracks.NONE;

    boolean isMood(String option) {
        return loadedKinds.isMood(option);
    }

    /** Sends values (the options set away from their defaults) to the running pack's live uniforms. */
    private void pushLive(java.util.Map<String, String> values) {
        if (runner == null || fallback || loadedCompiled == null || !optionsOf.equals(packName)) {
            return;
        }
        java.util.Map<String, String> defaults = new java.util.HashMap<>();
        loadedOptions.forEach(o -> defaults.put(o.name(), o.defaultValue()));
        runner.setLive(dev.afterglow.core.LiveOptions.values(loadedCompiled.customUniforms().liveNames(), values, defaults));
    }

    /** The screens show these values: mood options take effect in the world at once, nothing is saved. */
    void previewLive(java.util.Map<String, String> values) {
        pushLive(values);
    }

    /** The screens are closed: the world goes back to the applied values. */
    void endPreview() {
        pushLive(loadedValues);
    }

    /**
     * Changes made on the options screens and not applied: kept when the screens are closed, until Apply, another
     * pack or a patch is chosen, or the game closes.
     */
    private OptionEdits keptEdits;

    /** The loaded pack's options as the screens change them: the ones kept from before, if they are this pack's. */
    OptionEdits edits() {
        if (keptEdits == null || !keptEdits.packName.equals(packName)) {
            keptEdits = new OptionEdits(this, packName, loadedOptions, loadedValues, loadedLabels, loadedScreens, loadedTracks);
        }
        return keptEdits;
    }

    /** True when the pack in use has option changes on its screens that are not applied. */
    boolean hasUnappliedEdits() {
        return keptEdits != null && keptEdits.packName.equals(packName) && optionsOf.equals(packName) && keptEdits.pending();
    }

    /** The pack's own main options screen when it lays one out, else the list of all its options. */
    net.minecraft.client.gui.screens.Screen optionsScreen(net.minecraft.client.gui.screens.Screen parent) {
        OptionEdits edits = edits();
        return edits.screens.hasPages() ? new PackPagesScreen(parent, edits, dev.afterglow.core.PackScreens.MAIN)
            : new PackOptionsScreen(parent, edits, true);
    }

    /** What an option of the loaded pack is set to. */
    String optionValue(dev.afterglow.core.PackOptions.Option option) {
        return loadedValues.getOrDefault(option.name(), option.defaultValue());
    }

    /**
     * Takes every option's value from the options screen. What differs from the pack's default is kept: in the
     * file Iris keeps a pack's options in when Iris is installed, and under "options" in afterglow.json otherwise.
     */
    void applyOptions(java.util.Map<String, String> values) {
        java.util.Map<String, String> changed = new java.util.LinkedHashMap<>();
        for (dev.afterglow.core.PackOptions.Option option : loadedOptions) {
            String value = values.get(option.name());
            if (value != null && !value.equals(option.defaultValue()) && option.allowed().contains(value)) {
                changed.put(option.name(), value);
            }
        }
        if (changed.equals(loadedValues)) {
            return;
        }
        // An option set on the screen is no longer set by hand as well, wherever it is kept.
        java.util.Map<String, String> kept = dev.afterglow.core.BuiltinPack.isBuiltin(packName) ? config.builtinOptions
            : config.options;
        for (dev.afterglow.core.PackOptions.Option option : loadedOptions) {
            kept.remove(option.name());
        }
        if (IrisCompat.INSTALLED && selection != null && !dev.afterglow.core.BuiltinPack.isBuiltin(packName)) {
            try {
                IrisSelection.writeOptions(shaderpacks, packName, changed);
            } catch (IOException | RuntimeException e) {
                AfterglowMod.LOGGER.error("Could not write the options of {} for Iris", packName, e);
                pendingMessage = "the options could not be saved for Iris: " + e.getMessage() + " (see the log)";
                return;
            }
        } else {
            kept.putAll(changed);
        }
        if (!configUnreadable) {
            config.save(configFile);
        }
        readSelection();
        // Known now, not only once a world loads the pack again.
        java.util.Map<String, String> before = loadedValues;
        loadedValues = loadedPackOptions.check(options).accepted();
        // Mood options reach the shaders as live uniforms: when only they changed, the pack keeps running.
        boolean onlyMood = true;
        for (dev.afterglow.core.PackOptions.Option option : loadedOptions) {
            String was = before.getOrDefault(option.name(), option.defaultValue());
            String now = loadedValues.getOrDefault(option.name(), option.defaultValue());
            if (!was.equals(now) && !loadedKinds.isMood(option.name())) {
                onlyMood = false;
            }
        }
        if (onlyMood && runner != null && !fallback) {
            pushLive(loadedValues);
        } else {
            requestReload();
        }
    }

    // ---- patches ----

    /** The patches kept for every pack. */
    dev.afterglow.core.PatchStore patches() {
        return patchStore;
    }

    /** The name of the patch last applied to the pack in use, or null when its options are not from one. */
    String activePatch() {
        return !config.patch.isEmpty() && config.patchPack.equals(packName) && !packName.isEmpty() ? config.patch : null;
    }

    /** Marks the patch as the one the pack in use runs; null for none. */
    void setActivePatch(String name) {
        config.patch = name == null ? "" : name;
        config.patchPack = name == null ? "" : packName;
        if (!configUnreadable) {
            config.save(configFile);
        }
    }

    /** What the options of the pack in use are set to, of those away from the pack's defaults; empty if unknown. */
    java.util.Map<String, String> currentSettings() {
        readOptions();
        if (!optionsOf.equals(packName)) {
            return java.util.Map.of();
        }
        return dev.afterglow.core.Patch.settings(loadedValues, loadedOptions);
    }

    /** True when the options of the pack in use have been changed since its patch was applied or saved. */
    boolean patchModified() {
        String name = activePatch();
        if (name == null) {
            return false;
        }
        dev.afterglow.core.Patch patch = patchStore.find(packName, name);
        // Read first: it reads the pack's options when nothing has yet.
        java.util.Map<String, String> current = currentSettings();
        return patch != null && !dev.afterglow.core.Patch.settings(patch.values(), loadedOptions).equals(current);
    }

    /**
     * Runs the pack with the patch's options: what the patch sets that the pack has, and every other option at
     * its default. False, with nothing changed but the choice, when the patch or the pack's options cannot be read.
     */
    boolean applyPatch(String pack, String name) {
        dev.afterglow.core.Patch patch = patchStore.find(pack, name);
        if (patch == null) {
            return false;
        }
        choose(pack, true);
        readOptions();
        if (!optionsOf.equals(packName) || !packName.equals(pack)) {
            return false;
        }
        applyOptions(patch.values());
        setActivePatch(patch.name());
        // The patch's options replace whatever was being changed on the screens.
        keptEdits = null;
        return true;
    }

    /** A pack's options and their labels, read from its files whether or not it is in use; null when unreadable. */
    record OptionCatalog(List<dev.afterglow.core.PackOptions.Option> options, dev.afterglow.core.PackLabels labels) {}

    OptionCatalog catalog(String pack) {
        if (pack.equals(packName) && optionsOf.equals(packName)) {
            return new OptionCatalog(loadedOptions, loadedLabels);
        }
        try (PackFiles files = openPack(pack)) {
            return new OptionCatalog(dev.afterglow.core.PackOptions.read(files).options(), dev.afterglow.core.PackLabels.read(files));
        } catch (IOException | PackException | RuntimeException e) {
            AfterglowMod.LOGGER.warn("Could not read the options of {}", pack, e);
            return null;
        }
    }

    /** One line under the list: where the choice is kept. */
    String screenNote() {
        return IrisCompat.INSTALLED ? "The choice and the options are shared with Iris, which runs them on OpenGL"
            : "The choice and the options are kept in config/afterglow.json";
    }

    /**
     * Takes a choice made on the screen: kept in Iris's file when Iris is installed, so both mods run the same
     * pack, and in afterglow.json otherwise.
     */
    void choose(String pack, boolean enabled) {
        boolean packChanged = !pack.equals(packName);
        boolean wasOn = on();
        config.enabled = enabled;
        if (packChanged) {
            fallbackFor = null;
            // A patch is for one pack: another pack runs its own options.
            config.patch = "";
            config.patchPack = "";
            keptEdits = null;
        }
        boolean builtin = dev.afterglow.core.BuiltinPack.isBuiltin(pack);
        if (IrisCompat.INSTALLED && !builtin) {
            try {
                IrisSelection.write(irisFile, pack, enabled);
            } catch (IOException | RuntimeException e) {
                AfterglowMod.LOGGER.error("Could not write {}", irisFile, e);
                pendingMessage = "the choice could not be saved for Iris: " + e.getMessage() + " (see the log)";
                return;
            }
            config.builtinOverIris = false;
        } else {
            config.pack = pack;
            config.builtinOverIris = IrisCompat.INSTALLED && builtin;
        }
        if (!configUnreadable) {
            config.save(configFile);
        }
        readSelection();
        if (packChanged) {
            requestReload();
        } else if (on() != wasOn) {
            pendingMessage = on() ? "enabled" : "disabled";
            // Block IDs live in the chunk meshes: they follow the pack on and off.
            if (on() && runner != null) {
                BlockIds.install(activeTable);
            } else {
                BlockIds.clear();
            }
        }
    }

    private boolean vulkanExtrasLogged;

    private void reload() {
        framesWithPack = 0;
        reloadRequested = false;
        // Set before anything can fail, so a failing pack is not reloaded every frame for the same dimension.
        String dimension = currentDimension();
        loadedDimension = dimension;
        closeRunner();
        String failedReason = fallbackFor;
        fallbackFor = null;
        fallback = false;
        if (failedReason != null && !packName.isEmpty() && !standingBy) {
            // Keeps the failure as the screen's problem line, with the built-in pack running.
            runFallback(dimension, failedReason);
            return;
        }
        problem = null;
        problemPack = packName;
        loadLog = new LoadLog(packName);
        // The built-in pack runs on Vulkan only: chosen on OpenGL (a new install's default), it is no pack.
        boolean vulkan = dev.afterglow.mod.vulkan.VulkanExtras.device() != null;
        if (dev.afterglow.core.BuiltinPack.runnable(packName, vulkan).isEmpty() || standingBy || safeStart && !on()) {
            // After a safe start the pack is not even compiled: compiling may be what took the game down.
            activeTable = BlockProperties.EMPTY;
            BlockIds.clear();
            return;
        }
        boolean supported = dev.afterglow.mod.vulkan.VulkanExtras.supported();
        if (!vulkanExtrasLogged) {
            vulkanExtrasLogged = true;
            AfterglowMod.LOGGER.info("Vulkan storage writes from shaders: {}; a pack's own images and compute programs are {}",
                supported, supported ? "available" : "not available");
        }
        // A pack whose images failed during a frame is loaded again without them; any other reload tries them again.
        if (!keepImagesRefused) {
            imagesRefused = false;
        }
        keepImagesRefused = false;
        refusedPasses.clear();
        boolean customImages = supported && !imagesRefused;
        packUsesImages = false;
        packWantsBuffers = false;
        loadStarted = System.nanoTime();
        try {
            crashGuard.loading(packName);
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not write config/afterglow/crash-guard.txt", e);
        }
        try {
            loadPack(packName, options, dimension, customImages);
            String trouble = customImages ? imagesTrouble() : null;
            if (trouble != null) {
                retryWithoutImages(dimension, trouble);
            } else if (runner != null && !runner.passesNotMade().isEmpty()) {
                retryWithoutPasses(dimension, customImages);
            }
        } catch (PackException | IOException | RuntimeException | LinkageError e) {
            // LinkageError: the shader validator's native library could not be loaded.
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            // With custom images Afterglow also presents itself as Iris: a failure may be in either, and the pack
            // is tried again as it ran before both existed.
            if (customImages) {
                AfterglowMod.LOGGER.warn("Pack {} failed with its own images and as Iris", packName, e);
                retryWithoutImages(dimension, reason);
            } else {
                fail(reason, e);
            }
        }
    }

    /** Set by loadPack: whether the pack read declared images or compute programs (so a failure may be theirs). */
    private boolean packUsesImages;
    /** Set by loadPack: whether the pack also asks for storage buffers, which Afterglow does not provide. */
    private boolean packWantsBuffers;
    /** True while the pack runs without its own images because they failed. */
    private boolean imagesRefused;
    /** Set when images failed during a frame: the reload that follows keeps them off. */
    private boolean keepImagesRefused;
    private CompiledPack loadedCompiled;
    /** True when the pack running now was loaded with custom images and as Iris. */
    private boolean loadedWithImages;

    /** Why the pack just loaded did not get everything it asked for with its images, or null. */
    private String imagesTrouble() {
        if (runner == null || loadedCompiled == null) {
            return null;
        }
        if (loadedCompiled.computeError() != null) {
            return loadedCompiled.computeError();
        }
        if (loadedCompiled.beginError() != null) {
            return loadedCompiled.beginError();
        }
        if (loadedCompiled.passComputeError() != null) {
            return loadedCompiled.passComputeError();
        }
        // A pack that loses its begin, prepare or fragment shadowcomp programs keeps its images: it ran with them
        // before those programs were read at all. Its setup programs are compute programs like the three above.
        if (loadedCompiled.setupError() != null) {
            return loadedCompiled.setupError();
        }
        if (loadedCompiled.gbufferError() != null) {
            return loadedCompiled.gbufferError();
        }
        if (loadedCompiled.shadowError() != null) {
            return loadedCompiled.shadowError();
        }
        return runner.shadowFailure();
    }

    private void retryWithoutImages(String dimension, String reason) {
        closeRunner();
        imagesRefused = true;
        boolean buffers = packWantsBuffers;
        AfterglowMod.LOGGER.warn("Pack {} runs without its own images: {}", packName, reason);
        problem = null;
        // The first attempt's lines ("Loaded with ...", what it ran without) no longer hold: the log starts again.
        loadLog = new LoadLog(packName);
        try {
            loadPack(packName, options, dimension, false);
            pendingMessage = withoutImagesNote(reason, buffers);
            problem = problem == null ? "Runs without its own images: " + reason : problem;
            note(packName, LoadLog.Level.WARN, "Runs without its own images: " + reason);
        } catch (PackException | IOException | RuntimeException | LinkageError e) {
            fail(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }

    /**
     * Native passes the pack asked for that the device could not make: its programs were compiled with their macros
     * defined, so they would read passes that never run (the built-in pack's Cumulus would be missing). Loaded again,
     * once, with them refused, so the pack takes its own path without them (Cumulus from the 2D noise).
     */
    private final java.util.Set<String> refusedPasses = new java.util.HashSet<>();

    private void retryWithoutPasses(String dimension, boolean customImages) {
        java.util.List<String> notMade = runner.passesNotMade();
        String reason = runner.nativePassFailure();
        closeRunner();
        refusedPasses.addAll(notMade);
        AfterglowMod.LOGGER.warn("Pack {} runs without Afterglow's {} pass{}: {}", packName, String.join(", ", notMade),
            notMade.size() == 1 ? "" : "es", reason);
        loadLog = new LoadLog(packName);
        try {
            loadPack(packName, options, dimension, customImages);
            pendingMessage = "loaded " + packName + " without Afterglow's " + String.join(", ", notMade) + " pass"
                + (notMade.size() == 1 ? "" : "es") + ": " + reason + " (see the log)";
            note(packName, LoadLog.Level.WARN, "Runs without Afterglow's " + String.join(", ", notMade) + " pass"
                + (notMade.size() == 1 ? "" : "es") + ": " + reason);
        } catch (PackException | IOException | RuntimeException | LinkageError e) {
            fail(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }

    private String withoutImagesNote(String reason, boolean buffers) {
        String what = packUsesImages
            ? " without its own images (colored lighting and the like are off; the pack may say so on screen too): "
            : " without its Iris-only parts: ";
        return "loaded " + packName + what + reason
            + (buffers ? "; its storage buffers are off too" : "") + " (see the log)";
    }

    /**
     * A failure during a frame. When the pack runs with its own images, they are the likely cause: the pack is loaded
     * again without them on the next frame. Otherwise the pack stops.
     */
    private void failOrDropImages(String reason, Throwable cause) {
        if (runner != null && loadedWithImages && !imagesRefused) {
            AfterglowMod.LOGGER.warn("Pack {} stopped with its own images; loading it without them", packName, cause);
            boolean buffers = packWantsBuffers;
            closeRunner();
            imagesRefused = true;
            keepImagesRefused = true;
            reloadRequested = true;
            pendingMessage = withoutImagesNote(reason, buffers);
            return;
        }
        fail(reason, cause);
    }

    /**
     * Reads, compiles and starts a pack: the one chosen, or the built-in pack in its place. customImages decides
     * whether it is told it has its own images. Only the chosen pack's options are shown on the screens.
     */
    private void loadPack(String name, java.util.Map<String, String> overrides, String dimension, boolean customImages)
            throws PackException, IOException {
        loadedCompiled = null;
        loadedWithImages = customImages;
        try (PackFiles files = openPack(name);
             ShadercValidator validator = new ShadercValidator()) {
            long start = System.nanoTime();
            ShaderPack pack = ShaderPackLoader.load(name, files,
                new LoadContext(dimension, overrides, StandardMacros.build(config, customImages),
                    java.util.Set.copyOf(refusedPasses)));
            if (customImages) {
                packUsesImages = !pack.images().images().isEmpty() || !pack.computePrograms().isEmpty();
                packWantsBuffers = !pack.images().buffers().isEmpty();
            }
            long readMs = (System.nanoTime() - start) / 1_000_000;
            // Logged here, not after compiling: a pack that then fails must still say what was ignored or passed through.
            for (String warning : pack.warnings()) {
                AfterglowMod.LOGGER.warn("Pack {}: {}", name, warning);
                note(name, LoadLog.Level.WARN, warning);
            }
            // The options are known once the pack is read: report them even if a program then fails to compile,
            // because switching an option off is how a player gets past a feature Afterglow lacks.
            if (name.equals(packName)) {
                writeOptionReport(pack);
                setOptions(pack.options(), files);
            }
            List<String> rejected = pack.warnings().stream().filter(w -> w.startsWith("option ")).toList();
            if (!rejected.isEmpty()) {
                pendingWarning = rejected.size() == 1 ? rejected.get(0)
                    : rejected.size() + " option overrides were ignored; " + rejected.get(0) + " (see the log)";
            }
            CompiledPack compiled;
            TimedValidator timed = new TimedValidator(validator);
            try {
                compiled = PackCompiler.compile(pack, timed, VanillaIncludes.load());
            } finally {
                AfterglowMod.LOGGER.info("Read pack {} for {} (folder '{}') in {} ms ({} ms reading, the rest rewriting and validating; {} sources validated in {} ms of processor time, {} repeats)",
                    name, dimension, pack.folder(), (System.nanoTime() - start) / 1_000_000, readMs,
                    timed.validated.get(), timed.nanos.get() / 1_000_000, timed.repeats.get());
            }
            loadedCompiled = compiled;
            runner = PassRunner.create(compiled, ++generation);
            if (name.equals(packName)) {
                pushLive(loadedValues);
            }
            activeTable = compiled.blockProperties();
            activeEntityIds = compiled.entityIds();
            if (on()) {
                BlockIds.install(activeTable);
            } else {
                BlockIds.clear();
            }
            for (String warning : compiled.warnings()) {
                if (pack.warnings().contains(warning)) {
                    continue;
                }
                AfterglowMod.LOGGER.warn("Pack {}: {}", name, warning);
                note(name, LoadLog.Level.WARN, warning);
            }
            for (String warning : compiled.blockProperties().warnings()) {
                AfterglowMod.LOGGER.warn("Pack {}: {}", name, warning);
                note(name, LoadLog.Level.WARN, "block.properties: " + warning);
            }
            if (!compiled.unknownUniforms().isEmpty()) {
                AfterglowMod.LOGGER.warn("Pack {} reads uniforms Afterglow does not provide (they are zero): {}",
                    name, compiled.unknownUniforms());
                note(name, LoadLog.Level.WARN, "Reads uniforms Afterglow does not provide (zero): "
                    + String.join(", ", compiled.unknownUniforms()));
            }
            AfterglowMod.LOGGER.info("Loaded pack {} with {} programs", name, compiled.programs().size());
            note(name, LoadLog.Level.OK, "Loaded with " + compiled.programs().size() + " programs in "
                + (System.nanoTime() - start) / 1_000_000 + " ms");
            pendingMessage = "loaded " + name;
            if (compiled.gbufferError() != null) {
                AfterglowMod.LOGGER.warn("Pack {} runs without its gbuffer programs: {}", name, compiled.gbufferError());
                pendingMessage = "loaded " + name + " without its gbuffer programs: " + compiled.gbufferError()
                    + " (see the log)";
                problem = "Runs without its gbuffer programs: " + compiled.gbufferError();
                note(name, LoadLog.Level.WARN, problem);
            }
            String shadowProblem = compiled.shadowError() != null ? compiled.shadowError() : runner.shadowFailure();
            if (shadowProblem != null) {
                AfterglowMod.LOGGER.warn("Pack {} runs without its shadow pass: {}", name, shadowProblem);
                pendingMessage = "loaded " + name + " without its shadow pass: " + shadowProblem + " (see the log)";
                problem = problem == null ? "Runs without its shadow pass: " + shadowProblem
                    : problem + "; and without its shadow pass: " + shadowProblem;
                note(name, LoadLog.Level.WARN, "Runs without its shadow pass: " + shadowProblem);
            }
            // Programs left out one group at a time: the pack runs, and says what it runs without.
            String[][] leftOut = {
                {"its begin and prepare programs", compiled.prepareError()},
                {"its setup programs", compiled.setupError()},
                {"its fragment shadowcomp programs", compiled.shadowcompFragmentError()}};
            for (String[] group : leftOut) {
                if (group[1] != null) {
                    AfterglowMod.LOGGER.warn("Pack {} runs without {}: {}", name, group[0], group[1]);
                    pendingMessage = "loaded " + name + " without " + group[0] + ": " + group[1] + " (see the log)";
                    problem = problem == null ? "Runs without " + group[0] + ": " + group[1]
                        : problem + "; and without " + group[0] + ": " + group[1];
                    note(name, LoadLog.Level.WARN, "Runs without " + group[0] + ": " + group[1]);
                }
            }
            noteTaauFailure();
        }
    }

    /** A TAAU failure reaches the log, the chat line and the pack screen's problem line once. */
    private void noteTaauFailure() {
        String taauProblem = runner == null ? null : runner.takeNewTaauFailure();
        if (taauProblem != null) {
            pendingMessage = "pack " + packName + ": " + taauProblem + " (see the log)";
            problem = problem == null ? taauProblem : problem + "; " + taauProblem;
            note(packName, LoadLog.Level.WARN, taauProblem);
        }
        String passProblem = runner == null ? null : runner.takeNewNativePassFailure();
        if (passProblem != null) {
            pendingMessage = "pack " + packName + ": " + passProblem + " (see the log)";
            problem = problem == null ? passProblem : problem + "; " + passProblem;
            note(packName, LoadLog.Level.WARN, passProblem);
        }
    }

    private void fail(String reason, Throwable cause) {
        closeRunner();
        activeTable = BlockProperties.EMPTY;
        BlockIds.clear();
        AfterglowMod.LOGGER.error("Pack {} failed: {}", packName, reason, cause);
        pendingMessage = "pack " + packName + " failed: " + reason + " (see the log)";
        problem = "Failed: " + reason;
        problemPack = packName;
        note(packName, LoadLog.Level.ERROR, problem);
        // The built-in pack runs in its place from the next reload, which may be this frame's: never mid-frame.
        if (dev.afterglow.core.BuiltinPack.fallsBackFrom(packName, fallback, dev.afterglow.mod.vulkan.VulkanExtras.device() != null)) {
            fallbackFor = reason;
            reloadRequested = true;
        }
    }

    private boolean screenshotOptionsApplied;

    /** -Dafterglow.renderScale=0.5 forces a scale for any pack, to try it out. */
    private static final double FORCED_SCALE = Double.parseDouble(System.getProperty("afterglow.renderScale", "0"));

    /** Whether TAAU runs this frame: the level is then drawn with its jitter. */
    public boolean taauActive() {
        return runner != null && on() && loadedCompiled != null && dev.afterglow.mod.vulkan.VulkanExtras.device() != null
            && runner.taauRunning();
    }

    /** The scale the level is drawn at this frame: below 1 only while a pack runs on Vulkan and asks for it. */
    public double renderScale() {
        if (runner == null || !on() || loadedCompiled == null || dev.afterglow.mod.vulkan.VulkanExtras.device() == null) {
            return 1.0;
        }
        if (runner.taauFailure() != null) {
            return 1.0;
        }
        return FORCED_SCALE > 0 ? FORCED_SCALE : loadedCompiled.nativePasses().scale();
    }

    /**
     * -Dafterglow.screenshotOptions="NAME=value,OTHER=value" applies options as the Apply button does, once the pack
     * runs: to see in a picture, unattended, that mood options change the running pack without a reload.
     */
    private void applyScreenshotOptions() {
        String spec = System.getProperty("afterglow.screenshotOptions");
        if (spec == null || spec.isBlank()) {
            return;
        }
        java.util.Map<String, String> values = new java.util.LinkedHashMap<>(loadedValues);
        for (String pair : spec.split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                values.put(pair.substring(0, eq).strip(), pair.substring(eq + 1).strip());
            }
        }
        AfterglowMod.LOGGER.info("Applying options for the picture: {}", spec);
        applyOptions(values);
    }

    /** Set when a chosen pack failed: the next reload runs the built-in pack in its place, once. */
    private String fallbackFor;
    /** True while the built-in pack runs in place of a chosen pack that failed. */
    private boolean fallback;

    boolean runningFallback() {
        return fallback;
    }

    /** -Dafterglow.breakBuiltin=true: the built-in pack fails to load, to check the last resort. */
    private static boolean breakBuiltin() {
        return Boolean.getBoolean("afterglow.breakBuiltin");
    }

    /** Runs the built-in pack in place of the chosen one that failed for reason; if it fails too, no pack runs. */
    private void runFallback(String dimension, String reason) {
        loadStarted = System.nanoTime();
        try {
            crashGuard.loading(dev.afterglow.core.BuiltinPack.NAME);
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not write config/afterglow/crash-guard.txt", e);
        }
        try {
            loadPack(dev.afterglow.core.BuiltinPack.NAME, java.util.Map.of(), dimension, dev.afterglow.mod.vulkan.VulkanExtras.supported());
            fallback = true;
            AfterglowMod.LOGGER.warn("Pack {} failed; Afterglow Default runs in its place", packName);
            pendingMessage = "pack " + packName + " failed: " + reason + "; running Afterglow Default instead (see the log)";
            problem = "Failed: " + reason + ". Afterglow Default runs in its place.";
            problemPack = packName;
            note(packName, LoadLog.Level.INFO, "Afterglow Default runs in its place.");
        } catch (PackException | IOException | RuntimeException | LinkageError e) {
            AfterglowMod.LOGGER.error("The built-in pack failed as well", e);
            closeRunner();
            activeTable = BlockProperties.EMPTY;
            BlockIds.clear();
            pendingMessage = "pack " + packName + " failed, and Afterglow Default as well (see the log)";
            problem = "Failed: " + reason + ". Afterglow Default failed as well.";
            problemPack = packName;
            note(packName, LoadLog.Level.ERROR, "Afterglow Default failed as well.");
        }
    }

    /** The load log of the pack in use, or null before it has been loaded: shown on the shader pack screen. */
    LoadLog loadLog() {
        LoadLog log = loadLog;
        return log != null && log.pack().equals(packName) ? log : null;
    }

    /**
     * Adds to the load log when it is pack's: the built-in pack loaded in a failed pack's place adds nothing. Display
     * only, so it never throws into the load.
     */
    private void note(String pack, LoadLog.Level level, String text) {
        LoadLog log = loadLog;
        if (log != null && log.pack().equals(pack)) {
            log.add(level, text);
        }
    }

    /** What went wrong when the pack in use was last loaded, or null: shown on the shader pack screen. */
    String problem() {
        return problemPack.equals(packName) ? problem : null;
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

    private void settleCrashGuard() {
        try {
            crashGuard.settled();
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not clear config/afterglow/crash-guard.txt", e);
        }
    }

    /** The game is quitting normally (Minecraft.stop): a pack still loading did not take it down. */
    public void quitting() {
        try {
            crashGuard.quit();
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not clear config/afterglow/crash-guard.txt", e);
        }
    }

    /**
     * Once per install, in the first world: where the shader pack screen is, and on OpenGL that Vulkan runs more of
     * Afterglow. With Iris running packs (OpenGL) Iris has the keys and the screen, so neither is shown.
     */
    private void showHints(Minecraft mc) {
        // In the world itself: not under the loading screen (where a toast would run out unseen) or a menu.
        if (hintsShown || mc.player == null || mc.gui.screen() != null || standingBy || AutoScreenshot.ENABLED
                || !SCREEN_TEST.isEmpty()) {
            return;
        }
        hintsShown = true;
        boolean changed = false;
        if (!config.welcomeShown) {
            config.welcomeShown = true;
            changed = true;
            Component key = Keys.menuKeyName();
            mc.gui.toastManager().addToast(new net.minecraft.client.gui.components.toasts.SystemToast(
                new net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId(8000L),
                Component.translatable("afterglow.hint.welcome.title"),
                key == null ? Component.translatable("afterglow.hint.welcome.noKey")
                    : Component.translatable("afterglow.hint.welcome", key)));
        }
        if (!config.openGlHintShown && dev.afterglow.mod.vulkan.VulkanExtras.device() == null) {
            config.openGlHintShown = true;
            changed = true;
            mc.gui.toastManager().addToast(new net.minecraft.client.gui.components.toasts.SystemToast(
                new net.minecraft.client.gui.components.toasts.SystemToast.SystemToastId(12000L),
                Component.translatable("afterglow.hint.openGl.title"), Component.translatable("afterglow.hint.openGl")));
            pendingNotices.add(Component.translatable("afterglow.hint.openGl.chat"));
        }
        if (changed && !configUnreadable) {
            config.save(configFile);
        }
    }

    private void showPendingMessage() {
        Minecraft mc = Minecraft.getInstance();
        showHints(mc);
        if (mc.player != null && !pendingNotices.isEmpty()) {
            for (Component notice : pendingNotices) {
                mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[Afterglow] ").append(notice));
            }
            pendingNotices.clear();
        }
        if (pendingMessage != null && mc.player != null) {
            mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[Afterglow] " + pendingMessage));
            pendingMessage = null;
        }
        if (pendingWarning != null && mc.player != null) {
            mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[Afterglow] " + pendingWarning));
            pendingWarning = null;
        }
    }

    private static String currentDimension() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? "minecraft:overworld" : mc.level.dimension().identifier().toString();
    }

    private void writeOptionReport(ShaderPack pack) {
        Path file = gameDir.resolve("config").resolve("afterglow-options.txt");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "# Pack: " + packName + "\n" + pack.options().report(pack.acceptedOverrides()),
                StandardCharsets.UTF_8);
        } catch (IOException e) {
            AfterglowMod.LOGGER.warn("Could not write {}", file, e);
        }
    }

    /** True while an enabled pack draws translucent terrain itself: the main pass then has a second stage. */
    public boolean wantsTranslucentStage() {
        return runner != null && on() && runner.hasTranslucentStage() && runner.buffersReady() && frameCamera != null;
    }

    /**
     * True while the game must take its classic transparency path: a pack's translucent terrain program can only
     * run in the main pass, which the game's order-independent path does not use for translucent terrain.
     */
    public boolean forcesClassicTransparency() {
        classicHookSeen = true;
        return runner != null && on() && runner.hasTranslucentStage();
    }

    /** True while an enabled pack asks for the game's clouds to be left out. */
    public boolean hidesClouds() {
        return runner != null && on() && runner.settings().cloudsOff();
    }

    /** True while an enabled pack draws its own shadow map: the game's round shadows under entities are left out, as Iris does. */
    public boolean hidesEntityShadows() {
        return runner != null && on() && runner.hasShadows();
    }

    public boolean hidesSun() {
        return runner != null && on() && runner.settings().sunOff();
    }

    public boolean hidesMoon() {
        return runner != null && on() && runner.settings().moonOff();
    }

    /** Called where the main pass is split: the deferred programs when there are any, else only the depth capture. */
    public void beforeTranslucents() {
        if (wantsDeferred()) {
            runDeferred();
        }
        if (runner != null && on() && runner.hasTranslucentStage() && !deferredCapturedDepth()) {
            try {
                runner.captureDepthBeforeTranslucents(frameCamera);
            } catch (RuntimeException e) {
                failDuringFrame("stopped while capturing depth for its translucent programs", e);
            }
        }
    }

    /** The deferred run captures the depth itself, unless it was skipped. */
    private boolean deferredCapturedDepth() {
        return deferredRan && !NO_PASS_SPLIT;
    }

    /** Whether the deferred programs still have to run this frame. */
    public boolean wantsDeferred() {
        return runner != null && on() && runner.hasDeferred() && runner.buffersReady() && !deferredRan
            && frameCamera != null;
    }

    /** Runs the deferred programs once per frame. Never throws: a failure turns the pack off after the frame. */
    public void runDeferred() {
        if (NO_PASS_SPLIT || !wantsDeferred()) {
            return;
        }
        deferredRan = true;
        deferredMissedFrames = 0;
        try {
            runner.runDeferred(frameCamera, false);
        } catch (RuntimeException e) {
            failDuringFrame("stopped while rendering its deferred programs", e);
        }
    }
}
