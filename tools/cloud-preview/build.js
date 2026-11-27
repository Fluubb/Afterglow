// Builds a WebGL2 fragment shader from the pack's real cloud sources (a variant directory's files of the same name
// take their place) plus the stub. style 'blocky' (the default) draws Blocky through lib/clouds/blockymarch.glsl;
// 'cumulus' draws Cumulus through lib/clouds/cumulus.glsl and lib/clouds/march.glsl, with the defines lib/clouds.glsl
// sets for it, on the 2D-noise path (no CUMULUS_NOISE_3D, no CLOUD_GROUND, no low-resolution history): the game
// itself reads the baked 3D volume, so the shapes here are the same design but not the same texels.
const fs = require('fs'), path = require('path');
const PACK = path.join(__dirname, '../../src/main/resources/assets/afterglow/builtin/afterglow-default/shaders');
module.exports = function build(variantDir, quality, style, distance) {
  const cumulus = style === 'cumulus';
  if (style && !cumulus && style !== 'blocky') throw new Error('unknown style ' + style);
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
  if (cumulus) return buildCumulus(load, stub, quality, distance || 4000);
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

// Cumulus: the style's part of lib/clouds.glsl (its includes and defines) taken as the pack has it, without the
// low-resolution history, and drawn as cloudsTo draws it. The density reads are counted for the count option.
function buildCumulus(load, stub, quality, distance) {
  const all = fs.readFileSync(path.join(PACK, 'lib/clouds.glsl'), 'utf8');
  const from = all.indexOf('#elif CLOUDS == 4\n') + '#elif CLOUDS == 4\n'.length;
  const to = all.indexOf('\n#endif\n\n// The clouds seen in a direction');
  if (from < 18 || to < from) throw new Error('lib/clouds.glsl: the Cumulus block was not found');
  let block = all.slice(from, to).replace('#include "/lib/clouds/temporal.glsl"', '')
    .replace(/^#include "(.*)"$/gm, (_, f) => load(f))
    .replace('#define CLOUD_DENSITY(p, detail, stepSize) cumulusDensity(p, detail, stepSize)',
      '#define CLOUD_DENSITY(p, detail, stepSize) (gReads++, cumulusDensity(p, detail, stepSize))');
  const lightDefine = '#define CLOUD_LIGHT_DENSITY(p, detail, stepSize) cumulusLightDensity(p, detail, stepSize)';
  // A variant from before the light's own density (variants/before-massive) has no cumulusLightDensity: its light
  // reads then take march.glsl's default, CLOUD_DENSITY, as they did then.
  block = block.replace(lightDefine, /float cumulusLightDensity\(/.test(block)
    ? '#define CLOUD_LIGHT_DENSITY(p, detail, stepSize) (gReads++, cumulusLightDensity(p, detail, stepSize))' : '');
  return `#version 300 es
precision highp float; precision highp int;
#define CLOUD_QUALITY ${quality}
#define CUMULUS_DISTANCE ${distance}
#define CLOUDS 4
${stub}
int gReads = 0;
${block}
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
  vec2 span = layerSpan(cameraPosition.y, rd.y, cloudAltitude(), cumulusLayerTop());
  if (span.x >= 0.0 && span.x <= CUMULUS_FAR) {
    vec4 c = marchClouds(rd, rd, vec2(span.x, min(span.y, CUMULUS_FAR)), 1e9);
    col = col * (1.0 - c.a) + c.rgb;
  }
  fragColor = uCount > 0.5 ? vec4(float(gReads)) : vec4(col, 1.0);
}`;
}
