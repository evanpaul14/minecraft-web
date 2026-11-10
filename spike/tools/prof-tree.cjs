// Breaks down the inclusive time of one function in a .cpuprofile by its callees, as a tree (merged over every call site;
// TeaVM's "@caller" trampolines are folded into the function they call; recursion is counted once).
// Usage: node tools/prof-tree.cjs <file.cpuprofile> <regex for the function> [depth=3] [min ms=100]
const fs = require('fs');
const [file, reSrc, depthArg = '3', minArg = '100'] = process.argv.slice(2);
const re = new RegExp(reSrc), maxDepth = Number(depthArg), minMs = Number(minArg);
const prof = JSON.parse(fs.readFileSync(file, 'utf8'));
const byId = new Map(prof.nodes.map((n) => [n.id, n]));
const self = new Map();
for (let i = 0; i < prof.samples.length; i++) self.set(prof.samples[i], (self.get(prof.samples[i]) || 0) + (prof.timeDeltas[i + 1] ?? 0) / 1000);
const total = [...self.values()].reduce((a, b) => a + b, 0);
const name = (id) => (byId.get(id).callFrame.functionName || '(anon)').replace(/@caller(_\d+)?$/, '');
const isTramp = (id) => /@caller(_\d+)?$/.test(byId.get(id).callFrame.functionName || '');
const incl = new Map();
const inclOf = (id) => {
  if (incl.has(id)) return incl.get(id);
  let t = self.get(id) || 0;
  for (const c of byId.get(id).children || []) t += inclOf(c);
  incl.set(id, t);
  return t;
};
// Merged tree: key path -> ms. Children of a matched node, skipping trampolines and same-name frames.
const root = { ms: 0, kids: new Map() };
function addChildren(tree, id, depth, seen) {
  for (const c of byId.get(id).children || []) {
    let cid = c;
    if (isTramp(cid) || name(cid) === name(id)) { addChildren(tree, cid, depth, seen); continue; }
    const k = name(cid);
    let t = tree.kids.get(k);
    if (!t) tree.kids.set(k, (t = { ms: 0, kids: new Map() }));
    t.ms += inclOf(cid);
    if (depth + 1 < maxDepth) addChildren(t, cid, depth + 1, seen);
  }
  const s = self.get(id) || 0;
  if (s) {
    let t = tree.kids.get('(self)');
    if (!t) tree.kids.set('(self)', (t = { ms: 0, kids: new Map() }));
    t.ms += s;
  }
}
function visit(id, inMatch) {
  const n = byId.get(id);
  const m = !inMatch && re.test(n.callFrame.functionName || '') && !isTramp(id);
  if (m) { root.ms += inclOf(id); addChildren(root, id, 0); }
  for (const c of n.children || []) visit(c, inMatch || m);
}
visit(prof.nodes[0].id, false);
console.log(`${reSrc}: ${root.ms.toFixed(0)} ms (${((100 * root.ms) / total).toFixed(1)}% of ${total.toFixed(0)} ms)`);
(function print(t, ind) {
  for (const [k, v] of [...t.kids].sort((a, b) => b[1].ms - a[1].ms)) {
    if (v.ms < minMs) continue;
    console.log(`${v.ms.toFixed(0).padStart(8)} ms ${((100 * v.ms) / root.ms).toFixed(1).padStart(5)}% ${ind}${k}`);
    print(v, ind + '  ');
  }
})(root, '');
