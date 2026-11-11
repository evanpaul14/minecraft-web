// Frame hitches from a page .cpuprofile: splits the main thread's samples into busy runs (contiguous non-idle samples; the
// render loop sleeps in WebGpuSurface.present every frame, so a run is about one frame) and attributes each long run to
// the categories below by the frames on its samples' stacks (first match from the leaf up wins).
// Caveat: other fibers (the section mesher, since iteration 55) run in the same gaps, so a run can span a frame plus mesher
// slices; for frame times use the [frames] lines (globalThis.mcwebFrameStats, tools/bench-fps.sh). Runs stay useful to see
// what the main thread was doing in its longest stretches.
// Usage: node tools/prof-hitches.cjs <file.cpuprofile> [min run ms=33] [top=15]
const fs = require('fs');
const [file, minArg = '33', topArg = '15'] = process.argv.slice(2);
const minMs = Number(minArg), top = Number(topArg);
const prof = JSON.parse(fs.readFileSync(file, 'utf8'));
const byId = new Map(prof.nodes.map((n) => [n.id, n]));
const parent = new Map();
for (const n of prof.nodes) for (const c of n.children || []) parent.set(c, n.id);
const fname = (id) => byId.get(id).callFrame.functionName || '';
const CATS = [
  ['section compile', /SectionRenderDispatcher.*runTask|SectionCompiler|RenderSection\$CompileTask|ResortTransparencyTask/],
  ['terrain upload', /uploadTerrainBuffersToGpu|UberGpuBuffer|StagingBuffer/],
  ['chunk packet', /handleLevelChunkWithLight|ClientboundLevelChunk|LevelChunk\.replaceWithPacketData|ClientboundLightUpdate|handleLightUpdate|ClientChunkCache\.replaceWithPacketData/],
  ['light engine', /LevelLightEngine|LightEngine|runLightUpdates/],
  ['section graph', /SectionOcclusionGraph|ViewArea|VisGraph/],
  ['GC', /^\(garbage collector\)$/],
  ['client tick', /Minecraft\.tick$|ClientLevel\.tick|tickEntities/],
  ['render', /renderFrame|GameRenderer\.render|LevelRenderer/],
];
const catCache = new Map();
function category(id) {
  if (catCache.has(id)) return catCache.get(id);
  let cat = 'other';
  for (let cur = id; cur !== undefined; cur = parent.get(cur)) {
    const n = fname(cur);
    const hit = CATS.find(([, re]) => re.test(n));
    if (hit) { cat = hit[0]; break; }
  }
  catCache.set(id, cat);
  return cat;
}
const isIdle = (id) => fname(id) === '(idle)';
const runs = [];
let cur = null, t = prof.startTime;
for (let i = 0; i < prof.samples.length; i++) {
  const dt = (prof.timeDeltas[i + 1] ?? 0) / 1000;
  const id = prof.samples[i];
  if (isIdle(id)) { if (cur) { runs.push(cur); cur = null; } }
  else {
    if (!cur) cur = { start: t / 1000, ms: 0, cats: {} };
    cur.ms += dt;
    const c = category(id);
    cur.cats[c] = (cur.cats[c] || 0) + dt;
  }
  t += prof.timeDeltas[i + 1] ?? 0;
}
if (cur) runs.push(cur);
const total = (prof.endTime - prof.startTime) / 1000;
const ms = runs.map((r) => r.ms).sort((a, b) => a - b);
const pct = (p) => ms[Math.min(ms.length - 1, Math.floor(p * ms.length))].toFixed(1);
console.log(`${file}: ${(total / 1000).toFixed(1)} s, ${runs.length} busy runs; p50 ${pct(0.5)} p90 ${pct(0.9)} p99 ${pct(0.99)} max ${ms.at(-1).toFixed(1)} ms`);
for (const lim of [16.7, 33, 50, 100]) console.log(`  runs > ${lim} ms: ${runs.filter((r) => r.ms > lim).length}`);
const long = runs.filter((r) => r.ms >= minMs);
const agg = {};
let longMs = 0;
for (const r of long) { longMs += r.ms; for (const [k, v] of Object.entries(r.cats)) agg[k] = (agg[k] || 0) + v; }
console.log(`runs >= ${minMs} ms: ${long.length}, ${longMs.toFixed(0)} ms; by category:`);
for (const [k, v] of Object.entries(agg).sort((a, b) => b[1] - a[1])) console.log(`  ${k.padEnd(16)} ${v.toFixed(0).padStart(7)} ms ${(100 * v / longMs).toFixed(1).padStart(5)}%`);
console.log(`longest ${top}:`);
for (const r of [...long].sort((a, b) => b.ms - a.ms).slice(0, top)) {
  const parts = Object.entries(r.cats).sort((a, b) => b[1] - a[1]).slice(0, 4).map(([k, v]) => `${k} ${v.toFixed(0)}`).join(', ');
  console.log(`  t=${((r.start - prof.startTime / 1000) / 1000).toFixed(2)}s ${r.ms.toFixed(1)} ms: ${parts}`);
}
