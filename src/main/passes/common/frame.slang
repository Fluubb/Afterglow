// The frame block every native pass has at binding 0. core's PassFrame fills it; PassFrameTest checks its offsets
// against the manifest the build reads back from the SPIR-V, so the two cannot drift apart.

struct PassFrame
{
    float4 viewSize;      // width, height, 1/width, 1/height of the render
    float4 exposureMix;   // the pack's agExposureMix; w is the metering mode
    float frameTime;      // seconds the last frame took
    float exposureDarken; // the pack's agExposureDarken
    float sunHeight;      // the sun's height above the horizon, -1 to 1
    float twilight;       // the pack's agTwilight.x
};

[[vk::binding(0, 0)]] ConstantBuffer<PassFrame> frame;
