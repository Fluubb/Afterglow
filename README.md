# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer. It uses only the game's
backend-neutral graphics API, so it also works when the game runs on OpenGL.

Status: slice 4. Preprocessor conditionals in pack sources and in `block.properties` are evaluated, pack options
take their defaults or overrides from the config file, and programs are read from per-dimension folders. Terrain drawn by a pack's gbuffer programs has correct face normals, tangents and
mid-texture coordinates, and block IDs from the pack's `block.properties`. Terrain vertices are unchanged in
size: the normal, tangent and mid-texture coordinate are computed in the vertex shader from the quad's
corners, and the block ID is stored in spare bits of the lightmap coordinate. Entities have normals but no
tangents. Water, sky, clouds, particles and the hand still use vanilla shading. Shadow passes, an in-game options
screen and custom textures are not supported.

## Requirements

- Minecraft 26.3 with Fabric Loader 0.19.5 or newer
- Java 25 or newer
- Vulkan must be chosen in Options > Video Settings > Graphics API; 26.3 still starts on OpenGL by default

## Use

1. Put a pack folder or zip in `shaderpacks/` in the game directory.
2. Set `"pack"` in `config/afterglow.json` to its file name.
3. In a world, F9 reloads the pack and F10 turns the effect on and off. Change the keys with `reloadKey` and
   `toggleKey` in the config file; the values are SDL scancodes (66 is F9, 67 is F10).

A pack's options are listed in `config/afterglow-options.txt` after it loads. To change one, add it under
`"options"` in `config/afterglow.json`, for example `"options": {"SHADOW_QUALITY": "-1"}`, and press F9.
An option name or value the pack does not have is reported in chat and ignored.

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

## Trying real packs

One published pack has been tried so far. No published pack runs yet.

**Complementary Reimagined r5.9.3** (written for Iris), on Minecraft 26.3 with Vulkan:

- Result: it is read correctly but does not run. Chat says
  `pack ComplementaryReimagined_r5.9.3.zip failed: shaders/lib/atmospherics/fog/mainFog.glsl:212: 'gl_Fog' : undeclared identifier`,
  and the game renders as vanilla.
- What works: the overworld programs are found in `shaders/world0/`, the pack's 306 options are discovered and listed
  in `config/afterglow-options.txt`, and its conditionals are evaluated, so the shadow sampler that stopped it in
  slice 3 no longer does: no live code of `composite` uses it.
- Load time: 609 ms from opening the zip to the failure (514 ms to read the pack, find its options, expand includes
  and evaluate conditionals for every overworld program; the rest rewriting and checking `composite`, where it
  stops). The budget is two seconds for a whole load; the rewriting of the remaining programs cannot be timed until
  they compile.
- The blocker: `DoLavaFog` in `lib/atmospherics/fog/mainFog.glsl` reads `gl_Fog.start` and `gl_Fog.scale`, the
  fixed-function fog state of old OpenGL. The line is live (its only guard is `#ifndef VOXY_PATCH`), `composite`
  includes the file, and Afterglow does not provide `gl_Fog`. No pack option switches it off.
- Overrides tried:
  - `"options": {"SHADOW_QUALITY": "-1"}`: accepted and applied; the same `gl_Fog` message, because the fog code does
    not depend on shadows.
  - `"defines": {"VOXY_PATCH": ""}`: gets past `gl_Fog`, but that macro also drops the pack's uniform declarations,
    so the next message is `shaders/lib/common.glsl:721: 'sunAngle' : undeclared identifier`. It is not a way to
    switch the fog off.

Two things in this pack that are not features had to be fixed on the way: an expanded program is hundreds of
kilobytes, which overflowed the buffer the shader check used, and a comment containing ASCII art ends a line with a
backslash, which the game's compiler rejects as a line continuation.

What the pack relies on that Afterglow does not provide yet, from reading its files:

- The legacy built-in `gl_Fog`.
- A shadow pass (`shadow` program, `shadowtex0/1`, `shadowcolor0/1`, shadow matrices).
- `deferred` programs, and gbuffer programs for water, hand, sky, clouds, weather, block entities, translucent
  entities, glint, beacon beams and lines.
- More colour buffers (`colortex8`, `colortex12`, `colortex13`) and the `gaux` names.
- Textures: `noisetex`, `normals`, `specular`, and five custom textures from `shaders.properties`.
- About 70 uniforms outside Afterglow's set, including `eyeBrightness`, `wetness`, `moonPhase`, `entityId`,
  `blockEntityId`, `heldItemId`, `atlasSize`, biome flags, and 30 custom uniforms defined in `shaders.properties`.
- The `at_midBlock` vertex attribute.

It does use what slice 3 added: `mc_Entity` (437 `block.properties` entries, highest ID 32016, within the 16-bit
limit), `at_tangent` and `mc_midTexCoord`.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
