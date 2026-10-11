#version 120
// Translucent terrain drawn by the pack. Three things show that each part of the stage works:
// - colour runs from turquoise to deep blue with how far the ground is behind the surface (depthtex1);
// - the stripes the opaque stage wrote into colortex4 dim it (a buffer this stage does not write);
// - thin horizontal slits are cut out by alphaTest, and "blend=off" makes the rest fully opaque.
uniform sampler2D depthtex1;
uniform sampler2D colortex4;
uniform float viewWidth;
uniform float viewHeight;
uniform float near;
uniform float far;

float linearDepth(float depth) {
    return 2.0 * near * far / (far + near - (depth * 2.0 - 1.0) * (far - near));
}

/* DRAWBUFFERS:0 */
void main() {
    vec2 uv = gl_FragCoord.xy / vec2(viewWidth, viewHeight);
    float behind = linearDepth(texture2D(depthtex1, uv).r) - linearDepth(gl_FragCoord.z);
    vec3 color = mix(vec3(0.2, 0.9, 0.8), vec3(0.0, 0.1, 0.5), clamp(behind / 6.0, 0.0, 1.0));
    color *= 0.6 + 0.4 * texture2D(colortex4, uv).r;
    float alpha = fract(gl_FragCoord.y / 48.0) < 0.12 ? 0.2 : 0.7;
    gl_FragData[0] = vec4(color, alpha);
}
