# Afterglow Default: dynamic weather

Date: 2026-11-27. Base: `main` at 4470116. Parents: `2026-11-05-afterglow-cumulus-day-sky-design.md` (the Cumulus
sky through the day), `2026-11-13-afterglow-cumulus-giants-design.md` and `2026-11-23-afterglow-n1-cloud-march-design.md`.
Their goals, anti-goals and constraints still stand; this document adds to them. Status: design only, nothing built.

## Why

Today every day in the built-in pack looks alike. The cloud amount, haze and dawn mist are options. They change only
when the user moves a slider, and when the game rains (`rainStrength`, `wetness`, `thunderStrength`). Some things
already vary:

- the mountain low cloud, from day to day (`mountainDayHash` in `lib/clouds/cumulus.glsl`);
- the Cumulus clusters, which are born and die (`lib/clouds/clusters.glsl`);
- the fog, by biome (`agFogMood`).

But the sky as a whole never has a character of its own.

The user's picture (2026-11-27): some days have clear skies, perhaps a few small wisps or Cumulus far off. Some days
have a thin layer of fluff high up. Some days are overcast. Fog is sometimes a little stronger in the distance,
depending on the past weather and the time of day. For example: right after rain, if it turns sunny with few clouds,
there is less fog. Beyond that, anything else that makes the place, the weather and the air feel alive.

## Goals

1. **Each day has a weather type of its own.** It is chosen from the day, so it is the same after a reload, after
   relogging, and for every player on a server.
2. **The weather changes over hours, not in a cut.** One type gives way to the next across a stretch of the day.
   The new sky comes in first on the upwind horizon (Wind Direction, `agClouds.z`), as a front does.
3. **The air remembers.** Moisture from rain, warmth from a sunny day, dust from dry days and how clear last night was
   all move slowly. They shape fog, haze and clouds for hours after:
   - After rain, the air is clear, unless the next morning is calm and cold. Then it is misty in the low ground.
   - After a clear, still night, there is mist at dawn.
   - After a run of dry days, there is a milky horizon.
4. **More than one cloud layer.** High thin streaks and sheets, a mid-level rippled sheet and a low grey deck sit
   alongside today's clouds. Each type turns each layer up or down.
5. **Light follows the weather:**
   - shadows soften under a high sheet and nearly vanish under overcast;
   - sunsets are best with high cloud over a clear west;
   - the sky is deep blue after rain and pale in haze;
   - exposure does not brighten a grey day into a sunny one.
6. **Place shapes the weather.** Biomes lean the day's roll and bring local weather: sea fog on coasts, caps over
   peaks, shimmer in deserts. The day's type is still shared, so the world feels like one weather system.
7. **The game's own rain and thunder stay in charge.** The pack follows them and dresses them. It never shows
   rain the game is not raining, nor a clear sky while it is.
8. **Everything can be turned down or pinned** (see Options). At Weather Variety off, the pack looks as it does
   today, bit for bit.

## Non-goals

- Changing the game's weather, or predicting the game's rain before it starts. The pack cannot see the game's
  weather timer.
- Weather in the Nether or the End. Their skies stay as they are.
- Rain or snow particles of the pack's own. `gbuffers_weather` keeps drawing the game's.
- A true volumetric low deck. The low deck is a cheap layer. A marched one can follow as a design of its own.
- Exact sharing across a server. The daily type is shared. The air's memory depends on how long each player has
  been in the world, so two players can see slightly different fog.

## Anti-goals (failure even if it technically works)

- **The weather visibly changes at midnight,** or at any fixed hour.
- **A weather change pops:** clouds appear whole, or fog steps between frames.
- **Every day looks alike anyway,** because the types are too close to each other or the defaults too timid.
- **Most days are grey.** Clear and fair days should be the most common, as players expect from Minecraft.
- **Fog hides the world on ordinary days.** Thick fog is rare and short, mostly at dawn, in low ground or by the sea.
- **The weather fights the game's weather:** blue sky while it rains, or storm clouds over a clear game sky for long.
- **A cost the player notices** at default quality. The new layers are 2D reads, not marches.
- **The Cumulus picture from the day-sky and giants designs is lost.** The awe sky of the afternoon (few clouds near,
  giants far) must still come on fair days.

## Constraints

- **Hooks degrade.** If an input is missing (custom uniforms, images or compute), weather falls back as far as it
  must: memory first, then layers, then the daily roll, down to today's look. Nothing fails the pack.
- **Two copies of the cloud march.** The Cumulus march is the native `cloudmarch` pass, Slang copied line for line from
  the pack's GLSL. `CloudMarchDeviceTest` fails until both match. So:
  - Weather that only changes custom-uniform values the march already reads needs no Slang change. The march gets the
    custom uniforms whole through `CloudFrame`.
  - Weather that changes cloud code changes both copies in the same commit.
- **The 64-slot limit on custom uniforms.** `CustomUniforms.SLOTS` is 64, and the pack already uses many. The
  weather is kept in a handful of `vec4`s, and the builder counts slots before adding any.
- **Mood options.** The new options are live (`# afterglow.kind.NAME = mood`). So no shader reads them as macros:
  they reach shaders only through custom uniforms.
- **Every cloud style.** Weather applies to every cloud style except off (`CLOUDS 0`): the default Blocky (`CLOUDS 3`)
  as well as Cumulus (`CLOUDS 4`). Where a style lacks something (for example, Blocky has no wisps), that part of the
  type is simply absent.
- **Vulkan and OpenGL.** On OpenGL there are no pack images or compute. The daily roll and `smooth()`-based memory
  must work there. Anything kept in an image is Vulkan only.

## How it works (my calls; the builder may change the details, not the behaviour)

### The day plan

- **Day index.** `day = worldDay`, with each weather day starting at a fixed time (proposed: 4000 ticks, mid-morning).
  The mountain cloud's day runs from noon to noon for the same reason: so no hour reliably shows the switch.
- **Type.** Each weather day picks a type from a hash of the day and Weather Seed. The roll is weighted by:
  - yesterday's type (a small transition table, so spells last and storms clear into fresh days);
  - the biome bias (see Place).
  - The hash is a `fract(sin(...))` like `mountainDayHash`, so custom uniforms can compute it.
- **Transition.** Each day also rolls when its type arrives (an hour from the early morning to the afternoon) and how
  long the change takes (one to four in-game hours). Between the two, every value is a blend of yesterday's type and
  today's.
- **The front.** During a change, the new type's cloud values are read with a lead toward the upwind horizon: a ramp
  across distance along Wind Direction that moves with the blend. So the new clouds show far upwind first and pass
  over the camera.
- **Time of day.** Within a type, values follow the hour:
  - Cumulus forms in mid-morning, grows to the afternoon and flattens at evening (the day-sky design's own cycle
    already does much of this, and the type scales it).
  - High cloud and haze change little through the day.
  - Overcast holds through the night.
- **Where it is computed.** In custom uniforms (`shaders.properties`), so every program and the native march see the
  same values, on both renderers, with no new Java.
  - If the custom-uniform functions can't express the transition table, a small Java helper in `core` is the
    fallback. It would add standard uniforms the pack reads. The builder decides once the uniforms exist.
  - The builder checks first that `worldDay` and `worldTime` are readable from custom uniforms.

### Weather types

Values are the targets each type pushes toward. All are scales on what the options already set, not replacements.
That way the user's own settings stay the centre of the range. Numbers are first guesses to tune in game.

| Type | Low cloud (coverage / towers / near / far) | High streaks / sheet | Mid ripples | Low deck | Haze | Dawn mist | Weight |
|---|---|---|---|---|---|---|---|
| Clear and crisp | 0.2 / 0 / 0.1 / 0.4 | 0.2 / 0 | 0 | 0 | 0.6 | 1.0 | high |
| Fair-weather Cumulus | 1.0 / 0.5 / 0.7 / 1.0 | 0.2 / 0 | 0 | 0 | 0.9 | 1.0 | highest |
| High fluff | 0.3 / 0 / 0.2 / 0.5 | 1.0 / 0.4 | 0.3 | 0 | 1.0 | 0.8 | medium |
| Hazy summer | 0.6 / 0.3 / 0.3 / 0.8 | 0.3 / 0.2 | 0 | 0 | 1.8 | 0.5 | medium |
| Building | 1.2 / 1.6 / 0.8 / 1.4 | 0.4 / 0.2 | 0.2 | 0 | 1.3 | 0.6 | medium |
| Grey high sheet | 0.4 / 0 / 0.3 / 0.4 | 0.3 / 1.0 | 0.6 | 0 | 1.2 | 0.6 | low |
| Low overcast | 0.5 / 0 / 0.5 / 0.5 | 0 / 0.6 | 0.2 | 1.0 | 1.3 | 1.2 | low |
| Unsettled | 1.3 / 0.8 / 1.0 / 1.0 | 0.5 / 0.3 | 0.6 | 0.4 | 0.8 | 0.7 | low |

**Rain and thunder are not types.** They are the game's (see "The game's rain"). The day after a day that rained
leans strongly toward Clear or Fair, and the memory supplies the "after the rain" look.

### The air's memory

Four slow values, each kept with `smooth()` so they work on both renderers.

| Value | Rises with | Falls with | Half-life (real time) | Read by |
|---|---|---|---|---|
| Moisture | `rainStrength`, being by water, swamp and jungle biomes | sun, wind, dry biomes | ~10 min up, ~25 min down | fog, mist, dew, after-rain clarity |
| Ground warmth | sunlight on a clear day | night, cloud cover | ~8 min | Cumulus build-up, shimmer, evening mist |
| Dust | dry days in a row, hot biomes | rain (quickly) | ~30 min up, ~3 min down under rain | haze, horizon whiteness, sunset colour |
| Night clearness | clear sky during the night | cloud cover at night | ~5 min | dawn mist, frost, dew |

- **`wetness` stays as it is:** the surfaces' own short soak and dry. Moisture is the air's longer memory.
- **"Just after rain"** is `(1 − rainStrength) × moisture` while moisture falls. It makes the air clear, the sky
  deep and the shafts strong, and it pulls the next day's roll toward Clear or Fair.
  - When the air is also calm and the night was clear, the same moisture turns to mist in the low ground at dawn
    instead.
  - Both are from the user's example.
- **Memory follows real time, not game time.** Sleeping through a night or `/time set` does not age it. That is
  accepted: the day plan, which follows game time, still moves.
- **On a reload,** the memory starts from the current weather (the `smooth()` state belongs to a loaded pack). The
  builder checks how `smooth()` starts, and seeds each value from today's type so a reload does not show a jump.
- **Optional Vulkan extra:** a 1x1 `weather_img` (rgba16f, not cleared, like `exposure_img`) updated in `begin.csh`. It
  can keep the memory in game time and through reloads within a session. Not needed for the first stages.

### Cloud layers

- **Low (today's clouds).** The type scales Cloud Coverage, Tower Amount, Near Clouds and Far Clouds (`agAirMix.y`,
  `agCumulus.y`, `agCloudMix.xy`) and Wisps (`agWisps.x`).
  - These are values the GLSL and the native march already read, so stage A changes no cloud code.
  - The clusters' keeper (`shadowcomp3`) already turns coverage into births and lives, so a change in coverage plays
    out as clusters being born and fading, not as clouds appearing.
- **High streaks.** Thin cloud at about 3 to 4 times the Cumulus altitude, combed along Wind Direction, read in 2D from
  `noisetex` with the wind's stretch the wisps use.
- **High sheet.** A thin even veil at the same height. It dims the sun's disc and direct light a little, warms the
  sunset's undersides and, at full strength, shows a faint 22° halo.
- **Mid ripples.** Rows of small puffs across the wind at about twice the Cumulus altitude. They catch low sun well.
- **Low deck.** A grey layer at the low-cloud base with lumpy undersides, opening into gaps where the type allows
  (Unsettled, or late in a Low overcast day).
- **Where the layers are drawn.** The high and mid layers sit above every other cloud, so they are drawn where the
  sky is drawn and the existing clouds go over them. They need no change to the march.
  - Their effect on the clouds below (less sun, softer shadow) comes through the sun's strength uniforms, which the
    march already reads.
  - The low deck lies among the Cumulus. As a 2D layer it is drawn behind the march's clouds and in front of the
    sky. If that looks wrong, a marched deck becomes its own later design.
- **Distant showers.** On Building or Unsettled days, rarely a grey column falls under one far cloud. It is never
  within a few hundred blocks of the camera.

### Fog, haze and air

The existing fog (`lib/fog.glsl`: `agFogDensity`, `agFogMood`, Dawn Mist and Haze Clearing in `agTwilight2`) keeps
its shape. The weather scales its inputs and adds three kinds of local fog:

- **Distance haze** scales with dust and moisture and the type's haze. It is cooler and bluer in the morning, warmer
  and paler in the afternoon. After rain it falls to its lowest.
- **Valley mist** at dawn: needs moisture, night clearness and calm. It is held in low ground and over water, using
  the height of the ground below the column (Far Horizon's surface and the eased window can tell low from high).
  It burns off by mid-morning, faster under sun.
- **Sea fog:** on humid days near oceans and beaches, a low bank drifting in from the water along the wind. It is
  thicker over water and fades a few dozen blocks inland.
- **Lid:** on calm Hazy days, the haze is held under a level, so hills stand out above it, and the air above is clear.
- **Shimmer:** in hot, dry biomes on clear afternoons, a faint ripple low over far ground. It is off with Weather
  Variety off and at Low quality.

### Light and colour

- **Direct sun:** scaled down by the high sheet, the mid ripples and the low deck. Shadows soften with the sheet
  (Shadow Taps aside, a wider blend) and fade toward ambient under the deck.
- **Sky colour:** deeper after rain (moisture falling, dust low), paler and whiter with dust and haze, grey toward
  steel under the deck.
- **Sunsets:** Afterglow and Alpenglow (`agTwilight.zw`) scale up with high cloud over a clear horizon toward the sun,
  and down under the deck.
- **Exposure:** under the deck, the native exposure pass's target is lowered a little (`agExposureDarken`), so grey
  reads as grey.
- **Light shafts:** stronger under broken cloud and just after rain, weaker in haze, gone under full deck.
- **Grade:** a small nudge (warmer in Hazy, cooler in Low overcast), limited by Weather Variety.

### The game's rain

- **Rain starts:** over about 30 to 60 seconds the sky closes in. Coverage and the low deck ramp up and the shelves
  build upwind, whatever today's type.
- **While it rains:** low overcast look, a mist under the cloud base, grey rain curtains under far clouds on the
  horizon. Moisture rises.
- **Rain stops:** the clouds break up over a few minutes (the clusters' thinning, more wisps on the breaking edges).
  Then the after-rain look: moisture high but falling, clear deep air, strong shafts.
- **Thunder:** the existing towers and giants grow (`thunderStrength` already does this). The type adds a darker deck.
- **A clear game sky over a grey type** is fine. **A raining game sky over a clear type** never shows clear.

### Place

- **Biome bias on the roll:**
  - Deserts and badlands: Clear and Hazy, with dust and shimmer.
  - Swamps: Low overcast and mist.
  - Oceans and beaches: sea fog, Fair Cumulus in rows along the wind.
  - Mountains: the existing low morning cloud and afternoon towers, plus caps on the peaks.
  - Snowy: High fluff and sheet, a whiteout horizon on overcast days, sparkle in clear cold air.
  - Jungle: Building.

  The bias leans the roll; it does not replace it. The biome used is where the camera stands when the day begins, so
  walking into a desert does not change today's type. Local parts (mist, sea fog, shimmer) follow the camera's biome
  through `smooth()`, as `agFogMood` does.
- **Height:** above the low deck, the camera looks down on a cloud sea. Haze and mist thin with height.

### Small things (last stage, each optional)

- Dew on grass and leaves at dawn after clear damp nights.
- Frost tint on cold clear mornings in cold biomes.
- Puddles that dry over the hours after rain, from moisture, not only `wetness`.
- Wind strength as its own value, driving cloud speed, plant sway, wave height and fog drift together. It is calm at
  dawn, freshens in the afternoon and is strong around a change.
- Stars clearer on dry, clear nights and hidden by the sheet. A corona round the moon through a thin sheet.
- A rainbow opposite a low sun just after rain while the sky is breaking.

## Options (under Atmosphere, a new Weather screen)

| Option | Values | Default | Kind |
|---|---|---|---|
| `WEATHER_VARIETY` | 0 off (today's look), 1 mild, 2 full | 1 | mood |
| `WEATHER_LOCK` | 0 none, 1–8 one type | 0 | mood |
| `WEATHER_SPEED` | 0.5, 1, 2 (how fast changes come and go) | 1 | mood |
| `WEATHER_SEED` | 0–15 (a different run of days) | 0 | mood |
| `FOG_VARIETY` | 0–2 | 1 | mood |
| `CLOUD_VARIETY` | 0–2 | 1 | mood |
| `WEATHER_LAYERS` | on/off (the high and mid layers and the deck) | on | mood |

- At `WEATHER_VARIETY 0` every weather scale is 1 and every new layer is 0, so the result matches today's bit for bit.
- `-Dafterglow.weatherLog=true` logs the day, the type, the blend and the four memory values every 120 frames (as
  `exposureProbe` does). For unattended pictures, `screenshotOptions="WEATHER_LOCK=3"` already works.

## Stages

1. **A: the day plan on today's values.**
   - Builds: the roll, the transition table, the blend, the front's lead and the hour curves.
   - Drives: coverage, towers, near/far, wisps, fog density, Dawn Mist and Haze Clearing.
   - Adds the options and the log.
   - Changes no cloud code, so no Slang change.
2. **B: the air's memory.**
   - Moisture, warmth, dust and night clearness.
   - The after-rain look and dawn mist that depends on the night.
   - The game's rain ramp in and out.
3. **C: high streaks and the high sheet,** and their effect on sun and sunsets.
4. **D: mid ripples and the low deck.** Exposure and shadow softening under the deck.
5. **E: place.** Biome bias, sea fog, valley mist from the ground's height, peak caps, lid, shimmer.
6. **F: small things,** each one on its own.

Each stage leaves the pack in a usable state. Stage A alone already gives different days.

## Left to the builder

- The exact hash, the table's numbers and the transition table's weights.
- Whether the day plan fits in custom uniforms or needs a `core` helper.
- Layer heights, noise scales and how the halo is drawn.
- How valley mist knows low ground: Far Horizon's surface, the eased window, or the depth buffer alone.
- Whether stage B's memory moves into `weather_img` on Vulkan.

## How we'll know it works (checks in game, each against the commit before)

- With `WEATHER_VARIETY 0`, pictures match the commit before exactly, at two times of day and in rain.
- With `WEATHER_LOCK` 1–8 at noon and at sunset, by the lake, the eight types are each recognisable at a glance.
- Over ten in-game days at default speed: no visible cut at any hour, clear or fair days are the most common, and no
  type lasts more than three days running.
- A change seen from one spot over an in-game hour: the new sky comes in from upwind, and nothing pops.
- Rain then sun: within minutes of the rain stopping, the air is visibly clearer than before the rain. After a clear
  calm night, the next dawn has mist in the low ground; after a cloudy windy night, it does not.
- Rain over a Clear type closes the sky within a minute; rain over a Low overcast type changes little.
- Frame time at default quality, against the commit before, by the lake at 854x480 and on a GPU: stages C and D add
  no more than ~0.2 ms each.
- Unit tests (core): the roll is the same for the same day and seed; the blend is continuous across the switch hour;
  `WEATHER_VARIETY 0` gives all-ones scales; the slot count stays within 64; every type compiles in every dimension
  and without shadows.
- Device tests: `CloudMarchDeviceTest` still passes at every stage (A–C change no march code; D, if it touches the
  march, changes both copies).

Per the project's conventions, each stage's notes say which of these were seen in game, on a software Vulkan device
only, or covered by unit tests only.
