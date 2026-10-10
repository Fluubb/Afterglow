# Afterglow Slice 3 (Terrain Vertex Data) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Terrain gbuffer programs get correct `gl_Normal`, `mc_Entity`, `at_tangent` and `mc_midTexCoord` on Minecraft 26.3 (Vulkan and OpenGL), with the terrain vertex staying at 28 bytes.

**Architecture:** The normal, tangent and mid-texture coordinate are computed per quad in the vertex stage: the terrain vertex buffer is bound a second time as a texel buffer, and each vertex reads its quad's corners from it. Only the block ID is stored, in the 16 spare bits of the lightmap coordinate, written during meshing from a table built out of the pack's `block.properties`. Vanilla's lightmap lookup is patched to ignore those bits.

**Tech Stack:** Java 25 bytecode built with JDK 26, Gradle 9.7.1, Fabric Loom 1.18-SNAPSHOT, Fabric Loader 0.19.5 (bundles MixinExtras 0.5.5), Minecraft 26.3, JOML, LWJGL shaderc 3.4.3, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-10-afterglow-slice3-terrain-data-design.md`

## Global Constraints

- Minecraft 26.3, Fabric only. No Fabric API, no native code, no new libraries. MixinExtras annotations may be used: Fabric Loader ships them.
- `dev.afterglow.core` has no game imports; game code lives in `dev.afterglow.mod`.
- Rendering uses `com.mojang.renderpearl.api` and `com.mojang.blaze3d` types only.
- A failing pack never crashes the game. Nothing in this slice may make a pack fail to load: where the approach cannot run, terrain programs fall back to slice 2 behaviour with one log line.
- The terrain vertex stays 28 bytes. No second terrain vertex buffer.
- Per section, meshing adds at most one table lookup per block and one bitwise OR per vertex. No thread-local lookup per vertex.
- Every always-on mixin uses `require = 0` and records whether it applied.
- Packs with no gbuffer programs, and the slice 1 and slice 2 test packs, behave exactly as before.
- Budgets: vertex size unchanged; full-rebuild meshing time within 5% of the build before this slice; frame time within 5% of the slice 2 build with the slice 2 test pack. A miss is reported to the user, who decides.
- Build with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`. Core tests: `./gradlew :core:test`. Everything: `./gradlew :core:test build`.
- Write Java and Python helper files with the Write tool, not shell heredocs: this machine's Git Bash mangles backslashes and apostrophes in long heredocs.
- Commit after every task. End every commit message with the attribution lines used in this repository's existing commits.

## Facts verified in the running game (branch `spike/slice3-experiments`, never merge it)

- `@ModifyArg` on `SectionRenderDispatcher.lambda$new$0`, targeting the first `UberGpuBuffer.<init>(String, int, int, int, StagingBuffer)` call, can change argument 1 (usage) and argument 3 (alignment). With usage `| 256` and alignment `× 4`, the terrain vertex buffer can be read as a texel buffer and every section starts on a quad boundary.
- A terrain variant whose bind-group layouts gain `BindGroupLayout.builder().withUniform("AfterglowQuads", UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT)` and whose vertex shader declares `uniform samplerBuffer AfterglowQuads;` compiles and draws on Vulkan and OpenGL.
- Binding: in an `@Inject(TAIL)` on `FrontendRenderPass.setVertexBuffer(int, GpuBufferSlice)`, for slot 0, `setUniform("AfterglowQuads", slice.buffer())`. The slice offset was 0 in every run.
- In the shader, vertex `v` occupies texels `v * 7` to `v * 7 + 6`; position is texels 0 to 2, UV0 texels 4 and 5. The quad's first vertex is `gl_VertexIndex - (gl_VertexIndex & 3)`. `normalize(cross(p1 - p0, p2 - p0))` is the outward face normal.
- `@ModifyVariable(method = "addVertex(FFFIFFIIFFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)` on `BufferBuilder`, guarded by the shadowed `blockFormat` field, changes the light value of terrain quad vertices.
- `@Inject(RETURN, cancellable)` on `GlslCompiler.processInclude(ShaderSource, String)` can replace `minecraft:sample_lightmap.glsl` with `ShaderSource.CachedIncludeSource.create(Identifier, String)`, and vanilla's own pipelines pick it up.
- `git show spike/slice3-experiments:src/main/java/dev/afterglow/mod/Spike3.java` and the `Spike3*Mixin.java` files beside it are the working experiment code.

## Facts read from the jar, not yet exercised

- `SectionCompiler.compile` calls `RenderSectionRegion.getBlockState(BlockPos)` once per block, then `FluidRenderer.tesselate` and `ModelBlockRenderer.tesselateBlock`. Quads reach `BufferBuilder.putBlockBakedQuad` through `getOrBeginLayer(Map, SectionBufferBuilderPack, ChunkSectionLayer)`, which returns the layer's `BufferBuilder`. Fluids get a builder from the same method and set light with `setLight(int)`, which calls `putPackedUv`.
- The packed light `int` holds the first lightmap component in its low 16 bits and the second in its high 16 bits.
- `Block.BLOCK_STATE_REGISTRY` (`IdMapper<BlockState>`, `size()`, `byId(int)`), `Block.getId(BlockState)`, `BlockState.getBlock()`, `BuiltInRegistries.BLOCK.getKey(Block)`, `StateHolder.getValues()` (a stream of `Property.Value`), `Property.getName()`.
- `LevelRenderer.isChunkRenderingUsingMultiDrawIndirect()`.

## Review Focus

1. A `block.properties` with Windows line endings, tabs, trailing spaces, or a continuation backslash followed by spaces must parse the same as the clean form. Test in Task 1.
2. A block listed under two IDs, and a block listed with and without a state condition, must resolve predictably (first matching line wins). Test in Task 1.
3. A pack that declares `mc_Entity` as `vec3` or `vec2`, or `mc_midTexCoord` as `vec2`, must compile. Test in Task 2.
4. A terrain program that uses none of the four inputs must not pay for the quad fetch. Test in Task 2.
5. The quad-fetch terrain program must compile in every vanilla form, and the fallback form must still compile. Test in Task 3.

## File Structure

```
core/src/main/java/dev/afterglow/core/
  BlockProperties.java     parser + table: (namespace, name, state) -> id
  VertexLayout.java        (modify) quad-fetch terrain prelude, fallback prelude
  GlslRewriter.java        (modify) pack attributes, vertex main wrapper
  ShaderPack.java          (modify) + blockProperties text
  ShaderPackLoader.java    (modify) reads shaders/block.properties
  PackCompiler.java        (modify) block table, two terrain variants
core/src/test/java/dev/afterglow/core/
  BlockPropertiesTest.java, QuadFetchRewriteTest.java, TerrainCompileTest.java
testpacks/afterglow-terrain-test/shaders/   four bands + block.properties
src/main/java/dev/afterglow/mod/
  TerrainData.java         which always-on hooks applied; whether quad fetch may be used
  BlockIds.java            core table -> array by block state id; chunk rebuild on change
  MeshTimer.java           optional section-compile timing for the budget
  PipelineVariants.java    (modify) quad-fetch terrain variants
  mixin/TerrainBufferMixin.java       texel usage + quad alignment
  mixin/LightmapMaskMixin.java        masked sample_lightmap include
  mixin/SectionCompilerMixin.java     current block's bits per compile
  mixin/BufferBuilderMixin.java       ORs the bits into light on the block path
  mixin/FrontendRenderPassMixin.java  (modify) binds the texel buffer
```

---

### Task 1: `block.properties` parser

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/BlockProperties.java`
- Test: `core/src/test/java/dev/afterglow/core/BlockPropertiesTest.java`

**Interfaces:**
- Produces:
  - `BlockProperties.parse(String text)` returning `BlockProperties`. Never throws: bad lines become warnings.
  - `BlockProperties.EMPTY`.
  - `int idFor(String namespace, String name, Map<String, String> state)`: the ID of the first entry, in file order, whose block matches and whose state conditions all hold; 0 when none does.
  - `boolean isEmpty()`, `List<String> warnings()`, `int skippedPreprocessorLines()`.
  - `BlockProperties.MAX_ID = 65535`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/BlockPropertiesTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.Test;

class BlockPropertiesTest {
    static int id(BlockProperties p, String name) {
        return p.idFor("minecraft", name, Map.of());
    }

    @Test
    void plainNamesUseTheMinecraftNamespace() {
        BlockProperties p = BlockProperties.parse("block.10001=grass fern\nblock.10002 = minecraft:oak_leaves\n");
        assertEquals(10001, id(p, "grass"));
        assertEquals(10001, id(p, "fern"));
        assertEquals(10002, id(p, "oak_leaves"));
        assertEquals(0, id(p, "stone"));
        assertFalse(p.isEmpty());
    }

    @Test
    void otherNamespacesAreKeptApart() {
        BlockProperties p = BlockProperties.parse("block.7=mymod:lamp\n");
        assertEquals(7, p.idFor("mymod", "lamp", Map.of()));
        assertEquals(0, p.idFor("minecraft", "lamp", Map.of()));
    }

    @Test
    void stateConditionsMustAllHold() {
        BlockProperties p = BlockProperties.parse(
            "block.20=tall_grass:half=upper\nblock.21=minecraft:tall_grass:half=lower\nblock.22=mymod:door:half=upper:open=true\n");
        assertEquals(20, p.idFor("minecraft", "tall_grass", Map.of("half", "upper")));
        assertEquals(21, p.idFor("minecraft", "tall_grass", Map.of("half", "lower")));
        assertEquals(0, p.idFor("minecraft", "tall_grass", Map.of()));
        assertEquals(22, p.idFor("mymod", "door", Map.of("half", "upper", "open", "true", "facing", "north")));
        assertEquals(0, p.idFor("mymod", "door", Map.of("half", "upper", "open", "false")));
    }

    @Test
    void firstMatchingEntryInFileOrderWins() {
        BlockProperties p = BlockProperties.parse("block.5=tall_grass:half=upper\nblock.6=tall_grass\nblock.7=tall_grass stone\n");
        assertEquals(5, p.idFor("minecraft", "tall_grass", Map.of("half", "upper")));
        assertEquals(6, p.idFor("minecraft", "tall_grass", Map.of("half", "lower")));
        assertEquals(7, id(p, "stone"));
    }

    @Test
    void continuationLinesCommentsAndBlankLines() {
        BlockProperties p = BlockProperties.parse(
            "# waving plants\n\nblock.31=grass \\\n   fern \\\n   dandelion\n   ! another comment\nblock.32=stone\n");
        assertEquals(31, id(p, "dandelion"));
        assertEquals(31, id(p, "fern"));
        assertEquals(32, id(p, "stone"));
        assertTrue(p.warnings().isEmpty(), p.warnings().toString());
    }

    @Test
    void windowsLineEndingsTabsAndTrailingSpaces() {
        BlockProperties p = BlockProperties.parse("block.40\t=\tgrass\tfern  \r\nblock.41=stone \\  \r\n  dirt\r\n");
        assertEquals(40, id(p, "fern"));
        assertEquals(41, id(p, "dirt"));
        assertTrue(p.warnings().isEmpty(), p.warnings().toString());
    }

    @Test
    void preprocessorLinesAreSkippedAndCounted() {
        BlockProperties p = BlockProperties.parse("#ifdef WAVING\nblock.50=grass\n#else\nblock.51=grass\n#endif\n#define X 1\n");
        assertEquals(4, p.skippedPreprocessorLines());
        assertEquals(50, id(p, "grass"));
    }

    @Test
    void badLinesBecomeWarningsWithLineNumbers() {
        BlockProperties p = BlockProperties.parse("block.abc=grass\nblock.70000=stone\nnonsense\nblock.8=dirt\nblock.9=oak_log:axis\n");
        assertEquals(8, id(p, "dirt"));
        assertEquals(0, id(p, "grass"));
        assertEquals(0, id(p, "stone"));
        assertEquals(4, p.warnings().size(), p.warnings().toString());
        assertTrue(p.warnings().get(0).startsWith("block.properties:1:"));
        assertTrue(p.warnings().get(1).contains("70000"));
        assertTrue(p.warnings().get(3).startsWith("block.properties:5:"));
    }

    @Test
    void otherPropertyKeysAreIgnoredSilently() {
        BlockProperties p = BlockProperties.parse("layer.translucent=glass\nblock.3=stone\n");
        assertEquals(3, id(p, "stone"));
        assertTrue(p.warnings().isEmpty());
    }

    @Test
    void emptyInputIsEmpty() {
        assertTrue(BlockProperties.parse("").isEmpty());
        assertTrue(BlockProperties.parse("# nothing\n").isEmpty());
        assertTrue(BlockProperties.EMPTY.isEmpty());
        assertEquals(0, id(BlockProperties.EMPTY, "stone"));
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `BlockProperties`.

- [ ] **Step 3: Implement**

`BlockProperties.java`:

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The pack's block.properties: which numeric ID its shaders see for which block. */
public final class BlockProperties {
    /** IDs are stored in the 16 spare bits of the terrain lightmap coordinate. */
    public static final int MAX_ID = 65535;
    public static final BlockProperties EMPTY = new BlockProperties(Map.of(), List.of(), 0);

    private static final Pattern PREPROCESSOR =
        Pattern.compile("^#\\s*(if|ifdef|ifndef|else|elif|endif|define|undef|include)\\b.*");
    private static final Pattern LINE = Pattern.compile("^([A-Za-z_.]+?)\\.([^.=\\s]+)\\s*=\\s*(.*)$");
    private static final Pattern NAME = Pattern.compile("[a-z0-9_.-]+");

    /** One listed block: every condition must equal the block state's value for that property. */
    private record Entry(int id, Map<String, String> conditions) {}

    private final Map<String, List<Entry>> byBlock;
    private final List<String> warnings;
    private final int skippedPreprocessorLines;

    private BlockProperties(Map<String, List<Entry>> byBlock, List<String> warnings, int skippedPreprocessorLines) {
        this.byBlock = byBlock;
        this.warnings = warnings;
        this.skippedPreprocessorLines = skippedPreprocessorLines;
    }

    public static BlockProperties parse(String text) {
        Map<String, List<Entry>> byBlock = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        int skipped = 0;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            int lineNumber = i + 1;
            StringBuilder joined = new StringBuilder(lines[i].strip());
            while (joined.length() > 0 && joined.charAt(joined.length() - 1) == '\\' && i + 1 < lines.length) {
                joined.setLength(joined.length() - 1);
                joined.append(' ').append(lines[++i].strip());
            }
            String line = joined.toString().replace('\t', ' ').strip();
            if (line.isEmpty()) {
                continue;
            }
            if (PREPROCESSOR.matcher(line).matches()) {
                skipped++;
                continue;
            }
            if (line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            Matcher m = LINE.matcher(line);
            if (!m.matches()) {
                warnings.add("block.properties:" + lineNumber + ": not a key=value line");
                continue;
            }
            if (!m.group(1).equals("block")) {
                continue;
            }
            int id;
            try {
                id = Integer.parseInt(m.group(2));
            } catch (NumberFormatException e) {
                warnings.add("block.properties:" + lineNumber + ": block id '" + m.group(2) + "' is not a number");
                continue;
            }
            if (id < 1 || id > MAX_ID) {
                warnings.add("block.properties:" + lineNumber + ": block id " + id + " is outside 1.." + MAX_ID
                    + " and is ignored");
                continue;
            }
            for (String token : m.group(3).strip().split("\\s+")) {
                if (!token.isEmpty() && !addEntry(byBlock, id, token)) {
                    warnings.add("block.properties:" + lineNumber + ": cannot read block entry '" + token + "'");
                }
            }
        }
        return new BlockProperties(byBlock, List.copyOf(warnings), skipped);
    }

    /** token is [namespace:]name[:property=value]... ; returns false when it is malformed. */
    private static boolean addEntry(Map<String, List<Entry>> byBlock, int id, String token) {
        String[] parts = token.split(":");
        int first = 0;
        String namespace = "minecraft";
        // A second part without '=' means the first part was a namespace.
        if (parts.length >= 2 && !parts[1].contains("=")) {
            namespace = parts[0];
            first = 1;
        }
        String name = parts[first];
        if (!NAME.matcher(namespace).matches() || !NAME.matcher(name).matches()) {
            return false;
        }
        Map<String, String> conditions = new HashMap<>();
        for (int i = first + 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            if (eq <= 0 || eq == parts[i].length() - 1) {
                return false;
            }
            conditions.put(parts[i].substring(0, eq), parts[i].substring(eq + 1));
        }
        byBlock.computeIfAbsent(namespace + ":" + name, k -> new ArrayList<>()).add(new Entry(id, Map.copyOf(conditions)));
        return true;
    }

    /** The pack's ID for a block state, or 0 when the pack does not list it. */
    public int idFor(String namespace, String name, Map<String, String> state) {
        List<Entry> entries = byBlock.get(namespace + ":" + name);
        if (entries == null) {
            return 0;
        }
        for (Entry entry : entries) {
            boolean matches = true;
            for (Map.Entry<String, String> condition : entry.conditions().entrySet()) {
                if (!condition.getValue().equals(state.get(condition.getKey()))) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return entry.id();
            }
        }
        return 0;
    }

    public boolean isEmpty() {
        return byBlock.isEmpty();
    }

    public List<String> warnings() {
        return warnings;
    }

    public int skippedPreprocessorLines() {
        return skippedPreprocessorLines;
    }
}
```

Entries are stored per block in file order, and a line's entries are added in line order, so "first matching entry in file order wins" holds for one block. `firstMatchingEntryInFileOrderWins` pins it.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (107 + 10 = 117).

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add the block.properties parser"
```

---

### Task 2: Quad-fetch terrain layout in the rewriter

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/VertexLayout.java`, `GlslRewriter.java`
- Test: `core/src/test/java/dev/afterglow/core/QuadFetchRewriteTest.java`

**Interfaces:**
- Consumes: `VertexLayout.of(DrawKind)`, `GlslRewriter.rewriteGbuffer`.
- Produces:
  - `VertexLayout.terrainQuadFetch()`: the terrain layout whose vertex stage computes the per-quad values. `VertexLayout.of(DrawKind.TERRAIN)` stays the fallback layout (constant normal, zeros, `mc_Entity.x = -1`).
  - `boolean VertexLayout.quadFetch()`.
  - `VertexLayout.TEXEL_BUFFER = "AfterglowQuads"`.
  - In both terrain layouts the lightmap coordinate is masked with 255, and `mc_Entity.x` is read from the spare bits (0 becomes -1).
  - The rewritten vertex source of a quad-fetch program contains `uniform samplerBuffer AfterglowQuads;` only when the program uses `gl_Normal`, `at_tangent` or `mc_midTexCoord`.
  - `GlslRewriter.Result` gains `boolean usesQuadFetch`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/QuadFetchRewriteTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Result;
import dev.afterglow.core.GlslRewriter.Stage;
import dev.afterglow.core.GlslRewriter.Varyings;
import org.junit.jupiter.api.Test;

class QuadFetchRewriteTest {
    static final VertexLayout QUAD = VertexLayout.terrainQuadFetch();
    static final VertexLayout FALLBACK = VertexLayout.of(DrawKind.TERRAIN);

    static Result vert(VertexLayout layout, String src) throws PackException {
        return GlslRewriter.rewriteGbuffer(src, Stage.VERTEX, layout, new int[0], Varyings.NONE);
    }

    static String body(Result r) {
        return r.source().substring(r.source().indexOf("#line 1\n") + "#line 1\n".length());
    }

    static final String FULL = "attribute vec4 mc_Entity;\nattribute vec4 at_tangent;\nattribute vec4 mc_midTexCoord;\n"
        + "varying vec3 n;\nvarying vec4 t;\nvarying vec2 mid;\nvarying float id;\n"
        + "void main() {\n  n = gl_NormalMatrix * gl_Normal;\n  t = at_tangent;\n  mid = mc_midTexCoord.xy;\n"
        + "  id = mc_Entity.x;\n  gl_Position = ftransform();\n}\n";

    @Test
    void layoutsReportWhetherTheyFetch() {
        assertTrue(QUAD.quadFetch());
        assertFalse(FALLBACK.quadFetch());
        assertFalse(VertexLayout.of(DrawKind.ENTITY).quadFetch());
        assertEquals("AfterglowQuads", VertexLayout.TEXEL_BUFFER);
    }

    @Test
    void quadFetchProgramDeclaresTheTexelBufferAndComputesWhatItUses() throws Exception {
        Result r = vert(QUAD, FULL);
        String s = r.source();
        assertTrue(r.usesQuadFetch());
        assertTrue(s.contains("uniform samplerBuffer AfterglowQuads;"));
        assertTrue(s.contains("gl_VertexIndex - (gl_VertexIndex & 3)"));
        String wrapper = s.substring(s.lastIndexOf("void main()"));
        assertTrue(wrapper.contains("afterglow_NormalValue = afterglow_quadNormal();"), wrapper);
        assertTrue(wrapper.contains("at_tangent = vec4(afterglow_quadTangent());"), wrapper);
        assertTrue(wrapper.contains("mc_midTexCoord = vec4(afterglow_quadMidUv());"), wrapper);
        assertTrue(wrapper.contains("mc_Entity = vec4(afterglow_entity());"), wrapper);
        assertTrue(wrapper.contains("afterglow_main();"), wrapper);
        assertTrue(wrapper.indexOf("afterglow_main();") > wrapper.indexOf("mc_Entity ="));
    }

    @Test
    void packAttributeDeclarationsBecomePlainGlobalsOfTheSameType() throws Exception {
        String b = body(vert(QUAD, FULL));
        assertTrue(b.contains("vec4 mc_Entity;"), b);
        assertTrue(b.contains("vec4 at_tangent;"), b);
        assertTrue(b.contains("vec4 mc_midTexCoord;"), b);
        assertFalse(b.contains("in vec4 mc_Entity"));
        assertTrue(b.contains("void afterglow_main() {"), b);
        assertTrue(b.split("\n", -1)[7].contains("void afterglow_main()"), "line count must be preserved");
    }

    @Test
    void narrowerDeclaredTypesAreHonoured() throws Exception {
        Result r = vert(QUAD, "attribute vec3 mc_Entity;\nattribute vec2 mc_midTexCoord;\nvarying float id;\nvarying vec2 mid;\n"
            + "void main() { id = mc_Entity.x; mid = mc_midTexCoord; gl_Position = ftransform(); }\n");
        String wrapper = r.source().substring(r.source().lastIndexOf("void main()"));
        assertTrue(wrapper.contains("mc_Entity = vec3(afterglow_entity());"), wrapper);
        assertTrue(wrapper.contains("mc_midTexCoord = vec2(afterglow_quadMidUv());"), wrapper);
    }

    @Test
    void programUsingOnlyTheBlockIdDoesNotFetch() throws Exception {
        Result r = vert(QUAD, "attribute vec4 mc_Entity;\nvarying float id;\nvoid main() { id = mc_Entity.x; gl_Position = ftransform(); }\n");
        assertFalse(r.usesQuadFetch());
        assertFalse(r.source().contains("samplerBuffer"));
        assertFalse(r.source().contains("texelFetch"));
        assertTrue(r.source().contains("mc_Entity = vec4(afterglow_entity());"));
    }

    @Test
    void programUsingNoneOfTheInputsHasNoWrapperWork() throws Exception {
        Result r = vert(QUAD, "void main() { gl_Position = ftransform(); }\n");
        assertFalse(r.usesQuadFetch());
        assertFalse(r.source().contains("samplerBuffer"));
        String wrapper = r.source().substring(r.source().lastIndexOf("void main()"));
        assertFalse(wrapper.contains("afterglow_quad"));
        assertFalse(wrapper.contains("afterglow_entity"));
    }

    @Test
    void otherPackAttributesStillReadAsZero() throws Exception {
        String b = body(vert(QUAD, "attribute vec4 mc_Entity;\nattribute vec3 at_velocity;\nvoid main() { gl_Position = ftransform() + vec4(at_velocity, mc_Entity.x); }\n"));
        assertTrue(b.contains("vec3 at_velocity = vec3(0);"), b);
    }

    @Test
    void fallbackLayoutGivesConstantsAndStillReadsTheBlockId() throws Exception {
        Result r = vert(FALLBACK, FULL);
        String s = r.source();
        assertFalse(r.usesQuadFetch());
        assertFalse(s.contains("samplerBuffer"));
        assertTrue(s.contains("#define afterglow_Normal vec3(0.0, 1.0, 0.0)"));
        String b = body(r);
        assertTrue(b.contains("vec4 at_tangent = vec4(1.0, 0.0, 0.0, 1.0);"), b);
        assertTrue(b.contains("vec4 mc_midTexCoord = vec4(0);"), b);
        assertTrue(s.contains("mc_Entity = vec4(afterglow_entity());"));
    }

    @Test
    void terrainLightmapCoordinateIgnoresTheSpareBits() throws Exception {
        for (VertexLayout layout : new VertexLayout[] {QUAD, FALLBACK}) {
            String s = vert(layout, "void main() { gl_Position = ftransform(); }\n").source();
            assertTrue(s.contains("#define afterglow_MultiTexCoord1 vec4(vec2(UV2 & 255), 0.0, 1.0)"), s);
        }
        String entity = vert(VertexLayout.of(DrawKind.ENTITY), "void main() { gl_Position = ftransform(); }\n").source();
        assertTrue(entity.contains("#define afterglow_MultiTexCoord1 vec4(vec2(UV2), 0.0, 1.0)"));
    }

    @Test
    void entityProgramsAreUnchanged() throws Exception {
        Result r = vert(VertexLayout.of(DrawKind.ENTITY), "attribute vec4 at_tangent;\nvoid main() { gl_Position = ftransform() + at_tangent; }\n");
        assertTrue(body(r).contains("vec4 at_tangent = vec4(0);"));
        assertTrue(body(r).contains("void main() {"));
        assertFalse(r.source().contains("afterglow_main"));
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `terrainQuadFetch`, `quadFetch`, `TEXEL_BUFFER`, `usesQuadFetch`.

- [ ] **Step 3: Extend `VertexLayout`**

In `VertexLayout.java`:

(a) Change the record header and add the constant and accessor:

```java
public record VertexLayout(DrawKind kind, String vertexPrelude, String quadFetchPrelude, String fragmentPrelude,
                           String atlasEpilogue, String fragmentEpilogue) {
    /** The uniform name of the terrain vertex buffer bound as a texel buffer. */
    public static final String TEXEL_BUFFER = "AfterglowQuads";

    /** True for the terrain layout that computes the normal, tangent and mid-texture coordinate per quad. */
    public boolean quadFetch() {
        return !quadFetchPrelude.isEmpty();
    }
```

(b) `SHARED` currently defines `afterglow_MultiTexCoord1` for both kinds. Remove that line from `SHARED` and add it to each kind: in `ENTITY`, after its `afterglow_Normal` line, add

```
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2), 0.0, 1.0)
```

and in `TERRAIN`, replace the line `#define afterglow_Normal vec3(0.0, 1.0, 0.0)` with nothing (it moves to the constants below) and add after `afterglow_Vertex`:

```
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2 & 255), 0.0, 1.0)
        vec4 afterglow_entity() {
            int id = ((UV2.x >> 8) & 255) | (((UV2.y >> 8) & 255) << 8);
            return vec4(id == 0 ? -1.0 : float(id), 0.0, 0.0, 0.0);
        }
```

(c) Add the two terrain endings:

```java
    /** Terrain without the quad fetch: what slice 2 provided. */
    private static final String TERRAIN_CONSTANTS = """
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        """;

    /** Terrain with the quad fetch: the values are assigned in the generated main before the pack's code runs. */
    private static final String TERRAIN_COMPUTED = """
        vec3 afterglow_NormalValue = vec3(0.0, 1.0, 0.0);
        #define afterglow_Normal afterglow_NormalValue
        """;

    /**
     * Reads the quad's corners from the terrain vertex buffer bound as R32 float texels: 7 texels per vertex,
     * position in 0..2, UV0 in 4..5. Sections are aligned to four vertices and terrain is quads only, so the
     * quad's first vertex is the index rounded down to a multiple of four.
     */
    private static final String QUAD_FETCH = """
        uniform samplerBuffer AfterglowQuads;
        vec3 afterglow_cornerPos(int v) {
            int t = v * 7;
            return vec3(texelFetch(AfterglowQuads, t).r, texelFetch(AfterglowQuads, t + 1).r, texelFetch(AfterglowQuads, t + 2).r);
        }
        vec2 afterglow_cornerUv(int v) {
            int t = v * 7 + 4;
            return vec2(texelFetch(AfterglowQuads, t).r, texelFetch(AfterglowQuads, t + 1).r);
        }
        int afterglow_firstCorner() {
            return gl_VertexIndex - (gl_VertexIndex & 3);
        }
        vec3 afterglow_quadNormal() {
            int f = afterglow_firstCorner();
            vec3 p0 = afterglow_cornerPos(f);
            vec3 n = cross(afterglow_cornerPos(f + 1) - p0, afterglow_cornerPos(f + 2) - p0);
            float len = length(n);
            return len > 0.0 ? n / len : vec3(0.0, 1.0, 0.0);
        }
        vec4 afterglow_quadTangent() {
            int f = afterglow_firstCorner();
            vec3 p0 = afterglow_cornerPos(f);
            vec3 e1 = afterglow_cornerPos(f + 1) - p0;
            vec3 e2 = afterglow_cornerPos(f + 2) - p0;
            vec2 uv0 = afterglow_cornerUv(f);
            vec2 d1 = afterglow_cornerUv(f + 1) - uv0;
            vec2 d2 = afterglow_cornerUv(f + 2) - uv0;
            float det = d1.x * d2.y - d2.x * d1.y;
            vec3 n = cross(e1, e2);
            float len = length(n);
            if (det == 0.0 || len == 0.0) {
                return vec4(1.0, 0.0, 0.0, 1.0);
            }
            n /= len;
            vec3 t = (e1 * d2.y - e2 * d1.y) / det;
            vec3 b = (e2 * d1.x - e1 * d2.x) / det;
            t = t - n * dot(n, t);
            float tl = length(t);
            if (tl == 0.0) {
                return vec4(1.0, 0.0, 0.0, 1.0);
            }
            t /= tl;
            return vec4(t, dot(cross(n, t), b) < 0.0 ? -1.0 : 1.0);
        }
        vec4 afterglow_quadMidUv() {
            int f = afterglow_firstCorner();
            vec2 mid = (afterglow_cornerUv(f) + afterglow_cornerUv(f + 1) + afterglow_cornerUv(f + 2) + afterglow_cornerUv(f + 3)) * 0.25;
            return vec4(mid, 0.0, 1.0);
        }
        """;
```

(d) Replace `of` and add `terrainQuadFetch`:

```java
    public static VertexLayout of(DrawKind kind) {
        return kind == DrawKind.TERRAIN
            ? new VertexLayout(kind, TERRAIN + TERRAIN_CONSTANTS, "", TERRAIN_FRAGMENT_PRELUDE, TERRAIN_ATLAS_EPILOGUE, EPILOGUE)
            : new VertexLayout(kind, ENTITY, "", "", "", EPILOGUE);
    }

    /** Terrain with per-quad normal, tangent and mid-texture coordinate. Needs the texel buffer bound. */
    public static VertexLayout terrainQuadFetch() {
        return new VertexLayout(DrawKind.TERRAIN, TERRAIN + TERRAIN_COMPUTED, QUAD_FETCH, TERRAIN_FRAGMENT_PRELUDE,
            TERRAIN_ATLAS_EPILOGUE, EPILOGUE);
    }
```

`quadFetchPrelude` is kept separate from `vertexPrelude` so the rewriter can leave it out when a program does not need it.

- [ ] **Step 4: Extend `GlslRewriter`**

(a) Add `boolean usesQuadFetch` as the last component of `Result`, and pass `false` for it wherever `Result` is constructed today, except as changed below.

(b) Pack attributes. Replace `zeroAttributes(tokens)` and its call with a version that knows the three per-quad names. The call becomes:

```java
        List<String[]> packInputs = new ArrayList<>();
        if (layout != null && stage == Stage.VERTEX) {
            declareAttributes(tokens, layout, packInputs);
        }
```

and the method (same scanning loop as before; only the replacement text differs):

```java
    /** mc_Entity, at_tangent, mc_midTexCoord: supplied by the mod for terrain. Value: the vec4 expression. */
    private static final Map<String, String> SUPPLIED = Map.of(
        "mc_Entity", "afterglow_entity()", "at_tangent", "afterglow_quadTangent()", "mc_midTexCoord", "afterglow_quadMidUv()");

    /**
     * The pack's own vertex inputs have no vertex data behind them. Each becomes a global of the declared type.
     * For terrain, mc_Entity is assigned in the generated main; at_tangent and mc_midTexCoord are too when the
     * layout fetches quads, and otherwise get constants. Everything else reads as zero.
     * packInputs receives {type, name} for each input the generated main must assign.
     */
    private static void declareAttributes(List<Token> tokens, VertexLayout layout, List<String[]> packInputs) {
        boolean terrain = layout.kind() == DrawKind.TERRAIN;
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
            for (String rawName : m.group(4).split(",")) {
                String name = rawName.trim();
                boolean assigned = terrain && SUPPLIED.containsKey(name)
                    && (name.equals("mc_Entity") || layout.quadFetch());
                if (assigned) {
                    packInputs.add(new String[] {type, name});
                    replacement.append(type).append(' ').append(name).append("; ");
                } else if (terrain && name.equals("at_tangent")) {
                    replacement.append(type).append(' ').append(name).append(" = ").append(type)
                        .append("(1.0, 0.0, 0.0, 1.0); ");
                } else {
                    replacement.append(type).append(' ').append(name).append(" = ").append(type).append("(0); ");
                }
            }
            tokens.subList(i, end + 1).clear();
            tokens.add(i, new Token(Kind.SPACE, replacement.toString().stripTrailing() + blank(original.toString()).text()));
        }
    }
```

The fallback constant for `at_tangent` has four components, so it is only valid for the usual `vec4` declaration. Change that branch's condition to `terrain && name.equals("at_tangent") && type.equals("vec4")`, so any other declared type falls through to `type(0)`.

(c) The vertex stage of a terrain program gets a generated `main`, as the fragment stage already does. In the first loop's gbuffer block, widen the `main` rename from the fragment stage to "fragment stage, or terrain vertex stage":

```java
                    boolean wrapsMain = stage == Stage.FRAGMENT || layout.kind() == DrawKind.TERRAIN;
                    if (wrapsMain && t.text().equals("main") && nextIsPunct(tokens, i, "(")) {
```

(d) After the `uses` map is built, decide what the vertex wrapper must compute:

```java
        boolean usesNormal = uses.containsKey("afterglow_Normal");
        boolean fetch = layout != null && stage == Stage.VERTEX && layout.quadFetch()
            && (usesNormal || packInputs.stream().anyMatch(p -> !p[1].equals("mc_Entity")));
```

`packInputs` is filled before this point; if `declareAttributes` currently runs after the `uses` map is built, move its call above step 2 of `rewrite` (it only needs the renamed tokens).

(e) In the header, after `header.append(layout == null ? VERTEX_PRELUDE : layout.vertexPrelude());` add:

```java
            if (fetch) {
                header.append(layout.quadFetchPrelude());
            }
```

(f) Replace the final body assembly with one that also appends the vertex wrapper:

```java
        String body = GlslLexer.join(tokens);
        if (layout != null && stage == Stage.FRAGMENT) {
            body = body + (atlasCalls > 0 ? layout.atlasEpilogue() : "") + layout.fragmentEpilogue();
        } else if (layout != null && layout.kind() == DrawKind.TERRAIN) {
            StringBuilder wrapper = new StringBuilder("\nvoid main() {\n");
            if (fetch && usesNormal) {
                wrapper.append("    afterglow_NormalValue = afterglow_quadNormal();\n");
            }
            for (String[] input : packInputs) {
                wrapper.append("    ").append(input[1]).append(" = ").append(input[0]).append('(')
                    .append(SUPPLIED.get(input[1])).append(");\n");
            }
            wrapper.append("    afterglow_main();\n}\n");
            body = body + wrapper;
        }
        return new Result(header + body, List.copyOf(samplers), List.copyOf(unknown), usesBlock, varyings, fetch);
```

`TERRAIN_COMPUTED` declares `afterglow_NormalValue` with the up vector as its initial value, so a quad-fetch program whose normal is not assigned (it does not use it) still compiles, and the slice 2 tests that assert `#define afterglow_Normal vec3(0.0, 1.0, 0.0)` for `VertexLayout.of(DrawKind.TERRAIN)` keep passing.

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (117 + 10 = 127). Slice 2's `GbufferRewriteTest` must stay green without edits, except `attributesVanillaHasNoDataForReadAsZero`: for the fallback terrain layout `mc_Entity` is now assigned in the generated main and `at_tangent` gets the tangent constant. Update that test's three assertions to: `b.contains("vec4 mc_Entity;")`, `b.contains("vec4 at_tangent = vec4(1.0, 0.0, 0.0, 1.0);")`, `b.contains("vec4 mc_midTexCoord = vec4(0);")`, and its line-count assertion to look for `void afterglow_main()`.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Add the quad-fetch terrain layout to the GLSL rewriter"
```

---

### Task 3: Block table loading, two terrain variants, and the terrain test pack

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`, `ShaderPackLoader.java`, `PackCompiler.java`
- Modify: `core/src/test/java/dev/afterglow/core/VanillaStandIns.java`
- Create: `core/src/test/java/dev/afterglow/core/TerrainCompileTest.java`
- Create: `testpacks/afterglow-terrain-test/shaders/gbuffers_terrain.vsh`, `gbuffers_terrain.fsh`, `final.fsh`, `block.properties`

**Interfaces:**
- Consumes: `BlockProperties.parse`, `VertexLayout.terrainQuadFetch()`, `Result.usesQuadFetch()`.
- Produces:
  - `ShaderPack(String name, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms, String blockProperties)`; `blockProperties` is the file's text, or `""` when the pack has none.
  - `PackCompiler.GbufferProgram` gains two components at the end: `String quadFetchVertexSource` (null for entity programs and for terrain programs that do not need the fetch) and `boolean readsBlockId`.
  - `PackCompiler.CompiledPack` gains `BlockProperties blockProperties` as its last component (never null; `BlockProperties.EMPTY` when the pack has none or no terrain program reads `mc_Entity`).

- [ ] **Step 1: Write the test pack**

`testpacks/afterglow-terrain-test/shaders/block.properties`:

```properties
# Blocks the test pack colours by ID.
block.101=grass_block
block.102=oak_leaves birch_leaves \
          spruce_leaves
block.103=minecraft:tall_grass:half=upper
block.104=water
```

`testpacks/afterglow-terrain-test/shaders/gbuffers_terrain.vsh`:

```glsl
#version 120
attribute vec4 mc_Entity;
attribute vec4 at_tangent;
attribute vec4 mc_midTexCoord;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 normal;
varying vec4 tangent;
varying vec2 midcoord;
varying float blockId;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    normal = gl_Normal;
    tangent = at_tangent;
    midcoord = mc_midTexCoord.xy;
    blockId = mc_Entity.x;
}
```

`testpacks/afterglow-terrain-test/shaders/gbuffers_terrain.fsh`:

```glsl
#version 120
uniform sampler2D texture;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 normal;
varying vec4 tangent;
varying vec2 midcoord;
varying float blockId;

/* DRAWBUFFERS:0123 */
void main() {
    vec4 albedo = texture2D(texture, texcoord) * tint;
    vec3 idColor = albedo.rgb;
    if (blockId > 100.5 && blockId < 101.5) idColor = vec3(1.0, 0.0, 0.0);
    if (blockId > 101.5 && blockId < 102.5) idColor = vec3(0.0, 0.0, 1.0);
    if (blockId > 102.5 && blockId < 103.5) idColor = vec3(1.0, 1.0, 0.0);
    if (blockId > 103.5 && blockId < 104.5) idColor = vec3(0.0, 1.0, 1.0);
    gl_FragData[0] = vec4(idColor, albedo.a);
    gl_FragData[1] = vec4(normal * 0.5 + 0.5, 1.0);
    gl_FragData[2] = vec4(tangent.xyz * 0.5 + 0.5, tangent.w * 0.5 + 0.5);
    // Distance from the sprite centre, scaled so a 16-pixel sprite in a 1024 atlas spans 0..1.
    gl_FragData[3] = vec4(abs(texcoord - midcoord) * 128.0, 0.0, 1.0);
}
```

`testpacks/afterglow-terrain-test/shaders/final.fsh` (bands: normals, block IDs, tangents, mid-texture distance):

```glsl
#version 120
uniform sampler2D colortex0;
uniform sampler2D colortex1;
uniform sampler2D colortex2;
uniform sampler2D colortex3;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex1, texcoord).rgb;
    if (texcoord.x > 0.75) {
        color = texture2D(colortex3, texcoord).rgb;
    } else if (texcoord.x > 0.5) {
        color = texture2D(colortex2, texcoord).rgb;
    } else if (texcoord.x > 0.25) {
        color = texture2D(colortex0, texcoord).rgb;
    }
    gl_FragColor = vec4(color, 1.0);
}
```

- [ ] **Step 2: Write the failing tests**

`VanillaStandIns.java` needs no new include files: the quad fetch declares its own `samplerBuffer`.

`core/src/test/java/dev/afterglow/core/TerrainCompileTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TerrainCompileTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static CompiledPack compile(Path root, String name) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load(name, files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static CompiledPack testPack(String name) throws Exception {
        return compile(Path.of(System.getProperty("afterglow.testpacks")).resolve(name), name);
    }

    @Test
    void theTerrainTestPackHasBothVertexVariantsAndABlockTable() throws Exception {
        CompiledPack pack = testPack("afterglow-terrain-test");
        GbufferProgram terrain = pack.gbufferPrograms().get(0);
        assertEquals(DrawKind.TERRAIN, terrain.kind());
        assertNotNull(terrain.quadFetchVertexSource());
        assertTrue(terrain.quadFetchVertexSource().contains("uniform samplerBuffer AfterglowQuads;"));
        assertFalse(terrain.vertexSource().contains("samplerBuffer"));
        assertTrue(terrain.readsBlockId());
        assertArrayEquals(new int[] {0, 1, 2, 3}, pack.gbufferTargets());
        assertEquals(101, pack.blockProperties().idFor("minecraft", "grass_block", Map.of()));
        assertEquals(102, pack.blockProperties().idFor("minecraft", "spruce_leaves", Map.of()));
        assertEquals(103, pack.blockProperties().idFor("minecraft", "tall_grass", Map.of("half", "upper")));
        assertEquals(0, pack.blockProperties().idFor("minecraft", "tall_grass", Map.of("half", "lower")));
    }

    @Test
    void bothTerrainVariantsCompileInEveryVanillaForm() throws Exception {
        GbufferProgram terrain = testPack("afterglow-terrain-test").gbufferPrograms().get(0);
        for (String vertex : List.of(terrain.vertexSource(), terrain.quadFetchVertexSource())) {
            for (String defines : List.of("", "#define MULTIDRAW_TERRAIN\n", "#define ALPHA_CUTOUT 0.5\n",
                    "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.1\n")) {
                String expanded = IncludeExpander.expand(PackCompiler.withDefines(vertex, defines), VanillaStandIns.INCLUDES);
                assertEquals(Optional.empty(), validator.validate(expanded, GlslRewriter.Stage.VERTEX, "terrain"), defines);
            }
        }
    }

    @Test
    void earlierTestPacksNeedNoQuadFetchVariantOrBlockTable() throws Exception {
        CompiledPack gbuffers = testPack("afterglow-gbuffers-test");
        GbufferProgram terrain = gbuffers.gbufferPrograms().get(0);
        assertNotNull(terrain.quadFetchVertexSource(), "it reads gl_Normal");
        assertTrue(gbuffers.blockProperties().isEmpty());
        CompiledPack passthrough = testPack("afterglow-passthrough");
        assertNull(passthrough.gbufferPrograms().get(0).quadFetchVertexSource());
        assertFalse(passthrough.gbufferPrograms().get(0).readsBlockId());
        assertTrue(testPack("afterglow-test").blockProperties().isEmpty());
    }

    @Test
    void entityProgramsNeverGetAQuadFetchVariant() throws Exception {
        for (GbufferProgram program : testPack("afterglow-gbuffers-test").gbufferPrograms()) {
            if (program.kind() == DrawKind.ENTITY) {
                assertNull(program.quadFetchVertexSource());
                assertFalse(program.readsBlockId());
            }
        }
    }

    @Test
    void blockTableIsDroppedWhenNoTerrainProgramReadsTheId(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/block.properties"), "block.5=stone\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "void main() { gl_Position = ftransform(); }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "void main() { gl_FragData[0] = vec4(1.0); }\n");
        assertTrue(compile(tmp, "p").blockProperties().isEmpty());
    }

    @Test
    void blockTableSurvivesWhenGbufferProgramsAreSkipped(@TempDir Path tmp) throws Exception {
        // Fallback from slice 2: broken gbuffer programs, working final. No terrain program runs, so no table.
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/block.properties"), "block.5=stone\n");
        Files.writeString(tmp.resolve("shaders/final.fsh"), "void main() { gl_FragColor = vec4(1.0); }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.vsh"), "attribute vec4 mc_Entity;\nvoid main() { gl_Position = ftransform() * mc_Entity.x; }\n");
        Files.writeString(tmp.resolve("shaders/gbuffers_terrain.fsh"), "void main() { gl_FragData[0] = nope; }\n");
        CompiledPack pack = compile(tmp, "p");
        assertNotNull(pack.gbufferError());
        assertTrue(pack.blockProperties().isEmpty());
    }
}
```

- [ ] **Step 3: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `quadFetchVertexSource`, `readsBlockId`, `blockProperties`.

- [ ] **Step 4: Implement**

(a) `ShaderPack.java`: add the fourth component.

```java
public record ShaderPack(String name, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms,
                         String blockProperties) {
```

(b) `ShaderPackLoader.load`: change the final `return` to read the file.

```java
        return new ShaderPack(name, List.copyOf(programs), List.copyOf(gbuffers),
            files.read("shaders/block.properties").orElse(""));
```

(c) `PackCompiler.java`:

- `GbufferProgram` becomes:

```java
    /**
     * One pack gbuffer program rewritten for one kind of draw. quadFetchVertexSource is the vertex stage that
     * computes per-quad values from the terrain vertex buffer; it is null when the program does not need it.
     */
    public record GbufferProgram(DrawKind kind, String programName, String vertexSource, String fragmentSource,
                                 int[] drawBuffers, List<String> samplers, boolean usesUniformBlock,
                                 String quadFetchVertexSource, boolean readsBlockId) {}
```

- `CompiledPack` gains `BlockProperties blockProperties` as its last component.
- In `compileGbuffers`, after `vertex` and `fragment` are rewritten and validated for a `TERRAIN` program, add the second variant:

```java
            String quadFetchVertex = null;
            boolean readsBlockId = false;
            if (kind == DrawKind.TERRAIN) {
                // The generated main assigns mc_Entity exactly when the pack declares that attribute.
                readsBlockId = vertex.source().contains("mc_Entity = ");
                GlslRewriter.Result fetch;
                try {
                    fetch = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX,
                        VertexLayout.terrainQuadFetch(), new int[0], GlslRewriter.Varyings.NONE);
                } catch (PackException e) {
                    throw new PackException(e.getMessage(), vertexFile, 0);
                }
                if (fetch.usesQuadFetch()) {
                    for (String defines : forms) {
                        check(validator, IncludeExpander.expand(withDefines(fetch.source(), defines), vanillaIncludes),
                            Stage.VERTEX, program.name(), program.vertex(), vertexFile);
                    }
                    quadFetchVertex = fetch.source();
                }
            }
```

  Pass `quadFetchVertex, readsBlockId` as the last two arguments of `new GbufferProgram(...)`.
- Both variants must agree on varying locations, or one fragment stage could not serve both. They do: `locateVaryings` assigns locations from the pack's own declarations in order, and the quad-fetch prelude declares no `out` variables. `bothTerrainVariantsCompileInEveryVanillaForm` does not check this; add to that test, after the loop: `assertEquals(locations(terrain.vertexSource()), locations(terrain.quadFetchVertexSource()))` with a helper that collects every `layout(location = N) out TYPE NAME;` line of a source in order.
- `Gbuffers` (the private result record) gains `boolean readsBlockId`: true when any compiled terrain program does.
- In `compile`, build the table only when it is needed:

```java
        BlockProperties blockProperties = gbuffers.readsBlockId() && !pack.blockProperties().isEmpty()
            ? BlockProperties.parse(pack.blockProperties()) : BlockProperties.EMPTY;
```

  and pass it as the last argument of `new CompiledPack(...)`. In the catch branch that records `gbufferError`, `gbuffers` is the empty result with `readsBlockId` false, so the table is empty.

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (127 + 6 = 133).
If `bothTerrainVariantsCompileInEveryVanillaForm` fails with a shaderc error, print the rewritten source and fix `VertexLayout` or `GlslRewriter`, adding a `QuadFetchRewriteTest` case for the construct first. Do not weaken the test pack.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Compile quad-fetch terrain variants, load block.properties, add the terrain test pack"
```

---

### Task 4: Always-on hooks: lightmap mask, texel-buffer usage, quad alignment

After this task the game must look and perform exactly like before with no pack: the three hooks are in place but nothing uses them yet.

**Files:**
- Create: `src/main/java/dev/afterglow/mod/TerrainData.java`
- Create: `src/main/java/dev/afterglow/mod/mixin/TerrainBufferMixin.java`, `LightmapMaskMixin.java`
- Modify: `src/main/resources/afterglow.mixins.json`

**Interfaces:**
- Produces: `TerrainData.texelUsageApplied`, `TerrainData.alignmentApplied`, `TerrainData.lightmapMaskApplied` (static booleans set when the hooks run); `TerrainData.quadFetchAvailable()` (both buffer hooks applied and the game is using multi-draw indirect); `TerrainData.blockIdsAvailable()` (the mask applied); `TerrainData.logOnce(String)`.

- [ ] **Step 1: `TerrainData`**

```java
package dev.afterglow.mod;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;

/** Which of the always-on terrain hooks took effect, and what the mod may therefore do. */
public final class TerrainData {
    public static volatile boolean texelUsageApplied;
    public static volatile boolean alignmentApplied;
    public static volatile boolean lightmapMaskApplied;
    private static final Set<String> LOGGED = new HashSet<>();

    private TerrainData() {}

    /** True when a terrain vertex shader may read its quad's corners from the vertex buffer. */
    public static boolean quadFetchAvailable() {
        if (!texelUsageApplied || !alignmentApplied) {
            logOnce("Terrain normals, tangents and mid-texture coordinates are off: the terrain buffer hooks did not apply");
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer == null || !mc.levelRenderer.isChunkRenderingUsingMultiDrawIndirect()) {
            logOnce("Terrain normals, tangents and mid-texture coordinates are off: the game is not using multi-draw indirect");
            return false;
        }
        return true;
    }

    /** True when block IDs may be written into the spare lightmap bits. */
    public static boolean blockIdsAvailable() {
        if (!lightmapMaskApplied) {
            logOnce("Block IDs (mc_Entity) are off: vanilla's lightmap lookup could not be masked");
            return false;
        }
        return true;
    }

    public static synchronized void logOnce(String message) {
        if (LOGGED.add(message)) {
            AfterglowMod.LOGGER.warn(message);
        }
    }
}
```

- [ ] **Step 2: The buffer hooks**

`mixin/TerrainBufferMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.afterglow.mod.TerrainData;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Terrain vertex buffers must be readable as texel buffers, and every section must start on a quad boundary,
 * so a vertex shader can find its quad's corners. Neither can be changed after the buffers exist.
 */
@Mixin(SectionRenderDispatcher.class)
abstract class TerrainBufferMixin {
    private static final String INIT =
        "Lcom/mojang/blaze3d/vertex/UberGpuBuffer;<init>(Ljava/lang/String;IIILcom/mojang/blaze3d/vertex/StagingBuffer;)V";

    @ModifyArg(method = "lambda$new$0", require = 0, at = @At(value = "INVOKE", target = INIT, ordinal = 0), index = 1)
    private int afterglow$texelUsage(int usage) {
        TerrainData.texelUsageApplied = true;
        return usage | GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER;
    }

    @ModifyArg(method = "lambda$new$0", require = 0, at = @At(value = "INVOKE", target = INIT, ordinal = 0), index = 3)
    private int afterglow$quadAlignment(int vertexSize) {
        TerrainData.alignmentApplied = true;
        return vertexSize * 4;
    }
}
```

- [ ] **Step 3: The lightmap mask**

`mixin/LightmapMaskMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.pipeline.ShaderSource;
import com.mojang.renderpearl.frontend.shaders.GlslCompiler;
import dev.afterglow.mod.TerrainData;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The high byte of each lightmap coordinate component carries the pack's block ID for terrain. Vanilla's lookup
 * is replaced with the same function plus a mask, so vanilla-shaded terrain is unaffected by those bits.
 */
@Mixin(GlslCompiler.class)
abstract class LightmapMaskMixin {
    private static final String INCLUDE = "minecraft:sample_lightmap.glsl";
    private static final String MASKED = """
        #ifndef MINECRAFT_SAMPLE_LIGHTMAP_GLSL
        #define MINECRAFT_SAMPLE_LIGHTMAP_GLSL
        vec4 sample_lightmap(sampler2D lightMap, ivec2 uv) {
            uv = uv & 255;
            return texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
        }
        #endif
        """;

    @Inject(method = "processInclude", at = @At("RETURN"), cancellable = true, require = 0)
    private void afterglow$maskLightmap(ShaderSource source, String name,
                                        CallbackInfoReturnable<ShaderSource.CachedIncludeSource> cir) {
        if (INCLUDE.equals(name)) {
            TerrainData.lightmapMaskApplied = true;
            cir.setReturnValue(ShaderSource.CachedIncludeSource.create(
                Identifier.fromNamespaceAndPath("minecraft", "sample_lightmap.glsl"), MASKED));
        }
    }
}
```

Before relying on `MASKED`, print vanilla's file and confirm the function body and the include guard name match, so the replacement differs only by the mask line:

```bash
unzip -p ~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar assets/minecraft/shaders/include/sample_lightmap.glsl
```

Expected: a guard, and `vec4 sample_lightmap(sampler2D lightMap, ivec2 uv)` returning `texture(lightMap, clamp((uv / 256.0) + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)))`. Copy the guard name and any other content of the real file into `MASKED` exactly, adding only `uv = uv & 255;`. The original include result is replaced, not freed; it is one small allocation per compile of a shader that includes it, released by the game when its compiler closes.

Add `"LightmapMaskMixin"` and `"TerrainBufferMixin"` to the `client` list in `afterglow.mixins.json`.

- [ ] **Step 4: Build and verify in game**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`.

Launch with no pack on Vulkan (`bash .superpowers/sdd/launch.sh t4-nopack vulkan "" 6`), then OpenGL. For each, capture the window and read the image. Expected: the world looks like vanilla, lighting included; the log has no errors and none of the three "are off" warnings. Add a temporary log line printing the three `TerrainData` flags from `PackManager.endOfLevel` on the first frame, confirm all three are `true` on both backends, and remove it.

Then run `afterglow-gbuffers-test` on Vulkan. Expected: the slice 2 bands, unchanged.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add the always-on terrain hooks: lightmap mask, texel usage, quad alignment"
```

---

### Task 5: Quad-fetch terrain variants and the texel-buffer binding

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PipelineVariants.java`, `mixin/FrontendRenderPassMixin.java`

**Interfaces:**
- Consumes: `GbufferProgram.quadFetchVertexSource()`, `VertexLayout.TEXEL_BUFFER`, `TerrainData.quadFetchAvailable()`.
- Produces: `PipelineVariants.needsQuads(CompiledRenderPipeline)` (public): true for terrain variants compiled with the quad fetch.

- [ ] **Step 1: Build the terrain variant with the quad fetch when it can be used**

In `PipelineVariants.java`:

- Add the field `private final Set<CompiledRenderPipeline> needsQuads = Collections.newSetFromMap(new IdentityHashMap<>());`, the field `private Identifier quadFetchId;` and the method

```java
    public boolean needsQuads(CompiledRenderPipeline pipeline) {
        return needsQuads.contains(pipeline);
    }
```

  and clear `needsQuads` in `close()`.
- In `warm()`, where program identifiers are registered, register a second identifier for a terrain program that has a quad-fetch vertex stage:

```java
            if (program.quadFetchVertexSource() != null && TerrainData.quadFetchAvailable()) {
                quadFetchId = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/gbuffers/"
                    + program.programName() + "_terrain_quads");
                packSource.put(quadFetchId, program.quadFetchVertexSource(), program.fragmentSource());
            }
```

- In `build`, for a mapped program, choose the variant. Replace the block from `Identifier id = programIds.get(kind);` to the end of the method with:

```java
        boolean quads = kind == DrawKind.TERRAIN && quadFetchId != null;
        CompiledRenderPipeline compiled = null;
        if (quads) {
            try {
                compiled = compileProgram(original, program, quadFetchId, variantStates, true);
                needsQuads.add(compiled);
            } catch (PackException e) {
                // The pack must still load: fall back to the slice 2 terrain program for every terrain pipeline.
                TerrainData.logOnce("Terrain normals, tangents and mid-texture coordinates are off: " + e.getMessage());
                quadFetchId = null;
            }
        }
        if (compiled == null) {
            compiled = compileProgram(original, program, programIds.get(kind), variantStates, false);
        }
        if (program.usesUniformBlock()) {
            needsUniforms.add(compiled);
        }
        cache.put(original, compiled);
    }

    private CompiledRenderPipeline compileProgram(RenderPipeline original, GbufferProgram program, Identifier id,
                                                  ColorTargetState[] states, boolean quads) throws PackException {
        Map<ShaderType, Identifier> shaders = new EnumMap<>(ShaderType.class);
        shaders.put(ShaderType.VERTEX, id);
        shaders.put(ShaderType.FRAGMENT, id);
        List<BindGroupLayout> layouts = new ArrayList<>(original.getBindGroupLayouts());
        BindGroupLayout.Builder extra = BindGroupLayout.builder();
        if (program.usesUniformBlock()) {
            extra.withUniform(UniformLayout.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
        }
        if (quads) {
            extra.withUniform(VertexLayout.TEXEL_BUFFER, UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT);
        }
        if (program.usesUniformBlock() || quads) {
            layouts.add(extra.build());
        }
        return compile(new Variant(original, shaders, layouts, states), packSource,
            program.programName() + " for " + original.getLocation());
    }
```

  Add the import `dev.afterglow.core.VertexLayout`.
- If the first terrain pipeline's quad-fetch compile fails, `quadFetchId` becomes null and the pipelines built after it use the slice 2 program. Pipelines built before the failure are not possible: it is the first terrain pipeline that fails or succeeds, since all four use the same shader source.

- [ ] **Step 2: Bind the texel buffer**

Replace `mixin/FrontendRenderPassMixin.java` with:

```java
package dev.afterglow.mod.mixin;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.frontend.FrontendRenderPass;
import dev.afterglow.core.UniformLayout;
import dev.afterglow.core.VertexLayout;
import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.GbufferPass;
import dev.afterglow.mod.PassRunner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FrontendRenderPass.class)
abstract class FrontendRenderPassMixin {
    /** True while the pass's current pipeline is a terrain variant that reads its quad's corners. */
    @Unique
    private boolean afterglow$needsQuads;

    /** Vanilla binds its own uniforms after choosing a pipeline; it knows nothing of the pack's block. */
    @Inject(method = "setPipeline", at = @At("TAIL"))
    private void afterglow$bindPackUniforms(CompiledRenderPipeline pipeline, CallbackInfo ci) {
        PassRunner runner = GbufferPass.active;
        afterglow$needsQuads = runner != null && runner.variants().needsQuads(pipeline);
        if (runner != null && runner.variants().needsUniforms(pipeline)) {
            try {
                ((RenderPass) (Object) this).setUniform(UniformLayout.BLOCK_NAME, runner.uniformBuffer());
            } catch (RuntimeException e) {
                AfterglowMod.packs().failDuringFrame("the pack's uniforms could not be bound: " + e.getMessage(), e);
            }
        }
    }

    /** The terrain vertex buffer is bound a second time, as the texel buffer the quad fetch reads. */
    @Inject(method = "setVertexBuffer", at = @At("TAIL"), require = 0)
    private void afterglow$bindQuads(int slot, GpuBufferSlice slice, CallbackInfo ci) {
        if (afterglow$needsQuads && slot == 0) {
            try {
                if (slice.offset() != 0) {
                    throw new IllegalStateException("terrain vertex slice starts at byte " + slice.offset());
                }
                ((RenderPass) (Object) this).setUniform(VertexLayout.TEXEL_BUFFER, slice.buffer());
            } catch (RuntimeException e) {
                AfterglowMod.packs().failDuringFrame("the terrain vertex buffer could not be read by the shader: "
                    + e.getMessage(), e);
            }
        }
    }
}
```

A non-zero slice offset would make the shader read the wrong texels, so it is treated as a failure and the pack is turned off after the frame, instead of drawing wrong normals.

- [ ] **Step 3: Build**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 4: Verify in game on both backends**

```bash
cp -r testpacks/afterglow-terrain-test run/shaderpacks/
bash .superpowers/sdd/launch.sh t5-vk vulkan afterglow-terrain-test 10
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .superpowers/sdd/cap.ps1 -Name t5-vk
```

Read the captured image. Expected, for terrain (bands are quarters of the screen, left to right):

- Band 1, normals: top faces one green, the four side directions four distinct colours, undersides a fifth; every face of one orientation has exactly the same colour, including across chunk borders.
- Band 2: albedo, since no block IDs are written yet (Task 6).
- Band 3, tangents: one flat colour per face orientation, different orientations different.
- Band 4, mid-texture distance: on every block face a dark centre brightening towards the face's edges, repeating per block, with no noise.
- The log has no errors and no "are off" warnings.

Repeat on OpenGL. Then run `afterglow-gbuffers-test`: its normals band must now show per-face colours on terrain instead of one flat colour.

- [ ] **Step 5: Exercise the fallback**

Temporarily make `TerrainData.quadFetchAvailable()` return `false` (after its first log line), rebuild, run `afterglow-terrain-test` on Vulkan. Expected: band 1 is one flat colour on all terrain, band 3 one flat colour, band 4 shows the full texture-coordinate range, the pack loads, one warning in the log, no errors. Revert the change.

- [ ] **Step 6: Commit**

```bash
git add -A
git commit -m "Compute terrain normals, tangents and mid-texture coordinates per quad"
```

---

### Task 6: Block IDs

**Files:**
- Create: `src/main/java/dev/afterglow/mod/BlockIds.java`
- Create: `src/main/java/dev/afterglow/mod/mixin/SectionCompilerMixin.java`, `BufferBuilderMixin.java`
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java`, `src/main/resources/afterglow.mixins.json`

**Interfaces:**
- Consumes: `CompiledPack.blockProperties()`, `BlockProperties.idFor`, `TerrainData.blockIdsAvailable()`.
- Produces:
  - `BlockIds.install(BlockProperties table)` and `BlockIds.clear()`: set or remove the active table, and rebuild chunks when the effective table changed.
  - `BlockIds.bitsFor(BlockState state)`: the value to OR into the packed light, 0 when no table is active. Safe to call from meshing threads.
  - Mixin duck interface `BlockBitsHolder` on `BufferBuilder`: `void afterglow$setHolder(int[] holder)`, `int[] afterglow$holder()`.

- [ ] **Step 1: Confirm the game APIs this task uses**

```bash
JAR=~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar
"$JAVA_HOME/bin/javap" -cp "$JAR" net.minecraft.world.level.block.state.properties.Property 'net.minecraft.world.level.block.state.properties.Property$Value' net.minecraft.client.renderer.LevelRenderer | grep -E 'Value|getName|valueName|property\(\)|value\(\)|allChanged|reload|invalidateCompiledGeometry'
```

Expected: `Property.Value` is a record with `property()` and `value()`, and a way to get the value's name (`valueName()` on `Value`, or `Property.getName(T)`); and a public no-argument `LevelRenderer` method that rebuilds all chunks (the one the F3+A "reload chunks" key calls; find it with `javap -c` on the class that handles debug keys if the grep does not show it). Use the names printed. If no such method exists, call `invalidateCompiledGeometry` with the arguments the game itself passes.

- [ ] **Step 2: `BlockIds`**

```java
package dev.afterglow.mod;

import dev.afterglow.core.BlockProperties;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The active pack's block IDs, resolved once per pack load into an array indexed by the game's block state
 * id, pre-shifted into the spare bits of the packed lightmap coordinate.
 */
public final class BlockIds {
    private static final int[] NONE = new int[0];
    /** Read by meshing threads; replaced as a whole, never modified in place. */
    private static volatile int[] bits = NONE;

    private BlockIds() {}

    /** The value to OR into a terrain vertex's packed light for this block state; 0 when no table is active. */
    public static int bitsFor(BlockState state) {
        int[] table = bits;
        if (table.length == 0) {
            return 0;
        }
        int id = Block.getId(state);
        return id >= 0 && id < table.length ? table[id] : 0;
    }

    public static boolean active() {
        return bits.length != 0;
    }

    static void install(BlockProperties table) {
        if (table.isEmpty() || !TerrainData.blockIdsAvailable()) {
            clear();
            return;
        }
        int size = Block.BLOCK_STATE_REGISTRY.size();
        int[] resolved = new int[size];
        Map<String, String> stateValues = new HashMap<>();
        for (int i = 0; i < size; i++) {
            BlockState state = Block.BLOCK_STATE_REGISTRY.byId(i);
            if (state == null) {
                continue;
            }
            Identifier key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
            stateValues.clear();
            state.getValues().forEach(value -> stateValues.put(value.property().getName(), value.valueName()));
            int id = table.idFor(key.getNamespace(), key.getPath(), stateValues);
            // Low byte into the high byte of the first lightmap component, high byte into that of the second.
            resolved[i] = ((id & 0xFF) << 8) | (((id >> 8) & 0xFF) << 24);
        }
        replace(resolved);
    }

    static void clear() {
        replace(NONE);
    }

    private static void replace(int[] next) {
        boolean changed = !Arrays.equals(bits, next);
        bits = next;
        if (changed) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.levelRenderer != null && mc.level != null) {
                mc.levelRenderer.allChanged();
            }
        }
    }
}
```

Replace `value.valueName()` and `mc.levelRenderer.allChanged()` with the names Step 1 printed if they differ.

- [ ] **Step 3: The mesher hooks**

`mixin/BufferBuilderMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Terrain vertices carry the current block's ID in the spare high bytes of their lightmap coordinate. */
@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMixin implements BlockBitsHolder {
    @Shadow @Final private boolean blockFormat;

    /** One int shared with the section compile that owns this builder; null for every other builder. */
    @Unique
    private int[] afterglow$holder;

    @Override
    public void afterglow$setHolder(int[] holder) {
        this.afterglow$holder = holder;
    }

    @Override
    public int[] afterglow$holder() {
        return afterglow$holder;
    }

    /** Block and model quads. */
    @ModifyVariable(method = "addVertex(FFFIFFIIFFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 0)
    private int afterglow$quadLight(int light) {
        int[] holder = afterglow$holder;
        return holder != null && blockFormat ? light | holder[0] : light;
    }

    /** Fluids. */
    @ModifyVariable(method = "setLight(I)Lcom/mojang/blaze3d/vertex/VertexConsumer;", at = @At("HEAD"), argsOnly = true,
        ordinal = 0, require = 0)
    private int afterglow$fluidLight(int light) {
        int[] holder = afterglow$holder;
        return holder != null && blockFormat ? light | holder[0] : light;
    }
}
```

`mixin/BlockBitsHolder.java`:

```java
package dev.afterglow.mod.mixin;

/** Implemented on BufferBuilder by BufferBuilderMixin. */
public interface BlockBitsHolder {
    void afterglow$setHolder(int[] holder);

    int[] afterglow$holder();
}
```

`mixin/SectionCompilerMixin.java`:

```java
package dev.afterglow.mod.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.BufferBuilder;
import dev.afterglow.mod.BlockIds;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * While a section is meshed, the ID bits of the block being meshed are kept in one int per meshing thread.
 * Each layer's builder is handed that int once, so writing a vertex costs an array read and an OR.
 */
@Mixin(SectionCompiler.class)
abstract class SectionCompilerMixin {
    @Unique
    private static final ThreadLocal<int[]> AFTERGLOW_BITS = ThreadLocal.withInitial(() -> new int[1]);

    @Inject(method = "compile", at = @At("HEAD"), require = 0)
    private void afterglow$begin(CallbackInfoReturnable<?> cir) {
        AFTERGLOW_BITS.get()[0] = 0;
    }

    /** Once per block. */
    @ModifyExpressionValue(method = "compile", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/chunk/RenderSectionRegion;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState afterglow$currentBlock(BlockState state) {
        if (BlockIds.active()) {
            AFTERGLOW_BITS.get()[0] = BlockIds.bitsFor(state);
        }
        return state;
    }

    /** Once per layer per section: after that the builder already has its holder. */
    @Inject(method = "getOrBeginLayer", at = @At("RETURN"), require = 0)
    private void afterglow$attach(CallbackInfoReturnable<BufferBuilder> cir) {
        BlockBitsHolder builder = (BlockBitsHolder) cir.getReturnValue();
        if (builder.afterglow$holder() == null) {
            builder.afterglow$setHolder(AFTERGLOW_BITS.get());
        }
    }
}
```

`getOrBeginLayer` runs for every quad; the `ThreadLocal` is read only the first time a builder is seen, which is once per layer per section. The per-block hook reads the `ThreadLocal` once per block and only while a table is active.

If `@Inject(HEAD)` on `compile` with a bare `CallbackInfoReturnable` does not match the method's signature under Mixin's rules, write out the four parameters (`SectionPos`, `RenderSectionRegion`, `VertexSorting`, `SectionBufferBuilderPack`) before it.

Add `"BufferBuilderMixin"` and `"SectionCompilerMixin"` to the `client` list in `afterglow.mixins.json`. `BlockBitsHolder` is an interface, not a mixin, and is not listed. Mixin may refuse to load a non-mixin class from its own package: if the game reports that at launch, move `BlockBitsHolder` to `dev.afterglow.mod` and import it from there.

- [ ] **Step 4: Install the table with the pack**

In `PackManager.java`:

- In `reload()`, directly after `runner = PassRunner.create(compiled, ++generation);` add `BlockIds.install(compiled.blockProperties());`, and log the table's warnings and skipped preprocessor lines:

```java
            for (String warning : compiled.blockProperties().warnings()) {
                AfterglowMod.LOGGER.warn("Pack {}: {}", config.pack, warning);
            }
            if (compiled.blockProperties().skippedPreprocessorLines() > 0) {
                AfterglowMod.LOGGER.warn("Pack {}: {} preprocessor lines in block.properties were skipped; every block entry is used",
                    config.pack, compiled.blockProperties().skippedPreprocessorLines());
            }
```

- In `closeRunner()`, add `BlockIds.clear();` as its first statement. `reload()` closes the old runner before creating the new one, so a reload with the same table clears and reinstalls it and would rebuild chunks twice. Avoid that: instead of clearing in `closeRunner()`, call `BlockIds.clear()` at the three places a pack stops being active without a new one replacing it: in `reload()` when `config.pack` is empty, in `fail(...)`, and when the toggle key turns the pack off; and call `BlockIds.install(...)` again when the toggle key turns it back on (keep the last compiled table in a field for that).

- [ ] **Step 5: Build**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`.

- [ ] **Step 6: Verify in game on both backends**

Run `afterglow-terrain-test` on Vulkan near grass, trees, tall grass and water. Capture and read the image. Expected in band 2: grass blocks red, leaves blue, the upper half of tall grass yellow and its lower half normal, water unchanged (water is translucent terrain and still vanilla-shaded, so it must look like ordinary water, correctly lit); every other block shows its normal albedo.

Then, in this order, checking the image each time:
1. Ask the user to press F10 (pack off). Expected: chunks rebuild once; the world looks exactly like vanilla, including lighting in a cave and at night.
2. F10 again. Expected: chunks rebuild once; band 2 colours return.
3. Launch with no pack. Expected: vanilla, and the log shows no chunk rebuild caused by the mod.
4. Launch `afterglow-gbuffers-test` (no block table). Expected: its lightmap band looks as in slice 2, proving the mask in the terrain prelude.

Repeat the first check on OpenGL.

- [ ] **Step 7: Commit**

```bash
git add -A
git commit -m "Supply block IDs to terrain programs from block.properties"
```

---

### Task 7: Budgets, verification matrix, a real pack, README

**Files:**
- Create: `src/main/java/dev/afterglow/mod/MeshTimer.java`
- Modify: `src/main/java/dev/afterglow/mod/mixin/SectionCompilerMixin.java`, `README.md`

- [ ] **Step 1: Meshing timer**

`MeshTimer.java`:

```java
package dev.afterglow.mod;

import java.util.concurrent.atomic.AtomicLong;

/** Optional section-compile timing, for the meshing budget. Enabled with -Dafterglow.meshTimes=true. */
public final class MeshTimer {
    public static final boolean ENABLED = Boolean.getBoolean("afterglow.meshTimes");
    private static final AtomicLong NANOS = new AtomicLong();
    private static final AtomicLong SECTIONS = new AtomicLong();

    private MeshTimer() {}

    public static void add(long nanos) {
        NANOS.addAndGet(nanos);
        long count = SECTIONS.incrementAndGet();
        if (count % 2000 == 0) {
            AfterglowMod.LOGGER.info("Meshing: {} sections, avg {} us per section", count, NANOS.get() / count / 1000);
        }
    }

    public static void reset() {
        NANOS.set(0);
        SECTIONS.set(0);
    }
}
```

In `SectionCompilerMixin`, add a second `ThreadLocal<long[]>` start time set in the `HEAD` hook when `MeshTimer.ENABLED`, and an `@Inject(method = "compile", at = @At("RETURN"), require = 0)` that calls `MeshTimer.add(System.nanoTime() - start)` when enabled. The same timer must exist in the "before" build: measure the baseline by checking out the commit before Task 1, applying only `MeshTimer` and a two-hook timing mixin there on a scratch branch that is never merged.

- [ ] **Step 2: Pin the scene and measure**

Ask the user to run, in the dev world, then quit to the title screen:

```
/gamemode spectator
/tp @s 0 100 0 0 20
/time set noon
/gamerule doDaylightCycle false
/gamerule doWeatherCycle false
/weather clear
```

Before measuring, confirm from the log of a test launch that the player is in spectator mode at that position (the frame capture shows no survival HUD and the expected view). If it cannot be confirmed, stop and ask again; do not measure.

Meshing budget: for the baseline build and this build with `afterglow-terrain-test` active, launch with `-Dafterglow.meshTimes=true`, wait for the loaded area to finish meshing (the average stops changing over two log lines), record the average microseconds per section; five launches each, alternating. Compare medians. Expected: this build's median is at most 1.05 times the baseline's.

Frame-time budget: slice 2 build (`76ff146`, on a scratch worktree) with `afterglow-gbuffers-test` against this build with `afterglow-terrain-test`, `-Dafterglow.frameTimes=true`, three launches each, alternating, median of the per-run medians after warm-up. Expected: at most 1.05. The two packs differ (four buffers against three), so also record this build with `afterglow-gbuffers-test` and report all three.

Vertex size: log `DefaultVertexFormat.BLOCK.getVertexSize()` once at startup behind `-Dafterglow.meshTimes=true`. Expected: 28.

A miss on any budget: profile, report the numbers and the profile summary to the user, and stop for their decision.

- [ ] **Step 3: Verification matrix**

On Vulkan, then OpenGL, with `afterglow-terrain-test`:

1. The four bands as described in Tasks 5 and 6.
2. Improved transparency on and off.
3. No pack, and the pack toggled off: terrain, water and lighting look like vanilla by day, at night (`/time set midnight`) and in a cave.
4. Pack on/off rebuilds chunks once each way.
5. `afterglow-test`, `afterglow-gbuffers-test`, `afterglow-passthrough` look as before, except that the gbuffers test's normals band now varies per face.
6. Ask the user: F9 after editing `block.properties` (give stone an ID the fragment shader colours) recolours stone; F3+T keeps everything; resize, minimise and restore; leave and rejoin.
7. Forced fallbacks, one development run each, each reverted afterwards: `quadFetchAvailable()` returns false (done in Task 5); the lightmap mask mixin removed from the JSON list (expected: block IDs off with one warning, world looks like vanilla, band 2 is albedo); the buffer mixin removed (expected: quad fetch off with one warning).

- [ ] **Step 4: Try one published pack**

Ask the user to pick and download one simple published pack whose licence allows use, and put it in `run/shaderpacks/`. Load it. Record in the README, under a heading "Trying real packs", the pack's name and version, whether it loaded, the chat and log messages, and a list of what it uses that Afterglow does not provide yet (from the "reads uniforms Afterglow does not provide" warning, the unsupported-sampler messages and the gbuffer fallback message). Do not fix those gaps in this slice.

- [ ] **Step 5: README**

Replace the "Status" paragraph with:

```markdown
Status: slice 3. Terrain drawn by a pack's gbuffer programs has correct face normals, tangents and
mid-texture coordinates, and block IDs from the pack's `block.properties`. Terrain vertices are unchanged in
size: the normal, tangent and mid-texture coordinate are computed in the vertex shader from the quad's
corners, and the block ID is stored in spare bits of the lightmap coordinate. Entities have normals but no
tangents. Water, sky, clouds, particles and the hand still use vanilla shading. Shadow passes, pack options,
custom textures and `block.properties` preprocessor lines are not supported.
```

and add under "Build":

```markdown
Start the game with `-Dafterglow.meshTimes=true` to log the average chunk-section meshing time.
```

- [ ] **Step 6: Final build and commit**

Run: `./gradlew clean :core:test build`
Expected: `BUILD SUCCESSFUL`, 133 core tests passing.

```bash
git add -A
git commit -m "Add meshing-time logging, record slice 3 verification and update the README"
```
