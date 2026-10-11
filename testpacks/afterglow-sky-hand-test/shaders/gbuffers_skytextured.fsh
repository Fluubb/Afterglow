uniform sampler2D tex;
varying vec2 texcoord;
/* DRAWBUFFERS:0 */
void main() {
    vec4 c = texture2D(tex, texcoord);
    gl_FragData[0] = vec4(1.0, 0.0, 1.0, max(c.r, max(c.g, c.b)));
}
