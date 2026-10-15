# Afterglow slice 28: custom images, compute programs and Complementary's colored lighting

Date: 2026-10-15
Status: design approved in conversation; this document awaits the user's review
Builds on: `main` at `440fafc` (slices 1 to 27)

## Purpose

Complementary Reimagined r5.9.3's "advanced colored lighting" (`COLORED_LIGHTING`) never turns on under
Afterglow, and with it go world-space reflections and everything the Very High, Ultra and Complementary profiles
add over High. The user asked for these features. They split into two slices:

- **A (this slice):** the pack's own images (`image.NAME`), writes to them from the shadow program, and compute
  programs (`shadowcomp`). This is all colored lighting needs.
- **B (a later slice):** storage buffers (`bufferObject.N`), `customTexture.NAME` and the player atlas, which
  world-space reflections need on top of A.

The user chose to build these on the game's Vulkan device directly, below the game's backend-neutral API, and
Vulkan only for now. Slice 28 is judged by Complementary at its Very High profile (and at any `COLORED_LIGHTING`
size set by hand) showing coloured block light on Vulkan, matching Iris on OpenGL from the same spot, with
everything that works today unchanged on Vulkan and OpenGL.

## Evidence

From reading the pack (`shaders/lib/common.glsl`, `shaders.properties`, `program/shadow.glsl`,
`program/shadowcomp.glsl`, `lib/voxelization/*`):

- `COLORED_LIGHTING_INTERNAL` is `COLORED_LIGHTING` only when `IRIS_FEATURE_CUSTOM_IMAGES` is defined, the
  shadow quality is above -1 and the system is not macOS; otherwise it is 0, and `WORLD_SPACE_REFLECTIONS_INTERNAL`
  is -1. Afterglow defines no `IRIS_FEATURE_*`, so the feature is always off.
- `shaders.properties` asks `iris.features.optional = CUSTOM_IMAGES SSBO BLOCK_EMISSION_ATTRIBUTE FADE_VARIABLE
  ENTITY_TRANSLUCENT`.
- With `COLORED_LIGHTING > 0` it declares three 3D images, for example at 192:
  `image.voxel_img = voxel_sampler red_integer r16ui unsigned_int true false 192 96 192` and
  `image.floodfill_img` / `image.floodfill_img_copy` as `rgba rgba16f half_float false false 192 96 192`.
  Sizes go from 128x64x128 to 1024x256x1024. With `RAIN_PUDDLES > 0` it adds a 2D `puddle_img` (r8ui, 128x128).
  It also sets `shadow.culling = reversed` and `voxelizeLightBlocks = false`.
- `shadow.vsh` declares `writeonly uniform uimage3D voxel_img;` (no format qualifier) and the attribute
  `at_midBlock`. On every fourth vertex (`gl_VertexID % 4 == 0`) it computes the block's voxel from
  `gl_Vertex.xyz + at_midBlock.xyz / 64.0`, checks that `renderStage` is one of the four terrain stages and that
  the material is a solid or light-emitting block, and calls `imageStore(voxel_img, ...)`.
- `shadowcomp.csh` (`#version 430 compatibility`, `local_size 8x8x8`, `const ivec3 workGroups` matching the
  volume) reads `voxel_sampler` and the flood-fill image written last frame through `floodfill_sampler` or
  `floodfill_sampler_copy`, and `imageStore`s the spread light into the other one, alternating by `framemod2`.
  It reads `cameraPosition`, `previousCameraPosition`, `gbufferProjectionInverse` and `gbufferModelViewInverse`.
- `gbuffers_terrain`, `gbuffers_block`, `gbuffers_water`, `composite1` and others sample `voxel_sampler`
  (`usampler3D`) and the flood-fill samplers (`sampler3D`).
- World-space reflections (`WORLD_SPACE_REFLECTIONS > 0`, on in the Ultra and Complementary profiles) use
  `layout(std430, binding = 0) buffer` blocks and `customTexture.textureAtlas` without checking
  `IRIS_FEATURE_SSBO`, so a pack with them on cannot compile until slice B.

From reading the game (26.3, `com.mojang.renderpearl`, decompiled):

- The API has no compute shaders (`ShaderType` is `VERTEX` and `FRAGMENT`), no storage images or buffers
  (`UniformType` is `COMBINED_IMAGE_SAMPLER`, `UNIFORM_BUFFER`, `TEXEL_BUFFER`) and no 3D textures:
  `PipelineBuilder` throws "3D textures not supported", and "Unable to find shader defined uniform" for any
  descriptor its pipeline does not name. It rewrites every descriptor to set 0.
- `VulkanRenderPipeline.compile` makes one descriptor set layout (push descriptors, flag 1) with the stages
  vertex and fragment, and a pipeline layout with that one set. `VulkanRenderPass.pushDescriptors` pushes set 0.
- `VulkanDevice` exposes `vkDevice()`, `vma()` and its queues publicly. `VulkanCommandEncoder` keeps the
  frame's command buffer in a private `currentCommandBuffer` (`commandBuffer()` begins one if needed and refuses
  inside a render pass).
- `VulkanCommandEncoder.submitRenderPass` ends every render pass with a global barrier (all commands to all
  commands, memory read and write), so writes made in one pass are visible to everything after it.
- Device features are chosen from `VulkanFeatureSets` (`requiredFeatureSets`, `optionalFeatureSets`), whose
  `FeatureSet`s list `VulkanFeature`s of the 1.0, 1.1 and 1.2 feature structs.
- The game ships LWJGL's shaderc bindings (`GlslCompiler` uses them, target Vulkan 1.2).

From Afterglow:

- Every pack program, including the shadow program that draws the game's and Sodium's terrain, is a game
  `RenderPipeline` compiled by the game's builder.
- `ShadowPass.collectCasters` already gives the shadow pass every section within the shadow distance at every
  height, with no frustum culling; Sodium's shadow lists are built the same way.
- `previousCameraPosition`, `renderStage` (as a compiled constant per pipeline), the `MC_RENDER_STAGE_*`
  macros, custom uniforms like `framemod2`, and `mc_midTexCoord` computed in the vertex shader from the quad's
  corners all exist. `at_midBlock` does not.

## Scope

In scope:

1. **`iris.features.required` and `iris.features.optional`** are read from `shaders.properties` (after
   conditional evaluation). `IRIS_FEATURE_<NAME>` is defined for each feature Afterglow supports, and a pack
   whose `required` list names an unsupported feature fails to load with a chat message naming it. In this
   slice the only feature supported is `CUSTOM_IMAGES`, and only on Vulkan with the device features in item 6.
   Whether a feature is supported is also offered as a macro to `shaders.properties` itself, as Iris does.
2. **Custom images.** `image.<name> = <sampler> <format> <internalFormat> <pixelType> <clear> <relative> ...`
   is read in Iris's form: non-relative with two sizes (2D) or three (3D), relative with two scale factors of
   the screen (2D). `<sampler>` may be `none`. Every internal format Iris accepts for images is mapped to a
   Vulkan format; an unknown one fails the pack. 1D images are not supported (reported, pack fails over to
   item 9).
3. **`PackImages`** (mod, Vulkan only) makes the images through the game's VMA allocator, as storage and sampled
   images (plus transfer destination for clearing), and keeps them in `VK_IMAGE_LAYOUT_GENERAL`. It owns one
   descriptor set layout and one descriptor set holding, for each image, a storage-image binding and, unless the
   sampler is `none`, a combined-image-sampler binding with nearest filtering for integer formats and linear for
   the others, clamped to edge. Images with `clear = true` are cleared to zero once per frame before the shadow
   pass; the others are cleared once when made. Relative images are remade on resize. Everything is released when
   the pack unloads.
4. **Source rewriting.** In every program, a declaration of a pack image (`[qualifiers] uniform
   [u|i]image2D|3D <name>;`) becomes `layout(set = 1, binding = n, <format>) [qualifiers] uniform ...`, with the
   format from `shaders.properties`; a declaration of an image's sampler becomes `layout(set = 1, binding = m)
   uniform ...`. These are left out of Afterglow's sampler budget and uniform block. `#extension
   GL_ARB_shader_image_load_store` lines are dropped (core in the target version).
5. **Pipelines that use set 1.** Three mixins on the game's Vulkan backend:
   - `PipelineBuilder.generateBackendCreateInfo` passes over descriptors in set 1 instead of failing on them, and
     leaves their bindings alone; the pipeline is marked as using pack images.
   - `VulkanRenderPipeline.compile` appends `PackImages`' layout as set 1 of a marked pipeline's layout.
   - `VulkanRenderPass.setPipeline` binds `PackImages`' set at index 1 after a marked pipeline is set.
   Nothing changes for pipelines without set-1 descriptors (the game's own, and every pack program that does not
   touch an image).
6. **Device features.** An optional feature set added through `VulkanFeatureSets.optionalFeatureSets` asks
   for `vertexPipelineStoresAndAtomics`, `fragmentStoresAndAtomics` and `shaderStorageImageExtendedFormats`.
   Custom images are supported only when the device has all three.
7. **Compute programs.** `shadowcomp` and `shadowcomp1` to `shadowcomp99` are loaded from `.csh` files in the
   dimension folder (and the base folder), obey `program.X.enabled`, and run in name order right after the
   shadow pass and before the main pass, once per frame, only while the shadow pass runs.
   - `GlslRewriter` has a compute mode: loose uniforms go into Afterglow's uniform block as for other programs
     (set 0, binding 0), pack images and their samplers go in set 1, other 2D samplers follow the block in set 0
     (bindings 1, 2, ...; the noise texture, the shadow map and colour buffers as the last frame left them; amended
     during execution: Complementary's `shadowcomp` reads `noisetex`), and `layout(local_size_...) in`,
     `shared` and `barrier()` stay as written. `gl_Vertex`-style built-ins are not available in compute.
   - The dispatch size is `const ivec3 workGroups` if the source has it; otherwise `const vec2
     workGroupsRender` times the screen size divided by the local size, rounded up; otherwise
     `workGroupsRender = vec2(1.0, 1.0)`, as in Iris.
   - `ComputePrograms` (mod, Vulkan only) compiles each to SPIR-V with shaderc, builds its compute pipeline with
     LWJGL (set 0 a push-descriptor set for the uniform block, set 1 `PackImages`' layout)
     and records `vkCmdDispatch` into the game's current command buffer through an accessor on
     `VulkanCommandEncoder`, followed by the same global barrier the game uses.
8. **Shadow program inputs.**
   - `at_midBlock` (`vec3` or `vec4`) for terrain on the game's and Sodium's vertex layouts, computed in the
     vertex shader: from the quad's centre (the four corners the mod already reads), step 1/64 of a block inward
     along the face normal, take the centre of the block that point is in, and return `(centre - vertex) * 64`;
     `.w` is 0. Non-terrain draws get `vec4(0)`.
   - `renderStage` in the shadow pass is the terrain stage of the layer being drawn (solid, cutout, cutout mipped,
     translucent) for terrain, and the entity and block entity stages for those.
   - `shadow.culling` and `voxelizeLightBlocks` are accepted without effect (the shadow pass already culls by
     distance only; Iris's light-block voxelization is not asked for).
9. **Failure route.** If custom images cannot be provided for a pack that asked for them optionally (an image
   too large for `maxImageDimension3D`, a size beyond the device's memory heaps, an allocation the driver
   refuses, a compute program or a program using images that fails to compile), the pack is loaded again without
   `IRIS_FEATURE_CUSTOM_IMAGES`, and chat says why, naming the image and its size or the program. The reload
   happens once; if it fails too, the usual failure rules apply.
10. README: colored lighting and custom images on Vulkan, the memory each Complementary size takes, the Ultra
    and Complementary profiles waiting for slice B, OpenGL unchanged.

Out of scope (slice B or later): storage buffers, `customTexture.*`, the player atlas, world-space reflections;
compute programs other than `shadowcomp*` (`prepare`, `deferred`, `composite` `.csh`, `begin`, `setup`);
`imageAtomic*` beyond what compiles naturally; custom images and compute on OpenGL; image mipmaps.

## Design

### Core

- `ShaderPackLoader` / `PackSettings`: parse `iris.features.*` and `image.*` into an `ImageDirective` list
  (name, sampler name, Vulkan-neutral format enum, integer or float, clear, relative, sizes or scales).
- `IrisFeatures`: the supported set, given by the mod at load (`CUSTOM_IMAGES` or none), producing the macros
  for sources and for `shaders.properties`.
- `GlslRewriter`: image and image-sampler declarations to set 1 with formats; compute mode; `at_midBlock`
  added to the attributes the mod supplies (with the existing per-layout expressions).
- `PackCompiler`: loads `.csh` programs into a `ComputeProgram` list, and reads `workGroups` /
  `workGroupsRender` from the preprocessed source.

### Mod

- `PackImages`: images, views, samplers, the set-1 layout and set, per-frame clears, resize, close.
- `ComputePrograms`: shaderc compile, compute pipelines, dispatch and barrier.
- Mixins: `PipelineBuilderMixin`, `VulkanRenderPipelineMixin`, `VulkanRenderPassMixin`,
  `VulkanCommandEncoderAccessor`, `VulkanFeatureSetsMixin`. They target only Vulkan backend classes (and the
  builder's set-1 case, which no OpenGL pipeline has), so nothing of them changes OpenGL.
- `PassRunner` makes `PackImages` and `ComputePrograms` at load when the pack has images, clears images before
  the shadow pass, runs compute after it, and releases both on close.
- `PackManager`: the failure route of item 9.

### Data flow per frame (Vulkan, pack with images)

1. Clear `clear = true` images.
2. Shadow pass: terrain and entities through the pack's shadow program; the vertex stage writes `voxel_img`.
   The game's barrier ends the pass.
3. `shadowcomp*` dispatches, each followed by a barrier.
4. Main pass, deferred, composites, final: programs sample the images through set 1.

## Testing

- Core unit tests: `image.*` (2D, 3D, relative, `none` sampler, every format, malformed lines);
  `iris.features.*` (optional, required and unsupported, macros in `shaders.properties`); rewriter output
  (set-1 declarations with formats in vertex, fragment and compute; compute mode; `at_midBlock` on both
  layouts); `workGroups` / `workGroupsRender` / default; `.csh` loading and `program.X.enabled`. Generated
  sources are validated with shaderc, a compute one included.
- Test pack `testpacks/afterglow-voxel-test`: the shadow program stores each terrain block's ID in a 3D image,
  a `shadowcomp` copies it to a second image, and `final` draws a horizontal slice of the second image on
  screen. Seen on Vulkan; on OpenGL it must load and run without the feature (its fallback path draws a plain
  colour).
- In the game, Complementary at Very High at midnight beside a glowstone, a soul torch, a sea lantern and a
  redstone lamp placed by `screenshotCommand` (removed by `screenshotCleanup`), compared with Iris on OpenGL
  from the same spot (Iris from `run/mods-spike`). Also: with Sodium; Complementary at `COLORED_LIGHTING=128`
  and `256`; the Ultra profile (expect the chat message and colored lighting off); 512 and 1024 once each to see
  the memory check; BSL and the existing test packs unchanged; OpenGL unchanged. Frame time at 128 and 256
  against colored lighting off, taken back to back.
