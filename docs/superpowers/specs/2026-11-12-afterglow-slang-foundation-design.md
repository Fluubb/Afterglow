# Afterglow F: native SPIR-V passes for the built-in shader, written in Slang first

Date: 2026-11-12
Status: design approved in conversation and revised after a "worth it long term?" review; awaits the user's review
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
- **None of the wanted GPU features needs Slang.** Ray queries and subgroup operations are available in GLSL
  through extensions, compiled by the shaderc already in the build.
- **Slang's advantages are in the language:** modules, generics and interfaces, link-time specialisation, and
  automatic differentiation. Autodiff is the only capability with no GLSL equivalent, and its use here is
  speculative.
- **Slang has ongoing costs:**
  - a second shader language in the repo;
  - a downloaded toolchain on every developer machine and in CI;
  - upgrades to a fast-moving compiler;
  - debugging through generated code.
- **Quality options are `#define`s chosen at runtime.** Slang resolves `#if` before it emits code, so a full port
  would need slangc inside the mod. Options also decide which samplers and images exist, the `shaders.properties`
  conditionals and the options screens.

### Decisions

1. **The heavy work moves into native passes. This is the part that is clearly worth it.** New and moved heavy
   passes run on the game's Vulkan device, from SPIR-V, through a native pass host. The pack's game-pipeline
   programs stay GLSL, get thinner, and sample the results.
2. **The host does not depend on the source language.** It loads SPIR-V plus a manifest that Afterglow derives from
   the SPIR-V itself. Whether a pass was written in Slang or GLSL is a build detail. Dropping Slang later throws away
   no host work.
3. **F's passes are written in Slang, and F ends with a checkpoint.** F is a test of the host and also a test of the
   language. After F the user decides, on recorded evidence, whether N1 onward is written in Slang or GLSL (see §6).
4. **No generated GLSL for the pack.** Slang's GLSL output is meant for machines: it renames functions and rewrites
   types, so hand-written pack GLSL calling it would be awkward and would need constant syncing. The pack keeps its
   own GLSL helpers. The few helpers a native pass also needs are copied into its source, and each copy names the
   other.

Rejected:

- **B: full port with slangc bundled in the mod.** Several tens of MB of native libraries per platform, and
  `GlslRewriter` would have to learn Slang's renamed, block-packed uniforms. Little gain for the 2D glue programs.
- **C: full port at build time with options as specialisation constants.** The game's pipeline accepts no
  specialisation constants, and options gate resources.
- **Shared Slang-to-GLSL include files** (in the first draft of this spec). Dropped for the reason in decision 4.

Constraints carried forward:

- Vulkan only, and one renderer.
- Third-party packs unchanged.
- The built-in pack still reads as a normal Iris-format pack.
- Mood options stay uniforms.
- A pass that cannot run leaves the pack's GLSL path in charge.

## The whole project and where F sits

Each sub-project gets its own spec, plan and slices. Every pass that moves to a native pass deletes its GLSL
counterpart in the same branch, and the pack program that used it shrinks to sampling the result.

| | Sub-project | Content |
|---|---|---|
| **F** | Foundation | This document. Language-neutral native pass host, Slang build step, bloom and auto-exposure as the proof port, the "keep Slang?" checkpoint. |
| N1 | Faster existing passes | Cloud march and temporal resolve, SSR, AO, volumetric light as native compute, with subgroup operations and shared memory. |
| N2 | Denoise and upscale | TAAU moves from Java-string GLSL (`TaauShader`) to a native pass. A shared temporal denoiser for clouds, reflections and volumetrics. Autodiff-fitted filters only if Slang is kept and a measurement shows a gain. |
| N3 | Volumetrics and atmosphere | Froxel fog and a physically based sky with LUTs. |
| N4 | Ray-traced effects | Ray-query reflections, shadows and GI against a BLAS built from the sections near the camera, with a block-volume DDA march as the fallback on devices without ray queries. |

Order: F first (nothing else can be built without it). N1 next, because it moves today's largest GPU costs and
proves the host on real work. N2 before N3 and N4, because their noisy outputs need the shared denoiser. N1 to N4
are written in whichever language the checkpoint picks.

Out of scope for the whole project:

- A shader compiler in the shipped mod beyond the shaderc already there.
- Slang for third-party packs.
- Rewriting the pack's gbuffer, deferred and composite glue in another language.
- An OpenGL path.

## F design

### 1. Build: SPIR-V and manifests

- **Native pass sources** live in `src/main/passes/`, one folder per pass (`bloom/`, `exposure/`), plus `common/`
  for code shared between passes (colour, luminance, frame inputs). In F they are Slang modules (`.slang`). The
  build also accepts `.comp` GLSL in the same layout, compiled with shaderc. F has no GLSL pass, but the path is
  tested with a fixture (see §5), so the checkpoint's "drop Slang" outcome is real.
- **`compileSlang`** (root project) runs a **pinned slangc release**. It is downloaded per host OS from the Slang
  GitHub release, checked against a SHA-256 kept in `gradle/slang.versions`, and cached under `~/.gradle`. It
  writes one SPIR-V file per entry point, targeting `spirv_1_5` (Vulkan 1.2). Optional capabilities are emitted as
  separate variants (`<entry>.<capability>.spv`) only where the entry point uses them.
- **`compilePassGlsl`** does the same for `.comp` sources with shaderc. This runs from the build's own classpath
  through LWJGL, so no extra download is needed.
- **`passManifests`** reads every `.spv` with SPIRV-Cross (`lwjgl-spvc`, a build-only dependency) and writes
  `<entry>.json`. This is **Afterglow's own manifest format**, not any compiler's reflection format. It holds:
  - descriptor bindings with names and types;
  - push-constant ranges;
  - specialisation constants with ids, names and defaults;
  - the workgroup size;
  - the capabilities required.

  Because it comes from the SPIR-V, both languages give the same manifest.
- `processResources` depends on these tasks. The outputs land in `assets/afterglow/passes/<pass>/` in the jar and
  are not checked in.
- The shipped jar gains only `.spv` and `.json` files. There is no new runtime dependency.

### 2. Native pass host (runtime)

`ComputePrograms` stays for packs' own `.csh` programs. Built-in native passes get a new host,
`dev.afterglow.mod.vulkan.SpirvPasses`, which knows nothing about the source language. Its pure logic goes in
`core`, so it can be tested without the game.

- **`core`: `PassManifest`.** Parses a manifest into bindings, push constants, specialisation constants and
  required capabilities. Checks them against what the host can bind: a named pack image, a game texture with a
  sampler, the frame uniform block, or a pass-owned image. A mismatch is a load error naming the binding.
- **`core`: `PassVariants`.** Picks the SPIR-V variant for the device's capabilities and computes the
  specialisation constant values for the current option values. Quality options map to constants through
  `afterglow.pass.<name>.<constant>=<option macro>` lines (see below).
- **`mod`: `SpirvPasses`:**
  - loads the SPIR-V from the jar;
  - builds descriptor set layouts from the manifest. Set 0 is pushed (frame block and sampled textures), as in
    `ComputePrograms`. Set 1 holds pack images and pass-owned images;
  - creates compute pipelines with `VkSpecializationInfo`;
  - records the dispatches into the game's command buffer at the pass's stage, using the same insertion points
    `ComputePrograms` uses;
  - wraps each dispatch in `GpuTimer` labels named `native:<pass>/<entry>`.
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

F replaces them with two Slang passes:

- **`bloom`**: a compute downsample chain (13-tap, Karis average on the first level) and upsample chain (tent
  filter). It uses one generic filter function specialised per level kind, which exercises Slang's generics.
  `BLOOM_LEVELS` is a specialisation constant over 4 to 6 levels, all written into pass-owned mip images. The
  composited result goes to the output buffer. `agBloomStrength` stays a mood uniform, read from the frame block.
- **`exposure`**: a luminance histogram in one dispatch (subgroup-reduced where supported, shared-memory atomics
  otherwise), then a single-workgroup dispatch that computes the adapted exposure into a 1x1 pass-owned image with
  history. `agExposureMix` (which carries `METERING`) and `agExposureDarken` stay mood uniforms.
- The built-in pack then:
  - drops `composite1`, `composite2` and `composite3` (and the `world-1`/`world1` copies of `composite3`);
  - adds the `afterglow.pass.*` lines;
  - has `final` read the output buffers. Its options, screens, lang entries and presets are unchanged. `final`
    keeps its own GLSL tonemap and colour helpers.
- Luminance weights and any helper both sides need are copied into `passes/common/`. Each copy carries a comment
  naming the other.
- Visual target: the same look as today's GLSL bloom and exposure, by eye in the S1 scenes. A Karis-weighted chain
  will flicker less on small bright pixels. That counts as allowed improvement, not a regression.

### 4. Errors

- slangc missing for the host OS or checksum mismatch: the build fails with the expected path and version.
- Compile error in a pass source (Slang or GLSL): the build fails with the compiler's message.
- A manifest that SPIRV-Cross cannot produce (for example an unsupported binding type): the build fails, naming the
  entry point and the binding.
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
  - `PassManifest` parses manifests from checked-in fixtures under `core/src/test/resources`: the generated
    bloom and exposure manifests, plus one from a small GLSL `.comp` fixture. These are regenerated by the build,
    and the test fails if they are stale. Equal shapes in both languages must give equal manifests;
  - `PassVariants` picks the right variant and constants for each preset and each device capability set;
  - every preset of the built-in pack still loads through `PackSurvey` with zero findings, including the
    `AFTERGLOW_PASS_*` on and off cases;
  - `NativePasses` tests cover the new keys.
- **Build:** `spirv-val` (shipped with slangc) runs over every variant, for every specialisation combination the
  presets produce.
- **In game:** `shot.sh` scenes (noon, dusk, midnight with torches, underwater, rain) for Low, Medium and Ultra,
  compared with the GLSL version from the same spot.
- **Performance:** `measure.sh`, per-pass GPU time for bloom plus exposure, the old GLSL programs against the native
  passes, back to back, at 1080p and at the S1 measurement size. Recorded under `.superpowers/sdd/`.

### 6. Checkpoint: keep Slang?

When F's passes work, and before N1's spec is written, a short report goes to `.superpowers/sdd/` with:

- **Toolchain friction:**
  - clean build time added by `compileSlang`;
  - problems getting slangc on each host OS and in CI;
  - anything that broke on a slangc version change during F.
- **Debugging:** how compile errors and wrong results were traced, and whether generated SPIR-V had to be read to
  find a problem.
- **Language value:** where generics, interfaces or modules removed duplication or `#if` branches in bloom and
  exposure, with line counts against an equivalent GLSL sketch of the same pass.
- **Output quality:** GPU time of the exposure histogram dispatch from Slang against the same dispatch written as a
  GLSL `.comp` and compiled by shaderc. The GLSL version is written for this comparison only, then kept as the
  `.comp` test fixture of §5.

The user then chooses:

- **Keep Slang:** N1 onward is written in Slang. Autodiff stays available to N2 and N3.
- **Drop Slang:** bloom and exposure are rewritten in GLSL `.comp` (small), `compileSlang` and `gradle/slang.versions`
  are removed, and N1 onward is GLSL. The host, manifests, pack contract and tests are kept as they are.

### 7. Done when

1. `./gradlew build` produces the mod with native-pass SPIR-V on Linux, Windows and macOS hosts, with nothing in the
   shipped jar for it beyond `.spv` and `.json` files.
2. Bloom and auto-exposure run as native passes. Their combined GPU time is no higher than today's `composite1` +
   `composite2` + `composite3`, and the five scenes look the same or better.
3. Changing a preset that changes `BLOOM_LEVELS` re-creates pipelines without any shader compile (no shaderc or
   game shader compile in the log for those passes).
4. The GLSL `.comp` fixture builds, gets a manifest, and passes the same `PassManifest` tests as the Slang passes.
5. On a device without subgroup arithmetic (forced off with a system property for testing), exposure runs its
   shared-memory variant with the same result.
6. Third-party packs behave as before, and every existing test passes.
7. The checkpoint report is written and the user has chosen keep or drop.
