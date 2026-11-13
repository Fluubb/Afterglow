# Progress on Afterglow F (native SPIR-V passes)

Plan: `docs/superpowers/plans/2026-11-12-afterglow-f-native-spirv-passes.md`. Executed inline with
superpowers:executing-plans. Work is on `ccr-be20fe18-tp0yag` (`slang-foundation` is behind it).

## Where it stands

- Task 1 (manifest format in core): done.
- Task 2 (buildSrc: GLSL passes and manifests from SPIR-V): done.
- **Next: Task 3** (pass requests in `NativePasses`, `PassCatalog`, the `AFTERGLOW_PASS_*` macros). Nothing of it is
  written yet. The macro goes beside `AFTERGLOW_TAAU` in `PackCompiler.java`, now at line 131, not 122.
- Tasks 4 to 10: not started.

## To resume in a fresh cloud session

- The build needs a Java 25 JDK; the container has only 21. Download Temurin 25 from
  `https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse`, unpack to `/opt/jdk25`,
  and run Gradle as `JAVA_HOME=/opt/jdk25 sh ./gradlew ...` (`gradlew` is not executable).
- Maven Central sometimes answers 429; run again.
- **Task 5 is blocked here:** `github.com` release downloads return 403 from the session's proxy, so the pinned
  slangc cannot be fetched until the environment's network allows it (or the task is run on the user's machine).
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
```
