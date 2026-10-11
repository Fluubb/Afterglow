# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer. It uses only the game's
backend-neutral graphics API, so it also works when the game runs on OpenGL.

Status: slice 8. Translucent terrain (water, ice, stained glass) is drawn by the pack's `gbuffers_water` program, in a
second stage of the game's main pass, and `blend` and `alphaTest` settings from `shaders.properties` are applied to
the geometry programs (seen working in the game on a water program only; for the opaque and shadow programs they
are covered by unit tests). A pack's `shadow` program draws terrain from the sun or moon into a shadow map that its other
programs can sample, so a published pack runs with its shadows on. A pack's gbuffer programs can sample its noise texture, colour buffers the pass is not writing,
and its own stage textures, so a published pack can shade terrain and entities itself. A pack's deferred programs run between opaque and translucent geometry, its noise texture and
stage textures from `shaders.properties` are used, and the legacy `gl_Fog` built-in is provided. Preprocessor conditionals in pack sources and in `block.properties` are evaluated, pack options
take their defaults or overrides from the config file, and programs are read from per-dimension folders. Terrain drawn by a pack's gbuffer programs has correct face normals, tangents and
mid-texture coordinates, and block IDs from the pack's `block.properties`. Terrain vertices are unchanged in
size: the normal, tangent and mid-texture coordinate are computed in the vertex shader from the quad's
corners, and the block ID is stored in spare bits of the lightmap coordinate. Entities have normals but no
tangents. Sky, clouds, particles, translucent entities and the hand still use vanilla shading. Only terrain casts
shadows. While a pack with a translucent terrain program is on, the game uses its classic transparency path even when
"improved transparency" is switched on in the video settings; the setting itself is left alone. An in-game
options screen is not supported.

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
If only its shadow program fails, the pack runs without shadows and chat says so.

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

Start it with `-Dafterglow.noShadowPass=true` to leave a pack's shadow map undrawn (it then reads as fully lit),
to see what the shadows add or if the shadow pass is too slow. `-Dafterglow.showShadowMap=shadowtex0` (or
`shadowtex1`, `shadowcolor0`, `shadowcolor1`) shows that shadow texture over the whole screen.

`-Dafterglow.noComposites=true` leaves out the composite and final programs, to see the frame as the earlier stages
left it, and `-Dafterglow.screenshotTurn=DEGREES` turns the view to the right before an automatic screenshot.
`-Dafterglow.screenshotCamera=back` (or `front`, `first`) sets the point of view for it, and
`-Dafterglow.screenshotCommand="time set midnight"` runs a command as the player first, in a world that allows cheats.

`testpacks/afterglow-water-test` exercises translucent terrain: water coloured by its depth (`depthtex1`), dimmed in
stripes the opaque stage wrote into another colour buffer, with drifting slits cut by `alphaTest`, made opaque by its
`blend` factors, and marked in a buffer only the translucent stage writes (a magenta cast that must stay out of the slits).
`testpacks/afterglow-shadow-test` exercises the shadow pass: shadows on terrain, tinted under water and glass,
with the shadow map shown in a corner. The left half of the screen finds its place in the map from the vertex
position and the right half from `gl_FragCoord`; the two halves must join without a seam.
`testpacks/afterglow-test` is a small pack that exercises depth, buffer flipping and uniforms.
`testpacks/afterglow-gbuffer-textures-test` exercises pack textures in gbuffer programs.
`testpacks/afterglow-deferred-test` exercises the deferred stage, depth without translucents, pack textures and
`gl_Fog`.
Copy it into `run/shaderpacks/` to try it.

## Trying real packs

One published pack has been tried so far. It runs in part.

**Complementary Reimagined r5.9.3** (written for Iris), on Minecraft 26.3 with Vulkan:

- How to run it: set `"pack"` to the zip in `config/afterglow.json`. No option overrides are needed.
- Result: it loads with no errors at its default settings. Its `shadow` program draws terrain into the shadow map
  before the game's main pass; `gbuffers_terrain` and `gbuffers_entities` run in the first stage of the main pass;
  `deferred1` runs; `gbuffers_water` draws translucent terrain in the second stage; then `composite`,
  `composite1`, `composite3` to `composite7` and `final`. The pack's `gbuffers_basic` and `gbuffers_textured` also
  compile but are not used: the pack's specific programs take all three kinds of draw Afterglow has.
- What is on screen: terrain lit by the pack (warm sunlight on lit faces, darker shaded sides and caves), with
  shadows cast by terrain. Water is the pack's: clear at the shore, reflecting the hills and the sky further out, with a
  visible surface pattern. The pack's volumetric clouds, sun glare, sky grading and
  tone mapping are there as before. No light shafts were visible in the views tried. Entities go through the
  pack's program too, but none has been in a picture yet. The hand, the sky itself and vanilla's flat clouds are
  still drawn by the game. Checked from screenshots the game saved itself, around midday, standing by a lake;
  nobody has looked at it in motion or from under the surface yet.
- Load time: about 2.0 seconds from opening the zip to the programs being ready (1,969 to 2,093 ms across runs),
  so sometimes just over the budget of two seconds. The game then compiles 102 pipeline variants for each stage of the main pass,
  which freezes the first frame: 1.0 to 4.7 seconds for the opaque stage and 0.4 to 1.2 for the translucent one.
- Frame time at 3440x1440 on the development machine, two runs one after another looking along the lake: 17.8 ms
  at the pack's defaults and 5.1 to 5.7 ms with the pack switched off. Measured in slice 7 from another view, also back
  to back: 18.3 ms at the defaults, 17.3 ms with the shadow map not drawn (`-Dafterglow.noShadowPass=true`),
  14.9 ms with `"options": {"SHADOW_QUALITY": "-1"}` and 4.3 ms with the pack off. These figures vary a good deal
  between sessions and views, so only compare numbers taken together.
- On OpenGL the pack does not load at its defaults: with shadows on its `composite1` samples 15 textures, and the
  game's OpenGL renderer has 12 texture units. Afterglow says so and leaves the pack off. With
  `"options": {"SHADOW_QUALITY": "-1"}` it loads on OpenGL, water included.

What still differs from the pack on Iris:

- Only terrain casts shadows. Entities, the player and block entities such as chests cast none.
- Terrain the camera has never looked at casts no shadow: the game builds a section's mesh only once it has been
  in view. Shadows from behind the player appear after the player has turned round once.
- The pack's `shadowcomp` program and its coloured-lighting voxel map are not run (they are off at the pack's
  defaults), and `shadow.culling` and the other shadow settings of `shaders.properties` are ignored: the shadow
  pass draws every face.
- A shadow map lookup is compared in the shader, four texels blended, in place of a hardware comparison sampler:
  the game's graphics API has none.
- The pack's gbuffer programs draw into the game's 8-bit colour target, where the pack asks for a floating-point
  one, so light brighter than white is clipped before the pack's tone mapping. The log says so at load.
- `specular` reads as black in the gbuffer programs: Afterglow has no specular or normal maps.
- The game is on its classic transparency path while the pack is on, so translucent entities and particles are
  blended in draw order, not order-independently.
- The pack's water reflections that need `colortex8` (its world-space reflections, off at the defaults) are not
  available: Afterglow has colour buffers 0 to 7.
- The hand, the sky, clouds, weather, block entities, translucent entities, glint, beacon beams and lines are
  drawn by the game: the pack has separate programs for them that Afterglow does not load. Things drawn by the
  game sit in a picture the pack then tone-maps as if it had lit them, so they can look flatter or brighter than
  the pack intends. Vanilla's flat clouds are drawn as well as the pack's.
- `colortex12` and `colortex13` read as black in `composite1`; Afterglow has colour buffers 0 to 7.
- `cloudHeight` is fixed at 192, the vanilla overworld level.
- 38 uniforms the running programs read are still zero: `moonPhase`, `nightVision`, `blindness`,
  `darknessFactor`, `darknessLightFactor`, `maxBlindnessDarkness`, `playerMood`, `heavyFog`, `isElytraFlying`,
  the held-item, entity and block-entity IDs, `atlasSize`, `eyePosition`, `relativeEyePosition`,
  `playerLookVector`, `entityColor`, `lightningBoltPosition`, the split camera positions, `velocity`, `starter`
  and the biome flags (`inDry`, `inRainy`, `inSnowy` and seven named biomes). Zero is the right value for most
  of them most of the time; the biome flags and `moonPhase` are the ones most likely to show.
- Seven uniforms are provided by name using Complementary's own formulas from its `shaders.properties`
  (`rainFactor`, `eyeBrightnessM`, `eyeBrightnessM2`, `isEyeInCave`, `frameTimeSmooth` and the `framemod`
  family). Afterglow does not evaluate custom uniform expressions, so another pack that uses these names for
  something else would get Complementary's values.

What the pack relies on that Afterglow does not provide yet, from reading its files:

- Shadows cast by entities, and the `shadowcomp` program.
- Gbuffer programs for hand, sky, clouds, weather, block entities, translucent entities, glint, beacon
  beams and lines.
- More colour buffers (`colortex8`, `colortex12`, `colortex13`).
- Textures: `normals`, `specular`, and the `customTexture` entries of `shaders.properties`.
- Custom uniform expressions from `shaders.properties`, and the uniforms listed above.
- The `at_midBlock` vertex attribute.

It does use what slice 3 added: `mc_Entity` (437 `block.properties` entries, highest ID 32016, within the 16-bit
limit), `at_tangent` and `mc_midTexCoord`.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
