# Afterglow S2: native passes (fixed cost, render scale with TAAU, cascaded shadows)

Date: 2026-10-16
Status: approved; S2.1-S2.3 built and merged; S2.4 criteria revised 2026-10-16 (GPU time)
Builds on: `main` at `3791f1e` (S1, the built-in pack "Afterglow Default")

## Purpose

S2 is the second of five sub-projects for Afterglow's own shader (S1 pack, S2 native passes, S3 BSL-level features, S4
presets and customization, S5 server control). It adds work that Afterglow does natively on Vulkan and that a pack asks
for by name in `shaders.properties`, with the pack's programs reading the results. Every pass is optional: a pack that
does not ask, or a device where a pass cannot run, gets exactly today's behaviour.

The user chose the order "both goals": first the fixed cost of running any pack (the one S1 criterion missed), then
render scale with temporal anti-aliasing and upscaling (serves weak hardware and the high presets), then cascaded shadow
maps. Compute bloom and exposure and the colored-light volume move to S3, when their features need them. The upscaler is
Afterglow's own TAAU; FSR 2 (MIT) may follow later behind the same pass name; DLSS and XeSS are out (closed SDKs).

Constraints carried from S1: Vulkan only; one renderer; third-party packs unchanged unless they ask for a pass.

## Evidence from S1 (854x480, back to back)

vanilla 1585 us; Potato 1803 us (+13.8%) of which the pack's own passes take about 43 us of GPU time
(level=390 includes geometry; deferred 21, composite 10, final 12); High 2969 us (shadow 394, level 820, full-screen
passes about 140 us); BSL 4482 us. So: the per-pack fixed cost dominates Potato, and shadows plus geometry dominate High.

## Slices

### S2.1 Fixed per-pack cost

Goal: Potato within 10% of vanilla at scale 1.0.

1. Probe: GPU timer marks around Afterglow's own non-pack work: G-buffer clears, colortex0 copies and blits, mipmap
   builds, the level colour copy, depth captures, the hand depth merge. Measure Potato against vanilla.
2. Fixes, each kept only if `measure.sh` shows it: mipmaps built only for programs that sample with an explicit level of
   detail; no clear of a buffer every pixel of which a program writes before it is read; no extra copy when `final` can
   read the level colour texture directly; the built-in pack's colortex0 is `R11F_G11F_B10F` when neither bloom nor
   auto-exposure is on.
3. Done when Potato is at most +10% over vanilla, and existing tests and pack pictures are unchanged.

### S2.2 Level drawn at a scaled resolution

- Afterglow keeps a second render target (colour and depth) at `scale x window`. From the start of the level until the
  level's end (sky, terrain, entities, particles, weather, clouds, translucents, outlines and the hand), a mixin makes the
  game's main render target lookup return the scaled target; it is restored before the GUI. Afterglow's G-buffer, level
  colour texture and depth copies are sized from it, as `ensureSize` already reads the main target.
- The hand stays in the scaled target: packs light and composite it with the level.
- Without TAAU, the window-sized output is made by `final` sampling the scaled colortex0 bilinearly ("render scale").
- A probe lists every draw that still uses the full-size target (views kept from before the swap) and each is fixed.
- Scale values: 0.5, 0.67, 0.75, 1.0. A scale of 1.0 never swaps anything.
- Done when, at 0.5, frame time drops clearly, every listed kind of geometry lines up in pictures (vanilla terrain and
  Sodium), and the GUI is sharp.

### S2.3 Sodium fixes (added 2026-10-16 after measuring with Sodium and Lithium)

Measured at 1920x1080 with Sodium 0.9.2 and Lithium 0.26.2: vanilla 1075-1223 us (1525 without them); the built-in
pack's shadow pass on Sodium terrain costs 1927 us against 394 us on vanilla terrain, so High is slower with Sodium
(3378 us) than without (2885 us). Inside the pass, Sodium's opaque terrain takes 1750 us against 276 us, and it draws
2469 sections where the vanilla path draws 451: Sodium builds every section within render distance, caves included,
while vanilla only builds sections the camera has seen. A CPU profile (Potato, Sodium, Lithium) puts Afterglow's own
code, mixin handlers included, at about 8% of the render thread.

1. The hand at a scaled level with Sodium: with Sodium at scale 0.5 the hand is missing from the final picture
   (present at 1.0 with Sodium, at 0.5 without Sodium, and at 0.5 with Sodium when the composites are skipped). The
   hand pass opens at the scaled size inside the level colour redirect before the composites, so the composite stage
   reads an older colortex0. Find the cause and fix it.
2. Shadow casters below the surface: a section is drawn into the shadow map only when its top is no lower than the
   lowest terrain surface around it (the minimum of the world-surface heightmap over its chunk column and the eight
   neighbouring columns, sampled at five points each) less 8 blocks. Sunlight cannot reach geometry entirely below
   that, and the packs gate sunlight by sky light underground. Applied to Sodium's terrain and to vanilla terrain
   alike. Pictures of a cliff, an overhang and a cave mouth at a low sun must show no lost shadows.
3. Done when: with Sodium, High's shadow pass costs at most the vanilla-terrain shadow pass (394 us) plus 25%; the hand
   is present at every scale with and without Sodium; pictures unchanged except where the culled geometry could not
   have been seen.

### S2.4 TAAU

Starting point (built in S2.2): `NativePasses` already parses the three keys below; `afterglow.pass.taau=true` today only
draws the level at the scale, and the window gets a plain stretch (`final`'s nearest-sampled read, or
`stretchToWindow`). The built-in pack already sets `afterglow.pass.taau=true` with `scale=RENDER_SCALE`, and every
preset is at 1.0. One uniform block serves the whole frame, so `viewWidth`/`viewHeight` are the render size in `final`
too; S2.4 gives `final` window-sized values.

Pack interface (`shaders.properties`):

```properties
afterglow.pass.taau=true
afterglow.pass.taau.scale=RENDER_SCALE      # option macro or number: 0.5 0.67 0.75 1.0
afterglow.pass.taau.sharpness=0.25          # 0.0 to 1.0
```

The pack then gets the macro `AFTERGLOW_TAAU`, the uniform `afterglowJitter` (vec2, in render pixels), `viewWidth` and
`viewHeight` at render size until `final` and at window size in `final`. `gbufferProjection` and
`gbufferPreviousProjection` include the jitter (as in Iris).

Per frame:
1. Jitter: Halton(2,3), 16 samples, applied to the projection as a sub-pixel offset; its size follows the scale so the
   spacing is constant in output pixels.
2. Reprojection: per output pixel, the render pixel's depth gives the world position, projected with last frame's
   unjittered matrices to the history position. Camera motion only; there are no per-object motion vectors in S2.
3. History: the history colour is clamped to the 3x3 render neighbourhood's colour range by variance clipping in YCoCg.
   The blend is 0.9 history to 0.1 current, moving to current where the history position is off-screen, where depth
   disagrees (disocclusion), and on the hand (the mask from the hand depth merge Afterglow already makes).
4. Sharpen: a contrast-adaptive sharpen after AMD CAS (MIT) at output size, strength from the pack.
5. Output: a window-sized colortex0 that `final` reads. Two window-sized RGBA16F history textures alternate.

History resets after a resize, a pack reload, a dimension change, a camera jump of more than 16 blocks in one frame, or a
scale change.

Code: the pass is GLSL shipped in the mod (`assets/afterglow/native/taau.fsh`), compiled through the same validator and
pipeline path as pack programs, drawn as a full-screen pass by `PassRunner` between the pack's last composite and
`final`. Core gets tested units: `NativePasses` (reads `afterglow.pass.*`), `Jitter` (sequence and projection offset),
and the history reset rule.

Built-in pack presets: Potato 0.5, Low 0.67, Medium 0.75, High and Ultra 1.0 (TAA as anti-aliasing). Scale and
sharpness become Quality options.

### S2.5 Cascaded shadow maps

Pack interface:

```properties
afterglow.pass.shadowCascades=3             # 2 to 4; anything else leaves the pass off
afterglow.pass.shadowCascades.farEvery=1    # 1 or 2: the last cascade drawn every frame or every other frame
```

- The shadow map is an atlas `shadowMapResolution` square, 2x2 tiles of half that size.
- Splits grow about 2.5 times per cascade to `shadowDistance` (at 128: about 10, 30, 128 blocks for three).
- The shadow pass runs once per cascade into its tile, with a tight orthographic projection around that cascade's slice
  of the view, snapped to whole texels so it does not shimmer. During each cascade `shadowProjection` and
  `shadowModelView` hold that cascade's matrices, so an unchanged `shadow.vsh` draws right; packs drop their own
  distortion under `#ifdef AFTERGLOW_SHADOW_CASCADES`. Each cascade reads its own slice of the uniform buffer.
- Each cascade culls chunks and entities against its own box. Sodium terrain and entity shadows go through the same loop.
- Lighting programs get uniforms `afterglowCascadeMatrix0..3` (shadow clip space already offset into the tile) and
  `afterglowCascadeSplits` (vec4 of view distances), and an include `#include "/afterglow/cascades.glsl"` providing
  `vec3 afterglowCascadeCoord(vec3 worldPos, float viewDistance, out int cascade)`, which blends the last 10% of each
  cascade into the next and returns atlas coordinates.
- Built-in pack: cascades on from Low upward (Potato has no shadows); S1's distortion stays as the fallback branch.
  Softer filtering (PCSS) is S3.
- Done when, on High: shadow GPU time at most S1's 394 us, texels near the player at least twice as dense, the same
  reach, no shimmer in a walking series of pictures, no visible seams.

## Failures

- An unknown or invalid `afterglow.pass.*` value: a warning; the pass is off; the pack runs as written (no macro, no
  uniforms).
- TAAU fails to compile or to get its textures: off for the session, scale back to 1.0, reason on the pack screen's
  problem line.
- The target swap meets a draw at full size: S2.2's probe finds it; it is fixed, or the scale is held at 1.0 while a mod
  known to break it is present (listed in the README; Sodium is checked).
- Cascades fail: the single map is used and the pack's `#else` branch runs.
- Third-party packs that ask for no pass: no change.

## Testing

- Core: `NativePasses` parsing with bad values; `Jitter` sequence and offset; cascade splits and texel snapping (a moving
  camera keeps whole-texel projections); TAAU reset rule; the TAAU GLSL and `cascades.glsl` compile through the
  validator; the built-in pack's preset gating test covers the new options.
- In game: `measure.sh` before and after each slice; pictures at scales 0.5, 0.67, 1.0 of the standard scenes (fixed spot
  `tp @s -55.5 65 -88.5 130 15`); hand and GUI sharpness; ghosting from a series of pictures while turning; cascades with
  `-Dafterglow.showShadowMap=shadowtex0` and a walking series.

## Done when

1. Potato at scale 1.0 is within 10% of vanilla (S2.1).
2. Potato at 0.5 with TAAU uses less GPU time per frame (the sum of `GPU pass times`) than Potato at 1.0 spends in its
   `level` mark, which stands for vanilla's own GPU work (Potato's passes add about 40 us), at the same window size.
3. Medium at 0.75 with TAAU looks at least as sharp as Medium at 1.0 without anti-aliasing (the user judges the
   pictures) and uses at least 20% less GPU time per frame.

Criteria 2 and 3 are judged by GPU time (decided 2026-10-16): this PC is CPU-bound, about 1.1-1.5 ms a frame even in
vanilla, so a smaller render size shows in GPU time but hardly in frame time. Frame times are reported alongside.
4. Cascades meet S2.5's criteria.
5. BSL, Complementary and the other packs: unchanged pictures and frame times; all tests pass.

## Out of scope

FSR 2 (possible later behind `afterglow.pass.taau`), DLSS and XeSS, per-object motion vectors, compute bloom and
exposure, the colored-light volume, PCSS, OpenGL.
