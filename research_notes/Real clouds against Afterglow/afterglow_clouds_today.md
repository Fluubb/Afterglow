# Afterglow Default's clouds today: what they model and what they look like

Scope: the built-in pack "Afterglow Default" at `main` (2026-12-03), read from the code and from pictures rendered for
this note on llvmpipe. Sources are repository files (paths relative to the repo root; `PACK/` =
`src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/`). Units: one block = one metre. The pack's
time: worldTime 0 = 06:00, 6000 = noon, 12000 = 18:00, 18000 = midnight; a game day lasts 20 real minutes.

Verification limits for everything below (from `CLAUDE.md`, "Native passes" and "Dynamic weather"): the Cumulus march,
anvils, wisps, size variety and puffiness are "run on a software Vulkan device in a test" (GLSL against Slang on Mesa
llvmpipe); cloud shadows "seen on a software Vulkan device only"; the day arc and evening collapse "unit tests only" plus
a few llvmpipe pictures; high cloud "seen in the offline WebGL preview only". **None of the Cumulus work has been seen in
the game on a GPU.** Values throughout are called "untuned guesses" by the project itself.

## 1. Which cloud styles and layers exist, and what is not modelled

### Takeaway
There are four cloud styles (Off, Game's, Soft, Blocky, Cumulus) and the default is **Blocky**, not Cumulus; no
quality profile turns Cumulus on. Besides the style there is a high-cloud layer (cirrus-like streaks and a veil),
mountain/slope cloud, ground "dawn mist" and haze. Everything stratiform below the high layer (stratus, stratocumulus,
altocumulus, altostratus, nimbostratus decks), precipitation shafts, virga and all accessory clouds are absent.

### Cited Findings
- Cloud Style `CLOUDS` default 3 (Blocky), values 0 Off, 1 Game's, 2 Soft, 3 Blocky, 4 Cumulus — [PACK/lib/settings.glsl:27](PACK/lib/settings.glsl), [PACK/lang/en_us.lang:128-134](PACK/lang/en_us.lang). Profiles: POTATO Game's, LOW Soft, MEDIUM/HIGH/ULTRA Blocky; none selects Cumulus — [PACK/shaders.properties:670-674](PACK/shaders.properties). Cloud Quality default 2 (Medium) — [PACK/lib/settings.glsl:29](PACK/lib/settings.glsl).
- Cumulus needs pack images, Shadows and Afterglow's native `cloudmarch` pass (Vulkan) for its 3D noise volume and low-resolution march; otherwise it falls back to a 2D-noise path marched per pixel without clusters — [PACK/lib/settings.glsl:171-205](PACK/lib/settings.glsl). Giants, shelves, deep shade and anvils exist only from Cloud Quality High (3) up — [PACK/lib/clouds/cumulus.glsl:24-39](PACK/lib/clouds/cumulus.glsl).
- **Blocky**: the game's own 12×12-block cells given depth (15 blocks × Cloud Thickness), corners and top/bottom edges rounded, flat base, lit by a march (σ 0.30/block) — [PACK/lib/clouds/blocky.glsl:5-16](PACK/lib/clouds/blocky.glsl), [PACK/lib/clouds/common.glsl:77-80](PACK/lib/clouds/common.glsl), [PACK/lib/clouds.glsl:17-24](PACK/lib/clouds.glsl). Coverage threshold 0.55 (0.35 in rain), moved 0.2 per unit of Cloud Coverage — [blocky.glsl:14-16](PACK/lib/clouds/blocky.glsl).
- **Soft**: one infinitely thin 2D layer at the cloud altitude, noise tile 9,142 blocks so the large shapes are ~285 blocks across, edges warped "into wisps", lit by one read 24 blocks toward the sun plus a forward-scatter glow — [PACK/lib/clouds/soft.glsl:5-44](PACK/lib/clouds/soft.glsl).
- **Cumulus**: a 3D density field from a baked noise volume (8 billow cells to a 128-texel tile = 768 blocks), clusters with lives, giants, shelves, anvils, wisps — [PACK/lib/clouds/cumulus.glsl](PACK/lib/clouds/cumulus.glsl) (detail in §2).
- **High cloud** (weather stage C): flat layer 2,400 blocks above the Cumulus altitude; streaks combed along Wind Direction (noise tiles 200,000 × 50,000 blocks along/across; fibres 70,000 × 9,000), and an even veil (tile 150,000); carried 3× faster than the low clouds; lit with a Henyey–Greenstein lobe g = 0.7 plus sky light; a 22° halo under a full veil; drawn in `gbuffers_skybasic`, so the Cumulus march draws over it; Overworld only — [PACK/lib/weather/high.glsl:1-79](PACK/lib/weather/high.glsl), [PACK/shaders.properties:414](PACK/shaders.properties).
- **Mountain cloud**: a low band hanging in streaks off steep slopes at the Cumulus altitude − 80 ± 20 blocks (a new level each day), evening through dawn, burning off over the morning, only in clear weather, not in hot/dry places or at sea; drawn out along the wind; only within the ~256-block held ground map and thinned within ~100 blocks of the camera — [PACK/lib/clouds/mountain.glsl:5-39](PACK/lib/clouds/mountain.glsl), [PACK/lib/clouds/cumulus.glsl:88-112](PACK/lib/clouds/cumulus.glsl). Mountains also get extra afternoon towers (+0.35 towers, +0.1 cover; −0.1 cover in the morning) — [cumulus.glsl:115-117, 352-359](PACK/lib/clouds/cumulus.glsl).
- **Dawn mist**: a ground layer from y 62 thinning as exp(−height/3 blocks), thickest late night and around sunrise, burning off through the morning, returning in cold/wet evenings and after rain — [PACK/lib/fog.glsl:55-61](PACK/lib/fog.glsl).
- **Clouds part round terrain** reaching into them (Cloud Wrap, a ground map from the shadow pass) — [PACK/lib/settings.glsl:196-200](PACK/lib/settings.glsl).
- The design note lists as missing: "no accessory clouds (pileus, arcus, virga, rain shafts)"; "Left for later: a dawn stratus or stratocumulus deck (a layer of its own), cloud streets"; "Pileus over fast-rising towers, virga and rain shafts under Building and Unsettled, arcus on storms" — [docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md](docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md). The weather spec reserves stages D–F for further layers; CLAUDE.md says the sky greying of Grey Sheet/Overcast/Unsettled stands "in for stages C and D's layers until they exist" — [CLAUDE.md, Dynamic weather](CLAUDE.md).

### Inferences
- Most players see Blocky (default) or Soft (LOW), not the Cumulus the realism work targets. Any comparison with real clouds should say which style it judges.
- Not modelled at all (checked by absence in `lib/clouds/`, `lib/weather/`): stratus/fog decks aloft, stratocumulus sheets, altocumulus/altostratus (mid-level, 2–7 km), nimbostratus, cirrocumulus, lenticular/wave clouds, cloud streets, rain shafts, virga, mammatus, pileus, velum (the giants' "shelves" come closest), arcus/shelf clouds, wall clouds, fractus/pannus as distinct clouds (only ragged edges), contrails, noctilucent clouds, fallstreaks. In rain the Cumulus field simply fills (coverage up to 0.95) rather than becoming a stratiform deck.

### Gaps
- Blocky and Soft were not rendered for this note (the device test draws Cumulus only); Blocky's look is known from `docs/superpowers/plans/assets/2026-11-27-weather-stage-a-types.jpg` (llvmpipe in the game) only.

## 2. Cumulus: shape, sizes, spacing, motion, life and day cycle (with numbers)

### Takeaway
Cumulus is a value-noise volume cut by a rising threshold (flat base, domed heads) whose billows are 80 blocks; puffs are
40 blocks deep, towers 150, giants up to ~30× a tower (≈4,500 blocks) capped near a "tropopause" at ~2,700 blocks above
the base. Everything sits at y ≈ 192 (≈130 m above sea level), lives in 1,280-block cluster cells, drifts at 2.1 blocks/s
and follows a six-part day arc. Real-world scale is compressed roughly 5–10× in size and height.

### Cited Findings
- **Base altitude**: the game's cloud height (192 when none) + Cloud Altitude (−64…+256) + the day's base rise `agCloudBase` (Cumulus only) — [PACK/lib/clouds/common.glsl:21-28](PACK/lib/clouds/common.glsl). `agCloudBase` = Cloud Base Rise × ((−16 + 64·ramp(1000→8000) · (1 − ramp(12000→18000))) × (1 + 0.5·agHot − 0.5·agHumid) − 32·rainStrength), i.e. −16 at night/dawn up to +48 blocks by 14:00, lower in humid air and rain — [PACK/shaders.properties:513](PACK/shaders.properties). Bases flat: the threshold gets +0.5 over the lowest 5 % of the local top, and a giant's large shapes are read at the height of its lowest eighth so its underside is a plane — [cumulus.glsl:596-609](PACK/lib/clouds/cumulus.glsl).
- **Sky shell**: the cloud layer is a shell on a planet of radius 60,000 blocks, so distant clouds curve down to the horizon; the march ends at 16,000 blocks — [common.glsl:14-16, 89-117](PACK/lib/clouds/common.glsl). Cumulus Distance default 12,000 blocks (1,000–16,000), clouds fade over its last 15 % — [settings.glsl:31](PACK/lib/settings.glsl), [march.glsl:324-331](PACK/lib/clouds/march.glsl).
- **Billow size**: 80 blocks × Cumulus Size — [cumulus.glsl:52-56](PACK/lib/clouds/cumulus.glsl). Tower columns 4× (320 blocks), giant lobes 8× (640), giant mass 16× (1,280); body = 0.6 column + 0.4 billows for towers; giants 0.4 mass + 0.2 lobes + 0.25 column + 0.15 billows; vertical frequency ×2 (columns), ×1.6 (lobes), ×1.3 (mass) — [cumulus.glsl:641-656](PACK/lib/clouds/cumulus.glsl). Billows-on-billows: 3 octaves of cellular bumps (½, ¼, ⅛ billow), reach 0.15 × Cloud Puffiness (×1.6 on a giant), High quality and up only — [cumulus.glsl:44-50, 677-712](PACK/lib/clouds/cumulus.glsl).
- **Depths**: top = mix(40 × Cloud Thickness, 150 × Tower Height × (1 + 0.5·thunder) × size, towers) × the cluster's top scale, ±15 % by a 1,500-block noise — [cumulus.glsl:119-132](PACK/lib/clouds/cumulus.glsl). Dome: the threshold rises with height (puffs `0.02h + 0.16h³`, towers `0.3h³`, giants `0.12h + 0.5h²`), so heads round off; density also thinned over the top fifth — [cumulus.glsl:592-603, 739-741](PACK/lib/clouds/cumulus.glsl). Edges firmer toward the top (spread × 0.6 above h 0.8) — [cumulus.glsl:664-665](PACK/lib/clouds/cumulus.glsl).
- **Coverage**: cover = clamp(0.36 + 0.2·(Coverage − 1) + 0.25·rain + 0.15·thunder + packing (0.03 towers, 0.12 giants) + cluster cover ± mountain terms, 0.02…0.95); threshold = 1 − cover + dome — [cumulus.glsl:349-359, 603](PACK/lib/clouds/cumulus.glsl). A slow field (tile 32,000 blocks) decides tower share (≈ a third of the world at Tower Amount 1) and a broad swing in cloudiness — [cumulus.glsl:78-86](PACK/lib/clouds/cumulus.glsl).
- **Size Variety**: the sky is cut into 8 bands of the slow field, each reading the volume at 0.71–1.41× size (0.5–2× at 2), rotated by the golden angle per band — [cumulus.glsl:197-233](PACK/lib/clouds/cumulus.glsl).
- **Clusters**: 64 × 64 cells of 1,280 blocks (≈ 82 km window) round the camera, drifting with the wind — [PACK/lib/clouds/clusters.glsl:27-40](PACK/lib/clouds/clusters.glsl). A cell is born with a chance 0.8 × amount × Coverage; towers for ⅓ of near clusters and ½ × Far Clouds of far ones; puffs live 240–480 s, towers 480–900 s, giants up to 2× (real seconds) — [clusters.glsl:183-217](PACK/lib/clouds/clusters.glsl). Envelope: builds over the first quarter of life, holds, decays over the last 30 % with its top scale sinking to 0.6 (×0.5 while building) — [clusters.glsl:71-78](PACK/lib/clouds/clusters.glsl). Cluster positions jittered by up to ~⅓ cell by the slow noise — [clusters.glsl:245-256](PACK/lib/clouds/clusters.glsl). In rain the clusters are replaced by the slow field (the sky fills) — [clusters.glsl:265](PACK/lib/clouds/clusters.glsl).
- **Near vs far, giants**: near band = Near Distance (default 1,000 blocks) + 400-block ease — [clusters.glsl:87-97](PACK/lib/clouds/clusters.glsl), [settings.glsl:159](PACK/lib/settings.glsl). Near towers are 1.5× a tower; beyond near + 500…2,500 blocks far towers grow to the day's far size (3–9) × (1 + 2.2·smoothstep(3,000, 11,000, distance)), clamped to 30 (`CLUSTER_GIANT`) — [clusters.glsl:208-215](PACK/lib/clouds/clusters.glsl), [clusters.glsl:30](PACK/lib/clouds/clusters.glsl). So a giant of size 20–30 is 3,000–4,500 blocks tall before the anvil cap.
- **Shelves** (velum-like): about half the giants carry one or two thin sheets at 0.28–0.40 and 0.58–0.72 of full height, max(0.02·height, 24) blocks deep, displaced 0.3 cell downwind, at most 0.35 dense, torn by the billows; none in full rain — [cumulus.glsl:395-468](PACK/lib/clouds/cumulus.glsl).
- **Anvils** (stage C): tropopause = 0.6 × the tallest possible giant height (≈2,700 blocks at defaults); giant tops capped at 1.06× it; an ice slab centred at 0.97 of it, ±0.05 deep, spreading up to 0.9 cell (≈1,150 blocks) downwind, thinning 40 % over that reach, at most 0.5 dense (× Anvils × (1 + thunder)), streaked by wind-stretched fibres — [cumulus.glsl:164-176, 477-531](PACK/lib/clouds/cumulus.glsl).
- **Wear and wisps**: wear (two cellular octaves) is heaviest at the base, little at the head, ×(1 + 0.9·trailing) on the downwind side, capped at 0.85 — [cumulus.glsl:771-785](PACK/lib/clouds/cumulus.glsl). Wisps move the edge by ±0.075 × fray using fibres stretched ×3 along / ×1.5 across the wind, only at ragged bases (more in rain), storm-tower tops in thunder, downwind sides and thinning clusters; fair-weather heads unfrayed; lone wisps in clear air at amount 0.05 in patches ~7,000 blocks apart — [cumulus.glsl:313-320, 713-756](PACK/lib/clouds/cumulus.glsl). Giant Merge turns speckle on giants' edges into wisps — [cumulus.glsl:681-696](PACK/lib/clouds/cumulus.glsl).
- **Motion**: patterns carried at 2.1 × Cloud Speed blocks/s toward Wind Direction (default 20°, east toward south) — [common.glsl:36-43](PACK/lib/clouds/common.glsl), [settings.glsl:142](PACK/lib/settings.glsl). Shapes lean downwind 0.3 blocks per block up — [cumulus.glsl:611-613](PACK/lib/clouds/cumulus.glsl). A 2,048-block warp moves shapes up to ±15 blocks as they "boil"; small shapes rise 0.6 blocks/s × Turbulence (×(1 + rain + 2·thunder)), giants at 0.4 of that — [cumulus.glsl:58-61, 614-620, 672-676](PACK/lib/clouds/cumulus.glsl).
- **Day arc** (`clusterDayArc`, applied at birth): parts begin at worldTime −1000 (dawn), 2000 (morning), 4500 (noon), 7000 (afternoon), 10500 (evening), 13500 (night), each easing over 1,000 ticks; (near, far, flatness, far size, near tower share) = dawn (0.1, 0.5, 0.5, 3, 0), morning (1.3, 0.6, 0.6, 4, 0.3), noon (1, 1, 1, 6, 1), afternoon (0.35, 1.6, 1, 8, 1), evening (0.25, 1.8, 1, 9, 1), night (0.5, 0.6, 1, 4, 0.5); damp/cold biomes wake with more morning cloud, hot/dry with less — [clusters.glsl:99-131](PACK/lib/clouds/clusters.glsl). Evening collapse: near non-giants lose 40 % of height and gain up to +0.08 cover from 11000–13000 until 22000–23500 — [clusters.glsl:133-137](PACK/lib/clouds/clusters.glsl), CLAUDE.md "Stage A, the day's arc".
- **Clear Sun**: far clusters whose life would reach into sunset (west) or sunrise (east) within a 20° window round the sun are not born, so the low sun stays clear — [clusters.glsl:155-177](PACK/lib/clouds/clusters.glsl).
- **Cloud shadows** (stage B): the ground point is carried toward the sun to 20 blocks above the base and the clouds read in 2D there, edge ±0.08, depth 0.8 under puffs to 0.95 under towers/giants, faded between sun elevation ~12° and ~20° (toSun.y 0.2–0.35), off in rain and at night, not in volumetric light — [PACK/lib/clouds/shadow.glsl:33-65](PACK/lib/clouds/shadow.glsl).
- **Lightning**: one flash per 6-s slot with probability = thunderStrength, 200–1,700 blocks from the player, 30–80 blocks above the base, white-blue, a double flicker over 0.3 s, falling off over 70 blocks — [cumulus.glsl:327-347](PACK/lib/clouds/cumulus.glsl).

### Inferences
- Scale against real cumulus (figures from the realism spec): real fair-weather bases ~0.5–2 km vs 192 (+−16…+48) blocks here; humilis are "tens to hundreds of metres" deep (40 here); congestus several km (towers 150, giants ~3–4.5 km); cumulonimbus tops ~12 km (tropopause here ~2.7 km); anvils "kilometres to tens of km" (≤ ~1.2 km here). Sizes are ~5–10× too small, and the giants are compensated by placing them at 3–11 km instead of 50–150 km, which the spec calls "a deliberate cheat that reads right".
- Size distribution is three bins (puff/tower/giant by distance) rather than a power law; there is no cloud-street organisation; spacing is set by 80-block billows and the cluster lattice, not by boundary-layer depth.
- The day arc still gives the morning (09:00–11:30 game time) the most near clouds (1.3×), which matches real fair-weather cumulus onset a few hours after sunrise, but storms (giants) peak in the evening part (far size 9) rather than mid-afternoon.

### Gaps
- No measured cloud fraction or spacing per weather type exists (the spec lists it as "Later").
- Giants' aspect ratio in pictures was not measured; the spec estimates 3–4 : 1 tall:wide before anvils.

## 3. Lighting model (march.glsl, copied in Slang)

### Takeaway
A ray-march with Beer–Lambert extinction (σ = 0.3/block for Cumulus), a few light reads toward the sun, a 3-octave
"multiple scattering" approximation with a two-lobe Henyey–Greenstein phase (g 0.6 / −0.3), a powder term, sky light
graded with height, a tiny ground bounce, a rose "afterglow" on bases after sunset, height-dependent sun colour so tall
heads keep sunset light, and an aerial-perspective term that takes blue faster than red. No true multiple scattering,
no Mie forward peak or glory, no ground-coloured bounce, and the sky behind the cloud colours the haze.

### Cited Findings
- Steps per quality: Low 8 steps / 2 light reads / no detail; Medium 16/3; High 24/4; Ultra 40/6 — [PACK/lib/clouds/march.glsl:39-56](PACK/lib/clouds/march.glsl). From High up the march is adaptive: fine stride ≥ 6 blocks (about a pixel), leaps up to 600 blocks through air the cluster map says is empty — [march.glsl:202-269](PACK/lib/clouds/march.glsl), [PACK/lib/clouds.glsl:42-47](PACK/lib/clouds.glsl).
- Extinction: σ = 0.3 per block at density 1 (Blocky 0.30, default 0.12), ×(1 + 0.5·rain) — [clouds.glsl:20, 30](PACK/lib/clouds.glsl), [march.glsl:258, 113](PACK/lib/clouds/march.glsl). Light reads at 1.5, 4, 9, 18, 30, 45 blocks × reach 2.2 (Cumulus), the first two with full detail at High+; giants get 3 more reads each 2.2× farther (to ~1,000 blocks) at weight 0.12, plus the cluster map's estimate of giants in the way (`cumulusMassToSun`, 3 reads to ~11,000 blocks, weight 0.06) — [march.glsl:81-114](PACK/lib/clouds/march.glsl), [clouds.glsl:31-52](PACK/lib/clouds.glsl), [cumulus.glsl:361-392](PACK/lib/clouds/cumulus.glsl).
- Scattering: energy = Σ_{o=0..2} kᵒ·exp(−τ·0.6ᵒ)·phase, k = 0.38ᵒ, phase = mix(HG(g = 0.6k), HG(g = −0.3k), 0.3)·4π — [march.glsl:121-129](PACK/lib/clouds/march.glsl); HG in [PACK/lib/sky.glsl:65-67](PACK/lib/sky.glsl); Slang copy [src/main/passes/cloudmarch/march.slang:91-99](src/main/passes/cloudmarch/march.slang).
- Powder: 1 − exp(−12·density), mixed in by 0.6·smoothstep(0, 0.6, τ) — [march.glsl:130-131, 137](PACK/lib/clouds/march.glsl).
- Sky light: × mix(0.35, 1, height-in-cloud) (base 0.18 under a giant), ×(1 − 0.25·rain); ground bounce sun × 0.015 × (1 − height); sky light on clouds desaturated 25 % (+60 % at golden hour) "so blue under an orange-lit cloud does not read purple" — [march.glsl:138-146](PACK/lib/clouds/march.glsl), [common.glsl:136-146](PACK/lib/clouds/common.glsl).
- Sun colour on clouds: (1, 0.88, 0.72) × 2.6 × transmittance at the sun's height + 0.00025 × blocks above the base (capped at 600 blocks), rose tint at golden hour, moonlight (0.05, 0.06, 0.09) at night, ×(1 − 0.7·rain) — [common.glsl:119-134](PACK/lib/clouds/common.glsl), [march.glsl:132-136](PACK/lib/clouds/march.glsl).
- Afterglow: crimson/rose on the bases while the sun is 0.01–0.12 below the horizon (in sunHeight units), weighted (0.3 + 0.7·cos²) toward the sun side, dimmed through cloud — [common.glsl:148-159](PACK/lib/clouds/common.glsl), [march.glsl:147-153](PACK/lib/clouds/march.glsl).
- Aerial perspective (`cloudAir`): transmittance exp(−d·0.0003·FogDensity·(1 + 6·rain)·low·(0.7, 0.9, 1.25)), "low" up to 1 + 5 for level rays with a far surface; in-scatter = sky colour (haze grey in rain), and the far surface's colour below the horizon — [march.glsl:165-192](PACK/lib/clouds/march.glsl). Clouds within 150–600 blocks get no haze (crisp near clouds) — [march.glsl:338-340](PACK/lib/clouds/march.glsl).
- High cloud: lit by sun (transmittance at h + 0.08, so it stays lit a little after sunset) × (0.45 + 2.2·HG(0.7)) + 1.1 × sky ambient — [high.glsl:67-72](PACK/lib/weather/high.glsl).
- Reflections in water read Cumulus once at base + 20 blocks as coverage, lit by a fixed base light (sun 0.3 + sky 0.5) — [clouds.glsl:132-169](PACK/lib/clouds.glsl), [common.glsl:161-169](PACK/lib/clouds/common.glsl).
- The spec's own assessment: σ = 0.3/block is "about 4× real cloud", compensating puffs 5–10× smaller; "a single or double Henyey–Greenstein lobe misses the strong forward peak and the glory"; liquid water does not grow with height ("density saturates to 1 just inside the edge at every height") — [realism spec](docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md).

### Inferences
- With σ = 0.3 and only 3 octaves, thick cores and bases go very dark (see §6: near-black undersides at noon). Real cumulus bases are mid-grey because multiple scattering and ground/sky light fill them; the 0.015 ground bounce and 0.35× sky light at the base appear too low.
- No silver-lining peak sharper than g = 0.6, no glory/fogbow, no crepuscular rays from clouds (cloud shadows are not in the volumetric light).

### Gaps
- No measurement of absolute brightness against a reference (the test pictures use their own tone curve, see §6).

## 4. Weather types and how they change the clouds

### Takeaway
Each game day gets one of eight types (clear, fair, high fluff, hazy, building, grey sheet, overcast, unsettled) that scale
existing Cumulus parameters and the high layer; there is no separate stratiform deck, so Grey Sheet and Overcast differ
from Fair mainly through sky greying, the high veil and fewer, flatter Cumulus.

### Cited Findings
- Roll weights: clear 20 %, fair 26 %, high fluff 13 %, hazy 12 %, building 11 %, grey sheet 6 %, overcast 6 %, unsettled 6 %; spells and "every third day differs" rules; change at a per-day hour 05:00–14:00 over 1–4 h — [PACK/shaders.properties:240-247](PACK/shaders.properties), [CLAUDE.md "Dynamic weather"](CLAUDE.md).
- Per-type scales at Full variety (Mild = default = 0.8 of the deviation from 1) — [shaders.properties:273-310, 396-400](PACK/shaders.properties):

  | Type | Cover | Towers | Near | Far | Wisps | Puffiness | Haze | Dawn mist | Streaks | Veil |
  |---|---|---|---|---|---|---|---|---|---|---|
  | 1 Clear | 0.2 | 0 | 0.1 | 0.4 | 0.6 | 1.0 | 0.6 | 1.0 | 0.15 | 0 |
  | 2 Fair | 1.0 | 0.5 | 0.7 | 1.0 | 1.0 | 1.3 | 0.9 | 1.0 | 0.25 | 0 |
  | 3 High fluff | 0.3 | 0 | 0.2 | 0.5 | 1.2 | 1.15 | 1.0 | 0.8 | 1.0 | 0.35 |
  | 4 Hazy | 0.6 | 0.3 | 0.3 | 0.8 | 0.8 | 0.8 | 1.8 | 0.5 | 0.3 | 0.25 |
  | 5 Building | 1.05 | 1→2 (afternoon) | 0.45 | 1.6 | 1.2 | 1.4 | 1.3 | 0.6 | 0.35 | 0.15 |
  | 6 Grey sheet | 0.4 | 0 | 0.3 | 0.4 | 1.0 | 0.6 | 1.2 | 0.6 | 0.4 | 1.0 |
  | 7 Overcast | 1.25 | 0 | 1.3 | 1.2 | 0.6 | 0.4 | 1.3 | 1.2 | 0 | 0.6 |
  | 8 Unsettled | 1.3 | 1→0.7 | 1.2 | 1.0 | 1.8 | 0.85 | 0.8 | 0.7 | 0.55 | 0.3 |

- Rain closes the sky over ~1 min (coverage to max(cover, 1.4 − 0.9·deck)) and breaks it over minutes with wispier edges; "air memory" thins haze after rain, leans coverage toward Fair, grows towers after warm spells — [shaders.properties:347-373](PACK/shaders.properties), CLAUDE.md "Dynamic weather".
- A weather front: new coverage reaches the upwind horizon first (from 18,000 blocks upwind) in the keeper's births and Blocky/Soft coverage — CLAUDE.md "Dynamic weather"; [clusters.glsl:197-198](PACK/lib/clouds/clusters.glsl).
- Sky weather `agSkyWeather` greys the sky and dims sun/cloud tint for types with a high sheet or low deck — CLAUDE.md.
- Earlier in-game llvmpipe check (Blocky): "the eight types are not recognisable at a glance … Grey sheet and Low overcast look like Fair"; Cumulus: "Hazy looks much like Clear" — [docs/superpowers/plans/2026-11-27-afterglow-dynamic-weather.md:490-501](docs/superpowers/plans/2026-11-27-afterglow-dynamic-weather.md), pictures `docs/superpowers/plans/assets/2026-11-27-weather-stage-a-types.jpg`, `…-stage-a-cumulus.jpg`.

### Inferences
- "Overcast" is modelled as many flattened Cumulus (cover 1.25, puffiness 0.4) plus a 0.6 veil 2,400 blocks up, not as a continuous low stratus/stratocumulus deck; Grey Sheet (altostratus-like) has only the thin high veil and greying. Real overcast/altostratus skies are uniform sheets; the pictures (§6) confirm the gap.

### Gaps
- The table numbers are the Full-variety targets; the exact Mild values at a moment depend on blends, memory and rain, which were not traced.

## 5. What the design specs already compare, and what remains

### Takeaway
`2026-12-02-afterglow-cumulus-realism-design.md` lists eleven differences from real cumulus; stages A (moving base, late
morning, evening collapse), B (ground shadows) and C (anvils) have since been implemented; the rest remain.

### Cited Findings
- Spec's "matches": flat bases with rounded heads; downwind lean with firm upwind side and downwind wear/wisps; cauliflower lobes on giants; ragged bases in rain; afternoon/evening giants; mountain afternoon towers; motion (2.1 blocks/s ~128 blocks above the eye ≈ angular rate of 10 m/s at 1 km); giants 6–10° over the horizon — [realism spec](docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md).
- Spec's differences: 1 no deep-convection tops/anvils; 2 giants taller than wide (3–4:1), near towers are mediocris not congestus; 3 base never moves; 4 morning backwards; 5 three size bins, no power law; 6 no spacing rule, no cloud streets, cloud fraction not measured; 7 no ground shadows; 8 decay sinks tops instead of eroding edges, fibres suit ice better than fair-weather edges; 9 no accessory clouds; 10 water content does not grow with height; 11 time scales (a puff lives 4–8 real minutes, longer than the ~4.6-minute morning) — same source.
- Since done: stage A base rise and day arc (items 3, 4), stage B cloud shadows (7), stage C anvils (1, partly 2) — [CLAUDE.md "Cumulus against real clouds"](CLAUDE.md). Stage C's own llvmpipe look: "a pale flat sheet … its lower edge reads hard and its upper edge ragged (a real anvil is the other way round)" — same source.
- Still open per the spec's "Later": power-law sizes; cloud streets; erosion-style decay and liquid shreds; density growing with height (`mix(0.4, 1.0, h)`); pileus, virga, rain shafts, arcus; a sharper forward phase (HG + Draine) for silver lining and glory; measuring cloud fraction and spacing per type; a dawn stratus/stratocumulus deck — [realism spec](docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md).
- Other cloud specs in `docs/superpowers/specs/` (history, not re-read in full): `2026-10-21-afterglow-clouds-design.md`, `2026-10-22-afterglow-clouds-c3-cumulus-design.md`, `2026-10-22-afterglow-clouds-c4-polish-design.md`, `2026-11-05-afterglow-cumulus-day-sky-design.md`, `2026-11-13-afterglow-cumulus-giants-design.md`, `2026-11-14-afterglow-far-cloud-weight-design.md`, `2026-11-23-afterglow-n1-cloud-march-design.md`, `2026-11-27-afterglow-dynamic-weather-design.md`.

### Inferences
- Remaining large gaps vs reality, in likely visibility order: no stratiform layers (overcast/grey days), too-dark cloud bases, small absolute scale and low base, giants that read as a mass of small puffs rather than a coherent tower (§6), no precipitation features, no power-law size mix or organisation.

### Gaps
- The older specs were not checked line by line for differences they list that the realism spec dropped.

## 6. What the rendered pictures look like (llvmpipe, sky-only frames)

### Takeaway
On clear-sky frames the Cumulus reads convincingly as cumulus at a distance (a horizon band of cauliflower heads, wind-
stretched wisps), and from above as a soft cloud sea. Up close and on giants it looks less real: near-black undersides,
a "popcorn"/foam texture on giants with no single coherent tower, flat sheared slabs, hard straight cut-offs, and a few
straight-line artefacts. Weather types other than Clear/Fair/Building/Unsettled are hard to tell apart.

### How the pictures were made (limits)
- `./gradlew :test --tests '*CloudMarchDeviceTest.rendersViews*'` with `AFTERGLOW_CLOUD_VIEWS` set (Mesa llvmpipe,
  9 min 51 s for 29 views). Each view: 640×360, camera looking along +x (east), 8 frames of history, Cloud Resolution
  Full (`new CloudCases.Case(v.name(), 3, v.quality(), …)`), Cloud Quality High, Cumulus Distance 12,000 — [src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java:790-870](src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java).
- Frames are **sky only**: no terrain, no far surface, no pack sky — the clouds are laid over a fixed slate-blue
  (0.18, 0.26, 0.42) and tone-mapped by 1 − exp(−1.5v), not the pack's exposure, bloom or tone map — [CloudMarchDeviceTest.java:876-896](src/test/java/dev/afterglow/mod/vulkan/passes/CloudMarchDeviceTest.java). So sky colour, sunset sky, absolute brightness and the clouds' bottom edge against land are not representative; the "type's sky colour" (greying) is not shown.
- Cluster fields: `weather-*` use the pack's own keeper (`KEEPER`, random per seed); all others use synthetic fields — `MIXED` (35 % empty, 30 % puffs, 35 % towers of size 1.5, towers over the camera) and `GIANTS` (as MIXED plus size-20 giants 3 and 5 cells ≈ 3,800 and 6,400 blocks ahead) — [src/test/java/dev/afterglow/mod/vulkan/passes/CloudCases.java:100-185](src/test/java/dev/afterglow/mod/vulkan/passes/CloudCases.java). MIXED is far cloudier than a fair day.
- GLSL reference and native Slang pictures agree: 0–11 pixels per 230,400 differ, by at most 11/255 (checked for this note).
- Six extra views were rendered with a temporary edit to `CloudView.all()` (reverted; `git diff` clean): `tmp-dawn-giants` (worldTime 23300 ≈ 05:18), `tmp-sunrise-giants` (23900 ≈ 05:54, sun ahead in the east), `tmp-sunset-giants` (12400 ≈ 18:24, sun behind), `tmp-sunset-fair` (12200, keeper, Fair), `tmp-morning-fair` (3000 = 09:00, keeper, Fair), `tmp-noon-fair-up` (6000, pitch 30°, keeper, Fair).

### Cited Findings (pictures in `views/`, all `*-native.png`; observations are mine)
- **weather-0-off** (Variety off, 15:00, pitch 8°): a dense band of cauliflower Cumulus along the horizon, bright sunlit heads with blue-grey shaded clefts; small wisp streaks top right; a flat sheared slab top left with a hard straight upper edge. Reads as a real "cumulus on the horizon" afternoon from a distance; the band's bottom is cut by a sharp horizontal line (no ground in these frames).
- **weather-1-clear**: almost empty sky — a thin line of tiny puffs at the horizon and one flattened sheet near the top right. Plausible clear day; the puffs at the horizon are speckle-sized.
- **weather-2-fair**: horizon band of heaped cumulus on both sides with a clear gap in the middle; overhead two or three elongated, flat, wind-sheared slabs with blue-shaded undersides and ragged upper rims; feathery wisps at upper right. The horizon reads well; the near slabs look like smeared pancakes, not humilis puffs (rounded tops, flat bases).
- **weather-3-high-fluff** and **weather-6-grey-sheet**: nearly identical to Clear (a horizon line of small puffs, one flat slab). The high streaks/veil that define them are drawn in `gbuffers_skybasic`, which these frames omit, so they cannot show here.
- **weather-4-hazy**: few clouds, low flat lenses; pale **semi-transparent rectangles with vertical edges** at the horizon (an artefact of the frame's far end/fade; not explained). Haze barely visible.
- **weather-5-building** and **weather-8-unsettled**: big banks either side with dark slate-blue shaded flanks and bright sunlit lobes, wisps above. The most "real" looking of the set (resembles congestus banks), though the dark parts are very dark blue and the structure is many mid-size lumps rather than distinct towers.
- **weather-7-overcast**: not overcast — scattered flattened lens/roll shapes and wisps on mostly blue (slate) sky. In reality an overcast sky is a continuous grey deck; here it reads as stratocumulus fragments at best.
- **giants-ground** / **-fog0** (pitch 2°, synthetic giants ahead): a jumble of many small puffs and mid towers filling the lower third, with dark lens-shaped plates (shelves seen edge-on) and a bluish translucent tower; the two size-20 giants do not read as two distinct storm towers. Fog 0 vs default fog differs little.
- **giants-y400** (camera at y 400, above the puff layer): a field of puffs below, a lumpy distant mass, and **thin straight white lines** converging toward the right of the mass (an unexplained artefact; also faintly in giants-ground and tmp-sunrise-giants). A detached bluish blob hangs high in the frame.
- **giant-near-base** (20° fov at the giant 2 cells ahead): a wall of cauliflower filling the frame, crossed by dark navy horizontal bands (shade under lobes/shelves); in the lower part short vertical streaks/columns (the giant's lower sides read the shelf-height shapes); with fog 0 the base region is near-black. Looks like a texture of cotton balls rather than one cloud with a hierarchy of turrets.
- **giant-side** (from y 450): a broad mound of fine foam/"popcorn" with a ruler-flat base line, little large-scale lobing, plus two straight diagonal white bars and a patchy sheet (top right). **merge0** variants: visibly more speckle (scraps with sky between), confirming Giant Merge reduces speckle but the default is still granular.
- **puffs-ground** (noon, pitch 25°, MIXED towers overhead): undersides **near-black navy** over most of the frame, lit only at rims, with a distant bright band at the horizon. Reads like a storm, not fair-weather cumulus at noon (real bases under a high sun are mid to light grey). Variety 0/2 and puff 0/2 change edge detail (puff 0: smooth blobby rims; puff 2: more knobbly) but not the darkness.
- **puffs-above** (from y 420, pitch −20°): a continuous sea of soft rounded tops, evenly grey-white, blurry (diffuse edges, little crisp cauliflower), with grain noise; resembles a stratocumulus top seen from a plane more than separate cumulus. Size Variety 2 shows larger smooth swells in places.
- **tmp-morning-fair** (09:00): the most convincing near-field picture — separate rounded puffs overhead with flat-ish bases and blue-grey undersides, a field of smaller puffs receding to a dense horizon band. Overhead puffs are soft "pillow/marshmallow" shapes with few small bumps; lit sides lack crisp detail.
- **tmp-noon-fair-up** (noon, 30° up): empty sky overhead, a horizon band and wisps only (the keeper's random draw; noon near amount × Fair 0.7 × Mild).
- **tmp-sunrise-giants** (sun ahead): copper/orange-lit masses with dark brown cores, bright orange rims toward the sun (forward scatter), plausible sunrise colours; the same straight streak artefacts faintly.
- **tmp-dawn-giants** (05:18, before sunrise): almost all clouds black silhouettes with a few orange-lit heads. **tmp-sunset-giants** (looking away from the set sun): near-black silhouettes with only a few tower heads lit gold (alpenglow from `cloudSunLightAt`). Against a real post-sunset eastern sky, clouds facing the twilight are usually pink/grey, not black; part of the darkness here is the fixed backdrop and tone curve.
- **tmp-sunset-fair** (18:12): a long flat slab with an orange-lit rim, dark brown bank below with orange edges.
- Earlier pictures in the repo: `docs/superpowers/plans/assets/2026-11-26-cumulus-wisps-preview.png` (offline 2D-noise preview: blue sky, white cumulus with wind-combed wisps; rain/thunder as dark grey bands; dawn as copper-brown with contour-like banding), `…/2026-11-27-weather-stage-a-cumulus.jpg` (in-game on llvmpipe: soft blurry puffs and a smooth tower, a flattened horizon band), `…/2026-11-27-weather-stage-a-types.jpg` (Blocky: flat slab clouds with rounded edges, types look alike).

### Inferences
- What looks real: the horizon band of heaped cumulus on Fair/Building/Unsettled afternoons; downwind wisps; morning puff fields; sunrise colouring and forward-scatter rims; the cloud sea from above (as a stratocumulus top).
- What looks off: (1) near-black bases and shaded flanks; (2) giants as granular foam without a dominant tower/turret hierarchy, flat ruler-cut bases visible from the side, and anvils that are hard below / ragged above (per CLAUDE.md); (3) flat sheared pancake slabs overhead with sharp upper rims; (4) Overcast/Grey Sheet/High Fluff/Hazy indistinguishable from Clear in the Cumulus layer; (5) unexplained artefacts — straight thin lines near giants, translucent rectangles at the horizon, vertical streaks low on giants; (6) soft, blurry near-field edges with grain.
- Many of these may differ in the game (pack sky, exposure, bloom, TAAU, real keeper over time), which no one has looked at on a GPU.

### Gaps
- Not rendered: Blocky, Soft, mountain cloud, dawn mist, high cloud, rain/thunder in the Cumulus views, cloud shadows; Low/Medium/Ultra quality; anything in motion. The straight-line and rectangle artefacts were not diagnosed.
