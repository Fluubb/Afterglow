# Afterglow Default: the Cumulus sky through the day

Date: 2026-11-05. Base: `main` (e763328 and later). Parent designs: `2026-10-21-afterglow-clouds-design.md`,
`2026-10-22-afterglow-clouds-c3-cumulus-design.md`, `2026-10-22-afterglow-clouds-c4-polish-design.md`. Their goals,
anti-goals and constraints still stand; this document adds to them. Style: Cumulus only (`CLOUDS 4`).

## Why

The user loves the far, massive Cumulus clouds and wants to be able to choose the sky they get: for example no clouds
near them, but massive clouds on the horizon. Today that can't be chosen. Cumulus is one field over the whole sky:
where towers grow is set by a slow world noise (`cumulusField` in `lib/clouds/cumulus.glsl`), and the horizon only
looks full of giants because many of them stack up there. Nothing tells near clouds from far ones, and the sky looks
the same at every hour.

The user's picture, in their words and as agreed in conversation:

- **For pure visual awe**, fewer clouds close by and more massive clouds far off.
- **Through the day:** mornings flatter, closer clouds, depending on the biome; **around noon** an even mix of near and
  far; **in the afternoon** the awe sky (few near, massive far); **in the evening** clouds further out and larger, that
  blend well with the sunset. All of it configurable.
- **A cloud you travel to stays.** "It shouldn't really change instantly... it should change a little, slowly falling
  and fading out to expand to a different cluster further away if you stay in the same place long enough, but if you
  go on purpose, you should be able to see them up close, keep a realistic decay and movement."
- **Big clouds form away from you.** "If a cumulus cloud is right above you it feels moody if you don't want it to be."
- **Evenings:** the pack already lights clouds by their height (`CLOUD_SUN_BY_HEIGHT`), so high clouds keep the sun
  after it has set for the ground; that should be used. And, configurably, clouds should avoid blocking the sun when
  it is on the horizon at sunset.

## Goals

1. **Clouds as things in the world with a life.** Cumulus clouds come in clusters, each with a fixed place in the world
   (drifting with the wind, as all clouds do today). A cluster builds, holds, then slowly sinks and fades, and new ones
   form elsewhere. A player standing still sees the sky change slowly over minutes, never all at once.
2. **Near and far set where new clouds form, not what happens to existing ones.** A cluster's birth is decided by the
   rules at the moment and place it is born (distance from the player then, time of day, biome, options). After that
   its life plays out on its own: travelling toward it, around it or away from it changes nothing about it.
3. **Big clouds form away from the player.** With few near clouds asked for, no massive cloud forms over the player;
   one only ends up overhead if the player travels to it (or turns Near Clouds up).
4. **The day's arc**, as default behaviour, shaped by the options below:
   - **Morning** (sunrise to mid-morning): more clouds close by, flatter (lower tops, wider), how many and how flat by
     the biome: wet and cold places more, hot and dry places fewer.
   - **Around noon:** an even mix of near and far.
   - **Afternoon:** the awe sky: few new clouds near, massive clusters forming far off.
   - **Evening:** clusters further out and larger, their tops keeping the sun after sunset (existing height-based sun).
5. **Clear Sun.** While the sun is low (sunset, and sunrise too: my call), clouds avoid forming in the line of the sun
   as seen from the player, so the low sun is framed by clouds rather than hidden behind one. Configurable, off to full.
6. **A full sky from the first frame.** After loading the world, reloading the pack, or a teleport, the sky is already
   populated (clusters at all stages of life), not empty and building up.

## Options (all under the Cumulus settings)

The user agreed to this set:

- **Near Clouds:** how many clouds form around the player, from none up to a full sky. Default: what the day's arc
  gives at 1.
- **Far Clouds:** how many massive clusters form on the horizon, and how big they get.
- **Cloud Day Cycle:** how strongly the time of day changes the mix, from off (the same mix all day: today's even sky)
  to the full arc above.
- **Clear Sun:** how strongly clouds avoid the low sun, off to full.

The day cycle moves the mix around what Near Clouds and Far Clouds set; it does not override them. "No near clouds,
massive far clouds" is Near Clouds at none and Far Clouds high, at any hour.

These are look ("mood") options where the builder can make them so (live while the slider moves, as the other cloud
look options are: `agCumulus`, `agClouds`). Ranges and steps: the builder's, in the style of the other cloud sliders.

## Non-goals

- Blocky, Soft and Vanilla clouds: unchanged.
- Cirrus or any second cloud layer.
- Thunderstorm cells with lives of their own: rain and thunder keep filling the sky as they do today.
- Saving the clusters across game launches or pack reloads (a fresh, full sky is seeded instead, Goal 6).
- The same clouds for every player in multiplayer.
- A physical weather model. The clusters only need to look and behave believably.

## Anti-goals (failure even if it technically works)

- **Pops and swaps.** A cloud appearing, vanishing or jumping in a frame, or the sky visibly re-dealing when the
  player turns, moves, teleports nearby, or the time is set. Births and deaths are slow fades and growth.
- **Clouds that react to the player's movement.** A cloud shrinking, fading or changing kind because the player came
  closer (a ring that follows the player). This is the one trap of "near versus far" and the design exists to avoid it.
- **A massive cloud forming overhead** when Near Clouds is low.
- **An empty or thin sky** after loading or teleporting.
- **The sun blocked by a cloud at the horizon** at sunset with Clear Sun on.
- **Far giants lost in haze.** Cumulus keeps its own distance fade (`CLOUD_FAR_FADE` over Cumulus Distance) and does
  not take the land's haze (change of 2026-11-05 in `cloudHaze`); this design must keep that.
- **Over budget** (below).

## Constraints

- **Cost:** Cumulus stays within its budget, 1.0 ms at 1080p Medium for all its passes (C4's figure). The per-frame
  work to keep the clusters must be small (my target: under 0.05 ms), and reading them must not add more than about
  one texture read per density read. Measure with `.superpowers/sdd/clm.sh` at 1080p (set `overrideWidth/Height` in
  `run/options.txt`, restore after) on a quiet machine, against a run on the commit before.
- **Existing options keep working** as overall settings: Cloud Coverage (overall cover), Tower Amount (the share of
  clusters that grow towers), Tower Height, Cumulus Size (the size of everything, clusters included), Turbulence,
  Cloud Wrap, Cumulus Distance (how far out clusters exist and are drawn). These are my calls on how the new options
  sit with the old.
- **Rain and thunder take over** as today: their cover terms in `cumulusDensity` stay global, over whatever the
  clusters give. The day's arc only shapes fair weather (my call).
- **Mountain weather stays:** the afternoon building over peaks (`mountainAfternoon`) and the morning hold-back
  (`mountainMorning`) apply on top of the clusters, and the low mountain cloud band (`lib/clouds/mountain.glsl`) is not
  touched.
- **Everything else C4 built keeps working:** low-resolution clouds with history and the upsampler, region reads
  against tiling, billows, the ground map and wrapping, reflections. Cluster changes are slow, so the history should
  not see them; if it does, that is a fault.
- **Engine:** the pack can already keep state between frames in images (`eased_img` holds eased world values; the
  coloured light keeps volumes) and run compute passes before a program (`<pass>_a..z.csh`, `begin*.csh`). Use these;
  any engine change is a last resort and must be argued in the plan.

## How the clusters work (my calls; the builder may change the details, not the behaviour)

- **Cells.** The sky is split into cells in wind space (so they drift with the clouds), each a few tower-widths across
  (at Cumulus Size 1 a tower's billows are 384 blocks wide; cells of about 1000 to 1500 blocks), scaled by Cumulus
  Size. Each cell holds at most one cluster: its kind (puffs or towers), strength, birth time, length of life, and a
  small offset so clusters don't sit on a grid.
- **State.** The cells out to Cumulus Distance round the player are kept in a small persistent image, updated once a
  frame by a compute pass. At 8000 blocks that is a few hundred cells. Cells leaving that area are forgotten; cells
  coming into it are seeded.
- **Births.** When a cell is empty (its cluster has died, or it has just come into the area and been seeded empty), it
  may start a cluster. The chance, kind and strength come from: the cell's distance from the player at that moment
  (near or far band), Near Clouds, Far Clouds, the day's arc (scaled by Cloud Day Cycle), the biome (morning), Clear
  Sun (the cell's bearing against the low sun's), Tower Amount and Cloud Coverage. Births are spread out in time
  (a random wait per cell), so the sky doesn't renew all at once.
- **Seeding** (Goal 6): a cell seen for the first time gets a cluster by the same rules, but at a random point of its
  life, so the sky starts full and mixed.
- **Life.** Build (cover grows, towers rise), hold, decay (the top sinks and the cloud thins), gone. My default for a
  massive cluster: about 8 to 15 real minutes from start to end at default settings, puffs shorter; the user said
  "realistic decay", so these may be tuned in game. Whether Turbulence speeds the life up is the builder's call.
- **Drawing.** `cumulusDensity` reads the cluster state for the point (blended smoothly across cell borders, so no
  cell edge shows) and uses it where it now uses the field's tower amount and cover swing (`cumulusField(...).x`
  and `.y`). The slow world noise stays for the shapes and region reads. Puffs belong to clusters too, so near puffs
  also follow Near Clouds.
- **Near and far bands.** Near: within about the render distance (never less than about 512 blocks), easing into far
  over a few hundred blocks; far: beyond that, out to Cumulus Distance. Measured across the ground from the player at
  the time of the birth.
- **Far clusters and the wind (the user's answer, 2026-11-05).** Clusters drift with the wind (about 2 blocks a second
  at default Cloud Speed, so 1,000 to 1,900 blocks over a big cluster's life). The user: "When Near Clouds is low, as
  long as you're relatively still, the far clouds should deform and fade out and be replaced before they approach too
  near." So a cluster's life is fixed at its birth to end (its decay done) before its path on the wind would carry it
  into the near band, as that band was round the player at the birth. Upwind births therefore get shorter lives, or
  form further out; downwind ones live their full length. How far "too near" is follows Near Clouds (at none, the
  whole near band). This is decided once, at the birth: a player who travels toward the cluster reaches it while it is
  alive, and it does not fade because they came (Goal 2).
- **Clear Sun (my call, from the builder check).** Clear Sun acts only on births, judged at the birth from the player's
  position then, never on clusters already alive (anything else would make clouds react to the player's movement).
  Because big clusters live many minutes and the sunset lasts only a minute or two of real time, the window is kept
  ahead of time: from the late afternoon (and before dawn for sunrise) no clusters are born in the bearings round where
  the sun will be low, whose lives would last into that time. The window's width grows with the option.
- **The clock (my call, from the builder check).** Lives run on the same clock as the wind (`cloudTime()`), so a
  cluster's age and its drift never disagree, and a stopped clock freezes the sky as it does today. A jump of that
  clock (a `/time set`, sleeping through the night) re-seeds the whole kept area by the rules of the new time, at
  random points of life (as Goal 6): after sleeping, the morning's sky, not the evening's. The jump already changes
  the light and moves every cloud today, so a fresh sky there is not a pop the anti-goals mean.
- **Shadows off (my call, from the builder check).** With Shadows off Cumulus keeps today's sky (as C4 left that path:
  the 2D fallback, no clusters). The cluster state and its pass may sit with the other Cumulus images and passes in
  `shaders.properties`.
- **Night.** Not discussed with the user. My call: the evening's clusters carry on and decay over the night, with few
  new births and an even mix, so the sunrise starts from a calm sky and the morning's arc builds from there.

## Left to the builder

- The exact image layout, which pass updates it, and how the cell blend is done.
- Ranges, steps and defaults of the four options (defaults should give the arc above with today's look at noon).
- The day's arc as numbers (tick ranges, how strongly each part pushes near and far), tuned in game.
- How the biome reaches the morning (the existing smooth biome uniforms and `agHot`/`agCold`, or a new eased value).
- Life lengths, and how the decay looks (sinking, thinning) within "slow and believable".

## How we'll know it works (checks in game, each with an on/off or before/after comparison)

1. **Standing still, fair weather, afternoon, Day Cycle full:** over several minutes the horizon's clusters change
   slowly; nothing pops; few new clouds form near; with Near Clouds at none, far clusters drifting toward the player
   deform and fade before they come near, and new ones replace them further out.
2. **Near Clouds at none, Far Clouds high, at noon:** no cloud forms overhead; massive clusters on the horizon.
3. **Fly to a far tower** (spectator), then circle it: it is still there when reached, and is not smaller for having
   been approached.
4. **Teleport far away, and reload the pack:** the sky is full from the first frames.
5. **Sunset with Clear Sun off, then on,** facing the sun: on, the sun is clear and framed; off, as today.
6. **Morning in a swamp and in a desert:** more, flatter near clouds in the swamp; fewer in the desert.
7. **Rain and thunder:** the sky fills as today.
8. **Mountains in the afternoon:** towers still build over the peaks; the dawn band still shows.
9. **Cost table** at 1080p Medium and High, against the commit before.

The test world was regenerated after 2026-10-23: the old ground-level spots in `.superpowers/sdd/cl.sh` now land
inside terrain; use spectator views (for example `tp @s -860 150 332`), and `spreadplayers` for a ground view.

## Built (2026-11-13), seen in game only on a software renderer

Plan: `docs/superpowers/plans/2026-11-13-afterglow-cumulus-clusters.md`. Code: `lib/clouds/clusters.glsl` (cells, rules,
`clusterAt`), `shadowcomp8.csh` (keeps the clusters), `cumulusDensity` and `cumulusHeightIn` (draw from them), the four
options (`agCloudMix`) and `agHumid`.

- The pack compiles and the core suite passes with every Cloud Quality, Cloud Resolution, preset, with Shadows off,
  and in the Nether and the End.
- **Seen in game on llvmpipe (software Vulkan) at 854x480, High, by automatic screenshots only**, each about 100 s
  after a fresh seeding: noon from below and from 2,500 blocks up; sunset facing west with Clear Sun 1; Near Clouds 0
  with Far Clouds 2 from below and above. They show clusters with clear air between, a sky about as full under a
  cluster as the commit before, the low sun clear and framed, and with Near Clouds 0 a clear hole round the player
  with a bank beyond it.
- **Not done:** anything over time (pops, lives playing out, the wind rule, flying to a tower, the history), the day's
  arc at other hours, biomes, rain and thunder, mountains, reflections, and every cost measurement. The plan's steps
  for those are still to do on a real graphics card.
- Numbers changed from the plan after the first pictures, which showed an almost empty sky:
  - the cluster's cover term is `-0.3 + smoothstep(0.1, 0.45, c) * (0.27 + 0.13 * c)` (was `-0.4 + 0.55 * c`): a
    cluster is a patch of cloudy sky with a firm edge, not a tent that only shows at its peak;
  - a cluster's cover at birth is 0.7 to 1 (was 0.5 to 1), and a try succeeds with chance `0.8 * amount` (was 0.55);
  - Clear Sun only refuses births further than 1,500 blocks out (nearer clouds stand above a low sun), in a window
    of 20 degrees times the option plus `atan(0.5 * cell / dist)` (was 30 and 0.7), and does not count a cluster's
    last 15%. As first written it emptied a wide wedge of the sky, and most of it near the player, from noon on:
    cluster lives (4 to 15 minutes) are a large part of a 20-minute day, so "ahead of time" is most of the day.
- Differences from the plan: water reflections read the clusters too (they draw Cumulus through `cumulusDensity`, and
  would otherwise show clouds that are not there); in rain the slow noise's towers come back with its cover, not the
  cover alone. Each cluster carries a size for the giants design (`2026-11-13-afterglow-cumulus-giants-design.md`),
  which nothing draws yet.
- Known and left: late in the hundred days of the cloud clock a float holds it only to about a second, so lives (like
  the wind already) move in steps of that size; the camera exactly on a cell border could, for a frame, place the
  window one cell apart in the pass and in a reader. Some pictures on llvmpipe had a black rectangle over part of the
  frame (one before Cumulus was switched on, one at sunset); what draws it is not known.
