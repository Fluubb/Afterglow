uniform sampler2D tex;
varying vec2 texcoord;
varying vec4 glcolor;
/* DRAWBUFFERS:05 */
void main() {
    vec4 c = texture2D(tex, texcoord) * glcolor;
    if (c.a < 0.1) discard;
    float grey = dot(c.rgb, vec3(0.333));
    gl_FragData[0] = vec4(grey, grey * 0.5, 0.0, 1.0);
    gl_FragData[1] = vec4(1.0);
}
