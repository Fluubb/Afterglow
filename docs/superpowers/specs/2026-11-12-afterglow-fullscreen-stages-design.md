# Afterglow: the remaining full-screen stages (prepare, begin, setup, fragment shadowcomp)

Date: 2026-11-12
Status: design approved in conversation; this document awaits the user's review
Builds on: `3601923` (branch `ccr-4c89a5fb-cnvfro`)

## Purpose

Afterglow loads a pack's `shadow`, gbuffer, `deferred`, `composite` and `final` programs, and the compute programs
`begin*.csh`, `shadowcomp*.csh` and `deferredN_x.csh` / `compositeN_x.csh`. A pack's other full-screen programs are
never read: a pack that builds a sky or atmosphere table in `prepare`, fills its images once in `setup`, or works on
its shadow map in a fragment `shadowcomp`, runs without them and says nothing. This work loads, compiles and runs
those four kinds. It is judged by: such programs running in the order Iris gives them (with the two differences
named below), and a pack that has none of them behaving exactly as it does today.

## What can be checked where this was written

The core module builds and its tests run (639 passing at the start). The mod module does not build in the container
this was written in: Fabric's and Mojang's servers are not reachable and there is no Java 25. Everything under
"Mod" below is therefore written against the existing code by reading it, and has been neither compiled nor seen in
the game. The README must say so until someone has built and run it.

## Scope

In scope:

1. **`prepare`, `prepare1` to `prepare99`**: full-screen programs (`.fsh`, optional `.vsh`), with the compute
   programs attached to them.
2. **`begin`, `begin1` to `begin99` as fragment programs**: the same, at the very start of the frame. The existing
   `beginN.csh` compute programs keep running as they do.
3. **`setup`, `setup1` to `setup99`**: compute programs, run once after the pack is loaded.
4. **`shadowcomp`, `shadowcomp1` to `shadowcomp99` as fragment programs**: full-screen programs at the shadow map's
   size, writing `shadowcolor0` and `shadowcolor1`. The existing compute form keeps running as it does.

Out of scope, each reported by a warning where a pack has it:

- A compute program whose pass has no fragment program of the same number (Iris runs it alone). It is not run, as
  for `deferred` and `composite` today.
- `final` compute programs, geometry and tessellation stages, the missing gbuffer programs, the shadow program
  variants.
- Per-stage `flip.` and `blend.` lines for the new stages.

## Order in the frame

Iris: `setup` once; then every frame `begin`, shadow, `shadowcomp`, `prepare`, sky, terrain and so on.

Afterglow, for a pack with `begin` or `prepare` fragment programs:

1. `beginFrame` (the head of the level's render): the uniforms are written, then the pack's images marked to be
   cleared are cleared, the block volume is filled, the `begin` compute programs run, then the `begin` fragment
   programs, then the `prepare` programs with their compute programs.
2. The game's sky pass, with the pack's sky programs.
3. Just before the main pass: the shadow pass, `shadowcomp` compute, `shadowcomp` fragment.
4. The rest as now.

Two differences from Iris follow, both accepted:

- `prepare` runs before the shadow pass, so a `prepare` program that samples the shadow map reads the last frame's.
  The other order would put `prepare` after the sky pass, and a sky program reading what `prepare` wrote is the
  commoner use.
- For a pack with **neither** `begin` nor `prepare` fragment programs, step 1's image clears, block volume and
  `begin` compute stay where they are today (just before the main pass). No existing pack changes its frame order.

## Core

### Loader (`ShaderPackLoader`, `ShaderPack`)

- `ShaderPack` gains `preparePrograms`, `beginFragmentPrograms` and `shadowcompFragmentPrograms`
  (`List<ProgramSource>`) and `setupPrograms` (`List<ComputeSource>`).
- The three fragment lists are read by the existing `readStage`: dimension folder first, `program.NAME.enabled`
  honoured, vertex stage optional. Their files join the list read ahead in parallel.
- A pack whose only programs are `prepare` or `begin` ones still fails to load with the existing "no programs
  Afterglow can run" message: nothing of theirs would reach the screen.
- `setup` and its numbered forms are read by `readCompute`, so they need the pack's images like other compute
  programs, and warn in the same words where images are off.
- Compute programs attached to a pass: the pattern that finds `deferredN_x.csh` and `compositeN_x.csh` also finds
  `prepareN_x.csh`. For `prepare` the unlettered `prepareN.csh` is accepted too and runs first, before `_a`.
  (`deferred.csh`, `composite.csh`, `begin_a.csh` and `shadowcomp_a.csh` are left as they are today; the unlettered
  `begin` and `shadowcomp` forms already have their own meaning here.) A `prepare` compute program with no
  `prepare` fragment program of its number gets the existing "is not run: the pack has no ... program" warning.
- `shadowcomp*.fsh` with no `shadow` program loaded: a warning per program, and none is kept.
- `PackTextures` accepts `texture.prepare.NAME` and `texture.begin.NAME`.

### Compiler (`PackCompiler`, `CompiledPack`)

- `CompiledPack` gains `preparePrograms`, `beginFragmentPrograms` (`List<CompiledProgram>`), `prepareError`,
  `setupPrograms` (`List<ComputeProgram>`), `setupError`, `shadowcompFragmentPrograms` (`List<CompiledProgram>`),
  `shadowcompFragmentError`, and `prepareTargets` (`int[]`: the colour buffers the `begin` and `prepare` fragment
  programs write, rising).
- `prepare` and `begin` fragment programs go through `compilePost`. A failure in any of them leaves both lists
  empty and sets `prepareError`; the pack runs without them. Their buffer formats (`colortexNFormat` in their
  sources) count, as a deferred program's do.
- `setup` goes through `compileCompute`; failure sets `setupError`.
- `shadowcomp` fragment programs are rewritten like other post programs, but their draw buffers name shadow colour
  targets: a program that writes a target above 1 fails with the shadow program's message ("Afterglow has
  shadowcolor0 and shadowcolor1"). A program that samples a shadow colour target it also writes is fine (it reads
  the other copy). When the shadow program itself could not be used they are dropped with one warning. Failure sets
  `shadowcompFragmentError`.
- Compute programs attached to `prepare` passes join `passComputePrograms` under the pass's name, as now.
- `SamplerBudget` counts the new fragment programs.

### Tests

New unit tests beside `DeferredLoadTest` and `ComputeCompileTest`: each list loads in order, from a dimension
folder, and is switched off by `program.NAME.enabled`; a broken `prepare` sets `prepareError` and the composites
still compile; `prepareTargets`; `setup` needs images; the `prepare` compute naming and its warning; a `shadowcomp`
fragment program writing `shadowcolor2` is refused; one without a shadow program is dropped. A new
`testpacks/afterglow-prepare-test` loads and compiles in a test: `prepare` writes a gradient to `colortex4`,
`final` shows it in a corner.

## Mod (not compiled here)

### `PassRunner`

- Pipelines for the `begin` and `prepare` fragment programs are built in `init` like the deferred ones; they join
  `allPostPrograms` (sampler warnings) and `noteMipmaps`.
- `beginFrame`, after the uniforms are written and when the pack has such programs: the once-a-frame block (image
  clears, block volume, `begin` compute) runs here, a flag records that it has, and `renderShadows` skips it when
  the flag is set. Then `runStage(beginFragment, ..., "begin", false)` and `runStage(prepare, ..., "prepare", false)`.
- Clears: in `beginFrame`'s clear loop a buffer in `prepareTargets` is cleared like a sky target, and where the
  opaque stage clears its extra buffers at the opening of the main pass, a buffer in `prepareTargets` is left alone
  like a sky target.
- `colortex0`: `runStage` already copies a stage's `colortex0` onto the level's target when the stage ends. Whether
  the game clears that target between `beginFrame` and its sky pass is not known here, so a `prepare` that writes
  `colortex0` is supported in code and unverified. The README says so.
- Depth samplers in these two stages read what `sceneDepth` gives a composite: the last frame's copies.
- `setup`: `ComputePrograms.create(pack.setupPrograms(), images)` in `init`; dispatched once from `beginFrame` on
  the first frame (uniforms are valid by then), and again on the frame after the pack's images are made again for a
  new window size, since those start empty.
- `stageTextures` gains `"prepare"` and `"begin"`.

### `ShadowPass`

- A second texture and view for each of `shadowcolor0` and `shadowcolor1`, made only when the pack has `shadowcomp`
  fragment programs, released in `close`.
- `runComposites(encoder, programs, pipelines)`: for each program, a render pass of the shadow map's size with the
  back copies of the buffers it writes attached; samplers bound through the runner (shadow slots give the front
  copies); a three-vertex draw; then the written buffers swap front and back. `view(slot)` returns the front copy,
  so every later reader sees the result.
- `PassRunner.renderShadows` calls it after the `shadowcomp` compute programs.
- Each frame the shadow pass draws into whichever copy is the front one; nothing else changes for it.

### `PackManager`

- The "runs without part of itself" reason shown in the pack screen also reports `prepareError`, `setupError` and
  `shadowcompFragmentError`, after the existing three.

## Error handling

Each new group fails on its own: its error is set, its programs are left out, a warning is logged, and the pack
runs as it did before this work. A failure at pipeline creation in the mod (the game's compiler refusing a program
the validator accepted) is a `PackException` from `init`, as for a composite program today.

## Documentation

`README.md`: the status paragraph names the four stages; the compute section's "Other compute programs (`prepare`,
`deferred`, `composite` and the rest) are not run yet" is corrected; a short section gives the frame order, the two
differences from Iris, what is out of scope, and that the mod side has not been compiled or run.
