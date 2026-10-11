# Afterglow Slice 8 (Translucent Terrain, the Pack's Water Program) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Draw translucent terrain (water, ice, stained glass) with the pack's `gbuffers_water` program, so Complementary Reimagined shades its own water at its default settings.

**Architecture:** The game's main pass becomes two stages with their own attachments and pipeline variants: opaque (as today) and translucent, which starts at the split Afterglow already makes for deferred programs. `core` selects and compiles a third draw kind against the translucent stage's targets and reads `blend.*` and `alphaTest.*` from `shaders.properties`. `mod` makes the game take its classic transparency path while such a pack is active, so translucent terrain arrives in the main pass.

**Tech Stack:** Java 25 bytecode built with JDK 26, Fabric mixins, Minecraft 26.3 (`renderpearl` graphics API), shaderc (tests), JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-11-afterglow-slice8-water-design.md`

## Global Constraints

- Build and test with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"` in every shell.
- Work on branch `slice8-water`, in this checkout. Never commit anything under `run/`.
- Write files that contain backslashes with the Write/Edit tools, never through a shell heredoc.
- Commit messages end with the two attribution lines used in the repo's history.
- The player's saved "improved transparency" setting is never changed; the override applies only while an enabled pack has a translucent terrain program.
- Without a `blend`/`alphaTest` property a program keeps the game's own blend state and cutout rule.
- A translucent program that writes a colour buffer above 7 is an error for that program (existing `PassDirectives` rule).
- A failing pack never crashes the game; a translucent program that does not compile follows the gbuffer rule (the pack runs without its gbuffer programs).
- Out of scope: colour buffers above 7; programs for translucent entities, hand, sky, clouds, weather; `clouds=off`; OIT together with a pack's translucent program; `blend`/`alphaTest` for deferred, composite and final programs.
- Game API facts relied on (read with `javap`, not yet run): `GameRenderer.useImprovedTransparency()`; `RenderPipelines.TRANSLUCENT_TERRAIN`, `TRANSLUCENT_TERRAIN_MULTIDRAW`; `ColorTargetState(Optional<BlendFunction>, GpuFormat, int)`; `BlendFunction(BlendFactor, BlendFactor, BlendFactor, BlendFactor)`; `BlendFactor` constants named as in OpenGL without the `GL_` prefix. Where a name differs, find the real one with `javap -p -cp ~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/26.3/minecraft-merged-deobf-26.3.jar <class>`.

## Review Focus

1. A pack with a translucent program and no deferred programs: the pass must still be split and `depthtex1` captured. Exercised by the test pack in Task 4 (it has no deferred program).
2. One shared program (`gbuffers_basic`) serving both stages: each stage's copy must write to its own stage's attachment slots. Test in Task 3.
3. A `blend` line that names a buffer by a legacy name (`blend.gbuffers_water.gaux1=off`): it applies to colour buffer 4. Test in Task 2.
4. Switching the pack off while the game runs: the game must go back to the player's transparency setting with no errors. In-game check in Task 4 (`screenshotCompare` switches the pack off).
5. A `blend` or `alphaTest` line behind a conditional in `shaders.properties`: only the live branch counts. Test in Task 2.

---

### Task 1: Probe: classic transparency forced from one hook (throwaway)

**Files (probe only, never merged):** `src/main/java/dev/afterglow/mod/mixin/GameRendererMixin.java`, `RenderSystemMixin.java`, `FrontendRenderPassMixin.java`

**Interfaces:**
- Produces: answers in the ledger to: does the hook alone move translucent terrain into the main pass (both backends); which translucent pipeline is used on this machine; is the vertex buffer for that pipeline bound at slot 0 with offset 0 (what the quad fetch needs).

- [ ] **Step 1:** `git checkout -b spike/slice8-classic-probe slice8-water`

- [ ] **Step 2: The hook.** In `GameRendererMixin` add:

```java
    @Inject(method = "useImprovedTransparency", at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$probeClassic(org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (Boolean.getBoolean("afterglow.classicProbe")) {
            cir.setReturnValue(false);
        }
    }
```

- [ ] **Step 3: Evidence.** In `RenderSystemMixin.afterglow$variant`, at the top, log once per pipeline when a translucent terrain pipeline is asked for while the gbuffer pass is open:

```java
        if (Boolean.getBoolean("afterglow.classicProbe") && GbufferPass.active != null
                && (pipeline == net.minecraft.client.renderer.RenderPipelines.TRANSLUCENT_TERRAIN
                    || pipeline == net.minecraft.client.renderer.RenderPipelines.TRANSLUCENT_TERRAIN_MULTIDRAW)
                && PROBE_SEEN.add(pipeline)) {
            dev.afterglow.mod.AfterglowMod.LOGGER.info("Classic probe: {} bound in the main pass", pipeline.getLocation());
        }
```

with `private static final java.util.Set<RenderPipeline> PROBE_SEEN = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());`. In `FrontendRenderPassMixin`, remember in `afterglow$bindPackUniforms` whether the pipeline just set is the compiled form of a translucent terrain pipeline is not possible from a compiled pipeline; instead log, once, every distinct `(slot, slice.offset() == 0)` pair seen in `afterglow$bindQuads` while the probe flag is set, with the frame's count of such calls. The log shows whether any slot-0 binding has a non-zero offset once translucent terrain is in the pass.

- [ ] **Step 4: Run on both backends with a pack that has gbuffer programs.**

```bash
./gradlew build -x test
bash .superpowers/sdd/shot.sh s8-probe-vk vulkan afterglow-gbuffers-test "Loaded pack|failed" 12 "-Dafterglow.classicProbe=true"
bash .superpowers/sdd/shot.sh s8-probe-gl opengl afterglow-gbuffers-test "Loaded pack|failed" 12 "-Dafterglow.classicProbe=true"
grep -E 'Classic probe|offset' .superpowers/sdd/spike/s8-probe-*.log
```

Expected: zero errors; a `Classic probe: ... bound in the main pass` line on each backend; pictures in which water is still drawn (by the game). If the view has no water, use `-Dafterglow.screenshotPitch=` or accept the log line as the evidence and say so in the ledger. Without the flag (`s8-probe-off`), no such line appears: the game is on its order-independent path.

- [ ] **Step 5: Decide.** Line present on both backends: the design holds; record the pipeline name and the offset finding. No line with the flag set: find what else reads `OptionsRenderState.improvedTransparency` (`javap -p -c` over `LevelRenderer`, `GameRenderer`, `LevelTargetBundle`), try hooking that, and if translucent terrain still does not reach the main pass, **stop the plan and report to the user.**

- [ ] **Step 6:** Commit on the spike branch (`Spike: force classic transparency (slice 8 probe)`), `git checkout slice8-water`.

---

### Task 2: `GeometryStates`: `blend` and `alphaTest` from `shaders.properties`

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/GeometryStates.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`, `ShaderPackLoader.java`; `core/src/test/java/dev/afterglow/core/PackSurvey.java` (constructor call)
- Test: `core/src/test/java/dev/afterglow/core/GeometryStatesTest.java`

**Interfaces:**
- Produces:
  - `public record GeometryStates(Map<String, Blend> programBlend, Map<String, Map<Integer, Blend>> bufferBlend, Map<String, AlphaTest> alphaTest, List<String> warnings)`
  - `public record Blend(boolean off, String srcColor, String dstColor, String srcAlpha, String dstAlpha)` with `Blend.OFF`; factor strings are `BlendFactor` constant names.
  - `public record AlphaTest(boolean off, float greaterThan)` with `AlphaTest.OFF`.
  - `public static final GeometryStates NONE`; `public static GeometryStates parse(String processedProperties)`.
  - `public Optional<Blend> blendFor(String program, int buffer)`: the per-buffer line if there is one, else the program line, else empty.
  - `public Optional<AlphaTest> alphaTestFor(String program)`.
  - `ShaderPack` gains a last component `GeometryStates geometryStates`.

- [ ] **Step 1: Write the failing tests**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GeometryStates.AlphaTest;
import dev.afterglow.core.GeometryStates.Blend;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GeometryStatesTest {
    static final Blend ALPHA = new Blend(false, "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "ONE", "ONE_MINUS_SRC_ALPHA");

    @Test
    void nothingDeclaredMeansNothingChanges() {
        GeometryStates s = GeometryStates.parse("texture.noise=tex/noise.png\nclouds=off\n");
        assertEquals(Optional.empty(), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_water"));
        assertTrue(s.warnings().isEmpty());
        assertEquals(Optional.empty(), GeometryStates.NONE.blendFor("gbuffers_water", 3));
    }

    @Test
    void aProgramBlendAppliesToEveryBufferUnlessOneIsNamed() {
        GeometryStates s = GeometryStates.parse("""
            blend.gbuffers_water=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ONE_MINUS_SRC_ALPHA
            blend.gbuffers_water.colortex4 = off
            blend.gbuffers_textured.colortex4=off
            """);
        assertEquals(Optional.of(ALPHA), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.of(ALPHA), s.blendFor("gbuffers_water", 3));
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 4));
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_textured", 4));
        assertEquals(Optional.empty(), s.blendFor("gbuffers_textured", 0));
        assertTrue(s.warnings().isEmpty(), s.warnings().toString());
    }

    @Test
    void aBufferMayBeNamedByItsLegacyName() {
        GeometryStates s = GeometryStates.parse("blend.gbuffers_water.gaux1=off\nblend.shadow.shadowcolor1=ONE ZERO ONE ZERO\n");
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 4));
        // The shadow program's buffers are the shadow colour targets.
        assertEquals(Optional.of(new Blend(false, "ONE", "ZERO", "ONE", "ZERO")), s.blendFor("shadow", 1));
    }

    @Test
    void aProgramOffSwitchesBlendingOffEverywhere() {
        GeometryStates s = GeometryStates.parse("blend.gbuffers_water=off\n");
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.of(Blend.OFF), s.blendFor("gbuffers_water", 6));
    }

    @Test
    void badLinesWarnAndAreIgnored() {
        GeometryStates s = GeometryStates.parse("""
            blend.gbuffers_water=SRC_ALPHA SHINY ONE ZERO
            blend.gbuffers_water.depthtex0=off
            blend.gbuffers_terrain=ONE ZERO
            alphaTest.gbuffers_water=LESS 0.5
            alphaTest.gbuffers_terrain=GREATER lots
            """);
        assertEquals(Optional.empty(), s.blendFor("gbuffers_water", 0));
        assertEquals(Optional.empty(), s.blendFor("gbuffers_terrain", 0));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_water"));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_terrain"));
        assertEquals(5, s.warnings().size(), s.warnings().toString());
        assertTrue(s.warnings().get(0).contains("shaders.properties:1") && s.warnings().get(0).contains("SHINY"), s.warnings().get(0));
        assertTrue(s.warnings().get(3).contains("LESS"), s.warnings().get(3));
    }

    @Test
    void alphaTestReadsGreaterAndOff() {
        GeometryStates s = GeometryStates.parse("alphaTest.gbuffers_water=GREATER 0.0001\nalphaTest.gbuffers_terrain = off\n");
        assertEquals(Optional.of(new AlphaTest(false, 0.0001f)), s.alphaTestFor("gbuffers_water"));
        assertEquals(Optional.of(AlphaTest.OFF), s.alphaTestFor("gbuffers_terrain"));
        assertEquals(Optional.empty(), s.alphaTestFor("gbuffers_entities"));
    }

    @Test
    void theLoaderReadsThemAfterTheConditionals(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/lib"));
        Files.writeString(tmp.resolve("shaders/lib/settings.glsl"), "#define WATER_STYLE 1 //[1 2]\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"),
            "#include \"/lib/settings.glsl\"\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        Files.writeString(tmp.resolve("shaders/shaders.properties"), """
            #if WATER_STYLE == 2
            blend.gbuffers_water=off
            #else
            blend.gbuffers_water=ONE ZERO ONE ZERO
            #endif
            alphaTest.gbuffers_water=GREATER 0.5
            """);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(Optional.of(new Blend(false, "ONE", "ZERO", "ONE", "ZERO")), pack.geometryStates().blendFor("gbuffers_water", 0));
            assertEquals(Optional.of(new AlphaTest(false, 0.5f)), pack.geometryStates().alphaTestFor("gbuffers_water"));
        }
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack other = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of("WATER_STYLE", "2"), Map.of()));
            assertEquals(Optional.of(Blend.OFF), other.geometryStates().blendFor("gbuffers_water", 0));
        }
    }
}
```

- [ ] **Step 2:** Run `./gradlew :core:test --tests '*GeometryStatesTest*'`. Expected: compilation fails (`GeometryStates`).

- [ ] **Step 3: Implement `GeometryStates`**

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How shaders.properties asks a geometry program's fragments to be blended and alpha-tested.
 * Nothing declared for a program means the game's own state stays.
 */
public record GeometryStates(Map<String, Blend> programBlend, Map<String, Map<Integer, Blend>> bufferBlend,
                             Map<String, AlphaTest> alphaTest, List<String> warnings) {
    /** Factor names are those of the game's BlendFactor constants, which are OpenGL's without the prefix. */
    public record Blend(boolean off, String srcColor, String dstColor, String srcAlpha, String dstAlpha) {
        public static final Blend OFF = new Blend(true, "ONE", "ZERO", "ONE", "ZERO");
    }

    /** Fragments whose alpha is not greater than greaterThan are discarded; off means no alpha test at all. */
    public record AlphaTest(boolean off, float greaterThan) {
        public static final AlphaTest OFF = new AlphaTest(true, 0f);
    }

    public static final GeometryStates NONE = new GeometryStates(Map.of(), Map.of(), Map.of(), List.of());

    private static final Set<String> FACTORS = Set.of("ZERO", "ONE", "SRC_COLOR", "ONE_MINUS_SRC_COLOR", "DST_COLOR",
        "ONE_MINUS_DST_COLOR", "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "DST_ALPHA", "ONE_MINUS_DST_ALPHA", "SRC_ALPHA_SATURATE");
    private static final Pattern BLEND = Pattern.compile("^blend\\.(\\w+)(?:\\.(\\w+))?\\s*=\\s*(.*)$");
    private static final Pattern ALPHA = Pattern.compile("^alphaTest\\.(\\w+)\\s*=\\s*(.*)$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static GeometryStates parse(String properties) {
        Map<String, Blend> programBlend = new HashMap<>();
        Map<String, Map<Integer, Blend>> bufferBlend = new HashMap<>();
        Map<String, AlphaTest> alphaTest = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            String where = "shaders.properties:" + (i + 1) + ": ";
            Matcher blend = BLEND.matcher(line);
            if (blend.matches()) {
                String program = blend.group(1);
                Blend value = blendOf(blend.group(3).strip());
                if (value == null) {
                    warnings.add(where + "blend '" + blend.group(3).strip() + "' is not 'off' or four blend factors; ignored");
                } else if (blend.group(2) == null) {
                    programBlend.put(program, value);
                } else {
                    int buffer = colourBuffer(program, blend.group(2));
                    if (buffer < 0) {
                        warnings.add(where + blend.group(2) + " is not a colour buffer " + program + " can blend into; ignored");
                    } else {
                        bufferBlend.computeIfAbsent(program, k -> new HashMap<>()).put(buffer, value);
                    }
                }
                continue;
            }
            Matcher alpha = ALPHA.matcher(line);
            if (alpha.matches()) {
                String value = alpha.group(2).strip();
                String[] parts = value.split("\\s+");
                if (value.equals("off")) {
                    alphaTest.put(alpha.group(1), AlphaTest.OFF);
                } else if (parts.length == 2 && parts[0].equals("GREATER") && isNumber(parts[1])) {
                    alphaTest.put(alpha.group(1), new AlphaTest(false, Float.parseFloat(parts[1])));
                } else {
                    warnings.add(where + "alphaTest '" + value + "' is not 'off' or 'GREATER <number>'; ignored");
                }
            }
        }
        Map<String, Map<Integer, Blend>> frozen = new HashMap<>();
        bufferBlend.forEach((program, buffers) -> frozen.put(program, Map.copyOf(buffers)));
        return new GeometryStates(Map.copyOf(programBlend), Map.copyOf(frozen), Map.copyOf(alphaTest), List.copyOf(warnings));
    }

    public Optional<Blend> blendFor(String program, int buffer) {
        Blend own = bufferBlend.getOrDefault(program, Map.of()).get(buffer);
        return Optional.ofNullable(own != null ? own : programBlend.get(program));
    }

    public Optional<AlphaTest> alphaTestFor(String program) {
        return Optional.ofNullable(alphaTest.get(program));
    }

    private static Blend blendOf(String value) {
        if (value.equals("off")) {
            return Blend.OFF;
        }
        String[] parts = value.split("\\s+");
        if (parts.length != 4) {
            return null;
        }
        for (String part : parts) {
            if (!FACTORS.contains(part)) {
                return null;
            }
        }
        return new Blend(false, parts[0], parts[1], parts[2], parts[3]);
    }

    /** The shadow program's buffers are the shadow colour targets; every other program's are colour buffers 0 to 7. */
    private static int colourBuffer(String program, String name) {
        int slot = SamplerNames.resolve(name);
        if (program.equals("shadow")) {
            return slot == SamplerNames.SHADOW_COLOR0 ? 0 : slot == SamplerNames.SHADOW_COLOR1 ? 1 : -1;
        }
        return slot >= 0 ? slot : -1;
    }

    private static boolean isNumber(String text) {
        try {
            Float.parseFloat(text);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
```

Note for `badLinesWarnAndAreIgnored`: the test expects the second warning for `depthtex0`, the third for the two-factor form, the fourth for `LESS`, the fifth for `GREATER lots`; warnings are added in line order.

- [ ] **Step 4: Carry it on the pack.** `ShaderPack`: add the last component `GeometryStates geometryStates` (comment: "geometryStates are the blend and alphaTest lines of shaders.properties"). `ShaderPackLoader.load`: after `ProgramSwitches switches = ...`:

```java
        GeometryStates geometryStates = GeometryStates.parse(processedProperties);
        warnings.addAll(geometryStates.warnings());
```

and pass `geometryStates` as the last `new ShaderPack(` argument. `PackSurvey`: add `, GeometryStates.NONE` to its `new ShaderPack(` call.

- [ ] **Step 5:** Run `./gradlew :core:test`. Expected: all pass, 7 new.

- [ ] **Step 6: Commit** `Read blend and alphaTest settings from shaders.properties`.

---

### Task 3: The translucent draw kind, compiled against its own stage

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/DrawKind.java`, `ProgramSelector.java`, `PackCompiler.java`, `VertexLayout.java`, `SamplerBudget.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackSurvey.java`; existing tests that count gbuffer programs or iterate `DrawKind.values()`
- Create: `testpacks/afterglow-water-test/shaders/` (`gbuffers_terrain.vsh`, `gbuffers_terrain.fsh`, `gbuffers_water.vsh`, `gbuffers_water.fsh`, `final.fsh`, `shaders.properties`)
- Test: `core/src/test/java/dev/afterglow/core/TranslucentStageTest.java`

**Interfaces:**
- Consumes: `GeometryStates` (Task 2).
- Produces:
  - `DrawKind.TRANSLUCENT_TERRAIN`; `DrawKind.isTerrain()` (true for `TERRAIN` and `TRANSLUCENT_TERRAIN`); `DrawKind.translucent()`.
  - `ProgramSelector.select(TRANSLUCENT_TERRAIN, names)`: `gbuffers_water`, else the shared programs. `GBUFFER_NAMES` contains `gbuffers_water`.
  - `CompiledPack` gains a last component `int[] translucentTargets` (empty when the pack has no translucent program; else sorted, containing 0). `gbufferTargets` keeps its meaning for the opaque stage.
  - `GbufferProgram` gains a last component `List<GeometryStates.Blend> blends`: one entry per `drawBuffers()` element; `null` is not allowed, so "keep the game's blend" is the constant `PackCompiler.KEEP_BLEND` (compare by identity).
  - Fragment sources carry `#define AFTERGLOW_ALPHA_TEST <value>` or `#define AFTERGLOW_NO_ALPHA_TEST` when the pack sets `alphaTest` for the program.
  - `VertexLayout.of(DrawKind)` returns the terrain layout for both terrain kinds.

- [ ] **Step 1: Write the test pack.**

`gbuffers_terrain.vsh`:

```glsl
#version 120
varying vec2 texcoord;
varying vec4 tint;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
}
```

`gbuffers_terrain.fsh`:

```glsl
#version 120
// Opaque terrain as the game draws it, and vertical stripes in colortex4 for the water program to read.
uniform sampler2D texture;
varying vec2 texcoord;
varying vec4 tint;

/* DRAWBUFFERS:04 */
void main() {
    gl_FragData[0] = texture2D(texture, texcoord) * tint;
    gl_FragData[1] = vec4(vec3(step(0.5, fract(gl_FragCoord.x / 96.0))), 1.0);
}
```

`gbuffers_water.vsh`: the same text as `gbuffers_terrain.vsh`.

`gbuffers_water.fsh`:

```glsl
#version 120
// Translucent terrain drawn by the pack. Three things show that each part of the stage works:
// - colour runs from turquoise to deep blue with how far the ground is behind the surface (depthtex1);
// - the stripes the opaque stage wrote into colortex4 dim it (a buffer this stage does not write);
// - thin horizontal slits are cut out by alphaTest, and "blend=off" makes the rest fully opaque.
uniform sampler2D depthtex1;
uniform sampler2D colortex4;
uniform float viewWidth;
uniform float viewHeight;
uniform float near;
uniform float far;

float linearDepth(float depth) {
    return 2.0 * near * far / (far + near - (depth * 2.0 - 1.0) * (far - near));
}

/* DRAWBUFFERS:0 */
void main() {
    vec2 uv = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
    float behind = linearDepth(texture2D(depthtex1, uv).r) - linearDepth(gl_FragCoord.z);
    vec3 color = mix(vec3(0.2, 0.9, 0.8), vec3(0.0, 0.1, 0.5), clamp(behind / 6.0, 0.0, 1.0));
    color *= 0.6 + 0.4 * texture2D(colortex4, uv).r;
    float alpha = fract(gl_FragCoord.y / 48.0) < 0.12 ? 0.2 : 0.7;
    gl_FragData[0] = vec4(color, alpha);
}
```

`final.fsh`:

```glsl
#version 120
uniform sampler2D colortex0;
varying vec2 texcoord;

void main() {
    gl_FragColor = vec4(texture2D(colortex0, texcoord).rgb, 1.0);
}
```

`shaders.properties`:

```
blend.gbuffers_water=off
alphaTest.gbuffers_water=GREATER 0.5
```

- [ ] **Step 2: Write the failing tests**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TranslucentStageTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-water-test");
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static void write(Path root, String path, String text) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static void program(Path root, String name, String fragment) throws Exception {
        write(root, "shaders/" + name + ".vsh", VERTEX);
        write(root, "shaders/" + name + ".fsh", fragment);
    }

    /** A fragment stage that writes the given buffers and reads each sampler once. */
    static String fragment(String drawBuffers, String... samplers) {
        return GbufferSamplersTest.fragment(drawBuffers, samplers);
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static GbufferProgram of(CompiledPack pack, DrawKind kind) {
        return pack.gbufferPrograms().stream().filter(p -> p.kind() == kind).findFirst().orElseThrow();
    }

    @Test
    void selection() {
        assertEquals(Optional.of("gbuffers_water"),
            ProgramSelector.select(DrawKind.TRANSLUCENT_TERRAIN, Set.of("gbuffers_water", "gbuffers_terrain", "gbuffers_basic")));
        assertEquals(Optional.of("gbuffers_textured"),
            ProgramSelector.select(DrawKind.TRANSLUCENT_TERRAIN, Set.of("gbuffers_terrain", "gbuffers_textured", "gbuffers_basic")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.TRANSLUCENT_TERRAIN, Set.of("gbuffers_terrain", "gbuffers_entities")));
        assertEquals(Optional.of("gbuffers_terrain"), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_water", "gbuffers_terrain")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_water")));
        assertTrue(DrawKind.TRANSLUCENT_TERRAIN.isTerrain() && DrawKind.TRANSLUCENT_TERRAIN.translucent());
        assertTrue(DrawKind.TERRAIN.isTerrain() && !DrawKind.TERRAIN.translucent());
        assertFalse(DrawKind.ENTITY.isTerrain());
    }

    @Test
    void theTestPackCompilesInTwoStages() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0, 4}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0}, pack.translucentTargets());
        GbufferProgram water = of(pack, DrawKind.TRANSLUCENT_TERRAIN);
        assertEquals("gbuffers_water", water.programName());
        // colortex4 is written by the opaque stage and read by this one; depthtex1 is the depth captured between them.
        assertTrue(water.samplers().containsAll(List.of("depthtex1", "colortex4")), water.samplers().toString());
        assertEquals(List.of(GeometryStates.Blend.OFF), water.blends());
        assertTrue(water.fragmentSource().contains("#define AFTERGLOW_ALPHA_TEST 0.5"), water.fragmentSource());
        GbufferProgram terrain = of(pack, DrawKind.TERRAIN);
        assertSame(PackCompiler.KEEP_BLEND, terrain.blends().get(0));
        assertFalse(terrain.fragmentSource().contains("AFTERGLOW_ALPHA_TEST"));
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void aPackWithoutATranslucentProgramCompilesAsBefore(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", fragment("02"));
        program(tmp, "gbuffers_entities", fragment("0"));
        CompiledPack pack = compile(tmp);
        assertEquals(2, pack.gbufferPrograms().size());
        assertArrayEquals(new int[] {0, 2}, pack.gbufferTargets());
        assertEquals(0, pack.translucentTargets().length);
    }

    @Test
    void eachStageChecksItsOwnTargets(@TempDir Path a, @TempDir Path b, @TempDir Path c) throws Exception {
        // Reads what only the opaque stage writes: fine.
        program(a, "gbuffers_terrain", fragment("06"));
        program(a, "gbuffers_water", fragment("03", "colortex6"));
        CompiledPack pack = compile(a);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0, 6}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0, 3}, pack.translucentTargets());
        // Reads what it writes itself: refused, by buffer and not by name.
        program(b, "gbuffers_terrain", fragment("0"));
        program(b, "gbuffers_water", fragment("03", "composite"));
        PackException own = assertThrows(PackException.class, () -> compile(b));
        assertTrue(own.getMessage().contains("composite") && own.getMessage().contains("colour buffer 3"), own.getMessage());
        // The opaque stage still cannot read what the opaque stage writes, whatever the translucent stage does.
        program(c, "gbuffers_terrain", fragment("06", "colortex6"));
        program(c, "gbuffers_water", fragment("0"));
        assertThrows(PackException.class, () -> compile(c));
    }

    @Test
    void depthBeforeTranslucentsIsForTheTranslucentStageOnly(@TempDir Path a, @TempDir Path b, @TempDir Path c) throws Exception {
        program(a, "gbuffers_water", fragment("0", "depthtex1", "depthtex2"));
        assertNull(compile(a).gbufferError());
        program(b, "gbuffers_water", fragment("0", "depthtex0"));
        PackException current = assertThrows(PackException.class, () -> compile(b));
        assertTrue(current.getMessage().contains("depthtex0") && current.getMessage().contains("depth buffer"), current.getMessage());
        program(c, "gbuffers_terrain", fragment("0", "depthtex1"));
        assertThrows(PackException.class, () -> compile(c));
    }

    @Test
    void aSharedProgramServesBothStagesWithItsOwnSlotsInEach(@TempDir Path tmp) throws Exception {
        // Opaque stage: terrain writes 0 and 2, the shared program 0 and 5, so 5 is attachment 2 there.
        // Translucent stage: only the shared program draws, so 5 is attachment 1.
        program(tmp, "gbuffers_terrain", fragment("02"));
        program(tmp, "gbuffers_basic", fragment("05"));
        CompiledPack pack = compile(tmp);
        assertArrayEquals(new int[] {0, 2, 5}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0, 5}, pack.translucentTargets());
        GbufferProgram entities = of(pack, DrawKind.ENTITY);
        GbufferProgram translucent = of(pack, DrawKind.TRANSLUCENT_TERRAIN);
        assertEquals("gbuffers_basic", entities.programName());
        assertEquals("gbuffers_basic", translucent.programName());
        assertTrue(entities.fragmentSource().contains("layout(location = 2) out vec4 afterglow_out1;"), entities.fragmentSource());
        assertTrue(translucent.fragmentSource().contains("layout(location = 1) out vec4 afterglow_out1;"), translucent.fragmentSource());
    }

    @Test
    void blendSettingsFollowTheProgramsDrawBuffers(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_water", fragment("034"));
        write(tmp, "shaders/shaders.properties", """
            blend.gbuffers_water=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ONE_MINUS_SRC_ALPHA
            blend.gbuffers_water.colortex4=off
            blend.gbuffers_water.colortex6=off
            alphaTest.gbuffers_water=off
            """);
        CompiledPack pack = compile(tmp);
        GbufferProgram water = of(pack, DrawKind.TRANSLUCENT_TERRAIN);
        GeometryStates.Blend alpha = new GeometryStates.Blend(false, "SRC_ALPHA", "ONE_MINUS_SRC_ALPHA", "ONE", "ONE_MINUS_SRC_ALPHA");
        assertEquals(List.of(alpha, alpha, GeometryStates.Blend.OFF), water.blends());
        assertTrue(water.fragmentSource().contains("#define AFTERGLOW_NO_ALPHA_TEST"), water.fragmentSource());
        // The line for a buffer the program does not write is reported, once.
        assertEquals(1, pack.warnings().stream().filter(w -> w.contains("colortex6") || w.contains("colour buffer 6")).count(),
            pack.warnings().toString());
    }

    @Test
    void theAlphaTestDefinesCompileInEveryForm(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_water", fragment("0"));
        GbufferProgram plain = of(compile(tmp), DrawKind.TRANSLUCENT_TERRAIN);
        for (String defines : List.of("", "#define ALPHA_CUTOUT 0.5\n", "#define AFTERGLOW_ALPHA_TEST 0.25\n",
                "#define AFTERGLOW_ALPHA_TEST 0.25\n#define ALPHA_CUTOUT 0.5\n", "#define AFTERGLOW_NO_ALPHA_TEST\n#define ALPHA_CUTOUT 0.5\n")) {
            String source = IncludeExpander.expand(PackCompiler.withDefines(plain.fragmentSource(), defines), VanillaStandIns.INCLUDES);
            assertEquals(Optional.empty(), validator.validate(source, GlslRewriter.Stage.FRAGMENT, "water"), defines);
        }
        // The pack's test replaces the game's cutout; "off" removes both.
        String epilogue = plain.fragmentSource().substring(plain.fragmentSource().lastIndexOf("void main()"));
        assertTrue(epilogue.contains("#ifndef AFTERGLOW_NO_ALPHA_TEST") && epilogue.contains("#ifdef AFTERGLOW_ALPHA_TEST"), epilogue);
    }

    @Test
    void theTextureBudgetCountsTheTranslucentProgram(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_water", fragment("0", "noisetex", "depthtex1", "colortex1", "colortex2", "colortex3"));
        CompiledPack pack = compile(tmp);
        assertTrue(SamplerBudget.firstOver(pack, 7).orElseThrow().contains("gbuffers_water"));
        assertEquals(Optional.empty(), SamplerBudget.firstOver(pack, 8));
    }
}
```

(`GbufferSamplersTest.fragment` is package-private static; if it is not accessible, copy its body into this class.)

- [ ] **Step 3:** Run `./gradlew :core:test --tests '*TranslucentStageTest*'`. Expected: compilation fails (`DrawKind.TRANSLUCENT_TERRAIN`).

- [ ] **Step 4: `DrawKind`, `ProgramSelector`, `VertexLayout`**

```java
package dev.afterglow.core;

/**
 * The kinds of draw a pack's gbuffer program can serve. Solid and cutout differ only by a shader define.
 * Translucent terrain is drawn in the second stage of the main pass, after the deferred programs.
 */
public enum DrawKind {
    TERRAIN,
    ENTITY,
    TRANSLUCENT_TERRAIN;

    /** True for the kinds drawn with the terrain vertex format. */
    public boolean isTerrain() {
        return this != ENTITY;
    }

    public boolean translucent() {
        return this == TRANSLUCENT_TERRAIN;
    }
}
```

`ProgramSelector`: add `"gbuffers_water"` to `GBUFFER_NAMES`, and choose the specific name with:

```java
        String specific = switch (kind) {
            case TERRAIN -> "gbuffers_terrain";
            case ENTITY -> "gbuffers_entities";
            case TRANSLUCENT_TERRAIN -> "gbuffers_water";
        };
```

`VertexLayout.of`: `return kind.isTerrain() ? new VertexLayout(kind, TERRAIN + TERRAIN_CONSTANTS, ...)` (the record's `kind` stays the kind asked for); `terrainQuadFetch()` gains an overload `terrainQuadFetch(DrawKind kind)` used by the compiler, the no-argument form delegating with `TERRAIN`. In `GlslRewriter`, every `layout.kind() == DrawKind.TERRAIN` becomes `layout.kind().isTerrain()` (the `wrapsMain` test, `declareAttributes`' `terrain` flag, and the vertex wrapper condition). The fragment `EPILOGUE` becomes:

```java
    private static final String EPILOGUE = """

        void main() {
            AFTERGLOW_SET_FRAGCOORD
            afterglow_main();
        #ifndef AFTERGLOW_NO_ALPHA_TEST
        #ifdef AFTERGLOW_ALPHA_TEST
            if (!(afterglow_out0.a > AFTERGLOW_ALPHA_TEST)) discard;
        #elif defined(ALPHA_CUTOUT)
            if (afterglow_out0.a < ALPHA_CUTOUT) discard;
        #endif
        #endif
        }
        """;
```

- [ ] **Step 5: `PackCompiler`: two stages**

1. `public static final GeometryStates.Blend KEEP_BLEND = new GeometryStates.Blend(false, "", "", "", "");` with the comment "Not a blend setting: the program keeps the blend state of the game's pipeline. Compared by identity."
2. `GbufferProgram` gains `List<GeometryStates.Blend> blends` last; `CompiledPack` gains `int[] translucentTargets` last. `compileShadow` builds its blends the same way as below with program name `shadow`.
3. In `compileGbuffers`, keep the selection loop over `DrawKind.values()` but collect targets per stage:

```java
        TreeSet<Integer> opaqueTargets = new TreeSet<>();
        TreeSet<Integer> translucentTargets = new TreeSet<>();
        ...
            for (int buffer : directives.drawBuffers()) {
                (kind.translucent() ? translucentTargets : opaqueTargets).add(buffer);
            }
        ...
        // Buffer 0 is the game's own target: attached in every stage that has a program.
        if (selected.keySet().stream().anyMatch(k -> !k.translucent())) {
            opaqueTargets.add(0);
        }
        if (selected.keySet().stream().anyMatch(DrawKind::translucent)) {
            translucentTargets.add(0);
        }
        int[] gbufferTargets = opaqueTargets.stream().mapToInt(Integer::intValue).toArray();
        int[] translucent = translucentTargets.stream().mapToInt(Integer::intValue).toArray();
```

4. In the per-program loop, `int[] stageTargets = kind.translucent() ? translucent : gbufferTargets;` replaces `gbufferTargets` for the slot computation and the "reads colour buffer N, which the gbuffer pass is writing" check. The depth check becomes:

```java
                boolean depthNow = slot == SamplerNames.DEPTH;
                boolean depthBefore = slot == SamplerNames.DEPTH_NO_TRANSLUCENTS;
                if (depthNow || (depthBefore && !kind.translucent())) {
                    throw new PackException("sampler " + sampler + " reads the depth buffer, which the gbuffer pass is writing",
                        fragmentFile, 0);
                }
```

5. `VertexLayout layout = VertexLayout.of(kind);` already serves the new kind; the terrain-only branches (`forms`, the quad-fetch rewrite, `readsBlockId`) test `kind.isTerrain()` and use `VertexLayout.terrainQuadFetch(kind)`.
6. Blend and alpha, right after `fragmentSource` is built:

```java
            GeometryStates states = pack.geometryStates();
            List<GeometryStates.Blend> blends = new ArrayList<>();
            for (int buffer : drawBuffers) {
                blends.add(states.blendFor(program.name(), buffer).orElse(KEEP_BLEND));
            }
            for (int buffer : states.bufferBlend().getOrDefault(program.name(), Map.of()).keySet()) {
                if (java.util.Arrays.stream(drawBuffers).noneMatch(b -> b == buffer)) {
                    String warning = "blend." + program.name() + " names colour buffer " + buffer + ", which the program does not write; ignored";
                    if (!warnings.contains(warning)) {
                        warnings.add(warning);
                    }
                }
            }
            Optional<GeometryStates.AlphaTest> alphaTest = states.alphaTestFor(program.name());
            if (alphaTest.isPresent()) {
                fragmentSource = withDefines(fragmentSource, alphaTest.get().off() ? "#define AFTERGLOW_NO_ALPHA_TEST\n"
                    : "#define AFTERGLOW_ALPHA_TEST " + alphaTest.get().greaterThan() + "\n");
            }
```

(`fragmentSource` must be a non-final local; `Float.toString(0.5f)` is `0.5`, which is what the test pins.)
7. `Gbuffers` gains the translucent targets; the fallback `new Gbuffers(List.of(), new int[0], false)` gains `new int[0]`; `new CompiledPack(` gets `gbuffers.translucentTargets()` last.

- [ ] **Step 6: `SamplerBudget`.** No change is needed if it iterates `pack.gbufferPrograms()`; confirm the new test passes.

- [ ] **Step 7:** Run `./gradlew :core:test`. Expected: the 9 new tests pass. Older tests that fail because a pack with a shared program now has a third program (`TRANSLUCENT_TERRAIN`), or because they asserted an exact program count, are updated to the new count with a ledger ruling each; the property they pin (which program serves terrain and entities) must still be asserted.

- [ ] **Step 8: Survey.** `AFTERGLOW_SURVEY_PACK=run/shaderpacks/ComplementaryReimagined_r5.9.3.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun`, then read `core/build/pack-survey.txt`. Expected: `gbuffers_water` among the programs with nothing stopping it. The survey compiles one program at a time, so also check the whole pack: add to `TranslucentStageTest` nothing, but run a one-off check that `PackCompiler.compile` on the zip gives `gbufferError() == null` and `translucentTargets()` of `{0, 3}` (a temporary test file, deleted after; record the result in the ledger).

- [ ] **Step 9: Commit** `Compile translucent terrain against its own stage of the main pass`.

---

### Task 4: The translucent stage in the game

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/VanillaMapping.java`, `PipelineVariants.java`, `PassRunner.java`, `GbufferPass.java`, `PackManager.java`, `mixin/GameRendererMixin.java`, `mixin/RenderSystemMixin.java`, `mixin/FrontendRenderPassMixin.java`

**Interfaces:**
- Consumes: `CompiledPack.translucentTargets()`, `GbufferProgram.blends()`, `PackCompiler.KEEP_BLEND`, `DrawKind.translucent()` (Task 3); the probe's answers (Task 1).
- Produces: nothing later tasks call.

- [ ] **Step 1: `VanillaMapping`.** Register `RenderPipelines.TRANSLUCENT_TERRAIN` and `TRANSLUCENT_TERRAIN_MULTIDRAW` as `DrawKind.TRANSLUCENT_TERRAIN`.

- [ ] **Step 2: `PipelineVariants` per stage.** The constructor becomes `PipelineVariants(CompiledPack pack, int generation, GpuFormat[] formats, boolean translucentStage)`; it keeps the programs whose `kind().translucent() == translucentStage` and uses `translucentStage ? pack.translucentTargets() : pack.gbufferTargets()` wherever it used `pack.gbufferTargets()`. Shader identifiers get a stage suffix (`"g" + generation + (translucentStage ? "/translucent/" : "/gbuffers/") + ...`) so the two sets never share a name. In `build`:
  - the quad-fetch condition tests `kind.isTerrain()` and the multi-draw pipeline of that kind (`SOLID`/`CUTOUT` multi-draw for `TERRAIN`; `TRANSLUCENT_TERRAIN_MULTIDRAW` for `TRANSLUCENT_TERRAIN` only if the probe found offset 0, otherwise never);
  - for a program's written slots the colour target state takes the pack's blend:

```java
    /** The blend state for one written attachment: the pack's when it set one, else what the game's pipeline has. */
    private static Optional<BlendFunction> blendOf(GeometryStates.Blend setting, Optional<BlendFunction> vanilla) {
        if (setting == PackCompiler.KEEP_BLEND) {
            return vanilla;
        }
        if (setting.off()) {
            return Optional.empty();
        }
        return Optional.of(new BlendFunction(BlendFactor.valueOf(setting.srcColor()), BlendFactor.valueOf(setting.dstColor()),
            BlendFactor.valueOf(setting.srcAlpha()), BlendFactor.valueOf(setting.dstAlpha())));
    }
```

  Slot 0 keeps the game's format and write mask and takes `blendOf(blendFor(program, targets[0]), base.blendFunction())`; a written extra slot takes `blendOf(setting, base.blendFunction())` (so a translucent program without a `blend` line blends its extra buffers as the game blends the frame, which is OptiFine's behaviour for translucent programs); an unwritten slot stays `WRITE_NONE`. `blendFor(program, buffer)` looks the buffer up in `program.drawBuffers()` and returns the entry of `program.blends()` at that index, or `KEEP_BLEND`.
  - `ShadowVariants` applies `blendOf` the same way for its two targets (make the helper package-private and static).

- [ ] **Step 3: `PassRunner`.**
  - Two variant sets: `variants` (opaque) and `translucentVariants` (null when `pack.translucentTargets().length == 0`), both warmed in `init()` and closed in `close()`. `public VariantSource variants(boolean translucentStage)`; the existing `variants()` stays for the opaque stage.
  - `public boolean hasTranslucentStage()`.
  - `used[buffer] = true` for every translucent target, beside the existing loop over `pack.gbufferTargets()`.
  - `attachExtras(RenderPassDescriptor.Builder descriptor, GpuTextureView mainColor, boolean clear, boolean translucentStage)` attaches `frontView[target]` for slots 1.. of the chosen stage's target list. Never clears in the translucent stage.
  - `void captureDepthBeforeTranslucents(CameraRenderState camera)`: what `runDeferred` does today when `!late` (`captureDepth(camera, depthPreView); depthPreValid = true;`), callable on its own. `runDeferred` uses it.
  - `bindGbufferSamplers`: add, before the final `else`, `else if (buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS) { pass.setUniform(sampler, depthPreValid ? depthPreView : blackView, nearest); }` and let `buffer == 0` fall to black as today (core refuses it).
  - The "Compiled N pipeline variants" log line names the stage, so the cost of the second set is visible.

- [ ] **Step 4: `GbufferPass`.** A `private static boolean translucentStage;` set false in `open` and `close`, true once `beforeTransparency` has reopened with the translucent attachments. `public static VariantSource variants()` returns `active == null ? null : active.variants(translucentStage && active.hasTranslucentStage())`. `beforeTransparency` splits when `packs.wantsDeferred() || packs.wantsTranslucentStage()`:

```java
        pass.close();
        packs.beforeTranslucents();      // deferred programs when there are any, else only the depth capture
        ...
            if (active != null) {
                translucentStage = active.hasTranslucentStage();
                active.attachExtras(descriptor, color, false, translucentStage);
            }
```

On the fallback path (`catch`), `translucentStage = false` and `active = null` as today.

- [ ] **Step 5: `PackManager`.**
  - `public boolean wantsTranslucentStage()`: `runner != null && config.enabled && runner.hasTranslucentStage() && runner.buffersReady() && frameCamera != null`.
  - `public void beforeTranslucents()`: calls `runDeferred()` when `wantsDeferred()`, otherwise `runner.captureDepthBeforeTranslucents(frameCamera)` inside the same `try`/`failDuringFrame` pattern.
  - `public boolean forcesClassicTransparency()`: `runner != null && config.enabled && runner.hasTranslucentStage()`; sets `classicHookSeen = true` when called.
  - In `afterLevel`, once: `if (runner != null && config.enabled && runner.hasTranslucentStage() && !classicHookSeen)` warn "The transparency hook did not run; translucent terrain is drawn by the game and the pack's water program is not used".

- [ ] **Step 6: Mixins.**

`GameRendererMixin`:

```java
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
```

`RenderSystemMixin` and `FrontendRenderPassMixin`: where they take `GbufferPass.active.variants()` / `runner.variants()`, take `GbufferPass.variants()`.

- [ ] **Step 7:** `./gradlew build`. Expected: BUILD SUCCESSFUL, all core tests pass.

- [ ] **Step 8: The test pack on Vulkan, improved transparency on in the options.**

```bash
grep improvedTransparency run/options.txt        # must say true
cp -r testpacks/afterglow-water-test run/shaderpacks/
bash .superpowers/sdd/shot.sh s8-water-vk vulkan afterglow-water-test "Loaded pack|failed" 12 "-Dafterglow.screenshotCompare=true"
```

Read both pictures. Expected with the pack on: zero errors; water is opaque turquoise near shores shading to deep blue over deep ground, dimmed in vertical stripes, with thin horizontal see-through slits. With the pack off (the `-off` picture): the game's own water, no errors in the log after the switch (Review Focus 4). If the saved view has no water, find one: `-Dafterglow.screenshotPitch=` to look down, or record in the ledger that the view lacks water and ask the user to stand by water before Task 5; the log's stage line ("Compiled N pipeline variants ... translucent") and zero errors are then the evidence for this step and the picture check moves to Task 5.

If water is wrong, debug systematically, one hypothesis at a time: (a) water missing entirely: the translucent pipelines are not served by the translucent variant set (log which set `GbufferPass.variants()` returns at the first translucent bind); (b) colours not following depth: `depthtex1` is bound black (`depthPreValid` false: the capture did not run without deferred programs); (c) no stripes: `colortex4` sampled from the wrong texture of the front/back pair.

- [ ] **Step 9: The test pack on OpenGL.** `bash .superpowers/sdd/shot.sh s8-water-gl opengl afterglow-water-test "Loaded pack|failed" 12`. Expected: as Step 8.

- [ ] **Step 10: Regression.** Each as `bash .superpowers/sdd/shot.sh NAME BACKEND PACK "Loaded pack|failed" 10`: `afterglow-test`, `afterglow-gbuffers-test`, `afterglow-terrain-test`, `afterglow-deferred-test`, `afterglow-gbuffer-textures-test`, `afterglow-frontend-test`, `afterglow-shadow-test` on Vulkan; `afterglow-terrain-test` and `afterglow-shadow-test` on OpenGL; `afterglow-broken`. Expected: each loads with zero errors (broken fails with its message). Read the pictures of the deferred, shadow and gbuffers packs. For a pack with no translucent program (`afterglow-terrain-test`), confirm from the log that only one variant set was compiled: the game keeps its own transparency path.

- [ ] **Step 11: Commit** `Draw translucent terrain with the pack's program in its own stage`. The message body records the probe's answers.

---

### Task 5: Complementary's water, the README, and what it costs

**Files:** `README.md`

- [ ] **Step 1: Complementary at defaults on Vulkan.** `bash .superpowers/sdd/shot.sh s8-comp vulkan ComplementaryReimagined_r5.9.3.zip "Loaded pack|failed" 25 "-Dafterglow.screenshotCompare=true"`. Read the log (programs, variant counts and times for both stages, warnings) and both pictures. Expected: loads with its water program, no errors. If the view has no water, say so and use what views can be had unattended (`screenshotPitch`); the user's look at water in motion is then the outstanding check. If it loads "without its gbuffer programs", find why: a defect of this slice is fixed with a failing core test first; a need outside this slice is recorded for the README.

- [ ] **Step 2: Shadows off and OpenGL.** `EXTRA='"options": {"SHADOW_QUALITY": "-1"}'` on Vulkan and on OpenGL: loads, no errors. Complementary at defaults on OpenGL: still refused with the texture-unit message, the game keeps running.

- [ ] **Step 3: Frame times, back to back** (three log windows each, `-Dafterglow.frameTimes=true`, `run4.sh` then wait for the lines): Complementary at defaults; the same with the pack switched off (`ENABLED=false`). Record them with the first-frame freeze (the two "Compiled N pipeline variants" times).

- [ ] **Step 4: README.** Status paragraph (slice 8; translucent terrain; classic transparency while such a pack runs). "Trying real packs": water joins what the pack draws, described from the pictures; the list of what the game still draws loses water; the numbers from Step 3; what still differs (reflections that need `colortex8`, translucent entities, the override of improved transparency). "Use" or "Build": one line on `blend`/`alphaTest` support and one on `testpacks/afterglow-water-test`. Say only what the pictures and logs show.

- [ ] **Step 5:** Leave the dev config on Complementary, Vulkan, no options; close the game. `./gradlew build`: all tests pass (state the count). Commit `Record the slice 8 pack trial and update the README`.

- [ ] **Step 6: Hand over** with what is on screen, the numbers, what remains, and the checks only the user can do (water in motion and from below the surface; F10 twice and F9 once). Then the execution method's end-of-branch review.
