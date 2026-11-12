# Full-screen stages (prepare, begin, setup, fragment shadowcomp) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Load, compile and run a pack's `prepare`, fragment `begin`, `setup` and fragment `shadowcomp` programs.

**Architecture:** The loader reads four new program lists into `ShaderPack`; the compiler turns them into
`CompiledProgram` / `ComputeProgram` lists on `CompiledPack`, each group with its own error field; the mod's
`PassRunner` runs `begin` and `prepare` at the end of `beginFrame` through the existing `runStage`, `setup` once, and
`ShadowPass` runs the fragment `shadowcomp` programs between two copies of each shadow colour texture.

**Tech Stack:** Java (core module: JUnit 5, shaderc validator), Fabric mod on Minecraft 26.3 (mod module).

**Spec:** `docs/superpowers/specs/2026-11-12-afterglow-fullscreen-stages-design.md`

## Global Constraints

- A pack with none of the new programs behaves exactly as today: no change of frame order, no new warnings.
- Each new group fails on its own: error field set, programs left out, pack still runs.
- The mod module cannot be built where this plan was written (no Fabric, Mojang or Java 25). Mod tasks are written
  by reading the surrounding code and are verified only by review; the README must say they are uncompiled.
- Core tests run with
  `/tmp/claude-0/-home-user-Afterglow/71718c7d-dedb-5be3-a801-ce67e19f3608/scratchpad/corebuild/t.sh [--tests 'dev.afterglow.core.X']`
  (a scratch Gradle project that builds `core` alone on Java 21; silent output means success). On a machine with
  the full toolchain: `./gradlew :core:test`.
- No model identifier in code or docs. Commit messages follow the repository's style (one plain sentence).

## Review Focus

1. A pack has `prepare.fsh` and nothing else that reaches the screen: it must fail to load with the existing "no
   programs" message, not load and show nothing. (Task 1 test.)
2. A `prepare` program is broken but the composites are fine: the pack must still compile, with `prepareError`
   set and both new fragment lists empty. (Task 2 test.)
3. `shadowcomp.fsh` exists but the pack has no `shadow` program, or its shadow program failed: the programs are
   dropped with a warning, never run against missing textures. (Task 1 and Task 3 tests.)
4. `prepare.csh` or `prepare2_a.csh` exists with no `prepare`/`prepare2` fragment program: a warning naming the
   file, and it is not run. (Task 1 test.)
5. A `prepare` program writes a buffer the opaque stage also attaches: `prepareTargets` must list it so the mod
   does not clear it when the main pass opens. (Task 2 test.)

---

### Task 1: Loader reads the four new lists

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPackLoader.java`
- Modify: `core/src/main/java/dev/afterglow/core/PackTextures.java` (`STAGES`)
- Modify: every `new ShaderPack(` call in `core/src/test` (if any)
- Test: `core/src/test/java/dev/afterglow/core/FullscreenStagesLoadTest.java` (new)

**Interfaces:**
- Produces, appended to the `ShaderPack` record in this order:
  `List<ProgramSource> preparePrograms, List<ProgramSource> beginFragmentPrograms,
  List<ProgramSource> shadowcompFragmentPrograms, List<ComputeSource> setupPrograms`.
- `passComputePrograms` may now have keys `prepare`, `prepare1`, ...; for a `prepare` pass the unlettered
  `prepareN.csh` comes first in its list, then `_a` to `_z`.

- [ ] **Step 1: Write the failing tests** in `FullscreenStagesLoadTest`, using `DeferredLoadTest.TINT`,
  `DeferredLoadTest.names`, `ShadowCompileTest.write/VERTEX/FINAL` and `ComputeCompileTest.COMPUTE`:
  - `prepareAndBeginProgramsLoadInNumericOrder`: files `prepare1.fsh`, `prepare.fsh`, `world0/prepare2.fsh`,
    `begin.fsh`, `final.fsh` → `preparePrograms` names `[prepare, prepare1, prepare2]`, `beginFragmentPrograms`
    `[begin]`, `folder()` is `world0`, `programs` `[final]`.
  - `aSwitchedOffPrepareProgramIsNotLoaded`: `shaders.properties` `program.prepare1.enabled = false` → only `prepare`.
  - `aPackWithOnlyPrepareProgramsDoesNotLoad`: only `prepare.fsh` → `PackException` whose message contains
    `no deferred, composite, final or gbuffers programs`.
  - `shadowcompFragmentProgramsNeedAShadowProgram`: `shadowcomp.fsh` + `final.fsh`, no shadow → list empty and a
    warning containing `shadowcomp` and `no shadow program`; with `shadow.vsh`/`shadow.fsh` → `[shadowcomp]`.
  - `setupProgramsLoadWithImages`: with macros `{IRIS_FEATURE_CUSTOM_IMAGES: ""}` and the image lines of
    `ComputeCompileTest.pack`, `setup.csh` and `setup1.csh` → `setupPrograms` names `[setup, setup1]`; without the
    macro → empty and a warning starting `setup is not run`.
  - `prepareComputeProgramsAttachToTheirPass`: `prepare.fsh`, `prepare.csh`, `prepare_b.csh`, `prepare_a.csh`,
    `prepare2_a.csh` (images on) → `passComputePrograms().get("prepare")` names `[prepare, prepare_a, prepare_b]`;
    no key `prepare2`; a warning containing `prepare2_a is not run`.
  - `stageTexturesForPrepareAreAccepted`: `texture.prepare.colortex5 = tex.png` with a 1x1 PNG → no warning
    mentioning `prepare` (compare with how `PackTexturesTest` builds a PNG).
- [ ] **Step 2: Run** `t.sh --tests 'dev.afterglow.core.FullscreenStagesLoadTest'` — expected: compile failure
  (`preparePrograms` undefined).
- [ ] **Step 3: Implement.** Record fields and their doc comment; in the loader: add `prepare`, `begin`,
  `shadowcomp` stage names to the read-ahead list, read the three lists with `readStage` (the "no programs" check
  stays on deferred/programs/gbuffers only), drop shadowcomp fragments with a warning when `shadow` is null, read
  `setup` with `readCompute`, extend `PASS_COMPUTE` to `prepare` and add the unlettered `prepareN.csh` first for
  prepare passes; add `"prepare"` and `"begin"` to `PackTextures.STAGES`.
- [ ] **Step 4: Run** the new test class, then the whole suite — expected: silent (all pass).
- [ ] **Step 5: Commit** "Read a pack's prepare, begin, setup and fragment shadowcomp programs".

### Task 2: Compiler: prepare, begin, setup

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/PackCompiler.java`
- Modify: `core/src/main/java/dev/afterglow/core/SamplerBudget.java`
- Test: `core/src/test/java/dev/afterglow/core/FullscreenStagesCompileTest.java` (new)

**Interfaces:**
- Consumes: Task 1's `ShaderPack` fields.
- Produces, appended to `CompiledPack` in this order:
  `List<CompiledProgram> preparePrograms, List<CompiledProgram> beginFragmentPrograms, int[] prepareTargets,
  String prepareError, List<ComputeProgram> setupPrograms, String setupError,
  List<CompiledProgram> shadowcompFragmentPrograms, String shadowcompFragmentError`
  (the last two are `List.of()` / `null` until Task 3).

- [ ] **Step 1: Write the failing tests:**
  - `prepareAndBeginCompile`: `prepare.fsh` = `DeferredLoadTest.TWO_TARGETS`, `begin.fsh` = `TINT` with
    `DRAWBUFFERS:7`, `final.fsh` → both lists size 1, `prepareError` null, `prepareTargets` equals `{0, 5, 7}`.
  - `aBrokenPrepareLeavesThePackRunning`: `prepare.fsh` = `"void main() { nonsense }"`, `begin.fsh` fine,
    `final.fsh` → `prepareError` not null, both lists empty, `prepareTargets` empty, `programs` size 1.
  - `prepareFormatsCount`: `prepare.fsh` containing `const int colortex5Format = RGBA16F;` → `formats().get(5)`
    is `BufferFormat.RGBA16F`.
  - `setupCompiles`: as `ComputeCompileTest` with `setup.csh` → `setupPrograms` size 1, `setupError` null; with a
    broken source → `setupError` not null, list empty.
  - `theSamplerBudgetCountsPrepare`: a `prepare.fsh` sampling `colortex0`..`colortex12` (13 samplers) →
    `SamplerBudget.firstOver(compiled, 12)` present and starts with `prepare samples 13`.
- [ ] **Step 2: Run** — expected: compile failure.
- [ ] **Step 3: Implement.** Compile begin then prepare with `compilePost` into scratch `formats`/`unknown`/
  `warnings` copies inside one try; on `PackException` discard the scratch and set `prepareError`, else merge.
  `prepareTargets`: the union of both lists' `drawBuffers()`, sorted. `setup` through `compileCompute`. Add both
  lists to `shadowSources` and to `SamplerBudget.firstOver`.
- [ ] **Step 4: Run** the class and the whole suite — expected: silent.
- [ ] **Step 5: Commit** "Compile a pack's prepare, begin and setup programs".

### Task 3: Compiler: fragment shadowcomp

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/PackCompiler.java`
- Test: `core/src/test/java/dev/afterglow/core/FullscreenStagesCompileTest.java`

**Interfaces:**
- Produces: `CompiledPack.shadowcompFragmentPrograms` (each `drawBuffers()` holds shadow colour indices 0 or 1)
  and `shadowcompFragmentError`.

- [ ] **Step 1: Write the failing tests** (pack from `ComputeCompileTest.pack(tmp, false)`, which has a shadow program):
  - `shadowcompFragmentCompiles`: `shadowcomp.fsh` =
    `"uniform sampler2D shadowcolor0;\nvarying vec2 texcoord;\n/* DRAWBUFFERS:0 */\nvoid main() { gl_FragData[0] = texture2D(shadowcolor0, texcoord) * 0.5; }\n"`
    → list size 1, draw buffers `{0}`, error null.
  - `shadowcompFragmentMayNotWriteShadowcolor2`: `DRAWBUFFERS:2` → error contains
    `Afterglow has shadowcolor0 and shadowcolor1`, list empty, pack compiles.
  - `shadowcompFragmentIsDroppedWithABrokenShadowProgram`: `shadow.fsh` = `"void main() { nonsense }"` →
    `shadowError` not null, list empty, a warning containing `shadowcomp` and `shadow program`.
- [ ] **Step 2: Run** — expected: the three fail.
- [ ] **Step 3: Implement** `compileShadowcompFragments`: per program `compilePostProgram` with a throwaway formats
  map (colour-buffer format constants in a shadowcomp program mean nothing), then check draw buffers ≤ 1.
- [ ] **Step 4: Run** the class and the whole suite — expected: silent.
- [ ] **Step 5: Commit** "Compile a pack's fragment shadowcomp programs".

### Task 4: Test pack

**Files:**
- Create: `testpacks/afterglow-prepare-test/shaders/{shaders.properties,prepare.fsh,begin.fsh,final.fsh}`
- Test: `FullscreenStagesCompileTest.theTestPackCompiles`

- [ ] **Step 1: Write the test:** load `System.getProperty("afterglow.testpacks")/afterglow-prepare-test`, compile;
  `prepareError` null, prepare names `[prepare]`, begin names `[begin]`, `prepareTargets` `{4, 5}`, no warnings.
- [ ] **Step 2: Run** — fails (pack missing).
- [ ] **Step 3: Write the pack.** `begin.fsh` writes a horizontal red ramp to `colortex5`; `prepare.fsh` reads
  `colortex5` and writes it plus a vertical green ramp to `colortex4`; `final.fsh` shows the frame with `colortex4`
  in the bottom-left corner square (side `0.2 * viewHeight`). A red-and-green gradient there means both ran in
  order; green only means `begin` did not run before `prepare`; black means neither ran. `shaders.properties`
  holds that explanation as a comment.
- [ ] **Step 4: Run** — passes; whole suite silent.
- [ ] **Step 5: Commit** "Add a test pack for the prepare and begin stages".

### Task 5: Mod: run begin, prepare and setup (uncompiled)

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (the reason shown near `passComputeError`, ~line 835)

**Interfaces:**
- Consumes: `CompiledPack.preparePrograms()`, `beginFragmentPrograms()`, `prepareTargets()`, `prepareError()`,
  `setupPrograms()`, `setupError()`.

- [ ] **Step 1:** Fields `preparePipelines`, `beginFragmentPipelines` (`List<CompiledRenderPipeline>`),
  `setupCompute`, `boolean setupPending`, `boolean frameStartDone`. Build pipelines in `init` beside the deferred
  ones (with `noteMipmaps`); add both lists to `allPostPrograms`; create `setupCompute` beside `beginCompute` and
  set `setupPending`; add `"prepare"`, `"begin"` to the stage list at the `stageTextures` loop; close/clear in the
  close method beside `beginCompute` / `deferredPipelines`.
- [ ] **Step 2:** Extract the once-a-frame block of `renderShadows` into `private void frameStart()`. In
  `renderShadows` call it only when `!frameStartDone`. At the end of `beginFrame`: reset `frameStartDone = false`;
  dispatch `setupCompute` when `setupPending` and clear the flag; when either new fragment list is non-empty call
  `frameStart()`, set `frameStartDone = true`, then `runStage(begin…, "begin", false)` and
  `runStage(prepare…, "prepare", false)`.
- [ ] **Step 3:** Clears: in `beginFrame`'s loop treat `contains(pack.prepareTargets(), buffer)` like a sky
  target (this loop must stay before the new stage runs); at the opaque-stage clear (~line 743) add
  `&& !contains(pack.prepareTargets(), targets[slot])`.
- [ ] **Step 4:** Where images are made again for a new size (~line 930) set `setupPending = setupCompute != null`.
- [ ] **Step 5:** `hasWorkBeforeMainPass` is unchanged (frame-start work for these packs no longer depends on it).
  `PackManager`: after `passComputeError`, return `prepareError`, then `setupError`, then
  `shadowcompFragmentError`.
- [ ] **Step 6: Verify by review:** re-read every edited region against the calls it copies (argument order of
  `runStage`, `ComputePrograms.dispatch`, `contains`); `grep` that every new field is released in close.
- [ ] **Step 7: Commit** "Run a pack's begin, prepare and setup programs (not yet built or run)".

### Task 6: Mod: fragment shadowcomp (uncompiled)

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/ShadowPass.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`

**Interfaces:**
- Consumes: `CompiledPack.shadowcompFragmentPrograms()`.
- Produces: `ShadowPass.enableComposites(GpuDevice)` (makes the second copies), `ShadowPass.backView(int)`,
  `ShadowPass.flip(int)`; `PassRunner.runShadowComposites(CommandEncoder)`.

- [ ] **Step 1:** `ShadowPass`: `colorBack[2]`, `colorBackView[2]`, made by `enableComposites` with the same
  format, size and usage as `color[i]`; `flip(i)` swaps texture and view pairs; `close` releases both. Check that
  the shadow render pass and anything else in the class reads `color[i]`/`colorView[i]` at use, not cached copies.
- [ ] **Step 2:** `PassRunner.init`, after the shadow pass is made and when it is non-null and the list is
  non-empty: `shadowPass.enableComposites(device)`, build one pipeline per program with
  `buildPipeline("shadowcomp/" + name, vertexSource, fragmentSource, samplers, blocks, formats of its draw buffers)`
  following `buildProgramPipeline`; keep them in `shadowcompPipelines`.
- [ ] **Step 3:** `runShadowComposites`: for each program, a render pass on `shadowPass.backView(b)` for each draw
  buffer, uniform block, `bindSamplers(pass, program, Map.of(), false)`, `draw(3, 1, 0, 0)`, then
  `shadowPass.flip(b)`. Called in `renderShadows` after the `shadowcomp` compute dispatch, timed as
  `"shadowcomp_f"`.
- [ ] **Step 4: Verify by review** as in Task 5; confirm `bindSamplers` resolves shadow slots through
  `shadowView`, which calls `ShadowPass.view`, so readers get the front copy.
- [ ] **Step 5: Commit** "Run a pack's fragment shadowcomp programs (not yet built or run)".

### Task 7: README

**Files:**
- Modify: `README.md`

- [ ] **Step 1:** Correct the sentence "Other compute programs (`prepare`, `deferred`, `composite` and the rest)
  are not run yet"; add a section "prepare, begin, setup and fragment shadowcomp" after the compute section with:
  what is read, the frame order, the two differences from Iris, what is out of scope, the test pack and what its
  corner square means, and a plain statement that the mod side of this has not been compiled or run in the game.
- [ ] **Step 2:** Run the whole core suite once more — silent.
- [ ] **Step 3: Commit** "Describe the prepare, begin, setup and fragment shadowcomp stages".
