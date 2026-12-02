# Afterglow Default: Cumulus against real clouds

Date: 2026-12-02. Base: `main` at `7aeed8d` (weather stage C). Style: Cumulus only (`CLOUDS 4`). Parent designs:
`2026-10-22-afterglow-clouds-c3-cumulus-design.md`, `2026-11-05-afterglow-cumulus-day-sky-design.md`,
`2026-11-13-afterglow-cumulus-giants-design.md`, `2026-11-27-afterglow-dynamic-weather-design.md`. Their goals,
anti-goals and constraints still stand. Plan for the first stages: `docs/superpowers/plans/2026-12-02-afterglow-cumulus-realism.md`.

This note does three things: it records what the built-in pack's Cumulus does today (read from the code, not looked
at), it collects what real cumulus does (sources at the end), and it sets out what to change, in order.

## Branches at the time of writing

No unmerged Cumulus work. `ccr-5c3f655f-fduiib`, `ccr-89e18f34-jt20js` and `ccr-2354e2cd-5clcqm` all sit at `main`'s
tip; the only open PR is a Gradle wrapper bump (#12). The one unmerged cloud branch is the closed PR #1 (the original
Wisps branch, 13 commits). Its wisps were ported onto the giants in PR #3; what was left out on purpose was its scale:
billows 144 blocks (main: 80), puffs 56 deep (40), towers 190 (150), fine grain 80, warp at 4096 (2048).

## What the pack does today

- **Shape** (`lib/clouds/cumulus.glsl`, copied in `src/main/passes/cloudmarch/cumulus.slang`): a value-noise volume
  cut at `1 − cover + dome`, so the cloud draws in as it rises and the heads round off. Billows 80 blocks wide; tower
  columns 4×, giant lobes 8×, giant masses 16×; three octaves of cellular bumps on the billows (Cloud Puffiness); wear
  heaviest at the base and on the downwind side; the shapes lean downwind about a block per three up. Bases flat at
  `cloudAltitude()` (the game's 192 plus Cloud Altitude). Puffs 40 deep, towers 150, giants 150 × size (size up to
  `CLUSTER_GIANT` = 30, so up to about 4,500 blocks). Size Variety reads each of eight bands of sky at 0.5–2× size.
- **Clusters** (`lib/clouds/clusters.glsl`, kept by `shadowcomp3.csh`): 1,280-block cells drifting with the wind, each
  born once with a kind decided by its distance from the player and the time of day; it builds over the first quarter
  of its life, holds, and decays over the last three tenths (its top's scale sinks to 0.6). Puffs live 4–8 minutes,
  towers 8–15, giants up to twice that (real-time seconds: `afterglowWorldSeconds` is ticks / 20). A day arc of five
  parts: morning more and flatter near clouds (near ×1.5, top ×0.6), noon an even mix, afternoon few near and massive
  far, evening the far ones largest, night calm. Giants grow with distance, up to about 3.2× again by 11,000 blocks.
- **Light** (`lib/clouds/march.glsl`): Beer–Lambert with σ = 0.3 per block at density 1; three octaves of multiple
  scattering with a Henyey–Greenstein mix (g 0.6 forward, −0.3 back); a powder term; sky light falling toward the base
  (least under a giant); bounce from the ground; the afterglow on the bases; far reads across giants and the cluster
  map's estimate of a bank shading the bank behind it; air perspective that takes blue more than red.
- **Weather** (dynamic weather stages A–C): each type scales coverage, towers, near/far amounts, wisps, puffiness and
  haze; rain switches the clusters to the slow field and fills the sky.
- **Not present:** no cloud shadows on the ground (nothing in `lib/lighting.glsl` reads the clouds), no anvils, no
  accessory clouds (pileus, arcus, virga, rain shafts), no daily change of the cloud base.

## What real cumulus does

- **Species and proportions.** Humilis: tens to hundreds of metres deep, wider than tall. Mediocris: a few hundred
  metres to about 2 km, about as wide as tall. Congestus: sometimes beyond 5 km, taller than wide (a field rule: about
  twice the base's width). Cumulonimbus tops reach the tropopause (about 12 km at mid-latitudes).
- **Flat bases, uneven tops.** Rising air saturates at one level (the lifting condensation level), so bases are flat;
  tops sit where parcels stop being buoyant and overshoot unevenly, hence the cauliflower. Bases look sharp from the
  ground but are not a hard boundary from inside.
- **The base moves through the day.** The base is about 125 m per °C of the spread between temperature and dew point.
  As the ground heats and dries the spread grows and the base rises through the day; the real base often lies between
  the lifting and the convective condensation levels. Lower in humid air and under rain, higher in hot dry air.
- **Daily cycle over land.** Cumuliform cloud peaks in the afternoon, stratiform near sunrise. Thermal cumulus does not
  exist at dawn: low stratus, fog or old stratocumulus burn off, then humilis appear once the ground has warmed, grow
  to mediocris and congestus into the afternoon, and flatten and spread toward evening. (Over the ocean the phase
  differs: trade cumulus peaks at night.)
- **Lifetimes.** Single shallow cumulus last tens of minutes; a thunderstorm cell 30–60 minutes; the cloud field as a
  whole lasts for hours. The neat grow–mature–dissipate story is a simplification: parts of one cloud grow while
  others decay.
- **Sizes and spacing.** Cloud sizes follow a power law (exponent about 2), with fewer very large clouds than the law
  predicts. Shallow cumulus are spaced about 2.8× the boundary layer's depth apart. With steady wind they line up into
  cloud streets along the wind, spaced 2–6× the layer's depth. Fair-weather cloud fraction is often 10–30 %.
- **Wind shear.** Shear tilts the updraft; new cloud grows on the upshear side and old cloud dissipates downshear,
  where more dry air mixes in.
- **Edges and decay.** Growing towers have hard outlines. Dying cumulus stop rising and evaporate at their edges into
  ragged fractus; they do not sink. Under rain the same shreds are pannus. Long fibres are ice: cirrus, the capillatus
  top of a cumulonimbus, fallstreaks.
- **Deep convection.** As a congestus glaciates its crisp top softens (calvus), turns fibrous (capillatus) and spreads
  into a flat anvil (incus) at the tropopause, stretching kilometres to tens of kilometres downwind; overshooting tops
  rise 1–6 km above it. Accessory clouds: pileus (a smooth cap over a fast-rising tower), velum (a sheet a tower
  pierces), arcus (a shelf along a storm's gust front), virga.
- **Water and light.** Liquid water grows about linearly from the base up, at 50–80 % of the adiabatic value; so tops
  are optically densest. A typical cumulus (0.5 g/m³, 10 µm droplets) has an extinction near 75 per km. A single or
  double Henyey–Greenstein lobe misses the strong forward peak and the glory of real cloud droplets.

## The pack against them

Matches: flat bases with rounded heads; the lean downwind and a firm upwind side with the wear and wisps downwind (the
closest match in the system); cauliflower lobes at every size on the giants; ragged bases in rain; the afternoon and
evening giants (the diurnal storm peak) and the mountains' afternoon towers; motion (2.1 blocks/s about 128 blocks
above the eye crosses the sky at about the angular rate of 10 m/s at 1 km). σ = 0.3 per block is about 4× real cloud,
which roughly makes up for puffs 5–10× smaller than real ones, so a puff's optical depth is about right. The giants
stand 6–10° over the horizon as real distant storms do, by squeezing the distance (12–16 km instead of 50–150) and
growing with distance: a deliberate cheat that reads right.

Differences, most visible first:

1. **No tops for deep convection.** Giants are cauliflower to about 4,500 blocks, with no ceiling: no flattening, no
   fibrous top, no anvil. The anvil is the signature of a real storm on the horizon.
2. **Giants taller than wide** (about 3–4 : 1 at size 30, against about 1 : 1 for a mature storm plus its anvil); near
   towers (150 tall on 320-wide columns) are mediocris rather than congestus.
3. **The base never moves.** One altitude everywhere, all day.
4. **The morning is backwards.** The arc gives the morning the most near clouds (×1.5); real dawns have none of
   thermal origin. Near towers born in the afternoon stay tall into the night (their lives are fixed at birth).
5. **Three bins of size** (puff, tower, giant by distance) where real sizes follow a power law.
6. **Spacing and organisation.** Puff spacing comes from the 80-block billows (expected, not measured: closer than
   about 3× their height above the eye); no cloud streets; cloud fraction per weather type not measured.
7. **No cloud shadows on the ground.**
8. **Decay sinks the tops** (×0.6) where real clouds erode at the edges; the wind-stretched fibres suit storm tops
   (ice) better than fair-weather downwind edges (liquid shreds).
9. **No accessory clouds** (pileus, arcus, virga, rain shafts). The giants' shelves are close to velum.
10. **Water content does not grow with height:** density saturates to 1 just inside the edge at every height.
11. **Time scales.** A puff lives 4–8 real minutes, longer than the morning part of the arc (about 4.6 real minutes),
    so the arc shows only through births. Probably the right trade for watching; it is why changes feel gradual.

## What to change, in order

The first three are the plan's stages. Each is a mood option whose off value gives today's look exactly, so the
weather pins and the device tests keep their meaning.

### Stage A: the cloud base and the day's convection

- **The base rises through the day** (`agCloudBase`, a custom uniform added to `cloudAltitude()` for Cumulus only):
  −16 blocks from night through dawn (worldTime 18000–1000), rising linearly to +48 by 8000, back down over
  12000–18000; × (1 + 0.5·agHot − 0.5·agHumid); −32 × rainStrength; all × Cloud Base Rise (`CLOUD_BASE_RISE`, mood,
  0–2, default 1). Not per cluster: within one air mass the base is one level.
- **The morning comes late.** The day arc gets a sixth part, dawn (from −1000): near 0.1, far 0.5, top 0.5, far size
  3, no near towers. Morning moves to 2000 (two game hours after sunrise, as thermals begin): near 1.3, far 0.6, top
  0.6, far size 4, towers 0.3. Noon, afternoon, evening and night unchanged.
- **The evening collapse.** Near clusters that are not giants lose their updrafts toward sunset: their top's scale
  eases to 0.6 and their cover grows by 0.08 (spreading toward stratocumulus) over worldTime 11000–13000, holding
  through the night and easing back by 23500. Giants (size ≥ 1.5) keep going: storms are self-sustaining. Applied by
  the keeper as it writes `cloud_cluster_now_img`, so it reaches clusters already alive; × Cloud Day Cycle.
- Left for later: a dawn stratus or stratocumulus deck (a layer of its own), cloud streets.

### Stage B: cloud shadows on the ground

- Terrain, entities and water in full sun lose direct light under Cumulus: the point is carried toward the sun to 20
  blocks above the cloud base and the clouds there are read in 2D (the cluster, the cover, one read of the billows
  with the shapes' wind and warp), with a soft edge (±0.08 of the noise's range) for the penumbra. Depth 0.8 under
  puffs, 0.95 under towers and giants. Faded out as the sun drops below about 12° (long shadows from a 2D read would
  slide), and under rain (the sky is grey already).
- In `shadowAt` (`lib/lighting.glsl`), so everything lit by the sun shares it, at every distance (the shadow map's
  own fade to the sky light ends at its distance; this does not). Cloud Shadows (`CLOUD_SHADOWS`, mood, 0–1, default
  1). Overworld, Cumulus only. Not in the volumetric light yet (crepuscular rays are later).

### Stage C: anvils on the tallest giants

- **A tropopause** at 0.6 of the tallest possible giant's height above the base (2,700 blocks at the defaults): a
  giant whose top would pass it is capped at 1.06× it (the overshoot), so its head rounds off there instead of rising
  on. With the far giants' growth this means anvils on noon's farthest giants and more in the afternoon and evening,
  the real storms' peak.
- **The anvil**: a slab 10 % of the tropopause's height deep, centred at 0.97 of it, spreading downwind of every giant
  that reaches it, as far as about one cluster cell, thinning with reach; at most half as dense as the body, streaked
  along the wind with the wisps' fibres (it is ice), and more with thunder. Laid over the body as the shelves are
  (`1 − (1 − body)(1 − anvil)`); the march's empty-air leap must not skip it. Its shade on the giant below comes from
  the light's reads, which see it.
- Anvils (`ANVILS`, mood, 0–2, default 1, `agCloudMix2.z`); 0 is today's giants exactly. High Cloud Quality and up
  (with the giants). GLSL and Slang line for line, as all of the march.

### Later, not planned yet

- Size from a power law at birth, distance capping it instead of setting it.
- Cloud streets on windy fair days (a stripe across the wind on births).
- Decay that erodes rather than sinks; liquid shreds rather than fibres on fair-weather edges.
- Density that grows with height (`mix(0.4, 1.0, h)`): see-through bases, dense tops.
- Pileus over fast-rising towers, virga and rain shafts under Building and Unsettled, arcus on storms.
- A phase function with a sharper forward peak (Henyey–Greenstein + Draine) for the silver lining and a glory.
- Measure cloud fraction and puff spacing per weather type in `rendersViews` against the figures above.

## Sources

- WMO International Cloud Atlas: [cumulus from aircraft](https://cloudatlas.wmo.int/en/observation-of-clouds-from-aircraft-descriptions-cumulus.html),
  [CL 3 (calvus)](https://cloudatlas.wmo.int/en/cl-3.html), [CL 7 (pannus)](https://cloudatlas.wmo.int/en/cl-7.html)
- [Met Office: cumulus](https://metoffice.gov.uk/learning/clouds/low-level-clouds/cumulus);
  [towering cumulus field rule](https://meteorologytraining.tpub.com/14269/css/14269_22.htm)
- [Weather Guys: flat bottoms](https://wxguys.ssec.wisc.edu/2025/01/07/flat-bottom-clouds);
  [UW: humilis](https://atmos.uw.edu/academics/classes/2008Q2/101/humulis.pdf);
  [UBC: LCL rule of thumb](https://eoas.ubc.ca/courses/atsc113/flying/met_concepts/01-met_concepts/01d-ceilings/zlcl.html);
  [convective condensation level](https://Www.Wikipedia.org/wiki/Convective_condensation_level)
- [Diurnal cycles of cloud types](https://bvbvf1.bib-bvb.de/vufind/PrimoRecord/cdi_proquest_miscellaneous_1512337367)
- [Shallow cumulus life cycle from geostationary satellites](https://e-docs.geo-leo.de/entities/publication/aa795daa-5ff5-46b2-aa63-9da95b8a4a56);
  [NWS: thunderstorm life cycle](https://www.weather.gov/spotterguide/life)
- [Cloud spacing confirmed with stereo cameras](https://asr.science.energy.gov/science/highlights/1055);
  [cloud streets](https://Www.wikipedia.org/wiki/Cloud_street)
- [Wood & Field: cloud sizes](https://atmos.washington.edu/~robwood/papers/cloudsize/cloudsize_submit_single.pdf);
  [Savre & Craig 2023](https://oa-fund.ub.uni-muenchen.de/id/eprint/919/1/J%20Adv%20Model%20Earth%20Syst%20-%202023%20-%20Savre%20-%20Fitting%20Cumulus%20Cloud%20Size%20Distributions%20From%20Idealized%20Cloud%20Resolving%20Model.pdf);
  [trade cumulus statistics](https://airbornescience.nasa.gov/node/33510)
- [Upshear and downshear cloud evolution](https://impacts.ucar.edu/en/publications/upshear-and-downshear-evolution-of-cloud-structure-and-spectral-p/);
  [shear and thermals](https://www.osti.gov/pages/servlets/purl/2420535)
- [Fractus](https://Www.Wikipedia.org/wiki/Fractus_cloud); [calvus](https://www.wikipedia.com/wiki/Cumulonimbus_calvus);
  [cumulonimbus](https://en.wikipedia.com/wiki/Cumulonimbus); [overshooting tops](https://pmc.ncbi.nlm.nih.gov/articles/PMC8098003);
  [accessory clouds](https://kids.weather.gov.hk/eBook/ebook_cloud/m_ebook_cloud09_e.htm)
- [Adiabatic liquid water profile](https://acp.copernicus.org/preprints/acp-2020-754/acp-2020-754.pdf);
  [NVIDIA: approximate Mie](https://research.nvidia.com/labs/rtr/approximate-mie)

Most are textbooks, atlases and a handful of papers, not a systematic review. The pack's figures above are read from
the code; the spacing and angular sizes are expectations to check in pictures.
