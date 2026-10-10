# Afterglow Slice 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Fabric client mod that loads an OptiFine/Iris-format shader pack and runs its `composite` and `final` programs over the vanilla frame on Minecraft 26.3's Vulkan backend.

**Architecture:** A game-independent `core` module turns a pack on disk into rewritten GLSL plus pass metadata, and computes the per-frame uniform block. A thin `mod` layer builds blaze3d pipelines from that output and runs them as full-screen passes from three mixins. No raw Vulkan or OpenGL calls.

**Tech Stack:** Java 25, Gradle 9.6.0, Fabric Loom 1.17, Fabric Loader 0.19.5, Minecraft 26.3, JOML, LWJGL shaderc 3.4.3 (already shipped with the game), JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`

## Global Constraints

- Target game version: Minecraft 26.3. Mod loader: Fabric only.
- Java 25 for all modules.
- Mod id `afterglow`. Packages `dev.afterglow.core` (no game imports allowed) and `dev.afterglow.mod`.
- No dependency on Fabric API, `glsl-transformer` (AGPL) or any library not already shipped with the game, apart from JUnit in tests.
- Rendering goes through `com.mojang.blaze3d` types only. No `org.lwjgl.vulkan` or `org.lwjgl.opengl` calls.
- A failing pack must never crash the game. Every failure ends with no pack active and vanilla rendering.
- Uniform block name `AfterglowUniforms`; block members are prefixed `afterglow_u_`.
- Packs live in `<game dir>/shaderpacks/`. Config lives in `<game dir>/config/afterglow.json`.
- Commit after every task. End every commit message with the attribution lines used in this repository's existing commit.

## Facts verified against the 26.2 client jar

These were read with `javap` from the 26.2 client jar. Task 1 re-checks them against 26.3.

- `GpuDevice.precompilePipeline(RenderPipeline, ShaderSource)` returns `CompiledRenderPipeline` with `isValid()`. `ShaderSource` is `String get(Identifier, ShaderType)`. The compiled pipeline is cached per `RenderPipeline` object, and compiled shaders are cached per `(Identifier, ShaderType, ShaderDefines)`, so shader identifiers must be unique per pack load.
- `GpuDevice.clearPipelineCache()` drops those caches. After it runs, our pipelines must be precompiled again.
- Vanilla post shaders are `#version 330` with no explicit `layout(location)` or binding indices, a loose `uniform sampler2D`, and `layout(std140) uniform Name { ... }` blocks. Vanilla's compiler assigns locations and bindings.
- Vanilla draws a full-screen pass with no vertex buffer: `pass.draw(3, 1, 0, 0)` and `gl_VertexID` in the vertex shader.
- `RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE` is `0.0` and `DeviceInfo.isZZeroToOne()` exists. Vanilla depth is reversed compared with what legacy packs expect, so depth must be converted.
- `GameRenderer.renderLevel(DeltaTracker)` calls `LevelRenderer.render(...)`, then clears depth and draws the hand.
- Chat: `Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component)`.
- Keys: `InputConstants.isKeyDown(Window, int)`. Time: `Level.getOverworldClockTime()`. Rain: `Level.getRainLevel(float)`.

## Deviations from the spec

- The GLSL rewriter is hand-written on a small tokenizer. `glsl-transformer` is AGPLv3 and would force that licence on the mod.
- Reload and toggle keys are read from the config file (defaults F9 and F10). They are not in the Controls menu, because that needs Fabric API.
- A depth conversion pass is added (not in the spec) because vanilla depth is reversed.
- `fogColor` and `skyColor` are approximations computed from the time of day, not vanilla's biome-aware values.
- `gbufferProjection` is derived from the camera's base projection, so it does not include view bobbing.

## Review Focus

1. A pack zip whose `shaders/` folder sits inside one wrapper folder (how most packs are zipped) must load. Test in Task 2.
2. An `#include` that climbs out of the pack with `..` must be rejected, not read from disk. Test in Task 2.
3. Pack files with Windows line endings or a UTF-8 byte-order mark must load, and error line numbers must still be right. Test in Task 2.
4. Uniforms declared with precision qualifiers, comma lists, initialisers, or inside `#ifdef` must still be moved into the block. Test in Task 6.
5. `texture2D` and `gl_FragData[n]` used inside a pack's own `#define` macros must be rewritten too. Test in Task 6.

## File Structure

```
settings.gradle, build.gradle, gradle.properties   Gradle build (from the Fabric template, modified)
core/build.gradle                                  plain Java library, JUnit, shaderc for tests
core/src/main/java/dev/afterglow/core/
  PackException.java      error with pack file and line
  PackFiles.java          reads files from a pack folder or zip
  IncludeResolver.java    #include expansion with line origins
  ResolvedSource.java     expanded text + per-line origin
  ShaderPack.java         programs found in a pack
  ShaderPackLoader.java   finds composite/final programs
  SamplerNames.java       sampler name -> colour buffer index / depth / unsupported
  BufferFormat.java       legacy format names
  PassDirectives.java     DRAWBUFFERS / RENDERTARGETS / format constants
  UniformLayout.java      std140 layout of AfterglowUniforms and its writer
  FrameState.java         one frame's uniform values
  FrameInputs.java        raw per-frame values read from the game
  FrameStates.java        FrameInputs -> FrameState
  DepthConvention.java    vanilla depth/projection -> legacy convention
  Celestial.java          sun angle and positions from the clock
  GlslLexer.java          tokenizer
  GlslRewriter.java       legacy GLSL -> vanilla-compiler GLSL
  ShadercValidator.java   compiles GLSL with shaderc to get error text
  PackCompiler.java       ShaderPack -> CompiledPack
core/src/test/java/dev/afterglow/core/...           one test class per class above
testpacks/afterglow-test/shaders/                   the test pack
testpacks/afterglow-broken/shaders/                 a pack with a compile error
src/main/java/dev/afterglow/mod/
  AfterglowMod.java       entrypoint, holds the PackManager
  AfterglowConfig.java    config file
  PackManager.java        load, reload, toggle, failure reporting
  PassRunner.java         GPU objects and per-frame passes
  mixin/LevelRendererMixin.java   depth capture after the level is drawn
  mixin/GameRendererMixin.java    runs passes at the end of renderLevel
  mixin/GpuDeviceMixin.java       reload when the pipeline cache is cleared
src/main/resources/fabric.mod.json, afterglow.mixins.json
```

---

### Task 1: Build scaffold and toolchain

**Files:**
- Create: `settings.gradle`, `build.gradle`, `gradle.properties`, `gradlew`, `gradlew.bat`, `gradle/wrapper/*` (from the Fabric template)
- Create: `core/build.gradle`
- Create: `core/src/test/java/dev/afterglow/core/SmokeTest.java`
- Create: `src/main/java/dev/afterglow/mod/AfterglowMod.java`
- Create: `src/main/resources/fabric.mod.json`, `src/main/resources/afterglow.mixins.json`
- Create: `.gitignore`

**Interfaces:**
- Produces: `./gradlew :core:test` runs core tests; `./gradlew build` builds the mod jar; `./gradlew runClient` starts the game with the mod. Entry class `dev.afterglow.mod.AfterglowMod implements net.fabricmc.api.ClientModInitializer`.

- [ ] **Step 1: Install a Java 25 JDK**

The machine has JDKs 21, 22 and 26 but not 25. Ask the user before running this, because it installs software:

```bash
winget install EclipseAdoptium.Temurin.25.JDK
```

Then find the install path with `ls "/c/Program Files/Eclipse Adoptium/"` and use it as `JAVA_HOME` for every Gradle command in this plan, for example:

```bash
export JAVA_HOME="/c/Program Files/Eclipse Adoptium/jdk-25.0.1.9-hotspot"
```

- [ ] **Step 2: Copy the Fabric template for 26.3**

```bash
SCRATCH="$TEMP/afterglow-template"
git clone --depth 1 https://github.com/FabricMC/fabric-example-mod "$SCRATCH"
cat "$SCRATCH/gradle.properties"
```

Expected: `minecraft_version=26.3`, a `loader_version` of `0.19.5` or newer, and a Loom version of `1.17` or newer. If the default branch targets a different game version, run `git -C "$SCRATCH" branch -r` and check out the branch for 26.3.

Copy the build files only:

```bash
cp -r "$SCRATCH/gradle" "$SCRATCH/gradlew" "$SCRATCH/gradlew.bat" "$SCRATCH/settings.gradle" "$SCRATCH/build.gradle" "$SCRATCH/gradle.properties" "$SCRATCH/.gitignore" .
```

- [ ] **Step 3: Adapt the template**

In `gradle.properties` set:

```properties
mod_version=0.1.0
maven_group=dev.afterglow
archives_base_name=afterglow
```

Remove the `fabric_api_version` line (the property name in the template may differ; remove whichever property holds the Fabric API version).

In `build.gradle`, remove the Fabric API dependency line from the `dependencies` block and add:

```groovy
dependencies {
    implementation project(':core')
    include project(':core')
}
```

Append to `settings.gradle`:

```groovy
include 'core'
```

Append to `.gitignore`:

```
run/
```

- [ ] **Step 4: Create the core module**

Read the JOML version the game ships:

```bash
grep -o '"name": "org.joml:joml:[^"]*"' "$APPDATA/.minecraft/versions/26.3/26.3.json"
```

Create `core/build.gradle`, using that JOML version in place of `1.10.8` if it differs:

```groovy
plugins {
    id 'java-library'
}

group = 'dev.afterglow'
version = rootProject.version

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
}

repositories {
    mavenCentral()
}

def lwjglVersion = '3.4.3'
def os = org.gradle.internal.os.OperatingSystem.current()
def lwjglNatives = os.isWindows() ? 'natives-windows' : (os.isMacOsX() ? 'natives-macos-arm64' : 'natives-linux')

dependencies {
    api 'org.joml:joml:1.10.8'
    compileOnly "org.lwjgl:lwjgl:$lwjglVersion"
    compileOnly "org.lwjgl:lwjgl-shaderc:$lwjglVersion"

    testImplementation platform('org.junit:junit-bom:5.11.4')
    testImplementation 'org.junit.jupiter:junit-jupiter'
    testRuntimeOnly 'org.junit.platform:junit-platform-launcher'
    testImplementation "org.lwjgl:lwjgl:$lwjglVersion"
    testImplementation "org.lwjgl:lwjgl-shaderc:$lwjglVersion"
    testRuntimeOnly "org.lwjgl:lwjgl:$lwjglVersion:$lwjglNatives"
    testRuntimeOnly "org.lwjgl:lwjgl-shaderc:$lwjglVersion:$lwjglNatives"
}

test {
    useJUnitPlatform()
    systemProperty 'afterglow.testpacks', rootProject.file('testpacks').absolutePath
}
```

Create `core/src/test/java/dev/afterglow/core/SmokeTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

class SmokeTest {
    @Test
    void jomlIsOnTheClasspath() {
        assertEquals(1.0f, new Matrix4f().m00());
    }
}
```

- [ ] **Step 5: Create the mod skeleton**

`src/main/java/dev/afterglow/mod/AfterglowMod.java`:

```java
package dev.afterglow.mod;

import net.fabricmc.api.ClientModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AfterglowMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("afterglow");

    @Override
    public void onInitializeClient() {
        LOGGER.info("Afterglow loaded");
    }
}
```

`src/main/resources/fabric.mod.json`:

```json
{
  "schemaVersion": 1,
  "id": "afterglow",
  "version": "${version}",
  "name": "Afterglow",
  "description": "Runs legacy shader packs on Minecraft's Vulkan renderer.",
  "environment": "client",
  "entrypoints": {
    "client": ["dev.afterglow.mod.AfterglowMod"]
  },
  "mixins": ["afterglow.mixins.json"],
  "depends": {
    "fabricloader": ">=0.19.5",
    "minecraft": "~26.3",
    "java": ">=25"
  }
}
```

Copy the template's mixins JSON to `src/main/resources/afterglow.mixins.json`, keep its `compatibilityLevel` value, and set:

```json
"package": "dev.afterglow.mod.mixin",
"mixins": [],
"client": []
```

Delete any template source files and template resources that were not listed above.

- [ ] **Step 6: Build and run the smoke test**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`, with `SmokeTest` passing.

If Maven Central has no `org.lwjgl:lwjgl-shaderc:3.4.3`, stop and report it. Do not substitute another version without asking.

- [ ] **Step 7: Re-check the verified facts against 26.3**

Loom downloads the 26.3 client jar. Find it and print the signatures this plan relies on:

```bash
JAR=$(find ~/.gradle/caches/fabric-loom -name '*26.3*client*.jar' | head -1)
"$JAVA_HOME/bin/javap" -cp "$JAR" \
  com.mojang.blaze3d.systems.GpuDevice \
  com.mojang.blaze3d.systems.RenderPass \
  com.mojang.blaze3d.systems.RenderPassDescriptor \
  com.mojang.blaze3d.systems.CommandEncoder \
  com.mojang.blaze3d.pipeline.RenderPipeline\$Builder \
  com.mojang.blaze3d.pipeline.BindGroupLayout\$Builder \
  com.mojang.blaze3d.pipeline.ColorTargetState \
  com.mojang.blaze3d.shaders.ShaderSource \
  net.minecraft.client.renderer.state.level.CameraRenderState \
  net.minecraft.client.renderer.LevelRenderer \
  net.minecraft.client.renderer.GameRenderer | grep -E 'precompilePipeline|clearPipelineCache|createTexture|createTextureView|createBuffer|writeToBuffer|clearColorTexture|createRenderPass|bindTexture|setUniform| draw\(|withColorAttachment|withColorTargetState|withBindGroupLayout|withPrimitiveTopology|withSampler|withUniform|ColorTargetState\(|get\(|projectionMatrix|viewRotationMatrix| pos;|depthFar|fogType| render\(|renderLevel|mainRenderTarget'
```

Expected: every name in the grep pattern appears, `CameraRenderState`'s fields are `public`, and `LevelRenderer.render` takes `(GraphicsResourceAllocator, DeltaTracker, boolean, CameraRenderState, Matrix4fc, GpuBufferSlice, Vector4f, boolean)`. If anything differs, stop and report the difference before continuing; later tasks' code depends on these.

- [ ] **Step 8: Launch the game once on Vulkan**

Run: `./gradlew runClient`
In the game: Options → Video Settings → Graphics API → Prefer Vulkan, restart when prompted, and confirm the log contains `Afterglow loaded`.
Expected: the title screen appears and the log shows the Vulkan backend in use.

- [ ] **Step 9: Commit**

```bash
git add -A
git commit -m "Add Gradle build, core module and mod skeleton"
```

---

### Task 2: Pack files, includes and program discovery

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PackException.java`, `PackFiles.java`, `ResolvedSource.java`, `IncludeResolver.java`, `ShaderPack.java`, `ShaderPackLoader.java`
- Test: `core/src/test/java/dev/afterglow/core/PackLoadingTest.java`
- Delete: `core/src/test/java/dev/afterglow/core/SmokeTest.java`

**Interfaces:**
- Produces:
  - `PackException(String message, String file, int line)`, checked; `file()` may be null, `line()` is 0 when unknown; `getMessage()` is `file:line: message` when file is set.
  - `PackFiles.open(Path) throws IOException, PackException`; `Optional<String> read(String path) throws IOException` with `/`-separated paths such as `shaders/final.fsh`; `close()`.
  - `ResolvedSource(String text, List<ResolvedSource.LineOrigin> origins)`; `LineOrigin(String file, int line)`; `LineOrigin originOf(int outputLine)` (1-based, clamped).
  - `IncludeResolver.resolve(PackFiles, String path) throws PackException, IOException`.
  - `ShaderPack(String name, List<ShaderPack.ProgramSource> programs)`; `ProgramSource(String name, ResolvedSource vertex, ResolvedSource fragment)` where `vertex` may be null.
  - `ShaderPackLoader.load(String name, PackFiles files) throws PackException, IOException`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/PackLoadingTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackLoadingTest {
    @TempDir Path tmp;

    private void write(Path root, String path, String text) throws IOException {
        Path p = root.resolve(path);
        Files.createDirectories(p.getParent());
        Files.write(p, text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void loadsProgramsInOrderFromAFolder() throws Exception {
        write(tmp, "shaders/final.fsh", "void main() {}\n");
        write(tmp, "shaders/composite1.fsh", "void main() {}\n");
        write(tmp, "shaders/composite.fsh", "void main() {}\n");
        write(tmp, "shaders/composite.vsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("composite", "composite1", "final"),
                pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
            assertNotNull(pack.programs().get(0).vertex());
            assertNull(pack.programs().get(1).vertex());
        }
    }

    @Test
    void packWithNoProgramsIsAnError() throws Exception {
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> ShaderPackLoader.load("p", files));
            assertTrue(e.getMessage().contains("no composite or final"));
        }
    }

    @Test
    void loadsAZipWithAWrapperFolder() throws Exception {
        Path zip = tmp.resolve("pack.zip");
        try (FileSystem fs = FileSystems.newFileSystem(URI.create("jar:" + zip.toUri()), Map.of("create", "true"))) {
            write(fs.getPath("/"), "MyPack-v1/shaders/final.fsh", "void main() {}\n");
        }
        try (PackFiles files = PackFiles.open(zip)) {
            assertEquals(1, ShaderPackLoader.load("p", files).programs().size());
        }
    }

    @Test
    void missingPackIsAnError() {
        assertThrows(PackException.class, () -> PackFiles.open(tmp.resolve("nope.zip")));
    }

    @Test
    void resolvesRelativeAndAbsoluteIncludesWithOrigins() throws Exception {
        write(tmp, "shaders/final.fsh", "line1\n#include \"lib/a.glsl\"\nline3\n");
        write(tmp, "shaders/lib/a.glsl", "a1\n#include \"/lib/b.glsl\"\na3\n");
        write(tmp, "shaders/lib/b.glsl", "b1");
        try (PackFiles files = PackFiles.open(tmp)) {
            ResolvedSource src = IncludeResolver.resolve(files, "shaders/final.fsh");
            assertTrue(src.text().startsWith("line1\na1\nb1\na3\n"));
            assertEquals(new ResolvedSource.LineOrigin("shaders/final.fsh", 1), src.originOf(1));
            assertEquals(new ResolvedSource.LineOrigin("shaders/lib/a.glsl", 1), src.originOf(2));
            assertEquals(new ResolvedSource.LineOrigin("shaders/lib/b.glsl", 1), src.originOf(3));
            assertEquals(new ResolvedSource.LineOrigin("shaders/lib/a.glsl", 3), src.originOf(4));
        }
    }

    @Test
    void includeCycleIsAnErrorNamingTheFile() throws Exception {
        write(tmp, "shaders/final.fsh", "#include \"a.glsl\"\n");
        write(tmp, "shaders/a.glsl", "\n#include \"a.glsl\"\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> IncludeResolver.resolve(files, "shaders/final.fsh"));
            assertEquals("shaders/a.glsl", e.file());
            assertEquals(2, e.line());
        }
    }

    @Test
    void missingIncludeIsAnErrorWithLine() throws Exception {
        write(tmp, "shaders/final.fsh", "x\n#include \"gone.glsl\"\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> IncludeResolver.resolve(files, "shaders/final.fsh"));
            assertEquals("shaders/final.fsh", e.file());
            assertEquals(2, e.line());
        }
    }

    @Test
    void includeCannotEscapeThePack() throws Exception {
        Path pack = tmp.resolve("pack");
        write(pack, "shaders/final.fsh", "#include \"../../secret.txt\"\n");
        write(tmp, "secret.txt", "secret");
        try (PackFiles files = PackFiles.open(pack)) {
            assertThrows(PackException.class, () -> IncludeResolver.resolve(files, "shaders/final.fsh"));
            assertTrue(files.read("../secret.txt").isEmpty());
        }
    }

    @Test
    void windowsLineEndingsAndBomAreNormalised() throws Exception {
        write(tmp, "shaders/final.fsh", "﻿a\r\n#include \"b.glsl\"\r\nc\r\n");
        write(tmp, "shaders/b.glsl", "b\r\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ResolvedSource src = IncludeResolver.resolve(files, "shaders/final.fsh");
            assertFalse(src.text().contains("\r"));
            assertTrue(src.text().startsWith("a\nb\n"));
            assertEquals(new ResolvedSource.LineOrigin("shaders/final.fsh", 3), src.originOf(4));
        }
    }
}
```

Delete `SmokeTest.java`.

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `PackFiles`, `ShaderPackLoader`, `IncludeResolver`.

- [ ] **Step 3: Implement**

`PackException.java`:

```java
package dev.afterglow.core;

public final class PackException extends Exception {
    private final String file;
    private final int line;

    public PackException(String message, String file, int line) {
        super(file == null ? message : file + (line > 0 ? ":" + line : "") + ": " + message);
        this.file = file;
        this.line = line;
    }

    public String file() {
        return file;
    }

    public int line() {
        return line;
    }
}
```

`PackFiles.java`:

```java
package dev.afterglow.core;

import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

public final class PackFiles implements AutoCloseable {
    private final Path root;
    private final Closeable owner;

    private PackFiles(Path root, Closeable owner) {
        this.root = root.normalize();
        this.owner = owner;
    }

    public static PackFiles open(Path pack) throws IOException, PackException {
        if (Files.isDirectory(pack)) {
            return new PackFiles(locateRoot(pack), null);
        }
        if (!Files.isRegularFile(pack)) {
            throw new PackException("pack not found: " + pack.getFileName(), null, 0);
        }
        FileSystem fs;
        try {
            fs = FileSystems.newFileSystem(pack);
        } catch (RuntimeException | IOException e) {
            throw new PackException("pack is not a folder or a zip: " + pack.getFileName(), null, 0);
        }
        try {
            return new PackFiles(locateRoot(fs.getPath("/")), fs);
        } catch (IOException | PackException e) {
            fs.close();
            throw e;
        }
    }

    private static Path locateRoot(Path base) throws IOException, PackException {
        if (Files.isDirectory(base.resolve("shaders"))) {
            return base;
        }
        try (Stream<Path> children = Files.list(base)) {
            List<Path> candidates = children.filter(p -> Files.isDirectory(p.resolve("shaders"))).toList();
            if (candidates.size() == 1) {
                return candidates.get(0);
            }
        }
        throw new PackException("pack has no shaders folder", null, 0);
    }

    public Optional<String> read(String path) throws IOException {
        Path p = root.resolve(path).normalize();
        if (!p.startsWith(root) || !Files.isRegularFile(p)) {
            return Optional.empty();
        }
        String text = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        return Optional.of(text.replace("\r\n", "\n").replace('\r', '\n'));
    }

    @Override
    public void close() throws IOException {
        if (owner != null) {
            owner.close();
        }
    }
}
```

`ResolvedSource.java`:

```java
package dev.afterglow.core;

import java.util.List;

public record ResolvedSource(String text, List<LineOrigin> origins) {
    public record LineOrigin(String file, int line) {}

    public LineOrigin originOf(int outputLine) {
        if (origins.isEmpty()) {
            return new LineOrigin(null, 0);
        }
        int index = Math.max(0, Math.min(origins.size() - 1, outputLine - 1));
        return origins.get(index);
    }
}
```

`IncludeResolver.java`:

```java
package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class IncludeResolver {
    private static final Pattern INCLUDE = Pattern.compile("^\\s*#\\s*include\\s+\"([^\"]+)\"");
    private static final int MAX_DEPTH = 32;

    private IncludeResolver() {}

    public static ResolvedSource resolve(PackFiles files, String path) throws PackException, IOException {
        StringBuilder text = new StringBuilder();
        List<ResolvedSource.LineOrigin> origins = new ArrayList<>();
        append(files, path, null, 0, new ArrayDeque<>(), text, origins);
        return new ResolvedSource(text.toString(), List.copyOf(origins));
    }

    private static void append(PackFiles files, String path, String fromFile, int fromLine, Deque<String> stack,
                               StringBuilder text, List<ResolvedSource.LineOrigin> origins)
            throws PackException, IOException {
        if (stack.contains(path)) {
            throw new PackException("include cycle through " + path, fromFile, fromLine);
        }
        if (stack.size() >= MAX_DEPTH) {
            throw new PackException("includes nested too deeply", fromFile, fromLine);
        }
        Optional<String> source = files.read(path);
        if (source.isEmpty()) {
            throw new PackException("file not found: " + path, fromFile, fromLine);
        }
        stack.push(path);
        String[] lines = source.get().split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = INCLUDE.matcher(lines[i]);
            if (m.find()) {
                append(files, target(path, m.group(1), i + 1), path, i + 1, stack, text, origins);
            } else {
                text.append(lines[i]).append('\n');
                origins.add(new ResolvedSource.LineOrigin(path, i + 1));
            }
        }
        stack.pop();
    }

    private static String target(String includingFile, String include, int line) throws PackException {
        int slash = includingFile.lastIndexOf('/');
        String parent = slash < 0 ? "" : includingFile.substring(0, slash);
        String base = include.startsWith("/") ? "shaders" + include : parent + "/" + include;
        Deque<String> parts = new ArrayDeque<>();
        for (String part : base.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    throw new PackException("include leaves the pack: " + include, includingFile, line);
                }
                parts.removeLast();
            } else {
                parts.addLast(part);
            }
        }
        String joined = String.join("/", parts);
        if (!joined.startsWith("shaders/")) {
            throw new PackException("include leaves the shaders folder: " + include, includingFile, line);
        }
        return joined;
    }
}
```

`ShaderPack.java`:

```java
package dev.afterglow.core;

import java.util.List;

public record ShaderPack(String name, List<ProgramSource> programs) {
    /** vertex is null when the pack has no .vsh for this program. */
    public record ProgramSource(String name, ResolvedSource vertex, ResolvedSource fragment) {}
}
```

`ShaderPackLoader.java`:

```java
package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class ShaderPackLoader {
    private ShaderPackLoader() {}

    public static ShaderPack load(String name, PackFiles files) throws PackException, IOException {
        List<String> names = new ArrayList<>();
        names.add("composite");
        for (int i = 1; i <= 99; i++) {
            names.add("composite" + i);
        }
        names.add("final");

        List<ShaderPack.ProgramSource> programs = new ArrayList<>();
        for (String program : names) {
            String fragmentPath = "shaders/" + program + ".fsh";
            if (files.read(fragmentPath).isEmpty()) {
                continue;
            }
            ResolvedSource fragment = IncludeResolver.resolve(files, fragmentPath);
            String vertexPath = "shaders/" + program + ".vsh";
            ResolvedSource vertex = files.read(vertexPath).isPresent() ? IncludeResolver.resolve(files, vertexPath) : null;
            programs.add(new ShaderPack.ProgramSource(program, vertex, fragment));
        }
        if (programs.isEmpty()) {
            throw new PackException("pack has no composite or final programs", null, 0);
        }
        return new ShaderPack(name, List.copyOf(programs));
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all nine tests in `PackLoadingTest` pass.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add pack file access, include resolution and program discovery"
```

---

### Task 3: Sampler names, buffer formats and pass directives

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/SamplerNames.java`, `BufferFormat.java`, `PassDirectives.java`
- Test: `core/src/test/java/dev/afterglow/core/PassDirectivesTest.java`

**Interfaces:**
- Consumes: `PackException`.
- Produces:
  - `SamplerNames.DEPTH = -1`, `SamplerNames.UNSUPPORTED = -2`, `int SamplerNames.resolve(String name)` returning 0 to 7 for colour buffers.
  - `enum BufferFormat` whose constant names equal `com.mojang.blaze3d.GpuFormat` constant names; `static Optional<BufferFormat> byLegacyName(String)`.
  - `PassDirectives(int[] drawBuffers, Map<Integer, BufferFormat> formats)`; `static PassDirectives parse(String fragmentSource) throws PackException`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/PassDirectivesTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class PassDirectivesTest {
    @Test
    void defaultsToBufferZero() throws Exception {
        assertArrayEquals(new int[] {0}, PassDirectives.parse("void main() {}").drawBuffers());
    }

    @Test
    void readsDrawBuffers() throws Exception {
        assertArrayEquals(new int[] {0, 3, 5}, PassDirectives.parse("/* DRAWBUFFERS:035 */").drawBuffers());
    }

    @Test
    void readsRenderTargetsAndPrefersThem() throws Exception {
        String src = "/* DRAWBUFFERS:0 */\n/* RENDERTARGETS: 2, 7 */";
        assertArrayEquals(new int[] {2, 7}, PassDirectives.parse(src).drawBuffers());
    }

    @Test
    void rejectsBuffersAboveSeven() {
        assertThrows(PackException.class, () -> PassDirectives.parse("/* DRAWBUFFERS:08 */"));
        assertThrows(PackException.class, () -> PassDirectives.parse("/* RENDERTARGETS: 0,12 */"));
    }

    @Test
    void rejectsDuplicateBuffers() {
        assertThrows(PackException.class, () -> PassDirectives.parse("/* DRAWBUFFERS:00 */"));
    }

    @Test
    void readsFormatsIncludingAliasesAndCommentedConstants() throws Exception {
        String src = "const int colortex1Format = RGBA16F;\n/*\nconst int gaux1Format = R8;\n*/";
        assertEquals(Map.of(1, BufferFormat.RGBA16_FLOAT, 4, BufferFormat.R8_UNORM), PassDirectives.parse(src).formats());
    }

    @Test
    void rgbFormatsWidenToRgba() throws Exception {
        assertEquals(BufferFormat.RGBA16_FLOAT, PassDirectives.parse("const int colortex0Format = RGB16F;").formats().get(0));
    }

    @Test
    void unknownFormatIsAnError() {
        assertThrows(PackException.class, () -> PassDirectives.parse("const int colortex0Format = BANANA;"));
    }

    @Test
    void formatConstantsForOtherBuffersAreIgnored() throws Exception {
        assertTrue(PassDirectives.parse("const int shadowcolor0Format = RGBA8;").formats().isEmpty());
    }

    @Test
    void resolvesSamplerNames() {
        assertEquals(0, SamplerNames.resolve("colortex0"));
        assertEquals(7, SamplerNames.resolve("gaux4"));
        assertEquals(3, SamplerNames.resolve("composite"));
        assertEquals(SamplerNames.DEPTH, SamplerNames.resolve("depthtex1"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("shadowtex0"));
        assertEquals(SamplerNames.UNSUPPORTED, SamplerNames.resolve("colortex8"));
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test --tests '*PassDirectivesTest'`
Expected: compilation fails with "cannot find symbol" for `PassDirectives`, `BufferFormat`, `SamplerNames`.

- [ ] **Step 3: Implement**

`SamplerNames.java`:

```java
package dev.afterglow.core;

import java.util.Map;

public final class SamplerNames {
    public static final int DEPTH = -1;
    public static final int UNSUPPORTED = -2;

    private static final Map<String, Integer> NAMES = Map.ofEntries(
        Map.entry("gcolor", 0), Map.entry("gdepth", 1), Map.entry("gnormal", 2), Map.entry("composite", 3),
        Map.entry("gaux1", 4), Map.entry("gaux2", 5), Map.entry("gaux3", 6), Map.entry("gaux4", 7),
        Map.entry("depthtex0", DEPTH), Map.entry("depthtex1", DEPTH), Map.entry("depthtex2", DEPTH),
        Map.entry("gdepthtex", DEPTH));

    private SamplerNames() {}

    public static int resolve(String name) {
        if (name.length() == 9 && name.startsWith("colortex")) {
            char c = name.charAt(8);
            return c >= '0' && c <= '7' ? c - '0' : UNSUPPORTED;
        }
        return NAMES.getOrDefault(name, UNSUPPORTED);
    }
}
```

`BufferFormat.java`:

```java
package dev.afterglow.core;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Constant names match com.mojang.blaze3d.GpuFormat. Three-channel formats widen to four channels. */
public enum BufferFormat {
    RGBA8_UNORM("RGBA8", "RGB8"),
    RGBA16_UNORM("RGBA16", "RGB16"),
    RGBA16_FLOAT("RGBA16F", "RGB16F"),
    RGBA32_FLOAT("RGBA32F", "RGB32F"),
    RGBA8_SNORM("RGBA8_SNORM", "RGB8_SNORM"),
    RGBA16_SNORM("RGBA16_SNORM", "RGB16_SNORM"),
    R8_UNORM("R8"),
    RG8_UNORM("RG8"),
    R16_UNORM("R16"),
    RG16_UNORM("RG16"),
    R16_FLOAT("R16F"),
    RG16_FLOAT("RG16F"),
    R32_FLOAT("R32F"),
    RG32_FLOAT("RG32F"),
    RG11B10_FLOAT("R11F_G11F_B10F"),
    RGB10A2_UNORM("RGB10_A2");

    private final List<String> legacyNames;

    BufferFormat(String... legacyNames) {
        this.legacyNames = List.of(legacyNames);
    }

    public static Optional<BufferFormat> byLegacyName(String name) {
        return Arrays.stream(values()).filter(f -> f.legacyNames.contains(name)).findFirst();
    }
}
```

`PassDirectives.java`:

```java
package dev.afterglow.core;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record PassDirectives(int[] drawBuffers, Map<Integer, BufferFormat> formats) {
    private static final Pattern DRAWBUFFERS = Pattern.compile("/\\*\\s*DRAWBUFFERS:\\s*([0-9A-Za-z]+)\\s*\\*/");
    private static final Pattern RENDERTARGETS = Pattern.compile("/\\*\\s*RENDERTARGETS:\\s*([0-9,\\s]+?)\\s*\\*/");
    private static final Pattern FORMAT = Pattern.compile("const\\s+int\\s+(\\w+)Format\\s*=\\s*(\\w+)\\s*;");

    public static PassDirectives parse(String source) throws PackException {
        int[] buffers = {0};

        String drawBuffers = last(DRAWBUFFERS, source);
        if (drawBuffers != null) {
            buffers = new int[drawBuffers.length()];
            for (int i = 0; i < buffers.length; i++) {
                buffers[i] = index(String.valueOf(drawBuffers.charAt(i)));
            }
        }
        String renderTargets = last(RENDERTARGETS, source);
        if (renderTargets != null) {
            String[] parts = renderTargets.split(",");
            buffers = new int[parts.length];
            for (int i = 0; i < parts.length; i++) {
                buffers[i] = index(parts[i].trim());
            }
        }
        Set<Integer> seen = new HashSet<>();
        for (int buffer : buffers) {
            if (!seen.add(buffer)) {
                throw new PackException("colour buffer " + buffer + " is listed twice in the draw buffers", null, 0);
            }
        }

        Map<Integer, BufferFormat> formats = new HashMap<>();
        Matcher m = FORMAT.matcher(source);
        while (m.find()) {
            int buffer = SamplerNames.resolve(m.group(1));
            if (buffer < 0) {
                continue;
            }
            Optional<BufferFormat> format = BufferFormat.byLegacyName(m.group(2));
            if (format.isEmpty()) {
                throw new PackException("unknown buffer format " + m.group(2) + " for " + m.group(1), null, 0);
            }
            formats.put(buffer, format.get());
        }
        return new PassDirectives(buffers, Map.copyOf(formats));
    }

    private static String last(Pattern pattern, String source) {
        Matcher m = pattern.matcher(source);
        String found = null;
        while (m.find()) {
            found = m.group(1);
        }
        return found;
    }

    private static int index(String text) throws PackException {
        try {
            int value = Integer.parseInt(text);
            if (value >= 0 && value <= 7) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // reported below
        }
        throw new PackException("draw buffer '" + text + "' is not in the range 0 to 7", null, 0);
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test --tests '*PassDirectivesTest'`
Expected: all ten tests pass.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add sampler names, buffer formats and pass directive parsing"
```

---

### Task 4: Uniform block layout and writer

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/FrameState.java`, `UniformLayout.java`
- Test: `core/src/test/java/dev/afterglow/core/UniformLayoutTest.java`

**Interfaces:**
- Produces:
  - `FrameState` record with the 29 components listed in the code below, in that order.
  - `UniformLayout.STANDARD`; `BLOCK_NAME = "AfterglowUniforms"`; `MEMBER_PREFIX = "afterglow_u_"`; `int size()`; `boolean has(String name)`; `int offsetOf(String name)`; `String glslBlock()`; `void write(FrameState state, ByteBuffer buffer)` using absolute puts from offset 0.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/UniformLayoutTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class UniformLayoutTest {
    static FrameState sample() {
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f().translation(7, 8, 9);
        return new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, new Vector3f(10, 20, 30), v, v, v, v, v, v, v, m, m, m, m, m, m);
    }

    @Test
    void offsetsFollowStd140() {
        UniformLayout l = UniformLayout.STANDARD;
        assertEquals(0, l.offsetOf("viewWidth"));
        assertEquals(4, l.offsetOf("viewHeight"));
        assertEquals(56, l.offsetOf("sunAngle"));
        assertEquals(64, l.offsetOf("cameraPosition"));
        assertEquals(80, l.offsetOf("previousCameraPosition"));
        assertEquals(176, l.offsetOf("skyColor"));
        assertEquals(192, l.offsetOf("gbufferModelView"));
        assertEquals(512, l.offsetOf("gbufferPreviousProjection"));
        assertEquals(576, l.size());
    }

    @Test
    void knowsItsMembers() {
        assertTrue(UniformLayout.STANDARD.has("frameTimeCounter"));
        assertFalse(UniformLayout.STANDARD.has("shadowProjection"));
    }

    @Test
    void writesValuesAtTheirOffsets() {
        ByteBuffer buf = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        UniformLayout.STANDARD.write(sample(), buf);
        assertEquals(1920f, buf.getFloat(0));
        assertEquals(42, buf.getInt(UniformLayout.STANDARD.offsetOf("frameCounter")));
        assertEquals(6000, buf.getInt(UniformLayout.STANDARD.offsetOf("worldTime")));
        assertEquals(20f, buf.getFloat(64 + 4));
        assertEquals(30f, buf.getFloat(64 + 8));
        // column-major: translation lives in column 3, elements 12..14
        assertEquals(7f, buf.getFloat(192 + 12 * 4));
        assertEquals(9f, buf.getFloat(192 + 14 * 4));
        assertEquals(0, buf.position());
    }

    @Test
    void glslBlockDeclaresPrefixedMembersInOrder() {
        String block = UniformLayout.STANDARD.glslBlock();
        assertTrue(block.startsWith("layout(std140) uniform AfterglowUniforms {\n"));
        assertTrue(block.contains("    float afterglow_u_viewWidth;\n"));
        assertTrue(block.contains("    int afterglow_u_frameCounter;\n"));
        assertTrue(block.contains("    vec3 afterglow_u_cameraPosition;\n"));
        assertTrue(block.contains("    mat4 afterglow_u_gbufferProjectionInverse;\n"));
        assertTrue(block.indexOf("afterglow_u_sunAngle") < block.indexOf("afterglow_u_cameraPosition"));
        assertTrue(block.endsWith("};\n"));
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test --tests '*UniformLayoutTest'`
Expected: compilation fails with "cannot find symbol" for `FrameState`, `UniformLayout`.

- [ ] **Step 3: Implement**

`FrameState.java`:

```java
package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector3fc;

public record FrameState(
    float viewWidth, float viewHeight, float aspectRatio, float near, float far,
    int frameCounter, float frameTime, float frameTimeCounter,
    int worldTime, int worldDay, float rainStrength, float wetness, int isEyeInWater,
    float eyeAltitude, float sunAngle,
    Vector3fc cameraPosition, Vector3fc previousCameraPosition,
    Vector3fc sunPosition, Vector3fc moonPosition, Vector3fc shadowLightPosition, Vector3fc upPosition,
    Vector3fc fogColor, Vector3fc skyColor,
    Matrix4fc gbufferModelView, Matrix4fc gbufferModelViewInverse, Matrix4fc gbufferPreviousModelView,
    Matrix4fc gbufferProjection, Matrix4fc gbufferProjectionInverse, Matrix4fc gbufferPreviousProjection) {}
```

`UniformLayout.java`:

```java
package dev.afterglow.core;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.joml.Matrix4fc;
import org.joml.Vector3fc;

public final class UniformLayout {
    public static final String BLOCK_NAME = "AfterglowUniforms";
    public static final String MEMBER_PREFIX = "afterglow_u_";

    private enum Type {
        FLOAT("float", 4, 4), INT("int", 4, 4), VEC3("vec3", 12, 16), MAT4("mat4", 64, 16);

        final String glsl;
        final int size;
        final int align;

        Type(String glsl, int size, int align) {
            this.glsl = glsl;
            this.size = size;
            this.align = align;
        }
    }

    private record Field(String name, Type type, int offset, Function<FrameState, Object> value) {}

    public static final UniformLayout STANDARD = new UniformLayout();

    private final List<Field> fields = new ArrayList<>();
    private final Map<String, Field> byName = new LinkedHashMap<>();
    private int cursor;

    private UniformLayout() {
        add("viewWidth", Type.FLOAT, FrameState::viewWidth);
        add("viewHeight", Type.FLOAT, FrameState::viewHeight);
        add("aspectRatio", Type.FLOAT, FrameState::aspectRatio);
        add("near", Type.FLOAT, FrameState::near);
        add("far", Type.FLOAT, FrameState::far);
        add("frameCounter", Type.INT, FrameState::frameCounter);
        add("frameTime", Type.FLOAT, FrameState::frameTime);
        add("frameTimeCounter", Type.FLOAT, FrameState::frameTimeCounter);
        add("worldTime", Type.INT, FrameState::worldTime);
        add("worldDay", Type.INT, FrameState::worldDay);
        add("rainStrength", Type.FLOAT, FrameState::rainStrength);
        add("wetness", Type.FLOAT, FrameState::wetness);
        add("isEyeInWater", Type.INT, FrameState::isEyeInWater);
        add("eyeAltitude", Type.FLOAT, FrameState::eyeAltitude);
        add("sunAngle", Type.FLOAT, FrameState::sunAngle);
        add("cameraPosition", Type.VEC3, FrameState::cameraPosition);
        add("previousCameraPosition", Type.VEC3, FrameState::previousCameraPosition);
        add("sunPosition", Type.VEC3, FrameState::sunPosition);
        add("moonPosition", Type.VEC3, FrameState::moonPosition);
        add("shadowLightPosition", Type.VEC3, FrameState::shadowLightPosition);
        add("upPosition", Type.VEC3, FrameState::upPosition);
        add("fogColor", Type.VEC3, FrameState::fogColor);
        add("skyColor", Type.VEC3, FrameState::skyColor);
        add("gbufferModelView", Type.MAT4, FrameState::gbufferModelView);
        add("gbufferModelViewInverse", Type.MAT4, FrameState::gbufferModelViewInverse);
        add("gbufferPreviousModelView", Type.MAT4, FrameState::gbufferPreviousModelView);
        add("gbufferProjection", Type.MAT4, FrameState::gbufferProjection);
        add("gbufferProjectionInverse", Type.MAT4, FrameState::gbufferProjectionInverse);
        add("gbufferPreviousProjection", Type.MAT4, FrameState::gbufferPreviousProjection);
    }

    private void add(String name, Type type, Function<FrameState, Object> value) {
        int offset = (cursor + type.align - 1) / type.align * type.align;
        Field field = new Field(name, type, offset, value);
        fields.add(field);
        byName.put(name, field);
        cursor = offset + type.size;
    }

    public int size() {
        return (cursor + 15) / 16 * 16;
    }

    public boolean has(String name) {
        return byName.containsKey(name);
    }

    public int offsetOf(String name) {
        return byName.get(name).offset();
    }

    public String glslBlock() {
        StringBuilder sb = new StringBuilder("layout(std140) uniform " + BLOCK_NAME + " {\n");
        for (Field f : fields) {
            sb.append("    ").append(f.type().glsl).append(' ').append(MEMBER_PREFIX).append(f.name()).append(";\n");
        }
        return sb.append("};\n").toString();
    }

    /** Writes with absolute puts starting at offset 0. The buffer's position is not changed. */
    public void write(FrameState state, ByteBuffer buffer) {
        for (Field f : fields) {
            Object value = f.value().apply(state);
            switch (f.type()) {
                case FLOAT -> buffer.putFloat(f.offset(), ((Number) value).floatValue());
                case INT -> buffer.putInt(f.offset(), ((Number) value).intValue());
                case VEC3 -> {
                    Vector3fc v = (Vector3fc) value;
                    buffer.putFloat(f.offset(), v.x());
                    buffer.putFloat(f.offset() + 4, v.y());
                    buffer.putFloat(f.offset() + 8, v.z());
                }
                case MAT4 -> ((Matrix4fc) value).get(f.offset(), buffer);
            }
        }
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test --tests '*UniformLayoutTest'`
Expected: all four tests pass.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add the uniform block layout and writer"
```

---

### Task 5: Depth convention, celestial maths and frame state

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/DepthConvention.java`, `Celestial.java`, `FrameInputs.java`, `FrameStates.java`
- Test: `core/src/test/java/dev/afterglow/core/FrameStatesTest.java`

**Interfaces:**
- Consumes: `FrameState`.
- Produces:
  - `DepthConvention(float clipScale, float clipOffset, float depthScale, float depthOffset)`; `static DepthConvention detect(Matrix4fc vanillaProjection, boolean zZeroToOne)`; `Matrix4f toLegacyProjection(Matrix4fc vanillaProjection, Matrix4f dest)`. A legacy depth value is `vanillaDepth * depthScale + depthOffset`.
  - `Celestial.celestialAngle(long dayTime)`, `Celestial.sunAngle(float celestialAngle)`, `Celestial.sunDirection(Matrix4fc modelView, float celestialAngle, Vector3f dest)` (length 100).
  - `FrameInputs(int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation, Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater, int frameCounter, float frameTime, float frameTimeCounter)`.
  - `FrameStates.compute(FrameInputs in, FrameState previous)` where `previous` may be null.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/FrameStatesTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class FrameStatesTest {
    static final float FOV = (float) Math.toRadians(70);
    static final float ASPECT = 16f / 9f;
    static final Matrix4f LEGACY = new Matrix4f().setPerspective(FOV, ASPECT, 0.05f, 256f, false);

    static void assertMatrixEquals(Matrix4f expected, Matrix4f actual) {
        assertTrue(expected.equals(actual, 1e-4f), "expected\n" + expected + "but was\n" + actual);
    }

    @Test
    void reversedZeroToOneProjectionConvertsToLegacy() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        DepthConvention c = DepthConvention.detect(vanilla, true);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(vanilla, new Matrix4f()));
        assertEquals(-1f, c.depthScale());
        assertEquals(1f, c.depthOffset());
    }

    @Test
    void standardZeroToOneProjectionConvertsToLegacy() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 0.05f, 256f, true);
        DepthConvention c = DepthConvention.detect(vanilla, true);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(vanilla, new Matrix4f()));
        assertEquals(1f, c.depthScale());
        assertEquals(0f, c.depthOffset());
    }

    @Test
    void legacyProjectionIsLeftAlone() {
        DepthConvention c = DepthConvention.detect(LEGACY, false);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(LEGACY, new Matrix4f()));
        assertEquals(1f, c.depthScale());
    }

    @Test
    void reversedMinusOneToOneProjectionConvertsToLegacy() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, false);
        DepthConvention c = DepthConvention.detect(vanilla, false);
        assertMatrixEquals(LEGACY, c.toLegacyProjection(vanilla, new Matrix4f()));
        assertEquals(-1f, c.depthScale());
        assertEquals(1f, c.depthOffset());
    }

    @Test
    void convertedDepthMatchesLegacyDepthForAPoint() {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        DepthConvention c = DepthConvention.detect(vanilla, true);
        Vector4f p = new Vector4f(1, 2, -30, 1);
        Vector4f v = vanilla.transform(new Vector4f(p));
        Vector4f l = LEGACY.transform(new Vector4f(p));
        float vanillaDepth = v.z / v.w;
        float legacyDepth = l.z / l.w * 0.5f + 0.5f;
        assertEquals(legacyDepth, vanillaDepth * c.depthScale() + c.depthOffset(), 1e-5f);
    }

    @Test
    void celestialAngleAtNoonAndMidnight() {
        assertEquals(0f, Celestial.celestialAngle(6000), 1e-6f);
        assertEquals(0.5f, Celestial.celestialAngle(18000), 1e-6f);
        assertEquals(0.25f, Celestial.sunAngle(0f), 1e-6f);
        assertEquals(0.75f, Celestial.sunAngle(0.5f), 1e-6f);
        assertEquals(0.05f, Celestial.sunAngle(0.8f), 1e-6f);
    }

    @Test
    void sunIsOverheadAtNoonAndBelowAtMidnight() {
        Vector3f noon = Celestial.sunDirection(new Matrix4f(), 0f, new Vector3f());
        assertTrue(noon.equals(new Vector3f(0, 100, 0), 1e-3f), noon.toString());
        Vector3f midnight = Celestial.sunDirection(new Matrix4f(), 0.5f, new Vector3f());
        assertTrue(midnight.equals(new Vector3f(0, -100, 0), 1e-3f), midnight.toString());
    }

    @Test
    void sunSetsTowardsNegativeX() {
        Vector3f dusk = Celestial.sunDirection(new Matrix4f(), 0.25f, new Vector3f());
        assertTrue(dusk.equals(new Vector3f(-100, 0, 0), 1e-3f), dusk.toString());
    }

    static FrameInputs inputs(Vector3f camera, int frame) {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        return new FrameInputs(1920, 1080, vanilla, true, new Matrix4f().rotateY(1f), camera, 256f, 30000L, 0.5f, 1,
            frame, 0.016f, 2f);
    }

    @Test
    void computesAFrameState() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        assertEquals(1920f, s.viewWidth());
        assertEquals(1920f / 1080f, s.aspectRatio(), 1e-6f);
        assertEquals(0.05f, s.near(), 1e-4f);
        assertEquals(256f, s.far());
        assertEquals(6000, s.worldTime());
        assertEquals(1, s.worldDay());
        assertEquals(64f, s.eyeAltitude());
        assertEquals(0.5f, s.rainStrength());
        assertEquals(1, s.isEyeInWater());
        assertEquals(7, s.frameCounter());
        assertMatrixEquals(LEGACY, new Matrix4f(s.gbufferProjection()));
        assertMatrixEquals(new Matrix4f(), new Matrix4f(s.gbufferProjection()).mul(s.gbufferProjectionInverse()));
        assertMatrixEquals(new Matrix4f(), new Matrix4f(s.gbufferModelView()).mul(s.gbufferModelViewInverse()));
        // noon: sun is the shadow light, and the sky is bright
        assertEquals(s.sunPosition(), s.shadowLightPosition());
        assertTrue(s.skyColor().z() > 0.9f);
        // first frame: previous values equal current values
        assertEquals(s.cameraPosition(), s.previousCameraPosition());
        assertMatrixEquals(new Matrix4f(s.gbufferModelView()), new Matrix4f(s.gbufferPreviousModelView()));
    }

    @Test
    void carriesThePreviousFrameForward() {
        FrameState first = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        FrameState second = FrameStates.compute(inputs(new Vector3f(5, 64, 3), 8), first);
        assertEquals(new Vector3f(1, 64, 3), second.previousCameraPosition());
        assertEquals(new Vector3f(5, 64, 3), second.cameraPosition());
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test --tests '*FrameStatesTest'`
Expected: compilation fails with "cannot find symbol" for `DepthConvention`, `Celestial`, `FrameInputs`, `FrameStates`.

- [ ] **Step 3: Implement**

`DepthConvention.java`:

```java
package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Maps vanilla's clip-space z and stored depth to the convention legacy packs expect:
 * normalised z from -1 at the near plane to 1 at the far plane, stored depth from 0 to 1.
 * Legacy clip z is vanillaClipZ * clipScale + vanillaClipW * clipOffset.
 */
public record DepthConvention(float clipScale, float clipOffset, float depthScale, float depthOffset) {
    public static DepthConvention detect(Matrix4fc projection, boolean zZeroToOne) {
        boolean reversed = ndcZ(projection, 1f) > ndcZ(projection, 100f);
        float clipScale;
        float clipOffset;
        if (zZeroToOne) {
            clipScale = reversed ? -2f : 2f;
            clipOffset = reversed ? 1f : -1f;
        } else {
            clipScale = reversed ? -1f : 1f;
            clipOffset = 0f;
        }
        return new DepthConvention(clipScale, clipOffset, reversed ? -1f : 1f, reversed ? 1f : 0f);
    }

    private static float ndcZ(Matrix4fc p, float distance) {
        float z = p.m22() * -distance + p.m32();
        float w = p.m23() * -distance + p.m33();
        return z / w;
    }

    public Matrix4f toLegacyProjection(Matrix4fc vanillaProjection, Matrix4f dest) {
        return new Matrix4f().m22(clipScale).m32(clipOffset).mul(vanillaProjection, dest);
    }
}
```

`Celestial.java`:

```java
package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

public final class Celestial {
    private Celestial() {}

    /** 0 at noon, 0.5 at midnight, as vanilla computes it from the day clock. */
    public static float celestialAngle(long dayTime) {
        double d = dayTime / 24000.0 - 0.25;
        d -= Math.floor(d);
        double e = 0.5 - Math.cos(d * Math.PI) / 2.0;
        return (float) ((d * 2.0 + e) / 3.0);
    }

    /** The legacy sunAngle uniform: 0 at sunrise, 0.25 at noon, 0.5 at sunset. */
    public static float sunAngle(float celestialAngle) {
        return celestialAngle < 0.75f ? celestialAngle + 0.25f : celestialAngle - 0.75f;
    }

    /** View-space direction to the sun, length 100. */
    public static Vector3f sunDirection(Matrix4fc modelView, float celestialAngle, Vector3f dest) {
        return new Matrix4f(modelView)
            .rotateY((float) Math.toRadians(-90))
            .rotateX(celestialAngle * (float) (Math.PI * 2))
            .transformDirection(dest.set(0, 100, 0));
    }
}
```

`FrameInputs.java`:

```java
package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector3fc;

public record FrameInputs(
    int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation,
    Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater,
    int frameCounter, float frameTime, float frameTimeCounter) {}
```

`FrameStates.java`:

```java
package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class FrameStates {
    private FrameStates() {}

    public static FrameState compute(FrameInputs in, FrameState previous) {
        DepthConvention convention = DepthConvention.detect(in.vanillaProjection(), in.zZeroToOne());
        Matrix4f projection = convention.toLegacyProjection(in.vanillaProjection(), new Matrix4f());
        Matrix4f modelView = new Matrix4f(in.viewRotation());
        Vector3f camera = new Vector3f(in.cameraPosition());

        float angle = Celestial.celestialAngle(in.dayTime());
        float sunAngle = Celestial.sunAngle(angle);
        Vector3f sun = Celestial.sunDirection(modelView, angle, new Vector3f());
        Vector3f moon = new Vector3f(sun).negate();
        Vector3f up = modelView.transformDirection(new Vector3f(0, 100, 0));
        float daylight = Math.clamp((float) Math.cos(angle * Math.PI * 2) * 2f + 0.5f, 0f, 1f);

        return new FrameState(
            in.width(), in.height(), (float) in.width() / in.height(),
            projection.m32() / (projection.m22() - 1f), in.far(),
            in.frameCounter(), in.frameTime(), in.frameTimeCounter(),
            (int) Math.floorMod(in.dayTime(), 24000L), (int) Math.floorDiv(in.dayTime(), 24000L),
            in.rain(), in.rain(), in.eyeInWater(), camera.y, sunAngle,
            camera, previous == null ? camera : previous.cameraPosition(),
            sun, moon, sunAngle < 0.5f ? sun : moon, up,
            new Vector3f(0.75f, 0.85f, 1.0f).mul(daylight), new Vector3f(0.47f, 0.65f, 1.0f).mul(daylight),
            modelView, modelView.invert(new Matrix4f()),
            previous == null ? modelView : previous.gbufferModelView(),
            projection, projection.invert(new Matrix4f()),
            previous == null ? projection : previous.gbufferProjection());
    }
}
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test --tests '*FrameStatesTest'`
Expected: all ten tests pass.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add depth convention, celestial maths and frame state computation"
```

---

### Task 6: GLSL tokenizer and rewriter

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/GlslLexer.java`, `GlslRewriter.java`
- Test: `core/src/test/java/dev/afterglow/core/GlslRewriterTest.java`

**Interfaces:**
- Consumes: `UniformLayout.STANDARD`, `PackException`.
- Produces:
  - `GlslLexer.lex(String) -> List<GlslLexer.Token>`; `Token(Kind kind, String text)`; `Kind { IDENT, NUMBER, PUNCT, SPACE, COMMENT, DIRECTIVE }`; `GlslLexer.join(List<Token>)`.
  - `GlslRewriter.Stage { VERTEX, FRAGMENT }`.
  - `GlslRewriter.Result(String source, List<String> samplers, List<String> unknownUniforms, boolean usesUniformBlock)`.
  - `GlslRewriter.rewrite(String source, Stage stage, int drawBufferCount) throws PackException`.
  - `GlslRewriter.DEFAULT_VERTEX`, a ready-to-compile vertex shader that writes `out vec2 texcoord`.
  - Body line numbers are preserved: a compiler error on line N of the output refers to line N of the input.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/GlslRewriterTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Result;
import dev.afterglow.core.GlslRewriter.Stage;
import java.util.List;
import org.junit.jupiter.api.Test;

class GlslRewriterTest {
    static Result frag(String src) throws PackException {
        return GlslRewriter.rewrite(src, Stage.FRAGMENT, 2);
    }

    /** The rewritten source after the generated header. */
    static String body(Result r) {
        return r.source().substring(r.source().indexOf("#line 1\n") + "#line 1\n".length());
    }

    @Test
    void lexerRoundTrips() {
        String src = "#version 120\nuniform float x; // c\n/* b */ void main() { a = 1.0e-3 + .5; }\n#define A \\\n 1\n";
        assertEquals(src, GlslLexer.join(GlslLexer.lex(src)));
    }

    @Test
    void lexerKeepsMultiLineDirectivesTogether() {
        List<GlslLexer.Token> tokens = GlslLexer.lex("#define A \\\n 1\nx");
        assertEquals(GlslLexer.Kind.DIRECTIVE, tokens.get(0).kind());
        assertEquals("#define A \\\n 1", tokens.get(0).text());
    }

    @Test
    void versionIsRaisedTo330AndKeptWhenHigher() throws Exception {
        assertTrue(frag("#version 120\nvoid main() {}").source().startsWith("#version 330\n"));
        assertTrue(frag("#version 450 compatibility\nvoid main() {}").source().startsWith("#version 450\n"));
        assertTrue(frag("void main() {}").source().startsWith("#version 330\n"));
    }

    @Test
    void extensionsMoveToTheHeader() throws Exception {
        Result r = frag("#version 120\n#extension GL_ARB_shader_texture_lod : enable\nvoid main() {}");
        assertTrue(r.source().startsWith("#version 330\n#extension GL_ARB_shader_texture_lod : enable\n"));
        assertFalse(body(r).contains("#extension"));
    }

    @Test
    void knownUniformsMoveIntoTheBlock() throws Exception {
        Result r = frag("#version 120\nuniform float viewWidth;\nvoid main() { float w = viewWidth; }");
        assertTrue(r.usesUniformBlock());
        assertTrue(r.source().contains("layout(std140) uniform AfterglowUniforms {"));
        assertTrue(r.source().contains("#define viewWidth afterglow_u_viewWidth\n"));
        assertFalse(body(r).contains("uniform float viewWidth"));
        assertTrue(r.unknownUniforms().isEmpty());
    }

    @Test
    void aDeclaredButUnusedUniformDoesNotPullInTheBlock() throws Exception {
        Result r = frag("uniform float viewWidth;\nvoid main() {}");
        assertFalse(r.usesUniformBlock());
        assertFalse(r.source().contains("AfterglowUniforms"));
    }

    @Test
    void unknownUniformsBecomeZeroedGlobals() throws Exception {
        Result r = frag("uniform vec3 shadowLightColor;\nuniform float blindness;\nvoid main() {}");
        assertEquals(List.of("shadowLightColor", "blindness"), r.unknownUniforms());
        assertTrue(body(r).contains("vec3 shadowLightColor = vec3(0);"));
        assertTrue(body(r).contains("float blindness = float(0);"));
        assertFalse(body(r).contains("uniform"));
    }

    @Test
    void uniformFormsWithQualifiersListsAndInitialisers() throws Exception {
        Result r = frag("uniform highp float near, far;\nuniform int isEyeInWater = 0;\n"
            + "#ifdef X\nuniform mat4 gbufferProjection;\n#endif\n"
            + "void main() { float d = near + far + float(isEyeInWater) + gbufferProjection[0][0]; }");
        assertFalse(body(r).contains("uniform"));
        assertTrue(r.source().contains("#define near afterglow_u_near\n"));
        assertTrue(r.source().contains("#define far afterglow_u_far\n"));
        assertTrue(r.source().contains("#define isEyeInWater afterglow_u_isEyeInWater\n"));
        assertTrue(r.source().contains("#define gbufferProjection afterglow_u_gbufferProjection\n"));
        assertTrue(body(r).contains("#ifdef X"));
    }

    @Test
    void unknownArrayUniformKeepsItsSizeAndHasNoInitialiser() throws Exception {
        Result r = frag("uniform vec3 lights[4];\nvoid main() {}");
        assertTrue(body(r).contains("vec3 lights[4];"));
    }

    @Test
    void uniformsInsideFunctionsAreNotTouched() throws Exception {
        // not valid GLSL, but proves only global scope is rewritten
        Result r = frag("void main() { int uniform_count; }");
        assertTrue(body(r).contains("int uniform_count;"));
    }

    @Test
    void uniformBlocksAreLeftAlone() throws Exception {
        Result r = frag("uniform Stuff { float a; };\nvoid main() {}");
        assertTrue(body(r).contains("uniform Stuff { float a; };"));
    }

    @Test
    void referencedSamplersAreReportedAndUnusedOnesRemoved() throws Exception {
        Result r = frag("uniform sampler2D colortex0;\nuniform sampler2D colortex5;\nuniform sampler2D depthtex0;\n"
            + "void main() { vec4 c = texture2D(colortex0, vec2(0.5)) + texture2D(depthtex0, vec2(0.5)); }");
        assertEquals(List.of("colortex0", "depthtex0"), r.samplers());
        assertTrue(body(r).contains("uniform sampler2D colortex0;"));
        assertFalse(body(r).contains("colortex5"));
    }

    @Test
    void legacyTextureFunctionsAreRenamed() throws Exception {
        Result r = frag("uniform sampler2D colortex0;\nvoid main() { texture2D(colortex0, vec2(0)); texture2DLod(colortex0, vec2(0), 1.0); }");
        assertTrue(body(r).contains("texture(colortex0, vec2(0));"));
        assertTrue(body(r).contains("textureLod(colortex0, vec2(0), 1.0);"));
    }

    @Test
    void fragDataBecomesDeclaredOutputs() throws Exception {
        Result r = frag("void main() { gl_FragData[0] = vec4(1); gl_FragData [ 1 ] = vec4(0); }");
        assertTrue(r.source().contains("layout(location = 0) out vec4 afterglow_out0;\n"));
        assertTrue(r.source().contains("layout(location = 1) out vec4 afterglow_out1;\n"));
        assertTrue(body(r).contains("afterglow_out0 = vec4(1); afterglow_out1 = vec4(0);"));
    }

    @Test
    void fragColorIsOutputZero() throws Exception {
        Result r = frag("void main() { gl_FragColor = vec4(1); }");
        assertTrue(r.source().contains("layout(location = 0) out vec4 afterglow_out0;\n"));
        assertTrue(body(r).contains("afterglow_out0 = vec4(1);"));
    }

    @Test
    void outputsBeyondTheDrawBuffersBecomePlainGlobals() throws Exception {
        Result r = frag("void main() { gl_FragData[3] = vec4(1); }");
        assertTrue(r.source().contains("\nvec4 afterglow_out3;\n"));
        assertFalse(r.source().contains("location = 3"));
    }

    @Test
    void nonConstantFragDataIndexIsAnError() {
        assertThrows(PackException.class, () -> frag("void main() { int i = 0; gl_FragData[i] = vec4(1); }"));
    }

    @Test
    void macrosAreRewrittenToo() throws Exception {
        Result r = frag("uniform sampler2D colortex0;\n#define SAMPLE(uv) texture2D(colortex0, uv)\n"
            + "#define OUT gl_FragData[1]\nvoid main() { OUT = SAMPLE(vec2(0)); }");
        assertTrue(body(r).contains("#define SAMPLE(uv) texture(colortex0, uv)"));
        assertTrue(body(r).contains("#define OUT afterglow_out1"));
        assertTrue(r.source().contains("layout(location = 1) out vec4 afterglow_out1;\n"));
        assertEquals(List.of("colortex0"), r.samplers());
    }

    @Test
    void varyingBecomesInOrOut() throws Exception {
        assertTrue(body(frag("varying vec2 texcoord;\nvoid main() {}")).contains("in vec2 texcoord;"));
        Result v = GlslRewriter.rewrite("varying vec2 texcoord;\nvoid main() {}", Stage.VERTEX, 0);
        assertTrue(body(v).contains("out vec2 texcoord;"));
    }

    @Test
    void vertexBuiltInsAreReplaced() throws Exception {
        Result v = GlslRewriter.rewrite(
            "varying vec2 texcoord;\nvoid main() { gl_Position = ftransform(); texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy; }",
            Stage.VERTEX, 0);
        assertTrue(body(v).contains("gl_Position = afterglow_ftransform();"));
        assertTrue(body(v).contains("(afterglow_TextureMatrix[0] * afterglow_MultiTexCoord0).xy"));
        assertTrue(v.source().contains("#define afterglow_ftransform()"));
    }

    @Test
    void lineNumbersArePreserved() throws Exception {
        String src = "#version 120\nuniform float\n  viewWidth;\n#extension GL_X : enable\nvoid main() { BAD; }";
        Result r = frag(src);
        String[] lines = body(r).split("\n", -1);
        assertTrue(lines[4].contains("BAD"), "line 5 should still hold the statement, got: " + lines[4]);
    }

    @Test
    void defaultVertexIsSelfContained() {
        assertTrue(GlslRewriter.DEFAULT_VERTEX.startsWith("#version 330\n"));
        assertTrue(GlslRewriter.DEFAULT_VERTEX.contains("out vec2 texcoord;"));
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test --tests '*GlslRewriterTest'`
Expected: compilation fails with "cannot find symbol" for `GlslLexer`, `GlslRewriter`.

- [ ] **Step 3: Implement the lexer**

`GlslLexer.java`:

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;

public final class GlslLexer {
    public enum Kind { IDENT, NUMBER, PUNCT, SPACE, COMMENT, DIRECTIVE }

    public record Token(Kind kind, String text) {}

    private GlslLexer() {}

    public static List<Token> lex(String src) {
        List<Token> out = new ArrayList<>();
        int i = 0;
        int n = src.length();
        boolean lineStart = true;
        while (i < n) {
            int start = i;
            char c = src.charAt(i);
            char next = i + 1 < n ? src.charAt(i + 1) : '\0';
            Kind kind;
            if (Character.isWhitespace(c)) {
                while (i < n && Character.isWhitespace(src.charAt(i))) {
                    if (src.charAt(i) == '\n') {
                        lineStart = true;
                    }
                    i++;
                }
                out.add(new Token(Kind.SPACE, src.substring(start, i)));
                continue;
            } else if (c == '/' && next == '/') {
                while (i < n && src.charAt(i) != '\n') {
                    i++;
                }
                kind = Kind.COMMENT;
            } else if (c == '/' && next == '*') {
                int end = src.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                out.add(new Token(Kind.COMMENT, src.substring(start, i)));
                continue;
            } else if (c == '#' && lineStart) {
                while (i < n && !(src.charAt(i) == '\n' && src.charAt(i - 1) != '\\')) {
                    i++;
                }
                kind = Kind.DIRECTIVE;
            } else if (Character.isLetter(c) || c == '_') {
                while (i < n && (Character.isLetterOrDigit(src.charAt(i)) || src.charAt(i) == '_')) {
                    i++;
                }
                kind = Kind.IDENT;
            } else if (Character.isDigit(c) || (c == '.' && Character.isDigit(next))) {
                while (i < n) {
                    char d = src.charAt(i);
                    boolean exponentSign = (d == '+' || d == '-') && i > start
                        && (src.charAt(i - 1) == 'e' || src.charAt(i - 1) == 'E');
                    if (!(Character.isLetterOrDigit(d) || d == '.' || exponentSign)) {
                        break;
                    }
                    i++;
                }
                kind = Kind.NUMBER;
            } else {
                i++;
                kind = Kind.PUNCT;
            }
            lineStart = false;
            out.add(new Token(kind, src.substring(start, i)));
        }
        return out;
    }

    public static String join(List<Token> tokens) {
        StringBuilder sb = new StringBuilder();
        for (Token t : tokens) {
            sb.append(t.text());
        }
        return sb.toString();
    }
}
```

- [ ] **Step 4: Implement the rewriter**

`GlslRewriter.java`:

```java
package dev.afterglow.core;

import dev.afterglow.core.GlslLexer.Kind;
import dev.afterglow.core.GlslLexer.Token;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GlslRewriter {
    public enum Stage { VERTEX, FRAGMENT }

    public record Result(String source, List<String> samplers, List<String> unknownUniforms, boolean usesUniformBlock) {}

    private static final Pattern VERSION = Pattern.compile("^#\\s*version\\s+(\\d+)");
    private static final Pattern EXTENSION = Pattern.compile("^#\\s*extension\\b");
    private static final Pattern WORD = Pattern.compile("[A-Za-z_]\\w*");
    private static final Pattern FRAG_DATA = Pattern.compile("\\bgl_FragData\\s*\\[\\s*(\\d+)\\s*\\]");
    private static final Pattern OPAQUE_TYPE = Pattern.compile("^[iu]?(sampler|image)\\w*$");
    private static final Pattern VALUE_TYPE = Pattern.compile("^(float|int|uint|bool|[biu]?vec[234]|mat[234](x[234])?)$");
    private static final Set<String> PRECISION = Set.of("lowp", "mediump", "highp");

    private static final Map<String, String> COMMON = Map.ofEntries(
        Map.entry("texture2D", "texture"), Map.entry("texture3D", "texture"), Map.entry("textureCube", "texture"),
        Map.entry("texture2DLod", "textureLod"), Map.entry("texture2DProj", "textureProj"),
        Map.entry("texture2DGrad", "textureGrad"), Map.entry("texture2DGradARB", "textureGrad"),
        Map.entry("shadow2D", "afterglow_shadow2D"), Map.entry("gl_FragColor", "afterglow_out0"));
    private static final Map<String, String> FRAGMENT_ONLY = Map.of("varying", "in");
    private static final Map<String, String> VERTEX_ONLY = Map.ofEntries(
        Map.entry("varying", "out"), Map.entry("attribute", "in"),
        Map.entry("gl_Vertex", "afterglow_Vertex"), Map.entry("gl_MultiTexCoord0", "afterglow_MultiTexCoord0"),
        Map.entry("gl_Color", "afterglow_Color"), Map.entry("ftransform", "afterglow_ftransform"),
        Map.entry("gl_ModelViewProjectionMatrix", "afterglow_MVP"), Map.entry("gl_ProjectionMatrix", "afterglow_MVP"),
        Map.entry("gl_ModelViewMatrix", "afterglow_Identity"), Map.entry("gl_TextureMatrix", "afterglow_TextureMatrix"));

    private static final String VERTEX_PRELUDE = """
        #define afterglow_UV vec2((gl_VertexID << 1) & 2, gl_VertexID & 2)
        #define afterglow_Vertex vec4(afterglow_UV, 0.0, 1.0)
        #define afterglow_MultiTexCoord0 vec4(afterglow_UV, 0.0, 1.0)
        #define afterglow_Color vec4(1.0)
        #define afterglow_Identity mat4(1.0)
        #define afterglow_MVP mat4(2.0, 0.0, 0.0, 0.0, 0.0, 2.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, -1.0, -1.0, 0.0, 1.0)
        #define afterglow_ftransform() (afterglow_MVP * afterglow_Vertex)
        const mat4 afterglow_TextureMatrix[2] = mat4[2](mat4(1.0), mat4(1.0));
        """;
    private static final String SHADOW_HELPER =
        "vec4 afterglow_shadow2D(sampler2DShadow s, vec3 c) { return vec4(texture(s, c)); }\n";

    public static final String DEFAULT_VERTEX = "#version 330\n" + VERTEX_PRELUDE + """
        out vec2 texcoord;
        void main() {
            gl_Position = afterglow_ftransform();
            texcoord = afterglow_UV;
        }
        """;

    private GlslRewriter() {}

    public static Result rewrite(String source, Stage stage, int drawBufferCount) throws PackException {
        List<Token> tokens = new ArrayList<>(GlslLexer.lex(source));
        Map<String, String> renames = new HashMap<>(COMMON);
        renames.putAll(stage == Stage.VERTEX ? VERTEX_ONLY : FRAGMENT_ONLY);
        Set<Integer> outputs = new TreeSet<>();

        // 1. #version and #extension leave the body; everything else is renamed in place.
        int version = 330;
        List<String> extensions = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.DIRECTIVE) {
                Matcher v = VERSION.matcher(t.text());
                if (v.find()) {
                    version = Math.max(version, Integer.parseInt(v.group(1)));
                    tokens.set(i, blank(t.text()));
                } else if (EXTENSION.matcher(t.text()).find()) {
                    extensions.add(t.text().replace("\\\n", " "));
                    tokens.set(i, blank(t.text()));
                } else {
                    tokens.set(i, new Token(Kind.DIRECTIVE, renameDirective(t.text(), renames, stage, outputs)));
                }
            } else if (t.kind() == Kind.IDENT) {
                if (stage == Stage.FRAGMENT && t.text().equals("gl_FragData")) {
                    i = replaceFragData(tokens, i, outputs);
                } else if (renames.containsKey(t.text())) {
                    if (t.text().equals("gl_FragColor")) {
                        outputs.add(0);
                    }
                    tokens.set(i, new Token(Kind.IDENT, renames.get(t.text())));
                }
            }
        }

        // 2. Count identifier uses, including inside directives.
        Map<String, Integer> uses = new HashMap<>();
        for (Token t : tokens) {
            if (t.kind() == Kind.IDENT) {
                uses.merge(t.text(), 1, Integer::sum);
            } else if (t.kind() == Kind.DIRECTIVE) {
                Matcher w = WORD.matcher(t.text());
                while (w.find()) {
                    uses.merge(w.group(), 1, Integer::sum);
                }
            }
        }

        // 3. Loose uniforms at global scope.
        Set<String> samplers = new LinkedHashSet<>();
        Set<String> blockMembers = new LinkedHashSet<>();
        List<String> unknown = new ArrayList<>();
        int depth = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() == Kind.PUNCT && t.text().equals("{")) {
                depth++;
            } else if (t.kind() == Kind.PUNCT && t.text().equals("}")) {
                depth--;
            } else if (depth == 0 && t.kind() == Kind.IDENT && t.text().equals("uniform")) {
                int end = i + 1;
                while (end < tokens.size() && !isPunct(tokens.get(end), ";") && !isPunct(tokens.get(end), "{")) {
                    end++;
                }
                if (end < tokens.size() && isPunct(tokens.get(end), ";")) {
                    rewriteUniform(tokens, i, end, uses, samplers, blockMembers, unknown);
                }
            }
        }
        boolean usesBlock = false;
        for (String member : blockMembers) {
            usesBlock |= uses.getOrDefault(member, 0) >= 2;
        }

        // 4. Header.
        StringBuilder header = new StringBuilder("#version ").append(version).append('\n');
        for (String extension : extensions) {
            header.append(extension).append('\n');
        }
        if (usesBlock) {
            header.append(UniformLayout.STANDARD.glslBlock());
            for (String member : blockMembers) {
                header.append("#define ").append(member).append(' ')
                    .append(UniformLayout.MEMBER_PREFIX).append(member).append('\n');
            }
        }
        if (stage == Stage.VERTEX) {
            header.append(VERTEX_PRELUDE);
        } else {
            for (int output : outputs) {
                if (output < drawBufferCount) {
                    header.append("layout(location = ").append(output).append(") out vec4 afterglow_out")
                        .append(output).append(";\n");
                } else {
                    header.append("vec4 afterglow_out").append(output).append(";\n");
                }
            }
        }
        if (uses.containsKey("afterglow_shadow2D")) {
            header.append(SHADOW_HELPER);
        }
        header.append("#line 1\n");
        return new Result(header + GlslLexer.join(tokens), List.copyOf(samplers), List.copyOf(unknown), usesBlock);
    }

    private static boolean isPunct(Token t, String text) {
        return t.kind() == Kind.PUNCT && t.text().equals(text);
    }

    /** Keeps the line count of removed text. */
    private static Token blank(String removed) {
        return new Token(Kind.SPACE, "\n".repeat((int) removed.chars().filter(c -> c == '\n').count()));
    }

    private static String renameDirective(String text, Map<String, String> renames, Stage stage, Set<Integer> outputs) {
        if (stage == Stage.FRAGMENT) {
            Matcher m = FRAG_DATA.matcher(text);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                outputs.add(Integer.parseInt(m.group(1)));
                m.appendReplacement(sb, "afterglow_out" + m.group(1));
            }
            text = m.appendTail(sb).toString();
        }
        Matcher w = WORD.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (w.find()) {
            String replacement = renames.get(w.group());
            if (replacement != null && w.group().equals("gl_FragColor")) {
                outputs.add(0);
            }
            w.appendReplacement(sb, replacement == null ? w.group() : replacement);
        }
        return w.appendTail(sb).toString();
    }

    /** Replaces gl_FragData [ N ] starting at index i; returns the index of the replacement token. */
    private static int replaceFragData(List<Token> tokens, int i, Set<Integer> outputs) throws PackException {
        List<Integer> significant = new ArrayList<>();
        for (int j = i + 1; j < tokens.size() && significant.size() < 3; j++) {
            Kind k = tokens.get(j).kind();
            if (k != Kind.SPACE && k != Kind.COMMENT) {
                significant.add(j);
            }
        }
        boolean constantIndex = significant.size() == 3
            && isPunct(tokens.get(significant.get(0)), "[")
            && tokens.get(significant.get(1)).kind() == Kind.NUMBER
            && tokens.get(significant.get(1)).text().chars().allMatch(Character::isDigit)
            && isPunct(tokens.get(significant.get(2)), "]");
        if (!constantIndex) {
            throw new PackException("gl_FragData must be indexed with a number literal", null, 0);
        }
        int index = Integer.parseInt(tokens.get(significant.get(1)).text());
        outputs.add(index);
        int last = significant.get(2);
        StringBuilder removed = new StringBuilder();
        for (int j = i; j <= last; j++) {
            removed.append(tokens.get(j).text());
        }
        tokens.subList(i, last + 1).clear();
        tokens.add(i, new Token(Kind.IDENT, "afterglow_out" + index));
        Token padding = blank(removed.toString());
        if (!padding.text().isEmpty()) {
            tokens.add(i + 1, padding);
        }
        return i;
    }

    /** Rewrites the declaration tokens[start..end], where start is `uniform` and end is `;`. */
    private static void rewriteUniform(List<Token> tokens, int start, int end, Map<String, Integer> uses,
                                       Set<String> samplers, Set<String> blockMembers, List<String> unknown) {
        // Split the declaration into type and declarators, ignoring space and comments.
        String type = null;
        List<String> names = new ArrayList<>();
        List<String> suffixes = new ArrayList<>();
        int brackets = 0;
        boolean inInitialiser = false;
        boolean expectName = false;
        for (int j = start + 1; j < end; j++) {
            Token t = tokens.get(j);
            if (t.kind() == Kind.SPACE || t.kind() == Kind.COMMENT) {
                continue;
            }
            if (isPunct(t, "(") || isPunct(t, "[")) {
                brackets++;
            } else if (isPunct(t, ")") || isPunct(t, "]")) {
                brackets--;
            }
            if (type == null) {
                if (t.kind() == Kind.IDENT && !PRECISION.contains(t.text())) {
                    type = t.text();
                    expectName = true;
                }
            } else if (isPunct(t, ",") && brackets == 0) {
                inInitialiser = false;
                expectName = true;
                continue;
            } else if (isPunct(t, "=") && brackets == 0) {
                inInitialiser = true;
            } else if (expectName && t.kind() == Kind.IDENT) {
                names.add(t.text());
                suffixes.add("");
                expectName = false;
                continue;
            }
            if (type != null && !expectName && !inInitialiser && !names.isEmpty() && !isPunct(t, "=")
                && (brackets > 0 || isPunct(t, "]"))) {
                int lastIndex = suffixes.size() - 1;
                suffixes.set(lastIndex, suffixes.get(lastIndex) + t.text());
            }
        }
        if (type == null || names.isEmpty()) {
            return;
        }

        StringBuilder original = new StringBuilder();
        for (int j = start; j <= end; j++) {
            original.append(tokens.get(j).text());
        }
        String replacement;
        if (OPAQUE_TYPE.matcher(type).matches()) {
            boolean anyUsed = names.stream().anyMatch(name -> uses.getOrDefault(name, 0) >= 2);
            if (anyUsed) {
                samplers.addAll(names);
                return;
            }
            replacement = "";
        } else {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < names.size(); k++) {
                String name = names.get(k);
                String suffix = suffixes.get(k);
                if (suffix.isEmpty() && UniformLayout.STANDARD.has(name)) {
                    blockMembers.add(name);
                    continue;
                }
                unknown.add(name);
                sb.append(type).append(' ').append(name).append(suffix);
                if (suffix.isEmpty() && VALUE_TYPE.matcher(type).matches()) {
                    sb.append(" = ").append(type).append("(0)");
                }
                sb.append("; ");
            }
            replacement = sb.toString().stripTrailing();
        }
        tokens.subList(start, end + 1).clear();
        tokens.add(start, new Token(Kind.SPACE, replacement + blank(original.toString()).text()));
    }
}
```

Note on `rewriteUniform`: after it replaces `tokens[start..end]` with one token, the caller's loop continues from `start + 1`, which is the token after the declaration.

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :core:test --tests '*GlslRewriterTest'`
Expected: all 22 tests pass. If `uniformFormsWithQualifiersListsAndInitialisers` or `unknownArrayUniformKeepsItsSizeAndHasNoInitialiser` fails, the fault is in the declarator loop of `rewriteUniform`; fix the loop, not the test.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Add GLSL tokenizer and legacy shader rewriter"
```

---

### Task 7: Validator, pack compiler and test packs

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/ShadercValidator.java`, `PackCompiler.java`
- Create: `testpacks/afterglow-test/shaders/composite.fsh`, `composite.vsh`, `composite1.fsh`, `composite2.fsh`, `final.fsh`, `final.vsh`, `lib/common.glsl`
- Create: `testpacks/afterglow-broken/shaders/final.fsh`, `lib/broken.glsl`
- Test: `core/src/test/java/dev/afterglow/core/PackCompilerTest.java`

**Interfaces:**
- Consumes: `ShaderPack`, `ShaderPackLoader`, `PackFiles`, `PassDirectives`, `GlslRewriter`, `BufferFormat`, `ResolvedSource`.
- Produces:
  - `PackCompiler.Validator`: `Optional<String> validate(String source, GlslRewriter.Stage stage, String name)`; empty means the source compiled.
  - `ShadercValidator implements PackCompiler.Validator, AutoCloseable` with a public no-argument constructor.
  - `PackCompiler.CompiledProgram(String name, String vertexSource, String fragmentSource, int[] drawBuffers, List<String> samplers, boolean usesUniformBlock)`; `boolean isFinal()`.
  - `PackCompiler.CompiledPack(String name, List<CompiledProgram> programs, Map<Integer, BufferFormat> formats, List<String> unknownUniforms)`.
  - `PackCompiler.compile(ShaderPack pack, Validator validator) throws PackException`.

- [ ] **Step 1: Write the test packs**

`testpacks/afterglow-test/shaders/lib/common.glsl`:

```glsl
float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}
```

`testpacks/afterglow-test/shaders/composite.vsh`:

```glsl
#version 120

varying vec2 texcoord;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
}
```

`testpacks/afterglow-test/shaders/composite.fsh` (left half of the screen shows linear depth, written to buffer 1; buffer 0 passes through):

```glsl
#version 120

uniform sampler2D colortex0;
uniform sampler2D depthtex0;
uniform float near;
uniform float far;

varying vec2 texcoord;

/* DRAWBUFFERS:01 */
/*
const int colortex1Format = RGBA16F;
*/

void main() {
    float depth = texture2D(depthtex0, texcoord).r;
    float ndc = depth * 2.0 - 1.0;
    float dist = (2.0 * near * far) / (far + near - ndc * (far - near));
    gl_FragData[0] = texture2D(colortex0, texcoord);
    gl_FragData[1] = vec4(vec3(dist / 64.0), 1.0);
}
```

`testpacks/afterglow-test/shaders/composite1.fsh` (horizontal blur of buffer 0 into buffer 0, which only works with buffer flipping; no `.vsh`, so the default vertex shader is used):

```glsl
#version 120

uniform sampler2D colortex0;
uniform float viewWidth;

varying vec2 texcoord;

/* DRAWBUFFERS:0 */

void main() {
    vec4 sum = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        sum += texture2D(colortex0, texcoord + vec2(float(i) * 2.0 / viewWidth, 0.0));
    }
    gl_FragData[0] = sum / 9.0;
}
```

`testpacks/afterglow-test/shaders/composite2.fsh` (vertical blur, same idea):

```glsl
#version 120

uniform sampler2D colortex0;
uniform float viewHeight;

varying vec2 texcoord;

/* DRAWBUFFERS:0 */

void main() {
    vec4 sum = vec4(0.0);
    for (int i = -4; i <= 4; i++) {
        sum += texture2D(colortex0, texcoord + vec2(0.0, float(i) * 2.0 / viewHeight));
    }
    gl_FragData[0] = sum / 9.0;
}
```

`testpacks/afterglow-test/shaders/final.vsh`:

```glsl
#version 120

varying vec2 texcoord;

void main() {
    gl_Position = ftransform();
    texcoord = gl_MultiTexCoord0.xy;
}
```

`testpacks/afterglow-test/shaders/final.fsh` (left third: depth view from buffer 1; middle: blurred colour; right third: greyscale pulsing with time):

```glsl
#version 120

#include "lib/common.glsl"

uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform float frameTimeCounter;

varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (texcoord.x < 0.333) {
        color = texture2D(colortex1, texcoord).rgb;
    } else if (texcoord.x > 0.666) {
        float pulse = 0.5 + 0.5 * sin(frameTimeCounter * 2.0);
        color = mix(color, vec3(luma(color)), pulse);
    }
    gl_FragColor = vec4(color, 1.0);
}
```

`testpacks/afterglow-broken/shaders/lib/broken.glsl`:

```glsl
vec3 tint(vec3 c) {
    return c * notDeclaredAnywhere;
}
```

`testpacks/afterglow-broken/shaders/final.fsh`:

```glsl
#version 120

#include "lib/broken.glsl"

uniform sampler2D colortex0;
varying vec2 texcoord;

void main() {
    gl_FragColor = vec4(tint(texture2D(colortex0, texcoord).rgb), 1.0);
}
```

- [ ] **Step 2: Write the failing tests**

`core/src/test/java/dev/afterglow/core/PackCompilerTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PackCompilerTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static CompiledPack compile(String packName) throws Exception {
        Path dir = Path.of(System.getProperty("afterglow.testpacks"), packName);
        try (PackFiles files = PackFiles.open(dir)) {
            return PackCompiler.compile(ShaderPackLoader.load(packName, files), validator);
        }
    }

    @Test
    void validatorAcceptsTheDefaultVertexShader() {
        assertEquals(Optional.empty(), validator.validate(GlslRewriter.DEFAULT_VERTEX, GlslRewriter.Stage.VERTEX, "default"));
    }

    @Test
    void validatorReportsErrorsWithALine() {
        Optional<String> error = validator.validate("#version 330\nvoid main() {\n  nope;\n}\n", GlslRewriter.Stage.FRAGMENT, "bad");
        assertTrue(error.isPresent());
        assertTrue(error.get().contains(":3:"), error.get());
    }

    @Test
    void theTestPackCompilesToSpirV() throws Exception {
        CompiledPack pack = compile("afterglow-test");
        assertEquals(List.of("composite", "composite1", "composite2", "final"),
            pack.programs().stream().map(CompiledProgram::name).toList());
        assertTrue(pack.unknownUniforms().isEmpty());
        assertEquals(BufferFormat.RGBA16_FLOAT, pack.formats().get(1));

        CompiledProgram composite = pack.programs().get(0);
        assertArrayEquals(new int[] {0, 1}, composite.drawBuffers());
        assertEquals(List.of("colortex0", "depthtex0"), composite.samplers());
        assertTrue(composite.usesUniformBlock());
        assertFalse(composite.isFinal());

        CompiledProgram blur = pack.programs().get(1);
        assertEquals(GlslRewriter.DEFAULT_VERTEX, blur.vertexSource());

        CompiledProgram last = pack.programs().get(3);
        assertTrue(last.isFinal());
        assertArrayEquals(new int[] {0}, last.drawBuffers());
        assertEquals(List.of("colortex0", "colortex1"), last.samplers());
    }

    @Test
    void theBrokenPackFailsNamingTheIncludedFileAndLine() throws Exception {
        PackException e = assertThrows(PackException.class, () -> compile("afterglow-broken"));
        assertEquals("shaders/lib/broken.glsl", e.file());
        assertEquals(2, e.line());
        assertTrue(e.getMessage().contains("notDeclaredAnywhere"), e.getMessage());
    }

    @Test
    void aValidatorErrorWithoutALineStillFails() throws Exception {
        Path dir = Path.of(System.getProperty("afterglow.testpacks"), "afterglow-test");
        try (PackFiles files = PackFiles.open(dir)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class,
                () -> PackCompiler.compile(pack, (source, stage, name) -> Optional.of("link failed")));
            assertTrue(e.getMessage().contains("link failed"));
        }
    }
}
```

- [ ] **Step 3: Run the tests to verify they fail**

Run: `./gradlew :core:test --tests '*PackCompilerTest'`
Expected: compilation fails with "cannot find symbol" for `ShadercValidator`, `PackCompiler`.

- [ ] **Step 4: Implement**

`PackCompiler.java`:

```java
package dev.afterglow.core;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PackCompiler {
    public interface Validator {
        /** Returns the compiler's error text, or empty when the source compiles. */
        Optional<String> validate(String source, Stage stage, String name);
    }

    public record CompiledProgram(String name, String vertexSource, String fragmentSource, int[] drawBuffers,
                                  List<String> samplers, boolean usesUniformBlock) {
        public boolean isFinal() {
            return name.equals("final");
        }
    }

    public record CompiledPack(String name, List<CompiledProgram> programs, Map<Integer, BufferFormat> formats,
                               List<String> unknownUniforms) {}

    private static final Pattern ERROR_LINE = Pattern.compile(":(\\d+): error: (.*)");

    private PackCompiler() {}

    public static CompiledPack compile(ShaderPack pack, Validator validator) throws PackException {
        List<CompiledProgram> programs = new ArrayList<>();
        Map<Integer, BufferFormat> formats = new HashMap<>();
        Set<String> unknown = new LinkedHashSet<>();

        for (ShaderPack.ProgramSource program : pack.programs()) {
            String fragmentFile = "shaders/" + program.name() + ".fsh";
            PassDirectives directives;
            try {
                directives = PassDirectives.parse(program.fragment().text());
            } catch (PackException e) {
                throw new PackException(e.getMessage(), fragmentFile, 0);
            }
            formats.putAll(directives.formats());
            int[] drawBuffers = program.name().equals("final") ? new int[] {0} : directives.drawBuffers();

            GlslRewriter.Result fragment = rewrite(program.fragment(), Stage.FRAGMENT, drawBuffers.length, fragmentFile);
            check(validator, fragment.source(), Stage.FRAGMENT, program.name(), program.fragment(), fragmentFile);

            String vertexSource = GlslRewriter.DEFAULT_VERTEX;
            Set<String> samplers = new LinkedHashSet<>(fragment.samplers());
            boolean usesBlock = fragment.usesUniformBlock();
            unknown.addAll(fragment.unknownUniforms());
            if (program.vertex() != null) {
                String vertexFile = "shaders/" + program.name() + ".vsh";
                GlslRewriter.Result vertex = rewrite(program.vertex(), Stage.VERTEX, 0, vertexFile);
                check(validator, vertex.source(), Stage.VERTEX, program.name(), program.vertex(), vertexFile);
                vertexSource = vertex.source();
                samplers.addAll(vertex.samplers());
                usesBlock |= vertex.usesUniformBlock();
                unknown.addAll(vertex.unknownUniforms());
            }
            programs.add(new CompiledProgram(program.name(), vertexSource, fragment.source(), drawBuffers,
                List.copyOf(samplers), usesBlock));
        }
        return new CompiledPack(pack.name(), List.copyOf(programs), Map.copyOf(formats), List.copyOf(unknown));
    }

    private static GlslRewriter.Result rewrite(ResolvedSource source, Stage stage, int drawBufferCount, String file)
            throws PackException {
        try {
            return GlslRewriter.rewrite(source.text(), stage, drawBufferCount);
        } catch (PackException e) {
            throw new PackException(e.getMessage(), file, 0);
        }
    }

    private static void check(Validator validator, String rewritten, Stage stage, String name, ResolvedSource original,
                              String file) throws PackException {
        Optional<String> error = validator.validate(rewritten, stage, name);
        if (error.isEmpty()) {
            return;
        }
        Matcher m = ERROR_LINE.matcher(error.get());
        if (m.find()) {
            ResolvedSource.LineOrigin origin = original.originOf(Integer.parseInt(m.group(1)));
            throw new PackException(m.group(2).trim(), origin.file(), origin.line());
        }
        throw new PackException(error.get().trim(), file, 0);
    }
}
```

`ShadercValidator.java`:

```java
package dev.afterglow.core;

import static org.lwjgl.util.shaderc.Shaderc.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Optional;

/** Compiles GLSL with shaderc only to obtain error text. The game does its own compile afterwards. */
public final class ShadercValidator implements PackCompiler.Validator, AutoCloseable {
    private final long compiler = shaderc_compiler_initialize();
    private final long options = shaderc_compile_options_initialize();

    public ShadercValidator() {
        shaderc_compile_options_set_target_env(options, shaderc_target_env_opengl, shaderc_env_version_opengl_4_5);
        shaderc_compile_options_set_auto_bind_uniforms(options, true);
        shaderc_compile_options_set_auto_map_locations(options, true);
    }

    @Override
    public Optional<String> validate(String source, Stage stage, String name) {
        int kind = stage == Stage.VERTEX ? shaderc_glsl_vertex_shader : shaderc_glsl_fragment_shader;
        long result = shaderc_compile_into_spv(compiler, source, kind, name, "main", options);
        try {
            if (shaderc_result_get_compilation_status(result) == shaderc_compilation_status_success) {
                return Optional.empty();
            }
            String message = shaderc_result_get_error_message(result);
            return Optional.of(message == null ? "shader failed to compile" : message);
        } finally {
            shaderc_result_release(result);
        }
    }

    @Override
    public void close() {
        shaderc_compile_options_release(options);
        shaderc_compiler_release(compiler);
    }
}
```

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: every core test passes, including the five in `PackCompilerTest`.

If `theTestPackCompilesToSpirV` fails with a shaderc error about the rewritten GLSL, print the rewritten source for the named program and fix `GlslRewriter` (add a test there for the construct first). Do not weaken the validator options or the test pack to make it pass.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Add shaderc validation, the pack compiler and test packs"
```

---

### Task 8: Config, pack manager and mixin hooks (no rendering yet)

**Files:**
- Create: `src/main/java/dev/afterglow/mod/AfterglowConfig.java`, `PackManager.java`, `PassRunner.java`
- Create: `src/main/java/dev/afterglow/mod/mixin/LevelRendererMixin.java`, `GameRendererMixin.java`, `GpuDeviceMixin.java`
- Modify: `src/main/java/dev/afterglow/mod/AfterglowMod.java`, `src/main/resources/afterglow.mixins.json`

**Interfaces:**
- Consumes: `PackFiles.open`, `ShaderPackLoader.load`, `PackCompiler.compile`, `ShadercValidator`, `PackCompiler.CompiledPack`.
- Produces:
  - `AfterglowMod.packs()` returning the single `PackManager`.
  - `PackManager.afterLevel(CameraRenderState camera)`, `PackManager.endOfLevel()`, `PackManager.requestReload()`.
  - `PassRunner.create(CompiledPack pack, int generation) throws PackException`, `captureDepth(CameraRenderState)`, `run()`, `close()`. In this task they are empty; Tasks 9 and 10 fill them in.

There are no automated tests for the mod layer; it is verified in game. This task's check is that packs load, fail and reload correctly, reported in chat.

- [ ] **Step 1: Write the config**

`AfterglowConfig.java`:

```java
package dev.afterglow.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class AfterglowConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** File or folder name inside shaderpacks/. Empty means no pack. */
    public String pack = "";
    public boolean enabled = true;
    /** Key codes as used by InputConstants. 298 is F9, 299 is F10. */
    public int reloadKey = 298;
    public int toggleKey = 299;

    public static AfterglowConfig load(Path file) {
        if (Files.isRegularFile(file)) {
            try {
                AfterglowConfig config = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), AfterglowConfig.class);
                if (config != null) {
                    if (config.pack == null) {
                        config.pack = "";
                    }
                    return config;
                }
            } catch (IOException | JsonParseException e) {
                AfterglowMod.LOGGER.error("Could not read {}; using defaults", file, e);
            }
        }
        AfterglowConfig config = new AfterglowConfig();
        config.save(file);
        return config;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            AfterglowMod.LOGGER.error("Could not write {}", file, e);
        }
    }
}
```

- [ ] **Step 2: Write the empty pass runner**

`PassRunner.java`:

```java
package dev.afterglow.mod;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackException;
import net.minecraft.client.renderer.state.level.CameraRenderState;

final class PassRunner implements AutoCloseable {
    private PassRunner() {}

    static PassRunner create(CompiledPack pack, int generation) throws PackException {
        return new PassRunner();
    }

    void captureDepth(CameraRenderState camera) {}

    void run() {}

    @Override
    public void close() {}
}
```

- [ ] **Step 3: Write the pack manager**

`PackManager.java`:

```java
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

    /** Called when something invalidated our pipelines, or the player asked for a reload. */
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
        Minecraft mc = Minecraft.getInstance();
        boolean reloadDown = InputConstants.isKeyDown(mc.getWindow(), config.reloadKey);
        boolean toggleDown = InputConstants.isKeyDown(mc.getWindow(), config.toggleKey);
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
```

- [ ] **Step 4: Wire the entrypoint**

Replace `AfterglowMod.java` with:

```java
package dev.afterglow.mod;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AfterglowMod implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("afterglow");
    private static PackManager packs;

    @Override
    public void onInitializeClient() {
        packs = new PackManager(FabricLoader.getInstance().getGameDir());
        LOGGER.info("Afterglow loaded");
    }

    public static PackManager packs() {
        return packs;
    }
}
```

- [ ] **Step 5: Write the mixins**

`mixin/LevelRendererMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import dev.afterglow.mod.AfterglowMod;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Inject(method = "render", at = @At("RETURN"))
    private void afterglow$afterLevel(GraphicsResourceAllocator allocator, DeltaTracker deltaTracker, boolean flag,
                                      CameraRenderState camera, Matrix4fc matrix, GpuBufferSlice slice,
                                      Vector4f vector, boolean flag2, CallbackInfo ci) {
        AfterglowMod.packs().afterLevel(camera);
    }
}
```

`mixin/GameRendererMixin.java`:

```java
package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void afterglow$endOfLevel(DeltaTracker deltaTracker, CallbackInfo ci) {
        AfterglowMod.packs().endOfLevel();
    }
}
```

`mixin/GpuDeviceMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.systems.GpuDevice;
import dev.afterglow.mod.AfterglowMod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GpuDevice.class)
abstract class GpuDeviceMixin {
    @Inject(method = "clearPipelineCache", at = @At("TAIL"))
    private void afterglow$pipelinesCleared(CallbackInfo ci) {
        if (AfterglowMod.packs() != null) {
            AfterglowMod.packs().requestReload();
        }
    }
}
```

In `afterglow.mixins.json` set:

```json
"client": ["GameRendererMixin", "GpuDeviceMixin", "LevelRendererMixin"]
```

- [ ] **Step 6: Build**

Run: `./gradlew build`
Expected: `BUILD SUCCESSFUL`. A mixin whose target method is missing fails at game start, not here.

- [ ] **Step 7: Verify in game**

```bash
mkdir -p run/shaderpacks
cp -r testpacks/afterglow-test testpacks/afterglow-broken run/shaderpacks/
```

Run `./gradlew runClient` once to create `run/config/afterglow.json`, quit, set `"pack": "afterglow-test"` in it, and run again. Open a creative world.

Expected, each checked:
- Chat shows `[Afterglow] loaded afterglow-test`. The image is unchanged, because the runner is still empty.
- Press F10: chat shows `disabled`, then `enabled` on the next press.
- Quit to title, set `"pack": "afterglow-broken"`, re-enter the world, press F9: chat shows `pack afterglow-broken failed: shaders/lib/broken.glsl:2: ...notDeclaredAnywhere... (see the log)`, and the game keeps rendering normally.
- Press F3+T (resource reload): the same failure message appears once more and nothing crashes.
- Set `"pack": "does-not-exist"`, press F9: chat shows a `pack not found` failure.
- No mixin errors in the log.

- [ ] **Step 8: Commit**

```bash
git add -A
git commit -m "Add config, pack manager and render hooks"
```

---

### Task 9: GPU plumbing: buffers, internal pipelines and a pass-through frame

This task proves the risky path: GLSL supplied by the mod, compiled by the game, drawn on Vulkan. The visible result is deliberately a no-op (the frame is copied into `colortex0` and back), plus a temporary inverted-colour check.

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (replace the whole file)

**Interfaces:**
- Consumes: `CompiledPack`, `CompiledProgram`, `BufferFormat`, `SamplerNames`, `DepthConvention`, `PackException`.
- Produces (used by Task 10, same file): private helpers `buildPipeline(String name, String vertex, String fragment, List<String> samplers, List<String> uniformBlocks, GpuFormat... targets)`, `drawPass(CommandEncoder, String label, RenderPipeline, List<GpuTextureView> targets, Consumer<RenderPass> bind)`, `blit(CommandEncoder, GpuTextureView from, RenderPipeline, GpuTextureView to)`, `ensureSize()`, fields `front`, `back`, `frontView`, `backView`, `depthCopyView`, `blackView`, `mainFormat`, `formats`.

- [ ] **Step 1: Replace `PassRunner.java`**

```java
package dev.afterglow.mod;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.shaders.ShaderType;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderPassDescriptor;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import dev.afterglow.core.BufferFormat;
import dev.afterglow.core.DepthConvention;
import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import dev.afterglow.core.PackException;
import dev.afterglow.core.SamplerNames;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;

final class PassRunner implements AutoCloseable {
    private static final int TEXTURE_USAGE = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
        | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
    private static final Vector4f ZERO = new Vector4f(0f, 0f, 0f, 0f);

    private static final String SCREEN_VERTEX = """
        #version 330
        out vec2 texCoord;
        void main() {
            vec2 uv = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
            gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
            texCoord = uv;
        }
        """;
    private static final String BLIT_FRAGMENT = """
        #version 330
        uniform sampler2D InSampler;
        in vec2 texCoord;
        out vec4 fragColor;
        void main() {
            fragColor = texture(InSampler, texCoord);
        }
        """;
    private static final String DEPTH_FRAGMENT = """
        #version 330
        uniform sampler2D InSampler;
        layout(std140) uniform DepthConfig {
            float Scale;
            float Offset;
        };
        in vec2 texCoord;
        out vec4 fragColor;
        void main() {
            fragColor = vec4(texture(InSampler, texCoord).r * Scale + Offset);
        }
        """;

    private final GpuDevice device = RenderSystem.getDevice();
    private final RenderTarget mainTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();
    private final CompiledPack pack;
    private final int generation;
    private final Map<String, String> sources = new HashMap<>();

    private final GpuFormat[] formats = new GpuFormat[8];
    private final boolean[] used = new boolean[8];
    private final GpuTexture[] front = new GpuTexture[8];
    private final GpuTexture[] back = new GpuTexture[8];
    private final GpuTextureView[] frontView = new GpuTextureView[8];
    private final GpuTextureView[] backView = new GpuTextureView[8];
    private GpuTexture depthCopy;
    private GpuTextureView depthCopyView;
    private final GpuTexture black;
    private final GpuTextureView blackView;
    private final GpuBuffer depthConfig;
    private final GpuFormat mainFormat;
    private final RenderPipeline blitToBuffer0;
    private final RenderPipeline blitToMain;
    private final RenderPipeline depthPipeline;
    private int width;
    private int height;

    private PassRunner(CompiledPack pack, int generation) throws PackException {
        this.pack = pack;
        this.generation = generation;
        this.mainFormat = mainTarget.getColorTexture().getFormat();

        used[0] = true;
        for (int i = 0; i < 8; i++) {
            BufferFormat declared = pack.formats().get(i);
            formats[i] = declared == null ? GpuFormat.RGBA8_UNORM : GpuFormat.valueOf(declared.name());
        }
        for (CompiledProgram program : pack.programs()) {
            for (int buffer : program.drawBuffers()) {
                used[buffer] = true;
            }
            for (String sampler : program.samplers()) {
                int buffer = SamplerNames.resolve(sampler);
                if (buffer >= 0) {
                    used[buffer] = true;
                }
            }
        }

        this.black = device.createTexture("afterglow black", TEXTURE_USAGE, GpuFormat.RGBA8_UNORM, 1, 1, 1, 1);
        this.blackView = device.createTextureView(black);
        device.createCommandEncoder().clearColorTexture(black, ZERO);
        this.depthConfig = device.createBuffer(() -> "afterglow depth config",
            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, 16L);

        this.blitToBuffer0 = buildPipeline("internal/blit_buffer", SCREEN_VERTEX, BLIT_FRAGMENT,
            List.of("InSampler"), List.of(), formats[0]);
        this.blitToMain = buildPipeline("internal/blit_main", SCREEN_VERTEX, BLIT_FRAGMENT,
            List.of("InSampler"), List.of(), mainFormat);
        this.depthPipeline = buildPipeline("internal/depth", SCREEN_VERTEX, DEPTH_FRAGMENT,
            List.of("InSampler"), List.of("DepthConfig"), GpuFormat.R32_FLOAT);
    }

    static PassRunner create(CompiledPack pack, int generation) throws PackException {
        PassRunner runner = new PassRunner(pack, generation);
        return runner;
    }

    // ---- pipelines ----

    private RenderPipeline buildPipeline(String name, String vertex, String fragment, List<String> samplers,
                                         List<String> uniformBlocks, GpuFormat... targets) throws PackException {
        Identifier id = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/" + name);
        sources.put(key(id, ShaderType.VERTEX), vertex);
        sources.put(key(id, ShaderType.FRAGMENT), fragment);

        BindGroupLayout.Builder layout = BindGroupLayout.builder();
        samplers.forEach(layout::withSampler);
        for (String block : uniformBlocks) {
            layout.withUniform(block, UniformType.UNIFORM_BUFFER);
        }
        RenderPipeline.Builder builder = RenderPipeline.builder()
            .withLocation(id)
            .withVertexShader(id)
            .withFragmentShader(id)
            .withBindGroupLayout(layout.build())
            .withCull(false)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
        for (int i = 0; i < targets.length; i++) {
            builder.withColorTargetState(i, new ColorTargetState(Optional.empty(), targets[i], ColorTargetState.WRITE_ALL));
        }
        RenderPipeline pipeline = builder.build();
        if (!device.precompilePipeline(pipeline, (shaderId, type) -> sources.get(key(shaderId, type))).isValid()) {
            throw new PackException("the game could not compile '" + name + "'", null, 0);
        }
        return pipeline;
    }

    private static String key(Identifier id, ShaderType type) {
        return type.getName() + "|" + id;
    }

    // ---- textures ----

    /** Returns false when there is nothing to draw to (for example a minimised window). */
    private boolean ensureSize() {
        int w = mainTarget.width;
        int h = mainTarget.height;
        if (w <= 0 || h <= 0) {
            return false;
        }
        if (w == width && h == height) {
            return true;
        }
        closeSizedTextures();
        width = w;
        height = h;
        CommandEncoder encoder = device.createCommandEncoder();
        for (int i = 0; i < 8; i++) {
            if (!used[i]) {
                continue;
            }
            front[i] = device.createTexture("afterglow colortex" + i + " a", TEXTURE_USAGE, formats[i], w, h, 1, 1);
            back[i] = device.createTexture("afterglow colortex" + i + " b", TEXTURE_USAGE, formats[i], w, h, 1, 1);
            frontView[i] = device.createTextureView(front[i]);
            backView[i] = device.createTextureView(back[i]);
            encoder.clearColorTexture(front[i], ZERO);
            encoder.clearColorTexture(back[i], ZERO);
        }
        depthCopy = device.createTexture("afterglow depth", TEXTURE_USAGE, GpuFormat.R32_FLOAT, w, h, 1, 1);
        depthCopyView = device.createTextureView(depthCopy);
        return true;
    }

    private void closeSizedTextures() {
        for (int i = 0; i < 8; i++) {
            closeQuietly(frontView[i]);
            closeQuietly(backView[i]);
            closeQuietly(front[i]);
            closeQuietly(back[i]);
            frontView[i] = null;
            backView[i] = null;
            front[i] = null;
            back[i] = null;
        }
        closeQuietly(depthCopyView);
        closeQuietly(depthCopy);
        depthCopyView = null;
        depthCopy = null;
        width = 0;
        height = 0;
    }

    private static void closeQuietly(AutoCloseable resource) {
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception e) {
                AfterglowMod.LOGGER.error("Error releasing a GPU resource", e);
            }
        }
    }

    // ---- drawing ----

    private void drawPass(CommandEncoder encoder, String label, RenderPipeline pipeline, List<GpuTextureView> targets,
                          Consumer<RenderPass> bind) {
        RenderPassDescriptor descriptor = RenderPassDescriptor.create(() -> label);
        for (GpuTextureView target : targets) {
            descriptor.withColorAttachment(target);
        }
        try (RenderPass pass = encoder.createRenderPass(descriptor)) {
            pass.setPipeline(pipeline);
            bind.accept(pass);
            pass.draw(3, 1, 0, 0);
        }
    }

    private void blit(CommandEncoder encoder, GpuTextureView from, RenderPipeline pipeline, GpuTextureView to) {
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        drawPass(encoder, "afterglow blit", pipeline, List.of(to), pass -> pass.bindTexture("InSampler", from, nearest));
    }

    void captureDepth(CameraRenderState camera) {
        if (!ensureSize()) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        DepthConvention convention = DepthConvention.detect(camera.projectionMatrix, device.getDeviceInfo().isZZeroToOne());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16);
            data.putFloat(0, convention.depthScale()).putFloat(4, convention.depthOffset()).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        drawPass(encoder, "afterglow depth", depthPipeline, List.of(depthCopyView), pass -> {
            pass.bindTexture("InSampler", mainTarget.getDepthTextureView(), nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });
    }

    void run() {
        if (!ensureSize()) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        blit(encoder, mainTarget.getColorTextureView(), blitToBuffer0, frontView[0]);
        blit(encoder, frontView[0], blitToMain, mainTarget.getColorTextureView());
    }

    @Override
    public void close() {
        closeSizedTextures();
        closeQuietly(blackView);
        closeQuietly(black);
        closeQuietly(depthConfig);
    }
}
```

- [ ] **Step 2: Build**

Run: `./gradlew build`
Expected: `BUILD SUCCESSFUL`. If a call does not compile because a 26.3 signature differs from the one in "Facts verified", fix the call to match the 26.3 signature printed in Task 1 Step 7 and note the difference in the commit message.

- [ ] **Step 3: Verify the pass-through on Vulkan**

Set `"pack": "afterglow-test"` in `run/config/afterglow.json`. Run `./gradlew runClient` with Vulkan selected, open a world.

Expected:
- Chat shows `loaded afterglow-test`, and the world looks exactly as it does with the mod toggled off (press F10 to compare). No flicker, no upside-down image.
- The log has no `Couldn't compile` lines and no Vulkan validation errors.

- [ ] **Step 4: Prove our shader is really running**

Temporarily change `BLIT_FRAGMENT`'s body to `fragColor = vec4(1.0 - texture(InSampler, texCoord).rgb, 1.0);` and run again.

Expected: the world is unchanged, because the image is inverted twice (once into `colortex0`, once back). Now make only `blitToMain` use an un-inverted copy of the shader (add a second constant) and run again: the world, including the hand, is colour-inverted, and the HUD and menus are not. This confirms the hook point and that mod-supplied GLSL is what runs.

Revert both temporary changes.

- [ ] **Step 5: Check an unused binding**

Temporarily add `uniform sampler2D Unused;` to `BLIT_FRAGMENT` and `"Unused"` to both blit pipelines' sampler lists, without binding it. Run on Vulkan.

- If the game runs normally: unused declared samplers are tolerated. Revert the change and record "unused bindings tolerated on Vulkan" in the commit message.
- If pipeline compilation fails or the game logs a missing-binding error: revert the change and record "unused bindings rejected on Vulkan" in the commit message. `GlslRewriter` already removes unreferenced samplers and omits an unreferenced uniform block, so no code change is needed, but Task 10 must then bind every listed sampler on every pass (it does).

- [ ] **Step 6: Repeat Step 3 on OpenGL**

Switch Graphics API to OpenGL, restart, repeat Step 3.
Expected: same result. If OpenGL fails where Vulkan works, stop and report the log output; do not special-case a backend without discussing it.

- [ ] **Step 7: Commit**

```bash
git add -A
git commit -m "Add GPU buffers, internal pipelines and a pass-through frame"
```

---

### Task 10: Run the pack's programs

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`

**Interfaces:**
- Consumes: everything Task 9 produced in this file; `FrameInputs`, `FrameState`, `FrameStates.compute`, `UniformLayout.STANDARD` (`size()`, `write`, `BLOCK_NAME`).

- [ ] **Step 1: Add fields**

Add these imports:

```java
import dev.afterglow.core.FrameInputs;
import dev.afterglow.core.FrameState;
import dev.afterglow.core.FrameStates;
import dev.afterglow.core.UniformLayout;
import java.util.ArrayList;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;
import org.joml.Vector3f;
```

Add these fields next to the existing ones:

```java
    private final GpuBuffer uniforms;
    private final List<RenderPipeline> programPipelines = new ArrayList<>();
    private final long startNanos = System.nanoTime();
    private long lastFrameNanos = startNanos;
    private int frameCounter;
    private FrameInputs pendingInputs;
    private FrameState previousState;
```

- [ ] **Step 2: Build the program pipelines in the constructor**

At the end of the constructor, after `depthPipeline` is assigned, add:

```java
        this.uniforms = device.createBuffer(() -> "afterglow uniforms",
            GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) UniformLayout.STANDARD.size());
        for (CompiledProgram program : pack.programs()) {
            GpuFormat[] targets = new GpuFormat[program.drawBuffers().length];
            for (int i = 0; i < targets.length; i++) {
                targets[i] = program.isFinal() ? mainFormat : formats[program.drawBuffers()[i]];
            }
            List<String> blocks = program.usesUniformBlock() ? List.of(UniformLayout.BLOCK_NAME) : List.of();
            programPipelines.add(buildPipeline("program/" + program.name(), program.vertexSource(),
                program.fragmentSource(), program.samplers(), blocks, targets));
        }
```

`uniforms` is a `final` field assigned after other statements in the constructor, which Java allows as long as it is assigned exactly once on every path.

In `close()`, add `closeQuietly(uniforms);`.

- [ ] **Step 3: Record frame inputs when depth is captured**

At the end of `captureDepth`, add:

```java
        ClientLevel level = Minecraft.getInstance().level;
        long now = System.nanoTime();
        int eyeInWater = camera.fogType == FogType.WATER ? 1
            : camera.fogType == FogType.LAVA ? 2
            : camera.fogType == FogType.POWDER_SNOW ? 3 : 0;
        pendingInputs = new FrameInputs(
            width, height,
            new Matrix4f(camera.projectionMatrix), device.getDeviceInfo().isZZeroToOne(),
            new Matrix4f(camera.viewRotationMatrix),
            new Vector3f((float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z),
            camera.depthFar,
            level == null ? 6000L : level.getOverworldClockTime(),
            level == null ? 0f : level.getRainLevel(1.0f),
            eyeInWater,
            frameCounter++,
            (now - lastFrameNanos) / 1.0e9f,
            (float) ((now - startNanos) / 1.0e9 % 3600.0));
        lastFrameNanos = now;
```

- [ ] **Step 4: Replace `run()`**

```java
    void run() {
        if (pendingInputs == null || !ensureSize()) {
            return;
        }
        FrameState state = FrameStates.compute(pendingInputs, previousState);
        pendingInputs = null;
        previousState = state;

        CommandEncoder encoder = device.createCommandEncoder();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(UniformLayout.STANDARD.size());
            UniformLayout.STANDARD.write(state, data);
            encoder.writeToBuffer(uniforms.slice(), data);
        }

        blit(encoder, mainTarget.getColorTextureView(), blitToBuffer0, frontView[0]);

        boolean wroteMain = false;
        for (int p = 0; p < pack.programs().size(); p++) {
            CompiledProgram program = pack.programs().get(p);
            List<GpuTextureView> targets = new ArrayList<>();
            if (program.isFinal()) {
                targets.add(mainTarget.getColorTextureView());
                wroteMain = true;
            } else {
                for (int buffer : program.drawBuffers()) {
                    targets.add(backView[buffer]);
                }
            }
            drawPass(encoder, "afterglow " + program.name(), programPipelines.get(p), targets, pass -> {
                if (program.usesUniformBlock()) {
                    pass.setUniform(UniformLayout.BLOCK_NAME, uniforms);
                }
                bindSamplers(pass, program);
            });
            if (!program.isFinal()) {
                for (int buffer : program.drawBuffers()) {
                    flip(buffer);
                }
            }
        }
        if (!wroteMain) {
            blit(encoder, frontView[0], blitToMain, mainTarget.getColorTextureView());
        }
    }

    private void bindSamplers(RenderPass pass, CompiledProgram program) {
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        for (String sampler : program.samplers()) {
            int buffer = SamplerNames.resolve(sampler);
            if (buffer >= 0) {
                pass.bindTexture(sampler, frontView[buffer], linear);
            } else if (buffer == SamplerNames.DEPTH) {
                pass.bindTexture(sampler, depthCopyView, nearest);
            } else {
                pass.bindTexture(sampler, blackView, nearest);
            }
        }
    }

    private void flip(int buffer) {
        GpuTexture texture = front[buffer];
        front[buffer] = back[buffer];
        back[buffer] = texture;
        GpuTextureView view = frontView[buffer];
        frontView[buffer] = backView[buffer];
        backView[buffer] = view;
    }
```

In `ensureSize()`, when the size changes, also reset the history so the first frame at the new size does not use stale previous matrices: add `previousState = null;` next to `width = w;`.

- [ ] **Step 5: Warn about unsupported samplers at load**

At the end of `create`, before `return runner;`, add:

```java
        for (CompiledProgram program : pack.programs()) {
            for (String sampler : program.samplers()) {
                if (SamplerNames.resolve(sampler) == SamplerNames.UNSUPPORTED) {
                    AfterglowMod.LOGGER.warn("Program {} samples {}, which Afterglow does not provide yet; it reads as black",
                        program.name(), sampler);
                }
            }
        }
```

- [ ] **Step 6: Build**

Run: `./gradlew build`
Expected: `BUILD SUCCESSFUL`, core tests still passing.

- [ ] **Step 7: Verify the test pack on Vulkan**

Run `./gradlew runClient` with Vulkan selected and `"pack": "afterglow-test"`. Open a world in daylight with terrain at several distances.

Expected:
- Left third of the screen: greyscale depth, dark for near blocks and brightening smoothly with distance, white sky. If near is bright and far is dark, the depth conversion is inverted: check `DepthConvention.detect` against the projection the game actually uses and add a failing test in `FrameStatesTest` for that matrix before changing code.
- Middle third: the world, visibly blurred both horizontally and vertically. A blur in only one direction, or none, means buffer flipping is wrong.
- Right third: the world fading between colour and greyscale about every three seconds, which proves `frameTimeCounter` reaches the shader.
- The image is the right way up and not mirrored. The hand is included in the effect. The HUD, chat and menus are sharp and in colour.
- No per-frame errors in the log.

- [ ] **Step 8: Commit**

```bash
git add -A
git commit -m "Run pack composite and final programs with uniforms, depth and buffer flipping"
```

---

### Task 11: Verification matrix and README

**Files:**
- Create: `README.md`

- [ ] **Step 1: Run the full check on Vulkan, then on OpenGL**

For each backend, with `afterglow-test` active, check and record the result of each line:

1. The three-band image from Task 10 Step 7 appears.
2. Resize the window, then toggle fullscreen (F11): the image stays correct, with no stretched or stale bands.
3. Minimise and restore the window: no crash, image returns.
4. F10 toggles the effect off and on.
5. Edit `final.fsh` in `run/shaderpacks/afterglow-test` (change `0.333` to `0.5`), press F9: the left band widens without restarting.
6. F3+T (resource reload): the effect is still there afterwards.
7. Switch to `afterglow-broken` and press F9: the failure message names `shaders/lib/broken.glsl:2`, the game renders as vanilla, and the message does not repeat every frame.
8. Leave the world and join again: the effect is still there.
9. Go underwater, and wait for or set night (`/time set midnight`): no errors in the log.

Then compare backends: take a screenshot (F2) from the same spot on each and confirm the two look the same apart from the time-based band.

Any failing line is a bug: fix it with the systematic-debugging skill, adding a core test first where the fault is in `core`. Do not mark this task done with a failing line.

- [ ] **Step 2: Write the README**

`README.md`:

```markdown
# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer.

Status: slice 1. Only a pack's `composite` and `final` programs run, over the frame vanilla has already drawn.
Gbuffer and shadow programs, pack options and custom textures are not supported yet, so most published packs
will load but will not look as intended.

## Requirements

- Minecraft 26.3 with Fabric Loader 0.19.5 or newer
- Java 25

## Use

1. Put a pack folder or zip in `shaderpacks/` in the game directory.
2. Set `"pack"` in `config/afterglow.json` to its file name.
3. In a world, F9 reloads the pack and F10 turns the effect on and off. Change the keys with `reloadKey` and
   `toggleKey` in the config file.

If a pack fails, a chat message says why and the game renders normally. Details are in the log.

## Build

    ./gradlew build        # mod jar in build/libs
    ./gradlew :core:test   # tests that run without the game
    ./gradlew runClient    # start the game with the mod

`testpacks/afterglow-test` is a small pack that exercises depth, buffer flipping and uniforms.
Copy it into `run/shaderpacks/` to try it.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
```

- [ ] **Step 3: Final build and commit**

Run: `./gradlew clean build`
Expected: `BUILD SUCCESSFUL`.

```bash
git add -A
git commit -m "Add README and complete slice 1 verification"
```
