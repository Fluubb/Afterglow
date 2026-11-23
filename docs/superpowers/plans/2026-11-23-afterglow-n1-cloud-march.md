# Afterglow N1: Cumulus cloud march as a native pass — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the built-in pack's `deferred1_a.csh` (Cumulus march) and `deferred1_b.csh` (its history) with
one native Slang pass, `cloudmarch`. Prove on llvmpipe that it gives the same bits as the pack's own GLSL.

**Architecture:**
- **Core:** `core` learns the pass contract (`PassCatalog`, `NativePasses`) and a per-pass uniform block
  (`CloudFrame`).
- **Host:** the native host gains a stage that runs just before a named pack program, and game textures as inputs.
- **Pass:** the pass is a line-for-line Slang port of the GLSL it reaches.
- **Proof:** a device test runs the pack's real GLSL (compiled as the mod compiles it) and the Slang pass side by
  side over several frames, and compares the bits.

**Tech Stack:** Java 25, Gradle, Slang 2026.22 (pinned), LWJGL Vulkan and shaderc, JUnit 5, Mesa llvmpipe.

**Spec:** `docs/superpowers/specs/2026-11-23-afterglow-n1-cloud-march-design.md` (Step A only). Read it first.
Parent: `docs/superpowers/specs/2026-11-12-afterglow-slang-foundation-design.md`.

## Global Constraints

- Vulkan only.
- Every hook is optional, and failures degrade rather than crash.
- Mood options stay uniforms and apply without a reload. Third-party packs behave as before.
- The built-in pack still reads as a normal Iris-format pack. Afterglow keys are `afterglow.pass.cloudmarch.*`, and
  Iris and OptiFine ignore them.
- Native-pass sources live in `src/main/passes/`. Only `.spv` and `.json` ship.
  - After changing a pass, run `./gradlew syncPassFixtures` and commit `core/src/test/resources/passfixtures`.
  - `./gradlew check` fails when those manifests are stale.
- Each Slang function names its GLSL original (file and function) in a comment, and each GLSL original names its
  copy.
- Port line for line: the same order of operations and the same constants. No "cleanups" before Task 9.
- Report verification honestly, using `CLAUDE.md`'s categories. Here that is "run on a software Vulkan device in a
  test" until the game is run on a GPU. Commit messages and docs say exactly that.
- **Device test target: identical bits.** A tolerance is allowed only for a difference traced to slangc and glslang
  compiling the same expression differently. It must be written in the test with its cause, and reported to the
  user before the task is called done.
- Commit messages end with the session's attribution lines and never name a model.

## Review Focus

1. **The pack's images are remade empty on a resize or reload.** The pass must fetch image views every frame, as
   `CloudGroundPass` does, and the history must restart cleanly. Test: Task 7, `historyRestartsWhenImagesAreRemade`.
2. **NaN or Inf in last frame's history** must reset that texel, as the GLSL does. Test: Task 5,
   `aNanHistoryResetsLikeTheGlsl`.
3. **The Nether and the End** must never run the pass; the GLSL programs were off there. Test: Task 2,
   `cloudMarchIsDroppedOutsideTheOverworld`.
4. **An image that is missing or the wrong shape at run time** turns the pass off with a reason and leaves the
   history empty. It must not crash or leave stale clouds. Test: Task 7, `aMissingImageTurnsThePassOff`.
5. **A pass that fails while running** leaves Cumulus empty until a reload. That is allowed by the spec, but the
   player must be told: `takeNewFailures` must surface it. Test: Task 8, `aFailedCloudMarchIsReported`, a host-level
   test with a stub pass that throws.
   - The same applies to a pass the device can't make at load (pipeline creation fails after the pack compiled with
     `AFTERGLOW_PASS_CLOUDMARCH` defined).
   - The spec's 2D-noise fallback covers only passes refused in core: not asked for, or wrong image shapes.
   - Record this narrowing in the progress doc (Task 10).

---

## File map

| File | Responsibility |
|---|---|
| `core/.../PassCatalog.java` (modify) | `CLOUD_MARCH`, `Stage.BEFORE_PROGRAM`, inputs, shape checks |
| `core/.../NativePasses.java` (modify) | parse `before`, `resolution`, `quality`, `distance`; drop outside overworld |
| `core/.../CloudFrame.java` (create) | the cloud pass's std140 block: offsets, `write` |
| `core/src/testFixtures/.../TestPacks.java` (create, moved) | vanilla stand-in includes, built-in macros, pack compile helper, shared by core and mod tests |
| `src/main/passes/cloudmarch/*.slang` (create) | the port: `frame`, `sky`, `fog`, `common`, `cumulus`, `ground`, `march`, `mountain`, `temporal`, `cloudmarch` (entries) |
| `src/main/passes/passes.properties` (modify) | `cloudmarch.march`, `cloudmarch.history` |
| `src/passfixtures/cloudmarch/deferred1_a.csh`, `deferred1_b.csh` (create, copied from the pack) | the GLSL reference |
| `src/main/java/.../vulkan/passes/NativePass.java` (modify) | `before()`, `Context.textures`, `Values.state/custom/slots` |
| `src/main/java/.../vulkan/passes/SpirvPasses.java` (modify) | `dispatchBefore(program, …)` |
| `src/main/java/.../vulkan/passes/PassImage.java` (modify) | 3D images (tests and pass-owned) |
| `src/main/java/.../vulkan/passes/CloudMarchPass.java` (create) | the pass on the host |
| `src/main/java/.../PassRunner.java` (modify) | call `dispatchBefore`, give textures, make the pass |
| `src/test/.../vulkan/passes/PackComputeReference.java` (create) | runs a pack compute program as the mod compiles it |
| `src/test/.../vulkan/passes/CloudCases.java` (create) | synthetic frames, inputs and cases |
| `src/test/.../vulkan/passes/CloudMarchDeviceTest.java` (create) | the proof |
| pack `shaders.properties`, `lib/settings.glsl`, `lib/clouds/*.glsl` (modify); `deferred1_a/_b.csh` and their `world-1/`, `world1/` stubs (delete) | the pack switch-over |
| `CLAUDE.md`, `docs/superpowers/plans/2026-11-23-afterglow-n1-cloud-march-progress.md` (create) | status, measurement table |

---

### Task 1: Shared test fixtures for pack compiles

**Files:**
- Create: `core/src/testFixtures/java/dev/afterglow/core/TestPacks.java`
- Delete: `core/src/test/java/dev/afterglow/core/VanillaStandIns.java` (its contents move into `TestPacks`)
- Modify: `core/build.gradle` (`java-test-fixtures` plugin), root `build.gradle`
  (`testImplementation testFixtures(project(':core'))`), `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`
  (use `TestPacks`), and every other user of `VanillaStandIns` (`grep -rl VanillaStandIns core/src/test`).

**Interfaces:**
- Produces (public):
  - `TestPacks.INCLUDES : Map<String,String>`
  - `TestPacks.builtinMacros() : Map<String,String>` (today's `BuiltinPackTest.macros()`)
  - `TestPacks.compile(Path packRoot, String dimension, Map<String,String> options) : PackCompiler.CompiledPack`
    (today's `BuiltinPackTest.compile` body, with the same `assertNull` checks and an empty-warnings check)
  - `TestPacks.builtinRoot() : Path` (from the `afterglow.builtin` system property)
- The root project's `test` task gets `systemProperty 'afterglow.builtin', …` as `core/build.gradle` sets it.

- [ ] **Step 1:** Move the code and point `BuiltinPackTest` and the other users at `TestPacks`.
- [ ] **Step 2:** Run `./gradlew :core:test`. Expected: PASS, with the same test count as before the move.
- [ ] **Step 3:** Run `./gradlew compileTestJava`. Expected: the mod's tests compile against `TestPacks`.
- [ ] **Step 4:** Commit: "Share the pack-compile test helpers between core and the mod's tests".

---

### Task 2: The cloudmarch contract in core

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/PassCatalog.java`, `core/src/main/java/dev/afterglow/core/NativePasses.java`
- Test: `core/src/test/java/dev/afterglow/core/NativePassesTest.java`

**Interfaces:**
- Produces:
  - `PassCatalog.CLOUD_MARCH = "cloudmarch"`, added to `names()`.
  - `PassCatalog.Stage.BEFORE_PROGRAM`, and `stage("cloudmarch") == BEFORE_PROGRAM`.
  - `PassCatalog.inputs("cloudmarch") == List.of("rawd", "hist0", "hist1", "histd0", "histd1", "noise", "smooth")`.
  - `NativePasses.PassRequest` gains `String before`. The old constructors give `null`.
  - Constants for cloudmarch: `RESOLUTION`, from `resolution` (1, 2 or 3; default 2); `QUALITY`, from `quality`
    (1 to 4; default 2); `DISTANCE`, from `distance` (one of 1000, 2000, 3000, 4000, 6000, 8000; default 4000).
- Shape checks (`outputProblem` / `inputProblem`), where *scale* is 0.25, 0.5 or 1.0 for `RESOLUTION` 1, 2 or 3:

  | Key | Required |
  |---|---|
  | output, hist0, hist1 | 2D rgba16f, relative, at *scale* |
  | rawd, histd0, histd1 | 2D r32f, relative, at *scale* |
  | noise | 3D rgba8, 129×129×129 |
  | smooth | 2D r32f, 128×128 |
  | hist\*, histd\*, noise | not cleared |

  The scale check needs the request's constants. Pass `RESOLUTION` in, or check it in `checkedPasses` (builder's
  choice).
- Dropping and turning off:
  - `before` is required for cloudmarch. Without it: warning `"... cloudmarch.before is missing: it names the program
    the pass runs before"` and the pass is off.
  - Outside the overworld (dimension `minecraft:the_nether` or `minecraft:the_end`, or macro `NETHER`/`END`
    defined), the cloudmarch request is dropped quietly, with no warning.
  - A `before` naming a program the pack doesn't have is checked in the mod (Task 8), not here.

- [ ] **Step 1: Write failing tests** in `NativePassesTest`:
  - `cloudMarchIsParsedWithItsInputsConstantsAndProgram`: the spec §1 block, with `CLOUD_RESOLUTION=1`,
    `CLOUD_QUALITY=3`, `CUMULUS_DISTANCE=6000` as macros. Expect a request with
    `before == "deferred1"`, constants `{RESOLUTION=1, QUALITY=3, DISTANCE=6000}`, and all seven inputs.
  - `cloudMarchConstantsDefaultWhenOutOfRange`: `quality=7` gives a warning and `QUALITY=2`.
  - `cloudMarchWithoutBeforeIsOff`.
  - `cloudMarchIsDroppedOutsideTheOverworld`: for `minecraft:the_nether` and `minecraft:the_end`, the passes are
    empty and the warnings are empty.
  - `cloudMarchShapes`: one case per row of the table above, giving the exact `outputProblem`/`inputProblem` text,
    plus one good case giving `null`. Include a half-scale image under `RESOLUTION=1`, which must be refused.
- [ ] **Step 2:** Run `./gradlew :core:test --tests '*NativePassesTest*'`. Expected: FAIL (no `cloudmarch`).
- [ ] **Step 3:** Implement as listed under Interfaces.
- [ ] **Step 4:** Run `./gradlew :core:test`. Expected: PASS.
- [ ] **Step 5:** Commit: "Add the cloudmarch pass contract to core: inputs, constants, shapes, before-program stage".

---

### Task 3: `CloudFrame` and the Slang frame module

**Files:**
- Create: `src/main/passes/cloudmarch/frame.slang`, `src/main/passes/cloudmarch/cloudmarch.slang` (entries as stubs
  that read every frame member, so none is dropped; see the F checkpoint, friction 3 and 4),
  `core/src/main/java/dev/afterglow/core/CloudFrame.java`
- Modify: `src/main/passes/passes.properties`
- Test: `core/src/test/java/dev/afterglow/core/CloudFrameTest.java`; fixtures under
  `core/src/test/resources/passfixtures/passes/cloudmarch/`

**Interfaces:**
- **`frame.slang`:** `struct CloudFrame` at `[[vk::binding(0, 0)]]`. Members:
  - Standard values: `viewSize` (w, h, 1/w, 1/h), `near`, `far`, `frameCounter` (int), `frameTimeCounter`,
    `worldSeconds` (= `afterglowWorldSeconds`), `worldTime` (int), `worldDay` (int), `rainStrength`, `wetness`,
    `thunderStrength`, `isEyeInWater` (int), `eyeBrightnessSmooth` (int2), `cloudHeight`;
    `cameraPosition`, `previousCameraPosition`, `sunPosition`, `shadowLightPosition`, `upPosition`, `fogColor`
    (float3 each); `gbufferModelViewInverse`, `gbufferProjection`, `gbufferProjectionInverse`,
    `gbufferPreviousModelView`, `gbufferPreviousProjection` (float4x4, column-major as the GLSL has them).
  - Every custom uniform in the spec's list as float4, named as in the pack (`agClouds`, `agCumulus`, …).
- **`CloudFrame`** (core):
  - `SIZE`
  - `OFFSETS : Map<String,Integer>`
  - `static void write(ByteBuffer out, FrameState state, int renderWidth, int renderHeight, float[] custom,
    Map<String,Integer> slots)`
  - Values come from the same `FrameState` readers `UniformLayout` uses, so they are identical to the reference's
    block. Custom uniforms copy all four components from the pool. A missing one is 0.
- **`passes.properties`:** `cloudmarch.march = cloudmarch/cloudmarch.slang` and
  `cloudmarch.history = cloudmarch/cloudmarch.slang`.

- [ ] **Step 1: Write the failing test** `CloudFrameTest`, after `PassFrameTest`:
  - `offsetsMatchTheGeneratedBlock`: every `OFFSETS` entry equals the manifest's member offset in
    `passes/cloudmarch/march.json`, and the counts are equal.
  - `writesEveryMemberFromTheSameReadersAsTheUniformBlock`: for a sample `FrameState` (from `UniformLayoutTest`),
    each scalar and vector member's bytes equal `UniformLayout.STANDARD`'s bytes for that uniform.
  - `customUniformsCarryAllFourComponents`.
  - `aMissingCustomUniformIsZero`.
- [ ] **Step 2:** Run `./gradlew syncPassFixtures :core:test --tests '*CloudFrameTest*'`. Expected: FAIL (no
  `CloudFrame`).
- [ ] **Step 3:** Implement `CloudFrame.write`.
- [ ] **Step 4:** Run `./gradlew syncPassFixtures check`. Expected: PASS, with `spirv-val` clean if it's on the `PATH`.
- [ ] **Step 5:** Commit, including the new fixtures: "Add the cloud march's frame block, checked against its SPIR-V".

---

### Task 4: Run the pack's own compute programs in a device test

**Files:**
- Create: `src/passfixtures/cloudmarch/deferred1_a.csh` and `deferred1_b.csh` (byte-for-byte copies of the pack's
  files; the pack keeps its copies until Task 8)
- Create: `src/test/java/dev/afterglow/mod/vulkan/passes/PackComputeReference.java`,
  `src/test/java/dev/afterglow/mod/vulkan/passes/CloudCases.java`
- Modify: `src/main/java/dev/afterglow/mod/vulkan/passes/PassImage.java` (3D),
  `src/test/java/dev/afterglow/mod/vulkan/passes/VulkanHarness.java` (repeat sampler, upload and download of any
  format and depth)
- Test: `src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java`

**Interfaces:**
- Consumes: `TestPacks` (Task 1).
- Produces:
  - `PassImage(PassDevice, VkCommandBuffer, String name, int format, int width, int height, int depth)`. The 2D
    constructor delegates with `depth = 1`.
  - `VulkanHarness.repeatSampler()`, `upload(PassImage, ByteBuffer)` and `download(PassImage) : ByteBuffer`.
  - `PackComputeReference.compileBuiltinWithFixtures(Map<String,String> options) : PackCompiler.CompiledPack`
    - Copies `TestPacks.builtinRoot()` to a temp dir.
    - Overlays `src/passfixtures/cloudmarch/*.csh` into `shaders/`.
    - Re-adds the `program.*deferred1_a/_b.enabled` lines Task 8 removes, so the reference keeps working after the
      switch-over. How is the builder's choice; a properties overlay file is fine.
    - Compiles through `TestPacks.compile`.
  - `PackComputeReference.Program load(PackCompiler.ComputeProgram program, ImageDirectives images)`
    - Compiles with shaderc using the options `ComputePrograms.spirv` uses.
    - Builds the layouts by the mod's rules:
      - set 0: binding 0 is the uniform block; binding 1+i is a combined image sampler for `program.samplers()[i]`;
      - set 1: for pack image index *k*, a storage image at 2*k* and its sampler at 2*k*+1;
      - storage buffers as `PackImages.bufferBinding`.
  - `void Program.dispatch(VkCommandBuffer, ByteBuffer uniformBlock, Map<String, Descriptor.Sampled> samplers,
    Map<String, PassImage> images, int renderWidth, int renderHeight)`
    - Group counts come from `program.dispatch()`, as the mod computes them.
    - Ends with `SpirvPasses.barrier`.
  - `CloudCases`:
    - `record Case(String name, int resolution, int quality, float mountain, float thunder, float sunAngle)`
    - `static List<Case> all()`: every (resolution 1–3 × quality 1–4) with mountain 1, thunder 0 and noon, plus
      four extras at resolution 2, quality 2: mountain 0; thunder 0.8; dawn (sunAngle for `worldTime` 23500);
      dawn with mountain.
    - `static Map<String,String> options(Case)`: `CLOUDS=4`, `CLOUD_RESOLUTION`, `CLOUD_QUALITY`,
      `MOUNTAIN_CLOUDS` and `SHADOWS`.
    - `static FrameState frame(Case, int frameIndex, Vector3f camera, FrameState previous)`: a 67×41 render (odd
      on purpose). Projection is 70° with near 0.05 and far 256. The camera looks along +x, pitched 10° up.
      `frameCounter = frameIndex`. A `GameValues` gives the thunder and rain.
    - `static ByteBuffer depth(int width, int height)`: r32f, holding sky (1.0) over the top third, a hill whose
      edge crosses the middle, far land at the bottom, and one 4×4 block entirely of near land.
    - `static ByteBuffer smoothGround()`: 128×128 r32f with a mountain bump (peak height 160 + 64) at the camera's
      column.
  - Input images per case:
    - noise volume (129³ rgba8), baked by running the pack's `shadowcomp1` through `PackComputeReference` with a
      zeroed `cloud_flags_img`;
    - `noisetex` from `textures/cloud_noise.png`, uploaded as rgba8 with the repeat sampler;
    - depth and ground as above.

- [ ] **Step 1: Write the failing test** `CloudMarchDeviceTest.theReferenceRunsCleanly`:
  - For the case "Half, Medium, noon", run the reference `deferred1_a` then `deferred1_b` for 2 frames.
  - Assert no validation-layer errors (as `CloudGroundDeviceTest.noValidationErrors`).
  - Assert that `cloud_raw_img` has at least one texel with alpha > 0.05 and at least one sky texel with alpha 0.
  - Assert that `cloud_rawd_img` holds -1 in the near-land block.
  - Skipped without a device, unless `-PrequireVulkan`.
- [ ] **Step 2:** Run `./gradlew test --tests '*CloudMarchDeviceTest*'`. Expected: FAIL (classes missing).
- [ ] **Step 3:** Implement `PassImage` 3D, the `VulkanHarness` additions, `PackComputeReference` and `CloudCases`.
- [ ] **Step 4:** Run the test. Expected: PASS on llvmpipe. If this machine has no Vulkan device, install
  `mesa-vulkan-drivers vulkan-validationlayers spirv-tools` as `CLAUDE.md` says.
- [ ] **Step 5:** Commit: "Run the built-in pack's cloud march GLSL on a Vulkan device in tests, as the reference".

---

### Task 5: The history entry in Slang, proven alone

**Files:**
- Create: `src/main/passes/cloudmarch/temporal.slang` (from `lib/clouds/temporal.glsl`: Bayer order, history
  weight, `cloudLowUv`, `cloudLowCoord`, `cloudHasDistance`, `cloudPreviousUv`)
- Modify: `src/main/passes/cloudmarch/cloudmarch.slang` (`history` entry, a port of `deferred1_b.csh` `main`)
- Modify: `lib/clouds/temporal.glsl` and `deferred1_b.csh` in the pack and in `src/passfixtures/cloudmarch/`:
  comments naming the Slang copy only
- Test: `CloudMarchDeviceTest`

**Interfaces:**
- **Bindings of `history`:**

  | Binding | Kind | Notes |
  |---|---|---|
  | `frame` | uniform | |
  | `depth` | sampled | read with `Load`, as `texelFetch` |
  | `raw`, `rawd` | storage | read |
  | `histOut`, `histdOut` | storage | this frame's pair |
  | `histIn` | sampled | bilinear, last frame's pair |
  | `histdIn` | sampled | texel reads |

- **Parity:** the host binds `hist0`/`histd0` as Out when `frameCounter` is even, else `hist1`/`histd1`; In is the
  other pair. This replaces the shader's own `frameCounter & 1` choice. The result is the same.
- **Specialisation constant:** `RESOLUTION` gives `CLOUD_STEP` and `CLOUD_HISTORY_WEIGHT`, as `temporal.glsl` does.
- **Test helper:** `CloudMarchDeviceTest.history(Case, Inputs, frames, cameraPath) : List<Outputs>`, which runs the
  port through `SpirvPasses.pipeline("cloudmarch", "history", constants)`.

- [ ] **Step 1: Write failing tests:**
  - `historyGivesTheSameBitsAsTheGlsl`: for each resolution, feed identical `cloud_raw_img`/`cloud_rawd_img`
    contents (taken from the reference `deferred1_a`) to the reference `deferred1_b` and to the port, over
    8 frames:
    - frames 0–3: camera still;
    - frames 4–6: camera moving 0.7 blocks a frame along +z;
    - frame 7: camera jumped 40 blocks (reset).

    Compare `histOut`/`histdOut` with the reference's written pair after every frame, as raw 32-bit words. Report
    the first differing texel, the channel and the count.
  - `aNanHistoryResetsLikeTheGlsl`: before frame 2, write NaN into one texel of last frame's history in both runs;
    the bits must still match.
- [ ] **Step 2:** Run. Expected: FAIL (no `cloudmarch.history` in the build).
- [ ] **Step 3:** Port `deferred1_b.csh` `main` and what it reaches in `temporal.glsl`, line for line.
- [ ] **Step 4:** Run `./gradlew syncPassFixtures test --tests '*CloudMarchDeviceTest*'`. Expected: PASS, with
  identical bits. If not, follow the tolerance rule in Global Constraints and stop to report.
- [ ] **Step 5: Mutation check (by hand, not committed):**
  - Change `CLOUD_HISTORY_WEIGHT` 0.12 → 0.13 in the Slang. Run, and expect FAIL. Revert.
  - Note the result in the commit message.
- [ ] **Step 6:** Commit with fixtures: "Port the Cumulus history to the cloudmarch pass; same bits as deferred1_b
  on llvmpipe".

---

### Task 6: The march entry without the mountain band, proven

**Files:**
- Create in `src/main/passes/cloudmarch/`:
  - `sky.slang` and `fog.slang`: the functions of `lib/sky.glsl` and `lib/fog.glsl` that the Cumulus march reaches;
  - `common.slang`: from `lib/clouds/common.glsl`;
  - `cumulus.slang`: the `CUMULUS_NOISE_3D` and `CLOUD_LOWRES` branch of `lib/clouds/cumulus.glsl`, with lightning;
  - `ground.slang`: the read side of `lib/clouds/ground.glsl`;
  - `march.slang`: `lib/clouds/march.glsl` with Cumulus's defines from `lib/clouds.glsl` lines 22–36.
- Modify: `cloudmarch.slang` (`march` entry: `deferred1_a.csh` `main`, without the `CLOUD_GROUND` band block)
- Modify: the GLSL originals: comments naming each copy only
- Test: `CloudMarchDeviceTest`

**Interfaces:**
- **Bindings of `march`:**

  | Binding | Kind |
  |---|---|
  | `frame` | uniform |
  | `depth` | sampled |
  | `noise2d` | sampled, repeat |
  | `noise3d` | sampled, linear clamp |
  | `ground` | sampled, the smooth map |
  | `raw`, `rawd` | storage |

- **Specialisation constants:** `RESOLUTION`, `QUALITY`, `DISTANCE`. They stand in for `CLOUD_RESOLUTION`,
  `CLOUD_QUALITY` and `CUMULUS_DISTANCE` everywhere those macros are read, including loop bounds and
  `CLOUD_LIGHT_READS`.
- **Mountain switch:** a fourth constant, `MOUNTAIN` (0 or 1), stands in for `CLOUD_GROUND`'s band. In this task the
  port is always built with `MOUNTAIN=0`, and the test cases use `MOUNTAIN_CLOUDS=0`. Cloud Wrap still applies:
  `cumulus.glsl` reads the ground map whenever `CLOUD_GROUND` is defined.
  - The test sets `MOUNTAIN_CLOUDS=0` on the pack side. `CLOUD_GROUND` stays defined, so the GLSL reads the ground
    for wrapping; only the band is off.
  - Check `mountain.glsl`'s gate (`agMountain`, `MOUNTAIN_CLOUDS`). If the band reads zero there, `MOUNTAIN=0` on
    the Slang side matches. If the band is compiled out some other way, mirror that exactly.

- [ ] **Step 1: Write failing tests:**
  - `marchGivesTheSameBitsAsTheGlsl`: every `CloudCases.all()` case with `mountain == 0`, plus each
    (resolution × quality) pair run with `MOUNTAIN_CLOUDS=0`.
    - Run 4 frames still and 3 frames moving.
    - Compare `raw` and `rawd` with the reference `deferred1_a` after each frame.
    - Then run each side's own history (reference `deferred1_b`, port `history`) and compare those too.
  - `thunderAndDawnMatch`: the thunder 0.8 and dawn cases.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Port, module by module, line for line. Include only what the march reaches (trace from
  `cloudsTo`).
- [ ] **Step 4:** Run with `syncPassFixtures`. Expected: PASS, with identical bits. If not, apply the tolerance rule
  and stop to report.
- [ ] **Step 5: Mutation checks** (by hand, each reverted). Each must FAIL:
  - Swap two entries of the Bayer table.
  - Change one cumulus shape constant (e.g. the 1.15 in `cumulusLayerTop`).
  - Change `CLOUD_LIGHT_READS` for Medium.

  Note the results in the commit message.
- [ ] **Step 6:** Commit with fixtures: "Port the Cumulus march to the cloudmarch pass (without the mountain band);
  same bits as deferred1_a on llvmpipe".

---

### Task 7: The mountain band, and host-facing failure cases

**Files:**
- Create: `src/main/passes/cloudmarch/mountain.slang` (from `lib/clouds/mountain.glsl`)
- Modify: `cloudmarch.slang` (the band block of `deferred1_a.csh`, under `MOUNTAIN=1`)
- Create: `src/main/java/dev/afterglow/mod/vulkan/passes/CloudMarchPass.java`
- Modify: `NativePass.java`, `SpirvPasses.java`
- Test: `CloudMarchDeviceTest`

**Interfaces:**
- **`NativePass`:**
  - `default String before() { return null; }`
  - `Context` gains `PassTextures textures`, where `interface PassTextures { Descriptor.Sampled sampled(String
    name); }`. It returns null when there is no such texture. The existing constructors pass `name -> null`.
  - `Values` gains `FrameState state`, `float[] custom` and `Map<String,Integer> slots`. `Values.NONE` has null,
    an empty array and an empty map.
- **`SpirvPasses.dispatchBefore(String program, NativePass.Context context, NativePass.Timer timer)`:** records each
  pass with `stage() == BEFORE_PROGRAM && program.equals(before())`, timed as `native:<name>`, with the same
  turn-off-on-throw handling as `dispatch`.
- **`CloudMarchPass(PassRequest request, SpirvPasses host, PassOutputs outputs)`:**
  - **Pipelines:** `march` and `history`, from `request.constants()` plus `MOUNTAIN`. `MOUNTAIN` is 1 unless the
    request says otherwise; the pack switches the band with its `MOUNTAIN_CLOUDS` uniform, as today.
  - **Frame block:** owns a device-local uniform `PassBuffer` of `CloudFrame.SIZE`. Each `record()` updates it with
    `vkCmdUpdateBuffer` from `CloudFrame.write(…, context.values().state(), …)`, then a barrier.
  - **Order in `record()`:**
    1. Fetch every image view by name from `outputs`, as `CloudGroundPass.view` does.
    2. Check sizes: raw-like images at the pack's relative size, noise 129³, smooth 128². Otherwise throw
       `PackException` naming the image.
    3. Take `depthtex0` and `noisetex` from `context.textures()`. If either is null, throw.
    4. Bind and dispatch `march` over the raw image's size, then a barrier.
    5. Bind and dispatch `history` with the parity rule from Task 5, then a barrier.
  - **`neutral()`:** clears raw, rawd and all four history images (`SpirvPasses.clear`). The pack then reads "no
    cloud".
  - **`allocate()`:** nothing.
- **Device test runs:** from here on, the device test drives the port through `CloudMarchPass.record` (with test
  `PassOutputs` and `PassTextures`), not through raw pipelines, so the host path is what is proven.

- [ ] **Step 1: Write failing tests:**
  - `marchWithTheMountainBandGivesTheSameBitsAsTheGlsl`: the mountain cases of `CloudCases.all()`, dawn included,
    run through `CloudMarchPass`, compared as in Task 6.
  - `historyRestartsWhenImagesAreRemade`: after frame 3, replace every cloud image on both sides with fresh,
    zeroed images. Frames 4–5 must still match bit for bit.
  - `aMissingImageTurnsThePassOff`: `PassOutputs` without `cloud_histd1_img`. After
    `SpirvPasses.dispatchBefore("deferred1", …)`, `running()` is empty, `failures()` holds one entry starting
    `"cloudmarch is off"` and naming `cloud_histd1_img`, and the other cloud images read back all zero.
  - `aPresetChangeMakesNoShaderModule` (spec, Done-when 4): make `CloudMarchPass` with `RESOLUTION=2, QUALITY=2`,
    then with `RESOLUTION=1, QUALITY=4`. `SpirvPasses.modulesMade()` doesn't change between the two.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Port the band. Implement `CloudMarchPass`, the `NativePass` additions and `dispatchBefore`.
- [ ] **Step 4:** Run `./gradlew syncPassFixtures test`. Expected: every test PASSES, including
  `NativePassesDeviceTest` and `CloudGroundDeviceTest`, which are unchanged.
- [ ] **Step 5:** Commit: "Port the mountain band and run the cloud march through its host pass; same bits on
  llvmpipe".

---

### Task 8: Switch the built-in pack over

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`
- Modify (pack): `shaders/shaders.properties`, `shaders/lib/settings.glsl`
- Delete (pack): `shaders/deferred1_a.csh`, `shaders/deferred1_b.csh`, and the same two in `shaders/world-1/` and
  `shaders/world1/`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`,
  `src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java` (or a small host test)

**Interfaces:**
- **`PassRunner`:**
  - **Making the pass:** the factory `switch` gains `case CLOUD_MARCH -> new CloudMarchPass(request, host, out)`.
  - **Running it:** in the deferred/composite program loop, right after the `attached` pack compute programs (and
    whether or not there are any), call `runNativeBefore(program.name())`. That method:
    - ends the `level` timer as the `attached` branch does;
    - builds a `Context` whose `textures` answers `depthtex0` and `noisetex` from `passComputeTexture` (with the
      program's overrides and the deferred flag set as for `attached`), converted to `Descriptor.Sampled` as
      `runNativePasses` does for `colour`;
    - has `values` carry `currentState`, `passFrameCustom` and `pack.customUniforms().slots()`;
    - calls `nativePasses.dispatchBefore(program.name(), …)` and then `noteNativePassFailures()`.
  - **A `before` naming no program:** after the pack loads, any pass whose `before` names no deferred or composite
    program of the pack is turned off with the reason `"<pass> is off: the pack has no program <before>"`.
- **`shaders.properties`:**
  - Inside the existing `#if defined IRIS_FEATURE_CUSTOM_IMAGES && defined SHADOWS && CLOUDS == 4` area, add the
    spec §1 block.
  - Remove every `program.*deferred1_a.enabled` and `program.*deferred1_b.enabled` line.
  - Keep `program.*composite_a.enabled` as it is.
  - Update the comment above the cloud images to say the cloudmarch pass writes them.
- **`settings.glsl`:** `CUMULUS_NOISE_3D` becomes
  `#if defined IRIS_FEATURE_CUSTOM_IMAGES && defined SHADOWS && CLOUDS == 4 && defined AFTERGLOW_PASS_CLOUDMARCH`.
  Fix the comment above it to say the pass is needed and what draws without it.
- **The GLSL originals:** `lib/clouds/*.glsl` comments that mention `deferred1_a`/`deferred1_b` now name the pass
  and the fixture copy.

- [ ] **Step 1: Write failing tests:**
  - `BuiltinPackTest.cumulusAsksForTheCloudMarchPass`: with `CLOUDS=4`, at every preset, the request has
    `before == "deferred1"` and `passComputePrograms().get("deferred1")` is null.
  - `BuiltinPackTest.cumulusWithoutThePassUsesTheFlatNoisePath`: load with `CLOUDS=4` and a macro set that stops
    the request (e.g. drop the images by not defining `IRIS_FEATURE_CUSTOM_IMAGES`). The pack compiles with no
    errors, and `deferred1`'s source contains `cumulusDensity` and does not contain `cloud_noise_sampler`.
  - `BuiltinPackTest.netherAndEndHaveNoCloudMarch`: for both dimensions with `CLOUDS=4`, there is no cloudmarch
    request.
  - `aFailedCloudMarchIsReported` (host test, Review Focus 5): a stub `NativePass` with `before() == "deferred1"`
    that throws from `record`. After `dispatchBefore`, `takeNewFailures()` returns its reason once and
    `running()` no longer lists it.
- [ ] **Step 2:** Run `./gradlew :core:test test`. Expected: the new tests FAIL.
- [ ] **Step 3:** Make the `PassRunner`, `shaders.properties`, `settings.glsl` and deletion changes.
- [ ] **Step 4:** Run `./gradlew check`. Expected: PASS. `CloudMarchDeviceTest` still passes, now against the
  fixture copies only.
- [ ] **Step 5:** Run the pack survey for presets POTATO, MEDIUM and ULTRA with `CLOUDS=4`:
  `AFTERGLOW_SURVEY_PACK=src/main/resources/assets/afterglow/builtin/afterglow-default
  AFTERGLOW_SURVEY_OPTIONS="CLOUDS=4" ./gradlew :core:test --tests '*PackSurvey*' --rerun`.
  Expected: no findings in `core/build/pack-survey.txt`.
- [ ] **Step 6:** Commit: "Switch the built-in pack's Cumulus march to the cloudmarch pass; deferred1_a and
  deferred1_b leave the pack for the test fixtures".

---

### Task 9: Speed-ups that keep the bits

Each change is its own commit, and `CloudMarchDeviceTest` passes after each one. Llvmpipe timings say nothing about
a GPU, so keep a change only if it is cheaper by construction (less work or fewer reads), and say so in its commit.

**Files:** `src/main/passes/cloudmarch/cloudmarch.slang` and the modules it uses.

- [ ] **Step 1: Shared depth.** Each 8×8 workgroup loads its `(8·CLOUD_STEP)²` depth texels into `groupshared`
  once. The block min/max reads use it, in both entries. Run the device test: PASS.
- [ ] **Step 2: Covered-tile skip.** Use a subgroup or groupshared vote. When every texel of the workgroup is
  covered by land nearer than the layer (`d == -1` before the band) and `MOUNTAIN=0`, skip the march calls and
  write what the GLSL writes there. Only do this if the GLSL's output for such texels is provably independent of
  the march; otherwise drop this step and say why in the progress doc. Run the device test: PASS.
- [ ] **Step 3: Fuse, only if exact.** Try running `history` in the same dispatch as `march`, with a one-texel
  border recomputed per workgroup. Keep it only if the device test passes and the border recomputation is less work
  than a second dispatch's reads. Otherwise record why not.
- [ ] **Step 4:** Commit each step that is kept.

---

### Task 10: Docs, status and the measurement table

**Files:**
- Modify: `CLAUDE.md`
  - Native passes: add `cloudmarch` (keys, stage `BEFORE_PROGRAM`, images, timing labels, status).
  - Frame structure and the built-in pack layout lines: `deferred1_a`/`_b` are gone.
  - Developer notes: the device test and the fixture copies.
- Create: `docs/superpowers/plans/2026-11-23-afterglow-n1-cloud-march-progress.md`:
  - tasks done;
  - any tolerance with its cause;
  - mutation results;
  - the speed-ups kept or dropped and why;
  - the spec §6 GPU table, left empty with the line "Not measured: needs the game on a real GPU".

- [ ] **Step 1:** Write both. The status is "run on a software Vulkan device in a test (CloudMarchDeviceTest); not
  run in the game; not run on a GPU; not built on Windows or macOS".
- [ ] **Step 2:** Run `./gradlew check`. Expected: PASS.
- [ ] **Step 3:** Commit: "Document the cloudmarch pass and what is verified".
