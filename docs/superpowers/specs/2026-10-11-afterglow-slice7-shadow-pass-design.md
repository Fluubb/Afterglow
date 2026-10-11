# Afterglow slice 7: the shadow pass, with terrain as the caster

Date: 2026-10-11
Status: design approved in conversation; this document awaits the user's review
Builds on: slices 1 to 6 (merged at `f330946`)

## Purpose

After slice 6, Complementary Reimagined r5.9.3 runs its terrain and entity gbuffer programs and its
post-processing chain, but only with `"options": {"SHADOW_QUALITY": "-1"}`. With the pack's default settings
it stops, because Afterglow has no shadow pass.

Slice 7 adds the shadow pass: the world's terrain is drawn from the sun (or moon) into a shadow map with the
pack's `shadow` program, and the pack's other programs can sample that map. It is judged by Complementary
loading and running with no `SHADOW_QUALITY` override, with terrain shadows on screen, on Vulkan and OpenGL.

## Evidence

The pack survey, run on Complementary with its default options:

- Its four loadable gbuffer programs, `deferred1` and `composite1` stop at one thing each:
  `sampler type sampler2DShadow is not supported yet` (`shadowtex0` or `shadowtex1`). Nothing else stops them.
- `shadow` is in the list of programs Afterglow does not load.
- The shadow matrices are among the uniforms Afterglow does not provide.

From reading the pack:

- `shadow.vsh`/`shadow.fsh` are an ordinary vertex and fragment pair. They read `mc_Entity`, `mc_midTexCoord`,
  `tex`, `noisetex` and, in one water style, `gaux4`. They write two colour outputs (`DRAWBUFFERS:01`, which in
  the shadow program means `shadowcolor0` and `shadowcolor1`).
- The vertex stage calls `ftransform()`, un-projects the result with `shadowProjectionInverse` and
  `shadowModelViewInverse`, then projects again with the shadow matrices and distorts the result.
- Its voxel and image writes are behind `COLORED_LIGHTING_INTERNAL`, which is 0 at the pack's default.
  `shadowcomp` is a compute shader.
- Constants: `shadowMapResolution` (1024 to 4096 by quality), `shadowDistance` (192), `sunPathRotation`
  (several values chosen by `#if`), `shadowHardwareFiltering = true`, `shadowDistanceRenderMul = 1.0`.
- Samplers: `shadowtex0` is declared `sampler2D` in some programs and `sampler2DShadow` in others;
  `shadowtex1` is `sampler2DShadow`; `shadowcolor0` and `shadowcolor1` are `sampler2D`.
- `shaders.properties` turns the shadow programs off with `program.world0/shadow.enabled=false` when
  `SHADOW_QUALITY == -1`.

From reading the game (signatures and call traces only; nothing has been run):

- `LevelRenderer.prepareChunkRenders(Matrix4fc, boolean)` builds the terrain draw list from the
  `visibleSections` list and takes the view matrix as its argument. `prepareChunkRendersIndirect` is the
  second form of the same thing. `ChunkSectionsToRender.renderGroup` draws a layer group into a given pass.
- `ViewArea` holds every render section, and each section has a bounding box and a mesh.
- `GpuSampler` has address modes, filters, anisotropy and a LOD limit. It has no depth comparison.

## Scope

In scope:

1. The pack's `shadow` program is loaded from the dimension folder, rewritten and validated like a terrain
   gbuffer program. Its draw buffers name `shadowcolor0` and `shadowcolor1`.
2. `program.<name>.enabled=false` in `shaders.properties` (after conditional evaluation) removes that program
   from the pack, for any program Afterglow loads.
3. Shadow constants read from the pack's sources after preprocessing: `shadowMapResolution` (default 1024),
   `shadowDistance` (160), `sunPathRotation` (0), `shadowIntervalSize` (2), `shadowDistanceRenderMul` (-1,
   meaning unused), `shadowHardwareFiltering` (false), and `shadowcolor0Format`/`shadowcolor1Format` (RGBA8).
4. A shadow pass once per frame, drawing terrain (solid, cutout and translucent layers) from the light's
   view into `shadowtex0`, `shadowtex1`, `shadowcolor0` and `shadowcolor1`.
5. Uniforms `shadowModelView`, `shadowModelViewInverse`, `shadowProjection`, `shadowProjectionInverse`.
   `sunPosition`, `moonPosition` and `shadowLightPosition` take `sunPathRotation` into account.
6. `shadowtex0`, `shadowtex1`, `shadowcolor0`, `shadowcolor1` and the legacy names `shadow` and `watershadow`
   may be sampled by gbuffer, deferred, composite and final programs. `sampler2DShadow` is accepted for the
   two depth textures.
7. A pack with no `shadow` program (or one switched off) takes none of the new path. A program that samples a
   shadow texture in such a pack reads it as fully lit: depth 1, colour black, with a warning, as today's
   "reads as black" samplers.
8. The README's Complementary entry rewritten from what is then on screen, with the shadow pass's cost.

Out of scope:

- Shadows cast by entities, the player and block entities. In the shadow program `entityId` and
  `blockEntityId` stay 0.
- `shadowcomp` and other compute programs; image load/store; the voxel and coloured-lighting paths.
- `shadow.culling` and the other shadow properties of `shaders.properties` (`shadowTerrain`,
  `shadowTranslucent`, `shadowEntities` and the rest). Only `enabled` is honoured.
- Shadow map mipmaps (`shadowtex0Mipmap`), nearest-filter flags, and `shadowcolor` clear settings.
- Distant Horizons and Colorwheel programs (`dh_*`, `clrwl_*`).
- The gbuffer programs Afterglow does not load (water, hand, sky, clouds, weather and the rest).
- The deferred minors of earlier reviews.

## Design

### Core

- `ShaderPackLoader`: finds `shadow.vsh`/`shadow.fsh` with the same dimension-folder rule as other programs
  and adds it to `ShaderPack` as an optional shadow program. Applies `program.<name>.enabled=false`.
- `ShadowSettings` (new record): the constants of scope item 3, parsed from the preprocessed sources of all
  loaded programs. Two different values for one constant are a warning; the shadow program's value wins,
  then the first found.
- `PackCompiler`: compiles the shadow program with the terrain rewrite (including the quad-fetch vertex
  stage when the program needs it) into a `ShadowProgram` record on `CompiledPack`, with `ShadowSettings`.
  The sampler check for every stage classifies shadow texture names. In the shadow program itself, sampling
  a shadow texture is a pack error (it would read the pass's own attachment).
- `GlslRewriter`: a `sampler2DShadow` uniform is declared as `sampler2D`. Calls that sample it (`shadow2D`,
  `shadow2DLod`, `texture`, `textureLod` with a `vec3` coordinate) go through a helper that fetches the four
  nearest texels, compares each against the reference depth and blends the results bilinearly, which is what
  a hardware comparison sampler with linear filtering returns. Other uses of the sampler (`texelFetch`,
  `textureSize`) are left alone. A `sampler2DShadow` that is not a shadow depth texture stays an error.
- `SamplerNames`: resolves the shadow names (`shadowtex0`, `shadowtex1`, `shadowcolor0`, `shadowcolor1`,
  `shadow` = `shadowtex0`, `watershadow` = `shadowtex0` with `shadow` then meaning `shadowtex1`, following
  OptiFine).
- `ShadowMatrices` (new, pure maths): from the sky angle, `sunPathRotation`, `shadowDistance`,
  `shadowIntervalSize` and the camera position, the model-view and projection matrices and their inverses,
  following the OptiFine/Iris convention: the light looks down its own direction (the moon's at night), the
  view is tilted by `sunPathRotation`, and its origin is snapped to `shadowIntervalSize` so the map does not
  shimmer when the camera moves. The projection is orthographic with half-width `shadowDistance`.
- `UniformLayout`/`FrameState`: the four matrices; the celestial positions use `sunPathRotation`.

### Mod

- `ShadowPass` (new): owns the four shadow textures, sized `shadowMapResolution` squared, allocated when the
  pack has a shadow program and released with the pack. Each frame, before the game opens its main pass:
  1. collects every render section of `ViewArea` that has a mesh and whose box intersects the shadow volume;
  2. lends that list to the game's own preparation (`prepareChunkRenders` or its indirect form, whichever
     the game is using) with the shadow model-view matrix, and puts the game's list back, in a `finally`;
  3. sets the game's projection to the shadow projection for the pass and restores it afterwards;
  4. opens a pass on `shadowcolor0`, `shadowcolor1` and `shadowtex0`, cleared, and draws the opaque group;
  5. closes it, copies the depth to `shadowtex1`, reopens without clearing and draws the translucent group.
  So `shadowtex1` holds opaque casters only and `shadowtex0` everything, as packs expect.
- `PipelineVariants`: a second set of variants for the terrain pipelines, with the shadow program, two colour
  targets in the shadow formats and the shadow depth format. `FrontendRenderPassMixin` asks `ShadowPass` for
  the variant while the shadow pass is open, and binds the pack's uniforms and extra samplers as it does for
  gbuffer variants.
- `PassRunner`: writes the shadow matrices into the uniform buffer before the shadow pass (the gbuffer and
  post programs of the same frame read the same values); binds shadow textures by name for gbuffer and post
  programs, with a linear clamp sampler; binds the "fully lit" stand-ins when there is no shadow pass.
- `LevelRendererMixin`: one new hook where the game has prepared its terrain and not yet opened the main
  pass, `require = 0`.
- Depth: the shadow map must hold what the pack compares against, `z * 0.5 + 0.5` of the shadow clip
  position. `DepthConvention` already describes the game's clip and depth mapping per backend; the shadow
  pass uses it so the stored value is the same on Vulkan and OpenGL. The shadow depth test is "nearer wins"
  in that convention whatever the main pass uses.

### What decides the order of work

The sun-view terrain draw has only been read, not run. The plan's first task is a probe: draw terrain depth
from a fixed overhead light into a texture and show it in a corner of the screen, on Vulkan and OpenGL, with
direct and indirect terrain drawing. If the probe fails, the plan stops there and the design is revisited
with the user before anything else is built.

## Failure handling

- A `shadow` program that does not compile is a pack error with its file and line. Like the gbuffer
  programs, when the pack has other programs that load, it runs without its shadow pass and the chat says
  so; shadow textures then read as fully lit.
- A failure while the shadow pass is drawn stops the pack after the frame (`failDuringFrame`). The game's
  section list and projection are restored in every case, and the game draws its frame.
- If the new hook is absent after a game update, the pack runs without a shadow pass, with one warning.
- A `shadowMapResolution` that is not a whole number from 1 to 8192 is a pack error. (First written as "a
  positive power of two"; relaxed after review at the user's word, since nothing needs a power of two.)
- The existing rules hold: a failing pack never crashes the game.

## Testing

Core tests:

- `ShadowMatrices`: at noon the light looks straight down; at night the moon is the light;
  `sunPathRotation` tilts it; the origin snaps to the interval; each inverse times its matrix is identity; a
  point `shadowDistance` away maps to the edge of the map.
- `ShadowSettings`: defaults; values behind `#if`; a bad resolution is an error; conflicting values warn.
- Rewriter: `sampler2DShadow shadowtex1` becomes `sampler2D` with comparison through the helper for
  `shadow2D` and `texture`; `texelFetch` on it is untouched; the output compiles with shaderc; a
  `sampler2DShadow` of another name is still an error.
- `program.<name>.enabled=false` removes a program, including behind a conditional.
- A pack with a shadow program compiles it and lists its draw buffers and samplers; a shadow program sampling
  `shadowtex0` is a pack error; a pack without one compiles as before and warns when a program samples a
  shadow texture.

Test pack `afterglow-shadow-test`: a `shadow` program that writes a tint to `shadowcolor0` for translucent
blocks; a terrain program that darkens fragments the shadow map says are occluded, using `sampler2DShadow`;
a `final` that shows `shadowtex0` in a corner of the screen.

In game, from screenshots the game saves itself:

1. The test pack on Vulkan and on OpenGL: shadows fall on terrain away from the light, tinted under glass or
   water; the corner shows the world from above; no errors.
2. The slice 1 to 6 test packs: load with no errors and look as before, on Vulkan; the terrain pack on OpenGL.
3. Complementary with no option overrides: the survey shows no shadow blockers; it loads with its shadow
   program; paired pictures with the pack on and off are recorded and described in the README, whatever they
   show. Complementary with `SHADOW_QUALITY=-1` still runs as after slice 6.
4. Cost: frame time with and without the shadow pass, and load time, recorded in the README.

For the user, since they need movement or key presses: walk around with Complementary and watch shadows at
the edge of the screen and when turning; F10 twice and F9 once with the pack active.

## Done means

- All core tests pass and every in-game line above that does not need the user is checked.
- Complementary runs at its default settings with terrain shadows. If the picture is wrong, the cause is
  investigated: a defect of this slice is fixed with a test first; one that needs a feature outside this
  slice is recorded in the README as what remains, and the slice still counts as done.
