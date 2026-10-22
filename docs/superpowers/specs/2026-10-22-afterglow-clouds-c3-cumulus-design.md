# Afterglow Default: Cumulus clouds (C3)

Date: 2026-10-22. Branch base: `clouds-c1` (74c3e06), which carries C1 and C2 and is not merged. Parent design:
`2026-10-21-afterglow-clouds-design.md` (its goals, anti-goals and constraints all still apply; this document adds to
and in places replaces its C3 section).

## Why

Blocky (C2) keeps Minecraft's own cloud shapes. The user also wants a realistic style next to it: clouds that look
like those of BSL or Complementary Reimagined with its Unbound preset, "with realistic lighting around it". Cumulus is
that style (`CLOUDS 4`).

## What the user asked for

- **A mixed sky.** Small separate puffs near the player with clear sky between them; massive cumulus a little further
  out, filling the middle distance and the horizon. The big ones are there for the lighting: sunlit faces, shaded far
  sides, bright rims round the sun, and alpenglow showing strongly on them at dusk.
- **Fixed in the world** (user agreed 2026-10-22): which places grow towers and which grow puffs is decided by a slow,
  large-scale noise in world space, not by distance from the player. A tower flown toward stays a tower. The horizon
  fills with towers because the eye sees far more sky area there. Now and then a tower sits right overhead; that is
  accepted.
- **Wrapping:** where a mountain or tall build rises into the cloud layer, the cloud parts round it and hugs its
  slopes instead of swallowing the peak or slicing through it.
- **Warping in the wind:** shapes slowly boil and change as they drift, more so in stronger wind and in rain and
  thunder; it can be turned almost off.
- **A customisable cumulus distance:** how far out clouds are drawn.
- **A lot of customisation** in the settings.

## What the reference packs do (read 2026-10-22)

Both are cheaper fakes than our march, which is why we keep our own lighting:

- **Complementary Unbound** (`lib/atmospherics/clouds/unboundClouds.glsl`): one layer about 36 blocks thick, marched in
  16-block steps to 4000 blocks; four octaves of 3D noise made from one 2D texture (`Noise3D`: two reads at slice
  offsets, mixed), the layer squeezed hard toward its top and bottom, more cloud in rain and when the eye is above.
  No light reads: the light is the height in the layer plus a brightening of thin sunward edges and a glow near the
  sun. Far clouds are mixed toward the colour of the sky behind them, a large part of why they look real.
- **BSL** (`lib/atmospherics/clouds.glsl`): 2D noise read at several heights; light is a height gradient darkened by
  density, a forward-scatter boost toward the sun, and at a low sun the light pushed toward the horizon sun's colour
  (its warm dusk clouds).

We take from them the **shapes** (big soft masses, flattened bases, octave noise), the **fade into the sky's own
colour by distance**, and the warm low-sun light colour. We keep our **light reads toward the sun, the multiple-bounce
approximation, the powder term, sky light on tops and afterglow on bases** from `lib/clouds/march.glsl`.

## Goals

1. Cumulus looks like real cumulus at a glance: rounded, cauliflower tops; flat-ish, darker bases; wispy worn edges.
2. Puffs near, towers far by the world-fixed noise above, at the default settings.
3. The light follows the sun as it moves: faces toward the sun bright, the far side darker, silver rims looking
   toward the sun; clouds look different from every angle round them (they are volumes, not cards).
4. At dusk and dawn the towers catch the low sun's warm light on their sunward faces, the afterglow lights their
   bases after sunset, and the upper parts of tall towers stay lit longest. Alpenglow reads clearly stronger than on
   Blocky.
5. Far clouds fade into the sky's colour toward the horizon (the parent design's haze still applies).
6. Wrapping round terrain that reaches into the layer, within the shadow distance.
7. Shapes evolve with time and wind (Turbulence).
8. Thunder raises the towers and lights clouds from inside now and then (from the parent design).
9. Water shows Cumulus cheaply (one coverage read, as Blocky does in `cloudsInReflection`).
10. All of the settings below work and are on the Clouds page.

## Anti-goals (the user's words, 2026-10-22: "what would make you wince")

- **Flat-looking clouds that don't follow the player's angle to them.** No height-only shading of the Unbound kind;
  the march and the light reads stay.
- **Visible banding when turning.** No step rings, slices or swimming bands, with TAAU on and off. The noise must
  honour the march's step size (as `blockyDensity` does with `stepSize`): reads spaced wider than a feature fall back
  to that feature's average instead of hitting or missing it. Light reads too.
- **Lighting that doesn't follow the sun.**

The parent anti-goals stand too (sparkle, hard edges at terrain and horizon, purple dusk clouds, swimming shadows).

## Settings

On the Clouds page, shown under a Cumulus heading (the existing options keep their meaning):

| Option | Values | Default | Live? | What it does |
|---|---|---|---|---|
| Cloud Coverage | existing | 1.0 | yes | how much of the sky is cloud |
| Cloud Altitude | existing | 0 | yes | where the cloud bases sit |
| Cloud Thickness | existing | 1.0 | yes | scales the puffs' depth |
| Cloud Speed, Wind Direction, Cloud Tint | existing | | yes | as in C1 |
| Cumulus Size | 0.5 .. 2.0 | 1.0 | yes | scales every shape's width (puffs and towers) |
| Tower Amount | 0 .. 2.0 | 1.0 | yes | how much of the world grows towers; 0 is puffs only |
| Tower Height | 0.5 .. 2.0 | 1.0 | yes | how tall the towers rise |
| Turbulence | 0 .. 2.0 | 1.0 | yes | how fast and how much shapes change; 0 nearly still |
| Cloud Wrap | 0 .. 2.0 (0 off) | 1.0 | yes | how wide the gap round terrain in the layer is |
| Cumulus Distance | 1000 2000 3000 4000 6000 8000 | 4000 | reload | how far out clouds are drawn |
| Cloud Quality | existing | per profile | reload | steps and light reads |

"Live" options go in a new `agCumulus` uniform (or the free parts of an existing one) so they change without a reload,
like the C1 mood options. Cloud Wrap needs Shadows on and the pack's images; without them the option says so in its
comment and does nothing.

## How it works (decided)

### Files and plumbing

- `lib/clouds/cumulus.glsl`: `cumulusDensity(p, detail, stepSize)`, plugged into the existing march with
  `CLOUD_DENSITY`, as Blocky is. `CLOUDS 4`, the option list gains 4, and `cloudsTo` / `cloudsInReflection` handle it.
- The march (`march.glsl`) is shared and keeps its lighting; Cumulus may need its own constants (sigma, light read
  spacings longer for towers that are 100+ blocks tall, the layer's top) passed through defines or small functions,
  not a copy of the march.
- `layerSpan` takes the style's top (base + the tallest tower) and the Cumulus Distance as the far end.

### Shape

- **Layer:** base at `cloudAltitude()`; puffs about 15-40 blocks deep (scaled by Cloud Thickness); towers up to about
  150 blocks (scaled by Tower Height; higher in thunder). Bases flattened, tops rounded.
- **Tower field:** a very low-frequency 2D noise in world space (features a few hundred blocks to a few thousand
  across, scaled by Cumulus Size) sets, per place, the local cloud scale and the local top height. Tower Amount moves
  its threshold. Where it is low, small puffs (tens of blocks across); where high, large masses with tall tops.
- **Base shape:** octave noise (Complementary-style 3D value/Perlin noise) thresholded by coverage and by a height
  profile that is full low in the cloud and narrows toward the local top, so towers taper into cauliflower heads.
- **Wear:** cellular (Worley) noise subtracted at the edges for the billowy, wispy edge; finer at higher quality.
- **Wind:** the shape moves with `cloudWind()`; detail noise moves a little faster than the base, so edges churn.
- **Turbulence:** the noise is also advanced through time (a slow offset in the 3D noise's third axis, or a
  domain warp that changes with time), rate and amount from Turbulence times (1 + rain + thunder).
- **Coverage:** Cloud Coverage and rain as for Blocky; thunder adds coverage and tower height.
- **Step size:** every noise term fades to its mean once the read spacing exceeds its feature size (wear first, then
  base octaves), so far and grazing rays and light reads see averaged cloud rather than banding.

### Noise source

The parent design's order stands: a 3D noise image `image.cloud_noise_img` (64^3 RGBA8, tileable, not cleared)
filled once by `shadowcomp`, guarded so it is filled only when empty or the pack reloads; where images cannot be
bound, the same shape from the 2D `noisetex` with Complementary's two-slice trick. The fallback must be the same shape
at lower quality, not a different look.

### Light

The C2 lighting, with these changes for Cumulus:

- Light reads toward the sun spaced for the taller clouds (out to about 100 blocks), so the far side of a tower is
  dark and its sunward face bright.
- Low sun: the sun's light on clouds is warmer by height in the cloud (tower tops keep the sun longest, as in real
  alpenglow); the existing `cloudSunLight()` and `cloudAfterglow()` are the starting point, and the afterglow weighting
  toward bases stays.
- Far clouds mix toward the sky's own colour in their direction (`skyColor`-style, as Complementary does), on top of
  the existing `cloudHaze`, so the horizon reads as deep air.
- No purple: the greyed sky light stays.
- Lightning: in thunder, now and then, one region of cloud is lit from inside for a few frames (a world-space point
  chosen from time, a soft falloff), white-blue, brief.

### Wrapping

`shadowcomp` writes a small terrain height map (`image.cloud_ground_img`, for example 128^2 R16F over the shadow
distance, centred on the camera and snapped to whole blocks so it stays put on the world) from the shadow map, in the
way `lib/eased.glsl`'s `floorTarget` finds the floor under water. In the cloud march, where a sample is within that
map, the density is reduced by a smooth function of (sample height - ground height) and horizontal distance to rising
ground, widened by Cloud Wrap, so cloud thins to nothing against the slopes and parts round peaks. Outside the map
the clouds ignore terrain. With Shadows off or no images, wrapping is off.

### Water

`cloudsInReflection` reads Cumulus coverage once at mid-layer (density with a huge step size, which is its average),
lit with `cloudBaseLight()`, like Blocky.

## Constraints

- Everything in the parent design's constraints. Vulkan through Afterglow; Sodium and Lithium; shadows off works.
- Blocky stays the default style. Cumulus is in no profile by default (parent design, my call; the user may change
  it).
- Cumulus Distance and Cloud Quality defaults per profile are tuning in C6; until then Cumulus Distance is 4000 for
  every profile.
- Shared machine: take turns with the other sessions for the game and Gradle (memory: fog-water etiquette); `run4.sh`
  rewrites `run/config/afterglow.json`, back it up and restore it.

## Success criteria

1. Reference pictures first: Complementary Unbound and BSL in the user's views (gh.sh `noon`, `set`, `glow2`, and
   -82 65 -89 at ticks 12000 and 13100), then Cumulus in the same views. The user judges Cumulus's shapes and light as
   at least as good as both.
2. Near puffs and far towers visible at default settings in those views.
3. A turn at 90 degrees a second with TAAU on and off: no banding, slices or sparkle in the clouds (user's check).
4. Over a day: the lit side follows the sun; at dusk tower tops warm and lit longest, afterglow on bases.
5. A peak rising into the layer (raised Cloud Altitude down to it, or a mountain) shows the cloud parting round it.
6. Turbulence 0 vs 2 shows still vs visibly evolving shapes; rain and thunder change faster.
7. Every option value and Cloud Quality compiles in the core test that compiles the built-in pack; the 2D fallback
   compiles with images off.
8. GPU cost at 1080p, Cumulus at High quality, Cumulus Distance 4000, wrapping on: at most 1.0 ms over no clouds,
   measured back to back as in C2 (`.superpowers/sdd/clm.sh`). Medium quality reported too.

## Left to the builder

- Exact noise frequencies, octave counts per quality, thresholds, tower field scale, sigma, light spacing: tune
  against the reference pictures.
- Whether the 3D image beats the 2D trick enough to keep (if the 2D one is equal in look and cost, keep only it and
  say so in the design).
- How the height map is filled from the shadow map (sun-angled shadow map, so a column's top is approximate).
- Empty-space skipping, if needed for the budget.
- The lightning flash's look.

## Settled by me (the user can overrule)

- Cumulus is not any profile's default; Blocky stays the default style.
- Towers up to about 150 blocks by default.
- Cloud Wrap's range is the shadow distance (128-192 blocks in the High and Ultra profiles); beyond it, no wrapping.
- Cumulus Distance changes need a reload; the shape and light options are live.
- C3 is built on a new branch `clouds-c3` from `clouds-c1`, since C2 is not merged.
- Cumulus Distance applies to Cumulus only; Blocky keeps its own far end.
- Cloud shadows on the ground and shafts stay in C4 (they will read Cumulus coverage the same way as Blocky's).
- The height map also catches tall builds, since the shadow map holds every block; trees count as terrain.
