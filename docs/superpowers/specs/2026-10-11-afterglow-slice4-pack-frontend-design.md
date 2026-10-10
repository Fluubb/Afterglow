# Afterglow slice 4: pack front-end

Date: 2026-10-11
Status: design approved in conversation, awaiting review of this document
Builds on: slices 1 to 3 (merged at `2fa86c3`)

## Purpose

Published packs are one large shared source cut down by preprocessor conditionals and by options the
player can change, with their entry files in per-dimension folders. Afterglow reads none of that today:
it looks only in `shaders/`, and it treats code inside disabled `#if` branches as live. The first
published pack tried (Complementary Reimagined r5.9.3) was stopped by both.

Slice 4 makes Afterglow read a pack the way the pack means to be read: only live code counts, options
have their defaults or the player's overrides, and programs come from the current dimension's folder.

It adds no rendering feature. It is judged by automated tests and by a published pack reaching its true
blockers. It does not promise that a published pack renders.

## Decisions made with the user

- Slice 4 is the pack front-end, chosen over a shadow pass and over a Sodium adapter, because every
  other feature sits behind it.
- Options are changed through the config file. There is no options screen in this slice.
- Conditionals are evaluated by stripping dead branches and leaving live code untouched.
- Afterglow does not claim to be Iris.

## Facts read from Complementary Reimagined r5.9.3

- 819 `#if`/`#elif` expressions, 936 `#ifdef`, 83 `#ifndef`, 36 `#undef`, across 479 shader files.
  Expressions use `defined`, `==`, `!=`, `<`, `<=`, `>`, `>=`, `&&`, `||`, `!`, parentheses, and `-` and
  `/`. Seven macros in the pack take arguments.
- 229 option lines of the form `#define SHADOW_QUALITY 2 //[-1 0 1 2 3 4 5]` in `lib/common.glsl`.
- Conditions test `MC_VERSION`, `MC_OS_MAC`, `MC_GL_VENDOR_AMD`, `MC_GL_VENDOR_ATI`,
  `MC_ANISOTROPIC_FILTERING`, and Iris-specific macros (`IS_IRIS`, `IRIS_VERSION`,
  `IRIS_FEATURE_CUSTOM_IMAGES`, `IRIS_FEATURE_ENTITY_TRANSLUCENT`, `IRIS_HAS_TRANSLUCENCY_SORTING`).
- `dimension.properties` holds lines such as `dimension.world0=*` and
  `dimension.world-1=minecraft:the_nether`. Folders `world0`, `world-1` and `world1` each hold thin
  entry files, for example:

  ```glsl
  #version 130
  #define FRAGMENT_SHADER
  #define OVERWORLD
  #define GBUFFERS_TERRAIN
  #include "/program/gbuffers_terrain.glsl"
  ```
- Pack directives such as `/* DRAWBUFFERS:0123 */` are comments, so live comments must survive.
- `block.properties` has 437 entries and 39 preprocessor lines.

## Scope

In scope:

- Evaluating `#if`, `#ifdef`, `#ifndef`, `#elif`, `#else`, `#endif` in every program after `#include`
  expansion, tracking `#define` and `#undef`.
- The same evaluation for `block.properties`.
- The standard macros a pack may test.
- Pack options: discovery, defaults, overrides from the config file, and a written list of them.
- Per-dimension program folders and `dimension.properties`.

Out of scope:

- An in-game options screen; profiles, screens, sliders and translations from `shaders.properties`.
- Everything else in `shaders.properties`: custom uniforms, custom textures, program enable rules,
  alpha test and blend overrides, buffer sizes.
- Any rendering feature: shadow pass, more programs, more buffers, more uniforms.
- Evaluating macros that take arguments inside conditions.
- `entity.properties`, `item.properties`.

## Design

### Conditional evaluation

A pass over the include-expanded source of a program, line by line:

- It keeps a macro table, seeded with the standard macros and updated by each live `#define` and
  `#undef`. Only the macro's replacement text is stored; nothing is expanded in the output.
- For each conditional directive it decides whether the branch is live. Lines of dead branches,
  including the directives of fully decided conditionals, become empty lines, so line numbers and the
  per-line origins from include expansion are unchanged.
- Live lines are copied verbatim, comments included.
- Expressions: integer literals (decimal, hex, octal), `defined NAME` and `defined(NAME)`, unary `!`,
  `-`, `+`, `~`, binary `* / % + - << >> < <= > >= == != & ^ | && ||`, the conditional operator, and
  parentheses, with C precedence. An object-like macro in an expression is replaced by its text and
  evaluated, to a depth limit. An identifier that is not a defined macro evaluates to 0, as the C
  preprocessor does.
- A condition that cannot be evaluated (a macro with arguments, a non-integer value, division by zero,
  malformed text) makes that whole conditional, through its matching `#endif`, pass through unchanged,
  directives included, and is reported once per file and line. `#define`s inside it are then of unknown
  state: macros they define or undefine are marked unknown, and a later condition that depends on an
  unknown macro is itself unevaluable. The worst case is therefore today's behaviour, never a wrong
  strip.
- Directives inside block comments are not directives. Line continuations are joined before evaluation
  and the continuation lines are kept as blank lines.

The pass runs after `IncludeResolver` and before `PassDirectives` and `GlslRewriter`, so directive
parsing and "is this sampler, uniform or attribute used" both see live code only.

### Standard macros

Defined before a program's own text:

- `MC_VERSION`: the game version as major × 10000 + minor × 100 + patch (26.3 is `260300`).
- `MC_GL_VERSION`, `MC_GLSL_VERSION`: `450` and `450`, the level the game's compiler targets.
- One of `MC_OS_WINDOWS`, `MC_OS_MAC`, `MC_OS_LINUX`, `MC_OS_OTHER`.
- One of `MC_GL_VENDOR_NVIDIA`, `MC_GL_VENDOR_AMD`, `MC_GL_VENDOR_INTEL`, `MC_GL_VENDOR_OTHER`, from the
  device's vendor name. `MC_GL_VENDOR_ATI` alongside `AMD`.
- `MC_RENDER_QUALITY` and `MC_SHADOW_QUALITY`: `1.0`.

Not defined: `IS_IRIS`, `IRIS_VERSION`, any `IRIS_FEATURE_*`, `MC_NORMAL_MAP`, `MC_SPECULAR_MAP`,
`MC_ANISOTROPIC_FILTERING`, `MC_HAND_DEPTH` and other macros describing features Afterglow lacks.

The config file may add macros (`"defines": {"NAME": "value"}`) and remove standard ones
(`"undefines": ["NAME"]`). Core receives the final table; it has no game or platform lookups itself.

The same macros are prepended as `#define` lines to the source handed to the game's compiler, after the
`#version` line, so live code that uses them (for example `#if MC_VERSION >= 11300` inside a branch that
passed through unevaluated) still compiles.

### Options

- Discovery, over every `.glsl`, `.vsh`, `.fsh` file of the pack, in file order:
  - a value option is a line `#define NAME value` followed by a comment containing a bracketed list,
    `// [a b c]`; the list is its allowed values and `value` its default;
  - a toggle is a line `#define NAME` or `//#define NAME` (optionally with a trailing comment) whose
    name is listed in a `screen`, `screen.*` or `sliders` key of `shaders.properties`; its default is on
    or off according to whether the line is commented out. A pack with no `shaders.properties` treats
    every such line at the top level of a file as a toggle.
  - the first definition of a name wins; later ones are ignored for discovery.
- Defaults need no action: the source already says them.
- Overrides come from `"options": {"NAME": "value"}` in `config/afterglow.json`. For a value option the
  value must be in the allowed list; for a toggle it must be `true` or `false`. An override is applied by
  rewriting that option's define line in the file text as the pack is read, before include expansion:
  the value is replaced, or the `//` prefix is added or removed. Nothing else in the line changes.
- An unknown name, or a value outside the allowed list, is reported in chat once per load and ignored.
- On every successful load the mod writes `config/afterglow-options.txt`: one line per option with its
  name, current value, default, and allowed values. It is a report, never read back.
- Overrides take effect on the next load (F9).

### Dimension folders

- `shaders/dimension.properties`: lines `dimension.<folder> = <ids>`, where `<ids>` is a space-separated
  list of dimension identifiers or `*` for "any dimension not named elsewhere". Without the file, the
  mapping is `world0` for `minecraft:overworld`, `world-1` for `minecraft:the_nether`, `world1` for
  `minecraft:the_end`, each used only if the folder exists.
- A program named `P` is read from `shaders/<folder>/P.fsh` and `.vsh` when the current dimension maps
  to a folder that has it, and otherwise from `shaders/P.fsh` and `.vsh`. `#include` paths keep their
  meaning: absolute paths are relative to `shaders/`, relative ones to the including file.
- `block.properties` and the other property files are always read from `shaders/`.
- When the player's dimension changes, the pack is reloaded for the new folder. The dimension is passed
  into the load; core has no game types.

### `block.properties`

The conditional pass runs over the file with the standard macros and the pack's option values as its
macro table (value options by their value, toggles defined when on). `#include` is not supported there.
Slice 3's "preprocessor lines skipped" count and warning are removed.

## Components

Core (`dev.afterglow.core`, unit tested):

1. `Preprocessor`: the conditional pass. Input: text, a macro table, a file label. Output: text with the
   same line count, the macro table at end of file, and warnings.
2. `ConditionExpression`: the expression evaluator, returning a value or "cannot evaluate".
3. `PackOptions`: discovery, validation of overrides, and applying overrides to a file's text.
4. `DimensionFolders`: parsing `dimension.properties` and choosing a folder for a dimension id.
5. `ShaderPackLoader` (changed): takes the dimension id, the override map and the macro table; applies
   overrides while reading files; resolves each program through the dimension folder; runs the
   preprocessor on each program and on `block.properties`.
6. `PackCompiler` (changed): prepends the standard macros to compiled sources; carries option reports
   and warnings out.

Mod (`dev.afterglow.mod`):

7. `AfterglowConfig` (changed): `options`, `defines`, `undefines`.
8. `StandardMacros`: builds the macro table from the game version, operating system and device vendor.
9. `PackManager` (changed): passes dimension, overrides and macros into the load; reloads on dimension
   change; reports rejected overrides in chat; writes `afterglow-options.txt`.

## Failure handling

- An unevaluable condition never fails a pack; it passes through and is logged.
- A bad override never fails a pack; it is ignored and reported.
- Unbalanced conditionals (`#endif` without `#if`, or a missing `#endif`) leave the file untouched from
  the point of imbalance, with a warning; the game's compiler then reports the real error if there is one.
- The existing rules hold: a failing pack never crashes the game, and a pack whose gbuffer programs
  cannot be used still runs its composite and final programs.

## Performance

Everything in this slice runs at pack load. The per-frame path is not touched.

Budget: for Complementary Reimagined's overworld folder, reading the pack, applying overrides, expanding
includes, evaluating conditionals and rewriting all selected programs takes under two seconds on the
development machine, measured around the core call and logged. The game's own shader compilation that
follows is not part of the budget. A miss is profiled and reported to the user, who decides.

## Testing

Core tests:

- `ConditionExpression`: each operator and precedence; `defined` in both spellings; hex and octal;
  undefined identifiers as 0; macro values that are expressions; recursion limit; each "cannot evaluate"
  case.
- `Preprocessor`: `#ifdef`/`#ifndef`/`#if`/`#elif`/`#else` chains; nesting; `#define` and `#undef`
  inside live and dead branches; redefinition; directives inside block comments; line continuations;
  line count and origins preserved; live comments preserved; unevaluable blocks passing through whole;
  unknown-macro propagation; unbalanced conditionals.
- `PackOptions`: discovery of value options and toggles; first definition wins; override of each kind;
  rejected overrides with their reasons; only the targeted line changes.
- `DimensionFolders`: explicit mapping, `*`, defaults without the file, unknown dimension, folder
  missing.
- Loader: a program found in the dimension folder, a program falling back to `shaders/`, includes from
  an entry file in a folder, and conditionals in `block.properties`.
- Slices 1 to 3 tests stay green.

Test pack `afterglow-frontend-test`: entry files in `world0/` and `world-1/` that define a dimension
macro and include a shared program; an option with a value list and a toggle; a dead branch that
declares a shadow sampler and writes an undeclared identifier; `block.properties` with a conditional.
Its `final` shows a colour that depends on the dimension folder used, the option value and the toggle.

In game, on Vulkan:

1. The test pack shows the overworld colour; changing the option and the toggle in the config and
   pressing F9 changes it; a bad override is reported in chat and ignored.
2. Entering the Nether switches to the `world-1` colour and returning switches back.
3. `afterglow-options.txt` lists the pack's options.
4. The earlier test packs look as before, on Vulkan and on OpenGL.
5. Complementary Reimagined is loaded. The load time is logged against the budget. Its blocker, the chat
   and log messages, and the overrides tried are written into the README's "Trying real packs" section.

## Done means

- All core tests pass.
- Every in-game line above is checked.
- For Complementary Reimagined, the reported blocker is a feature Afterglow really lacks, and no message
  comes from code in a dead branch. If overriding options (for example `SHADOW_QUALITY` to `-1`) gets
  more of it running, that is recorded; it is not required.
