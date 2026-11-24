# N1 cloud march: progress and what is verified

Spec: `docs/superpowers/specs/2026-11-23-afterglow-n1-cloud-march-design.md`. Plan:
`2026-11-23-afterglow-n1-cloud-march.md`. Step A (faithful port) only.

## Done

| Task | What | Commit |
|---|---|---|
| 1 | Pack-compile test helpers shared with the mod's tests (core test fixtures: `TestPacks`) | e605138 |
| 2 | The `cloudmarch` contract in core: keys, shapes, constants, `BEFORE_PROGRAM` stage, overworld only | 047e899 |
| 3 | The pass's frame block (`frame.slang`, `CloudFrame`), checked against its SPIR-V | ae5c98a |
| 4 | The pack's GLSL run on a Vulkan device in tests (`PackComputeReference`, `CloudCases`) | 94b00b7 |
| 5 | History entry ported; same bits as `deferred1_b` | 18cb138 |
| 6 | March entry ported, mountain band included; same bits as `deferred1_a`; `exact` (-O0) builds | 2f1c254 |
| 7 | `CloudMarchPass` on the host; `dispatchBefore`; failure and resize cases | eb216bb |
| 8 | The built-in pack switched over; `deferred1_a`/`_b` moved to `src/passfixtures/cloudmarch` | 8b2ddb8 |
| 9 | Speed-ups that keep the bits: per-frame values once; history neighbourhood from shared memory | 317db80, 5b4e6b0 |
| 10 | `CLAUDE.md` and this file | — |

## Verified, and how

Run on a software Vulkan device (Mesa llvmpipe) in a test only, with the validation layer:

- `CloudMarchDeviceTest` runs the pack's own `deferred1_a`/`deferred1_b` (fixture copies compiled into a copy of
  the pack through core, with the mod's bindings and shaderc options) and the native pass through the host on the
  same input, frame after frame, and compares the images' bytes.
- **Identical bits, no tolerance.** Every case: each Cloud Resolution × Cloud Quality at noon with the mountain
  band, plus Half Medium with the band off, in thunder, at dawn with and without the band. Eight frames each: four
  still, three moving 0.7 blocks a frame, one 40-block jump. Also: a NaN texel in last frame's history; every image
  remade empty mid-run (as on a resize).
- **Mutations** (each made by hand, run, reverted): history weight 0.12 → 0.13 (fails); two Bayer entries swapped
  (fails every case); `cumulusLayerTop`'s 1.15 → 1.16 (fails every case); Medium's light reads 3 → 4 (fails the
  Medium cases); the history tile's origin off by one (fails); `neutral()` clearing nothing (fails the
  missing-image test).
- A missing image turns the pass off with the image's name and clears the march and history; a failure is reported
  once; a preset change makes pipelines and no shader module.
- `BuiltinPackTest`: every profile with Cumulus asks for the pass with no warnings (none without shadows); the
  Nether and the End do not; without the pass Cumulus is marched per pixel from the 2D noise. Pack survey: nothing
  stopped with Cumulus at defaults, at Ultra quality and Quarter resolution, and without shadows.

Not verified: the game itself (the pass has never run in Minecraft), a real GPU, Windows or macOS builds, the
`PassRunner` wiring (no test can reach it without the game), and the check that turns off a pass named before a
program the pack lacks.

## What it took to get identical bits

- Slang's `-O2` rewrites float maths that glslang leaves alone: a division by a constant becomes a multiplication
  by its reciprocal, and products of constants are reassociated (`2.0 * x * 6.0` → `x * 12.0`). Single texels
  differed by a little, now and then, where a step crossed a threshold. `-fp-mode precise` removed the rewrites but
  put `NoContraction` on every operation, so llvmpipe stopped fusing multiply-adds it still fuses in the GLSL: worse.
  The cloud march's entries are built at `-O0` (`exact` in `passes.properties`); the other passes keep `-O2`.
- Slang multiplies a vector by a column-major matrix with `OpVectorTimesMatrix` where glslang uses
  `OpMatrixTimesVector`; on llvmpipe that made no difference.
- GLSL `texture()` in a compute program compiles to an explicit-LOD read at 0 (glslang does this), matching Slang's
  `SampleLevel(…, 0)`.

## Speed-ups considered (Task 9)

Kept, both cheaper by construction and bit-identical:

- The sky light the clouds take (three evaluations of the sky colour) and the wind, both per frame, are worked out
  once per invocation instead of at every lit step and every density read. The `-O0` build hoists nothing.
- The history reads its 3 × 3 neighbourhood from a 10 × 10 tile in shared memory (18 image reads a texel → about 3).

Dropped, with why:

- Reading the block's depths into shared memory: each texel reads only its own block, so nothing is reused.
- Skipping tiles covered by land: `cloudsTo` already returns at once for a covered block.
- Fusing the march and the history: the history needs its neighbours' marches, so a fused tile would march a
  border again (about 56% more marches).

## Speed

Not measured: needs the game on a real GPU (`-Dafterglow.frameTimes=true`, 1080p, back to back in one sitting).
llvmpipe timings say nothing about a GPU and are not used here.

| Scene | Resolution | Quality | `deferred1_a` + `deferred1_b` (main before N1) | `native:cloudmarch` |
|---|---|---|---|---|
| Lake | Quarter | Medium | | |
| Lake | Half | Medium | | |
| Lake | Full | Medium | | |
| Lake | Half | High | | |
| Dawn mountain view | Half | Medium | | |

The `-O0` build leaves all optimisation to the driver; whether that costs GPU time against `-O2` is part of what
this table should answer. A march measurably slower than the GLSL on a GPU is a finding to stop on (spec,
anti-goals).

## After the whole-branch review

- A pass the device cannot make at load now gets the spec's fallback too: PassRunner reports the passes it could
  not make, and PackManager loads the pack again, once, with them refused (`LoadContext.refusedPasses`), so their
  macros are not defined and the built-in pack's Cumulus comes from the 2D noise. Core's part is tested
  (`BuiltinPackTest.aPassTheDeviceCannotMakeIsRefusedAndCumulusFallsBackToTheFlatNoise`); the reload itself needs the
  game and is not exercised by any test.
- The `-O0` build's cost on a GPU stays open (the table above). Dropping `exact` in `passes.properties` switches the
  two entries back to `-O2`; there is no runtime switch.

## After the merge: CI on Mesa 26.0.8 (2026-11-24)

GitHub's `ubuntu-latest` moved to Ubuntu 26.04, which installs Mesa 26.0.8; the work above was proven on Mesa
25.2.8. Under 26.0.8 `half-medium-thunder`, frame 3, texel (17, 14) gave the distance 214.72224 against the GLSL's
214.71764 (0.002 %); every other texel of every case and frame stayed the same to the bit. Reproduced here under Mesa
26.0.8 in an Ubuntu 26.04 root. Probes put the difference inside the Cumulus march's loop (the view direction and the
dither are identical): the newer driver rounds a step of the slangc and glslang SPIR-V differently. The port is not
wrong; identical bits across two compilers were a property of one driver.

The comparison is now `DriverTolerance`: an image may differ in at most 3 texels, each channel within 0.1 % (1e-6
near zero), and never in the distance images' 1e6 / -1 markers or a NaN. Tested on its own
(`DriverToleranceTest`); the cloud march passes under Mesa 25.2.8 and 26.0.8, and Medium's light reads 3 → 4 still
fails every Medium case.
