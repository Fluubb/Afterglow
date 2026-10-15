# Afterglow slice 29: storage buffers, custom textures, and Complementary's world-space reflections

Date: 2026-10-15
Status: design approved in conversation; this document awaits the user's review
Builds on: `main` at `7458703` (slice 28: a pack's own images and compute programs)

## Purpose

Slice 28 left part B: with Complementary Reimagined r5.9.3 at its Ultra or Complementary profile (or with
`WORLD_SPACE_REFLECTIONS=1` set by hand), the pack declares storage buffers, Afterglow refuses them, the pack is
loaded again without its own images, and it then shows its own "Colored Lighting is not supported on OptiFine"
error on screen (the user's screenshot of 2026-10-15). Slice 29 provides what world-space reflections need:
storage buffers (`bufferObject.N`), custom textures (`customTexture.NAME`) and the `atlasSize` uniform. It is judged
by Complementary at Ultra loading with colored lighting and world-space reflections on Vulkan, with no error on
screen, and with everything that works today unchanged on Vulkan and OpenGL.

## Evidence

From reading the pack:

- `shaders.properties`, under `COLORED_LIGHTING > 0` and `WORLD_SPACE_REFLECTIONS > 0`: `image.wsr_img`
  (r16ui 3D, sized with the macro `COLORED_LIGHTING`), `image.wsr_lod_img` (r8ui 3D), `bufferObject.0` of 50855936
  (128), 114229248 (192), 202899456 (256), 456130560 (384) or 810549248 bytes (512 and up), and with
  `WORLD_SPACE_PLAYER_REF == 1` (default -1) `bufferObject.3 = 5376` and `image.playerAtlas_img` (rgba8 2D 64x64).
  `customTexture.textureAtlas = minecraft:textures/atlas/blocks.png`, and with `CLOUD_SHADOWS`
  `customTexture.cloudWaterTex = lib/textures/cloud-water.png`.
- `lib/voxelization/SSBOs/blockDataBuffer.glsl`: `layout(std430, binding = 0) SSBO_QUALIFIER buffer blockDataBuffer
  { uvec4 data[]; } blockDataSSBO;` with `#extension GL_ARB_shader_storage_buffer_object : enable`.
  `playerVerticesBuffer.glsl` is the same form at binding 3. `SSBO_QUALIFIER` is empty in the shadow vertex stage
  (it writes) and `readonly` elsewhere; `final.glsl`'s `clearSSBOs` writes the player buffer from a fragment stage.
- `reflectionVoxelData.glsl` adds `GL_ARB_gpu_shader5` and `GL_ARB_shading_language_packing`. The data is read in
  `lib/materials/materialMethods/reflections.glsl` and `worldSpaceRef.glsl` (gbuffer and composite programs); the
  atlas is read there with `textureSize(textureAtlas, 0)` and `texture2DLod(textureAtlas, ...)`.
- `uniforms.glsl` declares `uniform sampler2D textureAtlas;`, `playerAtlas_sampler` and `cloudWaterTex` under the
  same conditions. `atlasSize` is among the uniforms Afterglow does not provide (log of 2026-10-15).

From Afterglow after slice 28:

- `GlslRewriter.refuseStorageBuffers` refuses any global `buffer NAME {` block by name; that refusal is what sends
  Ultra down the failure route.
- `PackImages` owns set 1 (images at `2i`, samplers at `2i + 1`); the three pipeline mixins add and bind it for any
  pipeline whose shaders declare set 1; `ComputePrograms` binds it as set 1 too.
- `PackTextures.parse` warns "customTexture.NAME is not supported yet" and keeps nothing.
- `PassRunner.bindSamplers` / `bindGbufferSamplers` / `computeTexture` resolve sampler names through
  `SamplerNames.resolve`; any name it does not know reads as black, with a warning at load.

## Scope

In scope:

1. **Storage buffers.** `bufferObject.N = SIZE` (N 0 to 15, SIZE in bytes, a positive whole number or a macro) is
   read with the images (`ImageDirectives`, renamed in spirit to "a pack's own resources": the record keeps its
   name and gains a list of buffers). Each becomes a buffer in set 1 at binding `2 * imageCount + N`, made through the
   game's VMA allocator as a storage buffer, zeroed once when made, kept between frames, and released with the pack.
   `bufferObject.N = SIZE true SCALEX SCALEY` (screen-relative buffers) is reported and the pack fails over to the
   failure route, like other unsupported resources.
2. **Buffer declarations.** A global `layout(std430, binding = N) [qualifiers] buffer NAME { ... } [instance];`
   whose N is a declared `bufferObject.N` is rewritten to `layout(std430, set = 1, binding = B)` with B as above; one
   whose N has no `bufferObject.N` is refused by name (as now). `#extension GL_ARB_shader_storage_buffer_object`
   lines are dropped like the image load/store extension. Other extensions the pack enables
   (`GL_ARB_gpu_shader5`, `GL_ARB_shading_language_packing`) stay; validation shows whether glslang accepts them.
3. **Set 1** in `PackImages` gains a `VK_DESCRIPTOR_TYPE_STORAGE_BUFFER` binding per buffer (vertex, fragment and
   compute stages); the descriptor pool and writes include them. Nothing changes in the mixins: they already carry
   all of set 1.
4. **Limits.** The size check counts buffers with images against the same budget (three quarters of the largest
   device-local heap), and refuses a buffer larger than the device's `maxStorageBufferRange`, naming it and its size.
5. **Custom textures.** `customTexture.NAME = VALUE`:
   - a path inside the pack (as `texture.noise` is read): a PNG, uploaded like the noise texture;
   - `namespace:path`: a texture the game has loaded under that location; `minecraft:textures/atlas/blocks.png` is the
     block atlas as it is when the program runs;
   - anything else (raw textures, parameters, missing files): a warning, and the name reads as black.
   A custom texture is bound under its name in every program that samples it (gbuffer, deferred, composite, shadow
   and compute), on Vulkan and on OpenGL, with linear filtering and clamping for a pack file and nearest filtering
   for the block atlas. A name that is both a custom texture and a known sampler (`colortex0`...) is the custom
   texture, as in Iris.
6. **`atlasSize`**: the block atlas's width and height (`ivec2`), in the uniform block.
7. **Features.** `IRIS_FEATURE_SSBO` is defined wherever `IRIS_FEATURE_CUSTOM_IMAGES` is (`IrisFeatures.macros`).
   `CUSTOM_IMAGES` and `SSBO` count as present for a pack's required list only where their macros are defined.
8. **Failure route** unchanged: a buffer that cannot be made, or a program using one that fails, loads the pack
   again without its images, buffers and the Iris macros, and chat says why.
9. README: storage buffers and custom textures, what world-space reflections cost (the buffer sizes above plus
   the images), and that the Ultra and Complementary profiles now load.

Out of scope: screen-relative buffers; Iris's raw custom textures (`customTexture.NAME = path TEXTURE_2D ...`) and
3D custom textures; Complementary's player reflections (`WORLD_SPACE_PLAYER_REF`, off by default: they need
`bufferObject.3` and `playerAtlas_img`, which items 1 and the images already cover, plus `clearSSBOs` in `final`,
which needs fragment stores, already enabled: expected to work but not a goal); storage buffers on OpenGL.

## Design

### Core

- `ImageDirectives`: parses `bufferObject.N` into `Buffer(int index, long size)`; `bindings()` adds, per buffer, a
  `Binding` for the name `bufferObject.N` at `2 * images.size() + N` (the rewriter looks it up by the declared N);
  `tooLarge` takes the buffers into the total and a `maxStorageBufferRange`. `storageBuffers()` (slice 28's flag)
  becomes "declares buffers".
- `GlslRewriter`: `refuseStorageBuffers` becomes `placeStorageBuffers`, rewriting the layout of a block whose
  binding has a buffer and refusing the rest.
- `PackTextures`: parses `customTexture.NAME` into `Map<String, CustomTexture>` (`CustomTexture(String name,
  Texture png, String gameLocation)`, exactly one of the two set).
- `PackCompiler` / `SamplerNames`: a sampler whose name is a custom texture is not warned about as unknown.
- `UniformLayout`: `atlasSize` (`IVEC2`) appended before the custom-uniform pool, from `FrameState`, filled from
  `FrameInputs` (the mod reads the atlas's size each frame; it changes only when resource packs reload).
- `IrisFeatures.macros(true)` adds `IRIS_FEATURE_SSBO`.

### Mod

- `PackImages`: makes, zeroes (`vkCmdFillBuffer`) and releases the buffers; set-1 layout, pool and writes include
  them; the buffers are made once and kept across resizes (only the descriptor writes are redone).
- `PassRunner`: uploads custom PNG textures with the pack's other textures; resolves a custom texture's view in
  `bindSamplers`, `bindGbufferSamplers` and `computeTexture` before `SamplerNames`; for a game location, the view of
  `Minecraft.getInstance().getTextureManager().getTexture(location)` at bind time.
- `ShadowPass` and the shadow variants: the shadow program's samplers are bound through the same path, so a custom
  texture read in the shadow program works.

## Testing

- Core unit tests: `bufferObject.N` (sizes, macro sizes, relative form refused, bad lines), bindings after the
  images, `tooLarge` with buffers and with `maxStorageBufferRange`; the rewriter places a declared buffer in set 1
  (shadow vertex writing, fragment `readonly`, compute) and refuses an undeclared one; validated with shaderc;
  `customTexture` parsing (pack file, game location, raw form warned); `atlasSize` in the block; `IrisFeatures`.
- `RealPackCompile` on Complementary with `COLORED_LIGHTING=256,WORLD_SPACE_REFLECTIONS=1` and with the Ultra
  profile's settings must pass.
- Test pack `afterglow-voxel-test` gains `bufferObject.0`: its shadow program adds one per terrain face to a counter
  (`atomicAdd`) and `final` shows the count as a bar, and a small square sampled from `textureAtlas`
  (`customTexture.textureAtlas = minecraft:textures/atlas/blocks.png`) in a corner. Seen on Vulkan; on OpenGL the
  pack loads without them as before.
- In the game: Complementary at Ultra by the lake and at the user's light scene — no error on screen, reflections of
  blocks on water and smooth surfaces, compared with High; with Sodium; OpenGL unchanged (the pack as in slice 28
  there); 512 (773 MiB buffer) once to see the memory check; frame time at Ultra against High, back to back.
