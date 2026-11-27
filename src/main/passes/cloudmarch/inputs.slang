// What the cloud march reads besides the frame block. CloudMarchPass.java binds them.

// The pack's noise texture (noisetex: textures/cloud_noise.png), read with a linear sampler that repeats.
[[vk::binding(8, 0)]] Sampler2D noise2d;
// The pack's Cumulus noise volume (cloud_noise_img, 129^3 rgba8, baked by its shadowcomp1), linear, clamped.
[[vk::binding(9, 0)]] Sampler3D noise3d;
// The ground the clouds part round (cloud_smooth_img, r32f 128 x 128, from the cloudground pass), texel by texel.
[[vk::binding(10, 0)]] Sampler2D ground;
// The held ground (cloud_held_img, rgba32f 128 x 128, height in r) the mountain band lies over, texel by texel.
[[vk::binding(11, 0)]] Sampler2D held;
// The Cumulus clusters as they are now (cloud_cluster_now_img, rgba16f 64 x 64, written each frame by the pack's
// shadowcomp3), linear and clamped as the pack reads its float images.
[[vk::binding(12, 0)]] Sampler2D clusters;
