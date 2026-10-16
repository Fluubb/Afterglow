# Afterglow S2.4: TAAU Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A pack that asks for `afterglow.pass.taau` gets Afterglow's own temporal anti-aliasing and upscaling: the level is drawn at the render scale with a sub-pixel jitter, and a native pass between the last composite and `final` rebuilds a window-sized `colortex0` from this frame and a reprojected history.

**Architecture:** Core gets the pure parts with tests: `Jitter` (Halton sequence, projection offset), the jitter in `FrameState` (`afterglowJitter`, jittered `gbufferProjection`, an unjittered copy), `TaauShader` (the two fragment stages, the reprojection matrix, the std140 config) and `TaauHistory` (the reset rule). The mod puts the jitter into the game's level projection (one mixin, upstream of Sodium's copy of it), and `TaauPass` owns the history and output textures and draws the resolve and the sharpen; `PassRunner` runs it just before `final` and gives `final` its output as `colortex0` with window-sized `viewWidth`/`viewHeight`. The spec put the GLSL in `assets/afterglow/native/taau.fsh`; this plan keeps it in core as Java text blocks, as `HandDepth.MERGE_FRAGMENT` is, so core tests compile it with the same validator and the mod builds it with the same internal-pipeline path.

**Tech Stack:** Java 25 bytecode via JDK 26 (`export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`), Fabric + Mixin + MixinExtras, Minecraft 26.3 Vulkan (renderpearl API), JOML, shaderc validator in core tests, JUnit 5. Sodium 0.9.2 + Lithium 0.26.2 are in `run/mods/`.

**Spec:** `docs/superpowers/specs/2026-10-16-afterglow-s2-native-passes-design.md`, section "S2.4 TAAU", plus "Failures", "Testing", "Done when" 2, 3 and 5.

## Global Constraints

- Packs that do not ask for `afterglow.pass.taau` behave exactly as before: no jitter, no macro, no pass.
- Jitter: Halton(2,3), 16 samples, in render pixels in [-0.5, 0.5); applied to the projection as a sub-pixel offset.
- Reprojection by camera motion only (depth gives the position); no per-object motion vectors.
- History: variance clipping in YCoCg against the 3x3 render neighbourhood; blend 0.9 history / 0.1 current; current only where the history position is off-screen, where depth disagrees, and on the hand.
- Sharpen: contrast-adaptive, after AMD CAS (MIT), at output size, strength `afterglow.pass.taau.sharpness` (0 to 1, default 0.25).
- History resets after a resize, a pack reload, a dimension change, a camera jump of more than 16 blocks in one frame, a scale change, or a frame without a resolve.
- Two window-sized RGBA16F history textures alternate.
- TAAU failing to compile or to get its textures: off until the pack is reloaded, scale back to 1.0, reason on the pack screen's problem line.
- Built-in presets: Potato 0.5, Low 0.67, Medium 0.75, High and Ultra 1.0. Scale and sharpness are Quality options.
- Done when (spec, judged by GPU time = the sum of `GPU pass times`, decided 2026-10-16): Potato at 0.5 with TAAU below Potato at 1.0's `level` mark; Medium at 0.75 with TAAU at least 20% below Medium at 1.0 without AA and at least as sharp (the user judges); BSL and Complementary unchanged.
- Measurements only back to back with `.superpowers/sdd/measure.sh` (or its copies), 1920x1080 via `overrideWidth`/`overrideHeight` in `run/options.txt` (back to 0 after); the built-in pack's options go under `builtinOptions`.
- Write Java and GLSL with the Write or Edit tool (shell heredocs halve backslashes here). Check `git branch --show-current` is `s2c-taau` before every commit: another Claude session may share this working tree.
- Commit messages: an imperative sentence in plain words, ending with the session attribution lines.

## Review Focus

1. The hand: drawn with its own unjittered projection and never given history; it must neither shimmer nor smear when the camera turns. → Task 5 Step 7 spin pictures (hand in view).
2. Edges uncovered while turning (disocclusion) and thin geometry (grass, fences, leaves): no trails longer than a frame or two. → Task 7 Step 3 spin series against `-Dafterglow.noTaau=true`.
3. Moving things the camera motion does not explain (water waves, particles, mobs, falling leaves): variance clipping must keep them from ghosting. → Task 7 Step 3 pictures by the lake while spinning, with a summoned cow.
4. Teleport, dimension change, resize and scale change: the first frame after must not show the old picture. → `TaauHistoryTest` (Task 3) and Task 5 Step 8 (resize with the game running, teleport in the screenshot command).
5. Auto exposure: the built-in `final` reads a mip level of `colortex0`; with TAAU it must read the mips of TAAU's output, so exposure matches the picture without TAAU. → Task 5 Step 6 picture pair with `AUTO_EXPOSURE` on.

---

## File Structure

- Create `core/src/main/java/dev/afterglow/core/Jitter.java`: the Halton offsets and the projection offset.
- Create `core/src/main/java/dev/afterglow/core/TaauShader.java`: the resolve and sharpen fragment stages, the reprojection matrix, the config writer.
- Create `core/src/main/java/dev/afterglow/core/TaauHistory.java`: the frame record and the reset rule.
- Modify `core/src/main/java/dev/afterglow/core/FrameState.java` (two components), `FrameStates.java` (jitter overload), `UniformLayout.java` (`VEC2`, `afterglowJitter`, `writeViewSize`), `PackCompiler.java` (`AFTERGLOW_TAAU`).
- Tests: `JitterTest`, `TaauShaderTest`, `TaauHistoryTest` (new); `FrameStatesTest`, `UniformLayoutTest`, `BuiltinPackTest` (extended); `TaauMacroTest` (new).
- Create `src/main/java/dev/afterglow/mod/TaauJitter.java` (this frame's jitter, `-Dafterglow.jitterTest`) and `src/main/java/dev/afterglow/mod/TaauPass.java` (textures, pipelines, draws).
- Modify `src/main/java/dev/afterglow/mod/mixin/GameRendererMixin.java`, `PassRunner.java`, `PackManager.java`, `AutoScreenshot.java` (`-Dafterglow.testSpin`).
- Modify the built-in pack: `shaders/shaders.properties`, `shaders/lib/settings.glsl`, `shaders/lang/en_us.lang` under `src/main/resources/assets/afterglow/builtin/afterglow-default/`.
- Modify `README.md` (the render scale paragraph).

---

### Task 1: The jitter sequence

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/Jitter.java`
- Test: `core/src/test/java/dev/afterglow/core/JitterTest.java`

**Interfaces:**
- Produces: `final class Jitter` with `static final int SAMPLES = 16`; `static float halton(int index, int base)`; `static Vector2f offset(int frame, Vector2f dest)` (render pixels, each in [-0.5, 0.5)); `static Vector2f toNdc(Vector2fc pixels, int width, int height, Vector2f dest)`; `static Matrix4f apply(Matrix4f projection, float ndcX, float ndcY)` (in place: translation(ndcX, ndcY, 0) times projection; returns projection).

- [ ] **Step 1: Write the failing test**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class JitterTest {
    @Test
    void haltonStartsAsTheTextbookSays() {
        assertEquals(0.5f, Jitter.halton(1, 2), 1e-6f);
        assertEquals(0.25f, Jitter.halton(2, 2), 1e-6f);
        assertEquals(0.75f, Jitter.halton(3, 2), 1e-6f);
        assertEquals(1f / 3f, Jitter.halton(1, 3), 1e-6f);
        assertEquals(2f / 3f, Jitter.halton(2, 3), 1e-6f);
        assertEquals(1f / 9f, Jitter.halton(3, 3), 1e-6f);
    }

    @Test
    void offsetsStayInsideOnePixelAndRepeatEverySixteenFrames() {
        Vector2f a = new Vector2f();
        Vector2f b = new Vector2f();
        for (int frame = 0; frame < 64; frame++) {
            Jitter.offset(frame, a);
            assertTrue(a.x >= -0.5f && a.x < 0.5f && a.y >= -0.5f && a.y < 0.5f, frame + ": " + a);
            Jitter.offset(frame + Jitter.SAMPLES, b);
            assertEquals(a, b);
        }
        assertEquals(new Vector2f(0f, 1f / 3f - 0.5f), Jitter.offset(0, a));
    }

    @Test
    void offsetsCoverThePixelEvenly() {
        // Over one cycle the mean is near the pixel centre: no steady shift of the picture.
        Vector2f sum = new Vector2f();
        Vector2f o = new Vector2f();
        for (int frame = 0; frame < Jitter.SAMPLES; frame++) {
            sum.add(Jitter.offset(frame, o));
        }
        assertEquals(0f, sum.x / Jitter.SAMPLES, 0.05f);
        assertEquals(0f, sum.y / Jitter.SAMPLES, 0.05f);
    }

    @Test
    void pixelsBecomeNormalisedDeviceUnits() {
        assertEquals(new Vector2f(0.5f / 960f * 2f, -0.25f / 540f * 2f),
            Jitter.toNdc(new Vector2f(0.5f, -0.25f), 960, 540, new Vector2f()));
    }

    @Test
    void applyMovesEveryPointByTheOffsetAfterTheDivide() {
        Matrix4f projection = new Matrix4f().setPerspective(1.2f, 16f / 9f, 0.05f, 256f, false);
        Matrix4f jittered = Jitter.apply(new Matrix4f(projection), 0.01f, -0.02f);
        for (Vector4f p : new Vector4f[] {new Vector4f(1, 2, -5, 1), new Vector4f(-30, 4, -120, 1)}) {
            Vector4f a = projection.transform(new Vector4f(p));
            Vector4f b = jittered.transform(new Vector4f(p));
            assertEquals(a.x / a.w + 0.01f, b.x / b.w, 1e-5f);
            assertEquals(a.y / a.w - 0.02f, b.y / b.w, 1e-5f);
            assertEquals(a.z / a.w, b.z / b.w, 1e-6f);
        }
    }
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"; ./gradlew :core:test --tests '*JitterTest*'`
Expected: compilation FAIL, `cannot find symbol: Jitter`.

- [ ] **Step 3: Write `Jitter`**

```java
package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector2fc;

/**
 * The sub-pixel offsets TAAU draws the level with: Halton(2,3) over SAMPLES frames, in render pixels around the pixel
 * centre. Applied to a projection as a translation after it, so every point moves by the same amount on screen.
 */
public final class Jitter {
    public static final int SAMPLES = 16;

    private Jitter() {}

    /** The radical inverse of index in base: 1 -> 1/base, 2 -> 2/base, and so on. index starts at 1. */
    public static float halton(int index, int base) {
        float f = 1f;
        float r = 0f;
        int i = index;
        while (i > 0) {
            f /= base;
            r += f * (i % base);
            i /= base;
        }
        return r;
    }

    /** This frame's offset in render pixels, each component in [-0.5, 0.5). */
    public static Vector2f offset(int frame, Vector2f dest) {
        int index = Math.floorMod(frame, SAMPLES) + 1;
        return dest.set(halton(index, 2) - 0.5f, halton(index, 3) - 0.5f);
    }

    /** An offset in render pixels as normalised device units: two units span the picture. */
    public static Vector2f toNdc(Vector2fc pixels, int width, int height, Vector2f dest) {
        return dest.set(2f * pixels.x() / width, 2f * pixels.y() / height);
    }

    /** Moves what projection draws by (ndcX, ndcY) after the perspective divide; changes and returns projection. */
    public static Matrix4f apply(Matrix4f projection, float ndcX, float ndcY) {
        return new Matrix4f().translation(ndcX, ndcY, 0f).mul(projection, projection);
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*JitterTest*'`
Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git branch --show-current   # s2c-taau
git add core/src/main/java/dev/afterglow/core/Jitter.java core/src/test/java/dev/afterglow/core/JitterTest.java
git commit -m "Add the jitter sequence TAAU draws the level with"
```

---

### Task 2: The jitter in the frame state, the uniform and the macro

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/FrameState.java` (two components before `GameValues game`)
- Modify: `core/src/main/java/dev/afterglow/core/FrameStates.java` (`compute` overload)
- Modify: `core/src/main/java/dev/afterglow/core/UniformLayout.java` (`VEC2`, `afterglowJitter`, `writeViewSize`)
- Modify: `core/src/main/java/dev/afterglow/core/PackCompiler.java:117` (`AFTERGLOW_TAAU`)
- Test: `core/src/test/java/dev/afterglow/core/FrameStatesTest.java`, `UniformLayoutTest.java`, create `TaauMacroTest.java`

**Interfaces:**
- Consumes: `Jitter.toNdc`, `Jitter.apply` (Task 1).
- Produces: `FrameState.afterglowJitter()` (`Vector2fc`, render pixels) and `FrameState.afterglowUnjitteredProjection()` (`Matrix4fc`, legacy convention); `FrameStates.compute(FrameInputs in, FrameState previous, Vector2fc jitterPixels)` (the two-argument `compute` passes `(0, 0)`); `gbufferProjection` is jittered, `gbufferProjectionInverse` its inverse, `gbufferPreviousProjection` the previous frame's jittered one (as in Iris); uniform `afterglowJitter` (vec2); `UniformLayout.writeViewSize(ByteBuffer buffer, float width, float height)` (overwrites `viewWidth`, `viewHeight`, `aspectRatio`); `#define AFTERGLOW_TAAU` in every program of a pack whose `nativePasses().taau()` is true.

- [ ] **Step 1: Write the failing tests**

Add to `FrameStatesTest` (the class already has `inputs(Vector3f camera, int frame)` building 1920x1080 inputs, and `assertMatrixEquals`):

```java
    @Test
    void theJitterMovesTheProjectionAndIsKeptUnjitteredBeside() {
        FrameState plain = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        FrameState jittered = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null, new org.joml.Vector2f(0.25f, -0.5f));
        assertEquals(new org.joml.Vector2f(0.25f, -0.5f), jittered.afterglowJitter());
        assertMatrixEquals(new Matrix4f(plain.gbufferProjection()), new Matrix4f(jittered.afterglowUnjitteredProjection()));
        Matrix4f expected = Jitter.apply(new Matrix4f(plain.gbufferProjection()), 0.5f / 1920f, -1f / 1080f);
        assertMatrixEquals(expected, new Matrix4f(jittered.gbufferProjection()));
        assertMatrixEquals(expected.invert(new Matrix4f()), new Matrix4f(jittered.gbufferProjectionInverse()));
        assertEquals(plain.near(), jittered.near(), 1e-6f);
    }

    @Test
    void withoutJitterBothProjectionsAreTheSame() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        assertEquals(new org.joml.Vector2f(), s.afterglowJitter());
        assertMatrixEquals(new Matrix4f(s.gbufferProjection()), new Matrix4f(s.afterglowUnjitteredProjection()));
    }

    @Test
    void thePreviousProjectionIsLastFramesJitteredOne() {
        FrameState first = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null, new org.joml.Vector2f(0.25f, 0.25f));
        FrameState second = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 8), first, new org.joml.Vector2f(-0.25f, 0.1f));
        assertMatrixEquals(new Matrix4f(first.gbufferProjection()), new Matrix4f(second.gbufferPreviousProjection()));
    }
```

In `UniformLayoutTest`, both `new FrameState(...)` calls end with `..., 1f, 0f, 1f, 0f, m, m,` then `new GameValues(...)`. Insert `new Vector2f(0.25f, -0.5f), m,` before `new GameValues(` in both. Then add:

```java
    @Test
    void theJitterIsAVec2() {
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(sample(), buf);
        int at = l.offsetOf("afterglowJitter");
        assertEquals(0, at % 8, "std140 aligns a vec2 to 8 bytes");
        assertEquals(0.25f, buf.getFloat(at));
        assertEquals(-0.5f, buf.getFloat(at + 4));
        assertTrue(l.glslBlock().contains("vec2 "), l.glslBlock());
    }

    @Test
    void writeViewSizeChangesOnlyTheSize() {
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(sample(), buf);
        float near = buf.getFloat(l.offsetOf("near"));
        l.writeViewSize(buf, 3840f, 1600f);
        assertEquals(3840f, buf.getFloat(l.offsetOf("viewWidth")));
        assertEquals(1600f, buf.getFloat(l.offsetOf("viewHeight")));
        assertEquals(3840f / 1600f, buf.getFloat(l.offsetOf("aspectRatio")), 1e-6f);
        assertEquals(near, buf.getFloat(l.offsetOf("near")));
    }
```

Create `core/src/test/java/dev/afterglow/core/TaauMacroTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TaauMacroTest {
    static final String COMPOSITE = "#version 120\nuniform sampler2D colortex0;\nuniform vec2 afterglowJitter;\n"
        + "varying vec2 texcoord;\n/* DRAWBUFFERS:0 */\n"
        + "void main() { gl_FragData[0] = texture2D(colortex0, texcoord + afterglowJitter * 0.0); }\n";

    static PackCompiler.CompiledPack compile(Path dir, String properties) throws Exception {
        Files.createDirectories(dir.resolve("shaders"));
        Files.writeString(dir.resolve("shaders/composite.fsh"), COMPOSITE);
        Files.writeString(dir.resolve("shaders/shaders.properties"), properties);
        try (PackFiles files = PackFiles.open(dir); ShadercValidator validator = new ShadercValidator()) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator);
        }
    }

    @Test
    void aPackThatAsksGetsTheMacroAndTheUniform(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack compiled = compile(tmp, "afterglow.pass.taau=true\n");
        assertTrue(compiled.programs().get(0).fragmentSource().contains("#define AFTERGLOW_TAAU"));
        assertTrue(compiled.programs().get(0).usesUniformBlock());
        assertFalse(compiled.unknownUniforms().contains("afterglowJitter"));
    }

    @Test
    void aPackThatDoesNotAskGetsNoMacro(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack compiled = compile(tmp, "");
        assertFalse(compiled.programs().get(0).fragmentSource().contains("AFTERGLOW_TAAU"));
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*FrameStatesTest*' --tests '*UniformLayoutTest*' --tests '*TaauMacroTest*'`
Expected: compilation FAIL (`afterglowJitter`, `afterglowUnjitteredProjection`, the three-argument `compute`, `writeViewSize` not found).

- [ ] **Step 3: `FrameState`**

In the record header, change the last line

```java
    Matrix4fc afterglowViewBob, Matrix4fc afterglowViewBobInverse, GameValues game) {
```

to

```java
    Matrix4fc afterglowViewBob, Matrix4fc afterglowViewBobInverse,
    Vector2fc afterglowJitter, Matrix4fc afterglowUnjitteredProjection, GameValues game) {
```

and add to the record's comment: `afterglowJitter is TAAU's offset this frame in render pixels; gbufferProjection includes it and afterglowUnjitteredProjection does not.`

- [ ] **Step 4: `FrameStates`**

Replace

```java
    public static FrameState compute(FrameInputs in, FrameState previous) {
        DepthConvention convention = DepthConvention.detect(in.vanillaProjection(), in.zZeroToOne());
        Matrix4f projection = convention.toLegacyProjection(in.vanillaProjection(), new Matrix4f());
```

with

```java
    public static FrameState compute(FrameInputs in, FrameState previous) {
        return compute(in, previous, new Vector2f());
    }

    /** jitterPixels is TAAU's offset this frame in render pixels (zero without TAAU); the projection includes it. */
    public static FrameState compute(FrameInputs in, FrameState previous, Vector2fc jitterPixels) {
        DepthConvention convention = DepthConvention.detect(in.vanillaProjection(), in.zZeroToOne());
        Matrix4f unjittered = convention.toLegacyProjection(in.vanillaProjection(), new Matrix4f());
        Vector2f ndc = Jitter.toNdc(jitterPixels, Math.max(1, in.width()), Math.max(1, in.height()), new Vector2f());
        Matrix4f projection = Jitter.apply(new Matrix4f(unjittered), ndc.x, ndc.y);
```

and in the `new FrameState(` call change the last line

```java
            viewBob, viewBob.invert(new Matrix4f()), in.game());
```

to

```java
            viewBob, viewBob.invert(new Matrix4f()), new Vector2f(jitterPixels), unjittered, in.game());
```

Add `import org.joml.Vector2fc;` (and `org.joml.Vector2f` if missing). `near` is computed from `projection.m32() / (projection.m22() - 1f)`, which the jitter does not touch.

- [ ] **Step 5: `UniformLayout`**

In `enum Type` add `VEC2("vec2", 8, 8),` after `INT(...)`. After `add("afterglowViewBobInverse", ...)` add:

```java
        add("afterglowJitter", Type.VEC2, FrameState::afterglowJitter);
```

In `write`, add the case:

```java
                case VEC2 -> {
                    org.joml.Vector2fc v = (org.joml.Vector2fc) value;
                    buffer.putFloat(f.offset(), v.x());
                    buffer.putFloat(f.offset() + 4, v.y());
                }
```

and after `write` add:

```java
    /** Overwrites viewWidth, viewHeight and aspectRatio in a block write() filled: for a program drawn at another size. */
    public void writeViewSize(ByteBuffer buffer, float width, float height) {
        buffer.putFloat(offsetOf("viewWidth"), width);
        buffer.putFloat(offsetOf("viewHeight"), height);
        buffer.putFloat(offsetOf("aspectRatio"), width / height);
    }
```

If the custom-uniform reader's `switch (field.type())` (around line 185) does not compile with the new constant, add `case VEC2: return index < 0 || index > 1 ? null : state -> ((org.joml.Vector2fc) field.value().apply(state)).get(index);` (with `get(int)` available on `Vector2fc`).

- [ ] **Step 6: `PackCompiler`**

Change line 117

```java
        String macros = macroDefines(pack.macros()) + pack.entityIds().defines() + (shadowSettings.hardwareFiltering() ? "#define AFTERGLOW_SHADOW_LINEAR\n" : "");
```

to

```java
        String macros = macroDefines(pack.macros()) + pack.entityIds().defines()
            + (shadowSettings.hardwareFiltering() ? "#define AFTERGLOW_SHADOW_LINEAR\n" : "")
            + (pack.nativePasses().taau() ? "#define AFTERGLOW_TAAU\n" : "");
```

- [ ] **Step 7: Run the tests**

Run: `./gradlew :core:test --tests '*FrameStatesTest*' --tests '*UniformLayoutTest*' --tests '*TaauMacroTest*'`
Expected: PASS. Then the whole core suite: `./gradlew :core:test` → BUILD SUCCESSFUL. `./gradlew build` must also compile the mod (`PassRunner` calls the two-argument `compute`; it still exists).

- [ ] **Step 8: Commit**

```bash
git branch --show-current   # s2c-taau
git add core/src/main/java/dev/afterglow/core core/src/test/java/dev/afterglow/core
git commit -m "Carry TAAU's jitter in the frame state, the projection and the afterglowJitter uniform"
```

---

### Task 3: The TAAU shaders, reprojection and reset rule

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/TaauShader.java`
- Create: `core/src/main/java/dev/afterglow/core/TaauHistory.java`
- Test: `core/src/test/java/dev/afterglow/core/TaauShaderTest.java`, `core/src/test/java/dev/afterglow/core/TaauHistoryTest.java`

**Interfaces:**
- Consumes: `FrameState.afterglowUnjitteredProjection()`, `gbufferProjectionInverse()`, `gbufferModelView()`, `gbufferModelViewInverse()`, `cameraPosition()`, `afterglowJitter()`, `viewWidth()`, `viewHeight()` (Task 2); `FrameStates.compute(in, previous, jitter)`.
- Produces:
  - `TaauShader.RESOLVE_FRAGMENT` (samplers `CurrentSampler`, `DepthSampler`, `HandDepthSampler`, `HistorySampler`; block `TaauConfig`; output RGBA: colour and view depth) and `TaauShader.SHARPEN_FRAGMENT` (sampler `ResolvedSampler`; block `TaauConfig`); `TaauShader.CONFIG_BLOCK = "TaauConfig"`; `TaauShader.CONFIG_SIZE = 192`.
  - `static Matrix4f TaauShader.reprojection(FrameState current, FrameState previous)`: legacy NDC of this frame's jittered picture to the previous frame's unjittered clip space.
  - `static void TaauShader.writeConfig(ByteBuffer buffer, Matrix4fc reprojection, FrameState current, int outputWidth, int outputHeight, float historyWeight, float sharpness)`.
  - `record TaauHistory.Frame(int frame, int outputWidth, int outputHeight, int renderWidth, int renderHeight, String dimension, float x, float y, float z)`; `static boolean TaauHistory.resets(Frame previous, Frame now)`; `static final float TaauHistory.WEIGHT = 0.9f`; `static final float TaauHistory.JUMP = 16f`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/TaauHistoryTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TaauHistoryTest {
    static TaauHistory.Frame at(int frame, float x) {
        return new TaauHistory.Frame(frame, 1920, 1080, 960, 540, "minecraft:overworld", x, 64f, 0f);
    }

    @Test
    void consecutiveFramesInOnePlaceKeepTheHistory() {
        assertFalse(TaauHistory.resets(at(10, 0f), at(11, 0.3f)));
    }

    @Test
    void theFirstFrameAndAMissedFrameReset() {
        assertTrue(TaauHistory.resets(null, at(11, 0f)));
        assertTrue(TaauHistory.resets(at(10, 0f), at(12, 0f)));
    }

    @Test
    void aJumpOfMoreThanSixteenBlocksResets() {
        assertFalse(TaauHistory.resets(at(10, 0f), at(11, 16f)));
        assertTrue(TaauHistory.resets(at(10, 0f), at(11, 16.5f)));
    }

    @Test
    void aNewSizeScaleOrDimensionResets() {
        TaauHistory.Frame before = at(10, 0f);
        assertTrue(TaauHistory.resets(before, new TaauHistory.Frame(11, 1280, 720, 960, 540, "minecraft:overworld", 0f, 64f, 0f)));
        assertTrue(TaauHistory.resets(before, new TaauHistory.Frame(11, 1920, 1080, 1280, 720, "minecraft:overworld", 0f, 64f, 0f)));
        assertTrue(TaauHistory.resets(before, new TaauHistory.Frame(11, 1920, 1080, 960, 540, "minecraft:the_nether", 0f, 64f, 0f)));
    }
}
```

`core/src/test/java/dev/afterglow/core/TaauShaderTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Optional;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class TaauShaderTest {
    static FrameState frame(Vector3f camera, Matrix4f rotation, int counter, FrameState previous, Vector2f jitter) {
        Matrix4f vanilla = new Matrix4f().setPerspective((float) Math.toRadians(70), 16f / 9f, 256f, 0.05f, true);
        FrameInputs in = new FrameInputs(1920, 1080, vanilla, true, rotation, camera, 256f, 6000L, 0f, 0,
            counter, 0.016f, counter * 0.016f, 0f, 256f, null, 15 * 16, 15 * 16, 1f, 192f, ShadowSettings.DEFAULT, new Matrix4f());
        return FrameStates.compute(in, previous, jitter);
    }

    /** A world point as this frame's jittered legacy NDC. */
    static Vector4f ndc(FrameState s, Vector3f world) {
        Vector4f p = new Vector4f(world.x - s.cameraPosition().x(), world.y - s.cameraPosition().y(), world.z - s.cameraPosition().z(), 1f);
        s.gbufferModelView().transform(p);
        s.gbufferProjection().transform(p);
        return new Vector4f(p.x / p.w, p.y / p.w, p.z / p.w, 1f);
    }

    /** The same point as the previous frame's unjittered NDC. */
    static Vector4f previousNdc(FrameState s, Vector3f world) {
        Vector4f p = new Vector4f(world.x - s.cameraPosition().x(), world.y - s.cameraPosition().y(), world.z - s.cameraPosition().z(), 1f);
        s.gbufferModelView().transform(p);
        s.afterglowUnjitteredProjection().transform(p);
        return new Vector4f(p.x / p.w, p.y / p.w, p.z / p.w, p.w);
    }

    static void assertReprojects(FrameState previous, FrameState current, Vector3f world) {
        Vector4f clip = TaauShader.reprojection(current, previous).transform(ndc(current, world));
        Vector4f expected = previousNdc(previous, world);
        assertEquals(expected.x, clip.x / clip.w, 1e-3f);
        assertEquals(expected.y, clip.y / clip.w, 1e-3f);
        assertEquals(expected.w, clip.w, 1e-2f * expected.w, "w is the previous view depth");
    }

    @Test
    void aStillCameraFindsTheSamePointUnderADifferentJitter() {
        FrameState a = frame(new Vector3f(10, 70, -5), new Matrix4f(), 1, null, new Vector2f(0.3f, -0.2f));
        FrameState b = frame(new Vector3f(10, 70, -5), new Matrix4f(), 2, a, new Vector2f(-0.4f, 0.1f));
        assertReprojects(a, b, new Vector3f(12, 71, -20));
        assertReprojects(a, b, new Vector3f(-30, 60, -90));
    }

    @Test
    void aMovingAndTurningCameraFindsWhereThePointWas() {
        FrameState a = frame(new Vector3f(10, 70, -5), new Matrix4f().rotateY(0.2f), 1, null, new Vector2f(0.3f, -0.2f));
        FrameState b = frame(new Vector3f(10.4f, 70.1f, -5.6f), new Matrix4f().rotateY(0.23f).rotateX(0.05f), 2, a, new Vector2f(-0.4f, 0.1f));
        assertReprojects(a, b, new Vector3f(5, 72, -25));
        assertReprojects(a, b, new Vector3f(20, 66, -60));
    }

    @Test
    void theConfigHasTheLayoutTheShaderDeclares() {
        FrameState a = frame(new Vector3f(), new Matrix4f(), 1, null, new Vector2f());
        FrameState b = frame(new Vector3f(), new Matrix4f(), 2, a, new Vector2f(0.5f, -0.25f));
        ByteBuffer buf = ByteBuffer.allocate(TaauShader.CONFIG_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        Matrix4f r = TaauShader.reprojection(b, a);
        TaauShader.writeConfig(buf, r, b, 3840, 2160, 0.9f, 0.25f);
        assertEquals(r.m00(), buf.getFloat(0));
        assertEquals(b.gbufferProjectionInverse().m00(), buf.getFloat(64));
        assertEquals(0.5f / 1920f, buf.getFloat(128), 1e-9f);     // jitter in UV
        assertEquals(-0.25f / 1080f, buf.getFloat(132), 1e-9f);
        assertEquals(1920f, buf.getFloat(144));
        assertEquals(1f / 1080f, buf.getFloat(156), 1e-9f);
        assertEquals(3840f, buf.getFloat(160));
        assertEquals(1f / 2160f, buf.getFloat(172), 1e-9f);
        assertEquals(0.9f, buf.getFloat(176));
        assertEquals(0.25f, buf.getFloat(180));
    }

    @Test
    void bothStagesCompile() {
        try (ShadercValidator validator = new ShadercValidator()) {
            assertEquals(Optional.empty(), validator.validate(TaauShader.RESOLVE_FRAGMENT, Stage.FRAGMENT, "taau resolve"));
            assertEquals(Optional.empty(), validator.validate(TaauShader.SHARPEN_FRAGMENT, Stage.FRAGMENT, "taau sharpen"));
        }
    }
}
```

The `FrameInputs` constructor used is the 22-argument one without `GameValues` (see `FrameInputs.java:21`); check the argument order against it before running and adjust the call if it differs.

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*TaauShaderTest*' --tests '*TaauHistoryTest*'`
Expected: compilation FAIL, `cannot find symbol: TaauShader`, `TaauHistory`.

- [ ] **Step 3: `TaauHistory`**

```java
package dev.afterglow.core;

/**
 * When TAAU's history no longer shows what is on screen: then the next frame is drawn from the current picture alone.
 * frame is the frame counter, which goes up by one for each frame Afterglow draws; a gap means a frame was not resolved.
 */
public final class TaauHistory {
    /** How much of each pixel comes from the history while it is valid. */
    public static final float WEIGHT = 0.9f;
    /** A camera move longer than this in one frame is a teleport, not motion. */
    public static final float JUMP = 16f;

    private TaauHistory() {}

    public record Frame(int frame, int outputWidth, int outputHeight, int renderWidth, int renderHeight, String dimension,
                        float x, float y, float z) {}

    public static boolean resets(Frame previous, Frame now) {
        if (previous == null || now.frame() != previous.frame() + 1) {
            return true;
        }
        if (now.outputWidth() != previous.outputWidth() || now.outputHeight() != previous.outputHeight()
                || now.renderWidth() != previous.renderWidth() || now.renderHeight() != previous.renderHeight()
                || !now.dimension().equals(previous.dimension())) {
            return true;
        }
        float dx = now.x() - previous.x();
        float dy = now.y() - previous.y();
        float dz = now.z() - previous.z();
        return dx * dx + dy * dy + dz * dz > JUMP * JUMP;
    }
}
```

- [ ] **Step 4: `TaauShader`**

```java
package dev.afterglow.core;

import java.nio.ByteBuffer;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Afterglow's temporal anti-aliasing and upscaling, as two full-screen fragment stages drawn at the window's size.
 * The resolve finds each output pixel's point in this frame's jittered picture, reprojects it by camera motion into
 * last frame's result, clips that history to the colour range around the point (in YCoCg), and blends; the result's
 * alpha holds the point's view depth, which the next frame compares to catch disocclusion. The sharpen is a
 * contrast-adaptive sharpen after AMD FidelityFX CAS (MIT licence), done on colour mapped by c / (1 + c) so it works
 * on HDR values. Both read TaauConfig, which writeConfig fills.
 */
public final class TaauShader {
    public static final String CONFIG_BLOCK = "TaauConfig";
    public static final int CONFIG_SIZE = 192;

    private TaauShader() {}

    private static final String CONFIG = """
        layout(std140) uniform TaauConfig {
            mat4 Reproject;
            mat4 ProjectionInverse;
            vec4 Jitter;
            vec4 RenderSize;
            vec4 OutputSize;
            vec4 Params;
        };
        """;

    public static final String RESOLVE_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D CurrentSampler;
        uniform sampler2D DepthSampler;
        uniform sampler2D HandDepthSampler;
        uniform sampler2D HistorySampler;
        """ + CONFIG + """
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;

        vec3 toYCoCg(vec3 c) {
            return vec3(0.25 * c.r + 0.5 * c.g + 0.25 * c.b, 0.5 * c.r - 0.5 * c.b, -0.25 * c.r + 0.5 * c.g - 0.25 * c.b);
        }

        vec3 fromYCoCg(vec3 c) {
            return vec3(c.x + c.y - c.z, c.x + c.z, c.x - c.y - c.z);
        }

        void main() {
            // This output pixel's point in the jittered picture.
            vec2 uv = texCoord + Jitter.xy;
            float depth = texture(DepthSampler, uv).r;
            // The hand is drawn without jitter and has no history: it is taken as drawn.
            bool hand = abs(texture(HandDepthSampler, texCoord).r - texture(DepthSampler, texCoord).r) > 0.000001;
            if (hand) {
                fragColor = vec4(texture(CurrentSampler, texCoord).rgb, 0.0);
                return;
            }
            vec3 current = texture(CurrentSampler, uv).rgb;
            vec4 ndc = vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
            vec4 view = ProjectionInverse * ndc;
            float viewDepth = -view.z / view.w;

            vec4 previous = Reproject * ndc;
            float weight = Params.x;
            vec2 historyUv = vec2(-1.0);
            if (previous.w > 0.0) {
                historyUv = previous.xy / previous.w * 0.5 + 0.5;
            }
            if (any(lessThan(historyUv, vec2(0.0))) || any(greaterThan(historyUv, vec2(1.0)))) {
                weight = 0.0;
            }
            vec4 history = texture(HistorySampler, clamp(historyUv, 0.0, 1.0));
            if (abs(history.a - previous.w) > 0.05 * previous.w + 0.1) {
                weight = 0.0;
            }

            vec3 m1 = vec3(0.0);
            vec3 m2 = vec3(0.0);
            for (int y = -1; y <= 1; y++) {
                for (int x = -1; x <= 1; x++) {
                    vec3 c = toYCoCg(texture(CurrentSampler, uv + vec2(x, y) * RenderSize.zw).rgb);
                    m1 += c;
                    m2 += c * c;
                }
            }
            vec3 mean = m1 / 9.0;
            vec3 sigma = sqrt(max(m2 / 9.0 - mean * mean, vec3(0.0)));
            // Variance clipping: towards the mean until the history is inside mean +- sigma.
            vec3 h = toYCoCg(max(history.rgb, vec3(0.0)));
            vec3 d = h - mean;
            vec3 t = abs(d) / max(sigma, vec3(0.00001));
            float m = max(t.x, max(t.y, t.z));
            if (m > 1.0) {
                h = mean + d / m;
            }
            vec3 resolved = mix(toYCoCg(current), h, weight);
            fragColor = vec4(max(fromYCoCg(resolved), vec3(0.0)), viewDepth);
        }
        """;

    public static final String SHARPEN_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D ResolvedSampler;
        """ + CONFIG + """
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;

        vec3 tap(vec2 offset) {
            vec3 c = max(texture(ResolvedSampler, texCoord + offset * OutputSize.zw).rgb, vec3(0.0));
            return c / (1.0 + c);
        }

        void main() {
            vec3 c = tap(vec2(0.0));
            vec3 n = tap(vec2(0.0, -1.0));
            vec3 s = tap(vec2(0.0, 1.0));
            vec3 e = tap(vec2(1.0, 0.0));
            vec3 w = tap(vec2(-1.0, 0.0));
            vec3 mn = min(c, min(min(n, s), min(e, w)));
            vec3 mx = max(c, max(max(n, s), max(e, w)));
            vec3 amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, vec3(0.0001)), 0.0, 1.0));
            vec3 k = -amp / mix(8.0, 5.0, Params.y);
            vec3 t = clamp((c + (n + s + e + w) * k) / (1.0 + 4.0 * k), 0.0, 0.999);
            fragColor = vec4(t / (1.0 - t), 1.0);
        }
        """;

    /**
     * From this frame's jittered legacy NDC (x, y, depth * 2 - 1, 1) to the previous frame's unjittered clip space:
     * previous projection * previous view * (camera moved) * this view's inverse * this projection's inverse.
     */
    public static Matrix4f reprojection(FrameState current, FrameState previous) {
        float dx = current.cameraPosition().x() - previous.cameraPosition().x();
        float dy = current.cameraPosition().y() - previous.cameraPosition().y();
        float dz = current.cameraPosition().z() - previous.cameraPosition().z();
        return new Matrix4f(previous.afterglowUnjitteredProjection())
            .mul(previous.gbufferModelView())
            .translate(dx, dy, dz)
            .mul(current.gbufferModelViewInverse())
            .mul(current.gbufferProjectionInverse());
    }

    /** Fills TaauConfig with absolute puts. historyWeight is 0 when the history resets. */
    public static void writeConfig(ByteBuffer buffer, Matrix4fc reprojection, FrameState current, int outputWidth,
                                   int outputHeight, float historyWeight, float sharpness) {
        float[] m = new float[16];
        reprojection.get(m);
        for (int i = 0; i < 16; i++) {
            buffer.putFloat(i * 4, m[i]);
        }
        current.gbufferProjectionInverse().get(m);
        for (int i = 0; i < 16; i++) {
            buffer.putFloat(64 + i * 4, m[i]);
        }
        float w = current.viewWidth();
        float h = current.viewHeight();
        // The picture moves by half the NDC offset in UV, which is the offset in pixels over the size.
        buffer.putFloat(128, current.afterglowJitter().x() / w).putFloat(132, current.afterglowJitter().y() / h)
            .putFloat(136, 0f).putFloat(140, 0f);
        buffer.putFloat(144, w).putFloat(148, h).putFloat(152, 1f / w).putFloat(156, 1f / h);
        buffer.putFloat(160, outputWidth).putFloat(164, outputHeight).putFloat(168, 1f / outputWidth).putFloat(172, 1f / outputHeight);
        buffer.putFloat(176, historyWeight).putFloat(180, sharpness).putFloat(184, 0f).putFloat(188, 0f);
    }
}
```

- [ ] **Step 5: Run the tests**

Run: `./gradlew :core:test --tests '*TaauShaderTest*' --tests '*TaauHistoryTest*'`
Expected: PASS (8 tests). If `bothStagesCompile` fails, read the validator's message and fix the GLSL (keep the stage's inputs, outputs and block as written: `TaauPass` binds them by these names).

- [ ] **Step 6: Commit**

```bash
git branch --show-current   # s2c-taau
git add core/src/main/java/dev/afterglow/core/TaauShader.java core/src/main/java/dev/afterglow/core/TaauHistory.java core/src/test/java/dev/afterglow/core/TaauShaderTest.java core/src/test/java/dev/afterglow/core/TaauHistoryTest.java
git commit -m "Add the TAAU resolve and sharpen stages, the reprojection and the history reset rule"
```

---

### Task 4: The jitter reaches the game's level projection

**Files:**
- Create: `src/main/java/dev/afterglow/mod/TaauJitter.java`
- Modify: `src/main/java/dev/afterglow/mod/mixin/GameRendererMixin.java` (`afterglow$scaleLevel`, a new `@ModifyExpressionValue`)
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (`beginFrame`, `taauRunning`, `NO_TAAU`)
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (`taauActive`)

**Interfaces:**
- Consumes: `Jitter.offset`, `Jitter.toNdc`, `Jitter.apply` (Task 1); `FrameStates.compute(in, previous, jitter)` (Task 2).
- Produces: `TaauJitter.begin(boolean on, int renderWidth, int renderHeight)`, `TaauJitter.apply(Matrix4f)` (returns its argument), `TaauJitter.pixels()` (`Vector2fc`); `PassRunner.taauRunning()`; `PassRunner.NO_TAAU` (`-Dafterglow.noTaau=true`); `PackManager.taauActive()`; `-Dafterglow.jitterTest=DX,DY` (a constant offset in render pixels instead of the sequence, while TAAU is active).

- [ ] **Step 1: `TaauJitter`**

```java
package dev.afterglow.mod;

import dev.afterglow.core.Jitter;
import org.joml.Matrix4f;
import org.joml.Vector2f;
import org.joml.Vector2fc;

/**
 * This frame's TAAU offset: set at the start of the level, multiplied into the projection the game draws the level
 * with (see GameRendererMixin), and read by the frame state for the pack's matrices. Zero without TAAU.
 * -Dafterglow.jitterTest=DX,DY uses that constant offset in render pixels instead of the sequence: with TAAU's pass
 * off the whole level moves by it; with the pass on the picture must not move.
 */
public final class TaauJitter {
    private static final float[] TEST = parse(System.getProperty("afterglow.jitterTest"));
    private static final Vector2f PIXELS = new Vector2f();
    private static final Vector2f NDC = new Vector2f();
    private static int index;

    private TaauJitter() {}

    private static float[] parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String[] parts = text.split(",");
        return new float[] {Float.parseFloat(parts[0].strip()), parts.length > 1 ? Float.parseFloat(parts[1].strip()) : 0f};
    }

    public static void begin(boolean on, int renderWidth, int renderHeight) {
        if (!on || renderWidth <= 0 || renderHeight <= 0) {
            PIXELS.zero();
            NDC.zero();
            return;
        }
        if (TEST != null) {
            PIXELS.set(TEST[0], TEST[1]);
        } else {
            Jitter.offset(index++, PIXELS);
        }
        Jitter.toNdc(PIXELS, renderWidth, renderHeight, NDC);
    }

    /** The level's projection with this frame's offset; the same matrix, changed in place. */
    public static Matrix4f apply(Matrix4f projection) {
        return NDC.x == 0f && NDC.y == 0f ? projection : Jitter.apply(projection, NDC.x, NDC.y);
    }

    public static Vector2fc pixels() {
        return PIXELS;
    }
}
```

- [ ] **Step 2: The mixin**

In `GameRendererMixin.afterglow$scaleLevel`, after `RenderScale.begin(...)` add:

```java
        com.mojang.blaze3d.pipeline.RenderTarget drawn = dev.afterglow.mod.RenderScale.active()
            ? dev.afterglow.mod.RenderScale.target() : ((GameRenderer) (Object) this).mainRenderTarget();
        dev.afterglow.mod.TaauJitter.begin(packs != null && packs.taauActive(), drawn.width, drawn.height);
```

(`mainRenderTarget()` returns the scaled target while scaled, because of `afterglow$scaledTarget`; the explicit choice keeps the intent readable.) Then add a new injector:

```java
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
```

The game's `renderLevel` bytecode (26.3) does `new Matrix4f(camera.projectionMatrix)`, `.mul(bobPose)` (the first `Matrix4f.mul(Matrix4fc)` in the method), then nausea rotations that multiply on the right, then `levelProjectionMatrixBuffer.getBuffer(matrix)`, which Sodium wraps to keep a copy. A translation multiplied on the left stays outermost through the later right-hand rotations.

- [ ] **Step 3: The frame state and the switches**

In `PassRunner`:
- after `NO_COMPOSITES`, add `/** -Dafterglow.noTaau=true: a pack's TAAU request only scales the level, as before S2.4. */ static final boolean NO_TAAU = Boolean.getBoolean("afterglow.noTaau");`
- add

```java
    /** Whether this pack's TAAU runs: it asked, and it was not switched off. Task 5 makes this "the pass exists". */
    boolean taauRunning() {
        return pack.nativePasses().taau() && !NO_TAAU;
    }
```

- in `beginFrame`, change `FrameState state = FrameStates.compute(readInputs(camera, device.getDeviceInfo().isZZeroToOne()), previousState);` to

```java
        FrameState state = FrameStates.compute(readInputs(camera, device.getDeviceInfo().isZZeroToOne()), previousState,
            TaauJitter.pixels());
```

In `PackManager`, beside `renderScale()`:

```java
    /** Whether TAAU runs this frame: the level is then drawn with its jitter. */
    public boolean taauActive() {
        return runner != null && on() && loadedCompiled != null && dev.afterglow.mod.vulkan.VulkanExtras.device() != null
            && runner.taauRunning();
    }
```

- [ ] **Step 4: Build**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 5: Probe: does everything in the level move with the jitter?**

Write `.superpowers/sdd/shiftcmp.py` (git-ignored helper) with the Write tool:

```python
import sys
from PIL import Image, ImageChops, ImageStat
# shiftcmp.py A B: mean absolute difference of B shifted by (dx, dy) against A, over the overlap, for small offsets.
a = Image.open(sys.argv[1]).convert('L'); b = Image.open(sys.argv[2]).convert('L')
w, h = a.size
best = None
for dy in range(-16, 17, 4):
    for dx in range(-16, 17, 4):
        box_a = (max(0, dx), max(0, dy), w + min(0, dx), h + min(0, dy))
        box_b = (max(0, -dx), max(0, -dy), w + min(0, -dx), h + min(0, -dy))
        d = ImageStat.Stat(ImageChops.difference(a.crop(box_a), b.crop(box_b))).mean[0]
        print(f"dx={dx:+d} dy={dy:+d} diff={d:.2f}")
        best = min(best or (d, dx, dy), (d, dx, dy))
print("best", best)
```

Then, with Sodium in `run/mods` (as it is), the built-in pack at scale 1.0 and `-Dafterglow.noTaau=false`, take a picture with no jitter and one with a constant jitter of 8 render pixels right and 8 up in NDC:

```bash
T="tp @s -55.5 65 -88.5 130 15;time set noon"
X='"builtinOptions": {"AUTO_EXPOSURE":"false"}'
EXTRA="$X" bash .superpowers/sdd/shot.sh jit0 vulkan "afterglow:default" '' '' "-Dafterglow.jitterTest=0,0 -Dafterglow.screenshotCommand='$T'"
EXTRA="$X" bash .superpowers/sdd/shot.sh jit8 vulkan "afterglow:default" '' '' "-Dafterglow.jitterTest=8,8 -Dafterglow.screenshotCommand='$T'"
python .superpowers/sdd/shiftcmp.py run/screenshots/afterglow-auto-jit0.png run/screenshots/afterglow-auto-jit8.png | tail -1
```

Expected: `best` at `dx=+8` or `-8` and `dy=+8` or `-8` with a diff well below the `dx=+0 dy=+0` line. Write the direction found into the ledger as `Task 4: +x NDC moves the picture <right|left>, +y NDC moves it <up|down> (picture rows)`. Look at both pictures: the hand must NOT have moved (it has its own projection); terrain, water, the sky, clouds, particles and the hotbar-free scene must have moved together, and shadows must sit under their casters in both (the pack's `gbufferProjection` has the same offset). Anything that did not move is a finding: name it in the ledger; if it is Sodium's terrain, find Sodium's matrix (`GameRendererStorage.sodium$getProjectionMatrix`, captured in Sodium's `GameRendererMixin` around `ProjectionMatrixBuffer.getBuffer`) and fix the injection point before going on.

Then the same pair without Sodium (`mkdir -p run/mods-off; mv run/mods/*.jar run/mods-off/` with the game closed — run4.sh's kill line first — and back afterwards), and one picture of BSL with `-Dafterglow.jitterTest=8,8` against one without: BSL does not ask for TAAU, so its two pictures must match at `dx=+0 dy=+0`.

- [ ] **Step 6: Commit**

```bash
git branch --show-current   # s2c-taau
git add src/main/java/dev/afterglow/mod
git commit -m "Draw the level with TAAU's jitter when the pack asks for TAAU"
```

---

### Task 5: The TAAU pass

**Files:**
- Create: `src/main/java/dev/afterglow/mod/TaauPass.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (`SCREEN_VERTEX` visibility, fields, `init`, `beginFrame`, `run`, `runStage`, `drawProgram`, `bindSamplers`, `close`, `taauRunning`, `taauFailure`)
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (`renderScale`, `endOfLevel`)

**Interfaces:**
- Consumes: `TaauShader.*`, `TaauHistory.*` (Task 3); `FrameState` (Task 2); `TaauJitter` (Task 4).
- Produces: `final class TaauPass implements AutoCloseable` with `TaauPass(GpuDevice device, Pipelines pipelines) throws PackException`, `interface Pipelines { CompiledRenderPipeline build(String name, String fragment, List<String> samplers, List<String> blocks, GpuFormat target) throws PackException; }`, `void resolve(CommandEncoder encoder, GpuTextureView current, GpuTextureView depth, GpuTextureView depthWithHand, FrameState state, FrameState previous, String dimension, int outputWidth, int outputHeight, float sharpness, boolean mipmapped)`, `GpuTextureView output()`, `boolean outputMipmapped()`, `void close()`. `PassRunner.taauFailure()` and `PassRunner.takeNewTaauFailure()` (each new failure once).

- [ ] **Step 1: `TaauPass`**

```java
package dev.afterglow.mod;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuDevice;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.core.FrameState;
import dev.afterglow.core.PackException;
import dev.afterglow.core.TaauHistory;
import dev.afterglow.core.TaauShader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.system.MemoryStack;

/**
 * TAAU's textures and draws: the resolve into one of two window-sized RGBA16F histories (reading the other), then the
 * sharpen into the output that final reads as colortex0, with mipmaps when final reads a level of colortex0.
 */
final class TaauPass implements AutoCloseable {
    interface Pipelines {
        CompiledRenderPipeline build(String name, String fragment, List<String> samplers, List<String> blocks,
                                     GpuFormat target) throws PackException;
    }

    private static final int USAGE = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
        | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
    private static final Vector4f ZERO = new Vector4f();

    private final GpuDevice device;
    private final CompiledRenderPipeline resolve;
    private final CompiledRenderPipeline sharpen;
    private final CompiledRenderPipeline mip;
    private final GpuBuffer config;
    private final GpuTexture[] history = new GpuTexture[2];
    private final GpuTextureView[] historyView = new GpuTextureView[2];
    private GpuTexture output;
    private GpuTextureView outputView;
    private GpuTextureView[] outputLevels;
    private int width;
    private int height;
    private boolean mipmapped;
    /** The history this frame writes; the other one holds last frame's. */
    private int written;
    private TaauHistory.Frame last;

    TaauPass(GpuDevice device, Pipelines pipelines) throws PackException {
        this.device = device;
        List<String> block = List.of(TaauShader.CONFIG_BLOCK);
        resolve = pipelines.build("internal/taau_resolve", TaauShader.RESOLVE_FRAGMENT,
            List.of("CurrentSampler", "DepthSampler", "HandDepthSampler", "HistorySampler"), block, GpuFormat.RGBA16_FLOAT);
        sharpen = pipelines.build("internal/taau_sharpen", TaauShader.SHARPEN_FRAGMENT,
            List.of("ResolvedSampler"), block, GpuFormat.RGBA16_FLOAT);
        mip = pipelines.build("internal/taau_mip", PassRunner.BLIT_FRAGMENT, List.of("InSampler"), List.of(), GpuFormat.RGBA16_FLOAT);
        config = device.createBuffer(() -> "afterglow taau config", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
            (long) TaauShader.CONFIG_SIZE);
    }

    private void ensure(int w, int h, boolean mips) {
        if (w == width && h == height && mips == mipmapped && output != null) {
            return;
        }
        closeTextures();
        width = w;
        height = h;
        mipmapped = mips;
        CommandEncoder encoder = device.createCommandEncoder();
        for (int i = 0; i < 2; i++) {
            history[i] = device.createTexture("afterglow taau history " + i, USAGE, GpuFormat.RGBA16_FLOAT, w, h, 1, 1);
            historyView[i] = device.createTextureView(history[i]);
            encoder.clearColorTexture(history[i], ZERO);
        }
        int levels = mips ? 32 - Integer.numberOfLeadingZeros(Math.max(w, h)) : 1;
        output = device.createTexture("afterglow taau output", USAGE, GpuFormat.RGBA16_FLOAT, w, h, 1, levels);
        outputView = device.createTextureView(output);
        outputLevels = new GpuTextureView[levels];
        for (int level = 0; level < levels; level++) {
            outputLevels[level] = device.createTextureView(output, level, 1);
        }
        last = null;
    }

    void resolve(CommandEncoder encoder, GpuTextureView current, GpuTextureView depth, GpuTextureView depthWithHand,
                 FrameState state, FrameState previous, String dimension, int outputWidth, int outputHeight,
                 float sharpness, boolean mips) {
        ensure(outputWidth, outputHeight, mips);
        TaauHistory.Frame now = new TaauHistory.Frame(state.frameCounter(), outputWidth, outputHeight,
            (int) state.viewWidth(), (int) state.viewHeight(), dimension,
            state.cameraPosition().x(), state.cameraPosition().y(), state.cameraPosition().z());
        boolean reset = previous == null || TaauHistory.resets(last, now);
        last = now;
        Matrix4f reprojection = previous == null ? new Matrix4f() : TaauShader.reprojection(state, previous);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(TaauShader.CONFIG_SIZE).order(ByteOrder.nativeOrder());
            TaauShader.writeConfig(data, reprojection, state, outputWidth, outputHeight,
                reset ? 0f : TaauHistory.WEIGHT, sharpness);
            encoder.writeToBuffer(config.slice(), data);
        }
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuTextureView into = historyView[written];
        GpuTextureView from = historyView[1 - written];
        draw(encoder, "afterglow taau resolve", resolve, into, pass -> {
            pass.setUniform("CurrentSampler", current, linear);
            pass.setUniform("DepthSampler", depth, nearest);
            pass.setUniform("HandDepthSampler", depthWithHand, nearest);
            pass.setUniform("HistorySampler", from, linear);
            pass.setUniform(TaauShader.CONFIG_BLOCK, config);
        });
        draw(encoder, "afterglow taau sharpen", sharpen, outputLevels[0], pass -> {
            pass.setUniform("ResolvedSampler", into, nearest);
            pass.setUniform(TaauShader.CONFIG_BLOCK, config);
        });
        for (int level = 1; level < outputLevels.length; level++) {
            GpuTextureView source = outputLevels[level - 1];
            draw(encoder, "afterglow taau mipmap", mip, outputLevels[level], pass -> pass.setUniform("InSampler", source, linear));
        }
        written = 1 - written;
    }

    private static void draw(CommandEncoder encoder, String label, CompiledRenderPipeline pipeline, GpuTextureView target,
                             java.util.function.Consumer<RenderPass> bind) {
        try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(() -> label).withColorAttachment(target).build())) {
            pass.setPipeline(pipeline);
            bind.accept(pass);
            pass.draw(3, 1, 0, 0);
        }
    }

    /** What final reads as colortex0 this frame: all levels when it was made with mipmaps. */
    GpuTextureView output() {
        return outputView;
    }

    boolean outputMipmapped() {
        return mipmapped;
    }

    private void closeTextures() {
        for (int i = 0; i < 2; i++) {
            close(historyView[i]);
            close(history[i]);
            historyView[i] = null;
            history[i] = null;
        }
        if (outputLevels != null) {
            for (GpuTextureView level : outputLevels) {
                close(level);
            }
        }
        close(outputView);
        close(output);
        outputLevels = null;
        outputView = null;
        output = null;
        width = 0;
        height = 0;
    }

    private static void close(AutoCloseable resource) {
        if (resource != null) {
            try {
                resource.close();
            } catch (Exception e) {
                AfterglowMod.LOGGER.error("Error releasing a GPU resource", e);
            }
        }
    }

    @Override
    public void close() {
        closeTextures();
        close(config);
    }
}
```

Check the import paths against `PassRunner.java`'s imports (`GpuDevice`, `GpuBuffer`, `CompiledRenderPipeline`, `FilterMode`, `GpuSampler` live where `PassRunner` imports them from) and adjust.

- [ ] **Step 2: Wire it into `PassRunner`**

1. Make `SCREEN_VERTEX` and `BLIT_FRAGMENT` package-private (`static final String`), so `TaauPass` can use them.
2. Fields (near `shadowFailure`):

```java
    /** TAAU's pass, when the pack asked for it and it could be made; null otherwise. */
    private TaauPass taau;
    private String taauFailure;
    private boolean taauFailureNew;
    /** True once TAAU has drawn this frame; final then reads its output. */
    private boolean taauResolved;
    /** The frame state before this frame's, for TAAU's reprojection. */
    private FrameState stateBefore;
    /** The uniform block for final while TAAU runs: viewWidth and viewHeight are the window's. */
    private GpuBuffer finalUniforms;
```

3. In `init()`, after `uniforms = device.createBuffer(...)`:

```java
        if (pack.nativePasses().taau() && !NO_TAAU) {
            try {
                taau = new TaauPass(device, (name, fragment, samplers, blocks, target) ->
                    buildPipeline(name, SCREEN_VERTEX, fragment, samplers, blocks, target));
                finalUniforms = device.createBuffer(() -> "afterglow final uniforms",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, (long) UniformLayout.STANDARD.size());
            } catch (PackException | RuntimeException e) {
                taauOff(e);
            }
        }
```

and the helper:

```java
    /** TAAU is off until the pack is reloaded; the level goes back to full size (PackManager.renderScale). */
    private void taauOff(Exception e) {
        taauFailure = "TAAU is off: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        taauFailureNew = true;
        AfterglowMod.LOGGER.warn("{}", taauFailure, e);
        if (taau != null) {
            taau.close();
            taau = null;
        }
    }

    String taauFailure() {
        return taauFailure;
    }

    /** The failure once, the first time it is asked for after it happened; null otherwise. */
    String takeNewTaauFailure() {
        if (!taauFailureNew) {
            return null;
        }
        taauFailureNew = false;
        return taauFailure;
    }
```

4. `taauRunning()` becomes `return taau != null;`.
5. In `beginFrame`: before `previousState = state;` add `stateBefore = previousState;`, and set `taauResolved = false;` at the start. After the main uniform write (`device.createCommandEncoder().writeToBuffer(uniforms.slice(), data);`, inside the same `MemoryStack` block) add:

```java
            if (taau != null) {
                UniformLayout.STANDARD.writeViewSize(data, windowTarget.width, windowTarget.height);
                device.createCommandEncoder().writeToBuffer(finalUniforms.slice(), data);
            }
```

(The custom uniforms are the render-size ones; final sees the window size only in `viewWidth`, `viewHeight`, `aspectRatio`.)
6. The resolve:

```java
    /** Runs TAAU once this frame, from the level as the composites left it. */
    private void resolveTaau(CommandEncoder encoder, boolean mipmapped) {
        if (taau == null || taauResolved) {
            return;
        }
        try {
            timeBegin("taau");
            ClientLevel level = Minecraft.getInstance().level;
            taau.resolve(encoder, colortex0(), depthCopyView, handDepthValid ? depthWithHandView : depthCopyView,
                currentState, stateBefore, level == null ? "" : level.dimension().toString(),
                windowTarget.width, windowTarget.height, (float) pack.nativePasses().sharpness(), mipmapped);
            timeEnd("taau");
            taauResolved = true;
        } catch (RuntimeException e) {
            taauOff(e);
        }
    }
```

7. In `runStage`, inside `if (program.isFinal()) {` after the existing `if (buffer0IsMain && reads(program, 0) && !levelColor) {...}` block, add `resolveTaau(encoder, contains(programMips.getOrDefault(program, NO_MIPS), 0));`. In the mip loop just below (`for (int buffer : currentMips)`), skip buffer 0 for `final` when `taauResolved`: change the condition to `if (!mipValid[buffer] && mipChain[buffer] != null && !overrides.containsKey(buffer) && !(buffer == 0 && program.isFinal() && taauResolved))`.
8. In `drawProgram`, change `pass.setUniform(UniformLayout.BLOCK_NAME, uniforms);` to

```java
                pass.setUniform(UniformLayout.BLOCK_NAME, program.isFinal() && taauResolved ? finalUniforms : uniforms);
```

9. In `bindSamplers`, at the top of the `if (buffer >= 0) {` branch:

```java
                if (buffer == 0 && program.isFinal() && taauResolved) {
                    pass.setUniform(sampler, taau.output(), taau.outputMipmapped()
                        ? RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true) : linear);
                    continue;
                }
```

10. In `run()`, after `runStage(pack.programs(), programPipelines, "composite", false);` (inside `if (!NO_COMPOSITES)`):

```java
            if (taau != null && !stageWroteMain) {
                // A pack without final: TAAU's output is what the window shows.
                CommandEncoder encoder = device.createCommandEncoder();
                resolveTaau(encoder, false);
                if (taauResolved) {
                    blit(encoder, taau.output(), blitToMain, windowTarget.getColorTextureView());
                    stageWroteMain = true;
                    wroteWindow = true;
                }
            }
```

11. In `close()`: `if (taau != null) { taau.close(); taau = null; }` and `closeQuietly(finalUniforms);`.

In `PackManager.renderScale()`, before the `return FORCED_SCALE > 0 ...` line add `if (runner.taauFailure() != null) { return 1.0; }`. In `PackManager.endOfLevel()`, after `runner.run();` (inside the `try`), add:

```java
                String taauProblem = runner.takeNewTaauFailure();
                if (taauProblem != null) {
                    pendingMessage = "pack " + packName + ": " + taauProblem + " (see the log)";
                    problem = problem == null ? taauProblem : problem + "; " + taauProblem;
                }
```

and do the same check right after the runner is created in the load path, next to the shadow-problem lines (so a failure in `init` shows at once).

- [ ] **Step 3: Build**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 4: First picture**

```bash
T="tp @s -55.5 65 -88.5 130 15;time set noon"
for s in 0.5 1.0; do EXTRA="\"builtinOptions\": {\"RENDER_SCALE\":\"$s\"}" bash .superpowers/sdd/shot.sh taau-$s vulkan "afterglow:default" '' 12 "-Dafterglow.screenshotCommand='$T'"; done
grep -iE "taau|exception" .superpowers/sdd/spike/taau-0.5.log | head
```

Expected: two pictures of the lake scene filling the window, no `TAAU is off` line, no exception. Look at them: no doubled edges, no black, the hand in place. If the picture is black or wrong, use superpowers:systematic-debugging (start with `-Dafterglow.jitterTest=0,0` to take the jitter out).

- [ ] **Step 5: The jitter is undone**

With the pass on, a constant jitter must not move the picture (the resolve samples at `texCoord + Jitter.xy`):

```bash
X='"builtinOptions": {"AUTO_EXPOSURE":"false"}'
EXTRA="$X" bash .superpowers/sdd/shot.sh taaujit0 vulkan "afterglow:default" '' 12 "-Dafterglow.jitterTest=0,0 -Dafterglow.screenshotCommand='$T'"
EXTRA="$X" bash .superpowers/sdd/shot.sh taaujit8 vulkan "afterglow:default" '' 12 "-Dafterglow.jitterTest=0.45,0.45 -Dafterglow.screenshotCommand='$T'"
python .superpowers/sdd/shiftcmp.py run/screenshots/afterglow-auto-taaujit0.png run/screenshots/afterglow-auto-taaujit8.png | tail -1
```

Expected: `best` at `dx=+0 dy=+0`. (A sign error in Y shows as a shift of about one pixel, below the 4-pixel steps; also run with `-Dafterglow.jitterTest=8,8`, where the picture is badly sampled at the edges but its body must stay at `dx=+0 dy=+0`; a wrong sign gives a best at 16.) A wrong sign is fixed in `TaauShader.writeConfig` (the jitter UV) with a test first in `TaauShaderTest`.

- [ ] **Step 6: Auto exposure reads TAAU's output**

```bash
for v in on off; do J=""; [ $v = off ] && J="-Dafterglow.noTaau=true"; bash .superpowers/sdd/shot.sh exp-$v vulkan "afterglow:default" '' 12 "$J -Dafterglow.screenshotCommand='$T'"; done
python -c "from PIL import Image, ImageStat; [print(n, ImageStat.Stat(Image.open('run/screenshots/afterglow-auto-exp-%s.png' % n).convert('L')).mean) for n in ('on','off')]"
```

Expected (defaults: High, scale 1.0, AUTO_EXPOSURE on): mean brightness within 3% of each other.

- [ ] **Step 7: Hand while turning**

Add to `AutoScreenshot.frame` (in the `firstFrameNanos == 0` block is not enough: every frame) a spin: at the start of `frame`, before `if (taken == 2 ...`:

```java
        // -Dafterglow.testSpin=DEGREES turns the player that far to the right every frame: for checking ghosting.
        if (SPIN != 0f && Minecraft.getInstance().player != null) {
            Minecraft.getInstance().player.setYRot(Minecraft.getInstance().player.getYRot() + SPIN);
        }
```

with `private static final float SPIN = Float.parseFloat(System.getProperty("afterglow.testSpin", "0"));`. Build, then:

```bash
for v in on off; do J=""; [ $v = off ] && J="-Dafterglow.noTaau=true"; EXTRA='"builtinOptions": {"RENDER_SCALE":"0.75"}' bash .superpowers/sdd/shot.sh spin-$v vulkan "afterglow:default" '' 12 "$J -Dafterglow.testSpin=0.5 -Dafterglow.screenshotCommand='$T'"; done
```

Expected: the hand in `spin-on` as crisp as in `spin-off`, with no trail; the world may be softer in motion than standing still but without doubled copies.

- [ ] **Step 8: Resize and teleport**

```bash
bash .superpowers/sdd/run4.sh rs vulkan "afterglow:default" "Loaded pack|failed" "-Dafterglow.frameTimes=true"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .superpowers/sdd/resize.ps1 1280 720; sleep 5
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .superpowers/sdd/resize.ps1 854 480; sleep 20
grep -cE "Exception|TAAU is off" .superpowers/sdd/spike/rs.log; grep -c "Frame time" .superpowers/sdd/spike/rs.log
```

Expected: 0 exceptions, frame-time lines still arriving after the resizes. Kill the game afterwards (`run4.sh`'s `Stop-Process` line). The teleport reset is covered by `TaauHistoryTest`; every shot above begins with a `tp`.

- [ ] **Step 9: Commit**

```bash
git branch --show-current   # s2c-taau
git add src/main/java/dev/afterglow/mod
git commit -m "Resolve TAAU between the composites and final, and give final its output at window size"
```

---

### Task 6: The built-in pack's presets and sharpness option

**Files:**
- Modify: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/shaders.properties`
- Modify: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/lib/settings.glsl`
- Modify: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/lang/en_us.lang`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `NativePasses.sharpness()` (S2.2), `PackScreens.profile(String)`.
- Produces: option `TAAU_SHARPNESS` (`0.0 0.25 0.5 0.75 1.0`, default `0.25`) on the Quality page; presets POTATO `RENDER_SCALE=0.5`, LOW `0.67`, MEDIUM `0.75`, HIGH and ULTRA `1.0`.

- [ ] **Step 1: Write the failing tests**

Add to `BuiltinPackTest`:

```java
    @Test
    void presetsAskForTheirRenderScale() throws Exception {
        PackScreens screens = PackScreens.parse(properties());
        assertEquals(0.5, compile(screens.profile("POTATO")).nativePasses().scale());
        assertEquals(0.67, compile(screens.profile("LOW")).nativePasses().scale());
        assertEquals(0.75, compile(screens.profile("MEDIUM")).nativePasses().scale());
        assertEquals(1.0, compile(screens.profile("HIGH")).nativePasses().scale());
        assertEquals(1.0, compile(screens.profile("ULTRA")).nativePasses().scale());
    }

    @Test
    void asksForTheSharpnessItsOptionSays() throws Exception {
        assertEquals(0.25, compile(Map.of()).nativePasses().sharpness());
        assertEquals(0.75, compile(Map.of("TAAU_SHARPNESS", "0.75")).nativePasses().sharpness());
        assertTrue(compile(Map.of()).programs().get(0).fragmentSource().contains("#define AFTERGLOW_TAAU"));
    }
```

(`PRESETS` in the test already lists the five profile names.)

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: FAIL — POTATO's scale is 1.0, and `TAAU_SHARPNESS` is not an option (the loader warns about an unknown option, so `compile` fails on its `warnings` assertion).

- [ ] **Step 3: The pack**

`lib/settings.glsl`, after the `RENDER_SCALE` line:

```glsl
#define TAAU_SHARPNESS 0.25 // [0.0 0.25 0.5 0.75 1.0]
```

`shaders.properties`:
- after `afterglow.pass.taau.scale=RENDER_SCALE` add `afterglow.pass.taau.sharpness=TAAU_SHARPNESS`;
- `screen.QUALITY=RENDER_SCALE TAAU_SHARPNESS SHADOWS ...` (insert after `RENDER_SCALE`);
- `sliders=RENDER_SCALE TAAU_SHARPNESS shadowMapResolution ...` (insert after `RENDER_SCALE`);
- in the profiles: `profile.POTATO=RENDER_SCALE=0.5 ...`, `profile.LOW=RENDER_SCALE=0.67 ...`, `profile.MEDIUM=RENDER_SCALE=0.75 ...` (HIGH and ULTRA stay at 1.0).

`lang/en_us.lang`, replace the two `RENDER_SCALE` lines with:

```properties
option.RENDER_SCALE=Render Scale
option.RENDER_SCALE.comment=Draws the world at this fraction of the window; Afterglow's temporal upscaling rebuilds the detail over a few frames. At 1.0 it only smooths edges.
option.TAAU_SHARPNESS=Sharpness
option.TAAU_SHARPNESS.comment=How much the upscaled picture is sharpened.
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*BuiltinPackTest*'`
Expected: PASS, including `highIsTheDefault`, `everyPresetCompiles` and `everyQualityValueCompilesOnItsOwn`. Then `./gradlew :core:test` → BUILD SUCCESSFUL.

- [ ] **Step 5: Commit**

```bash
git branch --show-current   # s2c-taau
git add src/main/resources/assets/afterglow/builtin core/src/test/java/dev/afterglow/core/BuiltinPackTest.java
git commit -m "Give the built-in pack's lower presets a render scale, and a sharpness option"
```

---

### Task 7: Measure, look, README

**Files:**
- Modify: `README.md` (the paragraph beginning "A pack can ask Afterglow to draw the world smaller")

- [ ] **Step 1: A measuring script with JVM options**

Copy `.superpowers/sdd/measure.sh` to `.superpowers/sdd/measure3.sh` and change its `run4.sh` call so a fifth argument is appended to the JVM option string (`"-Dafterglow.frameTimes=true $5 -Dafterglow.screenshotAfter=200 ..."`). Sum of GPU time from a log line: `python -c "import re,sys; print(sum(int(v) for v in re.findall(r'=(\d+)', sys.argv[1])))" "<the GPU line>"` — but `level` includes `shadow`, so the sum is `level` plus every mark after it, without `shadow`, `shadowOpaque` and `shadowTranslucent`; write that rule into the one-liner and the ledger.

- [ ] **Step 2: Back-to-back measurements at 1920x1080, with Sodium and Lithium**

Set `overrideWidth:1920` and `overrideHeight:1080` in `run/options.txt` (back to 0 after), then:

```bash
M=.superpowers/sdd/measure3.sh
bash $M t-vanilla "afterglow:default" false "" ""
bash $M t-potato10 "afterglow:default" true '{"RENDER_SCALE":"1.0","SHADOWS":"false","shadowMapResolution":"1024","shadowDistance":"64.0","SHADOW_TAPS":"1","WATER_REFLECTIONS":"0","BLOOM":"false","BLOOM_LEVELS":"4","AUTO_EXPOSURE":"false","WAVING_WATER":"false","WAVING_PLANTS":"false"}' "-Dafterglow.noTaau=true"
bash $M t-potato50 "afterglow:default" true '{"RENDER_SCALE":"0.5","SHADOWS":"false","shadowMapResolution":"1024","shadowDistance":"64.0","SHADOW_TAPS":"1","WATER_REFLECTIONS":"0","BLOOM":"false","BLOOM_LEVELS":"4","AUTO_EXPOSURE":"false","WAVING_WATER":"false","WAVING_PLANTS":"false"}' ""
bash $M t-medium10 "afterglow:default" true '{"RENDER_SCALE":"1.0","shadowMapResolution":"2048","shadowDistance":"128.0","SHADOW_TAPS":"4","WATER_REFLECTIONS":"1","BLOOM_LEVELS":"5"}' "-Dafterglow.noTaau=true"
bash $M t-medium75 "afterglow:default" true '{"RENDER_SCALE":"0.75","shadowMapResolution":"2048","shadowDistance":"128.0","SHADOW_TAPS":"4","WATER_REFLECTIONS":"1","BLOOM_LEVELS":"5"}' ""
bash $M t-high "afterglow:default" true "" ""
bash $M t-bsl BSL_v10.1.8.zip true "" ""
bash $M t-complementary ComplementaryReimagined_r5.9.3.zip true "" ""
```

Expected and recorded in the ledger (every line, frame time and GPU line):
- criterion 2: GPU sum of `t-potato50` < `level` of `t-potato10`;
- criterion 3 (cost): GPU sum of `t-medium75` <= 0.8 x GPU sum of `t-medium10`;
- `t-high` (TAA at 1.0) costs the `taau` mark more than before (report it);
- BSL and Complementary within noise of S2.3's numbers (6950 and 7029 us frame time) and with no `taau` mark.
A criterion not met is reported as not met, with the numbers.

- [ ] **Step 3: Pictures for the user**

At 854x480 (overrides back to 0):

```bash
T="tp @s -55.5 65 -88.5 130 15;time set noon"
MED='"RENDER_SCALE":"%s","shadowMapResolution":"2048","shadowDistance":"128.0","SHADOW_TAPS":"4","WATER_REFLECTIONS":"1","BLOOM_LEVELS":"5"'
EXTRA="\"builtinOptions\": {$(printf "$MED" 1.0)}" bash .superpowers/sdd/shot.sh look-medium10-noaa vulkan "afterglow:default" '' 12 "-Dafterglow.noTaau=true -Dafterglow.screenshotCommand='$T'"
EXTRA="\"builtinOptions\": {$(printf "$MED" 0.75)}" bash .superpowers/sdd/shot.sh look-medium75-taau vulkan "afterglow:default" '' 12 "-Dafterglow.screenshotCommand='$T'"
EXTRA="\"builtinOptions\": {$(printf "$MED" 0.75)}" bash .superpowers/sdd/shot.sh look-medium75-stretch vulkan "afterglow:default" '' 12 "-Dafterglow.noTaau=true -Dafterglow.screenshotCommand='$T'"
EXTRA="\"builtinOptions\": {$(printf "$MED" 0.5)}" bash .superpowers/sdd/shot.sh look-medium50-taau vulkan "afterglow:default" '' 12 "-Dafterglow.screenshotCommand='$T'"
S="$T;summon cow -50 64 -92 {NoAI:1b}"
for v in taau noaa; do J=""; [ $v = noaa ] && J="-Dafterglow.noTaau=true"; EXTRA="\"builtinOptions\": {$(printf "$MED" 0.75)}" bash .superpowers/sdd/shot.sh spin75-$v vulkan "afterglow:default" '' 12 "$J -Dafterglow.testSpin=0.4 -Dafterglow.screenshotCommand='$S' -Dafterglow.screenshotCleanup='kill @e[type=cow,distance=..30];kill @e[type=item,distance=..30]'"; done
```

Make a side-by-side sheet of `look-medium10-noaa`, `look-medium75-taau`, `look-medium75-stretch` and `look-medium50-taau` (crops of the far bank and the hand at 2x) with Pillow into the scratchpad, look at it, and send it to the user with the spin pair. Expected: `medium75-taau` clearly sharper than `medium75-stretch` and close to `medium10-noaa`, with smoother edges; the spin pictures without trails on the cow, the water or the hand. The user judges criterion 3's "as sharp".

- [ ] **Step 4: README**

Replace the paragraph from "A pack can ask Afterglow to draw the world smaller than the window" to "Not yet checked with Sodium's terrain." with:

```markdown
A pack can ask Afterglow for temporal anti-aliasing and upscaling (TAAU): `afterglow.pass.taau=true`, with
`afterglow.pass.taau.scale=` 0.5, 0.67, 0.75 or 1.0 and `afterglow.pass.taau.sharpness=` 0 to 1 (numbers, or options
whose values are numbers) in its shaders.properties. The world is then drawn at that fraction of the window with a
sub-pixel jitter that changes every frame, and a pass between the pack's last composite and `final` rebuilds a
window-sized `colortex0` from this frame and the last ones, following the camera's motion (not each mob's). `final`
reads it, and sees the window's size in `viewWidth` and `viewHeight`. The pack gets the macro `AFTERGLOW_TAAU` and the
uniform `afterglowJitter` (this frame's offset in render pixels); `gbufferProjection` includes the offset, as in Iris.
At 1.0 it only smooths edges. The hand is taken as drawn. The built-in pack's Render Scale and Sharpness options do
this, and its Potato, Low and Medium presets draw at 0.5, 0.67 and 0.75. The hotbar, chat and menus stay sharp.
`-Dafterglow.noTaau=true` keeps the scale but turns the pass off (the world is stretched), and
`-Dafterglow.renderScale=0.5` forces a scale for any pack. Checked with Sodium's terrain.
```

(Adjust "Checked with Sodium's terrain." to what Task 4 Step 5 found.)

- [ ] **Step 5: Commit**

```bash
git branch --show-current   # s2c-taau
git add README.md
git commit -m "Describe TAAU in the README"
```

Report the numbers, the criteria met and not met, and the pictures to the user.
