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

## Trying real packs

One published pack has been tried so far. No published pack runs yet.

**Complementary Reimagined r5.9.3** (written for Iris), on Minecraft 26.3 with Vulkan:

- Result: it does not load. Chat says `pack has no composite, final or gbuffers programs Afterglow can run`, and the
  game renders as vanilla.
- Why: its programs are in per-dimension folders (`shaders/world0/`, ...), which Afterglow does not read.
- With the overworld folder's programs copied to `shaders/` by hand, the next message is
  `shaders/composite.vsh: sampler type sampler2DShadow is not supported yet (shadowtex1)`: the pack needs a shadow
  pass.

What the pack relies on that Afterglow does not provide yet, from reading its files:

- Per-dimension program folders.
- A shadow pass (`shadow` program, `shadowtex0/1`, `shadowcolor0/1`, shadow matrices).
- Pack options and preprocessor evaluation: about 1,800 `#if` conditionals across 479 shader files decide which code
  is live, and `block.properties` has 39 preprocessor lines. Afterglow does not evaluate them, so a sampler declared
  in a disabled branch still counts as used.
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
