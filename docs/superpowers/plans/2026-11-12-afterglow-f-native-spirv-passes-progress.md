# Progress on Afterglow F (native SPIR-V passes)

Plan: `docs/superpowers/plans/2026-11-12-afterglow-f-native-spirv-passes.md`. Executed inline with
superpowers:executing-plans. Work is on `ccr-93eb7d4e-nnstin`, which holds `ccr-be20fe18-tp0yag` and
`slang-foundation` (both behind it) and `main` at 65c84dc.

## Where it stands

- Tasks 1 to 9: built and tested without the game. Task 10: the GLSL comparison build and a draft of the
  checkpoint report (`2026-11-12-afterglow-f-slang-checkpoint.md`).
- **Nothing has been run in the game.** Owed, on the user's machine:
  - 6.4: the pack loads; the log shows the device capability line and `native:bloom` / `native:exposure`; resize,
    `RENDER_SCALE` changes and preset switching give no errors, and "0 shader modules made" on every load after
    the first.
  - 7.5: bloom looks right at noon and at midnight with torches, and at an odd render size.
  - 8.5: `-Dafterglow.exposureProbe=true`, with and without `-Dafterglow.noSubgroups=true`: equal `ev`.
  - 9.5: `shot.sh` scenes against `main` before F. If bloom is too strong or weak, change the `1 / (level + 2)`
    weight in `bloom.slang` or the `0.12` in `final.fsh`.
  - 10.2, 10.3: `measure.sh` for the checkpoint's speed table.
  - A build on Windows (and macOS if there is one): `fetchSlang` has only run on Linux.
- **Decided (2026-11-14): keep Slang.** Nothing more in F follows from the checkpoint.
- Not done: the final whole-branch review by a fresh reviewer.
- **Landing (2026-11-23, branch `ccr-18652f96-5w4yti`):** merged with `main` at 8e80d5e (README kept as main's
  player guide; the pass notes moved to CLAUDE.md). CI now installs llvmpipe, the validation layer and spirv-tools
  and runs `test check -PrequireVulkan` plus buildSrc's tests. The four deferred minors:
  - stale frame size after a resize: fixed, the frame block is written again when `ensureSize` finds a new size
    after frame start (built; not run in the game);
  - `AFTERGLOW_TAAU` too late for `#ifdef`: fixed in `ShaderPackLoader` (TaauMacroTest);
  - `SpirvPasses.forget` never called: left as is, documented: the game destroys its device only on exit;
  - exposure history lost on a resize: left open. Fixing it means keeping fixed-size pack images across a resize,
    which changes what every pack sees (setup reruns, images "recreated empty"); a decision for the user.

## To resume in a fresh cloud session

- The build needs a Java 25 JDK; the container has only 21. Download Temurin 25 from
  `https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse`, unpack to `/opt/jdk25`,
  and run Gradle as `JAVA_HOME=/opt/jdk25 sh ./gradlew ...`.
- Maven Central sometimes answers 429; run again.
- For the device tests and SPIR-V validation: `apt-get install -y mesa-vulkan-drivers vulkan-validationlayers
  spirv-tools`. Without them `./gradlew test` skips `NativePassesDeviceTest` and `validateSpirv` skips.
- `./gradlew :core:test` takes about three minutes. `BuiltinPackTest.theWearMovesWithTheClouds` fails on `main`
  itself and is not from this work.
- The ledger below was kept in `.superpowers/sdd/<plan>/progress.md`, which is not committed. Copy it back there
  when resuming, keeping its first line.

## Ledger

```
# SDD ledger — plan: /home/user/Afterglow/docs/superpowers/plans/2026-11-12-afterglow-f-native-spirv-passes.md
Env: JAVA_HOME=/opt/jdk25 (Temurin 25, downloaded this session); run gradle as 'sh ./gradlew'. github.com release downloads return 403 from the proxy.
Setup: Ruling: commit on ccr-be20fe18-tp0yag, not slang-foundation — the session may push only to that branch — slang-foundation falls behind until the user moves it.
Setup: Ruling: merged origin/main (232f45b) before Task 1 — main reworked PassRunner/PackCompiler/PackImages which Tasks 3 and 6 modify — plan line refs (PackCompiler.java:122) and the 3601923 screenshot baseline are stale; use current main.
Known: BuiltinPackTest.theWearMovesWithTheClouds fails on main itself (232f45b: blocky.glsl rework removed the line the test looks for). Not fixed here; suite.sh tolerates only this failure.
Task 1: complete (commits 5cae99d..46475bd, tests: /home/user/Afterglow/.superpowers/sdd/2026-11-12-afterglow-f-native-spirv-passes/suite.sh :core:test → only the known main failure)
Task 2: Ruling: the pass tasks are JavaExec runs of a new PassTool main (plus GlslPasses), not code run inside the Gradle daemon — LWJGL natives loaded in the daemon break when buildSrc is rebuilt — costs a JVM start per task run.
Task 2: Ruling: compilePassGlsl writes build/passes-spv/glsl and passManifests gathers into build/passes — two tasks sharing one output dir defeats up-to-date checks — final layout build/passes is as planned.
Task 2: Ruling: GLSL passes are compiled with shaderc debug info on — the optimiser otherwise strips every name the manifest needs (seen: "constant 0 has no name") — shipped GLSL .spv carries its source text; none ships in F.
Task 2: Note: .comp passes have no #include support yet (F ships no GLSL pass). Needed if the checkpoint picks "drop Slang".
Task 2: complete (commits 46475bd..b54c9bb, tests: /home/user/Afterglow/.superpowers/sdd/2026-11-12-afterglow-f-native-spirv-passes/g.sh t2done -p buildSrc test --rerun-tasks → BUILD SUCCESSFUL in 3s)
Resume (session 3): Ruling: commit on ccr-93eb7d4e-nnstin (fast-forwarded to ccr-be20fe18-tp0yag, then merged origin/main 65c84dc) — this session may push only there — slang-foundation and be20fe18 fall behind.
Resume: Env: github.com release downloads now return 200 here; Task 5 is unblocked. JDK 25 at /opt/jdk25.
Task 3: Ruling: the macro test lives in TaauMacroTest (temp-dir pack), not PackCompilerTest — PackCompilerTest only compiles testpacks/ folders — same coverage.
Task 2: Finding: Task 2's Java sources (buildSrc/src/main/java/dev/afterglow/build/**) were never committed — the package folder `build/` matched .gitignore — and were lost with the earlier container. b54c9bb left a plugin id with no class, so the root build could not configure.
Task 2: Ruling: rewrote them in package dev.afterglow.passbuild — a package named `build` is ignored by git — nothing else changes.
Task 2: Ruling: the manifest's "entry" is the entry point's name read from the SPIR-V (what a pipeline is created with), not the passes.properties name — Slang names every SPIR-V entry point "main" — SpirvManifest.write's second argument only labels errors.
Task 5: Ruling: pinned Slang 2026.22; Linux and macOS use the .tar.gz archive unpacked by the system tar (it keeps the library symlinks), Windows the .zip — java.util.zip drops symlinks — needs `tar` on PATH on Linux/macOS.
Task 5: Note: Slang's release archive has no spirv-val; validateSpirv uses one from PATH or logs that it skipped (toolchain friction for the Task 10 report).
Task 5: Ruling: fixtures are built by the same three tasks as shipped passes from src/passfixtures/passes.properties (fixture.fixture = fixture.slang, fixture.main = fixture.comp) — one code path — the checked-in names stay fixture.slang.json / fixture.comp.json.
Task 3: Ruling: PassRequest is nested in NativePasses, beside BlockVolumeRequest — the plan gives it no home — none.
Task 3: Ruling: exposure's DIMENSION follows the dimension the pack is loaded for (NativePasses.parse gained a dimension argument), as well as NETHER/END macros — the built-in pack defines NETHER/END inside its world-1/world1 program files, never as macros, so the plan's rule would always give 0 — none.
Task 3: Ruling: a pass switch is on for "true" or for an option macro that is defined and neither false nor 0 — toggle options that are on are macros with an empty value, off ones are absent — a pack naming an unknown word gets the pass off with no warning.
Task 3: Ruling: with the pack's images off (no custom images) pass requests are dropped without a warning, as the block volume is — the images are warned about on their own.
Task 3: complete (commits bfb36fc..2a6cb81, tests: g.sh t3all :core:test → 683 tests, only the known main failure theWearMovesWithTheClouds)
Task 4/5: Note: PassVariants, PassFrame and BloomLevels were written together with their tests while the core suite ran; the tests were not watched failing first.
Task 5: Ruling: PassFrame.write takes the render width and height as arguments — FrameState's view size is not always the render size under TAAU — one more argument than planned.
Task 4: complete (commit 34c9272, tests: g.sh t45 → PassVariantsTest 7/7)
Task 5: complete (commits 16278aa + b2ed7cf, tests: g.sh t45 → PassFixtures 1, PassFrame 4, BloomLevels 3 pass; checkPassFixtures passes and fails on a changed manifest; validateSpirv skipped: no spirv-val on PATH)
Task 7/8/9: Finding: main (65c84dc) renumbered the pack's programs: bloom is now composite5 + composite6 and auto-exposure composite7 (program/composite7.glsl, world-1/ and world1/composite7.fsh), not composite1/2/3. Ruling: Task 9 removes composite5/6/7; composite1 to 4 stay — the plan's file names are stale — none.
Task 8: Ruling: histogram fixed point is weight*256 and (min(ev,2)+20)*weight, not *1024 and +16 — with the plan's numbers one bin's sum passes 2^32 on an all-bright 1440p picture, and ev can be as low as -19.9 so +16 goes negative — sums stay under 2^32 up to about 10.6 million render pixels; above that the host meters 8x8 blocks instead of 4x4 (push constant `block`).
Task 7: Ruling: the last upsample (into the output image) stores instead of adding, and divides by the sum of the level weights — the output image is not cleared between frames, and without the division bloom would be about 1.7 times today's — strength may still need the in-game tuning the plan allows.
Task 7: Ruling: downsample returns early when push.level >= LEVELS — LEVELS must be used in both entry points or the compiler drops it and the manifests would differ — a harmless guard.
Task 6: Ruling: the host lives in dev.afterglow.mod.vulkan.passes and depends on no game class (PassDevice, PassAssets, PassOutputs stand in for the game's device, resources and pack images) — so the passes can be run in a test on a software Vulkan device — PassRunner adapts the game's types.
Task 6: Ruling: Context carries colortex0 as one Descriptor.Sampled, not ComputePrograms.Textures — both passes read only the picture — a later pass needing more textures widens Context.
Task 6: Ruling: bloom's chain is one image a level, not one image with mips — Vulkan mips halve rounding down, BloomLevels rounds up (Review Focus 1) — a few more small images.
Task 6: Ruling: bloom's manifests have no frame block (the compiler drops what an entry point does not read); the host binds binding 0 only where the manifest has it — the plan's test expected frame, source, target.
Task 6: Note: exposure history does not survive a resize: PackImages makes every image again when any image is relative (bloom_img is). The pass then starts from "no history" and jumps to the metered exposure. Review Focus 2 expected it to survive.
Task 8: Ruling: no -Dafterglow.nanProbe: vkCmdClearColorImage cannot clear a 1x1 region, and colortex0 is the game's texture. The NaN case is tested on a software Vulkan device instead (NativePassesDeviceTest).
Task 6/7/8: Ruling: added NativePassesDeviceTest (root project tests): the built SPIR-V run through the mod's host on a Vulkan device with the validation layer — the in-game steps cannot be done in a cloud session, and this covers Review Focus 1, 3 and 5 and Task 8's steps 5 and 6 on a software device — it skips itself where there is no Vulkan device. In-game checks on the user's GPU are still owed.
Task 6/7/8: complete as built and device-tested (commits 2abe55a..9618c32, tests: g.sh dev2 :test checkPassFixtures validateSpirv → 16/16 on llvmpipe, validation on, spirv-val 5 modules; mutations of bloom's store and exposure's clear fail 4 tests). In-game steps 6.4, 7.5, 8.5, 8.6: not run (user's machine).
Task 9: Finding: program conditionals are evaluated when the pack is loaded, with the context's macros only; a #define added later by PackCompiler is too late for #ifdef. Ruling: ShaderPackLoader gives the programs AFTERGLOW_PASS_<NAME> for each kept request (TaauMacroTest.aProgramCanBranchOnAPassMacro RED→GREEN). AFTERGLOW_TAAU has the same gap and is left alone: nothing branches on it.
Task 9: Ruling: bloom_img and exposure_img are declared only while BLOOM / AUTO_EXPOSURE are on, and colortex3Format/colortex4Format are removed — nothing else used those buffers.
Task 9: complete (commit d3cad9e, tests: g.sh t9core :core:test → 710 tests, only the known main failure; :test 16/16; jar has assets/afterglow/passes and no Slang). In-game step 9.5 (shot.sh comparison): not run (user's machine).
Task 10: Ruling: the GLSL histogram is always built as a fixture (its manifest checked in as histogram.comp.json, compared with the Slang one in core and run against it on the device); -PwithGlslHistogram only adds it to the jar as exposure.histogram's "glsl" build — so the comparison is tested on every build, not only with the flag.
Task 10: Ruling: the checkpoint report is committed under docs/superpowers/plans, not left in .superpowers/ — a cloud session's ignored files are lost with its container.
Task 10: steps 1 and the build half of 4 complete (commit 05d6a73; 17/17 device tests incl. theGlslHistogramCountsExactlyAsTheSlangOne). Steps 2, 3 (in-game measure.sh, preset change) and the user's keep/drop choice: owed.
Final: minor (deferred): the frame block is written at frame start with the size of the frame before, so the first frame after a resize meters with a stale size.
Final: minor (deferred): AFTERGLOW_TAAU is defined too late for a pack's #ifdef to see it (same gap as the pass macros had); nothing uses it that way.
Final: minor (deferred): exposure history is lost on a resize (PackImages remakes every image when one is relative).
Final: minor (deferred): SpirvPasses.forget is never called by the mod; modules and the pipeline cache live until the game exits.
Task 10: Decision: the user chose to keep Slang (2026-11-14), before the in-game speed table was filled in.
```
