# Afterglow Default: Cumulus polish (C4)

Date: 2026-10-22. Branch: `clouds-c4` from `main` (d369d22, which carries C1-C3). Parent designs:
`2026-10-21-afterglow-clouds-design.md` and `2026-10-22-afterglow-clouds-c3-cumulus-design.md`. Their goals,
anti-goals and constraints still stand; this document adds to them. (The parent design's old C4, cloud shadows and
shafts, moves later; this C4 is polish of the Cumulus style, `CLOUDS 4`.)

## Why

The user has been flying around the Cumulus clouds and named five faults (2026-10-22):

1. **Harsh top.** "The clouds cut off at the height limit a bit harshly."
2. **Tiling.** "They tile a lot as the noise loops."
3. **Slicing.** "They look sliced a lot in lower resolutions."
4. **Not crisp up close.** "It would be cool to have closer clouds feel more crisp, like how clouds form in areas
   like New Zealand."
5. **Parting round terrain jitters.** "As they curve around the environment they jitter and look cut." (Confirmed:
   this means the clouds parting round mountains, i.e. Cloud Wrap, not the curve of the sky.)

And one new feature: **low cloud spilling over mountains**, in clear weather, in the right biomes.

## Reference pictures (the user's own photos)

- `c4-refs/towering-cumulus-nz.jpg`: towering cumulus at golden hour over a New Zealand mountainside, with a low band
  of cloud lying along the slope below it.
- `c4-refs/fair-weather-puffs.jpg`: fair-weather cumulus at midday, sun in frame.

The user's words: "they obviously don't need to look exactly but it's a good sense of scale and shape." What we read
from them, which the user agreed:

- **Billows on billows.** Big lobes are made of smaller lobes, and those of smaller ones again, three or four levels
  deep (the cauliflower). Today's shape is one billow size plus "wear" that only eats into the edges; close up it reads
  as eroded, not bubbling.
- **Hard outlines against the sky.** The edge of a cloud is sharp; the softness is inside it.
- **Strong light and shade.** Warm, bright sunlit faces, blue-grey shaded lobes, each lobe shading the one behind it.
- **Gaps** you can see through, and small torn scraps at the top and near the sun.
- **Flat, darker bases**, domed tops, puffs mostly wider than they are tall.
- **A wide spread of sizes**, from scraps to long rafts. Toward the horizon they crowd into rows.
- The style stays mostly photo-2 puffs, with towers that are photo-1 cauliflower heads.

## What causes each fault (found in the code, 2026-10-22)

| Fault | Cause |
|---|---|
| Harsh top | `cumulusDensity` returns 0 as soon as `h > 1`. The dome only raises the threshold by about 0.18 (puffs) or 0.3 (towers), so the densest billows are still solid at `h = 1` and get cut flat. |
| Tiling | The baked volume (`cloud_noise_img`, 65³) holds 4 billow cells, so the billows repeat every 4 × 96 = 384 blocks, in plain sight. (The 2D fallback repeats every 3072 blocks, which matters less.) |
| Slicing | Low quality marches only 8 steps, spread quadratically. Interleaved-gradient dither isn't fully resolved at lower render scales. The 2D fallback builds height from slices blended linearly, a quarter of a cell apart. |
| Not crisp | Every edge is softened by the same `spread` (from 0.1). The finest detail is 4× the billow frequency. Haze is applied by distance even close up. |
| Wrap jitter and cuts | `cloud_ground_img` is rebuilt from scratch every frame from the shadow map. Its texels are 2 blocks wide and read with `texelFetch`, with no filtering. `cloudWrap` takes a max over five taps (centre and four at radius r), so the gap is cross- or diamond-shaped, follows 2-block terraces, and flickers as the shadow map moves and columns come and go. |

## Goals

1. Cloud tops round off. No flat ceiling cut anywhere, on puffs or towers, at any Tower Height.
2. No visible repetition of the cloud pattern, even from a mountaintop or flying above the layer at the full Cumulus
   Distance.
3. No slices, step rings or swimming bands at any Cloud Quality or Render Scale, with TAAU on and off.
4. Close clouds read like the reference photos: crisp outlines, nested billows, strong lobe shading, torn scraps.
   Far clouds keep their soft, hazy look.
5. Clouds part round terrain with smooth, soft-edged gaps that stay still. The edges are ragged and wispy, not clean
   cylinders.
6. Mountain clouds: in clear weather, in mountain biomes, a low band of cloud lies on the high slopes and spills over
   ridges and saddles.
7. Cumulus stays within its budget: **1.0 ms at 1080p on Medium Cloud Quality** over no clouds (the user agreed). High
   is reported too.

## Anti-goals

The parent anti-goals stand: flat-looking clouds, banding when turning, light that doesn't follow the sun, sparkle,
hard edges at terrain and horizon, purple dusk clouds, swimming shadows. Three are new to this work:

- **Ghosting or smearing** from the new temporal accumulation: no trails behind moving terrain or behind the player's
  hand; no clouds smearing when the camera turns fast or teleports.
- **Halos** of cloud or sky colour round terrain silhouettes, where the low-resolution clouds meet full-resolution
  terrain.
- **Mountain clouds as a floating sheet**: the band must never show as a flat layer hanging over plains or the sea.

## Settings

Additions to the Cumulus page (the existing options keep their meaning):

| Option | Values | Default | Live? | What it does |
|---|---|---|---|---|
| Cloud Resolution | Quarter, Half, Full | Half | reload | the resolution the clouds are marched at, before building up over frames |
| Mountain Clouds | 0 .. 2.0 (0 off) | 1.0 | yes | how much low cloud forms on mountain slopes |

Live values go in the free parts of an existing `ag*` uniform, or a new one, as C3 did.

## How it works

### Build order (the user agreed)

1. Low-resolution clouds with history, which pays for the rest.
2. Top fade and tiling.
3. Nested billows and crisp near edges.
4. A stable, smooth ground map, and parting that uses it.
5. Mountain clouds.

Each step is judged in the game before the next one starts.

### 1. Low-resolution clouds with history

- A new pass before `deferred1` marches the Cumulus clouds into a screen-relative image at Cloud Resolution. The pack
  already supports these images (`image.NAME ... <clear> <relative> <scaleX> <scaleY>`, `ImageDirectives`); `deferred`
  is taken, so the builder picks the pass slot. It stores premultiplied colour, alpha, and the weighted cloud
  distance that `marchClouds` already computes (`d`).
- Each frame, the march moves to a different sub-pixel within its low-res texel (a 2×2 pattern for Half, 4×4 for
  Quarter), and changes its step jitter using blue noise rather than the current IGN.
- The result is blended into a history image that is not cleared. History is reprojected using the cloud distance
  and the previous frame's camera (`previousCameraPosition`, `gbufferPreviousModelView`/`Projection`, all already
  exposed). Clamp history to the current frame's neighbourhood to stop ghosting. Reset it when the camera jumps, when
  the dimension or the cloud style changes, and on a pack reload.
- `deferred1` stops marching Cumulus itself. It upsamples the history with depth awareness against full-resolution
  scene depth, so terrain edges stay sharp (the halo anti-goal). Cloud that lies behind the terrain at a pixel is not
  shown.
- Terrain inside the cloud layer (a mountain in the cloud) must still cut the cloud correctly, as the current per-pixel
  `sceneDistance` does. The builder chooses how: for example, march each low-res texel to its farthest scene depth and
  store a distance, then reject in the upsample. Either way, the halo and ghosting anti-goals must hold.
- Blocky stays at full resolution. Its hard cube edges don't suit low-res (my call). Water reflections keep their cheap
  single read (`cloudsInReflection`).
- TAAU still runs after this. The clouds' own history is separate from TAAU's, because TAAU's is at render scale and
  can't accumulate the cloud steps alone.
- **Adaptive steps:** large steps through empty air, and once density is found, step back and continue at the fine
  step. Combined with the history, Low quality should not show slices.
- The 2D-noise fallback (no images or no shadows) has no history images. It keeps marching in `deferred1` at full
  resolution as today, with blue-noise dither and a smoothed (not linear) blend between slices. It is the low-end path
  and must look the same in shape, if noisier.

### 2. Top fade and tiling

- **Top:** density fades to zero over roughly the top 15-20% of the local top (`cumulusTop`), on top of the dome. The
  local top also gets a gentle noise variation (about ±15%, from a mid-scale noise), so neighbouring clouds don't share
  one flat ceiling. `cumulusLayerTop` must still bound the tallest point, so the march's span stays correct.
- **Tiling:** bake a larger volume: 128³ (129³ stored, as now, for clamped reads) with 8 billow cells, so billows
  repeat every 768 blocks at Size 1. Also vary each read by region: the slow field noise (`cumulusField`) gives each
  area a rotation about Y and an offset into the volume, blended smoothly between areas, so no two neighbouring
  regions read the same part of the volume. The tower column read gets the same treatment. Apply the same rotation
  and offset to the 2D fallback.

### 3. Nested billows and crisp near edges

- **Shape built up, not only worn away:** after the main billows threshold, add rounded bumps at two or three smaller
  scales (inverted cellular noise, each about half the size of the one before). They are added positively at the
  cloud's edge, so lobes grow lobes (photo 1). The existing wear stays, but weaker, for torn scraps and wisps,
  strongest at the bases and toward the sun-facing rims (photo 2). Octave count goes up with Cloud Quality. Every
  octave still fades to its mean as `stepSize` grows past it (the C3 rule against banding).
- **Puffs wider than tall:** flatten the puff domes (photo 2). The darker flat base stays.
- **Crisp near, soft far:** the edge softness (`spread`) scales with the read spacing, so close reads (small
  `stepSize`) give a sharp edge and far ones stay soft. The temporal history is what keeps a sharp edge from
  sparkling. Haze over clouds closer than a few hundred blocks drops to nearly nothing.
- **Light and shade:** denser cores (sigma tuned up for Cumulus). The short light reads (1.5, 4, 9 blocks) are what
  make one lobe shade the next, so they must use the full detail, not `detail 0`, at least for the first one or two,
  quality permitting. Shaded lobes take the blue sky light (already in `cloudLightAt`); sunlit faces stay warm at a low
  sun. No purple.

### 4. Stable, smooth ground map

- `shadowcomp2` still finds the highest block top per 2×2 column from the shadow map. It then writes the result into
  a **held** map that changes slowly: a column rises at once when a higher top is seen, and falls only slowly (over a
  few seconds) when it is no longer seen. Flicker from the shadow map moving or the sun angle changing settles out.
  Texels stay anchored to world columns (modulo the map size), as now.
- A blur pass (dilate by the Cloud Wrap radius, then a small Gaussian) writes a smooth float height map
  (R16F, linear filtering). `cloudWrap` reads it once, bilinearly, instead of five unfiltered taps. Smooth slopes, no
  2-block terraces, no cross-shaped gaps. Cloud Wrap is live, so the dilation radius comes from `agCloudWrap` in the
  compute pass.
- The gap's edge is broken up by the near-edge noise (step 3), so cloud wraps a peak in ragged wisps.
- Outside the map, wrapping fades off as now.

### 5. Mountain clouds

- **Where:** on terrain, from a little below the peaks down the high slopes. It is a separate, lower, flatter cloud
  that lies along the ground, settles into saddles and valleys high up, and spills over ridges in the wind direction
  (photo 1, the band below the tower). Top fairly flat and soft, bottom dissolving into the slope.
- **Shape:** density depends on height above the local ground (dense within roughly 5-25 blocks of it), on how high
  the ground is (only well above sea level, rising toward the high slopes), and on a slow noise so it comes in banks
  with clear gaps. It moves with the wind.
- **Reach:** it must show at mountain distances, not only inside the 128-block ground map. The builder chooses how.
  One way: within the map, use the ground map. Beyond it, use the scene depth in the cloud pass (a ray that ends on
  high terrain gets band density over the stretch just before the hit point, by that point's height). Whatever is
  chosen, the floating-sheet anti-goal must hold.
- **When:** only in clear weather. It fades out as `rainStrength` rises, since the overcast takes over in rain.
- **Which biomes:** the shader knows only the biome at the camera (`biome`, `temperature`, `biome_precipitation`), so
  the amount fades in and out over several seconds as the player moves between biomes. It is not painted on per
  mountain (the user agreed; a per-place biome map is possible later). Full strength: jagged, frozen and stony peaks,
  snowy slopes, grove, meadow, cherry grove, windswept hills, windswept gravelly hills, windswept forest, taiga, snowy
  taiga, old growth pine and spruce taiga. Light: jungle, sparse jungle, bamboo jungle. None: everything else,
  including desert, badlands and savanna. The easing can live in `eased_img` or be done on the CPU side; builder's
  choice.
- Lit by the same `cloudLightAt` as the rest, so it takes the golden hour and the afterglow.
- Part of the Cumulus style only (my call); scaled by Mountain Clouds.

## Constraints

- The parent designs' constraints: Vulkan through Afterglow; Sodium and Lithium; shadows off must work; Nether and End
  have no clouds.
- Shared machine: take turns with the other sessions for the game and Gradle; `run4.sh` rewrites
  `run/config/afterglow.json`, so back it up and restore it; the shared scripts kill only `KnotClient|fabric.dli`.
- Every option value compiles in the core test that compiles the built-in pack, with images on and off.
- Cost measured back to back as in C2/C3 (`.superpowers/sdd/clm.sh`).

## Success criteria

1. Side by side with the reference photos, in the user's views (gh.sh `noon`, `set`, `glow2`, and -82 65 -89 at
   ticks 12000 and 13100): the user judges near clouds crisp and billowed in the way of the photos, and the far ones
   still soft.
2. Towers at Tower Height 2.0 and puffs at Thickness 2.0, seen from the side: no flat cut at the top.
3. From a high point (or flying above the layer), looking over 2000+ blocks: no repeating pattern the user can spot.
4. A turn at 90 degrees a second at Cloud Quality Low, Render Scale 0.5 and 1.0, TAAU on and off: no slices or bands
   (the user's check). Fast turns and a teleport: no ghost trails.
5. A peak in the layer, standing still and then walking past it: smooth gap, no flicker, no terraces.
6. Mountain biome in clear weather: low cloud lying on the slopes, near and at distance. Walking into plains fades it
   out. Rain fades it out. No sheet over plains or sea.
7. Cumulus ≤ 1.0 ms at 1080p on Medium over no clouds, at Cumulus Distance 4000 with wrapping and mountain clouds on.
   High and each Cloud Resolution are reported.

## If the budget can't be met (the user agreed, 2026-10-22)

Give way in this order, cheapest loss first, measuring after each step rather than designing to the budget up front:

1. Fewer billow octaves on Medium; High keeps them all.
2. Mountain clouds only within the ground map (about 128 blocks), fading out at its edge.
3. Cloud Resolution defaults to Quarter instead of Half.

## Shadows off (the user agreed, 2026-10-22)

With shadows off, Cumulus uses the 2D fallback as today: no history, no ground map, no mountain clouds. It gets only
the blue-noise dither and the smoothed slice blend. "The same shapes, a bit noisier" is the bar; goals 3, 5 and 6 are
judged with shadows on. Moving the bake and history off the shadow pass is out of scope for C4.

## Left to the builder

- Pass slot and image formats for the cloud and history images. The reprojection and clamping details.
- How terrain inside the cloud layer is handled at low resolution (within the halo and ghosting anti-goals).
- Noise scales, octave counts per quality, the top-fade range, sigma, and blur radii. Tune against the photos.
- How mountain clouds reach beyond the ground map (within the floating-sheet anti-goal).
- Whether blue noise comes from a new texture or from the existing `cloud_noise.png` (it already has a dither
  channel: "shapes, detail, cells and dither").

## Settled by me (the user can overrule)

- Cloud Resolution defaults to Half; Blocky stays at full resolution with no history.
- Mountain clouds belong to the Cumulus style only, with one amount slider (Mountain Clouds) rather than an on/off plus
  a slider.
- The biome list above, eased by camera biome.
- Mountain clouds are exempt from Cloud Wrap: they're meant to lie on the ground. They're marched in the same
  low-resolution pass and history as the main layer, over their own short span near the terrain the ray ends on, not
  as a second full march. Water reflections don't show them in C4.
- Judging between steps: the builder judges each step from in-game screenshots and burst captures (the automatic
  screenshot's burst mode) and carries on. The user is asked to check at the end of step 1 (history and ghosting,
  since steps 3 and 4 rely on it) and at the end of C4 for criteria 1, 3, 4 and 6.
- Built on a new branch `clouds-c4` off `main`.
