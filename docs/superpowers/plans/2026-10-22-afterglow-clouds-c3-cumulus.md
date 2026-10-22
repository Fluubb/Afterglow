# Clouds C3: Cumulus Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add Cumulus (`CLOUDS 4`) to the built-in pack. Small puffs and big towers are fixed in the world, lit by the
existing march, with alpenglow on the tower tops, a fade into the sky far out, wrapping round terrain, turbulence and
a chosen distance.

**Architecture:**
- `lib/clouds/cumulus.glsl` gives the density at a point and plugs into C2's march through `CLOUD_DENSITY`. Small
  style hooks (`CLOUD_HEIGHT_IN`, `CLOUD_STYLE_SIGMA`, `CLOUD_LIGHT_REACH`) let the march serve both styles without a
  copy.
- The shape reads a 3D noise volume:
  - `shadowcomp1` bakes it once into a pack image.
  - Where images or the shadow pass are missing, it falls back to the same layout made from two reads of `noisetex`.
- `shadowcomp2` scatters the shadow map into a small terrain height map (`cloud_ground_img`), which the density reads
  to part the clouds round terrain.
- A new mod uniform, `thunderStrength`, drives the towers and the lightning.

**Tech Stack:** GLSL pack shaders compiled by `PackCompiler` (shaderc); Java 25 `core` for the uniform; JUnit 5
(`BuiltinPackTest`, `UniformLayoutTest`); in-game checks with `.superpowers/sdd/cl.sh`, cost with `clm.sh`.

**Spec:** `docs/superpowers/specs/2026-10-22-afterglow-clouds-c3-cumulus-design.md`. Parent:
`docs/superpowers/specs/2026-10-21-afterglow-clouds-design.md`. C2's plan (`2026-10-22-afterglow-clouds-c2-blocky.md`)
shows the test style.

## Global Constraints

- Branch `clouds-c3` (from `clouds-c1` at 74c3e06; the spec is be5d76c).
- Vulkan through Afterglow only. Every option value must compile with shadows off, without images, and in the Nether
  and the End (clouds off there).
- Mood options reach shaders only as `ag*` uniforms, never as macros.
- Every option and page has a name and a description in `lang/en_us.lang`.
- `BuiltinPackTest` must load with zero warnings, and every preset and every quality value must compile.
  `highIsTheDefault` must hold.
- Blocky stays the default style. Cumulus is in no profile.
- Cumulus at High quality, Cumulus Distance 4000 and wrapping on must cost ≤ 1.0 ms of GPU time at 1080p over no
  clouds. Measure back to back with `clm.sh`, never while another game or GPU-heavy app runs.
- Anti-goals (the user's words): no flat clouds that ignore the angle they are seen from, no banding when turning, no
  light that does not follow the sun. Plus the parent's: no sparkle, no hard edges, no purple dusk clouds.
- **Shared checkout:** other Claude sessions use this checkout and `run/`.
  - Before any Gradle run or game launch, message every session `ListAgents` shows and wait for "go". Send "done"
    afterwards.
  - Kill only `KnotClient|fabric.dli`.
  - `run4.sh` rewrites `run/config/afterglow.json`: back it up and restore it.
  - Stage only your own hunks in shared files.
- Pack path: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders` (below: `shaders/`).
- JDK: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`.
- Pack tests: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`. Full suite: `./gradlew :core:test --rerun`.

## Decisions this plan makes beyond the spec

- **Options:**
  - Mood, all in `uniform.vec4.agCumulus=vec4(CUMULUS_SIZE, TOWER_AMOUNT, TOWER_HEIGHT, CLOUD_TURBULENCE)` and
    `uniform.float.agCloudWrap=CLOUD_WRAP`:
    - `CUMULUS_SIZE 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]`
    - `TOWER_AMOUNT 1.0 // [0.0 0.25 0.5 0.75 1.0 1.25 1.5 2.0]`
    - `TOWER_HEIGHT 1.0 // [0.5 0.75 1.0 1.25 1.5 2.0]`
    - `CLOUD_TURBULENCE 1.0 // [0.0 0.25 0.5 1.0 1.5 2.0]`
    - `CLOUD_WRAP 1.0 // [0.0 0.5 1.0 1.5 2.0]`
  - Quality: `CUMULUS_DISTANCE 4000 // [1000 2000 3000 4000 6000 8000]`.
- **Sizes:**
  - Puffs are 25 blocks deep × Cloud Thickness. Towers are 150 × Tower Height, and ×1.5 at full thunder.
  - Puff noise repeats every 384 blocks × Cumulus Size, and tower noise every 1536 × Cumulus Size.
  - The tower field is `noisetex.r` at `xz / (32000 × size)`, which gives regions about 1000 blocks across.
- **March hooks** (macros set by `clouds.glsl` before including `march.glsl`; defaults are Blocky's):
  - `CLOUD_HEIGHT_IN(p)`, 0..1 up the local cloud.
  - `CLOUD_STYLE_SIGMA`: 0.12 for Blocky, 0.07 for Cumulus.
  - `CLOUD_LIGHT_REACH`, which scales the light read distances: 1.0 for Blocky, 2.2 for Cumulus (reads out to about
    100 blocks).
- **Noise volume** `cloud_noise_img`:
  - RGBA8, 65³ texels. Texel 64 repeats texel 0 on each axis, because pack image samplers clamp to the edge. Read at
    `0.5 + fract(q) × 64` texels.
  - R holds Perlin-Worley billows. G, B and A hold inverted Worley fbm at 8, 16 and 32 cells per tile.
  - `shadowcomp1` bakes it only while `cloud_flags_img` (r32ui, 1×1, not cleared) reads 0. `shadowcomp2` sets the
    flag to 1 after a barrier, so a resize or reload (images recreated cleared) bakes it again.
  - The 2D fallback `cumulusNoise2D` gives the same channel layout from `noisetex`, using Complementary's two-slice
    trick.
- **Ground map** `cloud_ground_img`:
  - r32ui, 128², cleared every frame. One texel covers 2×2 blocks and is indexed by world column modulo 128, so it
    spans ±128 blocks round the camera.
  - `shadowcomp2` runs 512×512 threads over `shadowtex1` at a stride of `shadowMapResolution / 512`. Each thread:
    - undistorts its texel: `p = q × 0.15 / (1 − 0.85 |q|)`, which inverts `distortShadow`;
    - takes the result back to the world through `shadowProjectionInverse` and `shadowModelViewInverse`;
    - writes `imageAtomicMax(column, uint(y + 64))`.
  - Texels left at 0 mean no ground is known there.
- **Images and the shadow pass:** `CUMULUS_NOISE_3D` and `CLOUD_GROUND` are defined only with
  `IRIS_FEATURE_CUSTOM_IMAGES && SHADOWS && CLOUDS == 4`. Otherwise the 2D noise is used and there is no wrapping.
- **Water** reads Cumulus once, at 20 blocks above the base, as `cumulusDensity(p, 0.0, 1e3)`. A huge step size gives
  coverage, so water never touches the 3D image.

## Review Focus

1. **Rays grazing a 150-block layer**: the span is thousands of blocks long and the step cap must hold. Where reads
   are further apart than a feature, they must average it, not band. Pinned by the `horizon` checks in Tasks 3 and 7,
   and by the step-size test in Task 3.
2. **Shadows off or no images**: Cumulus must still draw (2D noise, no wrap) and nothing may reference the images.
   Pinned by `cumulusWorksWithoutTheShadowPass` in Task 3 and the image tests in Tasks 5 and 6.
3. **The far end of the distance**: no hard ring at 4000 blocks. The alpha fades and the colour goes to the sky.
   Pinned by the `horizon` check in Task 4.
4. **The eye inside a tower or above the layer**: the parent's fly-through behaviour must hold with a much thicker
   layer. Pinned by the `inside`, `incloud` and `above` checks in Task 3.
5. **The first frames after a load or resize**: before the bake, the volume is zeros. That may mean one frame without
   cloud, but never garbage or a crash. Pinned by a resize check (`resize.ps1`) in Task 5.

---

### Task 1: Reference pictures of BSL and Complementary Unbound

**Files:**
- Create: `.superpowers/sdd/ref.sh` (git-ignored, like the other helpers)

**Interfaces:**
- Produces: `bash .superpowers/sdd/ref.sh PACK TAG [VIEWS...]`. It takes the views of `cl.sh` (`noon set glow2
  horizon valley valley2 above`) and writes `run/screenshots/afterglow-auto-ref-TAG-VIEW.png`.

- [ ] **Step 1: Write `ref.sh`.** Copy `cl.sh`'s view table and call `shot.sh NAME vulkan PACK`. Pass
  `EXTRA='"options": {...}'` for pack options. For Complementary Unbound use `"SHADER_STYLE": "4"`. Use no options
  for BSL.
- [ ] **Step 2: Ask the other sessions for a game turn** and wait for "go".
- [ ] **Step 3: Run** `ref.sh ComplementaryReimagined_r5.9.3.zip unbound`, then `ref.sh BSL_v10.1.8.zip bsl`, then
  `cl.sh blocky` for our own clouds. Back up and restore `run/config/afterglow.json` around the runs.
- [ ] **Step 4: Look at every picture.** Write one line per view on shapes, light and the far fade in
  `.superpowers/sdd/c3-report.md`, the ledger for this plan. Send "done".

### Task 2: `thunderStrength` for packs

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/GameValues.java` (new component `float thunderStrength`, last; keep
  both constructors working with `0f`)
- Modify: `core/src/main/java/dev/afterglow/core/UniformLayout.java` (`add("thunderStrength", Type.FLOAT, ...)`
  beside `rainStrength`)
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java:1102` area (`level.getThunderLevel(1.0f)`, 0 without a level)
- Modify: `shaders/lib/uniforms.glsl` (`uniform float thunderStrength;`)
- Test: `core/src/test/java/dev/afterglow/core/UniformLayoutTest.java`

**Interfaces:**
- Produces: the GLSL uniform `float thunderStrength`, 0..1. This is the standard Iris name.

- [ ] **Step 1: Write the failing test.** In `UniformLayoutTest`, assert that the layout has a `float` named
  `thunderStrength` and that it reads the `GameValues` component. Copy the style of the existing `blindness`
  assertion.
- [ ] **Step 2: Run it** with `./gradlew :core:test --tests '*UniformLayoutTest*' --rerun`. Expected: FAIL.
- [ ] **Step 3: Implement** as listed under Files.
- [ ] **Step 4: Run the full suite.** Expected: 0 failures.
- [ ] **Step 5: Commit** with the message "Give packs the thunder's strength".

### Task 3: Cumulus shapes, options and the march hooks

**Files:**
- Create: `shaders/lib/clouds/cumulus.glsl`
- Modify:
  - `shaders/lib/clouds.glsl`: dispatch `CLOUDS == 4`, the hooks, `cloudsInReflection`
  - `shaders/lib/clouds/march.glsl`: the hooks
  - `shaders/lib/settings.glsl`, `shaders/shaders.properties`, `shaders/lang/en_us.lang`, `shaders/lib/uniforms.glsl`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `cloudAltitude()`, `cloudWind()`, `cloudTime()`, `cloudDepth()`, `layerSpan()` and `onCurvedSky()` from
  `common.glsl`; `marchClouds()` from `march.glsl`; `thunderStrength` from Task 2.
- Produces, in `cumulus.glsl`:
  - `float cumulusTowers(vec2 xz)`: 0..1, how much a place grows towers. World-fixed, carried by the wind.
  - `float cumulusTop(float towers)`: the local cloud top above the base, in blocks.
  - `float cumulusLayerTop()`: base plus the tallest possible tower, for `layerSpan`.
  - `float cumulusHeightIn(vec3 worldPos)`: 0..1 up the local cloud, for `CLOUD_HEIGHT_IN`.
  - `vec4 cumulusNoise(vec3 q)`: the noise volume at tile coordinates q (RGBA as above). In this task it always calls
    `vec4 cumulusNoise2D(vec3 q)`. Task 5 adds the 3D image path.
  - `float cumulusDensity(vec3 worldPos, float detail, float stepSize)`: 0..1.
  - `const float CUMULUS_FAR = float(CUMULUS_DISTANCE);`, the far end of the march for Cumulus.

- [ ] **Step 1: Write the failing tests**

```java
@Test
void cumulusIsAStyleOfItsOwn() throws Exception {
    String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
    assertTrue(cumulus.contains("cumulusDensity("), "Cumulus shapes");
    assertTrue(cumulus.contains("marchClouds("), "marched like Blocky");
    assertTrue(cumulus.contains("CUMULUS_FAR"), "drawn as far as Cumulus Distance");
    assertTrue(deferred1Source(Map.of()).contains("blockyDensity("), "Blocky is still the default");
}

@Test
void theCumulusControlsChangeLiveButItsDistanceReloads() throws Exception {
    OptionKinds kinds = OptionKinds.parse(properties(), options().options());
    for (String option : java.util.List.of("CUMULUS_SIZE", "TOWER_AMOUNT", "TOWER_HEIGHT", "CLOUD_TURBULENCE", "CLOUD_WRAP")) {
        assertTrue(kinds.isMood(option), option + " changes live");
    }
    assertFalse(kinds.isMood("CUMULUS_DISTANCE"), "the distance reloads the pack");
}

@Test
void cumulusWorksWithoutTheShadowPass() throws Exception {
    String noShadows = deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false"));
    assertTrue(noShadows.contains("cumulusNoise2D("), "2D noise without the baked volume");
    assertFalse(noShadows.contains("cloud_noise_sampler"), "no image without the shadow pass");
}

@Test
void waterReadsCumulusOnce() throws Exception {
    String water = compile(Map.of("CLOUDS", "4")).gbufferPrograms().stream()
        .filter(p -> p.programName().equals("gbuffers_water")).findFirst().orElseThrow().fragmentSource();
    assertTrue(water.contains("cumulusDensity("));
    assertFalse(water.contains("marchClouds("), "no march per water pixel");
}

@Test
void everyCloudQualityCompilesForCumulus() throws Exception {
    for (String q : java.util.List.of("1", "2", "3", "4")) {
        compile(Map.of("CLOUDS", "4", "CLOUD_QUALITY", q));
    }
}

@Test
void cumulusDetailGivesWayToWideSteps() throws Exception {
    // Reads spaced wider than a feature average it instead of hitting or missing it (no banding when turning).
    String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
    assertTrue(cumulus.contains("float cumulusDensity(vec3 worldPos, float detail, float stepSize)"), "takes the spacing");
    assertTrue(cumulus.contains("cumulusDensity(p, detail, stepSize)"), "the march passes it through CLOUD_DENSITY");
}
```

Also add the six new options to `theCloudsHaveAPageOfTheirOwn`. Add the five mood ones to
`theFinerControlsAreAllMood`.

- [ ] **Step 2: Run them and see them fail** (pack tests). Expected: FAIL in all six new tests.

- [ ] **Step 3: Add the hooks to `march.glsl`.**
  - Default each macro with `#ifndef`.
  - Replace every `CLOUD_SIGMA` use with `CLOUD_STYLE_SIGMA`. Delete the old constant.
  - Multiply the `AT[]` distances by `CLOUD_LIGHT_REACH`.
  - Replace `v` in `cloudLightAt` with `CLOUD_HEIGHT_IN(worldPos)`.
  - Blocky must compile to the same values as before. The existing Blocky tests must stay green unchanged.

- [ ] **Step 4: Write `cumulus.glsl`.** The algorithm needs tuning, but its form is decided:

```glsl
// t: cumulus tile coordinates; wind moves the shape, turbulence moves the detail through it.
float towers = cumulusTowers(worldPos.xz);              // smoothstep around 1 - 0.45 * agCumulus.y on noisetex.r
float h = (worldPos.y - cloudAltitude()) / cumulusTop(towers);
if (h < 0.0 || h > 1.0) return 0.0;
float profile = smoothstep(0.0, 0.06, h) * (1.0 - smoothstep(0.55, 1.0, h));   // flat base, rounded head
float cover = coverage like blockyCover(), raised by towers, rain and thunder;
// Base billows: puff scale and tower scale, mixed by towers (read the tower scale only where towers > 0).
float base = mix(R at puff scale, R at tower scale, towers);
// Wider steps than the billows: their average (the coverage itself) instead of the billow.
base = mix(base, 0.5, smoothstep(0.25, 0.5, stepSize / puffFeature));
float d = clamp((base * profile - (1.0 - cover)) / cover, 0.0, 1.0);
// Wear: Worley G/B/A, finer toward detail = 1, stronger low in the cloud (wispy bases) than at the head;
// each octave fades out when stepSize passes half its feature size. Advected by cumulusTime() (turbulence).
d = clamp((d - wear * 0.35) / (1.0 - wear * 0.35), 0.0, 1.0);
```

  - `cumulusTime()` is `cloudTime() * agCumulus.w * (1.0 + rainStrength + 2.0 * thunderStrength)`.
  - The wear is sampled at `+ vec3(0.0, 0.6, 0.0) * cumulusTime() / tileSize`. Rising billows read as convection.
  - The base gets a domain warp from `noisetex.g`, of up to `40 * agCumulus.w` blocks, which changes over
    `cumulusTime()`.
  - `cumulusNoise2D` reads `noisetex` at two slices (offsets `vec2(23, 29) / 128` per slice) and mixes them by the
    fraction of the slice. R comes from `.r`, and G, B and A come from `.b` at 1×, 2× and 4×.

- [ ] **Step 5: Wire it up.**
  - `clouds.glsl` does the following for `CLOUDS == 4`:
    - defines `CLOUD_DENSITY` as `cumulusDensity(p, detail, stepSize)`, with `CLOUD_HEIGHT_IN(p)` as
      `cumulusHeightIn(p)`, `CLOUD_STYLE_SIGMA` as 0.07 and `CLOUD_LIGHT_REACH` as 2.2;
    - makes `cloudsTo` take `layerSpan(..., bottom, cumulusLayerTop())` with the far end at `min(span.y, CUMULUS_FAR)`;
    - in `marchClouds`, scales alpha by `1.0 - smoothstep(0.85 * CUMULUS_FAR, CUMULUS_FAR, d)`, behind
      `#ifdef CLOUD_FAR_FADE`, which only Cumulus defines;
    - makes `cloudsInReflection` read once as decided.
  - Add the options, the `agCumulus` and `agCloudWrap` uniforms, the `# afterglow.kind.X = mood` lines, and the
    sliders.
  - The Clouds page gets a `[CUMULUS_SETTINGS]` sub-page holding the six options.
  - Add `value.CLOUDS.4=Cumulus`. Update the comments of `CLOUDS` and `CLOUD_QUALITY` in the lang file so they mention
    Cumulus.
  - `CLOUD_WRAP`'s comment says it needs Shadows. It does nothing until Task 6.

- [ ] **Step 6: Run the pack tests, then the full suite.** Expected: 0 failures, zero warnings.

- [ ] **Step 7: Look at it.** Ask the other sessions for a game turn. Run
  `MORE='"CLOUDS": "4", "CLOUD_QUALITY": "3"' cl.sh c3a noon set horizon above inside incloud`.
  - Puffs should be near and towers far.
  - There should be no banding at the horizon, and the eye should go into a tower and out of it cleanly.
  - Note the results in the ledger and send "done".

- [ ] **Step 8: Commit** with the message "Add Cumulus clouds to the built-in pack: puffs near and towers far, fixed in
  the world, worn at the edges and boiling with the wind".

### Task 4: Cumulus light: alpenglow by height, the sky far out, lightning

**Files:**
- Modify: `shaders/lib/clouds/common.glsl`, `shaders/lib/clouds/march.glsl`, `shaders/lib/clouds/cumulus.glsl`
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Produces:
  - In `common.glsl`, `vec3 cloudSunLightAt(float above)`: the sun's light on cloud `above` blocks over the base. The
    sun is seen as higher by `above * 0.00025`, in `sunTransmittance` and in the visibility smoothstep. The existing
    `cloudSunLight()` becomes `cloudSunLightAt(0.0)`.
  - In `cumulus.glsl`, `vec3 cloudLightning(vec3 worldPos)`: 0 without thunder.

- [ ] **Step 1: Write the failing test**

```java
@Test
void cumulusTopsKeepTheSunLongestAndThunderFlashes() throws Exception {
    String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
    assertTrue(cumulus.contains("cloudSunLightAt("), "light by height in the cloud");
    assertTrue(cumulus.contains("cloudLightning("), "lightning inside the clouds");
    assertTrue(cumulus.contains("thunderStrength"));
    assertFalse(deferred1Source(Map.of()).contains("cloudLightning("), "Blocky has none");
}
```

- [ ] **Step 2: Run it and see it fail.**

- [ ] **Step 3: Implement.**
  - **Sun by height:** `cloudLightAt` uses `cloudSunLightAt(worldPos.y - cloudAltitude())` for every style. Blocky's
    layer is shallow, so its look barely changes.
  - **Far sky fade (Cumulus only, `CLOUD_FAR_FADE`):** after `cloudHaze`, mix the colour toward
    `skyColor(viewDir) * alpha` by `0.7 * smoothstep(0.35, 1.0, d / CUMULUS_FAR)`.
  - **Lightning:**
    - Time is cut into 6-second slots. A hash of the slot decides two things: whether a flash happens, which is
      certain at `thunderStrength` 1 and never at 0; and where, within 1500 blocks of the camera, 30–80 blocks into
      the cloud.
    - The flash envelope is two flickers over 0.3 s.
    - The light is `vec3(0.75, 0.82, 1.0) * 6.0 * envelope * exp(-distance / 70.0)`, added to the light the march
      gathers (in `cloudLightAt`, behind `#ifdef CLOUD_LIGHTNING`).

- [ ] **Step 4: Run the pack tests and the full suite.** Expected: 0 failures.

- [ ] **Step 5: Look at it.** With a game turn, run
  `MORE='"CLOUDS": "4", "CLOUD_QUALITY": "3"' cl.sh c3b noon set glow2 valley valley2 horizon`. Also run a thunder view
  with `CMDX='time set 6000;weather thunder'` and `custom`, then send `weather clear` in the cleanup.
  - Tower tops should be warmer and lit longer at `set` and `glow2`.
  - The afterglow should be on the bases.
  - The horizon should have no ring, and there should be no purple.
  - Compare against Task 1's pictures in the ledger.

- [ ] **Step 6: Commit** with the message "Light the built-in pack's Cumulus clouds: tower tops keep the sunset
  longest, far clouds go to the sky's colour, lightning inside them in thunder".

### Task 5: The baked 3D noise volume

**Files:**
- Create: `shaders/shadowcomp1.csh`
- Modify: `shaders/shaders.properties` (the images and program switches below), `shaders/lib/clouds/cumulus.glsl`
  (the image path in `cumulusNoise`), `shaders/lib/settings.glsl` (`CUMULUS_NOISE_3D`)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Produces:
  - Images, inside `#if defined IRIS_FEATURE_CUSTOM_IMAGES && defined SHADOWS && CLOUDS == 4`:
    - `image.cloud_noise_img = cloud_noise_sampler rgba rgba8 unsigned_byte false false 65 65 65`
    - `image.cloud_flags_img = cloud_flags_sampler red_integer r32ui unsigned_int false false 1 1`
  - `program.shadowcomp1.enabled=false` and `program.shadowcomp2.enabled=false` when `CLOUDS != 4`. Also disabled
    in `world-1` and `world1`.
  - The GLSL sampler `sampler3D cloud_noise_sampler`, which `cumulusNoise` reads under `CUMULUS_NOISE_3D`.

- [ ] **Step 1: Write the failing test**

```java
@Test
void cumulusBakesItsNoiseOnceWhereImagesAllowIt() throws Exception {
    PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
    assertTrue(pack.computePrograms().stream().anyMatch(p -> p.name().equals("shadowcomp1")), "the bake");
    assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_noise_img") && !i.clear()),
        "kept, not cleared");
    assertTrue(deferred1Source(Map.of("CLOUDS", "4")).contains("cloud_noise_sampler"));
    assertEquals(java.util.List.of("shadowcomp"),
        compile(Map.of()).computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList(),
        "Blocky bakes nothing");
}
```

- [ ] **Step 2: Run it and see it fail.**

- [ ] **Step 3: Write `shadowcomp1.csh`.**
  - Set `local_size 4×4×4` and `workGroups = ivec3(17, 17, 17)`. Return for texels at 65 or beyond.
  - Return at once if `imageLoad(cloud_flags_img, ivec2(0)).r != 0`.
  - Hash the noise with periodic lattices (lattice coordinates taken modulo the cell count), so texel 64 equals
    texel 0.
  - Channels as decided: R is Perlin fbm (cells 4, 3 octaves) remapped by Worley (cells 4); G, B and A are inverted
    Worley fbm at 8, 16 and 32 cells.
  - Never set the flag in `shadowcomp1`: another workgroup of the same dispatch could see it and skip its part of
    the bake. Create `shadowcomp2.csh` in this task. For now it is one thread (`workGroups = ivec3(1, 1, 1)`) that
    writes the flag. The barrier between the programs makes that safe. Task 6 grows it into the ground scatter.
    Disable it under the same switches as `shadowcomp1`.

- [ ] **Step 4: Run the tests** (pack and full). Expected: 0 failures.

- [ ] **Step 5: Look at it.** With a game turn, run the `noon` and `horizon` views with Cumulus.
  - The shapes should match Task 3's in kind, and be finer.
  - There should be no seam every tile (the 65th texel).
  - Resize the window with `.superpowers/sdd/resize.ps1 1280 720` and back: the clouds should come back.
  - Note in the ledger whether the 2D path looks close enough to drop the image (the spec allows that).

- [ ] **Step 6: Commit** with the message "Bake the built-in pack's Cumulus noise into a 3D image once, where images
  allow it".

### Task 6: Clouds part round terrain

**Files:**
- Create: `shaders/lib/clouds/ground.glsl`
- Modify: `shaders/shadowcomp2.csh` (from Task 5), `shaders/shaders.properties`, `shaders/lib/clouds/cumulus.glsl`
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes: `shadowtex1`, `shadowProjectionInverse`, `shadowModelViewInverse` (add these two to `uniforms.glsl` if
  missing; the mod provides them), `agCloudWrap`.
- Produces:
  - `image.cloud_ground_img = cloud_ground_sampler red_integer r32ui unsigned_int true false 128 128`, under the same
    `#if` as Task 5.
  - In `ground.glsl`, `float cloudWrap(vec3 worldPos)`:
    - 1 means no effect, 0 means no cloud;
    - it is 1 outside ±120 blocks of the camera, where the map reads 0, and when `agCloudWrap == 0`;
    - otherwise it is `smoothstep(0.0, 4.0 + 4.0 * agCloudWrap, worldPos.y - hmax)`, where `hmax` is the highest ground
      read at the point and four points `4 + 8 * agCloudWrap` blocks round it (`uint - 64`).
  - `cumulusDensity` multiplies by it under `CLOUD_GROUND`.

- [ ] **Step 1: Write the failing test**

```java
@Test
void cumulusPartsRoundTheGroundWhereTheShadowMapReaches() throws Exception {
    PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
    assertEquals(java.util.List.of("shadowcomp", "shadowcomp1", "shadowcomp2"),
        pack.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
    assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_ground_img") && i.clear()),
        "found again every frame");
    assertTrue(deferred1Source(Map.of("CLOUDS", "4")).contains("cloudWrap("));
    assertFalse(deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("cloudWrap("), "no map, no wrap");
}
```

- [ ] **Step 2: Run it and see it fail.**

- [ ] **Step 3: Implement.**
  - `shadowcomp2`:
    - 512×512 threads (local 8×8, `workGroups = ivec3(64, 64, 1)`). Skip texels at depth 1.0 and points below
      `cloudAltitude() - 64`.
    - Write the column's `imageAtomicMax`.
    - Thread (0,0) keeps writing the bake flag, as in Task 5.
  - Check that `PackImages.clearForFrame()` runs before the shadow pass. It must run before `shadowcomp2`; if it does
    not, write the order down in the ledger and clear in `shadowcomp1` instead.

- [ ] **Step 4: Run the tests** (pack and full). Expected: 0 failures.

- [ ] **Step 5: Look at it.** With a game turn, use `cl.sh`'s `peak` view with Cumulus and
  `"CLOUD_ALTITUDE": "-64"` (bases at 128 meet the hills).
  - The cloud should part round the slopes in a soft gap, with no square texels and no hard edge at the ±120 window.
  - Wrap at 0, 1 and 2 should show none, some and wide gaps.

- [ ] **Step 6: Commit** with the message "Part the built-in pack's Cumulus clouds round the terrain that reaches into
  them".

### Task 7: Tuning, cost and the user's checks

**Files:**
- Modify: whatever the tuning touches in `cumulus.glsl`, `march.glsl` and `common.glsl`
- Modify: the parent spec's Order of work, C3 item: what was built, the cost table, and whether the 3D image stayed
- Modify: `.superpowers/sdd/c3-report.md`

- [ ] **Step 1: Tune** shapes, thresholds, sigma and light against Task 1's pictures. The user's views are `noon`,
  `set`, `glow2`, `valley` and `valley2`.
- [ ] **Step 2: Measure.** With a game turn and nothing else on the GPU, run `clm.sh` back to back:
  - no clouds;
  - Blocky Medium;
  - Cumulus at Medium, at High, and at High with `CUMULUS_DISTANCE` 8000.
  - High must be ≤ 1.0 ms over no clouds. If it is over, try empty-space skipping on the tower field first (the spec
    allows it), and measure again.
- [ ] **Step 3: Run the full suite.** Expected: 0 failures.
- [ ] **Step 4: Commit** with the message "Tune the built-in pack's Cumulus clouds against BSL and Complementary
  Unbound, and note what they cost".
- [ ] **Step 5: Hand the user the checks only they can do:**
  - turning at 90° a second with TAAU on and off (banding, sparkle);
  - Turbulence at 0 and at 2 in motion;
  - a flight into and through a tower;
  - their judgement against the reference pictures.

  Then a whole-branch review.
