# Afterglow Slice 7 (Shadow Pass, Terrain Casters) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Draw terrain from the sun or moon into a shadow map with the pack's `shadow` program and let the pack's other programs sample it, so Complementary Reimagined runs at its default settings.

**Architecture:** `core` learns the shadow program, the shadow constants, the shadow matrices and a rewrite of `sampler2DShadow` to a `sampler2D` with the comparison done in GLSL (the game's sampler API has no depth comparison). `mod` gets a `ShadowPass` that lends its own section list to the game's terrain preparation, draws it with shadow variants of the terrain pipelines before the main pass opens, and binds the four shadow textures by name everywhere else.

**Tech Stack:** Java 25 bytecode built with JDK 26, Fabric mixins, Minecraft 26.3 (`renderpearl` graphics API), JOML, shaderc (tests), JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-11-afterglow-slice7-shadow-pass-design.md`

## Global Constraints

- Build and test with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"` in every shell.
- Work on branch `slice7-shadow-pass`, in this checkout (no worktree: `run/` and the helper scripts live here).
- Never commit anything under `run/`. `run/shaderpacks/ComplementaryReimagined_r5.9.3.zip` is the user's download.
- Write Java and GLSL files with the Write/Edit tools, not shell heredocs (Git Bash mangles backslashes).
- Commit messages end with the two attribution lines used in the repo's history (`Co-Authored-By:` and `Claude-Session:`).
- Shadow constant defaults, verbatim from the spec: `shadowMapResolution` 1024, `shadowDistance` 160, `sunPathRotation` 0, `shadowIntervalSize` 2, `shadowDistanceRenderMul` -1, `shadowHardwareFiltering` false, `shadowcolor0Format`/`shadowcolor1Format` RGBA8.
- A `shadowMapResolution` that is not a positive power of two up to 8192 is a pack error.
- A failing pack never crashes the game. The game's section list and projection are restored in every case.
- A pack with no `shadow` program takes none of the new path.
- Out of scope: entity, player and block-entity shadows; `shadowcomp`; image load/store; `shadow.culling` and the other shadow properties except `enabled`; mipmaps and nearest flags; `dh_*` and `clrwl_*` programs.
- Game API facts this plan relies on (read with `javap`, not yet run): `LevelRenderer.visibleSections()`, `viewArea()`, `prepareChunkRenders(Matrix4fc, boolean)`, `prepareChunkRendersIndirect(Matrix4fc, boolean)`, `isChunkRenderingUsingMultiDrawIndirect()`; `ViewArea.getRenderSectionAt(BlockPos)`, `getCameraSectionPos()`, `minSectionY()`, `maxSectionY()`; `ChunkSectionsToRender.renderGroup(ChunkSectionLayerGroup, RenderPass, GpuSampler, GpuTextureView, boolean)`; `RenderSystem.backupProjectionMatrix()`, `setProjectionMatrix(GpuBufferSlice, ProjectionType)`, `restoreProjectionMatrix()`, `bindDefaultUniforms(RenderPass)`; `ProjectionMatrixBuffer(String).getBuffer(Matrix4f)`; `DepthStencilState(CompareOp, boolean)`; `RenderPipelines.TRANSLUCENT_TERRAIN` and `TRANSLUCENT_TERRAIN_MULTIDRAW`. Where a name turns out different, find the real one with `javap -p -cp ~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/26.3/minecraft-merged-deobf-26.3.jar <class>` and carry on.

## Review Focus

1. A pack function that takes the shadow map as a parameter (`float f(sampler2DShadow s, vec3 p)`): it must compile and compare, not only direct uses of the uniform. Test in Task 4.
2. A shadow lookup outside the map (a fragment beyond `shadowDistance`): it must read the edge texel, never out of bounds. Test in Task 4.
3. `program.world0/shadow.enabled=false`, the folder-prefixed form Complementary uses, and an `enabled` value that is an expression rather than `true`/`false`: the first disables the program, the second leaves it enabled with a warning. Tests in Task 5.
4. A shadow constant written with a comment or an `f` suffix (`const float shadowDistance = 192.0f; //[64.0 192.0]`), and one that is not a literal: the first parses, the second warns and keeps the default. Tests in Task 2.
5. A render distance smaller than `shadowDistance`: sections outside the loaded area do not exist, and the pass must skip them. In-game check in Task 7.

---

### Task 1: Probe: terrain drawn from a light overhead (throwaway)

This task answers one question before anything is built on it: can the game's terrain be prepared and drawn a second time, from another view, into our own target, on both backends and with both terrain draw paths? Its code is thrown away.

**Files:**
- Modify (probe only, never merged): `src/main/java/dev/afterglow/mod/PassRunner.java`, `src/main/java/dev/afterglow/mod/PackManager.java`, `src/main/java/dev/afterglow/mod/mixin/LevelRendererMixin.java`, `src/main/java/dev/afterglow/mod/PipelineVariants.java`

**Interfaces:**
- Consumes: nothing from other tasks.
- Produces: a written answer (in the plan's execution notes and the commit message of Task 7) to: which hook point works, whether `gl_Position.y` needs negating on Vulkan, whether culling must be off, and whether the indirect path needs anything different.

- [ ] **Step 1: Branch for the probe**

```bash
git checkout -b spike/slice7-shadow-probe slice7-shadow-pass
```

- [ ] **Step 2: Make `PipelineVariants.Variant` able to override depth state and culling**

In `PipelineVariants.java`, add a second constructor to `Variant` and make `PackSource` package-private (remove `private` from the class and from nothing else):

```java
        Variant(RenderPipeline o, java.util.Map<com.mojang.renderpearl.api.pipeline.ShaderType, net.minecraft.resources.Identifier> shaders,
                java.util.Collection<com.mojang.renderpearl.api.pipeline.BindGroupLayout> layouts, ColorTargetState[] targets,
                com.mojang.renderpearl.api.pipeline.DepthStencilState depth, boolean cull) {
            super(o.getLocation(), shaders, o.getShaderDefines(), layouts, targets, depth,
                o.getPolygonMode(), cull, o.getVertexFormatBindings().toArray(VertexFormat[]::new),
                o.getPrimitiveTopology(), o.pushConstantSize(), o.getSortKey());
        }
```

- [ ] **Step 3: Add the probe to `PassRunner`**

Add these members and methods. The probe renders terrain depth as grey from a light straight above the camera into a 2048x2048 colour texture, then `run()` shows that texture over the whole screen.

```java
    static final boolean SHADOW_PROBE = Boolean.getBoolean("afterglow.shadowProbe");
    private static final String PROBE_VERTEX = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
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
        void main() {
            vec4 clip = ProjMat * ModelViewMat * vec4(Position + vec3(ChunkPosition - CameraBlockPos) + CameraOffset, 1.0);
        #ifdef AFTERGLOW_Z_ZERO_TO_ONE
            clip.z = (clip.z + clip.w) * 0.5;
        #endif
            gl_Position = clip;
        }
        """;
    private static final String PROBE_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        layout(location = 0) out vec4 fragColor;
        void main() {
            fragColor = vec4(vec3(gl_FragCoord.z), 1.0);
        }
        """;
    private GpuTexture probeColor;
    private GpuTextureView probeColorView;
    private GpuTexture probeDepth;
    private GpuTextureView probeDepthView;
    private final Map<RenderPipeline, CompiledRenderPipeline> probePipelines = new java.util.IdentityHashMap<>();
    private net.minecraft.client.renderer.ProjectionMatrixBuffer probeProjection;
    static PassRunner probing;

    CompiledRenderPipeline probePipeline(RenderPipeline original) {
        return probePipelines.get(original);
    }

    void probeShadow(net.minecraft.client.renderer.LevelRenderer level, CommandEncoder encoder) throws PackException {
        if (probeColor == null) {
            probeColor = device.createTexture("afterglow probe colour", TEXTURE_USAGE, GpuFormat.RGBA8_UNORM, 2048, 2048, 1, 1);
            probeColorView = device.createTextureView(probeColor);
            probeDepth = device.createTexture("afterglow probe depth", TEXTURE_USAGE, GpuFormat.D32_FLOAT, 2048, 2048, 1, 1);
            probeDepthView = device.createTextureView(probeDepth);
            probeProjection = new net.minecraft.client.renderer.ProjectionMatrixBuffer("afterglow probe");
            PipelineVariants.PackSource source = new PipelineVariants.PackSource(PipelineVariants.vanillaSource());
            Identifier id = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/probe");
            String vertex = device.getDeviceInfo().isZZeroToOne()
                ? dev.afterglow.core.PackCompiler.withDefines(PROBE_VERTEX, "#define AFTERGLOW_Z_ZERO_TO_ONE\n") : PROBE_VERTEX;
            source.put(id, vertex, PROBE_FRAGMENT);
            Map<ShaderType, Identifier> shaders = new java.util.EnumMap<>(ShaderType.class);
            shaders.put(ShaderType.VERTEX, id);
            shaders.put(ShaderType.FRAGMENT, id);
            for (RenderPipeline original : List.of(net.minecraft.client.renderer.RenderPipelines.SOLID_TERRAIN,
                    net.minecraft.client.renderer.RenderPipelines.SOLID_TERRAIN_MULTIDRAW,
                    net.minecraft.client.renderer.RenderPipelines.CUTOUT_TERRAIN,
                    net.minecraft.client.renderer.RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW)) {
                ColorTargetState[] states = {new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL)};
                PipelineVariants.Variant variant = new PipelineVariants.Variant(original, shaders, original.getBindGroupLayouts(), states,
                    new com.mojang.renderpearl.api.pipeline.DepthStencilState(
                        com.mojang.renderpearl.api.pipeline.CompareOp.LESS_THAN_OR_EQUAL, true), false);
                CompiledRenderPipeline compiled = PipelineVariants.compile(variant, source, "probe for " + original.getLocation());
                compiledPipelines.add(compiled);
                probePipelines.put(original, compiled);
            }
        }
        // A light straight overhead, 100 blocks up, covering 96 blocks each way.
        Matrix4f modelView = new Matrix4f().translate(0f, 0f, -100f).rotateX((float) Math.toRadians(90));
        Matrix4f projection = new Matrix4f().setOrtho(-96f, 96f, -96f, 96f, 0.05f, 256f);
        net.minecraft.client.renderer.ViewArea area = level.viewArea();
        net.minecraft.core.SectionPos centre = area.getCameraSectionPos();
        List<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> casters = new ArrayList<>();
        net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                for (int y = area.minSectionY(); y <= area.maxSectionY(); y++) {
                    pos.set((centre.x() + x) << 4, y << 4, (centre.z() + z) << 4);
                    var section = area.getRenderSectionAt(pos);
                    if (section != null && section.getSectionMesh().hasRenderableLayers()) {
                        casters.add(section);
                    }
                }
            }
        }
        var visible = level.visibleSections();
        List<net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection> saved = new ArrayList<>(visible);
        net.minecraft.client.renderer.chunk.ChunkSectionsToRender prepared;
        visible.clear();
        visible.addAll(casters);
        try {
            prepared = level.isChunkRenderingUsingMultiDrawIndirect()
                ? level.prepareChunkRendersIndirect(modelView, false) : level.prepareChunkRenders(modelView, false);
        } finally {
            visible.clear();
            visible.addAll(saved);
        }
        GpuTextureView atlas = Minecraft.getInstance().getTextureManager()
            .getTexture(net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS).getTextureView();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(probeProjection.getBuffer(projection), com.mojang.blaze3d.ProjectionType.ORTHOGRAPHIC);
        probing = this;
        try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(() -> "afterglow probe")
                .withColorAttachment(probeColorView, CLEAR_ZERO)
                .withDepthAttachment(probeDepthView, java.util.OptionalDouble.of(1.0)).build())) {
            RenderSystem.bindDefaultUniforms(pass);
            prepared.renderGroup(net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup.OPAQUE, pass,
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST), atlas, false);
        } finally {
            probing = null;
            RenderSystem.restoreProjectionMatrix();
        }
        AfterglowMod.LOGGER.info("Shadow probe drew {} sections ({})", casters.size(),
            level.isChunkRenderingUsingMultiDrawIndirect() ? "indirect" : "direct");
    }
```

At the very end of `run()`, add:

```java
        if (SHADOW_PROBE && probeColorView != null) {
            blit(device.createCommandEncoder(), probeColorView, blitToMain, mainTarget.getColorTextureView());
        }
```

In `close()`, add `closeQuietly(probeColorView); closeQuietly(probeColor); closeQuietly(probeDepthView); closeQuietly(probeDepth); closeQuietly(probeProjection);`.

- [ ] **Step 4: Call the probe before the main pass opens, and serve its pipelines**

In `PackManager`, add:

```java
    /** Probe only. */
    public void probeShadow(net.minecraft.client.renderer.LevelRenderer level, com.mojang.renderpearl.api.commands.CommandEncoder encoder) {
        if (PassRunner.SHADOW_PROBE && runner != null && config.enabled && runner.buffersReady()) {
            try {
                runner.probeShadow(level, encoder);
            } catch (PackException | RuntimeException e) {
                failDuringFrame("shadow probe failed: " + e.getMessage(), e);
            }
        }
    }
```

In `LevelRendererMixin.afterglow$openMainPass`, as the first line:

```java
        AfterglowMod.packs().probeShadow((LevelRenderer) (Object) this, encoder);
```

In `RenderSystemMixin.afterglow$variant`, before the `GbufferPass.active` lookup:

```java
        if (PassRunner.probing != null) {
            CompiledRenderPipeline probe = PassRunner.probing.probePipeline(pipeline);
            if (probe != null) {
                cir.setReturnValue(probe);
            }
            return;
        }
```

(`probePipeline` and `probing` need to be `public` for the mixin package.)

- [ ] **Step 5: Build**

Run: `./gradlew build -x test`
Expected: BUILD SUCCESSFUL. Fix any game API name that differs, using `javap` as described in Global Constraints.

- [ ] **Step 6: Run the probe on Vulkan**

Run: `bash .superpowers/sdd/shot.sh s7-probe-vk vulkan afterglow-test "Loaded pack|failed" 12 "-Dafterglow.shadowProbe=true"`
Then read `run/screenshots/afterglow-auto-s7-probe-vk.png` with the Read tool.
Expected: the log line `Shadow probe drew N sections (...)` with N in the hundreds or more, zero errors, and a picture that is a top-down height map of the world around the player: nearer the light (higher ground, tree tops) darker, lower ground lighter, unloaded area white. Record: is north up or is the picture mirrored (compare with the F3 direction the player faces: in the saved world the player's view direction is whatever it is; mirroring is judged in Task 7 by where shadows fall, so here only record whether terrain is recognisable).

- [ ] **Step 7: Run the probe on OpenGL**

Run: `bash .superpowers/sdd/shot.sh s7-probe-gl opengl afterglow-test "Loaded pack|failed" 12 "-Dafterglow.shadowProbe=true"`
Expected: the same picture as on Vulkan (possibly flipped vertically; record it).

- [ ] **Step 8: Run the probe with the other terrain path**

The log line says which path ran. Find how the game chooses it (`javap -p -c` on `LevelRenderer`, look for writes to `usingMultiDrawIndirectForTerrain`) and force the other one for one launch (a JVM flag if the game has one, otherwise a one-line temporary edit in the probe: call the other `prepareChunkRenders*` method). Run Step 6 again with name `s7-probe-vk-other`.
Expected: the same picture. If the other path cannot be made to run on this machine at all, record that and move on.

- [ ] **Step 9: Decide**

- All pictures show the height map: the design holds. Record the answers (hook point works: yes; flip seen: yes/no per backend; path differences).
- The preparation throws or the picture is empty when called from `afterglow$openMainPass`: move only the preparation (everything up to and including the `finally` that restores `visible`) into a new `@Inject` in `LevelRendererMixin` at `render`, `@At(value = "INVOKE", target = "...LevelRenderer;addMainPass(...)V")`, keep the drawing where it is, and repeat Steps 6 to 8.
- Still failing after that: **stop the plan here** and report to the user with the logs. Do not start Task 2.

- [ ] **Step 10: Leave the probe behind**

```bash
git add -A src && git commit -m "Spike: draw terrain from an overhead light (slice 7 probe)" && git checkout slice7-shadow-pass
```

The spike branch is kept for reference and never merged.

---

### Task 2: `ShadowSettings`: the pack's shadow constants

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/ShadowSettings.java`
- Test: `core/src/test/java/dev/afterglow/core/ShadowSettingsTest.java`

**Interfaces:**
- Consumes: `BufferFormat.byLegacyName(String)`, `PackException(String, String, int)`.
- Produces:
  - `public record ShadowSettings(int resolution, float distance, float sunPathRotation, float intervalSize, float distanceRenderMul, boolean hardwareFiltering, BufferFormat color0Format, BufferFormat color1Format)`
  - `public static final ShadowSettings DEFAULT`
  - `public static ShadowSettings parse(List<String> sources, List<String> warnings) throws PackException`: `sources` are preprocessed GLSL texts, most authoritative first.
  - `public float renderDistance()`: `distance * distanceRenderMul` when the multiplier is positive, else `distance`.

- [ ] **Step 1: Write the failing tests**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShadowSettingsTest {
    static ShadowSettings parse(List<String> warnings, String... sources) throws PackException {
        return ShadowSettings.parse(List.of(sources), warnings);
    }

    @Test
    void defaultsWhenThePackSetsNothing() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, "void main() {}\n");
        assertEquals(ShadowSettings.DEFAULT, s);
        assertEquals(1024, s.resolution());
        assertEquals(160f, s.distance());
        assertEquals(0f, s.sunPathRotation());
        assertEquals(2f, s.intervalSize());
        assertEquals(-1f, s.distanceRenderMul());
        assertFalse(s.hardwareFiltering());
        assertEquals(BufferFormat.RGBA8_UNORM, s.color0Format());
        assertEquals(160f, s.renderDistance());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void readsEveryConstant() throws Exception {
        ShadowSettings s = parse(new ArrayList<>(), """
            const int shadowMapResolution = 2048;
            const float shadowDistance = 192.0;
            const float sunPathRotation = -40.0;
            const float shadowIntervalSize = 4.0;
            const float shadowDistanceRenderMul = 0.5;
            const bool shadowHardwareFiltering = true;
            const int shadowcolor0Format = RGBA16F;
            const int shadowcolor1Format = RGB8;
            """);
        assertEquals(new ShadowSettings(2048, 192f, -40f, 4f, 0.5f, true, BufferFormat.RGBA16_FLOAT, BufferFormat.RGBA8_UNORM), s);
        assertEquals(96f, s.renderDistance());
    }

    @Test
    void commentsAndSuffixesDoNotGetInTheWay() throws Exception {
        ShadowSettings s = parse(new ArrayList<>(),
            "const float shadowDistance = 192.0f; //[64.0 80.0 192.0]\nconst int shadowMapResolution = 4096 ; // [1024 4096]\n");
        assertEquals(192f, s.distance());
        assertEquals(4096, s.resolution());
    }

    @Test
    void aValueThatIsNotALiteralWarnsAndKeepsTheDefault() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, "const float shadowDistance = BASE * 2.0;\n");
        assertEquals(160f, s.distance());
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("shadowDistance") && warnings.get(0).contains("BASE * 2.0"), warnings.get(0));
    }

    @Test
    void theFirstSourceWinsAndADifferentLaterValueWarns() throws Exception {
        List<String> warnings = new ArrayList<>();
        ShadowSettings s = parse(warnings, "const float shadowDistance = 96.0;\n",
            "const float shadowDistance = 96.0;\n", "const float shadowDistance = 128.0;\n");
        assertEquals(96f, s.distance());
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("shadowDistance") && warnings.get(0).contains("128"), warnings.get(0));
    }

    @Test
    void aBadResolutionIsAPackError() {
        for (String value : List.of("0", "-1024", "1000", "16384")) {
            PackException e = assertThrows(PackException.class,
                () -> parse(new ArrayList<>(), "const int shadowMapResolution = " + value + ";\n"));
            assertTrue(e.getMessage().contains("shadowMapResolution") && e.getMessage().contains(value), e.getMessage());
        }
    }

    @Test
    void anUnknownShadowColourFormatIsAPackError() {
        PackException e = assertThrows(PackException.class,
            () -> parse(new ArrayList<>(), "const int shadowcolor0Format = RGBA7;\n"));
        assertTrue(e.getMessage().contains("RGBA7"), e.getMessage());
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*ShadowSettingsTest*'`
Expected: compilation fails, `ShadowSettings` does not exist.

- [ ] **Step 3: Implement**

```java
package dev.afterglow.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The constants a pack declares to configure its shadow pass, read from its sources after preprocessing.
 * distanceRenderMul is -1 when the pack does not set it.
 */
public record ShadowSettings(int resolution, float distance, float sunPathRotation, float intervalSize,
                             float distanceRenderMul, boolean hardwareFiltering,
                             BufferFormat color0Format, BufferFormat color1Format) {
    public static final ShadowSettings DEFAULT =
        new ShadowSettings(1024, 160f, 0f, 2f, -1f, false, BufferFormat.RGBA8_UNORM, BufferFormat.RGBA8_UNORM);

    private static final Pattern CONSTANT = Pattern.compile(
        "const\\s+(?:int|float|bool)\\s+(shadowMapResolution|shadowDistance|sunPathRotation|shadowIntervalSize"
            + "|shadowDistanceRenderMul|shadowHardwareFiltering|shadowcolor0Format|shadowcolor1Format)\\s*=\\s*([^;]*);");
    private static final Pattern NUMBER = Pattern.compile("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?[fF]?");

    /** How far from the camera terrain is drawn into the shadow map. */
    public float renderDistance() {
        return distanceRenderMul > 0f ? distance * distanceRenderMul : distance;
    }

    /** sources are preprocessed program texts, the most authoritative first: its value for a constant wins. */
    public static ShadowSettings parse(List<String> sources, List<String> warnings) throws PackException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String source : sources) {
            Matcher m = CONSTANT.matcher(source);
            while (m.find()) {
                String name = m.group(1);
                String value = m.group(2).strip();
                String first = values.putIfAbsent(name, value);
                if (first != null && !first.equals(value)) {
                    String warning = name + " is declared as " + first + " and as " + value + "; using " + first;
                    if (!warnings.contains(warning)) {
                        warnings.add(warning);
                    }
                }
            }
        }
        int resolution = DEFAULT.resolution;
        String declared = values.get("shadowMapResolution");
        if (declared != null && number(declared, "shadowMapResolution", warnings).isPresent()) {
            float value = number(declared, "shadowMapResolution", warnings).get();
            resolution = (int) value;
            if (value != resolution || resolution <= 0 || resolution > 8192 || Integer.bitCount(resolution) != 1) {
                throw new PackException("shadowMapResolution " + declared + " is not a power of two up to 8192", null, 0);
            }
        }
        return new ShadowSettings(resolution,
            floatOf(values, "shadowDistance", DEFAULT.distance, warnings),
            floatOf(values, "sunPathRotation", DEFAULT.sunPathRotation, warnings),
            floatOf(values, "shadowIntervalSize", DEFAULT.intervalSize, warnings),
            floatOf(values, "shadowDistanceRenderMul", DEFAULT.distanceRenderMul, warnings),
            "true".equals(values.get("shadowHardwareFiltering")),
            format(values, "shadowcolor0Format"), format(values, "shadowcolor1Format"));
    }

    private static float floatOf(Map<String, String> values, String name, float fallback, List<String> warnings) {
        String declared = values.get(name);
        return declared == null ? fallback : number(declared, name, warnings).orElse(fallback);
    }

    private static Optional<Float> number(String text, String name, List<String> warnings) {
        if (!NUMBER.matcher(text).matches()) {
            String warning = name + " = " + text + " is not a number Afterglow can read; using the default";
            if (!warnings.contains(warning)) {
                warnings.add(warning);
            }
            return Optional.empty();
        }
        return Optional.of(Float.parseFloat(text.replaceAll("[fF]$", "")));
    }

    private static BufferFormat format(Map<String, String> values, String name) throws PackException {
        String declared = values.get(name);
        if (declared == null) {
            return BufferFormat.RGBA8_UNORM;
        }
        return BufferFormat.byLegacyName(declared)
            .orElseThrow(() -> new PackException("unknown buffer format " + declared + " for " + name, null, 0));
    }
}
```

- [ ] **Step 4: Run the tests**

Run: `./gradlew :core:test --tests '*ShadowSettingsTest*'`
Expected: 7 tests pass.

- [ ] **Step 5: Commit**

```bash
git add core/src/main/java/dev/afterglow/core/ShadowSettings.java core/src/test/java/dev/afterglow/core/ShadowSettingsTest.java
git commit -m "Read a pack's shadow constants"
```

---

### Task 3: Shadow matrices and the uniforms that carry them

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/ShadowMatrices.java`
- Modify: `core/src/main/java/dev/afterglow/core/Celestial.java`, `FrameInputs.java`, `FrameState.java`, `FrameStates.java`, `UniformLayout.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (the `new FrameInputs(` call only)
- Test: `core/src/test/java/dev/afterglow/core/ShadowMatricesTest.java`; update `FrameStatesTest.java`, `UniformLayoutTest.java`

**Interfaces:**
- Consumes: `ShadowSettings` (Task 2).
- Produces:
  - `public record ShadowMatrices(Matrix4f modelView, Matrix4f modelViewInverse, Matrix4f projection, Matrix4f projectionInverse)` with `public static ShadowMatrices compute(float celestialAngle, ShadowSettings settings, Vector3fc cameraPosition)`. Matrices are in the legacy convention (clip z from -w to w).
  - `Celestial.sunDirection(Matrix4fc modelView, float celestialAngle, float sunPathRotation, Vector3f dest)`.
  - `FrameInputs` gains a last component `ShadowSettings shadow` (null means `ShadowSettings.DEFAULT`).
  - `FrameState` gains four last components: `Matrix4fc shadowModelView, shadowModelViewInverse, shadowProjection, shadowProjectionInverse`.
  - `UniformLayout.STANDARD` has members `shadowModelView`, `shadowModelViewInverse`, `shadowProjection`, `shadowProjectionInverse`, appended after `eyeBrightnessSmooth`.

- [ ] **Step 1: Write the failing tests**

`ShadowMatricesTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

class ShadowMatricesTest {
    static final Vector3f ORIGIN = new Vector3f();

    static ShadowSettings settings(float distance, float sunPathRotation, float interval) {
        return new ShadowSettings(1024, distance, sunPathRotation, interval, -1f, false,
            BufferFormat.RGBA8_UNORM, BufferFormat.RGBA8_UNORM);
    }

    /** World-space direction to whichever of sun and moon lights the scene, as FrameStates chooses it. */
    static Vector3f lightDirection(float celestialAngle, float sunPathRotation) {
        Vector3f sun = Celestial.sunDirection(new Matrix4f(), celestialAngle, sunPathRotation, new Vector3f());
        return (Celestial.sunAngle(celestialAngle) < 0.5f ? sun : sun.negate()).normalize();
    }

    @Test
    void theLightLooksDownItsOwnDirectionAllDayAndNight() {
        for (float rotation : new float[] {0f, -40f, 30f}) {
            for (float angle : new float[] {0f, 0.1f, 0.2f, 0.3f, 0.45f, 0.6f, 0.9f}) {
                ShadowMatrices m = ShadowMatrices.compute(angle, settings(160f, rotation, 0f), ORIGIN);
                Vector3f inView = m.modelView().transformDirection(lightDirection(angle, rotation), new Vector3f());
                // The light is behind the shadow camera, which looks down -z.
                assertTrue(inView.equals(new Vector3f(0, 0, 1), 1e-4f), "angle " + angle + " rotation " + rotation + ": " + inView);
            }
        }
    }

    @Test
    void atNoonThePlayerIsAHundredBlocksInFrontOfTheLight() {
        ShadowMatrices m = ShadowMatrices.compute(0f, settings(160f, 0f, 0f), ORIGIN);
        Vector4f player = m.modelView().transform(new Vector4f(0, 0, 0, 1));
        assertEquals(-100f, player.z, 1e-3f);
        Vector4f above = m.modelView().transform(new Vector4f(0, 10, 0, 1));
        assertEquals(-90f, above.z, 1e-3f);
    }

    @Test
    void theProjectionCoversShadowDistanceEachWay() {
        ShadowMatrices m = ShadowMatrices.compute(0f, settings(96f, 0f, 0f), ORIGIN);
        Vector4f edge = m.projection().transform(new Vector4f(96f, -96f, -100f, 1f));
        assertEquals(1f, edge.x / edge.w, 1e-5f);
        assertEquals(-1f, edge.y / edge.w, 1e-5f);
        // Legacy convention: the near plane maps to -1 and the far plane to 1.
        assertEquals(-1f, m.projection().transform(new Vector4f(0, 0, -0.05f, 1)).z, 1e-4f);
        assertEquals(1f, m.projection().transform(new Vector4f(0, 0, -256f, 1)).z, 1e-4f);
    }

    @Test
    void inversesUndoTheirMatrices() {
        ShadowMatrices m = ShadowMatrices.compute(0.13f, settings(192f, -40f, 2f), new Vector3f(12.3f, 70.9f, -5.2f));
        Matrix4f identity = new Matrix4f();
        assertTrue(new Matrix4f(m.modelView()).mul(m.modelViewInverse()).equals(identity, 1e-3f));
        assertTrue(new Matrix4f(m.projection()).mul(m.projectionInverse()).equals(identity, 1e-3f));
    }

    @Test
    void theViewOnlyMovesInWholeIntervalsAsTheCameraMoves() {
        ShadowSettings s = settings(160f, 0f, 2f);
        // A world point is camera-relative in the shader: worldPoint - camera.
        Vector3f world = new Vector3f(5f, 64f, 9f);
        Vector3f cameraA = new Vector3f(0.25f, 70f, 0.25f);
        Vector3f cameraB = new Vector3f(0.75f, 70f, 1.40f);
        Vector4f a = ShadowMatrices.compute(0.1f, s, cameraA).modelView()
            .transform(new Vector4f(world.x - cameraA.x, world.y - cameraA.y, world.z - cameraA.z, 1));
        Vector4f b = ShadowMatrices.compute(0.1f, s, cameraB).modelView()
            .transform(new Vector4f(world.x - cameraB.x, world.y - cameraB.y, world.z - cameraB.z, 1));
        // Both cameras are inside the same 2-block cell, so the world point lands on the same place in the map.
        assertTrue(a.equals(b, 1e-3f), a + " vs " + b);
    }

    @Test
    void anIntervalOfZeroMeansNoSnapping() {
        ShadowMatrices m = ShadowMatrices.compute(0f, settings(160f, 0f, 0f), new Vector3f(0.7f, 3.3f, 9.9f));
        assertEquals(-100f, m.modelView().transform(new Vector4f(0, 0, 0, 1)).z, 1e-3f);
    }
}
```

In `FrameStatesTest.java`, change the `inputs` helper's constructor call to pass a last argument and add two tests:

```java
        return new FrameInputs(1920, 1080, vanilla, true, new Matrix4f().rotateY(1f), camera, 256f, 30000L, 0.5f, 0,
            frame, frameTime, 2f, 8f, 136f, fogColor, 32, skyLight, 0.75f, 192f, null);
```

```java
    @Test
    void sunPathRotationTiltsTheSunSideways() {
        Vector3f noon = Celestial.sunDirection(new Matrix4f(), 0f, -40f, new Vector3f());
        // Tilted about the east-west axis the sun travels along: noon is no longer straight up.
        assertEquals(100f * (float) Math.cos(Math.toRadians(40)), noon.y, 1e-2f);
        assertEquals(100f, noon.length(), 1e-2f);
        assertTrue(Math.abs(noon.z) > 60f, noon.toString());
    }

    @Test
    void frameStateCarriesTheShadowMatrices() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 1), 0), null);
        ShadowMatrices expected = ShadowMatrices.compute(Celestial.celestialAngle(30000L), ShadowSettings.DEFAULT,
            new Vector3f(1, 64, 1));
        assertMatrixEquals(expected.modelView(), new Matrix4f(s.shadowModelView()));
        assertMatrixEquals(expected.projection(), new Matrix4f(s.shadowProjection()));
        assertMatrixEquals(expected.modelViewInverse(), new Matrix4f(s.shadowModelViewInverse()));
        assertMatrixEquals(expected.projectionInverse(), new Matrix4f(s.shadowProjectionInverse()));
    }
```

In `UniformLayoutTest.java`, extend `sample()`'s constructor call with four more `m` arguments at the end (`..., 0.4f, 0.9f, 1f, 0.25f, 0.02f, m, m, m, m);`) and add:

```java
    @Test
    void shadowMatricesAreAppendedAfterEverythingElse() {
        UniformLayout l = UniformLayout.STANDARD;
        int afterEyeBrightness = l.offsetOf("eyeBrightnessSmooth") + 8;
        assertEquals((afterEyeBrightness + 15) / 16 * 16, l.offsetOf("shadowModelView"));
        assertEquals(l.offsetOf("shadowModelView") + 64, l.offsetOf("shadowModelViewInverse"));
        assertEquals(l.offsetOf("shadowModelView") + 128, l.offsetOf("shadowProjection"));
        assertEquals(l.offsetOf("shadowModelView") + 192, l.offsetOf("shadowProjectionInverse"));
        assertTrue(l.glslBlock().contains("mat4 afterglow_u_shadowProjectionInverse;"));
    }
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*ShadowMatricesTest*' --tests '*FrameStatesTest*' --tests '*UniformLayoutTest*'`
Expected: compilation fails (`ShadowMatrices`, the four-argument `sunDirection`, the new record components).

- [ ] **Step 3: Implement `Celestial.sunDirection` with `sunPathRotation`**

Replace `sunDirection` in `Celestial.java` with:

```java
    /** View-space direction to the sun, length 100. */
    public static Vector3f sunDirection(Matrix4fc modelView, float celestialAngle, Vector3f dest) {
        return sunDirection(modelView, celestialAngle, 0f, dest);
    }

    /** As above, with the sun's path tilted by the pack's sunPathRotation, in degrees. */
    public static Vector3f sunDirection(Matrix4fc modelView, float celestialAngle, float sunPathRotation, Vector3f dest) {
        return new Matrix4f(modelView)
            .rotateY((float) Math.toRadians(-90))
            .rotateZ((float) Math.toRadians(sunPathRotation))
            .rotateX(celestialAngle * (float) (Math.PI * 2))
            .transformDirection(dest.set(0, 100, 0));
    }
```

- [ ] **Step 4: Implement `ShadowMatrices`**

```java
package dev.afterglow.core;

import org.joml.Matrix4f;
import org.joml.Vector3fc;

/**
 * The view and projection the shadow map is drawn with, as OptiFine and Iris define them, in the legacy
 * convention (clip z from -w at the near plane to w at the far plane). Positions are relative to the camera.
 */
public record ShadowMatrices(Matrix4f modelView, Matrix4f modelViewInverse, Matrix4f projection, Matrix4f projectionInverse) {
    private static final float NEAR = 0.05f;
    private static final float FAR = 256f;

    public static ShadowMatrices compute(float celestialAngle, ShadowSettings settings, Vector3fc cameraPosition) {
        // The light is the sun by day and the moon by night: half a turn apart.
        float sunAngle = Celestial.sunAngle(celestialAngle);
        float shadowAngle = sunAngle < 0.5f ? sunAngle : sunAngle - 0.5f;
        float skyAngle = shadowAngle < 0.25f ? shadowAngle + 0.75f : shadowAngle - 0.25f;

        Matrix4f modelView = new Matrix4f()
            .translate(0f, 0f, -100f)
            .rotateX((float) Math.toRadians(90))
            .rotateZ((float) Math.toRadians(skyAngle * -360f))
            .rotateX((float) Math.toRadians(settings.sunPathRotation()));
        float interval = settings.intervalSize();
        if (interval > 0f) {
            // Snap the view's origin to a world grid, so the map's texels stay on the same blocks as the camera moves.
            float half = interval / 2f;
            modelView.translate(cameraPosition.x() % interval - half, cameraPosition.y() % interval - half,
                cameraPosition.z() % interval - half);
        }
        float h = settings.distance();
        Matrix4f projection = new Matrix4f().setOrtho(-h, h, -h, h, NEAR, FAR);
        return new ShadowMatrices(modelView, modelView.invert(new Matrix4f()), projection, projection.invert(new Matrix4f()));
    }
}
```

Note for `theViewOnlyMovesInWholeIntervalsAsTheCameraMoves` and `atNoonThePlayerIsAHundredBlocksInFrontOfTheLight`: the second test uses interval 0 so the snap offset does not shift it. If the first fails, the sign of the snap is wrong: a camera-relative point `world - camera` plus `camera % interval` must depend only on which cell the camera is in.

- [ ] **Step 5: Thread the matrices through `FrameInputs`, `FrameState`, `FrameStates`, `UniformLayout`**

`FrameInputs.java`: add `ShadowSettings shadow` as the last component and extend the comment with "shadow is null for a pack with no shadow settings".

`FrameState.java`: add as the last components `Matrix4fc shadowModelView, Matrix4fc shadowModelViewInverse, Matrix4fc shadowProjection, Matrix4fc shadowProjectionInverse`.

`FrameStates.compute`: after `float angle = ...`:

```java
        ShadowSettings shadow = in.shadow() == null ? ShadowSettings.DEFAULT : in.shadow();
        ShadowMatrices shadowMatrices = ShadowMatrices.compute(angle, shadow, camera);
```

change the sun line to `Vector3f sun = Celestial.sunDirection(modelView, angle, shadow.sunPathRotation(), new Vector3f());` and append to the `new FrameState(` arguments, after the `frameTimeSmooth` line:

```java
            shadowMatrices.modelView(), shadowMatrices.modelViewInverse(),
            shadowMatrices.projection(), shadowMatrices.projectionInverse());
```

`UniformLayout`: after the `eyeBrightnessSmooth` line:

```java
        // Slice 7. Appended, so no earlier member moves.
        add("shadowModelView", Type.MAT4, FrameState::shadowModelView);
        add("shadowModelViewInverse", Type.MAT4, FrameState::shadowModelViewInverse);
        add("shadowProjection", Type.MAT4, FrameState::shadowProjection);
        add("shadowProjectionInverse", Type.MAT4, FrameState::shadowProjectionInverse);
```

`PassRunner.readInputs`: add `, null` as the last `new FrameInputs(` argument for now (Task 7 passes the pack's settings).

- [ ] **Step 6: Run the tests**

Run: `./gradlew :core:test`
Expected: all pass, including the 6 new `ShadowMatricesTest` tests and the 3 added ones. Then `./gradlew build -x test`: BUILD SUCCESSFUL.

- [ ] **Step 7: Commit**

```bash
git add core/src src/main/java/dev/afterglow/mod/PassRunner.java
git commit -m "Compute the shadow matrices and provide them as uniforms"
```

---

### Task 4: `sampler2DShadow` and the shadow sampler names

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/SamplerNames.java`, `core/src/main/java/dev/afterglow/core/GlslRewriter.java`
- Test: `core/src/test/java/dev/afterglow/core/ShadowSamplerRewriteTest.java`
- Check: `core/src/test/java/dev/afterglow/core/GlslRewriterTest.java`, `PackCompilerTest.java`, `GbufferSamplersTest.java` for tests that expect `sampler2DShadow` to be refused; they change to a non-shadow name such as `sampler2DShadow mystery`.

**Interfaces:**
- Consumes: nothing from earlier tasks.
- Produces:
  - `SamplerNames.SHADOW_DEPTH0 = -5`, `SHADOW_DEPTH1 = -6`, `SHADOW_COLOR0 = -7`, `SHADOW_COLOR1 = -8`; `SamplerNames.isShadow(int slot)`; `SamplerNames.resolve(String name, Collection<String> programSamplers)` (as `resolve(name)`, except that `shadow` means `SHADOW_DEPTH1` in a program that also samples `watershadow`).
  - Rewriter behaviour: every `sampler2DShadow` token becomes `sampler2D`; `texture`/`textureLod` whose first argument is a name declared `sampler2DShadow` become `afterglow_shadowCompare`; `shadow2D`/`shadow2DLod` become `afterglow_shadow2D`. The helper compares with one tap, or four blended taps when `AFTERGLOW_SHADOW_LINEAR` is defined.

- [ ] **Step 1: Write the failing tests**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ShadowSamplerRewriteTest {
    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static GlslRewriter.Result fragment(String source) throws PackException {
        return GlslRewriter.rewrite(source, Stage.FRAGMENT, 1, GlslRewriter.DEFAULT_VARYINGS);
    }

    static void assertCompiles(String source) {
        assertEquals(java.util.Optional.empty(), validator.validate(source, Stage.FRAGMENT, "test"));
        // And with linear filtering switched on, as the compiler does for shadowHardwareFiltering.
        assertEquals(java.util.Optional.empty(),
            validator.validate(PackCompiler.withDefines(source, "#define AFTERGLOW_SHADOW_LINEAR\n"), Stage.FRAGMENT, "test"));
    }

    @Test
    void namesResolve() {
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("shadowtex0"));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("shadow"));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("watershadow"));
        assertEquals(SamplerNames.SHADOW_DEPTH1, SamplerNames.resolve("shadowtex1"));
        assertEquals(SamplerNames.SHADOW_COLOR0, SamplerNames.resolve("shadowcolor0"));
        assertEquals(SamplerNames.SHADOW_COLOR0, SamplerNames.resolve("shadowcolor"));
        assertEquals(SamplerNames.SHADOW_COLOR1, SamplerNames.resolve("shadowcolor1"));
        assertTrue(SamplerNames.isShadow(SamplerNames.SHADOW_COLOR1));
        assertFalse(SamplerNames.isShadow(SamplerNames.NOISE));
        assertFalse(SamplerNames.isShadow(3));
        // OptiFine: with watershadow present, shadow is the map without translucents.
        assertEquals(SamplerNames.SHADOW_DEPTH1, SamplerNames.resolve("shadow", List.of("watershadow", "shadow")));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("shadow", List.of("shadow")));
        assertEquals(SamplerNames.SHADOW_DEPTH0, SamplerNames.resolve("watershadow", List.of("watershadow", "shadow")));
    }

    @Test
    void shadow2DOnAShadowSamplerCompiles() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2DShadow shadowtex1;
            varying vec2 texcoord;
            void main() {
                gl_FragColor = vec4(shadow2D(shadowtex1, vec3(texcoord, 0.5)).x);
            }
            """);
        assertEquals(List.of("shadowtex1"), r.samplers());
        assertFalse(r.source().contains("sampler2DShadow"), r.source());
        assertTrue(r.source().contains("afterglow_shadow2D(shadowtex1"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void modernTextureCallsCompareToo() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex0;
            in vec2 texcoord;
            void main() {
                float a = texture(shadowtex0, vec3(texcoord, 0.5));
                float b = textureLod(shadowtex0, vec3(texcoord, 0.5), 0.0);
                gl_FragColor = vec4(a + b);
            }
            """);
        assertTrue(r.source().contains("afterglow_shadowCompare(shadowtex0, vec3(texcoord, 0.5))"), r.source());
        assertTrue(r.source().contains("afterglow_shadowCompare(shadowtex0, vec3(texcoord, 0.5), 0.0)"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void aShadowSamplerPassedToAPackFunctionCompiles() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex1;
            in vec2 texcoord;
            float lit(sampler2DShadow map, vec3 p) {
                return texture(map, p);
            }
            void main() {
                gl_FragColor = vec4(lit(shadowtex1, vec3(texcoord, 0.5)));
            }
            """);
        assertFalse(r.source().contains("sampler2DShadow"), r.source());
        assertTrue(r.source().contains("afterglow_shadowCompare(map, p)"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void texelFetchAndTextureSizeAreLeftAlone() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex0;
            void main() {
                vec2 size = vec2(textureSize(shadowtex0, 0));
                gl_FragColor = vec4(texelFetch(shadowtex0, ivec2(size * 0.5), 0).x);
            }
            """);
        assertTrue(r.source().contains("textureSize(shadowtex0, 0)"), r.source());
        assertTrue(r.source().contains("texelFetch(shadowtex0,"), r.source());
        assertFalse(r.source().contains("afterglow_shadowCompare("), r.source());
        assertCompiles(r.source());
    }

    @Test
    void aPlainSamplerOnTheSameMapIsNotCompared() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2D shadowtex0;
            varying vec2 texcoord;
            void main() {
                gl_FragColor = texture2D(shadowtex0, texcoord);
            }
            """);
        assertTrue(r.source().contains("texture(shadowtex0, texcoord)"), r.source());
        assertFalse(r.source().contains("afterglow_shadow"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void macrosThatSampleTheMapAreRewritten() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 330
            uniform sampler2DShadow shadowtex1;
            in vec2 texcoord;
            #define LIT(p) texture(shadowtex1, p)
            void main() {
                gl_FragColor = vec4(LIT(vec3(texcoord, 0.5)));
            }
            """);
        assertTrue(r.source().contains("#define LIT(p) afterglow_shadowCompare(shadowtex1, p)"), r.source());
        assertCompiles(r.source());
    }

    @Test
    void lookupsOutsideTheMapAreClampedToItsEdge() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2DShadow shadowtex1;
            void main() {
                gl_FragColor = shadow2D(shadowtex1, vec3(7.0, -3.0, 0.5));
            }
            """);
        // texelFetch out of bounds is undefined: every tap goes through the clamping helper.
        String helper = r.source().substring(0, r.source().indexOf("#line 1"));
        assertTrue(helper.contains("clamp(p, ivec2(0), hi)"), helper);
        int fetches = helper.split("texelFetch\\(", -1).length - 1;
        assertEquals(1, fetches, "only the clamping tap may call texelFetch:\n" + helper);
    }

    @Test
    void aComparisonSamplerThatIsNotAShadowMapIsStillRefused() {
        PackException e = assertThrows(PackException.class, () -> fragment("""
            #version 130
            uniform sampler2DShadow mystery;
            void main() {
                gl_FragColor = shadow2D(mystery, vec3(0.5));
            }
            """));
        assertTrue(e.getMessage().contains("sampler2DShadow") && e.getMessage().contains("mystery"), e.getMessage());
    }

    @Test
    void anUnusedComparisonSamplerIsDroppedSilently() throws Exception {
        GlslRewriter.Result r = fragment("""
            #version 130
            uniform sampler2DShadow mystery;
            void main() {
                gl_FragColor = vec4(1.0);
            }
            """);
        assertTrue(r.samplers().isEmpty());
        assertFalse(r.source().contains("mystery"), r.source());
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*ShadowSamplerRewriteTest*'`
Expected: compilation fails (`SamplerNames.SHADOW_DEPTH0`).

- [ ] **Step 3: Implement `SamplerNames`**

Add the constants, entries and methods:

```java
    /** The shadow map: depth of everything that casts, depth of opaque casters only, and the two colour targets. */
    public static final int SHADOW_DEPTH0 = -5;
    public static final int SHADOW_DEPTH1 = -6;
    public static final int SHADOW_COLOR0 = -7;
    public static final int SHADOW_COLOR1 = -8;
```

In `NAMES`, add:

```java
        Map.entry("shadowtex0", SHADOW_DEPTH0), Map.entry("shadow", SHADOW_DEPTH0), Map.entry("watershadow", SHADOW_DEPTH0),
        Map.entry("shadowtex1", SHADOW_DEPTH1),
        Map.entry("shadowcolor", SHADOW_COLOR0), Map.entry("shadowcolor0", SHADOW_COLOR0), Map.entry("shadowcolor1", SHADOW_COLOR1)
```

```java
    public static boolean isShadow(int slot) {
        return slot <= SHADOW_DEPTH0 && slot >= SHADOW_COLOR1;
    }

    /** As resolve(name), knowing the program's other samplers: with watershadow present, shadow excludes translucents. */
    public static int resolve(String name, java.util.Collection<String> programSamplers) {
        return name.equals("shadow") && programSamplers.contains("watershadow") ? SHADOW_DEPTH1 : resolve(name);
    }
```

- [ ] **Step 4: Implement the rewrite in `GlslRewriter`**

Replace `SHADOW_HELPER` with:

```java
    /**
     * The game's samplers cannot compare depths, so a comparison sampler is an ordinary one and the comparison
     * is done here: 1 where the reference is not behind the stored depth. With AFTERGLOW_SHADOW_LINEAR the four
     * nearest results are blended, as a comparison sampler with linear filtering does.
     */
    private static final String SHADOW_HELPER = """
        float afterglow_shadowTap(sampler2D s, ivec2 p, ivec2 hi, float ref) {
            return step(ref, texelFetch(s, clamp(p, ivec2(0), hi), 0).r);
        }
        float afterglow_shadowCompare(sampler2D s, vec3 c) {
            ivec2 size = textureSize(s, 0);
            ivec2 hi = size - ivec2(1);
        #ifdef AFTERGLOW_SHADOW_LINEAR
            vec2 t = c.xy * vec2(size) - 0.5;
            ivec2 b = ivec2(floor(t));
            vec2 f = t - floor(t);
            float top = mix(afterglow_shadowTap(s, b, hi, c.z), afterglow_shadowTap(s, b + ivec2(1, 0), hi, c.z), f.x);
            float bottom = mix(afterglow_shadowTap(s, b + ivec2(0, 1), hi, c.z), afterglow_shadowTap(s, b + ivec2(1, 1), hi, c.z), f.x);
            return mix(top, bottom, f.y);
        #else
            return afterglow_shadowTap(s, ivec2(floor(c.xy * vec2(size))), hi, c.z);
        #endif
        }
        float afterglow_shadowCompare(sampler2D s, vec3 c, float lod) { return afterglow_shadowCompare(s, c); }
        vec4 afterglow_shadow2D(sampler2D s, vec3 c) { return vec4(afterglow_shadowCompare(s, c)); }
        vec4 afterglow_shadow2D(sampler2D s, vec3 c, float lod) { return vec4(afterglow_shadowCompare(s, c)); }
        """;
    private static final Set<String> COMPARING_CALLS = Set.of("texture", "textureLod");
```

Add to `COMMON`: `Map.entry("shadow2DLod", "afterglow_shadow2D")`.

Add this method:

```java
    /**
     * Turns every sampler2DShadow into sampler2D and returns the names declared with it. uniformNames receives
     * the ones declared as uniforms: those must be shadow maps, which rewriteUniform checks when they are used.
     */
    private static Set<String> lowerComparisonSamplers(List<Token> tokens, Set<String> uniformNames) {
        Set<String> names = new LinkedHashSet<>();
        for (int i = 0; i < tokens.size(); i++) {
            Token t = tokens.get(i);
            if (t.kind() != Kind.IDENT || !t.text().equals("sampler2DShadow")) {
                continue;
            }
            tokens.set(i, new Token(Kind.IDENT, "sampler2D"));
            boolean uniform = false;
            for (int j = i - 1; j >= 0; j--) {
                Token p = tokens.get(j);
                if (p.kind() == Kind.SPACE || p.kind() == Kind.COMMENT || (p.kind() == Kind.IDENT && PRECISION.contains(p.text()))) {
                    continue;
                }
                uniform = p.kind() == Kind.IDENT && p.text().equals("uniform");
                break;
            }
            // A uniform declaration may list several names; a parameter or local has one.
            for (int j = i + 1; j < tokens.size(); j++) {
                Token d = tokens.get(j);
                if (d.kind() == Kind.SPACE || d.kind() == Kind.COMMENT) {
                    continue;
                }
                if (d.kind() == Kind.IDENT) {
                    names.add(d.text());
                    if (uniform) {
                        uniformNames.add(d.text());
                    }
                    if (!uniform) {
                        break;
                    }
                } else if (!(uniform && isPunct(d, ","))) {
                    break;
                }
            }
        }
        return names;
    }

    /** The first argument of the call whose name is tokens[i], when it is a single identifier; otherwise null. */
    private static String firstArgumentName(List<Token> tokens, int i) {
        int[] found = new int[2];
        int count = 0;
        for (int j = i + 1; j < tokens.size() && count < 2; j++) {
            Kind k = tokens.get(j).kind();
            if (k != Kind.SPACE && k != Kind.COMMENT) {
                found[count++] = j;
            }
        }
        if (count < 2 || !isPunct(tokens.get(found[0]), "(") || tokens.get(found[1]).kind() != Kind.IDENT) {
            return null;
        }
        return tokens.get(found[1]).text();
    }
```

In `rewrite(String, Stage, VertexLayout, int[], Varyings)`, right after `List<Token> tokens = ...`:

```java
        Set<String> comparisonUniforms = new LinkedHashSet<>();
        Set<String> comparisonSamplers = lowerComparisonSamplers(tokens, comparisonUniforms);
```

In the step 1 loop, as the first thing inside `else if (t.kind() == Kind.IDENT) {`:

```java
                if (COMPARING_CALLS.contains(t.text()) && comparisonSamplers.contains(firstArgumentName(tokens, i))) {
                    tokens.set(i, new Token(Kind.IDENT, "afterglow_shadowCompare"));
                    continue;
                }
```

and where a directive is renamed, pass the names: change the call to `renameDirective(t.text(), renames, stage, outputs, comparisonSamplers)` and, at the top of `renameDirective`, add the parameter `Set<String> comparisonSamplers` and:

```java
        for (String sampler : comparisonSamplers) {
            text = text.replaceAll("\\b(?:texture|textureLod)(\\s*\\(\\s*)" + Pattern.quote(sampler) + "\\b",
                "afterglow_shadowCompare$1" + Matcher.quoteReplacement(sampler));
        }
```

Pass `comparisonUniforms` to `rewriteUniform` (new last parameter `Set<String> comparisonUniforms`) and replace its opaque-type check:

```java
            if (anyUsed) {
                if (!type.equals("sampler2D")) {
                    // Every texture Afterglow can bind is 2D; binding one to another sampler type is undefined.
                    throw new PackException("sampler type " + type + " is not supported yet (" + String.join(", ", names)
                        + ")", null, 0);
                }
                for (String name : names) {
                    int slot = SamplerNames.resolve(name);
                    if (comparisonUniforms.contains(name) && slot != SamplerNames.SHADOW_DEPTH0 && slot != SamplerNames.SHADOW_DEPTH1) {
                        throw new PackException("sampler type sampler2DShadow is not supported yet (" + name
                            + "): only the shadow map can be compared against", null, 0);
                    }
                }
                samplers.addAll(names);
                return;
            }
```

Change the header condition to:

```java
        if (uses.containsKey("afterglow_shadow2D") || uses.containsKey("afterglow_shadowCompare")) {
            header.append(SHADOW_HELPER);
        }
```

The use count in step 2 runs after the renames, so a `shadow2D` call is already counted as `afterglow_shadow2D`. A uniform used only through a macro counts through the directive's words, as before.

- [ ] **Step 5: Run the tests, and fix the ones that expected a refusal**

Run: `./gradlew :core:test`
Expected: the 10 new tests pass. If an older test fails because it used `sampler2DShadow shadowtex0/1` as its example of an unsupported sampler type, change its sampler name to `mystery` (the behaviour it pins is "an unsupported sampler type is a pack error", which still holds) and run again. All tests pass.

- [ ] **Step 6: Commit**

```bash
git add core/src
git commit -m "Compare against the shadow map in GLSL: sampler2DShadow becomes sampler2D"
```

---

### Task 5: Loading the `shadow` program, and `program.<name>.enabled`

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/ProgramSwitches.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`, `ShaderPackLoader.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackSurvey.java` (the `new ShaderPack(` call gets a last argument `null`)
- Test: `core/src/test/java/dev/afterglow/core/ShadowLoadTest.java`

**Interfaces:**
- Consumes: `Preprocessor.process`, `PackFiles`.
- Produces:
  - `ShaderPack` gains a last component `ProgramSource shadowProgram` (null when the pack has none or it is switched off).
  - `public record ProgramSwitches(Set<String> disabled, List<String> warnings)` with `public static ProgramSwitches parse(String processedProperties)` and `public boolean isDisabled(String folder, String program)`.

- [ ] **Step 1: Write the failing tests**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShadowLoadTest {
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";
    static final String FRAGMENT = "void main() { gl_FragData[0] = vec4(1.0); }\n";

    static void write(Path root, String path, String text) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static ShaderPack load(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return ShaderPackLoader.load("p", files);
        }
    }

    static Path packWithShadow(Path root) throws Exception {
        write(root, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(root, "shaders/shadow.vsh", VERTEX);
        write(root, "shaders/shadow.fsh", FRAGMENT);
        return root;
    }

    @Test
    void aPackWithoutAShadowProgramHasNone(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        assertNull(load(tmp).shadowProgram());
    }

    @Test
    void theShadowProgramIsLoadedWithBothStages(@TempDir Path tmp) throws Exception {
        ShaderPack pack = load(packWithShadow(tmp));
        assertEquals("shadow", pack.shadowProgram().name());
        assertTrue(pack.shadowProgram().vertex().text().contains("ftransform"));
        assertTrue(pack.shadowProgram().fragment().text().contains("gl_FragData"));
    }

    @Test
    void theDimensionFolderWins(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/dimension.properties", "dimension.world0=minecraft:overworld\n");
        write(tmp, "shaders/world0/shadow.vsh", VERTEX);
        write(tmp, "shaders/world0/shadow.fsh", "void main() { gl_FragData[0] = vec4(0.25); }\n");
        ShaderPack pack = load(tmp);
        assertTrue(pack.shadowProgram().fragment().text().contains("0.25"));
        assertEquals("world0", pack.folder());
    }

    @Test
    void aShadowProgramWithOneStageIsAPackError(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shadow.fsh", FRAGMENT);
        PackException e = assertThrows(PackException.class, () -> load(tmp));
        assertTrue(e.getMessage().contains("shadow.vsh"), e.getMessage());
    }

    @Test
    void enabledFalseSwitchesAProgramOff(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/composite.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shaders.properties", "program.shadow.enabled=false\nprogram.composite.enabled = false\n");
        ShaderPack pack = load(tmp);
        assertNull(pack.shadowProgram());
        assertEquals(java.util.List.of("final"), pack.programs().stream().map(ShaderPack.ProgramSource::name).toList());
    }

    @Test
    void theFolderPrefixedFormSwitchesOffTheProgramOfThatFolderOnly(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/dimension.properties", "dimension.world0=minecraft:overworld\ndimension.world-1=minecraft:the_nether\n");
        write(tmp, "shaders/world0/shadow.vsh", VERTEX);
        write(tmp, "shaders/world0/shadow.fsh", FRAGMENT);
        write(tmp, "shaders/shaders.properties", "program.world0/shadow.enabled=false\n");
        assertNull(load(tmp).shadowProgram());

        // The same pack for a dimension with another folder keeps its root shadow program.
        write(tmp, "shaders/world-1/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack nether = ShaderPackLoader.load("p", files, new LoadContext("minecraft:the_nether", Map.of(), Map.of()));
            assertNotNull(nether.shadowProgram());
        }
    }

    @Test
    void theSwitchFollowsTheOptionsThroughConditionals(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/lib/settings.glsl", "#define SHADOW_QUALITY 2 //[-1 0 1 2]\n");
        write(tmp, "shaders/final.fsh", "#include \"/lib/settings.glsl\"\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shaders.properties", "#if SHADOW_QUALITY == -1\nprogram.shadow.enabled=false\n#endif\n");
        assertNotNull(load(tmp).shadowProgram());
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack off = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of("SHADOW_QUALITY", "-1"), Map.of()));
            assertNull(off.shadowProgram());
        }
    }

    @Test
    void anExpressionLeavesTheProgramEnabledAndWarns(@TempDir Path tmp) throws Exception {
        packWithShadow(tmp);
        write(tmp, "shaders/shaders.properties", "program.shadow.enabled=SHADOWS && !POTATO\n");
        ShaderPack pack = load(tmp);
        assertNotNull(pack.shadowProgram());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("program.shadow.enabled") && w.contains("SHADOWS && !POTATO")),
            pack.warnings().toString());
    }

    @Test
    void aPackWhoseOnlyProgramIsSwitchedOffHasNothingToRun(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "void main() { gl_FragColor = vec4(1.0); }\n");
        write(tmp, "shaders/shaders.properties", "program.final.enabled=false\n");
        assertThrows(PackException.class, () -> load(tmp));
    }
}
```

- [ ] **Step 2: Run them to see them fail**

Run: `./gradlew :core:test --tests '*ShadowLoadTest*'`
Expected: compilation fails (`shadowProgram()`).

- [ ] **Step 3: Implement `ProgramSwitches`**

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The program.<name>.enabled lines of shaders.properties. Only the literals true and false are understood. */
public record ProgramSwitches(Set<String> disabled, List<String> warnings) {
    public static final ProgramSwitches NONE = new ProgramSwitches(Set.of(), List.of());

    private static final Pattern LINE = Pattern.compile("^program\\.([\\w/+-]+)\\.enabled\\s*=\\s*(.*)$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static ProgramSwitches parse(String properties) {
        Set<String> disabled = new HashSet<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String value = m.group(2).strip();
            if (value.equals("false")) {
                disabled.add(m.group(1));
            } else if (value.equals("true")) {
                disabled.remove(m.group(1));
            } else {
                warnings.add("shaders.properties:" + (i + 1) + ": program." + m.group(1) + ".enabled = " + value
                    + " is an expression Afterglow does not evaluate; the program stays enabled");
            }
        }
        return new ProgramSwitches(Set.copyOf(disabled), List.copyOf(warnings));
    }

    /** folder is the dimension folder the program file was found in, or empty for the shaders root. */
    public boolean isDisabled(String folder, String program) {
        return disabled.contains(folder.isEmpty() ? program : folder + "/" + program);
    }
}
```

A folder-prefixed line applies to the file in that folder; an unprefixed line to the file at the root. That is how OptiFine reads them and what the sixth test pins.

- [ ] **Step 4: Implement the loader changes**

`ShaderPack.java`: add `ProgramSource shadowProgram` as the last record component; extend the comment: "shadowProgram is the pack's shadow program, or null".

`ShaderPackLoader.load`:

1. Move the evaluation of `shaders.properties` up, before step 3, and keep the processed text. Replace step 5 with a use of it:

```java
        // 2b. shaders.properties with its conditionals evaluated: program switches now, textures later.
        String processedProperties = "";
        if (shadersProperties != null) {
            MacroTable macros = new MacroTable(context.macros());
            options.macroValues(accepted).forEach(macros::define);
            Preprocessor.Result result = Preprocessor.process(shadersProperties, macros, "shaders/shaders.properties");
            warnings.addAll(result.warnings());
            processedProperties = result.text();
        }
        ProgramSwitches switches = ProgramSwitches.parse(processedProperties);
        warnings.addAll(switches.warnings());
```

and step 5 becomes:

```java
        PackTextures textures = PackTextures.NONE;
        if (shadersProperties != null) {
            textures = PackTextures.parse(processedProperties, files);
            warnings.addAll(textures.warnings());
        }
```

2. Give `readStage` a `ProgramSwitches switches` parameter and skip switched-off programs right after `fragmentPath` is found:

```java
            if (switches.isDisabled(folderOf(fragmentPath.get(), folder), program)) {
                continue;
            }
```

with the helper:

```java
    /** The dimension folder a located file is in, or empty when it is at the shaders root. */
    private static String folderOf(String path, String folder) {
        return !folder.isEmpty() && path.startsWith("shaders/" + folder + "/") ? folder : "";
    }
```

3. In the gbuffer loop, after the both-stages check: `if (switches.isDisabled(folderOf(fragmentPath.get(), folder), program)) { continue; }`.

4. After the gbuffer loop, the shadow program:

```java
        ShaderPack.ProgramSource shadow = null;
        Optional<String> shadowVertex = locate(files, folder, "shadow.vsh");
        Optional<String> shadowFragment = locate(files, folder, "shadow.fsh");
        if (shadowVertex.isPresent() != shadowFragment.isPresent()) {
            throw new PackException("the shadow program needs both stages; missing shaders/shadow"
                + (shadowVertex.isEmpty() ? ".vsh" : ".fsh"), null, 0);
        }
        if (shadowFragment.isPresent() && !switches.isDisabled(folderOf(shadowFragment.get(), folder), "shadow")) {
            usedFolder[0] |= !folder.isEmpty() && shadowFragment.get().startsWith("shaders/" + folder + "/");
            shadow = new ShaderPack.ProgramSource("shadow", read(files, shadowVertex.get(), context, warnings),
                read(files, shadowFragment.get(), context, warnings));
        }
```

5. Pass `shadow` as the last argument of `new ShaderPack(`. The "pack has no ... programs" check stays as it is: a shadow program alone draws nothing on screen.

`PackSurvey.java`: add `, null` to its `new ShaderPack(` call.

- [ ] **Step 5: Run the tests**

Run: `./gradlew :core:test`
Expected: all pass, including the 9 new ones.

- [ ] **Step 6: Commit**

```bash
git add core/src
git commit -m "Load a pack's shadow program and honour program.<name>.enabled"
```

---

### Task 6: Compiling the shadow program and classifying shadow samplers

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/VertexLayout.java`, `GlslRewriter.java` (one line), `PackCompiler.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackSurvey.java`
- Create: `testpacks/afterglow-shadow-test/shaders/shadow.vsh`, `shadow.fsh`, `gbuffers_terrain.vsh`, `gbuffers_terrain.fsh`, `final.fsh`
- Test: `core/src/test/java/dev/afterglow/core/ShadowCompileTest.java`

**Interfaces:**
- Consumes: `ShadowSettings.parse` (Task 2), `SamplerNames.isShadow`/`resolve(name, samplers)` (Task 4), `ShaderPack.shadowProgram()` (Task 5).
- Produces:
  - `VertexLayout` gains a last component `String vertexEpilogue` (GLSL statements run after the pack's vertex `main`), and `VertexLayout.shadow()` / `VertexLayout.shadowQuadFetch()`.
  - `CompiledPack` gains three last components: `GbufferProgram shadowProgram` (null when the pack has none or it failed), `ShadowSettings shadow`, `String shadowError` (null unless the shadow program was skipped; it then says why). The shadow `GbufferProgram` has `kind() == DrawKind.TERRAIN`, `programName() == "shadow"`, and `drawBuffers()` naming shadow colour targets (a subset of 0 and 1).
  - Every compiled program gets `#define AFTERGLOW_SHADOW_LINEAR` when `shadowHardwareFiltering` is true.
  - The shadow vertex source converts clip z to the range 0..1 when `AFTERGLOW_Z_ZERO_TO_ONE` is defined; the mod defines it on such a backend.

- [ ] **Step 1: Write the test pack**

`testpacks/afterglow-shadow-test/shaders/shadow.vsh`:

```glsl
#version 120
attribute vec4 mc_Entity;
varying vec2 texcoord;
varying vec4 tint;

void main() {
    gl_Position = ftransform();
    texcoord = gl_MultiTexCoord0.xy;
    tint = gl_Color;
}
```

`shadow.fsh`:

```glsl
#version 120
// What the light keeps of its colour when it passes through this fragment: the block's own colour.
uniform sampler2D tex;
varying vec2 texcoord;
varying vec4 tint;

const int shadowMapResolution = 2048;
const float shadowDistance = 96.0;
const float sunPathRotation = -30.0;
const bool shadowHardwareFiltering = true;

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(tex, texcoord) * tint;
    gl_FragData[0] = vec4(albedo.rgb, 1.0);
}
```

`gbuffers_terrain.vsh`:

```glsl
#version 120
uniform mat4 gbufferModelViewInverse;
uniform mat4 shadowModelView;
uniform mat4 shadowProjection;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 shadowPos;

void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    tint = gl_Color;
    // Camera-relative world position, then into the shadow map: xy is where to look, z what to compare.
    vec4 world = gbufferModelViewInverse * (gl_ModelViewMatrix * gl_Vertex);
    vec4 clip = shadowProjection * (shadowModelView * world);
    shadowPos = clip.xyz * 0.5 + 0.5;
}
```

`gbuffers_terrain.fsh`:

```glsl
#version 120
// Terrain lit by the shadow map: full light where nothing is in the way, the caster's colour under
// translucent blocks, and a third of the light where an opaque block is in the way.
uniform sampler2D texture;
uniform sampler2DShadow shadowtex0;
uniform sampler2DShadow shadowtex1;
uniform sampler2D shadowcolor0;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 shadowPos;

/* DRAWBUFFERS:0 */
void main() {
    vec4 albedo = texture2D(texture, texcoord) * tint;
    vec3 p = vec3(shadowPos.xy, shadowPos.z - 0.0015);
    float all = shadow2D(shadowtex0, p).x;
    float opaque = shadow2D(shadowtex1, p).x;
    vec3 through = texture2D(shadowcolor0, shadowPos.xy).rgb;
    vec3 light = mix(vec3(0.33), mix(through, vec3(1.0), all), opaque);
    gl_FragData[0] = vec4(albedo.rgb * light, albedo.a);
}
```

`final.fsh`:

```glsl
#version 120
// The frame, with the shadow map's depth in the bottom-left corner.
uniform sampler2D colortex0;
uniform sampler2D shadowtex0;
varying vec2 texcoord;

void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    if (texcoord.x < 0.25 && texcoord.y < 0.25) {
        color = vec3(texture2D(shadowtex0, texcoord * 4.0).r);
    }
    gl_FragColor = vec4(color, 1.0);
}
```

- [ ] **Step 2: Write the failing tests**

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShadowCompileTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-shadow-test");
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";
    static final String FINAL = "uniform sampler2D colortex0;\nvoid main() { gl_FragColor = texture2D(colortex0, vec2(0.5)); }\n";

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static void write(Path root, String path, String text) throws Exception {
        Path file = root.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    @Test
    void theTestPackCompilesWithItsShadowProgram() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        assertNull(pack.shadowError());
        GbufferProgram shadow = pack.shadowProgram();
        assertEquals("shadow", shadow.programName());
        assertEquals(DrawKind.TERRAIN, shadow.kind());
        assertArrayEquals(new int[] {0}, shadow.drawBuffers());
        assertEquals(List.of("Sampler0"), shadow.samplers());
        assertTrue(shadow.readsBlockId());
        assertEquals(2048, pack.shadow().resolution());
        assertEquals(96f, pack.shadow().distance());
        assertEquals(-30f, pack.shadow().sunPathRotation());
        assertTrue(pack.shadow().hardwareFiltering());
        // The pack's own clip position is in the legacy convention; the backend's is applied after its main.
        assertTrue(shadow.vertexSource().contains("AFTERGLOW_Z_ZERO_TO_ONE"), shadow.vertexSource());
        GbufferProgram terrain = pack.gbufferPrograms().get(0);
        assertTrue(terrain.samplers().containsAll(List.of("shadowtex0", "shadowtex1", "shadowcolor0")), terrain.samplers().toString());
        assertTrue(terrain.fragmentSource().contains("#define AFTERGLOW_SHADOW_LINEAR"), "linear filtering was asked for");
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void theShadowVertexStageCompilesForBothDepthRanges() throws Exception {
        GbufferProgram shadow = compile(PACK).shadowProgram();
        for (String defines : List.of("", "#define AFTERGLOW_Z_ZERO_TO_ONE\n", "#define MULTIDRAW_TERRAIN\n#define AFTERGLOW_Z_ZERO_TO_ONE\n")) {
            String source = IncludeExpander.expand(PackCompiler.withDefines(shadow.vertexSource(), defines), VanillaStandIns.INCLUDES);
            assertEquals(java.util.Optional.empty(), validator.validate(source, GlslRewriter.Stage.VERTEX, "shadow"), defines);
        }
    }

    @Test
    void aPackWithoutAShadowProgramCompilesAsBeforeAndWarnsAboutShadowSamplers(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", """
            uniform sampler2DShadow shadowtex1;
            uniform sampler2D shadowcolor0;
            void main() { gl_FragColor = shadow2D(shadowtex1, vec3(0.5)) + texture2D(shadowcolor0, vec2(0.5)); }
            """);
        CompiledPack pack = compile(tmp);
        assertNull(pack.shadowProgram());
        assertNull(pack.shadowError());
        assertEquals(ShadowSettings.DEFAULT, pack.shadow());
        assertEquals(2, pack.warnings().size(), pack.warnings().toString());
        assertTrue(pack.warnings().stream().allMatch(w -> w.contains("final") && w.contains("no shadow pass") && w.contains("fully lit")),
            pack.warnings().toString());
    }

    @Test
    void theShadowProgramCannotSampleTheShadowMap(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/gbuffers_terrain.vsh", VERTEX);
        write(tmp, "shaders/gbuffers_terrain.fsh", "void main() { gl_FragData[0] = vec4(1.0); }\n");
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh",
            "uniform sampler2D shadowtex0;\nvoid main() { gl_FragData[0] = texture2D(shadowtex0, vec2(0.5)); }\n");
        CompiledPack pack = compile(tmp);
        // The rest of the pack still runs; its shadow pass is skipped and says why.
        assertNull(pack.shadowProgram());
        assertTrue(pack.shadowError().contains("shadowtex0") && pack.shadowError().contains("shadow pass is writing"), pack.shadowError());
        assertEquals(1, pack.gbufferPrograms().size());
    }

    @Test
    void aShadowProgramThatDoesNotCompileIsReportedWithItsFileAndLine(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", "void main() {\n  gl_FragData[0] = nonsense;\n}\n");
        CompiledPack pack = compile(tmp);
        assertNull(pack.shadowProgram());
        assertTrue(pack.shadowError().contains("shadow.fsh:2"), pack.shadowError());
        assertTrue(pack.shadowError().contains("nonsense"), pack.shadowError());
    }

    @Test
    void theShadowProgramHasTwoColourTargetsAndNoMore(@TempDir Path a, @TempDir Path b) throws Exception {
        for (Path root : List.of(a, b)) {
            write(root, "shaders/final.fsh", FINAL);
            write(root, "shaders/shadow.vsh", VERTEX);
        }
        write(a, "shaders/shadow.fsh", "/* DRAWBUFFERS:01 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }\n");
        assertArrayEquals(new int[] {0, 1}, compile(a).shadowProgram().drawBuffers());
        write(b, "shaders/shadow.fsh", "/* DRAWBUFFERS:02 */\nvoid main() { gl_FragData[0] = vec4(1.0); gl_FragData[1] = vec4(0.5); }\n");
        assertTrue(compile(b).shadowError().contains("shadowcolor2"), compile(b).shadowError());
    }

    @Test
    void aBadShadowResolutionFailsThePack(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", "const int shadowMapResolution = 1000;\n" + FINAL);
        PackException e = assertThrows(PackException.class, () -> compile(tmp));
        assertTrue(e.getMessage().contains("shadowMapResolution"), e.getMessage());
    }

    @Test
    void theShadowProgramMayReadTheNoiseTextureAndWarnsAboutWhatItCannotRead(@TempDir Path tmp) throws Exception {
        write(tmp, "shaders/final.fsh", FINAL);
        write(tmp, "shaders/shadow.vsh", VERTEX);
        write(tmp, "shaders/shadow.fsh", """
            uniform sampler2D noisetex;
            uniform sampler2D depthtex0;
            void main() { gl_FragData[0] = texture2D(noisetex, vec2(0.5)) + texture2D(depthtex0, vec2(0.5)); }
            """);
        CompiledPack pack = compile(tmp);
        assertNotNull(pack.shadowProgram());
        assertEquals(1, pack.warnings().size(), pack.warnings().toString());
        assertTrue(pack.warnings().get(0).contains("shadow samples depthtex0") && pack.warnings().get(0).contains("black"));
    }
}
```

- [ ] **Step 3: Run them to see them fail**

Run: `./gradlew :core:test --tests '*ShadowCompileTest*'`
Expected: compilation fails (`shadowProgram()` on `CompiledPack`).

- [ ] **Step 4: `VertexLayout`: an epilogue for the vertex stage, and the shadow layouts**

Add the record component `String vertexEpilogue` last, pass `""` for it in the three existing `new VertexLayout(` calls, and add:

```java
    /**
     * A shadow program writes its own clip position with the shadow matrices, which are in the legacy
     * convention (z from -w to w). A backend whose depth range is 0..1 needs it mapped after the pack's main.
     */
    private static final String SHADOW_CLIP = """
        #ifdef AFTERGLOW_Z_ZERO_TO_ONE
            gl_Position.z = (gl_Position.z + gl_Position.w) * 0.5;
        #endif
        """;

    /** Terrain drawn into the shadow map. */
    public static VertexLayout shadow() {
        return new VertexLayout(DrawKind.TERRAIN, TERRAIN + TERRAIN_CONSTANTS, "", TERRAIN_FRAGMENT_PRELUDE,
            TERRAIN_ATLAS_EPILOGUE, EPILOGUE, SHADOW_CLIP);
    }

    public static VertexLayout shadowQuadFetch() {
        return new VertexLayout(DrawKind.TERRAIN, TERRAIN + TERRAIN_COMPUTED, QUAD_FETCH, TERRAIN_FRAGMENT_PRELUDE,
            TERRAIN_ATLAS_EPILOGUE, EPILOGUE, SHADOW_CLIP);
    }
```

In `GlslRewriter`, the generated terrain vertex `main` ends with the epilogue: change `wrapper.append("    afterglow_main();\n}\n");` to

```java
            wrapper.append("    afterglow_main();\n").append(layout.vertexEpilogue()).append("}\n");
```

- [ ] **Step 5: `PackCompiler`**

1. Extend the record: `CompiledPack(..., PackTextures textures, GbufferProgram shadowProgram, ShadowSettings shadow, String shadowError)`, and its comment: "shadowProgram is null when the pack has no shadow pass; shadowError is null unless the shadow program was skipped and then says why."

2. In `compile`, before `compilePost` is first called, create the warnings list and the settings, and build the macro text once:

```java
        List<String> warnings = new ArrayList<>(pack.warnings());
        ShadowSettings shadowSettings = ShadowSettings.parse(shadowSources(pack), warnings);
        String macros = macroDefines(pack.macros()) + (shadowSettings.hardwareFiltering() ? "#define AFTERGLOW_SHADOW_LINEAR\n" : "");
        boolean hasShadow = pack.shadowProgram() != null;
```

(remove the later `new ArrayList<>(pack.warnings())` and the `String macros = macroDefines(pack.macros());` lines in `compile` and `compileGbuffers`; `compileGbuffers` takes `String macros` as a parameter instead.)

```java
    /** Every program's text, the shadow program's first: its value for a shadow constant wins. */
    private static List<String> shadowSources(ShaderPack pack) {
        List<ShaderPack.ProgramSource> all = new ArrayList<>();
        if (pack.shadowProgram() != null) {
            all.add(pack.shadowProgram());
        }
        all.addAll(pack.gbufferPrograms());
        all.addAll(pack.deferredPrograms());
        all.addAll(pack.programs());
        List<String> texts = new ArrayList<>();
        for (ShaderPack.ProgramSource program : all) {
            if (program.vertex() != null) {
                texts.add(program.vertex().text());
            }
            texts.add(program.fragment().text());
        }
        return texts;
    }
```

3. The shadow program is compiled before the others, so that a failed one counts as "no shadow pass" for their warnings:

```java
        GbufferProgram shadowProgram = null;
        String shadowError = null;
        if (hasShadow) {
            try {
                shadowProgram = compileShadow(pack.shadowProgram(), validator, vanillaIncludes, macros, unknown, warnings);
            } catch (PackException e) {
                shadowError = e.getMessage();
            }
        }
        boolean shadowPass = shadowProgram != null;
```

`PackException.getMessage()` already starts with `file:line: ` when the exception has them, which is what the test `aShadowProgramThatDoesNotCompileIsReportedWithItsFileAndLine` pins.

A pack whose only loadable program would be the shadow program is not possible (the loader refuses a pack with nothing to draw), so a shadow failure never has to become the pack's error.

4. `compilePost` and `compileGbuffers` get two more parameters, `boolean shadowPass` and `List<String> warnings` (`compileGbuffers` already has the list). In `compilePost`, after `samplers` is complete:

```java
            warnAboutShadowSamplers(program.name(), samplers, shadowPass, warnings);
```

and in `compileGbuffers`, inside the sampler loop, before the `UNSUPPORTED` check: `if (SamplerNames.isShadow(slot)) { continue; }`, and after the loop the same `warnAboutShadowSamplers(program.name(), samplers, shadowPass, warnings);`.

```java
    private static void warnAboutShadowSamplers(String program, Set<String> samplers, boolean shadowPass, List<String> warnings) {
        if (shadowPass) {
            return;
        }
        for (String sampler : samplers) {
            if (SamplerNames.isShadow(SamplerNames.resolve(sampler))) {
                String warning = program + " samples " + sampler + ", but the pack has no shadow pass; it reads as fully lit";
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            }
        }
    }
```

5. `compileShadow`:

```java
    /** The shadow program: terrain drawn into the shadow map's two colour targets. */
    private static GbufferProgram compileShadow(ShaderPack.ProgramSource program, Validator validator,
                                                Map<String, String> vanillaIncludes, String macros, Set<String> unknown,
                                                List<String> warnings) throws PackException {
        String vertexFile = "shaders/shadow.vsh";
        String fragmentFile = "shaders/shadow.fsh";
        PassDirectives directives;
        try {
            directives = PassDirectives.parse(program.fragment().text());
        } catch (PackException e) {
            throw new PackException(e.getMessage(), fragmentFile, 0);
        }
        int[] drawBuffers = directives.drawBuffers();
        for (int buffer : drawBuffers) {
            if (buffer > 1) {
                throw new PackException("the shadow program writes shadowcolor" + buffer
                    + "; Afterglow has shadowcolor0 and shadowcolor1", fragmentFile, 0);
            }
        }
        GlslRewriter.Result vertex;
        GlslRewriter.Result fragment;
        try {
            vertex = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX, VertexLayout.shadow(), new int[0],
                GlslRewriter.Varyings.NONE);
        } catch (PackException e) {
            throw new PackException(e.getMessage(), vertexFile, 0);
        }
        try {
            // Attachment n of the shadow pass is shadowcolor n.
            fragment = GlslRewriter.rewriteGbuffer(program.fragment().text(), Stage.FRAGMENT, VertexLayout.shadow(), drawBuffers,
                vertex.varyings());
        } catch (PackException e) {
            throw new PackException(e.getMessage(), fragmentFile, 0);
        }
        String vertexSource = withDefines(vertex.source(), macros);
        String fragmentSource = withDefines(fragment.source(), macros);
        Set<String> samplers = new LinkedHashSet<>(vertex.samplers());
        samplers.addAll(fragment.samplers());
        for (String sampler : samplers) {
            if (sampler.equals("Sampler0") || sampler.equals("Sampler2")) {
                continue;
            }
            int slot = SamplerNames.resolve(sampler);
            if (SamplerNames.isShadow(slot)) {
                throw new PackException("sampler " + sampler + " reads the shadow map, which the shadow pass is writing",
                    fragmentFile, 0);
            }
            if (slot == SamplerNames.UNSUPPORTED || slot == SamplerNames.DEPTH || slot == SamplerNames.DEPTH_NO_TRANSLUCENTS) {
                String warning = "shadow samples " + sampler + ", which Afterglow does not provide there; it reads as black";
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            }
        }
        List<String> forms = List.of("#define ALPHA_CUTOUT 0.5\n", "#define MULTIDRAW_TERRAIN\n#define ALPHA_CUTOUT 0.5\n",
            "#define MULTIDRAW_TERRAIN\n#define AFTERGLOW_Z_ZERO_TO_ONE\n");
        for (String defines : forms) {
            check(validator, IncludeExpander.expand(withDefines(fragmentSource, defines), vanillaIncludes),
                Stage.FRAGMENT, "shadow", program.fragment(), fragmentFile);
            check(validator, IncludeExpander.expand(withDefines(vertexSource, defines), vanillaIncludes),
                Stage.VERTEX, "shadow", program.vertex(), vertexFile);
        }
        String quadFetchVertex = null;
        GlslRewriter.Result fetch;
        try {
            fetch = GlslRewriter.rewriteGbuffer(program.vertex().text(), Stage.VERTEX, VertexLayout.shadowQuadFetch(),
                new int[0], GlslRewriter.Varyings.NONE);
        } catch (PackException e) {
            throw new PackException(e.getMessage(), vertexFile, 0);
        }
        if (fetch.usesQuadFetch()) {
            String fetchSource = withDefines(fetch.source(), macros);
            try {
                for (String defines : forms) {
                    check(validator, IncludeExpander.expand(withDefines(fetchSource, defines), vanillaIncludes),
                        Stage.VERTEX, "shadow", program.vertex(), vertexFile);
                }
                quadFetchVertex = fetchSource;
            } catch (PackException e) {
                warnings.add("shadow: per-quad normals, tangents and mid-texture coordinates are off: " + e.getMessage());
            }
        }
        unknown.addAll(vertex.unknownUniforms());
        unknown.addAll(fragment.unknownUniforms());
        return new GbufferProgram(DrawKind.TERRAIN, "shadow", vertexSource, fragmentSource, drawBuffers,
            List.copyOf(samplers), vertex.usesUniformBlock() || fragment.usesUniformBlock(), quadFetchVertex,
            vertex.source().contains("mc_Entity = "));
    }
```

6. Block IDs are needed when either the gbuffer programs or the shadow program read them:

```java
        boolean readsBlockId = gbuffers.readsBlockId() || (shadowProgram != null && shadowProgram.readsBlockId());
        BlockProperties blockProperties = readsBlockId && !pack.blockProperties().isEmpty()
            ? BlockProperties.parse(pack.blockProperties()) : BlockProperties.EMPTY;
```

7. The `return new CompiledPack(` call gets the three new last arguments `shadowProgram, shadowSettings, shadowError`.

- [ ] **Step 6: `PackSurvey` counts `shadow` as a program Afterglow loads**

In `PackSurvey.java`, where `gbuffer` is decided, treat the shadow program the same way so its blockers are reported: `boolean gbuffer = ProgramSelector.GBUFFER_NAMES.contains(name) || name.equals("shadow");`. In the survey's `gbuffer(...)` method, build the single-program pack with the shadow program in the shadow slot when `name.equals("shadow")` (gbuffer list empty, a trivial `final` so the loader's "nothing to run" rule is not what the survey reports), and fail it with `compiled.shadowError()` when that is not null. Read the method first and keep its reporting style.

- [ ] **Step 7: Run the tests**

Run: `./gradlew :core:test`
Expected: all pass, including the 8 new ones. If `theTestPackCompilesWithItsShadowProgram` reports a warning, read it: the test pack is meant to compile clean.

- [ ] **Step 8: Survey Complementary at its defaults**

Run: `AFTERGLOW_SURVEY_PACK=run/shaderpacks/ComplementaryReimagined_r5.9.3.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun -i 2>&1 | grep -A40 'Pack survey'`
Expected: no cause mentions `sampler2DShadow`; `shadow` is no longer in "does not load at all"; `gbuffers_terrain`, `gbuffers_entities`, `deferred1` and `composite1` are among the programs with nothing stopping them. If `shadow` has a blocker, it is the next thing to fix in this task when it is a defect of this slice (write the failing test first), or to record for Task 8 when it needs something out of scope (for example an image uniform that is live at the defaults).

- [ ] **Step 9: Commit**

```bash
git add core/src testpacks/afterglow-shadow-test
git commit -m "Compile the shadow program and accept shadow samplers in every stage"
```

---

### Task 7: The shadow pass in the game

**Files:**
- Create: `src/main/java/dev/afterglow/mod/ShadowPass.java`, `src/main/java/dev/afterglow/mod/ShadowVariants.java`, `src/main/java/dev/afterglow/mod/VariantSource.java`
- Modify: `src/main/java/dev/afterglow/mod/PipelineVariants.java`, `PassRunner.java`, `PackManager.java`, `mixin/RenderSystemMixin.java`, `mixin/FrontendRenderPassMixin.java`, `mixin/LevelRendererMixin.java`

**Interfaces:**
- Consumes: `CompiledPack.shadowProgram()`, `shadow()`, `shadowError()` (Task 6); `FrameState.shadowModelView()`, `shadowProjection()` (Task 3); `SamplerNames.resolve(name, samplers)`, `isShadow` (Task 4); the probe's answers (Task 1).
- Produces: nothing later tasks call; Task 8 judges it on screen.

Apply what Task 1 found before writing: if the probe needed the preparation moved to another hook, a `y` flip, or anything else, this task's code takes that form. The code below is the form for "the probe worked as written, no flip".

- [ ] **Step 1: `VariantSource`, the interface both variant sets serve the mixins through**

```java
package dev.afterglow.mod;

import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.afterglow.core.PackCompiler.GbufferProgram;

/** The pipelines that replace the game's while one of the pack's geometry passes is open. */
public interface VariantSource {
    /** The replacement for a pipeline, or null to keep the original. Never throws. */
    CompiledRenderPipeline get(RenderPipeline original);

    boolean needsQuads(CompiledRenderPipeline pipeline);

    boolean needsUniforms(CompiledRenderPipeline pipeline);

    /** The program whose extra samplers must be bound when this pipeline is chosen, or null. */
    GbufferProgram extraSamplerProgram(CompiledRenderPipeline pipeline);
}
```

`PipelineVariants`: declare `implements VariantSource, AutoCloseable` and add `@Override` to `get`, `needsQuads`, `needsUniforms`, `extraSamplerProgram`. Add the `Variant` constructor with depth state and culling from Task 1 Step 2, and make `PackSource` package-private.

- [ ] **Step 2: `ShadowVariants`**

```java
package dev.afterglow.mod;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import dev.afterglow.core.PackCompiler;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import dev.afterglow.core.PackException;
import dev.afterglow.core.UniformLayout;
import dev.afterglow.core.VertexLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** The terrain pipelines as the shadow pass needs them: the pack's shadow program, two colour targets, own depth test. */
final class ShadowVariants implements VariantSource, AutoCloseable {
    /** Nearer to the light wins, whatever depth convention the game's own passes use. */
    private static final DepthStencilState DEPTH = new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true);

    private final GbufferProgram program;
    private final GpuFormat[] formats;
    private final int generation;
    private final boolean zZeroToOne;
    private final Map<RenderPipeline, CompiledRenderPipeline> byOriginal = new IdentityHashMap<>();
    private final Set<CompiledRenderPipeline> quads = Collections.newSetFromMap(new IdentityHashMap<>());

    ShadowVariants(GbufferProgram program, GpuFormat color0, GpuFormat color1, int generation, boolean zZeroToOne) {
        this.program = program;
        this.formats = new GpuFormat[] {color0, color1};
        this.generation = generation;
        this.zZeroToOne = zZeroToOne;
    }

    /** Compiles every variant up front. A failure is the shadow pass's, not the pack's: the caller decides. */
    void warm() throws PackException {
        String defines = zZeroToOne ? "#define AFTERGLOW_Z_ZERO_TO_ONE\n" : "";
        PipelineVariants.PackSource source = new PipelineVariants.PackSource(PipelineVariants.vanillaSource());
        Identifier plain = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/shadow");
        source.put(plain, PackCompiler.withDefines(program.vertexSource(), defines), program.fragmentSource());
        Identifier fetch = null;
        if (program.quadFetchVertexSource() != null && TerrainData.quadFetchAvailable()) {
            fetch = Identifier.fromNamespaceAndPath("afterglow", "g" + generation + "/shadow_quads");
            source.put(fetch, PackCompiler.withDefines(program.quadFetchVertexSource(), defines), program.fragmentSource());
        }
        ColorTargetState[] states = new ColorTargetState[2];
        for (int slot = 0; slot < 2; slot++) {
            boolean written = false;
            for (int buffer : program.drawBuffers()) {
                written |= buffer == slot;
            }
            // Slot 0 always exists in the rewritten fragment stage; an unwritten slot keeps what it was cleared to.
            states[slot] = new ColorTargetState(Optional.empty(), formats[slot],
                written ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE);
        }
        for (RenderPipeline original : List.of(RenderPipelines.SOLID_TERRAIN, RenderPipelines.SOLID_TERRAIN_MULTIDRAW,
                RenderPipelines.CUTOUT_TERRAIN, RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW,
                RenderPipelines.TRANSLUCENT_TERRAIN, RenderPipelines.TRANSLUCENT_TERRAIN_MULTIDRAW)) {
            // As for gbuffer programs: only the opaque multi-draw pipelines bind one whole vertex buffer per group.
            boolean useFetch = fetch != null
                && (original == RenderPipelines.SOLID_TERRAIN_MULTIDRAW || original == RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW);
            CompiledRenderPipeline compiled = null;
            if (useFetch) {
                try {
                    compiled = compile(original, fetch, states, true, source);
                    quads.add(compiled);
                } catch (PackException e) {
                    TerrainData.logOnce("Shadow pass: per-quad terrain values are off: " + e.getMessage());
                    fetch = null;
                }
            }
            if (compiled == null) {
                compiled = compile(original, plain, states, false, source);
            }
            byOriginal.put(original, compiled);
        }
    }

    private CompiledRenderPipeline compile(RenderPipeline original, Identifier id, ColorTargetState[] states, boolean withQuads,
                                           PipelineVariants.PackSource source) throws PackException {
        Map<ShaderType, Identifier> shaders = new EnumMap<>(ShaderType.class);
        shaders.put(ShaderType.VERTEX, id);
        shaders.put(ShaderType.FRAGMENT, id);
        List<BindGroupLayout> layouts = new ArrayList<>(original.getBindGroupLayouts());
        BindGroupLayout.Builder extra = BindGroupLayout.builder();
        if (program.usesUniformBlock()) {
            extra.withUniform(UniformLayout.BLOCK_NAME, UniformType.UNIFORM_BUFFER);
        }
        if (withQuads) {
            extra.withUniform(VertexLayout.TEXEL_BUFFER, UniformType.TEXEL_BUFFER, GpuFormat.R32_FLOAT);
        }
        List<String> extraSamplers = PipelineVariants.extraSamplers(program);
        for (String sampler : extraSamplers) {
            extra.withUniform(sampler, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        if (program.usesUniformBlock() || withQuads || !extraSamplers.isEmpty()) {
            layouts.add(extra.build());
        }
        // No face culling: a caster's back faces are what stop light from leaking under thin geometry.
        return PipelineVariants.compile(new PipelineVariants.Variant(original, shaders, layouts, states, DEPTH, false),
            source, "shadow for " + original.getLocation());
    }

    @Override
    public CompiledRenderPipeline get(RenderPipeline original) {
        return byOriginal.get(original);
    }

    @Override
    public boolean needsQuads(CompiledRenderPipeline pipeline) {
        return quads.contains(pipeline);
    }

    @Override
    public boolean needsUniforms(CompiledRenderPipeline pipeline) {
        return program.usesUniformBlock() && byOriginal.containsValue(pipeline);
    }

    @Override
    public GbufferProgram extraSamplerProgram(CompiledRenderPipeline pipeline) {
        return !PipelineVariants.extraSamplers(program).isEmpty() && byOriginal.containsValue(pipeline) ? program : null;
    }

    @Override
    public void close() {
        for (CompiledRenderPipeline compiled : byOriginal.values()) {
            if (!compiled.isClosed()) {
                compiled.close();
            }
        }
        byOriginal.clear();
        quads.clear();
    }
}
```

`containsValue` on six entries per pipeline bind is cheap; do not add a second set for it.

- [ ] **Step 3: `ShadowPass`**

```java
package dev.afterglow.mod;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.afterglow.core.FrameState;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import dev.afterglow.core.PackException;
import dev.afterglow.core.SamplerNames;
import dev.afterglow.core.ShadowSettings;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.joml.Vector4fc;

/**
 * Draws terrain from the light into the shadow map, once per frame, before the game's main pass opens.
 * shadowtex0 is the pass's depth with everything in it; shadowtex1 is a copy taken before translucent terrain.
 */
public final class ShadowPass implements AutoCloseable {
    /** The shadow pass whose render pass is open right now, or null. Pipelines bound meanwhile are its variants. */
    public static ShadowPass active;

    private static final int USAGE = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING
        | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
    /** Light that passed through nothing keeps its colour. */
    private static final Optional<Vector4fc> CLEAR_WHITE = Optional.of(new Vector4f(1f, 1f, 1f, 1f));
    private static final Supplier<String> LABEL = () -> "afterglow shadow";

    private final PassRunner runner;
    private final ShadowSettings settings;
    private final ShadowVariants variants;
    private final ProjectionMatrixBuffer projection = new ProjectionMatrixBuffer("afterglow shadow");
    private final GpuTexture depth;
    private final GpuTextureView depthView;
    private final GpuTexture depthOpaque;
    private final GpuTextureView depthOpaqueView;
    private final GpuTexture[] color = new GpuTexture[2];
    private final GpuTextureView[] colorView = new GpuTextureView[2];
    private final ObjectArrayList<RenderSection> casters = new ObjectArrayList<>();
    private final ObjectArrayList<RenderSection> saved = new ObjectArrayList<>();
    private final BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
    private final Matrix4f projectionScratch = new Matrix4f();
    /** True once the map has been drawn at least once: before that it holds nothing a pack may read. */
    private boolean drawn;

    ShadowPass(PassRunner runner, GpuDevice device, GbufferProgram program, ShadowSettings settings, int generation)
            throws PackException {
        this.runner = runner;
        this.settings = settings;
        int size = settings.resolution();
        depth = device.createTexture("afterglow shadowtex0", USAGE, GpuFormat.D32_FLOAT, size, size, 1, 1);
        depthView = device.createTextureView(depth);
        depthOpaque = device.createTexture("afterglow shadowtex1", USAGE, GpuFormat.R32_FLOAT, size, size, 1, 1);
        depthOpaqueView = device.createTextureView(depthOpaque);
        GpuFormat[] formats = {GpuFormat.valueOf(settings.color0Format().name()), GpuFormat.valueOf(settings.color1Format().name())};
        for (int i = 0; i < 2; i++) {
            color[i] = device.createTexture("afterglow shadowcolor" + i, USAGE, formats[i], size, size, 1, 1);
            colorView[i] = device.createTextureView(color[i]);
        }
        variants = new ShadowVariants(program, formats[0], formats[1], generation, device.getDeviceInfo().isZZeroToOne());
        try {
            variants.warm();
        } catch (PackException | RuntimeException e) {
            close();
            throw e;
        }
    }

    public VariantSource variants() {
        return variants;
    }

    public PassRunner runner() {
        return runner;
    }

    boolean drawn() {
        return drawn;
    }

    /** The texture behind a shadow sampler slot. */
    GpuTextureView view(int slot) {
        return switch (slot) {
            case SamplerNames.SHADOW_DEPTH0 -> depthView;
            case SamplerNames.SHADOW_DEPTH1 -> depthOpaqueView;
            case SamplerNames.SHADOW_COLOR0 -> colorView[0];
            default -> colorView[1];
        };
    }

    /**
     * Draws the map. The game's list of visible sections is lent our own for the length of one preparation call
     * and its projection replaced for the length of the pass; both are put back whatever happens.
     */
    void render(LevelRenderer level, CommandEncoder encoder, FrameState state) {
        collectCasters(level.viewArea());
        Matrix4f modelView = new Matrix4f(state.shadowModelView());
        ObjectArrayList<RenderSection> visible = level.visibleSections();
        saved.clear();
        saved.addAll(visible);
        ChunkSectionsToRender prepared;
        visible.clear();
        visible.addAll(casters);
        try {
            prepared = level.isChunkRenderingUsingMultiDrawIndirect()
                ? level.prepareChunkRendersIndirect(modelView, false) : level.prepareChunkRenders(modelView, false);
        } finally {
            visible.clear();
            visible.addAll(saved);
            saved.clear();
            casters.clear();
        }

        GpuTextureView atlas = Minecraft.getInstance().getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView();
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        RenderSystem.backupProjectionMatrix();
        // The pack's shadow program un-projects ftransform() with the shadow matrices: it must be given exactly those.
        RenderSystem.setProjectionMatrix(projection.getBuffer(projectionScratch.set(state.shadowProjection())),
            ProjectionType.ORTHOGRAPHIC);
        active = this;
        try {
            try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(LABEL)
                    .withColorAttachment(colorView[0], CLEAR_WHITE).withColorAttachment(colorView[1], CLEAR_WHITE)
                    .withDepthAttachment(depthView, OptionalDouble.of(1.0)).build())) {
                RenderSystem.bindDefaultUniforms(pass);
                prepared.renderGroup(ChunkSectionLayerGroup.OPAQUE, pass, sampler, atlas, false);
            }
            runner.copyShadowDepth(encoder, depthView, depthOpaqueView);
            try (RenderPass pass = encoder.createRenderPass(RenderPassDescriptor.builder(LABEL)
                    .withColorAttachment(colorView[0]).withColorAttachment(colorView[1])
                    .withDepthAttachment(depthView, OptionalDouble.empty()).build())) {
                RenderSystem.bindDefaultUniforms(pass);
                prepared.renderGroup(ChunkSectionLayerGroup.TRANSLUCENT, pass, sampler, atlas, false);
            }
            drawn = true;
        } finally {
            active = null;
            RenderSystem.restoreProjectionMatrix();
        }
    }

    /** Every section with something to draw within the pack's shadow distance of the camera, at any height. */
    private void collectCasters(ViewArea area) {
        casters.clear();
        SectionPos centre = area.getCameraSectionPos();
        int reach = (int) Math.ceil(settings.renderDistance() / 16f) + 1;
        for (int x = -reach; x <= reach; x++) {
            for (int z = -reach; z <= reach; z++) {
                for (int y = area.minSectionY(); y <= area.maxSectionY(); y++) {
                    scratch.set((centre.x() + x) << 4, y << 4, (centre.z() + z) << 4);
                    // Null outside the loaded area: a render distance shorter than the shadow distance is normal.
                    RenderSection section = area.getRenderSectionAt(scratch);
                    if (section != null && section.getSectionMesh().hasRenderableLayers()) {
                        casters.add(section);
                    }
                }
            }
        }
    }

    @Override
    public void close() {
        if (active == this) {
            active = null;
        }
        variants.close();
        for (AutoCloseable resource : new AutoCloseable[] {depthView, depth, depthOpaqueView, depthOpaque,
                colorView[0], color[0], colorView[1], color[1], projection}) {
            if (resource != null) {
                try {
                    resource.close();
                } catch (Exception e) {
                    AfterglowMod.LOGGER.error("Error releasing a shadow resource", e);
                }
            }
        }
    }
}
```

`variants` is assigned before `warm()` so that `close()` in the constructor's catch can release it; because the fields are `final`, restructure the constructor so every `final` field is assigned before the `try`.

- [ ] **Step 4: `PassRunner`: own the shadow pass, feed it, and bind its textures**

1. Fields:

```java
    private ShadowPass shadowPass;
    private GpuTexture white;
    private GpuTextureView whiteView;
    private static final Vector4f ONE = new Vector4f(1f, 1f, 1f, 1f);
```

2. In `init()`, after `black` is created: create `white` the same way (`"afterglow white"`, cleared with `ONE`). After `uploadPackTextures()`:

```java
        if (pack.shadowProgram() != null) {
            try {
                shadowPass = new ShadowPass(this, device, pack.shadowProgram(), pack.shadow(), generation);
            } catch (PackException | RuntimeException e) {
                // The pack still runs; what it reads from the shadow map is "fully lit".
                AfterglowMod.LOGGER.warn("Pack runs without its shadow pass: {}", e.getMessage());
                shadowFailure = e.getMessage();
            }
        }
```

with `private String shadowFailure;` and `String shadowFailure() { return shadowFailure; }`.

3. `readInputs`: replace the `null` added in Task 3 with `pack.shadow()`.

4. Methods:

```java
    public boolean hasShadows() {
        return shadowPass != null;
    }

    /** Called just before the game opens its main pass. */
    void renderShadows(net.minecraft.client.renderer.LevelRenderer level, CommandEncoder encoder) {
        if (shadowPass != null && currentState != null) {
            shadowPass.render(level, encoder, currentState);
        }
    }

    /** Copies a depth texture as it is into a colour texture a later pass can sample while the first is attached. */
    void copyShadowDepth(CommandEncoder encoder, GpuTextureView from, GpuTextureView to) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
            data.putFloat(0, 1f).putFloat(4, 0f).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        drawPass(encoder, "afterglow shadow depth", depthPipeline, List.of(to), pass -> {
            pass.setUniform("InSampler", from, nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });
    }

    /** What a shadow sampler reads: the map, or "nothing in the way" when there is no map to read. */
    private GpuTextureView shadowView(int slot) {
        if (shadowPass != null && shadowPass.drawn()) {
            return shadowPass.view(slot);
        }
        return slot == SamplerNames.SHADOW_DEPTH0 || slot == SamplerNames.SHADOW_DEPTH1 ? whiteView : blackView;
    }
```

5. In `bindSamplers`, resolve with the program's sampler list and add the shadow case before the final `else`:

```java
            int buffer = SamplerNames.resolve(sampler, program.samplers());
            ...
            } else if (SamplerNames.isShadow(buffer)) {
                // Depth is compared texel by texel in the shader; colour is filtered.
                boolean isDepth = buffer == SamplerNames.SHADOW_DEPTH0 || buffer == SamplerNames.SHADOW_DEPTH1;
                pass.setUniform(sampler, shadowView(buffer), isDepth ? nearest : linear);
            } else {
```

The same in `bindGbufferSamplers` (use `program.samplers()` for the two-argument `resolve`), with one more condition: while the shadow pass itself is open its own textures are attached, and core has already refused a shadow program that samples them, so no extra check is needed there.

6. In `create(...)`, the "samples X, which Afterglow does not provide" loop must skip shadow slots: add `&& !SamplerNames.isShadow(slot)` is not needed because shadow slots are neither `UNSUPPORTED` nor `NOISE`; confirm by reading the condition.

7. In `close()`: `if (shadowPass != null) { shadowPass.close(); shadowPass = null; }` before `variants.close()`, and `closeQuietly(whiteView); closeQuietly(white);`.

- [ ] **Step 5: `PackManager`: run it, and report it**

```java
    private boolean shadowHookWarned;

    /** Called from the hook that opens the game's main pass, before that pass exists. Never throws. */
    public void beforeMainPass(net.minecraft.client.renderer.LevelRenderer level,
                               com.mojang.renderpearl.api.commands.CommandEncoder encoder) {
        if (runner == null || !config.enabled || !runner.buffersReady() || !runner.hasShadows()) {
            return;
        }
        try {
            runner.renderShadows(level, encoder);
        } catch (RuntimeException e) {
            failDuringFrame("stopped while drawing its shadow pass", e);
        }
    }
```

In `afterLevel`, next to the existing redirect warning:

```java
        if (runner != null && runner.hasShadows() && !redirectSeen && !shadowHookWarned) {
            shadowHookWarned = true;
            AfterglowMod.LOGGER.warn("The main pass hook did not run; the pack runs without its shadow pass and reads the shadow map as fully lit");
        }
```

In `reload()`, after the `gbufferError` message, so the player hears about a skipped shadow pass:

```java
            String shadowProblem = compiled.shadowError() != null ? compiled.shadowError() : runner.shadowFailure();
            if (shadowProblem != null) {
                AfterglowMod.LOGGER.warn("Pack {} runs without its shadow pass: {}", config.pack, shadowProblem);
                pendingMessage = "loaded " + config.pack + " without its shadow pass: " + shadowProblem + " (see the log)";
            }
```

Block IDs: `BlockIds.install(activeTable)` already follows `compiled.blockProperties()`, which Task 6 made cover the shadow program.

- [ ] **Step 6: The mixins**

`LevelRendererMixin.afterglow$openMainPass`, first line:

```java
        AfterglowMod.packs().beforeMainPass((LevelRenderer) (Object) this, encoder);
```

`RenderSystemMixin.afterglow$variant` becomes:

```java
        ShadowPass shadow = ShadowPass.active;
        VariantSource source = shadow != null ? shadow.variants() : GbufferPass.active != null ? GbufferPass.active.variants() : null;
        if (source == null) {
            return;
        }
        CompiledRenderPipeline variant = source.get(pipeline);
        if (variant != null) {
            cir.setReturnValue(variant);
        }
```

and update its comment: "Inside the shadow pass or the gbuffer pass every pipeline is swapped for its variant. Outside them this is two null checks."

`FrontendRenderPassMixin.afterglow$bindPackUniforms`: choose the source and runner the same way:

```java
        ShadowPass shadow = ShadowPass.active;
        PassRunner runner = shadow != null ? shadow.runner() : GbufferPass.active;
        VariantSource source = shadow != null ? shadow.variants() : runner != null ? runner.variants() : null;
        afterglow$needsQuads = source != null && source.needsQuads(pipeline);
        if (source != null && source.needsUniforms(pipeline)) {
            ...setUniform(UniformLayout.BLOCK_NAME, runner.uniformBuffer())...
        }
        GbufferProgram textured = source == null ? null : source.extraSamplerProgram(pipeline);
```

keeping the two existing `try`/`catch` blocks and their messages.

- [ ] **Step 7: Build and run the core tests**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL, all core tests pass.

- [ ] **Step 8: The test pack on Vulkan**

```bash
cp -r testpacks/afterglow-shadow-test run/shaderpacks/
bash .superpowers/sdd/shot.sh s7-shadow-vk vulkan afterglow-shadow-test "Loaded pack|failed" 12 "-Dafterglow.screenshotCompare=true"
```

Read `run/screenshots/afterglow-auto-s7-shadow-vk.png` and `...-s7-shadow-vk-off.png`.
Expected: `loaded afterglow-shadow-test` in the log with zero errors. In the picture with the pack on: shadows fall on the ground on the side of trees and hills away from the sun and are attached to the things that cast them (a shadow that starts at the foot of its tree); faces turned away from the light are dark or striped (the test pack applies no normal bias, so acne on such faces is expected and not a defect); ground under water or glass is tinted, not black; the bottom-left corner shows the world from the light as a grey height map. The picture with the pack off has no shadows.

If shadows are detached, mirrored or everywhere/nowhere, this is the convention work the spec expected. Debug it systematically (superpowers:systematic-debugging), one hypothesis at a time, in this order: (a) the corner map is upside down relative to where shadows fall: negate `gl_Position.y` in `VertexLayout.SHADOW_CLIP` under a second define the mod sets per backend, with a core test that the define compiles; (b) everything is in shadow or nothing is: the stored depth is not `z * 0.5 + 0.5`; compare the corner map's greys with the expected near-dark, far-light ramp; (c) shadows swim as the camera turns: the model-view passed to `prepareChunkRenders` is not the one in the uniforms.

- [ ] **Step 9: The test pack on OpenGL**

Run: `bash .superpowers/sdd/shot.sh s7-shadow-gl opengl afterglow-shadow-test "Loaded pack|failed" 12`
Expected: the same picture as Step 8.

- [ ] **Step 10: A render distance shorter than the shadow distance**

Set `renderDistance:2` in `run/options.txt` (note the old value), run Step 8's command with name `s7-shadow-near`, then restore the old value.
Expected: no errors; shadows near the player; nothing drawn from sections that are not loaded.

- [ ] **Step 11: The earlier test packs still work**

Run, reading each picture: `shot.sh s7-reg-test vulkan afterglow-test`, `s7-reg-gbuffers vulkan afterglow-gbuffers-test`, `s7-reg-terrain vulkan afterglow-terrain-test`, `s7-reg-deferred vulkan afterglow-deferred-test`, `s7-reg-textures vulkan afterglow-gbuffer-textures-test`, `s7-reg-frontend vulkan afterglow-frontend-test`, `s7-reg-terrain-gl opengl afterglow-terrain-test` (each as `bash .superpowers/sdd/shot.sh NAME BACKEND PACK`).
Expected: each loads with zero errors and shows its panels or patterns as the README and earlier specs describe. `afterglow-broken` still fails with its message and the game keeps running.

- [ ] **Step 12: Commit**

```bash
git add src testpacks core
git commit -m "Draw terrain into the pack's shadow map and bind it for every stage"
```

The commit message body records the probe's answers from Task 1 and any convention fix made in Step 8.

---

### Task 8: Complementary at its defaults, the README, and what it costs

**Files:**
- Modify: `README.md`

**Interfaces:**
- Consumes: everything above.
- Produces: the record the spec's "Done means" asks for.

- [ ] **Step 1: Complementary with no overrides, on Vulkan**

Run: `bash .superpowers/sdd/shot.sh s7-comp vulkan ComplementaryReimagined_r5.9.3.zip "Loaded pack|failed" 20 "-Dafterglow.screenshotCompare=true -Dafterglow.frameTimes=true"`
Read both pictures and the log (`.superpowers/sdd/spike/s7-comp.log`: the `Read pack` line for load time, the `Compiled N pipeline variants` lines, any `without its shadow pass` line, the frame time line).
Expected: it loads with its shadow program and no `SHADOW_QUALITY` override; terrain shadows are on screen. If it loads "without its shadow pass" or a program fails, find out why: a defect of this slice is fixed with a failing core test first (back in the task that owns the code); something that needs a feature outside this slice (an image uniform, `at_midBlock`, a custom uniform) is written down for the README and the slice still counts as done.

- [ ] **Step 2: A second view, tilted up, and one at a different time of day**

Run Step 1's command with name `s7-comp-up` and `-Dafterglow.screenshotPitch=-40` added.
Expected: light shafts or their absence, and the sky, described honestly.

- [ ] **Step 3: Complementary with shadows off still runs as after slice 6**

Run: `EXTRA='"options": {"SHADOW_QUALITY": "-1"}' bash .superpowers/sdd/shot.sh s7-comp-off vulkan ComplementaryReimagined_r5.9.3.zip "Loaded pack|failed" 20 "-Dafterglow.frameTimes=true"`
Expected: loads with no errors and no shadow pass (`program.world0/shadow.enabled=false` took effect: no shadow variants compiled); the picture matches the slice 6 description in the README. Its frame time is the "without the shadow pass" number.

- [ ] **Step 4: Complementary on OpenGL**

Run: `bash .superpowers/sdd/shot.sh s7-comp-gl opengl ComplementaryReimagined_r5.9.3.zip "Loaded pack|failed" 20`
Expected: the same result as Step 1, or the differences recorded.

- [ ] **Step 5: Rewrite the README's Complementary entry and add the new options**

In "Trying real packs": the "How to run it" line no longer needs the `SHADOW_QUALITY` override; "Result" names the shadow program among what runs; "What is on screen" is rewritten from the Step 1 and 2 pictures; "Load time" and "Frame time" use the Step 1 numbers, with the Step 3 frame time as the cost comparison ("N ms with the shadow pass, M ms with `SHADOW_QUALITY=-1`"); the "No shadows" bullet becomes what still differs (entities, the player and block entities cast none; `shadowcomp` and coloured lighting do not run; whatever Step 1 found); the shadow matrices leave the list of zero uniforms and the count is corrected from the load log; "A shadow pass" leaves the list of what the pack relies on. In "Build", add one line: "`testpacks/afterglow-shadow-test` exercises the shadow pass: shadows on terrain, tinted under water and glass, with the shadow map shown in a corner." While there, merge the two adjacent bullets that repeat the list of unloaded programs (a slice 6 review minor).

Say only what the pictures and logs show. Where nobody has looked at it in motion, say so.

- [ ] **Step 6: Leave the dev config ready for the user**

`run/config/afterglow.json`: Complementary, enabled, no options. `run/options.txt`: Vulkan, the render distance it had. Close the game.

- [ ] **Step 7: Full test run and commit**

Run: `./gradlew build`
Expected: BUILD SUCCESSFUL, all core tests pass (state the count).

```bash
git add README.md
git commit -m "Record the slice 7 pack trial and update the README"
```

- [ ] **Step 8: Hand over**

Report to the user: what is on screen, the numbers, anything recorded as remaining, and the checks only they can do (walk around with Complementary and watch shadows at the screen edge and while turning; F10 twice and F9 once with the pack active). Then follow the execution method's end-of-branch step (one fresh reviewer on the whole branch).
