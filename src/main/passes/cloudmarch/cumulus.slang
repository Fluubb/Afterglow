// Cumulus clouds, as the low-resolution march reads them (from the noise volume): copied line for line from the
// built-in pack's lib/clouds/cumulus.glsl (each function names its original), which names this copy.
// CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.clouds;
import cloudmarch.ground;
import cloudmarch.clusters;

// Cloud Quality (the pack's CLOUD_QUALITY): 1 low, 2 medium, 3 high, 4 ultra.
[[vk::constant_id(1)]] const int QUALITY = 2;
// Cumulus Distance (the pack's CUMULUS_DISTANCE), in blocks.
[[vk::constant_id(2)]] const int DISTANCE = 4000;

// cumulus.glsl GIANT_STEM_COVER, GIANT_STEM_RISE, GIANT_STEM_TAPER (Giant Form)
static const float GIANT_STEM_COVER = 0.09;
static const float GIANT_STEM_RISE = 0.05;
static const float GIANT_STEM_TAPER = 0.15;

// cumulus.glsl GIANT_HEAD_FROM, GIANT_HEAD_SPREAD (Giant Form, the head)
static const float GIANT_HEAD_FROM = 0.75;
static const float GIANT_HEAD_SPREAD = 2.0;

// cumulus.glsl GIANT_WEAR (Giant Form, the wear)
static const float GIANT_WEAR = 0.12;

// cumulus.glsl CUMULUS_FAR: how far out Cumulus clouds are drawn, in blocks.
float cumulusFar()
{
    return float(DISTANCE);
}

// cumulus.glsl CUMULUS_BILLOW_OCTAVES: how many sizes of billows grow on the billows' edges.
int cumulusBillowOctaves()
{
    return QUALITY <= 2 ? 0 : 3;
}

// cumulus.glsl cumulusFeature()
float cumulusFeature()
{
    return 80.0 * frame.agCumulus.x;
}

// cumulus.glsl cumulusTime()
float cumulusTime()
{
    return cloudTime() * frame.agCumulus.w * (1.0 + frame.rainStrength + 2.0 * frame.thunderStrength);
}

// cumulus.glsl cumulusFieldNoise(): noisetex filtered by hand in float, repeating.
float4 cumulusFieldNoise(float2 uv)
{
    uint width, height;
    noise2d.GetDimensions(width, height);
    float2 size = float2(float(width), float(height));
    float2 t = uv * size - 0.5;
    float2 f = floor(t);
    float2 w = t - f;
    int2 a = int2(glslMod(f, size));
    int2 b = int2(glslMod(f + 1.0, size));
    return lerp(lerp(noise2d.Load(int3(a, 0)), noise2d.Load(int3(b.x, a.y, 0)), w.x),
                lerp(noise2d.Load(int3(a.x, b.y, 0)), noise2d.Load(int3(b, 0)), w.x), w.y);
}

// cumulus.glsl cumulusField()
float3 cumulusField(float2 xz)
{
    float4 n = cumulusFieldNoise((xz + cloudWind()) / (32000.0 * frame.agCumulus.x));
    float t = 1.0 - 0.45 * frame.agCumulus.y;
    return float3(smoothstep(t - 0.12, t + 0.12, n.r), n.g - 0.5, n.b);
}

// cumulus.glsl mountainDayHash()
float mountainDayHash(float salt)
{
    float day = float(frame.worldDay) + (frame.worldTime >= 6000 ? 1.0 : 0.0);
    return frac(sin(day * 91.345 + salt) * 47453.5453);
}

// cumulus.glsl mountainMorning()
float mountainMorning()
{
    float t = float(frame.worldTime);
    float hour = t < 11000.0 ? 1.0 - smoothstep(1000.0, 4500.0, t)
                             : 0.6 * smoothstep(11000.0, 14000.0, t) + 0.4 * smoothstep(15000.0, 19000.0, t);
    float day = 0.45 + 0.55 * mountainDayHash(0.0);
    return hour * clamp(day + 0.6 * frame.wetness, 0.0, 1.0);
}

// cumulus.glsl mountainAfternoon()
float mountainAfternoon()
{
    float t = float(frame.worldTime);
    return smoothstep(5000.0, 8000.0, t) * (1.0 - smoothstep(10500.0, 12500.0, t));
}

// cumulus.glsl CUMULUS_GIANTS, CUMULUS_SHELVES, CUMULUS_DEEP_SHADE: CLOUD_CLUSTERS always holds where the march runs,
// so they come with Cloud Quality 3 and up.
bool cumulusGiants()
{
    return QUALITY >= 3;
}

// cumulus.glsl CUMULUS_ANVILS: with the giants.
bool cumulusAnvils()
{
    return cumulusGiants();
}

// cumulus.glsl cumulusTowers()
float cumulusTowers(float4 cluster)
{
    return clamp(cluster.x + 0.35 * clamp(frame.agMountainRange.x, 0.0, 1.0) * mountainAfternoon(), 0.0, 1.0);
}

// cumulus.glsl cumulusTopVary()
float cumulusTopVary(float2 xz)
{
    return noise2d.SampleLevel((xz + cloudWind()) / (1500.0 * frame.agCumulus.x), 0.0).g;
}

// cumulus.glsl cumulusTopFrom()
float cumulusTopFrom(float towers, float topScale, float size, float vary)
{
    float top = lerp(40.0 * frame.agClouds.w, 150.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength) * size, towers) * topScale;
    float form = towers * smoothstep(1.5, 3.0, size) * frame.agGiantForm.x;
    if (form > 0.0)
    {
        precise float calm = lerp(clamp(vary, 0.0, 1.0), 0.5, form);
        vary = calm;
    }
    return top * (1.0 + 0.3 * (clamp(vary, 0.0, 1.0) - 0.5));
}

// cumulus.glsl cumulusTop()
float cumulusTop(float towers, float topScale, float size, float2 xz)
{
    return cumulusTopFrom(towers, topScale, size, cumulusTopVary(xz));
}

// cumulus.glsl cumulusSize()
float cumulusSize(float4 cluster)
{
    if (cumulusGiants())
    {
        return max(cluster.z, 1.0);
    }
    return 1.0;
}

// cumulus.glsl cumulusGiantShapes()
float cumulusGiantShapes(float3 worldPos, float3 field, float4 cluster)
{
    if (!cumulusGiants())
    {
        return 0.0;
    }
    float2 f = clusterCellAt(worldPos.xz) - clusterBase() + (field.yz - float2(0.0, 0.5)) * 0.7 - 0.5;
    float above = worldPos.y - cloudAltitude();
    float2 first = floor(f);
    float2 t = f - first;
    float cloud = 0.0;
    float giants = 0.0;
    for (int i = 0; i < 4; i++)
    {
        float2 corner = float2(float(i & 1), float(i >> 1));
        float2 w2 = lerp(1.0 - t, t, corner);
        float4 cell = clusterTexel(int2(first + corner));
        float size = cell.r > 0.01 ? cell.b / cell.r : 1.0;
        float towers = max(smoothstep(0.1, 0.55, cell.r), step(0.01, cell.r) * smoothstep(1.5, 3.0, size));
        float top = lerp(40.0 * frame.agClouds.w, 150.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength) * size,
                         towers) * cell.a;
        float c = w2.x * w2.y * smoothstep(0.1, 0.45, cell.g) * (1.0 - smoothstep(0.8, 1.0, above / max(top, 1.0)));
        cloud += c;
        giants += c * towers * smoothstep(1.5, 3.0, size);
    }
    return giants / max(cloud, 0.1);
}

// cumulus.glsl cumulusLowTop()
float cumulusLowTop()
{
    return cloudAltitude() + 1.15 * max(40.0 * frame.agClouds.w, 150.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength));
}

// cumulus.glsl cumulusLayerTop()
float cumulusLayerTop()
{
    if (cumulusGiants())
    {
        float size = frame.agCloudMix.y > 0.0 ? clamp(1.0 + (CLUSTER_GIANT - 1.0) * frame.agCloudMix2.y, 1.0, CLUSTER_GIANT) : 1.5;
        return cloudAltitude() + 1.15 * max(40.0 * frame.agClouds.w, 150.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength) * size);
    }
    return cumulusLowTop();
}

// cumulus.glsl cumulusTropopause() (CUMULUS_ANVILS)
float cumulusTropopause()
{
    return 0.6 * (cumulusLayerTop() - cloudAltitude()) / 1.15;
}

// cumulus.glsl cumulusCappedTop() (CUMULUS_ANVILS)
float cumulusCappedTop(float top, float giant)
{
    return lerp(top, min(top, 1.06 * cumulusTropopause()), giant * step(0.0001, frame.agCloudMix2.z));
}

// cumulus.glsl cumulusGiantHere (CUMULUS_DEEP_SHADE)
static float cumulusGiantHere = 0.0;

// cumulus.glsl cumulusHeightIn()
float cumulusHeightIn(float3 worldPos)
{
    float4 cluster = clusterAt(worldPos.xz, cumulusField(worldPos.xz));
    if (cumulusGiants())
    {
        cumulusGiantHere = cumulusTowers(cluster) * smoothstep(1.5, 3.0, cumulusSize(cluster));
    }
    float top = cumulusTop(cumulusTowers(cluster), cluster.w, cumulusSize(cluster), worldPos.xz);
    if (cumulusAnvils())
    {
        top = cumulusCappedTop(top, cumulusTowers(cluster) * smoothstep(1.5, 3.0, cumulusSize(cluster)));
    }
    return clamp((worldPos.y - cloudAltitude()) / top, 0.0, 1.0);
}

// cumulus.glsl cumulusRegion()
float2 cumulusRegion(float fieldZ)
{
    float r = clamp(fieldZ, 0.0, 1.0) * 8.0;
    float k = floor(r);
    return float2(k, smoothstep(0.75, 1.0, r - k));
}

// cumulus.glsl cumulusRegionSize()
float cumulusRegionSize(float k)
{
    return exp2(frame.agWisps.z * 0.5 * (2.0 * frac(k * 0.618034 + 0.31) - 1.0));
}

// cumulus.glsl cumulusRegionScale()
float cumulusRegionScale(float2 region)
{
    return lerp(cumulusRegionSize(region.x), cumulusRegionSize(region.x + 1.0), region.y);
}

// cumulus.glsl cumulusRegionRead()
float3 cumulusRegionRead(float3 c, float k)
{
    float a = k * 2.39996;
    float s = sin(a);
    float co = cos(a);
    c /= cumulusRegionSize(k);
    return float3(co * c.x - s * c.z, c.y, s * c.x + co * c.z) + frac(k * float3(0.618034, 0.414214, 0.732051)) * 8.0;
}

// cumulus.glsl cumulusRegionBlend()
float4 cumulusRegionBlend(float4 a, float4 b, float w)
{
    return clamp((lerp(a, b, w) - 0.5) * rsqrt(w * w + (1.0 - w) * (1.0 - w)) + 0.5, 0.0, 1.0);
}

// cumulus.glsl cumulusVolumeAt()
float3 cumulusVolumeAt(float3 c)
{
    return (0.5 + frac(c / 8.0) * 128.0) / 129.0;
}

// cumulus.glsl cumulusBaseAt()
float cumulusBaseAt(float3 c)
{
    return noise3d.SampleLevel(cumulusVolumeAt(c), 0.0).r;
}

// cumulus.glsl cumulusNoiseAt()
float4 cumulusNoiseAt(float3 c)
{
    return noise3d.SampleLevel(cumulusVolumeAt(c), 0.0);
}

// cumulus.glsl cumulusBase()
float cumulusBase(float3 c, float2 region)
{
    float v = cumulusBaseAt(cumulusRegionRead(c, region.x));
    if (region.y > 0.0)
    {
        v = cumulusRegionBlend(float4(v), float4(cumulusBaseAt(cumulusRegionRead(c, region.x + 1.0))), region.y).x;
    }
    return v;
}

// cumulus.glsl cumulusNoise()
float4 cumulusNoise(float3 c, float2 region)
{
    float4 v = cumulusNoiseAt(cumulusRegionRead(c, region.x));
    if (region.y > 0.0)
    {
        v = cumulusRegionBlend(v, cumulusNoiseAt(cumulusRegionRead(c, region.x + 1.0)), region.y);
    }
    return v;
}

// cumulus.glsl cumulusWindAxes()
float2 cumulusWindAxes()
{
    float a = radians(frame.agClouds.z);
    return float2(cos(a), sin(a));
}

// cumulus.glsl cumulusFibre()
float cumulusFibre(float3 q, float2 region)
{
    float2 axes = cumulusWindAxes();
    float along = q.x * axes.x + q.z * axes.y;
    float across = q.z * axes.x - q.x * axes.y;
    return cumulusNoise(float3(along * 0.33333334, q.y, across * 1.5), region).y;
}

// cumulus.glsl cumulusHash()
float cumulusHash(float n)
{
    return frac(sin(n * 12.9898 + 4.1414) * 43758.5453);
}

// cumulus.glsl cloudLightning()
float3 cloudLightning(float3 worldPos)
{
    if (frame.thunderStrength <= 0.0)
    {
        return float3(0.0);
    }
    float slot = floor(frame.frameTimeCounter / 6.0);
    if (cumulusHash(slot) >= frame.thunderStrength)
    {
        return float3(0.0);
    }
    float s = frame.frameTimeCounter - slot * 6.0 - cumulusHash(slot + 0.31) * 5.0;
    if (s < 0.0 || s > 0.3)
    {
        return float3(0.0);
    }
    float envelope = exp(-s * 20.0) + 0.7 * step(0.12, s) * exp(-(s - 0.12) * 25.0);
    float angle = cumulusHash(slot + 0.57) * 6.2832;
    float2 at = frame.cameraPosition.xz + float2(cos(angle), sin(angle)) * (200.0 + 1300.0 * cumulusHash(slot + 0.73));
    float3 flash = float3(at.x, cloudAltitude() + 30.0 + 50.0 * cumulusHash(slot + 0.91), at.y);
    return float3(0.75, 0.82, 1.0) * 6.0 * envelope * exp(-length(worldPos - flash) / 70.0);
}

// cumulus.glsl cumulusCover()
float cumulusCover(float4 cluster, float towers)
{
    float mountain = clamp(frame.agMountainRange.x, 0.0, 1.0);
    float packed = towers * lerp(0.03, 0.12, smoothstep(1.5, 3.0, cumulusSize(cluster)));
    float cover = 0.36 + (frame.agAirMix.y - 1.0) * 0.2 + 0.25 * frame.rainStrength + 0.15 * frame.thunderStrength + packed
        + cluster.y + 0.1 * mountain * mountainAfternoon() - 0.1 * mountain * mountainMorning();
    float form = towers * smoothstep(1.5, 3.0, cumulusSize(cluster)) * frame.agGiantForm.x;
    if (form > 0.0)
    {
        // Precise, as the warp: no driver may fuse Giant Form's sums differently in the two builds of the march.
        precise float kept = (max(frame.agAirMix.y, 1.0) - frame.agAirMix.y) * 0.2 * form + GIANT_STEM_COVER * form;
        cover += kept;
    }
    return clamp(cover, 0.02, 0.95);
}

// cumulus.glsl cumulusMassToSun() (CUMULUS_DEEP_SHADE)
float cumulusMassToSun(float3 worldPos, float3 toSun, float from)
{
    if (frame.agCloudMix.y <= 0.0)
    {
        return 0.0;
    }
    float level = 1.0 - toSun.y * toSun.y;
    float mass = 0.0;
    float last = from;
    for (int i = 0; i < 3; i++)
    {
        float at = last * 2.2;
        float4 cluster = clusterAt(worldPos.xz + toSun.xz * at, float3(0.0, 0.0, 0.5));
        float towers = cumulusTowers(cluster);
        float size = cumulusSize(cluster);
        float top = lerp(40.0 * frame.agClouds.w, 150.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength) * size, towers) * cluster.w;
        float h = (worldPos.y + toSun.y * at + at * at * level / (2.0 * CLOUD_EARTH_RADIUS) - cloudAltitude()) / top;
        float share = towers * smoothstep(1.5, 3.0, size) * smoothstep(0.3, 0.6, cumulusCover(cluster, towers))
            * step(0.0, h) * (1.0 - smoothstep(0.4, 0.8, h));
        mass += share * (at - last);
        last = at;
    }
    return mass;
}

// cumulus.glsl CUMULUS_SHELF_REACH
static const float CUMULUS_SHELF_REACH = 0.3;

// cumulus.glsl cumulusCellGiant()
float cumulusCellGiant(float2 cell)
{
    int2 texel = int2(cell - clusterBase());
    if (texel.x < 0 || texel.y < 0 || texel.x >= int(CLUSTER_SIZE) || texel.y >= int(CLUSTER_SIZE))
    {
        return 0.0;
    }
    float4 now = clusters.Load(int3(texel, 0));
    float size = now.r > 0.01 ? now.b / now.r : 1.0;
    return smoothstep(0.1, 0.55, now.r) * smoothstep(1.5, 3.0, size);
}

// cumulus.glsl cumulusShelfSeed()
float2 cumulusShelfSeed(float2 cell)
{
    if (frame.agGiantForm.x <= 0.0)
    {
        return cell;
    }
    int2 texel = int2(cell - clusterBase());
    if (texel.x < 0 || texel.y < 0 || texel.x >= int(CLUSTER_SIZE) || texel.y >= int(CLUSTER_SIZE))
    {
        return cell;
    }
    float4 now = clusters.Load(int3(texel, 0));
    float size = now.r > 0.01 ? now.b / now.r : 1.0;
    return size < 1.5 ? cell : float2(floor(size * 8.0 + 0.5), -7.0);
}

// cumulus.glsl cumulusShelfAt() (CUMULUS_SHELVES)
float cumulusShelfAt(float3 worldPos, float3 field, float4 cluster)
{
    float above = worldPos.y - cloudAltitude();
    if (cluster.z < 1.5 || above <= 0.0 || frame.rainStrength >= 1.0)
    {
        return 0.0;
    }
    float2 upwind = -normalize(clusterVelocity() + float2(1e-4, 0.0));
    float2 at = worldPos.xz + upwind * CUMULUS_SHELF_REACH * clusterCell();
    float2 f = clusterCellAt(at) + (field.yz - float2(0.0, 0.5)) * 0.7 - 0.5;
    float2 first = floor(f);
    float2 t = f - first;
    float giants = 0.0;
    float lower = 0.0;
    float lowerHeight = 0.0;
    float upper = 0.0;
    float upperHeight = 0.0;
    for (int i = 0; i < 4; i++)
    {
        float2 corner = float2(float(i & 1), float(i >> 1));
        float2 cell = first + corner;
        float2 w2 = lerp(1.0 - t, t, corner);
        float w = w2.x * w2.y * cumulusCellGiant(cell);
        giants += w;
        float2 seed = cumulusShelfSeed(cell);
        if (clusterHash(seed, 71.0) >= 0.5)
        {
            continue;
        }
        lower += w;
        lowerHeight += w * (0.28 + 0.12 * clusterHash(seed, 72.0));
        if (clusterHash(seed, 74.0) < 0.5)
        {
            upper += w;
            upperHeight += w * (0.58 + 0.14 * clusterHash(seed, 73.0));
        }
    }
    if (lower <= 0.45 * giants || giants <= 0.0)
    {
        return 0.0;
    }
    float full = 150.0 * frame.agCumulus.z * (1.0 + 0.5 * frame.thunderStrength) * cluster.z;
    float halfDepth = 0.5 * max(0.02 * full, 24.0);
    float slab = smoothstep(0.45, 0.7, lower / giants) * (1.0 - smoothstep(0.0, 1.0, abs(above - lowerHeight / lower * full) / halfDepth));
    if (upper > 0.45 * giants)
    {
        slab = max(slab, smoothstep(0.45, 0.7, upper / giants)
            * (1.0 - smoothstep(0.0, 1.0, abs(above - upperHeight / upper * full) / halfDepth)));
    }
    if (slab <= 0.0)
    {
        return 0.0;
    }
    float4 from = clusterAt(at, field);
    float giant = cumulusTowers(from) * smoothstep(1.5, 3.0, cumulusSize(from));
    return slab * smoothstep(0.3, 0.6, giant) * smoothstep(-0.15, -0.05, from.y) * smoothstep(0.7, 0.95, from.w)
        * (1.0 - frame.rainStrength);
}

// cumulus.glsl cumulusShelf() (CUMULUS_SHELVES)
float cumulusShelf(float amount, float billows, float stepSize)
{
    float puffFade = smoothstep(0.25, 0.5, stepSize / cumulusFeature());
    float spread = lerp(0.04, 0.15, puffFade);
    float threshold = lerp(0.6, 0.44, amount);
    return 0.35 * amount * smoothstep(threshold - spread, threshold + spread, billows);
}

// cumulus.glsl cumulusShelfHere, cumulusShelfBillows, cumulusShelfFieldZ (CUMULUS_SHELVES)
static float cumulusShelfHere = 0.0;
static float cumulusShelfBillows = -1.0;
static float cumulusShelfFieldZ = 0.0;

// cumulus.glsl CUMULUS_ANVIL_REACH
static const float CUMULUS_ANVIL_REACH = 0.9;
// cumulus.glsl CUMULUS_ANVIL_WIDE
static const float CUMULUS_ANVIL_WIDE = 2.0;

// cumulus.glsl cumulusFieldHere (CUMULUS_ANVILS)
static float3 cumulusFieldHere = float3(0.0);

// cumulus.glsl cumulusAnvilBand() (CUMULUS_ANVILS)
float cumulusAnvilBand(float above)
{
    float h = above / cumulusTropopause();
    return (1.0 - smoothstep(0.99, 1.0, h)) * smoothstep(0.9, 0.91, h);
}

// cumulus.glsl cumulusAnvilAmount() (CUMULUS_ANVILS)
float cumulusAnvilAmount(float3 worldPos, float3 field)
{
    if (frame.agCloudMix2.z <= 0.0)
    {
        return 0.0;
    }
    float band = cumulusAnvilBand(worldPos.y - cloudAltitude());
    if (band <= 0.0)
    {
        return 0.0;
    }
    float tropo = cumulusTropopause();
    float2 upwind = -normalize(clusterVelocity() + float2(1e-4, 0.0));
    float amount = 0.0;
    float reach = CUMULUS_ANVIL_REACH * lerp(1.0, CUMULUS_ANVIL_WIDE, frame.agGiantForm.x);
    for (int i = 0; i < 3; i++)
    {
        float s = 0.5 * reach * float(i);
        float4 from = clusterAtBlended(worldPos.xz + upwind * s * clusterCell(), field);
        float towers = cumulusTowers(from);
        float size = cumulusSize(from);
        float tall = smoothstep(0.95, 1.05, cumulusTopFrom(1.0, from.w, size, 0.5) / tropo);
        float giant = towers * smoothstep(1.5, 3.0, size) * smoothstep(-0.3, 0.05, from.y);
        amount = max(amount, giant * tall * (1.0 - 0.6 * s / reach));
    }
    return band * amount;
}

// cumulus.glsl cumulusAnvil() (CUMULUS_ANVILS)
float cumulusAnvil(float3 worldPos, float3 field, float amount, float stepSize)
{
    if (amount <= 0.0)
    {
        return 0.0;
    }
    float scale = 4.0 * cumulusFeature();
    precise float3 q = (worldPos + float3(cloudWind().x, 0.0, cloudWind().y)) / scale;
    float fibre = lerp(cumulusFibre(q, cumulusRegion(field.z)), 0.5, smoothstep(0.25, 0.5, stepSize / scale));
    float streaks = lerp(0.6, 1.0, smoothstep(0.35, 0.65, fibre));
    float h = (worldPos.y - cloudAltitude()) / cumulusTropopause();
    float underside = 0.9 + 0.06 * (1.0 - amount) + 0.04 * (fibre - 0.5);
    float hang = smoothstep(underside, underside + 0.02, h);
    return clamp(0.5 * amount * streaks * hang * frame.agCloudMix2.z * (1.0 + frame.thunderStrength), 0.0, 0.5);
}

// cumulus.glsl cumulusEmpty()
bool cumulusEmpty(float3 worldPos)
{
    float4 cluster;
    if (cumulusGiants())
    {
        float3 field = cumulusField(worldPos.xz);
        cluster = clusterAt(worldPos.xz, field);
        if (cumulusShelfAt(worldPos, field, cluster) > 0.0)
        {
            return false;
        }
        if (cumulusAnvilAmount(worldPos, field) > 0.0)
        {
            return false;
        }
    }
    else
    {
        cluster = clusterAt(worldPos.xz, cumulusField(worldPos.xz));
    }
    float towers = cumulusTowers(cluster);
    float h = (worldPos.y - cloudAltitude()) / cumulusTop(towers, cluster.w, cumulusSize(cluster), worldPos.xz);
    return h < 0.0 || h > 1.0 || cumulusCover(cluster, towers) < 0.08;
}

// cumulus.glsl cumulusBody()
float cumulusBody(float3 worldPos, float detail, float stepSize, float wisps)
{
    float3 field = cumulusField(worldPos.xz);
    float4 cluster = clusterAt(worldPos.xz, field);
    float mountain = clamp(frame.agMountainRange.x, 0.0, 1.0);
    float building = mountain * mountainAfternoon();
    float towers = cumulusTowers(cluster);
    float size = cumulusSize(cluster);
    float vary = cumulusTopVary(worldPos.xz);
    float top = cumulusTopFrom(towers, cluster.w, size, vary);
    float giant = towers * smoothstep(1.5, 3.0, size);
    if (cumulusAnvils())
    {
        top = cumulusCappedTop(top, giant);
    }
    float h = (worldPos.y - cloudAltitude()) / top;
    if (cumulusGiants())
    {
        cumulusShelfHere = cumulusShelfAt(worldPos, field, cluster);
        cumulusShelfBillows = -1.0;
        cumulusShelfFieldZ = field.z;
    }
    if (cumulusAnvils())
    {
        cumulusFieldHere = field;
    }
    if (h < 0.0 || h > 1.0)
    {
        return 0.0;
    }
    float dome = lerp(0.02 * h + 0.16 * h * h * h, 0.3 * h * h * h, towers) + 0.5 * (1.0 - smoothstep(0.0, 0.05, h));
    dome = lerp(dome, 0.12 * h + 0.5 * h * h + 0.5 * (1.0 - smoothstep(0.0, 0.05, h)), giant);
    float form = giant * frame.agGiantForm.x;
    float cover = cumulusCover(cluster, towers);
    float threshold = 1.0 - cover + dome;
    if (form > 0.0)
    {
        precise float stem = form * h * (GIANT_STEM_RISE - 0.12 + h * (GIANT_STEM_TAPER * h - 0.5));
        threshold += stem;
    }
    float feature = cumulusFeature();
    float shapeY = lerp(worldPos.y, max(worldPos.y, cloudAltitude() + 0.125 * top), giant);
    float3 p = float3(worldPos.x, shapeY, worldPos.z) + float3(cloudWind().x, 0.0, cloudWind().y);
    p.xz += normalize(cloudWind() + float2(1e-4, 0.0)) * 0.3 * frame.agClouds.y * (shapeY - cloudAltitude());
    // precise, as the GLSL's: no driver may regroup the multiplies of the warp's coordinate.
    precise float2 warpAt = p.xz / 2048.0 + cumulusTime() * 0.0004;
    float2 warp = noise2d.SampleLevel(warpAt, 0.0).rg - 0.5;
    p.xz += warp * 30.0;
    // The billows and the bumps on them at their own height, as the GLSL's.
    float3 pb = float3(p.x, worldPos.y, p.z);
    float2 region = cumulusRegion(field.z);
    float shapeStep = stepSize / cumulusRegionScale(region);
    float puffFade = smoothstep(0.25, 0.5, shapeStep / feature);
    float towerFade = smoothstep(0.25, 0.5, shapeStep / (4.0 * feature));
    float billows = lerp(cumulusBase(pb / feature, region), 0.5, puffFade);
    if (cumulusGiants())
    {
        cumulusShelfBillows = billows;
    }
    float base = billows;
    float giantFade = smoothstep(0.25, 0.5, shapeStep / (16.0 * feature));
    // Giant Form: which shapes draw a giant follows its size alone (its disc), not its towers, as the GLSL's (its skin
    // was drawn as half a puff where its towers fall: report C3, "The dapples"); its bumps and wear too.
    float skin = towers;
    float giantShapes = giant;
    float formShapes = form;
    if (frame.agGiantForm.x > 0.0)
    {
        float share = cumulusGiantShapes(worldPos, field, cluster) * frame.agGiantForm.x;
        skin = max(towers, share);
        giantShapes = max(giant, share);
        formShapes = max(form, share);
    }
    if (skin > 0.001)
    {
        float column = lerp(cumulusBase(p * float3(1.0, 2.0, 1.0) / (4.0 * feature), region), 0.5, towerFade);
        float body = 0.6 * column + 0.4 * billows;
        if (giantShapes > 0.001)
        {
            float mass = lerp(cumulusBase(p * float3(1.0, 1.3, 1.0) / (16.0 * feature), region), 0.5, giantFade);
            float lobes = lerp(cumulusBase(p * float3(1.0, 1.6, 1.0) / (8.0 * feature) + 3.7, region), 0.5,
                               smoothstep(0.25, 0.5, shapeStep / (8.0 * feature)));
            float shapes = 0.4 * mass + 0.2 * lobes + 0.25 * column + 0.15 * billows;
            if (frame.agGiantForm.x > 0.0)
            {
                precise float storm = 0.5 * mass + 0.29 * lobes + 0.16 * column + 0.05 * billows;
                shapes = lerp(shapes, storm, frame.agGiantForm.x);
            }
            body = lerp(body, shapes, giantShapes);
        }
        base = lerp(billows, body, skin);
    }
    float keep = 1.0 - lerp(lerp(puffFade, towerFade, towers), giantFade, giant);
    float spread = lerp(0.03, sqrt(0.0693 - 0.0597 * keep * keep), smoothstep(2.0, 16.0, stepSize));
    float flank = spread;
    spread *= lerp(1.0, 0.6, smoothstep(0.3, 0.8, h));
    float head = 0.0;
    if (cumulusAnvils() && formShapes > 0.0)
    {
        head = formShapes * smoothstep(GIANT_HEAD_FROM, 0.95, (worldPos.y - cloudAltitude()) / cumulusTropopause());
        if (head > 0.0)
        {
            spread = lerp(spread, GIANT_HEAD_SPREAD * flank, head);
        }
    }
    float4 n = float4(0.5);
    bool read = false;
    // precise, as the GLSL's: no driver may regroup the rise and the sum.
    precise float3 q = (pb + float3(0.0, 0.6, 0.0) * cumulusTime() * lerp(1.0, 0.4, giant)) / feature;
    float puff = 0.15 * max(frame.agWisps.y, 0.0) * (1.0 + 0.6 * giant);
    if (formShapes > 0.0)
    {
        puff = 0.15 * max(frame.agWisps.y, 0.0) * lerp(1.0 + 0.6 * giant, 0.12, formShapes) * (1.0 - head);
    }
    float puffReach = 1.05 * puff;
    float clutter = 0.0;
    if (giant > 0.001 && frame.agWisps.w > 0.0 && detail > 0.0)
    {
        float near = 1.0 - smoothstep(0.2, 1.0, abs(base - threshold) / (spread + puffReach));
        float busy = smoothstep(1.0, 3.0, puff * (1.0 - smoothstep(0.25, 0.5, shapeStep / (0.5 * feature))) / spread);
        clutter = clamp(frame.agWisps.w * giant * near * busy, 0.0, 1.0);
        spread *= 1.0 + clutter;
        puff *= 1.0 - 0.6 * clutter;
    }
    if (cumulusBillowOctaves() > 0 && detail > 0.0 && abs(base - threshold) < spread + puffReach)
    {
        n = cumulusNoise(q, region);
        read = true;
        float size = 0.5;
        float amount = puff;
        float bumps = 0.0;
        for (int k = 0; k < cumulusBillowOctaves(); k++)
        {
            float octave = k == 0 ? n.y : (k == 1 ? n.z : n.w);
            bumps += (octave - 0.5) * 2.0 * amount * (1.0 - smoothstep(0.25, 0.5, shapeStep / (size * feature)));
            size *= 0.5;
            amount *= 0.5;
        }
        base += bumps * detail;
    }
    float fibreFade = 1.0 - smoothstep(0.25, 0.5, shapeStep / feature);
    float3 upwind = float3(normalize(cloudWind() + float2(1e-4, 0.0)), 0.0).xzy * 0.5;
    float upwindBillows = -1.0;
    float merge = clutter * fibreFade;
    if (cumulusAnvils() && head > 0.0)
    {
        merge = max(merge, formShapes * cumulusAnvilAmount(worldPos, field) * fibreFade);
    }
    float fray0 = max(wisps * fibreFade, merge);
    if (fray0 > 0.0 && abs(base - threshold) < spread + 0.075 * fray0)
    {
        upwindBillows = cumulusBase(p / feature + upwind, region);
        float where = max(max((1.0 - smoothstep(0.0, 0.3, h)) * (1.0 + frame.rainStrength) * (1.0 - giant),
                              smoothstep(0.7, 0.95, h) * towers * frame.thunderStrength),
                          max(clamp((lerp(upwindBillows, 0.5, puffFade) - billows) * 8.0, 0.0, 1.0),
                              1.0 - smoothstep(-0.06, 0.03, cluster.y)));
        float fray = max(wisps * fibreFade * min(where, 1.0), merge);
        base += (cumulusFibre(q, region) - 0.5) * 0.15 * fray;
    }
    float density = smoothstep(threshold - spread, threshold + spread, base);
    density *= 1.0 - smoothstep(0.8, 1.0, h);
    float lone = 0.0;
    if (wisps * fibreFade > 0.0 && density <= 0.0)
    {
        float hp = (worldPos.y - cloudAltitude()) / cumulusTopFrom(0.0, cluster.w, 1.0, vary);
        if (hp < 0.6)
        {
            float mask = smoothstep(0.62, 0.78, noise2d.SampleLevel((worldPos.xz + cloudWind()) / (72.0 * feature), 0.0).b);
            if (mask > 0.0)
            {
                float profile = sin(3.14159265 * clamp(hp * 1.6666666, 0.0, 1.0));
                lone = 0.05 * wisps * fibreFade * mask * profile * smoothstep(0.55, 0.75, cumulusFibre(q, region));
                density = max(density, lone);
            }
        }
    }
    if (density <= 0.0)
    {
        return 0.0;
    }
    density *= cloudWrap(worldPos, 16.0 * clamp(billows - 0.5, -0.25, 0.25));
    if (density <= 0.0 || detail <= 0.0 || lone > 0.0)
    {
        return density;
    }
    if (!read)
    {
        n = cumulusNoise(q, region);
    }
    float w = (1.0 - n.y) * 0.6 * (1.0 - smoothstep(0.25, 0.5, shapeStep / feature))
            + (1.0 - n.z) * 0.4 * (1.0 - smoothstep(0.12, 0.25, shapeStep / feature));
    float wear = w * 0.5 * detail * lerp(lerp(1.0, 0.3, h), 0.35, giantShapes);
    if (formShapes > 0.0)
    {
        wear *= lerp(1.0, GIANT_WEAR / 0.35, formShapes * smoothstep(0.04, 0.1, h));
    }
    if (upwindBillows < 0.0)
    {
        upwindBillows = cumulusBase(p / feature + upwind, region);
    }
    float trailing = clamp((upwindBillows - billows) * 5.0, -0.5, 1.0);
    wear = clamp(wear * (1.0 + 0.9 * trailing * (1.0 - puffFade)) * (1.0 - 0.5 * clutter), 0.0, 0.85);
    return clamp((density - wear) / (1.0 - wear), 0.0, 1.0);
}

// cumulus.glsl cumulusCloud()
float cumulusCloud(float3 worldPos, float detail, float stepSize, float wisps)
{
    float body = cumulusBody(worldPos, detail, stepSize, wisps);
    if (!cumulusGiants())
    {
        return body;
    }
    float amount = cumulusShelfHere;
    if (amount > 0.0)
    {
        float billows = cumulusShelfBillows;
        if (billows < 0.0)
        {
            float feature = cumulusFeature();
            float3 p = worldPos + float3(cloudWind().x, 0.0, cloudWind().y);
            p.xz += normalize(cloudWind() + float2(1e-4, 0.0)) * 0.3 * frame.agClouds.y * (worldPos.y - cloudAltitude());
            precise float2 warpAt = p.xz / 2048.0 + cumulusTime() * 0.0004;
            float2 warp = noise2d.SampleLevel(warpAt, 0.0).rg - 0.5;
            p.xz += warp * 30.0;
            billows = lerp(cumulusBase(p / feature, cumulusRegion(cumulusShelfFieldZ)), 0.5,
                           smoothstep(0.25, 0.5, stepSize / feature));
        }
        float shelf = cumulusShelf(amount, billows, stepSize);
        body = 1.0 - (1.0 - body) * (1.0 - shelf);
    }
    if (cumulusAnvils())
    {
        float anvil = cumulusAnvil(worldPos, cumulusFieldHere, cumulusAnvilAmount(worldPos, cumulusFieldHere), stepSize);
        if (anvil > 0.0)
        {
            body = 1.0 - (1.0 - body) * (1.0 - anvil);
        }
    }
    return body;
}

// cumulus.glsl cumulusDensity()
float cumulusDensity(float3 worldPos, float detail, float stepSize)
{
    return cumulusCloud(worldPos, detail, stepSize, frame.agWisps.x * detail);
}

// cumulus.glsl cumulusLightDensity()
float cumulusLightDensity(float3 worldPos, float detail, float stepSize)
{
    return cumulusCloud(worldPos, detail, stepSize, 0.0);
}
