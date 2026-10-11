uniform sampler2D tex;
uniform sampler2D lightmap;
varying vec2 texcoord;
varying vec2 lmcoord;
varying vec4 glcolor;
/* DRAWBUFFERS:05 */
void main() {
    vec4 c = texture2D(tex, texcoord) * glcolor * texture2D(lightmap, lmcoord);
    gl_FragData[0] = vec4(0.5, 0.5, 0.0, c.a);
    gl_FragData[1] = vec4(1.0);
}
