#ifndef CLOUDS_SHADOW_GLSL
#define CLOUDS_SHADOW_GLSL
// The shade Cumulus casts on the ground in the sun (Cloud Shadows, agCloudMix2.w): lib/lighting.glsl's shadowAt
// multiplies the sunlight by it, so terrain, entities and water share it, at every distance. Overworld, Cumulus only.
// The GLSL clouds' own code, not the march's: no Slang copy.
#include "/lib/clouds/cumulus.glsl"

// The billows at c as the sky's region reads them, from the noise the clouds are drawn with. cumulus.glsl leaves the
// noise volume out of the programs that do not march (they read the 2D noise for their reflected clouds); the shade
// reads it there too, or water and the shore beside it would carry different shade.
#if defined CUMULUS_NOISE_3D && defined CLOUDS_NO_MARCH
uniform sampler3D cloud_noise_sampler;

// The volume's texel mapping, copied from cumulus.glsl's cumulusVolumeAt (not declared in these programs).
float cloudShadowBillowsAt(vec3 c) {
    return texture3D(cloud_noise_sampler, (0.5 + fract(c / 8.0) * 128.0) / 129.0).r;
}

// The region read and blend, copied from cumulus.glsl's cumulusBase.
float cloudShadowBillows(vec3 c, vec2 region) {
    float v = cloudShadowBillowsAt(cumulusRegionRead(c, region.x));
    if (region.y > 0.0) {
        v = cumulusRegionBlend(vec4(v), vec4(cloudShadowBillowsAt(cumulusRegionRead(c, region.x + 1.0))), region.y).x;
    }
    return v;
}
#else
float cloudShadowBillows(vec3 c, vec2 region) {
    return cumulusBase(c, region);
}
#endif

// How much of the sun reaches a world point (relative to the world's origin) past the Cumulus: 1 in full sun, down to
// 0.05 under the deepest cloud. The point is carried toward the sun to 20 blocks above the cloud base, and the clouds
// are read there in 2D: the cluster, the cover and one read of the billows, with a soft edge for the penumbra. No
// curvature: the shade that matters is near. None while the sun is below about 12 degrees (a long shadow from a 2D
// read would slide across the land), under rain (the sky is grey already), at night (the moon casts none) and for
// points at or above the clouds.
float cloudShadowAt(vec3 worldPos) {
    vec3 toSun = mat3(gbufferModelViewInverse) * normalize(sunPosition);
    float layer = cloudAltitude() + 20.0;
    float fade = agCloudMix2.w * smoothstep(0.2, 0.35, toSun.y) * (1.0 - rainStrength)
        * (1.0 - smoothstep(layer - 40.0, layer, worldPos.y));
    if (fade <= 0.0) {
        return 1.0;
    }
    // Past the return above, toSun.y >= 0.2 and the point lies below the layer.
    vec3 at = worldPos + toSun * ((layer - worldPos.y) / toSun.y);
    // The shapes' point as cumulusBody makes it at 20 blocks above the base: carried by the wind, leaned downwind as
    // the wind aloft does (0.3 blocks a block up at Cloud Speed 1) and warped. Copied from cumulusBody, which is not
    // factored, as it is kept line for line with its Slang copy: a change to its wind, lean or warp is made here too.
    vec3 p = vec3(at.x, layer, at.z) + vec3(cloudWind().x, 0.0, cloudWind().y);
    p.xz += normalize(cloudWind() + vec2(1e-4, 0.0)) * 0.3 * agClouds.y * 20.0;
    vec2 warp = texture2D(noisetex, p.xz / 2048.0 + cumulusTime() * 0.0004).rg - 0.5;
    p.xz += warp * 30.0;
    vec3 field = cumulusField(at.xz);
    vec4 cluster = clusterAt(at.xz, field);
    float towers = cumulusTowers(cluster);
    float threshold = 1.0 - cumulusCover(cluster, towers) + 0.02;
    float cloud = smoothstep(threshold - 0.08, threshold + 0.08,
        cloudShadowBillows(p / cumulusFeature(), cumulusRegion(field.z)));
    // Puffs let some light through; towers and giants hardly any.
    float depth = mix(0.8, 0.95, max(towers, smoothstep(1.5, 3.0, cumulusSize(cluster))));
    return 1.0 - depth * cloud * fade;
}
#endif
