# Afterglow Slice 2 (Gbuffer Plumbing) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A pack's `gbuffers_terrain` and `gbuffers_entities` programs draw opaque terrain and entities into the pack's buffers on Minecraft 26.3 (Vulkan and OpenGL), and its `composite`/`final` programs read them.

**Architecture:** `core` learns to pick and rewrite gbuffer programs against vanilla's vertex data. The mod redirects the one call that opens vanilla's main pass so it also attaches the pack's extra buffers, and hooks the one function every draw uses to resolve its pipeline so that, while that pass is open, each pipeline is swapped for a variant: the pack's program for terrain and entity pipelines, vanilla's own shaders with the extra targets write-masked for everything else.

**Tech Stack:** Java 25 bytecode built with JDK 26, Gradle 9.7.1, Fabric Loom 1.18-SNAPSHOT, Fabric Loader 0.19.5, Minecraft 26.3 (`com.mojang.renderpearl.api`), Mixin, JOML, LWJGL shaderc 3.4.3, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-10-afterglow-slice2-gbuffers-design.md` (read its "Amendments" section; it overrides the body where they differ).

## Global Constraints

- Minecraft 26.3, Fabric only. No Fabric API, no native code, no new libraries.
- Packages: `dev.afterglow.core` has no game imports; game code lives in `dev.afterglow.mod`.
- Rendering uses `com.mojang.renderpearl.api` and `com.mojang.blaze3d` types only. No `org.lwjgl.vulkan` or `org.lwjgl.opengl`.
- A failing pack never crashes the game: every failure ends with the pack off and vanilla rendering.
- A pack with no `gbuffers_*` programs behaves exactly as in slice 1.
- Vanilla keeps submitting every draw itself, including the multi-draw-indirect terrain path. The mod never redraws geometry.
- The mod's render path allocates nothing per frame in steady state.
- Performance budget: a pass-through gbuffer pack stays within 5% of vanilla average frame time on Vulkan. A miss is reported to the user, who decides; it is never waved through.
- Build with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`. Core tests: `./gradlew :core:test`. Everything: `./gradlew :core:test build`.
- Write Java and Python helper files with the Write tool, not shell heredocs: this machine's Git Bash mangles backslashes and apostrophes in long heredocs.
- Commit after every task. End every commit message with the attribution lines used in this repository's existing commits.

## Facts verified in the running game (branch `spike/slice2-experiments`, never merge it)

- `@Redirect` on `LevelRenderer.lambda$addMainPass$0`, targeting `CommandEncoder.createRenderPass(Supplier, GpuTextureView, Optional, GpuTextureView, OptionalDouble)`, applies and can open the pass with extra colour attachments via `RenderPassDescriptor.builder(label).withColorAttachment(view, clear)...withDepthAttachment(view, clear).build()`.
- A subclass of `RenderPipeline` can call its protected constructor `(Identifier, Map<ShaderType, Identifier>, ShaderDefines, Collection<BindGroupLayout>, ColorTargetState[], DepthStencilState, PolygonMode, boolean cull, VertexFormat[], PrimitiveTopology, int pushConstantSize, int sortKey)` with values from the original's getters.
- `@Inject(HEAD, cancellable)` on static `RenderSystem.getCompiledPipeline(RenderPipeline)` can return a different `CompiledRenderPipeline`.
- Vanilla's shader source is the private field `shaderSource` of `PipelineCache`; the caches are the private static fields `currentPipelineCache` and `fallbackPipelineCache` of `RenderSystem`. `@Accessor` mixins on both work. `git show spike/slice2-experiments:src/main/java/dev/afterglow/mod/mixin/RenderSystemAccessor.java` and `...PipelineCacheAccessor.java` are the working accessors.
- A second colour target declared `new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_NONE)` lets unmodified vanilla shaders draw in a two-attachment pass on both backends.
- The pass stays open through `executeSolid` and `executeClassicTransparency`; `executeOit` runs after it closes.
- Vanilla terrain vertex inputs, uniform blocks and include names are quoted in the spec's "Facts" section.

## Deviations from the spec body (all recorded in its Amendments)

- `DrawKind` is `TERRAIN` and `ENTITY` only. Block entities share entity pipelines and run `gbuffers_entities`; `gbuffers_block` is deferred.
- The gbuffer pass always uses the game's main colour texture as attachment 0. "Aliasing" therefore only affects the composite stage: no copy is made unless `final` reads `colortex0` when no composite program has written it.
- In gbuffer programs only the samplers `texture`/`gtexture`/`tex` and `lightmap` are supported. Any other sampler used there is a pack error.

## Review Focus

1. A pack with `gbuffers_terrain.fsh` but no `.vsh` must fail with a clear error, not a null pointer. Test in Task 1.
2. A pack sampler named `texture` must survive the `texture2D` → `texture` rename (`texture2D(texture, uv)`). Test in Task 2.
3. `attribute` declarations in comma lists, and ones vanilla has no data for (`mc_Entity`, `at_tangent`), must compile and read as zero. Test in Task 2.
4. A gbuffer program whose `DRAWBUFFERS` skips a buffer (`/* DRAWBUFFERS:02 */`) must write each output to the right attachment slot. Test in Task 2 and Task 3.
5. The terrain program must compile in both of vanilla's forms: with and without `MULTIDRAW_TERRAIN`, and with `ALPHA_CUTOUT`. Test in Task 3.

## File Structure

```
core/src/main/java/dev/afterglow/core/
  DrawKind.java           TERRAIN, ENTITY
  ProgramSelector.java    fallback chains
  VertexLayout.java       per-kind vertex and fragment preludes
  IncludeExpander.java    expands #include <minecraft:x> for validation only
  ShaderPack.java         (modify) + gbufferPrograms
  ShaderPackLoader.java   (modify) finds gbuffers_* programs
  GlslRewriter.java       (modify) gbuffer mode
  PackCompiler.java       (modify) compileGbuffers
core/src/test/java/dev/afterglow/core/
  ProgramSelectorTest.java, GbufferRewriteTest.java, GbufferCompileTest.java, VanillaStandIns.java
testpacks/afterglow-gbuffers-test/shaders/   bands: albedo, normals, lightmap
testpacks/afterglow-passthrough/shaders/     reproduces vanilla colour
src/main/java/dev/afterglow/mod/
  GbufferPass.java        opens the main pass with extra attachments; holds the active runner
  PipelineVariants.java   builds, caches and serves pipeline variants
  VanillaMapping.java     vanilla pipeline -> DrawKind
  FrameTimer.java         optional frame-time log for the budget
  PassRunner.java         (modify) beginFrame, attachments, composite aliasing
  PackManager.java        (modify) beforeLevel
  mixin/LevelRendererMixin.java     (modify) HEAD hook, redirect, pass-closed hooks
  mixin/RenderSystemMixin.java      variant lookup
  mixin/FrontendRenderPassMixin.java binds the mod's uniform block
  mixin/RenderSystemAccessor.java, PipelineCacheAccessor.java
```

---

### Task 1: Draw kinds, program selection and gbuffer program discovery

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/DrawKind.java`, `ProgramSelector.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`, `ShaderPackLoader.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackLoadingTest.java`
- Test: `core/src/test/java/dev/afterglow/core/ProgramSelectorTest.java`

**Interfaces:**
- Produces:
  - `enum DrawKind { TERRAIN, ENTITY }`
  - `ProgramSelector.select(DrawKind kind, Set<String> available)` returning `Optional<String>`.
  - `ProgramSelector.GBUFFER_NAMES`: `List<String>` of `gbuffers_terrain`, `gbuffers_entities`, `gbuffers_textured_lit`, `gbuffers_textured`, `gbuffers_basic`.
  - `ShaderPack(String name, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms)`. `programs` may now be empty when `gbufferPrograms` is not.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/ProgramSelectorTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ProgramSelectorTest {
    @Test
    void picksTheSpecificProgramFirst() {
        Set<String> all = Set.copyOf(ProgramSelector.GBUFFER_NAMES);
        assertEquals(Optional.of("gbuffers_terrain"), ProgramSelector.select(DrawKind.TERRAIN, all));
        assertEquals(Optional.of("gbuffers_entities"), ProgramSelector.select(DrawKind.ENTITY, all));
    }

    @Test
    void fallsBackThroughTheTexturedChain() {
        assertEquals(Optional.of("gbuffers_textured_lit"),
            ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_textured_lit", "gbuffers_basic")));
        assertEquals(Optional.of("gbuffers_textured"),
            ProgramSelector.select(DrawKind.ENTITY, Set.of("gbuffers_textured", "gbuffers_basic")));
        assertEquals(Optional.of("gbuffers_basic"), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_basic")));
    }

    @Test
    void terrainNeverUsesTheEntityProgramAndTheReverse() {
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.TERRAIN, Set.of("gbuffers_entities")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.ENTITY, Set.of("gbuffers_terrain")));
    }

    @Test
    void nothingAvailableMeansVanilla() {
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.ENTITY, Set.of("composite", "final")));
    }
}
```

In `PackLoadingTest.java`, replace the body of `packWithNoProgramsIsAnError` (a pack holding only `gbuffers_terrain.fsh` is no longer "no programs") and add three tests before the closing brace:

```java
    @Test
    void packWithNoProgramsIsAnError() throws Exception {
        write(tmp, "shaders/shadow.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> ShaderPackLoader.load("p", files));
            assertTrue(e.getMessage().contains("no composite, final or gbuffers"), e.getMessage());
        }
    }

    @Test
    void findsGbufferProgramsAlongsideCompositePrograms() throws Exception {
        write(tmp, "shaders/final.fsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_terrain.vsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_water.vsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_water.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("final"), pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
            assertEquals(List.of("gbuffers_terrain"),
                pack.gbufferPrograms().stream().map(ShaderPack.ProgramSource::name).toList());
            assertNotNull(pack.gbufferPrograms().get(0).vertex());
        }
    }

    @Test
    void aPackWithOnlyGbufferProgramsIsValid() throws Exception {
        write(tmp, "shaders/gbuffers_basic.vsh", "void main() {}\n");
        write(tmp, "shaders/gbuffers_basic.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertTrue(pack.programs().isEmpty());
            assertEquals(1, pack.gbufferPrograms().size());
        }
    }

    @Test
    void gbufferProgramMissingAStageIsAPackError() throws Exception {
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() {}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> ShaderPackLoader.load("p", files));
            assertTrue(e.getMessage().contains("gbuffers_terrain.vsh"), e.getMessage());
        }
        write(tmp, "shaders/gbuffers_terrain.vsh", "void main() {}\n");
        java.nio.file.Files.delete(tmp.resolve("shaders/gbuffers_terrain.fsh"));
        try (PackFiles files = PackFiles.open(tmp)) {
            PackException e = assertThrows(PackException.class, () -> ShaderPackLoader.load("p", files));
            assertTrue(e.getMessage().contains("gbuffers_terrain.fsh"), e.getMessage());
        }
    }
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `ProgramSelector`, `DrawKind`, `gbufferPrograms`.

- [ ] **Step 3: Implement**

`DrawKind.java`:

```java
package dev.afterglow.core;

/** The kinds of draw a pack's gbuffer program can serve. Solid and cutout differ only by a shader define. */
public enum DrawKind {
    TERRAIN,
    ENTITY
}
```

`ProgramSelector.java`:

```java
package dev.afterglow.core;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class ProgramSelector {
    /** Every gbuffer program name this slice can load. */
    public static final List<String> GBUFFER_NAMES = List.of(
        "gbuffers_terrain", "gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");

    private static final List<String> SHARED = List.of("gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");

    private ProgramSelector() {}

    /** The pack program that draws this kind, or empty when vanilla's shaders should be used. */
    public static Optional<String> select(DrawKind kind, Set<String> available) {
        String specific = kind == DrawKind.TERRAIN ? "gbuffers_terrain" : "gbuffers_entities";
        if (available.contains(specific)) {
            return Optional.of(specific);
        }
        return SHARED.stream().filter(available::contains).findFirst();
    }
}
```

Replace `ShaderPack.java` with:

```java
package dev.afterglow.core;

import java.util.List;

public record ShaderPack(String name, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms) {
    /** vertex is null when a composite or final program has no .vsh. Gbuffer programs always have both. */
    public record ProgramSource(String name, ResolvedSource vertex, ResolvedSource fragment) {}
}
```

In `ShaderPackLoader.load`, replace everything from `if (programs.isEmpty()) {` to the end of the method with:

```java
        List<ShaderPack.ProgramSource> gbuffers = new ArrayList<>();
        for (String program : ProgramSelector.GBUFFER_NAMES) {
            String vertexPath = "shaders/" + program + ".vsh";
            String fragmentPath = "shaders/" + program + ".fsh";
            boolean hasVertex = files.read(vertexPath).isPresent();
            boolean hasFragment = files.read(fragmentPath).isPresent();
            if (!hasVertex && !hasFragment) {
                continue;
            }
            if (!hasVertex || !hasFragment) {
                throw new PackException("gbuffer programs need both stages; missing "
                    + (hasVertex ? fragmentPath : vertexPath), null, 0);
            }
            gbuffers.add(new ShaderPack.ProgramSource(program, IncludeResolver.resolve(files, vertexPath),
                IncludeResolver.resolve(files, fragmentPath)));
        }
        if (programs.isEmpty() && gbuffers.isEmpty()) {
            throw new PackException("pack has no composite, final or gbuffers programs Afterglow can run", null, 0);
        }
        return new ShaderPack(name, List.copyOf(programs), List.copyOf(gbuffers));
    }
```

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (74 from slice 1, with one changed, plus 7 new = 81).

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add draw kinds, program selection and gbuffer program discovery"
```

---

### Task 2: Gbuffer mode in the GLSL rewriter

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/VertexLayout.java`
- Modify: `core/src/main/java/dev/afterglow/core/GlslRewriter.java`
- Test: `core/src/test/java/dev/afterglow/core/GbufferRewriteTest.java`

**Interfaces:**
- Consumes: `DrawKind`, `GlslRewriter.rewrite`, `GlslRewriter.Varyings`.
- Produces:
  - `VertexLayout.of(DrawKind)`; `String vertexPrelude()`; `String fragmentEpilogue()`.
  - `GlslRewriter.rewriteGbuffer(String source, Stage stage, VertexLayout layout, int[] outputLocations, Varyings upstream)` returning `Result`. `outputLocations[i]` is the attachment slot `gl_FragData[i]` writes to; an `i` past the end of the array is not a real output.
  - In the result, pack samplers `texture`, `gtexture` and `tex` appear as `Sampler0`, and `lightmap` as `Sampler2`.
- The existing three-argument and four-argument `rewrite` methods keep their behaviour.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/GbufferRewriteTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Result;
import dev.afterglow.core.GlslRewriter.Stage;
import dev.afterglow.core.GlslRewriter.Varyings;
import java.util.List;
import org.junit.jupiter.api.Test;

class GbufferRewriteTest {
    static final VertexLayout TERRAIN = VertexLayout.of(DrawKind.TERRAIN);
    static final VertexLayout ENTITY = VertexLayout.of(DrawKind.ENTITY);

    static Result vert(VertexLayout layout, String src) throws PackException {
        return GlslRewriter.rewriteGbuffer(src, Stage.VERTEX, layout, new int[0], Varyings.NONE);
    }

    static Result frag(String src, int... outputLocations) throws PackException {
        return GlslRewriter.rewriteGbuffer(src, Stage.FRAGMENT, TERRAIN, outputLocations, Varyings.NONE);
    }

    static String body(Result r) {
        return r.source().substring(r.source().indexOf("#line 1\n") + "#line 1\n".length());
    }

    @Test
    void terrainVertexReadsVanillaAttributesAndBlocks() throws Exception {
        Result r = vert(TERRAIN, "void main() { gl_Position = ftransform(); }");
        String s = r.source();
        assertTrue(s.contains("#include <minecraft:terrainglobals.glsl>"));
        assertTrue(s.contains("layout(location = 0) in vec3 Position;"));
        assertTrue(s.contains("layout(location = 3) in ivec2 UV2;"));
        assertTrue(s.contains("#ifdef MULTIDRAW_TERRAIN"));
        assertTrue(s.contains("ChunkPosition - CameraBlockPos"));
        assertTrue(body(r).contains("gl_Position = afterglow_ftransform();"));
    }

    @Test
    void entityVertexHasARealNormalAndTerrainAConstantOne() throws Exception {
        String src = "varying vec3 n;\nvoid main() { n = gl_NormalMatrix * gl_Normal; gl_Position = ftransform(); }";
        Result e = vert(ENTITY, src);
        assertTrue(e.source().contains("layout(location = 5) in vec3 Normal;"));
        assertTrue(e.source().contains("#define afterglow_Normal Normal"));
        assertTrue(body(e).contains("n = afterglow_NormalMatrix * afterglow_Normal;"));
        Result t = vert(TERRAIN, src);
        assertTrue(t.source().contains("#define afterglow_Normal vec3(0.0, 1.0, 0.0)"));
        assertFalse(t.source().contains(" in vec3 Normal;"));
    }

    @Test
    void legacyMatricesAndTexCoordsAreMapped() throws Exception {
        Result r = vert(TERRAIN, "varying vec2 uv; varying vec2 lm;\nvoid main() {\n"
            + "uv = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;\nlm = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;\n"
            + "gl_Position = gl_ProjectionMatrix * gl_ModelViewMatrix * gl_Vertex; vec4 c = gl_Color; }");
        String b = body(r);
        assertTrue(b.contains("afterglow_TextureMatrix[0] * afterglow_MultiTexCoord0"));
        assertTrue(b.contains("afterglow_TextureMatrix[1] * afterglow_MultiTexCoord1"));
        assertTrue(b.contains("afterglow_Projection * afterglow_ModelView * afterglow_Vertex"));
        assertTrue(b.contains("vec4 c = afterglow_Color;"));
        assertTrue(r.source().contains("#define afterglow_ModelView ModelViewMat"));
        assertTrue(r.source().contains("#define afterglow_Projection ProjMat"));
    }

    @Test
    void attributesVanillaHasNoDataForReadAsZero() throws Exception {
        Result r = vert(TERRAIN, "attribute vec4 mc_Entity;\nattribute vec4 at_tangent, mc_midTexCoord;\n"
            + "void main() { float id = mc_Entity.x; gl_Position = ftransform(); }");
        String b = body(r);
        assertTrue(b.contains("vec4 mc_Entity = vec4(0);"), b);
        assertTrue(b.contains("vec4 at_tangent = vec4(0);"), b);
        assertTrue(b.contains("vec4 mc_midTexCoord = vec4(0);"), b);
        assertFalse(b.contains("in vec4 mc_Entity"));
        assertTrue(b.split("\n", -1)[2].contains("void main()"), "line count must be preserved");
    }

    @Test
    void packSamplersAreRenamedToVanillaOnes() throws Exception {
        Result r = frag("uniform sampler2D texture;\nuniform sampler2D lightmap;\nvarying vec2 uv;\n"
            + "void main() { gl_FragData[0] = texture2D(texture, uv) * texture2D(lightmap, uv); }", 0);
        String b = body(r);
        assertTrue(b.contains("uniform sampler2D Sampler0;"), b);
        assertTrue(b.contains("uniform sampler2D Sampler2;"), b);
        assertTrue(b.contains("texture(Sampler0, uv) * texture(Sampler2, uv)"), b);
        assertEquals(List.of("Sampler0", "Sampler2"), r.samplers());
    }

    @Test
    void gtextureAndTexAreAlsoTheBlockAtlas() throws Exception {
        assertTrue(body(frag("uniform sampler2D gtexture;\nvoid main() { gl_FragData[0] = texture2D(gtexture, vec2(0.0)); }", 0))
            .contains("texture(Sampler0, vec2(0.0))"));
        assertTrue(body(frag("uniform sampler2D tex;\nvoid main() { gl_FragData[0] = texture2D(tex, vec2(0.0)); }", 0))
            .contains("texture(Sampler0, vec2(0.0))"));
    }

    @Test
    void outputsGoToTheirAttachmentSlots() throws Exception {
        // DRAWBUFFERS:02 with attachments {0,1,2}: gl_FragData[0] -> slot 0, gl_FragData[1] -> slot 2.
        Result r = frag("void main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }", 0, 2);
        assertTrue(r.source().contains("layout(location = 0) out vec4 afterglow_out0;\n"));
        assertTrue(r.source().contains("layout(location = 2) out vec4 afterglow_out1;\n"));
    }

    @Test
    void outputPastTheDeclaredBuffersIsAPlainVariable() throws Exception {
        Result r = frag("void main() { gl_FragData[0] = vec4(1.0); gl_FragData[3] = vec4(0.5); }", 0);
        assertTrue(r.source().contains("\nvec4 afterglow_out3;\n"));
    }

    @Test
    void fragmentMainIsWrappedWithVanillaAlphaCutout() throws Exception {
        Result r = frag("void main() { gl_FragData[0] = vec4(1.0); }", 0);
        assertTrue(body(r).contains("void afterglow_main() { afterglow_out0 = vec4(1.0); }"), body(r));
        String tail = r.source().substring(r.source().lastIndexOf("void main()"));
        assertTrue(tail.contains("afterglow_main();"));
        assertTrue(tail.contains("#ifdef ALPHA_CUTOUT"));
        assertTrue(tail.contains("if (afterglow_out0.a < ALPHA_CUTOUT) discard;"));
    }

    @Test
    void varyingsStillGetMatchingLocations() throws Exception {
        Result v = vert(ENTITY, "varying vec2 uv;\nvarying vec3 n;\nvoid main() { gl_Position = ftransform(); }");
        Result f = GlslRewriter.rewriteGbuffer("varying vec3 n;\nvarying vec2 uv;\nvoid main() { gl_FragData[0] = vec4(n, uv.x); }",
            Stage.FRAGMENT, ENTITY, new int[] {0}, v.varyings());
        assertTrue(body(v).contains("layout(location = 0) out vec2 uv;"));
        assertTrue(body(f).contains("layout(location = 1) in vec3 n;"));
        assertTrue(body(f).contains("layout(location = 0) in vec2 uv;"));
    }

    @Test
    void compositeRewritingIsUnchanged() throws Exception {
        Result r = GlslRewriter.rewrite("uniform sampler2D colortex0;\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(0.0)); }",
            Stage.FRAGMENT, 1);
        assertTrue(body(r).contains("void main()"));
        assertFalse(r.source().contains("afterglow_main"));
        assertEquals(List.of("colortex0"), r.samplers());
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `VertexLayout` and `rewriteGbuffer`.

- [ ] **Step 3: Write `VertexLayout`**

`VertexLayout.java`:

```java
package dev.afterglow.core;

/**
 * What a pack's gbuffer program can read for one kind of draw: vanilla's vertex attributes and uniform
 * blocks, exposed under the names the rewriter maps legacy built-ins to.
 */
public record VertexLayout(DrawKind kind, String vertexPrelude, String fragmentEpilogue) {
    /** Lightmap coordinates arrive as 0..240 integers; legacy packs expect this matrix to scale them to 0..1. */
    private static final String SHARED = """
        #define afterglow_Color Color
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2), 0.0, 1.0)
        #define afterglow_ModelView ModelViewMat
        #define afterglow_Projection ProjMat
        #define afterglow_MVP (ProjMat * ModelViewMat)
        #define afterglow_NormalMatrix mat3(ModelViewMat)
        #define afterglow_ftransform() (afterglow_MVP * afterglow_Vertex)
        const mat4 afterglow_TextureMatrix[2] = mat4[2](mat4(1.0),
            mat4(1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0 / 32.0, 1.0 / 32.0, 0.0, 1.0));
        """;

    private static final String TERRAIN = """
        #include <minecraft:globals.glsl>
        #include <minecraft:projection.glsl>
        #include <minecraft:terrainglobals.glsl>
        #ifndef MULTIDRAW_TERRAIN
        #include <minecraft:chunksection.glsl>
        #endif
        layout(location = 0) in vec3 Position;
        layout(location = 1) in vec4 Color;
        layout(location = 2) in vec2 UV0;
        layout(location = 3) in ivec2 UV2;
        #ifdef MULTIDRAW_TERRAIN
        layout(location = 4) in ivec3 ChunkPosition;
        layout(location = 5) in float ChunkVisibility;
        #endif
        #define afterglow_Vertex vec4(Position + vec3(ChunkPosition - CameraBlockPos) + CameraOffset, 1.0)
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        """ + SHARED;

    private static final String ENTITY = """
        #include <minecraft:dynamictransforms.glsl>
        #include <minecraft:projection.glsl>
        layout(location = 0) in vec3 Position;
        layout(location = 1) in vec4 Color;
        layout(location = 2) in vec2 UV0;
        layout(location = 3) in ivec2 UV1;
        layout(location = 4) in ivec2 UV2;
        layout(location = 5) in vec3 Normal;
        #define afterglow_Vertex vec4(Position, 1.0)
        #define afterglow_Normal Normal
        """ + SHARED;

    /** Runs the pack's main, then applies the alpha test vanilla does for cutout pipelines. */
    private static final String EPILOGUE = """

        void main() {
            afterglow_main();
        #ifdef ALPHA_CUTOUT
            if (afterglow_out0.a < ALPHA_CUTOUT) discard;
        #endif
        }
        """;

    public static VertexLayout of(DrawKind kind) {
        return new VertexLayout(kind, kind == DrawKind.TERRAIN ? TERRAIN : ENTITY, EPILOGUE);
    }
}
```

- [ ] **Step 4: Extend `GlslRewriter`**

All edits are in `GlslRewriter.java`.

(a) Give the legacy matrices names that both modes share. In `VERTEX_ONLY`, replace the three entries for `gl_ModelViewProjectionMatrix`, `gl_ProjectionMatrix` and `gl_ModelViewMatrix` with:

```java
        Map.entry("gl_ModelViewProjectionMatrix", "afterglow_MVP"), Map.entry("gl_ProjectionMatrix", "afterglow_Projection"),
        Map.entry("gl_ModelViewMatrix", "afterglow_ModelView"), Map.entry("gl_NormalMatrix", "afterglow_NormalMatrix"),
        Map.entry("gl_Normal", "afterglow_Normal"), Map.entry("gl_MultiTexCoord1", "afterglow_MultiTexCoord1"),
```

and in `VERTEX_PRELUDE` (the full-screen prelude) replace the line `#define afterglow_Identity mat4(1.0)` with:

```
        #define afterglow_ModelView mat4(1.0)
        #define afterglow_Projection afterglow_MVP
        #define afterglow_NormalMatrix mat3(1.0)
        #define afterglow_Normal vec3(0.0, 0.0, 1.0)
        #define afterglow_MultiTexCoord1 vec4(1.0)
```

(A full-screen pass has no model-view transform, so the old behaviour, projection times identity, is kept.)

(b) Add the alias table next to `COMMON`:

```java
    /** Legacy names for vanilla's block atlas and lightmap samplers, used by gbuffer programs. */
    private static final Map<String, String> GBUFFER_SAMPLERS = Map.of(
        "texture", "Sampler0", "gtexture", "Sampler0", "tex", "Sampler0", "lightmap", "Sampler2");
```

(c) Replace the two public `rewrite` methods' bodies so they delegate to one private method, and add `rewriteGbuffer`:

```java
    public static Result rewrite(String source, Stage stage, int drawBufferCount) throws PackException {
        return rewrite(source, stage, drawBufferCount, Varyings.NONE);
    }

    /** upstream holds the locations the vertex stage chose; a fragment stage must reuse them by name. */
    public static Result rewrite(String source, Stage stage, int drawBufferCount, Varyings upstream)
            throws PackException {
        int[] locations = new int[drawBufferCount];
        for (int i = 0; i < drawBufferCount; i++) {
            locations[i] = i;
        }
        return rewrite(source, stage, null, locations, upstream);
    }

    /** Rewrites a gbuffer program stage against vanilla's vertex data for one kind of draw. */
    public static Result rewriteGbuffer(String source, Stage stage, VertexLayout layout, int[] outputLocations,
                                        Varyings upstream) throws PackException {
        return rewrite(source, stage, layout, outputLocations, upstream);
    }

    private static Result rewrite(String source, Stage stage, VertexLayout layout, int[] outputLocations,
                                  Varyings upstream) throws PackException {
```

The private method's body is the existing body of the four-argument `rewrite`, with these changes:

1. At the top of the first loop's `Kind.IDENT` branch, before the `gl_FragData` check, add the gbuffer-only renames:

```java
                if (layout != null) {
                    String alias = GBUFFER_SAMPLERS.get(t.text());
                    // `texture` is also the modern sampling function: only rename it when it is not being called.
                    if (alias != null && !(t.text().equals("texture") && nextIsPunct(tokens, i, "("))) {
                        tokens.set(i, new Token(Kind.IDENT, alias));
                        continue;
                    }
                    if (stage == Stage.FRAGMENT && t.text().equals("main") && nextIsPunct(tokens, i, "(")) {
                        tokens.set(i, new Token(Kind.IDENT, "afterglow_main"));
                        continue;
                    }
                }
```

2. Replace the line `Varyings varyings = locateVaryings(tokens, stage == Stage.VERTEX ? "out" : "in", upstream);` with:

```java
        if (layout != null && stage == Stage.VERTEX) {
            zeroAttributes(tokens);
        }
        Varyings varyings = locateVaryings(tokens, stage == Stage.VERTEX ? "out" : "in", upstream);
```

3. In the header section, replace `header.append(VERTEX_PRELUDE);` with `header.append(layout == null ? VERTEX_PRELUDE : layout.vertexPrelude());`, and replace the output loop's condition and location:

```java
            for (int output : outputs) {
                if (output < outputLocations.length) {
                    header.append("layout(location = ").append(outputLocations[output]).append(") out vec4 afterglow_out")
                        .append(output).append(";\n");
                } else {
                    header.append("vec4 afterglow_out").append(output).append(";\n");
                }
            }
```

4. A gbuffer fragment stage always needs `afterglow_out0` for the epilogue. Directly before the `for (int output : outputs)` loop add:

```java
            if (layout != null) {
                outputs.add(0);
            }
```

5. Replace the final `return` with:

```java
        String body = GlslLexer.join(tokens);
        if (layout != null && stage == Stage.FRAGMENT) {
            body = body + layout.fragmentEpilogue();
        }
        return new Result(header + body, List.copyOf(samplers), List.copyOf(unknown), usesBlock, varyings);
```

(d) Add the two helpers next to `isPunct`:

```java
    /** True when the next token that is not space or a comment is the given punctuation. */
    private static boolean nextIsPunct(List<Token> tokens, int index, String text) {
        for (int j = index + 1; j < tokens.size(); j++) {
            Kind k = tokens.get(j).kind();
            if (k != Kind.SPACE && k != Kind.COMMENT) {
                return isPunct(tokens.get(j), text);
            }
        }
        return false;
    }

    private static final Pattern ATTRIBUTE =
        Pattern.compile("(?m)^([ \\t]*)(?:in|attribute)\\s+((?:lowp|mediump|highp)\\s+)?(\\w+)\\s+([^;{}()]+);");

    /**
     * The pack's own vertex inputs (mc_Entity, at_tangent, ...) have no data in vanilla's vertex formats.
     * Each becomes a zero-initialised global so the program compiles and reads zero.
     */
    private static void zeroAttributes(List<Token> tokens) {
        int braces = 0;
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (isPunct(t, "{")) {
                braces++;
            } else if (isPunct(t, "}")) {
                braces--;
            }
            if (braces != 0 || t.kind() != Kind.IDENT || !t.text().equals("in")) {
                continue;
            }
            int end = i + 1;
            while (end < tokens.size() && !isPunct(tokens.get(end), ";") && !isPunct(tokens.get(end), "{")
                    && !isPunct(tokens.get(end), "(") && !isPunct(tokens.get(end), ")")) {
                end++;
            }
            if (end >= tokens.size() || !isPunct(tokens.get(end), ";")) {
                continue;
            }
            StringBuilder original = new StringBuilder();
            for (int j = i; j <= end; j++) {
                original.append(tokens.get(j).text());
            }
            Matcher m = ATTRIBUTE.matcher(original.toString().replaceAll("/\\*.*?\\*/|//[^\\n]*", " "));
            if (!m.find()) {
                continue;
            }
            String type = m.group(3);
            StringBuilder replacement = new StringBuilder();
            for (String name : m.group(4).split(",")) {
                replacement.append(type).append(' ').append(name.trim()).append(" = ").append(type).append("(0); ");
            }
            tokens.subList(i, end + 1).clear();
            tokens.add(i, new Token(Kind.SPACE, replacement.toString().stripTrailing() + blank(original.toString()).text()));
        }
    }
```

`zeroAttributes` runs after the first loop, where `attribute` has already been renamed to `in`, and before `locateVaryings`, which only looks at `out` in the vertex stage.

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (81 + 11 = 92). The slice 1 rewriter tests still pass; if `vertexBuiltInsAreReplaced` fails, edit (a) changed a name that test asserts on: update the code so the old assertions (`afterglow_ftransform`, `afterglow_TextureMatrix[0] * afterglow_MultiTexCoord0`) still hold, not the test.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Add gbuffer mode to the GLSL rewriter"
```

---

### Task 3: Compile gbuffer programs, with the two new test packs

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/IncludeExpander.java`
- Modify: `core/src/main/java/dev/afterglow/core/PackCompiler.java`
- Create: `core/src/test/java/dev/afterglow/core/VanillaStandIns.java`, `GbufferCompileTest.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackCompilerTest.java` (constructor arity only)
- Create: `testpacks/afterglow-gbuffers-test/shaders/gbuffers_terrain.vsh`, `.fsh`, `gbuffers_entities.vsh`, `.fsh`, `final.fsh`
- Create: `testpacks/afterglow-passthrough/shaders/gbuffers_terrain.vsh`, `.fsh`, `gbuffers_entities.vsh`, `.fsh`

**Interfaces:**
- Consumes: `ShaderPack.gbufferPrograms`, `ProgramSelector`, `VertexLayout`, `GlslRewriter.rewriteGbuffer`, `PassDirectives`.
- Produces:
  - `IncludeExpander.expand(String source, Map<String, String> includes)`: replaces each line `#include <minecraft:NAME>` with `includes.get(NAME)`, recursively, each file at most once.
  - `PackCompiler.GbufferProgram(DrawKind kind, String programName, String vertexSource, String fragmentSource, int[] drawBuffers, List<String> samplers, boolean usesUniformBlock)`.
  - `PackCompiler.CompiledPack(String name, List<CompiledProgram> programs, Map<Integer, BufferFormat> formats, List<String> unknownUniforms, List<GbufferProgram> gbufferPrograms, int[] gbufferTargets)`. `gbufferTargets` is ascending, starts with 0, and is `{}` when the pack has no gbuffer programs. Attachment slot `k` of the gbuffer pass is buffer `gbufferTargets[k]`.
  - `PackCompiler.compile(ShaderPack pack, Validator validator, Map<String, String> vanillaIncludes)`. The two-argument form stays and passes an empty map (valid only for packs without gbuffer programs).

- [ ] **Step 1: Write the test packs**

`testpacks/afterglow-gbuffers-test/shaders/gbuffers_terrain.vsh`:

```glsl
#version 120
attribute vec4 mc_Entity;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    normal = normalize(gl_NormalMatrix * gl_Normal) + mc_Entity.xyz;
}
```

`testpacks/afterglow-gbuffers-test/shaders/gbuffers_terrain.fsh`:

```glsl
#version 120
uniform sampler2D texture;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;

/* DRAWBUFFERS:012 */
void main() {
    vec4 albedo = texture2D(texture, texcoord) * tint;
    gl_FragData[0] = albedo;
    gl_FragData[1] = vec4(normal * 0.5 + 0.5, 1.0);
    gl_FragData[2] = vec4(lmcoord, 0.0, 1.0);
}
```

`testpacks/afterglow-gbuffers-test/shaders/gbuffers_entities.vsh`:

```glsl
#version 120
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 tint;
varying vec3 normal;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color;
    normal = normalize(gl_NormalMatrix * gl_Normal);
}
```

`testpacks/afterglow-gbuffers-test/shaders/gbuffers_entities.fsh`: a byte-for-byte copy of `gbuffers_terrain.fsh` above (`cp gbuffers_terrain.fsh gbuffers_entities.fsh`).

`testpacks/afterglow-gbuffers-test/shaders/final.fsh` (left third albedo, middle normals, right lightmap):

```glsl
#version 120
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (texcoord.x > 0.667) {
        color = texture2D(colortex2, texcoord).rgb;
    } else if (texcoord.x > 0.333) {
        color = texture2D(colortex1, texcoord).rgb;
    }
    gl_FragColor = vec4(color, 1.0);
}
```

`testpacks/afterglow-passthrough/shaders/gbuffers_terrain.vsh` and `gbuffers_entities.vsh` (identical; the lightmap is sampled here as vanilla does):

```glsl
#version 120
uniform sampler2D lightmap;
varying vec2 texcoord;
varying vec4 tint;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    vec2 lm = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    tint = gl_Color * texture2D(lightmap, lm);
}
```

`testpacks/afterglow-passthrough/shaders/gbuffers_terrain.fsh` and `gbuffers_entities.fsh` (identical):

```glsl
#version 120
uniform sampler2D texture;
varying vec2 texcoord;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = texture2D(texture, texcoord) * tint;
}
```

- [ ] **Step 2: Write the failing tests**

`core/src/test/java/dev/afterglow/core/VanillaStandIns.java` (declarations copied from the 26.3 jar's `assets/minecraft/shaders/include/`, bodies omitted):

```java
package dev.afterglow.core;

import java.util.Map;

/** Minimal copies of the vanilla include files gbuffer programs pull in, for compiling in tests. */
final class VanillaStandIns {
    static final Map<String, String> INCLUDES = Map.of(
        "globals.glsl", """
            layout(std140) uniform Globals {
                ivec3 CameraBlockPos;
                float GlintAlpha;
                vec3 CameraOffset;
                float GameTime;
                vec2 ScreenSize;
                int MenuBlurRadius;
                int UseRgss;
            };
            """,
        "projection.glsl", """
            layout(std140) uniform Projection {
                mat4 ProjMat;
            };
            """,
        "terrainglobals.glsl", """
            layout(std140) uniform TerrainUniform {
                mat4 ModelViewMat;
                ivec2 TextureSize;
            };
            """,
        "chunksection.glsl", """
            layout(std140) uniform ChunkSection {
                ivec3 ChunkPosition;
                float ChunkVisibility;
            };
            """,
        "dynamictransforms.glsl", """
            layout(std140) uniform DynamicTransforms {
                mat4 ModelViewMat;
                mat4 TextureMat;
                vec4 ColorModulator;
                vec3 ModelOffset;
            };
            """);

    private VanillaStandIns() {}
}
```

`core/src/test/java/dev/afterglow/core/GbufferCompileTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GbufferCompileTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static CompiledPack compile(String packName) throws Exception {
        Path root = Path.of(System.getProperty("afterglow.testpacks")).resolve(packName);
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load(packName, files), validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void includeExpanderInlinesEachFileOnce() {
        String out = IncludeExpander.expand("a\n#include <minecraft:x.glsl>\n#include <minecraft:x.glsl>\nb\n",
            Map.of("x.glsl", "X\n#include <minecraft:y.glsl>\n", "y.glsl", "Y\n"));
        assertEquals("a\nX\nY\n\nb\n", out);
    }

    @Test
    void theGbufferTestPackCompilesForBothKinds() throws Exception {
        CompiledPack pack = compile("afterglow-gbuffers-test");
        assertArrayEquals(new int[] {0, 1, 2}, pack.gbufferTargets());
        assertEquals(List.of(DrawKind.TERRAIN, DrawKind.ENTITY),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        GbufferProgram terrain = pack.gbufferPrograms().get(0);
        assertEquals("gbuffers_terrain", terrain.programName());
        assertArrayEquals(new int[] {0, 1, 2}, terrain.drawBuffers());
        assertEquals(List.of("Sampler0"), terrain.samplers());
        assertEquals(1, pack.programs().size());
    }

    @Test
    void terrainCompilesInEveryVanillaForm() throws Exception {
        GbufferProgram terrain = compile("afterglow-gbuffers-test").gbufferPrograms().get(0);
        for (String defines : List.of("", "#define MULTIDRAW_TERRAIN\n", "#define ALPHA_CUTOUT 0.5\n",
                "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.1\n")) {
            for (GlslRewriter.Stage stage : GlslRewriter.Stage.values()) {
                String source = stage == GlslRewriter.Stage.VERTEX ? terrain.vertexSource() : terrain.fragmentSource();
                String expanded = IncludeExpander.expand(PackCompiler.withDefines(source, defines), VanillaStandIns.INCLUDES);
                assertEquals(Optional.empty(), validator.validate(expanded, stage, "terrain"), defines + stage);
            }
        }
    }

    @Test
    void thePassthroughPackUsesOnlyTheMainTarget() throws Exception {
        CompiledPack pack = compile("afterglow-passthrough");
        assertArrayEquals(new int[] {0}, pack.gbufferTargets());
        assertTrue(pack.programs().isEmpty());
        assertEquals(List.of("Sampler2", "Sampler0"), pack.gbufferPrograms().get(0).samplers());
    }

    @Test
    void skippedDrawBuffersMapToTheRightSlots(@TempDir Path tmp) throws Exception {
        java.nio.file.Files.createDirectories(tmp.resolve("shaders"));
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_basic.vsh"), "void main() { gl_Position = ftransform(); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_basic.fsh"),
            "/* DRAWBUFFERS:03 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            CompiledPack pack = PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
            assertArrayEquals(new int[] {0, 3}, pack.gbufferTargets());
            assertEquals(2, pack.gbufferPrograms().size(), "basic serves terrain and entities");
            assertTrue(pack.gbufferPrograms().get(0).fragmentSource().contains("layout(location = 1) out vec4 afterglow_out1;"));
        }
    }

    @Test
    void gbufferCompileErrorNamesThePackFileAndLine(@TempDir Path tmp) throws Exception {
        java.nio.file.Files.createDirectories(tmp.resolve("shaders"));
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "void main() { gl_Position = ftransform(); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "void main() {\n  gl_FragData[0] = nope;\n}\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class,
                () -> PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES));
            assertEquals("shaders/gbuffers_terrain.fsh", e.file());
            assertEquals(2, e.line());
        }
    }

    @Test
    void unsupportedSamplerInAGbufferProgramIsAPackError(@TempDir Path tmp) throws Exception {
        java.nio.file.Files.createDirectories(tmp.resolve("shaders"));
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "void main() { gl_Position = ftransform(); }\n");
        java.nio.file.Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"),
            "uniform sampler2D noisetex;\nvoid main() { gl_FragData[0] = texture2D(noisetex, vec2(0.0)); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class,
                () -> PackCompiler.compile(pack, validator, VanillaStandIns.INCLUDES));
            assertTrue(e.getMessage().contains("noisetex"), e.getMessage());
        }
    }
}
```

- [ ] **Step 3: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `IncludeExpander`, `GbufferProgram`, `gbufferTargets`, `withDefines`.

- [ ] **Step 4: Implement**

`IncludeExpander.java`:

```java
package dev.afterglow.core;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Inlines vanilla's `#include <minecraft:NAME>` lines. Used only to validate a rewritten program; the
 * game resolves these includes itself when it compiles the real pipeline.
 */
public final class IncludeExpander {
    private static final Pattern INCLUDE = Pattern.compile("(?m)^[ \\t]*#include\\s+<minecraft:([^>]+)>[ \\t]*$");

    private IncludeExpander() {}

    public static String expand(String source, Map<String, String> includes) {
        return expand(source, includes, new HashSet<>());
    }

    private static String expand(String source, Map<String, String> includes, Set<String> seen) {
        Matcher m = INCLUDE.matcher(source);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String text = includes.get(name);
            String replacement;
            if (text == null) {
                replacement = m.group();
            } else if (!seen.add(name)) {
                replacement = "";
            } else {
                replacement = expand(text, includes, seen).stripTrailing();
            }
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        return m.appendTail(out).toString();
    }
}
```

In `PackCompiler.java`:

(a) Replace the `CompiledPack` record and add `GbufferProgram`:

```java
    /** One pack gbuffer program rewritten for one kind of draw. Sources still contain vanilla #include lines. */
    public record GbufferProgram(DrawKind kind, String programName, String vertexSource, String fragmentSource,
                                 int[] drawBuffers, List<String> samplers, boolean usesUniformBlock) {}

    public record CompiledPack(String name, List<CompiledProgram> programs, Map<Integer, BufferFormat> formats,
                               List<String> unknownUniforms, List<GbufferProgram> gbufferPrograms, int[] gbufferTargets) {}
```

(b) Rename the existing `compile(ShaderPack, Validator)` body into the new three-argument method, keep a two-argument overload, and compile the gbuffer programs before returning:

```java
    public static CompiledPack compile(ShaderPack pack, Validator validator) throws PackException {
        return compile(pack, validator, Map.of());
    }

    public static CompiledPack compile(ShaderPack pack, Validator validator, Map<String, String> vanillaIncludes)
            throws PackException {
```

and replace the method's final `return` with:

```java
        // Gbuffer programs: first decide the pass's attachments, then rewrite each program for each kind.
        Map<String, ShaderPack.ProgramSource> byName = new LinkedHashMap<>();
        pack.gbufferPrograms().forEach(p -> byName.put(p.name(), p));
        Map<DrawKind, ShaderPack.ProgramSource> selected = new LinkedHashMap<>();
        Map<String, PassDirectives> gbufferDirectives = new HashMap<>();
        TreeSet<Integer> targets = new TreeSet<>();
        for (DrawKind kind : DrawKind.values()) {
            Optional<String> name = ProgramSelector.select(kind, byName.keySet());
            if (name.isEmpty()) {
                continue;
            }
            ShaderPack.ProgramSource program = byName.get(name.get());
            selected.put(kind, program);
            String file = "shaders/" + program.name() + ".fsh";
            PassDirectives directives;
            try {
                directives = PassDirectives.parse(program.fragment().text());
            } catch (PackException e) {
                throw new PackException(e.getMessage(), file, 0);
            }
            gbufferDirectives.put(program.name(), directives);
            formats.putAll(directives.formats());
            for (int buffer : directives.drawBuffers()) {
                targets.add(buffer);
            }
        }
        if (!selected.isEmpty()) {
            targets.add(0);
        }
        int[] gbufferTargets = targets.stream().mapToInt(Integer::intValue).toArray();

        List<GbufferProgram> gbufferPrograms = new ArrayList<>();
        for (Map.Entry<DrawKind, ShaderPack.ProgramSource> entry : selected.entrySet()) {
            DrawKind kind = entry.getKey();
            ShaderPack.ProgramSource program = entry.getValue();
            VertexLayout layout = VertexLayout.of(kind);
            int[] drawBuffers = gbufferDirectives.get(program.name()).drawBuffers();
            int[] slots = new int[drawBuffers.length];
            for (int i = 0; i < drawBuffers.length; i++) {
                slots[i] = java.util.Arrays.binarySearch(gbufferTargets, drawBuffers[i]);
            }
            String vertexFile = "shaders/" + program.name() + ".vsh";
            String fragmentFile = "shaders/" + program.name() + ".fsh";
            GlslRewriter.Result vertex;
            GlslRewriter.Result fragment;
            try {
                vertex = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX, layout, new int[0],
                    GlslRewriter.Varyings.NONE);
            } catch (PackException e) {
                throw new PackException(e.getMessage(), vertexFile, 0);
            }
            try {
                fragment = GlslRewriter.rewriteGbuffer(program.fragment().text(), Stage.FRAGMENT, layout, slots,
                    vertex.varyings());
            } catch (PackException e) {
                throw new PackException(e.getMessage(), fragmentFile, 0);
            }
            Set<String> samplers = new LinkedHashSet<>(vertex.samplers());
            samplers.addAll(fragment.samplers());
            for (String sampler : samplers) {
                if (!sampler.equals("Sampler0") && !sampler.equals("Sampler2")) {
                    throw new PackException("sampler " + sampler + " is not supported in gbuffer programs yet",
                        fragmentFile, 0);
                }
            }
            // Validate the forms vanilla compiles: terrain with and without multi-draw, both with a cutout.
            List<String> forms = kind == DrawKind.TERRAIN
                ? List.of("#define ALPHA_CUTOUT 0.5\n", "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.5\n")
                : List.of("#define ALPHA_CUTOUT 0.5\n");
            for (String defines : forms) {
                check(validator, IncludeExpander.expand(withDefines(fragment.source(), defines), vanillaIncludes),
                    Stage.FRAGMENT, program.name(), program.fragment(), fragmentFile);
                check(validator, IncludeExpander.expand(withDefines(vertex.source(), defines), vanillaIncludes),
                    Stage.VERTEX, program.name(), program.vertex(), vertexFile);
            }
            unknown.addAll(vertex.unknownUniforms());
            unknown.addAll(fragment.unknownUniforms());
            gbufferPrograms.add(new GbufferProgram(kind, program.name(), vertex.source(), fragment.source(), drawBuffers,
                List.copyOf(samplers), vertex.usesUniformBlock() || fragment.usesUniformBlock()));
        }
        return new CompiledPack(pack.name(), List.copyOf(programs), Map.copyOf(formats), List.copyOf(unknown),
            List.copyOf(gbufferPrograms), gbufferTargets);
    }

    /** Inserts #define lines after the #version line, the way the game applies a pipeline's shader defines. */
    public static String withDefines(String source, String defines) {
        int firstLineEnd = source.indexOf('\n') + 1;
        return source.substring(0, firstLineEnd) + defines + source.substring(firstLineEnd);
    }
```

Add the imports `java.util.LinkedHashMap` and `java.util.TreeSet`. Inserting defines after line 1 does not shift pack line numbers, because the rewritten source resets them with `#line 1` before the pack's own text.

(c) In `PackCompilerTest.java` nothing constructs `CompiledPack` directly; if the compiler reports a constructor arity error there, add `List.of(), new int[0]` as the last two arguments.

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (92 + 7 = 99).
If `theGbufferTestPackCompilesForBothKinds` fails with a shaderc error, print the rewritten source for the named program and fix `GlslRewriter` or `VertexLayout`, adding a `GbufferRewriteTest` case for the construct first. Do not weaken the test packs.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Compile gbuffer programs and add the gbuffer test packs"
```

---

### Task 4: Open the main pass with the pack's buffers and serve write-masked variants

This task ports the spike. After it, a pack with gbuffer programs makes the main pass multi-target and every pipeline in it a variant, but pack programs are not used yet: the frame must look exactly like vanilla.

**Files:**
- Create: `src/main/java/dev/afterglow/mod/GbufferPass.java`, `PipelineVariants.java`, `VanillaMapping.java`
- Create: `src/main/java/dev/afterglow/mod/mixin/RenderSystemMixin.java`, `RenderSystemAccessor.java`, `PipelineCacheAccessor.java`
- Modify: `src/main/java/dev/afterglow/mod/mixin/LevelRendererMixin.java`, `src/main/resources/afterglow.mixins.json`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`, `PackManager.java`

**Interfaces:**
- Consumes: `CompiledPack.gbufferTargets()`, `CompiledPack.gbufferPrograms()`, `CompiledPack.formats()`.
- Produces:
  - `GbufferPass.active` (`static PassRunner`, null when no gbuffer pass is open); `GbufferPass.open(...)`; `GbufferPass.close()`.
  - `PipelineVariants(PassRunner runner, CompiledPack pack, int generation, GpuFormat[] formats)`; `CompiledRenderPipeline get(RenderPipeline original)` (null means "use the original"); `boolean needsUniforms(CompiledRenderPipeline)`; `void warm() throws PackException`; `close()`.
  - `VanillaMapping.kindOf(RenderPipeline)` returning `DrawKind` or null.
  - `PassRunner.hasGbuffers()`, `PassRunner.variants()`, `PassRunner.attachExtras(RenderPassDescriptor.Builder)`, `PassRunner.beginFrame(CameraRenderState)`.
  - `PackManager.beforeLevel(CameraRenderState)`, `PackManager.activeGbufferRunner()`.

- [ ] **Step 1: Accessors**

Create `RenderSystemAccessor.java` and `PipelineCacheAccessor.java` with exactly the content of the spike's files:

```bash
git show spike/slice2-experiments:src/main/java/dev/afterglow/mod/mixin/RenderSystemAccessor.java > src/main/java/dev/afterglow/mod/mixin/RenderSystemAccessor.java
git show spike/slice2-experiments:src/main/java/dev/afterglow/mod/mixin/PipelineCacheAccessor.java > src/main/java/dev/afterglow/mod/mixin/PipelineCacheAccessor.java
```

- [ ] **Step 2: `VanillaMapping`**

```java
package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.DrawKind;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Which pack program kind serves which pipeline. Vanilla's entries are registered here; an adapter for
 * another renderer registers its own pipelines with {@link #register}.
 */
public final class VanillaMapping {
    private static final Map<RenderPipeline, DrawKind> KINDS = new IdentityHashMap<>();

    static {
        register(RenderPipelines.SOLID_TERRAIN, DrawKind.TERRAIN);
        register(RenderPipelines.SOLID_TERRAIN_MULTIDRAW, DrawKind.TERRAIN);
        register(RenderPipelines.CUTOUT_TERRAIN, DrawKind.TERRAIN);
        register(RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW, DrawKind.TERRAIN);
        register(RenderPipelines.ENTITY_SOLID, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_SOLID_Z_OFFSET_FORWARD, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT_CULL, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT_Z_OFFSET, DrawKind.ENTITY);
    }

    private VanillaMapping() {}

    public static void register(RenderPipeline pipeline, DrawKind kind) {
        KINDS.put(pipeline, kind);
    }

    public static DrawKind kindOf(RenderPipeline pipeline) {
        return KINDS.get(pipeline);
    }
}
```

- [ ] **Step 3: `PipelineVariants` (write-masked variants only in this task)**

```java
package dev.afterglow.mod;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackException;
import dev.afterglow.mod.mixin.PipelineCacheAccessor;
import dev.afterglow.mod.mixin.RenderSystemAccessor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.renderer.RenderPipelines;

/** Builds and serves the variant of each pipeline that is valid inside the gbuffer pass. */
final class PipelineVariants implements AutoCloseable {
    /** A pipeline identical to another except for its colour targets (and, in Task 5, its shaders). */
    static final class Variant extends RenderPipeline {
        Variant(RenderPipeline o, java.util.Map<com.mojang.renderpearl.api.pipeline.ShaderType, net.minecraft.resources.Identifier> shaders,
                java.util.Collection<com.mojang.renderpearl.api.pipeline.BindGroupLayout> layouts, ColorTargetState[] targets) {
            super(o.getLocation(), shaders, o.getShaderDefines(), layouts, targets, o.getDepthStencilState(),
                o.getPolygonMode(), o.isCull(), o.getVertexFormatBindings().toArray(VertexFormat[]::new),
                o.getPrimitiveTopology(), o.pushConstantSize(), o.getSortKey());
        }
    }

    /** Marks "no variant: use the original pipeline" in the cache, so the decision is made once. */
    private static final Object NONE = new Object();

    private final CompiledPack pack;
    private final int generation;
    private final GpuFormat[] formats;
    private final Map<RenderPipeline, Object> cache = new IdentityHashMap<>();
    private final Set<CompiledRenderPipeline> needsUniforms = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean loggedLate;

    PipelineVariants(CompiledPack pack, int generation, GpuFormat[] formats) {
        this.pack = pack;
        this.generation = generation;
        this.formats = formats;
    }

    /** Compiles a variant of every vanilla pipeline up front, so no frame pays for it. */
    void warm() throws PackException {
        long start = System.nanoTime();
        for (Field field : RenderPipelines.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == RenderPipeline.class) {
                RenderPipeline pipeline;
                try {
                    pipeline = (RenderPipeline) field.get(null);
                } catch (IllegalAccessException e) {
                    continue;
                }
                build(pipeline);
            }
        }
        AfterglowMod.LOGGER.info("Compiled {} pipeline variants in {} ms", cache.size(), (System.nanoTime() - start) / 1_000_000);
    }

    /** Called for every pipeline bind inside the gbuffer pass. Returns null to keep the original. */
    CompiledRenderPipeline get(RenderPipeline original) {
        Object hit = cache.get(original);
        if (hit == null) {
            // Not a vanilla pipeline: another mod's. Compile once, during this frame.
            if (!loggedLate) {
                loggedLate = true;
                AfterglowMod.LOGGER.info("Compiling a variant for non-vanilla pipeline {} on first use", original.getLocation());
            }
            try {
                build(original);
            } catch (PackException e) {
                throw new IllegalStateException(e.getMessage(), e);
            }
            hit = cache.get(original);
        }
        return hit == NONE ? null : (CompiledRenderPipeline) hit;
    }

    boolean needsUniforms(CompiledRenderPipeline pipeline) {
        return needsUniforms.contains(pipeline);
    }

    private void build(RenderPipeline original) throws PackException {
        List<ColorTargetState> states = original.getColorTargetStates();
        int[] targets = pack.gbufferTargets();
        if (states.size() != 1 || targets.length <= 1) {
            // Depth-only and multi-target pipelines, and packs that only use the main target here, need no variant.
            cache.put(original, NONE);
            return;
        }
        ColorTargetState[] variantStates = new ColorTargetState[targets.length];
        variantStates[0] = states.get(0);
        for (int slot = 1; slot < targets.length; slot++) {
            variantStates[slot] = new ColorTargetState(Optional.empty(), formats[targets[slot]], ColorTargetState.WRITE_NONE);
        }
        Variant variant = new Variant(original, original.getShaders(), original.getBindGroupLayouts(), variantStates);
        cache.put(original, compile(variant, vanillaSource(), String.valueOf(original.getLocation())));
    }

    static ShaderSource vanillaSource() {
        PipelineCache current = RenderSystemAccessor.afterglow$current();
        PipelineCache cache = current != null ? current : RenderSystemAccessor.afterglow$fallback();
        return ((PipelineCacheAccessor) cache).afterglow$shaderSource();
    }

    static CompiledRenderPipeline compile(RenderPipeline pipeline, ShaderSource source, String name) throws PackException {
        CompiledRenderPipeline compiled;
        try {
            compiled = RenderSystem.getDevice().compilePipeline(pipeline, source, Runnable::run).join().finishCompile();
        } catch (RuntimeException e) {
            Throwable root = e;
            while (root.getCause() != null) {
                root = root.getCause();
            }
            throw new PackException("the game could not compile a variant of '" + name + "': " + root.getMessage(), null, 0);
        }
        if (compiled == null || compiled.isClosed()) {
            throw new PackException("the game could not compile a variant of '" + name + "'", null, 0);
        }
        return compiled;
    }

    @Override
    public void close() {
        for (Object value : cache.values()) {
            if (value instanceof CompiledRenderPipeline compiled && !compiled.isClosed()) {
                compiled.close();
            }
        }
        cache.clear();
        needsUniforms.clear();
    }
}
```

- [ ] **Step 4: `GbufferPass`**

```java
package dev.afterglow.mod;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import org.joml.Vector4fc;

/** Opens vanilla's main pass with the pack's extra buffers attached, and tracks whether that pass is open. */
public final class GbufferPass {
    /** The runner whose buffers are attached to the currently open main pass, or null. */
    public static PassRunner active;

    private GbufferPass() {}

    public static RenderPass open(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                  Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        PackManager packs = AfterglowMod.packs();
        PassRunner runner = packs == null ? null : packs.activeGbufferRunner();
        if (runner == null) {
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color, clear);
        runner.attachExtras(descriptor);
        RenderPass pass = encoder.createRenderPass(descriptor.withDepthAttachment(depth, depthClear).build());
        active = runner;
        return pass;
    }

    /** Called when the main pass has closed, and again at the end of the frame as a safety net. */
    public static void close() {
        active = null;
    }
}
```

- [ ] **Step 5: Mixins**

`mixin/RenderSystemMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import dev.afterglow.mod.PassRunner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RenderSystem.class)
abstract class RenderSystemMixin {
    /** Inside the gbuffer pass every pipeline is swapped for its variant. Outside it this is one null check. */
    @Inject(method = "getCompiledPipeline", at = @At("HEAD"), cancellable = true)
    private static void afterglow$variant(RenderPipeline pipeline, CallbackInfoReturnable<CompiledRenderPipeline> cir) {
        PassRunner runner = GbufferPass.active;
        if (runner == null) {
            return;
        }
        try {
            CompiledRenderPipeline variant = runner.variants().get(pipeline);
            if (variant != null) {
                cir.setReturnValue(variant);
            }
        } catch (RuntimeException e) {
            // The open pass finishes with vanilla pipelines; the pack is turned off at the end of the frame.
            GbufferPass.close();
            AfterglowMod.packs().failDuringFrame("a pipeline variant could not be built: " + e.getMessage(), e);
        }
    }
}
```

`PassRunner` and its methods used here must be `public` (the mixin package differs): make the class `public final class PassRunner` and `variants()` public.

Replace `mixin/LevelRendererMixin.java` with:

```java
package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
abstract class LevelRendererMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void afterglow$beforeLevel(GraphicsResourceAllocator allocator, boolean flag, CameraRenderState camera,
                                       GpuBufferSlice slice, Vector4f vector, boolean flag2, boolean flag3,
                                       CallbackInfo ci) {
        AfterglowMod.packs().beforeLevel(camera);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void afterglow$afterLevel(GraphicsResourceAllocator allocator, boolean flag, CameraRenderState camera,
                                      GpuBufferSlice slice, Vector4f vector, boolean flag2, boolean flag3,
                                      CallbackInfo ci) {
        GbufferPass.close();
        AfterglowMod.packs().afterLevel(camera);
    }

    /** The one place vanilla opens its main pass. require = 0: if a game update moves it, run as slice 1. */
    @Redirect(method = "lambda$addMainPass$0", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass afterglow$openMainPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                              Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        AfterglowMod.packs().mainPassRedirected();
        return GbufferPass.open(encoder, label, color, clear, depth, depthClear);
    }

    @Inject(method = "executeClassicTransparency", at = @At("RETURN"), require = 0)
    private void afterglow$mainPassDone(CallbackInfo ci) {
        GbufferPass.close();
    }

    @Inject(method = "executeOit", at = @At("HEAD"), require = 0)
    private void afterglow$beforeOit(CallbackInfo ci) {
        GbufferPass.close();
    }
}
```

In `afterglow.mixins.json` set:

```json
"client": ["GameRendererMixin", "LevelRendererMixin", "MinecraftMixin", "PipelineCacheAccessor", "RenderSystemAccessor", "RenderSystemMixin"]
```

- [ ] **Step 6: `PassRunner` and `PackManager` changes**

In `PassRunner.java`:

- Make the class and `create`, `close` public. Add the field `private PipelineVariants variants;`.
- At the end of `init()` add:

```java
        variants = new PipelineVariants(pack, generation, formats);
        if (hasGbuffers()) {
            for (int buffer : pack.gbufferTargets()) {
                used[buffer] = true;
            }
            variants.warm();
        }
```

- Add:

```java
    public boolean hasGbuffers() {
        return pack.gbufferTargets().length > 0;
    }

    public PipelineVariants variants() {
        return variants;
    }

    /** Adds the pack's extra buffers, cleared to zero, as attachments 1.. of the main pass. */
    void attachExtras(RenderPassDescriptor.Builder descriptor) {
        int[] targets = pack.gbufferTargets();
        for (int slot = 1; slot < targets.length; slot++) {
            descriptor.withColorAttachment(frontView[targets[slot]], CLEAR_ZERO);
        }
    }

    /** Called before the level is drawn: the buffers must exist before the main pass opens. */
    void beginFrame(CameraRenderState camera) {
        ensureSize();
    }
```

  with the constant `private static final Optional<Vector4fc> CLEAR_ZERO = Optional.of(ZERO);` and the import `org.joml.Vector4fc`.
- In `close()` add `if (variants != null) { variants.close(); }`.

In `PackManager.java`:

- Add the fields `private boolean redirectSeen; private boolean redirectWarned; private String frameFailure; private Throwable frameFailureCause;`.
- Add:

```java
    /** Called at the start of LevelRenderer.render, before anything of the level is drawn. */
    public void beforeLevel(CameraRenderState camera) {
        pollKeys();
        if (reloadRequested) {
            reload();
        }
        if (runner != null && config.enabled) {
            try {
                runner.beginFrame(camera);
            } catch (RuntimeException e) {
                fail("stopped while rendering", e);
            }
        }
    }

    /** The runner whose buffers the main pass should attach this frame, or null. */
    public PassRunner activeGbufferRunner() {
        return runner != null && config.enabled && runner.hasGbuffers() ? runner : null;
    }

    public void mainPassRedirected() {
        redirectSeen = true;
    }

    /** A failure noticed in the middle of vanilla's pass: recorded now, acted on at the end of the frame. */
    public void failDuringFrame(String reason, Throwable cause) {
        frameFailure = reason;
        frameFailureCause = cause;
    }
```

- In `afterLevel`, delete the `pollKeys()` call and the `if (reloadRequested) { reload(); }` block (they moved to `beforeLevel`), and add at its top:

```java
        if (frameFailure != null) {
            String reason = frameFailure;
            frameFailure = null;
            fail(reason, frameFailureCause);
        }
        if (runner != null && runner.hasGbuffers() && !redirectSeen && !redirectWarned) {
            redirectWarned = true;
            AfterglowMod.LOGGER.warn("The main pass hook did not run; gbuffer programs are skipped and the pack runs as post-processing only");
        }
```

- In `reload()`, change the compile call to pass vanilla's include texts (the helper is added in Task 5; for this task pass `Map.of()` only if the pack has no gbuffer programs, by loading the includes now):

```java
            CompiledPack compiled = PackCompiler.compile(ShaderPackLoader.load(config.pack, files), validator,
                VanillaIncludes.load());
```

  and create `src/main/java/dev/afterglow/mod/VanillaIncludes.java`:

```java
package dev.afterglow.mod;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;

/** Reads vanilla's shader include files, so gbuffer programs can be validated before the game compiles them. */
final class VanillaIncludes {
    private static final String PREFIX = "shaders/include/";

    private VanillaIncludes() {}

    static Map<String, String> load() throws IOException {
        Map<String, String> includes = new HashMap<>();
        Map<Identifier, Resource> found = Minecraft.getInstance().getResourceManager()
            .listResources("shaders/include", id -> id.getNamespace().equals("minecraft") && id.getPath().endsWith(".glsl"));
        for (Map.Entry<Identifier, Resource> entry : found.entrySet()) {
            try (var in = entry.getValue().open()) {
                includes.put(entry.getKey().getPath().substring(PREFIX.length()),
                    new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return includes;
    }
}
```

- [ ] **Step 7: Build**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`. If `listResources` or `Resource.open` has a different signature in 26.3, print it with `javap -cp ~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar net.minecraft.server.packs.resources.ResourceManager net.minecraft.server.packs.resources.Resource` and use the real one.

- [ ] **Step 8: Verify in game on both backends**

```bash
cp -r testpacks/afterglow-gbuffers-test testpacks/afterglow-passthrough run/shaderpacks/
bash .superpowers/sdd/launch.sh t4-vulkan vulkan afterglow-gbuffers-test 12
```

Expected in the log: `Compiled N pipeline variants in M ms` with N near 99, `Loaded pack afterglow-gbuffers-test`, no `ERROR` lines from Afterglow, no `main pass hook did not run` warning.
Capture the window (`powershell.exe -NoProfile -ExecutionPolicy Bypass -File .superpowers/sdd/cap.ps1 -Name t4-vk`) and read the image. Expected: left third is the normal world (vanilla-shaded, because pack programs are not wired yet); the middle and right thirds are black (the extra buffers are attached and cleared, and nothing writes them yet).
Repeat with `opengl`. Expected: the same.
Then run the slice 1 pack (`afterglow-test`) on Vulkan. Expected: its three bands exactly as in slice 1.

- [ ] **Step 9: Commit**

```bash
git add -A
git commit -m "Open the main pass with pack buffers and serve write-masked pipeline variants"
```

---

### Task 5: Run pack gbuffer programs

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PipelineVariants.java`, `PassRunner.java`
- Create: `src/main/java/dev/afterglow/mod/mixin/FrontendRenderPassMixin.java`
- Modify: `src/main/resources/afterglow.mixins.json`

**Interfaces:**
- Consumes: `VanillaMapping.kindOf`, `CompiledPack.gbufferPrograms()`, `GbufferProgram`, `UniformLayout.BLOCK_NAME`, `FrameStates.compute`.
- Produces: `PassRunner.uniformBuffer()` (public), pack-program variants in `PipelineVariants`.

- [ ] **Step 1: Confirm the render pass implementation class**

```bash
JAR=~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar
"$JAVA_HOME/bin/javap" -p -cp "$JAR" com.mojang.renderpearl.frontend.FrontendRenderPass | grep -E 'class|setPipeline|setUniform'
```

Expected: `FrontendRenderPass implements ...RenderPass` with `public void setPipeline(CompiledRenderPipeline)` and `public void setUniform(String, GpuBuffer)`. If the class or method differs, use what is printed in Step 3 and record the difference in the commit message.

- [ ] **Step 2: Pack-program variants**

In `PipelineVariants.java`:

Add the imports `com.mojang.renderpearl.api.pipeline.BindGroupLayout`, `com.mojang.renderpearl.api.pipeline.ShaderType`, `com.mojang.renderpearl.api.pipeline.UniformType`, `dev.afterglow.core.DrawKind`, `dev.afterglow.core.PackCompiler.GbufferProgram`, `dev.afterglow.core.UniformLayout`, `java.util.ArrayList`, `java.util.EnumMap`, `java.util.HashMap`, `net.minecraft.resources.Identifier`.

Add the shader source that serves the pack's sources and defers everything else, including includes, to vanilla:

```java
    /** Pack sources for the mod's identifiers; vanilla's source for everything else, including #include files. */
    private static final class PackSource implements ShaderSource {
        private final Map<String, String> byKey = new HashMap<>();
        private final ShaderSource vanilla;

        PackSource(ShaderSource vanilla) {
            this.vanilla = vanilla;
        }

        void put(Identifier id, String vertex, String fragment) {
            byKey.put(ShaderType.VERTEX.getName() + "|" + id, vertex);
            byKey.put(ShaderType.FRAGMENT.getName() + "|" + id, fragment);
        }

        @Override
        public String getShader(Identifier id, ShaderType type) {
            String own = byKey.get(type.getName() + "|" + id);
            return own != null ? own : vanilla.getShader(id, type);
        }

        @Override
        public CachedIncludeSource getInclude(Identifier id) {
            return vanilla.getInclude(id);
        }

        @Override
        public void close() {}
    }
```

Add the fields:

```java
    private final Map<DrawKind, GbufferProgram> programs = new EnumMap<>(DrawKind.class);
    private final Map<DrawKind, Identifier> programIds = new EnumMap<>(DrawKind.class);
    private PackSource packSource;
```

At the end of the constructor:

```java
        for (GbufferProgram program : pack.gbufferPrograms()) {
            programs.put(program.kind(), program);
        }
```

At the top of `warm()`:

```java
        packSource = new PackSource(vanillaSource());
        for (GbufferProgram program : programs.values()) {
            Identifier id = Identifier.fromNamespaceAndPath("afterglow",
                "g" + generation + "/gbuffers/" + program.programName() + "_" + program.kind().name().toLowerCase(java.util.Locale.ROOT));
            packSource.put(id, program.vertexSource(), program.fragmentSource());
            programIds.put(program.kind(), id);
        }
```

Replace `build` with:

```java
    private void build(RenderPipeline original) throws PackException {
        List<ColorTargetState> states = original.getColorTargetStates();
        int[] targets = pack.gbufferTargets();
        DrawKind kind = VanillaMapping.kindOf(original);
        GbufferProgram program = kind == null ? null : programs.get(kind);
        if (states.size() != 1 || (targets.length <= 1 && program == null)) {
            cache.put(original, NONE);
            return;
        }
        ColorTargetState[] variantStates = new ColorTargetState[targets.length];
        for (int slot = 0; slot < targets.length; slot++) {
            boolean written = program == null ? slot == 0 : writes(program, targets[slot]);
            if (slot == 0) {
                // Attachment 0 is the game's main target: keep vanilla's blend state and format.
                ColorTargetState base = states.get(0);
                variantStates[0] = written ? base
                    : new ColorTargetState(base.blendFunction(), base.format(), ColorTargetState.WRITE_NONE);
            } else {
                variantStates[slot] = new ColorTargetState(Optional.empty(), formats[targets[slot]],
                    written ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE);
            }
        }
        if (program == null) {
            Variant variant = new Variant(original, original.getShaders(), original.getBindGroupLayouts(), variantStates);
            cache.put(original, compile(variant, vanillaSource(), String.valueOf(original.getLocation())));
            return;
        }
        Identifier id = programIds.get(kind);
        Map<ShaderType, Identifier> shaders = new EnumMap<>(ShaderType.class);
        shaders.put(ShaderType.VERTEX, id);
        shaders.put(ShaderType.FRAGMENT, id);
        List<BindGroupLayout> layouts = new ArrayList<>(original.getBindGroupLayouts());
        if (program.usesUniformBlock()) {
            layouts.add(BindGroupLayout.builder().withUniform(UniformLayout.BLOCK_NAME, UniformType.UNIFORM_BUFFER).build());
        }
        CompiledRenderPipeline compiled = compile(new Variant(original, shaders, layouts, variantStates), packSource,
            program.programName() + " for " + original.getLocation());
        if (program.usesUniformBlock()) {
            needsUniforms.add(compiled);
        }
        cache.put(original, compiled);
    }

    private static boolean writes(GbufferProgram program, int buffer) {
        for (int written : program.drawBuffers()) {
            if (written == buffer) {
                return true;
            }
        }
        return false;
    }
```

`get()` calls `build` for late pipelines; `packSource` is set by `warm()`, which always runs first when the pack has gbuffer programs.

- [ ] **Step 3: Bind the mod's uniform block**

`mixin/FrontendRenderPassMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import dev.afterglow.core.UniformLayout;
import dev.afterglow.mod.GbufferPass;
import dev.afterglow.mod.PassRunner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FrontendRenderPass.class)
abstract class FrontendRenderPassMixin {
    /** Vanilla binds its own uniforms after choosing a pipeline; it knows nothing of the pack's block. */
    @Inject(method = "setPipeline", at = @At("TAIL"))
    private void afterglow$bindPackUniforms(CompiledRenderPipeline pipeline, CallbackInfo ci) {
        PassRunner runner = GbufferPass.active;
        if (runner != null && runner.variants().needsUniforms(pipeline)) {
            ((RenderPass) (Object) this).setUniform(UniformLayout.BLOCK_NAME, runner.uniformBuffer());
        }
    }
}
```

Add `"FrontendRenderPassMixin"` to the `client` list in `afterglow.mixins.json`. If `FrontendRenderPass` is not public, target it by name instead: `@Mixin(targets = "com.mojang.renderpearl.frontend.FrontendRenderPass")` and drop the import.

- [ ] **Step 4: Fill the uniform block before the main pass**

In `PassRunner.java`:

- Add `public GpuBuffer uniformBuffer() { return uniforms; }` and the field `private FrameState currentState;`.
- Move the `FrameInputs` construction (everything from `ClientLevel level = ...` to `lastFrameNanos = now;`) out of `captureDepth` into a private method `FrameInputs readInputs(CameraRenderState camera, boolean zZeroToOne)` that returns the record.
- Replace `beginFrame` with:

```java
    void beginFrame(CameraRenderState camera) {
        if (!ensureSize()) {
            currentState = null;
            return;
        }
        FrameState state = FrameStates.compute(readInputs(camera, device.getDeviceInfo().isZZeroToOne()), previousState);
        previousState = state;
        currentState = state;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(UniformLayout.STANDARD.size()).order(ByteOrder.nativeOrder());
            UniformLayout.STANDARD.write(state, data);
            device.createCommandEncoder().writeToBuffer(uniforms.slice(), data);
        }
    }
```

- In `run()`, replace the first lines (the `pendingInputs` check, `FrameStates.compute`, and the uniform write) with `if (currentState == null || !ensureSize()) { return; }`, and delete the `pendingInputs` field. `captureDepth` keeps only the depth conversion.

- [ ] **Step 5: Build**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`, 99 core tests passing.

- [ ] **Step 6: Verify the bands on both backends**

```bash
cp -r testpacks/afterglow-gbuffers-test run/shaderpacks/
bash .superpowers/sdd/launch.sh t5-vulkan vulkan afterglow-gbuffers-test 12
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .superpowers/sdd/cap.ps1 -Name t5-vk
```

Read the captured image. Expected, with an animal or other mob in view (ask the user to stand near one, or to place a few with spawn eggs):

- Left third: textured terrain and entities, unlit (albedo times vertex colour), with sky, water and clouds looking as in vanilla.
- Middle third: all terrain is one single flat colour, because every terrain vertex gets the same constant up normal. The colour changes as the camera pitches, but it is the same on every block face. Entities show different colours on different faces. Sky and water are black.
- Right third: terrain is yellow-green in daylight (both lightmap coordinates high) and dark red or black in caves and at night; sky is black.
- No errors in the log.

If the middle or right band is entirely black, the pack-program variant is not being used or its outputs are masked: log `VanillaMapping.kindOf` for each pipeline bound in one frame and compare with the `RenderPipelines` field names.
If terrain is displaced or missing, compare `afterglow_Vertex` in `VertexLayout` with vanilla `terrain.vsh` from the jar and add a failing `GbufferRewriteTest` case before changing it.
If the game reports a missing uniform for `AfterglowUniforms`, the mixin in Step 3 is not on the class that implements the pass: repeat Step 1.

Repeat on `opengl`. Then set `improvedTransparency:true` in `run/options.txt` and repeat on Vulkan. Expected: the same on each.

- [ ] **Step 7: Verify failure handling**

Break `run/shaderpacks/afterglow-gbuffers-test/shaders/gbuffers_terrain.fsh` (add a line `oops;` inside `main`) and relaunch. Expected: chat and log name `shaders/gbuffers_terrain.fsh` and the line; the game renders as vanilla. Restore the file.

- [ ] **Step 8: Commit**

```bash
git add -A
git commit -m "Run pack gbuffer programs for terrain and entities"
```

---

### Task 6: Composite stage without copies, and no per-frame allocation

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`
- Modify: `core/src/main/java/dev/afterglow/core/UniformLayout.java`
- Test: `core/src/test/java/dev/afterglow/core/UniformLayoutTest.java`

**Interfaces:**
- Consumes: everything in `PassRunner` from Tasks 4 and 5.
- Produces: `PassRunner.run()` that does nothing for a pack with no composite or final programs, and copies the main target only when a program reads `colortex0` before any program has written it.

- [ ] **Step 1: Failing test for the allocation-free matrix write**

Add to `UniformLayoutTest.java`:

```java
    @Test
    void writingTwiceGivesTheSameBytesAndReusesItsScratchArray() {
        ByteBuffer a = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        ByteBuffer b = ByteBuffer.allocate(UniformLayout.STANDARD.size()).order(ByteOrder.LITTLE_ENDIAN);
        UniformLayout.STANDARD.write(sample(), a);
        float[] scratch = UniformLayout.STANDARD.scratch();
        UniformLayout.STANDARD.write(sample(), b);
        assertSame(scratch, UniformLayout.STANDARD.scratch());
        assertEquals(a, b);
    }
```

Run: `./gradlew :core:test`
Expected: compilation fails, `scratch()` not found.

- [ ] **Step 2: Implement**

In `UniformLayout.java` add the field and accessor, and use it in `write`:

```java
    /** Reused by write(); the layout is only written from the render thread. */
    private final float[] scratch = new float[16];

    float[] scratch() {
        return scratch;
    }
```

and in the `MAT4` case replace `float[] m = ((Matrix4fc) value).get(new float[16]);` with `float[] m = ((Matrix4fc) value).get(scratch);`.

Run: `./gradlew :core:test`
Expected: 100 tests pass.

- [ ] **Step 3: Composite stage reads the main target directly**

In `PassRunner.java`:

- Add fields: `private boolean buffer0IsMain;` and preallocated lists `private final List<GpuTextureView> targetScratch = new ArrayList<>(8);`.
- Add a helper that returns the view to sample for buffer 0:

```java
    /** Buffer 0's current contents: the game's main target until a program has written buffer 0 this frame. */
    private GpuTextureView colortex0() {
        return buffer0IsMain ? mainTarget.getColorTextureView() : frontView[0];
    }

    private boolean reads(CompiledProgram program, int buffer) {
        for (String sampler : program.samplers()) {
            if (SamplerNames.resolve(sampler) == buffer) {
                return true;
            }
        }
        return false;
    }
```

- Replace `run()` with:

```java
    void run() {
        if (currentState == null || pack.programs().isEmpty() || !ensureSize()) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        buffer0IsMain = true;
        boolean wroteMain = false;
        for (int p = 0; p < pack.programs().size(); p++) {
            CompiledProgram program = pack.programs().get(p);
            targetScratch.clear();
            if (program.isFinal()) {
                // final writes the main target; it cannot also sample it.
                if (buffer0IsMain && reads(program, 0)) {
                    blit(encoder, mainTarget.getColorTextureView(), blitToBuffer0, frontView[0]);
                    buffer0IsMain = false;
                }
                targetScratch.add(mainTarget.getColorTextureView());
                wroteMain = true;
            } else {
                for (int buffer : program.drawBuffers()) {
                    targetScratch.add(buffer == 0 && buffer0IsMain ? frontView[0] : backView[buffer]);
                }
            }
            drawProgram(encoder, program, programPipelines.get(p), targetScratch);
            if (!program.isFinal()) {
                for (int buffer : program.drawBuffers()) {
                    if (buffer == 0 && buffer0IsMain) {
                        buffer0IsMain = false;
                    } else {
                        flip(buffer);
                    }
                }
            }
        }
        if (!wroteMain && !buffer0IsMain) {
            blit(encoder, frontView[0], blitToMain, mainTarget.getColorTextureView());
        }
    }

    /** One program pass, with no lambda and no per-frame allocation. */
    private void drawProgram(CommandEncoder encoder, CompiledProgram program, CompiledRenderPipeline pipeline,
                             List<GpuTextureView> targets) {
        RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(PROGRAM_LABEL);
        for (int i = 0; i < targets.size(); i++) {
            descriptor.withColorAttachment(targets.get(i));
        }
        try (RenderPass pass = encoder.createRenderPass(descriptor.build())) {
            pass.setPipeline(pipeline);
            if (program.usesUniformBlock()) {
                pass.setUniform(UniformLayout.BLOCK_NAME, uniforms);
            }
            bindSamplers(pass, program);
            pass.draw(3, 1, 0, 0);
        }
    }
```

  with `private static final Supplier<String> PROGRAM_LABEL = () -> "afterglow program";` and the import `java.util.function.Supplier`.
- In `bindSamplers`, change the colour-buffer branch to `pass.setUniform(sampler, buffer == 0 ? colortex0() : frontView[buffer], linear);`.
- A program that samples buffer 0 while `buffer0IsMain` and writes buffer 0 reads the main target and writes `frontView[0]`: different textures, so there is no read-write conflict.
- The descriptor builder and its attachment list are still allocated per pass by the game's API; that is vanilla's cost for any pass and is not counted against "no per-frame allocation in the mod's path". Record this sentence in the commit message.

- [ ] **Step 4: Build and verify**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`.

In game on Vulkan, then OpenGL, capture and read an image for each of:
- `afterglow-test` (slice 1 pack): depth band, blurred band, pulsing band, exactly as in slice 1.
- `afterglow-gbuffers-test`: the three gbuffer bands from Task 5.
- `afterglow-passthrough`: looks like vanilla with no overlay tint on hurt mobs; log shows no Afterglow passes after the level (add a temporary log line if unsure, and remove it).

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Read the main target as colortex0 in composites and remove per-frame allocations"
```

---

### Task 7: Performance budget, verification matrix and README

**Files:**
- Create: `src/main/java/dev/afterglow/mod/FrameTimer.java`
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java`, `README.md`

**Interfaces:**
- Produces: with JVM flag `-Dafterglow.frameTimes=true`, a log line `Frame time: avg N us over 2000 frames (pack=<name or none>, enabled=<bool>)` every 2000 level frames.

- [ ] **Step 1: Frame timer**

`FrameTimer.java`:

```java
package dev.afterglow.mod;

/** Optional frame-time log, for comparing the mod against vanilla. Enabled with -Dafterglow.frameTimes=true. */
final class FrameTimer {
    static final boolean ENABLED = Boolean.getBoolean("afterglow.frameTimes");
    private static final int WINDOW = 2000;
    private long windowStart;
    private int frames;

    void frame(String pack, boolean enabled) {
        long now = System.nanoTime();
        if (frames == 0) {
            windowStart = now;
        }
        if (++frames > WINDOW) {
            AfterglowMod.LOGGER.info("Frame time: avg {} us over {} frames (pack={}, enabled={})",
                (now - windowStart) / 1000 / WINDOW, WINDOW, pack.isEmpty() ? "none" : pack, enabled);
            frames = 1;
            windowStart = now;
        }
    }
}
```

In `PackManager`, add `private final FrameTimer timer = new FrameTimer();` and, as the first statement of `endOfLevel()`:

```java
        if (FrameTimer.ENABLED) {
            timer.frame(runner == null ? "" : config.pack, config.enabled);
        }
```

- [ ] **Step 2: Fix the scene (needs the user once)**

Ask the user to do this in the dev world, then quit to the title screen so it is saved:

```
/gamemode spectator
/tp @s 0 100 0 0 20
/time set noon
/gamerule doDaylightCycle false
/gamerule doWeatherCycle false
/weather clear
```

and to set Options → Video Settings: VSync off, Max Framerate unlimited, and leave render distance where it is. Record the render distance and the window resolution in the results.

- [ ] **Step 3: Measure**

For each of three configurations, three runs each, alternating configurations so drift affects all equally:

- vanilla: `"pack": ""`
- pass-through: `"pack": "afterglow-passthrough"`
- gbuffer test: `"pack": "afterglow-gbuffers-test"` (informational)

Each run: `JAVA_TOOL_OPTIONS=-Dafterglow.frameTimes=true bash .superpowers/sdd/launch.sh <name> vulkan <pack> 2`, ask the user to click into the game window and not touch it, wait 60 seconds, then take the median of the `Frame time: avg` values after the first two lines of that run. The game limits its frame rate when its window is not focused; a run whose values sit near 33000 us was unfocused and is discarded and repeated.

Result for the budget: `median(pass-through runs) / median(vanilla runs)`.
Expected: at most 1.05.

If it is above 1.05: do not adjust the method to make it pass. Capture where the time goes (the game's built-in profiler, F3+L, writes a report to `run/debug/profiling`), report the three medians and the profile summary to the user, and stop for their decision.

- [ ] **Step 4: Verification matrix**

On Vulkan, then OpenGL, with `afterglow-gbuffers-test`, check and record each line:

1. The three gbuffer bands (Task 5 Step 6 description).
2. Improved transparency on and off.
3. Water, sky, clouds, particles (break a block) and the hand are present and look as in vanilla in the left band.
4. Window resize, minimise and restore.
5. Ask the user: F10 toggles the effect; F9 after editing `final.fsh` (swap the two band thresholds) changes the image; F3+T keeps it; leaving and rejoining the world keeps it.
6. `afterglow-test` still shows the slice 1 image.
7. A compile error in `gbuffers_terrain.fsh` is reported with file and line and the game renders as vanilla.

Any failing line is a bug: fix it with the systematic-debugging skill, adding a core test first where the fault is in `core`.

- [ ] **Step 5: README**

In `README.md`, replace the "Status" paragraph with:

```markdown
Status: slice 2. A pack's `gbuffers_terrain` and `gbuffers_entities` programs (or the `textured_lit`,
`textured`, `basic` fallbacks) draw opaque terrain and entities into the pack's buffers, and its `composite`
and `final` programs read them. Water, sky, clouds, particles and the hand still use vanilla shading.
Terrain has no normals, block IDs or tangents yet, so most published packs light terrain incorrectly.
Shadow passes, pack options and custom textures are not supported.
```

and add under "Build":

```markdown
Start the game with `-Dafterglow.frameTimes=true` to log the average frame time every 2000 frames.
```

- [ ] **Step 6: Final build and commit**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`, 100 core tests passing.

```bash
git add -A
git commit -m "Add frame-time logging, record slice 2 verification and update the README"
```
