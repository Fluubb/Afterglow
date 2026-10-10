#version 120
uniform sampler2D texture;
varying vec2 texcoord;
varying vec4 tint;
varying vec3 normal;
varying vec4 tangent;
varying vec2 midcoord;
varying float blockId;

/* DRAWBUFFERS:0123 */
void main() {
    vec4 albedo = texture2D(texture, texcoord) * tint;
    vec3 idColor = albedo.rgb;
    if (blockId > 100.5 && blockId < 101.5) idColor = vec3(1.0, 0.0, 0.0);
    if (blockId > 101.5 && blockId < 102.5) idColor = vec3(0.0, 0.0, 1.0);
    if (blockId > 102.5 && blockId < 103.5) idColor = vec3(1.0, 1.0, 0.0);
    if (blockId > 103.5 && blockId < 104.5) idColor = vec3(0.0, 1.0, 1.0);
    gl_FragData[0] = vec4(idColor, albedo.a);
    gl_FragData[1] = vec4(normal * 0.5 + 0.5, 1.0);
    gl_FragData[2] = vec4(tangent.xyz * 0.5 + 0.5, tangent.w * 0.5 + 0.5);
    // Distance from the sprite centre, scaled so a 16-pixel sprite in a 1024 atlas spans 0..1.
    gl_FragData[3] = vec4(abs(texcoord - midcoord) * 128.0, 0.0, 1.0);
}
