# Clouds C4: Cumulus Polish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fix five faults in the built-in pack's Cumulus clouds (`CLOUDS 4`): the harsh top, tiling, slicing, the
lack of crispness up close, and parting round terrain that jitters. Then add low cloud that lies on mountain slopes.

**Architecture:**
- **Engine:** gains Iris-style compute programs attached to a full-screen pass (`deferred1_a.csh` runs just before
  `deferred1`). They are dispatched at a fraction of the screen (`workGroupsRender`), with the depth buffers sampled.
- **Low-res march:** Cumulus is marched in `deferred1_a` into a low-resolution image.
- **History:** `deferred1_b` reprojects it into a history image that is never cleared, clamps it, and blends it in.
- **Upsample:** `deferred1` then lays the history over the scene with a depth-aware upsample, instead of marching per
  pixel.
- **Shape and light** change in `lib/clouds/cumulus.glsl` and `march.glsl`.
- **Ground map:** gains a held, dilated and blurred copy, built in extra `shadowcomp` passes.
- **Mountain clouds** are a second, short march in `deferred1_a`, over the stretch of each ray just before it meets
  terrain.

**Tech Stack:** Java 25 `core` (pack loading and compiling) and the Fabric mod (`PassRunner`, Vulkan dispatch); GLSL
pack shaders compiled by `PackCompiler` (shaderc); JUnit 5; in-game checks with `.superpowers/sdd/cl.sh` and
`gh.sh`, cost with `clm.sh`, burst captures with `burst.ps1`.

**Spec:** `docs/superpowers/specs/2026-10-22-afterglow-clouds-c4-polish-design.md` (commit 05a24f4). The reference
photos are in `docs/superpowers/specs/c4-refs/`. Parents: the C1 and C3 cloud designs. The C3 plan
(`2026-10-22-afterglow-clouds-c3-cumulus.md`) shows the test style.

## Global Constraints

- Branch `clouds-c4` (off `main` d369d22).
- Vulkan through Afterglow only. Every option value must compile with shadows off, without images, and in the Nether
  and the End (no clouds there).
- Mood options reach shaders only as `ag*` uniforms, never as macros.
- Every option and page has a name and a description in `lang/en_us.lang`.
- `BuiltinPackTest` must load with zero warnings, and every preset and every quality value must compile.
  `highIsTheDefault` must hold.
- Blocky stays the default style, at full resolution, with no history.
- **Budget:** Cumulus at Medium Cloud Quality, Cumulus Distance 4000, with wrapping and Mountain Clouds on, at the
  default Cloud Resolution, must cost ≤ 1.0 ms of GPU time at 1080p over no clouds.
  - If it is over, give way in this order: fewer billow octaves on Medium; then mountain clouds only within the
    ground map; then a Quarter default.
  - Measure after each task, back to back with `clm.sh`, never while another game or GPU-heavy app runs.
- **Shadows off:** Cumulus uses the 2D fallback as today: full resolution, no history, no ground map, no mountain
  clouds. It gets only the dither and slice fixes.
- **Anti-goals:**
  - the parents' (flat clouds, banding when turning, light that doesn't follow the sun, sparkle, hard edges, purple
    dusk);
  - ghost trails;
  - halos at terrain silhouettes;
  - mountain cloud floating as a sheet over plains or sea.
- **Shared checkout:** other Claude sessions use this checkout and `run/`.
  - Before any Gradle run or game launch, message every session `ListAgents` shows and wait for "go". Send "done"
    afterwards.
  - Kill only `KnotClient|fabric.dli`.
  - `run4.sh` rewrites `run/config/afterglow.json`: back it up and restore it.
  - Stage only your own hunks in shared files.
- Pack path: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders` (below: `shaders/`).
- JDK: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`.
- Pack tests: `./gradlew :core:test --tests '*BuiltinPack*' --rerun`. Full suite: `./gradlew :core:test --rerun`.
  Mod build: `./gradlew build -x test`.

## Decisions this plan makes beyond the spec

- **Options:**
  - Reload: `CLOUD_RESOLUTION 2 // [1 2 3]`, where 1 = Quarter, 2 = Half and 3 = Full. Full still keeps a history
    (one sample per pixel, jittered over frames).
  - Mood: `MOUNTAIN_CLOUDS 1.0 // [0.0 0.5 1.0 1.5 2.0]` as `uniform.float.agMountainClouds=MOUNTAIN_CLOUDS`.
  - Both go on the Cumulus page after `CLOUD_WRAP`.
- **`CLOUD_LOWRES`** is defined in `lib/settings.glsl` exactly when `CUMULUS_NOISE_3D` is
  (`IRIS_FEATURE_CUSTOM_IMAGES && SHADOWS && CLOUDS == 4`). Everything in Tasks 2 and 7 sits under it.
  `CLOUD_SCALE` is 0.25, 0.5 or 1.0 by `CLOUD_RESOLUTION`.
- **Images** (relative ones are scaled by `CLOUD_SCALE`; none are cleared):

  | Image | Format | Holds |
  |---|---|---|
  | `cloud_raw_img` | rgba16f | this frame's march: premultiplied rgb, alpha |
  | `cloud_rawd_img` | r32f | weighted cloud distance in blocks (1e6 where alpha is 0) |
  | `cloud_hist0_img`, `cloud_hist1_img` | rgba16f | history, ping-ponged by `frameCounter & 1` |
  | `cloud_histd0_img`, `cloud_histd1_img` | r32f | history distance, ping-ponged the same way |
  | `cloud_state_img` | rgba16f, 1×1 | r: mountain-cloud strength, eased; g, b, a free |
  | `cloud_held_img` | rg16f, 128² | r: held ground height − 64; g: column stamp (as in `eased.glsl`) |
  | `cloud_smooth_img` | r16f, 128² | the dilated and blurred ground height − 64 |
  | `cloud_tmp_img` | r16f, 128² | scratch for the separable passes |

- **Sub-pixel jitter:** each low-res texel marches one full-res pixel inside its footprint per frame. The pixel comes
  from a 2×2 Bayer order at Half, 4×4 at Quarter, and a 2×2 offset of ±0.25 px at Full. The march's far end is the
  *farthest* scene distance in the footprint (it reads all 4 or 16 depth texels).
- **History blend:** `mix(clampedHistory, current, w)`.
  - `w` is 0.12 at Full and Half, and 0.07 at Quarter.
  - Clamp to the min/max box of the 3×3 raw neighbourhood (rgba).
  - Reset (`w = 1`) when the reprojected uv is off-screen or `distance(cameraPosition, previousCameraPosition) > 32`.
- **Blue noise:** the noise script writes a 64² void-and-cluster blue-noise tile, repeated 4×4, into
  `cloud_noise.png`'s A channel (today white noise). Check first that nothing reads `noisetex.a`. If something does,
  write a new 64² texture instead.
- **Noise volume:** 129³ RGBA8, 8 billow cells per 128-texel tile. Billows repeat every 768 blocks × Cumulus Size.
- **Region variation:** `cumulusField`'s `n.b` gives an angle about Y and an offset into the volume per region. The
  volume is read at both neighbouring region values, with a smooth blend between them.
- **Mountain-cloud biomes:** strength 1 for `BIOME_JAGGED_PEAKS`, `FROZEN_PEAKS`, `STONY_PEAKS`, `SNOWY_SLOPES`,
  `GROVE`, `MEADOW`, `CHERRY_GROVE`, `WINDSWEPT_HILLS`, `WINDSWEPT_GRAVELLY_HILLS`, `WINDSWEPT_FOREST`, `TAIGA`,
  `SNOWY_TAIGA`, `OLD_GROWTH_PINE_TAIGA` and `OLD_GROWTH_SPRUCE_TAIGA`. 0.4 for `JUNGLE`, `SPARSE_JUNGLE` and
  `BAMBOO_JUNGLE`. 0 for everything else. Each macro is guarded with `#ifdef`, because a version may lack one.
  - The target is `strength × (1 − rainStrength)`, eased in `cloud_state_img.r` by `shadowcomp2`'s thread (0,0) with
    a 6-second time constant (`frameTime`).

## Review Focus

1. **The first frame after a load, resize or teleport.** History is zeros or stale: it may show one frame of no
   cloud, but no smear and no garbage. Pinned by the teleport and `resize.ps1` checks in Task 2.
2. **The player's hand and fast nearby terrain** in front of clouds: no cloud ghost trailing round them. Pinned by
   the turn and strafe burst checks in Task 2.
3. **The eye inside a tower or above the layer:** the low-res path must still fly through, including the reset when
   the camera moves fast. Pinned by the `inside`, `incloud` and `above` views in Task 2.
4. **Render Scale below 1 with TAAU:** the relative images follow the level's size, not the window's. Cloud texels
   must line up with `depthtex0`. Pinned by the Render Scale 0.5 check in Task 2 and `cloudImagesFollowTheLevelSize`
   in Task 1.
5. **Window seams in the ground maps:** the dilate and blur must not smear columns from the far side of the window
   into the near side. Pinned by `cl.sh peak` at the edge of the window in Task 6.

---

### Task 1: Compute programs attached to a full-screen pass

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPackLoader.java`, `ShaderPack.java`, `PackCompiler.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`
- Test: `core/src/test/java/dev/afterglow/core/ComputeCompileTest.java`, `PackCompilerTest.java`, `ImageSizeTest.java`

**Interfaces:**
- Produces:
  - `ShaderPack.passComputePrograms()`: `Map<String, List<ComputeSource>>`, keyed by fragment pass name (`deferred`,
    `deferred1`, … `composite99`). Each list holds that pass's `<pass>_a.csh` … `<pass>_z.csh` in letter order.
    Discovered only where custom images are available; otherwise the same warning as `readCompute`. Disabled by
    `program.<name>.enabled`.
  - `PackCompiler.CompiledPack.passComputePrograms()`: `Map<String, List<ComputeProgram>>`, compiled with
    `compileCompute`.
  - In `PassRunner.runStage`: before a pass's fragment draw, its compute programs are dispatched in order.
    - Dispatch uses `ComputeDispatch`, with `workGroupsRender` relative to the level size.
    - Each program gets a timer label equal to its name.
    - `computeTexture` resolves `depthtex0`, `depthtex1` and `depthtex2` to the same views the fragment passes
      sample.
    - The images written by one program are visible to the next program and to the fragment pass, which needs a
      barrier.

- [ ] **Step 1: Write the failing tests**

```java
@Test
void computeProgramsRunBeforeTheirPass() throws Exception {
    // A pack with deferred1.fsh, deferred1_a.csh and deferred1_b.csh, plus an image.
    PackCompiler.CompiledPack pack = compileTestPack(Map.of(
        "shaders/deferred1_a.csh", "#version 430\nlayout(local_size_x=8,local_size_y=8) in;\nconst vec2 workGroupsRender = vec2(0.5, 0.5);\nvoid main(){}\n",
        "shaders/deferred1_b.csh", "#version 430\nlayout(local_size_x=8,local_size_y=8) in;\nvoid main(){}\n"));
    assertEquals(List.of("deferred1_a", "deferred1_b"),
        pack.passComputePrograms().get("deferred1").stream().map(PackCompiler.ComputeProgram::name).toList());
    assertEquals(0.5f, pack.passComputePrograms().get("deferred1").get(0).dispatch().renderX());
}

@Test
void passComputeProgramsCanReadTheDepth() throws Exception {
    // deferred1_a.csh samples depthtex0: compiles, and the sampler is listed.
    assertTrue(compileTestPack(Map.of("shaders/deferred1_a.csh", DEPTH_READER)).passComputePrograms()
        .get("deferred1").get(0).samplers().contains("depthtex0"));
}

@Test
void passComputeProgramsNeedImages() throws Exception {
    // With custom images off: no programs, one warning naming deferred1_a.
}
```

Put them in `ComputeCompileTest`, using its existing helper for building a pack in memory (add one if it lacks one).
Add `cloudImagesFollowTheLevelSize` to `ImageSizeTest`: a relative image with scale 0.5, at a level size of
1280×720, is 640×360.

- [ ] **Step 2: Run them and see them fail.** Run `./gradlew :core:test --tests '*ComputeCompile*' --tests '*ImageSize*' --rerun`.
  Expected: FAIL (no `passComputePrograms`). `cloudImagesFollowTheLevelSize` may already pass. If so, note which size
  relative images use (level or window) in the ledger.
- [ ] **Step 3: Implement** loading, compiling and the `PassRunner` dispatch. Follow the `begin` and `shadowcomp`
  code paths. Use the same `ComputePrograms` class, one instance per pass.
- [ ] **Step 4: Run** the core suite and `./gradlew build -x test`. Expected: 0 failures, and the build succeeds.
- [ ] **Step 5: Commit** with the message "Run a pack's compute programs attached to a deferred or composite pass
  just before it, as Iris does".

### Task 2: Cumulus at low resolution with history

**Files:**
- Create: `shaders/deferred1_a.csh` (march), `shaders/deferred1_b.csh` (history),
  `shaders/lib/clouds/temporal.glsl`
- Modify:
  - `shaders/lib/clouds.glsl`: `cloudsTo` under `CLOUD_LOWRES`
  - `shaders/program/deferred1.glsl`
  - `shaders/shaders.properties`: the images, the program switches (off unless `CLOUD_LOWRES`, and off in
    `world-1` and `world1`), and the option
  - `shaders/lib/settings.glsl`, `shaders/lang/en_us.lang`
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes: Task 1's `passComputePrograms`; `marchClouds(viewDir, dir, span, sceneDistance)` from `march.glsl`
  (unchanged signature); `cumulusLayerTop()`, `CUMULUS_FAR`.
- Produces, in `temporal.glsl`:
  - `ivec2 cloudJitterPixel(ivec2 lowTexel)`: the full-res pixel this texel marches this frame.
  - `vec2 cloudPreviousUv(vec3 worldPos)`: the screen uv a world point had last frame.
  - `vec4 cloudsUpsampled(vec2 uv, float sceneDistance)`: premultiplied rgb plus alpha, for `deferred1`.
    - It takes 4 bilinear taps of the current history. A tap whose history distance exceeds
      `sceneDistance + 2.0` gets weight 0.
    - If every tap is rejected, it returns `vec4(0)`.
  - `int cloudHistoryIndex()`: `frameCounter & 1`. `deferred1_b` writes this index; `deferred1` reads it.

- [ ] **Step 1: Write the failing tests**

```java
@Test
void cumulusIsMarchedAtLowResolutionWhereImagesAllowIt() throws Exception {
    PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
    assertEquals(List.of("deferred1_a", "deferred1_b"),
        pack.passComputePrograms().get("deferred1").stream().map(PackCompiler.ComputeProgram::name).toList());
    String deferred1 = deferred1Source(Map.of("CLOUDS", "4"));
    assertTrue(deferred1.contains("cloudsUpsampled("), "deferred1 lays the history over the scene");
    assertFalse(deferred1.contains("marchClouds("), "and no longer marches per pixel");
    assertTrue(pack.images().images().stream().filter(i -> i.name().startsWith("cloud_hist"))
        .allMatch(i -> !i.clear() && i.relative()), "history is kept and follows the screen");
}

@Test
void blockyAndTheFallbackStillMarchPerPixel() throws Exception {
    assertTrue(deferred1Source(Map.of()).contains("marchClouds("), "Blocky");
    assertTrue(deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("marchClouds("), "no shadows");
    assertNull(compile(Map.of()).passComputePrograms().get("deferred1"), "Blocky has no cloud passes");
}

@Test
void everyCloudResolutionCompiles() throws Exception {
    for (String r : List.of("1", "2", "3")) {
        compile(Map.of("CLOUDS", "4", "CLOUD_RESOLUTION", r));
    }
}
```

Add `CLOUD_RESOLUTION` to `theCloudsHaveAPageOfTheirOwn`. Assert it is not mood.

- [ ] **Step 2: Run them and see them fail** (pack tests).
- [ ] **Step 3: Implement** using the decided images, jitter and blend.
  - `deferred1_a`: `workGroupsRender = vec2(CLOUD_SCALE)`, local size 8×8. It writes `cloud_raw_img` and
    `cloud_rawd_img`.
  - `deferred1_b`: same dispatch. It reads the raw images (3×3 neighbourhood) and the previous history
    (`cloudHistoryIndex() ^ 1`, sampled bilinearly at `cloudPreviousUv`). It writes the current history.
  - In `cloudsTo`, keep the Cumulus `marchClouds` call for `!CLOUD_LOWRES`.
  - `deferred1` keeps the blend `scene * (1 - a) + rgb`.
  - Check `SamplerBudgetTest` still passes. `deferred1` gains two samplers.
- [ ] **Step 4: Run** the pack tests, the full suite and the mod build. Expected: 0 failures.
- [ ] **Step 5: Look at it.** With a game turn, use the `noon`, `set`, `inside`, `incloud`, `above` and `peak` views
  at Cloud Resolution 1, 2 and 3, and Render Scale 1.0 and 0.5.
  - **Turning and strafing:** run `burst.ps1` (10 frames) while turning at 90° a second, and while strafing past
    a tree against cloud. There should be no ghost trails, and no halos round leaves or the hand.
  - **Teleport:** `/tp` 500 blocks. The clouds should come back within a few frames, with no smear.
  - **Resize:** `resize.ps1 1280 720` and back. The clouds should come back.
- [ ] **Step 6: Measure** Cumulus Medium at each resolution against no clouds (`clm.sh`). Record the results in
  `.superpowers/sdd/c4-report.md`.
- [ ] **Step 7: Commit** with the message "March the built-in pack's Cumulus clouds at lower resolution and build them
  up over frames".

### Task 3: Steps that don't slice

**Files:**
- Modify: `tools/cloud-noise/make_cloud_noise.py`, `shaders/textures/cloud_noise.png` (regenerated)
- Modify: `shaders/lib/clouds/march.glsl`, `shaders/lib/clouds/cumulus.glsl` (the 2D fallback)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Produces, in `march.glsl`:
  - `float cloudDither()` (same name). It reads `texelFetch(noisetex, ivec2(gl_FragCoord.xy) & 63, 0).a` plus
    `frameCounter × 0.618034`, fract. Compute programs pass their pixel in: add an overload
    `float cloudDither(ivec2 pixel)`, which the fragment version calls.
  - Adaptive stepping inside `marchClouds`:
    - In empty space, the march steps at 3× the planned spacing, reading `CLOUD_DENSITY(p, 0.0, coarse)`.
    - On the first non-zero read, it backs up one coarse step and continues at the planned spacing.
    - After 4 empty fine reads in a row, it returns to coarse.
- The 2D fallback blends its slices with `fz * fz * (3.0 - 2.0 * fz)`, in both `cumulusNoise2D` and the fallback
  `cumulusBase`.

- [ ] **Step 1: Write the failing test**

```java
@Test
void theMarchSkipsEmptyAirAndDithersWithBlueNoise() throws Exception {
    String cumulus = deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false"));
    assertTrue(cumulus.contains("float cloudDither(ivec2 pixel)"));
    assertTrue(cumulus.contains("fz * fz * (3.0 - 2.0 * fz)"), "slices blend smoothly");
}
```

  Also add a Python check that runs with the script: the A channel's 64² tile has a low-frequency power below that
  of white noise, and the tile repeats every 64 texels.

- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.** First, `grep` for `noisetex` reads of `.a` or `.rgba`, and record the finding in the
  ledger. Regenerate the PNG with `python -I tools/cloud-noise/make_cloud_noise.py`.
- [ ] **Step 4: Run** the pack tests and the full suite. Expected: 0 failures.
- [ ] **Step 5: Look at it** with Cloud Quality Low, Render Scale 0.5, turning at 90° a second, with shadows on and
  off. There should be no slices. Measure Medium again; adaptive steps should cost less.
- [ ] **Step 6: Commit** with the message "Step the built-in pack's cloud march through empty air and dither it with
  blue noise, so low settings don't slice".
- [ ] **Step 7: Ask the user** to check Tasks 2 and 3 in the game. Specifically: ghosting while turning, flying
  through a tower, a teleport, and Low quality. Their check gates Task 4.

### Task 4: Rounded tops and no tiling

**Files:**
- Modify: `shaders/lib/clouds/cumulus.glsl`, `shaders/shadowcomp1.csh`, `shaders/shaders.properties` (volume 129³)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Produces, in `cumulus.glsl`:
  - `float cumulusTop(float towers, vec2 xz)`. It gains `xz` and returns the top ×(1 ± 0.15) from a mid-scale noise
    (`noisetex.g` at `xz / (1500 × size)`). Update all callers.
    - `cumulusLayerTop()` multiplies its value by 1.15 so it still bounds the march.
  - In `cumulusDensity`: `density *= 1.0 - smoothstep(0.8, 1.0, h)`, on top of the dome.
  - `vec3 cumulusRegionRead(vec3 c, vec2 xz)`: the volume coordinate, rotated about Y and offset by the region value
    at `xz`. It blends two reads across region borders.
    - The region value is `cumulusField`'s `n.b`, quantised to 8 levels; `fract` gives the blend.
    - `cumulusBase` and `cumulusNoise` go through it. The 2D fallback takes the same rotation.
  - The volume: 129³, 8 cells per 128-texel tile. `cumulusVolumeAt(c) = (0.5 + fract(c / 8.0) * 128.0) / 129.0`.
    `shadowcomp1` bakes it with `workGroups = ivec3(33, 33, 33)` at local size 4³.

- [ ] **Step 1: Write the failing test**

```java
@Test
void cumulusTopsFadeAndTheVolumeIsLarger() throws Exception {
    String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
    assertTrue(cumulus.contains("1.0 - smoothstep(0.8, 1.0, h)"), "tops fade out");
    assertTrue(cumulus.contains("cumulusRegionRead("), "reads vary by region");
    assertTrue(compile(Map.of("CLOUDS", "4")).images().images().stream()
        .anyMatch(i -> i.name().equals("cloud_noise_img") && i.width() == 129 && i.depth() == 129));
}
```

- [ ] **Step 2: Run it and see it fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the pack tests and the full suite.
- [ ] **Step 5: Look at it.**
  - Tower Height 2.0 and Thickness 2.0, side views: no flat cut.
  - Fly to Y 300 and look over 2000+ blocks: no repeating pattern.
  - Region borders: no visible seam, and no doubled shapes where two reads blend.
- [ ] **Step 6: Commit** with the message "Round off the built-in pack's Cumulus tops and stop their noise repeating".

### Task 5: Billows on billows, crisp near edges, lobe shading

**Files:**
- Modify: `shaders/lib/clouds/cumulus.glsl`, `shaders/lib/clouds/march.glsl`, `shaders/lib/clouds.glsl`
  (`CLOUD_STYLE_SIGMA` for Cumulus)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Produces:
  - `const int CUMULUS_BILLOW_OCTAVES`: 0 at Low, 2 at Medium, 3 at High and Ultra.
  - In `cumulusDensity`:
    - Before the wear, add `bumps = Σ (1 − worley_k) × 0.5^k × edge`. `worley_k` comes from the volume's g, b and a
      channels; `edge = 1 − density`, so only edges grow. Each octave fades to its mean by `stepSize`, as the wear
      does.
    - The wear is scaled to 0.5 of today's, and weighted toward the bases and toward the sun
      (`dot(dir, toSun)` is not available here; use height only, and leave sun weighting to the light).
  - Puff dome flattened: puffs reach full width by h = 0.15 and are about 1.6× as wide as they are deep.
  - `spread = mix(0.03, 0.1 + 0.12 * fade, smoothstep(2.0, 16.0, stepSize))`, so it is sharp near.
  - `cloudHaze` amount × `smoothstep(150.0, 600.0, d)` for Cumulus. This goes in `march.glsl` under a new hook,
    `CLOUD_NEAR_CLEAR`.
  - `cloudDepthToSun`: reads 0 and 1 pass `CLOUD_DETAIL` instead of 0.0 when `CLOUD_QUALITY >= 2`.
  - Cumulus `CLOUD_STYLE_SIGMA` 0.2 → 0.3. This is a start; tune it.

- [ ] **Step 1: Write the failing test**

```java
@Test
void cumulusEdgesGrowBillowsAndSharpenNearby() throws Exception {
    String cumulus = deferred1Source(Map.of("CLOUDS", "4"));
    assertTrue(cumulus.contains("CUMULUS_BILLOW_OCTAVES"));
    assertTrue(cumulus.contains("CLOUD_NEAR_CLEAR"));
    for (String q : List.of("1", "2", "3", "4")) compile(Map.of("CLOUDS", "4", "CLOUD_QUALITY", q));
}
```

- [ ] **Step 2: Run it and see it fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the pack tests and the full suite.
- [ ] **Step 5: Look at it** next to `c4-refs/towering-cumulus-nz.jpg` and `fair-weather-puffs.jpg`, in `noon`,
  `set` and `glow2`.
  - Near clouds should be crisp, lobed and well shaded. Far clouds should stay soft.
  - Turning at 90° a second: no sparkle on the sharp edges.
  - Tune the octave scales, sigma and spread.
- [ ] **Step 6: Measure** Medium. Over budget means applying the first give-way: Medium drops to 1 octave.
- [ ] **Step 7: Commit** with the message "Grow billows on the built-in pack's Cumulus edges, sharpen the near ones and
  shade lobe by lobe".

### Task 6: A ground map that holds still and is smooth

**Files:**
- Create: `shaders/shadowcomp3.csh` (hold), `shaders/shadowcomp4.csh` (dilate x), `shaders/shadowcomp5.csh`
  (dilate y), `shaders/shadowcomp6.csh` (blur x), `shaders/shadowcomp7.csh` (blur y, into `cloud_smooth_img`)
- Modify: `shaders/lib/clouds/ground.glsl`, `shaders/shaders.properties` (images, switches), `shaders/shadowcomp2.csh`
  (unchanged scatter; thread (0,0) also eases `cloud_state_img`, ready for Task 7)
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes: `cloud_ground_img` (this frame's scatter, as today).
- Produces:
  - **Hold** (`shadowcomp3`): per texel, the column comes from `cloudGroundTexel` and the window centre.
    - If the stamp differs, reset to the new value.
    - Else, if the new value is above the held one, take it at once.
    - Else fall at 1 − exp(−frameTime / 3 s).
    - If nothing is seen, the texel decays toward −1e4 at the same rate. Use −200 as the floor value in r16f.
  - **Dilate:** a separable max over ±`ceil((4 + 8 × agCloudWrap) / 2)` texels, using world-column neighbours
    (`mod` indexing), and skipping neighbours whose stamp says they are not the adjacent column.
  - **Blur:** a separable Gaussian, σ = 1.5 texels, 7 taps, with the same neighbour rule.
  - `float cloudGroundSmooth(vec2 xz)`: bilinear from four `texelFetch` reads of `cloud_smooth_img` with `mod`
    indexing (the image sampler clamps, so filtering is done by hand).
  - `cloudWrap(worldPos)`: one `cloudGroundSmooth` read replaces the five-tap max. The ragged edge: the gap offset
    gets `± 4 × (cumulusNoise(...).y − 0.5)` blocks. Keep the window-edge fade.

- [ ] **Step 1: Write the failing test**

```java
@Test
void theGroundMapIsHeldAndSmoothed() throws Exception {
    PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
    assertEquals(List.of("shadowcomp", "shadowcomp1", "shadowcomp2", "shadowcomp3", "shadowcomp4",
            "shadowcomp5", "shadowcomp6", "shadowcomp7"),
        pack.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
    assertTrue(pack.images().images().stream().anyMatch(i -> i.name().equals("cloud_held_img") && !i.clear()));
    assertTrue(deferred1Source(Map.of("CLOUDS", "4")).contains("cloudGroundSmooth("));
}
```

  Also check: Blocky's compute list stays `["shadowcomp"]`.

- [ ] **Step 2: Run it and see it fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the pack tests and the full suite.
- [ ] **Step 5: Look at it.** Use `cl.sh peak` with `CLOUD_ALTITUDE -64`.
  - Standing still for 10 s: run `burst.ps1` at 1 frame a second. The gap must not flicker.
  - Walk past the peak: no terraces, no cross-shaped gap, ragged soft edges.
  - Walk until the peak is near the window edge: no smear from the far side.
  - Wrap at 0, 1 and 2.
- [ ] **Step 6: Measure.** The extra passes should be ≤ 0.03 ms.
- [ ] **Step 7: Commit** with the message "Hold and smooth the ground the built-in pack's Cumulus clouds part round,
  so the gap stays still and soft".

### Task 7: Mountain clouds

**Files:**
- Create: `shaders/lib/clouds/mountain.glsl`
- Modify: `shaders/deferred1_a.csh`, `shaders/shadowcomp2.csh` (the biome easing), `shaders/lib/settings.glsl`,
  `shaders/shaders.properties` (`agMountainClouds`, page), `shaders/lang/en_us.lang`, `shaders/lib/uniforms.glsl`
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes:
  - `cloudGroundSmooth(xz)` and `CLOUD_GROUND_HALF` from Task 6;
  - `cloud_state_img.r`;
  - `cloudLightAt(viewDir, p, toSun, density)` from `march.glsl`;
  - the `biome` uniform and the `BIOME_*` macros.
- Produces, in `mountain.glsl`:
  - `float mountainBiomeStrength()`: the target from the camera biome, as decided. It is used only by
    `shadowcomp2`.
  - `float mountainDensity(vec3 worldPos, float ground)`. It is 0 unless `agMountainClouds > 0` and the eased
    strength is > 0.
    - **Height above ground:** `smoothstep(0, 4, y − ground) × (1 − smoothstep(12, 28, y − ground))`.
    - **Ground height:** `smoothstep(cloudAltitude() − 90, cloudAltitude() − 40, ground)`, so only high slopes
      qualify.
    - **Banks:** `cumulusBase` at 1/3 of the puff feature, through a soft threshold.
    - **Wind:** carried by `cloudWind()`.
    - **Final scale:** × strength × `agMountainClouds`.
  - `vec4 marchMountainClouds(vec3 viewDir, vec3 dir, float sceneDistance)`: for rays that end on terrain within
    `CUMULUS_FAR`, march 8 steps over `[max(0, sceneDistance − 96), sceneDistance]`, dithered.
    - **Ground source:** `cloudGroundSmooth` inside the window. Outside it, the hit point's own height
      (`cameraPosition.y + dir.y × sceneDistance`).
    - **Sky rays:** rays to the sky (scene distance ≥ far) march nothing.
    - **Output:** premultiplied colour, alpha and distance, as `marchClouds` gives.
  - In `deferred1_a`: the band and the main march are composited front to back by their distances. The written
    distance is the nearer one weighted by alpha.

- [ ] **Step 1: Write the failing tests**

```java
@Test
void mountainCloudsComeWithCumulusAndChangeLive() throws Exception {
    PackCompiler.CompiledPack pack = compile(Map.of("CLOUDS", "4"));
    String march = pack.passComputePrograms().get("deferred1").get(0).source();
    assertTrue(march.contains("marchMountainClouds("));
    OptionKinds kinds = OptionKinds.parse(properties(), options().options());
    assertTrue(kinds.isMood("MOUNTAIN_CLOUDS"));
    assertFalse(deferred1Source(Map.of("CLOUDS", "4", "SHADOWS", "false")).contains("mountainDensity("),
        "no ground map, no mountain clouds");
}

@Test
void waterDoesNotShowMountainClouds() throws Exception {
    String water = compile(Map.of("CLOUDS", "4")).gbufferPrograms().stream()
        .filter(p -> p.programName().equals("gbuffers_water")).findFirst().orElseThrow().fragmentSource();
    assertFalse(water.contains("mountainDensity("));
}
```

  Add `MOUNTAIN_CLOUDS` to the Cumulus page test and to `theFinerControlsAreAllMood`.

- [ ] **Step 2: Run them and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** the pack tests and the full suite.
- [ ] **Step 5: Look at it.** Find a jagged-peaks or windswept-hills area with `/locate biome`, at golden hour
  (`time set 12000`) and at noon.
  - The band should lie on the high slopes near and at distance, and spill over saddles.
  - Walk into plains: it fades out over several seconds. `weather rain`: it fades out.
  - Over plains and sea: no sheet.
  - Mountain Clouds at 0 and 2.
- [ ] **Step 6: Measure** with everything on. If it is over budget, apply the second give-way: outside the window,
  return 0 with an edge fade.
- [ ] **Step 7: Commit** with the message "Lay low cloud on the high slopes in mountain biomes in clear weather".

### Task 8: Tuning, cost, the user's checks

**Files:**
- Modify: whatever tuning touches in `lib/clouds/`
- Modify: `docs/superpowers/specs/2026-10-21-afterglow-clouds-design.md`'s Order of work: add C4 as built, with the
  cost table
- Modify: `.superpowers/sdd/c4-report.md`

- [ ] **Step 1: Tune** against the reference photos in the user's views (gh.sh `noon`, `set`, `glow2`, and -82 65 -89
  at ticks 12000 and 13100).
- [ ] **Step 2: Measure** back to back with `clm.sh`:
  - no clouds;
  - Blocky Medium;
  - Cumulus Medium at each Cloud Resolution;
  - Cumulus High at Half.
  Medium at the default resolution must be ≤ 1.0 ms. If it isn't, apply the remaining give-ways in order (the third
  makes Quarter the default) and measure again.
- [ ] **Step 3: Run the full suite** and the mod build. Expected: 0 failures.
- [ ] **Step 4: Commit** with the message "Tune the built-in pack's Cumulus polish and note what it costs".
- [ ] **Step 5: Hand the user** the checks that are theirs:
  - criterion 1 against the photos;
  - criterion 3 (no repeating pattern from high up);
  - criterion 4 (turning at Low, Render Scale 0.5 and 1.0, TAAU on and off; fast turns and a teleport);
  - criterion 6 (mountain clouds in and out of biomes and weather).

  Criteria 2 and 5 (the tops, the gap round a peak) are the builder's, with screenshots in the report.

  Then run a whole-branch review.
