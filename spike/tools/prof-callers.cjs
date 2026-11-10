// Who calls a function in a .cpuprofile (Chrome DevTools format): self time of the frames matching a regex, grouped by the
// nearest caller that does not match (and, with DEPTH=n, the n callers above it).
// Usage: node tools/prof-callers.cjs <file.cpuprofile> [regex='^org\.teavm\.runtime\.Fiber::|^teavm@dummyInitializer'] [top=40]
// Used to find which game methods pay TeaVM's fiber bookkeeping (async methods on hot paths).
const fs = require('fs');
const [file, reSrc = '^org\\.teavm\\.runtime\\.Fiber::|^teavm@dummyInitializer', topN = '40'] = process.argv.slice(2);
const depth = Number(process.env.DEPTH || 1);
const re = new RegExp(reSrc);
const prof = JSON.parse(fs.readFileSync(file, 'utf8'));
const byId = new Map(prof.nodes.map((n) => [n.id, n]));
const parent = new Map();
for (const n of prof.nodes) for (const c of n.children || []) parent.set(c, n.id);
const dt = new Map();
for (let i = 0; i < prof.samples.length; i++) {
  const d = (prof.timeDeltas[i + 1] ?? 0) / 1000;
  dt.set(prof.samples[i], (dt.get(prof.samples[i]) || 0) + d);
}
const name = (n) => n.callFrame.functionName || '(anon)';
const strip = (s) => s.replace(/@caller(_\d+)?$/, '');
let total = 0, matched = 0;
const groups = new Map();
for (const [id, ms] of dt) {
  total += ms;
  const n = byId.get(id);
  if (!re.test(name(n))) continue;
  matched += ms;
  let p = parent.get(id);
  while (p && (re.test(name(byId.get(p))) || /@caller/.test(name(byId.get(p))))) p = parent.get(p);
  const chain = [];
  for (let k = 0; k < depth && p; k++) {
    chain.push(strip(name(byId.get(p))));
    p = parent.get(p);
  }
  const key = chain.join(' <- ') || '(root)';
  groups.set(key, (groups.get(key) || 0) + ms);
}
console.log(`${file}: matched ${matched.toFixed(0)} ms of ${total.toFixed(0)} ms (${((100 * matched) / total).toFixed(1)}%)`);
for (const [k, ms] of [...groups].sort((a, b) => b[1] - a[1]).slice(0, Number(topN)))
  console.log(`${ms.toFixed(0).padStart(8)} ms ${((100 * ms) / total).toFixed(2).padStart(6)}%  ${k}`);
