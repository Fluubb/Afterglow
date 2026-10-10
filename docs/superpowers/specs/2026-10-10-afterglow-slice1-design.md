# Afterglow, slice 1: legacy post-processing passes on Vulkan

Date: 2026-10-10
Status: awaiting review

## Purpose

Minecraft Java Edition is moving to a Vulkan renderer. It is an option in 26.2
and 26.3 and the default from 26.4 Snapshot 1. Iris only runs on OpenGL and is
being discontinued. Its successor, Aperture, is in private beta and its
developers have said it does not support old shader packs.

Afterglow is a Fabric client mod that runs existing OptiFine/Iris-format shader
packs on Minecraft's Vulkan backend. The full loader is too large for one spec,
so it is built in slices:

1. **Post-processing passes (this spec).**
2. Gbuffer programs on vanilla terrain, with multiple colour targets.
3. Shadow pass.
4. Sodium integration.

Slice 1 exists to prove the riskiest path end to end: legacy GLSL from a pack,
rewritten, compiled to SPIR-V by the game's own compiler, and drawn through the
game's rendering API on Vulkan.

## What the user asked for and what is assumed

Stated by the user:

- Shaders must work on the Vulkan renderer, including shader packs written
  before Vulkan.
- It must work on the newest version of the game.
- Start with the legacy pack loader, and with this slice.

Assumed:

- Fabric is the mod loader. NeoForge is out of scope for now.
- "Newest version" means the 26.3 release first, then 26.4 when it is stable.
- The mod is for real play, so a broken pack must never crash the game.

## Verified facts this design rests on

Checked against the 26.2 client jar and the 26.3 version manifest on the
development machine:

- `GpuDevice.precompilePipeline(RenderPipeline, ShaderSource)` exists.
  `ShaderSource` is `String get(Identifier, ShaderType)`, so a mod can supply
  GLSL text for a pipeline.
- `com.mojang.blaze3d.vulkan.glsl.GlslCompiler` compiles GLSL to SPIR-V. The
  game ships `lwjgl-shaderc` and `lwjgl-spvc` 3.4.3.
- `com.mojang.blaze3d.vulkan` mirrors `com.mojang.blaze3d.opengl` behind shared
  types: `GpuDevice`, `CommandEncoder`, `RenderPass`, `RenderPipeline`,
  `BindGroupLayout`.
- `RenderPassDescriptor.withColorAttachment` can be called more than once, and
  a pipeline has up to eight `ColorTargetState`s.
- `UniformType` has only `UNIFORM_BUFFER` and `TEXEL_BUFFER`. There are no
  loose uniforms.
- Class names are unobfuscated. The game requires Java 25.

## Open questions the implementation plan must answer first

These are not known yet. The plan's first tasks resolve them, and the design
may need adjusting once they are answered.

1. **Frame hook.** Where a mod can run passes after the world is drawn and
   before the HUD. The candidates are the level renderer's frame graph (the
   `com.mojang.blaze3d.framegraph` package and the place vanilla adds its own
   `PostChain`) or a mixin at the end of world rendering.
2. **Shader source at draw time.** `precompilePipeline` accepts a
   `ShaderSource`, but `RenderPass.setPipeline` does not. The plan must confirm
   that a pipeline precompiled with our source is the one used when drawn, on
   both backends.
3. **Compiler fix-ups.** Whether `GlslCompiler` assigns `layout(location)` and
   binding indices itself or needs them in the source.
4. **Fabric tooling for 26.3.** The Loom and Fabric API versions to build
   against, and how the build obtains a Java 25 toolchain.
5. **`glsl-transformer` licence and version.** Whether it can be bundled. If
   not, the rewriter needs another parser.

## Amendments after inspecting the game jar (2026-10-10)

Open questions 1, 2, 3 and 5 are answered. Question 4 is settled in the plan's
first task.

1. **Frame hook.** Depth is captured when `LevelRenderer.render` returns, and
   the passes run at the end of `GameRenderer.renderLevel`, after the hand and
   before the HUD.
2. **Shader source at draw time.** A pipeline precompiled with our source is
   cached per pipeline object and reused when drawn. Shader identifiers must be
   unique per pack load, and packs reload when the game clears its pipeline
   cache.
3. **Compiler fix-ups.** Vanilla's own shaders carry no explicit locations or
   bindings, so the game's compiler assigns them.
5. **`glsl-transformer` is AGPLv3**, so it is not used. The rewriter is
   hand-written on a small tokenizer.

Changes to the design that follow from this:

- **Depth conversion (new).** Vanilla's depth buffer is reversed compared with
  what legacy packs expect. A conversion pass writes legacy-convention depth to
  a texture that `depthtex0` to `depthtex2` read, and `gbufferProjection` is
  converted to match.
- **Keys.** Reload and toggle keys are set in the config file (F9 and F10 by
  default) and are not in the Controls menu, which would need Fabric API.
- **`fogColor` and `skyColor`** are approximated from the time of day.
- **`gbufferProjection`** does not include view bobbing.
- **Uniform block members** are prefixed `afterglow_u_`, with a `#define` for
  each uniform a program declares, so they cannot clash with a pack's own
  names.
- **Unsupported samplers** (for example `shadowtex0`) read as black, with a
  warning in the log.

## Approach

Afterglow builds its own pipelines, render targets and passes on the blaze3d
API. It does not issue raw Vulkan or OpenGL calls.

Rejected alternatives:

- **Translating packs into vanilla's `PostChain` config.** Less code, but it
  cannot express buffer flipping or per-pass draw buffers, so nothing carries
  over to later slices.
- **Raw Vulkan through LWJGL.** Vulkan only, and it competes with the game for
  the device and frame.

## Scope

In scope:

- Packs in `shaderpacks/`, as a folder or a zip, with programs under
  `shaders/`.
- The programs `composite`, `composite1` to `composite99`, and `final`, each as
  a `.vsh` and `.fsh` pair. A missing `.vsh` uses a built-in full-screen vertex
  shader.
- `#include` resolution, relative and pack-absolute.
- `DRAWBUFFERS` and `RENDERTARGETS` directives, and `colortexNFormat`
  constants.
- Buffer flipping across `colortex0` to `colortex7`.
- The uniform set listed under "Uniform provider".
- The Vulkan and OpenGL backends on 26.3.

Out of scope:

- Gbuffer, shadow, `deferred`, `prepare` and `begin` programs.
- Compute, geometry and tessellation shaders.
- Pack options (`shaders.properties`, the options menu, profiles). `#define`
  values in the pack source are used as written.
- Custom textures, `noisetex`, per-dimension program folders.
- Mipmap generation directives and `colortexNClear` constants.
- A settings screen, Sodium integration, NeoForge.

Packs that depend on out-of-scope features will load if their composite and
final programs compile, but will not look as their authors intended.

## Components

Each component has one job and can be tested without the others. Components 1
to 4 are plain Java with no game dependency.

### 1. Pack loader

Opens a pack folder or zip and returns a `ShaderPack`: the list of programs
found, each with its vertex and fragment source after `#include` resolution.
Include resolution records, for each output line, the file and line it came
from, so errors can point at the pack's own files. Include cycles are an error.

### 2. Directive parser

Takes a program's fragment source and returns a `PassDirectives`: the ordered
list of colour buffers the pass writes, and any buffer formats declared. The
default when no directive is present is to write `colortex0`. Formats declared
in any program apply to the whole pack. Unknown format names are an error.

### 3. GLSL rewriter

Takes legacy GLSL for one stage and returns GLSL the game's compiler accepts,
plus a `ProgramInterface`: the samplers the program uses and the uniforms it
reads.

Rewrites:

- Set the version to the one vanilla's shaders use.
- Move every non-sampler `uniform` into one uniform block named
  `AfterglowUniforms`. The block has a fixed layout shared by all programs, so
  one buffer serves the whole pack.
- `gl_FragData[n]` and `gl_FragColor` become declared outputs, numbered by
  position in the pass's draw-buffer list.
- `varying` and `attribute` become `in` and `out`.
- `texture2D`, `texture2DLod`, `shadow2D` and related functions become their
  modern names.
- In vertex shaders, `gl_Vertex`, `gl_MultiTexCoord0`, `ftransform()`,
  `gl_ModelViewProjectionMatrix` and `gl_TextureMatrix[0]` are replaced with
  the full-screen triangle's position and texture coordinate.
- Explicit locations and bindings are added if open question 3 shows they are
  needed.

A uniform the provider does not know is kept as a zero-valued constant, and
its name is reported so the mod can warn.

### 4. Uniform provider

Defines the layout of `AfterglowUniforms` (std140) and writes it into a byte
buffer each frame from a `FrameState` value.

Uniforms in this slice: `viewWidth`, `viewHeight`, `aspectRatio`, `near`,
`far`, `frameCounter`, `frameTime`, `frameTimeCounter`, `worldTime`,
`worldDay`, `rainStrength`, `wetness`, `isEyeInWater`, `eyeAltitude`,
`cameraPosition`, `previousCameraPosition`, `sunPosition`, `moonPosition`,
`shadowLightPosition`, `upPosition`, `sunAngle`, `gbufferModelView`,
`gbufferModelViewInverse`, `gbufferPreviousModelView`, `gbufferProjection`,
`gbufferProjectionInverse`, `gbufferPreviousProjection`, `fogColor`,
`skyColor`.

`FrameState` is a plain record. A small adapter in the game-facing code fills
it from the client each frame, so the provider itself is testable without the
game.

### 5. Pass runner

Owns the GPU objects for the active pack and runs its passes.

- Creates `colortex0` to `colortex7` at the main target's size, each as a front
  and back texture, in the declared format or `RGBA8_UNORM` by default.
  Recreates them when the window resizes.
- Builds one `RenderPipeline` per program, with a `BindGroupLayout` listing the
  program's samplers and the uniform block, and one colour target state per
  draw buffer. Precompiles it with a `ShaderSource` that returns the rewritten
  GLSL.
- Each frame: copies vanilla's colour into `colortex0`, uploads the uniform
  buffer, then for each program in order opens a render pass on the back
  textures of its draw buffers, binds the front textures of every buffer it
  samples, draws a full-screen triangle, and flips the buffers it wrote.
- `final` writes to the game's main colour target. If the pack has no `final`,
  `colortex0` is copied there.

Sampler names bound: `colortex0` to `colortex7`, their legacy aliases
(`gcolor`, `gdepth`, `gnormal`, `composite`, `gaux1` to `gaux4`), and
`depthtex0`, `depthtex1`, `depthtex2`, which all read vanilla's depth texture.

### 6. Frame hook

A single mixin, at the point settled by open question 1, that calls the pass
runner when a pack is active. This is the only place Afterglow changes vanilla
behaviour, so a version port mostly means re-checking this one mixin.

### 7. Control

- `config/afterglow.json` holds the active pack's name and an enabled flag.
- One keybind reloads the active pack from disk. Another toggles the mod on
  and off.
- Packs also reload when the game reloads resources.

## Data flow

Load, on startup, resource reload or the reload key:

`config` → pack loader → for each program: directive parser and GLSL rewriter →
pass runner builds targets and pipelines → pack is active, or an error is
reported and no pack is active.

Per frame, when a pack is active:

world rendered by vanilla → frame hook → adapter fills `FrameState` → uniform
provider writes the block → pass runner runs `composite…` then `final` → HUD
drawn by vanilla.

## Error handling

- Any failure while loading or compiling a pack leaves no pack active. The game
  renders as vanilla.
- The error is logged with the pack file and line, mapped back through include
  resolution, and a one-line chat message tells the player the pack failed and
  to check the log.
- An unknown uniform is a warning, logged once per load with every name.
- A failure while running passes in a frame deactivates the pack and is
  reported the same way. It must not repeat every frame.
- GPU objects from a failed or replaced pack are closed.

## Testing

Automated, without the game:

- Pack loader: folder and zip packs, nested includes, include cycles, missing
  files, line mapping.
- Directive parser: both directive styles, the default, format constants, bad
  input.
- GLSL rewriter: golden-file tests, one per rewrite rule and a few whole
  programs.
- Uniform provider: block offsets against hand-computed std140 values.
- SPIR-V check: rewritten output of the test pack and the golden programs is
  compiled with shaderc in the test run, so GLSL that vanilla's compiler would
  reject fails in CI and not in game.

In game, by hand, on 26.3 with Vulkan and then with OpenGL:

- A bundled test pack with three programs: a depth visualisation, a two-pass
  blur that reads its own previous output (exercising buffer flipping), and a
  greyscale `final`.
- A deliberately broken pack, to confirm the fallback and the error message.
- Reload and toggle keys, and a window resize.

## Done means

- The test pack renders correctly on Vulkan in 26.3.
- The same pack renders the same on OpenGL.
- The broken pack falls back to vanilla with a readable error and no crash.
- All automated tests pass.

## Project layout

A single Gradle project in this repository. Game-independent code (components
1 to 4) lives in its own source set or module so its tests run without
launching the game. Git is initialised here and the spec is the first commit.
