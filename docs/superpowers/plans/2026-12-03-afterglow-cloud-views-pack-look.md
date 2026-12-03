# Cloud Views With the Pack's Own Look (report A1, A2) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** `CloudMarchDeviceTest.rendersViews` also writes `NAME-pack.png`: the clouds over the pack's own sky (sun disc,
stars, high cloud), metered by the real native exposure pass and finished by the pack's own `final` curve, so cloud
lighting can be judged against what a player sees rather than a slate backdrop and `1 − exp(−1.5v)`.

**Architecture:** Two test-only compute programs are put into the test's copy of the pack, as `deferred1_a`/`_b` are:
`deferred2_a.csh` lays the history over the sky exactly as `gbuffers_skybasic` and `deferred2`'s sky branch do
(`skyColor`, `sunDiscColor`/`sunShape`, `starField`, `highCloud`, `cloudsUpsampled`) into a full-screen image;
the test meters that image with `ExposurePass` fed by `PassFrame.write` (as `PassRunner` does in the game); then
`deferred2_b.csh` runs the pack's finishing curve on it. For that, `final.fsh`'s colour work moves unchanged into
`lib/finish.glsl` (`finishColor`), which `final.fsh` and the test program both call. Nothing ships but the refactor.

**Tech Stack:** OptiFine/Iris-format GLSL (pack), Java 25 + JUnit 5, LWJGL Vulkan on llvmpipe.

**Spec:** `reports/Real clouds against Afterglow.md`, section "Prioritised improvements", items A1 and A2.

## Global Constraints

- `final.fsh`'s output must not change: the move to `lib/finish.glsl` is text only (same statements, same order).
- No new shipped file except `lib/finish.glsl`; the two programs live in `src/passfixtures/cloudlook/` and are copied
  into the test's pack only (`TestPacks.compileBuiltinWith`).
- Test images are named `cloud_look_*` so `CloudCases.Run` makes them (it makes every `cloud_*` image).
- Bloom and the composites between `deferred2` and `final` (volumetric light, etc.) are left out of the picture: say so
  in the javadoc and in CLAUDE.md.
- Verification wording per CLAUDE.md: the pictures are "seen on a software Vulkan device only".

## Review Focus

- **Exposure the game would not reach on one frame:** the exposure pass adapts over frames; the first frame meters
  with no history. The test runs one metering frame: document that it is the settled exposure only if the pass has no
  speed limit on a first frame (`exposureBringsAnEvenPictureToTheKey` pins that). Task 2.
- **History index:** the compose program must read the history the last frame wrote (`cloudHistoryIndex()` with the
  last frame's uniforms, unchanged). Task 2 test: cloudy pixels differ from clear sky.
- **Unbound uniforms read as zero:** a sky that comes out black (sun position 0) would look like "dark clouds". Task 2
  test: a clear noon pixel is blue (b > r) and not black.
- **Values out of range:** NaN/negative in the composed image would poison the histogram. Task 2 test: all finite,
  ≥ 0; finished values in [0, 1].
- **AUTO_EXPOSURE off:** `final` uses exposure 1 and adapted −1. The test always meters (the pack's default and every
  profile from LOW have it on); document.

---

### Task 1: `finishColor` in `lib/finish.glsl`

**Files:**
- Create: pack:`lib/finish.glsl` (everything in `final.fsh` from `const vec3 LUMA` through `splitTone`, plus
  `vec3 finishColor(vec3 color, float exposure, float adapted, vec2 texcoord)` holding `main`'s body from
  `color *= exposure * exp2(agExposureBias)` through the vignette, returning the colour before the 2.2 power)
- Modify: pack:`final.fsh` (includes it; `main` keeps the reads of colortex0/bloom/exposure, then
  `color = finishColor(color, exposure, adapted, texcoord)`, the 2.2 power and the dither)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

- [x] **Step 1: Failing test** `theFinishIsSharedWithTheTests`: the compiled `final` source contains
  `vec3 finishColor(` and its `main` calls `finishColor(`; `soft(`, `agx(`, `neutral(` are defined once.
- [x] **Step 2:** `./gradlew :core:test --tests '*theFinishIsSharedWithTheTests'` → FAIL.
- [x] **Step 3:** Move the code (cut and paste; `#version 120` stays in `final.fsh`; the lib has no `#version`).
- [x] **Step 4:** `./gradlew :core:test` → PASS (every program compiles in every dimension).
- [x] **Step 5:** Commit "Pack: final's colour work in lib/finish.glsl, unchanged (unit tests)".

### Task 2: the pack-look picture

**Files:**
- Create: `src/passfixtures/cloudlook/deferred2_a.csh`, `src/passfixtures/cloudlook/deferred2_b.csh`,
  `src/passfixtures/cloudlook/README.md`
- Modify: `core/src/testFixtures/java/dev/afterglow/core/TestPacks.java` (`cloudLookFiles()`: both programs, keys
  `shaders/deferred2_a.csh`, `shaders/deferred2_b.csh`; `CLOUD_LOOK_IMAGES`: the two image lines below)
- Modify: `src/test/java/dev/afterglow/mod/vulkan/passes/CloudCases.java` (`Run.look(vulkan, case, view, options)`:
  as `reference`, compiled with the fixtures plus `cloudLookFiles()` and the image lines appended to
  `shaders.properties`; loads `deferred2_a`/`deferred2_b` as `compose`/`finish`)
- Modify: `src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java` (`PackLook` helper; `rendersViews`
  writes `NAME-pack.png`; new test `packLookShowsTheSkyBehindTheClouds`)

**Interfaces:**
- Images: `image.cloud_look_img = cloud_look_sampler rgba rgba32f float false true 1.0 1.0` and
  `image.cloud_look_exposure_img = cloud_look_exposure_sampler rgba rgba32f float false false 1 1`.
- `deferred2_a.csh`: one invocation per pixel; view direction from `gbufferProjectionInverse` at depth 1 (as
  `deferred2`); writes `vec4(sky * (1 − clouds.a) + clouds.rgb, clouds.a)` (linear, before exposure).
- `deferred2_b.csh`: reads `cloud_look_img` and `cloud_look_exposure_img` (r exposure, g adapted), writes
  `vec4(pow(clamp(finishColor(...), 0, 1), 1/2.2), 1)` back to `cloud_look_img` (no dither).
- `CloudCases.Run`: `PackComputeReference.Program compose, finish` (null unless made by `look`).
- `CloudMarchDeviceTest.PackLook.render(Run run) -> Look(float[] linear, float exposure, float adapted, float[] shown)`.

- [x] **Step 1: Failing test** `packLookShowsTheSkyBehindTheClouds`: a 96x54 sky view, pitch 20, `MIXED` field,
  worldTime 6000, 4 frames; `look.linear` all finite and ≥ 0; at least one pixel with alpha 0 and one with alpha > 0.5;
  every alpha-0 pixel above the horizon has b > r and b > 0.01 (a blue noon sky, not black); `look.exposure` > 0;
  `look.shown` all in [0, 1].
- [x] **Step 2:** run it → FAIL (no `Run.look`).
- [x] **Step 3:** Implement the programs, `TestPacks`, `Run.look`, `PackLook` (meter: `ExposurePass` via
  `SpirvPasses.create` with request `exposure` → `exposure_img` and `DIMENSION 0`, frame block from
  `PassFrame.write(state, w, h, custom, pack.customUniforms().slots())`, one dispatch over `cloud_look_img`).
- [x] **Step 4:** run it → PASS; then the whole `CloudMarchDeviceTest` → PASS (other cases untouched).
- [x] **Step 5:** Commit "Cloud views: NAME-pack.png, the clouds over the pack's sky with its exposure and final curve
  (llvmpipe)".

### Task 3: views the report asked for (A2, the cheap part)

**Files:** `CloudMarchDeviceTest.CloudView.all()`.

- Add: `rain-fair` (`weather-2-fair` with rain 1: Case rain), `thunder-giants` (`giants-ground` with thunder 1),
  `quality-1`…`quality-4` (`puffs-ground` at each Cloud Quality), `fair-dawn` (worldTime 23500), `fair-sunset`
  (12500), `fair-noon-up` (pitch 60) over the keeper. `CloudView` gains `rain` and `thunder` (0 for existing views).
- [x] **Step 1:** add them; run `AFTERGLOW_CLOUD_VIEWS_ONLY=<new names>` → pictures written.
- [x] **Step 2:** Commit "Cloud views: rain, thunder, every Cloud Quality, dawn and sunset".

Out of scope here (each needs its own plan): the keeper's day time-lapse with measured near cover per hour (needs a
keeper run over thousands of frames), Blocky and Soft views (not marched: their clouds come from `cloudsTo` in the
compose program, which Task 2 could call once the reference run skips the march for them), the game on a GPU.

### Task 4: look, and write down what was seen

- [x] **Step 1:** Render all views; open the `-pack.png` of puffs-ground, weather-2-fair, weather-7-overcast,
  giants-ground, fair-sunset next to their `-glsl.png`.
- [x] **Step 2:** In the report's A1 and in this plan's Progress: does C1's "bases darker than the sky" hold under the
  pack's sky, exposure and curve? Which B artefacts remain?
- [x] **Step 3:** CLAUDE.md: the pack-look pictures in "Cloud views"; Layout lists `reports/` and `research_notes/`;
  a "Release gates" list gathering the open GPU/game checks. The realism plan gets a Progress section pointing at
  CLAUDE.md's status lines.
- [x] **Step 4:** Commit.

## Progress

(Append per task: commit, what was verified and how.)

- Task 1, `ede518e`: `lib/finish.glsl`. `theFinishIsSharedWithTheTests` failed on the old code and passes; `:core:test`
  911 tests pass. Text-only move; `final` not run on any device.
- Task 2, `90fa074`: `NAME-pack.png`. `packLookShowsTheSkyBehindTheClouds` on Mesa 25.2.8 llvmpipe; a mutation
  dropping the sky colour fails it (its first threshold, blue > 0.01, let that mutation through: the high cloud alone
  gives 0.09, so it is 0.15). The test task did not list `src/passfixtures/cloudlook` as an input and reused stale
  results until it did. `./gradlew check` with spirv-val: 72 device tests (1 skipped), 911 core tests, all pass.
- Task 3, `61901a0`: nine new views, rendered.
- Task 4: every view rendered (38 views, each in the pack's look too; well over ten minutes on llvmpipe). Findings written into the
  report under A1: fair-day bases are within the real lit:shade range in the pack's look (about 2.7:1, shade slightly
  brighter than the sky); towers and dense cover overhead remain too dark (about 5:1); the straight lines near giants
  (B1) are in the clouds; Overcast still lacks a deck. Two things seen, not chased: under thunder (thunder-giants) the
  giants four to six kilometres off all but vanish into grey, and the sun disc reads as a hard-edged square
  (fair-noon-up), which may be the game's square sun on purpose.
- Seen on a software Vulkan device only. Not done: the game on a GPU; the keeper's day time-lapse; Blocky and Soft.
