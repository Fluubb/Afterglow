# Changelog

What changed for players, newest first. Developers: add a line under **Unreleased** for anything a player would
notice; a release moves those lines under its version (see `CONTRIBUTING.md`).

## [Unreleased]

### Changed
- Afterglow Default renders at full resolution in every preset: Potato, Low and Medium keep Render Scale at 1.0
  (they used 0.5, 0.67 and 0.75). It can still be lowered by hand.

### Fixed

- Pack settings with three values or fewer (such as Volumetric Light, Block Shadows, Screen Reflection Steps) are
  now buttons, not sliders: a click steps to the next value and rolls over from the last to the first, and a
  right-click steps back one.

## [0.1.0] - 2026-12-11

### Added
- Dynamic weather in Afterglow Default: each in-game day has a weather of its own (clear, fair, high fluff, hazy,
  building, grey sheet, overcast or unsettled), changing over a few hours with the new clouds coming in from upwind.
  The air remembers rain, dust and clear nights: crisp deep-blue air after rain, mist at dawn after a clear calm night,
  a milky horizon after dry days. Grey days grey the sky and soften the sun. High cirrus streaks and veils come with
  some days (a faint halo round the sun under a full veil) and catch the colours of sunset; **High Cloud** turns them
  off. The game's rain closes the sky in about a
  minute. Settings under Atmosphere > Weather (Weather Variety Off keeps the old look).
- Cumulus in Afterglow Default sit lower at dawn and climb through the day (about 64 blocks by early afternoon),
  higher on hot dry days, lower in humid air and in rain. **Cloud Base Rise** (Cumulus settings) sets how far; 0 keeps
  one height all day.
- Cumulus in Afterglow Default: no thermals at dawn, the morning's puffs come from two game hours after sunrise, and
  near clouds flatten and spread toward evening (giants unchanged). **Cloud Day Cycle** 0 keeps the noon look all day.
- Cumulus in Afterglow Default cast soft shadows on the ground and water in the sun, darker under towers. They fade
  as the sun gets low and in rain. **Cloud Shadows** (Cumulus settings) sets how dark; 0 turns them off.
- The tallest far Cumulus giants in Afterglow Default stop at one height, as storm clouds stop at the tropopause, and
  spread a thin, streaked anvil of ice downwind from there, thicker in thunderstorms. **Anvils** (Cumulus settings)
  sets how dense; 0 lets the giants grow to their full height with no anvil. Cloud Quality High or Ultra.
- The far Cumulus giants in Afterglow Default are drawn as storm towers: a broad stem that stays broad up to the
  anvil's height, alone or among other towers, built of large smooth masses instead of a cone of small bumps, and as
  full on a thin day as on a cloudy one, with crisper walls (far fewer puff-sized dapples and torn scraps close up)
  and a soft head where the top freezes, fibrous where the anvil spreads. **Giant Form** (Cumulus settings) sets how
  far; 0 keeps the giants as before. Cloud Quality High or Ultra.
- Afterglow's keys (shader pack screen, reload, on/off) are in **Options > Controls**, under **Afterglow**, and can be
  rebound there. The old `menuKey`/`reloadKey`/`toggleKey` in `config/afterglow.json` now only set their defaults.
- With Iris installed, Afterglow and Iris share Iris's keys: on OpenGL they control Iris, on Vulkan the same keys
  control Afterglow. Nothing is bound twice.
- **Copy Error** and **Open Log** buttons under a pack's failure reason on the shader pack screen.
- Afterglow's lines on the F3 screen: the pack and whether it runs, Vulkan or OpenGL, render scale, native passes
  (and frame/GPU times with `-Dafterglow.frameTimes=true`).
- Mod Menu's **Configure** button opens the shader pack screen (Iris's, while Iris runs packs on OpenGL).
- A one-time hint in the first world saying which key opens the shader pack screen, and, on OpenGL, that Vulkan runs
  more of Afterglow.
- Safe start: after the game closes unexpectedly twice in a row while loading a shader pack, the next start runs with
  shaders off and says so in chat.
- The interface text can be translated (`assets/afterglow/lang/en_us.json`). Pack failure reasons are still English.
- A new logo: the glowing block. Afterglow Default shows it in the pack list, and Mod Menu and Sodium's options
  show it as Afterglow's icon.

### Changed
- Afterglow Default: Blocky clouds no longer have high cirrus streaks and veils above them, only the blocks. In the
  other styles the high cloud is about half as strong as before.
- Afterglow Default's Cumulus change more slowly: each cloud lives about twice as long (puffs 8–20 minutes, towers
  15–40), so the sky no longer turns over every few minutes. Setting the time (or sleeping) no longer makes every
  cloud vanish and reappear at once: the clouds stay, and the new hour's clouds come in as the old ones fade.
  Evening flattening and the cloud base follow a time jump over about a minute.
- Afterglow Default's weather changes ease in and out instead of moving at an even pace, and take at least an hour and
  a half of game time (was one).
- Small and middling Cumulus in Afterglow Default have lighter, grey bases; giants, the tallest towers and clouds in
  rain keep the dark bases they had.

### Fixed
- Anvils over Cumulus giants (High and Ultra) are flat on top with a ragged underside, as real ones are, and fade
  out at their edges instead of ending in sheer, box-like sides.
- Cumulus giants in Afterglow Default no longer draw thin straight lines and bars beside them (their shelves
  were cut into strips along the cloud cells' edges).
- Profile buttons of packs that write their profiles as `OPTION:value` (Super Duper Vanilla, Shrimple, Visual
  Vibrance) now set those options.
- Complementary's and Spooklementary's lower profiles turn colored lighting off again, and the option can be set
  back to off: an option's own default is always one of its values.
- Packs that require compute shaders (Noble, Rethinking Voxels, Shrimple) are no longer refused for that on Vulkan;
  they still stop later, see the pack status notes.
- A pack asking for a shadow map larger than 8192 gets an 8192 one instead of failing to load.
- More packs load: BSL Classic, Pastel, RedHat, Sildur's Vibrant, Insanity, Lite, Mellow, I Like Vanilla, Hysteria,
  Kappa and Noble whole; Photon, Rethinking Voxels and Bloop with a few programs left out. BSL's own rain is now drawn by the pack. These were checked by compiling the packs
  outside the game, not yet by playing with them.

### Project
- MIT license.
- Releases: pushing a `v*` tag builds, tests and publishes the jar on GitHub Releases.
- CI also runs on pull requests; issue forms for bugs, shader pack problems and ideas; a pull request template;
  Dependabot for GitHub Actions and Gradle libraries.
- `./gradlew runClient` copies the test packs into `run/shaderpacks/`.
- `CONTRIBUTING.md` and this changelog.
