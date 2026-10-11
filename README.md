# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer. It uses only the game's
backend-neutral graphics API, so it also works when the game runs on OpenGL.

Status: slice 5. A pack's deferred programs run between opaque and translucent geometry, its noise texture and
stage textures from `shaders.properties` are used, and the legacy `gl_Fog` built-in is provided. Preprocessor conditionals in pack sources and in `block.properties` are evaluated, pack options
take their defaults or overrides from the config file, and programs are read from per-dimension folders. Terrain drawn by a pack's gbuffer programs has correct face normals, tangents and
mid-texture coordinates, and block IDs from the pack's `block.properties`. Terrain vertices are unchanged in
size: the normal, tangent and mid-texture coordinate are computed in the vertex shader from the quad's
corners, and the block ID is stored in spare bits of the lightmap coordinate. Entities have normals but no
tangents. Water, sky, clouds, particles and the hand still use vanilla shading. Shadow passes, an in-game options
screen, and pack textures for gbuffer programs are not supported.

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
Start it with `-Dafterglow.noPassSplit=true` if translucent blocks, clouds or weather look wrong with a pack that has
deferred programs. Those programs normally run between the game's opaque and translucent drawing, which means
closing and reopening the game's main render pass; with this option, or if a game update moves the hook, they run
just before the composite programs instead. Translucent geometry is then drawn before them, and `depthtex1` holds
the whole scene's depth.

To see everything that stops a pack, without starting the game:

    AFTERGLOW_SURVEY_PACK=run/shaderpacks/Pack.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun

The report is written to `core/build/pack-survey.txt`. `AFTERGLOW_SURVEY_OPTIONS="NAME=value,..."` applies option
overrides.

To check a pack on screen without sitting at the game, start it with `-Dafterglow.screenshotAfter=10`: the game
saves `screenshots/afterglow-auto-shot.png` ten seconds into the world. `-Dafterglow.screenshotName=NAME` changes
the name, `-Dafterglow.screenshotCompare=true` then turns the pack off and saves a second picture of the same
view, and `-Dafterglow.screenshotPitch=-40` tilts the view up first.

`testpacks/afterglow-test` is a small pack that exercises depth, buffer flipping and uniforms.
`testpacks/afterglow-deferred-test` exercises the deferred stage, depth without translucents, pack textures and
`gl_Fog`.
Copy it into `run/shaderpacks/` to try it.

## Trying real packs

One published pack has been tried so far. It runs in part.

**Complementary Reimagined r5.9.3** (written for Iris), on Minecraft 26.3 with Vulkan:

- How to run it: set `"pack"` to the zip and add `"options": {"SHADOW_QUALITY": "-1"}` to `config/afterglow.json`.
  With the pack's default (shadows on) it stops at its shadow samplers, because Afterglow has no shadow pass.
- Result: it loads and its post-processing chain runs every frame with no errors: `deferred1`, `composite`,
  `composite1`, `composite3` to `composite7` and `final`. Chat says it was loaded without its gbuffer programs.
- What is on screen: the game's own terrain, entities, water, hand and sky, with the pack's volumetric clouds,
  its sun glare, its sky and colour grading, and its tone mapping over them. In daylight the picture is about as
  bright as vanilla, with more contrast and a deeper sky. Checked from screenshots the game saved itself, with
  the pack on and off from the same view; nobody has looked at it in motion yet.
- Load time: 1,223 ms from opening the zip to ready, against a budget of two seconds (746 ms to read the pack,
  find its options, expand includes and evaluate conditionals; the rest rewriting and checking the programs).
- Frame time: 4.4 ms with the pack against about 1.0 ms without, at 3440x1440 on the development machine.

What still differs from the pack on Iris:

- Terrain, entities, water and the hand are shaded by the game, not the pack. The pack's four gbuffer programs
  Afterglow could load stop at `noisetex`, which gbuffer programs cannot sample yet; behind that they need
  `at_midBlock` and more.
- The sky is vanilla's: the pack draws its own in `gbuffers_skybasic`, which Afterglow does not load. The same
  goes for its water, hand, weather, cloud, block entity, glint, beacon and line programs.
- Vanilla's flat clouds are drawn as well as the pack's.
- No shadows, and none of what the pack builds on them (light shafts, coloured lighting).
- `colortex12` reads as black in `composite1`; Afterglow has colour buffers 0 to 7.
- `cloudHeight` is fixed at 192, the vanilla overworld level.
- 42 uniforms the running programs read are still zero: `moonPhase`, `nightVision`, `blindness`,
  `darknessFactor`, `darknessLightFactor`, `maxBlindnessDarkness`, `playerMood`, `heavyFog`, `isElytraFlying`,
  the held-item and entity IDs, `atlasSize`, `eyePosition`, `relativeEyePosition`, `playerLookVector`,
  `entityColor`, `lightningBoltPosition`, the shadow matrices, the split camera positions, `velocity`, `starter`
  and the biome flags (`inDry`, `inRainy`, `inSnowy` and seven named biomes). Zero is the right value for most
  of them most of the time; the biome flags and `moonPhase` are the ones most likely to show.
- Seven uniforms are provided by name using Complementary's own formulas from its `shaders.properties`
  (`rainFactor`, `eyeBrightnessM`, `eyeBrightnessM2`, `isEyeInCave`, `frameTimeSmooth` and the `framemod`
  family). Afterglow does not evaluate custom uniform expressions, so another pack that uses these names for
  something else would get Complementary's values.

What the pack relies on that Afterglow does not provide yet, from reading its files:

- A shadow pass (`shadow` program, `shadowtex0/1`, `shadowcolor0/1`, shadow matrices).
- Gbuffer programs for water, hand, sky, clouds, weather, block entities, translucent entities, glint, beacon
  beams and lines, and `noisetex` and pack textures in the gbuffer programs it does have.
- More colour buffers (`colortex8`, `colortex12`, `colortex13`).
- Textures: `normals`, `specular`, and the `customTexture` entries of `shaders.properties`.
- Custom uniform expressions from `shaders.properties`, and the uniforms listed above.
- The `at_midBlock` vertex attribute.

It does use what slice 3 added: `mc_Entity` (437 `block.properties` entries, highest ID 32016, within the 16-bit
limit), `at_tangent` and `mc_midTexCoord`.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
