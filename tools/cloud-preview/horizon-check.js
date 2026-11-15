// Numeric checks of the built-in pack's far surface (lib/horizon.glsl) and of layerSpan (lib/clouds/common.glsl),
// run as GLSL: a WebGL2 fragment shader built from the pack's real sources (headless Chromium, software), each case
// drawn to one float texel and read back.
//   node horizon-check.js
// Prints PASS or FAIL per case and exits non-zero on a failure. Needs Playwright with Chromium.
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const PACK = path.join(__dirname, '../../src/main/resources/assets/afterglow/builtin/afterglow-default/shaders');

// A function's whole text, cut from a source by its signature's start.
function cut(source, start) {
  const from = source.indexOf(start);
  if (from < 0) throw new Error('not found in the pack: ' + start);
  return source.slice(from, source.indexOf('\n}\n', from) + 3);
}

// Each case: the eye's height, a GLSL expression (a vec4) and what its components must be.
const near = (want, tolerance = 2) => v => Math.abs(v - want) <= tolerance;
const CASES = [
  { name: 'A: a level ray from y 70 misses the surface', eye: 70, glsl: 'vec4(horizonHit(70.0, 0.0, 63.0))', want: [near(-1, 0)] },
  { name: 'B: a ray going down by 0.02 from y 70 meets it at 425', eye: 70, glsl: 'vec4(horizonHit(70.0, -0.02, 63.0))', want: [near(425)] },
  { name: 'C: with the eye at y 40 the surface is at 36', eye: 40, glsl: 'vec4(horizonLevel())', want: [near(36, 0.01)] },
  { name: 'D: the edge from y 70 lies between 0.0150 and 0.0156 down', eye: 70,
    glsl: 'vec4(horizonHit(70.0, -0.0150, 63.0), horizonHit(70.0, -0.0156, 63.0), 0.0, 0.0)', want: [near(-1, 0), v => v > 0] },
  { name: 'E: a ray going down by 0.01 passes over the edge and enters the layer at 4478', eye: 70,
    glsl: 'vec4(layerSpan(70.0, -0.01, 192.0, 4000.0), 0.0, 0.0)', want: [near(4478), v => v > 4478] },
  { name: 'F: a ray going down by 0.02 meets the surface, and no cloud', eye: 70,
    glsl: 'vec4(layerSpan(70.0, -0.02, 192.0, 4000.0), 0.0, 0.0)', want: [near(-1, 0), near(-1, 0)] },
  { name: 'G: a rising ray enters and leaves the layer where it did before', eye: 70,
    glsl: 'vec4(layerSpan(70.0, 0.05, 192.0, 4000.0), layerSpanBefore(70.0, 0.05, 192.0, 4000.0))',
    want: [v => v > 0, v => v > 0, v => v > 0, v => v > 0], all: v => v[0] === v[2] && v[1] === v[3] },
];

// layerSpan as it was on the commit before the far surface, for case G.
const LAYER_SPAN_BEFORE = `vec2 layerSpanBefore(float eyeY, float dirY, float bottom, float top) {
    vec2 b = shellHits(eyeY, dirY, bottom);
    vec2 t = shellHits(eyeY, dirY, top);
    vec2 span;
    if (eyeY < bottom) {
        if (dirY <= 0.0 || b.x < 0.0) {
            return vec2(-1.0);
        }
        span = vec2(b.x, t.x);
    } else if (eyeY > top) {
        if (t.x < 0.0) {
            return vec2(-1.0);
        }
        span = vec2(t.x, b.x >= 0.0 ? b.x : t.y);
    } else {
        span = vec2(0.0, dirY > 0.0 ? t.x : (b.x >= 0.0 ? b.x : t.x));
    }
    if (span.y < 0.0 || span.x > 16000.0) {
        return vec2(-1.0);
    }
    return vec2(span.x, min(span.y, 16000.0));
}`;

function build() {
  const horizonFile = path.join(PACK, 'lib/horizon.glsl');
  if (!fs.existsSync(horizonFile)) throw new Error('lib/horizon.glsl is missing from the pack');
  const horizon = fs.readFileSync(horizonFile, 'utf8');
  const common = fs.readFileSync(path.join(PACK, 'lib/clouds/common.glsl'), 'utf8');
  const cases = CASES.map((c, i) => `  if (uCase == ${i}) fragColor = ${c.glsl};`).join('\n');
  // Stand-ins for what the surface's colour reads of the pack (the checks are of its geometry).
  return `#version 300 es
precision highp float; precision highp int;
#define HORIZON
#define CLOUDS 4
uniform vec3 cameraPosition;
uniform int uCase;
const float agFogDensity = 0.25;
float fogAmountWorld(vec3 viewPos, vec3 worldRay, float d) { return 1.0 - exp(-d * 0.0002); }
vec3 skyAmbient() { return vec3(0.3, 0.5, 0.9); }
vec3 airSunlight() { return vec3(1.0); }
float sunHeight() { return 0.8; }
${horizon}
const float CLOUD_EARTH_RADIUS = 60000.0;
${cut(common, 'vec2 shellHits(')}
${cut(common, 'vec2 layerSpan(')}
${LAYER_SPAN_BEFORE}
out vec4 fragColor;
void main() {
  fragColor = vec4(0.0);
${cases}
}`;
}

(async () => {
  const src = build();
  const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const page = await browser.newPage();
  await page.setContent('<canvas id=c width=1 height=1></canvas>');
  const got = await page.evaluate(({ src, eyes }) => {
    const gl = document.getElementById('c').getContext('webgl2');
    if (!gl) throw new Error('no webgl2');
    if (!gl.getExtension('EXT_color_buffer_float')) throw new Error('no float targets');
    const sh = (t, s) => { const x = gl.createShader(t); gl.shaderSource(x, s); gl.compileShader(x);
      if (!gl.getShaderParameter(x, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(x)); return x; };
    const p = gl.createProgram();
    gl.attachShader(p, sh(gl.VERTEX_SHADER, '#version 300 es\nvoid main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(p*2.0-1.0,0,1);}'));
    gl.attachShader(p, sh(gl.FRAGMENT_SHADER, src)); gl.linkProgram(p);
    if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(p));
    const tex = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA32F, 1, 1, 0, gl.RGBA, gl.FLOAT, null);
    const fb = gl.createFramebuffer(); gl.bindFramebuffer(gl.FRAMEBUFFER, fb);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, tex, 0);
    gl.viewport(0, 0, 1, 1); gl.useProgram(p);
    return eyes.map((eye, i) => {
      gl.uniform3f(gl.getUniformLocation(p, 'cameraPosition'), 0, eye, 0);
      gl.uniform1i(gl.getUniformLocation(p, 'uCase'), i);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
      const px = new Float32Array(4); gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.FLOAT, px);
      return Array.from(px);
    });
  }, { src, eyes: CASES.map(c => c.eye) });
  await browser.close();
  let failed = 0;
  CASES.forEach((c, i) => {
    const ok = c.want.every((w, k) => w(got[i][k])) && (!c.all || c.all(got[i]));
    if (!ok) failed++;
    console.log((ok ? 'PASS ' : 'FAIL ') + c.name + ': ' + got[i].slice(0, c.want.length).map(v => +v.toFixed(3)).join(', '));
  });
  process.exit(failed ? 1 : 0);
})().catch(e => { console.error('FAIL ' + String(e).slice(0, 3000)); process.exit(1); });
