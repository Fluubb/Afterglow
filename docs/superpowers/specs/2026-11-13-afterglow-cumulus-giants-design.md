# Afterglow Default: giant Cumulus at real scale and distance

Date: 2026-11-13. Base: `main` (b76d58d and later). Parent designs: `2026-10-21-afterglow-clouds-design.md`,
`2026-10-22-afterglow-clouds-c3-cumulus-design.md`, `2026-10-22-afterglow-clouds-c4-polish-design.md`, and
`2026-11-05-afterglow-cumulus-day-sky-design.md` (the clusters; designed, not built). Their goals, anti-goals and
constraints still stand; this document adds to them. Style: Cumulus only (`CLOUDS 4`).

## Why

The user sent three photos of real clouds and asked for the built-in Cumulus "to look more similar to these, with huge
scale and distance". The photos are not in the repository (they show a street with people and number plates; the user
may add them to `docs/superpowers/specs/` if they wish). What they show:

- **Street, far bank.** A bank of towering cumulus on the horizon behind a city street, the sky overhead clear. It
  stands about 8 to 10 degrees tall. Its tops are crisp cauliflower: big rounded lobes carrying smaller lobes carrying
  smaller ones, hard-edged against the blue. The sunlit tops are cream-white; the shaded sides and the underside are
  the exact blue-grey of the sky behind, so the lower third melts into the air and the base is never seen (it is below
  the horizon and the haze).
- **Rooftops, middle distance.** A line of medium cumulus above apartment blocks. The heads lean downwind; the upwind
  side is firm and bright, the downwind side trails off in soft wisps. Bases are flat, grey-blue. Thin cirrus streaks
  cross the sky above them.
- **From an aircraft, above.** A packed deck of small rounded cells reaching to the horizon, with clumps of towers
  standing out of it, lit from the side so every cell has a bright face and a shaded one. Cirrus streaks above.

What the pack does today, against that:

- **Scale.** A tower is at most 150 blocks tall (`cumulusTop`) on a column 384 blocks wide (`4 * cumulusFeature()`),
  drawn to 4,000 blocks by default and 8,000 at most (`CUMULUS_DISTANCE`). At 4,000 blocks that tower stands 2 degrees
  tall: a quarter of the photo's bank. The horizon only looks full because many small towers stack up there.
- **Far detail.** `cumulusDensity` gives each part of the shape up to its average once the march's reads are further
  apart than it (`puffFade`, `towerFade`, the billow octaves). That is right for a march of 16 to 40 steps, but it
  means far clouds are soft where the photo's are at their crispest.
- **Shape.** One threshold on value noise, with three octaves of bumps from 48 blocks down. Nothing larger than the
  tower's column gives a tower its lobes, and nothing leans.
- **Light.** The reads toward the sun reach 45 blocks times 2.2 (`cloudDepthToSun`, `CLOUD_LIGHT_REACH`): about 100
  blocks. A cloud a kilometre across would be lit flat, with no dark base and no shade from its neighbour.
- **Air.** Far clouds are mixed toward the sky's colour as a whole (`marchClouds`, `CLOUD_FAR_FADE`), bright and dark
  parts alike, so the cream tops go blue with the shadows.

## Order (the user's choice, 2026-11-13)

Giants that can form over the player are the "moody" sky the user ruled out on 2026-11-05. The cure is the cluster
system of the day-sky design: clouds are born by rules that know how far from the player they are, then live their own
lives. So:

1. **Clusters first:** build `2026-11-05-afterglow-cumulus-day-sky-design.md` as written, with the one addition in
   "What the clusters must carry" below.
2. **Then this design** on top of it, in the stages under "Stages".

Each is its own plan and its own branch. This document is the design for step 2 and the addition to step 1.

## Goals

1. **Giants on the horizon.** Far clusters grow towers roughly 800 to 1,500 blocks tall on columns 1,500 to 3,000
   blocks wide (at Cumulus Size 1, Tower Height 1, Far Clouds at its default), and are drawn out to 12,000 to 16,000
   blocks. From the ground a bank of them stands 6 to 10 degrees tall, with its base behind the horizon.
2. **Crisp at any distance.** A far tower's outline shows its lobes down to what a screen pixel covers there. It does
   not soften with distance for any reason but the air (Goal 5).
3. **Cauliflower.** A giant is built of lobes at every size from its column down to the smallest billow, each rounded
   and creased where it meets the next. Tops and sunward sides are firm; bases and the downwind side are worn and
   wispy. Heads lean downwind as they rise.
4. **Light with depth.** Sunlit faces bright, bases and shaded sides dark, by an amount that depends on how much cloud
   really lies toward the sun, across the whole cloud and from one cloud to the next.
5. **Air that reads as distance.** With distance the shaded parts of a cloud go to the sky's colour first, and the
   sunlit parts keep their brightness and warm slightly (cream, then peach near the horizon). A thicker band of haze
   lies low on the horizon and takes the bases.
6. **Still real clouds.** A giant is a thing in the world. The player can travel to it, fly round it, through it and
   over it, and it is the same cloud all the way (day-sky Goal 2). Near puffs keep today's size and look.

Optional, each a stage of its own, built only if the user asks after seeing 1 to 6:

7. **A cell deck:** a cover kind that packs the layer with small rounded cells (the aircraft photo), for the view from
   above and for overcast days.
8. **Cirrus:** thin flat streaks high above the Cumulus. This was a non-goal of the day-sky design; it is listed here
   because two of the three photos have it.

## Non-goals

- Blocky, Soft and Vanilla clouds, and the low mountain cloud band: unchanged.
- Anvils, rain shafts and storm cells. Rain and thunder keep filling the sky as they do today.
- A physical model of convection. The giants need only look right.
- Clouds casting shadows on the ground and water beyond what the pack does today. (The shadow map of stage C makes
  this possible later; it is not part of this design.)

## Anti-goals (failure even if it technically works)

- **A giant over the player** who did not travel to it, with Near Clouds low. (This is why clusters come first.)
- **A backdrop.** Far clouds that are a painting: that slide with the camera, cannot be reached, or change when
  approached. Anything drawn from a kept picture of the far sky (stage B) must be indistinguishable from the march
  where the two meet.
- **Soft far clouds.** The horizon's bank reading as fog or blobs.
- **A seam** where near cloud meets far cloud, in shape, in light or in time (one part lagging the other when the
  camera turns or the time is set).
- **Flat white giants**, or giants gone wholly blue with distance.
- **Today's sky made worse.** With Far Clouds at none the sky must look and cost what it does after the cluster work.
- **Giants swimming:** lobes crawling or boiling at a speed that gives away the scale. Big lobes change slowly; a
  giant's outline should hold for many seconds.
- Everything in the parent designs' anti-goals, above all pops, tiling, and bands when turning.

## Constraints

- **Cost.** Medium keeps its budget (1.0 ms at 1080p for all Cumulus passes) and keeps today's scale: giants are for
  Cloud Quality High and Ultra, where the user has already chosen to pay. My targets, to be confirmed by measurement
  and brought back to the user if missed: High 2.0 ms, Ultra 3.5 ms at 1080p, with giants in view. Measure with
  `.superpowers/sdd/clm.sh` as the parent designs say.
- **Only where the noise volume is** (`CUMULUS_NOISE_3D`: the pack's images and the shadow pass on). The fallback
  march (no images, or Shadows off) keeps today's sky, as it does for clusters.
- **Float precision.** The planet's radius is 60,000 blocks and the layer will be up to 2,000 deep and 16,000 out;
  `shellHits` is already written for this, and anything new must be too.
- **The curved sky stays** (`CLOUD_EARTH_RADIUS`). It is what hides the bases: a base at height 192 drops below the
  horizon at about 4,800 blocks from a player on the ground, a top at 1,500 not until about 13,000.
- **Existing options keep their meaning.** Tower Height scales giants as it scales towers. Cumulus Size scales
  everything. Cumulus Distance gains choices up to 16,000 (`layerSpan` already stops at 16,000). Cloud Thickness stays
  the puffs'.
- **C4's machinery stays:** low-resolution march with history and the upsampler, region reads against tiling, the
  ground map and wrap, reflections, lightning, alpenglow by height (which giants will show far better than towers do).
- **The Slang foundation** (`2026-11-12-afterglow-slang-foundation-design.md`) is being built at the same time. This
  work is GLSL in the built-in pack, as the clouds are today. It must not depend on the native passes, and should not
  be ported as part of this.

## What the clusters must carry (the addition to the day-sky design)

The day-sky design gives each cell a kind (puffs or towers) and a strength. Add a **size**: how large the cluster's
towers are, from today's (1) up to giant. It is set at birth by the same rules as the kind: near births get 1; far
births get more, by Far Clouds and by the day's arc (afternoon and evening the most). Until this design is built the
size is carried and not drawn (everything draws at 1), so the cluster plan needs no march changes for it.

The cluster image is also the **map** stages B and C read: per cell, how much cloud and how tall. The cluster plan
should lay the image out so it can be read with a sampler from the march (it needs that anyway, for drawing).

## How it works (my calls; the builder may change the details, not the behaviour)

### Stage A: scale

- `cumulusTop` takes the cluster's size: the top rises from 150 blocks toward about 1,200 (times Tower Height), and
  the column's width from 4 to about 24 billow cells. `cumulusLayerTop` follows.
- The dome and cover terms in `cumulusDensity` are written for heights as a share of the local top, so they carry
  over; the top fifth's fade and the base's flat cut stay.
- More steps where the layer is deep: the step count follows the path's length inside the layer as it does today, but
  the cap rises with quality (High and Ultra), and reads are spent by the map (stage B) rather than evenly.
- Cumulus Distance: add 12000 and 16000. The far fade (`CLOUD_FAR_FADE`) keeps its shape.

On its own this stage gives large soft clouds. It is the base for B and C and is not meant to ship alone.

### Stage B: crisp far clouds

Three parts:

- **Skip empty air.** Before marching a ray, walk the cluster map along it (a few coarse reads) to find the spans
  where a cloud can be: where the ray is below the local top of a cell that has cloud. March only those spans, so the
  steps land inside clouds and are close enough together that `cumulusDensity` keeps its detail there.
- **Sharpen at the edge.** Where a step finds the first cloud, step back and halve toward the surface a few times, so
  the outline is found to within a pixel's reach rather than a step's.
- **The far sky kept between frames.** Far clouds move on screen only by the wind and the boiling, a pixel in many
  frames. The existing history (`lib/clouds/temporal.glsl`) reprojects by the cloud's distance already; for clouds
  past a few thousand blocks let it lean on the history far more (a low share of new march per frame), so the steps
  of many frames add up to a fine march. My call: try this first, since it is a change of weights in what exists. Only
  if that is not enough, keep the far field in a separate panorama (a picture of the whole sky round the player,
  refreshed a part each frame). The panorama is the "backdrop" anti-goal waiting to happen and must earn its place.

`cumulusDensity`'s fades by step size stay, but the size they compare against becomes the larger of the step and what
a pixel covers at that distance, so nothing finer than a pixel is drawn and nothing coarser is thrown away.

### Stage C: shape and light

- **Lobes at every size.** Between the column and today's billows add octaves of the rounded cellular noise the
  volume already has (its y, z, w channels), read at the scales in between (for a 2,400-block column: about 800, 400,
  200, 100 blocks), each moving the edge by an amount in proportion to its size. The region reads (`cumulusRegion`)
  apply to every one of them, against tiling.
- **Firm above, worn below and downwind.** The wear already eases off with height; make it also follow the side: more
  on the side the wind blows toward, almost none on the sunward top.
- **Lean.** The shapes are read at a place moved downwind in proportion to the height above the base (a block or two
  across for every ten up, by Cloud Speed), so heads lean.
- **Slow big lobes.** The boiling's speed falls with the size of the lobe it moves.
- **Light across the whole cloud.** A shadow map of the clouds: a small top-down image over the drawn area (my call:
  256 or 512 square), each texel holding how much cloud lies toward the sun above a reference level, built from the
  cluster map and the large shapes only (column and first lobes), refreshed a slice each frame by a compute pass.
  `cloudDepthToSun` adds what the map says lies beyond its own reads. The near reads keep giving the fine shading of
  lobe on lobe (`CLOUD_LIGHT_DETAIL_READS`).
- **Darker bases.** With real depth above them the bases darken by the light's own sum; the sky-light term
  (`mix(0.35, 1.0, v)`) may need its floor lowered for giants.

### Stage D: air

- In `marchClouds`, in place of one mix toward the sky's colour: the cloud's light is dimmed along the way (a little
  more in blue than in red, so far highlights warm), and the air's own light is added over it by how much air lies
  between (so shadows fill with sky first). Both from the sky model the pack has (`sunTransmittance`, `skyColor`,
  `hazeColorTo`), so the result meets the sky's colour at the far fade as it does today.
- A haze band: more air low down, so the part of a far cloud near the horizon is taken more than its head.
- The day-sky design's anti-goal holds: far giants are not lost in haze. The band takes bases, not heads.

### Stages E and F (optional): cell deck, cirrus

Left undesigned until the user asks for them.

## Options

- **Far Clouds** (from the day-sky design) is the one control for giants: how many far clusters form and how big they
  get. At none, no giants.
- **Cumulus Distance:** choices up to 16,000.
- No new options otherwise (my call): Tower Height, Cumulus Size, Turbulence and Cloud Quality already cover it. The
  builder may add one if tuning in game shows a real need, and should say so.

## Left to the builder

- All the numbers above (heights, widths, octave amounts, lean, the map's size and refresh), tuned in game against the
  three photos as described under "Why".
- The layout of the shadow map and which pass builds it.
- How the span walk and the edge refinement share the step budget at each quality.
- Whether the far history weights are enough or the panorama is needed, with the measurements that decide it.

## How we'll know it works (checks in game, each against the commit before)

1. **The street photo.** Standing on the ground at noon, Near Clouds low, Far Clouds high, facing away from the sun's
   side: a bank on the horizon 6 to 10 degrees tall, crisp lobed tops, cream highlights, blue-grey lower parts melting
   into the sky, no base in sight, clear sky overhead.
2. **Fly to it** (spectator, about 10,000 blocks): the giant grows steadily, never changes kind or shape on the way,
   no seam passes over it, and from beside it it towers over the player with lobes of every size. Fly round and over
   it.
3. **The rooftop photo.** Middle-distance clouds with leaning heads, a firm side and a wispy side, flat grey bases.
4. **Turn the camera fast** with giants in view: no bands, no smearing or lag of the far clouds against the near.
5. **`/time set`** and a teleport: the far sky is right within the frames the history already takes today.
6. **Sunset:** a giant's head keeps the sun after the ground and the puffs have lost it.
7. **Far Clouds at none:** the picture and the cost table match the commit before (after clusters).
8. **Medium:** today's scale, within 1.0 ms.
9. **Cost table** at 1080p for Medium, High and Ultra, giants in view, against the commit before.
10. **Rain, thunder, mountains, reflections in water:** as before.

## Built so far (2026-11-13): stage A only, seen only on a software renderer

- **Scale** (`CUMULUS_GIANTS`: clusters, Cloud Quality High and up). A far tower cluster's size (2 to 6 by the hour,
  times Far Clouds, at most 8; full only some 2,500 blocks beyond the near band) multiplies its towers' height, and
  its body is a column sixteen billows wide carrying the tower columns and billows as lobes (`cumulusDensity`).
  `clusterAt` gives towers as a plateau with steep sides and the towers' own size right across a cluster: blended
  plainly, a giant came out as a peak.
- **A second march stretch** (`marchClouds` with two spans, `lib/clouds.glsl`): the low layer as before, and the deep
  layer above it (`cumulusLowTop` to `cumulusLayerTop`) in steps of its own, the nearer first. With Far Clouds 0 the
  deep layer has no height and is not marched.
- Seen at 854x480 on llvmpipe, afternoon, Cumulus Distance 8000: with Near Clouds 0 and Far Clouds 2 a bank with
  rounded heads stands about 15 degrees over the horizon; at the defaults the far clouds are a low line.
- **Not built:** stages B (crisp far clouds), C (lobes at every size, lean, light across the cloud) and D (air). The
  giants are soft, their shading is blotchy (the sun reads reach about 100 blocks into a cloud over a thousand
  across), and nothing about cost has been measured. Cumulus Distance has no choices past 8000 yet.

## Built (2026-11-13): stage B, crisp far clouds, seen only on a software renderer

- **A march whose steps follow the clouds** (`CLOUD_ADAPTIVE`, Cumulus at High and up; `marchSpan` in
  `lib/clouds/march.glsl`). Where there is cloud the reads are a fine step apart (about a pixel and a half's span
  there, at least 12 blocks), and that fine step, not the stride, is what `cumulusDensity` fades its detail by. Through
  clear air the stride grows: to four fine steps where a cloud could still be met, and to 600 blocks where
  `cumulusEmpty` says none can be (above the local top, below the base, or between clusters). A read that finds cloud,
  or air that could hold it, after a long stride goes back and comes on finely. At most three times the level's steps
  are read; over the second half of them the fine step widens so a long path still reaches its end.
- This stands in for the design's span walk and edge refinement. The far-history weights and the panorama were not
  needed for the pictures and are not built.
- Seen at 854x480 on llvmpipe, afternoon, Near Clouds 0, Far Clouds 2, Cumulus Distance 8000: far banks show lobes on
  lobes with light and shade on each, where stage A alone was a blur.
- **Not checked:** motion (the strides land differently each frame and rely on the history to blend: shimmer, crawl
  or bands when turning would show only on a real card), the cost (up to three times the reads per ray on High and
  Ultra), near clouds seen from inside, rain. Medium is unchanged.

## Built (2026-11-13): part of stage C, light across the cloud and the lean; seen only on a software renderer

- **Light across the whole cloud** (`CLOUD_LIGHT_FAR_READS`, where there are giants): after the reads toward the sun
  that end about 100 blocks out, three more go on, each 2.2 times as far as the last (to about 1,050 blocks), seeing
  only the cloud's broad mass, and what they find dims the light at 0.12 of the weight of cloud close by. This stands
  in for the design's shadow map, which is not built: it costs three density reads per lit read instead of one
  texture read, and reaches one giant and its near neighbour, not the whole sky.
- **Lean:** the shapes are read 0.3 blocks downwind per block above the base, times Cloud Speed.
- Seen as in stage B: a giant has a bright sunward top and a dark blue-grey far side and base.
- **Not built from stage C:** lobes at the sizes between the giant's body and the tower columns, wear that follows
  the side (firm sunward, wispy downwind), boiling slowed for big lobes. Stage D (air) is not built.

## Built (2026-11-13): stage D, air; seen only on a software renderer

- **`cloudAir`** (`CLOUD_AIR`, all Cumulus, every quality; `lib/clouds/march.glsl`) takes the place of `cloudHaze` and
  of the far mix toward the sky's colour. The air takes light out along the way, blue more than red (0.7, 0.9, 1.25
  of the old rate), and adds the colour of the sky behind the cloud (the haze's grey in rain). Along rays near level
  it is up to 3.5 times as thick (`1 + 2.5 * exp(-12 |dir.y|)`), less from high above the clouds. The fade to nothing
  over the last 15% of Cumulus Distance stays.
- Seen as in stage B: bases melt into the sky at the horizon where they ended on a line, shaded sides are the sky's
  blue, tops stay bright; near sunset a bank beside a clear sun is lit warm.
- This changes Medium's look too (the same air), though not its cost. Not compared against the anti-goal "far giants
  lost in haze" at Fog Density above 1, nor in rain.

## Defaults tuned (2026-11-13), on the same software renderer

- Cumulus Distance defaults to 8000 (was 4000) and has 12000 and 16000 as choices: at 4000 the giants reached their
  full size only where the clouds already fade out. Not seen at 12000 or 16000.
- A giant reaches its full size 1,500 blocks beyond the near band (was 2,500), and half the far clusters grow towers
  at Tower Amount 1 and Far Clouds 1 (was a third).
- Seen at Near Clouds 1, Far Clouds 1, afternoon: a giant bank reaching to the horizon beside ordinary near clouds.
- **The presets do not show any of this.** Every preset uses Blocky clouds, and High sets Cloud Quality to Medium;
  giants, the crisp march and the far light need Cumulus chosen and Cloud Quality at High or Ultra. Whether Medium
  should get giants, or a preset Cumulus, is the user's call.

## Built (2026-11-13): the rest of stage C's shape; giants moved out; seen only on a software renderer

- **Lobes eight billows wide** between a giant's body and its tower columns (`cumulusDensity`).
- **Firmer toward the top:** the edge's softness (`spread`) falls to 0.6 of itself over the upper half of a cloud.
- **Wear on the trailing side:** where more cloud lies half a billow upwind of a point than at it, the wear is up to
  1.9 times as strong; on the side the wind comes from it eases to about half. One more read of the volume at the
  edges that are worn.
- **The fine step near the eye is 6 blocks** (was 12), so near edges are drawn about as sharp as the old march drew
  them.
- **Giants moved out.** The near band is `max(far, 512)`, which is 512 blocks at every render distance up to 32
  chunks, so "beyond the near band" began under 1,000 blocks away and a giant grew almost overhead: one picture was
  a dark ceiling from horizon to horizon. No giant now grows within 1,000 blocks of the near band, and the full size
  is reached 3,500 beyond it (about 4,000 blocks from the player). Ordinary tower clusters can still stand overhead
  at Near Clouds 1, and from below a dense one is a dark, plain ceiling; not looked into.
- Not built: boiling slowed for the big lobes (the big shapes only drift and warp slowly as it is).

## Fixed (2026-11-13): close giants cut into lines (the user's report from a real machine)

The user ran the branch on a Mac: far clouds fine, but close giants "look like they clip when you move, especially
vertically, and when they warp / change shape / degenerate... clipped into lines slightly".

- **Reproduced** with `-Dafterglow.testMove` and a burst: level with a near giant, its top was one straight
  horizontal line. A giant's cover is so full that the towers' dome (0.3 h^3) left it solid right up to the local
  top, so the top's fade showed as a flat lid; and as a cluster decays its top scale sinks, bringing the lid down
  through the cloud like a blade.
- **Fix:** a giant's dome is `0.12 h + 0.5 h^2`, which climbs past anything the shapes reach, so each head rounds off
  at its own height below the top. Sizes raised to make up the height lost (3 to 8 by the hour, at most 11).
- **Also:** where the march follows the clouds (High and up) the layer is marched as one stretch, at most five times
  the level's steps, instead of a low and a high stretch joined at `cumulusLowTop`, where a faint line could show
  part-way up a giant. The two-stretch march is no longer used at any quality (giants need High).
- Seen after the fix, moving up past a near giant: a top of rounded heads at different heights. Whether this is all
  of what the user saw is for the user to confirm; grain on near giants while moving is still there in the stills.

## Flat bases for giants (2026-11-13), the user's report: "a little too bubbly at the bottom"

Over a giant's lowest eighth the shapes are read at the height of that eighth's top, so the body comes straight down
to the base with no lobes underneath, and a giant's wear no longer grows toward the base (0.35 throughout, where
other clouds go from 1 at the base to 0.3 at the top). Seen from above the base on the software renderer: a straight
flat underside with the billows above it. Not seen from directly below a giant.

## Scale and settings (2026-11-13), the user's ask; seen only on a software renderer

The user: "letting users adjust so they can even have no closer clouds at all. By default, the clouds should feel
pretty massive, but the far ones, even more so, where it becomes hard to actually give them a sense of scale or depth."

- **Two options more** (mood, `agCloudMix2`): **Near Distance** (0 the render distance, 512 to 6000 blocks; default
  1000) is how far round the player counts as near, so Near Clouds 0 clears the sky that far; **Giant Size** (0 to 2,
  default 1) is how big the clouds beyond it grow. Far Clouds now only sets how many form there.
- **Sizes.** Near towers are 1.5 times a plain tower. Beyond the near band: no giant within 500 blocks of it, the
  hour's size (4 to 9; 6 with Cloud Day Cycle 0) 2,500 beyond it, then growing with the distance to 3.2 times that by
  11,000 blocks, at most 30 (4,500 blocks to the local top; heads round off at about two thirds of it). The growth
  has to outrun the distance and the curve of the sky (`CLOUD_EARTH_RADIUS` 60,000: a cloud 8,000 blocks off has lost
  533 blocks behind the horizon), or the far banks look smaller than the near ones, as they did at first.
- **Near towers stand apart:** their cover bonus is 0.03 (a giant's stays 0.12). Packed like a giant, taller near
  towers made one dark ceiling at the default options.
- **Slower giants:** their small shapes rise at 0.4 of the pace, and clusters of size 8 and up live twice as long.
  The small billows on a giant are 1.6 times as strong.
- **Air:** the rate is 0.0003 (was 0.00045) and the low air is `1 + 2 exp(-20 |dir.y|)`: at the first values the
  furthest banks were pale ghosts. The sun-by-height on clouds stops rising 600 blocks above the base.
- **Cumulus Distance defaults to 12000** (was 8000).
- Seen, afternoon: at the defaults separate massive towers with sky between and no ceiling, banks beyond; with Near
  Clouds 0 and Near Distance 3000 a clear sky and a pale wall of cloud about 7 degrees tall on the horizon.
- **Not checked:** cost with a layer up to 4,500 blocks deep and drawn to 12,000; anything in motion; Giant Size and
  Near Distance at other values; Cumulus Distance 16000; sunset, morning, night, rain.
