# Contributing to Afterglow

Thanks for helping! A few things make changes easy to review and merge.

## Where to start

- `README.md` is the player's guide; keep it short.
- `CLAUDE.md` is the developer guide: layout, how each part works, what has been verified and how, debug flags
  (`-Dafterglow.…`) and the test packs. Read its **Conventions** section before your first change.
- Design specs and plans per slice are in `docs/superpowers/specs/` and `docs/superpowers/plans/`.

## Building and testing

You need Java 25.

    ./gradlew build        # mod jar in build/libs
    ./gradlew :core:test   # tests that run without the game
    ./gradlew test         # those, and the native passes on this machine's Vulkan device (skipped without one)
    ./gradlew runClient    # start the game with the mod (game dir: run/), with the test packs in run/shaderpacks/

With no GPU, `apt-get install mesa-vulkan-drivers vulkan-validationlayers spirv-tools` gives a software Vulkan device
(llvmpipe) for the device tests. After changing a native pass, run `./gradlew syncPassFixtures` and commit the
manifests.

`testpacks/` holds small packs that each exercise one feature; `CLAUDE.md` says what each should look like.
`./gradlew runClient` copies them into `run/shaderpacks/` first, keeping them up to date there (other packs in that
folder are left alone; `-PnoTestPacks` skips the copy).

## Rules of thumb

- **Be honest about verification.** Say whether something was seen in the game (on which GPU), seen on a software
  Vulkan device only, run in a device test, or covered by unit tests only — in `CLAUDE.md` and in commit messages.
- **Hooks are optional.** If a game or Sodium update moves a mixin target, that feature is lost and the pack still
  runs. Keep `require = 0` style fallbacks.
- **Failures degrade, they don't crash.** A failing pack falls back to Afterglow Default or vanilla.
- Player-facing text goes in `src/main/resources/assets/afterglow/lang/en_us.json`, not in Java strings.
- Add a line under **Unreleased** in `CHANGELOG.md` for anything a player would notice.

## Pull requests

CI builds the jar and runs every test on llvmpipe for each pull request. The pull request template asks how the
change was verified; tick what is true.

## Releases

Maintainers: move the **Unreleased** notes in `CHANGELOG.md` under a new `## [x.y.z]` heading, set `version` in
`gradle.properties`, commit, then push a tag `vx.y.z`. The Release workflow builds, tests and publishes the jar.
