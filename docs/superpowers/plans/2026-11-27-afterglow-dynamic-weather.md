# Afterglow Default: dynamic weather — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give each day in the built-in pack a weather type of its own that arrives over hours from upwind, and air
that remembers rain, sun, dust and clear nights — at Weather Variety off, exactly today's look.

**Architecture:** Stages A and B are written almost entirely as custom-uniform *variables* in the built-in pack's
`shaders.properties` (variables take no slot). Their results are multiplied into the uniforms the shaders and the
native cloud march already read (`agAirMix`, `agCumulus`, `agCloudMix`, `agWisps`, `agFogDensity`, `agTwilight2`), so
no Slang changes. Only the front (a ramp across distance) needs shader code, and it lives in code the march does not
copy: the cluster keeper's `clusterBirth` (`shadowcomp3`, GLSL only) and the Blocky/Soft coverage. Stages C–F add 2D
layers and local fog. Each gets its own detailed plan when it starts (see "Stages C–F"), because their numbers depend
on how A and B look in the game.

**Tech Stack:** OptiFine custom-uniform expressions (`core/.../CustomUniforms.java`), GLSL 3.30, Slang (only from
stage D on, if at all), JUnit 5 (`./gradlew :core:test`), llvmpipe device tests (`./gradlew test`).

**Spec:** `docs/superpowers/specs/2026-11-27-afterglow-dynamic-weather-design.md`

## Global Constraints

- `CustomUniforms.SLOTS` is 64. Today's pack uses 50. This plan adds `agWeather` and `agWeatherFront` (A) and
  `agAirMemory` (B): 53. Stages C–F get 11 slots between them. Each stage's budget test asserts the count it ends at.
- New options are mood options (`# afterglow.kind.NAME = mood`). No shader reads them as macros, only through custom
  uniforms (`OptionKinds` already warns about a violation, and the pack's tests fail on any warning).
- `WEATHER_VARIETY 0`: every weather scale is exactly `1.0`, every new layer `0`, every pre-existing uniform keeps the
  same float bits as at `f3ffd10`, and every new shader branch is skipped.
- Hooks degrade. Without images or compute (OpenGL), the day plan, the memory and the Blocky/Soft front still work.
  Only the Cumulus clusters' front needs the keeper (Vulkan, shadow pass on).
- Overworld only. The Nether and End look as they do today with weather on (see Review Focus 1).
- Any cloud code the march copies (`lib/sky.glsl`, `lib/fog.glsl`, `lib/clouds.glsl`, `lib/clouds/*` except the
  keeper's `clusterBirth`) changes in both copies in one commit. `CloudMarchDeviceTest` must pass after every task.
- Commit messages and notes keep the project's verification wording: "seen in the game", "seen on a software Vulkan
  device only", "run on a software Vulkan device in a test", "covered by unit tests only".
- `smooth()` times are **time constants**, not half-lives (`FrameStates.ease`: `1 − exp(−dt/τ)`). The spec's
  half-lives h become τ = h / ln 2 (the values below are already converted).
- Smooth ids in use: 201–216. Weather uses 230–249.

## Review Focus

1. **Nether and End with weather on.** `hazeAmountWorld`'s Nether/End branches read `agFogDensity`, which the weather
   now scales. Expected: those dimensions' fog is unchanged by the day's type. Pinned in Task A4
   (`netherAndEndFogIgnoreTheWeather`).
2. **Time jumps and huge worlds:** `/time set`, sleeping, `/time add 1000000`, a world on day 2,000,000. Expected: no
   NaN or stuck values; the type for a given day stays the same; a jump is a cut (accepted), but the next arrival is
   still smooth. Pinned in Task A2 (`theDayPlanHoldsOnHugeDaysAndAfterJumps`).
3. **`doDaylightCycle false`** (time frozen). Expected: the weather holds still; the memory still follows the game's
   rain. Pinned in Task B2 (`frozenTimeHoldsTheTypeButNotTheRain`).
4. **A live option changed mid-transition** (Lock, Seed, Speed, Variety). Expected: the change is immediate, like
   every other mood slider, and never NaN; Speed 0.5 never makes one change overlap the next. Pinned in Task A2
   (`slowSpeedNeverOverlapsTheNextArrival`) and A3 (`everyOptionValueGivesFiniteScales`).
5. **Reload or relog during rain or just after it.** Expected: no jump at the first frame (memory starts at its
   target), and a raining game sky never shows a Clear type's coverage. Pinned in Task B2
   (`memoryStartsAtItsTarget`) and B3 (`rainOverClearClosesTheSkyWithinAMinute`).

---

## File structure

| File | Change | Responsibility |
|---|---|---|
| `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/shaders.properties` | modify | the day plan, the type table, the scales folded into existing uniforms, the memory; options' screen and mood lines |
| `…/shaders/lib/settings.glsl` | modify | `#define` lines for the seven options (value lists only, never read as macros) |
| `…/shaders/lang/en_us.lang` | modify | option names, comments, value names, the Weather screen |
| `…/shaders/lib/uniforms.glsl` | modify | declare `agWeather`, `agWeatherFront`, `agAirMemory` |
| `…/shaders/lib/weather.glsl` | create | `weatherFrontCover(vec2 rel)`: the front's local coverage ratio |
| `…/shaders/lib/clouds/clusters.glsl` | modify | `clusterBirth` multiplies its amount by the front's ratio |
| `…/shaders/lib/clouds/blocky.glsl`, `…/soft.glsl` | modify | coverage read at the cell/point's place via the front |
| `…/shaders/lib/fog.glsl` | modify | Nether/End branches divide the weather's fog scale back out |
| `core/src/main/java/dev/afterglow/core/WeatherLog.java` | create | formats the `-Dafterglow.weatherLog` line from the pool |
| `src/main/java/dev/afterglow/mod/PassRunner.java` | modify | prints `WeatherLog` every 120 frames when asked |
| `core/src/test/java/dev/afterglow/core/WeatherPlanTest.java` | create | day plan: roll, statistics, blend, front, options |
| `core/src/test/java/dev/afterglow/core/WeatherMemoryTest.java` | create | memory, after-rain, rain ramp |
| `core/src/test/java/dev/afterglow/core/WeatherLogTest.java` | create | the log line |
| `core/src/test/resources/weather/pool-f3ffd10.txt` | create | today's custom-uniform values by name for a fixed list of frames |
| `CLAUDE.md` | modify | a "Dynamic weather" section under "How things work", the `weatherLog` flag |

Test helpers come from `UnderwaterStylesTest` (`uniforms(options, live)`, `read(uniforms, pool, name)`) and
`CustomUniformsTest.frame(dayTime, y, frameTime, game)`. `WeatherPlanTest` adds:

```java
/** The pool at absolute dayTime (worldDay * 24000 + worldTime), with rain; frameTime in seconds. */
static float[] at(CustomUniforms u, long dayTime, float rain, float frameTime, double... live)
/** F(day) as the pool reports it: agWeather.y at dayTime = day * 24000 + 20000 (every arrival done by then). */
static int typeOf(CustomUniforms u, long day, double... live)
```

`GameValues` carries `rainStrength`; build it the way `CustomUniformsTest` builds non-default game values.

---

## Stage A: the day plan on today's values

### Task A1: Pin today's values

**Files:**
- Create: `core/src/test/resources/weather/pool-f3ffd10.txt`, `core/src/test/java/dev/afterglow/core/WeatherPlanTest.java`

**Interfaces:**
- Produces: `WeatherPlanTest.FRAMES` (the frame list) and `WeatherPlanTest.today()` → `Map<String, float[]>` read from
  the resource; Task A3's `varietyOffIsTodayBitForBit` compares against it.

- [ ] **Step 1:** Write `recordToday` (a `@Test` that is `@EnabledIfEnvironmentVariable(named = "AFTERGLOW_WEATHER_RECORD",
  matches = "true")`). It evaluates the pack's uniforms at defaults over `FRAMES` and writes, for each frame and each
  uniform name in `slots()`, `frameIndex name x y z w` with `Float.floatToRawIntBits` in hex.
  `FRAMES`: worldDay ∈ {0, 1, 7, 365, 2000000} × worldTime ∈ {0, 3000, 6000, 12500, 18000, 23500} × rain ∈ {0, 1},
  each evaluated after 200 frames of 0.05 s at that state (so the existing `smooth()` values settle).
- [ ] **Step 2:** Run it on `f3ffd10` (before any pack change):
  `AFTERGLOW_WEATHER_RECORD=true ./gradlew :core:test --tests '*WeatherPlanTest.recordToday' --rerun`, copying the
  output from `core/build/` into the resource. Expected: 60 frames × 50 names.
- [ ] **Step 3:** Commit: `Pin the built-in pack's custom uniforms before dynamic weather (covered by unit tests only)`.

### Task A2: The day plan

**Files:**
- Modify: `shaders.properties` (a new block of variables *before* `uniform.float.agFogDensity`, and a uniform
  `agWeather` after the last existing uniform, so no existing slot moves)
- Modify: `lib/uniforms.glsl` (declare `uniform vec4 agWeather;`)
- Test: `WeatherPlanTest`

**Interfaces:**
- Consumes: `worldDay`, `worldTime` (standard uniforms; check both evaluate as custom-uniform inputs first: Step 1).
- Produces: variables `wxR` (the regime's day), `wxOld`, `wxNew` (types 1–8), `wxP` (progress 0–1), `wxB` (blend,
  `wxP² (3 − 2 wxP)`), and `uniform.vec4.agWeather = vec4(wxOld, wxNew, wxB, 1.0)`; Task A3 replaces the `1.0`
  with `wxFogScale`.

Types: 1 Clear and crisp, 2 Fair-weather Cumulus, 3 High fluff, 4 Hazy summer, 5 Building, 6 Grey high sheet,
7 Low overcast, 8 Unsettled (also `WEATHER_LOCK`'s values).

The algorithm (no recursion: every type is a pure function of a few days' hashes, so "yesterday" computed today
equals "today" computed yesterday):

```
h(d, salt)  = frac(sin(d * 91.345 + WEATHER_SEED * 17.17 + salt) * 47453.5453)      # like mountainDayHash
base(d)     = weighted pick of h(d, 0): 1 0.20, 2 0.26, 3 0.13, 4 0.12, 5 0.11, 6 0.06, 7 0.06, 8 0.06
T(d)        = if base(d-1) in {6,7,8} and h(d,1) < 0.6:   fresh pick from h(d,1)/0.6: 2 0.45, 1 0.40, 3 0.15
              elif h(d,2) < stay(base(d-1)):               base(d-1)     # stay: 0.35 for 1, 2, 4; 0.25 otherwise
              else:                                        base(d)
F(d)        = if fmod(d + 3, 3) == 0 and T(d) == T(d-1):  fmod(T(d), 8) + 1   else T(d)   # runs never exceed 3 days
A(d)        = -1000 + 9000 * h(d, 3)          # arrival, ticks from day d's worldTime 0 (05:00 to 14:00)
L(d)        = (1000 + 3000 * h(d, 4)) / WEATHER_SPEED      # how long the change takes
wxR         = if(worldTime >= 24000 + A(worldDay+1), worldDay+1, worldTime >= A(worldDay), worldDay, worldDay-1)
wxP         = clamp((worldTime - 24000 * (wxR - worldDay) - A(wxR)) / L(wxR), 0, 1)
wxOld, wxNew = F(wxR - 1), F(wxR);   with WEATHER_LOCK > 0: both = WEATHER_LOCK, wxP = 1
```

So there is no fixed switch hour (the spec's proposed 4000-tick day start is replaced by the per-day arrival; the
behaviour, "no hour reliably shows the switch", is the same). `F(wxR)` and `F(wxR-1)` need `base` for `wxR-3..wxR`
and `T` for `wxR-2..wxR`: write each as its own variable (`wxBase0..3`, `wxT0..2`, `wxF0..1`).

- [ ] **Step 1: Write the failing tests** in `WeatherPlanTest`:

```java
@Test void worldDayAndWorldTimeAreReadable()       // a scratch uniform = worldDay * 24000 + worldTime equals dayTime
@Test void theSameDayAndSeedGiveTheSameType()       // typeOf(day) twice, and from a fresh parse: equal, days 0..200
@Test void yesterdayIsWhatTodayWas()                // agWeather.x at day d+1, 20000 ticks == typeOf(d), d in 0..2000
@Test void clearAndFairAreTheMostCommon()           // over days 0..19999 at seed 0: the two most frequent types are
                                                    // 1 and 2, their share ≥ 0.40; types 6+7+8 ≤ 0.25; every type ≥ 0.03
@Test void noTypeLastsMoreThanThreeDays()           // max run over days 0..19999, seeds 0..15: ≤ 3
@Test void stormsClearIntoFreshDays()               // after base 6/7/8, share of next day in {1,2,3} ≥ 0.5
@Test void seedsGiveDifferentRuns()                 // seeds 0 and 1 agree on < 40 % of days 0..999
@Test void noFixedHourShowsTheSwitch()              // over 2000 days the arrival tick spans ≥ 8000 ticks, and no
                                                    // 1000-tick bin holds more than 20 % of arrivals
@Test void theBlendIsContinuous()                   // stepping 10 ticks over days 0..60 (incl. 23990→24000 and
                                                    // every arrival): |Δ wxB| ≤ 15 / L_min (smoothstep's steepest slope is 1.5), and wxOld/wxNew change
                                                    // only where wxB is 0 or 1 (never mid-blend)
@Test void slowSpeedNeverOverlapsTheNextArrival()   // WEATHER_SPEED 0.5 over 2000 days: wxP reaches 1 before the
                                                    // next regime starts
@Test void lockPinsTheType()                        // WEATHER_LOCK 1..8: agWeather = (k, k, 1, ·) at any time
@Test void theDayPlanHoldsOnHugeDaysAndAfterJumps() // days 2e6, 1e8 and a jump of +1e6 ticks: finite, types in 1..8,
                                                    // typeOf repeatable
```

- [ ] **Step 2:** Run `./gradlew :core:test --tests '*WeatherPlanTest*'`. Expected: FAIL (`agWeather is a custom
  uniform` assertion).
- [ ] **Step 3:** Implement the block in `shaders.properties` with a comment above it in the file's voice (what each
  variable is, that types are numbered as Weather Lock's values). The weighted picks are nested `if(u < c1, 1, u < c2,
  2, …)` with cumulative bounds.
- [ ] **Step 4:** Run the tests. Expected: PASS. Also `./gradlew :core:test` (whole suite): PASS, no warnings in
  `UnderwaterStylesTest.staysWithinTheUniformBudget` (51 slots).
- [ ] **Step 5:** Commit: `Weather: a type for each day, arriving at a different hour each day (covered by unit tests only)`.

### Task A3: The type table drives today's values

**Files:**
- Modify: `shaders.properties` (column variables after the plan; scales folded into `agFogDensity`, `agAirMix`,
  `agTwilight2`, `agCumulus`, `agCloudMix`, `agWisps`), `lib/settings.glsl`, `lang/en_us.lang`
- Test: `WeatherPlanTest`

**Interfaces:**
- Consumes: `wxOld`, `wxNew`, `wxB` (A2).
- Produces: variables `wxCover`, `wxTowers`, `wxNear`, `wxFar`, `wxWisps`, `wxHaze`, `wxMist`, `wxClearing`,
  `wxCloudy` (0 clear to 1 overcast; read by B, C, D), `wxCoverOld`, `wxCoverNew` (for A4), `wxFogScale`; options
  `WEATHER_VARIETY`, `WEATHER_LOCK`, `WEATHER_SPEED`, `WEATHER_SEED`, `FOG_VARIETY`, `CLOUD_VARIETY`, `WEATHER_LAYERS`.

Each column `X` is `mix(X[wxOld], X[wxNew], wxB)` from the spec's table, then `1 + (X − 1) · v`, where
`v = vMain · vDomain`, `vMain` = `if(WEATHER_VARIETY == 0, 0, WEATHER_VARIETY == 1, 0.6, 1)` and `vDomain` =
`if(D == 0, 0, D == 1, 1, 1.4)` with D = `CLOUD_VARIETY` (cover, towers, near, far, wisps) or `FOG_VARIETY` (haze,
mist, clearing). Columns the spec's table does not give (first guesses, by type 1–8):

| Column | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 |
|---|---|---|---|---|---|---|---|---|
| wisps | 0.6 | 1.0 | 1.2 | 0.8 | 1.2 | 1.0 | 0.6 | 1.5 |
| cloudy (not a scale; × `vMain`) | 0 | 0.2 | 0.4 | 0.2 | 0.4 | 0.7 | 1.0 | 0.7 |

`wxClearing = clamp(2.0 − wxHaze, 0.5, 1.4)` (Haze Clearing: more on clear days). Towers for types 5 and 8 follow
the hour: `mix(1, S, smoothstep(2000, 7000, worldTime) · (1 − smoothstep(12000, 14000, worldTime)))` before the blend.
Where they go: `agAirMix.y = CLOUD_COVERAGE * wxCover`, `agCumulus.y = TOWER_AMOUNT * wxTowers`,
`agCloudMix.xy = (NEAR_CLOUDS * wxNear, FAR_CLOUDS * wxFar)`, `agWisps.x = WISPS * wxWisps`,
`agFogDensity = FOG_DENSITY * 0.25 * wxHaze` (`wxFogScale = wxHaze`), `agTwilight2.x = DAWN_MIST * wxMist`,
`agTwilight2.z = HAZE_CLEARING * wxClearing`.

Options (`settings.glsl`; screen `screen.WEATHER` linked as `[WEATHER]` from `screen.ATMOSPHERE`; all mood):
`WEATHER_VARIETY 1 // [0 1 2]`, `WEATHER_LOCK 0 // [0 1 2 3 4 5 6 7 8]`, `WEATHER_SPEED 1.0 // [0.5 1.0 2.0]`,
`WEATHER_SEED 0 // [0 … 15]`, `FOG_VARIETY 1 // [0 1 2]`, `CLOUD_VARIETY 1 // [0 1 2]`, `WEATHER_LAYERS` (a toggle,
on; read by no one until stage C — so in A it is defined but left off the screen and not marked mood, to keep
`OptionKinds` quiet; C adds it to both). Lang: names, a one-sentence comment each, value names for Variety
(Off/Mild/Full), Lock (None + the eight type names), Fog/Cloud Variety (Off/Normal/Strong).

- [ ] **Step 1: Write the failing tests:**

```java
@Test void varietyOffIsTodayBitForBit()     // WEATHER_VARIETY 0, every frame of FRAMES (A1): every name in
                                            // today() has the same raw float bits; the new names are ignored
@Test void lockedTypesAreTheTable()         // WEATHER_LOCK k, WEATHER_VARIETY 2, defaults else, noon: agAirMix.y,
                                            // agCumulus.y, agCloudMix.xy, agFogDensity / 0.25, agTwilight2.x equal
                                            // the table's row k (Building's towers at 1.6 at worldTime 7000)
@Test void mildIsSixTenthsOfFull()          // Variety 1 vs 2, type 5: (s1 − 1) = 0.6 (s2 − 1) within 1e-6
@Test void domainVarietyIsSeparate()        // CLOUD_VARIETY 0: cloud scales 1, fog scales not; FOG_VARIETY 0: reverse
@Test void everyOptionValueGivesFiniteScales() // every value of the seven options × lock 1..8: all pool values finite
@Test void weatherOptionsAreMood()          // OptionKinds of the pack: the six are mood, no warnings
@Test void everyTypeCompilesEverywhere()    // WEATHER_LOCK 1..8 × overworld/nether/end, and SHADOWS false, and
                                            // CLOUDS 0..4: BuiltinPackTest.compile succeeds
@Test void staysWithinTheUniformBudget()    // 51 slots here (52 after A4), no warnings
```

- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement the columns, the folds, the options, the lang lines.
- [ ] **Step 4:** Run `./gradlew :core:test`. Expected: PASS (all, including `UnderwaterStylesTest`, `BuiltinPackTest`).
- [ ] **Step 5:** Commit: `Weather: each type scales cloud amount, towers, wisps, haze and dawn mist; Weather screen (covered by unit tests only)`.

### Task A4: The front, and the Nether/End guard

**Files:**
- Create: `lib/weather.glsl`
- Modify: `shaders.properties` (`uniform.vec4.agWeatherFront`), `lib/uniforms.glsl`, `lib/clouds/clusters.glsl`
  (`clusterBirth`), `lib/clouds/blocky.glsl` (`blockyCover`), `lib/clouds/soft.glsl` (`softCover`), `lib/fog.glsl`
  (`hazeAmountWorld`'s Nether and End lines only)
- Test: `WeatherPlanTest`

**Interfaces:**
- Consumes: `wxCoverOld`, `wxCoverNew` (the cover column with variety applied, at each side), `wxP` (A2/A3).
- Produces: `agWeatherFront = vec4(wxCoverOld, wxCoverNew, lead, 6000)`, lead = `6000 · (1 − 2 wxP)`;
  `float weatherFrontCover(vec2 rel)` in `lib/weather.glsl` (rel = world x/z from the camera); `blockyCover(vec2
  cell)` takes the cell it is read for (update every caller, incl. `lib/clouds/blockymarch.glsl`); `softCover`
  already has `worldXZ`.

The front: upwind is `−vec2(cos θ, sin θ)`, θ = `radians(agClouds.z)` (Wind Direction, east toward south, is
downwind). With `u = dot(rel, upwind)`, the local blend is `smoothstep(−W, W, u − lead)` and

```
weatherFrontCover(rel) = agWeatherFront.x == agWeatherFront.y ? 1.0
                       : mix(x, y, local) / max(mix(x, y, smoothstep(-W, W, -lead)), 1e-3)
```

At the camera (u = 0) the local blend is `smoothstep(0, 1, wxP) = wxB`, so the ratio is 1 there and the uniforms
the rest of the pack reads stay right. In `clusterBirth`, `amount *= weatherFrontCover(rel)` before the hash
comparison (tower share untouched). In Blocky, `blockyCover` uses `agAirMix.y * weatherFrontCover(cellCentre −
cameraPosition.xz)`; `blockyCell(cell)` passes its cell. Soft likewise with its `worldXZ`. Cumulus's own field
coverage (`cumulus.glsl`, copied in Slang) is left at the camera's value: its clusters carry the front.

Nether/End: `float density = agFogDensity / agWeather.w * 0.008;` (and `0.004`). `x / 1.0` is exact, so Variety 0
stays bit-exact.

- [ ] **Step 1: Write the failing tests:**

```java
@Test void theFrontIsInertWithoutAChange()     // Variety 0, and any locked type: agWeatherFront.x == .y
@Test void theFrontCrossesTheCamera()          // during a change: lead goes from +6000 at wxP 0 to −6000 at wxP 1,
                                               // and is 0 where wxB = 0.5
@Test void theKeeperAndBlockyReadTheFront()    // compiled shadowcomp3 has weatherFrontCover inside clusterBirth;
                                               // CLOUDS 3's and 2's cloud programs call it from blockyCover / softCover
@Test void netherAndEndFogIgnoreTheWeather()   // nether and end deferred sources: hazeAmountWorld's density divides by
                                               // agWeather.w; and the march's Slang has no weatherFrontCover
```

- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. `weather.glsl` gets an include guard and a comment saying the march does not copy it.
- [ ] **Step 4:** Run `./gradlew :core:test` and `./gradlew test --tests '*CloudMarchDeviceTest*' --tests
  '*NativePassesDeviceTest*'` (llvmpipe; install per CLAUDE.md if missing). Expected: PASS; the march test is
  unchanged because the keeper is not under test there and its fixture compiles with the new include.
- [ ] **Step 5:** Commit: `Weather: a new day's clouds come in from upwind (Cumulus clusters, Blocky, Soft) (covered by unit tests only; march device tests still pass on llvmpipe)`.

### Task A5: The log

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/WeatherLog.java`, `core/src/test/java/dev/afterglow/core/WeatherLogTest.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (after `evaluate`, around line 1176)

**Interfaces:**
- Produces: `public static Optional<String> WeatherLog.line(CustomUniforms uniforms, float[] pool, FrameState state)`
  — empty when the pack has no `agWeather`. Format: `weather day=%d time=%d old=%s new=%s blend=%.3f fog=%.3f`
  using the type names (`Clear`, `Fair`, `High fluff`, `Hazy`, `Building`, `Grey sheet`, `Overcast`, `Unsettled`);
  B appends ` moisture=%.3f warmth=%.3f dust=%.3f night=%.3f` when `agAirMemory` exists.
- `PassRunner`: `static final boolean WEATHER_LOG = Boolean.getBoolean("afterglow.weatherLog")`; every 120 frames
  (`state.frameCounter() % 120 == 0`) log the line at info.

- [ ] **Step 1:** Tests: `lineNamesTheTypes` (lock 5 → `old=Building new=Building blend=1.000`), `noLineWithoutWeather`
  (`CustomUniforms.none()` → empty). Run: FAIL.
- [ ] **Step 2:** Implement; run `./gradlew :core:test --tests '*WeatherLogTest*'` and `./gradlew build`: PASS.
- [ ] **Step 3:** Commit: `-Dafterglow.weatherLog: log the day's weather every 120 frames`.

### Task A6: Stage A notes and the in-game checks

**Files:** Modify `CLAUDE.md` (new "### Dynamic weather (built-in pack)" under "How things work"; the flag under
"Diagnostics"), and append a progress section to this plan.

- [ ] **Step 1:** Write the notes: the algorithm in two lines, the numbering, where scales fold in, the front, the
  Nether/End guard, slots used, **Status:** covered by unit tests only (or better, per what Step 2 achieves).
- [ ] **Step 2:** Where a game can run (`./gradlew runClient`, or llvmpipe headless as earlier slices did), take the
  spec's checks and record which were done: Variety 0 vs `f3ffd10` with `screenshotCompare`-style pairs at noon,
  sunset and in rain; `screenshotOptions="WEATHER_LOCK=k,WEATHER_VARIETY=2"` for k = 1..8 at noon and sunset; a
  change watched over an in-game hour with `screenshotCommand="time set <A(d)−500>"` and a series of shots. Do not
  claim any not done.
- [ ] **Step 3:** Commit: `Notes: dynamic weather stage A`.

---

## Stage B: the air's memory

All in `shaders.properties` variables, plus one uniform `agAirMemory = vec4(moisture, warmth, dust, nightClear)`
(slot 53). Inputs read `biome`, `temperature`, `biome_precipitation`, `rainStrength`, `worldTime` directly (the
`agHumid`/`agHot` uniforms come after the weather block, and moving them would move slots).

### Task B1: The four values

**Files:** Modify `shaders.properties`, `lib/uniforms.glsl`; Test: create `WeatherMemoryTest`.

**Interfaces:**
- Consumes: `wxCloudy` (A3).
- Produces: variables `wxMoist`, `wxWarm`, `wxDust`, `wxNight` (each 0–1), `wxMoistTarget`, `wxAfterRain`; the
  `agAirMemory` uniform.

| Value | id | Target | τ up / down (s) |
|---|---|---|---|
| moisture | 230 | `clamp(rainStrength + 0.35·wet + 0.25·sea − 0.3·dry, 0, 1)`; wet = swamp/jungle biomes, sea = ocean/beach/river, dry = hot (`temperature > 1` and no precipitation) | 866 / 2164 |
| warmth | 231 | `day · (1 − wxCloudy) · (1 − rainStrength)`, day = `between(worldTime, 1000, 11000)` eased by two smoothsteps | 692 / 692 |
| dust | 232 | `(1 − rainStrength) · (0.35 + 0.65·dry)` | 2597 / `if(rainStrength > 0.2, 260, 2597)` |
| night clear | 233 | `1 − max(wxCloudy, rainStrength)` | `if(night, 433, 1e9)` both (held through the day) |

`night` = `worldTime >= 13000 && worldTime < 23000`. `wxAfterRain = (1 − rainStrength) · clamp((wxMoist −
wxMoistTarget) · 2.5, 0, 1)` (moisture falling). At `WEATHER_VARIETY 0` the memory is still computed but no scale
reads it (B2 multiplies by `vMain`).

- [ ] **Step 1: Tests:**

```java
@Test void memoryStartsAtItsTarget()            // first evaluate after parse: each value equals its target
@Test void rainFillsMoistureInMinutes()         // 600 s of rain at 0.05 s frames: moisture ≥ 0.45; then 600 s dry:
                                                // still ≥ 0.3, and wxAfterRain > 0.2
@Test void dustFallsFastUnderRain()             // dusty desert state, 180 s rain: dust ≤ 0.6 of where it started
@Test void nightClearnessHoldsThroughTheDay()   // clear night then an overcast lock from 01:00 (worldTime 19000)
                                                // vs 07:00: the value at 07:00 the next morning keeps the night's
@Test void staysWithinTheUniformBudget()        // 53 slots, no warnings
```

- [ ] **Step 2:** Run: FAIL. **Step 3:** implement. **Step 4:** `./gradlew :core:test`: PASS.
- [ ] **Step 5:** Commit: `Weather: the air remembers moisture, warmth, dust and the night (covered by unit tests only)`.

### Task B2: What the memory changes

**Files:** Modify `shaders.properties`; Test: `WeatherMemoryTest`.

**Interfaces:** Consumes B1's variables; changes only the folds A3 made (no new uniform). `calm` is a new column
(type 1–8: 1, 0.9, 0.8, 1, 0.7, 0.6, 0.8, 0.2).

Folds (each deviation times `vMain · FOG_VARIETY`'s factor unless noted; first guesses):
- fog density × `(1 + 0.5·dust) · (1 − 0.45·afterRain·(1 − dawnDamp))`, where `dawnDamp = calm · nightClear ·
  moisture · morning` and `morning = smoothstep(22000, 23500, t) or 1 − smoothstep(0, 2500, t)` on worldTime;
- dawn mist × `0.4 + 1.2·nightClear·calm·(0.5 + moisture)` (after a cloudy, windy night: less than today);
- light shafts (`agAirMix.x`) × `1 + 0.6·afterRain − 0.3·dust` (cloud variety's factor);
- coverage leans toward Fair's after rain: `wxCover = mix(wxCover, cover[2], 0.5·afterRain)` (instead of the spec's
  pull on the next day's roll: the roll must stay the same for every player, and a roll that read the memory could
  flip mid-change);
- towers on types 2 and 5 × `0.8 + 0.4·warmth`.

The spec's "sky deeper after rain" moves to stage C, which changes `lib/sky.glsl` and its Slang copy anyway.

- [ ] **Step 1: Tests:**

```java
@Test void afterRainTheAirIsClearer()           // Fair lock, 600 s rain, then 300 s dry at noon: agFogDensity below
                                                // its value before the rain; agAirMix.x above it
@Test void aClearCalmNightBringsDawnMist()      // Clear lock night (worldTime 18000→23500, 0.5 s frames): dawn
                                                // agTwilight2.x ≥ 1.3 × the Unsettled-lock night's
@Test void varietyOffIgnoresTheMemory()         // Variety 0 after rain and dust: varietyOffIsTodayBitForBit still holds
@Test void frozenTimeHoldsTheTypeButNotTheRain()// worldTime fixed for 3600 s: agWeather constant; rain then raises moisture
```

- [ ] **Step 2–4:** fail, implement, `./gradlew :core:test` passes.
- [ ] **Step 5:** Commit: `Weather: clear air after rain, mist after clear calm nights, haze after dry spells (covered by unit tests only)`.

### Task B3: The game's rain, in and out

**Files:** Modify `shaders.properties`; Test: `WeatherMemoryTest`.

**Interfaces:** variables `wxRainClose = smooth(234, rainStrength, 20, 120)` and `wxBreaking = clamp(wxRainClose −
rainStrength, 0, 1)`. Folds (not scaled by variety: the game's rain must win even at Mild; at Variety 0 they are
skipped so today's look holds):
`wxCover = mix(wxCover, max(wxCover, 1.4), wxRainClose)`, `wxNear = mix(wxNear, max(wxNear, 1.0), wxRainClose)`,
`wxWisps × (1 + 0.8·wxBreaking)`.

- [ ] **Step 1: Tests:**

```java
@Test void rainOverClearClosesTheSkyWithinAMinute()   // Clear lock, rain 1 for 60 s: agAirMix.y ≥ 1.3 × CLOUD_COVERAGE
@Test void rainOverOvercastChangesLittle()            // Low overcast lock: agAirMix.y changes by ≤ 0.1
@Test void theSkyBreaksOverMinutesAfterRain()         // rain stops: coverage still ≥ 1.2 after 30 s, ≤ the type's + 0.1
                                                      // after 600 s; wisps above the type's in between
@Test void memoryReloadDuringRainDoesNotShowClear()   // fresh parse while raining over Clear: first frame's coverage ≥ 1.3
```

- [ ] **Step 2–4:** fail, implement, `./gradlew :core:test` and the march device test pass.
- [ ] **Step 5:** Commit: `Weather: the sky closes when the game rains and breaks up after (covered by unit tests only)`.

### Task B4: Stage B notes

- [ ] Same as A6 for the memory: `CLAUDE.md` section updated, `WeatherLog` memory fields checked in a game run if
  possible, and the spec's "rain then sun" and "after a clear calm night" checks recorded as done or not. Commit:
  `Notes: dynamic weather stage B`.

---

## Stages C–F

Each starts with its own short plan in this folder (`2026-MM-DD-afterglow-weather-<stage>.md`), written after the
previous stage has been looked at in the game, in the same format. What is decided now:

**C — high streaks and the high sheet** (slots +2: `agHighCloud`, `agSkyWeather`). Built 2026-12-01: see
`2026-12-01-afterglow-weather-c.md` (`agSkyWeather` came a stage early; the far edge's backdrop left out).
- First task: find every place the sky's colour is made for a pixel that shows sky (`gbuffers_skybasic`, the far
  surface in `lib/horizon.glsl`, reflections) and draw the layers there, under every other cloud. A new
  `lib/weather/high.glsl`, read in 2D from `noisetex` with the wisps' wind stretch (×1/3 along, ×1.5 across).
- Sun dimming through `agSunStrength`, sunset scale through `agTwilight.zw`: uniform-only, so the march follows.
- "Deeper sky after rain, paler in dust" (moved from B): changes `lib/sky.glsl` **and** `sky.slang` in one commit.
- `WEATHER_LAYERS` joins the screen and becomes mood here. Halo at full sheet only.
- Gate: frame time against the commit before at 854x480 (and a GPU if one is available): ≤ 0.2 ms.

**D — mid ripples and the low deck** (slots +1: `agDeck`).
- Ripples in the same sky layer as C. Deck drawn in the sky pass (behind the march's clouds, in front of the sky).
- Exposure under the deck through `agExposureDarken`; direct light through `agSunStrength`; shadow softening needs a
  uniform read in `lib/lighting.glsl`/`blockshadows.glsl` (not copied by the march).
- Thunder darkens the deck. If the deck must touch the march, both copies, and a new `CloudMarchDeviceTest` case.
- Same 0.2 ms gate.

**E — place.**
- The biome bias must be fixed at the moment a day's type is chosen, which custom uniforms cannot hold. Decision: a
  generic `latch(id, value, hold)` custom-uniform function in `CustomUniforms` (keeps its last value while `hold` ≠ 0,
  seeds at the first frame), used to hold the camera's biome class from an hour before each arrival. Unit tests in
  `CustomUniformsTest` first.
- Sea fog, valley mist, lid and shimmer change `lib/fog.glsl`'s overworld code, which `fog.slang` copies: both
  copies, with new `CloudMarchDeviceTest` cases (sea fog on/off, mist at dawn). Valley mist's "low ground" decision:
  start with Far Horizon's surface height, fall back to depth only without it.
- Slots: +1 (`agPlace`).

**F — small things,** one commit each, each behind `WEATHER_VARIETY > 0`: dew, frost, puddles from moisture, wind
strength as one value (cloud speed, plant sway, waves, fog drift), stars and moon corona, rainbow. Slots: what is
left (≤ 7), checked by the budget test.

---

## Progress

(Append per task: commit, what was verified and how, in the project's wording.)

### Stage A (2026-11-27)

- **A1–A5** (`6480414`, `d56c089`, `c7058f8`, `e961937`, `24941ad`): covered by unit tests only (`WeatherPlanTest`,
  `WeatherLogTest`; `:core:test` 800+ tests green). The bit-for-bit test was mutation-checked (Variety 0 → 0.001 fails
  at `agCumulus.y`). `CloudMarchDeviceTest` (39), `CloudGroundDeviceTest` (2) and `NativePassesDeviceTest` (17) run on
  llvmpipe (Mesa 25.2.8) after A4: all pass.
- **Seen on a software Vulkan device only** (llvmpipe, Mesa 25.2.8, 854x480, Xvfb): a new Creative world made through
  the menus with `xdotool` (`weather`, seed `afterglow`, not in the repository), one launch per picture with
  `--quickPlaySingleplayer weather`, `screenshotOptions`, and `screenshotCommand` freezing time and standing on glass
  at 0 150 0, looking north just below level. Time frozen, so nothing here says anything about changes over hours.
  - The `weatherLog` line prints in the game (`weather day=0 time=7000 old=Clear new=Fair blend=1.000 fog=0.940`: at
    Mild, Fair's haze 0.9 → 0.94 as designed).
  - Blocky (the default cloud style), noon, Variety Full, Lock 1–8 and Variety Off
    (`assets/2026-11-27-weather-stage-a-types.jpg`): **the eight types are not recognisable at a glance.** Clear has
    somewhat fewer cells, Unsettled and Building somewhat more, Hazy a little more haze; Grey sheet and Low overcast
    look like Fair. Expected in part (their character is the high sheet and low deck of stages C and D, and Blocky
    reads only Cloud Coverage of the cloud columns), but Blocky's response to coverage (threshold moves 0.2 per unit)
    is too weak for the table's range. Not tuned here: tuning was left to the game, and widening Blocky's response
    changes what Cloud Coverage means for every Blocky user. To decide before stage C.
  - Cumulus (`CLOUDS=4`), Off / Clear / Hazy at noon, Building at 15:00 (`assets/2026-11-27-weather-stage-a-cumulus.jpg`):
    Clear is plainly a clear day (a few small far puffs against today's banks and a tower); Building shows a full
    band; **Hazy looks much like Clear** (coverage 0.6 reads as few clouds and haze 1.8 barely shows from 150 blocks
    up). The clusters are random per launch, so these are impressions, not comparisons.
  - Not done: Variety Off against `f3ffd10` in pictures (the pinned uniform bits cover it; clusters differ per launch
    anyway), sunset, any change watched over an hour, OpenGL, a GPU, frame time.

### Stage B (2026-11-27)

- **B1–B3** (`0b0cefb`, `352139d`, `d229c52`): covered by unit tests only (`WeatherMemoryTest`, 13 cases; the A1 pin
  still holds at Variety 0, rain frames included). `CloudMarchDeviceTest`, `CloudGroundDeviceTest`,
  `NativePassesDeviceTest` still pass on llvmpipe after B3.
- **Seen on a software Vulkan device only** (as stage A; Blocky, Fair locked, Variety Full, time frozen at noon):
  rain for about six minutes, then clear, picture 60 s later (`assets/2026-11-27-weather-stage-b-after-rain.jpg`,
  beside the stage A Fair picture). The log: the pack reloaded (options applied) while it was already raining, so
  the memory started wet (moisture 1, dust 0, as designed); 40 s after the rain stopped the haze scale was 0.41
  against Fair's 0.90, moisture 0.983 and falling. In the picture the sky is still closed in (more cloud than the dry
  Fair picture) and the far land is a little clearer; the difference in the haze is slight to the eye from 150 blocks
  up. Not looked at: a dawn after a clear calm night against one after a cloudy windy night, the sky breaking over
  minutes, rain over an overcast day, anything on a GPU or OpenGL.

### Final review fixes (2026-11-27)

A fresh whole-branch review found three problems in the front, all fixed with tests that failed first:
- Weather Variety Full with Cloud Variety Strong took Clear's coverage scale below 0, which flipped the front's ratio
  and overcast the whole sky early in a change out of Clear. The cloud columns now stop at 0, and the front returns 1
  where the camera's coverage is 0 (`coverageNeverGoesNegative`).
- The front ignored the game's rain, so a change in rain left a clear band away from the camera. Both sides now carry
  the after-rain lean and the rain's closing (`theFrontFollowsTheRain`).
- The front never switched off and started and stopped 6000 blocks out, so the far sky popped at every arrival. It
  now travels from 18000 blocks upwind to 18000 downwind (faster before and after the change, which keeps the camera's
  own timing) and is inert otherwise (`theFrontIsInertBetweenChanges`, `theFarSkyNeverPops` at every Weather Speed).
- `tools/cloud-preview/stub.glsl` declares `agWeatherFront`. The preview was already failing at `4470116` (`fogOpen`,
  `hazeColorFromSky`), which is not fixed here.

Not looked at in the game after these fixes.

### Making the types recognisable (2026-12-01)

The stage A pictures showed Grey sheet and Low overcast looking like Fair, and Hazy like Clear. The offline preview
(`tools/cloud-preview`, broken since `4470116`, fixed: it now includes the pack's real `lib/fog.glsl` and whole
`lib/sky.glsl`, and `weather`/`weatherVariety` draw a locked type from the table in `shaders.properties`) showed the
same with Blocky, and why: Blocky's coverage range is wide enough (the noise puts 8 % of the sky in cloud at Clear Full
and 49 % at Unsettled), but the grey types are *less* cloudy than Fair by design, their character being the sheet and
deck of stages C and D, so until then they read as fair days. Decided here, ahead of C and D:
- The sky's colour follows the type (`agSkyWeather`, +1 slot, 54): grey under Grey sheet/Overcast/Unsettled (and a
  little High fluff), milky where the haze is above the type's usual, a deeper blue after rain. In `lib/sky.glsl` and
  `sky.slang` and the march's frame block (`CloudFrame`, 848 bytes). This was stage C's "deeper sky after rain, paler in
  dust", widened to the grey types. When C and D draw their layers, the grey share should be revisited: the layers
  then carry part of it.
- The sun (`agSunStrength`) and the clouds (`agCloudTint`) dim and grey with the same types (D's "direct light through
  `agSunStrength`", brought forward).
- Mild is 0.8 of Full, not 0.6: at 0.6 Clear Blocky still had 17 % cloud against Fair's 36 %.
- Pictures (`assets` not added; regenerate with the preview): at Mild and Full the eight types read differently at
  noon (Clear sparse, Hazy milky, Grey sheet greyish, Overcast grey with a muted sunset); Clear and High fluff, and Fair
  and Building, still differ only in amount with Blocky (their difference is C's streaks and Cumulus's towers).
- Verified: `WeatherPlanTest`/`WeatherMemoryTest` with new cases (`eachTypeHasASkyOfItsOwn`,
  `varietyOffLeavesTheSkyAlone` — a mutation leaking milk at Variety 0 fails it —, `aDryDayHasNoDeepSky`, and the
  after-rain case now checks the deep sky); the pinned Variety 0 bits still hold. Device tests on llvmpipe (Mesa
  from Ubuntu 24.04's `mesa-vulkan-drivers`, with `spirv-val`): `CloudMarchDeviceTest` 40 (new `half-medium-overcast`,
  Weather Lock 7 at Full), `CloudGroundDeviceTest` 2, `NativePassesDeviceTest` 17, all pass; a mutation of the Slang
  copy's grey (0.85 → 0.75) fails 28 of them, the Overcast case among them.

### The types in Cumulus (2026-12-01)

- `rendersViews` draws each type (`weather-0-off` … `weather-8-unsettled`, Mild, 15:00). First over the synthetic
  field: misleading, as that field ignores Near/Far Clouds and Tower Amount (they act only in the keeper's births), so
  Building and Unsettled looked alike. Then with `ClusterField.KEEPER` (the pack's `shadowcomp3` run before each
  frame, seeding the sky by the type's rules): Clear nearly empty, High fluff and Grey sheet thin far bands, Hazy a
  low bank, Building towers with sky between, Unsettled ragged and wispy round broken towers, Overcast a flat layered
  field. GLSL and native pictures identical in all nine.
- Tuned against those pictures: Building coverage 1.2 → 1.05, near 0.8 → 0.45, far 1.4 → 1.6, towers 1.6 → 2.0, sun
  0.95 → 1.0; Unsettled near 1.0 → 1.2, towers 0.8 → 0.7, wisps 1.5 → 1.8, puffiness 1.1 → 0.85; Overcast coverage
  0.5 → 1.25, near 0.5 → 1.3, far 0.5 → 1.2, puffiness 0.6 → 0.4 (a full flat field until stage D's deck: then lower
  it again).
- `full-medium-noon` then had five history texels a half-float step apart (the raw march within three): one march
  texel spread by the history. `DriverTolerance` allows six now (mutations change 94 or more).
- Verified: `:core:test` whole, device tests on llvmpipe (40 + 2 + 17), `DriverToleranceTest`. Seen on llvmpipe in
  pictures only (no land, plain sky); not in the game, not on a GPU.
  Seen in the offline preview only (SwiftShader, Blocky, no land, no auto exposure); not in the game, not on a GPU.
