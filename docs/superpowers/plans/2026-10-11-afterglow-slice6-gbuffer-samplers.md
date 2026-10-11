# Afterglow Slice 6 (Textures in Gbuffer Programs) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A pack's gbuffer programs may sample its noise texture, colour buffers the pass is not writing, and its `gbuffers` stage textures, so Complementary Reimagined's four loadable gbuffer programs run and the pack shades terrain and entities itself.

**Architecture:** Core classifies each sampler of a gbuffer program (accept, accept as black with a warning, or reject with the reason) and accepts `texture.gbuffers.*`. The mod adds the accepted samplers to the bind group of each pipeline variant and binds them where it already binds the pack's uniform block.

**Tech Stack:** Java 25 bytecode built with JDK 26, Gradle, Fabric Loom, Minecraft 26.3, Mixin, LWJGL shaderc, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-11-afterglow-slice6-gbuffer-samplers-design.md`

This plan was written and executed in one sitting by the same session, with the user away, so it states each task's tests and edits precisely but does not reproduce every line of code in advance. The tests are written and watched failing before the code they cover.

## Global Constraints

- Minecraft 26.3, Fabric only. No Fabric API, no native code, no new libraries. `dev.afterglow.core` has no game imports.
- Out of scope: the shadow pass, gbuffer programs Afterglow does not load, `at_midBlock`, colour buffers above 7, real `specular`/`normals` textures, a floating-point main target.
- A gbuffer program may never sample an attachment of the open pass: a colour buffer in the pass's target list, buffer 0, or a depth texture stays a pack error.
- A pack whose gbuffer programs sample nothing extra takes none of the new path.
- A failing pack never crashes the game. A pack whose gbuffer programs cannot be used still runs its deferred, composite and final programs.
- The slice 1 to 5 test packs behave as before; their 207 core tests stay green except the two tests this plan names.
- Build with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`; `./gradlew :core:test build`. Close the dev client before building. Edits containing backslashes go through the Edit tool.
- The user is away with the monitors off: in-game checks use `.superpowers/sdd/shot.sh` (game-saved screenshots). Checks that need a person are recorded as outstanding.
- Work on branch `slice6-gbuffer-samplers`. Commit after every task with the repository's attribution lines.

## Review Focus

1. A gbuffer program samples a colour buffer under a legacy name (`gaux2`, `gnormal`) that is, or is not, one of the pass's targets: the check must use the buffer index, not the name.
2. Two programs of one pack where one writes a buffer the other samples: the pass's target list is the union, so the sample must be rejected even though that program does not write the buffer itself.
3. F9 reload and F10 toggle with a pack whose gbuffer programs sample extra textures: nothing bound from a released runner. (Needs the user; reviewed in code.)
4. A pipeline variant that has extra samplers but whose program does not use the uniform block: the extra bind group must still be created and the samplers bound.
5. A window resize: the colour buffer bound as a sampler must be the new texture, not a released one.

---

### Task 1: Core accepts textures in gbuffer programs

**Files:** modify `core/src/main/java/dev/afterglow/core/PackCompiler.java`, `PackTextures.java`; tests in `core/src/test/java/dev/afterglow/core/GbufferCompileTest.java`, `PackTexturesTest.java`.

**Interfaces:** `GbufferProgram.samplers()` now may contain names other than `Sampler0`/`Sampler2`. `PackTextures.forStage("gbuffers")` returns the pack's gbuffer stage textures.

- [ ] **Step 1: failing tests** in `GbufferCompileTest`:
  - `gbufferProgramsMaySampleNoiseOtherBuffersAndUnknownTextures`: terrain program writing `DRAWBUFFERS:02`, sampling `noisetex`, `gaux2` (buffer 5) and `specular`. Expect: compiles; `samplers()` contains all three; `warnings()` has exactly one entry, containing `specular` and `gbuffers_terrain`; `gbufferError()` is null.
  - `aGbufferProgramCannotSampleWhatThePassWrites`: three cases, each a pack error (or `gbufferError` when a `final` exists) whose message names the sampler: `colortex2` when the program writes buffers 0 and 2; `gnormal` (also buffer 2) in the same program; `colortex0`.
  - `aBufferAnotherGbufferProgramWritesCannotBeSampledEither`: `gbuffers_terrain` writes `DRAWBUFFERS:0`, samples `colortex3`; `gbuffers_entities` writes `DRAWBUFFERS:03`. Expect a pack error naming `colortex3`.
  - `depthCannotBeSampledInAGbufferProgram`: sampling `depthtex1` is a pack error naming it.
  - Change `unsupportedSamplerInAGbufferProgramIsAPackError` and `brokenGbufferProgramFallsBackToPostProcessingOnly` to use `depthtex0` where they use `noisetex`.
  In `PackTexturesTest`: in `noiseAndStageTexturesAreRead` add `texture.gbuffers.gaux4=tex/clouds.png` and expect `forStage("gbuffers")` to have key 7; in `whatCannotBeUsedIsReportedWithItsLineAndIgnored` replace the `texture.gbuffers.gaux4` line with `texture.shadow.gaux4=tex/clouds.png` and expect the first warning to contain `shadow`.
- [ ] **Step 2:** run `./gradlew :core:test`; the new tests fail (noisetex rejected; gbuffers stage warned).
- [ ] **Step 3: implement.** In `compileGbuffers`, replace the sampler loop with a classification by `SamplerNames.resolve(name)`: `Sampler0`/`Sampler2` accepted; index >= 0 and in `gbufferTargets` (which always contains 0) -> `PackException("sampler NAME reads colour buffer N, which the gbuffer pass is writing", fragmentFile, 0)`; `DEPTH` or `DEPTH_NO_TRANSLUCENTS` -> `PackException("sampler NAME reads the depth buffer, which the gbuffer pass is writing", fragmentFile, 0)`; `UNSUPPORTED` -> accepted, and `warnings.add(program.name() + " samples NAME, which Afterglow does not provide; it reads as black")` once per program and name; everything else (`NOISE`, other colour buffers) accepted. In `PackTextures`, add `"gbuffers"` to `STAGES`.
- [ ] **Step 4:** `./gradlew :core:test build` passes.
- [ ] **Step 5:** commit "Let gbuffer programs sample noise, other colour buffers and stage textures".

### Task 2: The mod binds them, and the test pack

**Files:** modify `src/main/java/dev/afterglow/mod/PipelineVariants.java`, `PassRunner.java`, `mixin/FrontendRenderPassMixin.java`; create `testpacks/afterglow-gbuffer-textures-test/`; test `core/src/test/java/dev/afterglow/core/GbufferTexturesPackTest.java`.

- [ ] **Step 1: test pack and failing core test.** The pack: `shaders.properties` with `texture.noise=tex/noise.png` and `texture.gbuffers.colortex4=tex/stripes.png` (the two PNGs copied from `afterglow-deferred-test`); `gbuffers_terrain.vsh` as in `afterglow-gbuffers-test` without `mc_Entity`; `gbuffers_terrain.fsh` writing `DRAWBUFFERS:0`, the block colour times `0.4 + 0.6 * noise` sampled at `gl_FragCoord.xy / 64.0`, times the stripe texture sampled at `gl_FragCoord.xy / 128.0` mixed in at 50%; `final.fsh` passing colour through. The test loads and compiles it with `VanillaStandIns.INCLUDES` and expects one terrain gbuffer program whose samplers include `noisetex`, `colortex4` and `Sampler0`, no warnings, no gbuffer error, and `textures().forStage("gbuffers")` with key 4. It fails first on the missing PNG files, then passes once they are copied.
- [ ] **Step 2: `PipelineVariants`.** `compileProgram` adds `withUniform(name, UniformType.COMBINED_IMAGE_SAMPLER)` to the extra bind group for every sampler of the program other than `Sampler0` and `Sampler2`, and the extra group is added whenever it has any entry. A map from compiled pipeline to its `GbufferProgram` records the variants that have extra samplers; `GbufferProgram extraSamplerProgram(CompiledRenderPipeline)` returns it or null.
- [ ] **Step 3: `PassRunner`.** `init` marks colour buffers sampled by gbuffer programs as used; `uploadPackTextures` also uploads the `gbuffers` stage; `void bindGbufferSamplers(RenderPass pass, GbufferProgram program)` binds each extra sampler: noise (repeat) or black; a `gbuffers` stage texture (repeat) or the buffer's front view (linear); black for anything else.
- [ ] **Step 4: `FrontendRenderPassMixin`.** After the uniform block is bound in `setPipeline`, if `runner.variants().extraSamplerProgram(pipeline)` is not null, call `runner.bindGbufferSamplers`, inside the same kind of try/catch that reports `failDuringFrame`.
- [ ] **Step 5: build and verify in game** with `shot.sh`: the test pack on Vulkan and OpenGL shows the noise and stripe patterns on terrain with no errors; with `tex/noise.png` deleted from the copy in `run/shaderpacks` it still loads and terrain is dark but striped; the slice 1 to 5 test packs load with no errors on Vulkan and the terrain pack on OpenGL; a resize through the window API logs no errors.
- [ ] **Step 6:** commit "Bind noise, colour buffers and stage textures for gbuffer programs".

### Task 3: Complementary Reimagined and the README

- [ ] **Step 1:** run the survey (`AFTERGLOW_SURVEY_OPTIONS="SHADOW_QUALITY=-1"`); expect all 13 loadable programs clean and warnings about `specular`.
- [ ] **Step 2:** load the pack in game with `SHADOW_QUALITY=-1`, paired screenshots (level view and a view tilted up), frame time. Record the load time, chat message, warnings.
- [ ] **Step 3:** judge the picture honestly. If it is wrong (black, blown out, miscoloured), investigate from the pack's sources and the survey: a defect of this slice is fixed test-first; a missing feature outside this slice is recorded. If the pack-shaded picture is unusable and the cause is outside this slice, say so plainly in the README.
- [ ] **Step 4:** README: status line to slice 6; the Complementary entry rewritten from the results; `afterglow-gbuffer-textures-test` listed.
- [ ] **Step 5:** `./gradlew clean :core:test build`; commit "Record the slice 6 pack trial and update the README".
