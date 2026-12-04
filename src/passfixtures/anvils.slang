// For the tests only: the native march's Cumulus at a grid of world points about a giant, one per texel, for
// CloudMarchDeviceTest's anvilsSpreadDownwindOfTallGiants. The grid lies level at a height given as a share of the
// tropopause, along the wind (x: from 1.5 cells upwind of the giant's cell to 2.5 cells downwind) and across it (y: a
// cell either side). It gives the density the march sees there, the anvil alone (cumulusAnvil), where the giant
// stands, the most shelf (cumulusShelfAt) anywhere up the column (for shelvesCoverTheirGiants), or the anvil's amount
// (for anvilsFadeAtTheirEdgesAndLieFlatOnTop).
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.clouds;
import cloudmarch.clusters;
import cloudmarch.cumulus;

[[vk::binding(1, 0)]] [[vk::image_format("r32f")]] RWTexture2D<float> densities;

struct Push
{
    // The giant's cell, in cells from the camera's.
    float cellX;
    float cellZ;
    // The grid's height above the base, as a share of the tropopause (cumulusTropopause).
    float height;
    // The reads' spacing, in blocks.
    float stepSize;
    // When 1, the anvil alone instead of the density; when 2, how much of a giant the cluster map puts there; when 3,
    // the most shelf at any height from the base up to 3,600 blocks (in 6-block steps, finer than the thinnest shelf);
    // when 4, how much anvil there can be (cumulusAnvilAmount), before its streaks and underside; when 7, how much the
    // cloud there is a giant's (cumulusGiantShapes), for giantShapesChangeSmoothlyThroughTheCloud; when 10, the density
    // on a grid eight times finer (5 blocks a step at Cumulus Size 1), for giantHeadsAreNotCombed. Any mode plus 20:
    // on a wide grid, 2.5 cells either side of the giant's middle each way (for the giants Giant Form widens).
    float only;
};
[[vk::push_constant]] Push push;

[shader("compute")]
[numthreads(8, 8, 1)]
void density(uint3 id : SV_DispatchThreadID)
{
    uint width;
    uint height;
    densities.GetDimensions(width, height);
    int2 p = int2(id.xy);
    if (p.x >= int(width) || p.y >= int(height))
    {
        return;
    }
    cloudFrameStart();
    // The middle of the giant's texel in the cluster map (the camera's cell is texel 32, 32), in the world.
    float2 cell = floor(clusterCellAt(frame.cameraPosition.xz)) + float2(push.cellX, push.cellZ) + 0.5;
    float2 centre = cell * clusterCell() - cloudWind();
    float2 along = normalize(clusterVelocity() + float2(1e-4, 0.0));
    float2 across = float2(-along.y, along.x);
    bool wide = push.only > 19.5;
    float mode = wide ? push.only - 20.0 : push.only;
    float a = (-1.5 + 4.0 * (float(p.x) + 0.5) / float(width)) * clusterCell();
    float c = (-1.0 + 2.0 * (float(p.y) + 0.5) / float(height)) * clusterCell();
    if (wide)
    {
        a = (-2.5 + 5.0 * (float(p.x) + 0.5) / float(width)) * clusterCell();
        c = (-2.5 + 5.0 * (float(p.y) + 0.5) / float(height)) * clusterCell();
    }
    else if (mode > 9.5)
    {
        // Mode 10: eight times finer, a quarter cell along the wind either side of the giant's middle, a sixteenth
        // across.
        a = (-0.5 + (float(p.x) + 0.5) / float(width)) * clusterCell() * 0.5;
        c = (-1.0 + 2.0 * (float(p.y) + 0.5) / float(height)) * clusterCell() / 8.0;
    }
    float2 xz = centre + along * a + across * c;
    float3 at = float3(xz.x, cloudAltitude() + push.height * cumulusTropopause(), xz.y);
    if (mode > 9.5)
    {
        densities[p] = cumulusDensity(at, 1.0, push.stepSize);
        return;
    }
    if (mode > 6.5 && mode < 7.5)
    {
        float3 field = cumulusField(at.xz);
        densities[p] = cumulusGiantShapes(at, field, clusterAt(at.xz, field));
        return;
    }
    if (mode > 3.5)
    {
        densities[p] = cumulusAnvilAmount(at, cumulusField(at.xz));
        return;
    }
    if (mode > 2.5)
    {
        float3 field = cumulusField(at.xz);
        float4 cluster = clusterAt(at.xz, field);
        float most = 0.0;
        for (int k = 0; k < 600; k++)
        {
            most = max(most, cumulusShelfAt(float3(at.x, cloudAltitude() + 6.0 * float(k), at.z), field, cluster));
        }
        densities[p] = most;
        return;
    }
    if (mode > 1.5)
    {
        float4 cluster = clusterAt(at.xz, cumulusField(at.xz));
        densities[p] = cumulusTowers(cluster) * smoothstep(1.5, 3.0, cumulusSize(cluster));
        return;
    }
    if (mode > 0.5)
    {
        float3 field = cumulusField(at.xz);
        densities[p] = cumulusAnvil(at, field, cumulusAnvilAmount(at, field), push.stepSize);
        return;
    }
    densities[p] = cumulusDensity(at, 1.0, push.stepSize);
}
