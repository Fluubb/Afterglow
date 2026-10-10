# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer. It uses only the game's
backend-neutral graphics API, so it also works when the game runs on OpenGL.

Status: slice 1. Only a pack's `composite` and `final` programs run, over the frame vanilla has already drawn.
Gbuffer and shadow programs, pack options and custom textures are not supported yet, so most published packs
will load but will not look as intended.

## Requirements

- Minecraft 26.3 with Fabric Loader 0.19.5 or newer
- Java 25 or newer
- Vulkan must be chosen in Options > Video Settings > Graphics API; 26.3 still starts on OpenGL by default

## Use

1. Put a pack folder or zip in `shaderpacks/` in the game directory.
2. Set `"pack"` in `config/afterglow.json` to its file name.
3. In a world, F9 reloads the pack and F10 turns the effect on and off. Change the keys with `reloadKey` and
   `toggleKey` in the config file; the values are SDL scancodes (66 is F9, 67 is F10).

If a pack fails, a chat message says why and the game renders normally. Details are in the log.

## Build

    ./gradlew build        # mod jar in build/libs
    ./gradlew :core:test   # tests that run without the game
    ./gradlew runClient    # start the game with the mod

`testpacks/afterglow-test` is a small pack that exercises depth, buffer flipping and uniforms.
Copy it into `run/shaderpacks/` to try it.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
