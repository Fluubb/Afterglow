# Afterglow slice 3: terrain vertex data

Date: 2026-10-10
Status: design approved in conversation, awaiting review of this document
Builds on: slice 2 (`2026-10-10-afterglow-slice2-gbuffers-design.md`, merged at `76ff146`)

## Purpose

Since slice 2 a pack's `gbuffers_terrain` program draws terrain, but with a constant up normal and zeros
for the block ID, tangent and mid-texture coordinate. Nearly every published pack lights and animates
terrain from those four inputs.

Slice 3 gives terrain gbuffer programs correct `gl_Normal`, `mc_Entity`, `at_tangent` and
`mc_midTexCoord`, without growing the terrain vertex and without adding measurable meshing work.

It is judged by our own test pack. Published packs are tried and their remaining gaps are listed, but "a
real pack looks right" is not the bar: that also depends on shadows, more uniforms and pack options.

## Decisions made with the user

- All four attributes are in scope, proven with a test pack on Vulkan and OpenGL.
- Approach: compute what can be computed in the vertex shader, and store only the block ID, in bits the
  vertex already has. Chosen over an extended vertex format (28 to 48 bytes per vertex, about 70% more
  terrain vertex memory and upload, more meshing work) because performance is a hard requirement.
- The approach was tested before being chosen (see "Experiment results").
- Performance is held to budgets for vertex memory, meshing time and frame time.

## Facts read from the 26.3 client jar

- The terrain vertex format (`DefaultVertexFormat.BLOCK`) is 28 bytes: Position `RGB32_FLOAT`, Color
  `RGBA8_UNORM`, UV0 `RG32_FLOAT`, UV2 `RG16_SINT`. Read as 32-bit texels that is 7 texels per vertex:
  position in texels 0 to 2, UV0 in texels 4 and 5.
- UV2 is the lightmap coordinate. Each of its two 16-bit components only ever holds 0 to 240, so the high
  byte of each is free: 16 spare bits per vertex.
- Terrain quads are written through the 11-argument `BufferBuilder.addVertex`, which takes the packed
  light value and has a fast path for the block format. Fluids set light through `setUv2`/`setLight`.
- `SectionCompiler.compile` meshes one section; it iterates blocks and creates one `BufferBuilder` per
  layer. Meshing runs on worker threads.
- Terrain meshes of a layer live in one shared `UberGpuBuffer` created in
  `SectionRenderDispatcher.lambda$new$0` with usage `USAGE_VERTEX`, heaps of 128 MB, and allocations
  aligned to the vertex size.
- On the multi-draw-indirect path (`ChunkSectionsToRender$DrawIndirect`) a group binds one vertex buffer
  slice at slot 0 and issues indirect indexed draws whose base vertex is the section's offset. The other
  path (`$DrawSeparate`) draws sections one by one with `drawMultipleIndexed`.
- Vanilla already reads a buffer by index in a shader: `clouds.vsh` declares `uniform isamplerBuffer`,
  its layout uses `UniformType.TEXEL_BUFFER` with a format, the buffer has
  `USAGE_UNIFORM_TEXEL_BUFFER`, and it is bound with `RenderPass.setUniform(String, GpuBuffer)`.
- Vanilla's `terrain.vsh` reads the lightmap coordinate only through `sample_lightmap` from
  `minecraft:sample_lightmap.glsl`. Includes are resolved in `GlslCompiler.processInclude`.

## Experiment results (branch `spike/slice3-experiments`, never merged)

Run on an RTX 4060, Vulkan and OpenGL, on the multi-draw-indirect path.

1. With `USAGE_UNIFORM_TEXEL_BUFFER` added to the terrain vertex buffer and allocations aligned to four
   vertices, a vertex shader that reads its quad's first three corners through a `samplerBuffer` computes
   the correct face normal for all terrain, on both backends, with no errors.
2. A marker written into bit 8 of the first lightmap component during meshing reaches the shader.
3. Replacing `sample_lightmap.glsl` with a version that masks each component with 255 is picked up by
   vanilla's own pipelines. Terrain drawn by vanilla shaders with marker bits present showed a warm tint
   without the mask and looked normal with it; the two captures were not taken from the same position.
4. Frame times across the experiment runs were 1.65 to 2.07 ms against 1.77 to 1.80 ms for vanilla in
   the same session, with the player moving. No cost is visible; a small one is not excluded.

Not covered by the experiment: the `DrawSeparate` path; devices with small texel-buffer limits; a
controlled timing.

## Scope

In scope:

- `gl_Normal`, `at_tangent` and `mc_midTexCoord` for terrain, computed per quad in the vertex stage.
- `mc_Entity` for terrain from the pack's `block.properties`.
- The three always-on changes this needs (lightmap mask, texel-buffer usage, quad alignment).
- Fallback to slice 2 behaviour where the approach cannot run.

Out of scope:

- Tangents and mid-texture coordinates for entities (they keep real normals and zeros for the rest).
- Smooth normals: every terrain quad gets its flat face normal, which is what vanilla terrain has.
- `block.properties` preprocessor lines (`#if`, `#ifdef`, `#define`), `item.properties`,
  `entity.properties`, and `mc_Entity.y`/`.z` (render type and others read as 0).
- Legacy numeric block IDs for packs with no `block.properties`.
- Everything out of scope in slice 2 that this slice does not name.

## Design

### Computed per quad

The terrain vertex prelude gains a quad fetch. A vertex finds its quad's first corner as
`gl_VertexIndex - (gl_VertexIndex & 3)`, which is valid because sections are aligned to four vertices and
terrain is made only of quads. It reads the corners' positions and texture coordinates from the terrain
vertex buffer bound as a texel buffer of `R32_FLOAT`, and derives:

- normal: `normalize(cross(p1 - p0, p2 - p0))`;
- tangent: from the position and texture-coordinate edges of the first three corners, with handedness in
  `w` (the sign that makes `cross(normal, tangent) * w` the bitangent);
- mid-texture coordinate: the mean of the four corners' texture coordinates.

Degenerate quads (zero area, or zero texture-coordinate area) get the normal `(0, 1, 0)` and the tangent
`(1, 0, 0, 1)` instead of NaN.

The rewriter maps `gl_Normal`, `at_tangent` and `mc_midTexCoord` to these values and drops the pack's own
`attribute` declarations for the latter two. Only the values a program actually uses are computed.

### Stored: the block ID

- Core parses `shaders/block.properties`: lines `block.<id> = <entries>`, where an entry is a block name
  with optional namespace and optional `property=value` pairs, for example
  `minecraft:tall_grass:half=upper`. Continuation lines ending in a backslash are joined. Comments and
  preprocessor lines are skipped; skipped preprocessor lines are counted and reported once.
- The result is a table from block name plus state conditions to ID. Core has no game types: the mod
  resolves each game block state against the table once at pack load and builds an array indexed by the
  game's block state ID.
- IDs must fit 16 bits. An ID above 65535 is a pack warning and that entry is ignored.
- During meshing the current block's ID is placed in the high bytes of the lightmap coordinate: low 8
  bits in the first component, high 8 bits in the second. The stored value is the ID; 0 means "not
  listed", and the shader turns 0 into -1 for `mc_Entity.x`, as OptiFine reports unlisted blocks.
- The cost per section is one array lookup per block and one bitwise OR per vertex.
- Bits are written only while the active pack has a non-empty block table. When the table changes (pack
  loaded, reloaded with a different table, turned off, toggled) all chunks are rebuilt once.

### Always-on changes

These apply whenever the mod is installed, because they cannot be switched at run time or must cover
vanilla's own shaders:

1. `minecraft:sample_lightmap.glsl` is replaced with the same function plus a mask of 255 on each
   component. Without bits set this is a no-op.
2. Terrain vertex buffers are created with `USAGE_UNIFORM_TEXEL_BUFFER`.
3. Terrain vertex allocations are aligned to four vertices (112 bytes) instead of one, wasting at most
   84 bytes per section.

Each is a mixin with `require = 0`. If one does not apply, the feature it enables is off (see
"Fallbacks"), and the game still starts.

### Binding

When a pack-program terrain variant is the current pipeline and a vertex buffer is bound at slot 0, the
mod binds the same buffer as the texel buffer. This reuses the hook on the render pass from slice 2.

### Fallbacks

Terrain programs run in slice 2 mode (constant up normal, zero tangent and mid-texture coordinate,
`mc_Entity.x = -1`) when any of these holds, with one log line saying which:

- the game is not using the multi-draw-indirect terrain path;
- the texel-buffer usage or alignment mixin did not apply;
- the terrain variant with the quad fetch fails to compile or its texel buffer fails to bind.

A pack never fails to load because of this slice. Block IDs do not depend on the quad fetch and keep
working in the first and third case; they are off if the lightmap mask did not apply, since writing the
bits would then break vanilla-shaded terrain.

## Components

Core (`dev.afterglow.core`, unit tested):

1. `BlockProperties`: parser and the resulting table; `int idFor(String namespace, String name,
   Map<String, String> state)`.
2. `VertexLayout` (changed): a terrain prelude with the quad fetch, and a variant without it for the
   fallback.
3. `GlslRewriter` (changed): maps the three computed inputs and `mc_Entity`; reports which of them a
   program uses.
4. `PackCompiler` (changed): loads the block table, compiles terrain programs in both prelude variants,
   and validates them against stand-in includes with a `samplerBuffer`.

Mod (`dev.afterglow.mod`, verified in game):

5. `BlockIds`: resolves the core table against the game's block states into an array; knows whether a
   table is active and triggers the chunk rebuild when that changes.
6. Mesher hooks: one in `SectionCompiler` that records the current block's ID for the buffers of the
   section being compiled, and one in `BufferBuilder` that ORs it into the light value on the block
   path, for both the quad fast path and the fluid path. No thread-local lookup per vertex.
7. Always-on hooks: the include replacement, the buffer usage flag and the alignment.
8. `PipelineVariants` (changed): terrain variants declare the texel buffer and use the quad-fetch
   prelude when available.
9. Render pass hook (changed): binds the texel buffer for terrain variants.

## Performance budgets

- Vertex memory: the terrain vertex stays 28 bytes. Checked by reading the format's vertex size in a test
  run and by the absence of any second terrain buffer.
- Meshing: with a pack that has a block table active, total section compile time for a fixed full
  rebuild of the loaded area is within 5% of the build before this slice, median of five rebuilds each.
- Frame time: with the slice 3 test pack, average frame time on Vulkan is within 5% of the slice 2 build
  running the slice 2 test pack at the same spot, median of three runs each. The scene is pinned first
  (spectator mode, fixed position and view, fixed time, weather off) and the player does not move during
  runs. If the scene cannot be confirmed pinned from the log, the measurement is repeated, not reported.
- A miss is profiled and reported to the user, who decides. It is never waved through.

## Testing

Core tests:

- `BlockProperties`: plain names, default and explicit namespaces, state conditions, several entries per
  line, continuation lines, comments, skipped preprocessor lines, duplicate blocks (first ID wins), IDs
  out of range, malformed lines reported with their line number.
- Rewriter: each of the four inputs in the quad-fetch layout and in the fallback layout; programs that
  use none of them get no fetch code; line numbers preserved.
- Compiler: the test pack's terrain program compiles to SPIR-V in both prelude variants, with and without
  `MULTIDRAW_TERRAIN` and `ALPHA_CUTOUT`.
- Slice 1 and 2 tests stay green.

Test pack `afterglow-terrain-test`: four vertical bands showing the normal, the block ID (blocks listed
in its `block.properties` drawn in distinct flat colours, others unchanged), the tangent, and the
mid-texture coordinate.

In game, on Vulkan and on OpenGL:

1. Normals band: tops, the four sides and undersides each have their own colour, and every face of one
   orientation has the same colour.
2. Block ID band: the listed blocks, and only those, show their colours, including a block distinguished
   by a state condition.
3. Tangent band: consistent colour per face orientation; mid-texture band: one flat colour per quad.
4. With no pack, and with the pack toggled off, terrain, water and lighting look exactly like vanilla by
   day, at night and in a cave.
5. Turning the pack on and off rebuilds chunks once and leaves no stale IDs.
6. The slice 1 and slice 2 test packs look as before.
7. F9, F10, F3+T, resize, minimise and restore, leave and rejoin.
8. The three performance budgets.

## Done means

- All core tests pass.
- Every in-game line is checked on both backends, with the budgets met or their miss decided by the user.
- The fallbacks are exercised at least by forcing each condition in a development run, and the game
  renders terrain in slice 2 mode without errors.
- One published pack is tried and what it still lacks is written down in the README.

## Amendments after implementation (2026-10-10)

- Tangent handedness: the design above gave the wrong sign. `at_tangent.w` is the sign of
  `dot(bitangent, cross(tangent, normal))`, as in Iris's `NormalHelper` and as packs expect.
- The pack's `mc_Entity`, `at_tangent` and `mc_midTexCoord` declarations are replaced by globals declared once in
  the generated header, so a pack that declares them inside an untaken `#ifdef` compiles.
- The quad fetch is built only for the two multi-draw terrain pipelines, and is used only once the vertex-buffer
  hook has been seen running. `-Dafterglow.noQuadFetch=true` turns it off.
- Performance, accepted by the user: vertex size 28 bytes; meshing medians 8.96 ms against 9.57 ms per section
  (runs ranged 5.8 to 13.4 ms, so 5% is not resolvable); frame time 1.15 times the slice 2 build by the budget as
  written, which compared two different test packs; with the same pack and the quad fetch on against off,
  2.29 ms against 2.31 ms.
- Published pack tried: Complementary Reimagined r5.9.3. It does not load; the README lists what it needs.
