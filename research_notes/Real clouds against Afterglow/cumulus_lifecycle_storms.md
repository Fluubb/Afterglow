# Cumulus life cycle, cumulonimbus anvils and storm features: figures and sources (gaps of `cumulus_family_shapes.md`)

Scope: what the earlier note (`cumulus_family_shapes.md`) left open: anvils, overshooting tops, mammatus, life cycle
and rise rates, aspect ratios, supplementary features, the mediocris/fractus/capillatus definitions, and distance.
1 block = 1 m; the game shows 12-16 km.

How this was researched (read this before trusting a line):
- WMO Cloud Atlas definitions for mediocris and fractus were returned as quotes by a summarising fetch tool; the
  capillatus definition was read directly from the atlas page's HTML with curl (verbatim).
- Stull, *Practical Meteorology* (UBC, CC BY-NC-SA), chapters 6, 14 and 15 were downloaded as PDFs and read as text
  (pdftotext); quotations from it are verbatim.
- Bedka et al. 2010 (overshooting tops) and the NASA Applied Meteorology Unit anvil report were downloaded and read
  as text.
- Several numbers come only from search-engine summaries of papers that could not be opened (marked "via search
  summary"). Schultz et al. 2006 (mammatus) again failed (HTML error page instead of the PDF, from two hosts); Romps et
  al. 2019 life-cycle PDF returned HTTP 503. Their figures are NOT given from the papers themselves.
- **Photographs actually inspected** (downloaded from the WMO atlas and opened): 4545 (Cb capillatus incus, sheared
  anvil, Florida), 4767 (Cb capillatus incus with mamma), 5050 (Cb with arcus), 4770 (Cb calvus with pileus), 5566
  (Cb praecipitatio, murus, flumen). Descriptions are under each section. No other photograph was inspected.
- Lines under "Inferences" are my own arithmetic or judgement, not sourced.

---

## 1. Anvils (incus): thickness, height, downwind reach, top and underside, overshooting tops, persistence

### Takeaway
An anvil's top sits at the storm's equilibrium level, usually near the tropopause (roughly 10-15 km in mid-latitude
summer); it spreads under the upper winds into a sheet that can be 100 km wide and 300 km long, typically streaming
about two hours' worth of upper wind downwind (anvils lasting 1-3 h). Satellite radar puts the modal thickness of big
(MCS) anvils at about 4-5 km. Overshooting tops are domes 1-10 km (up to 12 km) across standing about 0.7-2 km
above the anvil (up to 5 km above the tropopause in the most severe storms); a top lasting more than 10 min marks a
strong updraft. After the storm, the anvil drifts on as thick cirrostratus/altostratus.

### Cited Findings
- Capillatus (verbatim): "Cumulonimbus where the upper portion has cirriform parts of clearly fibrous or striated
  structure, frequently in the shape of an anvil (Cumulonimbus capillatus incus), a plume or a vast disorderly mass of
  hair. In very cold air masses, the fibrous structure often extends virtually throughout the cloud." It "is usually
  accompanied by a shower or by a thunderstorm, often with wind squalls and sometimes with hail; it frequently produces
  very distinct virga." — [WMO, Cumulonimbus capillatus](https://cloudatlas.wmo.int/en/species-cumulonimbus-capillatus-cb-cap.html)
- Calvus vs capillatus in practice: a top "just starting to spread out into an anvil and does not yet have a fibrous or
  streaky appearance" is calvus; "a larger anvil that looks strongly glaciated (i.e., has a fibrous appearance
  associated with ice-crystal clouds)" is capillatus. — [Stull, Practical Meteorology ch. 14, p. 483](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- A mature thunderstorm "looks like a mushroom or anvil with a relatively large-diameter flat top. The simplest
  thunderstorm ... has a nearly vertical stem of diameter roughly equal to its depth (of order 10 to 15 km)." The anvil
  "extends furthest in a direction as blown by the upper-tropospheric winds." — [Stull ch. 14, p. 481](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- "Thunderstorm cloud-base is at the LCL, and thunderstorm anvil top is at the EL"; the EL "is frequently near (or
  just above) the tropopause". — [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Weak shear: "the anvil cloud in weak thunderstorms can be symmetrical, looking like a mushroom cap"; strong winds
  aloft: ice crystals "spread out asymmetrically ... in an anvil that can be 100 km wide (crosswind) and 300 km long
  (downwind)." — [Stull ch. 14, p. 485](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Plan shape by shear: little/no shear roughly circular from above; moderate shear elliptical; strong to very strong
  shear U- or V-shaped and extending far downwind. Upper winds range from below 10 km/h (stable high pressure) to over
  200-250 km/h under a jet. — [severe-weather.eu, back-sheared anvil](https://www.severe-weather.eu/learnweather/severe-weather-theory/back-sheared-anvil-updraft-strength-versus-wind-shear-mk)
- Downwind reach vs wind (Florida, 17 cases, GOES visible, preliminary): transport distance from the parent storm to
  the edge of the opaque anvil fits `distance (nm) = 2.2193 × wind (kt) − 4.771`, R² = 0.93, wind averaged over
  300-150 hPa (about 9-14 km); distances in the graph reach ~180 nm. Transport lifetimes ≥ 2 h when the 300-150 hPa
  dew-point depression is < 10 °F, < 2 h when > 10 °F; anvils in 10-20 °F air lasted 1-2 h, in 5-10 °F air 2-3 h. No
  relationship with wind direction (except that it sets the direction of spread). — [NASA AMU, Anvil Forecast Tool
  phase I report](https://kscweather.ksc.nasa.gov/amu/files/final-reports/anvil-phase1.pdf)
- The same report: long anvils also come from mesoscale convective systems that "can last for hours"; launch rules
  treat detached anvils as hazardous until 3 h after detaching (operational rule, not a physical lifetime). —
  [NASA AMU anvil phase I](https://kscweather.ksc.nasa.gov/amu/files/final-reports/anvil-phase1.pdf)
- Thickness: CloudSat radar gives a modal MCS anvil thickness of about 4-5 km (Yuan & Houze 2010); anvils mostly lie
  within 1.5-2 times the rain area's equivalent radius (up to ~5 times over the warm pool). TRMM radar gives a mean of
  ~2.7 km but underestimates anvil tops by ~5 km against CloudSat. Detrainment layers at 6-8 km and above 10 km in
  the tropics (Deng et al. 2016). — via search summary of [Yuan & Houze 2010 (NASA ESPO)](https://espo.nasa.gov/atom/node/30056)
  and [Li & Schumacher / Deng et al. (NASA ESPO)](https://espo.nasa.gov/camp2ex/node/43341)
- Overshooting tops: airborne lidar showed some reach "up to 2 km above the surrounding anvil cloud" (Heymsfield et
  al. 1991); TRMM gives a global mean overshoot of 0.67 km (Liu & Zipser 2005); diameters 1-10 km (Fujita 1992), the
  largest of 450 storms 12 km; a 6.5 K IR difference implies ~0.7-0.9 km above the anvil; a CloudSat/CALIPSO example
  ~8 km across peaking ~1.2 km above the tropopause and anvil. — [Bedka et al. 2010, JAMC](https://www.ssec.wisc.edu/~jasono/papers/bedka_jamc_feb2010.pdf)
- "The most severe thunderstorms have tops that can penetrate up to 5 km above the tropopause" (EL above the
  tropopause plus inertial overshoot); "Storms that have overshooting tops are often more violent and turbulent." —
  [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Overshooting-top lifetime: persisting > 10 min signals a strong updraft and likely severe weather (NSSL); brief
  repeated protrusions lasting a few minutes mark pulsing weaker storms; in weaker storms they look wispy. —
  [Wikipedia, Overshooting top (citing NSSL, NWS JetStream)](https://en.wikipedia.org/wiki/Overshooting_top)
- Above-anvil cirrus plumes form downstream of the overshooting updraft; 73 % of significant US severe reports came
  from storms with them (Bedka et al. 2018). — [Wikipedia, Overshooting top](https://en.wikipedia.org/wiki/Overshooting_top)
- Back-sheared anvil: spreads upwind against strong winds aloft; "the leading edge of such an anvil will be sharp and
  thick"; the stronger the updraft, the further upwind (no distance given). — [severe-weather.eu](https://www.severe-weather.eu/learnweather/severe-weather-theory/back-sheared-anvil-updraft-strength-versus-wind-shear-mk)
- After the storm (anvil-debris stage): "all that remains ... is the anvil and associated virga ... No precipitation
  reaches the ground. The anvil remnant is not very turbulent, and drifts downwind as a thick cirrostratus or
  altostratus cloud as it gradually disappears." — [Stull ch. 14, p. 485](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Merged anvils: an MCS cloud shield ≥ 350 km across lasting 6-12 h is a mesoscale convective complex. — [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- For a person overtaken by a storm the sequence is "cirrus anvil clouds, mammatus clouds (if any), gust front (& arc
  cloud, if any), rain, hail (if any), tornado (if any), and rapid clearing". — [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)

### Photograph inspected: atlas 4545, Cumulonimbus capillatus incus (H. B. Bluestein, Sanibel Island, Florida, 1971, morning, looking south)
[image](https://cloudatlas.wmo.int/images/compressed/4545_main_cumulonimbus-capillatus-incus_clouds.jpg). A distant
maritime Cb sits just above the sea horizon. Its cauliflower head (left) is small in the frame; from it a **thin, flat,
bright sheet** runs right for about three times the head's width. The sheet's top edge is almost straight and level;
its underside is a little uneven; toward its far end it thins and frays into fibrous streaks that fade into the blue.
The sheet is only a few percent as thick as it is long in the picture. A second, smaller Cb (right) has its own short
anvil leaning the same way. The caption says the anvil "is shearing off the mother cloud", that two cirriform patches
are "the remains of past convective towers of which the lower portions have evaporated and the upper portions turned
to ice and blown downwind", and that several pulses within one long anvil occur more often over tropical water than
over land. Low-level flow was light south-westerly, upper flow easterly (so the anvil sheared opposite to the low
wind). Thin cirrus streaks cross the deep blue sky above.

### Inferences
- Anvil reach ≈ upper wind × ~2 h: 20 m/s (39 kt) gives ~82 nm ≈ 150 km; even 10 m/s gives ~70 km. So within the
  game's 12-16 km view an anvil almost never shows its downwind end; from below a big storm the anvil covers the whole
  downwind sky. The game's anvil (a slab ~0.1 × tropopause height deep, reaching 0.9 cell upwind of the giant's
  centre) is far shorter than real ones, which is acceptable only because the view is short.
- Thickness: 4-5 km is the mode for MCS anvils; a single storm's anvil near its edge is thinner (photo 4545 shows a
  sheet thin against its length). An anvil whose thickness tapers from several km at the head to well under 1 km at
  the downwind edge fits both.
- Overshooting dome ≈ 1-10 km wide, ~1-2 km high above the anvil, with an IR-cold, crisp top while the updraft is
  strong; lasting tens of minutes in severe storms, a few minutes in pulsing ones.
- The atlas photo and Stull's description agree on a flat, level top; the fibrous texture belongs to the far edges
  and the underside (virga), not the top.

### Gaps
- No sourced figure for the height of the anvil base above ground (only that the top is at the EL and thick layers lie
  above the freezing level); no source for "anvil base at 7-9 km" style figures.
- No source on the smoothness of the anvil's top surface beyond "flat" (Stull) and the photo.
- Orphan anvils as a named phenomenon: only Stull's "anvil-debris stage" and the "detached anvil" of the NASA report;
  no physical lifetime beyond 1-3 h transport lifetimes.
- How an anvil looks from 50-100 km away was not found in a source (photo 4545 is a distant view, distance unstated).

---

## 2. Mammatus

### Takeaway
Mamma hang most often under the projecting part of the anvil, less often under the cloud base. Lobes are commonly
quoted as 1-3 km across and about 0.5 km deep, a lobe lasting ~10 min and a field 15 min to a few hours, but these
figures come from an uncited encyclopedia line (the review by Schultz et al. 2006 was again unreachable). They are not
tied to storm severity.

### Cited Findings
- Atlas: mamma are "observed frequently on the base of the projecting portion of the anvil, less frequently on the
  base of the cloud." — [WMO, Cb supplementary features](https://cloudatlas.wmo.int/en/supplementary-features-and-accessory-clouds-cumulonimbus.html)
- "Mammatus clouds look like sacks or protuberances hanging from the bottom of layered clouds, and are sometimes found
  on the underside of thunderstorm anvils ... No correlation exists between the presence of mammatus clouds and the
  intensity of thunderstorms"; formed by static instability at anvil base (IR cooling of the cloudy lobes, or
  cloud-base detrainment/evaporative cooling); "likelihood is greatest when the air just under the anvil is very warm
  and dry." Between lobes is upward return flow of clear air. — [Stull ch. 14, p. 485](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Sizes and lifetimes (uncited in the article): lobe diameters averaging 1-3 km, lengths averaging ~0.5 km; a lobe
  lasts ~10 min, a cluster 15 min to a few hours; can extend hundreds of miles. — [Wikipedia, Mammatus cloud](https://en.wikipedia.org/wiki/Mammatus_cloud)
- Schultz et al. 2006 (JAS 63, 2409-2435) state that mammatus are most commonly seen under Cb anvils, can reach
  deeply into the sub-cloud air, and that theories remain untested "because of the small distance scales and short
  time scales". — via search summary of [Bristol research portal](https://research-information.bris.ac.uk/en/publications/the-mysteries-of-mammatus-clouds-observations-and-formation-mecha/)

### Photograph inspected: atlas 4767, Cumulonimbus capillatus incus with mamma ([image](https://cloudatlas.wmo.int/images/compressed/4767_main_cumulonimbus-capillatus-incus-mamma_clouds.JPG))
Taken from an airport apron; the anvil fills the upper two thirds of the frame. Its outer edge against the blue is
soft, puffy-fibrous and bright white. The mamma form a **band across the middle of the underside**, not the whole
base: a row of rounded pouches, each roughly as wide as it is deep, of mixed sizes, some single, some merged into
lumpy rolls. Their lower, sun-facing sides are bright white; the upper parts and the gaps between them are mid-grey;
so each lobe reads as a lit bulb with a shadowed collar. Behind the band (toward the storm, right) the base becomes a
smooth, darker grey sheet without lobes, and darker rain-grey sky lies under it to the right. Sun from the left/low.

### Inferences
- Render mammatus as a patch (not the whole underside) a few km behind the anvil's leading edge, of lobes ~1-3 km wide
  and ~0.5 km deep, lit strongly from below at low sun (the photo's look) and much flatter in contrast at high sun
  (not sourced; the photo shows only one sun angle).

### Gaps
- Schultz et al. 2006 figures (lobe width/depth distributions, lifetimes) not read; the commonly quoted 1-3 km /
  0.5 km / 10 min are unsourced in the place found.

---

## 3. Life cycle and motion: lifetimes, rise rates, pulses, growth to Cb, decay

### Takeaway
Single cumulus turrets come and go within about 10 minutes; an average cumulus lives about 20 minutes (old
photogrammetry); a thermal's lifetime is comparable to 5 min. A Cb cell lives 30-60 min, from towering cumulus through
mature to dissipating, and its 15-minute shower covers 5-10 km radius; storms propagate by daughter cells. Turrets rise
at roughly 2-13 m/s, deep-convection tops often above 10 m/s. Observed shallow cumulus behave more like a sequence of
bubbles than steady plumes.

### Cited Findings
- Thunderstorm cell (Byers-Braham) is "of order 10 km in diameter and 10 km thickness (i.e., its aspect ratio =
  depth/width = 1)"; stages towering-cumulus (only updraft, no anvil, no rain), mature (anvil, up- and downdrafts,
  heavy rain), dissipating (downdrafts, rain, large glaciated anvil); "Each individual cell lasts about 30 to 60 min."
  — [Stull ch. 14, p. 485](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Airmass storms: lifetime as a cell, 30-60 min; each gives "a short-duration (15 minutes) rain shower of moderate to
  heavy intensity that covers an area of roughly 5 - 10 km radius"; scattered "analogous to mushrooms in a meadow",
  often in late afternoon; outflow triggers daughter storms (propagation). Most North American storms are multicell. —
  [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Flanking line: cumuliform band rising from Cu mediocris furthest from the storm to Cu congestus near the main
  updraft. — [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Turret rise: one turret reached 10 km AGL at 8 m/s (stereo photogrammetry + radar, Kanto); multi-turret Cb growth
  rates rose through the life cycle from 2 to 13 m/s; stereo cameras over Miami see deep convection ascending > 10 m/s;
  updrafts 1 to > 10 m/s (ARM). — via search summaries of [SOLA, Kobayashi et al.](https://www.jstage.jst.go.jp/article/sola/7/0/7_0_125/_article/-char/en),
  [J. Atmos. Electricity 32](https://www.jstage.jst.go.jp/article/jae/32/1/32_13/_article/-char/en),
  [AGU 2013 abstract](https://ui.adsabs.harvard.edu/abs/2013AGUFM.A11E0096O), [ARM feature](https://arm.gov/news/features/post/53490)
- An entire cumulus turret can appear and dissipate within a 10-minute interval (Orville 1961, Arizona
  photogrammetry); the average cumulus lifetime is around 20 minutes (Anderson 1960, MIT thesis on congestus);
  successive turrets rise through the remnants of earlier ones. — via search summaries of
  [Orville 1961, Photogrammetric Engineering](https://asprs.org/wp-content/uploads/pers/1961journal/dec/1961_dec_787-791.pdf)
  and [Anderson 1960, MIT](https://dspace.mit.edu/bitstream/1721.1/58153/2/32772600-MIT.pdf) (neither PDF opened)
- Radar's 5-min sampling "is comparable to the lifetime of a cumulus thermal". Stereo array: 6 cameras, 500 m baseline
  pairs, reconstruction of a 6 × 6 × 6 km cube at 50 m and 20 s. — via search summary of [Romps & Öktem 2018, BAMS](https://www.romps.berkeley.edu/papers/pubdata/2018/bams/18bams.pdf)
- Hundreds of Oklahoma shallow cumulus (stereo cameras, Doppler lidar, LES) are intermediate between active and
  forced and "behave more like bubbles than plumes". — via search summary of [Romps et al. 2021, JAS](https://www.romps.berkeley.edu/papers/pubdata/2019/lifecycle/19lifecycle.pdf)
- LES trade cumulus (25 m grid, six clouds of various top heights) evolve from a growth stage to a mature stage with
  net downward mass transport. — via search summary of [Zhao & Austin 2005 Part II](https://www.bohrium.com/paper-details/life-cycle-of-numerically-simulated-shallow-cumulus-clouds-part-ii-mixing-dynamics/812275318478864384-152)
- Fair weather cumulus at SGP: cloud fraction rises fast in the morning, peaks 12-14 CST, then falls; bases rise all
  day; tops rise through the morning then stay or fall; chords grow 10-12 CST then stay constant, tracking the mixed
  layer. — [Berg et al. 2006, ARM proceedings](https://arm.gov/publications/proceedings/conf16/extended_abs/berg_lk.pdf)
- Decay: fractus are "ragged, shredded ... clouds that form and dissipate quickly"; in dry conditions with strong wind
  and strong heating, turbulence "shreds and tears apart the resulting cumulus clouds to make cumulus fractus." —
  [Stull ch. 6](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch06-clouds-v102b.pdf)
- Cb in decay leaves sheets of cirrus spissatus etc. (already in the earlier note); Stull's anvil-debris stage above.

### Inferences
- At 5 m/s a turret climbs 300 m a minute: a growing congestus visibly changes in seconds to minutes; at the game's
  1 block = 1 m a top rising 2-10 blocks per second is the right order. A cell going from congestus to mature Cb in
  tens of minutes (inside a 30-60 min life) is the real tempo, far faster than any day-scale cycle.
- "Bubbles, not plumes": a cloud's top should advance in pulses (one turret rising and fading within ~10 min, the next
  rising through its remains), not grow smoothly.

### Gaps
- Exact Zhao & Austin and Romps et al. lifetime distributions in minutes were not read (PDFs not reachable). The
  earlier note's "5 min to half an hour" (weak source) is consistent with Orville/Anderson's 10 and 20 min.
- No measured rise rate specifically for fair-weather humilis/mediocris (only "updrafts 1 to > 10 m/s").
- No sourced time scale for humilis → congestus growth on a given day.

---

## 4. Aspect ratios and top heights per species

### Takeaway
Stull gives an aspect ratio near one for cumuliform circulations (diameter ≈ top height above ground) and for a Cb
cell (10 km × 10 km); radar at SGP finds fair-weather cumulus depth/chord mostly 0.25-2. Humilis = small vertical
extent, mediocris = moderate with small protuberances, congestus = great, filling most of the troposphere.

### Cited Findings
- Mediocris (verbatim): "Cumulus of moderate vertical extent, with small protuberances and sproutings at their tops."
  "Cumulus mediocris generally produce no precipitation." — [WMO, Cumulus mediocris](https://cloudatlas.wmo.int/en/species-cumulus-mediocris-cu-med.html)
- Fractus (verbatim): "Small Cumulus with very ragged edges and with outlines continuously undergoing changes that are
  often rapid." — [WMO, Cumulus fractus](https://cloudatlas.wmo.int/en/species-cumulus-fractus-cu-fra.html)
- Stull's table: humilis "Cu of small vertical extent. Small flat lumps"; mediocris "medium size Cu"; congestus "very
  deep Cu filling most of troposphere, but still having crisp cauliflower top (i.e., no ice anvil). Often called
  Towering Cu (TCU)." — [Stull ch. 6](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch06-clouds-v102b.pdf)
- "The circulations that form cumuliform clouds have an aspect ratio of about one; namely, the ratio of cloud diameter
  to distance of cloud top above ground is roughly one." Bases "within 1 or 2 km of the ground"; tops "anywhere
  within the troposphere (or lower stratosphere for the strongest thunderstorms)". — [Stull ch. 6, §6.2.1](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch06-clouds-v102b.pdf)
- Stull's example lognormal cloud-size distribution has a dominant width of ~800 m with a long tail of large clouds
  (worked example, not a measurement). — [Stull ch. 6](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch06-clouds-v102b.pdf)
- Fair-weather cumulus aspect ratio (thickness / chord) at SGP, summers 2000-2004 (ARSCL radar): "Most of the observed
  values of aspect ratio were between 0.25 and 2"; aspect ratio falls through the day as clouds thin; chord lengths
  are exponentially distributed. — [Berg et al. 2006](https://arm.gov/publications/proceedings/conf16/extended_abs/berg_lk.pdf)
- Typical storm: 24 km diameter, ~12.2 km high (general average). — via search summary of [Britannica, Supercell storms](https://www.britannica.com/science/thunderstorm/Supercell-storms)

### Inferences
- Note the two meanings: Stull's ratio uses the top's height above ground (base + depth), Berg's the cloud's own
  depth. A humilis 1 km wide and 300 m deep has depth/chord 0.3 (Berg's low end); a mediocris ~1; a congestus several
  km deep on a 2-3 km base exceeds 2 (my estimates from the definitions, not measured per species).

### Gaps
- No sourced table of top heights per species for mid-latitude summer (beyond "humilis small", "congestus most of
  troposphere", Cb to the tropopause 10-15 km scale in Stull's figure).

---

## 5. Lean with wind shear

### Takeaway
Shear tilts the updraft and carries the ice top downwind; the downwind edge becomes an anvil or plume, the upwind
(back-sheared) edge is sharp and thick when the updraft is strong. Fractus result when shear turbulence tears cumulus.

### Cited Findings
- "Strong wind shear tilts the updraft and elongates the anvil downwind." — via search summary of
  [UBC ATSC 113, thunderstorm types](https://www.eoas.ubc.ca/courses/atsc113/flying/met_concepts/04-met_concepts/04a-Tstorm_types/index.html)
- Back-sheared anvil leading edge "sharp and thick". — [severe-weather.eu](https://www.severe-weather.eu/learnweather/severe-weather-theory/back-sheared-anvil-updraft-strength-versus-wind-shear-mk)
- Photo 4545 caption: tower remains "turned to ice and blown downwind" while the anvil shears off the mother cloud. —
  [WMO 4545](https://cloudatlas.wmo.int/images/compressed/4545_main_cumulonimbus-capillatus-incus_clouds.jpg)
- Rain falls downwind of the main updraft, with virga further downwind. — [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)

### Gaps
- No quantitative tilt angle versus shear was found for cumulus towers.

---

## 6. Supplementary features and accessory clouds

### Takeaway
Pileus (a smooth, layered, short-lived cap over a fast-rising tower), arcus/shelf cloud (smooth top, dark turbulent
underside, on the gust front), wall cloud (an isolated lowering under the rain-free base near the updraft), virga and
praecipitatio (rain curtains downwind of the updraft), pannus/scud (ragged shreds under the base) and tuba (funnel)
are the standard features. Of these, rain shafts/virga, pannus and the anvil matter most at the scale of a game sky;
pileus is striking but transient.

### Cited Findings
- Cb may show praecipitatio, virga, pannus, incus, mamma, arcus, tuba, pileus, velum, murus, cauda, flumen (atlas
  photos 4752, 4775, 4767, 4770, 5991, 5050, 5566, 4959, 5706). — [WMO, Cb supplementary features](https://cloudatlas.wmo.int/en/supplementary-features-and-accessory-clouds-cumulonimbus.html)
- Pileus "looks like a thin hat just above, or scarf around, the top of the rising cumulus clouds"; forms when a
  stable humid layer is pushed up by congestus towers; "very short lived, because the cloud towers quickly rise
  through the pileus and engulf them." Table: "a smooth thin cap, hood, or scarf above, or attached to, the top of
  rapidly rising cumulus towers. Very transient". Velum: "a thin cloud veil or sheet of large horizontal extent above
  or attached to Cu". Pannus: "ragged shreds, sometimes in a continuous layer, below a mother cloud and sometimes
  attached to it." — [Stull ch. 6](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch06-clouds-v102b.pdf)
- Arcus / shelf: forms "near the ground in boundary-layer air that is forced upward by undercutting cold air flowing
  out from the thunderstorm"; "Often the undersides of arc clouds are dark and turbulent-looking, while their tops are
  smooth. Not all gust fronts have arc clouds, particularly if the displaced air is dry." Connected to the storm it is
  a shelf cloud; gust fronts can move as fast as 35 m/s. — [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf);
  [Stull ch. 15](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch15-Thazards-v102.pdf)
- Wall cloud: "an isolated cylindrical lowering of the cloud base"; near the boundary of cold downdraft and warm
  inflow "under a somewhat rain-free cloud base"; in mesocyclones its rotation is visible by eye; non-rotating wall
  clouds also occur. Tail cloud and scud (Cu fractus) drawn into it. Under the updraft the base is darker; "the rainy
  region often looks not as dark and does not have a well-defined cloud base." — [Stull ch. 14](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch14-Tstorms-v102b.pdf)
- Capillatus "frequently produces very distinct virga". — [WMO, Cb capillatus](https://cloudatlas.wmo.int/en/species-cumulonimbus-capillatus-cb-cap.html)

### Photographs inspected
- **4770, Cb calvus pileus** ([image](https://cloudatlas.wmo.int/images/compressed/4770_main_cumulonimbus-calvus-pileus_clouds.JPG)):
  a brilliant cauliflower head against deep blue, with a **smooth, laminar cap of several stacked thin layers** (like a
  stack of plates) draped over its top and overhanging both sides by a fraction of the head's width. The cap is
  grey-white, smoother and less bright than the cauliflower, faintly striped along its length; turrets are pushing into
  its lower layers. The lower part of the cloud is in shade, grey-brown and lumpy.
- **5050, Cb with arcus** ([image](https://cloudatlas.wmo.int/images/compressed/5050_main_cumulonimbus-with-arcus_clouds-hydrometeors.jpg)):
  a shelf sweeping diagonally across the sky over a lake. Its upper/leading surface is smooth, pale grey and striated
  in long curving bands; under it, a tier of lumpy, billowed, lighter-grey rolls, and beneath that a dark blue-grey,
  ragged underside. A band of brighter sky shows under the shelf along the horizon (the light under the base). Matches
  Stull: smooth top, dark turbulent underside.
- **5566, Cb praecipitatio murus flumen** ([image](https://cloudatlas.wmo.int/images/compressed/5566_main_cumulonimbus-praecipitatio-murus-flumen_clouds-special-clouds-and-other-features.JPG)):
  a near-black, green-tinged storm base filling the frame over flat plains; at its middle a lowered, stepped, rounded
  mass (the wall cloud) hangs below the base; layered striations wrap the base; under the base a bright yellow-white
  band of light lies along the whole horizon. The contrast between the dark base and the lit horizon is far stronger
  than anything in the fair-weather photos.

### Inferences (worth rendering, at a game's 12-16 km)
- Rain shafts (praecipitatio) and virga under Cb and under the downwind anvil: large (5-10 km radius showers), seen
  from far away, and they set the storm's look; the most worth doing.
- Pannus under Cb and rainy bases: cheap, common, sells "wet".
- Pileus: spectacular but lives minutes; only worth it on fast-rising towers.
- Arcus/shelf, wall cloud, tuba: tied to gust fronts and supercells; local and rare in ordinary weather; lower
  priority.
- The bright band of horizon light under a dark storm base (seen in 5050 and 5566) is a lighting cue worth keeping:
  the sky beyond the storm's footprint is lit.

### Gaps
- Frequencies (how often each feature is seen) were not found.
- Velum, cauda, flumen, tuba sizes not found.

---

## 7. Distance: contrast loss, how many cumulus show to the horizon, fair-weather cover

### Takeaway
No fetched source gave contrast-versus-distance figures for clouds or a typical fair-weather cumulus cover in percent;
the SGP climatology gives timing (peak 12-14 CST) but its percentages are only in figures not read.

### Cited Findings
- SGP fair-weather cumulus cloud fraction rises quickly in the morning, peaks 12-14 CST, then decreases; values are in
  the paper's figures. — [Berg et al. 2006](https://arm.gov/publications/proceedings/conf16/extended_abs/berg_lk.pdf);
  [Berg & Kassianov 2008](https://www.pnnl.gov/publications/temporal-variability-fair-weather-cumulus-statistics-acrf-sgp-site)
- Aviation coverage categories: "Few" is 0 < coverage ≤ 2 oktas (≤ 25 %); the ceiling is the lowest layer ≥ 5 oktas.
  — [Stull ch. 6](https://www.eoas.ubc.ca/books/Practical_Meteorology/prmet102/Ch06-clouds-v102b.pdf)
- Distant views inspected: 4545 (distant Cb's base below the sea horizon, tops and anvil crisp and bright against deep
  blue); earlier note's 4766/5042 (hazy blue-grey bases, pale band beneath).

### Inferences
- The standard Koschmieder relation (contrast falls as exp(−βx), visual range ≈ 3.9/β) would make a cloud at
  16 km keep exp(−3.9·16/V) of its contrast: ~29 % at a visual range V = 50 km, ~54 % at 100 km. This formula was not
  fetched from a source this session; treat it as textbook background to verify.

### Gaps
- Typical fair-weather cumulus cover in percent; number of clouds visible to the horizon; measured contrast loss of
  distant cumulus. None found in fetched sources.
