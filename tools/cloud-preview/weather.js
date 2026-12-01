// The built-in pack's weather-type scales, read from its shaders.properties (the `if(wxNew == 1, …)` tables), so the
// preview follows the table as it is: a locked type at noon, no rain, the air's memory at rest (as on a fresh load in
// plains).
const fs = require('fs'), path = require('path');
const PROPS = path.join(__dirname, '../../src/main/resources/assets/afterglow/builtin/afterglow-default/shaders/shaders.properties');
const NAMES = ['', 'Clear', 'Fair', 'High fluff', 'Hazy', 'Building', 'Grey sheet', 'Overcast', 'Unsettled'];

// The value a `variable.float.NAME=` line's first `if(wxNew == …)` chain gives type t (1–8).
function table(props, name, t) {
  const line = props.split('\n').find(l => l.startsWith(`variable.float.${name}=`));
  if (!line) throw new Error('no ' + name + ' in shaders.properties');
  const chain = line.slice(line.indexOf('if(wxNew == 1'));
  const args = [];
  let depth = 0, cur = '';
  for (const c of chain.slice(3)) {
    if (c === '(') depth++;
    if (c === ')' && depth-- === 0) break;
    if (c === ',' && depth === 0) { args.push(cur.trim()); cur = ''; continue; }
    cur += c;
  }
  args.push(cur.trim());
  for (let i = 0; i + 1 < args.length; i += 2) if (args[i] === `wxNew == ${t}`) return Number(args[i + 1]);
  return Number(args[args.length - 1]);
}

// variety: 1 Mild (as the pack's wxVary says), 2 Full (1.0); cloudVariety/fogVariety 0–2 as the options.
module.exports = function weather(t, variety = 1, cloudVariety = 1, fogVariety = 1) {
  const props = fs.readFileSync(PROPS, 'utf8');
  const mild = Number(/variable\.float\.wxVary=if\(WEATHER_VARIETY == 0, 0\.0, WEATHER_VARIETY == 1, ([0-9.]+), 1\.0\)/.exec(props)[1]);
  const vary = [0, mild, 1.0][variety];
  const vc = vary * [0, 1, 1.4][cloudVariety], vf = vary * [0, 1, 1.4][fogVariety];
  const cover = Math.max(0, 1 + (table(props, 'wxCoverNew', t) - 1) * vc);
  const haze = 1 + (table(props, 'wxHazeNew', t) - 1) * vf;
  const sun = 1 + (table(props, 'wxSunNew', t) - 1) * vc;
  const cloudGrey = 1 + (table(props, 'wxCloudGreyNew', t) - 1) * vc;
  // agSkyWeather: grey, deep (0: no rain just ended), milk (the fog's scale, the memory at rest).
  const sky = [table(props, 'wxSkyGrey', t) * vc, 0, Math.min(Math.max((haze - 1) * 0.6, 0), 0.55)];
  // agHighCloud: streaks, veil, height (no rain).
  const blendT = name => {
    return table(props, name, t);
  };
  const high = [Math.min(blendT('wxStreakT') * vc, 1), Math.min(blendT('wxVeilT') * vc, 1), 2400];
  return { name: NAMES[t], cover, haze, sun, cloudGrey, sky, high };
};
