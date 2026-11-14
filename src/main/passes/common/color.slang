// Colour helpers the native passes share. Each one copied from the built-in pack's GLSL names the other copy.

// The brightness of a colour. The same weights as LUMA in the pack's final.fsh; keep both alike.
float luminance(float3 c)
{
    return dot(c, float3(0.2126, 0.7152, 0.0722));
}

// c, or black when any part of it is not a number or is infinite, and never below zero. One broken pixel (the sun,
// a material gone wrong) must not spread through a blur or a histogram.
float3 finiteOr0(float3 c)
{
    if (any(isnan(c)) || any(isinf(c)))
    {
        return float3(0.0, 0.0, 0.0);
    }
    return max(c, float3(0.0, 0.0, 0.0));
}

// Copy of lib/sky.glsl goldenHour(), for the overworld; keep both alike. sunHeight is the sine of the sun's height
// above the horizon, twilight the pack's agTwilight.x (the Golden Hour option).
float goldenHour(float sunHeight, float twilight)
{
    return min(smoothstep(-0.12, 0.0, sunHeight) * (1.0 - smoothstep(0.05, 0.55, sunHeight)) * twilight, 1.0);
}
