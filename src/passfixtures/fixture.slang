// The test fixture for native passes: the same shape as fixture.comp, so both languages must give the same manifest.
import common.frame;

[[vk::binding(1, 0)]] Sampler2D source;
[[vk::binding(2, 0)]] [[vk::image_format("rgba16f")]] RWTexture2D<float4> target;

struct Push
{
    int2 size;
    float scale;
};
[[vk::push_constant]] Push push;

[[vk::constant_id(0)]] const int LEVELS = 6;

[shader("compute")]
[numthreads(8, 8, 1)]
void fixture(uint3 id : SV_DispatchThreadID)
{
    int2 p = int2(id.xy);
    if (p.x >= push.size.x || p.y >= push.size.y)
    {
        return;
    }
    target[p] = source.Load(int3(p, 0)) * push.scale * float(LEVELS) * frame.viewSize.z;
}
