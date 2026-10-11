uniform sampler2D colortex0;
uniform sampler2D colortex4;
uniform sampler2D colortex5;
uniform sampler2D colortex6;
uniform sampler2D colortex7;
varying vec2 texcoord;
void main() {
    vec3 c = texture2D(colortex0, texcoord).rgb;
    if (texture2D(colortex4, texcoord).r > 0.5) c = vec3(1.0, 0.0, 1.0);
    if (texture2D(colortex5, texcoord).r > 0.5) c = vec3(1.0, 1.0, 0.0);
    if (texture2D(colortex6, texcoord).r > 0.5) c = vec3(0.0, 1.0, 1.0);
    if (texture2D(colortex7, texcoord).r > 0.5) c = vec3(0.0, 0.0, 1.0);
    gl_FragColor = vec4(c, 1.0);
}
