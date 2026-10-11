#version 120
uniform sampler2D colortex0;
uniform sampler2D colortex4;
uniform sampler2D noisetex;
uniform sampler2D depthtex0;
uniform sampler2D depthtex1;
varying vec2 texcoord;

/* DRAWBUFFERS:0 */
void main() {
    vec3 color = texture2D(colortex0, texcoord).rgb;

    // depthtex1 is the scene without translucent geometry: where the two differ, something translucent is in front.
    float translucent = texture2D(depthtex1, texcoord).r - texture2D(depthtex0, texcoord).r;
    color += vec3(0.0, 0.0, clamp(translucent * 400.0, 0.0, 0.6));

    // A strip along the top: the noise texture, the stage texture, and the fog state.
    if (texcoord.y > 0.9) {
        if (texcoord.x < 0.33) {
            color = texture2D(noisetex, texcoord * 6.0).rgb;
        } else if (texcoord.x < 0.66) {
            color = texture2D(colortex4, texcoord * 6.0).rgb;
        } else {
            color = vec3(clamp((gl_Fog.end - gl_Fog.start) / 512.0, 0.0, 1.0), gl_Fog.color.g,
                         clamp(gl_Fog.scale * 100.0, 0.0, 1.0));
        }
    }
    gl_FragData[0] = vec4(color, 1.0);
}
