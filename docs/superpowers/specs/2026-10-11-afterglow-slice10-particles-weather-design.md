# Afterglow slice 10: particles, weather and translucent entities through the pack's programs

Date: 2026-10-11
Status: design approved in conversation; this document awaits the user's review
Builds on: slices 1 to 9 (merged at `494afbe`)

## Purpose

After slice 9, Complementary Reimagined r5.9.3 draws terrain, entities, water, the sky and the hand itself. What
the game still draws with its own shaders, inside a picture the pack then tone-maps, is the rest of the main
pass: particles, rain and snow, translucent entities, and a few special effects. The one outright wrong-looking
thing in the user's screenshots of 2026-10-11 is of this kind: small particles under water show as dark squares.

Slice 10 draws particles, weather and translucent entities with the pack's programs, and finds out whether block
entities can be given the pack's own block program. It is judged by Complementary at its default settings on
Vulkan drawing particles and rain with its own programs, with the under-water picture looked at again.

## Evidence

From reading the game (signatures and bytecode; not yet run):

- Nothing here has a pass of its own. `LevelRenderer.executeSolid` draws solid terrain and then the feature
  frame's solid phase; `executeClassicTransparency` draws the frame's translucent phase, translucent terrain,
  the frame's after-terrain phase, clouds, weather and the world border. These are the two stages of the main
  pass Afterglow already has.
- `OPAQUE_PARTICLE`, `TRANSLUCENT_PARTICLE` and `WEATHER` use one vertex format, `DefaultVertexFormat.PARTICLE`:
  position, texture coordinate, colour, lightmap coordinate, and no normal. They sample a texture and the
  lightmap. Weather blends, does not cull and does not write depth.
- Entities and block entities are submitted to the same collector (`submitEntities`, `submitBlockEntities`) and
  drawn with the same entity pipelines. A block entity is therefore already drawn by the pack's
  `gbuffers_entities` today; at the draw, nothing says which of the two it is.

Not known:

- Which phase, and so which stage, opaque particles are drawn in.
- The cause of the dark squares. That the pack drawing its own particles removes them is an expectation.

From reading the pack:

- It has `gbuffers_weather` (`DRAWBUFFERS:0`, or `04` with a setting), `gbuffers_entities_translucent`,
  `gbuffers_block` and `gbuffers_block_translucent`. It has no `gbuffers_particles` and no
  `gbuffers_textured_lit`: its particles are drawn by `gbuffers_textured` (`DRAWBUFFERS:063`), a program that
  compiles today and is used for nothing.
- It declares `entityId` and `blockEntityId`. Afterglow provides neither.

## Scope

In scope:

1. Particles. Opaque and translucent particles are drawn by `gbuffers_particles` (the translucent ones try
   `gbuffers_particles_translucent` first), else the first of `gbuffers_textured_lit`, `gbuffers_textured` and
   `gbuffers_basic` the pack has, else the game's own shader.
2. Weather. Rain and snow are drawn by `gbuffers_weather`, else the same three shared programs, else the game's
   own shader.
3. Translucent entities. Draws with the translucent entity and item pipelines in the translucent stage are drawn
   by `gbuffers_entities_translucent`, else `gbuffers_entities`, else the shared programs, else the game's shader.
4. The hand stage maps every pipeline with the entity vertex format, not a fixed list of seven (a deferred minor
   of slice 9).
5. A probe of block entities: whether a mark saying "block entity", and which one, can be carried from where it
   is submitted to where it is drawn, at a cost the user would accept without being asked. If it can,
   `gbuffers_block` (else `gbuffers_terrain`) draws block entities and `blockEntityId` is provided. If it
   cannot, block entities stay on `gbuffers_entities`, the README says so, and the finding is written down for
   a slice of its own.
6. The README's Complementary entry rewritten from what is then on screen.

Out of scope:

- `entityId`; `gbuffers_block_translucent` unless Scope 5 lands and it costs nothing more.
- Programs for glint, beacon beams, lightning, lines, the damaged-block overlay, glowing entities, spider eyes
  and `gbuffers_clouds`; the End's sky.
- Entity shadows, a floating-point main target, colour buffers above 7.
- Performance. Load time and frame time are measured and reported; getting load back under two seconds is a
  slice of its own.
- The other deferred minors of slices 8 and 9.

## Design

### Core

- `DrawKind`: `PARTICLE` and `TRANSLUCENT_PARTICLE`, `WEATHER` and `TRANSLUCENT_ENTITY`. `WEATHER`,
  `TRANSLUCENT_PARTICLE` and `TRANSLUCENT_ENTITY` belong to the translucent stage; `PARTICLE` to the stage the
  probe finds opaque particles in. If the game draws one particle pipeline in both stages, there is a kind for
  each stage, as a kind belongs to one stage.
- `VertexLayout`: a particle layout for the particle and weather kinds (position, texture coordinate, colour,
  lightmap coordinate; `gl_Normal` points up, as for the sky). The translucent entity kind uses the entity layout.
- `ProgramSelector`: `gbuffers_particles`, `gbuffers_particles_translucent`, `gbuffers_weather` and
  `gbuffers_entities_translucent` are loadable, with the fallbacks of Scope 1 to 3.
- `PackCompiler`: the new kinds compile in their stages under the rules those stages already have. The slice 9
  rule is extended to them: a shared program, or `gbuffers_entities` standing in for the translucent entity
  program, that cannot be compiled for a new kind is not used for it, with a warning, and the game draws that
  kind. A program written for one kind that does not compile follows the gbuffer rule as before.
- `blend.<program>` and `alphaTest.<program>` in `shaders.properties` apply to the new programs as they do to
  `gbuffers_water`. Without a line, a kind keeps the blending of the game's pipeline it replaces.
- `SamplerBudget` counts the new programs.
- If Scope 5 lands: a `BLOCK_ENTITY` kind in the opaque stage with the entity layout, `gbuffers_block` loadable
  with `gbuffers_terrain` as its fallback only where that program compiles against the entity layout, and
  `blockEntityId` from the pack's `block.properties` ids.

### Mod

- `VanillaMapping`: the two particle pipelines and `WEATHER` to their kinds; in the translucent stage, the
  pipelines with the entity vertex format that blend to `TRANSLUCENT_ENTITY`; in the hand stage, every pipeline
  with the entity vertex format to `HAND`. Pipelines whose shader does something a pack program does not
  (glint, dissolve, emissive, eyes, energy swirl, beacon beam, crumbling, entity shadow, text) are listed as
  left to the game, each with the reason.
- `PipelineVariants`: the new pipelines join the sets of the stages they are drawn in. The first-frame compile
  times are measured before and after.
- Nothing new in `GbufferPass` or `PassRunner` is expected: the stages, their attachments and their clears
  exist. A buffer only the new translucent kinds write is cleared by the rule slice 8's review added.
- Developer options: none new. Rain comes from `-Dafterglow.screenshotCommand="weather rain"` and particles from
  a `particle` command through the same option.

### What decides the order of work

The plan's first task is a probe on Vulkan and OpenGL, on a throwaway branch:

- which pipelines the particle, weather and translucent entity draws use, and in which stage each is drawn;
- whether the OIT route (`executeOit`) is ever taken in the dev instance; if it is, the design of the
  translucent kinds is revisited with the user before they are built;
- Scope 5: where a block entity's submission could be marked and where that mark could be read at the draw.

## Failure handling

- A shared program that cannot draw a new kind: a warning; the game draws that kind; everything else loads.
- A program written for one new kind that does not compile: the gbuffer rule (the pack runs without its gbuffer
  programs and chat says so).
- The existing rules hold: a failing pack never crashes the game, and a pack that loaded before this slice
  still loads.

## Testing

Core tests:

- Selection: each new kind's specific program and each fallback, in order; a pack with none of them compiles as
  before.
- Layout: a legacy particle program compiles against the particle layout and reads the texture coordinate,
  colour and lightmap coordinate; a weather program likewise.
- Stages: each new kind's buffers appear in its stage's target list and nowhere else; a translucent particle
  program may sample `depthtex1` and may not sample a buffer it writes.
- The fallback rule: a pack that loaded before this slice, whose shared program cannot draw a new kind, still
  loads, with a warning naming the program and the kind.
- `blend.gbuffers_weather` and `alphaTest.gbuffers_particles` are read and applied.

Test pack `afterglow-particles-test`: particles, weather and translucent entities each painted one flat colour,
each writing a mark into a buffer of its own that `final` shows.

In game, from screenshots the game saves itself:

1. The test pack on Vulkan and OpenGL, in rain, with a `particle` command run in view: each kind in its colour,
   no errors. A translucent entity is put in view with a `summon` command if one can be (a slime).
2. The slice 1 to 9 test packs: load with no errors on Vulkan; the terrain, shadow, water and sky-hand packs on
   OpenGL, with their pictures looked at.
3. Complementary at its defaults on Vulkan: under water, in rain, and with particles in view, pack on and off
   from the same view; and with `SHADOW_QUALITY=-1` on OpenGL. Recorded and described in the README, whatever
   they show.
4. Load time, the first-frame variant compile times and the frame time for Complementary, before and after,
   back to back.

For the user, since they need movement or key presses: breaking a block, sprinting, a torch's flame and smoke
up close, rain and snow while walking, and anything translucent they have to hand (a slime, stained-glass
armour stands, a held potion).

## Done means

- All core tests pass and every in-game line above that does not need the user is checked.
- Complementary's particles and rain are drawn by its own programs. If a picture is wrong, including the dark
  squares still being there, the cause is investigated: a defect of this slice is fixed with a test first; one
  that needs a feature outside this slice is recorded in the README as what remains, and the slice still counts
  as done.
- The block entity question has an answer: built, or written down with what it would take.

## Changes agreed during the work (2026-10-11)

The probe and a survey of Complementary changed three things, each put to the user:

- Colour buffers 8 to 15 are in scope. At its default settings Complementary's `gbuffers_weather` writes only
  buffer 12 and its `gbuffers_entities_translucent` writes buffer 13; without those buffers neither can be used.
- Any program for particles, weather or translucent entities that cannot be used, whether written for that kind or
  standing in for it, is skipped with a warning and the game draws that kind. Before this slice those programs
  were not loaded at all, so the gbuffer rule would have cost a working pack all its gbuffer programs. Terrain,
  entities, translucent terrain, the sky and the hand keep their rules.
- Block entities are not built here: the probe found that the game's submissions are immutable records batched by
  render type, so a block entity and an entity can share a draw call. They stay on `gbuffers_entities`.

Opaque particles are drawn in the opaque stage, so `PARTICLE` belongs to it. A pack with any program that serves a
translucent kind (now including a bare `gbuffers_entities` or `gbuffers_textured`) has a translucent stage, and so
makes the game take its classic transparency route, as a water program already did.
