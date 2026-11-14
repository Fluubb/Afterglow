# The "keep Slang?" checkpoint (Afterglow F)

Spec: `docs/superpowers/specs/2026-11-12-afterglow-slang-foundation-design.md` §6. Plan: Task 10 of
`2026-11-12-afterglow-f-native-spirv-passes.md`.

**Status: draft.** Everything below that could be measured in a cloud session is filled in. The GPU times (the
heading "Speed") need the game on a real graphics card and are still empty. The recommendation at the end is
provisional until they are in.

## 1. Build cost

Measured on the cloud container (Linux x86_64, JDK 25, Gradle 9.7.1 daemon warm), `--rerun-tasks`, three runs each.

| What | Runs (s) | Median |
|---|---|---|
| Pass build with Slang (`compileSlang compilePassGlsl passManifests`, 5 slangc calls) | 7.3, 2.9, 2.9 | 2.9 s |
| The same without the Slang steps | 2.3, 1.3, 1.2 | 1.3 s |
| One slangc call (bloom downsample) | | 0.4 s |

- Slang adds about 1.6 s to a full rebuild of the passes, and nothing to a build where no pass changed (the tasks
  are up to date).
- First build on a machine: an 84 MB download (Linux; 64 MB Windows, 63 MB macOS), 254 MB unpacked under
  `~/.gradle/caches/afterglow-slang/2026.22/`. The download needs `github.com` and
  `release-assets.githubusercontent.com`.
- Only the Linux build was run. Windows and macOS (done-when 1) are not checked: the hashes for all three archives
  are pinned, but `fetchSlang` and `compileSlang` have only ever run on Linux.

## 2. Toolchain friction

What went wrong, or needed working round, in Tasks 5 to 8:

1. **No `spirv-val` in Slang's release.** `validateSpirv` uses one from `PATH` and skips otherwise. On a machine
   without the Vulkan SDK the modules are not validated at all.
2. **Slang names every SPIR-V entry point `main`.** The manifest therefore takes the entry point's name from the
   SPIR-V, not from `passes.properties`.
3. **An entry point that does not read the frame block has none.** Slang (like any optimiser) drops it, so bloom's
   manifests have no binding 0. The host binds the frame block only where a manifest has it.
4. **A constant must be used in every entry point that should have it.** `LEVELS` had to be read in `downsample`
   (a guard) or the two bloom manifests would differ.
5. **`#if AG_SUBGROUP` warns when the macro is undefined** (E15205). `#if defined(AG_SUBGROUP)` is needed.
6. **The subgroup build warns that the profile was "implicitly upgraded"** (E41012). Expected for a variant; the
   build passes `-warnings-disable 41012` for variants only.
7. **The release archives hold symbolic links** between Slang's libraries, which `java.util.zip` drops. Linux and
   macOS use the `.tar.gz` and the system's `tar`.
8. **No surprises in the language itself.** All four entry points and the fixture compiled on the first try, the
   Slang and GLSL fixtures gave identical manifests on the first try, and all five modules pass `spirv-val` for
   Vulkan 1.2.

Not from Slang, but found on the way: GLSL passes have to be compiled with debug info, or shaderc's optimiser
strips the names the manifest is made of; and `.comp` passes have no `#include` yet.

## 3. Debugging

- **Compile errors:** none were met, so tracing a Slang error back to source is untested. slangc's warnings came
  with file, line and a caret, and the build prints them under the pass's name.
- **Wrong output:** not debugged through generated code either. The passes were checked from outside instead:
  `NativePassesDeviceTest` runs the built SPIR-V through the mod's host on a Vulkan device with the validation
  layer (a software device in the cloud session). Two deliberate mutations (bloom adding into its output, exposure
  not clearing its bins) failed four tests, so the tests do catch wrong output.
- **Unknown:** how a real bug inside a Slang pass is found on a GPU (RenderDoc on Slang-made SPIR-V). No evidence
  either way yet.

## 4. Size and readability

| File | Lines |
|---|---|
| `bloom/bloom.slang` (two entry points) | 126 |
| `exposure/histogram.slang` (base and subgroup builds) | 104 |
| `exposure/resolve.slang` | 86 |
| `common/color.slang` + `common/frame.slang` (shared) | 39 |
| `passfixtures/histogram.comp` (GLSL, base build only, block and helper copied in) | 80 |

- Like for like, the histogram's base build is about 85 lines of Slang against 80 of GLSL, with fewer comments
  in the GLSL copy. There is no real difference in size.
- What Slang gave here: `import` for the frame block and helpers (GLSL passes would need `#include` support added
  to the build, or copies), and two entry points in one file.
- A GLSL bloom of the same design would be about the same 125 lines, as two files or one file with a macro per
  entry point.
- Nothing in F used generics, interfaces or autodiff.

## 5. Speed

Not measured: needs `measure.sh` in the game on a real graphics card (Task 10 steps 2 and 3).

| | 1920x1080 | S1 size |
|---|---|---|
| (a) `main` before F: `composite5` + `composite6` + `composite7` | | |
| (b) this branch: `native:bloom` + `native:exposure` | | |
| (c) this branch, GLSL histogram (`-PwithGlslHistogram` jar, `-Dafterglow.exposureGlsl=true`): `native:exposure` | | |

Done-when 2 holds if (b) ≤ (a). Note that (a)'s programs are `composite5` to `composite7` now, not `composite1`
to `composite3`: `main` renumbered them after the plan was written.

What is known without the game: on a software Vulkan device the Slang base build, the Slang subgroup build and
the GLSL build of the histogram give **bit-identical bins** for the same picture, with every metering mode, and a
picture with NaN and infinite pixels.

## Recommendation (provisional)

**Keep Slang**, on what is known so far: it cost about a second and a half of build time, eight small frictions
that are all now handled by the build, and no bug. Its gain in F is also small (imports, two entry points a file),
so this is "no reason to drop it" more than "clearly better". Two things could change that:

- (b) against (c) showing the GLSL histogram measurably faster on a real GPU;
- `fetchSlang` or `compileSlang` failing on Windows or macOS.

The choice is the user's, once the table above is filled in.
