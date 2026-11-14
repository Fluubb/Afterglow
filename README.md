# Afterglow

Runs OptiFine/Iris-format shader packs on Minecraft Java Edition's Vulkan renderer. It uses the game's
backend-neutral graphics API, so it also works when the game runs on OpenGL. The one exception is a pack's own
images and compute programs (see "A pack's own images" below): the game's API has neither, so Afterglow makes them
on the game's Vulkan device itself, and they exist on Vulkan only.

Status: slice 10, with later additions described further down; the newest, a pack's `prepare`, `begin`, `setup`
and fragment `shadowcomp` programs, has been seen running on a software Vulkan device only (see that section). Particles, rain and snow, and translucent entities are drawn by the pack's programs
(`gbuffers_particles`, `gbuffers_weather`, `gbuffers_entities_translucent`, or the programs packs fall back on), in
the two stages of the game's main pass; the player seen in third person is one of those translucent entities.
A program for one of these that cannot be used is skipped with a warning and the game draws that kind. Packs have
colour buffers 0 to 15, of which one pass can write eight. A depth a geometry program assigns to `gl_Position.z`
itself is converted from the convention packs are written for. A pack's `gbuffers_skybasic` and `gbuffers_skytextured` programs draw the sky, the stars, the sunrise,
the sun and the moon, in the game's sky pass (the sunrise has not been in a picture yet), and its `gbuffers_hand` program draws the hand and what it holds, in the
game's hand pass. The hand's depth then reaches the pack's later programs in the range packs recognise a hand by
(0.4375 to 0.5625, in `depthtex0` and `depthtex1`; `depthtex2` stays without the hand). `clouds=off`, `sun=false` and
`moon=false` in `shaders.properties` are honoured: the game's clouds, sun or moon are left out while the pack is on
(`sun` and `moon` are covered by unit tests only). Translucent terrain (water, ice, stained glass) is drawn by the pack's `gbuffers_water` program, in a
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
tangents. Clouds a pack leaves on, the End's sky, glint, beacon beams, lightning and lines still
use vanilla shading, and block entities are drawn by the pack's entity program, not by a block program of their own. Terrain, entities and block entities cast shadows (see below). While a pack with a program for anything translucent is on (water, translucent particles, weather, translucent entities: in practice any pack with an entity program), the game uses its classic transparency path even when
"improved transparency" is switched on in the video settings; the setting itself is left alone. An in-game
options screen is not supported.

## Requirements

- Minecraft 26.3 with Fabric Loader 0.19.5 or newer
- Java 25 or newer
- Vulkan must be chosen in Options > Video Settings > Graphics API; 26.3 still starts on OpenGL by default
- For a pack's own images and compute programs (Complementary's colored lighting, for one): a Vulkan device with
  `vertexPipelineStoresAndAtomics`, `fragmentStoresAndAtomics` and `shaderStorageImageExtendedFormats`, which
  current desktop graphics cards have. The log says at start whether they are there.

## Use

1. Put a pack folder or zip in `shaderpacks/` in the game directory.
2. Open the shader pack screen, pick the pack and press Apply or Done. F8 opens it in a world, on the pause menu and on
   the title screen, and "Shader Packs..." at the end of Video Settings opens it too (with Sodium installed, it is
   a page of Afterglow's in Sodium's video settings; with Iris installed, Iris's own page and key open it on Vulkan).
   The packs are a list of names on the left, and the one selected is shown large on the right: its `pack.png`
   (beside its `shaders` folder, or in it), or else colours picked from its name with its initial, then its name,
   and whether it is a zip or a folder and its size. The "Shaders" switch at the top right switches shaders on and
   off; picking a pack switches them on. A dot marks the pack in use (red when it is not running), and the preview
   says "In use". Nothing changes until Apply (the screen stays open), Done or Escape (it closes); Cancel leaves
   everything as it was, and a double click or Enter on a pack applies it. The up and down keys move through the
   list. The list shows every zip and every folder with a `shaders` folder in it, and follows the folder while the
   screen is open. Packs dropped on the screen are copied into `shaderpacks/`; "+ Add packs..." at the end of the
   list opens that folder. Apply is lit while there is something to apply. When the pack in use failed to load, or
   runs without its gbuffer programs or its shadow pass, the reason is in red in the preview (all of it under the
   pointer). In a world, "Hide" (or F1) hides the screen so the pack can be seen; "Show" or Escape brings it back.
   The choice is kept as `"pack"` and `"enabled"` in `config/afterglow.json`, which can also be set by hand.

   A pack can give its title, version and author in a `pack.properties` beside its `pack.png` (beside the
   `shaders` folder, or in it), in UTF-8; any of the three may be left out, and a pack without the file shows its
   file name as before. The list then shows the title, sorted among the others by it, and the preview shows the
   version and author under it (and the file name under the pointer). Iris and OptiFine do not read this file, so
   a pack with one works on them unchanged.

   ```properties
   title=Afterglow Dusk
   version=v1.2.0
   author=Matisse
   ```

   **Patches** are a player's own saved sets of a pack's options. "Save Patch..." beside "Pack Settings..." (for
   the pack in use; it keeps the options the pack runs with, so apply changes first) asks for a name, "Patch 0" or the next free number, and
   keeps every option that is away from the pack's default. A pack with patches has an arrow in the list; its
   patches fold out beneath it (the arrow, or the right and left keys). Applying a patch runs its pack with the
   patch's options and every other option at its default. The patch in use is marked with a dot, which becomes a
   ring once the options are changed after it was applied; "Update Patch" then keeps the changes in it, and Apply
   puts the patch's own options back. The preview says how many options a patch sets and lists them ("Shadow
   Quality: High → Ultra", all of them under the pointer on the count), and how many the pack no longer has after
   an update. A patch's menu (right click, or its three dots) applies, renames, duplicates, updates, copies and
   deletes it; a deleted patch can be brought back with "Undo" in the foot or Ctrl+Z. Ctrl+C copies the selected
   patch as text and Ctrl+V adds a copied patch to the pack it was made for (or to the pack selected), so patches
   can be shared; F2 renames and Delete deletes. Patches are kept in `config/afterglow/patches/<pack>/` as text
   files of `NAME=value` lines, outside `shaderpacks/`, so Iris never sees them; applying one writes its options
   where the pack's options are kept anyway (Iris's `shaderpacks/<pack>.txt` when Iris is installed).
3. F9 reloads the pack and F10 turns the effect on and off. Change the keys with `menuKey`, `reloadKey` and
   `toggleKey` in the config file; the values are SDL scancodes (65 is F8, 66 is F9, 67 is F10).

"Pack Settings..." on that screen applies the choice and opens the options of the pack selected in the
list (no world needs to be open). They are laid out as the pack asks in its
`shaders.properties`: its main screen (`screen=`) as a grid with the pack's number of columns, buttons that
open its further screens (`screen.NAME=`), and its profile button. Names are the ones the pack gives in its
`shaders/lang/en_US.lang` (the name of the define where it gives none).

- The buttons on these screens are drawn flat, as on the shader pack screen. Resting the pointer on an option or
  a screen's button for half a second shows the pack's explanation of it (`option.NAME.comment` and
  `screen.NAME.comment` in the lang file) in a panel at the foot of the list, one sentence to a line.
- A button shows "Name: Value" and steps through the option's values; the right mouse button steps back. An
  option the pack lists under `sliders=` is a slider with one stop for each value. An option that is not at the
  pack's default is yellow.
- "Profile: ..." names the first of the pack's profiles (`profile.NAME=`) that the options agree with, or
  "Custom", and a click sets what the next profile sets. A profile may name other profiles.
- "All Options" is every option in one list with a search box, for an option the pack shows on no screen, and it
  is the whole options screen for a pack that lays out none. "Reset All" puts every option back.
- Apply (on the main screen and on "All Options") applies the changes and reloads the pack; it is lit while the
  options on the screens differ from what the pack runs with, and the main screen's title then says
  "(not applied)". What differs from the defaults is kept under `"options"` in `config/afterglow.json`.
- Done, Back and Escape leave the screens without applying anything. The changes are kept: "Pack Settings..."
  opens them again as they were, and shows a dot ("Pack Settings... •") while they wait. They are dropped when
  another pack or a patch is chosen, and when the game closes.
- A constant is an option as it is in OptiFine: `const int` or `const float` with a list of values in its comment
  (`const float shadowDistance = 256.0; // [128.0 256.0 512.0]`), or a `const bool` that a screen names. A constant
  with no list, like Complementary's `sunPathRotation`, cannot be changed, and its place on a screen stays empty.
  Constants are not macros, so `shaders.properties` cannot test them in `#if`.
- A profile's `program.NAME` switches are passed over too, and `screen.NAME.comment` is not shown.
- Outside a world the options are read from the pack's files without loading it; the pack loads with them when
  a world opens. With Sodium, Escape from the shader pack screen opened from its page goes back to the game's
  Options screen, the parent Sodium hands over.
- The pack screen and the first options screen were clicked through by the user. The pack's own screens have
  been seen open (Complementary's main screen and its performance screen, BSL's lighting screen with a slider),
  and stepping Complementary from its High profile to Very High was tested through a developer option
  (`-Dafterglow.packScreen=profile`), not by clicking. The others: `=open`, `=options`, `=page:NAME`,
  `=pick:NAME` and `=option:NAME=VALUE`.

A pack's options are listed in `config/afterglow-options.txt` after it loads. To change one, add it under
`"options"` in `config/afterglow.json`, for example `"options": {"SHADOW_QUALITY": "-1"}`, and press F9.
An option name or value the pack does not have is reported in chat and ignored.

If a pack fails, a chat message says why and, on Vulkan, Afterglow Default runs in its place (on OpenGL, or if
Afterglow Default fails too, the game renders normally). Details are in the log.
If only a pack's gbuffer programs fail, the pack still runs its `composite` and `final` programs, and chat says
the gbuffer programs were skipped.
If only its shadow program fails, the pack runs without shadows and chat says so.

### Afterglow Default

Afterglow comes with its own pack, "Afterglow Default", listed first on the shader pack screen when the game runs
on Vulkan (it is not offered on OpenGL, where choosing it runs no pack). It is chosen on a new install, and runs in place of a chosen pack that fails
to load. Its options are on two pages: Quality (what costs frame time; the five presets Potato to Ultra set these) and
Look (colours, fog and light). Look options apply at once, without reloading the pack: while a slider moves the world
shows it, Apply keeps it, and leaving without Apply puts the world back. With Iris installed, choosing Afterglow
Default is kept in `config/afterglow.json` and Iris keeps its own choice for OpenGL.

What it draws: sun and moon light with soft shadows (sharp where an object meets the ground, softer further from it,
from the High preset up), sky light that falls off under cover, sunlight bounced off the ground, light through leaves,
light from a block the player holds, coloured light from torches, lanterns, lava and other lights that flows round
blocks and through stained glass, with sharp shadows from them (Light Range grows from Potato to High), a round sun with a glow, a sunset that reddens the low sky, its own drifting
clouds, light shafts, ambient occlusion, water with drifting waves of layered noise that deepens with depth and glints
in the sun, whose waves run with the current where it flows and calm into a mirror far away, with foam at its edges
and lines of foam washing in to the shore, rings where rain falls on it, the sky and clouds and (by screen-space rays
that cross the whole screen) the scene reflected in it, sunlight focused by the waves on the ground under it and, on
Ultra, that ground bent by the waves; from inside it, a deliberately stylised view (`lib/underwater.glsl`): a few square, block-wide columns of
sunlight that stand still in the water, break where something shades them and fade out block by block with depth, motes drifting in the light, haze only
as bright as the light in it (so from the shade, lit water and floor far off stand out), and the surface's window
with the whole world above squeezed into it and a mirror of the water around it, shining metal, glass and ice, wet ground and puddles in the rain, a hurt
flash on mobs, and the Nether and the End in their own fog and light (`world-1` and `world1` hold small wrappers that
define `NETHER` or `END` around the programs in `program/`). Hot, dry biomes have a warmer haze and cold ones clearer
air. Nothing it draws relies on the temporal upscaler to hide noise: its first deferred pass works out ambient
occlusion, soft shadows and light shafts with a fixed 4x4 pattern that the passes after it average away. Auto exposure
meters a histogram of the picture (whole, centre-weighted or a spot), leaves out its darkest 8% and brightest 4% and caps
the sun and glowing blocks, and goes only part of the way to its target, within limits in stops, so a dark place stays
darker than a bright one; in dim scenes the dim parts of the picture fade toward a cool grey, as the eye sees at night.
The Colour Grading page starts from a look (Natural, Vivid, Warm Film, Cool, Faded, Moody, Black and White) that is
folded into its own sliders, and has five tone curves (Soft, the default, Lottes's curve as Complementary Reimagined shapes it, with
readable shade and gentle highlights; Filmic ACES, Neutral and Punchy AgX, True Colour as Khronos PBR
Neutral), white balance and tint in the eye's LMS colours, contrast on brightness so hues keep, saturation, vibrance,
lift/gamma/gain, and split toning. Quality has Clouds (none, the game's, Afterglow's), Ambient Occlusion and Light
Shafts besides shadows, reflections and bloom.

Any pack can give a slider on Afterglow's screens a coloured track with a comment line
`# afterglow.track.NAME = hue|warmth|tint|red|green|blue|light|colour`. Every slider marks its default, the right mouse
button puts it back there, and while a slider of a live option is dragged the screen clears away to show the world.

Any pack can make an option apply at once the same way: a line `# afterglow.kind.NAME = mood` in its
`shaders.properties` (a comment, so other loaders ignore it), a custom uniform that reads the option
(`uniform.float.myFog = NAME`), and no shader reading `NAME` as a macro. Only options whose values are numbers (or
toggles) can be mood options.

With `-Dafterglow.frameTimes=true` on Vulkan, the log also has the GPU time of each of a pack's passes
(`GPU pass times (avg us): shadow=... level=... deferred=... final=...`); `level` runs from the start of the frame to
the first full-screen program, so it includes `shadow`.
`-Dafterglow.screenshotOptions="NAME=value,..."` applies options as Apply does once the pack runs, for unattended
checks with the screenshot options.

A pack can also ask for two of Afterglow's own compute passes, which run on the finished picture just before
`final` (before TAAU's pass) and each write one of the pack's images (`image.` lines, so they need the Vulkan
renderer with the pack's images on):

- `afterglow.pass.bloom=<on>`, `afterglow.pass.bloom.levels=` 4, 5 or 6 (default 6) and
  `afterglow.pass.bloom.output=<image>`: bloom of `colortex0`, into a 2D `rgba16f` image sized by the screen
  (relative; 0.5 0.5 is plenty).
- `afterglow.pass.exposure=<on>` and `afterglow.pass.exposure.output=<image>`: auto exposure metered from
  `colortex0`, into a 2D `rgba16f` image of 1 1 that is not cleared. Its texel holds the exposure in r and the log2
  brightness the eye has adapted to in g; r is 0 until there is one. It reads the pack's custom uniforms
  `agExposureMix` (strength, speed, most stops up, metering 0 whole 1 centre 2 spot), `agExposureDarken` and
  `agTwilight` when the pack has them.

`<on>` is `true` or the name of an option. While a pass is on the pack's programs see `AFTERGLOW_PASS_BLOOM` or
`AFTERGLOW_PASS_EXPOSURE`. A pass that cannot run (no such image, an image of the wrong shape, a device that lacks
what it needs) is off: the pack screen says why, and its image stays empty. The built-in pack's bloom and auto
exposure are these passes. Other loaders ignore the keys.

A pack can ask Afterglow for temporal anti-aliasing and upscaling (TAAU): `afterglow.pass.taau=true`, with
`afterglow.pass.taau.scale=` 0.5, 0.67, 0.75 or 1.0 and `afterglow.pass.taau.sharpness=` 0 to 1 (numbers, or options
whose values are numbers) in its shaders.properties. The world is then drawn at that fraction of the window with a
sub-pixel jitter that changes every frame, and a pass between the pack's last composite and `final` rebuilds a
window-sized `colortex0` from this frame and the last ones, following the camera's motion (not each mob's), with
each side of the blend weighted down by its brightness so glowing texels and the sun do not flicker. `final`
reads it, and sees the window's size in `viewWidth` and `viewHeight`. The pack gets the macro `AFTERGLOW_TAAU` and the
uniform `afterglowJitter` (this frame's offset in render pixels); `gbufferProjection` includes the offset, as in Iris.
At 1.0 it only smooths edges. The hand is taken as drawn. The built-in pack's Render Scale and Sharpness options do
this, and its Potato, Low and Medium presets draw at 0.5, 0.67 and 0.75. The hotbar, chat and menus stay sharp.
`-Dafterglow.noTaau=true` keeps the scale but turns the pass off (the world is stretched), and
`-Dafterglow.renderScale=0.5` forces a scale for any pack. Checked with Sodium's terrain and without it. With
`-Dafterglow.frameTimes=true`, the `frame` mark is all of the level's GPU work and `taau` the pass's own share.

## With other mods

Tried with Iris 1.11.7, Sodium 0.9.2, Lithium 0.26.2 and Fabric API 0.162.0 for 26.3, one pack by a lake.

**Iris.** The two mods share the work by graphics API. Iris runs only on OpenGL: with the game set to Vulkan it
leaves its own renderer out at start-up. Afterglow follows Iris's decision.

- On OpenGL with Iris installed, Iris draws the shader pack and Afterglow loads nothing; its keys do nothing.
- On Vulkan with Iris installed, Afterglow runs the pack chosen in Iris: the pack and the shaders switch from
  `config/iris.properties`, and the pack's option changes from `shaderpacks/NAME.txt`. `"pack"` in
  `config/afterglow.json` is not used then. `"options"` there are laid over Iris's, for a setting only Afterglow
  needs, and `"enabled"` (the toggle key) still switches Afterglow off on its own.
- A change to Iris's files is picked up within about a second, without the reload key.
- On Vulkan, Afterglow stands in for Iris's shader pack screen: Iris's "Shader Packs" page in Sodium's video
  settings and Iris's key (I by default) open Afterglow's screen, where Iris would only offer to switch to OpenGL.
  With Iris installed, Afterglow's screen writes the choice into `config/iris.properties`, keeping the
  file's other lines, so that Iris runs the same pack when the game is next on OpenGL. A pack's options set on
  Afterglow's screen go where Iris keeps them (`shaderpacks/NAME.txt`), and an option set there is taken out of
  `"options"` in `afterglow.json`.
- If Iris is installed but has never written `config/iris.properties`, the pack comes from `afterglow.json`.

**Lithium.** Nothing changes.

**Sodium.** Its terrain is drawn by the pack's programs, on Vulkan and on OpenGL: `gbuffers_terrain` for its
solid and cutout pipelines and `gbuffers_water` for its translucent one, with the normal, the tangent, the
mid-texture coordinate and the block ID a pack reads. Seen with Complementary by the lake on both graphics APIs,
where the picture is the one Afterglow draws without Sodium, and with `afterglow-terrain-test`, whose four panels
match the ones drawn without Sodium (the normals exactly; block IDs and tangents but for a fraction of a percent
of pixels).

- Sodium's terrain casts shadows: a pack's `shadow` program draws it into the shadow map, every built section
  within the pack's shadow distance, seen by the camera or not, with all of its faces. Seen with
  `afterglow-shadow-test` on Vulkan and on OpenGL, where the scene matches the one drawn without Sodium and the
  map in the corner holds more terrain than without (the game alone only has the sections the camera has looked
  at), and with Complementary on Vulkan.
- In the shadow map, terrain more than 8 blocks below the lowest surface around it (its chunk and the eight around
  it, through water to the bed) is left out: sunlight cannot reach it. Sodium builds every section within render
  distance, caves included, so this matters most with Sodium. `-Dafterglow.noSurfaceCull=true` turns it off.
- For the length of the shadow pass Sodium's draw commands are made from a list of Afterglow's own, and then made
  again for the camera: twice a frame for the regions near the player, where Sodium alone keeps them from frame
  to frame. One run by the lake at 854x480 averaged 6.0 ms a frame with Complementary; what this part costs on
  its own has not been measured. It uses two more hooks into Sodium (five in all), and one of its settings (block
  face culling) is switched off while the shadow commands are made and put back straight after.
- How it works: Sodium's terrain vertex is given sixteen more bytes (20 to 36) for those four values, written as
  each quad is meshed. This is decided once at start-up and stays whether a pack is on or off, so Sodium's
  terrain takes more graphics memory with Afterglow installed. Sodium's own shader ignores the added bytes.
- It rests on hooks into Sodium 0.9.2 and on the layout of its vertex and uniforms. Each hook is optional:
  if a Sodium update moves one, its terrain goes back to Sodium's own shader and the rest of the pack still runs.
- When Iris is the one running packs (OpenGL), Sodium's vertex is left as Iris wants it.
- A pack's terrain program is compiled for Sodium's pipelines the first time each is bound, during that frame.
- Not looked at: chunk fade-in (the pack's program does not fade), Sodium with improved transparency on, and
  anything in motion.

## Build

    ./gradlew build        # mod jar in build/libs
    ./gradlew :core:test   # tests that run without the game
    ./gradlew test         # those, and the native passes run on this machine's Vulkan device (skipped without one)
    ./gradlew runClient    # start the game with the mod

The build compiles Afterglow's native passes (`src/main/passes`) to SPIR-V. Passes written in Slang need the Slang
compiler: the first build downloads the release pinned in `gradle/slang.versions` from GitHub, checks its SHA-256 and
keeps it under `~/.gradle/caches/afterglow-slang/`. Nothing of Slang ships in the jar, only the SPIR-V and a small
manifest for each pass. After changing a pass, run `./gradlew syncPassFixtures` and commit the manifests it writes
under `core/src/test/resources/passfixtures`; `./gradlew check` fails when they are stale. With `spirv-val` on the
`PATH`, `check` also validates every module.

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
`-Dafterglow.screenshotCommand="time set midnight"` runs a command as the player first, in a world that allows cheats;
several commands are separated by semicolons. The game autosaves, so a command that changes the world can reach the save.
`-Dafterglow.screenshotCleanup="..."` runs commands after the last picture, to undo what the first ones did.
`-Dafterglow.logPipelines=true` logs each pipeline a stage binds, once, with the pack program that draws it or
"the game's shader".

`testpacks/afterglow-particles-test` exercises particles, weather and translucent entities: each is painted a dim
colour by its program and marked in a buffer of its own, and `final` turns marked pixels pure magenta (opaque particles), blue (translucent particles),
yellow (rain and snow) or cyan (translucent entities, the player in third person among them). Particles must keep
the shapes of their textures.
`testpacks/afterglow-ids-test` exercises entity and block entity IDs: a chest is painted red and an ender chest
blue by `gbuffers_block` from `blockEntityId`, any other block entity white; a cow green and an item frame yellow
by `gbuffers_entities` from `entityId`, any other entity magenta. Cyan is a cow whose two shader stages disagree,
and black is an entity with a block entity ID or the reverse: neither may appear.
`testpacks/afterglow-sky-hand-test` exercises the sky and hand stages: the sky in flat teal, the sun and moon in
magenta, no clouds (`clouds=off`), and the hand in orange shades. Its `final` adds green where `depthtex0` says "hand",
blue where the hand program left a mark in a buffer of its own, and red where `depthtex2` says "hand": a correct hand
has green and blue added and nothing in the picture has red.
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

## A pack's own images and compute programs

On Vulkan, a pack can have images of its own and compute programs, as on Iris:

- `image.NAME = <sampler> <format> <internalFormat> <pixelType> <clear> <relative> <sizes>` lines of
  `shaders.properties` give 2D, 3D and screen-relative images, in any format Iris allows images (three-component
  formats have no image form). Sizes may be macros, as Iris expands them. A program writes an image as an image
  (`uimage3D voxel_img`, also from the shadow program's vertex stage) and reads it through its sampler
  (`usampler3D voxel_sampler`). Images marked to be cleared are cleared each frame before the shadow pass.
- `shadowcomp.csh` and `shadowcomp1.csh` to `shadowcomp99.csh` run, in that order, after the shadow pass and before
  the level is drawn, with their `workGroups` or `workGroupsRender`. They read the pack's uniforms, its images, its
  noise texture, the shadow map and colour buffers (as the last frame left them). `begin.csh` and its numbered forms run at
  the start of every frame, `deferred1_a.csh` to `deferred1_z.csh` (and the same for `composite`) just before the
  pass they are named after, and `setup` and `prepare` compute programs as the next section says. A compute program
  whose pass has no fragment program, and `final` compute programs, are not run yet.
- Terrain programs get `at_midBlock` (the offset to the middle of the block, in 64ths of a block; `.w` is 0), and
  every program gets `cameraPositionInt`, `cameraPositionFract` and their `previous` forms.
- `iris.features.required` and `iris.features.optional` are read: a pack that requires a feature Afterglow does not
  have here does not load and says which (`ENTITY_TRANSLUCENT` and `PER_BUFFER_BLENDING` count as present on both
  renderers). If a pack fails, or loses part of itself, with the images and the Iris macros on, it is loaded again
  without both, as it ran before this slice, and chat says why. Where the images work, Afterglow defines `IRIS_FEATURE_CUSTOM_IMAGES`, and
  then also presents itself as Iris (`IS_IRIS`, `IRIS_VERSION` 11107), since packs only use their images on Iris; BSL
  and Photon take their Iris paths then as well. On OpenGL nothing of this is defined, a pack's image lines are
  ignored with a warning and its compute programs are not run, so a pack behaves there as before.
- Storage buffers: `bufferObject.N = SIZE` (N from 0 to 15, SIZE in bytes or a macro) makes a buffer that a
  `layout(std430, binding = N) buffer` block in any program (shadow, gbuffer, composite, compute) reads and writes.
  Buffers start at zero and keep what is written into them from frame to frame and across window resizes, as on
  Iris; `IRIS_FEATURE_SSBO` is defined with `IRIS_FEATURE_CUSTOM_IMAGES`. A buffer block whose binding has no
  `bufferObject` line stops the program and names the block. Screen-relative buffers (`bufferObject.N = SIZE true
  X Y`) are not supported yet. On OpenGL buffer lines are ignored with a warning, like image lines.
- Custom textures, on both renderers: `customTexture.NAME = path` binds a PNG of the pack under the sampler name NAME
  in every program, and `customTexture.NAME = namespace:path` a texture the game has loaded, such as
  `minecraft:textures/atlas/blocks.png`, the block atlas as it is when the program runs. A custom texture wins over a
  built-in sampler of the same name. Raw textures (`customTexture.NAME = path TEXTURE_2D ...`) are not supported yet.
  `atlasSize` gives the block atlas's size.
- When the images or buffers cannot be made (larger than the graphics card allows, more than three quarters of its
  memory, a format it cannot store, a buffer beyond its largest storage buffer) or a program using them fails, the
  pack is loaded again without them, and chat says why. The images are made again when the window changes size, and
  everything is released when the pack is reloaded or changed.

**Complementary's colored lighting** ("Colored Lighting" on its Performance screen, `COLORED_LIGHTING`) works on
Vulkan: the light of each block takes its colour and spreads from it, through the pack's voxel image and its
`shadowcomp` flood fill. It is on in the Very High profile (192) and can be set by hand from 128 to 1024. Its images
take 18 bytes a voxel: 128 needs 18 MiB, 192 61 MiB, 256 144 MiB, 384 486 MiB, 512 1152 MiB, 768 2592 MiB and 1024
4608 MiB. Seen by the user in a scene of
amethyst, glowstone, sea lantern, soul and lava lights, standing and in motion; BSL, which now takes its Iris paths
on Vulkan, was tried by the user as well and works.

**Complementary's world-space reflections** (`WORLD_SPACE_REFLECTIONS`, on in the Ultra and Complementary profiles)
work on Vulkan as well: the shadow program stores every block face it draws in a storage buffer and two more images,
and water and smooth surfaces reflect the world from them, including what is off screen, with the block atlas read
through a custom texture. On top of the colored-lighting images they take a buffer of 48.5 MiB at 128, 108.9 MiB at
192, 193.5 MiB at 256, 435 MiB at 384 and 773 MiB from 512 on, plus their two images; the Ultra profile (256, with
puddles) took 345 MiB in all, and 512 with reflections 1957 MiB. At 854x480 a frame took about 5.2 ms at Ultra
against 3.6 ms at High (Ultra also raises other settings). Seen by the lake, by day and night, also with Sodium.
The player's own reflection (`WORLD_SPACE_PLAYER_REF`, off by default) has not been tried. On OpenGL the pack stops
at Ultra as at High, on the 12 texture units the game's OpenGL renderer has.

## prepare, begin, setup and fragment shadowcomp

**Seen running on a software Vulkan device only** (Mesa's llvmpipe, in a window of 854x480 with no screen): the two
test packs below show what they should there, and the built-in pack and `afterglow-begin-test` look as before. On a
graphics card, on OpenGL, with a published pack, and the cases where one of these programs fails have not been tried
in the game; loading and compiling, failures included, are covered by unit tests.

- `prepare.fsh` and `prepare1.fsh` to `prepare99.fsh` (each with an optional `.vsh`) are full-screen programs run at
  the start of the frame, before the sky is drawn, so every program that draws the level can read what they write.
  `prepareN.csh` and `prepareN_a.csh` to `prepareN_z.csh` are compute programs run just before `prepareN`, in that
  order (Vulkan, with the pack's images). `texture.prepare.NAME` lines are read.
- `begin.fsh` and its numbered forms are full-screen programs too, run just before the `prepare` programs and after
  the `begin` compute programs. `texture.begin.NAME` lines are read.
- `setup.csh` and `setup1.csh` to `setup99.csh` are compute programs run once after the pack is loaded (Vulkan, with
  the pack's images). When the pack has an image that follows the screen's size they run again when the window
  changes size, because all its images are made again then and start empty; Iris runs them once only. A pack whose
  images all have fixed sizes keeps them, and its `setup` programs are not run again.
- `shadowcomp.fsh` and its numbered forms are full-screen programs run on the shadow map after the shadow pass and
  the `shadowcomp` compute programs. They write `shadowcolor0` and `shadowcolor1` (`DRAWBUFFERS:0`, `1` or `01`)
  and may read the one they write: they read it as it was. Without a shadow program they are not run, with a warning.
- The order in a frame, for a pack with `begin` or `prepare` fragment programs: image clears and `begin` compute,
  `begin` fragment, `prepare`, the sky, the shadow pass, `shadowcomp`, then the level as before. Iris draws the
  shadow pass before `prepare`; here a `prepare` program that samples the shadow map reads the last frame's. A pack
  with neither keeps the order it had: its image clears and `begin` compute stay just before the main pass.
- A colour buffer these programs write is cleared at the start of the frame and not again when the level is drawn.
  A `prepare` program that writes `colortex0` puts it on the game's target before the sky, and the game's sky then
  covers all of it: in a pack with no sky program, nothing of what `prepare` wrote there was left in the picture.
- Each kind fails on its own: when the `begin` and `prepare` programs, the `setup` programs or the fragment
  `shadowcomp` programs cannot be read or compiled, the pack runs without them and the pack screen says so; one
  the game's own compiler then refuses is only in the log (fragment `shadowcomp`) or stops the pack (`begin`,
  `prepare`), as for a composite program. A pack that loses its `setup` programs is loaded again without its images,
  like one that loses its other compute programs.
- `testpacks/afterglow-prepare-test` exercises `begin` and `prepare`: a square in the bottom-left corner shows red
  rising to the right and green rising upwards when both ran in order, green alone when `begin` did not run first,
  and black when neither ran.
- `testpacks/afterglow-setup-test` exercises `setup`, the compute programs of a `prepare` pass and fragment
  `shadowcomp`, in three squares along the bottom-left: green when `setup` has run once (it stays green when the
  window changes size), green when `prepare.csh` and `prepare_a.csh` ran in that order before `prepare.fsh`, and
  the shadow map's colour in four quarters (the blocks' colours, red, blue and black) when `shadowcomp.fsh` and
  `shadowcomp1.fsh` each read what was there before it. Its `shaders.properties` says what the other colours mean.

## Trying real packs

Two published packs have been tried so far. Both run in part.

**Complementary Reimagined r5.9.3** (written for Iris), on Minecraft 26.3 with Vulkan:

- How to run it: set `"pack"` to the zip in `config/afterglow.json`. No option overrides are needed.
- Result: it loads with no errors at its default settings. `gbuffers_skybasic` and `gbuffers_skytextured` draw the
  sky in the game's sky pass; its `shadow` program draws terrain into the shadow map before the game's main pass;
  `gbuffers_terrain` and `gbuffers_entities` run in the first stage of the main pass, with `gbuffers_textured`
  for opaque particles; `deferred1` runs; in the second stage `gbuffers_water` draws translucent terrain,
  `gbuffers_entities_translucent` translucent entities, `gbuffers_textured` translucent particles and
  `gbuffers_weather` the rain; `gbuffers_hand` draws the hand in the game's hand pass; then `composite`,
  `composite1`, `composite3` to `composite7` and `final`. The pack's `gbuffers_basic` also compiles but is not used.
- What is on screen: terrain lit by the pack (warm sunlight on lit faces, darker shaded sides and caves), with
  shadows cast by terrain. Water is the pack's: clear at the shore, reflecting the hills and the sky further out, with a
  visible surface pattern. There is one set of clouds, the pack's own (blocky by the pack's design, with soft lit
  edges): the pack sets `clouds=off` and vanilla's are no longer drawn on top of them. The hand is lit by the pack,
  warm in sunlight and dim at night, empty or holding a block, an enchanted sword or a map item, and above water it no longer takes the water's
  reflections and fog as if it were the world behind it. It has not been looked at under water since. At noon the pack's round sun and its glare are overhead with no vanilla square; at midnight
  the pack's stars are there. The moon was behind a cloud in the one night picture looking up, so the pack's moon
  has not been seen. Sky grading and tone mapping are there as before. In the user's screenshots
  taken before this slice, the pack's fog and light shafts are there under water, small particles there show as
  dark squares, and a cow and another mob are lit by the pack's entity program; in one the game saved, so is the
  player in third person. Since slice 10 the particles of a lingering-potion cloud are drawn by the pack's
  `gbuffers_textured`: in the first pictures they keep their swirl shapes and are lit and fogged with the scene,
  where the game's own (in the pictures taken with the pack off) are flat blue. In a closer picture each
  swirl comes out in two parts, some texels flat blue and the rest grey and dithered. That is the pack's own rule,
  not a fault in how it is run: a cloud summoned with no potion has the colour of water (#385DC6), and the pack greys and
  dithers whatever it takes for a water particle by colour. Only the sprite's white texels pass that colour test;
  its darker ones stay blue. The grey rectangles are the large texels of particles close to the camera, and the
  clear part of a quad is not drawn. A cloud given a red colour is drawn whole, with no grey. Rain is the pack's: thin, faint streaks composited by `composite1`
  from the data `gbuffers_weather` writes to `colortex12`, where the game's are bright blue bars. Opaque particles
  (rain splashes) go to `gbuffers_textured` in the opaque stage; that route is seen in the test pack only. The player in third person is whole and lit by the pack
  through `gbuffers_entities_translucent`. Nobody has looked under water since, so whether the dark squares are
  gone is not known. Checked from screenshots at 854x480, around midday and at midnight, standing by a lake; a
  sunrise, snow, and the hand, particles or rain in motion have not been looked at.
- Load time since slice 13, two runs of each pack one after another on Vulkan: Complementary is read in 1.6
  seconds (1,621 and 1,606 ms from opening the zip to the programs being ready, 0.44 to 0.48 of it reading files),
  inside the two-second budget for the first time, and its pipeline variants take another 0.8 (0.38 to 0.40 for
  the opaque stage's 111, 0.22 to 0.25 for the translucent stage's 102, 0.14 to 0.21 for the hand's 14, 0.05 for the
  sky's 4). In the same sitting before the change: 2.8 to 3.0 seconds read, 2.7 for the variants. BSL: 0.94 and
  0.98 seconds read and 0.45 for its variants, from 1.8 to 1.9 and 1.6. What changed: each program is rewritten
  and validated on its own thread, a program's several forms are validated side by side, every program file is
  read (includes expanded, conditionals evaluated) side by side and each pack file's text is kept once read, and
  the game compiles the pipeline variants on its background threads while the render thread waits for them in
  order. The first frame still freezes for the variants; it is a shorter freeze.
- Frame time, one run of each pack by the lake at 854x480 once the load freeze was past: BSL 3.5 to 3.9 ms a
  frame, Complementary 2.9 to 3.2. BSL's includes the mipmaps made for it each frame; what they cost on their own
  has not been measured.
- Load time in slice 10, three runs one after another on a machine that was slower that evening than in slice 9:
  3.7 and 4.2 seconds with this slice, 3.4 with the slice 9 build between them. The two runs of the same build
  differ by 0.5 seconds, so what the four new kinds cost is not resolved; the two-second budget is missed either way. The hand pass now has 14 variants
  (0.5 to 0.6 seconds; 7 and 0.3 before). In slice 9: 2.3 to 2.4 seconds from opening the zip to the programs being ready (2,274 and 2,423 ms), over the
  budget of two seconds; a copy of the pack without its sky and hand programs took 2.0 (1,994 ms) in the same
  sitting. The game then compiles pipeline variants, which freezes the first frame: 102 for each stage of the main
  pass (1.1 seconds for the opaque stage and 0.4 to 0.5 for the translucent one in these runs; up to 4.7 and 1.2 in
  slice 8's), 4 for the sky pass (0.1 to 0.3 seconds) and 7 for the hand pass (0.2 to 0.4).
- Frame time in slice 10, in an 854x480 window in rain, the same three runs: windows of 2,000 frames averaged
  10.6 to 13.9 ms with this slice (and one window of 41 ms, taken for a disturbance) and 10.0 to 13.1 ms with
  the slice 9 build. The spread within a run is larger than the difference between the builds, so the cost of the
  new programs is not resolved. It has not been measured at 3440x1440.
- Frame time in slice 9 at 3440x1440 on the development machine, two runs one after another looking along the lake: 19.4 ms
  at the pack's defaults and 18.8 ms for the copy without its sky and hand programs, so those two stages cost about
  0.6 ms. (The hand's depth is merged in both, so its cost is not in that difference.) In slice 8, from the same
  place on another day: 17.8 ms at the defaults and 5.1 to 5.7 ms with the pack switched off. Measured in slice 7 from another view, also back
  to back: 18.3 ms at the defaults, 17.3 ms with the shadow map not drawn (`-Dafterglow.noShadowPass=true`),
  14.9 ms with `"options": {"SHADOW_QUALITY": "-1"}` and 4.3 ms with the pack off. These figures vary a good deal
  between sessions and views, so only compare numbers taken together.
- On OpenGL the pack does not load at its defaults: with shadows on its `composite1` samples 15 textures, and the
  game's OpenGL renderer has 12 texture units. Afterglow says so and leaves the pack off. With
  `"options": {"SHADOW_QUALITY": "-1"}` it loads on OpenGL, water, rain, particles and the third-person player included.

What still differs from the pack on Iris:

- Entities and block entities cast shadows only while the camera sees them: the game gathers no others. The
  player casts one in first person too, as on Iris. Their shadows come from the pack's `shadow` program over
  the game's entity vertex; the round shadows the game draws under entities, name tags and the enchantment glint
  are left out of the shadow map. `shadowEntities`, `shadowBlockEntities` and `shadowPlayer` in
  `shaders.properties` are followed (Complementary's defaults: entities yes, block entities no).
  `-Dafterglow.noEntityShadows=true` draws terrain alone into the shadow map, as before.
- Terrain the camera has never looked at casts no shadow: the game builds a section's mesh only once it has been
  in view. Shadows from behind the player appear after the player has turned round once.
- The pack's `shadowcomp` program and its coloured-lighting voxel map are not run (they are off at the pack's
  defaults), and `shadow.culling` and the other shadow settings of `shaders.properties` are ignored: the shadow
  pass draws every face.
- A shadow map lookup is compared in the shader, four texels blended, in place of a hardware comparison sampler:
  the game's graphics API has none.
- When a pack asks for colortex0 in a format other than the game's 8-bit colour target (Complementary and BSL ask
  for RG11B10_FLOAT), the level is drawn into a texture of that format instead, from the sky to the hand, so light
  brighter than white reaches the pack's tone mapping. Every pass the game opens on its target in that time gets
  the texture, and the game's own pipelines drawn there are rebuilt for its format on first use. final writes the
  game's target; a pack without final has the result copied there. The log says so at load.
  `-Dafterglow.noLevelColor=true` draws the level into the game's target as before. No difference in frame time
  was measured with BSL at 854x480 (4.0 to 4.4 ms with it, 4.0 to 4.3 ms without, back to back).
- `specular` reads as black in the gbuffer programs: Afterglow has no specular or normal maps.
- The game is on its classic transparency path while the pack is on, so translucent entities and particles are
  blended in draw order, not order-independently.
- The pack's world-space water reflections (off at the defaults) write `colortex8`. The buffer exists now; the
  setting has not been tried.
- Since slice 12 block entities drawn as models (chests, ender chests, signs) go through the pack's
  `gbuffers_block`, with `blockEntityId`, and entities get `entityId`: one picture with a chest, an ender chest and
  a cow shows them lit as before. Nothing that depends on an ID has been looked at (the pack keys the end crystal,
  lightning, the iron golem and others on them). See "How entity and block entity IDs work" below.
- Glint, beacon beams, lightning, lines, the block-breaking overlay, glowing outlines, mob eyes and other emissive
  layers, the dragon's dissolve, and wind and energy swirls are drawn by the game: the pack has programs for some
  of them that Afterglow does not load, and the entity pipelines among them do more than a pack's entity program
  can (their shader flags `GLINT`, `EMISSIVE`, `DISSOLVE`, `APPLY_TEXTURE_MATRIX`). Things drawn by the game sit
  in a picture the pack then tone-maps as if it had lit them, so they can look flatter or brighter than the pack
  intends.
- Since slice 11 the pack's entity program also draws what the game draws with its item pipeline and its two
  plain armour pipelines among the opaque things: dropped items, and by reading the game's pipelines armour on
  mobs and the end crystal's beam. Before, the game's shader drew them, unlit by the pack. None of these has been
  in a picture with a pack on.
- Entities drawn with a blending pipeline, the player among them, are drawn after the pack's deferred programs,
  because that is where the game draws them.
- Only a plain assignment of a value of the pack's own to `gl_Position.z` is converted between depth conventions.
  A compound assignment is applied as written, in the game's reversed depth: Complementary's small depth biases
  against flickering (`gl_Position.z -= 0.000002` in `gbuffers_textured`, and others in its terrain and entity
  programs) therefore push the wrong way. They are tiny and no effect has been seen. An assignment computed from
  `gl_Position` itself, inside a `for` header, or inside a macro is left alone too.
- A new kind that would write a colour buffer an older program of the same stage reads is left to the game, with
  a warning, so that the older program keeps working.
- The hand is drawn after the pack's deferred programs and after translucent terrain, where Iris draws it before
  them: what the deferred programs add to solid things (ambient occlusion, reflections on a held item) does not
  reach the hand. Its depth is put in the hand's range afterwards, for the composite programs; inside
  `gbuffers_hand` itself `gl_FragCoord.z` is the depth of the game's own hand pass. There is no
  `gbuffers_hand_water`: a translucent held item uses `gbuffers_hand`.
- The pack only reads the `renderStage` uniform on Iris; here it tells the stars, the sun and the moon apart by
  colour, texture size and side of the sky, as it does on OptiFine.
- The End's sky is drawn by the game (its vertices have a colour no sky layout of Afterglow's has). The End has
  not been visited.
- A thin bright line runs along a far waterline in several pictures. Its cause is not known.
- `cloudHeight` is fixed at 192, the vanilla overworld level.
- 22 uniforms the running programs read are still zero: `darknessLightFactor`, `playerMood`, `heavyFog`,
  `isElytraFlying`, the held-item IDs, `entityId` and `blockEntityId` outside the entity, block entity and hand
  programs (where zero is right), `atlasSize`, `eyePosition`, `relativeEyePosition`,
  `playerLookVector`, `entityColor`, `lightningBoltPosition`, the split camera positions and `velocity`. Zero is
  the right value for most of them most of the time. `endFlashIntensityM` is zero too: it is computed from
  `endFlashIntensity`, which is not provided.
- Since slice 11 the pack's custom uniforms are computed from its `shaders.properties` (`starter`,
  `maxBlindnessDarkness`, and the biome flags `inDry`, `inRainy`, `inSnowy` and seven named biomes), and
  `moonPhase`, `nightVision`, `blindness` and `darknessFactor` are read from the game. One picture by the lake at
  midday looks as it did before; a night with a moon, an effect on the player and another biome have not been
  looked at.
- Seven uniforms are still provided by name using Complementary's own formulas from its `shaders.properties`
  (`rainFactor`, `eyeBrightnessM`, `eyeBrightnessM2`, `isEyeInCave`, `frameTimeSmooth` and the `framemod`
  family), and a pack's own definition of one of those names is passed over: another pack that uses these names
  for something else would get Complementary's values.

What the pack relies on that Afterglow does not provide yet, from reading its files:

- The `shadowcomp` program.
- Gbuffer programs for glint, beacon beams, lightning, lines, the block-breaking overlay, glowing
  entities and spider eyes (and `gbuffers_clouds`, which the pack only uses when its own clouds are switched off).
- Textures: `normals`, `specular`, and the `customTexture` entries of `shaders.properties`.
- The uniforms listed above.
- The `at_midBlock` vertex attribute.

It does use what slice 3 added: `mc_Entity` (437 `block.properties` entries, highest ID 32016, within the 16-bit
limit), `at_tangent` and `mc_midTexCoord`.

**BSL v10.1.8**, on Minecraft 26.3 with Vulkan, since slice 11:

- How to run it: set `"pack"` to the zip in `config/afterglow.json`. No option overrides are needed.
- What runs: its `shadow` program, its terrain, entity, block entity (since slice 12), sky, water, particle and hand programs, `deferred`,
  `deferred1`, and `composite`, `composite1`, `composite4` to `composite7` and `final`, 7 full-screen programs in
  all. `composite2` (motion blur) and `composite3` (depth of field) are switched off by the pack's own
  `program.<name>.enabled` lines, which are now read; before, they ran whatever the options said.
- What is on screen, from two pictures by the lake around midday: terrain lit by the pack with shadows cast by
  terrain, light shafts and a glare around the sun, the pack's water with waves and reflections, its sky, and the
  hand. Nothing else has been looked at: not night, rain, entities, particles, other dimensions, or the game in
  motion. The game's clouds are still drawn (the pack's `gbuffers_clouds` is not loaded).
- What made it run: the `renderStage` uniform with the `MC_RENDER_STAGE_` macros, which its sky programs need to
  compile; its custom uniforms (`timeAngle`, `timeBrightness`, `shadowFade`, `blindFactor` and the biome
  factors), which its lighting is built on; and the `BIOME_` macros those name.
- `gbuffers_weather` is not used: it samples `depthtex0`, the depth buffer the pass is drawing into. The game
  draws the rain.
- Its bloom, its automatic exposure and its anti-aliasing read colour buffers with mipmaps. Before those were
  made (see below) each smaller copy of the scene the bloom is built from was a sparse sample of the full-size
  picture, and the bloom crawled as the view moved. With them one still picture looks right; it has not been
  watched in motion.
- A chest, a white bed and a cow placed beside the player are lit by the pack by day, and by a torch at midnight.
- 12 uniforms it reads are zero: `cameraPositionFract`, `relativeEyePosition`, `bedrockLevel`,
  `darknessLightFactor`, `endFlashIntensity`, `endFlashPosition`, the held-item IDs, `entityColor` and
  `isRightHanded`. `entityId` and `blockEntityId` are provided since slice 12; a chest, an ender chest, a sign, an
  item frame and a cow in one picture are lit as before, and nothing BSL keys on an ID (lightning, the end
  crystal, item frames skipping parallax) has been looked at.
- On OpenGL it has not been tried.

How entity and block entity IDs work, for any pack:

- `entity.properties` is read like `block.properties`. In the entity, translucent entity, block entity and hand
  programs, `uniform int entityId` and `uniform int blockEntityId` are read from each vertex, in either stage: the
  game batches entities, so one draw holds many. The value rides in the spare high bits of the vertex's light
  coordinate, as a block's ID does on terrain, put there while each entity's or block entity's own renderer
  submits its models, block models and items. An entity the pack does not list, and anything the hand holds, is 0
  (not -1, which Iris gives).
- A block entity's `blockEntityId` is its block's ID from `block.properties`. It has fifteen bits: an ID above
  32767 loses its top bit. `entityId` is 0 for it, and `blockEntityId` is 0 for an entity.
- `gbuffers_block` draws the draws Afterglow knows to be a block entity's: those of a model a block entity's
  renderer submitted. That has been seen for a chest and an ender chest; signs, banners, skulls, shulker boxes
  and bells should be the same and have not been checked one by one. A pack without `gbuffers_block` keeps
  drawing them with `gbuffers_entities`; there is no fallback to `gbuffers_terrain`, and no
  `gbuffers_block_translucent`. A block entity and an entity that share a texture and a pipeline share a draw, and
  that draw goes to whichever was submitted first: the shulker and the shulker box are the likely pair.
- Not marked: text, custom geometry (the end portal, a beacon's beam) and leashes; things a renderer that changes
  the light value itself submits may carry a wrong ID. What the game now builds into the terrain mesh, a bed
  among them, is terrain to a pack.
- All of this rests on seven hooks into the game's renderer. Each is optional: if a game update moves one, IDs or
  the block entity program are lost and the pack still runs.

How mipmaps, custom uniforms and the render stage work, for any pack:

- A full-screen program that declares `const bool colortex0MipmapEnabled = true;` (any colour buffer, by either
  name) reads that buffer with mipmaps and trilinear filtering. The smaller levels are made just before the
  program runs, each from the one above it with a 2x2 average, in a copy of the buffer kept for the purpose, and
  kept until a program writes that buffer again. Geometry programs do not get them, and neither does a buffer
  replaced by a pack texture.

- `uniform.<type>.<name>` and `variable.<type>.<name>` lines are evaluated each frame, in order. An expression may
  read the standard float, int and vector uniforms (`cameraPosition.y`), earlier definitions, numeric macros,
  `biome`, `biome_precipitation`, `temperature`, `blindness`, `nightVision`, `darknessFactor` and `moonPhase`,
  and use `if`, `in`, `between`, `equals`, `smooth`, `min`, `max`, `clamp`, `frac`, `fmod` and the usual maths.
  `smooth` eases with its fade times as time constants; with three values Afterglow takes the first as an id, so
  `smooth(id, value, up, down)` is the clear way to give both times. `heldBlockLightValue` and
  `heldBlockLightValue2` (the light of the block in each hand, a lava bucket counting as lava) can be read too.
  `rainfall`, `biome_category`, the held item IDs and anything else not listed are not provided: a definition that
  reads one is left out with a warning, and is zero.
- `wetness` follows `rainStrength` with the half-lives Iris and OptiFine give it: 30 seconds to soak, 10 to dry.
- In geometry programs, `gl_MultiTexCoord2` is the game's overlay coordinate for entities, as its own shaders read it
  from `UV1`: `x` is how white the entity flashes (0 to 15, a creeper about to explode) and `y` is 3 while it is hurt,
  10 otherwise. Everything else reads `(0, 10)`. Afterglow does not provide `entityColor`; a pack can work the flash
  out from this.
- A pack may have 64 custom uniforms. Arrays and matrices cannot be custom uniforms.
- `biome` is the number of the biome at the camera in the order the game declares its own biomes; a biome another
  mod adds is -1.
- `renderStage` is a constant compiled into each pipeline's copy of a program, not a uniform: sky, sunset, sun,
  moon, stars, void, solid, cutout and translucent terrain, entities, particles, rain and snow, and the hand.
  Entities and block entities are both "entities"; the hand is always "hand solid"; cutout terrain is never
  "cutout mipped". In the shadow pass it is the terrain's stage.

## Design

See `docs/superpowers/specs/2026-10-10-afterglow-slice1-design.md`.
