uniform sampler2D tex;
uniform int entityId;
uniform int blockEntityId;
varying vec2 texcoord;
varying float vertexSawCow;
/* DRAWBUFFERS:0 */
void main() {
    float shade = 0.4 + 0.6 * dot(texture2D(tex, texcoord).rgb, vec3(0.333));
    if (texture2D(tex, texcoord).a < 0.1) discard;
    vec3 c = vec3(1.0, 0.0, 1.0);
    if (entityId == 50001) c = vertexSawCow > 0.5 ? vec3(0.0, 1.0, 0.0) : vec3(0.0, 1.0, 1.0);
    if (entityId == 50002) c = vec3(1.0, 1.0, 0.0);
    if (blockEntityId != 0) c = vec3(0.0);
    gl_FragData[0] = vec4(c * shade, 1.0);
}
