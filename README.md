# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer. It uses only the game's
backend-neutral graphics API, so it also works when the game runs on OpenGL.

Status: slice 3. Terrain drawn by a pack's gbuffer programs has correct face normals, tangents and
mid-texture coordinates, and block IDs from the pack's `block.properties`. Terrain vertices are unchanged in
size: the normal, tangent and mid-texture coordinate are computed in the vertex shader from the quad's
corners, and the block ID is stored in spare bits of the lightmap coordinate. Entities have normals but no
tangents. Water, sky, clouds, particles and the hand still use vanilla shading. Shadow passes, pack options,
custom textures and `block.properties` preprocessor lines are not supported.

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
If only a pack's gbuffer programs fail, the pack still runs its `composite` and `final` programs, and chat says
the gbuffer programs were skipped.

## Build

    ./gradlew build        # mod jar in build/libs
    ./gradlew :core:test   # tests that run without the game
    ./gradlew runClient    # start the game with the mod

Start the game with `-Dafterglow.frameTimes=true` to log the average frame time every 2000 frames.
Start the game with `-Dafterglow.meshTimes=true` to log the average chunk-section meshing time.
Start it with `-Dafterglow.noQuadFetch=true` to turn off the per-quad terrain normals, tangents and mid-texture
coordinates, if terrain looks wrong on your graphics card.

`testpacks/afterglow-test` is a small pack that exercises depth, buffer flipping and uniforms.
Copy it into `run/shaderpacks/` to try it.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
