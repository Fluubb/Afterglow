# Slice 28: custom images, compute programs and colored lighting — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Complementary Reimagined's advanced colored lighting runs on Vulkan: the pack's `image.NAME` images,
writes to them from the shadow program, and its `shadowcomp` compute programs.

**Architecture:** Core parses `image.*` and `iris.features.*`, rewrites image declarations into descriptor set 1
with explicit formats, gives the shadow program `at_midBlock`, and rewrites and validates `shadowcomp*.csh`
compute programs. The mod, on Vulkan only, asks the device for storage writes in vertex and fragment shaders,
owns the images and their descriptor set (`PackImages`), adds that set to the game's Vulkan pipelines that
declare it (three mixins), and records compute dispatches into the game's command buffer (`ComputePrograms`).
When any of this fails the pack is loaded again without `IRIS_FEATURE_CUSTOM_IMAGES`.

**Tech Stack:** Java 25, Fabric Loom, Mixin, LWJGL 3.4 (Vulkan, VMA, shaderc) as shipped with Minecraft 26.3,
JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-15-afterglow-slice28-colored-lighting-design.md`

## Global Constraints

- Build with JDK 26: `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`; bytecode targets 25.
- Branch `slice28-colored-lighting` (already created from `main` at `440fafc`; the spec is committed on it).
- Nothing changes on OpenGL: `IRIS_FEATURE_CUSTOM_IMAGES` is defined only when the backend is Vulkan and the
  device enabled `vertexPipelineStoresAndAtomics`, `fragmentStoresAndAtomics` and
  `shaderStorageImageExtendedFormats`.
- Pack images live in descriptor **set 1**. Image `i` (in `shaders.properties` order) has its storage binding at
  `2 * i` and its sampler (unless the sampler name is `none`) at `2 * i + 1`.
- Pack images stay in `VK_IMAGE_LAYOUT_GENERAL` for their whole life. All Vulkan objects are destroyed through
  `VulkanCommandEncoder.queueForDestroy`, never directly, because frames in flight may still use them.
- Compute programs in this slice: `shadowcomp` and `shadowcomp1`..`shadowcomp99` only, run after the shadow pass
  and before the main pass, only while the shadow pass runs. They may read the uniform block and the pack's
  images; a compute program that samples any other texture fails to compile ("compute programs can sample only
  the pack's images yet"). This narrows spec item 7, which mentioned 2D samplers in set 0: no shipped pack's
  `shadowcomp` needs them, and binding them would need the whole sampler-resolution logic of `PassRunner` again.
- `at_midBlock.w` is 0.
- Commit messages: imperative sentence in the style of the history, ending with
  `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` and
  `Claude-Session: https://claude.ai/code/session_01UV4X2hmv1dkRMNBX4xBqnV`.
- Never commit anything in `run/` (the user's packs and world live there).
- In-game helpers (git-ignored, `.superpowers/sdd/`): `run4.sh NAME BACKEND PACK [WAIT_REGEX] [JVM_OPTS]`,
  `shot.sh NAME BACKEND PACK [WAIT] [SECONDS] [JVM_OPTS]`. `run4.sh` rewrites `run/config/afterglow.json`: back it
  up and restore it afterwards. Test packs must be copied from `testpacks/` into `run/shaderpacks/` first.
- Test commands: `./gradlew :core:test` (whole core suite; do not pass `-q`), `./gradlew build` (mod compiles,
  mixins are checked at launch only).

## Review Focus

1. **Resize with a relative image**: the window is resized while a pack with a screen-relative image runs. Expected:
   the images are remade at the new size, the old ones are destroyed only after the GPU is done with them, and
   nothing flickers or crashes. Test: Task 6, step "resize check".
2. **Reload, switch and dimension change**: F9, choosing another pack and travelling to the Nether while a pack
   with images runs. Expected: the old images, set and compute pipelines are released once, the new ones bind,
   and no pipeline of the old pack binds the new pack's set. Test: Task 6 and Task 7 reload checks.
3. **OpenGL with a pack that has `image.` lines**: the pack loads exactly as before, a warning says the images are
   ignored, and `shadowcomp` is not run. Test: Task 1 loader test and the Task 9 OpenGL check.
4. **Sodium installed**: Sodium's terrain is what the shadow pass draws, so it must write voxels too, with
   `at_midBlock` from Sodium's vertex. Expected: same voxel picture as without Sodium. Test: Task 3 unit test and
   the Task 6 / Task 9 Sodium checks.
5. **Images too large or a format the device cannot store**: Expected: no crash; the pack runs without custom
   images and chat names the image, its size and the reason. Test: Task 6 unit test of the size check and the
   Task 9 check at `COLORED_LIGHTING=1024`.

---

## File map

Core (`core/src/main/java/dev/afterglow/core/`):
- Create `ImageFormat.java`: the image formats packs may name, their GLSL qualifier, component kind and size.
- Create `ImageDirectives.java`: `image.NAME` lines parsed; set-1 bindings by name; `bufferObject.` presence.
- Create `IrisFeatures.java`: `iris.features.required/optional` parsed; the feature macro names.
- Create `MidBlock.java`: the block cell a quad belongs to (used by the Sodium vertex; mirrors the GLSL).
- Create `ComputeDispatch.java`: `workGroups` / `workGroupsRender` / local size of a compute program.
- Modify `ShaderPack.java`: fields `images`, `computePrograms`; record `ComputeSource`.
- Modify `ShaderPackLoader.java`: read features, images and `shadowcomp*.csh`; `.csh` gets option transforms.
- Modify `GlslRewriter.java`: `Stage.COMPUTE`; set-1 declarations; `at_midBlock` supplied; compute mode.
- Modify `VertexLayout.java`: `afterglow_quadMidBlock()` in `QUAD_FETCH` and `SODIUM_QUADS`; `afterglow_sodiumLocal()`.
- Modify `PackCompiler.java`: thread image bindings; compile compute programs; new `CompiledPack` fields.
- Modify `ShadercValidator.java`: compute stage.

Core tests (`core/src/test/java/dev/afterglow/core/`): `ImageDirectivesTest`, `IrisFeaturesTest`,
`ImageLoadTest`, `ImageRewriteTest`, `MidBlockTest`, `MidBlockRewriteTest`, `ComputeDispatchTest`,
`ComputeCompileTest`, `RealPackCompile` (opt-in), and `PackSurvey` (constructor update).

Mod (`src/main/java/dev/afterglow/mod/`):
- Create `vulkan/VulkanExtras.java`: the Vulkan device, its feature check, the frame's command buffer, deferred
  destruction, the game's barrier.
- Create `vulkan/PackSetUser.java`: interface the pipeline mixin adds to `VulkanRenderPipeline`.
- Create `vulkan/PackImages.java`: images, views, samplers, set-1 layout, pool and set, clears, size checks.
- Create `vulkan/ComputePrograms.java`: SPIR-V, compute pipelines, dispatch.
- Create mixins in `mixin/`: `VulkanFeatureSetsMixin`, `FrontendGpuDeviceAccessor`, `VulkanCommandEncoderAccessor`,
  `VulkanDeviceAccessor`, `PipelineBuilderMixin`, `VulkanRenderPipelineMixin`, `VulkanRenderPassMixin`; list them
  in `src/main/resources/afterglow.mixins.json`.
- Modify `StandardMacros.java`: `build(config, boolean customImages)`.
- Modify `PassRunner.java`: own `PackImages` and `ComputePrograms`; clear, dispatch, resize, close.
- Modify `PackManager.java`: load with custom images, and again without when they fail.
- Modify `sodium/SodiumVertex.java`: the block cell in the free half of `a_AfterglowBlock`.

Test pack: `testpacks/afterglow-voxel-test/shaders/` (`shaders.properties`, `shadow.vsh`, `shadow.fsh`,
`shadowcomp.csh`, `final.fsh`).

Docs: `README.md`.

---

### Task 1: Image directives and Iris features in core

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/ImageFormat.java`
- Create: `core/src/main/java/dev/afterglow/core/ImageDirectives.java`
- Create: `core/src/main/java/dev/afterglow/core/IrisFeatures.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPackLoader.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackSurvey.java:266-269`
- Test: `core/src/test/java/dev/afterglow/core/ImageDirectivesTest.java`, `IrisFeaturesTest.java`, `ImageLoadTest.java`

**Interfaces:**
- Produces: `ImageFormat` (enum, `glsl()`, `kind()`, `bytes()`, `static Optional<ImageFormat> byName(String)`),
  `ImageFormat.Kind {FLOAT, INT, UINT}`;
  `ImageDirectives(List<Image> images, boolean storageBuffers)` with `NONE`,
  `static ImageDirectives parse(String properties) throws PackException`,
  `Map<String, Binding> bindings()`, record `Image(String name, String sampler, ImageFormat format, boolean clear,
  boolean relative, int dimensions, int width, int height, int depth, float scaleX, float scaleY)` with
  `int[] size(int screenWidth, int screenHeight)` and `int index` = position in the list, record
  `Binding(int binding, boolean storage, String layout)`; constant `ImageDirectives.SET = 1`;
  `IrisFeatures(List<String> required, List<String> optional)` with `parse(String)`, `missing(Set<String> macroNames)`,
  constants `PREFIX = "IRIS_FEATURE_"`, `CUSTOM_IMAGES = "IRIS_FEATURE_CUSTOM_IMAGES"`;
  `ShaderPack.images()` (an `ImageDirectives`).

- [ ] **Step 1: Write the failing tests**

`ImageDirectivesTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class ImageDirectivesTest {
    @Test
    void complementarysThreeImages() throws Exception {
        ImageDirectives d = ImageDirectives.parse("""
            shadow.culling = reversed
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 192 96 192
            image.floodfill_img = floodfill_sampler rgba rgba16f half_float false false 192 96 192
            image.puddle_img = none red_integer R8UI unsigned_int true false 128 128
            """);
        assertEquals(3, d.images().size());
        ImageDirectives.Image voxel = d.images().get(0);
        assertEquals("voxel_img", voxel.name());
        assertEquals("voxel_sampler", voxel.sampler());
        assertEquals(ImageFormat.R16UI, voxel.format());
        assertTrue(voxel.clear());
        assertFalse(voxel.relative());
        assertEquals(3, voxel.dimensions());
        assertArrayEquals(new int[] {192, 96, 192}, voxel.size(1920, 1080));
        assertFalse(d.images().get(1).clear());
        ImageDirectives.Image puddle = d.images().get(2);
        assertNull(puddle.sampler());
        assertEquals(2, puddle.dimensions());
        assertArrayEquals(new int[] {128, 128, 1}, puddle.size(1920, 1080));
        assertFalse(d.storageBuffers());
    }

    @Test
    void bindingsAreTwoPerImageInSetOne() throws Exception {
        ImageDirectives d = ImageDirectives.parse("""
            image.a = a_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.b = none rgba rgba8 unsigned_byte false false 4 4
            image.c = c_sampler rgba rgba16f half_float false false 8 8 8
            """);
        var b = d.bindings();
        assertEquals(new ImageDirectives.Binding(0, true, "layout(set = 1, binding = 0, r16ui)"), b.get("a"));
        assertEquals(new ImageDirectives.Binding(1, false, "layout(set = 1, binding = 1)"), b.get("a_sampler"));
        assertEquals(new ImageDirectives.Binding(2, true, "layout(set = 1, binding = 2, rgba8)"), b.get("b"));
        assertFalse(b.containsKey("none"));
        assertEquals(new ImageDirectives.Binding(4, true, "layout(set = 1, binding = 4, rgba16f)"), b.get("c"));
        assertEquals(new ImageDirectives.Binding(5, false, "layout(set = 1, binding = 5)"), b.get("c_sampler"));
    }

    @Test
    void relativeImagesFollowTheScreen() throws Exception {
        ImageDirectives.Image half = ImageDirectives.parse(
            "image.half = half_sampler rgba rgba16f half_float false true 0.5 0.5\n").images().get(0);
        assertTrue(half.relative());
        assertEquals(2, half.dimensions());
        assertArrayEquals(new int[] {960, 540, 1}, half.size(1920, 1080));
        assertArrayEquals(new int[] {1, 1, 1}, half.size(1, 1));
    }

    @Test
    void genericRgbaIsRgba8() throws Exception {
        assertEquals(ImageFormat.RGBA8, ImageDirectives.parse(
            "image.p = p_sampler RGBA RGBA unsigned_byte false false 64 64\n").images().get(0).format());
    }

    @Test
    void storageBuffersAreNoted() throws Exception {
        assertTrue(ImageDirectives.parse("bufferObject.0 = 5376\n").storageBuffers());
    }

    @Test
    void badLinesFailWithTheirLine() {
        for (String line : List.of(
                "image.a = s rgb rgb8 unsigned_byte false false 4 4",
                "image.a = s rgba nonsense float false false 4 4",
                "image.a = s rgba rgba8 unsigned_byte false false 4",
                "image.a = s rgba rgba8 unsigned_byte maybe false 4 4",
                "image.a = s rgba rgba8 unsigned_byte false true 0.5",
                "image.a = s rgba rgba8 unsigned_byte false false 0 4")) {
            PackException e = assertThrows(PackException.class, () -> ImageDirectives.parse("\n" + line + "\n"), line);
            assertTrue(e.getMessage().contains("shaders.properties:2"), e.getMessage());
        }
    }

    @Test
    void aNameUsedTwiceFails() {
        assertThrows(PackException.class, () -> ImageDirectives.parse("""
            image.a = s rgba rgba8 unsigned_byte false false 4 4
            image.b = s rgba rgba8 unsigned_byte false false 4 4
            """));
    }

    @Test
    void bytesOfEveryFormat() {
        assertEquals(2, ImageFormat.R16UI.bytes());
        assertEquals(8, ImageFormat.RGBA16F.bytes());
        assertEquals(4, ImageFormat.R11F_G11F_B10F.bytes());
        assertEquals(16, ImageFormat.RGBA32UI.bytes());
        assertEquals(ImageFormat.Kind.UINT, ImageFormat.R8UI.kind());
        assertEquals(ImageFormat.Kind.INT, ImageFormat.RG16I.kind());
        assertEquals(ImageFormat.Kind.FLOAT, ImageFormat.RGBA8_SNORM.kind());
        assertEquals("rgb10_a2ui", ImageFormat.RGB10_A2UI.glsl());
    }
}
```

`IrisFeaturesTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class IrisFeaturesTest {
    @Test
    void bothLists() {
        IrisFeatures f = IrisFeatures.parse("""
            iris.features.optional = CUSTOM_IMAGES SSBO  BLOCK_EMISSION_ATTRIBUTE
            iris.features.required=compute_shaders
            """);
        assertEquals(List.of("CUSTOM_IMAGES", "SSBO", "BLOCK_EMISSION_ATTRIBUTE"), f.optional());
        assertEquals(List.of("COMPUTE_SHADERS"), f.required());
    }

    @Test
    void missingRequiredFeatures() {
        IrisFeatures f = IrisFeatures.parse("iris.features.required = CUSTOM_IMAGES SSBO\n");
        assertEquals(List.of("SSBO"), f.missing(Set.of("IRIS_FEATURE_CUSTOM_IMAGES", "MC_VERSION")));
        assertEquals(List.of("CUSTOM_IMAGES", "SSBO"), f.missing(Set.of()));
        assertEquals(List.of(), IrisFeatures.parse("").missing(Set.of()));
    }
}
```

`ImageLoadTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ImageLoadTest {
    static void write(Path root, String path, String text) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static Path pack(Path root) throws Exception {
        write(root, "shaders/final.fsh", "uniform sampler2D colortex0;\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(0.5)); }\n");
        write(root, "shaders/shaders.properties", """
            iris.features.optional = CUSTOM_IMAGES
            #ifdef IRIS_FEATURE_CUSTOM_IMAGES
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            #endif
            image.always = none rgba rgba8 unsigned_byte false false 4 4
            """);
        return root;
    }

    static ShaderPack load(Path root, Map<String, String> macros) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return ShaderPackLoader.load("p", files, new LoadContext("minecraft:overworld", Map.of(), macros));
        }
    }

    @Test
    void imagesAreReadWhenTheFeatureIsThere(@TempDir Path tmp) throws Exception {
        ShaderPack p = load(pack(tmp), Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertEquals(2, p.images().images().size());
        assertEquals("voxel_img", p.images().images().get(0).name());
    }

    @Test
    void withoutTheFeatureImagesAreIgnoredWithAWarning(@TempDir Path tmp) throws Exception {
        ShaderPack p = load(pack(tmp), Map.of());
        assertTrue(p.images().images().isEmpty());
        assertTrue(p.warnings().stream().anyMatch(w -> w.contains("image.always") && w.contains("Vulkan")), p.warnings().toString());
    }

    @Test
    void aMissingRequiredFeatureFailsTheLoad(@TempDir Path tmp) throws Exception {
        pack(tmp);
        write(tmp, "shaders/shaders.properties", "iris.features.required = SSBO\n");
        PackException e = assertThrows(PackException.class, () -> load(tmp, Map.of()));
        assertTrue(e.getMessage().contains("SSBO"), e.getMessage());
    }
}
```

- [ ] **Step 2: Run the tests to see them fail**

Run: `./gradlew :core:test --tests '*ImageDirectivesTest*' --tests '*IrisFeaturesTest*' --tests '*ImageLoadTest*'`
Expected: compilation fails (`ImageDirectives`, `ImageFormat`, `IrisFeatures` do not exist).

- [ ] **Step 3: Write `ImageFormat`**

```java
package dev.afterglow.core;

import java.util.Locale;
import java.util.Optional;

/**
 * The formats a pack may give an image (`image.NAME = ... <internalFormat> ...`), named as OpenGL and Iris name
 * them. Three-component formats are missing on purpose: neither GLSL image formats nor Vulkan storage images have
 * them. glsl() is the format qualifier of an image declaration.
 */
public enum ImageFormat {
    R8(Kind.FLOAT, 1), R8_SNORM(Kind.FLOAT, 1), R8I(Kind.INT, 1), R8UI(Kind.UINT, 1),
    RG8(Kind.FLOAT, 2), RG8_SNORM(Kind.FLOAT, 2), RG8I(Kind.INT, 2), RG8UI(Kind.UINT, 2),
    RGBA8(Kind.FLOAT, 4), RGBA8_SNORM(Kind.FLOAT, 4), RGBA8I(Kind.INT, 4), RGBA8UI(Kind.UINT, 4),
    RGB10_A2(Kind.FLOAT, 4), RGB10_A2UI(Kind.UINT, 4),
    R16(Kind.FLOAT, 2), R16_SNORM(Kind.FLOAT, 2), R16I(Kind.INT, 2), R16UI(Kind.UINT, 2), R16F(Kind.FLOAT, 2),
    RG16(Kind.FLOAT, 4), RG16_SNORM(Kind.FLOAT, 4), RG16I(Kind.INT, 4), RG16UI(Kind.UINT, 4), RG16F(Kind.FLOAT, 4),
    RGBA16(Kind.FLOAT, 8), RGBA16_SNORM(Kind.FLOAT, 8), RGBA16I(Kind.INT, 8), RGBA16UI(Kind.UINT, 8), RGBA16F(Kind.FLOAT, 8),
    R32I(Kind.INT, 4), R32UI(Kind.UINT, 4), R32F(Kind.FLOAT, 4),
    RG32I(Kind.INT, 8), RG32UI(Kind.UINT, 8), RG32F(Kind.FLOAT, 8),
    RGBA32I(Kind.INT, 16), RGBA32UI(Kind.UINT, 16), RGBA32F(Kind.FLOAT, 16),
    R11F_G11F_B10F(Kind.FLOAT, 4);

    /** What a texel reads as in a shader: a float, signed or unsigned integer image or sampler. */
    public enum Kind { FLOAT, INT, UINT }

    private final Kind kind;
    private final int bytes;

    ImageFormat(Kind kind, int bytes) {
        this.kind = kind;
        this.bytes = bytes;
    }

    public Kind kind() {
        return kind;
    }

    /** Bytes in one texel. */
    public int bytes() {
        return bytes;
    }

    public String glsl() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The format a pack names, in any case; the bare `rgba` of older packs is RGBA8, as in OpenGL. */
    public static Optional<ImageFormat> byName(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        if (upper.equals("RGBA")) {
            return Optional.of(RGBA8);
        }
        for (ImageFormat format : values()) {
            if (format.name().equals(upper)) {
                return Optional.of(format);
            }
        }
        return Optional.empty();
    }
}
```

- [ ] **Step 4: Write `ImageDirectives`**

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pack's own images, from `image.NAME = <sampler> <pixelFormat> <internalFormat> <pixelType> <clear> <relative>
 * <sizes>` lines of shaders.properties, in Iris's form. A relative image is two scale factors of the screen; any
 * other is two sizes (2D) or three (3D). The sampler name is `none` for an image read only as an image.
 * storageBuffers is true when the pack also asks for `bufferObject.N`, which Afterglow does not provide.
 */
public record ImageDirectives(List<Image> images, boolean storageBuffers) {
    public static final ImageDirectives NONE = new ImageDirectives(List.of(), false);
    /** The descriptor set the images are bound in, in every program and in compute programs. */
    public static final int SET = 1;

    /** sampler is null when the pack named none. depth is 1 for a 2D image. index is the image's place in the list. */
    public record Image(int index, String name, String sampler, ImageFormat format, boolean clear, boolean relative,
                        int dimensions, int width, int height, int depth, float scaleX, float scaleY) {
        /** Width, height and depth for a screen of this size. A relative image is at least one texel each way. */
        public int[] size(int screenWidth, int screenHeight) {
            if (!relative) {
                return new int[] {width, height, depth};
            }
            return new int[] {Math.max(1, (int) Math.ceil(screenWidth * scaleX)),
                Math.max(1, (int) Math.ceil(screenHeight * scaleY)), 1};
        }

        public long bytes(int screenWidth, int screenHeight) {
            int[] s = size(screenWidth, screenHeight);
            return (long) s[0] * s[1] * s[2] * format.bytes();
        }
    }

    /** Where a name is bound in set 1: storage is true for the image itself, false for its sampler. */
    public record Binding(int binding, boolean storage, String layout) {}

    private static final Pattern IMAGE = Pattern.compile("^image\\.([A-Za-z_]\\w*)\\s*=\\s*(.*)$");
    private static final Pattern BUFFER = Pattern.compile("^bufferObject\\.\\d+\\s*=.*$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static ImageDirectives parse(String properties) throws PackException {
        List<Image> images = new ArrayList<>();
        Set<String> names = new HashSet<>();
        boolean buffers = false;
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            if (BUFFER.matcher(line).matches()) {
                buffers = true;
                continue;
            }
            Matcher m = IMAGE.matcher(line);
            if (!m.matches()) {
                continue;
            }
            Image image = parseImage(images.size(), m.group(1), m.group(2).strip().split("\\s+"), i + 1);
            if (!names.add(image.name()) || (image.sampler() != null && !names.add(image.sampler()))) {
                throw fail(i + 1, "image." + image.name() + " uses a name another image already has");
            }
            images.add(image);
        }
        return new ImageDirectives(List.copyOf(images), buffers);
    }

    private static Image parseImage(int index, String name, String[] t, int line) throws PackException {
        if (t.length < 8) {
            throw fail(line, "image." + name + " needs a sampler, two formats, a pixel type, clear, relative and its size");
        }
        String sampler = t[0].equals("none") ? null : t[0];
        ImageFormat format = ImageFormat.byName(t[2]).orElseThrow(() -> fail(line, "image." + name + " has the format "
            + t[2] + ", which an image cannot have (three-component formats have no image form)"));
        boolean clear = bool(t[4], line, name);
        boolean relative = bool(t[5], line, name);
        int sizes = t.length - 6;
        try {
            if (relative) {
                if (sizes != 2) {
                    throw fail(line, "relative image." + name + " needs two scale factors");
                }
                float sx = Float.parseFloat(t[6]);
                float sy = Float.parseFloat(t[7]);
                if (!(sx > 0) || !(sy > 0)) {
                    throw fail(line, "image." + name + " has a scale that is not above zero");
                }
                return new Image(index, name, sampler, format, clear, true, 2, 0, 0, 1, sx, sy);
            }
            if (sizes != 2 && sizes != 3) {
                throw fail(line, "image." + name + " needs two sizes (2D) or three (3D); 1D images are not supported");
            }
            int w = Integer.parseInt(t[6]);
            int h = Integer.parseInt(t[7]);
            int d = sizes == 3 ? Integer.parseInt(t[8]) : 1;
            if (w <= 0 || h <= 0 || d <= 0) {
                throw fail(line, "image." + name + " has a size that is not above zero");
            }
            return new Image(index, name, sampler, format, clear, false, sizes, w, h, d, 0f, 0f);
        } catch (NumberFormatException e) {
            throw fail(line, "image." + name + " has a size that is not a number");
        }
    }

    private static boolean bool(String value, int line, String name) throws PackException {
        return switch (value) {
            case "true" -> true;
            case "false" -> false;
            default -> throw fail(line, "image." + name + ": '" + value + "' is not true or false");
        };
    }

    private static PackException fail(int line, String message) {
        return new PackException(message, "shaders/shaders.properties", line);
    }

    /** Every image and image sampler by name, with its binding in set 1 and the layout qualifier that declares it. */
    public Map<String, Binding> bindings() {
        Map<String, Binding> bindings = new LinkedHashMap<>();
        for (Image image : images) {
            int storage = 2 * image.index();
            bindings.put(image.name(), new Binding(storage, true,
                "layout(set = " + SET + ", binding = " + storage + ", " + image.format().glsl() + ")"));
            if (image.sampler() != null) {
                bindings.put(image.sampler(), new Binding(storage + 1, false,
                    "layout(set = " + SET + ", binding = " + (storage + 1) + ")"));
            }
        }
        return bindings;
    }
}
```

Check `PackException`'s message format before relying on `"shaders.properties:2"`: run
`grep -n "super(" core/src/main/java/dev/afterglow/core/PackException.java`. If its message is `file:line: text`,
the test holds; if it formats differently, change the test's expected substring to match that format.

- [ ] **Step 5: Write `IrisFeatures`**

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Iris features a pack asks for in shaders.properties. Each feature Afterglow has is a macro,
 * IRIS_FEATURE_<NAME>, among the standard macros: packs test it in their sources and in shaders.properties.
 */
public record IrisFeatures(List<String> required, List<String> optional) {
    public static final String PREFIX = "IRIS_FEATURE_";
    public static final String CUSTOM_IMAGES = PREFIX + "CUSTOM_IMAGES";

    private static final Pattern LINE = Pattern.compile("^iris\\.features\\.(required|optional)\\s*=\\s*(.*)$");

    public static IrisFeatures parse(String properties) {
        List<String> required = new ArrayList<>();
        List<String> optional = new ArrayList<>();
        for (String line : properties.replace("\r\n", "\n").split("\n")) {
            Matcher m = LINE.matcher(line.strip());
            if (!m.matches()) {
                continue;
            }
            for (String name : m.group(2).strip().split("\\s+")) {
                if (!name.isEmpty()) {
                    (m.group(1).equals("required") ? required : optional).add(name.toUpperCase(Locale.ROOT));
                }
            }
        }
        return new IrisFeatures(List.copyOf(required), List.copyOf(optional));
    }

    /** The required features with no macro among these. */
    public List<String> missing(Set<String> macroNames) {
        return required.stream().filter(f -> !macroNames.contains(PREFIX + f)).toList();
    }
}
```

- [ ] **Step 6: Add `images` to `ShaderPack` and read it in the loader**

In `ShaderPack.java`, add a last component `ImageDirectives images` to the record header and to the javadoc
("images are the pack's image.NAME lines; empty unless the standard macros have IRIS_FEATURE_CUSTOM_IMAGES").

In `ShaderPackLoader.load`:

1. Change the transform line so compute sources get option values too:

```java
        files.setTransform((path, text) -> path.endsWith(".glsl") || path.endsWith(".vsh") || path.endsWith(".fsh")
            || path.endsWith(".csh") ? options.apply(text, accepted) : text);
```

2. Right after `CustomUniforms customUniforms = ...` and its warnings, add:

```java
        IrisFeatures features = IrisFeatures.parse(processedProperties);
        List<String> missing = features.missing(context.macros().keySet());
        if (!missing.isEmpty()) {
            throw new PackException("the pack requires Iris features Afterglow does not have here: "
                + String.join(", ", missing), "shaders/shaders.properties", 0);
        }
        boolean customImages = context.macros().containsKey(IrisFeatures.CUSTOM_IMAGES);
        ImageDirectives images = ImageDirectives.NONE;
        if (customImages) {
            images = ImageDirectives.parse(processedProperties);
        } else {
            for (ImageDirectives.Image image : ImageDirectives.parse(processedProperties).images()) {
                warnings.add("image." + image.name() + " is ignored: the pack's own images need the Vulkan renderer "
                    + "on a graphics card that can write them from shaders");
            }
        }
```

3. Pass `images` as the last argument of `new ShaderPack(...)`.

In `PackSurvey.java` line 269, add `ImageDirectives.NONE` as the last argument of `new ShaderPack(...)`.

- [ ] **Step 7: Run the tests**

Run: `./gradlew :core:test`
Expected: all tests pass, the three new classes included.

- [ ] **Step 8: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/ImageFormat.java core/src/main/java/dev/afterglow/core/ImageDirectives.java \
  core/src/main/java/dev/afterglow/core/IrisFeatures.java core/src/main/java/dev/afterglow/core/ShaderPack.java \
  core/src/main/java/dev/afterglow/core/ShaderPackLoader.java core/src/test/java/dev/afterglow/core/PackSurvey.java \
  core/src/test/java/dev/afterglow/core/ImageDirectivesTest.java core/src/test/java/dev/afterglow/core/IrisFeaturesTest.java \
  core/src/test/java/dev/afterglow/core/ImageLoadTest.java
git commit -m "Read a pack's images and the Iris features it asks for"
```
(with the two attribution lines appended to the message)

---

### Task 2: Image declarations in descriptor set 1

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/GlslRewriter.java`
- Modify: `core/src/main/java/dev/afterglow/core/PackCompiler.java`
- Test: `core/src/test/java/dev/afterglow/core/ImageRewriteTest.java`

**Interfaces:**
- Consumes: `ImageDirectives.Binding`, `ShaderPack.images().bindings()` (Task 1).
- Produces: `GlslRewriter.rewrite(String, Stage, int, Varyings, Map<String,Integer> customSlots,
  Map<String, ImageDirectives.Binding> images)` and `GlslRewriter.rewriteGbuffer(String, Stage, VertexLayout,
  int[], Varyings, Map<String,Integer>, Map<String, ImageDirectives.Binding>)`. Existing overloads keep working
  and pass `Map.of()`. A source that declares a used pack image or image sampler is emitted with `#version` at
  least 430 and a `layout(set = 1, ...)` declaration; those names are not in `Result.samplers()`.

- [ ] **Step 1: Write the failing test**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ImageRewriteTest {
    static ShadercValidator validator;
    static Map<String, ImageDirectives.Binding> images;

    @BeforeAll
    static void open() throws Exception {
        validator = new ShadercValidator();
        images = ImageDirectives.parse("""
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.light_img = light_sampler rgba rgba16f half_float false false 8 8 8
            """).bindings();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static final String SHADOW_VERTEX = """
        #version 120
        #extension GL_ARB_shader_image_load_store : enable
        writeonly uniform uimage3D voxel_img;
        void main() {
            gl_Position = ftransform();
            imageStore(voxel_img, ivec3(1, 2, 3), uvec4(7u, 0u, 0u, 0u));
        }
        """;

    @Test
    void aStoredImageIsDeclaredInSetOneWithItsFormat() throws Exception {
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(SHADOW_VERTEX, Stage.VERTEX, VertexLayout.shadow(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of(), images);
        assertTrue(r.source().startsWith("#version 430\n"), r.source());
        assertTrue(r.source().contains("writeonly layout(set = 1, binding = 0, r16ui) uniform uimage3D voxel_img;"), r.source());
        assertFalse(r.source().contains("GL_ARB_shader_image_load_store"), r.source());
        assertFalse(r.samplers().contains("voxel_img"));
        String full = IncludeExpander.expand(PackCompiler.withDefines(r.source(), "#define MULTIDRAW_TERRAIN\n"), VanillaStandIns.INCLUDES);
        assertEquals(java.util.Optional.empty(), validator.validate(full, Stage.VERTEX, "shadow"));
    }

    @Test
    void aSampledImageIsDeclaredInSetOneAndIsNotAGameSampler() throws Exception {
        String fragment = """
            #version 120
            uniform usampler3D voxel_sampler;
            uniform sampler3D light_sampler;
            uniform sampler2D colortex0;
            varying vec2 texcoord;
            void main() {
                uint v = texelFetch(voxel_sampler, ivec3(0), 0).r;
                gl_FragColor = texture2D(colortex0, texcoord) + texture(light_sampler, vec3(0.5)) * float(v);
            }
            """;
        GlslRewriter.Result r = GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), images);
        assertTrue(r.source().contains("layout(set = 1, binding = 1) uniform usampler3D voxel_sampler;"), r.source());
        assertTrue(r.source().contains("layout(set = 1, binding = 3) uniform sampler3D light_sampler;"), r.source());
        assertEquals(java.util.List.of("colortex0"), r.samplers());
        assertEquals(java.util.Optional.empty(), validator.validate(r.source(), Stage.FRAGMENT, "composite"));
    }

    @Test
    void anUnusedImageIsDropped() throws Exception {
        String fragment = "#version 120\nuniform usampler3D voxel_sampler;\nvoid main() { gl_FragColor = vec4(1.0); }\n";
        GlslRewriter.Result r = GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), images);
        assertFalse(r.source().contains("voxel_sampler;"), r.source());
        assertTrue(r.source().startsWith("#version 330\n"), r.source());
    }

    @Test
    void anImageThePackDidNotDeclareIsStillRefused() {
        String fragment = "#version 120\nuniform usampler3D other;\nvoid main() { gl_FragColor = vec4(texelFetch(other, ivec3(0), 0)); }\n";
        PackException e = assertThrows(PackException.class,
            () -> GlslRewriter.rewrite(fragment, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS, Map.of(), images));
        assertTrue(e.getMessage().contains("usampler3D"), e.getMessage());
    }

    @Test
    void theCompilerHandsThePacksImagesToEveryProgram(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        ShadowCompileTest.write(tmp, "shaders/shaders.properties",
            "image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8\n");
        ShadowCompileTest.write(tmp, "shaders/shadow.vsh", SHADOW_VERTEX);
        ShadowCompileTest.write(tmp, "shaders/shadow.fsh", "#version 120\nvoid main() { gl_FragData[0] = vec4(1.0); }\n");
        ShadowCompileTest.write(tmp, "shaders/final.fsh", """
            #version 120
            uniform usampler3D voxel_sampler;
            uniform sampler2D colortex0;
            varying vec2 texcoord;
            void main() { gl_FragColor = texture2D(colortex0, texcoord) * float(texelFetch(voxel_sampler, ivec3(0), 0).r); }
            """);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of(), Map.of(IrisFeatures.CUSTOM_IMAGES, "")));
            PackCompiler.CompiledPack compiled = PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
            assertNull(compiled.shadowError());
            assertTrue(compiled.shadowProgram().vertexSource().contains("layout(set = 1, binding = 0, r16ui)"));
            assertEquals(java.util.List.of("colortex0"), compiled.programs().get(0).samplers());
        }
    }
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `./gradlew :core:test --tests '*ImageRewriteTest*'`
Expected: compilation fails (no `rewriteGbuffer`/`rewrite` overload taking the images map).

- [ ] **Step 3: Thread the images map through `GlslRewriter`**

1. Change the private `rewrite(String source, Stage stage, VertexLayout layout, int[] outputLocations, Varyings
   upstream, Map<String, Integer> customSlots)` to take a last parameter
   `Map<String, ImageDirectives.Binding> images`.
2. Add the two public overloads, and make the existing public overloads delegate with `Map.of()`:

```java
    /** As above for a pack with images: their declarations go to set 1 (see ImageDirectives). */
    public static Result rewrite(String source, Stage stage, int drawBufferCount, Varyings upstream,
                                 Map<String, Integer> customSlots, Map<String, ImageDirectives.Binding> images)
            throws PackException {
        int[] locations = new int[drawBufferCount];
        for (int i = 0; i < drawBufferCount; i++) {
            locations[i] = i;
        }
        return rewrite(source, stage, null, locations, upstream, customSlots, images);
    }

    public static Result rewriteGbuffer(String source, Stage stage, VertexLayout layout, int[] outputLocations,
                                        Varyings upstream, Map<String, Integer> customSlots,
                                        Map<String, ImageDirectives.Binding> images) throws PackException {
        return rewrite(source, stage, layout, outputLocations, upstream, customSlots, images);
    }
```

   The existing `rewrite(source, stage, drawBufferCount, upstream, customSlots)` becomes
   `return rewrite(source, stage, drawBufferCount, upstream, customSlots, Map.of());` and the existing
   `rewriteGbuffer(..., customSlots)` becomes `return rewrite(source, stage, layout, outputLocations, upstream, customSlots, Map.of());`.
3. In step 1 of the private `rewrite`, keep collecting extensions but never emit
   `GL_ARB_shader_image_load_store`: in the header loop of step 4, change the condition to

```java
            if (!extension.contains("GL_ARB_separate_shader_objects") && !extension.contains("GL_ARB_shader_image_load_store")) {
```

4. In step 3, declare `boolean[] packImages = {false};` before the loop, and pass `images` and `packImages` to
   `rewriteUniform`. After the loop add:

```java
        if (packImages[0]) {
            // Image types and qualifiers in any order are core from 4.20 on.
            version = Math.max(version, 430);
        }
```

5. In `rewriteUniform`, add the parameters `Map<String, ImageDirectives.Binding> images, boolean[] packImages`
   and, as the first thing inside `if (OPAQUE_TYPE.matcher(type).matches()) {`, insert:

```java
            if (names.stream().anyMatch(images::containsKey)) {
                StringBuilder sb = new StringBuilder();
                for (String name : names) {
                    ImageDirectives.Binding binding = images.get(name);
                    if (binding == null) {
                        throw new PackException("sampler type " + type + " is not supported yet (" + name + ")", null, 0);
                    }
                    if (uses.getOrDefault(name, 0) >= 2) {
                        sb.append(binding.layout()).append(" uniform ").append(type).append(' ').append(name).append("; ");
                        packImages[0] = true;
                    }
                }
                tokens.subList(start, end + 1).clear();
                tokens.add(start, new Token(Kind.SPACE, sb.toString().stripTrailing() + blank(original.toString()).text()));
                return;
            }
```

   For this, move the method's existing block that builds `StringBuilder original` (the loop over
   `tokens[start..end]`) up, so it runs before `if (OPAQUE_TYPE.matcher(type).matches())`; the code after it
   already uses `original` and is unchanged. Memory qualifiers written before `uniform` (`writeonly`, `readonly`, `coherent`,
   `restrict`, `volatile`) stay where they are, before the new layout qualifier: allowed from 4.20 on.

- [ ] **Step 4: Thread `pack.images().bindings()` through `PackCompiler`**

- In `compileShadow`: pass `pack.images().bindings()` as the extra last argument of the three `rewriteGbuffer` calls.
- In `compileKind`: likewise for its three `rewriteGbuffer` calls.
- In `compilePost` / `compilePostProgram` / the private `rewrite` helper: add a parameter
  `Map<String, ImageDirectives.Binding> images` after `customSlots`, pass `pack.images().bindings()` from
  `compile(...)` for both the deferred and composite calls, and call
  `GlslRewriter.rewrite(source.text(), stage, drawBufferCount, upstream, customSlots, images)`.

- [ ] **Step 5: Run the tests**

Run: `./gradlew :core:test`
Expected: all pass, `ImageRewriteTest` included.

- [ ] **Step 6: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/GlslRewriter.java core/src/main/java/dev/afterglow/core/PackCompiler.java \
  core/src/test/java/dev/afterglow/core/ImageRewriteTest.java
git commit -m "Declare a pack's images in a descriptor set of their own"
```

---

### Task 3: `at_midBlock`

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/MidBlock.java`
- Modify: `core/src/main/java/dev/afterglow/core/VertexLayout.java` (`QUAD_FETCH`, `SODIUM_INPUTS`, `SODIUM_QUADS`)
- Modify: `core/src/main/java/dev/afterglow/core/GlslRewriter.java` (`SUPPLIED`)
- Modify: `src/main/java/dev/afterglow/mod/sodium/SodiumVertex.java`
- Test: `core/src/test/java/dev/afterglow/core/MidBlockTest.java`, `MidBlockRewriteTest.java`

**Interfaces:**
- Produces: `MidBlock.cell(float[] x, float[] y, float[] z)` → `int[3]`, the block cell (floor of the quad's centre
  stepped 1/64 inward); `MidBlock.packCell(int[] cell)` → 15 bits, each coordinate `+8` in 5 bits (cells -8..23).
  GLSL `vec4 afterglow_quadMidBlock()` in both quad-fetch preludes. `at_midBlock` (vec3 or vec4) is assigned
  for terrain layouts with the quad fetch.

- [ ] **Step 1: Write the failing tests**

`MidBlockTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class MidBlockTest {
    static int[] cell(float... corners) {
        float[] x = new float[4], y = new float[4], z = new float[4];
        for (int i = 0; i < 4; i++) {
            x[i] = corners[i * 3];
            y[i] = corners[i * 3 + 1];
            z[i] = corners[i * 3 + 2];
        }
        return MidBlock.cell(x, y, z);
    }

    @Test
    void theTopOfAFullBlockIsInThatBlock() {
        // Block (2, 5, 3): its top face at y = 6, wound so the normal points up.
        assertArrayEquals(new int[] {2, 5, 3}, cell(2, 6, 3, 2, 6, 4, 3, 6, 4, 3, 6, 3));
    }

    @Test
    void theNorthFaceOfAFullBlockIsInThatBlock() {
        // Block (0, 0, 0): its face at z = 0, normal towards -z.
        assertArrayEquals(new int[] {0, 0, 0}, cell(1, 0, 0, 0, 0, 0, 0, 1, 0, 1, 1, 0));
    }

    @Test
    void aSlabTopIsInsideItsBlock() {
        assertArrayEquals(new int[] {4, 1, 4}, cell(4, 1.5f, 4, 4, 1.5f, 5, 5, 1.5f, 5, 5, 1.5f, 4));
    }

    @Test
    void aPlantsCrossedQuadIsInItsBlock() {
        // A diagonal quad of a flower in block (7, 2, 9).
        assertArrayEquals(new int[] {7, 2, 9}, cell(7.15f, 2, 9.15f, 7.85f, 2, 9.85f, 7.85f, 3, 9.85f, 7.15f, 3, 9.15f));
    }

    @Test
    void cellsPackIntoFifteenBits() {
        assertEquals(0, MidBlock.packCell(new int[] {-8, -8, -8}));
        assertEquals(31 | (31 << 5) | (31 << 10), MidBlock.packCell(new int[] {23, 23, 23}));
        assertEquals(8 | (9 << 5) | (10 << 10), MidBlock.packCell(new int[] {0, 1, 2}));
        assertEquals(31, MidBlock.packCell(new int[] {40, -8, -8}) & 31, "clamped");
    }
}
```

`MidBlockRewriteTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MidBlockRewriteTest {
    static final String VERTEX = """
        #version 120
        attribute vec3 at_midBlock;
        varying vec3 mid;
        void main() { gl_Position = ftransform(); mid = at_midBlock; }
        """;

    @Test
    void theShadowQuadFetchSuppliesIt() throws Exception {
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(VERTEX, Stage.VERTEX, VertexLayout.shadowQuadFetch(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of());
        assertTrue(r.usesQuadFetch());
        assertTrue(r.source().contains("at_midBlock = vec3(afterglow_quadMidBlock());"), r.source());
        try (ShadercValidator v = new ShadercValidator()) {
            for (String defines : new String[] {"", "#define MULTIDRAW_TERRAIN\n"}) {
                String full = IncludeExpander.expand(PackCompiler.withDefines(r.source(), defines), VanillaStandIns.INCLUDES);
                assertEquals(Optional.empty(), v.validate(full, Stage.VERTEX, "shadow"));
            }
            String sodium = VertexLayout.forSodium(r.source());
            assertTrue(sodium.contains("a_AfterglowBlock.y"), sodium);
            assertEquals(Optional.empty(), v.validate(IncludeExpander.expand(sodium, VanillaStandIns.INCLUDES), Stage.VERTEX, "shadow"));
        }
    }

    @Test
    void withoutTheQuadFetchItIsZero() throws Exception {
        GlslRewriter.Result r = GlslRewriter.rewriteGbuffer(VERTEX, Stage.VERTEX, VertexLayout.shadow(), new int[0],
            GlslRewriter.Varyings.NONE, Map.of());
        assertTrue(r.source().contains("vec3 at_midBlock = vec3(0);"), r.source());
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*MidBlock*'`
Expected: compilation fails (`MidBlock` missing).

- [ ] **Step 3: Write `MidBlock`**

```java
package dev.afterglow.core;

/**
 * The block a terrain quad belongs to, as at_midBlock tells packs: the quad's centre stepped 1/64 of a block
 * inward, against its normal, falls inside the block that made it, whether the face is a full block's, a slab's
 * or a plant's. The vertex shader does the same sum in GLSL (VertexLayout: afterglow_quadMidBlock); this copy is
 * for Sodium's vertex, which carries the cell.
 */
public final class MidBlock {
    private MidBlock() {}

    /** x, y and z hold the quad's four corners in drawing order. */
    public static int[] cell(float[] x, float[] y, float[] z) {
        // The normal from the diagonals, which no single collapsed corner can make zero.
        float ax = x[2] - x[0], ay = y[2] - y[0], az = z[2] - z[0];
        float bx = x[3] - x[1], by = y[3] - y[1], bz = z[3] - z[1];
        float nx = ay * bz - az * by;
        float ny = az * bx - ax * bz;
        float nz = ax * by - ay * bx;
        float length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (length > 0) {
            nx /= length;
            ny /= length;
            nz /= length;
        } else {
            nx = 0;
            ny = 1;
            nz = 0;
        }
        float cx = (x[0] + x[1] + x[2] + x[3]) * 0.25f - nx / 64f;
        float cy = (y[0] + y[1] + y[2] + y[3]) * 0.25f - ny / 64f;
        float cz = (z[0] + z[1] + z[2] + z[3]) * 0.25f - nz / 64f;
        return new int[] {(int) Math.floor(cx), (int) Math.floor(cy), (int) Math.floor(cz)};
    }

    /** A cell of a Sodium section (-8 to 23 each way) in fifteen bits: x, then y, then z, each plus 8 in five bits. */
    public static int packCell(int[] cell) {
        int packed = 0;
        for (int i = 0; i < 3; i++) {
            packed |= Math.max(0, Math.min(31, cell[i] + 8)) << (5 * i);
        }
        return packed;
    }
}
```

Check the winding in the first two tests against `afterglow_quadNormal`'s convention
(`cross(p1 - p0, p2 - p0)` points out of the block): for the top face corners `(2,6,3) (2,6,4) (3,6,4) (3,6,3)`,
`cross((0,0,1), (1,0,1)) = (0*1-1*0, 1*1-0*1, 0*0-0*1) = (0, 1, 0)`: up, as intended. The diagonals give the same
direction, so the step is downward into the block.

- [ ] **Step 4: The GLSL**

In `VertexLayout.QUAD_FETCH`, after `afterglow_quadMidUv()`, add:

```glsl
        vec4 afterglow_quadMidBlock() {
            int f = afterglow_firstCorner();
            vec3 p0 = afterglow_cornerPos(f);
            vec3 p1 = afterglow_cornerPos(f + 1);
            vec3 p2 = afterglow_cornerPos(f + 2);
            vec3 p3 = afterglow_cornerPos(f + 3);
            vec3 n = cross(p2 - p0, p3 - p1);
            float len = length(n);
            n = len > 0.0 ? n / len : vec3(0.0, 1.0, 0.0);
            vec3 block = floor((p0 + p1 + p2 + p3) * 0.25 - n * (1.0 / 64.0)) + 0.5;
            return vec4((block - afterglow_cornerPos(gl_VertexIndex)) * 64.0, 0.0);
        }
```

In `SODIUM_INPUTS`, split the position: replace the body of `afterglow_sodiumPosition()` with a call to a new
function, defined just above it:

```glsl
        vec3 afterglow_sodiumLocal() {
            uvec3 hi = (uvec3(a_Position.x) >> uvec3(0u, 10u, 20u)) & 0x3FFu;
            uvec3 lo = (uvec3(a_Position.y) >> uvec3(0u, 10u, 20u)) & 0x3FFu;
            return vec3((hi << 10u) | lo) * (32.0 / 1048576.0) - 8.0;
        }
        vec3 afterglow_sodiumPosition() {
            vec3 section = vec3((uvec3(a_LightAndData.w) >> uvec3(5u, 0u, 2u)) & uvec3(7u, 3u, 7u)) * 16.0;
            return afterglow_sodiumLocal() + section + u_RegionOffset;
        }
```

In `SODIUM_QUADS`, add:

```glsl
        vec4 afterglow_quadMidBlock() {
            vec3 block = vec3((uvec3(a_AfterglowBlock.y) >> uvec3(0u, 5u, 10u)) & 31u) - 8.0 + 0.5;
            return vec4((block - afterglow_sodiumLocal()) * 64.0, 0.0);
        }
```

In `GlslRewriter.SUPPLIED`, add `"at_midBlock", "afterglow_quadMidBlock()"` (it is then assigned only when the
layout has the quad fetch, like `at_tangent`; otherwise `declareAttributes` gives it zero).

- [ ] **Step 5: Sodium's vertex carries the cell**

In `SodiumVertex.getEncoder()`, after `int block = BLOCK.get()[0] & 0xFFFF;`:

```java
            int cell = MidBlock.packCell(MidBlock.cell(new float[] {a.x, b.x, c.x, d.x},
                new float[] {a.y, b.y, c.y, d.y}, new float[] {a.z, b.z, c.z, d.z}));
```

and write `block | (cell << 16)` instead of `block` at `at + 12`. Import `dev.afterglow.core.MidBlock`. Update the
class comment: "and the pack's ID for its block, with the cell of the block within its section beside it".

- [ ] **Step 6: Run the tests and build**

Run: `./gradlew :core:test && ./gradlew build`
Expected: all tests pass; the build succeeds.

- [ ] **Step 7: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/MidBlock.java core/src/main/java/dev/afterglow/core/VertexLayout.java \
  core/src/main/java/dev/afterglow/core/GlslRewriter.java src/main/java/dev/afterglow/mod/sodium/SodiumVertex.java \
  core/src/test/java/dev/afterglow/core/MidBlockTest.java core/src/test/java/dev/afterglow/core/MidBlockRewriteTest.java
git commit -m "Tell terrain programs where the middle of their block is"
```

---

### Task 4: Compute programs in core

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/ComputeDispatch.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`, `ShaderPackLoader.java`, `GlslRewriter.java`,
  `ShadercValidator.java`, `PackCompiler.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackSurvey.java` (constructor)
- Test: `ComputeDispatchTest.java`, `ComputeCompileTest.java`, `RealPackCompile.java` (opt-in)

**Interfaces:**
- Consumes: `ImageDirectives.bindings()`, `IrisFeatures.CUSTOM_IMAGES` (Task 1), set-1 rewriting (Task 2).
- Produces: `GlslRewriter.Stage.COMPUTE`; `GlslRewriter.rewriteCompute(String, Map<String,Integer>, Map<String,
  ImageDirectives.Binding>)`; `ShaderPack.ComputeSource(String name, ResolvedSource source)` and
  `ShaderPack.computePrograms()`; `ComputeDispatch` with `static ComputeDispatch parse(String) throws PackException`
  and `int[] groups(int screenWidth, int screenHeight)`; `PackCompiler.ComputeProgram(String name, String source,
  ComputeDispatch dispatch, boolean usesUniformBlock)`; `CompiledPack.computePrograms()`, `computeError()`,
  `images()`.

- [ ] **Step 1: Write the failing tests**

`ComputeDispatchTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ComputeDispatchTest {
    @Test
    void fixedGroups() throws Exception {
        ComputeDispatch d = ComputeDispatch.parse("""
            layout (local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
            const ivec3 workGroups = ivec3(24, 12, 24);
            void main() {}
            """);
        assertArrayEquals(new int[] {24, 12, 24}, d.groups(1920, 1080));
    }

    @Test
    void groupsThatFollowTheScreen() throws Exception {
        ComputeDispatch d = ComputeDispatch.parse("""
            layout(local_size_x = 16, local_size_y = 16) in;
            const vec2 workGroupsRender = vec2(0.5, 0.5);
            void main() {}
            """);
        assertArrayEquals(new int[] {60, 34, 1}, d.groups(1920, 1080));
    }

    @Test
    void neitherMeansTheWholeScreen() throws Exception {
        ComputeDispatch d = ComputeDispatch.parse("layout(local_size_x = 8, local_size_y = 4) in;\nvoid main() {}\n");
        assertArrayEquals(new int[] {240, 270, 1}, d.groups(1920, 1080));
    }

    @Test
    void noLocalSizeFails() {
        assertThrows(PackException.class, () -> ComputeDispatch.parse("void main() {}\n"));
    }
}
```

`ComputeCompileTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ComputeCompileTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static final String COMPUTE = """
        #version 430 compatibility
        layout (local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
        const ivec3 workGroups = ivec3(1, 1, 1);
        writeonly uniform uimage3D copy_img;
        uniform usampler3D voxel_sampler;
        uniform vec3 cameraPosition;
        uniform float framemod2;
        shared uint scratch[8];
        void main() {
            ivec3 p = ivec3(gl_GlobalInvocationID);
            scratch[gl_LocalInvocationID.x] = 1u;
            barrier();
            imageStore(copy_img, p, texelFetch(voxel_sampler, p, 0) + uvec4(uint(cameraPosition.x + framemod2)));
        }
        """;

    static Path pack(Path root, boolean withCompute) throws Exception {
        ShadowCompileTest.write(root, "shaders/shaders.properties", """
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
            uniform.float.framemod2 = frameCounter % 2
            """);
        ShadowCompileTest.write(root, "shaders/shadow.vsh", ShadowCompileTest.VERTEX);
        ShadowCompileTest.write(root, "shaders/shadow.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        ShadowCompileTest.write(root, "shaders/final.fsh", ShadowCompileTest.FINAL);
        if (withCompute) {
            ShadowCompileTest.write(root, "shaders/shadowcomp.csh", COMPUTE);
            ShadowCompileTest.write(root, "shaders/shadowcomp2.csh", COMPUTE);
        }
        return root;
    }

    static PackCompiler.CompiledPack compile(Path root, Map<String, String> macros) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            ShaderPack pack = ShaderPackLoader.load("p", files, new LoadContext("minecraft:overworld", Map.of(), macros));
            return PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void shadowcompProgramsCompileInOrder(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack c = compile(pack(tmp, true), Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertNull(c.computeError());
        assertEquals(java.util.List.of("shadowcomp", "shadowcomp2"),
            c.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
        PackCompiler.ComputeProgram p = c.computePrograms().get(0);
        assertTrue(p.source().startsWith("#version 430\n"), p.source());
        assertTrue(p.source().contains("layout(std140, set = 0, binding = 0) uniform AfterglowUniforms"), p.source());
        assertTrue(p.source().contains("layout(set = 1, binding = 2, r16ui) uniform uimage3D copy_img;"), p.source());
        assertTrue(p.usesUniformBlock());
        assertArrayEquals(new int[] {1, 1, 1}, p.dispatch().groups(100, 100));
        assertEquals(2, c.images().images().size());
    }

    @Test
    void withoutTheFeatureComputeIsNotLoaded(@TempDir Path tmp) throws Exception {
        PackCompiler.CompiledPack c = compile(pack(tmp, true), Map.of());
        assertTrue(c.computePrograms().isEmpty());
        assertTrue(c.warnings().stream().anyMatch(w -> w.contains("shadowcomp")), c.warnings().toString());
    }

    @Test
    void aComputeProgramThatSamplesAColourBufferFails(@TempDir Path tmp) throws Exception {
        pack(tmp, false);
        ShadowCompileTest.write(tmp, "shaders/shadowcomp.csh", """
            #version 430
            layout(local_size_x = 1) in;
            uniform sampler2D colortex0;
            writeonly uniform uimage3D copy_img;
            void main() { imageStore(copy_img, ivec3(0), uvec4(texture(colortex0, vec2(0.5)).r)); }
            """);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertTrue(c.computePrograms().isEmpty());
        assertNotNull(c.computeError());
        assertTrue(c.computeError().contains("colortex0"), c.computeError());
    }

    @Test
    void aDisabledShadowcompIsNotLoaded(@TempDir Path tmp) throws Exception {
        pack(tmp, true);
        ShadowCompileTest.write(tmp, "shaders/shaders.properties", """
            image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 8 8 8
            image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 8 8 8
            uniform.float.framemod2 = frameCounter % 2
            program.shadowcomp.enabled = false
            """);
        PackCompiler.CompiledPack c = compile(tmp, Map.of(IrisFeatures.CUSTOM_IMAGES, ""));
        assertEquals(java.util.List.of("shadowcomp2"), c.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
    }
}
```

`RealPackCompile.java` (skipped unless `AFTERGLOW_REAL_PACK` is set; used in Task 9):

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Loads and compiles a real pack with custom images, as the mod would on Vulkan:
 * AFTERGLOW_REAL_PACK=run/shaderpacks/X.zip [AFTERGLOW_REAL_OPTIONS="A=1,B=2"] ./gradlew :core:test --tests '*RealPackCompile*' --rerun
 */
class RealPackCompile {
    @Test
    void compiles() throws Exception {
        String path = System.getenv("AFTERGLOW_REAL_PACK");
        Assumptions.assumeTrue(path != null && !path.isBlank(), "set AFTERGLOW_REAL_PACK");
        Map<String, String> options = new LinkedHashMap<>();
        for (String pair : System.getenv().getOrDefault("AFTERGLOW_REAL_OPTIONS", "").split(",")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                options.put(pair.substring(0, eq).strip(), pair.substring(eq + 1).strip());
            }
        }
        Map<String, String> macros = new LinkedHashMap<>();
        macros.put("MC_VERSION", "260300");
        macros.put("MC_GL_VERSION", "450");
        macros.put("MC_GLSL_VERSION", "450");
        macros.put("MC_OS_WINDOWS", "");
        macros.put("MC_GL_VENDOR_NVIDIA", "");
        macros.putAll(RenderStage.macros());
        macros.put(IrisFeatures.CUSTOM_IMAGES, "");
        Path pack = Path.of(path).isAbsolute() ? Path.of(path) : Path.of("..").resolve(path);
        try (PackFiles files = PackFiles.open(pack); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack loaded = ShaderPackLoader.load("real", files, new LoadContext("minecraft:overworld", options, macros));
            PackCompiler.CompiledPack c = PackCompiler.compile(loaded, validator, VanillaStandIns.INCLUDES);
            System.out.println("images: " + c.images().images().stream().map(ImageDirectives.Image::name).toList());
            System.out.println("compute: " + c.computePrograms().stream().map(PackCompiler.ComputeProgram::name).toList());
            c.warnings().forEach(w -> System.out.println("warning: " + w));
            assertNull(c.gbufferError(), c.gbufferError());
            assertNull(c.shadowError(), c.shadowError());
            assertNull(c.computeError(), c.computeError());
        }
    }
}
```

`PackSurvey.java` gives `PackFiles.open` a zip; check that `PackFiles.open(Path)` accepts a `.zip` (it does for
the survey) — the same call is used here.

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*Compute*'`
Expected: compilation fails.

- [ ] **Step 3: Write `ComputeDispatch`**

```java
package dev.afterglow.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How many work groups a compute program is run with, by Iris's rules: `const ivec3 workGroups` if the program
 * has it; else `const vec2 workGroupsRender`, a fraction of the screen divided by the local size; else the whole
 * screen (workGroupsRender of 1, 1). Read from the preprocessed source, where only live lines remain.
 */
public record ComputeDispatch(int groupsX, int groupsY, int groupsZ, float renderX, float renderY,
                              int localX, int localY) {
    private static final Pattern GROUPS = Pattern.compile(
        "\\bconst\\s+ivec3\\s+workGroups\\s*=\\s*ivec3\\s*\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)\\s*\\)");
    private static final Pattern RENDER = Pattern.compile(
        "\\bconst\\s+vec2\\s+workGroupsRender\\s*=\\s*vec2\\s*\\(\\s*([0-9.]+)\\s*,\\s*([0-9.]+)\\s*\\)");
    private static final Pattern LOCAL = Pattern.compile("layout\\s*\\(([^)]*\\blocal_size_[xyz][^)]*)\\)\\s*in\\s*;");

    public static ComputeDispatch parse(String source) throws PackException {
        Matcher local = LOCAL.matcher(source);
        if (!local.find()) {
            throw new PackException("a compute program needs layout(local_size_x = ...) in;", null, 0);
        }
        int lx = size(local.group(1), "x");
        int ly = size(local.group(1), "y");
        Matcher groups = GROUPS.matcher(source);
        if (groups.find()) {
            return new ComputeDispatch(Integer.parseInt(groups.group(1)), Integer.parseInt(groups.group(2)),
                Integer.parseInt(groups.group(3)), 0f, 0f, lx, ly);
        }
        Matcher render = RENDER.matcher(source);
        if (render.find()) {
            return new ComputeDispatch(0, 0, 0, Float.parseFloat(render.group(1)), Float.parseFloat(render.group(2)), lx, ly);
        }
        return new ComputeDispatch(0, 0, 0, 1f, 1f, lx, ly);
    }

    private static int size(String layout, String axis) {
        Matcher m = Pattern.compile("\\blocal_size_" + axis + "\\s*=\\s*(\\d+)").matcher(layout);
        return m.find() ? Math.max(1, Integer.parseInt(m.group(1))) : 1;
    }

    /** The groups to dispatch for a screen of this size. */
    public int[] groups(int screenWidth, int screenHeight) {
        if (groupsX > 0) {
            return new int[] {groupsX, groupsY, groupsZ};
        }
        int x = (int) Math.ceil(Math.ceil(screenWidth * renderX) / localX);
        int y = (int) Math.ceil(Math.ceil(screenHeight * renderY) / localY);
        return new int[] {Math.max(1, x), Math.max(1, y), 1};
    }
}
```

- [ ] **Step 4: The compute stage in `GlslRewriter` and `ShadercValidator`**

1. `public enum Stage { VERTEX, FRAGMENT, COMPUTE }`.
2. In the private `rewrite`: build `renames` as
   `renames.putAll(stage == Stage.VERTEX ? VERTEX_ONLY : stage == Stage.FRAGMENT ? FRAGMENT_ONLY : Map.of());`
3. Replace `Varyings varyings = locateVaryings(...)` with
   `Varyings varyings = stage == Stage.COMPUTE ? Varyings.NONE : locateVaryings(tokens, stage == Stage.VERTEX ? "out" : "in", upstream);`
4. After step 3 (loose uniforms), add:

```java
        if (stage == Stage.COMPUTE) {
            if (!samplers.isEmpty()) {
                throw new PackException("compute programs can sample only the pack's images yet ("
                    + String.join(", ", samplers) + ")", null, 0);
            }
            version = Math.max(version, 430);
        }
```

5. In step 4 (header): append `SEPARATE_OBJECTS` only when `stage != Stage.COMPUTE`. When `usesBlock`, append
   `stage == Stage.COMPUTE ? UniformLayout.STANDARD.glslBlock().replace("layout(std140)", "layout(std140, set = 0, binding = 0)") : UniformLayout.STANDARD.glslBlock()`.
   Change the `} else {` that starts the fragment header branch to `} else if (stage == Stage.FRAGMENT) {`.
6. Add:

```java
    /** A compute program: its uniforms read from the uniform block (set 0, binding 0), its images from set 1. */
    public static Result rewriteCompute(String source, Map<String, Integer> customSlots,
                                        Map<String, ImageDirectives.Binding> images) throws PackException {
        return rewrite(source, Stage.COMPUTE, null, new int[0], Varyings.NONE, customSlots, images);
    }
```

7. `ShadercValidator.validate`: `int kind = switch (stage) { case VERTEX -> shaderc_glsl_vertex_shader;
   case FRAGMENT -> shaderc_glsl_fragment_shader; case COMPUTE -> shaderc_glsl_compute_shader; };`

- [ ] **Step 5: Load `shadowcomp*.csh`**

In `ShaderPack.java` add the nested `public record ComputeSource(String name, ResolvedSource source) {}` and the
component `List<ComputeSource> computePrograms` before `images`; document it ("the shadowcomp programs, in run
order; empty unless custom images are available"). In `PackSurvey.java`, pass `List.of()` for it.

In `ShaderPackLoader.load`, after the shadow program is read:

```java
        // 3b. Compute programs after the shadow pass. They run only where the pack's images can be bound.
        List<ShaderPack.ComputeSource> compute = new ArrayList<>();
        for (String program : stageNames("shadowcomp", false)) {
            Optional<String> path = locate(files, folder, program + ".csh");
            if (path.isEmpty() || switches.isDisabled(folderOf(path.get(), folder), program)) {
                continue;
            }
            if (!customImages) {
                warnings.add(program + " is not run: compute programs need the Vulkan renderer on a graphics card "
                    + "that can write images from shaders");
                continue;
            }
            usedFolder[0] |= !folder.isEmpty() && path.get().startsWith("shaders/" + folder + "/");
            compute.add(new ShaderPack.ComputeSource(program, read(prefetched, files, path.get(), context, warnings)));
        }
```

and pass `List.copyOf(compute)` to the constructor. (`customImages` is the local from Task 1, step 6; move its
declaration above step 3 if needed.)

- [ ] **Step 6: Compile them in `PackCompiler`**

Add the record and fields:

```java
    /** A compute program, rewritten: its source has the standard macros, and runs with dispatch's group counts. */
    public record ComputeProgram(String name, String source, ComputeDispatch dispatch, boolean usesUniformBlock) {}
```

Add `List<ComputeProgram> computePrograms, String computeError, ImageDirectives images` as the last three
components of `CompiledPack`, documented ("computePrograms run after the shadow pass, in order; computeError is
null unless they were left out, and then says why; images are the pack's images, passed through").

In `compile(...)`, after the shadow program is compiled:

```java
        List<ComputeProgram> compute = List.of();
        String computeError = null;
        try {
            compute = compileCompute(pack, validator, macros, unknown);
        } catch (PackException e) {
            computeError = e.getMessage();
        }
```

pass `compute, computeError, pack.images()` to `new CompiledPack(...)`, and add:

```java
    /** The shadowcomp programs, rewritten and validated in order; the first that fails leaves them all out. */
    private static List<ComputeProgram> compileCompute(ShaderPack pack, Validator validator, String macros,
                                                       Set<String> unknown) throws PackException {
        List<ComputeProgram> programs = new ArrayList<>();
        for (ShaderPack.ComputeSource program : pack.computePrograms()) {
            String file = "shaders/" + program.name() + ".csh";
            GlslRewriter.Result result;
            ComputeDispatch dispatch;
            try {
                result = GlslRewriter.rewriteCompute(program.source().text(), pack.customUniforms().slots(),
                    pack.images().bindings());
                dispatch = ComputeDispatch.parse(program.source().text());
            } catch (PackException e) {
                throw new PackException(e.getMessage(), file, 0);
            }
            String source = withDefines(result.source(), macros);
            check(validator, source, Stage.COMPUTE, program.name(), program.source(), file);
            unknown.addAll(result.unknownUniforms());
            programs.add(new ComputeProgram(program.name(), source, dispatch, result.usesUniformBlock()));
        }
        return List.copyOf(programs);
    }
```

- [ ] **Step 7: Run the tests**

Run: `./gradlew :core:test`
Expected: all pass. If the `samplers` check in step 4 fires for set-1 names, Task 2's `rewriteUniform` branch is
not returning early for them: fix it there.

- [ ] **Step 8: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/ComputeDispatch.java core/src/main/java/dev/afterglow/core/ShaderPack.java \
  core/src/main/java/dev/afterglow/core/ShaderPackLoader.java core/src/main/java/dev/afterglow/core/GlslRewriter.java \
  core/src/main/java/dev/afterglow/core/ShadercValidator.java core/src/main/java/dev/afterglow/core/PackCompiler.java \
  core/src/test/java/dev/afterglow/core/PackSurvey.java core/src/test/java/dev/afterglow/core/ComputeDispatchTest.java \
  core/src/test/java/dev/afterglow/core/ComputeCompileTest.java core/src/test/java/dev/afterglow/core/RealPackCompile.java
git commit -m "Read and compile a pack's shadowcomp compute programs"
```

---

### Task 5: The Vulkan device, its features and the feature macro

**Files:**
- Create: `src/main/java/dev/afterglow/mod/vulkan/VulkanExtras.java`
- Create: `src/main/java/dev/afterglow/mod/mixin/VulkanFeatureSetsMixin.java`, `FrontendGpuDeviceAccessor.java`,
  `VulkanCommandEncoderAccessor.java`, `VulkanDeviceAccessor.java`
- Modify: `src/main/resources/afterglow.mixins.json`, `src/main/java/dev/afterglow/mod/StandardMacros.java`,
  `src/main/java/dev/afterglow/mod/PackManager.java:674` (call site)

**Interfaces:**
- Produces: `VulkanExtras.device()` (`VulkanDevice` or null), `VulkanExtras.supported()`,
  `VulkanExtras.commandBuffer()` (the frame's `VkCommandBuffer`; never call inside a render pass),
  `VulkanExtras.destroyLater(Runnable)`, `VulkanExtras.barrier(VkCommandBuffer)`;
  `StandardMacros.build(AfterglowConfig, boolean customImages)`.

- [ ] **Step 1: Accessors and the feature mixin**

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.api.GpuDeviceBackend;
import com.mojang.renderpearl.frontend.FrontendGpuDevice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(FrontendGpuDevice.class)
public interface FrontendGpuDeviceAccessor {
    @Accessor("backend")
    GpuDeviceBackend afterglow$backend();
}
```

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(VulkanCommandEncoder.class)
public interface VulkanCommandEncoderAccessor {
    /** The frame's command buffer, begun if need be. Throws inside a render pass. */
    @Invoker("commandBuffer")
    VkCommandBuffer afterglow$commandBuffer();
}
```

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(VulkanDevice.class)
public interface VulkanDeviceAccessor {
    @Accessor("enabledFeatures")
    FeatureSet afterglow$enabledFeatures();
}
```

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import dev.afterglow.mod.vulkan.VulkanExtras;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Asks the device for storage writes from vertex and fragment shaders, which a pack's images need; optional. */
@Mixin(VulkanFeatureSets.class)
abstract class VulkanFeatureSetsMixin {
    @Inject(method = "optionalFeatureSets", at = @At("RETURN"))
    private static void afterglow$packImages(CallbackInfoReturnable<Set<FeatureSet>> cir) {
        cir.getReturnValue().add(VulkanExtras.FEATURES);
    }
}
```

Add the four names to the `"client"` list of `afterglow.mixins.json`.

- [ ] **Step 2: `VulkanExtras`**

```java
package dev.afterglow.mod.vulkan;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.init.VulkanFeature;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import dev.afterglow.mod.mixin.FrontendGpuDeviceAccessor;
import dev.afterglow.mod.mixin.VulkanCommandEncoderAccessor;
import dev.afterglow.mod.mixin.VulkanDeviceAccessor;
import java.util.Set;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkCommandBuffer;

/**
 * What Afterglow does on the game's Vulkan device below the game's own graphics API: the pack's images and
 * compute programs. Everything here is null or false on OpenGL.
 */
public final class VulkanExtras {
    /** Storage writes from vertex and fragment shaders, and the image formats beyond the basic ones (r16ui, r8ui). */
    public static final FeatureSet FEATURES = new FeatureSet("Afterglow pack images", Set.of(), Set.of(
        new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "vertexPipelineStoresAndAtomics"),
        new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "fragmentStoresAndAtomics"),
        new VulkanFeature(VulkanFeatureSets.VK10_FEATURES_STRUCT, "shaderStorageImageExtendedFormats")));

    private VulkanExtras() {}

    /** The game's Vulkan device, or null when it runs on OpenGL. */
    public static VulkanDevice device() {
        Object frontend = RenderSystem.getDevice();
        if (!(frontend instanceof FrontendGpuDeviceAccessor accessor)) {
            return null;
        }
        return accessor.afterglow$backend() instanceof VulkanDevice vulkan ? vulkan : null;
    }

    /** True when the device can hold a pack's images: Vulkan, with every feature of FEATURES enabled. */
    public static boolean supported() {
        VulkanDevice device = device();
        return device != null && ((VulkanDeviceAccessor) (Object) device).afterglow$enabledFeatures().contains(FEATURES);
    }

    private static VulkanCommandEncoder encoder() {
        return (VulkanCommandEncoder) ((FrontendCommandEncoder) RenderSystem.getDevice().createCommandEncoder()).backend();
    }

    /** The command buffer the game is recording this frame into. Not inside a render pass. */
    public static VkCommandBuffer commandBuffer() {
        return ((VulkanCommandEncoderAccessor) (Object) encoder()).afterglow$commandBuffer();
    }

    /** Runs destroy once the frames that may still use an object are finished. */
    public static void destroyLater(Runnable destroy) {
        encoder().queueForDestroy(destroy::run);
    }

    /** The barrier the game puts after every render pass: all earlier writes visible to all later commands. */
    public static void barrier(VkCommandBuffer commandBuffer) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VulkanCommandEncoder.memoryBarrier(commandBuffer, stack);
        }
    }
}
```

- [ ] **Step 3: The macro**

In `StandardMacros.build`, add a parameter `boolean customImages` and, before `config.undefines.forEach(...)`:

```java
        if (customImages) {
            macros.put(dev.afterglow.core.IrisFeatures.CUSTOM_IMAGES, "");
        }
```

In `PackManager.reload`, change the call to `StandardMacros.build(config, VulkanExtras.supported())`
(Task 8 replaces this with the retry). Log once, in `PackManager` where the first pack loads, at info level:
`"Vulkan storage writes from shaders: {}; a pack's own images and compute programs are {}"` with
`VulkanExtras.supported()` and `"available"`/`"not available"`.

- [ ] **Step 4: Build and launch on both backends**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL.

Back up `run/config/afterglow.json`, then run `.superpowers/sdd/run4.sh feat-vk vulkan ComplementaryReimagined_r5.9.3.zip 'Loaded pack'`,
read the log in `.superpowers/sdd/spike/` for the new line (expected: `available`), kill the game, then
`.superpowers/sdd/run4.sh feat-gl opengl ComplementaryReimagined_r5.9.3.zip 'Loaded pack'` (expected:
`not available`, the pack loads as before). Restore `afterglow.json`.
If the Vulkan line says `not available`, check the log for the game's device-creation lines listing enabled
feature sets: `Afterglow pack images` must be there, and if the card lacks one of the three features, record
which, because colored lighting cannot run on it.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/dev/afterglow/mod/vulkan/VulkanExtras.java src/main/java/dev/afterglow/mod/mixin/VulkanFeatureSetsMixin.java \
  src/main/java/dev/afterglow/mod/mixin/FrontendGpuDeviceAccessor.java src/main/java/dev/afterglow/mod/mixin/VulkanCommandEncoderAccessor.java \
  src/main/java/dev/afterglow/mod/mixin/VulkanDeviceAccessor.java src/main/resources/afterglow.mixins.json \
  src/main/java/dev/afterglow/mod/StandardMacros.java src/main/java/dev/afterglow/mod/PackManager.java
git commit -m "Ask the Vulkan device for storage writes from shaders, and tell packs when they have them"
```

---

### Task 6: The pack's images on Vulkan, bound in set 1

**Files:**
- Create: `src/main/java/dev/afterglow/mod/vulkan/PackImages.java`, `src/main/java/dev/afterglow/mod/vulkan/PackSetUser.java`
- Create: `src/main/java/dev/afterglow/mod/mixin/PipelineBuilderMixin.java`, `VulkanRenderPipelineMixin.java`, `VulkanRenderPassMixin.java`
- Modify: `src/main/resources/afterglow.mixins.json`, `src/main/java/dev/afterglow/mod/PassRunner.java`
- Create: `testpacks/afterglow-voxel-test/shaders/shaders.properties`, `shadow.vsh`, `shadow.fsh`, `final.fsh`
- Test: `core/src/test/java/dev/afterglow/core/ImageSizeTest.java` (size rule lives in core: see step 1)

**Interfaces:**
- Consumes: `CompiledPack.images()` (Task 4), `VulkanExtras` (Task 5).
- Produces: `PackImages(ImageDirectives)` (layout and samplers), `allocate(int w, int h) throws PackException`,
  `clearForFrame()`, `long setLayout()`, `long set()`, `close()`; statics `PackImages.registerPipeline(String)`,
  `PackImages.layoutFor(String pipelineName)` (0 when none), `PackImages.bind(VkCommandBuffer, int bindPoint, long
  pipelineLayout)`; core `ImageDirectives.tooLarge(int screenW, int screenH, int max2d, int max3d, long budget)`
  → `Optional<String>` reason.

- [ ] **Step 1: The size rule, in core, with its test**

Add to `ImageDirectives`:

```java
    /**
     * Why these images cannot be made on a device with these limits, or empty. budget is the memory the images may
     * take in all: Afterglow allows three quarters of the device's largest local heap.
     */
    public Optional<String> tooLarge(int screenWidth, int screenHeight, int max2d, int max3d, long budget) {
        long total = 0;
        for (Image image : images) {
            int[] s = image.size(screenWidth, screenHeight);
            int max = image.dimensions() == 3 ? max3d : max2d;
            if (s[0] > max || s[1] > max || (image.dimensions() == 3 && s[2] > max)) {
                return Optional.of("image " + image.name() + " is " + sizeText(image, s) + ", larger than the "
                    + max + " a side this graphics card allows");
            }
            total += image.bytes(screenWidth, screenHeight);
        }
        if (total > budget) {
            return Optional.of("the pack's images need " + (total >> 20) + " MiB, more than the " + (budget >> 20)
                + " MiB Afterglow lets them have on this graphics card");
        }
        return Optional.empty();
    }

    private static String sizeText(Image image, int[] s) {
        return s[0] + "x" + s[1] + (image.dimensions() == 3 ? "x" + s[2] : "") + " " + image.format().glsl();
    }
```

(import `java.util.Optional`). Test `ImageSizeTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ImageSizeTest {
    static ImageDirectives complementary(int n) throws Exception {
        int h = Math.min(n / 2, 256);
        return ImageDirectives.parse("image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false " + n + " " + h + " " + n + "\n"
            + "image.floodfill_img = floodfill_sampler rgba rgba16f half_float false false " + n + " " + h + " " + n + "\n"
            + "image.floodfill_img_copy = floodfill_sampler_copy rgba rgba16f half_float false false " + n + " " + h + " " + n + "\n");
    }

    @Test
    void fitsWhenSmall() throws Exception {
        assertTrue(complementary(192).tooLarge(1920, 1080, 16384, 2048, 6L << 30).isEmpty());
    }

    @Test
    void tooMuchMemoryNamesTheTotal() throws Exception {
        // 1024x256x1024: 512 MiB of r16ui and 2 GiB for each flood-fill image.
        String reason = complementary(1024).tooLarge(1920, 1080, 16384, 2048, 3L << 30).orElseThrow();
        assertTrue(reason.contains("4608 MiB"), reason);
    }

    @Test
    void tooLargeASide() throws Exception {
        String reason = complementary(1024).tooLarge(1920, 1080, 16384, 512, 64L << 30).orElseThrow();
        assertTrue(reason.contains("voxel_img") && reason.contains("1024x256x1024"), reason);
    }
}
```

Run: `./gradlew :core:test --tests '*ImageSizeTest*'` — expected PASS after adding the method (write the test first,
see it fail to compile, then add the method).

- [ ] **Step 2: `PackSetUser` and `PackImages`**

```java
package dev.afterglow.mod.vulkan;

/** Added to the game's Vulkan pipelines: true for one whose shaders declare the pack's images in set 1. */
public interface PackSetUser {
    boolean afterglow$usesPackSet();

    void afterglow$setUsesPackSet(boolean value);
}
```

```java
package dev.afterglow.mod.vulkan;

import static org.lwjgl.vulkan.VK10.*;

import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import dev.afterglow.core.ImageDirectives;
import dev.afterglow.core.ImageFormat;
import dev.afterglow.core.PackException;
import dev.afterglow.mod.AfterglowMod;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocationCreateInfo;
import org.lwjgl.vulkan.*;

/**
 * A pack's own images (image.NAME in shaders.properties) on the game's Vulkan device, and the descriptor set 1
 * that holds them: for image i, a storage image at binding 2i and its sampler at 2i + 1. The layout is made once
 * per pack load, before any pipeline is built against it; the images and the set are made again when the screen
 * size changes, since relative images follow it. They stay in the general layout for their whole life.
 */
public final class PackImages implements AutoCloseable {
    /** The pack images of the pack running now, or null: the pipeline mixins read it. */
    private static volatile PackImages active;
    /** The pipelines whose shaders declare set 1, by name, as the game's pipeline builder found them. */
    private static final Set<String> USERS = ConcurrentHashMap.newKeySet();

    private final ImageDirectives directives;
    private final VulkanDevice device;
    private final long setLayout;
    private final long nearest;
    private final long linear;
    private final List<long[]> images = new ArrayList<>(); // {image, allocation, view} per directive
    private long pool;
    private long set;
    private int width;
    private int height;

    public PackImages(ImageDirectives directives) throws PackException {
        this.directives = directives;
        this.device = VulkanExtras.device();
        if (device == null) {
            throw new PackException("the pack's images need the Vulkan renderer", null, 0);
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            int count = 0;
            for (ImageDirectives.Image image : directives.images()) {
                count += image.sampler() == null ? 1 : 2;
            }
            VkDescriptorSetLayoutBinding.Buffer bindings = VkDescriptorSetLayoutBinding.calloc(count, stack);
            int stages = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT | VK_SHADER_STAGE_COMPUTE_BIT;
            for (ImageDirectives.Image image : directives.images()) {
                bindings.get().binding(2 * image.index()).descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE)
                    .descriptorCount(1).stageFlags(stages);
                if (image.sampler() != null) {
                    bindings.get().binding(2 * image.index() + 1).descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                        .descriptorCount(1).stageFlags(stages);
                }
            }
            bindings.flip();
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device.vkDevice(),
                VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default().pBindings(bindings), null, out), "its descriptor set layout");
            setLayout = out.get(0);
            nearest = sampler(stack, VK_FILTER_NEAREST);
            linear = sampler(stack, VK_FILTER_LINEAR);
        }
    }

    private long sampler(MemoryStack stack, int filter) throws PackException {
        LongBuffer out = stack.mallocLong(1);
        check(vkCreateSampler(device.vkDevice(), VkSamplerCreateInfo.calloc(stack).sType$Default()
            .magFilter(filter).minFilter(filter).mipmapMode(VK_SAMPLER_MIPMAP_MODE_NEAREST)
            .addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE)
            .addressModeW(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).maxLod(0f), null, out), "a sampler");
        return out.get(0);
    }

    /** Makes this pack's images current for the pipeline mixins. */
    public void activate() {
        active = this;
    }

    public long setLayout() {
        return setLayout;
    }

    public long set() {
        return set;
    }

    /**
     * Makes the images for a screen of this size, cleared, and the set that holds them. Images of an earlier size
     * are destroyed once the frames using them are done. Does nothing when the size is the same.
     */
    public void allocate(int screenWidth, int screenHeight) throws PackException {
        if (set != 0 && screenWidth == width && screenHeight == height) {
            return;
        }
        boolean anyRelative = directives.images().stream().anyMatch(ImageDirectives.Image::relative);
        if (set != 0 && !anyRelative) {
            width = screenWidth;
            height = screenHeight;
            return;
        }
        checkFits(screenWidth, screenHeight);
        releaseImages();
        width = screenWidth;
        height = screenHeight;
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            for (ImageDirectives.Image image : directives.images()) {
                images.add(makeImage(stack, image, image.size(screenWidth, screenHeight), commands));
            }
            makeSet(stack);
        }
        VulkanExtras.barrier(commands);
    }

    private void checkFits(int screenWidth, int screenHeight) throws PackException {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkPhysicalDevice physical = device.vkDevice().getPhysicalDevice();
            VkPhysicalDeviceProperties properties = VkPhysicalDeviceProperties.calloc(stack);
            vkGetPhysicalDeviceProperties(physical, properties);
            VkPhysicalDeviceMemoryProperties memory = VkPhysicalDeviceMemoryProperties.calloc(stack);
            vkGetPhysicalDeviceMemoryProperties(physical, memory);
            long largest = 0;
            for (int i = 0; i < memory.memoryHeapCount(); i++) {
                if ((memory.memoryHeaps(i).flags() & VK_MEMORY_HEAP_DEVICE_LOCAL_BIT) != 0) {
                    largest = Math.max(largest, memory.memoryHeaps(i).size());
                }
            }
            Optional<String> reason = directives.tooLarge(screenWidth, screenHeight,
                properties.limits().maxImageDimension2D(), properties.limits().maxImageDimension3D(), largest / 4 * 3);
            if (reason.isPresent()) {
                throw new PackException(reason.get(), null, 0);
            }
            for (ImageDirectives.Image image : directives.images()) {
                VkFormatProperties format = VkFormatProperties.calloc(stack);
                vkGetPhysicalDeviceFormatProperties(physical, vkFormat(image.format()), format);
                int needed = VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT;
                if ((format.optimalTilingFeatures() & needed) != needed) {
                    throw new PackException("image " + image.name() + " is " + image.format().glsl()
                        + ", which this graphics card cannot store from shaders", null, 0);
                }
            }
        }
    }

    private long[] makeImage(MemoryStack stack, ImageDirectives.Image image, int[] size, VkCommandBuffer commands)
            throws PackException {
        boolean three = image.dimensions() == 3;
        VkImageCreateInfo info = VkImageCreateInfo.calloc(stack).sType$Default()
            .imageType(three ? VK_IMAGE_TYPE_3D : VK_IMAGE_TYPE_2D).format(vkFormat(image.format()))
            .mipLevels(1).arrayLayers(1).samples(VK_SAMPLE_COUNT_1_BIT).tiling(VK_IMAGE_TILING_OPTIMAL)
            .usage(VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT)
            .sharingMode(VK_SHARING_MODE_EXCLUSIVE).initialLayout(VK_IMAGE_LAYOUT_UNDEFINED);
        info.extent().set(size[0], size[1], size[2]);
        LongBuffer handle = stack.mallocLong(1);
        PointerBuffer allocation = stack.mallocPointer(1);
        int result = Vma.vmaCreateImage(device.vma(), info,
            VmaAllocationCreateInfo.calloc(stack).usage(Vma.VMA_MEMORY_USAGE_AUTO_PREFER_DEVICE), handle, allocation, null);
        if (result != VK_SUCCESS) {
            throw new PackException("image " + image.name() + " (" + size[0] + "x" + size[1]
                + (three ? "x" + size[2] : "") + " " + image.format().glsl() + ") could not be made: Vulkan error " + result, null, 0);
        }
        long vkImage = handle.get(0);
        long vmaAllocation = allocation.get(0);
        VkImageSubresourceRange range = VkImageSubresourceRange.calloc(stack)
            .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
        VkImageViewCreateInfo viewInfo = VkImageViewCreateInfo.calloc(stack).sType$Default().image(vkImage)
            .viewType(three ? VK_IMAGE_VIEW_TYPE_3D : VK_IMAGE_VIEW_TYPE_2D).format(vkFormat(image.format()))
            .subresourceRange(range);
        LongBuffer view = stack.mallocLong(1);
        check(vkCreateImageView(device.vkDevice(), viewInfo, null, view), "a view of image " + image.name());
        VkImageMemoryBarrier.Buffer barrier = VkImageMemoryBarrier.calloc(1, stack).sType$Default()
            .oldLayout(VK_IMAGE_LAYOUT_UNDEFINED).newLayout(VK_IMAGE_LAYOUT_GENERAL)
            .srcQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED).dstQueueFamilyIndex(VK_QUEUE_FAMILY_IGNORED)
            .image(vkImage).subresourceRange(range).dstAccessMask(VK_ACCESS_TRANSFER_WRITE_BIT);
        vkCmdPipelineBarrier(commands, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, null, null, barrier);
        vkCmdClearColorImage(commands, vkImage, VK_IMAGE_LAYOUT_GENERAL, VkClearColorValue.calloc(stack), range);
        return new long[] {vkImage, vmaAllocation, view.get(0)};
    }

    private void makeSet(MemoryStack stack) throws PackException {
        int samplers = (int) directives.images().stream().filter(i -> i.sampler() != null).count();
        VkDescriptorPoolSize.Buffer sizes = VkDescriptorPoolSize.calloc(samplers > 0 ? 2 : 1, stack);
        sizes.get(0).type(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE).descriptorCount(directives.images().size());
        if (samplers > 0) {
            sizes.get(1).type(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(samplers);
        }
        LongBuffer out = stack.mallocLong(1);
        check(vkCreateDescriptorPool(device.vkDevice(), VkDescriptorPoolCreateInfo.calloc(stack).sType$Default()
            .maxSets(1).pPoolSizes(sizes), null, out), "its descriptor pool");
        pool = out.get(0);
        check(vkAllocateDescriptorSets(device.vkDevice(), VkDescriptorSetAllocateInfo.calloc(stack).sType$Default()
            .descriptorPool(pool).pSetLayouts(stack.longs(setLayout)), out), "its descriptor set");
        set = out.get(0);
        VkWriteDescriptorSet.Buffer writes = VkWriteDescriptorSet.calloc(directives.images().size() + samplers, stack);
        for (ImageDirectives.Image image : directives.images()) {
            long view = images.get(image.index())[2];
            writes.get().sType$Default().dstSet(set).dstBinding(2 * image.index()).descriptorCount(1)
                .descriptorType(VK_DESCRIPTOR_TYPE_STORAGE_IMAGE)
                .pImageInfo(VkDescriptorImageInfo.calloc(1, stack).imageView(view).imageLayout(VK_IMAGE_LAYOUT_GENERAL));
            if (image.sampler() != null) {
                long sampler = image.format().kind() == ImageFormat.Kind.FLOAT ? linear : nearest;
                writes.get().sType$Default().dstSet(set).dstBinding(2 * image.index() + 1).descriptorCount(1)
                    .descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER)
                    .pImageInfo(VkDescriptorImageInfo.calloc(1, stack).sampler(sampler).imageView(view)
                        .imageLayout(VK_IMAGE_LAYOUT_GENERAL));
            }
        }
        vkUpdateDescriptorSets(device.vkDevice(), writes.flip(), null);
    }

    /** Clears the images the pack asked to have cleared each frame. Outside any render pass. */
    public void clearForFrame() {
        if (set == 0) {
            return;
        }
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        boolean any = false;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkImageSubresourceRange range = VkImageSubresourceRange.calloc(stack)
                .aspectMask(VK_IMAGE_ASPECT_COLOR_BIT).levelCount(1).layerCount(1);
            VkClearColorValue zero = VkClearColorValue.calloc(stack);
            for (ImageDirectives.Image image : directives.images()) {
                if (image.clear()) {
                    vkCmdClearColorImage(commands, images.get(image.index())[0], VK_IMAGE_LAYOUT_GENERAL, zero, range);
                    any = true;
                }
            }
        }
        if (any) {
            VulkanExtras.barrier(commands);
        }
    }

    private void releaseImages() {
        long oldPool = pool;
        List<long[]> old = new ArrayList<>(images);
        images.clear();
        pool = 0;
        set = 0;
        long vma = device.vma();
        VkDevice vk = device.vkDevice();
        VulkanExtras.destroyLater(() -> {
            for (long[] image : old) {
                vkDestroyImageView(vk, image[2], null);
                Vma.vmaDestroyImage(vma, image[0], image[1]);
            }
            if (oldPool != 0) {
                vkDestroyDescriptorPool(vk, oldPool, null);
            }
        });
    }

    @Override
    public void close() {
        if (active == this) {
            active = null;
        }
        releaseImages();
        VkDevice vk = device.vkDevice();
        long layout = setLayout;
        long a = nearest;
        long b = linear;
        VulkanExtras.destroyLater(() -> {
            vkDestroyDescriptorSetLayout(vk, layout, null);
            vkDestroySampler(vk, a, null);
            vkDestroySampler(vk, b, null);
        });
    }

    private void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException("the pack's images: " + what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }

    /** Called by the game's pipeline builder for a pipeline whose shaders declare set 1. */
    public static void registerPipeline(String name) {
        USERS.add(name);
    }

    /** The set-1 layout to add to this pipeline's layout, or 0 when it has no set 1 or no pack images run. */
    public static long layoutFor(String pipelineName) {
        PackImages images = active;
        return images != null && USERS.contains(pipelineName) ? images.setLayout : 0L;
    }

    /** Binds the running pack's set at index 1, for a pipeline that declares it. */
    public static void bind(VkCommandBuffer commands, int bindPoint, long pipelineLayout) {
        PackImages images = active;
        if (images == null || images.set == 0) {
            return;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            vkCmdBindDescriptorSets(commands, bindPoint, pipelineLayout, ImageDirectives.SET, stack.longs(images.set), null);
        }
    }

    static int vkFormat(ImageFormat format) {
        return switch (format) {
            case R8 -> VK_FORMAT_R8_UNORM;
            case R8_SNORM -> VK_FORMAT_R8_SNORM;
            case R8I -> VK_FORMAT_R8_SINT;
            case R8UI -> VK_FORMAT_R8_UINT;
            case RG8 -> VK_FORMAT_R8G8_UNORM;
            case RG8_SNORM -> VK_FORMAT_R8G8_SNORM;
            case RG8I -> VK_FORMAT_R8G8_SINT;
            case RG8UI -> VK_FORMAT_R8G8_UINT;
            case RGBA8 -> VK_FORMAT_R8G8B8A8_UNORM;
            case RGBA8_SNORM -> VK_FORMAT_R8G8B8A8_SNORM;
            case RGBA8I -> VK_FORMAT_R8G8B8A8_SINT;
            case RGBA8UI -> VK_FORMAT_R8G8B8A8_UINT;
            case RGB10_A2 -> VK_FORMAT_A2B10G10R10_UNORM_PACK32;
            case RGB10_A2UI -> VK_FORMAT_A2B10G10R10_UINT_PACK32;
            case R16 -> VK_FORMAT_R16_UNORM;
            case R16_SNORM -> VK_FORMAT_R16_SNORM;
            case R16I -> VK_FORMAT_R16_SINT;
            case R16UI -> VK_FORMAT_R16_UINT;
            case R16F -> VK_FORMAT_R16_SFLOAT;
            case RG16 -> VK_FORMAT_R16G16_UNORM;
            case RG16_SNORM -> VK_FORMAT_R16G16_SNORM;
            case RG16I -> VK_FORMAT_R16G16_SINT;
            case RG16UI -> VK_FORMAT_R16G16_UINT;
            case RG16F -> VK_FORMAT_R16G16_SFLOAT;
            case RGBA16 -> VK_FORMAT_R16G16B16A16_UNORM;
            case RGBA16_SNORM -> VK_FORMAT_R16G16B16A16_SNORM;
            case RGBA16I -> VK_FORMAT_R16G16B16A16_SINT;
            case RGBA16UI -> VK_FORMAT_R16G16B16A16_UINT;
            case RGBA16F -> VK_FORMAT_R16G16B16A16_SFLOAT;
            case R32I -> VK_FORMAT_R32_SINT;
            case R32UI -> VK_FORMAT_R32_UINT;
            case R32F -> VK_FORMAT_R32_SFLOAT;
            case RG32I -> VK_FORMAT_R32G32_SINT;
            case RG32UI -> VK_FORMAT_R32G32_UINT;
            case RG32F -> VK_FORMAT_R32G32_SFLOAT;
            case RGBA32I -> VK_FORMAT_R32G32B32A32_SINT;
            case RGBA32UI -> VK_FORMAT_R32G32B32A32_UINT;
            case RGBA32F -> VK_FORMAT_R32G32B32A32_SFLOAT;
            case R11F_G11F_B10F -> VK_FORMAT_B10G11R11_UFLOAT_PACK32;
        };
    }
}
```

The `AfterglowMod` import is for a log line in `allocate`: after `makeSet`, log at info
`"Made the pack's {} images for {}x{} ({} MiB)"` with the count, size and total bytes >> 20.

- [ ] **Step 3: The three pipeline mixins**

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.SpvModule;
import dev.afterglow.core.ImageDirectives;
import dev.afterglow.mod.vulkan.PackImages;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The game's pipeline builder knows set 0 only. A pack's images are declared in set 1, which Afterglow binds
 * itself: those descriptors are left out of the builder's checks, and the pipeline is noted as one that needs set 1.
 */
@Mixin(targets = "com.mojang.renderpearl.frontend.shaders.PipelineBuilder")
abstract class PipelineBuilderMixin {
    @Redirect(method = "generateBackendCreateInfo", at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/backend/api/SpvModule$Reflection;descriptors()Ljava/util/List;"))
    private List<SpvModule.Reflection.Descriptor> afterglow$leaveOutPackSet(SpvModule.Reflection reflection,
            RenderPipeline pipeline, ShaderSource shaderSource,
            ReferenceArrayList<BackendRenderPipeline.CreateInfo.Shader> shaders, Object2IntOpenHashMap<String> bindings) {
        List<SpvModule.Reflection.Descriptor> all = reflection.descriptors();
        if (all.stream().noneMatch(d -> d.descriptorSetIndex() == ImageDirectives.SET)) {
            return all;
        }
        PackImages.registerPipeline(pipeline.getLocation().toString());
        return all.stream().filter(d -> d.descriptorSetIndex() != ImageDirectives.SET).toList();
    }
}
```

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import dev.afterglow.mod.vulkan.PackImages;
import dev.afterglow.mod.vulkan.PackSetUser;
import java.nio.LongBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VkPipelineLayoutCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A pipeline whose shaders declare the pack's images gets the pack's set-1 layout after the game's set 0. */
@Mixin(VulkanRenderPipeline.class)
abstract class VulkanRenderPipelineMixin implements PackSetUser {
    @Unique
    private boolean afterglow$packSet;

    @Override
    public boolean afterglow$usesPackSet() {
        return afterglow$packSet;
    }

    @Override
    public void afterglow$setUsesPackSet(boolean value) {
        afterglow$packSet = value;
    }

    @Redirect(method = "compile", at = @At(value = "INVOKE",
        target = "Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;pSetLayouts(Ljava/nio/LongBuffer;)Lorg/lwjgl/vulkan/VkPipelineLayoutCreateInfo;"))
    private static VkPipelineLayoutCreateInfo afterglow$addPackSet(VkPipelineLayoutCreateInfo info, LongBuffer layouts,
            VulkanDevice device, BackendRenderPipeline.CreateInfo createInfo) {
        long pack = PackImages.layoutFor(createInfo.name());
        return pack == 0L ? info.pSetLayouts(layouts) : info.pSetLayouts(MemoryStack.stackGet().longs(layouts.get(0), pack));
    }

    @Inject(method = "compile", at = @At("RETURN"))
    private static void afterglow$mark(VulkanDevice device, BackendRenderPipeline.CreateInfo createInfo,
                                       CallbackInfoReturnable<VulkanRenderPipeline> cir) {
        if (PackImages.layoutFor(createInfo.name()) != 0L) {
            ((PackSetUser) (Object) cir.getReturnValue()).afterglow$setUsesPackSet(true);
        }
    }
}
```

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPass;
import com.mojang.renderpearl.backend.vulkan.VulkanRenderPipeline;
import dev.afterglow.mod.vulkan.PackImages;
import dev.afterglow.mod.vulkan.PackSetUser;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Binds the pack's set 1 whenever a pipeline that declares it is set. */
@Mixin(VulkanRenderPass.class)
abstract class VulkanRenderPassMixin {
    @Shadow
    @Final
    private VkCommandBuffer commandBuffer;

    @Inject(method = "setPipeline", at = @At("TAIL"))
    private void afterglow$bindPackSet(BackendRenderPipeline pipeline, CallbackInfo ci) {
        if (pipeline instanceof PackSetUser user && user.afterglow$usesPackSet()) {
            PackImages.bind(commandBuffer, VK10.VK_PIPELINE_BIND_POINT_GRAPHICS, ((VulkanRenderPipeline) pipeline).pipelineLayout());
        }
    }
}
```

Add `PipelineBuilderMixin`, `VulkanRenderPipelineMixin`, `VulkanRenderPassMixin` to `afterglow.mixins.json`.
If the Redirect argument capture is refused at launch ("invalid handler signature"), drop the captured target-method
arguments from the handler and take the pipeline name from a `ThreadLocal<String>` set by an
`@Inject(method = "generateBackendCreateInfo", at = @At("HEAD"))` that reads its `RenderPipeline` argument.

- [ ] **Step 4: Wire `PackImages` into `PassRunner`**

Field: `private dev.afterglow.mod.vulkan.PackImages images;`

In `init()`, before `blitToBuffer0 = buildPipeline(...)` (so the layout exists before any pipeline is compiled):

```java
        if (!pack.images().images().isEmpty()) {
            images = new dev.afterglow.mod.vulkan.PackImages(pack.images());
            images.activate();
            images.allocate(Math.max(1, mainTarget.width), Math.max(1, mainTarget.height));
        }
```

In `ensureSize()`, after `width = w; height = h;`:

```java
        if (images != null) {
            try {
                images.allocate(w, h);
            } catch (PackException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
        }
```

(the `RuntimeException` reaches `PackManager`'s `failDuringFrame` the way other frame failures do; Task 8 turns it
into the retry without images).

In `renderShadows`, before `shadowPass.render(...)`: `if (images != null) { images.clearForFrame(); }`

In `close()`, after the shadow pass is closed: `if (images != null) { images.close(); images = null; }`

- [ ] **Step 5: The voxel test pack (without compute yet)**

`testpacks/afterglow-voxel-test/shaders/shaders.properties`:

```properties
# A pack's own images: the shadow program stores each terrain block it draws into voxel_img, shadowcomp copies
# that into copy_img, and final shows one layer of each, seen from above, in the bottom-left corner.
iris.features.optional = CUSTOM_IMAGES
image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 64 32 64
image.copy_img = copy_sampler red_integer r16ui unsigned_int true false 64 32 64
```

`shadow.vsh`:

```glsl
#version 120
attribute vec4 mc_Entity;
attribute vec4 at_midBlock;
uniform mat4 shadowModelViewInverse;
uniform vec3 cameraPosition;
uniform int renderStage;
varying vec2 texcoord;
varying vec4 tint;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
writeonly uniform uimage3D voxel_img;
#endif

void main() {
    gl_Position = ftransform();
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    if (gl_VertexID % 4 == 0 && renderStage == MC_RENDER_STAGE_TERRAIN_SOLID) {
        // The block's centre, from the camera, then the voxel 32 blocks across and 16 high around the camera.
        vec3 model = gl_Vertex.xyz + at_midBlock.xyz / 64.0;
        vec3 scene = (shadowModelViewInverse * (gl_ModelViewMatrix * vec4(model, 1.0))).xyz;
        ivec3 voxel = ivec3(floor(scene + fract(cameraPosition))) + ivec3(32, 16, 32);
        if (all(greaterThanEqual(voxel, ivec3(0))) && all(lessThan(voxel, ivec3(64, 32, 64)))) {
            imageStore(voxel_img, voxel, uvec4(1u, 0u, 0u, 0u));
        }
    }
#endif
}
```

`shadow.fsh`:

```glsl
#version 120
uniform sampler2D tex;
varying vec2 texcoord;
varying vec4 tint;

const int shadowMapResolution = 1024;
const float shadowDistance = 64.0;

/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = texture2D(tex, texcoord) * tint;
}
```

`final.fsh`:

```glsl
#version 120
// The frame. In the bottom-left corner, the layer of voxels at the player's feet seen from above: white where the
// shadow program stored a block (left square) and cyan where shadowcomp copied one (right square).
uniform sampler2D colortex0;
uniform vec3 cameraPosition;
uniform float viewWidth;
uniform float viewHeight;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
uniform usampler3D voxel_sampler;
uniform usampler3D copy_sampler;
#endif
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
#ifdef IRIS_FEATURE_CUSTOM_IMAGES
    float side = 0.3 * viewHeight;
    vec2 pixel = gl_FragCoord.xy;
    int layer = 16 + int(floor(fract(cameraPosition.y) - 1.62)) - 1;
    if (pixel.y < side && pixel.x < 2.0 * side) {
        bool copy = pixel.x >= side;
        vec2 inSquare = vec2(pixel.x - (copy ? side : 0.0), pixel.y) / side;
        ivec3 voxel = ivec3(int(inSquare.x * 64.0), layer, int((1.0 - inSquare.y) * 64.0));
        uint v = copy ? texelFetch(copy_sampler, voxel, 0).r : texelFetch(voxel_sampler, voxel, 0).r;
        color = v == 0u ? vec3(0.1) : (copy ? vec3(0.0, 1.0, 1.0) : vec3(1.0));
    }
#endif
    gl_FragColor = vec4(color, 1.0);
}
```

Check it compiles in core before launching:
`AFTERGLOW_REAL_PACK=testpacks/afterglow-voxel-test ./gradlew :core:test --tests '*RealPackCompile*' --rerun`
Expected: PASS, `images: [voxel_img, copy_img]`.

- [ ] **Step 6: See it in the game**

Run `./gradlew build`. Copy `testpacks/afterglow-voxel-test` into `run/shaderpacks/`. Back up
`run/config/afterglow.json`. Run
`.superpowers/sdd/shot.sh voxel1 vulkan afterglow-voxel-test`.
Expected: `run/screenshots/afterglow-auto-voxel1.png` shows the world, and in the bottom-left a square with a
top-down white footprint of the ground under the player (lake edge, trees' trunks), and next to it a grey square
(no compute yet). Read the log: no Vulkan validation errors, and the info line `Made the pack's 2 images for ...`.

- [ ] **Step 7: Review-focus checks**

- Resize check: `run4.sh voxel-resize vulkan afterglow-voxel-test`; resize the window with
  `.superpowers/sdd/key.ps1` / the window frame or ask the user to; the image count line is not logged again
  (no relative image in this pack). Then add a relative image line
  (`image.rel = rel_sampler rgba rgba8 unsigned_byte true true 0.5 0.5`) to the copied pack in `run/shaderpacks`,
  press F9, resize: expected a new `Made the pack's 3 images` line per size, no crash, no validation errors.
  Restore the line afterwards.
- Reload check: press F9 several times (`key.ps1`), then switch to BSL in the pack screen and back: expected no
  errors, memory not growing in the log's frame-time lines, picture as in step 6.
- Sodium: copy `run/mods-spike/sodium*.jar` and Fabric API into `run/mods/`, repeat step 6 as `voxel1-sodium`:
  expected the same footprint. Empty `run/mods/` again.

Restore `run/config/afterglow.json`.

- [ ] **Step 8: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/ImageDirectives.java core/src/test/java/dev/afterglow/core/ImageSizeTest.java \
  src/main/java/dev/afterglow/mod/vulkan/PackImages.java src/main/java/dev/afterglow/mod/vulkan/PackSetUser.java \
  src/main/java/dev/afterglow/mod/mixin/PipelineBuilderMixin.java src/main/java/dev/afterglow/mod/mixin/VulkanRenderPipelineMixin.java \
  src/main/java/dev/afterglow/mod/mixin/VulkanRenderPassMixin.java src/main/resources/afterglow.mixins.json \
  src/main/java/dev/afterglow/mod/PassRunner.java testpacks/afterglow-voxel-test
git commit -m "Give a pack its own images on Vulkan, and bind them in the pipelines that declare them"
```

---

### Task 7: Compute programs on Vulkan

**Files:**
- Create: `src/main/java/dev/afterglow/mod/vulkan/ComputePrograms.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`
- Create: `testpacks/afterglow-voxel-test/shaders/shadowcomp.csh`

**Interfaces:**
- Consumes: `CompiledPack.computePrograms()` (Task 4), `PackImages.setLayout()/set()` (Task 6),
  `PassRunner.uniformBuffer()`, `VulkanExtras`.
- Produces: `ComputePrograms.create(List<PackCompiler.ComputeProgram>, PackImages) throws PackException`,
  `dispatch(GpuBuffer uniforms, int screenWidth, int screenHeight)`, `close()`.

- [ ] **Step 1: `ComputePrograms`**

```java
package dev.afterglow.mod.vulkan;

import static org.lwjgl.util.shaderc.Shaderc.*;
import static org.lwjgl.vulkan.VK10.*;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanDevice;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import dev.afterglow.core.PackCompiler.ComputeProgram;
import dev.afterglow.core.PackException;
import java.nio.ByteBuffer;
import java.nio.LongBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.*;

/**
 * A pack's compute programs on the game's Vulkan device: built here, since the game's API has no compute, and
 * recorded into the game's command buffer between its passes. Set 0 is the uniform block (pushed), set 1 the
 * pack's images.
 */
public final class ComputePrograms implements AutoCloseable {
    private record Program(String name, long pipeline, dev.afterglow.core.ComputeDispatch dispatch) {}

    private final VulkanDevice device;
    private final PackImages images;
    private final long uniformLayout;
    private final long pipelineLayout;
    private final List<Program> programs = new ArrayList<>();

    private ComputePrograms(VulkanDevice device, PackImages images, long uniformLayout, long pipelineLayout) {
        this.device = device;
        this.images = images;
        this.uniformLayout = uniformLayout;
        this.pipelineLayout = pipelineLayout;
    }

    public static ComputePrograms create(List<ComputeProgram> sources, PackImages images) throws PackException {
        VulkanDevice device = VulkanExtras.device();
        if (device == null || images == null) {
            throw new PackException("compute programs need the Vulkan renderer and the pack's images", null, 0);
        }
        long uniformLayout;
        long pipelineLayout;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkDescriptorSetLayoutBinding.Buffer binding = VkDescriptorSetLayoutBinding.calloc(1, stack);
            binding.get(0).binding(0).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER).descriptorCount(1)
                .stageFlags(VK_SHADER_STAGE_COMPUTE_BIT);
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateDescriptorSetLayout(device.vkDevice(), VkDescriptorSetLayoutCreateInfo.calloc(stack).sType$Default()
                .flags(KHRPushDescriptor.VK_DESCRIPTOR_SET_LAYOUT_CREATE_PUSH_DESCRIPTOR_BIT_KHR).pBindings(binding), null, out),
                "the compute uniform layout");
            uniformLayout = out.get(0);
            check(vkCreatePipelineLayout(device.vkDevice(), VkPipelineLayoutCreateInfo.calloc(stack).sType$Default()
                .pSetLayouts(stack.longs(uniformLayout, images.setLayout())), null, out), "the compute pipeline layout");
            pipelineLayout = out.get(0);
        }
        ComputePrograms result = new ComputePrograms(device, images, uniformLayout, pipelineLayout);
        try {
            for (ComputeProgram source : sources) {
                result.programs.add(new Program(source.name(), result.build(source), source.dispatch()));
            }
        } catch (PackException | RuntimeException e) {
            result.close();
            throw e;
        }
        return result;
    }

    private long build(ComputeProgram source) throws PackException {
        ByteBuffer spirv = spirv(source);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            LongBuffer out = stack.mallocLong(1);
            check(vkCreateShaderModule(device.vkDevice(), VkShaderModuleCreateInfo.calloc(stack).sType$Default().pCode(spirv),
                null, out), source.name() + "'s shader module");
            long module = out.get(0);
            VkComputePipelineCreateInfo.Buffer info = VkComputePipelineCreateInfo.calloc(1, stack);
            info.get(0).sType$Default().layout(pipelineLayout).stage(VkPipelineShaderStageCreateInfo.calloc(stack)
                .sType$Default().stage(VK_SHADER_STAGE_COMPUTE_BIT).module(module).pName(stack.UTF8("main")));
            int result = vkCreateComputePipelines(device.vkDevice(), VK_NULL_HANDLE, info, null, out);
            vkDestroyShaderModule(device.vkDevice(), module, null);
            check(result, source.name() + "'s pipeline");
            return out.get(0);
        } finally {
            MemoryUtil.memFree(spirv);
        }
    }

    /** SPIR-V for the rewritten source, compiled as the game compiles its own shaders (Vulkan 1.2). */
    private static ByteBuffer spirv(ComputeProgram source) throws PackException {
        long compiler = shaderc_compiler_initialize();
        long options = shaderc_compile_options_initialize();
        ByteBuffer text = MemoryUtil.memUTF8(source.source(), false);
        ByteBuffer file = MemoryUtil.memUTF8(source.name());
        ByteBuffer entry = MemoryUtil.memUTF8("main");
        long result = 0;
        try {
            shaderc_compile_options_set_target_env(options, shaderc_target_env_vulkan, shaderc_env_version_vulkan_1_2);
            shaderc_compile_options_set_auto_bind_uniforms(options, true);
            result = shaderc_compile_into_spv(compiler, text, shaderc_glsl_compute_shader, file, entry, options);
            if (shaderc_result_get_compilation_status(result) != shaderc_compilation_status_success) {
                throw new PackException(source.name() + ": " + shaderc_result_get_error_message(result), null, 0);
            }
            ByteBuffer bytes = shaderc_result_get_bytes(result);
            ByteBuffer copy = MemoryUtil.memAlloc(bytes.remaining());
            MemoryUtil.memCopy(bytes, copy);
            return copy;
        } finally {
            if (result != 0) {
                shaderc_result_release(result);
            }
            shaderc_compile_options_release(options);
            shaderc_compiler_release(compiler);
            MemoryUtil.memFree(text);
            MemoryUtil.memFree(file);
            MemoryUtil.memFree(entry);
        }
    }

    /** Runs every program once, in order, each followed by the game's barrier. Outside any render pass. */
    public void dispatch(GpuBuffer uniforms, int screenWidth, int screenHeight) {
        if (programs.isEmpty() || images.set() == 0) {
            return;
        }
        VkCommandBuffer commands = VulkanExtras.commandBuffer();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkWriteDescriptorSet.Buffer write = VkWriteDescriptorSet.calloc(1, stack);
            write.get(0).sType$Default().dstBinding(0).descriptorCount(1).descriptorType(VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER)
                .pBufferInfo(VkDescriptorBufferInfo.calloc(1, stack).buffer(((VulkanGpuBuffer) uniforms).vkBuffer())
                    .offset(0).range(VK_WHOLE_SIZE));
            for (Program program : programs) {
                vkCmdBindPipeline(commands, VK_PIPELINE_BIND_POINT_COMPUTE, program.pipeline());
                KHRPushDescriptor.vkCmdPushDescriptorSetKHR(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 0, write);
                vkCmdBindDescriptorSets(commands, VK_PIPELINE_BIND_POINT_COMPUTE, pipelineLayout, 1,
                    stack.longs(images.set()), null);
                int[] groups = program.dispatch().groups(screenWidth, screenHeight);
                vkCmdDispatch(commands, groups[0], groups[1], groups[2]);
                VulkanExtras.barrier(commands);
            }
        }
    }

    @Override
    public void close() {
        VkDevice vk = device.vkDevice();
        List<Long> pipelines = programs.stream().map(Program::pipeline).toList();
        programs.clear();
        long layout = pipelineLayout;
        long uniform = uniformLayout;
        VulkanExtras.destroyLater(() -> {
            pipelines.forEach(p -> vkDestroyPipeline(vk, p, null));
            if (layout != 0) {
                vkDestroyPipelineLayout(vk, layout, null);
            }
            if (uniform != 0) {
                vkDestroyDescriptorSetLayout(vk, uniform, null);
            }
        });
    }

    private static void check(int result, String what) throws PackException {
        if (result != VK_SUCCESS) {
            throw new PackException(what + " could not be made (Vulkan error " + result + ")", null, 0);
        }
    }
}
```

Check the uniform buffer's class at runtime before relying on the cast: `PassRunner.uniforms` comes from
`device.createBuffer`, which `FrontendGpuDevice` hands straight to the backend, so it is a `VulkanGpuBuffer` on
Vulkan. A `ClassCastException` there means the frontend wraps buffers in this version: then unwrap the same way the
game's `VulkanRenderPass.pushDescriptors` does (`buffer.buffer()` of a `GpuBufferSlice`).

- [ ] **Step 2: Wire it into `PassRunner`**

Field: `private dev.afterglow.mod.vulkan.ComputePrograms compute;`

In `init()`, after the shadow pass is created (and only if it was):

```java
        if (shadowPass != null && images != null && !pack.computePrograms().isEmpty()) {
            compute = dev.afterglow.mod.vulkan.ComputePrograms.create(pack.computePrograms(), images);
        }
```

In `renderShadows`, after `shadowPass.render(...)`: `if (compute != null) { compute.dispatch(uniforms, width, height); }`

In `close()`, before closing `images`: `if (compute != null) { compute.close(); compute = null; }`

- [ ] **Step 3: The test pack's compute program**

`testpacks/afterglow-voxel-test/shaders/shadowcomp.csh`:

```glsl
#version 430 compatibility
// Copies every voxel the shadow program stored into the second image.
layout (local_size_x = 8, local_size_y = 8, local_size_z = 8) in;
const ivec3 workGroups = ivec3(8, 4, 8);
writeonly uniform uimage3D copy_img;
uniform usampler3D voxel_sampler;

void main() {
    ivec3 p = ivec3(gl_GlobalInvocationID);
    imageStore(copy_img, p, texelFetch(voxel_sampler, p, 0));
}
```

Check in core: `AFTERGLOW_REAL_PACK=testpacks/afterglow-voxel-test ./gradlew :core:test --tests '*RealPackCompile*' --rerun`
Expected: PASS, `compute: [shadowcomp]`.

- [ ] **Step 4: See it in the game**

`./gradlew build`, copy the pack again into `run/shaderpacks/`, back up `afterglow.json`, run
`.superpowers/sdd/shot.sh voxel2 vulkan afterglow-voxel-test`.
Expected: both squares show the same footprint, white on the left and cyan on the right. Reload check: F9 several
times while it runs, no errors. Then run it once on OpenGL (`shot.sh voxel2-gl opengl afterglow-voxel-test`):
expected the plain frame with no squares, and log warnings that `image.voxel_img`/`image.copy_img` are ignored and
`shadowcomp is not run`. Restore `afterglow.json`.

- [ ] **Step 5: Commit**

```bash
git add src/main/java/dev/afterglow/mod/vulkan/ComputePrograms.java src/main/java/dev/afterglow/mod/PassRunner.java \
  testpacks/afterglow-voxel-test/shaders/shadowcomp.csh
git commit -m "Run a pack's shadowcomp programs on Vulkan after its shadow pass"
```

---

### Task 8: Load again without custom images when they fail

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java` (`reload`, and where frame failures are handled)

**Interfaces:**
- Consumes: `VulkanExtras.supported()`, `StandardMacros.build(config, boolean)`, `CompiledPack.images()`,
  `computeError()`, `ImageDirectives.storageBuffers()`.
- Produces: in `PackManager`, a field `private boolean imagesRefused` (reset when the pack, its options or the
  dimension change, i.e. at the start of every `reload()` that is not itself the retry) and the behaviour below.

- [ ] **Step 1: Split `reload()` into the attempt and the report**

Move the body of the `try (PackFiles files = ...)` block in `reload()` into
`private void loadPack(String dimension, boolean customImages) throws PackException, IOException`, which builds
the macros with `StandardMacros.build(config, customImages)` and does everything up to and including the
problem/pending-message reporting. Then `reload()` becomes:

```java
        boolean customImages = VulkanExtras.supported() && !imagesRefused;
        try {
            loadPack(dimension, customImages);
            String trouble = customImages ? imagesTrouble() : null;
            if (trouble != null) {
                retryWithoutImages(dimension, trouble);
            }
        } catch (PackException | IOException | RuntimeException | LinkageError e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            if (customImages && packUsesImages) {
                retryWithoutImages(dimension, reason);
            } else {
                fail(reason, e);
            }
        }
```

with these helpers and fields:

```java
    /** Set by loadPack: whether the pack read declared images or compute programs (so a failure may be theirs). */
    private boolean packUsesImages;
    /** Set by loadPack: whether the pack also asks for storage buffers, which Afterglow does not provide. */
    private boolean packWantsBuffers;
    private boolean imagesRefused;

    /** Why the pack just loaded did not get everything it asked for with its images, or null. */
    private String imagesTrouble() {
        if (!packUsesImages || runner == null) {
            return null;
        }
        if (loadedCompiled.computeError() != null) {
            return loadedCompiled.computeError();
        }
        if (loadedCompiled.gbufferError() != null) {
            return loadedCompiled.gbufferError();
        }
        if (loadedCompiled.shadowError() != null) {
            return loadedCompiled.shadowError();
        }
        return runner.shadowFailure();
    }

    private void retryWithoutImages(String dimension, String reason) {
        closeRunner();
        imagesRefused = true;
        AfterglowMod.LOGGER.warn("Pack {} runs without its own images: {}", packName, reason);
        try {
            loadPack(dimension, false);
            String note = "loaded " + packName + " without its own images (colored lighting and the like are off): "
                + reason + (packWantsBuffers ? "; it also asks for storage buffers, which Afterglow does not have yet" : "")
                + " (see the log)";
            pendingMessage = note;
            problem = problem == null ? "Runs without its own images: " + reason : problem;
        } catch (PackException | IOException | RuntimeException | LinkageError e) {
            fail(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
    }
```

In `loadPack`, set `packUsesImages = !pack.images().images().isEmpty() || !pack.computePrograms().isEmpty();`,
`packWantsBuffers = pack.images().storageBuffers();` right after the pack is read, and keep the compiled pack in a
field `loadedCompiled` once compiled. At the very start of `reload()` (before `customImages` is computed), set
`imagesRefused = false` unless the reload was requested by the retry path (the retry calls `loadPack` directly, so
`reload()` always starts fresh: just reset it there).

- [ ] **Step 2: A failure during a frame**

Find the frame-failure path `failDuringFrame` (used by `beforeMainPass`). When the runner has pack images
(add `boolean hasPackImages()` to `PassRunner`: `return images != null;`) and the failure happens while allocating
or clearing them or dispatching compute, the pack is reloaded without images instead of being stopped: in
`failDuringFrame`, if `runner != null && runner.hasPackImages()`, set `imagesRefused = true`, log the cause, set
`pendingMessage` as in `retryWithoutImages`, and set `reloadRequested = true` (the next frame's `reload()` then
loads without images because `imagesRefused` is true — so in `reload()` do **not** reset `imagesRefused` when
`reloadRequested` came from here: add a `boolean keepImagesRefused` flag set here and consumed by `reload()`).

- [ ] **Step 3: Build and check the route**

`./gradlew build`. Back up `afterglow.json`. Check with the voxel test pack by making an image too large: in the
copy in `run/shaderpacks/afterglow-voxel-test/shaders/shaders.properties` change `voxel_img`'s size to
`4096 4096 4096`, run `run4.sh voxel-big vulkan afterglow-voxel-test 'without its own images'`.
Expected: the log line `runs without its own images: image voxel_img is 4096x4096x4096 r16ui, larger than ...`
(or the memory reason), the game keeps running, chat shows the note, the frame shows the world without the squares.
Restore the size and `afterglow.json`.

- [ ] **Step 4: Commit**

```bash
git add src/main/java/dev/afterglow/mod/PackManager.java src/main/java/dev/afterglow/mod/PassRunner.java
git commit -m "Run a pack without its own images when they cannot be made or used"
```

---

### Task 9: Complementary's colored lighting, checked, and the README

**Files:**
- Modify: `README.md`
- (No code unless a check fails; a failing check goes through superpowers:systematic-debugging and gets its own
  commit with a test.)

- [ ] **Step 1: Compile Complementary as the mod will, without the game**

```bash
AFTERGLOW_REAL_PACK=run/shaderpacks/ComplementaryReimagined_r5.9.3.zip AFTERGLOW_REAL_OPTIONS="COLORED_LIGHTING=192" \
  ./gradlew :core:test --tests '*RealPackCompile*' --rerun
```

Expected: PASS; the output (in `core/build/test-results/test/TEST-dev.afterglow.core.RealPackCompile.xml`)
lists `images: [voxel_img, floodfill_img, floodfill_img_copy]` and `compute: [shadowcomp]`. Repeat with
`COLORED_LIGHTING=128`, `256`, and `COLORED_LIGHTING=192,RAIN_PUDDLES=2` (adds `puddle_img`). Then with
`COLORED_LIGHTING=256,WORLD_SPACE_REFLECTIONS=1`: expected to FAIL on the storage buffer blocks (this is the
Ultra case the failure route handles); note the error text.

- [ ] **Step 2: The scene, at midnight, with coloured lights**

Back up `afterglow.json`. With `EXTRA='"options": {"COLORED_LIGHTING": "192"}'` run

```bash
.superpowers/sdd/shot.sh cl-192 vulkan ComplementaryReimagined_r5.9.3.zip '' 25 \
  "-Dafterglow.screenshotCommand='time set midnight;tp @s ~ ~ ~ 180 15;setblock ^-2 ^ ^3 glowstone;setblock ^ ^ ^3 soul_torch;setblock ^2 ^ ^3 sea_lantern;setblock ^4 ^ ^3 redstone_lamp[lit=true];save-all flush' \
   -Dafterglow.screenshotCleanup='setblock ^-2 ^ ^3 air;setblock ^ ^ ^3 air;setblock ^2 ^ ^3 air;setblock ^4 ^ ^3 air;time set noon;save-all flush' \
   -Dafterglow.screenshotCompare=true"
```

Look at `run/screenshots/afterglow-auto-cl-192.png` and compare it with `-off`.
Expected: warm light around the glowstone and lamp, blue-green around the soul torch and sea lantern, spreading
over the ground; the log has `Made the pack's 3 images` and no Vulkan errors. Then the same with Iris on OpenGL as
the reference: copy Sodium, Iris and Fabric API from `run/mods-spike/` into `run/mods/`, write
`COLORED_LIGHTING=192` into `run/shaderpacks/ComplementaryReimagined_r5.9.3.zip.txt`, run
`shot.sh cl-192-iris opengl ComplementaryReimagined_r5.9.3.zip` with the same commands. Compare the two pictures
side by side (crop with Python/Pillow). Then, with Sodium and Iris still in `run/mods/`, run the Vulkan shot again
as `cl-192-sodium` (Afterglow runs the pack Iris chose). Empty `run/mods/`, remove the `.txt` if it was not there
before.

- [ ] **Step 3: Sizes, the Ultra profile and frame time**

- `COLORED_LIGHTING=128` and `256`: one shot each; expected colored lighting in both.
- `COLORED_LIGHTING=1024`: expected either colored lighting (a card with room for 4.6 GiB) or the chat note naming
  the memory, the game running on. Record which.
- Ultra profile (`COLORED_LIGHTING=256`, `WORLD_SPACE_REFLECTIONS=1`): expected the chat note
  "without its own images ... storage buffers ...", the pack running as at High.
- Frame time: `-Dafterglow.frameTimes=true` back to back, colored lighting off vs 128 vs 256, second log window of
  each; record the numbers.
- OpenGL with `COLORED_LIGHTING=192`: expected the pack loads as before (no colored lighting), warnings about the
  images in the log only.
- BSL and `afterglow-shadow-test`: one Vulkan shot each, expected unchanged from before this slice.

Restore `afterglow.json`.

- [ ] **Step 4: README**

In `README.md`:
- In the opening status paragraph, add: on Vulkan, a pack's own images (`image.NAME` in `shaders.properties`, 2D,
  3D and screen-relative) can be written from its shadow, gbuffer and compute programs and read everywhere, and
  its `shadowcomp` compute programs run after the shadow pass; `at_midBlock` is provided for terrain;
  `iris.features.required/optional` are read and `IRIS_FEATURE_CUSTOM_IMAGES` is defined where images work.
- In "Trying real packs" (or the section that lists Complementary's differences): Complementary's colored lighting
  works on Vulkan at Very High and with `COLORED_LIGHTING` set by hand; the memory each size takes (18 bytes a
  voxel: r16ui 2 + two rgba16f flood-fill images 8 each): 128 → 18 MiB, 192 → 61 MiB, 256 → 144 MiB,
  384 → 486 MiB, 512 → 1152 MiB, 768 → 2592 MiB, 1024 → 4608 MiB; the Ultra and Complementary profiles run without it until storage buffers are
  supported; nothing of this on OpenGL; what the chat says when the images do not fit.
- Under "Requirements", note that colored lighting needs a Vulkan device with `vertexPipelineStoresAndAtomics`,
  `fragmentStoresAndAtomics` and `shaderStorageImageExtendedFormats` (all current desktop cards).

- [ ] **Step 5: Run everything once more and commit**

Run: `./gradlew :core:test && ./gradlew build`
Expected: all tests pass; build succeeds.

```bash
git add README.md
git commit -m "Say what a pack's own images and compute programs do, and what colored lighting costs"
```

- [ ] **Step 6: Notes for the next session**

Update the memory file `afterglow-dev-environment.md` with: slice 28's branch and state, the commands of step 1
and the scene of step 2, the frame times recorded, and whether 1024 fitted on this card.
