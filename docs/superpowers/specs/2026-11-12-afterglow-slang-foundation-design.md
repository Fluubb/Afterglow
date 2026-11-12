# Afterglow F: Slang for the built-in shader (foundation)

Date: 2026-11-12
Status: design approved in conversation; this document awaits the user's review
Builds on: `main` at `3601923` (S1 built-in pack, S2 native passes, clouds C1-C4)

## Purpose

The user wants to rebuild the built-in shader ("Afterglow Default") in Slang, to make its passes faster and better
and to add passes that rely on what Slang offers. The new passes wanted are:

- ray-traced effects (reflections, shadows, GI);
- volumetrics and atmosphere;
- denoising and upscaling;
- faster versions of the existing expensive passes.

Facts that shape the design (stated to the user in conversation):

- **The game compiles every geometry and full-screen program from GLSL itself.** Afterglow gives it rewritten GLSL
  (`Preprocessor` → `GlslRewriter` → `ShadercValidator` for errors). Slang cannot replace that GLSL. It can only
  emit it. Only Afterglow's own Vulkan work (`ComputePrograms`, the block volume) builds SPIR-V and creates
  pipelines itself.
- **Slang by itself does not make a shader faster.** It compiles to the same SPIR-V. Speed comes from algorithms
  and from where a pass runs. GPU features such as subgroups, ray queries and specialisation constants need passes
  Afterglow runs on the Vulkan device itself, not the game's GLSL path.
- **Slang's real advantages are in the language:** modules, generics and interfaces, link-time specialisation, and
  automatic differentiation.
- **Quality options are `#define`s chosen at runtime.** Slang resolves `#if` before it emits code, so a full port
  would need slangc inside the mod. Options also decide which samplers and images exist, the `shaders.properties`
  conditionals and the options screens.

Decision (approach A of three): **two tiers.**

- New and moved heavy passes are written in Slang, compiled to SPIR-V **at build time**, and run by a native pass
  host on the game's Vulkan device.
- The pack's game-pipeline programs stay GLSL. They get thinner as their work moves into native passes, and they
  sample the results.
- Pure shared code is written once in Slang and also emitted as GLSL include files.

Rejected:

- **B: full port with slangc bundled in the mod.** Several tens of MB of native libraries per platform, and
  `GlslRewriter` would have to learn Slang's renamed, block-packed uniforms. Little gain for the 2D glue programs.
- **C: full port at build time with options as specialisation constants.** The game's pipeline accepts no
  specialisation constants, and options gate resources.

Constraints carried forward:

- Vulkan only, and one renderer.
- Third-party packs unchanged.
- The built-in pack still reads as a normal Iris-format pack.
- Mood options stay uniforms.
- A pass that cannot run leaves the pack's GLSL path in charge.

## The whole project and where F sits

Each sub-project gets its own spec, plan and slices. Every pass that moves to Slang deletes its GLSL counterpart in
the same branch, and the pack program that used it shrinks to sampling the result.

| | Sub-project | Content |
|---|---|---|
| **F** | Foundation | This document. Toolchain, native pass host, shared GLSL generation, bloom and auto-exposure as the proof port. |
| N1 | Faster existing passes | Cloud march and temporal resolve, SSR, AO, volumetric light as Slang compute, with subgroup operations and shared memory. |
| N2 | Denoise and upscale | TAAU moves from Java-string GLSL (`TaauShader`) to Slang. A shared temporal denoiser for clouds, reflections and volumetrics. Autodiff-fitted filters only where a measurement shows a gain. |
| N3 | Volumetrics and atmosphere | Froxel fog and a physically based sky with LUTs. |
| N4 | Ray-traced effects | Ray-query reflections, shadows and GI against a BLAS built from the sections near the camera, with a block-volume DDA march as the fallback on devices without ray queries. |

Order: F first (nothing else can be built without it). N1 next, because it moves today's largest GPU costs and
proves the host on real work. N2 before N3 and N4, because their noisy outputs need the shared denoiser.

Out of scope for the whole project:

- Slang or slangc in the shipped mod.
- Slang for third-party packs.
- Rewriting the pack's gbuffer, deferred and composite glue in Slang.
- An OpenGL path.

## F design

### 1. Toolchain (build time only)

- Slang sources live in `src/main/slang/` as modules:
  - `afterglow/common/`: encoding (octahedral normals, lightmap packing), colour (tonemap, YCoCg), noise, and the
    sky model;
  - `afterglow/frame.slang`: frame and camera inputs as one struct, filled from the same values as the pack's
    uniforms;
  - one folder per pass, starting with `afterglow/passes/bloom/` and `afterglow/passes/exposure/`.
- A Gradle task `compileSlang` in the root project runs a **pinned slangc release**. It is downloaded per host OS
  from the Slang GitHub release, checked against a SHA-256 kept in `gradle/slang.versions`, and cached under
  `~/.gradle`. `processResources` depends on it. For each pass entry point it writes:
  - **SPIR-V**: `assets/afterglow/spirv/<pass>/<entry>.spv`, targeting `spirv_1_5` (Vulkan 1.2). Optional
    capabilities are emitted as separate variants (`<entry>.<capability>.spv`) only where the entry point uses them.
  - **Reflection**: `assets/afterglow/spirv/<pass>/<entry>.json`, taken from slangc's reflection output and
    trimmed. It holds descriptor bindings with names and types, push-constant ranges, specialisation constants with
    ids and defaults, the workgroup size, and the capabilities required.
- **Shared GLSL:** modules marked `[shared]` in a list in `build.gradle` are also emitted as GLSL into the built-in
  pack's `shaders/lib/gen/`, one file per module, with an include guard and a header saying the file is generated
  and from what. These files are **checked in**, so:
  - the pack stays a normal pack;
  - `core` tests and `PackSurvey` need no slangc.
  - Shared modules hold only pure functions and constants. They have no resources and no options, because the
    GLSL that includes them owns its own `#if`s.
- A Gradle task `checkSlangGenerated` regenerates into a temporary folder and fails if it differs from the
  checked-in `lib/gen/`. It runs with `check`.
- Generated SPIR-V and JSON are build outputs and are not checked in.

### 2. Native pass host (runtime)

`ComputePrograms` stays for packs' own `.csh` programs. Built-in Slang passes get a new host,
`dev.afterglow.mod.vulkan.SlangPasses`. Its pure logic goes in `core`, so it can be tested without the game.

- **`core`: `PassManifest`.** Parses a pass's reflection JSON into bindings, push constants, specialisation
  constants and required capabilities. Checks them against what the host can bind: a named pack image, a game
  texture with a sampler, the frame uniform block, or a pass-owned image. A mismatch is a load error naming the
  binding.
- **`core`: `PassVariants`.** Picks the SPIR-V variant for the device's capabilities and computes the
  specialisation constant values for the current option values. Quality options map to constants through
  `afterglow.pass.<name>.<constant>=<option macro>` lines (see below).
- **`mod`: `SlangPasses`:**
  - loads the SPIR-V from the jar;
  - builds descriptor set layouts from the manifest. Set 0 is pushed (frame block and sampled textures), as in
    `ComputePrograms`. Set 1 holds pack images and pass-owned images;
  - creates compute pipelines with `VkSpecializationInfo`;
  - records the dispatches into the game's command buffer at the pass's stage, using the same insertion points
    `ComputePrograms` uses;
  - wraps each dispatch in `GpuTimer` labels named `slang:<pass>/<entry>`.
- **Quality changes recompile nothing.** A preset change that alters a specialisation constant re-creates only the
  affected pipelines from SPIR-V that is already loaded. A pipeline cache (`VkPipelineCache`, in memory) keeps this
  quick.
- **Optional device features** (ray query and acceleration structures, subgroup arithmetic, 16-bit storage and
  arithmetic) are requested through `VulkanExtras.FEATURES` and `VulkanFeatureSetsMixin`, as the pack-image
  features are, and are reported in the log at start. F requests none it does not use. The mechanism is built
  and tested with subgroup arithmetic, which F's exposure reduction uses where available.
- **Pack contract.** A pack asks for a pass in `shaders.properties`, as with TAAU:
  ```properties
  afterglow.pass.bloom=BLOOM
  afterglow.pass.bloom.levels=BLOOM_LEVELS
  afterglow.pass.bloom.output=colortex3
  afterglow.pass.exposure=AUTO_EXPOSURE
  afterglow.pass.exposure.output=colortex4
  ```
  Values are read after the pack's conditionals and macros, as in `NativePasses.parse`. Results are written into
  the named pack buffer, which the pack's later programs sample as before. Other loaders ignore the keys, and
  third-party packs that do not ask get exactly today's behaviour.

### 3. Proof port: bloom and auto-exposure

Today the built-in pack does:

- bloom down in `composite1`, bloom up in `composite2` (`program.composite1/2.enabled=BLOOM`);
- metering and adaptation in `composite3` (`program/composite3.glsl`, enabled by `AUTO_EXPOSURE`);
- the result applied in `final`.

F replaces them with:

- **`bloom`**: a compute downsample chain (13-tap, Karis average on the first level) and upsample chain (tent
  filter). `BLOOM_LEVELS` is a specialisation constant over 4 to 6 levels, all written into pass-owned mip images.
  The composited result goes to the output buffer. `agBloomStrength` stays a mood uniform, read from the frame
  block.
- **`exposure`**: a luminance histogram in one dispatch (subgroup-reduced where supported, shared-memory atomics
  otherwise), then a single-workgroup dispatch that computes the adapted exposure into a 1x1 pass-owned image with
  history. `agExposureMix` (which carries `METERING`) and `agExposureDarken` stay mood uniforms.
- The built-in pack then:
  - drops `composite1`, `composite2` and `composite3` (and the `world-1`/`world1` copies of `composite3`);
  - adds the `afterglow.pass.*` lines;
  - has `final` read the output buffers. Its options, screens, lang entries and presets are unchanged.
- The colour, tonemap and luminance helpers `final` shares with the passes move into `afterglow/common/color.slang`
  and come back to the pack as `lib/gen/color.glsl`. This proves the shared-GLSL path.
- Visual target: the same look as today's GLSL bloom and exposure, by eye in the S1 scenes. A Karis-weighted chain
  will flicker less on small bright pixels. That counts as allowed improvement, not a regression.

### 4. Errors

- slangc missing for the host OS or checksum mismatch: the build fails with the expected path and version.
- Compile error in a Slang source: the build fails with slangc's message.
- Stale `lib/gen/`: `check` fails with the module that differs.
- **At runtime:**
  - A required capability missing with no fallback variant: the pass is skipped with one log line, and the pack's
    reason text says which pass is off and why.
  - Pipeline creation fails: the pass is disabled for this load and the reason is shown, as for a failed pack
    program.
- A pass that is off writes nothing. The pack must stay correct when a requested pass is off: the built-in pack
  guards its reads with the `AFTERGLOW_PASS_<NAME>` macro, which Afterglow defines when the pass runs, like the
  existing `IRIS_FEATURE_*` defines. With bloom off, it simply has no bloom. With exposure off, it uses fixed
  exposure.
- An unknown `afterglow.pass.*` key or a value out of range: a warning in the load log, the default used, as
  `NativePasses` does today.

### 5. Testing

- **Core, no game:**
  - `PassManifest` parses each generated reflection JSON. Fixtures are checked in under `core/src/test/resources`,
    regenerated by `compileSlang`, and the test fails if they are stale;
  - `PassVariants` picks the right variant and constants for each preset and each device capability set;
  - every preset of the built-in pack still loads through `PackSurvey` with zero findings, including the
    `AFTERGLOW_PASS_*` on and off cases;
  - `lib/gen/*.glsl` compile in `ShadercValidator`;
  - `NativePasses` tests cover the new keys.
- **Build:** `compileSlang` runs `spirv-val` (shipped with slangc) over every variant, for every specialisation
  combination the presets produce.
- **In game:** `shot.sh` scenes (noon, dusk, midnight with torches, underwater, rain) for Low, Medium and Ultra,
  compared with the GLSL version from the same spot.
- **Performance:** `measure.sh`, per-pass GPU time for bloom plus exposure, GLSL against Slang, back to back, at
  1080p and at the S1 measurement size. Recorded under `.superpowers/sdd/`.

### 6. Done when

1. `./gradlew build` produces the mod with Slang-built SPIR-V on Linux, Windows and macOS hosts, with no Slang in the shipped jar beyond the `.spv` and `.json` files.
2. Bloom and auto-exposure run from Slang compute. Their combined GPU time is no higher than today's
   `composite1` + `composite2` + `composite3`, and the five scenes look the same or better.
3. Changing a preset that changes `BLOOM_LEVELS` re-creates pipelines without any shader compile (no shaderc or
   game shader compile in the log for those passes).
4. `lib/gen/color.glsl` is used by `final`, and `checkSlangGenerated` passes.
5. On a device without subgroup arithmetic (forced off with a system property for testing), exposure runs its
   shared-memory variant with the same result.
6. Third-party packs behave as before, and every existing test passes.
