#version 120
uniform sampler2D colortex3;
uniform float viewWidth;
uniform float viewHeight;
varying vec2 texcoord;

/* DRAWBUFFERS:3 */
void main() {
    vec2 px = 3.0 / vec2(viewWidth, viewHeight);
    vec3 sum = texture2D(colortex3, texcoord).rgb * 4.0;
    sum += texture2D(colortex3, texcoord + vec2(px.x, 0.0)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord - vec2(px.x, 0.0)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord + vec2(0.0, px.y)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord - vec2(0.0, px.y)).rgb * 2.0;
    sum += texture2D(colortex3, texcoord + px).rgb;
    sum += texture2D(colortex3, texcoord - px).rgb;
    sum += texture2D(colortex3, texcoord + vec2(px.x, -px.y)).rgb;
    sum += texture2D(colortex3, texcoord - vec2(px.x, -px.y)).rgb;
    gl_FragData[0] = vec4(sum / 16.0, 1.0);
}
