# Slice 29: storage buffers, custom textures and world-space reflections — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Complementary Reimagined at its Ultra profile loads on Vulkan with colored lighting and world-space
reflections: a pack's storage buffers (`bufferObject.N`), custom textures (`customTexture.NAME`) and `atlasSize`.

**Architecture:** Core reads `bufferObject.N` with the images (`ImageDirectives`), gives each buffer a binding in
set 1 after the images, and rewrites declared `buffer` blocks into set 1; it reads `customTexture.NAME` into
`PackTextures`. The mod's `PackImages` makes, zeroes and binds the buffers in the set it already owns (the mixins carry
all of set 1 unchanged); `PassRunner` binds custom textures under their names in every program, through the game's
ordinary samplers, so they also work on OpenGL. `atlasSize` comes from the game's block atlas each frame.

**Tech Stack:** Java 25, Fabric Loom, Mixin, LWJGL 3.4 (Vulkan, VMA) as shipped with Minecraft 26.3, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-15-afterglow-slice29-storage-buffers-design.md`

## Global Constraints

- Build with JDK 26: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`; bytecode targets 25.
- Branch `slice29-storage-buffers` (already created from `main` at `7458703`; the spec is committed on it).
- Set 1 layout: image `i` storage at `2 * i`, its sampler at `2 * i + 1`; buffer `bufferObject.N` at
  `2 * imageCount + N`. Buffers are zeroed once when made and kept between frames and across resizes.
- Storage buffers exist only where `IRIS_FEATURE_CUSTOM_IMAGES` does (Vulkan with the slice-28 features);
  `IRIS_FEATURE_SSBO` is defined exactly there. Custom textures work on both backends.
- A name that is both a custom texture and a built-in sampler is the custom texture.
- All Vulkan objects are destroyed through `VulkanExtras.destroyLater`.
- Never commit anything in `run/`. `run4.sh`/`shot.sh` rewrite `run/config/afterglow.json`: back it up first and restore
  it after. Do not close the game while the user is using it: check for a running game first and ask.
- Shell heredocs halve backslashes: write Java/GLSL containing backslashes with the Write or Edit tool.
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and
  `Claude-Session: https://claude.ai/code/session_01UV4X2hmv1dkRMNBX4xBqnV`.

## Review Focus

1. **A buffer block whose binding has no `bufferObject.N`** (a pack declaring more buffers than it lists): refused by
   name, and the failure route loads the pack without its images. Test: Task 2 rewriter test.
2. **Window resize with buffers**: buffers keep their contents and are not remade; the new set points at the same
   buffers. Test: Task 5 resize check.
3. **A custom texture in the shadow program and in a compute program**: bound, not black. Test: Task 4 (shadow
   samplers go through `bindGbufferSamplers`; compute through `computeTexture`), Task 5 test pack reads the atlas in
   `final` and the shadow program.
4. **OpenGL**: `bufferObject` lines warned about and ignored, custom textures bound. Test: Task 5 OpenGL shot.
5. **A buffer larger than `maxStorageBufferRange` or the memory allowance**: no crash, the failure route, chat names
   the buffer and its size. Test: Task 1 unit test of `tooLarge`, Task 6 check at 512.

---

## File map

Core (`core/src/main/java/dev/afterglow/core/`): `ImageDirectives.java` (buffers, bindings, `tooLarge`),
`IrisFeatures.java` (`IRIS_FEATURE_SSBO`), `GlslRewriter.java` (`placeStorageBuffers`), `PackTextures.java`
(`customTexture`), `PackCompiler.java` (no warning for custom texture names), `GameValues.java` (atlas size),
`UniformLayout.java` (`atlasSize`). Tests: `ImageDirectivesTest`, `IrisFeaturesTest`, `ImageRewriteTest`,
`PackTexturesTest`, `UniformLayoutTest`, `CustomUniformsTest` (GameValues constructor).

Mod (`src/main/java/dev/afterglow/mod/`): `vulkan/PackImages.java` (buffers), `PassRunner.java` (custom textures),
`GameReadings.java` (atlas size), `PackManager.java` (note text).

Test pack: `testpacks/afterglow-voxel-test/shaders/` (`shaders.properties`, `shadow.vsh`, `final.fsh`). Docs: `README.md`.

---

### Task 1: Storage buffers in `ImageDirectives`, and `IRIS_FEATURE_SSBO`

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/ImageDirectives.java`, `IrisFeatures.java`
- Test: `core/src/test/java/dev/afterglow/core/ImageDirectivesTest.java`, `ImageSizeTest.java`, `IrisFeaturesTest.java`

**Interfaces:**
- Produces: record `ImageDirectives(List<Image> images, List<Buffer> buffers)` (replaces the boolean
  `storageBuffers`; `storageBuffers()` is removed, callers use `!buffers().isEmpty()`); record
  `Buffer(int index, long size)`; `bindings()` adds `"bufferObject.N"` → `Binding(2 * images.size() + N, true,
  "layout(std430, set = 1, binding = B)")`; `tooLarge(int sw, int sh, int max2d, int max3d, long maxBufferRange,
  long budget)`; constant `ImageDirectives.BUFFER_PREFIX = "bufferObject."`.
  `IrisFeatures.macros(true)` = `{IRIS_FEATURE_CUSTOM_IMAGES, IRIS_FEATURE_SSBO, IS_IRIS, IRIS_VERSION}`.

- [ ] **Step 1: Failing tests.** In `ImageDirectivesTest`, replace `storageBuffersAreNoted` and the
  `assertFalse(d.storageBuffers())` line with:

```java
    @Test
    void storageBuffersComeAfterTheImagesInSetOne() throws Exception {
        ImageDirectives d = ImageDirectives.parse("""
            image.a = a_sampler red_integer r16ui unsigned_int true false 8 8 8
            bufferObject.0 = 5376
            bufferObject.3 = SIZE
            """, java.util.Map.of("SIZE", "1024"));
        assertEquals(java.util.List.of(new ImageDirectives.Buffer(0, 5376), new ImageDirectives.Buffer(3, 1024)), d.buffers());
        assertEquals(new ImageDirectives.Binding(2, true, "layout(std430, set = 1, binding = 2)"), d.bindings().get("bufferObject.0"));
        assertEquals(new ImageDirectives.Binding(5, true, "layout(std430, set = 1, binding = 5)"), d.bindings().get("bufferObject.3"));
    }

    @Test
    void badBufferLinesFail() {
        for (String line : java.util.List.of("bufferObject.0 = 0", "bufferObject.0 = lots", "bufferObject.16 = 64",
                "bufferObject.0 = 64 true 1.0 1.0", "bufferObject.1 = 64\nbufferObject.1 = 32")) {
            assertThrows(PackException.class, () -> ImageDirectives.parse(line + "\n"), line);
        }
    }
```

  and in `complementarysThreeImages` assert `assertTrue(d.buffers().isEmpty());`. In `ImageSizeTest`, change every
  `tooLarge(1920, 1080, 16384, X, BUDGET)` call to `tooLarge(1920, 1080, 16384, X, Long.MAX_VALUE, BUDGET)` and add:

```java
    @Test
    void buffersCountAndHaveALimitOfTheirOwn() throws Exception {
        ImageDirectives d = ImageDirectives.parse("bufferObject.0 = 810549248\n");
        assertTrue(d.tooLarge(1920, 1080, 16384, 2048, 4L << 30, 6L << 30).isEmpty());
        String range = d.tooLarge(1920, 1080, 16384, 2048, 128L << 20, 6L << 30).orElseThrow();
        assertTrue(range.contains("bufferObject.0") && range.contains("773 MiB"), range);
        String memory = d.tooLarge(1920, 1080, 16384, 2048, 4L << 30, 512L << 20).orElseThrow();
        assertTrue(memory.contains("773 MiB"), memory);
    }
```

  In `IrisFeaturesTest.whereImagesWorkAfterglowPresentsItselfAsIris`, expect
  `Map.of("IRIS_FEATURE_CUSTOM_IMAGES", "", "IRIS_FEATURE_SSBO", "", "IS_IRIS", "", "IRIS_VERSION", "11107")`.

- [ ] **Step 2:** `./gradlew :core:test --tests '*ImageDirectivesTest*' --tests '*ImageSizeTest*' --tests '*IrisFeaturesTest*'`
  → compilation fails (`buffers()`, `Buffer`, six-argument `tooLarge`).

- [ ] **Step 3: Implement.**
  - Record header `ImageDirectives(List<Image> images, List<Buffer> buffers)`; `NONE = new ImageDirectives(List.of(),
    List.of())`; `public record Buffer(int index, long size) {}`; `public static final String BUFFER_PREFIX =
    "bufferObject.";`; `MAX_BUFFERS = 16`.
  - In `parse`, replace the `BUFFER` match with `Pattern.compile("^bufferObject\\.(\\d+)\\s*=\\s*(.*)$")`: tokens of the
    value (macro-expanded as image sizes are); exactly one token, a positive long, index below 16, not seen before;
    otherwise `fail(line, ...)` naming `bufferObject.N` ("screen-relative storage buffers are not supported yet" for a
    four-token value).
  - `bindings()`: after the images, for each buffer, key `BUFFER_PREFIX + index`, binding `2 * images.size() +
    index`, layout `"layout(std430, set = " + SET + ", binding = " + b + ")"`.
  - `tooLarge(..., long maxBufferRange, long budget)`: before the budget check, for each buffer, if `size >
    maxBufferRange` return `"bufferObject." + index + " is " + (size >> 20) + " MiB, larger than the " +
    (maxBufferRange >> 20) + " MiB a storage buffer may have on this graphics card"`; add each buffer's size to the
    total.
  - `IrisFeatures.macros(true)` adds `PREFIX + "SSBO"`; add `public static final String SSBO = PREFIX + "SSBO";`.

- [ ] **Step 4:** `./gradlew :core:test` → all pass. Fix callers the compiler names (`PackManager` uses
  `storageBuffers()`: replace with `!pack.images().buffers().isEmpty()`; `PackImages.checkFits` passes
  `properties.limits().maxStorageBufferRange() & 0xFFFFFFFFL` before the budget). Run `./gradlew build` → success.

- [ ] **Step 5: Commit** "Read a pack's storage buffers and give them bindings after its images".

---

### Task 2: Buffer blocks in set 1

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/GlslRewriter.java`
- Test: `core/src/test/java/dev/afterglow/core/ImageRewriteTest.java`, `ComputeCompileTest.java`

**Interfaces:**
- Consumes: `ImageDirectives.bindings()` with `bufferObject.N` keys (Task 1).
- Produces: in every stage, `layout(std430, binding = N) [qualifiers] buffer NAME {` with a declared `bufferObject.N`
  becomes `layout(std430, set = 1, binding = B) [qualifiers] buffer NAME {`; the packing word of the original layout
  (`std430`, `std140`) is kept; `#extension GL_ARB_shader_storage_buffer_object` is dropped; a buffer block without a
  matching `bufferObject.N`, or without a layout, is refused: `storage buffer NAME (binding N) has no bufferObject.N
  in shaders.properties`. A source with a placed buffer is emitted at `#version` 430 or later.

- [ ] **Step 1: Failing tests** in `ImageRewriteTest` (the existing `aStorageBufferIsRefusedByName` stays and must
  still pass with the new message containing "storage buffer blockDataBuffer"):

```java
    static final Map<String, ImageDirectives.Binding> WITH_BUFFER;
    static {
        try {
            WITH_BUFFER = ImageDirectives.parse("""
                image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
                bufferObject.0 = 4096
                """).bindings();
        } catch (PackException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void aDeclaredBufferIsPlacedInSetOne() throws Exception {
        String vertex = """
            #version 120
            #extension GL_ARB_shader_storage_buffer_object : enable
            #define SSBO_QUALIFIER
            layout(std430, binding = 0) SSBO_QUALIFIER buffer blockDataBuffer {
                uvec4 data[];
            } blockDataSSBO;
            void main() {
                gl_Position = ftransform();
                blockDataSSBO.data[gl_VertexID] = uvec4(1u);
            }
            """;
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(vertex, Stage.VERTEX, VertexLayout.shadow(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of(), WITH_BUFFER);
        assertTrue(r.source().startsWith("#version 430\n"), r.source());
        assertTrue(r.source().contains("layout(std430, set = 1, binding = 2) SSBO_QUALIFIER buffer blockDataBuffer"), r.source());
        assertFalse(r.source().contains("GL_ARB_shader_storage_buffer_object"), r.source());
        String full = IncludeExpander.expand(PackCompiler.withDefines(r.source(), "#define MULTIDRAW_TERRAIN\n"), VanillaStandIns.INCLUDES);
        assertEquals(java.util.Optional.empty(), validator.validate(full, Stage.VERTEX, "shadow"));
    }

    @Test
    void aReadonlyBufferInAFragmentStageValidates() throws Exception {
        String fragment = """
            #version 120
            layout(std430, binding = 0) readonly buffer blockDataBuffer { uvec4 data[]; } blockDataSSBO;
            void main() { gl_FragColor = vec4(blockDataSSBO.data[0]); }
            """;
        GlslRewriter.Result r = GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), WITH_BUFFER);
        assertTrue(r.source().contains("layout(std430, set = 1, binding = 2) readonly buffer blockDataBuffer"), r.source());
        assertEquals(java.util.Optional.empty(), validator.validate(r.source(), Stage.FRAGMENT, "composite"));
    }

    @Test
    void aBufferWithoutItsBufferObjectIsRefused() {
        String fragment = """
            #version 430
            layout(std430, binding = 3) buffer playerVerticesBuffer { vec3 p[216]; };
            void main() { gl_FragColor = vec4(p[0], 1.0); }
            """;
        PackException e = assertThrows(PackException.class,
            () -> GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), WITH_BUFFER));
        assertTrue(e.getMessage().contains("playerVerticesBuffer") && e.getMessage().contains("bufferObject.3"), e.getMessage());
    }
```

  and in `ComputeCompileTest` a compute program with `bufferObject.0` that does `atomicAdd(counter.faces, 1u)` and a
  pack listing `bufferObject.0 = 16` compiles with `computeError() == null` and its source contains
  `set = 1, binding = 4` (two images before it).

- [ ] **Step 2:** run those tests → the new ones fail (blocks are refused).

- [ ] **Step 3: Implement** `placeStorageBuffers(List<Token> tokens, Map<String, ImageDirectives.Binding> images)`
  in place of `refuseStorageBuffers` (called at the same point; returns whether any was placed, which sets the
  `version` to at least 430 as `packImages` does). For each global `buffer` IDENT followed by an IDENT name and
  `{`: walk back over IDENT tokens (qualifiers and macros) to a `)`; find its `(` and the `layout` IDENT before it;
  read `binding\s*=\s*(\d+)` and the packing word (`std430|std140`, default `std430`) from the text between; look up
  `images.get("bufferObject." + n)`; replace the tokens from `layout` to `)` with `layout(<packing>, set = 1,
  binding = <b>)`; refuse as described when there is no layout, no binding or no buffer. In step 1's extension loop,
  also leave out `GL_ARB_shader_storage_buffer_object`.

- [ ] **Step 4:** `./gradlew :core:test` → all pass. Then
  `AFTERGLOW_REAL_PACK=run/shaderpacks/ComplementaryReimagined_r5.9.3.zip AFTERGLOW_REAL_OPTIONS="COLORED_LIGHTING=256,WORLD_SPACE_REFLECTIONS=1" ./gradlew :core:test --tests '*RealPackCompile*' --rerun`
  → expected to pass, or to fail only on `textureAtlas`/`atlasSize`-free issues; record what it reports.

- [ ] **Step 5: Commit** "Place a pack's storage buffer blocks in its resource set".

---

### Task 3: Custom textures and `atlasSize` in core

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/PackTextures.java`, `PackCompiler.java`, `GameValues.java`, `UniformLayout.java`
- Test: `PackTexturesTest.java`, `UniformLayoutTest.java`, `CustomUniformsTest.java` (constructor only)

**Interfaces:**
- Produces: `PackTextures(Texture noise, Map<String, Map<Integer, Texture>> byStage, Map<String, CustomTexture>
  custom, List<String> warnings)`; `record CustomTexture(String name, Texture png, String gameLocation)` (one of the
  two non-null); `GameValues` gains `int atlasWidth, int atlasHeight` (last two components; `NONE` uses 0, 0);
  uniform `atlasSize` (`IVEC2`, appended after `previousCameraPositionFract`, before the custom pool).

- [ ] **Step 1: Failing tests.** `PackTexturesTest`:

```java
    @Test
    void customTexturesFromThePackAndFromTheGame(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/lib/textures"));
        Files.write(tmp.resolve("shaders/lib/textures/cloud.png"), PNG);
        try (PackFiles files = PackFiles.open(tmp)) {
            PackTextures t = PackTextures.parse("""
                customTexture.textureAtlas = minecraft:textures/atlas/blocks.png
                customTexture.cloudWaterTex = lib/textures/cloud.png
                customTexture.raw = lib/raw.bin TEXTURE_2D RGBA8 4 4 RGBA UNSIGNED_BYTE
                """, files);
            assertEquals("minecraft:textures/atlas/blocks.png", t.custom().get("textureAtlas").gameLocation());
            assertEquals("shaders/lib/textures/cloud.png", t.custom().get("cloudWaterTex").png().path());
            assertFalse(t.custom().containsKey("raw"));
            assertTrue(t.warnings().stream().anyMatch(w -> w.contains("customTexture.raw")), t.warnings().toString());
        }
    }
```

  (use the PNG byte array constant the test class already has for its noise test; if it has none, write a 1x1 PNG
  with `javax.imageio.ImageIO` into the folder). `UniformLayoutTest`: the custom pool moves 16 bytes
  (`afterglowCustom0` 1152 → 1168, size accordingly), and a test that `atlasSize` is written from
  `GameValues(…, 1024, 512)` as ints 1024 and 512. Update every `new GameValues(...)` in tests with `, 0, 0`.

- [ ] **Step 2:** run them → fail to compile.

- [ ] **Step 3: Implement.** In `PackTextures.parse`, for `customTexture`: value with more than one token →
  warning "customTexture.NAME: raw textures and textures with parameters are not supported yet"; a value matching
  `^[a-z0-9_.-]+:[a-z0-9_./-]+$` → `CustomTexture(name, null, value)`; otherwise the existing path, PNG and
  inside-shaders checks, then `CustomTexture(name, texture, null)`. `GameValues`: two ints, doc "atlasWidth and
  atlasHeight are the block atlas's size". `UniformLayout`: `add("atlasSize", Type.IVEC2, state -> new
  org.joml.Vector2i(state.game().atlasWidth(), state.game().atlasHeight()));` after the camera members.
  `PackCompiler`: where a sampler resolving to `UNSUPPORTED` is warned about (shadow at the `slot ==
  SamplerNames.UNSUPPORTED || ...` check, and in `compileKind`), skip names in `pack.textures().custom()`.

- [ ] **Step 4:** `./gradlew :core:test` → all pass; `./gradlew build` → fix `GameReadings` (`, atlas[0], atlas[1]`
  with the size read in Task 4; pass `0, 0` for now).

- [ ] **Step 5: Commit** "Read a pack's custom textures, and tell packs the block atlas's size".

---

### Task 4: Buffers on Vulkan, custom textures and `atlasSize` in the mod

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/vulkan/PackImages.java`, `PassRunner.java`, `GameReadings.java`, `PackManager.java`

**Interfaces:**
- Consumes: `ImageDirectives.buffers()`, bindings (Task 1); `PackTextures.custom()` (Task 3).
- Produces: `PackImages` buffers made in the first `allocate`, kept over later ones, written into each new set,
  destroyed in `close`; `PassRunner.customTexture(String) → ComputePrograms.Texture` (null when not custom).

- [ ] **Step 1: `PackImages`.**
  - Field `private final List<long[]> buffers = new ArrayList<>(); // {vkBuffer, allocation}`.
  - Constructor: count `directives.buffers().size()` more layout bindings, type `VK_DESCRIPTOR_TYPE_STORAGE_BUFFER`,
    binding `2 * images.size() + index`, same stages.
  - `allocate`: when `buffers` is empty and `directives.buffers()` is not, make each with
    `Vma.vmaCreateBuffer(vma, VkBufferCreateInfo(size, VK_BUFFER_USAGE_STORAGE_BUFFER_BIT |
    VK_BUFFER_USAGE_TRANSFER_DST_BIT, EXCLUSIVE), VmaAllocationCreateInfo(VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE), ...)`
    (failure: `PackException("bufferObject.N (X MiB) could not be made: Vulkan error R")`) and
    `vkCmdFillBuffer(commands, buffer, 0, VK_WHOLE_SIZE, 0)` before the barrier. The early return for "no relative
    image and a set exists" stays: buffers do not depend on the screen.
  - `makeSet`: pool size entry `VK_DESCRIPTOR_TYPE_STORAGE_BUFFER` × buffer count; one write per buffer with
    `VkDescriptorBufferInfo(buffer, 0, VK_WHOLE_SIZE)`.
  - `close`: destroy the buffers (`Vma.vmaDestroyBuffer`) in the same `destroyLater`.
  - `checkFits`: pass `properties.limits().maxStorageBufferRange() & 0xFFFFFFFFL` (Task 1 step 4).
  - Log line: "Made the pack's N images and M buffers for WxH (X MiB)".

- [ ] **Step 2: Custom textures in `PassRunner`.**
  - In `uploadPackTextures`: for each custom texture with a PNG, `upload(...)` and keep the view in
    `Map<String, GpuTextureView> customViews`.
  - `ComputePrograms.Texture customTexture(String name)`: a PNG → its view with `clampToEdge(LINEAR)`; a game
    location → `Minecraft.getInstance().getTextureManager().getTexture(Identifier.parse(location)).getTextureView()`
    with `clampToEdge(NEAREST)` (an unparseable location: warn once, black); null when the name is not custom.
  - First thing in the per-sampler loop of `bindSamplers` and `bindGbufferSamplers` (after the `Sampler0`/`Sampler2`
    skip), and of `computeTexture`: `Texture custom = customTexture(sampler); if (custom != null) { pass.setUniform(sampler,
    custom.view(), custom.sampler()); continue; }` (in `computeTexture`, `return custom`).
  - In `create`'s warning loop, skip names that are custom textures.
- [ ] **Step 3: `atlasSize`.** In `GameReadings.read`, read
  `Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTexture()` width and height
  at mip 0 (0, 0 if it is not there yet) into the new `GameValues` components.
- [ ] **Step 4: `PackManager`.** `packWantsBuffers` now means "asks for buffers it could not have": set it only on the
  retry path when `bufferObject` lines exist and custom images were off; drop the clause "which Afterglow does not
  have yet" from the note and say "its storage buffers are off too".
- [ ] **Step 5:** `./gradlew :core:test build` → success.
- [ ] **Step 6: Commit** "Make a pack's storage buffers on Vulkan, and bind its custom textures everywhere".

---

### Task 5: The test pack, in the game

**Files:** `testpacks/afterglow-voxel-test/shaders/shaders.properties`, `shadow.vsh`, `final.fsh`

- [ ] **Step 1:** `shaders.properties` gains `bufferObject.0 = 16` and
  `customTexture.textureAtlas = minecraft:textures/atlas/blocks.png`. `shadow.vsh` (inside the
  `IRIS_FEATURE_CUSTOM_IMAGES` block) declares `layout(std430, binding = 0) buffer counter { uint faces; } faceCount;`
  and does `atomicAdd(faceCount.faces, 1u)` where it stores a voxel. `final.fsh` declares the same block `readonly`
  and `uniform sampler2D textureAtlas;` (outside the `#ifdef`, since custom textures work on OpenGL too), and draws:
  a third square right of the two voxel squares, green when `faceCount.faces > 0u` and red otherwise (inside the
  `#ifdef`), and a fourth square showing `texture2D(textureAtlas, inSquare * 0.25)` (both backends).
- [ ] **Step 2:** core check: `AFTERGLOW_REAL_PACK=testpacks/afterglow-voxel-test ./gradlew :core:test --tests '*RealPackCompile*' --rerun` → pass.
- [ ] **Step 3:** in the game (check the game is not running, back up `afterglow.json`): copy the pack into
  `run/shaderpacks`, `shot.sh voxel3 vulkan afterglow-voxel-test`: expected white and cyan footprints, a green
  square, a square of block textures; the log line names 2 images and 1 buffer. `shot.sh voxel3-gl opengl
  afterglow-voxel-test`: expected only the atlas square, warnings for the images, the buffer and shadowcomp.
  Resize check with `.superpowers/sdd/resize.ps1` while `run4.sh` runs: the "Made" line repeats only for the images
  (the pack has no relative image, so it does not repeat at all) and the green square stays green. Restore
  `afterglow.json`.
- [ ] **Step 4: Commit** "Count terrain faces in a storage buffer and show the block atlas in the voxel test pack".

---

### Task 6: Complementary at Ultra, and the README

- [ ] **Step 1:** `RealPackCompile` with `COLORED_LIGHTING=256,WORLD_SPACE_REFLECTIONS=1`, then with every Ultra
  profile setting (`SHADOW_QUALITY=2,shadowDistance=224.0,WATER_REFLECT_QUALITY=2,BLOCK_REFLECT_QUALITY=3,LIGHTSHAFT_QUALI_DEFINE=2,SSAO_QUALI_DEFINE=2,FXAA_DEFINE=1,DETAIL_QUALITY=3,CLOUD_QUALITY=3,ANISOTROPIC_FILTER=8,COLORED_LIGHTING=256,WORLD_SPACE_REFLECTIONS=1,ENTITY_SHADOW=1,RAIN_PUDDLES=2`)
  → both pass. A failure is debugged (superpowers:systematic-debugging), fixed with a test, and committed.
- [ ] **Step 2:** in the game, by the lake at noon and at the user's light scene at night, Ultra settings via
  `EXTRA`: no error on screen; the log has "Made the pack's 5 images and 1 buffers" (voxel, two flood fill, wsr,
  wsr_lod; puddle with RAIN_PUDDLES) and no Vulkan errors; reflections of blocks on the water. Same view at High for
  comparison. With Sodium once. OpenGL once (the pack runs as at the end of slice 28 there). `COLORED_LIGHTING=512`
  with reflections once (773 MiB buffer + images: expected to fit this card or to take the failure route with chat
  naming the size). Frame time Ultra against High, back to back. Restore `afterglow.json`.
- [ ] **Step 3: README.** In "A pack's own images and compute programs": storage buffers (`bufferObject.N = SIZE`,
  bound after the images, zeroed once, kept between frames; screen-relative ones not supported), custom textures
  (`customTexture.NAME`, pack PNGs and game locations such as the block atlas, on both renderers; raw textures not
  supported), `atlasSize`, `IRIS_FEATURE_SSBO`; replace "Storage buffers ... are not supported yet" and the sentence
  that Ultra and Complementary run without their images with what is now true, and the world-space reflection
  buffer sizes (128: 48.5 MiB, 192: 108.9 MiB, 256: 193.5 MiB, 384: 435 MiB, 512 and up: 773 MiB, on top of the
  colored-lighting images and the reflection images).
- [ ] **Step 4:** `./gradlew :core:test build` → success. **Commit** "Say what storage buffers and custom textures do,
  and that Complementary's Ultra profile runs".
