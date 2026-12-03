# Cumulus Realism (stages A–C) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bring the built-in pack's Cumulus closer to real cumulus in three steps: a cloud base that rises through the day
with a late morning and an evening collapse (A), cloud shadows on the ground (B), and anvils on the tallest giants (C).

**Architecture:** Each change is a mood option read through a custom uniform, so it moves live and its off value gives
today's look exactly. A touches `cloudAltitude()` (GLSL and its Slang copy) and the cluster keeper (GLSL only: the keeper
has no Slang copy). B is GLSL only, in the lighting programs. C is in the march's density, so GLSL and Slang change line
for line and `CloudMarchDeviceTest` compares them.

**Tech Stack:** OptiFine/Iris-format GLSL (the built-in pack), Slang (`src/main/passes/cloudmarch/`), Java 25 + JUnit 5
(`core` unit tests, device tests on llvmpipe).

**Spec:** `docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md` (section "What to change, in order").

Pack paths below are relative to `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/` ("pack:").

## Global Constraints

- Every new option is a mood option: `# afterglow.kind.NAME = mood` in `shaders.properties`, read only through a custom
  uniform, never as a macro in a shader (`BuiltinPackTest.cloudMixOptionsAreMoodUniforms` style: the macro name appears
  once in the compiled source, at its `#define`).
- Off values reproduce today exactly: `CLOUD_BASE_RISE 0`, `CLOUD_SHADOWS 0`, `ANVILS 0`; `CLOUD_DAY_CYCLE 0` still
  gives the noon mix all day.
- Custom uniform slots: 55 of 64 used. Stage A adds one (`agCloudBase`, 56). B and C widen `agCloudMix2` from `vec2` to
  `vec4` (no new slot): `vec4(NEAR_DISTANCE, GIANT_SIZE, ANVILS, CLOUD_SHADOWS)`; B writes `0.0` in `.z` until C.
- `lib/clouds/*.glsl` that the march uses and `src/main/passes/cloudmarch/*.slang` stay copies line for line; after any
  Slang change run `./gradlew syncPassFixtures` and commit the manifests under `core/src/test/resources/passfixtures`.
- Option text in pack: `lang/en_us.lang` (`option.NAME`, `option.NAME.comment`); options on `screen.CUMULUS_SETTINGS`.
- Player-facing changes under **Unreleased** in `CHANGELOG.md`; CLAUDE.md's Cumulus notes get a status line per stage
  in the project's verification vocabulary ("covered by unit tests only", "run on a software Vulkan device in a test",
  "seen on a software Vulkan device only").
- Commit messages say what was verified, as the project does.

## Review Focus

- **Cloud Altitude at its extremes (−64 and 256) with the base rise:** the cloud ground wrap and the layer spans must
  follow the moved base; nothing may assume `cloudAltitude()` is a constant per world. Task 1 test.
- **Shadows where there are no clusters** (no images, Shadows off, OpenGL): `clusterAt` falls back to the slow field;
  shadows must still compile and look plausible, never black out the world. Task 4 compiles that configuration.
- **Sun below 12° and at night:** cloud shadows fade out fully; the moon gets none. Task 4 test on the source.
- **Anvils at Cloud Quality Low/Medium** (no giants): nothing compiled in, no option effect. Task 6 test.
- **Giant Size 0 or Far Clouds 0** (no giants): no anvils, `cumulusEmpty` unchanged. Task 6 fixture case.

---

## Stage A: the cloud base and the day's convection

### Task 1: `agCloudBase`, the base rising through the day

**Files:**
- Modify: pack:`shaders.properties` (option, mood line, screen, uniform after `agHot`/`agHumid` at ~507)
- Modify: pack:`lib/settings.glsl` (`#define CLOUD_BASE_RISE 1.0 // [0.0 0.5 1.0 1.5 2.0]` beside `CLOUD_ALTITUDE`)
- Modify: pack:`lib/uniforms.glsl` (`uniform float agCloudBase;`)
- Modify: pack:`lib/clouds/common.glsl:20` `cloudAltitude()`
- Modify: `src/main/passes/cloudmarch/clouds.slang:13` `cloudAltitude()`, `src/main/passes/cloudmarch/frame.slang`
  (`float4 agCloudBase;` in the block's alphabetical place, before `agCloudMix`)
- Modify: `core/src/main/java/dev/afterglow/core/CloudFrame.java` (`CUSTOM` gains `"agCloudBase"` first; `SIZE` 848 → 864)
- Modify: pack:`lang/en_us.lang`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`, `core/src/test/java/dev/afterglow/core/CloudFrameTest.java`,
  `core/src/test/java/dev/afterglow/core/WeatherPlanTest.java` (pins)

**Interfaces:**
- Produces: custom uniform `float agCloudBase` (blocks added to the base), read by `cloudAltitude()` in both languages.

- [ ] **Step 1: Write the failing tests**

In `BuiltinPackTest`:

```java
@Test
void theCumulusBaseRisesThroughTheDay() throws Exception {
    String cumulus = cumulusMarchSource(Map.of());
    assertTrue(functionBody(cumulus, "float cloudAltitude(").contains("agCloudBase"), "Cumulus reads the day's base");
    assertFalse(functionBody(deferred2Source(Map.of("CLOUDS", "3")), "float cloudAltitude(").contains("agCloudBase"),
        "Blocky keeps the game's layer");
    assertEquals(1, cumulus.split("CLOUD_BASE_RISE", -1).length - 1, "a mood option, never a macro in the code");
}
```

A uniform-value test beside the weather ones (`WeatherPlanTest.settled` gives the pool; read `agCloudBase` from it):
at `CLOUD_BASE_RISE=1`, no rain, plains: worldTime 0 → −16, 4500 → 16 (±0.01), 8000 and 11000 → 48, 15000 → 16,
20000 → −16; with rain 1 at 8000 → 16; at `CLOUD_BASE_RISE=0` exactly 0.0f at every frame of `WeatherPlanTest.FRAMES`.

In `CloudFrameTest`: the existing layout check against `frame.slang` must pass with `agCloudBase` at offset 0 of the
custom part (it fails until the Slang block and `CUSTOM` agree).

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*BuiltinPackTest.theCumulusBaseRisesThroughTheDay' --tests '*CloudFrameTest*'`
Expected: FAIL (no `agCloudBase`).

- [ ] **Step 3: Implement**

`shaders.properties`, after `agHot`/`agHumid` are defined (custom uniforms may read only earlier ones):

```
uniform.float.agCloudBase=CLOUD_BASE_RISE * ((-16.0 + 64.0 * clamp((worldTime - 1000.0) / 7000.0, 0.0, 1.0) * (1.0 - clamp((worldTime - 12000.0) / 6000.0, 0.0, 1.0))) * (1.0 + 0.5 * agHot - 0.5 * agHumid) - 32.0 * rainStrength)
```

`common.glsl` `cloudAltitude()`: `game + agClouds.x`, plus `agCloudBase` under `#if CLOUDS == 4` (the `.slang` copy adds
it unconditionally: it is Cumulus only). Comment both with the spec's reason (the base follows the spread between
temperature and dew point). Option text: "Cloud Base Rise: how far the cloud base climbs as the day warms (lower at
dawn and in rain, higher on hot dry days). 0: one height all day."

- [ ] **Step 4: Check the pins and the other users of the base**

Run: `./gradlew :core:test`
Expected: PASS. If `WeatherPlanTest`'s pinned pool (`core/src/test/resources/weather/`) lists uniforms by name and
fails only for the new one, add `agCloudBase` to the pin deliberately; every pre-existing value must keep its bits.
Then `grep -rn cloudAltitude src/main/passes` — every Slang user goes through `clouds.slang`'s function (no copy of
the constant elsewhere).

- [ ] **Step 5: Device tests and fixtures**

Run: `./gradlew syncPassFixtures && ./gradlew test --tests '*CloudMarchDeviceTest*' --tests '*CloudGroundDeviceTest*'`
Expected: PASS (both sides read the same `agCloudBase`; at the cases' worldTime 6000 the base is −16 + 64·5/7 =
+29.7 blocks).

- [ ] **Step 6: Commit**

```bash
git add -A && git commit -m "Cumulus: the cloud base rises through the day, lower in rain and humid air (unit and device tests)"
```

### Task 2: a late morning and the evening collapse

**Files:**
- Modify: pack:`lib/clouds/clusters.glsl` `clusterDayArc` (six parts), new `float clusterEveningCollapse(float ticks)`
- Modify: pack:`shadowcomp3.csh:52-58` (the `now` write)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `agCloudMix.z` (Cloud Day Cycle), `clusterNearShare(float dist)`, `clusterCentre(vec2 cell)`.
- Produces: `float clusterEveningCollapse(float ticks)`: 0 by day, 1 from 13000 through the night, back to 0 by 23500
  (smoothstep 11000→13000 up, 22000→23500 down; continuous across 24000 → 0).

- [ ] **Step 1: Write the failing test**

```java
@Test
void theMorningComesLateAndTheEveningFlattens() throws Exception {
    String keeper = clusterPassSource(Map.of("CLOUDS", "4"));
    String arc = functionBody(keeper, "void clusterDayArc(");
    assertTrue(arc.contains("vec4[6]") && arc.contains("float[6]"), "dawn is a part of its own");
    assertTrue(arc.contains("vec4(0.1, 0.5, 0.5, 3.0)"), "no thermals at dawn");
    assertTrue(arc.contains("2000.0"), "the morning's clouds start two game hours after sunrise");
    assertTrue(functionBody(keeper, "void main(").contains("clusterEveningCollapse("), "applied to the living clusters");
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :core:test --tests '*theMorningComesLateAndTheEveningFlattens'`
Expected: FAIL.

- [ ] **Step 3: Implement**

`clusterDayArc`: `PART` becomes `vec4[6]` — dawn `(0.1, 0.5, 0.5, 3.0)`, morning `(1.3, 0.6, 0.6, 4.0)`, then today's
noon, afternoon, evening, night; `TOWERS` `float[6]` `{0.0, 0.3, 1.0, 1.0, 1.0, 0.5}`; `BEGINS`
`{-1000, 2000, 4500, 7000, 10500, 13500}`; the loop runs to 6; the start value stays the night's (`PART[5]`). The
biome's morning window and `mix(…, agCloudMix.z)` unchanged.

In `shadowcomp3.csh`, where `drawn` is made for a living cluster that is near and not a giant
(`kind.b < 1.5`, weighted by `clusterNearShare(length(clusterCentre(cell) - cameraPosition.xz))`):

```glsl
float c = clusterEveningCollapse(float(worldTime)) * agCloudMix.z * near * step(kind.b, 1.5);
drawn.a *= mix(1.0, 0.6, c);
drawn.g = min(drawn.g + 0.08 * c * grown.x, 1.0);
```

- [ ] **Step 4: Run the tests and look**

Run: `./gradlew :core:test` → PASS. Then the views on llvmpipe at dawn, morning and evening:
`AFTERGLOW_CLOUD_VIEWS=$PWD/build/views AFTERGLOW_CLOUD_VIEWS_ONLY=weather-2-fair ./gradlew test --tests '*CloudMarchDeviceTest.rendersViews*'`
with the case's worldTime set to 1000, 3000 and 12500 in turn (temporary edit, not committed). Expected: nearly no near
cumulus at 1000; flat puffs at 3000; flatter, fuller near clouds at 12500, giants unchanged.

- [ ] **Step 5: Commit**

```bash
git add -A && git commit -m "Cumulus: no thermals at dawn, the morning's puffs from two hours after sunrise, near clouds flatten at dusk (unit tests; views on llvmpipe)"
```

## Stage B: cloud shadows on the ground

### Task 3: `agCloudMix2` widened, `CLOUD_SHADOWS` option

**Files:**
- Modify: pack:`shaders.properties:450` → `uniform.vec4.agCloudMix2=vec4(NEAR_DISTANCE, GIANT_SIZE, 0.0, CLOUD_SHADOWS)`,
  mood line, screen, option `#define CLOUD_SHADOWS 1.0 // [0.0 0.5 1.0]` in pack:`lib/settings.glsl`
- Modify: pack:`lib/uniforms.glsl:103` `uniform vec4 agCloudMix2;`
- Modify: pack:`lang/en_us.lang`
- Test: `BuiltinPackTest.cloudMixOptionsAreMoodUniforms` (add `"CLOUD_SHADOWS"` to its list)

- [ ] **Step 1:** Add `"CLOUD_SHADOWS"` to the macro list in `cloudMixOptionsAreMoodUniforms`; run
  `./gradlew :core:test --tests '*cloudMixOptionsAreMoodUniforms'` → FAIL (no such define).
- [ ] **Step 2:** Implement the option and widen the uniform (`frame.slang` already holds it as `float4`).
- [ ] **Step 3:** `./gradlew :core:test` and `./gradlew test --tests '*CloudMarchDeviceTest*'` → PASS (the march reads
  only `.xy`).
- [ ] **Step 4:** Commit: `"Cumulus: Cloud Shadows option (not read yet); agCloudMix2 a vec4"`.

### Task 4: `cloudShadowAt` in the sunlight

**Files:**
- Create: pack:`lib/clouds/shadow.glsl`
- Modify: pack:`lib/lighting.glsl:109` (`shadowAt` → the body becomes `shadowAtGround`, same signature; new `shadowAt`
  multiplies it by the cloud shadow)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `cumulusField(vec2)`, `clusterAt(vec2, vec3)`, `cumulusTowers(vec4)`, `cumulusSize(vec4)`,
  `cumulusCover(vec4, float)`, `cumulusRegion(float)`, `cumulusBase(vec3, vec2)`, `cumulusFeature()`, `cloudWind()`,
  `cumulusTime()`, `cloudAltitude()` (all `lib/clouds/cumulus.glsl` / `common.glsl`).
- Produces: `float cloudShadowAt(vec3 worldPos)` (world position relative to the world origin; 1 = full sun, down to
  0.05), and `vec3 shadowAt(vec3 viewPos, vec3 normal, float skyLight)` keeping its signature for every caller.

- [ ] **Step 1: Write the failing test**

```java
@Test
void cumulusShadesTheGroundInTheSun() throws Exception {
    for (String dimension : java.util.List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end")) {
        compile(dimension, Map.of("CLOUDS", "4"));                       // compiles everywhere
    }
    compile("minecraft:overworld", Map.of("CLOUDS", "4", "SHADOWS", "false")); // no clusters: the slow field
    String deferred = deferred1Source(Map.of("CLOUDS", "4"));
    String shade = functionBody(deferred, "float cloudShadowAt(");
    assertTrue(shade.contains("agCloudMix2.w"), "Cloud Shadows scales it");
    assertTrue(shade.contains("rainStrength"), "none under rain");
    assertTrue(functionBody(deferred, "vec3 shadowAt(").contains("cloudShadowAt("), "the sunlight carries it");
    assertFalse(deferred1Source(Map.of("CLOUDS", "3")).contains("cloudShadowAt("), "Cumulus only");
}
```

(`SHADOWS` is the toggle `#define SHADOWS` in `settings.glsl`, so `"false"` turns it off; `program/deferred.glsl`, which
`deferred1Source` reaches, includes `lighting.glsl`. If `deferred1Source` turns out to be the cloud program, use the
compiled `deferred` program's source instead.)

- [ ] **Step 2: Run it to see it fail** — `./gradlew :core:test --tests '*cumulusShadesTheGroundInTheSun'` → FAIL.

- [ ] **Step 3: Implement `cloudShadowAt`**

Included from `lighting.glsl` under `#if CLOUDS == 4 && !defined NETHER && !defined END`; elsewhere `shadowAt` is
`shadowAtGround`. Algorithm (values from the spec):

```glsl
// toSun: world-space sun direction (mat3(gbufferModelViewInverse) * normalize(sunPosition)).
// fade = agCloudMix2.w * smoothstep(0.2, 0.35, toSun.y) * (1.0 - rainStrength); return 1.0 when fade <= 0.
// at = worldPos + toSun * ((cloudAltitude() + 20.0 - worldPos.y) / toSun.y)      (no curvature: shadows are near)
// p  = the shapes' point as cumulusBody makes it at that height: + cloudWind() in xz, the lean (0 at h = 20 is
//      0.3 * agClouds.y * 20 along the wind), the warp (noisetex at p.xz / 2048 + cumulusTime() * 0.0004, ×30).
//      Copied from cumulusBody with a comment naming it (not factored out: cumulusBody is pinned against its Slang copy).
// field, cluster, towers, cover as cumulusBody; threshold = 1 - cover + 0.02
// cloud = smoothstep(threshold - 0.08, threshold + 0.08, cumulusBase(p / cumulusFeature(), cumulusRegion(field.z)))
// depth = mix(0.8, 0.95, max(towers, smoothstep(1.5, 3.0, cumulusSize(cluster))))
// return 1.0 - depth * cloud * fade
```

`smoothstep(0.2, 0.35, toSun.y)` is the sun from about 12° to 20°. The moon casts none (`toSun` is the sun's even at
night, and `fade` is 0 there).

- [ ] **Step 4:** `./gradlew :core:test` → PASS.

- [ ] **Step 5: Look at it on llvmpipe**

`./gradlew runClient -Dafterglow.screenshotAfter=20 -Dafterglow.screenshotCompare=true -Dafterglow.screenshotPitch=-20
-Dafterglow.screenshotCommand="time set 6000" -Dafterglow.screenshotOptions="CLOUDS=4"` (headless llvmpipe as in the
QOL status notes). Expected: patches of shade on the ground that drift with the wind and line up with clouds overhead;
`CLOUD_SHADOWS=0.0` gives the earlier picture. If the patches visibly disagree with the clouds, check the warp and lean
copy first.

- [ ] **Step 6: Commit** — `"Cumulus casts its shadows on the ground in the sun (unit tests; seen on llvmpipe only)"`
  (or "unit tests only" if Step 5 could not run).

## Stage C: anvils on the tallest giants

### Task 5: `ANVILS` option and the tropopause cap

**Files:**
- Modify: pack:`shaders.properties` (`agCloudMix2.z` = `ANVILS`; option `[0.0 0.5 1.0 1.5 2.0]`, mood, screen), pack:`lang/en_us.lang`
- Modify: pack:`lib/clouds/cumulus.glsl` and `src/main/passes/cloudmarch/cumulus.slang`: `#define CUMULUS_ANVILS` with
  `CUMULUS_GIANTS`; new `float cumulusTropopause()`; the cap in `cumulusBody` (after `top` is computed)
- Test: `BuiltinPackTest` (mood list gains `"ANVILS"`; `CUMULUS_ANVILS` absent at `CLOUD_QUALITY` 1 and 2),
  `CloudMarchDeviceTest` (GLSL against Slang)

**Interfaces:**
- Produces: `float cumulusTropopause()` = `0.6 * (cumulusLayerTop() - cloudAltitude()) / 1.15` (blocks above the base;
  2,700 at the defaults). In `cumulusBody`, after `top`:
  `top = mix(top, min(top, 1.06 * cumulusTropopause()), giant * step(0.0001, agCloudMix2.z))` — at `ANVILS 0` the line
  leaves `top` bit for bit (the mix weight is exactly 0).

- [ ] **Step 1:** Tests first: add `"ANVILS"` to `cloudMixOptionsAreMoodUniforms`; add
  `assertFalse(cumulusMarchSource(Map.of("CLOUD_QUALITY", "2")).contains("cumulusTropopause("))`. Run → FAIL.
- [ ] **Step 2:** Implement in GLSL and Slang, line for line, each naming the other.
- [ ] **Step 3:** `./gradlew syncPassFixtures && ./gradlew :core:test && ./gradlew test --tests '*CloudMarchDeviceTest*'`
  → PASS (all cases at the default `ANVILS 1` now cap giants of size 20: top 3,000 > 2,862; both sides alike).
- [ ] **Step 4:** Commit: `"Cumulus: the tallest giants stop at a tropopause (GLSL against Slang on llvmpipe)"`.

### Task 6: the anvil slab

**Files:**
- Modify: pack:`lib/clouds/cumulus.glsl`, `src/main/passes/cloudmarch/cumulus.slang` (new `cumulusAnvilAt`; `cumulusCloud`
  lays it over the body; `cumulusEmpty` returns false where it is above 0)
- Create: `src/passfixtures/anvils.slang` (as `wisps.slang`: the native `cumulusDensity` on a grid, with a push constant
  for the grid's height above the base and its offset downwind), entry in `src/passfixtures/passes.properties`
  (`anvils.density = anvils.slang exact`)
- Modify: `src/test/java/dev/afterglow/mod/vulkan/passes/CloudCases.java` (a case `anvils-high`: resolution 2, quality 3,
  `ClusterField.GIANTS`, worldTime 9000, thunder 0; and `anvils-thunder` with thunder 1)
- Test: `src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java` (`anvilsSpreadDownwindOfTallGiants`)

**Interfaces:**
- Consumes: `cumulusTropopause()` (Task 5), `clusterAt`, `clusterVelocity()`, `clusterCell()`, `cumulusTowers`,
  `cumulusSize`, `cumulusTopFrom`, `cumulusFibre(vec3 q, vec2 region)`.
- Produces: `float cumulusAnvilAt(vec3 worldPos, vec3 field, vec2 region, vec3 q)`, 0..0.5.

- [ ] **Step 1: Write the failing device test**

```java
@Test
void anvilsSpreadDownwindOfTallGiants() throws Exception {
    // Grid at 0.97 of the tropopause, from the giant three cells ahead (ClusterField.GIANTS) out 0.9 cells downwind.
    float[] on = anvilDensities(1f, 0.97f);    // ANVILS 1
    float[] off = anvilDensities(0f, 0.97f);   // ANVILS 0
    float[] above = anvilDensities(1f, 1.2f);  // above the overshoot
    assertTrue(count(on, d -> d > 0.05f) > count(off, d -> d > 0.05f), "an anvil where there was none");
    for (int i = 0; i < on.length; i++) {
        if (off[i] == 0f) {
            assertTrue(on[i] <= 0.5f + 1e-6f, "the anvil alone, outside the body, is at most half dense");
        }
    }
    assertEquals(0, count(above, d -> d > 0f), "nothing above 1.06 of the tropopause over a giant");
    assertSameDensities("Anvils 0 below the band is the cloud of before", anvilDensities(0f, 0.3f), anvilDensities(1f, 0.3f));
}
```

`anvilDensities(anvils, heightOverTropopause)` runs the fixture like `densities(...)` in `wispsFadeWithStepSize`, with
the case's `ANVILS` option set; `count`/`max` are small helpers in the test.

- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew test --tests '*CloudMarchDeviceTest.anvilsSpreadDownwindOfTallGiants'` → FAIL (no fixture).

- [ ] **Step 3: Implement `cumulusAnvilAt`** (GLSL, then the Slang copy line for line)

```glsl
// tropo = cumulusTropopause(); above = worldPos.y - cloudAltitude()
// band = 1 - smoothstep(0.0, 1.0, abs(above - 0.97 * tropo) / (0.05 * tropo)); return 0 when band <= 0 or agCloudMix2.z <= 0
// upwind = -normalize(clusterVelocity() + vec2(1e-4, 0.0))
// for s in {0.0, 0.45, 0.9}: from = clusterAt(worldPos.xz + upwind * s * clusterCell(), field)
//     tall = smoothstep(0.95, 1.05, cumulusTopFrom(cumulusTowers(from), from.w, cumulusSize(from), 0.5) / tropo)
//     giant = cumulusTowers(from) * smoothstep(1.5, 3.0, cumulusSize(from))
//     amount = max(amount, giant * tall * (1.0 - 0.6 * s / 0.9))
// streaks = mix(0.6, 1.0, smoothstep(0.35, 0.65, cumulusFibre(q, region)))
// return clamp(0.5 * band * amount * streaks * agCloudMix2.z * (1.0 + thunderStrength), 0.0, 0.5)
```

`cumulusCloud` combines it as the shelves are (`1.0 - (1.0 - body) * (1.0 - anvil)`), for the march's and the light's
reads alike. `cumulusEmpty` checks it before its height test (only where `band > 0`, so the extra cluster reads are
confined to the band).

- [ ] **Step 4: Run the device tests**

Run: `./gradlew syncPassFixtures && ./gradlew test --tests '*CloudMarchDeviceTest*'`
Expected: PASS, including the new cases within `DriverTolerance`.

- [ ] **Step 5: Look at them**

`AFTERGLOW_CLOUD_VIEWS=$PWD/build/views AFTERGLOW_CLOUD_VIEWS_ONLY=weather-5-building ./gradlew test --tests '*CloudMarchDeviceTest.rendersViews*'`
at worldTime 9000. Expected: the farthest giants flatten at one height and stream a thin, streaked sheet downwind; the
near sky unchanged.

- [ ] **Step 6: Docs and commit**

CLAUDE.md: a status line for each stage under the Cumulus notes, in the project's words; CHANGELOG Unreleased: the
three player-facing changes and their options. Then:

```bash
git add -A && git commit -m "Cumulus: anvils spread downwind of the giants that reach the tropopause (GLSL against Slang on llvmpipe; views on llvmpipe only)"
```

## Progress

Built; the checkboxes above were not ticked as it went. What was verified and how is in CLAUDE.md's Cumulus status
lines (stages A, B, C) and in each commit message.

- Task 1 (base rise): `8b57a8a`, `3be281a`. Task 2 (late morning, evening collapse): `4123358`.
- Task 3 (Cloud Shadows option): `c6aa93c`. Task 4 (cloud shadows): `9f8498b`, `6bab82a`.
- Task 5 (tropopause cap): `8603711`, `5333498`. Task 6 (anvil slab): `8de5f9d`, `f5f629a`.
- Known afterwards: the anvil's edges are the wrong way round (hard lower edge, ragged top; a real anvil is flat on top
  and ragged below), and it ships on by default (`ANVILS 1`). `reports/Real clouds against Afterglow.md` lists it as
  C4 and as a suspect in the straight-line artefacts (B1).
- The straight lines (B1) were the shelves, not the anvil: fixed after the pack-look work (see CLAUDE.md's "Cumulus
  shelves"). The anvil is the detached blobs (B2).
- The anvil turned the right way up and given soft edges (C4, B2 in part). Its sheets still float because the giants'
  drawn bodies never rise to them (C3).
- Next: `docs/superpowers/plans/2026-12-03-afterglow-cloud-views-pack-look.md` (pictures in the pack's own look before
  any tuning).
