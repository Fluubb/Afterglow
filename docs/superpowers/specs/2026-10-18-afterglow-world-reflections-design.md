# Afterglow Default: world-space reflections

Date: 2026-10-18. Branch base: `color-grading` (SSR edge rework 0a83bcd is the starting point).

## Why

Water in the built-in pack reflects only what is on screen (screen-space reflections, SSR). Whatever a reflected ray
would meet off the screen (the foot of a hill cut off by the screen's edge, a cliff above the top of the view, the
far side of an overhang) cannot be shown: since 0a83bcd those rays fade to sky, as in Complementary Reimagined. The
user wants those reflections to be real, and wants players to choose between screen and world reflections.

After comparing a mirrored second render of the scene (planar reflections) with a voxel copy of the world traced in
world space, the user accepted my recommendation: build the voxel copy, used together with SSR, and leave planar
reflections out for now. Reasons: the voxel copy is pack-side and uses only what Afterglow already supports (pack
images, storage buffers, `at_midBlock`, `renderStage`, compute; Complementary's own world-space reflections already run
on Afterglow), works with Sodium, at any water height and for puddles too. Planar needs new native render passes,
doubles CPU drawing on a CPU-bound target, and is hard to fit around Sodium's renderer.

## What the player gets

A **Reflections** option on the Water page with four values:

| Value | What water and puddles reflect |
|---|---|
| Sky Only | the sky (darkened by sky light), as today's value 0 |
| Screen | today's SSR (0a83bcd), misses show sky |
| World | only the voxel trace: blocks around the player, textured and lit; misses show sky |
| Screen + World | SSR first; where it misses or fades at the edge, the voxel trace fills in |

Plus **World Reflection Range** (horizontal size of the voxel copy, in blocks: 64 / 96 / 128 / 192) and the existing
fast/fine screen quality kept as **Screen Reflection Quality** (today's 16 / 40 steps).

Profiles: Potato and Low Sky Only (as today); Medium Screen (fast); High Screen + World, range 96; Ultra Screen + World,
range 128. (Exact range defaults are my call; tune after measuring.)

When the world copy cannot exist (no shadow pass, Nether/End, OpenGL or a device without the images/storage-buffer
features, i.e. `IRIS_FEATURE_CUSTOM_IMAGES` undefined), World and Screen + World quietly behave as Screen. The option
comment says World needs shadows on.

## Goals

1. Reflections of terrain that is off the screen, near the player, so that the screen's edges no longer cut
   reflections off (the user's screenshots of hills at the screen's edge and above it).
2. Reflected blocks look like the blocks: their own texture, tint (grass, leaves, water-coloured biomes), and lighting
   close to how the pack lights them on screen (sun with shadow, sky light, block light, simple AO), and fog by distance.
3. No visible seam between SSR hits and world hits in Screen + World.
4. A player can pick Screen or World or both, live from the Water page (a pack reload is fine, as other non-mood options).

## Non-goals

- Mobs, players, item frames, other entities and block entity models in world reflections (Complementary's player
  reflection is an extra; possible later).
- Reflections on surfaces other than water and rain puddles (metal and glass keep what they do now).
- Planar (mirrored render) reflections. Possible later as an "Ultra water" option.
- Reflections of terrain beyond the voxel copy's range: those rays show sky, as now.
- Exact shapes of non-full blocks: stairs, slabs, fences, plants are approximated (see below).

## Anti-goals (failure even if it works)

- Smears or stretched colours anywhere in the reflection (the reason the old edge fill was removed).
- A hard line where SSR hands over to the world trace, or where the world copy's range ends.
- Reflections that flicker or crawl as the camera moves or turns (the voxel copy is world-aligned, so it must not).
- Bright reflected sky inside caves or under cover (keep the sky-light darkening for misses).
- A frame-time cost on High that makes High clearly slower than BSL/Complementary at comparable settings; or any cost
  when the option is off (Sky Only / Screen must cost what they cost now, give or take noise).

## How it works (decided)

Modelled on Complementary Reimagined r5.9.3 (`lib/voxelization/reflectionVoxelization.glsl`, `reflectionVoxelData.glsl`,
`lib/materials/materialMethods/worldSpaceRef.glsl` in `run/shaderpacks/ComplementaryReimagined_r5.9.3.zip`; read them
before building). Our version is written for the built-in pack, not copied.

**Building the copy (shadow pass).** The pack's `shadow` vertex program, for terrain stages only (solid, cutout,
cutout-mipped; `renderStage`), finds the block a vertex belongs to with `at_midBlock`, turns it into a cell of a
world-aligned volume centred on the camera (whole-block grid, so it does not crawl), and stores:
- in a 3D integer image: the block's material id (from `mc_Entity`, 0 = empty);
- in a coarse occupancy image (one cell per 4x4x4): 1 where anything is, for skipping empty space;
- per face of the cell (storage buffer, indexed per unique face as Complementary's `getFaceIndex`): the face's texture
  tile in the atlas (`mc_midTexCoord` and the vertex texcoord give origin and size), the vertex colour (tint), and the
  sky and block light (lightmap).
Both images are cleared every frame and rebuilt by the shadow pass (it draws everything around the player every frame).
Water, lava and translucent blocks are not stored (rays pass through them); plants and other non-full blocks follow
Complementary's rules where they make sense (leaves stored as full; small decorations skipped; slabs and stairs stored
as full blocks with their texture halved).

**Volume.** Horizontal size = World Reflection Range, height 64 (my call; Complementary uses 64; raise to 96 if hills
above the player are clipped in the test lake view), centred on the camera. Memory at range 128 and height 64 must stay
under ~100 MB in total (Complementary's per-face buffer at 128 is ~51 MB, its images a few MB).

**Tracing (composite, where water and puddles are shaded).** From the reflecting point along the reflected ray in world
space, a 3D DDA through the volume, skipping 4x4x4 blocks the coarse image says are empty, up to the range. On a hit:
the face crossed gives the face record; its texture tile is sampled at the hit's position on the face (with a mip level
from distance, as Complementary), times the tint; a texel with alpha below the cutout threshold lets the ray go on
(leaves). Lighting: sun or moon light with the pack's shadow map at the hit point when it is inside the shadow map,
`shadowFromSkyLight` beyond it; sky and block light from the stored lightmap through the pack's own ambient and block
light colours; a cheap AO from neighbouring cells; then the pack's fog for the distance travelled (eye to water plus
water to hit). It should look like the same block on screen, slightly simplified.

**Combining.** Screen: unchanged (0a83bcd). World: the world trace replaces the screen trace. Screen + World: the SSR
result with its alpha `a` (edge fade included); the world trace is run where `a < 1` and fills the remaining `1 - a`;
where the world trace misses too, the sky (darkened by sky light) fills what is left. The SSR thickness and front rules
stay as they are.

**Where the copy ends.** The world trace's contribution fades over the last 16 blocks before the volume's edge
(Complementary fades over 32), so no line shows where the copy stops.

## Constraints

- Vulkan with the pack-image and storage-buffer features; everything must compile out cleanly without them (core tests
  compile the pack in both cases, as `easesWorldValuesWhereItsImagesAndTheShadowMapAllowIt` does for the eased image).
- Must work with Sodium + Lithium installed (the user measures with them). Note: the S2.3 shadow-pass cull
  (`SurfaceCull`/`SurfaceHeights`) skips sections below the surface in the shadow pass; check reflections near cliffs
  are not missing blocks because of it, and say so if they are.
- Measure with nothing else running on the GPU (earlier numbers were spoiled by another game).
- The test world is shared with the user: no blocks placed from screenshot commands.

## Success criteria

1. In the user's lake views (and the s3b-style views: noon, graze, down, shore), hills cut off by the screen's edges
   and cliffs above the view are reflected, textured, with no smear and no line at the SSR/world hand-over.
2. Screen + World and World look right at dusk and night (moon light, block light near torches/glowstone), in rain
   (puddles) and with the player under an overhang (no bright sky).
3. Turning and walking: no crawling or flicker (checked with `-Dafterglow.testSpin` and by the user in motion).
4. Cost at 1920x1080, High, measured back to back with the option at Screen and at Screen + World: report the GPU
   frame time, the shadow pass and the composite pass. Target: Screen + World adds no more than 0.8 ms GPU frame time
   over Screen on this PC; Sky Only and Screen unchanged within noise. If missed, report it; the user decides.
5. All core tests pass; the pack still compiles with and without the image features.

## Settled by me while checking the design (the user can overrule)

- **Option names.** Today's `WATER_REFLECTIONS` mixes on/off with quality (0 Sky Only, 1 fast, 2 fine). It is replaced
  by two options: `REFLECTIONS` [0 Sky Only, 1 Screen, 2 World, 3 Screen + World] shown as "Reflections", and
  `SCREEN_REFLECTION_STEPS` [16 40] shown as "Screen Reflection Quality". A new define name, so an old saved value of 2
  ("fine") is not read as World; old saved values fall back to the profile's default.
- **Range and the shadow map.** The copy is built from what the shadow pass draws, which reaches about
  `shadowDistance` from the player. World Reflection Range is therefore capped at `shadowDistance` (in the shader, and
  the profiles keep it below: High 96 of 128, Ultra 128 of 192); the comment says so.
- **The block atlas in composite.** The trace needs the block texture atlas outside the gbuffers. Afterglow supports
  `customTexture` and `atlasSize` since slice 29; check how Complementary binds its atlas for world reflections and do
  the same. If the atlas cannot be bound there, stop and report rather than fall back to flat colours.
- **Light at the voxel.** The shadow vertex program reads the lightmap (`gl_MultiTexCoord1`) as gbuffers do; if the
  shadow pass gives no lightmap on Afterglow, add it on the mod side (it is part of the vertex format the shadow pass
  already draws).

## Left to the builder

- Image formats and the exact face-record packing (Complementary's layout is a good start).
- Which material ids are stored, skipped or treated as full (start from Complementary's lists mapped to our
  `block.properties` ids).
- DDA details, mip level choice, AO formula, the fade lengths, step limits.
- Option names in `shaders.properties`/`lang` (keep the existing `WATER_REFLECTIONS` define name if renaming would
  break saved settings; map old values: 0 Sky Only, 1 Screen fast, 2 Screen fine).
- Whether puddles use the world trace on Screen + World (they should, unless it costs too much).
