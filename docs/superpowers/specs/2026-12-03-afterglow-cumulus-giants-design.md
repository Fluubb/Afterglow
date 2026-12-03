# Afterglow Default: giants as coherent storm towers (report C3)

Date: 2026-12-03. Base: branch `ccr-b301cef7-t5m5hi` at `5c1ae94`. Style: Cumulus only (`CLOUDS 4`), High and Ultra
(the giants). Parents: `2026-12-02-afterglow-cumulus-realism-design.md` (its goals, anti-goals and constraints stand),
`2026-11-13-afterglow-cumulus-giants-design.md`. Evidence: `reports/Real clouds against Afterglow.md`, C3 and its
"Sizing and fluffiness check" (measurements on llvmpipe, temporary test, not kept).

Status: design only. Nothing here is built, and nothing has been seen in the game or on a GPU.

## What real storm towers look like

- A thunderstorm cell is "of order 10 km in diameter and 10 km thickness", with "a nearly vertical stem of diameter
  roughly equal to its depth" ([Stull, Practical Meteorology ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)).
- Cloud outlines are fractal. The perimeter–area dimension is D ≈ 1.35 for cumulus and D ≈ 1.18 for cumulonimbus,
  which are smoother ([NPG 31, 497, 2024](https://npg.copernicus.org/articles/31/497/2024/)). For a level set of a
  noise sum, D maps to an amplitude law of amplitude ∝ size^H with H = 2 − D, so H ≈ 0.65 for cumulus and 0.82 for Cb.
- Congestus heads are domes made of domes, at three or more scales (WMO atlas photo 4766). Above the freezing level
  the top glaciates: calvus is "a whitish mass without sharp outlines", and capillatus is fibrous, often an anvil
  ([WMO, Cb remarks](https://cloudatlas.wmo.int/en/explanatory-remarks-and-special-clouds-cumulonimbus.html)).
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
To be decided after stage 1 is seen in `NAME-pack.png` pictures.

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
