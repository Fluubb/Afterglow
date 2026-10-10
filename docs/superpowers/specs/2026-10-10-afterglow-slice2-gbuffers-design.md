# Afterglow slice 2: gbuffer plumbing

Date: 2026-10-10
Status: design approved in conversation, awaiting review of this document
Builds on: `2026-10-10-afterglow-slice1-design.md` (post-processing passes, merged at `76ff221`)

## Purpose

Slice 1 runs a pack's `composite` and `final` programs over the frame vanilla has drawn. Those programs
expect buffers filled by the pack's own `gbuffers_*` programs, so real packs do not yet look as intended.

Slice 2 makes a pack's `gbuffers_*` programs draw opaque terrain and entities into the pack's buffers, on
Vulkan and OpenGL, so that `composite` and `final` read real gbuffer contents.

This slice is plumbing. It is judged by our own test pack, not by a published pack. Published packs will
still look wrong on terrain, because the data they need there does not exist yet (see "Known wrong").

## Decisions made with the user

- Scope is plumbing only. Extending terrain vertex data is the next slice.
- Pack programs cover opaque terrain and entities. Everything else keeps vanilla shading.
- Performance is a hard requirement, judged by a budget against vanilla (see "Performance budget").
- No native (Rust) code. The mod's per-frame work is a few passes, one small buffer write and a map
  lookup per pipeline bind; frame time is spent on the GPU and in the game's draw submission. Reconsider
  only if a later slice gives the mod heavy CPU work of its own, and only after measuring.
- The design must leave a clean extension point for a Sodium adapter (roadmap slice 4), without building
  that adapter now.

## Scope

In scope:

- Solid and cutout terrain drawn with `gbuffers_terrain`.
- Entities drawn with `gbuffers_entities`; block entities with `gbuffers_block`.
- The fallback chain when a pack lacks a program:
  - terrain: `gbuffers_terrain` → `gbuffers_textured_lit` → `gbuffers_textured` → `gbuffers_basic` → vanilla
  - entities: `gbuffers_entities` → `gbuffers_textured_lit` → `gbuffers_textured` → `gbuffers_basic` → vanilla
  - block entities: `gbuffers_block` → `gbuffers_terrain` → then as terrain
- Several colour targets per gbuffer program, chosen with `DRAWBUFFERS` / `RENDERTARGETS`.
- Removing the per-frame allocations the slice 1 review found.

Out of scope (drawn with vanilla shading into `colortex0`, so nothing disappears):

- Water and other translucent terrain, translucent entities.
- Sky, sun and moon, stars, clouds, weather, particles, the world border, block outlines.
- The hand.
- Shadow passes, `deferred` programs, pack options, custom textures, per-buffer clear directives.
- Sodium or any other mod that replaces terrain drawing.

Known wrong until the terrain vertex data slice:

- Terrain vertices have no normal. Packs read a constant up vector `(0, 1, 0)` for `gl_Normal` on terrain.
- `mc_Entity`, `at_tangent` and `mc_midTexCoord` read as zero everywhere.
- Entities do get real normals.

## Facts read from the 26.3 client jar

- `LevelRenderer.addMainPass` schedules a frame-graph pass whose body (`lambda$addMainPass$0`) opens one
  render pass on the main colour and depth targets with
  `CommandEncoder.createRenderPass(Supplier, GpuTextureView, Optional, GpuTextureView, OptionalDouble)`,
  then calls `executeSolid` (terrain, then prepared entity and feature draws) and
  `executeClassicTransparency` on that same pass, then runs OIT, outline and overlay steps in passes of
  their own.
- The sky is drawn earlier, in its own pass, into the main target. The main pass does not clear colour.
- Every caller of `RenderPass.setPipeline` obtains its pipeline from
  `RenderSystem.getCompiledPipeline(RenderPipeline)`. This holds for terrain
  (`ChunkSectionsToRender$DrawIndirect`, `$DrawSeparate`), entities and items (`PreparedRenderType`),
  particles, sky, clouds, weather, GUI and post effects.
- Terrain pipelines: `SOLID_TERRAIN`, `CUTOUT_TERRAIN`, `TRANSLUCENT_TERRAIN` and a `_MULTIDRAW` form of
  each, which is vanilla's multi-draw-indirect path.
- `DefaultVertexFormat.BLOCK` is Position, Color, UV0, UV2. `DefaultVertexFormat.ENTITY` is Position,
  Color, UV0, UV1, UV2, Normal.
- Vanilla `terrain.vsh` positions a vertex as
  `Position + (ChunkPosition - CameraBlockPos) + CameraOffset`, takes `ModelViewMat` from the
  `TerrainUniform` block and `ProjMat` from the projection include, and takes `ChunkPosition` either from
  the `ChunkSection` block or, on the multi-draw path, from per-instance attributes.
- Vanilla shaders pull shared declarations in with `#include <minecraft:...>`; the game resolves these
  through `ShaderSource.getInclude`.
- `RenderPipeline` has a protected constructor and getters for all of its state.
  `ColorTargetState` carries a format and a write mask, including `WRITE_NONE`.
- `RenderPassDescriptor.Builder` accepts several colour attachments.

Not yet verified, and settled during planning by a small experiment each:

1. A mixin can redirect the `createRenderPass` call inside `lambda$addMainPass$0`.
2. A pipeline whose fragment shader writes only output 0 is accepted in a pass with more colour
   attachments when the extra targets use `WRITE_NONE`, on both backends.
3. Compiling a variant of every vanilla pipeline at pack load is fast enough not to matter (target: under
   two seconds on the development machine).
4. With "improved transparency" on, the main pass is still opened by the same call.

If experiment 2 fails, the fallback is to append a generated zero write for each extra output to the vanilla
fragment source. If experiment 1 fails, the design needs revisiting with the user before going further.

## Approach

Substitute at the pipeline lookup, and use the game's own colour target as `colortex0`.

Rejected alternatives:

- A separate gbuffer pre-pass that redraws opaque geometry. It submits all opaque geometry twice per frame.
- Replacing vanilla's shader sources through the game's shader loader. It cannot add colour targets, it
  changes the same pipelines where they are used in the GUI, and it cannot be toggled without a full
  resource reload.

## Components

### Core (`dev.afterglow.core`, no game imports, unit tested)

1. **`DrawKind`**: the kinds of draw a pack program can serve in this slice: `TERRAIN_SOLID`,
   `TERRAIN_CUTOUT`, `ENTITY`, `BLOCK_ENTITY`.
2. **`ProgramSelector`**: given the set of program names a pack contains, returns the program for a
   `DrawKind` by walking the fallback chain, or "vanilla" when the chain is exhausted.
3. **`ShaderPackLoader`** (extended): also finds `gbuffers_*` programs. A pack with gbuffer programs but no
   `composite` or `final` is valid.
4. **`VertexLayout`**: describes what a vertex stage can read for a `DrawKind`: the attribute names and
   types, how the position is assembled, which include files declare the matrices, and which legacy
   inputs have no source and read as constants.
5. **`GlslRewriter`** (extended) gains a gbuffer mode driven by a `VertexLayout`:
   - `gl_Vertex`, `gl_Color`, `gl_MultiTexCoord0`, `gl_MultiTexCoord1`, `gl_Normal` map to the layout's
     attributes, or to its constants where there is no source.
   - `gl_ModelViewMatrix`, `gl_ProjectionMatrix`, `gl_ModelViewProjectionMatrix`, `gl_NormalMatrix` and
     `ftransform()` map to vanilla's matrices.
   - The samplers `texture` / `gtexture` and `lightmap` map to vanilla's `Sampler0` and `Sampler2`.
   - `mc_Entity`, `at_tangent`, `mc_midTexCoord` become zero constants.
   - Cutout draws get vanilla's alpha discard after the pack's fragment code has written output 0.
   - The slice 1 rules still apply: uniform block, explicit varying locations, `gl_FragData`.
6. **`PackCompiler`** (extended): compiles each selected gbuffer program once per `DrawKind` it serves, and
   reports which colour buffers each writes. Validation needs the text of vanilla's include files; these
   are passed in by the caller, and tests use small stand-ins with the same declarations.
7. **`ProgramMapping`**: the table from a pipeline key to a `DrawKind`. Core defines the table type and
   the lookup; it holds no vanilla names.

### Mod (`dev.afterglow.mod`, verified in game)

8. **`VanillaMapping`**: fills `ProgramMapping` for vanilla: the four opaque terrain pipelines, the opaque
   entity pipelines, and block entities. This is the extension point: an adapter for another renderer
   adds entries for its own pipelines.
9. **`GbufferPass`**: one mixin redirect on the call that opens the main pass. When a pack with gbuffer
   programs is active it opens the pass with the pack's extra colour buffers attached and cleared to
   zero, and marks the gbuffer pass as active until that pass closes. Otherwise it calls through
   unchanged.
10. **`PipelineVariants`**: one mixin on `RenderSystem.getCompiledPipeline`. While the gbuffer pass is
    active it returns the variant of the requested pipeline:
    - a mapped pipeline gets the pack program for its `DrawKind`, with the pass's colour targets;
    - any other pipeline gets its own vanilla shaders, with the extra targets write-masked off.
    Variants are held in an identity map. Variants of every pipeline in `RenderPipelines` are compiled at
    pack load. A pipeline first seen during a frame (another mod's) is compiled then and logged once.
    Outside the gbuffer pass the mixin returns immediately.
11. **`PassRunner`** (changed): `colortex0` is the game's main colour texture when the pack's format for it
    equals the main target's format, so there is no copy in and no copy out. Otherwise the mod keeps its
    own `colortex0` and copies in and out as slice 1 does. Buffers written by gbuffer programs are not
    cleared or flipped before `composite` runs.
12. **`PackManager`** (changed): a pack with no gbuffer programs behaves exactly as in slice 1. The redirect
    target missing at startup is logged and the mod runs in slice 1 mode.

## Per-frame flow

1. Vanilla draws the sky into the main target.
2. Vanilla opens the main pass. The redirect attaches `colortex1` and up, cleared, and sets the active flag.
3. Vanilla submits terrain and entities. Each lookup returns the pack-program variant.
4. Vanilla submits the rest of that pass. Lookups return write-masked vanilla variants.
5. The pass closes and the flag clears. Later vanilla passes run untouched on the main target.
6. After the level is drawn, depth is converted, and `composite` and `final` run as in slice 1.

## Failure handling

- A gbuffer program that fails to compile fails the pack at load, with pack file and line in chat. The
  game renders as vanilla.
- A variant that fails to compile during a frame turns the pack off with one chat message. The pass that
  is already open finishes with vanilla pipelines; no pass is left half-configured.
- The active flag is cleared when the pass closes and again at the end of the frame, so an exception in
  vanilla code cannot leave it set.
- The existing rule holds: a failing pack never crashes the game.

## Performance budget

- Target: with a pass-through gbuffer pack (programs that reproduce vanilla's colour and do nothing else),
  average frame time on Vulkan is within 5% of vanilla.
- Method: same world seed, position, view direction, time of day, render distance and resolution; vsync
  off and frame rate uncapped; average frame time over 30 seconds; three runs each for vanilla and for the
  mod, compared by their medians.
- A miss does not fail silently and does not pass silently: the cause is profiled and reported, and the
  user decides whether to accept it, fix it or stop.
- The mod's render path allocates nothing per frame in steady state.

## Testing

Core tests:

- `ProgramSelector`: each fallback chain, including a pack with none of the programs.
- `GlslRewriter` gbuffer mode: each legacy input for the terrain layout and for the entity layout; the
  constants for inputs with no source; the cutout discard; line numbers preserved.
- `PackCompiler`: the new test pack's gbuffer programs compile to SPIR-V with the game's compiler
  settings, against stand-in include files.
- Slice 1's 74 tests stay green.

Test packs:

- `afterglow-gbuffers-test`: terrain and entity programs write albedo to `colortex0`, normals to
  `colortex1` and lightmap coordinates to `colortex2`; `final` shows the three as vertical bands.
- `afterglow-passthrough`: gbuffer programs that reproduce vanilla's colour, for the performance budget.

In game, on Vulkan and on OpenGL:

1. The band image: albedo shows textured terrain and entities; the normals band is a flat colour on
   terrain and varies across an entity's faces; the lightmap band is bright in daylight and dark in a cave.
2. Classic and improved transparency settings both work.
3. Water, sky, clouds, particles and the hand are present and look as in vanilla.
4. F10 toggle, F9 reload, F3+T, window resize, minimise and restore, leave and rejoin a world.
5. The slice 1 test pack looks exactly as before.
6. A pack whose `gbuffers_terrain` has a compile error fails with the file and line, and the game renders
   as vanilla.
7. The performance budget, on Vulkan.

## Done means

- All core tests pass.
- Every in-game line above is checked on both backends, with the performance budget met or its miss
  decided by the user.
- The four experiments listed under "Not yet verified" are run and their results recorded in the plan.

## Amendments after the planning experiments (2026-10-10)

The four experiments were run as throwaway code on branch `spike/slice2-experiments` (never merged), on an
RTX 4060 with the development world.

1. Redirecting the `createRenderPass` call inside `lambda$addMainPass$0` works. The mixin applies and the
   main pass opens with two colour attachments.
2. A vanilla pipeline is accepted in a two-attachment pass when its second target is declared with
   `WRITE_NONE`. The frame is correct on Vulkan and on OpenGL and the log has no errors. The fallback
   (generated zero writes) is not needed.
3. Variants of all 99 single-target pipelines in `RenderPipelines` compile in 454 to 535 ms on Vulkan and
   807 ms on OpenGL. Pipelines with no colour target or more than one are left alone.
4. With improved transparency on, the main pass is opened by the same call and renders correctly.

First timing, not yet the budget measurement (one run each, scene not controlled): vanilla 1.88 to 1.99 ms
per frame, the two-attachment pass with variants 1.86 to 1.95 ms. The redirect and the per-bind lookup
(about 12 lookups per frame) are not measurable at this resolution of measurement.

Changes to the design that came out of reading the jar for the plan:

- Block entities are drawn with the same pipelines as entities, so they cannot be told apart at the
  pipeline lookup. In this slice both run `gbuffers_entities`. `gbuffers_block` is deferred, and
  `DrawKind` has two values, `TERRAIN` and `ENTITY`. Solid versus cutout is not a separate kind: vanilla
  passes `ALPHA_CUTOUT` to the shader as a define, and the variant keeps the original pipeline's defines.
- Mapped entity pipelines are `ENTITY_SOLID`, `ENTITY_SOLID_Z_OFFSET_FORWARD`, `ENTITY_CUTOUT_CULL`,
  `ENTITY_CUTOUT` and `ENTITY_CUTOUT_Z_OFFSET`. Glint, dissolve, armour, item and `*_BLOCK` pipelines keep
  vanilla shading. The red hurt overlay is not applied by pack programs in this slice.
- Vanilla never binds the mod's uniform block, so the mod binds it itself whenever one of its pack-program
  variants is set on the pass. This needs one more mixin, on the game's render pass implementation, and
  is the first thing the plan verifies in game.
- The uniform block must be filled before the main pass opens, so frame inputs are captured at the start
  of `LevelRenderer.render` instead of at its end.
- A gbuffer program must have both a `.vsh` and a `.fsh`; a missing one is a pack error.
- Changed at the user's request after the branch review: a pack whose gbuffer programs fail to compile, or use
  something not supported yet, is no longer rejected when it also has `composite` or `final` programs. Those
  run as in slice 1, and chat says the pack loaded without its gbuffer programs and why. A pack with only
  gbuffer programs still fails as a whole.
- Performance: the user accepted the evidence gathered (no measurable difference between vanilla and the
  two-target pass with vanilla shaders in the planning experiment; the Task 7 comparison with the
  pass-through pack was not like-for-like and its scene was not controlled).
- Not implemented from item 11: an own `colortex0` when the pack's format differs from the main target.
  Gbuffer programs always draw output 0 into the game's main colour target, and the mod logs a warning.
