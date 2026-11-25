# Cumulus Giants on the Native March Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bring the built-in pack's Cumulus clusters, giants and far-cloud weight (branch `ccr-473d5ee4-vbov1c`,
written against the GLSL march) onto `main`, where the Cumulus march is the native `cloudmarch` Slang pass, so that
the Slang march again matches the pack's GLSL and the branch can be deleted.

**Architecture:** Merge the branch into a new branch off `main`. The pack's GLSL (`lib/clouds*`, `lib/horizon.glsl`,
`lib/fog.glsl`, `shadowcomp8.csh`, `deferred2.glsl`) comes over as written. `CloudMarchDeviceTest` compiles the pack's
own GLSL march (fixture copies of `deferred1_a`/`_b` reading the pack's `lib/`) as its reference, so after the merge
it fails, and the port is done when it passes again. The cluster keeper stays a GLSL compute program; the march
reads its output as one more input image. The far surface becomes one more specialisation constant.

**Tech Stack:** Slang (slangc pinned in `gradle/slang.versions`, `exact` = `-O0`), GLSL compute, Java 25, JUnit 5,
Vulkan via LWJGL; device tests on Mesa llvmpipe.

**Spec:** the branch's `docs/superpowers/specs/2026-11-13-afterglow-cumulus-giants-design.md` and
`2026-11-14-afterglow-far-cloud-weight-design.md` (the look), with `2026-11-23-afterglow-n1-cloud-march-design.md`
(how the native march must match the GLSL). The branch's plans `2026-11-13-afterglow-cumulus-clusters.md` and
`2026-11-14-afterglow-far-cloud-weight.md` list what was built and which "look" steps are still open.

## Global Constraints

- The march's Slang stays a line-for-line copy of the GLSL it ports, each file naming the other (CLAUDE.md, Native
  passes). A change to the GLSL clouds is made in both.
- Match is checked by `DriverTolerance`: at most 3 texels an image, each channel within 0.1 %, never the 1e6 / -1
  markers or a NaN. Do not widen it to make a case pass.
- `cloudmarch.march` and `cloudmarch.history` stay `exact` (`-O0`).
- Options that change live are `# afterglow.kind.NAME = mood` and reach the march through custom uniforms in the
  frame block; options that change code are specialisation constants (no compile on a preset change).
- Failures degrade: a device that cannot make the pass reloads the pack without it (`LoadContext.refusedPasses`), and
  the per-pixel GLSL fallback in `deferred2` has no clusters and so no giants.
- Verification words as in CLAUDE.md: "run on a software Vulkan device in a test", "seen on a software Vulkan device
  only", "seen in the game". Nothing here is "seen in the game" until a person looks.
- Commits end with the session's attribution lines; no model names elsewhere.

## Review Focus

1. **Clock jump or teleport:** after `/time set` or a 1,000-block teleport the keeper reseeds the window (stamp /
   `since > 20`); the march must not read a half-written cluster image. Test: a device-test case that changes the
   synthetic cluster image completely between frames 3 and 4 and still matches the GLSL (Task 4).
2. **Far Horizon toggled from the pack screen:** a specialisation constant; switching it must recreate pipelines
   without a new shader module and keep matching. Test: `aHorizonChangeMakesNoShaderModule` (Task 3).
3. **Camera above or inside the layer** (y 300, and inside a giant's head): the adaptive march's span with the
   camera inside it. Test: cases `high-camera` and `inside-giant` (Task 4).
4. **Cumulus Distance 16000:** `exact` float maths at 16,000 blocks. Test: case `full-ultra-16000` (Task 4).
5. **No images, no shadows, Nether/End:** no `cloudmarch` request, no keeper program, no `HORIZON` outside the
   overworld. Test: `clustersAndHorizonFollowTheirConditions` (Task 1).

---

### Task 1: Bring the branch over and keep the pack consistent

**Files:**
- Merge: `origin/ccr-473d5ee4-vbov1c` into a new branch `n2-cumulus-giants` off `main`
- Modify: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/shaders.properties`
- Rename: `shaders/shadowcomp8.csh` → `shaders/shadowcomp3.csh` (`main` removed `shadowcomp3`–`7`)
- Modify: `shaders/lib/clouds.glsl` (drop the unreachable high stretch, Step 4)
- Modify: `core/src/main/java/dev/afterglow/core/NativePasses.java:47-48` (distance list)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces: the pack's GLSL as the branch wrote it, minus the dead stretch; `CLOUD_MARCH_CONSTANTS.distance` =
  `[1000, 2000, 3000, 4000, 6000, 8000, 12000, 16000]`; the keeper program named `shadowcomp3`.

- [ ] **Step 1: Merge.** `git checkout -b n2-cumulus-giants origin/main && git merge origin/ccr-473d5ee4-vbov1c`.
  Resolve: `README.md` takes `main`'s side (anything the branch added for developers goes to CLAUDE.md);
  `shaders.properties` keeps `main`'s native-pass lines and no `cloud_wrap_*` images, and adds the branch's three
  cluster images, options, uniforms, screens, sliders and `afterglow.kind` lines; `BuiltinPackTest` keeps `main`'s
  cloudground assertions with the program list `shadowcomp, shadowcomp1, shadowcomp2, shadowcomp3`.
- [ ] **Step 2: Rename the keeper** to `shadowcomp3.csh`, and its `program.*shadowcomp8.enabled=false` lines (all
  three) to `shadowcomp3`.
- [ ] **Step 3: Repoint the branch's march tests.** Every branch test that reads Cumulus march code from
  `deferred2Source(Map.of("CLOUDS", "4"))` *with shadows on* reads `cumulusMarchSource(...)` instead (the march is in
  the pass now); tests with `"SHADOWS", "false"` keep `deferred2Source` (the per-pixel fallback).
- [ ] **Step 4: Remove the unreachable high stretch.** `CUMULUS_GIANTS` needs `CLOUD_QUALITY >= 3`, which also
  defines `CLOUD_ADAPTIVE`, so `#if defined CUMULUS_GIANTS && !defined CLOUD_ADAPTIVE` in `lib/clouds.glsl` never
  compiles. Delete that block, the `high` variable and `highFirst`, and call `marchClouds(viewDir, dir, span,
  vec2(-1.0), sceneDistance)`. Keep `marchClouds`'s second span (Task 4 ports it as is).
  Test: `theHighStretchIsGone`: `cumulusMarchSource(Map.of("CLOUD_QUALITY", q))` for q 1–4 contains no
  `cumulusLowTop(), cumulusLayerTop()` span.
- [ ] **Step 5: Widen the distance list** to add 12000 and 16000 (the pack's new default is 12000; without this core
  refuses the request). Test in `BuiltinPackTest`: at defaults `request(pack, "cloudmarch")` is non-null and its
  `distance` constant is 12000; with `CUMULUS_DISTANCE=16000` it is 16000.
- [ ] **Step 6: Test the conditions** (Review Focus 5): `clustersAndHorizonFollowTheirConditions`: Cumulus at
  defaults has `shadowcomp3` and the three cluster images; `SHADOWS=false`, `CLOUDS=2`, and each of `world-1`/`world1`
  have no `shadowcomp3`; the deferred2 source has `horizonCover(` in the overworld only and not with `FAR_HORIZON`
  off.
- [ ] **Step 7: Run** `./gradlew :core:test` → PASS. Run `./gradlew test --tests '*CloudMarchDeviceTest*'` →
  expected FAIL in the march cases (the reference has changed). Write down which cases fail in the progress file.
- [ ] **Step 8: Commit** (merge commit, then one commit for Steps 2–6).

### Task 2: The frame block carries the cluster options

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/CloudFrame.java`, `src/main/passes/cloudmarch/frame.slang`
- Test: `core/src/test/java/dev/afterglow/core/CloudFrameTest.java`; fixtures under
  `core/src/test/resources/passfixtures` (via `./gradlew syncPassFixtures`)

**Interfaces:**
- Produces: `CloudFrame` members `agCloudMix` (float4: Near Clouds, Far Clouds, Cloud Day Cycle, Clear Sun),
  `agCloudMix2` (float4, `.xy` = Near Distance, Giant Size), `agHumid` (float4, `.x`), in the alphabetical order the
  struct already uses.

- [ ] **Step 1:** Extend `customUniformsCarryAllFourComponents` with the three names (expected values from a pool
  holding `agCloudMix = (1, 2, 3, 4)`).
- [ ] **Step 2:** Run `./gradlew :core:test --tests '*CloudFrameTest*'` → FAIL.
- [ ] **Step 3:** Add the members to both sides; `./gradlew syncPassFixtures`.
- [ ] **Step 4:** Run `./gradlew :core:test --tests '*CloudFrameTest*'` (incl. `offsetsMatchTheGeneratedBlock`) → PASS.
- [ ] **Step 5: Commit.**

### Task 3: Cluster input and the horizon constant

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/PassCatalog.java`, `NativePasses.java` (constant `horizon` [0, 1])
- Modify: `shaders.properties` (`afterglow.pass.cloudmarch.clusters=cloud_cluster_now_img`,
  `afterglow.pass.cloudmarch.horizon=FAR_HORIZON`)
- Modify: `src/main/passes/cloudmarch/inputs.slang` (binding 12), `cumulus.slang` (constant_id 3)
- Modify: `src/main/java/dev/afterglow/mod/vulkan/passes/CloudMarchPass.java`
- Create: `src/main/passes/cloudmarch/clusters.slang` (the reading half of `lib/clouds/clusters.glsl`:
  `clusterCell`, `clusterCellAt`, `clusterBase`, `clusterTexel`, `clusterCentre`, `clusterNearRadius`,
  `clusterNearShare`, `clusterAt`; not the birth rules, which only the keeper uses)
- Test: `core/.../NativePassesTest.java`, `BuiltinPackTest.java`, `src/test/.../CloudMarchDeviceTest.java`,
  `CloudCases.java`

**Interfaces:**
- Consumes: Task 2's frame members.
- Produces: `[[vk::binding(12, 0)]] Sampler2D clusters;` sampled as the pack samples `cloud_cluster_now_sampler`
  (read the filter and wrap the mod gives a pack image sampler, and use the same); `[[vk::constant_id(3)]] const
  bool HORIZON`; `PassRequest.inputs()` gains `"clusters"`; `CloudCases.Case` gains `boolean horizon` and a
  `ClusterField clusters` (a deterministic synthetic `cloud_cluster_now_img` written into the image before each frame,
  the same bytes for the GLSL reference and the port).

- [ ] **Step 1: Core tests:** in `NativePassesTest`, a request without `.clusters=` is refused with a warning naming
  it; `.horizon=` accepts 0/1/`true`/an option name. In `BuiltinPackTest`, the default request's inputs include
  `clusters -> cloud_cluster_now_img` and `horizon` follows `FAR_HORIZON`.
- [ ] **Step 2:** Run `./gradlew :core:test` → those FAIL.
- [ ] **Step 3:** Implement the core side.
- [ ] **Step 4: Device tests:** `aMissingImageTurnsThePassOff` also for the cluster image;
  `aHorizonChangeMakesNoShaderModule` (as `aPresetChangeMakesNoShaderModule`, toggling `horizon`).
- [ ] **Step 5:** Implement the binding, `clusters.slang`, the constant, and the host side in `CloudMarchPass`.
- [ ] **Step 6:** Run `./gradlew :core:test` and the two device tests → PASS (march cases still FAIL until Task 4).
- [ ] **Step 7: Commit.**

### Task 4: Port the march

**Files:**
- Modify: `src/main/passes/cloudmarch/{clouds,cumulus,march,sky,fog}.slang`
- Create: `src/main/passes/cloudmarch/horizon.slang` (copy of `lib/horizon.glsl`'s `horizonHit` and what the march
  uses)
- Test: `CloudCases.java`, `CloudMarchDeviceTest.java`

**Interfaces:**
- Consumes: Task 3's `clusters`, `HORIZON`, `clusterAt`; Task 2's frame members.
- Produces: a march whose `raw`/`rawd` and history match the GLSL in every case below.

- [ ] **Step 1: Cases.** `CloudCases.all()` keeps every existing case (now with clusters and horizon on) and adds:
  `half-medium-noon-no-horizon`; `half-high-giants` and `full-ultra-giants` (the cluster field holds a giant cell in
  view); `full-ultra-16000`; `high-camera` (camera y 300); `inside-giant` (camera inside a giant's head);
  `half-high-clusters-reseeded` (the cluster field replaced wholly between frames 3 and 4).
- [ ] **Step 2:** Run `./gradlew test --tests '*CloudMarchDeviceTest*'` → FAIL; note which.
- [ ] **Step 3: What every quality uses**, line for line from the GLSL: the sun height capped at 600 blocks above
  (`common.glsl`), `CLOUD_AIR`'s low air, the horizon in `layerSpan` and the fog's horizon part (`if (HORIZON)` where
  the GLSL has `#ifdef HORIZON`), cluster-driven cover in `cumulus.slang`.
  Run → the Low and Medium cases PASS.
- [ ] **Step 4: Commit.**
- [ ] **Step 5: High and Ultra:** the adaptive march (`CLOUD_ADAPTIVE` / `cumulusEmpty`), `marchClouds`' second span,
  far light reads (`CLOUD_LIGHT_FAR_READS 3`, weight 0.12), giants, shelves, deep shade (`QUALITY >= 3` where the GLSL
  has those `#ifdef`s). Run → every case PASS.
- [ ] **Step 6: Mutations:** three deliberate one-line errors (a shelf constant, the far light weight, the horizon
  sea level) each fail at least one case; revert them.
- [ ] **Step 7:** `spirv-val` clean: `./gradlew check`.
- [ ] **Step 8: Commit.**

### Task 5: Notes, the full suite, and the open looks

**Files:**
- Modify: `CLAUDE.md` (Native passes: `.clusters=`, `.horizon=`, distance list, cloudmarch status; "How things
  work": `shadowcomp3` keeps the clusters)
- Create: `docs/superpowers/plans/2026-11-25-afterglow-n2-progress.md`
- Delete: nothing from the branch's plans; tick what this work proves, leave the rest open.

- [ ] **Step 1:** `./gradlew build test` on llvmpipe with `spirv-val` on the `PATH` → PASS. Also under Mesa 26.0.8
  if available (CI's driver), or push and read CI's result.
- [ ] **Step 2:** Write the notes, using the verification words of Global Constraints: "run on a software Vulkan
  device in a test" for the march; "covered by unit tests only" for the keeper and the horizon in `deferred2`.
- [ ] **Step 3: Commit and push** `n2-cumulus-giants`.
- [ ] **Step 4: The looks the branch left open** (far-cloud-weight plan Task 1 Step 8, Task 2 Step 5, Task 3 Step 3,
  Task 4 Steps 3–5, Task 5 Step 3, Task 6 Steps 2–3), on llvmpipe with `-Dafterglow.screenshotAfter` and
  `screenshotOptions`. Needs a world save: ask the user for one (do not write `eula=true` for them).
- [ ] **Step 5: Cost on a GPU** (the user's machine): frame times with `-Dafterglow.frameTimes=true` at 1080p High,
  `main` against this branch, giants in view; also the open `-O0` question from N1. The user runs it.
- [ ] **Step 6: Merge** into `main` with `--no-ff` once the user has looked; then the old branch can be deleted.
