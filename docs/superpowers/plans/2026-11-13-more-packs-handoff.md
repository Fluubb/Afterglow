# More shader packs: where the work stands (2026-11-13)

Task: make more published packs run, starting from what stops Photon and others. This is a handoff note for the
next session; delete it when the work is merged.

## State of the branch

Everything below is committed on `ccr-78b37613-gigvmn`. **The full core test suite was not run to the end after
these changes** (the run was interrupted). Before the changes it was 665 tests, 1 failing
(`BuiltinPackTest.theWearMovesWithTheClouds`, which fails on the untouched branch too). No unit tests were written
for the new behaviour yet. The mod compiled (`./gradlew compileJava`) before the last few core edits; it has not
been compiled since the flat normal map was added to `PassRunner`. Nothing here has been seen in the game.

First things to do next session:

1. `./gradlew :core:test` and fix what the rewriter changes broke, if anything.
2. `./gradlew compileJava` for the mod.
3. Write unit tests for each item in "Done" (GlslRewriterTest, PackOptionsTest, CustomUniformsTest, PassDirectivesTest).
4. Update README's "Trying real packs".

## Setting up a fresh cloud session

- The build needs Java 25; the image has 21. Temurin 25 from
  `https://api.adoptium.net/v3/binary/latest/25/ga/linux/x64/jdk/hotspot/normal/eclipse` (use `curl -C -` and
  retry: the download resets), then `JAVA_HOME=/opt/jdk25 sh ./gradlew ...` (`gradlew` is not executable).
- Maven Central sometimes answers 429 on the first try; retry.
- Packs come from Modrinth (`https://api.modrinth.com/v2/project/<slug>/version`, files on `cdn.modrinth.com`).
  Slugs used: photon-shader, bliss-shader, makeup-ultra-fast-shaders, sildurs-vibrant-shaders, solas-shader,
  super-duper-vanilla, mellow, nostalgia-shader, vanilla-plus-shader, miniature-shader, insanity-shader,
  bsl-shaders, complementary-unbound.
- Survey one pack: `AFTERGLOW_SURVEY_PACK=/abs/pack.zip AFTERGLOW_SURVEY_OUT=/abs/out.txt ./gradlew :core:test --tests '*PackSurvey*' --rerun -q`.
  New: the report ends with "As the mod loads it" (the real loader and compiler, whole pack), programs the pack
  switches off are left out, `AFTERGLOW_SURVEY_DUMP=folder` writes each program as the rewriter gets it, and
  `AFTERGLOW_SURVEY_IRIS=false` reads the pack without the Iris macros. The survey has no `BIOME_` macros, so
  "reads BIOME_X" warnings in it are its own.
- Running the game: `apt-get update && apt-get install -y --no-install-recommends mesa-vulkan-drivers` gives
  lavapipe, and Xvfb is there. There is no world save, and making one with `runServer` was refused in the last
  session (it needs `eula=true` written on the user's behalf). Ask the user, or have them supply a save.

## Done (core, checked with the survey only)

| Change | Where | Packs it unblocked |
| --- | --- | --- |
| `MC_HAND_DEPTH` (0.125), `MC_NORMAL_MAP`, `MC_SPECULAR_MAP`; fixed macros shared by mod and survey | `FixedMacros`, mod `StandardMacros` | Photon, Bliss |
| `normals` reads a flat normal map (0.5, 0.5, 1, 1), not black | `SamplerNames.NORMALS`, `PassRunner` | needed by the macro above |
| `sampler` as an identifier is renamed (keyword in Vulkan GLSL) | `GlslRewriter.COMMON` | Photon, Bliss, Nostalgia, Vanilla Plus |
| `texelFetch2D`, `texture3DLod`, `textureCubeLod`, `texture2DProjLod`, `texture2DLodOffset`, `texture2DOffset` | `GlslRewriter.COMMON` | Bliss |
| `gl_FogFragCoord` as a value passed from vertex to fragment | `GlslRewriter` (`FOG_COORD`) | MakeUp |
| A fragment stage's own `layout(location = N) out` / `out` declarations are placed on the pass's attachments | `GlslRewriter.placeFragmentOutputs` | Mellow, Nostalgia, Vanilla Plus, Super Duper Vanilla |
| Pack functions named like newer built-ins (`round`, `fma`, `tanh`, ...) get their own name | `GlslRewriter.packDefinedBuiltins` | Miniature, Mellow |
| A uniform declared as another scalar type than the block holds (`uniform int framemod8`) is converted | `GlslRewriter.rewriteUniform`, `UniformLayout.glslType` | Sildur's, Bliss |
| A uniform the pack also `#define`s is read through a global, not our macro | `GlslRewriter` (`packMacros`) | Vanilla Plus (`prepare`) |
| `gcolor` / `colortex0` in a geometry program is the texture being drawn; repeated sampler declarations dropped | `GBUFFER_SAMPLERS`, `dropRepeatedSamplers` | Nostalgia, Vanilla Plus |
| Pack variables named `Position`, `Color`, `UV0`, `UV1`, `UV2`, `Normal` move aside in geometry programs | `VANILLA_INPUTS` | Mellow |
| Words in a comment after a directive no longer count as uses of a sampler | `DIRECTIVE_COMMENT` | Photon (`shadow`) |
| `textureGather` on a comparison sampler | `afterglow_shadowGather` | Nostalgia, Vanilla Plus |
| Low-precision buffer formats (`R3_G3_B2`, `RGB5_A1`, ...) | `BufferFormat` | Mellow |
| Options are found in every included file, whatever its name (`shaders.settings`) | `PackSources`, `PackOptions.read`, `ShaderPackLoader` | Sildur's (its shadow and composites were switched off) |
| Custom uniforms read matrix elements (`gbufferModelViewInverse.2.0`, column.row) | `UniformLayout.reader` | sun direction in Vanilla Plus, Nostalgia, Bliss, MakeUp |

## Where each pack stands (last survey)

- Load whole: Complementary, BSL, Bliss, MakeUp, Miniature, Nostalgia, Vanilla Plus, Super Duper Vanilla.
- Load without geometry programs: Sildur's (`gbuffers_water` reads colortex4), Insanity (`gbuffers_skytextured`
  reads gaux1): a geometry program reads a colour buffer its stage writes.
- Do not load: Photon and Mellow (raw 3D textures: `texture.deferred.depthtex0 = ... TEXTURE_3D ...`), Solas
  (`sampler3D floodfillSampler` and `uimage3D voxel_img` from its `image.` lines, refused in geometry programs).

## Still to do, in the order I would take it

1. **A geometry program reading a colour buffer its stage writes** (Sildur's, Insanity, partly MakeUp and Bliss).
   Plan: core stops refusing it and records the buffers per stage; in `PassRunner.attachExtras` (called from
   `GbufferPass` before each stage's pass opens) copy front to back with `encoder.copyTextureToTexture` and bind
   `backView` in `bindGbufferSamplers`. The program then reads the buffer as it was when the stage began.
2. **`depthtex0` in programs of stages after the opaque one** (BSL `gbuffers_weather`, SDV `gbuffers_block`):
   let it read the depth captured before translucents, as `depthtex1` does there.
3. **Raw 3D textures** (Photon, Mellow). The game's API has no 3D textures, so on Vulkan they must be images of
   `PackImages` (set 1) with a sampler and no storage use, filled once from the file through a staging buffer.
   Needs: `PackTextures` to parse the `TEXTURE_3D <format> <w> <h> <d> <pixelFormat> <pixelType>` form;
   bindings by stage, because `depthtex0` is the 3D texture in `deferred` only; RGB16F data widened to RGBA16F;
   `.mcmeta` blur and clamp (default linear, repeat).
4. Solas: find why its image samplers are refused in geometry and composite programs.
5. Photon after 3: `gbuffers_textured` reads `depthtex1` in the opaque stage (soft particles), and
   `gbuffers_water` and the two translucent kinds need a look.
6. Custom uniforms still unread: vector arithmetic (`vec2(a, b) * 0.51`), `lightningBoltPosition.w`,
   `biome_category`, player health.
7. Programs never loaded: `gbuffers_clouds`, `gbuffers_block_translucent`, `gbuffers_hand_water`,
   `gbuffers_armor_glint`, `gbuffers_spidereyes`, `gbuffers_beaconbeam`, `gbuffers_damagedblock`,
   `gbuffers_lightning`, `gbuffers_line`, `gbuffers_entities_glowing`.
