// The ground under Cumulus clouds, held and shaped (the built-in pack's lib/clouds/ground.glsl). The pack's
// shadowcomp2 scatters what the shadow map sees into ground; then:
//   hold   one thread a texel: this frame's scatter and the land the camera saw (view, emptied for the next
//          frame) go into held, where a top that rises is taken at once and one that sinks eases down over about
//          three seconds. Each texel keeps the world column it holds (g, b), and starts again when that changes.
//   shape  one 16x16 tile a work group: the held tops widened by the gap's reach across x then z, and softened by a
//          Gaussian 1.5 texels wide across x then z, into smooth, which the clouds read. The tile and an 8-texel
//          border are loaded into shared memory once, so the four steps never go back to memory.
// Carried over from the pack's shadowcomp3 (hold) and shadowcomp4 to 7 (shape), which this pass replaced; the
// GLSL copy in src/passfixtures/groundref.comp is run against it on a Vulkan device (NativePassesDeviceTest).
// CloudGroundPass.java binds the images and fills the push constants.

[[vk::binding(1, 0)]] [[vk::image_format("r32ui")]] RWTexture2D<uint> ground;
[[vk::binding(2, 0)]] [[vk::image_format("r32ui")]] RWTexture2D<uint> view;
[[vk::binding(3, 0)]] [[vk::image_format("rgba32f")]] RWTexture2D<float4> held;
[[vk::binding(4, 0)]] [[vk::image_format("r32f")]] RWTexture2D<float> smooth;

struct Push
{
    float2 camera;   // the camera's world x and z, as the pack's cameraPosition.xz
    float frameTime; // seconds the last frame took
    float wrap;      // the pack's agCloudWrap (Cloud Wrap)
};
[[vk::push_constant]] Push push;

// Texels each way (the pack's images are 128 x 128; CloudGroundPass checks).
static const int SIZE = 128;
// Blocks to a texel.
static const float CELL = 4.0;

// The gap's widest reach, in texels: Cloud Wrap's largest value is 2, ceil((4 + 8 * 2) / 4) = 5.
static const int MAX_REACH = 5;
static const int SOFTEN = 3;
static const int TILE = 16;
static const int BORDER = MAX_REACH + SOFTEN;
static const int REGION = TILE + 2 * BORDER;

// The world column (in texels) that texel t of the map holds now: of all the columns sharing it, the one in the
// window round the camera.
int2 column(int2 t)
{
    int2 start = int2(floor(push.camera / CELL)) - int2(SIZE / 2);
    return start + ((t - start) & (SIZE - 1));
}

[shader("compute")]
[numthreads(8, 8, 1)]
void hold(uint3 id : SV_DispatchThreadID)
{
    int2 t = int2(id.xy);
    if (t.x >= SIZE || t.y >= SIZE)
        return;
    int2 c = column(t);
    // What the shadow map saw this frame, and what the camera saw last frame (taken, and emptied for the next).
    uint v = max(ground[t], view[t]);
    view[t] = 0u;
    // Nothing seen: well below any cloud (the blur after mixes this in, so not so far below that it swamps a peak).
    float seen = v == 0u ? -200.0 : float(v) - 64.0;
    float4 last = held[t];
    float h;
    float2 stamp = float2(c) + 0.5;
    if (last.g != stamp.x || last.b != stamp.y || seen > last.r)
        h = seen;
    else
        h = lerp(last.r, seen, 1.0 - exp(-push.frameTime / 3.0));
    held[t] = float4(h, stamp, 0.0);
}

groupshared float a[REGION][REGION];
groupshared float b[REGION][REGION];

// The texel of the map at region position p of the tile whose region starts at origin (wrapped round the map).
int2 texelAt(int2 origin, int2 p)
{
    return (origin + p) & (SIZE - 1);
}

// Whether the texel at region position q holds the column that is k texels along dir from the one at p: across the
// map's edge a texel holds a column on the far side of the camera, which is left out.
bool along(int2 origin, int2 p, int2 dir, int k)
{
    return all(column(texelAt(origin, p + dir * k)) == column(texelAt(origin, p)) + dir * k);
}

// The highest of src within reach of p along dir.
float widen(int2 origin, int2 p, int2 dir, int reach, bool fromA)
{
    float top = fromA ? a[p.y][p.x] : b[p.y][p.x];
    for (int k = -reach; k <= reach; k++)
    {
        int2 q = p + dir * k;
        if (along(origin, p, dir, k))
            top = max(top, fromA ? a[q.y][q.x] : b[q.y][q.x]);
    }
    return top;
}

// src softened along dir: a Gaussian 1.5 texels wide.
float soften(int2 origin, int2 p, int2 dir, bool fromA)
{
    float sum = 0.0;
    float weights = 0.0;
    for (int k = -SOFTEN; k <= SOFTEN; k++)
    {
        int2 q = p + dir * k;
        if (along(origin, p, dir, k))
        {
            float w = exp(-float(k * k) / 4.5);
            sum += (fromA ? a[q.y][q.x] : b[q.y][q.x]) * w;
            weights += w;
        }
    }
    return sum / weights;
}

[shader("compute")]
[numthreads(TILE, TILE, 1)]
void shape(uint3 group : SV_GroupID, uint3 local : SV_GroupThreadID)
{
    int2 origin = int2(group.xy) * TILE - BORDER;
    int thread = int(local.y) * TILE + int(local.x);
    static const int THREADS = TILE * TILE;
    static const int CELLS = REGION * REGION;
    // The gap's reach, in texels, rounded up.
    int reach = min(int(ceil((4.0 + 8.0 * push.wrap) / CELL)), MAX_REACH);

    for (int i = thread; i < CELLS; i += THREADS)
    {
        int2 p = int2(i % REGION, i / REGION);
        a[p.y][p.x] = held[texelAt(origin, p)].r;
    }
    GroupMemoryBarrierWithGroupSync();
    // Widened across x where widening across z will need it: x inside the reach, every row.
    for (int i = thread; i < CELLS; i += THREADS)
    {
        int2 p = int2(i % REGION, i / REGION);
        if (p.x >= MAX_REACH && p.x < REGION - MAX_REACH)
            b[p.y][p.x] = widen(origin, p, int2(1, 0), reach, true);
    }
    GroupMemoryBarrierWithGroupSync();
    // Widened across z where softening across x will need it.
    for (int i = thread; i < CELLS; i += THREADS)
    {
        int2 p = int2(i % REGION, i / REGION);
        if (p.x >= MAX_REACH && p.x < REGION - MAX_REACH && p.y >= MAX_REACH && p.y < REGION - MAX_REACH)
            a[p.y][p.x] = widen(origin, p, int2(0, 1), reach, false);
    }
    GroupMemoryBarrierWithGroupSync();
    // Softened across x where softening across z will need it: the tile's columns, its rows and SOFTEN more.
    for (int i = thread; i < CELLS; i += THREADS)
    {
        int2 p = int2(i % REGION, i / REGION);
        if (p.x >= BORDER && p.x < REGION - BORDER && p.y >= MAX_REACH && p.y < REGION - MAX_REACH)
            b[p.y][p.x] = soften(origin, p, int2(1, 0), true);
    }
    GroupMemoryBarrierWithGroupSync();
    int2 p = int2(local.xy) + BORDER;
    smooth[texelAt(origin, p)] = soften(origin, p, int2(0, 1), false);
}
