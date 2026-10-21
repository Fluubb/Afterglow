# Clouds C1: Foundation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Rebuild the built-in pack's clouds on a base every later style shares (a curved shell instead of a plane,
a shipped noise texture, wind and altitude options, a Clouds page, clouds in front of terrain and seen from above), and
rebuild today's Soft clouds on it so the horizon streaks go.

**Architecture:** `lib/clouds.glsl` becomes the entry point over `lib/clouds/common.glsl` (shell, wind, altitude,
noise reads, haze) and `lib/clouds/soft.glsl` (the Soft style's cover and light). `deferred1` blends clouds over the
sky and over terrain, up to the terrain's distance. Look options are mood uniforms (`agClouds`, `agCloudTint`); the
noise is `texture.noise`, made by a committed Python script.

**Tech Stack:** GLSL 1.20-style pack shaders (Iris/OptiFine format) compiled by Afterglow's `PackCompiler` with
shaderc; JUnit 5 (`core` module, `BuiltinPackTest`); Python 3 with Pillow for the noise texture; in-game checks with
`.superpowers/sdd/gh.sh`.

**Spec:** `docs/superpowers/specs/2026-10-21-afterglow-clouds-design.md` (step C1 of "Order of work").

## Global Constraints

- Vulkan through Afterglow only; must compile and run with shadows off and in the Nether and the End (clouds off there).
- Mood options are never read as macros in shaders (`noShaderReadsAMoodMacro`); they reach shaders as `ag*` uniforms.
- Every option and page has a name and a description in `lang/en_us.lang` (`everyOptionAndPageHasANameAndADescription`).
- `BuiltinPackTest` loads with zero warnings; every preset and every quality value compiles.
- Do not place blocks in the test world from shots. Do not measure GPU cost while another game runs.
- The user's own option values (the `OPTS` in `gh.sh`) are used for every look check.
- Pack path: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders` (below: `shaders/`).
- Test command: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`.

## Decisions this plan makes beyond the spec

- **The option keeps its name `CLOUDS`** (shown as "Cloud Style") instead of becoming `CLOUD_STYLE`. Players' saved
  values keep their meaning (0 Off, 1 Vanilla, 2 Soft) with no mapping code. C1 offers 0-2; C2 adds 3 (Blocky) and
  makes it the default, C3 and C5 add 4 and 5. Update the spec's "Settings plumbing" line in Task 5.
- **`colortex7` (cloud distance) moves to C2**, where the march first needs it; nothing reads it in C1.
- **Clouds move with game time**, not `frameTimeCounter`, which wraps every hour and made today's clouds jump:
  `cloudTime() = float(worldDay % 100) * 1200.0 + float(worldTime) / 20.0` (seconds). Time commands move them, as
  the game's own clouds do.
- **Shell radius 60 000 blocks** (spec's tuning value), centre straight below the camera.
- **Clouds' haze** uses the terrain haze's colour (`hazeColorTo`, factored out of `applyFog`) with a cloud-scale
  density `0.00045 * agFogDensity * (1 + 6 * rainStrength)`, since the terrain's own haze reaches full strength at
  render distance and would erase every cloud.

## Review Focus

1. **Camera at the layer's height** (flying through at y ≈ cloud height): the sheet must fade out smoothly, not flicker
   or cut the sky in half. Pinned by the `inside` look check in Task 4.
2. **Looking down from above the layer**: rays below the horizon must find the sheet, and terrain farther than the
   sheet must be covered by it. Pinned by the `above` look check in Task 4.
3. **Far clouds without mipmaps**: `noisetex` has no mip levels, so far noise shimmers unless octaves fade by footprint.
   Pinned by the `horizon` look check (still shots and a turn) in Task 3.
4. **`cloudHeight` not a number** (Iris gives NaN when the game's clouds are off; Afterglow sets `clouds=off` for
   CLOUDS 0 and 2): the altitude must fall back to 192. Pinned by the `isnan` assertion in Task 3's test.
5. **Water and reflections still get clouds** after the signature change. Pinned by Task 3's test that
   `gbuffers_water` still contains `cloudsTo(`.

---

### Task 1: Clouds page and options

**Files:**
- Modify: `shaders/lib/settings.glsl` (Atmosphere block, after `CLOUD_COVERAGE`)
- Modify: `shaders/lib/uniforms.glsl` (after `uniform vec4 agTwilight2;`)
- Modify: `shaders/shaders.properties` (uniforms, `screen.ATMOSPHERE`, new pages, `sliders`, mood marks)
- Modify: `shaders/lang/en_us.lang`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces: options `CLOUD_ALTITUDE`, `CLOUD_SPEED`, `WIND_DIRECTION`, `CLOUD_R`, `CLOUD_G`, `CLOUD_B` (all mood);
  uniforms `vec3 agClouds` = (altitude offset in blocks, speed multiplier, wind direction in degrees) and
  `vec3 agCloudTint`; pages `CLOUD_SETTINGS` and `CLOUD_COLOR`. Coverage stays `agAirMix.y`.

- [ ] **Step 1: Write the failing tests**

In `BuiltinPackTest`: add `"CLOUD_SETTINGS", "CLOUD_COLOR"` to `PAGES`; add `"CLOUD_ALTITUDE", "CLOUD_SPEED",
"WIND_DIRECTION", "CLOUD_R"` to the mood list in `theFinerControlsAreAllMood`; and add:

```java
@Test
void theCloudsHaveAPageOfTheirOwn() throws Exception {
    PackScreens screens = PackScreens.parse(properties());
    var page = String.join(" ", screens.page("CLOUD_SETTINGS"));
    for (String option : java.util.List.of("CLOUDS", "CLOUD_COVERAGE", "CLOUD_ALTITUDE", "CLOUD_SPEED", "WIND_DIRECTION")) {
        assertTrue(page.contains(option), option + " is on the Clouds page");
    }
    assertTrue(page.contains("[CLOUD_COLOR]"), "the colour page is reached from the Clouds page");
    assertTrue(String.join(" ", screens.page("ATMOSPHERE")).contains("[CLOUD_SETTINGS]"), "reached from Atmosphere");
    assertFalse(String.join(" ", screens.page("ATMOSPHERE")).matches(".*\\bCLOUDS\\b.*"), "no longer on Atmosphere itself");
}
```

(Match `PackScreens.page(...)`'s real return type when writing it; the assertions are what matter.)

- [ ] **Step 2: Run the tests and see them fail**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: FAIL in `hasFivePresetsAndAPageForEachPartOfThePicture`, `theCloudsHaveAPageOfTheirOwn`,
`theFinerControlsAreAllMood`.

- [ ] **Step 3: Add the options, uniforms, pages and names**

- `settings.glsl`, after `CLOUD_COVERAGE`:
  `CLOUD_ALTITUDE 0 // [-64 -32 0 32 64 96 128 192 256]`, `CLOUD_SPEED 1.0 // [0.0 0.25 0.5 0.75 1.0 1.5 2.0 3.0]`,
  `WIND_DIRECTION 20 // [0 20 45 90 135 180 225 270 315]` (20 is close to today's drift direction), and `CLOUD_R/G/B 1.0`
  with the same value list as `SKY_R`.
- `shaders.properties`: `uniform.vec3.agClouds=vec3(CLOUD_ALTITUDE, CLOUD_SPEED, WIND_DIRECTION)`,
  `uniform.vec3.agCloudTint=vec3(CLOUD_R, CLOUD_G, CLOUD_B)`; a `# afterglow.kind.X = mood` line for each new option;
  each new option in `sliders`.
- Pages: in `screen.ATMOSPHERE` replace `CLOUDS CLOUD_COVERAGE` with `[CLOUD_SETTINGS] <empty>`;
  `screen.CLOUD_SETTINGS=CLOUDS CLOUD_COVERAGE CLOUD_ALTITUDE CLOUD_SPEED WIND_DIRECTION <empty> <empty> <empty> [CLOUD_COLOR]`
  with `columns=2`; `screen.CLOUD_COLOR=CLOUD_R CLOUD_G CLOUD_B` with `columns=1`.
- `uniforms.glsl`: `uniform vec3 agClouds;` and `uniform vec3 agCloudTint;`.
- `en_us.lang`:
  - `option.CLOUDS=Cloud Style`, values `Off` / `Game's` / `Soft`, comment saying Soft is a soft, wispy layer lit
    by the sun, and the game's own clouds cost least.
  - `screen.CLOUD_SETTINGS=Clouds` and `screen.CLOUD_COLOR=Cloud Colour`, each with a one-line comment.
  - A name and a one-line comment for each new option. Wind Direction values read as compass directions:
    0 = East, 90 = South, 180 = West, 270 = North; world +x is east, +z is south.

- [ ] **Step 4: Run the tests and see them pass**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: PASS (all of `BuiltinPackTest`).

- [ ] **Step 5: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin/afterglow-default/shaders core/src/test/java/dev/afterglow/core/BuiltinPackTest.java
git commit -m "Give the built-in pack's clouds a page of their own with altitude, speed, wind direction and colour"
```

### Task 2: The cloud noise texture

**Files:**
- Create: `tools/cloud-noise/make_cloud_noise.py`
- Create: `shaders/textures/cloud_noise.png` (generated, committed)
- Modify: `shaders/shaders.properties` (`texture.noise=textures/cloud_noise.png`, near the top with a comment)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces: `noisetex`, 256×256 RGBA8, tiles seamlessly, sampled linear + repeat in every stage (`PassRunner`),
  **no mipmaps**. Channels:
  - R: smooth value-noise fbm, base cells 8 texels (32 per tile), 4 octaves, normalised to 0..1.
  - G: the same at base cells 4 texels, a different seed (detail and domain warp).
  - B: inverted Worley (cellular) noise, 16 cells per tile, 1 at a cell's centre (C3 erodes cumulus with it).
  - A: white noise (per-texel dither).

- [ ] **Step 1: Write the failing test**

```java
@Test
void shipsItsCloudNoise() throws Exception {
    PackCompiler.CompiledPack compiled = compile(Map.of());
    assertEquals("shaders/textures/cloud_noise.png", compiled.textures().noise().path());
    var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(compiled.textures().noise().png()));
    assertEquals(256, image.getWidth());
    assertEquals(256, image.getHeight());
    assertTrue(image.getColorModel().hasAlpha(), "four channels");
}
```

- [ ] **Step 2: Run it and see it fail**

Run: `./gradlew :core:test --tests '*BuiltinPack*shipsItsCloudNoise' --rerun`
Expected: FAIL (`noise()` is null).

- [ ] **Step 3: Write the generator and run it**

`make_cloud_noise.py OUT.png [--seed N]`: stdlib + Pillow only, default seed 2026, deterministic. Every lattice wraps
modulo its cell count, so the tile has no seams. The fbm uses smoothstep-interpolated value noise and halves the
amplitude each octave. Worley uses the distance to the nearest of one jittered point per cell across the 3×3 wrapped
neighbours, inverted and normalised. A module docstring says what each channel is for.

Run: `python tools/cloud-noise/make_cloud_noise.py src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/textures/cloud_noise.png`
Then check the seams: tile the image 2×2 with Pillow and look at it with Read.
Expected: no visible seam and no hard steps in any channel.

- [ ] **Step 4: Point the pack at it and run the tests**

Add `texture.noise=textures/cloud_noise.png` to `shaders.properties`.
Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add tools/cloud-noise src/main/resources/assets/afterglow/builtin/afterglow-default/shaders core/src/test/java/dev/afterglow/core/BuiltinPackTest.java
git commit -m "Ship a tiling cloud noise texture with the built-in pack, and the script that makes it"
```

### Task 3: The shell, wind and Soft clouds on the new base

**Files:**
- Create: `shaders/lib/clouds/common.glsl`, `shaders/lib/clouds/soft.glsl`
- Modify: `shaders/lib/clouds.glsl` (becomes the entry point)
- Modify: `shaders/lib/fog.glsl` (factor `hazeColorTo` out of `applyFog`, no change to its result)
- Modify: `shaders/lib/uniforms.glsl` (declare `noisetex`, `worldTime`, `worldDay` if not already declared)
- Modify: `shaders/lib/reflect.glsl` (only if the call needs changing; keep the one-argument `cloudsTo`)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `agClouds`, `agCloudTint`, `agAirMix.y` (Task 1); `noisetex` (Task 2).
- Produces (later tasks and C2-C5 rely on these names):
  - `common.glsl`:
    - `float cloudAltitude()`: `cloudHeight` (192 if `isnan`) + `agClouds.x`.
    - `float cloudTime()`
    - `vec2 cloudWind()`: drift in blocks, direction `agClouds.z` degrees from +x toward +z, speed
      `2.1 * agClouds.y` blocks a second, times `cloudTime()`.
    - `vec2 shellHits(float eyeY, float dirY, float altitude)`: distances along a unit ray to the sphere of radius
      `CLOUD_EARTH_RADIUS + altitude`. `x` is the nearest hit ≥ 0 and `y` the farthest; −1 where there is none.
    - `vec3 cloudHaze(vec3 premultiplied, float alpha, vec3 viewDir, float d)`: the haze laid over a cloud at
      distance `d`.
    - `const float CLOUD_EARTH_RADIUS = 60000.0;`
  - `fog.glsl`: `vec3 hazeColorTo(vec3 viewDir)`. This is today's `fog` colour in `applyFog`: `fogColorTo`, tint,
    hot/cold tint and the golden-hour sunlit air. `applyFog` calls it and still returns the same.
  - `clouds.glsl`: `vec4 cloudsTo(vec3 viewDir, float sceneDistance)` is premultiplied colour plus cover, and only
    counts cloud nearer than `sceneDistance`. `vec4 cloudsTo(vec3 viewDir)` calls it with `1e9`.

- [ ] **Step 1: Write the failing test**

```java
@Test
void theCloudsSitOnACurvedShellAndKeepTheirCallers() throws Exception {
    PackCompiler.CompiledPack pack = compile(Map.of());
    String deferred1 = pack.deferredPrograms().stream().filter(p -> p.name().equals("deferred1")).findFirst()
        .orElseThrow().fragmentSource();
    assertTrue(deferred1.contains("shellHits("), "clouds are found on the shell, not a plane");
    assertTrue(deferred1.contains("isnan(cloudHeight)"), "a missing cloud height falls back");
    assertTrue(deferred1.contains("noisetex"), "the noise comes from the texture");
    assertFalse(deferred1.contains("cloudHash("), "no hashed noise any more");
    String water = pack.programs().stream().filter(p -> p.name().equals("gbuffers_water")).findFirst()
        .orElseThrow().fragmentSource();
    assertTrue(water.contains("cloudsTo("), "water still reflects the clouds");
}
```

(`gbuffers_water` may be in another list of `CompiledPack`. Use whichever holds it, as `compositeSource` does.)

- [ ] **Step 2: Run it and see it fail**

Run: `./gradlew :core:test --tests '*BuiltinPack*theCloudsSitOnACurvedShell*' --rerun`
Expected: FAIL on `shellHits(`.

- [ ] **Step 3: Write `common.glsl`**

`shellHits` must not lose precision: radius² is about 3.6e9, past float precision. Use this form, with
`r0 = R + eyeY` and `ra = R + altitude`:

```glsl
float b = r0 * dirY;                                   // half the linear term
float c = (eyeY - altitude) * (eyeY + altitude + 2.0 * R); // r0^2 - ra^2 without squaring big numbers
float disc = b * b - c;
if (disc < 0.0) return vec2(-1.0);
float s = sqrt(disc);
// The two roots, each written the stable way round.
float q = -b - sign(b) * s;  // sign(0) -> treat as 1
float t0 = q, t1 = c / q;    // t0 * t1 = c
```

Order the two roots, then drop negative ones. Below the shell (`c < 0`) there is one positive root; above it
(`c > 0`) there are two or none.

`cloudHaze` returns `premultiplied * (1 - amount) + hazeColorTo(viewDir) * alpha * amount`, where
`amount = 1 - exp(-d * 0.00045 * agFogDensity * (1 + 6 * rainStrength))`.

- [ ] **Step 4: Write `soft.glsl` and rewrite `clouds.glsl`**

- `soft.glsl` has two functions:
  - `float softCover(vec2 worldXZ, float footprint)`:
    - `uv = (worldXZ + cloudWind()) / SOFT_TILE`, with `SOFT_TILE = 9142.0` blocks per tile. Today's features are
      about 285 blocks across.
    - Warp `uv` by `(texture(noisetex, uv * 0.5).g - 0.5) * 0.03`.
    - Shape = R + G at `uv * 4`. Fade G out as `footprint` (blocks per pixel at the hit) passes 40.
    - Keep today's threshold rule: `cover = mix(0.56, 0.36, rainStrength) - (agAirMix.y - 1.0) * 0.2`, then
      `smoothstep(cover, cover + 0.22, shape)`. Retune the two numbers so noon coverage matches the old `gh-d3-noon`.
  - `vec3 softLight(vec3 viewDir, vec2 at, float density)`: today's lighting body moved over unchanged: sun, sky,
    afterglow, the light read 24 blocks toward the sun via `softCover`. Multiply the result by `agCloudTint`.
- `clouds.glsl` `cloudsTo(viewDir, sceneDistance)`:
  1. Nether and End return 0.
  2. Find the shell hit nearest the eye: `shellHits(cameraPosition.y, dir.y, cloudAltitude()).x`. Return 0 if there
     is none, or if it is farther than `sceneDistance`. Check this before reading any noise.
  3. `footprint = t * 2 / viewHeight / gbufferProjection[1][1] / max(abs(dir.y), 0.02)`.
  4. Read `softCover` and `softLight`. Alpha = density × the near-layer fade (Task 4; 1.0 for now).
  5. Return `cloudHaze(color * alpha, alpha, viewDir, t)`.

  Drop today's `exp(-distance * 0.00045)` and `smoothstep(0.01, 0.08, dir.y)` fades: the shell and the haze replace
  them. Include `soft.glsl` for `CLOUDS == 2`.

- [ ] **Step 5: Run the tests and see them pass**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: PASS, with no warnings.

- [ ] **Step 6: Look at it in the game**

Add views to `gh.sh`:
- `horizon`: `time set 6000;weather clear;$P -45 -2`
- `rain`: `time set 6000;weather rain;$P -45 10`

Run: `bash .superpowers/sdd/gh.sh c1a noon set glow2 horizon rain`. Then contact-sheet the shots next to
`gh-d3-noon`, `gh-t3-glow2` and the user's `2026-10-21_21.22.20.png` (the sheet script is in Notes).

Expected:
- no streaks toward the horizon;
- clouds reach the horizon and sink into the haze;
- noon coverage and feature size close to `gh-d3-noon`;
- the afterglow still on them at `glow2`;
- rain gives grey, fuller cover.

To check that far noise holds still, run `horizon` again with `JVMX=-Dafterglow.testSpin=30` and look for sparkle.

- [ ] **Step 7: Commit**

```bash
git add -A src/main/resources/assets/afterglow/builtin/afterglow-default/shaders core/src/test/java/dev/afterglow/core/BuiltinPackTest.java .superpowers/sdd/gh.sh
git commit -m "Put the built-in pack's clouds on a curved sky with texture noise and wind, so they reach the horizon without streaks"
```

### Task 4: Clouds over terrain, from above and from within

**Files:**
- Modify: `shaders/program/deferred1.glsl` (the terrain branch after `color = applyFog(color, viewPos);`)
- Modify: `shaders/lib/clouds.glsl` (the near-layer fade)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `cloudsTo(vec3, float)`, `cloudAltitude()` (Task 3).

- [ ] **Step 1: Write the failing test**

```java
@Test
void cloudsAreDrawnOverTerrainAsWellAsSky() throws Exception {
    String withClouds = compile(Map.of()).deferredPrograms().stream().filter(p -> p.name().equals("deferred1"))
        .findFirst().orElseThrow().fragmentSource();
    assertTrue(withClouds.split("cloudsTo\\(", -1).length - 1 >= 2, "a call for terrain and one for the sky");
    String gameClouds = compile(Map.of("CLOUDS", "1")).deferredPrograms().stream().filter(p -> p.name().equals("deferred1"))
        .findFirst().orElseThrow().fragmentSource();
    assertFalse(gameClouds.contains("cloudsTo("), "the game's clouds need none");
}
```

- [ ] **Step 2: Run it and see it fail**

Run: `./gradlew :core:test --tests '*BuiltinPack*cloudsAreDrawnOver*' --rerun`
Expected: FAIL (one call).

- [ ] **Step 3: Blend clouds over terrain and fade near the layer**

- In `deferred1`'s terrain branch, after `applyFog`, under `#if CLOUDS == 2`:
  `vec4 clouds = cloudsTo(normalize(viewPos), length(viewPos)); color = color * (1.0 - clouds.a) + clouds.rgb;`
  The early return in `cloudsTo` keeps this cheap for terrain nearer than the shell.
- In `cloudsTo`, multiply alpha by `smoothstep(0.0, 12.0, abs(cameraPosition.y - cloudAltitude()))`. The sheet then
  thins away as the eye reaches it, instead of cutting the view in two.

- [ ] **Step 4: Run the tests and see them pass**

Run: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`
Expected: PASS.

- [ ] **Step 5: Look at it in the game**

Add views to `gh.sh`. Each starts with `gamemode spectator;` so the player stays where `tp` puts them instead of
falling:
- `above`: `gamemode spectator;time set 6000;weather clear;tp @s -860 260 332 -45 35`
- `inside`: `gamemode spectator;time set 6000;weather clear;tp @s -860 192 332 -45 0`
- `peak`: `gamemode spectator;time set 6000;weather clear;tp @s -860 150 332 -45 -2`

Put the player back afterwards with `-Dafterglow.screenshotCleanup='gamemode creative'` in `JVMX`.

Run: `bash .superpowers/sdd/gh.sh c1b above inside peak noon`

Expected:
- `above`: the sheet seen from on top, lit, covering the land below it, with haze toward the horizon.
- `inside`: no hard line through the view; the sheet faint.
- `peak`: clouds pass in front of far land where nearer.
- `noon`: as in c1a.

- [ ] **Step 6: Commit**

```bash
git add src/main/resources/assets/afterglow/builtin/afterglow-default/shaders core/src/test/java/dev/afterglow/core/BuiltinPackTest.java .superpowers/sdd/gh.sh
git commit -m "Draw the built-in pack's clouds in front of far land, from above, and thin them as the eye reaches them"
```

### Task 5: Close C1

**Files:**
- Modify: `docs/superpowers/specs/2026-10-21-afterglow-clouds-design.md` (Settings plumbing: the option keeps the name
  `CLOUDS`; C1 list: `colortex7` moves to C2; wind uses game time)
- Modify: the built-in pack's README if it lists options. Check with `grep -rn "CLOUD" src/main/resources/assets/afterglow/builtin`.

- [ ] **Step 1: Update the spec and README as listed above**

- [ ] **Step 2: Run the whole core suite**

Run: `./gradlew :core:test --rerun`
Expected: BUILD SUCCESSFUL, same test count as before plus the new tests, 0 failures.

- [ ] **Step 3: Show the user**

Send a contact sheet of the c1a and c1b views beside the old `gh-d3-noon`, `gh-t3-glow2` and the user's 21.22.20
shot. Ask whether Soft is right before C2 starts.

- [ ] **Step 4: Commit**

```bash
git add docs/superpowers/specs/2026-10-21-afterglow-clouds-design.md src/main/resources/assets/afterglow/builtin
git commit -m "Note what the clouds' first step settled in their design"
```

## Notes

- Contact sheet:
  `python <scratchpad>/sheet.py OUT.png A.png B.png ...` (two columns, 640 px wide, file names on top). Recreate it
  from the description if the scratchpad has gone.
- Pick up the Java names (`deferredPrograms()`, `programs()`, `PackScreens.page`) from the test file's existing tests.
