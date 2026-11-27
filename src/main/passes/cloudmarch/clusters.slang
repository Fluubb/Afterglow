// The Cumulus clusters as the march reads them: copied line for line from the reading half of the built-in pack's
// lib/clouds/clusters.glsl (each function names its original), which names this copy. The keeper's half (births,
// lives) stays in the pack's shadowcomp3, which writes the image read here. CloudMarchDeviceTest runs the pack's GLSL
// against it.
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
    return -float2(cos(a), sin(a)) * 2.1 * frame.agClouds.y;
}

// clusters.glsl clusterAt() (CLOUD_CLUSTERS: the march runs only where they are kept)
float4 clusterAt(float2 xz, float3 field)
{
    float2 uv = (clusterCellAt(xz) - clusterBase() + (field.yz - float2(0.0, 0.5)) * 0.7) / CLUSTER_SIZE;
    float4 now = float4(0.0, 0.0, 0.0, 1.0);
    if (uv.x > 0.0 && uv.x < 1.0 && uv.y > 0.0 && uv.y < 1.0) {
        now = clusters.SampleLevel(uv, 0.0);
    }
    now.b = now.r > 0.01 ? now.b / now.r : 1.0;
    now.r = smoothstep(0.1, 0.55, now.r);
    float cover = -0.3 + smoothstep(0.1, 0.45, now.g) * (0.27 + 0.13 * now.g);
    return lerp(float4(now.r, cover, now.b, now.a), float4(field.x, 0.3 * field.y, now.b, 1.0), frame.rainStrength);
}
