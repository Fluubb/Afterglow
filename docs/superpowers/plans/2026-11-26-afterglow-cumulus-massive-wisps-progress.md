# Cumulus: massive bodies and wisps - progress and open gates

Plan: `2026-11-26-afterglow-cumulus-massive-wisps.md` (values changed during execution are recorded there).

**Merged in part (2026-11-27).** This records the Wisps branch as built on the Cumulus from before the giants. Only
the wisps were ported onto the giants (`CLAUDE.md`, "Cumulus wisps"): the Wisps option, the fray, the lone wisps and
the light's density without them, at Giants' scale. The massive bodies, finer grain, deeper puffs, taller towers and
wider warp below were not taken, nor the preview tool's variants; the montage shows that branch, not main.

## Done

| Task | What | Commit |
|---|---|---|
| 1 | `WISPS` option (0-2, mood) as `agWisps` in the cloud frame | 4510f5a |
| 2 | Massive bodies, finer grain, taller layer; warp `/4096` x60 | 9c7a6fd, 572b665 |
| 3 | Wisps (fray + lone wisps) in GLSL and Slang; upwind sign fix | d2bdae7, 520e75f, 91bfaf9 |
| 4 | Cumulus in the offline preview; lone wisps tuned | 80ca517 |
| 5 | This file, `CLAUDE.md` | 75d3f3d |
| Final review | Fray moves the edge; lone wisps skip the wear; light reads without wisps; tuned; tolerance 0.5 % | (this wave) |

Values: body 144, grain 80 (x Cumulus Size); puffs 56 x Cloud Thickness; towers 190 x Tower Height; fray reach 0.15
(read where `|base - threshold| < spread + 0.075 wisps fade`), floor 0 (`fray = wisps fade where`); fibre at the grain;
wisps fade from 0.25 to 0.5 grain; lone-wisp mask `/(48 body)`, amount 0.05.

## Changed after the final review

The review found the wisps near-invisible at Wisps 1: the fray changed the density only below 0.6 and after the
smoothstep (so it stepped at that contour), the wear then ate lone wisps, light reads at High saw the wisps, and the
fibres faded by 10-20 blocks. Now (both copies): the fray shifts `base` before the smoothstep, gated by its own reach
(continuous); lone wisps return before the wear; `cumulusShape(..., wisps)` with `cumulusDensity` (Wisps x detail) and
`cumulusLightDensity` (0) for the reads toward the sun (`CLOUD_LIGHT_DENSITY` in march.glsl); fibreFade on
`stepSize / grain`; `vary` read once (`cumulusTopVary`/`cumulusTopFrom`).

Tuning by eye on the offline montage (2D-noise path), after the ruled first build (reach 0.5, floor 0.25, fibre at
half the grain's frequency, lone 0.1) filled the sky with smeared bright sheets (Wisps 2: sky-wide haze):

| Try | Reach | Floor | Lone | Fibre | Seen |
|---|---|---|---|---|---|
| 1 | 0.25 | 0.1 | 0.1 | grain | bodies kept, horizon fine; soft smeared sheets near overhead, plainest at Wisps 2 / 40 deg up |
| 2 | 0.15 | 0.0 | 0.1 | grain | nearly the same as 1: the sheets are not the fray |
| 3 | 0.15 | 0.0 | 0.05 | grain | sheets fainter, see-through: they are the lone wisps seen close by. Kept |
| 4 | 0.25 | 0.1 | 0.05 | grain | like 3 with somewhat softer, brighter edges and a more washed dawn |

Still off (said plainly): Wisps 1 softens and frays edges and lays broad, soft, half-clear wind-drawn veils (over
about half of the 40-degree-up tile; dawn washes brighter with some contour banding; rain/thunder get bright patches
top-left), but shows no distinct strands; close-up lone wisps read as faint smooth sheets, not fibres. Wisps 2 is stronger and still clearly
cumulus. Wisps 0 is unchanged.

## Verified, and how

- Run on llvmpipe (Mesa 25.2.8) in a test: `CloudMarchDeviceTest` GLSL vs Slang, 28 cases (4 with wisps), within
  `DriverTolerance` (up to 3 texels an image within 0.5 %; was 0.1 %, widened with the user's approval after the
  fray structure put one texel of `half-medium-thunder-wisps2` 0.25 % apart; the two copies match expression for
  expression). Density fixture (Slang only): Wisps 2 = Wisps 0 at `stepSize >= grain`; Wisps 0, reads without detail
  and `cumulusLightDensity` at Wisps 2 (detail 1 and 0) = the massive-only copy, bit for bit; at Wisps 1 at least
  10 % of edge points (0.05-0.95) and of points at 0.6-0.95 move by more than 0.02, some clear air gains cloud, and
  wisps still change the cloud at reads 0.4 grain apart; on rows 0.45 blocks apart no neighbours at Wisps 1 or 2
  differ more than Wisps 0's steepest plus 0.1; the upwind sign pinned. Three of these (0.6-0.95 moved, 0.4 grain,
  light density) were shown failing on the code before the final review. `BuiltinPackTest` string pins. Full
  `./gradlew test check` passes.
- Mutations (Slang only, each reverted), final review, at the 0.1 % bound before tuning: fibre stretch
  `0.3333 -> 0.5` and fray reach `0.5 -> 0.4` each failed 17 of 28. After tuning, at the 0.5 % bound: fibre stretch
  `0.3333 -> 0.5` failed 17 of 28 (e.g. full-ultra-noon-wisps2 0.295 vs 0.198, quarter-high-noon 1.206 vs 1.015);
  fray reach `0.15 -> 0.1` failed 17 of 28 (e.g. half-medium-noon-no-mountain 1.072 vs 0.980).
- Earlier mutations (before the final review): body 144 -> 140 (17 of 23 cases); fibre stretch (16 of 20); lone
  mask edge `0.62 -> 0.60` (12 of 20); anvil term without `thunderStrength` (6 of 20).
- Warp: planned `/3072` x45 left one rawd texel 0.15 % apart between the copies on llvmpipe; `/4096` x60 is the
  power-of-two divide and matched then.
- Seen in the offline preview (2D-noise path only, not the 3D volume the game reads): see the table above. Montage:
  `assets/2026-11-26-cumulus-wisps-preview.png` (rows before / Wisps 0 / 1 / 2 at Distance 4000 then 8000; columns
  noon, noon 40 deg up, rain, thunder, dawn; before and after differ in where clouds stand, since the new scale and
  warp moved the field).
- NOT seen in the game, NOT on a GPU, GPU time NOT measured.

## Open gates for the user

1. **In-game look with the 3D volume** (`.superpowers/sdd/cl.sh`; screenshot props
   `screenshotOptions="CLOUDS=4,WISPS=2"`, `screenshotPitch=-20`). In the preview Wisps 1 frays edges but shows no
   distinct strands; the in-game look (3D volume) decides the fray reach (0.15), floor (0) and lone amount (0.05),
   all tuned by eye on one montage.
2. **Cost <= 1.0 ms at 1080p** (`clm.sh`). The risk: the taller layer (+27 % puff depth, +27 % towers) and up to two
   extra reads per edge step. Fallbacks if over: wisps from High quality only (`CLOUD_QUALITY >= 3`; a specialisation
   constant exists), or tower height 170.

## Open item (pre-existing, not changed)

Wind Direction's label and comment ("Where the wind carries Afterglow's clouds", 0 = East, `lang/en_us.lang`) disagree
with the shaders: Cumulus drifts the opposite way (toward the west at 0), so the option names where the wind blows
from. Blocky reads the wind the same way (`(worldPos.xz + cloudWind()) / BLOCKY_CELL` in `lib/clouds/blocky.glsl`), so
it drifts the same way as Cumulus: the label is wrong for both, or the sign of `cloudWind()` is. Decide which to fix.
