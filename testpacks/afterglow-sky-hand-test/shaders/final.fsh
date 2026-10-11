uniform sampler2D colortex0;
uniform sampler2D colortex5;
uniform sampler2D depthtex0;
uniform sampler2D depthtex2;
varying vec2 texcoord;
void main() {
    vec3 c = texture2D(colortex0, texcoord).rgb;
    if (texture2D(depthtex0, texcoord).r < 0.56) c.g = 1.0;
    if (texture2D(colortex5, texcoord).r > 0.5) c.b = 1.0;
    // depthtex2 never holds the hand: red anywhere means it does.
    if (texture2D(depthtex2, texcoord).r < 0.56) c.r = 1.0;
    gl_FragColor = vec4(c, 1.0);
}
