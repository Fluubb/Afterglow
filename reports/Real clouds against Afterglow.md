# Real skies expose Afterglow's dark, layerless clouds

Afterglow Default's Cumulus already gets several things right. These are the flat shared base, cauliflower heads on the horizon, downwind lean and wisps, a base that rises through the day, sunrise colour and forward-scatter rims. Three gaps stand out when it is set against meteorological sources and atlas photographs.

- **Shaded parts and bases are far too dark.** In the test frames, the undersides of fair-weather clouds at noon are near-black navy. In photographs of real cumulus, the base is only about 1.5–2× darker than the sunlit top and stays brighter than the blue sky beside it.
- **There is no stratiform layer of any kind** (stratocumulus, stratus, altostratus, nimbostratus, altocumulus). As a result Overcast, Grey Sheet, High Fluff and Hazy days look like Clear or Fair in the Cumulus layer.
- **Giants read as granular foam,** not as one tower built of domes on domes. They are also about 3–4 times too narrow for their height.

Below these come anvils that are shaped upside down, no rain shafts or ragged scud under storms, a near-cloud day cycle that may peak hours before the real early-afternoon peak, and a set of straight-line and rectangle artefacts that need investigating before any tuning. One strategic point frames the whole list: the default cloud style is **Blocky** and no quality profile selects Cumulus, so most players never see the clouds the realism work targets. Every finding about Afterglow's look below comes from **sky-only frames on Mesa llvmpipe** with a fixed slate backdrop and the test's own tone curve. None of it has been seen in the game or on a GPU, and the weather views use one random keeper seed. Some real-world figures came through search-engine summaries rather than the papers themselves; this is marked where it matters.

Conventions: `PACK/` = `src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/`. One block = one metre. In the pack's clock worldTime 0 = 06:00, 6000 = noon, 12000 = 18:00, and a game day lasts 20 real minutes.

## What was checked, and how far to trust it

The Afterglow side comes from the source code (file:line references below) and from 35 rendered views made with `CloudMarchDeviceTest.rendersViews`. Each view is 640×360, Cloud Quality High, Cloud Resolution Full, 8 frames of history. The clouds are laid over a fixed slate-blue backdrop and tone-mapped by `1 − exp(−1.5v)`, without the pack's sky, exposure, bloom or tone map. The GLSL reference and the native Slang march agree to within 0–11 pixels per frame. Every artefact listed below is therefore in the shared logic, not in the port.

The views have these limits:

- The `weather-*` views use the pack's own cluster keeper with one random draw. The `MIXED` and `GIANTS` fields are synthetic and much cloudier than a fair day.
- High cloud is drawn in `gbuffers_skybasic`, so it cannot appear in these frames.
- Blocky, Soft, mountain cloud, dawn mist, rain/thunder, cloud shadows and anything in motion were not rendered.
- Absolute brightness and sky colour are not representative. A dark-against-backdrop judgement is only relative to the same tone curve applied to both.

I opened eight of the pictures myself to confirm the descriptions in the notes: puffs-ground, giant-side-fog0, giants-y400, weather-2-fair, weather-4-hazy, weather-7-overcast and tmp-morning-fair.

The evidence on the real-world side varies in quality:

- **Verbatim sources.** The WMO Cloud Atlas definitions (some returned through a summarising fetch tool), Stull's *Practical Meteorology* (read as text), Bedka et al. 2010, the NASA AMU anvil report and Wood's 2012 stratocumulus review.
- **Photographs looked at directly.** A dozen atlas and Commons photographs. Their luminance figures are relative values from camera-processed JPEGs, not radiance measurements.
- **Search summaries only.** Some numbers come from summaries of papers that could not be opened: cumulus lifetimes (Orville 1961, Anderson 1960), turret rise rates, anvil thickness from CloudSat, LES size-distribution exponents, and the Met Office base heights.
- **Not obtained at all.** Mammatus sizes (Schultz et al. 2006 was unreachable), typical fair-weather cloud fraction in percent, and the asymmetry factor g ≈ 0.85 (a textbook value, not retrieved).

## Aspect by aspect: real clouds against Afterglow Default

### Shape and edges: right vocabulary, wrong hierarchy on giants

**Real.** The WMO defines cumulus as "detached clouds, generally dense and with sharp outlines … of which the bulging upper part often resembles a cauliflower", with a base that is "relatively dark and nearly horizontal" ([WMO, Cumulus](https://cloudatlas.wmo.int/en/cumulus-cu.html)). In atlas photo 4766 (congestus over Barcelona), the big domes are made of smaller domes, and those of still smaller ones, at three or more scales ([image](https://cloudatlas.wmo.int/images/compressed/4766_main_cumulus-congestus_clouds.JPG)). Cloud outlines are fractal, with a perimeter-area dimension **D ≈ 1.35**. Cumulonimbus are smoother at **D ≈ 1.18** and cirrus are at 1.37 ([NPG 31, 497, 2024](https://npg.copernicus.org/articles/31/497/2024/)). Edges are sharp while the cloud is liquid. Once it glaciates it loses "the sharpness of its outlines" or turns fibrous. Calvus is "a whitish mass without sharp outlines" ([WMO, Cb remarks](https://cloudatlas.wmo.int/en/explanatory-remarks-and-special-clouds-cumulonimbus.html)). Fractus are "small Cumulus with very ragged edges … continuously undergoing changes" ([WMO, fractus](https://cloudatlas.wmo.int/en/species-cumulus-fractus-cu-fra.html)).

**Afterglow.** The Cumulus density is a noise volume cut by a threshold that rises with height (`PACK/lib/clouds/cumulus.glsl:592-603`). Billows are 80 blocks (`cumulus.glsl:52-56`). There are three octaves of billows-on-billows at ½, ¼ and ⅛ billow, from High quality only (`cumulus.glsl:44-50, 677-712`). Edges are firmer toward the top (`cumulus.glsl:664-665`). Wear and wisps fray ragged bases, downwind sides and thinning clusters, and leave fair-weather heads unfrayed (`cumulus.glsl:713-785`). A giant's body is 0.4 mass + 0.2 lobes + 0.25 column + 0.15 billows (`cumulus.glsl:641-656`).

**Gap.** The edge rules match the atlas well: firm heads, frayed bases and downwind sides. On giants the scale hierarchy is inverted. In giant-side and giant-near-base, a mass of popcorn-sized lumps of similar size fills the frame, with little large-scale lobing. Real Cb outlines are smoother than cumulus (D 1.18), not rougher. Giant Merge reduces the speckle, but the default is still granular. The calvus/capillatus distinction (smooth then fibrous upper parts) is not modelled. Fibres exist only in the anvil and in wisps.

### Bases: flat and shared is correct; the missing piece is what hangs below

**Real.** Cumulus bases sit at the lifting condensation level, so a field's bases share one height and read as a sharp, flat, darker plane. In photo 5042 the base runs at one level along the whole distant line, with a hazy blue band below it ([image](https://cloudatlas.wmo.int/images/compressed/5042_main_cumulonimbus-calvus-and-cumulus-congestus_clouds-hydrometeors.JPG)). At the ARM Southern Great Plains site, mean base height rises through the day while mean thickness falls ([Berg & Kassianov 2008](https://www.pnnl.gov/publications/temporal-variability-fair-weather-cumulus-statistics-acrf-sgp-site)). A cumulonimbus base is "often very dark with low ragged clouds beneath" ([WMO, Cb](https://cloudatlas.wmo.int/en/cumulonimbus-cb.html)). Pannus "often develop under Cumulonimbus" and may merge into a layer touching the base ([WMO, Cb remarks](https://cloudatlas.wmo.int/en/explanatory-remarks-and-special-clouds-cumulonimbus.html)). Typical UK cumulus bases are **about 370–2,000 m** ([Met Office](https://metoffice.gov.uk/learning/clouds/low-level-clouds/cumulus), via search summary).

**Afterglow.**

- **Base height.** The game's cloud height (192) + Cloud Altitude + `agCloudBase`. The last term runs from −16 at night and dawn to +48 by 14:00, is scaled by hot/humid, and drops by 32 × rain (`PACK/lib/clouds/common.glsl:21-28`, `PACK/shaders.properties:513`).
- **Flatness.** Bases are kept flat by thresholding the lowest 5 % of the local top. A giant's large shapes are read at the height of its lowest eighth (`cumulus.glsl:596-609`).
- **What hangs below.** Ragged bases come only from wisps (×(1+rain)). There is nothing below the base.

**Gap.** The flat, shared, rising base is right, and so is its direction through the day. The ruler-flat line under giants in giant-side is not itself wrong: real bases are that flat. What is missing is the pannus, rain and darker lowering that real storm bases carry. The absolute height (about 130 m above sea level rising to about 180 m, against 370–2,000 m) is a game constraint (see "Scale" below).

### Sizes and aspect ratios: compressed 5–10×, and giants too narrow

**Real.** Shallow cumulus at ARM SGP have an effective diameter about equal to the LCL height, **typically about 1 km**, and "forced" cumulus are **thinner than 300 m** ([Romps climatology, via search summary](https://www.romps.berkeley.edu/papers/pubdata/2020/climatology/20climatology.pdf); [ARM highlight](https://www.arm.gov/research/highlights/1035)). Radar gives fair-weather depth/chord **mostly 0.25–2**, falling through the day ([Berg et al. 2006](https://arm.gov/publications/proceedings/conf16/extended_abs/berg_lk.pdf)). Stull puts the aspect ratio of cumuliform circulations at about one. A thunderstorm cell is "of order 10 km in diameter and 10 km thickness", with "a nearly vertical stem of diameter roughly equal to its depth" ([Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)).

**Afterglow.** Puffs are 40 blocks deep and towers 150, with tower columns 320 blocks across (`cumulus.glsl:119-132, 641-656`). Giants are up to 30× a tower, about 3,000–4,500 blocks, capped at 1.06 × the "tropopause" of about 2,700 blocks (`PACK/lib/clouds/clusters.glsl:30, 208-215`, `cumulus.glsl:164-176`). The giant mass scale is 16 billows (1,280 blocks). The project's realism spec estimates giants at **3–4 : 1 tall to wide** before anvils (`docs/superpowers/specs/2026-12-02-afterglow-cumulus-realism-design.md`).

**Gap.** The whole field is compressed about 5–10× in size and height. That choice is deliberate and consistent: base, drift speed and distances shrink together, so angular sizes and rates stay plausible. The spec calls the near placement of giants (3–11 km instead of 50–150 km) "a deliberate cheat that reads right". The one inconsistency inside the compression is the giants' aspect ratio. Real Cb stand about as wide as they are tall, while Afterglow's are 3–4 times narrower. Together with the foam texture, this is why the two size-20 giants in giants-ground do not read as storm towers.

### Spacing and cover: three bins on a lattice, not a power law with streets

**Real.**

- **Size distribution.** LES and observations give cumulus size distributions as **power laws, exponent about −1.7** over about a decade, then a break ([Neggers et al. 2003](https://cdn.knmi.nl/system/data_center_publications/files/000/066/549/original/neggers_03_jas.pdf), via search summary). Reported exponents range from 1 to more than 3 ([Savre & Craig 2023](https://oa-fund.ub.uni-muenchen.de/id/eprint/919/1/J%20Adv%20Model%20Earth%20Syst%20-%202023%20-%20Savre%20-%20Fitting%20Cumulus%20Cloud%20Size%20Distributions%20From%20Idealized%20Cloud%20Resolving%20Model.pdf)). At SGP, chords fit an exponential, and clouds of about 1 km chord carry most of the cover ([Berg & Kassianov 2008](https://www.pnnl.gov/publications/temporal-variability-fair-weather-cumulus-statistics-acrf-sgp-site)).
- **Cloud streets.** Rolls have wavelengths of **2–6 boundary-layer depths** ([Wikipedia, Horizontal convective rolls](https://en.wikipedia.org/wiki/Horizontal_convective_rolls)), about three in numerical equilibrium ([Chlond 1987](https://pure.mpg.de/pubman/item/item_2409691_2/component/file_3360539/chlond_1987.pdf)). With a 1–2 km boundary layer, that places streets 2–6 km apart.
- **Perspective.** Bases out to 16 km compress into a floor within about 10° of the horizon, so the far sky looks cloudier than overhead (own geometry in the notes).

**Afterglow.**

- **Clusters.** Clusters live on a lattice of 64×64 cells of 1,280 blocks, jittered by up to about ⅓ cell (`clusters.glsl:27-40, 245-256`). A cell is born with chance 0.8 × amount × Coverage. Sizes come in three bins (puff, tower, giant) chosen by distance (`clusters.glsl:183-217`).
- **Size Variety.** This adds eight bands at 0.71–1.41× size (`cumulus.glsl:197-233`).
- **Cover.** Cover is about 0.36 at Coverage 1, plus rain, thunder and packing terms (`cumulus.glsl:349-359`).

**Gap.**

- No power-law mix: many small and few large clouds at the same distance.
- No wind-aligned organisation.
- Cloud fraction per weather type is not measured (the spec lists this as "Later").

The perspective crowding toward the horizon is present and is one of the things that reads well (weather-0, weather-2).

### Life cycle and motion: real-time lifetimes are plausible, the turret "pulse" is missing

**Real.**

- **Lifetimes.** A turret can appear and vanish within 10 minutes, and an average cumulus lives about 20 minutes (Orville 1961 and Anderson 1960, via search summaries of [Orville](https://asprs.org/wp-content/uploads/pers/1961journal/dec/1961_dec_787-791.pdf) and [Anderson](https://dspace.mit.edu/bitstream/1721.1/58153/2/32772600-MIT.pdf)). A thunderstorm cell lasts **30–60 min** ([Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)).
- **Rise rates.** Turrets rise at about **2–13 m/s** ([J. Atmos. Electricity 32](https://www.jstage.jst.go.jp/article/jae/32/1/32_13/_article/-char/en), via search summary).
- **Growth pattern.** Shallow cumulus "behave more like bubbles than plumes" ([Romps et al.](https://www.romps.berkeley.edu/papers/pubdata/2019/lifecycle/19lifecycle.pdf), via search summary), with successive turrets rising through the remains of earlier ones.
- **Day cycle.** Fair-weather cloud fraction rises fast in the morning, **peaks at 12–14 local time** and then falls ([Berg et al. 2006](https://arm.gov/publications/proceedings/conf16/extended_abs/berg_lk.pdf)). Over land, activity peaks mid-afternoon and fades by late afternoon or early evening, sometimes spreading into stratocumulus ([WMO, Cumulus remarks](https://cloudatlas.wmo.int/en/explanatory-remarks-and-special-clouds-cumulus.html)). Airmass storms come "often in late afternoon" (Stull).

**Afterglow.**

- **Lifetimes.** Puffs live 240–480 real seconds and towers 480–900. A cluster builds over the first quarter of its life and decays over the last 30 % while its top sinks (`clusters.glsl:71-78, 183-217`).
- **Motion.** Small shapes rise 0.6 blocks/s × Turbulence, and giants at 0.4 of that. A 2,048-block warp boils shapes by ±15 blocks. Drift is 2.1 blocks/s (`cumulus.glsl:58-61, 614-620`, `common.glsl:36-43`).
- **Day arc.** The arc applied at birth gives near clouds 1.3× in the morning part (full by 09:00), 1.0 at noon (from about 11:30) and **0.35 in the afternoon part (from 13:00)**. Giants grow toward the evening part (far size 9 from 16:30) (`clusters.glsl:99-131`). The evening collapse flattens near non-giants from 17:00–19:00 (`clusters.glsl:133-137`).

**Gap.**

- **Lifetimes.** In real time, 4–8 minutes is within the real 10–20 minute range. Against the game's 72× compressed day, though, a puff lives 5–10 game hours, so the arc applied at birth is smeared over most of the day. The visible near cover at a given hour is therefore not the arc's value, and nobody has measured it.
- **Arc timing.** The arc's own near-cloud peak sits 2–4 hours before the real 12–14 h maximum, and its afternoon value of 0.35 falls just when real cover peaks.
- **Rise rates.** Scaled by the same 5–10× compression, real turret rates map to about 0.2–2.6 blocks/s, so 0.6 blocks/s is in range. Giants at 0.24 blocks/s are at the slow end.
- **Growth pattern.** Growth is a smooth envelope plus a continuous warp, with no discrete turret pulses. Motion has never been watched on any device.

### Anvils and storm features: the slab is upside down and the storm has no underside

**Real.**

- **Anvil top.** The top sits at the equilibrium level, "frequently near (or just above) the tropopause". A mature storm "looks like a mushroom or anvil with a relatively large-diameter flat top". Under strong winds aloft an anvil can be **100 km wide and 300 km long** ([Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)).
- **Reach and lifetime.** Downwind reach fits `distance (nm) = 2.2193 × wind (kt) − 4.771` (R² = 0.93, Florida, preliminary), with transport lifetimes of 1–3 h ([NASA AMU anvil report](https://kscweather.ksc.nasa.gov/amu/files/final-reports/anvil-phase1.pdf)).
- **Thickness.** Modal MCS anvil thickness is **about 4–5 km** (Yuan & Houze 2010, via search summary from [NASA ESPO](https://espo.nasa.gov/atom/node/30056)). A single storm's anvil can be a thin sheet: in atlas photo 4545 it is "only a few percent as thick as it is long", with an almost straight, level top and a far end that frays into fibres ([image](https://cloudatlas.wmo.int/images/compressed/4545_main_cumulonimbus-capillatus-incus_clouds.jpg)).
- **Overshooting tops.** Domes **1–10 km** across stand up to **about 2 km above the anvil** (Liu & Zipser: global mean 0.67 km) ([Bedka et al. 2010](https://www.ssec.wisc.edu/~jasono/papers/bedka_jamc_feb2010.pdf)).
- **Precipitation.** Capillatus "frequently produces very distinct virga" ([WMO, capillatus](https://cloudatlas.wmo.int/en/species-cumulonimbus-capillatus-cb-cap.html)). A cell's shower covers a **5–10 km radius** for about 15 minutes (Stull).
- **Accessory features.** Mamma hang from the anvil's projecting part ([WMO, Cb features](https://cloudatlas.wmo.int/en/supplementary-features-and-accessory-clouds-cumulonimbus.html)). Pileus is "a smooth thin cap … very transient". Arcus has "dark and turbulent-looking" undersides and a smooth top ([Stull ch. 6](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch06-clouds-v102b.pdf), ch. 14).

**Afterglow.**

- **Anvil.** The tropopause is set at 0.6 × the tallest giant (about 2,700 blocks). Giant tops are capped at 1.06×. A slab centred at 0.97, a tenth of the tropopause height deep, spreads up to 0.9 cell (about 1,150 blocks) downwind and thins 40 % over that reach. It is at most 0.5 dense, × Anvils × (1 + thunder), and streaked by fibres (`cumulus.glsl:164-176, 477-531`). In the llvmpipe look recorded in CLAUDE.md, "its lower edge reads hard and its upper edge ragged (a real anvil is the other way round)".
- **Shelves.** These are velum-like sheets at 0.28–0.40 and 0.58–0.72 of a giant's height (`cumulus.glsl:395-468`).
- **Lightning.** Flashes are 30–80 blocks above the base (`cumulus.glsl:327-347`).
- **Not present.** No overshooting top, virga, rain shaft, pannus, mammatus, pileus, arcus or wall cloud (realism spec, item 9).

**Gap.**

- **Anvil reach.** A short anvil is acceptable, since the view ends at 12–16 km and real anvils run on for 70–150 km.
- **Anvil shape.** The shape is inverted. The top should be flat and smooth, with fibres on the underside and the far edge, and the slab should thin downwind.
- **Precipitation.** Rain shafts, which are the most visible storm feature at game range, are absent.
- **Shelves.** These show up as dark edge-on lenses in giants-ground. They are a plausible velum, but they also contribute to the cotton-ball look.

### Other genera and layers: only cumulus, a high veil, mountain cloud and mist exist

**Real.** The WMO separates the sheet genera by element width and shading:

- **Cirrocumulus.** Elements under 1° wide, no shading.
- **Altocumulus.** Elements 1–5°, "generally with shading".
- **Stratocumulus.** Elements over 5° that "almost always" have dark parts ([WMO Sc](https://cloudatlas.wmo.int/en/stratocumulus-sc.html), [Ac](https://cloudatlas.wmo.int/en/altocumulus-ac.html), [Cc](https://cloudatlas.wmo.int/en/cirrocumulus-cc.html)). Sc is thin (**200–500 m, median 320 m; 420 m in mid-latitudes**). Its closed cells are **3–40×** wider than deep, and over land it often forms rolls aligned with the shear. Its coverage peaks **before sunrise**, the opposite of cumulus ([Wood 2012](https://atmos.washington.edu/~robwood/papers/reviews/sc_review_revised_single.pdf)).

The overcast genera are told apart by what the sun does through them:

- **Altostratus.** Shows the sun "as through ground glass" and no halo ([WMO As](https://cloudatlas.wmo.int/en/altostratus-as.html)).
- **Cirrostratus.** Generally produces halos ([WMO Cs](https://cloudatlas.wmo.int/en/cirrostratus-cs.html)).
- **Nimbostratus.** "Rendered diffuse by more or less continuously falling rain", it blots out the sun and has ragged cloud beneath ([WMO Ns](https://cloudatlas.wmo.int/en/nimbostratus-ns.html)).
- **Stratus.** Has a "fairly uniform base" ([WMO St](https://cloudatlas.wmo.int/en/stratus-st.html)).

Temperate heights are: low clouds from the surface to 2 km, middle 2–7 km, high 5–13 km ([WMO levels](https://cloudatlas.wmo.int/en/some-useful-concepts-levels.html)). In the stratus, nimbostratus and altostratus photographs inspected (P3–P5), the sky is nearly textureless and nearly even in brightness.

**Afterglow.**

- **Cloud styles.** Off, Game's, Soft, Blocky and Cumulus (`PACK/lib/settings.glsl:27`).
- **High cloud.** A flat layer 2,400 blocks above the Cumulus base with streaks combed along the wind, a veil and a 22° halo under a full veil, drawn in `gbuffers_skybasic` (`PACK/lib/weather/high.glsl:1-79`). It has been seen in the offline WebGL preview only.
- **Mountain cloud.** Streaks off steep slopes 80 ± 20 blocks below the base, evening to dawn (`PACK/lib/clouds/mountain.glsl:5-39`).
- **Dawn mist.** A ground layer thinning as exp(−height/3) (`PACK/lib/fog.glsl:55-61`).
- **Not modelled.** Stratus aloft, stratocumulus, altocumulus, altostratus, nimbostratus, cirrocumulus and lenticular clouds are all absent (checked by absence in `lib/clouds/` and `lib/weather/`).

**Gap.** This is the largest gap by sky area. Real overcast, grey, rainy and many "unsettled" skies are made of these layers. Afterglow has none of them, and its stand-in (sky greying through `agSkyWeather`) does not show in the test frames. The cirrus streaks and halo are the right features for the right genera, but they have not been seen in a Vulkan frame.

### Weather types: the eight skies collapse into about three looks

**Real.** A warm front approaches as cirrus about **1,100–1,600 km ahead**, then cirrostratus (about 970 km), altostratus (about 800 km) and nimbostratus within about 480 km, with the base lowering as the layers thicken ([US Navy Aerographer text](https://tpub.com/weather2/4-38.htm)). After the front passes, "stratus gives way to broken and clearing skies" with afternoon cumulus ([Ohio Univ.](https://people.ohio.edu/dyer/TPE/tpe_3e/weather_systems/warm_front_weather.html)). The notes map the eight types onto real skies as follows: clear = none; fair = Cu; high fluff = Ci/Cc; hazy = haze ± thin Ci; building = Cu → congestus; grey sheet = Cs → As; overcast = Sc deck or As/St; unsettled = broken Sc/Cu under As remnants; rain = Ns with fractus.

**Afterglow.** The types scale existing parameters (`PACK/shaders.properties:273-310`). Overcast is cover 1.25, puffiness 0.4 and a 0.6 veil. Grey Sheet is cover 0.4 and a full veil. The roll weights are clear 20 %, fair 26 %, high fluff 13 %, hazy 12 %, building 11 %, and 6 % each for grey sheet, overcast and unsettled (`shaders.properties:240-247`).

**Gap.**

- **What the frames show.** weather-7-overcast is mostly blue backdrop with scattered lenses and wisps. High fluff and grey sheet are nearly identical to clear, partly because the frames omit the high layer. Hazy has few clouds and almost no visible haze, plus pale translucent rectangles at the horizon.
- **Earlier in-game check.** An earlier llvmpipe check found the types "not recognisable at a glance" in Blocky too (`docs/superpowers/plans/2026-11-27-afterglow-dynamic-weather.md:490-501`).
- **Frequency.** The weights make about 71 % of days sunny or near-sunny. Germany gets about 1,544 sunshine hours a year ([World Bank CCKP](https://climateknowledgeportal.worldbank.org/country/Germany/climate-data-historical)), which is roughly 35 % of daylight hours. The pack is much sunnier than a temperate climate, which is a reasonable choice for a game, so it is noted here as deliberate rather than as a defect.

### Lighting: bases, silver lining, powder and multiple scattering

**Real.** Droplets of about 10 µm scatter all visible wavelengths about equally and absorb almost nothing. Light is scattered many times, so sunlit sides are white, and bases are grey because thick cloud sends most light back up ([Hong Kong Observatory](https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html)). For optical depths above about 2, which covers most of a cumulus, the visible light is almost entirely multiply scattered ([Harsh & King 1993](https://webarchive.library.unt.edu/eot2008/20080916200406/http:/climate.gsfc.nasa.gov/publications/fulltext/Harsh_&_King_(1993).pdf)). Relative luminances in the inspected photographs are uncalibrated but consistent:

| Photograph | Sunlit part | Shaded part or base | Sky beside it | Lit : shade |
|---|---|---|---|---|
| P1, fair-weather cumulus mediocris, sun behind the camera ([Commons](https://commons.wikimedia.org/wiki/File:Cumulus_clouds_in_fair_weather.jpeg)) | top 0.83 | base 0.54–0.55 | 0.33 at 30° up | **≈ 1.5** |
| P2, congestus, late afternoon side light ([Commons](https://commons.wikimedia.org/wiki/File:Cumulus_congestus_cloud.jpg)) | tower 0.68 | lower body 0.31 | 0.15 | **≈ 2.2** |
| P4, towering cumulus with the sun behind it ([atoptics OPOD](https://www.atoptics.co.uk/blog/cloud-shadows-and-colours-opod/)) | rim 0.72 | body 0.08, blue | 0.45 | **≈ 9** |

In P1 and P2 the shaded parts stay **brighter than the blue sky** beside them. A base darker than the sky is the signature of thick cloud or a backlit view.

- **Silver lining.** This comes from optically thin edges with the sun behind the cloud ([atoptics fz697](https://atoptics.co.uk/fz697.htm)).
- **Glory.** It sits around the antisolar point, usually below a ground observer's horizon ([Wikipedia, Glory](https://en.wikipedia.org/wiki/Glory_(optical_phenomenon))).
- **Powder.** "Powder" is a game heuristic, not a measured phenomenon. Schneider calls it "a view dependent effect. We only see it where our view vector approaches the light vector" ([Schneider 2015](https://www.advances.realtimerendering.com/s2015/The%20Real-time%20Volumetric%20Cloudscapes%20of%20Horizon%20-%20Zero%20Dawn%20-%20ARTR.pdf)). P1 shows no dark rims on side-lit lobes.

**Afterglow.**

- **Extinction.** Extinction is σ = 0.3/block at density 1, ×(1 + 0.5·rain) (`PACK/lib/clouds.glsl:20, 30`). The spec calls this "about 4× real cloud".
- **Multiple scattering.** It is approximated by three octaves, `Σ 0.38ᵒ · exp(−τ·0.6ᵒ) · phase`, with a phase mixing HG(g = 0.6k) and HG(g = −0.3k) (`PACK/lib/clouds/march.glsl:121-129`; Slang `src/main/passes/cloudmarch/march.slang:91-99`).
- **Powder.** It is mixed in everywhere by 0.6·smoothstep(0, 0.6, τ) (`march.glsl:130-137`).
- **Sky light.** At the base it is **0.35×**, and **0.18× under a giant**. Ground bounce is **sun × 0.015** (`march.glsl:138-146`).

**Gap.** puffs-ground at noon shows undersides near-black navy across most of the frame, darker than the slate backdrop. tmp-morning-fair, the best near-field view, still has blue-grey cores darker than the backdrop. Against P1 and P2 this is the single largest lighting error. The causes are a dense medium, a weak multiple-scatter tail (energy 0.38² ≈ 0.14 at the third octave, which still decays as exp(−0.36τ)) and very low base ambient.

The phase function also misses parts of the real one. Its forward peak (g = 0.6) is gentler than cloud droplets', so rims are present at sunrise but broad. The glory can be ignored from the ground. Powder darkens side-lit edges that real photographs keep bright.

### Colour through the day and after sunset

**Real.** Low-sun colour is the sunlight's colour after its long air path. Low clouds redden just before sunset, and high clouds turn deep red after it, "against a darkening sky" ([HKO](https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html)). By geometry (own calculation in the notes, no refraction), a cloud top at 1.5, 3 and 10 km stays sunlit about 5, 7 and 13 minutes after ground sunset. Once in the Earth's shadow, a cloud is lit by the twilight sky: grey-blue to grey-violet, and close to the sky's brightness in the east. The Belt of Venus stands 10–20° above the antisolar horizon ([Wikipedia](https://en.wikipedia.org/wiki/Belt_of_Venus)).

**Afterglow.**

- **Sun colour by height.** Cloud sunlight uses the transmittance at the sun's height plus 0.00025 × blocks above the base, capped at 600, with a rose tint at golden hour (`common.glsl:119-134`).
- **Afterglow tint.** A crimson/rose tint lands on bases while the sun is 0.01–0.12 below the horizon, weighted toward the sun side (`common.glsl:148-159`).
- **High cloud.** It keeps its light a little after sunset (`high.glsl:67-72`).
- **Sky light on clouds.** It is desaturated 25 % (60 % at golden hour) to avoid purple shade (`common.glsl:136-146`).

**Gap.** The model has the right ingredients: height-dependent sunset light, a rose glow on bases, and high cloud lit last. In the frames, tmp-sunrise-giants shows plausible copper masses with bright forward-scatter rims. In tmp-dawn-giants and tmp-sunset-giants, however, almost everything facing away from the sun is a black silhouette. Real clouds facing the twilight sky are grey-blue or pink and close to the sky's brightness. How much of this comes from the fixed backdrop and tone curve, and how much from the same weak ambient described under Lighting, cannot be told from these frames.

### Shadows and rays

**Real.** A cloud's shadow is about its own size. The physical penumbra is about **9 m per km** of slant distance, so the visible softness comes mostly from the cloud's diffuse edge (own geometry, [U. Kentucky](https://www.pa.uky.edu/sciworks/courses/light/cloud.htm)). Towers cast dark rays onto haze and thin layers. Crepuscular rays need gaps and scattering air ([atoptics OPOD](https://www.atoptics.co.uk/blog/cloud-shadows-and-colours-opod/); [Wikipedia, Crepuscular rays](https://en.wikipedia.org/wiki/Crepuscular_rays)).

**Afterglow.** The ground point is carried toward the sun to 20 blocks above the base and read in 2D. Edges are softened by ±0.08 in density, which matches the physics: softness from the density edge, not from a kernel. Depth runs from 0.8 under puffs to 0.95 under towers. The shadow fades out at sun elevations of about 12–20°, in rain and at night. It is **not in the volumetric light** (`PACK/lib/clouds/shadow.glsl:33-65`). It has been seen on llvmpipe in the game as a soft patch continuing across a shore.

**Gap.** Real shadows persist at low sun, longer and softer, while Afterglow fades them out below about 20°, probably to hide artefacts or cost. Cloud rays and shadow rays in haze are absent.

### Distance and haze

**Real.** Path radiance veils distant objects and contrast falls exponentially ([Scripps Visibility Lab](https://misclab.umeoce.maine.edu/education/VisibilityLab/reports/SIO_70-27.pdf)). Visual range is where contrast reaches 0.02 (Koschmieder) or 0.05 (WMO) ([WMO CIMO Guide ch. 9](https://old.wmo.int/extranet/pages/prog/www/IMOP/publications/CIMO-Guide/Prelim_2018_ed/8_I_9_en_MR_tc.pdf)). Synoptic visibility ranges from under 100 m to more than 70 km ([ECCC](https://publications.gc.ca/collections/collection_2026/eccc/en57/En57-58-864-1978-eng.pdf)). In P1 the distant cumulus are close to the horizon sky's brightness, with no visible dark bases. Haze makes dark distant objects bluish and bright ones yellowish or reddish ([WMO, haze](https://cloudatlas.wmo.int/en/haze.html)). Within 16 km, Earth curvature hides at most about 20 m of a base (own geometry).

**Afterglow.**

- **Haze term.** Cloud haze is `exp(−d · 0.0003 · FogDensity · (1 + 6·rain) · low · (0.7, 0.9, 1.25))`, with in-scatter of the sky colour (`march.glsl:165-192`).
- **Near clouds.** Clouds within 150–600 blocks get no haze (`march.glsl:338-340`).
- **Curvature.** The cloud layer lies on a planet of radius **60,000 blocks**, "so far clouds curve down to the horizon instead of a flat plane stretching them to streaks" (`common.glsl:14-16`).

**Gap.** Per unit FogDensity, β ≈ 0.0003/block implies a visual range of about 3.9/β ≈ 13 km, which is a hazy real day. Yet the horizon bands in the frames stay crisp, and fog 0 against the default "differs little" in giants-ground. Which is true in the game needs checking.

The 60,000-block radius is about 100× tighter than the real Earth. It is a deliberate fix for the low base, and it removes the hazy band below distant bases seen in photos 4766 and 5042. This is defensible: at game scale a flat layer at about 130 m above the eye would streak badly.

## Prioritised improvements

The list is split into three parts. Part A is work that should come first, because tuning lighting on the current test frames would be tuning against a backdrop and tone curve the player never sees. Part B is likely bugs and artefacts. Part C is realism changes in priority order.

The cost notes use the project's rule: anything in `lib/sky.glsl`, `lib/fog.glsl`, `lib/clouds.glsl` or `lib/clouds/` that the march reads must be copied line for line into `src/main/passes/cloudmarch/*.slang`. `CloudMarchDeviceTest` fails until both sides match within `DriverTolerance`, and Mesa's regrouping may need new `precise` qualifiers. The cluster keeper (`clusters.glsl` via `shadowcomp3.csh`), `shadow.glsl`, `high.glsl` and `shaders.properties` are GLSL-only.

### A. Before tuning anything

**A1. See the clouds with the pack's own sky and tone map, and on a GPU.**
- **What to change.** Add an option to `CloudMarchDeviceTest.rendersViews` that composites over the pack's `skyColor` and applies the pack's exposure and tone curve (or at least the native exposure pass). Then take the same views in the game on a GPU with `screenshotCommand`/`screenshotOptions`.
- **Why.** The base-darkness, twilight-silhouette and haze judgements below all depend on the backdrop and tone curve.
- **Payoff.** It enables everything else.
- **Cost.** Test code only, plus a GPU session.

*Done in part (2026-12-03, llvmpipe only).* `rendersViews` now also writes `NAME-pack.png`: the clouds over the pack's own sky (with high cloud and the sun), metered by the real exposure pass and finished by the pack's own `final` code (bloom and the composites left out). See `docs/superpowers/plans/2026-12-03-afterglow-cloud-views-pack-look.md`. It changes some findings below:
- **Bases on fair days are not too dark in the pack's look.** weather-2-fair measures lit:shade about 2.7 and shade/sky about 1.2 (target 1.5–3, base brighter than the sky). Under the slate backdrop the same frame measured 6.4. The near-black navy came from the test's backdrop and curve.
- **Thick clouds still are.** weather-5-building's towers measure lit:shade about 5 with their shade at 0.6 of the sky; the dense synthetic field overhead (puffs-ground) about 5 and 0.25. C1 narrows to deep shade on towers and thick decks.
- **The weather types are more distinct than "about three looks":** High Fluff's streaks, Hazy's milk and Grey Sheet's pale sky show once the sky is drawn. Overcast still shows blue sky with scattered cumulus: C2 stands.
- **B1's straight lines remain** in giants-y400 and giant-side-fog0, in the bare history as well, so they are in the clouds, not the backdrop. Giants still read as foam (C3 stands).
- Measured on 8-bit pictures (display values turned back to linear with a 2.2 power) over hand-picked boxes, so treat the figures as rough. The GPU look in the game is still not done.

**A2. Render what the views cannot show today.**
- **What to change.** Add views for high cloud (draw `highCloud(viewDir)` behind the march in the test), Blocky and Soft, rain and thunder, Low/Medium/Ultra quality, and a time-lapse of the keeper over a game day. The time-lapse would measure the *visible* near cover per hour, which the birth-time arc does not give directly.
- **Cost.** Test code. Runs are long on llvmpipe (about 10 min for 29 views).

**A3. Decide which style the realism work is for.**
- **Why.** Cumulus is reachable only by hand, and its GPU cost has never been measured.
- **Options.** Either measure it on GPUs and let HIGH/ULTRA select it, or carry the lighting and deck work (C1, C2) into Blocky and Soft. Otherwise players see none of it.
- **Cost.** Profiles in `PACK/shaders.properties:670-674`, plus a GPU measurement.

### B. Likely bugs and artefacts to investigate

These appear identically in the GLSL and Slang pictures, so they come from shared logic. None has been diagnosed. The hypotheses below are mine.

**B1. Thin straight white lines and bars near giants.**
- **Where seen.** giants-y400 (lines converging on the mass and running up to detached blobs), giant-side (two straight diagonal bars), and faintly in giants-ground and tmp-sunrise-giants.
- **Candidate causes.** The adaptive march's leaps of up to 600 blocks landing on cluster-map cell edges (`march.glsl:202-269`, `cumulusEmpty`). The anvil's three upwind cluster-map reads (`cumulus.glsl:477-531`). The cluster map's linear filtering between a giant cell and its neighbours.
- **First tests.** Anvils 0, Cloud Quality 2 (no leaps, no giants) and shelves off. Each run isolates one candidate.
- **Payoff.** High: straight lines are the most obviously synthetic thing in the frames.

*Fixed (2026-12-03, llvmpipe only).* The shelves: `cumulusShelfAt` measured each cell's share of a giant's shelves against all four neighbouring cells, giants or not, so near a cell edge the shelf survived only in thin strips where the blend crossed 0.45. Each share now counts against the giants' own weight. Leaps (a 40-block leap cap kept the lines) and anvils (Anvils 0 kept them) were ruled out first. Test: `CloudMarchDeviceTest.shelvesCoverTheirGiants`. A thin horizontal line at the horizon in giants-y400 remains with Anvils 0; not traced.

**B2. Detached blobs floating high above the giants' mass** (giants-y400, top of frame).
- **Found (2026-12-03):** they are the anvil. With Anvils 0 they vanish (giants-y400-fog0, llvmpipe). They hang as box-shaped lumps with sharp vertical sides, apart from the capped heads below.
- **Done in part (2026-12-03, llvmpipe only):** the anvil's footprint had a rim: its gate on the parent's height (0.95–1.05 of the tropopause) cut through a top that falls from thousands of blocks to none across a cell's edge. The gate is now on the giant's top at full towers, and the footprint fades with the map's giant. The sheets still float: the giants' drawn bodies have cloud only up to about 0.2 of the tropopause (the lone giant fixture, 35–45 of 8,192 points at 0.1–0.2, none above 0.5), though the cluster model gives them tops past it. That is C3's foam, not the anvil.
- **What was to check.** Whether these are anvil or shelf slabs whose parent column is cut away by the cap, or shapes from the slow field above the capped top (`cumulus.glsl:164-176, 395-468`).

**B3. Pale translucent rectangles with vertical edges at the horizon** (weather-4-hazy, also faintly in the fair frames).
- **Candidate causes.** The Cumulus Distance fade over the last 15 % (`march.glsl:324-331`), the 16,000-block cap in `layerSpan` (`common.glsl:89-117`), or far cluster cells cut by their cell boundaries. Vertical edges point at a per-cell quantity, not a per-distance one.

**B4. Vertical streaks or columns low on giants** (giant-near-base).
- **What to check.** The notes attribute these to the giant's lower sides reading the shelf-height shapes. Check `cumulus.glsl:596-609` (large shapes read at the lowest eighth) and the shelves.

**B5. Grain and blur on near clouds** (puffs-above, tmp-morning-fair).
- **What to check.** Whether these are an artefact of only 8 history frames, with one pixel per block marched per frame, before stating them as defects. Run 32+ frames.

### C. Realism changes, in priority order

#### High priority

**C1. Lift shaded parts and bases (multiple scattering and ambient).**

*What to change:*
- Give the multiple-scatter tail more energy and less attenuation. Options: more octaves, a larger `k` or a smaller attenuation factor for higher octaves, or an optical-depth-capped "diffuse floor" so deep interiors keep a fraction of sunlight.
- Raise base sky light from 0.35 (0.18 under giants) toward about 0.6–0.8.
- Replace the 0.015 ground bounce with an albedo-coloured bounce of about 0.1–0.2 × sun × sun elevation.
- Keep storms dark by tying the extra fill to thickness and rain. Schneider's model also darkens rain clouds deliberately.

*Why:* In P1 the base is about 1.5× darker than the lit top and brighter than the sky beside it, and in P2 the ratio is about 2.2×. In P4, a backlit tower, it reaches about 9×. Today's noon undersides are darker than the sky. *(2026-12-03: in the pack's own look that holds for thick towers and dense overhead cover only; fair-day bases measure about 2.7:1 and slightly brighter than the sky. See A1.)*

*Payoff:* Very high. It affects every Cumulus view, by day and at twilight.

*Cost and risk:*
- `march.glsl:121-146` and `common.glsl:136-146` with their Slang copies in `march.slang`. Every march case's expected output changes, but the comparison is GLSL against Slang, so the tests re-pass without new baselines.
- GPU cost is negligible.
- Risk: flat, low-contrast clouds if overdone. Tune after A1.

**C2. Add a stratiform deck for Overcast, Grey Sheet, Unsettled and rain** (the weather spec's stages D–F).

*What to change:* Two decks, each with its own altitude, opacity and texture per weather type.
- **Low deck** (Sc, St, Ns). About 200–500 blocks deep at full scale; scaled, a few tens of blocks. It has low-contrast rolls aligned with the wind (Sc over land), dark parts, and a diffuse, textureless underside with fractus when raining (Ns).
- **Mid deck** (As). A uniform sheet that dims the sun to a "ground glass" disc with no halo, on top of the high veil's halo for Cs.

The lighting should follow the observed sky:
- **Overcast sky light.** Follow the CIE overcast distribution, L(θ) = Lz(1 + 2 sin θ)/3 ([CIE S 003](https://cie.co.at/node/4086)).
- **Direct sun.** Fade it with deck opacity.
- **Day cycle.** Thin a Sc deck from late morning and close it again before dawn ([Wood 2012](https://atmos.washington.edu/~robwood/papers/reviews/sc_review_revised_single.pdf)).

*Why:* Grey Sheet, Overcast and Unsettled are 18 % of rolled days, and rain comes on top of them. Each depends on layers that do not exist, and the frames show them as clear or fair.

*Payoff:* High. It is the difference between "a sky with weather" and "the same sky with grey tint".

*Cost and risk:* Medium to large. The cheapest route mirrors high cloud:
- A GLSL-only `lib/weather/deck.glsl`, read in 2D with an optical thickness for light, like Soft.
- The mid deck drawn behind the march in `gbuffers_skybasic`, which is correct because it lies above the cumulus.
- The low deck composited in front of the march output in `deferred2` when the eye is below it.

This avoids a Slang copy and works with every cloud style. The deck then does not shadow or interleave with Cumulus volumetrically. That is acceptable, because on deck days the Cumulus cover is already reduced. A march-integrated deck would look better at its edges but doubles the device-test surface. GPU cost is small for a 2D layer.

**C3. Rebuild giants as coherent towers: wider, smoother at large scale, fibrous above.**

*What to change:*
- Widen giants toward an aspect of about 1–1.5 : 1, because a real Cb stem is "roughly equal to its depth". The mass scale is 16 billows (1,280 blocks) against heights of 3,000–4,500.
- Shift the body weight toward mass and lobes (`cumulus.glsl:641-656`).
- Scale the bumps' amplitude with their size, fractal style, so turrets are built of domes on domes rather than carrying uniform billow speckle (`cumulus.glsl:677-712`).
- Make the default behave more like Giant Merge 1–2 (`681-696`).
- Above a "freezing height", soften the outline (calvus), then make it fibrous where the anvil grows (capillatus).

*Why:*
- Photo 4766 shows at least three dome scales.
- Cb outlines are smoother (D 1.18) than cumulus (1.35).
- The calvus and capillatus definitions call for soft, then fibrous, tops.
- The frames show foam.

*Payoff:* High wherever giants appear (Building and Unsettled afternoons and evenings). They are the largest objects in the sky.

*Cost and risk:*
- `cumulus.glsl` and `cumulus.slang` line for line; the march cases change.
- Widening changes cluster footprints and `cumulusMassToSun` estimates (`cumulus.glsl:361-392`).
- GPU cost is neutral or lower if fine bumps are culled on giants.
- Tune by eye after A1.

*Sizing and fluffiness check (2026-12-03; estimates from the code, plus measurements run on a software Vulkan device in a temporary test, not kept: llvmpipe, Mesa 25.2.8, the anvils fixture's 40-block grid, High, worldTime 9000, Anvils 0, synthetic cluster fields). Design note: `docs/superpowers/specs/2026-12-03-afterglow-cumulus-giants-design.md`.*
- **Scale amplitudes are inverted on giants.** The clouds are level sets of a noise sum, so an outline dimension D implies amplitude ∝ size^H with H = 2 − D (Cb D 1.18 → H 0.82; cumulus 1.35 → H 0.65). The noise's spread is about 0.13 and the cellular octaves' about 0.15, so on a giant the estimated spreads per scale are: mass (16 billows) 0.052, lobes (8) 0.026, columns (4) 0.033, billows (1) 0.020, bumps (½, ¼, ⅛) 0.072, 0.036, 0.018 (puff 0.15 × 1.6). For Cb the half-billow bumps should be about 0.003 against the mass's 0.052: here they are about 24× too strong, stronger than the mass itself. That is the foam. **On puffs it is the other way:** billows 0.13 against bumps 0.045, 0.023, 0.011, where H 0.65 expects 0.083, 0.053, 0.034, so puffs are smoother than real cumulus at small scales.
- **A giant's large shapes are averaged into low contrast:** body = 0.4 mass + 0.2 lobes + 0.25 column + 0.15 billows has a spread of about 0.53 of one noise's, so the cover decides almost all of the fill.
- **Measured fill of the lone giant** (`ClusterField.LONE_GIANT`; footprint = the 2,521 grid points where the cluster map puts any giant, about 4 km²). Points of density over 0.05, as a share of the footprint, by height as a share of the tropopause (2,700 blocks):

  | Day | Cloud Coverage × type | 0.05 | 0.1 | 0.2 | 0.3 | 0.4 | 0.5 | 0.6 | 0.7 |
  |---|---|---|---|---|---|---|---|---|---|
  | the test's own day (Variety Mild) | 0.36 | 1.9 % | 1.8 % | 1.4 % | 0 | 0.1 % | 0 | 0 | 0 |
  | Weather Variety 0 | 1.0 | 34 % | 33 % | 22 % | 16 % | 10 % | 4.4 % | 0.6 % | 0 |
  | Fair (locked) | 1.0 | 34 % | 33 % | 22 % | 16 % | 10 % | 4.4 % | 0.6 % | 0 |
  | Building (locked) | 1.04 | 36 % | 35 % | 25 % | 18 % | 11 % | 5.1 % | 0.9 % | 0 |
  | Unsettled (locked) | 1.24 | 45 % | 43 % | 34 % | 29 % | 19 % | 9.6 % | 3.6 % | 0.4 % |

  So at ordinary coverage the giant is a cone: as an equivalent disc about 1,300 blocks across at its base, 900 at 800 blocks up, 470 at 1,350, gone by about 1,700 (0.6–0.65 of the tropopause), though its top is drawn to 1.06 of it (2,860). About 0.8 as wide as it is tall, measured at its base: wider than the report's 3–4 : 1 estimate, but it tapers to a spire and never reaches the tropopause, which is why the anvils float (C3, C4). **Correction:** giants are *not* born in any weather. Births of towers scale with Tower Amount × the type's towers (`agCumulus.y`: 0 on Clear, High fluff, Grey sheet and Overcast; 0.3 Hazy; 0.5 Fair; up to 2 Building in the afternoon). The near-empty case is therefore a giant born earlier that outlives a change to a low-coverage type, or Hazy's (coverage 0.6 with some towers), and the synthetic test field, which puts a giant on any day.
- **Measured puff spacing** (`PUFFS`, a temporary field: every cell a puff of cover 0.8; the columns' cloud seen from below, components of 2 points and more, 8-connected; grid 5,120 × 2,560 blocks): at coverage 1 (Variety 0, Fair) the projected cover is 0.49, 50 clouds, nearest neighbours 310 blocks apart, equivalent diameter 405; Building 0.52, 313, 498; Unsettled 0.66, 449, 802 (merged into banks); the test's own day (0.36) 0.11, 173, 90. Real shallow cumulus sit about 2.8 boundary-layer depths apart, about 350 blocks here: **spacing is about right at ordinary coverage** (the expectation of 2–4× too close was wrong), and about 2× too close on a sparse day, where real clouds shrink but stay as far apart. The puffs are only about 30 blocks deep (cloud over 0.05 at 11, 22 and 32 blocks up), so a 400-block puff has depth/chord 0.08 against the real 0.25–2: **puffs are too flat**, not too closely packed. Caveats: 40-block grid, the grid's edge cuts components, nearest-neighbour distances of merged clumps.
- Next: the design note's stage 1 (giants' amplitudes and cover), then puff depth.

#### Medium priority

**C4. Turn the anvil the right way up, and taper it.**
- **What to change.** Make the slab's top a hard, flat cut at the tropopause. Move fibres and raggedness to the underside and the downwind edge, and thin the slab toward its far end. Optionally add an overshooting dome a few hundred blocks wide (scaled from 1–10 km), standing about 0.05–0.1 × tropopause above the anvil over strong giants.
- **Why.** Stull's flat top, photo 4545's level top edge and frayed far end, and Bedka et al.'s overshooting tops.
- **Done (2026-12-03, llvmpipe only), except the overshooting dome:** a flat lid fading over the top hundredth of the tropopause, a ragged underside from 0.9 to 0.98 of it (lower where thick, raised toward the thin edges, moved by the fibres). Test: `CloudMarchDeviceTest.anvilsFadeAtTheirEdgesAndLieFlatOnTop`. The WMO atlas: the upper part "nearly always flattened", spreading as an anvil or plume, a half anvil in strong shear; the NASA AMU anvil report (Phase I, 2000) measures anvils to the edge of their opaque part, with a transparent edge beyond.
- **Payoff.** Medium (far storms only).
- **Cost.** Small: `cumulus.glsl:477-531` and its Slang copy, plus the `anvils.slang` fixture's asserts (`CloudMarchDeviceTest.anvilsSpreadDownwindOfTallGiants`).

**C5. Add rain shafts, virga and pannus under raining clusters and giants.**
- **What to change.** Add a density column below the base where the cluster map says a giant or a raining cluster sits. It should be grey, diffuse and slanted downwind, as rain falls downwind of the updraft (Stull), at a few hundred blocks radius (scaled from 5–10 km). Make it virga (ending above the ground) under the anvil, and add ragged fractus just below the base in rain.
- **Why.** These are the most visible storm features at game range. Ns is defined by falling rain, and capillatus "frequently produces very distinct virga".
- **Payoff.** High on storm days, which are a minority of time.
- **Cost.**
  - Option 1, in the march: GLSL and Slang, new device cases, and more steps below the base.
  - Option 2, in the deferred fog: GLSL-only if kept out of the files the march copies. It reads the cluster map along the view ray below the base.
  - GPU cost: moderate.

**C6. Measure, then move, the near-cloud peak to early afternoon.**
- **What to change.** Using A2's time-lapse, measure visible near cover against the hour. If it peaks before noon, move the arc's maximum to about 12:00–14:00. Keep the afternoon near amount near noon's instead of 0.35, and collapse toward late afternoon and evening, as the evening collapse already does.
- **Why.** At ARM SGP, cloud fraction peaks at 12–14 h. The WMO says fair-weather cumulus fade by late afternoon or early evening.
- **Payoff.** Medium. Afternoon is when many players look at the sky.
- **Cost.** Small, GLSL-only (`clusters.glsl:99-131`) with `BuiltinPackTest` asserts. Interacts with lifetimes of 5–10 game hours, so the fix may be partly in lifetimes.

**C7. Make near fair-weather puffs heaps, not sheared pancakes.**
- **What to change.** For puffs (not towers), reduce the downwind lean of 0.3 blocks per block up (`cumulus.glsl:611-613`) and the trailing wear (`771-785`). Give them a rounded top with depth/width toward 0.3–1, not long thin slabs.
- **Why.** Humilis are "small flat lumps" but still heaps, with depth/chord mostly 0.25–2. weather-2-fair shows elongated slabs with hard upper rims overhead. No tilt-versus-shear figure was found, so the lean value itself is unsourced either way.
- **Payoff.** Medium (the overhead view on Fair days).
- **Cost.** GLSL and Slang, small.

**C8. Make lighting angle-aware: sharper forward lobe, view-dependent powder.**
- **What to change.**
  - Add a sharper single-scatter forward lobe (g about 0.8–0.85, or HG plus Draine) for the first octave only, keeping later octaves broad.
  - Weight powder by how close the view is to the light direction, as Schneider describes, instead of applying it everywhere.
- **Why.** Silver linings come from thin edges and need a strong forward peak. Multiple scattering lowers the effective g. P1 shows no dark rims on side-lit lobes.
- **Payoff.** Medium: brighter rims around the sun, less dirty side-lit edges.
- **Cost.** Small: `march.glsl:121-137` and `sky.glsl:65-67` plus their Slang copies.

**C9. Give haze a weather-dependent, visible role on clouds.**
- **What to change.** After A1, check whether the formula's roughly 13 km visual range per unit FogDensity is what the game shows. Then make Hazy visibly hazier (distant bases fading toward a yellowish-white horizon) and post-rain air visibly clearer (crisp, blue far clouds).
- **Why.** The WMO's haze colours, the visibility range of the CIMO guide, and the fact that Hazy is indistinguishable today.
- **Cost.** Small: `march.glsl:165-192` (with its Slang copy) and the type table in `shaders.properties`.

#### Low priority, or deliberate departures

**C10. Power-law sizes and cloud streets.**
- **What to change.** Draw cluster sizes from a power law (exponent about −1.7) within each band rather than three bins. Modulate birth probability with wind-aligned rolls at about 3 boundary-layer depths (scaled), on fair days with wind.
- **Payoff.** Moderate on Fair days.
- **Cost.** Births are GLSL-only in the keeper (`clusters.glsl:183-217, 245-256`). A per-cluster size the body reads needs Slang.

**C11. Mid and high texture: altocumulus and cirrocumulus patches.**
- **What to change.** Add element-sized patches to the high layer for High Fluff: under 1° without shading for Cc, 1–5° with shading for Ac. Optionally add lenticular stacks over mountains.
- **Cost.** Cheap, because `high.glsl` is GLSL-only and outside the march.

**C12. Cloud rays and low-sun shadows.**
- **What to change.** Feed `cloudShadowAt` into the volumetric light to get shadow rays and crepuscular rays, and keep cloud shadows below 20° sun with longer softening.
- **Cost.** A per-step cloud read in the volumetric loop is expensive on GPU and was not measured.

**C13. Accessory clouds: pileus, mammatus, arcus and wall clouds.**
- **Why low.** These are striking but rare or transient (pileus "very transient"; mammatus sizes unsourced because Schultz et al. 2006 was unreachable).

**C14. Turret pulses.**
- **What to change.** Replace the smooth envelope plus continuous boil on growing towers with discrete turrets rising at about 1–2 blocks/s and fading within a few minutes.
- **Why low.** Only worth it once motion has been watched on a GPU.

**C15. Water reflections of Cumulus.**
- **What to change.** Light the reflections with the same lighting rather than a fixed base light (`clouds.glsl:132-169`).
- **Why low.** A small visual payoff.

These departures from reality are deliberate and should stay unless the goal changes:

- **Scale.** The 5–10× compression (low base, small puffs, near giants, a tropopause at about 2,700 blocks) is a game-scale choice.
- **Curvature.** The 60,000-block planet radius brings a low layer to the horizon.
- **Clear Sun.** The rule keeps the low sun clear of far clusters (`clusters.glsl:155-177`).
- **Climate.** The sunny-biased type weights do not follow a temperate climate.
- **Lifetimes.** Cluster lifetimes are in real minutes against a 20-minute day.

## Conclusion

Two of the fixes concern what the clouds are made of: light and layers. The Cumulus modelling has gone further on structure (clusters, giants, shelves, anvils, wisps) than on the light that makes any of it read as cloud. A cloud's base is lit mostly by light that has already scattered many times, and today's march lets too little of it through. Stratiform weather is also simply missing, so nearly a fifth of the days the weather plan rolls, plus every rainy spell, cannot look like what they are called. Both fixes are cheaper than more structure. C1 is a few lines in a file and its Slang copy. C2 can be GLSL-only and style-independent, so it would reach Blocky players as well.

The second takeaway concerns method. Every judgement here rests on sky-only llvmpipe frames with a stand-in backdrop. The straight-line artefacts, the hazy-day rectangles and the near-black twilight silhouettes may each be partly test artefacts or bugs rather than modelling errors. Rendering against the pack's own sky and tone map, and looking once on a GPU in the game, should come before any value in this list is tuned. The realism spec's rule of researching real clouds first worked here: the sources gave concrete targets (lit:shade 1.5–3, Cb aspect ratio about 1, a 12–14 h cover peak, a flat smooth anvil top). Matching the frames to those targets now needs a picture pipeline the targets can be checked against.
