# Afterglow slice 6: textures in a pack's gbuffer programs

Date: 2026-10-11
Status: written and executed without review, at the user's instruction ("evaluate next steps and execute slice 6"
while away). The user reviews it after the fact.
Builds on: slices 1 to 5 (merged at `86d5777`)

## Purpose

After slice 5, Complementary Reimagined r5.9.3 runs its post-processing chain over geometry the game shaded.
The pack's own look comes from its gbuffer programs, which do its lighting. Afterglow skips them, for one
reason: they sample `noisetex`, and a gbuffer program may sample only the game's block atlas and lightmap.

Slice 6 lets gbuffer programs sample what the rest of the pack can: the pack's noise texture, colour buffers
the pass is not writing, and the pack's own stage textures. It is judged by Complementary's four loadable
gbuffer programs running, so that terrain and entities are shaded by the pack.

## Why this slice, and not the shadow pass

The shadow pass was the other candidate. Complementary applies shadows in its gbuffer programs, so a shadow
pass would show nothing while those programs are skipped. Gbuffer programs come first.

## Evidence

A throwaway probe relaxed the sampler check and ran the pack survey with `SHADOW_QUALITY=-1`:

- `gbuffers_basic`, `gbuffers_terrain`, `gbuffers_textured` and `gbuffers_entities` all compile; nothing else
  stops them.
- They sample: `noisetex` (all four), `specular` (all four; Afterglow has no such texture), `gaux2`
  (`gbuffers_textured`; colour buffer 5, which no gbuffer program writes), and the block atlas.
- They write colour buffers 0, 3, 4 and 6. None of them samples the lightmap texture.
- `shaders.properties` has `texture.gbuffers.gaux4=lib/textures/cloud-water.png`.

## Scope

In scope:

1. A gbuffer program may sample, besides the block atlas and lightmap:
   - `noisetex`: the pack's noise texture, or black when the pack has none;
   - a colour buffer (by any of its names) that is not one of the gbuffer pass's targets: its contents from
     earlier in the frame or from the previous frame;
   - a name Afterglow has no texture for (`specular`, `normals`, shadow textures): it reads as black, with a
     warning naming the program and the sampler.
2. Still a pack error, as today: sampling a colour buffer the gbuffer pass is writing (including buffer 0),
   and sampling a depth texture. Both would read an attachment of the pass that is open.
3. `texture.gbuffers.<buffer>` in `shaders.properties`: gbuffer programs read the file instead of that buffer.
   The same rule as slice 5's stage textures: PNG, inside the pack, read-only.
4. The README's Complementary entry rewritten from what is then on screen.

Out of scope:

- The shadow pass; gbuffer programs Afterglow does not load (water, hand, sky, clouds, weather and the rest);
  `at_midBlock`; colour buffers above 7; a real `specular` or `normals` texture.
- Drawing the main pass into a floating-point buffer. Gbuffer programs keep drawing colour buffer 0 into the
  game's own 8-bit target, so values above 1 are lost there, as slice 2 already warns.
- The deferred minors of the slice 4 and 5 reviews.

## Design

- Core, `PackCompiler`: the gbuffer sampler check classifies each sampler with `SamplerNames` and the pass's
  target list, and either accepts it, rejects it with a message that says why, or accepts it with a
  "reads as black" warning. `GbufferProgram.samplers()` keeps listing every sampler.
- Core, `PackTextures`: `gbuffers` joins `deferred` and `composite` as a stage.
- Mod, `PipelineVariants`: a program's extra samplers are added to the extra bind group of each of its
  pipeline variants, and the variants that have any are remembered.
- Mod, `FrontendRenderPassMixin`: where the pack's uniform block is bound after a pipeline is chosen, the
  extra samplers are bound too.
- Mod, `PassRunner`: binds each extra sampler (noise with repeat wrapping, a stage texture, a colour buffer's
  current front texture, or black); marks sampled colour buffers as used so they exist; uploads `gbuffers`
  stage textures.
- A pack whose gbuffer programs sample nothing extra takes none of the new path.

## Failure handling

- A sampler that cannot be bound while the pass is open stops the pack after the frame, like the uniform
  block today; the game keeps rendering.
- The existing rules hold: a failing pack never crashes the game; a pack whose gbuffer programs cannot be
  used still runs its deferred, composite and final programs.

## Testing

Core tests: a gbuffer program sampling `noisetex`, a non-target colour buffer and `specular` compiles, lists
them, and warns about `specular` only; sampling one of the pass's own targets, buffer 0, or a depth texture
is a pack error naming the sampler and the reason; `texture.gbuffers.*` is parsed; the two existing tests
that used `noisetex` as their example of an unsupported sampler use `depthtex0` instead.

Test pack `afterglow-gbuffer-textures-test`: a terrain program that multiplies the block colour by the
pack's noise texture and by a stage texture bound over a colour buffer, so both patterns are visible on
terrain; a `final` that shows the result.

In game, from screenshots the game saves itself (`-Dafterglow.screenshotAfter`), since the user is away:

1. The test pack on Vulkan and on OpenGL: the noise and stripe patterns are on terrain; no errors.
2. The slice 1 to 5 test packs: load with no errors and show their panels, on Vulkan; the terrain pack on
   OpenGL.
3. Complementary with `SHADOW_QUALITY=-1`: loads with its gbuffer programs (chat no longer says "without its
   gbuffer programs"); paired pictures with the pack on and off are recorded and described honestly in the
   README, whatever they show. Frame time recorded.

## Done means

- All core tests pass and every in-game line above is checked.
- Complementary's four gbuffer programs run. If the picture is wrong, the cause is investigated: one that is
  a defect of this slice is fixed with a test first; one that needs a feature outside this slice is recorded
  in the README as what remains, and the slice still counts as done.
