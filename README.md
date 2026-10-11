# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer. It uses only the game's
backend-neutral graphics API, so it also works when the game runs on OpenGL.

Status: slice 6. A pack's gbuffer programs can sample its noise texture, colour buffers the pass is not writing,
and its own stage textures, so a published pack can shade terrain and entities itself. A pack's deferred programs run between opaque and translucent geometry, its noise texture and
stage textures from `shaders.properties` are used, and the legacy `gl_Fog` built-in is provided. Preprocessor conditionals in pack sources and in `block.properties` are evaluated, pack options
take their defaults or overrides from the config file, and programs are read from per-dimension folders. Terrain drawn by a pack's gbuffer programs has correct face normals, tangents and
mid-texture coordinates, and block IDs from the pack's `block.properties`. Terrain vertices are unchanged in
size: the normal, tangent and mid-texture coordinate are computed in the vertex shader from the quad's
corners, and the block ID is stored in spare bits of the lightmap coordinate. Entities have normals but no
tangents. Water, sky, clouds, particles and the hand still use vanilla shading. Shadow passes and an in-game options
screen are not supported.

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
`testpacks/afterglow-gbuffer-textures-test` exercises pack textures in gbuffer programs.
`testpacks/afterglow-deferred-test` exercises the deferred stage, depth without translucents, pack textures and
`gl_Fog`.
Copy it into `run/shaderpacks/` to try it.

## Trying real packs

One published pack has been tried so far. It runs in part.

**Complementary Reimagined r5.9.3** (written for Iris), on Minecraft 26.3 with Vulkan:

- How to run it: set `"pack"` to the zip and add `"options": {"SHADOW_QUALITY": "-1"}` to `config/afterglow.json`.
  With the pack's default (shadows on) it stops at its shadow samplers, because Afterglow has no shadow pass.
- Result: it loads with no errors. `gbuffers_terrain` and `gbuffers_entities` run in the game's main pass, then
  `deferred1`, `composite`, `composite1`, `composite3` to `composite7` and `final`. The pack's `gbuffers_basic` and
  `gbuffers_textured` also compile but are not used: Afterglow has two kinds of draw, terrain and entities, and
  the pack's specific programs take both.
- What is on screen: terrain lit by the pack (warm sunlight on lit faces, darker shaded sides and caves), the
  pack's volumetric clouds, sun glare, sky grading and tone mapping. Entities go through the pack's program too,
  but none has been in a picture yet. Water, the hand, the sky itself and vanilla's flat clouds are still drawn
  by the game. Checked from screenshots the game saved itself, with the pack on and off from the same view;
  nobody has looked at it in motion yet.
- Load time: 1,505 ms from opening the zip to the programs being ready, against a budget of two seconds. The game
  then compiles 102 pipeline variants for the gbuffer programs, which freezes the first frame: 1.2 seconds in
  one run and 4.7 in another.
- Frame time: 5.9 ms with the pack against about 1.0 ms without, at 3440x1440 on the development machine.

What still differs from the pack on Iris:

- The pack's gbuffer programs draw into the game's 8-bit colour target, where the pack asks for a floating-point
  one, so light brighter than white is clipped before the pack's tone mapping. The log says so at load.
- `specular` reads as black in the gbuffer programs: Afterglow has no specular or normal maps.
- Water, the hand, block entities, glint, beacon beams, lines and weather are shaded by the game: the pack has
  separate programs for them that Afterglow does not load. Things drawn by the game sit in a picture the pack
  then tone-maps as if it had lit them, so they can look flatter or brighter than the pack intends.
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
  beams and lines.
- More colour buffers (`colortex8`, `colortex12`, `colortex13`).
- Textures: `normals`, `specular`, and the `customTexture` entries of `shaders.properties`.
- Custom uniform expressions from `shaders.properties`, and the uniforms listed above.
- The `at_midBlock` vertex attribute.

It does use what slice 3 added: `mc_Entity` (437 `block.properties` entries, highest ID 32016, within the 16-bit
limit), `at_tangent` and `mc_midTexCoord`.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
