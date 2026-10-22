# Clouds C2: Blocky Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the built-in pack volumetric Blocky clouds (vanilla-shaped cells with rounded corners, a few blocks deep,
marched and lit as a volume) and make them the default, with quality levels, smooth motion and a cheap path for
reflections.

**Architecture:**
- `lib/clouds/blocky.glsl` holds the shape: density at a world point.
- `lib/clouds/march.glsl` holds the volume march and its light, written for any density function so C3's Cumulus can
  reuse it.
- The light terms both styles share (sun, sky, afterglow) move into `lib/clouds/common.glsl`.
- `clouds.glsl` dispatches by `CLOUDS`.
- A new mod uniform `afterglowWorldSeconds` gives smooth game-time seconds, so clouds stop stepping at 20 Hz.

**Tech Stack:** GLSL pack shaders compiled by Afterglow's `PackCompiler` (shaderc); Java 25 (`core` module) for the
uniform; JUnit 5 (`BuiltinPackTest`, `FrameStatesTest`, `UniformLayoutTest`); in-game checks with `.superpowers/sdd/cl.sh`.

**Spec:** `docs/superpowers/specs/2026-10-21-afterglow-clouds-design.md` (step C2: Blocky, the march, the light,
quality levels, Blocky as the default). C1's plan and its rulings are in
`docs/superpowers/plans/2026-10-21-afterglow-clouds-c1-foundation.md`.

## Global Constraints

- Vulkan through Afterglow only. Must compile with shadows off and in the Nether and the End (clouds off there).
- Mood options are never read as macros in shaders. They reach shaders as `ag*` uniforms.
- Every option and page has a name and a description in `lang/en_us.lang`.
- `BuiltinPackTest` loads with zero warnings, every preset compiles, and every quality value compiles on its own.
- `highIsTheDefault`: the option defaults equal the High profile.
- Budget (spec, success criterion 6): Blocky at Medium quality (the High profile) ≤ 0.5 ms of GPU time at 1080p,
  measured within one batch.
- Do not measure GPU cost while another game or GPU-heavy app runs.
- **Shared checkout:** other Claude sessions work in this checkout and on `clouds-c1` (the sun session) and in a
  worktree branched from it (the fog/water session). Before every Gradle run or game launch, message both and wait
  for an ack; send "done" afterwards. Stage only your own hunks in shared files (`reflect.glsl`, `composite.glsl`,
  `deferred1.glsl`, `settings.glsl`, `shaders.properties`, `lang`).
- Pack path: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders` (below: `shaders/`).
- JDK: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`.
- Pack tests: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`. Full suite: `./gradlew :core:test --rerun`.

## Decisions this plan makes beyond the spec

- **`colortex7` (cloud distance) is dropped from C2.** The haze already gets each cloud's distance inside `cloudsTo`,
  and nothing reads the buffer yet. Add it in C4 if light shafts need it. Update the spec in Task 5.
- **Cell grid:** 12 blocks, the game's own. Each cell's on/off comes from `noisetex.r` read at the cell's texel
  (`uv = (cell + 0.5) / 256`), so one noise tile is 256 cells (3072 blocks) and clumps are about 8 cells across, like
  the game's cloud map.
- **Layer depth:** 10 blocks times Cloud Thickness. The bottom sits at `cloudAltitude()`.
- **Extinction:** `CLOUD_SIGMA = 0.12` per block at density 1 (×1.5 in rain). A 12-block cell lets about a quarter of
  the light through.
- **Quality levels:**

  | Level | Steps | Light reads | Face wear |
  |---|---|---|---|
  | Low | 8 | 2 | no |
  | Medium | 16 | 3 | yes |
  | High | 24 | 4 | yes |
  | Ultra | 40 | 6 | yes |

  Light reads are taken at 1.5, 4, 9, 18, 30 and 45 blocks toward the sun.
- **Furthest march: 16 000 blocks.** Past that the haze has taken the clouds.
- **From below the layer, rays below the horizon meet no clouds.** This fixes C1's deferred far-shell minor for every
  style.
- **Smooth time:** the mod computes `afterglowWorldSeconds`, kept within one tick of the game clock, so it never runs
  ahead when the daylight cycle is off. It repeats every 100 days, like C1's `cloudTime()`.
- **No empty-space skipping in C2** (the spec leaves it to the builder). Task 5's measurement decides if it is needed.

## Review Focus

1. **Eye inside the layer** (flying at cloud height): the view must fog into cloud and out again with no seam where
   the march starts at the eye. Pinned by the `inside` look check in Task 3.
2. **Rays grazing the layer** (looking at the horizon from just below or above): the march span gets very long; steps
   must stay capped so cost does not explode and no banding shows. Pinned by the `horizon` check and the step cap
   assertion in Task 2.
3. **Clock stopped or time set** (`doDaylightCycle false`, `/time set`): clouds must hold still, or jump once, never
   jitter. Pinned by the `FrameStatesTest` cases in Task 1.
4. **Reflections cost:** a water-heavy view must not march per water pixel. Pinned by Task 4's test that
   `gbuffers_water` has no `marchClouds(`.
5. **Rain:** the deck must go grey and full, without turning black or purple. Pinned by the `rain` check in Task 3.

---

### Task 1: Smooth world clock for the clouds

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/FrameState.java` (new component `float afterglowWorldSeconds` before
  `GameValues game`; one javadoc line)
- Modify: `core/src/main/java/dev/afterglow/core/FrameStates.java` (compute it; new static helper)
- Modify: `core/src/main/java/dev/afterglow/core/UniformLayout.java` (`add("afterglowWorldSeconds", Type.FLOAT, ...)`
  beside `afterglowJitter`)
- Modify: `core/src/test/java/dev/afterglow/core/UniformLayoutTest.java` (its three `new FrameState(...)` calls)
- Modify: `shaders/lib/uniforms.glsl`, `shaders/lib/clouds/common.glsl` (`cloudTime()` returns the new uniform)
- Test: `core/src/test/java/dev/afterglow/core/FrameStatesTest.java`, `BuiltinPackTest.java`

**Interfaces:**
- Produces: `public static float FrameStates.smoothWorldSeconds(Float previous, long dayTime, float frameSeconds)`.
  It returns `clamp(previous + frameSeconds, tick, tick + 0.05)`, where
  `tick = floorMod(dayTime, 100 * 24000) / 20.0`; with `previous == null` it returns `tick`.
  Also produces the GLSL uniform `float afterglowWorldSeconds`.

- [ ] **Step 1: Write the failing tests**

In `FrameStatesTest`:

```java
@Test
void worldSecondsRunSmoothlyWithinATick() {
    assertEquals(300.016f, FrameStates.smoothWorldSeconds(300.0f, 6000L, 0.016f), 1e-4f);
}

@Test
void worldSecondsHoldWhenTheClockStops() {
    // doDaylightCycle off: the tick never moves, so the clouds stay at most one tick ahead and then hold.
    assertEquals(300.05f, FrameStates.smoothWorldSeconds(300.04f, 6000L, 0.016f), 1e-4f);
}

@Test
void worldSecondsJumpWithATimeCommand() {
    assertEquals(900.0f, FrameStates.smoothWorldSeconds(300.0f, 18000L, 0.016f), 1e-4f);
    assertEquals(150.0f, FrameStates.smoothWorldSeconds(300.0f, 3000L, 0.016f), 1e-4f);
}

@Test
void worldSecondsRepeatEveryHundredDays() {
    assertEquals(300.0f, FrameStates.smoothWorldSeconds(null, 100L * 24000L + 6000L, 0.016f), 1e-4f);
}
```

In `UniformLayoutTest`: assert that the layout has a `float` named `afterglowWorldSeconds` that reads the value
passed to the constructor. Copy the style of an existing per-uniform assertion in that file.

In `BuiltinPackTest`:

```java
@Test
void theCloudsMoveWithTheSmoothWorldClock() throws Exception {
    String deferred1 = deferred1Source(Map.of());
    assertTrue(deferred1.contains("afterglowWorldSeconds"), "smooth seconds, not whole ticks");
    assertFalse(deferred1.contains("float(worldTime) / 20.0"), "no 20 Hz steps");
}
```

- [ ] **Step 2: Run them and see them fail**

Run: `./gradlew :core:test --tests '*FrameStatesTest*' --tests '*UniformLayoutTest*' --tests '*BuiltinPack*theCloudsMoveWith*' --rerun`
Expected: compile failure (`smoothWorldSeconds` missing), then FAIL once it compiles.

- [ ] **Step 3: Implement**

- Add the helper to `FrameStates`. In `from(...)`, pass `smoothWorldSeconds(previous == null ? null : previous.afterglowWorldSeconds(), in.dayTime(), in.frameTime())`.
- Register the uniform in `UniformLayout`.
- In the pack:
  - `uniforms.glsl`: `uniform float afterglowWorldSeconds;`. Remove `worldTime`/`worldDay` if nothing else uses them;
    grep first.
  - `common.glsl`: `cloudTime()` returns `afterglowWorldSeconds`. Fix its comment: it runs smoothly, holds when the
    game's clock does, and jumps once every hundred days.

- [ ] **Step 4: Run them and see them pass, then the full suite**

Run: `./gradlew :core:test --rerun`
Expected: BUILD SUCCESSFUL, 0 failures.

- [ ] **Step 5: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/FrameState.java core/src/main/java/dev/afterglow/core/FrameStates.java core/src/main/java/dev/afterglow/core/UniformLayout.java core/src/test/java/dev/afterglow/core src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/lib/uniforms.glsl src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/lib/clouds/common.glsl
git commit -m "Give packs smooth game-time seconds and move the built-in pack's clouds with them, not in whole ticks"
```

### Task 2: Blocky clouds marched as a volume, and the options that choose them

**Files:**
- Create: `shaders/lib/clouds/blocky.glsl`, `shaders/lib/clouds/march.glsl`
- Modify: `shaders/lib/clouds.glsl` (dispatch by style), `shaders/lib/clouds/common.glsl` (`layerSpan`)
- Modify: `shaders/lib/settings.glsl`, `shaders/shaders.properties`, `shaders/lang/en_us.lang`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `cloudAltitude()`, `cloudWind()`, `shellHits()`, `cloudHaze()` (C1); `afterglowWorldSeconds` (Task 1).
- Produces:
  - Options:
    - `CLOUDS` gains value `3` (Blocky) and defaults to 3.
    - `CLOUD_QUALITY 2 // [1 2 3 4]` (Low, Medium, High, Ultra; a quality option, so it reloads the pack).
    - `CLOUD_THICKNESS 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]` (mood).
  - `agClouds` becomes `vec4(CLOUD_ALTITUDE, CLOUD_SPEED, WIND_DIRECTION, CLOUD_THICKNESS)`. Change `uniforms.glsl` to
    `vec4`; C1's `.x/.y/.z` reads are unchanged.
  - `common.glsl`:
    - `float cloudDepth()` = `10.0 * agClouds.w`.
    - `vec2 layerSpan(float eyeY, float dirY, float bottom, float top)`: the distances along the ray where it is
      inside the layer between the two shells, `(-1, -1)` for none. Rules:
      - below the bottom: no hit for `dirY <= 0`, else `[bottom.x, top.x]`;
      - above the top: `[top.x, bottom.x]`, or `top.y` when the bottom is missed;
      - inside: `[0, top.x]` going up, `[0, bottom.x]` going down, or `top.y` when the bottom is missed.
      Clamp the far end to `16000`.
  - `blocky.glsl`: `float blockyDensity(vec3 worldPos, float detail)`, 0..1.
  - `march.glsl`: `vec4 marchClouds(vec3 viewDir, vec3 dir, vec2 span, float sceneDistance)` returns premultiplied
    colour and alpha with the haze already applied. It calls the style's density through
    `#define CLOUD_DENSITY(p, detail)`, set by `clouds.glsl` to `blockyDensity(p, detail)`, so C3 swaps in Cumulus.
  - `const int CLOUD_STEPS` and `const int CLOUD_LIGHT_READS` in `march.glsl`, set by an `#if CLOUD_QUALITY` chain
    (table above). They are constants, not macros, so the compiled source keeps their names; the step-cap test reads
    them.

- [ ] **Step 1: Write the failing tests**

```java
@Test
void blockyCloudsAreTheDefaultAndAreMarched() throws Exception {
    String deferred1 = deferred1Source(Map.of());
    assertTrue(deferred1.contains("blockyDensity("), "Blocky by default");
    assertTrue(deferred1.contains("marchClouds("), "marched as a volume");
    assertFalse(deferred1Source(Map.of("CLOUDS", "2")).contains("marchClouds("), "Soft is read once, not marched");
}

@Test
void theProfilesChooseTheirClouds() throws Exception {
    PackScreens screens = PackScreens.parse(properties());
    assertEquals("1", screens.profile("POTATO").get("CLOUDS"));
    assertEquals("2", screens.profile("LOW").get("CLOUDS"));
    assertEquals("3", screens.profile("MEDIUM").get("CLOUDS"));
    assertEquals("1", screens.profile("MEDIUM").get("CLOUD_QUALITY"));
    assertEquals("3", screens.profile("HIGH").get("CLOUDS"));
    assertEquals("2", screens.profile("HIGH").get("CLOUD_QUALITY"));
    assertEquals("3", screens.profile("ULTRA").get("CLOUDS"));
    assertEquals("3", screens.profile("ULTRA").get("CLOUD_QUALITY"));
}

@Test
void theMarchHasACappedNumberOfSteps() throws Exception {
    // A ray that grazes the layer crosses thousands of blocks of it: the step count is capped, not set by the length.
    assertTrue(deferred1Source(Map.of("CLOUD_QUALITY", "4")).contains("min(2 * CLOUD_STEPS"), "capped at twice the level's steps");
}
```

Add `"CLOUD_THICKNESS"` to `theFinerControlsAreAllMood`, and `CLOUD_QUALITY` and `CLOUD_THICKNESS` to
`theCloudsHaveAPageOfTheirOwn`.
Blocky becomes the default, so `farCloudsAreShadedWithoutTheirFineDetail` (a C1 test about Soft) must now compile
with `Map.of("CLOUDS", "2")`.

- [ ] **Step 2: Run them and see them fail**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: FAIL in the three new tests and the two extended ones.

- [ ] **Step 3: Write `blocky.glsl`**

`blockyDensity(worldPos, detail)` works in cell units. With `q = (worldPos.xz + cloudWind()) / 12.0`:
- `cell = floor(q)`, `p = fract(q)`, `v = (worldPos.y - cloudAltitude()) / cloudDepth()`; outside `0..1` the density
  is 0.
- `on(c)` is `noisetex.r` read at `(c + 0.5) / 256.0` and passed through the coverage threshold
  `mix(0.55, 0.35, rainStrength) - (agAirMix.y - 1.0) * 0.2`. The read is linear-filtered, so it lands exactly on
  the texel.
- Return 0 if the own cell is off.
- Distance to an exposed side: per axis, the distance to the left or right face whose neighbour cell is off, else
  `1e3`. Do the same for z. Call the two distances `dx` and `dz`.
- Rounded slab:
  ```glsl
  float inset = 0.35 * pow(abs(2.0 * v - 1.0), 3.0);   // faces pulled in near top and bottom
  float r = 0.25;                                        // corner radius, in cells
  float sd = r - length(max(vec2(r) - vec2(dx, dz), 0.0)) - inset;
  float density = smoothstep(0.0, 0.08, sd);
  ```
- At `detail > 0` (Medium and up), wear the faces with
  `density *= 1.0 - 0.25 * detail * texture2D(noisetex, worldPos.xz / 96.0 + worldPos.y / 64.0).g`.

- [ ] **Step 4: Write `layerSpan` and `march.glsl`, and dispatch in `clouds.glsl`**

The march:
- Steps: `n = min(2 * CLOUD_STEPS, max(CLOUD_STEPS, int((span.y - span.x) / 24.0)))`. Each step is
  `ds = (span.y - span.x) / n`.
- Start offset: interleaved gradient noise of `gl_FragCoord.xy`, shifted each frame by `frameCounter * 0.618034`.
- Stop at `sceneDistance`, and once `T < 0.02`.
- Per step:
  - `sigma = CLOUD_SIGMA * (1 + 0.5 * rainStrength) * density`
  - `stepT = exp(-sigma * ds)`
  - `color += T * S * (1 - stepT)`
  - `distSum += t * T * (1 - stepT)`
  - `T *= stepT`
- `S` (the light at the point) for now:
  `cloudSunLightPlaceholder = sunLight * exp(-tauToSun) + skyLight * 0.6`. Here `tauToSun` sums density at the light
  reads times their spacing times `CLOUD_SIGMA`. Reuse the sun and sky colour expressions from `softLight`; Task 3
  replaces this.
- Alpha is `1 - T`. The haze distance is `distSum / max(alpha, 1e-4)`. Multiply by `agCloudTint`.

In `clouds.glsl`, for `CLOUDS == 3`, `cloudsTo` uses `dir`, `layerSpan(cameraPosition.y, dir.y, alt, alt + cloudDepth())`
and an early out when `span.x > sceneDistance`, then calls `marchClouds`. Soft keeps its C1 path, including the ±12
block fade. Blocky has no fade: inside the layer the march starts at the eye. Gate `blocky.glsl` and `march.glsl`
with `CLOUDS == 3`.

- [ ] **Step 5: Options, profiles, names**

- `settings.glsl`: `CLOUDS 3 // [0 1 2 3]`, plus `CLOUD_QUALITY` and `CLOUD_THICKNESS` (values above).
- `shaders.properties`:
  - `agClouds` becomes `vec4(..., CLOUD_THICKNESS)`, with a mood mark for `CLOUD_THICKNESS`.
  - `CLOUD_QUALITY` and `CLOUD_THICKNESS` go on `screen.CLOUD_SETTINGS` (replace two of its `<empty>` cells).
  - `CLOUD_THICKNESS` goes into `sliders`.
  - Profiles: `POTATO CLOUDS=1`, `LOW CLOUDS=2`, `MEDIUM CLOUDS=3 CLOUD_QUALITY=1`, `HIGH CLOUDS=3 CLOUD_QUALITY=2`,
    `ULTRA CLOUDS=3 CLOUD_QUALITY=3`.
- `en_us.lang`:
  - `value.CLOUDS.3=Blocky`.
  - The `CLOUDS` comment names Blocky first: the game's cloud shapes with depth, lit sides and shaded bases.
  - Names, comments and values for Cloud Quality (Low/Medium/High/Ultra; the comment says it sets how finely
    clouds are drawn) and Cloud Thickness.

- [ ] **Step 6: Run the tests and see them pass**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: PASS.

- [ ] **Step 7: Look at it**

Run: `bash .superpowers/sdd/cl.sh c2a noon horizon above inside set`

Expected:
- cells in the game's shapes, with depth and rounded corners;
- horizon clouds sinking into haze, without banding;
- `above`: tops seen from above;
- `inside`: fog of cloud where a cell surrounds the eye;
- no sparkle (check with `JVMX=-Dafterglow.testSpin=30` on `horizon`).

The lighting is still plain, which is expected until Task 3.

- [ ] **Step 8: Commit**

```bash
git add <your files only; leave other sessions' hunks unstaged>
git commit -m "Add Blocky clouds to the built-in pack: the game's cloud shapes given depth and marched as a volume, the new default"
```

### Task 3: The light in the clouds

**Files:**
- Modify: `shaders/lib/clouds/common.glsl` (shared light terms)
- Modify: `shaders/lib/clouds/march.glsl` (the light at a point)
- Modify: `shaders/lib/clouds/soft.glsl` (use the shared terms; no visible change)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces in `common.glsl`. Each is today's expression from `softLight`, moved unchanged:
  - `vec3 cloudSunLight()`: the sun's and moon's light at cloud height, with the golden-hour rose tint.
  - `vec3 cloudSkyLight()`: `skyAmbient()`, greyed by golden hour.
  - `vec3 cloudAfterglow(vec3 viewDir)`: the afterglow colour × its time window × `agTwilight.z` × sun side × 0.3,
    without the density factor.

- [ ] **Step 1: Write the failing test**

```java
@Test
void bothStylesShareTheCloudLight() throws Exception {
    for (String style : java.util.List.of("2", "3")) {
        String deferred1 = deferred1Source(Map.of("CLOUDS", style));
        assertTrue(deferred1.contains("cloudSunLight("), "sun light shared, style " + style);
        assertTrue(deferred1.contains("cloudAfterglow("), "afterglow shared, style " + style);
    }
    assertTrue(deferred1Source(Map.of()).contains("scatterPhase("), "Blocky scatters light by angle");
}
```

- [ ] **Step 2: Run it and see it fail**

Run: `./gradlew :core:test --tests '*BuiltinPack*bothStylesShare*' --rerun`
Expected: FAIL (`cloudSunLight(` missing).

- [ ] **Step 3: Move the shared terms, then light the march**

`S` at a point, with `v` its height fraction in the layer, `c = dot(viewDir, sun direction)`, and `tau` the optical
depth toward the sun from the light reads:

```glsl
// Light that has bounced inside the cloud: three ever weaker, ever wider rounds (an approximation of multiple scattering).
float energy = 0.0;
for (int o = 0; o < 3; o++) {
    float k = pow(0.5, float(o));
    float phase = mix(scatterPhase(c, 0.8 * k), scatterPhase(c, -0.3 * k), 0.3);
    energy += k * exp(-tau * k) * phase;
}
// Dark just inside the sunlit edges, as real cumulus is (the powder effect).
float powder = 1.0 - exp(-2.0 * density * 6.0);
vec3 S = cloudSunLight() * energy * mix(1.0, powder, 0.6) * 4.0
       + cloudSkyLight() * mix(0.35, 1.0, v)                       // the sky lights the tops more than the bases
       + cloudSunLight() * 0.06 * (1.0 - v)                         // light bounced up from the sunlit ground
       + cloudAfterglow(viewDir) * pow(1.0 - v, 2.0) * 2.0;         // the afterglow burns on the bases
```

The `4.0` and `2.0` are starting points. Tune them in Step 5 so noon clouds have white sunlit tops and grey bases,
and a golden-hour cloud's lit edge is gold.

Rain: multiply the sun terms by `1 - 0.7 * rainStrength` and the sky term by `1 - 0.25 * rainStrength`.

`softLight` keeps its own shade and forward terms but uses `cloudSunLight()`, `cloudSkyLight()` and
`cloudAfterglow(viewDir) * (0.5 + 0.7 * density)`. The result must be the same as before.

- [ ] **Step 4: Run the tests and see them pass**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: PASS.

- [ ] **Step 5: Look at it and tune**

Run:
- `bash .superpowers/sdd/cl.sh c2b noon set glow2 rain inside above`
- `MORE='"CLOUDS": "2"' bash .superpowers/sdd/cl.sh c2b-soft noon glow2`

Contact-sheet the shots beside the user's Complementary shots `2026-10-21_21.22.44.png` (12000) and
`2026-10-21_21.23.05.png` (13100) at -82 65 -89. Add a `cl.sh` view `valley`:
`time set 12000;weather clear;tp @s -82 65 -89 90 0`. Add `valley2` at 13100.

Expected:
- lit tops, shaded bases and lit sides;
- a silver edge toward the sun;
- golden edges at `set`;
- bases rose at the afterglow;
- rain grey, not black or purple;
- `inside` fogs smoothly;
- Soft unchanged against C1's `cl-c1b-noon`.

- [ ] **Step 6: Commit**

```bash
git commit -m "Light the built-in pack's Blocky clouds: bright edges toward the sun, light that bounces inside them, sky on the tops and the afterglow on their bases"
```

### Task 4: Cheap clouds in reflections

**Files:**
- Modify: `shaders/lib/clouds.glsl` (new `cloudsInReflection`), `shaders/lib/reflect.glsl` (one call; a shared file,
  so keep the sun session's `sunSeen(dir)` line)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces: `vec4 cloudsInReflection(vec3 viewDir)`.
  - Soft: `cloudsTo(viewDir)`.
  - Blocky: one `blockyDensity` read where the ray meets the layer's middle shell, with `detail` 0. Lit with
    `cloudSunLight() * 0.8 + cloudSkyLight() * 0.7`, tinted and hazed. No march.

- [ ] **Step 1: Write the failing test**

```java
@Test
void reflectionsShowCloudsWithoutMarchingThem() throws Exception {
    PackCompiler.CompiledPack pack = compile(Map.of());
    String water = pack.gbufferPrograms().stream().filter(p -> p.programName().equals("gbuffers_water")).findFirst()
        .orElseThrow().fragmentSource();
    assertTrue(water.contains("cloudsInReflection("), "water reflects the clouds");
    assertFalse(water.contains("marchClouds("), "but does not march them per water pixel");
}
```

- [ ] **Step 2: Run it and see it fail**

Run: `./gradlew :core:test --tests '*BuiltinPack*reflectionsShow*' --rerun`
Expected: FAIL (`marchClouds(` present through `reflect.glsl`, or `cloudsInReflection(` missing).

- [ ] **Step 3: Implement**

In C1's `theCloudsSitOnACurvedShellAndKeepTheirCallers`, change the water assertion to `cloudsInReflection(`.
Add `cloudsInReflection`. In `reflect.glsl` call it instead of `cloudsTo(dir)`. Make sure `march.glsl` is reached
only from `cloudsTo`, so the water program never includes `marchClouds`. If `reflect.glsl` includes `clouds.glsl`,
split the march behind `#ifndef CLOUDS_NO_MARCH`, or move the include, whichever keeps the water program free of it.

- [ ] **Step 4: Run the tests and see them pass**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: PASS.

- [ ] **Step 5: Look at it**

Run: `bash .superpowers/sdd/cl.sh c2c noon horizon`
Expected: the lake reflects Blocky clouds in the right places, with no hard ghost edges, matching the sky above it.

- [ ] **Step 6: Commit**

```bash
git commit -m "Show the built-in pack's Blocky clouds in water with one read instead of a march"
```

### Task 5: Cost, spec and hand-over

**Files:**
- Create: `.superpowers/sdd/clm.sh` (git-ignored; copy of `measure3.sh`, with view
  `tp @s -860 63 332 -45 -15;time set noon;weather clear` so sky fills the upper half)
- Modify: `docs/superpowers/specs/2026-10-21-afterglow-clouds-design.md`

- [ ] **Step 1: Measure**

Ask the other sessions for the game, and make sure nothing else is using the GPU. Then, in one batch:

```bash
bash .superpowers/sdd/clm.sh c2-off afterglow:default true '{"CLOUDS": "0"}'
bash .superpowers/sdd/clm.sh c2-soft afterglow:default true '{"CLOUDS": "2"}'
bash .superpowers/sdd/clm.sh c2-blocky-low afterglow:default true '{"CLOUD_QUALITY": "1"}'
bash .superpowers/sdd/clm.sh c2-blocky-med afterglow:default true '{}'
bash .superpowers/sdd/clm.sh c2-blocky-high afterglow:default true '{"CLOUD_QUALITY": "3"}'
```

Expected: the `deferred1` GPU pass time minus `c2-off` is ≤ 0.5 ms for `c2-blocky-med`, and Soft is ≤ 0.15 ms.
- If Medium is over budget, add empty-space skipping first: read the cell mask at each step, and step a whole
  cell's length through empty cells. Measure again, and ledger the result.
- If it is still over, report the numbers to the user rather than cutting quality silently.

- [ ] **Step 2: Update the spec**

- C2 is done.
- `colortex7` moves to C4, if shafts need it.
- Record the measured costs.
- Quality steps and light reads as built.

- [ ] **Step 3: Run the full suite**

Run: `./gradlew :core:test --rerun`
Expected: BUILD SUCCESSFUL, 0 failures.

- [ ] **Step 4: Show the user**

Send:
- a contact sheet of `c2b` noon, set, glow2, rain, inside and above;
- the `valley` and `valley2` shots beside the user's Complementary shots;
- the cost table.

Ask whether Blocky is right before C3 (Cumulus) starts.

- [ ] **Step 5: Commit**

```bash
git commit -m "Note what the clouds' second step settled and cost in their design"
```
