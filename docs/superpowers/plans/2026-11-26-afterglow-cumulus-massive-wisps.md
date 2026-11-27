# Cumulus: Massive Bodies and Wisps Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the built-in pack's Cumulus (`CLOUDS 4`) look more massive (bigger cloud bodies carrying finer
detail), and give it wisps: torn, wind-drawn edges where clouds fray, ragged bases, sheared storm tops, and lone
wispy fragments in the clear air between clouds.

**Architecture:**
- Today every Cumulus shape is measured in one unit, `cumulusFeature()` = 96 blocks × Cumulus Size. Split it in two:
  `cumulusBody()` (the outlines: billows, tower columns, the puff/tower fades) grows to 144, and `cumulusGrain()`
  (billows-on-billows, wear, wisps) shrinks to 80. Big outlines with smaller detail read as larger, heavier clouds.
  Cloud depth grows with the width so the clouds are not flattened.
- Wisps come from one new read of the existing noise volume, *stretched along the wind* (fibres), added in two
  places inside `cumulusDensity`: (1) on the edge band of existing clouds, weighted by where fraying makes sense;
  (2) in clear air, under a sparse 2D mask, as thin lone fragments. A new mood option, Wisps, scales both.
- Every change is made twice, line for line: `lib/clouds/cumulus.glsl` (the pack, and the 2D-noise fallback) and
  `src/main/passes/cloudmarch/cumulus.slang` (the native march). `CloudMarchDeviceTest` holds them together.

**Tech Stack:** GLSL pack shaders (shaderc via `PackCompiler`), Slang native pass (`exact`, `-O0`), Java 25 `core`
(`CloudFrame`), JUnit 5 (`BuiltinPackTest`, `CloudFrameTest`, `CloudMarchDeviceTest` on llvmpipe), the offline WebGL2
preview in `tools/cloud-preview/`.

**Spec:** none written; this plan's "Design" section is the agreed shape, from the request: *"increase the size of
the general clouds, but make the noise slightly smaller too, to make the clouds look more massive. Also add wispiness
to the clouds in a lot of senses, around some edges where it makes sense, solo wispy clouds etc."* Background:
`docs/superpowers/specs/2026-10-22-afterglow-clouds-c3-cumulus-design.md`, `docs/superpowers/plans/2026-10-22-afterglow-clouds-c3-cumulus.md`,
`docs/superpowers/plans/2026-11-23-afterglow-n1-cloud-march-progress.md`.

## Design (the decisions this plan pins)

### Massive
| Quantity (cumulus.glsl / .slang) | Today | New |
|---|---|---|
| Outline unit `cumulusBody()` (billow read `p / body`, `puffFade`) | 96 × `agCumulus.x` | **144** × `agCumulus.x` |
| Tower column read and `towerFade` | 4 × feature | 4 × **body** (576) |
| Detail unit `cumulusGrain()` (`q`, bump octaves' `size * …`, wear fades) | 96 × `agCumulus.x` | **80** × `agCumulus.x` |
| Puff depth in `cumulusTop` / `cumulusLayerTop` | 40 × `agClouds.w` | **56** × `agClouds.w` |
| Tower height in `cumulusTop` / `cumulusLayerTop` | 150 × `agCumulus.z` | **190** × `agCumulus.z` |
| Top-variation noise scale (`cumulusTop`) | 1500 × `agCumulus.x` | **2250** × `agCumulus.x` |
| Shape warp (`cumulusDensity`) | `p.xz / 2048`, × 30 | `p.xz / 4096`, × **60** (planned /3072 ×45: one rawd texel then differed 0.15 % between the GLSL and Slang copies on llvmpipe; 4096/60 keeps the ratio) |
| `cumulusField` scale (where clouds gather) | 32000 | unchanged |
| Mountain low cloud (`mountain.glsl`: `cumulusFeature() / 3.0`) | 32 × `agCumulus.x` | unchanged: write `32.0 * agCumulus.x` there |

`cumulusFeature()` is removed; every caller names `cumulusBody()` or `cumulusGrain()`. The baked volume
(`shadowcomp1.csh`) is not changed: its wear channels are already 2×/4×/8× the billow frequency, and reading them in
grain units makes them relatively finer (ratio body/grain = 1.8).

### Wisps
New option `WISPS` (`[0.0 0.5 1.0 1.5 2.0]`, default `1.0`, mood) → `uniform.vec4.agWisps=vec4(WISPS, 0.0, 0.0, 0.0)`
(a vec4 so its slot in `CloudFrame` is whole; `y`–`w` free for later). `0` gives exactly the massive clouds without
wisps (a test pins it).

One new function pair, in both files:

- `vec3 cumulusWindAxes()` → `(cos a, sin a, 0)` of the wind's heading in xz, `a = radians(agClouds.z)` (the same
  heading `cloudWind()` uses — read it from `common.glsl`/`clouds.slang`, do not re-derive a different sign).
- `float cumulusFibre(vec3 q, vec2 region)` → one `cumulusNoise` read at `q` turned into the wind frame and scaled
  **×1/3 along the wind, ×1.5 across, ×1 vertical**, returns `n.y` (the finest-but-one cellular wear channel), so the
  fibres are long thin strands lying downwind.

Inside `cumulusDensity` (after `density` is known, before the wear), with `wisps = agWisps.x * detail` and
`fibreFade = 1.0 - smoothstep(0.25, 0.5, stepSize / (0.5 * cumulusGrain()))` (wisps give way first as reads spread,
like the finest wear, so no sparkle at distance):

1. **Frayed edges where it makes sense** — only in the edge band `0 < density < 0.6`:
   `fray = wisps * fibreFade * (0.25 + 0.75 * where)` with
   `where = max(base: 1 - smoothstep(0.0, 0.3, h) scaled by (1 + rainStrength) — ragged scud bases,
               anvil: smoothstep(0.7, 0.95, h) * towers * thunderStrength — sheared storm tops,
               downwind: clamp((upwind - billows) * 8.0, 0, 1) — the trailing side,
               thin sky: 1 - smoothstep(-0.2, 0.1, field.y) — dying puffs where the sky is clearing)`,
   capped at 1. `upwind` is one more `cumulusBase` read at `(p + cumulusUpwind() * 0.5 * body) / body` (built: +axes is upwind, since the field is read at worldPos + wind and the clouds move along −axes), done only inside the
   edge band. Fibres then carve and extend the edge:
   `density = clamp(density + (fibre - 0.5) * 1.2 * fray, 0.0, 1.0)`.
   The rounded heads of fair-weather puffs (mid `h`, upwind side, full sky) keep `where ≈ 0`: cauliflower stays.
2. **Lone wisps** — where `density == 0` and `h < 0.6` of the *puff* top (computed with `towers = 0`):
   `mask = smoothstep(0.62, 0.78, noise2d((xz + wind) / (48.0 * body)).b)` (sparse patches a few clouds apart; `.b`
   at this scale is unrelated to the field's), profile `sin(π · clamp(hp / 0.6, 0, 1))` in that band, and
   `lone = 0.1 * wisps * fibreFade * mask * profile * smoothstep(0.55, 0.75, fibre)`. (Planned `/ (6.0 * body)` and
   `0.35`: in the offline preview (Task 4, 2D-noise path) that filled the sky with opaque round puffs, since `.b` is
   inverted Worley noise with 16 cells to a tile, one patch every ~54 blocks over half the sky, and 0.35 over a
   30–50-block path is opaque. 48 puts the patches ~430 blocks apart; 0.1 leaves them faint.)
   The fibre read happens only where `mask > 0`. `density = max(density, lone)`.
   The early `return 0.0` for `density <= 0.0` moves after this step; the `h` out-of-range return stays (lone wisps
   live inside the layer, so `cumulusLayerTop` is unchanged by them).
3. Light reads toward the sun pass `detail = 0`, so wisps neither cast shadows inside clouds nor cost the light march
   anything; a wisp is lit as thin cloud is (bright edge). This is intended.
4. `cloudWrap` (gap round terrain) applies after both steps, so wisps part round terrain too.

**Changed after the final review** (the review found the wisps near-invisible at Wisps 1; values as built, tuned on
the offline montage, history in the progress file):
- R1: the fray moves the edge, not the density: `base += (fibre - 0.5) * 0.15 * fray` before the smoothstep, read
  only where `|base - threshold| < spread + 0.075 * wisps * fibreFade`; `fray = wisps * fibreFade * min(where, 1)`
  (no floor). The old post-smoothstep fray in `0 < density < 0.6` (which stepped at 0.6) is gone.
- R2: lone wisps return after `cloudWrap`, before the wear; amount 0.05 (mask `/(48 body)` unchanged).
- R3: point 3 above no longer holds as written (High's first two light reads had detail 1, so they saw wisps): the
  light's reads now use `CLOUD_LIGHT_DENSITY` (march.glsl, default `CLOUD_DENSITY`), which Cumulus defines as
  `cumulusLightDensity` = `cumulusShape(..., wisps 0)`; `cumulusDensity` = `cumulusShape(..., agWisps.x * detail)`.
- R4: `fibreFade = 1 - smoothstep(0.25, 0.5, stepSize / grain)` (wisps last twice as far); the fibre stays read at
  the grain (a half-frequency read was tried alongside stronger lone wisps and the result smeared into sheets; the tuning tries suggest the lone wisps caused most of it, so the half-frequency fibre was not judged on its own).

Out of scope (say so if asked): a high cirrus layer (needs its own layer above `cumulusLayerTop`), wisps in Blocky,
changing the noise bake.

## Global Constraints

- Develop on branch `ccr-186dbbca-hf295a`. Commit per task; push at the end.
- **Two copies stay identical.** Every edit to `lib/clouds/cumulus.glsl` (and `mountain.glsl`) is mirrored in
  `src/main/passes/cloudmarch/cumulus.slang` (and `mountain.slang`) in the same commit, each function's comment naming
  its original. `CloudMarchDeviceTest` must pass (bits, or `DriverTolerance`).
- The cloud march entries stay `exact` in `passes.properties`. After changing a pass run `./gradlew syncPassFixtures`
  and commit the manifests under `core/src/test/resources/passfixtures` (`./gradlew check` fails when stale).
- Mood options reach shaders only as `ag*` uniforms, never as macros (`# afterglow.kind.WISPS = mood`).
- Every option has a name and a `.comment` in `lang/en_us.lang`; `WISPS` goes on `screen.CUMULUS_SETTINGS`.
- `BuiltinPackTest` must load with zero warnings; every preset, every Cloud Quality and Cloud Resolution value must
  compile, with shadows off, without images, in the Nether and the End.
- Cost gate from C3: Cumulus at High, Cumulus Distance 4000, wrapping on, ≤ 1.0 ms GPU over no clouds at 1080p. Cannot
  be measured in this container (no GPU, no game): it is a release gate the user runs (`.superpowers/sdd/clm.sh`).
- Anti-goals carried from C3: no sparkle, no banding when turning, no hard edges, no light that ignores the sun.
- Verification wording per CLAUDE.md: say "run on llvmpipe in a test", "seen in the offline preview (2D-noise path)",
  "not seen in the game" — never more than was done.

## Review Focus

1. **Far-away sparkle from wisps.** At Cumulus Distance 8000 the fibres must fade (`fibreFade`) before reads are
   farther apart than half a grain; a reasonable person expects a calm horizon. → Task 3 test
   `wispsFadeWithStepSize` (device: density at stepSize ≥ grain equals the Wisps 0 density).
2. **Wisps = 0 must change nothing beyond the massive pass.** Every wisp term is multiplied by `wisps` and lone wisps
   enter through `max`, so at 0 the result is Task 2's. → Task 3 `wispsFadeWithStepSize` fixture also runs at
   `stepSize = 1` with Wisps 0 and compares against the same points rendered by the Task 2 commit's Slang (kept as
   `src/passfixtures/cumulus-massive.slang` for the test only).
3. **Thunder anvils with Tower Height 2.0** reach `cumulusLayerTop`: the march layer must still contain them (no flat
   cut tops). → Task 2 `BuiltinPackTest` assertion that `cumulusLayerTop` uses the same 56/190 constants as
   `cumulusTop`, and Task 3 device case `half-medium-thunder-wisps2`.
4. **Rain/no-mountain/night variety** — wisps keyed to `rainStrength`/`thunderStrength` must not turn the whole sky
   into haze in rain. → Task 3 case `half-medium-rain-wisps2` exists and Task 4 preview row "rain".
5. **2D-noise fallback (no images / no shadows / OpenGL)** runs the same wisps from `cumulusNoise2D`. → Task 2/3
   `BuiltinPackTest` compiles the pack with `SHADOWS` off and `CLOUDS=4` and asserts `cumulusFibre` is in the
   program; Task 4 previews that path.

---

### Task 1: Wisps option and its uniform in the cloud frame

**Files:**
- Modify: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/lib/settings.glsl` (after `MOUNTAIN_CLOUDS`)
- Modify: `…/shaders/shaders.properties` (uniform after `agCloudWrap`; `screen.CUMULUS_SETTINGS`; mood kind; the long option list near line 437)
- Modify: `…/shaders/lang/en_us.lang`
- Modify: `core/src/main/java/dev/afterglow/core/CloudFrame.java` (`CUSTOM`, `SIZE`)
- Modify: `src/main/passes/cloudmarch/frame.slang` (`float4 agWisps;` after `agTwilight2`)
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`, `core/src/test/java/dev/afterglow/core/CloudFrameTest.java`

**Interfaces:**
- Produces: macro option `WISPS`; custom uniform `agWisps` (vec4, `.x` = Wisps); `CloudFrame.CUSTOM` ends with
  `"agWisps"`; `frame.agWisps` in Slang.

- [ ] **Step 1: Write the failing tests** — in `BuiltinPackTest`: add `"WISPS"` to the Cumulus page list (line ~161)
  and to the mood list (line ~350); new test `wispsIsAMoodOptionReadAsAUniform`: option exists with values
  `0.0 0.5 1.0 1.5 2.0`, default `1.0`, lang has `option.WISPS` and `option.WISPS.comment`, `shaders.properties`
  defines `uniform.vec4.agWisps`. In `CloudFrameTest` the existing offsets-vs-manifest test covers the new member once
  `frame.slang` has it; add `assertTrue(CloudFrame.OFFSETS.containsKey("agWisps"))`.
- [ ] **Step 2: Run** `./gradlew :core:test --tests '*BuiltinPackTest*' --tests '*CloudFrameTest*'` — expect FAIL on WISPS.
- [ ] **Step 3: Implement.** `#define WISPS 1.0 // [0.0 0.5 1.0 1.5 2.0]` with a one-line comment;
  `uniform.vec4.agWisps=vec4(WISPS, 0.0, 0.0, 0.0)`; `# afterglow.kind.WISPS = mood`; lang:
  `option.WISPS=Wisps`, `option.WISPS.comment=How much Cumulus clouds fray into wisps: torn edges trailing downwind, ragged bases, sheared storm tops, and lone wisps between clouds. 0: none.`
  `CloudFrame.SIZE` grows by 16 (to whatever `CloudFrameTest`'s manifest check computes; expected 784).
  Run `./gradlew syncPassFixtures`.
- [ ] **Step 4: Run** `./gradlew :core:test` and `./gradlew test --tests '*CloudMarchDeviceTest*'` — expect PASS (no shader reads it yet; frame layout still matches).
- [ ] **Step 5: Commit** — `Add the Wisps option for Cumulus as a live uniform in the cloud frame` (+ passfixtures).

### Task 2: Massive bodies — split the shape unit into body and grain

**Files:**
- Modify: `…/shaders/lib/clouds/cumulus.glsl`, `src/main/passes/cloudmarch/cumulus.slang`
- Modify: `…/shaders/lib/clouds/mountain.glsl:87`, `src/main/passes/cloudmarch/mountain.slang:74`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`, `src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java` (unchanged; must pass)

**Interfaces:**
- Produces: `float cumulusBody()` = `144.0 * agCumulus.x`; `float cumulusGrain()` = `80.0 * agCumulus.x` (Slang:
  `frame.agCumulus.x`). `cumulusFeature()` no longer exists.

- [ ] **Step 1: Write the failing test** `cumulusIsMassive` in `BuiltinPackTest`: the source of `cumulus.glsl` contains
  `144.0 * agCumulus.x`, `80.0 * agCumulus.x`, `56.0 * agClouds.w` (twice: `cumulusTop` and `cumulusLayerTop`),
  `190.0 * agCumulus.z` (twice), and does not contain `cumulusFeature`; `mountain.glsl` contains `32.0 * agCumulus.x`.
  Do the same string checks on `cumulus.slang` (read from `src/main/passes`, as other tests locate it, or from the
  jar resource the build copies).
- [ ] **Step 2: Run** `./gradlew :core:test --tests '*BuiltinPackTest*'` — expect FAIL.
- [ ] **Step 3: Implement** the "Massive" table in both files: `p / feature` and `puffFade` → body; tower column
  `4.0 * feature` → `4.0 * body`; `q = (…) / grain`; the bump loop's `size * feature` → `size * grain`; the wear's two
  fades → grain; `cumulusTop`/`cumulusLayerTop` constants; vary 2250; warp `/4096`, `* 60.0`. Update each comment that
  states a size in blocks (e.g. "96", "768 blocks at Cumulus Size 1" in the volume comment → in grain units the tile is
  8 × 80 = 640 blocks for the wear, 8 × 144 = 1152 for the billows). Then `./gradlew syncPassFixtures`.
- [ ] **Step 4: Run** `./gradlew :core:test` then `./gradlew test --tests '*CloudMarchDeviceTest*'` (llvmpipe; install
  per CLAUDE.md if missing) — expect PASS: the GLSL and Slang copies agree.
- [ ] **Step 5: Mutation check (not committed):** change `144.0` to `140.0` in `cumulus.slang` only, rerun the device
  test, expect FAIL; revert.
- [ ] **Step 6: Commit** — `Make Cumulus bodies wider and deeper and their detail finer` (+ passfixtures).

### Task 3: Wisps — frayed edges and lone wisps

**Files:**
- Modify: `…/shaders/lib/clouds/cumulus.glsl`, `src/main/passes/cloudmarch/cumulus.slang`
- Modify: `src/test/java/dev/afterglow/mod/vulkan/passes/CloudCases.java` (cases), `CloudMarchDeviceTest.java`
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Consumes: `cumulusBody()`, `cumulusGrain()` (Task 2); `agWisps.x` / `frame.agWisps.x` (Task 1).
- Produces: `vec3 cumulusWindAxes()`, `float cumulusFibre(vec3 q, vec2 region)` in both files; `cumulusDensity`
  signature unchanged. `CloudCases.Case` gains `float wisps` and `float rain` (existing cases: wisps `1f`, rain `0f`).

- [ ] **Step 1: Write the failing tests.**
  - `BuiltinPackTest.cumulusHasWisps`: `cumulus.glsl` and `cumulus.slang` each contain `cumulusFibre`,
    `cumulusWindAxes`, `agWisps.x`; no shader source contains the macro `WISPS` outside `settings.glsl`.
    Compile `deferred1`/the clouds' programs with `SHADOWS` off and `CLOUDS=4` and assert it succeeds (2D path).
  - `CloudCases.all()` adds `half-medium-noon-wisps0` (wisps 0), `half-medium-thunder-wisps2` (thunder 0.8, wisps 2),
    `half-medium-rain-wisps2` (rain 1, wisps 2), `full-ultra-noon-wisps2` (resolution 3, quality 4, wisps 2). The
    frame built in `CloudCases.frame` writes `agWisps` and `rainStrength` from the case.
  - `CloudMarchDeviceTest.wispsFadeWithStepSize`: a small compute fixture (pattern of `PackComputeReference`) that
    evaluates the Slang `cumulusDensity` at a fixed grid of points with `stepSize = cumulusGrain()` for Wisps 0 and
    Wisps 2 and asserts the outputs are identical.
- [ ] **Step 2: Run** `./gradlew test --tests '*CloudMarchDeviceTest*' --tests '*BuiltinPackTest*'` — expect FAIL.
- [ ] **Step 3: Implement** the "Wisps" section in both files exactly as pinned (weights, scales, band limits, order
  relative to `cloudWrap` and the moved early return). Keep the reads conditional (`upwind` only in the edge band,
  lone `fibre` only where `mask > 0`) and identical in both copies so the device test compares like with like.
  `./gradlew syncPassFixtures`.
- [ ] **Step 4: Run** the same command — expect PASS (bits or `DriverTolerance`).
- [ ] **Step 5: Mutation checks (not committed):** in `cumulus.slang` only, (a) the stretch `1/3` → `1/2`, (b) lone
  mask `0.62` → `0.60`, (c) drop the `thunderStrength` factor of the anvil weight — each must fail a case; revert.
- [ ] **Step 6: Commit** — `Fray Cumulus edges into wind-drawn wisps where clouds tear, and scatter lone wisps between them`.

### Task 4: See it — Cumulus in the offline preview

**Files:**
- Modify: `tools/cloud-preview/build.js`, `tools/cloud-preview/render.js`, `tools/cloud-preview/stub.glsl`
- (montage via existing `tools/cloud-preview/montage.py`)

**Interfaces:**
- Consumes: the pack's real `lib/clouds/cumulus.glsl` + `march.glsl` on the 2D-noise path (no `CUMULUS_NOISE_3D`,
  no `CLOUD_GROUND`).
- Produces: `node tools/cloud-preview/render.js --style cumulus --variant <dir> --wisps <v> --rain <v> --thunder <v>`
  writing PNGs; a `--variant` directory holding the pre-change `cumulus.glsl` (from `git show HEAD~3:…`) renders the
  "before".

- [ ] **Step 1:** Add a `style` argument to `build(variantDir, quality, style)`: for `cumulus`, define `CLOUDS 4`,
  load `/lib/clouds/cumulus.glsl` + the march with `CLOUD_DENSITY`/`CLOUD_HEIGHT_IN`/sigma/reach as `lib/clouds.glsl`
  sets them for Cumulus; stub `agCumulus`, `agWisps`, `agMountainRange`, `agClouds`, `rainStrength`,
  `thunderStrength`, `worldTime`, `worldDay`, `wetness`, `noisetex` (the real `textures/cloud_noise.png`).
  Blocky output must stay byte-identical (run the existing Blocky render before/after and `cmp` the PNGs).
- [ ] **Step 2:** Render a montage: rows before / after Wisps 0 / after Wisps 1 / after Wisps 2, columns noon
  looking at the horizon, noon 40° up, rain, thunder, dawn; Cumulus Distance 4000 and 8000. Save to
  `docs/superpowers/plans/assets/2026-11-26-cumulus-wisps-preview.png` (≤ 1 MB).
- [ ] **Step 3: Look at it** and check against the design: bodies visibly bigger with finer edges; puff heads still
  round; wisps trail downwind and at bases; lone wisps sparse and faint; no sparkle in the 8000 column; rain not a
  uniform haze. Any failure → adjust the pinned constant in *both* shader copies, rerun Task 3's tests, re-render.
  Record the values changed.
- [ ] **Step 4: Commit** — `Preview Cumulus offline, before and after the massive bodies and wisps`.

### Task 5: Document and hand over the gates

**Files:**
- Modify: `CLAUDE.md` (Native passes → cloudmarch status; a short "Cumulus look" note), `README.md` only if it lists
  Cumulus options
- Create: `docs/superpowers/plans/2026-11-26-afterglow-cumulus-massive-wisps-progress.md`

- [ ] **Step 1:** In `CLAUDE.md` add under "How things work" a "Cumulus shape" bullet list: body/grain units and
  values, the four wisp weights and the lone-wisp mask, Wisps option. **Status:** "run on llvmpipe in
  `CloudMarchDeviceTest` (GLSL vs Slang); seen in the offline preview (2D-noise path) only; not seen in the game or on
  a GPU; GPU time not measured."
- [ ] **Step 2:** Progress file: what was done, mutations that failed the tests, preview values tuned, and the open
  gates for the user: (1) in-game look with the 3D volume (`.superpowers/sdd/cl.sh`, screenshot props:
  `screenshotOptions="CLOUDS=4,WISPS=2"`, `screenshotPitch=-20`), (2) cost ≤ 1.0 ms at 1080p (`clm.sh`) — the taller
  layer (+27 % puff depth, +27 % towers) and up to two extra reads per edge step are the risk; fallbacks if over:
  wisps from High quality only (`CLOUD_QUALITY >= 3`, a specialisation constant already exists), or 170 tower height.
- [ ] **Step 3: Run** `./gradlew check` — expect PASS (fixtures fresh, `spirv-val` clean if installed).
- [ ] **Step 4: Commit and push** — `Document the massive Cumulus and its wisps and what is verified`;
  `git push -u origin ccr-186dbbca-hf295a`.
