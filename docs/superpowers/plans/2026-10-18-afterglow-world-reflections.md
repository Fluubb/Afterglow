# World-Space Reflections Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Water and rain puddles in the built-in pack reflect blocks around the player that are off the screen, from a
voxel copy of the world built in the shadow pass, with a Reflections option: Sky Only / Screen / World / Screen + World.

**Architecture:** All pack-side, in `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders`. The shadow
vertex program writes a camera-centred, world-aligned voxel volume (a material image, a 4x4x4 occupancy image, and a
per-face storage buffer of texture tile, tint and light). `composite` traces it with a 3D DDA where screen reflections
miss, samples the block atlas, lights the hit with the pack's own `shade()` and `applyFog()`.

**Tech Stack:** GLSL 120-style pack shaders with `#extension` image load/store as Complementary uses them; Iris/OptiFine
`shaders.properties` (`image.`, `bufferObject.`, `customTexture.`); JUnit 5 core tests (`BuiltinPackTest`) that load
and compile the pack through shaderc as the mod does on Vulkan.

**Spec:** `docs/superpowers/specs/2026-10-18-afterglow-world-reflections-design.md`

## Global Constraints

- Branch: keep working on `color-grading` (0a83bcd SSR rework and acb1b15 spec are on it). Check
  `git branch --show-current` before each commit: another session has switched branches under this working tree before.
- Reference implementation to read first: Complementary Reimagined r5.9.3 in `run/shaderpacks/ComplementaryReimagined_r5.9.3.zip`
  (`shaders/lib/voxelization/reflectionVoxelization.glsl`, `reflectionVoxelData.glsl`,
  `shaders/lib/materials/materialMethods/worldSpaceRef.glsl`, the `wsr_` lines of `shaders/shaders.properties`). Read
  with Python `zipfile`; never copy the zip into the repo.
- World reflections exist only when `REFLECTIONS >= 2`, `SHADOWS` is on, `IRIS_FEATURE_CUSTOM_IMAGES` is defined and the
  dimension is the overworld; otherwise World and Screen + World behave exactly as Screen, and no image, buffer or atlas
  is declared (so Sky Only and Screen cost what they cost now).
- Volume height 64; horizontal size = `WORLD_REFLECTION_RANGE` [64 96 128 192]; tracing never reaches further than
  `shadowDistance` from the player (the copy is only filled that far).
- Face buffer size = 16 bytes x (3·R·64·R + R·64 + 64·R + R·R): R=64 → 12779520, R=96 → 28655616, R=128 → 50855936,
  R=192 → 114229248 (the last two equal Complementary's).
- Profiles: POTATO and LOW `REFLECTIONS=0`; MEDIUM `REFLECTIONS=1 SCREEN_REFLECTION_STEPS=16`; HIGH `REFLECTIONS=3
  WORLD_REFLECTION_RANGE=96`; ULTRA `REFLECTIONS=3 WORLD_REFLECTION_RANGE=128`. Defaults in settings.glsl follow HIGH.
- Never place blocks in the test world from screenshot commands (they reach the save; the cleanup does not).
  `run4.sh`/`shot.sh` overwrite `run/config/afterglow.json`: back it up and restore after launches.
- Build with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`. Write files containing backslashes with the Write tool.
- Commit messages: the repo's style (one plain sentence of what changed and why), ending with the Co-Authored-By and
  Claude-Session lines.

## Review Focus

1. Turning or walking the camera: the voxel grid must stay locked to blocks (whole-block offsets from `cameraPosition`),
   so reflections do not crawl or shimmer — pinned by the spin shot in Task 4.
2. Player under an overhang or in a cave by water: misses must stay dark (sky light), and world hits lit by their stored
   sky light, not full sun — pinned by the overhang shot in Task 4.
3. Options on a machine without the image features (OpenGL backend, older GPU): the pack must compile with every
   `REFLECTIONS` value and declare nothing — pinned by `worldReflectionsNeedImagesShadowsAndTheOverworld` in Task 2.
4. Leaves, glass, torches and plants in the copy: leaves cut out per texel, glass and water not stored, small things
   (torches, flowers) not stored as full cubes — pinned by the shore/tree shot in Task 3.
5. Range larger than the shadow distance (Ultra range 128 with a 96 shadow distance set by hand): no hard edge where the
   filled part of the copy ends — pinned by the range-fade shot in Task 3.

---

### Task 1: Reflections options replace WATER_REFLECTIONS

**Files:**
- Modify: `shaders/lib/settings.glsl:20` (the `WATER_REFLECTIONS` line)
- Modify: `shaders/program/composite.glsl` (lines using `WATER_REFLECTIONS`: 40, 71, 212, 273)
- Modify: `shaders/shaders.properties` (`screen.WATER` at 128-131, `sliders=`, profiles 161-165)
- Modify: `shaders/lang/en_us.lang` (the `WATER_REFLECTIONS` entries at 124-127)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

(`shaders/` = `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/` throughout.)

**Interfaces:**
- Produces: macros `REFLECTIONS` (0 Sky Only, 1 Screen, 2 World, 3 Screen + World), `SCREEN_REFLECTION_STEPS` (16 40),
  `WORLD_REFLECTION_RANGE` (64 96 128 192); and `#define WORLD_REFLECTIONS` in settings.glsl when
  `REFLECTIONS >= 2 && defined SHADOWS && defined IRIS_FEATURE_CUSTOM_IMAGES && !defined NETHER && !defined END`
  (placed after the Nether/End `#undef SHADOWS`). Every later task tests `WORLD_REFLECTIONS`, never `REFLECTIONS >= 2`.

- [ ] **Step 1: Write the failing test** `theReflectionsOptionChoosesScreenWorldOrBoth` in BuiltinPackTest:
  `compile(Map.of("REFLECTIONS", v))` succeeds for v in 0..3 and `SCREEN_REFLECTION_STEPS` 16/40 and
  `WORLD_REFLECTION_RANGE` 64/96/128/192; `PackScreens.parse(properties()).profile("HIGH")` maps `REFLECTIONS` to `3`
  and `WORLD_REFLECTION_RANGE` to `96`; ULTRA to `3`/`128`; MEDIUM `REFLECTIONS` `1`; POTATO and LOW `0`; and no file
  under `shaders/` contains `WATER_REFLECTIONS`.
- [ ] **Step 2: Run it and see it fail:** `./gradlew :core:test --tests '*BuiltinPackTest*' --rerun` — FAIL (unknown option / old name present).
- [ ] **Step 3: Implement.** settings.glsl: `#define REFLECTIONS 3 // [0 1 2 3]`, `#define SCREEN_REFLECTION_STEPS 40 // [16 40]`,
  `#define WORLD_REFLECTION_RANGE 96 // [64 96 128 192]`, and the `WORLD_REFLECTIONS` define above. composite.glsl:
  `#if WATER_REFLECTIONS > 0` → `#if REFLECTIONS > 0`; `STEPS = SCREEN_REFLECTION_STEPS`. Water page: `REFLECTIONS
  SCREEN_REFLECTION_STEPS WORLD_REFLECTION_RANGE` in place of `WATER_REFLECTIONS`; range and steps added to `sliders=`;
  profiles per Global Constraints. Lang: "Reflections" with values Sky Only / Screen / World / Screen + World, comment
  "What water and puddles reflect. Screen shows what is on screen; World also shows blocks around you that are off it,
  and needs Shadows on."; "Screen Reflection Quality" (16 Fast, 40 Fine); "World Reflection Range" with comment "How far
  around you blocks are reflected, in blocks. Never further than the shadow distance." Until Task 3, values 2 and 3
  behave as 1 in composite.
- [ ] **Step 4: Run the whole core suite:** `./gradlew :core:test --rerun` — all pass (including
  `everyOptionAndPageHasANameAndADescription`, `everyQualityValueCompilesOnItsOwn`, `everyPresetCompiles`).
- [ ] **Step 5: Commit** ("Split the built-in pack's water reflections option into Reflections ... ").

### Task 2: The voxel copy, written by the shadow pass

**Files:**
- Create: `shaders/lib/voxels.glsl`
- Modify: `shaders/shadow.vsh`, `shaders/program/shadow.glsl` only if the vertex needs more varyings (it should not)
- Modify: `shaders/shaders.properties` (resource declarations next to `image.eased_img`)
- Modify: `shaders/lib/uniforms.glsl` (`cameraPositionFract` if absent: Afterglow provides `cameraPositionInt`/`cameraPositionFract` since slice 28)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: `WORLD_REFLECTIONS`, `WORLD_REFLECTION_RANGE` (Task 1).
- Produces (lib/voxels.glsl, everything inside `#ifdef WORLD_REFLECTIONS`):
  - `const ivec3 VOXEL_SIZE = ivec3(WORLD_REFLECTION_RANGE, 64, WORLD_REFLECTION_RANGE);`
  - `ivec3 voxelOf(vec3 playerPos)` — cell of a point given relative to the camera:
    `ivec3(floor(playerPos + cameraPositionFract)) + VOXEL_SIZE / 2` (whole-block aligned).
  - `bool inVolume(ivec3 cell)`
  - `int faceIndex(ivec3 cell, ivec3 normal)` — Complementary's unique-face index (shared faces between neighbours are one entry).
  - `struct VoxelFace { vec2 tileOrigin; vec2 tileSize; vec3 tint; vec2 light; };` with
    `uvec4 packFace(VoxelFace f)` / `VoxelFace unpackFace(uvec4 d)`: x = origin (2x16 unorm), y = size (2x16 unorm),
    z = `packUnorm4x8(vec4(tint, 0))`, w = light (2x16 unorm). tileSize 0 means "no record".
  - Resources: `voxel_img`/`voxel_sampler` 3D `r8ui` (material id + 1, 0 = empty), `voxel_lod_img`/`voxel_lod_sampler`
    3D `r8ui` at VOXEL_SIZE/4 (1 = something in the 4x4x4 block), storage buffer 0 `VoxelFaces { uvec4 faces[]; }`,
    `customTexture.blockAtlas = minecraft:textures/atlas/blocks.png` (sampler `blockAtlas`, read in Task 3).

- [ ] **Step 1: Write the failing test** `worldReflectionsNeedImagesShadowsAndTheOverworld`: with defaults (HIGH,
  `REFLECTIONS=3`) the compiled pack's `images().images()` include `voxel_img` (size R x 64 x R, R=96, `clear()` true)
  and `voxel_lod_img` (24 x 16 x 24, clear true), and it declares buffer object 0 of 28655616 bytes and custom texture
  `blockAtlas`; with `REFLECTIONS=1`, with `SHADOWS=false`, and in `minecraft:the_nether`, none of the three appear;
  with the image features off (as `easesWorldValuesWhereItsImagesAndTheShadowMapAllowIt` builds its macros) every
  `REFLECTIONS` value compiles with no warnings and no images or buffers. For `WORLD_REFLECTION_RANGE=128` the buffer
  is 50855936 bytes. (Find the CompiledPack accessors for buffer objects and custom textures next to `images()`.)
- [ ] **Step 2: Run it and see it fail.**
- [ ] **Step 3: Declare the resources** in shaders.properties under
  `#if defined IRIS_FEATURE_CUSTOM_IMAGES && defined SHADOWS && REFLECTIONS >= 2`, one `#if WORLD_REFLECTION_RANGE == N`
  block per range for the image sizes and `bufferObject.0` (sizes in Global Constraints). Nether/End: the shadow
  program is off there, so add nothing per dimension unless the test shows the resources still declared.
- [ ] **Step 4: Write `lib/voxels.glsl`** with the Interfaces above, and in `shadow.vsh` (when `WORLD_REFLECTIONS`):
  `void storeVoxel()` called from `main`, for `renderStage` terrain solid / cutout / cutout-mipped only. Cell from the
  block centre (`gl_Vertex.xyz + at_midBlock.xyz / 64.0` through the model-view and `shadowModelViewInverse`, as
  Complementary). Store only faces lying on the cell's boundary along their normal
  (`abs(dot(at_midBlock.xyz / 64.0, normal)) > 0.45`, normal rounded to an axis in world space) and only material ids
  0 (unmarked solid), 3 (light), 4 (leaves), 6 (metal), 8 (faint light); never 1, 2, 5, 7. Write the material image
  (`id + 1`), the occupancy image at `cell / 4`, and the face record: tile origin = `mc_midTexCoord - abs(texcoord -
  mc_midTexCoord)`, tile size = `2 * abs(texcoord - mc_midTexCoord)`, tint = `gl_Color.rgb`, light = lightmap as
  `lib/opaque.glsl` computes `lmcoord`.
- [ ] **Step 5: Run the core suite:** all pass.
- [ ] **Step 6: Check the copy in game** with a temporary debug branch in composite (not committed): on water with
  `WORLD_REFLECTIONS`, paint `vec3(texelFetch(voxel_sampler, voxelOf(playerPos of the pixel's ground, depthtex1)) != 0)`
  or similar, and shoot `s3b.sh wr1 noon down` (Global Constraints on the config file). Expected: lit cells under the
  lake floor and shore, nothing in open water or air. If `at_midBlock`, `mc_midTexCoord`, `renderStage` or the lightmap
  are missing in the shadow pass on Afterglow (cells empty or misplaced), stop and report: that is mod-side work.
- [ ] **Step 7: Commit** ("Build a voxel copy of the blocks around the player in the built-in pack's shadow pass ...").

### Task 3: Trace the copy for reflections

**Files:**
- Create: `shaders/lib/worldtrace.glsl`
- Modify: `shaders/program/composite.glsl` (water reflection block ~273, puddle block ~212)
- Modify: `shaders/README` or the repo `README.md` section on the built-in pack, if it lists reflection behaviour
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: everything Task 2 produces; `shade(vec3 albedo, vec3 viewPos, vec3 normal, vec2 light, float sss, float emission)`
  (lib/lighting.glsl), `applyFog(vec3 color, vec3 viewPos)` (lib/fog.glsl), `reflectedSky(vec3 dir, float skyLight)`
  (lib/reflect.glsl), `screenReflection(vec3 viewPos, vec3 dir)` (composite).
- Produces: `vec4 worldReflection(vec3 viewPos, vec3 viewDir)` in lib/worldtrace.glsl — rgb in the same space as
  `colortex0` at composite (lit and fogged), a = how much of it shows (0 on a miss).

- [ ] **Step 1: Write the failing test** `screenAndWorldReflectionsCompileTogether`: composite's fragment source with
  defaults contains `worldReflection(` and with `REFLECTIONS=1` does not (find composite among
  `compiled.compositePrograms()` or the accessor `hasCompositesBloomAndFinal` uses).
- [ ] **Step 2: Run it and see it fail.**
- [ ] **Step 3: Write `worldReflection`.** Start in player space at `mat3(gbufferModelViewInverse) * viewPos` nudged
  0.05 along the direction; 3D DDA (Amanatides–Woo) over cells; before stepping into a 4x4x4 block whose
  `voxel_lod_sampler` texel is 0, jump to its far side; stop past `min(VOXEL_SIZE.x / 2, shadowDistance)` horizontally,
  outside the volume vertically, or after 256 cell steps. On a non-empty cell: the face crossed is the step axis with
  the sign opposite the ray; `unpackFace`; skip when `tileSize` is 0; atlas coordinate = tileOrigin + tileSize ×
  position on the face (u along the face's horizontal axis, v downward, matching how the atlas tile is drawn — check
  against one grass block side in game); `texture2DLod(blockAtlas, uv, lod)` with lod from distance as Complementary's
  `getShadedReflection`; alpha < 0.1 → continue (leaves); albedo `pow(rgb * tint, 2.2)`; emission 1.0 for material 3,
  0.4 for 8, else 0; colour = `applyFog(shade(albedo, hitView, faceNormalView, light, material == 4 ? 0.5 : 0.0, emission), hitView)`
  where `hitView` is the hit in view space. Multiply `a` by a simple AO (0.7 + 0.3 × share of the two in-plane
  neighbours of the empty cell in front of the face that are empty) applied to the colour, and set `a` by the range
  fade: `smoothstep(0.0, 16.0, reach - horizontal distance of the hit from the camera)` with `reach` the stop distance above.
- [ ] **Step 4: Use it in composite.** Water and puddles, `REFLECTIONS` 2 with `WORLD_REFLECTIONS`: `hit = worldReflection(...)`
  instead of `screenReflection(...)`; 3 with `WORLD_REFLECTIONS`: `s = screenReflection(...)`; if `s.a < 1`,
  `w = worldReflection(...)`, `hit = vec4(s.rgb * s.a + w.rgb * w.a * (1 - s.a), s.a + w.a * (1 - s.a))` with rgb then
  divided by the combined alpha (guard 0); without `WORLD_REFLECTIONS` both behave as 1. The existing blend with
  `reflectedSky` stays as it is.
- [ ] **Step 5: Run the core suite:** all pass.
- [ ] **Step 6: Look at it.** With the config backed up, shoot with the `s3b.sh` views `noon graze down shore` and the
  views of the user's screenshots this session (`tp @s -60 66 -94 160 6`, `-55.5 65 -88.5 120 35`, `-55.5 66 -88.5 190 2`;
  positions do not always take, so compare only shots from the same launch) at `REFLECTIONS` 1, 2 and 3 via
  `EXTRA='"builtinOptions": {...}'`. Expected: in 2 and 3 the hills cut off by the screen's edges and the cliff above
  the view are reflected with their textures; 3 shows no line where screen hits end; no smears; the far edge of the
  copy fades. If the tops of the lake's hills are cut off in the reflection, raise the volume height from 64 to 96
  (images, buffer sizes and the test) and say so. Also shoot once with `"WORLD_REFLECTION_RANGE": "128", "shadowDistance": "96.0"` (Review Focus 5) and a
  shore view with trees and flowers (Review Focus 4). If the atlas cannot be read in composite (black or flat hits),
  stop and report (spec: no flat-colour fallback).
- [ ] **Step 7: Commit** ("Reflect the blocks around the player off the screen in the built-in pack's water ...").

### Task 4: Conditions, cost and report

**Files:**
- Modify: as fixes require (expected small: lib/worldtrace.glsl)
- Create: `.superpowers/sdd/world-reflections-report.md` (git-ignored ledger, as earlier slices)

- [ ] **Step 1: Conditions.** Shots at `REFLECTIONS=3` for: dusk (`time set 12300`), night (`time set 18000`) by the
  glowstone (Review: block light in reflections), rain (`weather rain`, cleanup `weather clear`: puddles), under the
  floating platform (Review Focus 2), and a turning shot with `-Dafterglow.testSpin=0.3` (Review Focus 1; compare two
  frames a second apart for crawling). With Sodium and Lithium in `run/mods` (the user's setup), check a cliff face
  reflected by the lake: the S2.3 shadow cull (`SurfaceCull`/`SurfaceHeights`) skips sections below the surface in the
  shadow pass, so blocks may be missing from the copy; report it if so. Fix what is wrong; one commit per fix.
- [ ] **Step 2: Cost.** With nothing else using the GPU (ask the user if unsure), 1920x1080 (`overrideWidth/Height`
  in `run/options.txt`, reset to 0 after), High, `-Dafterglow.frameTimes=true`, back to back: `REFLECTIONS=1` then `3`
  then `0`, each twice; record GPU frame, shadow and composite pass times (the `GPU pass times` log lines, second window).
  Criterion: 3 adds ≤ 0.8 ms GPU frame over 1; 0 and 1 unchanged from before this branch within noise (compare with
  one run of the commit before Task 1). Do not tune to pass; report.
- [ ] **Step 3: Core suite and build:** `./gradlew build` passes.
- [ ] **Step 4: Report** in the ledger and to the user: what was done, the numbers against the criterion, pictures
  (paths), anything that needs mod-side work, and what is left for the user to see in motion.
- [ ] **Step 5: Commit** any last fixes; merging is the user's call.
