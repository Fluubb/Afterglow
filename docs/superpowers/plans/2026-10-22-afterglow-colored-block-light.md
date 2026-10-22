# Coloured Block Light Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The built-in pack lights the world with block light in each source's colour, stopped by walls, tinted by
stained glass, with sharp block-light shadows on the higher presets, and sunlight through stained glass with Sodium.

**Architecture:** The mod fills a pack-declared 3D image with the blocks around the camera straight from the client
level's chunk sections (never the shadow pass), plus a per-section stamp image, and runs a new Iris-style `begin`
compute stage every frame whether or not the shadow pass runs. The pack flood-fills coloured light through that
volume in `begin`, shades with it in `deferred1` and the forward programs, and on higher presets traces rays through
the volume to the few nearest lights for sharp shadows.

**Tech Stack:** Java 26 Fabric mod on the game's Vulkan device (LWJGL Vulkan, `PackImages`, `ComputePrograms`); core
library with JUnit 5 tests; GLSL 430 pack shaders compiled through shaderc in `BuiltinPackTest`.

**Spec:** `docs/superpowers/specs/2026-10-22-afterglow-colored-block-light-design.md`

## Global Constraints

- Work only in the worktree `D:/Coding/minecraft-vulkan-build-light`, branch `colored-light` (from main `6e3e4de`).
  Check `git branch --show-current` before each commit. Never switch branches in `D:/Coding/minecraft-vulkan-build`.
- Two other sessions share the project (clouds on `clouds-c1` in the main checkout, fog/water in
  `minecraft-vulkan-build-fogwater`). **Message them (SendMessage; find them with ListAgents) before every Gradle run
  and every game launch, wait for their ack, and say "done" afterwards.** The helper scripts in the main checkout's
  `.superpowers/sdd` (shot.sh, run4.sh, gh.sh, measure*.sh) kill every project java process and overwrite
  `run/config/afterglow.json`: back it up and restore it after each batch.
- The game's run directory is shared: before the first launch, link it as the fog/water worktree does:
  `cmd //c mklink /J run ..\\minecraft-vulkan-build\\run` from the worktree root (check `run` doesn't exist first).
- The clouds session is adding a uniform in `FrameState`, `FrameStates`, `UniformLayout` and their tests, and editing
  `settings.glsl`, `shaders.properties`, `uniforms.glsl`, `lib/reflect.glsl` and the lang file. Keep this plan's edits
  to those files small and in their own blocks; put new code in new files.
- `shaders/` = `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/` throughout.
- Build: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`; core tests `./gradlew :core:test --rerun`; one class
  `./gradlew :core:test --tests '*NAME*' --rerun`; the mod `./gradlew build`.
- Reference to read first: Complementary Reimagined r5.9.3 in `run/shaderpacks/ComplementaryReimagined_r5.9.3.zip`
  (`shaders/program/shadowcomp.glsl`, `shaders/lib/voxelization/*`, `shaders/lib/lighting/mainLighting.glsl` coloured
  light parts). Read it with Python `zipfile`; never copy it into the repo. Don't copy its code: write our own.
- Cell format (the mod writes, the pack reads; image `r16ui`): bits 0-7 pack material id (`BlockIds.idFor`, 0 = none),
  bits 8-11 `BlockState.getLightEmission()`, bit 12 opaque (the game's `isSolidRender` for a full cube), bits 13-15 zero.
- Section stamp (image `r32ui`, one texel per 16x16x16 section): `(1u << 31) | (sx & 0x7FF) | ((sz & 0x7FF) << 11) |
  ((sy & 0x1FF) << 22)`, where sx, sy, sz are section coordinates (block >> 4). 0 = never filled.
- Toroidal addressing everywhere: a world cell `c` lives at texel `c mod size` (positive mod); a section `s` at texel
  `s mod (size / 16)`. Volume sizes are multiples of 16 on every axis.
- Budgets (spec part 6): flood-fill light ≤ 10% of a preset's GPU frame in the cave view; sharp shadows ≤ 20%; volume
  filling ≤ 0.3 ms render-thread time in any frame while flying, no larger spike after a teleport.
- Existing material ids keep their meaning (`MAT_PLANT 1` … `MAT_LIGHT_FAINT 8`); new ids stay below 255 (world
  reflections store material + 1 in `r8ui`).
- Never place blocks in the test world from screenshot commands. Build test rooms by hand-run commands in a game
  left running past an autosave (> 5 min). Leftover test blocks are fine: write their coordinates into the memory file.
- Commit messages: the repo's style (one plain sentence of what changed and why), ending with
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and
  `Claude-Session: https://claude.ai/code/session_017Kzf3tpMo6yfmf2xQbzZqz`.

## Review Focus

1. Teleporting or flying fast: no "ghost" light from blocks that were in a texel before (toroidal reuse), and no
   frame spike. Pinned by `aTexelReusedForANewSectionIsNotValidUntilFilled` (Task 3) and the teleport check in Task 5.
2. Placing or breaking a torch, with Sodium and without: the light appears/vanishes within a fraction of a second.
   Pinned by the place/break check in Task 5 (both renderers).
3. Shadow pass off (Potato, `SHADOWS=false`, Nether, End): coloured light still runs. Pinned by
   `beginRunsWithoutAShadowProgram` (Task 4) and `colouredLightRunsInEveryDimensionAndWithoutShadows` (Task 6).
4. Without the pack's images (OpenGL backend, a GPU without storage images): the pack compiles, declares nothing new,
   warns nothing, and lights as today. Pinned by `withoutImagesBlockLightIsAsToday` (Task 6).
5. The volume edge and unfilled sections: light blends into today's light-map light, no line. Pinned by the edge
   check in Task 7 (Light Range at its smallest, walk to the edge of a lit area).

---

### Task 1: Sunlight through stained glass with Sodium

**Files:**
- Investigate: `src/main/java/dev/afterglow/mod/sodium/SodiumShadows.java` (`draw(RenderPass, boolean translucent, …)`
  at 135), `src/main/java/dev/afterglow/mod/ShadowPass.java`, `src/main/java/dev/afterglow/mod/TerrainShadows.java`
- Modify: whichever of those the cause is in
- Test: in game (both renderers)

- [ ] **Step 1: Reproduce.** Use superpowers:systematic-debugging. Scene: a 5x5 red stained-glass roof 3 blocks above
  white concrete, noon, Sodium in `run/mods`. Shoot with and without Sodium (move the Sodium and Lithium jars out of
  `run/mods` with the game stopped). Expected now: tint without Sodium, no shadow at all with Sodium.
- [ ] **Step 2: Find the cause** by checking, in this order: whether `SodiumShadows` draws the translucent pass into
  the shadow target at all, whether its translucent sections are culled away (SurfaceCull, the translucent section
  list being empty in the shadow frustum), and whether the shadow pipeline variant for translucent terrain discards
  everything (blend/alpha). Write the finding in the commit message.
- [ ] **Step 3: Fix it** where it starts. The pack's code (`lib/lighting.glsl` 111-118) stays as it is.
- [ ] **Step 4: Check:** both renderers show a red patch on the concrete; the opaque shadows of a nearby tree are
  unchanged; `-Dafterglow.frameTimes=true` shadow pass time with Sodium within 5% of before.
- [ ] **Step 5: Run `./gradlew :core:test --rerun` and `./gradlew build`.** All pass.
- [ ] **Step 6: Commit.**

### Task 2: The pack asks for a block volume

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/NativePasses.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPackLoader.java` (where `NativePasses.parse` is called, to
  check the named images against `ImageDirectives`)
- Test: `core/src/test/java/dev/afterglow/core/NativePassesTest.java`

**Interfaces:**
- Produces: `NativePasses` gains `Optional<BlockVolumeRequest> blockVolume()`, with
  `public record BlockVolumeRequest(String cellsImage, String sectionsImage)` in `NativePasses`, parsed from
  `afterglow.blockVolume = <cellsImage> <sectionsImage>`. `NativePasses.NONE` has it empty.
- Produces: a load-time check (warning, request dropped) that `cellsImage` is a 3D `r16ui` image with all sizes
  multiples of 16, `sectionsImage` a 3D `r32ui` image of exactly cells size / 16, neither `clear`.

- [ ] **Step 1: Write the failing tests** in NativePassesTest:
  `readsABlockVolumeRequest` (`afterglow.blockVolume = blocks_img sections_img` → both names);
  `aBlockVolumeNeedsTwoNames` (one name → empty, one warning naming the line);
  and a load test `aBlockVolumeMustMatchItsImages` (sizes 120x64x128 → dropped with a warning saying "multiple of 16";
  a sections image of the wrong size → dropped; wrong formats → dropped; a correct pair → kept).
- [ ] **Step 2: Run them:** `./gradlew :core:test --tests '*NativePassesTest*' --rerun` — FAIL (no such method).
- [ ] **Step 3: Implement** in `NativePasses.parse` next to the `afterglow.pass.` keys, and the image check in the loader.
- [ ] **Step 4: Run the core suite** — all pass.
- [ ] **Step 5: Commit.**

### Task 3: Block volume logic (core, no game)

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/BlockVolume.java`
- Test: `core/src/test/java/dev/afterglow/core/BlockVolumeTest.java`

**Interfaces:**
- Produces (`public final class BlockVolume`):
  - `static int cell(int packId, int emission, boolean opaque)` — the cell format in Global Constraints; ids above 255
    become 0 (logged once by the caller).
  - `static int stamp(int sx, int sy, int sz)` — the stamp format in Global Constraints.
  - `BlockVolume(int sizeX, int sizeY, int sizeZ)` (cells; multiples of 16).
  - `void moveTo(int cameraBlockX, int cameraBlockY, int cameraBlockZ)` — the window is the sections whose centres are
    within half the size of the camera's section on each axis; sections entering it are queued.
  - `void sectionChanged(int sx, int sy, int sz)` — queues it if inside the window; duplicates collapse.
  - `void sectionUnloaded(int sx, int sy, int sz)` — queues it to be written as empty (cells 0, stamp written).
  - `List<int[]> nextSections(int max)` — the queued sections nearest the camera first, at most `max`, removed from the
    queue; `int queued()`.
  - `static int[] texelOf(int sx, int sy, int sz, int sizeX, int sizeY, int sizeZ)` — the section's texel origin in
    the cells image (multiply by 16 inside), toroidal.

- [ ] **Step 1: Write the failing tests:**
  - `packsACell`: `cell(3, 14, true) == 3 | 14 << 8 | 1 << 12`; `cell(300, 0, false) == 0`.
  - `stampsASection`: `stamp(0,0,0) == 1 << 31`; `stamp(-1, 2, 5)` equals the formula with `-1 & 0x7FF`.
  - `wrapsSectionsAroundTheVolume`: size 128x64x128 → `texelOf(-1, 0, 8, …)` is `{7, 0, 0}`.
  - `queuesTheWholeWindowFirstThenOnlyTheNewSlab`: first `moveTo` queues 8x4x8 = 256 sections; a move of one section
    in x queues 4x8 = 32 more.
  - `nearestSectionsComeFirst`: after `moveTo(0,0,0)`, the first section from `nextSections(1)` is the camera's own.
  - `aTexelReusedForANewSectionIsNotValidUntilFilled`: sections `s` and `s + (8,0,0)` share a texel; after moving so
    the second replaces the first, the second is queued, and `stamp` of the two differ.
  - `changesOutsideTheWindowAreIgnored` and `aChangedSectionIsQueuedOnce`.
- [ ] **Step 2: Run them** — FAIL.
- [ ] **Step 3: Implement.** A `LinkedHashSet<Long>` of packed section coordinates for the queue; sort by distance in
  `nextSections`.
- [ ] **Step 4: Run** `./gradlew :core:test --tests '*BlockVolumeTest*' --rerun` — PASS; then the core suite.
- [ ] **Step 5: Commit.**

### Task 4: The `begin` compute stage

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPackLoader.java` (the `shadowcomp` loop at ~154: a second loop
  for `stageNames("begin", false)`, not gated on a shadow program)
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java` (`beginPrograms` beside `computePrograms`)
- Modify: `core/src/main/java/dev/afterglow/core/PackCompiler.java` (compile them as shadowcomp is compiled;
  `CompiledPack.beginPrograms()`; a failure leaves them all out with `beginError()`)
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (create a second `ComputePrograms` for them when
  `images != null`, without requiring `shadowPass`; dispatch at the top of `renderShadows`, before the shadow pass and
  before `images.clearForFrame()` is skipped — `clearForFrame` must run once a frame even with no shadow pass)
- Modify: `src/main/java/dev/afterglow/mod/vulkan/ComputePrograms.java` only if the samplers a `begin` program may
  read (noise, pack textures; not the shadow map) need a separate `Textures`
- Test: `core/src/test/java/dev/afterglow/core/ComputeCompileTest.java`

**Interfaces:**
- Produces: `ShaderPack.beginPrograms()` / `PackCompiler.CompiledPack.beginPrograms()` (`List<ComputeProgram>`, run
  order `begin`, `begin1`, … `begin99`), dimension folders honoured (`world-1/begin.csh`), `program.begin.enabled`
  honoured. Uniforms are the same as shadowcomp's.

- [ ] **Step 1: Write the failing tests:** `loadsBeginProgramsInOrder` (a test pack with `begin.csh` and `begin1.csh`
  → names `[begin, begin1]`); `beginRunsWithoutAShadowProgram` (no shadow.vsh/fsh → still loaded);
  `beginNeedsTheImages` (custom images off → not loaded, one warning as for shadowcomp);
  `beginFollowsTheDimensionFolder` (`world-1/begin.csh` replaces the root one in `minecraft:the_nether`).
- [ ] **Step 2: Run them** — FAIL.
- [ ] **Step 3: Implement** the loader, pack and compiler parts.
- [ ] **Step 4: Run the core suite** — PASS.
- [ ] **Step 5: Implement the PassRunner part.** `timer.begin("begin")`/`end` around the dispatch so
  `-Dafterglow.frameTimes=true` logs it.
- [ ] **Step 6: Check in game** with a throwaway test pack under `testpacks/afterglow-begin-test` (a `begin.csh` that
  counts frames into a 1x1 image and a `final.fsh` that shows it as a colour cycle), with `SHADOWS` off: the colour
  cycles. Keep the test pack (it documents the stage).
- [ ] **Step 7: Run `./gradlew build`**, then **commit.**

### Task 5: The mod fills the volume

**Files:**
- Create: `src/main/java/dev/afterglow/mod/BlockVolumeFiller.java` (reads sections, packs cells, holds the
  `BlockVolume`)
- Create: `src/main/java/dev/afterglow/mod/vulkan/BlockVolumeUpload.java` (staging buffer, `vkCmdCopyBufferToImage`
  into the pack images in `VK_IMAGE_LAYOUT_GENERAL`, then a transfer → compute barrier)
- Create: `src/main/java/dev/afterglow/mod/mixin/BlockChangesMixin.java` (block changes and chunk load/unload on the
  client level) and register it in the mixins json
- Modify: `src/main/java/dev/afterglow/mod/vulkan/PackImages.java` (`long vkImage(String name)` and the image's size)
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (own a filler when `pack.nativePasses().blockVolume()` is
  present; upload before the `begin` dispatch)

**Interfaces:**
- Consumes: `NativePasses.BlockVolumeRequest` (Task 2), `BlockVolume` (Task 3), `BlockIds.idFor(BlockState)`, begin
  dispatch point (Task 4).
- Produces: each frame, before `begin`, the cells and sections images hold every filled section in the window with
  its stamp; unfilled texels have a stamp that doesn't match.

- [ ] **Step 1: Find the hooks** in the decompiled 26.3 client (`ClientLevel` block updates from the server,
  `ClientChunkCache` chunk replace/drop) that fire with and without Sodium; Sodium must not overwrite them. Prefer
  hooks on `ClientLevel` / `ClientChunkCache` over `LevelRenderer`, which Sodium replaces.
- [ ] **Step 2: Implement the filler.** Each frame: `moveTo(camera)`, then take sections from `nextSections` until
  0.3 ms of render-thread time is used (measure with `System.nanoTime`; at least one section a frame). For each:
  read the `LevelChunkSection` (an all-air or missing section writes zeros fast), pack 4096 cells as `short`s into
  the staging buffer, and the stamp. Stained glass and panes are not opaque; leaves are not opaque (light passes them
  as the game's own light does: use the game's light-blocking test, `getLightBlock`, > 14 counts as opaque —
  write that choice in the class comment).
- [ ] **Step 3: Implement the upload**: one `VkBufferImageCopy` per section (16x16x16 at its toroidal texel) and one
  per stamp texel, recorded on the frame's command buffer before `begin`.
- [ ] **Step 4: Add `-Dafterglow.blockVolumeStats=true`**: logs every 2 s the queued sections, sections written per
  frame, and the largest per-frame fill time.
- [ ] **Step 5: Check in game** (message the other sessions first) with a debug view: temporarily paint the cells
  image's emission and opaque bits at each pixel's world position in `final` of the built-in pack (do it in Task 6's
  first shader, or a scratch copy of it; don't commit the debug view). Checks: walls and torches line up with the
  blocks on screen in a cave; placing and breaking a torch shows within a fraction of a second with Sodium and without;
  `/tp` 2000 blocks away and back: no ghost blocks, stats show no frame over 0.3 ms filling; creative sprint-fly for
  20 s in a straight line: the largest fill time ≤ 0.3 ms. If 0.3 ms can't be met, move reading/packing to a worker
  thread that hands finished sections to the render thread, and check again.
- [ ] **Step 6: Run `./gradlew :core:test --rerun` and `./gradlew build`**, then **commit.**

### Task 6: Coloured flood-fill light in the pack

**Files:**
- Create: `shaders/lib/blocklight.glsl` (the volume, the colour table, `lightAt`)
- Create: `shaders/begin.csh` and `shaders/world-1/begin.csh`, `shaders/world1/begin.csh` (thin wrappers that define
  `NETHER`/`END` and include the root program, as the other `world-1`/`world1` files do)
- Modify: `shaders/block.properties` (split `block.10003`, `block.10008`, `block.10007`)
- Modify: `shaders/lib/settings.glsl` (ids, `isLight`, `isFaintLight`, `isGlass`, options)
- Modify: `shaders/lib/opaque.glsl`, `shaders/gbuffers_water.vsh`, `shaders/shadow.vsh`, `shaders/lib/worldtrace.glsl`
  (every `== MAT_LIGHT`, `== MAT_LIGHT_FAINT`, `== MAT_GLASS` becomes the helper)
- Modify: `shaders/shaders.properties` (images, `afterglow.blockVolume`, `program.begin.enabled`, options on the
  LIGHTING page, sliders)
- Modify: `shaders/lang/en_us.lang`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Produces in `lib/settings.glsl`: `#define COLORED_LIGHT 1 // [0 1]`, `#define LIGHT_RANGE 128 // [64 96 128 192]`
  (horizontal cells; height 64 for 64/96, 96 for 128/192), and `#define COLORED_LIGHTING` when
  `COLORED_LIGHT == 1 && defined IRIS_FEATURE_CUSTOM_IMAGES` (no shadow condition; all dimensions).
- Produces ids: light colours 20-39, faint lights 40-49, glass colours 50-69 (ice stays `MAT_GLASS 7`). `MAT_LIGHT 3`
  and `MAT_LIGHT_FAINT 8` stay for blocks the table doesn't name. `bool isLight(int m)`, `bool isFaintLight(int m)`,
  `bool isGlass(int m)`.
- Produces in `lib/blocklight.glsl` (inside `#ifdef COLORED_LIGHTING`): `vec3 lightColor(int id)` and
  `vec3 glassColor(int id)` (the table; hues per spec goal 1, values the builder's), `bool volumeValid(ivec3 cell)`
  (stamp check), and `vec3 lightAt(vec3 playerPos, vec3 worldNormal, out float weight)` — the filtered flood-fill
  light at the point pushed half a block along the normal, in linear colour; `weight` 1 inside valid volume, 0 where
  it is invalid or outside (light 0 there).
- Produces `#define GLASS_TINT 1.0 // [0.0 0.25 0.5 0.75 1.0]`: how strongly glass colours light through it, applied
  in `begin.csh` and to the sun tint in `lib/lighting.glsl` (`mix(vec3(1), glass, GLASS_TINT)`), on the LIGHTING page.
- Images: `blocks_img`/`blocks_sampler` `r16ui` (LIGHT_RANGE x height x LIGHT_RANGE), `sections_img`/`sections_sampler`
  `r32ui` (size / 16), `light_a_img`/`light_a_sampler` and `light_b_img`/`light_b_sampler` `rgba16f` (same as blocks),
  `light_stamps_img` `r32ui` (sections size; the pack's own copy of the stamps it has lit). None `clear`.

- [ ] **Step 1: Write the failing tests** in BuiltinPackTest:
  - `colouredLightRunsInEveryDimensionAndWithoutShadows`: in the overworld, the Nether and the End, and with
    `SHADOWS=false`, `beginPrograms()` names `[begin]`, the five images exist with the sizes above, and
    `nativePasses().blockVolume()` is `blocks_img sections_img`.
  - `withoutImagesBlockLightIsAsToday`: with `IrisFeatures.macros(false)` no begin program, no new image, no warning.
  - `theColouredLightOptionTurnsItAllOff`: `COLORED_LIGHT=0` → no begin program, no new image.
  - `everyLightRangeCompiles`: 64, 96, 128, 192.
  - `torchesAndSoulTorchesHaveDifferentIds`: parse `block.properties` with `BlockProperties` and check torch, soul
    torch, redstone torch (lit), red/blue stained glass and red pane get different ids in their ranges; lava and
    glowstone are still lights; amethyst cluster is a faint light; ice is 7.
- [ ] **Step 2: Run them** — FAIL.
- [ ] **Step 3: Implement the ids and helpers**, keep every existing glow and glass look the same (only the
  comparisons change).
- [ ] **Step 4: Implement `begin.csh`:** for each cell, ping-pong by `frameCounter` parity: if its section's stamp in
  `sections_sampler` differs from `light_stamps_img`, write 0 light (and, one invocation per section, update the
  pack's stamp copy after the fill, so the next frame lights it); opaque cells 0; else the sum of the six neighbours'
  light (toroidal, invalid neighbours count 0) times the falloff that makes a level-15 light reach about 15 cells,
  times the glass colour for glass cells, plus `lightColor(id) * emission / 15` for its own emission.
- [ ] **Step 5: Run the core suite** — PASS (including `everyOptionAndPageHasANameAndADescription`,
  `everyPresetCompiles`).
- [ ] **Step 6: Commit.**

### Task 7: Shading with the coloured light

**Files:**
- Modify: `shaders/lib/lighting.glsl` (`shade()` block-light line at ~170: a hook calling `blockLightColor(...)`)
- Modify: `shaders/lib/blocklight.glsl` (`vec3 blockLightColor(vec3 viewPos, vec3 normal, float lightmapLevel)`)
- Modify: `shaders/program/deferred1.glsl`, `shaders/lib/forward.glsl` (pass what the hook needs, if anything)
- Modify (mod): `core/src/main/java/dev/afterglow/core/UniformLayout.java`, `core/src/main/java/dev/afterglow/core/GameValues.java`,
  `src/main/java/dev/afterglow/mod/GameReadings.java` — `afterglowHeldBlockId` / `afterglowHeldBlockId2` (INT): the
  pack id of the held item's block (`BlockItem` default state through `BlockIds.idFor`), 0 otherwise
- Test: `core/src/test/java/dev/afterglow/core/UniformLayoutTest.java`, `BuiltinPackTest.java`

**Interfaces:**
- Consumes: `lightAt` (Task 6).
- Produces: `vec3 blockLightColor(vec3 viewPos, vec3 normal, float lightmapLevel)`: with `COLORED_LIGHTING`, the
  volume's light with a soft clamp (`x / (1 + x / 1.6)` per channel, scaled so a single bare torch matches today's
  `warm * pow(level, 2.6) * 1.6` at 1, 4 and 8 blocks within 10%), Warmth shifting every colour toward warm, mixed with
  today's light-map term by `weight` and by a fade over the last 8 cells of the volume; the held light coloured by
  `lightColor(afterglowHeldBlockId)` when it's a light id, else today's warm colour. Without `COLORED_LIGHTING`,
  exactly today's expression.

- [ ] **Step 1: Write the failing tests:** `UniformLayoutTest.declaresTheHeldBlockIds` (both INT, global);
  `BuiltinPackTest.theShadeHookIsTodaysLightWithoutColouredLight` (with `COLORED_LIGHT=0` the compiled deferred1
  source doesn't mention `blocks_sampler`).
- [ ] **Step 2: Run them** — FAIL.
- [ ] **Step 3: Implement** the uniform (coordinate the merge with the clouds session's uniform: tell it which lines
  you add) and the shading.
- [ ] **Step 4: Run the core suite** — PASS.
- [ ] **Step 5: Check in game** (message the others first), building test rooms by hand in a running game and noting
  coordinates: torch room with a one-block wall (far side dark, light round a doorway); soul lantern beside a torch
  (blue and orange mix); torch behind a red pane (red light beyond); a cave lit by torches; the Nether near lava and
  soul fire; holding a soul torch; Light Range 64 walking out of a lit area (no edge line); placing/breaking a torch.
  Compare a plain torch room with `COLORED_LIGHT=0`: brightness about the same. Show the user the pictures.
- [ ] **Step 6: Commit.**

### Task 8: Sharp block-light shadows

**Files:**
- Create: `shaders/begin1.csh` (+ `world-1/`, `world1/` wrappers): the light list
- Create: `shaders/lib/blockshadows.glsl`: the per-pixel trace
- Modify: `shaders/lib/blocklight.glsl` (combine with the flood fill), `shaders/program/deferred1.glsl`
- Modify: `shaders/lib/settings.glsl`, `shaders/shaders.properties`, `shaders/lang/en_us.lang`
- Test: `BuiltinPackTest.java`

**Interfaces:**
- Produces: `#define BLOCK_SHADOWS 0 // [0 2 4 8]` (lights traced per pixel), `BLOCK_SHADOW_REGION 8` (cells per
  region side); image `light_list_img` `rgba32ui` with one texel per region holding up to 8 lights (cell position
  packed + id), `clear` false, written by `begin1`; `float traceBlockLight(ivec3 from, ivec3 light, out vec3 tint)`
  (3D DDA through `blocks_sampler`, opaque stops, glass tints, at most 16 cells).
- Combination rule: for each traced light, its share of the flood fill at the pixel is replaced by its direct
  contribution × visibility, so a light is never counted twice; the flood fill alone lights everything else, and in a
  shadow the pixel keeps 25% of that light's flood-fill share so shadows aren't black (the flood fill already flows
  round corners).
- Only `deferred1` traces; forward programs (water, entities, hand, particles) use the flood fill alone.

- [ ] **Step 1: Write the failing tests:** `blockShadowsCompileAtEveryCount` (0, 2, 4, 8) and
  `blockShadowsNeedColouredLight` (`BLOCK_SHADOWS=4 COLORED_LIGHT=0` → no `begin1`, no list image).
- [ ] **Step 2: Run them** — FAIL.
- [ ] **Step 3: Implement** `begin1.csh` (per region: scan its cells and the neighbouring regions' for emission > 0,
  keep the brightest/nearest 8), the trace, and the combination. Jitter the light point within its block by an
  IGN/frame-varying offset so TAAU softens the edge.
- [ ] **Step 4: Run the core suite** — PASS.
- [ ] **Step 5: Check in game:** a torch on the floor with a stone pillar 3 blocks away shows the pillar's shadow
  pointing away; standing still 5 s it doesn't crawl (use `.superpowers/sdd/flick.sh` from the main checkout);
  a red pane between torch and wall tints the lit patch.
- [ ] **Step 6: Commit.**

### Task 9: Measure and set the presets

**Files:**
- Modify: `shaders/shaders.properties` (`profile.*` lines at 206-210, possibly a new `profile.EXTREME` and the
  profile list), `shaders/lang/en_us.lang`
- Modify: `docs/superpowers/specs/2026-10-22-afterglow-colored-block-light-design.md` (a Results section)
- Modify: README's built-in pack section if it lists features per preset
- Test: `BuiltinPackTest.java`

- [ ] **Step 1: Measure** (message the others; nothing else may use the GPU): 1080p, Sodium + Lithium, views: torch
  room, torch-lit cave, outdoor noon. For each preset P: P as is, P + `COLORED_LIGHT=1` at the Light Range that fits,
  P + `BLOCK_SHADOWS` 2/4/8 — all in one batch per preset (`measure3.sh` with the options as its 5th argument).
  Record GPU frame, the `begin`/`begin1`/`deferred1` pass times, and CPU frame time standing still.
- [ ] **Step 2: Decide** by the budgets in Global Constraints: each preset gets the largest Light Range and
  `BLOCK_SHADOWS` that fit; a preset that fits neither keeps `COLORED_LIGHT=0`. If `BLOCK_SHADOWS=2` doesn't fit Ultra,
  add `profile.EXTREME` (Ultra plus the largest `BLOCK_SHADOWS` that fits 20% of Extreme's own frame) and keep Ultra
  without it.
- [ ] **Step 3: Write the failing test** `presetsCarryTheMeasuredLightSettings` with the decided values per profile.
- [ ] **Step 4: Run it** — FAIL; **set the profiles**, run the core suite — PASS.
- [ ] **Step 5: Write the Results table** into the spec, and the facts (test-room coordinates, measured numbers,
  hooks used) into the memory file `afterglow-colored-light.md`.
- [ ] **Step 6: Commit.** Merging to main is at the user's word.
