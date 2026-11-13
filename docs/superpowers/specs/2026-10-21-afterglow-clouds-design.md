# Afterglow Default: the cloud system

Date: 2026-10-21. Branch base: `golden-hour` (d9f2536), or `main` once golden hour is merged.

## Why

The built-in pack's clouds (`lib/clouds.glsl`, `CLOUDS 2`) are one flat painted layer: each sky pixel finds where its
ray meets a plane at `cloudHeight`, reads four octaves of hashed value noise once and lights the result with one more
read 24 blocks toward the sun. Next to Complementary Reimagined in the user's own comparison (2026-10-21 21.22-21.23,
-82 65 -89, ticks 12000 and 13100) ours read as smears of paint: Complementary's clouds have depth, lit sides and dark
bases that still stand out against the dusk. The golden-hour shots (`gh-t3-glow2`, `gh-t4-glow`) show the afterglow
landing on a flat blob that reads as a pink sticker. Faults found in the code:

- No thickness, sides or volume; near the horizon the plane stretches the noise into long streaks.
- Drawn only on sky pixels (`deferred1`, `depth >= 1`): never in front of far mountains.
- Gone once the camera is at or above the layer (`height <= 0` returns nothing).
- No self-shadowing, no difference between top and base.
- No cloud shadows on the ground, no light shafts through gaps.
- Far clouds fade by their own `exp(-d * 0.00045)`, not the haze the terrain gets.
- Only `CLOUDS` 0/1/2 and `CLOUD_COVERAGE`: wind, altitude and style are fixed.
- Water reflections run the whole cloud function per water pixel; fine for one noise read, not for a march.

The user asked for volumetric clouds in different styles and a rework of the whole cloud system, and chose
**Blocky** as the default style.

## What the player gets

A **Clouds** page under Atmosphere (beside Twilight) with:

| Option | Values | Notes |
|---|---|---|
| Cloud Style | Off / Vanilla / Soft / Blocky / Cumulus / Layered | replaces `CLOUDS`; default Blocky |
| Cloud Quality | Low / Medium / High / Ultra | march steps and light reads; set by the profile |
| Cloud Coverage | existing `CLOUD_COVERAGE` (mood) | unchanged meaning: 0 clear, 1 normal, 2 near overcast |
| Cloud Altitude | -64 .. +256 in steps, offset from the game's cloud height | |
| Cloud Thickness | 0.5 .. 2.0 | scales the layer's depth (Blocky, Cumulus) |
| Cloud Speed | 0 .. 3.0 | 0 holds them still |
| Wind Direction | 0 .. 315 degrees in 45 steps | |
| Cloud Tint | warm / neutral / cool, or R G B 50..150 % | mood |
| Cloud Shadows | on / off | needs shadows on |
| High Clouds | on / off | the cirrus layer; on by itself in Layered |

The styles:

| # | Style | What it is | Default in |
|---|---|---|---|
| 0 | Off | no clouds | |
| 1 | Vanilla | the game's own clouds (`clouds=` left on) | Potato |
| 2 | Soft | today's 2D layer, fixed: a curved shell (no horizon streaks), texture noise, a warped wispy look | Low |
| 3 | Blocky | vanilla-sized cells with rounded corners, given 8-16 blocks of depth, marched and lit as a volume. Still looks like Minecraft | Medium, High (default) |
| 4 | Cumulus | 3D noise worn at the edges by a second, cellular noise: 30-60 block puffs; towering storm clouds in thunder | |
| 5 | Layered | Blocky or Cumulus (follows a Layered Base option, default Blocky) plus the high cirrus layer | Ultra |

Profiles: Potato Vanilla; Low Soft; Medium Blocky at Low quality; High Blocky at Medium quality, cloud shadows;
Ultra Layered at High quality, cloud shadows. Cloud Quality Ultra is for the player to pick.

In the Nether and the End every style is off, as now.

## Goals

1. Clouds with volume: lit tops, shaded bases and sides, bright edges toward the sun, in Blocky and Cumulus.
2. Blocky is the default and keeps the vanilla cloud shape (cells on the game's own 12-block grid, the game's height)
   so the world still feels like Minecraft.
3. No horizon streaks in any style.
4. Clouds are seen in front of far terrain where they are nearer, and from inside and above the layer: a player
   flying at y 250 looks down on them, one at cloud height flies through fog-like cloud.
5. Clouds sit in the same air as the terrain: the pack's haze, dawn mist and fog apply to them by distance.
6. The pack's light carries over: golden hour (`sunTransmittance` at cloud height), afterglow on the **bases**,
   twilight, moonlight, rain greying.
7. Cloud shadows drift over the ground, and light shafts (`VOLUMETRIC_LIGHT`) show through gaps.
8. Water reflects the clouds of the chosen style, cheaply.
9. The style, quality and look options change live from the Clouds page (a pack reload is fine).

## Non-goals

- Weather simulation (clouds forming, raining where the cloud is). Coverage follows the game's rain and thunder only.
- Rendering the game's own cloud geometry with the pack's lighting (Vanilla stays the game's look).
- Clouds in the Nether and the End.
- A native half-resolution cloud pass in this round: see Later.

## Anti-goals (failure even if it works)

- Clouds that sparkle, crawl or leave trails when the camera turns, under TAAU or with it off.
- A hard edge where clouds meet terrain or the horizon.
- Blocky clouds that look like a blur of a block (soft edges everywhere) or like hard voxels (no rounding, no light).
- Purple or blue-grey clouds at dusk (the reason blue is greyed out of sky light on clouds today).
- Cloud shadows that swim or strobe over the ground as the clouds move.

## How it works (decided)

### Files

`lib/clouds.glsl` becomes a folder:

- `lib/clouds/common.glsl`: altitude, thickness, wind, coverage (rain, thunder, the eased mood), the shell
  intersection, noise texture reads.
- `lib/clouds/soft.glsl`, `blocky.glsl`, `cumulus.glsl`, `cirrus.glsl`: each style's density at a point.
- `lib/clouds/march.glsl`: the shared march and lighting for the volume styles.
- `lib/clouds/shadow.glsl`: cloud cover over a world point toward the sun, for the ground and light shafts.
- `lib/clouds.glsl` stays as the entry point, includes by style, and keeps `vec4 cloudsTo(vec3 viewDir)` for callers,
  gaining a variant that takes the scene distance and returns cloud distance.

### Shape of the sky

The layer is a shell around a planet of radius 6360 km scaled to the game (radius about 60 000 blocks, a tuning
value), not a plane. Rays near the horizon meet the shell at a finite, growing distance and pass through a sensible
depth of cloud instead of a sliver stretched to infinity. The camera's height above the shell's inner and outer
surface decides the case: below (march from inner to outer surface), inside (from the eye to whichever it leaves by),
above (from outer to inner, rays looking up meet nothing).

### Noise

A tileable noise texture shipped with the pack (`texture.noise`, already supported) replaces the hashed value noise:
RGBA channels hold value noise and cellular noise at different scales. The Blocky shape reads a vanilla-style mask
from it on the 12-block cell grid. For Cumulus, a 3D noise image (`image.cloud_noise_img`, 64^3 RGBA8, not cleared)
is filled once by `shadowcomp`, guarded by a frame counter, like the voxel images. Where images cannot be bound
(`IRIS_FEATURE_CUSTOM_IMAGES` undefined), Cumulus reads 3D noise as two 2D texture reads mixed across the height (lower
quality) and says so in the option comment.

### Blocky

The density at a point: the 2D cell mask, with rounded corners (distance to the cell edge, `roundness` 0.15-0.25 of a
cell) and a shape over the height (full in the middle, pulled in at top and bottom so the rounding shows from the
side). It moves with the wind as whole cells: offset by wind times time, wrapped to the cell grid, so cells slide
rather than morph. Coverage sets the mask's threshold. A faint value-noise wear on the faces at Medium quality and up
keeps them from looking plastic.

### March

Steps from the shell entry to `min(shell exit, scene distance, max distance)`, step count from Cloud Quality
(Low 8, Medium 16, High 24, Ultra 40, plus more for long paths through the layer), start offset by interleaved
gradient noise that changes each frame (golden ratio), so TAAU smooths the steps. Empty space is skipped with a cheap
low-resolution coverage read (larger steps until density appears, then step back). Stops when transmittance falls
below 0.02.

### Light

- Sunlight (moonlight at night): `directLight()`'s colour at cloud height (`sunTransmittance(h + 0.04)` as today), times
  the light reaching the point. That light comes from 3 reads toward the sun (Low 2, Ultra 6) at growing spacing, as
  `exp(-k * sum)` mixed with a powder term (dark just inside lit edges, like real cumulus).
- An approximation of light bouncing inside the cloud: the sum of three lighting passes with weaker extinction and
  phase, so deep cloud is not black.
- Phase: two-lobe Henyey-Greenstein (forward 0.8, back -0.3), reusing `scatterPhase()`: silver linings toward the sun.
- Ambient: `skyAmbient()` (greyed as today) weighted toward the top of the cloud, a dim ground bounce weighted toward
  the base.
- Afterglow (`agTwilight.z`) and golden hour light the base from below, weighted by how low in the cloud the point
  is. The flat pink wash goes.
- Rain: coverage up, ambient darker and greyer, extinction higher, so the sky becomes a heavy grey deck. Thunder
  raises Cumulus into towers and lights a random cloud from inside now and then (lightning flash).

### Soft and the high clouds

Soft keeps today's single read per pixel and today's lighting, with the shell, texture noise, domain-warped wisps and
the wind options. The high clouds are a second 2D shell 300-400 blocks above the main layer: thin, stretched along
the wind, almost no extinction, lit by the sun's colour at that height. They catch golden hour and afterglow longest.
Both cost one or two reads per pixel.

### Where clouds are drawn

`deferred1` draws clouds over every pixel, not just the sky: it marches up to the scene's distance (depth), so a cloud
in front of a far mountain covers it and a cloud behind it is hidden. Cloud distance (the transmittance-weighted mean
distance) goes to `colortex7` (R16F, free) so later passes can use it. The haze (`applyFog`, aerial haze, dawn mist)
then applies to the clouds at that distance instead of today's private fade. Translucent things (water) are drawn
later and read clouds behind them as part of the image, as today.

### Effects on the world

- **Cloud shadows:** `shadow.glsl` reads cloud coverage where the sun ray from a world point meets the layer (one 2D
  read of the style's coverage, softened; no march). `shadowAt()` multiplies by it when Cloud Shadows is on, beyond
  and within shadow distance. It fades out with rain (the sky is already grey) and with the sun's height (long
  shadows are too stretched).
- **Light shafts:** `rayLight()` in composite multiplies each sample by the same cloud shadow, so shafts come through
  gaps.
- **Reflections:** `reflect.glsl` uses a cheap path: for Blocky and Cumulus, one read of the style's 2D coverage with
  the march's average colour approximation (no march); Soft and cirrus as usual. World reflections reuse it.
- **Coverage over the world:** coverage eases (`eased.glsl`) toward a per-biome target (dry hot biomes clearer,
  jungles and swamps cloudier) and toward rain and thunder, so weather changes do not pop.

### Settings plumbing

The style option keeps the name `CLOUDS` (shown as Cloud Style; settled in C1), so saved values keep their meaning
(0 Off, 1 Vanilla, 2 Soft) with no mapping; C2-C5 add 3-5. Wind moves with game time (`worldDay`, `worldTime`), not
`frameTimeCounter`, which wraps hourly. Built in C1: `agClouds` (altitude, speed, wind direction) and `agCloudTint`.
`clouds=off` unless Vanilla, as today. Mood options (Coverage, Tint, Speed, Wind) go in the existing `agAirMix` or a
new `agClouds` uniform so they apply without a reload, like the twilight options.

## Constraints

- Vulkan through Afterglow only; must work with Sodium and Lithium, and with shadows off (Cloud Shadows then off,
  terrain shadows on clouds skipped).
- No new mod features required for this round; uses `texture.noise`, images, `shadowcomp` and TAAU as they exist.
- Debug views must use the existing dev options (`screenshotOptions`, `gh.sh`); no block placing in the test world.
- Do not measure GPU cost while another game or GPU-heavy app runs (2026-10-17 lesson).

## Success criteria

1. In the user's views (gh.sh `noon`, `set`, `glow2`, and -82 65 -89 at 12000 and 13100), Blocky clouds show lit
   tops, shaded bases and lit sides; the user judges them at least as good as Complementary's in the same views.
2. No horizon streaks in any style at pitch 0 to 15.
3. A flight at y 250 shows clouds below; at cloud height the view fogs into cloud and out again.
4. Cloud shadows move over the ground without swimming; shafts show through gaps at golden hour.
5. No sparkle or trails with TAAU on, turning at 90 degrees per second.
6. GPU cost of the cloud work at 1080p (own GPU mark), measured within one batch:
   - Soft ≤ 0.15 ms
   - Blocky at Medium quality (High profile) ≤ 0.5 ms
   - Cumulus at High quality ≤ 1.0 ms
   - Cloud shadows plus shafts ≤ 0.1 ms more
7. Every style and quality compiles in the core test that compiles the built-in pack.

## Order of work

1. **C1 Foundation:** the folder, shell, texture noise, wind and altitude options, Clouds page, clouds over terrain
   and from above or inside, haze on clouds; Soft rebuilt on it. Removes the streaks. (Done 2026-10-22. The
   `colortex7` cloud distance moved on to C4, if light shafts need it: the haze gets each cloud's distance inside
   `cloudsTo`.)
2. **C2 Blocky:** the march, the lighting, quality levels; Blocky becomes the default. (Done 2026-10-22.
   - Steps / light reads are Low 8/2, Medium 16/3, High 24/4, Ultra 40/6, capped at twice the steps for grazing rays.
   - Steps longer than half a cell blend to filtered cover.
   - Samples are measured above the curved ground.
   - Water reads the clouds once (`cloudsInReflection`); C4's cheap-reflection item is done.
   - Clouds move with a new smooth mod uniform, `afterglowWorldSeconds`.
   - Cost at 1080p over no clouds, savanna lake looking up 15 degrees:

     | Style and quality | Cost |
     |---|---|
     | Soft | 0.03 ms |
     | Blocky Low | 0.25 ms |
     | Blocky Medium (High profile) | 0.48 ms (budget 0.5) |
     | Blocky High | 0.68 ms |

   - No empty-space skipping was needed.)
3. **C3 Cumulus:** the 3D noise image baked by compute and its fallback; thunder towers and flashes. (Built
   2026-10-22 on `clouds-c3`, design in `2026-10-22-afterglow-clouds-c3-cumulus-design.md`.
   - Puffs near and towers far, from a world-fixed tower field.
   - Billows 96 blocks wide; puffs 40 deep; towers up to 150, built from a column with billows of their own.
   - The dome is fitted to the noise's range.
   - Tower tops see the sun higher (alpenglow); the afterglow dims through the cloud.
   - Far clouds go to the sky's colour.
   - Lightning; wrapping round terrain from a ground map scattered from the shadow map; Turbulence.
   - The 3D image stays: it is one read where the 2D fallback is six.
   - Cost at 1080p over no clouds, same view as C2:

     | Style and quality | Cost |
     |---|---|
     | Blocky Medium | 0.42 ms |
     | Cumulus Medium | 0.55 ms |
     | Cumulus High | 0.71 ms (budget 1.0) |
     | Cumulus High at distance 8000 | 0.71 ms |

     These include 0.07 ms of `shadowcomp` for the ground map.)
3b. **C4 Cumulus polish:** built 2026-10-22/23 on `clouds-c4` (design `2026-10-22-afterglow-clouds-c4-polish-design.md`,
   plan `docs/superpowers/plans/2026-10-22-afterglow-clouds-c4-polish.md`; it took the C4 slot, and the world effects
   below moved on).
   - Cumulus is marched at Cloud Resolution (Quarter, Half default, Full) by a compute pass before `deferred1` and
     built up over frames in a history; the history's distance is held to what the march finds, so land stays fogged
     while moving.
   - Blue-noise dither and eased noise slices. Adaptive steps through empty air were tried and dropped: they doubled
     the cost.
   - Tops round off; the baked volume is 129 cubed (repeat 768 blocks) and read turned and shifted by region.
   - Billows on billows, sharp near edges, no near haze, denser cores; billows and detailed light reads from High up
     (Medium gave way for its budget).
   - Cloud Wrap reads a held, widened and softened ground map (4-block columns, 256 blocks each way, from the shadow
     map with water in it and the land the camera sees).
   - Mountain cloud (Mountain Clouds): streaks hanging off steep slopes, thickest about a level set each day, from the
     evening through the dawn, thinning away within about 110 blocks of the camera; everywhere but hot, dry places and
     the sea. In mountain biomes Cumulus is held back in the morning and builds towers in the afternoon.
   - Cost at 1080p over no clouds, measured on 2026-10-23 with other processes running (rough, whole-frame; to be
     measured again on a quiet machine):

     | View and setting | Frame over no clouds | Cloud passes |
     |---|---|---|
     | Lake, Cumulus Medium, Quarter | +1.0 ms | march 0.26, history 0.05, ground map 0.10 |
     | Lake, Cumulus Medium, Half (default) | +1.7 ms | march 0.74, history 0.06, ground map 0.10 |
     | Lake, Cumulus Medium, Full | +4.2 ms | march 2.75, history 0.25 |
     | Lake, Cumulus High, Half | +2.2 ms | march 1.08 |
     | Lake, Blocky Medium | +2.8 ms | deferred1 2.1 (0.42 ms over none when built: check) |
     | Dawn mountain view, Cumulus Medium, Half | +1.3 ms | march 0.9, ground map 0.05 |
4. **C4 World effects:** cloud shadows, shafts through gaps, cheap reflections (now after the C4 polish).
5. **C5 High clouds and weather:** the cirrus shell, Layered, eased biome and weather coverage.
6. **C6 Tuning:** cost measurement against the budgets, profile defaults, comparison shots with the user.
7. **Blocky as solid shapes (2026-11-12, not yet seen in game):** the user prefers the look of Complementary
   Reimagined's clouds, which are not a volume (first opaque hit, shaded by height in the cloud), leaning a little
   less cartoon. Blocky now has its own march (`lib/clouds/blockymarch.glsl`) over a signed distance of the shape
   (`blockyShape`): empty air is crossed by that distance, never past a cloud, and the march steps into a cloud from
   its surface, with no dither. This replaces the 2026-11-01 rework's march, whose speckle was the jittered steps
   (each longer than a cell on side views, and opaque in one step at sigma 0.30). Light: an even base, the tone
   climbing the sides to a bright top, a gentle softened shadow toward the sun, a little glow on edges toward the
   sun. A subtle fog of the sky's colour lies over the clouds and they thin away between 1800 and 4000 blocks;
   steps widen and the reads toward the sun stop with distance. The top and bottom edges round over 3.5 blocks so
   the rim shows from below. The faint wear on the faces is gone.
   The shade is the colour of the sky behind the cloud, lifted a little toward the cloud's own light (asked for
   by the user, as Complementary's reads), so shaded bases and sides sit in the sky instead of standing grey.
   Sunset checked in the preview with the pack's own `lib/sky.glsl` (golden hour to dusk, toward and away from the
   sun): once the sun was down the clouds had a dark rim, since the light left on them was dimmer than the sky; the
   cloud's light is now never less than the sky's, and the afterglow reaches the rim as well as the base.
   Checked only in `tools/cloud-preview` (the pack's real sources in headless Chromium, stand-in sky and haze):
   clean single frames; noise reads per pixel looking up at Medium 46 (the old march 67), Low 40, High 62.
   Still to do in game: colours and fog strength against the real sky, GPU time against the 0.5 ms budget, the
   view from inside a cloud, rain and sunset.

Each step is its own commit and can be shown to the user before the next.

## Settled by me while writing this (the user can overrule)

- **Flying through and above clouds is in** (goal 4): it is a common view in Minecraft and the shell makes it cheap
  to support.
- **Budgets** are the ones proposed on 2026-10-21 and accepted without changes.
- Blocky keeps the game's 12-block cell grid and `cloudHeight`, so it lines up with what players know; Cloud Altitude
  offsets from there.
- Cumulus is not the default of any profile; Layered (Ultra) uses Blocky as its base unless changed.
- Vanilla stays the Potato choice, since it costs the pack nothing.

## Later

- A native half- or quarter-resolution cloud pass that reuses previous frames (built like TAAU's pass), if C6 shows
  Cumulus over budget.
- Terrain shadows on clouds (mountains shading cloud bases), as Complementary does when the shadow map covers them.
- Clouds in reflections traced by the voxel copy at full quality.
- Server control of coverage and style (S5).

## Left to the builder

- Exact noise texture layout and size (256^2 RGBA8 is the starting guess).
- Shell radius, extinction, powder and phase weights: tune against the user's views.
- Whether empty-space skipping pays off at Low quality.
