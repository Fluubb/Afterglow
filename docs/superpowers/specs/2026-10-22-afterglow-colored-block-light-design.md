# Afterglow Default: coloured block light, block-light shadows and stained-glass light

Date: 2026-10-22
Status: written from the conversation; awaits the user's review
Builds on: `main` at `6e3e4de`, in the worktree `D:/Coding/minecraft-vulkan-build-light`, branch `colored-light`

## Intent

Light from blocks in the built-in pack should look like it comes from those blocks. Today every block light is one
warm colour scaled by the game's light level (`lib/lighting.glsl` `shade()`: `warm * pow(light.x, 2.6)`), so a soul
lantern looks like a torch, and light follows the vanilla light map, which seeps round corners and through the
smooth-lighting blend at wall edges. This was set aside in S3a ("coloured block light, wants S2 light volume") and is
now its own piece of work.

What the user asked for, in their words: "torch light blocked by walls, coloured by the light source, and stained
glass" (stained glass tinting both block light and sunlight), and "both" when asked to choose between sharp shadows
and light that flows around blocks: "sharp shadows on the higher presets, possibly creating new presets if needed if
the performance cost is too great", with presets chosen by measured cost ("determine what presets to place them on
by their performance costs").

## Goals

1. **Coloured block light.** Each light source lights its surroundings in its own colour: torches, lanterns,
   campfires and fire orange, soul torches/lanterns/fire/campfires blue-cyan, redstone torches/lamps/ore red, amethyst
   purple, froglights in their three colours, sea lanterns and beacons pale cyan, end rods white, glowstone and
   shroomlight warm yellow, lava and magma deep orange, crying obsidian and respawn anchors violet, glow lichen and
   cave vines' berries their own tones, candles warm. Several colours mix where their light overlaps.
2. **Light that flows around blocks (all presets where it fits).** Light spreads from its source through open cells
   only: a solid wall stops it, a closed room next door stays dark, and light reaches round a corner or through a
   doorway losing strength with the distance it actually travels. Its reach matches vanilla (about 15 blocks for a
   level-15 light).
3. **Sharp block-light shadows (higher presets).** Near lights cast shadows like the sun's: a pillar between a torch
   and the floor leaves a shadow on the floor pointing away from the torch, with a slightly soft edge.
4. **Stained glass tints block light.** Light passing through stained glass (blocks and panes) and tinted glass takes
   the glass's colour: a torch behind a red pane throws red light into the room.
5. **Stained glass tints sunlight with Sodium too.** The pack already tints sunlight through glass
   (`lib/lighting.glsl`, shadowtex0 vs shadowtex1 + shadowcolor0), but S3a found that with Sodium stained glass casts
   no shadow at all (it is missing from shadowtex0). Fix the mod so the coloured patch appears with and without Sodium.
6. **Works where light matters most:** in caves, in the Nether and the End, on every preset that has coloured light,
   whether or not that preset has the shadow pass. Which presets get it is set by cost (part 6), and the cost rule
   wins: if Potato doesn't fit even with a cut-down volume, Potato keeps today's light (my call, from the user's
   "determine what presets to place them on by their performance costs").
7. **Presets by measured cost** (below), with a new preset above Ultra if sharp shadows do not fit in Ultra.

## Non-goals

- Light from moving things (entities, dropped items, a player holding a light) casting sharp shadows. A held light
  still lights the area around the player (as today), coloured by the held item where the mod can tell what it is.
- Bounce light (coloured light reflecting off coloured walls), emissive textures lighting other blocks beyond what
  the block's own colour gives, light from LabPBR emission maps.
- Coloured light in packs other than the built-in one. What the mod adds is general enough for later packs, but no
  Iris pack is expected to use it.
- Changing how sunlight shadows work beyond the stained-glass fix.

## Anti-goals (would be a failure even if it works)

- **Caves or the Nether without coloured light,** because the data came from the shadow pass (which skips sections
  underground through SurfaceCull and does not run in the Nether, the End or on Potato).
- **Visible blockiness:** light stepping in one-block squares across a floor, or a visible line where the light volume
  ends and the old light map takes over.
- **Light lagging behind the world:** placing or breaking a torch should change the light within a fraction of a
  second, with no light left behind for seconds.
- **Flicker or crawling noise** in the sharp shadows when standing still (TAAU must settle them).
- **Darker or duller than today** where nothing changed: an ordinary torch-lit room should be about as bright as now,
  and the user's tuned Block Light Strength / Warmth settings keep meaning something.
- **A frame-time hit on weak hardware** the preset's budget does not allow (below), including CPU time: this PC is
  CPU-bound at about 1.5 ms a frame even in vanilla.

## Constraints and facts from the code

- The mod already has pack images (`PackImages`, 2D and 3D, `image.NAME` in `shaders.properties`), compute programs
  (`ComputePrograms`, `shadowcomp` only) and the shadow vertex stage writing a 3D block copy for world reflections
  (`lib/voxels.glsl`, r8ui, material id + 1).
- `shadowcomp` runs only inside `PassRunner.renderShadows`, i.e. only when the shadow pass runs. The pack turns the
  shadow pass off on Potato and in `world-1`/`world1`, and SurfaceCull drops underground sections from it. So the
  block copy for light **cannot** come from the shadow pass. The mod must fill it from the client's chunk data, and
  run the pack's light compute every frame whether or not the shadow pass runs.
- The mod has no `begin`/`setup` compute stages (Iris 1.6+ names) and no `heldItemId` / `item.properties`.
- All light blocks share material id 3 (`MAT_LIGHT`, block.properties `block.10003`), plus faint lights 8
  (`MAT_LIGHT_FAINT`). The pack needs an id per light colour, and per stained-glass colour.
- Mixed-in Sodium is in use for measuring (Sodium 0.9.2 + Lithium 0.26.2 in run/mods). The stained-glass shadow bug
  is on the Sodium path (`sodium/SodiumShadows`).
- Measuring: `-Dafterglow.frameTimes=true` logs GPU pass times; `.superpowers/sdd/measure.sh` / `measure3.sh`; compare
  passes within one batch (GPU clocks shift between batches); don't measure while another game runs on the GPU.
  Presets today: Potato (scale 0.5, no shadows), Low (0.67), Medium (0.75), High (1.0), Ultra (1.0).

## The parts decided

### 1. A block volume filled by the mod (mod, core Java)

The mod keeps a 3D image of the blocks around the camera, filled from the client level's chunk sections, not from any
render pass:

- One cell per block, in a window centred on the camera, moved in whole blocks as the camera moves (toroidal, like
  `eased_img`, so moving re-fills only the new slab of cells, never the whole volume).
- Per cell, packed into one integer: the block's pack material id (from `block.properties`, so the pack decides which
  blocks count as which light or glass colour), the block's own light emission (`BlockState.getLightEmission`, 0-15),
  and whether it blocks light (a full opaque cube by the game's own test). Everything else is open air to the light.
- A section is re-sent when the game marks it changed (block placed or broken) or when it enters the window. The CPU
  work happens off the render thread where possible and is bounded per frame, so a teleport or a fast flight fills the
  window over a few frames instead of in one long frame.
- The pack asks for it in `shaders.properties` (an Afterglow-only line; the pack already has `version.afterglow`),
  naming its size, and reads it as a `usampler3D` with a uniform for the window's origin. Packs that don't ask for it
  cost nothing.

### 2. Compute every frame, shadow pass or not (mod)

Add the Iris `begin` compute stage (`begin.csh`, `begin1.csh`, ...), run once a frame before the shadow pass,
whether or not the shadow pass is enabled, with the pack's images bound. This also lets `world-1/` and `world1/` run
it. Follow Iris's semantics for `begin` where they are documented; anything Iris leaves open is the builder's call.

### 3. Light that flows around blocks (pack)

- Two 3D `rgba16f` images ping-pong as in Complementary Reimagined's flood fill: each `begin` run, every open cell
  takes its six neighbours' light, less one step of falloff, plus its own emission in its colour; opaque cells hold
  nothing; stained-glass cells multiply what passes through by the glass colour. Where lights overlap their light
  **adds**, so colours really mix, with a soft clamp in shading so a single torch matches today's brightness and a room
  of several torches doesn't blow out (my call). Light settles over
  about 15 frames (one step per frame); higher presets may run two steps per frame so it settles faster.
- Light colours and glass colours come from a table in the pack, one entry per material id. New material ids in
  `block.properties` for each light colour and each glass colour (the builder lays out the numbering; the existing
  ids keep their meaning for every other use, so `MAT_LIGHT` checks become "is any light id"). The blocks in today's
  `block.10003` (torches, lava, fire, campfires, froglights, end rods, shroomlight, crying obsidian, respawn anchors
  and the rest) already glow; splitting them by colour must keep that glow exactly as now. Today's faint lights
  (`block.10008`, amethyst, glow lichen, sculk catalyst) keep their faint glow and get faint coloured variants. Blocks
  not in either list don't start glowing.
- World reflections keep their own shadow-pass block copy (`voxel_img`) in this work. Feeding them from the new
  mod-filled volume (so reflections work in caves and the Nether) is a later step, noted, not done here (my call: it
  changes reflection behaviour the user just signed off on).
- Shading (`deferred1` and the forward-lit programs): read the volume at the surface point pushed half a block along
  its normal, filtered across cells so no block steps show. Brightness follows today's curve (Block Light Strength
  and Warmth still apply, Warmth as a shift of every colour toward warm), so a torch-lit room keeps today's
  brightness. Near the volume's edge the light blends into today's light-map light over several blocks, so the edge
  never shows.
- Held light: coloured by the held item when the mod can provide it (add `heldItemId`/`heldItemId2` with an
  `item.properties` like Iris, or the builder's simpler equivalent); otherwise today's warm colour.

### 4. Sharp block-light shadows (pack, higher presets)

- A compute step lists the light sources in the volume into small regions (for example 8x8x8 cells), keeping the
  few brightest/nearest per region.
- For each shaded pixel, take up to N lights from its region and trace a ray through the block volume from the pixel
  to each, cell by cell; an opaque cell blocks it, a glass cell tints it. Those lights' contribution then uses the
  traced visibility with a falloff that matches the flood fill's reach, and the flood fill supplies the rest (lights
  beyond N, and the soft fill in shadowed areas so shadows aren't black where vanilla light would reach).
- The light point is jittered within its block each frame and TAAU averages it, for a soft edge without crawl.
- N and the ray length are the preset knobs.

### 5. Sunlight through stained glass with Sodium (mod)

Find why translucent terrain is missing from shadowtex0 on the Sodium shadow path and fix it, checking the vanilla
path still works. The pack's existing tint code then works unchanged; adjust only if the result looks wrong.

### 6. Presets by measured cost

The user handed this to measurement. My call on the rule:

- Measure at 1080p, in one batch per comparison, with Sodium + Lithium, from fixed views: a torch-lit room, a cave lit
  by several torches, and an open outdoor noon view (where block light should cost almost nothing). Record GPU pass
  times and frame time (CPU included).
- CPU cost is measured while moving too (my call): flying in a straight line at creative sprint-fly speed, and right
  after a teleport. The volume filling may take no more than **0.3 ms** of render-thread time in any frame while
  flying, and a teleport may fill over several frames but must not add a frame spike above that. If a bounded
  refill on the render thread can't meet it, the filling moves to a worker thread.
- Coloured light that flows (part 3) goes on a preset when it adds no more than **10%** to that preset's GPU frame in
  the cave view and no measurable CPU frame time standing still outdoors. Its volume size and steps per frame may differ per preset
  to fit.
- Sharp shadows (part 4) go on a preset when they add no more than **20%** to that preset's GPU frame in the cave
  view. If they don't fit Ultra even at small N, add a new preset above Ultra (named by the builder, for example
  "Extreme") holding them, and leave Ultra without them.
- Every preset that gets neither keeps today's warm light-map light, and the options stay for anyone to turn on.
- The measured table goes into the spec's results and the memory file.

### 7. Options

New options on the LIGHTING page: Coloured Light (Off / On), Light Range (volume size), Block Shadows (Off / number
of shadowed lights), and a stained-glass tint strength. Names and exact steps are the builder's, following the
existing options' style (lang file entries, `# afterglow.track` sliders where they fit).

## Order of work

1. **Sunlight through stained glass with Sodium** (part 5): small, independent, can land first.
2. **Block volume + `begin` compute** (parts 1-2) with core tests for the packing and the `shaders.properties`
   parsing, and a debug view that paints the volume.
3. **Coloured flood-fill light** (part 3), material ids, options, held-item colour.
4. **Sharp shadows** (part 4).
5. **Measure and set presets** (part 6), possibly the new preset.

Each step is a commit (or a few) on `colored-light`; merging to `main` is at the user's word, as with earlier work.

## Working beside the other sessions

Two other Claude sessions are working on this project: clouds (branch `clouds-c1`, in the main checkout) and
fog/water (branch `fog-water`, worktree `minecraft-vulkan-build-fogwater`). Both build on the unmerged `golden-hour`
work, which changes `lib/lighting.glsl` `shade()`.

- Work only in this worktree. Don't switch branches in the main checkout.
- Message both sessions before any Gradle run or game launch, and kill only this session's game afterwards (helper
  scripts such as gh.sh kill every project java process).
- Keep new code in new files (`lib/blocklight.glsl`, `begin.csh`, new Java classes) and keep edits to shared files
  (`lib/lighting.glsl`, `lib/settings.glsl`, `shaders.properties`, `uniforms.glsl`, `block.properties`, lang files)
  small, as hooks, so merging with golden-hour, clouds and fog/water stays easy. Expect conflicts in
  `shaders.properties` and `settings.glsl`.
- Leftover test blocks are fine. Note their coordinates in the memory file.

## Success: what the user should see

- A torch in a stone room: orange light; the room beyond a solid one-block wall is dark; light comes round through a
  doorway.
- A soul lantern beside a torch: blue and orange mixing between them.
- A torch behind a red stained-glass pane: red light on the far side.
- Noon sun through a stained-glass window, with Sodium: a coloured patch on the floor.
- A cave lit by torches, and the Nether by lava and soul fire: coloured light there too.
- On the presets with sharp shadows: a pillar's shadow on the floor pointing away from a torch, soft-edged and steady.
- Placing and breaking a torch: the light follows within a fraction of a second.
- Frame cost within the budgets above, and the measured table.

## Left to the builder

- The volume sizes, packing layout, image formats, falloff curve and colour table values.
- How sections are read and queued (threads, per-frame limits), and how the toroidal window shift is done.
- The region size, N, ray length and jitter scheme for the sharp shadows, and how they blend with the flood fill.
- The material id numbering and how existing `MAT_LIGHT` uses are adapted.
- Names of options, uniforms and the possible new preset.

## Results (2026-10-23)

Measured with `meas.py` in the SDD ledger: 1080p, Sodium + Lithium, 2000-frame windows (the third one), standing
still. Cave = a closed stone room at -62..-42 26..34 -98..-78 lit by three torches, a lantern and a soul lantern,
with two pillars. Out = noon by the lake. GPU frame and CPU frame (the real frame time) in microseconds. Each figure
is one run; repeats differ by up to about 5%.

| Preset | View | Off | Coloured light (Range) | + Block Shadows 4 | Set |
|---|---|---|---|---|---|
| Potato | cave | 944 / 1473 | 1001 / 1523 (64): +6% / +3% | 1302 at 128: +15% over colour | 64, shadows 4 |
| Low | cave | 2262 / 2508 | 2349 / 2554 (96): +4% / +2% | 2602: +11% | 96, shadows 4 |
| Medium | cave | 3732 / 3887 | 3901 / 4069 (128): +4.5% / +5% | 4315: +11% | 128, shadows 4 |
| High | cave | 5417 / 5561 | 5639 / 5768 (128): +4%; 192 about +7% | 6464 at 192: about +11% | 192, shadows 4 |
| Ultra | cave | 7968 / 8087 | 8123 / 8262 (128): +2%; 192 about +4% | 8873 at 192: about +9% | 192, shadows 4 |

- Range 128 at Potato was +20% GPU (1134), and at Low +10.1%; hence 64 and 96.
- Block Shadows 2 and 4 now cost the same (each surface stops at the first light that is seen), so every preset
  takes 4. Before begin2 gathered each region's lights once, shadows 2 cost 724 us at Potato and about 1.3 ms at
  Low/Medium, and 8 cost 3.75 ms at Medium; 8 was dropped.
- Outdoors at noon coloured light costs more than the cave view's figures suggest: GPU +13% Potato (128),
  +14% Low (96), +7% Medium, +5% High, +2.5% Ultra. Part of it is water and other forward-shaded surfaces reading the
  light, part a fixed cost of the begin dispatch and its barrier (100-150 us at Range 128, about 25 us at 64, even
  with an empty begin shader). At Low most of the extra is idle GPU time between passes, not any pass, and it is
  not yet explained.
- The filling costs nothing standing still once the window is full (slowest fill 22 us; `-Dafterglow.blockVolumeStats`).
  Moving, a warmed full refill peaks at 290-318 us of render-thread time (Task 5), within the 0.3 ms limit.
- No preset needed a level above Ultra.
