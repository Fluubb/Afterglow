# Afterglow slice 9: sky and hand through the pack's programs, and its cloud setting

Date: 2026-10-11
Status: design approved in conversation; this document awaits the user's review
Builds on: slices 1 to 8 (merged at `dd0ea9b`)

## Purpose

After slice 8, Complementary Reimagined r5.9.3 lights terrain, entities and water itself. The user's screenshots
of 2026-10-11 (above water, under water, a cow, the player in third person) show what is still wrong in every
frame: vanilla's flat clouds are drawn as well as the pack's, and the hand is drawn by the game and then
tone-mapped, fogged and reflected over by the pack as if it were the world behind it. The sky is drawn by the
game too, which matters at night and at sunset.

Slice 9 honours a pack's `clouds`, `sun` and `moon` settings, and draws the sky and the hand with the pack's
programs. It is judged by Complementary at its default settings on Vulkan showing no vanilla clouds, a hand the
pack lights and recognises as a hand, and a sky drawn by its own sky programs.

## Evidence

From the user's screenshots:

- A cow is lit by the pack and looks right: `gbuffers_entities` is confirmed by eye for the first time.
- Under water the pack's fog and light shafts are there. Vanilla's clouds show through the surface.
- The hand is flat and bright above water and tinted by the water fog below it.
- The player in third person looks wrong: most of the head is grey, with a diagonal edge across the face, and
  one arm seems to be missing. The cause is not known.
- A thin bright line runs along the far waterline in three of the four pictures.

From reading the game (signatures and call traces; not yet run):

- The sky is drawn before the main pass, in a pass `SkyRenderer.render` opens itself on the main target, with
  the pipelines `SKY` (position only; the colour is the colour modulator), `STARS` (position only),
  `SUNRISE_SUNSET` (position and colour), `CELESTIAL` (sun and moon, from an atlas) and `END_SKY`.
  `renderSun` and `renderMoon` are separate methods.
- Clouds are drawn by `CloudRenderer.render(CloudStatus, RenderPass)` from `executeClassicTransparency`. Their
  vertices are built in the game's shader from a data buffer, not from a vertex buffer.
- The hand is drawn after `LevelRenderer.render` returns: `GameRenderer.render3dHud` clears a depth texture and
  calls `renderItemInHand`, which opens its own pass on the main target and draws through the feature
  dispatcher. Afterglow captures depth before that and runs the composite programs after it.

From reading the pack:

- `shaders.properties` has `clouds=off`.
- `gbuffers_hand` writes `DRAWBUFFERS:036`, and `0364` with a reflection setting that is off at the defaults. It
  declares `mc_midTexCoord` and `at_tangent`. There is no `gbuffers_hand_water`.
- `gbuffers_skybasic` and `gbuffers_skytextured` write `DRAWBUFFERS:0`. They read `renderStage` only when
  `IS_IRIS` is defined, which Afterglow does not define. Otherwise stars are recognised by a grey vertex colour,
  and the sun and moon by the side of the sky they are on and by a texture between 16 and 512 texels high.
- The composite, deferred and anti-aliasing code treats a pixel whose depth is 0.56 or less as the hand: the
  range OptiFine and Iris put it in is 0.4375 to 0.5625.

## Scope

In scope:

1. `clouds=off`, `sun=false` and `moon=false` in `shaders.properties`, read after its conditionals. While such a
   pack is on, the game's clouds, sun or moon are not drawn. `clouds=fast` and `clouds=fancy` are a warning and
   are ignored.
2. A sky stage. The game's sky pass is opened with the buffers the pack's sky programs write. The sky disc,
   stars and sunrise are drawn by `gbuffers_skybasic`, else `gbuffers_basic`; the sun, the moon and the End sky
   by `gbuffers_skytextured`, else the first of `gbuffers_textured` and `gbuffers_basic` the pack has; else the
   game's own shader.
3. A hand stage. The game's hand pass is opened with the buffers the pack's hand program writes. Draws in it
   that use the entity vertex format are drawn by `gbuffers_hand`, else the first of `gbuffers_textured_lit`,
   `gbuffers_textured` and `gbuffers_basic` the pack has, else the game's own shader. Everything else in that
   pass keeps the game's shader.
4. Hand depth. After the hand pass, `depthtex0` and `depthtex1` hold, where the hand was drawn, its depth mapped
   into 0.4375 to 0.5625, and the world's depth elsewhere. `depthtex2` stays without the hand.
5. An investigation of the third-person player. A defect in what slices 1 to 8 built is fixed here with a test
   first. A cause that needs a program outside this slice is recorded in the README as what remains.
6. The README's Complementary entry rewritten from what is then on screen, including the light shafts the user's
   picture shows and the bright line at the waterline.

Out of scope:

- `gbuffers_clouds`: vanilla clouds a pack leaves on are drawn by the game.
- `gbuffers_hand_water`; the `renderStage` uniform; custom skyboxes.
- Programs for weather, particles, block entities, translucent entities, glint, beacon beams and lines.
- Entity shadows, a floating-point main target, colour buffers above 7, the cause of the waterline line, and the
  deferred minors of slice 8.

## Design

### Core

- `DrawKind`: `SKY_BASIC` (sky disc and stars), `SKY_SUNRISE`, `SKY_TEXTURED` and `HAND`; a kind has one
  vertex layout, and the sunrise has a vertex colour the disc and stars lack. A new enum `PassStage` (`SKY`,
  `OPAQUE`, `TRANSLUCENT`, `HAND`) replaces the opaque/translucent boolean; each kind belongs to one stage.
- `SamplerNames`: `depthtex2` gets a slot of its own, so that it can stay without the hand.
- `ProgramSelector`: the three specific programs are loadable, with the fallbacks of Scope 2 and 3.
- `PackCompiler`: the gbuffer programs are compiled in four stages, each with its own target list (what its
  programs write, plus buffer 0) and its own sampler check. `CompiledPack` carries a target list per stage. The
  sky stage follows the opaque stage's sampling rules. The hand stage follows the translucent stage's: it may
  sample `depthtex1` and `depthtex2`, and any colour buffer it does not write itself.
- `VertexLayout`: three sky layouts (position; position and colour; position and texture coordinate). In each,
  `gl_Color` is the game's colour modulator, multiplied by the vertex colour where there is one, and `gl_Normal`
  points up. The hand uses the entity layout.
- `PackSettings` (new): the `clouds`, `sun` and `moon` lines, parsed from the processed `shaders.properties` in
  `ShaderPackLoader` beside `GeometryStates` and carried on `ShaderPack`.
- `HandDepth` (new): the mapping from a hand pass depth to the 0.4375 to 0.5625 range, in the convention
  `DepthConvention` already describes, as GLSL for the merge and as a function for the test.
- A shared fallback program that samples the lightmap, or a texture where the sky has none, is not used for
  that part of the sky: a warning, and the game draws it.
- `SamplerBudget` counts the new programs.

### Mod

- `VanillaMapping` maps pipelines by stage: the sky pipelines to the two sky kinds; in the hand stage, the
  entity and item pipelines with the entity vertex format to `HAND`.
- `PipelineVariants`: one set per stage. The sky and hand sets compile up front only the pipelines they route
  to a pack program, and any other pipeline on first use, so the first-frame freeze does not grow by two more
  full sets.
- `GbufferPass`: knows the open stage. It opens the sky pass and the hand pass with the stage's attachments,
  through redirects of the two `createRenderPass` calls (`require = 0`). A pack buffer the sky stage writes is
  cleared when the sky pass opens and not again when the opaque stage opens; the hand stage clears nothing.
- `PassRunner`: `attachExtras` takes the stage. After the hand pass, a full-screen pass merges the hand's depth
  into the textures `depthtex0` and `depthtex1` read. The composites already run after the hand.
- Hooks for the settings (`require = 0`): `CloudRenderer.render` returns at once, and `SkyRenderer.renderSun`
  and `renderMoon` likewise, while an enabled pack says so.
- `PackManager`: one warning each when a pack has a sky or hand program and the hook for it did not run.

### What decides the order of work

Three things have only been read, not run. The plan's first task is a probe on Vulkan and OpenGL:

- which pipelines and vertex formats are bound in the sky pass and in the hand pass, and which depth texture the
  hand pass uses;
- how tall the texture is that the sun and moon are drawn from. If it is taller than 512, Complementary takes
  them for a custom skybox, and the design of the sun and moon draws is revisited with the user before the sky
  stage is built;
- what the third-person player's draws are (Scope 5).

## Failure handling

- A sky or hand program that does not compile follows the gbuffer rule: the pack runs without its gbuffer
  programs and chat says so.
- A failure while the sky or hand pass is opened: the game gets its ordinary pass and the pack is turned off
  after the frame.
- A missing hook: one warning; that part is drawn by the game and the rest of the pack is unaffected. Without
  the hand hook no depth is merged, as today.
- The existing rules hold: a failing pack never crashes the game.

## Testing

Core tests:

- Selection: each new kind's specific program and its fallbacks; a pack with none compiles as before.
- Settings: `clouds=off`, `sun=false`, `moon=false`, a line behind a conditional, `clouds=fancy` (warning), an
  unknown value (warning).
- Stages: the four target lists are what the programs write; a hand program may sample `depthtex1` and a buffer
  the opaque stage wrote, and not one it writes itself; a sky program may not sample a depth texture.
- Rewriter: a legacy sky program compiles against each of the three sky layouts and reads the colour modulator
  as `gl_Color`; a hand program compiles against the entity layout.
- `HandDepth`: the nearest and farthest hand depths map to the ends of the range, in both depth conventions.

Test pack `afterglow-sky-hand-test`: a sky program that paints the sky one flat colour, a hand program that
paints the hand another and writes a mark into a second buffer, `clouds=off`, and a `final` that tints every
pixel whose depth says "hand" and shows the mark. One screenshot then shows the routing, the depth merge and
the absence of clouds.

In game, from screenshots the game saves itself:

1. The test pack on Vulkan and OpenGL: sky and hand in their colours, the hand tinted by `final` and nothing
   else tinted, no clouds, no errors.
2. The slice 1 to 8 test packs: load with no errors on Vulkan; the terrain, shadow and water packs on OpenGL.
3. Complementary at its defaults on Vulkan, with the hand in view, level and looking up, at midday and at
   night; and with `SHADOW_QUALITY=-1` on OpenGL. Pack on and off from the same view, recorded and described in
   the README, whatever they show.
4. The first-frame variant compile times and the frame time for Complementary, before and after, back to back.

For the user, since they need movement or key presses: the hand while walking and swinging, a held item and a
held block, the hand under water, sunrise or sunset, and the third-person view again.

## Done means

- All core tests pass and every in-game line above that does not need the user is checked.
- Complementary shows no vanilla clouds, and its hand and sky are drawn by its own programs. If a picture is
  wrong, the cause is investigated: a defect of this slice is fixed with a test first; one that needs a feature
  outside this slice is recorded in the README as what remains, and the slice still counts as done.
