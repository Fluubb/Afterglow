# Afterglow Slice 9 (Sky and Hand Through the Pack's Programs, and Its Cloud Setting) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Honour a pack's `clouds`, `sun` and `moon` settings and draw the sky and the hand with the pack's programs, so Complementary Reimagined shows no vanilla clouds, a hand it lights and recognises as a hand, and its own sky.

**Architecture:** The opaque/translucent boolean becomes a four-value stage (`SKY`, `OPAQUE`, `TRANSLUCENT`, `HAND`). `core` selects and compiles four new draw kinds against their stage's targets and reads three on/off settings from `shaders.properties`. `mod` opens the game's sky pass and hand pass with the stage's attachments, serves stage-specific pipeline variants, and after the hand pass merges the hand's depth into what `depthtex0` and `depthtex1` read.

**Tech Stack:** Java 25 bytecode built with JDK 26, Fabric mixins, Minecraft 26.3 (`renderpearl` graphics API), shaderc (tests), JUnit 5.

**Spec:** `docs/superpowers/specs/2026-10-11-afterglow-slice9-sky-hand-design.md`

## Global Constraints

- Build and test with `export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"` in every shell.
- Work on branch `slice9-sky-hand`, in this checkout. Never commit anything under `run/`.
- Write files that contain backslashes with the Write/Edit tools, never through a shell heredoc.
- Commit messages end with the two attribution lines used in the repo's history.
- Every new mixin injector has `require = 0`: if a game update moves the target, that part is drawn by the game and the rest of the pack is unaffected.
- A failing pack never crashes the game. A sky or hand program that does not compile follows the gbuffer rule (the pack runs without its gbuffer programs and chat says so).
- The hand's depth, as packs read it, lies in 0.4375 to 0.5625. `depthtex2` never contains the hand.
- Out of scope: `gbuffers_clouds`, `gbuffers_hand_water`, the `renderStage` uniform, custom skyboxes; programs for weather, particles, block entities, translucent entities, glint, beacon beams and lines; entity shadows; a floating-point main target; colour buffers above 7; the bright line at the waterline; the deferred minors of slice 8.
- The enum the spec calls `Stage` is named `PassStage` here: `GlslRewriter.Stage` (vertex or fragment) already has that name.
- The spec's two sky kinds are three here (`SKY_BASIC`, `SKY_SUNRISE`, `SKY_TEXTURED`): the sunrise is drawn with a vertex colour the sky disc and stars do not have, and a kind has exactly one vertex layout.
- Game API facts relied on (read with `javap`, not yet run): `SkyRenderer.render(GpuBufferSlice, SkyRenderState)` opens its pass with the five-argument `CommandEncoder.createRenderPass`; `SkyRenderer.renderSun`, `renderMoon`; `CloudRenderer.render(CloudStatus, RenderPass)` and `renderOit`; `GameRenderer.renderItemInHand(CameraRenderState, PlayerRenderState, GpuTextureView)` opens its pass with the same `createRenderPass`; `RenderPipelines.SKY`, `STARS`, `SUNRISE_SUNSET`, `CELESTIAL`, `END_SKY`, `ITEM_CUTOUT`, `ITEM_TRANSLUCENT`, `ENTITY_TRANSLUCENT`, `ENTITY_TRANSLUCENT_CULL`. Where a name differs, find the real one with `javap -p -cp ~/.gradle/caches/fabric-loom/minecraftMaven/net/minecraft/minecraft-merged-deobf/26.3/minecraft-merged-deobf-26.3.jar <class>`.
- In-game checks use the git-ignored helpers `.superpowers/sdd/shot.sh NAME BACKEND PACK [WAIT] [SECONDS] [JVM_OPTS]` and `run4.sh`; test packs are copied from `testpacks/` into `run/shaderpacks/` first. Look at every picture before trusting the view.
- Keep the ledger `.superpowers/sdd/slice9-report.md` as slices 7 and 8 did: probe answers, rulings with their cost if wrong, evidence, deferred minors.

## Review Focus

1. A pack with sky and hand programs and no terrain program: the opaque stage has no targets and no program, and the main pass must still open and draw. The test pack of Task 4 is exactly that; unit test in Task 4, in-game check in Task 5.
2. A frame with no hand pass (third person, HUD hidden): no depth may be merged, and last frame's hand must not linger. In-game check in Task 6 with `-Dafterglow.screenshotCamera=back`.
3. Improved transparency on, with a pack that has `clouds=off` and no water program: clouds then go through `CloudRenderer.renderOit`, and must be hidden there too. In-game check in Task 3.
4. A pack whose only sky fallback samples the lightmap (`gbuffers_textured`): that kind is left to the game with a warning, and the pack's other programs still load. Unit test in Task 4; the slice 1 to 8 packs in Task 5.
5. Switching the pack off while the game runs (F10, or the comparison screenshot): clouds, sun and moon come back, and the sky and hand passes open as the game's own. In-game check in Task 3 and Task 5 (`screenshotCompare`).

---

### Task 1: Probe: the sky pass, the hand pass, the sun's texture (throwaway)

**Files (probe only, never merged):** `src/main/java/dev/afterglow/mod/mixin/RenderSystemMixin.java`, a scratch mixin `ProbeMixin.java`

**Interfaces:**
- Produces: answers in the ledger to the questions of Step 4. Tasks 4 to 6 name the answer they depend on.

- [ ] **Step 1:** `git checkout -b spike/slice9-probe slice9-sky-hand`

- [ ] **Step 2: Mark the passes.** Add a scratch mixin on `SkyRenderer` and `GameRenderer` that sets a static string `Probe.pass` to `"sky"` at the head of `SkyRenderer.render` and to `"hand"` at the head of `GameRenderer.renderItemInHand`, and to `null` at their returns (`@Inject`, `require = 0`). In the `renderItemInHand` head injector also log, once, the third argument's texture: its label, width, height and format, and whether it is the same object as `mainRenderTarget().getDepthTextureView()`.

- [ ] **Step 3: Log what is bound.** In `RenderSystemMixin.afterglow$variant`, at the top, when `-Dafterglow.probe=true` and `Probe.pass != null`, log once per (pass, pipeline): the pass, `pipeline.getLocation()`, `pipeline.getVertexFormatBindings()`, `pipeline.getBindGroupLayouts()` and `pipeline.getColorTargetStates()`. In the scratch mixin, redirect the `CommandEncoder.clearDepthTexture` call in `GameRenderer.render3dHud` to log its depth value once and then perform it.

- [ ] **Step 4: Run and read.** With no pack (`ENABLED=false`), on Vulkan then OpenGL, at midday and after `/time set midnight` typed by hand or left for Task 2's option:

```bash
export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"
ENABLED=false bash .superpowers/sdd/shot.sh s9-probe-vk vulkan afterglow-test "" 10 "-Dafterglow.probe=true"
ENABLED=false bash .superpowers/sdd/shot.sh s9-probe-gl opengl afterglow-test "" 10 "-Dafterglow.probe=true"
```

Write into the ledger:
1. Sky pass: each pipeline bound, its vertex format and its samplers. Expected: `SKY` and `STARS` position only, `SUNRISE_SUNSET` position and colour, `CELESTIAL` position and texture coordinate with one sampler.
2. `END_SKY`'s vertex format (from `javap`/the pipeline object; the End need not be visited).
3. Hand pass: each pipeline bound with an empty hand, a held item (the player holds one in the save) and its vertex format. Which of them have the same vertex format as `RenderPipelines.ENTITY_SOLID`.
4. The hand pass's depth texture: the main target's or another; its size; the value it is cleared to; and what `DepthConvention.detect(camera.projectionMatrix, zZeroToOne)` turns that value into (it must be 1.0).
5. The height in texels of the texture `CELESTIAL` samples (`textureSize` of the celestials atlas: read it from the bound texture view in the probe).
6. How a pipeline's bind group layouts expose their sampler names (needed to know whether a pipeline has `Sampler0`).

- [ ] **Step 5: Decide.** If answer 5 is above 512, stop: Complementary would take the sun and moon for a custom skybox. Report to the user with the number before Task 4's sky work. If answer 4 does not convert to 1.0, stop and report. Otherwise continue.

- [ ] **Step 6:** Commit on the spike branch (`Spike: log the sky and hand passes (slice 9 probe)`), `git checkout slice9-sky-hand`. Write the answers into `.superpowers/sdd/slice9-report.md`.

---

### Task 2: Two developer options, and the third-person player

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/AutoScreenshot.java`
- Modify: `README.md` (the paragraph that lists the screenshot options)

**Interfaces:**
- Produces: `-Dafterglow.screenshotCamera=first|back|front` and `-Dafterglow.screenshotCommand=<command without slash>`, used by Tasks 5 to 7.

- [ ] **Step 1: The options.** In `AutoScreenshot.frame`, inside `if (firstFrameNanos == 0) { ... }` after the `screenshotTurn` block, add:

```java
            // -Dafterglow.screenshotCamera=back|front|first switches the point of view for the picture.
            String camera = System.getProperty("afterglow.screenshotCamera");
            if (camera != null) {
                Minecraft.getInstance().options.setCameraType(switch (camera) {
                    case "back" -> net.minecraft.client.CameraType.THIRD_PERSON_BACK;
                    case "front" -> net.minecraft.client.CameraType.THIRD_PERSON_FRONT;
                    default -> net.minecraft.client.CameraType.FIRST_PERSON;
                });
            }
            // -Dafterglow.screenshotCommand="time set midnight" runs a command as the player; the world must allow cheats.
            String command = System.getProperty("afterglow.screenshotCommand");
            if (command != null && Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.connection.sendCommand(command);
            }
```

Check the two game method names with `javap` (`net.minecraft.client.Options`, `net.minecraft.client.multiplayer.ClientPacketListener`) and use the real ones. Add one sentence for each option to the README paragraph beginning "`-Dafterglow.noComposites=true` leaves out".

- [ ] **Step 2: Build and try.**

```bash
export JAVA_HOME="/c/Users/matis/.jdks/openjdk-26"
./gradlew build --console=plain
bash .superpowers/sdd/shot.sh s9-player-front vulkan ComplementaryReimagined_r5.9.3.zip "" 12 "-Dafterglow.screenshotCamera=front -Dafterglow.screenshotCompare=true"
```

Expected: `afterglow-auto-s9-player-front.png` and `-off.png` show the player from the front. If the command option is refused by the world, record that in the ledger: night pictures then go to the user's list in Task 7.

- [ ] **Step 3: Investigate the player (spec Scope 5).** Follow superpowers:systematic-debugging. The symptom in the user's picture `run/screenshots/2026-10-11_17.54.57.png`: most of the head grey with a diagonal edge across the face, one arm apparently missing. Gather, in this order, and write each result into the ledger:
1. Does the picture from Step 2 reproduce it, and does the `-off` picture look right?
2. The same with `-Dafterglow.noComposites=true`: is it already wrong before the composites?
3. The same with `"options": {"SHADOW_QUALITY": "-1"}` (`EXTRA='"options": {"SHADOW_QUALITY": "-1"}'`).
4. Which pipelines draw the player: reuse the probe's logging on the spike branch with `Probe.pass` set for the whole main pass.

- [ ] **Step 4: Act on the cause.** If the cause is a defect in what slices 1 to 8 built (for example a wrong vertex attribute for one of the five mapped entity pipelines), write a failing core test or, where no unit test is possible, extend a test pack so a screenshot shows it, then fix it and commit separately (`Fix <what>`). If the cause is that a layer of the player is drawn by a pipeline Afterglow gives the game's shader (translucent entities, held items), change nothing: record it in the ledger for the README in Task 7.

- [ ] **Step 5: Commit** `Add screenshot options for the point of view and a command`.

---

### Task 3: `clouds`, `sun` and `moon` from `shaders.properties`

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PackSettings.java`
- Create: `core/src/test/java/dev/afterglow/core/PackSettingsTest.java`
- Modify: `core/src/main/java/dev/afterglow/core/ShaderPack.java`, `ShaderPackLoader.java:51-52,113-115`, `PackCompiler.java` (`CompiledPack`, its construction), `core/src/test/java/dev/afterglow/core/PackSurvey.java:265-268`
- Create: `src/main/java/dev/afterglow/mod/mixin/CloudRendererMixin.java`, `SkyRendererMixin.java`
- Modify: `src/main/java/dev/afterglow/mod/PackManager.java`, `src/main/resources/afterglow.mixins.json` (the file `ls src/main/resources/*.mixins.json` names)

**Interfaces:**
- Produces: `PackSettings(boolean cloudsOff, boolean sunOff, boolean moonOff, List<String> warnings)`, `PackSettings.NONE`, `PackSettings.parse(String)`; `ShaderPack.settings()`; `CompiledPack.settings()`; `PackManager.hidesClouds()`, `hidesSun()`, `hidesMoon()`.

- [ ] **Step 1: Write the failing test** `PackSettingsTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PackSettingsTest {
    @Test
    void nothingDeclaredHidesNothing() {
        PackSettings s = PackSettings.parse("texture.noise=tex/noise.png\nblend.gbuffers_water=off\n");
        assertEquals(new PackSettings(false, false, false, List.of()), s);
        assertEquals(s, PackSettings.NONE);
    }

    @Test
    void theThreeSettings() {
        PackSettings s = PackSettings.parse("clouds=off\r\nsun = false\n  moon=false  \n");
        assertTrue(s.cloudsOff() && s.sunOff() && s.moonOff());
        assertTrue(s.warnings().isEmpty());
        PackSettings on = PackSettings.parse("clouds=default\nsun=true\nmoon=true\n");
        assertFalse(on.cloudsOff() || on.sunOff() || on.moonOff());
        assertTrue(on.warnings().isEmpty());
    }

    @Test
    void aCloudStyleIsIgnoredWithAWarning() {
        PackSettings s = PackSettings.parse("clouds=fancy\n");
        assertFalse(s.cloudsOff());
        assertEquals(List.of("shaders.properties:1: clouds=fancy is not supported; the game's cloud setting stays"), s.warnings());
        assertEquals(1, PackSettings.parse("clouds=fast\n").warnings().size());
    }

    @Test
    void anUnknownValueIsIgnoredWithAWarning() {
        PackSettings s = PackSettings.parse("\nsun=maybe\nclouds=none\n");
        assertFalse(s.sunOff() || s.cloudsOff());
        assertEquals(List.of("shaders.properties:2: sun 'maybe' is not 'true' or 'false'; ignored",
            "shaders.properties:3: clouds 'none' is not 'off', 'fast', 'fancy' or 'default'; ignored"), s.warnings());
    }

    @Test
    void aLineBehindAConditionalCountsOnlyWhenLive(@TempDir Path tmp) throws Exception {
        Files.createDirectories(tmp.resolve("shaders"));
        Files.writeString(tmp.resolve("shaders/final.fsh"),
            "uniform sampler2D colortex0;\nvarying vec2 texcoord;\nvoid main() { gl_FragColor = texture2D(colortex0, texcoord); }\n");
        Files.writeString(tmp.resolve("shaders/shaders.properties"),
            "#ifdef NEVER_DEFINED\nclouds=off\n#endif\nmoon=false\n");
        try (PackFiles files = PackFiles.open(tmp)) {
            ShaderPack pack = ShaderPackLoader.load("p", files);
            assertFalse(pack.settings().cloudsOff());
            assertTrue(pack.settings().moonOff());
        }
    }
}
```

- [ ] **Step 2: Run it.** `./gradlew :core:test --tests '*PackSettingsTest*' --console=plain`. Expected: compilation fails, `PackSettings` does not exist.

- [ ] **Step 3: Implement.** `PackSettings.java`:

```java
package dev.afterglow.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What shaders.properties asks the game to stop drawing itself while the pack is on. */
public record PackSettings(boolean cloudsOff, boolean sunOff, boolean moonOff, List<String> warnings) {
    public static final PackSettings NONE = new PackSettings(false, false, false, List.of());

    private static final Pattern LINE = Pattern.compile("^(clouds|sun|moon)\\s*=\\s*(.*)$");

    /** properties is the text of shaders.properties after its conditionals have been evaluated. */
    public static PackSettings parse(String properties) {
        boolean clouds = false;
        boolean sun = false;
        boolean moon = false;
        List<String> warnings = new ArrayList<>();
        String[] lines = properties.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            Matcher m = LINE.matcher(lines[i].strip());
            if (!m.matches()) {
                continue;
            }
            String where = "shaders.properties:" + (i + 1) + ": ";
            String name = m.group(1);
            String value = m.group(2).strip();
            if (name.equals("clouds")) {
                switch (value) {
                    case "off" -> clouds = true;
                    case "default" -> clouds = false;
                    case "fast", "fancy" -> warnings.add(where + "clouds=" + value + " is not supported; the game's cloud setting stays");
                    default -> warnings.add(where + "clouds '" + value + "' is not 'off', 'fast', 'fancy' or 'default'; ignored");
                }
            } else if (value.equals("true") || value.equals("false")) {
                if (name.equals("sun")) {
                    sun = value.equals("false");
                } else {
                    moon = value.equals("false");
                }
            } else {
                warnings.add(where + name + " '" + value + "' is not 'true' or 'false'; ignored");
            }
        }
        return new PackSettings(clouds, sun, moon, List.copyOf(warnings));
    }
}
```

`ShaderPack`: add a last component `PackSettings settings` and the doc line "settings are the clouds, sun and moon lines of shaders.properties." `ShaderPackLoader`: after the `GeometryStates` lines add

```java
        PackSettings settings = PackSettings.parse(processedProperties);
        warnings.addAll(settings.warnings());
```

and pass `settings` as the last argument of `new ShaderPack(...)`. `PackSurvey`: pass `PackSettings.NONE`. `PackCompiler.CompiledPack`: add a last component `PackSettings settings`, documented "settings are passed through from the pack unchanged", filled with `pack.settings()`.

- [ ] **Step 4: Run.** `./gradlew :core:test --console=plain`. Expected: all pass (state the count; it was 292 after slice 8).

- [ ] **Step 5: The hooks.** `PackManager`, beside `forcesClassicTransparency`:

```java
    /** True while an enabled pack asks for the game's clouds to be left out. */
    public boolean hidesClouds() {
        return runner != null && config.enabled && runner.settings().cloudsOff();
    }

    public boolean hidesSun() {
        return runner != null && config.enabled && runner.settings().sunOff();
    }

    public boolean hidesMoon() {
        return runner != null && config.enabled && runner.settings().moonOff();
    }
```

`PassRunner`: `PackSettings settings() { return pack.settings(); }`. New `CloudRendererMixin.java`:

```java
package dev.afterglow.mod.mixin;

import dev.afterglow.mod.AfterglowMod;
import dev.afterglow.mod.PackManager;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CloudRenderer.class)
abstract class CloudRendererMixin {
    /** A pack with clouds=off draws its own. Both of the game's cloud paths are left out while it is on. */
    @Inject(method = {"render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V", "renderOit"},
        at = @At("HEAD"), cancellable = true, require = 0)
    private void afterglow$packHidesClouds(CallbackInfo ci) {
        PackManager packs = AfterglowMod.packs();
        if (packs != null && packs.hidesClouds()) {
            ci.cancel();
        }
    }
}
```

New `SkyRendererMixin.java` with the same shape on `SkyRenderer`: one injector at the head of `renderSun` cancelling when `packs.hidesSun()`, one at the head of `renderMoon` for `hidesMoon()`. Add both class names to the `client` list of the mixins json.

- [ ] **Step 6: In game.** Build, then:

```bash
bash .superpowers/sdd/shot.sh s9-clouds vulkan ComplementaryReimagined_r5.9.3.zip "" 12 "-Dafterglow.screenshotPitch=-25 -Dafterglow.screenshotCompare=true"
```

Expected: the pack-on picture has the pack's volumetric clouds and no flat white vanilla clouds; the `-off` picture has vanilla's clouds back (Review Focus 5); no errors in the log. Then Review Focus 3: write a throwaway pack in `run/shaderpacks/s9-cloudsoff/shaders/` with only `shaders.properties` (`clouds=off`) and a pass-through `final.fsh`, and run it with improved transparency on in the options (`EXTRA` as slice 8 did, see `run4.sh`): no clouds, no errors, translucent things still drawn. If cancelling `renderOit` breaks the frame, drop `"renderOit"` from the injector, record in the ledger that clouds stay visible on that path, and continue.

- [ ] **Step 7: Commit** `Leave out the game's clouds, sun or moon when a pack says so`.

---

### Task 4: The sky and hand kinds, compiled against their own stages

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/PassStage.java`
- Create: `core/src/test/java/dev/afterglow/core/SkyHandStageTest.java`
- Create: `testpacks/afterglow-sky-hand-test/shaders/` (`gbuffers_skybasic.vsh/.fsh`, `gbuffers_skytextured.vsh/.fsh`, `gbuffers_hand.vsh/.fsh`, `final.fsh`, `shaders.properties`)
- Modify: `core/src/main/java/dev/afterglow/core/DrawKind.java`, `ProgramSelector.java`, `VertexLayout.java`, `SamplerNames.java`, `PackCompiler.java:318-463`
- Modify (expected, as slice 8 Task 3 did): older tests that pin the number of kinds a shared program serves

**Interfaces:**
- Consumes: probe answers 1, 2 and 3 (vertex formats).
- Produces: `PassStage { SKY, OPAQUE, TRANSLUCENT, HAND }` with `boolean afterOpaque()`; `DrawKind.SKY_BASIC`, `SKY_SUNRISE`, `SKY_TEXTURED`, `HAND`, `DrawKind.stage()`, `DrawKind.isSky()`; `CompiledPack.skyTargets()`, `handTargets()`, `int[] targets(PassStage)`; `SamplerNames.DEPTH_NO_HAND`.

- [ ] **Step 1: The test pack.** `shaders.properties`: `clouds=off`. All three vertex files:

```glsl
varying vec2 texcoord;
varying vec4 glcolor;
void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    glcolor = gl_Color;
}
```

`gbuffers_skybasic.fsh` (the sky, stars and sunrise in one flat colour):

```glsl
varying vec4 glcolor;
/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = vec4(0.0, 0.55, 0.55, glcolor.a);
}
```

`gbuffers_skytextured.fsh` (sun and moon as magenta, shaped by their texture):

```glsl
uniform sampler2D tex;
varying vec2 texcoord;
/* DRAWBUFFERS:0 */
void main() {
    vec4 c = texture2D(tex, texcoord);
    gl_FragData[0] = vec4(1.0, 0.0, 1.0, max(c.r, max(c.g, c.b)));
}
```

`gbuffers_hand.fsh` (the hand in orange shades, and a mark in a buffer of its own):

```glsl
uniform sampler2D tex;
varying vec2 texcoord;
varying vec4 glcolor;
/* DRAWBUFFERS:05 */
void main() {
    vec4 c = texture2D(tex, texcoord) * glcolor;
    if (c.a < 0.1) discard;
    float grey = dot(c.rgb, vec3(0.333));
    gl_FragData[0] = vec4(grey, grey * 0.5, 0.0, 1.0);
    gl_FragData[1] = vec4(1.0);
}
```

`final.fsh` (green where depth says "hand", blue where the hand program left its mark; a correct hand is both):

```glsl
uniform sampler2D colortex0;
uniform sampler2D colortex5;
uniform sampler2D depthtex0;
uniform sampler2D depthtex2;
varying vec2 texcoord;
void main() {
    vec3 c = texture2D(colortex0, texcoord).rgb;
    if (texture2D(depthtex0, texcoord).r < 0.56) c.g = 1.0;
    if (texture2D(colortex5, texcoord).r > 0.5) c.b = 1.0;
    // depthtex2 never holds the hand: red anywhere means it does.
    if (texture2D(depthtex2, texcoord).r < 0.56) c.r = 1.0;
    gl_FragColor = vec4(c, 1.0);
}
```

- [ ] **Step 2: Write the failing test** `SkyHandStageTest.java`:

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

class SkyHandStageTest {
    static final Path PACK = Path.of(System.getProperty("afterglow.testpacks")).resolve("afterglow-sky-hand-test");
    static final String VERTEX = "void main() { gl_Position = ftransform(); }\n";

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
        Files.writeString(root.resolve("shaders/" + name + ".vsh"), VERTEX);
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
        assertEquals(Optional.of("gbuffers_skybasic"), ProgramSelector.select(DrawKind.SKY_BASIC, all));
        assertEquals(Optional.of("gbuffers_skybasic"), ProgramSelector.select(DrawKind.SKY_SUNRISE, all));
        assertEquals(Optional.of("gbuffers_skytextured"), ProgramSelector.select(DrawKind.SKY_TEXTURED, all));
        assertEquals(Optional.of("gbuffers_hand"), ProgramSelector.select(DrawKind.HAND, all));
        Set<String> shared = Set.of("gbuffers_textured_lit", "gbuffers_textured", "gbuffers_basic", "gbuffers_terrain");
        assertEquals(Optional.of("gbuffers_basic"), ProgramSelector.select(DrawKind.SKY_BASIC, shared));
        assertEquals(Optional.of("gbuffers_textured"), ProgramSelector.select(DrawKind.SKY_TEXTURED, shared));
        assertEquals(Optional.of("gbuffers_textured_lit"), ProgramSelector.select(DrawKind.HAND, shared));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.SKY_BASIC, Set.of("gbuffers_textured", "gbuffers_terrain")));
        assertEquals(Optional.empty(), ProgramSelector.select(DrawKind.HAND, Set.of("gbuffers_terrain", "gbuffers_entities")));
    }

    @Test
    void kindsAndStages() {
        assertEquals(PassStage.SKY, DrawKind.SKY_SUNRISE.stage());
        assertEquals(PassStage.HAND, DrawKind.HAND.stage());
        assertEquals(PassStage.OPAQUE, DrawKind.ENTITY.stage());
        assertEquals(PassStage.TRANSLUCENT, DrawKind.TRANSLUCENT_TERRAIN.stage());
        assertTrue(DrawKind.SKY_TEXTURED.isSky() && !DrawKind.HAND.isSky());
        assertFalse(DrawKind.HAND.isTerrain() || DrawKind.SKY_BASIC.isTerrain() || DrawKind.HAND.translucent());
        assertTrue(PassStage.HAND.afterOpaque() && PassStage.TRANSLUCENT.afterOpaque());
        assertFalse(PassStage.SKY.afterOpaque() || PassStage.OPAQUE.afterOpaque());
        assertEquals(SamplerNames.DEPTH_NO_TRANSLUCENTS, SamplerNames.resolve("depthtex1"));
        assertEquals(SamplerNames.DEPTH_NO_HAND, SamplerNames.resolve("depthtex2"));
        assertFalse(SamplerNames.isShadow(SamplerNames.DEPTH_NO_HAND));
    }

    @Test
    void theTestPackCompilesInItsStagesWithNoOpaqueProgram() throws Exception {
        CompiledPack pack = compile(PACK);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0}, pack.skyTargets());
        assertArrayEquals(new int[] {0, 5}, pack.handTargets());
        assertArrayEquals(new int[0], pack.gbufferTargets());
        assertArrayEquals(new int[0], pack.translucentTargets());
        assertArrayEquals(pack.handTargets(), pack.targets(PassStage.HAND));
        assertArrayEquals(pack.gbufferTargets(), pack.targets(PassStage.OPAQUE));
        assertTrue(pack.settings().cloudsOff());
        assertEquals(List.of(DrawKind.SKY_BASIC, DrawKind.SKY_SUNRISE, DrawKind.SKY_TEXTURED, DrawKind.HAND),
            pack.gbufferPrograms().stream().map(GbufferProgram::kind).toList());
        GbufferProgram hand = of(pack, DrawKind.HAND).orElseThrow();
        assertEquals("gbuffers_hand", hand.programName());
        assertArrayEquals(new int[] {0, 5}, hand.drawBuffers());
    }

    @Test
    void skyLayoutsReadTheColourModulator() throws Exception {
        CompiledPack pack = compile(PACK);
        String basic = of(pack, DrawKind.SKY_BASIC).orElseThrow().vertexSource();
        String sunrise = of(pack, DrawKind.SKY_SUNRISE).orElseThrow().vertexSource();
        String textured = of(pack, DrawKind.SKY_TEXTURED).orElseThrow().vertexSource();
        assertTrue(basic.contains("#define afterglow_Color ColorModulator"));
        assertFalse(basic.contains("in vec4 Color;") || basic.contains("in vec2 UV0;"));
        assertTrue(sunrise.contains("in vec4 Color;") && sunrise.contains("#define afterglow_Color (Color * ColorModulator)"));
        assertTrue(textured.contains("layout(location = 1) in vec2 UV0;") && !textured.contains("in vec4 Color;"));
        assertEquals("gbuffers_skybasic", of(pack, DrawKind.SKY_SUNRISE).orElseThrow().programName());
    }

    @Test
    void aHandProgramMayReadCapturedDepthAndWhatEarlierStagesWrote(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_terrain", GbufferSamplersTest.fragment("04"));
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("0", "depthtex1", "depthtex2", "colortex4"));
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertArrayEquals(new int[] {0, 4}, pack.gbufferTargets());
        assertArrayEquals(new int[] {0}, pack.handTargets());
    }

    @Test
    void aHandProgramMayNotReadWhatItWrites(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("05", "colortex5"));
        PackException e = assertThrows(PackException.class, () -> compile(tmp));
        assertTrue(e.getMessage().contains("colour buffer 5"), e.getMessage());
    }

    @Test
    void aSkyProgramMayNotReadDepth(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_skybasic", GbufferSamplersTest.fragment("0", "depthtex1"));
        PackException e = assertThrows(PackException.class, () -> compile(tmp));
        assertTrue(e.getMessage().contains("reads the depth buffer"), e.getMessage());
    }

    @Test
    void aSharedProgramThatNeedsTheLightmapIsNotUsedForTheSky(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_textured", """
            uniform sampler2D texture;
            uniform sampler2D lightmap;
            varying vec2 uv;
            /* DRAWBUFFERS:0 */
            void main() { gl_FragData[0] = texture2D(texture, uv) * texture2D(lightmap, uv); }
            """);
        CompiledPack pack = compile(tmp);
        assertNull(pack.gbufferError());
        assertTrue(of(pack, DrawKind.SKY_TEXTURED).isEmpty());
        assertTrue(of(pack, DrawKind.HAND).isPresent());
        assertTrue(of(pack, DrawKind.TERRAIN).isPresent());
        assertTrue(pack.warnings().stream().anyMatch(w -> w.contains("gbuffers_textured is not used for the sun and moon")),
            pack.warnings().toString());
    }

    @Test
    void theBudgetCountsTheNewPrograms(@TempDir Path tmp) throws Exception {
        program(tmp, "gbuffers_hand", GbufferSamplersTest.fragment("0", "colortex1", "colortex2", "colortex3", "colortex4"));
        Optional<String> over = SamplerBudget.firstOver(compile(tmp), 6);
        assertTrue(over.isPresent() && over.get().startsWith("gbuffers_hand samples 7 textures"), over.toString());
    }
}
```

Read `GbufferSamplersTest.fragment` first and match its argument form; if it does not accept a multi-digit draw buffer string as used here, write the fragments out by hand in this test.

- [ ] **Step 3: Run it.** `./gradlew :core:test --tests '*SkyHandStageTest*' --console=plain`. Expected: compilation fails (`PassStage`, the new kinds).

- [ ] **Step 4: `PassStage`, `DrawKind`, `ProgramSelector`, `SamplerNames`.**

```java
package dev.afterglow.core;

/** The passes of the game's frame a pack's gbuffer programs draw in, in frame order. Each has its own attachments. */
public enum PassStage {
    SKY,
    OPAQUE,
    TRANSLUCENT,
    HAND;

    /** True for the stages drawn after opaque geometry: their programs may read the depth captured before them. */
    public boolean afterOpaque() {
        return this == TRANSLUCENT || this == HAND;
    }
}
```

`DrawKind` (keep its class comment, add the last two sentences):

```java
/**
 * The kinds of draw a pack's gbuffer program can serve. Solid and cutout differ only by a shader define.
 * Translucent terrain is drawn in the second stage of the main pass, after the deferred programs.
 * The sky is drawn before the main pass and the hand after the level, each in a pass of its own. A kind has one
 * vertex layout: the sunrise has a vertex colour, the sun and moon a texture coordinate, the sky disc and stars neither.
 */
public enum DrawKind {
    TERRAIN(PassStage.OPAQUE, "terrain"),
    ENTITY(PassStage.OPAQUE, "entities"),
    TRANSLUCENT_TERRAIN(PassStage.TRANSLUCENT, "translucent terrain"),
    SKY_BASIC(PassStage.SKY, "the sky and stars"),
    SKY_SUNRISE(PassStage.SKY, "the sunrise"),
    SKY_TEXTURED(PassStage.SKY, "the sun and moon"),
    HAND(PassStage.HAND, "the hand");

    private final PassStage stage;
    private final String description;

    DrawKind(PassStage stage, String description) {
        this.stage = stage;
        this.description = description;
    }

    public PassStage stage() {
        return stage;
    }

    /** For messages: what this kind draws. */
    public String description() {
        return description;
    }

    /** True for the kinds drawn with the terrain vertex format. */
    public boolean isTerrain() {
        return this == TERRAIN || this == TRANSLUCENT_TERRAIN;
    }

    public boolean translucent() {
        return stage == PassStage.TRANSLUCENT;
    }

    public boolean isSky() {
        return stage == PassStage.SKY;
    }
}
```

`ProgramSelector`: add `"gbuffers_skybasic", "gbuffers_skytextured", "gbuffers_hand"` to `GBUFFER_NAMES`, and replace `select`'s body:

```java
        String specific = switch (kind) {
            case TERRAIN -> "gbuffers_terrain";
            case ENTITY -> "gbuffers_entities";
            case TRANSLUCENT_TERRAIN -> "gbuffers_water";
            case SKY_BASIC, SKY_SUNRISE -> "gbuffers_skybasic";
            case SKY_TEXTURED -> "gbuffers_skytextured";
            case HAND -> "gbuffers_hand";
        };
        if (available.contains(specific)) {
            return Optional.of(specific);
        }
        // The sky is unlit: its fallbacks skip the lit program, and an untextured draw can only use the basic one.
        List<String> fallbacks = switch (kind) {
            case SKY_BASIC, SKY_SUNRISE -> List.of("gbuffers_basic");
            case SKY_TEXTURED -> List.of("gbuffers_textured", "gbuffers_basic");
            default -> SHARED;
        };
        return fallbacks.stream().filter(available::contains).findFirst();
```

`SamplerNames`: add

```java
    /** The scene's depth before translucent geometry and without the hand: what depthtex2 reads. */
    public static final int DEPTH_NO_HAND = -9;
```

map `depthtex2` to it, and change the comment of `DEPTH` to "The scene's depth at the end of the level, with the hand once it is drawn." and of `DEPTH_NO_TRANSLUCENTS` to end "...; with the hand once it is drawn: what depthtex1 reads."

- [ ] **Step 5: `VertexLayout`.** Split `SHARED` so the sky layouts can supply their own colour and texture coordinate:

```java
    private static final String ATTRIBUTES = """
        #define afterglow_Color Color
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        """;

    /** Lightmap coordinates arrive as 0..240 integers; legacy packs expect this matrix to scale them to 0..1. */
    private static final String MATRICES = """
        #define afterglow_ModelView ModelViewMat
        #define afterglow_Projection ProjMat
        #define afterglow_MVP (ProjMat * ModelViewMat)
        #define afterglow_NormalMatrix mat3(ModelViewMat)
        #define afterglow_ftransform() (afterglow_MVP * afterglow_Vertex)
        const mat4 afterglow_TextureMatrix[2] = mat4[2](mat4(1.0),
            mat4(1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0 / 256.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 1.0 / 32.0, 1.0 / 32.0, 0.0, 1.0));
        """;

    private static final String SHARED = ATTRIBUTES + MATRICES;
```

Then, after `ENTITY`:

```java
    /**
     * The sky is drawn with position-only vertices: its colour (the sky colour, the brightness of the stars, the
     * tint of the sun) is the game's colour modulator, and it is fully sky-lit.
     */
    private static final String SKY = """
        #include <minecraft:dynamictransforms.glsl>
        #include <minecraft:projection.glsl>
        layout(location = 0) in vec3 Position;
        #define afterglow_Vertex vec4(Position, 1.0)
        #define afterglow_Normal vec3(0.0, 1.0, 0.0)
        #define afterglow_MultiTexCoord1 vec4(240.0, 240.0, 0.0, 1.0)
        """;

    private static final String SKY_BASIC = SKY + """
        #define afterglow_Color ColorModulator
        #define afterglow_MultiTexCoord0 vec4(0.0, 0.0, 0.0, 1.0)
        """ + MATRICES;

    private static final String SKY_SUNRISE = SKY + """
        layout(location = 1) in vec4 Color;
        #define afterglow_Color (Color * ColorModulator)
        #define afterglow_MultiTexCoord0 vec4(0.0, 0.0, 0.0, 1.0)
        """ + MATRICES;

    private static final String SKY_TEXTURED = SKY + """
        layout(location = 1) in vec2 UV0;
        #define afterglow_Color ColorModulator
        #define afterglow_MultiTexCoord0 vec4(UV0, 0.0, 1.0)
        """ + MATRICES;
```

and `of`:

```java
    public static VertexLayout of(DrawKind kind) {
        if (kind.isTerrain()) {
            return new VertexLayout(kind, TERRAIN + TERRAIN_CONSTANTS, "", TERRAIN_FRAGMENT_PRELUDE, TERRAIN_ATLAS_EPILOGUE, EPILOGUE, "");
        }
        String prelude = switch (kind) {
            case SKY_BASIC -> SKY_BASIC;
            case SKY_SUNRISE -> SKY_SUNRISE;
            case SKY_TEXTURED -> SKY_TEXTURED;
            default -> ENTITY;
        };
        return new VertexLayout(kind, prelude, "", "", "", EPILOGUE, "");
    }
```

If probe answer 1 or 2 differs from these formats (attribute order or an extra attribute), follow the probe and adjust the layout and `skyLayoutsReadTheColourModulator` together. If `END_SKY` has a colour attribute, it is not mapped in Task 5 and the ledger and README say the End sky stays the game's.

- [ ] **Step 6: `PackCompiler`.** `CompiledPack`: add components `int[] skyTargets, int[] handTargets` after `translucentTargets` (before `settings`), document them in the record comment ("skyTargets and handTargets are the attachments of the sky pass and the hand pass, empty when the pack has no program for them"), and add

```java
        /** The attachments of one stage: colour buffer numbers in rising order, buffer 0 first when there are any. */
        public int[] targets(PassStage stage) {
            return switch (stage) {
                case SKY -> skyTargets;
                case OPAQUE -> gbufferTargets;
                case TRANSLUCENT -> translucentTargets;
                case HAND -> handTargets;
            };
        }
```

`Gbuffers` becomes `private record Gbuffers(List<GbufferProgram> programs, Map<PassStage, int[]> targets, boolean readsBlockId) {}` with the empty form `new Gbuffers(List.of(), emptyTargets(), false)` where

```java
    private static Map<PassStage, int[]> emptyTargets() {
        Map<PassStage, int[]> targets = new java.util.EnumMap<>(PassStage.class);
        for (PassStage stage : PassStage.values()) {
            targets.put(stage, new int[0]);
        }
        return targets;
    }
```

and `compile` passes `gbuffers.targets().get(PassStage.OPAQUE)`, `.get(TRANSLUCENT)`, `.get(SKY)`, `.get(HAND)` to the record. In `compileGbuffers`:

- replace the two `TreeSet`s with `Map<PassStage, TreeSet<Integer>> stageSets` (one empty set per stage); a kind's draw buffers go into `stageSets.get(kind.stage())`;
- buffer 0 is added to every stage that has a selected kind:

```java
        // Buffer 0 is the game's own target: attached in every stage that has a program.
        Map<PassStage, int[]> stageTargets = emptyTargets();
        for (PassStage stage : PassStage.values()) {
            if (selected.keySet().stream().anyMatch(k -> k.stage() == stage)) {
                stageSets.get(stage).add(0);
            }
            stageTargets.put(stage, stageSets.get(stage).stream().mapToInt(Integer::intValue).toArray());
        }
```

- in the per-kind loop, `int[] targets = stageTargets.get(kind.stage());` replaces `stageTargets`'s old meaning (rename the local accordingly), and the depth rule becomes

```java
                // A stage after the opaque one may read the depth captured before it; nothing may read the depth being written.
                boolean captured = slot == SamplerNames.DEPTH_NO_TRANSLUCENTS || slot == SamplerNames.DEPTH_NO_HAND;
                if (slot == SamplerNames.DEPTH || (captured && !kind.stage().afterOpaque())) {
```

- directly after the sampler loop, before `warnAboutShadowSamplers`:

```java
            if (kind.isSky()) {
                // The sky's pipelines bind no lightmap, and only the sun and moon have a texture.
                String missing = samplers.contains("Sampler2") ? "the lightmap"
                    : kind != DrawKind.SKY_TEXTURED && samplers.contains("Sampler0") ? "a texture" : null;
                if (missing != null) {
                    warnings.add(program.name() + " is not used for " + kind.description() + ": it samples " + missing
                        + ", which that part of the sky is drawn without");
                    continue;
                }
            }
```

- the return is `new Gbuffers(List.copyOf(gbufferPrograms), stageTargets, anyReadsBlockId)`.

In `compileShadow`'s sampler loop add `|| slot == SamplerNames.DEPTH_NO_HAND` to the "does not provide there" condition.

- [ ] **Step 7: Run everything.** `./gradlew :core:test --console=plain`. Expected: `SkyHandStageTest` passes. Older tests that pin how many kinds a shared program serves, or that use `gbuffers_hand` as their example of a program Afterglow does not load (`PackLoadingTest`, after slice 8), fail: update each to the new truth (`gbuffers_weather` is the next unloaded name) and record each as a ruling in the ledger with what it pinned. Any other failure is a defect: fix the code, not the test.

- [ ] **Step 8: The survey.** `AFTERGLOW_SURVEY_PACK=run/shaderpacks/ComplementaryReimagined_r5.9.3.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun --console=plain`, read `core/build/pack-survey.txt`: `gbuffers_hand`, `gbuffers_skybasic` and `gbuffers_skytextured` must have nothing stopping them. Whatever stops one is a defect of this task (fix with a test first) or a feature outside the slice (record it; that kind is then drawn by the game for Complementary and Task 7's README says so).

- [ ] **Step 9: Commit** `Compile sky and hand programs against their own stages`.

---

### Task 5: The sky stage and the hand stage in the game

**Files:**
- Modify: `src/main/java/dev/afterglow/mod/VanillaMapping.java`, `PipelineVariants.java`, `GbufferPass.java`, `PassRunner.java:175-177,290-318,412-457,806-837` and its `close()`, `PackManager.java`
- Modify: `src/main/java/dev/afterglow/mod/mixin/SkyRendererMixin.java`, `GameRendererMixin.java`
- Modify: `src/main/java/dev/afterglow/mod/ShadowVariants.java` (its `VanillaMapping.kindOf` call, if it has one)

**Interfaces:**
- Consumes: `CompiledPack.targets(PassStage)`, `DrawKind.stage()`; probe answers 1, 3 and 6.
- Produces: `GbufferPass.openSky(...)`, `openHand(...)` (same six parameters as `open`), `GbufferPass.takeHandDepth()`; `PassRunner.hasStage(PassStage)`, `variants(PassStage)`, `attachExtras(RenderPassDescriptor.Builder, GpuTextureView, PassStage, boolean firstOpen)`; `VanillaMapping.kindOf(RenderPipeline, PassStage)`.

- [ ] **Step 1: `VanillaMapping`.** Replace the class body:

```java
    private static final Map<PassStage, Map<RenderPipeline, DrawKind>> KINDS = new EnumMap<>(PassStage.class);

    static {
        for (PassStage stage : PassStage.values()) {
            KINDS.put(stage, new IdentityHashMap<>());
        }
        register(RenderPipelines.SOLID_TERRAIN, DrawKind.TERRAIN);
        register(RenderPipelines.SOLID_TERRAIN_MULTIDRAW, DrawKind.TERRAIN);
        register(RenderPipelines.CUTOUT_TERRAIN, DrawKind.TERRAIN);
        register(RenderPipelines.CUTOUT_TERRAIN_MULTIDRAW, DrawKind.TERRAIN);
        register(RenderPipelines.TRANSLUCENT_TERRAIN, DrawKind.TRANSLUCENT_TERRAIN);
        register(RenderPipelines.TRANSLUCENT_TERRAIN_MULTIDRAW, DrawKind.TRANSLUCENT_TERRAIN);
        register(RenderPipelines.ENTITY_SOLID, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_SOLID_Z_OFFSET_FORWARD, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT_CULL, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT, DrawKind.ENTITY);
        register(RenderPipelines.ENTITY_CUTOUT_Z_OFFSET, DrawKind.ENTITY);
        register(RenderPipelines.SKY, DrawKind.SKY_BASIC);
        register(RenderPipelines.STARS, DrawKind.SKY_BASIC);
        register(RenderPipelines.SUNRISE_SUNSET, DrawKind.SKY_SUNRISE);
        register(RenderPipelines.CELESTIAL, DrawKind.SKY_TEXTURED);
        register(RenderPipelines.END_SKY, DrawKind.SKY_TEXTURED);
        // In the hand's pass the arm and what it holds are the pack's hand program's, whatever the pipeline,
        // as long as the vertices are the entity format that program is compiled for.
        for (RenderPipeline pipeline : List.of(RenderPipelines.ENTITY_SOLID, RenderPipelines.ENTITY_CUTOUT,
                RenderPipelines.ENTITY_CUTOUT_CULL, RenderPipelines.ENTITY_TRANSLUCENT, RenderPipelines.ENTITY_TRANSLUCENT_CULL,
                RenderPipelines.ITEM_CUTOUT, RenderPipelines.ITEM_TRANSLUCENT)) {
            if (pipeline.getVertexFormatBindings().equals(RenderPipelines.ENTITY_SOLID.getVertexFormatBindings())) {
                register(pipeline, DrawKind.HAND);
            }
        }
    }

    private VanillaMapping() {}

    /** Registers a pipeline for the stage its kind is drawn in. */
    public static void register(RenderPipeline pipeline, DrawKind kind) {
        KINDS.get(kind.stage()).put(pipeline, kind);
    }

    /** The kind a pipeline draws in one stage, or null when the game's own shader stays. */
    public static DrawKind kindOf(RenderPipeline pipeline, PassStage stage) {
        return KINDS.get(stage).get(pipeline);
    }
```

Use the hand list the probe found (answer 3): add a pipeline the probe saw in the hand pass with the entity format, remove one it showed is never bound there. Leave `END_SKY` out if Task 4 Step 5 said so.

- [ ] **Step 2: `PipelineVariants`.** The constructor takes `PassStage stage` in place of `boolean translucentStage`; keep a field `stage`; `targets = pack.targets(stage)`; a program belongs when `program.kind().stage() == stage`. Replace each use of `translucentStage`: in `build`, `written && translucentStage` becomes `written && stage == PassStage.TRANSLUCENT`; `stageName()` returns `stage.name().toLowerCase(Locale.ROOT)`, except `"gbuffers"` for `OPAQUE` so existing identifiers do not change; the log line names `stageName()`. `VanillaMapping.kindOf(original)` becomes `kindOf(original, stage)`. In `warm()`, the sky and hand stages compile only what they route:

```java
                // The sky and hand passes bind a handful of pipelines: compile those the pack draws, the rest on first use.
                if ((stage == PassStage.SKY || stage == PassStage.HAND)
                        && programs.get(VanillaMapping.kindOf(pipeline, stage)) == null) {
                    continue;
                }
                build(pipeline);
```

(`programs.get(null)` is null for an `EnumMap`: guard with a local `DrawKind kind` and `kind == null ||`.) In `get()`, the "non-vanilla pipeline" log line is only true for the other two stages: wrap it in `if (stage == PassStage.OPAQUE || stage == PassStage.TRANSLUCENT)`.

- [ ] **Step 3: `PassRunner`.** Replace `translucentVariants` with `private final Map<PassStage, PipelineVariants> stageVariants = new EnumMap<>(PassStage.class);` and the end of `init()` (from `variants = new PipelineVariants(...)`):

```java
        variants = new PipelineVariants(pack, generation, formats, PassStage.OPAQUE);
        stageVariants.put(PassStage.OPAQUE, variants);
        // ...the colortex0 format warning, unchanged...
        if (hasGbuffers()) {
            for (int buffer : pack.gbufferTargets()) {
                used[buffer] = true;
            }
            variants.warm();
        }
        for (PassStage stage : List.of(PassStage.SKY, PassStage.TRANSLUCENT, PassStage.HAND)) {
            if (!hasStage(stage)) {
                continue;
            }
            for (int buffer : pack.targets(stage)) {
                used[buffer] = true;
            }
            PipelineVariants staged = new PipelineVariants(pack, generation, formats, stage);
            stageVariants.put(stage, staged);
            staged.warm();
        }
```

```java
    /** True when the pack has a program drawn in that stage. */
    public boolean hasStage(PassStage stage) {
        return pack.targets(stage).length > 0;
    }

    public boolean hasTranslucentStage() {
        return hasStage(PassStage.TRANSLUCENT);
    }

    /** The variants for the stage that is open; a stage the pack has no program for keeps the game's pipelines. */
    public VariantSource variants(PassStage stage) {
        return stageVariants.get(stage);
    }

    public boolean hasGbuffers() {
        for (PassStage stage : PassStage.values()) {
            if (hasStage(stage)) {
                return true;
            }
        }
        return false;
    }
```

`GbufferPass.variants()` already copes with a null source. In `close()`, close every value of `stageVariants` where `variants` and `translucentVariants` are closed today. `attachExtras`:

```java
    /**
     * Adds the extra buffers of one stage as attachments 1.. of its pass. Only the opaque stage's first opening
     * clears them, and not a buffer the sky stage has already written this frame.
     */
    void attachExtras(RenderPassDescriptor.Builder descriptor, GpuTextureView mainColor, PassStage stage, boolean firstOpen) {
        // ...the size check, unchanged...
        int[] targets = pack.targets(stage);
        for (int slot = 1; slot < targets.length; slot++) {
            boolean clear = firstOpen && stage == PassStage.OPAQUE && !contains(pack.skyTargets(), targets[slot]);
            if (clear) {
                descriptor.withColorAttachment(frontView[targets[slot]], CLEAR_ZERO);
            } else {
                descriptor.withColorAttachment(frontView[targets[slot]]);
            }
        }
    }

    private static boolean contains(int[] sorted, int value) {
        return java.util.Arrays.binarySearch(sorted, value) >= 0;
    }
```

and in `beginFrame`, replace the translucent-only clear loop:

```java
        // The opaque stage clears its extra buffers when the main pass opens. A buffer the sky stage writes must be
        // clear before that, and one only a later stage attaches is never cleared there: both are cleared here.
        for (int buffer = 1; buffer < 8; buffer++) {
            boolean later = contains(pack.translucentTargets(), buffer) || contains(pack.handTargets(), buffer);
            if (front[buffer] != null
                    && (contains(pack.skyTargets(), buffer) || (later && !contains(pack.gbufferTargets(), buffer)))) {
                device.createCommandEncoder().clearColorTexture(front[buffer], ZERO);
            }
        }
```

In `bindGbufferSamplers`, the depth branch becomes

```java
            } else if (buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS || buffer == SamplerNames.DEPTH_NO_HAND) {
                // Only a program of a stage after the opaque one gets this far with a depth sampler. The hand's pass
                // of a pack with no split reads the depth captured when the level ended.
                pass.setUniform(sampler, depthPreValid ? depthPreView : depthCopyView, nearest);
```

and in `bindSamplers` add, after the `DEPTH_NO_TRANSLUCENTS` branch, the same line for `DEPTH_NO_HAND` (`depthPreValid ? depthPreView : depthCopyView`); Task 6 changes the other two.

- [ ] **Step 4: `GbufferPass`.** Replace `private static boolean translucentStage;` by `private static PassStage stage = PassStage.OPAQUE;`; `open` sets `stage = PassStage.OPAQUE` and calls `runner.attachExtras(descriptor, color, PassStage.OPAQUE, true)`; `beforeTransparency` sets `stage = active.hasTranslucentStage() ? PassStage.TRANSLUCENT : PassStage.OPAQUE` and calls `attachExtras(descriptor, color, stage, false)`, and its failure branch and `close()` set `stage = PassStage.OPAQUE`; `variants()` returns `runner.variants(stage)`. Add:

```java
    /** True once each hook has run: a pack with a program for that pass warns when its hook never does. */
    public static boolean skyHookSeen;
    public static boolean handHookSeen;
    /** The depth texture of this frame's hand pass, or null when no hand has been drawn yet this frame. */
    private static GpuTextureView handDepth;

    /** Opens the game's sky pass, with the pack's sky buffers attached when it has sky programs. */
    public static RenderPass openSky(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                     Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        skyHookSeen = true;
        return openStage(PassStage.SKY, encoder, label, color, clear, depth, depthClear);
    }

    /** Opens the game's hand pass likewise, and remembers its depth texture for the composites. */
    public static RenderPass openHand(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                      Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        handHookSeen = true;
        handDepth = depth;
        return openStage(PassStage.HAND, encoder, label, color, clear, depth, depthClear);
    }

    /** The hand pass's depth texture, once per frame: null when the hand was not drawn. */
    public static GpuTextureView takeHandDepth() {
        GpuTextureView taken = handDepth;
        handDepth = null;
        return taken;
    }

    private static RenderPass openStage(PassStage opened, CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                        Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        PackManager packs = AfterglowMod.packs();
        PassRunner runner = packs == null ? null : packs.activeGbufferRunner();
        if (runner == null || !runner.hasStage(opened)) {
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        RenderPass pass;
        try {
            RenderPassDescriptor.Builder descriptor = RenderPassDescriptor.builder(label).withColorAttachment(color, clear);
            runner.attachExtras(descriptor, color, opened, false);
            pass = encoder.createRenderPass(descriptor.withDepthAttachment(depth, depthClear).build());
        } catch (RuntimeException e) {
            // The game must still get its pass: open the ordinary one and turn the pack off after this frame.
            packs.failDuringFrame("the " + opened.name().toLowerCase(java.util.Locale.ROOT)
                + " pass could not be opened with the pack's buffers: " + e.getMessage(), e);
            return encoder.createRenderPass(label, color, clear, depth, depthClear);
        }
        active = runner;
        stage = opened;
        return pass;
    }
```

`RenderPassDescriptor.Builder.withColorAttachment(color, clear)` with an empty `clear` is what `open` already relies on.

- [ ] **Step 5: The mixins.** In `SkyRendererMixin` add (imports as in `LevelRendererMixin`):

```java
    /** The sky has a pass of its own before the main one. require = 0: if a game update moves it, the game draws the sky. */
    @Redirect(method = "render", require = 0, at = @At(value = "INVOKE",
        target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
    private RenderPass afterglow$openSkyPass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color,
                                             Optional<Vector4fc> clear, GpuTextureView depth, OptionalDouble depthClear) {
        return GbufferPass.openSky(encoder, label, color, clear, depth, depthClear);
    }

    @Inject(method = "render", at = @At("RETURN"), require = 0)
    private void afterglow$skyPassDone(CallbackInfo ci) {
        GbufferPass.close();
    }
```

In `GameRendererMixin` add the same pair on `renderItemInHand`, calling `GbufferPass.openHand` and, at `RETURN`, `GbufferPass.close()`, with the comment "The hand has a pass of its own after the level. require = 0: if a game update moves it, the game draws the hand and no hand depth reaches the pack."

- [ ] **Step 6: `PackManager`.** At the top of `endOfLevel()` add `com.mojang.renderpearl.api.textures.GpuTextureView handDepth = GbufferPass.takeHandDepth();` (Task 6 uses it; taking it every frame is what keeps one frame's hand out of the next). After the frame-timer lines add:

```java
        // The sky is not drawn in every dimension and the hand not in every view, so a hook that has not run yet
        // proves nothing at first. After this many frames with the pack on it is worth saying once.
        if (runner != null && config.enabled && ++framesWithPack == 600) {
            if (runner.hasStage(PassStage.SKY) && !GbufferPass.skyHookSeen) {
                AfterglowMod.LOGGER.warn("The sky hook has not run in 600 frames; if a sky has been on screen, the game is drawing it and the pack's sky programs are not used");
            }
            if (runner.hasStage(PassStage.HAND) && !GbufferPass.handHookSeen) {
                AfterglowMod.LOGGER.warn("The hand hook has not run in 600 frames; if the hand has been on screen, the game is drawing it and the pack cannot tell it from the world");
            }
        }
```

with a field `private int framesWithPack;` reset to 0 in `reload()`.

- [ ] **Step 7: Build.** `./gradlew build --console=plain`: compiles, all tests pass (state the count).

- [ ] **Step 8: In game: the test pack.** Copy `testpacks/afterglow-sky-hand-test` into `run/shaderpacks/`.

```bash
bash .superpowers/sdd/shot.sh s9-test-vk vulkan afterglow-sky-hand-test "" 10 "-Dafterglow.screenshotPitch=-20 -Dafterglow.screenshotCompare=true"
bash .superpowers/sdd/shot.sh s9-test-gl opengl afterglow-sky-hand-test "" 10 "-Dafterglow.screenshotPitch=-20"
bash .superpowers/sdd/shot.sh s9-test-night vulkan afterglow-sky-hand-test "" 12 "-Dafterglow.screenshotPitch=-40 -Dafterglow.screenshotCommand=\"time set midnight\""
bash .superpowers/sdd/shot.sh s9-test-noon vulkan afterglow-sky-hand-test "" 10 "-Dafterglow.screenshotCommand=\"time set noon\""
```

Expected, both backends: the sky teal, the sun (or at night the moon) magenta, stars teal dots at night, no clouds, the hand in orange shades with blue added (its mark), terrain as the game draws it, no errors in the log; the log names how many variants each of the sky and hand stages compiled and in how long (a handful, not 102); the `-off` picture is the game's own with clouds. Green on the hand comes in Task 6. Review Focus 1 is this pack: it has no terrain program. Leave the world at noon.

- [ ] **Step 9: Regression.** Each of the slice 1 to 8 test packs on Vulkan, and the terrain, shadow and water packs on OpenGL, as slice 8's Task 4 did (`shot.sh sN-name backend pack`): each loads with no errors, and `afterglow-broken` fails with its message. Look at the water and shadow pictures and at one pack that has a `gbuffers_basic` or `gbuffers_textured` (its sky is now drawn by that program, or left to the game with the warning of Review Focus 4): record which, per pack, in the ledger.

- [ ] **Step 10: Commit** `Draw the sky and the hand with the pack's programs in their own stages`.

---

### Task 6: The hand's depth for the composites

**Files:**
- Create: `core/src/main/java/dev/afterglow/core/HandDepth.java`
- Create: `core/src/test/java/dev/afterglow/core/HandDepthTest.java`
- Modify: `src/main/java/dev/afterglow/mod/PassRunner.java` (fields, `init`, `ensureSize`, `closeSizedTextures`, `beginFrame`, `bindSamplers`), `PackManager.java` (`endOfLevel`)

**Interfaces:**
- Consumes: `GbufferPass.takeHandDepth()` (Task 5); probe answer 4.
- Produces: `HandDepth.NEAR`, `HandDepth.RANGE`, `HandDepth.map(float)`, `HandDepth.MERGE_FRAGMENT`; `PassRunner.mergeHandDepth(CameraRenderState, GpuTextureView)`.

- [ ] **Step 1: Write the failing test** `HandDepthTest.java`:

```java
package dev.afterglow.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.afterglow.core.GlslRewriter.Stage;
import java.util.Optional;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

class HandDepthTest {
    @Test
    void theHandLandsInTheRangeLoadersGiveIt() {
        assertEquals(0.4375f, HandDepth.map(0f), 0f);
        assertEquals(0.5625f, HandDepth.map(1f), 0f);
        assertEquals(0.5f, HandDepth.map(0.5f), 0f);
        // Every depth the hand can have is below what packs test against, and a far-plane world pixel is not.
        assertTrue(HandDepth.map(0.999999f) < 0.56f + 0.0026f);
        assertTrue(HandDepth.map(0.98f) < 0.56f);
    }

    @Test
    void aPixelTheHandDidNotTouchReadsAsFarInBothConventions() {
        // The game clears the hand's depth to its far value: 1 with ordinary depth, 0 with reversed depth.
        Matrix4f ordinary = new Matrix4f().perspective(1.2f, 1.5f, 0.05f, 100f, true);
        DepthConvention o = DepthConvention.detect(ordinary, true);
        assertEquals(1f, 1f * o.depthScale() + o.depthOffset(), 0f);
        Matrix4f reversed = new Matrix4f().perspective(1.2f, 1.5f, 100f, 0.05f, true);
        DepthConvention r = DepthConvention.detect(reversed, true);
        assertEquals(1f, 0f * r.depthScale() + r.depthOffset(), 0f);
    }

    @Test
    void theMergeShaderCompilesAndCarriesTheConstants() {
        try (ShadercValidator validator = new ShadercValidator()) {
            assertEquals(Optional.empty(), validator.validate(HandDepth.MERGE_FRAGMENT, Stage.FRAGMENT, "hand depth"));
        }
        assertTrue(HandDepth.MERGE_FRAGMENT.contains("0.4375") && HandDepth.MERGE_FRAGMENT.contains("0.125"));
    }
}
```

The first test's fourth assertion states the known edge honestly: the far end of the hand's range (0.5625) is just above the 0.56 packs compare with, as it is on OptiFine and Iris; a hand is never that deep. If `DepthConvention.detect` does not call a swapped near/far perspective "reversed", build the reversed matrix the way `ShadowMatricesTest` or `FrameStatesTest` does.

- [ ] **Step 2: Run it.** `./gradlew :core:test --tests '*HandDepthTest*' --console=plain`. Expected: compilation fails, `HandDepth` does not exist.

- [ ] **Step 3: `HandDepth`.**

```java
package dev.afterglow.core;

/**
 * Where the hand sits in the depth a pack reads. OptiFine and Iris draw the hand with its clip-space depth
 * scaled by 0.125, which puts it between 0.4375 and 0.5625 whatever is behind it; packs recognise the hand by
 * that range. Afterglow lets the game draw the hand into its own cleared depth and maps that depth afterwards.
 */
public final class HandDepth {
    public static final float NEAR = 0.4375f;
    public static final float RANGE = 0.125f;

    private HandDepth() {}

    /** legacyDepth is the hand pass's depth in the legacy convention: 0 at the near plane, 1 at the far plane. */
    public static float map(float legacyDepth) {
        return NEAR + legacyDepth * RANGE;
    }

    /**
     * A full-screen fragment stage: the world's depth (already in the legacy convention) where the hand pass left
     * its depth at the far value, the mapped hand depth elsewhere. Scale and Offset turn the hand pass's stored
     * depth into the legacy convention.
     */
    public static final String MERGE_FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        uniform sampler2D WorldSampler;
        uniform sampler2D HandSampler;
        layout(std140) uniform DepthConfig {
            float Scale;
            float Offset;
        };
        layout(location = 0) in vec2 texCoord;
        layout(location = 0) out vec4 fragColor;
        void main() {
            float hand = texture(HandSampler, texCoord).r * Scale + Offset;
            fragColor = hand < 1.0 ? vec4(0.4375 + hand * 0.125) : texture(WorldSampler, texCoord);
        }
        """;
}
```

Run the test: passes.

- [ ] **Step 4: `PassRunner`.** Fields beside `depthPre`:

```java
    /** depthCopy and depthPre with the hand's depth merged in: what depthtex0 and depthtex1 read once the hand is drawn. */
    private GpuTexture depthWithHand;
    private GpuTextureView depthWithHandView;
    private GpuTexture depthPreWithHand;
    private GpuTextureView depthPreWithHandView;
    private boolean handDepthValid;
    private CompiledRenderPipeline handDepthPipeline;
```

In `init()` after `depthPipeline`:

```java
        handDepthPipeline = buildPipeline("internal/hand_depth", SCREEN_VERTEX, dev.afterglow.core.HandDepth.MERGE_FRAGMENT,
            List.of("WorldSampler", "HandSampler"), List.of("DepthConfig"), GpuFormat.R32_FLOAT);
```

In `ensureSize()` create the two textures and views like `depthPre` (labels `"afterglow depth with hand"`, `"afterglow depth before translucents with hand"`); in `closeSizedTextures()` close and null them; in `beginFrame` set `handDepthValid = false;` beside `depthPreValid = false;`. Then:

```java
    /**
     * Called at the end of the level when the game drew a hand this frame. The game cleared that pass's depth
     * first, so every pixel the hand did not touch is at the far value.
     */
    void mergeHandDepth(CameraRenderState camera, GpuTextureView handDepth) {
        if (currentState == null || !ensureSize()) {
            return;
        }
        CommandEncoder encoder = device.createCommandEncoder();
        DepthConvention convention = DepthConvention.detect(camera.projectionMatrix, device.getDeviceInfo().isZZeroToOne());
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = stack.malloc(16).order(ByteOrder.nativeOrder());
            data.putFloat(0, convention.depthScale()).putFloat(4, convention.depthOffset()).putFloat(8, 0f).putFloat(12, 0f);
            encoder.writeToBuffer(depthConfig.slice(), data);
        }
        GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        mergeInto(encoder, depthCopyView, handDepth, depthWithHandView, nearest);
        mergeInto(encoder, depthPreValid ? depthPreView : depthCopyView, handDepth, depthPreWithHandView, nearest);
        handDepthValid = true;
    }

    private void mergeInto(CommandEncoder encoder, GpuTextureView world, GpuTextureView hand, GpuTextureView into, GpuSampler nearest) {
        drawPass(encoder, "afterglow hand depth", handDepthPipeline, List.of(into), pass -> {
            pass.setUniform("WorldSampler", world, nearest);
            pass.setUniform("HandSampler", hand, nearest);
            pass.setUniform("DepthConfig", depthConfig);
        });
    }
```

In `bindSamplers` the two depth branches become:

```java
            } else if (buffer == SamplerNames.DEPTH) {
                // In the deferred stage, the depth captured for it; a late deferred stage has none of its own.
                // For the composites, with the hand once it has been drawn.
                pass.setUniform(sampler, deferred ? (depthPreValid ? depthPreView : depthCopyView)
                    : handDepthValid ? depthWithHandView : depthCopyView, nearest);
            } else if (buffer == SamplerNames.DEPTH_NO_TRANSLUCENTS) {
                pass.setUniform(sampler, !deferred && handDepthValid ? depthPreWithHandView
                    : depthPreValid ? depthPreView : depthCopyView, nearest);
```

If probe answer 4 said the hand pass uses the game's main depth texture and a depth texture cannot be sampled right after being an attachment on one backend, copy it first with the existing `depthPipeline` into a scratch R32 texture and merge from that; record it in the ledger.

- [ ] **Step 5: `PackManager.endOfLevel`.** Inside the `try`, before `if (wantsDeferred())`:

```java
                if (handDepth != null) {
                    runner.mergeHandDepth(frameCamera, handDepth);
                }
```

- [ ] **Step 6: In game.** Build, then:

```bash
bash .superpowers/sdd/shot.sh s9-depth-vk vulkan afterglow-sky-hand-test "" 10
bash .superpowers/sdd/shot.sh s9-depth-gl opengl afterglow-sky-hand-test "" 10
bash .superpowers/sdd/shot.sh s9-depth-back vulkan afterglow-sky-hand-test "" 10 "-Dafterglow.screenshotCamera=back"
```

Expected: in the first two, the hand and nothing else has green and blue added (green from `depthtex0`, blue from the hand program's mark), and no pixel anywhere has red added (`depthtex2` has no hand); terrain close to the camera is not green. In the third (Review Focus 2) no hand is drawn and no pixel is green, blue or red. No errors in the log.

- [ ] **Step 7: Commit** `Give the composites the hand's depth where packs expect it`.

---

### Task 7: Complementary's sky and hand, the README, and what it costs

**Files:**
- Modify: `README.md` (status paragraph, test pack list, "Trying real packs")
- Modify: `.superpowers/sdd/slice9-report.md` (git-ignored ledger)

**Interfaces:**
- Consumes: everything above.

- [ ] **Step 1: What the new stages cost.** Frame times are only comparable back to back, so the "before" is a copy of the pack without the new programs, run in the same sitting: with Python `zipfile`, write `run/shaderpacks/s9-comp-nosh.zip` from the user's zip, leaving out every `gbuffers_hand`, `gbuffers_skybasic` and `gbuffers_skytextured` file (never committed). Run each pack once from the same view with `-Dafterglow.frameTimes=true` and record, for both, the frame time of the second window and the log's variant compile line for every stage.

- [ ] **Step 2: The pictures.** Complementary at its defaults on Vulkan, pack on and off from the same view (`screenshotCompare`): level with the hand in view; looking up (`screenshotPitch=-40`); the same two at night (`screenshotCommand="time set midnight"`, then set noon again); and with `EXTRA='"options": {"SHADOW_QUALITY": "-1"}'` on OpenGL, level. Read every picture. For each, write into the ledger what the hand looks like (lit by the pack or flat, fogged or not under the pack's tone mapping), whether vanilla clouds are gone, whether sun, moon and stars are there once and look like the pack's, and anything wrong.

- [ ] **Step 3: Judge.** If a picture is wrong, find out why before writing the README (superpowers:systematic-debugging; `-Dafterglow.noComposites=true` separates the stages). A defect of this slice is fixed with a test first and a commit of its own. One that needs a feature outside the slice (the `renderStage` uniform, `gbuffers_hand_water`, a held translucent item, the sun's atlas height from probe answer 5) is recorded for the README.

- [ ] **Step 4: The README.** Rewrite from what was seen, in the README's own voice:
- the status paragraph: slice 9, what is now drawn by the pack (sky, sun and moon, stars, the hand) and what still is not (clouds a pack leaves on, weather, particles, block entities, translucent entities), and that `clouds`, `sun` and `moon` in `shaders.properties` are honoured;
- the test pack list: `afterglow-sky-hand-test` and what its colours mean;
- Complementary's entry: the program list with the new stages, what is on screen (including the light shafts under water from the user's picture of 2026-10-11, which the entry says were not seen), load time, the variant compile times per stage, the frame times of Step 1;
- "What still differs": remove what is fixed; add that the hand is drawn after the deferred programs and translucent terrain, so what those add to solids does not reach it; that the hand's depth is merged afterwards and `gl_FragCoord.z` inside the hand program is the hand pass's own; the bright line along a far waterline; the third-person player finding of Task 2 if it was not fixed; anything Step 3 recorded.

- [ ] **Step 5: Leave it tidy.** The dev config on Complementary, Vulkan, no options; the world at noon; the game closed. `./gradlew build --console=plain`: all tests pass (state the count). Delete `run/shaderpacks/s9-cloudsoff` and `s9-comp-nosh.zip`.

- [ ] **Step 6: Commit** `Record the slice 9 pack trial and update the README`. Then tell the user what needs them (spec, "For the user"): the hand while walking and swinging, a held item and a held block, the hand under water, sunrise or sunset, the third-person view again, and F10 twice and F9 once with the pack on.
