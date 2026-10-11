varying vec4 glcolor;
/* DRAWBUFFERS:0 */
void main() {
    gl_FragData[0] = vec4(0.0, 0.55, 0.55, glcolor.a);
}
