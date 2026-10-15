#version 120
uniform sampler2D gtexture;
varying vec2 texcoord;
varying vec4 tint;
varying float isWater;

void main() {
    vec4 c = texture2D(gtexture, texcoord) * tint;
    if (c.a < 0.1 || isWater > 0.5) {
        discard;
    }
    gl_FragData[0] = c;
}
