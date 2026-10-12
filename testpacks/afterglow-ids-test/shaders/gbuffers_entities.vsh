uniform int entityId;
varying vec2 texcoord;
varying float vertexSawCow;
void main() {
    gl_Position = ftransform();
    texcoord = (gl_TextureMatrix[0] * gl_MultiTexCoord0).xy;
    vertexSawCow = entityId == 50001 ? 1.0 : 0.0;
}
