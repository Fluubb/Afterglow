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

1. **`half-medium-thunder` fails.** Frame 7 (after the 40-block jump), low-resolution texel (1, 19): distance
   201.578 (GLSL) against 200.916 (native), 0.33 %; alpha 0.99512 against 0.99561 and blue 0.10596 against 0.10583
   (about 0.1 %). Every other texel of every frame of every case is the same to the bit. Found by varying inputs
   only: it happens at Medium only (Low and High are identical), with or without the far surface, at Cumulus
   Distance 4000, 8000, 12000 and 16000 alike. Ruled out: Slang's `lerp` (it is `FMix`, as glslang's `mix`), the
   cluster read's level of detail (the same with `textureLod` in the GLSL), and the march's step count changing with
   the new default distance. Not found: the cause. Medium is the only quality with full detail (wear) and the even
   march; thunder changes the cover, the tops and the boil. `DriverTolerance` (3 texels within 0.1 %) was **not**
   widened. Before this lands on `main` either the cause is found or the user decides what the test should allow.
2. **Not seen in the game.** The branch's GLSL version was seen in six pictures on llvmpipe only (its spec,
   `2026-11-14-afterglow-far-cloud-weight-design.md`, "Seen in game"), with faults it left open: the loaded land ends
   in a light rim from above, the far surface reads as fog rather than land, and stars show below the horizon at
   night from y 300. The native port has not been looked at at all. The "look and tune" steps of the branch's plan
   `2026-11-14-afterglow-far-cloud-weight.md` stay unticked. Pictures need a world save (making one needs `eula=true`
   written for the user).
3. **Cost.** Not measured anywhere: the giants' extra reads, the adaptive march, the 12000-block default, and the
   `-O0` (`exact`) build N1 left open. Needs a GPU (the user's machine).
4. **The keeper** (`shadowcomp3`) and the far surface in `deferred2` / `applyFog` are covered by unit tests of the
   compiled sources only.
