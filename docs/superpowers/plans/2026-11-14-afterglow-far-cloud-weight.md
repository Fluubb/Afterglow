# Weight for the Far Cumulus Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Far giant Cumulus stand behind a horizon, lose their bases to the low air, are crossed by thin shelves of
cloud and are dark below, so they loom instead of reading as cut-outs.

**Architecture:**
- **The far surface** is a shell at sea level on the clouds' own planet (`CLOUD_EARTH_RADIUS`), drawn on sky pixels
  in `deferred2` from a new `lib/horizon.glsl`. The loaded land's edge fade goes to the same colour.
- **The clouds sink behind it by geometry:** `layerSpan` lets rays that go down but miss the surface reach the layer.
  A ray that hits the surface from under the layer never reaches cloud first, so no pass needs a new scene distance.
- **Air, shelves and shade** are terms in `cloudAir`, `cumulusDensity` and `cloudLightThrough`, each behind a define.

**Tech Stack:** GLSL pack shaders compiled by `PackCompiler`; `shaders.properties`; JUnit 5 (`BuiltinPackTest`);
Node with Playwright (headless Chromium, WebGL2) for numeric shader checks, as `tools/cloud-preview/render.js` does.

**Spec:** `docs/superpowers/specs/2026-11-14-afterglow-far-cloud-weight-design.md`. The parents it names still bind.

## Global Constraints

- Pack path: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders` (below: `shaders/`).
- Pack tests: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`. Full suite: `./gradlew :core:test --rerun`.
- Base: branch `ccr-8c506bc0-csy9pi` at the design's commit. Push only to that branch.
- **In-game steps.** The game has only been seen on a software Vulkan device (README, "Seen running on a software
  Vulkan device only"; `-Dafterglow.screenshotAfter`, `screenshotOptions`, `screenshotCommand`, `screenshotPitch`).
  A worker tries that first; where it cannot be run, the step stays unticked and the report says so. Cost needs the
  user's machine (`.superpowers/sdd/clm.sh` is not in the repository): those steps stay unticked.
- Each part has its own define and is off without it: `FAR_HORIZON` (an option), `CUMULUS_SHELVES`,
  `CUMULUS_DEEP_SHADE` (both defined beside `CUMULUS_GIANTS` in `lib/clouds/cumulus.glsl`). With all three off the
  compiled sources equal the commit before.
- Nether and End: untouched (every new block is inside `!defined NETHER && !defined END`).
- Mood options reach shaders only as `ag*` uniforms. Every option has a name and a description in
  `lang/en_us.lang`. `BuiltinPackTest` loads with zero warnings; `highIsTheDefault` holds; every preset and every
  Cloud Quality compiles.
- Budget: the far surface under 0.05 ms; all of this work within 10% of the measured base at 1080p High.
- Anti-goals (spec): a fake floor (hard line, colour unlike the far land's, seam or pop at the loaded edge); a grey
  day; pale ghosts; clutter; and the parents' (pops, bands when turning, a backdrop).
- Engine changes: none. If a step seems to need one, stop and report.
- Commit after each task, with the attribution lines the session gives.

## Review Focus

1. **The eye below sea level outdoors** (a ravine, y 40): the surface must not swallow the view. `horizonLevel()`
   keeps it 4 blocks under the eye. Task 1 step 1, case C.
2. **The eye under water or in a cave** looking at sky pixels (through a water surface, a skylight): no surface is
   drawn where `isEyeInWater != 0`; a skylight looks up and misses it. Task 1 step 5.
3. **Short render distance (8 chunks) on a hill:** the land's edge is near and below the eye; the join of faded land
   and surface must not show. Task 1 step 6.
4. **From above the clouds, looking down** (elytra, y 400 and y 2000): the surface is under the clouds, the layer is
   still marched once, and the low-resolution history does not smear at the surface's edge. Task 2 step 5.
5. **Fog Density at 0 and at 16, and rain:** at 0 the surface is still the haze's colour (no bare ground tone); at 16
   and in rain the giants are gone into the air as before and no shelf shows alone. Task 3 step 3, Task 4 step 5.

---

## File structure

- Create `shaders/lib/horizon.glsl`: the far surface (level, hit, colour, cover). No cloud includes.
- Create `tools/cloud-preview/horizon-check.js`: numeric checks of `horizon.glsl` and `layerSpan` in WebGL2.
- Modify `shaders/lib/settings.glsl`, `shaders/shaders.properties`, `shaders/lang/en_us.lang`: the option.
- Modify `shaders/lib/fog.glsl`: the land's edge fades to the surface's colour.
- Modify `shaders/program/deferred2.glsl`: draw the surface on sky pixels, under the clouds.
- Modify `shaders/lib/clouds/common.glsl`: `layerSpan`.
- Modify `shaders/lib/clouds/march.glsl`: `cloudAir`, `cloudDepthToSun`, `cloudLightThrough`.
- Modify `shaders/lib/clouds/cumulus.glsl`: shelves, the two defines.
- Modify `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`, the spec ("Built" notes) and `README.md`.

---

### Task 1: The far surface

**Files:**
- Create: `shaders/lib/horizon.glsl`, `tools/cloud-preview/horizon-check.js`
- Modify: `shaders/lib/settings.glsl`, `shaders/shaders.properties` (screen `ATMOSPHERE`), `shaders/lang/en_us.lang`,
  `shaders/lib/fog.glsl` (`applyFog`), `shaders/program/deferred2.glsl`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces, in `lib/horizon.glsl` (all inside `#if defined FAR_HORIZON && !defined NETHER && !defined END`):
  - `const float HORIZON_RADIUS = 60000.0;` (must equal `CLOUD_EARTH_RADIUS`), `const float HORIZON_SEA = 63.0;`
  - `float horizonLevel()`: `min(HORIZON_SEA, cameraPosition.y - 4.0)`.
  - `float horizonHit(float eyeY, float dirY, float level)`: distance along the ray to the shell at `level`, `-1.0`
    for a miss. Written as `shellHits` is, to keep small numbers apart.
  - `float horizonCover(vec3 worldDir)`: 0 above the surface's edge, 1 below it, a smoothstep 0.004 wide in
    `worldDir.y` centred on the grazing direction.
  - `vec3 horizonColor(vec3 viewDir, vec3 worldDir, vec3 haze)`: `haze` where `horizonCover` is 0; where it is 1,
    `mix(ground, haze, min(a, 0.94))` with `a = hazeAmountWorld` at the hit and
    `ground = (skyAmbient() + airSunlight() * max(sunHeight(), 0.0)) * vec3(0.05, 0.075, 0.085)`; blended by cover.
    At Fog Density 0 `a` is taken as 0.94.
- Option: `#define FAR_HORIZON` in `settings.glsl` (a toggle, like `BLOOM`), on the `ATMOSPHERE` screen, named
  "Far Horizon": "Carries the ground on beyond the loaded world as far, hazed land out to the horizon, so distant
  clouds stand behind it."

- [x] **Step 1: Write the numeric check** `tools/cloud-preview/horizon-check.js`: builds a WebGL2 fragment shader
  from the pack's `lib/horizon.glsl` and `shellHits`/`layerSpan` cut from `lib/clouds/common.glsl` (stubbing
  `cameraPosition` as a uniform), renders each case to a float texel, reads it back, prints PASS/FAIL per case and
  exits non-zero on a failure. Cases (tolerance 2 blocks):
  - A: `horizonHit(70, 0.0, 63)` is `-1`.
  - B: `horizonHit(70, -0.02, 63)` is `425`.
  - C: `horizonLevel()` with the eye at y 40 is `36`.
  - D: `horizonHit(70, -0.0150, 63)` is `-1` and `horizonHit(70, -0.0156, 63)` is above 0 (the edge is at 0.01527).
- [x] **Step 2: Run it.** `node tools/cloud-preview/horizon-check.js`. Expected: fails, `lib/horizon.glsl` missing.
- [x] **Step 3: Write the pack tests** in `BuiltinPackTest`, in the style of
  `fromInsideTheLayerRaysLeaveThroughTheTopWhenTheyMissTheBottom`:
  - `theFarHorizonIsOnByDefaultAndCompilesOff`: the default options define `FAR_HORIZON`; the pack compiles with
    zero warnings with it off; with it off no program's source contains `horizonColor`.
  - `theHorizonSharesTheCloudsPlanet`: `HORIZON_RADIUS` in `horizon.glsl` and `CLOUD_EARTH_RADIUS` in
    `clouds/common.glsl` have the same value.
  - `theNetherAndTheEndHaveNoHorizon`: no `world-1`/`world1` program's source contains `horizonColor`.
- [x] **Step 4: Run them.** Expected: FAIL (no such option).
- [x] **Step 5: Implement** `lib/horizon.glsl`, the option, and the drawing in `deferred2.glsl`: on a sky pixel
  (`depth >= 1.0`), where `isEyeInWater == 0`, `color = mix(color, horizonColor(viewDir, worldDir,
  hazeColorTo(viewDir)), horizonCover(worldDir))` before the clouds are laid over it. `deferred2` includes
  `lib/fog.glsl` for this whatever the cloud style.
- [x] **Step 6: The land's edge.** In `applyFog` (`lib/fog.glsl`), the part of the amount that comes from the edge of
  the loaded world (`smoothstep(far * 0.72, far, ...)` in `fogAmountWorld`) fades to
  `horizonColor(viewDir, worldRay / d, fog)` in place of `fog`; the haze's own part is unchanged.
- [x] **Step 7: Run** the numeric check and the pack tests. Expected: all PASS.
- [ ] **Step 8: Look** (software device): noon, ground, render distance 8 and 16, land and sea; from y 300; sunset
  facing the sun; Far Horizon off. Expected: a soft line with slightly darker land under it, no join at the loaded
  edge, the sun sets behind it, off equals before. Save the pictures under the scratchpad and report what they show.
- [x] **Step 9: Commit.**

### Task 2: The clouds sink behind it

**Files:**
- Modify: `shaders/lib/clouds/common.glsl` (`layerSpan`), `tools/cloud-preview/horizon-check.js`
- Test: `BuiltinPackTest`

**Interfaces:**
- Consumes: `horizonHit`, `horizonLevel` (Task 1).
- Produces: `layerSpan` unchanged in signature. Under `#if defined FAR_HORIZON && CLOUDS == 4`, from below the
  layer a ray with `dirY <= 0.0` is admitted when `horizonHit(eyeY, dirY, min(63.0, eyeY - 4.0)) < 0.0`; its span is
  `(b.x, t.x)` as for rising rays. Otherwise as today. `common.glsl` includes `lib/horizon.glsl`.

- [x] **Step 1: Add cases** to `horizon-check.js`:
  - E: `layerSpan(70, -0.01, 192, 4000).x` is `4478`.
  - F: `layerSpan(70, -0.02, 192, 4000)` is `(-1, -1)`.
  - G: `layerSpan(70, 0.05, 192, 4000)` equals its value on the commit before (print both from a copy of the old
    function kept in the check).
- [x] **Step 2: Run.** Expected: E fails with `-1`.
- [x] **Step 3: Pack test** `cumulusSinksBehindTheHorizonAndBlockyDoesNot`: with `CLOUDS=4` the marcher's source
  (`deferred1_a`) contains the `horizonHit` call inside `layerSpan`; with `CLOUDS=3` it does not.
- [x] **Step 4: Implement.** The comment on `layerSpan` is rewritten to say what is now true.
- [ ] **Step 5: Run** the check and the pack tests (PASS), then look: Cumulus High, Near Clouds 0, Far Clouds 2,
  afternoon, ground: giants run down to the horizon line, no level cut with sky under it. From y 400 and y 2000
  looking down, turning: clouds over the surface, no smear at its edge.
- [x] **Step 6: Commit.**

### Task 3: The low air, retuned

**Files:**
- Modify: `shaders/lib/clouds/march.glsl` (`cloudAir`)
- Test: `BuiltinPackTest`

**Interfaces:**
- Produces: in `cloudAir`, under `FAR_HORIZON`, `low = 1.0 + 5.0 * exp(-abs(dir.y) * 20.0) * exp(...)` (today
  `2.0`; the height term unchanged), and the air added along rays below level is
  `horizonColor(viewDir, dir, <the air as today>)`, so a base meets the surface in its colour. The rate along
  climbing rays (`0.0003`) and its colour split are not changed.

- [x] **Step 1: Pack test** `theLowAirIsDeeperOnlyWithTheHorizon`: the marcher's source contains `5.0 * exp(` with
  `FAR_HORIZON` on and `2.0 * exp(` with it off.
- [x] **Step 2: Run** (FAIL), **implement**, **run** (PASS).
- [ ] **Step 3: Look and tune** the `5.0`: the same view as Task 2, at Cumulus Distance 12000, Fog Density 1, then
  0 and 16, then rain. Target (spec): at about 8,000 blocks a giant's lowest part is nearly the horizon's colour
  and its crown is no dimmer than on the commit before (compare the crown's pixels in the two pictures; within 5%).
  If the crown dims, lower the number; never raise the climbing rate. Record the final number in the spec's notes.
- [x] **Step 4: Commit.**

### Task 4: Thin shelves across the giants

**Files:**
- Modify: `shaders/lib/clouds/cumulus.glsl`
- Test: `BuiltinPackTest`

**Interfaces:**
- Consumes: `clusterAt` (`x` towers, `y` cover, `z` size, `w` top scale), `clusterCellAt`, `clusterHash`,
  `cumulusBase`, the `giant` amount and `top` already worked out in `cumulusDensity`.
- Produces: `#define CUMULUS_SHELVES` beside `CUMULUS_GIANTS`, and
  `float cumulusShelf(vec3 worldPos, vec3 p, float h, float top, float giant, float billows, float stepSize)`:
  extra density, 0 to 0.35, added to `cumulusDensity`'s result where `giant > 0.3`.
  - Which giants: `clusterHash(floor(clusterCellAt(worldPos.xz)), 71.0) < 0.5`.
  - Two shelves, at `h0 = 0.28 + 0.12 * hash(72)` and `h1 = 0.58 + 0.14 * hash(73)` of the local top; the second only
    where `hash(74) < 0.5`. Never above `0.75`.
  - Depth: `max(0.02 * top, 24.0)` blocks, a smooth bump in height.
  - Reach: where the cluster's cover (`clusterAt(...).y`) is above `-0.15`, read at a point moved
    `0.5 * clusterCell()` upwind, so the shelf stands out past the giant on the downwind side.
  - Raggedness: thresholded on `billows` (already read), so its edge is torn and it has holes; no new texture read.
  - Gives way as the steps widen, as the billows do (`puffFade`).
  - `cumulusEmpty` must not call air empty where a shelf can be: it treats the shelf's reach as cloud.

- [x] **Step 1: Pack tests:** `shelvesComeOnlyWithGiants` (Cloud Quality 2: no `cumulusShelf` in the marcher's
  source; 3 and 4: present); `shelvesReadNoMoreNoise` (the count of `texture2D(` and `texture(` calls in
  `cumulusShelf`'s body is 0, cluster reads through `clusterAt` aside).
- [x] **Step 2: Run** (FAIL), **implement**, **run** (PASS, and every Cloud Quality still compiles).
- [ ] **Step 3: Look and tune:** Near Clouds 0, Far Clouds 2, afternoon, three seeds or places so several giants
  show. About half carry a shelf; the giant is seen through it; no crown is hidden; none floats alone in clear sky
  far from its giant. Then spectator to a giant and through a shelf: it is cloud all the way, with no slab edge.
- [ ] **Step 4: Motion:** `-Dafterglow.testSpin` with shelves in view: no bands or shimmer along a shelf that the
  commit before does not have on the giants themselves.
- [ ] **Step 5: Rain and Fog Density 16:** no shelf shows where its giant does not.
- [x] **Step 6: Commit.**

### Task 5: Shade

**Files:**
- Modify: `shaders/lib/clouds/march.glsl` (`cloudDepthToSun`, `cloudLightThrough`), `shaders/lib/clouds/cumulus.glsl`
- Test: `BuiltinPackTest`

**Interfaces:**
- Consumes: `clusterAt`, `cumulusTop`, `cumulusSize`, `cumulusCover`.
- Produces: `#define CUMULUS_DEEP_SHADE` beside `CUMULUS_GIANTS`, and in `cumulus.glsl`
  `float cumulusMassToSun(vec3 worldPos, vec3 toSun, float from)`: blocks of cloud the cluster map says lie along
  the ray toward the sun beyond `from`, from 3 reads of `clusterAt` at `from * 2.2`, `from * 4.84`, `from * 10.6`
  (each counted as cloud for its stretch times its cover, where the ray's height is under that cluster's top).
  - `cloudDepthToSun` adds `cumulusMassToSun(worldPos, toSun, last) * CLOUD_LIGHT_FAR_WEIGHT * 0.5` after its far
    reads. Three map reads per lit read; no density reads.
  - `cloudLightThrough`: the sky-light term's floor `mix(0.35, 1.0, v)` becomes
    `mix(mix(0.35, 0.18, giantHere), 1.0, v)`, where `giantHere` is the giant amount at the point
    (`cumulusGiantAt(vec3 worldPos)`, a new one-line reader over `clusterAt`, 0 where there are no giants).

- [x] **Step 1: Pack tests:** `deepShadeComesOnlyWithGiants` (as Task 4's first test, for `cumulusMassToSun`);
  `deepShadeAddsNoDensityReads` (`cumulusMassToSun`'s body contains no `CLOUD_DENSITY` and no `cumulusDensity`).
- [x] **Step 2: Run** (FAIL), **implement**, **run** (PASS).
- [ ] **Step 3: Look and tune:** noon: a giant's lower half is clearly darker than its head (mean brightness of the
  lower half at most 0.7 of the head's, from the picture), without going black or losing the blue of the air over
  it. Low sun (`time set 11500`), two banks in line with the sun: the nearer shades the further. Puffs and near
  towers match the commit before.
- [x] **Step 4: Commit.**

### Task 6: Checks, cost and notes

**Files:**
- Modify: the spec (a "Built" section in the giants design's style: what was built, the final numbers, what was
  seen and on what, what was not checked), `README.md` (the option; where the built-in pack's clouds are described)

- [x] **Step 1: Run** `./gradlew :core:test --rerun` and `node tools/cloud-preview/horizon-check.js`. Expected: PASS.
- [ ] **Step 2: Each define off** (`FAR_HORIZON` by the option; the other two by removing the define locally, not
  committed): a picture of the Task 2 view matches the commit before the plan for that part.
- [ ] **Step 3: The spec's checks 1 to 9**, each ticked or marked not seen with the reason.
- [ ] **Step 4: Cost** (the user's machine): base first on the design's commit, then this branch, 1080p High, giants
  in view. Unticked until measured.
- [x] **Step 5: Write the notes, commit, push** to `ccr-8c506bc0-csy9pi`.

Done 2026-11-15: Step 1 by `javac` and the JUnit console (703 tests, all pass; Gradle needs a Java 25 JVM to
configure and did not run) and the numeric check (A to G pass). Step 2 by the compiled sources, not by a picture:
with Far Horizon off and both defines removed, every program at five option sets matches the commit before, comments
aside. Step 3 is in the spec's "Built" section, the checks not seen marked with the reason. Step 4 waits for a real
card. Pushed to this session's branch, `ccr-473d5ee4-vbov1c`.
