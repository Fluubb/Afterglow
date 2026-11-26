// Draws the built-in pack's Blocky or Cumulus clouds offline (headless Chromium, WebGL2, software) from the pack's
// real lib/clouds sources, with stand-ins for the haze (stub.glsl): for looking at the march's shape and noise, not
// its final colours. Cumulus runs the 2D-noise path (no CUMULUS_NOISE_3D, no CLOUD_GROUND, no history; see build.js).
//   node render.js out.png '{"pitch":35}'                                   the pack as it is
//   node render.js out.png '{"pitch":35,"variant":"dir"}'                   with dir's files of the same name in place of the pack's
//   node render.js out.png --style cumulus --wisps 2 --rain 1 --thunder 1   options as flags too (after or instead of the JSON)
// Options: w h quality sigma coverage cam yaw pitch fov sun frames (averaged, as TAAU at its best) start (the first
// frameCounter) count (count prints the noise texel reads per pixel instead of drawing; for Cumulus, the density
// reads). Needs Playwright with Chromium. Cumulus only: style distance (Cumulus Distance) wisps rain thunder wind (Wind Direction, degrees)
// size towers height turbulence (agCumulus) thickness (agClouds.w) time (seconds, for the lightning's clock).
const { chromium } = require('playwright');
const fs = require('fs'), path = require('path');
const build = require('./build.js');
const o = Object.assign({ w: 960, h: 540, quality: 2, sigma: 0.30, coverage: 1.0, cam: [0, 70, 0], yaw: 0, pitch: 25, fov: 70,
  sun: [0.4, 0.8, 0.45], frames: 1, variant: null, exposure: 0.55, style: 'blocky', distance: 4000, wisps: 1.0, rain: 0.0,
  thunder: 0.0, wind: 20, size: 1.0, towers: 1.0, height: 1.0, turbulence: 1.0, thickness: 1.0, time: 100.0 }, flags(process.argv.slice(3)));
// A JSON object and/or --name value pairs (each value read as JSON where it parses, else kept as text).
function flags(args) {
  const r = {};
  for (let i = 0; i < args.length; i++) {
    if (args[i].startsWith('{')) Object.assign(r, JSON.parse(args[i]));
    else if (args[i].startsWith('--')) { const v = args[++i]; try { r[args[i - 1].slice(2)] = JSON.parse(v); } catch (e) { r[args[i - 1].slice(2)] = v; } }
    else throw new Error('unexpected argument ' + args[i]);
  }
  return r;
}
(async () => {
  const src = o.style === 'cumulus' ? build(o.variant, o.quality, o.style, o.distance) : build(o.variant, o.quality);
  const noise = fs.readFileSync(o.noise || path.join(__dirname, '../../src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/textures/cloud_noise.png')).toString('base64');
  const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
  const page = await browser.newPage({ viewport: { width: o.w, height: o.h } });
  page.on('console', m => console.log('page:', m.text()));
  await page.setContent(`<canvas id=c width=${o.w} height=${o.h} style="position:fixed;left:0;top:0"></canvas>`);
  const ms = await page.evaluate(async ({ src, noise, o }) => {
    const gl = document.getElementById('c').getContext('webgl2', { preserveDrawingBuffer: true, antialias: false });
    if (!gl) throw new Error('no webgl2');
    gl.getExtension('EXT_color_buffer_float');
    const sh = (t, s) => { const x = gl.createShader(t); gl.shaderSource(x, s); gl.compileShader(x);
      if (!gl.getShaderParameter(x, gl.COMPILE_STATUS)) throw new Error(gl.getShaderInfoLog(x)); return x; };
    const prog = (f) => { const p = gl.createProgram();
      gl.attachShader(p, sh(gl.VERTEX_SHADER, '#version 300 es\nvoid main(){vec2 p=vec2((gl_VertexID<<1)&2,gl_VertexID&2);gl_Position=vec4(p*2.0-1.0,0,1);}'));
      gl.attachShader(p, sh(gl.FRAGMENT_SHADER, f)); gl.linkProgram(p);
      if (!gl.getProgramParameter(p, gl.LINK_STATUS)) throw new Error(gl.getProgramInfoLog(p)); return p; };
    const p = prog(src);
    const img = new Image(); img.src = 'data:image/png;base64,' + noise; await img.decode();
    const cv = document.createElement('canvas'); cv.width = cv.height = 256; const c2 = cv.getContext('2d'); c2.drawImage(img, 0, 0);
    // Raw bytes via ImageBitmap without premultiplication.
    const bmp = await createImageBitmap(img, { premultiplyAlpha: 'none', colorSpaceConversion: 'none' });
    const tex = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, bmp);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);
    // Accumulation target (float), then a tonemap pass.
    const acc = gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D, acc);
    gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, o.w, o.h, 0, gl.RGBA, gl.HALF_FLOAT, null);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.NEAREST); gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
    const fb = gl.createFramebuffer(); gl.bindFramebuffer(gl.FRAMEBUFFER, fb);
    gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, acc, 0);
    gl.clearColor(0, 0, 0, 0); gl.clear(gl.COLOR_BUFFER_BIT);
    gl.useProgram(p);
    const U = n => gl.getUniformLocation(p, n);
    gl.activeTexture(gl.TEXTURE0); gl.bindTexture(gl.TEXTURE_2D, tex); gl.uniform1i(U('noisetex'), 0);
    gl.uniform3fv(U('cameraPosition'), o.cam);
    const s = o.sun, l = Math.hypot(...s); gl.uniform3f(U('sunDirW'), s[0] / l, s[1] / l, s[2] / l);
    gl.uniform1f(U('viewHeight'), o.h); gl.uniform1f(U('uSigma'), o.sigma); gl.uniform1f(U('uCoverage'), o.coverage);
    if (o.style === 'cumulus') {
      gl.uniform4f(U('agClouds'), 0, 1, o.wind, o.thickness); gl.uniform4f(U('agCumulus'), o.size, o.towers, o.height, o.turbulence);
      gl.uniform4f(U('agWisps'), o.wisps, 0, 0, 0); gl.uniform1f(U('agMountainRange'), 0);
      gl.uniform1f(U('rainStrength'), o.rain); gl.uniform1f(U('thunderStrength'), o.thunder); gl.uniform1f(U('wetness'), o.rain);
      gl.uniform1f(U('frameTimeCounter'), o.time); gl.uniform1i(U('worldTime'), 6000); gl.uniform1i(U('worldDay'), 0);
    }
    gl.uniform2f(U('uRes'), o.w, o.h); gl.uniform2f(U('uYawPitch'), o.yaw * Math.PI / 180, o.pitch * Math.PI / 180); gl.uniform1f(U('uFov'), o.fov); gl.uniform1f(U('uCount'), o.count ? 1 : 0);
    gl.enable(gl.BLEND); gl.blendFunc(gl.ONE, gl.ONE);
    const t0 = performance.now();
    for (let f = 0; f < o.frames; f++) {
      gl.uniform1i(U('frameCounter'), (o.start || 0) + f);
      gl.uniform2f(U('uJitter'), o.frames > 1 ? (f * 0.754877666) % 1 - 0.5 : 0, o.frames > 1 ? (f * 0.569840291) % 1 - 0.5 : 0);
      gl.drawArrays(gl.TRIANGLES, 0, 3);
    }
    gl.finish(); gl.readPixels(0, 0, 1, 1, gl.RGBA, gl.FLOAT, new Float32Array(4));
    const ms = (performance.now() - t0) / o.frames; if (o.count) { const px = new Float32Array(o.w*o.h*4); gl.readPixels(0,0,o.w,o.h,gl.RGBA,gl.FLOAT,px); let s=0,m=0,n=0; for (let i=0;i<px.length;i+=4){ if(px[i]>0){s+=px[i];n++;} m=Math.max(m,px[i]); } console.log('texel reads/pixel: mean over cloud-layer pixels', (s/n).toFixed(1), 'mean over all', (s/(o.w*o.h)).toFixed(1), 'max', m); }
    gl.disable(gl.BLEND); gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    const tp = prog(`#version 300 es
precision highp float; uniform sampler2D a; uniform float n; uniform float e; out vec4 c;
void main(){ vec3 x = texelFetch(a, ivec2(gl_FragCoord.xy), 0).rgb / n * e;
  x = (x*(2.51*x+0.03))/(x*(2.43*x+0.59)+0.14); c = vec4(pow(clamp(x,0.0,1.0), vec3(1.0/2.2)), 1.0); }`);
    gl.useProgram(tp); gl.bindTexture(gl.TEXTURE_2D, acc); gl.uniform1i(gl.getUniformLocation(tp, 'a'), 0);
    gl.uniform1f(gl.getUniformLocation(tp, 'n'), o.frames); gl.uniform1f(gl.getUniformLocation(tp, 'e'), o.exposure);
    gl.drawArrays(gl.TRIANGLES, 0, 3); gl.finish();
    return ms;
  }, { src, noise, o });
  await page.screenshot({ path: process.argv[2], clip: { x: 0, y: 0, width: o.w, height: o.h } });
  console.log(path.basename(process.argv[2]), 'ms/frame (software)', ms.toFixed(1));
  await browser.close();
})().catch(e => { console.error(String(e).slice(0, 3000)); process.exit(1); });
