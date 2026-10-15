# Afterglow S1: the built-in pack ("Afterglow Default")

Date: 2026-10-15
Status: design approved in conversation; this document awaits the user's review
Builds on: slice 28 (custom images, compute programs, colored lighting) once it is merged to `main`

## Purpose

Afterglow gets a shader of its own, shipped inside the mod. The user wants one shader that covers two goals:

- **A:** a clean, modern default that runs well on weak hardware (integrated GPUs, laptops, Steam Deck);
- **B:** a flagship look that stands next to Complementary and BSL while costing less;

with presets for the whole range, custom presets, and support for servers and map makers driving its look.

Decisions taken in conversation:

- **Vulkan only.** No OpenGL path. Machines without usable Vulkan fall back to vanilla.
- **Approach: pack format for the content, native engine for the hot paths.** The shader is written as an
  OptiFine/Iris-style pack and runs through Afterglow's existing pipeline. Passes that prove expensive become
  built-in Vulkan passes a pack can ask for by name (S2). There is one renderer, and presets and server control
  stay "option values".
- **Server consent model: allowed by default, within player limits.** Servers may change *mood* settings live
  without asking; players can cap them (brightness floor, fog cap) or turn server control off globally or per
  server. *Performance* settings belong to the player alone. Servers never send shader code.

Assumptions (stated to the user, not contradicted): "ultra performance" means each preset is clearly faster than
a third-party pack of similar look on the same machine, not a fixed frame rate; the pack works with no download;
it runs alongside Sodium as third-party packs do.

## The whole project and where S1 sits

Each sub-project gets its own spec, plan and slices.

| | Sub-project | Content |
|---|---|---|
| **S1** | Built-in pack v1 | This document. Base look, five presets, mood/performance options, live options, per-pass timings. |
| S2 | Native passes | Built-in Vulkan passes requested by name in `shaders.properties`, chosen by S1's measurements. Likely order: cascaded shadow maps, TAA with upscaling (render at 50-75%), the slice 28 light volume, compute bloom and exposure. Each is a slice with a before/after frame-time comparison. |
| S3 | Features up to BSL level | Volumetric light and fog, clouds, waves and caustics, SSAO/GTAO, reflections, PBR materials, colored lighting on. Each feature gets quality levels in the presets. |
| S4 | Presets and customization | Named custom presets, copy and share as a string or file, import, a preset editor with live preview, a cost estimate per option from S1's measurements. |
| S5 | Server control | A Fabric payload channel for `mood` options only, smooth blending between moods, player limits, per-server off switch, an optional server-side helper and documentation. |

Order: S1 first (nothing can be measured or customized before the look exists), S2 before S3 (expensive features
are built on fast foundations rather than rewritten), S4 and S5 alongside S3 once S1's option names are stable.

Out of scope for the whole project: an OpenGL path, servers sending shader code, a node-based shader editor, ray
tracing.

## S1 design

### 1. Packaging, selection and loading

- The pack's sources live in `src/main/resources/assets/afterglow/builtin/afterglow-default/` in normal pack
  layout (`shaders/`, `shaders.properties`, `lang/`). A copy is reachable from core tests (as a test pack) so
  `PackSurvey` and unit tests load it without the game.
- `PackFiles` gains one new source kind: a pack read from the mod's resources. Everything after reading is the
  existing path: rewriting, validation, option screens, profiles, loading on all cores. Bugs found in the built-in
  pack are therefore bugs in the path third-party packs use.
- Selection: the first card on the shader pack screen, marked "Built-in", not deletable. It is the default on new
  installs; existing users keep their chosen pack. When a chosen pack fails to load on Vulkan, Afterglow falls back
  to the built-in pack, with the reason shown as today. When the built-in pack itself fails, it falls back to
  vanilla; it is the last resort, so there is no loop.
- The pack has its own version in `shaders.properties`. Saved option values use the existing settings file with a
  version key, so later versions can migrate renamed options rather than reset them.
- S1 uses only features Afterglow already supports (including slice 28's images and compute). It checks the
  existing `IRIS_FEATURE_*` defines so S2's native passes can later be switched on behind a define.

### 2. Render pipeline and G-buffer

Three targets, chosen for low bandwidth:

- `colortex0` `RGBA16F`: albedo before lighting, then the lit HDR scene, reused in place.
- `colortex1` `RGBA8`: octahedral normal (16 bits), lightmap block and sky (8 bits each).
- `colortex2` `RGBA8`: material ID, emission, smoothness, subsurface amount (room for S3's PBR without a fourth
  target).
- No position buffer; positions are rebuilt from depth.

| Pass | Programs | Work |
|---|---|---|
| Shadow | `shadow` | One map; size and distance from the preset (512-4096); BSL-style distortion so S2's cascades can replace it. |
| Geometry | `gbuffers_terrain`, `_cutout`, `_entities`, `_block`, `_hand`, `_basic`, `_textured`, `_particles`, `_weather`, `_skybasic`, `_skytextured`, `_clouds` | Writes the three targets with minimal arithmetic. Vanilla clouds until S3. |
| Deferred | `deferred` | Sun/moon light, soft shadows (PCF, 1-16 taps by preset), sky light, warm block light, lightmap AO, fog. |
| Translucent | `gbuffers_water`, `gbuffers_hand_water`, translucent entities | Forward lighting through the same `lib/lighting.glsl` as `deferred`. Water: normal waves, screen-space reflection with sky fallback, refraction from `colortex0`. |
| Composite | `composite` | Underwater fog, blindness and darkness. (Volumetrics are S3.) |
| Post | `composite1` (bloom down), `composite2` (bloom up), `final` | Bloom over 4-6 mip levels using existing mipmap support; `final`: auto-exposure from the 1x1 mip, ACES-fit tonemap, grading (lift, gamma, gain, saturation), vignette, dither. |

Every expensive feature is one `#define` level; turning a feature off removes it at compile time, never through a
runtime branch.

### 3. Presets and options

Five presets as pack profiles:

| | Potato | Low | Medium | High | Ultra |
|---|---|---|---|---|---|
| Shadows | off | 1024, 1 tap | 2048, 4 taps | 2048, 8 taps soft | 4096, 16 taps soft |
| Water reflections | sky only | sky only | SSR half resolution | SSR full | SSR full + refraction |
| Bloom | off | 4 levels | 5 levels | 6 levels | 6 levels |
| Auto-exposure | off | on | on | on | on |
| Waving plants / water | off | water | both | both | both |
| Target | about vanilla cost | integrated GPU at 60 fps | mid-range GPU | | high-end GPU |

Each option has a kind, declared in `shaders.properties` on a comment line so other loaders ignore it:

```
# afterglow.kind.FOG_DENSITY = mood
```

- **performance** (the default): anything with a cost — shadow size and taps, SSR, bloom levels, waving. Changed
  only by presets and the player. Compile-time defines.
- **mood**: costs nothing at runtime — fog density and color, sun and moonlight tint and strength, sky tint,
  exposure bias, grading values, vignette, saturation, water tint. Delivered as uniforms (see 4), so changing one
  never recompiles. This is the set S5 opens to servers.

Custom presets in S1 are only the existing behaviour: changed values are kept and shown as "Custom". Named and
shared presets are S4.

The options screen has two top-level pages, "Quality" (performance options) and "Look" (mood options), with the
preset buttons at the top. All text comes from the pack's `lang/` files.

### 4. New engine work in S1

- **Live options.** An option marked `mood` is fed into the custom uniform pool from slice 11 and updated every
  frame instead of being a define. Changing it on the Look page applies at once, without Apply. Reading the
  `afterglow.kind` lines is part of this. Available to any pack that declares the lines.
- **Per-pass GPU timestamps.** A timestamp label per program, reported alongside `-Dafterglow.frameTimes`, so S1
  produces a cost per pass and not only a frame time.

### 5. Errors

- Built-in pack fails to compile on a driver: log it, fall back to vanilla, show the reason.
- A saved option value that is unknown or out of range: reset to the default, log one line.
- A preset whose defines do not compile together: a test failure, never seen by players (see 6).

### 6. Testing

- **Core, no game:** every preset loads through `PackSurvey` with zero findings, and so does every value of every
  performance option on its own (gating). Unit tests for reading `afterglow.kind` lines and for live option
  uniforms.
- **In game:** `shot.sh` scenes at noon, dusk, midnight with torches, underwater and in rain, for every preset;
  compared by eye with BSL (and Iris where useful) from the same spot.
- **Performance:** frame time and per-pass times per preset in one fixed scene, back to back against vanilla and
  against Complementary and BSL at roughly matching profiles, recorded in a report under `.superpowers/sdd/`.

### 7. Done when

1. The built-in pack is present and the default for new installs, loads in under 1 s, and looks clean and modern
   in the five scenes.
2. Potato is within about 10% of vanilla's frame time.
3. High costs less than BSL at its default profile in the same scene and looks comparable for the features S1 has
   (volumetrics, clouds and colored light wait for S3).
4. Changing a mood option applies with no recompile and no hitch.
5. Third-party packs behave as before and every existing test passes.
