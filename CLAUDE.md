# CLAUDE.md

Developer and agent notes for Afterglow. The player-facing guide is `README.md`; keep it short and put internals,
verification status and debug flags here.

## What this is

A Fabric mod that runs OptiFine/Iris-format shader packs on Minecraft Java Edition 26.3's Vulkan renderer. It goes
through the game's backend-neutral graphics API, so most of it also works on OpenGL. Exception: a pack's own images,
storage buffers and compute programs need things that API lacks, so Afterglow creates them directly on the game's
Vulkan device — they exist on Vulkan only (on OpenGL their lines are ignored with a warning).

## Layout

- `core/` — game-independent library (pack parsing, preprocessor, GLSL rewriting, options, custom uniforms…).
  Depends only on JOML and (compileOnly) LWJGL/shaderc. Its JUnit tests run without the game.
- `src/main/java/dev/afterglow/mod/` — the Fabric mod: `mixin/` (hooks into the game), `vulkan/` (direct Vulkan
  work: images, buffers, compute), `sodium/` (optional Sodium hooks).
- `src/main/resources/assets/afterglow/builtin/afterglow-default/` — the built-in pack "Afterglow Default".
  `world-1/` and `world1/` hold small wrappers defining `NETHER` / `END` around the programs in `program/`.
  Underwater look is in `lib/underwater.glsl` (styles: see "Underwater styles" below).
- `testpacks/` — packs that exercise one feature each (see below).
- `tools/cloud-noise/make_cloud_noise.py` — generates the built-in pack's `noisetex` (`--check` validates it).
- `tools/cloud-preview/` — offline WebGL2 preview of the built-in pack's Blocky clouds with its real sky and fog
  (`build.js`, `render.js`; `weather.js` reads the weather types' scales from `shaders.properties`).
- `src/main/passes/` — Afterglow's own native passes (Slang, or GLSL `.comp`), compiled to SPIR-V at build time;
  `common/` is shared between them. `passes.properties` lists the entry points. `src/passfixtures/` holds the
  build's test fixtures, and `src/passfixtures/cloudmarch/` the built-in pack's old `deferred1_a`/`deferred1_b`
  (the cloud march's GLSL reference, compiled into a copy of the pack by the tests). `buildSrc/` is the Gradle
  plugin that builds them (`dev.afterglow.passbuild`).
- `src/main/java/dev/afterglow/mod/vulkan/passes/` — the native pass host (`SpirvPasses`), bloom, exposure and the
  cloud passes. It depends on no game class, so `src/test/.../NativePassesDeviceTest` runs it on any Vulkan device.
- `docs/superpowers/specs/` and `docs/superpowers/plans/` — design specs and implementation plans per slice.
  Start with `2026-10-10-afterglow-slice1-design.md`.
- `branding/` — the logo at full size: `afterglow-logo.png` (transparent; README, and the source of the mod icon
  `assets/afterglow/textures/gui/logo.png`, 128 px) and `afterglow-logo-white.jpg` (on a white ground, for framed
  or tiled places; the source of the built-in pack's `pack.png`, 256 px).
- `reports/` — written assessments (`Real clouds against Afterglow.md`: real clouds against the built-in pack's, with
  a prioritised list of improvements). `research_notes/` — the notes and view pictures behind them.
- `launch.command` — macOS/zsh helper: downloads a known-good mod stack (Fabric API, Sodium 0.9.2, Iris 1.11.7,
  Sodium Extra, Reese's Sodium Options, Lithium, FerriteCore, ImmediatelyFast, EntityCulling) into `run/mods/`,
  writes a Fabric loader override for sodium-extra, then `./gradlew runClient`.

## Build and test

    ./gradlew build        # mod jar in build/libs
    ./gradlew :core:test   # tests that run without the game
    ./gradlew test         # those, and the native passes run on this machine's Vulkan device (skipped without one)
    ./gradlew runClient    # start the game with the mod (game dir: run/); copies testpacks/ into run/shaderpacks/
                           # first (only those folders; -PnoTestPacks skips it)

Native passes: the build compiles `src/main/passes` to SPIR-V and writes a manifest per entry point read back from
the SPIR-V (bindings, push constants, specialisation constants, workgroup size, capabilities), so Slang and GLSL
passes give the same manifest. Slang passes need slangc: the first build downloads the release pinned in
`gradle/slang.versions` from GitHub (`github.com`, `release-assets.githubusercontent.com`), checks its SHA-256 and
keeps it under `~/.gradle/caches/afterglow-slang/`. Only `.spv` and `.json` ship in the jar. After changing a pass,
run `./gradlew syncPassFixtures` and commit the manifests under `core/src/test/resources/passfixtures`;
`./gradlew check` fails when they are stale. With `spirv-val` on the `PATH`, `check` validates every module.
Slang passes build at `-O2`; an entry marked `exact` in `passes.properties` builds at `-O0`, because `-O2` rewrites
float maths (division by a constant into a reciprocal multiply, reassociated constant products) and so cannot match
GLSL to the bit (`-fp-mode precise` is no help: it adds `NoContraction` everywhere). The cloud march's entries are
`exact`. What `-O0` costs on a GPU (driver compile time at pack load, GPU time) is not measured: a gate before
release; dropping `exact` from the two lines switches them back to `-O2`.
For the device tests on a machine without a GPU: `apt-get install mesa-vulkan-drivers vulkan-validationlayers
spirv-tools` (llvmpipe). `-PwithGlslHistogram` adds the GLSL histogram build to the jar for comparison.

Versions live in `gradle.properties` (Minecraft 26.3, Fabric Loader 0.19.5, Sodium mc26.3-0.9.2; Fabric API's
key mapping module 2.0.8, bundled; Mod Menu 21.0.1, compiled against only). Java 25.
CI (`.github/workflows/build.yml`) builds the jar on every push to `main` and every pull request, uploads it, then
runs `:core:test` and the native-pass device tests on llvmpipe with SPIR-V validation (failures upload the test
reports). Releases (`.github/workflows/release.yml`): push a tag `vX.Y.Z`; it builds with `-Pversion=X.Y.Z`, runs the
same tests, and publishes a GitHub release with the jars and the `## [X.Y.Z]` section of `CHANGELOG.md` as notes (a
tag with a hyphen is a pre-release). Neither workflow has run yet with these changes. Player-facing changes go under
**Unreleased** in `CHANGELOG.md`; licence MIT (`LICENSE`).

Pack survey — everything that stops a pack, without starting the game:

    AFTERGLOW_SURVEY_PACK=run/shaderpacks/Pack.zip ./gradlew :core:test --tests '*PackSurvey*' --rerun

Report: `core/build/pack-survey.txt`. `AFTERGLOW_SURVEY_OPTIONS="NAME=value,..."` applies option overrides.

Cloud views — pictures of the built-in pack's Cumulus from the GLSL reference and the native march side by side,
without the game (whose cluster births change with the frame time, so builds cannot be compared there):

    AFTERGLOW_CLOUD_VIEWS=/abs/folder ./gradlew test --tests '*CloudMarchDeviceTest.rendersViews*'

Writes `NAME-glsl.png`, `NAME-native.png` (the history) and `NAME-native-raw.png` (one frame's march) for each view
in `CloudMarchDeviceTest.CloudView.all()`: frames of sky only, over the synthetic cluster field (which moves with the
camera). `AFTERGLOW_CLOUD_VIEWS_ONLY=NAME,...` draws only those; `AFTERGLOW_CLOUD_VIEWS_OPTIONS="NAME=value,..."` lays
options over every view's (e.g. `ANVILS=0.0`, to tell one feature's shapes from another's). `weather-0-off` … `weather-8-unsettled` lock each
weather type (Variety Mild; 0 is Variety off) at 15:00 over the clusters the pack's own keeper (`shadowcomp3`) seeds
(`ClusterField.KEEPER`: run before each frame, so Near/Far Clouds and Tower Amount count); the plain sky behind does
not show the type's sky colour. **Judge looks from `NAME-pack.png`, not `-glsl`/`-native`:** it is the GLSL history over
the pack's own sky (sky colour, sun disc, stars, high cloud, far surface, as `gbuffers_skybasic` and `deferred2` draw
them; `src/passfixtures/cloudlook/deferred2_a.csh`), metered once by the real exposure pass (`PassFrame.write`, as the
game fills it) and finished by the pack's `lib/finish.glsl` (`deferred2_b.csh`), which `final.fsh` calls too. Left
out: bloom and the composites between `deferred2` and `final` (volumetric light). The `-glsl`/`-native` pictures lay
the clouds over a fixed slate colour with `1 − exp(−1.5v)`: fine for comparing the two builds, misleading for
brightness and colour (bases read near-black navy there and blue-grey here). `packLookShowsTheSkyBehindTheClouds`
checks the plumbing. Also: `rain-fair`, `thunder-giants`, `fair-dawn`, `fair-sunset`, `fair-noon-up`, `quality-1`…`4`.

## Release gates

Open checks that only a GPU or the game can close, gathered from the status notes below; each stays open until done
and its note says so:
- GPU time of the native cloud march at each Cloud Quality, against the old GLSL; driver compile time and GPU time of
  its `exact` (`-O0`) builds; GPU cost of cloud shadows, anvils, wisps, high cloud.
- Anything of Cumulus, dynamic weather, underwater styles, the QOL keys/hints/F3/safe start with Iris, on a GPU or in
  the game (most is seen on llvmpipe or in unit tests only).
- The weather spec's in-game checks ("How we'll know it works"), including its frame-time budget.
- Which cloud style the quality profiles select: no profile picks Cumulus today (`profile.*` in `shaders.properties`),
  so the realism work reaches only players who choose it. A separate selection is planned later; not part of the
  Cumulus work now.

## Conventions

- **Be honest about verification.** The project distinguishes "seen in the game", "seen on a software Vulkan
  device only", "run on a software Vulkan device in a test" (native passes: output checked by
  `NativePassesDeviceTest`, not looked at), and "covered by unit tests only". Keep that distinction in docs and commit messages.
- Every hook into the game or Sodium is optional: if an update moves one, that feature is lost and the pack
  still runs. Keep it that way.
- Failures degrade, they don't crash: a failing pack falls back to Afterglow Default (Vulkan) or vanilla; a pack
  whose gbuffer programs fail still runs composite/final; a failing shadow program runs without shadows; a
  failing kind of program is skipped with a warning and the game draws that geometry.
- **Research real clouds before designing them.** When a design choice is meant to look like a real cloud type or
  sky (cumulus species, anvils, the base's height, daily cycles, lifetimes, spacing, how clouds are lit…), look up
  how the real thing behaves first, from meteorological sources (the WMO cloud atlas, papers, textbooks), and write
  the figures and links into the design note. Don't go on memory or on what other shader packs do. Where a choice
  departs from reality on purpose (for looks, scale or cost), say so in the note. Start from
  `docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md`, which compares today's Cumulus with real
  cumulus. Giants as storm towers (report C3, stage 1 built): `docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md`.
- Pack-specific extensions are written as `shaders.properties` comments (`# afterglow.…`) so Iris/OptiFine
  ignore them.
- Interface text lives in `src/main/resources/assets/afterglow/lang/en_us.json` (`Component.translatable`, or
  `I18n.get` where a screen draws strings). Not translated yet: pack-provided text (labels, comments, names), and the
  chat lines and failure reasons PackManager builds from core's English messages.

## Developer system properties (`-Dafterglow.…`)

Diagnostics:
- `frameTimes=true` — log average frame time every 2000 frames; on Vulkan also GPU time per pass
  (`shadow`, `level` = frame start to first full-screen program incl. shadow, `deferred`, `final`; with TAAU,
  `frame` = all of the level's GPU work and `taau` the pass's own share).
- `frameTimesWindow=N` — average over N frames instead of 2000 (for slow devices); applies to the GPU pass times too.
- `meshTimes=true` — average chunk-section meshing time.
- `logPipelines=true` — log each pipeline a stage binds, once, with the pack program or "the game's shader".
- `exposureProbe=true` — every 120 frames, log the exposure the native exposure pass holds and which build runs.
- `weatherLog=true` — every 120 frames, log the built-in pack's day of weather (`WeatherLog`: day, types, blend, haze
  scale; and the air's memory once the pack keeps one).

Turning things off:
- `noQuadFetch=true` — no per-quad terrain normals/tangents/mid-texcoords (if terrain looks wrong on a GPU).
- `noPassSplit=true` — run deferred programs just before composites instead of between opaque and translucent
  (also the fallback if the hook moves). Translucents are then drawn before them and `depthtex1` holds the whole
  scene's depth.
- `noShadowPass=true` — leave the shadow map undrawn (reads fully lit).
- `noEntityShadows=true` — terrain only in the shadow map.
- `noSurfaceCull=true` — keep terrain >8 blocks below the surrounding surface in the shadow map.
- `noComposites=true` — skip composite and final.
- `noLevelColor=true` — draw the level into the game's 8-bit target even if the pack asks for an HDR colortex0.
- `noTaau=true` — keep render scale but skip the TAAU pass. `renderScale=0.5` forces a scale for any pack.
- `noSubgroups=true` — act as a device without subgroup operations: native passes run their base builds.
- `exposureGlsl=true` — run the exposure histogram's GLSL build (only in a jar built with `-PwithGlslHistogram`).
- `showShadowMap=shadowtex0|shadowtex1|shadowcolor0|shadowcolor1` — show it full screen.

Unattended screenshots:
- `screenshotAfter=10` — save `screenshots/afterglow-auto-shot.png` 10 s into the world.
- `screenshotName=NAME`, `screenshotCompare=true` (second picture with the pack off), `screenshotPitch=-40`,
  `screenshotTurn=DEGREES`, `screenshotCamera=back|front|first`.
- `screenshotCommand="time set midnight;..."` — commands run as the player first (needs cheats; the game
  autosaves, so world changes can persist). `screenshotCleanup="..."` runs after the last picture.
- `screenshotOptions="NAME=value,..."` — apply pack options as Apply does once the pack runs.
- `packScreen=open|options|profile|page:NAME|pick:NAME|option:NAME=VALUE` — drive the pack screens without clicking.

## Test packs (`testpacks/`, copy into `run/shaderpacks/`)

- `afterglow-test` — depth, buffer flipping, uniforms.
- `afterglow-gbuffer-textures-test` — pack textures in gbuffer programs.
- `afterglow-deferred-test` — deferred stage, depth without translucents, pack textures, `gl_Fog`.
- `afterglow-particles-test` — `final` turns marked pixels magenta (opaque particles), blue (translucent
  particles), yellow (rain/snow), cyan (translucent entities, incl. third-person player). Particles must keep their
  texture shapes.
- `afterglow-ids-test` — chest red / ender chest blue / other block entities white (`gbuffers_block`,
  `blockEntityId`); cow green / item frame yellow / other entities magenta (`gbuffers_entities`, `entityId`).
  Cyan (stages disagree) and black (entity with block-entity ID or reverse) must never appear.
- `afterglow-sky-hand-test` — teal sky, magenta sun/moon, no clouds, orange hand. Correct: green and blue added on
  the hand (`depthtex0` hand range + hand program's mark), no red anywhere (`depthtex2` must not contain the hand).
- `afterglow-water-test` — water coloured by `depthtex1`, stripes from the opaque stage, drifting `alphaTest` slits,
  opaque via `blend`, magenta cast from the translucent stage that must stay out of the slits.
- `afterglow-shadow-test` — shadows tinted under water/glass, map in a corner; left half locates via vertex
  position, right half via `gl_FragCoord`: they must join without a seam.
- `afterglow-terrain-test` — four panels (normals, tangents, block IDs, …) that must match with and without Sodium.
- `afterglow-prepare-test` — bottom-left square: red rising right + green rising up = `begin` then `prepare` ran
  in order; green alone = `begin` didn't run first; black = neither.
- `afterglow-setup-test` — three squares: `setup` ran (stays green on resize); `prepare.csh` then `prepare_a.csh`
  before `prepare.fsh`; shadow-map colour in four quarters when `shadowcomp.fsh`/`shadowcomp1.fsh` each read the
  previous contents. Its `shaders.properties` explains other colours.
- Also: `afterglow-begin-test`, `afterglow-voxel-test`, `afterglow-gbuffers-test`, `afterglow-frontend-test`,
  `afterglow-passthrough`, `afterglow-broken` (must fail cleanly).

## How things work

### Frame structure
- Sky pass: `gbuffers_skybasic` / `gbuffers_skytextured` (sky, stars, sunrise, sun, moon). The End's sky is still
  the game's (its vertex colours match no sky layout).
- Shadow pass before the main pass: terrain, entities and block entities via the pack's `shadow` program.
- Main pass, stage 1 (opaque): terrain, entities, opaque particles. Then deferred programs (the main render pass
  is closed and reopened — see `noPassSplit`). Stage 2 (translucent): `gbuffers_water`, translucent entities
  (`gbuffers_entities_translucent`), translucent particles, `gbuffers_weather`.
- Hand pass: `gbuffers_hand` (also translucent held items; there is no `gbuffers_hand_water`). Its depth is
  remapped into 0.4375–0.5625 in `depthtex0`/`depthtex1` afterwards; `depthtex2` excludes the hand. Inside
  `gbuffers_hand`, `gl_FragCoord.z` is the game's hand-pass depth. Iris draws the hand before deferred; here it is
  after, so deferred effects don't reach it.
- Composites, optional TAAU pass, `final`.
- With `begin`/`prepare` fragment programs the order is: image clears and `begin` compute, `begin` fragment,
  `prepare` (+ its `prepareN.csh`, `prepareN_a..z.csh` first), sky, shadow pass, `shadowcomp` (compute then
  fragment), then the level. Iris draws shadows before `prepare`; here `prepare` sampling the shadow map sees last
  frame's. A colour buffer these write is cleared at frame start only. `prepare` writing `colortex0` is covered by
  the game's sky if the pack has no sky program. Without them, image clears and `begin` compute stay just before
  the main pass.
- `shadowcomp.fsh` (+ numbered) writes `shadowcolor0/1` (`DRAWBUFFERS:0`, `1`, `01`) and may read what it writes
  (sees the previous contents). Not run without a shadow program.
- The built-in pack's `shadowcomp3.csh` keeps its Cumulus clusters (`lib/clouds/clusters.glsl`: 64x64 cells round
  the camera, each with a birth and a life) in `cloud_cluster_img` / `_kind_img` and writes `cloud_cluster_now_img`,
  which the cloud march and the GLSL clouds read. Only with images and the shadow pass (it runs after the shadow
  pass); unit-tested only.
- Cluster lives (since 2026-12-06): puffs 480–1200 s, towers 900–2400 s (giants up to twice), an empty cell waits
  120–300 s; were 240–480, 480–900 and 60–180 (real fair-weather cumulus live about 5–30 min). `afterglowWorldSeconds`
  (the clouds' clock, `FrameStates.smoothWorldSeconds`) runs straight on through a time command or a night slept and
  carries the jump in whole ticks, so the keeper no longer reseeds every cell and the clouds do not leap downwind; the
  new hour's rules reach the sky through births as lives end. The evening flattening reads `agEvening` and the cloud
  base's hour part is `smooth`ed (ids 243, 244, 15 s), so a jump moves them over about a minute. Not eased: the day's
  weather (coverage, towers…) still snaps when a jump changes which day's weather is shown, because easing the
  camera's values in real time put them out of step with the front's (`coverageNeverGoesNegative`,
  `theFarSkyNeverPops`). Unit tests only (`FrameStatesTest`, `WeatherPlanTest`); not seen in the game.
- `setup.csh` (+ `setup1..99`) runs once after load; again on resize only if the pack has a screen-relative image
  (images are recreated empty then — Iris runs them once only).
- Compute: `shadowcomp*.csh` after shadow pass (then Afterglow's own `SHADOW`-stage native passes), `begin*.csh` at frame start, `deferredN_a..z.csh` /
  `compositeN_a..z.csh` before their pass (then the native passes asked for `.before=` that program). Not yet run:
  compute programs whose pass has no fragment program, and
  `final` compute.
- **Status:** `prepare`, `begin`, `setup` and fragment `shadowcomp` have been seen running on Mesa llvmpipe only
  (854x480, headless). Not tried on a GPU, on OpenGL, with a published pack, or failing in-game; loading and
  compile failures are unit-tested.

### Geometry and vertex data
- Colour buffers 0–15; a pass may write eight.
- Terrain vertex size is unchanged: normal, tangent and mid-texcoord are computed in the vertex shader from the
  quad's corners; block ID lives in spare high bits of the lightmap coordinate (16-bit; Complementary's highest is
  32016). Terrain gets `at_midBlock` (offset to block centre in 1/64 block, `.w` = 0).
- Entities have normals, no tangents.
- `entityId` / `blockEntityId` (from `entity.properties` / `block.properties`) ride in spare high bits of the
  entity vertex light coordinate, set while each renderer submits; readable in both stages of entity, translucent
  entity, block entity and hand programs. Unlisted = 0 (Iris gives -1). `blockEntityId` has 15 bits (>32767 loses
  top bit). Seven optional hooks into the game's renderer. Not marked: text, custom geometry (end portal, beacon
  beam), leashes; renderers that alter light values may carry wrong IDs.
- `gbuffers_block` draws a model a block entity's renderer submitted (seen for chest, ender chest; signs, banners,
  skulls, shulker boxes, bells unverified). Without it, `gbuffers_entities`; no fallback to `gbuffers_terrain`, no
  `gbuffers_block_translucent`. Entity and block entity sharing texture + pipeline share a draw, assigned to
  whichever submitted first (shulker / shulker box). Things now baked into terrain (e.g. beds) are terrain.
- Items, plain armour pipelines and the end crystal's beam go through the entity program (since slice 11; none
  yet seen in a picture).
- `gl_MultiTexCoord2` for entities is the overlay coord (`x` = white flash 0–15, `y` = 3 while hurt else 10);
  elsewhere `(0, 10)`. No `entityColor`.
- Depth: a *plain* assignment of a pack value to `gl_Position.z` is converted to the game's reversed depth.
  Compound assignments (`-=`), expressions using `gl_Position` itself, inside `for` headers or macros are left as
  written (Complementary's tiny depth biases therefore push the wrong way; no visible effect).
- Still vanilla-shaded: clouds a pack leaves on, End sky, glint, beacon beams, lightning, lines, block-breaking
  overlay, glowing outlines, emissive layers (mob eyes), dragon dissolve, wind/energy swirls (their pipelines use
  `GLINT`, `EMISSIVE`, `DISSOLVE`, `APPLY_TEXTURE_MATRIX`). They then get tone-mapped as if lit by the pack.
- A new program kind that would write a colour buffer an older program of the same stage reads is left to the game,
  with a warning.
- A geometry program may sample a colour buffer its own stage writes (`readsWhileWritten`): it reads the back
  texture, a copy taken as the stage's pass opens (cleared instead when that opening clears the buffer), so it sees
  earlier stages' writes and not its own stage's (Iris samples the texture being drawn). A translucent or hand stage
  program reading `depthtex0` gets the depth captured before translucents; the sky and opaque stages cannot
  read depth from a capture: they read the far plane. Survey and unit tests only: the copies have not run in the game
  or on any device.
- Far land (built-in pack): the edge of the loaded world fades into the sky as `gbuffers_skybasic` draws it, and with
  Far Horizon into the far surface below that surface's edge (`worldEdgeColor`), not the haze's colour; `deferred2`
  lays the clouds behind land over that share and leans the haze over land toward them by its share squared
  (`cloudsBehindLand`, `CLOUD_BACKDROP_HAZE` in `lib/fog.glsl`), so far hills don't stand as cut-outs against the
  clouds. Only with the eye below the clouds and every cloud on the ray beyond the land. Compiled in every cloud
  style; the Cumulus march's part runs on llvmpipe in `CloudMarchDeviceTest`. Not seen in the game; GPU cost not
  measured. The fade into the far surface is covered by unit tests of the compiled sources only.
- While a pack has any translucent program, the game is forced onto classic transparency (setting left alone), so
  translucents blend in draw order.

### Shadows
- Shadow lookups are compared in-shader with 4 texels blended (the game's API has no comparison sampler).
- Entities and block entities only cast shadows while the camera sees them. Vanilla terrain casts shadows only
  once its section has been meshed (seen once). `shadowEntities`, `shadowBlockEntities`, `shadowPlayer` are
  honoured; `shadow.culling` and other shadow settings are ignored (every face drawn). Round entity shadows, name
  tags and glint are excluded from the map.
- Terrain >8 blocks below the lowest surface in its 3x3 chunks is culled from the map (`noSurfaceCull`).

### HDR level target
When a pack asks for colortex0 in a non-8-bit format (Complementary and BSL use RG11B10_FLOAT), the level from sky to
hand is drawn into a texture of that format; game pipelines drawn there are rebuilt for it on first use. `final`
writes the game's target; without `final` the result is copied. No measured frame-time cost with BSL at 854x480.

### Underwater styles (built-in pack)
- Underwater Style (`UNDERWATER_STYLE`: 3 Match Surface, default, follows `WATER_STYLE`; 1 Glass, 2 Vivid, 0 Pillow)
  resolves in `shaders.properties` to `agUnderLook`, `agUnderShafts`, `agUnderMedium`, `agUnderWindow`, `agUnderTint`;
  the table of each style's values is there. The finer controls (shaft size/edges/reach/speed, glimmer, mote
  size/shape/trails, absorption, haze, depth darkening, window clarity/mirror/edge, underwater colour) scale those
  values or, for the two edge softnesses, shift them. All are mood options (live), so no shader reads them as macros.
- Glass at the controls' defaults is all ones and zeros, the look from before the styles (`glassAtDefaultsIsTodaysLook`).
  Soft shaft edges feather inward so a shaft never reaches past its 3-block patch; soft window rims add a sky glow
  centred on the critical angle, so the window and mirror still join without a seam.
- **Status:** covered by unit tests only (`UnderwaterStylesTest`: uniform values per style, compiling in every
  dimension and without shadows, which controls the shaders read). Not seen in the game or on llvmpipe; the style
  values are untuned guesses.

### Dynamic weather (built-in pack)
Spec `docs/superpowers/specs/2026-11-27-afterglow-dynamic-weather-design.md`, plan
`docs/superpowers/plans/2026-11-27-afterglow-dynamic-weather.md` (stages A and B; C–F get plans of their own).
- Day plan: custom-uniform variables (`wx…`, no slots) at the top of the uniform block in `shaders.properties`. Types
  1–8 = Weather Lock's values (clear, fair, high fluff, hazy, building, grey sheet, overcast, unsettled). A day's type is
  a pure function of the hashes (`frac(sin(d·91.345 + seed·17.17 + salt)·47453.5453)`) of that day and the three before:
  a weighted roll, then yesterday's roll may hold (spell) or, after a grey day, a fresh day; every third day differs
  from the day before (runs ≤ 3). Each day's change arrives at its own tick (05:00–14:00) and takes 1.5–4 h / Weather
  Speed (1–4 h before 2026-12-06), eased by smootherstep (`wxB`; was smoothstep: a steeper middle, so the shortest
  change grew to keep `theBlendIsContinuous`'s step limit); `wxR` is the day whose change began last, so there is no
  fixed switch hour.
- The types' table scales Cloud Coverage, Tower Amount, Near/Far Clouds, Wisps, Fog Density, Dawn Mist and Haze
  Clearing inside the uniforms that already carry them (`agAirMix.y`, `agCumulus.y`, `agCloudMix.xy`, `agWisps.x`,
  `agFogDensity`, `agTwilight2.xz`), and Cloud Puffiness (`agWisps.y`, by `wxPuff`), so the native cloud march
  follows with no Slang change. Weather Variety 0 leaves every scale at exactly 1: all pre-existing uniforms keep the
  bits pinned in `core/src/test/resources/weather/`.
- New uniforms: `agWeather` (old, new, blend, haze scale; the Nether and End divide the haze scale back out) and
  `agWeatherFront` (the front, `lib/weather.glsl`: the new coverage reaches the upwind horizon first, in the Cumulus
  keeper's births and Blocky/Soft coverage; the march's copy is untouched). The front travels from 18000 blocks
  upwind to 18000 downwind, passing the camera (±6000) over the change itself, and is inert (x = y) otherwise; its
  sides carry the after-rain lean and the rain's closing, and the type scales never go below 0.
- The air's memory (`agAirMemory`: moisture, warmth, dust, night clearness; `smooth()` ids 230–234, real time, so it
  works on OpenGL; each starts at its target on load, so a reload during rain starts "wet"). It thins the haze just
  after rain (unless the dawn is calm after a clear night), thickens it with dust above a mild day's 0.35, sets dawn
  mist from the night, strengthens shafts after rain, leans coverage toward a fair day's after rain, and grows towers
  on ground a sunny spell warmed. The game's rain closes the sky over ~1 min (coverage 1.4, less where the type's low
  deck greys it) and breaks it over minutes with wispier edges; not scaled by variety, left out only at Variety 0.
  54 of 64 slots.
- The sky and its light (`agSkyWeather`: grey, deep, milk, read at the end of `skyColor` in `lib/sky.glsl` and
  `sky.slang`, Overworld only): the types with a high sheet or low deck (Grey sheet, Overcast, Unsettled, a little High
  fluff) grey the sky and scale `agSunStrength` and `agCloudTint` down, standing in for stages C and D's layers until
  they exist; haze above the type's usual (`wxFogScale` > 1: Hazy, dust) makes it milky toward the horizon; the clear
  air after rain makes it a deeper blue (less red and green). Mild is 0.8 of Full (was 0.6). All exactly 0 / 1 at
  Variety 0 (`varietyOffLeavesTheSkyAlone`, and the pinned bits). The preview (`tools/cloud-preview`, `weather` and
  `weatherVariety` options) reads the type table from `shaders.properties` and draws Blocky under a locked type.
- High cloud (stage C, plan `docs/superpowers/plans/2026-12-01-afterglow-weather-c.md`): `lib/weather/high.glsl`'s
  `highCloud(viewDir)`, streaks combed along Wind Direction and an even veil on a flat layer 2400 blocks above the
  Cumulus altitude (`agHighCloud`: streaks, veil, height; 55 of 64 slots), laid over the sky in `gbuffers_skybasic`
  and the reflected sky (`lib/reflect.glsl`, where clouds are drawn); not on the far edge's backdrop (it lies where the
  layer has faded). Since 2026-12-06 none with Blocky clouds (`wxLayers`, CLOUDS 3) and half the type table elsewhere
  (`wxHighAmount` 0.5; agHighCloud.xy at most 0.5, the halo from a veil of 0.3–0.5), each type's amount eased over 15 s
  (`smooth` 240, 241). Unit tests only (`blockyCloudsHaveNoHighCloud`, `highCloudFollowsTheType`). Lit by the sun at that height (it keeps its light a little after sunset), with a faint 22° halo
  under a full veil. Each type's amounts (`wxStreakT`, `wxVeilT`) × cloud variety × High Cloud (`WEATHER_LAYERS`,
  mood) × (1 − the rain's closing). Sunsets: `agTwilight.zw` × (1 + (0.6·streaks − 0.4·deck)·variety). `noisetex` is
  declared once (`NOISETEX_DECLARED`). No Slang change: the march draws over the layer. Seen in the offline preview only.
- **Status:** covered by unit tests (`WeatherPlanTest`, `WeatherMemoryTest`, `WeatherLogTest`; the front's maths is
  mirrored in Java there), and the device tests still pass on llvmpipe (`CloudMarchDeviceTest` has an Overcast case
  for the sky's weather). Some of it seen on a software Vulkan device only (types locked, time frozen, one
  rain-then-sun run): see the plan's Progress section. The sky's weather seen only in the offline WebGL preview
  (Blocky, SwiftShader). Not seen on a GPU or in the game.

### `shaders.properties` support
- `blend`, `alphaTest` (seen in-game for water only; opaque/shadow unit-tested), `clouds=off`, `sun=false`,
  `moon=false` (sun/moon unit-tested only), `program.<name>.enabled`, stage textures (`texture.<stage>.NAME`,
  incl. `prepare`/`begin`), noise texture, per-dimension folders, preprocessor conditionals (also in
  `block.properties`), `iris.features.required/optional` (`ENTITY_TRANSLUCENT`, `PER_BUFFER_BLENDING` count as
  present on both renderers).
- Custom uniforms: `uniform.<type>.<name>` / `variable.<type>.<name>` evaluated each frame in order; may read
  standard uniforms, earlier definitions, numeric macros, `biome` (game declaration order; modded = -1),
  `biome_precipitation`, `temperature`, `blindness`, `nightVision`, `darknessFactor`, `moonPhase`,
  `heldBlockLightValue[2]`; functions `if`, `in`, `between`, `equals`, `smooth`, `min`, `max`, `clamp`, `frac`,
  `fmod`, usual maths. `smooth` with three args takes the first as an id; use `smooth(id, value, up, down)`.
  Missing inputs (`rainfall`, `biome_category`, held item IDs…) → definition dropped with a warning, value 0.
  Max 64; no arrays or matrices.
- **Hack to be aware of:** seven uniforms (`rainFactor`, `eyeBrightnessM`, `eyeBrightnessM2`, `isEyeInCave`,
  `frameTimeSmooth`, the `framemod` family) are provided by name using Complementary's formulas, and a pack's own
  definition of those names is ignored.
- `wetness` follows `rainStrength` with half-lives 30 s (soak) / 10 s (dry).
- `renderStage` is a per-pipeline compile-time constant with `MC_RENDER_STAGE_` macros, not a uniform. Entities and
  block entities are both "entities", hand is always "hand solid", cutout terrain never "cutout mipped"; in the
  shadow pass it is the terrain's stage.
- Mipmaps: `const bool colortexNMipmapEnabled = true;` in a full-screen program → levels built just before it (2x2
  average, in a kept copy) and kept until the buffer is written again. Not for geometry programs or buffers
  replaced by pack textures.
- Images: `image.NAME = <sampler> <format> <internalFormat> <pixelType> <clear> <relative> <sizes>` (2D, 3D,
  screen-relative; Iris formats minus three-component; macro sizes). Cleared images are cleared each frame before
  the shadow pass. Writable as images from any stage incl. the shadow vertex stage.
- Storage buffers: `bufferObject.N = SIZE` (N 0–15) for `layout(std430, binding = N) buffer`; zero-initialised,
  persistent across frames and resizes. A block without a matching line fails the program. A later line replaces an
  earlier one, size 0 is no buffer, and `SIZE true SCALE_X SCALE_Y` is screen-relative (SIZE bytes a scaled pixel,
  remade zeroed on a resize; compiled only, not run).
- `customTexture.NAME = path` (pack PNG) or `namespace:path` (game texture, e.g. the block atlas as it is when the
  program runs); wins over a built-in sampler name. `atlasSize` provided. Raw 2D textures unsupported.
- Raw 3D textures, `texture.STAGE.SAMPLER = path TEXTURE_3D FORMAT W H D PIXEL_FORMAT TYPE` (R8–RGBA32F, three
  channels widened to four; Photon's `colortex6.1` read as `colortex6`, unverified): with images available, one more
  pack image each (not cleared, filled from a staging buffer whenever the images are made, linear repeat sampler),
  bound under the pack's name in that stage's programs only (`ImageDirectives.bindings(stage)`). Unit tests only;
  the upload has not run on any device.
- With images available Afterglow defines `IRIS_FEATURE_CUSTOM_IMAGES`, `IRIS_FEATURE_SSBO`, and presents itself as
  Iris (`IS_IRIS`, `IRIS_VERSION` 11107), so BSL/Photon take Iris paths. If the pack fails or loses part of itself
  with these on, or images/buffers can't be created (too large, >3/4 VRAM, unsupported format, over max SSBO size),
  it is reloaded without them and chat says why. Images are recreated on resize and released on reload/change.
- All programs get `cameraPositionInt`, `cameraPositionFract` and `previous` forms.

### Native passes
- A pack asks for Afterglow's own compute passes in `shaders.properties`; they run on the finished picture just
  before `final` (before TAAU) and each write one of the pack's images, so they need Vulkan and pack images:
  - `afterglow.pass.bloom=<on>`, `.levels=` 4/5/6 (default 6), `.output=<image>` (2D `rgba16f`, screen-relative;
    0.5 0.5 is plenty).
  - `afterglow.pass.exposure=<on>`, `.output=<image>` (2D `rgba16f`, 1 1, not cleared): r = exposure (0 until there
    is one), g = adapted log2 brightness. Reads custom uniforms `agExposureMix`, `agExposureDarken`, `agTwilight`.
  - `afterglow.pass.cloudground=<on>`, `.output=` (2D r32f 128 128), `.ground=` (2D r32ui 128 128), `.held=`
    (2D rgba32f 128 128, not cleared), `.view=` (2D r32ui 128 128, not cleared): the built-in pack's Cumulus ground
    map held and shaped (was its `shadowcomp3`–`7`). Runs right after the pack's shadowcomp compute programs, only
    where the shadow pass runs. Reads the camera's x/z, `frameTime` and the custom uniform `agCloudWrap` (push
    constants, not the frame block); hold is one dispatch, the widen/soften chain one more in shared memory (16x16
    tiles with an 8-texel border).
  - `afterglow.pass.cloudmarch=<on>`, `.before=<program>` (the built-in pack: `deferred1`), `.output=` and `.rawd=` (the
    march: 2D rgba16f / r32f, screen-relative at the Cloud Resolution scale 0.25/0.5/1.0), `.hist0=`, `.hist1=`,
    `.histd0=`, `.histd1=` (the history pairs, the same shapes, not cleared), `.noise=` (3D rgba8 129³, not cleared),
    `.smooth=` (2D r32f 128 128), `.held=` (2D rgba32f 128 128, not cleared), `.clusters=` (2D rgba16f 64 64: the
    Cumulus clusters as they are now, which the pack's `shadowcomp3` writes each frame), `.resolution=` 1/2/3,
    `.quality=` 1–4, `.distance=` 1000–8000, 12000, 16000 (out of range: 12000), `.horizon=` (`true` or an option:
    the far surface; the built-in pack's `FAR_HORIZON`; missing: off) (specialisation constants). From quality 3 the
    march is adaptive and draws the giants, their shelves and deep shade. The built-in pack's Cumulus march and history
    (were its `deferred1_a`/`deferred1_b`): one pixel of each block marched per frame into the raw images, then built up
    into hist{frameCounter & 1} from the other pair. A block of land the built-in pack shows the clouds behind (see
    "Far land" under Geometry and vertex data; `cloudMarchPastLand` in `lib/clouds/temporal.glsl`) is marched on past
    the land, and the history keeps those clouds' distances beyond it. Overworld only. Its own frame block
    (`CloudFrame`: everything the GLSL read, custom uniforms whole) is updated in the command buffer each frame; it
    reads `depthtex0` and `noisetex` as that program's compute programs would. Without the pass the pack's Cumulus
    falls back to the 2D noise, marched per pixel (`settings.glsl`): when core refuses the request, and when the device
    cannot make the pass at load (PackManager loads the pack again, once, with it refused — `LoadContext.refusedPasses`
    — and says so in chat; this reload is not exercised by any test). A pass that fails while running clears the march
    and history (no Cumulus) until a reload, and says so in chat.
  - `<on>` is `true` or an option name. Programs then see `AFTERGLOW_PASS_BLOOM` / `AFTERGLOW_PASS_EXPOSURE`
    (defined before the pack's conditionals). A pass that can't run is off, the pack screen says why, its image
    stays empty.
- Host (`SpirvPasses`): loads SPIR-V + manifest, picks a variant per device capability (subgroup builds), fills
  specialisation constants from options, so a preset change re-creates pipelines without compiling; shader modules
  and the pipeline cache outlive reloads. Dispatches are timed as `native:<pass>/<entry>`.
- The built-in pack's bloom and auto exposure are these passes (its old `composite5`–`7` are gone), and so is
  its Cumulus ground map (old `shadowcomp3`–`7` gone, with the `cloud_wrap_a/b` images; `shadowcomp2`'s scatter
  stays GLSL because the hold needs all of it done first), and so is its Cumulus march (old `deferred1_a`/`_b`
  gone). The march's Slang (`src/main/passes/cloudmarch/`) is a line-for-line copy of the pack's `lib/sky.glsl`,
  `lib/fog.glsl`, `lib/clouds.glsl` and `lib/clouds/` (each names the other): a change to the GLSL clouds must be
  made in both, and `CloudMarchDeviceTest` fails until it is.
- A pass has a stage (`PassCatalog.stage`): `SHADOW` (after shadowcomp compute), `FINAL` (before final) or
  `BEFORE_PROGRAM` (just before the deferred/composite program its request names, after that program's compute
  programs; a name the pack lacks turns the pass off). `SpirvPasses.dispatch(stage, …)` runs one stage,
  `dispatchBefore(program, …)` the last. Per-frame values a pass needs besides the frame block come in
  `NativePass.Values` (camera, frame time, first component of each custom uniform; and the frame state with the
  whole custom-uniform pool, for a pass with a block of its own); game textures by sampler name in
  `Context.textures`.
- Exposure history is lost on a resize: `PackImages` remakes every image, fixed-size ones too, when any image is
  screen-relative (the built-in pack's `bloom_img` is), so exposure jumps to the metered value once.
- **Wind:** Wind Direction (`agClouds.z`, degrees from east toward south) is where the wind carries things: the
  clouds (every style: `cloudWind()` is the offset their patterns are read at, minus the way they have been carried,
  so normalised it points upwind; `clusterVelocity()` the way they move), the water's waves and the mist's patches all
  travel toward it. Until 2026-11-27 the clouds went the other way (the sign of `cloudWind()`), against the label and
  the water. Pinned by `everythingTheWindCarriesTravelsTowardWindDirection` (sources) and on llvmpipe in
  `CloudMarchDeviceTest.wispsFadeWithStepSize` (the old sign fails it). Not seen in the game.
- **Cumulus against real clouds:** `docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md` (what
  matches, what differs, sources); plan `docs/superpowers/plans/2026-12-02-afterglow-cumulus-realism.md` (stage A the
  cloud base and the day's convection, B cloud shadows on the ground, C anvils).
  - Stage A, the base (`agCloudBase`, Cloud Base Rise `CLOUD_BASE_RISE` 0–2, mood): blocks added in `cloudAltitude()`
    (GLSL under `CLOUDS == 4`, the Slang copy always), so the keeper, the march, mountain cloud and the GLSL clouds
    all follow: −16 at night and dawn, +48 from 8000 to 12000, × (1 + 0.5·agHot − 0.5·agHumid), −32 × rain; 0 at
    Cloud Base Rise 0. The older march cases (`CloudCases`) and `wispsFadeWithStepSize` run at Cloud Base Rise 0, so
    they keep their meaning; `half-medium-noon-base` and `half-medium-thunder-base` run it at 1 (+29.7 and +4.1
    blocks). **Status:** unit tests (`WeatherPlanTest`, `BuiltinPackTest`, `CloudFrameTest`); run on a software Vulkan
    device in a test: GLSL against Slang on llvmpipe (Mesa 25.2.8), every march case passing, `CloudGroundDeviceTest`
    too. The thunder case found one more regrouping: the small shapes' coordinate `q` in `cumulusBody` is now
    `precise` on both sides (`CUMULUS_PRECISE`; Mesa computed it differently in the two modules, q.y two float steps
    off, and the wisps' fibre read the next 8-bit value). Not seen in the game.
  - Stage A, the day's arc (`clusterDayArc`, `clusterEveningCollapse` in `lib/clouds/clusters.glsl`, applied in
    `shadowcomp3.csh`; GLSL only, no Slang copy): six parts, dawn (-1000, near 0.1, no towers) and the morning's puffs
    from 2000 (two game hours after sunrise); from dusk the near clusters that are not giants (`kind.b < 1.5`) lose
    40 % of their height and gain up to 0.08 in width as `clusterEveningCollapse` (smoothstep 11000-13000 up, 22000-23500
    down, so 0 across the wrap) x Cloud Day Cycle x near share. **Status:** covered by unit tests only
    (`BuiltinPackTest.theMorningComesLateAndTheEveningFlattens`, source asserts; the keeper is not in the march cases);
    seen in `rendersViews` pictures on llvmpipe at worldTime 1000, 3000 and 12500 (temporary edit, not kept): almost no
    near cloud at 1000, puffs at 3000, dark sunset sky at 12500 where the flattening is hard to judge. Not seen in the
    game or on a GPU; values untuned guesses.
  - Stage B, cloud shadows (`cloudShadowAt` in `lib/clouds/shadow.glsl`, Cloud Shadows `CLOUD_SHADOWS` 0–1, mood,
    `agCloudMix2.w`; GLSL only, no Slang copy): `shadowAt` in `lib/lighting.glsl` is now `shadowAtGround` times the
    clouds' shade (Cumulus, Overworld only), so deferred terrain, forward entities/particles and water share it, at
    every distance. The point is carried toward the sun to 20 blocks above the cloud base and read in 2D: cluster,
    cover, one read of the billows with cumulusBody's wind, lean and warp (copied, with a comment: cumulusBody stays
    pinned to its Slang copy), edge ±0.08, depth 0.8 (puffs) to 0.95 (towers, giants). Faded by the sun from 0.2 to
    0.35 of toSun.y (about 12° to 20°), by rain, and over the 40 blocks below that layer (none above it); exactly 1
    where faded out, so Cloud Shadows 0 leaves the sunlight as it was. Programs that do not march (water, reflections'
    composites) read the noise volume for it too, so water and shore match. Not in the volumetric light.
    **Status:** covered by unit tests (`BuiltinPackTest.cumulusShadesTheGroundInTheSun`: compiles in every dimension,
    without shadows and without images; water reads the volume; exactly 1 when faded out, before the division;
    `cloudShadowsFitOpenGlsTextureUnits`: without images every program stays within OpenGL's 12 units, at most 10, as
    before); seen on a software Vulkan device only (llvmpipe, Mesa 25.2.8, 854x480, Xvfb,
    new Creative world, time frozen at 6000, looking down from y 150): against Cloud Shadows 0 a soft darker patch on a
    wooded cliff top continuing onto the water beside it, no seam at the shore. Not checked: that the patch lines up
    with the cloud overhead, drifting with the wind, low sun. Not seen on a GPU; GPU cost not measured (a field, cluster,
    warp and one or two billow reads per sunlit pixel).
  - Stage C, anvils (`cumulusTropopause`, `cumulusCappedTop`, `cumulusAnvilAmount`, `cumulusAnvil` in
    `lib/clouds/cumulus.glsl`, copied line for line in `cumulus.slang`; Anvils `ANVILS` 0–2, mood, `agCloudMix2.z`;
    High and Ultra only, with the giants): a tropopause at 0.6 of the tallest possible giant's height above the base
    (2,700 blocks at the defaults); a giant's top is capped at 1.06 of it, in the body and in the light by height. A
    slab of anvil, a flat lid at the tropopause (fading over its top hundredth) whose ragged underside hangs to 0.9–0.98
    of it (lower where the anvil is thick, raised toward its thin edges, moved ±0.02 by the fibres), lies downwind of
    every cloudy giant whose middling top at full towers would pass the tropopause, fading with how much of a giant the
    map puts there (no rim): three reads of the cluster map, 0, 0.45 and 0.9 cells upwind, thinning 40 % over that
    reach; at most 0.5 dense (×Anvils, ×(1 + thunder)), streaked by the wisps' fibres read at a tower's size (fading
    as the reads spread past 80–160 blocks at Cumulus Size 1). Laid over the body as the shelves are, in the march's
    and the light's reads; `cumulusEmpty` stops the leap at it. At Anvils 0: no cap and no anvil, bit for bit.
    **Status:** unit tests (`BuiltinPackTest.theTallestGiantsStopAtTheTropopause`: none at Anvils 0, the body left
    bit for bit without an anvil, the leap stops at it, nothing at Cloud Quality 1 and 2); the Slang anvil run on llvmpipe
    (Mesa 25.2.8) in `CloudMarchDeviceTest.anvilsSpreadDownwindOfTallGiants` (fixture `src/passfixtures/anvils.slang`,
    a lone giant: at most 0.5, its middle 0.31 cells downwind of the giant, none outside its slab or at Anvils 0, nothing
    over the capped heads; flipping the upwind read's sign fails it). Run on a software Vulkan device in a test: GLSL
    against Slang on llvmpipe, `anvils-high` and `anvils-thunder` with the other cases, all passing (46 tests, 1
    skipped: `rendersViews`). Looked at in `rendersViews` pictures on llvmpipe (`weather-5-building`, Anvils 1 against
    a temporary build at 0): a pale flat sheet over the left bank's head, nothing else changed much; its lower edge
    reads hard and its upper edge ragged (a real anvil is the other way round: a flat smooth top, a ragged base). Since
    2026-12-03 the right way up and without a rim (report B2, C4): `CloudMarchDeviceTest.anvilsFadeAtTheirEdgesAndLieFlatOnTop`
    (fixture mode 4, the amount alone: no step over 0.3 between points 40 blocks apart, where it was 0.6; the top
    flat at the tropopause, the underside varying more) failed on the old code and passes; the old band fails its
    underside check. GLSL against Slang on llvmpipe (Mesa 25.2.8) in every march case. Seen in `rendersViews` on
    llvmpipe: the sheets still float, as the giants' drawn bodies never reach them (the lone giant's body has cloud
    up to about 0.2 of the tropopause only, though the cluster model gives it a top past it: report C3). Not seen in
    the game or on a GPU; GPU cost not measured; values untuned guesses.
  - Giant Form (report C3, `docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md`, stage 1 of 3;
    `GIANT_FORM` 0–1, default 1, mood, `agGiantForm`, in the march's frame block; `lib/clouds/cumulus.glsl`, copied line
    for line in `cumulus.slang`). The giants are drawn as storm towers:
    - the giant's shapes weighted by size (mass, lobes, columns, billows 0.5, 0.29, 0.16, 0.05; amplitude ∝ size^0.82);
    - its bumps calmed to 0.12 of a puff's;
    - its cover kept at Cloud Coverage 1 or more, plus `GIANT_STEM_COVER` 0.09;
    - a stem whose threshold climbs `GIANT_STEM_RISE·h + GIANT_STEM_TAPER·h³` (0.05, 0.15), written as a correction
      to the threshold that shares no terms with the dome;
    - its size read as a disc of 0.7 cells round its cell (`clusterGiantDiscs` in `lib/clouds/clusters.glsl`, copied
      in `clusters.slang`; four texel reads near a giant), not blended into a neighbouring tower's 1.5 over a whole
      cell, which drew a giant among towers as a triangle (its top is in proportion to its size). Towers and cover
      stay blended; the anvils read `clusterAtBlended`, without the discs;
    - its top without the top's noise (`cumulusTopFrom`): that noise's finest octaves are texel-sized, about 6 blocks,
      and scale the top by up to 15 %, which on a giant's 3,000 blocks combed its head into vertical teeth.

    Giant Form's sums (cover, stem, storm shapes) are `precise` on both sides (`CUMULUS_PRECISE`): Mesa fused them
    differently in the two builds, one half-float step in red that the history spread past 0.1 %.

    Every change runs under `if (form > 0)`, so Giant Form 0 is today's look to the bit. This was checked once
    against the old code, Slang only, on llvmpipe. A mix with weight 0 that shared the dome's terms moved 53 of 294k
    densities by a float step, because the driver fused them differently. **Status:** run on a software Vulkan device
    in a test: `CloudMarchDeviceTest.giantsFillTheirTowerToTheTropopause` (lone giant fill 47 / 39 / 17 % at 0.05 /
    0.5 / 0.9 of the tropopause, was 34 / 4.4 / 0; within 5 points on a thin day) and `giantsAreTowersNotFoam`
    (outline roughness 4.4 / 3.9, was 8.1 / 8.6), both failing on the old code. GLSL against Slang in every march case
    (plus `half-high-giants-form0`, `-thin-day`). Unit test: `BuiltinPackTest.giantFormIsAStormTowerOnlyWhereItIsOn`.
    `giantsStandAsTowersAmongTowers` (a giant among towers reaches 0.9 of the tropopause over 0.68 / 0.65 of its
    skirt, was 0.50 / 0.36; fails on the code before the discs). Seen in `rendersViews` on llvmpipe: a solid tower with
    rounded shoulders now (the triangle traced and fixed); `giantHeadsAreNotCombed` (a vertical slice's columns stand
    at most 0.024 from their neighbours through the head, was 0.071; fails before), and the weather views' heads are
    rounded masses, not teeth. The dappled close-up wall (a giant's outer part, where its blended tower amount falls, drawn
    with puff billows) traced and fixed: the giant's shapes, bumps and wear follow the giants' share of the
    cloud (`skin`, `giantShapes`, `formShapes` in `cumulusBody`; `cumulusGiantShapes`: the four cells' cover by the
    cluster read's weights, each up to its own top, never read off the size, which jumped at the discs' fallback and
    `clusterRead`'s gate; only under Giant Form), `giantSkinsAreNotPuffs` (0.79 before, 0.53 since) and
    `giantShapesChangeSmoothlyThroughTheCloud` (2,563 steps over 0.1 in `GIANTS` with the size share, none since), bit
    for bit at Giant Form 0 (checked once, Slang); seen on llvmpipe in `rendersViews` only. The straight vertical walls
    left on a giant are folds of its own straight-sided wall, not seams (the note's "The straight walls"). Stage 2, the head
    (`GIANT_HEAD_FROM` 0.75 of the tropopause, `GIANT_HEAD_SPREAD` 2): above it the edge softens to twice the flanks'
    and the bumps fade (calvus), and in the anvil's band the merge's fibres are laid across it (capillatus);
    `giantHeadsAreSoftAboveTheFreezingHeight` (head 1.63 / 1.94 times as soft as the stem, 0.83 / 1.20 without), a new
    view `giant-head-fog0` (subtle there; no fibres seen in any view). The wear on a giant's flanks calmed to
    `GIANT_WEAR` 0.12 of a puff's above 0.1 of its height (the base keeps it, untested: a level slice cannot see it);
    `giantFlanksAreCrisp` (0.423 / 0.266, was 0.532 / 0.350); the fill band at 0.5 widened to 30–42 % for it. Unexplained:
    fine horizontal stripes on the wall in `giant-near-base-fog0`, before and after. Not seen in the game
    or on a GPU; GPU cost not measured; values tuned to the test's targets only.
- **Cumulus bases** (`cumulusSkyBelow`, `cumulusGroundBounce`, `cumulusTauBelow` in `lib/clouds/cumulus.glsl`, copied
  in `cumulus.slang`; `CLOUD_SKY_BELOW`/`CLOUD_GROUND_BOUNCE`/`CLOUD_TAU_BELOW` in `march.glsl`, Blocky keeps 0.35 / 0.015
  / 1): the light under a cloud follows its local top (`cumulusTopHere`, set in `cumulusHeightIn`), `cumulusBigHere` =
  smoothstep(60, 400) of it, 1 in rain. A puff's base sees 0.8 of the sky (was 0.35), 0.08 ground bounce (was 0.015) and
  half its depth toward the sun (scaled toward 1 up the cloud); a cloud 400 blocks deep, a giant or any cloud in rain
  keeps the values from before 2026-12-06, so no base is darker than it was. Run on a software Vulkan device in a
  test: GLSL against Slang on llvmpipe in every march case (`CloudMarchDeviceTest`, passing). Looked at in
  `rendersViews` pack pictures on llvmpipe against the code before: `puffs-ground` bases grey instead of navy,
  `rain-fair` unchanged. Values untuned guesses; not seen in the game or on a GPU.
- **Cumulus shelves** (`cumulusShelfAt` in `lib/clouds/cumulus.glsl`, copied in `cumulus.slang`): a giant's shelves are
  shared out over the 2x2 cluster cells round the point by their bilinear weights, and each cell's share now counts only
  as a part of the giants' total weight (`cumulusCellGiant`: a cell's tower amount × its size past 1.5–3, read with
  `texelFetch`). Before 2026-12-03 the shares were measured against all four cells, giants or not, so near a cell edge
  a shelf reached only where the blend passed 0.45: thin strips along cell edges, seen as straight lines converging on
  the giants and straight bars beside them (report B1). **Status:** `CloudMarchDeviceTest.shelvesCoverTheirGiants`
  (fixture mode 3 of `src/passfixtures/anvils.slang`, Slang only: a lone giant at eight camera offsets, the shelves
  must cover at least half the columns under the giant and reach none where it has no share) failed on the old code
  and passes; GLSL against Slang on llvmpipe (Mesa 25.2.8) in every march case. Seen on a software Vulkan device only
  (`rendersViews`, giants-y400-fog0 and giant-side-fog0): the lines and bars are gone. A thin horizontal line at the
  horizon in giants-y400 stays with Anvils 0 as well; not traced. Not seen in the game or on a GPU.
- **Cumulus wisps** (`lib/clouds/cumulus.glsl`, copied line for line in `cumulus.slang`): Wisps option `WISPS` 0–2
  (mood, `agWisps.x`; none at Cloud Quality Low, which has no detail). `cumulusBody(p, detail, stepSize, wisps)` holds
  the shape and `cumulusCloud` lays the shelves over it; `cumulusDensity` passes `agWisps.x·detail`, and
  `cumulusLightDensity` (march.glsl's `CLOUD_LIGHT_DENSITY`, defaulting to `CLOUD_DENSITY` for Blocky) passes 0, so
  the light's reads toward the sun carry no wisps. Fibre = the noise volume's wear channel at the billows' cell,
  stretched ×1/3 along Wind Direction, ×1.5 across. The fray moves the edge, not the density: before the smoothstep,
  `base += (fibre − 0.5)·0.15·fray`, read only where `|base − threshold| < spread + 0.075·wisps·fade`. `fray =
  wisps·fade·where`, where = the largest of ragged base (×(1+rain), not under a giant: its base is a flat shelf),
  sheared storm tops (towers×thunder), downwind side (the upwind read the trailing wear already makes, read once for
  both) and a thinning cluster (`cluster.y` below about 0); fair-weather heads are not frayed. Lone wisps in clear air
  under a sparse mask (`noisetex.b` at `/(72·billow)`, amount 0.05), spared the wear; not where the march leaps
  through air too clear for cloud (`cumulusEmpty`). Wisps fade as reads spread from 0.25 to 0.5 billow (20–40 blocks
  at Cumulus Size 1, times the band's size). Ported from the Wisps branch onto the giants with Giants' scale (billow
  96 then, 80 since "Cumulus size and puffiness" below; puffs 40, towers 150); that branch's larger bodies (144), finer
  grain (80), deeper puffs (56), taller towers (190) and wider warp were left out, as the giants were tuned at that
  scale.
  - **Status:** GLSL vs Slang on llvmpipe in `CloudMarchDeviceTest` (5 wisps cases: none, thunder, rain, Full Ultra,
    giants) within the 0.1 % `DriverTolerance`; density fixture (`src/passfixtures/wisps.slang`, Slang only): Wisps 2 =
    Wisps 0 at reads a billow apart or more, reads without detail and the light's reads carry no wisps, at Wisps 1
    ≥10 % of edge points and of points at 0.6–0.95 move by >0.02, lone wisps appear, wisps still show at 0.4 billow,
    no step on rows under half a block apart, the upwind sign pinned. Checked once when ported, not kept: Wisps 0,
    the light's reads and far reads at Wisps 2 equal the Cumulus from before, bit for bit. Mutations of the fray reach,
    the lone mask and the giant-base gate each fail cases. The Wisps branch's tuning was by eye on its 2D-noise preview
    at its scale; not re-tuned here. Not seen in the game, not on a GPU; GPU time not measured (the fray adds up to two
    reads per edge step).
- **Cumulus size and puffiness** (`lib/clouds/cumulus.glsl`, copied in `cumulus.slang`): a billow is 80 blocks at
  Cumulus Size 1 (was 96), and the wear is 0.5 (was 0.43). Size Variety `SIZE_VARIETY` 0–2 (mood, `agWisps.z`): each of
  the field's eight bands (`cumulusRegion`) reads the noise volume at its own size, `2^(variety·0.5·(2·fract(k·0.618 +
  0.31) − 1))` (0.71–1.41 at 1, 0.5–2 at 2, all 1 at 0), blended across band borders with their reads; every shape fade
  in `cumulusBody` measures the step against that size (`shapeStep`). Sizes are fixed in the world, not in time: a
  scale that changed with the weather would slide the shapes by |position + cloudWind()| times the change. Cloud
  Puffiness `CLOUD_PUFFINESS` 0–2 (mood, `agWisps.y` = option × `wxPuff`, the weather type's scale: fair 1.3, building
  1.4, grey sheet/overcast 0.6, …): the billows-on-billows reach 0.15·puff (was a fixed 0.12), read where the edge is
  within 1.05 times that (was 0.12, so a giant's bumps were cut off near the edge's window). High quality and up only.
  The shelves' fade still uses the usual size.
  Giant Merge `GIANT_MERGE` 0–2 (mood, `agWisps.w`): on a giant, `clutter = merge·giant·near·busy`, where near = how
  close the large shapes (and billows) put the point to the edge against the bumps' reach (`1 − smoothstep(0.2, 1,
  |base − threshold| / (spread + puffReach))`) and busy = how far the bumps outreach the edge's width
  (`smoothstep(1, 3, puff·fade / spread)`, fade = the first bump octave's). There the spread is widened by
  ×(1+clutter), the bumps cut by ×(1 − 0.6·clutter), the wear by ×(1 − 0.5·clutter), and the wisps' fibres laid across
  with fray `clutter·fibreFade` (so the light's reads carry them too, unlike Wisps). At 0 every value is as before.
  - **Status:** GLSL vs Slang on llvmpipe in `CloudMarchDeviceTest` at the defaults (variety 1, puffiness 1, merge 1);
    `wispsFadeWithStepSize` runs at Size Variety 0. The commits went in while the device tests were still running;
    the whole `./gradlew check` then passed on Mesa 25.2.8 llvmpipe with `spirv-val` (2026-11-27, 906 tests, none
    failed), and CI passed on `main` after the merge (llvmpipe on `ubuntu-latest`). Looked at in `rendersViews` pictures
    on llvmpipe (merge 0 against 1). Not seen in the game, not on a GPU; GPU time not measured; values untuned guesses.
- **cloudground status:** built, and run on llvmpipe in `CloudGroundDeviceTest` against a GLSL copy of the old
  `shadowcomp3`–`7` (`src/passfixtures/groundref.comp`): same bits in held, view and smooth over three frames with
  a moving camera, at every Cloud Wrap value; three deliberate mutations each fail it. Not run in the game.
- **cloudmarch status:** built, and run on llvmpipe in `CloudMarchDeviceTest` against the pack's own
  `deferred1_a`/`_b` (fixture copies compiled into a copy of the pack, as the mod compiles them). On Mesa 25.2.8
  the march (raw, rawd) and the history are the same to the bit; on Mesa 26.0.8 (GitHub's `ubuntu-latest`) one
  distance in one texel of one case differs by 0.002 %, the driver rounding a step of the two compilers' SPIR-V
  differently. So the test allows up to 6 texels an image within 0.1 % (3 until 2026-12-01, when one march texel spread to
  five in the history) (`DriverTolerance`; never the 1e6/-1
  markers): checked after every frame, over eight frames (still, moving, a 40-block jump), at every
  Cloud Resolution × Cloud Quality, with thunder, at dawn, mountain band on and off, with a NaN history texel and
  after the images are remade; three mutations each fail it. 67x41 synthetic frames. Not run in the game, on a GPU,
  or built on Windows/macOS; GPU time against the old GLSL not measured
  (`docs/superpowers/plans/2026-11-23-afterglow-n1-cloud-march-progress.md`).
  Since the clusters, giants, shelves, deep shade, the air and the far surface were ported (N2): both sides read a
  synthetic cluster field (`CloudCases.ClusterField`; the keeper is not under test there), at Cumulus Distance 12000,
  with cases for no far surface, giants at High and Ultra, 16000 blocks, a camera at y 300 and inside a giant, and a
  field replaced mid-run. On Mesa 25.2.8 the test passes: 31 of 32 cases are the same to the bit over all eight
  frames, and `half-medium-noon-no-mountain` has one texel within 0.1 % at frame 3: two light terms a float step
  apart (Mesa evaluates the sky light's `mix` and the sunlight's chain of multiplies differently in the two modules),
  which the blue's rounding to 16 bits shows; left to `DriverTolerance`. Mutations of the shelf reach, the far light
  weight and the horizon's sea level each fail several cases. Also passes on Mesa 26.0.8 (CI), within
  `DriverTolerance`.
  The Cumulus warp's coordinate (`cumulusBody`, the shelves' billows) is `precise` on both sides: Mesa regrouped the
  GLSL's `cumulusTime() * 0.0004` (constant first), one float step off, and llvmpipe's 8-bit filter weight turned
  that into a 0.33 % distance (`half-medium-thunder`). In `cumulus.glsl` it is the macro `CUMULUS_PRECISE`, empty
  unless the program defines it (the fragment programs are GLSL 3.30; Afterglow's preprocessor has no `__VERSION__`):
  only the test's reference `deferred1_a` does. The small shapes' coordinate `q` in `cumulusBody` is precise the same
  way (found with the cloud base on, `half-medium-thunder-base`).
  `cumulusField` reads `noisetex` by hand (`cumulusFieldNoise`: four texel reads blended in float), on both sides:
  llvmpipe returns a filtered read of an 8-bit texture rounded to 8 bits, and `cumulusRegion`'s blend magnified each
  1/255 step of the field into a vertical wall in the billows, seen as vertical streaks in the light of towers and
  giants (found with `rendersViews`; gone there on both sides; not re-checked in the game, where the sky came out
  different).
- **Status:** built, and run on llvmpipe in `NativePassesDeviceTest` (bloom, exposure, odd sizes, NaN/Inf pixels,
  base, subgroup and GLSL histogram builds give bit-identical bins). Not yet run in the game, on a GPU, or built on
  Windows/macOS. GPU time against the old GLSL programs not measured
  (`docs/superpowers/plans/2026-11-12-afterglow-f-slang-checkpoint.md`).

### Afterglow-only pack extensions
- `pack.properties` (UTF-8, beside `pack.png`): `title`, `version`, `author`.
- `# afterglow.track.NAME = hue|warmth|tint|red|green|blue|light|colour` — coloured slider track.
- `# afterglow.kind.NAME = mood` — live option applied without reload; needs a custom uniform reading it and no
  shader using `NAME` as a macro; numeric/toggle options only.
- TAAU: `afterglow.pass.taau=true`, `afterglow.pass.taau.scale=` 0.5/0.67/0.75/1.0,
  `afterglow.pass.taau.sharpness=` 0–1 (numbers or numeric options). World drawn at that scale with per-frame
  sub-pixel jitter; a pass between last composite and `final` rebuilds window-sized `colortex0` from history,
  following camera motion (not per-mob), brightness-weighted to avoid flicker. `final` sees window size in
  `viewWidth`/`viewHeight`. Pack gets `AFTERGLOW_TAAU` and `afterglowJitter` (render pixels);
  `gbufferProjection` includes the jitter, as in Iris. Hand taken as drawn. Checked with and without Sodium.

### Options and config
- `config/afterglow.json`: `pack`, `enabled`, `options` (non-default values), `menuKey`/`reloadKey`/`toggleKey`
  (SDL scancodes; 65 = F8, 66 = F9, 67 = F10: now only the defaults of the Controls entries, see "Keys"),
  `welcomeShown`/`openGlHintShown` (the one-time toasts).

### Keys, hints, F3, safe start, Mod Menu (QOL, 2026-11-27)
- **Keys** (`Keys`): key mappings through Fabric API's key mapping module, bundled (jar-in-jar; Iris bundles the same
  version), so Afterglow still needs no Fabric API. Without Iris: `key.afterglow.menu/reload/toggle` under
  "Afterglow". With Iris on OpenGL (`standingBy`): none registered, none handled; Iris's keys and screens only (the
  title/pause-screen menu key is not handled either). With Iris on Vulkan: Iris registers only
  `iris.keybind.shaderPackSelection` (its `VKOnly_InitKeys`), whose screen `IrisScreenMixin` replaces; Afterglow
  registers `iris.keybind.reload` and `iris.keybind.toggleShaders` under Iris's category (`IrisVKOnly.irisKeybindCategory`,
  reflection) with Iris's defaults (R, K), so options.txt's bindings are shared between renderers. The menu press is
  left to Iris in the world (Afterglow never consumes it) and matched by name on the title/pause screens;
  `IrisScreenMixin` never opens a second pack screen over one. If a name is taken already, the existing mapping is
  used by name. Reload/toggle are `consumeClick` (world, no screen open), no longer polled with any screen open.
  Read from Iris 1.11.7's bytecode, not tried with Iris in the game.
- **Hints**: once per install, in the first world (not with `screenshotAfter`/`packScreen`, not while Iris runs packs):
  a toast with the menu key; on OpenGL a toast and a chat line that Vulkan runs more.
- **Copy Error / Open Log** at the left of the pack screen's foot (in place of the version) while there is a problem;
  they step aside while a notice shows there. Copies "Afterglow VERSION, Vulkan (GPU, driver …)", the pack and the
  problem; opens `logs/latest.log`. The red problem text under Pack Settings now gets only the lines that fit above
  the foot (none at 854x480, GUI scale 2, where it used to run under the foot's buttons), and hovering "Not running"
  shows all of it.
- **F3**: `AfterglowDebugEntry` registered as `afterglow:afterglow` (`DebugScreenEntriesMixin`, `<clinit>` RETURN) and
  `IN_OVERLAY` by default (`DebugScreenEntryListMixin`, as Iris does on OpenGL). Lines from `PackManager.debugLines`;
  nothing while Iris runs packs.
- **Safe start** (`core/CrashGuard`): `config/afterglow/crash-guard.txt` is written before each load (and the
  fallback's) and removed after 300 frames with the pack, or 10 frames and 30 s (or when nothing runs), or on `Minecraft.stop` (optional hook). Two sessions in a row that
  end with it present: the next start sets `enabled` false in memory only, does not even read or compile the pack
  until shaders are turned on (key, screen or Iris's file), says so in chat, clears the file.
  Java failures while loading were already caught; this is for driver crashes.
- **Translations** (`Translations`, `ClientLanguageMixin`): without Fabric API the game never reads a mod's
  `assets/*/lang`, so Afterglow's lang files are added from the jar to the table `ClientLanguage.loadFrom` builds
  (at its `Map.copyOf`), under anything a resource pack defines. Optional.
- **Mod Menu**: `compat/ModMenuEntry` ("modmenu" entrypoint): the pack screen; Iris's `ShaderPackScreen` (reflection)
  while Iris runs packs.
- **Status:** `CrashGuardTest` unit tests. Seen on a software Vulkan device only (llvmpipe, Mesa 25.2.8, 854x480,
  Xvfb, `runClient` without Iris, Sodium or Mod Menu, 2026-11-27): the three keys under "Afterglow" in Key Binds
  (F8/F9/F10, saved in options.txt), F8 on the title screen and in the world, the welcome toast once the loading
  screen closed, the F3 lines, translated screens, Copy Error (clipboard text checked) and the foot's layout with
  `afterglow-broken`, a safe start from a hand-written guard file (no pack read; F3 "safe start"; F10 loaded it),
  the guard settling by the 30 s rule, and two sessions killed while the fallback was loading tripping it. Not seen:
  anything with Iris installed (OpenGL or Vulkan), Mod Menu, the OpenGL toast, Open Log, a real driver crash, a GPU.
- `config/afterglow-options.txt` lists a loaded pack's options. Unknown names/values are reported in chat.
- Patches: `config/afterglow/patches/<pack>/` as `NAME=value` files. Applying writes options where the pack's
  options are kept anyway (Iris's `shaderpacks/<pack>.txt` when Iris is installed).
- OptiFine-style constants are options when they have a value list in a comment, or are a `const bool` a screen
  names. Constants aren't macros (`#if` in `shaders.properties` can't test them). Profiles' `program.NAME` switches
  are ignored; `screen.NAME.comment` not shown.

### Iris interop
Iris runs only on OpenGL; on Vulkan it leaves its renderer out and Afterglow follows that. On Vulkan with Iris
installed, Afterglow reads the pack and on/off from `config/iris.properties` and options from
`shaderpacks/NAME.txt`; `afterglow.json` `options` are laid over them and `enabled` still works; changes to Iris's
files are picked up within ~1 s. Afterglow's screen replaces Iris's on Vulkan and writes choices back to Iris's
files (keeping other lines). If `iris.properties` doesn't exist yet, `afterglow.json` is used. Afterglow Default is
stored in `afterglow.json` only.

### Sodium
- Sodium terrain uses `gbuffers_terrain` (solid, cutout) and `gbuffers_water` (translucent). Its vertex gets 16
  extra bytes (offsets 20–36) for normal, tangent, mid-texcoord, block ID, decided once at startup (more VRAM even
  with shaders off). Left alone when Iris is running packs.
- Shadow pass: every built section within shadow distance, all faces. Draw commands are rebuilt from Afterglow's
  list for the shadow pass then again for the camera; block face culling is toggled off during it. Five optional
  hooks against Sodium 0.9.2's vertex and uniform layout.
- Terrain programs compile per Sodium pipeline on first bind (during that frame).
- Unchecked: chunk fade-in (pack program doesn't fade), Sodium + improved transparency, anything in motion.

## Status with published packs

Tested alongside Iris 1.11.7, Sodium 0.9.2, Lithium 0.26.2, Fabric API 0.162.0.

**Complementary Reimagined r5.9.3** — loads at defaults on Vulkan with no overrides; sky, shadows, terrain,
entities, water, rain, particles, hand, pack clouds, deferred and composites all run. Colored lighting
(`COLORED_LIGHTING`, Very High profile, 192) and world-space reflections (`WORLD_SPACE_REFLECTIONS`, Ultra) work
on Vulkan. Memory: colored lighting 18 bytes/voxel (128→18 MiB, 192→61, 256→144, 512→1152, 1024→4608 MiB);
reflections add a buffer of 48.5 MiB at 128 up to 773 MiB at 512+. Ultra total 345 MiB; 512 + reflections 1957 MiB.
On OpenGL it fails at defaults (`composite1` needs 15 texture units, the game's GL renderer has 12) — works with
`SHADOW_QUALITY=-1`. Not yet looked at: sunrise, snow, underwater since slice 10 (dark-square particles there),
the moon, things in motion, ID-keyed effects, `WORLD_SPACE_PLAYER_REF`. Lingering-potion clouds look split
blue/grey — that is the pack's own colour rule for water-coloured particles, not a bug. A thin bright line along far
waterlines has unknown cause. `cloudHeight` fixed at 192.

**BSL v10.1.8** — runs on Vulkan (shadow, terrain, entity, block entity, sky, water, particle, hand, deferred,
deferred1, composite 0/1/4–7, final). `gbuffers_weather` unused (samples the depth it draws into), so the game draws
rain; game clouds still drawn. Only midday-by-the-lake and a torch-lit chest/bed/cow at night checked. Not tried on
OpenGL.

**Surveyed only** (put through `PackSurvey`, the real loader and compiler with no game; none seen in the game).
Last survey 2026-11-30: 30 Modrinth packs (latest versions), each at its defaults and at every profile it has
(`AFTERGLOW_SURVEY_PROFILE`), 179 runs, Overworld only; 167 load (98 before this round of work). Older handoff:
`docs/superpowers/plans/2026-11-13-more-packs-handoff.md`.
- Load whole at every profile: Astralex, Bliss, BSL, BSL Classic, Complementary Reimagined and Unbound r5.10,
  Spooklementary, Hysteria, Kappa, I Like Vanilla, Insanity, Lite, MakeUp Ultra Fast, Mellow, Miniature, Noble,
  Nostalgia, Pastel, RedHat, Sildur's Vibrant, Super Duper Vanilla, Vanilla Plus, Potato Shaders, Vanillaa.
- Load with parts left out: Photon and Rethinking Voxels (compute/prepare programs that write a colour buffer as an
  image, `colorimgN`: not supported, as the game's textures cannot be storage images); Bloop (its own
  `world0/shadow.vsh` uses an undeclared `lmtexcoord`); Solas at LOW/MEDIUM and Shrimple at one profile (geometry,
  shadow programs).
- Do not load:
  - Shrimple (4 of 5 profiles): images it declares but makes only with other options (`imgLocalBlockMask`), and
    `lpv.glsl` declaring an image format on a non-image. A placeholder image is not given: see "Placeholders".
  - Solas at defaults/HIGH/ULTRA: its images are declared under `#ifdef VX_SUPPORT` in shaders.properties, a macro its
    GLSL defines, so none is made, and its sampler is passed to a function (no placeholder). How Iris reads that is
    not known.
  - Visual Vibrance: requires Iris's `SEPARATE_HARDWARE_SAMPLERS` and `BLOCK_EMISSION_ATTRIBUTE` (per-block emission in
    the vertex data, which Afterglow's meshing does not carry).
- Read as Iris is thought to (from what the packs need; Iris itself not run): `#if` takes a float's whole part, an
  expression broken only by an empty macro or by unmatched parentheses is false; a changed `#define` gets an
  `#undef` before it; `profile.X = NAME:value`; an option's own default is always allowed; `texture` as a variable in
  full-screen programs; fixed-function matrices and `gl_FrontColor`/`gl_Color` in fragment stages; struct, array-typed
  and interface-block varyings; integer colour buffers (sampled nearest, never blended, no mipmaps; `colortex0` keeps
  a colour format); macros naming samplers and legacy samplers in `#define` bodies; memory qualifiers before an image
  type.
- Placeholders: a 3D sampler a program declares that the pack makes no image for here reads as zero (a one-voxel
  image), but only when every use is the first argument of `texture()` and its kin: the game's device has no robust
  image access, so anything that could index past one texel gets none.
- Geometry programs reading depth in the sky/opaque stages read the far plane (a white texture); in the translucent and
  hand stages the depth captured before translucents. Iris samples the depth being drawn.
- Profile values still refused (left at the pack's value): values outside an option's list and options Afterglow does
  not find (Bloop, I Like Vanilla, Hysteria ULTRA, Kappa, Pastel's Y profiles, RedHat, Vanilla Plus). Not checked
  against Iris.
- `AFTERGLOW_SURVEY_OUT=/abs/out.txt` writes the report elsewhere; `AFTERGLOW_SURVEY_DUMP=folder` writes each
  program as the rewriter gets it; `AFTERGLOW_SURVEY_IRIS=false` reads the pack without the Iris macros;
  `AFTERGLOW_SURVEY_PROFILE=NAME` applies a profile (options in `AFTERGLOW_SURVEY_OPTIONS` win over it).

Uniforms still zero include `darknessLightFactor`, `playerMood`, `heavyFog`, `isElytraFlying`, held-item IDs,
`eyePosition`, `relativeEyePosition`, `playerLookVector`, `entityColor`, `lightningBoltPosition`, `velocity`,
`bedrockLevel`, `endFlashIntensity`/`Position`, `isRightHanded`. `specular`/`normals` read black (no PBR maps).

Performance (854x480, by the lake, compare only numbers taken in the same sitting): Complementary loads in ~1.6 s
plus ~0.8 s compiling pipeline variants (first frame freezes); BSL ~0.95 s + 0.45 s. Frame times BSL 3.5–3.9 ms,
Complementary 2.9–3.2 ms; Complementary Ultra ~5.2 ms vs High 3.6 ms. Loading is parallelised: programs rewritten
and validated per thread, files read concurrently, pipeline variants compiled on the game's background threads.
