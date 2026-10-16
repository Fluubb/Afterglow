#version 120
uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    vec4 c = texture2D(gtexture, texcoord) * tint;
    gl_FragData[0] = vec4(pow(c.rgb, vec3(2.2)) * 2.5, c.a);
}
