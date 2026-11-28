# Afterglow

Run OptiFine/Iris-format shader packs on Minecraft Java Edition's **Vulkan** renderer. It also works when the game
runs on OpenGL, except for features that need Vulkan (a pack's own images and compute programs, used for
example by Complementary's colored lighting).

Afterglow comes with its own pack, **Afterglow Default**, and has been tested with **Complementary Reimagined** and
**BSL**.

## Requirements

- Minecraft 26.3 with Fabric Loader 0.19.5 or newer
- Java 25 or newer
- Vulkan selected in **Options > Video Settings > Graphics API** (26.3 still starts on OpenGL by default)
- For packs that use their own images and compute programs (e.g. Complementary's colored lighting): a Vulkan GPU
  with `vertexPipelineStoresAndAtomics`, `fragmentStoresAndAtomics` and `shaderStorageImageExtendedFormats`. Current
  desktop graphics cards have these; the log says at startup whether yours does.

## Getting started

1. Put the Afterglow jar in your `mods/` folder. Each push to `main` builds one: download it from the run's
   artifacts on the repository's Actions tab, or build it yourself (see below).
2. Put a shader pack (zip or folder) in `shaderpacks/` in the game directory — or drop it onto the shader pack
   screen.
3. Open the shader pack screen with **F8** (or **Shader Packs...** at the end of Video Settings), pick a pack and
   press **Apply** or **Done**.

| Key | Action |
| --- | --- |
| F8 | Open the shader pack screen (in a world, on the pause menu or title screen) |
| F9 | Reload the pack |
| F10 | Shader Toggle (shaders on/off) |
| F1 | Hide the pack screen to look at the world (Escape brings it back) |

Change the keys with `menuKey`, `reloadKey` and `toggleKey` in `config/afterglow.json` (SDL scancodes: 65 = F8,
66 = F9, 67 = F10).

## The shader pack screen

- The list on the left shows every pack; the selected one is previewed on the right. A dot marks the pack in use
  (red if it isn't running), and the **Shader Toggle** switch at the top right turns shaders on and off.
- Nothing changes until **Apply** (screen stays open) or **Done**/**Escape** (closes). **Cancel** discards changes.
  Double-click or Enter applies a pack.
- The selected pack's logo and name are at the top right. Below them, the **Load log** bar says in a few words how
  the pack in use loaded; click it to open its warnings and errors (it opens by itself when the pack fails to load;
  scroll it with the mouse wheel; the full details are in `logs/latest.log`).
- **+ Add packs...** opens the `shaderpacks/` folder.

### Pack settings

**Pack Settings...** opens the selected pack's options, laid out as the pack defines them: its screens, sliders,
profiles and descriptions (hover for half a second). Options that differ from the default are yellow; right-click
steps back or resets a slider. **All Options** lists everything with a search box, **Reset All** restores defaults,
and **Apply** reloads the pack with your changes. Unapplied changes are kept until you pick another pack or close
the game.

### Patches

Patches are your own saved sets of a pack's options. **Save Patch...** stores every option you've changed from the
default. Patches fold out under their pack in the list; applying one runs the pack with those options. Right-click
a patch (or its three dots) to rename, duplicate, update, copy or delete it. **Ctrl+C / Ctrl+V** copy and paste
patches as text so you can share them; **Ctrl+Z** undoes a delete.

Patches are stored in `config/afterglow/patches/<pack>/`.

## Afterglow Default

The built-in pack is chosen on a new install and takes over if your chosen pack fails to load (Vulkan only).

- **Quality** page: presets from Potato to Ultra, plus shadows, reflections, bloom, clouds, ambient occlusion,
  light shafts and render scale (with built-in temporal upscaling on the lower presets).
- **Look** page: colours, fog and light. These apply instantly while you drag a slider.
- **Colour Grading**: looks (Natural, Vivid, Warm Film, Cool, Faded, Moody, Black and White), tone curves (Soft,
  Filmic ACES, Neutral, Punchy AgX, True Colour), white balance, contrast, saturation, lift/gamma/gain, split toning.

It draws soft sun and moon shadows, coloured light from torches, lava and other light sources that flows through
stained glass, its own clouds, light shafts, ambient occlusion, reflective water with waves, foam, caustics and
rain ripples, a stylised underwater view, wet ground in rain, auto exposure, and its own look for the Nether and the
End.

Its weather changes from day to day: clear, fair, hazy, high cloud or grey days, each coming in from upwind over a
few hours. The **Weather** page (under **Atmosphere**) sets how much the days vary and how fast the changes come, or
locks one kind of day. The game's own rain always wins.

## Using other packs

- **Complementary Reimagined** works on Vulkan at its default settings, including colored lighting (Very High
  profile) and world-space reflections (Ultra profile). These use a lot of video memory at high settings. On OpenGL
  it only loads with shadows off (`"options": {"SHADOW_QUALITY": "-1"}`).
- **BSL** works on Vulkan. Its rain and clouds are drawn by the game.

Some effects are still drawn by the game rather than the pack: enchantment glint, beacon beams, lightning,
block outlines, glowing mob eyes, and the End's sky. Packs can't use normal or specular (PBR) maps yet. While a pack
is on, the game's "improved transparency" setting is bypassed (the setting itself is left alone).

## With other mods

- **Iris**: install both. On OpenGL Iris runs packs and Afterglow stays out of the way; on Vulkan Afterglow runs
  the pack you chose in Iris, with Iris's option files. Iris's shader page and key open Afterglow's screen on
  Vulkan, and choices made there are written back for Iris.
- **Sodium**: supported. The pack shades Sodium's terrain and its shadows on both graphics APIs. Sodium's terrain
  uses a little more video memory with Afterglow installed.
- **Lithium**: no interaction.

Tested with Iris 1.11.7, Sodium 0.9.2, Lithium 0.26.2 and Fabric API 0.162.0 for 26.3.

## Configuration

Settings live in `config/afterglow.json`:

```json
{
  "pack": "ComplementaryReimagined_r5.9.3.zip",
  "enabled": true,
  "options": { "SHADOW_QUALITY": "-1" }
}
```

After a pack loads, its options are listed in `config/afterglow-options.txt`. Edit `"options"` and press F9 to
apply. Unknown option names or values are reported in chat.

## Troubleshooting

- **A pack fails to load:** chat says why and Afterglow Default runs instead (on OpenGL, the game renders
  normally). Details are in the log.
- **Terrain looks wrong on your GPU:** start the game with `-Dafterglow.noQuadFetch=true`.
- **Translucent blocks, clouds or weather look wrong** with a pack that has deferred programs: try
  `-Dafterglow.noPassSplit=true`.
- **Shadows are too slow:** `-Dafterglow.noShadowPass=true` turns the shadow pass off.
- **Measuring performance:** `-Dafterglow.frameTimes=true` logs frame times and, on Vulkan, GPU time per pass.

## For pack authors

Afterglow reads standard OptiFine/Iris pack files, plus a few optional extras that other loaders ignore:

- `pack.properties` beside `pack.png`, with `title`, `version` and `author`, shown on the pack screen.
- `# afterglow.track.NAME = hue|warmth|tint|red|green|blue|light|colour` in `shaders.properties` gives a slider a
  coloured track.
- `# afterglow.kind.NAME = mood` makes an option apply instantly, without a reload, when a custom uniform reads it
  and no shader uses it as a macro.
- `afterglow.pass.taau=true` (with `.scale` and `.sharpness`) asks Afterglow for temporal anti-aliasing and
  upscaling.

See `CLAUDE.md` for what is supported and how it works.

## Building from source

    ./gradlew build        # mod jar in build/libs
    ./gradlew :core:test   # tests that run without the game
    ./gradlew runClient    # start the game with the mod

Developer notes, debug flags and test packs: `CLAUDE.md`. Design docs: `docs/superpowers/specs/`.
