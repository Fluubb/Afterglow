// The Cumulus clusters as the march reads them: copied line for line from the reading half of the built-in pack's
// lib/clouds/clusters.glsl (each function names its original), which names this copy. The keeper's half (births,
// lives) stays in the pack's shadowcomp3 and shadowcomp4 (the giants' lent shares), which write the image read here.
// CloudMarchDeviceTest runs the pack's GLSL against it.
import cloudmarch.frame;
import cloudmarch.inputs;
import cloudmarch.clouds;

// GLSL's mod(): x - y * floor(x / y), as glslang compiles it (OpFMod, the sign of y); Slang's fmod truncates.
float glslMod(float x, float y)
{
    return spirv_asm { result:$$float = OpFMod $x $y };
}

float2 glslMod(float2 x, float2 y)
{
    return spirv_asm { result:$$float2 = OpFMod $x $y };
}

// clusters.glsl CLUSTER_SIZE
static const float CLUSTER_SIZE = 64.0;

// clusters.glsl CLUSTER_GIANT
static const float CLUSTER_GIANT = 30.0;

// clusters.glsl clusterCell()
float clusterCell()
{
    return 1280.0 * frame.agCumulus.x;
}

// clusters.glsl clusterCellAt()
float2 clusterCellAt(float2 xz)
{
    return (xz + cloudWind()) / clusterCell();
}

// clusters.glsl clusterBase()
float2 clusterBase()
{
    return floor(clusterCellAt(frame.cameraPosition.xz)) - CLUSTER_SIZE * 0.5;
}

// clusters.glsl clusterHash()
float clusterHash(float2 cell, float salt)
{
    float3 p = frac(float3(glslMod(cell, float2(1024.0)), glslMod(salt, 4096.0)) * float3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yzx + 33.33);
    return frac((p.x + p.y) * p.z);
}

// clusters.glsl clusterVelocity()
float2 clusterVelocity()
{
    float a = radians(frame.agClouds.z);
    return float2(cos(a), sin(a)) * 2.1 * frame.agClouds.y;
}

// clusters.glsl CLUSTER_GIANT_RADIUS, CLUSTER_GIANT_EDGE
static const float CLUSTER_GIANT_RADIUS = 0.7;
static const float CLUSTER_GIANT_EDGE = 0.25;
// clusters.glsl CLUSTER_GIANT_WIDE_FROM, CLUSTER_GIANT_WIDE_TO
static const float CLUSTER_GIANT_WIDE_FROM = 0.2;
static const float CLUSTER_GIANT_WIDE_TO = 1.45;

// clusters.glsl clusterTexel()
float4 clusterTexel(int2 texel)
{
    if (texel.x < 0 || texel.y < 0 || texel.x >= int(CLUSTER_SIZE) || texel.y >= int(CLUSTER_SIZE))
    {
        return float4(0.0, 0.0, 0.0, 1.0);
    }
    return clusters.Load(int3(texel, 0));
}

// clusters.glsl clusterGiantDiscs()
float clusterGiantDiscs(float2 uv, inout float4 filtered)
{
    // precise, as the GLSL's: no driver may regroup them.
    precise float2 t = uv * CLUSTER_SIZE - 0.5;
    float2 corner = floor(t);
    precise float2 f = t - corner;
    precise float4 rest = float4(0.0);
    precise float restWeight = 0.0;
    float4 giant = float4(0.0);
    float disc = 0.0;
    for (int k = 0; k < 4; k++)
    {
        float2 o = float2(float(k & 1), float(k >> 1));
        float4 cell = clusterTexel(int2(corner + o));
        precise float size = cell.r > 0.01 ? cell.b / cell.r : 1.0;
        float share = smoothstep(1.5, 3.0, size);
        precise float w = lerp(1.0 - f.x, f.x, o.x) * lerp(1.0 - f.y, f.y, o.y) * (1.0 - share);
        rest += w * cell;
        restWeight += w;
        precise float d = share * (1.0 - smoothstep(CLUSTER_GIANT_RADIUS - CLUSTER_GIANT_EDGE,
                                            CLUSTER_GIANT_RADIUS + CLUSTER_GIANT_EDGE, length(t - corner - o)));
        if (d > disc)
        {
            disc = d;
            giant = cell;
        }
    }
    // The size outside the discs: the other cells' (stored weighted by their towers); where they have none (empty sky,
    // or giants all round), the blended read's, as without the discs.
    precise float outside = rest.r > 0.01 * restWeight && restWeight > 1e-4 ? rest.b / rest.r : filtered.b / filtered.r;
    precise float inside = giant.r > 0.01 ? giant.b / giant.r : 1.0;
    precise float size = lerp(outside, inside, disc * frame.agGiantForm.x);
    float2 nearest = floor(t + 0.5);
    float2 wide = float2(0.0);
    for (int k = 0; k < 9; k++)
    {
        float2 o = float2(float(k % 3 - 1), float(k / 3 - 1));
        float4 cell = clusterTexel(int2(nearest + o));
        precise float cellSize = cell.r > 0.01 ? cell.b / cell.r : 1.0;
        precise float reach = step(0.5, cell.r) * smoothstep(1.5, 3.0, cellSize)
            * (1.0 - smoothstep(CLUSTER_GIANT_WIDE_FROM, CLUSTER_GIANT_WIDE_TO, length(t - nearest - o)));
        wide = max(wide, reach * cell.rg);
    }
    filtered.rg = lerp(filtered.rg, max(rest.rg, wide), frame.agGiantForm.x);
    return size;
}

// clusters.glsl clusterRead() (CLOUD_CLUSTERS: the march runs only where they are kept)
float4 clusterRead(float2 xz, float3 field, bool discs)
{
    float2 uv = (clusterCellAt(xz) - clusterBase() + (field.yz - float2(0.0, 0.5)) * 0.7) / CLUSTER_SIZE;
    float4 now = float4(0.0, 0.0, 0.0, 1.0);
    if (uv.x > 0.0 && uv.x < 1.0 && uv.y > 0.0 && uv.y < 1.0) {
        now = clusters.SampleLevel(uv, 0.0);
    }
    if (discs && frame.agGiantForm.x > 0.0 && now.r > 0.01 && now.b > 1.55 * now.r)
    {
        float size = clusterGiantDiscs(uv, now);
        now.b = size;
    }
    else
    {
        now.b = now.r > 0.01 ? now.b / now.r : 1.0;
    }
    now.r = smoothstep(0.1, 0.55, now.r);
    float cover = -0.3 + smoothstep(0.1, 0.45, now.g) * (0.27 + 0.13 * now.g);
    return lerp(float4(now.r, cover, now.b, now.a), float4(field.x, 0.3 * field.y, now.b, 1.0), frame.rainStrength);
}

// clusters.glsl clusterAt()
float4 clusterAt(float2 xz, float3 field)
{
    return clusterRead(xz, field, true);
}

// clusters.glsl clusterAtBlended()
float4 clusterAtBlended(float2 xz, float3 field)
{
    return clusterRead(xz, field, false);
}
