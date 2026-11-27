#ifndef WEATHER_GLSL
#define WEATHER_GLSL
// The weather front (shaders.properties, the day plan): while one day's weather gives way to the next, the new clouds
// come in first on the upwind horizon and pass over the camera. agWeatherFront: x the coverage scale of the type the
// sky comes from, y the one it goes to (equal while no front travels), z where the front is (blocks upwind of the
// camera along Wind Direction; +w as the change starts at the camera, -w as it ends there), w how wide it is. The native cloud march does not copy this file: the
// Cumulus clouds take the front through their clusters' births (lib/clouds/clusters.glsl), the march only reads them.

// How much more (or less) cloud the place rel (world x/z from the camera) has than the camera's own, for the front:
// 1 at the camera, and everywhere while no change is under way, so Cloud Coverage reads as it always did.
float weatherFrontCover(vec2 rel) {
    if (agWeatherFront.x == agWeatherFront.y) {
        return 1.0;
    }
    // Wind Direction (agClouds.z, degrees from east toward south) is where the wind carries things: upwind is opposite.
    float a = radians(agClouds.z);
    vec2 upwind = -vec2(cos(a), sin(a));
    float w = agWeatherFront.w;
    float local = smoothstep(-w, w, dot(rel, upwind) - agWeatherFront.z);
    float here = smoothstep(-w, w, -agWeatherFront.z);
    float hereCover = mix(agWeatherFront.x, agWeatherFront.y, here);
    // Where the camera's own sky has no cloud to scale, the front has nothing to say.
    if (hereCover <= 1e-3) {
        return 1.0;
    }
    return mix(agWeatherFront.x, agWeatherFront.y, local) / hereCover;
}
#endif
