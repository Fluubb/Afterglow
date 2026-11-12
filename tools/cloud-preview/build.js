// Builds a WebGL2 fragment shader from the pack's real Blocky sources (a variant directory's files of the same name
// take their place) plus the stub.
const fs = require('fs'), path = require('path');
const PACK = path.join(__dirname, '../../src/main/resources/assets/afterglow/builtin/afterglow-default/shaders');
module.exports = function build(variantDir, quality) {
  const seen = new Set();
  function load(inc) {
    if (inc === '/lib/fog.glsl') return '';
    if (seen.has(inc)) return '';
    seen.add(inc);
    let file = path.join(PACK, inc);
    if (variantDir && fs.existsSync(path.resolve(__dirname, variantDir, path.basename(inc)))) file = path.resolve(__dirname, variantDir, path.basename(inc));
    return fs.readFileSync(file, 'utf8').replace(/^#include "(.*)"$/gm, (_, f) => load(f));
  }
  // The pack's sky, without the sun's disc and the stars (which need more of the game than the stub gives).
  let sky = fs.readFileSync(path.join(PACK, 'lib/sky.glsl'), 'utf8');
  const cut = sky.indexOf('#if !defined NETHER && !defined END\n// The sky turns');
  const ambient = sky.lastIndexOf('\n\n', sky.indexOf('vec3 skyAmbient()'));
  const sunSeen = sky.indexOf('\n}\n', sky.indexOf('vec3 skyAmbient()')) + 3;
  sky = sky.slice(0, cut) + sky.slice(ambient, sunSeen) + '\n#endif\n';
  const stub = fs.readFileSync(path.join(__dirname, 'stub.glsl'), 'utf8').replace('//SKY', () => sky);
  const defs = variantDir && fs.existsSync(path.resolve(__dirname, variantDir, 'defs.glsl')) ? fs.readFileSync(path.resolve(__dirname, variantDir, 'defs.glsl'), 'utf8')
    : '#define CLOUD_STYLE_SIGMA uSigma\n#define CLOUD_LIGHT_REACH 1.25\n';
  // The pack's Blocky march with everything it includes, counting the reads of the cells' noise.
  const clouds = 'int gReads = 0;\n' + load('/lib/clouds/blockymarch.glsl').replace('return texture2D(noisetex, (cell + 0.5) / 256.0).r;', 'gReads++; return texture2D(noisetex, (cell + 0.5) / 256.0).r;');
  return `#version 300 es
precision highp float; precision highp int;
#define CLOUD_QUALITY ${quality}
#define CLOUDS 3
${stub}
#define CLOUD_DENSITY(p, detail, stepSize) blockyDensity(p, detail, stepSize)
${defs}
${clouds}
uniform float uCount; uniform vec2 uRes; uniform vec2 uYawPitch; uniform vec2 uJitter;
out vec4 fragColor;
void main() {
  vec2 ndc = ((gl_FragCoord.xy + uJitter) / uRes) * 2.0 - 1.0;
  float t = tan(radians(uFov) * 0.5);
  vec3 rd = normalize(vec3(ndc.x * t * uRes.x / uRes.y, ndc.y * t, -1.0));
  float cp = cos(uYawPitch.y), sp = sin(uYawPitch.y), cy = cos(uYawPitch.x), sy = sin(uYawPitch.x);
  rd = vec3(rd.x, rd.y * cp - rd.z * sp, rd.y * sp + rd.z * cp);
  rd = vec3(rd.x * cy + rd.z * sy, rd.y, -rd.x * sy + rd.z * cy);
  vec3 col = skyColor(rd);
  col += sunDiscColor() * smoothstep(0.9994, 0.9998, dot(rd, normalize(sunDirW)));
  vec2 span = layerSpan(cameraPosition.y, rd.y, cloudAltitude(), cloudAltitude() + cloudDepth());
  if (span.x >= 0.0) {
    vec4 c = marchBlocky(rd, rd, span, 1e9);
    col = col * (1.0 - c.a) + c.rgb;
  }
  fragColor = uCount > 0.5 ? vec4(float(gReads)) : vec4(col, 1.0);
}`;
};
