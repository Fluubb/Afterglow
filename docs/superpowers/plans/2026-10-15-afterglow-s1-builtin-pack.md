# Afterglow S1: Built-in Pack Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship "Afterglow Default", a shader pack built into the mod: the default for new installs, the fallback when a chosen pack fails on Vulkan, with five presets, live "mood" options that change without a recompile, and per-pass GPU timings.

**Architecture:** The pack is an ordinary OptiFine/Iris-style pack stored in the mod's resources and loaded through the existing `PackFiles` → `ShaderPackLoader` → `PackCompiler` → `PassRunner` path under the reserved name `afterglow:default`. Two engine additions: options marked `mood` in `shaders.properties` comment lines feed the custom-uniform pool from live values (no reload when only they change), and a Vulkan timestamp query pool times each pass. Everything else is pack content (GLSL 120, `shaders.properties`, `block.properties`, `lang/`).

**Tech Stack:** Java 25 bytecode built with JDK 26 (`export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`), Fabric, Minecraft 26.3 Vulkan backend, LWJGL 3.4.3 (Vulkan, shaderc), JUnit 5, GLSL 120 in OptiFine dialect.

**Spec:** `docs/superpowers/specs/2026-10-15-afterglow-s1-builtin-pack-design.md`

## Global Constraints

- Vulkan only: the built-in pack is never offered or loaded on the OpenGL backend.
- The built-in pack's name is the reserved string `afterglow:default` (a colon cannot occur in a Windows file name, so no folder or zip in `shaderpacks/` can collide). It is shown as "Afterglow Default".
- Pack sources live in `src/main/resources/assets/afterglow/builtin/afterglow-default/` and nowhere else. Core tests reach them through the system property `afterglow.builtin`.
- An option is `performance` unless a line `# afterglow.kind.NAME = mood` says otherwise. Mood options must not be read as macros by any GLSL file of the pack; only through `ag*` custom uniforms.
- Custom uniforms of the pack are named with the prefix `ag` (a custom uniform whose name is a standard uniform, such as `fogDensity`, is silently dropped by `CustomUniforms.parse`).
- Existing behaviour for third-party packs is unchanged; every existing test keeps passing (`./gradlew test`).
- In this shell heredocs with an apostrophe or backslashes break: write Java, GLSL and properties files with the Write tool.
- Commit messages follow the repo's style (an imperative sentence describing the change in plain words) and end with the session attribution lines from the system prompt.

## Decisions made while planning (not in the spec; confirm in review)

1. **Iris installed:** choosing the built-in pack is stored in `afterglow.json` (`pack = "afterglow:default"`, `builtinOverIris = true`) and Iris's `iris.properties` is left untouched, so Iris on OpenGL keeps running its own choice. Choosing any other pack clears `builtinOverIris`.
2. **Fallback runs with default options:** when a chosen pack fails and the built-in pack is loaded instead, it runs with its defaults (the High profile), not with the failed pack's option overrides.
3. **Mood preview:** on the options screens a mood option takes effect in the world as soon as it is changed (preview); it is saved only by Apply (as today); leaving the screens without Apply returns the world to the applied values while the edits are kept for next time (commit b555a5a's rule).
4. **Shared single defaults:** the pack's defaults equal the High profile.
5. **"SSR half resolution" on Medium** is realised as 12 ray steps instead of 32 (no separate half-resolution target in S1).
6. **Auto-exposure** reads the average of `colortex0`'s smallest mip each frame; no temporal smoothing target in S1.
7. **Normals** are packed into two 8-bit channels (octahedral); the 16-bit option in the spec is met as 2 x 8 bits.
8. **Option migration:** the pack carries `version.afterglow=1`; no migration code is written until an option is first renamed (there is nothing to migrate in version 1). Unknown or out-of-range saved values are already dropped with a logged warning by `PackOptions.check`.

## Review Focus

1. A player whose saved options name values that no longer exist after a pack update: they must fall back to the default with a log line, not fail the pack. → test in Task 4 (`OptionKindsTest.unknownValueOfMoodOptionFallsBackToDefault`) and existing `PackOptions.check` behaviour.
2. A mood option name that is also used directly as a macro in GLSL: a later live change would silently not apply. → `BuiltinPackTest.noShaderReadsAMoodMacro` (Task 12).
3. Iris installed with no `iris.properties`, with one, and with one naming a pack that is gone: the built-in choice must survive a restart in each case. → manual check list in Task 2, Step 7.
4. The built-in pack failing to compile on a driver (last resort): must end at vanilla with a reason and no reload loop. → `PackManager` code in Task 3 and manual check with `-Dafterglow.breakBuiltin=true` (Task 3, Step 5).
5. A pack with a `# afterglow.kind` line for an option it does not have, or a mood kind on an option with non-numeric values: warning, option stays performance. → `OptionKindsTest` (Task 4).

---

## File Structure

Core (`core/src/main/java/dev/afterglow/core/`):
- `BuiltinPack.java` (new): the reserved name and display name; `isBuiltin(String)`.
- `OptionKinds.java` (new): reads `# afterglow.kind.NAME = mood|performance` lines; which options are mood.
- `LiveOptions.java` (new): turns option values into the `double[]` the custom-uniform pool reads live.
- `CustomUniforms.java` (modify): identifiers naming a live option read the live array at evaluate time.
- `ShaderPackLoader.java` (modify): reads kinds, passes live names to `CustomUniforms.parse`.

Core tests (`core/src/test/java/dev/afterglow/core/`):
- `OptionKindsTest.java`, `LiveOptionsTest.java`, `CustomUniformsLiveTest.java` (new).
- `BuiltinPackTest.java` (new): loads and compiles the built-in pack at every preset and every performance value; lints mood macros.
- `core/build.gradle` (modify): system property `afterglow.builtin`.

Mod (`src/main/java/dev/afterglow/mod/`):
- `BuiltinPackFiles.java` (new): finds the pack inside the mod with Fabric.
- `PackManager.java` (modify): `openPack(name)`, built-in in `availablePacks()`, Iris rule, fallback, live values, mood-only apply without reload, preview.
- `AfterglowConfig.java` (modify): default `pack`, new `builtinOverIris`.
- `PackList.java`, `PackScreen.java` (modify): built-in row first, read from the mod, no folder actions for it.
- `OptionEdits.java`, `PackPagesScreen.java` (modify): mood preview and its end.
- `PassRunner.java` (modify): live values into the uniform write; timing marks.
- `vulkan/GpuTimer.java` (new): timestamp query pool, per-label averages logged with `-Dafterglow.frameTimes=true`.

Pack (`src/main/resources/assets/afterglow/builtin/afterglow-default/`):
- `shaders/shaders.properties`, `shaders/block.properties`, `shaders/lang/en_us.lang`
- `shaders/lib/`: `settings.glsl`, `uniforms.glsl`, `encode.glsl`, `distort.glsl`, `sky.glsl`, `lighting.glsl`, `fog.glsl`, `opaque.glsl`, `forward.glsl`
- programs: `shadow`, `gbuffers_basic`, `gbuffers_textured`, `gbuffers_terrain`, `gbuffers_entities`, `gbuffers_skybasic`, `gbuffers_skytextured`, `gbuffers_water`, `deferred`, `composite`, `composite1`, `composite2`, `final` (each `.vsh` + `.fsh`)

Program roles (all GLSL 120, OptiFine dialect):

| Program | Stage | Writes | Notes |
|---|---|---|---|
| `gbuffers_terrain`, `gbuffers_entities` (and by fallback `gbuffers_block`) | before deferred | `colortex0` albedo, `colortex1` normal+lightmap, `colortex2` material (alpha 1 = "deferred lights me") | via `lib/opaque.glsl` |
| `gbuffers_textured` (and by fallback hand, particles, weather, clouds, glint) and `gbuffers_basic` | any | `colortex0` lit colour | via `lib/forward.glsl`, leaves `colortex2.a` at its clear value 0 |
| `gbuffers_skybasic`, `gbuffers_skytextured` | sky | `colortex0` | |
| `gbuffers_water` | translucent | `colortex0` lit water, `colortex1` normal, `colortex2` water id | |
| `deferred` | after opaque | `colortex0` (+ `colortex5` copy when `WATER_REFRACTION`) | lights pixels with `colortex2.a > 0.5`, fogs them |
| `composite` | post | `colortex0` | water reflection/refraction, underwater fog, blindness/darkness |
| `composite1`, `composite2` | post, only with `BLOOM` | `colortex3` | bloom gather from `colortex0` mips, then blur |
| `final` | post | screen | exposure, ACES fit, grading, vignette, dither |

---

### Task 1: Built-in pack skeleton that loads and compiles in core

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/BuiltinPack.java`
- Create: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/shaders.properties`
- Create: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/gbuffers_basic.vsh`, `gbuffers_basic.fsh`, `final.vsh`, `final.fsh`
- Modify: `core/build.gradle` (test block)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces: `BuiltinPack.NAME` (`"afterglow:default"`), `BuiltinPack.DISPLAY_NAME` (`"Afterglow Default"`), `static boolean BuiltinPack.isBuiltin(String name)`; test helper `BuiltinPackTest.compile(Map<String,String> options)` returning `PackCompiler.CompiledPack`.

- [ ] **Step 1: Add the test property**

In `core/build.gradle`, inside `test { ... }`, after the `afterglow.testpacks` line add:

```groovy
    systemProperty 'afterglow.builtin', rootProject.file('src/main/resources/assets/afterglow/builtin/afterglow-default').absolutePath
```

- [ ] **Step 2: Write the failing test**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The pack built into Afterglow: it must load and compile as the mod would on Vulkan. */
class BuiltinPackTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.builtin"));

    static Map<String, String> macros() {
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", "260300");
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_OS_WINDOWS", "");
        macros.put("MC_GL_VENDOR_NVIDIA", "");
        macros.putAll(RenderStage.macros());
        macros.putAll(IrisFeatures.macros(true));
        return macros;
    }

    static PackCompiler.CompiledPack compile(Map<String, String> options) throws Exception {
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load(BuiltinPack.NAME, files,
                new LoadContext("minecraft:overworld", options, macros()));
            assertEquals(java.util.List.of(), loaded.warnings(), "warnings with " + options);
            PackCompiler.CompiledPack compiled = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            assertNull(compiled.gbufferError(), compiled.gbufferError());
            assertNull(compiled.shadowError(), compiled.shadowError());
            assertNull(compiled.computeError(), compiled.computeError());
            return compiled;
        }
    }

    @Test
    void loadsAndCompilesWithDefaults() throws Exception {
        compile(Map.of());
    }

    @Test
    void nameCannotBeAFileName() {
        assertTrue(BuiltinPack.isBuiltin("afterglow:default"));
        assertFalse(BuiltinPack.isBuiltin("afterglow-default"));
        assertFalse(BuiltinPack.isBuiltin(""));
    }
}
```

- [ ] **Step 3: Run it to see it fail**

Run: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"; ./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: compilation FAIL, `cannot find symbol: BuiltinPack`.

- [ ] **Step 4: Write `BuiltinPack`**

```java
package dev.afterglow.core;

/** The pack that comes with Afterglow. Its name holds a colon, so no file or folder in shaderpacks/ can have it. */
public final class BuiltinPack {
    public static final String NAME = "afterglow:default";
    public static final String DISPLAY_NAME = "Afterglow Default";

    private BuiltinPack() {}

    public static boolean isBuiltin(String name) {
        return NAME.equals(name);
    }
}
```

- [ ] **Step 5: Write the skeleton pack**

`shaders/shaders.properties`:

```properties
# Afterglow Default: the shader pack built into Afterglow. Runs on the Vulkan renderer only.
version.afterglow=1
oldLighting=false
underwaterOverlay=false
vignette=false
```

`shaders/gbuffers_basic.vsh`:

```glsl
#version 120
varying vec4 tint;

void main() {
    gl_Position = ftransform();
    tint = gl_Color;
}
```

`shaders/gbuffers_basic.fsh`:

```glsl
#version 120
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = tint;
}
```

`shaders/final.vsh`:

```glsl
#version 120
varying vec2 texcoord;

void main() {
    gl_Position = ftransform();
    texcoord = gl_MultiTexCoord0.xy;
}
```

`shaders/final.fsh`:

```glsl
#version 120
uniform sampler2D colortex0;
varying vec2 texcoord;

void main() {
    gl_FragColor = vec4(texture2D(colortex0, texcoord).rgb, 1.0);
}
```

- [ ] **Step 6: Run the tests**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: PASS (2 tests).

- [ ] **Step 7: Commit**

```bash
git add core/build.gradle core/src/main/java/dev/afterglow/core/BuiltinPack.java core/src/test/java/dev/afterglow/core/BuiltinPackTest.java src/main/resources/assets/afterglow/builtin
git commit -m "Start a shader pack built into Afterglow, loaded and compiled by the core tests"
```

---

### Task 2: The mod finds, lists and runs the built-in pack

**Files:**
- Create: `src/main/java/dev/afterglow/mod/BuiltinPackFiles.java`
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (`readSelection` ~l.125, `availablePacks` l.432, `readOptions` l.461, `catalog` l.617, `choose` ~l.640, `applyOptions` l.512, `loadPack` l.797)
- Modify: `src/main/java/dev/afterglow/mod/AfterglowConfig.java`
- Modify: `src/main/java/dev/afterglow/mod/PackList.java` (`setPacks` l.122, `read` l.244)

**Interfaces:**
- Consumes: `BuiltinPack.NAME`, `BuiltinPack.isBuiltin`.
- Produces: `static java.nio.file.Path BuiltinPackFiles.root()` (null when missing); `private PackFiles PackManager.openPack(String name)`; `AfterglowConfig.builtinOverIris` (boolean).

- [ ] **Step 1: `BuiltinPackFiles`**

```java
package dev.afterglow.mod;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/** Where the built-in pack's files are: a folder inside the mod's jar, or in the sources when run from the IDE. */
final class BuiltinPackFiles {
    private static final String FOLDER = "assets/afterglow/builtin/afterglow-default";

    private BuiltinPackFiles() {}

    /** The pack's root folder, or null when the mod was built without it. */
    static Path root() {
        return FabricLoader.getInstance().getModContainer("afterglow")
            .flatMap(mod -> mod.findPath(FOLDER))
            .filter(Files::isDirectory)
            .orElse(null);
    }
}
```

- [ ] **Step 2: One place that opens a pack by name**

In `PackManager`, add next to `availablePacks()`:

```java
    /** Opens a pack by the name it is chosen by: the built-in pack from the mod, any other from shaderpacks/. */
    private PackFiles openPack(String name) throws IOException, PackException {
        if (dev.afterglow.core.BuiltinPack.isBuiltin(name)) {
            java.nio.file.Path root = BuiltinPackFiles.root();
            if (root == null) {
                throw new PackException("the built-in pack is missing from this copy of Afterglow", null, 0);
            }
            return PackFiles.open(root);
        }
        return PackFiles.openNamed(shaderpacks, name);
    }
```

Replace the three calls `PackFiles.openNamed(shaderpacks, packName)` / `PackFiles.openNamed(shaderpacks, pack)` at lines ~461, ~617 and ~797 with `openPack(packName)` / `openPack(pack)`. Check with `grep -n "openNamed" src/main/java/dev/afterglow/mod/PackManager.java`: the only remaining match is inside `openPack`.

- [ ] **Step 3: List it first, only on Vulkan**

Replace `availablePacks()`:

```java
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
```

- [ ] **Step 4: Config default and the Iris rule**

In `AfterglowConfig`, change the `pack` field and add a field after it:

```java
    /** File or folder name inside shaderpacks/, or afterglow:default for the built-in pack. Empty means no pack. */
    public String pack = dev.afterglow.core.BuiltinPack.NAME;
    /** With Iris installed: the built-in pack was chosen here, and Iris's own choice is left for OpenGL. */
    public boolean builtinOverIris = false;
```

(An existing `afterglow.json` keeps its saved `pack`; Gson only uses the field default for a new file.)

In `PackManager.readSelection()`, replace the body with:

```java
        selection = IrisCompat.INSTALLED ? IrisSelection.read(irisFile, shaderpacks) : null;
        if (selection == null || config.builtinOverIris) {
            packName = selection == null ? config.pack : dev.afterglow.core.BuiltinPack.NAME;
            options = config.options;
        } else {
            packName = selection.pack();
            options = new java.util.LinkedHashMap<>(selection.options());
            options.putAll(config.options);
        }
        irisStamp = IrisSelection.stamp(irisFile, shaderpacks, selection == null ? "" : selection.pack());
```

In `pollIris()`, change the stamp comparison to the same name:

```java
        if (IrisSelection.stamp(irisFile, shaderpacks, selection == null ? "" : selection.pack()) == irisStamp) {
```

In `choose(String pack, boolean enabled)`, replace the `if (IrisCompat.INSTALLED) { ... } else { config.pack = pack; }` block with:

```java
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
```

In `applyOptions`, change the condition that writes to Iris so the built-in pack's options always go to `afterglow.json`:

```java
        if (IrisCompat.INSTALLED && selection != null && !dev.afterglow.core.BuiltinPack.isBuiltin(packName)) {
```

- [ ] **Step 5: The row on the pack screen**

In `PackList.read(String name)`, at the top:

```java
    private Pack read(String name) {
        Path pack = dev.afterglow.core.BuiltinPack.isBuiltin(name) ? BuiltinPackFiles.root() : folder.resolve(name);
        if (pack == null) {
            return new Pack(name, true, "", -1, null, 0, 0);
        }
        String kind = dev.afterglow.core.BuiltinPack.isBuiltin(name) ? "Built-in"
            : java.nio.file.Files.isDirectory(pack) ? "Folder" : "ZIP";
```

(the rest of the method unchanged). Give the pack folder a title so `PackDetails.info` shows "Afterglow Default": check what file `PackDetails.info` reads for the title (`grep -n "title" core/src/main/java/dev/afterglow/core/PackDetails.java`) and add that key with the value `Afterglow Default` to the built-in pack.

In `PackList.setPacks`, after the `packs.sort(...)` line, keep the built-in pack first:

```java
        packs.sort(java.util.Comparator.comparing((Pack pack) -> !dev.afterglow.core.BuiltinPack.isBuiltin(pack.name)));
```

(`List.sort` is stable, so the others keep their name order.)

- [ ] **Step 6: Build and run the unit tests**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL, all tests pass.

- [ ] **Step 7: Check it in the game**

Run: `ENABLED=true .superpowers/sdd/shot.sh builtin-skeleton vulkan "afterglow:default"`. The helper writes the pack name into `afterglow.json`: check it puts `afterglow:default` there unchanged, and adapt the script's copy step to skip copying for that name.
Expected: the log has `Read pack afterglow:default for minecraft:overworld`, the picture `run/screenshots/afterglow-auto-builtin-skeleton.png` shows the world (colours only from `gbuffers_basic`, unlit: a correct skeleton).
Then check, with Iris in the mods folder: (a) no `iris.properties`: the built-in runs; (b) choose the built-in on the screen, restart: still the built-in, and `iris.properties` unchanged; (c) choose BSL on the screen: `iris.properties` names BSL and `builtinOverIris` is false.

- [ ] **Step 8: Commit**

```bash
git add src/main/java/dev/afterglow/mod src/main/resources/assets/afterglow/builtin
git commit -m "List the built-in pack first on Vulkan, run it by default, and keep Iris's choice for OpenGL"
```

---

### Task 3: Fall back to the built-in pack when a chosen pack fails

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (`reload` l.675, `loadPack` l.794, `fail` l.869)

**Interfaces:**
- Consumes: `openPack(String)` from Task 2.
- Produces: `PackManager.runningFallback()` (boolean) for the screen's problem line.

- [ ] **Step 1: Let `loadPack` load a pack other than the chosen one**

Change the signature to `private void loadPack(String name, java.util.Map<String, String> overrides, String dimension, boolean customImages)` and inside it replace every use of `packName` with `name` and the `options` passed to `LoadContext` with `overrides`. `setOptions(pack.options(), files)` and `writeOptionReport(pack)` run only when `name.equals(packName)` (the fallback must not replace the chosen pack's options on the screens). Update the existing call sites (`reload()` and `retryWithoutImages`) to `loadPack(packName, options, dimension, ...)`.

- [ ] **Step 2: Fallback in `fail`**

Add a field and replace `fail`:

```java
    /** True while the built-in pack runs in place of a chosen pack that failed. */
    private boolean fallback;

    private void fail(String reason, Throwable cause) {
        closeRunner();
        activeTable = BlockProperties.EMPTY;
        BlockIds.clear();
        AfterglowMod.LOGGER.error("Pack {} failed: {}", packName, reason, cause);
        problem = "Failed: " + reason;
        problemPack = packName;
        if (!dev.afterglow.core.BuiltinPack.isBuiltin(packName) && !breakBuiltin()
                && dev.afterglow.mod.vulkan.VulkanExtras.device() != null) {
            try {
                loadPack(dev.afterglow.core.BuiltinPack.NAME, java.util.Map.of(), loadedDimension, false);
                fallback = true;
                pendingMessage = "pack " + packName + " failed: " + reason + "; running Afterglow Default instead (see the log)";
                problem = "Failed: " + reason + ". Afterglow Default runs in its place.";
                return;
            } catch (PackException | IOException | RuntimeException | LinkageError e) {
                AfterglowMod.LOGGER.error("The built-in pack failed as well", e);
                closeRunner();
            }
        }
        pendingMessage = "pack " + packName + " failed: " + reason + " (see the log)";
    }

    /** -Dafterglow.breakBuiltin=true: the built-in pack fails to load, to check the last resort. */
    private static boolean breakBuiltin() {
        return Boolean.getBoolean("afterglow.breakBuiltin");
    }

    boolean runningFallback() {
        return fallback;
    }
```

In `reload()`, set `fallback = false;` next to `problem = null;`. In `openPack`, when `breakBuiltin()` is true and the name is the built-in, throw `new PackException("broken on purpose (-Dafterglow.breakBuiltin)", null, 0)`.

Because `fail` only runs from `reload()` and a failed fallback goes straight to the "no pack" state, there is no loop: the next reload happens only on a new request.

- [ ] **Step 3: Build**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: Check the fallback**

Copy `testpacks/afterglow-broken` to `run/shaderpacks/` and run `.superpowers/sdd/shot.sh fallback vulkan afterglow-broken`.
Expected log: `Pack afterglow-broken failed: ...` then `Read pack afterglow:default ...`; the picture shows the built-in pack; the pack screen shows the problem line ending "Afterglow Default runs in its place."

- [ ] **Step 5: Check the last resort**

Run: `.superpowers/sdd/shot.sh lastresort vulkan afterglow-broken '' '' '-Dafterglow.breakBuiltin=true'`
Expected: `The built-in pack failed as well` once in the log (not repeated per frame), vanilla picture.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/dev/afterglow/mod/PackManager.java
git commit -m "Run the built-in pack in place of a chosen pack that fails, and vanilla if it fails too"
```

---

### Task 4: Option kinds read from `shaders.properties`

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/OptionKinds.java`
- Test: `core/src/test/java/dev/afterglow/core/OptionKindsTest.java`

**Interfaces:**
- Consumes: `PackOptions.Option` (`name()`, `toggle()`, `allowed()`).
- Produces: `static OptionKinds OptionKinds.parse(String shadersProperties, List<PackOptions.Option> options)`; `List<String> mood()` (in the order of `options`); `boolean isMood(String name)`; `List<String> warnings()`; `static final OptionKinds NONE`.

- [ ] **Step 1: Write the failing test**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OptionKindsTest {
    static final List<PackOptions.Option> OPTIONS = List.of(
        new PackOptions.Option("FOG_DENSITY", false, "1.0", List.of("0.0", "1.0", "2.0"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("SHADOWS", true, "true", List.of("true", "false"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("STYLE", false, "a", List.of("a", "b"), "shaders/lib/settings.glsl"),
        new PackOptions.Option("SUN_R", false, "1.0", List.of("0.5", "1.0"), "shaders/lib/settings.glsl"));

    @Test
    void readsMoodLinesInOptionOrder() {
        OptionKinds kinds = OptionKinds.parse("""
            # afterglow.kind.SUN_R = mood
            #afterglow.kind.FOG_DENSITY=mood
            # afterglow.kind.SHADOWS = performance
            """, OPTIONS);
        assertEquals(List.of("FOG_DENSITY", "SUN_R"), kinds.mood());
        assertTrue(kinds.isMood("SUN_R"));
        assertFalse(kinds.isMood("SHADOWS"));
        assertEquals(List.of(), kinds.warnings());
    }

    @Test
    void toggleMayBeMood() {
        OptionKinds kinds = OptionKinds.parse("# afterglow.kind.SHADOWS = mood", OPTIONS);
        assertEquals(List.of("SHADOWS"), kinds.mood());
    }

    @Test
    void unknownOptionAndWordValuesStayPerformanceWithAWarning() {
        OptionKinds kinds = OptionKinds.parse("""
            # afterglow.kind.MISSING = mood
            # afterglow.kind.STYLE = mood
            # afterglow.kind.FOG_DENSITY = loud
            """, OPTIONS);
        assertEquals(List.of(), kinds.mood());
        assertEquals(3, kinds.warnings().size(), kinds.warnings().toString());
        assertTrue(kinds.warnings().get(0).contains("MISSING"));
        assertTrue(kinds.warnings().get(1).contains("STYLE"));
        assertTrue(kinds.warnings().get(2).contains("loud"));
    }

    @Test
    void noPropertiesNoKinds() {
        assertEquals(List.of(), OptionKinds.parse(null, OPTIONS).mood());
    }

    @Test
    void unknownValueOfMoodOptionFallsBackToDefault() {
        PackOptions options = PackOptions.discover(
            Map.of("shaders/lib/settings.glsl", "#define FOG_DENSITY 1.0 // [0.0 1.0 2.0]\n"), null);
        PackOptions.Checked checked = options.check(Map.of("FOG_DENSITY", "7.5"));
        assertFalse(checked.accepted().containsKey("FOG_DENSITY"));
        assertEquals(1, checked.rejected().size());
    }
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :core:test --tests '*OptionKindsTest*'`
Expected: FAIL, `cannot find symbol: OptionKinds`.

- [ ] **Step 3: Write `OptionKinds`**

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which of a pack's options are "mood": they cost nothing to change and reach the shaders as custom uniforms that
 * follow the option live, without a reload. Declared on comment lines of shaders.properties, which other loaders
 * ignore: {@code # afterglow.kind.NAME = mood}. Every other option is "performance".
 */
public final class OptionKinds {
    public static final OptionKinds NONE = new OptionKinds(List.of(), List.of());

    private static final Pattern LINE = Pattern.compile("^#\\s*afterglow\\.kind\\.(\\w+)\\s*=\\s*(\\S+)\\s*$");

    private final List<String> mood;
    private final Set<String> moodSet;
    private final List<String> warnings;

    private OptionKinds(List<String> mood, List<String> warnings) {
        this.mood = mood;
        this.moodSet = Set.copyOf(mood);
        this.warnings = warnings;
    }

    public static OptionKinds parse(String properties, List<PackOptions.Option> options) {
        if (properties == null) {
            return NONE;
        }
        Set<String> marked = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String name = m.group(1);
            String kind = m.group(2);
            String where = "shaders.properties:" + (i + 1) + ": afterglow.kind." + name;
            if (kind.equals("performance")) {
                continue;
            }
            if (!kind.equals("mood")) {
                warnings.add(where + " has the kind " + kind + ", which is neither mood nor performance; it is performance");
                continue;
            }
            PackOptions.Option option = options.stream().filter(o -> o.name().equals(name)).findFirst().orElse(null);
            if (option == null) {
                warnings.add(where + " names no option of the pack; ignored");
            } else if (!option.toggle() && !option.allowed().stream().allMatch(OptionKinds::numeric)) {
                warnings.add(where + " has values that are not numbers, so it cannot be live; it is performance");
            } else {
                marked.add(name);
            }
        }
        List<String> mood = options.stream().map(PackOptions.Option::name).filter(marked::contains).toList();
        return new OptionKinds(mood, List.copyOf(warnings));
    }

    private static boolean numeric(String value) {
        try {
            Double.parseDouble(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public List<String> mood() {
        return mood;
    }

    public boolean isMood(String name) {
        return moodSet.contains(name);
    }

    public List<String> warnings() {
        return warnings;
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*OptionKindsTest*'`
Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/OptionKinds.java core/src/test/java/dev/afterglow/core/OptionKindsTest.java
git commit -m "Read which of a pack's options are mood options from comment lines in shaders.properties"
```

---

### Task 5: Live options in the custom uniform pool

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/LiveOptions.java`
- Modify: `core/src/main/java/dev/afterglow/core/CustomUniforms.java` (`Frame` l.28, `parse` l.63, `evaluate` l.115, `Parser` l.135 and l.350)
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPackLoader.java` (l.55)
- Test: `core/src/test/java/dev/afterglow/core/LiveOptionsTest.java`, `core/src/test/java/dev/afterglow/core/CustomUniformsLiveTest.java`

**Interfaces:**
- Consumes: `OptionKinds` from Task 4.
- Produces: `CustomUniforms.parse(String properties, Map<String,String> macros, List<String> live)`; `List<String> CustomUniforms.liveNames()`; `float[] CustomUniforms.evaluate(FrameState state, double[] live)` (the one-argument `evaluate` stays and uses the values the options had at load); `static double[] LiveOptions.values(List<String> names, Map<String,String> values, Map<String,String> defaults)`; `static double LiveOptions.number(String value)`.

- [ ] **Step 1: Write the failing tests**

`LiveOptionsTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LiveOptionsTest {
    @Test
    void valuesInNameOrderWithDefaultsForUnset() {
        double[] values = LiveOptions.values(List.of("A", "B", "C"), Map.of("B", "2.5", "C", "false"),
            Map.of("A", "0.75", "B", "1.0", "C", "true"));
        assertArrayEquals(new double[] {0.75, 2.5, 0.0}, values);
    }

    @Test
    void wordsAreZeroAndTrueIsOne() {
        assertEquals(1.0, LiveOptions.number("true"));
        assertEquals(0.0, LiveOptions.number("purple"));
        assertEquals(-1.5, LiveOptions.number("-1.5"));
    }
}
```

`CustomUniformsLiveTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CustomUniformsLiveTest {
    static final String PROPERTIES = """
        uniform.float agFog = FOG_DENSITY * 2.0
        uniform.vec3 agSun = vec3(SUN_R, 0.5, SUN_R)
        uniform.float agFixed = OTHER
        """;
    static final Map<String, String> MACROS = Map.of("FOG_DENSITY", "1.0", "SUN_R", "1.0", "OTHER", "3.0");

    @Test
    void liveOptionsAreReadAtEvaluateTime() {
        CustomUniforms uniforms = CustomUniforms.parse(PROPERTIES, MACROS, List.of("FOG_DENSITY", "SUN_R"));
        assertEquals(List.of("FOG_DENSITY", "SUN_R"), uniforms.liveNames());
        float[] pool = uniforms.evaluate(FrameStateFixtures.any(), new double[] {0.25, 2.0});
        int fog = uniforms.slots().get("agFog") * 4;
        int sun = uniforms.slots().get("agSun") * 4;
        int fixed = uniforms.slots().get("agFixed") * 4;
        assertEquals(0.5f, pool[fog]);
        assertEquals(2.0f, pool[sun]);
        assertEquals(0.5f, pool[sun + 1]);
        assertEquals(2.0f, pool[sun + 2]);
        assertEquals(3.0f, pool[fixed]);
    }

    @Test
    void oneArgumentEvaluateUsesTheMacroValues() {
        CustomUniforms uniforms = CustomUniforms.parse(PROPERTIES, MACROS, List.of("FOG_DENSITY", "SUN_R"));
        float[] pool = uniforms.evaluate(FrameStateFixtures.any());
        assertEquals(2.0f, pool[uniforms.slots().get("agFog") * 4]);
    }

    @Test
    void withoutLiveNamesNothingChanges() {
        CustomUniforms uniforms = CustomUniforms.parse(PROPERTIES, MACROS);
        assertEquals(List.of(), uniforms.liveNames());
        assertEquals(2.0f, uniforms.evaluate(FrameStateFixtures.any())[uniforms.slots().get("agFog") * 4]);
    }
}
```

`FrameStateFixtures.any()` must return a valid `FrameState`. Look at `CustomUniformsTest.java` for how it builds one (`grep -n "FrameState" core/src/test/java/dev/afterglow/core/CustomUniformsTest.java`); if it has a helper, use it directly instead of `FrameStateFixtures.any()`; otherwise move that construction into a new package-private `core/src/test/java/dev/afterglow/core/FrameStateFixtures.java` with `static FrameState any()`, and make `CustomUniformsTest` use it too.

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*LiveOptionsTest*' --tests '*CustomUniformsLiveTest*'`
Expected: FAIL, `cannot find symbol: LiveOptions` and `parse(String, Map, List)`.

- [ ] **Step 3: Write `LiveOptions`**

```java
package dev.afterglow.core;

import java.util.List;
import java.util.Map;

/** The values of a pack's live (mood) options as the custom uniform pool reads them: one number each, in order. */
public final class LiveOptions {
    private LiveOptions() {}

    /** values are the options set away from their defaults; defaults are every option's default. */
    public static double[] values(List<String> names, Map<String, String> values, Map<String, String> defaults) {
        double[] out = new double[names.size()];
        for (int i = 0; i < out.length; i++) {
            String name = names.get(i);
            String value = values.get(name);
            out[i] = number(value != null ? value : defaults.getOrDefault(name, "0"));
        }
        return out;
    }

    /** An option value as a number: true is 1, false and anything unreadable 0. */
    public static double number(String value) {
        if (value.equals("true")) {
            return 1;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
```

- [ ] **Step 4: Teach `CustomUniforms` about live names**

1. `Frame` gains the live array: `private record Frame(FrameState state, double[][] values, double[] live) {}`.
2. Add a field `private final List<String> live;` and a field `private final double[] loadedLive;` (the values the macros had at load), set in the constructor, which becomes `private CustomUniforms(List<Definition> definitions, Map<String, Integer> slots, List<String> warnings, List<String> live, double[] loadedLive)`. `none()` passes `List.of(), new double[0]`.
3. Keep the old `parse(String, Map)` as `return parse(properties, macros, List.of());` and rename the existing body to `public static CustomUniforms parse(String properties, Map<String, String> macros, List<String> live)`. In it, create parsers with `new Parser(m.group(4), definitions, macros, live)`, and at the end compute `double[] loadedLive = new double[live.size()]; for (int i = 0; i < live.size(); i++) loadedLive[i] = LiveOptions.number(macros.getOrDefault(live.get(i), "0"));` and return `new CustomUniforms(List.copyOf(definitions), Map.copyOf(slots), List.copyOf(warnings), List.copyOf(live), loadedLive)`.
4. Add:

```java
    /** The options read live, in the order evaluate's live array holds them. */
    public List<String> liveNames() {
        return live;
    }

    /** This frame's values of the pool, with the live options at the values they had when the pack was loaded. */
    public float[] evaluate(FrameState state) {
        return evaluate(state, loadedLive);
    }
```

and change the existing `evaluate(FrameState state)` signature to `public float[] evaluate(FrameState state, double[] live)`, with `Frame frame = new Frame(state, values, live);`.
5. `Parser` gains a field `private final List<String> live;`, the constructor `Parser(String text, List<Definition> definitions, Map<String, String> macros, List<String> live)`, and the macro recursion becomes `new Parser(macro, definitions, macros, live)`. In `primary()`, directly before `String macro = macros.get(token);`, add:

```java
            int liveIndex = live.indexOf(token);
            if (liveIndex >= 0) {
                return f -> f.live()[liveIndex];
            }
```

- [ ] **Step 5: The loader passes the live names**

In `ShaderPackLoader.load`, replace `CustomUniforms customUniforms = CustomUniforms.parse(processedProperties, allMacros);` with:

```java
        OptionKinds kinds = OptionKinds.parse(shadersProperties, options.options());
        warnings.addAll(kinds.warnings());
        CustomUniforms customUniforms = CustomUniforms.parse(processedProperties, allMacros, kinds.mood());
```

- [ ] **Step 6: Run the core tests**

Run: `./gradlew :core:test`
Expected: PASS, including the old `CustomUniformsTest`.

- [ ] **Step 7: Commit**

```bash
git add core/src
git commit -m "Let custom uniforms follow a pack's mood options live, without reloading the pack"
```

---

### Task 6: Mood options change in the game without a reload, and preview on the screens

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (l.587)
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (`setOptions` l.468, `applyOptions` l.512, `loadPack`)
- Modify: `src/main/java/dev/afterglow/mod/OptionEdits.java` (`set` l.53, `apply` l.100)
- Modify: `src/main/java/dev/afterglow/mod/PackPagesScreen.java` (`onClose` l.115)

**Interfaces:**
- Consumes: `CustomUniforms.liveNames()`, `evaluate(FrameState, double[])`, `LiveOptions.values`, `OptionKinds`.
- Produces: `void PassRunner.setLive(double[] values)`; `void PackManager.previewLive(Map<String,String> values)`; `void PackManager.endPreview()`; `boolean PackManager.isMood(String option)`.

- [ ] **Step 1: The runner holds live values**

In `PassRunner` add:

```java
    /** The pack's live options, in CustomUniforms.liveNames order; null until set, then the loaded values are used. */
    private volatile double[] live;

    void setLive(double[] values) {
        live = values;
    }
```

and at l.587 replace the write with:

```java
            double[] liveNow = live;
            float[] custom = liveNow == null ? pack.customUniforms().evaluate(state) : pack.customUniforms().evaluate(state, liveNow);
            UniformLayout.STANDARD.writeCustom(custom, data);
```

- [ ] **Step 2: The manager knows kinds and pushes values**

In `PackManager`, add a field `private dev.afterglow.core.OptionKinds loadedKinds = dev.afterglow.core.OptionKinds.NONE;`; at the end of `setOptions` add `loadedKinds = dev.afterglow.core.OptionKinds.parse(files.read("shaders/shaders.properties").orElse(null), loadedOptions);`. Add:

```java
    boolean isMood(String option) {
        return loadedKinds.isMood(option);
    }

    /** Sends values (every option of the pack, or only those changed) to the running pack's live uniforms. */
    private void pushLive(java.util.Map<String, String> values) {
        if (runner == null || !optionsOf.equals(packName)) {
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
```

`loadedCompiled` is the `CompiledPack` set in `loadPack`; check that `CompiledPack` exposes `customUniforms()` (`grep -n "customUniforms" core/src/main/java/dev/afterglow/core/PackCompiler.java`); if it does not, keep a field `loadedLiveNames` set in `loadPack` from `pack.customUniforms().liveNames()` and use it here.

At the end of `loadPack` (after `runner = PassRunner.create(...)`, only when `name.equals(packName)`), call `pushLive(loadedValues);`.

- [ ] **Step 3: Applying only mood options does not reload**

In `applyOptions`, replace the final `requestReload();` with:

```java
        java.util.Map<String, String> before = loadedValues;
        loadedValues = loadedPackOptions.check(options).accepted();
        boolean onlyMood = true;
        for (dev.afterglow.core.PackOptions.Option option : loadedOptions) {
            String was = before.getOrDefault(option.name(), option.defaultValue());
            String now = loadedValues.getOrDefault(option.name(), option.defaultValue());
            if (!was.equals(now) && !loadedKinds.isMood(option.name())) {
                onlyMood = false;
            }
        }
        if (onlyMood && runner != null) {
            pushLive(loadedValues);
        } else {
            requestReload();
        }
```

(and remove the now-duplicated `loadedValues = loadedPackOptions.check(options).accepted();` line above it).

- [ ] **Step 4: The screens preview**

In `OptionEdits.set`:

```java
    void set(PackOptions.Option option, String value) {
        values.put(option.name(), value);
        if (packs.isMood(option.name())) {
            packs.previewLive(values);
        }
    }
```

`resetAll()` and `nextProfile()` go through `set`; if either writes `values` directly, call `packs.previewLive(values)` at its end too. In `PackPagesScreen.onClose()`, as its first line: `edits.endPreview();`, and in `OptionEdits` add `void endPreview() { packs.endPreview(); }`. `apply()` already ends in `applyOptions`, which pushes the applied values.

- [ ] **Step 5: Build**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add src/main/java/dev/afterglow/mod
git commit -m "Change a pack's mood options in the world at once, without reloading it"
```

(Checked in the game in Task 12, once the pack has mood options.)

---

### Task 7: Per-pass GPU timings

**Files:**
- Create: `src/main/java/dev/afterglow/mod/vulkan/GpuTimer.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (`renderShadows` l.462, `beginFrame` l.556, `runStage` l.991, `close` l.1172)

**Interfaces:**
- Consumes: `VulkanExtras.device()`, `VulkanExtras.commandBuffer()`.
- Produces: `GpuTimer.create()` (null unless `-Dafterglow.frameTimes=true` on Vulkan), `void frameStart()`, `void begin(String label)`, `void end(String label)`, `void close()`.

- [ ] **Step 1: Write `GpuTimer`**

```java
package dev.afterglow.mod.vulkan;

import static org.lwjgl.vulkan.VK10.*;

import dev.afterglow.mod.AfterglowMod;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkPhysicalDeviceProperties;
import org.lwjgl.vulkan.VkQueryPoolCreateInfo;

/**
 * Times a pack's passes on the GPU with timestamp queries, for -Dafterglow.frameTimes=true. Results are read four
 * frames late, never waited for, and logged as an average per label once per WINDOW frames. Marks go between
 * render passes only (the game's command buffer outside a pass).
 */
public final class GpuTimer implements AutoCloseable {
    private static final int FRAMES = 4;
    private static final int MARKS = 64;
    private static final int WINDOW = 2000;

    private final long pool;
    private final double nanosPerTick;
    private final List<List<String>> labels = new ArrayList<>();
    private final Map<String, double[]> totals = new LinkedHashMap<>();
    private int frame = -1;
    private int frames;

    private GpuTimer(long pool, double nanosPerTick) {
        this.pool = pool;
        this.nanosPerTick = nanosPerTick;
        for (int i = 0; i < FRAMES; i++) {
            labels.add(new ArrayList<>());
        }
    }

    public static GpuTimer create() {
        if (!Boolean.getBoolean("afterglow.frameTimes") || VulkanExtras.device() == null) {
            return null;
        }
        var device = VulkanExtras.device().vkDevice();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.malloc(stack);
            vkGetPhysicalDeviceProperties(device.getPhysicalDevice(), properties);
            if (!properties.limits().timestampComputeAndGraphics()) {
                AfterglowMod.LOGGER.info("GPU pass times: the device cannot write timestamps");
                return null;
            }
            VkQueryPoolCreateInfo info = VkQueryPoolCreateInfo.calloc(stack)
                .sType$Default().queryType(VK_QUERY_TYPE_TIMESTAMP).queryCount(FRAMES * MARKS);
            LongBuffer out = stack.mallocLong(1);
            if (vkCreateQueryPool(device, info, null, out) != VK_SUCCESS) {
                return null;
            }
            return new GpuTimer(out.get(0), properties.limits().timestampPeriod());
        }
    }

    /** Before anything else of the pack this frame: reads the oldest frame's times and starts this one. */
    public void frameStart() {
        frame = (frame + 1) % FRAMES;
        if (frames++ >= FRAMES) {
            collect(frame);
        }
        labels.get(frame).clear();
        vkCmdResetQueryPool(VulkanExtras.commandBuffer(), pool, frame * MARKS, MARKS);
    }

    public void begin(String label) {
        mark(label + "<");
    }

    public void end(String label) {
        mark(label + ">");
    }

    private void mark(String label) {
        if (frame < 0 || labels.get(frame).size() == MARKS) {
            return;
        }
        List<String> now = labels.get(frame);
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        vkCmdWriteTimestamp(commands, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, pool, frame * MARKS + now.size());
        now.add(label);
    }

    private void collect(int slot) {
        List<String> marks = labels.get(slot);
        if (marks.isEmpty()) {
            return;
        }
        long[] ticks = new long[marks.size()];
        int result = vkGetQueryPoolResults(VulkanExtras.device().vkDevice(), pool, slot * MARKS, marks.size(),
            ticks, 8, VK_QUERY_RESULT_64_BIT);
        if (result != VK_SUCCESS) {
            return;
        }
        Map<String, Long> open = new LinkedHashMap<>();
        for (int i = 0; i < marks.size(); i++) {
            String mark = marks.get(i);
            String label = mark.substring(0, mark.length() - 1);
            if (mark.endsWith("<")) {
                open.put(label, ticks[i]);
            } else if (open.containsKey(label)) {
                double[] total = totals.computeIfAbsent(label, k -> new double[2]);
                total[0] += (ticks[i] - open.remove(label)) * nanosPerTick;
                total[1]++;
            }
        }
        if (frames % WINDOW == 0) {
            StringBuilder line = new StringBuilder("GPU pass times (avg us):");
            totals.forEach((label, t) -> line.append(' ').append(label).append('=').append((long) (t[0] / t[1] / 1000)));
            AfterglowMod.LOGGER.info(line.toString());
            totals.clear();
        }
    }

    @Override
    public void close() {
        long p = pool;
        VulkanExtras.destroyLater(() -> vkDestroyQueryPool(VulkanExtras.device().vkDevice(), p, null));
    }
}
```

If `AfterglowMod.LOGGER` is not public, make it public (it is used from `dev.afterglow.mod.vulkan` already by `ComputePrograms`? check with `grep -n "LOGGER" src/main/java/dev/afterglow/mod/vulkan/*.java`).

- [ ] **Step 2: Mark the passes**

In `PassRunner`: a field `private final dev.afterglow.mod.vulkan.GpuTimer timer = dev.afterglow.mod.vulkan.GpuTimer.create();`. In `beginFrame`, first line: `if (timer != null) { timer.frameStart(); timer.begin("level"); }`. In `renderShadows`, wrap the body: `if (timer != null) timer.begin("shadow");` at the start and `if (timer != null) timer.end("shadow");` at the end. In `runStage`, before the loop that draws its programs: `if (timer != null) timer.end("level");` only for the first stage of the frame (keep a boolean `levelTimed` reset in `beginFrame`); and around each `drawProgram(...)` call: `if (timer != null) timer.begin(program.name());` / `if (timer != null) timer.end(program.name());` (use the name accessor `CompiledProgram` has; `grep -n "record CompiledProgram" -A3 core/src/main/java/dev/afterglow/core/PackCompiler.java`). In `close()`: `if (timer != null) timer.close();`.

- [ ] **Step 3: Build and check**

Run: `./gradlew build`, then `.superpowers/sdd/run4.sh timer vulkan "afterglow:default" '' '-Dafterglow.frameTimes=true'`, wait about a minute, and look in the latest log under `.superpowers/sdd/spike/` for `GPU pass times`.
Expected: a line such as `GPU pass times (avg us): level=... final=...`, values above 0, and no Vulkan validation errors. Kill the game.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/dev/afterglow/mod
git commit -m "Time a pack's passes on the GPU when frame times are logged"
```

---

### Task 8: Pack settings, shared libraries and the G-buffer programs

**Files (all under `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/`):**
- Create: `lib/settings.glsl`, `lib/uniforms.glsl`, `lib/encode.glsl`, `lib/opaque.glsl`
- Create: `gbuffers_terrain.vsh/.fsh`, `gbuffers_entities.vsh/.fsh`, `block.properties`
- Modify: `shaders.properties`
- Test: `BuiltinPackTest` (extend)

**Interfaces:**
- Produces (GLSL): `vec2 encodeNormal(vec3)`, `vec3 decodeNormal(vec2)`; material ids `MAT_PLANT 1`, `MAT_WATER 2`, `MAT_LIGHT 3`, `MAT_LEAVES 4` stored as `id / 255.0` in `colortex2.r`; the uniforms listed in `lib/uniforms.glsl`.

- [ ] **Step 1: Extend the test to require the G-buffer programs**

Add to `BuiltinPackTest`:

```java
    @Test
    void hasTheGbufferPrograms() throws Exception {
        compile(Map.of());
        for (String program : java.util.List.of("gbuffers_terrain", "gbuffers_entities", "gbuffers_basic")) {
            assertTrue(java.nio.file.Files.exists(PACK.resolve("shaders/" + program + ".fsh")), program);
        }
    }
```

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`. Expected: FAIL on `gbuffers_terrain`.

- [ ] **Step 2: `lib/settings.glsl`**

```glsl
#ifndef SETTINGS_GLSL
#define SETTINGS_GLSL
// Quality (performance) options: compile-time switches, set by the presets.
#define SHADOWS
const int shadowMapResolution = 2048; // [512 1024 2048 4096]
const float shadowDistance = 128.0; // [64.0 96.0 128.0 160.0 192.0]
const float sunPathRotation = -25.0;
#define SHADOW_TAPS 8 // [1 4 8 16]
#define WATER_REFLECTIONS 2 // [0 1 2]
//#define WATER_REFRACTION
#define BLOOM
#define BLOOM_LEVELS 6 // [4 5 6]
#define AUTO_EXPOSURE
#define WAVING_WATER
#define WAVING_PLANTS

// Look (mood) options: never read here as macros. They reach the shaders as the ag* uniforms of shaders.properties,
// which follow them live. They are defined only so the pack's option list holds them.
#define FOG_DENSITY 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0 3.0 4.0]
#define FOG_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define FOG_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define FOG_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SUN_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define SUN_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SUN_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SUN_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define MOON_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define SKY_STRENGTH 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 1.75 2.0]
#define SKY_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SKY_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define SKY_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define BLOCK_LIGHT_WARMTH 0.5 // [0.0 0.25 0.5 0.75 1.0]
#define EXPOSURE_BIAS 0.0 // [-2.0 -1.5 -1.0 -0.5 0.0 0.5 1.0 1.5 2.0]
#define SATURATION 1.0 // [0.0 0.25 0.5 0.75 1.0 1.1 1.2 1.3 1.5 2.0]
#define GRADE_LIFT 0.0 // [-0.1 -0.05 0.0 0.05 0.1]
#define GRADE_GAMMA 1.0 // [0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4]
#define GRADE_GAIN 1.0 // [0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4]
#define VIGNETTE 0.25 // [0.0 0.25 0.5 0.75 1.0]
#define WATER_R 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define WATER_G 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]
#define WATER_B 1.0 // [0.0 0.1 0.2 0.3 0.4 0.5 0.6 0.7 0.8 0.9 1.0 1.1 1.2 1.3 1.4 1.5 1.6 1.7 1.8 1.9 2.0]

#define MAT_PLANT 1
#define MAT_WATER 2
#define MAT_LIGHT 3
#define MAT_LEAVES 4
#endif
```

Note: `SHADOWS`, `BLOOM`, `AUTO_EXPOSURE`, `WAVING_*`, `WATER_REFRACTION` are toggles; `PackOptions` only treats a bare `#define` as an option when a screen lists it, and `program.X.enabled=SHADOWS` only sees option macros. So add now, to `shaders.properties`, a first screen line that Task 12 replaces:

```properties
screen=SHADOWS WATER_REFRACTION BLOOM AUTO_EXPOSURE WAVING_WATER WAVING_PLANTS
```

- [ ] **Step 3: `lib/uniforms.glsl`**

```glsl
#ifndef UNIFORMS_GLSL
#define UNIFORMS_GLSL
uniform mat4 gbufferModelView;
uniform mat4 gbufferModelViewInverse;
uniform mat4 gbufferProjection;
uniform mat4 gbufferProjectionInverse;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
uniform vec3 cameraPosition;
uniform vec3 sunPosition;
uniform vec3 shadowLightPosition;
uniform vec3 upPosition;
uniform float rainStrength;
uniform float frameTimeCounter;
uniform float viewWidth;
uniform float viewHeight;
uniform float near;
uniform float far;
uniform int isEyeInWater;
uniform float blindness;
uniform float darknessFactor;
uniform float nightVision;
uniform ivec2 eyeBrightnessSmooth;
// Mood: see the uniform.* lines of shaders.properties.
uniform float agFogDensity;
uniform vec3 agFogTint;
uniform float agSunStrength;
uniform vec3 agSunTint;
uniform float agMoonStrength;
uniform float agSkyStrength;
uniform vec3 agSkyTint;
uniform float agBlockWarmth;
uniform float agExposureBias;
uniform float agSaturation;
uniform vec3 agGrade;
uniform float agVignette;
uniform vec3 agWaterTint;
#endif
```

- [ ] **Step 4: `lib/encode.glsl`**

```glsl
#ifndef ENCODE_GLSL
#define ENCODE_GLSL
// Octahedral normal packing into two [0, 1] channels.
vec2 encodeNormal(vec3 n) {
    n /= abs(n.x) + abs(n.y) + abs(n.z);
    vec2 e = n.xy;
    if (n.z < 0.0) {
        e = (1.0 - abs(n.yx)) * vec2(n.x >= 0.0 ? 1.0 : -1.0, n.y >= 0.0 ? 1.0 : -1.0);
    }
    return e * 0.5 + 0.5;
}

vec3 decodeNormal(vec2 e) {
    e = e * 2.0 - 1.0;
    vec3 n = vec3(e, 1.0 - abs(e.x) - abs(e.y));
    float t = max(-n.z, 0.0);
    n.x += n.x >= 0.0 ? -t : t;
    n.y += n.y >= 0.0 ? -t : t;
    return normalize(n);
}

// Vanilla light coordinates to [0, 1] block and sky light.
vec2 lightLevels(vec2 lmcoord) {
    return clamp((lmcoord - 1.0 / 32.0) * 16.0 / 15.0, 0.0, 1.0);
}
#endif
```

- [ ] **Step 5: `lib/opaque.glsl`** (shared by terrain and entities; the program defines `TERRAIN` or not before including)

```glsl
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"

varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;
varying float material;

#ifdef VERTEX
#ifdef TERRAIN
attribute vec4 mc_Entity;
attribute vec2 mc_midTexCoord;
#endif

void main() {
    texcoord = gl_MultiTexCoord0.xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    normal = normalize(gl_NormalMatrix * gl_Normal);
    material = 0.0;
    vec4 viewPos = gl_ModelViewMatrix * gl_Vertex;
#ifdef TERRAIN
    float id = mc_Entity.x - 10000.0;
    if (id > 0.5) {
        material = id;
    }
#ifdef WAVING_PLANTS
    bool top = gl_MultiTexCoord0.y < mc_midTexCoord.y;
    if ((material == float(MAT_PLANT) && top) || material == float(MAT_LEAVES)) {
        vec4 world = gbufferModelViewInverse * viewPos;
        vec3 p = world.xyz + cameraPosition;
        float t = frameTimeCounter * 1.6;
        float strength = material == float(MAT_LEAVES) ? 0.02 : 0.06;
        world.x += sin(t + p.x * 0.7 + p.z * 0.3) * strength * (1.0 + rainStrength);
        world.z += cos(t * 0.8 + p.z * 0.6 + p.x * 0.2) * strength * (1.0 + rainStrength);
        viewPos = gbufferModelView * world;
    }
#endif
#endif
    gl_Position = gl_ProjectionMatrix * viewPos;
}
#endif

#ifdef FRAGMENT
uniform sampler2D gtexture;

/* DRAWBUFFERS:012 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
    if (albedo.a < 0.1) {
        discard;
    }
    vec2 light = lightLevels(lmcoord);
    float sss = material == float(MAT_PLANT) || material == float(MAT_LEAVES) ? 1.0 : 0.0;
    float emission = material == float(MAT_LIGHT) ? 1.0 : 0.0;
    gl_FragData[0] = vec4(albedo.rgb, 1.0);
    gl_FragData[1] = vec4(encodeNormal(normalize(normal)), light);
    gl_FragData[2] = vec4(material / 255.0, emission, sss, 1.0);
}
#endif
```

- [ ] **Step 6: The programs**

`gbuffers_terrain.vsh`: `#version 120` / `#define TERRAIN` / `#define VERTEX` / `#include "/lib/opaque.glsl"`.
`gbuffers_terrain.fsh`: `#version 120` / `#define TERRAIN` / `#define FRAGMENT` / `#include "/lib/opaque.glsl"`.
`gbuffers_entities.vsh`: `#version 120` / `#define VERTEX` / `#include "/lib/opaque.glsl"`.
`gbuffers_entities.fsh`: `#version 120` / `#define FRAGMENT` / `#include "/lib/opaque.glsl"`.

(each directive on its own line, nothing else in the file.)

- [ ] **Step 7: `block.properties`**

```properties
# Material ids: mc_Entity.x - 10000 is the id in lib/settings.glsl.
block.10001=short_grass tall_grass fern large_fern dead_bush dandelion poppy blue_orchid allium azure_bluet red_tulip orange_tulip white_tulip pink_tulip oxeye_daisy cornflower lily_of_the_valley wither_rose sunflower lilac rose_bush peony sweet_berry_bush wheat carrots potatoes beetroots sugar_cane vine seagrass tall_seagrass kelp kelp_plant
block.10002=water flowing_water
block.10003=torch wall_torch soul_torch soul_wall_torch lantern soul_lantern glowstone sea_lantern shroomlight jack_o_lantern lava end_rod redstone_lamp:lit=true campfire:lit=true soul_campfire:lit=true beacon magma_block
block.10004=oak_leaves spruce_leaves birch_leaves jungle_leaves acacia_leaves dark_oak_leaves mangrove_leaves cherry_leaves azalea_leaves flowering_azalea_leaves pale_oak_leaves
```

- [ ] **Step 8: Buffer formats in `shaders.properties`**

The formats are read from a comment in a program source in OptiFine packs. Add to the top of `lib/settings.glsl`, inside the guard:

```glsl
/*
const int colortex0Format = RGBA16F;
const int colortex1Format = RGBA8;
const int colortex2Format = RGBA8;
const int colortex3Format = RGBA16F;
const int colortex5Format = RGBA16F;
const bool colortex0MipmapEnabled = true;
*/
```

- [ ] **Step 9: Run the tests**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: PASS.

- [ ] **Step 10: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin core/src/test/java/dev/afterglow/core/BuiltinPackTest.java
git commit -m "Write the built-in pack's settings and its G-buffer for terrain and entities"
```

---

### Task 9: Sky, shadows, deferred lighting and fog

**Files (under the pack's `shaders/`):**
- Create: `lib/distort.glsl`, `lib/sky.glsl`, `lib/lighting.glsl`, `lib/fog.glsl`, `lib/forward.glsl`
- Create: `shadow.vsh/.fsh`, `deferred.vsh/.fsh`, `gbuffers_skybasic.vsh/.fsh`, `gbuffers_skytextured.vsh/.fsh`, `gbuffers_textured.vsh/.fsh`
- Modify: `gbuffers_basic.fsh` (forward-lit, fogged), `shaders.properties` (`program.shadow.enabled`, mood uniforms)

**Interfaces:**
- Consumes: `lib/settings.glsl`, `lib/uniforms.glsl`, `lib/encode.glsl` from Task 8.
- Produces (GLSL): `vec2 distortShadow(vec2)`; `vec3 skyColor(vec3 viewDir)`; `vec3 shade(vec3 albedo, vec3 viewPos, vec3 normal, vec2 light, float sss, float emission)` (requires the program to declare `uniform sampler2D shadowtex0;` when `SHADOWS` is defined, before including); `vec3 applyFog(vec3 color, vec3 viewPos)`.

- [ ] **Step 1: Mood uniforms in `shaders.properties`**

Append:

```properties
program.shadow.enabled=SHADOWS

uniform.float agFogDensity=FOG_DENSITY
uniform.vec3 agFogTint=vec3(FOG_R, FOG_G, FOG_B)
uniform.float agSunStrength=SUN_STRENGTH
uniform.vec3 agSunTint=vec3(SUN_R, SUN_G, SUN_B)
uniform.float agMoonStrength=MOON_STRENGTH
uniform.float agSkyStrength=SKY_STRENGTH
uniform.vec3 agSkyTint=vec3(SKY_R, SKY_G, SKY_B)
uniform.float agBlockWarmth=BLOCK_LIGHT_WARMTH
uniform.float agExposureBias=EXPOSURE_BIAS
uniform.float agSaturation=SATURATION
uniform.vec3 agGrade=vec3(GRADE_LIFT, GRADE_GAMMA, GRADE_GAIN)
uniform.float agVignette=VIGNETTE
uniform.vec3 agWaterTint=vec3(WATER_R, WATER_G, WATER_B)
```

- [ ] **Step 2: `lib/distort.glsl`**

```glsl
#ifndef DISTORT_GLSL
#define DISTORT_GLSL
// More shadow-map texels near the player. The z scale keeps far casters inside the depth range.
vec2 distortShadow(vec2 p) {
    float factor = length(p) * 0.85 + 0.15;
    return p / factor;
}
const float SHADOW_Z_SCALE = 0.2;
#endif
```

- [ ] **Step 3: `lib/sky.glsl`**

```glsl
#ifndef SKY_GLSL
#define SKY_GLSL
// 1 by day, 0 by night, smooth through dawn and dusk.
float dayAmount() {
    return smoothstep(-0.12, 0.2, dot(normalize(sunPosition), normalize(upPosition)));
}

// Orange near the horizon around sunrise and sunset.
float duskAmount() {
    float h = dot(normalize(sunPosition), normalize(upPosition));
    return clamp(1.0 - abs(h - 0.05) * 5.0, 0.0, 1.0);
}

vec3 skyColor(vec3 viewDir) {
    float up = clamp(dot(viewDir, normalize(upPosition)), 0.0, 1.0);
    float day = dayAmount();
    vec3 zenith = mix(vec3(0.010, 0.014, 0.032), vec3(0.22, 0.42, 0.85), day) * agSkyTint;
    vec3 horizon = mix(vec3(0.030, 0.038, 0.065), vec3(0.68, 0.80, 0.95), day);
    float towardSun = pow(max(dot(viewDir, normalize(sunPosition)), 0.0), 3.0);
    horizon = mix(horizon, vec3(1.05, 0.48, 0.22), duskAmount() * (0.35 + 0.65 * towardSun));
    vec3 sky = mix(horizon, zenith, pow(up, 0.55));
    float grey = dot(sky, vec3(0.299, 0.587, 0.114));
    return mix(sky, vec3(grey * 0.8), rainStrength * 0.7);
}
#endif
```

- [ ] **Step 4: `lib/lighting.glsl`**

```glsl
#ifndef LIGHTING_GLSL
#define LIGHTING_GLSL
#include "/lib/distort.glsl"
#include "/lib/sky.glsl"
// A program that includes this declares uniform sampler2D shadowtex0 first when SHADOWS is defined.

float shadowAt(vec3 viewPos, vec3 normal) {
#ifdef SHADOWS
    float distanceFade = smoothstep(shadowDistance * 0.8, shadowDistance, length(viewPos));
    vec3 offset = normal * (0.03 + length(viewPos) * 0.002);
    vec4 world = gbufferModelViewInverse * vec4(viewPos + offset, 1.0);
    vec4 clip = shadowProjection * (shadowModelView * world);
    clip.xy = distortShadow(clip.xy);
    clip.z *= SHADOW_Z_SCALE;
    vec3 p = clip.xyz * 0.5 + 0.5;
    if (p.x < 0.0 || p.x > 1.0 || p.y < 0.0 || p.y > 1.0) {
        return 1.0;
    }
    float texel = 1.0 / float(shadowMapResolution);
    float lit = 0.0;
#if SHADOW_TAPS == 1
    lit = step(p.z - 0.0002, texture2D(shadowtex0, p.xy).r);
#else
    float radius = SHADOW_TAPS >= 8 ? 1.6 : 1.0;
    for (int i = 0; i < SHADOW_TAPS; i++) {
        float r = sqrt((float(i) + 0.5) / float(SHADOW_TAPS)) * radius;
        float a = float(i) * 2.39996;
        vec2 o = vec2(cos(a), sin(a)) * r * texel;
        lit += step(p.z - 0.0002, texture2D(shadowtex0, p.xy + o).r);
    }
    lit /= float(SHADOW_TAPS);
#endif
    return mix(lit, 1.0, distanceFade);
#else
    return 1.0;
#endif
}

vec3 shade(vec3 albedo, vec3 viewPos, vec3 normal, vec2 light, float sss, float emission) {
    float day = dayAmount();
    vec3 sun = vec3(1.0, 0.92, 0.82) * agSunTint * agSunStrength * 3.0;
    sun = mix(sun, vec3(1.0, 0.55, 0.3) * agSunTint * agSunStrength * 2.0, duskAmount());
    vec3 moon = vec3(0.12, 0.15, 0.24) * agMoonStrength;
    vec3 direct = mix(moon, sun, day) * (1.0 - rainStrength * 0.85);

    vec3 l = normalize(shadowLightPosition);
    float nl = dot(normal, l);
    float diffuse = mix(max(nl, 0.0), 0.35 + 0.65 * abs(nl), sss * 0.7);
    float skyAccess = smoothstep(0.05, 0.35, light.y);
    vec3 lit = direct * diffuse * shadowAt(viewPos, normal) * skyAccess;

    float up = dot(normal, normalize(upPosition)) * 0.5 + 0.5;
    vec3 ambient = skyColor(normalize(upPosition)) * agSkyStrength * (0.35 + 0.65 * up) * light.y * light.y;
    vec3 warm = mix(vec3(1.0, 0.95, 0.85), vec3(1.0, 0.62, 0.30), agBlockWarmth);
    vec3 block = warm * pow(light.x, 2.6) * 1.6;
    vec3 floorLight = vec3(0.006) + vec3(nightVision * 0.4);
    return albedo * (lit + ambient + block + floorLight) + albedo * emission * 3.0;
}
#endif
```

- [ ] **Step 5: `lib/fog.glsl`**

```glsl
#ifndef FOG_GLSL
#define FOG_GLSL
#include "/lib/sky.glsl"

vec3 applyFog(vec3 color, vec3 viewPos) {
    float d = length(viewPos);
    float density = agFogDensity * (0.0012 + 0.008 * rainStrength);
    float amount = 1.0 - exp(-d * density);
    amount = max(amount, smoothstep(far * 0.72, far, d));
    vec3 fog = skyColor(viewPos / d) * agFogTint;
    return mix(color, fog, clamp(amount, 0.0, 1.0));
}
#endif
```

- [ ] **Step 6: `lib/forward.glsl`** (textured, hand, particles, weather, clouds: lit where they are drawn)

```glsl
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"

varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;
varying vec3 viewPos;

#ifdef VERTEX
void main() {
    texcoord = gl_MultiTexCoord0.xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    normal = normalize(gl_NormalMatrix * gl_Normal);
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
    gl_Position = gl_ProjectionMatrix * view;
}
#endif

#ifdef FRAGMENT
uniform sampler2D gtexture;
#ifdef SHADOWS
uniform sampler2D shadowtex0;
#endif
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
    if (albedo.a < 0.004) {
        discard;
    }
    vec3 n = length(normal) > 0.01 ? normalize(normal) : normalize(upPosition);
    vec3 color = shade(albedo.rgb, viewPos, n, lightLevels(lmcoord), 0.5, 0.0);
    gl_FragData[0] = vec4(applyFog(color, viewPos), albedo.a);
}
#endif
```

`gbuffers_textured.vsh`: `#version 120` / `#define VERTEX` / `#include "/lib/forward.glsl"`; `gbuffers_textured.fsh`: `#version 120` / `#define FRAGMENT` / `#include "/lib/forward.glsl"`.

- [ ] **Step 7: Sky programs**

`gbuffers_skybasic.vsh`:

```glsl
#version 120
varying vec3 viewPos;
varying vec4 tint;

void main() {
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
    tint = gl_Color;
    gl_Position = gl_ProjectionMatrix * view;
}
```

`gbuffers_skybasic.fsh`:

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/sky.glsl"
varying vec3 viewPos;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    // Stars are drawn by this program too, as small bright quads with an alpha above zero and a grey tint.
    bool star = tint.r == tint.g && tint.g == tint.b && tint.a > 0.0 && tint.r > 0.25;
    vec3 sky = skyColor(normalize(viewPos)) * agSkyStrength;
    gl_FragData[0] = vec4(star ? tint.rgb * (1.0 - dayAmount()) : sky, 1.0);
}
```

`gbuffers_skytextured.vsh`:

```glsl
#version 120
varying vec2 texcoord;
varying vec4 tint;

void main() {
    gl_Position = ftransform();
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
}
```

`gbuffers_skytextured.fsh`:

```glsl
#version 120
uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    vec4 c = texture2D(gtexture, texcoord) * tint;
    gl_FragData[0] = vec4(c.rgb * 2.5, c.a);
}
```

- [ ] **Step 8: Shadow programs**

`shadow.vsh`:

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/distort.glsl"
attribute vec4 mc_Entity;
varying vec2 texcoord;
varying vec4 tint;
varying float isWater;

void main() {
    gl_Position = ftransform();
    gl_Position.xy = distortShadow(gl_Position.xy);
    gl_Position.z *= SHADOW_Z_SCALE;
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
    isWater = mc_Entity.x - 10000.0 == float(MAT_WATER) ? 1.0 : 0.0;
}
```

`shadow.fsh`:

```glsl
#version 120
uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;
varying float isWater;

void main() {
    vec4 c = texture2D(gtexture, texcoord) * tint;
    if (c.a < 0.1 || isWater > 0.5) {
        discard;
    }
    gl_FragData[0] = c;
}
```

- [ ] **Step 9: Deferred**

`deferred.vsh` (same as `final.vsh`):

```glsl
#version 120
varying vec2 texcoord;

void main() {
    gl_Position = ftransform();
    texcoord = gl_MultiTexCoord0.xy;
}
```

`deferred.fsh`:

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
#ifdef SHADOWS
uniform sampler2D shadowtex0;
#endif
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"
varying vec2 texcoord;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

#ifdef WATER_REFRACTION
/* DRAWBUFFERS:05 */
#else
/* DRAWBUFFERS:0 */
#endif
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    vec4 material = texture2D(colortex2, texcoord);
    float depth = texture2D(depthtex0, texcoord).r;
    if (material.a > 0.5 && depth < 1.0) {
        vec4 data = texture2D(colortex1, texcoord);
        vec3 viewPos = viewPosition(texcoord, depth);
        color = shade(color, viewPos, decodeNormal(data.rg), data.ba, material.b, material.g);
        color = applyFog(color, viewPos);
    }
    gl_FragData[0] = vec4(color, 1.0);
#ifdef WATER_REFRACTION
    gl_FragData[1] = vec4(color, 1.0);
#endif
}
```

- [ ] **Step 10: `gbuffers_basic` lit too**

Replace `gbuffers_basic.fsh` with:

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/fog.glsl"
varying vec4 tint;
varying vec3 viewPos;

/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = vec4(applyFog(tint.rgb, viewPos), tint.a);
}
```

and `gbuffers_basic.vsh` with:

```glsl
#version 120
varying vec4 tint;
varying vec3 viewPos;

void main() {
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    viewPos = view.xyz;
    gl_Position = gl_ProjectionMatrix * view;
    tint = gl_Color;
}
```

- [ ] **Step 11: Run the tests**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: PASS with no warnings (the test asserts an empty warning list).

- [ ] **Step 12: Look at it**

Run: `.superpowers/sdd/shot.sh lit-noon vulkan "afterglow:default" '' '' "-Dafterglow.screenshotCommand='time set noon;save-all flush'"` and the same with `time set 13000` (dusk) and `time set midnight` (with `screenshotCleanup='time set noon;save-all flush'`).
Expected: lit terrain with sun shadows, a blue sky with a horizon gradient, an orange horizon at dusk, a dark blue night; plants sway in a second picture taken 1 s later (`screenshotAfter`). No black or magenta screen.

- [ ] **Step 13: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin core/src/test
git commit -m "Light the built-in pack: sky, sun shadows, deferred lighting and fog"
```

---

### Task 10: Water

**Files (under the pack's `shaders/`):**
- Create: `lib/water.glsl`, `gbuffers_water.vsh/.fsh`

**Interfaces:**
- Consumes: `shade`, `applyFog`, `skyColor`, `encodeNormal`.
- Produces (GLSL): `vec3 waterNormal(vec3 worldPos, vec3 flatNormal)`; `gbuffers_water` writes `colortex2 = vec4(MAT_WATER / 255.0, 0, 0, 0)` (alpha 0: deferred has already run) and `colortex1.rg` = encoded wave normal, alpha 1.

- [ ] **Step 1: `lib/water.glsl`**

```glsl
#ifndef WATER_GLSL
#define WATER_GLSL
// Small moving waves as a normal, from four sines over the world position.
vec3 waterNormal(vec3 worldPos, vec3 flatNormal) {
#ifdef WAVING_WATER
    float t = frameTimeCounter;
    vec2 p = worldPos.xz;
    float dx = cos(p.x * 1.3 + t * 1.7) * 0.06 + cos((p.x + p.y) * 2.1 + t * 2.3) * 0.04;
    float dz = cos(p.y * 1.1 + t * 1.5) * 0.06 + cos((p.y - p.x) * 1.9 + t * 2.0) * 0.04;
    vec3 n = normalize(vec3(-dx, 1.0, -dz));
    // Only the top of the water waves; the sides keep their face normal.
    return abs(flatNormal.y) > 0.5 ? n * sign(flatNormal.y) : flatNormal;
#else
    return flatNormal;
#endif
}
#endif
```

- [ ] **Step 2: `gbuffers_water.vsh`**

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
attribute vec4 mc_Entity;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 viewPos;
varying vec3 worldPos;
varying vec3 worldNormal;
varying float isWater;

void main() {
    texcoord = gl_MultiTexCoord0.xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    isWater = mc_Entity.x - 10000.0 == float(MAT_WATER) ? 1.0 : 0.0;
    vec4 view = gl_ModelViewMatrix * gl_Vertex;
    vec4 world = gbufferModelViewInverse * view;
    worldPos = world.xyz + cameraPosition;
    worldNormal = mat3(gbufferModelViewInverse) * normalize(gl_NormalMatrix * gl_Normal);
    viewPos = view.xyz;
    gl_Position = gl_ProjectionMatrix * view;
}
```

- [ ] **Step 3: `gbuffers_water.fsh`**

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
uniform sampler2D gtexture;
#ifdef SHADOWS
uniform sampler2D shadowtex0;
#endif
#include "/lib/lighting.glsl"
#include "/lib/fog.glsl"
#include "/lib/water.glsl"
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 viewPos;
varying vec3 worldPos;
varying vec3 worldNormal;
varying float isWater;

/* DRAWBUFFERS:012 */
void main() {
    vec4 albedo = texture2D(gtexture, texcoord) * tint;
    vec2 light = lightLevels(lmcoord);
    vec3 n = normalize(worldNormal);
    float alpha = albedo.a;
    if (isWater > 0.5) {
        n = waterNormal(worldPos, n);
        albedo.rgb = mix(albedo.rgb, vec3(0.05, 0.22, 0.32), 0.6) * agWaterTint;
        alpha = 0.55;
    }
    vec3 viewNormal = mat3(gbufferModelView) * n;
    vec3 color = shade(albedo.rgb, viewPos, viewNormal, light, 0.0, 0.0);
    if (isWater > 0.5) {
        // Sky reflection here; screen-space reflections are added by composite when WATER_REFLECTIONS > 0.
        vec3 v = normalize(viewPos);
        float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, viewNormal), 0.0), 5.0);
        vec3 sky = skyColor(reflect(v, viewNormal)) * agSkyStrength * smoothstep(0.0, 0.6, light.y);
        color = mix(color, sky, fresnel);
        alpha = mix(alpha, 1.0, fresnel);
    }
    gl_FragData[0] = vec4(applyFog(color, viewPos), alpha);
    gl_FragData[1] = vec4(encodeNormal(viewNormal), light);
    gl_FragData[2] = vec4((isWater > 0.5 ? float(MAT_WATER) : 0.0) / 255.0, 0.0, 0.0, 1.0);
}
```

The writes to `colortex1` and `colortex2` must replace, not blend: add to `shaders.properties`:

```properties
blend.gbuffers_water.colortex1=off
blend.gbuffers_water.colortex2=off
```

Check that Afterglow reads per-buffer blend lines (`grep -n "blend\." core/src/main/java/dev/afterglow/core/GeometryStates.java`); if it only reads per-program `blend.gbuffers_water=`, the alpha of 1.0 written to both makes standard alpha blending replace them anyway, and the two lines are harmless. In that case write in this task's commit message that the lines are not read yet.

- [ ] **Step 4: Tests and a look**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`; expected PASS. Then `.superpowers/sdd/shot.sh water vulkan "afterglow:default"` at the lake (the player stands by it).
Expected: blue-green water, sky reflected more at grazing angles, moving waves in two pictures 1 s apart, glass still drawn.

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin
git commit -m "Give the built-in pack water with waves and a reflected sky"
```

---

### Task 11: Composite, bloom and final

**Files (under the pack's `shaders/`):**
- Create: `composite.vsh/.fsh`, `composite1.vsh/.fsh`, `composite2.vsh/.fsh`
- Modify: `final.fsh`, `shaders.properties`

**Interfaces:**
- Consumes: G-buffer layout from Task 8, `colortex5` from Task 9, water id from Task 10.
- Produces: final image; `colortex3` bloom.

All three `.vsh` files are the full-screen vertex program from Task 9 Step 9 (`deferred.vsh`), written out in each file.

- [ ] **Step 1: `composite.fsh`** (water reflection and refraction, underwater, blindness)

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
#include "/lib/encode.glsl"
#include "/lib/sky.glsl"
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
#ifdef WATER_REFRACTION
uniform sampler2D colortex5;
#endif
varying vec2 texcoord;

vec3 viewPosition(vec2 uv, float depth) {
    vec4 p = gbufferProjectionInverse * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

vec3 toScreen(vec3 viewPos) {
    vec4 clip = gbufferProjection * vec4(viewPos, 1.0);
    return clip.xyz / clip.w * 0.5 + 0.5;
}

#if WATER_REFLECTIONS > 0
// Marches the reflected ray in view space and tests it against the depth buffer; alpha 0 when nothing is hit.
vec4 screenReflection(vec3 viewPos, vec3 dir) {
    const int STEPS = WATER_REFLECTIONS == 1 ? 12 : 32;
    float stepLength = max(length(viewPos), 4.0) / float(STEPS) * 1.5;
    vec3 p = viewPos;
    for (int i = 0; i < STEPS; i++) {
        p += dir * stepLength;
        vec3 s = toScreen(p);
        if (s.x < 0.0 || s.x > 1.0 || s.y < 0.0 || s.y > 1.0 || s.z > 1.0) {
            break;
        }
        float sceneDepth = texture2D(depthtex1, s.xy).r;
        if (s.z > sceneDepth && sceneDepth < 1.0) {
            float edge = min(min(s.x, 1.0 - s.x), min(s.y, 1.0 - s.y));
            return vec4(texture2D(colortex0, s.xy).rgb, smoothstep(0.0, 0.08, edge));
        }
    }
    return vec4(0.0);
}
#endif

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    float depth0 = texture2D(depthtex0, texcoord).r;
    float depth1 = texture2D(depthtex1, texcoord).r;
    float material = floor(texture2D(colortex2, texcoord).r * 255.0 + 0.5);
    bool water = material == float(MAT_WATER) && depth0 < depth1 + 0.00001;
    if (water) {
        vec3 viewPos = viewPosition(texcoord, depth0);
        vec4 data = texture2D(colortex1, texcoord);
        vec3 n = decodeNormal(data.rg);
#ifdef WATER_REFRACTION
        vec2 bent = clamp(texcoord + n.xy * 0.02, 0.0, 1.0);
        vec3 below = texture2D(colortex5, bent).rgb * vec3(0.55, 0.8, 0.85) * agWaterTint;
        color = mix(below, color, 0.45);
#endif
#if WATER_REFLECTIONS > 0
        vec3 v = normalize(viewPos);
        vec4 hit = screenReflection(viewPos, reflect(v, n));
        float fresnel = 0.02 + 0.98 * pow(1.0 - max(dot(-v, n), 0.0), 5.0);
        color = mix(color, hit.rgb, hit.a * fresnel);
#endif
    }
    if (isEyeInWater == 1) {
        float d = length(viewPosition(texcoord, depth0));
        color = mix(color, vec3(0.02, 0.10, 0.14) * agWaterTint * (0.3 + 0.7 * float(eyeBrightnessSmooth.y) / 240.0),
            1.0 - exp(-d * 0.06));
    } else if (isEyeInWater == 2) {
        color = mix(color, vec3(1.0, 0.3, 0.05), 0.85);
    }
    float dim = max(blindness, darknessFactor);
    if (dim > 0.0) {
        float d = length(viewPosition(texcoord, depth0));
        color *= mix(1.0, exp(-d * 0.35), dim);
    }
    gl_FragData[0] = vec4(color, 1.0);
}
```

- [ ] **Step 2: `composite1.fsh`** (bloom gather from the mips of `colortex0`)

```glsl
#version 120
#include "/lib/settings.glsl"
uniform sampler2D colortex0;
varying vec2 texcoord;

/* DRAWBUFFERS:3 */
void main() {
    vec3 bloom = vec3(0.0);
    float weight = 0.0;
    for (int i = 0; i < BLOOM_LEVELS; i++) {
        float w = 1.0 / float(i + 1);
        bloom += texture2DLod(colortex0, texcoord, float(i + 2)).rgb * w;
        weight += w;
    }
    bloom /= weight;
    float luma = dot(bloom, vec3(0.2126, 0.7152, 0.0722));
    bloom *= smoothstep(0.6, 2.0, luma);
    gl_FragData[0] = vec4(bloom, 1.0);
}
```

- [ ] **Step 3: `composite2.fsh`** (soften the blocky mips)

```glsl
#version 120
uniform sampler2D colortex3;
uniform float viewWidth;
uniform float viewHeight;
varying vec2 texcoord;

/* DRAWBUFFERS:3 */
void main() {
    vec2 px = 3.0 / vec2(viewWidth, viewHeight);
    vec3 sum = texture2D(colortex3, texcoord).rgb * 4.0;
    sum += texture2D(colortex3, texcoord + vec2(px.x, 0.0)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord - vec2(px.x, 0.0)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord + vec2(0.0, px.y)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord - vec2(0.0, px.y)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord + px).rgb;
    sum += texture2D(colortex3, texcoord - px).rgb;
    sum += texture2D(colortex3, texcoord + vec2(px.x, -px.y)).rgb;
    sum += texture2D(colortex3, texcoord - vec2(px.x, -px.y)).rgb;
    gl_FragData[0] = vec4(sum / 16.0, 1.0);
}
```

- [ ] **Step 4: `final.fsh`**

```glsl
#version 120
#include "/lib/settings.glsl"
#include "/lib/uniforms.glsl"
uniform sampler2D colortex0;
#ifdef BLOOM
uniform sampler2D colortex3;
#endif
varying vec2 texcoord;

vec3 acesFit(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef BLOOM
    color += texture2D(colortex3, texcoord).rgb * 0.12;
#endif
    float exposure = 1.0;
#ifdef AUTO_EXPOSURE
    float average = dot(texture2DLod(colortex0, vec2(0.5), 12.0).rgb, vec3(0.2126, 0.7152, 0.0722));
    exposure = clamp(0.22 / max(average, 0.0001), 0.35, 5.0);
#endif
    color = acesFit(color * exposure * exp2(agExposureBias));
    // Grading: lift, gamma, gain.
    color = pow(max(color * agGrade.z + agGrade.x * (1.0 - color), 0.0), vec3(1.0 / agGrade.y));
    float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
    color = mix(vec3(luma), color, agSaturation);
    vec2 centred = texcoord - 0.5;
    color *= 1.0 - agVignette * dot(centred, centred) * 1.6;
    color = pow(color, vec3(1.0 / 2.2));
    // Dither against banding.
    float noise = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
    color += (noise - 0.5) / 255.0;
    gl_FragColor = vec4(color, 1.0);
}
```

Note: `colortex0` is in linear light from `deferred` on (albedo from textures is treated as linear in S1; the `pow(1/2.2)` lifts the result). If the result looks washed out at noon, decode albedo with `pow(albedo, 2.2)` in `lib/opaque.glsl` and `lib/forward.glsl` instead of changing this line; decide by the noon picture against BSL.

- [ ] **Step 5: Switch bloom programs with the option**

Append to `shaders.properties`:

```properties
program.composite1.enabled=BLOOM
program.composite2.enabled=BLOOM
```

- [ ] **Step 6: Tests and a look**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`; expected PASS. Pictures: noon, dusk, midnight with a torch (`setblock ^ ^ ^3 torch keep` with cleanup `setblock ^ ^ ^3 air`), underwater (`tp @s ~ ~-3 ~` at the lake), rain (`weather rain`, cleanup `weather clear`), each ending with `save-all flush`.
Expected: no blown-out sky at noon, warm torch light at midnight, glow around the torch and the sun, blue-green murk underwater, greyer dimmer rain.

- [ ] **Step 7: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin
git commit -m "Finish the built-in pack's image: water reflections, underwater, bloom, exposure and grading"
```

---

### Task 12: Presets, the Quality and Look pages, labels, and the gating tests

**Files:**
- Modify: the pack's `shaders/shaders.properties`
- Create: the pack's `shaders/lang/en_us.lang`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: every option of `lib/settings.glsl`; `OptionKinds`; `PackScreens`.

- [ ] **Step 1: Write the failing gating tests**

Add to `BuiltinPackTest`:

```java
    static final java.util.List<String> PRESETS = java.util.List.of("POTATO", "LOW", "MEDIUM", "HIGH", "ULTRA");

    static String properties() throws Exception {
        return java.nio.file.Files.readString(PACK.resolve("shaders/shaders.properties"));
    }

    static PackOptions options() throws Exception {
        try (PackFiles files = PackFiles.open(PACK)) {
            return PackOptions.read(files);
        }
    }

    @Test
    void hasFivePresetsAndTwoPages() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        assertEquals(PRESETS, screens.profileNames());
        assertNotNull(screens.page("QUALITY"));
        assertNotNull(screens.page("LOOK"));
        assertEquals(java.util.List.of(), screens.unplaced(options().options().stream().map(PackOptions.Option::name).toList()));
    }

    @Test
    void everyPresetCompiles() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        for (String preset : PRESETS) {
            compile(screens.profile(preset));
        }
    }

    @Test
    void everyQualityValueCompilesOnItsOwn() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        for (PackOptions.Option option : options().options()) {
            if (kinds.isMood(option.name())) {
                continue;
            }
            for (String value : option.allowed()) {
                if (!value.equals(option.defaultValue())) {
                    compile(Map.of(option.name(), value));
                }
            }
        }
    }

    @Test
    void lookOptionsAreAllMoodAndQualityOptionsNone() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        PackScreens screens = PackScreens.parse(properties());
        for (PackScreens.Item item : screens.page("LOOK").items()) {
            if (item.kind() == PackScreens.Kind.OPTION) {
                assertTrue(kinds.isMood(item.name()), item.name());
            }
        }
        for (PackScreens.Item item : screens.page("QUALITY").items()) {
            if (item.kind() == PackScreens.Kind.OPTION) {
                assertFalse(kinds.isMood(item.name()), item.name());
            }
        }
        assertEquals(java.util.List.of(), kinds.warnings());
    }

    @Test
    void noShaderReadsAMoodMacro() throws Exception {
        OptionKinds kinds = OptionKinds.parse(properties(), options().options());
        try (PackFiles files = PackFiles.open(PACK)) {
            for (String path : files.listFiles()) {
                if (!(path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh"))) {
                    continue;
                }
                String[] lines = files.read(path).orElse("").split("\n");
                for (int i = 0; i < lines.length; i++) {
                    String line = lines[i].strip();
                    if (line.startsWith("#define")) {
                        continue;
                    }
                    for (String mood : kinds.mood()) {
                        assertFalse(java.util.regex.Pattern.compile("\\b" + mood + "\\b").matcher(line).find(),
                            path + ":" + (i + 1) + " reads the mood option " + mood + " as a macro; use its ag* uniform");
                    }
                }
            }
        }
    }

    @Test
    void highIsTheDefault() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        java.util.Map<String, String> defaults = new java.util.HashMap<>();
        options().options().forEach(o -> defaults.put(o.name(), o.defaultValue()));
        assertEquals("HIGH", screens.profileOf(defaults));
    }
```

Check `PackScreens.profileOf`'s argument (the full value map or only changed values: `sed -n 165,186p core/src/main/java/dev/afterglow/core/PackScreens.java`) and pass what it expects.

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`. Expected: FAIL (`hasFivePresetsAndTwoPages`: no profiles).

- [ ] **Step 2: Screens, presets and kinds in `shaders.properties`**

Delete the temporary `screen=` line from Task 8, then append:

```properties
screen=<profile> <empty> [QUALITY] [LOOK]
screen.QUALITY=SHADOWS shadowMapResolution shadowDistance SHADOW_TAPS WATER_REFLECTIONS WATER_REFRACTION BLOOM BLOOM_LEVELS AUTO_EXPOSURE WAVING_WATER WAVING_PLANTS
screen.QUALITY.columns=1
screen.LOOK=FOG_DENSITY <empty> FOG_R FOG_G FOG_B <empty> SUN_STRENGTH MOON_STRENGTH SUN_R SUN_G SUN_B <empty> SKY_STRENGTH <empty> SKY_R SKY_G SKY_B <empty> BLOCK_LIGHT_WARMTH EXPOSURE_BIAS SATURATION VIGNETTE GRADE_LIFT GRADE_GAMMA GRADE_GAIN <empty> WATER_R WATER_G WATER_B
screen.LOOK.columns=2
sliders=shadowMapResolution shadowDistance SHADOW_TAPS BLOOM_LEVELS FOG_DENSITY FOG_R FOG_G FOG_B SUN_STRENGTH MOON_STRENGTH SUN_R SUN_G SUN_B SKY_STRENGTH SKY_R SKY_G SKY_B BLOCK_LIGHT_WARMTH EXPOSURE_BIAS SATURATION VIGNETTE GRADE_LIFT GRADE_GAMMA GRADE_GAIN WATER_R WATER_G WATER_B

profile.POTATO=!SHADOWS shadowMapResolution=1024 shadowDistance=64.0 SHADOW_TAPS=1 WATER_REFLECTIONS=0 !WATER_REFRACTION !BLOOM BLOOM_LEVELS=4 !AUTO_EXPOSURE !WAVING_WATER !WAVING_PLANTS
profile.LOW=SHADOWS shadowMapResolution=1024 shadowDistance=96.0 SHADOW_TAPS=1 WATER_REFLECTIONS=0 !WATER_REFRACTION BLOOM BLOOM_LEVELS=4 AUTO_EXPOSURE WAVING_WATER !WAVING_PLANTS
profile.MEDIUM=SHADOWS shadowMapResolution=2048 shadowDistance=128.0 SHADOW_TAPS=4 WATER_REFLECTIONS=1 !WATER_REFRACTION BLOOM BLOOM_LEVELS=5 AUTO_EXPOSURE WAVING_WATER WAVING_PLANTS
profile.HIGH=SHADOWS shadowMapResolution=2048 shadowDistance=128.0 SHADOW_TAPS=8 WATER_REFLECTIONS=2 !WATER_REFRACTION BLOOM BLOOM_LEVELS=6 AUTO_EXPOSURE WAVING_WATER WAVING_PLANTS
profile.ULTRA=SHADOWS shadowMapResolution=4096 shadowDistance=192.0 SHADOW_TAPS=16 WATER_REFLECTIONS=2 WATER_REFRACTION BLOOM BLOOM_LEVELS=6 AUTO_EXPOSURE WAVING_WATER WAVING_PLANTS

# afterglow.kind.FOG_DENSITY = mood
# afterglow.kind.FOG_R = mood
# afterglow.kind.FOG_G = mood
# afterglow.kind.FOG_B = mood
# afterglow.kind.SUN_STRENGTH = mood
# afterglow.kind.SUN_R = mood
# afterglow.kind.SUN_G = mood
# afterglow.kind.SUN_B = mood
# afterglow.kind.MOON_STRENGTH = mood
# afterglow.kind.SKY_STRENGTH = mood
# afterglow.kind.SKY_R = mood
# afterglow.kind.SKY_G = mood
# afterglow.kind.SKY_B = mood
# afterglow.kind.BLOCK_LIGHT_WARMTH = mood
# afterglow.kind.EXPOSURE_BIAS = mood
# afterglow.kind.SATURATION = mood
# afterglow.kind.GRADE_LIFT = mood
# afterglow.kind.GRADE_GAMMA = mood
# afterglow.kind.GRADE_GAIN = mood
# afterglow.kind.VIGNETTE = mood
# afterglow.kind.WATER_R = mood
# afterglow.kind.WATER_G = mood
# afterglow.kind.WATER_B = mood
```

The default of `shadowDistance` in `lib/settings.glsl` (128.0) and every other default there match `profile.HIGH`, which `highIsTheDefault` checks.

- [ ] **Step 3: Labels**

`shaders/lang/en_us.lang` (keys as `PackLabels` reads them: check with `grep -n "\"option\.\|\"screen\.\|\"profile\.\|value\." core/src/main/java/dev/afterglow/core/PackLabels.java` and adjust the key shapes below to match):

```properties
profile.POTATO=Potato
profile.LOW=Low
profile.MEDIUM=Medium
profile.HIGH=High
profile.ULTRA=Ultra
screen.QUALITY=Quality
screen.QUALITY.comment=What costs frame time. The presets set these.
screen.LOOK=Look
screen.LOOK.comment=Colours, fog and light. Free to change: they apply at once, and servers may set them within your limits.
option.SHADOWS=Shadows
option.shadowMapResolution=Shadow Resolution
option.shadowDistance=Shadow Distance
option.SHADOW_TAPS=Shadow Softness
option.SHADOW_TAPS.comment=Samples per pixel for soft shadow edges. More is softer and slower.
option.WATER_REFLECTIONS=Water Reflections
value.WATER_REFLECTIONS.0=Sky only
value.WATER_REFLECTIONS.1=Fast
value.WATER_REFLECTIONS.2=Full
option.WATER_REFRACTION=Water Refraction
option.BLOOM=Bloom
option.BLOOM_LEVELS=Bloom Size
option.AUTO_EXPOSURE=Auto Exposure
option.WAVING_WATER=Waves
option.WAVING_PLANTS=Waving Plants
option.FOG_DENSITY=Fog Density
option.FOG_R=Fog Red
option.FOG_G=Fog Green
option.FOG_B=Fog Blue
option.SUN_STRENGTH=Sunlight
option.SUN_R=Sunlight Red
option.SUN_G=Sunlight Green
option.SUN_B=Sunlight Blue
option.MOON_STRENGTH=Moonlight
option.SKY_STRENGTH=Sky Light
option.SKY_R=Sky Red
option.SKY_G=Sky Green
option.SKY_B=Sky Blue
option.BLOCK_LIGHT_WARMTH=Torch Warmth
option.EXPOSURE_BIAS=Exposure
option.SATURATION=Saturation
option.VIGNETTE=Vignette
option.GRADE_LIFT=Shadows Lift
option.GRADE_GAMMA=Midtones
option.GRADE_GAIN=Highlights
option.WATER_R=Water Red
option.WATER_G=Water Green
option.WATER_B=Water Blue
```

- [ ] **Step 4: Run all core tests**

Run: `./gradlew :core:test`
Expected: PASS. (The gating test compiles the pack about 30 times; it takes a minute or two.)

- [ ] **Step 5: Check the live options in the game**

Run the built-in pack, open Pack Settings → Look, move Fog Density to 4.0 and Sunlight Red to 2.0.
Expected: the world changes while the slider moves, with no "Reloading" message and no hitch; the log has no `Read pack` line for it. Leave without Apply: the world returns to the applied look. Do it again and Apply: kept after a restart. Then change Shadow Resolution and Apply: the pack reloads (one `Read pack` line).

- [ ] **Step 6: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin core/src/test
git commit -m "Give the built-in pack five presets, Quality and Look pages, and check every preset compiles"
```

---

### Task 13: Measure, compare, and report

**Files:**
- Create: `.superpowers/sdd/s1-report.md` (git-ignored folder; not committed)
- Modify: `README.md` (a short "Afterglow Default" section)

- [ ] **Step 1: Load time**

Run the built-in pack three times (`run4.sh`) and read `Read pack afterglow:default ... in N ms`.
Expected: under 1000 ms each (spec "Done when" 1). If not, note the reading/validating split from the same line in the report.

- [ ] **Step 2: Frame and pass times, back to back**

In one sitting, at the same spot and view, with `-Dafterglow.frameTimes=true`, wait for the second `Frame time` window of each: vanilla (`ENABLED=false`), built-in at POTATO, LOW, MEDIUM, HIGH, ULTRA (set with `EXTRA='"options": {...}'` from the profile lines), BSL v10.1.8 at its default, Complementary at its default. Record the frame time and the `GPU pass times` line for each.
Expected: POTATO within about 10% of vanilla (Done when 2); HIGH below BSL default (Done when 3). If either misses, the report names the pass that costs most (that is S2's first input) and the result is told to the user; do not claim the criterion.

- [ ] **Step 3: Pictures**

For POTATO, MEDIUM and ULTRA, and for BSL at the same spots: noon, dusk, midnight with a torch, underwater, rain (commands as in Task 11 Step 6). Put the paths in the report.

- [ ] **Step 4: Third-party packs unchanged**

Run Complementary and BSL once each and compare with the last pictures in `run/screenshots/` from before S1. Run `./gradlew build`. Expected: same pictures, all tests pass (Done when 5).

- [ ] **Step 5: README**

Add under the packs section of `README.md`:

```markdown
### Afterglow Default

Afterglow comes with its own pack, "Afterglow Default", listed first on the shader pack screen when the game runs
on Vulkan. It is chosen on a new install, and runs in place of a chosen pack that fails to load. Its options are in
two pages: Quality (what costs frame time; the five presets Potato to Ultra set these) and Look (colours, fog and
light, which apply at once without reloading the pack). Any pack can make an option apply at once the same way, with
a line `# afterglow.kind.NAME = mood` in its shaders.properties and a custom uniform that reads it.
```

- [ ] **Step 6: Commit**

```bash
git add README.md
git commit -m "Describe the built-in pack in the README"
```

Report the measured numbers and the pictures to the user, including any "Done when" criterion that was missed.
