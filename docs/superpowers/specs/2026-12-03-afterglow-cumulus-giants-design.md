# Afterglow Default: giants as coherent storm towers (report C3)

Date: 2026-12-03. Base: branch `ccr-b301cef7-t5m5hi` at `5c1ae94`. Style: Cumulus only (`CLOUDS 4`), High and Ultra
(the giants). Parents: `2026-12-02-afterglow-cumulus-realism-design.md` (its goals, anti-goals and constraints stand),
`2026-11-13-afterglow-cumulus-giants-design.md`. Evidence: `reports/Real clouds against Afterglow.md`, C3 and its
"Sizing and fluffiness check" (measurements on llvmpipe, temporary test, not kept).

Status: stages 1 and 2 built (see "Progress"); stage 3 tried and backed out (see "Stage 3, wider"). Nothing has been seen in the game or on a GPU.

## What real storm towers look like

- A thunderstorm cell is "of order 10 km in diameter and 10 km thickness", with "a nearly vertical stem of diameter
  roughly equal to its depth" ([Stull, Practical Meteorology ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)).
- Cloud outlines are fractal. The perimeter–area dimension is D ≈ 1.35 for cumulus and D ≈ 1.18 for cumulonimbus,
  which are smoother ([NPG 31, 497, 2024](https://npg.copernicus.org/articles/31/497/2024/)). For a level set of a
  noise sum, D maps to an amplitude law of amplitude ∝ size^H with H = 2 − D, so H ≈ 0.65 for cumulus and 0.82 for Cb.
- Congestus heads are domes made of domes, at three or more scales (WMO atlas photo 4766). Above the freezing level
  the top glaciates: calvus is "a whitish mass without sharp outlines", and capillatus is fibrous, often an anvil
  ([WMO, Cb remarks](https://cloudatlas.wmo.int/en/explanatory-remarks-and-special-clouds-cumulonimbus.html)).
- Where the head freezes: cloud tops glaciate anywhere from about −5 to −37 °C, near −15 °C on average for half
  the water frozen ([Komurcu et al. 2014, via KIT](https://publikationen.bibliothek.kit.edu/1000082995/18357049));
  congestus summits are said to freeze as they pass about −30 °C
  ([colweather](https://colweather.org.uk/gal-clouds-cumulonimbus.php), one observer's page). A calvus top holds
  little ice, so it stays rounded but loses its sharp outline, and soon turns fibrous
  ([Wikipedia, Cumulonimbus calvus](https://www.wikipedia.com/wiki/Cumulonimbus_calvus)). In a summer standard
  atmosphere (about 25 °C at the ground, 6.5 K/km) −30 °C lies near 8.5 km, under a tropopause of 11–12 km: about
  0.7–0.75 of the way up. Stage 2 takes 0.75.
- The flanks and the base: congestus's upper parts have "well-defined and strongly shaded projections and domes",
  its base is "relatively dark … nearly horizontal and fairly often ragged"
  ([WMO, Cumulus congestus](https://cloudatlas.wmo.int/en/cumulus-congestus.html)); a Cb's upper part "loses the
  sharpness of its outlines" only as ice forms, and "low, ragged accessory clouds (pannus) often develop under"
  it ([WMO, Cb remarks](https://cloudatlas.wmo.int/en/explanatory-remarks-and-special-clouds-cumulonimbus.html)).
- The updraught core reaches the tropopause and spreads out there as the anvil. A mature Cb is as massive near its
  top as below; it does not thin into a spire.

## What the pack draws today (measured, llvmpipe)

- A lone giant at Cloud Coverage 1 is a cone. As an equivalent disc it is about 1,300 blocks across at its base, 900
  at 800 blocks up and 470 at 1,350, and it is gone by about 1,700 (0.6–0.65 of the 2,700-block tropopause). Its top is
  drawn to 2,860, so the anvil above it floats.
- The fill is set by the day's coverage: 34 % of the footprint at the base at coverage 1, 45 % under Unsettled, 2 % at
  coverage 0.36. Towers are born only where the day's type has towers, so a near-empty giant is one that outlives a
  change of weather, or one of Hazy's (coverage 0.6).
- Per scale, the small shapes outweigh the large ones (half-billow bumps 0.072 against the mass's 0.052). That is the
  foam. The large shapes average down to 0.53 of one noise's spread, so the cover decides the fill and the mass has
  little say in the shape.

## Goals

1. A giant reads as one tower: a broad stem that stays broad up to the tropopause, with lobes and turrets on it.
2. Amplitudes fall off with size as the real outlines do: H ≈ 0.82 for the giant's large shapes, H ≈ 0.65 for the
   turrets on its flanks.
3. A giant that exists is drawn full whatever the day's coverage. Whether it should exist stays the keeper's decision.
4. A soft (calvus) head above the freezing height, fibrous where the anvil grows.
5. Width to height at least 1 : 1.5 at the stem, as near 1 : 1 as cost allows.

Anti-goals: no change to puffs or ordinary towers in this stage; no change at the new option's off value.

## Design

Every change is weighted by `giant × form`, where `giant` is today's share of a giant and `form` is a new mood option,
Giant Form (`GIANT_FORM`, 0–1, default 1 once tuned). Every mix weight is exactly 0 at Giant Form 0, so that value
keeps today's look bit for bit and the march cases keep their meaning, as Anvils does. The option needs one uniform
component; 55 of 64 slots are used. `cumulus.glsl` and `cumulus.slang` change line for line.

### Stage 1: the large shapes and the cover

- **Body weights by H.** Mass, lobes, columns and billows go from (0.40, 0.20, 0.25, 0.15) to (0.50, 0.29, 0.16, 0.05).
  That is (1, 0.57, 0.32, 0.10) normalised: (16/8)^−0.82, (16/4)^−0.82 and 16^−0.82. The sum is still 1, so the mean
  stays at 0.5. The body's spread rises from 0.53 to 0.60 of one noise's.
- **Bumps by H on giants.** Today a giant's bump reach is `puff × (1 + 0.6·giant)`. It becomes
  `puff × mix(1.6, 0.12, giant·form)`. The 0.12 comes from H 0.65 from the columns down: 0.021 × (1/8)^0.65 = 0.0054,
  set against today's 0.045. Giant Merge's clutter follows by itself, because its "busy" term reads that reach.
- **Cover kept up.** `cumulusCover` reads coverage as `max(agAirMix.y, 1)` for the giant's share. Rain, thunder, the
  cluster's own cover and the mountains still add on top.
- **Filled to the tropopause.** The giant's dome (`0.12h + 0.5h²` over the local top) uses up the body's spread by
  h ≈ 0.6. Replace it with a shallow ramp plus a rounding over the last tenth below the capped top, tuned against the
  targets below.

Targets (lone giant, Coverage 1, density over 0.05 as a share of the footprint, the report's measurement):

| Height (× tropopause) | 0.05 | 0.5 | 0.9 | 1.1 |
|---|---|---|---|---|
| today | 34 % | 4.4 % | 0 | 0 |
| target | 40–50 % | 30–40 % | 15–30 % | 0 |

The same targets at coverage 0.36 (a giant outliving a change of weather), within 5 points of coverage 1.

### Stage 2: the head

Above 0.75 of the tropopause the edge's spread widens up to 2× and the bumps fade to nothing (calvus). Where
`cumulusAnvilAmount` > 0, the wisps' fibres are laid across the edge with fray = amount (capillatus), as Giant Merge
lays them today. Both are weighted by `form`.

### Stage 3: width (decision open)

The stem's width is the cluster map's: one 1,280-block cell, blended bilinearly. Filled to the top (stage 1), the
giant would be about 1,300 wide and 2,860 tall, 1 : 2.2. There are two ways to reach 1 : 1.5 or better:

- **Wider:** the keeper (`shadowcomp3`) gives a giant's eight neighbours a half share. The giant then spans about
  2,500–3,000 blocks. This touches the keeper, the ground map, the shelves' and anvils' cell reads, and
  `cumulusMassToSun`.
- **Lower:** giants' heights scaled down by about 0.6 (the tropopause follows). The cost is in the shaders only, but
  the far banks no longer stand as tall over the horizon, which the giants' design tuned on purpose.

Recommendation: wider. The horizon's tall banks are the giants' point, and the keeper change is local to `clusterBirth`.
**Decided 2026-12-03: wider.**

## Verification

- Turn the report's temporary measurement into a kept device test, `giantsFillTheirTowerToTheTropopause`: the anvils
  fixture at mode 0 with `LONE_GIANT`, a height scan, and the table's targets asserted at Giant Form 1. At Giant Form 0,
  today's values bit for bit.
- GLSL against Slang in every march case, plus new cases `giants-form` and `giants-form-thunder`.
- `rendersViews` (`giants-y400`, `giant-side`, `weather-5-building`, `weather-8-unsettled`): judged from
  `NAME-pack.png`, with Giant Form 0 against 1.
- Unit tests: the option compiles in every dimension and without images; nothing changes at 0 (source asserts).
- Not covered by any of this: the game, a GPU, GPU cost. Stage 1 reads no extra noise (the bumps are read less often
  as their reach shrinks), so the cost should be neutral or lower. That is an expectation, not a measurement.

## Later: puffs

The same measurement found puffs spaced about right at ordinary coverage: nearest neighbours 310 blocks apart, against
a real 2.8 boundary-layer depths, about 350. They are about 2× too close on a sparse day. They are also too flat:
about 30 blocks deep on 400-block chords, a depth/chord of 0.08 against a real 0.25–2
([Berg et al. 2006](https://arm.gov/publications/proceedings/conf16/extended_abs/berg_lk.pdf)). Their bumps are
weaker than H 0.65 asks: 0.045, 0.023, 0.011 against 0.083, 0.053, 0.034. A separate note, after this one: puff depth
by type (humilis in the morning, mediocris later), the bump octaves halving by 2^−0.65 instead of 2^−1, and spacing
held as cover falls (births thinned by area, not by size).

## Progress

### Stage 1 (2026-12-03)

Built as designed, with two departures:
- **The stem is written as a correction to the threshold**, `threshold += form·h·(RISE − 0.12 + h·(TAPER·h − 0.5))`, not as
  a mix of the dome. For a full giant the curve is the same. For a partial giant (its fringe), the form's share of the
  giant's dome polynomial (0.12h + 0.5h²) is replaced. The reason is bits: every change runs only under
  `if (form > 0)`, so Giant Form 0 is today's look. A mix that reused the dome's terms, or the `smoothstep` at its
  base, still moved 53 of 294,000 densities by a float step (up to 4.3e-7) at Giant Form 0, because the driver fused
  the old expression differently. The correction shares no terms with the dome.
- **Tuned values:** `GIANT_STEM_COVER` 0.09, `GIANT_STEM_RISE` 0.05, `GIANT_STEM_TAPER` 0.15. The body weights and
  the bumps' 0.12 are as designed. Wear and Giant Merge are unchanged.

New option: Giant Form (`GIANT_FORM` 0–1, default 1, mood, `agGiantForm`, 57 of 64 slots), in the march's frame block.

Verification:
- **Run on a software Vulkan device in a test** (llvmpipe, Mesa 25.2.8, Slang, anvils fixture, lone giant):
  - `giantsFillTheirTowerToTheTropopause`: fill 46.9 % / 39.3 % / 17.1 % at 0.05 / 0.5 / 0.9 of the tropopause,
    against today's 34 % / 4.4 % / 0. On a thin day (coverage 0.36) 42.8 % / 37.4 % / 16.6 %. Nothing at 1.1 with
    Anvils on.
  - `giantsAreTowersNotFoam`: outline roughness on a 10-block grid 4.4 and 3.9 at 0.2 and 0.4, against 8.1 and 8.6 at
    Giant Form 0 (a disc is about 1.3).
  - Both tests failed on the code before the change.
- **GLSL against Slang:** every march case, plus new cases `half-high-giants-form0` and `half-high-giants-thin-day`.
  The whole `./gradlew check` passes with `spirv-val` (912 core tests, 3 skipped; device tests all passing).
- **Bit for bit at Giant Form 0:** checked once against the code before it (Slang only, lone giant, Anvils 0 and 1,
  17 heights; temporary test, not kept). The GLSL side was not checked this way.
- **Unit tests:** `BuiltinPackTest.giantFormIsAStormTowerOnlyWhereItIsOn` (every change guarded).

Seen on a software Vulkan device only (`rendersViews`, `NAME-pack.png`, Giant Form 0 against 1; three kept under
`research_notes/Real clouds against Afterglow/views/giant-form-stage1/`):
- **Better:** the giant now stands as one solid tower reaching high (`giants-ground`, `giants-y400-fog0`), where at 0
  it was scattered foam with a lone head floating above.
- **Not yet right:**
  1. **A triangle, not a stem.** The silhouette is a near-perfect triangle with straight sloping sides. Traced and
     fixed 2026-12-03, see "The triangle" below.
  2. **Vertical comb streaks** on the giants' heads in the keeper-seeded weather views (`weather-5-building`,
     `weather-8-unsettled`), not there at 0. Traced and fixed 2026-12-04, see "The comb" below (not the filter weights
     guessed here).
  3. **Close up** (`giant-side-fog0`) the wall is still dappled with small dark bumps. Not the wear: a temporary
     build with no wear at all on giants (2026-12-04, `rendersViews` on llvmpipe, `giant-side-fog0` and
     `giant-near-base-fog0`) looked nearly the same. Traced 2026-12-04, see "The dapples" below: the outer part of a
     giant facing puffs or clear sky is drawn as half a puff, as its tower amount is blended down there. Fixed
     2026-12-04 (the giant's shapes follow its share of the cloud; see "The dapples" and "The straight walls"). Real Cb flanks seen close are cauliflower-like
     (turrets): what is left of the relief, and the straight walls the fix uncovered (traced: folds of the giant's
     own vertical wall, not a seam in the reads), are for stage 2 and the turrets to judge.
- **Next:** stage 2 and calming the wear (both built 2026-12-04, below). Stage 3 (wider) was tried and backed out
  (below): width needs giants drawn apart from the cell map, a design not yet written. The flanks' turrets (goal 2's
  H 0.65 on the giant's sides, which would also break up "The straight walls") are not in any stage yet.
- Not seen in the game or on a GPU. GPU cost not measured (the bumps are read less often; since "The straight walls",
  four more cluster-map reads per density read).

### The triangle (2026-12-03)

Traced with temporary probes of `cumulusBody` (the lone giant's slices at 7 heights, then the highest cloud over each
point of the anvils fixture's grid). Not the fringe's dome, as guessed:
- The lone giant's density field was already a column with a flat top at 1.1 of the tropopause, at step sizes 20, 80 and
  200 blocks alike, and drawn alone in a view (`LONE_GIANT` at the `giants-y400-fog0` camera) it stood as one.
- The triangle was in the `GIANTS` field, whose giant has ordinary towers round it. The cluster map stores the size
  weighted by the towers and `clusterAt` blends it bilinearly, so between the giant (20) and a tower (1.5) the size,
  and the top with it (`cumulusTopFrom` is in proportion), fell in a straight line over a whole cell, while the giant
  share (`smoothstep(1.5, 3, size)`) stayed near 1 and the towers' cover kept it cloudy: a giant shrunk point by point,
  whose tops make straight sloping sides. Beside empty cells the size stays 20 (the empty cells add no towers) and the
  edge comes from the towers fading, so a lone giant stands straight. Giant Form 0's dome had stopped every giant by
  0.6 of the tropopause, which hid the slope.
- **Fix** (`clusterGiantDiscs` in `lib/clouds/clusters.glsl`, copied in `clusters.slang`): with Giant Form on and the
  blended size above 1.55, the four cells round the point are fetched, and a giant's size is read as a disc of 0.7
  cells round its cell's middle (soft over 0.25 either side, warped as the read is), and outside it as the other cells
  give it (or as blended, where they have no towers). Only the size: towers and cover stay blended, so the body's shapes
  still carve the edge. A first try that took the giant's whole reading inside the disc drew a box with flat walls
  (fill 70 % against the targets' 40–50 %), so it was dropped. Everything that reads `clusterAt` follows, so the leap
  through clear air, the shelves, the light and the cloud shadows agree; the anvils read `clusterAtBlended`, as before,
  so they keep their soft edges (`anvilsFadeAtTheirEdgesAndLieFlatOnTop` failed with the discs).
- **Test:** `CloudMarchDeviceTest.giantsStandAsTowersAmongTowers` (both fields, Giant Form 1, coverage 1, Anvils 0): of
  the grid's lines whose highest cloud reaches 0.2 of the tropopause, the share reaching 0.9, along the wind and across,
  must be at least 0.6. Before: `GIANTS` 0.50 / 0.36 (fails), `LONE_GIANT` 0.69 / 0.77. After: 0.68 / 0.65 and
  0.69 / 0.77. `giantsFillTheirTowerToTheTropopause` now measures against Giant Form 0's footprint (the blended one the
  targets were set on), since the footprint mode reads `clusterAt` too.
- **Seen on a software Vulkan device only** (`rendersViews`, llvmpipe): `giants-y400-fog0` and `giants-ground` show a
  tower with rounded shoulders where they showed a triangle; `weather-5-building` is unchanged but for the giants (its
  comb streaks, item 2, remain). Kept: `research_notes/Real clouds against Afterglow/views/giant-form-stage1/
giants-y400-fog0-triangle-above-discs-below.png`. Not seen in the game or on a GPU. GPU cost not measured: four texel reads where a
  point is near a giant.
- **GLSL against Slang:** with the discs, `half-high-giants-thin-day` had one history texel 0.108 % off (allowed:
  0.1 %), red only: one half-float step in one raw texel at frames 1 and 3, which the history carried until the value
  fell below 0.125, where the same gap is two steps. Rounding the discs' output to 1/256 changed nothing, so the cause
  lay downstream: stage 1's Giant Form sums (the cover's addition, the stem, the storm shapes' weighted sum), which
  the two builds fused differently and the discs moved onto a drawn texel. They are now `precise` on both sides
  (`CUMULUS_PRECISE`, as the warp and `q`), and every frame of that case is the same to the bit (Mesa 25.2.8).
- Stage 3 (wider) could now be the disc's radius instead of the keeper's half shares, with the four reads it already
  makes (up to about a cell). Not decided; noted for that stage.

### The comb (2026-12-04)

Traced with a temporary finer mode of the anvils fixture (5 blocks a step; a pixel at the views' distance is about
10) and a probe of `cumulusBody`'s terms. A vertical slice through a giant's head in the `GIANTS` field showed lines one
step wide and the full height of the head. At those columns only the local top differed from the neighbours': 2,797
blocks against the anvil's cap of 2,862 either side, so h and the threshold rose there (0.495 to 0.504 near the head)
and the density fell (0.19 to 0.06).
- **Cause:** `cumulusTopVary`, the noise texture's green channel at 1,500 blocks a tile, scales every top by up to
  ±15 % "so neighbouring clouds don't share one ceiling". The channel's finest octave is texel-sized (about 6 blocks,
  `tools/cloud-noise/make_cloud_noise.py`). On a puff or an ordinary tower that is a block or two; on a giant's
  3,000 blocks it is tens, changing every 6 blocks across: a comb. It was there before Giant Form, but the old dome
  stopped the giants by 0.6 of the tropopause, below where it shows; the filled stem reaches it.
- **Fix** (`cumulusTopFrom`, both sides): with Giant Form on, the noise is mixed out by the giant's share (`vary` →
  0.5, `precise`). A giant's head is flat under the tropopause anyway (Anvils caps it at 1.06 of it), and its body's
  shapes give the head its relief. Every reader of the top follows (the body, the leap, the shelves' heights, the light
  by height). Puffs and ordinary towers keep the noise; the anvils' own top read was already at 0.5.
- **Test:** `CloudMarchDeviceTest.giantHeadsAreNotCombed` (fixture mode 10, the density on the finer grid; `GIANTS`,
  Giant Form 1, Anvils 1, 40 rows from 0.75 to 1 of the tropopause): for each column the mean over the rows of how far
  it stands from its two neighbours' average; at most 0.04. Before 0.071 (fails), after 0.024.
- **Seen on a software Vulkan device only** (`rendersViews`, llvmpipe): `weather-5-building` and `weather-8-unsettled`
  show rounded heads where they showed teeth (kept: `research_notes/Real clouds against Afterglow/views/giant-form-stage1/
  weather-5-building-comb-above-calm-top-below.png`); `giants-y400-fog0` a tower without streaks. Not seen in the game or on a
  GPU. No GPU cost (no new reads).

### The dapples (2026-12-04)

Traced with temporary builds of the GLSL side (each one change, `rendersViews` on llvmpipe, Mesa 25.2.8, `giant-side-fog0`,
judged from `NAME-pack.png`), measured by the band energy of the picture's brightness over the wall (rows 20–220,
columns 60–580: the rms of a 1.5-pixel blur minus an 8-pixel blur, and the share of pixels more than 25 levels darker
than their surroundings). Today: 21.1 and 13.5 %. A pixel there is about 3 blocks; the dapples are 10–20 pixels, so
30–60 blocks: the puffs' billows (80) and the bumps (40 and less), not the giant's shapes (mass 1,280, lobes 640,
columns 320).

- **They are shade, not holes.** With the light toward the sun left out (tau 0): 0.2 and 0 %. No single light term
  makes them: without the far reads and deep shade 20.5; with only the first three near reads (to 20 blocks) 16.0; with
  only the later ones 20.0; without powder 20.9; light reads without detail 23.1. They are the relief of the wall's
  surface as the sun's side lights it, with the recesses lit by the sky alone.
- **Not llvmpipe's 8-bit filtering.** Reading the noise volume filtered by hand in float (eight `texelFetch`, as
  `cumulusFieldNoise` does for the field) left the picture almost unchanged (mean difference 0.7 of 255) and the
  measure at 21.1.
- **Not the giant's own small shapes.** A storm tower without billows (20.8), without columns and billows (20.9),
  without its bumps (21.2): hardly any change. Mass alone: 16.4.
- **Two thirds of that wall is only half a giant.** A temporary picture coloured by the giant share the view's reads
  saw (`giant` in `cumulusBody`; red for 1, blue for 0, read off the tone-mapped picture, so approximate) put 67 % of the
  wall at 0.35–0.65, 20 % at 0.65–0.85 and 12 % above. The dapples are strongest at the half shares (21.0 against 15.4
  above 0.85).
- **Cause:** `giant = towers · smoothstep(1.5, 3, size)`, and `towers` is the cluster map's tower amount blended
  bilinearly and put through `smoothstep(0.1, 0.55, …)` (`clusterRead`). Beside a cell of puffs or clear sky (about two
  thirds of the `GIANTS` field's cells) it falls from 1 to 0 between about 0.45 and 0.9 cells from the giant's middle. The discs
  (above) give the size there, but not the towers, so the giant's outer part keeps its full height and cover with
  only part of its form: there `base = mix(billows, body, towers)` lets the puffs' billows in at weight 1 − towers, and
  the body is only `giant` of the storm's shapes, the rest a tower's columns and billows. The cloud's edge, where the
  wall's surface lies, is where towers and cover fade, so the skin we see is always in that zone. The large shapes
  change slowly there and the billows fast, so the billows set where the surface lies, and the light makes their relief
  into dapples.
- **Shown by:** the billows kept out of a giant's base (`giant > 0` → the body alone), 17.3 and 8.2 %; the storm's shapes
  at 3 × giant (capped at 1), 20.1; the bumps at 3 × form, 21.4; all three, 13.9 and 5.1 %; that and no wear, 12.2 and
  3.7 %; that, mass only and no bumps, 8.7 and 1.8 %. With the three, the wall is the giant's lobes and columns, with
  large shaded recesses between them, not 50-block puffs (kept:
  `research_notes/Real clouds against Afterglow/views/giant-form-stage1/giant-side-fog0-dapples-above-giant-shapes-on-skin-below.png`;
  the share and the flat light in `giant-side-fog0-giant-share-above-flat-light-below.png`).
- **The wear** is a small part (no wear at all: 19.3), as the earlier trial found.
- Only the GLSL side was changed in these trials, and only this view was measured.
- **Fix** (`cumulusBody`, both sides): with Giant Form on, which shapes draw a giant follows its size alone, the share
  `smoothstep(1.5, 3, size)` that the discs give over the whole disc: the base's share of the body (`skin`, was
  `towers`), the storm's shapes' share (`giantShapes`, was `giant`), the bumps' calming (`formShapes`, was `form`) and
  the wear's, each the larger of the old weight and that share. The towers and the cover stay blended, so the edge lies
  where they put it (reading the towers as a disc too would widen the cover to the disc's edge: the box tried for the
  triangle). Not the tower amount as a disc, for that reason. Only under `if (agGiantForm > 0.0)`: at Giant Form 0 the
  shares are the old ones. Checked once against the code before (Slang, the anvils fixture, the lone giant and
  `GIANTS`, Anvils 0 and 1, 17 heights, 8.9 million densities): the same to the bit; temporary test, not kept.
- **Test:** `CloudMarchDeviceTest.giantSkinsAreNotPuffs` (Slang, anvils fixture, level slices 10 blocks a texel at 0.2
  and 0.5 of the tropopause, Giant Form 1, coverage 1, Anvils 0; the lone giant and the `GIANTS` field's, within 0.9
  cells of its middle): how deep the shapes narrower than 100 blocks carve the outline (the cloud the slice gains or
  loses when it is opened and closed by a disc of radius 5 texels, against the outline's length), at most 0.65 texels.
  Before: 0.79 and 0.75 on the lone giant (`GIANTS`, whose giant has towers on some sides, 0.50 and 0.38): fails.
  After: 0.44, 0.53, 0.35, 0.29. The limit was set after seeing both. Giving the whole slice the giant's form changed
  nothing more, so the size's share already covers the giant's skin; most of what is left is the wear (none at all:
  0.35, 0.35, 0.37, 0.20), whose calming is a step of its own (Next, above). The bumps' and the wear's shares took the
  lone giant at 0.5 from 0.56 to 0.53. `BuiltinPackTest.giantFormIsAStormTowerOnlyWhereItIsOn` pins the guard.
- **Checks:** the whole `./gradlew check --continue` passes on llvmpipe (Mesa 25.2.8) with `spirv-val` (core 912 tests,
  3 skipped; `CloudMarchDeviceTest` 56, 1 skipped: `rendersViews`; every march case GLSL against Slang).
- **Seen on a software Vulkan device only** (`rendersViews`, llvmpipe, `NAME-pack.png`): on `giant-side-fog0` the
  measure above went from 21.1 and 13.5 % to 13.6 and 4.9 %: the wall is the giant's lobes and columns with large
  shaded recesses, not 50-block puffs (kept: `giant-side-fog0-dapples-above-skin-by-size-below.png`). The fix uncovers
  straight vertical walls and a sharp vertical crease low on the giant, which the puffs' billows had hidden: most
  likely its lowest eighth, where the large shapes are read at the shelf's height so the body comes straight down to
  its base (traced since: next section). `weather-5-building` (kept: `weather-5-building-dapples-above-skin-by-size-below.png`),
  `weather-8-unsettled`, `giants-y400-fog0`, `giants-ground-fog0` and `giant-near-base-fog0` change little. Not seen in
  the game or on a GPU. No GPU cost measured; where a giant's skin had no towers it now reads the column, mass and
  lobes (three more reads there).

### The straight walls (2026-12-04)

Traced on llvmpipe (Mesa 25.2.8) after the fix above uncovered them: the Slang anvils fixture (mode 7: the share at a
level slice) and `rendersViews` on `giant-side-fog0`, with temporary builds of the GLSL side that coloured the cloud by
what the reads saw (not kept).

- **The share jumped.** `smoothstep(1.5, 3, size)` jumped from 0 to 1 over the ground in two places: where
  `clusterGiantDiscs` falls back to the blended read (no other cell with towers round it), and at `clusterRead`'s gate
  (`now.b > 1.55 · now.r`), outside which the size is the blended read's. In the `GIANTS` field that line crossed tower
  and puff cloud beside the giant, so cloud there was drawn with the storm's shapes on one side of it and a tower's on
  the other: 2,563 steps over 0.1 between neighbouring 10-block points in cloud, at 0.01–0.11 of the tropopause.
- **Fix:** the share is no longer read off the size. `cumulusGiantShapes` (both sides) is the giants' part of the cloud
  the four cells round the point give it there: each cell's cover weighted as the cluster read's filter weights it,
  times its tower amount and its size's share, divided by the four cells' cover (at least 0.1, so the share fades with
  the cloud where there is too little to form any). It uses the read's weights alone, so it cannot jump. A cell counts
  only up to its own top (its tower amount, size and top scale as `cumulusTopFrom` gives them, without the top's noise),
  fading over its top fifth. So above the towers and puffs round a giant, its share is 1, and below their tops the
  share is blended with theirs. 1 out to an edge facing clear sky, as the size share was. Without the height, the share
  stayed near a half wherever a giant's cells met its neighbours'. That put the puffs' billows back into the wall: the
  dapples measure 20.4, against 21.1 before any fix. With it, 14.3 (the size share gave 13.6).
- **Test:** `CloudMarchDeviceTest.giantShapesChangeSmoothlyThroughTheCloud` (the lone giant and `GIANTS`, the share at
  0.2 of the tropopause, cloud anywhere from 0.01 to 1.01 of it): no step over 0.1 where either point has cloud, and the
  share above 0.9 in the giant's middle. The old share fails it (2,563 steps in `GIANTS`); the new one has none, with
  the largest step 0.098 in `GIANTS`, close to the limit. `giantSkinsAreNotPuffs` still passes (0.44, 0.53, 0.35, 0.29).
  Giant Form 0 left bit for bit (Slang, the anvils fixture, against the densities saved before; checked once, not kept).
- **What is left is the giant's own form, not a seam.** The view coloured by the cluster read (size, the top it gives,
  tower amount, the disc and which giant's disc) shows one giant's disc across the whole wall, with size and top
  changing smoothly over it. The two straight vertical edges (about a third and two thirds of the way across) and the
  crease in the middle are depth steps. The size and top jump across them because a different part of the cloud lies
  in front there (kept: `giant-side-fog0-size-and-top-above-picture-below.png`, size in red, top in green). They are folds
  of a wall that runs straight up: with Giant Form, a giant's large shapes and calmed bumps leave its sides almost
  ruled vertical lines, so wherever one part of the wall stands in front of another, the join is a straight vertical
  line. That is stage 2's question (a storm tower's sides bulge with towers of their own), not a defect in the reads.
- **Seen on a software Vulkan device only** (`rendersViews`, llvmpipe, `NAME-pack.png`; kept:
  `giant-side-fog0-before-size-share-ownership-ownership-to-tops.png`, top to bottom: before the dapples' fix, the
  size share, the share without the height, with it): the wall as with the size share, the same edges.
  `weather-5-building` and `giants-y400-fog0` change little. Not seen in the game or on a GPU. GPU cost not measured:
  four more texel reads of the cluster map in every Cumulus density read at High and Ultra with Giant Form on (the
  march's and the light's), giant or not.

### Stage 2, the head (2026-12-04)

Built as designed, with one departure: **the head's edge is GIANT_HEAD_SPREAD (2) times the flanks' spread, not twice
the top's.** The towers' rule makes every edge firmer toward the top (×0.6 from 0.3 to 0.8 of the local top), so
doubling the firmed spread left the head barely softer than the stem: 1.13 and 1.40 times on the test below. The head
mixes from the firmed spread to twice the unfirmed one.

- `cumulusBody` (both sides): `head = formShapes · smoothstep(GIANT_HEAD_FROM, 0.95, height / tropopause)`
  (`GIANT_HEAD_FROM` 0.75; see "What real storm towers look like"); `spread = mix(spread, 2·flank, head)`; the bumps'
  reach × (1 − head); and where `cumulusAnvilAmount` is above 0 (its band, 0.9–1.0 of the tropopause, downwind of a
  giant that reaches it), the merge's fibres are laid across the head with fray `formShapes · amount · fibreFade`
  (capillatus). Under `#ifdef CUMULUS_ANVILS` (High and Ultra) and `formShapes > 0`, so Giant Form 0 is not touched.
  Not checked bit for bit this time; the guard is the same kind as stage 1's.
- **Test:** `CloudMarchDeviceTest.giantHeadsAreSoftAboveTheFreezingHeight` (Slang, anvils fixture, Giant Form 1,
  coverage 1, Anvils 0; the lone giant and `GIANTS`, within 0.9 cells of the giant's middle): how soft the edge is (the
  points with density 0.05–0.95 against the outline's length) at 0.9 of the tropopause, at least 1.5 times the same
  giant's at 0.5. Without the head (its guard switched off, temporary): 0.83 and 1.20 times, fails. With it: 5.81 →
  9.46 and 5.46 → 10.60 (1.63, 1.94). The capillatus part has no device test of its own: the fixture cannot switch it
  off without also changing the anvil or the cap. It runs in the march cases with anvils (`anvils-high`,
  `anvils-thunder`), GLSL against Slang. `BuiltinPackTest.giantFormIsAStormTowerOnlyWhereItIsOn` pins the guards.
- **Checks:** the whole `./gradlew check --continue` passes on llvmpipe (Mesa 25.2.8) with `spirv-val` (995 tests, 4
  skipped, none failed; every march case GLSL against Slang).
- **Seen on a software Vulkan device only** (`rendersViews`, llvmpipe, `NAME-pack.png`, against a temporary build
  without the head): a new kept view, `giant-head-fog0`, looks up at the `GIANTS` giant from the ground. Its top is a
  little softer and hazier at the edge (kept: `giant-head-fog0-no-head-above-head-below.png` and the close crop
  `giant-head-fog0-head-close-no-head-left-head-right.png`). The difference is subtle: on that giant the part above
  0.75 of the tropopause is a narrow tip, and the field's own puffs hang in front of it. `giants-ground-fog0` and
  `giants-y400-fog0` change in under 1 % of pixels (the head is above their frames), `weather-5-building`,
  `thunder-giants` and `giant-side-fog0` not at all (no giant head in them reaches 0.75). No fibres were seen on any
  head: no view shows a head inside its anvil's band. Not seen in the game or on a GPU. GPU cost not measured (in the
  anvil's band, three more cluster-map reads per read of a giant's head).

### Calming the wear (2026-12-04)

The wear tears every edge into scraps of half and a quarter of a billow (40 and 20 blocks at Cumulus Size 1). On a
giant it was 0.35 of a puff's at every height, so its flanks were torn like a puff's while a storm tower's are crisp
(see "What real storm towers look like").

- **Change** (`cumulusBody`, both sides): with Giant Form on, the wear is scaled by
  `mix(1, GIANT_WEAR / 0.35, formShapes · smoothstep(0.04, 0.1, h))`, so a giant's flanks have `GIANT_WEAR` (0.12) of
  a puff's: the factor the bumps of those sizes already have (size^0.65 below the columns). The lowest twentieth of
  the giant (h is its local height) keeps the old wear, for the ragged base. Under `if (formShapes > 0.0)`, so Giant
  Form 0 is not touched (not checked bit for bit).
- **Test:** `CloudMarchDeviceTest.giantFlanksAreCrisp` (giantSkinsAreNotPuffs's slices, 0.2 and 0.5 of the
  tropopause): the small shapes carve the outline at most 0.45 texels deep on the lone giant and 0.3 on `GIANTS`.
  Without the calming (its guard switched off, temporary) 0.532 and 0.350: fails. With it 0.423 and 0.266. Most of what
  is left is not the wear (none at all gave about 0.35 on the lone giant).
- **Not tested: the base.** A test that the base keeps its wear passed against a mutant calming the base too (relief
  0.551 → 0.513): a level slice there sees the base filling in, not the wear. The base exemption follows the WMO
  description; nothing shows it does anything visible.
- **The fill test moved:** with fewer scraps torn off, the lone giant's fill at 0.5 of the tropopause is 40.7 % (was
  39.3 %), just over the design's 30–40 %. Lowering `GIANT_STEM_COVER` to 0.085 to compensate gave 40.0 % but moved
  the flanks' relief to 0.549 (the edge moved onto other noise: the relief measure is sensitive to such shifts), so
  the cover stays 0.09 and the band at 0.5 is widened to 30–42 % (`giantsFillTheirTowerToTheTropopause`).
- **Checks:** the whole `./gradlew check --continue` passes on llvmpipe (Mesa 25.2.8) with `spirv-val` (996 tests, 4 skipped, 0 failed; every
  march case GLSL against Slang).
- **Seen on a software Vulkan device only** (`rendersViews`, llvmpipe, `NAME-pack.png`, against a temporary build
  without the calming): `giant-side-fog0`'s wall slightly smoother and brighter (mean 131.4 → 137.2; the dapple measure
  14.3 → 13.6), the same folds (kept: `giant-side-fog0-wear-above-calmed-below.png`). `giant-near-base-fog0`,
  `weather-5-building` and `giants-y400-fog0` change little. Seen in both builds, not traced: fine wavy horizontal
  stripes and pixel noise on the giant's wall behind the puffs in `giant-near-base-fog0` (kept:
  `giant-near-base-fog0-wall-stripes-close.png`). Not seen in the game or on a GPU. No GPU cost (no new reads).


### Stage 3, wider (2026-12-04)

**Real widths.** The simplest thunderstorm has "a nearly vertical stem of diameter roughly equal to its depth", of
order 10–15 km ([Stull, Practical Meteorology ch. 14](https://geo.libretexts.org/Bookshelves/Meteorology_and_Climate_Science/Practical_Meteorology_(Stull)/14%3A_Thunderstorm_Fundamentals/14.00%3A_Section_1-)).
The updraught inside it is much narrower, about 0.5–2.5 km at 3–8 km up, rarely over 4 km
([Britannica, Types of thunderstorms](https://www.britannica.com/science/thunderstorm/Types-of-thunderstorms)).
Supercells reach up to 50 km at the base ([MeteoSwiss](https://www.meteoswiss.admin.ch/weather/weather-and-climate-from-a-to-z/supercells.html)).
Afterglow's giants are about 2,700 blocks deep (the tropopause), so a real stem would be about 2,700 blocks across.
The cloud is drawn, not the updraught, so the target is the stem: width about equal to depth.

**Plan, as first tried** (backed out, see the end of this section).
- Where: the keeper, not the reader. Its readers (`clusterRead` and its discs, the giant shapes, the shelves, the
  anvils, `cumulusMassToSun`, cloud shadows) see the 2x2 cells round a point. A wider disc read there could not pass
  about one cell without cutting off at that neighbourhood's edge. Spreading in the map moves all of them together,
  at 9 reads per cell once a frame (4,096 cells). The ground map reads no clusters, so it is untouched; the note's
  earlier list was wrong there.
- How: `shadowcomp3` now writes each cell to `cloud_cluster_own_img`. A new program, `shadowcomp4` (after the barrier,
  so no cell reads a neighbour mid-write), writes `cloud_cluster_now_img` with `clusterLent`. Each giant
  (`smoothstep(1.5, 3, size)`, × Giant Form) lends its four side neighbours a share of 0.5 (`CLUSTER_GIANT_LEND`) and
  its four corners 0.25. A cell takes the larger of its own towers and cover and the lent ones. It takes the giant's
  size (weighted by the towers) and top where the lent share outweighs its own. Read bilinearly, a lone giant's
  towers and cover are then its own cell's at exactly twice the scale (the tent `1 − |x|/2` in place of `1 − |x|`
  each way). The width doubles and the shape stays the same, so the stage 1 fill targets, measured against the
  giant's own footprint, still hold. A tower beside a giant keeps its towers but takes up to half the giant's
  size, as a shoulder (flanking towers feeding a storm); not looked at yet.
- Giant Form 0 returns the cell as the keeper left it (an early return), so the map is as before bit for bit.
- GLSL only: the march's Slang reads the map, so it needs no change. In the tests, synthetic fields are uploaded as
  the keeper's own image and the pack's `shadowcomp4` runs on them (`CloudCases.Run.lend`). It runs once after
  upload, each frame after the keeper, and before every fixture read with that read's Giant Form. Both builds read
  what it writes.

**What was tried, and what it showed (2026-12-04; seen on a software Vulkan device only, llvmpipe, `rendersViews`,
pack look; device tests on llvmpipe).** Status: not converged; nothing of stage 3 is fit to keep as it stands.
1. *Lend 0.5 (towers and cover), giant's size to the lent cells.* A lone giant was 2,934 / 2,736 blocks across at
   0.05 / 0.5 of the tropopause (was 1,332 / 472), and its fill against its own footprint stayed in the targets (0.44 /
   0.38 / 0.30). But the walls were large flat facets with straight folds (the footprint is bilinear between cells,
   exactly the one-cell shape at twice the scale, and the body's large shapes are tuned to one cell). Two giants two
   cells apart merged into one wall. The views' cameras now stood at the wall, where the old ring stripes show.
   Pictures: `weather-5-building-stage2-above-wide-lend-0.5-below.png`,
   `giants-y400-fog0-stage2-above-wide-lend-0.5-below.png`.
2. *Lend 0.3, bilinear.* The edge then lies on the outer cell's shallow slope (0.3 a cell), which the noise tears
   about three times as deep: `giantFlanksAreCrisp` 0.543 (limit 0.45).
3. *Lend as a marker, round edge in the reader* (`clusterGiantDiscs`: the giants among the nine cells round the
   nearest one, towers and cover `1 − smoothstep(from, to, d)` from the giant's middle). Steep (0.55–1.35 cells): a
   solid cylinder, fill 0.79 of the footprint, relief 0.11. Gentle (0.2–1.45): fill 0.70, relief 0.26 on the lone
   giant, 0.45 on `GIANTS`; width 2,400 blocks (0.89 of the tropopause). The bilinear one-cell giant was fill 0.44,
   relief 0.42: crisp flanks and a carved body pull against each other through the edge's slope. In the views:
   rounder banks in `weather-8-unsettled`, but a straight vertical cut down one bank of `weather-5-building` (not
   traced; letting a giant absorb the towers beside it did not remove it), and in `giants-ground-fog0` a flat-topped
   block with no shape at the new size. Pictures: `weather-5-building-stage2-above-round-edge-below.png`,
   `giants-ground-fog0-stage2-above-round-edge-below.png`.
4. Along the way: shelves chosen per cell break up over a giant spread across cells (fixed by a hash of the giant's
   size under Giant Form, `cumulusShelfSeed`); the anvil's reach has to grow with the width (`CUMULUS_ANVIL_WIDE`);
   `cumulusGiantShapes` must count a lent cell as a whole giant or the rim draws puffs again; the slice tests measure
   within a fixed 0.9 cells and must scale with the giant; and `giantShapesChangeSmoothlyThroughTheCloud` finds steps
   (0.167) where the share is divided by its 0.1 floor.

**Why it does not converge.** A giant is drawn from the 64×64 cluster map, 1,280 blocks a cell. Widened there, it is
interpolated in straight lines between cells (facets, folds, merging); widened in the reader, it needs reads beyond
the four cells round the point (gate, cuts). And its large shapes, which should carve a 3 km tower into lobes, are
sized for a one-cell giant. A design that could work: giants kept apart from the cells, as a short list of round
discs (middle, radius, size, top) the keeper writes, read analytically, with the large shapes scaled to the disc's
radius. That is a stage of its own and needs deciding.

**Backed out (2026-12-04).** The code is back to stages 1 and 2 (commit `d29d9e2`): no `shadowcomp4`, no lent shares,
no round edge, no shelf seed, no wider anvil reach, and the tests as they were. Giants stay one cell wide, about
1 : 2.2. This section, the pictures and the two work-in-progress commits (`60c746f`, `9044121`) stay as the record.
Width needs a design of its own (giants as discs apart from the cell map, above) before it is tried again.
