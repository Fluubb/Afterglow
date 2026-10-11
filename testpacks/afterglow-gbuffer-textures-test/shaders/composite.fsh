#version 120
// Leaves a coarse checker in colortex5. The terrain program reads it in the next frame's main pass: a colour
// buffer that no gbuffer program writes, sampled while the pass is open.
varying vec2 texcoord;

/* DRAWBUFFERS:5 */
void main() {
    vec2 cell = floor(texcoord * vec2(8.0, 4.0));
    float on = mod(cell.x + cell.y, 2.0);
    gl_FragData[0] = vec4(vec3(0.35 + 0.65 * on), 1.0);
}
