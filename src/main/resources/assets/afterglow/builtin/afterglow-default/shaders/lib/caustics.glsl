#ifndef CAUSTICS_GLSL
#define CAUSTICS_GLSL
#if !defined NETHER && !defined END
// How much the sunlight the waves focus brightens the ground under the water at groundView, or dims it between the
// bright lines, as a share of its light: below 0 dims. normal is the ground's (view space); below is how deep under
// the surface it lies.
float causticLight(vec3 groundView, vec3 normal, float below, float skyLight) {
    if (below <= 0.0) {
        return 0.0;
    }
    vec3 ground = (gbufferModelViewInverse * vec4(groundView, 1.0)).xyz + cameraPosition;
    // The pattern is cast along the light from a fixed height, so it stays put on the world wherever the camera is
    // and lies the same way on the floor and up the faces it reaches.
    vec2 entry = causticEntry(ground, mat3(gbufferModelViewInverse) * normalize(shadowLightPosition), ground.y + below);
#ifdef SHADOWS
    // Read from just off the surface with a bias, as its shadow is: read at the surface itself, the floor would
    // shade itself in bands that sweep about as the camera moves.
    vec3 sp;
    float bias;
    float sun = shadowCoord(groundView, normal, sp, bias) ? step(sp.z - bias, texture2D(shadowtex0, sp.xy).r) : 1.0;
#else
    float sun = shadowFromSkyLight(skyLight);
#endif
    // Only on faces the light falls on: a face edge-on to it would stretch the pattern into streaks. None at the
    // very edge, where the water is too thin to focus anything, and fading in deep water.
    float facing = smoothstep(0.25, 0.7, dot(normal, normalize(shadowLightPosition)));
    float strength = dayAmount() * (1.0 - rainStrength) * sun * facing * smoothstep(0.0, 0.6, below)
        * exp(-below * 0.12);
    return (caustics(entry) - 0.35) * 0.9 * strength * agWaterMix.y;
}
#endif
#endif
