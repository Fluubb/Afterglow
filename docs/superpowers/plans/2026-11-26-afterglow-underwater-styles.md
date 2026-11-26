# Underwater Styles and Controls Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give the built-in pack's underwater view a style that follows the Surface Style (Glass / Vivid / Pillow) or is chosen on its own, and finer live controls for the shafts, motes, haze, colour and the surface window seen from below.

**Architecture:** Everything goes through custom uniforms in `shaders.properties`, as `agWaterStyle`/`agWaterLook` already do for the surface: an underwater style resolves to a table of multipliers and offsets, the player's sliders scale or shift them, and the GLSL reads only the `agUnder*` uniforms. So every new option is `mood` (applies live, no reload, no new shader variants), and Glass at default sliders gives exactly today's numbers.

**Tech Stack:** GLSL (OptiFine/Iris pack format), `shaders.properties` custom uniforms, JUnit 5 tests in `core/` (`BuiltinPackTest`, run with `./gradlew :core:test`).

**Spec:** None separate. This plan is the design. The decisions it makes are in the style table under Task 1, and the user should review them before execution.

## Global Constraints

- Pack root: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/` (written `$S` below).
- Custom uniforms are capped at 64 (`CustomUniforms.SLOTS`). 44 are in use today, and this plan adds 6 (1 variable + 5 uniforms), which makes 50.
- `smooth()` ids 201–215 are taken. This plan uses no `smooth()`, because style changes are not eased. Ease them later if a style switch looks too abrupt.
- New options are all `# afterglow.kind.NAME = mood`. No shader may read one as a macro (`noShaderReadsAMoodMacro`).
- Default style is "Match Surface", and the default `WATER_STYLE` is Glass. Glass at default sliders must give exactly the current constants (all multipliers 1, offsets 0, tint `(1,1,1)`). This is the no-regression guarantee.
- Every option needs a name and description in `lang/en_us.lang`. Every page needs a title and comment (`everyOptionAndPageHasANameAndADescription`). Colour channels match `[A-Z]+_[RGB]` and are exempt from descriptions.
- Prose and comments follow the pack's house style: plain sentences, British spelling ("colour"), and no "TODO" left behind.
- Verification honesty (CLAUDE.md): commit messages and docs must say "covered by unit tests only" until someone has looked at it in the game.

## Review Focus

1. **Glass at defaults is unchanged.** Anyone not touching the new options must see today's water. Pinned by `glassAtDefaultsIsTodaysLook` (Task 1). The shader-side identity, such as the 4-sample path when softness is 0, is pinned by `crispShaftsKeepTheExactStretch` (Task 2).
2. **Shafts larger than their cell.** Pillow's size 1.6 × the 2-block column is 3.2 blocks, larger than `SHAFT_CELL` (3). The column must be clamped to the cell, or it spills into the neighbouring patch and is clipped at the patch edge (a visible hard seam). Pinned by `shaftSizeIsClampedToTheCell` (Task 2).
3. **Switching Surface Style while under water with "Match Surface".** The underwater look must follow it live, with no reload. Pinned by `matchSurfaceFollowsTheSurfaceStyle` (Task 1), which evaluates with live values.
4. **Offsets pushed past the ends.** `SHAFT_SOFTNESS = -1` on Glass, or `+1` on Pillow, must clamp to 0..1 rather than go negative, where a negative feather would invert the edge. Pinned by `softnessOffsetsAreClamped` (Task 1).
5. **The Nether and the End, and no shadows.** The new uniforms are read inside `#if !defined NETHER && !defined END` and `VOLUMETRIC_LIGHT > 0` branches. Every dimension and the no-shadow build must still compile. Pinned by `everyUnderwaterStyleCompilesEverywhere` (Task 1).

---

## File Structure

- `$S/shaders.properties`: the style table and the new uniforms (beside `agWaterStyle`), the screens, sliders and mood kinds.
- `$S/lib/settings.glsl`: the new option `#define`s with their value lists (beside `UNDERWATER_SHAFTS`).
- `$S/lib/uniforms.glsl`: the declarations of the `agUnder*` uniforms.
- `$S/lang/en_us.lang`: names, descriptions and value labels.
- `$S/lib/underwater.glsl`: shaft size, softness, reach, speed and glimmer, plus mote size, shape and trail, plus the window.
- `$S/program/composite3.glsl`: absorption, haze brightness, depth darkening and the tint on the sunlight in the water.
- `$S/lib/lighting.glsl`: `underwaterColor` takes the underwater tint, so composite3's haze and gbuffers_water's underside agree.
- `$S/program/deferred.glsl`: the glimmer in `waterLightAlongRay`.
- `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`: page list and mood list.
- `core/src/test/java/dev/afterglow/core/UnderwaterStylesTest.java` (new): evaluates the style table.
- `CLAUDE.md`: one paragraph under "How things work".

## Uniform contract (used by every task)

| Uniform | x | y | z | w |
|---|---|---|---|---|
| `variable.float.agUnderKind` | resolved style: 1 Glass, 2 Vivid, 0 Pillow | | | |
| `uniform.vec4.agUnderLook` | `agUnderKind` | shaft edge softness 0..1 | mote roundness 0..1 | mote trail length × |
| `uniform.vec4.agUnderShafts` | shaft size × | shaft reach × | shaft cycle speed × | glimmer × |
| `uniform.vec4.agUnderMedium` | absorption × | haze brightness × | depth darkening × | mote size × |
| `uniform.vec3.agUnderWindow` | window clarity × | mirror strength × | rim softness 0..1 | |
| `uniform.vec3.agUnderTint` | red × | green × | blue × | |

---

### Task 1: Options, style table, uniforms, screens

**Files:**
- Modify: `$S/lib/settings.glsl:201-204`
- Modify: `$S/shaders.properties` (after line 305, the `agWaterColor` block; `screen.UNDERWATER` at 376; `sliders=`; mood kinds near 467; tracks near 507)
- Modify: `$S/lib/uniforms.glsl:69`
- Modify: `$S/lang/en_us.lang` (after line 259)
- Create: `core/src/test/java/dev/afterglow/core/UnderwaterStylesTest.java`
- Modify: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java:807-809` (PAGES), `:865-878` (mood list)

**Interfaces:**
- Produces: the six uniforms in the contract above, declared in `lib/uniforms.glsl`. The options:

| Option | Values (default first in the list where noted) | Meaning |
|---|---|---|
| `UNDERWATER_STYLE` | `[3 1 2 0]`, default 3 | 3 Match Surface, 1 Glass, 2 Vivid, 0 Pillow (same numbers as `WATER_STYLE`) |
| `SHAFT_SIZE` | `[0.5 0.75 1.0 1.25 1.5 2.0]`, 1.0 | × |
| `SHAFT_SOFTNESS` | `[-1.0 -0.5 -0.25 0.0 0.25 0.5 1.0]`, 0.0 | offset on the style's softness |
| `SHAFT_REACH` | `[0.5 0.75 1.0 1.25 1.5 2.0]`, 1.0 | × |
| `SHAFT_SPEED` | `[0.25 0.5 0.75 1.0 1.5 2.0]`, 1.0 | × |
| `UNDERWATER_GLIMMER` | `[0.0 0.5 1.0 1.5 2.0]`, 1.0 | × |
| `MOTE_SIZE` | `[0.5 0.75 1.0 1.5 2.0]`, 1.0 | × |
| `MOTE_SHAPE` | `[0 1 2]`, 0 | 0 style's, 1 square, 2 round |
| `MOTE_TRAILS` | `[0.0 0.5 1.0 1.5 2.0]`, 1.0 | × |
| `UNDERWATER_ABSORPTION` | `[0.5 0.75 1.0 1.25 1.5 2.0]`, 1.0 | × (red then green lost with distance) |
| `UNDERWATER_HAZE` | `[0.5 0.75 1.0 1.25 1.5 2.0]`, 1.0 | × haze brightness |
| `UNDERWATER_DEPTH_DARKENING` | `[0.0 0.5 1.0 1.5 2.0]`, 1.0 | × the darkening below 12 blocks |
| `WINDOW_CLARITY` | `[0.5 0.75 1.0 1.25 1.5]`, 1.0 | × |
| `MIRROR_STRENGTH` | `[0.0 0.5 1.0 1.5]`, 1.0 | × |
| `WINDOW_SOFTNESS` | `[-1.0 -0.5 0.0 0.25 0.5 1.0]`, 0.0 | offset on the style's rim softness |
| `UNDERWATER_R/G/B` | `[0.0 … 2.0]` in 0.1 steps (as `WATER_R`), 1.0 | × tint |

- Produces: the style table (the stylistic decisions; Glass = today):

| Quantity | Glass (1) | Vivid (2) | Pillow (0) |
|---|---|---|---|
| shaft softness (base) | 0.0 | 0.35 | 0.8 |
| shaft size | 1.0 | 1.25 | 1.6 |
| shaft reach | 1.0 | 1.3 | 0.8 |
| shaft cycle speed | 1.0 | 1.0 | 0.6 |
| glimmer | 1.0 | 1.3 | 0.5 |
| absorption | 1.0 | 1.35 | 0.75 |
| haze brightness | 1.0 | 0.9 | 1.3 |
| depth darkening | 1.0 | 1.25 | 0.6 |
| mote size | 1.0 | 0.7 | 1.5 |
| mote roundness | 0.0 | 1.0 | 1.0 |
| mote trail | 1.0 | 0.6 | 0.0 |
| window clarity | 1.0 | 1.15 | 0.7 |
| mirror strength | 1.0 | 1.1 | 0.8 |
| rim softness (base) | 0.0 | 0.15 | 0.6 |
| tint | (1, 1, 1) | (0.85, 1.1, 1.0) | (0.75, 0.9, 1.25) |

Character in one line each, to use in the lang description of `UNDERWATER_STYLE`: Glass is clear, with crisp blocky columns and square motes. Vivid is realistic and turquoise, with softer, longer shafts, small round motes and quick loss of red. Pillow is soft and dreamy, with wide slow glowing shafts, large round motes without trails, bright deep-blue haze and a hazy window.

Expressions: `variable.float.agUnderKind=if(UNDERWATER_STYLE == 3, WATER_STYLE, UNDERWATER_STYLE)`. Each component is `SLIDER * if(agUnderKind == 2, vivid, agUnderKind == 0, pillow, glass)`, except the two softnesses, which are `clamp(base + OFFSET, 0.0, 1.0)`, and roundness, which is `if(MOTE_SHAPE == 1, 0.0, MOTE_SHAPE == 2, 1.0, base)`. Put a one-line comment above each, as the neighbouring `agWaterStyle` block has.

Screens: `screen.UNDERWATER=UNDERWATER_STYLE BIOME_WATER UNDERWATER_VISIBILITY UNDERWATER_ABSORPTION UNDERWATER_HAZE UNDERWATER_DEPTH_DARKENING <empty> <empty> [SHAFT_SETTINGS] [MOTE_SETTINGS] [SURFACE_WINDOW] [UNDERWATER_COLOR]`, `screen.SHAFT_SETTINGS=UNDERWATER_SHAFTS SHAFT_SIZE SHAFT_SOFTNESS SHAFT_REACH SHAFT_SPEED UNDERWATER_GLIMMER`, `screen.MOTE_SETTINGS=UNDERWATER_MOTES MOTE_SIZE MOTE_SHAPE MOTE_TRAILS`, `screen.SURFACE_WINDOW=WINDOW_CLARITY MIRROR_STRENGTH WINDOW_SOFTNESS`, `screen.UNDERWATER_COLOR=UNDERWATER_R UNDERWATER_G UNDERWATER_B` (columns: 2, 2, 2, 1). All numeric ones go on `sliders=`. `UNDERWATER_R/G/B` get `afterglow.track` red/green/blue.

- [ ] **Step 1: Write the failing tests** in `UnderwaterStylesTest`. Its helper `float[] under(String uniform, Map<String,String> options)` parses `BuiltinPackTest.properties()` with `CustomUniforms.parse(props, macros)`, where macros = `BuiltinPackTest.macros()` plus every option's default from `BuiltinPackTest.options()`, overlaid with `options`. It evaluates at `CustomUniformsTest.frame(6000, 70f, 0.016f, GameValues.NONE)` and returns that uniform's 4 floats from `slots()`.

```java
@Test void glassAtDefaultsIsTodaysLook() {
    assertArrayEquals(new float[] {1, 0, 0, 1}, under("agUnderLook", Map.of()));
    assertArrayEquals(new float[] {1, 1, 1, 1}, under("agUnderShafts", Map.of()));
    assertArrayEquals(new float[] {1, 1, 1, 1}, under("agUnderMedium", Map.of()));
    assertArrayEquals(new float[] {1, 1, 0}, Arrays.copyOf(under("agUnderWindow", Map.of()), 3));
    assertArrayEquals(new float[] {1, 1, 1}, Arrays.copyOf(under("agUnderTint", Map.of()), 3));
}
@Test void matchSurfaceFollowsTheSurfaceStyle() {
    // live: parse with List.of("WATER_STYLE") as live names, evaluate with {2.0}: agUnderLook.x == 2, agUnderShafts.x == 1.25
    // and evaluate with {0.0}: agUnderLook.x == 0, agUnderShafts.x == 1.6
}
@Test void anExplicitStyleIgnoresTheSurface() {
    // UNDERWATER_STYLE=0, WATER_STYLE=2 → agUnderLook.x == 0, agUnderMedium.w == 1.5
}
@Test void slidersScaleTheStyle() {
    // UNDERWATER_STYLE=2, SHAFT_SIZE=2.0 → agUnderShafts.x == 2.5 (1.25 × 2)
}
@Test void softnessOffsetsAreClamped() {
    // Glass, SHAFT_SOFTNESS=-1.0 → agUnderLook.y == 0; Pillow, SHAFT_SOFTNESS=1.0 → 1; Pillow, WINDOW_SOFTNESS=1.0 → agUnderWindow.z == 1
}
@Test void moteShapeOverridesTheStyle() {
    // Glass + MOTE_SHAPE=2 → agUnderLook.z == 1; Pillow + MOTE_SHAPE=1 → 0
}
@Test void everyUnderwaterStyleCompilesEverywhere() throws Exception {
    for (String style : List.of("3", "1", "2", "0"))
        for (String dim : List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end"))
            BuiltinPackTest.compile(dim, Map.of("UNDERWATER_STYLE", style));
    BuiltinPackTest.compile(Map.of("SHADOWS", "false", "UNDERWATER_STYLE", "0"));
}
@Test void staysWithinTheUniformBudget() {
    // CustomUniforms.parse(...).slots().size() <= CustomUniforms.SLOTS, and warnings() is empty
}
```

In `BuiltinPackTest`, add the four new pages to `PAGES`. Add every new option to the `theFinerControlsAreAllMood` list.

- [ ] **Step 2: Run `./gradlew :core:test --tests '*UnderwaterStyles*' --tests '*BuiltinPackTest*'`.** Expected: FAIL, because the uniform `agUnderLook` is not in `slots()` and the pages are untitled.

- [ ] **Step 3: Implement.** Add the `#define`s in `settings.glsl` with a one-line comment for each (`UNDERWATER_STYLE` names its values as `WATER_STYLE`'s comment does). Then add the variable and uniforms in `shaders.properties`, the mood kinds, screens, sliders and tracks, the declarations in `uniforms.glsl` with a comment pointing at the table, and the lang entries: `option.X`, `option.X.comment`, `value.UNDERWATER_STYLE.{3,1,2,0}` = Match Surface/Glass/Vivid/Pillow, `value.MOTE_SHAPE.{0,1,2}` = Style's/Square/Round, and `screen.*` with `.comment`.

- [ ] **Step 4: Run the same command.** Expected: PASS. Then run `./gradlew :core:test`, all of it. `everyQualityValueCompilesOnItsOwn` skips mood options, and `noShaderReadsAMoodMacro` passes because nothing reads them yet.

- [ ] **Step 5: Commit** with the message "Add underwater styles and finer underwater controls as live custom uniforms (no shader reads them yet; unit tests only)".

### Task 2: Shafts (size, softness, reach, speed, glimmer)

**Files:**
- Modify: `$S/lib/underwater.glsl:38-182, 270-272`
- Modify: `$S/program/deferred.glsl:91,107`
- Test: `UnderwaterStylesTest`

**Interfaces:**
- Consumes: `agUnderShafts`, `agUnderLook.y`.
- Produces: `float shaftEdge(vec2 e, vec4 square, float feather)` in `lib/underwater.glsl`. It returns 1 inside `square` (min xy, max xy) and falls off with `1 - smoothstep(0, feather, distance outside)` beyond it. With `feather <= 0` it returns the current hard inside test.

- [ ] **Step 1: Write the failing tests.** They are source checks on the compiled composite3, following the style of `cumulusIsAStyleOfItsOwn`. Add a helper `composite3Source(Map)` that takes `fragmentSource()` of program `composite3` from `BuiltinPackTest.compile`.

```java
@Test void shaftsReadTheirControls() throws Exception {
    String s = composite3Source(Map.of());
    assertTrue(s.contains("agUnderShafts"), "shafts read their controls");
    assertTrue(s.contains("shaftEdge("), "shaft edges can be softened");
}
@Test void crispShaftsKeepTheExactStretch() throws Exception {
    // the feather-free path still exists: source contains "feather <= 0.0" in shaftEdge and the 4-sample loop count "/ 4.0"
}
@Test void shaftSizeIsClampedToTheCell() throws Exception {
    assertTrue(composite3Source(Map.of()).contains("min(size * agUnderShafts.x, vec2(SHAFT_CELL))"));
}
```

- [ ] **Step 2: Run `./gradlew :core:test --tests '*UnderwaterStyles*'`.** Expected: FAIL.

- [ ] **Step 3: Implement.**
  - `shaftInCell`: `size = min(size * agUnderShafts.x, vec2(SHAFT_CELL))`. Keep the half-block snap. The `floor(... * ((SHAFT_CELL - size) * 2.0 + 0.999))` term already gives 0 when the size equals the cell. Divide `period` by `max(agUnderShafts.z, 0.05)`.
  - `shaftDepth`: `depth /= agWaterMood.z * agUnderShafts.y`.
  - `waterGlimmer` callers: `0.8` becomes `0.8 * agUnderShafts.w`. In `deferred.glsl` `waterLightAlongRay`, `glimmer *= agUnderShafts.w`.
  - Feather `f = agUnderLook.y * 0.5 * min(size.x, size.y)`, in blocks on the surface. `shaftEntering` returns `strength * shaftEdge(e, square, f)`. In `shaftsAlong`, grow the square by `f` on each side before computing `s0`/`s1`. Weight each sample by `shaftEdge` of its own entry point, which is `e0 + e * t`. Take 4 samples when `f <= 0`, exactly as now, and 8 otherwise. That is a compile-time loop bound of 8 with an early `break` at the sample count. The comments above `shaftInCell` and `shaftsAlong` must say that the edges are crisp in Glass and feathered by Underwater Style / Shaft Edges.

- [ ] **Step 4: Run `./gradlew :core:test --tests '*UnderwaterStyles*' --tests '*BuiltinPackTest*'`.** Expected: PASS.

- [ ] **Step 5: Commit** with the message "Let the underwater shafts' size, edges, reach, cycle and glimmer follow the underwater style (unit tests only)".

### Task 3: Motes (size, shape, trails)

**Files:**
- Modify: `$S/lib/underwater.glsl:198-264` (`underwaterMotes`)
- Test: `UnderwaterStylesTest`

**Interfaces:**
- Consumes: `agUnderMedium.w`, `agUnderLook.z`, `agUnderLook.w`.

- [ ] **Step 1: Write the failing test.** `motesReadTheirShapeAndSize`: the composite3 source contains `agUnderMedium.w` and `agUnderLook.z` inside `underwaterMotes`. Slice the source from `vec3 underwaterMotes(` to the next `\n}\n`.

- [ ] **Step 2: Run it.** Expected: FAIL.

- [ ] **Step 3: Implement.**
  - `extent *= agUnderMedium.w`.
  - The shape metric `float r = mix(max(d.x, d.y), length(d), agUnderLook.z)` replaces both `max(d.x, d.y)` reads (square and glow).
  - Trail: `m *= agUnderLook.w`. When `agUnderLook.w <= 0`, `back` must be 0. The existing `dot(m, m) > 1e-6` guard already does this, so state it in a comment.
  - Update the function's header comment: square or round by style, and the trail scales.

- [ ] **Step 4: Run `./gradlew :core:test --tests '*UnderwaterStyles*'`.** Expected: PASS.

- [ ] **Step 5: Commit** with the message "Let the underwater motes' size, shape and trail follow the underwater style (unit tests only)".

### Task 4: The water itself (absorption, haze, depth darkening, tint)

**Files:**
- Modify: `$S/program/composite3.glsl:51,74,75`
- Modify: `$S/lib/lighting.glsl:190-193` (`underwaterColor`)
- Test: `UnderwaterStylesTest`

**Interfaces:**
- Consumes: `agUnderMedium.xyz`, `agUnderTint`.

- [ ] **Step 1: Write the failing test.** `theWaterReadsItsMedium`: the composite3 source contains `agUnderMedium.x`, `agUnderMedium.y`, `agUnderMedium.z` and `agUnderTint`. The `gbuffers_water` fragment source (via `gbufferPrograms()`) also contains `agUnderTint`, through `underwaterColor`, so its underside matches the haze.

- [ ] **Step 2: Run it.** Expected: FAIL.

- [ ] **Step 3: Implement.**
  - Absorption: `exp(-d * vec3(0.07, 0.022, 0.018) * agWaterMood.x * agUnderMedium.x)` at composite3:74.
  - Haze: `* agUnderMedium.y` on `haze` at :50.
  - Depth darkening: `0.035 * agUnderMedium.z` at :51.
  - `underwaterColor`: `* agUnderTint` beside `agWaterColor`.
  - `sunInWater`: `* agUnderTint`.
  - Leave `composite.glsl`'s from-above absorption alone, because that view belongs to the surface style.

- [ ] **Step 4: Run `./gradlew :core:test --tests '*UnderwaterStyles*'`.** Expected: PASS.

- [ ] **Step 5: Commit** with the message "Let underwater absorption, haze, depth darkening and tint follow the underwater style (unit tests only)".

### Task 5: The surface seen from below (window clarity, mirror, rim softness)

**Files:**
- Modify: `$S/lib/underwater.glsl:277-319` (`surfaceFromBelow`)
- Test: `UnderwaterStylesTest`

**Interfaces:**
- Consumes: `agUnderWindow`.

- [ ] **Step 1: Write the failing test.** `theWindowReadsItsControls`: the `surfaceFromBelow` slice of the composite3 source contains `agUnderWindow.x`, `.y` and `.z`.

- [ ] **Step 2: Run it.** Expected: FAIL.

- [ ] **Step 3: Implement.**
  - Mirror: multiply `mirrored` by `agUnderWindow.y` after it is built.
  - Clarity: the softening `mix(world, haze * 2.0, 0.3)` becomes `mix(world, haze * 2.0, clamp(0.3 / agUnderWindow.x, 0.0, 0.9))`.
  - Rim: currently a total-internal-reflection direction returns `mirrored` at once. With `agUnderWindow.z > 0`, blend instead: `mix(mirrored, world, through * smoothstep(0.0, agUnderWindow.z * 0.35, cosOut))`. Inside total reflection, also bleed `world` in by `agUnderWindow.z * 0.25` from a `reflectedSky(normalize(v + up * 0.2), 1.0)` read, so the window's edge looks hazy rather than cut. With `z == 0` the function must take the current path unchanged. Keep the `dot(r, r) == 0.0` early return for that case.
  - Update the header comment.

- [ ] **Step 4: Run `./gradlew :core:test`, all of it.** Expected: PASS. Then run `./gradlew test` for the device tests (`CloudFrameTest`, `CloudMarchDeviceTest`), because the custom-uniform slots moved and the cloud march's frame block is filled from that pool. Expected: PASS, or "skipped" where there is no Vulkan device. Say which in the commit.

- [ ] **Step 5: Commit** with the message "Let the surface window seen from below follow the underwater style (unit tests only)".

### Task 6: Look at it, document it

**Files:**
- Modify: `CLAUDE.md` ("Frame structure" / layout line "Underwater look is in `lib/underwater.glsl`")
- Modify: `README.md` only if it lists the pack's options (check; keep it short)

- [ ] **Step 1: Take pictures on llvmpipe** (headless, 854x480, as for the other "seen on llvmpipe only" features), once per style:

```
./gradlew runClient -Dafterglow.screenshotAfter=12 -Dafterglow.screenshotName=uw-glass \
  -Dafterglow.screenshotCommand="time set noon;tp @s ~ 55 ~" -Dafterglow.screenshotPitch=-40 \
  -Dafterglow.screenshotOptions="UNDERWATER_STYLE=1"
```

Repeat with `uw-vivid` (`=2`), `uw-pillow` (`=0`), and `uw-glass-before` on the commit before Task 2. Pick a world spot in an ocean whose surface is about y 62. Expected: `uw-glass` and `uw-glass-before` match. Vivid and Pillow show the differences in the style table. If no game can be run here, skip this step and say so. Do not describe pictures that were not taken.

- [ ] **Step 2: Document.** In CLAUDE.md, add a short paragraph under "How things work": underwater styles resolve in `shaders.properties` to the `agUnder*` uniforms (the table lives there), all options are mood, and Glass at defaults is the old look. Add the honest status: "covered by unit tests only", or "seen on llvmpipe only" if Step 1 ran.

- [ ] **Step 3: Commit** with the message "Document the underwater styles and what is verified".
