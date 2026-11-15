# Afterglow Default: weight for the far Cumulus

Date: 2026-11-14. Base: `ccr-496507b4-luzh9o` (7695d9a), which is `main` (65c84dc) plus the Cumulus clusters and
giants. Parent designs: `2026-11-05-afterglow-cumulus-day-sky-design.md` and
`2026-11-13-afterglow-cumulus-giants-design.md`. Their goals, anti-goals and constraints still stand; this document
adds to them. Style: Cumulus only (`CLOUDS 4`), where there are giants (Cloud Quality High and up) unless said.

This is the first of five pieces the user asked for on 2026-11-14, in this order (my call, agreed): 1 weight for the
far clouds (this), 2 structure in the near sky, 3 a high wispy layer, 4 light shafts, sun and sky that answer to the
clouds, 5 colour grade. Each gets its own design.

## Why

The user, of the giants: they "look great but don't carry the same gravitas you have with massive nimbus clouds in
real life, despite the size feeling good they feel too easy to make out / spot". Agreed in conversation: a far giant
reads as a clean cut-out that can be taken in at a glance, where a real one is half hidden and looms. And the user's
own point: "in vanilla Minecraft you don't get a large distant horizon line that covers the base of where the nimbus
clouds would be".

What the pack does today, against that:

- **No horizon.** The loaded land ends at the render distance and fades into the fog's colour; beyond it the sky's
  own colour runs on down. The clouds are cut at the level line (`layerSpan`: a ray going down from below the layer
  meets no cloud), so a giant ends on a line in mid-air with sky under it. The curve of the sky
  (`CLOUD_EARTH_RADIUS`) sinks the bases, but behind nothing.
- **The air is there, turned down.** `cloudAir` (`lib/clouds/march.glsl`) already thickens the air along level rays
  so the bases go first. Its rate was lowered on 2026-11-13 because the furthest banks were "pale ghosts": with no
  horizon to end on, more air only makes the whole cloud fainter.
- **Nothing in front.** A giant stands alone against clear sky. The clusters keep near and far apart on purpose, so
  little ever crosses a giant's face.
- **Shade that reaches one cloud.** Three far reads toward the sun (`CLOUD_LIGHT_FAR_READS`, about 1,050 blocks)
  stand in for the shadow map the giants design asked for. A giant shades itself, but a bank does not shade the bank
  behind it, and the lower half of a giant is not much darker than its head.

## Goals

1. **A horizon the giants stand behind.** Beyond the loaded world the ground carries on as a far, hazed surface out to
   the curve's own horizon. A far giant's base is behind it: the eye never finds where the cloud starts.
2. **Never the whole cloud at once.** Looking at a far giant, some of it is always withheld: the base by the horizon
   and the low air, part of its face by thin cloud crossing it, one flank by deep shade. The sunlit crown is the one
   part that is crisp and whole.
3. **Heavy below, bright above.** The lower half of a giant is clearly darker and lower in contrast than its head, in
   fair weather as well as in rain, and a bank in front shades the one behind when the sun is low.
4. **The same clouds.** Everything the giants design holds to stays: real clouds that can be flown to, crisp tops,
   no giant lost in haze.

## Non-goals

- Support for distant-terrain mods (Distant Horizons, Voxy). It would be the truest horizon; it is renderer work and
  a project of its own. Goal 1 must not get in its way: where real far land is drawn one day, the far surface gives
  way to it.
- The near sky's structure, the high wispy layer, light shafts and the grade: the later pieces.
- Anvils, rain shafts, storm cells of their own.
- Medium and lower Cloud Quality getting giants.

## Anti-goals (failure even if it technically works)

- **A fake floor.** The far surface reading as a plane or a wall: a hard line, a colour that differs from the far
  land's beside it, a seam or a pop where chunks load or the render distance changes, or anything showing through
  where land is.
- **A grey day.** Clear noon skies losing their blue low down, or the far land near the player getting hazier than
  it is now.
- **Pale ghosts again:** crowns dimmed along with the bases.
- **Clutter.** Thin cloud in front of the giants that reads as noise, as a flat sheet, or that hides the crowns.
- Everything in the parent designs' anti-goals, above all pops, bands when turning and a backdrop.

## Approaches

Considered for the horizon (the user's choice, 2026-11-14: the first, then the second if needed):

1. **Low air that takes the bases.** Found afterwards to be built already (`cloudAir`), and to fall short for the
   reason above. It stays, and is retuned once there is a horizon under it.
2. **A far surface drawn beyond the loaded world.** Chosen now, since 1 alone is what the user is looking at. Cheap
   (one ray against the curve per sky pixel), gives the clouds something to be behind, and lets the low air be made
   thicker without ghosts. It knows nothing of the real land, so it must stay featureless and take the far land's own
   colour.
3. **Distant-terrain mods.** A later project (Non-goals).

## How it works (my calls; the builder may change the details, not the behaviour)

### The far surface

- For a pixel with no land, the view ray is met with the curved ground at sea level (the clouds' own curve,
  `shellHits`). Where it hits, the pixel is ground: the haze's colour for that distance and direction
  (`hazeColorTo`), which at these distances is the air's colour with only a little of a ground tone under it (my
  call: a tone from the biome's water and grass colours the pack already has, a few per cent, so sea and land
  horizons differ a little).
- The clouds take that hit as the scene's distance, as they take land, so cloud beyond it is hidden and cloud in
  front of it (from high up) is drawn over it.
- The loaded land's fade at its edge goes to this same colour, so there is no line where the land stops. If that
  cannot be made seamless at short render distances, the surface starts further out and fades in; it must never
  show a join.
- The sun, moon and stars are hidden behind it as they are behind land. The sky's own low glows (golden hour band,
  twilight arch) end on it softly, not on a ruled line: the surface's edge is a few pixels of blend.
- All Cumulus qualities and the other cloud styles may have it (it is not cloud work); whether they do is the
  builder's call by cost and look, and it gets one option, **Far Horizon** (on by default), under the sky settings.
- Water reflections of the sky show it too, or the mirror gives it away.

### The low air, retuned

- With the surface in place, `cloudAir`'s low term is raised until a giant's lowest part at 8,000 blocks is nearly
  the horizon's colour while its crown keeps at least the brightness it has today. The rate along climbing rays is
  not raised.

### Thin cloud across the giants

- A giant cluster carries one or two thin shelves of cloud: flat, ragged-edged sheets a few tens of blocks deep at
  a third and two thirds of its height (heights and reach differ per cluster, from the cluster's own hash), wider
  than the giant on the downwind side, and thin enough to see the giant through. They are born, live and fade with
  the cluster, so they are things in the world like it.
- They are part of `cumulusDensity` for giant clusters, read from the cluster map and the noise already read there,
  so they cost no new texture reads away from giants.
- Not every giant has them (my call: about half), and none hides a crown.

### Shade

- The sky-light floor on a giant's lower part is lowered, and the far reads toward the sun count for more, so the
  lower half sits clearly below the head. In place of more reads, the cluster map gives a cheap estimate of the
  cloud between a point and the sun beyond the reads' reach (the map already holds how much cloud and how tall per
  cell), so a bank shades the bank behind it at a low sun. This is the giants design's shadow map in its smallest
  form; a full map stays for piece 4, which needs it for light shafts.

## Constraints

- **Cost.** Nothing here has a measured base: the giants' cost was never measured on a real card. The builder
  measures the base first (`.superpowers/sdd/clm.sh`, 1080p, High, giants in view) and keeps this work within 10% of
  it. The far surface alone must cost under 0.05 ms.
- **Only seen on a software renderer so far**, as all the giants work. The user's own machine is the judge; each
  part is behind a define so the user can be given a build with any one of them off.
- GLSL in the built-in pack; no dependence on the native passes.
- The Nether and the End: untouched.

## Left to the builder

- All numbers, the ground tone, the shelves' shapes, where in the passes the surface is drawn (the clouds are drawn
  in `deferred2` now), and how reflections get it.

## How we'll know it works (each against the commit before)

1. **Ground, noon, defaults, Cumulus at High:** the horizon is a soft line; far giants rise from behind it, their
   lowest part nearly its colour, crowns as bright as before.
2. **Render distance 8, 16 and 32, over land and at sea:** no line where the loaded land ends; no pop as chunks load.
3. **From 300 blocks up and from above the clouds:** the surface curves away, clouds lie over it, nothing shows
   through the land.
4. **Sunrise, sunset, night:** the low glows end softly on the horizon; the sun sets behind it.
5. **A giant with shelves:** reads as one cloud partly veiled; fly to it and through a shelf.
6. **Low sun, two banks in line with it:** the nearer shades the further.
7. **Far Horizon off, and each define off:** the picture matches the commit before.
8. **Cost table** at 1080p High, against the measured base.
9. **Rain, thunder, mountains, water reflections:** as before, with the horizon in the reflections.

## Built (2026-11-15): all four parts, compiled and checked by number; seen only on a software renderer

When this was built the game could not be started (the build did not configure there); it was looked at afterwards,
in six automatic pictures on llvmpipe (see "Seen in game" below). Every number below is the first one written
down, untuned. What was run: the pack's tests (`BuiltinPackTest`, by `javac` and the JUnit console, since Gradle
would not configure), and numeric checks of the surface's geometry and of `layerSpan` as GLSL in WebGL2
(`tools/cloud-preview/horizon-check.js`, cases A to G).

- **The far surface** (`lib/horizon.glsl`; the option **Far Horizon**, on by default, on the Atmosphere page). A
  shell at sea level (63, and never less than 4 blocks under the eye) on the clouds' own planet. `deferred2` draws it
  on sky pixels below its edge, under the clouds, over the sun, moon and stars; the edge is a blend 0.004 wide in the
  direction's height (some three or four pixels at 1080p). Its colour is the haze's with 6% of a dark ground tone
  (`(0.05, 0.075, 0.085)` of the sky's and sun's light) under it: it is given as much air as loaded land that far off
  gets, the land's fade at the loaded edge included, so it is never clearer than the land beside it. The plan asked
  for the haze alone, which at render distance 8 to 16 leaves the surface just past the land mostly bare ground
  tone, a dark ring; this design's own words ("a few per cent") decided it. The land's edge (`applyFog`) fades to the
  same colour where the surface lies behind it; under ground and from under water it fades to its own fog as before.
- **It is drawn only with Afterglow's own clouds** (Soft, Blocky, Cumulus): `deferred2` does not run with the game's
  clouds or none, and the surface is off there altogether (`HORIZON` in `lib/settings.glsl`).
- **Reflections do not show it.** Water mirrors the sky above the horizon, and the surface lies below it; a ripple
  that throws a reflected ray below level still shows sky there. Check 9's "with the horizon in the reflections" is
  not built.
- **The clouds sink behind it** (`layerSpan`, Cumulus with the surface on): from below the layer, a ray that goes
  down but passes over the surface's edge reaches the layer where the curve brings it down. From y 70 that is the
  0.9 degrees under level; a ray that meets the surface has no cloud.
- **The low air** (`cloudAir`, with the surface on): `1 + 5 * exp(-20 |dir.y|)`, from 2; below level the air behind a
  cloud takes the surface's colour. By the formula, at Fog Density 1 and 8,000 blocks a level ray loses 92 to 99% to
  the air; a crown seen 0.3 up loses under 1% more than before, one seen 0.1 up about 20% more. The 5 is the plan's
  number, not tuned against the crowns.
- **Shelves** (`CUMULUS_SHELVES`, where there are giants; `cumulusShelfAt`, `cumulusShelf`). About half the cluster
  cells carry one, half of those a second: at 0.28 to 0.40 and 0.58 to 0.72 of the giant's full height (not its local
  top, so a shelf stays level), `max(2% of that height, 24)` blocks deep, standing 0.3 of a cluster cell (some 380
  blocks) downwind, up to 0.35 dense, torn by the billows the cloud there reads (more holes toward its edge). They
  come once the giant has grown to its height, go as it sinks, and rain has none. Away from giants nothing more is
  read; near one, the cluster map once more per read, and past the giant's edge the billows where the cloud itself
  would not have read them. A scratch check over 16 by 16 cells of giants: 43% of the sky under some shelf.
- **Shade** (`CUMULUS_DEEP_SHADE`, where there are giants). The sky light's floor under a giant is 0.18, from 0.35
  (`cloudLightThrough`). `cumulusMassToSun` reads the cluster map three times toward the sun beyond the far reads
  (at about 2,300, 5,100 and 11,200 blocks) and counts giants standing in the way, at half the far reads' weight.
- **With Far Horizon off and the two defines removed, the compiled sources are those of the commit before** (every
  program, at five option sets, comments aside).

### Seen in game (2026-11-15), on llvmpipe only

Six automatic pictures at 854x480 on llvmpipe (software Vulkan), Cumulus, Cloud Quality 3, Near Clouds 0, Far
Clouds 2, render distance as the game's default, in a fresh hilly plains world, each about 120 s after joining:

- **Ground, afternoon, facing west, Far Horizon on and off:** hills close by hide the horizon, so the pair says little
  about the surface; they differ mostly in the clouds, which drift between launches. A haze-coloured sheet with a
  sharp vertical edge stands by the hill on the right in both: not from this work.
- **Ground, early afternoon, facing north:** a long bank of giants, grey shaded bases under bright crowns. No shelf
  stands out at that distance.
- **Ground, sunset, facing west:** warm low sky; haze-coloured sheets rise over the near hills, the same vertical
  edge on the right.
- **From y 300, afternoon, 12 degrees down:** past the loaded land the far surface is one flat grey-beige haze, with
  almost no ground in it: it reads as fog, not land. The loaded land ends in a whiter rim, brighter than the surface
  just past it: the ring this design set out to avoid, inverted (light, not dark). The giants' bases are very dark
  and flat from there.
- **From y 300, night:** stars show below the horizon line, where the surface should cover them.

Read from the pictures, not yet from the code: the land's edge seems to fade to a colour lighter than the surface
(the rim from above, and perhaps the vertical sheets by the hills); the surface's 6% of ground tone is too little to
read as ground from above; and the surface does not cover the stars at night, at least from y 300.

How the pictures were made (no file of this is in the repository): JDK 25 in `/opt/jdk25`, `JAVA_HOME=/opt/jdk25 sh
./gradlew build` (retry: Maven fetches fail now and then), `mesa-vulkan-drivers` for lavapipe, and `runClient` under
Xvfb (OpenGL finds no GLX visual there and the game falls back to Vulkan). A world must exist first:
`--quickPlaySingleplayer` does not make one, and the first launch stops on the welcome screen; both were got past by
clicking the menus with `xdotool` (a Creative world with commands on, `run/saves/afterglow-test`). Each picture is
then one launch with `--quickPlaySingleplayer afterglow-test` and the `afterglow.screenshot*` properties
(`AutoScreenshot`) added to `runClient`'s JVM arguments by a Gradle init script. The day runs on during the wait (120
s is 2,400 ticks), and a teleport is kept in the save: `execute positioned over motion_blocking_no_leaves run tp @s ~
~2 ~ YAW PITCH` puts the eye back on the ground.

Checks: 1 seen in part (giants from the ground; the horizon hidden by hills). 3 seen from y 300 only: findings above.
4 seen at sunset from the ground and at night from y 300: stars below the horizon. 2, 5, 6 and 9 not seen. 7: held by
the compiled sources, not by a picture. 8: not measured (no real card; `.superpowers/sdd/clm.sh` is not in the
repository); the surface's 0.05 ms and the 10% are unverified. Not checked either: the eye below sea level, in a cave
or under water; render distance 8 on a hill; from above the clouds; Fog Density 0 and 16; rain; motion along a shelf;
a flight through one.
