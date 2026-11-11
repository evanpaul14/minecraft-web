// Frame rate between marker lines of a cdp-run log, from the [diag] frame lines (one every 300 frames, with the game's millis).
// Usage: node tools/fps-segments.cjs <log> M0 M1 [M2 ...]   (markers are console lines "log: M0" etc.)
const fs = require('fs');
const [log, ...marks] = process.argv.slice(2);
const lines = fs.readFileSync(log, 'utf8').split('\n');
const idx = marks.map(m => lines.findIndex(l => l === 'log: ' + m));
const frames = [];
lines.forEach((l, i) => { const m = /\[diag\] frame (\d+) millis=(\d+)/.exec(l); if (m) frames.push({ i, n: +m[1], t: +m[2] }); });
for (let s = 0; s + 1 < marks.length; s++) {
  const [a, b] = [idx[s], idx[s + 1]];
  if (a < 0 || b < 0) { console.log(`${marks[s]} -> ${marks[s + 1]}: marker missing`); continue; }
  const f = frames.filter(x => x.i > a && x.i < b);
  if (f.length < 2) { console.log(`${marks[s]} -> ${marks[s + 1]}: <2 diag frame lines`); continue; }
  const per = [];
  for (let k = 1; k < f.length; k++) per.push((1000 * (f[k].n - f[k - 1].n) / (f[k].t - f[k - 1].t)).toFixed(1));
  const avg = 1000 * (f.at(-1).n - f[0].n) / (f.at(-1).t - f[0].t);
  console.log(`${marks[s]} -> ${marks[s + 1]}: ${avg.toFixed(1)} fps avg (per 300 frames: ${per.join(' ')})`);
}
