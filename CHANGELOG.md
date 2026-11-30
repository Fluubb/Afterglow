# Changelog

What changed for players, newest first. Developers: add a line under **Unreleased** for anything a player would
notice; a release moves those lines under its version (see `CONTRIBUTING.md`).

## [Unreleased]

### Added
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

### Fixed
- Profile buttons of packs that write their profiles as `OPTION:value` (Super Duper Vanilla, Shrimple, Visual
  Vibrance) now set those options.
- Complementary's and Spooklementary's lower profiles turn colored lighting off again, and the option can be set
  back to off: an option's own default is always one of its values.
- Packs that require compute shaders (Noble, Rethinking Voxels, Shrimple) are no longer refused for that on Vulkan;
  they still stop later, see the pack status notes.
- A pack asking for a shadow map larger than 8192 gets an 8192 one instead of failing to load.
- More packs load: BSL Classic, Pastel, RedHat, Sildur's Vibrant and Insanity whole (their geometry programs no
  longer dropped), Photon, Hysteria and Kappa (3D noise and lookup textures), and Mellow, Bloop, Lite and I Like
  Vanilla with parts left out. BSL's own rain is now drawn by the pack. These were checked by compiling the packs
  outside the game, not yet by playing with them.

### Project
- MIT license.
- Releases: pushing a `v*` tag builds, tests and publishes the jar on GitHub Releases.
- CI also runs on pull requests; issue forms for bugs, shader pack problems and ideas; a pull request template;
  Dependabot for GitHub Actions and Gradle libraries.
- `./gradlew runClient` copies the test packs into `run/shaderpacks/`.
- `CONTRIBUTING.md` and this changelog.
