# Afterglow F: Native SPIR-V Passes (Slang first) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** The built-in pack's bloom and auto-exposure run as native compute passes, built at build time from Slang into SPIR-V, on a host that does not care which language a pass was written in. F ends with a recorded "keep Slang?" checkpoint.

**Architecture:**
- **Build:** a `buildSrc` plugin compiles `src/main/passes/**.slang` (with a pinned slangc) and `**.comp` (with shaderc) to SPIR-V, then writes Afterglow's own JSON manifest per entry point from the SPIR-V, using SPIRV-Cross.
- **Core:** the pure parts with tests: `PassManifest`, `PassCatalog` (which passes exist, their keys and outputs), the pass requests in `NativePasses`, `PassVariants`, `PassFrame` (the std140 frame block), and `BloomLevels`.
- **Mod:** `SpirvPasses` loads the manifests and SPIR-V, builds push-descriptor compute pipelines with specialisation constants, and runs `BloomPass` and `ExposurePass`. They are dispatched just before `final` (before the TAAU resolve), writing pack images that `final` samples.

**Tech Stack:**
- Java 25 bytecode;
- Fabric + Mixin;
- Minecraft 26.3 Vulkan (renderpearl API) and LWJGL 3.4.3 (`vulkan`, `shaderc`, `spvc`);
- Gson (compileOnly in core; the game ships it);
- Slang (pinned release, build time only);
- JUnit 5.

**Spec:** `docs/superpowers/specs/2026-11-12-afterglow-slang-foundation-design.md`

**Deviations from the spec, decided while planning (each follows from the code):**
1. **Outputs go into pack images (`image.*` lines), not `colortex` buffers.** Native compute can only write storage images. The game's colour buffers are not storage images. `afterglow.pass.bloom.output=bloom_img` names a pack image, which is checked like `afterglow.blockVolume`'s.
2. **`AFTERGLOW_PASS_<NAME>` is defined when a pass is requested and its output image checks out (compile time), not when it runs.** A pass that fails at runtime clears its output to neutral values instead: bloom black, exposure 0, which `final` already reads as "fixed exposure 1.0". That gives the spec's off behaviour without a recompile.
3. **All bindings are in set 0 as push descriptors**, pack images included as storage images. There is no set 1.
4. **Subgroup arithmetic is a device property** (`VkPhysicalDeviceSubgroupProperties`), not a feature, so F requests no new device feature. The variant choice by capability is built and tested. Asking for features through `VulkanFeatureSetsMixin` waits for the first pass that needs one (N4).
5. **`spirv-val` checks each module once.** It cannot check specialised combinations. Those are covered by the `PassVariants` tests and the in-game runs.

## Global Constraints

- Vulkan only; third-party packs behave exactly as before: a pack without `afterglow.pass.bloom` or `afterglow.pass.exposure` gets no macro, no pass, no new warning.
- No Slang, slangc or new native library in the shipped jar; the jar gains only `assets/afterglow/passes/**/*.spv` and `*.json`.
- SPIR-V target `spirv_1_5` (Vulkan 1.2); slangc flags `-target spirv -profile spirv_1_5 -stage compute -entry <entry> -I src/main/passes -O2`; shaderc target `vulkan_1_2`.
- The pinned slangc version and one SHA-256 per host OS live in `gradle/slang.versions`; slangc is cached under `~/.gradle/caches/afterglow-slang/<version>/`.
- Bindings are explicit in every source (`[[vk::binding(n, 0)]]` / `layout(binding = n)`), binding 0 is always the `PassFrame` uniform block, so manifests are stable.
- Mood options stay uniforms: `agBloomStrength` is still applied in `final`; `agExposureMix` (with `METERING` in `.w`) and `agExposureDarken` reach the exposure pass through `PassFrame`.
- Helpers copied between pack GLSL and pass sources carry a comment naming the other copy (`// Copy of lib/sky.glsl goldenHour(); keep both alike.`).
- Write Java, GLSL and Slang with the Write or Edit tool (shell heredocs mangle backslashes). Check `git branch --show-current` is `slang-foundation` before every commit.
- Commit messages: an imperative sentence in plain words, ending with the session attribution lines.
- In-game steps (`shot.sh`, `measure.sh`, under `.superpowers/sdd/`) run on the user's machine; the executor prepares them and asks the user to run them, and records the results.

## Review Focus

1. **Render sizes that do not divide evenly** (odd sizes, a 1x1-ish window at scale 0.5): bloom levels must stay at least one texel, and dispatches must cover every pixel without writing out of bounds. → `BloomLevelsTest` (Task 5) and bounds checks in the Slang sources (Tasks 7 and 8).
2. **Resize and render-scale change mid-session:** pass-owned images are reallocated; `bloom_img` follows `PackImages`; exposure history (a fixed 1x1 image) survives. → in-game step in Task 6.
3. **Preset switching back and forth** (`BLOOM_LEVELS` 4 → 6 → 4, repeated): no shader module is rebuilt, old pipelines go through `VulkanExtras.destroyLater`, nothing leaks. → `PassVariantsTest.constantsAreStableAcrossReloads` (Task 4) and an in-game step in Task 6.
4. **Dimension change:** the Nether and the End load with `NETHER` / `END` defined, and exposure's `DIMENSION` constant must follow. → `NativePassesTest.exposureDimensionFollowsMacros` (Task 3).
5. **Non-finite colour in `colortex0`** (a NaN or infinite pixel from the sun or a broken material): it must not poison the histogram or the bloom chain. → guards in Tasks 7 and 8, and a step in Task 8 that forces a NaN pixel through a debug property and checks the exposure stays finite.

---

## File Structure

| File | Responsibility |
|---|---|
| `gradle/slang.versions` | Pinned Slang version and SHA-256 per host OS. |
| `buildSrc/build.gradle`, `buildSrc/src/main/java/dev/afterglow/build/PassesPlugin.java` | Gradle tasks: `fetchSlang`, `compileSlang`, `compilePassGlsl`, `passManifests`, `validateSpirv`, `syncPassFixtures`, `checkPassFixtures`. |
| `buildSrc/src/main/java/dev/afterglow/build/SpirvManifest.java` | SPIR-V → manifest JSON with SPIRV-Cross. |
| `buildSrc/src/test/java/dev/afterglow/build/SpirvManifestTest.java` | Manifest from a shaderc-compiled fixture. |
| `src/main/passes/passes.properties` | Which entry points to build from which file, and their variants. |
| `src/main/passes/common/frame.slang` | The `PassFrame` block. |
| `src/main/passes/common/color.slang` | Luminance and copied sky helpers. |
| `src/main/passes/bloom/bloom.slang` | `downsample` and `upsample` entry points. |
| `src/main/passes/exposure/histogram.slang`, `resolve.slang` | Exposure entry points. |
| `src/passfixtures/` | `fixture.slang` and `fixture.comp`, the same shape in both languages (test only, not shipped); later `histogram.comp` for the checkpoint. |
| `core/.../PassManifest.java` | Parse and check a manifest. |
| `core/.../PassCatalog.java` | Known passes: keys, constants, required output image shape. |
| `core/.../NativePasses.java` | Gains `List<PassRequest> passes()` (modify). |
| `core/.../PassVariants.java` | Pick a variant for the device; constants for a request. |
| `core/.../PassFrame.java` | Fill the std140 frame block. |
| `core/.../BloomLevels.java` | Mip sizes of the bloom chain. |
| `core/.../PackCompiler.java` | `AFTERGLOW_PASS_*` macros (modify near line 122). |
| `src/main/java/dev/afterglow/mod/vulkan/DeviceCaps.java` | Optional SPIR-V capabilities the device has. |
| `src/main/java/dev/afterglow/mod/vulkan/PassPipeline.java` | One entry point's pipeline: bind, push, dispatch. |
| `src/main/java/dev/afterglow/mod/vulkan/PassImage.java` | Pass-owned image with mips; `PassBuffer` beside it. |
| `src/main/java/dev/afterglow/mod/vulkan/SpirvPasses.java` | Module cache, pipeline cache, owns the `NativePass`es. |
| `src/main/java/dev/afterglow/mod/vulkan/NativePass.java`, `BloomPass.java`, `ExposurePass.java` | What each pass records. |
| `src/main/java/dev/afterglow/mod/PassRunner.java` | Create, resize and close the passes; dispatch before `final` (modify). |
| Built-in pack `shaders.properties`, `final.fsh`, `composite1/2/3`, `program/composite3.glsl`, `world-1/composite3.fsh`, `world1/composite3.fsh` | Switch to the passes. |

---

### Task 1: Manifest format in core

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PassManifest.java`
- Modify: `core/build.gradle` (add `compileOnly` and `testImplementation 'com.google.code.gson:gson:2.11.0'`)
- Test: `core/src/test/java/dev/afterglow/core/PassManifestTest.java`

**Interfaces:**
- Produces:
  - `record PassManifest(String entry, int[] workgroupSize, List<Binding> bindings, List<SpecConstant> constants, int pushConstantSize, List<String> capabilities, List<Member> frame)`;
  - `enum Kind { UNIFORM_BUFFER, SAMPLED_TEXTURE, STORAGE_IMAGE, STORAGE_BUFFER }`;
  - `record Binding(int binding, String name, Kind kind)`;
  - `record SpecConstant(int id, String name, int defaultValue)`;
  - `record Member(String name, int offset, int size)`;
  - `static PassManifest parse(String json) throws PackException`;
  - `Optional<Binding> binding(String name)`.

The JSON format (written by Task 2; this is the contract):
```json
{"entry":"downsample","workgroup":[8,8,1],
 "bindings":[{"binding":0,"name":"frame","kind":"uniform_buffer"},
             {"binding":1,"name":"source","kind":"sampled_texture"},
             {"binding":2,"name":"target","kind":"storage_image"}],
 "constants":[{"id":0,"name":"LEVELS","default":6}],
 "pushConstantSize":16,
 "capabilities":["GroupNonUniformArithmetic"],
 "frame":[{"name":"viewSize","offset":0,"size":16}]}
```

- [ ] **Step 1: Write the failing tests** in `PassManifestTest`:
  - `parsesEveryField`: the JSON above; assert `entry() == "downsample"`, `workgroupSize()` equals `{8,8,1}`, three bindings with kinds in order, constant `(0,"LEVELS",6)`, `pushConstantSize() == 16`, capabilities `["GroupNonUniformArithmetic"]`, frame member `("viewSize",0,16)`.
  - `bindingZeroMustBeTheFrameBlock`: binding 0 as `sampled_texture` → `PackException` whose message contains `"binding 0"` and `"frame"`.
  - `unknownKindNamesTheBinding`: kind `"acceleration_structure"` → `PackException` containing `"target"` and `"acceleration_structure"`.
  - `duplicateBindingIsRejected`: two bindings numbered 1 → `PackException` containing `"binding 1"`.
- [ ] **Step 2: Run** `./gradlew :core:test --tests dev.afterglow.core.PassManifestTest`. Expected: FAIL, `PassManifest` does not exist.
- [ ] **Step 3: Implement** `PassManifest.parse` with Gson's `JsonParser`. Missing optional arrays read as empty; a missing `entry` or `workgroup` is a `PackException`.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** "Add the native pass manifest format to core".

### Task 2: buildSrc — GLSL passes and manifests from SPIR-V

**Files:**
- Create: `buildSrc/build.gradle`, `buildSrc/src/main/java/dev/afterglow/build/{PassesPlugin,SpirvManifest,PassesConfig}.java`, `buildSrc/src/test/java/dev/afterglow/build/SpirvManifestTest.java`, `src/passfixtures/fixture.comp`, `src/main/passes/passes.properties`
- Modify: root `build.gradle` (`plugins { id 'afterglow.passes' }`), `.gitignore` (nothing; outputs go to `build/`)

**Interfaces:**
- Consumes: the JSON contract of Task 1.
- Produces:
  - `SpirvManifest.write(ByteBuffer spirv, String entry) → String`: JSON as in Task 1. Capabilities are filtered to the optional list `GroupNonUniform, GroupNonUniformVote, GroupNonUniformArithmetic, GroupNonUniformBallot, GroupNonUniformShuffle, Float16, Int16, StorageBuffer16BitAccess, RayQueryKHR`. `frame` is the members of the uniform block at binding 0.
  - `PassesConfig.parse(File) → List<Entry>`, with `record Entry(String pass, String entry, String source, List<String> variants)`.
  - Task `compilePassGlsl` writes `build/passes/<pass>/<entry>[.<variant>].spv`.
  - Task `passManifests` writes a `.json` beside each `.spv`, plus `build/passes/index.json` = `{"<pass>.<entry>": ["", "<variant>", ...]}`.
  - `processResources` copies `build/passes/**` into `assets/afterglow/passes/`.
- `passes.properties` line format: `<pass>.<entry> = <source path under src/main/passes> [variant ...]`. A variant `v` is compiled with `-DAG_<V>=1` (upper-cased) into `<entry>.<v>.spv`.

- [ ] **Step 1: Write `src/passfixtures/fixture.comp`** (GLSL 450, `local_size_x = 8, local_size_y = 8`):
  - binding 0: `uniform PassFrame { vec4 viewSize; vec4 exposureMix; float frameTime; float exposureDarken; float sunHeight; float twilight; } frame;`
  - binding 1: `sampler2D source`;
  - binding 2: `rgba16f image2D target`;
  - push constant `{ ivec2 size; float scale; }`;
  - `layout(constant_id = 0) const int LEVELS = 6;`
  - `main` writes `texelFetch(source, p, 0) * scale * LEVELS` with a bounds check.
- [ ] **Step 2: Write the failing test** `SpirvManifestTest.fixtureManifest`. Compile `fixture.comp` with LWJGL shaderc (`vulkan_1_2`), call `SpirvManifest.write(spirv, "main")`, parse it with Gson, and assert:
  - workgroup `[8,8,1]`;
  - bindings `(0,"frame",uniform_buffer)`, `(1,"source",sampled_texture)`, `(2,"target",storage_image)`;
  - constant `(0,"LEVELS",6)`;
  - `pushConstantSize == 12`;
  - capabilities empty;
  - frame members `viewSize@0/16, exposureMix@16/16, frameTime@32/4, exposureDarken@36/4, sunHeight@40/4, twilight@44/4`.

  Also add `SpirvManifestTest.unsupportedBindingFails`: a fixture variant with a `uniform samplerBuffer` at binding 3 → `GradleException`/`IllegalStateException` whose message names the entry and `binding 3`.
  Also add `PassesConfigTest.parsesVariants` for `exposure.histogram = exposure/histogram.slang subgroup` → `Entry("exposure","histogram","exposure/histogram.slang",["subgroup"])`.
- [ ] **Step 3: Run** `./gradlew -p buildSrc test`. Expected: FAIL (classes missing).
- [ ] **Step 4: Implement:**
  - `buildSrc/build.gradle`: `java-gradle-plugin`, plugin id `afterglow.passes`; dependencies `org.lwjgl:lwjgl`, `lwjgl-shaderc`, `lwjgl-spvc` 3.4.3, with the host's natives as in `core/build.gradle`, and `com.google.code.gson:gson:2.11.0`.
  - `SpirvManifest`: `spvc_context_parse_spirv`, then `spvc_compiler_create` (`SPVC_BACKEND_NONE`), then `spvc_compiler_create_shader_resources`. Read uniform buffers, sampled images, storage images and storage buffers with their `DecorationBinding`; read `spvc_compiler_get_specialization_constants`; get the push constant size from `spvc_compiler_get_declared_struct_size`; get capabilities from `spvc_compiler_get_declared_capabilities`; get the workgroup size from `spvc_compiler_get_execution_mode_argument_by_index` (`LocalSize`). Name each binding by its variable name, or by its block type name when the variable has none. Binding 0's block is reported as `"frame"`.
  - `PassesPlugin`: register `compilePassGlsl` (inputs `src/main/passes/**/*.comp`, output `build/passes`) and `passManifests`; wire `processResources.dependsOn passManifests`.
- [ ] **Step 5: Run** `./gradlew -p buildSrc test`. Expected: PASS.
- [ ] **Step 6: Commit** "Build GLSL native passes and their manifests from SPIR-V".

### Task 3: Pass requests in `NativePasses`, the catalog and the macros

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PassCatalog.java`
- Modify: `core/src/main/java/dev/afterglow/core/NativePasses.java`, `core/src/main/java/dev/afterglow/core/PackCompiler.java:122`
- Test: `core/src/test/java/dev/afterglow/core/NativePassesTest.java` (extend, or create if absent), `PackCompilerTest` (extend)

**Interfaces:**
- Produces:
  - `record PassRequest(String name, String outputImage, Map<String, Integer> constants)`;
  - `NativePasses` gains the component `List<PassRequest> passes` (last component). `NONE` has `List.of()`.
  - `PassCatalog.BLOOM = "bloom"`, `PassCatalog.EXPOSURE = "exposure"`, `static Set<String> names()`.
  - `PassCatalog.macro(String name) → "AFTERGLOW_PASS_" + name.toUpperCase(Locale.ROOT)`.
- Rules, all read after conditionals, with values through `macros` as `number()` does:
  - `afterglow.pass.bloom=<bool>`:
    - `.levels` ∈ {4,5,6}, default 6, becomes constant `LEVELS`;
    - `.output` is required: a 2D image, relative, format `RGBA16F`.
  - `afterglow.pass.exposure=<bool>`:
    - `.output` is required: a 2D image, not relative, 1x1, `RGBA16F`, not cleared;
    - constant `DIMENSION` = 1 when `NETHER` is in macros, 2 when `END` is, otherwise 0.
  - Problems become warnings, never exceptions:
    - an unknown pass name under `afterglow.pass.` (other than `taau`);
    - an unknown key;
    - a value out of range (the default is used);
    - a missing output, or one that fails the image check (the request is dropped, `"; the pass is off"` appended).
  - `checkedAgainst(ImageDirectives)` checks pass outputs as it already checks the block volume.
- In `PackCompiler`, next to `AFTERGLOW_TAAU`: one `#define AFTERGLOW_PASS_<NAME>` per kept request.

- [ ] **Step 1: Write the failing tests:**
  - `bloomRequestReadsLevelsThroughMacros`: properties `afterglow.pass.bloom=BLOOM\nafterglow.pass.bloom.levels=BLOOM_LEVELS\nafterglow.pass.bloom.output=bloom_img` with macros `BLOOM=true, BLOOM_LEVELS=5` → one request `("bloom","bloom_img",{LEVELS=5})`, no warnings.
  - `bloomLevelsOutOfRangeWarnsAndUsesSix`: `.levels=7` → `LEVELS=6`, one warning containing `"afterglow.pass.bloom.levels"` and `"4 5 6"`.
  - `exposureDimensionFollowsMacros`: macros with `NETHER` → `DIMENSION=1`; with `END` → `2`; neither → `0`.
  - `missingOutputDropsThePass`: bloom with no `.output` → no request, a warning ending `"; the pass is off"`.
  - `unknownPassWarns`: `afterglow.pass.froxels=true` → a warning containing `"froxels"`.
  - `outputMustMatchItsShape`: through `checkedAgainst`, an exposure output that is relative → dropped with a warning naming the image. A bloom output that is `RGBA8` → dropped.
  - `taauStillParses`: the existing TAAU lines together with bloom → `taau()` is true and the bloom request is present.
  - `PackCompilerTest.passMacrosAreDefinedForKeptRequests`: a compiled test pack with a bloom request has `#define AFTERGLOW_PASS_BLOOM` in its `final` source. Without the request, it does not.
- [ ] **Step 2: Run** `./gradlew :core:test --tests '*NativePasses*' --tests '*PackCompilerTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement** the parsing in `NativePasses.parse` (TAAU parsing unchanged), the image checks in `checkedAgainst`, and the macro in `PackCompiler`. Update every `new NativePasses(...)` call site.
- [ ] **Step 4: Run** the same command, then `./gradlew :core:test`. Expected: PASS, and every existing test still passes.
- [ ] **Step 5: Commit** "Read native pass requests for bloom and exposure and define their macros".

### Task 4: Variant choice and constants

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PassVariants.java`
- Test: `core/src/test/java/dev/afterglow/core/PassVariantsTest.java`

**Interfaces:**
- Consumes: `PassManifest` (Task 1), `PassRequest` (Task 3).
- Produces:
  - `record Choice(String variant, PassManifest manifest)`;
  - `static Optional<Choice> pick(Map<String, PassManifest> variants, Set<String> deviceCaps)`. Keys are variant names, with `""` for the base. It picks the variant with the most capabilities all of which the device has; ties are broken by name. Empty only when no variant fits.
  - `static int[] constantValues(PassManifest manifest, Map<String, Integer> requested)`: one value per `manifest.constants()` in order. A requested value wins; otherwise the default.

- [ ] **Step 1: Write the failing tests:**
  - `picksSubgroupVariantWhenTheDeviceHasIt`: base (no caps) and `subgroup` (`GroupNonUniformArithmetic`, `GroupNonUniformBallot`); device has both → `"subgroup"`.
  - `fallsBackToBase`: the device lacks `GroupNonUniformBallot` → `""`.
  - `noVariantFits`: only a `rayquery` variant needing `RayQueryKHR` and an empty device → `Optional.empty()`.
  - `constantsFollowTheRequest`: manifest constants `LEVELS(0, default 6)`, request `{LEVELS=4}` → `[4]`. An empty request → `[6]`.
  - `constantsAreStableAcrossReloads`: the same inputs called twice give equal arrays. Changing 4 → 6 → 4 gives `[4]`, `[6]`, `[4]`.
- [ ] **Step 2: Run** `./gradlew :core:test --tests '*PassVariantsTest*'`. Expected: FAIL.
- [ ] **Step 3: Implement** `PassVariants`.
- [ ] **Step 4: Run** the same command. Expected: PASS.
- [ ] **Step 5: Commit** "Pick native pass variants by device capability and fill their constants".

### Task 5: Slang toolchain, the frame block, bloom levels and fixtures

**Files:**
- Create:
  - `gradle/slang.versions`;
  - `src/main/passes/common/frame.slang`;
  - `src/passfixtures/fixture.slang`;
  - `core/src/main/java/dev/afterglow/core/{PassFrame,BloomLevels}.java`;
  - `core/src/test/java/dev/afterglow/core/{PassFrameTest,BloomLevelsTest,PassFixturesTest}.java`;
  - `core/src/test/resources/passfixtures/` (generated, checked in).
- Modify: `buildSrc/.../PassesPlugin.java` (`fetchSlang`, `compileSlang`, `validateSpirv`, `syncPassFixtures`, `checkPassFixtures`; `check.dependsOn checkPassFixtures`).

**Interfaces:**
- Consumes: `SpirvManifest` (Task 2), `PassManifest` (Task 1).
- Produces:
  - `PassFrame.SIZE = 48`;
  - `PassFrame.write(ByteBuffer out, FrameState state, float[] custom, Map<String, Integer> slots)`: writes the fields at the offsets of Task 2's fixture block:
    - `viewSize` = (w, h, 1/w, 1/h) of the render;
    - `exposureMix` = `agExposureMix`;
    - `frameTime`;
    - `exposureDarken` = `agExposureDarken`;
    - `sunHeight` = dot(normalize(sunPosition), normalize(upPosition));
    - `twilight` = `agTwilight.x`.

    Custom values are read from `custom` by `slots` the same way `UniformLayout` reads them. A missing name gives 0.
  - `PassFrame.OFFSETS`: `Map<String,Integer>`.
  - `BloomLevels.sizes(int renderWidth, int renderHeight, int levels) → int[levels][2]`: level 0 is half the render size rounded up, each next level half the previous rounded up, never below 1.
  - `frame.slang` declares `struct PassFrame { float4 viewSize; float4 exposureMix; float frameTime; float exposureDarken; float sunHeight; float twilight; }` and `[[vk::binding(0, 0)]] ConstantBuffer<PassFrame> frame;`.
  - `fixture.slang` has the same shape as `fixture.comp`.

- [ ] **Step 1: Pin Slang.** Take the latest Slang GitHub release, then write `gradle/slang.versions` with `version=`, plus `sha256.linux-x86_64=`, `sha256.windows-x86_64=` and `sha256.macos-aarch64=`, each computed from the downloaded archive. Check whether the archive has `bin/spirv-val`:
  - If it does, `validateSpirv` uses it (`--target-env vulkan1.2` on every `.spv`).
  - If not, `validateSpirv` uses `spirv-val` from `PATH` when present and otherwise logs that it skipped. Note this as toolchain friction for the Task 10 report.
- [ ] **Step 2: Implement the tasks:**
  - `fetchSlang`: download, verify the SHA-256, unpack into the cache. On a checksum mismatch, fail with the expected and actual hash and the version.
  - `compileSlang`: one slangc call per entry and variant, using the Global Constraints flags plus `-D AG_<V>=1` for a variant. Fail with slangc's message.
  - `syncPassFixtures`: build `src/passfixtures/fixture.{slang,comp}` to SPIR-V and manifests, then copy the manifests to `core/src/test/resources/passfixtures/fixture.slang.json` and `fixture.comp.json`. It also copies every shipped pass manifest under `passes/`.
  - `checkPassFixtures`: regenerate into `build/tmp` and fail, naming the file, when anything differs from the checked-in copies.
- [ ] **Step 3: Run** `./gradlew syncPassFixtures`. Expected: the two fixture manifests appear under `core/src/test/resources/passfixtures/`.
- [ ] **Step 4: Write the failing tests:**
  - `PassFixturesTest.bothLanguagesGiveTheSameManifest`: parse both fixture manifests and assert equal workgroup, bindings, constants, push constant size and frame members. Only `entry` may differ.
  - `PassFrameTest.offsetsMatchTheGeneratedBlock`: for each member of the fixture manifest's `frame()`, `PassFrame.OFFSETS.get(name)` equals its offset, and `SIZE == 48`.
  - `PassFrameTest.writesSunHeightAndCustomValues`: sun straight up gives `sunHeight` 1.0. `agExposureMix` in its slot with values (0.5, 1, 2, 1) is read back at offset 16.
  - `BloomLevelsTest`: `sizes(1920,1080,6)` gives level 0 `{960,540}` and level 5 `{30,17}`; `sizes(3,1,6)` gives every level at least `{1,1}`; `sizes(1,1,4)` gives all `{1,1}`.
- [ ] **Step 5: Run** `./gradlew :core:test --tests '*PassFixturesTest*' --tests '*PassFrameTest*' --tests '*BloomLevelsTest*'`. Expected: FAIL (classes missing), except the fixtures test, which should already pass. If it fails, fix the Slang fixture's layout attributes until it passes. That difference is exactly what this test is for.
- [ ] **Step 6: Implement** `PassFrame` and `BloomLevels`.
- [ ] **Step 7: Run** the same command, then `./gradlew check`. Expected: PASS.
- [ ] **Step 8: Commit** "Fetch a pinned slangc, build Slang passes, and check both languages give the same manifest".

### Task 6: The native pass host in the mod

**Files:**
- Create: `src/main/java/dev/afterglow/mod/vulkan/{DeviceCaps,PassPipeline,PassImage,PassBuffer,SpirvPasses,NativePass}.java`
- Modify:
  - `src/main/java/dev/afterglow/mod/vulkan/PackImages.java` (add `public long vkImageView(String name)` if it has none);
  - `src/main/java/dev/afterglow/mod/PassRunner.java` (create, resize and close `SpirvPasses`; dispatch before `final`).

**Interfaces:**
- Consumes: `PassManifest`, `PassVariants`, `PassRequest`, `PassFrame`, `NativePasses.passes()`, `ComputePrograms.Textures`/`Texture`, `GpuTimer`, `VulkanExtras.{device,commandBuffer,barrier,destroyLater}`.
- Produces:
  - `DeviceCaps.read(VulkanDevice) → Set<String>`: from `VkPhysicalDeviceSubgroupProperties`. It adds `GroupNonUniform`, `GroupNonUniformBallot` and `GroupNonUniformArithmetic` when the compute stage and those operations are supported. `-Dafterglow.noSubgroups=true` returns an empty set. The result is logged once at start.
  - `PassPipeline`, made by `SpirvPasses.pipeline(String pass, String entry, Map<String,Integer> constants) throws PackException`:
    - `void bind(VkCommandBuffer, Map<String, Descriptor> byName)`: binding 0 is filled by the host;
    - `void push(VkCommandBuffer, ByteBuffer)`;
    - `void dispatch(VkCommandBuffer, int width, int height)`: groups rounded up by the manifest's workgroup size;
    - `String variant()`.
  - `sealed interface Descriptor permits Sampled, Storage, Buffer`, with `record Sampled(Texture texture)`, `record Storage(long imageView)`, `record Buffer(long buffer, long size)`.
  - `PassImage(String name, int format, int width, int height, int mips)`: GENERAL layout, `long view(int mip)`, `long sampledView()`, `int[] size(int mip)`, `close()`. `PassBuffer(long size)`: `buffer()`, `close()`.
  - `interface NativePass extends AutoCloseable`:
    - `void allocate(int renderWidth, int renderHeight) throws PackException`;
    - `void record(Context ctx)`;
    - `void neutral(VkCommandBuffer)`: clear the output to its off value;
    - `String name()`.
  - `record Context(VkCommandBuffer commands, ComputePrograms.Textures textures, int renderWidth, int renderHeight, GpuTimer timer)`.
  - `SpirvPasses.create(List<PassRequest>, PackImages, PassFactory) throws PackException` and `SpirvPasses.dispatchAll(Context, ByteBuffer frame)`:
    - writes the frame block into a host-owned uniform buffer;
    - runs each pass between `timer.begin/end("native:" + name)`;
    - a pass that throws is closed, its output set `neutral`, and its reason kept;
    - a pass whose entry has no variant the device can run (`PassVariants.pick` empty) is not created; its output is set `neutral` and its reason is `"<pass> is off: the device lacks <capabilities>"`.

    Also `List<String> failures()` and `void close()`.
- Module and pipeline cache: `SpirvPasses` keeps a static `Map<String, Long>` of shader modules and one `VkPipelineCache` for the game's lifetime (both destroyed when the device goes). A pack reload re-creates only pipelines and reuses modules.

- [ ] **Step 1: Implement** `DeviceCaps`, `PassImage`, `PassBuffer`, `PassPipeline` and `SpirvPasses`, following `ComputePrograms.build` and `dispatch`:
  - push-descriptor set layout built from the manifest's bindings (`SAMPLED_TEXTURE` → `COMBINED_IMAGE_SAMPLER`);
  - a push constant range of `pushConstantSize` when it is above 0;
  - `VkSpecializationInfo` built from `PassVariants.constantValues` (4-byte ints, ids from the manifest);
  - `vkCreateComputePipelines` with the shared pipeline cache.

  Read `index.json`, then the manifests and SPIR-V, through the mod's resources (`FabricLoader.getModContainer("afterglow").findPath("assets/afterglow/passes/...")`, as `BuiltinPackFiles` does).
- [ ] **Step 2: Wire into `PassRunner`:**
  - Create `SpirvPasses` where TAAU is created (line ~335) when `pack.nativePasses().passes()` is not empty, the images exist and the device is Vulkan. Pass a `PassFactory` that maps `bloom` → `BloomPass` and `exposure` → `ExposurePass`; until Tasks 7 and 8 these are stubs whose `record` only calls `neutral`.
  - Allocate on resize.
  - In the post-pass loop, when the program `isFinal()`, call `dispatchAll` **before** `resolveTaau`, reading `colortex0` through the same `Textures` the attached compute programs use.
  - Add `SpirvPasses.failures()` to the pack screen's problem line, the same way `taauFailure()` is.
- [ ] **Step 3: Build** with `./gradlew build` on Linux (here) and on the user's Windows machine (done-when 1; macOS only if the user has one, otherwise noted in the checkpoint report). Expected: success, and the jar contains `assets/afterglow/passes/index.json`. Check with `unzip -l build/libs/*.jar | grep passes/`.
- [ ] **Step 4: In game (user):** with the stubs, the built-in pack still loads after Task 9's lines are added locally. The log shows `native:bloom` and `native:exposure` timer labels, and the device capability line. Resize the window and change `RENDER_SCALE` 1.0 → 0.5 → 1.0: there are no Vulkan validation errors (`-Dafterglow.vkValidation=true` if the project has it; otherwise the log only). Switch presets Low → Ultra → Low three times: the log shows pipelines re-created and no `vkCreateShaderModule` after the first load.
- [ ] **Step 5: Commit** "Add the native SPIR-V pass host and run it before final".

### Task 7: Bloom in Slang

**Files:**
- Create: `src/main/passes/common/color.slang`, `src/main/passes/bloom/bloom.slang`, `src/main/java/dev/afterglow/mod/vulkan/BloomPass.java`
- Modify: `src/main/passes/passes.properties` (`bloom.downsample = bloom/bloom.slang`, `bloom.upsample = bloom/bloom.slang`)

**Interfaces:**
- Consumes: `NativePass`, `PassPipeline`, `PassImage`, `BloomLevels`, `PassRequest.constants().get("LEVELS")`.
- Produces:
  - `color.slang`: `float luminance(float3 c)` with weights (0.2126, 0.7152, 0.0722), commented as a copy of `final.fsh` and `composite3`'s weights; `float3 finiteOr0(float3 c)`.
  - `bloom.slang`:
    - specialisation constant `[vk::constant_id(0)] const int LEVELS = 6;`
    - push constant `{ int2 sourceSize; int2 targetSize; int level; }`;
    - bindings 1 `source` (Sampler2D) and 2 `target` (RWTexture2D<float4>);
    - workgroup 8x8.
  - `BloomPass`:
    - owns `PassImage("bloom_chain", RGBA16F, half render size, mips = LEVELS)`;
    - records `LEVELS` downsample dispatches (level 0 reads `colortex0`, level n reads chain mip n−1);
    - then `LEVELS−1` upsample dispatches from the smallest level up (level n reads mip n+1 and adds into mip n);
    - then one upsample into the output pack image (`bloom_img`) from mip 0;
    - `VulkanExtras.barrier` after each dispatch;
    - `neutral` clears `bloom_img` to 0.

The algorithm, which the signatures don't determine:
- **Downsample** is the 13-tap filter (centre 2x2 box 0.5, four corner 2x2 boxes 0.125 each).
- On **level 0 only**:
  - each of the five boxes is weighted by `1 / (1 + luminance(box))` (Karis average) and the sum divided by the weight total;
  - the result is multiplied by `smoothstep(0.6, 2.0, luminance(result))`, keeping today's threshold from `composite1.fsh`.
- **Upsample** is a 3x3 tent (weights 1 2 1 / 2 4 2 / 1 2 1, divided by 16) of the smaller mip, added to the larger. Today's level weights `1/(i+1)` are folded in by scaling each upsample's added term by `1 / (level + 2)`.
- Every read goes through `finiteOr0`, and every write is skipped outside `targetSize`.

- [ ] **Step 1: Write** `color.slang` and `bloom.slang`; add the `passes.properties` lines.
- [ ] **Step 2: Run** `./gradlew syncPassFixtures check`. Expected: PASS, and `core/src/test/resources/passfixtures/passes/bloom/downsample.json` exists with binding names `frame`, `source`, `target` and constant `LEVELS`.
- [ ] **Step 3: Add the test** `PassFixturesTest.bloomManifestsMatchWhatBloomPassBinds`: both bloom manifests bind exactly `frame`, `source` and `target`, have one constant `LEVELS`, and have a push constant size of 20. Run `./gradlew :core:test --tests '*PassFixturesTest*'`. Expected: PASS.
- [ ] **Step 4: Implement** `BloomPass`.
- [ ] **Step 5: In game (user), with Task 9 applied locally:** noon and midnight with torches, Medium preset. Bloom appears around bright sources, with no tiling seams at the screen edges and no black or white squares. Then a render size of 853x479 (odd, through `overrideWidth/Height`) shows no artefact on the right or bottom edge.
- [ ] **Step 6: Commit** "Do the built-in pack's bloom as a Slang compute pass".

### Task 8: Auto-exposure in Slang, with a subgroup variant

**Files:**
- Create: `src/main/passes/exposure/histogram.slang`, `src/main/passes/exposure/resolve.slang`, `src/main/java/dev/afterglow/mod/vulkan/ExposurePass.java`
- Modify: `src/main/passes/passes.properties` (`exposure.histogram = exposure/histogram.slang subgroup`, `exposure.resolve = exposure/resolve.slang`), `src/main/passes/common/color.slang` (add the copied `goldenHour(float sunHeight, float twilight)`)

**Interfaces:**
- Consumes: as Task 7, plus `PassBuffer` and `PassRequest.constants().get("DIMENSION")`.
- Produces:
  - `histogram`:
    - bindings 1 `source` (Sampler2D, `colortex0`) and 2 `bins` (RWStructuredBuffer<uint>, 72 uints: weight and sum per bin);
    - workgroup 16x16;
    - one thread per 4x4 block of the render: four bilinear taps at the centres of its 2x2 sub-blocks, averaged, then `ev = log2(max(luminance, 1e-6))`.
  - `resolve`:
    - bindings 1 `bins` (StructuredBuffer<uint>) and 2 `exposure` (RWTexture2D<float4>, the 1x1 output image);
    - constant `[vk::constant_id(0)] const int DIMENSION = 0;`
    - workgroup 1x1.
  - `ExposurePass`:
    - owns `PassBuffer(72 * 4)`;
    - records `vkCmdFillBuffer` 0, a barrier, `histogram` over ceil(w/4) x ceil(h/4), a barrier, then `resolve`;
    - `neutral` clears the exposure image to 0.

The algorithm, carried over from `program/composite3.glsl`:
- **Bins:** 36 bins, `LOG_LOW = -14`, half a stop each; `bin = clamp(int((ev - LOG_LOW) * 2), 0, 35)`.
- **Metering weight** `w` from `frame.exposureMix.w` exactly as in `composite3.glsl` (whole, centre, spot), with `aspect = viewSize.x / viewSize.y`.
- **The sum term** uses `min(ev, 2.0)`.
- **Fixed point:** weight added as `uint(round(w * 1024))`; sum added as `uint(round((min(ev, 2.0) + 16.0) * w * 1024))`. The +16 offset is removed in `resolve` by subtracting `16 * weight`. The adds are integer, so the base and subgroup variants give **bit-identical bins**.
- **Base variant:** `groupshared uint[72]`, `InterlockedAdd`, then one global `InterlockedAdd` per non-zero bin per group.
- **Subgroup variant** (`#if AG_SUBGROUP`): a wave-match loop.
  ```
  bool done = false;
  while (!done) {
      uint first = WaveReadLaneFirst(bin);
      if (bin == first) {
          uint wSum = WaveActiveSum(wFixed);
          uint sSum = WaveActiveSum(sFixed);
          if (WaveIsFirstLane()) { InterlockedAdd(shared[2 * bin], wSum); InterlockedAdd(shared[2 * bin + 1], sSum); }
          done = true;
      }
  }
  ```
  After that it is the same as the base variant.
- **`resolve`** is `composite3.glsl` from "The weighted mean of the log" to the end, with these changes:
  - `SKIP_DARK = 0.08` and `SKIP_BRIGHT = 0.04`;
  - the `NETHER`/`END` branches become `DIMENSION != 0`;
  - `goldenHour()` and `sunHeight()` come from `frame.sunHeight` and `frame.twilight`;
  - `frameTime` comes from `frame.frameTime`;
  - the previous value is read from `exposure[int2(0,0)]` and the result written back there. `previous.r > 0` still means "has history".
- A non-finite average luminance is skipped (weight 0).

- [ ] **Step 1: Write** `histogram.slang`, `resolve.slang` and `goldenHour` in `color.slang`; add the `passes.properties` lines.
- [ ] **Step 2: Run** `./gradlew syncPassFixtures check`. Expected: PASS. `passfixtures/passes/exposure/` holds `histogram.json`, `histogram.subgroup.json` and `resolve.json`. `histogram.subgroup.json`'s capabilities include `GroupNonUniformArithmetic` and `GroupNonUniformBallot`; `histogram.json` has none.
- [ ] **Step 3: Add the test** `PassFixturesTest.exposureVariantsDifferOnlyInCapabilities`: the two histogram manifests have equal bindings, workgroup and push size, and `PassVariants.pick` takes `subgroup` with both capabilities and `""` without. Run it. Expected: PASS.
- [ ] **Step 4: Implement** `ExposurePass`. For the checks in Steps 5 and 6, add `-Dafterglow.exposureProbe=true`: every 120 frames it copies the exposure texel to a host-visible buffer and logs `exposure probe ev=<log2 r> adapted=<g> variant=<variant>`. Also add `-Dafterglow.nanProbe=true`: before the passes, it writes one NaN texel into `colortex0` at the centre with `vkCmdClearColorImage` on a 1x1 region.
- [ ] **Step 5: In game (user):** a fixed noon scene, standing still, with `-Dafterglow.exposureProbe=true`, run once as is and once with `-Dafterglow.noSubgroups=true`. The settled `ev` values are equal to 3 decimals, and the variant reads `subgroup` and then the base variant.
- [ ] **Step 6: In game (user):** with `-Dafterglow.nanProbe=true` added, `ev` stays finite and within 0.05 of Step 5's value.
- [ ] **Step 7: Commit** "Do the built-in pack's auto-exposure as a Slang compute pass, with a subgroup variant".

### Task 9: Switch the built-in pack to the passes

**Files:**
- Modify: `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/shaders.properties`, `shaders/final.fsh`
- Delete: `shaders/composite1.fsh`, `composite1.vsh`, `composite2.fsh`, `composite2.vsh`, `composite3.fsh`, `composite3.vsh`, `program/composite3.glsl`, `world-1/composite3.fsh`, `world1/composite3.fsh`
- Test: `core/src/test/java/dev/afterglow/core/BuiltinPackTest.java`

**Interfaces:**
- Consumes: the request keys of Task 3, and the samplers of the two images.
- Produces, in `shaders.properties`:
  - remove `program.composite1.enabled`, `program.composite2.enabled`, `program.composite3.enabled` and the `world-1/composite3` and `world1/composite3` lines;
  - add:
    ```
    image.bloom_img = bloom_sampler rgba rgba16f half_float false true 0.5 0.5
    image.exposure_img = exposure_sampler rgba rgba16f half_float false false 1 1
    afterglow.pass.bloom=BLOOM
    afterglow.pass.bloom.levels=BLOOM_LEVELS
    afterglow.pass.bloom.output=bloom_img
    afterglow.pass.exposure=AUTO_EXPOSURE
    afterglow.pass.exposure.output=exposure_img
    ```
    The image lines go where the pack's other `image.` lines are, inside the same conditionals that make images available.
- In `final.fsh`:
  - `#ifdef BLOOM` / `#ifdef AUTO_EXPOSURE` become `#ifdef AFTERGLOW_PASS_BLOOM` / `#ifdef AFTERGLOW_PASS_EXPOSURE`;
  - it samples `bloom_sampler` at `texcoord`, and `exposure_sampler` at `vec2(0.5)`;
  - the strength line `* 0.12 * agBloomStrength` stays.

  Options, screens, lang and presets are unchanged.

- [ ] **Step 1: Write the failing tests** in `BuiltinPackTest`:
  - `requestsBothPassesByDefault`: `compile(Map.of())` gives `nativePasses().passes()` with names `bloom` and `exposure`, the bloom constant `LEVELS` 6, and `AFTERGLOW_PASS_BLOOM` and `AFTERGLOW_PASS_EXPOSURE` defined in `final`'s source;
  - `bloomOffRemovesItsPassAndMacro`: `BLOOM` off gives no bloom request, no `AFTERGLOW_PASS_BLOOM`, and still no warnings and no compile errors;
  - `autoExposureOffLikewise`;
  - `bloomLevelsReachTheConstant`: `BLOOM_LEVELS=4` gives `LEVELS` 4;
  - `netherAndEndSetDimension`: `compile("minecraft:the_nether", Map.of())` gives exposure `DIMENSION` 1, and the End gives 2;
  - `noCompositeOneToThree`: the compiled pack has no programs named `composite1`, `composite2` or `composite3`.
- [ ] **Step 2: Run** `./gradlew :core:test --tests '*BuiltinPack*'`. Expected: the new tests FAIL.
- [ ] **Step 3: Edit** `shaders.properties` and `final.fsh`, and delete the files listed.
- [ ] **Step 4: Run** `./gradlew :core:test`. Expected: PASS, including every existing built-in pack test and its preset and option gating tests (each value of every performance option still loads with zero findings).
- [ ] **Step 5: In game (user):** `shot.sh` scenes (noon, dusk, midnight with torches, underwater, rain) for Low, Medium and Ultra, each beside the same scene from `main` at `3601923`. The user judges them the same or better. If bloom is clearly stronger or weaker, change only the `1 / (level + 2)` factor in `bloom.slang` or the `0.12` in `final.fsh`, and record the value chosen.
- [ ] **Step 6: Commit** "Switch the built-in pack's bloom and exposure to the native passes".

### Task 10: Measurement and the "keep Slang?" checkpoint

**Files:**
- Create: `src/passfixtures/histogram.comp` (a GLSL copy of `exposure/histogram.slang`, base variant only, same bindings, workgroup and fixed-point maths); `.superpowers/sdd/2026-11-12-slang-checkpoint.md` (not committed: `.superpowers/` is ignored)
- Modify:
  - `buildSrc/.../PassesPlugin.java`: build `histogram.comp` into the shipped passes as `exposure.histogram` variant `glsl`, only when `-PwithGlslHistogram` is set;
  - `ExposurePass`: `-Dafterglow.exposureGlsl=true` picks variant `glsl` when present;
  - `PassFixturesTest`: the GLSL histogram manifest equals the Slang base one, apart from `entry`.

- [ ] **Step 1: Write** `histogram.comp` and run `./gradlew syncPassFixtures check -PwithGlslHistogram`. Expected: PASS, with `PassFixturesTest.glslHistogramMatchesSlang` included.
- [ ] **Step 2: In game (user):** `measure.sh` back to back at 1920x1080 and at the S1 measurement size, on the Medium preset:
  - (a) `main` at `3601923`: the sum of `composite1`, `composite2` and `composite3` GPU times;
  - (b) this branch: `native:bloom` plus `native:exposure`;
  - (c) this branch with `-Dafterglow.exposureGlsl=true`: `native:exposure`.

  Done-when 2 holds if (b) ≤ (a).
- [ ] **Step 3: In game (user):** change `BLOOM_LEVELS` 6 → 4 in Pack Settings. The log shows pipeline re-creation for `bloom` and no `vkCreateShaderModule` or shaderc call for the native passes (done-when 3).
- [ ] **Step 4: Write the checkpoint report** with the four headings of spec §6, filled from:
  - clean `./gradlew build` time with and without `compileSlang` (`--rerun-tasks`, three runs each, median);
  - every slangc problem met in Tasks 5–8, and whether Step 1 of Task 5 found `spirv-val`;
  - how compile errors were traced in Tasks 7 and 8;
  - line counts of `bloom.slang` + `histogram.slang` + `resolve.slang` against `histogram.comp`, plus an estimate for a GLSL bloom of the same design;
  - (b) against (c) from Step 2.

  End the report with "Keep Slang" or "Drop Slang" as a recommendation, and ask the user to choose.
- [ ] **Step 5: Commit** "Add a GLSL histogram for comparison and record the Slang checkpoint" (the report itself stays in `.superpowers/sdd/`).
- [ ] **Step 6: After the user chooses:**
  - **Keep:** nothing more in F.
  - **Drop:** a follow-up branch rewrites `bloom.slang`, `resolve.slang` and `color.slang` as `.comp`, makes `histogram.comp` the shipped base, adds a GLSL subgroup variant, and removes `fetchSlang`, `compileSlang` and `gradle/slang.versions`. That work is its own small plan.
