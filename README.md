<p align="center"><img src="branding/afterglow-logo.png" alt="Afterglow" width="160"></p>

# Afterglow

(Since October 2026)
(Slowly becoming redundant due to Iris' new shader pipeline updates, as of December 2026 Afterglow is still valid and performs greater)

[![Build](https://github.com/Fluubb/Afterglow/actions/workflows/build.yml/badge.svg)](https://github.com/Fluubb/Afterglow/actions/workflows/build.yml)
[![Latest release](https://img.shields.io/github/v/release/Fluubb/Afterglow?include_prereleases&sort=semver)](https://github.com/Fluubb/Afterglow/releases)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

Run OptiFine/Iris-format shader packs on Minecraft Java Edition's **Vulkan** renderer. It also works when the game
runs on OpenGL, except for features that need Vulkan (a pack's own images and compute programs, used for
example by Complementary's colored lighting).

Afterglow comes with its own pack, **Afterglow Default**, and has been tested with **Complementary Reimagined**,
**BSL**,
and many other packs.

## Requirements

- Minecraft 26.3 with Fabric Loader 0.19.5 or newer
- Java 25 or newer
- Vulkan selected in **Options > Video Settings > Graphics API** (26.3 still starts on OpenGL by default)
- For packs that use their own images and compute programs (e.g. Complementary's colored lighting): a Vulkan GPU
  with `vertexPipelineStoresAndAtomics`, `fragmentStoresAndAtomics` and `shaderStorageImageExtendedFormats`. Current
  desktop graphics cards have these; the log says at startup whether yours does.

## Getting started

1. Download the jar from [Releases](https://github.com/Fluubb/Afterglow/releases) and put it in your `mods/` folder.
   (Every push to `main` also builds one, on the repository's Actions tab, for trying the latest changes.)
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

Change the keys in **Options > Controls > Key Binds**, under **Afterglow** (search for "Shader Toggle").

**With Iris installed** there is one set of keys, Iris's, under **Iris** in Controls: on OpenGL they open and control
Iris, on Vulkan the same keys open and control Afterglow. Iris's defaults are **I** (shader pack screen), **K**
(on/off) and **R** (reload). Iris's reload key only works on OpenGL when Iris's debug options are on; on Vulkan it
always reloads.

[Mod Menu](https://modrinth.com/mod/modmenu)'s **Configure** button on Afterglow opens the shader pack screen too.

## The shader pack screen

- The list on the left shows every pack; the selected one is previewed on the right. A dot marks the pack in use
  (red if it isn't running), and the **Shader Toggle** switch at the top right turns shaders on and off.
- Nothing changes until **Apply** (screen stays open) or **Done**/**Escape** (closes). **Cancel** discards changes.
  Double-click or Enter applies a pack.
- The selected pack's logo and name are at the top right. Below them, the **Load log** bar says in a few words how
  the pack in use loaded; click it to open its warnings and errors (it opens by itself when the pack fails to load;
  scroll it with the mouse wheel; the full details are in `logs/latest.log`).
  If the pack failed to load, or runs without some of its parts, **Copy Error** copies why (with your Afterglow
  version and graphics card) for a bug report, and **Open Log** opens the game's log, which has the details.
- **+ Add packs...** opens the `shaderpacks/` folder.

### Pack settings

**Pack Settings...** opens the selected pack's options, laid out as the pack defines them: its screens, sliders,
profiles and descriptions (hover for half a second). Options that differ from the default are yellow; right-click
steps back or resets a slider. An option with three values or fewer is a button: click steps to the next value
(rolling over to the first), right-click steps back. **All Options** lists everything with a search box, **Reset All** restores defaults,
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
  light shafts and render scale (full resolution in every preset; lower it yourself for built-in temporal upscaling).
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

| Pack | Vulkan | OpenGL | Notes |
| --- | --- | --- | --- |
| Afterglow Default | ✅ Works | — | Vulkan only |
| Complementary Reimagined r5.9.3 | ✅ Works | ⚠️ Shadows off only | Colored lighting (Very High) and world-space reflections (Ultra) work on Vulkan; they use a lot of video memory at high settings. On OpenGL: `"options": {"SHADOW_QUALITY": "-1"}` |
| BSL v10.1.8 | ✅ Works | Not tried | Its rain and clouds are drawn by the game |
| Astralex, Bliss, BSL Classic, Complementary Unbound, Spooklementary, Hysteria, I Like Vanilla, Insanity, Kappa, Lite, MakeUp Ultra Fast, Mellow, Miniature, Noble, Nostalgia, Pastel, Potato Shaders, RedHat, Sildur's Vibrant, Super Duper Vanilla, Vanilla Plus, Vanillaa | ❔ Compile | ❔ | Load whole at every profile, checked without the game only; not yet seen running |
| Photon, Rethinking Voxels, Bloop | ⚠️ Partly | ❔ | Load with a few programs left out (checked without the game): Photon's and Rethinking Voxels' programs that write a colour buffer as an image, Bloop's broken `world0/shadow.vsh` |
| Solas | ⚠️ / ❌ | ❔ | Loads with parts left out at LOW and MEDIUM; not at its defaults, HIGH or ULTRA (its images are declared in a way Afterglow doesn't follow yet) |
| Shrimple, Visual Vibrance | ❌ Not yet | ❔ | Shrimple loads at one profile only (images it declares but doesn't make); Visual Vibrance needs Iris features Afterglow lacks |

✅ seen in the game · ⚠️ works with limits · ❔ not yet seen in the game · ❌ does not load. A pack that is not
listed may well work: try it, and if it doesn't, open a **Shader pack problem** issue.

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

After a pack loads, its options are listed in `config/afterglow-options.txt`. Edit `"options"` and press the reload
key (F9) to apply. Unknown option names or values are reported in chat.

## Troubleshooting

- **A pack fails to load:** chat says why and Afterglow Default runs instead (on OpenGL, the game renders
  normally). The shader pack screen's load log shows the reason; **Copy Error** and **Open Log** are at its foot.
- **The game crashes while a pack loads:** after it closes unexpectedly twice in a row while loading a pack, the next
  start runs with shaders off and says so in chat. Turn them back on with the Shader Toggle key or the shader pack screen.
- **What is running?** The F3 screen shows Afterglow's lines: the pack, Vulkan or OpenGL, render scale and native
  passes (turn them off in F3+F6 like any other F3 entry).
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

Developer notes, debug flags and test packs: `CLAUDE.md`. Design docs: `docs/superpowers/specs/`. How to contribute:
`CONTRIBUTING.md`; what changed: `CHANGELOG.md`; reporting a security problem: `SECURITY.md`.

## License

[MIT](LICENSE).
