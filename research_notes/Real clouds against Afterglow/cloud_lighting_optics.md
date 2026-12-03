# How real clouds are lit and coloured, seen from the ground

Scope: optical facts and visible phenomena of cumulus (and other clouds) for a ray-marched renderer with a
single-scatter sun term, a sky-light term, a "powder" term and multiple-scattering approximations.

Pictures inspected (downloaded and opened; "Ylin" = mean of a 7x7 patch, sRGB decoded to linear and weighted
Rec.709 — camera exposure, tone curve and probably a polariser make these only *relative, rough* indications, not
radiance measurements):
- P1 "Cumulus clouds in fair weather" (Wikimedia Commons, `Cumulus_clouds_in_fair_weather.jpeg`): sun high and
  behind/side of the camera, deep-blue zenith, cumulus mediocris above a plain.
- P2 "Cumulus congestus cloud" (Wikimedia Commons, `Cumulus_congestus_cloud.jpg`): late-afternoon sun from the
  left, towers in front of a lower grey layer.
- P3 "Silver lining" (Wikimedia Commons, `Silver_lining.jpg`): in fact a dark storm shelf/base over a bright
  horizon gap.
- P4 atoptics OPOD "Cloud shadows and colours" photo 1 (Kevin Radley, Parnell IL): sun behind a towering cumulus,
  bright rim, crepuscular shadows rising "above" the cloud
  (https://www.atoptics.co.uk/img/blog/cloud-shadows-and-colours-opod-1.png).

## Brightness and colour: why sunlit cumulus are white and bright, why bases are grey

### Takeaway
Cloud droplets (~10 µm) scatter all visible wavelengths almost equally and absorb almost nothing, and in an optically
thick cloud light is scattered many times, so sunlit sides are white and, in photographs, the brightest thing in the
sky after the sun; bases are grey because thick clouds reflect most light upward and transmit little, and their
shaded sides take a bluish cast from sky light. Thickness (optical depth), not darker "stuff", is the main reason.

### Cited Findings
- Droplets are ~10 µm or larger, much bigger than visible wavelengths, so all colours are scattered about equally
  (Mie, not Rayleigh); light is scattered many times between droplets that absorb visible light only weakly, so all
  wavelengths come back to the eye: white — [Hong Kong Observatory, Colours of Clouds](https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html)
- As a cloud thickens it reflects more sunlight and lets less through; little light reaches the base, so it looks
  grey; near the base droplets grow larger before rain, and "larger droplets scatter less and absorb more"; in a
  thick rain-bearing cloud most sunlight is reflected or absorbed before the base, so it looks grey or dark —
  [HKO](https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html)
- Bohren's framing: the brightness of clouds requires coming to grips with multiple scattering, scatterers lit by
  sunlight and by each other's scattered light (paper via DTIC) — [DTIC ADA275338](https://apps.dtic.mil/sti/pdfs/ADA275338.pdf)
- The shaded side's value is a combination of internal scattering and external sources, the blue sky light and light
  reflected from the ground — [Gurney Journey, What happens to light in clouds](https://gurneyjourney.blogspot.com/2017/11/what-happens-to-light-in-clouds.html) (artist's blog, not a physical source)
- Cloud colours include the blue of the surrounding sky, the darker interior, light from neighbouring clouds, sunlight
  through edges (silver lining) and colours from the ground; perceived colour also depends on what the cloud is seen
  against — [atoptics OPOD, Cloud shadows and colours](https://www.atoptics.co.uk/blog/cloud-shadows-and-colours-opod/)
- Reflectance of fair-weather cumulus drop distributions was computed for optical depths 0.1–100; asymptotic
  (thick-cloud) theory is accurate to better than 5 % once optical thickness exceeds ~2; single-scattering albedo and
  asymmetry factor enter through a similarity relationship (only their combination matters for thick clouds) —
  [Harsh & King 1993](https://webarchive.library.unt.edu/eot2008/20080916200406/http:/climate.gsfc.nasa.gov/publications/fulltext/Harsh_&_King_(1993).pdf); [King 1981](https://webarchive.library.unt.edu/eot2008/20080916200537/http:/climate.gsfc.nasa.gov/publications/fulltext/King_(1981).pdf)
- The sky's luminance range exceeds what a conventional camera captures (HDR needed for sky imaging) —
  [arXiv 1803.01071](https://arxiv.org/pdf/1803.01071v1.pdf)
- Photo measurements (relative, camera-processed; see caveat above):
  - P1: sunlit cloud top Ylin 0.83; base underside 0.54–0.55; deep-blue zenith sky 0.04; sky 30° up 0.33; horizon
    sky 0.47; distant low cumulus near the horizon 0.58. The base of a mediocris is darker than its lit top by only
    ~1.5x and still *brighter* than the blue sky around it at every height. Bases look grey-lavender (RGB ~193,195,
    210: slightly blue).
  - P2: sunlit tower 0.68 (warm, RGB 220,215,194 in late-afternoon light); shaded lower body 0.31 (neutral grey);
    sky 0.15; lower layer in shade 0.21 (blue-grey). Lit:shade ~2.2:1; the shaded body is still ~2x the blue sky.
  - P3: a storm base is visually far darker than the bright horizon gap below it (the gap is clipped in the photo);
    the base shows texture (lumps lit from the gap) — dark grey, slightly green-grey.
  - P4 (sun behind): rim 0.72, the body facing the camera 0.08, sky beside the sun 0.45 — the body is ~5x darker than
    the sky and ~9x darker than its own rim; the body is distinctly blue (RGB 57,82,121), lit only by sky light.

### Inferences
- For a renderer: with the sun at the viewer's back or side, a cumulus' shaded parts and base should usually stay at
  or above the brightness of the blue sky beside them (P1, P2); a base darker than the surrounding sky is the
  signature of thick clouds (congestus, cumulonimbus, overcast) or of a back-lit view (P4). Lit:shade ratios of
  roughly 1.5–3x for small/moderate cumulus seen frontally, and ~5–10x for back-lit towers, are what these
  (uncalibrated) pictures show.
- The shaded side's colour should come from sky light (blue) plus ground bounce (warm/green), with the internal
  multiply-scattered sunlight neutral; a pure grey shade without a sky term looks wrong.
- Since tau for cumulus is ~10–100 and asymptotic theory works above tau ~2, almost all of a cumulus' visible light
  (except edges) is multiply scattered; single-scatter-only marchers will make interiors and bases much too dark
  unless a multiple-scatter approximation lifts them.
- Warm tint on lit tops (P2) at late afternoon comes from the sunlight's colour after its air path, not from the cloud.

### Gaps
- I found no calibrated measurement (cd/m² or W m⁻² sr⁻¹) of cumulus base luminance against adjacent sky; sky-camera
  papers ([arXiv 1708.08995](https://arxiv.org/pdf/1708.08995)) compare luminance with optical thickness but give no
  usable base/sky ratios in what I read.
- The commonly quoted cloud optical constants (asymmetry g ≈ 0.85, single-scattering albedo ≈ 0.99999 in the visible,
  cumulus tau ~10–100) are standard textbook values but I did not retrieve a page stating them in this session; the
  King/Harsh papers above confirm the 0.1–100 tau range used for cumulus calculations, not g itself.
- Bohren's own text (Clouds in a Glass of Beer) was not retrieved; only secondary citations of it.

## Mie phase function features: forward peak, silver lining, glory, fogbow

### Takeaway
Cloud droplets scatter strongly forward; where the cloud is optically thin (edges, wisps) single/double forward
scattering makes a bright rim when the sun is behind the cloud (silver lining), while the thick body is dark. The
backward features (glory, fogbow) are real but only seen toward the antisolar point, usually below the horizon
for a ground observer.

### Cited Findings
- When a cloud is thin, as at its edge, sunlight is scattered by only one or two droplet encounters, and that forward
  scattering makes the bright rim; thicker parts scatter light many times and look dark; "cumulus clouds often have a
  silver lining when viewed against the light", not every cloud — [atoptics (old site) fz264](https://old.atoptics.co.uk/fz264.htm), [atoptics fz697](https://atoptics.co.uk/fz697.htm)
- With the sun behind a low cloud bank, the upper fringe glows from Mie forward scattering where the cloud is thin;
  white by day, more properly a "gold lining" at sunset — [atoptics fz697](https://atoptics.co.uk/fz697.htm)
- Glory: inner, brightest ring about 5° to 20° depending on droplet size; centred on the antisolar point (shadow of the
  observer's head), so usually below the horizon except at sunrise/sunset; ring count depends on droplet-size
  uniformity — [Wikipedia, Glory](https://en.wikipedia.org/wiki/Glory_(optical_phenomenon))
- Guerrilla (Schneider 2015) describes the forward scattering probability as "responsible for the silver lining in
  clouds" and models it with Henyey–Greenstein (1941), multiplied in at each light sample; "clouds are brighter around
  the sun" with it — [Schneider, Real-time Volumetric Cloudscapes of Horizon Zero Dawn, SIGGRAPH 2015 Advances](https://www.advances.realtimerendering.com/s2015/The%20Real-time%20Volumetric%20Cloudscapes%20of%20Horizon%20-%20Zero%20Dawn%20-%20ARTR.pdf) (graphics source)
- Bouthors et al. 2008 compute light transport from the lit cloud surface to each pixel separately per order of
  scattering (a "collector area"), at 2–10 fps for animated cumulus — [Bouthors et al., I3D 2008, INRIA page](https://evasion.inrialpes.fr/Publications/2008/BNMBC08); a 2006 companion paper on stratiform clouds models multiple anisotropic Mie scattering and shows glory/fogbow figures — [Bouthors, Neyret, Lefebvre 2006](https://diglib.eg.org/handle/10.2312/NPH.NPH06.041-050)
- Multiple scattering blurs fine angular features such as the glory — [Utah collection document](https://collections.lib.utah.edu/dl_files/16/50/1650168679fb388681ca8575d005fa6c2ba99809.pdf) (provenance unclear)
- P4 (inspected): the rim is a thin bright band, white-yellow (RGB ~225,221,207), only along edges where the sun is
  close behind, ~9x the body's luminance; parts of the outline farther from the sun's direction have no rim.

### Inferences
- A single HG lobe with g ~0.8 reproduces the rim only if the edge is optically thin along the sun ray; the rim
  should vanish where the sun-ray optical depth is large and where the angle to the sun is large. A dual-lobe phase
  (strong forward plus weaker back lobe) is a common graphics choice; the glory and fogbow can be ignored for a
  ground observer except at sunrise/sunset low clouds or when the camera is in or above cloud.
- Multiple scattering widens the effective phase function (lower effective g), so the multiple-scatter term should be
  less forward-peaked than the single-scatter term.

### Gaps
- Fogbow angle/width (~ the rainbow's 42° but broad and white) is not in the sources retrieved; atoptics' fogbow page
  was not fetched.
- I found no measured rim-to-body radiance ratio; the ~9x above is from one processed photograph.

## The "powder" / dark-edges effect: what is real

### Takeaway
"Powder" is Guerrilla's name for an approximation, not a measured cloud phenomenon: Schneider argues that points just
inside the sunlit surface collect less in-scattered light than deeper points, so sun-facing bulges' edges look darker
and crevices lighter, *when looking roughly along the sun's direction (sun behind the viewer)*. It is a game-industry
heuristic (he notes he found no literature for it); the physical basis is that multiple-scattered radiance builds up
over the first optical depths below a lit surface.

### Cited Findings
- Schneider: "If we compare a point inside of the cloud to one near the surface, the one inside would receive more in
  scattered light... This is extremely pronounced in round formations on clouds, so much so that the crevices appear
  to be lighter than the bulges and edges"; named "powdered sugar look" after a remark by Matt Wilson (Blue Sky);
  "film would brute-force it; in games we approximate"; "I am still looking for the Beer's-Powder approximation method
  in the ACM digital library and I haven't found anything mentioned with that name yet" — [Schneider 2015, slides 57–61](https://www.advances.realtimerendering.com/s2015/The%20Real-time%20Volumetric%20Cloudscapes%20of%20Horizon%20-%20Zero%20Dawn%20-%20ARTR.pdf)
- Schneider: "the powder sugar effect which produces the dark edges facing the light"; "this is a view dependent
  effect. We only see it where our view vector approaches the light vector" (i.e. sun behind the viewer); the full
  model is Beer's law + Henyey–Greenstein + powder + extra absorption to artificially darken rain clouds —
  [Schneider 2015, slides 62–68](https://www.advances.realtimerendering.com/s2015/The%20Real-time%20Volumetric%20Cloudscapes%20of%20Horizon%20-%20Zero%20Dawn%20-%20ARTR.pdf)
- Slide formula (as reported by secondary readers): Beer term exp(−d) times a "dark edges" term 1 − exp(−d·k);
  Guerrilla emphasised art-directability — [Blender Artists study](https://blenderartists.org/t/cloud-rendering-in-cycles-study-using-the-horizon-zero-dawns-volume-rendering-techniques/1392665); later talks: [Nubis 2017](https://advances.realtimerendering.com/s2017/Nubis%20-%20Authoring%20Realtime%20Volumetric%20Cloudscapes%20with%20the%20Decima%20Engine%20-%20Final%20.pdf), [Nubis Evolved 2022](https://advances.realtimerendering.com/s2022/SIGGRAPH2022-Advances-NubisEvolved-NoVideos.pdf)
- P1 (inspected, sun behind/side of the camera): the brightest cloud parts are the rounded tops and the bulges' faces;
  crevices between lobes are grey-lavender, darker than the bulges, not lighter. Outer edges of the sunlit lobes are
  as bright as their centres or nearly so; no obvious dark rim.

### Inferences
- What one sees in P1 is the ordinary shading of lumps (faces toward the sun bright, crevices shaded by neighbouring
  lobes and lit mainly by sky light) — not a powder darkening of edges. Treat powder as optional and subtle; if used,
  restrict it to views near the sun-to-viewer direction and keep the effect width at the first ~1–2 optical depths.
  Applying it everywhere darkens edges of side-lit clouds, which the photos don't support.
- "Light between lobes" / lighter crevices that Schneider describes is plausible from multiple scattering when the
  crevice is not shaded by a neighbour; when it is shaded (most crevices under a high sun), it is darker.

### Gaps
- No physical paper measuring an edge-darkening on sunlit cumulus faces was found; Bouthors 2008 full text was not
  readable here (HAL blocked the fetch), so its statements about lit-surface radiance profiles are not quoted.

## Sunrise, sunset and twilight colours on clouds

### Takeaway
Cloud colour at low sun is the sunlight's colour after its long air path; because the Earth is round, clouds at
different heights are lit at different times: low clouds redden just before ground sunset, high clouds turn deep red
after it against a darkening sky, and each loses the sun when the Earth's shadow reaches its height.

### Cited Findings
- At sunset sunlight crosses a thick layer of air and dust; Rayleigh scattering removes most blue, leaving
  red–orange, and clouds reflect it like a white sheet under a red spotlight — [HKO](https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html)
- Low clouds (stratus) turn red first, just before sunset; high clouds (cirrus) turn deep red shortly after sunset
  against a darkening sky; only high clouds stay deep red after sunset (HKO figures 7, 8) — [HKO](https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html)
- At dawn/dusk sunlight crosses about 40 times more air than at midday; twilight rays look orange/red —
  [Wikipedia, Crepuscular rays](https://en.wikipedia.org/wiki/Crepuscular_rays)
- Belt of Venus: a pink arch of reddened, backscattered sunlight about 10–20° above the antisolar horizon, above the
  dark band of the Earth's shadow which rises as twilight progresses; more vivid in winter, faded above a yellowish
  band in summer — [Wikipedia, Belt of Venus](https://en.wikipedia.org/wiki/Belt_of_Venus)
- Geometry (own calculation, not from a source): a point at height h stays in sunlight until the sun is depressed
  about √(2h/R) below the horizon (R = 6371 km, no refraction): h = 1.5 km → 1.2°, 3 km → 1.8°, 10 km → 3.2°. At
  15°/h (equinox, equator; slower at higher latitudes), that is ~5, ~7 and ~13 minutes after ground sunset. The lower
  few km of the tangent path are nearly opaque/reddening, which raises the shadow's edge and shortens these times.

### Inferences
- A renderer should colour cloud sunlight by the transmittance along the sun ray *from the cloud's own height*
  (not the ground's), so tops stay lit and red after the ground is in shadow; undersides of mid/high clouds light up
  pink/orange from below when the sun is below their base but above their horizon.
- After the cloud enters the Earth's shadow it is lit only by the twilight sky: grey-blue to grey-violet, and its
  contrast against the sky reverses (darker than the glow behind it in the west, close to the sky in the east).

### Gaps
- No measured fade times for cloud colour after sunset were found; the minutes above are geometry only.

## Shadows: on the ground, on other clouds, rays

### Takeaway
Cloud shadows on the ground are the cloud's own size (sun is far away) with a penumbra of roughly 9 m per km of
cloud-to-ground distance along the sun ray (sun's 0.53° disc), soft in practice because the cloud's edge itself is
diffuse. Towers cast shadows onto haze and lower layers, seen as dark rays; crepuscular rays need gaps and
scattering air, and appear to converge by perspective.

### Cited Findings
- A cloud's shadow is roughly its own size because the sun is far away — [U. Kentucky, Cloud shadow size](https://www.pa.uky.edu/sciworks/courses/light/cloud.htm)
- A cloud ~2 km away should give a shadow edge (penumbra) around 16 m, but it was not observed as a sharp edge; limb
  darkening makes penumbral light uneven — [PhysicsForums thread](https://www.physicsforums.com/threads/explaining-the-lack-of-a-visible-edge-in-shadows-of-clouds-over-the-sea.940564/post-5947630) (forum, low authority); penumbra light is non-uniform — [timeanddate](https://www.timeanddate.com/eclipse/penumbra-shadow.html)
- Own calculation: sun diameter 0.53° = 0.0093 rad → penumbra ≈ 9.3 m per km of slant distance; cloud base 1.5 km,
  sun at 60° elevation → slant 1.73 km → ~16 m, stretched on flat ground by 1/sin(elevation) to ~19 m; sun at 20°
  → slant 4.4 km → 41 m, ~120 m on the ground.
- Cloud-base height, gap size and sun–cloud geometry are significant factors in irradiance near cloud-shadow edges
  (pyranometer network study) — [ACP 26, 5727, 2026](https://acp.copernicus.org/articles/26/5727/2026/acp-26-5727-2026.pdf)
- With the sun behind a towering cumulus, it casts several (3–5 in the photo) shadows that seem to rise into the air;
  they fall on layers of thin cloud or haze, not on the tower; "they appear higher than the cloud top – but that is
  an illusion" — [atoptics OPOD](https://www.atoptics.co.uk/blog/cloud-shadows-and-colours-opod/). P4 inspected: the
  shadow rays are blue-darker bands (Ylin 0.19 vs 0.45 lit sky), with sharp-ish edges near the cloud, fanning
  outward from the sun.
- Crepuscular rays: sunbeams through gaps when the sun is just above or below a cloud layer, nearly parallel but
  appearing to radiate by perspective, most prominent with strong light/dark contrast; anticrepuscular rays converge
  toward the antisolar point, rarer — [Wikipedia, Crepuscular rays](https://en.wikipedia.org/wiki/Crepuscular_rays)

### Inferences
- In a Minecraft-scale world with clouds a few hundred blocks up, the physical penumbra would be a few blocks; the
  softness one sees comes mostly from the cloud's diffuse edge (optical depth ramp), so blurring by density, not by a
  big kernel, is the faithful choice.
- Visible shafts need both a shadow-casting gap and enough scattering medium in the air between; under clean air at
  noon they are weak or absent.

### Gaps
- No measurements of shadow contrast (shadow/sunlit ground irradiance) were collected; diffuse fraction under a
  shadow depends on sky and surrounding clouds.

## Aerial perspective on clouds; how far cumulus can be seen

### Takeaway
Air light (path radiance) adds to the cloud's light and veils it, so contrast falls exponentially with distance;
a cloud vanishes when its contrast with the horizon sky drops below ~2 % (Koschmieder) or 5 % (WMO). Distant
cumulus approach the horizon sky's colour and brightness; distant sunlit clouds near sunset are reddened by the long
sun and view paths.

### Cited Findings
- Path radiance adds to image-forming light and veils it, reducing apparent contrast — [Scripps Visibility Lab SIO 70-27](https://misclab.umeoce.maine.edu/education/VisibilityLab/reports/SIO_70-27.pdf)
- Contrast decays exponentially with distance; Koschmieder (1924) used a threshold of 0.02, WMO uses 0.05; visual
  range is the distance at which an object's contrast against its background equals the observer's threshold —
  [WMO CIMO Guide ch. 9](https://old.wmo.int/extranet/pages/prog/www/IMOP/publications/CIMO-Guide/Prelim_2018_ed/8_I_9_en_MR_tc.pdf); [Wikipedia, Visibility](https://en.wikipedia.com/wiki/Visibility)
- Synoptic MOR readings range from below 100 m to more than 70 km — [ECCC report](https://publications.gc.ca/collections/collection_2026/eccc/en57/En57-58-864-1978-eng.pdf)
- P1 inspected: the row of distant small cumulus near the horizon (Ylin 0.58) is close to the horizon sky (0.47)
  and much flatter than nearby clouds: no visible dark bases, low contrast, bluish-white.

### Inferences
- Apply the same aerial perspective (transmittance × cloud + in-scattered air light) to clouds as to terrain, using
  the actual path length; distant bases then turn hazy blue-white and lose their grey.
- With 20–70 km visibility, clouds tens of km away still show; the farthest cumulus near the horizon are seen at very
  grazing angles, stacked into a band.

### Gaps
- No source quantified the maximum distance at which cumulus are seen; depends on visibility and cloud altitude
  (geometric horizon for a cloud at 1.5 km is ~138 km, own calculation √(2Rh)).

## Overcast and stratiform skies; storm light

### Takeaway
A fully overcast sky is roughly three times brighter at the zenith than at the horizon (CIE standard overcast sky);
texture in the deck is low-contrast; thick rain clouds are dark because little light gets through and large drops
absorb more.

### Cited Findings
- CIE standard overcast sky (Moon & Spencer 1942, CIE 1955): L(θ) = Lz (1 + 2 sin θ) / 3, θ = elevation; zenith three
  times the horizon for heavily overcast skies; carried into CIE S 003 / ISO 15469 — [CIE S 003](https://cie.co.at/node/4086); [CIE ILV term 17-29-111](https://cie.co.at/eilvterm/17-29-111)
- Guerrilla artificially increases absorption in rain clouds to darken them (an artistic choice) —
  [Schneider 2015](https://www.advances.realtimerendering.com/s2015/The%20Real-time%20Volumetric%20Cloudscapes%20of%20Horizon%20-%20Zero%20Dawn%20-%20ARTR.pdf)
- P3 inspected: storm base dark grey with lumpy texture lit from the bright horizon strip below it; the ground is dark.

### Inferences
- Under overcast, the sky light term should follow the overcast distribution (brighter overhead) and the direct sun
  should vanish; deck texture should be faint.

### Gaps
- Greenish storm light, rain shafts' appearance: no sources retrieved.

## Night: moonlight and city light; lightning

### Takeaway
At night clouds are visible only when lit: thin clouds look white under moonlight, dense low clouds glow orange or
white from city lights below, more so when lower and denser.

### Cited Findings
- Thin clouds appear white under moonlight; dense low clouds lit from below by city lights (usually orange or white),
  stronger when the cloud is lower or denser — [HKO](https://www.hko.gov.hk/en/education/earth-science/optical-phenomena/00349-colours-of-clouds.html)
- An all-sky luminance study measured an overcast night cloud base ~850 ± 200 m from its brightness — [PMC6361923](https://pmc.ncbi.nlm.nih.gov/articles/PMC6361923)

### Inferences
- For a game: moonlit clouds use the same lighting with moon colour/intensity; a faint warm upward light from
  settlements is optional.

### Gaps
- Lightning illumination inside clouds: no source retrieved within the call budget.
