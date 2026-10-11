# Afterglow Slice 5 (Post-Processing Chain) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Complementary Reimagined's `deferred`, `composite` and `final` programs run with shadows switched off and give a picture that is recognisably the pack's: the first published pack putting its own image on screen.

**Architecture:** Core learns four things: `deferred` programs as a stage of their own, the pack's textures from `shaders.properties`, the legacy `gl_Fog` built-in, and a fixed set of extra uniforms. The mod runs the deferred stage between the game's opaque and translucent drawing by closing the main render pass, running the stage, and reopening the pass without clearing; it keeps the depth captured there as "depth without translucents", uploads the pack's textures, and reads fog and light from the game each frame.

**Tech Stack:** Java 25 bytecode built with JDK 26, Gradle 9.7.1, Fabric Loom 1.18-SNAPSHOT, Minecraft 26.3, Mixin, LWJGL shaderc 3.4.3, JOML, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-11-afterglow-slice5-post-chain-design.md`

## Global Constraints

- Minecraft 26.3, Fabric only. No Fabric API, no native code, no new libraries.
- `dev.afterglow.core` has no game imports; game code lives in `dev.afterglow.mod`.
- Out of scope, do not add: the shadow pass, the pack's gbuffer programs (including `noisetex` and custom textures for them), any program Afterglow does not load today other than `deferred*`, colour buffers above `colortex7`, `customTexture.*`, the `gbuffers` texture stage, texture formats other than PNG, evaluating custom uniform expressions.
- A pack with no deferred programs takes none of the new per-frame path: no extra depth capture, no pass split, no extra passes.
- A texture line that cannot be used, an unreadable texture, or a hook that does not fire never fails a pack. A failing pack never crashes the game.
- A pack whose gbuffer programs cannot be used still runs its deferred, composite and final programs.
- The slice 1 to 4 test packs behave as before. Their 186 core tests stay green; a test may be edited only where this plan says so.
- Load budget: Complementary's overworld programs load through core in under two seconds on the development machine. A miss is reported to the user, who decides.
- Build with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"`. Core tests: `./gradlew :core:test`. Everything: `./gradlew :core:test build`.
- Write Java and Python files with the Write tool and make edits that contain backslashes with the Edit tool: this machine's Git Bash mangles backslashes and apostrophes in heredocs.
- A running dev client locks `core/build/libs/core-0.1.0.jar`: close it before `./gradlew build` or `clean`.
- Work on a branch `slice5-post-chain` created from `slice5-survey`. Commit after every task. End every commit message with the attribution lines used in this repository's existing commits.
- `run/shaderpacks/ComplementaryReimagined_r5.9.3.zip` is the user's download and is never committed.

## Review Focus

1. The window is minimised or resized while a pack with deferred programs is active: the pass split must be skipped when the buffers are not ready, and the reopened pass must match the new size. In-game step in Task 6.
2. F10 (toggle) and F9 (reload) pressed while a pack with deferred programs is active: no render pass may be left open or closed twice, and the game keeps rendering. In-game step in Task 6.
3. The game's other transparency path ("Improved Transparency" in Video Settings, `executeOit`): the deferred stage must still run once per frame, before translucent geometry. In-game step in Task 6.
4. A pack that has both working gbuffer programs and deferred programs: the pack's extra buffers are reattached without being cleared, so what the opaque pass wrote survives into the translucent pass. In-game step in Task 6.
5. A texture file that has a PNG signature but cannot be decoded, and a program that samples `noisetex` when the pack declares none: both read as black with a warning, never a crash. Core test in Task 3 for the declaration side; in-game step in Task 6 for the decode side.

## File Structure

```
core/src/main/java/dev/afterglow/core/
  ConditionExpression.java  (modify) macro values spliced as tokens
  PackTextures.java         (create) texture lines of shaders.properties, file bytes
  PackFiles.java            (modify) byte read
  ShaderPack.java           (modify) + deferredPrograms, textures
  ShaderPackLoader.java     (modify) deferred stage; shaders.properties through the preprocessor
  PackCompiler.java         (modify) compiles deferred programs; carries textures
  SamplerNames.java         (modify) noise slot; depth without translucents
  GlslRewriter.java         (modify) gl_Fog
  UniformLayout.java        (modify) ivec2; fog and the listed uniforms
  FrameInputs.java          (modify) fog, eye light, brightness, cloud height
  FrameState.java           (modify) the same, plus smoothed values
  FrameStates.java          (modify) computes them
core/src/test/java/dev/afterglow/core/
  ConditionExpressionTest.java, GlslRewriterTest.java, UniformLayoutTest.java, FrameStatesTest.java,
  PassDirectivesTest.java, PackCompilerTest.java, PackSurvey.java   (modify)
  DeferredLoadTest.java, PackTexturesTest.java, DeferredPackTest.java (create)
testpacks/afterglow-deferred-test/   deferred tint, depth difference, noise and stage textures, gl_Fog
src/main/java/dev/afterglow/mod/
  PassRunner.java           (modify) deferred run, second depth copy, texture upload, stage textures, inputs
  PackManager.java          (modify) deferred hook entry points and fallback
  GbufferPass.java          (modify) splits the main pass around the deferred stage
  mixin/LevelRendererMixin.java (modify) the split and the close redirect; OIT entry point
README.md                   (modify)
```

The uniform list is fixed here, from reading the pack (spec section "Uniforms"; the spike the spec describes was replaced by this reading, and Task 7 checks the result on screen):

| Uniform | Type | Source |
|---|---|---|
| `fogStart`, `fogEnd`, `fogDensity` | float | the game's fog state; density is the constant 1.0 |
| `eyeBrightness` | ivec2 | block and sky light at the camera, each 0 to 240 |
| `eyeBrightnessSmooth` | ivec2 | the same, eased over one second |
| `screenBrightness` | float | the game's brightness option, 0 to 1 |
| `cloudHeight` | float | constant 192.0 (vanilla overworld); a limitation recorded in the README |
| `rainFactor` | float | pack formula `smooth(1, rainStrength, 3, 3)` |
| `eyeBrightnessM` | float | pack formula `smooth(4, eyeBrightness.y / 240.0, 5, 5)` |
| `eyeBrightnessM2` | float | pack formula `smooth(4, if(eyeBrightness.y > 239.0, 1, 0), 2, 2)` |
| `isEyeInCave` | float | pack formula `if(isEyeInWater == 0, 1.0 - smooth(202, if(eyeAltitude < 5.0, eyeBrightness.y / 240.0, 1.0), 6, 12), 0.0)` |
| `frameTimeSmooth` | float | pack formula `smooth(5, frameTime, 5, 5)` |
| `framemod2`, `framemod4`, `framemod8`, `framemod600` | float | pack formula `frameCounter % N` |

The last seven are custom uniforms Complementary defines in `shaders.properties`. They are provided by name as a Complementary-specific shortcut.

---

### Task 1: Macro values spliced as tokens

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/ConditionExpression.java`
- Test: `core/src/test/java/dev/afterglow/core/ConditionExpressionTest.java`

**Interfaces:**
- Produces: `ConditionExpression.evaluate(String, MacroTable)` unchanged in signature. A macro's replacement text now takes part in the surrounding expression's precedence, as in C.

- [ ] **Step 1: Write the failing test**

Add to `ConditionExpressionTest.java`:

```java
    @Test
    void macroValuesAreSplicedAsTokensNotAsValues() {
        MacroTable m = new MacroTable(Map.of("N", "2 + 1", "P", "(2 + 1)", "NEG", "-1", "EMPTY", ""));
        // C replaces N by its text: 2 + 1 * 2 is 4, not 6.
        assertTrueExpr("N * 2 == 4", m);
        assertTrueExpr("P * 2 == 6", m);
        assertEquals(5L, eval("N + N - 1", m));
        assertEquals(-2L, eval("2 * NEG", m));
        assertEquals(1L, eval("EMPTY + 1", m), "an empty macro leaves a unary plus");
        assertEquals(0L, eval("0 && N", m));
    }

    @Test
    void runawayExpansionIsUnevaluableNotSlow() {
        MacroTable m = new MacroTable();
        m.define("A0", "1");
        for (int i = 1; i <= 30; i++) {
            m.define("A" + i, "A" + (i - 1) + " + A" + (i - 1));
        }
        long start = System.nanoTime();
        assertNull(eval("A30", m));
        assertTrue(System.nanoTime() - start < 1_000_000_000L, "must give up quickly");
    }
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: `macroValuesAreSplicedAsTokensNotAsValues` fails on `N * 2 == 4` (the current code evaluates `N` to 3 first). `runawayExpansionIsUnevaluableNotSlow` fails on the time limit or on a non-null value.

- [ ] **Step 3: Implement**

In `ConditionExpression.java`:

Replace the constant `private static final int MAX_DEPTH = 32;` with:

```java
    /** A macro whose text names macros that name macros ... is given up on after this many replacements. */
    private static final int MAX_EXPANSIONS = 256;
```

Replace the fields, the constructor and both `evaluate` methods with:

```java
    private final List<String> tokens;
    private final MacroTable macros;
    private int pos;
    private int expansions;

    private ConditionExpression(List<String> tokens, MacroTable macros) {
        this.tokens = tokens;
        this.macros = macros;
    }

    public static Long evaluate(String expression, MacroTable macros) {
        try {
            ConditionExpression parser = new ConditionExpression(tokenize(expression), macros);
            if (parser.tokens.isEmpty()) {
                throw new Unknown();
            }
            long value = parser.ternary(true);
            if (parser.pos != parser.tokens.size()) {
                throw new Unknown();
            }
            return value;
        } catch (Unknown e) {
            return null;
        }
    }
```

At the end of `primary`, replace

```java
        if (!live) {
            return 0;
        }
        return evaluate(text, macros, depth + 1);
```

with

```java
        if (!live) {
            return 0;
        }
        // As in C, the macro's text replaces its name in the token list, so "2 + 1" joins the precedence of
        // whatever surrounds it. Parsing resumes at unary level: the text may start with a sign.
        if (++expansions > MAX_EXPANSIONS) {
            throw new Unknown();
        }
        tokens.remove(pos - 1);
        tokens.addAll(pos - 1, tokenize(text));
        pos--;
        return unary(live);
```

`tokenize` already returns a mutable `ArrayList`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test`
Expected: all tests pass (186 + 2 = 188). The existing `whatCannotBeEvaluated` cases still hold: `EMPTY` alone leaves no tokens, `SELF` runs into the expansion limit, `FLOATY` and `WORDS` fail on their spliced tokens.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Splice macro values into #if expressions as tokens"
```

---

### Task 2: Deferred programs in core

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`, `ShaderPackLoader.java`, `PackCompiler.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackSurvey.java`
- Test: `core/src/test/java/dev/afterglow/core/DeferredLoadTest.java`

**Interfaces:**
- Produces:
  - `ShaderPack(String name, List<ProgramSource> deferredPrograms, List<ProgramSource> programs, List<ProgramSource> gbufferPrograms, String blockProperties, PackOptions options, Map<String, String> acceptedOverrides, Map<String, String> macros, List<String> warnings, String folder)`. `deferredPrograms` are `deferred`, `deferred1` ... `deferred99` in that order; `programs` stays the composites and `final`.
  - `PackCompiler.CompiledPack(String name, List<CompiledProgram> deferredPrograms, List<CompiledProgram> programs, Map<Integer, BufferFormat> formats, List<String> unknownUniforms, List<GbufferProgram> gbufferPrograms, int[] gbufferTargets, String gbufferError, BlockProperties blockProperties, List<String> warnings)`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/DeferredLoadTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeferredLoadTest {
    static final String TINT = "#version 120\nuniform sampler2D colortex0;\nvarying vec2 texcoord;\n/* DRAWBUFFERS:0 */\n"
        + "void main() { gl_FragData[0] = texture2D(colortex0, texcoord) * vec4(1.0, 0.5, 0.5, 1.0); }\n";
    static final String TWO_TARGETS = "#version 120\nuniform sampler2D colortex0;\nvarying vec2 texcoord;\n/* DRAWBUFFERS:05 */\n"
        + "void main() { gl_FragData[0] = texture2D(colortex0, texcoord); gl_FragData[1] = vec4(1.0); }\n";

    static ShadercValidator validator;

    @BeforeAll
    static void open() {
        validator = new ShadercValidator();
    }

    @AfterAll
    static void close() {
        validator.close();
    }

    static List<String> names(List<ShaderPack.ProgramSource> programs) {
        return programs.stream().map(ShaderPack.ProgramSource::name).toList();
    }

    @Test
    void deferredProgramsAreAStageOfTheirOwnInNumericOrder(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/world0"));
        Files.writeString(tmp.resolve("shaders/deferred1.fsh"), TINT);
        Files.writeString(tmp.resolve("shaders/deferred.fsh"), TINT);
        Files.writeString(tmp.resolve("shaders/world0/deferred2.fsh"), TINT);
        Files.writeString(tmp.resolve("shaders/composite.fsh"), TINT);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertEquals(List.of("deferred", "deferred1", "deferred2"), names(pack.deferredPrograms()));
            assertEquals(List.of("composite"), names(pack.programs()));
            assertEquals("world0", pack.folder(), "a deferred program from the folder counts as using it");
        }
    }

    @Test
    void aPackWithOnlyDeferredProgramsLoadsAndCompiles(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/deferred.fsh"), TWO_TARGETS);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            CompiledPack compiled = PackCompiler.compile(pack, validator);
            assertTrue(compiled.programs().isEmpty());
            assertEquals(1, compiled.deferredPrograms().size());
            assertArrayEquals(new int[] {0, 5}, compiled.deferredPrograms().get(0).drawBuffers());
            assertEquals(List.of("colortex0"), compiled.deferredPrograms().get(0).samplers());
        }
    }

    @Test
    void aDeferredProgramThatDoesNotCompileFailsThePackWithItsLine(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/deferred.fsh"), "#version 120\nvoid main() {\n  nope;\n}\n");
        Files.writeString(tmp.resolve("shaders/composite.fsh"), TINT);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            PackException e = assertThrows(PackException.class, () -> PackCompiler.compile(pack, validator));
            assertTrue(e.getMessage().contains("shaders/deferred.fsh:3"), e.getMessage());
        }
    }

    @Test
    void packsWithoutDeferredProgramsHaveNone(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/final.fsh"), TINT);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertTrue(pack.deferredPrograms().isEmpty());
            assertTrue(PackCompiler.compile(pack, validator).deferredPrograms().isEmpty());
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `deferredPrograms`.

- [ ] **Step 3: Implement**

`ShaderPack.java`, replace the record header and its comment:

```java
/**
 * A pack as read for one dimension: live code only, with the player's option overrides applied.
 * deferredPrograms run after opaque geometry; programs are the composites and final, run at the end of the level.
 * macros are the standard macros the sources were evaluated with; the compiler hands them to the game too.
 */
public record ShaderPack(String name, List<ProgramSource> deferredPrograms, List<ProgramSource> programs,
                         List<ProgramSource> gbufferPrograms, String blockProperties, PackOptions options,
                         Map<String, String> acceptedOverrides, Map<String, String> macros, List<String> warnings,
                         String folder) {
```

`ShaderPackLoader.java`: replace everything from the comment `// 3. Programs, each from the dimension folder when it has that file.` down to and including the closing brace of the `for (String program : names)` loop that fills `programs` with:

```java
        // 3. Programs, each from the dimension folder when it has that file.
        boolean[] usedFolder = {false};
        List<ShaderPack.ProgramSource> deferred =
            readStage(files, folder, stageNames("deferred", false), context, warnings, usedFolder);
        List<ShaderPack.ProgramSource> programs =
            readStage(files, folder, stageNames("composite", true), context, warnings, usedFolder);
```

In the gbuffer loop below it, replace `usedFolder |= fragmentPath.get().startsWith("shaders/" + folder + "/") && !folder.isEmpty();` with `usedFolder[0] |= !folder.isEmpty() && fragmentPath.get().startsWith("shaders/" + folder + "/");`.

Replace the emptiness check with:

```java
        if (deferred.isEmpty() && programs.isEmpty() && gbuffers.isEmpty()) {
            throw new PackException("pack has no deferred, composite, final or gbuffers programs Afterglow can run", null, 0);
        }
```

Replace the `return new ShaderPack(...)` statement with:

```java
        return new ShaderPack(name, List.copyOf(deferred), List.copyOf(programs), List.copyOf(gbuffers), blockProperties,
            options, Map.copyOf(accepted), Map.copyOf(context.macros()), List.copyOf(warnings),
            usedFolder[0] ? folder : "");
```

Add these two methods to the class:

```java
    /** base, base1 ... base99, and then final for the composite stage. */
    private static List<String> stageNames(String base, boolean withFinal) {
        List<String> names = new ArrayList<>();
        names.add(base);
        for (int i = 1; i <= 99; i++) {
            names.add(base + i);
        }
        if (withFinal) {
            names.add("final");
        }
        return names;
    }

    /** The programs of one full-screen stage that the pack has: the fragment stage is required, the vertex stage not. */
    private static List<ShaderPack.ProgramSource> readStage(PackFiles files, String folder, List<String> names,
                                                            LoadContext context, List<String> warnings,
                                                            boolean[] usedFolder) throws PackException, IOException {
        List<ShaderPack.ProgramSource> programs = new ArrayList<>();
        for (String program : names) {
            Optional<String> fragmentPath = locate(files, folder, program + ".fsh");
            if (fragmentPath.isEmpty()) {
                continue;
            }
            Optional<String> vertexPath = locate(files, folder, program + ".vsh");
            usedFolder[0] |= !folder.isEmpty() && fragmentPath.get().startsWith("shaders/" + folder + "/");
            programs.add(new ShaderPack.ProgramSource(program,
                vertexPath.isPresent() ? read(files, vertexPath.get(), context, warnings) : null,
                read(files, fragmentPath.get(), context, warnings)));
        }
        return programs;
    }
```

The existing test `PackLoadingTest` may assert the old "pack has no composite, final or gbuffers programs" text. If it does, change that one expected string to the new text.

`PackCompiler.java`:

- Replace the `CompiledPack` record with:

```java
    /**
     * deferredPrograms run after opaque geometry, programs at the end of the level.
     * gbufferError is null unless the pack's gbuffer programs were skipped; it then says why.
     */
    public record CompiledPack(String name, List<CompiledProgram> deferredPrograms, List<CompiledProgram> programs,
                               Map<Integer, BufferFormat> formats, List<String> unknownUniforms,
                               List<GbufferProgram> gbufferPrograms, int[] gbufferTargets, String gbufferError,
                               BlockProperties blockProperties, List<String> warnings) {}
```

- In `compile`, move the body of the loop `for (ShaderPack.ProgramSource program : pack.programs()) { ... }` into a new method and call it for both stages. The start of `compile` becomes:

```java
        Map<Integer, BufferFormat> formats = new HashMap<>();
        Set<String> unknown = new LinkedHashSet<>();
        String macros = macroDefines(pack.macros());

        List<CompiledProgram> deferred = compilePost(pack.deferredPrograms(), validator, macros, formats, unknown);
        List<CompiledProgram> programs = compilePost(pack.programs(), validator, macros, formats, unknown);
```

  and the new method is the old loop, unchanged inside, wrapped as:

```java
    /** Full-screen programs of one stage, rewritten and validated in order. */
    private static List<CompiledProgram> compilePost(List<ShaderPack.ProgramSource> sources, Validator validator,
                                                     String macros, Map<Integer, BufferFormat> formats,
                                                     Set<String> unknown) throws PackException {
        List<CompiledProgram> programs = new ArrayList<>();
        for (ShaderPack.ProgramSource program : sources) {
            // ... the existing loop body, from `String fragmentFile = ...` to `programs.add(new CompiledProgram(...));`
        }
        return programs;
    }
```

  The loop body is moved, not rewritten: it already uses only `program`, `validator`, `macros`, `formats`, `unknown` and `programs`.

- In the gbuffer `catch`, replace `if (programs.isEmpty()) {` with `if (programs.isEmpty() && deferred.isEmpty()) {`.
- Replace the `return new CompiledPack(...)` with:

```java
        return new CompiledPack(pack.name(), List.copyOf(deferred), List.copyOf(programs), Map.copyOf(formats),
            List.copyOf(unknown), gbuffers.programs(), gbuffers.targets(), gbufferError, blockProperties,
            List.copyOf(warnings));
```

`PackSurvey.java`: in `gbuffer(...)`, the `new ShaderPack("survey", List.of(), List.of(new ShaderPack.ProgramSource(...)), "", ...)` call gains a leading empty deferred list: `new ShaderPack("survey", List.of(), List.of(), List.of(new ShaderPack.ProgramSource(name, vertex, fragment)), "", options, checked.accepted(), macros, List.of(), "")`.

The mod does not compile until Task 6 touches it only if it constructs these records; it does not (it only reads them), so `./gradlew build` keeps working.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`, 188 + 4 = 192 tests.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Load and compile deferred programs as a stage of their own"
```

---

### Task 3: Pack textures from shaders.properties

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PackTextures.java`
- Modify: `core/src/main/java/dev/afterglow/core/PackFiles.java`, `ShaderPack.java`, `ShaderPackLoader.java`, `PackCompiler.java`
- Modify: `core/src/test/java/dev/afterglow/core/PackSurvey.java`
- Test: `core/src/test/java/dev/afterglow/core/PackTexturesTest.java`

**Interfaces:**
- Consumes: `Preprocessor.process`, `MacroTable`, `PackOptions.macroValues`, `SamplerNames.resolve`.
- Produces:
  - `PackFiles.readBytes(String path)` returning `Optional<byte[]>`.
  - `PackTextures(Texture noise, Map<String, Map<Integer, Texture>> byStage, List<String> warnings)` with `record Texture(String path, byte[] png)`; `noise` is `null` when the pack declares none; `PackTextures.NONE`; `static PackTextures parse(String properties, PackFiles files)`; `Map<Integer, Texture> forStage(String stage)` (empty map for a stage with none). Stages are `"deferred"` and `"composite"`; keys are colour buffer indices 0 to 7.
  - `ShaderPack` gains a last component `PackTextures textures`; `CompiledPack` gains a last component `PackTextures textures`.

- [ ] **Step 1: Write the failing tests**

`core/src/test/java/dev/afterglow/core/PackTexturesTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackTexturesTest {
    /** The eight signature bytes of a PNG file followed by anything: core checks the signature, it does not decode. */
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    static void pack(Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders/tex"));
        Files.write(tmp.resolve("shaders/tex/noise.png"), PNG);
        Files.write(tmp.resolve("shaders/tex/clouds.png"), PNG);
        Files.writeString(tmp.resolve("shaders/tex/not.png"), "this is text");
        Files.write(tmp.resolve("outside.png"), PNG);
        Files.writeString(tmp.resolve("shaders/final.fsh"), "void main() {}\n");
    }

    @Test
    void noiseAndStageTexturesAreRead(@TempDir Path tmp) throws Exception {
        pack(tmp);
        String properties = "# Custom Textures\n"
            + "    texture.noise=tex/noise.png\n"
            + "texture.deferred.colortex3 = /tex/clouds.png\n"
            + "texture.composite.gaux4=tex/clouds.png\n";
        try (PackFiles files = PackFiles.open(tmp)) {
            PackTextures t = PackTextures.parse(properties, files);
            assertTrue(t.warnings().isEmpty(), t.warnings().toString());
            assertEquals("shaders/tex/noise.png", t.noise().path());
            assertArrayEquals(PNG, t.noise().png());
            assertEquals(Set.of(3), t.forStage("deferred").keySet());
            assertEquals("shaders/tex/clouds.png", t.forStage("deferred").get(3).path());
            assertEquals(Set.of(7), t.forStage("composite").keySet(), "gaux4 is colour buffer 7");
            assertTrue(t.forStage("gbuffers").isEmpty());
        }
    }

    @Test
    void whatCannotBeUsedIsReportedWithItsLineAndIgnored(@TempDir Path tmp) throws Exception {
        pack(tmp);
        String properties = "texture.gbuffers.gaux4=tex/clouds.png\n"
            + "customTexture.foo=tex/clouds.png\n"
            + "texture.deferred.colortex1=tex/missing.png\n"
            + "texture.deferred.colortex2=tex/not.png\n"
            + "texture.deferred.colortex5=../outside.png\n"
            + "texture.deferred.shadowtex0=tex/clouds.png\n"
            + "texture.composite.colortex6=tex/clouds.png TEXTURE_2D RGBA 4 4 RGBA UNSIGNED_BYTE\n"
            + "texture.noise=tex/not.png\n";
        try (PackFiles files = PackFiles.open(tmp)) {
            PackTextures t = PackTextures.parse(properties, files);
            assertNull(t.noise());
            assertTrue(t.forStage("deferred").isEmpty());
            assertTrue(t.forStage("composite").isEmpty());
            assertEquals(8, t.warnings().size(), t.warnings().toString());
            assertTrue(t.warnings().get(0).startsWith("shaders.properties:1:") && t.warnings().get(0).contains("gbuffers"));
            assertTrue(t.warnings().get(1).contains("customTexture"));
            assertTrue(t.warnings().get(2).startsWith("shaders.properties:3:") && t.warnings().get(2).contains("not found"));
            assertTrue(t.warnings().get(3).contains("not a PNG"));
            assertTrue(t.warnings().get(4).contains("leaves"));
            assertTrue(t.warnings().get(5).contains("shadowtex0"));
            assertTrue(t.warnings().get(6).contains("raw"));
            assertTrue(t.warnings().get(7).startsWith("shaders.properties:8:"));
        }
    }

    @Test
    void theLoaderEvaluatesConditionalsInShadersProperties(@TempDir Path tmp) throws Exception {
        pack(tmp);
        Files.writeString(tmp.resolve("shaders/shaders.properties"),
            "#ifdef NOPE\ntexture.noise=tex/noise.png\n#endif\n#ifndef NOPE\ntexture.deferred.colortex3=tex/clouds.png\n#endif\n",
            StandardCharsets.UTF_8);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertNull(pack.textures().noise(), "the line is in a dead branch");
            assertEquals(Set.of(3), pack.textures().forStage("deferred").keySet());
            assertSame(pack.textures(), PackCompiler.compile(pack, (source, stage, name) -> java.util.Optional.empty()).textures());
        }
    }

    @Test
    void aPackWithoutShadersPropertiesHasNoTextures(@TempDir Path tmp) throws Exception {
        pack(tmp);
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertNull(pack.textures().noise());
            assertTrue(pack.textures().forStage("composite").isEmpty());
            assertTrue(files.readBytes("shaders/nope.png").isEmpty());
            assertTrue(files.readBytes("../outside").isEmpty());
        }
    }
}
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `PackTextures`, `readBytes`, `textures`.

- [ ] **Step 3: Implement**

`PackFiles.java`, add next to `read`:

```java
    /** A file's bytes, or nothing when it does not exist inside the pack. Not passed through the text transform. */
    public Optional<byte[]> readBytes(String path) throws IOException {
        Path p = root.resolve(path).normalize();
        if (!p.startsWith(root) || !Files.isRegularFile(p)) {
            return Optional.empty();
        }
        return Optional.of(Files.readAllBytes(p));
    }
```

`PackTextures.java`:

```java
package dev.afterglow.core;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The textures a pack supplies through shaders.properties: its noise texture, and textures that stand in for a
 * colour buffer while one stage's programs read it. Core holds the PNG bytes; decoding is the mod's job.
 */
public record PackTextures(Texture noise, Map<String, Map<Integer, Texture>> byStage, List<String> warnings) {
    public record Texture(String path, byte[] png) {}

    public static final PackTextures NONE = new PackTextures(null, Map.of(), List.of());

    private static final Pattern LINE = Pattern.compile("^(texture|customTexture)\\.([\\w.]+)\\s*=\\s*(.*)$");
    private static final Set<String> STAGES = Set.of("deferred", "composite");
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A};

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static PackTextures parse(String properties, PackFiles files) throws IOException {
        Texture noise = null;
        Map<String, Map<Integer, Texture>> byStage = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String where = "shaders.properties:" + (i + 1) + ": ";
            String key = m.group(2);
            if (m.group(1).equals("customTexture")) {
                warnings.add(where + "customTexture." + key + " is not supported yet");
                continue;
            }
            String stage = null;
            int buffer = -1;
            if (!key.equals("noise")) {
                int dot = key.indexOf('.');
                stage = dot < 0 ? key : key.substring(0, dot);
                String name = dot < 0 ? "" : key.substring(dot + 1);
                if (!STAGES.contains(stage)) {
                    warnings.add(where + "textures for the " + stage + " stage are not supported yet");
                    continue;
                }
                buffer = SamplerNames.resolve(name);
                if (buffer < 0) {
                    warnings.add(where + name + " is not a colour buffer a texture can replace");
                    continue;
                }
            }
            String value = m.group(3).strip();
            if (value.isEmpty() || value.split("\\s+").length > 1) {
                warnings.add(where + "raw textures and textures with parameters are not supported yet");
                continue;
            }
            Optional<String> path = insideShaders(value);
            if (path.isEmpty()) {
                warnings.add(where + "texture path leaves the shaders folder: " + value);
                continue;
            }
            Optional<byte[]> bytes = files.readBytes(path.get());
            if (bytes.isEmpty()) {
                warnings.add(where + "texture file not found: " + path.get());
                continue;
            }
            if (!isPng(bytes.get())) {
                warnings.add(where + path.get() + " is not a PNG file");
                continue;
            }
            Texture texture = new Texture(path.get(), bytes.get());
            if (stage == null) {
                noise = texture;
            } else {
                byStage.computeIfAbsent(stage, k -> new HashMap<>()).put(buffer, texture);
            }
        }
        Map<String, Map<Integer, Texture>> frozen = new HashMap<>();
        byStage.forEach((stage, textures) -> frozen.put(stage, Map.copyOf(textures)));
        return new PackTextures(noise, Map.copyOf(frozen), List.copyOf(warnings));
    }

    /** The textures that replace colour buffers for one stage's programs, by buffer index. */
    public Map<Integer, Texture> forStage(String stage) {
        return byStage.getOrDefault(stage, Map.of());
    }

    /** value relative to shaders/, normalised; nothing when it would leave that folder. */
    private static Optional<String> insideShaders(String value) {
        Deque<String> parts = new ArrayDeque<>();
        for (String part : value.replace('\\', '/').split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return Optional.empty();
                }
                parts.removeLast();
            } else {
                parts.addLast(part);
            }
        }
        return parts.isEmpty() ? Optional.empty() : Optional.of("shaders/" + String.join("/", parts));
    }

    private static boolean isPng(byte[] bytes) {
        if (bytes.length < PNG_SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (bytes[i] != PNG_SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }
}
```

`ShaderPack.java`: add `PackTextures textures` as the last record component (after `String folder`), and add to the comment: `textures are the pack's own noise and stage textures from shaders.properties.`

`ShaderPackLoader.java`:

- Where the options are discovered, keep the properties text in a variable. Replace

```java
        PackOptions options = PackOptions.discover(sources, files.read("shaders/shaders.properties").orElse(null));
```

  with

```java
        String shadersProperties = files.read("shaders/shaders.properties").orElse(null);
        PackOptions options = PackOptions.discover(sources, shadersProperties);
```

- After the `block.properties` section (step 4 in the method) add:

```java
        // 5. The pack's textures, from shaders.properties with its conditionals evaluated the same way.
        PackTextures textures = PackTextures.NONE;
        if (shadersProperties != null) {
            MacroTable macros = new MacroTable(context.macros());
            options.macroValues(accepted).forEach(macros::define);
            Preprocessor.Result result = Preprocessor.process(shadersProperties, macros, "shaders/shaders.properties");
            warnings.addAll(result.warnings());
            textures = PackTextures.parse(result.text(), files);
            warnings.addAll(textures.warnings());
        }
```

- Add `, textures` as the last argument of `new ShaderPack(...)`.

`PackCompiler.java`: add `PackTextures textures` as the last component of `CompiledPack`, with the comment line `textures are passed through from the pack unchanged.`, and pass `pack.textures()` as the last argument of `new CompiledPack(...)`.

`PackSurvey.java`: add `, PackTextures.NONE` as the last argument of its `new ShaderPack(...)`.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`, 192 + 4 = 196 tests.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Read a pack's noise and stage textures from shaders.properties"
```

---

### Task 4: Sampler slots, gl_Fog and the uniform list

**Files:**
- Modify: `core/src/main/java/dev/afterglow/core/SamplerNames.java`, `GlslRewriter.java`, `UniformLayout.java`, `FrameInputs.java`, `FrameState.java`, `FrameStates.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (the `new FrameInputs(...)` call only, so the mod still compiles)
- Test: `core/src/test/java/dev/afterglow/core/PassDirectivesTest.java`, `GlslRewriterTest.java`, `PackCompilerTest.java`, `UniformLayoutTest.java`, `FrameStatesTest.java`

**Interfaces:**
- Produces:
  - `SamplerNames.DEPTH_NO_TRANSLUCENTS = -3` (`depthtex1`, `depthtex2`), `SamplerNames.NOISE = -4` (`noisetex`). `DEPTH` stays `-1` (`depthtex0`, `gdepthtex`), `UNSUPPORTED` stays `-2`.
  - `FrameInputs(int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation, Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater, int frameCounter, float frameTime, float frameTimeCounter, float fogStart, float fogEnd, Vector3fc fogColor, int eyeBlockLight, int eyeSkyLight, float screenBrightness, float cloudHeight)`. `fogColor` may be `null` ("not known": the old daylight approximation is used). Light values are 0 to 240.
  - `FrameState` gains, after its existing components: `float fogStart, float fogEnd, float screenBrightness, float cloudHeight, Vector2ic eyeBrightness, Vector2fc eyeBrightnessSmoothExact, float rainFactor, float eyeBrightnessM, float eyeBrightnessM2, float caveLight, float frameTimeSmooth`, and the methods `fogScale()`, `eyeBrightnessSmooth()` (`Vector2i`), `isEyeInCave()`.
  - The uniform block gains the uniforms in this plan's table. A program that uses `gl_Fog` uses the uniform block.

- [ ] **Step 1: Write the failing tests**

In `PassDirectivesTest.java`, replace the line `assertEquals(SamplerNames.DEPTH, SamplerNames.resolve("depthtex1"));` with:

```java
        assertEquals(SamplerNames.DEPTH, SamplerNames.resolve("depthtex0"));
        assertEquals(SamplerNames.DEPTH_NO_TRANSLUCENTS, SamplerNames.resolve("depthtex1"));
        assertEquals(SamplerNames.DEPTH_NO_TRANSLUCENTS, SamplerNames.resolve("depthtex2"));
        assertEquals(SamplerNames.NOISE, SamplerNames.resolve("noisetex"));
```

Add to `GlslRewriterTest.java`:

```java
    static final String FOGGY = "#version 120\nvoid main() {\n"
        + "  float f = (10.0 - gl_Fog.start) * gl_Fog.scale;\n"
        + "  gl_FragColor = vec4(gl_Fog.color.rgb * f, gl_Fog.density + gl_Fog.end);\n}\n";

    @Test
    void glFogBecomesAStructBuiltFromTheUniformBlock() throws Exception {
        Result r = frag(FOGGY);
        assertTrue(r.usesUniformBlock(), "the fog values live in the block");
        assertFalse(body(r).contains("gl_Fog"));
        assertTrue(body(r).contains("afterglow_Fog.start"));
        assertTrue(r.source().contains("struct afterglow_FogParameters"));
        assertTrue(r.source().contains("afterglow_u_fogStart"));
        assertEquals(FOGGY.split("\n", -1).length, body(r).split("\n", -1).length, "line count is unchanged");
    }

    @Test
    void programsWithoutGlFogGetNoFogCode() throws Exception {
        Result r = frag("#version 120\nvoid main() { gl_FragColor = vec4(1.0); }\n");
        assertFalse(r.source().contains("afterglow_FogParameters"));
        assertFalse(r.usesUniformBlock());
    }
```

If `body(r)` is one line longer or shorter than the input because of how the existing header ends, compare instead with the result for the same source with `gl_Fog.start` replaced by `1.0`: the two bodies must have the same number of lines.

Add to `PackCompilerTest.java`:

```java
    @Test
    void aProgramUsingGlFogCompilesAndAnUnknownMemberIsACompilerError() throws Exception {
        String fog = "#version 120\nvoid main() {\n  gl_FragColor = vec4(gl_Fog.color.rgb, (gl_Fog.end - gl_Fog.start) * gl_Fog.scale * gl_Fog.density);\n}\n";
        assertEquals(Optional.empty(),
            validator.validate(GlslRewriter.rewrite(fog, GlslRewriter.Stage.FRAGMENT, 1).source(), GlslRewriter.Stage.FRAGMENT, "fog"));
        String bad = "#version 120\nvoid main() {\n  gl_FragColor = vec4(gl_Fog.nope);\n}\n";
        Optional<String> error =
            validator.validate(GlslRewriter.rewrite(bad, GlslRewriter.Stage.FRAGMENT, 1).source(), GlslRewriter.Stage.FRAGMENT, "bad");
        assertTrue(error.isPresent() && error.get().contains(":3:"), error.toString());
    }

    @Test
    void theListedUniformsCompileWithTheirPackTypes() throws Exception {
        String src = "#version 120\nuniform ivec2 eyeBrightness;\nuniform ivec2 eyeBrightnessSmooth;\n"
            + "uniform float screenBrightness, cloudHeight, rainFactor, eyeBrightnessM, eyeBrightnessM2, isEyeInCave;\n"
            + "uniform float frameTimeSmooth, framemod2, framemod4, framemod8, framemod600, fogStart, fogEnd, fogDensity;\n"
            + "void main() {\n"
            + "  float a = float(eyeBrightness.y + eyeBrightnessSmooth.x) + screenBrightness + cloudHeight + rainFactor;\n"
            + "  float b = eyeBrightnessM + eyeBrightnessM2 + isEyeInCave + frameTimeSmooth + framemod2 + framemod4;\n"
            + "  gl_FragColor = vec4(a, b, framemod8 + framemod600, fogStart + fogEnd + fogDensity);\n}\n";
        GlslRewriter.Result r = GlslRewriter.rewrite(src, GlslRewriter.Stage.FRAGMENT, 1);
        assertTrue(r.unknownUniforms().isEmpty(), r.unknownUniforms().toString());
        assertEquals(Optional.empty(), validator.validate(r.source(), GlslRewriter.Stage.FRAGMENT, "uniforms"));
    }
```

In `UniformLayoutTest.java`:

- Replace `sample()` with:

```java
    static FrameState sample() {
        Vector3f v = new Vector3f(1, 2, 3);
        Matrix4f m = new Matrix4f().translation(7, 8, 9);
        return new FrameState(1920f, 1080f, 1920f / 1080f, 0.05f, 256f, 42, 0.016f, 12.5f, 6000, 3, 0.25f, 0.5f, 1,
            64f, 0.25f, new Vector3f(10, 20, 30), v, v, v, v, v, v, v, m, m, m, m, m, m,
            8f, 136f, 0.75f, 192f, new Vector2i(32, 240), new Vector2f(31.6f, 200.4f), 0.4f, 0.9f, 1f, 0.25f, 0.02f);
    }
```

  with the imports `org.joml.Vector2f` and `org.joml.Vector2i`.

- In `offsetsFollowStd140`, replace `assertEquals(576, l.size());` with:

```java
        assertEquals(576, l.offsetOf("fogStart"), "new members follow the old ones: no existing offset moves");
        assertEquals(588, l.offsetOf("fogScale"));
        assertEquals(632, l.offsetOf("framemod600"));
        assertEquals(640, l.offsetOf("eyeBrightness"), "ivec2 aligns to 8");
        assertEquals(648, l.offsetOf("eyeBrightnessSmooth"));
        assertEquals(656, l.size());
```

- Add:

```java
    @Test
    void writesTheSliceFiveUniforms() {
        UniformLayout l = UniformLayout.STANDARD;
        ByteBuffer buf = ByteBuffer.allocate(l.size()).order(ByteOrder.LITTLE_ENDIAN);
        l.write(sample(), buf);
        assertEquals(8f, buf.getFloat(l.offsetOf("fogStart")));
        assertEquals(136f, buf.getFloat(l.offsetOf("fogEnd")));
        assertEquals(1f, buf.getFloat(l.offsetOf("fogDensity")));
        assertEquals(1f / 128f, buf.getFloat(l.offsetOf("fogScale")), 1e-7f);
        assertEquals(0.75f, buf.getFloat(l.offsetOf("screenBrightness")));
        assertEquals(192f, buf.getFloat(l.offsetOf("cloudHeight")));
        assertEquals(0.4f, buf.getFloat(l.offsetOf("rainFactor")));
        assertEquals(0.9f, buf.getFloat(l.offsetOf("eyeBrightnessM")));
        assertEquals(1f, buf.getFloat(l.offsetOf("eyeBrightnessM2")));
        // isEyeInWater is 1 in the sample, so the eye is never "in a cave".
        assertEquals(0f, buf.getFloat(l.offsetOf("isEyeInCave")));
        assertEquals(0.02f, buf.getFloat(l.offsetOf("frameTimeSmooth")));
        assertEquals(0f, buf.getFloat(l.offsetOf("framemod2")));
        assertEquals(2f, buf.getFloat(l.offsetOf("framemod4")));
        assertEquals(2f, buf.getFloat(l.offsetOf("framemod8")));
        assertEquals(42f, buf.getFloat(l.offsetOf("framemod600")));
        assertEquals(32, buf.getInt(l.offsetOf("eyeBrightness")));
        assertEquals(240, buf.getInt(l.offsetOf("eyeBrightness") + 4));
        assertEquals(32, buf.getInt(l.offsetOf("eyeBrightnessSmooth")), "31.6 rounds to 32");
        assertEquals(200, buf.getInt(l.offsetOf("eyeBrightnessSmooth") + 4));
        assertTrue(l.glslBlock().contains("    ivec2 afterglow_u_eyeBrightness;\n"));
    }
```

In `FrameStatesTest.java`:

- Replace the helper `inputs(Vector3f camera, int frame)` with:

```java
    static FrameInputs inputs(Vector3f camera, int frame) {
        return inputs(camera, frame, 0.016f, 240, null);
    }

    static FrameInputs inputs(Vector3f camera, int frame, float frameTime, int skyLight, Vector3f fogColor) {
        Matrix4f vanilla = new Matrix4f().setPerspective(FOV, ASPECT, 256f, 0.05f, true);
        return new FrameInputs(1920, 1080, vanilla, true, new Matrix4f().rotateY(1f), camera, 256f, 30000L, 0.5f, 0,
            frame, frameTime, 2f, 8f, 136f, fogColor, 32, skyLight, 0.75f, 192f);
    }
```

  The old helper passed `1` for `eyeInWater`; this one passes `0`. If an existing assertion in this file expects `isEyeInWater()` to be `1`, change that expectation to `0`.

- Add (with imports `org.joml.Vector2i`):

```java
    @Test
    void fogLightAndBrightnessInputsReachTheState() {
        FrameState s = FrameStates.compute(inputs(new Vector3f(1, 64, 3), 7), null);
        assertEquals(8f, s.fogStart());
        assertEquals(136f, s.fogEnd());
        assertEquals(1f / 128f, s.fogScale(), 1e-7f);
        assertEquals(0.75f, s.screenBrightness());
        assertEquals(192f, s.cloudHeight());
        assertEquals(new Vector2i(32, 240), new Vector2i(s.eyeBrightness()));
        // The first frame has nothing to ease from: every smoothed value starts at its target.
        assertEquals(new Vector2i(32, 240), s.eyeBrightnessSmooth());
        assertEquals(1f, s.eyeBrightnessM(), 1e-6f);
        assertEquals(1f, s.eyeBrightnessM2(), 1e-6f);
        assertEquals(0.5f, s.rainFactor(), 1e-6f);
        assertEquals(0.016f, s.frameTimeSmooth(), 1e-6f);
        assertEquals(0f, s.isEyeInCave(), 1e-6f, "above y 5 the cave test reads full light");
    }

    @Test
    void smoothedValuesEaseTowardsTheirTargetAndNeverPastIt() {
        Vector3f camera = new Vector3f(1, 64, 3);
        FrameState bright = FrameStates.compute(inputs(camera, 0), null);
        // One second later the sky light has dropped to nothing.
        FrameState s = FrameStates.compute(inputs(camera, 1, 1f, 0, null), bright);
        assertEquals(new Vector2i(32, 0), new Vector2i(s.eyeBrightness()), "the raw value changes at once");
        assertEquals((float) Math.exp(-1.0 / 5.0), s.eyeBrightnessM(), 1e-4f, "one second into a five second fade");
        assertEquals((float) Math.exp(-1.0 / 2.0), s.eyeBrightnessM2(), 1e-4f, "one second into a two second fade");
        int smoothSky = s.eyeBrightnessSmooth().y();
        assertTrue(smoothSky > 0 && smoothSky < 240, "between the old and the new value: " + smoothSky);
        FrameState later = s;
        for (int i = 0; i < 200; i++) {
            later = FrameStates.compute(inputs(camera, 2 + i, 1f, 0, null), later);
            assertTrue(later.eyeBrightnessM() >= 0f);
        }
        assertEquals(0f, later.eyeBrightnessM(), 1e-4f);
        assertEquals(0, later.eyeBrightnessSmooth().y());
    }

    @Test
    void theEyeIsInACaveOnlyWhenLowDarkAndOutOfWater() {
        FrameState dark = FrameStates.compute(inputs(new Vector3f(1, 2, 3), 0, 0.016f, 0, null), null);
        assertEquals(1f, dark.isEyeInCave(), 1e-6f);
        FrameState lit = FrameStates.compute(inputs(new Vector3f(1, 2, 3), 0, 0.016f, 240, null), null);
        assertEquals(0f, lit.isEyeInCave(), 1e-6f);
    }

    @Test
    void theGameFogColourReplacesTheDaylightApproximation() {
        Vector3f camera = new Vector3f(1, 64, 3);
        FrameState approximated = FrameStates.compute(inputs(camera, 0), null);
        FrameState real = FrameStates.compute(inputs(camera, 0, 0.016f, 240, new Vector3f(0.1f, 0.2f, 0.3f)), null);
        assertTrue(new Vector3f(real.fogColor()).equals(new Vector3f(0.1f, 0.2f, 0.3f), 1e-6f));
        assertFalse(new Vector3f(approximated.fogColor()).equals(new Vector3f(0.1f, 0.2f, 0.3f), 1e-3f));
        assertTrue(new Vector3f(real.skyColor()).equals(new Vector3f(approximated.skyColor()), 1e-6f), "skyColor is not changed");
    }
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./gradlew :core:test`
Expected: compilation fails with "cannot find symbol" for `DEPTH_NO_TRANSLUCENTS`, `NOISE`, the new `FrameInputs` and `FrameState` constructors and accessors.

- [ ] **Step 3: Implement**

`SamplerNames.java`: replace the two constants and the `NAMES` map with:

```java
    /** The scene's depth at the end of the level. */
    public static final int DEPTH = -1;
    public static final int UNSUPPORTED = -2;
    /** The scene's depth before translucent geometry, when a deferred stage captured it; otherwise as DEPTH. */
    public static final int DEPTH_NO_TRANSLUCENTS = -3;
    /** The pack's noise texture from shaders.properties. */
    public static final int NOISE = -4;

    private static final Map<String, Integer> NAMES = Map.ofEntries(
        Map.entry("gcolor", 0), Map.entry("gdepth", 1), Map.entry("gnormal", 2), Map.entry("composite", 3),
        Map.entry("gaux1", 4), Map.entry("gaux2", 5), Map.entry("gaux3", 6), Map.entry("gaux4", 7),
        Map.entry("depthtex0", DEPTH), Map.entry("gdepthtex", DEPTH),
        Map.entry("depthtex1", DEPTH_NO_TRANSLUCENTS), Map.entry("depthtex2", DEPTH_NO_TRANSLUCENTS),
        Map.entry("noisetex", NOISE));
```

`FrameInputs.java`:

```java
package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector3fc;

/**
 * What the mod reads from the game for one frame. fogColor is null when the game's fog colour is not known.
 * eyeBlockLight and eyeSkyLight are the light levels at the camera, scaled to 0..240 as packs expect.
 */
public record FrameInputs(
    int width, int height, Matrix4fc vanillaProjection, boolean zZeroToOne, Matrix4fc viewRotation,
    Vector3fc cameraPosition, float far, long dayTime, float rain, int eyeInWater,
    int frameCounter, float frameTime, float frameTimeCounter,
    float fogStart, float fogEnd, Vector3fc fogColor, int eyeBlockLight, int eyeSkyLight,
    float screenBrightness, float cloudHeight) {}
```

`FrameState.java`:

```java
package dev.afterglow.core;

import org.joml.Matrix4fc;
import org.joml.Vector2fc;
import org.joml.Vector2i;
import org.joml.Vector2ic;
import org.joml.Vector3fc;

/**
 * Everything the uniform block is written from. eyeBrightnessSmoothExact and caveLight are eased values kept
 * unrounded so that easing does not stall; rainFactor, eyeBrightnessM, eyeBrightnessM2, caveLight and
 * frameTimeSmooth are custom uniforms of Complementary Reimagined, provided by name (see FrameStates).
 */
public record FrameState(
    float viewWidth, float viewHeight, float aspectRatio, float near, float far,
    int frameCounter, float frameTime, float frameTimeCounter,
    int worldTime, int worldDay, float rainStrength, float wetness, int isEyeInWater,
    float eyeAltitude, float sunAngle,
    Vector3fc cameraPosition, Vector3fc previousCameraPosition,
    Vector3fc sunPosition, Vector3fc moonPosition, Vector3fc shadowLightPosition, Vector3fc upPosition,
    Vector3fc fogColor, Vector3fc skyColor,
    Matrix4fc gbufferModelView, Matrix4fc gbufferModelViewInverse, Matrix4fc gbufferPreviousModelView,
    Matrix4fc gbufferProjection, Matrix4fc gbufferProjectionInverse, Matrix4fc gbufferPreviousProjection,
    float fogStart, float fogEnd, float screenBrightness, float cloudHeight,
    Vector2ic eyeBrightness, Vector2fc eyeBrightnessSmoothExact,
    float rainFactor, float eyeBrightnessM, float eyeBrightnessM2, float caveLight, float frameTimeSmooth) {

    /** gl_Fog.scale: 1 / (end - start), and 0 when there is no distance between them. */
    public float fogScale() {
        return fogEnd == fogStart ? 0f : 1f / (fogEnd - fogStart);
    }

    public Vector2i eyeBrightnessSmooth() {
        return new Vector2i(Math.round(eyeBrightnessSmoothExact.x()), Math.round(eyeBrightnessSmoothExact.y()));
    }

    /** Complementary: if(isEyeInWater == 0, 1.0 - smooth(202, if(eyeAltitude < 5.0, eyeBrightness.y / 240.0, 1.0), 6, 12), 0.0) */
    public float isEyeInCave() {
        return isEyeInWater == 0 ? 1f - caveLight : 0f;
    }
}
```

`FrameStates.java`: replace `compute` and add `ease`:

```java
    public static FrameState compute(FrameInputs in, FrameState previous) {
        DepthConvention convention = DepthConvention.detect(in.vanillaProjection(), in.zZeroToOne());
        Matrix4f projection = convention.toLegacyProjection(in.vanillaProjection(), new Matrix4f());
        Matrix4f modelView = new Matrix4f(in.viewRotation());
        Vector3f camera = new Vector3f(in.cameraPosition());

        float angle = Celestial.celestialAngle(in.dayTime());
        float sunAngle = Celestial.sunAngle(angle);
        Vector3f sun = Celestial.sunDirection(modelView, angle, new Vector3f());
        Vector3f moon = new Vector3f(sun).negate();
        Vector3f up = modelView.transformDirection(new Vector3f(0, 100, 0));
        float daylight = Math.clamp((float) Math.cos(angle * Math.PI * 2) * 2f + 0.5f, 0f, 1f);
        Vector3f fogColor = in.fogColor() != null ? new Vector3f(in.fogColor())
            : new Vector3f(0.75f, 0.85f, 1.0f).mul(daylight);

        // Eased values. The fade times are the ones Complementary gives OptiFine's smooth(id, value, up, down),
        // read as time constants in seconds; eyeBrightnessSmooth has no documented time and uses one second.
        float dt = in.frameTime();
        float sky = in.eyeSkyLight() / 240f;
        Vector2f smoothLight = previous == null ? new Vector2f(in.eyeBlockLight(), in.eyeSkyLight())
            : new Vector2f(ease(previous.eyeBrightnessSmoothExact().x(), in.eyeBlockLight(), dt, 1f, 1f),
                ease(previous.eyeBrightnessSmoothExact().y(), in.eyeSkyLight(), dt, 1f, 1f));
        float caveTarget = camera.y < 5f ? sky : 1f;
        float skyFull = in.eyeSkyLight() > 239 ? 1f : 0f;

        return new FrameState(
            in.width(), in.height(), (float) in.width() / in.height(),
            projection.m32() / (projection.m22() - 1f), in.far(),
            in.frameCounter(), in.frameTime(), in.frameTimeCounter(),
            (int) Math.floorMod(in.dayTime(), 24000L), (int) Math.floorDiv(in.dayTime(), 24000L),
            in.rain(), in.rain(), in.eyeInWater(), camera.y, sunAngle,
            camera, previous == null ? camera : previous.cameraPosition(),
            sun, moon, sunAngle < 0.5f ? sun : moon, up,
            fogColor, new Vector3f(0.47f, 0.65f, 1.0f).mul(daylight),
            modelView, modelView.invert(new Matrix4f()),
            previous == null ? modelView : previous.gbufferModelView(),
            projection, projection.invert(new Matrix4f()),
            previous == null ? projection : previous.gbufferProjection(),
            in.fogStart(), in.fogEnd(), in.screenBrightness(), in.cloudHeight(),
            new Vector2i(in.eyeBlockLight(), in.eyeSkyLight()), smoothLight,
            previous == null ? in.rain() : ease(previous.rainFactor(), in.rain(), dt, 3f, 3f),
            previous == null ? sky : ease(previous.eyeBrightnessM(), sky, dt, 5f, 5f),
            previous == null ? skyFull : ease(previous.eyeBrightnessM2(), skyFull, dt, 2f, 2f),
            previous == null ? caveTarget : ease(previous.caveLight(), caveTarget, dt, 6f, 12f),
            previous == null ? dt : ease(previous.frameTimeSmooth(), dt, dt, 5f, 5f));
    }

    /** Moves previous towards target with time constant up (when rising) or down (when falling); never past it. */
    static float ease(float previous, float target, float dt, float up, float down) {
        float tau = target > previous ? up : down;
        return previous + (target - previous) * (1f - (float) Math.exp(-Math.max(dt, 0f) / tau));
    }
```

  with the imports `org.joml.Vector2f` and `org.joml.Vector2i`.

`UniformLayout.java`:

- Add the type: change the enum's constants line to `FLOAT("float", 4, 4), INT("int", 4, 4), IVEC2("ivec2", 8, 8), VEC3("vec3", 12, 16), MAT4("mat4", 64, 16);`.
- In the constructor, after the last existing `add(...)` (`gbufferPreviousProjection`), add:

```java
        // Slice 5. Appended, so no earlier member moves.
        add("fogStart", Type.FLOAT, FrameState::fogStart);
        add("fogEnd", Type.FLOAT, FrameState::fogEnd);
        // The fixed-function default: the game has no exponential fog density to report.
        add("fogDensity", Type.FLOAT, state -> 1f);
        add("fogScale", Type.FLOAT, FrameState::fogScale);
        add("screenBrightness", Type.FLOAT, FrameState::screenBrightness);
        add("cloudHeight", Type.FLOAT, FrameState::cloudHeight);
        add("rainFactor", Type.FLOAT, FrameState::rainFactor);
        add("eyeBrightnessM", Type.FLOAT, FrameState::eyeBrightnessM);
        add("eyeBrightnessM2", Type.FLOAT, FrameState::eyeBrightnessM2);
        add("isEyeInCave", Type.FLOAT, FrameState::isEyeInCave);
        add("frameTimeSmooth", Type.FLOAT, FrameState::frameTimeSmooth);
        add("framemod2", Type.FLOAT, state -> (float) (state.frameCounter() % 2));
        add("framemod4", Type.FLOAT, state -> (float) (state.frameCounter() % 4));
        add("framemod8", Type.FLOAT, state -> (float) (state.frameCounter() % 8));
        add("framemod600", Type.FLOAT, state -> (float) (state.frameCounter() % 600));
        add("eyeBrightness", Type.IVEC2, FrameState::eyeBrightness);
        add("eyeBrightnessSmooth", Type.IVEC2, FrameState::eyeBrightnessSmooth);
```

- In `write`, add the case (with the import `org.joml.Vector2ic`):

```java
                case IVEC2 -> {
                    Vector2ic v = (Vector2ic) value;
                    buffer.putInt(f.offset(), v.x());
                    buffer.putInt(f.offset() + 4, v.y());
                }
```

`GlslRewriter.java`:

- Add `Map.entry("gl_Fog", "afterglow_Fog")` to the `COMMON` map.
- Add the constant:

```java
    /** gl_Fog as packs use it, rebuilt from the uniform block wherever it is named. */
    private static final String FOG_PRELUDE =
        "struct afterglow_FogParameters { vec4 color; float density; float start; float end; float scale; };\n"
        + "#define afterglow_Fog afterglow_FogParameters(vec4(" + UniformLayout.MEMBER_PREFIX + "fogColor, 1.0), "
        + UniformLayout.MEMBER_PREFIX + "fogDensity, " + UniformLayout.MEMBER_PREFIX + "fogStart, "
        + UniformLayout.MEMBER_PREFIX + "fogEnd, " + UniformLayout.MEMBER_PREFIX + "fogScale)\n";
```

- After the loop that sets `usesBlock` from `blockMembers`, add:

```java
        boolean usesFog = uses.containsKey("afterglow_Fog");
        usesBlock |= usesFog;
```

- In the header, directly after the `if (usesBlock) { ... }` block that appends `glslBlock()` and the member defines, add:

```java
        if (usesFog) {
            header.append(FOG_PRELUDE);
        }
```

  The header ends with `#line 1`, so these lines do not move the pack's line numbers.

`src/main/java/dev/afterglow/mod/PassRunner.java`: so the mod compiles until Task 6 fills the values in, extend the `new FrameInputs(...)` call in `readInputs` with placeholders that keep today's behaviour. After `(float) ((now - startNanos) / 1.0e9 % 3600.0)` add the arguments:

```java
            0f, camera.depthFar, null, 0, 240, 0.5f, 192f
```

  (and move the closing `);` after them). Task 6 replaces these with values read from the game.

- [ ] **Step 4: Run the tests to verify they pass**

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`, 196 + 2 + 2 + 1 + 4 = 205 tests.
If `PackCompilerTest` or `GbufferCompileTest` cases that compare a whole uniform block or its size fail, they are comparing against `UniformLayout.STANDARD` and must pass unchanged; a failure means an existing offset moved, which is a bug in the `add` order.

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "Add gl_Fog, the noise and pre-translucent depth slots, and the slice 5 uniforms"
```

---

### Task 5: The deferred test pack

**Files:**
- Create: `testpacks/afterglow-deferred-test/` (files below)
- Test: `core/src/test/java/dev/afterglow/core/DeferredPackTest.java`

**Interfaces:**
- Consumes: everything from Tasks 2 to 4.

- [ ] **Step 1: Write the pack**

`testpacks/afterglow-deferred-test/make-textures.py` (kept in the repository so the two PNGs can be regenerated):

```python
"""Writes the two textures of the deferred test pack. Run from this folder: python make-textures.py"""
import os
import struct
import zlib


def png(path, size, pixel):
    rows = b''.join(b'\x00' + b''.join(bytes(pixel(x, y)) for x in range(size)) for y in range(size))

    def chunk(kind, data):
        body = kind + data
        return struct.pack('>I', len(data)) + body + struct.pack('>I', zlib.crc32(body) & 0xFFFFFFFF)

    header = struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as f:
        f.write(b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header) + chunk(b'IDAT', zlib.compress(rows)) + chunk(b'IEND', b''))


def noise(x, y):
    # A fixed hash: the same file every time.
    v = (x * 73856093 ^ y * 19349663 ^ (x * y) * 83492791) & 0xFF
    return (v, (v * 7) & 0xFF, (v * 13) & 0xFF, 255)


def stripes(x, y):
    return (255, 200, 0, 255) if (x // 4) % 2 == 0 else (0, 60, 255, 255)


png('shaders/tex/noise.png', 16, noise)
png('shaders/tex/stripes.png', 16, stripes)
```

Run it once:

```bash
cd testpacks/afterglow-deferred-test && python make-textures.py && cd ../..
```

Expected: `shaders/tex/noise.png` and `shaders/tex/stripes.png` exist, each under 1 KB.

`testpacks/afterglow-deferred-test/shaders/shaders.properties`:

```properties
# The pack's noise texture, and a texture that stands in for colortex4 while composite programs read it.
texture.noise=tex/noise.png
texture.composite.colortex4=tex/stripes.png
```

`testpacks/afterglow-deferred-test/shaders/deferred.fsh`:

```glsl
#version 120
// Runs after opaque geometry and before translucent geometry: solid blocks turn red, water and glass do not.
uniform sampler2D colortex0;
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;
    gl_FragData[0] = vec4(color * vec3(1.0, 0.45, 0.45), 1.0);
}
```

`testpacks/afterglow-deferred-test/shaders/composite.fsh`:

```glsl
#version 120
uniform sampler2D colortex0;
uniform sampler2D colortex4;
uniform sampler2D noisetex;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;

    // depthtex1 is the scene without translucent geometry: where the two differ, something translucent is in front.
    float translucent = texture2D(depthtex1, texcoord).r - texture2D(depthtex0, texcoord).r;
    color += vec3(0.0, 0.0, clamp(translucent * 400.0, 0.0, 0.6));

    // A strip along the top: the noise texture, the stage texture, and the fog state.
    if (texcoord.y > 0.9) {
        if (texcoord.x < 0.33) {
            color = texture2D(noisetex, texcoord * 6.0).rgb;
        } else if (texcoord.x < 0.66) {
            color = texture2D(colortex4, texcoord * 6.0).rgb;
        } else {
            color = vec3(clamp((gl_Fog.end - gl_Fog.start) / 512.0, 0.0, 1.0), gl_Fog.color.g,
                         clamp(gl_Fog.scale * 100.0, 0.0, 1.0));
        }
    }
    gl_FragData[0] = vec4(color, 1.0);
}
```

- [ ] **Step 2: Write the failing test**

`core/src/test/java/dev/afterglow/core/DeferredPackTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.PackCompiler.CompiledPack;
import dev.afterglow.core.PackCompiler.CompiledProgram;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DeferredPackTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-deferred-test");

    @Test
    void theDeferredTestPackLoadsAndCompilesWithItsTextures() throws Exception {
        try (PackFiles files = PackFiles.open(PACK); ShadercValidator validator = new ShadercValidator()) {
            ShaderPack pack = ShaderPackLoader.load("p", files,
                new LoadContext("minecraft:overworld", Map.of(), Map.of("MC_VERSION", "260300")));
            assertTrue(pack.warnings().isEmpty(), pack.warnings().toString());
            assertEquals("shaders/tex/noise.png", pack.textures().noise().path());
            assertTrue(pack.textures().noise().png().length > 50, "a real PNG, not an empty file");
            assertEquals(Set.of(4), pack.textures().forStage("composite").keySet());

            CompiledPack compiled = PackCompiler.compile(pack, validator);
            assertEquals(1, compiled.deferredPrograms().size());
            assertEquals(1, compiled.programs().size());
            CompiledProgram deferred = compiled.deferredPrograms().get(0);
            assertEquals("deferred", deferred.name());
            assertEquals(List.of("colortex0"), deferred.samplers());
            CompiledProgram composite = compiled.programs().get(0);
            assertEquals(List.of("colortex0", "colortex4", "noisetex", "depthtex0", "depthtex1"), composite.samplers());
            assertTrue(composite.usesUniformBlock(), "it reads gl_Fog");
            assertTrue(compiled.unknownUniforms().isEmpty());
        }
    }
}
```

- [ ] **Step 3: Run the test**

Run: `./gradlew :core:test`
Expected: all tests pass (205 + 1 = 206). This task adds no production code: the test pins that Tasks 2 to 4 work together on a real pack layout. If the sampler order differs from the list above, the rewriter reports samplers in declaration order of first use; assert the same five names as a set instead and say so in the commit message.
To see the test fail for the right reason first, run it once before generating the PNGs (Step 1's script): it must fail on `pack.warnings()` naming the missing texture files. Then generate them and run again.

- [ ] **Step 4: Commit**

```bash
git add -A
git commit -m "Add the deferred test pack"
```

---

### Task 6: The mod runs the deferred stage

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java`, `PackManager.java`, `GbufferPass.java`, `mixin/LevelRendererMixin.java`

**Interfaces:**
- Consumes: `CompiledPack.deferredPrograms()`, `CompiledPack.textures()`, `PackTextures.forStage`, `SamplerNames.DEPTH_NO_TRANSLUCENTS`, `SamplerNames.NOISE`, the new `FrameInputs` constructor.
- Produces (mod-internal): `PassRunner.hasDeferred()`, `PassRunner.runDeferred(CameraRenderState)`, `PassRunner.attachExtras(RenderPassDescriptor.Builder, GpuTextureView, boolean clear)`; `PackManager.wantsDeferred()`, `PackManager.runDeferred()`; `GbufferPass.beforeTransparency(RenderPass)`, `GbufferPass.closeMain(RenderPass)`.

How the game draws a frame (read from `LevelRenderer.lambda$addMainPass$0` in 26.3): it opens the main render pass, calls `executeSolid(sections, frame, pass)`, then on the classic path calls `executeClassicTransparency(sections, frame, pass)` with the same pass and closes it; on the "Improved Transparency" path it closes the pass and calls `executeOit(sections, frame)`. A render pass must be closed before another can be opened, so on the classic path the deferred stage needs the main pass split in two.

- [ ] **Step 1: Record a frame-time baseline before changing the mod**

```bash
bash .superpowers/sdd/run4.sh t6-base-terrain vulkan afterglow-terrain-test "Loaded pack|failed" "-Dafterglow.frameTimes=true" 40
```

Wait about a minute with the game window in front, then read the average frame time lines from `.superpowers/sdd/spike/t6-base-terrain.log` (`grep -i "frame time" ...`). Record the last two values. Repeat for `afterglow-test`. These are the "before" numbers for Step 8.

- [ ] **Step 2: Confirm the game APIs**

```bash
JAR=~/.gradle/caches/fabric-loom/26.3/minecraft-client.jar
J="$JAVA_HOME/bin/javap -p -cp $JAR"
$J net.minecraft.client.renderer.LevelRenderer | grep -E "executeClassicTransparency|executeOit\(|lambda\\\$addMainPass\\\$0"
$J com.mojang.blaze3d.systems.RenderSystem | grep -E "bindDefaultUniforms|getSamplerCache"
$J com.mojang.blaze3d.systems.SamplerCache | grep getRepeat
$J com.mojang.blaze3d.platform.NativeImage | grep -E "static .* read\(byte"
$J com.mojang.renderpearl.api.commands.CommandEncoder | grep "writeToTexture"
$J net.minecraft.client.renderer.state.level.CameraRenderState | grep -E "fogData|blockPos"
$J net.minecraft.client.renderer.fog.FogData | grep -E "Start|End|color"
$J net.minecraft.world.level.BlockAndLightGetter | grep getBrightness
$J net.minecraft.client.Options | grep " gamma()"
```

Expected (all confirmed when this plan was written): `executeClassicTransparency(ChunkSectionsToRender, FeatureRenderDispatcher$PreparedFrame, RenderPass)`; `RenderSystem.bindDefaultUniforms(RenderPass)`; `SamplerCache.getRepeat(FilterMode)`; `NativeImage.read(byte[])`; `CommandEncoder.writeToTexture(GpuTexture, NativeImage)`; `CameraRenderState.fogData` (a `FogData`) and `.blockPos`; `FogData.environmentalStart`, `.renderDistanceStart`, `.environmentalEnd`, `.renderDistanceEnd`, `.color` (a `Vector4f`); `getBrightness(LightLayer, BlockPos)`; `Options.gamma()` returning `OptionInstance<Double>`. If a name differs, use the name printed and note it in the commit message.

- [ ] **Step 3: `PassRunner`**

Add imports: `com.mojang.blaze3d.platform.NativeImage`, `dev.afterglow.core.PackTextures`, `java.io.IOException`, `java.util.HashMap`, `java.util.Map`, `net.minecraft.client.renderer.fog.FogData`, `net.minecraft.world.level.LightLayer` (skip any already present).

Add fields next to `depthCopy`:

```java
    private GpuTexture depthPre;
    private GpuTextureView depthPreView;
    /** True from the deferred run to the end of the frame: depthPre then holds the scene without translucents. */
    private boolean depthPreValid;
    private GpuTextureView noiseView;
    /** Stage name -> colour buffer -> the pack texture that programs of that stage read instead of the buffer. */
    private final Map<String, Map<Integer, GpuTextureView>> stageTextures = new HashMap<>();
    private final List<AutoCloseable> packTextureResources = new ArrayList<>();
    private final List<CompiledRenderPipeline> deferredPipelines = new ArrayList<>();
```

In `create`, make the "reads as black" warning cover both stages and say when the noise texture is missing. Replace the `for (CompiledProgram program : pack.programs()) { ... }` loop with:

```java
        for (CompiledProgram program : runner.allPostPrograms()) {
            for (String sampler : program.samplers()) {
                int slot = SamplerNames.resolve(sampler);
                if (slot == SamplerNames.UNSUPPORTED || (slot == SamplerNames.NOISE && runner.noiseView == null)) {
                    AfterglowMod.LOGGER.warn("Program {} samples {}, which Afterglow does not provide{}; it reads as black",
                        program.name(), sampler, slot == SamplerNames.NOISE ? " because the pack has no usable texture.noise" : " yet");
                }
            }
        }
```

Add the helper:

```java
    private List<CompiledProgram> allPostPrograms() {
        List<CompiledProgram> all = new ArrayList<>(pack.deferredPrograms());
        all.addAll(pack.programs());
        return all;
    }

    public boolean hasDeferred() {
        return !pack.deferredPrograms().isEmpty();
    }
```

In `init`:

- The loop that marks `used[...]` iterates `allPostPrograms()` instead of `pack.programs()`.
- Replace the loop that builds `programPipelines` with:

```java
        for (CompiledProgram program : pack.deferredPrograms()) {
            deferredPipelines.add(buildProgramPipeline(program));
        }
        for (CompiledProgram program : pack.programs()) {
            programPipelines.add(buildProgramPipeline(program));
        }
        uploadPackTextures();
```

  and add:

```java
    private CompiledRenderPipeline buildProgramPipeline(CompiledProgram program) throws PackException {
        GpuFormat[] targets = new GpuFormat[program.drawBuffers().length];
        for (int i = 0; i < targets.length; i++) {
            targets[i] = program.isFinal() ? mainFormat : formats[program.drawBuffers()[i]];
        }
        List<String> blocks = program.usesUniformBlock() ? List.of(UniformLayout.BLOCK_NAME) : List.of();
        return buildPipeline("program/" + program.name(), program.vertexSource(), program.fragmentSource(),
            program.samplers(), blocks, targets);
    }

    /** Decodes and uploads the pack's own textures. One that cannot be decoded is a warning and reads as black. */
    private void uploadPackTextures() {
        PackTextures textures = pack.textures();
        if (textures.noise() != null) {
            noiseView = upload(textures.noise());
        }
        for (String stage : List.of("deferred", "composite")) {
            for (Map.Entry<Integer, PackTextures.Texture> entry : textures.forStage(stage).entrySet()) {
                GpuTextureView view = upload(entry.getValue());
                if (view != null) {
                    stageTextures.computeIfAbsent(stage, k -> new HashMap<>()).put(entry.getKey(), view);
                }
            }
        }
    }

    private GpuTextureView upload(PackTextures.Texture source) {
        try (NativeImage image = NativeImage.read(source.png())) {
            GpuTexture texture = device.createTexture("afterglow " + source.path(),
                GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, GpuFormat.RGBA8_UNORM,
                image.getWidth(), image.getHeight(), 1, 1);
            packTextureResources.add(texture);
            device.createCommandEncoder().writeToTexture(texture, image);
            GpuTextureView view = device.createTextureView(texture);
            packTextureResources.add(view);
            return view;
        } catch (IOException | RuntimeException e) {
            AfterglowMod.LOGGER.warn("Pack texture {} could not be read; it reads as black", source.path(), e);
            return null;
        }
    }
```

`attachExtras` gains a parameter, so the pass can be reopened without wiping what opaque geometry wrote:

```java
    /** Adds the pack's extra buffers as attachments 1.. of the main pass, cleared to zero or kept as they are. */
    void attachExtras(RenderPassDescriptor.Builder descriptor, GpuTextureView mainColor, boolean clear) {
        if (mainColor.getWidth(0) != width || mainColor.getHeight(0) != height) {
            throw new IllegalStateException("the main pass target is " + mainColor.getWidth(0) + "x" + mainColor.getHeight(0)
                + " but the pack's buffers are " + width + "x" + height);
        }
        int[] targets = pack.gbufferTargets();
        for (int slot = 1; slot < targets.length; slot++) {
            if (clear) {
                descriptor.withColorAttachment(frontView[targets[slot]], CLEAR_ZERO);
            } else {
                descriptor.withColorAttachment(frontView[targets[slot]]);
            }
        }
    }
```

In `beginFrame`, before `buffersReady = ensureSize();` add `depthPreValid = false;`.

In `ensureSize`, after `depthCopyView = ...` add:

```java
        depthPre = device.createTexture("afterglow depth before translucents", TEXTURE_USAGE, GpuFormat.R32_FLOAT, w, h, 1, 1);
        depthPreView = device.createTextureView(depthPre);
```

In `closeSizedTextures`, after the `depthCopy` lines add:

```java
        closeQuietly(depthPreView);
        closeQuietly(depthPre);
        depthPreView = null;
        depthPre = null;
```

Split `captureDepth` so it can fill either copy. Rename the existing method's body into a private overload and keep the public entry point:

```java
    void captureDepth(CameraRenderState camera) {
        if (ensureSize()) {
            captureDepth(camera, depthCopyView);
        }
    }

    private void captureDepth(CameraRenderState camera, GpuTextureView into) {
        CommandEncoder encoder = device.createCommandEncoder();
        boolean zZeroToOne = device.getDeviceInfo().isZZeroToOne();
        DepthConvention convention = DepthConvention.detect(camera.projectionMatrix, zZeroToOne);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
            data.putFloat(0, convention.depthScale()).putFloat(4, convention.depthOffset()).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        drawPass(encoder, "afterglow depth", depthPipeline, List.of(into), pass -> {
            pass.setUniform("InSampler", mainTarget.getDepthTextureView(), nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });
    }
```

Replace `run()` with a stage runner used by both stages:

```java
    /** The composites and final, at the end of the level. */
    void run() {
        runStage(pack.programs(), programPipelines, "composite", false);
    }

    /** The deferred programs. Called when opaque geometry is complete and translucent geometry not yet drawn. */
    void runDeferred(CameraRenderState camera) {
        if (currentState == null || pack.deferredPrograms().isEmpty() || !ensureSize()) {
            return;
        }
        captureDepth(camera, depthPreView);
        depthPreValid = true;
        runStage(pack.deferredPrograms(), deferredPipelines, "deferred", true);
    }

    private void runStage(List<CompiledProgram> programs, List<CompiledRenderPipeline> pipelines, String stage,
                          boolean deferred) {
        if (currentState == null || programs.isEmpty() || !ensureSize()) {
            return;
        }
        Map<Integer, GpuTextureView> overrides = stageTextures.getOrDefault(stage, Map.of());
        CommandEncoder encoder = device.createCommandEncoder();
        buffer0IsMain = true;
        boolean wroteMain = false;
        for (int p = 0; p < programs.size(); p++) {
            CompiledProgram program = programs.get(p);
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
            drawProgram(encoder, program, pipelines.get(p), targetScratch, overrides, deferred);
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
        // The game goes on drawing into its own target after the deferred stage, and shows it after the composites.
        if (!wroteMain && !buffer0IsMain) {
            blit(encoder, frontView[0], blitToMain, mainTarget.getColorTextureView());
        }
    }
```

`drawProgram` and `bindSamplers` take the stage's overrides and whether this is the deferred stage. Change `drawProgram`'s signature to `(CommandEncoder encoder, CompiledProgram program, CompiledRenderPipeline pipeline, List<GpuTextureView> targets, Map<Integer, GpuTextureView> overrides, boolean deferred)`, change its call `bindSamplers(pass, program);` to `bindSamplers(pass, program, overrides, deferred);`, and replace `bindSamplers` with:

```java
    private void bindSamplers(RenderPass pass, CompiledProgram program, Map<Integer, GpuTextureView> overrides,
                              boolean deferred) {
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        GpuSampler repeat = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
        for (String sampler : program.samplers()) {
            int buffer = SamplerNames.resolve(sampler);
            if (buffer >= 0) {
                GpuTextureView override = overrides.get(buffer);
                if (override != null) {
                    pass.setUniform(sampler, override, repeat);
                } else {
                    pass.setUniform(sampler, buffer == 0 ? colortex0() : frontView[buffer], linear);
                }
            } else if (buffer == SamplerNames.DEPTH) {
                // During the deferred stage the only depth there is, is the one captured for it.
                pass.setUniform(sampler, deferred ? depthPreView : depthCopyView, nearest);
            } else if (buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS) {
                pass.setUniform(sampler, deferred || depthPreValid ? depthPreView : depthCopyView, nearest);
            } else if (buffer == SamplerNames.NOISE && noiseView != null) {
                pass.setUniform(sampler, noiseView, repeat);
            } else {
                pass.setUniform(sampler, blackView, nearest);
            }
        }
    }
```

In `readInputs`, replace the placeholder arguments Task 4 added (`0f, camera.depthFar, null, 0, 240, 0.5f, 192f`) with values from the game. Before the `new FrameInputs(` statement add:

```java
        FogData fog = camera.fogData;
        // The game fades with two fogs at once; the nearer of each pair is what a single linear fog would show.
        float fogStart = fog == null ? 0f : Math.min(fog.environmentalStart, fog.renderDistanceStart);
        float fogEnd = fog == null ? camera.depthFar : Math.min(fog.environmentalEnd, fog.renderDistanceEnd);
        Vector3f fogColor = fog == null || fog.color == null ? null : new Vector3f(fog.color.x, fog.color.y, fog.color.z);
        boolean lit = level != null && camera.blockPos != null;
        int blockLight = lit ? level.getBrightness(LightLayer.BLOCK, camera.blockPos) * 16 : 0;
        int skyLight = lit ? level.getBrightness(LightLayer.SKY, camera.blockPos) * 16 : 240;
        float brightness = Minecraft.getInstance().options.gamma().get().floatValue();
```

  and pass, in place of the placeholders:

```java
            fogStart, fogEnd, fogColor, blockLight, skyLight, brightness,
            // The vanilla overworld cloud level. The game keeps the real one in a render state this code cannot reach.
            192f
```

In `close()`, before `closeQuietly(blackView);` add:

```java
        packTextureResources.forEach(PassRunner::closeQuietly);
        packTextureResources.clear();
        stageTextures.clear();
        noiseView = null;
        deferredPipelines.clear();
```

- [ ] **Step 4: `GbufferPass`**

The main pass is opened here already. It now also remembers how it was opened, so it can be reopened after the deferred stage, and it owns closing whichever pass is current. Replace the class body below the `active` field with:

```java
    /** How the current main pass was opened, kept so it can be reopened after the deferred stage. */
    private static CommandEncoder encoder;
    private static Supplier<String> label;
    private static GpuTextureView color;
    private static GpuTextureView depth;
    /** The pass that replaced vanilla's own after a split; vanilla still holds the one that was closed. */
    private static RenderPass replacement;
    /** True once the close redirect has run: without it a split would leave a pass open. */
    private static boolean closeHookSeen;

    private GbufferPass() {}

    public static RenderPass open(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                  Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        GbufferPass.encoder = encoder;
        GbufferPass.label = label;
        GbufferPass.color = color;
        GbufferPass.depth = depth;
        PackManager packs = AfterglowMod.packs();
        PassRunner runner = packs == null ? null : packs.activeGbufferRunner();
        if (runner == null) {
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        RenderPass pass;
        try {
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color, clear);
            runner.attachExtras(descriptor, color, true);
            pass = encoder.createRenderPass(descriptor.withDepthAttachment(depth, depthClear).build());
        } catch (RuntimeException e) {
            // Vanilla must still get its pass: open the ordinary one and turn the pack off after this frame.
            packs.failDuringFrame("the main pass could not be opened with the pack's buffers: " + e.getMessage(), e);
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        active = runner;
        return pass;
    }

    /**
     * Called between the game's opaque and translucent drawing with the open main pass. When the pack has deferred
     * programs, the pass is closed, they run, and a new pass on the same targets is returned, nothing cleared.
     * Otherwise the same pass is returned.
     */
    public static RenderPass beforeTransparency(RenderPass pass) {
        PackManager packs = AfterglowMod.packs();
        if (!closeHookSeen || encoder == null || packs == null || !packs.wantsDeferred()) {
            return pass;
        }
        pass.close();
        packs.runDeferred();
        RenderPass next;
        try {
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color);
            if (active != null) {
                active.attachExtras(descriptor, color, false);
            }
            next = encoder.createRenderPass(descriptor.withDepthAttachment(depth, OptionalDouble.empty()).build());
        } catch (RuntimeException e) {
            // Vanilla must still get a pass for its translucent drawing.
            packs.failDuringFrame("the main pass could not be reopened after the deferred programs: " + e.getMessage(), e);
            active = null;
            next = encoder.createRenderPass(label, color, Optional.empty(), depth, OptionalDouble.empty());
        }
        RenderSystem.bindDefaultUniforms(next);
        replacement = next;
        return next;
    }

    /** Stands in for vanilla's close of its main pass: closes whichever pass is really open. */
    public static void closeMain(RenderPass pass) {
        closeHookSeen = true;
        RenderPass open = replacement == null ? pass : replacement;
        replacement = null;
        encoder = null;
        label = null;
        color = null;
        depth = null;
        open.close();
    }

    /** Called when the main pass has closed, and again at the end of the frame as a safety net. */
    public static void close() {
        active = null;
    }

    /** A runner that is being released can never be the active one afterwards. */
    static void forget(PassRunner runner) {
        if (active == runner) {
            active = null;
        }
    }
```

with the import `com.mojang.blaze3d.systems.RenderSystem`.

`closeHookSeen` is set by the first main pass the game closes, which happens on the title screen's panorama or the first world frame; a split is therefore never attempted before the close redirect is known to work. If the redirect could not be applied (a game update moved the call), `closeHookSeen` stays false, no split happens, and the fallback in `PackManager` runs the deferred programs before the composites.

- [ ] **Step 5: `LevelRendererMixin`**

Add imports `net.minecraft.client.renderer.chunk.ChunkSectionsToRender`, `net.minecraft.client.renderer.feature.FeatureRenderDispatcher`, `org.spongepowered.asm.mixin.Shadow`.

Add to the class:

```java
    @Shadow
    private void executeClassicTransparency(ChunkSectionsToRender sections, FeatureRenderDispatcher.PreparedFrame frame,
                                            RenderPass pass) {
        throw new AssertionError();
    }

    /**
     * Classic transparency draws in the same pass as opaque geometry. The pack's deferred programs belong
     * between the two, so the pass is split here. require = 0: if a game update moves the call, the deferred
     * programs run before the composites instead.
     */
    @Redirect(method = "lambda$addMainPass$0", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;executeClassicTransparency(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
    private void afterglow$deferredBeforeTransparency(LevelRenderer self, ChunkSectionsToRender sections,
                                                      FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass) {
        this.executeClassicTransparency(sections, frame, GbufferPass.beforeTransparency(pass));
    }

    /** Vanilla closes the pass it opened; after a split that pass is already closed and another one is open. */
    @Redirect(method = "lambda$addMainPass$0", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/RenderPass;close()V"))
    private void afterglow$closeMainPass(RenderPass pass) {
        GbufferPass.closeMain(pass);
    }
```

In the existing `afterglow$beforeOit` handler (the "Improved Transparency" path, where the main pass is already closed), add after `GbufferPass.close();`:

```java
        AfterglowMod.packs().runDeferred();
```

If the build reports that `afterglow$deferredBeforeTransparency` cannot be static-context matched (the lambda is an instance method in 26.3, so it should match as written), check Step 2's `javap` line for `lambda$addMainPass$0`: when it is `private void` the handlers stay instance methods; when it is `private static`, make both redirect handlers and the shadow `static` and call `self.executeClassicTransparency` through an `@Invoker` accessor instead.

- [ ] **Step 6: `PackManager`**

Add fields:

```java
    private CameraRenderState frameCamera;
    private boolean deferredRan;
    /** Frames in a row in which neither transparency hook ran the deferred programs. */
    private int deferredMissedFrames;
```

In `beforeLevel`, at the top of the method body add:

```java
        frameCamera = camera;
        deferredRan = false;
```

Add:

```java
    /** Whether the deferred programs still have to run this frame. */
    public boolean wantsDeferred() {
        return runner != null && config.enabled && runner.hasDeferred() && runner.buffersReady() && !deferredRan
            && frameCamera != null;
    }

    /** Runs the deferred programs once per frame. Never throws: a failure turns the pack off after the frame. */
    public void runDeferred() {
        if (!wantsDeferred()) {
            return;
        }
        deferredRan = true;
        deferredMissedFrames = 0;
        try {
            runner.runDeferred(frameCamera);
        } catch (RuntimeException e) {
            failDuringFrame("stopped while rendering its deferred programs", e);
        }
    }
```

In `endOfLevel`, inside `if (runner != null && config.enabled && depthCaptured) {`, before `runner.run();` (inside the same `try`) add:

```java
                if (wantsDeferred()) {
                    // Neither transparency hook ran this frame: late is better than never. The first frame of a
                    // session always lands here, because the close redirect has not been seen yet; only a run of
                    // such frames means the hook is really missing.
                    if (++deferredMissedFrames == 3) {
                        AfterglowMod.LOGGER.warn("The deferred hook did not run; deferred programs run just before the composites, "
                            + "so translucent geometry is drawn before them");
                    }
                    deferredRan = true;
                    runner.runDeferred(frameCamera);
                }
```

- [ ] **Step 7: Build**

Close the dev client if it is running, then:

Run: `./gradlew :core:test build`
Expected: `BUILD SUCCESSFUL`, 206 core tests.

- [ ] **Step 8: Verify in game**

```bash
cp -r testpacks/afterglow-deferred-test run/shaderpacks/
bash .superpowers/sdd/run4.sh t6-deferred vulkan afterglow-deferred-test "Loaded pack|failed"
```

Read the capture (it is written to the folder `cap.ps1` names, see the project memory). Expected, and each line is checked against a capture or the log:

1. The log has `Loaded pack afterglow-deferred-test with 1 programs`, no errors, and no "deferred hook did not run" warning.
2. Solid blocks are tinted red. The strip along the top shows, left to right: coloured noise, yellow and blue stripes, and a flat colour that is not black.
3. Ask the user to look at water or glass and press F2. Expected: the water or glass is not tinted red and has a blue glow; the solid ground around it is red without the glow.
4. Review Focus 3: ask the user to switch Video Settings to the other transparency setting and press F2 on the same view. Expected: the same picture.
5. Review Focus 1: ask the user to resize the window and to minimise and restore it. Expected: the picture comes back, no errors in the log.
6. Review Focus 2: ask the user to press F10 twice and F9 once. Expected: the effect turns off, on, and reloads; no errors.
7. Review Focus 5: replace `run/shaderpacks/afterglow-deferred-test/shaders/tex/noise.png` with a file holding only the eight PNG signature bytes (write it with Python: `open(p, 'wb').write(b'\x89PNG\r\n\x1a\n')`) and relaunch. Expected: the pack loads, the left third of the strip is black, the log has `Pack texture shaders/tex/noise.png could not be read`. Then delete the file and relaunch. Expected: the pack loads, the log has `texture file not found`. Restore the pack with `cp -r testpacks/afterglow-deferred-test run/shaderpacks/`.
8. Review Focus 4: make a temporary pack that has gbuffer programs and a deferred program:

```bash
rm -rf run/shaderpacks/afterglow-gbuffers-deferred && cp -r testpacks/afterglow-gbuffers-test run/shaderpacks/afterglow-gbuffers-deferred
cp testpacks/afterglow-deferred-test/shaders/deferred.fsh run/shaderpacks/afterglow-gbuffers-deferred/shaders/
bash .superpowers/sdd/run4.sh t6-both vulkan afterglow-gbuffers-deferred "Loaded pack|failed"
```

   Expected: it loads with no errors, the panels of the gbuffers test pack still show their data (the buffers were not cleared by the split), and the colour panel is tinted red. Delete the temporary pack afterwards; it is not committed.
9. Run the same deferred test pack on OpenGL (`... t6-deferred-gl opengl afterglow-deferred-test ...`). Expected: as on Vulkan.
10. Run `afterglow-test`, `afterglow-gbuffers-test`, `afterglow-terrain-test` and `afterglow-frontend-test` on Vulkan, and `afterglow-terrain-test` on OpenGL. Expected: each loads with no errors and shows its panels. `afterglow-test` shows `fogColor` in one of its panels if it uses that uniform; that panel now shows the game's real fog colour instead of the daylight approximation, which is an intended change.
11. Frame times: repeat Step 1's two measurements. Expected: within the run-to-run variation of the baseline. Record both pairs in the commit message.

If Step 3's water stays red (the deferred stage ran too late) or the game logs a render pass error after the split, stop the split by making `GbufferPass.beforeTransparency` return `pass` unconditionally, confirm the fallback path gives a correct picture apart from translucents, and report to the user before going further: this is the hook the spec says to confirm first.

- [ ] **Step 9: Commit**

```bash
git add -A
git commit -m "Run deferred programs between opaque and translucent geometry"
```

---

### Task 7: Complementary Reimagined, the survey and the README

**Files:**
- Modify: `README.md`

- [ ] **Step 1: Survey**

```bash
AFTERGLOW_SURVEY_OPTIONS="SHADOW_QUALITY=-1" AFTERGLOW_SURVEY_PACK=run/shaderpacks/ComplementaryReimagined_r5.9.3.zip \
  AFTERGLOW_SURVEY_OUT=build/survey-slice5.txt ./gradlew :core:test --tests '*PackSurvey*' --rerun --console=plain
```

Read `core/build/survey-slice5.txt`. Expected: `deferred1`, `composite`, `composite1`, `composite3` to `composite7` and `final` are all under "nothing stopping them"; the only causes left are the four gbuffer programs' `noisetex`; the unknown-uniform count has dropped from 54 by the uniforms this slice added that the pack reads. Record the "Time:" line.

- [ ] **Step 2: Load the pack**

```bash
EXTRA='"options": {"SHADOW_QUALITY": "-1"}' bash .superpowers/sdd/run4.sh t7-compl vulkan "ComplementaryReimagined_r5.9.3.zip" "Loaded pack|failed" "" 60
```

Record: the `Read pack ... in N ms` line (budget: N under 2000), every Afterglow warning, and the chat message. Read the capture.

Expected: the pack loads with 9 programs and no errors, "without its gbuffer programs". No warning says `noisetex` reads as black. If a warning says a texture line of `shaders.properties` was ignored, find the line in the pack and confirm it is one the spec leaves out (`texture.gbuffers.*`, `customTexture.*`); a `texture.noise` or `texture.deferred.*` line being rejected is a bug in this slice: reproduce it in `PackTexturesTest` and fix it first.

- [ ] **Step 3: Judge the picture**

Take a paired capture of the same view with the pack off:

```bash
ENABLED=false EXTRA='"options": {"SHADOW_QUALITY": "-1"}' bash .superpowers/sdd/run4.sh t7-vanilla vulkan "ComplementaryReimagined_r5.9.3.zip" "Terrain hooks"
```

The player does not move between launches unless the user moves them, so the two captures show the same view. Compare:

1. The pack's clouds are visible in the pack capture (they look different from vanilla's flat clouds, and vanilla's may be drawn as well).
2. Daylight is not noticeably darker than the vanilla capture.
3. The picture is recognisably graded: more contrast and saturation than vanilla.

If the pack's clouds are missing, check in this order and record what is found: whether the log warned about `texture.deferred.colortex3`; whether `deferred1` writes buffer 0 in the configuration that is live (`grep -n "DRAWBUFFERS\|RENDERTARGETS" program/deferred1.glsl` in the extracted pack, against the option defaults); whether the pack's cloud code is behind an option that is off by default. A cause that is one of this slice's features is fixed with a test first. A cause outside the slice (for example the pack needing its own sky program) is recorded in the README as what remains.

If daylight is clearly darker than vanilla, list the uniforms the log still reports as zero, pick the ones the pack's `final` and `composite5` programs read for exposure or brightness, and report them to the user with the two captures before adding any: the spec fixes the list, and asks for a check-in if it grows past about fifteen.

Ask the user to look at the result in game and to press F10 a few times, and record what they say.

- [ ] **Step 4: Frame time**

```bash
EXTRA='"options": {"SHADOW_QUALITY": "-1"}' bash .superpowers/sdd/run4.sh t7-compl-ft vulkan "ComplementaryReimagined_r5.9.3.zip" "Loaded pack|failed" "-Dafterglow.frameTimes=true" 60
```

After about a minute, record the average frame time lines. This number is recorded, not judged.

- [ ] **Step 5: README**

In `README.md`:

- Replace the first sentence of the "Status" paragraph with: `Status: slice 5. A pack's deferred programs run between opaque and translucent geometry, its noise texture and stage textures from shaders.properties are used, and the legacy gl_Fog built-in is provided.` Keep the rest of the paragraph and change "Shadow passes, an in-game options screen and custom textures are not supported." to "Shadow passes, an in-game options screen, and pack textures for gbuffer programs are not supported."
- After the line about `testpacks/afterglow-test`, add: `` `testpacks/afterglow-deferred-test` exercises the deferred stage, depth without translucents, pack textures and `gl_Fog`. ``
- Under "Build", add:

```markdown
To see everything that stops a pack, without starting the game:

    AFTERGLOW_SURVEY_PACK=run/shaderpacks/Pack.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun

The report is written to `core/build/pack-survey.txt`. `AFTERGLOW_SURVEY_OPTIONS="NAME=value,..."` applies option
overrides.
```

- Rewrite the Complementary entry of "Trying real packs" from the results of Steps 1 to 4: the first sentence of the section becomes "One published pack has been tried so far. It runs in part."; then how to run it (`"options": {"SHADOW_QUALITY": "-1"}`), the load time against the budget, what is on screen (from Step 3, including what the user said), the frame time, and a list headed "What still differs from the pack on Iris" with at least: vanilla sky; vanilla terrain, entity and water shading (the pack's gbuffer programs need `noisetex` and more); no shadows; vanilla clouds drawn as well as the pack's, if that is what Step 3 showed; `cloudHeight` fixed at 192; the uniforms still read as zero, by name from the log; and that seven uniforms are provided by name using Complementary's own formulas. Remove `gl_Fog` from the list of what the pack needs, and keep the rest of that list.

- [ ] **Step 6: Final build and commit**

Close the dev client, then:

Run: `./gradlew clean :core:test build`
Expected: `BUILD SUCCESSFUL`, 206 core tests (plus any added in Steps 2 and 3).

```bash
git add -A
git commit -m "Record the slice 5 pack trial and update the README"
```
