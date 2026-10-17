#ifndef EASED_GLSL
#define EASED_GLSL
// Eased world values: things worked out from the world each frame that should change gently rather than jump when
// the world changes (a block placed or broken, the sun moving on). Each is kept per block column (world x and z) of a
// window of EASED_SIZE x EASED_SIZE columns around the camera, in the pack image eased_img, which keeps its texels
// from frame to frame. shadowcomp (right after the shadow pass) moves every texel toward the value it should have now,
// at the pace its channel sets; the later passes read them back, blended between the four nearest columns.
//
// The window wraps around: a column lives at the texel its world x and z give modulo EASED_SIZE, so it stays in the
// same texel while the camera moves. Each texel's alpha is a stamp saying which column it holds; one taken over by a
// column newly come into the window starts from that column's own value instead of easing from another column's.
//
// Channels (rgb):
//   r  the height of the floor under the water, less 64, along the sunlight that comes in through the column at sea
//      level (EASED_FLOOR_SECONDS). Read by easedFloor; used to fade the light shafts out above the floor.
//   g, b  free.
//
// Needs lib/uniforms.glsl. EASED_WORLD is defined where the window exists: it needs the pack's images and the shadow
// map. Without it, callers work the value out directly each frame, unsmoothed.
#if defined IRIS_FEATURE_CUSTOM_IMAGES && defined SHADOWS
#define EASED_WORLD
#endif

const float EASED_SIZE = 128.0;
// How long a floor change takes to show, near enough: the gap closes by about two thirds in this many seconds.
const float EASED_FLOOR_SECONDS = 0.8;

// The column a texel holds this frame: the one of the window centred on the camera that wraps onto it.
vec2 easedColumn(vec2 texel) {
    vec2 base = floor(cameraPosition.xz) - EASED_SIZE * 0.5;
    return base + mod(texel - base, EASED_SIZE);
}

// The texel a column lives in.
vec2 easedTexel(vec2 column) {
    return mod(column, EASED_SIZE);
}

// Which column a texel holds, as a whole number from 1 to 1024 (exact in a half float): the column's tile of
// EASED_SIZE blocks, modulo 32 each way. 0, which a new image holds, is no column.
float easedStamp(vec2 column) {
    vec2 tile = mod(floor(column / EASED_SIZE), 32.0);
    return 1.0 + tile.x + tile.y * 32.0;
}

// The fraction of the way from an old value to a new one to go this frame, for a channel that takes about seconds.
float easeStep(float seconds) {
    return 1.0 - exp(-frameTime / seconds);
}

#if defined EASED_WORLD && !defined EASED_WRITER
uniform sampler2D eased_sampler;

// An eased value at a world point (x and z), blended between the four nearest columns. False where any of them is
// not in the window yet, so the caller can fall back on working the value out directly.
bool easedAt(vec2 world, out vec3 value) {
    vec2 q = world - 0.5;
    vec2 c = floor(q);
    vec2 f = q - c;
    vec3 sum = vec3(0.0);
    const vec2 CORNERS[4] = vec2[4](vec2(0.0, 0.0), vec2(1.0, 0.0), vec2(0.0, 1.0), vec2(1.0, 1.0));
    for (int i = 0; i < 4; i++) {
        vec2 column = c + CORNERS[i];
        // Read at the texel's centre: the filtered read gives exactly its value.
        vec4 v = texture2D(eased_sampler, (easedTexel(column) + 0.5) / EASED_SIZE);
        if (v.a != easedStamp(column)) {
            value = vec3(0.0);
            return false;
        }
        vec2 w = mix(1.0 - f, f, CORNERS[i]);
        sum += v.rgb * w.x * w.y;
    }
    value = sum;
    return true;
}

// The eased floor height under the water for light that came in through the surface at entry (world xz at sea level).
bool easedFloor(vec2 entry, out float height) {
    vec3 v;
    bool known = easedAt(entry, v);
    height = v.r + 64.0;
    return known;
}
#endif
#endif
