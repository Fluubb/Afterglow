# Afterglow Slice 10 (Particles, Weather and Translucent Entities Through the Pack's Programs) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Draw particles, rain and snow, and translucent entities with the pack's programs, and find out whether block entities can be given the pack's block program, so that Complementary Reimagined draws its own particles and rain.

**Architecture:** No new pass and no new stage. `core` gains four draw kinds, one vertex layout (the game's particle format) and four loadable programs with their fallbacks; the slice 9 rule that a stand-in program which cannot draw a kind is simply not used for it is extended to the new kinds. `mod` maps the particle, weather and translucent entity pipelines to those kinds in the stage the game draws them in. Block entities are decided by a probe.

**Tech Stack:** Java 25 bytecode built with JDK 26, Fabric mixins, Minecraft 26.3 (`renderpearl` graphics API), shaderc (tests), JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-11-afterglow-slice10-particles-weather-design.md`

## Global Constraints

- Build and test with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"` in every shell.
- Work on branch `slice10-particles-weather`, in this checkout. Never commit anything under `run/`.
- Write files that contain backslashes with the Write/Edit tools, never through a shell heredoc.
- Commit messages end with the two attribution lines used in the repo's history.
- Every new mixin injector has `require = 0`.
- A failing pack never crashes the game, and a pack that loaded before this slice still loads.
- A stand-in program (a shared program, or `gbuffers_entities` for translucent entities, or `gbuffers_particles` for translucent particles) that cannot be compiled for a new kind is not used for it: a warning, and the game draws that kind. A program written for exactly that kind that does not compile follows the gbuffer rule.
- The game's particle shader discards texels with alpha below 0.1 itself, and multiplies by the colour modulator (`core/particle.fsh`, read from the jar). A pack program drawing particles or weather therefore gets an alpha test of 0.1 unless the pack has an `alphaTest.<program>` line, and reads `gl_Color` as the vertex colour times the colour modulator.
- The hand stage and the translucent stage map an entity-format pipeline only when it is a plain one: it uses the shaders of `ENTITY_SOLID` or `ITEM_CUTOUT` and none of the shader defines Task 1 finds on the special pipelines. This is how the spec's Scope 4 ("every pipeline with the entity vertex format") and its list of pipelines left to the game are read together. The opaque stage's list of entity pipelines is not changed by this slice.
- Out of scope: `entityId`; programs for glint, beacon beams, lightning, lines, the damaged-block overlay, glowing entities, spider eyes and `gbuffers_clouds`; the End's sky; entity shadows; a floating-point main target; colour buffers above 7; performance work (measured and reported only); the other deferred minors of slices 8 and 9.
- Game API facts relied on (read with `javap` and from the jar, not yet run): `LevelRenderer.executeSolid` and `executeClassicTransparency` draw everything this slice touches; `RenderPipelines.OPAQUE_PARTICLE`, `TRANSLUCENT_PARTICLE`, `WEATHER` use `DefaultVertexFormat.PARTICLE` (Position, UV0, Color, UV2 at locations 0 to 3) with `Sampler0` and `Sampler2`; `RenderPipeline.getShaders()`, `getShaderDefines()`, `getVertexFormatBindings()`, `getColorTargetStates()`. Where a name differs, find the real one with `javap -p -cp ~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/26.3/minecraft-merged-deobf-26.3.jar <class>`.
- In-game checks use the git-ignored helpers `.superpowers/sdd/shot.sh NAME BACKEND PACK [WAIT] [SECONDS] [JVM_OPTS]` and `run4.sh`; test packs are copied from `testpacks/` into `run/shaderpacks/` first. Look at every picture before trusting the view. The helpers kill the game, but the game autosaves: a command that changes the world (weather, a summoned entity) may reach the user's save. Use commands whose effect ends by itself, and write any that might persist into the ledger.
- Keep the ledger `.superpowers/sdd/slice10-report.md` as slices 7 to 9 did: probe answers, rulings with their cost if wrong, evidence, deferred minors.

## Review Focus

1. A pack that loaded before this slice, whose `gbuffers_textured` or `gbuffers_entities` cannot be compiled for a new kind (it samples `depthtex0`, or a buffer the translucent stage now writes): it must still load, with a warning. Unit tests in Task 2; the ten older test packs and Complementary in Tasks 2 and 5.
2. A particle texture with clear texels: the pack program must not paint the whole quad. Unit test of the default alpha test in Task 2; the test pack's picture in Task 3.
3. A pack with particle programs and no water and no terrain program: the translucent stage has targets and the opaque stage none, and the main pass must still open, draw and clear the mark buffers each frame. The test pack of Task 3 is exactly that.
4. Switching the pack off while the game runs (the comparison screenshot): particles and rain go back to the game's shader in the same session. In-game check in Tasks 3 and 5.
5. The game's other transparency route (improved transparency, `executeOit`): the new kinds are not mapped there, so the game draws them, and nothing may crash or be drawn twice. In-game check in Task 3, switched on the way slice 9's ledger records for its own Review Focus 3.

---

### Task 1: Probe: what is bound where, and block entities (throwaway)

**Files (probe only, never merged):** `src/main/java/dev/afterglow/mod/mixin/RenderSystemMixin.java`, a scratch class `Probe.java`

**Interfaces:**
- Produces: answers 1 to 6 in the ledger. Task 2 depends on answer 1 (the stage of `PARTICLE`); Task 3 on answers 1 to 4; Task 4 on answer 6.

- [ ] **Step 1:** `git checkout -b spike/slice10-probe slice10-particles-weather`

- [ ] **Step 2: Log what is bound.** In `RenderSystemMixin.afterglow$variant`, at the top, when `-Dafterglow.probe=true`, log once per (stage, pipeline) for the open stage `GbufferPass` reports (and `"none"` outside a stage): `pipeline.getLocation()`, `getShaders()`, `getShaderDefines()`, `getVertexFormatBindings()`, `getBindGroupLayouts()`, `getColorTargetStates()` and `getDepthStencilState()`. Log once whether `LevelRenderer.executeOit` is ever entered (`@Inject` at its head, `require = 0`).

- [ ] **Step 3: Log every entity-format pipeline.** At startup with the probe on, for every static `RenderPipeline` field of `RenderPipelines` whose vertex format bindings equal `ENTITY_SOLID`'s, log its field name, shaders, defines and whether its colour target blends.

- [ ] **Step 4: Run and read**, with no pack (`ENABLED=false`), on Vulkan then OpenGL, in rain with a particle source and the player seen from behind:

```bash
export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"
ENABLED=false bash .superpowers/sdd/shot.sh s10-probe-vk vulkan afterglow-test "" 14 "-Dafterglow.probe=true -Dafterglow.screenshotCamera=back -Dafterglow.screenshotCommand='weather rain 60s'"
ENABLED=false bash .superpowers/sdd/shot.sh s10-probe-gl opengl afterglow-test "" 14 "-Dafterglow.probe=true -Dafterglow.screenshotCamera=back -Dafterglow.screenshotCommand='weather rain 60s'"
```

Write into the ledger:
1. Which stage `OPAQUE_PARTICLE`, `TRANSLUCENT_PARTICLE` and `WEATHER` are each bound in. Expected for weather: translucent. Unknown for the two particle pipelines.
2. The particle pipelines' vertex format and samplers as the game reports them. Expected: Position, UV0, Color, UV2; `Sampler0` and `Sampler2`.
3. Which entity-format pipelines are bound in the translucent stage, and which in the opaque stage that `VanillaMapping` does not map (armour is a likely one; it is reported to the user, not mapped).
4. From Step 3: the list of entity-format pipelines, and for each whether it is plain (the shaders of `ENTITY_SOLID` or `ITEM_CUTOUT`) and which defines the others carry that the plain ones do not. Those defines are the "special defines" of Task 3.
5. Whether `executeOit` was entered at the dev instance's settings.
6. Block entities. Read `LevelRenderer.submitBlockEntities`, `BlockEntityRenderDispatcher`, `SubmitNodeCollector` and the feature dispatcher's prepare step with `javap -p -c`, and answer: is there one place where a block entity's submissions begin and end; do its submitted nodes keep anything (an object, an order number) that is still there when the batch that contains them is drawn; and are block entities and entities ever in one draw call.

- [ ] **Step 5: Decide.**
  - Answer 5 yes: stop and report to the user before Task 2 (the spec says so).
  - Answer 1: `PARTICLE` gets the stage `OPAQUE_PARTICLE` is bound in. If one particle pipeline is bound in both stages, stop and rule: one kind per stage, named in the ledger, before Task 2.
  - Answer 6: block entities are "cheap" when a mark can reach the draw with at most two injectors (`require = 0`), no change to vertex data, and no draw call mixing the two. Anything else is "not cheap". Write the verdict and its reason into the ledger.

- [ ] **Step 6:** Commit on the spike branch (`Spike: log the main pass's pipelines (slice 10 probe)`), `git checkout slice10-particles-weather`. Write the answers into `.superpowers/sdd/slice10-report.md`.

---

### Task 2: Core: four kinds, the particle layout, selection and the fallback rule

**Files:**
- Create: `core/src/test/java/dev/afterglow/core/ParticleStageTest.java`
- Create: `testpacks/afterglow-particles-test/shaders/` (seven files, below)
- Modify: `core/src/main/java/dev/afterglow/core/DrawKind.java`, `ProgramSelector.java`, `VertexLayout.java`, `PackCompiler.java:432-545`
- Modify (tests that pin the old truth): `GbufferCompileTest.java`, `PackLoadingTest.java`, `SkyHandStageTest.java`

**Interfaces:**
- Consumes: Task 1 answer 1.
- Produces: `DrawKind.PARTICLE`, `TRANSLUCENT_PARTICLE`, `WEATHER`, `TRANSLUCENT_ENTITY`; `DrawKind.particleFormat()`, `DrawKind.standInMayFail()`; `ProgramSelector.GBUFFER_NAMES` with `gbuffers_particles`, `gbuffers_particles_translucent`, `gbuffers_weather`, `gbuffers_entities_translucent`.

- [ ] **Step 1: The test pack.** Every vertex stage is this file, saved as `gbuffers_particles.vsh`, `gbuffers_weather.vsh` and `gbuffers_entities_translucent.vsh`:

```glsl
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 glcolor;
void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    lmcoord = (gl_TextureMatrix[1] * gl_MultiTexCoord1).xy;
    glcolor = gl_Color;
}
```

`gbuffers_particles.fsh` (a dim magenta, mark in buffer 4):

```glsl
uniform sampler2D tex;
uniform sampler2D lightmap;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 glcolor;
/* DRAWBUFFERS:04 */
void main() {
    vec4 c = texture2D(tex, texcoord) * glcolor * texture2D(lightmap, lmcoord);
    gl_FragData[0] = vec4(0.5, 0.0, 0.5, c.a);
    gl_FragData[1] = vec4(1.0);
}
```

`gbuffers_weather.fsh`: the same with `/* DRAWBUFFERS:05 */` and `vec4(0.5, 0.5, 0.0, c.a)`. `gbuffers_entities_translucent.fsh`: the same with `/* DRAWBUFFERS:06 */` and `vec4(0.0, 0.5, 0.5, c.a)`. None of them discards: the alpha test is the layout's.

`final.fsh` (a marked pixel becomes the pure colour, so the pixels can be counted):

```glsl
uniform sampler2D colortex0;
uniform sampler2D colortex4;
uniform sampler2D colortex5;
uniform sampler2D colortex6;
varying vec2 texcoord;
void main() {
    vec3 c = texture2D(colortex0, texcoord).rgb;
    if (texture2D(colortex4, texcoord).r > 0.5) c = vec3(1.0, 0.0, 1.0);
    if (texture2D(colortex5, texcoord).r > 0.5) c = vec3(1.0, 1.0, 0.0);
    if (texture2D(colortex6, texcoord).r > 0.5) c = vec3(0.0, 1.0, 1.0);
    gl_FragColor = vec4(c, 1.0);
}
```

- [ ] **Step 2: Write the failing test** `ParticleStageTest.java`. Where a line says "answer 1", use the stage Task 1 found for opaque particles; the values written here are for the translucent stage, and the alternative is given beside them.

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.GbufferProgram;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ParticleStageTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-particles-test");
    static final String FINAL =
        "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n";

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static void program(Path root, String name, String fragment) throws Exception {
        Files.createDirectories(root.resolve("shaders"));
        Files.writeString(root.resolve("shaders/" + name + ".vsh"), SkyHandStageTest.VERTEX);
        Files.writeString(root.resolve("shaders/" + name + ".fsh"), fragment);
    }

    static CompiledPack compile(Path root) throws Exception {
        try (PackFiles files = PackFiles.open(root)) {
            return PackCompiler.compile(ShaderPackLoader.load("p", files), validator, VanillaStandIns.INCLUDES);
        }
    }

    static Optional<GbufferProgram> of(CompiledPack pack, DrawKind kind) {
        return pack.gbufferPrograms().stream().filter(p -> p.kind() == kind).findFirst();
    }

    @Test
    void selection() {
        Set<String> all = Set.copyOf(ProgramSelector.GBUFFER_NAMES);
        assertEquals(Optional.of("gbuffers_particles"), ProgramSelector.select(DrawKind.PARTICLE, all));
        assertEquals(Optional.of("gbuffers_particles_translucent"), ProgramSelector.select(DrawKind.TRANSLUCENT_PARTICLE, all));
        assertEquals(Optional.of("gbuffers_weather"), ProgramSelector.select(DrawKind.WEATHER, all));
        assertEquals(Optional.of("gbuffers_entities_translucent"), ProgramSelector.select(DrawKind.TRANSLUCENT_ENTITY, all));
        // A program for the opaque form stands in for the translucent one before any shared program does.
        Set<String> opaqueForms = Set.of("gbuffers_particles", "gbuffers_entities", "gbuffers_textured_lit");
        assertEquals(Optional.of("gbuffers_particles"), ProgramSelector.select(DrawKind.TRANSLUCENT_PARTICLE, opaqueForms));
        assertEquals(Optional.of("gbuffers_entities"), ProgramSelector.select(DrawKind.TRANSLUCENT_ENTITY, opaqueForms));
        assertEquals(Optional.of("gbuffers_textured_lit"), ProgramSelector.select(DrawKind.WEATHER, opaqueForms));
        Set<String> shared = Set.of("gbuffers_textured", "gbuffers_basic", "gbuffers_terrain");
        for (DrawKind kind : List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER, DrawKind.TRANSLUCENT_ENTITY)) {
            assertEquals(Optional.of("gbuffers_textured"), ProgramSelector.select(kind, shared), kind.name());
            assertEquals(Optional.empty(), ProgramSelector.select(kind, Set.of("gbuffers_terrain", "gbuffers_water")), kind.name());
        }
    }

    @Test
    void kindsAndStages() {
        assertEquals(PassStage.TRANSLUCENT, DrawKind.PARTICLE.stage()); // answer 1; OPAQUE if the probe says so
        assertEquals(PassStage.TRANSLUCENT, DrawKind.TRANSLUCENT_PARTICLE.stage());
        assertEquals(PassStage.TRANSLUCENT, DrawKind.WEATHER.stage());
        assertEquals(PassStage.TRANSLUCENT, DrawKind.TRANSLUCENT_ENTITY.stage());
        assertTrue(DrawKind.PARTICLE.particleFormat() && DrawKind.TRANSLUCENT_PARTICLE.particleFormat()
            && DrawKind.WEATHER.particleFormat());
        assertFalse(DrawKind.TRANSLUCENT_ENTITY.particleFormat() || DrawKind.HAND.particleFormat());
        assertFalse(DrawKind.TRANSLUCENT_ENTITY.isTerrain() || DrawKind.WEATHER.isTerrain() || DrawKind.WEATHER.isSky());
        // The three kinds a pack could always have a program for keep the strict rule.
        assertFalse(DrawKind.TERRAIN.standInMayFail() || DrawKind.ENTITY.standInMayFail()
            || DrawKind.TRANSLUCENT_TERRAIN.standInMayFail());
        assertTrue(DrawKind.WEATHER.standInMayFail() && DrawKind.HAND.standInMayFail() && DrawKind.SKY_BASIC.standInMayFail());
    }

    @Test
    void theTestPackCompilesInTheTranslucentStageWithNothingElse() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0, 4, 5, 6}, pack.translucentTargets()); // answer 1; {0, 5, 6} and gbufferTargets {0, 4} if OPAQUE
        assertArrayEquals(new int[0], pack.gbufferTargets());
        assertArrayEquals(new int[0], pack.skyTargets());
        assertArrayEquals(new int[0], pack.handTargets());
        assertEquals(List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER, DrawKind.TRANSLUCENT_ENTITY),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        assertEquals("gbuffers_particles", of(pack, DrawKind.TRANSLUCENT_PARTICLE).orElseThrow().programName());
        assertArrayEquals(new int[] {0, 5}, of(pack, DrawKind.WEATHER).orElseThrow().drawBuffers());
        assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
    }

    @Test
    void theParticleLayoutReadsTextureColourAndLightmap() throws Exception {
        CompiledPack pack = compile(PACK);
        for (DrawKind kind : List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER)) {
            String vertex = of(pack, kind).orElseThrow().vertexSource();
            assertTrue(vertex.contains("layout(location = 1) in vec2 UV0;"), kind.name());
            assertTrue(vertex.contains("layout(location = 2) in vec4 Color;"), kind.name());
            assertTrue(vertex.contains("layout(location = 3) in ivec2 UV2;"), kind.name());
            assertTrue(vertex.contains("#define afterglow_Color (Color * ColorModulator)"), kind.name());
            assertFalse(vertex.contains("in vec3 Normal;") || vertex.contains("in ivec2 UV1;"), kind.name());
            assertTrue(of(pack, kind).orElseThrow().samplers().containsAll(List.of("Sampler0", "Sampler2")), kind.name());
        }
        String entity = of(pack, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().vertexSource();
        assertTrue(entity.contains("layout(location = 5) in vec3 Normal;"));
    }

    @Test
    void particlesAndWeatherDropNearlyClearTexelsUnlessThePackSaysOtherwise(@TempDir Path tmp) throws Exception {
        CompiledPack pack = compile(PACK);
        for (DrawKind kind : List.of(DrawKind.PARTICLE, DrawKind.TRANSLUCENT_PARTICLE, DrawKind.WEATHER)) {
            assertTrue(of(pack, kind).orElseThrow().fragmentSource().contains("#define AFTERGLOW_ALPHA_TEST 0.1\n"), kind.name());
        }
        assertFalse(of(pack, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().fragmentSource().contains("AFTERGLOW_ALPHA_TEST 0.1"));

        program(tmp, "gbuffers_particles", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0"));
        Files.writeString(tmp.resolve("shaders/shaders.properties"), "alphaTest.gbuffers_particles=off\nblend.gbuffers_weather=off\n");
        CompiledPack own = compile(tmp);
        String particles = of(own, DrawKind.PARTICLE).orElseThrow().fragmentSource();
        assertTrue(particles.contains("#define AFTERGLOW_NO_ALPHA_TEST") && !particles.contains("AFTERGLOW_ALPHA_TEST 0.1"));
        assertTrue(of(own, DrawKind.WEATHER).orElseThrow().blends().get(0).off());
        assertSame(PackCompiler.KEEP_BLEND, of(own, DrawKind.PARTICLE).orElseThrow().blends().get(0));
    }

    @Test
    void aTranslucentStageProgramMayReadCapturedDepthAndNotWhatItWrites(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0", "depthtex1", "colortex4"));
        assertNull(compile(tmp).gbufferError());
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("04", "colortex4"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), FINAL);
        CompiledPack pack = compile(tmp);
        assertNotNull(pack.gbufferError());
        assertTrue(pack.gbufferError().contains("colour buffer 4"), pack.gbufferError());
    }

    @Test
    void aSharedProgramThatCannotDrawTheNewKindsLeavesThemToTheGame(@TempDir Path tmp) throws Exception {
        // Before these kinds existed this pack loaded: gbuffers_textured was used for nothing.
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_skybasic", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_skytextured", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_entities_translucent", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_textured", GbufferSamplersTest.fragment("03", "depthtex0"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(of(pack, DrawKind.PARTICLE).isEmpty() && of(pack, DrawKind.TRANSLUCENT_PARTICLE).isEmpty()
            && of(pack, DrawKind.WEATHER).isEmpty());
        assertTrue(of(pack, DrawKind.TRANSLUCENT_ENTITY).isPresent());
        assertArrayEquals(new int[] {0}, pack.translucentTargets(), "a kind left to the game adds no attachment");
        for (String what : List.of("particles", "translucent particles", "rain and snow")) {
            assertTrue(pack.warnings().stream().anyMatch(w -> w.startsWith("gbuffers_textured is not used for " + what + ": ")),
                what + " in " + pack.warnings());
        }
    }

    @Test
    void theEntityProgramStandsInForTranslucentEntitiesAndMayFailThere(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("02"));
        CompiledPack pack = compile(tmp);
        assertEquals("gbuffers_entities", of(pack, DrawKind.TRANSLUCENT_ENTITY).orElseThrow().programName());
        assertArrayEquals(new int[] {0, 2}, pack.translucentTargets());

        // With a water program that writes buffer 2, an entity program that reads it works in the opaque stage only.
        program(tmp, "gbuffers_water", GbufferSamplersTest.fragment("02"));
        program(tmp, "gbuffers_entities", GbufferSamplersTest.fragment("0", "colortex2"));
        CompiledPack split = compile(tmp);
        assertNull(split.gbufferError());
        assertTrue(of(split, DrawKind.ENTITY).isPresent() && of(split, DrawKind.TRANSLUCENT_ENTITY).isEmpty());
        assertTrue(split.warnings().stream().anyMatch(w -> w.startsWith("gbuffers_entities is not used for translucent entities: ")),
            split.warnings().toString());
    }

    @Test
    void aProgramWrittenForOneNewKindThatDoesNotCompileFollowsTheGbufferRule(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("0"));
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0", "depthtex0"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), FINAL);
        CompiledPack pack = compile(tmp);
        assertNotNull(pack.gbufferError());
        assertTrue(pack.gbufferPrograms().isEmpty());
    }

    @Test
    void theBudgetCountsTheNewPrograms(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_weather", GbufferSamplersTest.fragment("0", "colortex1", "colortex2", "colortex3", "colortex4"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), FINAL);
        Optional<String> over = SamplerBudget.firstOver(compile(tmp), 3);
        assertTrue(over.isPresent() && over.get().startsWith("gbuffers_weather samples 4 textures"), over.toString());
    }
}
```

Before running: check `GbufferSamplersTest.fragment`'s generated program against the particle layout (it samples nothing from the game, so `Sampler0`/`Sampler2` are absent there; that is why `theParticleLayout...` uses the test pack). The two `shaders.properties` lines use the `off` form; check it against `GeometryStatesTest` and use the spelling that test uses. In `theBudgetCountsTheNewPrograms`, read `SamplerBudgetTest` and `SkyHandStageTest.theBudgetCountsTheNewPrograms` for how the count is made and set the limit and the expected number accordingly; ledger the numbers used.

- [ ] **Step 3: Run it to see it fail.**

Run: `bash .superpowers/sdd/coretest.sh '*ParticleStageTest*'` (or `./gradlew :core:test --tests '*ParticleStageTest*' --console=plain`)
Expected: does not compile: `DrawKind.PARTICLE` and `particleFormat()` are not defined.

- [ ] **Step 4: `DrawKind`.** Add after `HAND` (replace `PassStage.TRANSLUCENT` in the first line by answer 1's stage), and the two methods:

```java
    HAND(PassStage.HAND, "the hand"),
    PARTICLE(PassStage.TRANSLUCENT, "particles"),
    TRANSLUCENT_PARTICLE(PassStage.TRANSLUCENT, "translucent particles"),
    WEATHER(PassStage.TRANSLUCENT, "rain and snow"),
    TRANSLUCENT_ENTITY(PassStage.TRANSLUCENT, "translucent entities");
```

```java
    /** True for the kinds drawn with the game's particle vertex format: no normal, and an alpha test of its own. */
    public boolean particleFormat() {
        return this == PARTICLE || this == TRANSLUCENT_PARTICLE || this == WEATHER;
    }

    /**
     * True for the kinds added after packs were first loadable: a program standing in for one of them that cannot
     * draw it is not used for it. Terrain, entities and translucent terrain keep the strict rule.
     */
    public boolean standInMayFail() {
        return this != TERRAIN && this != ENTITY && this != TRANSLUCENT_TERRAIN;
    }
```

Update the class comment (particles and weather are drawn in the main pass with the particle format; translucent entities in the translucent stage with the entity format). `grep -rn 'translucent()' core/src/main src/main` and read each use: `translucent()` is true for every kind of the translucent stage; where a use means "translucent terrain", change it to `== DrawKind.TRANSLUCENT_TERRAIN` and ledger it.

- [ ] **Step 5: `ProgramSelector`.** Add the four names to `GBUFFER_NAMES`, the four cases to `specific`, and replace the fallback switch:

```java
            case HAND -> "gbuffers_hand";
            case PARTICLE -> "gbuffers_particles";
            case TRANSLUCENT_PARTICLE -> "gbuffers_particles_translucent";
            case WEATHER -> "gbuffers_weather";
            case TRANSLUCENT_ENTITY -> "gbuffers_entities_translucent";
```

```java
        // The sky is unlit: its fallbacks skip the lit program, and an untextured draw can only use the basic one.
        // A translucent form falls back on its opaque form's program before the shared ones.
        List<String> fallbacks = switch (kind) {
            case SKY_BASIC, SKY_SUNRISE -> List.of("gbuffers_basic");
            case SKY_TEXTURED -> List.of("gbuffers_textured", "gbuffers_basic");
            case TRANSLUCENT_PARTICLE -> List.of("gbuffers_particles", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");
            case TRANSLUCENT_ENTITY -> List.of("gbuffers_entities", "gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic");
            default -> SHARED;
        };
```

- [ ] **Step 6: `VertexLayout`.** Add the layout and its case in `of`:

```java
    /**
     * Particles, rain and snow: position, texture coordinate, colour and lightmap coordinate, and no normal. The
     * game's particle shader multiplies by the colour modulator; so does gl_Color here.
     */
    private static final String PARTICLE = """
        #include <minecraft:dynamictransforms.glsl>
        #include <minecraft:projection.glsl>
        layout(location = 0) in vec3 Position;
        layout(location = 1) in vec2 UV0;
        layout(location = 2) in vec4 Color;
        layout(location = 3) in ivec2 UV2;
        #define afterglow_Vertex vec4(Position, 1.0)
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        #define afterglow_MultiTexCoord1 vec4(vec2(UV2), 0.0, 1.0)
        #define afterglow_Color (Color * ColorModulator)
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        """ + MATRICES;
```

```java
        String prelude = switch (kind) {
            case SKY_BASIC -> SKY_BASIC;
            case SKY_SUNRISE -> SKY_SUNRISE;
            case SKY_TEXTURED -> SKY_TEXTURED;
            case PARTICLE, TRANSLUCENT_PARTICLE, WEATHER -> PARTICLE;
            default -> ENTITY;
        };
```

If Task 1 answer 2 differs from the four attributes above, the layout follows the answer and the ledger says so.

- [ ] **Step 7: `PackCompiler`.** Two changes in `compileGbufferKinds`. After the line that builds `fragmentSource`:

```java
                // The game's particle shader drops nearly clear texels itself; the pipelines carry no cutout define.
                if (kind.particleFormat() && pack.geometryStates().alphaTestFor(program.name()).isEmpty()) {
                    fragmentSource = withDefines(fragmentSource, "#define AFTERGLOW_ALPHA_TEST 0.1\n");
                }
```

(`fragmentSource` is then no longer effectively final; nothing captures it.) In the `catch (PackException e)` at the end of the loop:

```java
                boolean standIn = !program.name().equals(ProgramSelector.specific(kind));
                if (standIn && kind.standInMayFail()) {
```

Update the comment above `compileGbuffers` ("that only now also serves the sky or the hand" becomes "standing in for a kind added later").

- [ ] **Step 8: Run the new test.**

Run: `./gradlew :core:test --tests '*ParticleStageTest*' --console=plain`
Expected: PASS, 10 tests.

- [ ] **Step 9: Run the whole core suite and bring the tests that pinned the old truth up to date.**

Run: `./gradlew :core:test --console=plain`
Expected failures, each fixed by changing the pinned value and nothing else, and each written into the ledger: `GbufferCompileTest` (the number of kinds a pack with shared programs gets, 7 before), `PackLoadingTest` (its example of a program that is not loaded is `gbuffers_weather`: use `gbuffers_beaconbeam`), `SkyHandStageTest.aSharedProgramThatCannotDrawTheSkyOrHandLeavesThemToTheGame` (its exact list of kinds gains `TRANSLUCENT_ENTITY`, served by `gbuffers_entities`, and its `translucentTargets` are unchanged). Any other failure is a finding: use superpowers:systematic-debugging, do not edit the test first.
Then: `./gradlew :core:test --console=plain` passes with no failures.

- [ ] **Step 10: Survey Complementary.**

Run: `AFTERGLOW_SURVEY_PACK=run/shaderpacks/ComplementaryReimagined_r5.9.3.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun --console=plain` and read `core/build/pack-survey.txt`.
Expected: nothing stops the pack; `gbuffers_textured` serves both particle kinds, `gbuffers_weather` the weather and `gbuffers_entities_translucent` the translucent entities. If the survey does not print which program serves which kind, add that line to `PackSurvey`.
If a warning says one of them "is not used for" its kind: this is the slice's purpose failing for the judging pack. Find the sampler or buffer that stops it (the message names it) and write it into the ledger; then rule. A program reading the depth the pass is writing (`depthtex0`) for soft particles is the likely case: the ruling there is whether `depthtex0` in the translucent stage may read the depth captured before the stage, as `depthtex1` does. That changes what a translucent program sees and is reported to the user in the final message.

- [ ] **Step 11: Commit** `Compile particle, weather and translucent entity programs` (core, the test, the test pack).

---

### Task 3: Mod: map the pipelines, and see the test pack in the game

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/VanillaMapping.java`, `src/main/java/dev/afterglow/mod/AutoScreenshot.java`
- Modify: `README.md` (the test pack paragraph and the screenshot option sentence)

**Interfaces:**
- Consumes: the four kinds of Task 2; Task 1 answers 1, 3 and 4.
- Produces: `VanillaMapping.plainEntity(RenderPipeline)`.

- [ ] **Step 1: Several commands.** In `AutoScreenshot`, where `afterglow.screenshotCommand` is sent, send each `;`-separated part:

```java
            if (command != null && Minecraft.getInstance().player != null) {
                for (String part : command.split(";")) {
                    if (!part.isBlank()) {
                        Minecraft.getInstance().player.connection.sendCommand(part.trim());
                    }
                }
            }
```

- [ ] **Step 2: `VanillaMapping`.** Replace the hand loop and add the new registrations. `SPECIAL_DEFINES` holds the define names Task 1 answer 4 found; `getShaderDefines()`'s accessor for the set of names is read with `javap`.

```java
        register(RenderPipelines.OPAQUE_PARTICLE, DrawKind.PARTICLE);
        register(RenderPipelines.TRANSLUCENT_PARTICLE, DrawKind.TRANSLUCENT_PARTICLE);
        register(RenderPipelines.WEATHER, DrawKind.WEATHER);
        // In the hand's pass the arm and what it holds are the pack's hand program's, whatever the pipeline; after
        // the deferred programs, what blends is the pack's translucent entity program's. Pipelines whose shader does
        // more than draw a lit texture (glint, dissolve, emissive, eyes, energy swirl, shadows) keep the game's.
        for (RenderPipeline pipeline : allPipelines()) {
            if (plainEntity(pipeline)) {
                register(pipeline, DrawKind.HAND);
                if (pipeline.getColorTargetStates().get(0).blendFunction().isPresent()) {
                    register(pipeline, DrawKind.TRANSLUCENT_ENTITY);
                }
            }
        }
```

```java
    private static List<RenderPipeline> allPipelines() {
        List<RenderPipeline> all = new java.util.ArrayList<>();
        for (java.lang.reflect.Field field : RenderPipelines.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && field.getType() == RenderPipeline.class) {
                try {
                    all.add((RenderPipeline) field.get(null));
                } catch (IllegalAccessException e) {
                    // Not readable: the game draws it.
                }
            }
        }
        return all;
    }

    /** An entity-format pipeline that only draws a lit texture: the shaders of the solid entity or the item pipeline. */
    static boolean plainEntity(RenderPipeline pipeline) {
        if (!pipeline.getVertexFormatBindings().equals(RenderPipelines.ENTITY_SOLID.getVertexFormatBindings())
                || pipeline.getColorTargetStates().size() != 1) {
            return false;
        }
        boolean shaders = pipeline.getShaders().equals(RenderPipelines.ENTITY_SOLID.getShaders())
            || pipeline.getShaders().equals(RenderPipelines.ITEM_CUTOUT.getShaders());
        return shaders && SPECIAL_DEFINES.stream().noneMatch(define -> definesOf(pipeline).contains(define));
    }
```

The static fields `RenderPipelines` reads must be public or made readable as `PipelineVariants.warm` already does it; follow that code. The three explicit registrations follow Task 1 answer 1: if a particle pipeline is bound in a stage its kind does not belong to, the ruling made in Task 1 Step 5 decides. Log, once at class load and at debug level, the pipelines mapped to `HAND` and to `TRANSLUCENT_ENTITY`, and compare the list with Task 1 answer 4: every plain pipeline is there and no special one is. Write the two lists into the ledger.

- [ ] **Step 3: Build.**

Run: `./gradlew build --console=plain`
Expected: BUILD SUCCESSFUL, all tests pass.

- [ ] **Step 4: The test pack in the game.** Copy `testpacks/afterglow-particles-test` into `run/shaderpacks/`, then:

```bash
CMD="-Dafterglow.screenshotCamera=back -Dafterglow.screenshotCompare=true -Dafterglow.screenshotCommand='weather rain 60s;summon minecraft:area_effect_cloud ~ ~ ~3 {Radius:3f,Duration:400}'"
bash .superpowers/sdd/shot.sh s10-test-vk vulkan afterglow-particles-test "" 14 "$CMD"
bash .superpowers/sdd/shot.sh s10-test-gl opengl afterglow-particles-test "" 14 "$CMD"
```

Check the command syntax for 26.3 first (`weather rain <duration>`, the cloud's tag names); if a command is refused the log says so: fix the command, not the code. Expected in `afterglow-auto-s10-test-vk.png`: rain streaks in pure yellow, the cloud's particles (and any rain splashes) in pure magenta as the shapes of their textures and never as filled squares, whatever of the player is drawn by a blending pipeline in pure cyan; the `-off` picture ordinary. In the log: 0 errors, no "is not used for" warning, and the variant counts for the two main stages unchanged from slice 9 (102 each). Count the pure-colour pixels with Python and write the counts into the ledger; a count of 0 for a kind that is on screen in the `-off` picture is a failure, to debug with superpowers:systematic-debugging.

- [ ] **Step 5: Review Focus 5.** Run the Vulkan line once more with improved transparency on, switched on the way `.superpowers/sdd/slice9-report.md` records. Expected: no crash, no errors; whether the kinds are in their colours or drawn by the game is written into the ledger and into the README's known differences.

- [ ] **Step 6: README.** Add `afterglow-particles-test` to the paragraph that describes the test packs (what each colour means), and to the option sentence that `screenshotCommand` takes several commands separated by `;`.

- [ ] **Step 7: Commit** `Draw particles, weather and translucent entities with the pack's programs`.

---

### Task 4: Block entities: act on the probe

**Files:** decided by the verdict.

**Interfaces:**
- Consumes: Task 1 answer 6 and its verdict.

- [ ] **Step 1: Not cheap.** If the verdict is "not cheap": change no code. Write into the ledger what a slice for it would need (where the mark would be set, what would carry it, what would read it, and why that is more than this slice). The README sentence goes in Task 5. Skip to Task 5.

- [ ] **Step 2: Cheap.** If the verdict is "cheap", the design is fixed by answer 6 and built test-first in this order, each step committed:
  1. Core, with a failing test first in `ParticleStageTest`: a `BLOCK_ENTITY` kind in the opaque stage with the entity layout and `standInMayFail() == true`; `gbuffers_block` loadable, with `gbuffers_terrain` as its only stand-in (then the shared programs); a pack with only `gbuffers_terrain`, whose terrain program does not compile against the entity layout, still loads with the warning `gbuffers_terrain is not used for block entities: ...`.
  2. Core, with a failing test first: `blockEntityId` as a uniform the uniform block provides, 0 outside a block entity; its value for a block is the id `block.properties` gives that block (the lookup `BlockProperties` already has).
  3. Mod: the mark set and cleared at the place answer 6 names, read where the pipeline variant is chosen; while it is set, an opaque-stage entity pipeline resolves to `BLOCK_ENTITY`.
  4. The test pack gains `gbuffers_block` (a fourth colour, mark in buffer 7) and a chest is put in view; picture on Vulkan and OpenGL.
  Before step 3, write the mechanism in three sentences into the ledger as a ruling with its cost if wrong. If building it turns out to need more than the verdict's limits, stop, revert this task's commits and take Step 1.

---

### Task 5: Regression, Complementary, measurements, README

**Files:**
- Modify: `README.md` (status paragraph, the Complementary entry, known differences, what is not loaded)

- [ ] **Step 1: The older test packs.** Copy all of `testpacks/` into `run/shaderpacks/`. On Vulkan, load each of the eleven older packs with `shot.sh` and read its log: 0 errors each, and `afterglow-broken` fails with its own message. On OpenGL: the terrain, shadow, water and sky-hand packs, and look at their four pictures against slice 9's (`run/screenshots/afterglow-auto-*`). Write one line per pack into the ledger.

- [ ] **Step 2: Complementary, pictures.** Pack on and off from the same view (`-Dafterglow.screenshotCompare=true`), each looked at:

```bash
P=ComplementaryReimagined_r5.9.3.zip
bash .superpowers/sdd/shot.sh s10-comp-rain vulkan $P "" 20 "-Dafterglow.screenshotCompare=true -Dafterglow.screenshotCommand='weather rain 60s'"
bash .superpowers/sdd/shot.sh s10-comp-cloud vulkan $P "" 20 "-Dafterglow.screenshotCompare=true -Dafterglow.screenshotCommand='summon minecraft:area_effect_cloud ~ ~ ~3 {Radius:3f,Duration:400}'"
bash .superpowers/sdd/shot.sh s10-comp-back vulkan $P "" 20 "-Dafterglow.screenshotCompare=true -Dafterglow.screenshotCamera=back"
EXTRA='"options": {"SHADOW_QUALITY": "-1"}' bash .superpowers/sdd/shot.sh s10-comp-gl opengl $P "" 20 "-Dafterglow.screenshotCommand='weather rain 60s'"
```

Under water: the player stands by a lake; if the view is not under water, the under-water picture is the user's (their screenshot showed the dark squares) and goes on their list. Expected in the logs: 0 errors; the pack's warnings unchanged from slice 9 apart from any written into the ledger in Task 2 Step 10. For each picture write into the ledger what the particles, the rain and the player look like with the pack on, against off. Anything that looks wrong is investigated before the README is written: a defect of this slice is fixed with a failing test first; one that needs something outside this slice is recorded as what remains.

- [ ] **Step 3: Measurements, back to back.** With `-Dafterglow.frameTimes=true`, on Vulkan at the pack's defaults, from the same view: this branch (everything committed first), then `git checkout --detach 494afbe && ./gradlew build -x test --console=plain`, the same run, `git checkout slice10-particles-weather && ./gradlew build -x test --console=plain`, and this branch once more. Read the second frame-time window of each run, the load time ("programs ready") and the variant compile times. Write the three runs into the ledger. The numbers are reported, not acted on.

- [ ] **Step 4: README.** Rewrite from what was seen and nothing else:
  - the status paragraph (slice 10: which kinds, which programs, the stand-in rule, the particle alpha test);
  - the Complementary entry: which program draws its particles, rain and translucent entities; what the pictures show; load and frame time with the comparison;
  - known differences: block entities (drawn by `gbuffers_block`, or still by `gbuffers_entities` and why); the entity pipelines left to the game, with the reason; the opaque-stage entity pipelines Task 1 answer 3 found unmapped; the improved-transparency result of Task 3 Step 5; the under-water squares as seen or as still unseen;
  - the list of programs not loaded.
  A sentence about something nobody has seen says so.

- [ ] **Step 5: Leave the dev instance as it was:** Complementary, Vulkan, no options, game closed, the throwaway packs deleted from `run/shaderpacks/`.

- [ ] **Step 6: Commit** `Record the slice 10 pack trial and update the README`.

---

## Changes agreed during the work

See the spec's last section. For this plan:

- Task 2: `PARTICLE` is in the opaque stage; `DrawKind.anyProgramMayFail()` is true for the four new kinds, and
  `ParticleStageTest.aProgramWrittenForOneNewKindThatCannotBeUsedLeavesOnlyThatKindToTheGame` replaces the test of
  the gbuffer rule for them.
- Task 2b (new, after Task 2): colour buffers 8 to 15. `PassDirectives` accepts draw buffers 0 to 15 and
  `colortex8Format` to `colortex15Format`; `SamplerNames` resolves `colortex8` to `colortex15`; the mod's buffer
  arrays hold 16. A stage may still have at most eight attachments: one that needs more follows the rule of the
  kind whose program asked for it. Tests first, in `PassDirectivesTest`, `SamplerNamesTest` (or where those names
  are tested) and `ParticleStageTest`; then the survey of Complementary must show nothing stopping
  `gbuffers_weather` and `gbuffers_entities_translucent`.
- Task 4: Step 1 (not cheap).
