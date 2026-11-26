# Cumulus: massive bodies and wisps - progress and open gates

Plan: `2026-11-26-afterglow-cumulus-massive-wisps.md` (values changed during execution are recorded there).

## Done

| Task | What | Commit |
|---|---|---|
| 1 | `WISPS` option (0-2, mood) as `agWisps` in the cloud frame | 4510f5a |
| 2 | Massive bodies, finer grain, taller layer; warp `/4096` x60 | 9c7a6fd, 572b665 |
| 3 | Wisps (fray + lone wisps) in GLSL and Slang; upwind sign fix | d2bdae7, 520e75f, 91bfaf9 |
| 4 | Cumulus in the offline preview; lone wisps tuned | 80ca517 |
| 5 | This file, `CLAUDE.md` | - |

Values: body 144, grain 80 (x Cumulus Size); puffs 56 x Cloud Thickness; towers 190 x Tower Height; lone-wisp mask
`/(48 body)`, amount 0.1.

## Verified, and how

- Run on llvmpipe in a test: `CloudMarchDeviceTest` GLSL vs Slang, 28 cases (4 with wisps), bit-exact within
  `DriverTolerance`. Density fixtures: Wisps 2 = Wisps 0 at `stepSize >= grain`; Wisps 0 = the massive-only copy; the
  upwind sign pinned. `BuiltinPackTest` string pins. Full `./gradlew check` passes.
- Mutations (Slang only, each reverted) that failed the device test: body 144 -> 140 (17 of 23 cases); fibre stretch
  `0.3333 -> 0.5` (16 of 20); lone mask edge `0.62 -> 0.60` (12 of 20); anvil term without `thunderStrength` (6 of 20).
  The three wisp mutations were not rerun after the upwind fix, which does not touch those lines.
- Warp: planned `/3072` x45 left one rawd texel 0.15 % apart between the copies on llvmpipe; `/4096` x60 is the
  power-of-two divide and matches. The cause of the difference is likely a rounding difference, not identified.
- Seen in the offline preview (2D-noise path only, not the 3D volume the game reads): bodies bigger and longer, heads
  round, lone wisps sparse and faint after tuning (from `/(6 body)` and 0.35, which filled the sky with opaque puffs),
  fray and downwind trail subtle (clear only at Wisps 2), rain and thunder show a near-uniform dark deck toward the
  horizon before and after. Montage: `assets/2026-11-26-cumulus-wisps-preview.png` (rows before / Wisps 0 / 1 / 2 at
  Distance 4000 then 8000; columns noon, noon 40 deg up, rain, thunder, dawn). It is cropped to the sky (top rows of
  each render).
- NOT seen in the game, NOT on a GPU, GPU time NOT measured.

## Open gates for the user

1. **In-game look with the 3D volume** (`.superpowers/sdd/cl.sh`; screenshot props
   `screenshotOptions="CLOUDS=4,WISPS=2"`, `screenshotPitch=-20`). The wisps look subtle in the preview; the in-game
   look decides whether the fray amount (1.2) and the weights need raising. Lone-wisp density was tuned by eye on one
   view.
2. **Cost <= 1.0 ms at 1080p** (`clm.sh`). The risk: the taller layer (+27 % puff depth, +27 % towers) and up to two
   extra reads per edge step. Fallbacks if over: wisps from High quality only (`CLOUD_QUALITY >= 3`; a specialisation
   constant exists), or tower height 170.

## Open item (pre-existing, not changed)

Wind Direction's label and comment ("Where the wind carries Afterglow's clouds", 0 = East, `lang/en_us.lang`) disagree
with the shaders: Cumulus drifts the opposite way (toward the west at 0), so the option names where the wind blows
from. Blocky reads the wind the same way (`(worldPos.xz + cloudWind()) / BLOCKY_CELL` in `lib/clouds/blocky.glsl`), so
it drifts the same way as Cumulus: the label is wrong for both, or the sign of `cloudWind()` is. Decide which to fix.
