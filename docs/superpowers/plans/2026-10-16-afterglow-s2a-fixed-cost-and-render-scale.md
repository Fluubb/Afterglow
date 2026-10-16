# Afterglow S2.1-S2.2: Fixed Cost and Render Scale Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bring the built-in pack's Potato preset within 10% of vanilla (S2.1), and let a pack draw the level at 0.5-1.0 of the window's resolution with a plain bilinear stretch to the window (S2.2), as the base TAAU (S2.3) will build on.

**Architecture:** S2.1 measures Afterglow's own per-frame work with GPU timer marks and removes what Potato does not need, starting with mipmap chains the built-in pack asks for in every program. S2.2 swaps the game's main render target for a scaled `TextureTarget` from the start of `GameRenderer.renderLevel` until Afterglow's `final` has written the real window target; `PassRunner` distinguishes the level target (scaled) from the window target. A pack asks for scale with `afterglow.pass.taau.scale` (read by a new core `NativePasses`).

**Tech Stack:** Java 25 bytecode via JDK 26 (`export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`), Fabric + Mixin + MixinExtras, Minecraft 26.3 Vulkan backend, JUnit 5, GLSL 120 (OptiFine dialect).

**Spec:** `docs/superpowers/specs/2026-10-16-afterglow-s2-native-passes-design.md` (this plan covers its S2.1 and S2.2 only).

## Global Constraints

- Vulkan only. A pack that asks for no `afterglow.pass.*` behaves exactly as before; scale 1.0 never swaps anything.
- Scale values: 0.5, 0.67, 0.75, 1.0. Anything else: warning, scale 1.0.
- Measurements only back to back with `.superpowers/sdd/measure.sh` (third 2000-frame window, fixed spot `tp @s -55.5 65 -88.5 130 15`, noon, clear weather).
- Write Java, GLSL and properties files with the Write or Edit tool (shell heredocs halve backslashes here).
- Commit messages: an imperative sentence in plain words, ending with the session attribution lines.

## Decisions made while planning (confirm in review)

1. In S2.2, `viewWidth`/`viewHeight` stay at render size in `final` too. The spec gives `final` the window size as part of S2.3's interface; it needs a second uniform slice, which S2.3 adds with TAAU.
2. A developer option `-Dafterglow.renderScale=0.5` forces a scale for any pack, for the probe and for trying third-party packs; it is not a player setting.
3. The swap starts at `GameRenderer.renderLevel` HEAD and ends after Afterglow's `endOfLevel` at its TAIL. Inside it: `GameRenderer.mainRenderTarget()` returns the scaled target, and the field reads of `mainRenderTarget` in `render3dHud`, `renderItemInHand` and `integrate3DHudDepth` are redirected to it (these read the field directly, not the getter; found with `javap`).
4. S2.1's fixes beyond the mipmap one are decided by the probe's numbers (Task 1); the plan fixes the mipmaps and the colortex0 format, which the S1 code shows are paid on Potato for nothing.

## Review Focus

1. Resizing the window while scaled: the scaled target must follow the window, with no stretched or stale frame and no crash. → Task 6 Step 6 check.
2. A pack reload or turning shaders off mid-frame while the swap is on: the swap must end, or the GUI is drawn into the scaled target. → Task 6: `RenderScale.end()` also runs at `GameRenderer.render` HEAD as a safety net; checked in Step 6.
3. `-Dafterglow.renderScale` with a pack whose `final` program is missing: the level must still reach the window (stretch copy). → Task 6 Step 6 with `testpacks/afterglow-deferred-test` (has no final).
4. The 3D HUD target (`hud3DTarget`, window-sized) mixed with a scaled main depth in `integrate3DHudDepth`: hand depth must still line up. → Task 7 probe item.
5. `afterglow.pass.taau.scale` naming an option macro whose value is not a number: warning, scale 1.0. → `NativePassesTest.macroThatIsNotANumberIsAWarning` (Task 4).

---

## File Structure

- Create `core/src/main/java/dev/afterglow/core/NativePasses.java`: reads `afterglow.pass.taau`, `.scale`, `.sharpness` from the processed `shaders.properties`, resolving option macros.
- Modify `core/.../ShaderPack.java`, `ShaderPackLoader.java`, `PackCompiler.java` (record component `NativePasses nativePasses`), `core/src/test/.../PackSurvey.java` (construction site).
- Create `src/main/java/dev/afterglow/mod/RenderScale.java`: owns the scaled `TextureTarget`, `begin(window, scale)`, `end()`, `active()`, `target()`.
- Modify `src/main/java/dev/afterglow/mod/mixin/GameRendererMixin.java`: getter and field redirects, begin/end hooks.
- Modify `src/main/java/dev/afterglow/mod/PassRunner.java`: `windowTarget` field and `levelTarget()`; timer marks; `stretchToWindow()`.
- Modify `src/main/java/dev/afterglow/mod/PackManager.java`: `renderScale()`.
- Modify the built-in pack: `lib/settings.glsl`, `composite1.fsh`, `final.fsh`, `shaders.properties`, `lang/en_us.lang`.
- Tests: `core/src/test/.../NativePassesTest.java` (new), `BuiltinPackTest.java` (extend).

---

### Task 1: Probe Afterglow's own per-frame cost

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (`buildMipmaps`, `blit`, the clear loop in `beginFrame`, `captureDepth`, `mergeHandDepth`)

**Interfaces:**
- Consumes: `GpuTimer.begin(String)`, `GpuTimer.end(String)` (field `timer`, may be null).
- Produces: log line `GPU pass times` with the extra labels `mipmap`, `blit`, `clears`, `depthCopy`, `handMerge`.

- [ ] **Step 1: Wrap each piece of Afterglow's own work in timer marks**

In `buildMipmaps(CommandEncoder encoder, int buffer)`, first and last lines of the body:

```java
        if (timer != null) {
            timer.begin("mipmap");
        }
```
```java
        if (timer != null) {
            timer.end("mipmap");
        }
```

Do the same with the label `blit` in `blit(...)`, `clears` around the `for (int buffer = 1; ...)` clear loop in `beginFrame`, `depthCopy` around the body of `captureDepth(CameraRenderState camera, GpuTextureView into)`, and `handMerge` around the body of `mergeHandDepth(CameraRenderState camera, GpuTextureView handDepth)`. A label repeated in one frame adds up: `GpuTimer.collect` keeps one total per label per frame only for matched pairs; change `collect` so it sums every matched pair of a label within the frame (it already accumulates `total[0]`; also count `total[1]` once per frame, not per pair):

```java
        java.util.Set<String> seen = new java.util.HashSet<>();
        // ... inside the loop, where a pair closes:
                        double[] total = totals.computeIfAbsent(label, k -> new double[2]);
                        total[0] += (ticks[i] - open.remove(label)) * nanosPerTick;
                        if (seen.add(label)) {
                            total[1]++;
                        }
```

- [ ] **Step 2: Build**

Run: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"; ./gradlew build`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 3: Measure Potato and vanilla**

Run (the preset as options):

```bash
M=.superpowers/sdd/measure.sh
bash $M vanilla "afterglow:default" false
bash $M potato "afterglow:default" true '{"SHADOWS":"false","shadowMapResolution":"1024","shadowDistance":"64.0","SHADOW_TAPS":"1","WATER_REFLECTIONS":"0","BLOOM":"false","BLOOM_LEVELS":"4","AUTO_EXPOSURE":"false","WAVING_WATER":"false","WAVING_PLANTS":"false"}'
```

(`measure.sh` writes the log to `.superpowers/sdd/spike/m-NAME.log` and prints the frame time and GPU line.)
Expected: two lines; the Potato line now shows `mipmap=`, `blit=`, `clears=` and the others. Write both lines into the ledger as the S2.1 baseline.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/dev/afterglow/mod
git commit -m "Time Afterglow's own mipmaps, copies, clears and depth merges on the GPU"
```

---

### Task 2: Mipmaps only where a level is read

**Files:**
- Modify: built-in pack `shaders/lib/settings.glsl`, `shaders/composite1.fsh`, `shaders/final.fsh`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `PassDirectives.mipmapped(String fragmentSource)` (returns the buffer numbers a program asks to read with mipmaps).

- [ ] **Step 1: Write the failing test**

Add to `BuiltinPackTest`:

```java
    static java.util.List<String> programsWantingMips(Map<String, String> options) throws Exception {
        return compile(options).programs().stream()
            .filter(p -> PassDirectives.mipmapped(p.fragmentSource()).length > 0)
            .map(PackCompiler.CompiledProgram::name).sorted().toList();
    }

    @Test
    void mipmapsOnlyWhereALevelIsRead() throws Exception {
        assertEquals(java.util.List.of("composite1", "final"), programsWantingMips(Map.of()));
        assertEquals(java.util.List.of("final"), programsWantingMips(Map.of("BLOOM", "false")));
        assertEquals(java.util.List.of(), programsWantingMips(Map.of("BLOOM", "false", "AUTO_EXPOSURE", "false")));
    }
```

Check the return type of `PassDirectives.mipmapped` (`grep -n "static.*mipmapped" core/src/main/java/dev/afterglow/core/PassDirectives.java`); if it is a `List`, use `.isEmpty()` instead of `.length > 0`.

- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: FAIL in `mipmapsOnlyWhereALevelIsRead`: every program reading colortex0 (deferred, composite, composite1, final) is listed.

- [ ] **Step 3: Move the directive to the two programs that read a level**

In `lib/settings.glsl`, delete the line `const bool colortex0MipmapEnabled = true;` from the comment block. In `composite1.fsh` (which only runs with `BLOOM`), after `uniform sampler2D colortex0;` add:

```glsl
const bool colortex0MipmapEnabled = true;
```

In `final.fsh`, after `uniform sampler2D colortex0;` add:

```glsl
#ifdef AUTO_EXPOSURE
const bool colortex0MipmapEnabled = true;
#endif
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: PASS, all tests (the preset gating tests still compile every preset).

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin core/src/test
git commit -m "Ask for colortex0 mipmaps only in the programs that read a smaller level"
```

---

### Task 3: A smaller colortex0 when nothing needs its range

**Files:**
- Modify: built-in pack `shaders/lib/settings.glsl`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

- [ ] **Step 1: Write the failing test**

```java
    @Test
    void colortex0IsSmallWithoutBloomAndExposure() throws Exception {
        assertEquals(BufferFormat.RGBA16_FLOAT, compile(Map.of()).formats().get(0));
        assertEquals(BufferFormat.RG11B10_FLOAT,
            compile(Map.of("BLOOM", "false", "AUTO_EXPOSURE", "false")).formats().get(0));
    }
```

- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: FAIL on the second assertion (RGBA16_FLOAT).

- [ ] **Step 3: Choose the format with the options**

In `lib/settings.glsl`, replace the line `const int colortex0Format = RGBA16F;` inside the comment block by removing it there, and add after the comment block:

```glsl
#if defined BLOOM || defined AUTO_EXPOSURE
/*
const int colortex0Format = RGBA16F;
*/
#else
/*
const int colortex0Format = R11F_G11F_B10F;
*/
#endif
```

The `#if` must follow the `#define BLOOM` and `#define AUTO_EXPOSURE` lines, so put this block after them (below `#define WAVING_PLANTS`).

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: PASS. If the second assertion still fails, the format is read from the source before preprocessing: check `grep -rn "Format" core/src/main/java/dev/afterglow/core/PackCompiler.java | head` for where formats are read, write a ruling, and leave the format as RGBA16F (revert this step) rather than change how formats are read.

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin core/src/test
git commit -m "Use an R11F_G11F_B10F colortex0 when neither bloom nor exposure needs more range"
```

---

### Task 4: NativePasses read from shaders.properties

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/NativePasses.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java` (record component), `ShaderPackLoader.java` (l.~198 construction and parse), `PackCompiler.java` (`CompiledPack` component, construction at l.~159), `core/src/test/java/dev/afterglow/core/PackSurvey.java` (l.~266 construction)
- Test: `core/src/test/java/dev/afterglow/core/NativePassesTest.java`

**Interfaces:**
- Produces: `record NativePasses(boolean taau, double scale, double sharpness, List<String> warnings)`; `static final NativePasses NONE` (false, 1.0, 0.25, []); `static NativePasses parse(String processedProperties, Map<String,String> macros)`; `ShaderPack.nativePasses()`; `CompiledPack.nativePasses()`.

- [ ] **Step 1: Write the failing test**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class NativePassesTest {
    @Test
    void nothingAskedIsNone() {
        assertEquals(NativePasses.NONE, NativePasses.parse("sun=true\n", Map.of()));
    }

    @Test
    void readsTaauScaleAndSharpness() {
        NativePasses p = NativePasses.parse("""
            afterglow.pass.taau=true
            afterglow.pass.taau.scale=0.67
            afterglow.pass.taau.sharpness=0.5
            """, Map.of());
        assertTrue(p.taau());
        assertEquals(0.67, p.scale());
        assertEquals(0.5, p.sharpness());
        assertEquals(List.of(), p.warnings());
    }

    @Test
    void scaleMayNameAnOptionMacro() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=RENDER_SCALE\n",
            Map.of("RENDER_SCALE", "0.5"));
        assertEquals(0.5, p.scale());
    }

    @Test
    void scaleWithoutTaauIsIgnored() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau.scale=0.5\n", Map.of()).scale());
    }

    @Test
    void unknownScaleIsAWarningAndFullSize() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=0.3\n", Map.of());
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void macroThatIsNotANumberIsAWarning() {
        NativePasses p = NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.scale=STYLE\n",
            Map.of("STYLE", "fancy"));
        assertEquals(1.0, p.scale());
        assertEquals(1, p.warnings().size());
    }

    @Test
    void sharpnessIsClamped() {
        assertEquals(1.0, NativePasses.parse("afterglow.pass.taau=true\nafterglow.pass.taau.sharpness=3\n", Map.of()).sharpness());
    }
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :core:test --tests '*NativePassesTest*'`
Expected: compilation FAIL, `cannot find symbol: NativePasses`.

- [ ] **Step 3: Write `NativePasses`**

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The work a pack asks Afterglow to do natively, from afterglow.pass.* lines of shaders.properties (after its
 * conditionals): afterglow.pass.taau=true, afterglow.pass.taau.scale (a number or an option macro: 0.5 0.67 0.75 1.0),
 * afterglow.pass.taau.sharpness (0 to 1). Other loaders ignore these keys.
 */
public record NativePasses(boolean taau, double scale, double sharpness, List<String> warnings) {
    public static final NativePasses NONE = new NativePasses(false, 1.0, 0.25, List.of());
    private static final Set<Double> SCALES = Set.of(0.5, 0.67, 0.75, 1.0);

    public static NativePasses parse(String properties, Map<String, String> macros) {
        boolean taau = false;
        String scaleText = null;
        String sharpnessText = null;
        for (String raw : properties.replace("\r\n", "\n").split("\n")) {
            String line = raw.strip();
            int eq = line.indexOf('=');
            if (eq <= 0 || !line.startsWith("afterglow.pass.")) {
                continue;
            }
            String key = line.substring(0, eq).strip();
            String value = line.substring(eq + 1).strip();
            switch (key) {
                case "afterglow.pass.taau" -> taau = value.equals("true");
                case "afterglow.pass.taau.scale" -> scaleText = value;
                case "afterglow.pass.taau.sharpness" -> sharpnessText = value;
                default -> { }
            }
        }
        if (!taau) {
            return NONE;
        }
        List<String> warnings = new ArrayList<>();
        double scale = 1.0;
        if (scaleText != null) {
            Double read = number(scaleText, macros);
            if (read == null || !SCALES.contains(read)) {
                warnings.add("afterglow.pass.taau.scale " + scaleText + " is not one of 0.5 0.67 0.75 1.0; the level is drawn at full size");
            } else {
                scale = read;
            }
        }
        double sharpness = NONE.sharpness();
        if (sharpnessText != null) {
            Double read = number(sharpnessText, macros);
            if (read == null) {
                warnings.add("afterglow.pass.taau.sharpness " + sharpnessText + " is not a number; it is " + sharpness);
            } else {
                sharpness = Math.max(0.0, Math.min(1.0, read));
            }
        }
        return new NativePasses(true, scale, sharpness, List.copyOf(warnings));
    }

    private static Double number(String text, Map<String, String> macros) {
        String value = macros.getOrDefault(text, text);
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*NativePassesTest*'`
Expected: PASS (7 tests).

- [ ] **Step 5: Carry it on ShaderPack and CompiledPack**

- `ShaderPack`: add `NativePasses nativePasses` as the last record component.
- `ShaderPackLoader.load`: after `CustomUniforms customUniforms = ...`, add
  `NativePasses nativePasses = NativePasses.parse(processedProperties, allMacros); warnings.addAll(nativePasses.warnings());`
  and pass `nativePasses` as the last argument at `return new ShaderPack(...)`.
- `PackCompiler.CompiledPack`: add `NativePasses nativePasses` as the last component; at `return new CompiledPack(...)` pass `pack.nativePasses()`.
- `PackSurvey` (l.~266): pass `NativePasses.NONE` as the new last argument.

Run: `./gradlew :core:test`
Expected: PASS, every test.

- [ ] **Step 6: Commit**

```bash
git add core/src
git commit -m "Read the native passes a pack asks for from its shaders.properties"
```

---

### Task 5: The built-in pack asks for a render scale

**Files:**
- Modify: built-in pack `shaders/lib/settings.glsl`, `shaders/shaders.properties`, `shaders/lang/en_us.lang`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

- [ ] **Step 1: Write the failing test**

```java
    @Test
    void asksForTheRenderScaleItsOptionSays() throws Exception {
        assertEquals(1.0, compile(Map.of()).nativePasses().scale());
        assertEquals(0.5, compile(Map.of("RENDER_SCALE", "0.5")).nativePasses().scale());
    }
```

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`. Expected: FAIL (`RENDER_SCALE` is not an option: rejected override, warnings not empty).

- [ ] **Step 2: The option and the pass lines**

In `lib/settings.glsl`, in the quality options, add:

```glsl
#define RENDER_SCALE 1.0 // [0.5 0.67 0.75 1.0]
```

In `shaders.properties`, add before the `screen=` lines:

```properties
afterglow.pass.taau=true
afterglow.pass.taau.scale=RENDER_SCALE
```

add `RENDER_SCALE` to the start of `screen.QUALITY=` and to `sliders=`, and add `RENDER_SCALE=1.0` to every `profile.` line (the presets keep full size until S2.3 sets them). In `lang/en_us.lang`:

```properties
option.RENDER_SCALE=Render Scale
option.RENDER_SCALE.comment=Draws the world at this fraction of the window and stretches it. Lower is faster and softer.
```

- [ ] **Step 3: Run the tests**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: PASS, every test (including `everyQualityValueCompilesOnItsOwn` over the new option and `highIsTheDefault`).

- [ ] **Step 4: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin core/src/test
git commit -m "Give the built-in pack a render scale option that asks Afterglow to draw the world smaller"
```

---

### Task 6: Draw the level into a scaled target and stretch it to the window

**Files:**
- Create: `src/main/java/dev/afterglow/mod/RenderScale.java`
- Modify: `src/main/java/dev/afterglow/mod/mixin/GameRendererMixin.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (l.131 field; every `mainTarget` use)
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (new `renderScale()`, `endOfLevel`)

**Interfaces:**
- Consumes: `CompiledPack.nativePasses()` (Task 4).
- Produces: `RenderScale.begin(RenderTarget window, double scale)`, `RenderScale.end()`, `RenderScale.active()`, `RenderScale.target()`; `PackManager.renderScale()` (double); `PassRunner.stretchToWindow()`.

- [ ] **Step 1: `RenderScale`**

```java
package dev.afterglow.mod;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;

/**
 * The level drawn smaller than the window: between begin and end the game's main render target is a scaled copy of
 * the window's (see GameRendererMixin), so everything the game and Afterglow draw for the level is drawn at the scale;
 * the pack's final program (or a stretch copy) then writes the window's own target.
 */
public final class RenderScale {
    private static TextureTarget scaled;
    private static RenderTarget window;
    private static boolean active;

    private RenderScale() {}

    /** Starts drawing the level at scale x the window's size; scale 1.0 or more does nothing. */
    public static void begin(RenderTarget windowTarget, double scale) {
        if (scale >= 1.0 || windowTarget.width <= 0 || windowTarget.height <= 0) {
            return;
        }
        int w = Math.max(1, (int) Math.round(windowTarget.width * scale));
        int h = Math.max(1, (int) Math.round(windowTarget.height * scale));
        if (scaled == null) {
            scaled = new TextureTarget("afterglow scaled level", w, h, windowTarget.getColorTexture().getFormat(),
                windowTarget.getDepthTexture().getFormat());
        } else if (scaled.width != w || scaled.height != h) {
            scaled.resize(w, h);
        }
        window = windowTarget;
        active = true;
    }

    public static void end() {
        active = false;
        window = null;
    }

    public static boolean active() {
        return active;
    }

    /** The scaled target while active; otherwise null. */
    public static RenderTarget target() {
        return active ? scaled : null;
    }

    /** The window's own target while active; otherwise null. */
    public static RenderTarget window() {
        return active ? window : null;
    }
}
```

Check the `TextureTarget` constructor and `RenderTarget` accessors with `javap` before trusting them:
`"$JAVA_HOME/bin/javap" -cp ~/.gradle/caches/fabric-loom/26.3/minecraft-merged.jar com.mojang.blaze3d.pipeline.TextureTarget com.mojang.blaze3d.pipeline.RenderTarget` (the constructor is `(String, int, int, GpuFormat, GpuFormat)`; `getColorTexture()`, `getDepthTexture()`, `resize(int, int)`, public `width`/`height`).

- [ ] **Step 2: The mixin hooks**

Add to `GameRendererMixin` (it already imports `ModifyExpressionValue`, `Inject`, `At`):

```java
    @Inject(method = "render", at = @At("HEAD"))
    private void afterglow$noScaleOutsideTheLevel(CallbackInfo ci) {
        // A safety net: if a frame ended without the level's end (an exception, a reload), the GUI must not be drawn
        // into the scaled target.
        dev.afterglow.mod.RenderScale.end();
    }

    @Inject(method = "renderLevel", at = @At("HEAD"))
    private void afterglow$scaleLevel(CallbackInfo ci) {
        PackManager packs = AfterglowMod.packs();
        double scale = packs == null ? 1.0 : packs.renderScale();
        dev.afterglow.mod.RenderScale.begin(((GameRenderer) (Object) this).mainRenderTarget(), scale);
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
        return dev.afterglow.mod.RenderScale.active() ? dev.afterglow.mod.RenderScale.target() : target;
    }
```

`afterglow$scaleLevel` calls `mainRenderTarget()` before `begin`, so it gets the window's target. Change the existing TAIL injector to end the scale after the pack's end of level:

```java
    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void afterglow$endOfLevel(CallbackInfo ci) {
        AfterglowMod.packs().endOfLevel();
        dev.afterglow.mod.RenderScale.end();
    }
```

- [ ] **Step 3: The manager decides the scale**

In `PackManager`:

```java
    /** -Dafterglow.renderScale=0.5 forces a scale for any pack, to try it out. */
    private static final double FORCED_SCALE = Double.parseDouble(System.getProperty("afterglow.renderScale", "0"));

    /** The scale the level is drawn at this frame: below 1 only while a pack runs on Vulkan and asks for it. */
    double renderScale() {
        if (runner == null || !on() || loadedCompiled == null || dev.afterglow.mod.vulkan.VulkanExtras.device() == null) {
            return 1.0;
        }
        return FORCED_SCALE > 0 ? FORCED_SCALE : loadedCompiled.nativePasses().scale();
    }
```

- [ ] **Step 4: PassRunner tells the level from the window**

Replace the field at l.131:

```java
    /** The window's own target: the pack's final program writes it. */
    private final RenderTarget windowTarget = Minecraft.getInstance().gameRenderer.mainRenderTarget();

    /** The target the level is drawn into: the scaled one while RenderScale is active, else the window's. */
    private RenderTarget levelTarget() {
        return RenderScale.active() ? RenderScale.target() : windowTarget;
    }
```

(`PassRunner` is created outside `renderLevel`, so the field gets the window's target; check by `grep -n "PassRunner.create" src/main/java/dev/afterglow/mod/PackManager.java` that it is only called from `reload()`, which runs from `beforeLevel`. If it runs inside the swap, take `RenderScale.window()` when active.)

Then replace every `mainTarget` use (`grep -n "mainTarget" src/main/java/dev/afterglow/mod/PassRunner.java`):
- `mainFormat = mainTarget.getColorTexture().getFormat()` → `windowTarget` (same format).
- `images.allocate(...)`, `ensureSize()` sizes, `LevelColor.begin(...)`, the depth sampler in `captureDepth`, `colortex0()`/`levelView()` fallback, the shadow-map debug blit, `finishLevelColor()`'s copy, the `blit(encoder, mainTarget.getColorTextureView(), blitToBuffer0, frontView[0])` read before `final`: → `levelTarget()`.
- The `final` program's output (`targetScratch.add(mainTarget.getColorTextureView())` where `program.isFinal()`): → `windowTarget`, and set `wroteWindow = true`.
- The copy at the end of `runStage` (`blit(encoder, frontView[0], blitToMain, mainTarget.getColorTextureView())`): → `deferred ? levelTarget() : windowTarget` and, when it is `windowTarget`, set `wroteWindow = true`.

Add a field `private boolean wroteWindow;` set to `false` in `beginFrame`, and:

```java
    /**
     * When the level was drawn scaled and nothing of the pack wrote the window's target (no final program, or the
     * composites did not run), stretches the level onto it with linear filtering.
     */
    void stretchToWindow() {
        if (!RenderScale.active() || wroteWindow) {
            return;
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        drawPass(device.createCommandEncoder(), "afterglow stretch", blitToMain, List.of(windowTarget.getColorTextureView()),
            pass -> pass.setUniform("InSampler", levelTarget().getColorTextureView(), linear));
        wroteWindow = true;
    }
```

In `PackManager.endOfLevel()`, as its last statement (after the composites and `finishLevelColor`), add `if (runner != null) { runner.stretchToWindow(); }`.

- [ ] **Step 5: Build**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL; the mixin applies (no `InvalidInjectionException` at launch, checked in Step 6).

- [ ] **Step 6: Check it in the game**

```bash
T="tp @s -55.5 65 -88.5 130 15;time set noon"
EXTRA='"options": {"RENDER_SCALE":"0.5"}' bash .superpowers/sdd/shot.sh scale50 vulkan "afterglow:default" '' '' "-Dafterglow.screenshotCommand='$T'"
bash .superpowers/sdd/shot.sh scale100 vulkan "afterglow:default" '' '' "-Dafterglow.screenshotCommand='$T'"
bash .superpowers/sdd/shot.sh bsl50 vulkan BSL_v10.1.8.zip '' '' "-Dafterglow.screenshotCommand='$T' -Dafterglow.renderScale=0.5"
cp -r testpacks/afterglow-deferred-test run/shaderpacks/
bash .superpowers/sdd/shot.sh nofinal50 vulkan afterglow-deferred-test '' '' "-Dafterglow.screenshotCommand='$T' -Dafterglow.renderScale=0.5"
```

Expected: every log has `errors: 0` (no mixin failure); `scale50` is the same view as `scale100`, softer, with the hotbar and crosshair sharp; `bsl50` likewise; `nofinal50` shows the deferred test pack's red-tinted world filling the window (not a quarter of it). Then, with `run4.sh` and the window maximised, resize the game window by hand once (or `.superpowers/sdd/resize.ps1`) and take a picture: the world fills the window. Record any part of the picture out of place for Task 7.

- [ ] **Step 7: Commit**

```bash
git add src/main/java/dev/afterglow/mod
git commit -m "Draw the level into a scaled target when a pack asks, and stretch it onto the window"
```

---

### Task 7: Probe what still draws at full size, and fix it

**Files:** depend on the findings; each fix is in the file that draws the misplaced part.

- [ ] **Step 1: Pictures of every kind of geometry at 0.5**

At 0.5 with the built-in pack and with BSL, take pictures that show: terrain near and far (vanilla terrain; then the same with Sodium in the mods folder if the dev setup has it: `ls run/mods`), an entity (`summon cow ~2 ~ ~3 {NoAI:1b}`, cleanup `kill @e[type=cow,distance=..10];kill @e[type=item,distance=..10]`), particles (`particle flame ~ ~1 ~2 0.3 0.3 0.3 0 50`), rain (`weather rain`, cleanup `weather clear`), the block outline (look at a block close by: `tp @s -55.5 65 -88.5 130 60`), third person (`-Dafterglow.screenshotCamera=back`), the hand holding an item (`item replace entity @s weapon.mainhand with torch`), and fire on the screen (`setblock ~ ~ ~ fire`, cleanup `setblock ~ ~ ~ air`).

- [ ] **Step 2: List what is wrong**

For each picture, compare with the same at scale 1.0 (`-Dafterglow.renderScale=1.0` is no swap). Any part drawn at the wrong size or place (a quarter of the screen, offset, a missing depth test) goes into the ledger as `Task 7: finding: <what> in <picture>`.

- [ ] **Step 3: Fix each finding**

For each finding: find the draw with `-Dafterglow.logPipelines=true` and `javap -c` of the class that opens its render pass; route its target through `RenderScale` (the game's getter, a field read to redirect as in Task 6 Step 2, or a view Afterglow passes); take the picture again. Where a draw cannot be moved (a mod's own code), leave it full size, and add it to the README section of Task 8 as a known limit. Each fix is one commit: `git commit -m "Draw <what> into the scaled level target"`.

- [ ] **Step 4: Ledger**

Write one line per finding with its outcome (fixed, or known limit).

---

### Task 8: Measure, README

**Files:**
- Modify: `README.md` (the "Afterglow Default" section)

- [ ] **Step 1: Back-to-back measurements**

```bash
M=.superpowers/sdd/measure.sh
P='"SHADOWS":"false","shadowMapResolution":"1024","shadowDistance":"64.0","SHADOW_TAPS":"1","WATER_REFLECTIONS":"0","BLOOM":"false","BLOOM_LEVELS":"4","AUTO_EXPOSURE":"false","WAVING_WATER":"false","WAVING_PLANTS":"false"'
bash $M vanilla "afterglow:default" false
bash $M potato "afterglow:default" true "{$P}"
bash $M potato50 "afterglow:default" true "{$P,\"RENDER_SCALE\":\"0.5\"}"
bash $M high "afterglow:default" true
bash $M medium75 "afterglow:default" true '{"SHADOW_TAPS":"4","WATER_REFLECTIONS":"1","BLOOM_LEVELS":"5","RENDER_SCALE":"0.75"}'
bash $M bsl BSL_v10.1.8.zip true
```

Expected: `potato` at most 1.10 x `vanilla` (S2.1 done-when); `potato50` below `potato`; `high` and `bsl` within noise of the S1 numbers (2969, 4482 us) or lower. If `potato` is above 1.10 x `vanilla`, write the probe's labels from its GPU line into the ledger, name the largest remaining Afterglow cost, and report it to the user as unmet; do not claim it.

- [ ] **Step 2: README**

Add to the "Afterglow Default" section of `README.md`:

```markdown
A pack can ask Afterglow to draw the world smaller than the window and stretch it: `afterglow.pass.taau=true` with
`afterglow.pass.taau.scale=` 0.5, 0.67, 0.75 or 1.0 (or an option whose value is one of these) in its
shaders.properties. The built-in pack's Render Scale option does this. The hotbar, chat and menus stay sharp. For now
the stretch is plain (bilinear); temporal upscaling follows. `-Dafterglow.renderScale=0.5` forces a scale for any pack,
to try it out.
```

and, for each known limit found in Task 7, one sentence after it.

- [ ] **Step 3: Commit**

```bash
git add README.md
git commit -m "Describe render scale in the README"
```

Report the measured numbers and pictures to the user, including any criterion not met.
