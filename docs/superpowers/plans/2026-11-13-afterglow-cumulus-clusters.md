# Cumulus Clusters (the Cumulus sky through the day) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cumulus clouds in the built-in pack become clusters with a place in the world and a life (build, hold,
decay), born by rules that know near from far, the time of day, the biome and the low sun, with four new options.

**Architecture:**
- **State:** the sky is cut into cells in wind space. A compute pass (`shadowcomp8`) keeps one cluster per cell in two
  images that are never cleared and wrap round the camera (as `eased_img` does), and each frame writes what every
  cell is *now* into a third image laid out in window order.
- **Drawing:** `cumulusDensity` takes its tower amount, cover swing and top from one filtered read of that third
  image, where it now takes them from `cumulusField`. The slow noise stays for the shapes and the region reads.
- **Rules:** all birth rules are pure functions in `lib/clouds/clusters.glsl`, called only by the pass, only at a
  birth or a seeding. Nothing about a living cluster depends on where the camera is.

**Tech Stack:** GLSL pack shaders (430 compute) compiled by `PackCompiler`; `shaders.properties` custom images and
uniforms; JUnit 5 (`BuiltinPackTest`); in-game checks and cost with the scripts in `.superpowers/sdd/`.

**Spec:** `docs/superpowers/specs/2026-11-05-afterglow-cumulus-day-sky-design.md`, plus the section "What the
clusters must carry" of `docs/superpowers/specs/2026-11-13-afterglow-cumulus-giants-design.md` (a size per cluster,
carried and not drawn; the image readable with a sampler). The C4 plan (`2026-10-22-afterglow-clouds-c4-polish.md`)
shows the test style and the shared-checkout rules, which still apply.

## Global Constraints

- Pack path: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders` (below: `shaders/`).
- Pack tests: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`. Full suite: `./gradlew :core:test --rerun`.
- **In-game steps need the user's machine.** `.superpowers/sdd/` (`cl.sh`, `clm.sh`) and `run/` are not in the
  repository. A worker without them does the code and JUnit steps, leaves the in-game steps unticked, and says so.
- Clusters exist only where `CUMULUS_NOISE_3D` is defined (images, Shadows on, `CLOUDS == 4`), outside the Nether and
  the End, in programs that march (`!defined CLOUDS_NO_MARCH`). Everywhere else Cumulus keeps today's sky. Every
  option value must compile in all of those cases.
- Mood options reach shaders only as `ag*` uniforms, never as macros. Every option has a name and a description in
  `lang/en_us.lang`. `BuiltinPackTest` loads with zero warnings; `highIsTheDefault` holds.
- **Budget:** Cumulus stays within 1.0 ms at 1080p Medium for all its passes. The new pass: under 0.05 ms. Reading
  the clusters: at most one texture read per density read more than today.
- Float images are sampled linear and clamped to the edge (`PackImages.java`); nothing may rely on a repeat.
- Engine changes: none. If a step seems to need one, stop and report.
- **Anti-goals** (spec): pops and swaps; clouds that react to the player's movement; a massive cloud forming overhead
  with Near Clouds low; an empty sky after loading or teleporting; the low sun blocked with Clear Sun on; far giants
  lost in haze; over budget.
- Rain, thunder and mountain weather keep their terms in `cumulusDensity`. The low mountain cloud is not touched.
- Commit after each task, with the attribution lines the session gives.

## Review Focus

1. **Cumulus Size moved while playing** (it is a live slider and scales the cells): the sky re-seeds full at the new
   size, with no garbage and no cell holding another size's cluster. Pinned in Task 2 (stamp) and Task 6 check 4.
2. **The first frames** after a pack reload or a far teleport (images all zero, or every stamp wrong): the sky is
   full from the first frame the clouds draw. Task 2 step 6, Task 6 check 4.
3. **The camera crossing a cell border**, and flying fast in a straight line for minutes: no pop as the window
   shifts; a cluster is the same before and after. Task 3 step 5.
4. **The clock:** standing still (`/tick freeze`, or `doDaylightCycle false`: no births, no deaths, no flicker),
   `/time set` forward and backward, and the hundred-day wrap of `afterglowWorldSeconds`. Task 2 step 6.
5. **Near Clouds 0 in rain and thunder:** the sky still fills as today. Task 3 step 5.

---

## File structure

| File | Responsibility |
|---|---|
| `shaders/lib/clouds/clusters.glsl` (new) | Cells, the images' layout, the rules of birth and life, and `clusterAt` for readers. Needs `lib/clouds/common.glsl`. |
| `shaders/shadowcomp8.csh` (new) | Keeps the clusters: seeds, ages, births; writes the "now" image. |
| `shaders/lib/clouds/cumulus.glsl` | Draws from `clusterAt` in place of `cumulusField(...).x` and `.y`. |
| `shaders/lib/settings.glsl`, `lib/uniforms.glsl`, `shaders.properties`, `lang/en_us.lang` | The four options, `agCloudMix`, `agHumid`, the three images, the pass's switches. |
| `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java` | Wiring and compile tests. |

## The numbers this plan decides (starting values; Task 6 tunes them in game)

- **Window:** `CLUSTER_SIZE = 64` cells each way. **Cell:** `1280.0 * agCumulus.x` blocks, in wind space
  (`(xz + cloudWind()) / cell`).
- **Images:**
  - `cloud_cluster_img`, rgba32f, 64 x 64, wraps: r birth time in cloud seconds (for an empty cell: when it next
    tries a birth), g life in seconds (0: empty), b the cloud time it was last updated, a stamp.
  - `cloud_cluster_kind_img`, rgba16f, 64 x 64, wraps: r towers 0..1, g cover 0..1, b size (1 today's; more for far
    births), a how flat (the top's scale at full growth, 0.6..1).
  - `cloud_cluster_now_img`, rgba16f, 64 x 64, window order (texel = cell less `clusterBase()`): r towers now,
    g cover now 0..1, b size, a top scale now.
- **Stamp:** `1.0 + tile.x + 32.0 * tile.y + 1024.0 * round(agCumulus.x * 4.0)`, tile = `mod(floor(cell / 64.0), 32.0)`.
- **Clock jump:** a cell whose `now - lastUpdated` is below 0 or above 20 seconds is re-seeded.
- **Life:** towers 480 to 900 s, puffs 240 to 480 s (by hash). Build the first 25%, decay the last 30%. Cover follows
  `smoothstep` up over the build and down over the decay; the top scale rises 0.5 to 1 over the build and sinks to
  0.6 over the decay. Empty cells wait 60 to 180 s between tries.
- **Near band:** radius `max(far, 512.0)`, easing to far over the next 400 blocks.
- **Day's arc** (`worldTime` ticks; each value is mixed from 1 by Cloud Day Cycle, blended over 1,000 ticks):

  | Part | Ticks | Near amount | Far amount | Flat | Far size | Tower share near |
  |---|---|---|---|---|---|---|
  | Morning | 23000 to 4500 | 1.5 | 0.6 | 0.6 | 1.0 | 0.3 |
  | Noon | 4500 to 7000 | 1.0 | 1.0 | 1.0 | 1.0 | 1.0 |
  | Afternoon | 7000 to 10500 | 0.35 | 1.6 | 1.0 | 1.5 | 1.0 |
  | Evening | 10500 to 13500 | 0.25 | 1.8 | 1.0 | 2.0 | 1.0 |
  | Night | 13500 to 23000 | 0.5 | 0.6 | 1.0 | 1.0 | 0.5 |

- **Biome, mornings only:** near amount times `1.0 + 0.5 * agHumid + 0.3 * agCold - 0.6 * agHot`.
- **Birth chance** of a try: `clamp(0.55 * amount * agAirMix.y, 0.0, 1.0)`, amount = the band's (near or far, mixed
  by the near share) arc value times Near Clouds or Far Clouds. **Towers:** a cluster is towers when a hash is below
  `0.33 * agCumulus.y` times the tower share (near) or times Far Clouds (far). **Cover:** 0.5 to 1 by hash.
  **Size:** near 1; far `1.0 + (far size - 1.0) * Far Clouds`, towers only.
- **Wind rule:** keep-out radius `clusterNearRadius() * (1.0 - min(agCloudMix.x, 1.0))`. A far birth whose path on
  the wind enters it has its life cut to end there; if that leaves under 120 s, no birth.
- **Clear Sun:** low-sun windows 11000 to 13200 ticks (sun toward -x) and 22800 to 1000 (toward +x). No birth where
  the life would overlap a window and the cell's bearing from the player is within
  `radians(30.0) * agCloudMix.w + atan(0.7 * cell / dist)` of the sun's.
- **Cover in the density:** the cluster's term is `-0.4 + 0.55 * coverNow`, used where `0.3 * field.y` is today, and
  mixed back to `0.3 * field.y` by `rainStrength`.

---

### Task 1: The four options and their uniforms

**Files:**
- Modify: `shaders/lib/settings.glsl` (after `CLOUD_TURBULENCE`, line 139), `shaders/lib/uniforms.glsl` (after
  `agCumulus`), `shaders/shaders.properties` (`agCumulus` line 226; `screen.CUMULUS_SETTINGS` line 332; `sliders`
  line 374; the `afterglow.kind` list near line 426), `shaders/lang/en_us.lang` (after `TOWER_HEIGHT`)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java` (the Cumulus page test near line 186)

**Interfaces:**
- Produces: `uniform vec4 agCloudMix` (x Near Clouds, y Far Clouds, z Cloud Day Cycle, w Clear Sun);
  `uniform float agHumid` (0..1, eased; swamps and jungles).

- [ ] **Step 1: Write the failing test.** In `BuiltinPackTest`, add `NEAR_CLOUDS`, `FAR_CLOUDS`, `CLOUD_DAY_CYCLE`,
  `CLEAR_SUN` to the list the Cumulus page test checks, and a test `cloudMixOptionsAreMoodUniforms` asserting the
  compiled Cumulus march (`cumulusMarchSource(Map.of())`) contains `agCloudMix` and contains none of the four macro
  names.
- [ ] **Step 2: Run** the pack tests. Expected: both fail (options not on the page; no `agCloudMix`).
- [ ] **Step 3: Add the options.**
  - `settings.glsl`: `#define NEAR_CLOUDS 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]`, `FAR_CLOUDS` the same,
    `#define CLOUD_DAY_CYCLE 1.0 // [0.0 0.25 0.5 0.75 1.0]`, `#define CLEAR_SUN 1.0 // [0.0 0.25 0.5 0.75 1.0]`.
  - `shaders.properties`: `uniform.vec4.agCloudMix=vec4(NEAR_CLOUDS, FAR_CLOUDS, CLOUD_DAY_CYCLE, CLEAR_SUN)`;
    `uniform.float.agHumid=smooth(216, if(in(biome, BIOME_SWAMP, BIOME_MANGROVE_SWAMP, BIOME_JUNGLE,
    BIOME_SPARSE_JUNGLE, BIOME_BAMBOO_JUNGLE), 1.0, 0.0), 8, 8) * BIOME_MOOD`; the four on the Cumulus screen after
    `TOWER_HEIGHT`, in `sliders`, and as `afterglow.kind.X = mood`.
  - `uniforms.glsl`: the two declarations, with a comment line each in the file's style.
  - `en_us.lang`, exact copy:
    - Near Clouds: "How many clouds form around you, from none to a full sky. Clouds you travel to stay as they are."
    - Far Clouds: "How many massive clouds form far off, and how big they grow. 0: none."
    - Cloud Day Cycle: "How much the time of day changes the sky: flatter, closer clouds in the morning, few near and massive far ones in the afternoon and evening. 0: the same mix all day."
    - Clear Sun: "How strongly clouds keep clear of the sun when it is low, so sunrise and sunset are framed, not hidden. 0: off."
  - Reference `agCloudMix` once in `cumulus.glsl` so the test's string is there: a function
    `float cumulusNearClouds() { return agCloudMix.x; }` (Task 2 uses it).
- [ ] **Step 4: Run** the pack tests. Expected: pass, zero warnings.
- [ ] **Step 5: Commit.**

### Task 2: The cluster state: cells, seeding and life

Births here use one flat rule (chance `0.55 * agAirMix.y`, towers by `0.33 * agCumulus.y`, size 1, flat 1), so the
state can be seen working before the real rules arrive in Task 4.

**Files:**
- Create: `shaders/lib/clouds/clusters.glsl`, `shaders/shadowcomp8.csh`
- Modify: `shaders/shaders.properties` (the Cumulus images block, lines 107 to 128), `shaders/lib/settings.glsl`
  (after `CLOUD_GROUND`, line 169)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes: `agCloudMix` (Task 1); `cloudWind()`, `cloudTime()` (`lib/clouds/common.glsl`).
- Produces, in `clusters.glsl`:
  - `#define CLOUD_CLUSTERS` in `settings.glsl`, under the same condition as `CLOUD_GROUND`.
  - `const float CLUSTER_SIZE = 64.0;`
  - `float clusterCell()` blocks across a cell.
  - `vec2 clusterBase()` the window's first cell: `floor((cameraPosition.xz + cloudWind()) / clusterCell()) - 32.0`.
  - `ivec2 clusterTexel(vec2 cell)` its wrapped texel; `float clusterStamp(vec2 cell)`.
  - `float clusterHash(vec2 cell, float salt)` 0..1, different for each cell and salt.
  - `vec2 clusterCentre(vec2 cell)` its centre in the world now (xz).
  - `vec2 clusterEnvelope(float age, float life)` x cover 0..1, y top scale, by the life numbers above.
  - `void clusterBirth(vec2 cell, float now, float salt, out vec2 life, out vec4 kind)`: `life.x` 0 for no birth,
    else the life in seconds; `kind` as `cloud_cluster_kind_img` holds it.
  - Under `#ifdef CLUSTER_WRITER`: the three `uniform image2D` declarations.

- [ ] **Step 1: Write the failing tests** in `BuiltinPackTest`:
  - `cumulusKeepsItsClustersWhereImagesAllowIt`: with `CLOUDS=4`, the compiled pack has a `shadowcomp8` compute
    program whose source contains `cloud_cluster_img`, `cloud_cluster_kind_img` and `cloud_cluster_now_img`.
  - `clustersAreOffWithoutShadowsAndInOtherStyles`: with `SHADOWS` off, and with `CLOUDS=3`, `shadowcomp8` is not
    among the compute programs, and the pack compiles. (Follow `cumulusBakesItsNoiseOnceWhereImagesAllowIt`, line
    273, for how the existing tests ask this of `shadowcomp1`.)
- [ ] **Step 2: Run** the pack tests. Expected: fail, no `shadowcomp8`.
- [ ] **Step 3: Declare the images and the pass's switches** in `shaders.properties`, in the existing Cumulus block:
  the three `image.` lines (`rgba rgba32f float false false 64 64` for the state, `rgba rgba16f half_float false
  false 64 64` for the other two); `program.shadowcomp8.enabled=false` in the `#else`; and the
  `program.world-1/` and `program.world1/` lines for `shadowcomp8`, with empty `shadowcomp8.csh` files in those
  folders if the other numbered passes have them.
- [ ] **Step 4: Write `clusters.glsl`** to the interface above. `clusterBirth` here uses the flat rule.
- [ ] **Step 5: Write `shadowcomp8.csh`** (430 compute, 8 x 8 local size, `workGroups = ivec3(8, 8, 1)`, header and
  includes as `shadowcomp2.csh`, `#define CLUSTER_WRITER`). One invocation is one cell of the window
  (`cell = clusterBase() + gl_GlobalInvocationID.xy`):

  ```
  load state and kind at clusterTexel(cell)
  if stamp is wrong, or now - lastUpdated < 0 or > 20:        // seeding
      clusterBirth(cell, now, salt = now)
      born:  birth = now - hash * life      (a random point of its life)
      not:   empty, next try at now + hash * 180
  else if empty and now >= next try:                          // a try
      clusterBirth(cell, now, salt = now)
      born:  birth = now;   not: next try at now + 60 + hash * 120
  else if alive and now - birth >= life:                      // death
      empty, next try at now + 60 + hash * 120
  store state (lastUpdated = now, stamp) and kind
  store into cloud_cluster_now_img at gl_GlobalInvocationID.xy:
      alive: (kind.towers, kind.cover * envelope.x, kind.size, kind.flat * envelope.y);  empty: (0, 0, 1, 1)
  ```

  `now` is `cloudTime()`. Salts must differ between a cell's tries (use the try's time).
- [ ] **Step 6: Run** the pack tests. Expected: pass. Then add to the same tests: every Cloud Quality and Cloud
  Resolution value still compiles with `CLOUDS=4` (the existing `everyCloudQualityCompilesForCumulus` and
  `everyCloudResolutionCompiles` cover it; run them).
- [ ] **Step 7: Commit.**

### Task 3: Draw from the clusters

**Files:**
- Modify: `shaders/lib/clouds/clusters.glsl`, `shaders/lib/clouds/cumulus.glsl` (`cumulusTowers` line 69,
  `cumulusTop` line 76, `cumulusDensity` lines 217 to 235)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes: `cloud_cluster_now_img` through its sampler `cloud_cluster_now_sampler`; `clusterBase()`,
  `clusterCell()`.
- Produces: `vec4 clusterAt(vec2 xz, vec3 field)` in `clusters.glsl`: x towers 0..1, y the cover term to add,
  z size, w top scale. `field` is `cumulusField(xz)`, which every caller already has or reads.
  - With `CLOUD_CLUSTERS` and not `CLOUDS_NO_MARCH`: one filtered read at
    `((xz + cloudWind()) / clusterCell() - clusterBase() + warp) / CLUSTER_SIZE`, where
    `warp = (field.yz - vec2(0.0, 0.5)) * 0.7` moves the read by up to a third of a cell so clusters do not sit on
    a grid; y is `mix(-0.4 + 0.55 * now.g, 0.3 * field.y, rainStrength)`. Outside the window (uv outside 0..1):
    `vec4(0.0, -0.4, 1.0, 1.0)`.
  - Otherwise today's sky: `vec4(field.x, 0.3 * field.y, 1.0, 1.0)`.

- [ ] **Step 1: Write the failing tests:**
  - `cumulusDrawsItsClustersWhereItKeepsThem`: `cumulusMarchSource(Map.of())` contains `cloud_cluster_now_sampler`
    and `clusterAt(`.
  - `cumulusKeepsTodaysSkyWithoutClusters`: with `SHADOWS` off and `CLOUDS=4`, the program that marches Cumulus
    (`deferred1`'s fragment source) compiles and does not contain `cloud_cluster_now_sampler`.
  - `waterReadsNoClusters`: the compiled `gbuffers_water` does not contain `cloud_cluster_now_sampler`.
- [ ] **Step 2: Run.** Expected: the first fails.
- [ ] **Step 3: Implement `clusterAt`**, and use it in `cumulus.glsl`:
  - `cumulusTowers(xz)`: `clusterAt(xz, cumulusField(xz)).x` plus the mountain afternoon term as today.
  - `cumulusTop(towers, xz)` gains a `float topScale` parameter and multiplies by it; `cumulusHeightIn` and
    `cumulusDensity` pass the cluster's w. `cumulusLayerTop` is unchanged.
  - `cumulusDensity`: one `clusterAt(worldPos.xz, field)` after the field read; its x where `field.x` is used, its y
    where `0.3 * field.y` is used in `cover`. Nothing else in the function changes. The size (z) is not used.
- [ ] **Step 4: Run** the pack tests. Expected: pass.
- [ ] **Step 5: Look at it (in game).** Spectator, noon, clear weather, High quality.
  - The sky has clusters with clear sky between; no straight edges or grid show from above (`tp @s ~ 600 ~`).
  - Fly in a straight line for two minutes, and back and forth across one spot: no cloud pops, and a cluster flown
    past is the same on the way back.
  - `/weather thunder` with Near Clouds 0: the sky fills as on the commit before.
  - Pack reload and `tp @s ~20000 ~ ~`: full sky from the first frames.
  - `/tick freeze`: nothing changes for a minute. `/time set 1000`, then `/time set 20000`: a new sky each time,
    nothing garbled.
- [ ] **Step 6: Commit.**

### Task 4: Where and when clusters are born: near and far, the day, the biome, the size

**Files:**
- Modify: `shaders/lib/clouds/clusters.glsl` (`clusterBirth` and the functions below)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes: `agCloudMix`, `agHumid`, `agHot`, `agCold`, `agAirMix.y`, `agCumulus.y`, `far`, `worldTime`.
- Produces:
  - `float clusterNearRadius()`; `float clusterNearShare(float dist)` 1 inside the near band, 0 past its ease.
  - `void clusterDayArc(float ticks, out float near, out float far_, out float flat, out float farSize,
    out float nearTowers)`: the table above, already mixed by `agCloudMix.z`.
  - `clusterBirth` (same signature) now decides by the "numbers" section: distance of `clusterCentre(cell)` from
    `cameraPosition.xz` at this moment, the arc at `worldTime`, the biome in the morning, the options.

- [ ] **Step 1: Write the failing test** `clusterBirthsFollowTheOptionsAndTheDay`: the `shadowcomp8` source contains
  `agCloudMix`, `agHumid`, `worldTime` and `clusterNearShare(`.
- [ ] **Step 2: Run.** Expected: fail.
- [ ] **Step 3: Implement** the three functions and the new `clusterBirth`. The camera's position is read only
  inside `clusterBirth`.
- [ ] **Step 4: Run** the pack tests. Expected: pass.
- [ ] **Step 5: Look at it (in game),** each after a pack reload so the sky is seeded by the new rules:
  - Near Clouds 0, Far Clouds 2, noon: nothing overhead, clusters all round the horizon.
  - Near Clouds 2, Far Clouds 0: the reverse.
  - Cloud Day Cycle 1 at `/time set` 2000, 6000, 9000, 12000: the sky after each matches the arc. At 0: the same
    mix each time.
  - `/time set 2000` in a swamp and in a desert: more, flatter near clouds in the swamp.
  - Fly to a far tower and circle it: it does not shrink, fade or change kind.
- [ ] **Step 6: Commit.**

### Task 5: The wind rule and Clear Sun

**Files:**
- Modify: `shaders/lib/clouds/clusters.glsl`
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Produces:
  - `vec2 clusterVelocity()`: how the clouds move in the world, blocks a second (the opposite of `cloudWind()`'s
    rate: `-vec2(cos(a), sin(a)) * 2.1 * agClouds.y`).
  - `float clusterTimeToNear(vec2 rel, vec2 velocity, float radius)`: seconds until a point at `rel` from the
    player, moving at `velocity`, enters the circle of `radius` round the player; 1e9 if never; 0 if inside.
  - `bool clusterInLowSun(vec2 rel, float ticks, float lifeSeconds)`: by the Clear Sun numbers above (20 ticks to a
    second; the windows repeat every 24000).
  - `clusterBirth` applies both after it has chosen a life: Clear Sun refuses the birth; the wind rule cuts the life
    of a far birth, and refuses it under 120 s.

- [ ] **Step 1: Write the failing test** `clustersKeepClearOfTheLowSunAndThePlayer`: the `shadowcomp8` source
  contains `clusterTimeToNear(` and `clusterInLowSun(`.
- [ ] **Step 2: Run.** Expected: fail.
- [ ] **Step 3: Implement.** `clusterTimeToNear` is the nearer root of the ray and circle meeting. At a seeding the
  wind rule is applied to the whole life before the random age is taken, so a seeded cluster that would already be
  past its cut is not born.
- [ ] **Step 4: Run** the pack tests. Expected: pass.
- [ ] **Step 5: Look at it (in game).**
  - Near Clouds 0, Cloud Speed 3, standing still for ten minutes in the afternoon: upwind clusters thin and die
    before they come overhead; new ones appear further out.
  - `/time set 11500` with Clear Sun 0, then 1, facing the sun (reload between): at 1 the sun is clear with clouds
    either side. The same at `/time set 23200`.
  - `/time set 9000`, wait in real time to sunset with Clear Sun 1: the sun's quarter empties by then without any
    cloud vanishing in a frame.
- [ ] **Step 6: Commit.**

### Task 6: Cost, the spec's checks, tuning

**Files:**
- Modify: `shaders/lib/clouds/clusters.glsl` (numbers only), `README.md` (the Cumulus options, where the others are
  listed), `docs/superpowers/specs/2026-11-05-afterglow-cumulus-day-sky-design.md` (a "Built" note with the final
  numbers and the cost table)

- [ ] **Step 1: Measure** with `clm.sh` at 1080p (set `overrideWidth/Height` in `run/options.txt`, restore after),
  Medium and High, this branch against the commit before Task 1, back to back on a quiet machine. Expected: Medium
  within 1.0 ms in all; the difference under 0.1 ms. If over, in this order: drop the warp in `clusterAt`; halve the
  pass to every other frame for cells past the near band.
- [ ] **Step 2: Run the spec's nine checks** ("How we'll know it works"), each with its on/off or before/after
  picture. For each failure, change numbers in the "numbers" section's terms only, and re-run that check.
- [ ] **Step 3: Check the history** sees nothing: a burst capture while a near cluster is in its decay shows no
  ghost trail or lag behind the cloud. If it does, that is a fault of the envelope's speed; lengthen the decay.
- [ ] **Step 4: Run** the full suite `./gradlew :core:test --rerun`. Expected: pass.
- [ ] **Step 5: Write up** the final numbers and the cost table in the spec's "Built" note, add the four options to
  `README.md`, and commit.
