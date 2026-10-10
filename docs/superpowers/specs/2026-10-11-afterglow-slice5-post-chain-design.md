# Afterglow slice 5: a published pack's post-processing chain

Date: 2026-10-11
Status: design approved in conversation, awaiting review of this document
Builds on: slices 1 to 4 (merged at `28a2db0`) and the pack survey (`f3c1a87`)

## Purpose

No published pack shows anything on screen yet. Slice 4 made Afterglow read Complementary Reimagined r5.9.3
correctly, and a survey and a spike then showed that, with the pack's shadows switched off, its
post-processing programs are close to running: two things stop them compiling, and with those hacked around,
the chain runs over vanilla-drawn geometry and gives a usable picture.

Slice 5 makes that real: the first published pack putting its own image on screen. It is judged by
Complementary's `deferred`, `composite` and `final` programs running with `SHADOW_QUALITY` at `-1`, and
giving a picture that is recognisably the pack's.

It does not make the pack look as it does on Iris. The pack's terrain shading, sky and shadows stay out.

## Decisions made with the user

- The bar is "it runs": the whole post chain executes without errors and the result is recognisably the
  pack's image. The pack's gbuffer programs may still be skipped. Uniforms are provided only where their
  absence visibly breaks the picture.
- The slice is Complementary-first. A second pack is not chased.
- A throwaway spike was run before this design, to test whether the post chain is usable without the
  pack's gbuffer outputs. It is.

## Evidence

Survey (`PackSurvey`, overworld, `SHADOW_QUALITY=-1`):

- `composite1`, `composite3` to `composite7` and `final` compile with nothing stopping them.
- `composite` and `deferred1` are stopped only by `gl_Fog` (`lib/atmospherics/fog/mainFog.glsl:212`).
- `gbuffers_basic`, `_terrain`, `_textured` and `_entities` stop first on `noisetex`, which gbuffer programs
  cannot sample. 23 other programs (`shadow`, `gbuffers_water`, `_hand`, `_skybasic`, `_clouds`, ...) are not
  loaded by Afterglow at all.
- The programs that compile read 54 uniforms Afterglow does not provide; they are zero.
- At the pack's defaults (shadows on), `composite1`, `deferred1` and the four gbuffer programs stop on the
  shadow samplers instead.
- Time: option discovery about 105 ms, reading with includes and conditionals 340 to 510 ms, rewriting the
  post programs about 150 ms.

Spike (branch `spike/slice5-post`, throwaway): with `deferred*` loaded and run just before the composites,
and `gl_Fog` replaced by constants, the pack loaded with 9 programs and no errors in 1,219 ms including
validation. The picture was the normal scene with the pack's colour grading: darker and more contrasted
than vanilla. The pack's clouds and noise-driven effects were absent, and the sky was vanilla's.

Read from the pack:

- `shaders.properties` declares the pack's own textures:

  ```
  texture.noise=lib/textures/noise.png
  texture.deferred.colortex3=lib/textures/cloud-water.png
  texture.gbuffers.gaux4=lib/textures/cloud-water.png
  ```

  `noisetex` is the pack's PNG. The pack's clouds are drawn by `deferred1` from `colortex3`, which the pack
  replaces with its cloud texture for the deferred stage.
- The pack's sky is drawn by `gbuffers_skybasic`, which Afterglow does not load. The vanilla sky therefore
  stays in this slice.
- Several of the 54 uniforms are custom uniforms the pack computes in `shaders.properties` from standard
  ones (for example `rainFactor`, `isEyeInCave`, the `framemod` family).

## Scope

In scope:

1. A deferred stage: `deferred` and `deferred1` to `deferred99`, loaded and run after opaque geometry and
   before translucent geometry.
2. The legacy built-in `gl_Fog`, from the game's fog state.
3. Pack textures, narrowly: `texture.noise` and `texture.<stage>.<buffer>` for the `deferred` and
   `composite` stages, from `shaders.properties`, PNG files inside the pack only.
4. Depth without translucents as `depthtex1` and `depthtex2`, when a deferred stage ran.
5. The uniforms whose absence visibly breaks Complementary's picture: a fixed list, found by a spike.
6. The preprocessor's macro-value fix from the slice 4 review.

Out of scope:

- The shadow pass.
- The pack's gbuffer programs, including `noisetex` and custom textures for them, and the 23 programs
  Afterglow does not load (sky, clouds, water, hand, weather and the rest).
- Colour buffers above `colortex7`.
- `customTexture.*`, the `gbuffers` texture stage, and texture formats other than PNG.
- Evaluating custom uniform expressions from `shaders.properties`.
- Everything else in `shaders.properties` (program enable rules, blend and alpha overrides, buffer sizes,
  the options screen).
- The other minors deferred from the slice 4 review.

## Design

### Deferred stage

- `ShaderPackLoader` loads `deferred`, `deferred1` ... `deferred99` with the same rules as composites
  (dimension folder first, then `shaders/`; the fragment stage is required, the vertex stage optional),
  into a list of their own on `ShaderPack`. `PackCompiler` compiles them as it compiles composites.
- In a frame:
  1. The game draws opaque geometry into the main target, or into the pack's gbuffer targets for packs
     whose gbuffer programs run.
  2. At the deferred point, depth is captured, the deferred programs run in order over the colour buffers
     with the same reading and flipping rules as composites, and if any of them wrote buffer 0 the result
     is copied back to the main target.
  3. The game draws translucent geometry, the hand and weather on top.
  4. At the end of the level, as today, depth is captured again and the composites and `final` run.
- The deferred point is the start of the game's transparency step, where the mod already has hooks
  (`executeClassicTransparency`, `executeOit`). The plan's first task confirms that opaque geometry is
  complete and translucent geometry not yet drawn there, on both transparency paths and both backends.
- If the hook cannot be used, or does not fire in a frame, the deferred programs run just before the
  composites and the log says so once. The picture is then wrong where translucent geometry overlaps
  deferred effects; that is recorded in the README.
- A pack with no deferred programs takes none of this path: no extra depth capture, no extra passes.

### Depth without translucents

The depth captured at the deferred point is the scene without translucent geometry. It is kept for the
frame and bound as `depthtex1` and `depthtex2` for the composites and `final`; `depthtex0` stays the depth
captured at the end of the level. Deferred programs see the deferred-point depth under all three names.
When no deferred stage ran, all three are the end-of-level depth, as today.

### `gl_Fog`

`GlslRewriter` replaces `gl_Fog.start`, `gl_Fog.end`, `gl_Fog.scale`, `gl_Fog.density` and `gl_Fog.color`
with members of Afterglow's uniform block, in every program kind. `scale` is `1 / (end - start)`, and 0 when
the two are equal. The values come from the game's fog state for the frame, read in the mod into
`FrameInputs` like the other per-frame values. `gl_Fog` used any other way (passed whole, or an unknown
member) is left alone, so the compiler reports it.

### Pack textures

- `ShaderPackLoader` reads `shaders/shaders.properties` through the conditional pass, with the standard
  macros and the pack's option values as its macro table, as it does for `block.properties`.
- `PackTextures` (core) parses the result:
  - `texture.noise = <path>`: the texture behind `noisetex`.
  - `texture.<stage>.<buffer> = <path>`, with `<stage>` one of `deferred` or `composite` and `<buffer>` a
    name `SamplerNames` resolves to a colour buffer: programs of that stage read the file instead of that
    buffer.
  - `<path>` is relative to `shaders/`. A path that leaves `shaders/`, a missing file, or a file that does
    not start with the PNG signature is reported with the properties line and ignored.
  - `texture.gbuffers.*`, `texture.shadow*`, `customTexture.*` and paths with extra parameters (raw
    textures) are ignored with one warning each.
  - Core holds the file bytes; it does not decode images.
- `PackFiles` gains a byte read beside its text read.
- The mod decodes and uploads each texture once at pack load, with linear filtering and repeat wrapping,
  and releases them with the pack. A file that cannot be decoded is a warning.
- `SamplerNames` resolves `noisetex` to a noise slot. With no `texture.noise`, or one that failed, it reads
  as black, as today.
- A stage texture replaces the buffer for reading only. A program of that stage that also writes the same
  buffer writes the real buffer.

### Uniforms

- The plan's first task includes a spike on `spike/slice5-post`: candidates are added a few at a time, and
  paired same-position captures show which visibly change Complementary's picture. Those become a fixed
  list in the plan.
- Candidates: `eyeBrightness`, `eyeBrightnessSmooth`, `screenBrightness`, `nightVision`, `blindness`,
  `darknessFactor`, `moonPhase`, `rainFactor`, `frameTimeSmooth`, `isEyeInCave`, `cloudHeight`, and the
  `framemod` values.
- A custom uniform the pack computes in `shaders.properties` is, where it matters visibly, provided
  directly from the game, with the pack's formula noted beside it in the code. This is a
  Complementary-specific shortcut and the README says so.
- If more than about fifteen uniforms turn out to matter, that is brought to the user before going on.
- Every other unknown uniform stays zero and is listed in the log, as today.

### Preprocessor macro values

`ConditionExpression` splices a macro's replacement text into the expression as tokens, instead of
evaluating it as a value of its own, so `#define N 2 + 1` followed by `#if N * 2 == 4` is true, as in C.
The depth limit and every "cannot evaluate" rule are unchanged.

## Components

Core (`dev.afterglow.core`, unit tested):

1. `ShaderPackLoader` (changed): deferred programs; `shaders.properties` through the conditional pass.
2. `ShaderPack` (changed): the deferred list and the pack textures.
3. `PackTextures` (new): parsing and validating texture lines; holding file bytes.
4. `PackFiles` (changed): byte read.
5. `PackCompiler` (changed): compiles deferred programs; carries them and the textures out.
6. `GlslRewriter` (changed): `gl_Fog` members.
7. `UniformLayout`, `FrameState`, `FrameStates`, `FrameInputs` (changed): fog values and the listed
   uniforms.
8. `SamplerNames` (changed): the noise slot.
9. `ConditionExpression` (changed): token splicing.
10. `PackSurvey` (changed): covers deferred programs.

Mod (`dev.afterglow.mod`):

11. `PassRunner` (changed): texture upload and release; the deferred run; depth kept from the deferred
    point; stage textures bound in place of their buffers.
12. `PackManager` (changed): calls the deferred run from the transparency hook; reads the fog state and the
    listed uniforms' inputs.

## Failure handling

- A texture line that cannot be used is a warning; that sampler reads as black, or the buffer is read as
  usual, and the pack still loads.
- A failure in the deferred run stops the pack and is reported in chat, like any other failure during a
  frame.
- If the transparency hook does not fire, the fallback above applies and is logged once.
- The existing rules hold: a failing pack never crashes the game, and a pack whose gbuffer programs cannot
  be used still runs its deferred, composite and final programs.

## Performance

The per-frame path changes only for packs with deferred programs: one more depth capture, the deferred
passes, and at most one copy back to the main target.

- For the slice 1 to 4 test packs, no measurable change in frame time, measured with
  `-Dafterglow.frameTimes=true` before and after.
- For Complementary, the frame time is recorded, not judged.
- Load budget, carried from slice 4: Complementary's overworld programs load through core in under two
  seconds on the development machine. The survey's figures put it near 800 ms; the real load is measured
  and logged.

## Testing

Core tests:

- Loader: deferred programs found in order, from the dimension folder or `shaders/`, kept apart from
  composites; a pack with none behaves as before.
- `PackTextures`: `texture.noise` and stage textures parsed; lines in dead conditionals ignored; a path
  leaving the pack rejected; a missing file and a non-PNG file reported with their line; unsupported kinds
  ignored with a warning.
- Rewriter: each `gl_Fog` member replaced; a program using it compiles; a program not using it is
  unchanged; an unknown member is left alone.
- Uniform layout: every added uniform has a slot and the block lays out correctly.
- `ConditionExpression`: the `2 + 1` case; the existing cases still pass.
- Compile: the new test pack compiles, deferred programs included.
- Slices 1 to 4 tests stay green.

Test pack `afterglow-deferred-test`:

- A `deferred` program that tints the image. In a scene with water or glass, opaque blocks are tinted and
  translucent ones are not.
- A `composite` that shows `depthtex0` minus `depthtex1` as brightness: water lights up, solid ground stays
  dark.
- A noise PNG and a stage texture, each shown in a strip of the screen.
- A strip coloured from `gl_Fog` values.

In game:

1. The test pack shows all four behaviours on Vulkan, and the same on OpenGL.
2. With the test pack's noise PNG removed, the pack still loads, the strip is black and the log says why.
3. The slice 1 to 4 test packs look as before, on Vulkan and OpenGL.
4. Complementary with `SHADOW_QUALITY` at `-1`: the post chain runs with no errors, the pack's clouds are
   visible, and paired same-position captures with the pack toggled (F10, pressed by the user) show
   daylight is not noticeably darker than vanilla.
5. The README's "Trying real packs" section is rewritten from the result, including what still differs
   from the pack on Iris.

## Done means

- All core tests pass.
- Every in-game line above is checked.
- For Complementary with `SHADOW_QUALITY` at `-1`, the deferred, composite and final programs all run, and
  the picture is recognisably the pack's: its colour grading, its clouds and its noise-driven effects over
  vanilla-shaded geometry.
- Known to remain, and recorded: vanilla sky, vanilla terrain shading, vanilla clouds possibly drawn as
  well as the pack's, no shadows, and any uniform left at zero.
