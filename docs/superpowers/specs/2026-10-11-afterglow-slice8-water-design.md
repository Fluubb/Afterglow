# Afterglow slice 8: translucent terrain through the pack's water program

Date: 2026-10-11
Status: design approved in conversation; this document awaits the user's review
Builds on: slices 1 to 7 (merged at `1f79aee`)

## Purpose

After slice 7, Complementary Reimagined r5.9.3 runs at its default settings with terrain shadows. Water, ice and
stained glass are still shaded by the game: the pack's `gbuffers_water` program is not loaded. They are the
largest part of the frame the pack does not light, and they sit in a picture the pack then tone-maps as if it had.

Slice 8 runs a pack's translucent terrain program. It is judged by Complementary's water being shaded by the pack
on Vulkan at the pack's default settings.

## Evidence

A throwaway probe added `gbuffers_water` to the programs the pack survey compiles:

- One thing stops it: `sampler depthtex1 reads the depth buffer, which the gbuffer pass is writing`. With that
  rule relaxed, the program compiles with nothing else stopping it.
- Compiled alone it passes the colour-buffer rule, but in the whole pack it would not: it samples `colortex6`
  and `gaux2` (colour buffer 5) at the fragment's screen position, and the pack's terrain program writes
  `colortex6`. All gbuffer programs share one set of attachments today.
- At the pack's defaults it writes `DRAWBUFFERS:03`. The branches that write buffers 4, 6 and 8 are behind
  `DETAIL_QUALITY >= 3` and `WORLD_SPACE_REFLECTIONS > 0`, both off at the defaults.
- It declares `mc_Entity`, `mc_midTexCoord` and `at_tangent`.
- `shaders.properties` has `blend.gbuffers_water=SRC_ALPHA ONE_MINUS_SRC_ALPHA ONE ONE_MINUS_SRC_ALPHA`,
  `blend.gbuffers_water.colortex4=off` and `alphaTest.gbuffers_water=GREATER 0.0001`.

From reading the game (signatures and call traces; not yet run):

- With "improved transparency" on (it is on in the development instance), translucent terrain is not drawn in
  the main pass: `LevelRenderer.executeOit` draws it through `ChunkSectionsToRender.renderOit` with its own
  pipelines and targets.
- With it off, `executeClassicTransparency` draws the translucent layer group in the main pass with
  `RenderPipelines.TRANSLUCENT_TERRAIN` or `TRANSLUCENT_TERRAIN_MULTIDRAW`, between translucent features and
  clouds, weather and the world border.
- `GameRenderer.useImprovedTransparency()` is what `LevelRenderer.render` asks; it reads
  `OptionsRenderState.improvedTransparency` and the wireframe flag.

## Scope

In scope:

1. A third kind of draw, translucent terrain. Its program is `gbuffers_water`, else the first of
   `gbuffers_textured_lit`, `gbuffers_textured`, `gbuffers_basic` the pack has, else the game's own shader.
   It is rewritten like a terrain program: `mc_Entity`, `at_tangent` and `mc_midTexCoord` are supplied, the
   last two per quad where the game's buffers allow it and as constants otherwise.
2. The main pass has two stages with their own attachments: the opaque stage (as today) and the translucent
   stage, which starts where Afterglow already splits the pass for deferred programs. The translucent stage
   attaches the game's target and the buffers the translucent program writes. The split also happens when a
   pack has a translucent program and no deferred programs.
3. Sampling rules for the translucent program: it may sample any colour buffer its own stage does not write
   (including ones the opaque stage wrote), `depthtex1` and `depthtex2` (the depth captured at the split), the
   noise texture, stage textures (`texture.gbuffers.*`) and the shadow textures. Sampling a buffer its own
   stage writes, or `depthtex0`, is a pack error, as it is for the opaque programs.
4. `blend.<program>=<src> <dst> <srcAlpha> <dstAlpha>` and `blend.<program>=off`, and the per-buffer form
   `blend.<program>.<buffer>=...`, read from `shaders.properties` after its conditionals, for the geometry
   programs Afterglow loads (opaque, translucent, shadow). Without a property a program keeps the blend state
   of the game's pipeline. An unknown factor name, or a line for a buffer the program does not write, is a
   warning and is ignored.
5. `alphaTest.<program>=GREATER <value>` and `alphaTest.<program>=off` for the same programs: fragments whose
   first output's alpha is not greater than the value are discarded after the pack's `main`. Other comparison
   names are a warning and are ignored. Without a property the game's own cutout rule stays.
6. While an enabled pack has a translucent terrain program, the game takes its classic transparency path. The
   player's saved setting is not changed, and it applies again when the pack is switched off, fails, or has no
   such program.
7. The README's Complementary entry rewritten from what is then on screen.

Out of scope:

- Colour buffers above 7. A translucent program that writes one is an error for that program, as today.
- Programs for translucent entities, the hand, sky, clouds, weather, block entities, glint, beacon beams and
  lines; `clouds=off` and the other on/off properties of `shaders.properties`.
- Order-independent transparency together with a pack's translucent program.
- Entity shadows; `blend` and `alphaTest` for deferred, composite and final programs; the deferred minors.

## Design

### Core

- `DrawKind`: `TRANSLUCENT_TERRAIN`. `ProgramSelector`: `gbuffers_water` is loadable and is the specific
  program of that kind.
- `PackCompiler`: the gbuffer programs are compiled in two stages. Each stage has its own target list (the
  union of what its programs write, plus buffer 0), and each program's sampler check is made against its own
  stage's targets. `CompiledPack` carries the translucent stage's targets beside the opaque ones. A depth
  sampler other than `depthtex0` is accepted in the translucent stage only.
- `GeometryStates` (new): the `blend.*` and `alphaTest.*` lines, parsed from the processed
  `shaders.properties` in `ShaderPackLoader` and carried on `ShaderPack`; `PackCompiler` attaches each
  program's own blend settings (by output slot) and alpha threshold to its `GbufferProgram`.
- `VertexLayout`/`GlslRewriter`: the fragment epilogue discards on the pack's alpha threshold when one is set.
- `SamplerBudget` counts the translucent program.

### Mod

- `VanillaMapping`: the two translucent terrain pipelines map to the new kind.
- `PipelineVariants`: one set of variants per stage. In the translucent stage the translucent terrain pipelines
  get the pack's program, with the pack's blend settings on each target; every other pipeline gets a variant
  that writes only the game's target and leaves the stage's other attachments untouched.
- `GbufferPass`: remembers which stage is open. `beforeTransparency` closes the opaque stage, runs the deferred
  programs when there are any, captures `depthtex1`, and reopens with the translucent stage's attachments.
- `PassRunner`: `attachExtras` takes the stage; `bindGbufferSamplers` binds `depthtex1` for a translucent
  program; a buffer only the translucent stage uses is allocated.
- `GameRendererMixin`: `useImprovedTransparency()` returns false while `PackManager` says an enabled pack has a
  translucent terrain program. `require = 0`.
- `PackManager`: warns once when such a pack is active and translucent terrain did not come through the main
  pass (the hook is missing or the game changed): water is then drawn by the game.

### What decides the order of work

Two things have only been read, not run. The plan's first task is a probe: force the classic path with the
hook and confirm, on Vulkan and OpenGL, that translucent terrain is drawn through the main pass with the
translucent terrain pipelines, and whether the quad fetch works on the multi-draw translucent pipeline. If the
classic path cannot be forced from that one method, the plan stops and the design is revisited with the user.

## Failure handling

- A translucent program that does not compile follows the gbuffer rule: the pack runs without its gbuffer
  programs and chat says so.
- A failure while the stage is reopened keeps today's rule: the game gets an ordinary pass and the pack is
  turned off after the frame.
- A missing transparency hook: one warning, water drawn by the game, the rest of the pack unaffected.
- On OpenGL a translucent program over the texture-unit budget stops the pack at load with the existing message.
- The existing rules hold: a failing pack never crashes the game.

## Testing

Core tests:

- Selection: `gbuffers_water` serves translucent terrain; the shared programs are the fallback; a pack with
  neither has no translucent program and compiles as before.
- Stages: a translucent program sampling a buffer only the opaque stage writes compiles; sampling a buffer it
  writes itself is an error naming the buffer; `depthtex1` is accepted in the translucent stage and still
  refused in the opaque one; `depthtex0` is refused in both; the stage target lists are what the programs write.
- `GeometryStates`: the four-factor form, `off`, the per-buffer form, a line behind a conditional, an unknown
  factor (warning), a buffer the program does not write (warning), `alphaTest` with `GREATER`, `off`, and
  another comparison (warning).
- Rewriter: with a threshold the fragment source discards on it and compiles; without one it is unchanged.
- `SamplerBudget` counts the translucent program.

Test pack `afterglow-water-test`: a `gbuffers_water` that colours water by how deep it is (from `depthtex1`),
multiplies in a colour buffer the opaque terrain program wrote, and has a `blend` line and an `alphaTest` line
that visibly matter; a terrain program and a `final`.

In game, from screenshots the game saves itself:

1. The test pack on Vulkan and OpenGL, with improved transparency on in the options: water is coloured by
   depth, shows the opaque stage's pattern, no errors.
2. The slice 1 to 7 test packs: load with no errors and look as before on Vulkan; the terrain and shadow packs
   on OpenGL. With a pack that has no translucent program, improved transparency stays as the options say.
3. Complementary at its defaults on Vulkan, at a view with water: pack on and off from the same view, recorded
   and described in the README, whatever they show.
4. Frame time for Complementary with and without the water program's stage, taken back to back.

For the user, since they need movement or key presses: look at water in motion and from below the surface;
F10 twice and F9 once with the pack active.

## Done means

- All core tests pass and every in-game line above that does not need the user is checked.
- Complementary's water is drawn by its own program. If the picture is wrong, the cause is investigated: a
  defect of this slice is fixed with a test first; one that needs a feature outside this slice is recorded in
  the README as what remains, and the slice still counts as done.
