#version 120
// Keeps only red in the right half of the shadow map's colour: see shaders.properties.
uniform sampler2D shadowcolor0;
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec4 color = texture2D(shadowcolor0, texcoord);
    gl_FragData[0] = texcoord.x > 0.5 ? vec4(1.0, 0.0, 0.0, 1.0) * color : color;
}
