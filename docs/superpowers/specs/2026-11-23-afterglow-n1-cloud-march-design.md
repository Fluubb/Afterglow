# Afterglow N1: the Cumulus cloud march as a native pass

Date: 2026-11-23. Base: `main` at b270562. Parent: `2026-11-12-afterglow-slang-foundation-design.md` (F), whose
decisions and constraints still stand. Clouds: `2026-10-21-afterglow-clouds-design.md` and its C3/C4 children.
Language: Slang (checkpoint, 2026-11-14).

## Why

N1 moves the built-in pack's largest GPU costs onto Afterglow's native pass host. The Cumulus march is first. It is
the biggest single cost of the default-quality clouds:

- C4's rough measurements were taken at 1080p on a busy machine.
- At Medium quality and Half resolution, Cumulus costs about 1.7 ms. Of that, the march (`deferred1_a`) is 0.74 ms
  and the history (`deferred1_b`) is 0.06 ms.
- C4's budget was 1.0 ms.

N1 also proves the host on real, heavy work. The work after it (SSR, AO, volumetric light) needs the same inputs:
the depth buffer, pack textures, full camera matrices and full custom uniforms.

The user chose to do this in two steps (2026-11-23):

- **Step A: a faithful port.** The same clouds, proven against the pack's own GLSL. After that, speed-ups that keep
  the result.
- **Step B: a light volume.** The sun's light through the clouds is built once per frame and read by the march. This
  is cheaper, but it can't match the GLSL bit for bit. It is compared against A's proven pass.

This document designs Step A in full. It sets the goals and limits for Step B, which gets a short design of its own
once A has landed. The "Cumulus through the day" design (2026-11-05) comes after N1. It is not built here.

## What exists today

The default style is Blocky. All of the following applies only when Cloud Style is Cumulus (`CLOUDS 4`), the pack's
images are available and shadows are on. Under those conditions `CUMULUS_NOISE_3D` and then `CLOUD_LOWRES` are
defined (`lib/settings.glsl`).

- **`deferred1_a.csh`** (the march, 99 lines plus its includes) runs one invocation per low-resolution texel.
  - **Image size:** `CLOUD_SCALE` of the render: 0.25, 0.5 or 1 by Cloud Resolution.
  - **Which pixel:** it marches one pixel of each texel's `CLOUD_STEP`² block per frame. The Bayer order is in
    `lib/clouds/temporal.glsl`.
  - **How far:** to the farthest depth in the block, `cloudsTo(viewDir, sceneDistance)`.
  - **Mountain band:** then the low mountain band, to the nearest depth in the block (`marchMountainClouds`).
  - **Output:** premultiplied colour and cover go into `cloud_raw_img`. The distance goes into `cloud_rawd_img`:
    1e6 means none, and -1 means land covers the block.
  - **Code it pulls in:** `lib/clouds.glsl`, and through it `clouds/common.glsl`, `cumulus.glsl`, `ground.glsl`,
    `march.glsl`, `temporal.glsl` and `mountain.glsl`, plus `fog.glsl` and `sky.glsl`. That is about 1,600 lines,
    not all of it used.
- **`deferred1_b.csh`** (the history, 145 lines) does the following:
  - reprojects last frame's history by each texel's cloud distance;
  - clamps it to the 3x3 neighbourhood of this frame's march;
  - blends in the new march: 0.12 per frame, or 0.07 at Quarter;
  - keeps the distance sensible near land;
  - writes into `cloud_hist{0,1}_img` and `cloud_histd{0,1}_img`, which swap with the parity of `frameCounter`.
- **`deferred1` and `composite`** upsample the history (`cloudsUpsampled`). The water's cheap read
  (`cloudsInReflection`) doesn't march.
- **What the march reads:**
  - 40 standard and custom uniforms: `afterglowWorldSeconds agAirMix agCloudTint agCloudWrap agClouds agCold
    agCumulus agFogDensity agFogMood agFogTint agHot agMoonStrength agMountain agMountainRange agSkyStrength
    agSkyTint agSunStrength agSunTint agTwilight agTwilight2 cameraPosition cloudHeight eyeBrightnessSmooth far
    fogColor frameCounter frameTimeCounter gbufferModelViewInverse gbufferProjection gbufferProjectionInverse
    isEyeInWater near rainStrength shadowLightPosition sunPosition thunderStrength upPosition viewHeight viewWidth
    wetness worldDay worldTime`;
  - plus, for the history: `gbufferPreviousModelView`, `gbufferPreviousProjection` and `previousCameraPosition`;
  - textures: `depthtex0`, `noisetex` (the pack's PNG), `cloud_noise_sampler` (3D, linear), `cloud_smooth_sampler`
    and the history samplers.
- **Without images or shadows,** `deferred1` marches Cumulus at full resolution from the 2D noise, with no history.
  That path stays GLSL and is not part of this work.

## Goals (Step A)

1. **The march and history run as one native Slang pass, `cloudmarch`.** It has two entry points, `march` and
   `history`. It writes the same images the GLSL programs write, so `deferred1`, `deferred2` and `composite` read
   them unchanged.
2. **It gives the same output as the GLSL programs it replaces.** A device test checks this on llvmpipe over several
   frames with a moving camera, at every Cloud Resolution and Cloud Quality, with mountain clouds and thunder on and
   off. The target is identical bits, as cloudground achieved. Read "Proof" for what happens if the compilers make
   that impossible.
3. **The proof follows the GLSL.** The reference is the pack's own cloud code, compiled the way the mod compiles
   it. It is not a hand-made copy. Any later change to the GLSL cloud shape that is not made in the Slang copy fails
   the test. This keeps the duplicated code from drifting.
4. **The host gains what N1's later passes also need:**
   - a stage keyed by a pack program;
   - the depth buffer and pack textures as inputs;
   - full camera matrices;
   - full-vector custom uniforms.
5. **Once the port is proven, it gets faster without changing the result.** Each speed-up must still pass the device
   test. Candidates (which ones is the builder's call):
   - Skip whole tiles that are all covered or all empty sky, decided with a subgroup vote.
   - Read the block's depths once per workgroup into shared memory. Both entry points take the min and max over the
     block.
   - Fuse `march` and `history` if a 3x3 neighbourhood can be gathered within a workgroup with a border. If not,
     keep two dispatches.
   - Make Cloud Quality, Cloud Resolution and Cumulus Distance specialisation constants. Then a preset change makes
     pipelines and compiles nothing.

## Non-goals

- No new look. Step A must look exactly as today, by test, not by eye.
- Not Blocky, Soft or the water's cloud read. Not the full-resolution fallback march. These stay GLSL.
- Not the ground map. It is already native (`cloudground`).
- Not the "Cumulus through the day" design.
- No change for third-party packs.

## Anti-goals

These would make this a failure even if it worked:

- Clouds vanishing, without telling the player, when the pass can't run. See "Without the pass".
- A Slang copy of the cloud code that nothing checks against the GLSL.
- Slower than the GLSL on the same device. If the measured GPU time on a real GPU is higher, that is a finding to
  stop on. It is not something to ship.

## Constraints carried forward

- Vulkan only.
- Every hook is optional, and failures degrade rather than crash.
- Mood options stay uniforms and apply without a reload.
- The built-in pack still reads as a normal Iris-format pack.
- Verification is reported honestly, using `CLAUDE.md`'s categories.

## Approaches considered

- **A: faithful port, proven exactly, then speed-ups that keep the result.** Chosen. The pass is trusted before it
  changes. A later Step B has an exact reference to compare against. The speed gain from A alone is unknown until it
  is measured.
- **B: light volume first.** Rejected as the first step. It changes the result, so it could only be judged by eye and
  within a tolerance. There would be no exact proof that the port itself was right. It stays as the second step.
- **C: build the day-sky design in GLSL first, then port.** Rejected for now. The user asked for N1. Doing the day
  sky later means changing the Slang copy too. Goal 3's test makes sure that isn't forgotten.

## Design (Step A)

### 1. Pack contract

The built-in pack's `shaders.properties` gains the following, inside the existing
`CUMULUS_NOISE_3D` conditions:

```properties
afterglow.pass.cloudmarch=true
afterglow.pass.cloudmarch.before=deferred1
afterglow.pass.cloudmarch.output=cloud_raw_img
afterglow.pass.cloudmarch.rawd=cloud_rawd_img
afterglow.pass.cloudmarch.hist0=cloud_hist0_img
afterglow.pass.cloudmarch.hist1=cloud_hist1_img
afterglow.pass.cloudmarch.histd0=cloud_histd0_img
afterglow.pass.cloudmarch.histd1=cloud_histd1_img
afterglow.pass.cloudmarch.noise=cloud_noise_img
afterglow.pass.cloudmarch.smooth=cloud_smooth_img
afterglow.pass.cloudmarch.resolution=CLOUD_RESOLUTION
afterglow.pass.cloudmarch.quality=CLOUD_QUALITY
afterglow.pass.cloudmarch.distance=CUMULUS_DISTANCE
```

- **What `PassCatalog` checks:** the images' shapes, as it does for cloudground. The rgba16f images and the r32f
  distance images must be screen-relative at the scale `resolution` implies. `noise` must be 3D rgba8 at 129³.
  `smooth` must be r32f at 128².
- **Which images:** whether the pack names every image, or only some with the rest fixed by convention, is the
  builder's call. The pack must stay readable.
- **Where it runs:** the pass is in the overworld only, like the programs it replaces. The `world-1/` and `world1/`
  lines that switch those programs off show the rule. How the pass is kept out of the Nether and the End is the
  builder's call: a dimension rule in `PassCatalog`, or a conditional in `shaders.properties`.
- **The macro:** programs see `AFTERGLOW_PASS_CLOUDMARCH` while the pass is on.

### 2. Without the pass

- `lib/settings.glsl` defines `CUMULUS_NOISE_3D`, and so `CLOUD_LOWRES` and `CLOUD_GROUND`, only when
  `AFTERGLOW_PASS_CLOUDMARCH` is defined as well as its present conditions.
- **When the pass isn't asked for or can't be made at load:** the pack takes the path it already ships for packs
  without images: Cumulus from the 2D noise, marched at full resolution in `deferred1`. It doesn't part round
  mountains and has no mountain band, but the clouds are there.
  - Today the 3D noise always comes with the low-resolution path. The full-resolution march with the 3D noise has
    never been run, so it isn't used as the fallback. (Designer's call.)
  - The images and the `shadowcomp1`/`shadowcomp2` lines that depend on `CUMULUS_NOISE_3D` in `shaders.properties`
    follow the same condition. How `shaders.properties` sees whether the pass is on is the builder's call. One way
    is for the pass's switch to be the condition the images and programs already use.
- **When the pass fails while running:** the host turns it off, and the history images stay empty. The clouds are
  then gone until a reload. That is acceptable only if the player is told. The host already reports the pass's
  failure in chat (`takeNewFailures`).
- **Reloading the pack without the pass, so the fallback takes over, is not required.** It is out of scope unless it
  turns out to be simple.

`deferred1_a.csh`, `deferred1_b.csh` and their `world-1/` and `world1/` stubs are removed from the pack. So are the
`program.*deferred1_a/_b.enabled` lines. The GLSL source survives only as the test reference (§5).

### 3. Host additions

These go in `vulkan/passes/` and in `core`.

- **A stage before a pack program.** `PassCatalog.Stage.BEFORE_PROGRAM` names the program with `.before=`. The pass is
  recorded where `PassRunner` runs that program's `deferredN_a..z` and `compositeN_a..z` compute programs: after
  them, before the fragment program. N1's later passes use the same stage.
  - Today that point is reached only when the program has compute programs attached. Once `deferred1_a` and
    `deferred1_b` are gone, `deferred1` has none, so the native stage must run without them.
  - A `.before=` naming a program the pack doesn't have turns the pass off with a reason, as other shape errors do.
- **Game textures as inputs.** `NativePass.Context` gains a lookup from a sampler name to a sampled descriptor, built
  from `PassRunner.passComputeTexture`. It gives `depthtex0` with a nearest sampler and `noisetex` with the pack's
  own wrap and filter. Pack images bound for sampling (the noise volume, the smooth ground and last frame's
  history) are sampled descriptors over `PassOutputs` views. The host's linear-clamp sampler matches how pack
  images are read today.
- **A cloud frame block.** `core`'s `CloudFrame` is written like `PassFrame`. Its offsets are checked against the
  manifest in a test, as `PassFrameTest` does, and it is bound at binding 0 of the cloud entry points.
  - It holds every value in "What exists today", from `FrameState` and the pack's custom-uniform pool (all four
    components).
  - Custom uniforms are found by name. A missing one reads as 0, as `PassFrame` does.
  - `afterglowWorldSeconds` is a float in the pack, so the same float goes in here.
  - **Open:** whether `PassFrame` grows into this, or the block is per pass, is the builder's call. It is std140,
    and the pass's manifest decides what it needs.
- **Specialisation constants** come from `resolution`, `quality` and `distance`, through the existing
  `request.constants()` path.
- **Timing labels:** `native:cloudmarch/march` and `native:cloudmarch/history`.

### 4. The Slang pass

`src/main/passes/cloudmarch/`:

- **Entry points:** `march` and `history`, listed in `passes.properties`.
- **Shared code:** what both need goes in `common/`, or a module in the pass's folder, for example `clouds.slang`,
  `cumulus.slang`, `sky.slang` and `fog.slang`.
- **What to port:** the code from the pack's GLSL that `deferred1_a` and `deferred1_b` actually reach. It is ported
  line for line, in the same order of operations, with the same constants.
  - Each Slang function carries a comment naming its GLSL original by file and function. Each GLSL original gets a
    comment naming its copy, as F decided.
  - What `#if` selects for Cumulus at low resolution is ported. Blocky, Soft and Nether/End branches are not.
- **Speed-ups (Goal 5)** come after the exact match, one at a time, each re-running the device test.

### 5. Proof

**The device test (`CloudMarchDeviceTest`)**, in `src/test/.../vulkan/passes/`, runs on llvmpipe like the others.

The **reference** is the pack's GLSL, compiled as the mod compiles it:

- The test builds a copy of the built-in pack with `deferred1_a.csh` and `deferred1_b.csh` put back from
  `src/passfixtures/cloudmarch/`. Those files move there unchanged when they leave the pack.
- It loads that copy through `core`'s `ShaderPackLoader` and `PackCompiler`, with the options of each case.
- It compiles the two `passComputePrograms` with shaderc, as `ComputePrograms` does.
- It fills their uniform block with `UniformLayout.write` and `writeCustom` from a synthetic `FrameState` and
  custom-uniform pool.

The reference thus follows every edit to the pack's `lib/` (Goal 3).

**Inputs** (at small render sizes, so llvmpipe stays quick; odd sizes included, as the other device tests do —
designer's call):

- a synthetic depth buffer with sky, a near hill edge, far land and land covering whole blocks;
- the real `cloud_noise.png`;
- a noise volume baked by the pack's own `shadowcomp1`, compiled the same way;
- a smooth ground map with a mountain in it.

**Cases:**

- every Cloud Resolution and Cloud Quality;
- mountain clouds on and off;
- thunder on and off;
- dawn and noon;
- several frames per case: a still camera, a moving camera, and a jump of more than 32 blocks, so the history's
  reset is covered.

**Check:**

- The output images of both runs are compared after each frame: raw, rawd, and both history pairs.
- The target is identical bits.
- If a difference can be shown to come from the two compilers and not from the port, it is recorded with its cause,
  and the comparison for that channel becomes a stated tolerance. An example of such a cause: slangc and glslang
  ordering a constant-folded expression differently.
  - The tolerance is kept as small as the cause allows.
  - It is written in the test with the reason.
  - The history pass still gets an exact check wherever it can.

**Mutations:** at least three deliberate changes must each fail the test:

- the Bayer order;
- the history weight;
- one cloud-shape constant.

**Elsewhere:**

- `BuiltinPackTest` loads every preset with `CLOUDS=4`, with the pass on and with it off.
- `PassCatalog` and `NativePasses` tests cover the new keys and shapes.

**In the game:** whenever the game is next run, check by eye at the C4 scenes (lake, dawn mountain view, a thunder
storm) that Cumulus at default settings looks as before. Until that happens, the pass's status is "run on a software
Vulkan device in a test", and the docs say so.

### 6. Measurement

Run `-Dafterglow.frameTimes=true` at 1080p on a real GPU. Compare `deferred1_a` + `deferred1_b` (main) with
`native:cloudmarch/*`:

- at the lake and the dawn mountain view;
- at Quarter, Half and Full resolution;
- at Medium and High quality;
- back to back, in the same sitting.

Record the results in the checkpoint style under `docs/superpowers/plans/`. Until a GPU run happens, the table stays
empty and is said to be empty.

## Step B: goals and limits only

- **What it does:** builds the light that reaches each point of the cloud layer from the sun once per frame, into a
  small 3D volume around the camera. The march reads that instead of taking its reads toward the sun
  (`CLOUD_LIGHT_READS`: 2 to 6 per step).
- **What it must keep:**
  - It keeps the look: a side-by-side comparison against Step A's pass by eye in the C4 scenes, plus a tolerance
    test against Step A on llvmpipe.
  - It may not cost more than it saves at any Cloud Quality.
  - It keeps Step A's pass available, behind an option or a system property, as the reference.
- **What it gets:** a short design of its own once Step A has landed and has been measured.

## Left to the builder

- Whether `PassFrame` grows into the cloud frame block, or each pass has its own.
- Which images the pack names and which follow by convention.
- How the pass is kept out of the Nether and the End.
- Whether to drop the images when the pass is off.
- Which Goal 5 speed-ups are kept, judged by the device test and by measurement.
- The module layout of the Slang copy.

## Done when

1. Cumulus at low resolution runs from `cloudmarch`, and `deferred1_a` and `deferred1_b` are gone from the pack.
2. `CloudMarchDeviceTest` passes in CI on llvmpipe for every case in §5, with three mutations each failing. Any
   tolerance is recorded with its cause.
3. With the pass off, Cumulus still draws, through the existing path for packs without images (2D noise, full
   resolution).
4. A preset change between Cloud Resolution or Cloud Quality values makes pipelines without compiling a shader.
5. Every existing test passes, and third-party packs behave as before.
6. `CLAUDE.md` describes the pass and its verification status.
