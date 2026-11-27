# N2: Cumulus giants on the native march — where it stands (2026-11-25)

Plan: `2026-11-25-afterglow-n2-cumulus-giants-native.md`. The work came from `ccr-473d5ee4-vbov1c` (the clusters,
giants and far-cloud weight, written as GLSL before the march became the native `cloudmarch` pass) and is on this
session's branch, not on `main`.

## Done

- **Merged** the branch's GLSL onto `main`'s native march. The cluster keeper is `shadowcomp3` (`main` had removed
  `shadowcomp3`–`7`). The giants' second stretch through the deep layer, which could never compile (giants need
  Cloud Quality 3, which also makes the march adaptive), was removed before porting.
- **core:** the cloud march reaches 12000 and 16000 blocks (the pack's new default is 12000, and an out-of-range
  value now falls back to it); it reads `clusters` (2D rgba16f 64 64) and takes `horizon` (`FAR_HORIZON`) as the
  `HORIZON` constant; the frame block carries `agCloudMix`, `agCloudMix2` and `agHumid`. Unit tests.
- **Port:** `clusters.slang` (the reading half of `lib/clouds/clusters.glsl`), `horizon.slang`, `hazeColorTo` /
  `hazeAmountWorld` / `fogAmountWorld` in `fog.slang`, and in `cumulus.slang` / `march.slang` / `clouds.slang`
  everything the GLSL march gained: cluster-driven towers, cover and tops, giants (body, lobes, flat base, lean,
  trailing wear), shelves, deep shade and the far light reads, the adaptive march with `cumulusEmpty`, `cloudAir`,
  the far surface in `layerSpan`, and the sun capped at 600 blocks up. `CUMULUS_GIANTS`, `CUMULUS_SHELVES`,
  `CUMULUS_DEEP_SHADE` and `CLOUD_ADAPTIVE` are `QUALITY >= 3` in the pass (it runs only where the clusters are kept).

## Verified, and how

- Run on llvmpipe (Mesa 25.2.8) in `CloudMarchDeviceTest`, against the pack's own GLSL march compiled from its
  `lib/` as the mod compiles it: **31 of 32 cases** are the same to the bit in the march and the history after every
  one of eight frames. The cases now include no far surface, giants at High and Ultra, 16000 blocks, a camera at
  y 300, a camera inside a giant, and a cluster field replaced between frames 3 and 4. Both sides read the same
  synthetic cluster field (`CloudCases.ClusterField`); the keeper (`shadowcomp3`) is not run by this test.
- Mutations: the shelf reach 0.3 → 0.31, the far light weight 0.12 → 0.13 and the horizon's sea level 63 → 64 fail
  5, 13 and 7 cases.
- `./gradlew check` (with `spirv-val`) passes.

## Open

1. ~~**`half-medium-thunder` fails.**~~ **Found and fixed (2026-11-26).** Traced by having both sides write their
   values for the failing texel (frame 7, texel (1, 19)) into the march's output, read after read. The first value
   that differs is the wind warp's coordinate in `cumulusBody`, `p.xz / 2048.0 + cumulusTime() * 0.0004`: the
   inputs are the same bits, but `cumulusTime() * 0.0004` is `0x3fae2413` natively (the correctly rounded product)
   and `0x3fae2414` in the GLSL, which is `(cloudTime * agCumulus.w) * (3.4 * 0.0004)`: Mesa regrouped the GLSL's
   multiplies (allowed for anything not `precise`) and not the Slang's, though both SPIR-V modules have the same
   operations in the same order (no optimiser on either). Marked `precise` in the GLSL, the product is `0x3fae2413`.
   That coordinate's fraction lies on a rounding edge of llvmpipe's 8-bit filter weight (x 256 = 101.5), so the warp
   read moved by 1/255 and the shapes by 0.12 blocks: density 0.0906 against 0.1127 at the march's second read, and
   0.33 % in the distance. Thunder is in it through `cumulusTime()`'s `(1 + rain + 2 thunder)`; Medium's even march
   happens to put a read there. **Fix:** the warp's coordinate is `precise` on both sides (`cumulus.glsl` and
   `cumulus.slang`, the body and the shelves' billows). In the GLSL it is the macro `CUMULUS_PRECISE`, empty unless
   the program defines it, because the pack's fragment programs are compiled as GLSL 3.30 (no `precise`) and
   Afterglow's preprocessor has no `__VERSION__`; the test's reference `deferred1_a.csh` defines it. Since then on
   Mesa 25.2.8: all 32 `CloudMarchDeviceTest` tests pass, `DriverTolerance` unchanged; with the allowance set to 0,
   31 of 32 march cases are the same to the bit, and `half-medium-noon-no-mountain` has one texel within 0.1 % at
   frame 3. That case was the same before the fix (so "31 of 32 the same to the bit" above was not quite right: it
   was 30, one within the allowance and one failing). Traced the same way: at the march's seventh read two light
   terms of `cloudLightThrough` are a float step apart from the same inputs. The sky light's
   `mix(0.35, 1.0, v)` is `0.35 + v * 0.65` in the GLSL and a fused multiply-add natively (the Slang's first
   argument is `skyBelow`, chosen by the Quality constant, not a literal), and the sunlight's
   `sun * energy * mix(...) * 0.9` is regrouped on one side; the blue after the march is `0x3edc3fff` against
   `0x3edc4000`, on the edge of a half-float's rounding, so the stored rgba16f differs. Left to `DriverTolerance`
   (one float step, which no reading of the result can tell): marking it precise would take several expressions in
   the light for no visible gain. `./gradlew check` (with
   `spirv-val`): 834 tests, 0 failures. CI (`build.yml`, started by hand on this branch, run 45767109794, commit
   `f8af132`) passed on Mesa 26.0.8 with `-PrequireVulkan`, so `CloudMarchDeviceTest` ran there too, within
   `DriverTolerance` (how close to the bit there was not measured).
2. **Seen on a software Vulkan device only (2026-11-26).** The native march in the game on llvmpipe (Mesa 25.2.8),
   854x480, Xvfb, in a new Creative world made through the menus with `xdotool` (`afterglow-test`, seed
   `afterglow`; not in the repository), standing on glass at a beach at -318.5 64 407.5 (sea to the south, an
   island and a hill to the west). One launch per picture with `--quickPlaySingleplayer afterglow-test` and
   `screenshotAfter`, the pack's options written into `run/config/afterglow.json` first (`screenshotOptions` saves
   them, so they would carry into the next launch). Time was frozen (`advance_time false`), which also freezes the
   clusters and the clouds' drift: these pictures say nothing about clusters growing or moving. The game's `fancy`
   graphics preset holds the render distance at 16; it is set to `custom` for render distance 8.
   - Runs: `cloudground` and `cloudmarch` are made at load with Cumulus on; no failures in chat or the log.
   - Noon, High, sea and land (render distance 8 and 16): puffs and towers shaded and rounded; the clouds are the
     same at both distances; at 8 the sea runs to the horizon with no join at the loaded edge; at 16 the island
     ends in a flat dark cut where the loaded land ends.
   - Near Clouds 0, Far Clouds 2, afternoon, High and Ultra (alike): a long low bank along the sea horizon, nothing
     tall over it; a thin strip of pale sky between its base and the sea line, much the same with Far Horizon off.
     The plan's "no level cut with sky under it" is **not** met in this view. Followed up: the cluster keeper gives
     each cell a random age on its first fill, so frozen time still shows clusters at every stage, and a giant
     8,000 blocks off spans about 8 degrees, as the bank does: the bank is the giants. With Fog Density 0 the bank
     runs down to the horizon line with dark bases, no sky under it: the far giants are there, and at Fog Density 1
     `cloudAir`'s low air (`1 + 5 exp(-20 |dir.y|)` with the far surface) turns them wholly into the air's colour,
     which above level is `skyColor`, near as deep a blue there as overhead (rows under the bank about RGB 90 104
     130, open sky 86 104 137). So the strip is far cloud made sky by the air: the tuning of that `5.0` (far-cloud
     plan Task 3 Step 3), shared with the GLSL, not the port. Also seen and not explained: vertical streaks
     hanging from the bank's base, and from y 400 a straight vertical cut at one end of the bank.
   - **Looked for, not found (2026-11-26).** Pictures of one build against another in the game are not a fair test
     as they stand: with the day frozen, `afterglowWorldSeconds` still drifts up to 0.05 s past the tick with the
     frame time, and the cluster keeper (`shadowcomp3`) hashes every birth with that `now`, and with where the
     camera is at the time (`rel`), which depends on whether its first frame comes before or after a teleport. So a
     slower build (any debug variant) draws another random sky. Taking `floor(cloudTime())` in the keeper made
     pictures from one spot 4,000 blocks out repeat across builds; at the beach, teleported to after load, they did
     not. With that: the straight end of the bank (seen up close: a dark, rounded mass in deep shade with a straight
     side) is the same with the leaps through `cumulusEmpty` air off or capped, at Cumulus Distance 8000, 12000 and
     16000, with the clusters' tower plateau widened (`smoothstep(0.0, 1.0)` for `(0.1, 0.55)`) and at Ultra (more
     reads). Without the leaps a large near giant once appeared: that was another random sky (it went once births
     were fixed), not cloud the leaps skip. The streaks: removing the giants' flat base (`shapeY`) was only tried
     before births were fixed, so it says nothing either way; up close, in another sky, giants showed columns
     hanging under them, which look like the flat base's lowest eighth (the shapes read at one height).
     Next, to do it properly: a debug flag that fixes births in the game (camera and time), or the same views in
     the device harness with a synthetic giant field, where every run is the same.
   - **The views in the harness (2026-11-26).** `CloudMarchDeviceTest.rendersViews` (opt-in, `AFTERGLOW_CLOUD_VIEWS`;
     see CLAUDE.md) draws 640x360 frames of sky over the `GIANTS` field from y 66 and y 400, Full resolution, High,
     8 still frames; every run repeats. GLSL and native come out alike. Vertical streaks show in both, inside the
     towers and giants, already in one frame's march (not the history). Where they are the cloud is opaque: they
     are in the light, not the cover. Taking out the optical depth toward the sun (tau 0) takes them away, but makes
     every cloud flat white, so that only says the light carries them. Each of these leaves them: the giants' flat
     base off; `cumulusTop`'s vary held at 0.5; no detail in the body (they get stronger); the far light reads and
     the mass to the sun off; no detail in the first two light reads (fainter, perhaps). The baked noise volume
     (`cloud_noise_img`) varies alike along all three axes (mean step 4.3–4.5 on r). Pixel statistics over a
     streaky patch were swamped by a cloud edge in it: not settled whether the streaks are columns or noise that
     reads as columns. The straight end of the bank was not looked for in the harness yet. Cause **not found**.
   - **Streaks: found and fixed (2026-11-26).** With the march's dither held at 0.5 the noise goes and flat-sided
     columns stay. Two neighbouring pixels traced read by read: one catches a thin sunlit skin in front of a tower,
     the other strides past it and lights its first read deep inside (optical depth 5.4 against 0.03). Not noise:
     the streaks stay after 48 frames. A vertical slice of the cloud at z 20.5 (x 330 to 650, y 150 to 330) shows the
     optical depth toward the sun in flat bands 4 to 8 blocks wide, the same at every height, from the near light
     reads, all jumping where their read point crosses one plane (x about 458.3): a wall in the density. Along a line
     across it every input of `cumulusBody` is smooth but `cumulusRegion`'s blend weight, which jumps 0.43 to 0.61:
     the field's z had moved by one 8-bit step. llvmpipe returns a filtered read of the 8-bit `noisetex` rounded to
     8 bits, so the slow field is terraced, and `smoothstep(0.75, 1, fract(8 z))` magnifies a step up to some fifty
     times. Ruled out on the way: the restart after backing into a cloud (`0.5 + 0.5 jitter`; at most a small part),
     the noise volume's wrap (layer 128 equals layer 0), `cumulusTop`'s vary. **Fix:** `cumulusFieldNoise` reads the
     field's four texels and blends them in float, in `cumulus.glsl` and `cumulus.slang`. In the harness the streaks
     are gone on both sides, alike (`./gradlew check`: 835 tests, 0 failures). On a GPU the filter keeps more bits,
     so the walls were likely fainter there: not seen either way. In the game on llvmpipe the far spot drew another
     sky after the change (three more texel reads change the births' timing), so whether the straight end of the
     bank went with the streaks is **not known**; that sky showed columns hanging under a near giant, which look
     like the flat base's lowest eighth (shapes read at one height): not looked into.
   - **Columns under the giants: found and fixed (2026-11-26).** `rendersViews` takes a field of view now, and two
     views were added: `giant-near-base` (a giant two cells ahead, `GIANT_NEAR`, from y 66 at 20 degrees) and
     `giant-side-fog0` (the giant three cells ahead from y 450, above the near towers' tops, level with its lower
     part, 20 degrees). In `giant-side-fog0` the giant's lower part shows upright columns, alike in GLSL and native;
     with the flat base off (`shapeY = worldPos.y`, GLSL only) they are gone. Cause: over a giant's lowest eighth
     every shape was read at the shelf's height, so that band is the outline there drawn straight down, about 375
     blocks for a size-20 giant (top 3000), and each small billow on the outline became a column. **Fix:** only the
     large shapes (the mass, the lobes and the towers' columns) are read at the shelf's height; the billows and the
     bumps on them are read at their own height (`pb`), in `cumulus.glsl` and `cumulus.slang`. Clouds that are not
     giants are unchanged (`shapeY` is their own height). Reading the towers' columns at their own height as well
     looked the same in that view; not taken, to keep more of the base flat. In the harness the columns are gone;
     whether the underside stays as flat was not looked at from below (the near towers hide it in these views).
     `./gradlew check`: 835 tests, 0 failures. Not seen in the game. The straight end of the bank seen from y 400
     in the game may be the same band seen end-on: not checked.
   - From y 300 at noon and y 400 in the afternoon, looking down: pale haze below the clouds, no sea seen: past the
     loaded land the ground is the far surface, haze with at most 6 % ground tone (as the GLSL version's "the far
     surface reads as fog").
   - Night from y 300: stars above the horizon only, none below it in this view (the GLSL version showed some).
   - Sunset facing the sun: warm light through the clouds; one cloud's edge broken into grain.
   - Rain, and Fog Density 16: grey overcast and the clouds fading into haze, as meant.
   - Not a fault of the clouds: along the far treeline the clouds stop at the trees' block outlines, the trees fogged
     to nearly the clouds' colour, so at a glance it reads as blocky cloud.
   Not done: y 2000 looking down, low sun with two banks in line, through a shelf, motion
   (`testSpin`), the shade numbers, time running; nothing on a GPU or OpenGL.
3. **Cost.** Not measured anywhere: the giants' extra reads, the adaptive march, the 12000-block default, and the
   `-O0` (`exact`) build N1 left open. Needs a GPU (the user's machine).
4. **The keeper** (`shadowcomp3`) and the far surface in `deferred2` / `applyFog` are covered by unit tests of the
   compiled sources only.
