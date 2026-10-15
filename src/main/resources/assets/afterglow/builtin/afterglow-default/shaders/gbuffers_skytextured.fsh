#version 120
uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;

/* DRAWBUFFERS:0 */
void main() {
    vec4 c = texture2D(gtexture, texcoord) * tint;
    gl_FragData[0] = vec4(c.rgb * 2.5, c.a);
}
