# Afterglow Default: dynamic weather, stage C — high streaks and the high sheet

Date: 2026-12-01. Parent: `2026-11-27-afterglow-dynamic-weather.md` (its "Stages C–F" section) and the design
`../specs/2026-11-27-afterglow-dynamic-weather-design.md` ("Cloud layers", "Light and colour").

**Goal:** thin cirrus-like streaks combed along Wind Direction and an even veil, far above every other cloud, set by the
day's type: High fluff has many streaks, Grey sheet a full veil, Overcast a veil behind its low cloud. Under a full
veil the sun's disc dims and a faint 22° halo shows. Sunsets glow more with high streaks and less under the deck.

## Decisions

- **Where.** One function, `highCloud(viewDir)` in a new `lib/weather/high.glsl` (premultiplied colour, cover), laid
  over the sky wherever the sky itself is drawn: `gbuffers_skybasic` (over the sky, sun and stars; the clouds go over
  it later in `deferred2`), the far edge's backdrop (`worldEdgeColor` in `lib/fog.glsl`) and the reflected sky
  (`lib/reflect.glsl`). Not in the Nether or the End. No Slang copy holds any of these, so the march is untouched:
  it draws over the layer and follows the light through uniforms it already reads.
- **Shape.** A flat layer 2400 blocks above the Cumulus altitude, read in 2D from `noisetex`: streaks from the shape
  and detail channels stretched along the wind (long along, thin across), the veil from the broad shape alone. Both
  drift with the wind, faster than the low clouds. Thicker toward the horizon (a longer path through the layer),
  faded at it.
- **Light.** The sun's light at the layer (it keeps it a little after sunset, so high cloud glows pink and orange
  over a set sun), forward-scattered toward the sun, plus the sky's ambient.
- **Uniforms.** `agHighCloud` (x streaks, y veil, z height above the Cumulus altitude): +1 slot (55 of 64). Each
  type's amounts are a new table (`wxStreak`, `wxVeil`), times the cloud variety, times Weather Layers, closed by the
  game's rain (`wxRainClose`). All 0 at Weather Variety off.
- **Twilight.** `agTwilight.zw` (Afterglow, Alpenglow) × (1 + (0.6·streaks − 0.4·deck)·variety): uniform-only, so the
  march follows. Exactly 1 at Variety off.
- **The sky's grey stand-in** (`wxSkyGrey`, from the last round) comes down where the veil now draws the grey: Grey
  sheet 0.45 → 0.2, High fluff 0.15 → 0. Overcast's stays until stage D's deck.
- **Option.** `WEATHER_LAYERS` (0 off, 1 on; mood), on the Weather screen.

## Tasks

1. `lib/weather/high.glsl`, the three places it is laid in; `noisetex` declared once whoever includes it first.
2. The table, `agHighCloud`, the twilight scale, the option; tests first (`WeatherPlanTest`: amounts by type, 0 at
   Variety off and Layers off, rain closes them, slot count; the pinned bits still hold).
3. Tune in the offline preview (`tools/cloud-preview`, which includes the pack's sky): noon, low sun, each type.
4. `./gradlew :core:test`, the device tests on llvmpipe; notes in CLAUDE.md, the parent plan's Progress, CHANGELOG.

Gate from the parent plan: frame time against the commit before (≤ 0.2 ms). Not measurable here (no GPU); left open.

## Progress

(Append per task: commit, what was verified and how.)

### 2026-12-01: built

- Changed from the decisions above: the far edge's backdrop (`worldEdgeColor`) is left out. It is read by nearly
  every program through the fog, which would have put `noisetex` and its reads in all of them, and the edge lies within
  a few degrees of the horizon, where the layer has faded. Reflections get it only where clouds are drawn
  (`CLOUDS >= 2`, where `noisetex` is declared already); the sky wherever cloud styles are on (`CLOUDS != 0`).
- Tuned in the offline preview (SwiftShader, Blocky, no land): streak tiles 200000 × 50000 blocks along/across the
  wind, fibres 70000 × 9000 (at first 30000 × 6000 and 9000 × 700, which aliased into speckle), veil 150000; fibres fade
  toward the horizon, the layer fades below 0.12 up. High fluff shows long combed streaks, Grey sheet a pale veil, the
  sun on the horizon lights the streaks gold and just after sunset pink; the halo shows faintly at Grey sheet Full.
- Tests: `highCloudFollowsTheType`, `weatherLayersOffClearsTheHighCloud`, `sunsetsGlowWithStreaksAndDimUnderTheDeck`,
  `rainClosesTheHighCloud`, `varietyOffLeavesTheSkyAlone` now also checks `agHighCloud`; slot count 55. Mutations of
  the glow scale and of the option's gate each fail their test. `:core:test` whole passes (every program compiles in
  every dimension, with and without shadows); the device tests on llvmpipe pass (40 + 2 + 17, `DriverToleranceTest`).
- Not done: frame time (no GPU here; the gate stays open), anything in the game, OpenGL.
