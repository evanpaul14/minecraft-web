// Translates every core/post shader of the extracted jar through the real wasm module and checks the WGSL with naga's own
// wasm-independent validator is not available here, so this only checks the module's OK/ERR answers and the shape of its output.
// Usage: node sweep.cjs <jar-extract>/assets/minecraft/shaders [DEFINE[=VALUE] ...]
const fs = require('fs'), path = require('path');
require('../../harness/shaderxlat.js');
mcwebShaderXlatInit(fs.readFileSync(path.join(__dirname, '../../harness/shaderxlat.wasm')));
const root = process.argv[2];
const defines = process.argv.slice(3).map(d => d.split('=').concat(['1']).slice(0, 2));
function expand(src, depth = 0) {
  return src.split('\n').map(l => {
    const m = l.trim().match(/^#include\s*<minecraft:([^>]+)>/);
    return m ? expand(fs.readFileSync(path.join(root, 'include', m[1]), 'utf8'), depth + 1) : l;
  }).join('\n');
}
let ok = 0; const failed = [];
for (const dir of ['core', 'post']) {
  for (const f of fs.readdirSync(path.join(root, dir)).sort()) {
    if (!/\.[vf]sh$/.test(f)) continue;
    const stage = f.endsWith('.vsh') ? 'vertex' : 'fragment';
    const src = expand(fs.readFileSync(path.join(root, dir, f), 'utf8'));
    const req = stage + '\n' + defines.length + '\n' + defines.map(d => d.join('\t')).join('\n') + (defines.length ? '\n' : '') + src;
    const resp = mcwebShaderTranslate(req);
    if (resp.startsWith('OK\n') && resp.includes('\nW\n')) ok++; else failed.push(dir + '/' + f + ': ' + resp.split('\n').slice(0, 2).join(' ').slice(0, 200));
  }
}
console.log(`ok=${ok} failed=${failed.length}`);
for (const f of failed) console.log(f);
process.exit(failed.length ? 1 : 0);
